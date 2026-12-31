package com.christian.papodireto;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import javax.net.ssl.*;

/**
 * Cliente MQTT 3.1.1 mínimo pros pontos de encontro públicos.
 * Sem conta, sem biblioteca: conecta anônimo com TLS, assina os tópicos
 * cifrados dos contatos e publica pacotes já criptografados de ponta a
 * ponta. O relay só repassa bytes que não consegue ler; sessão limpa,
 * nada fica guardado nele. QoS 1 pra saber que o relay aceitou o pacote
 * (entrega de verdade continua sendo o ack do outro aparelho).
 */
final class Relay {
    private Relay() {}

    interface Listener {
        void onMessage(String topic, byte[] payload, String brokerLabel);
        void onState(String brokerLabel, boolean connected);
    }

    static final class Broker {
        final String host; final int port; final String label;
        Broker(String host, int port, String label) { this.host = host; this.port = port; this.label = label; }
    }

    // Públicos, anônimos, TLS. Vários ao mesmo tempo: se um cair ou
    // bloquear, os outros continuam; quem recebe descarta duplicata.
    static final Broker[] BROKERS = {
            new Broker("broker.hivemq.com", 8883, "HiveMQ"),
            new Broker("broker.emqx.io", 8883, "EMQX"),
            new Broker("broker.connectmq.com", 8883, "ConnectMQ"),
            new Broker("test.mosquitto.org", 8886, "Mosquitto"),
    };

    static final class Client implements Closeable {
        final Broker broker;
        private final Listener listener;
        private volatile Socket socket;
        private volatile InputStream in;
        private volatile OutputStream out;
        volatile boolean connected;
        private final AtomicInteger packetIds = new AtomicInteger(1);
        // PUBACK/SUBACK assíncrono: texto e controle não esperam o broker
        // confirmar pra seguir (quem confirma entrega de verdade é o ack
        // do outro aparelho). O mapa guarda quando cada pacote saiu pra
        // medir a latência do broker e detectar conexão morta.
        private final Map<Integer, Long> ackSentAt = new ConcurrentHashMap<Integer, Long>();
        private final Set<String> subscribed = ConcurrentHashMap.newKeySet();
        private volatile long lastWrite, lastRead;
        // Latência média (EMA) do PUBACK neste broker; -1 = ainda não
        // medida. A pontuação de rotação combina essa latência com
        // PUBACKs pendentes, falhas recentes e idade da medida: um
        // broker rápido há um minuto pode estar congestionado agora, e
        // um broker fora da rotação precisa ser sondado de vez em quando
        // para a medida não ficar velha para sempre.
        volatile long latencyMs = -1;
        volatile long lastAckAt, lastSelectedAt, lastFailureAt;
        volatile long penaltyMs;

        void markSelected(long now) { lastSelectedAt = now; }

        void markFailure(long addMs) {
            penaltyMs = Math.min(6000, penaltyMs + addMs);
            lastFailureAt = System.currentTimeMillis();
        }

        int pendingAcks() { return ackSentAt.size(); }

        long oldestPendingAgeMs(long now) {
            long oldest = 0;
            for (Long sentAt : ackSentAt.values()) oldest = Math.max(oldest, now - sentAt);
            return oldest;
        }

        long effectivePenaltyMs(long now) {
            if (penaltyMs <= 0 || lastFailureAt <= 0) return 0;
            long age = now - lastFailureAt;
            if (age > 120000) return 0;
            if (age > 60000) return penaltyMs / 4;
            if (age > 30000) return penaltyMs / 2;
            return penaltyMs;
        }

        /**
         * Menor é melhor. Não é só a latência média: fila de PUBACK e
         * falha recente empurram o broker para o fim da rotação, medida
         * velha perde confiança e quem está há muito tempo sem ser
         * escolhido ganha um pequeno bônus de exploração para voltar a
         * ser medido como caminho redundante.
         */
        long scoreMs(long now) {
            if (!connected) return Long.MAX_VALUE / 4;
            long score = latencyMs < 0 ? 900 : latencyMs;
            int pending = pendingAcks();
            score += Math.min(3000, pending * 180L);
            long oldest = oldestPendingAgeMs(now);
            if (oldest > 1000) score += Math.min(4000, (oldest - 1000) / 2);
            score += effectivePenaltyMs(now);
            if (lastAckAt <= 0) score += 150;
            else {
                long ackAge = now - lastAckAt;
                if (ackAge > 20000) score += Math.min(1200, (ackAge - 20000) / 50);
            }
            if (lastSelectedAt <= 0) score -= 200;
            else {
                long selectedAge = now - lastSelectedAt;
                if (selectedAge > 45000) score -= Math.min(350, (selectedAge - 45000) / 200);
            }
            return Math.max(50, score);
        }
        private Thread reader, pinger;
        // Quem trata a mensagem publica a confirmação (ack/visualizado)
        // de volta pelo mesmo relay. Se isso rodasse na thread leitora,
        // ela ficaria bloqueada e os PUBACKs seguintes atrasariam. Fila
        // de uma thread por relay mantém a ordem daquele relay sem
        // travar a leitura, com prioridade pra pacote pequeno (texto,
        // ack, presença) sobre pacote grande (hello com foto, pedaço de
        // mídia): mensagem não espera atrás de arquivo.
        private static final class Task implements Runnable, Comparable<Task> {
            final int priority; final long seq; final Runnable body;
            Task(int priority, long seq, Runnable body) { this.priority = priority; this.seq = seq; this.body = body; }
            public void run() { body.run(); }
            public int compareTo(Task o) {
                if (priority != o.priority) return priority - o.priority;
                return seq < o.seq ? -1 : seq > o.seq ? 1 : 0;
            }
        }
        private final AtomicLong taskSeq = new AtomicLong(0);
        private final ExecutorService dispatcher = new ThreadPoolExecutor(1, 1, 0L, TimeUnit.MILLISECONDS,
                new PriorityBlockingQueue<Runnable>(), new ThreadFactory() {
            public Thread newThread(Runnable r) {
                Thread t = new Thread(r, "konex-relay-entrega-" + broker.label);
                t.setDaemon(true);
                return t;
            }
        });

        Client(Broker broker, Listener listener) { this.broker = broker; this.listener = listener; }

        synchronized void connect(String clientId) throws IOException {
            SSLSocket s = (SSLSocket) SSLSocketFactory.getDefault().createSocket();
            SSLParameters params = s.getSSLParameters();
            params.setEndpointIdentificationAlgorithm("HTTPS");
            s.setSSLParameters(params);
            s.connect(new InetSocketAddress(broker.host, broker.port), 4000);
            // Timeout curto só pro handshake/CONNACK: broker lento não
            // segura a reconexão; os outros já estão trabalhando.
            s.setSoTimeout(5000);
            s.startHandshake();
            s.setTcpNoDelay(true);
            s.setKeepAlive(true);
            socket = s; in = s.getInputStream(); out = s.getOutputStream();
            ByteArrayOutputStream payload = new ByteArrayOutputStream();
            writeUtf(payload, "MQTT");
            payload.write(4);            // MQTT 3.1.1
            payload.write(2);            // sessão limpa: nada guardado no relay
            payload.write(0); payload.write(30); // keepalive 30s
            writeUtf(payload, clientId);
            sendPacket(0x10, payload.toByteArray());
            int[] head = new int[1];
            byte[] connack = readPacket(head);
            if (head[0] != 0x20 || connack.length < 2 || connack[1] != 0)
                throw new IOException("relay recusou a conexão");
            // Conexão persistente de verdade: antes o timeout de leitura
            // era 20s e o ping só saía após 35s sem escrever, então o
            // socket caía sozinho, esperava o backoff e reconectava com
            // TLS + assinatura — mensagem nesse intervalo esperava. Agora
            // a leitura só acorda em 50s e quem vigia é o ping/watchdog.
            s.setSoTimeout(50000);
            connected = true;
            lastWrite = lastRead = System.currentTimeMillis();
            reader = new Thread(new Runnable() { public void run() { readLoop(); } }, "konex-relay-" + broker.label);
            reader.setDaemon(true); reader.start();
            pinger = new Thread(new Runnable() { public void run() { pingLoop(); } }, "konex-relay-ping-" + broker.label);
            pinger.setDaemon(true); pinger.start();
            listener.onState(broker.label, true);
        }

        void subscribe(Collection<String> topics) throws IOException {
            List<String> fresh = new ArrayList<String>();
            for (String t : topics) if (!subscribed.contains(t)) fresh.add(t);
            if (fresh.isEmpty() || !connected) return;
            int id = nextPacketId();
            ByteArrayOutputStream payload = new ByteArrayOutputStream();
            payload.write((id >> 8) & 0xFF); payload.write(id & 0xFF);
            for (String t : fresh) { writeUtf(payload, t); payload.write(1); } // QoS 1
            // Sem esperar o SUBACK: os pacotes seguintes na mesma conexão
            // são processados em ordem pelo broker, então hello/fila já
            // podem sair. Se o SUBACK nunca vier, o watchdog reconecta.
            ackSentAt.put(id, System.currentTimeMillis());
            try { sendPacket(0x82, payload.toByteArray()); }
            catch (IOException e) { ackSentAt.remove(id); throw e; }
            subscribed.addAll(fresh);
        }

        /**
         * Publica QoS 1. Texto e controle voltam assim que o pacote sai
         * pelo socket (waitAck=false): esperar o PUBACK só atrasava o
         * "enviada" e a próxima mensagem, porque o broker repassa antes
         * de confirmar. Pedaço de mídia espera o PUBACK como controle de
         * fluxo, pra não inundar o broker nem fingir progresso.
         */
        void publish(String topic, byte[] data, boolean waitAck) throws IOException {
            publish(topic, data, waitAck, 1);
        }

        void publish(String topic, byte[] data, boolean waitAck, int qos) throws IOException {
            if (!connected) throw new IOException("relay desconectado");
            int id = qos > 0 ? nextPacketId() : 0;
            ByteArrayOutputStream payload = new ByteArrayOutputStream();
            writeUtf(payload, topic);
            if (qos > 0) { payload.write((id >> 8) & 0xFF); payload.write(id & 0xFF); }
            payload.write(data);
            if (qos > 0) ackSentAt.put(id, System.currentTimeMillis());
            try { sendPacket(0x30 | (qos << 1), payload.toByteArray()); }
            catch (IOException e) {
                if (qos > 0) ackSentAt.remove(id);
                markFailure(1500);
                throw e;
            }
            if (!waitAck || qos == 0) return;
            long deadline = System.currentTimeMillis() + 10000;
            while (ackSentAt.containsKey(id)) {
                if (!connected) { markFailure(1500); throw new IOException("relay desconectado durante a publicação"); }
                if (System.currentTimeMillis() > deadline) { markFailure(2500); throw new IOException("relay não confirmou o pacote"); }
                try { Thread.sleep(10); } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IOException("publicação interrompida");
                }
            }
        }

        private int nextPacketId() {
            int id = packetIds.getAndIncrement() & 0xFFFF;
            return id == 0 ? packetIds.getAndIncrement() & 0xFFFF : id;
        }

        private void readLoop() {
            try {
                int[] head = new int[1];
                while (connected) {
                    byte[] p = readPacket(head);
                    lastRead = System.currentTimeMillis();
                    int type = head[0] & 0xF0;
                    if (type == 0x30) {
                        int qos = (head[0] >> 1) & 0x03;
                        if (p.length < 2) continue;
                        int topicLen = ((p[0] & 0xFF) << 8) | (p[1] & 0xFF);
                        int off = 2 + topicLen;
                        if (off > p.length) continue;
                        String topic = new String(p, 2, topicLen, StandardCharsets.UTF_8);
                        if (qos > 0) {
                            if (off + 2 > p.length) continue;
                            int pid = ((p[off] & 0xFF) << 8) | (p[off + 1] & 0xFF);
                            off += 2;
                            try { sendPacket(0x40, new byte[]{(byte) (pid >> 8), (byte) pid}); }
                            catch (IOException ignored) {}
                        }
                        byte[] data = new byte[p.length - off];
                        System.arraycopy(p, off, data, 0, data.length);
                        final String msgTopic = topic;
                        final byte[] msgData = data;
                        int priority = data.length <= 4096 ? 0 : data.length <= 32768 ? 1 : 2;
                        try {
                            dispatcher.execute(new Task(priority, taskSeq.getAndIncrement(), new Runnable() { public void run() {
                                listener.onMessage(msgTopic, msgData, broker.label);
                            }}));
                        } catch (RejectedExecutionException ignored) {}
                    } else if (type == 0x40 || type == 0x90) { // PUBACK / SUBACK
                        if (p.length >= 2) {
                            int pid = ((p[0] & 0xFF) << 8) | (p[1] & 0xFF);
                            Long sentAt = ackSentAt.remove(pid);
                            if (sentAt != null) {
                                long now = System.currentTimeMillis();
                                long sample = Math.max(1, now - sentAt);
                                // Peso maior na amostra nova: congestionamento
                                // atual precisa aparecer rápido na rotação.
                                latencyMs = latencyMs < 0 ? sample : (latencyMs * 2 + sample) / 3;
                                lastAckAt = now;
                                penaltyMs /= 2;
                            }
                        }
                    }
                    // PINGRESP e demais pacotes de controle: ignora.
                }
            } catch (Exception ignored) {
            } finally {
                boolean was = connected;
                connected = false;
                subscribed.clear();
                ackSentAt.clear();
                closeSocket();
                if (was) listener.onState(broker.label, false);
            }
        }

        private void pingLoop() {
            while (connected) {
                try { Thread.sleep(2000); } catch (InterruptedException e) { return; }
                if (!connected) return;
                long now = System.currentTimeMillis();
                // Conexão meio-aberta (NAT derrubou sem avisar): sem ler
                // nada há 25s (nem PINGRESP), o caminho está morto —
                // fecha pra reconectar já. PUBACK demorado sozinho NÃO
                // mata mais a conexão: relay público atrasa a confirmação
                // sob carga, e derrubar/reconectar todos os brokers por
                // isso criava o atraso que piorava durante a conversa.
                // Só conta como morto se também não lê nada há 15s.
                boolean ackStuck = false;
                for (Long sentAt : ackSentAt.values()) if (now - sentAt > 20000) { ackStuck = true; break; }
                if (now - lastRead > 25000 || (ackStuck && now - lastRead > 12000)) { closeSocket(); return; }
                // Escrita travada no socket (buffer cheio/caminho morto)
                // segura o sendPacket sincronizado e até o ping: fecha
                // por fora pra destravar quem está escrevendo.
                if (now - lastWrite > 25000) { closeSocket(); return; }
                // Ping só na janela de 8-12s sem escrever: se uma escrita
                // travou segurando o cadeado, tentar ping depois só
                // prenderia esta thread também; o fechamento aos 25s
                // acima destrava todo mundo.
                long writeAge = now - lastWrite;
                if (writeAge > 8000 && writeAge < 20000) {
                    try { sendPacket(0xC0, new byte[0]); }
                    catch (IOException e) { closeSocket(); return; }
                }
                // PUBACK que nunca veio não acumula pra sempre no mapa.
                ackSentAt.values().removeIf(sentAt -> now - sentAt > 60000);
            }
        }

        private void writeUtf(ByteArrayOutputStream out, String s) throws IOException {
            byte[] b = s.getBytes(StandardCharsets.UTF_8);
            out.write((b.length >> 8) & 0xFF);
            out.write(b.length & 0xFF);
            out.write(b);
        }

        private synchronized void sendPacket(int type, byte[] payload) throws IOException {
            OutputStream o = out;
            if (o == null) throw new IOException("relay desconectado");
            ByteArrayOutputStream pkt = new ByteArrayOutputStream();
            pkt.write(type);
            int len = payload.length;
            do {
                int digit = len % 128;
                len /= 128;
                if (len > 0) digit |= 0x80;
                pkt.write(digit);
            } while (len > 0);
            pkt.write(payload);
            o.write(pkt.toByteArray());
            o.flush();
            lastWrite = System.currentTimeMillis();
        }

        private byte[] readPacket(int[] headOut) throws IOException {
            InputStream i = in;
            if (i == null) throw new IOException("relay desconectado");
            int head = i.read();
            if (head < 0) throw new IOException("relay fechou a conexão");
            headOut[0] = head;
            int multiplier = 1, remaining = 0, digit;
            do {
                digit = i.read();
                if (digit < 0) throw new IOException("relay fechou a conexão");
                remaining += (digit & 0x7F) * multiplier;
                multiplier *= 128;
                if (multiplier > 128 * 128 * 128) throw new IOException("pacote inválido do relay");
            } while ((digit & 0x80) != 0);
            if (remaining > 2 * 1024 * 1024) throw new IOException("pacote grande demais do relay");
            byte[] data = new byte[remaining];
            int off = 0;
            while (off < remaining) {
                int n = i.read(data, off, remaining - off);
                if (n < 0) throw new IOException("relay fechou a conexão");
                off += n;
            }
            return data;
        }

        private void closeSocket() {
            try { if (socket != null) socket.close(); } catch (Exception ignored) {}
            socket = null; in = null; out = null;
        }

        @Override public void close() {
            connected = false;
            try { sendPacket(0xE0, new byte[0]); } catch (Exception ignored) {}
            closeSocket();
            if (pinger != null) pinger.interrupt();
            dispatcher.shutdown();
        }
    }
}

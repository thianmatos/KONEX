package com.christian.papodireto;

import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.*;
import android.graphics.drawable.*;
import android.hardware.Camera;
import android.media.*;
import android.provider.OpenableColumns;
import android.net.Uri;
import android.net.ConnectivityManager;
import android.net.Network;
import android.os.*;
import android.provider.MediaStore;
import android.text.Editable;
import android.text.InputType;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextPaint;
import android.text.style.MetricAffectingSpan;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.text.method.LinkMovementMethod;
import android.text.util.Linkify;
import android.util.Base64;
import android.util.LruCache;
import android.view.*;
import android.widget.*;
import com.google.zxing.BarcodeFormat;
import com.google.zxing.BinaryBitmap;
import com.google.zxing.DecodeHintType;
import com.google.zxing.MultiFormatReader;
import com.google.zxing.PlanarYUVLuminanceSource;
import com.google.zxing.Result;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import org.json.*;
import java.io.*;
import java.net.*;
import java.security.*;
import java.security.spec.*;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.zip.*;
import javax.crypto.*;
import javax.crypto.spec.*;

public class MainActivity extends Activity {
    static MainActivity engineOwner;
    boolean uiAlive;
    static MainActivity engine() { return engineOwner; }
    static final int PORT = 47777, DISCOVERY_PORT = 47778;
    static final int BG = 0xFF101012, CARD = 0xFF1D1D20, CARD2 = 0xFF26262A, FG = 0xFFF5F5F5, MUT = 0xFFB8B8BC, LINE = 0xFF34343A, GREEN = 0xFF35C759, BLUE = 0xFF53BDEB;
    SharedPreferences prefs;
    KeyPair identity; String myPub, myId;
    ServerSocket server; DatagramSocket discovery; volatile boolean running;
    final Map<String, Conn> conns = new ConcurrentHashMap<String, Conn>();
    final ExecutorService pool = Executors.newCachedThreadPool();
    String screen = "splash", tab = "home", openChatId, lastDiscoveryId; long lastDiscoveryAt;
    TextView statusView;
    // Atualização pelo GitHub (janela + botão no fim da aba de perfil,
    // busca automática 2x/dia): estado do botão e travas anti-loop.
    Button updateButton; TextView updateStatusView;
    boolean checkingUpdate, checkingUpdateManual, aguardandoPermissaoInstalar;
    String updateButtonResult = "";
    File pendingUpdateFile; String pendingUpdateUrl = "";
    static final AtomicBoolean updateDownloading = new AtomicBoolean(false);
    static final long UPDATE_MAX_BYTES = 5L * 1024 * 1024;
    final Handler updateHandler = new Handler(Looper.getMainLooper());
    final Runnable clearUpdateButtonResult = new Runnable() { public void run() {
        updateButtonResult = ""; refreshUpdateButton();
    }};
    // Onboarding de permissões iniciais: estados atualizados no lugar
    // ao voltar dos ajustes do Android, sem reconstruir a tela.
    TextView onboardingNameStatus, onboardingNotifStatus, onboardingHideStatus, onboardingBatteryStatus;
    EditText onboardingNameInput;
    String onboardingNameDraft = "";
    Button onboardingNotifButton, onboardingBatteryButton;
    final Map<String,String> drafts = new ConcurrentHashMap<String,String>();
    final Map<String,Long> typingUntil = new ConcurrentHashMap<String,Long>();
    final Map<String,Long> lastTypingSent = new ConcurrentHashMap<String,Long>();
    final Map<String,View> messageViews = new HashMap<String,View>();
    final Map<String,TextView> messageMetaViews = new HashMap<String,TextView>();
    final Map<String,TickView> messageTickViews = new HashMap<String,TickView>();
    // Tiques da prévia na lista de contatos (celular e coluna do
    // tablet): atualizam no lugar junto com o balão e o cabeçalho.
    final Map<String,TickView> homeTickViews = new HashMap<String,TickView>();
    // Mensagens/ops vivem num JSON inteiro no prefs: sem trava, envio e
    // ack em threads diferentes leem a mesma foto velha e a última
    // gravação apaga a outra (entregue voltando pra enviada/na fila).
    final Object storeLock = new Object();
    // Navegação entre abas/conversas: contatos e mensagens vivem em JSON
    // inteiro no prefs e eram relidos/parseados dezenas de vezes por
    // tela (ordenação chamava messages() a cada comparação, assinatura
    // relia tudo, cada linha relia de novo). Cache do objeto parseado,
    // invalidado pela própria string salva: navegar não parseia de novo
    // enquanto nada mudou. Quem grava atualiza o cache junto.
    volatile String contactsRawCache; volatile JSONArray contactsCache;
    volatile String messagesRawCache; volatile JSONObject messagesCache;
    volatile String opsRawCache; volatile JSONObject opsCache;
    // Gravações agrupadas: em rajada, serializar o JSON inteiro a cada
    // mensagem/ack/leitura segurava o recebimento e as mensagens caíam
    // todas de uma vez depois. O cache em memória é a verdade imediata;
    // a escrita no prefs é coalescida em 250ms e forçada ao pausar.
    final java.util.concurrent.atomic.AtomicBoolean storeWriteScheduled = new java.util.concurrent.atomic.AtomicBoolean(false);
    volatile boolean contactsDirty, messagesDirty, opsDirty;
    int chatRenderLimit = 120;
    volatile String lastNotificationResult = "nenhuma nesta sessão";
    volatile boolean networkCallbackRegistered;
    // Foto de perfil e miniatura de mídia decodificadas em cache:
    // avatar() decodificava o base64 inteiro a cada reconstrução de
    // tela (lista, cabeçalho, aba de perfil, conversa).
    final LruCache<String, Bitmap> avatarBitmapCache = new LruCache<String, Bitmap>(8 * 1024) {
        protected int sizeOf(String key, Bitmap b) { return Math.max(1, b.getByteCount() / 1024); }
    };
    final LruCache<String, Bitmap> fileBitmapCache = new LruCache<String, Bitmap>(16 * 1024) {
        protected int sizeOf(String key, Bitmap b) { return Math.max(1, b.getByteCount() / 1024); }
    };
    TextView chatStatusView; ScrollView chatScroll; View chatDownButton;
    // Arbitragem de gesto do balão (mecânica do WhatsApp): depois que o
    // arrasto horizontal assume, o menu de toque longo daquele mesmo toque
    // não pode abrir junto. O prazo cobre o temporizador já agendado.
    volatile long suppressMessageMenuUntil;
    // Reconstruções de tela coalescidas: várias chamadas de refresh no
    // mesmo quadro viram uma só, e a rotação espera a configuração
    // assentar antes de trocar uma/duas colunas (sem quadro sobreposto).
    boolean refreshPending;
    // Estado preservado entre atualizações: assinatura do que está na
    // tela por aba/conversa e rolagem de cada aba. Evento que não muda
    // nada visível (presença, relay-hello, conexão) não reconstrói a
    // tela: só atualiza bolinha/cabeçalho no lugar.
    String renderedHomeSig, renderedChatSig;
    final Map<String,Integer> tabScrollY = new HashMap<String,Integer>();
    final Runnable refreshRunnable = new Runnable() { public void run() {
        refreshPending = false;
        if (!uiAlive) return;
        if ("scan".equals(screen) || "preview".equals(screen) || "onboarding".equals(screen)) return;
        if (recording && "chat".equals(screen)) { if (openChatId != null) updateChatHeader(openChatId); return; }
        if ("home".equals(screen)) {
            if (homeSignature().equals(renderedHomeSig)) { updatePresenceDots(); return; }
            showHome();
        }
        else if ("add".equals(screen) || "settings".equals(screen)) {
            // Aba aberta não reinicia por evento de rede/presença: o que
            // muda nela (toggle, perfil) atualiza no lugar ou chama a
            // tela direto, preservando a rolagem da aba.
            return;
        }
        else if ("chat".equals(screen) && openChatId != null) {
            JSONObject c = contact(openChatId); if (c == null) return;
            updateMediaTransferStates(openChatId);
            // Mudança só de status (na fila/enviada/entregue/visualizado/
            // ouvido) NÃO reconstrói a conversa: balão, cabeçalho embaixo
            // do nome e prévia dos contatos atualizam no lugar, na hora,
            // com ou sem teclado aberto. Antes o ack reconstruía a tela
            // inteira (ou esperava o teclado fechar) e o status da
            // conversa atrasava em relação à lista de contatos.
            if (chatSignature(c).equals(renderedChatSig)) {
                updateChatMessageStatuses(openChatId);
                updatePresenceDots(); return;
            }
            // Com teclado aberto, reconstruir a conversa por relay-hello,
            // presença ou reação derruba foco/IME e faz a tela pular.
            // Só mensagem nova (contagem mudou) reconstrói na hora; o
            // resto atualiza status/cabeçalho e entra quando o teclado fechar.
            if ((chatKeyboardOpen || chatComposerFocused) && messages(openChatId).length() == chatLastMsgCount) {
                chatRefreshDeferred = true;
                updateChatMessageStatuses(openChatId); return;
            }
            chatRefreshDeferred = false; showChat(c, false);
        }
    }};
    final Runnable configRefreshRunnable = new Runnable() { public void run() { refresh(); }};
    boolean chatNearBottom = true, chatComposerFocused; int chatScrollY, chatLastMsgCount, chatScrollGeneration;
    boolean chatKeyboardOpen, chatRefreshDeferred; int chatImeBottom; View chatOuterView;
    boolean restoreComposerKeyboard; String restoreComposerContactId;
    // Teclado visível de verdade é diferente de campo focado: fechar o
    // teclado (gesto/voltar) mantém o foco no campo. Antes a restauração
    // tratava foco como teclado aberto e a atualização adiada, ao entrar
    // no fechamento, reconstruía a conversa e puxava o teclado de volta.
    // composerImeWanted só vale com o IME visível (insets) ou envio com
    // ele aberto; imeRestoreGuardUntil cobre a queda do IME causada pela
    // própria reconstrução (detach do campo antigo), que não é o usuário
    // fechando o teclado.
    boolean composerImeWanted; long imeRestoreGuardUntil; int imeRestoreGeneration;
    // Última configuração que muda o layout de verdade. Abrir/fechar o
    // teclado no tablet (Android 10) dispara onConfigurationChanged por
    // screenSize, mas orientação/colunas não mudam: reconstruir por isso
    // era a "página recarregando" que derrubava o teclado.
    int lastConfigOrientation = -1, lastConfigDensity; boolean lastConfigWide; float lastConfigFontScale;
    JSONObject replyTarget; String replyContactId, chatDividerMsgId; int chatDividerCount;
    Camera qrCamera; TextureView qrPreview; TextView qrStatus; volatile boolean qrScanning, qrDecoding; long qrLastInvalidAt;
    static class Conn { Socket socket; BufferedWriter out; byte[] secret; String id; }
    interface PlainSender { void send(JSONObject plain) throws Exception; }
    final Map<String, Relay.Client> relayClients = new ConcurrentHashMap<String, Relay.Client>();
    final AtomicLong relaySelectionSeq = new AtomicLong(0);
    final Map<String, String> relayTopics = new ConcurrentHashMap<String, String>();
    final Map<String, String> relayTopicCache = new ConcurrentHashMap<String, String>();
    final Set<String> relaySeenIds = Collections.synchronizedSet(new LinkedHashSet<String>());
    final Map<String, Long> relayHelloSentAt = new ConcurrentHashMap<String, Long>();
    // Segredo ECDH por contato em cache: recalcular a cada pacote
    // (mensagem, ack, presença, pedaço de mídia) custava dezenas de ms
    // por pacote nos dois sentidos. A chave do contato não muda.
    final Map<String, byte[]> secretCache = new ConcurrentHashMap<String, byte[]>();
    // Hash da foto já mandada no hello de cada contato: hello de rotina
    // não carrega a foto de novo, só quando ela muda.
    final Map<String, String> relayHelloPhotoHash = new ConcurrentHashMap<String, String>();
    final Map<String, Long> relayHelloPhotoSentAt = new ConcurrentHashMap<String, Long>();
    final Map<String, Long> lastDirectAttempt = new ConcurrentHashMap<String, Long>();
    final Set<String> flushing = ConcurrentHashMap.newKeySet();
    final Set<String> flushingMedia = ConcurrentHashMap.newKeySet();
    final Set<String> flushAgain = ConcurrentHashMap.newKeySet();
    final Set<String> flushMediaAgain = ConcurrentHashMap.newKeySet();
    final Map<String, Long> lastOpAttempt = new ConcurrentHashMap<String, Long>();
    volatile boolean relayStarted;
    volatile int relayGeneration;
    volatile String relayStatus = "relay ainda não conectado";
    // Presença da bolinha verde: só vale com a tela do KONEX em primeiro
    // plano. Serviço em segundo plano, socket direto aberto e relay
    // recente provam recebimento, não que a pessoa está com o app aberto.
    volatile boolean appForeground;
    final String presenceSession = UUID.randomUUID().toString();
    final AtomicLong presenceSeq = new AtomicLong(0);
    final AtomicLong presenceGeneration = new AtomicLong(0);
    final Map<String,Long> lastPresenceSentAt = new ConcurrentHashMap<String,Long>();
    // Presença em memória: gravar no JSON de contatos e rejeitar por
    // sessão/sequência antiga fazia "visualizado sem online". Qualquer
    // pacote válido atualiza o instante visto; pacote atrasado de
    // segundo plano não apaga online mais novo (janela curta abaixo).
    static class PresenceState { volatile boolean foreground; volatile long seenAt; volatile long senderAt; volatile long seq; volatile String session = ""; }
    final Map<String,PresenceState> presenceStates = new ConcurrentHashMap<String,PresenceState>();
    final Handler presenceHandler = new Handler(Looper.getMainLooper());
    boolean presenceHeartbeatScheduled, presenceUiScheduled;
    final Map<String,View> presenceDots = new HashMap<String,View>();
    final Runnable presenceHeartbeat = new Runnable() { public void run() {
        if (!appForeground) { presenceHeartbeatScheduled = false; return; }
        sendPresenceAll();
        presenceHandler.postDelayed(this, 12000);
    }};
    final Runnable presenceUiTick = new Runnable() { public void run() {
        if (!uiAlive || !appForeground || (!"home".equals(screen) && !"chat".equals(screen))) { presenceUiScheduled = false; return; }
        updatePresenceDots();
        if ("chat".equals(screen) && openChatId != null) updateChatHeader(openChatId);
        presenceHandler.postDelayed(this, 5000);
    }};

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        rememberLayoutConfig(getResources().getConfiguration());
        if (Build.VERSION.SDK_INT >= 30) getWindow().setDecorFitsSystemWindows(false);
        prefs = getSharedPreferences("papo", MODE_PRIVATE);
        loadIdentity();
        uiAlive = true;
        MainActivity previous = engineOwner;
        if (previous != null && previous != this) {
            previous.uiAlive = false;
            server = previous.server; discovery = previous.discovery; running = previous.running;
            conns.putAll(previous.conns);
            drafts.putAll(previous.drafts);
            typingUntil.putAll(previous.typingUntil);
            relayClients.putAll(previous.relayClients);
            relaySelectionSeq.set(previous.relaySelectionSeq.get());
            relayTopics.putAll(previous.relayTopics);
            relayTopicCache.putAll(previous.relayTopicCache);
            synchronized (previous.relaySeenIds) { relaySeenIds.addAll(previous.relaySeenIds); }
            relayHelloSentAt.putAll(previous.relayHelloSentAt);
            secretCache.putAll(previous.secretCache);
            relayHelloPhotoHash.putAll(previous.relayHelloPhotoHash);
            presenceStates.putAll(previous.presenceStates);
            contactsCache = previous.contactsCache; contactsRawCache = previous.contactsRawCache; contactsDirty = previous.contactsDirty;
            messagesCache = previous.messagesCache; messagesRawCache = previous.messagesRawCache; messagesDirty = previous.messagesDirty;
            opsCache = previous.opsCache; opsRawCache = previous.opsRawCache; opsDirty = previous.opsDirty;
            networkCallbackRegistered = previous.networkCallbackRegistered;
            lastNotificationResult = previous.lastNotificationResult;
            relayStarted = previous.relayStarted;
            relayGeneration = previous.relayGeneration;
            relayStatus = previous.relayStatus;
            cancelledTransfers.addAll(previous.cancelledTransfers);
            flushingMedia.addAll(previous.flushingMedia);
            receivingBytes.putAll(previous.receivingBytes);
        }
        engineOwner = this;
        String openId = getIntent() == null ? null : getIntent().getStringExtra("openChatId");
        JSONObject openContact = openId == null ? null : contact(openId);
        if (openContact != null && hasProfileName()) { showChat(openContact, true); connect(openContact); }
        else showSplash();
        if (!running) startNetwork();
        repairReadReceiptsV11();
        UpdateNotifier.onLaunch(this);
        cleanupUpdateCache();
        UpdateCheckReceiver.agendar(this);
        maybeSilentUpdateCheck();
        if (getIntent() != null && getIntent().getBooleanExtra("openUpdate", false))
            openUpdateFromNotification();
    }
    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        String openId = intent == null ? null : intent.getStringExtra("openChatId");
        JSONObject openContact = openId == null ? null : contact(openId);
        if (!hasProfileName()) {
            if ("onboarding".equals(screen)) updateOnboardingStatus(); else showOnboarding();
        }
        else if (openContact != null) { showChat(openContact, true); connect(openContact); }
        else if (intent != null && intent.getBooleanExtra("openUpdate", false))
            openUpdateFromNotification();
    }
    boolean backgroundEnabled() { return prefs != null && prefs.getBoolean("backgroundService", true); }
    static synchronized MainActivity ensureEngine(Context context) {
        MainActivity existing = engineOwner;
        if (existing != null && existing.prefs != null) {
            if (existing.backgroundEnabled() && !existing.running) existing.startNetwork();
            return existing;
        }
        MainActivity headless = new MainActivity();
        headless.attachBaseContext(context.getApplicationContext());
        headless.prefs = headless.getSharedPreferences("papo", MODE_PRIVATE);
        headless.loadIdentity();
        headless.uiAlive = false;
        headless.appForeground = false;
        engineOwner = headless;
        if (headless.backgroundEnabled()) {
            headless.startNetwork();
            headless.repairReadReceiptsV11();
        }
        return headless;
    }
    void startBackgroundService() {
        // Com a tela aberta o aviso permanente fica escondido; ele só
        // aparece (mínimo e silencioso) quando o app sai da tela, que é
        // quando o Android exige o serviço em primeiro plano.
        try { KonexService.setUiForeground(this, appForeground); } catch (Exception ignored) {}
    }
    void stopBackgroundService() {
        try { stopService(new Intent(this, KonexService.class)); } catch (Exception ignored) {}
    }
    public void disableBackground() {
        prefs.edit().putBoolean("backgroundService", false).apply();
        running = false;
        closeQuiet(server); closeQuiet(discovery);
        for (Conn conn : conns.values()) closeQuiet(conn.socket);
        conns.clear();
        stopRelay();
        server = null; discovery = null;
        refresh();
    }
    public void handleNotificationReply(String contactId, String text) {
        JSONObject c = contact(contactId);
        if (c != null) sendMessage(c, text);
    }
    public void handleNotificationRead(String contactId) {
        markIncomingRead(contactId, false);
        refresh();
    }
    @Override protected void onPause() {
        flushStoresNow();
        appForeground = false;
        if (backgroundEnabled()) startBackgroundService();
        presenceHandler.removeCallbacks(presenceHeartbeat); presenceHeartbeatScheduled = false;
        sendPresenceAll(true);
        stopQrCamera(); super.onPause();
    }
    @Override protected void onResume() {
        super.onResume();
        appForeground = true;
        if ("chat".equals(screen) && openChatId != null) {
            markIncomingRead(openChatId);
            cancelNotification(openChatId);
        }
        if (!running) startNetwork();
        else if (relayOn() && relayConnectedCount() == 0) reconnectRelayNow();
        if (backgroundEnabled()) startBackgroundService();
        sendPresenceAll(true); startPresenceHeartbeat();
        if ("home".equals(screen) || "chat".equals(screen)) startPresenceUiTick();
        if ("scan".equals(screen) && qrPreview != null && qrPreview.isAvailable()) startQrCamera(qrPreview.getSurfaceTexture());
        // Voltando da categoria do Android ou do ajuste de bateria,
        // o estado muda no lugar: nada de reconstruir/voltar pro topo.
        if ("onboarding".equals(screen)) updateOnboardingStatus();
        refreshUpdateButton();
        // Só relança o instalador se acabou de voltar da tela de
        // permissão; sem esta guarda, voltar do instalador relançava
        // em loop (lição dos outros apps).
        if (aguardandoPermissaoInstalar) {
            aguardandoPermissaoInstalar = false;
            if (canInstallPackages() && pendingDownloadedApk() != null)
                launchUpdateInstaller();
        }
    }
    void startPresenceHeartbeat() {
        if (presenceHeartbeatScheduled) return;
        presenceHeartbeatScheduled = true;
        presenceHandler.postDelayed(presenceHeartbeat, 12000);
    }
    void startPresenceUiTick() {
        if (presenceUiScheduled) return;
        presenceUiScheduled = true;
        presenceHandler.postDelayed(presenceUiTick, 5000);
    }
    /**
     * Avisa os contatos se a tela está aberta agora. O carimbo é capturado
     * antes do envio assíncrono pra um pacote atrasado de segundo plano
     * nunca apagar uma presença mais nova de primeiro plano. Sem resposta
     * (app morto/sem rede), quem recebe apaga a bolinha em 45 segundos.
     */
    void stampPresence(JSONObject packet, boolean urgent) {
        try {
            packet.put("foreground", appForeground);
            packet.put("presenceAt", System.currentTimeMillis());
            packet.put("presenceSeq", presenceSeq.incrementAndGet());
            packet.put("presenceSession", presenceSession);
            if (urgent) packet.put("presenceUrgent", true);
        } catch (Exception ignored) {}
    }
    boolean presenceStampKind(String kind) {
        return "msg".equals(kind) || "ack".equals(kind) || "read".equals(kind)
                || "typing".equals(kind) || "reaction".equals(kind) || "edit".equals(kind)
                || "delete".equals(kind) || "played".equals(kind) || "profile".equals(kind)
                || "relay-hello".equals(kind) || "file-start".equals(kind) || "file-end".equals(kind);
    }
    void sendPresenceAll() { sendPresenceAll(false); }
    void sendPresenceAll(final boolean urgent) {
        if (prefs == null) return;
        final boolean foreground = appForeground;
        final long generation = presenceGeneration.incrementAndGet();
        sendPresenceAllNow(urgent, foreground);
        if (!urgent) return;
        for (final long delay : new long[]{700L, 2200L}) {
            presenceHandler.postDelayed(new Runnable() { public void run() {
                if (appForeground == foreground && presenceGeneration.get() == generation)
                    sendPresenceAllNow(true, foreground);
            }}, delay);
        }
    }
    void sendPresenceAllNow(final boolean urgent, final boolean foreground) {
        pool.execute(new Runnable() { public void run() {
            JSONArray all = contacts();
            for (int i = 0; i < all.length(); i++) {
                JSONObject c = all.optJSONObject(i);
                if (c == null || c.optBoolean("blocked")) continue;
                sendPresenceToNow(c.optString("id"), urgent, foreground);
            }
        }});
    }
    void sendPresenceTo(final String contactId, final boolean urgent) {
        if (prefs == null || contactId == null || contactId.isEmpty()) return;
        long now = System.currentTimeMillis();
        Long last = lastPresenceSentAt.get(contactId);
        if (!urgent && last != null && now - last < 3000) return;
        lastPresenceSentAt.put(contactId, now);
        final boolean foreground = appForeground;
        pool.execute(new Runnable() { public void run() {
            sendPresenceToNow(contactId, urgent, foreground);
        }});
    }
    void sendPresenceToNow(String contactId, boolean urgent, boolean foreground) {
        try {
            JSONObject presence = new JSONObject();
            presence.put("kind", "presence");
            stampPresence(presence, urgent);
            presence.put("foreground", foreground);
            presence.put("appVersion", version());
            if (relayConnectedCount() > 0) {
                try { relayPublish(contactId, presence, true); } catch (Exception ignored) {}
            }
            final Conn conn = conns.get(contactId);
            if (conn != null) {
                final JSONObject copy = presence;
                pool.execute(new Runnable() { public void run() {
                    try { sendEncrypted(conn, copy); } catch (Exception ignored) {}
                }});
            }
        } catch (Exception ignored) {}
    }
    boolean applyPresence(String id, boolean foreground, long senderAt) {
        return applyPresence(id, foreground, senderAt, 0, "");
    }
    boolean applyPresence(String id, boolean foreground, long senderAt, long seq, String session) {
        if (id == null || contact(id) == null) return false;
        PresenceState st = presenceStates.get(id);
        if (st == null) { st = new PresenceState(); presenceStates.put(id, st); }
        long now = System.currentTimeMillis();
        synchronized (st) {
            // Pacote atrasado (outro relay) dizendo segundo plano logo
            // depois de prova fresca de primeiro plano não apaga online.
            // Fora dessa janela, o estado mais recente recebido vale.
            boolean freshOnline = st.foreground && now - st.seenAt < 8000;
            if (!foreground && freshOnline && session != null && session.equals(st.session)
                    && seq > 0 && st.seq > 0 && seq < st.seq) {
                return true;
            }
            st.foreground = foreground;
            st.seenAt = now;
            if (senderAt > 0) st.senderAt = senderAt;
            if (seq > 0) st.seq = Math.max(st.seq, seq);
            if (session != null && !session.isEmpty()) st.session = session;
        }
        return true;
    }
    // Leitura feita dentro da conversa prova aplicativo aberto mesmo se
    // o carimbo de presença se perdeu/atrasou. "Marcar como lida" da
    // notificação não passa por aqui.
    void noteReadInChatPresence(String id) {
        if (id == null || contact(id) == null) return;
        PresenceState st = presenceStates.get(id);
        if (st == null) { st = new PresenceState(); presenceStates.put(id, st); }
        synchronized (st) { st.foreground = true; st.seenAt = System.currentTimeMillis(); }
        refreshPresenceUi();
    }
    boolean contactAppOpen(JSONObject c) {
        if (c == null) return false;
        PresenceState st = presenceStates.get(c.optString("id"));
        if (st != null) return st.foreground && System.currentTimeMillis() - st.seenAt < 35000;
        return c.optBoolean("presenceForeground")
                && System.currentTimeMillis() - c.optLong("presenceSeenAt") < 35000;
    }
    void updatePresenceDots() {
        for (Map.Entry<String,View> e : new ArrayList<Map.Entry<String,View>>(presenceDots.entrySet())) {
            e.getValue().setVisibility(contactAppOpen(contact(e.getKey())) ? View.VISIBLE : View.GONE);
        }
    }
    void refreshPresenceUi() {
        MainActivity owner = engineOwner;
        if (owner != null && owner != this) { owner.refreshPresenceUi(); return; }
        if (!uiAlive) return;
        runOnUiThread(new Runnable() { public void run() {
            if (!uiAlive) return;
            if ("home".equals(screen)) updatePresenceDots();
            if ("chat".equals(screen) && openChatId != null) updateChatHeader(openChatId);
        }});
    }
    @Override protected void onDestroy() { stopQrCamera(); stopPlayback();
        if (recorder != null) { try { recorder.release(); } catch (Exception ignored) {} recorder = null; recording = false; }
        uiAlive = false;
        if (!backgroundEnabled()) {
            running = false; closeQuiet(server); closeQuiet(discovery);
            for (Conn c : conns.values()) closeQuiet(c.socket);
            stopRelay();
            pool.shutdownNow();
            if (engineOwner == this) engineOwner = null;
        }
        super.onDestroy(); }

    // ---------- identidade ----------
    void loadIdentity() {
        try {
            String priv = prefs.getString("priv", ""), pub = prefs.getString("pub", "");
            KeyFactory kf = KeyFactory.getInstance("EC");
            if (priv.isEmpty() || pub.isEmpty()) {
                KeyPairGenerator g = KeyPairGenerator.getInstance("EC"); g.initialize(new ECGenParameterSpec("secp256r1"));
                identity = g.generateKeyPair();
                prefs.edit().putString("priv", b64(identity.getPrivate().getEncoded())).putString("pub", b64(identity.getPublic().getEncoded())).apply();
            } else {
                PrivateKey pk = kf.generatePrivate(new PKCS8EncodedKeySpec(Base64.decode(priv, Base64.NO_WRAP)));
                PublicKey uk = kf.generatePublic(new X509EncodedKeySpec(Base64.decode(pub, Base64.NO_WRAP)));
                identity = new KeyPair(uk, pk);
            }
            myPub = b64(identity.getPublic().getEncoded()); myId = fingerprint(myPub);
        } catch (Exception e) { throw new RuntimeException(e); }
    }
    static String b64(byte[] x) { return Base64.encodeToString(x, Base64.NO_WRAP); }
    static String fingerprint(String pub) {
        try { byte[] h = MessageDigest.getInstance("SHA-256").digest(Base64.decode(pub, Base64.NO_WRAP));
            StringBuilder s = new StringBuilder(); for (int i = 0; i < 8; i++) s.append(String.format("%02X", h[i])); return s.toString();
        } catch (Exception e) { return "????"; }
    }
    static String prettyId(String id) { StringBuilder s = new StringBuilder(); for (int i = 0; i < id.length(); i += 4) { if (i > 0) s.append(' '); s.append(id.substring(i, Math.min(i + 4, id.length()))); } return s.toString(); }
    String profileName() {
        String name = prefs == null ? "" : prefs.getString("name", "");
        return name == null ? "" : name.trim();
    }
    boolean hasProfileName() { return !profileName().isEmpty(); }
    String profilePhoto() { return prefs.getString("photo", ""); }
    static String photoHashOf(String photo) {
        if (photo == null || photo.isEmpty()) return "";
        return String.valueOf(photo.hashCode()) + ":" + photo.length();
    }
    String myPhotoHash() { return sharePhotoOn() ? photoHashOf(profilePhoto()) : ""; }
    String localIp() {
        try { Enumeration<NetworkInterface> e = NetworkInterface.getNetworkInterfaces();
            while (e.hasMoreElements()) { NetworkInterface n = e.nextElement(); if (!n.isUp() || n.isLoopback()) continue;
                Enumeration<InetAddress> a = n.getInetAddresses();
                while (a.hasMoreElements()) { InetAddress x = a.nextElement(); if (x instanceof Inet4Address && !x.isLoopbackAddress()) return x.getHostAddress(); } }
        } catch (Exception ignored) {}
        return "127.0.0.1";
    }
    String inviteCode() {
        try { JSONObject o = new JSONObject(); o.put("v", 1); o.put("app", "konex"); o.put("name", profileName());
            o.put("pub", myPub); o.put("ip", localIp()); o.put("port", PORT);
            return "KONEX1:" + Base64.encodeToString(o.toString().getBytes("UTF-8"), Base64.URL_SAFE | Base64.NO_WRAP);
        } catch (Exception e) { return ""; }
    }

    // ---------- dados ----------
    void scheduleStoreWrite() {
        if (!storeWriteScheduled.compareAndSet(false, true)) return;
        pool.execute(new Runnable() { public void run() {
            try { Thread.sleep(250); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            storeWriteScheduled.set(false);
            flushStoresNow();
            if (contactsDirty || messagesDirty || opsDirty) scheduleStoreWrite();
        }});
    }
    void flushStoresNow() {
        if (prefs == null) return;
        synchronized (storeLock) {
            try {
                SharedPreferences.Editor e = prefs.edit();
                boolean any = false;
                if (contactsDirty && contactsCache != null) { String raw = contactsCache.toString(); contactsRawCache = raw; e.putString("contacts", raw); contactsDirty = false; any = true; }
                if (messagesDirty && messagesCache != null) { String raw = messagesCache.toString(); messagesRawCache = raw; e.putString("messages", raw); messagesDirty = false; any = true; }
                if (opsDirty && opsCache != null) { String raw = opsCache.toString(); opsRawCache = raw; e.putString("ops", raw); opsDirty = false; any = true; }
                if (any) e.apply();
            } catch (Exception ignored) {}
        }
    }
    JSONArray contacts() {
        if (contactsCache != null && contactsDirty) return contactsCache;
        String raw = prefs.getString("contacts", "[]");
        if (contactsCache != null && raw.equals(contactsRawCache)) return contactsCache;
        try { contactsCache = new JSONArray(raw); } catch (Exception e) { contactsCache = new JSONArray(); }
        contactsRawCache = raw;
        return contactsCache;
    }
    void saveContacts(JSONArray a) {
        contactsCache = a; contactsDirty = true; scheduleStoreWrite();
    }
    JSONObject contact(String id) { JSONArray a = contacts(); for (int i = 0; i < a.length(); i++) { JSONObject c = a.optJSONObject(i); if (c != null && id.equals(c.optString("id"))) return c; } return null; }
    String contactName(JSONObject c) {
        if (c == null) return "Contato";
        String local = c.optString("localName").trim();
        return local.isEmpty() ? c.optString("name", "Contato") : local;
    }
    void renameContactDialog(final JSONObject c) {
        if (c == null) return;
        LinearLayout body = new LinearLayout(this); body.setOrientation(LinearLayout.VERTICAL);
        body.addView(text("Este nome aparece somente neste aparelho: na lista, na conversa e nas notificações. "
            + "Não altera o perfil do contato nem é enviado para o contato. Nome no perfil do contato: " + c.optString("name") + ".", 14, MUT, false));
        final EditText field = input("Nome do contato");
        field.setText(contactName(c));
        field.setSelection(field.getText().length());
        body.addView(field);
        final AlertDialog d = houseDialog("Renomear contato", body);
        Button save = button("Salvar nome", true);
        save.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
            String value = field.getText().toString().trim();
            setContactField(c.optString("id"), "localName",
                value.equals(c.optString("name")) ? "" : value);
            d.dismiss();
            toast(value.isEmpty() ? "Nome do perfil do contato restaurado" : "Contato renomeado somente neste aparelho");
            JSONObject cc = contact(c.optString("id"));
            if (cc != null && cc.optString("id").equals(openChatId)) showChat(cc, false); else showHome();
        }});
        body.addView(save);
        Button reset = button("Usar nome do perfil do contato", false);
        reset.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
            setContactField(c.optString("id"), "localName", "");
            d.dismiss(); toast("Nome do perfil do contato restaurado");
            JSONObject cc = contact(c.optString("id"));
            if (cc != null && cc.optString("id").equals(openChatId)) showChat(cc, false); else showHome();
        }});
        body.addView(reset);
        Button cancel = button("Cancelar", false);
        cancel.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { d.dismiss(); } });
        body.addView(cancel);
        d.show();
    }
    JSONObject upsertContact(String pub, String name, String ip, int port, String photo) {
        String id = fingerprint(pub); JSONArray a = contacts(); JSONObject found = null;
        for (int i = 0; i < a.length(); i++) { JSONObject c = a.optJSONObject(i); if (c != null && id.equals(c.optString("id"))) found = c; }
        try {
            if (found == null) { found = new JSONObject(); found.put("id", id); a.put(found); }
            found.put("pub", pub); if (name != null && !name.isEmpty()) found.put("name", name);
            if (ip != null && !ip.isEmpty()) found.put("ip", ip); if (port > 0) found.put("port", port);
            if (photo != null && !photo.isEmpty()) found.put("photo", photo);
            if (!found.has("name")) found.put("name", "Contato");
        } catch (Exception ignored) {}
        saveContacts(a); return found;
    }
    JSONObject allMessages() {
        if (messagesCache != null && messagesDirty) return messagesCache;
        String raw = prefs.getString("messages", "{}");
        if (messagesCache != null && raw.equals(messagesRawCache)) return messagesCache;
        try { messagesCache = new JSONObject(raw); } catch (Exception e) { messagesCache = new JSONObject(); }
        messagesRawCache = raw;
        return messagesCache;
    }
    void saveAllMessages(JSONObject all) {
        messagesCache = all; messagesDirty = true; scheduleStoreWrite();
    }
    JSONArray messages(String id) { JSONArray a = allMessages().optJSONArray(id); return a == null ? new JSONArray() : a; }
    void addMessage(String contactId, JSONObject m) {
      synchronized (storeLock) {
        try { JSONObject all = allMessages(); JSONArray a = all.optJSONArray(contactId); if (a == null) a = new JSONArray();
            for (int i = 0; i < a.length(); i++) if (m.optString("id").equals(a.optJSONObject(i).optString("id"))) return;
            a.put(m); all.put(contactId, a); saveAllMessages(all);
        } catch (Exception ignored) {}
      }
    }
    void setMessageStatus(String contactId, String msgId, String status) {
        try { JSONObject all = allMessages(); JSONArray a = all.optJSONArray(contactId); if (a == null) return;
            for (int i = 0; i < a.length(); i++) { JSONObject m = a.optJSONObject(i); if (msgId.equals(m.optString("id"))) m.put("status", status); }
            all.put(contactId, a); saveAllMessages(all);
        } catch (Exception ignored) {}
    }
    interface MsgEdit { void apply(JSONObject m) throws Exception; }
    boolean updateMessage(String contactId, String msgId, MsgEdit edit) {
      synchronized (storeLock) {
        try { JSONObject all = allMessages(); JSONArray a = all.optJSONArray(contactId); if (a == null) return false;
            boolean found = false;
            for (int i = 0; i < a.length(); i++) { JSONObject m = a.optJSONObject(i); if (m != null && msgId.equals(m.optString("id"))) { edit.apply(m); found = true; } }
            if (found) { all.put(contactId, a); saveAllMessages(all); }
            return found;
        } catch (Exception e) { return false; }
      }
    }
    JSONObject findMessage(String contactId, String msgId) {
        JSONArray a = messages(contactId);
        for (int i = 0; i < a.length(); i++) { JSONObject m = a.optJSONObject(i); if (m != null && msgId.equals(m.optString("id"))) return m; }
        return null;
    }
    void removeMessageLocal(String contactId, String msgId) {
      synchronized (storeLock) {
        try { JSONObject all = allMessages(); JSONArray a = all.optJSONArray(contactId); if (a == null) return;
            JSONArray out = new JSONArray();
            for (int i = 0; i < a.length(); i++) { JSONObject m = a.optJSONObject(i); if (m != null && !msgId.equals(m.optString("id"))) out.put(m); }
            all.put(contactId, out); saveAllMessages(all);
        } catch (Exception ignored) {}
      }
    }
    int unreadCount(String contactId) {
        int n = 0; JSONArray a = messages(contactId);
        for (int i = 0; i < a.length(); i++) { JSONObject m = a.optJSONObject(i); if (m != null && !m.optBoolean("mine") && !m.optBoolean("read")) n++; }
        return n;
    }
    boolean readReceiptsOn() { return prefs.getBoolean("readReceipts", true); }
    boolean notifOn() { return prefs.getBoolean("notifOn", true); }
    boolean notifNameOn() { return prefs.getBoolean("notifName", true); }
    boolean notifPreviewOn() { return prefs.getBoolean("notifPreview", true); }
    boolean notifPhotoOn() { return prefs.getBoolean("notifPhoto", true); }
    boolean notifSoundOn() { return prefs.getBoolean("notifSound", true); }
    boolean notifVibrateOn() { return prefs.getBoolean("notifVibrate", true); }
    boolean sendVibrateOn() { return prefs.getBoolean("sendVibrate", true); }
    boolean gestureVibrateOn() { return prefs.getBoolean("gestureVibrate", true); }
    // Vibração no espírito do WhatsApp: curta e discreta nos gestos e ao
    // enviar, padrão duplo ao receber. Cada comportamento tem seu liga/
    // desliga nas configurações; desligado, nada vibra por aquele caminho.
    void vibratePattern(long[] pattern) {
        try {
            android.os.Vibrator vib;
            if (Build.VERSION.SDK_INT >= 31) {
                android.os.VibratorManager vm = (android.os.VibratorManager) getSystemService(VIBRATOR_MANAGER_SERVICE);
                vib = vm == null ? null : vm.getDefaultVibrator();
            } else vib = (android.os.Vibrator) getSystemService(VIBRATOR_SERVICE);
            if (vib == null || !vib.hasVibrator()) return;
            vib.vibrate(android.os.VibrationEffect.createWaveform(pattern, -1));
        } catch (Exception ignored) {}
    }
    void vibrateSend() { if (sendVibrateOn()) vibratePattern(new long[]{0, 18}); }
    void vibrateReceive() { if (notifVibrateOn()) vibratePattern(new long[]{0, 70, 60, 70}); }
    void vibrateGesture() { if (gestureVibrateOn()) vibratePattern(new long[]{0, 22}); }
    void vibrateLongPress() { if (gestureVibrateOn()) vibratePattern(new long[]{0, 32}); }
    void vibrateRecordStart() { if (gestureVibrateOn()) vibratePattern(new long[]{0, 38}); }
    void vibrateRecordLock() { if (gestureVibrateOn()) vibratePattern(new long[]{0, 28, 55, 28}); }
    void vibrateRecordCancel() { if (gestureVibrateOn()) vibratePattern(new long[]{0, 55}); }
    boolean typingShareOn() { return prefs.getBoolean("typingShare", true); }
    boolean sharePhotoOn() { return prefs.getBoolean("sharePhoto", true); }
    void setContactFields(String id, Object... kv) {
        try { JSONArray a = contacts();
            for (int i = 0; i < a.length(); i++) { JSONObject c = a.optJSONObject(i);
                if (c != null && id.equals(c.optString("id")))
                    for (int j = 0; j + 1 < kv.length; j += 2) c.put(String.valueOf(kv[j]), kv[j + 1]); }
            saveContacts(a);
        } catch (Exception ignored) {}
    }
    void setContactField(String id, String key, Object value) {
        try { JSONArray a = contacts();
            for (int i = 0; i < a.length(); i++) { JSONObject c = a.optJSONObject(i); if (c != null && id.equals(c.optString("id"))) c.put(key, value); }
            saveContacts(a);
        } catch (Exception ignored) {}
    }
    boolean peerChat2(String contactId) { JSONObject c = contact(contactId); return c != null && c.optBoolean("chat2"); }
    boolean peerMedia(String contactId) { JSONObject c = contact(contactId); return c != null && c.optBoolean("media"); }
    JSONObject allOps() {
        if (opsCache != null && opsDirty) return opsCache;
        String raw = prefs.getString("ops", "{}");
        if (opsCache != null && raw.equals(opsRawCache)) return opsCache;
        try { opsCache = new JSONObject(raw); } catch (Exception e) { opsCache = new JSONObject(); }
        opsRawCache = raw;
        return opsCache;
    }
    JSONArray ops(String contactId) { JSONArray a = allOps().optJSONArray(contactId); return a == null ? new JSONArray() : a; }
    void saveOps(String contactId, JSONArray a) {
        try { JSONObject all = allOps(); all.put(contactId, a); opsCache = all; opsDirty = true; scheduleStoreWrite(); } catch (Exception ignored) {}
    }
    void queueOp(String contactId, JSONObject op) {
      synchronized (storeLock) {
        try { if (op.optString("opId").isEmpty()) op.put("opId", UUID.randomUUID().toString()); } catch (Exception ignored) {}
        JSONArray a = ops(contactId);
        // confirmação de entrega da mesma mensagem: mantém a pendente
        // (mesmo opId) em vez de acumular cópias a cada reenvio
        if ("ack".equals(op.optString("kind"))) {
            for (int i = 0; i < a.length(); i++) { JSONObject o = a.optJSONObject(i);
                if (o != null && "ack".equals(o.optString("kind"))
                        && op.optString("id").equals(o.optString("id"))) {
                    try { op.put("opId", o.optString("opId")); } catch (Exception ignored) {}
                    return;
                } }
        }
        // perfil (foto) pendente: um só, o mais novo substitui o velho
        // em vez de acumular cópias grandes da foto na fila
        if ("profile".equals(op.optString("kind"))) {
            for (int i = 0; i < a.length(); i++) { JSONObject o = a.optJSONObject(i);
                if (o != null && "profile".equals(o.optString("kind"))) {
                    try { op.put("opId", o.optString("opId")); a.put(i, op); saveOps(contactId, a); }
                    catch (Exception ignored) {}
                    return;
                } }
        }
        // confirmação de leitura: funde com a pendente em vez de acumular
        if ("read".equals(op.optString("kind"))) {
            for (int i = 0; i < a.length(); i++) { JSONObject o = a.optJSONObject(i);
                if (o != null && "read".equals(o.optString("kind"))) {
                    try { JSONArray ids = o.optJSONArray("ids"); if (ids == null) ids = new JSONArray();
                        JSONArray add = op.optJSONArray("ids");
                        if (add != null) for (int j = 0; j < add.length(); j++) {
                            boolean has = false; for (int k = 0; k < ids.length(); k++) if (add.optString(j).equals(ids.optString(k))) has = true;
                            if (!has) ids.put(add.optString(j));
                        }
                        o.put("ids", ids); o.put("opId", UUID.randomUUID().toString()); a.put(i, o); saveOps(contactId, a); return;
                    } catch (Exception ignored) {}
                } }
        }
        a.put(op); saveOps(contactId, a);
      }
    }
    boolean sendControl(String contactId, JSONObject op) {
        queueOp(contactId, op);
        // Direto E relay ao mesmo tempo: socket meio-aberto aceita a
        // escrita local e a confirmação nunca chega, deixando o outro
        // lado em "na fila/enviada" mesmo com a mensagem já recebida.
        // A op é idempotente (opId) e só sai da fila com o op-ack.
        boolean sent = false;
        if (relayConnectedCount() > 0) {
            try { relayPublish(contactId, op, false); sent = true; } catch (Exception ignored) {}
        }
        final Conn conn = conns.get(contactId);
        if (conn != null && peerChat2(contactId)) {
            final JSONObject copy = op;
            pool.execute(new Runnable() { public void run() {
                try { sendEncrypted(conn, copy); } catch (Exception ignored) {}
            }});
            sent = true;
        }
        return sent;
    }
    void removeOp(String contactId, String opId) {
        if (opId == null || opId.isEmpty()) return;
        synchronized (storeLock) {
            JSONArray a = ops(contactId); JSONArray out = new JSONArray();
            for (int i = 0; i < a.length(); i++) { JSONObject o = a.optJSONObject(i);
                if (o != null && !opId.equals(o.optString("opId"))) out.put(o); }
            saveOps(contactId, out);
        }
    }
    void markIncomingRead(String contactId) { markIncomingRead(contactId, true); }
    void markIncomingRead(String contactId, boolean inChat) {
        final JSONArray ids = new JSONArray();
        synchronized (storeLock) {
        try { JSONObject all = allMessages(); JSONArray a = all.optJSONArray(contactId); if (a == null) return;
            for (int i = 0; i < a.length(); i++) { JSONObject m = a.optJSONObject(i);
                if (m != null && !m.optBoolean("mine") && !m.optBoolean("read")) { m.put("read", true); ids.put(m.optString("id")); } }
            all.put(contactId, a); saveAllMessages(all);
        } catch (Exception ignored) {}
        }
        if (ids.length() > 0 && readReceiptsOn()) {
            try { JSONObject op = new JSONObject(); op.put("kind", "read"); op.put("ids", ids); op.put("readInChat", inChat); sendControl(contactId, op); } catch (Exception ignored) {}
        }
    }
    /**
     * Reparo único da v0.11: na v0.10 o visualizado era envio único pelo
     * relay preferido; se ele se perdia, o outro lado ficava em "entregue"
     * pra sempre, porque aqui a mensagem já constava lida e nada reenviava.
     * Reafirma o visualizado das últimas mensagens já lidas como op
     * persistente, que só sai da fila com o op-ack do outro aparelho.
     */
    void repairReadReceiptsV11() {
        if (prefs.getBoolean("readRepairV11", false) || !readReceiptsOn()) return;
        prefs.edit().putBoolean("readRepairV11", true).apply();
        pool.execute(new Runnable() { public void run() {
            JSONArray all = contacts();
            for (int i = 0; i < all.length(); i++) {
                JSONObject c = all.optJSONObject(i);
                if (c == null || c.optBoolean("blocked")) continue;
                String contactId = c.optString("id");
                JSONArray a = messages(contactId);
                JSONArray ids = new JSONArray();
                for (int j = Math.max(0, a.length() - 200); j < a.length(); j++) {
                    JSONObject m = a.optJSONObject(j);
                    if (m != null && !m.optBoolean("mine") && m.optBoolean("read")
                            && !m.optString("id").isEmpty()) ids.put(m.optString("id"));
                }
                if (ids.length() > 0) {
                    try { JSONObject op = new JSONObject(); op.put("kind", "read"); op.put("ids", ids);
                        sendControl(contactId, op); } catch (Exception ignored) {}
                }
            }
        }});
    }

    // ---------- rede direta ----------
    void registerNetworkCallback() {
        if (networkCallbackRegistered) return;
        try {
            ConnectivityManager cm = (ConnectivityManager) getApplicationContext()
                    .getSystemService(CONNECTIVITY_SERVICE);
            if (cm == null) return;
            cm.registerDefaultNetworkCallback(new ConnectivityManager.NetworkCallback() {
                public void onAvailable(Network network) {
                    // Rede voltou/trocou: conexões relay antigas podem
                    // estar meio-abertas. Fecha para reconectar já, em
                    // vez de esperar watchdog e mensagens caírem em rajada.
                    MainActivity e = engine();
                    if (e != null && e.running && e.relayOn()) e.reconnectRelayNow();
                }
                public void onLost(Network network) {
                    MainActivity e = engine();
                    if (e != null) e.onRelayState("", false);
                }
            });
            networkCallbackRegistered = true;
        } catch (Exception ignored) {}
    }
    void reconnectRelayNow() {
        if (!relayOn()) return;
        if (!relayStarted) { startRelay(); return; }
        final java.util.List<Relay.Client> old = new ArrayList<Relay.Client>(relayClients.values());
        if (old.isEmpty()) return;
        pool.execute(new Runnable() { public void run() {
            for (Relay.Client client : old) {
                try { client.close(); } catch (Exception ignored) {}
            }
            try { Thread.sleep(600); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            sendPresenceAll(true);
            flushAllQueues(true);
        }});
    }
    void startNetwork() {
        running = true;
        registerNetworkCallback();
        startRelay();
        pool.execute(new Runnable() { public void run() {
            try { server = new ServerSocket(PORT); setStatus("Conexão direta ativa em " + localIp() + ":" + PORT);
                while (running) { final Socket s = server.accept(); pool.execute(new Runnable() { public void run() { handle(s, null); } }); }
            } catch (Exception e) { if (running) setStatus("Porta de conexão direta indisponível: " + e.getMessage()); }
        }});
        pool.execute(new Runnable() { public void run() {
            try { discovery = new DatagramSocket(DISCOVERY_PORT); discovery.setBroadcast(true); byte[] buf = new byte[8192];
                while (running) { DatagramPacket p = new DatagramPacket(buf, buf.length); discovery.receive(p);
                    String txt = new String(p.getData(), 0, p.getLength(), "UTF-8");
                    if ((txt.startsWith("KONEX_DISCOVER") || txt.startsWith("PAPODIRETO_DISCOVER")) && !txt.contains(myId)) {
                        byte[] out = ("KONEX_HERE " + inviteCode()).getBytes("UTF-8");
                        discovery.send(new DatagramPacket(out, out.length, p.getAddress(), p.getPort()));
                        byte[] legacy = ("PAPODIRETO_HERE " + inviteCode()).getBytes("UTF-8");
                        discovery.send(new DatagramPacket(legacy, legacy.length, p.getAddress(), p.getPort()));
                    } else if (txt.startsWith("KONEX_HERE ") || txt.startsWith("PAPODIRETO_HERE ")) {
                        JSONObject c = parseInvite(txt.substring(txt.indexOf(' ') + 1).trim());
                        if (c != null) {
                            long now = System.currentTimeMillis();
                            if (!c.optString("id").equals(lastDiscoveryId) || now - lastDiscoveryAt > 3000) {
                                lastDiscoveryId = c.optString("id"); lastDiscoveryAt = now;
                                toast("Contato encontrado na rede: " + contactName(c) + ""); refresh();
                            }
                        }
                    }
                }
            } catch (Exception ignored) {}
        }});
    }
    JSONObject parseInvite(String code) {
        try { String raw = code.trim(); int i = raw.indexOf("KONEX1:");
            if (i >= 0) raw = raw.substring(i + 7);
            else { i = raw.indexOf("PAPODIRETO1:"); if (i >= 0) raw = raw.substring(i + 12); }
            JSONObject o = new JSONObject(new String(Base64.decode(raw, Base64.URL_SAFE), "UTF-8"));
            if (!"konex".equals(o.optString("app")) && !"papo-direto".equals(o.optString("app"))) return null;
            if (myId.equals(fingerprint(o.optString("pub")))) return null;
            JSONObject added = upsertContact(o.optString("pub"), o.optString("name"), o.optString("ip"), o.optInt("port", PORT), "");
            rebuildRelayTopics();
            sendRelayHello(added.optString("id"), true);
            return added;
        } catch (Exception e) { return null; }
    }
    void discover() {
        pool.execute(new Runnable() { public void run() {
            try { DatagramSocket s = new DatagramSocket(); s.setBroadcast(true);
                byte[] out = ("KONEX_DISCOVER " + myId).getBytes("UTF-8");
                s.send(new DatagramPacket(out, out.length, InetAddress.getByName("255.255.255.255"), DISCOVERY_PORT));
                byte[] legacy = ("PAPODIRETO_DISCOVER " + myId).getBytes("UTF-8");
                s.send(new DatagramPacket(legacy, legacy.length, InetAddress.getByName("255.255.255.255"), DISCOVERY_PORT)); s.close();
                toast("Procurando contatos na mesma rede...");
            } catch (Exception e) { toast("Não foi possível concluir a busca: " + e.getMessage()); }
        }});
    }
    JSONObject hello() throws Exception {
        JSONObject o = new JSONObject(); o.put("type", "hello"); o.put("name", profileName()); o.put("pub", myPub);
        o.put("ip", localIp()); o.put("port", PORT); o.put("photo", sharePhotoOn() ? profilePhoto() : "");
        o.put("photoHash", myPhotoHash());
        o.put("chat2", true); o.put("voice", true); o.put("sticker", true); o.put("media", true); o.put("relay", relayOn());
        stampPresence(o, false);
        o.put("appVersion", version()); return o;
    }
    byte[] secretFor(String otherPub) throws Exception {
        byte[] cached = secretCache.get(otherPub);
        if (cached != null) return cached;
        PublicKey uk = KeyFactory.getInstance("EC").generatePublic(new X509EncodedKeySpec(Base64.decode(otherPub, Base64.NO_WRAP)));
        KeyAgreement ka = KeyAgreement.getInstance("ECDH"); ka.init(identity.getPrivate()); ka.doPhase(uk, true);
        MessageDigest md = MessageDigest.getInstance("SHA-256"); md.update(ka.generateSecret());
        String a = myPub.compareTo(otherPub) < 0 ? myPub + otherPub : otherPub + myPub; md.update(a.getBytes("UTF-8"));
        byte[] secret = md.digest();
        secretCache.put(otherPub, secret);
        return secret;
    }
    void handle(Socket socket, String expectedId) {
        Conn conn = new Conn(); conn.socket = socket;
        try {
            socket.setSoTimeout(15000);
            BufferedReader in = new BufferedReader(new InputStreamReader(socket.getInputStream(), "UTF-8"));
            conn.out = new BufferedWriter(new OutputStreamWriter(socket.getOutputStream(), "UTF-8"));
            conn.out.write(hello().toString()); conn.out.newLine(); conn.out.flush();
            String first = in.readLine(); if (first == null) throw new IOException("sem hello");
            JSONObject h = new JSONObject(first); String pub = h.optString("pub"); String id = fingerprint(pub);
            if (expectedId != null && !expectedId.equals(id)) throw new IOException("identidade diferente do convite");
            JSONObject known = contact(id);
            if (known != null && known.optBoolean("blocked")) throw new IOException("contato bloqueado");
            JSONObject c = upsertContact(pub, h.optString("name"), socket.getInetAddress().getHostAddress(), h.optInt("port", PORT), h.optString("photo"));
            setContactFields(id, "chat2", h.optBoolean("chat2"), "voice", h.optBoolean("voice"),
                    "sticker", h.optBoolean("sticker"), "media", h.optBoolean("media"),
                    "relay", h.optBoolean("relay"), "photo", h.optString("photo"),
                    "lastDirect", System.currentTimeMillis());
            applyPresence(id, h.optBoolean("foreground", false), h.optLong("presenceAt"),
                    h.optLong("presenceSeq"), h.optString("presenceSession"));
            c = contact(id);
            conn.id = id; conn.secret = secretFor(pub); conns.put(id, conn);
            if (h.has("photoHash")) { try { JSONObject pa = new JSONObject();
                pa.put("kind", "profile-ack"); pa.put("photoHash", h.optString("photoHash"));
                sendEncrypted(conn, pa); } catch (Exception ignored) {} }
            rebuildRelayTopics(); sendRelayHello(id, true);
            socket.setSoTimeout(0); setStatus("Conexão direta ativa com " + contactName(c)); refresh();
            sendPresenceTo(id, true); flushQueue(id);
            String line;
            while (running && (line = in.readLine()) != null) {
                JSONObject env = new JSONObject(line); if (!"enc".equals(env.optString("type"))) continue;
                JSONObject m = new JSONObject(decrypt(conn.secret, env));
                handlePlain(id, c, pub, m, directSender(conn), false);
            }
        } catch (Exception e) { if (conn.id != null) setStatus("Conexão direta encerrada"); }
        finally { if (conn.id != null) { typingUntil.remove(conn.id); setContactField(conn.id, "lastDirect", System.currentTimeMillis());
                if (conns.get(conn.id) == conn) conns.remove(conn.id); } closeQuiet(socket); refresh(); }
    }
    PlainSender directSender(final Conn conn) {
        return new PlainSender() { public void send(JSONObject plain) throws Exception { sendEncrypted(conn, plain); } };
    }
    PlainSender relaySender(final String contactId) {
        return new PlainSender() { public void send(JSONObject plain) throws Exception { relayPublish(contactId, plain, false); } };
    }
    void handlePlain(String id, JSONObject c, String pub, JSONObject m, PlainSender sender, boolean viaRelay) throws Exception {
        String kind = m.optString("kind");
        if (m.has("foreground") && applyPresence(id, m.optBoolean("foreground", false),
                m.optLong("presenceAt"), m.optLong("presenceSeq"), m.optString("presenceSession"))) {
            refreshPresenceUi();
        }
        if (!m.optString("opId").isEmpty() && ("ack".equals(kind) || "read".equals(kind) || "reaction".equals(kind)
                || "edit".equals(kind) || "delete".equals(kind) || "played".equals(kind) || "profile".equals(kind))) {
            try { JSONObject oa = new JSONObject(); oa.put("kind", "op-ack"); oa.put("opId", m.optString("opId")); sender.send(oa); }
            catch (Exception ignored) {}
        }
    if ("msg".equals(m.optString("kind"))) {
        boolean open = appForeground && id.equals(openChatId) && "chat".equals(screen);
        JSONObject stored = new JSONObject(); stored.put("id", m.optString("id")); stored.put("ts", m.optLong("ts"));
        stored.put("text", m.optString("text")); stored.put("mine", false); stored.put("status", "recebida");
        if (m.optBoolean("forwarded")) stored.put("forwarded", true);
        stored.put("read", open);
        if (!m.optString("replyId").isEmpty()) { stored.put("replyId", m.optString("replyId"));
            stored.put("replyText", m.optString("replyText")); stored.put("replyMine", !m.optBoolean("replyMine")); }
        JSONObject existingMsg = findMessage(id, m.optString("id"));
        boolean existed = existingMsg != null;
        boolean alreadyRead = existingMsg != null && existingMsg.optBoolean("read");
        addMessage(id, stored);
        if (open && existed) updateMessage(id, m.optString("id"), new MsgEdit() {
            public void apply(JSONObject mm) throws Exception { mm.put("read", true); } });
        // Entregue/visualizado como ops persistentes: ficam na fila e são
        // reenviadas até o op-ack voltar, em vez de um envio único que,
        // se o relay perdesse, deixava o outro lado em "enviada" pra sempre.
        JSONObject ack = new JSONObject(); ack.put("kind", "ack"); ack.put("id", m.optString("id"));
        sendControl(id, ack);
        if ((open || alreadyRead) && readReceiptsOn()) { JSONObject rd = new JSONObject(); rd.put("kind", "read");
            rd.put("ids", new JSONArray().put(m.optString("id"))); rd.put("readInChat", open); sendControl(id, rd); }
        if (!open && !existed) notifyMessage(id, contactName(c), m.optString("text"));
        else if (!existed && appForeground && !(c != null && (c.optBoolean("muted") || c.optBoolean("blocked")))) vibrateReceive();
        typingUntil.remove(id);
        refresh();
    } else if ("ack".equals(m.optString("kind"))) {
        updateMessage(id, m.optString("id"), new MsgEdit() { public void apply(JSONObject mm) throws Exception {
            String cur = mm.optString("status");
            if (!"lida".equals(cur) && !"cancelada".equals(cur)) mm.put("status", "entregue");
            if (mm.optLong("deliveredAt") == 0) mm.put("deliveredAt", System.currentTimeMillis());
        }});
        refresh();
    } else if ("read".equals(m.optString("kind"))) {
        if (m.optBoolean("readInChat")) noteReadInChatPresence(id);
        JSONArray ids = m.optJSONArray("ids");
        if (ids != null && ids.length() > 0) {
            java.util.Set<String> wanted = new java.util.HashSet<String>();
            for (int i = 0; i < ids.length(); i++) wanted.add(ids.optString(i));
            synchronized (storeLock) {
                try { JSONObject all = allMessages(); JSONArray a = all.optJSONArray(id);
                    if (a != null) {
                        for (int i = 0; i < a.length(); i++) { JSONObject mm = a.optJSONObject(i);
                            if (mm != null && wanted.contains(mm.optString("id"))
                                    && !"cancelada".equals(mm.optString("status"))) {
                                mm.put("status", "lida"); mm.put("readAt", System.currentTimeMillis());
                                if (mm.optLong("deliveredAt") == 0) mm.put("deliveredAt", System.currentTimeMillis());
                            } }
                        all.put(id, a); saveAllMessages(all);
                    }
                } catch (Exception ignored) {}
            }
        }
        refresh();
    } else if ("typing".equals(m.optString("kind"))) {
        if (m.optBoolean("on")) typingUntil.put(id, System.currentTimeMillis() + 4500); else typingUntil.remove(id);
        updateChatHeader(id);
    } else if ("reaction".equals(m.optString("kind"))) {
        final String emoji = m.optString("emoji");
        updateMessage(id, m.optString("id"), new MsgEdit() { public void apply(JSONObject mm) throws Exception { mm.put("reactionTheirs", emoji); } });
        refresh();
    } else if ("edit".equals(m.optString("kind"))) {
        final String newText = m.optString("text");
        updateMessage(id, m.optString("id"), new MsgEdit() { public void apply(JSONObject mm) throws Exception {
            if (!mm.optBoolean("deleted")) { mm.put("text", newText); mm.put("edited", true); } } });
        if (id.equals(openChatId) && "chat".equals(screen) && readReceiptsOn()) {
            JSONObject rd = new JSONObject(); rd.put("kind", "read");
            rd.put("ids", new JSONArray().put(m.optString("id"))); rd.put("readInChat", true); sendControl(id, rd);
        }
        refresh();
    } else if ("delete".equals(m.optString("kind"))) {
        JSONObject deletedMsg = findMessage(id, m.optString("id"));
        if (deletedMsg != null) deleteMessageFile(deletedMsg);
        updateMessage(id, m.optString("id"), new MsgEdit() { public void apply(JSONObject mm) throws Exception {
            mm.put("deleted", true); mm.put("text", ""); mm.put("reactionMine", ""); mm.put("reactionTheirs", ""); } });
        refresh();
    }
    else if ("played".equals(m.optString("kind"))) {
        updateMessage(id, m.optString("id"), new MsgEdit() { public void apply(JSONObject mm) throws Exception {
            if ("cancelada".equals(mm.optString("status"))) return;
            mm.put("playedAt", System.currentTimeMillis());
            mm.put("status", "lida");
            if (mm.optLong("readAt") == 0) mm.put("readAt", System.currentTimeMillis());
            if (mm.optLong("deliveredAt") == 0) mm.put("deliveredAt", System.currentTimeMillis());
        }});
        refresh();
    } else if ("file-start".equals(m.optString("kind"))) {
        handleFileStart(id, c, m);
    } else if ("file-chunk".equals(m.optString("kind"))) {
        handleFileChunk(id, m);
    } else if ("file-end".equals(m.optString("kind"))) {
        handleFileEnd(id, c, sender, m);
    } else if ("file-cancel".equals(m.optString("kind"))) {
        cancelledTransfers.add(m.optString("id"));
        JSONObject existing = findMessage(id, m.optString("id"));
        if (existing != null && !existing.optBoolean("mine")) {
            deleteMessageFile(existing);
            updateMessage(id, m.optString("id"), new MsgEdit() { public void apply(JSONObject mm) throws Exception {
                mm.put("status", "cancelada"); mm.put("progress", 0); } });
        }
        refresh();
    }
    else if ("presence".equals(m.optString("kind"))) {
        if (applyPresence(id, m.optBoolean("foreground", false), m.optLong("presenceAt"),
                m.optLong("presenceSeq"), m.optString("presenceSession"))) refreshPresenceUi();
    }
    else if ("relay-hello".equals(m.optString("kind"))) {
        upsertContact(pub, m.optString("name"), m.optString("ip"), m.optInt("port", PORT), null);
        // Hello de rotina não carrega foto (só até o outro confirmar):
        // ausência do campo mantém a foto salva; campo presente vazio é
        // remoção. Uma gravação só, não seis.
        if (m.has("photo")) setContactFields(id, "chat2", m.optBoolean("chat2"),
                "voice", m.optBoolean("voice"), "sticker", m.optBoolean("sticker"),
                "media", m.optBoolean("media"), "relay", true,
                "photo", m.optString("photo"), "lastRelay", System.currentTimeMillis());
        else setContactFields(id, "chat2", m.optBoolean("chat2"),
                "voice", m.optBoolean("voice"), "sticker", m.optBoolean("sticker"),
                "media", m.optBoolean("media"), "relay", true,
                "lastRelay", System.currentTimeMillis());
        applyPresence(id, m.optBoolean("foreground", false), m.optLong("presenceAt"),
                m.optLong("presenceSeq"), m.optString("presenceSession"));
        // Foto: confirma a que já tenho; se o hello anuncia uma foto que
        // não tenho (contato novo, hello com foto perdido), pede o perfil.
        // Antes o remetente marcava "já mandei" antes de publicar: se
        // aquele hello se perdia, a foto nunca mais ia pro contato novo.
        if (m.has("photoHash")) {
            String want = m.optString("photoHash");
            JSONObject me = contact(id);
            String have = photoHashOf(me == null ? "" : me.optString("photo"));
            try {
                if (want.equals(have)) { JSONObject pa = new JSONObject();
                    pa.put("kind", "profile-ack"); pa.put("photoHash", want); sender.send(pa); }
                else { JSONObject pr = new JSONObject();
                    pr.put("kind", "profile-request"); sender.send(pr); }
            } catch (Exception ignored) {}
        }
        refreshPresenceUi(); refresh();
        sendRelayHello(id, false);
        flushQueue(id);
    } else if ("profile-request".equals(m.optString("kind"))) {
        // A pessoa não tem minha foto atual: manda o perfil como op
        // persistente (reenvia até o op-ack), não um envio único.
        try { JSONObject p = new JSONObject(); p.put("kind", "profile");
            p.put("name", profileName()); p.put("photo", sharePhotoOn() ? profilePhoto() : "");
            p.put("photoHash", myPhotoHash()); sendControl(id, p); } catch (Exception ignored) {}
    } else if ("profile-ack".equals(m.optString("kind"))) {
        // Só agora a foto conta como entregue pra este contato; até aqui
        // o hello continua carregando a foto (com freio de tempo).
        setContactField(id, "myPhotoHashConfirmed", m.optString("photoHash"));
    } else if ("op-ack".equals(m.optString("kind"))) {
        removeOp(id, m.optString("opId"));
    }
    else if ("profile".equals(m.optString("kind"))) { upsertContact(pub, m.optString("name"), "", 0, null);
        setContactField(id, "photo", m.optString("photo"));
        try { JSONObject pa = new JSONObject(); pa.put("kind", "profile-ack");
            pa.put("photoHash", m.has("photoHash") ? m.optString("photoHash")
                    : photoHashOf(m.optString("photo"))); sender.send(pa); } catch (Exception ignored) {}
        refresh(); }
    }
    void connect(final JSONObject c) {
        if (c == null) return;
        if (c.optBoolean("blocked")) { toast(contactName(c) + ": bloqueio ativado"); return; }
        if (relayConnectedCount() == 0) startDirect(c);
        flushQueue(c.optString("id"));
    }
    void startDirect(final JSONObject c) {
        if (c == null || conns.containsKey(c.optString("id")) || c.optBoolean("blocked")) return;
        // Freio na tentativa direta: cada flush/reenvio tentava conectar
        // no IP antigo (8s de timeout) competindo com o relay, que é o
        // caminho principal em redes diferentes. Uma tentativa a cada
        // 20s basta pro direto oportunista.
        long now = System.currentTimeMillis();
        Long last = lastDirectAttempt.get(c.optString("id"));
        if (last != null && now - last < 20000) return;
        lastDirectAttempt.put(c.optString("id"), now);
        pool.execute(new Runnable() { public void run() {
            try { Socket s = new Socket(); s.connect(new InetSocketAddress(c.optString("ip"), c.optInt("port", PORT)), 8000); handle(s, c.optString("id")); }
            catch (Exception e) { setStatus("Não foi possível alcançar " + contactName(c) + " diretamente; tentando pelo relay"); refresh(); }
        }});
    }
    JSONObject encryptEnvelope(byte[] secret, JSONObject plain) throws Exception {
        byte[] iv = new byte[12]; new SecureRandom().nextBytes(iv);
        Cipher ci = Cipher.getInstance("AES/GCM/NoPadding"); ci.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(secret, "AES"), new GCMParameterSpec(128, iv));
        JSONObject env = new JSONObject(); env.put("type", "enc"); env.put("iv", b64(iv)); env.put("data", b64(ci.doFinal(plain.toString().getBytes("UTF-8"))));
        return env;
    }
    void sendEncrypted(Conn conn, JSONObject plain) throws Exception {
        JSONObject copy = new JSONObject(plain.toString());
        if (presenceStampKind(copy.optString("kind")) && !copy.has("presenceSession"))
            stampPresence(copy, false);
        JSONObject env = encryptEnvelope(conn.secret, copy);
        synchronized (conn) { conn.out.write(env.toString()); conn.out.newLine(); conn.out.flush(); }
    }
    String decrypt(byte[] secret, JSONObject env) throws Exception {
        Cipher ci = Cipher.getInstance("AES/GCM/NoPadding");
        ci.init(Cipher.DECRYPT_MODE, new SecretKeySpec(secret, "AES"), new GCMParameterSpec(128, Base64.decode(env.optString("iv"), Base64.NO_WRAP)));
        return new String(ci.doFinal(Base64.decode(env.optString("data"), Base64.NO_WRAP)), "UTF-8");
    }
    void flushQueue(final String contactId) { flushQueue(contactId, false); }
    void flushQueue(final String contactId, final boolean force) {
        if (!flushing.add(contactId)) { flushAgain.add(contactId); return; }
        pool.execute(new Runnable() { public void run() {
            try { flushQueueInner(contactId, false, force); }
            finally {
                flushing.remove(contactId);
                // Mensagem nova que chegou durante o envio não fica
                // esperando o retry: a via rápida roda de novo já.
                if (flushAgain.remove(contactId)) flushQueue(contactId, force);
            }
        }});
    }
    void flushMediaQueue(final String contactId) {
        if (!flushingMedia.add(contactId)) { flushMediaAgain.add(contactId); return; }
        pool.execute(new Runnable() { public void run() {
            try { flushQueueInner(contactId, true, false); }
            finally {
                flushingMedia.remove(contactId);
                if (flushMediaAgain.remove(contactId)) flushMediaQueue(contactId);
            }
        }});
    }
    void flushQueueInner(String contactId, boolean mediaLane, boolean force) {
        JSONObject c = contact(contactId);
        if (c == null || c.optBoolean("blocked")) return;
        // Relay primeiro e sem espera: a maioria das pessoas está em
        // redes diferentes, onde o direto não alcança. Texto/controle
        // têm via própria, separada da mídia: arquivo grande ou preso
        // nunca segura mensagem de texto atrás dele. O direto é só
        // oportunista em paralelo, nunca uma espera antes de publicar.
        boolean peerRelay = c.optBoolean("relay") || relayRecent(c);
        Conn conn = conns.get(contactId);
        PlainSender sender; boolean viaRelay;
        if (relayOn() && relayConnectedCount() > 0) { sender = relaySender(contactId); viaRelay = true; }
        else if (conn != null) { sender = directSender(conn); viaRelay = false; }
        else { startDirect(c); return; } // sem relay nem direto: fila honesta, reconectar chama de novo
        long now = System.currentTimeMillis();
        JSONArray a = messages(contactId);
        boolean mediaPending = false;
        for (int i = 0; i < a.length(); i++) { JSONObject m = a.optJSONObject(i); if (m == null) continue;
            String st = m.optString("status");
            String type = m.optString("type");
            boolean media = m.optBoolean("mine") && !m.optBoolean("deleted") && !type.isEmpty() && !"text".equals(type)
                    && ("na fila".equals(st) || "enviada".equals(st));
            if (media) {
                if (!mediaLane) { mediaPending = true; continue; }
                if (viaRelay && !peerRelay) continue;
                if (viaRelay && m.optLong("size") > 32L * 1024 * 1024) { startDirect(c); continue; }
                // Mídia já enviada inteira não reenvia o arquivo a cada
                // flush: só de novo depois de 60s sem ack.
                if ("enviada".equals(st) && now - m.optLong("lastAttempt") < 60000) continue;
                if (peerMedia(contactId) || peerRelay) sendFileTransfer(sender, contactId, m, viaRelay);
                continue;
            }
            if (mediaLane) continue;
            if (m.optBoolean("mine") && !m.optBoolean("deleted") && ("na fila".equals(st) || "enviada".equals(st))) {
                long attempt = m.optLong("lastAttempt");
                if (!force && attempt > 0 && now - attempt < 10000) continue;
                try { JSONObject pkt = new JSONObject(); pkt.put("kind", "msg"); pkt.put("id", m.optString("id")); pkt.put("ts", m.optLong("ts")); pkt.put("text", m.optString("text"));
                    if (m.optBoolean("forwarded")) pkt.put("forwarded", true);
                    if (!m.optString("replyId").isEmpty()) { pkt.put("replyId", m.optString("replyId"));
                        pkt.put("replyText", m.optString("replyText")); pkt.put("replyMine", m.optBoolean("replyMine")); }
                    updateMessage(contactId, m.optString("id"), new MsgEdit() { public void apply(JSONObject mm) throws Exception {
                        mm.put("lastAttempt", System.currentTimeMillis());
                    }});
                    sender.send(pkt);
                    // Direto em paralelo, sem bloquear: se alcançar, cai
                    // por ele também; duplicata é descartada pelo id.
                    final Conn direct = conn;
                    if (viaRelay && direct != null) {
                        final JSONObject copy = pkt;
                        pool.execute(new Runnable() { public void run() {
                            try { sendEncrypted(direct, copy); } catch (Exception ignored) {}
                        }});
                    }
                    // Pelo relay sem o outro lado confirmado no relay, o
                    // pacote sai mas o estado fica na fila até o ack ou
                    // o direto provar a saída: nada de "enviada" fingida.
                    if (!viaRelay || peerRelay) {
                        updateMessage(contactId, m.optString("id"), new MsgEdit() { public void apply(JSONObject mm) throws Exception {
                            if ("na fila".equals(mm.optString("status"))) mm.put("status", "enviada");
                            if (mm.optLong("sentAt") == 0) mm.put("sentAt", System.currentTimeMillis());
                        }});
                    }
                } catch (Exception ignored) {}
            } }
        if (!mediaLane && (peerChat2(contactId) || c.optBoolean("relay"))) {
            JSONArray pending = ops(contactId);
            for (int i = 0; i < pending.length(); i++) { JSONObject op = pending.optJSONObject(i); if (op == null) continue;
                String opId = op.optString("opId");
                Long last = lastOpAttempt.get(opId);
                if (!force && last != null && now - last < 10000) continue;
                lastOpAttempt.put(opId, now);
                try { sender.send(op); } catch (Exception ignored) {} }
        }
        refresh();
        if (!mediaLane && mediaPending) flushMediaQueue(contactId);
    }
    boolean hasPending(String contactId) {
        if (ops(contactId).length() > 0) return true;
        JSONArray a = messages(contactId);
        for (int i = 0; i < a.length(); i++) { JSONObject m = a.optJSONObject(i);
            if (m != null && m.optBoolean("mine") && !m.optBoolean("deleted")
                    && ("na fila".equals(m.optString("status")) || "enviada".equals(m.optString("status")))) return true; }
        return false;
    }
    void flushAllQueues() { flushAllQueues(false); }
    void flushAllQueues(boolean force) {
        JSONArray all = contacts();
        for (int i = 0; i < all.length(); i++) { JSONObject c = all.optJSONObject(i);
            if (c != null && !c.optBoolean("blocked") && hasPending(c.optString("id"))) flushQueue(c.optString("id"), force); }
    }

    // ---------- relay público cego (ponto de encontro, sem conta) ----------
    boolean relayOn() { return prefs.getBoolean("relayOn", true); }
    int relayConnectedCount() {
        int n = 0;
        for (Relay.Client client : relayClients.values()) if (client.connected) n++;
        return n;
    }
    String relayConnectedLabels() {
        StringBuilder sb = new StringBuilder();
        for (Relay.Broker b : Relay.BROKERS) {
            Relay.Client client = relayClients.get(b.label);
            if (client != null && client.connected) { if (sb.length() > 0) sb.append(", "); sb.append(b.label); }
        }
        return sb.toString();
    }
    String relayTopicFor(JSONObject c) {
        String id = c.optString("id");
        String cached = relayTopicCache.get(id);
        if (cached != null) return cached;
        try {
            byte[] secret = secretFor(c.optString("pub"));
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            md.update(("konex-relay-topico-v1:" + b64(secret)).getBytes("UTF-8"));
            byte[] h = md.digest();
            StringBuilder hex = new StringBuilder();
            for (int i = 0; i < 20; i++) hex.append(String.format("%02X", h[i]));
            String topic = "konex/v1/" + hex.toString().toLowerCase(Locale.ROOT);
            relayTopicCache.put(id, topic);
            return topic;
        } catch (Exception e) { return ""; }
    }
    void rebuildRelayTopics() {
        relayTopics.clear();
        JSONArray all = contacts();
        for (int i = 0; i < all.length(); i++) { JSONObject c = all.optJSONObject(i);
            if (c == null || c.optBoolean("blocked")) continue;
            String topic = relayTopicFor(c);
            if (!topic.isEmpty()) relayTopics.put(topic, c.optString("id"));
        }
        for (Relay.Client client : relayClients.values()) {
            if (!client.connected) continue;
            final Relay.Client cl = client;
            pool.execute(new Runnable() { public void run() {
                try { cl.subscribe(relayTopics.keySet()); } catch (Exception ignored) {}
            }});
        }
    }
    void startRelay() {
        if (!relayOn() || relayStarted) return;
        relayStarted = true;
        final int generation = ++relayGeneration;
        rebuildRelayTopics();
        for (final Relay.Broker broker : Relay.BROKERS) {
            pool.execute(new Runnable() { public void run() { relayBrokerLoop(broker, generation); } });
        }
        pool.execute(new Runnable() { public void run() {
            while (running && relayOn() && generation == relayGeneration) {
                try { Thread.sleep(30000); } catch (InterruptedException e) { return; }
                if (!running || !relayOn() || generation != relayGeneration) return;
                if (relayConnectedCount() > 0) { sendRelayHellos(); flushAllQueues(false); }
            }
        }});
    }
    void stopRelay() {
        relayStarted = false;
        relayGeneration++;
        for (Relay.Client client : relayClients.values()) client.close();
        relayClients.clear();
        relayStatus = "relay desligado";
    }
    void relayBrokerLoop(Relay.Broker broker, int generation) {
        long backoff = 1000;
        while (running && relayOn() && generation == relayGeneration) {
            Relay.Client client = new Relay.Client(broker, new Relay.Listener() {
                public void onMessage(String topic, byte[] payload, String brokerLabel) {
                    MainActivity e = engine();
                    if (e != null) e.onRelayMessage(topic, payload, brokerLabel);
                }
                public void onState(String brokerLabel, boolean connected) {
                    MainActivity e = engine();
                    if (e != null) e.onRelayState(brokerLabel, connected);
                }
            });
            relayClients.put(broker.label, client);
            long connectedAt = 0;
            try {
                String clientId = "konex-" + fingerprint(myPub + broker.label).toLowerCase(Locale.ROOT)
                        + "-" + UUID.randomUUID().toString().substring(0, 6);
                client.connect(clientId);
                connectedAt = System.currentTimeMillis();
                rebuildRelayTopics();
                client.subscribe(relayTopics.keySet());
                sendPresenceAll(true);
                sendRelayHellos();
                flushAllQueues();
                while (running && relayOn() && generation == relayGeneration && client.connected) Thread.sleep(500);
            } catch (Exception e) {
                // relay público pode cair ou bloquear: tenta de novo com espera crescente
            } finally {
                client.close();
                if (relayClients.get(broker.label) == client) relayClients.remove(broker.label);
                onRelayState(broker.label, false);
            }
            if (!running || !relayOn() || generation != relayGeneration) return;
            // Conexão que durou volta rápido (1s); broker que aceita e
            // derruba em seguida espera cada vez mais, sem martelar.
            if (connectedAt > 0 && System.currentTimeMillis() - connectedAt > 30000) backoff = 1000;
            try { Thread.sleep(backoff); } catch (InterruptedException e) { return; }
            backoff = Math.min(30000, backoff * 2);
        }
    }
    void onRelayState(String brokerLabel, boolean connected) {
        int n = relayConnectedCount();
        relayStatus = n == 0 ? "relay desconectado; tentando novamente"
                : "relay conectado: " + relayConnectedLabels() + " (" + n + " de " + Relay.BROKERS.length + ")";
        refresh();
    }
    void sendRelayHellos() {
        JSONArray all = contacts();
        for (int i = 0; i < all.length(); i++) { JSONObject c = all.optJSONObject(i);
            if (c != null && !c.optBoolean("blocked")) sendRelayHello(c.optString("id"), false); }
    }
    void sendRelayHello(final String contactId, boolean force) {
        if (relayConnectedCount() == 0) return;
        long now = System.currentTimeMillis();
        Long last = relayHelloSentAt.get(contactId);
        // Hello de rotina a cada 4 min: presença (20s) e qualquer pacote
        // já provam que o caminho vive; hello frequente com foto só
        // disputava a fila de recebimento com as mensagens.
        if (!force && last != null && now - last < 240000) return;
        relayHelloSentAt.put(contactId, now);
        pool.execute(new Runnable() { public void run() {
            try {
                JSONObject h = hello();
                h.put("kind", "relay-hello");
                // Foto vai no hello até ESTE contato confirmar que tem
                // (profile-ack). Antes o hash era marcado como enviado
                // antes de publicar: hello perdido = foto nunca chegava
                // no contato novo. Freio de 45s pra foto grande não
                // disputar com mensagem a cada hello forçado.
                String hash = h.optString("photoHash");
                JSONObject cc = contact(contactId);
                boolean confirmed = hash.equals(cc == null ? "" : cc.optString("myPhotoHashConfirmed"));
                Long photoAt = relayHelloPhotoSentAt.get(contactId);
                boolean throttled = photoAt != null
                        && System.currentTimeMillis() - photoAt < 45000
                        && hash.equals(relayHelloPhotoHash.get(contactId));
                if (confirmed || throttled) h.remove("photo");
                else { relayHelloPhotoHash.put(contactId, hash);
                    relayHelloPhotoSentAt.put(contactId, System.currentTimeMillis()); }
                relayPublish(contactId, h, true);
            } catch (Exception ignored) {}
        }});
    }
    /**
     * Escolhe os relays de um pacote pela pontuação viva de cada broker
     * (latência do PUBACK + fila pendente + falha recente + idade da
     * medida). O caminho principal é sempre o melhor pontuado; o
     * caminho redundante intercala entre os brokers próximos dele, em
     * vez de repetir sempre o mesmo segundo colocado e congestionar os
     * mesmos dois. De vez em quando o redundante é o broker há mais
     * tempo sem uso (sondagem), para a medida dele não ficar velha e ele
     * poder voltar à rotação se tiver melhorado. Quem recebe descarta
     * a duplicata pelo _rid; o primeiro caminho que entregar vale.
     */
    List<Relay.Client> selectRelayTargets(List<Relay.Client> candidates, int wanted,
                                          String preferredLabel) {
        final long now = System.currentTimeMillis();
        final Map<Relay.Client, Long> scores = new IdentityHashMap<Relay.Client, Long>();
        for (Relay.Client client : candidates) {
            long score = client.scoreMs(now);
            // O broker onde o contato foi visto por último tem uma
            // pequena preferência na mídia, sem vencer um broker muito
            // menos congestionado.
            if (preferredLabel != null && preferredLabel.equals(client.broker.label))
                score = Math.max(50, score - 200);
            scores.put(client, score);
        }
        Collections.sort(candidates, new Comparator<Relay.Client>() {
            public int compare(Relay.Client a, Relay.Client b) {
                long sa = scores.get(a), sb = scores.get(b);
                return sa < sb ? -1 : sa > sb ? 1 : 0;
            }
        });
        List<Relay.Client> chosen = new ArrayList<Relay.Client>();
        if (candidates.isEmpty()) return chosen;
        long seq = relaySelectionSeq.incrementAndGet();
        long best = scores.get(candidates.get(0));
        long nearLimit = Math.max(best + 700, best * 22 / 10);
        if (wanted <= 1) {
            List<Relay.Client> near = new ArrayList<Relay.Client>();
            for (Relay.Client client : candidates)
                if (scores.get(client) <= Math.max(best + 350, best * 16 / 10)) near.add(client);
            chosen.add(near.get((int) ((seq - 1) % near.size())));
        } else {
            chosen.add(candidates.get(0));
            List<Relay.Client> rest = new ArrayList<Relay.Client>(
                    candidates.subList(1, candidates.size()));
            while (chosen.size() < Math.min(wanted, candidates.size()) && !rest.isEmpty()) {
                Relay.Client pick = null;
                boolean probeTurn = wanted >= 3 ? seq % 4 == 0 : seq % 8 == 0;
                if (probeTurn && chosen.size() == wanted - 1) {
                    // Sondagem: o redundante é quem está há mais tempo
                    // sem uso, desde que não esteja fortemente penalizado.
                    for (Relay.Client client : rest) {
                        if (scores.get(client) >= 6000) continue;
                        if (pick == null || client.lastSelectedAt < pick.lastSelectedAt) pick = client;
                    }
                }
                if (pick == null) {
                    List<Relay.Client> near = new ArrayList<Relay.Client>();
                    for (Relay.Client client : rest)
                        if (scores.get(client) <= nearLimit) near.add(client);
                    pick = near.isEmpty() ? rest.get(0)
                            : near.get((int) ((seq - 1) % near.size()));
                }
                chosen.add(pick);
                rest.remove(pick);
            }
        }
        for (Relay.Client client : chosen) client.markSelected(now);
        return chosen;
    }

    /**
     * Publica o pacote já criptografado com a chave do contato.
     * Texto e controle vão por dois relays escolhidos pela rotação por
     * latência/congestionamento; presença urgente usa três. Antes tudo
     * saía quadruplicado e o relay público congestionava durante a
     * conversa. Pedaço de mídia usa um relay só, o melhor pontuado no
     * momento, para não multiplicar arquivo grande em relay gratuito.
     * Retorna quantos relays aceitaram; lança se nenhum aceitou.
     */
    int relayPublish(String contactId, JSONObject plain, boolean allBrokers) throws Exception {
        JSONObject c = contact(contactId);
        if (c == null || c.optBoolean("blocked")) throw new IOException("contato indisponível");
        String topic = relayTopicFor(c);
        if (topic.isEmpty()) throw new IOException("sem tópico de relay");
        JSONObject copy = new JSONObject(plain.toString());
        if (presenceStampKind(copy.optString("kind")) && !copy.has("presenceSession"))
            stampPresence(copy, false);
        copy.put("_from", myId);
        copy.put("_rid", UUID.randomUUID().toString());
        copy.put("_ts", System.currentTimeMillis());
        JSONObject env = encryptEnvelope(secretFor(c.optString("pub")), copy);
        byte[] payload = env.toString().getBytes("UTF-8");
        List<Relay.Client> candidates = new ArrayList<Relay.Client>();
        String kind = plain.optString("kind");
        boolean mediaChunk = kind.startsWith("file-");
        for (Relay.Broker b : Relay.BROKERS) {
            Relay.Client client = relayClients.get(b.label);
            if (client != null && client.connected) candidates.add(client);
        }
        boolean urgentPresence = "presence".equals(kind) && plain.optBoolean("presenceUrgent");
        // Mensagem/controle: 2 caminhos (principal mais rápido +
        // redundante intercalado). Presença urgente: 3 caminhos, sem
        // incluir o broker mais congestionado. Digitando é descartável
        // e mídia é grande: 1 caminho, intercalando entre os próximos
        // do melhor para espalhar a carga.
        int wanted = urgentPresence ? 3 : (mediaChunk || "typing".equals(kind)) ? 1 : 2;
        String preferredLabel = mediaChunk
                && System.currentTimeMillis() - c.optLong("lastRelay") < 5L * 60 * 1000
                ? c.optString("relayBroker") : null;
        List<Relay.Client> targets = selectRelayTargets(candidates, wanted, preferredLabel);
        final boolean waitAck = mediaChunk;
        // Digitando é descartável (QoS 0). Presença vai QoS 1: QoS 0
        // perdia justamente o pacote de online em relay público.
        final int qos = "typing".equals(kind) ? 0 : 1;
        if (targets.size() == 1) { targets.get(0).publish(topic, payload, waitAck, qos); return 1; }
        // Publica em todos em paralelo e volta no primeiro pacote que
        // sai pelo socket: esperar o PUBACK do broker só atrasava o
        // "enviada" e a próxima mensagem, porque o broker repassa
        // antes de confirmar. Os demais continuam em segundo plano pra
        // redundância; duplicata cai pelo _rid, e entrega de verdade
        // continua sendo o ack do outro aparelho.
        final AtomicInteger ok = new AtomicInteger(0);
        final AtomicReference<Exception> lastError = new AtomicReference<Exception>();
        final CountDownLatch done = new CountDownLatch(targets.size());
        for (final Relay.Client client : targets) {
            pool.execute(new Runnable() { public void run() {
                try { client.publish(topic, payload, waitAck, qos); ok.incrementAndGet(); }
                catch (Exception e) { lastError.set(e); }
                finally { done.countDown(); }
            }});
        }
        while (ok.get() == 0 && done.getCount() > 0) {
            try { Thread.sleep(15); } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                if (ok.get() == 0) throw new IOException("publicação interrompida");
            }
        }
        if (ok.get() == 0) {
            Exception e = lastError.get();
            throw e == null ? new IOException("nenhum relay conectado") : e;
        }
        return ok.get();
    }
    void onRelayMessage(String topic, byte[] payload, String brokerLabel) {
        try {
            String contactId = relayTopics.get(topic);
            if (contactId == null) { rebuildRelayTopics(); contactId = relayTopics.get(topic); }
            if (contactId == null) return;
            JSONObject c = contact(contactId);
            if (c == null || c.optBoolean("blocked")) return;
            JSONObject env = new JSONObject(new String(payload, "UTF-8"));
            if (!"enc".equals(env.optString("type"))) return;
            JSONObject m = new JSONObject(decrypt(secretFor(c.optString("pub")), env));
            if (!contactId.equals(m.optString("_from"))) return; // eco próprio ou forjado
            String rid = m.optString("_rid");
            if (!rid.isEmpty()) {
                synchronized (relaySeenIds) {
                    if (relaySeenIds.contains(rid)) return;
                    relaySeenIds.add(rid);
                    while (relaySeenIds.size() > 500) {
                        Iterator<String> it = relaySeenIds.iterator();
                        it.next(); it.remove();
                    }
                }
            }
            // Gravar contato a cada pacote (o broker que chega primeiro
            // alterna) custava parse+escrita do JSON inteiro no caminho
            // da mensagem. Atualiza no máximo a cada 30s.
            if (System.currentTimeMillis() - c.optLong("lastRelay") > 30000 || !c.optBoolean("relay")) {
                setContactFields(contactId, "lastRelay", System.currentTimeMillis(),
                        "relayBroker", brokerLabel, "relay", true);
            }
            handlePlain(contactId, contact(contactId), c.optString("pub"), m, relaySender(contactId), true);
        } catch (Exception ignored) {}
    }
    boolean relayRecent(JSONObject c) {
        return c != null && System.currentTimeMillis() - c.optLong("lastRelay") < 90000;
    }
    void sendMessage(final JSONObject c, String text) { sendMessage(c, text, null); }
    void sendMessage(final JSONObject c, String text, JSONObject reply) { sendMessage(c, text, reply, false); }
    void sendMessage(final JSONObject c, String text, JSONObject reply, boolean forwarded) {
        try { JSONObject m = new JSONObject(); m.put("id", UUID.randomUUID().toString()); m.put("ts", System.currentTimeMillis());
            m.put("text", text); m.put("mine", true); m.put("status", "na fila"); m.put("read", true);
            if (forwarded) m.put("forwarded", true);
            if (reply != null) { m.put("replyId", reply.optString("id"));
                m.put("replyText", reply.optBoolean("deleted") ? "Mensagem apagada" : reply.optString("text"));
                m.put("replyMine", reply.optBoolean("mine")); }
            addMessage(c.optString("id"), m);
            vibrateSend();
        } catch (Exception ignored) {}
        // Publica já, sem pacote de presença/digitando na frente: a
        // própria mensagem carimba a presença e apaga o digitando lá.
        flushQueue(c.optString("id"), true);
        scheduleQueueRetries(c.optString("id"));
        refresh();
    }
    // Se o primeiro envio/ack se perder num relay morto, não espera o
    // ciclo de 30s: reenvia a pendência em 1,5s e 6s. Quem recebe
    // descarta duplicata pelo id e reafirma o ack, então o estado sai
    // de "na fila" mesmo quando a mensagem já tinha caído lá.
    void scheduleQueueRetries(final String contactId) {
        pool.execute(new Runnable() { public void run() {
            long[] delays = {1500, 4500};
            for (long d : delays) {
                try { Thread.sleep(d); } catch (InterruptedException e) { return; }
                if (!hasPending(contactId)) return;
                flushQueue(contactId, true);
            }
        }});
    }
    void sendTyping(String contactId, boolean on) {
        if (!typingShareOn()) return;
        Conn conn = conns.get(contactId);
        if (conn == null && relayConnectedCount() == 0) return;
        if (conn != null && !peerChat2(contactId)) return;
        long now = System.currentTimeMillis();
        Long last = lastTypingSent.get(contactId);
        if (on && last != null && now - last < 2500) return;
        lastTypingSent.put(contactId, now);
        final String cid = contactId; final boolean state = on; final Conn direct = conn;
        pool.execute(new Runnable() { public void run() {
            try { JSONObject p = new JSONObject(); p.put("kind", "typing"); p.put("on", state);
                if (direct != null) sendEncrypted(direct, p); else relayPublish(cid, p, false);
            } catch (Exception ignored) {}
        }});
    }
    int notifIdFor(String contactId) { return 1000 + Math.abs(contactId.hashCode() % 100000); }
    Bitmap circleBitmap(Bitmap source) {
        int size = Math.min(source.getWidth(), source.getHeight());
        Bitmap cropped = Bitmap.createBitmap(source, (source.getWidth() - size) / 2, (source.getHeight() - size) / 2, size, size);
        Bitmap out = Bitmap.createBitmap(192, 192, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(out);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        Path circle = new Path(); circle.addCircle(96, 96, 96, Path.Direction.CW);
        canvas.clipPath(circle);
        canvas.drawBitmap(cropped, null, new RectF(0, 0, 192, 192), paint);
        return out;
    }
    void notifyMessage(String contactId, String name, String text) {
        MainActivity owner = engineOwner;
        if (owner != null && owner != this) { owner.notifyMessage(contactId, name, text); return; }
        if (!notifOn()) return;
        JSONObject contact = contact(contactId);
        if (contact != null && (contact.optBoolean("muted") || contact.optBoolean("blocked"))) return;
        try {
            android.content.Context ctx = getApplicationContext();
            NotificationManager nm = (NotificationManager) ctx.getSystemService(NOTIFICATION_SERVICE);
            String channelId = notifSoundOn() ? "msgs" : "msgs_silent";
            if (Build.VERSION.SDK_INT >= 26) {
                NotificationChannel loud = new NotificationChannel("msgs", "Mensagens", NotificationManager.IMPORTANCE_HIGH);
                loud.setDescription("Mensagens novas do KONEX");
                nm.createNotificationChannel(loud);
                NotificationChannel silent = new NotificationChannel("msgs_silent", "Mensagens sem som", NotificationManager.IMPORTANCE_DEFAULT);
                silent.setSound(null, null);
                nm.createNotificationChannel(silent);
            }
            boolean showName = notifNameOn();
            boolean showPreview = notifPreviewOn();
            Bitmap photo = null;
            if (notifPhotoOn() && contact != null && !contact.optString("photo").isEmpty()) {
                Bitmap raw = photoBitmap(contact.optString("photo"), 192);
                if (raw != null) photo = circleBitmap(raw);
            }
            String title = showName ? name : "KONEX";
            String body = showPreview ? text : "Nova mensagem";
            int notifId = notifIdFor(contactId);
            Intent open = new Intent(ctx, MainActivity.class);
            open.putExtra("openChatId", contactId);
            open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            PendingIntent openIntent = PendingIntent.getActivity(ctx, notifId, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(ctx, channelId) : new Notification.Builder(ctx);
            b.setSmallIcon(R.drawable.logo_app)
                .setContentTitle(title)
                .setContentText(body)
                .setContentIntent(openIntent)
                .setAutoCancel(true)
                .setCategory(Notification.CATEGORY_MESSAGE)
                .setVisibility(showPreview ? Notification.VISIBILITY_PRIVATE : Notification.VISIBILITY_SECRET)
                .setWhen(System.currentTimeMillis())
                .setShowWhen(true);
            if (photo != null) b.setLargeIcon(photo);
            if (notifVibrateOn()) b.setVibrate(new long[]{0, 70, 60, 70});
            if (showPreview) {
                Notification.MessagingStyle style;
                if (Build.VERSION.SDK_INT >= 28) {
                    android.app.Person me = new android.app.Person.Builder().setName("Você").build();
                    style = new Notification.MessagingStyle(me);
                    android.app.Person.Builder sender = new android.app.Person.Builder().setName(title);
                    if (photo != null) sender.setIcon(android.graphics.drawable.Icon.createWithBitmap(photo));
                    android.app.Person senderPerson = sender.build();
                    int unread = unreadCount(contactId);
                    int skip = Math.max(0, unread - 5);
                    int seen = 0, added = 0;
                    JSONArray ms = messages(contactId);
                    for (int i = 0; i < ms.length(); i++) {
                        JSONObject m = ms.optJSONObject(i);
                        if (m == null || m.optBoolean("mine") || m.optBoolean("read")) continue;
                        if (seen < skip) { seen++; continue; }
                        style.addMessage(new Notification.MessagingStyle.Message(
                            previewText(m), m.optLong("ts"), senderPerson));
                        added++;
                    }
                    if (added == 0) style.addMessage(new Notification.MessagingStyle.Message(
                        body, System.currentTimeMillis(), senderPerson));
                } else {
                    style = new Notification.MessagingStyle("Você");
                    style.addMessage(body, System.currentTimeMillis(), title);
                }
                style.setConversationTitle(title);
                b.setStyle(style);
            } else {
                Notification.Builder publicBuilder = Build.VERSION.SDK_INT >= 26
                    ? new Notification.Builder(ctx, channelId) : new Notification.Builder(ctx);
                publicBuilder.setSmallIcon(R.drawable.logo_app)
                    .setContentTitle("KONEX").setContentText("Nova mensagem");
                b.setPublicVersion(publicBuilder.build());
            }
            android.app.RemoteInput remoteInput = new android.app.RemoteInput.Builder(NotificationActionReceiver.KEY_REPLY)
                .setLabel("Responder").build();
            Intent replyIntent = new Intent(ctx, NotificationActionReceiver.class);
            replyIntent.setAction(NotificationActionReceiver.ACTION_REPLY);
            replyIntent.putExtra(NotificationActionReceiver.EXTRA_CONTACT, contactId);
            replyIntent.putExtra(NotificationActionReceiver.EXTRA_NOTIF, notifId);
            int replyFlags = PendingIntent.FLAG_UPDATE_CURRENT
                | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0);
            PendingIntent replyPending = PendingIntent.getBroadcast(ctx, notifId + 1, replyIntent, replyFlags);
            b.addAction(new Notification.Action.Builder(
                android.R.drawable.ic_menu_send, "Responder", replyPending)
                .addRemoteInput(remoteInput).build());
            Intent readIntent = new Intent(ctx, NotificationActionReceiver.class);
            readIntent.setAction(NotificationActionReceiver.ACTION_READ);
            readIntent.putExtra(NotificationActionReceiver.EXTRA_CONTACT, contactId);
            readIntent.putExtra(NotificationActionReceiver.EXTRA_NOTIF, notifId);
            PendingIntent readPending = PendingIntent.getBroadcast(ctx, notifId + 2, readIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            b.addAction(android.R.drawable.ic_menu_view, "Marcar como lida", readPending);
            nm.notify(notifId, b.build());
            lastNotificationResult = "rica exibida canal=" + channelId + " em " + System.currentTimeMillis();
        } catch (Exception richError) {
            // Tablet Android 10: se foto/MessagingStyle/ação falhar, a
            // notificação simples de reserva ainda avisa. Antes a
            // exceção era engolida e nada caía, sem rastro.
            try {
                android.content.Context ctx = getApplicationContext();
                NotificationManager nm = (NotificationManager) ctx.getSystemService(NOTIFICATION_SERVICE);
                String channelId = notifSoundOn() ? "msgs" : "msgs_silent";
                if (Build.VERSION.SDK_INT >= 26) {
                    NotificationChannel ch = new NotificationChannel(channelId,
                            notifSoundOn() ? "Mensagens" : "Mensagens sem som",
                            notifSoundOn() ? NotificationManager.IMPORTANCE_HIGH : NotificationManager.IMPORTANCE_DEFAULT);
                    if (!notifSoundOn()) ch.setSound(null, null);
                    nm.createNotificationChannel(ch);
                }
                int notifId = notifIdFor(contactId);
                Intent open = new Intent(ctx, MainActivity.class);
                open.putExtra("openChatId", contactId);
                open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
                PendingIntent openIntent = PendingIntent.getActivity(ctx, notifId, open,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
                Notification.Builder simple = Build.VERSION.SDK_INT >= 26
                    ? new Notification.Builder(ctx, channelId) : new Notification.Builder(ctx);
                simple.setSmallIcon(R.drawable.logo_app)
                    .setContentTitle(notifNameOn() ? name : "KONEX")
                    .setContentText(notifPreviewOn() ? text : "Nova mensagem")
                    .setContentIntent(openIntent).setAutoCancel(true)
                    .setCategory(Notification.CATEGORY_MESSAGE)
                    .setVisibility(notifPreviewOn() ? Notification.VISIBILITY_PRIVATE : Notification.VISIBILITY_SECRET);
                nm.notify(notifId, simple.build());
                lastNotificationResult = "simples de reserva exibida canal=" + channelId
                    + " (rica falhou: " + richError.getClass().getSimpleName() + ")";
            } catch (Exception simpleError) {
                lastNotificationResult = "falhou rica=" + richError.getClass().getSimpleName()
                    + " simples=" + simpleError.getClass().getSimpleName()
                    + " permitidas=" + notificationsAllowed();
            }
        }
    }
    void cancelNotification(String contactId) {
        try {
            NotificationManager nm = (NotificationManager) getApplicationContext().getSystemService(NOTIFICATION_SERVICE);
            nm.cancel(notifIdFor(contactId));
        } catch (Exception ignored) {}
    }
    static void closeQuiet(Object o) { try { if (o instanceof Closeable) ((Closeable) o).close(); } catch (Exception ignored) {} }

    // ---------- interface da casa ----------
    int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }
    GradientDrawable round(int color, int radius, int stroke) { GradientDrawable d = new GradientDrawable(); d.setColor(color); d.setCornerRadius(dp(radius)); if (stroke != 0) d.setStroke(dp(1), stroke); return d; }
    // Emojis: aparelho antigo (tablet Android 10) não conhece emoji
    // novo e mostra o retângulo com risco na diagonal. A fonte Noto
    // Color Emoji incorporada é CBDT (bitmap colorido, o formato que
    // Android antigo desenha; a COLR nova abria cápsula vazia no
    // tablet) e só entra nos trechos que a fonte do aparelho NÃO tem:
    // emoji que o sistema conhece continua na fonte colorida dele,
    // com as sequências (bandeira, ZWJ, tom de pele) intactas.
    Typeface emojiTypeface; boolean emojiTypefaceTried;
    Typeface emojiTypeface() {
        if (!emojiTypefaceTried) {
            emojiTypefaceTried = true;
            try { emojiTypeface = Typeface.createFromAsset(getAssets(), "fonts/NotoColorEmoji.ttf"); }
            catch (Exception ignored) { emojiTypeface = null; }
        }
        return emojiTypeface;
    }
    static class EmojiSpan extends MetricAffectingSpan {
        final Typeface typeface;
        EmojiSpan(Typeface t) { typeface = t; }
        public void updateDrawState(TextPaint tp) { tp.setTypeface(typeface); }
        public void updateMeasureState(TextPaint tp) { tp.setTypeface(typeface); }
    }
    Paint systemEmojiPaint;
    boolean systemHasEmoji(String seq) {
        try {
            if (systemEmojiPaint == null) systemEmojiPaint = new Paint();
            return systemEmojiPaint.hasGlyph(seq);
        } catch (Exception e) { return false; }
    }
    boolean isEmojiCodePoint(int cp) {
        return (cp >= 0x1F000 && cp <= 0x1FAFF) || (cp >= 0x2600 && cp <= 0x27BF)
            || (cp >= 0x2300 && cp <= 0x23FF) || (cp >= 0x2B00 && cp <= 0x2BFF)
            || cp == 0x203C || cp == 0x2049 || cp == 0x2122 || cp == 0x2139
            || (cp >= 0x2194 && cp <= 0x2199) || cp == 0x21A9 || cp == 0x21AA
            || cp == 0x2934 || cp == 0x2935 || cp == 0x3030 || cp == 0x303D
            || cp == 0x3297 || cp == 0x3299 || cp == 0x00A9 || cp == 0x00AE;
    }
    CharSequence emojiText(String s) {
        if (s == null || s.isEmpty()) return s;
        Typeface tf = emojiTypeface();
        if (tf == null) return s;
        SpannableString out = null;
        int i = 0, len = s.length();
        while (i < len) {
            int cp = s.codePointAt(i);
            int start = i;
            boolean keycap = (cp == '#' || cp == '*' || (cp >= '0' && cp <= '9'));
            if (!isEmojiCodePoint(cp) && !keycap) { i += Character.charCount(cp); continue; }
            i += Character.charCount(cp);
            // Sequência completa: seletor de variação, tom de pele,
            // bandeira (par regional), tecla combinada, tags e ZWJ
            // ligando o próximo emoji, tudo no mesmo trecho.
            boolean anyEmoji = isEmojiCodePoint(cp);
            while (i < len) {
                int n = s.codePointAt(i);
                if (n == 0xFE0F || n == 0xFE0E || (n >= 0x1F3FB && n <= 0x1F3FF)
                        || (n >= 0xE0020 && n <= 0xE007F)) { i += Character.charCount(n); continue; }
                if (n == 0x20E3) { anyEmoji = true; i += Character.charCount(n); continue; }
                if (n >= 0x1F1E6 && n <= 0x1F1FF && cp >= 0x1F1E6 && cp <= 0x1F1FF) {
                    i += Character.charCount(n); continue;
                }
                if (n == 0x200D && i + 1 < len) {
                    int after = s.codePointAt(i + 1);
                    if (isEmojiCodePoint(after)) {
                        i += 1 + Character.charCount(after); continue;
                    }
                }
                break;
            }
            if (anyEmoji && !systemHasEmoji(s.substring(start, i))) {
                if (out == null) out = new SpannableString(s);
                out.setSpan(new EmojiSpan(tf), start, i, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
        }
        return out == null ? s : out;
    }
    TextView text(String s, int sp, int color, boolean bold) { TextView t = new TextView(this); t.setText(emojiText(s)); t.setTextSize(sp); t.setTextColor(color); if (bold) t.setTypeface(Typeface.DEFAULT_BOLD); t.setLineSpacing(0, 1.12f); return t; }
    Button button(String s, boolean primary) {
        Button b = new Button(this); b.setText(emojiText(s)); b.setAllCaps(false); b.setTextSize(15); b.setTextColor(primary ? 0xFF101012 : FG);
        b.setBackground(round(primary ? FG : CARD2, 24, primary ? 0 : LINE)); b.setMinHeight(dp(50)); b.setPadding(dp(14), dp(8), dp(14), dp(8));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2); lp.setMargins(0, dp(4), 0, dp(4)); b.setLayoutParams(lp); return b;
    }
    LinearLayout card() { LinearLayout c = new LinearLayout(this); c.setOrientation(LinearLayout.VERTICAL); c.setBackground(round(CARD, 24, LINE)); c.setPadding(dp(18), dp(16), dp(18), dp(16));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2); lp.setMargins(0, dp(6), 0, dp(6)); c.setLayoutParams(lp); return c; }
    EditText input(String hint) { EditText e = new EditText(this); e.setHint(hint); e.setTextColor(FG); e.setHintTextColor(0xFF8D8D93); e.setTextSize(16);
        e.setBackground(round(CARD2, 18, LINE)); e.setPadding(dp(16), dp(12), dp(16), dp(12)); e.setMinHeight(dp(52));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2); lp.setMargins(0, dp(4), 0, dp(4)); e.setLayoutParams(lp); return e; }
    ImageView image(int res, int wDp) { ImageView i = new ImageView(this); i.setImageResource(res); i.setAdjustViewBounds(true); i.setScaleType(ImageView.ScaleType.FIT_CENTER);
        i.setLayoutParams(new LinearLayout.LayoutParams(dp(wDp), -2)); return i; }
    Bitmap photoBitmap(String b64, int size) {
        if (b64 == null || b64.isEmpty()) return null;
        String key = b64.length() + "|" + b64.hashCode() + "|" + size;
        Bitmap cached = avatarBitmapCache.get(key);
        if (cached != null) return cached;
        try { byte[] raw = Base64.decode(b64, Base64.NO_WRAP); Bitmap b = BitmapFactory.decodeByteArray(raw, 0, raw.length);
            if (b == null) return null;
            Bitmap scaled = Bitmap.createScaledBitmap(b, size, size, true);
            avatarBitmapCache.put(key, scaled);
            return scaled; } catch (Exception e) { return null; }
    }
    View avatar(String name, String photo, int sizeDp) {
        FrameLayout f = new FrameLayout(this); f.setLayoutParams(new LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp)));
        Bitmap b = photoBitmap(photo, 192);
        if (b != null) { ImageView i = new ImageView(this); i.setImageBitmap(b); i.setScaleType(ImageView.ScaleType.CENTER_CROP);
            i.setClipToOutline(true); i.setOutlineProvider(new ViewOutlineProvider() { public void getOutline(View v, Outline o) { o.setOval(0, 0, v.getWidth(), v.getHeight()); } });
            f.addView(i, new FrameLayout.LayoutParams(-1, -1));
        } else { TextView t = text(name == null || name.isEmpty() ? "?" : name.substring(0, 1).toUpperCase(), 22, FG, true);
            t.setGravity(Gravity.CENTER); t.setBackground(round(CARD2, 999, LINE)); f.addView(t, new FrameLayout.LayoutParams(-1, -1)); }
        return f;
    }

    static class PencilIcon extends View {
        PencilIcon(Context c) { super(c); }
        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            paint.setColor(0xFF101012); paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND); paint.setStrokeJoin(Paint.Join.ROUND);
            float u = Math.min(getWidth(), getHeight()) / 24f;
            paint.setStrokeWidth(2.1f * u);
            Path pencil = new Path();
            pencil.moveTo(5.2f*u, 18.8f*u);
            pencil.lineTo(6.3f*u, 14.9f*u);
            pencil.lineTo(15.9f*u, 5.3f*u);
            pencil.lineTo(18.7f*u, 8.1f*u);
            pencil.lineTo(9.1f*u, 17.7f*u);
            pencil.close();
            canvas.drawPath(pencil, paint);
            canvas.drawLine(14.2f*u, 7.0f*u, 17.0f*u, 9.8f*u, paint);
            canvas.drawLine(4.5f*u, 20.2f*u, 9.5f*u, 20.2f*u, paint);
        }
    }

    class CropView extends View {
        final Bitmap bitmap;
        float zoom = 1f, offsetX, offsetY, lastX, lastY;
        boolean positioned;
        final ScaleGestureDetector scaler;
        Runnable zoomChanged;
        CropView(Bitmap bitmap) {
            super(MainActivity.this);
            this.bitmap = bitmap;
            setBackground(round(CARD2, 24, LINE));
            scaler = new ScaleGestureDetector(MainActivity.this, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
                @Override public boolean onScale(ScaleGestureDetector detector) {
                    setZoom(zoom * detector.getScaleFactor(), detector.getFocusX(), detector.getFocusY());
                    return true;
                }
            });
        }
        float baseScale() { return Math.max((float) getWidth() / bitmap.getWidth(), (float) getHeight() / bitmap.getHeight()); }
        float scale() { return baseScale() * zoom; }
        void clamp() {
            float w = bitmap.getWidth() * scale(), h = bitmap.getHeight() * scale();
            offsetX = Math.max(getWidth() - w, Math.min(0, offsetX));
            offsetY = Math.max(getHeight() - h, Math.min(0, offsetY));
        }
        void reset() {
            zoom = 1f;
            offsetX = (getWidth() - bitmap.getWidth() * scale()) / 2f;
            offsetY = (getHeight() - bitmap.getHeight() * scale()) / 2f;
            clamp(); invalidate();
            if (zoomChanged != null) zoomChanged.run();
        }
        void setZoom(float value, float focusX, float focusY) {
            float old = scale();
            zoom = Math.max(1f, Math.min(4f, value));
            float next = scale();
            if (old > 0) {
                offsetX = focusX - (focusX - offsetX) * next / old;
                offsetY = focusY - (focusY - offsetY) * next / old;
            }
            clamp(); invalidate();
            if (zoomChanged != null) zoomChanged.run();
        }
        @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            super.onSizeChanged(w, h, oldw, oldh);
            if (w > 0 && h > 0 && !positioned) { positioned = true; reset(); }
        }
        @Override public boolean onTouchEvent(MotionEvent e) {
            scaler.onTouchEvent(e);
            if (e.getPointerCount() == 1 && !scaler.isInProgress()) {
                if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
                    lastX = e.getX(); lastY = e.getY();
                    if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                } else if (e.getActionMasked() == MotionEvent.ACTION_MOVE) {
                    offsetX += e.getX() - lastX; offsetY += e.getY() - lastY;
                    lastX = e.getX(); lastY = e.getY(); clamp(); invalidate();
                }
            }
            if (e.getActionMasked() == MotionEvent.ACTION_UP || e.getActionMasked() == MotionEvent.ACTION_CANCEL) {
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(false);
            }
            return true;
        }
        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            if (getWidth() == 0 || getHeight() == 0) return;
            if (!positioned) { positioned = true; reset(); }
            Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
            RectF dst = new RectF(offsetX, offsetY, offsetX + bitmap.getWidth() * scale(), offsetY + bitmap.getHeight() * scale());
            float cx = getWidth() / 2f, cy = getHeight() / 2f, radius = Math.min(getWidth(), getHeight()) / 2f - dp(3);
            canvas.save();
            Path circle = new Path(); circle.addCircle(cx, cy, radius, Path.Direction.CW);
            canvas.clipPath(circle);
            canvas.drawBitmap(bitmap, null, dst, paint);
            canvas.restore();
            Path shade = new Path(); shade.setFillType(Path.FillType.EVEN_ODD);
            shade.addRect(0, 0, getWidth(), getHeight(), Path.Direction.CW);
            shade.addCircle(cx, cy, radius, Path.Direction.CW);
            paint.setColor(0xAA101012); paint.setStyle(Paint.Style.FILL); canvas.drawPath(shade, paint);
            paint.setColor(FG); paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(dp(2));
            canvas.drawCircle(cx, cy, radius, paint);
        }
        Bitmap croppedBitmap() {
            float sc = scale();
            int side = Math.max(1, Math.min(bitmap.getWidth(), Math.min(bitmap.getHeight(), Math.round(Math.min(getWidth(), getHeight()) / sc))));
            int x = Math.max(0, Math.min(bitmap.getWidth() - side, Math.round(-offsetX / sc)));
            int y = Math.max(0, Math.min(bitmap.getHeight() - side, Math.round(-offsetY / sc)));
            Bitmap crop = Bitmap.createBitmap(bitmap, x, y, side, side);
            return Bitmap.createScaledBitmap(crop, 256, 256, true);
        }
    }

    ScrollView scroll(LinearLayout content) { return scroll(content, 22); }
    ScrollView scroll(LinearLayout content, int bottomDp) {
        final ScrollView s = new ScrollView(this); s.setBackgroundColor(BG); s.setFillViewport(true);
        final String tabKey = tab;
        s.setOnScrollChangeListener(new View.OnScrollChangeListener() {
            public void onScrollChange(View v, int x, int y, int ox, int oy) { tabScrollY.put(tabKey, y); } });
        final Integer savedY = tabScrollY.get(tabKey);
        if (savedY != null && savedY > 0) s.post(new Runnable() { public void run() { s.scrollTo(0, savedY); } });
        LinearLayout outer = new LinearLayout(this); outer.setOrientation(LinearLayout.VERTICAL); outer.setGravity(Gravity.CENTER_HORIZONTAL);
        int max = wideLandscape() ? dp(880) : dp(760); int w = windowWidthPx();
        content.setLayoutParams(new LinearLayout.LayoutParams(Math.min(w, max), -2));
        content.setPadding(dp(16), dp(14), dp(16), dp(bottomDp)); outer.addView(content); s.addView(outer); return s;
    }

    static class TabIcon extends View {
        final String kind; final boolean selected;
        TabIcon(Context c, String kind, boolean selected) { super(c); this.kind = kind; this.selected = selected; }
        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            paint.setColor(selected ? FG : MUT); paint.setStrokeCap(Paint.Cap.ROUND); paint.setStrokeJoin(Paint.Join.ROUND);
            float w = getWidth(), h = getHeight(), u = Math.min(w, h) / 24f;
            if ("plus".equals(kind)) {
                paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(2.2f * u);
                canvas.drawLine(12*u, 5*u, 12*u, 19*u, paint);
                canvas.drawLine(5*u, 12*u, 19*u, 12*u, paint);
            } else {
                Path house = new Path();
                house.moveTo(4*u, 11*u); house.lineTo(12*u, 4*u); house.lineTo(20*u, 11*u);
                house.lineTo(18.2f*u, 11*u); house.lineTo(18.2f*u, 20*u); house.lineTo(14.6f*u, 20*u);
                house.lineTo(14.6f*u, 14.8f*u); house.lineTo(9.4f*u, 14.8f*u); house.lineTo(9.4f*u, 20*u);
                house.lineTo(5.8f*u, 20*u); house.lineTo(5.8f*u, 11*u); house.close();
                if (selected) { paint.setStyle(Paint.Style.FILL); canvas.drawPath(house, paint); }
                else { paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(1.9f*u); canvas.drawPath(house, paint); }
            }
        }
    }
    View tabItem(String kind, String description, boolean selected, View.OnClickListener click) {
        FrameLayout item = new FrameLayout(this); item.setContentDescription(description); item.setClickable(true); item.setFocusable(true);
        item.setOnClickListener(click);
        if ("profile".equals(kind)) {
            FrameLayout ring = new FrameLayout(this); ring.setPadding(dp(2), dp(2), dp(2), dp(2));
            ring.setBackground(round(BG, 999, selected ? FG : MUT));
            ring.addView(avatar(profileName(), profilePhoto(), 34), new FrameLayout.LayoutParams(dp(34), dp(34)));
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(dp(40), dp(40)); lp.gravity = Gravity.CENTER; item.addView(ring, lp);
        } else {
            TabIcon icon = new TabIcon(this, kind, selected);
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(dp(30), dp(30)); lp.gravity = Gravity.CENTER; item.addView(icon, lp);
        }
        item.setLayoutParams(new LinearLayout.LayoutParams(0, -1, 1));
        return item;
    }
    View shell(LinearLayout content, final String active) {
        tab = active;
        FrameLayout root = new FrameLayout(this); root.setBackgroundColor(BG);
        root.setClipChildren(true); root.setClipToPadding(true);
        if ("twopane".equals(content.getTag())) root.addView(content, new FrameLayout.LayoutParams(-1, -1));
        else root.addView(scroll(content, 104), new FrameLayout.LayoutParams(-1, -1));
        LinearLayout bar = new LinearLayout(this); bar.setOrientation(LinearLayout.HORIZONTAL); bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackground(round(0xF21D1D20, 34, LINE)); bar.setPadding(dp(10), dp(6), dp(10), dp(6)); bar.setElevation(dp(10));
        // Tocar na aba já aberta não reconstrói a tela inteira de novo.
        bar.addView(tabItem("home", "Início", "home".equals(active), new View.OnClickListener() { public void onClick(View v) { if (!"home".equals(screen)) showHome(); } }));
        bar.addView(tabItem("plus", "Adicionar pessoa", "add".equals(active), new View.OnClickListener() { public void onClick(View v) { if (!"add".equals(screen)) showAdd(); } }));
        bar.addView(tabItem("profile", "Perfil e configurações", "settings".equals(active), new View.OnClickListener() { public void onClick(View v) { if (!"settings".equals(screen)) showSettings(); } }));
        int width = Math.min(windowWidthPx() - dp(28), dp(560));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(width, dp(68)); lp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL; lp.bottomMargin = dp(14);
        root.addView(bar, lp);
        return root;
    }
    LinearLayout header() {
        LinearLayout h = new LinearLayout(this); h.setOrientation(LinearLayout.HORIZONTAL); h.setGravity(Gravity.CENTER_VERTICAL);
        h.addView(image(R.drawable.logo_app, 46));
        LinearLayout col = new LinearLayout(this); col.setOrientation(LinearLayout.VERTICAL); col.setPadding(dp(10), 0, 0, 0);
        col.addView(image(R.drawable.nome_konex, 132));
        TextView sub = text("Conexão direta · By @thianmatos", 13, MUT, false); sub.setMaxLines(2); col.addView(sub);
        h.addView(col, new LinearLayout.LayoutParams(0, -2, 1)); return h;
    }
    void footer(LinearLayout root) {
        LinearLayout f = new LinearLayout(this); f.setOrientation(LinearLayout.VERTICAL); f.setGravity(Gravity.CENTER_HORIZONTAL); f.setPadding(0, dp(18), 0, 0);
        ImageView dev = image(R.drawable.logo_desenvolvedor, 58);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(dp(58), -2); dlp.gravity = Gravity.CENTER_HORIZONTAL; f.addView(dev, dlp);
        TextView t = text("KONEX " + version() + " · protótipo em testes", 12, MUT, false); t.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(-1, -2); tlp.gravity = Gravity.CENTER_HORIZONTAL; f.addView(t, tlp); root.addView(f);
    }
    String version() { try { android.content.pm.PackageInfo p = getPackageManager().getPackageInfo(getPackageName(), 0); return "v" + p.versionName + " (" + p.versionCode + ")"; } catch (Exception e) { return ""; } }
    void toast(final String s) {
        MainActivity owner = engineOwner;
        if (owner != null && owner != this) { owner.toast(s); return; }
        if (!uiAlive) return;
        runOnUiThread(new Runnable() { public void run() { if (uiAlive) Toast.makeText(MainActivity.this, s, Toast.LENGTH_LONG).show(); } });
    }
    void setStatus(final String s) {
        if (!uiAlive) return;
        runOnUiThread(new Runnable() { public void run() { if (statusView != null) statusView.setText(s); } });
    }
    void refresh() {
        MainActivity owner = engineOwner;
        if (owner != null && owner != this) { owner.refresh(); return; }
        if (!uiAlive) return;
        if (Looper.myLooper() != Looper.getMainLooper()) {
            runOnUiThread(new Runnable() { public void run() { refresh(); }});
            return;
        }
        if (refreshPending) return;
        refreshPending = true;
        uiHandler.post(refreshRunnable);
    }

    // Insets estáveis: com decorFits=false (API 30+), barras do sistema
    // e teclado viram padding da raiz uma vez só, sem adjustResize
    // brigando com reconstrução da conversa. Antes do IME mudar,
    // guardamos se estava no fim pra manter a última mensagem ancorada
    // acima do composer (sem pulo nem botão de descer sobre o balão).
    void applyWindowInsets(final View root) {
        if (Build.VERSION.SDK_INT < 30) {
            // Android 10 (tablet AJ-C58) não tem insets de IME: sem isto
            // chatKeyboardOpen nunca virava true lá e a guarda contra
            // reconstruir com o teclado aberto dependia só do foco.
            // Mede a parte da janela escondida atrás do teclado.
            root.getViewTreeObserver().addOnGlobalLayoutListener(
                new android.view.ViewTreeObserver.OnGlobalLayoutListener() {
                public void onGlobalLayout() {
                    if (!root.isAttachedToWindow()) return;
                    android.graphics.Rect visible = new android.graphics.Rect();
                    root.getWindowVisibleDisplayFrame(visible);
                    int decorHeight = getWindow().getDecorView().getHeight();
                    boolean open = decorHeight > 0
                        && decorHeight - visible.height() > Math.max(dp(120), decorHeight / 6);
                    if (open == chatKeyboardOpen) return;
                    chatKeyboardOpen = open;
                    if (open) { if ("chat".equals(screen)) composerImeWanted = true; }
                    else if (SystemClock.uptimeMillis() > imeRestoreGuardUntil) {
                        // Fechamento pelo usuário: a atualização adiada pode
                        // entrar, mas sem reabrir o teclado na reconstrução.
                        composerImeWanted = false;
                        if (chatRefreshDeferred) {
                            chatRefreshDeferred = false; refresh();
                        }
                    }
                }});
            return;
        }
        root.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            public WindowInsets onApplyWindowInsets(View v, WindowInsets insets) {
                android.graphics.Insets bars = insets.getInsets(WindowInsets.Type.systemBars());
                android.graphics.Insets ime = insets.getInsets(WindowInsets.Type.ime());
                boolean wasNearBottom = chatNearBottom;
                boolean wasKeyboardOpen = chatKeyboardOpen;
                int bottom = Math.max(bars.bottom, ime.bottom);
                if (v.getPaddingLeft() != bars.left || v.getPaddingTop() != bars.top
                        || v.getPaddingRight() != bars.right || v.getPaddingBottom() != bottom) {
                    v.setPadding(bars.left, bars.top, bars.right, bottom);
                }
                chatImeBottom = ime.bottom;
                chatKeyboardOpen = ime.bottom > dp(80);
                if (chatKeyboardOpen && "chat".equals(screen)) composerImeWanted = true;
                if ("chat".equals(screen) && chatScroll != null && wasNearBottom) {
                    final ScrollView sv = chatScroll;
                    sv.post(new Runnable() { public void run() {
                        if (chatScroll == sv && chatNearBottom) {
                            sv.fullScroll(View.FOCUS_DOWN); chatScrollY = sv.getScrollY();
                            if (chatDownButton != null) chatDownButton.setVisibility(View.GONE);
                        }
                    }});
                }
                if (wasKeyboardOpen && !chatKeyboardOpen
                        && SystemClock.uptimeMillis() > imeRestoreGuardUntil) {
                    // Fechamento pelo usuário (não a queda causada pela
                    // reconstrução): entra a atualização adiada sem que a
                    // reconstrução puxe o teclado de volta.
                    composerImeWanted = false;
                    if (chatRefreshDeferred) {
                        chatRefreshDeferred = false; refresh();
                    }
                }
                return insets;
            }
        });
        root.requestApplyInsets();
    }
    @Override public void setContentView(View view) {
        applyWindowInsets(view);
        super.setContentView(view);
    }
    void showSplash() {
        screen = "splash"; openChatId = null;
        FrameLayout root = new FrameLayout(this); root.setBackgroundColor(BG);
        // Proporções pelo lado menor da tela: nome menor, logo do
        // desenvolvedor maior (como nos outros apps), sem estourar no
        // tablet em paisagem nem ficar gigante no celular.
        android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
        int shortDp = Math.round(Math.min(dm.widthPixels, dm.heightPixels) / dm.density);
        int logoSize = Math.max(140, Math.min(190, Math.round(shortDp * 0.36f)));
        int nameWidth = Math.max(200, Math.min(260, Math.round(shortDp * 0.52f)));
        int devSize = Math.max(88, Math.min(116, Math.round(shortDp * 0.21f)));
        LinearLayout center = new LinearLayout(this); center.setOrientation(LinearLayout.VERTICAL); center.setGravity(Gravity.CENTER);
        center.setPadding(dp(24), 0, dp(24), dp(devSize + 64));
        ImageView logo = image(R.drawable.logo_app, logoSize);
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(dp(logoSize), -2); llp.gravity = Gravity.CENTER_HORIZONTAL; center.addView(logo, llp);
        ImageView name = image(R.drawable.nome_konex, nameWidth); name.setContentDescription("KONEX");
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(dp(nameWidth), -2); nlp.gravity = Gravity.CENTER_HORIZONTAL; center.addView(name, nlp);
        TextView sub = text("Mensagens de aparelho para aparelho", 15, MUT, false); sub.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-1, -2); slp.gravity = Gravity.CENTER_HORIZONTAL; center.addView(sub, slp);
        FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(-1, -1); clp.gravity = Gravity.CENTER; root.addView(center, clp);
        LinearLayout bottom = new LinearLayout(this); bottom.setOrientation(LinearLayout.VERTICAL); bottom.setGravity(Gravity.CENTER_HORIZONTAL);
        bottom.setPadding(dp(24), 0, dp(24), 0);
        TextView devLabel = text("DESENVOLVIDO POR", 11, MUT, true); devLabel.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(-1, -2); elp.gravity = Gravity.CENTER_HORIZONTAL; bottom.addView(devLabel, elp);
        ImageView devLogo = image(R.drawable.logo_desenvolvedor, devSize);
        LinearLayout.LayoutParams vlp = new LinearLayout.LayoutParams(dp(devSize), -2); vlp.gravity = Gravity.CENTER_HORIZONTAL; vlp.topMargin = dp(6); bottom.addView(devLogo, vlp);
        FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(-1, -2); blp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL; blp.bottomMargin = dp(28);
        root.addView(bottom, blp);
        logo.setAlpha(0f); logo.setScaleX(.82f); logo.setScaleY(.82f);
        logo.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(900).start();
        name.setAlpha(0f); name.animate().alpha(1f).setStartDelay(250).setDuration(700).start();
        final Handler h = new Handler(Looper.getMainLooper());
        final Runnable go = new Runnable() { public void run() { if ("splash".equals(screen)) showAfterSplash(); } };
        h.postDelayed(go, 2400);
        root.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { h.removeCallbacks(go); showAfterSplash(); } });
        setContentView(root);
    }

    // ---------- nome e permissões iniciais (onboarding) ----------
    // Na primeira abertura, cada pessoa informa o próprio nome: não
    // existe nome padrão de perfil. Quem atualizou de uma versão que
    // ainda não tinha nome salvo também passa por esta tela uma vez,
    // sem perder identidade, contatos ou mensagens. As permissões são
    // pedidas dentro do app, com explicação, em vez de um pedido solto
    // do Android. O passo de esconder o aviso permanente leva direto à
    // categoria certa nos ajustes: o Android não deixa o próprio app
    // esconder esse aviso, só a pessoa pode.
    boolean needsOnboarding() {
        return prefs != null && (!hasProfileName()
                || !prefs.getBoolean("onboardingPermissionsDone", false));
    }
    void showAfterSplash() {
        if (needsOnboarding()) showOnboarding(); else showHome();
    }
    void finishOnboarding() {
        String name = onboardingNameInput == null
                ? onboardingNameDraft.trim()
                : onboardingNameInput.getText().toString().trim();
        if (name.isEmpty() && onboardingNameInput == null) name = profileName();
        if (name.isEmpty()) {
            toast("Adicione seu nome para entrar no KONEX");
            updateOnboardingStatus();
            if (onboardingNameInput != null) onboardingNameInput.requestFocus();
            return;
        }
        // Commit síncrono: nome editado precisa estar gravado antes de
        // qualquer atualização/fechamento, sem depender da fila do apply.
        // A foto existente não é tocada aqui e continua preservada.
        if (!prefs.edit().putString("name", name)
                .putBoolean("onboardingPermissionsDone", true).commit()) {
            toast("Não foi possível salvar seu nome neste aparelho");
            return;
        }
        onboardingNameDraft = name;
        onboardingNameInput = null;
        onboardingNameStatus = null;
        onboardingNotifStatus = null; onboardingHideStatus = null; onboardingBatteryStatus = null;
        onboardingNotifButton = null; onboardingBatteryButton = null;
        broadcastProfile();
        showHome();
    }
    boolean notificationsAllowed() {
        try {
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (nm != null && !nm.areNotificationsEnabled()) return false;
        } catch (Exception ignored) {}
        return Build.VERSION.SDK_INT < 33
                || checkSelfPermission("android.permission.POST_NOTIFICATIONS") == PackageManager.PERMISSION_GRANTED;
    }
    int backgroundChannelImportance() {
        if (Build.VERSION.SDK_INT < 26) return -2;
        try {
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            NotificationChannel channel = nm == null ? null : nm.getNotificationChannel(KonexService.CHANNEL_ID);
            return channel == null ? -1 : channel.getImportance();
        } catch (Exception e) { return -1; }
    }
    String backgroundChannelStateText() {
        int importance = backgroundChannelImportance();
        if (importance == -2) return "Android sem categorias de notificação";
        if (importance == -1) return "categoria ainda não criada";
        if (importance == NotificationManager.IMPORTANCE_NONE)
            return "categoria desativada (aviso oculto; o recebimento continua)";
        if (importance == NotificationManager.IMPORTANCE_MIN)
            return "importância mínima (pode ser exibido na cortina de notificações)";
        return "importância " + importance + " (aviso visível)";
    }
    void ensureMessageChannels() {
        if (Build.VERSION.SDK_INT < 26) return;
        try {
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (nm == null) return;
            NotificationChannel loud = new NotificationChannel("msgs", "Mensagens", NotificationManager.IMPORTANCE_HIGH);
            loud.setDescription("Mensagens novas do KONEX");
            nm.createNotificationChannel(loud);
            NotificationChannel silent = new NotificationChannel("msgs_silent", "Mensagens sem som", NotificationManager.IMPORTANCE_DEFAULT);
            silent.setSound(null, null);
            nm.createNotificationChannel(silent);
        } catch (Exception ignored) {}
    }
    void openBackgroundChannelSettings() {
        try {
            // Garante que as categorias existem antes de abrir o ajuste,
            // inclusive numa instalação nova que nunca recebeu mensagem.
            KonexService.ensureChannel(this);
            ensureMessageChannels();
            Intent i;
            if (Build.VERSION.SDK_INT >= 26) {
                i = new Intent(android.provider.Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS);
                i.putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, getPackageName());
                i.putExtra(android.provider.Settings.EXTRA_CHANNEL_ID, KonexService.CHANNEL_ID);
            } else {
                i = new Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS);
                i.putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, getPackageName());
            }
            startActivity(i);
            toast("Desative somente \u201cRecebimento em segundo plano\u201d; mantenha \u201cMensagens\u201d ativada");
        } catch (Exception e) { toast("Não foi possível abrir o ajuste do aviso"); }
    }
    void openAppNotificationSettings() {
        try {
            Intent i = new Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS);
            i.putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, getPackageName());
            startActivity(i);
        } catch (Exception e) { toast("Não foi possível abrir os ajustes de notificação"); }
    }
    void requestOnboardingNotifications() {
        if (notificationsAllowed()) { updateOnboardingStatus(); return; }
        boolean askedBefore = prefs.getBoolean("onboardingNotifRequested", false);
        if (Build.VERSION.SDK_INT >= 33 && !askedBefore) {
            prefs.edit().putBoolean("onboardingNotifRequested", true).apply();
            requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 7);
        } else if (Build.VERSION.SDK_INT >= 33
                && shouldShowRequestPermissionRationale("android.permission.POST_NOTIFICATIONS")) {
            requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 7);
        } else {
            // Já negado de vez ou Android antigo com notificações
            // desligadas: o caminho é a tela de ajustes do app.
            openAppNotificationSettings();
        }
    }
    boolean batteryUnrestricted() {
        try {
            PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
            return pm != null && pm.isIgnoringBatteryOptimizations(getPackageName());
        } catch (Exception e) { return false; }
    }
    void openBatterySettings() {
        try {
            if (batteryUnrestricted()) { toast("A bateria já está liberada para o KONEX"); updateOnboardingStatus(); return; }
            Intent i = new Intent(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    Uri.parse("package:" + getPackageName()));
            startActivity(i);
        } catch (Exception e) { toast("Não foi possível abrir o ajuste de bateria"); }
    }
    void updateOnboardingStatus() {
        if (onboardingNameStatus != null) {
            String name = onboardingNameInput == null
                    ? onboardingNameDraft.trim()
                    : onboardingNameInput.getText().toString().trim();
            onboardingNameStatus.setText(name.isEmpty()
                    ? "Estado atual: nome pendente. O nome aparece em seu perfil e no convite."
                    : "Estado atual: nome pronto para salvar.");
            onboardingNameStatus.setTextColor(name.isEmpty() ? MUT : GREEN);
        }
        if (onboardingNotifStatus != null) {
            boolean allowed = notificationsAllowed();
            onboardingNotifStatus.setText(allowed
                    ? "Estado atual: permitido. Mensagens novas serão notificadas na tela."
                    : "Estado atual: bloqueado. As mensagens chegam, mas não são notificadas na tela.");
            onboardingNotifStatus.setTextColor(allowed ? GREEN : MUT);
            if (onboardingNotifButton != null) {
                onboardingNotifButton.setEnabled(!allowed);
                onboardingNotifButton.setAlpha(allowed ? 0.55f : 1f);
                onboardingNotifButton.setText(allowed
                        ? "Notificações de mensagem permitidas"
                        : "Permitir notificações de mensagem");
            }
        }
        if (onboardingHideStatus != null) {
            int importance = backgroundChannelImportance();
            boolean hidden = importance == NotificationManager.IMPORTANCE_NONE;
            onboardingHideStatus.setText(hidden
                    ? "Estado atual: aviso oculto. O recebimento continua e \u201cMensagens\u201d continua notificando."
                    : "Estado atual: " + backgroundChannelStateText() + ".");
            onboardingHideStatus.setTextColor(hidden ? GREEN : MUT);
        }
        if (onboardingBatteryStatus != null) {
            boolean free = batteryUnrestricted();
            onboardingBatteryStatus.setText(free
                    ? "Estado atual: bateria liberada para o KONEX."
                    : "Estado atual: a economia de bateria ainda pode encerrar o KONEX em segundo plano.");
            onboardingBatteryStatus.setTextColor(free ? GREEN : MUT);
            if (onboardingBatteryButton != null) {
                onboardingBatteryButton.setEnabled(!free);
                onboardingBatteryButton.setAlpha(free ? 0.55f : 1f);
                onboardingBatteryButton.setText(free
                        ? "Bateria já liberada"
                        : "Liberar a bateria para o KONEX");
            }
        }
    }
    void showOnboarding() {
        stopPlayback();
        screen = "onboarding"; tab = "onboarding"; openChatId = null; statusView = null;
        // Categorias criadas já no onboarding: o botão de esconder abre
        // a categoria certa mesmo antes da primeira mensagem/serviço.
        KonexService.ensureChannel(this);
        ensureMessageChannels();
        LinearLayout root = new LinearLayout(this); root.setOrientation(LinearLayout.VERTICAL);
        root.addView(header());
        TextView title = text("Antes de começar", 26, FG, true);
        title.setPadding(0, dp(20), 0, dp(4)); root.addView(title);
        root.addView(text("Informe seu nome e revise três ajustes para o recebimento e a notificação de mensagens com o aplicativo fechado, sem conta e sem servidor de push. Os ajustes podem ser feitos depois em Perfil e configurações.", 15, MUT, false));

        if (onboardingNameInput != null)
            onboardingNameDraft = onboardingNameInput.getText().toString();
        LinearLayout nameStep = card();
        nameStep.addView(text("1 · Adicionar seu nome", 18, FG, true));
        nameStep.addView(text("Este nome aparece em seu perfil, no convite e para os contatos. Nenhum nome vem preenchido.", 14, MUT, false));
        onboardingNameInput = input("Seu nome");
        onboardingNameInput.setSingleLine(true);
        onboardingNameInput.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_VARIATION_PERSON_NAME
                | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        onboardingNameInput.setText(onboardingNameDraft.trim().isEmpty()
                ? profileName() : onboardingNameDraft);
        onboardingNameInput.setSelection(onboardingNameInput.getText().length());
        onboardingNameInput.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            public void onTextChanged(CharSequence s, int start, int before, int count) {}
            public void afterTextChanged(Editable s) {
                onboardingNameDraft = s.toString();
                updateOnboardingStatus();
            }
        });
        nameStep.addView(onboardingNameInput);
        onboardingNameStatus = text("", 13, MUT, false);
        nameStep.addView(onboardingNameStatus);
        root.addView(nameStep);

        LinearLayout step1 = card();
        step1.addView(text("2 · Permitir notificações de mensagem", 18, FG, true));
        step1.addView(text("Permite notificar mensagens novas, com foto e prévia conforme suas configurações. Sem essa permissão, as mensagens chegam sem aviso na tela.", 14, MUT, false));
        onboardingNotifStatus = text("", 13, MUT, false);
        step1.addView(onboardingNotifStatus);
        onboardingNotifButton = button("Permitir notificações de mensagem", true);
        onboardingNotifButton.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
            requestOnboardingNotifications();
        }});
        step1.addView(onboardingNotifButton);
        root.addView(step1);

        LinearLayout step2 = card();
        step2.addView(text("3 · Ocultar o aviso \u201cRecebendo mensagens\u201d", 18, FG, true));
        step2.addView(text("Para receber mensagens com o aplicativo fechado, sem push do Google, o Android exige um aviso permanente mínimo. O KONEX não pode ocultar esse aviso automaticamente. Desativar a categoria não interrompe o recebimento nem as notificações de mensagem.", 14, MUT, false));
        step2.addView(text("1. Toque no botão abaixo para abrir a categoria correspondente nos ajustes do Android.\n2. Desative somente \u201cRecebimento em segundo plano\u201d (ou defina como silencioso/minimizado).\n3. Retorne ao KONEX. Não desative \u201cMensagens\u201d nem as notificações do aplicativo.", 14, FG, false));
        onboardingHideStatus = text("", 13, MUT, false);
        step2.addView(onboardingHideStatus);
        Button hide = button("Abrir a categoria do aviso", true);
        hide.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
            openBackgroundChannelSettings();
        }});
        step2.addView(hide);
        root.addView(step2);

        LinearLayout step3 = card();
        step3.addView(text("4 · Liberar a bateria (opcional)", 18, FG, true));
        step3.addView(text("Alguns aparelhos encerram aplicativos em segundo plano para economizar bateria. Liberar o KONEX ajuda no recebimento imediato com o aplicativo fechado.", 14, MUT, false));
        onboardingBatteryStatus = text("", 13, MUT, false);
        step3.addView(onboardingBatteryStatus);
        onboardingBatteryButton = button("Liberar a bateria para o KONEX", false);
        onboardingBatteryButton.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
            openBatterySettings();
        }});
        step3.addView(onboardingBatteryButton);
        root.addView(step3);

        Button done = button("Concluir e entrar no KONEX", true);
        done.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { finishOnboarding(); } });
        root.addView(done);
        Button skip = button("Ignorar os ajustes e entrar no KONEX", false);
        skip.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { finishOnboarding(); } });
        root.addView(skip);
        footer(root);
        setContentView(scroll(root, 24));
        updateOnboardingStatus();
    }

    // ---------- tablet em paisagem: duas colunas, sem esticar ----------
    boolean wideLandscape() {
        // Configuration já traz a orientação nova na rotação; as métricas
        // do display podem vir transitórias e montar uma coluna com a
        // largura da outra, gerando o quadro sobreposto no tablet.
        android.content.res.Configuration cfg = getResources().getConfiguration();
        return cfg.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
            && cfg.screenWidthDp >= 840;
    }
    int windowWidthPx() {
        android.content.res.Configuration cfg = getResources().getConfiguration();
        if (cfg.screenWidthDp > 0) return dp(cfg.screenWidthDp);
        return getResources().getDisplayMetrics().widthPixels;
    }
    int chatColWidthPx() {
        int w = windowWidthPx();
        return wideLandscape() ? Math.max(dp(320), w - dp(381)) : Math.min(w, dp(820));
    }
    void rememberLayoutConfig(android.content.res.Configuration cfg) {
        lastConfigOrientation = cfg.orientation;
        lastConfigWide = cfg.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
            && cfg.screenWidthDp >= 840;
        lastConfigFontScale = cfg.fontScale;
        lastConfigDensity = cfg.densityDpi;
    }
    @Override public void onConfigurationChanged(android.content.res.Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        // Teclado abrindo/fechando muda screenSize no tablet, mas não
        // muda orientação, colunas, fonte nem densidade: não é rotação
        // e não pode reconstruir a página (era isso que fazia a tela
        // "recarregar" e o teclado sair). Só layout de verdade reconstrói.
        boolean wideNow = newConfig.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
            && newConfig.screenWidthDp >= 840;
        boolean layoutSame = lastConfigOrientation == newConfig.orientation
            && lastConfigWide == wideNow
            && lastConfigFontScale == newConfig.fontScale
            && lastConfigDensity == newConfig.densityDpi;
        rememberLayoutConfig(newConfig);
        if (layoutSame) return;
        if ("splash".equals(screen) || "scan".equals(screen)) return;
        if ("onboarding".equals(screen)) { showOnboarding(); return; }
        // Espera a janela terminar de girar/redimensionar e reconstrói uma
        // vez só, já com a largura final: nada de colunas sobrepostas.
        uiHandler.removeCallbacks(configRefreshRunnable);
        uiHandler.postDelayed(configRefreshRunnable, 180);
    }
    View contactsPane(final String selectedId) {
        homeTickViews.clear();
        LinearLayout col = new LinearLayout(this); col.setOrientation(LinearLayout.VERTICAL);
        col.setBackgroundColor(BG); col.setPadding(dp(14), dp(12), dp(10), dp(104));
        col.addView(header());
        TextView title = text("Contatos", 24, FG, true); title.setPadding(0, dp(16), 0, dp(6)); col.addView(title);
        JSONArray cs = contacts();
        ArrayList<JSONObject> ordered = new ArrayList<JSONObject>();
        for (int i = 0; i < cs.length(); i++) { JSONObject c = cs.optJSONObject(i); if (c != null) ordered.add(c); }
        // Último carimbo de cada contato uma vez só: o comparador
        // relia as mensagens dos dois lados a cada comparação.
        final Map<String, Long> lastTs = new HashMap<String, Long>();
        for (JSONObject c : ordered) {
            JSONArray ms = messages(c.optString("id"));
            lastTs.put(c.optString("id"),
                ms.length() == 0 ? 0L : ms.optJSONObject(ms.length() - 1).optLong("ts"));
        }
        Collections.sort(ordered, new Comparator<JSONObject>() { public int compare(JSONObject a, JSONObject b) {
            long at = lastTs.get(a.optString("id")), bt = lastTs.get(b.optString("id"));
            if (at != bt) return at > bt ? -1 : 1;
            return contactName(a).compareToIgnoreCase(contactName(b));
        }});
        if (ordered.isEmpty()) {
            LinearLayout empty = card();
            empty.addView(text("Nenhum contato ainda", 19, FG, true));
            empty.addView(text("Adicione um contato pelo botão central ou compartilhe seu convite.", 14, MUT, false));
            Button add = button("Adicionar pessoa", true);
            add.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { showAdd(); } });
            empty.addView(add); col.addView(empty);
        }
        for (final JSONObject c : ordered) {
            boolean selected = c.optString("id").equals(selectedId);
            LinearLayout row = new LinearLayout(this); row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setBackground(round(selected ? CARD2 : CARD, 22, selected ? FG : LINE));
            row.setPadding(dp(12), dp(11), dp(14), dp(11));
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, -2);
            rlp.setMargins(0, dp(4), 0, dp(4)); row.setLayoutParams(rlp);
            FrameLayout photoWrap = new FrameLayout(this);
            photoWrap.setLayoutParams(new LinearLayout.LayoutParams(dp(58), dp(58)));
            photoWrap.addView(avatar(contactName(c), c.optString("photo"), 58),
                new FrameLayout.LayoutParams(dp(58), dp(58)));
            View dot = new View(this); dot.setBackground(round(GREEN, 999, BG));
            dot.setContentDescription("Com o KONEX aberto");
            dot.setVisibility(contactAppOpen(c) ? View.VISIBLE : View.GONE);
            FrameLayout.LayoutParams dlp = new FrameLayout.LayoutParams(dp(14), dp(14));
            dlp.gravity = Gravity.BOTTOM | Gravity.RIGHT;
            photoWrap.addView(dot, dlp);
            presenceDots.put(c.optString("id"), dot);
            row.addView(photoWrap);
            LinearLayout info = new LinearLayout(this); info.setOrientation(LinearLayout.VERTICAL);
            info.setPadding(dp(13), 0, dp(8), 0);
            TextView name = text(contactName(c) + (c.optBoolean("blocked") ? " · com bloqueio"
                : c.optBoolean("muted") ? " · notificações silenciadas" : ""), 18, FG, true);
            name.setSingleLine(true); name.setEllipsize(TextUtils.TruncateAt.END);
            info.addView(name);
            JSONArray ms = messages(c.optString("id"));
            String draft = drafts.get(c.optString("id"));
            String preview = "Toque para conversar"; int previewColor = MUT;
            if (draft != null && !draft.trim().isEmpty()) {
                preview = "Rascunho: " + draft.trim().replace('\n', ' '); previewColor = GREEN;
            } else if (ms.length() > 0) preview = previewText(ms.optJSONObject(ms.length() - 1));
            TextView lastView = text(preview, 14, previewColor, false);
            lastView.setSingleLine(true); lastView.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout previewRow = new LinearLayout(this); previewRow.setOrientation(LinearLayout.HORIZONTAL);
            previewRow.setGravity(Gravity.CENTER_VERTICAL);
            if (draft == null && ms.length() > 0) {
                JSONObject last = ms.optJSONObject(ms.length() - 1);
                if (last.optBoolean("mine") && !last.optBoolean("deleted")) {
                    int state = tickState(last);
                    TickView tick = new TickView(this, state, state == 3 ? BLUE : MUT);
                    LinearLayout.LayoutParams tickLp = new LinearLayout.LayoutParams(dp(state == 0 ? 14 : 19), dp(14));
                    tickLp.setMargins(0, 0, dp(5), 0);
                    previewRow.addView(tick, tickLp);
                    homeTickViews.put(c.optString("id"), tick);
                }
            }
            previewRow.addView(lastView, new LinearLayout.LayoutParams(0, -2, 1));
            info.addView(previewRow);
            row.addView(info, new LinearLayout.LayoutParams(0, -2, 1));
            LinearLayout rightCol = new LinearLayout(this); rightCol.setOrientation(LinearLayout.VERTICAL);
            rightCol.setGravity(Gravity.RIGHT);
            if (ms.length() > 0) {
                long ts = ms.optJSONObject(ms.length() - 1).optLong("ts");
                boolean today = new SimpleDateFormat("yyyyMMdd", Locale.getDefault()).format(new Date(ts))
                    .equals(new SimpleDateFormat("yyyyMMdd", Locale.getDefault()).format(new Date()));
                int unread = unreadCount(c.optString("id"));
                TextView when = text(new SimpleDateFormat(today ? "HH:mm" : "dd/MM", Locale.getDefault())
                    .format(new Date(ts)), 12, unread > 0 ? GREEN : MUT, unread > 0);
                when.setGravity(Gravity.RIGHT); rightCol.addView(when);
                if (unread > 0 && !selected) {
                    TextView badge = text(String.valueOf(unread), 12, 0xFF101012, true);
                    badge.setGravity(Gravity.CENTER); badge.setBackground(round(GREEN, 999, 0));
                    badge.setPadding(dp(7), dp(1), dp(7), dp(1));
                    LinearLayout.LayoutParams badgeLp = new LinearLayout.LayoutParams(-2, -2);
                    badgeLp.gravity = Gravity.RIGHT; badgeLp.setMargins(0, dp(5), 0, 0);
                    rightCol.addView(badge, badgeLp);
                }
            }
            row.addView(rightCol);
            row.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
                showChat(c, true); connect(c); } });
            col.addView(row);
        }
        ScrollView sv = new ScrollView(this); sv.setBackgroundColor(BG); sv.setFillViewport(true);
        sv.setClipChildren(true); sv.setClipToPadding(true);
        col.setClipChildren(true); col.setClipToPadding(true);
        sv.addView(col);
        return sv;
    }
    View chatPlaceholderPane() {
        LinearLayout pane = new LinearLayout(this); pane.setOrientation(LinearLayout.VERTICAL);
        pane.setGravity(Gravity.CENTER); pane.setBackgroundColor(BG);
        pane.setPadding(dp(32), dp(32), dp(32), dp(104));
        pane.addView(image(R.drawable.logo_app, 92));
        ImageView nameImg = new ImageView(this);
        nameImg.setImageResource(R.drawable.nome_konex);
        nameImg.setScaleType(ImageView.ScaleType.FIT_CENTER);
        nameImg.setContentDescription("KONEX");
        LinearLayout.LayoutParams nameLp = new LinearLayout.LayoutParams(dp(240), dp(64));
        nameLp.setMargins(0, dp(14), 0, dp(6));
        pane.addView(nameImg, nameLp);
        TextView hint = text("Escolha uma conversa à esquerda para começar.", 15, MUT, false);
        hint.setGravity(Gravity.CENTER);
        pane.addView(hint);
        return pane;
    }

    String homeSignature() {
        StringBuilder sb = new StringBuilder();
        JSONArray cs = contacts();
        for (int i = 0; i < cs.length(); i++) { JSONObject c = cs.optJSONObject(i); if (c == null) continue;
            String id = c.optString("id");
            JSONArray ms = messages(id);
            JSONObject last = ms.length() == 0 ? null : ms.optJSONObject(ms.length() - 1);
            sb.append(id).append('|').append(contactName(c)).append('|')
              .append(c.optString("photo").hashCode()).append('|')
              .append(c.optBoolean("blocked")).append(c.optBoolean("muted")).append('|')
              .append(ms.length()).append('|')
              .append(last == null ? "" : last.optString("id") + last.optLong("ts") + tickState(last) + previewText(last)).append('|')
              .append(unreadCount(id)).append('|').append(drafts.get(id)).append(';');
        }
        return sb.toString();
    }
    // Assinatura estrutural da conversa: tudo que muda o desenho dos
    // balões, MENOS o status de entrega (na fila/enviada/entregue/
    // visualizado/ouvido e carimbos), que atualiza no lugar. Sem isso,
    // cada ack mudava o hash do JSON inteiro e reconstruía a conversa
    // toda, atrasando o tique em relação à lista de contatos.
    // Transferência em andamento (enviando/recebendo, progresso) e
    // cancelada continuam estruturais: mudam anel/botões do balão.
    String chatSignature(JSONObject c) {
        String cid = c.optString("id");
        StringBuilder sb = new StringBuilder();
        sb.append(cid).append('|').append(contactName(c)).append('|')
          .append(c.optString("photo").hashCode()).append('|');
        JSONArray ms = messages(cid);
        int sigStart = Math.max(0, ms.length() - Math.max(120, chatRenderLimit));
        sb.append("janela").append(sigStart).append('/').append(chatRenderLimit).append('|');
        for (int i = sigStart; i < ms.length(); i++) {
            JSONObject m = ms.optJSONObject(i); if (m == null) continue;
            String st = m.optString("status");
            sb.append(m.optString("id")).append(',').append(m.optBoolean("mine")).append(',')
              .append(m.optLong("ts")).append(',').append(m.optString("text").hashCode()).append(',')
              .append(m.optString("type")).append(',').append(m.optBoolean("deleted")).append(',')
              .append(m.optBoolean("edited")).append(',').append(m.optBoolean("forwarded")).append(',')
              .append(m.optString("reactionMine")).append(',').append(m.optString("reactionTheirs")).append(',')
              .append(m.optString("replyId")).append(',').append(m.optString("file")).append(',')
              .append(m.optString("fileName")).append(',').append(m.optLong("dur")).append(',');
            if ("enviando".equals(st) || "recebendo".equals(st) || "cancelada".equals(st))
                sb.append(st).append(m.optInt("progress") / 5);
            sb.append(';');
        }
        sb.append('|').append(ms.length()).append('|')
          .append(stickerPanelOpen).append(stickerTab).append('|')
          .append(selectingMessages).append(selectedMsgIds.size()).append('|')
          .append(replyTarget == null ? "" : replyTarget.optString("id")).append('|').append(playingId).append('|')
          .append(chatMineColor(c)).append(chatTheirsColor(c)).append(chatBgColor(c))
          .append(chatBgImageFile(c) == null ? 0 : chatBgImageFile(c).lastModified());
        return sb.toString();
    }
    void showHome() {
        composerImeWanted = false;
        stopSelecting();
        stopPlayback();
        screen = "home"; openChatId = null; statusView = null; presenceDots.clear(); homeTickViews.clear();
        if (wideLandscape()) {
            LinearLayout panes = new LinearLayout(this); panes.setOrientation(LinearLayout.HORIZONTAL);
            panes.setBackgroundColor(BG); panes.setTag("twopane");
            panes.setClipChildren(true); panes.setClipToPadding(true);
            panes.addView(contactsPane(null), new LinearLayout.LayoutParams(dp(380), -1));
            View divider = new View(this); divider.setBackgroundColor(LINE);
            panes.addView(divider, new LinearLayout.LayoutParams(dp(1), -1));
            panes.addView(chatPlaceholderPane(), new LinearLayout.LayoutParams(0, -1, 1));
            renderedHomeSig = homeSignature();
            setContentView(shell(panes, "home"));
            startPresenceUiTick();
            return;
        }
        LinearLayout root = new LinearLayout(this); root.setOrientation(LinearLayout.VERTICAL);
        root.addView(header());
        TextView title = text("Contatos", 24, FG, true); title.setPadding(0, dp(18), 0, dp(4)); root.addView(title);

        JSONArray cs = contacts();
        ArrayList<JSONObject> ordered = new ArrayList<JSONObject>();
        for (int i = 0; i < cs.length(); i++) { JSONObject c = cs.optJSONObject(i); if (c != null) ordered.add(c); }
        // Último carimbo de cada contato uma vez só: o comparador
        // relia as mensagens dos dois lados a cada comparação.
        final Map<String, Long> lastTs = new HashMap<String, Long>();
        for (JSONObject c : ordered) {
            JSONArray ms = messages(c.optString("id"));
            lastTs.put(c.optString("id"),
                ms.length() == 0 ? 0L : ms.optJSONObject(ms.length() - 1).optLong("ts"));
        }
        Collections.sort(ordered, new Comparator<JSONObject>() { public int compare(JSONObject a, JSONObject b) {
            long at = lastTs.get(a.optString("id")), bt = lastTs.get(b.optString("id"));
            if (at != bt) return at > bt ? -1 : 1;
            return contactName(a).compareToIgnoreCase(contactName(b));
        }});

        if (ordered.isEmpty()) {
            LinearLayout empty = card();
            empty.addView(text("Nenhum contato ainda", 19, FG, true));
            empty.addView(text("Adicione um contato pelo botão central ou compartilhe seu convite.", 14, MUT, false));
            Button add = button("Adicionar pessoa", true);
            add.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { showAdd(); } });
            empty.addView(add); root.addView(empty);
        }
        for (final JSONObject c : ordered) {
            LinearLayout row = new LinearLayout(this); row.setOrientation(LinearLayout.HORIZONTAL); row.setGravity(Gravity.CENTER_VERTICAL);
            row.setBackground(round(CARD, 22, LINE)); row.setPadding(dp(12), dp(11), dp(14), dp(11));
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, -2); rlp.setMargins(0, dp(4), 0, dp(4)); row.setLayoutParams(rlp);

            FrameLayout photoWrap = new FrameLayout(this); photoWrap.setLayoutParams(new LinearLayout.LayoutParams(dp(58), dp(58)));
            photoWrap.addView(avatar(contactName(c), c.optString("photo"), 58), new FrameLayout.LayoutParams(dp(58), dp(58)));
            // Bolinha verde = pessoa com o KONEX aberto em primeiro plano
            // agora. Conexão direta/relay em segundo plano não acende.
            View dot = new View(this); dot.setBackground(round(GREEN, 999, BG));
            dot.setContentDescription("Com o KONEX aberto");
            dot.setVisibility(contactAppOpen(c) ? View.VISIBLE : View.GONE);
            FrameLayout.LayoutParams dlp = new FrameLayout.LayoutParams(dp(14), dp(14)); dlp.gravity = Gravity.BOTTOM | Gravity.RIGHT;
            photoWrap.addView(dot, dlp);
            presenceDots.put(c.optString("id"), dot);
            row.addView(photoWrap);

            LinearLayout col = new LinearLayout(this); col.setOrientation(LinearLayout.VERTICAL); col.setPadding(dp(13), 0, dp(8), 0);
            TextView name = text(contactName(c) + (c.optBoolean("blocked") ? " · com bloqueio" : c.optBoolean("muted") ? " · notificações silenciadas" : ""), 18, FG, true); name.setSingleLine(true); name.setEllipsize(android.text.TextUtils.TruncateAt.END);
            col.addView(name);
            JSONArray ms = messages(c.optString("id"));
            String draft = drafts.get(c.optString("id"));
            LinearLayout previewRow = new LinearLayout(this); previewRow.setOrientation(LinearLayout.HORIZONTAL);
            previewRow.setGravity(Gravity.CENTER_VERTICAL);
            if (draft == null && ms.length() > 0) {
                JSONObject last = ms.optJSONObject(ms.length() - 1);
                if (last.optBoolean("mine") && !last.optBoolean("deleted")) {
                    int state = tickState(last);
                    TickView tick = new TickView(this, state, state == 3 ? BLUE : MUT);
                    LinearLayout.LayoutParams tickLp = new LinearLayout.LayoutParams(dp(state == 0 ? 14 : 19), dp(14));
                    tickLp.setMargins(0, 0, dp(5), 0);
                    previewRow.addView(tick, tickLp);
                    homeTickViews.put(c.optString("id"), tick);
                }
            }
            String preview = "Toque para conversar";
            int previewColor = MUT;
            if (draft != null && !draft.trim().isEmpty()) { preview = "Rascunho: " + draft.trim().replace('\n', ' '); previewColor = GREEN; }
            else if (ms.length() > 0) { JSONObject last = ms.optJSONObject(ms.length() - 1);
                preview = previewText(last); }
            TextView lastView = text(preview, 14, previewColor, false); lastView.setSingleLine(true); lastView.setEllipsize(android.text.TextUtils.TruncateAt.END);
            previewRow.addView(lastView, new LinearLayout.LayoutParams(0, -2, 1));
            col.addView(previewRow);
            row.addView(col, new LinearLayout.LayoutParams(0, -2, 1));

            LinearLayout rightCol = new LinearLayout(this); rightCol.setOrientation(LinearLayout.VERTICAL);
            rightCol.setGravity(Gravity.RIGHT);
            if (ms.length() > 0) {
                long ts = ms.optJSONObject(ms.length() - 1).optLong("ts");
                boolean today = new SimpleDateFormat("yyyyMMdd", Locale.getDefault()).format(new Date(ts))
                    .equals(new SimpleDateFormat("yyyyMMdd", Locale.getDefault()).format(new Date()));
                int unread = unreadCount(c.optString("id"));
                TextView when = text(new SimpleDateFormat(today ? "HH:mm" : "dd/MM", Locale.getDefault()).format(new Date(ts)), 12, unread > 0 ? GREEN : MUT, unread > 0);
                when.setGravity(Gravity.RIGHT); rightCol.addView(when);
                if (unread > 0) {
                    TextView badge = text(String.valueOf(unread), 12, 0xFF101012, true);
                    badge.setGravity(Gravity.CENTER); badge.setBackground(round(GREEN, 999, 0));
                    badge.setPadding(dp(7), dp(1), dp(7), dp(1));
                    LinearLayout.LayoutParams badgeLp = new LinearLayout.LayoutParams(-2, -2);
                    badgeLp.gravity = Gravity.RIGHT; badgeLp.setMargins(0, dp(5), 0, 0);
                    rightCol.addView(badge, badgeLp);
                }
            }
            row.addView(rightCol);
            row.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { showChat(c, true); connect(c); } });
            root.addView(row);
        }
        renderedHomeSig = homeSignature();
        setContentView(shell(root, "home"));
        startPresenceUiTick();
    }

    void showAdd() {
        stopPlayback();
        screen = "add"; openChatId = null; statusView = null;
        LinearLayout root = new LinearLayout(this); root.setOrientation(LinearLayout.VERTICAL);
        root.addView(header());
        LinearLayout actions = card(); actions.addView(text("Adicionar pessoa", 22, FG, true));
        actions.addView(text("O convite contém sua chave pública e seu endereço de conexão direta. Não é necessária conta nem número de telefone. Na mesma rede, a conexão é direta; em redes diferentes, um relay público repassa o pacote criptografado sem ler o conteúdo.", 14, MUT, false));
        Button scan = button("Escanear QR do contato", true); scan.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { requestQrScan(); } }); actions.addView(scan);
        Button invite = button("Seu convite (QR e código)", false); invite.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { inviteDialog(); } }); actions.addView(invite);
        Button add = button("Adicionar pelo código", false); add.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { addDialog(); } }); actions.addView(add);
        Button find = button("Procurar na mesma rede", false); find.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { discover(); } }); actions.addView(find);
        root.addView(actions);
        setContentView(shell(root, "add"));
    }

    void showSettings() {
        stopPlayback();
        screen = "settings"; openChatId = null;
        LinearLayout root = new LinearLayout(this); root.setOrientation(LinearLayout.VERTICAL);
        root.addView(header());
        TextView title = text("Perfil e configurações", 24, FG, true); title.setPadding(0, dp(18), 0, dp(4)); root.addView(title);

        LinearLayout profile = card();
        LinearLayout prow = new LinearLayout(this); prow.setOrientation(LinearLayout.HORIZONTAL); prow.setGravity(Gravity.CENTER_VERTICAL);
        prow.addView(avatar(profileName(), profilePhoto(), 72));
        LinearLayout pcol = new LinearLayout(this); pcol.setOrientation(LinearLayout.VERTICAL); pcol.setPadding(dp(14), 0, 0, 0);
        pcol.addView(text(hasProfileName() ? profileName() : "Adicionar seu nome", 22, FG, true));
        pcol.addView(text("Sua chave: " + prettyId(myId), 13, MUT, false));
        statusView = text(conns.isEmpty() ? "Conexão direta ativa em " + localIp() + ":" + PORT : conns.size() + " conexão direta aberta", 13, GREEN, false);
        pcol.addView(statusView); prow.addView(pcol, new LinearLayout.LayoutParams(0, -2, 1)); profile.addView(prow);
        Button edit = button("Editar perfil", false); edit.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { profileDialog(); } }); profile.addView(edit);
        root.addView(profile);

        LinearLayout appearance = card();
        appearance.addView(text("Aparência das conversas", 18, FG, true));
        appearance.addView(text("Cores dos balões e fundo para todas as conversas. Em uma conversa, nos dados do contato, é possível personalizar somente aquela conversa.", 14, MUT, false));
        Button appearanceBtn = button("Personalizar cores e fundo", false);
        appearanceBtn.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { themeDialog(null); } });
        appearance.addView(appearanceBtn);
        root.addView(appearance);

        LinearLayout privacy = card();
        privacy.addView(text("Privacidade e notificações", 18, FG, true));
        privacy.addView(text("Defina o que aparece nas notificações e quais informações são compartilhadas com os contatos.", 14, MUT, false));
        String[][] toggles = {
            {"backgroundService", "Receber com o aplicativo fora da tela"},
            {"notifOn", "Notificações de mensagem"},
            {"notifName", "Mostrar nome de quem enviou"},
            {"notifPreview", "Mostrar prévia da mensagem"},
            {"notifPhoto", "Mostrar foto de quem enviou"},
            {"notifSound", "Som da notificação"},
            {"notifVibrate", "Vibrar ao receber mensagem"},
            {"sendVibrate", "Vibrar ao enviar mensagem"},
            {"gestureVibrate", "Vibrar nos gestos (deslizar, segurar e gravar áudio)"},
            {"readReceipts", "Confirmações de leitura (tiques azuis)"},
            {"typingShare", "Avisar quando você estiver digitando"},
            {"sharePhoto", "Compartilhar sua foto de perfil"},
            {"relayOn", "Relay público (caminho principal)"}
        };
        for (final String[] toggle : toggles) {
            boolean on = prefs.getBoolean(toggle[0], true);
            Button b = button(toggle[1] + ": " + (on ? "ligado" : "desligado"), false);
            b.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
                boolean next = !prefs.getBoolean(toggle[0], true);
                prefs.edit().putBoolean(toggle[0], next).apply();
                if ("backgroundService".equals(toggle[0])) {
                    if (next) { if (!running) startNetwork(); startBackgroundService(); }
                    else { disableBackground(); stopBackgroundService(); }
                }
                if ("sharePhoto".equals(toggle[0])) broadcastProfile();
                if ("relayOn".equals(toggle[0])) { if (next) { if (!running) startNetwork(); else startRelay(); } else stopRelay(); }
                if (next && "notifVibrate".equals(toggle[0])) vibrateReceive();
                if (next && "sendVibrate".equals(toggle[0])) vibrateSend();
                if (next && "gestureVibrate".equals(toggle[0])) vibrateGesture();
                ((Button) v).setText(toggle[1] + ": " + (next ? "ligado" : "desligado"));
            }});
            privacy.addView(b);
        }
        privacy.addView(text("Para receber e notificar mensagens com o aplicativo fechado, sem conta e sem servidor de push, o Android exige um serviço em primeiro plano com um aviso permanente. Com o KONEX aberto, o aviso fica oculto; com o aplicativo fechado, ele tem importância mínima, é silencioso e não exibe conteúdo na tela de bloqueio segura. Alguns aparelhos ainda podem exibi-lo na cortina de notificações. Para ocultá-lo, toque no botão abaixo e desative somente a categoria \u201cRecebimento em segundo plano\u201d (ou defina como silencioso/minimizado). A categoria \u201cMensagens\u201d continuará notificando normalmente. Somente um serviço de push (como o FCM do Google, com conta/servidor) eliminaria esse aviso por completo. Sem ele, desativar o recebimento acima faz as mensagens chegarem somente ao abrir o KONEX.", 13, MUT, false));
        Button hideNotice = button("Ocultar o aviso permanente", false);
        hideNotice.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
            openBackgroundChannelSettings();
        }});
        privacy.addView(hideNotice);
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission("android.permission.POST_NOTIFICATIONS") != PackageManager.PERMISSION_GRANTED) {
            privacy.addView(text("As notificações do KONEX estão bloqueadas no Android. As mensagens podem chegar em segundo plano, mas não serão exibidas. Permita as notificações abaixo.", 13, MUT, false));
            Button notifPerm = button("Permitir notificações do KONEX", false);
            notifPerm.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
                requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 7);
            }});
            privacy.addView(notifPerm);
        }
        Button battery = button("Liberar a bateria para o KONEX", false);
        battery.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
            try {
                PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
                if (pm != null && pm.isIgnoringBatteryOptimizations(getPackageName())) {
                    toast("A bateria já está liberada para o KONEX");
                    return;
                }
                Intent i = new Intent(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    Uri.parse("package:" + getPackageName()));
                startActivity(i);
            } catch (Exception e) { toast("Não foi possível abrir o ajuste de bateria"); }
        }});
        privacy.addView(battery);
        JSONArray allContacts = contacts();
        boolean hasBlocked = false;
        for (int i = 0; i < allContacts.length(); i++) {
            final JSONObject blocked = allContacts.optJSONObject(i);
            if (blocked == null || !blocked.optBoolean("blocked")) continue;
            if (!hasBlocked) { privacy.addView(text("Contatos bloqueados", 16, FG, true)); hasBlocked = true; }
            Button unblock = button("Desbloquear " + contactName(blocked), false);
            unblock.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
                setContactField(blocked.optString("id"), "blocked", false); rebuildRelayTopics();
                toast(contactName(blocked) + " · bloqueio removido");
                showSettings();
            }});
            privacy.addView(unblock);
        }
        root.addView(privacy);

        LinearLayout relay = card(); relay.addView(text("Relay e conexão direta", 18, FG, true));
        relay.addView(text("Em redes diferentes, as mensagens criptografadas de ponta a ponta são repassadas por relays públicos e gratuitos (HiveMQ, EMQX, ConnectMQ e Mosquitto), sem conta. O relay não lê nem armazena o conteúdo. As conexões com os relays permanecem abertas em paralelo e o aplicativo mede a latência e o congestionamento de cada um, intercalando os caminhos menos lentos e evitando temporariamente os congestionados. A conexão direta entre aparelhos é tentada em segundo plano, sem atrasar o envio, e é usada para mídia grande e quando não há relay. Se o contato estiver offline, a mensagem permanece na fila neste aparelho. Estado: " + relayStatus + ".", 14, MUT, false));
        Button diag = button("Copiar diagnóstico", false); diag.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { copy("diagnóstico", diagnostic()); toast("Diagnóstico copiado"); } }); relay.addView(diag);
        root.addView(relay);
        // Último botão da aba de perfil: buscar atualização no GitHub.
        // O rótulo mostra o estado (buscando, disponível, instalar,
        // versão mais recente). A assinatura do desenvolvedor fica
        // abaixo do cartão de atualização, como último elemento.
        LinearLayout updateCard = card();
        updateCard.addView(text("Atualização", 18, FG, true));
        updateStatusView = text(updateStatusText(), 14, MUT, false);
        updateCard.addView(updateStatusView);
        updateButton = button("Buscar atualizações", true);
        updateButton.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { onUpdateButtonPressed(); } });
        updateCard.addView(updateButton);
        root.addView(updateCard);
        footer(root);
        refreshUpdateButton();
        setContentView(shell(root, "settings"));
    }

    // ---------- chat estilo WhatsApp, estados honestos do direto ----------
    static class TickView extends View {
        int state; int color;
        TickView(Context c, int state, int color) { super(c); this.state = state; this.color = color; }
        void setState(int state, int color) {
            if (this.state == state && this.color == color) return;
            this.state = state; this.color = color; invalidate();
        }
        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            paint.setColor(color); paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND); paint.setStrokeJoin(Paint.Join.ROUND);
            float w = getWidth(), h = getHeight(), u = Math.min(w, h) / 24f;
            paint.setStrokeWidth(2.2f * u);
            if (state == 0) {
                canvas.drawCircle(w / 2f, h / 2f, 8.5f * u, paint);
                canvas.drawLine(w / 2f, h / 2f, w / 2f, h / 2f - 5.5f * u, paint);
                canvas.drawLine(w / 2f, h / 2f, w / 2f + 4f * u, h / 2f + 2f * u, paint);
                return;
            }
            Path one = new Path();
            float x1 = state == 1 ? 5f : 2.5f;
            one.moveTo(x1 * u, 13.5f * u); one.lineTo((x1 + 5f) * u, 18.5f * u); one.lineTo((x1 + 13f) * u, 6f * u);
            canvas.drawPath(one, paint);
            if (state >= 2) {
                Path two = new Path();
                two.moveTo(10f * u, 13.5f * u); two.lineTo(15f * u, 18.5f * u); two.lineTo(23f * u, 6f * u);
                canvas.drawPath(two, paint);
            }
        }
    }
    static class ChatIcon extends View {
        final String kind; final int color;
        ChatIcon(Context c, String kind, int color) { super(c); this.kind = kind; this.color = color; }
        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            paint.setColor(color); paint.setStrokeCap(Paint.Cap.ROUND); paint.setStrokeJoin(Paint.Join.ROUND);
            float w = getWidth(), h = getHeight(), u = Math.min(w, h) / 24f;
            if ("send".equals(kind)) {
                paint.setStyle(Paint.Style.FILL);
                Path p = new Path();
                p.moveTo(3.5f*u, 11.2f*u); p.lineTo(20.5f*u, 3.8f*u); p.lineTo(14.6f*u, 20.4f*u);
                p.lineTo(11.2f*u, 14.4f*u); p.lineTo(6.2f*u, 17.6f*u); p.lineTo(7.2f*u, 13.2f*u); p.close();
                canvas.drawPath(p, paint);
            } else if ("back".equals(kind)) {
                paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(2.4f*u);
                Path p = new Path(); p.moveTo(15*u, 4.5f*u); p.lineTo(7.5f*u, 12*u); p.lineTo(15*u, 19.5f*u);
                canvas.drawPath(p, paint);
            } else if ("down".equals(kind)) {
                paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(2.4f*u);
                Path p = new Path(); p.moveTo(5*u, 9*u); p.lineTo(12*u, 16.5f*u); p.lineTo(19*u, 9*u);
                canvas.drawPath(p, paint);
            } else if ("close".equals(kind)) {
                paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(2.4f*u);
                canvas.drawLine(6*u, 6*u, 18*u, 18*u, paint);
                canvas.drawLine(18*u, 6*u, 6*u, 18*u, paint);
            } else if ("mic".equals(kind)) {
                paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(2.1f*u);
                RectF mic = new RectF(9*u, 3*u, 15*u, 13.5f*u);
                canvas.drawRoundRect(mic, 3*u, 3*u, paint);
                Path arc = new Path(); arc.moveTo(5.5f*u, 11*u);
                arc.cubicTo(5.5f*u, 16.5f*u, 18.5f*u, 16.5f*u, 18.5f*u, 11*u);
                canvas.drawPath(arc, paint);
                canvas.drawLine(12*u, 16.8f*u, 12*u, 20.5f*u, paint);
                canvas.drawLine(8.5f*u, 20.5f*u, 15.5f*u, 20.5f*u, paint);
            } else if ("clip".equals(kind)) {
                paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(2.1f*u);
                Path clip = new Path();
                clip.moveTo(17.5f*u, 12.5f*u); clip.lineTo(10*u, 20*u);
                clip.cubicTo(7.5f*u, 22.5f*u, 3.8f*u, 18.8f*u, 6.3f*u, 16.3f*u);
                clip.lineTo(15.8f*u, 6.8f*u);
                clip.cubicTo(17.6f*u, 5*u, 20.4f*u, 7.8f*u, 18.6f*u, 9.6f*u);
                clip.lineTo(10.6f*u, 17.6f*u);
                canvas.drawPath(clip, paint);
            } else if ("sticker".equals(kind)) {
                paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(2f*u);
                RectF box = new RectF(4*u, 4*u, 20*u, 20*u);
                canvas.drawRoundRect(box, 4*u, 4*u, paint);
                paint.setStyle(Paint.Style.FILL);
                canvas.drawCircle(9*u, 10*u, 1.3f*u, paint);
                canvas.drawCircle(15*u, 10*u, 1.3f*u, paint);
                paint.setStyle(Paint.Style.STROKE);
                Path smile = new Path(); smile.moveTo(8.5f*u, 14.5f*u);
                smile.cubicTo(10.5f*u, 17*u, 13.5f*u, 17*u, 15.5f*u, 14.5f*u);
                canvas.drawPath(smile, paint);
            } else if ("play".equals(kind)) {
                paint.setStyle(Paint.Style.FILL);
                Path play = new Path(); play.moveTo(8*u, 5*u); play.lineTo(19*u, 12*u); play.lineTo(8*u, 19*u); play.close();
                canvas.drawPath(play, paint);
            } else if ("pause".equals(kind)) {
                paint.setStyle(Paint.Style.FILL);
                canvas.drawRect(7*u, 5*u, 10.2f*u, 19*u, paint);
                canvas.drawRect(13.8f*u, 5*u, 17*u, 19*u, paint);
            } else if ("trash".equals(kind)) {
                paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(2.1f*u);
                canvas.drawLine(4.5f*u, 6.5f*u, 19.5f*u, 6.5f*u, paint);
                Path bin = new Path(); bin.moveTo(6.5f*u, 6.5f*u); bin.lineTo(7.6f*u, 20*u);
                bin.lineTo(16.4f*u, 20*u); bin.lineTo(17.5f*u, 6.5f*u);
                canvas.drawPath(bin, paint);
                canvas.drawLine(9.5f*u, 6.5f*u, 9.5f*u, 4*u, paint);
                canvas.drawLine(14.5f*u, 6.5f*u, 14.5f*u, 4*u, paint);
                canvas.drawLine(9.5f*u, 4*u, 14.5f*u, 4*u, paint);
                canvas.drawLine(10.2f*u, 10*u, 10.6f*u, 16.5f*u, paint);
                canvas.drawLine(13.8f*u, 10*u, 13.4f*u, 16.5f*u, paint);
            } else if ("lock".equals(kind)) {
                paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(2.1f*u);
                RectF bodyRect = new RectF(5.5f*u, 10.5f*u, 18.5f*u, 20.5f*u);
                canvas.drawRoundRect(bodyRect, 2.5f*u, 2.5f*u, paint);
                Path shackle = new Path(); shackle.moveTo(8.5f*u, 10.5f*u);
                shackle.cubicTo(8.5f*u, 4.5f*u, 15.5f*u, 4.5f*u, 15.5f*u, 10.5f*u);
                canvas.drawPath(shackle, paint);
                paint.setStyle(Paint.Style.FILL);
                canvas.drawCircle(12*u, 15.5f*u, 1.6f*u, paint);
            } else if ("doc".equals(kind)) {
                paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(2f*u);
                Path doc = new Path(); doc.moveTo(6.5f*u, 3.5f*u); doc.lineTo(14*u, 3.5f*u);
                doc.lineTo(17.5f*u, 7*u); doc.lineTo(17.5f*u, 20.5f*u); doc.lineTo(6.5f*u, 20.5f*u); doc.close();
                canvas.drawPath(doc, paint);
                Path fold = new Path(); fold.moveTo(14*u, 3.5f*u); fold.lineTo(14*u, 7.5f*u); fold.lineTo(17.5f*u, 7.5f*u);
                canvas.drawPath(fold, paint);
                canvas.drawLine(9.2f*u, 12*u, 14.8f*u, 12*u, paint);
                canvas.drawLine(9.2f*u, 15.5f*u, 14.8f*u, 15.5f*u, paint);
            } else if ("info".equals(kind)) {
                paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(2f*u);
                canvas.drawCircle(12*u, 12*u, 8.6f*u, paint);
                paint.setStyle(Paint.Style.FILL);
                canvas.drawCircle(12*u, 8*u, 1.5f*u, paint);
                paint.setStyle(Paint.Style.STROKE);
                canvas.drawLine(12*u, 11.2f*u, 12*u, 16.5f*u, paint);
            }
        }
    }
    GradientDrawable bubbleBg(int color, boolean mine, boolean firstInGroup, int stroke) {
        GradientDrawable d = new GradientDrawable(); d.setColor(color);
        float r = dp(17), small = dp(5);
        float[] radii = mine
            ? new float[]{r, r, firstInGroup ? small : r, firstInGroup ? small : r, r, r, r, r}
            : new float[]{firstInGroup ? small : r, firstInGroup ? small : r, r, r, r, r, r, r};
        d.setCornerRadii(radii);
        if (stroke != 0) d.setStroke(dp(1), stroke);
        return d;
    }
    String statusWord(JSONObject m) {
        if (!m.optBoolean("mine") || m.optBoolean("deleted")) return "";
        String st = m.optString("status");
        return m.optLong("playedAt") > 0 ? " · ouvido"
            : "lida".equals(st) ? " · visualizado" : "entregue".equals(st) ? " · entregue"
            : "enviada".equals(st) ? " · enviada" : "enviando".equals(st) ? " · enviando " + m.optInt("progress") + "%"
            : "cancelada".equals(st) ? " · cancelada" : " · na fila";
    }
    // Atualiza hora/status/tique dos balões já na tela, sem reconstruir
    // a conversa (teclado/foco/rolagem intactos). É o caminho do ack
    // que chega com o teclado aberto.
    void updateChatMessageStatuses(String contactId) {
        if (contactId == null || !contactId.equals(openChatId) || !"chat".equals(screen)) return;
        SimpleDateFormat fmt = new SimpleDateFormat("HH:mm", Locale.getDefault());
        JSONArray ms = messages(contactId);
        for (int i = 0; i < ms.length(); i++) {
            JSONObject m = ms.optJSONObject(i);
            if (m == null || !m.optBoolean("mine")) continue;
            String mid = m.optString("id");
            TextView meta = messageMetaViews.get(mid);
            if (meta != null) meta.setText(fmt.format(new Date(m.optLong("ts"))) + statusWord(m));
            TickView tick = messageTickViews.get(mid);
            if (tick != null) {
                int state = tickState(m);
                tick.setState(state, state == 3 ? BLUE : 0xFF55555A);
                tick.setContentDescription(state == 0 ? "na fila" : state == 1 ? "enviada"
                        : state == 2 ? "entregue" : "visualizado");
                ViewGroup.LayoutParams lp = tick.getLayoutParams();
                int w = dp(state == 0 ? 15 : 20);
                if (lp != null && lp.width != w) { lp.width = w; tick.setLayoutParams(lp); }
            }
        }
        // Mesmo instante nos três lugares: balão, cabeçalho embaixo do
        // nome e prévia da lista de contatos.
        updateHomeTicks();
        updateChatHeader(contactId);
    }
    void updateHomeTicks() {
        for (Map.Entry<String, TickView> e : homeTickViews.entrySet()) {
            TickView tick = e.getValue();
            if (tick == null || !tick.isAttachedToWindow()) continue;
            JSONArray ms = messages(e.getKey());
            if (ms.length() == 0) continue;
            JSONObject last = ms.optJSONObject(ms.length() - 1);
            if (last == null || !last.optBoolean("mine") || last.optBoolean("deleted")) continue;
            int state = tickState(last);
            tick.setState(state, state == 3 ? BLUE : MUT);
            tick.setContentDescription(state == 0 ? "na fila" : state == 1 ? "enviada"
                    : state == 2 ? "entregue" : "visualizado");
            ViewGroup.LayoutParams lp = tick.getLayoutParams();
            int w = dp(state == 0 ? 14 : 19);
            if (lp != null && lp.width != w) { lp.width = w; tick.setLayoutParams(lp); }
        }
    }
    int tickState(JSONObject m) {
        String st = m.optString("status");
        if ("lida".equals(st)) return 3;
        if ("entregue".equals(st)) return 2;
        if ("enviada".equals(st) || "enviando".equals(st)) return 1;
        return 0;
    }
    boolean sameDay(long a, long b) {
        SimpleDateFormat f = new SimpleDateFormat("yyyyMMdd", Locale.getDefault());
        return f.format(new Date(a)).equals(f.format(new Date(b)));
    }
    String dayLabel(long ts) {
        long now = System.currentTimeMillis();
        if (sameDay(ts, now)) return "Hoje";
        if (sameDay(ts, now - 86400000L)) return "Ontem";
        return new SimpleDateFormat("dd 'de' MMMM 'de' yyyy", new Locale("pt", "BR")).format(new Date(ts));
    }
    String whenLabel(long ts) {
        if (ts <= 0) return "";
        SimpleDateFormat f = new SimpleDateFormat(sameDay(ts, System.currentTimeMillis()) ? "HH:mm" : "dd/MM 'às' HH:mm", Locale.getDefault());
        return f.format(new Date(ts));
    }
    // Modo de conexão (direto/relay) só aparece nos detalhes do contato,
    // nunca no cabeçalho da conversa.
    String connectionStatusText(JSONObject c) {
        if (relayRecent(c)) return "conexão pelo relay";
        if (conns.containsKey(c.optString("id"))) return "conexão direta ativa";
        long last = Math.max(c.optLong("lastDirect"), c.optLong("lastRelay"));
        if (last > 0) return "visto por último " + (sameDay(last, System.currentTimeMillis()) ? "hoje às " : "em ") + whenLabel(last);
        return relayConnectedCount() > 0 ? "relay pronto · aguardando o contato" : "sem conexão · fila local";
    }
    // Cabeçalho da conversa: digitando, online ou offline, e o status
    // da última mensagem minha (na fila/enviada/entregue/visualizado/
    // ouvido) sincronizado com o balão e a lista de contatos. Online
    // só com o KONEX aberto em primeiro plano no aparelho da pessoa
    // (mesma prova da bolinha verde); relay/direto em segundo plano
    // não contam e o modo de conexão continua só nos detalhes.
    String chatHeaderStatusText(JSONObject c) {
        Long until = typingUntil.get(c.optString("id"));
        if (until != null && until > System.currentTimeMillis()) return "digitando…";
        String base = contactAppOpen(c) ? "online" : "offline";
        JSONArray ms = messages(c.optString("id"));
        if (ms.length() > 0) {
            JSONObject last = ms.optJSONObject(ms.length() - 1);
            if (last != null && last.optBoolean("mine") && !last.optBoolean("deleted")) {
                String word = statusWord(last).replace(" · ", "").trim();
                if (!word.isEmpty() && !"cancelada".equals(word)) base += " · " + word;
            }
        }
        return base;
    }
    void updateChatHeader(final String contactId) {
        MainActivity owner = engineOwner;
        if (owner != null && owner != this) { owner.updateChatHeader(contactId); return; }
        if (!uiAlive) return;
        runOnUiThread(new Runnable() { public void run() {
            if (!contactId.equals(openChatId) || chatStatusView == null) return;
            JSONObject c = contact(contactId); if (c == null) return;
            Long until = typingUntil.get(contactId);
            boolean typing = until != null && until > System.currentTimeMillis();
            String headerStatus = chatHeaderStatusText(c);
            chatStatusView.setText(headerStatus);
            chatStatusView.setVisibility(View.VISIBLE);
            chatStatusView.setTextColor(typing || headerStatus.startsWith("online") ? GREEN : MUT);
            if (typing) new Handler(Looper.getMainLooper()).postDelayed(new Runnable() { public void run() { updateChatHeader(contactId); } }, 4700);
        }});
    }
    String previewText(JSONObject m) {
        if (m.optBoolean("deleted")) return m.optBoolean("mine") ? "Você apagou esta mensagem" : "Esta mensagem foi apagada";
        String type = m.optString("type");
        String caption = m.optString("text").replace('\n', ' ').trim();
        if ("voice".equals(type)) return "Mensagem de voz · " + formatDur(m.optLong("dur"));
        if ("sticker".equals(type)) return "Figurinha";
        if ("photo".equals(type)) return caption.isEmpty() ? "Foto" : "Foto · " + caption;
        if ("video".equals(type)) return caption.isEmpty() ? "Vídeo · " + formatDur(m.optLong("dur")) : "Vídeo · " + caption;
        if ("document".equals(type)) return caption.isEmpty() ? m.optString("fileName") : m.optString("fileName") + " · " + caption;
        return caption;
    }
    String formatDur(long ms) {
        long sec = Math.max(0, Math.round(ms / 1000.0));
        return (sec / 60) + ":" + String.format(Locale.getDefault(), "%02d", sec % 60);
    }
    String formatSize(long bytes) {
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024 * 1024) return String.format(Locale.getDefault(), "%.0f KB", bytes / 1024.0);
        return String.format(Locale.getDefault(), "%.1f MB", bytes / 1048576.0);
    }

    // ---------- personalização da conversa (global e por chat) ----------
    String pendingThemeContact;
    int themeColor(JSONObject c, String contactField, String prefKey, int fallback) {
        if (c != null && c.optInt(contactField, 0) != 0) return c.optInt(contactField);
        int global = prefs.getInt(prefKey, 0);
        return global != 0 ? global : fallback;
    }
    int chatMineColor(JSONObject c) { return themeColor(c, "themeMine", "chatMineColor", FG); }
    int chatTheirsColor(JSONObject c) { return themeColor(c, "themeTheirs", "chatTheirsColor", CARD2); }
    int chatBgColor(JSONObject c) { return themeColor(c, "themeBg", "chatBgColor", BG); }
    File chatBgDir() { File d = new File(getFilesDir(), "chatbg"); if (!d.exists()) d.mkdirs(); return d; }
    File chatBgImageFile(JSONObject c) {
        if (c != null && !c.optString("themeBgImage").isEmpty()) {
            File f = new File(chatBgDir(), c.optString("themeBgImage"));
            if (f.exists()) return f;
        }
        String global = prefs.getString("chatBgImage", "");
        if (!global.isEmpty()) { File f = new File(chatBgDir(), global); if (f.exists()) return f; }
        return null;
    }
    int chatDim(JSONObject c) {
        if (c != null && c.optInt("themeDim", -1) >= 0) return c.optInt("themeDim");
        return prefs.getInt("chatDim", 45);
    }
    int contrastText(int bg) {
        double r = Color.red(bg) / 255.0, g = Color.green(bg) / 255.0, b = Color.blue(bg) / 255.0;
        double lum = 0.2126 * r + 0.7152 * g + 0.0722 * b;
        return lum > 0.55 ? 0xFF101012 : FG;
    }
    int blendColor(int a, int b, float t) {
        return Color.rgb(
            Math.round(Color.red(a) + (Color.red(b) - Color.red(a)) * t),
            Math.round(Color.green(a) + (Color.green(b) - Color.green(a)) * t),
            Math.round(Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t));
    }
    void setThemeColor(String contactId, String field, int color) {
        if (contactId == null) {
            String prefKey = "themeMine".equals(field) ? "chatMineColor"
                : "themeTheirs".equals(field) ? "chatTheirsColor" : "chatBgColor";
            prefs.edit().putInt(prefKey, color).apply();
        } else setContactField(contactId, field, color);
        if (openChatId != null) { JSONObject cc = contact(openChatId); if (cc != null) showChat(cc, false); }
    }
    void themeDialog(final String contactId) {
        final JSONObject c = contactId == null ? null : contact(contactId);
        LinearLayout inner = new LinearLayout(this); inner.setOrientation(LinearLayout.VERTICAL);
        inner.addView(text(contactId == null
            ? "Aplica-se a todas as conversas. Conversas personalizadas mantêm suas cores."
            : "Aplica-se somente à conversa com " + (c == null ? "este contato" : contactName(c)) + ". Sem personalização, a conversa segue o padrão global.",
            14, MUT, false));
        // prévia
        final LinearLayout preview = new LinearLayout(this); preview.setOrientation(LinearLayout.VERTICAL);
        preview.setPadding(dp(12), dp(10), dp(12), dp(10));
        LinearLayout.LayoutParams previewLp = new LinearLayout.LayoutParams(-1, -2);
        previewLp.setMargins(0, dp(12), 0, dp(4)); preview.setLayoutParams(previewLp);
        final TextView previewTheirs = text("Mensagem do contato", 14, FG, false);
        previewTheirs.setPadding(dp(11), dp(8), dp(11), dp(8));
        LinearLayout.LayoutParams ptLp = new LinearLayout.LayoutParams(-2, -2);
        ptLp.gravity = Gravity.LEFT; ptLp.setMargins(0, 0, 0, dp(6));
        preview.addView(previewTheirs, ptLp);
        final TextView previewMine = text("Sua mensagem", 14, 0xFF101012, false);
        previewMine.setPadding(dp(11), dp(8), dp(11), dp(8));
        LinearLayout.LayoutParams pmLp = new LinearLayout.LayoutParams(-2, -2);
        pmLp.gravity = Gravity.RIGHT;
        preview.addView(previewMine, pmLp);
        inner.addView(preview);
        final Runnable refreshPreview = new Runnable() { public void run() {
            JSONObject cc = contactId == null ? null : contact(contactId);
            preview.setBackground(round(chatBgColor(cc), 16, LINE));
            previewMine.setBackground(bubbleBg(chatMineColor(cc), true, true, LINE));
            previewMine.setTextColor(contrastText(chatMineColor(cc)));
            previewTheirs.setBackground(bubbleBg(chatTheirsColor(cc), false, true, LINE));
            previewTheirs.setTextColor(contrastText(chatTheirsColor(cc)));
        }};
        refreshPreview.run();
        final int[] palette = {0xFFF5F5F5, 0xFF101012, 0xFF26262A, 0xFF1F7A4D, 0xFF128C7E,
            0xFF1D6FB8, 0xFF6C4AB0, 0xFFC2437E, 0xFFB03A2E, 0xFFC96A1B, 0xFFD9A821, 0xFF7A5230};
        String[][] sections = {{"themeMine", "Cor das suas mensagens"},
            {"themeTheirs", "Cor das mensagens do contato"}, {"themeBg", "Cor de fundo"}};
        for (final String[] section : sections) {
            TextView label = text(section[1], 15, FG, true);
            label.setPadding(0, dp(14), 0, dp(6)); inner.addView(label);
            HorizontalScrollView scroll = new HorizontalScrollView(this);
            scroll.setHorizontalScrollBarEnabled(false);
            LinearLayout row = new LinearLayout(this); row.setOrientation(LinearLayout.HORIZONTAL);
            for (final int color : palette) {
                final View swatch = new View(this);
                swatch.setBackground(round(color, 999, LINE));
                swatch.setContentDescription("Cor " + Integer.toHexString(color));
                LinearLayout.LayoutParams swLp = new LinearLayout.LayoutParams(dp(42), dp(42));
                swLp.setMargins(0, 0, dp(8), 0); swatch.setLayoutParams(swLp);
                swatch.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
                    setThemeColor(contactId, section[0], color);
                    refreshPreview.run();
                }});
                row.addView(swatch);
            }
            scroll.addView(row); inner.addView(scroll);
        }
        TextView bgLabel = text("Imagem de fundo", 15, FG, true);
        bgLabel.setPadding(0, dp(16), 0, dp(2)); inner.addView(bgLabel);
        inner.addView(text(chatBgImageFile(c) != null ? "Há uma imagem de fundo ativa." : "Sem imagem: será usada a cor de fundo.", 13, MUT, false));
        final AlertDialog[] holder = new AlertDialog[1];
        Button pick = button("Escolher imagem de fundo", false);
        pick.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
            pendingThemeContact = contactId;
            if (holder[0] != null) holder[0].dismiss();
            Intent i = new Intent(Intent.ACTION_GET_CONTENT); i.setType("image/*");
            startActivityForResult(i, 55);
        }});
        inner.addView(pick);
        Button removeImage = button("Remover imagem de fundo", false);
        removeImage.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
            if (contactId == null) {
                String global = prefs.getString("chatBgImage", "");
                if (!global.isEmpty()) new File(chatBgDir(), global).delete();
                prefs.edit().putString("chatBgImage", "").apply();
            } else {
                JSONObject cc = contact(contactId);
                if (cc != null && !cc.optString("themeBgImage").isEmpty())
                    new File(chatBgDir(), cc.optString("themeBgImage")).delete();
                setContactField(contactId, "themeBgImage", "");
            }
            if (openChatId != null) { JSONObject cc = contact(openChatId); if (cc != null) showChat(cc, false); }
            refreshPreview.run(); toast("Imagem de fundo removida");
        }});
        inner.addView(removeImage);
        TextView dimLabel = text("Escurecer a imagem: " + chatDim(c) + "%", 15, FG, true);
        dimLabel.setPadding(0, dp(12), 0, 0); inner.addView(dimLabel);
        final TextView dimText = dimLabel;
        SeekBar dim = new SeekBar(this); dim.setMax(80); dim.setProgress(chatDim(c));
        dim.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar bar, int value, boolean fromUser) {
                dimText.setText("Escurecer a imagem: " + value + "%");
                if (!fromUser) return;
                if (contactId == null) prefs.edit().putInt("chatDim", value).apply();
                else setContactField(contactId, "themeDim", value);
            }
            public void onStartTrackingTouch(SeekBar bar) {}
            public void onStopTrackingTouch(SeekBar bar) {
                if (openChatId != null) { JSONObject cc = contact(openChatId); if (cc != null) showChat(cc, false); }
            }
        });
        inner.addView(dim);
        Button restore = button(contactId == null ? "Restaurar padrão do KONEX" : "Voltar ao padrão global", false);
        restore.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
            if (contactId == null) {
                String global = prefs.getString("chatBgImage", "");
                if (!global.isEmpty()) new File(chatBgDir(), global).delete();
                prefs.edit().remove("chatMineColor").remove("chatTheirsColor")
                    .remove("chatBgColor").remove("chatBgImage").remove("chatDim").apply();
            } else {
                JSONObject cc = contact(contactId);
                if (cc != null && !cc.optString("themeBgImage").isEmpty())
                    new File(chatBgDir(), cc.optString("themeBgImage")).delete();
                setContactField(contactId, "themeMine", 0);
                setContactField(contactId, "themeTheirs", 0);
                setContactField(contactId, "themeBg", 0);
                setContactField(contactId, "themeBgImage", "");
                setContactField(contactId, "themeDim", -1);
            }
            if (openChatId != null) { JSONObject cc = contact(openChatId); if (cc != null) showChat(cc, false); }
            refreshPreview.run(); toast("Padrão restaurado");
        }});
        inner.addView(restore);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(inner);
        scroll.setLayoutParams(new LinearLayout.LayoutParams(-1, dp(540)));
        LinearLayout body = new LinearLayout(this); body.setOrientation(LinearLayout.VERTICAL);
        body.addView(scroll);
        final AlertDialog d = houseDialog(contactId == null ? "Aparência das conversas" : "Personalizar conversa", body);
        holder[0] = d;
        Button close = button("Fechar", true);
        close.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { d.dismiss(); } });
        body.addView(close);
        d.show();
    }
    void saveChatBgImage(Uri uri) {
        final String contactId = pendingThemeContact;
        pool.execute(new Runnable() { public void run() {
            try {
                Bitmap bitmap = loadBitmapForCrop(uri);
                int max = Math.max(bitmap.getWidth(), bitmap.getHeight());
                if (max > 1440) {
                    float scale = 1440f / max;
                    bitmap = Bitmap.createScaledBitmap(bitmap,
                        Math.round(bitmap.getWidth() * scale), Math.round(bitmap.getHeight() * scale), true);
                }
                String name = (contactId == null ? "global" : contactId.replaceAll("[^A-Za-z0-9._-]", "_")) + ".jpg";
                File dest = new File(chatBgDir(), name);
                OutputStream out = new BufferedOutputStream(new FileOutputStream(dest));
                bitmap.compress(Bitmap.CompressFormat.JPEG, 85, out);
                out.close();
                if (contactId == null) prefs.edit().putString("chatBgImage", name).apply();
                else setContactField(contactId, "themeBgImage", name);
                runOnUiThread(new Runnable() { public void run() {
                    toast("Imagem de fundo aplicada");
                    if (openChatId != null) { JSONObject cc = contact(openChatId); if (cc != null) showChat(cc, false); }
                    themeDialog(contactId);
                }});
            } catch (Exception e) { toast("Não foi possível usar esta imagem"); }
        }});
    }

    void showChat(final JSONObject c, boolean scrollEnd) {
        final String cid = c.optString("id");
        boolean freshOpen = !cid.equals(openChatId) || !"chat".equals(screen);
        // Reconstruir a MESMA conversa (mensagem nova chegando, tique,
        // rotação) troca o campo de mensagem: sem guardar foco/teclado/
        // cursor aqui, o setContentView derrubava o IME no tablet e a
        // pessoa tinha que tocar no campo de novo a cada recarregamento.
        final boolean composerWasFocused = !freshOpen && !stickerPanelOpen && !recording
            && (chatComposerFocused
                || (composerFieldRef != null && composerFieldRef.hasFocus()));
        // Só restaura o IME se ele estava visível (ou a reconstrução
        // anterior ainda está restaurando): foco sozinho não reabre.
        final boolean imeWasWanted = !freshOpen && !stickerPanelOpen && !recording
            && (composerImeWanted || chatKeyboardOpen);
        if (freshOpen) composerImeWanted = false;
        final int composerSelStart = composerFieldRef == null ? -1 : composerFieldRef.getSelectionStart();
        final int composerSelEnd = composerFieldRef == null ? -1 : composerFieldRef.getSelectionEnd();
        screen = "chat"; openChatId = cid; statusView = null;
        if (freshOpen) warmStickerPanel();
        if (replyTarget != null && !cid.equals(replyContactId)) { replyTarget = null; replyContactId = null; }
        JSONArray ms = messages(cid);
        if (freshOpen) {
            chatDividerMsgId = null; chatDividerCount = 0; chatNearBottom = true; chatScrollY = 0; chatRenderLimit = 120;
            for (int i = 0; i < ms.length(); i++) { JSONObject m = ms.optJSONObject(i);
                if (m != null && !m.optBoolean("mine") && !m.optBoolean("read")) {
                    if (chatDividerMsgId == null) chatDividerMsgId = m.optString("id");
                    chatDividerCount++;
                } }
            markIncomingRead(cid);
            ms = messages(cid);
        }
        // Abrir a conversa apaga a notificação dela sempre, inclusive
        // quando a conversa já estava aberta atrás da tela inicial.
        cancelNotification(cid);
        boolean grew = ms.length() > chatLastMsgCount;
        boolean lastMine = ms.length() > 0 && ms.optJSONObject(ms.length() - 1).optBoolean("mine");
        final boolean goEnd = scrollEnd || freshOpen || (grew && (chatNearBottom || lastMine));
        chatLastMsgCount = ms.length();
        messageViews.clear(); messageMetaViews.clear(); messageTickViews.clear();
        progressViews.clear(); progressLabels.clear(); progressWraps.clear();
        progressCancelViews.clear(); mediaImageViews.clear();

        final int mineColor = chatMineColor(c), theirsColor = chatTheirsColor(c);
        final int mineText = contrastText(mineColor), theirsText = contrastText(theirsColor);
        final int mineMuted = blendColor(mineText, mineColor, 0.45f);
        final int theirsMuted = blendColor(theirsText, theirsColor, 0.45f);
        final int mineInner = blendColor(mineColor, mineText, 0.13f);
        final int theirsInner = blendColor(theirsColor, theirsText, 0.13f);
        final int themeBg = chatBgColor(c);
        final File themeBgImage = chatBgImageFile(c);
        startPresenceUiTick();
        FrameLayout outer = new FrameLayout(this); outer.setBackgroundColor(themeBg); chatOuterView = outer;
        outer.setClipChildren(true); outer.setClipToPadding(true);
        LinearLayout root = new LinearLayout(this); root.setOrientation(LinearLayout.VERTICAL);
        int colWidth = chatColWidthPx();
        if (wideLandscape()) {
            presenceDots.clear();
            LinearLayout panes = new LinearLayout(this); panes.setOrientation(LinearLayout.HORIZONTAL);
            panes.setBackgroundColor(BG);
            panes.setClipChildren(true); panes.setClipToPadding(true);
            panes.addView(contactsPane(cid), new LinearLayout.LayoutParams(dp(380), -1));
            View divider = new View(this); divider.setBackgroundColor(LINE);
            panes.addView(divider, new LinearLayout.LayoutParams(dp(1), -1));
            FrameLayout chatFrame = new FrameLayout(this); chatFrame.setBackgroundColor(themeBg);
            chatFrame.setClipChildren(true); chatFrame.setClipToPadding(true);
            chatFrame.addView(root, new FrameLayout.LayoutParams(-1, -1));
            panes.addView(chatFrame, new LinearLayout.LayoutParams(0, -1, 1));
            outer.addView(panes, new FrameLayout.LayoutParams(-1, -1));
        } else {
            FrameLayout.LayoutParams rootLp = new FrameLayout.LayoutParams(colWidth, -1);
            rootLp.gravity = Gravity.CENTER_HORIZONTAL; outer.addView(root, rootLp);
        }

        // topo: voltar, foto, nome e estado (tocar abre dados do contato)
        LinearLayout top = new LinearLayout(this); top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL); top.setBackgroundColor(CARD);
        top.setPadding(dp(6), dp(8), dp(10), dp(8));
        FrameLayout backBtn = new FrameLayout(this); backBtn.setContentDescription("Voltar");
        backBtn.setBackground(round(CARD2, 999, LINE));
        ChatIcon backIcon = new ChatIcon(this, "back", FG);
        FrameLayout.LayoutParams biLp = new FrameLayout.LayoutParams(dp(24), dp(24)); biLp.gravity = Gravity.CENTER;
        backBtn.addView(backIcon, biLp);
        backBtn.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { showHome(); } });
        top.addView(backBtn, new LinearLayout.LayoutParams(dp(44), dp(44)));
        LinearLayout who = new LinearLayout(this); who.setOrientation(LinearLayout.HORIZONTAL);
        who.setGravity(Gravity.CENTER_VERTICAL); who.setPadding(dp(8), 0, 0, 0);
        who.addView(avatar(contactName(c), c.optString("photo"), 46));
        LinearLayout col = new LinearLayout(this); col.setOrientation(LinearLayout.VERTICAL); col.setPadding(dp(10), 0, 0, 0);
        TextView nameView = text(contactName(c), 18, FG, true);
        nameView.setSingleLine(true); nameView.setEllipsize(TextUtils.TruncateAt.END);
        col.addView(nameView);
        String headerStatus = chatHeaderStatusText(c);
        chatStatusView = text(headerStatus, 13,
            headerStatus.startsWith("digitando") || headerStatus.startsWith("online") ? GREEN : MUT, false);
        chatStatusView.setSingleLine(true); chatStatusView.setEllipsize(TextUtils.TruncateAt.END);
        col.addView(chatStatusView);
        who.addView(col, new LinearLayout.LayoutParams(0, -2, 1));
        who.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { contactInfoDialog(contact(cid)); } });
        top.addView(who, new LinearLayout.LayoutParams(0, -2, 1));
        FrameLayout infoBtn = new FrameLayout(this); infoBtn.setContentDescription("Opções da conversa");
        infoBtn.setBackground(round(CARD2, 999, LINE));
        TextView dots = text("⋮", 24, FG, true); dots.setGravity(Gravity.CENTER);
        FrameLayout.LayoutParams dotsLp = new FrameLayout.LayoutParams(-1, -1); dotsLp.gravity = Gravity.CENTER;
        infoBtn.addView(dots, dotsLp);
        ChatIcon infoIcon = new ChatIcon(this, "info", MUT); infoIcon.setVisibility(View.GONE);
        FrameLayout.LayoutParams iiLp = new FrameLayout.LayoutParams(dp(26), dp(26)); iiLp.gravity = Gravity.CENTER;
        infoBtn.addView(infoIcon, iiLp);
        infoBtn.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { chatOptionsDialog(contact(cid), v); } });
        top.addView(infoBtn, new LinearLayout.LayoutParams(dp(44), dp(44)));
        root.addView(top);
        if (selectingMessages && cid.equals(selectingContactId)) {
            LinearLayout selBar = new LinearLayout(this); selBar.setOrientation(LinearLayout.HORIZONTAL);
            selBar.setGravity(Gravity.CENTER_VERTICAL); selBar.setBackgroundColor(CARD);
            selBar.setPadding(dp(14), dp(8), dp(10), dp(8));
            TextView selCount = text(selectedMsgIds.size() + (selectedMsgIds.size() == 1 ? " selecionada" : " selecionadas"), 15, FG, true);
            selBar.addView(selCount, new LinearLayout.LayoutParams(0, -2, 1));
            Button selDelete = button("Apagar", true);
            selDelete.setLayoutParams(new LinearLayout.LayoutParams(dp(110), dp(46)));
            selDelete.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
                JSONObject cc = contact(cid); if (cc != null) deleteSelectedDialog(cc);
            }});
            selBar.addView(selDelete);
            Button selCancel = button("Cancelar", false);
            selCancel.setLayoutParams(new LinearLayout.LayoutParams(dp(120), dp(46)));
            selCancel.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
                stopSelecting(); JSONObject cc = contact(cid); if (cc != null) showChat(cc, false);
            }});
            selBar.addView(selCancel);
            root.addView(selBar);
        }

        // mensagens
        FrameLayout msgArea = new FrameLayout(this);
        msgArea.setBackgroundColor(themeBg);
        if (themeBgImage != null) {
            ImageView bgImage = new ImageView(this);
            bgImage.setScaleType(ImageView.ScaleType.CENTER_CROP);
            Bitmap bgBitmap = stickerBitmap(themeBgImage, 1440);
            if (bgBitmap != null) bgImage.setImageBitmap(bgBitmap);
            msgArea.addView(bgImage, new FrameLayout.LayoutParams(-1, -1));
            View dimView = new View(this);
            dimView.setBackgroundColor(Color.argb(Math.round(chatDim(c) * 255 / 100f), 0, 0, 0));
            msgArea.addView(dimView, new FrameLayout.LayoutParams(-1, -1));
        }
        final ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(themeBgImage != null ? Color.TRANSPARENT : themeBg);
        sv.setFillViewport(true);
        chatScroll = sv;
        LinearLayout list = new LinearLayout(this); list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(dp(12), dp(10), dp(12), dp(14));
        sv.addView(list);
        msgArea.addView(sv, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout noticeWrap = new LinearLayout(this); noticeWrap.setGravity(Gravity.CENTER);
        TextView notice = text("Mensagens criptografadas de ponta a ponta. Se o contato estiver inacessível, elas permanecem na fila neste aparelho.", 12, MUT, false);
        notice.setGravity(Gravity.CENTER); notice.setBackground(round(CARD, 14, LINE));
        notice.setPadding(dp(12), dp(8), dp(12), dp(8));
        LinearLayout.LayoutParams noticeLp = new LinearLayout.LayoutParams(-2, -2);
        noticeLp.setMargins(dp(24), dp(2), dp(24), dp(10));
        noticeWrap.addView(notice, noticeLp); list.addView(noticeWrap);

        SimpleDateFormat fmt = new SimpleDateFormat("HH:mm", Locale.getDefault());
        int maxBubble = Math.min(dp(560), Math.round(colWidth * 0.80f));
        long prevTs = 0; boolean prevMine = false; boolean hasPrev = false;
        // Abrir conversa longa desenhava todos os balões de uma vez e
        // travava o carregamento, principalmente no tablet. Começa nas
        // recentes; o histórico continua acessível pelo botão.
        final int renderStart = Math.max(0, ms.length() - Math.max(120, chatRenderLimit));
        if (renderStart > 0) {
            final String anchorId = ms.optJSONObject(renderStart) == null ? ""
                    : ms.optJSONObject(renderStart).optString("id");
            Button earlier = button("Mostrar mensagens anteriores (" + renderStart + ")", false);
            earlier.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
                chatRenderLimit += 200;
                JSONObject cc = contact(cid);
                if (cc != null) {
                    showChat(cc, false);
                    if (chatScroll != null) chatScroll.postDelayed(new Runnable() { public void run() {
                        View anchor = messageViews.get(anchorId);
                        if (anchor != null && chatScroll != null)
                            chatScroll.scrollTo(0, Math.max(0, anchor.getTop() - dp(70)));
                    }}, 140);
                }
            }});
            LinearLayout earlierWrap = new LinearLayout(this); earlierWrap.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams earlierLp = new LinearLayout.LayoutParams(-2, -2);
            earlierLp.setMargins(dp(24), dp(2), dp(24), dp(10));
            earlierWrap.addView(earlier, earlierLp); list.addView(earlierWrap);
        }
        for (int i = renderStart; i < ms.length(); i++) {
            final JSONObject m = ms.optJSONObject(i); if (m == null) continue;
            final boolean mine = m.optBoolean("mine");
            final JSONObject msgRefEarly = m;
            long ts = m.optLong("ts");
            if (!hasPrev || !sameDay(ts, prevTs)) {
                LinearLayout dayWrap = new LinearLayout(this); dayWrap.setGravity(Gravity.CENTER);
                TextView day = text(dayLabel(ts), 12, MUT, true);
                day.setBackground(round(CARD2, 12, LINE)); day.setPadding(dp(12), dp(5), dp(12), dp(5));
                LinearLayout.LayoutParams dayLp = new LinearLayout.LayoutParams(-2, -2);
                dayLp.setMargins(0, dp(10), 0, dp(8));
                dayWrap.addView(day, dayLp); list.addView(dayWrap);
                hasPrev = false;
            }
            if (chatDividerMsgId != null && chatDividerMsgId.equals(m.optString("id"))) {
                LinearLayout divWrap = new LinearLayout(this); divWrap.setGravity(Gravity.CENTER);
                TextView div = text(chatDividerCount == 1 ? "1 mensagem não lida" : chatDividerCount + " mensagens não lidas", 12, FG, true);
                div.setBackground(round(0xFF2E4A38, 12, 0)); div.setPadding(dp(12), dp(5), dp(12), dp(5));
                LinearLayout.LayoutParams divLp = new LinearLayout.LayoutParams(-2, -2);
                divLp.setMargins(0, dp(8), 0, dp(8));
                divWrap.addView(div, divLp); list.addView(divWrap);
            }
            boolean firstInGroup = !hasPrev || prevMine != mine || ts - prevTs > 5 * 60000L;
            LinearLayout wrap = new LinearLayout(this); wrap.setOrientation(LinearLayout.VERTICAL);
            wrap.setGravity(mine ? Gravity.RIGHT : Gravity.LEFT);
            // Linha inteira da mensagem recebe o gesto, igual ao WhatsApp:
            // não precisa pressionar exatamente em cima do balão. O espaço
            // vazio ao lado dele também desliza (responder/encaminhar) e
            // aceita toque longo. Clicável só pra linha virar alvo do toque;
            // o arrasto vertical continua rolando a conversa.
            wrap.setClickable(true); wrap.setLongClickable(true);
            LinearLayout bubble = new LinearLayout(this); bubble.setOrientation(LinearLayout.VERTICAL);
            boolean isSelected = selectingMessages && cid.equals(selectingContactId)
                && selectedMsgIds.contains(m.optString("id"));
            bubble.setBackground(bubbleBg(mine ? mineColor : theirsColor, mine, firstInGroup, isSelected ? GREEN : LINE));
            if (isSelected) wrap.setBackground(round(0x332E7D4F, 14, 0));
            bubble.setPadding(dp(11), dp(8), dp(11), dp(6));
            bubble.setMinimumWidth(dp(86));
            if (m.optBoolean("forwarded") && !m.optBoolean("deleted")
                    && !"sticker".equals(m.optString("type"))) {
                TextView fwd = text("Encaminhada", 11, mine ? mineMuted : theirsMuted, false);
                fwd.setTypeface(Typeface.DEFAULT, Typeface.ITALIC);
                bubble.addView(fwd);
            }
            if (!m.optString("replyId").isEmpty()) {
                LinearLayout quote = new LinearLayout(this); quote.setOrientation(LinearLayout.HORIZONTAL);
                quote.setBackground(round(mine ? mineInner : theirsInner, 10, 0));
                View bar = new View(this); bar.setBackgroundColor(mine ? mineText : GREEN);
                quote.addView(bar, new LinearLayout.LayoutParams(dp(4), -1));
                LinearLayout qcol = new LinearLayout(this); qcol.setOrientation(LinearLayout.VERTICAL);
                qcol.setPadding(dp(8), dp(6), dp(8), dp(6));
                qcol.addView(text(m.optBoolean("replyMine") ? "Você" : contactName(c), 12, mine ? mineText : GREEN, true));
                TextView qtext = text(m.optString("replyText"), 13, mine ? mineMuted : theirsMuted, false);
                qtext.setMaxLines(2); qtext.setEllipsize(TextUtils.TruncateAt.END);
                qcol.addView(qtext);
                quote.addView(qcol, new LinearLayout.LayoutParams(0, -2, 1));
                final String targetId = m.optString("replyId");
                quote.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
                    if (selectingMessages && cid.equals(selectingContactId)) {
                        toggleSelected(contact(cid), msgRefEarly); return; }
                    jumpToMessage(targetId); } });
                LinearLayout.LayoutParams quoteLp = new LinearLayout.LayoutParams(-1, -2);
                quoteLp.setMargins(0, 0, 0, dp(6));
                bubble.addView(quote, quoteLp);
            }
            String msgType = m.optString("type");
            boolean isMedia = !msgType.isEmpty() && !"text".equals(msgType) && !m.optBoolean("deleted");
            if (isMedia && "sticker".equals(msgType)) {
                bubble.setBackgroundColor(Color.TRANSPARENT);
                bubble.setPadding(0, dp(2), 0, 0);
            }
            if (m.optBoolean("deleted")) {
                TextView body = text(mine ? "Você apagou esta mensagem" : "Esta mensagem foi apagada", 15, mine ? mineMuted : theirsMuted, false);
                body.setTypeface(Typeface.DEFAULT, Typeface.ITALIC);
                body.setOnLongClickListener(new View.OnLongClickListener() { public boolean onLongClick(View v) {
                    if (selectingMessages && cid.equals(selectingContactId)) { toggleSelected(contact(cid), msgRefEarly); return true; }
                    messageMenu(contact(cid), msgRefEarly, bubble); return true; } });
                bubble.addView(body);
            } else if (isMedia) {
                File mediaFile = messageFile(m);
                // Arquivo completo no aparelho é a verdade: se ele já
                // está inteiro aqui, a mídia está baixada, mesmo que um
                // status velho ainda diga "recebendo". O loading não
                // pode mentir mostrando download de arquivo pronto.
                boolean fileComplete = mediaFile.exists()
                    && (m.optLong("size") <= 0 || mediaFile.length() >= m.optLong("size"));
                // O arquivo final só existe depois do fim da transferência
                // (durante o recebimento ele é ".part"): se ele está no
                // aparelho, a figurinha/mídia deve ser mostrada mesmo que
                // o tamanho registrado divirja, senão fica um quadrado
                // preto sem progresso e sem imagem.
                boolean ready = mediaFile.exists() && mediaFile.length() > 0
                    && !"cancelada".equals(m.optString("status"));
                FrameLayout mediaFrame = new FrameLayout(this);
                if ("voice".equals(msgType)) {
                    LinearLayout voiceRow = new LinearLayout(this); voiceRow.setOrientation(LinearLayout.HORIZONTAL);
                    voiceRow.setGravity(Gravity.CENTER_VERTICAL);
                    FrameLayout playBtn = new FrameLayout(this);
                    playBtn.setContentDescription("Reproduzir áudio");
                    playBtn.setBackground(round(mine ? mineText : theirsText, 999, 0));
                    boolean isPlaying = m.optString("id").equals(playingId) && player != null && player.isPlaying();
                    ChatIcon playIcon = new ChatIcon(this, isPlaying ? "pause" : "play", mine ? mineColor : theirsColor);
                    FrameLayout.LayoutParams playIconLp = new FrameLayout.LayoutParams(dp(22), dp(22));
                    playIconLp.gravity = Gravity.CENTER;
                    playBtn.addView(playIcon, playIconLp);
                    playBtn.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
                        if (selectingMessages && cid.equals(selectingContactId)) {
                            toggleSelected(contact(cid), msgRefEarly); return; }
                        JSONObject cc = contact(cid); if (cc != null) togglePlay(cc, msgRefEarly); } });
                    playBtn.setOnLongClickListener(new View.OnLongClickListener() { public boolean onLongClick(View v) {
                        if (selectingMessages && cid.equals(selectingContactId)) {
                            toggleSelected(contact(cid), msgRefEarly); return true; }
                        messageMenu(contact(cid), msgRefEarly, bubble); return true; } });
                    voiceRow.addView(playBtn, new LinearLayout.LayoutParams(dp(46), dp(46)));
                    LinearLayout voiceCol = new LinearLayout(this); voiceCol.setOrientation(LinearLayout.VERTICAL);
                    voiceCol.setPadding(dp(10), 0, 0, 0);
                    final WaveView wave = new WaveView(this, mine ? mineText : theirsText, mine ? mineMuted : theirsMuted);
                    wave.setPeaks(parsePeaks(m));
                    if (m.optString("id").equals(playingId) && player != null) {
                        try { wave.setProgress((float) player.getCurrentPosition() / Math.max(1, player.getDuration())); }
                        catch (Exception ignored) {}
                        playWaveView = wave;
                    }
                    wave.setOnTouchListener(new View.OnTouchListener() {
                        long downAt;
                        public boolean onTouch(View v, MotionEvent e) {
                            if (e.getActionMasked() == MotionEvent.ACTION_DOWN) downAt = e.getEventTime();
                            if (e.getActionMasked() == MotionEvent.ACTION_UP) {
                                if (selectingMessages && cid.equals(selectingContactId)) {
                                    toggleSelected(contact(cid), msgRefEarly); return true; }
                                if (e.getEventTime() - downAt > 450) {
                                    messageMenu(contact(cid), msgRefEarly, bubble); return true; }
                                float fraction = Math.max(0f, Math.min(1f, e.getX() / Math.max(1, v.getWidth())));
                                if (msgRefEarly.optString("id").equals(playingId) && player != null) {
                                    try { player.seekTo(Math.round(fraction * player.getDuration())); } catch (Exception ignored) {}
                                } else {
                                    JSONObject cc = contact(cid);
                                    if (cc != null) { togglePlay(cc, msgRefEarly);
                                        if (player != null) try { player.seekTo(Math.round(fraction * player.getDuration())); } catch (Exception ignored) {} }
                                }
                                return true;
                            }
                            return true;
                        }
                    });
                    voiceCol.addView(wave, new LinearLayout.LayoutParams(dp(150), dp(34)));
                    LinearLayout voiceMeta = new LinearLayout(this); voiceMeta.setOrientation(LinearLayout.HORIZONTAL);
                    voiceMeta.setGravity(Gravity.CENTER_VERTICAL);
                    TextView voiceTime = text(m.optString("id").equals(playingId) && player != null
                        ? formatDur(player.getCurrentPosition()) + " / " + formatDur(m.optLong("dur"))
                        : formatDur(m.optLong("dur")), 12, mine ? mineMuted : theirsMuted, false);
                    if (m.optString("id").equals(playingId)) playTimeView = voiceTime;
                    voiceMeta.addView(voiceTime);
                    TextView speed = text(speedLabel(), 12, mine ? mineText : theirsText, true);
                    speed.setBackground(round(mine ? mineInner : theirsInner, 999, mine ? 0 : LINE));
                    speed.setPadding(dp(8), dp(2), dp(8), dp(2));
                    LinearLayout.LayoutParams speedLp = new LinearLayout.LayoutParams(-2, -2);
                    speedLp.setMargins(dp(8), 0, 0, 0);
                    speed.setLayoutParams(speedLp);
                    speed.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
                        if (selectingMessages && cid.equals(selectingContactId)) {
                            toggleSelected(contact(cid), msgRefEarly); return; }
                        cycleSpeed(); } });
                    speed.setOnLongClickListener(new View.OnLongClickListener() { public boolean onLongClick(View v) {
                        if (selectingMessages && cid.equals(selectingContactId)) {
                            toggleSelected(contact(cid), msgRefEarly); return true; }
                        messageMenu(contact(cid), msgRefEarly, bubble); return true; } });
                    voiceMeta.addView(speed);
                    voiceCol.addView(voiceMeta);
                    voiceRow.addView(voiceCol);
                    mediaFrame.addView(voiceRow);
                } else if ("sticker".equals(msgType)) {
                    ImageView sticker = new ImageView(this);
                    sticker.setScaleType(ImageView.ScaleType.FIT_CENTER);
                    sticker.setContentDescription("Figurinha");
                    if (ready) setStickerImage(sticker, mediaFile);
                    else sticker.setBackground(round(CARD2, 18, LINE));
                    mediaImageViews.put(m.optString("id"), sticker);
                    sticker.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
                        if (selectingMessages && cid.equals(selectingContactId)) {
                            toggleSelected(contact(cid), msgRefEarly); return; }
                        JSONObject cc = contact(cid); if (cc != null) stickerTapDialog(cc, msgRefEarly, bubble); } });
                    sticker.setOnLongClickListener(new View.OnLongClickListener() { public boolean onLongClick(View v) {
                        if (selectingMessages && cid.equals(selectingContactId)) {
                            toggleSelected(contact(cid), msgRefEarly); return true; }
                        messageMenu(contact(cid), msgRefEarly, bubble); return true; } });
                    mediaFrame.addView(sticker, new FrameLayout.LayoutParams(dp(168), dp(168)));
                } else if ("photo".equals(msgType) || "video".equals(msgType)) {
                    ImageView image = new ImageView(this);
                    image.setScaleType(ImageView.ScaleType.CENTER_CROP);
                    image.setClipToOutline(true);
                    image.setOutlineProvider(new ViewOutlineProvider() {
                        public void getOutline(View v, Outline o) { o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), dp(14)); } });
                    Bitmap thumb = null;
                    if (ready) thumb = "photo".equals(msgType) ? stickerBitmap(mediaFile, 640) : videoThumb(mediaFile);
                    if (thumb != null) image.setImageBitmap(thumb);
                    else image.setBackground(round(mine ? mineInner : theirsInner, 14, LINE));
                    mediaImageViews.put(m.optString("id"), image);
                    image.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
                        if (selectingMessages && cid.equals(selectingContactId)) {
                            toggleSelected(contact(cid), msgRefEarly); return; }
                        JSONObject cc = contact(cid); if (cc != null) openMedia(cc, msgRefEarly); } });
                    image.setOnLongClickListener(new View.OnLongClickListener() { public boolean onLongClick(View v) {
                        if (selectingMessages && cid.equals(selectingContactId)) {
                            toggleSelected(contact(cid), msgRefEarly); return true; }
                        messageMenu(contact(cid), msgRefEarly, bubble); return true; } });
                    int mediaW = Math.min(dp(272), maxBubble - dp(22));
                    mediaFrame.addView(image, new FrameLayout.LayoutParams(mediaW, dp(210)));
                    if ("video".equals(msgType)) {
                        FrameLayout playWrap = new FrameLayout(this);
                        playWrap.setBackground(round(0xAA101012, 999, 0));
                        ChatIcon play = new ChatIcon(this, "play", FG);
                        FrameLayout.LayoutParams playLp = new FrameLayout.LayoutParams(dp(26), dp(26));
                        playLp.gravity = Gravity.CENTER;
                        playWrap.addView(play, playLp);
                        FrameLayout.LayoutParams wrapLp = new FrameLayout.LayoutParams(dp(56), dp(56));
                        wrapLp.gravity = Gravity.CENTER;
                        mediaFrame.addView(playWrap, wrapLp);
                        TextView dur = text(formatDur(m.optLong("dur")), 12, FG, true);
                        dur.setBackground(round(0xAA101012, 9, 0)); dur.setPadding(dp(7), dp(2), dp(7), dp(2));
                        FrameLayout.LayoutParams durLp = new FrameLayout.LayoutParams(-2, -2);
                        durLp.gravity = Gravity.BOTTOM | Gravity.LEFT; durLp.setMargins(dp(8), 0, 0, dp(8));
                        mediaFrame.addView(dur, durLp);
                    }
                } else {
                    LinearLayout docRow = new LinearLayout(this); docRow.setOrientation(LinearLayout.HORIZONTAL);
                    docRow.setGravity(Gravity.CENTER_VERTICAL);
                    docRow.setBackground(round(mine ? mineInner : theirsInner, 14, mine ? 0 : LINE));
                    docRow.setPadding(dp(12), dp(10), dp(12), dp(10));
                    ChatIcon docIcon = new ChatIcon(this, "doc", mine ? mineText : theirsText);
                    docRow.addView(docIcon, new LinearLayout.LayoutParams(dp(36), dp(36)));
                    LinearLayout docCol = new LinearLayout(this); docCol.setOrientation(LinearLayout.VERTICAL);
                    docCol.setPadding(dp(10), 0, 0, 0);
                    TextView docName = text(m.optString("fileName"), 15, mine ? mineText : theirsText, true);
                    docName.setMaxLines(2); docName.setEllipsize(TextUtils.TruncateAt.END);
                    docCol.addView(docName);
                    docCol.addView(text(formatSize(m.optLong("size")) +
                        (m.optString("mime").isEmpty() ? "" : " · " + m.optString("mime")), 12, mine ? mineMuted : theirsMuted, false));
                    docRow.addView(docCol, new LinearLayout.LayoutParams(dp(190), -2));
                    docRow.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
                        if (selectingMessages && cid.equals(selectingContactId)) {
                            toggleSelected(contact(cid), msgRefEarly); return; }
                        JSONObject cc = contact(cid); if (cc != null) openMedia(cc, msgRefEarly); } });
                    docRow.setOnLongClickListener(new View.OnLongClickListener() { public boolean onLongClick(View v) {
                        if (selectingMessages && cid.equals(selectingContactId)) {
                            toggleSelected(contact(cid), msgRefEarly); return true; }
                        messageMenu(contact(cid), msgRefEarly, bubble); return true; } });
                    mediaFrame.addView(docRow);
                }
                String transferStatus = m.optString("status");
                boolean downloading = "recebendo".equals(transferStatus) && !ready;
                if ("enviando".equals(transferStatus) || downloading
                        || ("na fila".equals(transferStatus) && mine)) {
                    FrameLayout progressWrap = new FrameLayout(this);
                    progressWrap.setBackground(round(0xAA101012, 999, 0));
                    ProgressRing ring = new ProgressRing(this, FG);
                    ring.setProgress(m.optInt("progress") / 100f);
                    progressViews.put(m.optString("id"), ring);
                    FrameLayout.LayoutParams ringLp = new FrameLayout.LayoutParams(dp(52), dp(52));
                    ringLp.gravity = Gravity.CENTER;
                    progressWrap.addView(ring, ringLp);
                    TextView percent = text(m.optInt("progress") + "%", 12, FG, true);
                    percent.setGravity(Gravity.CENTER);
                    progressLabels.put(m.optString("id"), percent);
                    FrameLayout.LayoutParams percentLp = new FrameLayout.LayoutParams(-2, -2);
                    percentLp.gravity = Gravity.CENTER;
                    progressWrap.addView(percent, percentLp);
                    FrameLayout.LayoutParams progressLp = new FrameLayout.LayoutParams(dp(62), dp(62));
                    progressLp.gravity = Gravity.CENTER;
                    mediaFrame.addView(progressWrap, progressLp);
                    progressWraps.put(m.optString("id"), progressWrap);
                    FrameLayout cancelBtn = new FrameLayout(this);
                    cancelBtn.setContentDescription("Cancelar transferência");
                    cancelBtn.setBackground(round(0xCC101012, 999, LINE));
                    ChatIcon close = new ChatIcon(this, "close", FG);
                    FrameLayout.LayoutParams closeLp = new FrameLayout.LayoutParams(dp(18), dp(18));
                    closeLp.gravity = Gravity.CENTER;
                    cancelBtn.addView(close, closeLp);
                    cancelBtn.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
                        if (selectingMessages && cid.equals(selectingContactId)) {
                            toggleSelected(contact(cid), msgRefEarly); return; }
                        JSONObject cc = contact(cid); if (cc != null) cancelTransfer(cc, msgRefEarly); } });
                    FrameLayout.LayoutParams cancelLp = new FrameLayout.LayoutParams(dp(36), dp(36));
                    cancelLp.gravity = Gravity.TOP | Gravity.RIGHT; cancelLp.setMargins(0, dp(6), dp(6), 0);
                    mediaFrame.addView(cancelBtn, cancelLp);
                    progressCancelViews.put(m.optString("id"), cancelBtn);
                }
                bubble.addView(mediaFrame);
                if (!m.optString("text").isEmpty() && !"voice".equals(msgType) && !"sticker".equals(msgType)) {
                    TextView caption = text(m.optString("text"), 16, mine ? mineText : theirsText, false);
                    caption.setPadding(dp(2), dp(7), dp(2), 0);
                    caption.setAutoLinkMask(Linkify.WEB_URLS);
                    caption.setLinkTextColor(mine ? 0xFF0B57A4 : 0xFF7FC4FF);
                    caption.setMovementMethod(LinkMovementMethod.getInstance());
                    caption.setOnLongClickListener(new View.OnLongClickListener() { public boolean onLongClick(View v) {
                        if (selectingMessages && cid.equals(selectingContactId)) {
                            toggleSelected(contact(cid), msgRefEarly); return true; }
                        messageMenu(contact(cid), msgRefEarly, bubble); return true; } });
                    bubble.addView(caption);
                }
            } else {
                TextView body = text(m.optString("text"), 16, mine ? mineText : theirsText, false);
                body.setAutoLinkMask(Linkify.WEB_URLS);
                body.setLinkTextColor(mine ? 0xFF0B57A4 : 0xFF7FC4FF);
                body.setMovementMethod(LinkMovementMethod.getInstance());
                body.setOnLongClickListener(new View.OnLongClickListener() { public boolean onLongClick(View v) {
                    if (selectingMessages && cid.equals(selectingContactId)) {
                        toggleSelected(contact(cid), msgRefEarly); return true; }
                    messageMenu(contact(cid), msgRefEarly, bubble); return true; } });
                bubble.addView(body);
            }
            LinearLayout meta = new LinearLayout(this); meta.setOrientation(LinearLayout.HORIZONTAL);
            meta.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
            if (m.optBoolean("edited") && !m.optBoolean("deleted")) {
                TextView edited = text("editada ", 11, mine ? mineMuted : theirsMuted, false);
                meta.addView(edited);
            }
            TextView metaText = text(fmt.format(new Date(ts)) + statusWord(m), 11, mine ? mineMuted : theirsMuted, false);
            meta.addView(metaText);
            if (mine) messageMetaViews.put(m.optString("id"), metaText);
            if (mine && !m.optBoolean("deleted") && !"cancelada".equals(m.optString("status"))) {
                int state = tickState(m);
                int tickColor = state == 3 ? BLUE : 0xFF55555A;
                TickView tick = new TickView(this, state, tickColor);
                tick.setContentDescription(state == 0 ? "na fila" : state == 1 ? "enviada" : state == 2 ? "entregue" : "visualizado");
                LinearLayout.LayoutParams tickLp = new LinearLayout.LayoutParams(dp(state == 0 ? 15 : 20), dp(15));
                tickLp.setMargins(dp(4), 0, 0, 0);
                meta.addView(tick, tickLp);
                messageTickViews.put(m.optString("id"), tick);
            }
            LinearLayout.LayoutParams metaLp = new LinearLayout.LayoutParams(-1, -2);
            metaLp.setMargins(dp(28), dp(2), 0, 0);
            bubble.addView(meta, metaLp);
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(-2, -2);
            blp.setMargins(dp(mine ? 52 : 0), dp(firstInGroup ? 8 : 2), dp(mine ? 0 : 52), 0);
            bubble.setLayoutParams(blp);
            // largura máxima do balão
            bubble.measure(View.MeasureSpec.makeMeasureSpec(maxBubble, View.MeasureSpec.AT_MOST),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
            if (bubble.getMeasuredWidth() > maxBubble) blp.width = maxBubble;
            wrap.addView(bubble);
            String rMine = m.optString("reactionMine"), rTheirs = m.optString("reactionTheirs");
            if (!rMine.isEmpty() || !rTheirs.isEmpty()) {
                String chipText = rMine.equals(rTheirs) ? rMine + " 2" : (rMine + " " + rTheirs).trim();
                TextView chip = text(chipText, 14, FG, false);
                chip.setGravity(Gravity.CENTER); chip.setMinWidth(dp(30)); chip.setMinHeight(dp(24));
                chip.setBackground(round(CARD, 999, LINE)); chip.setPadding(dp(8), dp(2), dp(8), dp(2));
                LinearLayout.LayoutParams chipLp = new LinearLayout.LayoutParams(-2, -2);
                chipLp.setMargins(dp(mine ? 0 : 10), dp(-7), dp(mine ? 10 : 0), dp(2));
                chipLp.gravity = mine ? Gravity.RIGHT : Gravity.LEFT;
                wrap.addView(chip, chipLp);
            }
            wrap.setTag(bubble);
            messageViews.put(m.optString("id"), wrap);
            final JSONObject msgRef = m;
            bubble.setOnLongClickListener(new View.OnLongClickListener() { public boolean onLongClick(View v) {
                if (selectingMessages && cid.equals(selectingContactId)) { toggleSelected(contact(cid), msgRef); return true; }
                messageMenu(contact(cid), msgRef, bubble); return true; } });
            wrap.setOnLongClickListener(new View.OnLongClickListener() { public boolean onLongClick(View v) {
                if (selectingMessages && cid.equals(selectingContactId)) { toggleSelected(contact(cid), msgRef); return true; }
                messageMenu(contact(cid), msgRef, bubble); return true; } });
            if (selectingMessages && cid.equals(selectingContactId)) {
                View.OnClickListener toggle = new View.OnClickListener() { public void onClick(View v) {
                    toggleSelected(contact(cid), msgRef); } };
                wrap.setOnClickListener(toggle);
                bubble.setOnClickListener(toggle);
            }
            attachSwipeReply(wrap, bubble, c, msgRef);
            list.addView(wrap);
            prevTs = ts; prevMine = mine; hasPrev = true;
        }
        if (ms.length() == 0) {
            TextView e = text("Nenhuma mensagem ainda. A primeira será enviada com criptografia de ponta a ponta para " + contactName(c) + ".", 14, MUT, false);
            e.setGravity(Gravity.CENTER); e.setPadding(dp(24), dp(18), dp(24), dp(18)); list.addView(e);
        }

        final FrameLayout downBtn = new FrameLayout(this);
        downBtn.setContentDescription("Ir para as mensagens recentes");
        downBtn.setBackground(round(CARD2, 999, LINE)); downBtn.setElevation(dp(6));
        ChatIcon downIcon = new ChatIcon(this, "down", FG);
        FrameLayout.LayoutParams diLp = new FrameLayout.LayoutParams(dp(24), dp(24)); diLp.gravity = Gravity.CENTER;
        downBtn.addView(downIcon, diLp);
        downBtn.setVisibility(View.GONE);
        chatDownButton = downBtn;
        FrameLayout.LayoutParams downLp = new FrameLayout.LayoutParams(dp(44), dp(44));
        downLp.gravity = Gravity.BOTTOM | Gravity.RIGHT;
        downLp.setMargins(0, 0, dp(14), dp(14));
        msgArea.addView(downBtn, downLp);
        downBtn.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
            sv.post(new Runnable() { public void run() { sv.fullScroll(View.FOCUS_DOWN); } }); } });
        sv.setOnScrollChangeListener(new View.OnScrollChangeListener() {
            public void onScrollChange(View v, int x, int y, int oldX, int oldY) {
                chatScrollY = y;
                View child = sv.getChildAt(0);
                int max = child == null ? 0 : Math.max(0, child.getHeight() - sv.getHeight());
                chatNearBottom = max - y < dp(90);
                downBtn.setVisibility(chatNearBottom ? View.GONE : View.VISIBLE);
            }
        });
        // Teclado abre/fecha e encolhe/estica a área de mensagens:
        // se estava no fim, continua no fim no mesmo quadro de layout,
        // sem esperar post atrasado e sem o botão de descer piscar
        // sobre a última mensagem.
        sv.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            public void onLayoutChange(View v, int left, int top, int right, int bottom,
                    int oldLeft, int oldTop, int oldRight, int oldBottom) {
                if (bottom - top == oldBottom - oldTop) return;
                if (!chatNearBottom) return;
                View child = sv.getChildAt(0);
                int max = child == null ? 0 : Math.max(0, child.getHeight() - sv.getHeight());
                if (sv.getScrollY() != max) sv.scrollTo(0, max);
                chatScrollY = sv.getScrollY();
                downBtn.setVisibility(View.GONE);
            }
        });
        root.addView(msgArea, new LinearLayout.LayoutParams(-1, 0, 1));

        // resposta citando + campo de mensagem
        if (replyTarget != null) {
            LinearLayout replyBar = new LinearLayout(this); replyBar.setOrientation(LinearLayout.HORIZONTAL);
            replyBar.setGravity(Gravity.CENTER_VERTICAL);
            replyBar.setBackgroundColor(CARD); replyBar.setPadding(dp(12), dp(8), dp(6), dp(8));
            View bar = new View(this); bar.setBackgroundColor(GREEN);
            replyBar.addView(bar, new LinearLayout.LayoutParams(dp(4), -1));
            LinearLayout rcol = new LinearLayout(this); rcol.setOrientation(LinearLayout.VERTICAL);
            rcol.setPadding(dp(10), 0, dp(6), 0);
            rcol.addView(text(replyTarget.optBoolean("mine") ? "Você" : contactName(c), 13, GREEN, true));
            TextView rtext = text(previewText(replyTarget), 14, MUT, false);
            rtext.setSingleLine(true); rtext.setEllipsize(TextUtils.TruncateAt.END);
            rcol.addView(rtext);
            replyBar.addView(rcol, new LinearLayout.LayoutParams(0, -2, 1));
            FrameLayout cancel = new FrameLayout(this); cancel.setContentDescription("Cancelar resposta");
            ChatIcon closeIcon = new ChatIcon(this, "close", MUT);
            FrameLayout.LayoutParams ciLp = new FrameLayout.LayoutParams(dp(20), dp(20)); ciLp.gravity = Gravity.CENTER;
            cancel.addView(closeIcon, ciLp);
            cancel.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
                replyTarget = null; replyContactId = null; JSONObject cc = contact(cid); if (cc != null) showChat(cc, false); } });
            replyBar.addView(cancel, new LinearLayout.LayoutParams(dp(40), dp(40)));
            root.addView(replyBar);
        }
        // trava da gravação (deslizar pra cima)
        final FrameLayout lockHint = new FrameLayout(this);
        lockHint.setBackground(round(CARD2, 999, LINE));
        lockHint.setElevation(dp(8));
        ChatIcon lockIcon = new ChatIcon(this, "lock", MUT);
        FrameLayout.LayoutParams lockIconLp = new FrameLayout.LayoutParams(dp(24), dp(24));
        lockIconLp.gravity = Gravity.CENTER;
        lockHint.addView(lockIcon, lockIconLp);
        lockHint.setVisibility(View.GONE);
        lockHintView = lockHint;
        FrameLayout.LayoutParams lockHintLp = new FrameLayout.LayoutParams(dp(48), dp(48));
        lockHintLp.gravity = Gravity.BOTTOM | Gravity.RIGHT;
        lockHintLp.setMargins(0, 0, dp(12), dp(16));
        msgArea.addView(lockHint, lockHintLp);

        LinearLayout sendRow = new LinearLayout(this); sendRow.setOrientation(LinearLayout.HORIZONTAL);
        sendRow.setGravity(Gravity.BOTTOM); sendRow.setClipChildren(false); sendRow.setPadding(dp(8), dp(8), dp(8), dp(10));
        sendRow.setBackgroundColor(themeBg);
        final FrameLayout stickerBtn = new FrameLayout(this);
        stickerBtn.setContentDescription("Figurinhas");
        stickerBtn.setBackground(round(CARD2, 999, LINE));
        ChatIcon stickerIcon = new ChatIcon(this, "sticker", MUT);
        FrameLayout.LayoutParams stickerIconLp = new FrameLayout.LayoutParams(dp(25), dp(25));
        stickerIconLp.gravity = Gravity.CENTER;
        stickerBtn.addView(stickerIcon, stickerIconLp);
        stickerBtn.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
            stickerPanelOpen = !stickerPanelOpen;
            if (stickerPanelOpen) { chatComposerFocused = false; composerImeWanted = false;
                android.view.inputmethod.InputMethodManager imm =
                    (android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
                if (imm != null) imm.hideSoftInputFromWindow(v.getWindowToken(), 0); }
            JSONObject cc = contact(cid); if (cc != null) showChat(cc, false); } });
        LinearLayout.LayoutParams stickerBtnLp = new LinearLayout.LayoutParams(dp(48), dp(48));
        stickerBtnLp.setMargins(0, 0, dp(6), dp(2));
        stickerBtnView = stickerBtn;
        sendRow.addView(stickerBtn, stickerBtnLp);

        final EditText field = new EditText(this);
        field.setHint("Mensagem"); field.setTextColor(FG); field.setHintTextColor(0xFF8D8D93);
        field.setTextSize(16); field.setBackground(round(CARD2, 26, LINE));
        field.setPadding(dp(18), dp(13), dp(18), dp(13));
        field.setMinHeight(dp(52)); field.setMaxLines(5);
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        String draft = drafts.get(cid);
        if (draft != null && !draft.isEmpty()) { field.setText(draft); field.setSelection(draft.length()); }
        composerFieldView = field; composerFieldRef = field;

        // barra de gravação (substitui o campo enquanto grava)
        LinearLayout recordBar = new LinearLayout(this); recordBar.setOrientation(LinearLayout.HORIZONTAL);
        recordBar.setGravity(Gravity.CENTER_VERTICAL);
        recordBar.setBackground(round(CARD2, 26, LINE));
        recordBar.setPadding(dp(12), dp(4), dp(6), dp(4));
        recordBar.setMinimumHeight(dp(52));
        View recDot = new View(this); recDot.setBackground(round(0xFFFF3B30, 999, 0));
        recordBar.addView(recDot, new LinearLayout.LayoutParams(dp(11), dp(11)));
        recTimerView = text("0:00", 15, FG, true);
        recTimerView.setPadding(dp(9), 0, dp(6), 0);
        recordBar.addView(recTimerView);
        LinearLayout recMid = new LinearLayout(this); recMid.setOrientation(LinearLayout.VERTICAL);
        recWaveView = new WaveView(this, FG, 0xFF55555A);
        recMid.addView(recWaveView, new LinearLayout.LayoutParams(-1, dp(24)));
        recHintView = text("◀ deslize para cancelar", 11, MUT, false);
        recHintView.setSingleLine(true); recHintView.setEllipsize(TextUtils.TruncateAt.END);
        recMid.addView(recHintView);
        recMid.setGravity(Gravity.CENTER_VERTICAL);
        recordBar.addView(recMid, new LinearLayout.LayoutParams(0, dp(44), 1));
        LinearLayout lockedButtons = new LinearLayout(this); lockedButtons.setOrientation(LinearLayout.HORIZONTAL);
        lockedButtons.setGravity(Gravity.CENTER_VERTICAL);
        FrameLayout trashBtn = new FrameLayout(this); trashBtn.setContentDescription("Cancelar gravação");
        ChatIcon trashIcon = new ChatIcon(this, "trash", 0xFFFF6B61);
        FrameLayout.LayoutParams trashLp = new FrameLayout.LayoutParams(dp(23), dp(23)); trashLp.gravity = Gravity.CENTER;
        trashBtn.addView(trashIcon, trashLp);
        trashBtn.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { cancelRecording(); } });
        lockedButtons.addView(trashBtn, new LinearLayout.LayoutParams(dp(40), dp(44)));
        FrameLayout pauseBtn = new FrameLayout(this); pauseBtn.setContentDescription("Pausar ou continuar"); recPauseBtnView = pauseBtn;
        ChatIcon pauseIcon = new ChatIcon(this, "pause", FG);
        FrameLayout.LayoutParams pauseLp = new FrameLayout.LayoutParams(dp(23), dp(23)); pauseLp.gravity = Gravity.CENTER;
        pauseBtn.addView(pauseIcon, pauseLp);
        pauseBtn.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
            if (recPreview) previewRecording(); else pauseResumeRecording(); } });
        lockedButtons.addView(pauseBtn, new LinearLayout.LayoutParams(dp(40), dp(44)));
        FrameLayout stopBtn = new FrameLayout(this); stopBtn.setContentDescription("Parar e ouvir antes de enviar");
        stopBtn.setBackground(round(CARD, 999, LINE));
        View stopSquare = new View(this); stopSquare.setBackground(round(0xFFFF3B30, 4, 0));
        FrameLayout.LayoutParams stopLp = new FrameLayout.LayoutParams(dp(15), dp(15)); stopLp.gravity = Gravity.CENTER;
        stopBtn.addView(stopSquare, stopLp);
        stopBtn.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { stopToPreview(); } });
        lockedButtons.addView(stopBtn, new LinearLayout.LayoutParams(dp(40), dp(44)));
        lockedButtons.setVisibility(View.GONE);
        lockedButtonsView = lockedButtons;
        recordBar.addView(lockedButtons);
        recordBar.setVisibility(View.GONE);
        recordBarView = recordBar;

        LinearLayout.LayoutParams fieldLp = new LinearLayout.LayoutParams(0, -2, 1);
        fieldLp.setMargins(0, 0, dp(6), 0);
        sendRow.addView(field, fieldLp);
        LinearLayout.LayoutParams recordLp = new LinearLayout.LayoutParams(0, dp(52), 1);
        recordLp.setMargins(0, 0, dp(6), 0);
        sendRow.addView(recordBar, recordLp);

        final FrameLayout attachBtn = new FrameLayout(this);
        attachBtn.setContentDescription("Anexar foto, vídeo ou documento");
        attachBtn.setBackground(round(CARD2, 999, LINE));
        ChatIcon clipIcon = new ChatIcon(this, "clip", MUT);
        FrameLayout.LayoutParams clipLp = new FrameLayout.LayoutParams(dp(24), dp(24)); clipLp.gravity = Gravity.CENTER;
        attachBtn.addView(clipIcon, clipLp);
        attachBtn.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
            JSONObject cc = contact(cid); if (cc != null) attachMenu(cc, v); } });
        LinearLayout.LayoutParams attachLp = new LinearLayout.LayoutParams(dp(48), dp(48));
        attachLp.setMargins(0, 0, dp(6), dp(2));
        attachBtnView = attachBtn;
        sendRow.addView(attachBtn, attachLp);

        final FrameLayout sendBtn = new FrameLayout(this);
        sendBtn.setBackground(round(FG, 999, 0));
        actionBtnRef = sendBtn;
        field.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int cc) {}
            public void onTextChanged(CharSequence s, int a, int b, int cc) {}
            public void afterTextChanged(Editable s) {
                String value = s.toString();
                if (value.trim().isEmpty()) drafts.remove(cid); else drafts.put(cid, value);
                updateActionIcon();
                if (field.hasFocus()) sendTyping(cid, !value.trim().isEmpty());
            }
        });
        final float[] touchStart = new float[2];
        final boolean[] touchCancelled = new boolean[1];
        sendBtn.setOnTouchListener(new View.OnTouchListener() {
            public boolean onTouch(View v, MotionEvent e) {
                boolean hasText = !field.getText().toString().trim().isEmpty();
                if (hasText && !recording) return false;
                if (recording && (recLocked || recPreview)) return false;
                if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
                    touchStart[0] = e.getRawX(); touchStart[1] = e.getRawY(); touchCancelled[0] = false;
                    JSONObject cc = contact(cid);
                    if (cc == null || !startRecording(cc)) return true;
                    ViewParent parent = v.getParent();
                    while (parent != null) { parent.requestDisallowInterceptTouchEvent(true); parent = parent.getParent(); }
                    return true;
                }
                if (!recording) return true;
                float dx = e.getRawX() - touchStart[0], dy = e.getRawY() - touchStart[1];
                if (e.getActionMasked() == MotionEvent.ACTION_MOVE) {
                    if (recordBarView != null) recordBarView.setTranslationX(Math.max(-dp(90), Math.min(0, dx)));
                    if (lockHintView != null) {
                        lockHintView.setTranslationY(Math.max(-dp(90), Math.min(0, dy)));
                        lockHintView.setBackground(round(dy < -dp(72) ? GREEN : CARD2, 999, LINE));
                    }
                    if (recHintView != null) recHintView.setText(dx < -dp(55) ? "solte para cancelar" : "◀ deslize para cancelar");
                    if (dy < -dp(86)) {
                        if (recordBarView != null) recordBarView.setTranslationX(0);
                        lockRecording();
                    } else if (dx < -dp(110)) {
                        touchCancelled[0] = true;
                        if (recordBarView != null) recordBarView.setTranslationX(0);
                        cancelRecording();
                    }
                    return true;
                }
                if (e.getActionMasked() == MotionEvent.ACTION_UP || e.getActionMasked() == MotionEvent.ACTION_CANCEL) {
                    if (recordBarView != null) recordBarView.setTranslationX(0);
                    if (lockHintView != null) lockHintView.setTranslationY(0);
                    if (v.getParent() != null) v.getParent().requestDisallowInterceptTouchEvent(false);
                    if (recording && !recLocked && !touchCancelled[0]) finishRecording(true);
                    return true;
                }
                return true;
            }
        });
        sendBtn.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
            if (recording && (recLocked || recPreview)) { finishRecording(true); return; }
            String t = field.getText().toString().trim();
            if (t.isEmpty()) return;
            JSONObject reply = replyTarget;
            replyTarget = null; replyContactId = null; drafts.remove(cid);
            // Enviar reconstrói a conversa (mensagem nova na lista) e a
            // reconstrução derrubava foco/IME: o teclado sumia a cada
            // envio. Guarda que ele estava aberto pra reabrir no campo
            // novo, igual ao WhatsApp, e limpa o campo na hora.
            if (chatKeyboardOpen || composerImeWanted) {
                restoreComposerKeyboard = true; restoreComposerContactId = cid;
                chatComposerFocused = true; composerImeWanted = true;
            }
            field.setText("");
            chatNearBottom = true;
            JSONObject cc = contact(cid);
            sendMessage(cc != null ? cc : c, t, reply);
        }});
        sendRow.addView(sendBtn, new LinearLayout.LayoutParams(dp(52), dp(52)));
        root.addView(sendRow, new LinearLayout.LayoutParams(-1, -2));
        updateActionIcon();
        if (recording) showRecordBar(true);

        if (stickerPanelOpen) root.addView(stickerPanel(c));
        field.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            public void onFocusChange(View v, boolean hasFocus) {
                // O campo antigo perde o foco ao ser desanexado na
                // reconstrução e apagava a marca antes da restauração:
                // só o campo atual manda no estado.
                if (v != composerFieldRef) return;
                chatComposerFocused = hasFocus;
                if (!hasFocus) composerImeWanted = false;
                if (!hasFocus && chatRefreshDeferred && !chatKeyboardOpen) {
                    chatRefreshDeferred = false; refresh();
                }
            } });

        setContentView(outer);
        boolean restoreKeyboardNow = !stickerPanelOpen
            && ((restoreComposerKeyboard && cid.equals(restoreComposerContactId)) || imeWasWanted);
        restoreComposerKeyboard = false; restoreComposerContactId = null;
        if (composerWasFocused || restoreKeyboardNow) {
            // Foco/cursor voltam na hora, sem esperar: o atraso antigo
            // (90ms + SHOW_IMPLICIT) às vezes perdia a janela do IME e o
            // teclado ficava recolhido depois da atualização da tela.
            chatComposerFocused = true;
            field.requestFocus();
            int len = field.getText().length();
            int selStart = composerSelStart < 0 ? len : Math.min(composerSelStart, len);
            int selEnd = composerSelEnd < 0 ? len : Math.min(composerSelEnd, len);
            field.setSelection(Math.min(selStart, selEnd), Math.max(selStart, selEnd));
        }
        if (restoreKeyboardNow) {
            composerImeWanted = true;
            imeRestoreGuardUntil = SystemClock.uptimeMillis() + 700;
            final int generation = ++imeRestoreGeneration;
            final Runnable showIme = new Runnable() { public void run() {
                if (generation != imeRestoreGeneration || !composerImeWanted) return;
                if (!"chat".equals(screen) || composerFieldRef != field) return;
                if (!field.hasFocus()) field.requestFocus();
                android.view.inputmethod.InputMethodManager imm =
                    (android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
                // Pedido explícito: o teclado estava aberto antes da
                // reconstrução, não é abertura nova. SHOW_IMPLICIT podia
                // ser recusado pelo sistema de forma intermitente.
                if (imm != null) imm.showSoftInput(field, 0);
            } };
            field.post(showIme);
            // Segunda tentativa só se o IME não voltou e o usuário não
            // fechou o teclado nesse meio-tempo (composerImeWanted).
            field.postDelayed(new Runnable() { public void run() {
                if (!chatKeyboardOpen) showIme.run();
            } }, 320);
        }
        if (goEnd) {
            // Abrir a conversa cai direto na mensagem mais recente, como
            // no WhatsApp: repete depois do layout assentar (tablet,
            // teclado, mídia) sem puxar de volta se a pessoa já rolou.
            chatNearBottom = true;
            scrollChatToBottom(sv);
        } else {
            sv.post(new Runnable() { public void run() { sv.scrollTo(0, chatScrollY); }});
        }
        renderedChatSig = chatSignature(c);
        updateChatHeader(cid);
    }
    void scrollChatToBottom(final ScrollView sv) {
        final int generation = ++chatScrollGeneration;
        Runnable bottom = new Runnable() { public void run() {
            if (generation != chatScrollGeneration || chatScroll != sv || !chatNearBottom) return;
            sv.fullScroll(View.FOCUS_DOWN);
            chatScrollY = sv.getScrollY();
        }};
        sv.post(bottom);
        sv.postDelayed(bottom, 90);
        sv.postDelayed(bottom, 240);
    }
    void jumpToMessage(final String msgId) {
        View target = messageViews.get(msgId);
        if (target == null && openChatId != null) {
            JSONArray ms = messages(openChatId);
            for (int i = 0; i < ms.length(); i++) {
                JSONObject m = ms.optJSONObject(i);
                if (m != null && msgId.equals(m.optString("id"))) {
                    chatRenderLimit = Math.max(chatRenderLimit, ms.length() - i + 20);
                    JSONObject cc = contact(openChatId);
                    if (cc != null) { showChat(cc, false); target = messageViews.get(msgId); }
                    break;
                }
            }
        }
        final View jumpTarget = target;
        if (jumpTarget == null || chatScroll == null) { toast("Mensagem original não está nesta conversa"); return; }
        chatScroll.post(new Runnable() { public void run() {
            chatScroll.smoothScrollTo(0, Math.max(0, jumpTarget.getTop() - dp(70)));
            Object tag = jumpTarget.getTag();
            if (tag instanceof View) {
                final View bubble = (View) tag;
                bubble.animate().alpha(0.35f).setDuration(160).withEndAction(new Runnable() { public void run() {
                    bubble.animate().alpha(1f).setDuration(320).start(); } }).start();
            }
        }});
    }
    // Deslizar a linha da mensagem: responder é deslizar em direção ao
    // centro da tela e encaminhar é deslizar pra fora. Balão da outra
    // pessoa (esquerda): direita responde, esquerda encaminha. Balão meu
    // (direita): esquerda responde, direita encaminha. Arbitragem igual
    // à do WhatsApp: o toque
    // longo só vale com o dedo praticamente parado; assim que o arrasto
    // horizontal fica claro, ele assume o gesto, cancela o temporizador
    // do toque longo e o menu não abre junto. Toque curto continua
    // funcionando porque só consumimos depois do limiar horizontal.
    void cancelLongPressDeep(View v) {
        v.cancelLongPress();
        v.setPressed(false);
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) cancelLongPressDeep(g.getChildAt(i));
        }
    }
    void attachSwipeReply(final LinearLayout wrap, final View bubble, final JSONObject c, final JSONObject m) {
        final float[] start = new float[2];
        final boolean[] horizontal = new boolean[1];
        final boolean[] vibrated = new boolean[1];
        View.OnTouchListener swipe = new View.OnTouchListener() {
            public boolean onTouch(View v, MotionEvent e) {
                if (m.optBoolean("deleted")) return false;
                if (selectingMessages && c.optString("id").equals(selectingContactId)) return false;
                if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
                    start[0] = e.getRawX(); start[1] = e.getRawY();
                    horizontal[0] = false; vibrated[0] = false;
                } else if (e.getActionMasked() == MotionEvent.ACTION_MOVE) {
                    float dx = e.getRawX() - start[0], dy = e.getRawY() - start[1];
                    if (!horizontal[0] && Math.abs(dx) > dp(14) && Math.abs(dx) > Math.abs(dy) * 1.4f) {
                        horizontal[0] = true;
                        // O arrasto assumiu: mata o toque longo já agendado
                        // no balão inteiro e bloqueia o menu deste toque.
                        suppressMessageMenuUntil = SystemClock.uptimeMillis() + 900;
                        cancelLongPressDeep(bubble);
                        cancelLongPressDeep(wrap);
                        ViewParent parent = wrap.getParent();
                        while (parent != null) { parent.requestDisallowInterceptTouchEvent(true); parent = parent.getParent(); }
                    }
                    if (horizontal[0]) {
                        float tx = Math.max(-dp(64), Math.min(dp(64), dx));
                        wrap.setTranslationX(tx);
                        if (!vibrated[0] && Math.abs(tx) > dp(42)) {
                            vibrated[0] = true;
                            vibrateGesture();
                        }
                        return true;
                    }
                } else if (e.getActionMasked() == MotionEvent.ACTION_UP
                        || e.getActionMasked() == MotionEvent.ACTION_CANCEL) {
                    if (horizontal[0]) {
                        suppressMessageMenuUntil = SystemClock.uptimeMillis() + 450;
                        cancelLongPressDeep(bubble);
                        float tx = wrap.getTranslationX();
                        wrap.animate().translationX(0).setDuration(160).start();
                        if (wrap.getParent() != null) wrap.getParent().requestDisallowInterceptTouchEvent(false);
                        if (e.getActionMasked() == MotionEvent.ACTION_UP && Math.abs(tx) > dp(42)) {
                            boolean towardCenter = m.optBoolean("mine") ? tx < 0 : tx > 0;
                            if (towardCenter) startReply(c, m); else forwardMessageDialog(c, m);
                        }
                        return true;
                    }
                }
                return false;
            }
        };
        attachSwipeTo(bubble, swipe);
        // Espaço vazio da linha (ao lado do balão) também desliza.
        wrap.setOnTouchListener(swipe);
    }
    void attachSwipeTo(View v, View.OnTouchListener swipe) {
        // Onda do áudio busca ao tocar e o botão de cancelar transferência
        // têm gesto próprio: ficam de fora do deslizar.
        if (v instanceof WaveView) return;
        if ("Cancelar transferência".equals(String.valueOf(v.getContentDescription()))) return;
        v.setOnTouchListener(swipe);
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) attachSwipeTo(g.getChildAt(i), swipe);
        }
    }
    void startReply(JSONObject c, JSONObject m) {
        replyTarget = m; replyContactId = c.optString("id");
        showChat(c, false);
        toast("Respondendo a mensagem");
    }
    // Tocar numa figurinha da conversa: salvar nos favoritos num toque,
    // sem precisar caçar no toque longo. Balão compacto ancorado na
    // própria figurinha, igual aos menus da conversa/mensagem: sem
    // título, sem botão Fechar e sem janela gigante central. Tocar
    // fora (ou voltar) fecha.
    void stickerTapDialog(final JSONObject c, final JSONObject m, View anchor) {
        final File file = messageFile(m);
        if (!file.exists()) { toast("Figurinha ainda não chegou neste aparelho"); return; }
        if (anchor == null) anchor = messageViews.get(m.optString("id"));
        if (anchor == null) anchor = chatScroll;
        if (anchor == null) return;
        LinearLayout body = new LinearLayout(this); body.setOrientation(LinearLayout.VERTICAL);
        body.setBackground(round(CARD, 20, LINE));
        body.setPadding(dp(6), dp(6), dp(6), dp(6));
        if (Build.VERSION.SDK_INT >= 21) body.setElevation(dp(12));
        int width = Math.min(dp(264), Math.max(dp(220), windowWidthPx() - dp(24)));
        final PopupWindow popup = new PopupWindow(body, width,
            WindowManager.LayoutParams.WRAP_CONTENT, true);
        popup.setOutsideTouchable(true);
        popup.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        popup.setAnimationStyle(android.R.style.Animation_Dialog);
        ScrollView scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        LinearLayout content = new LinearLayout(this); content.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(content, new ScrollView.LayoutParams(-1, -2));
        body.addView(scroll, new LinearLayout.LayoutParams(-1, -2));
        ImageView image = new ImageView(this);
        image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        image.setContentDescription("Figurinha");
        setStickerImage(image, file);
        LinearLayout.LayoutParams imageLp = new LinearLayout.LayoutParams(dp(176), dp(176));
        imageLp.gravity = Gravity.CENTER_HORIZONTAL;
        imageLp.setMargins(0, dp(2), 0, dp(4));
        content.addView(image, imageLp);
        View divider = new View(this); divider.setBackgroundColor(LINE);
        LinearLayout.LayoutParams dividerLp = new LinearLayout.LayoutParams(-1, dp(1));
        dividerLp.setMargins(dp(12), dp(2), dp(12), dp(2));
        content.addView(divider, dividerLp);
        final boolean fav = isFavoriteSticker(file);
        String[] labels = {
            fav ? "Remover das favoritas" : "Salvar nas favoritas",
            "Encaminhar",
            "Responder"
        };
        for (int i = 0; i < labels.length; i++) {
            final int action = i;
            Button row = new Button(this);
            row.setText(labels[i]); row.setAllCaps(false); row.setTextSize(15);
            row.setTextColor(FG);
            row.setGravity(Gravity.CENTER_VERTICAL | Gravity.LEFT);
            row.setBackgroundColor(Color.TRANSPARENT);
            row.setMinHeight(dp(45)); row.setMinimumHeight(dp(45));
            row.setPadding(dp(14), dp(4), dp(14), dp(4));
            row.setSingleLine(true); row.setEllipsize(TextUtils.TruncateAt.END);
            row.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
                popup.dismiss();
                if (action == 0) toggleFavoriteSticker(file);
                else if (action == 1) forwardMessageDialog(c, m);
                else startReply(c, m);
            }});
            content.addView(row, new LinearLayout.LayoutParams(-1, dp(45)));
            if (i < labels.length - 1) {
                View rowDivider = new View(this); rowDivider.setBackgroundColor(LINE);
                LinearLayout.LayoutParams rowDividerLp = new LinearLayout.LayoutParams(-1, dp(1));
                rowDividerLp.setMargins(dp(14), 0, dp(14), 0);
                content.addView(rowDivider, rowDividerLp);
            }
        }
        // Altura limitada à tela: em paisagem/tablet o conteúdo rola
        // dentro do balão em vez de estourar pra fora.
        int heightCap = Math.max(dp(220),
            Math.min(dp(440), getResources().getDisplayMetrics().heightPixels - dp(48)));
        body.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        popup.setHeight(Math.min(body.getMeasuredHeight(), heightCap));
        // Alinha com o lado da figurinha: minha encosta a borda direita,
        // a da pessoa encosta a esquerda. Abre logo abaixo; sem espaço
        // embaixo, o Android vira pra cima sozinho.
        int xoff = m.optBoolean("mine") ? anchor.getWidth() - width : 0;
        popup.showAsDropDown(anchor, xoff, dp(4));
    }
    void forwardMessageDialog(final JSONObject from, final JSONObject m) {
        if (m.optBoolean("deleted")) { toast("Não é possível encaminhar uma mensagem apagada"); return; }
        LinearLayout body = new LinearLayout(this); body.setOrientation(LinearLayout.VERTICAL);
        TextView preview = text(previewText(m), 14, MUT, false);
        preview.setMaxLines(2); preview.setEllipsize(TextUtils.TruncateAt.END);
        preview.setPadding(0, 0, 0, dp(8));
        body.addView(preview);
        final AlertDialog d = houseDialog("Encaminhar para", body);
        JSONArray all = contacts();
        int shown = 0;
        for (int i = 0; i < all.length(); i++) {
            final JSONObject target = all.optJSONObject(i);
            if (target == null || target.optBoolean("blocked")) continue;
            shown++;
            LinearLayout row = new LinearLayout(this); row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setBackground(round(CARD2, 18, LINE)); row.setPadding(dp(10), dp(8), dp(12), dp(8));
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, -2);
            rlp.setMargins(0, dp(3), 0, dp(3)); row.setLayoutParams(rlp);
            row.addView(avatar(contactName(target), target.optString("photo"), 46));
            TextView name = text(contactName(target), 17, FG, true);
            name.setSingleLine(true); name.setEllipsize(TextUtils.TruncateAt.END);
            name.setPadding(dp(12), 0, 0, 0);
            row.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
            row.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
                d.dismiss(); forwardMessage(target, m); } });
            body.addView(row);
        }
        if (shown == 0) body.addView(text("Nenhum contato disponível para encaminhamento.", 14, MUT, false));
        Button cancel = button("Cancelar", false);
        cancel.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { d.dismiss(); } });
        body.addView(cancel);
        d.show();
    }
    void forwardMessage(JSONObject target, JSONObject m) {
        String type = m.optString("type");
        if (type.isEmpty() || "text".equals(type)) {
            if (m.optString("text").isEmpty()) { toast("Nada para encaminhar"); return; }
            sendMessage(target, m.optString("text"), null, true);
        } else {
            File file = messageFile(m);
            if (!file.exists() || "recebendo".equals(m.optString("status"))) {
                toast("Arquivo ainda não chegou neste aparelho"); return;
            }
            JSONArray peaks = null;
            try { peaks = new JSONArray(m.optString("peaks", "[]")); } catch (Exception ignored) {}
            JSONObject sent = sendFileMessage(target, type, file, m.optString("fileName"),
                m.optString("mime"), m.optString("text"), m.optLong("dur"), peaks, null, true);
            if (sent == null) return;
            if ("sticker".equals(type)) addRecentSticker(file);
        }
        toast("Encaminhada para " + contactName(target));
        JSONObject cc = contact(openChatId);
        if (cc != null && "chat".equals(screen)) showChat(cc, false);
    }
    // ---------- voz, figurinhas e mídia (transferência direta em pedaços) ----------
    static class WaveView extends View {
        int[] peaks = new int[0]; float progress = 0f; int playedColor, restColor;
        WaveView(Context c, int playedColor, int restColor) { super(c); this.playedColor = playedColor; this.restColor = restColor; }
        void setPeaks(int[] p) { peaks = p == null ? new int[0] : p; invalidate(); }
        void setProgress(float p) { progress = Math.max(0f, Math.min(1f, p)); invalidate(); }
        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            paint.setStrokeCap(Paint.Cap.ROUND);
            float w = getWidth(), h = getHeight();
            int bars = Math.max(18, Math.min(56, (int) (w / Math.max(1f, w / 44f))));
            float step = w / bars;
            paint.setStrokeWidth(Math.max(2f, step * 0.45f));
            for (int i = 0; i < bars; i++) {
                int peak = peaks.length == 0 ? 22 : peaks[Math.min(peaks.length - 1, i * peaks.length / bars)];
                float bh = Math.max(h * 0.14f, h * Math.min(100, Math.max(4, peak)) / 100f);
                float x = step * i + step / 2f;
                paint.setColor((float) i / bars <= progress ? playedColor : restColor);
                canvas.drawLine(x, (h - bh) / 2f, x, (h + bh) / 2f, paint);
            }
        }
    }
    static class ProgressRing extends View {
        float progress = 0f; final int color;
        ProgressRing(Context c, int color) { super(c); this.color = color; }
        void setProgress(float p) { progress = Math.max(0f, Math.min(1f, p)); invalidate(); }
        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            paint.setStyle(Paint.Style.STROKE); paint.setStrokeCap(Paint.Cap.ROUND);
            float u = Math.min(getWidth(), getHeight());
            paint.setStrokeWidth(u * 0.10f);
            RectF rect = new RectF(u * 0.12f, u * 0.12f, u * 0.88f, u * 0.88f);
            paint.setColor(0x55FFFFFF); canvas.drawArc(rect, 0, 360, false, paint);
            paint.setColor(color); canvas.drawArc(rect, -90, 360 * progress, false, paint);
        }
    }
    File mediaDir() { File d = new File(getFilesDir(), "media"); if (!d.exists()) d.mkdirs(); return d; }
    File stickerDir() { File d = new File(getFilesDir(), "stickers"); if (!d.exists()) d.mkdirs(); return d; }
    String extOf(String name, String mime, String type) {
        if (name != null) { int i = name.lastIndexOf('.'); if (i >= 0 && i < name.length() - 1) {
            String ext = name.substring(i + 1).toLowerCase(Locale.getDefault()).replaceAll("[^a-z0-9]", "");
            if (!ext.isEmpty() && ext.length() <= 8) return ext; } }
        if ("voice".equals(type)) return "m4a";
        if ("sticker".equals(type)) return "webp";
        if (mime != null && mime.contains("/")) return mime.substring(mime.indexOf('/') + 1).replaceAll("[^a-z0-9]", "");
        return "bin";
    }
    File messageFile(JSONObject m) {
        return new File(mediaDir(), m.optString("id") + "." + m.optString("ext", "bin"));
    }
    void deleteMessageFile(JSONObject m) {
        try { File f = messageFile(m); if (f.exists()) f.delete();
            File part = new File(mediaDir(), m.optString("id") + "." + m.optString("ext", "bin") + ".part");
            if (part.exists()) part.delete(); } catch (Exception ignored) {}
    }
    int[] parsePeaks(JSONObject m) {
        try { JSONArray a = new JSONArray(m.optString("peaks", "[]"));
            int[] out = new int[a.length()];
            for (int i = 0; i < a.length(); i++) out[i] = a.optInt(i);
            return out;
        } catch (Exception e) { return new int[0]; }
    }
    JSONArray peaksJson(ArrayList<Integer> peaks) {
        JSONArray a = new JSONArray();
        int target = Math.min(60, peaks.size());
        for (int i = 0; i < target; i++) {
            int from = i * peaks.size() / target, to = Math.max(from + 1, (i + 1) * peaks.size() / target);
            int max = 4;
            for (int j = from; j < to && j < peaks.size(); j++) max = Math.max(max, peaks.get(j));
            a.put(max);
        }
        return a;
    }
    void copyFile(File from, File to) throws Exception {
        InputStream in = new FileInputStream(from); OutputStream out = new FileOutputStream(to);
        byte[] buf = new byte[65536]; int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        in.close(); out.close();
    }
    JSONObject sendFileMessage(JSONObject c, String type, File source, String name, String mime,
                               String caption, long dur, JSONArray peaks, JSONObject reply) {
        return sendFileMessage(c, type, source, name, mime, caption, dur, peaks, reply, false);
    }
    JSONObject sendFileMessage(JSONObject c, String type, File source, String name, String mime,
                               String caption, long dur, JSONArray peaks, JSONObject reply, boolean forwarded) {
        try {
            String id = UUID.randomUUID().toString();
            String ext = extOf(name, mime, type);
            File dest = new File(mediaDir(), id + "." + ext);
            if (!source.getCanonicalPath().equals(dest.getCanonicalPath())) copyFile(source, dest);
            JSONObject m = new JSONObject();
            m.put("id", id); m.put("ts", System.currentTimeMillis()); m.put("mine", true);
            m.put("type", type); m.put("text", caption == null ? "" : caption);
            m.put("fileName", name == null ? ("arquivo." + ext) : name);
            m.put("mime", mime == null ? "" : mime); m.put("ext", ext);
            m.put("size", dest.length()); m.put("dur", dur);
            m.put("peaks", peaks == null ? "[]" : peaks.toString());
            m.put("status", "na fila"); m.put("progress", 0); m.put("read", true);
            if (forwarded) m.put("forwarded", true);
            if (reply != null) { m.put("replyId", reply.optString("id"));
                m.put("replyText", previewText(reply)); m.put("replyMine", reply.optBoolean("mine")); }
            addMessage(c.optString("id"), m);
            sendPresenceTo(c.optString("id"), true);
            vibrateSend();
            chatNearBottom = true;
            if (!peerMedia(c.optString("id")) && !c.optBoolean("relay"))
                toast("O aparelho do contato ainda usa uma versão sem suporte a mídia; o arquivo permanecerá na fila");
            flushQueue(c.optString("id"));
            refresh();
            return m;
        } catch (Exception e) { toast("Não foi possível preparar o arquivo"); return null; }
    }
    // Loading de mídia honesto, atualizado no lugar: arquivo completo
    // no aparelho = baixado, o anel some e a miniatura entra, mesmo
    // com teclado aberto (antes a reconstrução esperava o teclado
    // fechar e o "baixando" ficava mentindo sobre arquivo pronto).
    void updateMediaTransferStates(String contactId) {
        if (progressWraps.isEmpty()) return;
        for (String msgId : new ArrayList<String>(progressWraps.keySet())) {
            JSONObject m = findMessage(contactId, msgId);
            if (m == null) continue;
            File file = messageFile(m);
            boolean complete = file.exists()
                && (m.optLong("size") <= 0 || file.length() >= m.optLong("size"));
            String st = m.optString("status");
            boolean active = "enviando".equals(st)
                || ("recebendo".equals(st) && !complete)
                || ("na fila".equals(st) && m.optBoolean("mine"));
            if (active) continue;
            View wrap = progressWraps.remove(msgId);
            if (wrap != null) wrap.setVisibility(View.GONE);
            View cancel = progressCancelViews.remove(msgId);
            if (cancel != null) cancel.setVisibility(View.GONE);
            progressViews.remove(msgId); progressLabels.remove(msgId);
            if (complete && "recebendo".equals(st)) {
                updateMessage(contactId, msgId, new MsgEdit() { public void apply(JSONObject mm) throws Exception {
                    mm.put("status", "recebida"); mm.put("progress", 100); } });
            }
            ImageView image = mediaImageViews.get(msgId);
            if (image != null && complete) {
                String type = m.optString("type");
                if ("sticker".equals(type)) setStickerImage(image, file);
                else if ("photo".equals(type) || "video".equals(type)) {
                    Bitmap thumb = "photo".equals(type) ? stickerBitmap(file, 640) : videoThumb(file);
                    if (thumb != null) { image.setImageBitmap(thumb); image.setBackground(null); }
                }
            }
        }
    }
    void updateProgress(final String contactId, final String msgId, final int percent, boolean store) {
        if (store) updateMessage(contactId, msgId, new MsgEdit() { public void apply(JSONObject mm) throws Exception {
            mm.put("progress", percent); } });
        MainActivity owner = engineOwner;
        if (owner != null && owner != this) { owner.updateProgress(contactId, msgId, percent, false); return; }
        if (!uiAlive) return;
        runOnUiThread(new Runnable() { public void run() {
            ProgressRing ring = progressViews.get(msgId);
            if (ring != null) ring.setProgress(percent / 100f);
            TextView label = progressLabels.get(msgId);
            if (label != null) label.setText(percent + "%");
        }});
    }
    boolean sendFileTransfer(PlainSender sender, final String contactId, JSONObject m, boolean viaRelay) {
        final String msgId = m.optString("id");
        File file = messageFile(m);
        if (!file.exists()) {
            updateMessage(contactId, msgId, new MsgEdit() { public void apply(JSONObject mm) throws Exception {
                mm.put("status", "cancelada"); } });
            return false;
        }
        cancelledTransfers.remove(msgId);
        try {
            JSONObject start = new JSONObject();
            start.put("kind", "file-start"); start.put("id", msgId); start.put("ts", m.optLong("ts"));
            start.put("type", m.optString("type")); start.put("text", m.optString("text"));
            start.put("fileName", m.optString("fileName")); start.put("mime", m.optString("mime"));
            start.put("ext", m.optString("ext")); start.put("size", file.length());
            start.put("dur", m.optLong("dur")); start.put("peaks", m.optString("peaks", "[]"));
            if (m.optBoolean("forwarded")) start.put("forwarded", true);
            if (!m.optString("replyId").isEmpty()) { start.put("replyId", m.optString("replyId"));
                start.put("replyText", m.optString("replyText")); start.put("replyMine", m.optBoolean("replyMine")); }
            sender.send(start);
            updateMessage(contactId, msgId, new MsgEdit() { public void apply(JSONObject mm) throws Exception {
                mm.put("status", "enviando"); mm.put("progress", 0);
                mm.put("lastAttempt", System.currentTimeMillis()); } });
            refresh();
            InputStream in = new FileInputStream(file);
            byte[] buf = new byte[viaRelay ? 24576 : 49152]; long sent = 0; int index = 0; int lastStored = -10;
            int n;
            while ((n = in.read(buf)) > 0) {
                if (cancelledTransfers.contains(msgId)) {
                    in.close();
                    try { JSONObject cancel = new JSONObject(); cancel.put("kind", "file-cancel"); cancel.put("id", msgId);
                        sender.send(cancel); } catch (Exception ignored) {}
                    updateMessage(contactId, msgId, new MsgEdit() { public void apply(JSONObject mm) throws Exception {
                        mm.put("status", "cancelada"); mm.put("progress", 0); } });
                    refresh();
                    return false;
                }
                JSONObject chunk = new JSONObject();
                chunk.put("kind", "file-chunk"); chunk.put("id", msgId); chunk.put("index", index++);
                chunk.put("offset", sent);
                chunk.put("data", Base64.encodeToString(buf, 0, n, Base64.NO_WRAP));
                sender.send(chunk);
                if (viaRelay) { try { Thread.sleep(25); } catch (InterruptedException ie) { Thread.currentThread().interrupt(); } }
                sent += n;
                int percent = file.length() == 0 ? 100 : (int) Math.min(99, sent * 100 / file.length());
                boolean store = percent - lastStored >= 5;
                if (store) lastStored = percent;
                updateProgress(contactId, msgId, percent, store);
            }
            in.close();
            JSONObject end = new JSONObject(); end.put("kind", "file-end"); end.put("id", msgId);
            sender.send(end);
            updateMessage(contactId, msgId, new MsgEdit() { public void apply(JSONObject mm) throws Exception {
                String cur = mm.optString("status");
                if ("na fila".equals(cur) || "enviando".equals(cur)) mm.put("status", "enviada");
                mm.put("progress", 100); mm.put("lastAttempt", System.currentTimeMillis());
                if (mm.optLong("sentAt") == 0) mm.put("sentAt", System.currentTimeMillis());
            }});
            refresh();
            return true;
        } catch (Exception e) {
            updateMessage(contactId, msgId, new MsgEdit() { public void apply(JSONObject mm) throws Exception {
                String cur = mm.optString("status");
                if ("enviando".equals(cur) || "enviada".equals(cur)) { mm.put("status", "na fila"); mm.put("progress", 0); } } });
            refresh();
            return false;
        }
    }
    void cancelTransfer(final JSONObject c, final JSONObject m) {
        final String cid = c.optString("id"), msgId = m.optString("id");
        cancelledTransfers.add(msgId);
        if (m.optBoolean("mine") && "na fila".equals(m.optString("status"))) {
            updateMessage(cid, msgId, new MsgEdit() { public void apply(JSONObject mm) throws Exception {
                mm.put("status", "cancelada"); mm.put("progress", 0); } });
        }
        if (!m.optBoolean("mine")) {
            deleteMessageFile(m);
            updateMessage(cid, msgId, new MsgEdit() { public void apply(JSONObject mm) throws Exception {
                mm.put("status", "cancelada"); mm.put("progress", 0); } });
        }
        pool.execute(new Runnable() { public void run() {
            try { JSONObject cancel = new JSONObject();
                cancel.put("kind", "file-cancel"); cancel.put("id", msgId);
                Conn conn = conns.get(cid);
                if (conn != null) sendEncrypted(conn, cancel); else relayPublish(cid, cancel, false);
            } catch (Exception ignored) {}
        }});
        refresh();
    }
    void handleFileStart(String contactId, JSONObject c, JSONObject m) {
        if (!m.optString("id").matches("[A-Za-z0-9-]{8,64}")) return;
        try {
            boolean open = appForeground && contactId.equals(openChatId) && "chat".equals(screen);
            JSONObject stored = new JSONObject();
            stored.put("id", m.optString("id")); stored.put("ts", m.optLong("ts"));
            stored.put("mine", false); stored.put("type", m.optString("type"));
            stored.put("text", m.optString("text")); stored.put("fileName", m.optString("fileName"));
            stored.put("mime", m.optString("mime"));
            String safeExt = m.optString("ext", "bin").toLowerCase(Locale.getDefault()).replaceAll("[^a-z0-9]", "");
            stored.put("ext", safeExt.isEmpty() || safeExt.length() > 8 ? "bin" : safeExt);
            stored.put("size", m.optLong("size")); stored.put("dur", m.optLong("dur"));
            stored.put("peaks", m.optString("peaks", "[]"));
            stored.put("status", "recebendo"); stored.put("progress", 0); stored.put("read", open);
            if (m.optBoolean("forwarded")) stored.put("forwarded", true);
            if (!m.optString("replyId").isEmpty()) { stored.put("replyId", m.optString("replyId"));
                stored.put("replyText", m.optString("replyText")); stored.put("replyMine", !m.optBoolean("replyMine")); }
            JSONObject existing = findMessage(contactId, m.optString("id"));
            if (existing != null && "recebida".equals(existing.optString("status"))) {
                // Reenvio de mídia já recebida: reafirma o ack em vez de
                // ignorar, senão quem mandou fica preso em enviada/na fila.
                JSONObject ack = new JSONObject(); ack.put("kind", "ack"); ack.put("id", m.optString("id"));
                sendControl(contactId, ack);
                if ((open || existing.optBoolean("read")) && readReceiptsOn()) {
                    JSONObject rd = new JSONObject(); rd.put("kind", "read");
                    rd.put("ids", new JSONArray().put(m.optString("id"))); sendControl(contactId, rd);
                }
                return;
            }
            if (existing != null) removeMessageLocal(contactId, m.optString("id"));
            addMessage(contactId, stored);
            cancelledTransfers.remove(m.optString("id"));
            receivingBytes.put(m.optString("id"), 0L);
            receivingChunks.put(m.optString("id"),
                Collections.newSetFromMap(new ConcurrentHashMap<Integer, Boolean>()));
            File part = new File(mediaDir(), m.optString("id") + "." + stored.optString("ext") + ".part");
            FileOutputStream out = new FileOutputStream(part, false); out.close();
            typingUntil.remove(contactId);
            refresh();
        } catch (Exception ignored) {}
    }
    void handleFileChunk(final String contactId, JSONObject m) {
        String msgId = m.optString("id");
        if (cancelledTransfers.contains(msgId)) return;
        JSONObject stored = findMessage(contactId, msgId);
        if (stored == null) return;
        // Pedaço repetido (dois caminhos ou reenvio) não entra de novo:
        // anexar duplicado corrompia o arquivo recebido.
        Set<Integer> seen = receivingChunks.get(msgId);
        if (seen == null) {
            seen = Collections.newSetFromMap(new ConcurrentHashMap<Integer, Boolean>());
            receivingChunks.put(msgId, seen);
        }
        if (m.has("index") && !seen.add(m.optInt("index"))) return;
        try {
            byte[] data = Base64.decode(m.optString("data"), Base64.NO_WRAP);
            File part = new File(mediaDir(), msgId + "." + stored.optString("ext", "bin") + ".part");
            if (m.has("offset")) {
                // Grava na posição certa: pedaço fora de ordem entre
                // relays não embaralha o arquivo.
                java.io.RandomAccessFile raf = new java.io.RandomAccessFile(part, "rw");
                raf.seek(Math.max(0, m.optLong("offset")));
                raf.write(data); raf.close();
            } else {
                FileOutputStream out = new FileOutputStream(part, true);
                out.write(data); out.close();
            }
            Long got = receivingBytes.get(msgId);
            long total = (got == null ? 0 : got) + data.length;
            receivingBytes.put(msgId, total);
            long size = Math.max(1, stored.optLong("size"));
            int percent = (int) Math.min(99, total * 100 / size);
            updateProgress(contactId, msgId, percent, percent - stored.optInt("progress") >= 5);
        } catch (Exception ignored) {}
    }
    void handleFileEnd(String contactId, JSONObject c, PlainSender sender, JSONObject m) {
        String msgId = m.optString("id");
        JSONObject stored = findMessage(contactId, msgId);
        if (stored == null || cancelledTransfers.contains(msgId)) return;
        try {
            File part = new File(mediaDir(), msgId + "." + stored.optString("ext", "bin") + ".part");
            long expected = stored.optLong("size");
            Long gotBytes = receivingBytes.get(msgId);
            // Fim chegou mas faltam pedaços: não confirma recebimento,
            // para o remetente reenviar em vez de ficar um arquivo
            // truncado que não abre (quadrado preto na conversa).
            if (expected > 0 && gotBytes != null && gotBytes < expected) return;
            if (expected > 0 && part.length() > expected) {
                java.io.RandomAccessFile raf = new java.io.RandomAccessFile(part, "rw");
                raf.setLength(expected); raf.close();
            }
            File dest = messageFile(stored);
            if (dest.exists()) dest.delete();
            if (!part.renameTo(dest)) copyFile(part, dest);
            if (part.exists()) part.delete();
            receivingBytes.remove(msgId);
            receivingChunks.remove(msgId);
            boolean open = contactId.equals(openChatId) && "chat".equals(screen);
            updateMessage(contactId, msgId, new MsgEdit() { public void apply(JSONObject mm) throws Exception {
                mm.put("status", "recebida"); mm.put("progress", 100); if (open) mm.put("read", true); } });
            JSONObject ack = new JSONObject(); ack.put("kind", "ack"); ack.put("id", msgId);
            sendControl(contactId, ack);
            if (open && readReceiptsOn()) { JSONObject rd = new JSONObject(); rd.put("kind", "read");
                rd.put("ids", new JSONArray().put(msgId)); sendControl(contactId, rd); }
            if (!open) notifyMessage(contactId, contactName(c), previewText(stored));
            if (appForeground && !(c != null && (c.optBoolean("muted") || c.optBoolean("blocked")))) vibrateReceive();
            refresh();
        } catch (Exception ignored) {}
    }

    // ---------- reprodução de voz ----------
    void stopPlayback() {
        if (playTick != null) uiHandler.removeCallbacks(playTick);
        if (player != null) { try { player.stop(); } catch (Exception ignored) {}
            try { player.release(); } catch (Exception ignored) {} player = null; }
        playingId = null;
    }
    void togglePlay(final JSONObject c, final JSONObject m) {
        String msgId = m.optString("id");
        if (msgId.equals(playingId) && player != null) {
            if (player.isPlaying()) player.pause(); else player.start();
            refresh();
            return;
        }
        stopPlayback();
        File file = messageFile(m);
        if (!file.exists()) { toast("Áudio ainda não chegou neste aparelho"); return; }
        try {
            player = new MediaPlayer();
            player.setDataSource(file.getAbsolutePath());
            player.setAudioStreamType(AudioManager.STREAM_MUSIC);
            player.prepare();
            if (Build.VERSION.SDK_INT >= 23) player.setPlaybackParams(player.getPlaybackParams().setSpeed(playbackSpeed));
            playingId = msgId;
            player.setOnCompletionListener(new MediaPlayer.OnCompletionListener() {
                public void onCompletion(MediaPlayer mp) { stopPlayback(); refresh(); } });
            player.start();
            if (!m.optBoolean("mine") && !m.optBoolean("playedLocal")) {
                updateMessage(c.optString("id"), msgId, new MsgEdit() { public void apply(JSONObject mm) throws Exception {
                    mm.put("playedLocal", true); } });
                if (readReceiptsOn()) {
                    try { JSONObject op = new JSONObject(); op.put("kind", "played"); op.put("id", msgId);
                        sendControl(c.optString("id"), op); } catch (Exception ignored) {}
                }
            }
            startPlayTick();
            refresh();
        } catch (Exception e) { stopPlayback(); toast("Não foi possível reproduzir o áudio"); }
    }
    void startPlayTick() {
        if (playTick != null) uiHandler.removeCallbacks(playTick);
        playTick = new Runnable() { public void run() {
            if (player == null || playingId == null) return;
            try {
                int pos = player.getCurrentPosition(), dur = Math.max(1, player.getDuration());
                if (playWaveView != null) playWaveView.setProgress((float) pos / dur);
                if (playTimeView != null) playTimeView.setText(formatDur(pos) + " / " + formatDur(dur));
            } catch (Exception ignored) {}
            uiHandler.postDelayed(this, 120);
        }};
        uiHandler.post(playTick);
    }
    void cycleSpeed() {
        playbackSpeed = playbackSpeed < 1.25f ? 1.5f : playbackSpeed < 1.75f ? 2f : 1f;
        if (player != null && Build.VERSION.SDK_INT >= 23) {
            try { player.setPlaybackParams(player.getPlaybackParams().setSpeed(playbackSpeed)); } catch (Exception ignored) {}
        }
        refresh();
    }
    String speedLabel() { return playbackSpeed == 1f ? "1x" : playbackSpeed == 1.5f ? "1,5x" : "2x"; }

    // ---------- gravação de voz ----------
    long recElapsed() {
        long now = SystemClock.elapsedRealtime();
        long elapsed = now - recStartElapsed - recPausedTotal;
        if (recPaused) elapsed -= now - recPauseStarted;
        return Math.max(0, elapsed);
    }
    boolean startRecording(JSONObject c) {
        if (recording) return true;
        if (checkSelfPermission("android.permission.RECORD_AUDIO") != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{"android.permission.RECORD_AUDIO"}, 44);
            return false;
        }
        try {
            recFile = new File(getCacheDir(), "gravacao-" + System.currentTimeMillis() + ".m4a");
            recorder = new MediaRecorder();
            // Qualidade de voz: 22050Hz/32kbps deixava o áudio abafado
            // (corta agudos e o AAC esmaga a voz). 48kHz/96kbps mono
            // mantém presença e inteligibilidade; 1 min ≈ 720 KB.
            recorder.setAudioSource(MediaRecorder.AudioSource.MIC);
            recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
            recorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
            recorder.setAudioSamplingRate(48000);
            recorder.setAudioChannels(1);
            recorder.setAudioEncodingBitRate(96000);
            recorder.setOutputFile(recFile.getAbsolutePath());
            recorder.prepare(); recorder.start();
            recording = true; recLocked = false; recPaused = false; recPreview = false;
            recContactId = c.optString("id"); recReply = replyTarget;
            recStartElapsed = SystemClock.elapsedRealtime(); recPausedTotal = 0;
            recPeaks.clear();
            vibrateRecordStart();
            showRecordBar(true);
            startRecTick();
            return true;
        } catch (Exception e) {
            recording = false;
            if (recorder != null) { try { recorder.release(); } catch (Exception ignored) {} recorder = null; }
            toast("Não foi possível iniciar a gravação");
            return false;
        }
    }
    void startRecTick() {
        if (recTick != null) uiHandler.removeCallbacks(recTick);
        recTick = new Runnable() { public void run() {
            if (!recording) return;
            if (!recPaused && !recPreview && recorder != null) {
                try { int amp = recorder.getMaxAmplitude();
                    int peak = (int) Math.min(100, Math.max(4, Math.sqrt(amp / 32767.0) * 100));
                    recPeaks.add(peak);
                } catch (Exception ignored) {}
            }
            if (recTimerView != null) recTimerView.setText(formatDur(recPreview ? recFinalDur : recElapsed()));
            if (recWaveView != null) {
                JSONArray arr = peaksJson(recPeaks);
                int[] peaks = new int[arr.length()];
                for (int i = 0; i < arr.length(); i++) peaks[i] = arr.optInt(i);
                recWaveView.setPeaks(peaks);
                recWaveView.setProgress(recPreview && playingId != null && player != null
                    ? (float) player.getCurrentPosition() / Math.max(1, player.getDuration()) : 1f);
            }
            if (recElapsed() >= 600000 && !recPreview) { finishRecording(true); return; }
            uiHandler.postDelayed(this, 110);
        }};
        uiHandler.post(recTick);
    }
    void showRecordBar(boolean show) {
        if (recordBarView != null) recordBarView.setVisibility(show ? View.VISIBLE : View.GONE);
        if (stickerBtnView != null) stickerBtnView.setVisibility(show ? View.GONE : View.VISIBLE);
        if (attachBtnView != null) attachBtnView.setVisibility(show ? View.GONE : View.VISIBLE);
        if (recHintView != null) recHintView.setVisibility(show && !recLocked && !recPreview ? View.VISIBLE : View.GONE);
        refreshRecordButtons();
        if (composerFieldView != null) composerFieldView.setVisibility(show ? View.GONE : View.VISIBLE);
        if (lockHintView != null) lockHintView.setVisibility(show && !recLocked ? View.VISIBLE : View.GONE);
        if (lockedButtonsView != null) lockedButtonsView.setVisibility(show && recLocked ? View.VISIBLE : View.GONE);
        updateActionIcon();
    }
    void updateActionIcon() {
        if (actionBtnRef == null) return;
        actionBtnRef.removeAllViews();
        boolean hasText = composerFieldRef != null && !composerFieldRef.getText().toString().trim().isEmpty();
        String kind = recording && (recLocked || recPreview) ? "send" : hasText ? "send" : "mic";
        actionBtnRef.setContentDescription("mic".equals(kind) ? "Segure para gravar áudio" : "Enviar");
        ChatIcon icon = new ChatIcon(this, kind, 0xFF101012);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(dp(26), dp(26)); lp.gravity = Gravity.CENTER;
        actionBtnRef.addView(icon, lp);
        actionBtnRef.setAlpha(1f);
    }
    void releaseRecorder(boolean stop) {
        if (recTick != null) uiHandler.removeCallbacks(recTick);
        if (recorder != null) {
            if (stop) try { recorder.stop(); } catch (Exception ignored) {}
            try { recorder.release(); } catch (Exception ignored) {}
            recorder = null;
        }
    }
    void cancelRecording() {
        vibrateRecordCancel();
        stopPlayback();
        releaseRecorder(false);
        recording = false; recLocked = false; recPaused = false; recPreview = false;
        if (recFile != null && recFile.exists()) recFile.delete();
        showRecordBar(false);
        toast("Gravação cancelada");
        refresh();
    }
    void finishRecording(boolean send) {
        if (!recording) return;
        long dur = recPreview ? recFinalDur : recElapsed();
        stopPlayback();
        if (recPaused && recorder != null) { try { recorder.resume(); } catch (Exception ignored) {} recPaused = false; }
        releaseRecorder(true);
        recording = false;
        boolean wasLocked = recLocked;
        recLocked = false; recPaused = false; recPreview = false;
        showRecordBar(false);
        if (!send || dur < 700 || recFile == null || !recFile.exists() || recFile.length() == 0) {
            if (recFile != null && recFile.exists()) recFile.delete();
            toast("Segure para gravar, solte para enviar");
            refresh();
            return;
        }
        JSONObject c = contact(recContactId);
        JSONObject reply = recReply;
        replyTarget = null; replyContactId = null;
        if (c != null) sendFileMessage(c, "voice", recFile, "audio.m4a", "audio/mp4", "", dur, peaksJson(recPeaks), reply);
        if (recFile.exists()) recFile.delete();
    }
    void lockRecording() {
        vibrateRecordLock();
        recLocked = true;
        if (recHintView != null) recHintView.setText("gravação travada");
        showRecordBar(true);
        toast("Gravação travada, mãos livres");
    }
    void pauseResumeRecording() {
        if (!recording || recorder == null || recPreview) return;
        try {
            if (recPaused) {
                recorder.resume();
                recPausedTotal += SystemClock.elapsedRealtime() - recPauseStarted;
                recPaused = false;
                if (recHintView != null) recHintView.setText("gravação travada");
            } else {
                recorder.pause();
                recPauseStarted = SystemClock.elapsedRealtime();
                recPaused = true;
                if (recHintView != null) recHintView.setText("pausado");
            }
            refreshRecordButtons();
        } catch (Exception e) { toast("Não foi possível pausar"); }
    }
    void stopToPreview() {
        if (!recording || recPreview) return;
        long dur = recElapsed();
        recFinalDur = dur;
        if (recPaused && recorder != null) { try { recorder.resume(); } catch (Exception ignored) {} }
        releaseRecorder(true);
        recPreview = true; recPaused = false;
        if (recHintView != null) recHintView.setText("ouça antes de enviar · " + formatDur(dur));
        if (recTimerView != null) recTimerView.setText(formatDur(dur));
        refreshRecordButtons();
        startRecTick();
    }
    void previewRecording() {
        if (recFile == null || !recFile.exists()) return;
        if ("preview".equals(playingId) && player != null) {
            if (player.isPlaying()) player.pause(); else player.start();
            return;
        }
        stopPlayback();
        try {
            player = new MediaPlayer();
            player.setDataSource(recFile.getAbsolutePath());
            player.setAudioStreamType(AudioManager.STREAM_MUSIC);
            player.prepare();
            if (Build.VERSION.SDK_INT >= 23) player.setPlaybackParams(player.getPlaybackParams().setSpeed(playbackSpeed));
            playingId = "preview";
            player.setOnCompletionListener(new MediaPlayer.OnCompletionListener() {
                public void onCompletion(MediaPlayer mp) { stopPlayback(); } });
            player.start();
            startPlayTick();
        } catch (Exception e) { stopPlayback(); toast("Não foi possível reproduzir a gravação"); }
    }
    void refreshRecordButtons() {
        if (recPauseBtnView == null) return;
        recPauseBtnView.removeAllViews();
        boolean play = recPreview || recPaused;
        ChatIcon icon = new ChatIcon(this, play ? "play" : "pause", FG);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(dp(23), dp(23));
        lp.gravity = Gravity.CENTER;
        recPauseBtnView.addView(icon, lp);
        recPauseBtnView.setContentDescription(recPreview ? "Ouvir gravação" : recPaused ? "Continuar gravação" : "Pausar gravação");
    }

    // ---------- figurinhas ----------
    // Cache do JSON de pacotes: com centenas de pacotes, reler e reparsear
    // a preferência a cada reconstrução do painel travava a abertura.
    String stickerPacksRawCache; JSONArray stickerPacksCache;
    JSONArray stickerPacks() {
        String raw = prefs.getString("stickerPacks", "[]");
        if (stickerPacksCache != null && raw.equals(stickerPacksRawCache)) return stickerPacksCache;
        try { stickerPacksCache = new JSONArray(raw); } catch (Exception e) { stickerPacksCache = new JSONArray(); }
        stickerPacksRawCache = raw;
        return stickerPacksCache;
    }
    // Cópia pra quem vai acrescentar pacote (não mutar o cache de leitura).
    JSONArray stickerPacksCopy() { try { return new JSONArray(stickerPacks().toString()); } catch (Exception e) { return new JSONArray(); } }
    void saveStickerPacks(JSONArray a) {
        String raw = a.toString();
        prefs.edit().putString("stickerPacks", raw).apply();
        stickerPacksRawCache = raw; stickerPacksCache = a;
        invalidateStickerLists();
    }
    JSONArray stringListPref(String key) { try { return new JSONArray(prefs.getString(key, "[]")); } catch (Exception e) { return new JSONArray(); } }
    boolean listContains(JSONArray a, String value) {
        for (int i = 0; i < a.length(); i++) if (value.equals(a.optString(i))) return true;
        return false;
    }
    String sha256File(File f) {
        try { MessageDigest md = MessageDigest.getInstance("SHA-256");
            InputStream in = new FileInputStream(f); byte[] buf = new byte[8192]; int n;
            while ((n = in.read(buf)) > 0) md.update(buf, 0, n);
            in.close();
            StringBuilder sb = new StringBuilder();
            for (byte b : md.digest()) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (Exception e) { return String.valueOf(System.currentTimeMillis()); }
    }
    boolean isFavoriteSticker(File f) {
        String hash = sha256File(f);
        JSONArray favs = stringListPref("favStickers");
        for (int i = 0; i < favs.length(); i++) if (favs.optString(i).contains(hash)) return true;
        return false;
    }
    void toggleFavoriteSticker(File source) {
        try {
            String hash = sha256File(source);
            File favDir = new File(stickerDir(), "favoritos"); if (!favDir.exists()) favDir.mkdirs();
            File dest = new File(favDir, hash + ".webp");
            JSONArray favs = stringListPref("favStickers");
            JSONArray out = new JSONArray(); boolean removed = false;
            for (int i = 0; i < favs.length(); i++) {
                if (favs.optString(i).contains(hash)) removed = true; else out.put(favs.optString(i));
            }
            if (removed) {
                prefs.edit().putString("favStickers", out.toString()).apply();
                toast("Removida dos favoritos");
            } else {
                if (!dest.exists()) copyFile(source, dest);
                dest.setLastModified(System.currentTimeMillis()); // data da favorita = agora
                out.put("favoritos/" + dest.getName());
                prefs.edit().putString("favStickers", out.toString()).apply();
                toast("Figurinha favoritada");
            }
            invalidateStickerList("fav"); invalidateStickerList("all");
            refresh();
        } catch (Exception e) { toast("Não foi possível favoritar"); }
    }
    void addRecentSticker(File f) {
        try {
            String hash = sha256File(f);
            File dir = new File(stickerDir(), "recentes"); if (!dir.exists()) dir.mkdirs();
            File dest = new File(dir, hash + ".webp");
            if (!dest.exists()) copyFile(f, dest);
            dest.setLastModified(System.currentTimeMillis()); // reusou: volta pro topo
            invalidateStickerList("recent");
            JSONArray recent = stringListPref("recentStickers");
            JSONArray out = new JSONArray();
            out.put("recentes/" + dest.getName());
            for (int i = 0; i < recent.length() && out.length() < 24; i++) {
                String v = recent.optString(i);
                if (!v.contains(hash)) out.put(v);
            }
            prefs.edit().putString("recentStickers", out.toString()).apply();
        } catch (Exception ignored) {}
    }
    Bitmap stickerBitmap(File f, int size) {
        // Cache por arquivo+versão+tamanho pedido: abrir a conversa de
        // novo não decodifica foto de fundo, foto da conversa e
        // figurinha estática outra vez na thread da tela.
        String key = f.getAbsolutePath() + "|" + f.lastModified() + "|" + f.length() + "|" + size;
        Bitmap cached = fileBitmapCache.get(key);
        if (cached != null) return cached;
        Bitmap b = decodeSampledBitmap(f, size);
        if (b != null) fileBitmapCache.put(key, b);
        return b;
    }
    // Decodifica já reduzido para perto do tamanho de exibição: o
    // resultado fica entre size e 2*size no maior lado. Antes o alvo
    // era 2*size, então figurinha 512x512 pedida em 256 decodificava
    // inteira (bitmap de ~1 MB para uma célula de 88dp) e o cache em
    // memória cabia só algumas dezenas, expulsando tudo a cada rolagem.
    Bitmap decodeSampledBitmap(File f, int size) {
        try {
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(f.getAbsolutePath(), opts);
            if (opts.outWidth <= 0 || opts.outHeight <= 0) return null;
            int sample = 1;
            while (Math.max(opts.outWidth, opts.outHeight) / (sample * 2) >= size) sample *= 2;
            BitmapFactory.Options o2 = new BitmapFactory.Options(); o2.inSampleSize = sample;
            return BitmapFactory.decodeFile(f.getAbsolutePath(), o2);
        } catch (Exception e) { return null; }
    }
    android.graphics.drawable.Drawable decodeStickerDrawable(File f) {
        if (Build.VERSION.SDK_INT < 28) return null;
        try {
            return android.graphics.ImageDecoder.decodeDrawable(
                android.graphics.ImageDecoder.createSource(f),
                new android.graphics.ImageDecoder.OnHeaderDecodedListener() {
                    public void onHeaderDecoded(android.graphics.ImageDecoder decoder,
                            android.graphics.ImageDecoder.ImageInfo info, android.graphics.ImageDecoder.Source source) {
                        decoder.setTargetSize(384, 384);
                    } });
        } catch (Exception ignored) { return null; }
    }
    void applyStickerDrawable(ImageView view, android.graphics.drawable.Drawable d) {
        view.setBackground(null);
        view.setImageDrawable(d);
        if (d instanceof android.graphics.drawable.AnimatedImageDrawable)
            ((android.graphics.drawable.AnimatedImageDrawable) d).start();
    }
    void setStickerImage(final ImageView view, final File f) {
        // Decodificar figurinha (animada inclusive) na thread da tela
        // travava abrir/voltar pra conversa com várias figurinhas.
        // Decodifica fora e entra no lugar; o token no tag evita uma
        // decodificação velha cair numa view já trocada. A imagem
        // estática entra primeiro (a figurinha aparece mesmo se a
        // animada falhar) e um plano B síncrono garante que nenhum
        // quadrado preto fique esperando a fila de decodificação.
        final String token = f.getAbsolutePath() + "|" + f.lastModified() + "|" + f.length();
        view.setTag(token);
        String cacheKey = f.getAbsolutePath() + "|" + f.lastModified() + "|" + f.length() + "|256";
        Bitmap cached = fileBitmapCache.get(cacheKey);
        if (cached != null) { view.setBackground(null); view.setImageBitmap(cached); }
        else if (view.getDrawable() == null) view.setBackground(round(CARD2, 18, LINE));
        stickerThumbPool.execute(new Runnable() { public void run() {
            final Bitmap b = stickerBitmap(f, 256);
            if (b != null) runOnUiThread(new Runnable() { public void run() {
                if (token.equals(view.getTag()) && view.getDrawable() == null) {
                    view.setBackground(null); view.setImageBitmap(b);
                }
            }});
            final android.graphics.drawable.Drawable d = decodeStickerDrawable(f);
            if (d != null) runOnUiThread(new Runnable() { public void run() {
                if (token.equals(view.getTag())) applyStickerDrawable(view, d);
            }});
        }});
        uiHandler.postDelayed(new Runnable() { public void run() {
            if (!token.equals(view.getTag()) || view.getDrawable() != null) return;
            android.graphics.drawable.Drawable d = decodeStickerDrawable(f);
            if (d != null) { applyStickerDrawable(view, d); return; }
            Bitmap b = stickerBitmap(f, 256);
            if (b != null) { view.setBackground(null); view.setImageBitmap(b); }
        }}, 1200);
    }
    // Miniaturas do painel: grade virtualizada (GridView recicla as
    // células), decodificação fora da thread da tela, primeiro quadro
    // estático das animadas (animação só na conversa) e cache em memória
    // com teto. Antes o painel criava até 240 ImageViews de uma vez e
    // decodificava cada figurinha animada na tela: era o travamento.
    LruCache<String, Bitmap> stickerThumbCache;
    final ExecutorService stickerThumbPool = new ThreadPoolExecutor(
        Math.max(3, Math.min(6, Runtime.getRuntime().availableProcessors() - 1)),
        Math.max(3, Math.min(6, Runtime.getRuntime().availableProcessors() - 1)),
        30, TimeUnit.SECONDS,
        new LinkedBlockingDeque<Runnable>() {
            // LIFO: a miniatura que acabou de entrar na tela decodifica
            // antes das que já saíram rolando (essas são descartadas).
            public boolean offer(Runnable r) { return super.offerFirst(r); }
        },
        new ThreadFactory() { public Thread newThread(Runnable r) {
            Thread t = new Thread(r, "konex-figurinhas");
            t.setPriority(Thread.NORM_PRIORITY + 1); return t;
        }});
    // Ícones dos pacotes na bandeja: fila própria, uma thread só e
    // prioridade baixa. Com centenas de pacotes, eles disputavam a
    // mesma fila das figurinhas visíveis da grade e atrasavam tudo.
    final ExecutorService stickerTrayPool = Executors.newSingleThreadExecutor(
        new ThreadFactory() { public Thread newThread(Runnable r) {
            Thread t = new Thread(r, "konex-figurinhas-bandeja");
            t.setPriority(Thread.MIN_PRIORITY + 1); return t;
        }});
    LruCache<String, Bitmap> stickerThumbCache() {
        if (stickerThumbCache == null) {
            int capKb = (int) Math.max(8 * 1024,
                Math.min(32 * 1024, Runtime.getRuntime().maxMemory() / 1024 / 8));
            stickerThumbCache = new LruCache<String, Bitmap>(capKb) {
                protected int sizeOf(String key, Bitmap b) { return Math.max(1, b.getByteCount() / 1024); }
            };
        }
        return stickerThumbCache;
    }
    // Cache persistente de miniaturas em disco: a primeira abertura
    // decodifica a figurinha original (512x512, animada inclusive) e
    // guarda uma miniatura pequena; nas próximas aberturas, mesmo
    // depois de fechar o aplicativo, só a miniatura é lida. As
    // figurinhas originais não são apagadas nem recomprimidas.
    File stickerThumbDiskFile(String key) {
        try {
            File dir = new File(getCacheDir(), "sticker-thumbs");
            if (!dir.exists()) dir.mkdirs();
            MessageDigest md = MessageDigest.getInstance("SHA-1");
            byte[] digest = md.digest(key.getBytes("UTF-8"));
            StringBuilder sb = new StringBuilder();
            for (byte b : digest) sb.append(String.format("%02x", b));
            return new File(dir, sb.toString() + ".webp");
        } catch (Exception e) { return null; }
    }
    final AtomicInteger stickerThumbWrites = new AtomicInteger();
    Bitmap loadOrMakeStickerThumb(File f, int bucket, String key) {
        File disk = stickerThumbDiskFile(key);
        if (disk != null && disk.length() > 0) {
            Bitmap b = BitmapFactory.decodeFile(disk.getAbsolutePath());
            if (b != null) return b;
            disk.delete(); // miniatura corrompida: refaz abaixo
        }
        Bitmap b = decodeSampledBitmap(f, bucket);
        if (b != null && disk != null) {
            try {
                File tmp = new File(disk.getParentFile(), disk.getName() + ".tmp");
                FileOutputStream out = new FileOutputStream(tmp);
                b.compress(Bitmap.CompressFormat.WEBP, 82, out);
                out.close();
                if (!tmp.renameTo(disk)) tmp.delete();
                // Poda ocasional do cache de miniaturas (nunca das
                // figurinhas): acima de ~6000 arquivos, apaga as
                // miniaturas mais antigas em lote pequeno.
                if (stickerThumbWrites.incrementAndGet() % 200 == 0) pruneStickerThumbDisk(disk.getParentFile());
            } catch (Exception ignored) {}
        }
        return b;
    }
    void pruneStickerThumbDisk(File dir) {
        try {
            File[] files = dir.listFiles();
            if (files == null || files.length <= 6000) return;
            Arrays.sort(files, new Comparator<File>() {
                public int compare(File a, File b) {
                    long da = a.lastModified(), db = b.lastModified();
                    return da < db ? -1 : da > db ? 1 : 0;
                }});
            for (int i = 0; i < files.length - 5000; i++) files[i].delete();
        } catch (Exception ignored) {}
    }
    String stickerThumbKey(File f, int bucket) {
        return f.getAbsolutePath() + "|" + f.lastModified() + "|" + f.length() + "|" + bucket;
    }
    void loadStickerThumb(final ImageView view, final File f, final int bucket) {
        loadStickerThumb(view, f, bucket, true);
    }
    void loadStickerThumb(final ImageView view, final File f, final int bucket, boolean visible) {
        final String key = stickerThumbKey(f, bucket);
        view.setTag(key);
        Bitmap cached = stickerThumbCache().get(key);
        if (cached != null) { view.setBackground(null); view.setImageBitmap(cached); return; }
        view.setImageBitmap(null);
        view.setBackground(round(CARD2, 14, LINE));
        (visible ? stickerThumbPool : stickerTrayPool).execute(new Runnable() { public void run() {
            if (visible && !key.equals(view.getTag())) return; // célula reciclada
            final Bitmap b = loadOrMakeStickerThumb(f, bucket, key);
            if (b == null) return;
            stickerThumbCache().put(key, b);
            runOnUiThread(new Runnable() { public void run() {
                if (key.equals(view.getTag())) { view.setBackground(null); view.setImageBitmap(b); }
            }});
        }});
    }
    // Pré-carrega as primeiras miniaturas da aba (as que aparecem ao
    // abrir o painel) assim que a lista fica pronta, sem esperar a
    // grade pedir uma a uma. Uma vez por aba até invalidar.
    final HashSet<String> stickerPreloadedTabs = new HashSet<String>();
    void preloadStickerThumbs(final String tab, ArrayList<File> files) {
        synchronized (stickerPreloadedTabs) {
            if (!stickerPreloadedTabs.add(tab)) return;
        }
        final int bucket = stickerGridBucket();
        final ArrayList<File> head = new ArrayList<File>(files.subList(0, Math.min(36, files.size())));
        stickerTrayPool.execute(new Runnable() { public void run() {
            for (final File f : head) {
                final String key = stickerThumbKey(f, bucket);
                if (stickerThumbCache().get(key) != null) continue;
                stickerThumbPool.execute(new Runnable() { public void run() {
                    Bitmap b = loadOrMakeStickerThumb(f, bucket, key);
                    if (b != null) stickerThumbCache().put(key, b);
                }});
            }
        }});
    }
    int stickerGridBucket() {
        // Tamanho real da célula (88dp) em pixels, com teto: decodificar
        // acima disso só gastava memória e tempo.
        return Math.max(128, Math.min(224, dp(88)));
    }
    boolean stickerConforming(File f) {
        try {
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(f.getAbsolutePath(), opts);
            boolean animated = false;
            InputStream in = new FileInputStream(f);
            byte[] head = new byte[4096]; int n = in.read(head); in.close();
            String header = new String(head, 0, Math.max(0, n), "ISO-8859-1");
            animated = header.contains("ANIM");
            return opts.outWidth == 512 && opts.outHeight == 512
                && f.length() <= (animated ? 512000 : 102400);
        } catch (Exception e) { return false; }
    }
    // Importação de figurinhas em streaming: o zip pode ter centenas de MB
    // (a pasta de figurinhas do WhatsApp), então nada de guardar entradas
    // em byte[] na memória. Cada .webp vai direto pro disco, em pacotes
    // de até 30, com progresso e cancelar. Se cancelar ou falhar, a área
    // de preparo é apagada e nenhum pacote entra pela metade.
    volatile boolean stickerImportCancelled;
    static class CountingInputStream extends FilterInputStream {
        long count;
        CountingInputStream(InputStream in) { super(in); }
        public int read() throws IOException { int r = super.read(); if (r >= 0) count++; return r; }
        public int read(byte[] b, int off, int len) throws IOException {
            int r = super.read(b, off, len); if (r > 0) count += r; return r;
        }
    }
    void deleteRecursive(File f) {
        if (f == null || !f.exists()) return;
        if (f.isDirectory()) { File[] kids = f.listFiles(); if (kids != null) for (File k : kids) deleteRecursive(k); }
        f.delete();
    }
    String stickerGroupName(String parent) {
        if (parent == null || parent.isEmpty()) return "Figurinhas importadas";
        String base = parent.substring(parent.lastIndexOf('/') + 1);
        return base.isEmpty() ? "Figurinhas importadas" : base;
    }
    void importStickerZip(final Uri uri) {
        stickerImportCancelled = false;
        final long totalBytes = querySize(uri);
        final TextView[] statusHolder = new TextView[1];
        final ProgressBar[] barHolder = new ProgressBar[1];
        final AlertDialog[] dialogHolder = new AlertDialog[1];
        runOnUiThread(new Runnable() { public void run() {
            LinearLayout body = new LinearLayout(MainActivity.this); body.setOrientation(LinearLayout.VERTICAL);
            TextView status = text("Lendo o pacote sem carregar todo o conteúdo na memória…", 15, MUT, false);
            body.addView(status); statusHolder[0] = status;
            ProgressBar bar = new ProgressBar(MainActivity.this, null, android.R.attr.progressBarStyleHorizontal);
            bar.setMax(1000); bar.setProgress(0);
            bar.setIndeterminate(totalBytes <= 0);
            LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(-1, dp(10));
            barLp.setMargins(0, dp(14), 0, dp(6)); bar.setLayoutParams(barLp);
            body.addView(bar); barHolder[0] = bar;
            body.addView(text("Pacotes grandes podem levar algum tempo. É possível cancelar: nenhum item será importado parcialmente.", 13, MUT, false));
            final AlertDialog d = houseDialog("Importando figurinhas", body);
            d.setCancelable(false);
            Button cancel = button("Cancelar importação", false);
            cancel.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
                stickerImportCancelled = true;
                if (statusHolder[0] != null) statusHolder[0].setText("Cancelando e removendo os dados já lidos…");
            }});
            body.addView(cancel);
            dialogHolder[0] = d;
            d.show();
        }});
        pool.execute(new Runnable() { public void run() {
            final long startedAt = System.currentTimeMillis();
            File staging = new File(stickerDir(), "import-" + startedAt);
            String failure = null;
            int imported = 0, conforming = 0, skipped = 0, packCount = 0;
            try {
                // Limpa preparos órfãos de uma importação que morreu no meio.
                File[] leftovers = stickerDir().listFiles();
                if (leftovers != null) for (File f : leftovers)
                    if (f.isDirectory() && f.getName().startsWith("import-")) deleteRecursive(f);
                staging.mkdirs();
                // Grupo = pasta dentro do zip; cada grupo vira pacotes de 30.
                LinkedHashMap<String, ArrayList<ArrayList<String>>> groups =
                    new LinkedHashMap<String, ArrayList<ArrayList<String>>>();
                LinkedHashMap<String, String> groupTray = new LinkedHashMap<String, String>();
                HashMap<String, ArrayDeque<String>> byBasename = new HashMap<String, ArrayDeque<String>>();
                byte[] contents = null;
                long extracted = 0, lastUi = 0;
                final long usableAtStart = stickerDir().getUsableSpace();
                int sequence = 0;
                InputStream raw = getContentResolver().openInputStream(uri);
                if (raw == null) throw new IOException("sem leitura do arquivo");
                CountingInputStream counting = new CountingInputStream(new BufferedInputStream(raw, 65536));
                ZipInputStream zip = new ZipInputStream(counting);
                byte[] buf = new byte[65536];
                ZipEntry entry;
                while ((entry = zip.getNextEntry()) != null) {
                    if (stickerImportCancelled) break;
                    if (entry.isDirectory()) continue;
                    String path = entry.getName().replace('\\', '/');
                    String base = path.substring(path.lastIndexOf('/') + 1);
                    String parent = path.contains("/") ? path.substring(0, path.lastIndexOf('/')) : "";
                    String lower = base.toLowerCase(Locale.getDefault());
                    if ("contents.json".equals(lower) && contents == null) {
                        ByteArrayOutputStream out = new ByteArrayOutputStream(); int n;
                        while ((n = zip.read(buf)) > 0) {
                            if (out.size() + n <= 4 * 1024 * 1024) out.write(buf, 0, n);
                            if (stickerImportCancelled) break;
                        }
                        if (out.size() <= 4 * 1024 * 1024) contents = out.toByteArray();
                        continue;
                    }
                    boolean isWebp = lower.endsWith(".webp");
                    boolean isTrayPng = lower.endsWith(".png") && !groupTray.containsKey(parent);
                    if (!isWebp && !isTrayPng) continue; // getNextEntry pula o resto
                    String safe = base.replaceAll("[^A-Za-z0-9._-]", "_");
                    String storedName = String.format(Locale.getDefault(), "%05d-%s", sequence++, safe);
                    File dest = new File(staging, storedName);
                    long fileBytes = 0; boolean tooBig = false;
                    OutputStream out = new BufferedOutputStream(new FileOutputStream(dest), 65536);
                    int n;
                    while ((n = zip.read(buf)) > 0) {
                        fileBytes += n; extracted += n;
                        if (fileBytes > 16L * 1024 * 1024) { tooBig = true; continue; }
                        out.write(buf, 0, n);
                        if (stickerImportCancelled) break;
                    }
                    out.close();
                    // Data original da figurinha dentro do zip: é por ela
                    // que o painel ordena (mais novas em cima).
                    if (entry.getTime() > 0) dest.setLastModified(entry.getTime());
                    if (stickerImportCancelled) break;
                    if (tooBig || fileBytes == 0) { dest.delete(); skipped++; continue; }
                    if (usableAtStart > 0 && extracted > usableAtStart - 64L * 1024 * 1024) {
                        failure = "Espaço livre insuficiente no aparelho para concluir a importação. Nada foi importado.";
                        break;
                    }
                    if (isTrayPng) { groupTray.put(parent, storedName); continue; }
                    ArrayList<ArrayList<String>> chunks = groups.get(parent);
                    if (chunks == null) { chunks = new ArrayList<ArrayList<String>>(); groups.put(parent, chunks); }
                    if (chunks.isEmpty() || chunks.get(chunks.size() - 1).size() >= 30)
                        chunks.add(new ArrayList<String>());
                    chunks.get(chunks.size() - 1).add(storedName);
                    ArrayDeque<String> queue = byBasename.get(lower);
                    if (queue == null) { queue = new ArrayDeque<String>(); byBasename.put(lower, queue); }
                    queue.add(storedName);
                    imported++;
                    if (stickerConforming(dest)) conforming++;
                    long now = System.currentTimeMillis();
                    if (now - lastUi > 250) {
                        lastUi = now;
                        final int done = imported;
                        final long readBytes = counting.count;
                        runOnUiThread(new Runnable() { public void run() {
                            if (statusHolder[0] != null) statusHolder[0].setText(
                                done + " figurinhas lidas · " + (readBytes / (1024 * 1024)) + " MB"
                                + (totalBytes > 0 ? " de " + (totalBytes / (1024 * 1024)) + " MB" : "") + " do pacote");
                            if (barHolder[0] != null && totalBytes > 0)
                                barHolder[0].setProgress((int) Math.min(1000, readBytes * 1000 / totalBytes));
                        }});
                    }
                }
                zip.close(); raw.close();
                if (stickerImportCancelled) {
                    deleteRecursive(staging);
                    finishStickerImport(dialogHolder, "Importação cancelada. Nenhum item foi importado parcialmente.");
                    return;
                }
                if (failure != null) {
                    deleteRecursive(staging);
                    finishStickerImport(dialogHolder, failure);
                    return;
                }
                if (imported == 0) {
                    deleteRecursive(staging);
                    finishStickerImport(dialogHolder, "Nenhuma figurinha .webp neste pacote");
                    return;
                }
                // Monta os pacotes: contents.json manda nos nomes/ordem quando
                // existe; o resto entra pelos grupos de pasta, sempre de 30 em 30.
                JSONArray newPacks = new JSONArray();
                HashSet<String> used = new HashSet<String>();
                int packSeq = 0;
                if (contents != null) {
                    try {
                        JSONObject root = new JSONObject(new String(contents, "UTF-8"));
                        JSONArray metaPacks = root.optJSONArray("sticker_packs");
                        ArrayList<JSONObject> metas = new ArrayList<JSONObject>();
                        if (metaPacks != null) for (int i = 0; i < metaPacks.length(); i++) {
                            JSONObject mp = metaPacks.optJSONObject(i); if (mp != null) metas.add(mp);
                        } else metas.add(root);
                        for (JSONObject meta : metas) {
                            ArrayList<String> ordered = new ArrayList<String>();
                            JSONArray stickers = meta.optJSONArray("stickers");
                            if (stickers != null) for (int i = 0; i < stickers.length(); i++) {
                                JSONObject st = stickers.optJSONObject(i);
                                if (st == null) continue;
                                String file = st.optString("image_file");
                                String key = file.substring(file.lastIndexOf('/') + 1).toLowerCase(Locale.getDefault());
                                ArrayDeque<String> queue = byBasename.get(key);
                                if (queue != null && !queue.isEmpty()) {
                                    String stored = queue.poll();
                                    ordered.add(stored); used.add(stored);
                                }
                            }
                            if (ordered.isEmpty()) continue;
                            String trayStored = "";
                            String trayFile = meta.optString("tray_image_file", "");
                            if (!trayFile.isEmpty()) {
                                String trayBase = trayFile.substring(trayFile.lastIndexOf('/') + 1);
                                File trayDest = new File(staging, trayBase.replaceAll("[^A-Za-z0-9._-]", "_"));
                                // o tray pode ter sido guardado com prefixo de sequência
                                for (String candidate : groupTray.values()) {
                                    if (candidate.endsWith("-" + trayBase.replaceAll("[^A-Za-z0-9._-]", "_"))) trayStored = candidate;
                                }
                                if (trayStored.isEmpty() && trayDest.exists()) trayStored = trayDest.getName();
                            }
                            packSeq = addStickerPacks(newPacks, staging, startedAt, packSeq,
                                meta.optString("name", "Pacote importado"), meta.optString("publisher", ""),
                                trayStored, ordered);
                        }
                    } catch (Exception ignored) { /* contents inválido: cai pros grupos */ }
                }
                for (Map.Entry<String, ArrayList<ArrayList<String>>> group : groups.entrySet()) {
                    ArrayList<String> rest = new ArrayList<String>();
                    for (ArrayList<String> chunk : group.getValue())
                        for (String stored : chunk) if (!used.contains(stored)) rest.add(stored);
                    if (rest.isEmpty()) continue;
                    String trayStored = groupTray.containsKey(group.getKey()) ? groupTray.get(group.getKey()) : "";
                    packSeq = addStickerPacks(newPacks, staging, startedAt, packSeq,
                        stickerGroupName(group.getKey()), "", trayStored, rest);
                }
                packCount = newPacks.length();
                if (packCount == 0) {
                    deleteRecursive(staging);
                    finishStickerImport(dialogHolder, "Nenhuma figurinha .webp neste pacote");
                    return;
                }
                JSONArray all = stickerPacksCopy();
                for (int i = 0; i < newPacks.length(); i++) all.put(newPacks.optJSONObject(i));
                saveStickerPacks(all);
                deleteRecursive(staging); // sobras não referenciadas (tray duplicado etc.)
                stickerTab = newPacks.optJSONObject(0).optString("id");
                stickerPanelOpen = true;
                finishStickerImport(dialogHolder,
                    imported + " figurinhas em " + packCount + (packCount == 1 ? " pacote" : " pacotes de até 30")
                    + ", " + conforming + " no padrão WhatsApp 512×512"
                    + (skipped > 0 ? " · " + skipped + " ignoradas (grandes demais ou vazias)" : ""));
                refresh();
            } catch (Throwable e) {
                deleteRecursive(staging);
                finishStickerImport(dialogHolder, "Não foi possível importar o pacote. Nenhum item foi importado parcialmente.");
            }
        }});
    }
    // Move os arquivos de um grupo pra pastas finais pack-*, de 30 em 30,
    // e registra cada bloco como um pacote. Devolve o próximo número livre.
    int addStickerPacks(JSONArray newPacks, File staging, long startedAt, int packSeq,
                        String name, String publisher, String trayStored, ArrayList<String> ordered) throws Exception {
        int chunks = (ordered.size() + 29) / 30;
        for (int chunk = 0; chunk < chunks; chunk++) {
            String packId = "pack-" + startedAt + "-" + (packSeq++);
            File dir = new File(stickerDir(), packId); dir.mkdirs();
            JSONArray files = new JSONArray();
            int from = chunk * 30, to = Math.min(ordered.size(), from + 30);
            for (int i = from; i < to; i++) {
                String stored = ordered.get(i);
                File src = new File(staging, stored);
                File dest = new File(dir, stored);
                if (!src.renameTo(dest)) { copyFile(src, dest); src.delete(); }
                files.put(stored);
            }
            String trayName = "";
            if (trayStored != null && !trayStored.isEmpty()) {
                File traySrc = new File(staging, trayStored);
                File trayDest = new File(dir, trayStored);
                if (traySrc.exists()) {
                    if (!traySrc.renameTo(trayDest)) { copyFile(traySrc, trayDest); traySrc.delete(); }
                    trayName = trayStored;
                } else if (trayDest.exists()) trayName = trayStored;
            }
            if (trayName.isEmpty() && files.length() > 0) trayName = files.optString(0);
            JSONObject pack = new JSONObject();
            pack.put("id", packId);
            pack.put("name", chunks > 1 ? name + " · parte " + (chunk + 1) : name);
            pack.put("publisher", publisher);
            pack.put("tray", trayName); pack.put("stickers", files);
            newPacks.put(pack);
        }
        return packSeq;
    }
    void finishStickerImport(final AlertDialog[] dialogHolder, final String message) {
        runOnUiThread(new Runnable() { public void run() {
            if (dialogHolder[0] != null) dialogHolder[0].dismiss();
        }});
        toast(message);
    }
    void importStickerFiles(final ArrayList<Uri> inputUris) {
        final ArrayList<Uri> uris = inputUris.size() > 30
            ? new ArrayList<Uri>(inputUris.subList(0, 30)) : inputUris;
        pool.execute(new Runnable() { public void run() {
            try {
                String packId = "pack-" + System.currentTimeMillis();
                File dir = new File(stickerDir(), packId); dir.mkdirs();
                JSONArray files = new JSONArray(); int conforming = 0;
                int index = 1;
                for (Uri uri : uris) {
                    String name = queryName(uri);
                    File dest = new File(dir, String.format(Locale.getDefault(), "%02d.webp", index++));
                    if (name != null && name.toLowerCase(Locale.getDefault()).endsWith(".webp")) {
                        InputStream in = getContentResolver().openInputStream(uri);
                        OutputStream out = new FileOutputStream(dest);
                        byte[] buf = new byte[8192]; int n;
                        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                        in.close(); out.close();
                    } else {
                        Bitmap bitmap = null;
                        InputStream boundsIn = getContentResolver().openInputStream(uri);
                        BitmapFactory.Options bounds = new BitmapFactory.Options();
                        bounds.inJustDecodeBounds = true;
                        BitmapFactory.decodeStream(boundsIn, null, bounds);
                        if (boundsIn != null) boundsIn.close();
                        int sample = 1;
                        while (Math.max(bounds.outWidth, bounds.outHeight) / sample > 1024) sample *= 2;
                        InputStream in = getContentResolver().openInputStream(uri);
                        BitmapFactory.Options decodeOpts = new BitmapFactory.Options();
                        decodeOpts.inSampleSize = sample;
                        bitmap = BitmapFactory.decodeStream(in, null, decodeOpts);
                        if (in != null) in.close();
                        if (bitmap == null) continue;
                        Bitmap canvas = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888);
                        Canvas cv = new Canvas(canvas);
                        float scale = Math.min(480f / bitmap.getWidth(), 480f / bitmap.getHeight());
                        int w = Math.round(bitmap.getWidth() * scale), h = Math.round(bitmap.getHeight() * scale);
                        Bitmap scaled = Bitmap.createScaledBitmap(bitmap, w, h, true);
                        cv.drawBitmap(scaled, (512 - w) / 2f, (512 - h) / 2f, null);
                        int quality = 90; ByteArrayOutputStream out = new ByteArrayOutputStream();
                        do { out.reset();
                            canvas.compress(Build.VERSION.SDK_INT >= 30
                                ? Bitmap.CompressFormat.WEBP_LOSSY : Bitmap.CompressFormat.WEBP, quality, out);
                            quality -= 12;
                        } while (out.size() > 102400 && quality >= 30);
                        FileOutputStream fos = new FileOutputStream(dest);
                        fos.write(out.toByteArray()); fos.close();
                    }
                    if (dest.exists() && dest.length() > 0) {
                        long modified = queryLastModified(uri);
                        if (modified > 0) dest.setLastModified(modified);
                        files.put(dest.getName());
                        if (stickerConforming(dest)) conforming++;
                    }
                }
                if (files.length() == 0) { toast("Nenhuma figurinha válida"); return; }
                JSONObject pack = new JSONObject();
                pack.put("id", packId); pack.put("name", "Importadas"); pack.put("publisher", "");
                pack.put("tray", files.optString(0)); pack.put("stickers", files);
                JSONArray all = stickerPacksCopy(); all.put(pack); saveStickerPacks(all);
                stickerTab = packId; stickerPanelOpen = true;
                toast(files.length() + " figurinhas importadas, " + conforming + " no padrão WhatsApp 512×512");
                refresh();
            } catch (Exception e) { toast("Não foi possível importar as figurinhas"); }
        }});
    }
    String queryName(Uri uri) {
        try {
            android.database.Cursor cursor = getContentResolver().query(uri, null, null, null, null);
            if (cursor != null) {
                int idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (idx >= 0 && cursor.moveToFirst()) { String name = cursor.getString(idx); cursor.close(); return name; }
                cursor.close();
            }
        } catch (Exception ignored) {}
        return null;
    }
    long queryLastModified(Uri uri) {
        try {
            android.database.Cursor cursor = getContentResolver().query(uri, null, null, null, null);
            if (cursor != null) {
                int idx = cursor.getColumnIndex("last_modified");
                if (idx >= 0 && cursor.moveToFirst() && !cursor.isNull(idx)) {
                    long v = cursor.getLong(idx); cursor.close(); return v;
                }
                cursor.close();
            }
        } catch (Exception ignored) {}
        return -1;
    }
    long querySize(Uri uri) {
        try {
            android.database.Cursor cursor = getContentResolver().query(uri, null, null, null, null);
            if (cursor != null) {
                int idx = cursor.getColumnIndex(OpenableColumns.SIZE);
                if (idx >= 0 && cursor.moveToFirst()) { long size = cursor.getLong(idx); cursor.close(); return size; }
                cursor.close();
            }
        } catch (Exception ignored) {}
        return -1;
    }
    // Lista de figurinhas da aba, ordenada pela data da figurinha
    // (lastModified; na importação do zip vale a data guardada no zip):
    // mais novas em cima, mais antigas embaixo. Montar a lista lê o disco
    // (milhares de arquivos), então roda fora da tela e fica em cache por
    // aba até importar/favoritar/reusar invalidar.
    final HashMap<String, ArrayList<File>> stickerListCache = new HashMap<String, ArrayList<File>>();
    final HashSet<String> stickerListLoading = new HashSet<String>();
    void invalidateStickerList(String tab) {
        synchronized (stickerListCache) { stickerListCache.remove(tab); }
        synchronized (stickerPreloadedTabs) { stickerPreloadedTabs.remove(tab); }
    }
    void invalidateStickerLists() {
        synchronized (stickerListCache) { stickerListCache.clear(); }
        synchronized (stickerPreloadedTabs) { stickerPreloadedTabs.clear(); }
    }
    // null = ainda carregando (o painel mostra o aviso e se reconstrói).
    ArrayList<File> stickerFilesForTabCached() {
        final String tab = stickerTab;
        synchronized (stickerListCache) {
            ArrayList<File> hit = stickerListCache.get(tab);
            if (hit != null) { preloadStickerThumbs(tab, hit); return hit; }
            if (stickerListLoading.contains(tab)) return null;
            stickerListLoading.add(tab);
        }
        startStickerListLoad(tab);
        return null;
    }
    void startStickerListLoad(final String tab) {
        pool.execute(new Runnable() { public void run() {
            final ArrayList<File> built = stickerFilesForTab(tab);
            preloadStickerThumbs(tab, built);
            runOnUiThread(new Runnable() { public void run() {
                synchronized (stickerListCache) {
                    stickerListLoading.remove(tab);
                    stickerListCache.put(tab, built);
                }
                if (stickerPanelOpen && tab.equals(stickerTab) && "chat".equals(screen)) refresh();
            }});
        }});
    }
    // Ao entrar na conversa, monta a lista da aba atual e pré-carrega
    // as primeiras miniaturas em segundo plano: quando o painel abre,
    // já está pronto em vez de começar do zero no toque.
    void warmStickerPanel() {
        final String tab = stickerTab;
        synchronized (stickerListCache) {
            ArrayList<File> hit = stickerListCache.get(tab);
            if (hit != null) { preloadStickerThumbs(tab, hit); return; }
            if (stickerListLoading.contains(tab)) return;
            stickerListLoading.add(tab);
        }
        startStickerListLoad(tab);
    }
    ArrayList<File> stickerFilesForTab(String tab) {
        ArrayList<File> out = new ArrayList<File>();
        if ("all".equals(tab)) {
            // Todas: todos os pacotes mais as favoritas salvas de conversas
            // que não estão em pacote, tudo junto ordenado pela data.
            HashSet<String> seen = new HashSet<String>();
            JSONArray packs = stickerPacks();
            for (int i = 0; i < packs.length(); i++) {
                JSONObject pack = packs.optJSONObject(i); if (pack == null) continue;
                JSONArray files = pack.optJSONArray("stickers");
                if (files == null) continue;
                for (int j = 0; j < files.length(); j++) {
                    File f = new File(new File(stickerDir(), pack.optString("id")), files.optString(j));
                    if (f.exists() && seen.add(f.getAbsolutePath())) out.add(f);
                }
            }
            JSONArray favs = stringListPref("favStickers");
            for (int i = 0; i < favs.length(); i++) {
                File f = new File(stickerDir(), favs.optString(i));
                if (f.exists() && seen.add(f.getAbsolutePath())) out.add(f);
            }
        } else if ("fav".equals(tab) || "recent".equals(tab)) {
            JSONArray list = stringListPref("fav".equals(tab) ? "favStickers" : "recentStickers");
            for (int i = 0; i < list.length(); i++) {
                File f = new File(stickerDir(), list.optString(i));
                if (f.exists()) out.add(f);
            }
        } else {
            JSONArray packs = stickerPacks();
            for (int i = 0; i < packs.length(); i++) {
                JSONObject pack = packs.optJSONObject(i);
                if (pack != null && tab.equals(pack.optString("id"))) {
                    JSONArray files = pack.optJSONArray("stickers");
                    if (files != null) for (int j = 0; j < files.length(); j++) {
                        File f = new File(new File(stickerDir(), pack.optString("id")), files.optString(j));
                        if (f.exists()) out.add(f);
                    }
                }
            }
        }
        // Mais novas em cima, mais antigas embaixo. A data é lida uma vez
        // por arquivo (comparador chamando lastModified travaria a ordem).
        final HashMap<String, Long> dates = new HashMap<String, Long>();
        for (File f : out) dates.put(f.getAbsolutePath(), f.lastModified());
        Collections.sort(out, new Comparator<File>() {
            public int compare(File a, File b) {
                long da = dates.get(a.getAbsolutePath()), db = dates.get(b.getAbsolutePath());
                if (da != db) return da > db ? -1 : 1;
                int byName = b.getName().compareTo(a.getName());
                if (byName != 0) return byName;
                return b.getAbsolutePath().compareTo(a.getAbsolutePath());
            }
        });
        return out;
    }

    // ---------- mídia: escolher, prévia com legenda, ver e salvar ----------
    void pickMedia(String type) {
        Intent i = new Intent(Intent.ACTION_GET_CONTENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        if ("photo".equals(type)) { i.setType("image/*"); startActivityForResult(i, 51); }
        else if ("video".equals(type)) { i.setType("video/*"); startActivityForResult(i, 52); }
        else { i.setType("*/*"); startActivityForResult(i, 53); }
    }
    void pickStickers() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        i.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"image/webp", "image/png", "image/jpeg", "application/zip", "application/octet-stream"});
        startActivityForResult(i, 54);
    }
    void preparePendingMedia(final String contactId, final String type, final Uri uri) {
        pool.execute(new Runnable() { public void run() {
            try {
                String name = queryName(uri);
                String mime = getContentResolver().getType(uri);
                if (name == null) name = type + "." + extOf(null, mime, type);
                File temp = new File(getCacheDir(), "pendente-" + System.currentTimeMillis() + "." + extOf(name, mime, type));
                InputStream in = getContentResolver().openInputStream(uri);
                OutputStream out = new FileOutputStream(temp);
                byte[] buf = new byte[65536]; int n; long total = 0;
                while ((n = in.read(buf)) > 0) { out.write(buf, 0, n); total += n;
                    if (total > 100L * 1024 * 1024) { in.close(); out.close(); temp.delete();
                        toast("Arquivos acima de 100 MB não são suportados neste protótipo"); return; } }
                in.close(); out.close();
                long dur = 0;
                if ("video".equals(type)) {
                    try { MediaMetadataRetriever r = new MediaMetadataRetriever();
                        r.setDataSource(temp.getAbsolutePath());
                        dur = Long.parseLong(r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION));
                        r.release(); } catch (Exception ignored) {}
                }
                pendingFile = temp; pendingType = type; pendingName = name; pendingMime = mime;
                pendingSize = total; pendingDur = dur; pendingContactId = contactId; pendingReply = replyTarget;
                runOnUiThread(new Runnable() { public void run() { showMediaPreview(); } });
            } catch (Exception e) { toast("Não foi possível ler o arquivo"); }
        }});
    }
    final Map<String, Bitmap> thumbCache = new HashMap<String, Bitmap>();
    Bitmap videoThumb(File f) {
        Bitmap cached = thumbCache.get(f.getAbsolutePath());
        if (cached != null) return cached;
        try { MediaMetadataRetriever r = new MediaMetadataRetriever();
            r.setDataSource(f.getAbsolutePath());
            Bitmap b = r.getFrameAtTime(0);
            r.release();
            if (b != null) { if (thumbCache.size() > 24) thumbCache.clear(); thumbCache.put(f.getAbsolutePath(), b); }
            return b;
        } catch (Exception e) { return null; }
    }
    void showMediaPreview() {
        if (pendingFile == null) return;
        screen = "preview";
        LinearLayout root = new LinearLayout(this); root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG); root.setPadding(dp(16), dp(14), dp(16), dp(16));
        LinearLayout top = new LinearLayout(this); top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        FrameLayout backBtn = new FrameLayout(this); backBtn.setContentDescription("Voltar");
        backBtn.setBackground(round(CARD2, 999, LINE));
        ChatIcon backIcon = new ChatIcon(this, "back", FG);
        FrameLayout.LayoutParams biLp = new FrameLayout.LayoutParams(dp(24), dp(24)); biLp.gravity = Gravity.CENTER;
        backBtn.addView(backIcon, biLp);
        backBtn.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
            JSONObject c = contact(pendingContactId);
            if (pendingFile != null && pendingFile.exists()) pendingFile.delete();
            pendingFile = null;
            if (c != null) showChat(c, false); else showHome();
        }});
        top.addView(backBtn, new LinearLayout.LayoutParams(dp(44), dp(44)));
        TextView title = text("photo".equals(pendingType) ? "Enviar foto" : "video".equals(pendingType) ? "Enviar vídeo" : "Enviar documento", 20, FG, true);
        title.setPadding(dp(12), 0, 0, 0); top.addView(title);
        root.addView(top);
        FrameLayout preview = new FrameLayout(this);
        preview.setBackground(round(CARD, 24, LINE));
        LinearLayout.LayoutParams previewLp = new LinearLayout.LayoutParams(-1, 0, 1);
        previewLp.setMargins(0, dp(14), 0, dp(12));
        if ("photo".equals(pendingType) || "video".equals(pendingType)) {
            ImageView image = new ImageView(this);
            image.setScaleType(ImageView.ScaleType.FIT_CENTER);
            Bitmap bitmap = "photo".equals(pendingType) ? stickerBitmap(pendingFile, 900) : videoThumb(pendingFile);
            if (bitmap != null) image.setImageBitmap(bitmap);
            preview.addView(image, new FrameLayout.LayoutParams(-1, -1));
            if ("video".equals(pendingType)) {
                FrameLayout playWrap = new FrameLayout(this);
                playWrap.setBackground(round(0xAA101012, 999, 0));
                ChatIcon play = new ChatIcon(this, "play", FG);
                FrameLayout.LayoutParams playLp = new FrameLayout.LayoutParams(dp(34), dp(34)); playLp.gravity = Gravity.CENTER;
                playWrap.addView(play, playLp);
                FrameLayout.LayoutParams wrapLp = new FrameLayout.LayoutParams(dp(72), dp(72)); wrapLp.gravity = Gravity.CENTER;
                preview.addView(playWrap, wrapLp);
                TextView dur = text(formatDur(pendingDur), 13, FG, true);
                dur.setBackground(round(0xAA101012, 10, 0)); dur.setPadding(dp(8), dp(3), dp(8), dp(3));
                FrameLayout.LayoutParams durLp = new FrameLayout.LayoutParams(-2, -2);
                durLp.gravity = Gravity.BOTTOM | Gravity.RIGHT; durLp.setMargins(0, 0, dp(12), dp(12));
                preview.addView(dur, durLp);
            }
        } else {
            LinearLayout docCol = new LinearLayout(this); docCol.setOrientation(LinearLayout.VERTICAL);
            docCol.setGravity(Gravity.CENTER);
            ChatIcon doc = new ChatIcon(this, "doc", FG);
            docCol.addView(doc, new LinearLayout.LayoutParams(dp(72), dp(72)));
            TextView name = text(pendingName, 17, FG, true); name.setGravity(Gravity.CENTER); docCol.addView(name);
            TextView size = text(formatSize(pendingSize), 14, MUT, false); size.setGravity(Gravity.CENTER); docCol.addView(size);
            FrameLayout.LayoutParams docLp = new FrameLayout.LayoutParams(-1, -1); docLp.gravity = Gravity.CENTER;
            preview.addView(docCol, docLp);
        }
        root.addView(preview, previewLp);
        TextView info = text(pendingName + " · " + formatSize(pendingSize) +
            ("video".equals(pendingType) ? " · " + formatDur(pendingDur) : ""), 13, MUT, false);
        info.setSingleLine(true); info.setEllipsize(TextUtils.TruncateAt.END);
        root.addView(info);
        final EditText caption = input("Adicionar legenda");
        caption.setMaxLines(3);
        root.addView(caption);
        Button send = button("Enviar", true);
        send.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
            JSONObject c = contact(pendingContactId);
            if (c == null || pendingFile == null) return;
            File file = pendingFile; String type = pendingType, name = pendingName, mime = pendingMime;
            long dur = pendingDur; JSONObject reply = pendingReply;
            pendingFile = null; replyTarget = null; replyContactId = null;
            showChat(c, true);
            sendFileMessage(c, type, file, name, mime, caption.getText().toString().trim(), dur, null, reply);
            if (file.exists()) file.delete();
        }});
        root.addView(send);
        setContentView(root);
    }
    Uri mediaUri(JSONObject m) {
        return Uri.parse("content://com.christian.papodireto.media/" + messageFile(m).getName());
    }
    void openMedia(JSONObject c, JSONObject m) {
        updateMediaTransferStates(c.optString("id"));
        File file = messageFile(m);
        if (!file.exists()) { toast("Arquivo ainda não chegou neste aparelho"); return; }
        String type = m.optString("type");
        LinearLayout body = new LinearLayout(this); body.setOrientation(LinearLayout.VERTICAL);
        if ("photo".equals(type) || "sticker".equals(type)) {
            ImageView image = new ImageView(this);
            image.setScaleType(ImageView.ScaleType.FIT_CENTER);
            if ("sticker".equals(type)) setStickerImage(image, file);
            else { Bitmap b = stickerBitmap(file, 1000); if (b != null) image.setImageBitmap(b); }
            body.addView(image, new LinearLayout.LayoutParams(-1, dp(380)));
        } else if ("video".equals(type)) {
            final VideoView video = new VideoView(this);
            video.setVideoPath(file.getAbsolutePath());
            MediaController controller = new MediaController(this);
            controller.setAnchorView(video);
            video.setMediaController(controller);
            body.addView(video, new LinearLayout.LayoutParams(-1, dp(320)));
            video.setOnPreparedListener(new MediaPlayer.OnPreparedListener() {
                public void onPrepared(MediaPlayer mp) { video.start(); } });
        } else {
            body.addView(text(m.optString("fileName"), 17, FG, true));
            body.addView(text(formatSize(m.optLong("size")) + (m.optString("mime").isEmpty() ? "" : " · " + m.optString("mime")), 14, MUT, false));
        }
        if (!m.optString("text").isEmpty()) body.addView(text(m.optString("text"), 15, FG, false));
        final AlertDialog d = houseDialog("photo".equals(type) ? "Foto" : "video".equals(type) ? "Vídeo"
            : "sticker".equals(type) ? "Figurinha" : "Documento", body);
        Button open = button("Abrir em outro aplicativo", false);
        open.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
            try { Intent i = new Intent(Intent.ACTION_VIEW);
                i.setDataAndType(mediaUri(m), m.optString("mime").isEmpty() ? "*/*" : m.optString("mime"));
                i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                startActivity(i);
            } catch (Exception e) { toast("Nenhum aplicativo abriu este arquivo"); }
        }});
        body.addView(open);
        Button save = button("Salvar em Downloads", false);
        save.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { saveToDownloads(m); } });
        body.addView(save);
        Button share = button("Compartilhar", false);
        share.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
            try { Intent i = new Intent(Intent.ACTION_SEND);
                i.setType(m.optString("mime").isEmpty() ? "*/*" : m.optString("mime"));
                i.putExtra(Intent.EXTRA_STREAM, mediaUri(m));
                i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                startActivity(Intent.createChooser(i, "Compartilhar"));
            } catch (Exception e) { toast("Não foi possível compartilhar"); }
        }});
        body.addView(share);
        Button close = button("Fechar", true);
        close.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { d.dismiss(); } });
        body.addView(close);
        d.show();
    }
    void saveToDownloads(final JSONObject m) {
        pool.execute(new Runnable() { public void run() {
            try {
                File source = messageFile(m);
                String name = new File(m.optString("fileName", source.getName())).getName();
                if (Build.VERSION.SDK_INT >= 29) {
                    ContentValues values = new ContentValues();
                    values.put(android.provider.MediaStore.Downloads.DISPLAY_NAME, name);
                    values.put(android.provider.MediaStore.Downloads.MIME_TYPE,
                        m.optString("mime").isEmpty() ? "application/octet-stream" : m.optString("mime"));
                    values.put(android.provider.MediaStore.Downloads.RELATIVE_PATH, "Download/KONEX");
                    Uri uri = getContentResolver().insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
                    if (uri == null) throw new IOException("sem uri");
                    OutputStream out = getContentResolver().openOutputStream(uri);
                    InputStream in = new FileInputStream(source);
                    byte[] buf = new byte[65536]; int n;
                    while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                    in.close(); out.close();
                } else {
                    File dir = getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
                    if (dir != null && !dir.exists()) dir.mkdirs();
                    copyFile(source, new File(dir, name));
                }
                toast("Salvo em Downloads");
            } catch (Exception e) { toast("Não foi possível salvar"); }
        }});
    }
    // Seletor de anexo: balão compacto ancorado no botão do clipe,
    // abrindo pra cima dele, igual aos outros menus do app. Sem janela
    // grande central com título/Cancelar: tocar fora (ou voltar) fecha.
    // Vale no celular e na coluna de conversa do tablet.
    void attachMenu(final JSONObject c, View anchor) {
        if (c == null || anchor == null) return;
        LinearLayout body = new LinearLayout(this); body.setOrientation(LinearLayout.VERTICAL);
        body.setBackground(round(CARD, 20, LINE));
        body.setPadding(dp(6), dp(6), dp(6), dp(6));
        if (Build.VERSION.SDK_INT >= 21) body.setElevation(dp(12));
        int width = Math.min(dp(240), Math.max(dp(200), windowWidthPx() - dp(24)));
        final PopupWindow popup = new PopupWindow(body, width,
            WindowManager.LayoutParams.WRAP_CONTENT, true);
        popup.setOutsideTouchable(true);
        popup.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        popup.setAnimationStyle(android.R.style.Animation_Dialog);
        String[][] options = {{"Foto", "photo"}, {"Vídeo", "video"}, {"Documento", "document"}};
        for (int i = 0; i < options.length; i++) {
            final String[] option = options[i];
            Button row = new Button(this);
            row.setText(option[0]); row.setAllCaps(false); row.setTextSize(15);
            row.setTextColor(FG); row.setGravity(Gravity.CENTER_VERTICAL | Gravity.LEFT);
            row.setBackgroundColor(Color.TRANSPARENT);
            row.setMinHeight(dp(48)); row.setMinimumHeight(dp(48));
            row.setPadding(dp(14), dp(6), dp(14), dp(6));
            row.setSingleLine(true); row.setEllipsize(TextUtils.TruncateAt.END);
            row.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
                popup.dismiss(); pickMedia(option[1]); } });
            body.addView(row, new LinearLayout.LayoutParams(-1, dp(48)));
            if (i < options.length - 1) {
                View divider = new View(this); divider.setBackgroundColor(LINE);
                LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(-1, dp(1));
                dlp.setMargins(dp(14), 0, dp(14), 0);
                body.addView(divider, dlp);
            }
        }
        body.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        int height = body.getMeasuredHeight();
        // Encosta a borda direita do balão na do clipe e abre logo acima
        // dele (o clipe fica embaixo, junto do campo de mensagem).
        int xoff = anchor.getWidth() - width;
        int yoff = -(height + anchor.getHeight() + dp(6));
        popup.showAsDropDown(anchor, xoff, yoff);
    }

    View stickerPanel(final JSONObject c) {
        LinearLayout panel = new LinearLayout(this); panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackgroundColor(CARD); panel.setPadding(dp(10), dp(8), dp(10), dp(10));
        HorizontalScrollView tabsScroll = new HorizontalScrollView(this);
        tabsScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout tabs = new LinearLayout(this); tabs.setOrientation(LinearLayout.HORIZONTAL);
        tabs.setGravity(Gravity.CENTER_VERTICAL);
        String[][] fixed = {{"all", "Todas"}, {"fav", "Favoritas"}, {"recent", "Recentes"}};
        for (final String[] tab : fixed) {
            TextView chip = text(tab[1], 14, stickerTab.equals(tab[0]) ? 0xFF101012 : FG, true);
            chip.setBackground(round(stickerTab.equals(tab[0]) ? FG : CARD2, 999, LINE));
            chip.setPadding(dp(14), dp(8), dp(14), dp(8));
            LinearLayout.LayoutParams chipLp = new LinearLayout.LayoutParams(-2, -2);
            chipLp.setMargins(0, 0, dp(8), 0); chip.setLayoutParams(chipLp);
            chip.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
                stickerTab = tab[0];
                JSONObject cc = contact(c.optString("id")); if (cc != null) showChat(cc, false); } });
            tabs.addView(chip);
        }
        JSONArray packs = stickerPacks();
        for (int i = 0; i < packs.length(); i++) {
            final JSONObject pack = packs.optJSONObject(i); if (pack == null) continue;
            LinearLayout chip = new LinearLayout(this); chip.setOrientation(LinearLayout.HORIZONTAL);
            chip.setGravity(Gravity.CENTER_VERTICAL);
            boolean selected = stickerTab.equals(pack.optString("id"));
            chip.setBackground(round(selected ? FG : CARD2, 999, LINE));
            chip.setPadding(dp(8), dp(5), dp(14), dp(5));
            // Ícone do pacote na bandeja = primeira figurinha dele, sempre.
            JSONArray packFiles = pack.optJSONArray("stickers");
            File trayFile = packFiles != null && packFiles.length() > 0
                ? new File(new File(stickerDir(), pack.optString("id")), packFiles.optString(0))
                : new File(new File(stickerDir(), pack.optString("id")), pack.optString("tray"));
            if (trayFile.exists()) {
                ImageView tray = new ImageView(this); tray.setScaleType(ImageView.ScaleType.FIT_CENTER);
                loadStickerThumb(tray, trayFile, 64, false);
                chip.addView(tray, new LinearLayout.LayoutParams(dp(30), dp(30)));
            }
            TextView label = text(pack.optString("name", "Pacote"), 14, selected ? 0xFF101012 : FG, true);
            label.setPadding(dp(6), 0, 0, 0);
            chip.addView(label);
            LinearLayout.LayoutParams chipLp = new LinearLayout.LayoutParams(-2, -2);
            chipLp.setMargins(0, 0, dp(8), 0); chip.setLayoutParams(chipLp);
            chip.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
                stickerTab = pack.optString("id");
                JSONObject cc = contact(c.optString("id")); if (cc != null) showChat(cc, false); } });
            tabs.addView(chip);
        }
        TextView importChip = text("+ Importar pacote", 14, FG, true);
        importChip.setBackground(round(CARD2, 999, LINE));
        importChip.setPadding(dp(14), dp(8), dp(14), dp(8));
        importChip.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { pickStickers(); } });
        tabs.addView(importChip);
        tabsScroll.addView(tabs);
        panel.addView(tabsScroll);
        ArrayList<File> files = stickerFilesForTabCached();
        if (files == null) {
            TextView loading = text("Carregando figurinhas…", 14, MUT, false);
            loading.setGravity(Gravity.CENTER); loading.setPadding(dp(16), dp(22), dp(16), dp(22));
            panel.addView(loading, new LinearLayout.LayoutParams(-1, dp(252)));
        } else if (files.isEmpty()) {
            TextView empty = text("all".equals(stickerTab)
                ? "Nenhuma figurinha ainda. Importe um pacote .webp do WhatsApp ou toque em uma figurinha recebida para salvá-la."
                : "fav".equals(stickerTab)
                ? "Nenhuma favorita ainda. Toque em uma figurinha na conversa para salvá-la, ou pressione e segure uma figurinha aqui."
                : "recent".equals(stickerTab) ? "Nenhuma figurinha usada ainda."
                : "Pacote vazio.", 14, MUT, false);
            empty.setGravity(Gravity.CENTER); empty.setPadding(dp(16), dp(22), dp(16), dp(22));
            panel.addView(empty);
        } else {
            // Grade virtualizada: o GridView recicla as células e só
            // existem na tela as figurinhas visíveis (antes eram até 240
            // ImageViews criadas de uma vez, cada uma decodificando na
            // thread da tela). Sem limite de 240 nem botão de mostrar mais:
            // rola até a mais antiga.
            final ArrayList<File> gridFiles = files;
            GridView grid = new GridView(this);
            int columns = Math.max(4, Math.min(8, chatColWidthPx() / dp(92)));
            grid.setNumColumns(columns);
            grid.setColumnWidth(dp(88));
            grid.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
            grid.setHorizontalSpacing(dp(2));
            grid.setVerticalSpacing(dp(2));
            grid.setPadding(0, dp(8), 0, 0);
            grid.setClipToPadding(false);
            grid.setSelector(new ColorDrawable(0));
            grid.setVerticalScrollBarEnabled(false);
            grid.setRecyclerListener(new AbsListView.RecyclerListener() {
                public void onMovedToScrapHeap(View view) {
                    view.setTag(null);
                    ((ImageView) view).setImageBitmap(null);
                }
            });
            grid.setAdapter(new BaseAdapter() {
                public int getCount() { return gridFiles.size(); }
                public Object getItem(int position) { return gridFiles.get(position); }
                public long getItemId(int position) { return position; }
                public View getView(int position, View convertView, ViewGroup parent) {
                    ImageView sticker = convertView instanceof ImageView
                        ? (ImageView) convertView : new ImageView(MainActivity.this);
                    if (convertView == null) {
                        sticker.setScaleType(ImageView.ScaleType.FIT_CENTER);
                        sticker.setPadding(dp(5), dp(5), dp(5), dp(5));
                        sticker.setContentDescription("Enviar figurinha");
                        sticker.setLayoutParams(new AbsListView.LayoutParams(-1, dp(88)));
                    }
                    final File file = gridFiles.get(position);
                    loadStickerThumb(sticker, file, stickerGridBucket());
                    sticker.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
                        JSONObject cc = contact(c.optString("id")); if (cc == null) return;
                        JSONObject reply = replyTarget; replyTarget = null; replyContactId = null;
                        addRecentSticker(file);
                        sendFileMessage(cc, "sticker", file, file.getName(), "image/webp", "", 0, null, reply);
                    }});
                    sticker.setOnLongClickListener(new View.OnLongClickListener() { public boolean onLongClick(View v) {
                        toggleFavoriteSticker(file); return true; } });
                    return sticker;
                }
            });
            panel.addView(grid, new LinearLayout.LayoutParams(-1, dp(252)));
        }
        TextView hint = text("Todas, depois Favoritas · mais recentes no topo · toque para enviar · pressione e segure para favoritar", 11, MUT, false);
        hint.setGravity(Gravity.CENTER); hint.setPadding(0, dp(7), 0, 0);
        panel.addView(hint);
        return panel;
    }
    // ---------- seleção de mensagens, apagar em lote e limpar conversa ----------
    boolean selectingMessages;
    String selectingContactId;
    final LinkedHashSet<String> selectedMsgIds = new LinkedHashSet<String>();
    void startSelecting(JSONObject c, JSONObject first) {
        selectingMessages = true;
        selectingContactId = c.optString("id");
        selectedMsgIds.clear();
        if (first != null) selectedMsgIds.add(first.optString("id"));
        showChat(c, false);
    }
    void stopSelecting() {
        selectingMessages = false; selectingContactId = null; selectedMsgIds.clear();
    }
    void toggleSelected(JSONObject c, JSONObject m) {
        String id = m.optString("id");
        if (selectedMsgIds.contains(id)) selectedMsgIds.remove(id); else selectedMsgIds.add(id);
        vibrateGesture();
        showChat(c, false);
    }
    void deleteSelectedDialog(final JSONObject c) {
        if (selectedMsgIds.isEmpty()) { toast("Nenhuma mensagem selecionada"); return; }
        final int count = selectedMsgIds.size();
        LinearLayout body = new LinearLayout(this); body.setOrientation(LinearLayout.VERTICAL);
        body.addView(text("Apagar " + count + (count == 1 ? " mensagem selecionada?" : " mensagens selecionadas?")
            + " A exclusão para todos aplica-se somente às suas mensagens de até 2 dias; as demais serão apagadas somente neste aparelho.", 14, MUT, false));
        final AlertDialog d = houseDialog("Apagar selecionadas?", body);
        Button everyone = button("Apagar para todos (quando possível)", true);
        everyone.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
            d.dismiss(); deleteSelected(c, true);
        }});
        body.addView(everyone);
        Button me = button("Apagar para mim", false);
        me.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
            d.dismiss(); deleteSelected(c, false);
        }});
        body.addView(me);
        Button cancel = button("Cancelar", false);
        cancel.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { d.dismiss(); } });
        body.addView(cancel);
        d.show();
    }
    void deleteSelected(JSONObject c, boolean everyone) {
        final String cid = c.optString("id");
        try {
            JSONObject all = allMessages();
            JSONArray a = all.optJSONArray(cid); if (a == null) a = new JSONArray();
            JSONArray out = new JSONArray();
            int removed = 0, tombstoned = 0;
            for (int i = 0; i < a.length(); i++) {
                JSONObject m = a.optJSONObject(i); if (m == null) continue;
                if (!selectedMsgIds.contains(m.optString("id"))) { out.put(m); continue; }
                boolean canEveryone = everyone && m.optBoolean("mine") && !m.optBoolean("deleted")
                    && !"na fila".equals(m.optString("status"))
                    && System.currentTimeMillis() - m.optLong("ts") <= 2L * 86400000L;
                if (canEveryone) {
                    m.put("deleted", true); m.put("text", "");
                    m.put("reactionMine", ""); m.put("reactionTheirs", "");
                    deleteMessageFile(m);
                    out.put(m); tombstoned++;
                    try { JSONObject op = new JSONObject();
                        op.put("kind", "delete"); op.put("id", m.optString("id"));
                        sendControl(cid, op);
                    } catch (Exception ignored) {}
                } else {
                    deleteMessageFile(m); removed++;
                }
            }
            all.put(cid, out);
            saveAllMessages(all);
            stopSelecting();
            toast((removed + tombstoned) + (removed + tombstoned == 1 ? " mensagem apagada" : " mensagens apagadas")
                + (tombstoned > 0 ? " · " + tombstoned + " para todos" : ""));
        } catch (Exception e) { toast("Não foi possível apagar as mensagens selecionadas"); }
        JSONObject cc = contact(cid); if (cc != null) showChat(cc, false);
    }
    void clearConversationDialog(final JSONObject c) {
        LinearLayout body = new LinearLayout(this); body.setOrientation(LinearLayout.VERTICAL);
        body.addView(text("Serão apagadas todas as mensagens e arquivos desta conversa neste aparelho. "
            + "O contato será mantido. O contato não receberá aviso e não perderá a conversa no próprio aparelho.", 14, MUT, false));
        final AlertDialog d = houseDialog("Limpar conversa?", body);
        Button clear = button("Limpar conversa", true);
        clear.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
            d.dismiss(); clearConversation(c);
        }});
        body.addView(clear);
        Button cancel = button("Cancelar", false);
        cancel.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { d.dismiss(); } });
        body.addView(cancel);
        d.show();
    }
    void clearConversation(JSONObject c) {
        final String cid = c.optString("id");
        try {
            JSONArray a = messages(cid);
            for (int i = 0; i < a.length(); i++) {
                JSONObject m = a.optJSONObject(i); if (m != null) deleteMessageFile(m);
            }
            JSONObject all = allMessages();
            all.put(cid, new JSONArray());
            saveAllMessages(all);
            saveOps(cid, new JSONArray());
            drafts.remove(cid);
            if (cid.equals(replyContactId)) { replyTarget = null; replyContactId = null; }
            stopSelecting();
            cancelNotification(cid);
            toast("Conversa limpa neste aparelho");
        } catch (Exception e) { toast("Não foi possível limpar a conversa"); }
        JSONObject cc = contact(cid); if (cc != null) showChat(cc, false); else showHome();
    }
    // Opções da conversa: balão compacto ancorado no botão ⋮ do canto,
    // no espírito do menu do WhatsApp. Não é mais a janela grande central
    // com título e botão Fechar: toca fora (ou voltar) e ele some.
    void chatOptionsDialog(final JSONObject c, View anchor) {
        if (c == null || anchor == null) return;
        LinearLayout body = new LinearLayout(this); body.setOrientation(LinearLayout.VERTICAL);
        body.setBackground(round(CARD, 20, LINE));
        body.setPadding(dp(6), dp(6), dp(6), dp(6));
        if (Build.VERSION.SDK_INT >= 21) body.setElevation(dp(12));
        int width = Math.min(dp(280), Math.max(dp(220), windowWidthPx() - dp(24)));
        final PopupWindow popup = new PopupWindow(body, width,
            WindowManager.LayoutParams.WRAP_CONTENT, true);
        popup.setOutsideTouchable(true);
        popup.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        popup.setAnimationStyle(android.R.style.Animation_Dialog);
        String[] labels = {
            "Personalizar cores e fundo",
            "Renomear contato (somente neste aparelho)",
            "Selecionar mensagens",
            "Limpar conversa",
            "Dados do contato"
        };
        for (int i = 0; i < labels.length; i++) {
            final int action = i;
            Button row = new Button(this);
            row.setText(labels[i]); row.setAllCaps(false); row.setTextSize(15);
            row.setTextColor(FG); row.setGravity(Gravity.CENTER_VERTICAL | Gravity.LEFT);
            row.setBackgroundColor(Color.TRANSPARENT);
            row.setMinHeight(dp(48)); row.setMinimumHeight(dp(48));
            row.setPadding(dp(14), dp(6), dp(14), dp(6));
            row.setSingleLine(true); row.setEllipsize(TextUtils.TruncateAt.END);
            row.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
                popup.dismiss();
                String cid = c.optString("id");
                if (action == 0) themeDialog(cid);
                else if (action == 1) renameContactDialog(contact(cid));
                else if (action == 2) { startSelecting(c, null); toast("Toque nos balões para selecionar"); }
                else if (action == 3) clearConversationDialog(c);
                else contactInfoDialog(contact(cid));
            }});
            body.addView(row, new LinearLayout.LayoutParams(-1, dp(48)));
            if (i < labels.length - 1) {
                View divider = new View(this); divider.setBackgroundColor(LINE);
                LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(-1, dp(1));
                dlp.setMargins(dp(14), 0, dp(14), 0);
                body.addView(divider, dlp);
            }
        }
        // Alinha a borda direita do balão com a do botão ⋮ e abre logo
        // abaixo dele, dentro da conversa (inclusive na coluna do tablet).
        int xoff = anchor.getWidth() - width;
        popup.showAsDropDown(anchor, xoff, dp(6));
    }

    // Menu da mensagem: balão compacto ancorado no balão da mensagem,
    // igual ao menu de opções da conversa. Sem título, sem botão Fechar
    // e sem janela gigante: reações numa faixa em cima e opções em
    // linhas finas alinhadas à esquerda. Tocar fora (ou voltar) fecha.
    void messageMenu(final JSONObject c, final JSONObject m, View anchor) {
        if (c == null) return;
        // Toque longo que disparou durante/logo após um deslize de
        // responder/encaminhar não abre o menu: um gesto, uma ação.
        if (SystemClock.uptimeMillis() < suppressMessageMenuUntil) return;
        vibrateLongPress();
        menuMessage = m;
        if (anchor == null) anchor = messageViews.get(m.optString("id"));
        if (anchor == null) anchor = chatScroll;
        if (anchor == null) return;
        LinearLayout body = new LinearLayout(this); body.setOrientation(LinearLayout.VERTICAL);
        body.setBackground(round(CARD, 20, LINE));
        body.setPadding(dp(6), dp(6), dp(6), dp(6));
        if (Build.VERSION.SDK_INT >= 21) body.setElevation(dp(12));
        int width = Math.min(dp(292), Math.max(dp(220), windowWidthPx() - dp(24)));
        final PopupWindow popup = new PopupWindow(body, width,
            WindowManager.LayoutParams.WRAP_CONTENT, true);
        popup.setOutsideTouchable(true);
        popup.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        popup.setAnimationStyle(android.R.style.Animation_Dialog);
        if (!m.optBoolean("deleted")) {
            LinearLayout reactions = new LinearLayout(this); reactions.setOrientation(LinearLayout.HORIZONTAL);
            reactions.setGravity(Gravity.CENTER);
            String[] emojis = {"❤️", "😂", "😮", "😢", "🙏", "👍"};
            for (final String emoji : emojis) {
                TextView e = text(emoji, 22, FG, false); e.setGravity(Gravity.CENTER);
                boolean active = emoji.equals(m.optString("reactionMine"));
                e.setBackground(round(active ? CARD2 : Color.TRANSPARENT, 999, active ? FG : 0));
                e.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
                    popup.dismiss();
                    reactToMessage(c, m, emoji);
                }});
                reactions.addView(e, new LinearLayout.LayoutParams(0, dp(46), 1));
            }
            // Botão "Mais": abre o balão com todos os emojis, separados
            // por categorias laterais e rolagem pra baixo.
            final View menuAnchor = anchor;
            TextView more = text("Mais", 13, FG, true); more.setGravity(Gravity.CENTER);
            more.setBackground(round(CARD2, 999, LINE));
            more.setContentDescription("Mais emojis");
            more.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
                popup.dismiss();
                emojiPickerBalloon(c, m, menuAnchor);
            }});
            LinearLayout.LayoutParams moreLp = new LinearLayout.LayoutParams(0, dp(38), 1.25f);
            moreLp.setMargins(dp(4), dp(4), dp(2), dp(4));
            reactions.addView(more, moreLp);
            body.addView(reactions, new LinearLayout.LayoutParams(-1, dp(46)));
            View rdiv = new View(this); rdiv.setBackgroundColor(LINE);
            LinearLayout.LayoutParams rdlp = new LinearLayout.LayoutParams(-1, dp(1));
            rdlp.setMargins(dp(12), dp(2), dp(12), dp(2));
            body.addView(rdiv, rdlp);
        }
        LinearLayout rows = new LinearLayout(this); rows.setOrientation(LinearLayout.VERTICAL);
        ScrollView rowsScroll = new ScrollView(this);
        rowsScroll.setVerticalScrollBarEnabled(false);
        rowsScroll.addView(rows, new ScrollView.LayoutParams(-1, -2));
        body.addView(rowsScroll, new LinearLayout.LayoutParams(-1, -2));
        final ArrayList<String> labels = new ArrayList<String>();
        final ArrayList<Runnable> actions = new ArrayList<Runnable>();
        if (!m.optBoolean("deleted")) {
            labels.add("Responder"); actions.add(new Runnable() { public void run() { startReply(c, m); } });
            labels.add("Encaminhar"); actions.add(new Runnable() { public void run() { forwardMessageDialog(c, m); } });
            if (!m.optString("text").isEmpty()) {
                labels.add("Copiar"); actions.add(new Runnable() { public void run() {
                    copy("mensagem", m.optString("text")); toast("Mensagem copiada"); } });
            }
            if ("sticker".equals(m.optString("type"))) {
                labels.add(isFavoriteSticker(messageFile(m)) ? "Remover dos favoritos" : "Favoritar figurinha");
                actions.add(new Runnable() { public void run() { toggleFavoriteSticker(messageFile(m)); } });
            }
            if (!m.optString("type").isEmpty() && !"text".equals(m.optString("type")) && !"voice".equals(m.optString("type"))) {
                labels.add("Salvar em Downloads"); actions.add(new Runnable() { public void run() { saveToDownloads(m); } });
            }
        }
        if (m.optBoolean("mine") && !m.optBoolean("deleted")) {
            labels.add("Dados da mensagem"); actions.add(new Runnable() { public void run() { messageInfoDialog(c, m); } });
            if ((m.optString("type").isEmpty() || "text".equals(m.optString("type")))
                    && System.currentTimeMillis() - m.optLong("ts") <= 15 * 60000L) {
                labels.add("Editar"); actions.add(new Runnable() { public void run() { editMessageDialog(c, m); } });
            }
        }
        labels.add("Selecionar mensagens"); actions.add(new Runnable() { public void run() { startSelecting(c, m); } });
        labels.add("Apagar"); actions.add(new Runnable() { public void run() { deleteMessageDialog(c, m); } });
        for (int i = 0; i < labels.size(); i++) {
            final int action = i;
            Button row = new Button(this);
            row.setText(labels.get(i)); row.setAllCaps(false); row.setTextSize(15);
            row.setTextColor("Apagar".equals(labels.get(i)) ? 0xFFFF6B61 : FG);
            row.setGravity(Gravity.CENTER_VERTICAL | Gravity.LEFT);
            row.setBackgroundColor(Color.TRANSPARENT);
            row.setMinHeight(dp(45)); row.setMinimumHeight(dp(45));
            row.setPadding(dp(14), dp(4), dp(14), dp(4));
            row.setSingleLine(true); row.setEllipsize(TextUtils.TruncateAt.END);
            row.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
                popup.dismiss();
                actions.get(action).run();
            }});
            rows.addView(row, new LinearLayout.LayoutParams(-1, dp(45)));
            if (i < labels.size() - 1) {
                View divider = new View(this); divider.setBackgroundColor(LINE);
                LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(-1, dp(1));
                dlp.setMargins(dp(14), 0, dp(14), 0);
                rows.addView(divider, dlp);
            }
        }
        // Altura medida e limitada à tela: em paisagem/tablet as opções
        // rolam dentro do balão em vez de estourar pra fora.
        int heightCap = Math.max(dp(220),
            Math.min(dp(520), getResources().getDisplayMetrics().heightPixels - dp(48)));
        body.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        popup.setHeight(Math.min(body.getMeasuredHeight(), heightCap));
        // Alinha com o lado do balão: meu balão encosta a borda direita,
        // o da pessoa encosta a esquerda. Abre logo abaixo da mensagem;
        // sem espaço embaixo, o Android vira pra cima sozinho.
        int xoff = m.optBoolean("mine") ? anchor.getWidth() - width : 0;
        popup.showAsDropDown(anchor, xoff, dp(4));
    }

    // Seletor completo de emojis pra reagir: balão separado ancorado na
    // mensagem, categorias na lateral esquerda e grade rolável pra
    // baixo. Toque longo num emoji de pessoa/mão abre os tons de pele.
    void emojiPickerBalloon(final JSONObject c, final JSONObject m, View anchor) {
        if (c == null || anchor == null) return;
        int width = Math.min(dp(380), Math.max(dp(300), windowWidthPx() - dp(24)));
        int height = Math.min(dp(480), Math.max(dp(320),
            getResources().getDisplayMetrics().heightPixels - dp(80)));
        LinearLayout body = new LinearLayout(this); body.setOrientation(LinearLayout.HORIZONTAL);
        body.setBackground(round(CARD, 20, LINE));
        body.setPadding(dp(6), dp(6), dp(6), dp(6));
        if (Build.VERSION.SDK_INT >= 21) body.setElevation(dp(12));
        final PopupWindow popup = new PopupWindow(body, width, height, true);
        popup.setOutsideTouchable(true);
        popup.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        popup.setAnimationStyle(android.R.style.Animation_Dialog);

        LinearLayout rail = new LinearLayout(this); rail.setOrientation(LinearLayout.VERTICAL);
        ScrollView railScroll = new ScrollView(this);
        railScroll.setVerticalScrollBarEnabled(false);
        railScroll.addView(rail, new ScrollView.LayoutParams(-1, -2));
        body.addView(railScroll, new LinearLayout.LayoutParams(dp(64), -1));
        View railDivider = new View(this); railDivider.setBackgroundColor(LINE);
        LinearLayout.LayoutParams rdLp = new LinearLayout.LayoutParams(dp(1), -1);
        rdLp.setMargins(dp(4), dp(6), dp(4), dp(6));
        body.addView(railDivider, rdLp);

        LinearLayout right = new LinearLayout(this); right.setOrientation(LinearLayout.VERTICAL);
        final TextView title = text(EmojiCatalog.NAMES[0], 15, FG, true);
        title.setPadding(dp(8), dp(6), dp(8), dp(4));
        right.addView(title);
        final GridView grid = new GridView(this);
        grid.setNumColumns(width >= dp(350) ? 6 : 5);
        grid.setHorizontalSpacing(dp(2)); grid.setVerticalSpacing(dp(2));
        grid.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
        grid.setVerticalScrollBarEnabled(true);
        right.addView(grid, new LinearLayout.LayoutParams(-1, 0, 1));
        body.addView(right, new LinearLayout.LayoutParams(0, -1, 1));

        final String[][] current = new String[][] { EmojiCatalog.EMOJIS[0] };
        final BaseAdapter adapter = new BaseAdapter() {
            public int getCount() { return current[0].length; }
            public Object getItem(int i) { return current[0][i]; }
            public long getItemId(int i) { return i; }
            public View getView(int i, View convert, ViewGroup parent) {
                TextView cell = convert instanceof TextView ? (TextView) convert : null;
                if (cell == null) {
                    cell = new TextView(MainActivity.this);
                    cell.setGravity(Gravity.CENTER);
                    cell.setTextSize(25);
                    cell.setLayoutParams(new GridView.LayoutParams(-1, dp(48)));
                }
                final String emoji = current[0][i];
                cell.setText(emojiText(emoji));
                cell.setContentDescription("Reagir com " + emoji);
                boolean active = emoji.equals(m.optString("reactionMine"));
                cell.setBackground(active ? round(CARD2, 12, FG) : null);
                cell.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
                    popup.dismiss();
                    reactToMessage(c, m, emoji);
                }});
                cell.setOnLongClickListener(new View.OnLongClickListener() {
                    public boolean onLongClick(View v) {
                        String[] variants = skinToneVariants(emoji);
                        if (variants == null) return false;
                        skinToneBalloon(c, m, v, variants, popup);
                        return true;
                    }});
                return cell;
            }
        };
        grid.setAdapter(adapter);

        final ArrayList<View> railItems = new ArrayList<View>();
        for (int i = 0; i < EmojiCatalog.NAMES.length; i++) {
            final int cat = i;
            LinearLayout item = new LinearLayout(this); item.setOrientation(LinearLayout.VERTICAL);
            item.setGravity(Gravity.CENTER);
            item.setPadding(dp(2), dp(7), dp(2), dp(7));
            item.setContentDescription("Categoria " + EmojiCatalog.NAMES[i]);
            TextView icon = text(EmojiCatalog.ICONS[i], 20, FG, false);
            icon.setGravity(Gravity.CENTER);
            item.addView(icon);
            TextView label = text(EmojiCatalog.NAMES[i], 9, MUT, false);
            label.setGravity(Gravity.CENTER); label.setSingleLine(true);
            item.addView(label);
            item.setBackground(i == 0 ? round(CARD2, 14, LINE) : null);
            item.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
                current[0] = EmojiCatalog.EMOJIS[cat];
                title.setText(EmojiCatalog.NAMES[cat]);
                for (int j = 0; j < railItems.size(); j++)
                    railItems.get(j).setBackground(j == cat ? round(CARD2, 14, LINE) : null);
                adapter.notifyDataSetChanged();
                grid.setSelection(0);
            }});
            railItems.add(item);
            LinearLayout.LayoutParams itemLp = new LinearLayout.LayoutParams(-1, -2);
            itemLp.setMargins(0, dp(2), 0, dp(2));
            rail.addView(item, itemLp);
        }
        int[] loc = new int[2];
        anchor.getLocationOnScreen(loc);
        int screenW = getResources().getDisplayMetrics().widthPixels;
        int screenH = getResources().getDisplayMetrics().heightPixels;
        int x = m.optBoolean("mine") ? loc[0] + anchor.getWidth() - width : loc[0];
        x = Math.max(dp(12), Math.min(x, screenW - width - dp(12)));
        int y = loc[1] + anchor.getHeight() + dp(4);
        if (y + height > screenH - dp(12)) y = loc[1] - height - dp(4);
        if (y < dp(12)) y = dp(12);
        popup.showAtLocation(anchor, Gravity.NO_GRAVITY, x, y);
    }
    boolean skinToneEligible(int cp) {
        return cp == 0x261D || (cp >= 0x270A && cp <= 0x270D) || cp == 0x1F385
            || (cp >= 0x1F3C3 && cp <= 0x1F3CC) || (cp >= 0x1F442 && cp <= 0x1F450)
            || (cp >= 0x1F466 && cp <= 0x1F487) || cp == 0x1F574 || cp == 0x1F575
            || cp == 0x1F57A || cp == 0x1F590 || cp == 0x1F595 || cp == 0x1F596
            || (cp >= 0x1F645 && cp <= 0x1F64F) || (cp >= 0x1F918 && cp <= 0x1F91F)
            || cp == 0x1F926 || (cp >= 0x1F930 && cp <= 0x1F939)
            || (cp >= 0x1F93C && cp <= 0x1F93E) || (cp >= 0x1F9B5 && cp <= 0x1F9BB)
            || (cp >= 0x1F9CD && cp <= 0x1F9DF) || (cp >= 0x1FAF0 && cp <= 0x1FAF8);
    }
    String[] skinToneVariants(String emoji) {
        int i = 0;
        while (i < emoji.length()) {
            int cp = emoji.codePointAt(i);
            if (cp >= 0x1F3FB && cp <= 0x1F3FF) return null;
            if (skinToneEligible(cp)) {
                int after = i + Character.charCount(cp);
                if (after < emoji.length() && emoji.codePointAt(after) == 0xFE0F) after++;
                String[] out = new String[6];
                out[0] = emoji;
                for (int t = 0; t < 5; t++)
                    out[t + 1] = emoji.substring(0, i + Character.charCount(cp))
                        + new String(Character.toChars(0x1F3FB + t)) + emoji.substring(after);
                return out;
            }
            i += Character.charCount(cp);
        }
        return null;
    }
    void skinToneBalloon(final JSONObject c, final JSONObject m, View anchor,
                         final String[] variants, final PopupWindow parentPopup) {
        LinearLayout row = new LinearLayout(this); row.setOrientation(LinearLayout.HORIZONTAL);
        row.setBackground(round(CARD, 18, LINE));
        row.setPadding(dp(6), dp(6), dp(6), dp(6));
        if (Build.VERSION.SDK_INT >= 21) row.setElevation(dp(12));
        final PopupWindow popup = new PopupWindow(row,
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT, true);
        popup.setOutsideTouchable(true);
        popup.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        popup.setAnimationStyle(android.R.style.Animation_Dialog);
        for (final String emoji : variants) {
            TextView cell = text(emoji, 25, FG, false);
            cell.setGravity(Gravity.CENTER);
            cell.setContentDescription("Reagir com " + emoji);
            cell.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
                popup.dismiss();
                if (parentPopup != null) parentPopup.dismiss();
                reactToMessage(c, m, emoji);
            }});
            row.addView(cell, new LinearLayout.LayoutParams(dp(46), dp(46)));
        }
        popup.showAsDropDown(anchor, 0, dp(4));
    }
    JSONObject menuMessage;
    // voz, figurinhas e mídia
    MediaRecorder recorder; File recFile; long recStartElapsed, recPausedTotal, recPauseStarted;
    boolean recording, recLocked, recPaused, recPreview; long recFinalDur;
    String recContactId; JSONObject recReply;
    final ArrayList<Integer> recPeaks = new ArrayList<Integer>();
    final Handler uiHandler = new Handler(Looper.getMainLooper());
    Runnable recTick; TextView recTimerView, recHintView; WaveView recWaveView;
    View recordBarView, composerFieldView, lockHintView, lockedButtonsView;
    View stickerBtnView, attachBtnView; FrameLayout recPauseBtnView;
    FrameLayout actionBtnRef; EditText composerFieldRef;
    MediaPlayer player; String playingId; float playbackSpeed = 1f;
    WaveView playWaveView; TextView playTimeView, playSpeedView; Runnable playTick;
    final Set<String> cancelledTransfers = Collections.newSetFromMap(new ConcurrentHashMap<String, Boolean>());
    final Map<String, Long> receivingBytes = new ConcurrentHashMap<String, Long>();
    // Índices de pedaços já gravados por transferência: o mesmo pedaço
    // pode chegar duas vezes (relay + direto, reenvio) e anexar de novo
    // corrompia o arquivo (figurinha virava quadrado preto).
    final Map<String, Set<Integer>> receivingChunks = new ConcurrentHashMap<String, Set<Integer>>();
    final Map<String, ProgressRing> progressViews = new HashMap<String, ProgressRing>();
    final Map<String, TextView> progressLabels = new HashMap<String, TextView>();
    // Anel de transferência e miniatura por mensagem: quando o arquivo
    // termina de baixar/enviar, o loading some e a miniatura entra no
    // lugar, sem reconstruir a conversa (teclado aberto não pode
    // segurar um "baixando" que já acabou).
    final Map<String, View> progressWraps = new HashMap<String, View>();
    final Map<String, View> progressCancelViews = new HashMap<String, View>();
    final Map<String, ImageView> mediaImageViews = new HashMap<String, ImageView>();
    boolean stickerPanelOpen; String stickerTab = "all";
    File pendingFile; String pendingType, pendingName, pendingMime, pendingContactId;
    long pendingSize, pendingDur; JSONObject pendingReply;
    void reactToMessage(final JSONObject c, final JSONObject m, final String emoji) {
        final String cid = c.optString("id");
        final String next = emoji.equals(m.optString("reactionMine")) ? "" : emoji;
        updateMessage(cid, m.optString("id"), new MsgEdit() { public void apply(JSONObject mm) throws Exception { mm.put("reactionMine", next); } });
        try { JSONObject op = new JSONObject(); op.put("kind", "reaction"); op.put("id", m.optString("id")); op.put("emoji", next);
            sendControl(cid, op); } catch (Exception ignored) {}
        refresh();
    }
    void editMessageDialog(final JSONObject c, final JSONObject m) {
        LinearLayout body = new LinearLayout(this); body.setOrientation(LinearLayout.VERTICAL);
        final EditText field = input("Mensagem"); field.setText(m.optString("text"));
        field.setSelection(field.getText().length()); field.setMinLines(2); body.addView(field);
        body.addView(text("A edição está disponível por até 15 minutos após o envio.", 13, MUT, false));
        final AlertDialog d = houseDialog("Editar mensagem", body);
        Button save = button("Salvar edição", true);
        save.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
            final String value = field.getText().toString().trim();
            if (value.isEmpty()) { toast("Não é possível salvar uma mensagem vazia"); return; }
            final String cid = c.optString("id");
            boolean queued = "na fila".equals(m.optString("status"));
            updateMessage(cid, m.optString("id"), new MsgEdit() { public void apply(JSONObject mm) throws Exception {
                mm.put("text", value);
                if (!"na fila".equals(mm.optString("status"))) mm.put("edited", true);
                if ("lida".equals(mm.optString("status"))) { mm.put("status", "entregue"); mm.put("readAt", 0); }
            }});
            if (!queued) {
                try { JSONObject op = new JSONObject(); op.put("kind", "edit"); op.put("id", m.optString("id")); op.put("text", value);
                    sendControl(cid, op); } catch (Exception ignored) {}
            }
            d.dismiss(); refresh();
        }});
        body.addView(save);
        Button cancel = button("Cancelar", false);
        cancel.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { d.dismiss(); } });
        body.addView(cancel);
        d.show();
    }
    void deleteMessageDialog(final JSONObject c, final JSONObject m) {
        LinearLayout body = new LinearLayout(this); body.setOrientation(LinearLayout.VERTICAL);
        final AlertDialog d = houseDialog("Apagar mensagem?", body);
        boolean canEveryone = m.optBoolean("mine") && !m.optBoolean("deleted")
            && System.currentTimeMillis() - m.optLong("ts") <= 2L * 86400000L;
        if (canEveryone) {
            Button everyone = button("Apagar para todos", true);
            everyone.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
                final String cid = c.optString("id");
                boolean queued = "na fila".equals(m.optString("status"));
                if (queued) { deleteMessageFile(m); removeMessageLocal(cid, m.optString("id")); }
                else updateMessage(cid, m.optString("id"), new MsgEdit() { public void apply(JSONObject mm) throws Exception {
                    mm.put("deleted", true); mm.put("text", ""); mm.put("reactionMine", ""); mm.put("reactionTheirs", ""); } });
                if (!queued) {
                    try { JSONObject op = new JSONObject(); op.put("kind", "delete"); op.put("id", m.optString("id"));
                        sendControl(cid, op); } catch (Exception ignored) {}
                }
                d.dismiss(); refresh();
            }});
            body.addView(everyone);
        }
        Button me = button("Apagar para mim", false);
        me.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
            deleteMessageFile(m); removeMessageLocal(c.optString("id"), m.optString("id")); d.dismiss(); refresh(); } });
        body.addView(me);
        Button cancel = button("Cancelar", false);
        cancel.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { d.dismiss(); } });
        body.addView(cancel);
        d.show();
    }
    void messageInfoDialog(JSONObject c, JSONObject m) {
        LinearLayout body = new LinearLayout(this); body.setOrientation(LinearLayout.VERTICAL);
        String st = m.optString("status");
        body.addView(text("Na fila neste aparelho: " + whenLabel(m.optLong("ts")), 15, FG, false));
        body.addView(text("Saiu deste aparelho: " + (m.optLong("sentAt") > 0 ? whenLabel(m.optLong("sentAt")) : "ainda não"), 15, FG, false));
        body.addView(text("Entregue no aparelho de " + contactName(c) + ": " +
            (m.optLong("deliveredAt") > 0 ? whenLabel(m.optLong("deliveredAt")) : "sem confirmação ainda"), 15, FG, false));
        body.addView(text("Visualizado: " + (m.optLong("readAt") > 0 ? whenLabel(m.optLong("readAt")) :
            readReceiptsOn() ? "sem confirmação de leitura" : "confirmações de leitura desativadas"), 15, FG, false));
        if (!m.optString("type").isEmpty() && !"text".equals(m.optString("type"))) {
            body.addView(text("Arquivo: " + m.optString("fileName") + " · " + formatSize(m.optLong("size")) +
                (m.optLong("dur") > 0 ? " · " + formatDur(m.optLong("dur")) : ""), 15, FG, false));
        }
        if ("voice".equals(m.optString("type"))) {
            body.addView(text("Ouvido: " + (m.optLong("playedAt") > 0 ? whenLabel(m.optLong("playedAt")) : "ainda não ouvido"), 15, FG, false));
        }
        body.addView(text("Relógio: mensagem na fila local. Um tique: saída confirmada deste aparelho. Dois tiques cinzas: entrega confirmada pelo aparelho do contato. Dois tiques azuis e “visualizado”: o contato abriu a conversa e a confirmação foi recebida.", 13, MUT, false));
        final AlertDialog d = houseDialog("Dados da mensagem", body);
        Button close = button("Fechar", true);
        close.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { d.dismiss(); } });
        body.addView(close);
        d.show();
    }
    void contactInfoDialog(final JSONObject c) {
        if (c == null) return;
        LinearLayout body = new LinearLayout(this); body.setOrientation(LinearLayout.VERTICAL);
        body.setGravity(Gravity.CENTER_HORIZONTAL);
        View contactAvatar = avatar(contactName(c), c.optString("photo"), 92);
        LinearLayout.LayoutParams avatarLp = new LinearLayout.LayoutParams(dp(92), dp(92));
        avatarLp.gravity = Gravity.CENTER_HORIZONTAL;
        body.addView(contactAvatar, avatarLp);
        TextView nm = text(contactName(c), 22, FG, true); nm.setGravity(Gravity.CENTER); body.addView(nm);
        String connStatus = connectionStatusText(c);
        TextView st = text("Conexão: " + connStatus, 14, connStatus.startsWith("conectado") ? GREEN : MUT, false);
        st.setGravity(Gravity.CENTER); body.addView(st);
        if (!c.optString("localName").trim().isEmpty())
            body.addView(text("Nome no perfil do contato: " + c.optString("name"), 13, MUT, false));
        body.addView(text("Chave: " + prettyId(c.optString("id")), 13, MUT, false));
        body.addView(text("Endereço de conexão direta: " + c.optString("ip") + ":" + c.optInt("port", PORT), 13, MUT, false));
        body.addView(text("Conversa criptografada de ponta a ponta. Conexão direta quando disponível; em redes diferentes, um relay público repassa o pacote cifrado, sem conta e sem armazenar a conversa. Se o contato estiver offline, as mensagens aguardam na fila neste aparelho.", 13, MUT, false));
        final AlertDialog d = houseDialog("Dados do contato", body);
        Button mute = button(c.optBoolean("muted") ? "Reativar notificações desta conversa" : "Silenciar notificações desta conversa", false);
        mute.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
            setContactField(c.optString("id"), "muted", !c.optBoolean("muted"));
            d.dismiss(); toast(c.optBoolean("muted") ? "Notificações reativadas" : "Conversa silenciada");
            JSONObject cc = contact(c.optString("id")); if (cc != null) showChat(cc, false);
        }});
        body.addView(mute);
        Button theme = button("Personalizar cores e fundo desta conversa", false);
        theme.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
            d.dismiss(); themeDialog(c.optString("id"));
        }});
        body.addView(theme);
        Button rename = button("Renomear contato (somente neste aparelho)", false);
        rename.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
            d.dismiss(); renameContactDialog(contact(c.optString("id")));
        }});
        body.addView(rename);
        Button clearChat = button("Limpar conversa", false);
        clearChat.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
            d.dismiss(); clearConversationDialog(c);
        }});
        body.addView(clearChat);
        Button block = button(c.optBoolean("blocked") ? "Desbloquear contato" : "Bloquear contato", false);
        block.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
            boolean next = !c.optBoolean("blocked");
            setContactField(c.optString("id"), "blocked", next);
            if (next) {
                Conn conn = conns.remove(c.optString("id"));
                if (conn != null) closeQuiet(conn.socket);
                cancelNotification(c.optString("id"));
            }
            d.dismiss(); toast(next ? contactName(c) + " · bloqueio ativado" : contactName(c) + " · bloqueio removido");
            showHome();
        }});
        body.addView(block);
        Button addr = button("Editar endereço direto", false);
        addr.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { d.dismiss(); addressDialog(c); } });
        body.addView(addr);
        Button close = button("Fechar", true);
        close.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { d.dismiss(); } });
        body.addView(close);
        d.show();
    }

    AlertDialog houseDialog(String title, LinearLayout body) {
        body.setBackground(round(CARD, 26, LINE)); body.setPadding(dp(20), dp(18), dp(20), dp(18));
        body.setLayoutParams(new LinearLayout.LayoutParams(-1, -2));
        LinearLayout wrap = new LinearLayout(this); wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setLayoutParams(new LinearLayout.LayoutParams(-1, -2));
        TextView t = text(title, 22, FG, true); t.setPadding(0, 0, 0, dp(10)); body.addView(t, 0); wrap.addView(body);
        final AlertDialog d = new AlertDialog.Builder(this).setView(wrap).create();
        if (d.getWindow() != null) d.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        d.setOnShowListener(new DialogInterface.OnShowListener() { public void onShow(DialogInterface dialog) {
            if (d.getWindow() != null) {
                int available = windowWidthPx() - dp(28);
                d.getWindow().setLayout(Math.min(available, dp(520)), WindowManager.LayoutParams.WRAP_CONTENT);
            }
        }});
        return d;
    }
    Bitmap qr(String content) {
        try { BitMatrix m = new QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, 720, 720);
            Bitmap b = Bitmap.createBitmap(720, 720, Bitmap.Config.ARGB_8888);
            for (int x = 0; x < 720; x++) for (int y = 0; y < 720; y++) b.setPixel(x, y, m.get(x, y) ? Color.BLACK : Color.WHITE);
            return b; } catch (Exception e) { return null; }
    }

    void requestQrScan() {
        if (checkSelfPermission("android.permission.CAMERA") == PackageManager.PERMISSION_GRANTED) { showQrScanner(); return; }
        requestPermissions(new String[]{"android.permission.CAMERA"}, 43);
    }
    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == 7) {
            boolean granted = grantResults.length > 0
                    && grantResults[0] == PackageManager.PERMISSION_GRANTED;
            if ("onboarding".equals(screen)) updateOnboardingStatus();
            else if ("settings".equals(screen)) showSettings();
            toast(granted ? "Notificações de mensagem permitidas"
                    : "Sem essa permissão, mensagens novas não serão notificadas na tela");
            return;
        }
        if (requestCode == 44) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED)
                toast("Microfone permitido. Segure para gravar");
            else toast("Sem acesso ao microfone, não é possível gravar áudio");
            return;
        }
        if (requestCode != 43) return;
        if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) showQrScanner();
        else cameraDeniedDialog();
    }
    void cameraDeniedDialog() {
        LinearLayout body = new LinearLayout(this); body.setOrientation(LinearLayout.VERTICAL);
        body.addView(text("Sem permissão da câmera, não é possível escanear. Você ainda pode adicionar o contato colando o código do convite.", 15, MUT, false));
        final AlertDialog d = houseDialog("Câmera não permitida", body);
        Button code = button("Adicionar pelo código", true); code.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { d.dismiss(); addDialog(); } }); body.addView(code);
        Button settings = button("Abrir ajustes do aplicativo", false); settings.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
            d.dismiss();
            try { Intent i = new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName())); startActivity(i); }
            catch (Exception e) { toast("Não foi possível abrir os ajustes"); }
        }}); body.addView(settings);
        Button cancel = button("Cancelar", false); cancel.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { d.dismiss(); } }); body.addView(cancel);
        d.show();
    }
    void showQrScanner() {
        if (checkSelfPermission("android.permission.CAMERA") != PackageManager.PERMISSION_GRANTED) { requestQrScan(); return; }
        screen = "scan"; tab = "add"; openChatId = null; statusView = null;
        LinearLayout root = new LinearLayout(this); root.setOrientation(LinearLayout.VERTICAL); root.setBackgroundColor(BG);
        root.setPadding(dp(16), dp(14), dp(16), dp(18));
        root.addView(header());
        TextView title = text("Escanear QR", 24, FG, true); title.setPadding(0, dp(18), 0, dp(4)); root.addView(title);
        root.addView(text("Aponte a câmera para o QR do convite KONEX do contato.", 14, MUT, false));
        FrameLayout frame = new FrameLayout(this); frame.setBackground(round(CARD, 26, LINE)); frame.setPadding(dp(8), dp(8), dp(8), dp(8));
        LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(-1, 0, 1); flp.setMargins(0, dp(14), 0, dp(10)); frame.setLayoutParams(flp);
        qrPreview = new TextureView(this);
        qrPreview.setClipToOutline(true);
        qrPreview.setOutlineProvider(new ViewOutlineProvider() { public void getOutline(View v, Outline o) { o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), dp(20)); } });
        qrPreview.setSurfaceTextureListener(new TextureView.SurfaceTextureListener() {
            public void onSurfaceTextureAvailable(SurfaceTexture surface, int width, int height) { if ("scan".equals(screen)) startQrCamera(surface); }
            public void onSurfaceTextureSizeChanged(SurfaceTexture surface, int width, int height) {}
            public boolean onSurfaceTextureDestroyed(SurfaceTexture surface) { stopQrCamera(); return true; }
            public void onSurfaceTextureUpdated(SurfaceTexture surface) {}
        });
        frame.addView(qrPreview, new FrameLayout.LayoutParams(-1, -1));
        View guide = new View(this); guide.setBackground(round(Color.TRANSPARENT, 22, FG));
        FrameLayout.LayoutParams glp = new FrameLayout.LayoutParams(dp(250), dp(250)); glp.gravity = Gravity.CENTER; glp.setMargins(dp(8), dp(8), dp(8), dp(8));
        frame.addView(guide, glp);
        root.addView(frame);
        qrStatus = text("Procurando o QR...", 14, MUT, false); qrStatus.setGravity(Gravity.CENTER); root.addView(qrStatus);
        Button code = button("Adicionar pelo código", false); code.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { stopQrCamera(); showAdd(); addDialog(); } }); root.addView(code);
        Button cancel = button("Cancelar", false); cancel.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { stopQrCamera(); showAdd(); } }); root.addView(cancel);
        setContentView(root);
        if (qrPreview.isAvailable()) startQrCamera(qrPreview.getSurfaceTexture());
    }
    synchronized void startQrCamera(SurfaceTexture surface) {
        if (qrCamera != null || surface == null || !"scan".equals(screen)) return;
        try {
            int cameraId = -1; Camera.CameraInfo info = new Camera.CameraInfo();
            for (int i = 0; i < Camera.getNumberOfCameras(); i++) { Camera.getCameraInfo(i, info); if (info.facing == Camera.CameraInfo.CAMERA_FACING_BACK) { cameraId = i; break; } }
            qrCamera = cameraId >= 0 ? Camera.open(cameraId) : Camera.open();
            Camera.Parameters params = qrCamera.getParameters();
            Camera.Size best = null;
            for (Camera.Size size : params.getSupportedPreviewSizes()) {
                if (size.width < 640 || size.height < 480) continue;
                if (best == null || Math.abs(size.width - 1280) + Math.abs(size.height - 720) < Math.abs(best.width - 1280) + Math.abs(best.height - 720)) best = size;
            }
            if (best != null) params.setPreviewSize(best.width, best.height);
            params.setPreviewFormat(ImageFormat.NV21);
            List<String> focus = params.getSupportedFocusModes();
            if (focus != null && focus.contains(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE)) params.setFocusMode(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE);
            else if (focus != null && focus.contains(Camera.Parameters.FOCUS_MODE_AUTO)) params.setFocusMode(Camera.Parameters.FOCUS_MODE_AUTO);
            qrCamera.setParameters(params);
            int rotation = getWindowManager().getDefaultDisplay().getRotation();
            int degrees = rotation == Surface.ROTATION_90 ? 90 : rotation == Surface.ROTATION_180 ? 180 : rotation == Surface.ROTATION_270 ? 270 : 0;
            if (cameraId >= 0) Camera.getCameraInfo(cameraId, info);
            int displayOrientation = info.facing == Camera.CameraInfo.CAMERA_FACING_FRONT
                ? (360 - ((info.orientation + degrees) % 360)) % 360
                : (info.orientation - degrees + 360) % 360;
            qrCamera.setDisplayOrientation(displayOrientation);
            qrCamera.setPreviewTexture(surface);
            qrScanning = true; qrDecoding = false;
            qrCamera.setPreviewCallback(new Camera.PreviewCallback() {
                public void onPreviewFrame(final byte[] data, Camera camera) {
                    if (!qrScanning || qrDecoding || data == null) return;
                    final Camera.Size size;
                    try { size = camera.getParameters().getPreviewSize(); } catch (Exception e) { return; }
                    final byte[] copy = Arrays.copyOf(data, data.length);
                    qrDecoding = true;
                    pool.execute(new Runnable() { public void run() {
                        try { decodeQrFrame(copy, size.width, size.height); }
                        finally { qrDecoding = false; }
                    }});
                }
            });
            qrCamera.startPreview();
            if (qrStatus != null) qrStatus.setText("Procurando o QR...");
        } catch (Exception e) {
            stopQrCamera();
            if (qrStatus != null) qrStatus.setText("Não foi possível abrir a câmera. Use o código do convite.");
            toast("Não foi possível abrir a câmera");
        }
    }
    synchronized void stopQrCamera() {
        qrScanning = false;
        if (qrCamera != null) {
            try { qrCamera.setPreviewCallback(null); } catch (Exception ignored) {}
            try { qrCamera.stopPreview(); } catch (Exception ignored) {}
            try { qrCamera.release(); } catch (Exception ignored) {}
            qrCamera = null;
        }
    }
    String tryDecodeQr(byte[] data, int width, int height) {
        try {
            PlanarYUVLuminanceSource source = new PlanarYUVLuminanceSource(data, width, height, 0, 0, width, height, false);
            MultiFormatReader reader = new MultiFormatReader();
            Map<DecodeHintType, Object> hints = new EnumMap<DecodeHintType, Object>(DecodeHintType.class);
            hints.put(DecodeHintType.POSSIBLE_FORMATS, Collections.singletonList(BarcodeFormat.QR_CODE));
            hints.put(DecodeHintType.TRY_HARDER, Boolean.TRUE);
            reader.setHints(hints);
            Result result = reader.decodeWithState(new BinaryBitmap(new HybridBinarizer(source)));
            return result == null ? null : result.getText();
        } catch (Exception e) { return null; }
    }
    void decodeQrFrame(byte[] data, int width, int height) {
        if (!qrScanning) return;
        String decoded = tryDecodeQr(data, width, height);
        if (decoded == null) {
            byte[] rotated = new byte[width * height];
            for (int y = 0; y < height; y++) for (int x = 0; x < width; x++) rotated[x * height + (height - 1 - y)] = data[y * width + x];
            decoded = tryDecodeQr(rotated, height, width);
        }
        if (decoded == null || !qrScanning) return;
        final String value = decoded.trim();
        runOnUiThread(new Runnable() { public void run() {
            if (!"scan".equals(screen) || !qrScanning) return;
            JSONObject c = parseInvite(value);
            if (c == null) {
                long now = System.currentTimeMillis();
                if (now - qrLastInvalidAt > 2500) {
                    qrLastInvalidAt = now;
                    if (qrStatus != null) qrStatus.setText("Este QR não é um convite KONEX válido.");
                    toast("QR não é um convite KONEX válido");
                }
                return;
            }
            stopQrCamera();
            toast(contactName(c) + ": adição concluída pelo QR");
            showChat(c, true); connect(c);
        }});
    }

    void inviteDialog() {
        LinearLayout body = new LinearLayout(this); body.setOrientation(LinearLayout.VERTICAL); body.setGravity(Gravity.CENTER_HORIZONTAL);
        ImageView q = new ImageView(this); q.setImageBitmap(qr(inviteCode())); q.setBackground(round(FG, 18, 0)); q.setPadding(dp(10), dp(10), dp(10), dp(10));
        body.addView(q, new LinearLayout.LayoutParams(dp(280), dp(280)));
        TextView note = text("O contato pode escanear este QR em Adicionar pessoa ou usar o código abaixo.", 13, MUT, false);
        note.setGravity(Gravity.CENTER); body.addView(note);
        final AlertDialog d = houseDialog("Seu convite", body);
        Button copy = button("Copiar código do convite", true); copy.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { copy("convite", inviteCode()); toast("Convite copiado"); } }); body.addView(copy);
        Button share = button("Compartilhar convite", false); share.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
            Intent i = new Intent(Intent.ACTION_SEND); i.setType("text/plain"); i.putExtra(Intent.EXTRA_TEXT, inviteCode()); startActivity(Intent.createChooser(i, "Compartilhar convite"));
        }}); body.addView(share);
        Button close = button("Fechar", false); close.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { d.dismiss(); } }); body.addView(close);
        d.show();
    }
    void addDialog() {
        LinearLayout body = new LinearLayout(this); body.setOrientation(LinearLayout.VERTICAL);
        final EditText code = input("Cole o código KONEX1:..."); code.setMinLines(3); body.addView(code);
        final AlertDialog d = houseDialog("Adicionar contato", body);
        Button add = button("Adicionar e conectar", true); add.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
            JSONObject c = parseInvite(code.getText().toString());
            if (c == null) { toast("Código inválido ou correspondente ao seu próprio convite"); return; }
            d.dismiss(); showChat(c, true); connect(c);
        }}); body.addView(add);
        Button close = button("Cancelar", false); close.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { d.dismiss(); } }); body.addView(close);
        d.show();
    }
    void addressDialog(final JSONObject c) {
        LinearLayout body = new LinearLayout(this); body.setOrientation(LinearLayout.VERTICAL);
        body.addView(text("Na mesma rede, é usado o IP local do convite. Em redes diferentes, um relay público repassa a conversa criptografada, sem conta. Um endereço público acessível ou VPN também pode ser usado para a conexão direta.", 14, MUT, false));
        final EditText ip = input("IP ou nome público"); ip.setText(c.optString("ip")); body.addView(ip);
        final EditText port = input("Porta"); port.setInputType(InputType.TYPE_CLASS_NUMBER); port.setText(String.valueOf(c.optInt("port", PORT))); body.addView(port);
        final AlertDialog d = houseDialog("Endereço de conexão direta", body);
        Button save = button("Salvar e tentar conexão direta", true); save.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
            try { int p = Integer.parseInt(port.getText().toString().trim());
                JSONObject updated = upsertContact(c.optString("pub"), c.optString("name"), ip.getText().toString().trim(), p, c.optString("photo"));
                d.dismiss(); showChat(updated, true); connect(updated);
            } catch (Exception e) { toast("Porta inválida"); }
        }}); body.addView(save);
        Button close = button("Cancelar", false); close.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { d.dismiss(); } }); body.addView(close);
        d.show();
    }
    void profileDialog() {
        LinearLayout body = new LinearLayout(this); body.setOrientation(LinearLayout.VERTICAL);
        FrameLayout photoWrap = new FrameLayout(this);
        LinearLayout.LayoutParams photoLp = new LinearLayout.LayoutParams(dp(118), dp(118));
        photoLp.gravity = Gravity.CENTER_HORIZONTAL; photoLp.setMargins(0, dp(2), 0, dp(12));
        photoWrap.setLayoutParams(photoLp);
        View current = avatar(profileName(), profilePhoto(), 112);
        FrameLayout.LayoutParams currentLp = new FrameLayout.LayoutParams(dp(112), dp(112));
        currentLp.gravity = Gravity.TOP | Gravity.LEFT;
        photoWrap.addView(current, currentLp);
        FrameLayout badge = new FrameLayout(this);
        badge.setBackground(round(FG, 999, BG));
        badge.setContentDescription("Editar foto de perfil");
        FrameLayout.LayoutParams badgeLp = new FrameLayout.LayoutParams(dp(40), dp(40));
        badgeLp.gravity = Gravity.BOTTOM | Gravity.RIGHT;
        photoWrap.addView(badge, badgeLp);
        PencilIcon pencil = new PencilIcon(this);
        FrameLayout.LayoutParams pencilLp = new FrameLayout.LayoutParams(dp(23), dp(23));
        pencilLp.gravity = Gravity.CENTER;
        badge.addView(pencil, pencilLp);
        body.addView(photoWrap);
        final EditText name = input("Seu nome"); name.setSingleLine(true);
        name.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_VARIATION_PERSON_NAME
                | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        name.setText(profileName()); name.setSelection(name.getText().length()); body.addView(name);
        final AlertDialog d = houseDialog("Seu perfil", body);
        View.OnClickListener choosePhoto = new View.OnClickListener() { public void onClick(View v) {
            Intent i = new Intent(Intent.ACTION_GET_CONTENT); i.setType("image/*");
            i.addCategory(Intent.CATEGORY_OPENABLE);
            startActivityForResult(i, 42); d.dismiss();
        }};
        photoWrap.setOnClickListener(choosePhoto);
        badge.setOnClickListener(choosePhoto);
        Button save = button("Salvar nome", true); save.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
            String n = name.getText().toString().trim();
            if (n.isEmpty()) { toast("Adicione seu nome para salvar o perfil"); name.requestFocus(); return; }
            if (!prefs.edit().putString("name", n).commit()) {
                toast("Não foi possível salvar seu nome neste aparelho");
                return;
            }
            onboardingNameDraft = n;
            broadcastProfile(); d.dismiss(); showSettings();
        }}); body.addView(save);
        Button close = button("Fechar", false); close.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { d.dismiss(); } }); body.addView(close);
        d.show();
    }
    void broadcastProfile() {
        pool.execute(new Runnable() { public void run() {
            for (Conn conn : conns.values()) try { JSONObject p = new JSONObject(); p.put("kind", "profile"); p.put("name", profileName()); p.put("photo", sharePhotoOn() ? profilePhoto() : ""); p.put("photoHash", myPhotoHash()); sendEncrypted(conn, p); } catch (Exception ignored) {}
            JSONArray all = contacts();
            for (int i = 0; i < all.length(); i++) { JSONObject c = all.optJSONObject(i);
                if (c != null && !c.optBoolean("blocked")) sendRelayHello(c.optString("id"), true); }
        }});
    }
    Bitmap loadBitmapForCrop(Uri uri) throws Exception {
        int orientation = android.media.ExifInterface.ORIENTATION_NORMAL;
        InputStream exifIn = getContentResolver().openInputStream(uri);
        if (exifIn != null) {
            try { orientation = new android.media.ExifInterface(exifIn).getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, orientation); }
            catch (Exception ignored) {}
            exifIn.close();
        }
        BitmapFactory.Options bounds = new BitmapFactory.Options(); bounds.inJustDecodeBounds = true;
        InputStream boundsIn = getContentResolver().openInputStream(uri);
        BitmapFactory.decodeStream(boundsIn, null, bounds);
        if (boundsIn != null) boundsIn.close();
        int sample = 1;
        while (Math.max(bounds.outWidth, bounds.outHeight) / sample > 2048) sample *= 2;
        BitmapFactory.Options options = new BitmapFactory.Options(); options.inSampleSize = sample;
        InputStream in = getContentResolver().openInputStream(uri);
        Bitmap bitmap = BitmapFactory.decodeStream(in, null, options);
        if (in != null) in.close();
        if (bitmap == null) throw new IOException("foto ilegível");
        Matrix matrix = new Matrix();
        if (orientation == android.media.ExifInterface.ORIENTATION_ROTATE_90) matrix.postRotate(90);
        else if (orientation == android.media.ExifInterface.ORIENTATION_ROTATE_180) matrix.postRotate(180);
        else if (orientation == android.media.ExifInterface.ORIENTATION_ROTATE_270) matrix.postRotate(270);
        else if (orientation == android.media.ExifInterface.ORIENTATION_FLIP_HORIZONTAL) matrix.postScale(-1, 1);
        else if (orientation == android.media.ExifInterface.ORIENTATION_FLIP_VERTICAL) matrix.postScale(1, -1);
        if (!matrix.isIdentity()) bitmap = Bitmap.createBitmap(bitmap, 0, 0, bitmap.getWidth(), bitmap.getHeight(), matrix, true);
        return bitmap;
    }
    void cropPhotoDialog(Bitmap bitmap) {
        LinearLayout body = new LinearLayout(this); body.setOrientation(LinearLayout.VERTICAL);
        body.addView(text("Arraste a foto para posicionar. Use o gesto de pinça ou a barra para ajustar o zoom.", 14, MUT, false));
        final CropView crop = new CropView(bitmap);
        int widthDp = Math.round(getResources().getDisplayMetrics().widthPixels / getResources().getDisplayMetrics().density);
        int cropDp = Math.max(240, Math.min(360, widthDp - 76));
        LinearLayout.LayoutParams cropLp = new LinearLayout.LayoutParams(dp(cropDp), dp(cropDp));
        cropLp.gravity = Gravity.CENTER_HORIZONTAL; cropLp.setMargins(0, dp(12), 0, dp(8));
        body.addView(crop, cropLp);
        final TextView zoomLabel = text("Zoom 100%", 13, MUT, false);
        zoomLabel.setGravity(Gravity.CENTER); body.addView(zoomLabel);
        final SeekBar zoom = new SeekBar(this);
        zoom.setMax(300); zoom.setProgress(0);
        zoom.setProgressTintList(android.content.res.ColorStateList.valueOf(FG));
        zoom.setThumbTintList(android.content.res.ColorStateList.valueOf(FG));
        zoom.setLayoutParams(new LinearLayout.LayoutParams(-1, dp(48)));
        body.addView(zoom);
        final boolean[] syncing = new boolean[]{false};
        crop.zoomChanged = new Runnable() { public void run() {
            syncing[0] = true;
            zoom.setProgress(Math.round((crop.zoom - 1f) * 100f));
            zoomLabel.setText("Zoom " + Math.round(crop.zoom * 100f) + "%");
            syncing[0] = false;
        }};
        zoom.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                if (fromUser && !syncing[0]) crop.setZoom(1f + progress / 100f, crop.getWidth() / 2f, crop.getHeight() / 2f);
            }
            public void onStartTrackingTouch(SeekBar bar) {}
            public void onStopTrackingTouch(SeekBar bar) {}
        });
        final AlertDialog d = houseDialog("Ajustar foto de perfil", body);
        Button reset = button("Centralizar novamente", false);
        reset.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { crop.reset(); } });
        body.addView(reset);
        Button save = button("Salvar foto", true);
        save.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
            try {
                Bitmap small = crop.croppedBitmap();
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                small.compress(Bitmap.CompressFormat.JPEG, 84, out);
                // Commit síncrono pelo mesmo motivo do nome: foto
                // editada fica gravada antes de atualizar/fechar.
                if (!prefs.edit().putString("photo", b64(out.toByteArray())).commit())
                    throw new IOException("não foi possível gravar a foto");
                broadcastProfile(); d.dismiss(); toast("Foto atualizada"); showSettings();
            } catch (Exception e) { toast("Não foi possível salvar a foto"); }
        }});
        body.addView(save);
        Button cancel = button("Cancelar", false);
        cancel.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { d.dismiss(); profileDialog(); } });
        body.addView(cancel);
        d.show();
    }
    @Override protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (res != RESULT_OK || data == null) return;
        if (req == 42 && data.getData() != null) {
            try { cropPhotoDialog(loadBitmapForCrop(data.getData())); }
            catch (Exception e) { toast("Não foi possível ler a foto"); showSettings(); }
        } else if (req == 55 && data.getData() != null) {
            saveChatBgImage(data.getData());
        } else if ((req == 51 || req == 52 || req == 53) && data.getData() != null && openChatId != null) {
            preparePendingMedia(openChatId, req == 51 ? "photo" : req == 52 ? "video" : "document", data.getData());
        } else if (req == 54) {
            ArrayList<Uri> uris = new ArrayList<Uri>();
            if (data.getClipData() != null) {
                for (int i = 0; i < data.getClipData().getItemCount(); i++)
                    uris.add(data.getClipData().getItemAt(i).getUri());
            } else if (data.getData() != null) uris.add(data.getData());
            if (uris.isEmpty()) return;
            boolean zip = false;
            for (Uri uri : uris) {
                String name = queryName(uri);
                String mime = getContentResolver().getType(uri);
                if ((name != null && name.toLowerCase(Locale.getDefault()).endsWith(".zip"))
                        || "application/zip".equals(mime)) zip = true;
            }
            if (zip && uris.size() == 1) importStickerZip(uris.get(0));
            else importStickerFiles(uris);
        }
    }
    void copy(String label, String value) { ((ClipboardManager) getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText(label, value)); }

    // ---------- atualização pelo GitHub ----------
    String appVersionName() {
        try { return getPackageManager().getPackageInfo(getPackageName(), 0).versionName; }
        catch (Exception e) { return "0"; }
    }
    int appVersionCode() {
        try { return getPackageManager().getPackageInfo(getPackageName(), 0).versionCode; }
        catch (Exception e) { return 0; }
    }
    String updateStatusText() {
        if (pendingDownloadedApk() != null)
            return "Atualização v" + prefs.getString("update_pending_version", "")
                    + "-teste já baixada e verificada. Toque em Instalar atualização.";
        String ver = prefs.getString("update_avail_version", "");
        if (!ver.isEmpty() && UpdateCheckReceiver.compareVersions(ver, appVersionName()) > 0)
            return "Atualização v" + ver + "-teste disponível no GitHub (protótipo em testes).";
        return "O KONEX verifica atualizações no GitHub 2 vezes ao dia e notifica neste aparelho. "
                + "Também é possível buscar agora no botão abaixo. Versão atual: v"
                + appVersionName() + ".";
    }
    void openUpdateFromNotification() {
        showSettings();
        String ver = prefs.getString("update_avail_version", "");
        String url = prefs.getString("update_avail_url", "");
        if (pendingDownloadedApk() == null && !ver.isEmpty() && !url.isEmpty()
                && UpdateCheckReceiver.compareVersions(ver, appVersionName()) > 0)
            showUpdateDialog(ver, prefs.getLong("update_avail_size", 0),
                    prefs.getString("update_avail_body", ""), url,
                    prefs.getString("update_avail_name", ""));
    }
    void cleanupUpdateCache() {
        try {
            UpdateInstaller.abandonOwnSessions(this);
            if (updateDownloading.get()) return;
            File valid = pendingDownloadedApk();
            File[] files = new File(getCacheDir(), "updates").listFiles();
            if (files == null) return;
            for (File x : files) {
                if (valid != null && x.getAbsolutePath().equals(valid.getAbsolutePath()))
                    continue;
                try { x.delete(); } catch (Exception ignored) {}
            }
        } catch (Exception ignored) {}
    }
    void maybeSilentUpdateCheck() {
        long last = prefs.getLong("update_last_check", 0);
        pendingDownloadedApk();
        if (System.currentTimeMillis() - last < UpdateCheckReceiver.CHECK_MS) return;
        checkForUpdate(false);
    }
    String versionFromApkName(String name) {
        return UpdateNotifier.versionFromApkName(name);
    }
    // APK baixado só vale se for mesmo o KONEX, versão maior que a
    // instalada e zip íntegro: versão real vem do arquivo, nunca do cache.
    boolean apkCompativel(File f) {
        try {
            android.content.pm.PackageInfo info = getPackageManager()
                    .getPackageArchiveInfo(f.getAbsolutePath(), 0);
            if (info == null || !getPackageName().equals(info.packageName)) return false;
            if (info.versionCode <= appVersionCode()) return false;
            java.util.zip.ZipFile zip = new java.util.zip.ZipFile(f);
            boolean temDex = zip.getEntry("classes.dex") != null;
            zip.close();
            return temDex;
        } catch (Exception e) { return false; }
    }
    void clearPendingUpdate() {
        prefs.edit().remove("update_pending_version").remove("update_pending_name")
                .remove("update_pending_url").apply();
        pendingUpdateFile = null;
    }
    void clearCachedUpdate() {
        prefs.edit().remove("update_avail_version").remove("update_avail_size")
                .remove("update_avail_body").remove("update_avail_url")
                .remove("update_avail_name").apply();
    }
    File pendingDownloadedApk() {
        if (prefs == null) return null;
        String name = prefs.getString("update_pending_name", "");
        File dir = new File(getCacheDir(), "updates");
        File f = name.isEmpty() ? null : new File(dir, name);
        if (f == null || !f.exists() || f.length() == 0) {
            File[] files = dir.listFiles();
            if (files != null) for (File x : files) {
                if (x.getName().toLowerCase(Locale.US).endsWith(".apk")
                        && x.length() > 0) { f = x; name = x.getName(); break; }
            }
            if (f == null || !f.exists()) return null;
        }
        String ver = versionFromApkName(name);
        if (!apkCompativel(f) || ver.isEmpty()
                || UpdateCheckReceiver.compareVersions(ver, appVersionName()) <= 0) {
            try { f.delete(); } catch (Exception ignored) {}
            clearPendingUpdate();
            return null;
        }
        prefs.edit().putString("update_pending_version", ver)
                .putString("update_pending_name", name).apply();
        pendingUpdateFile = f;
        pendingUpdateUrl = prefs.getString("update_pending_url", "");
        return f;
    }
    void refreshUpdateButton() {
        if (updateButton == null) return;
        boolean buscando = checkingUpdate && checkingUpdateManual;
        boolean baixando = updateDownloading.get();
        updateButton.setEnabled(!buscando && !baixando);
        updateButton.setClickable(!buscando && !baixando);
        updateButton.setAlpha(buscando || baixando ? 0.55f : 1f);
        if (buscando) updateButton.setText("Buscando atualização…");
        else if (baixando) updateButton.setText("Baixando atualização…");
        else if (pendingDownloadedApk() != null)
            updateButton.setText("Instalar atualização");
        else if (!updateButtonResult.isEmpty())
            updateButton.setText(updateButtonResult);
        else {
            String ver = prefs.getString("update_avail_version", "");
            updateButton.setText(!ver.isEmpty()
                    && UpdateCheckReceiver.compareVersions(ver, appVersionName()) > 0
                    ? "Atualização v" + ver + "-teste disponível"
                    : "Buscar atualizações");
        }
        if (updateStatusView != null && !buscando)
            updateStatusView.setText(updateStatusText());
    }
    void showUpdateButtonResult(String texto) {
        updateHandler.removeCallbacks(clearUpdateButtonResult);
        updateButtonResult = texto;
        refreshUpdateButton();
        updateHandler.postDelayed(clearUpdateButtonResult, 6000);
    }
    void onUpdateButtonPressed() {
        if (checkingUpdate || updateDownloading.get()) return;
        updateHandler.removeCallbacks(clearUpdateButtonResult);
        updateButtonResult = "";
        if (pendingDownloadedApk() != null) {
            if (canInstallPackages()) launchUpdateInstaller();
            else requestInstallPermission();
            return;
        }
        String ver = prefs.getString("update_avail_version", "");
        String url = prefs.getString("update_avail_url", "");
        if (!ver.isEmpty() && !url.isEmpty()
                && UpdateCheckReceiver.compareVersions(ver, appVersionName()) > 0) {
            showUpdateButtonResult("Atualização v" + ver + "-teste disponível");
            showUpdateDialog(ver, prefs.getLong("update_avail_size", 0),
                    prefs.getString("update_avail_body", ""), url,
                    prefs.getString("update_avail_name", ""));
            return;
        }
        clearCachedUpdate();
        checkForUpdate(true);
    }
    void checkForUpdate(final boolean manual) {
        if (checkingUpdate) return;
        checkingUpdate = true; checkingUpdateManual = manual;
        if (manual) {
            updateHandler.removeCallbacks(clearUpdateButtonResult);
            updateButtonResult = "";
            if (updateStatusView != null)
                updateStatusView.setText("Buscando atualização no GitHub…");
            refreshUpdateButton();
        }
        new Thread(new Runnable() { public void run() {
            String[] best = null; String body = ""; boolean ok = false;
            try {
                HttpURLConnection c = (HttpURLConnection)
                        new URL(UpdateCheckReceiver.REPO_API).openConnection();
                c.setConnectTimeout(10000); c.setReadTimeout(10000);
                c.setRequestProperty("Accept", "application/vnd.github+json");
                c.setRequestProperty("User-Agent", "KONEX/" + appVersionName() + " (Android)");
                if (c.getResponseCode() == 200) {
                    BufferedReader r = new BufferedReader(
                            new InputStreamReader(c.getInputStream(), "UTF-8"));
                    StringBuilder sb = new StringBuilder(); String linha;
                    while ((linha = r.readLine()) != null) sb.append(linha);
                    r.close();
                    JSONObject j = new JSONObject(sb.toString());
                    body = j.optString("body", "");
                    best = UpdateCheckReceiver.bestAsset(j);
                    ok = true;
                }
            } catch (Exception ignored) {}
            final String[] fBest = best; final String fBody = body; final boolean fOk = ok;
            runOnUiThread(new Runnable() { public void run() {
                checkingUpdate = false; checkingUpdateManual = false;
                if (!fOk) {
                    if (manual) {
                        if (updateStatusView != null) updateStatusView.setText(
                                "Não foi possível buscar atualizações agora. Verifique sua conexão com a internet e tente novamente.");
                        showUpdateButtonResult("Não foi possível buscar. Toque para tentar novamente");
                    } else refreshUpdateButton();
                    return;
                }
                prefs.edit().putLong("update_last_check",
                        System.currentTimeMillis()).apply();
                if (fBest != null && UpdateCheckReceiver
                        .compareVersions(fBest[0], appVersionName()) > 0) {
                    prefs.edit().putString("update_avail_version", fBest[0])
                            .putString("update_avail_url", fBest[1])
                            .putString("update_avail_name", fBest[2])
                            .putLong("update_avail_size", Long.parseLong(fBest[3]))
                            .putString("update_avail_body", fBody).apply();
                    if (manual) {
                        showUpdateButtonResult("Atualização v" + fBest[0] + "-teste disponível");
                        showUpdateDialog(fBest[0], Long.parseLong(fBest[3]),
                                fBody, fBest[1], fBest[2]);
                    } else refreshUpdateButton();
                } else {
                    clearCachedUpdate();
                    if (manual) {
                        if (updateStatusView != null) updateStatusView.setText(
                                "Você já está na versão mais recente (v" + appVersionName() + ").");
                        showUpdateButtonResult("Você já está na versão mais recente");
                        return;
                    }
                    refreshUpdateButton();
                }
            }});
        }}, "konex-update-check").start();
    }
    String formatUpdateSize(long bytes) {
        if (bytes <= 0) return "";
        if (bytes < 1024 * 1024) return Math.max(1, Math.round(bytes / 1024f)) + " KB";
        float mb = bytes / (1024f * 1024f);
        return mb < 10 ? String.format(Locale.US, "%.1f MB", mb) : Math.round(mb) + " MB";
    }
    // Janela de atualização da casa: versão, tamanho, novidades,
    // Atualizar depois / Atualizar agora.
    void showUpdateDialog(final String ver, long size, String body,
                          final String url, final String assetName) {
        if (isFinishing()) return;
        LinearLayout cardBody = new LinearLayout(this);
        cardBody.setOrientation(LinearLayout.VERTICAL);
        ImageView logo = image(R.drawable.logo_app, 72);
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(dp(72), -2);
        llp.gravity = Gravity.CENTER_HORIZONTAL; cardBody.addView(logo, llp);
        TextView pill = text("KONEX v" + ver + "-teste", 14, FG, true);
        pill.setGravity(Gravity.CENTER);
        pill.setBackground(round(CARD2, 999, LINE));
        pill.setPadding(dp(14), dp(7), dp(14), dp(7));
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(-2, -2);
        plp.gravity = Gravity.CENTER_HORIZONTAL; plp.setMargins(0, dp(12), 0, 0);
        cardBody.addView(pill, plp);
        TextView sub = text("Nova versão de teste pronta para instalar"
                + (size > 0 ? " · " + formatUpdateSize(size) : "")
                + "\nProtótipo em testes, longe de pronto.", 15, MUT, false);
        sub.setGravity(Gravity.CENTER); sub.setPadding(dp(6), dp(14), dp(6), 0);
        cardBody.addView(sub);
        String notes = body == null ? "" : body.trim();
        if (!notes.isEmpty()) {
            if (notes.length() > 700) notes = notes.substring(0, 700) + "…";
            TextView n = text(notes, 13, MUT, false);
            n.setPadding(dp(4), dp(12), dp(4), 0);
            ScrollView ns = new ScrollView(this); ns.addView(n);
            cardBody.addView(ns, new LinearLayout.LayoutParams(-1, dp(130)));
        }
        final AlertDialog d = houseDialog("Atualização disponível", cardBody);
        Button later = button("Atualizar depois", false);
        later.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { d.dismiss(); } });
        cardBody.addView(later);
        Button now = button("Atualizar agora", true);
        now.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                d.dismiss(); startUpdateDownload(url, assetName, ver,
                        prefs.getLong("update_avail_size", 0));
            } });
        cardBody.addView(now);
        d.show();
    }
    boolean canInstallPackages() {
        if (Build.VERSION.SDK_INT < 26) return true;
        try { return getPackageManager().canRequestPackageInstalls(); }
        catch (Exception e) { return false; }
    }
    void requestInstallPermission() {
        aguardandoPermissaoInstalar = true;
        try {
            toast("Permita a instalação de aplicativos pelo KONEX para concluir a atualização.");
            startActivity(new Intent(android.provider.Settings
                    .ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:" + getPackageName())));
        } catch (Exception ignored) {}
    }
    void startUpdateDownload(final String url, String assetName,
                             final String version, final long expectedSize) {
        if (!updateDownloading.compareAndSet(false, true)) {
            toast("A atualização já está sendo baixada. Aguarde a conclusão.");
            return;
        }
        final String name = (assetName == null || assetName.isEmpty())
                ? "KONEX.v" + version + ".apk" : assetName;
        pendingUpdateUrl = url;
        refreshUpdateButton();
        LinearLayout cardBody = new LinearLayout(this);
        cardBody.setOrientation(LinearLayout.VERTICAL);
        final TextView pct = text("0%", 30, FG, true);
        pct.setGravity(Gravity.CENTER); cardBody.addView(pct);
        final ProgressBar bar = new ProgressBar(this, null,
                android.R.attr.progressBarStyleHorizontal);
        bar.setMax(100);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(-1, -2);
        blp.setMargins(0, dp(14), 0, 0); cardBody.addView(bar, blp);
        final AlertDialog d = houseDialog("Baixando atualização…", cardBody);
        d.setCancelable(false);
        d.show();
        new Thread(new Runnable() { public void run() {
            File part = null; HttpURLConnection c = null;
            try {
                final long cap = expectedSize > 0
                        ? Math.min(expectedSize, UPDATE_MAX_BYTES) : UPDATE_MAX_BYTES;
                if (expectedSize > UPDATE_MAX_BYTES)
                    throw new Exception("atualização maior que o limite esperado para o KONEX");
                File dir = new File(getCacheDir(), "updates");
                if (!dir.exists()) dir.mkdirs();
                File out = new File(dir, name);
                part = new File(dir, name + ".part");
                try { part.delete(); } catch (Exception ignored) {}
                c = (HttpURLConnection) new URL(url).openConnection();
                c.setConnectTimeout(15000); c.setReadTimeout(30000);
                c.setInstanceFollowRedirects(true);
                c.setRequestProperty("User-Agent", "KONEX/" + appVersionName() + " (Android)");
                if (c.getResponseCode() != 200)
                    throw new Exception("HTTP " + c.getResponseCode());
                long total = c.getContentLength();
                if (total > cap)
                    throw new Exception("tamanho anunciado acima do limite");
                InputStream in = c.getInputStream();
                FileOutputStream fos = new FileOutputStream(part);
                byte[] buf = new byte[65536]; long done = 0; int n, lastPct = -1;
                while ((n = in.read(buf)) > 0) {
                    if (done + n > cap) {
                        try { fos.close(); } catch (Exception ignored) {}
                        try { in.close(); } catch (Exception ignored) {}
                        throw new Exception("download excedeu o limite");
                    }
                    fos.write(buf, 0, n); done += n;
                    final int pp = total > 0 ? (int) (done * 100 / total) : -1;
                    final long doneNow = done;
                    if (pp != lastPct) {
                        lastPct = pp;
                        runOnUiThread(new Runnable() { public void run() {
                            if (pp >= 0) { pct.setText(pp + "%"); bar.setProgress(pp); }
                            else pct.setText(formatUpdateSize(doneNow));
                        }});
                    }
                }
                fos.close(); in.close();
                if (total > 0 && done != total) throw new Exception("tamanho incompleto");
                if (expectedSize > 0 && done != expectedSize)
                    throw new Exception("tamanho diferente do GitHub");
                if (!apkCompativel(part)) throw new Exception("arquivo incompatível");
                try { out.delete(); } catch (Exception ignored) {}
                if (!part.renameTo(out)) throw new Exception("não foi possível armazenar o APK");
                part = null; pendingUpdateFile = out;
                prefs.edit().putString("update_pending_version", version)
                        .putString("update_pending_name", name)
                        .putString("update_pending_url", url).apply();
                runOnUiThread(new Runnable() { public void run() {
                    updateDownloading.set(false);
                    try { d.dismiss(); } catch (Exception ignored) {}
                    refreshUpdateButton();
                    if (canInstallPackages()) launchUpdateInstaller();
                    else requestInstallPermission();
                }});
            } catch (final Exception e) {
                if (part != null) try { part.delete(); } catch (Exception ignored) {}
                runOnUiThread(new Runnable() { public void run() {
                    updateDownloading.set(false);
                    try { d.dismiss(); } catch (Exception ignored) {}
                    refreshUpdateButton();
                    showUpdateButtonResult("Não foi possível baixar. Toque para tentar novamente");
                    toast("Não foi possível baixar a atualização. Tente novamente pelo botão no fim da aba de perfil.");
                }});
            } finally {
                if (c != null) try { c.disconnect(); } catch (Exception ignored) {}
            }
        }}, "konex-update-download").start();
    }
    void launchUpdateInstaller() {
        File f = pendingDownloadedApk();
        if (f == null) { refreshUpdateButton(); return; }
        refreshUpdateButton();
        UpdateInstaller.install(this, f);
    }

    String relayLatencies() {
        StringBuilder sb = new StringBuilder();
        for (Relay.Broker b : Relay.BROKERS) {
            Relay.Client cl = relayClients.get(b.label);
            if (sb.length() > 0) sb.append(" ");
            sb.append(b.label).append("=");
            if (cl == null || !cl.connected) sb.append("desconectado");
            else sb.append(cl.latencyMs < 0 ? "sem-medida" : cl.latencyMs + "ms")
                    .append("/pontos").append(cl.scoreMs(System.currentTimeMillis()))
                    .append("/pend").append(cl.pendingAcks())
                    .append("/pen").append(cl.effectivePenaltyMs(System.currentTimeMillis()));
        }
        return sb.toString();
    }
    int pendingCount() {
        int n = 0; JSONArray all = contacts();
        for (int i = 0; i < all.length(); i++) { JSONObject c = all.optJSONObject(i);
            if (c == null) continue; String id = c.optString("id");
            n += ops(id).length();
            JSONArray a = messages(id);
            for (int j = 0; j < a.length(); j++) { JSONObject m = a.optJSONObject(j);
                if (m != null && m.optBoolean("mine")
                        && ("na fila".equals(m.optString("status"))
                        || "enviada".equals(m.optString("status")))) n++; } }
        return n;
    }
    String diagnostic() {
        return "KONEX " + version() + "\naba=" + tab + "\nidentidade=" + prettyId(myId) + "\ndireto=" + localIp() + ":" + PORT +
            "\ncontatos=" + contacts().length() + " conexõesDiretas=" + conns.size() +
            "\ncriptografia=ECDH P-256 + AES-GCM (segredo em cache por contato)\nrelay=" + (relayOn() ? relayStatus + "; público anônimo TLS (HiveMQ/EMQX/ConnectMQ/Mosquitto), conexões persistentes em paralelo com ping/watchdog e reconexão rápida, texto/controle sem esperar PUBACK (mídia espera como fluxo), presença urgente (abrir/fechar/enviar/conectar relay) com nova tentativa curta e registro nas mensagens, rotação de relays por pontuação viva (latência do PUBACK, fila de confirmações pendentes, falha recente e idade da medida): mensagem/controle pelo broker principal mais rápido e um redundante intercalado entre os próximos, com sondagem periódica do broker há mais tempo sem uso; presença urgente pelos 3 melhores pontuados; digitando e pedaço de mídia por 1 broker intercalado entre os próximos do melhor; broker congestionado sai da rotação até a penalidade expirar, recebimento com prioridade para pacote pequeno, hello de rotina a cada 4min com foto até o contato confirmar o recebimento (profile-ack; quem não a possui solicita o perfil), latências=" + relayLatencies() + " pendentes=" + pendingCount() + ", tópico com hash da chave do par, pacote cifrado, sessão limpa, sem armazenamento; relay primeiro, direto oportunista" : "desativado nas configurações; somente conexão direta e fila local") +
            "\naparência=cores dos balões e fundo global ou por conversa, imagem de fundo com escurecimento, contraste automático" +
            "\nchat=cabeçalho online/offline pela presença em primeiro plano, teclado com insets IME estáveis e última mensagem ancorada, status na fila/enviada/entregue/visualizado/ouvido sincronizado no mesmo instante no balão, no cabeçalho embaixo do nome e na prévia da lista de contatos, sem reconstruir a conversa nem esperar o teclado fechar (relógio fila, 1 saída, 2 cinzas entrega, 2 azuis leitura), emojis pela fonte do aparelho e, nos ausentes, pela Noto Color Emoji CBDT incorporada, reações com botão Mais abrindo balão de todos os emojis por categorias laterais e rolagem para baixo (toque longo abre tons de pele), ack por direto+relay e estado sem rebaixar, deslizar em qualquer ponto da linha da mensagem em direção ao centro responde com citação e para fora encaminha (balão próprio: esquerda responde, direita encaminha; balão do contato: direita responde, esquerda encaminha), teclado continua aberto depois de enviar e em reconstrução da mesma conversa (foco/cursor restaurados na hora e IME restaurado com nova tentativa; fechar o teclado não é desfeito pela atualização adiada nem por mensagem nova, foco sozinho não reabre o teclado, teclado abrindo/fechando não reconstrói a página, detecção de teclado também no Android 10), menu da mensagem em balão compacto ancorado, reações visíveis na cápsula embaixo do balão, editar 15min, apagar, selecionar e apagar em lote (voz/mídia/figurinha/documento selecionáveis como texto, controles internos alternam seleção), limpar conversa, opções no canto superior, renomear contato somente localmente, digitando" +
            "\nlayout=" + (wideLandscape() ? "tablet paisagem duas colunas (contatos 380dp + conversa)" : "uma coluna") +
            "\nnavegacao=contatos/mensagens analisados e mantidos em cache (navegar entre abas/conversas não relê o JSON inteiro), foto de perfil e miniatura de mídia em cache, figurinha da conversa aparece primeiro como imagem estática e depois animada, com plano B síncrono para nunca ficar quadrado preto, pedaços de mídia recebidos são conferidos por índice/posição/tamanho (duplicado e fora de ordem não corrompem o arquivo), ordenação dos contatos sem reler mensagens a cada comparação, tocar na aba já aberta não reconstrói a tela, conversa abre nas 120 mensagens recentes com botão para carregar anteriores, gravações de contatos/mensagens/ops agrupadas em rajada, reconexão do relay ao voltar/trocar a rede" +
            "\nconfirmaçõesLeitura=" + (readReceiptsOn() ? "ligadas" : "desligadas") +
            "\nvibração=receber " + (notifVibrateOn() ? "ligada (padrão duplo)" : "desligada") + ", enviar " + (sendVibrateOn() ? "ligada (curta)" : "desligada") + ", gestos " + (gestureVibrateOn() ? "ligados (deslizar, segurar, selecionar e gravar áudio)" : "desligados") +
                        "\nvoz=segurar grava, deslizar cancela, subir trava, onda, velocidade 1x/1,5x/2x, ouvido, gravação AAC 48kHz/96kbps mono (anteriormente 22050Hz/32kbps)" +
            "\nfigurinhas=aba Todas primeiro, Favoritas depois, Recentes e pacotes (ícone da bandeja é a primeira figurinha do pacote); grade virtualizada com miniaturas decodificadas no tamanho da célula, cache em memória e cache persistente de miniaturas em disco (reabrir o aplicativo não decodifica as originais de novo), ícones dos pacotes em fila separada de baixa prioridade, lista e primeiras miniaturas pré-carregadas ao entrar na conversa, lista em cache por aba, ordenada pela data da figurinha (mais novas em cima, mais antigas embaixo; importação do zip guarda a data original); tocar em uma figurinha da conversa abre balão compacto ancorado para salvar nos favoritos, encaminhar ou responder; importação de .webp e de .zip grande em streaming, pacotes de 30, progresso e cancelar" +
            "\nmidia=seletor de anexo em balão compacto ancorado no clipe (celular e tablet), foto/vídeo/documento com legenda, prévia, progresso real (arquivo completo no aparelho remove o indicador de carregamento e exibe a miniatura no local, mesmo com o teclado aberto) e cancelamento, até 100 MB no direto e 32 MB pelo relay" +
                        "\npresença=online imediato ao abrir/enviar/conectar (urgente por direto+3 relays melhor pontuados, retry 0,7s/2,2s, sessão+sequência contra pacote atrasado), online no cabeçalho e indicador verde somente com o KONEX aberto em primeiro plano, offline fora de primeiro plano; segundo plano, conexão direta e relay não ativam o indicador; presença em memória atualizada por qualquer pacote válido, leitura na conversa prova online, presença urgente QoS 1 pelos 3 relays melhor pontuados na rotação, heartbeat 12s, sem confirmação o estado expira em 35s; esta tela=" + (appForeground ? "aberta" : "fora de primeiro plano") +
            "\nsegundoPlano=" + (backgroundEnabled() ? "serviço em primeiro plano remoteMessaging ativado, aviso oculto com o aplicativo aberto e mínimo silencioso com o aplicativo fechado, processo sem interface na inicialização do aparelho, após atualização e em reinícios" : "desativado; recebimento somente com o aplicativo aberto") +
            "\nnotificações=" + (notifOn() ? "ligadas" : "desligadas") +
            " nome=" + notifNameOn() + " prévia=" + notifPreviewOn() + " foto=" + notifPhotoOn() +
            " permitidasAndroid=" + notificationsAllowed() + " ultima=" + lastNotificationResult +
            "\natualização=GitHub thianmatos/KONEX, busca automática 2x/dia e manual no último botão da aba de perfil, janela de atualização com download e instalação dentro do aplicativo, protótipo em testes longe de pronto" +
            "\nperfil=nome " + (hasProfileName() ? "configurado" : "pendente; o primeiro uso solicita o nome de perfil, sem nome padrão")
            + ", foto " + (profilePhoto().isEmpty() ? "sem foto" : "configurada")
            + "; nome/foto editados são gravados com commit síncrono e preservados na atualização por cima" +
            "\npermissõesIniciais=" + (prefs.getBoolean("onboardingPermissionsDone", false) ? "configuração inicial concluída" : "configuração inicial pendente")
            + "; notificaçõesAndroid=" + (notificationsAllowed() ? "permitidas" : "bloqueadas")
            + "; avisoPermanente=" + backgroundChannelStateText() +
            "\nrecebimento=sem FCM/conta: serviço em primeiro plano mantém relay/conexão direta com o aplicativo fechado e notifica mensagens novas (ícone da barra: logo do KONEX; abrir a conversa remove a notificação); aviso mínimo sem conteúdo visível e de importância mínima com o aplicativo fechado é exigência do Android sem FCM (oculto com o aplicativo aberto; alguns aparelhos podem exibi-lo na cortina; é possível desativar somente a categoria Recebimento em segundo plano nas configurações, sem perder Mensagens); forçar a parada ou desativar nas configurações faz o recebimento ocorrer somente ao abrir o aplicativo" + "\nescanearQR=" + (checkSelfPermission("android.permission.CAMERA") == PackageManager.PERMISSION_GRANTED ? "câmera liberada" : "câmera não liberada; código continua disponível");
    }
    @Override public void onBackPressed() {
        if (recording) { cancelRecording(); }
        else if ("preview".equals(screen)) {
            JSONObject c = contact(pendingContactId);
            if (pendingFile != null && pendingFile.exists()) pendingFile.delete();
            pendingFile = null;
            if (c != null) showChat(c, false); else showHome();
        }
        else if ("chat".equals(screen) && selectingMessages) {
            stopSelecting();
            JSONObject c = contact(openChatId); if (c != null) showChat(c, false);
        }
        else if ("chat".equals(screen) && stickerPanelOpen) {
            stickerPanelOpen = false;
            JSONObject c = contact(openChatId); if (c != null) showChat(c, false);
        }
        else if ("onboarding".equals(screen)) { finishOnboarding(); }
        else if ("scan".equals(screen)) { stopQrCamera(); showAdd(); }
        else if ("chat".equals(screen) || "add".equals(screen) || "settings".equals(screen)) showHome();
        else super.onBackPressed();
    }
}

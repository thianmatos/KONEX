# KONEX

> ## ⚠️ Protótipo em testes — longe de pronto
>
> **O KONEX ainda não é um aplicativo pronto.** Ele está em fase de testes, pode falhar, atrasar, perder o caminho de uma mensagem ou mudar de comportamento de uma versão pra outra. **Não use como seu mensageiro principal** e não confie nele pra nada urgente ou importante. Quem instalar está ajudando a testar.

Mensageiro Android experimental, sem conta e sem número de telefone. Cada aparelho gera a própria chave de identidade, o convite é por QR/código e as conversas são criptografadas de ponta a ponta (ECDH P-256 + AES-GCM).

By @thianmatos

## Como funciona hoje (em teste)

- **Relay primeiro, direto oportunista:** em redes diferentes, a mensagem cifrada passa por relays públicos e gratuitos (HiveMQ, EMQX, ConnectMQ e Mosquitto) que só repassam o pacote — não leem e não guardam a conversa. Na mesma rede, o direto de aparelho pra aparelho pode assumir.
- **Sem conta:** ninguém se cadastra. Na primeira abertura, cada pessoa adiciona o próprio nome de perfil (não vem nenhum nome preenchido). A identidade é a chave gerada no próprio aparelho; se desinstalar ou apagar os dados, a chave muda.
- **Mecânica parecida com a do WhatsApp**, pra facilitar a adaptação: tiques de enviada/entregue/visualizado, responder e encaminhar deslizando, reações (com botão "Mais" abrindo todos os emojis por categorias), editar/apagar, áudio com trava, figurinhas (importa `.webp` e pacotes `.zip`), foto/vídeo/documento, notificações com foto de quem mandou, presença online só com o app aberto.
- **Atualização pelo GitHub:** o app busca uma versão nova neste repositório 2 vezes ao dia e avisa; também dá pra buscar manualmente no último botão da aba de perfil/configurações. A janela de atualização baixa e instala dentro do próprio app.

## Limites honestos desta fase

- Os relays são públicos, gratuitos e **sem garantia**: podem atrasar, cair ou bloquear. Eles enxergam metadados de conexão (IP, horário, tamanho do pacote), nunca o conteúdo.
- Sem servidor de push (FCM), receber com o app fechado exige um serviço em primeiro plano com um aviso permanente mínimo do Android. Dá pra esconder esse aviso desligando só a categoria "Recebimento em segundo plano" nas configurações de notificação do Android, sem perder as notificações de mensagem.
- Mídia pelo relay vai até 32 MB; no direto, até 100 MB.
- Segurança: a base é criptografia de ponta a ponta com a chave no aparelho, mas **não houve auditoria**. Aparelho roubado/desbloqueado ou convite vazado continuam sendo risco.
- Interface e comportamento ainda estão sendo ajustados em testes em aparelhos reais (celular e tablet).

## Instalação (teste)

Baixe o APK mais recente em [Releases](https://github.com/thianmatos/KONEX/releases) e instale por cima da versão anterior, sem desinstalar, pra manter identidade, nome e foto de perfil já editados, contatos e mensagens. Os dois aparelhos precisam estar na mesma versão pra conversar entre redes diferentes.

## Código

- Pacote: `com.christian.papodireto`
- Android 8.0+ (minSdk 26), targetSdk 34, modo escuro
- QR Code: ZXing core 3.5.3, licença Apache 2.0
- Artes do app e do desenvolvedor fornecidas por Christian Matos, usadas sem redesenho

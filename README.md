# KONEX

> ## ⚠️ Protótipo em testes — longe de pronto
>
> **O KONEX ainda não é um aplicativo pronto.** Está em fase de testes e pode falhar, atrasar, não entregar uma mensagem ou mudar de comportamento entre versões. **Não utilize como mensageiro principal** e não confie nele para assuntos urgentes ou importantes. Quem instala está ajudando a testar.

Mensageiro Android experimental, sem conta e sem número de telefone. Cada aparelho gera a própria chave de identidade, o convite é feito por QR/código e as conversas são criptografadas de ponta a ponta (ECDH P-256 + AES-GCM).

By @thianmatos

## Como funciona hoje (em teste)

- **Relay e conexão direta:** em redes diferentes, a mensagem criptografada é repassada por relays públicos e gratuitos (HiveMQ, EMQX, ConnectMQ e Mosquitto), que não leem nem armazenam o conteúdo. O aplicativo mede a latência e o congestionamento de cada relay e intercala os caminhos menos lentos, evitando temporariamente os congestionados. Na mesma rede, a conexão direta entre aparelhos pode ser utilizada.
- **Sem conta:** não há cadastro. Na primeira abertura, cada pessoa informa o próprio nome de perfil; nenhum nome vem preenchido. A identidade é a chave gerada no aparelho. Se o aplicativo for desinstalado ou os dados forem apagados, a chave muda.
- **Recursos:** confirmações de enviada/entregue/visualizada, responder e encaminhar deslizando, reações (o botão "Mais" abre todos os emojis por categorias), editar/apagar, áudio com trava, figurinhas (importação de `.webp` e pacotes `.zip`), foto/vídeo/documento, notificações com foto de quem enviou e presença online somente com o aplicativo aberto.
- **Atualização pelo GitHub:** o aplicativo verifica novas versões neste repositório 2 vezes ao dia e notifica. Também é possível verificar manualmente no último botão da aba de perfil/configurações. O download e a instalação são feitos dentro do próprio aplicativo.

## Limites desta fase

- Os relays são públicos, gratuitos e **sem garantia**: podem atrasar, ficar indisponíveis ou bloquear conexões. Eles têm acesso a metadados de conexão (IP, horário e tamanho do pacote), nunca ao conteúdo.
- Sem servidor de push (FCM), o recebimento com o aplicativo fechado exige um serviço em primeiro plano com um aviso permanente mínimo do Android. É possível ocultar esse aviso desativando somente a categoria "Recebimento em segundo plano" nas configurações de notificação do Android, sem perder as notificações de mensagem.
- Mídia pelo relay: até 32 MB. Na conexão direta: até 100 MB.
- Segurança: a base é criptografia de ponta a ponta com a chave no aparelho, mas **não houve auditoria**. Aparelho roubado/desbloqueado ou convite vazado continuam sendo riscos.
- Interface e comportamento ainda estão sendo ajustados em testes em aparelhos reais (celular e tablet).

## Instalação (teste)

Baixe o APK mais recente em [Releases](https://github.com/thianmatos/KONEX/releases) e instale por cima da versão anterior, sem desinstalar, para manter identidade, nome e foto de perfil, contatos e mensagens. Os dois aparelhos precisam estar na mesma versão para conversar em redes diferentes.

## Código

- Pacote: `com.christian.papodireto`
- Android 8.0+ (minSdk 26), targetSdk 34, modo escuro
- QR Code: ZXing core 3.5.3, licença Apache 2.0
- Artes do aplicativo e do desenvolvedor fornecidas por Christian Matos, utilizadas sem redesenho

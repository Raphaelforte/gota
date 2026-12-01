# Gota 💧

Uma assistente em forma de gotinha que fica na lateral da tela do seu Android e te ajuda em qualquer app,
usando **a sua própria IA**: a sua assinatura do Claude ou do ChatGPT, ou uma chave de API.

## Como instalar

1. Baixe o `Gota.apk` da [última versão](../../releases/latest) e abra no celular ou tablet (Android 11 ou mais novo, 64 bits).
2. Abra a Gota. Ela instala tudo sozinha em poucos minutos (precisa de internet e de uns 2 GB livres).
3. Siga as telas: seu nome, as permissões e a conta da sua IA. Pronto!

Não é preciso Termux, root nem nenhum comando.

## O que ela faz

- Conversa por texto ou voz, por cima de qualquer app. Arraste a gotinha para o meio da tela para abrir o chat.
- Com o Claude ou o ChatGPT conectados, ela tem "todos os poderes": pesquisa na internet, organiza arquivos e roda programas.
- **Ações com um toque:** "manda no WhatsApp que chego às 8", "marca dentista terça 15h", "me acorda 6:40", "Uber pro aeroporto".
  Ela prepara e mostra um botão; o app certo abre já preenchido e **quem envia ou confirma é você**.
- **Conhece os seus apps:** sabe quais apps você tem (Uber, iFood, Spotify, banco…) e abre o certo, às vezes já no lugar certo.
- **Teclado da Gota:** dite direto em qualquer campo, peça para ela escrever a mensagem ou melhore um texto. Nunca lê campos de senha.
- **Mãos da Gota (opcional):** um complemento que deixa a Gota usar os apps por você (ler a tela, tocar, escrever, rolar,
  ler e responder notificações). Antes de enviar, pagar, comprar, apagar ou mudar uma configuração aparece um cartão
  pedindo a sua permissão, e tocar na gota para tudo na hora. A trava fica no próprio complemento, não na IA.
  Ficam **desligadas por padrão** (veja [Apps de banco](#apps-de-banco)).
- **⏹ Parar e corrigir no meio da resposta:** enquanto ela pensa aparece o botão **Parar**. Se você mandar outra
  mensagem com ela ocupada, escolha **✎ Corrigir agora** (ela para e segue a mesma conversa já com a correção) ou **Esperar**.
- **🔌 Integrações:** conecte a Gota a outros serviços (Notion, Canva, Stripe, Mercado Pago e dezenas de outros, só os oficiais) e escolha,
  gota por gota, se ela pode usar cada um. Veja [Integrações](#integrações).
- **Lembretes e rotinas:** "me lembra do remédio todo dia às 8", "toda sexta me manda um resumo dos e-mails".
- **🔎 O que é isso?** Um toque e a Gota explica a tela (boleto, contrato, mensagem estranha) e avisa quando parece **golpe**.
- **📬 O que perdi?** e **✍️ Responder:** resumo das conversas e respostas sugeridas no seu jeito de escrever (você aprova cada uma).
- **📷 Câmera:** aponte para uma bula, conta, placa ou documento e pergunte.
- **Planilhas e PDFs** feitos pela Gota, com botão para abrir ou compartilhar.
- **✉️ E-mail pelo app do seu celular**, sem senha: a Gota acompanha os e-mails que chegam (Gmail, Outlook, Samsung Email…)
  e, para responder, abre o seu app já preenchido. Para ler a caixa inteira, conecte uma conta com senha de app. Veja [E-mail](#e-mail).
- **Agenda e contatos** do próprio celular (a mesma agenda do seu app de Agenda, inclui a do Google), sem login extra. A Gota consulta e também marca,
  muda ou apaga compromissos, sempre depois do seu toque em **Salvar na agenda** / **Alterar** / **Apagar**.
- **Modo simples:** letra grande, respostas em voz e passo a passo, para quem tem pouca familiaridade com celular.
- **Gota proativa (opcional):** avisa antes dos compromissos e oferece "Copiar" quando chega um código de verificação.
- **Celular bloqueado e botão lateral:** "Falar com a Gota" pelo botão rápido, pelo botão lateral da Samsung ou pelo ícone, no modo seguro.
- **⌚ Relógio (Galaxy Watch e outros):** converse pelas notificações do relógio, falando ou escrevendo.
- 📸 Print da tela (o Android pede sua confirmação a cada print) e ditado.
- Várias gotas com personalidades diferentes, roupinhas, sons e widget.
- Backup num arquivo seu (Drive, e-mail, pendrive), com senha opcional.
- Atualiza sozinha. As atualizações são assinadas digitalmente e o app recusa qualquer coisa sem a assinatura do projeto.

## Apps de banco

Apps de banco bloqueiam o celular ou as transações quando veem um app de Acessibilidade de fora da Play Store ligado.
Por isso as **Mãos da Gota ficam desligadas por padrão** e só ficam ligadas enquanto você usa:

- **Ligar/desligar fácil:** chave "🖐️ Mãos da Gota" nas Configurações da Gota ou o botão rápido "Mãos da Gota" na barra de cima.
- **Enquanto estão ligadas** aparece um aviso fixo lembrando do banco, com o botão **Desligar agora**.
- **Desligam sozinhas** depois de 5 minutos sem uso.
- **Reserva:** se você esquecer e abrir um app de banco, elas tentam se desligar sozinhas. Alguns bancos verificam
  no instante em que abrem, então **desligue antes de abrir o banco**.
- **Se a Gota for desinstalada,** as Mãos se desligam e oferecem desinstalar também.

A Gota sem as Mãos não interfere nos apps de banco.

## Integrações

Em **Configurações › 🔌 Integrações** você conecta a Gota a outros apps e serviços. Elas usam o padrão aberto MCP
(Model Context Protocol), e a lista vem do registro público do MCP.

- **Seus logins e chaves ficam só no aparelho.** O login é feito no navegador, direto no site do serviço; a Gota guarda
  o acesso num arquivo protegido no Linux dela, que **nunca** entra no backup nem no relatório de problemas.
- **Só servidores oficiais.** O catálogo mostra apenas servidores publicados pela própria empresa do serviço (selo
  **✓ oficial**, com o domínio conferido, ex.: `notion.com` para o Notion). Pontes feitas por terceiros não aparecem; para
  algo que não está no catálogo, use **Conectar personalizada** (endereço ou comando, por sua conta).
- **Login:** quase todos entram pelo login no navegador. Alguns serviços não liberam esse login para apps como a Gota:
  o **GitHub** pede um token pessoal (a janela traz o link para criar), e os que não têm nenhum jeito aparecem como indisponíveis.
- **Permissão por gota:** para cada integração e cada gota você escolhe
  - **Não usa:** a gota nem vê a integração (é o padrão);
  - **Só lê:** a gota só recebe as ferramentas de consulta (buscar, listar, ler); qualquer outra é bloqueada pelo cérebro da Gota;
  - **Lê e age:** a gota também pode criar, mudar e apagar coisas no serviço.

  A permissão é aplicada pelo cérebro da Gota, no meio do caminho entre a IA e o serviço, e não depende da IA obedecer.
- Só as gotas do Claude, do ChatGPT e a Automática usam integrações. Remover uma integração apaga o login dela do aparelho.

## E-mail

Em **Configurações › Recursos extras › ✉️ E-mail** há dois jeitos (dá para usar os dois):

**1. Usar o app de e-mail do celular (recomendado, sem senha).** As Mãos da Gota leem as notificações dos apps de e-mail
(Gmail, Outlook, Samsung Email, Yahoo, Proton e qualquer app que abra links `mailto:`) e a Gota guarda no aparelho um
histórico dos e-mails recebidos: remetente, assunto, o começo do texto, horário, app e conta (até 500 e-mails, por 30 dias,
fora do backup). Basta instalar as Mãos e permitir a leitura de notificações; a acessibilidade das Mãos não precisa ficar ligada.
- **Limitação:** a Gota só vê o que apareceu na notificação, e só do que chegou depois de ligado. E-mails antigos e o texto
  completo continuam só no seu app (e nada chega se as notificações do app de e-mail estiverem desligadas).
- **Responder e escrever:** a gota prepara o texto e aparecem os botões **Abrir no app de e-mail / Editar / Descartar**.
  "Abrir no app de e-mail" abre o seu app (de preferência o mesmo em que o e-mail chegou) com destinatário, assunto
  (Re: …) e texto preenchidos; quem toca em Enviar é você. A notificação quase nunca traz o endereço de quem mandou: a
  gota procura nos contatos e, se não achar, você escolhe o destinatário no app.
- A tela mostra se a leitura de notificações está ligada, quais apps de e-mail o celular tem, quantos e-mails estão
  guardados, e tem a chave para parar de guardar e o botão para apagar o histórico.

**2. Acesso completo (opcional): senha de app.** Conecte uma ou mais contas por IMAP/SMTP com uma **senha de app**
(uma senha só para a Gota, criada no site do seu e-mail; a senha principal não é usada) para a Gota ler a caixa inteira.
Não depende de aprovação do Google. A tela mostra o passo a passo e os links de cada provedor, e a Gota **testa o login
antes de salvar**. No Outlook/Hotmail a Microsoft está exigindo login moderno em muitas contas e pode recusar a senha de
app; nesse caso, use o jeito 1.

- **Onde fica a senha:** só no aparelho, num arquivo protegido (modo 600) no Linux da Gota. **Nunca** vai no backup nem no
  relatório. Para cortar o acesso, remova a conta na Gota e apague a senha de app no site do e-mail.
- **Por conta você escolhe:** **Só ler** (resumir, buscar, abrir) ou **Ler e preparar envios**.
- **Nada sai sem você:** responder, escrever, mover ou mandar para a lixeira só *preparam* o pedido; aparecem os botões
  **Abrir no app de e-mail / Enviar pela Gota / Editar / Descartar** (ou **Mover / Apagar**) e só o seu toque executa.
  "Enviar pela Gota" só aparece com a conta em **Ler e preparar envios**. A trava fica no cérebro da Gota.
- No Gmail a busca usa a mesma sintaxe da caixa de pesquisa (`from:`, `has:attachment`…). Gmail e Outlook guardam
  sozinhos a cópia em Enviados; nos outros a Gota guarda.

## Galaxy Watch

Ligue "⌚ Conversar pelo relógio" nas Configurações da Gota. No relógio, toque em "💧 Falar com a Gota" › Responder e fale.
Se não aparecer, no app **Galaxy Wearable › Configurações do relógio › Notificações**: ligue a Gota nas notificações
de apps e ligue "mostrar mesmo com o celular em uso".

## Conta Gota e rede de gotas

Opcional. Em **Configurações › Conta Gota**, crie uma conta para usar a Gota em mais de um aparelho:
- **Sincronização:** gotas, atalhos, preferências, conversas e memória vão trancados com a sua **frase de segurança**
  (cifrados no aparelho; o servidor não consegue abrir). Logins de IA, integrações e e-mail não sincronizam.
- **Rede de gotas:** veja as gotas de cada aparelho e peça algo a uma gota de outro aparelho; os pedidos também vão
  trancados com a frase.
- **Gota na web:** em [getgota.com.br/conta/web](https://getgota.com.br/conta/web/) você conversa com as gotas dos
  seus aparelhos pelo navegador, com a mesma conta e frase. A frase fica só no navegador. Pedido para um aparelho
  desligado fica guardado até 7 dias e é feito quando ele ligar.
- **São duas senhas:** a senha da conta (para entrar) e a frase de segurança (que tranca os dados). Esqueceu a senha?
  Use "Esqueci a senha" com o e-mail e a frase. Esqueceu a frase? Veja em qualquer aparelho que ainda está na conta, em
  "🔑 Ver minha frase de segurança". Sem nenhuma das duas, os dados da nuvem não podem ser recuperados.

## Privacidade

Tudo roda no seu aparelho, e as conversas vão direto para a IA da sua conta. Veja [PRIVACIDADE.md](PRIVACIDADE.md).

## Como funciona por dentro

O app traz um pequeno Linux (Ubuntu oficial, via [PRoot](https://proot-me.github.io/)) que roda dentro da área
privada do próprio app. Nele ficam o "cérebro" (`cerebro/servidor.py`), o Claude Code e o Codex. A parte Android
(`app/`) é a gotinha, o chat e as configurações, e conversa com o cérebro em `127.0.0.1`.

- `app/`: código do app Android (Java, sem bibliotecas externas).
- `cerebro/`: o servidor que roda no Linux do app.
- `conta/`: o servidor opcional da Conta Gota (sincronização, rede de gotas e a Gota na web).
- `maos/`: o complemento opcional "Mãos da Gota" (acessibilidade), que vai dentro do APK e a Gota instala quando você pede.
- `build.sh`: monta o APK (`RELEASE=1 ./build.sh` para a versão de publicar).
- `scripts/publicar-atualizacao.sh`: gera o manifesto de atualização assinado.

Licenças de terceiros: [AVISOS-DE-TERCEIROS.md](AVISOS-DE-TERCEIROS.md). O que mudou em cada versão: [NOVIDADES.md](NOVIDADES.md).

## Licença

Copyright 2026 Raphaelforte. O código da Gota é distribuído sob a [Apache License 2.0](LICENSE) (veja também [NOTICE](NOTICE)). Componentes de terceiros (PRoot, talloc e
libandroid-shmem) mantêm as próprias licenças, listadas em [AVISOS-DE-TERCEIROS.md](AVISOS-DE-TERCEIROS.md).

## Ajuda e contribuições

- Problemas ou ideias: [Issues](../../issues/new/choose).
- Falhas de segurança: relate de forma privada, veja [SECURITY.md](SECURITY.md).
- Quer ajudar no código? Veja [CONTRIBUTING.md](CONTRIBUTING.md).

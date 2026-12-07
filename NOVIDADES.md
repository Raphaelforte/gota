# Novidades

## Depois da 0.6.0 (cérebro 33 a 37)
- **Cofre:** senhas, logins, cartões, chaves de API, notas, SSH e códigos 2FA trancados no aparelho, com PIN do cofre,
  gerador de senha, aviso de senha fraca ou repetida e atividade. As gotas usam um item sem ver o valor, e você aprova
  cada uso. Também no Android, com a digital.
- **Cofre central:** escolha se cada servidor tem o seu cofre ou se todos usam o cofre de um servidor só, e compartilhe
  item por item.
- **Canais:** fale com uma gota pelo Telegram (Loja › Canais), só nos chats que você vincular com um código.
- **Habilidades:** instale por link, arquivo .zip ou texto colado, com prévia antes de instalar, e ligue em cada gota.

## 0.7.0 (07/12/2026)
- **Cofre de senhas:** senhas e logins (com código 2FA), chaves de API, tokens, servidores (SSH), cartões e notas,
  trancados no aparelho. As gotas usam uma senha sem ver o valor (`{{cofre:nome}}`), com aprovação a cada uso se você
  quiser e registro de quem usou. Você escolhe onde o cofre fica (cada servidor com o seu ou um cofre central) e, em
  cada item, onde ele fica e quais gotas, de qualquer aparelho, podem usar. Senha digitada no chat vira "Guardar no
  cofre?" e sai da conversa. Importa do Chrome e do Bitwarden.
- **Habilidades:** instale por link do GitHub, git, .zip ou texto, com prévia; atualize, volte versões, escolha quais
  gotas usam e transforme uma conversa em habilidade.
- **Telegram:** converse com uma gota pelo Telegram (Loja › Canais).
- **App do celular reorganizado:** barra embaixo com Conversas, Tarefas (Tópicos, Fluxos e Lembretes juntos), Explorar
  e Ajustes (com busca); telas ajustadas para celular e o dock some enquanto o app está aberto.
- **Lembretes viram fluxos** (com o novo gatilho "uma vez"), sem perder os horários.
- **Mais de 130 correções** de um teste com usuários: CRM lendo valores e status certos e aguentando planilhas grandes,
  "Criar conta" e "Esqueci a senha" no computador e na web, erros explicados, plurais e textos, e muito mais.

## 0.6.0 (04/12/2026)
- **Gotas espelhadas:** adicione uma gota de outro aparelho ("Adicionar gota de outro aparelho") e ela vem igual,
  com a mesma conversa, o mesmo estado e as aprovações; o que você manda de um aparelho aparece em todos.
- **Visual novo** (grafite, ícones próprios), mensagens com menu "…", reações, fixar e o "+" no campo de escrever;
  Configurações com busca e menu lateral; respostas com negrito, listas e links também no Android.
- **Fluxos com editor visual:** blocos ligados por setas (gatilho, gota, ler página, criar imagem, condição,
  aprovação, avisar, salvar arquivo), desfazer, copiar e colar e histórico por etapa; abre também no celular.
- **Pelúcias novas** com pelo de verdade e roupinhas novas (óculos redondos, óculos de coração, cartola, boné,
  orelhas de gato) que viram para dentro da tela quando a gota está na borda direita.
- **🖥️ Servidores:** qualquer aparelho com a Gota vira servidor (celular, computador ou VPS) e todos os seus aparelhos
  conversam com as gotas de todos eles, com histórico completo. Adicione um servidor lendo o QR com a câmera do
  celular, colando o código ou com o comando de instalação para VPS. No celular, "Este celular é servidor" mantém a
  Gota acordada (com aviso fixo e dica de bateria).
- **Janela nova no computador e na web:** barra de ícones (Gotas, Fluxos, Tópicos, Uso, Biblioteca, E-mail, CRM, Loja),
  lista de conversas com não lidas e pastas, abas, modelo e esforço por conversa.
- **📌 Tópicos:** delegue uma tarefa para uma gota e volte depois para a resposta; várias andam ao mesmo tempo.
- **🔀 Fluxos:** rotinas em etapas (gota faz → você aprova → gota avisa), com modelos prontos.
- **📊 Uso, 🗂️ Biblioteca, ✉️ E-mail com etiquetas e resposta pela IA, 👥 CRM simples e 🧩 Loja** (apps, gotas prontas,
  habilidades).
- **🧸 Gotas de pelúcia:** novas formas (nuvem, fantasma, água-viva, polvo, estrela…) e o dock com várias gotas na borda
  da tela, com mini chat.
- **🔑 Login de 1 ano:** o Claude agora conecta por um ano (sem precisar entrar de novo a cada poucas semanas). Contas
  já conectadas mostram até quando o login vale e ganham o botão "Renovar por 1 ano"; a Gota avisa 7 dias antes de
  vencer. O login do ChatGPT (Codex) parado há mais de 5 dias se renova sozinho.

## 0.5.0 (01/12/2026)
- **☁️ Conta Gota (opcional):** crie uma conta e use a Gota em mais de um aparelho. Gotas, atalhos, preferências,
  conversas e memória vão para a nuvem **trancados com a sua frase de segurança** (o servidor não consegue abrir) e
  aparecem no outro aparelho. Logins de IA, integrações e e-mail não sincronizam: entre de novo em cada aparelho.
- **💧 Rede de gotas:** veja as gotas de todos os seus aparelhos na Conta Gota e peça algo a uma gota de outro aparelho
  (ex.: do celular para a gota do tablet). Os pedidos e respostas também vão trancados com a frase.
- **Boas-vindas:** novo botão "Já uso a Gota: entrar na Conta Gota" para quem está trocando de aparelho.
- **Esqueci a senha:** com o e-mail e a frase de segurança dá para criar uma senha nova, sem depender de e-mail.
- **🔑 Ver minha frase de segurança:** mostra a frase guardada no aparelho depois da sua digital/PIN (não sai em print).

## 0.4.7 (25/11/2026)
- **🎙️ Microfone com animação:** ao tocar no microfone do chat, o botão fica vermelho e pulsa no ritmo da sua voz, e o
  texto aparece no campo enquanto você fala. Tocar de novo para de ouvir.
- **Integrações:**
  - só servidores **oficiais** no catálogo (sem pontes de terceiros), com dezenas de destaques novos (Mercado Pago,
    Mailchimp, Pipedrive, ClickUp, Miro, Dropbox, WordPress.com, Todoist e outros) e logotipos;
  - a janela de conectar não mostra mais campo de "chave" quando o serviço entra por login;
  - **GitHub** pede um token pessoal (com o link para criar), porque não libera login para apps como a Gota;
  - uma tentativa que não terminou é substituída ao tentar de novo, e as gotas só recebem integrações já conectadas;
  - corrigidos o botão **Conectar** cortado e a tela que "pulava" ao tocar (os avisos agora aparecem flutuando).
- Configurações em abas e painel de Integrações dentro da própria aba (da 0.4.3), E-mail pelo app do celular (0.4.2),
  Parar/corrigir e fila de mensagens (0.4.x) — tudo nesta mesma atualização para quem vem da 0.2.2.

## 0.4.3
- **Configurações em abas:** a tela longa virou 5 abas no topo (**Gotas**, **Conexões**, **Integrações**, **Automações** e
  **Preferências**), em pílulas lado a lado; no celular estreito elas rolam para o lado. A aba escolhida continua a mesma
  ao voltar de outra tela.
  - **Gotas:** mostrar/esconder as gotas, suas gotas e Nova gota.
  - **Conexões:** contas do Claude/ChatGPT, provedores, uso dos planos, E-mail e Agenda e contatos.
  - **Integrações:** o painel de integrações agora fica dentro da própria aba (busca, conectadas e destaques), sem abrir
    outra tela.
  - **Automações:** lembretes e rotinas, atalhos do chat e Gota proativa.
  - **Preferências:** nome, sons, resumo semanal, modo simples, como eu escrevo, relógio, celular bloqueado, recursos
    extras (tela apagada, arquivos, Mãos da Gota, teclado), backup e ajuda.
- Em tablets e telas largas, os cartões ficam em 2 colunas.
- A primeira configuração (boas-vindas e passos 1, 2 e 3) continua igual, sem abas.

## 0.4.2
- **✉️ E-mail pelo app do seu celular, sem senha (agora é o padrão):** com as Mãos da Gota 1.5 lendo notificações, a Gota
  guarda no aparelho os e-mails que chegam no Gmail, Outlook, Samsung Email e outros (remetente, assunto e o começo do
  texto; até 500 e-mails por 30 dias, fora do backup). As gotas listam e procuram nesse histórico (`email recebidos`,
  `email buscar`). Para responder ou escrever, o botão **Abrir no app de e-mail** abre o seu app já preenchido
  (destinatário, "Re: assunto" e texto) e você só toca em Enviar. Limitação: só o que apareceu na notificação, desde que
  a Gota foi ligada.
- Tela de E-mail reorganizada: no topo **Usar o app de e-mail do celular (recomendado)**, com o estado da leitura de
  notificações, os apps de e-mail encontrados e o histórico; embaixo **Acesso completo (opcional): senha de app**. Com uma
  conta em "Ler e preparar envios", continua dando para **Enviar pela Gota**.
- Saiu o "Entrar com Microsoft" (nunca chegou a ser ligado). No Outlook/Hotmail, use o app de e-mail do celular ou a
  senha de app, se a sua conta aceitar.
- Agenda: textos deixam claro que a Gota usa a agenda do próprio celular (a do seu app de Agenda).

## 0.4.1
- **🕓 Fila de mensagens:** mandou mensagem com a gota ainda respondendo? Além de **✎ Corrigir agora**, agora tem
  **Pôr na fila**: a mensagem aparece na conversa marcada "na fila" e, quando a resposta chega (ou é parada), todas as
  da fila vão juntas numa só. Dá para enfileirar várias. Nas gotas de chave de API, a mensagem vai direto para a fila.

## 0.4.0
- **✉️ E-mail de qualquer provedor** (Gmail, Outlook/Hotmail, Yahoo, iCloud ou outro) por IMAP/SMTP com **senha de app**,
  sem depender de aprovação do Google: passo a passo com os links de cada provedor, teste do login antes de salvar e
  escolha por conta entre **Só ler** e **Ler e preparar envios**. As gotas leem, buscam e resumem; responder, escrever,
  mover e apagar viram botões (**Enviar e-mail / Editar / Descartar**) e só acontecem com o seu toque. A senha fica só
  no aparelho e nunca vai no backup.
- **📅 Agenda do aparelho com escrita:** a Gota marca, muda e apaga compromissos direto na agenda do celular (inclui a do
  Google), sempre depois do seu toque em **Salvar na agenda / Alterar / Apagar**. Pede a permissão de escrever na agenda.
- Botões de escolha no chat para as confirmações.

## 0.3.1
- **⏹ Parar e corrigir no meio da resposta:** botão Parar enquanto a gota pensa; mensagem nova com ela ocupada oferece
  **✎ Corrigir agora** (para e segue a mesma conversa com a correção) ou **Esperar**. Vale para as gotas do Claude, do ChatGPT e a Automática.

## 0.3.0
- **🔌 Integrações:** conecte a Gota a Notion, Canva, Stripe, Airtable e milhares de outros serviços (MCP), com login
  feito no navegador e guardado só no aparelho, selo "verificado" × "de terceiro" e permissão por gota
  (Não usa / Só lê / Lê e age).

## 0.2.2 (21/11/2026)
- **Mãos da Gota 1.4, seguras para apps de banco:** desligadas por padrão, chave fácil e botão rápido para ligar/desligar,
  aviso fixo com "Desligar agora", desligam sozinhas após 5 minutos sem uso, tentam se desligar ao abrir um app de banco
  e se desligam (oferecendo desinstalar) quando a Gota é desinstalada.
- Falar com a Gota: botões acima da barra de navegação.
- Botões rápidos com o ícone da gotinha.
- Ajuda do relógio com os passos do Galaxy Wearable.
- Boas-vindas atualizada depois de conectar a conta.
- Botão de lembrete não duplica ao recarregar a conversa.

## 0.2.0 (21/11/2026)
- Lembretes e rotinas pelo chat.
- 🔎 O que é isso? (explica a tela e avisa de golpe), 📬 O que perdi? e ✍️ Responder no seu jeito de escrever.
- 📷 Câmera no chat; planilhas e PDFs com botão para abrir ou compartilhar.
- Agenda e contatos do celular.
- Modo simples, Gota proativa (compromissos e códigos de verificação).
- Falar com a Gota com o celular bloqueado (botão rápido, botão lateral, ícone).
- Conversa pelo relógio (Galaxy Watch e outros).

## 0.1.3
- A gota desvia do puxador do Painel Edge da Samsung.

## 0.1.2
- Corrige a conexão da conta do Claude.

## 0.1.1
- Mãos funcionam sem exigir a leitura de notificações; texto da permissão de instalar.

## 0.1.0
- Primeira versão: gotas flutuantes, chat por texto e voz, Claude/ChatGPT/chave de API, ações com um toque,
  teclado da Gota, Mãos da Gota, backup e atualização automática assinada.

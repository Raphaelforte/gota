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
- 📸 Print da tela (o Android pede sua confirmação a cada print) e ditado.
- Várias gotas com personalidades diferentes, roupinhas, sons e widget.
- Backup num arquivo seu (Drive, e-mail, pendrive), com senha opcional.
- Atualiza sozinha. As atualizações são assinadas digitalmente e o app recusa qualquer coisa sem a assinatura do projeto.

## Privacidade

Tudo roda no seu aparelho, e as conversas vão direto para a IA da sua conta. Veja [PRIVACIDADE.md](PRIVACIDADE.md).

## Como funciona por dentro

O app traz um pequeno Linux (Ubuntu oficial, via [PRoot](https://proot-me.github.io/)) que roda dentro da área
privada do próprio app. Nele ficam o "cérebro" (`cerebro/servidor.py`), o Claude Code e o Codex. A parte Android
(`app/`) é a gotinha, o chat e as configurações, e conversa com o cérebro em `127.0.0.1`.

- `app/`: código do app Android (Java, sem bibliotecas externas).
- `cerebro/`: o servidor que roda no Linux do app.
- `maos/`: o complemento opcional "Mãos da Gota" (acessibilidade), que vai dentro do APK e a Gota instala quando você pede.
- `build.sh`: monta o APK (`RELEASE=1 ./build.sh` para a versão de publicar).
- `scripts/publicar-atualizacao.sh`: gera o manifesto de atualização assinado.

Licenças de terceiros: [AVISOS-DE-TERCEIROS.md](AVISOS-DE-TERCEIROS.md).

## Licença

Copyright 2026 Raphaelforte. O código da Gota é distribuído sob a [Apache License 2.0](LICENSE) (veja também [NOTICE](NOTICE)). Componentes de terceiros (PRoot, talloc e
libandroid-shmem) mantêm as próprias licenças, listadas em [AVISOS-DE-TERCEIROS.md](AVISOS-DE-TERCEIROS.md).

## Ajuda e contribuições

- Problemas ou ideias: [Issues](../../issues/new/choose).
- Falhas de segurança: relate de forma privada, veja [SECURITY.md](SECURITY.md).
- Quer ajudar no código? Veja [CONTRIBUTING.md](CONTRIBUTING.md).

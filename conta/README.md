# Servidor da Conta Gota

O servidor opcional que faz a sincronização entre aparelhos, a rede de gotas e a Gota na web
(o oficial roda em `https://getgota.com.br/conta`). Um arquivo Python, só biblioteca padrão, com SQLite.

**Ele nunca vê o conteúdo:** os aparelhos (e o navegador, na Gota na web) trancam tudo com a frase de segurança
da pessoa antes de enviar. O servidor guarda e repassa só blobs cifrados, a senha da conta como hash scrypt e,
para o "Esqueci a senha", um hash de um verificador derivado da frase.

## Rodar

```bash
CONTA_DIR=~/conta/dados CONTA_ESCUTA=127.0.0.1:8790 python3 conta_gota.py
```

Coloque atrás de um proxy com HTTPS (nginx, Caddy…) que repasse um caminho, por exemplo `/conta/`, para a porta
acima, removendo o prefixo. Rode com um usuário sem privilégios. Exemplo de serviço do systemd (de usuário):

```ini
[Service]
Environment=CONTA_DIR=%h/conta/dados
Environment=CONTA_ESCUTA=127.0.0.1:8790
ExecStart=/usr/bin/python3 %h/conta/conta_gota.py
Restart=always
MemoryMax=300M
NoNewPrivileges=yes
```

## O que tem aqui

- `conta_gota.py`: contas, sessões, pacote de sincronização com versão (`/v1/pacote`), rede de gotas
  (`/v1/rede…`: presença, fila de mensagens por 7 dias, espera longa), recuperação de senha e a página web.
- `web/`: a Gota na web (`/web/`). A cripto (`cripto.js`) é a mesma do `cerebro/rede.py` e roda no navegador
  (WebCrypto); a frase fica só na memória da aba.

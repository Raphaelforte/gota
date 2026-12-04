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

Instalador de servidor (VPS): copie `linux/servidor.sh` para o lado do `conta_gota.py` (mesma pasta); ele fica em
`GET /servidor` (no oficial, `https://getgota.com.br/conta/servidor`; o endereço curto `https://getgota.com.br/servidor`
precisa de um `location = /servidor` no proxy apontando para a mesma rota).

## O que tem aqui

- `conta_gota.py`: contas, sessões, pacote de sincronização com versão (`/v1/pacote`), rede de gotas
  (`/v1/rede…`: presença, fila de mensagens por 7 dias, espera longa), recuperação de senha e a página web.
- Rede v2 (servidores, aditiva): `/v1/blob` (anexos e arquivos trancados, com validade de até 7 dias e cota de 300 MB
  por conta), `/v1/parear/novo|aceitar|<id>` (QR de um servidor novo, vale 2 min) e `/v1/convite` (convite para
  instalar um servidor, vale 15 min). Aqui chega só o ID do código; o SEGREDO tranca a frase no caminho.
- `web/`: a Gota na web (`/web/`). `rico.js` e `gota-desenho.js` são cópias de `cerebro/app/` (copie de novo quando mudarem). A cripto (`cripto.js`) é a mesma do `cerebro/rede.py` e roda no navegador
  (WebCrypto); a frase fica só na memória da aba.

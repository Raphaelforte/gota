#!/usr/bin/env python3
"""Conta Gota: contas e sincronização criptografada entre aparelhos.

O servidor nunca vê o conteúdo: o aparelho tranca o pacote com a frase-senha da pessoa (AES-GCM) antes de enviar.
Aqui ficam só: e-mail, hash da senha (scrypt), sessões, lista de aparelhos e o pacote trancado com a versão.
Rede de gotas (/v1/rede…): cada aparelho publica a lista das suas gotas e troca pedidos com os outros aparelhos da MESMA
conta; tudo chega aqui já trancado com a frase (ver cerebro/rede.py) e o servidor só guarda e repassa os blobs.

Rede v2 (servidores, aditivo): /v1/blob guarda anexos e arquivos já trancados (com validade e cota por conta);
/v1/parear e /v1/convite levam um servidor novo para a conta com um código de uso único "ID.SEGREDO": aqui chega só o
ID e um blob trancado com o SEGREDO (a frase nunca passa aberta por aqui).

Esqueci a senha (/v1/recuperar): sem e-mail. Quem sabe a frase de segurança prova isso com um verificador derivado dela
(PBKDF2 no aparelho → sha256); o servidor guarda só o scrypt do verificador, nunca a frase.

Só biblioteca padrão. Roda como usuário sem privilégios, atrás do proxy HTTPS.
Uso: CONTA_DIR=~/conta/dados CONTA_ESCUTA=127.0.0.1:8790 python3 conta_gota.py   (atrás de um proxy HTTPS)
"""
import base64, hashlib, hmac, json, os, re, secrets, sqlite3, threading, time, urllib.parse
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

PASTA = os.path.expanduser(os.environ.get('CONTA_DIR', '~/conta/dados'))
ESCUTA = os.environ.get('CONTA_ESCUTA', '127.0.0.1:8790')
MAX_PACOTE = 25 * 1024 * 1024
SESSAO_DIAS = 180
MAX_PRESENCA = 64 * 1024        # lista de gotas trancada de um aparelho
MAX_MSG = 256 * 1024            # uma mensagem trancada
MAX_PENDENTES = 500             # mensagens esperando por aparelho
MSG_DIAS = 7
ONLINE_S = 120
ESPERA_MAX = 30
MAX_BLOB = 24 * 1024 * 1024     # um anexo trancado (texto base64url)
COTA_BLOBS = 300 * 1024 * 1024  # soma dos blobs vivos de uma conta
BLOB_DIAS_MAX = 7
PAREAR_S = 120                  # código do QR (servidor novo esperando o app)
CONVITE_S = 15 * 60             # convite para instalar um servidor
os.makedirs(PASTA, exist_ok=True)
os.chmod(PASTA, 0o700)
DB = os.path.join(PASTA, 'conta.db')
BLOBS = os.path.join(PASTA, 'blobs')
os.makedirs(BLOBS, exist_ok=True)
os.chmod(BLOBS, 0o700)
WEB = os.path.join(os.path.dirname(os.path.abspath(__file__)), 'web')   # Gota na web (página estática; a cripto roda no navegador)
WEB_ARQUIVOS = {'index.html': 'text/html; charset=utf-8', 'app.js': 'text/javascript; charset=utf-8',
                'cripto.js': 'text/javascript; charset=utf-8', 'estilo.css': 'text/css; charset=utf-8', 'fluxos.css': 'text/css; charset=utf-8',
                'rico.js': 'text/javascript; charset=utf-8', 'gota-desenho.js': 'text/javascript; charset=utf-8',
                'telas.js': 'text/javascript; charset=utf-8', 'telas2.css': 'text/css; charset=utf-8',
                'acoes-msg.js': 'text/javascript; charset=utf-8', 'conversa.css': 'text/css; charset=utf-8'}   # cópias de cerebro/app (+ conversa.css da web)
WEB_ARQUIVOS.update({f'pelucia/{f}-{t}.webp': 'image/webp' for f in ('gota', 'nuvem', 'seixo', 'fantasma', 'agua-viva', 'polvo', 'circulo', 'estrela')
                     for t in (128, 256, 512)})   # pelúcias pré-renderizadas (scripts/pelucia)
WEB_CSP = ("default-src 'none'; script-src 'self'; style-src 'self' 'unsafe-inline'; connect-src 'self'; img-src 'self' data:; "
           "base-uri 'none'; form-action 'none'; frame-ancestors 'none'")
_trava = threading.Lock()
_caixa = threading.Condition()   # acorda quem está esperando na caixa (long-poll) quando chega mensagem


def db():
    c = sqlite3.connect(DB, timeout=30)
    c.row_factory = sqlite3.Row
    return c


with db() as c:
    c.executescript('''
    create table if not exists contas(id text primary key, email text unique, senha text, criada real, nome text default '');
    create table if not exists sessoes(token_hash text primary key, conta text, aparelho text, criada real, visto real);
    create table if not exists aparelhos(conta text, id text, nome text, visto real, primary key(conta, id));
    create table if not exists pacotes(conta text primary key, versao integer, tamanho integer, atualizado real, aparelho text);
    create table if not exists tentativas(chave text primary key, n integer, desde real);
    create table if not exists rede_presenca(conta text, aparelho text, blob text, hora real, primary key(conta, aparelho));
    create table if not exists rede_msgs(id text primary key, conta text, para text, de text, blob text, criada real);
    create index if not exists rede_msgs_para on rede_msgs(conta, para, criada);
    create table if not exists rede_blobs(id text primary key, conta text, tamanho integer, criada real, expira real);
    create table if not exists pareamentos(id text primary key, conta text default '', blob text default '', nome text default '',
                                           criado real, expira real, aparelho text default '');
    ''')
    if 'recuperacao' not in [x[1] for x in c.execute('pragma table_info(contas)')]:
        # verificador da frase de segurança (o aparelho manda sha256 de uma chave derivada da frase; aqui fica só o scrypt disso)
        c.execute("alter table contas add column recuperacao text default ''")


def _hash_senha(senha, sal=None):
    sal = sal or secrets.token_bytes(16)
    h = hashlib.scrypt(senha.encode(), salt=sal, n=2 ** 14, r=8, p=1, dklen=32)
    return 'scrypt$' + base64.b64encode(sal).decode() + '$' + base64.b64encode(h).decode()


def _confere(senha, guardado):
    try:
        _, s, h = guardado.split('$')
        return hmac.compare_digest(_hash_senha(senha, base64.b64decode(s)), guardado)
    except Exception:
        return False


def _th(token):
    return hashlib.sha256(token.encode()).hexdigest()


def _limite(chave, maximo=10, janela=900):
    """Freia tentativas de senha (por e-mail e por IP)."""
    agora = time.time()
    with _trava, db() as c:
        r = c.execute('select n, desde from tentativas where chave=?', (chave,)).fetchone()
        if not r or agora - r['desde'] > janela:
            c.execute('insert or replace into tentativas values(?,?,?)', (chave, 1, agora))
            return True
        if r['n'] >= maximo:
            return False
        c.execute('update tentativas set n=n+1 where chave=?', (chave,))
        return True


def _nova_sessao(c, conta, aparelho, nome_aparelho):
    tok = secrets.token_urlsafe(32)
    agora = time.time()
    c.execute('insert into sessoes values(?,?,?,?,?)', (_th(tok), conta, aparelho, agora, agora))
    c.execute('insert or replace into aparelhos values(?,?,?,?)', (conta, aparelho, nome_aparelho[:60], agora))
    return tok


def _blob_ok(b, maximo):
    """Blob trancado pelo aparelho: texto base64url ('v1' + nonce + cifrado + tag). Não abre nada, só confere a forma."""
    return isinstance(b, str) and 40 <= len(b) <= maximo and re.fullmatch(r'[A-Za-z0-9_-]+', b) is not None


def _limpar_rede(c):
    c.execute('delete from rede_msgs where criada<?', (time.time() - MSG_DIAS * 86400,))


def _caixa_de(conta, aparelho, limite=50):
    with db() as c:
        return [dict(x) for x in c.execute('select id, de, blob, criada from rede_msgs where conta=? and para=? and criada>=? '
                                           'order by criada limit ?', (conta, aparelho, time.time() - MSG_DIAS * 86400, limite))]


def _arq_blob(bid):
    return os.path.join(BLOBS, f'{bid}.blob')


def _limpar_blobs(c):
    for r in c.execute('select id from rede_blobs where expira<?', (time.time(),)).fetchall():
        try:
            os.remove(_arq_blob(r['id']))
        except FileNotFoundError:
            pass
    c.execute('delete from rede_blobs where expira<?', (time.time(),))
    c.execute('delete from pareamentos where expira<?', (time.time(),))


def _id_codigo(i):
    return isinstance(i, str) and re.fullmatch(r'[A-Z2-9]{16}', i) is not None


def _arquivo(conta):
    return os.path.join(PASTA, f'pacote-{conta}.bin')


class H(BaseHTTPRequestHandler):
    server_version = 'ContaGota/1'
    protocol_version = 'HTTP/1.1'

    def log_message(self, f, *a):
        pass

    def parse_request(self):
        """Aceita o prefixo /conta (o mesmo do proxy de getgota.com.br): assim a Gota na web funciona também
        servida direto por este programa, sem proxy (ela chama /conta/v1/…)."""
        ok = super().parse_request()
        if ok and (self.path == '/conta' or self.path.startswith(('/conta/', '/conta?'))):
            self.path = self.path[len('/conta'):] or '/'
        return ok

    def _ip(self):
        return (self.headers.get('X-Real-IP') or self.client_address[0])[:64]

    def _json(self, cod, obj, extra=None):
        b = json.dumps(obj, ensure_ascii=False).encode()
        self.send_response(cod)
        self.send_header('Content-Type', 'application/json; charset=utf-8')
        self.send_header('Content-Length', str(len(b)))
        self.send_header('Cache-Control', 'no-store')
        for k, v in (extra or {}).items():
            self.send_header(k, v)
        self.end_headers()
        self.wfile.write(b)

    def _corpo(self, maximo=64 * 1024):
        n = int(self.headers.get('Content-Length') or 0)
        if n > maximo:
            raise ValueError('grande demais')
        return self.rfile.read(n) if n else b''

    def _sessao(self):
        a = self.headers.get('Authorization', '')
        if not a.startswith('Bearer '):
            return None
        with db() as c:
            r = c.execute('select * from sessoes where token_hash=?', (_th(a[7:].strip()),)).fetchone()
            if not r or time.time() - r['visto'] > SESSAO_DIAS * 86400:
                return None
            agora = time.time()
            c.execute('update sessoes set visto=? where token_hash=?', (agora, r['token_hash']))
            c.execute('update aparelhos set visto=? where conta=? and id=?', (agora, r['conta'], r['aparelho']))
            return dict(r)

    # ---------- rotas ----------
    def _web(self, nome):
        caminho = os.path.join(WEB, nome)
        if nome not in WEB_ARQUIVOS or not os.path.isfile(caminho):
            return self._json(404, {'erro': 'não encontrado'})
        b = open(caminho, 'rb').read()
        self.send_response(200)
        self.send_header('Content-Type', WEB_ARQUIVOS[nome])
        self.send_header('Content-Length', str(len(b)))
        self.send_header('Cache-Control', 'no-cache')
        self.send_header('Content-Security-Policy', WEB_CSP)
        self.send_header('X-Content-Type-Options', 'nosniff')
        self.send_header('Referrer-Policy', 'no-referrer')
        self.send_header('X-Frame-Options', 'DENY')
        self.send_header('Permissions-Policy', 'camera=(), microphone=(), geolocation=()')
        self.end_headers()
        self.wfile.write(b)

    def _instalador(self):
        caminho = os.path.join(os.path.dirname(os.path.abspath(__file__)), 'servidor.sh')   # cópia de linux/servidor.sh
        if not os.path.isfile(caminho):
            return self._json(404, {'erro': 'instalador não publicado'})
        b = open(caminho, 'rb').read()
        self.send_response(200)
        self.send_header('Content-Type', 'text/x-shellscript; charset=utf-8')
        self.send_header('Content-Length', str(len(b)))
        self.send_header('Cache-Control', 'no-cache')
        self.send_header('X-Content-Type-Options', 'nosniff')
        self.end_headers()
        self.wfile.write(b)

    def do_GET(self):
        try:
            if self.path == '/saude':
                return self._json(200, {'ok': True})
            caminho = self.path.split('?', 1)[0]
            if caminho == '/web':
                self.send_response(301)
                self.send_header('Location', 'web/')   # relativo: funciona atrás do proxy com prefixo (/conta/web → /conta/web/)
                self.send_header('Content-Length', '0')
                self.end_headers()
                return
            if caminho.startswith('/web/'):
                return self._web(caminho[5:] or 'index.html')
            if caminho.startswith('/v1/parear/'):
                return self._parear_buscar(caminho[len('/v1/parear/'):])
            if caminho in ('/servidor', '/servidor.sh'):   # instalador de servidor (VPS): curl -fsSL https://getgota.com.br/servidor | bash
                return self._instalador()
            s = self._sessao()
            if not s:
                return self._json(401, {'erro': 'entre na sua conta de novo'})
            rota, _, qs = self.path.partition('?')
            if rota == '/v1/rede':
                agora = time.time()
                with db() as c:
                    ap = c.execute('select a.id, a.nome, a.visto, p.blob, p.hora from aparelhos a left join rede_presenca p '
                                   'on p.conta=a.conta and p.aparelho=a.id where a.conta=? order by a.visto desc', (s['conta'],)).fetchall()
                lista = []
                for x in ap:
                    visto = max(x['visto'] or 0, x['hora'] or 0)
                    lista.append({'id': x['id'], 'nome': x['nome'], 'visto': visto, 'online': agora - visto < ONLINE_S, 'blob': x['blob']})
                return self._json(200, {'aparelho': s['aparelho'], 'aparelhos': lista})
            if rota == '/v1/rede/caixa':
                try:
                    espera = max(0.0, min(float((urllib.parse.parse_qs(qs).get('espera') or ['0'])[0]), ESPERA_MAX))
                except ValueError:
                    espera = 0.0
                fim = time.time() + espera
                msgs = _caixa_de(s['conta'], s['aparelho'])
                while not msgs and time.time() < fim:
                    with _caixa:
                        _caixa.wait(min(5.0, max(0.05, fim - time.time())))   # acorda ao chegar mensagem (ou confere de 5 em 5 s)
                    msgs = _caixa_de(s['conta'], s['aparelho'])
                return self._json(200, {'mensagens': msgs})
            if rota.startswith('/v1/blob/'):
                bid = rota[len('/v1/blob/'):]
                with db() as c:
                    r = c.execute('select expira from rede_blobs where id=? and conta=?', (bid, s['conta'])).fetchone()
                if not r or r['expira'] < time.time() or not os.path.exists(_arq_blob(bid)):
                    return self._json(404, {'erro': 'arquivo não encontrado (pode ter vencido)'})
                b = open(_arq_blob(bid), 'rb').read()
                self.send_response(200)
                self.send_header('Content-Type', 'text/plain; charset=us-ascii')
                self.send_header('Content-Length', str(len(b)))
                self.send_header('Cache-Control', 'no-store')
                self.end_headers()
                self.wfile.write(b)
                return
            if self.path == '/v1/eu':
                with db() as c:
                    ct = c.execute('select email, nome, criada, recuperacao from contas where id=?', (s['conta'],)).fetchone()
                    ap = [dict(x) for x in c.execute('select id, nome, visto from aparelhos where conta=? order by visto desc', (s['conta'],))]
                    p = c.execute('select versao, tamanho, atualizado, aparelho from pacotes where conta=?', (s['conta'],)).fetchone()
                return self._json(200, {'email': ct['email'], 'nome': ct['nome'], 'conta': s['conta'], 'aparelho': s['aparelho'], 'aparelhos': ap,
                                        'pacote': dict(p) if p else None, 'recuperacao': bool(ct['recuperacao'])})
            if self.path == '/v1/pacote':
                with db() as c:
                    p = c.execute('select versao from pacotes where conta=?', (s['conta'],)).fetchone()
                if not p or not os.path.exists(_arquivo(s['conta'])):
                    return self._json(404, {'erro': 'ainda não há nada sincronizado'})
                b = open(_arquivo(s['conta']), 'rb').read()
                self.send_response(200)
                self.send_header('Content-Type', 'application/octet-stream')
                self.send_header('Content-Length', str(len(b)))
                self.send_header('X-Versao', str(p['versao']))
                self.send_header('Cache-Control', 'no-store')
                self.end_headers()
                self.wfile.write(b)
                return
            return self._json(404, {'erro': 'não encontrado'})
        except Exception as e:
            return self._json(500, {'erro': str(e)[:200]})

    def do_PUT(self):
        try:
            s = self._sessao()
            if not s:
                return self._json(401, {'erro': 'entre na sua conta de novo'})
            if self.path == '/v1/rede/presenca':
                d = json.loads(self._corpo(MAX_PRESENCA + 1024) or b'{}')
                if not isinstance(d, dict) or not _blob_ok(d.get('blob'), MAX_PRESENCA):
                    return self._json(400, {'erro': 'lista de gotas inválida ou grande demais'})
                with db() as c:
                    c.execute('insert or replace into rede_presenca values(?,?,?,?)', (s['conta'], s['aparelho'], d['blob'], time.time()))
                return self._json(200, {'ok': True})
            if self.path.split('?', 1)[0] == '/v1/blob':
                return self._blob_guardar(s)
            if self.path != '/v1/pacote':
                return self._json(404, {'erro': 'não encontrado'})
            base = int(self.headers.get('X-Versao-Base') or 0)   # versão que o aparelho tinha: evita perder mudança de outro aparelho
            b = self._corpo(MAX_PACOTE)
            if len(b) < 32:
                return self._json(400, {'erro': 'pacote vazio'})
            with _trava, db() as c:
                p = c.execute('select versao from pacotes where conta=?', (s['conta'],)).fetchone()
                atual = p['versao'] if p else 0
                if base != atual:
                    return self._json(409, {'erro': 'outro aparelho sincronizou antes; baixe e junte primeiro', 'versao': atual})
                tmp = _arquivo(s['conta']) + '.tmp'
                with open(tmp, 'wb') as f:
                    f.write(b)
                os.chmod(tmp, 0o600)
                os.replace(tmp, _arquivo(s['conta']))
                nova = atual + 1
                c.execute('insert or replace into pacotes values(?,?,?,?,?)', (s['conta'], nova, len(b), time.time(), s['aparelho']))
            return self._json(200, {'ok': True, 'versao': nova})
        except json.JSONDecodeError:
            return self._json(400, {'erro': 'JSON inválido'})
        except ValueError as e:
            return self._json(413, {'erro': str(e)})
        except Exception as e:
            return self._json(500, {'erro': str(e)[:200]})

    def _blob_guardar(self, s):
        n = int(self.headers.get('Content-Length') or 0)
        if n > MAX_BLOB:
            return self._json(413, {'erro': 'arquivo grande demais'})
        b = self._corpo(MAX_BLOB)
        if len(b) < 40 or b.strip(b'ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_'):
            return self._json(400, {'erro': 'arquivo inválido (precisa vir trancado)'})
        try:
            dias = max(0.01, min(float((urllib.parse.parse_qs(self.path.partition('?')[2]).get('dias') or ['3'])[0]), BLOB_DIAS_MAX))
        except ValueError:
            dias = 3.0
        bid = secrets.token_hex(12)
        agora = time.time()
        with _trava, db() as c:
            _limpar_blobs(c)
            usado = c.execute('select coalesce(sum(tamanho), 0) from rede_blobs where conta=?', (s['conta'],)).fetchone()[0]
            if usado + len(b) > COTA_BLOBS:
                return self._json(429, {'erro': 'muitos arquivos guardados agora; espere alguns vencerem'})
            tmp = _arq_blob(bid) + '.tmp'
            with open(tmp, 'wb') as f:
                f.write(b)
            os.chmod(tmp, 0o600)
            os.replace(tmp, _arq_blob(bid))
            c.execute('insert into rede_blobs values(?,?,?,?,?)', (bid, s['conta'], len(b), agora, agora + dias * 86400))
        return self._json(200, {'id': bid, 'expira': agora + dias * 86400})

    def _parear_buscar(self, i):
        """Servidor novo perguntando se o app já aceitou o código (ou buscando o convite). Uso único."""
        if not _id_codigo(i):
            return self._json(400, {'erro': 'código inválido'})
        if not _limite('parear-ip:' + self._ip(), 400, 900):
            return self._json(429, {'erro': 'muitas tentativas; espere 15 minutos'})
        with _trava, db() as c:
            _limpar_blobs(c)
            r = c.execute('select * from pareamentos where id=?', (i,)).fetchone()
            if not r:
                return self._json(404, {'erro': 'código vencido ou já usado; gere outro'})
            if not r['conta'] or not r['blob']:
                return self._json(200, {'estado': 'esperando', 'expira': r['expira']})
            ap = r['aparelho'] or ('srv-' + secrets.token_hex(6))
            tok = _nova_sessao(c, r['conta'], ap, r['nome'] or 'Servidor')
            c.execute('delete from pareamentos where id=?', (i,))
        return self._json(200, {'estado': 'pronto', 'token': tok, 'conta': r['conta'], 'aparelho': ap, 'nome': r['nome'], 'blob': r['blob']})

    def do_POST(self):
        try:
            d = json.loads(self._corpo(MAX_MSG + 4096 if self.path == '/v1/rede/msg' else 64 * 1024) or b'{}')
            if not isinstance(d, dict):
                return self._json(400, {'erro': 'JSON inválido'})
            if self.path in ('/v1/criar', '/v1/entrar'):
                email = str(d.get('email', '')).strip().lower()[:200]
                senha = str(d.get('senha', ''))
                ap = re.sub(r'[^A-Za-z0-9_-]', '', str(d.get('aparelho', '')))[:40] or secrets.token_hex(6)
                nome_ap = str(d.get('nome_aparelho', 'Aparelho'))[:60]
                if not re.match(r'^[^@\s]+@[^@\s]+\.[^@\s]+$', email):
                    return self._json(400, {'erro': 'e-mail inválido'})
                if not _limite('ip:' + self._ip(), 30) or not _limite('email:' + email):
                    return self._json(429, {'erro': 'muitas tentativas; espere 15 minutos'})
                with _trava, db() as c:
                    r = c.execute('select * from contas where email=?', (email,)).fetchone()
                    if self.path == '/v1/criar':
                        if len(senha) < 8:
                            return self._json(400, {'erro': 'a senha precisa de pelo menos 8 caracteres'})
                        if r:
                            return self._json(409, {'erro': 'já existe uma conta com esse e-mail; use Entrar'})
                        cid = secrets.token_hex(12)
                        c.execute('insert into contas(id, email, senha, criada, nome) values(?,?,?,?,?)', (cid, email, _hash_senha(senha), time.time(), str(d.get('nome', ''))[:60]))
                    else:
                        if not r or not _confere(senha, r['senha']):
                            return self._json(401, {'erro': 'e-mail ou senha incorretos'})
                        cid = r['id']
                    tok = _nova_sessao(c, cid, ap, nome_ap)
                return self._json(200, {'token': tok, 'conta': cid, 'aparelho': ap})
            if self.path == '/v1/recuperar':
                email = str(d.get('email', '')).strip().lower()[:200]
                verif, nova = str(d.get('verificador', '')), str(d.get('nova', ''))
                ap = re.sub(r'[^A-Za-z0-9_-]', '', str(d.get('aparelho', '')))[:40] or secrets.token_hex(6)
                if not _limite('ip:' + self._ip(), 30) or not _limite('rec:' + email, 5, 3600):
                    return self._json(429, {'erro': 'muitas tentativas; espere 1 hora'})
                if len(nova) < 8:
                    return self._json(400, {'erro': 'a nova senha precisa de pelo menos 8 caracteres'})
                with _trava, db() as c:
                    r = c.execute('select id, recuperacao from contas where email=?', (email,)).fetchone()
                    if not r or not r['recuperacao'] or not re.fullmatch(r'[0-9a-f]{64}', verif) or not _confere(verif, r['recuperacao']):
                        return self._json(401, {'erro': 'e-mail ou frase de segurança incorretos (a frase precisa ser a mesma usada '
                                                        'nos seus aparelhos; contas sem nenhum aparelho sincronizado não têm como recuperar)'})
                    c.execute('update contas set senha=? where id=?', (_hash_senha(nova), r['id']))
                    c.execute('delete from sessoes where conta=?', (r['id'],))
                    tok = _nova_sessao(c, r['id'], ap, str(d.get('nome_aparelho', 'Aparelho'))[:60])
                return self._json(200, {'token': tok, 'conta': r['id'], 'aparelho': ap})
            if self.path == '/v1/parear/novo':   # servidor novo mostrando o QR: ainda não tem conta
                i = str(d.get('id', ''))
                if not _id_codigo(i):
                    return self._json(400, {'erro': 'código inválido'})
                if not _limite('parear-novo:' + self._ip(), 30, 900):
                    return self._json(429, {'erro': 'muitas tentativas; espere 15 minutos'})
                with _trava, db() as c:
                    _limpar_blobs(c)
                    if c.execute('select 1 from pareamentos where id=?', (i,)).fetchone():
                        return self._json(409, {'erro': 'código repetido; gere outro'})
                    agora = time.time()
                    c.execute('insert into pareamentos(id, conta, blob, nome, criado, expira, aparelho) values(?,?,?,?,?,?,?)',
                              (i, '', '', str(d.get('nome', 'Servidor'))[:60], agora, agora + PAREAR_S, ''))
                return self._json(200, {'ok': True, 'expira': agora + PAREAR_S})
            s = self._sessao()
            if not s:
                return self._json(401, {'erro': 'entre na sua conta de novo'})
            if self.path == '/v1/parear/aceitar':   # o app leu o QR: o servidor entra na conta de quem leu
                i = str(d.get('id', ''))
                if not _id_codigo(i) or not _blob_ok(d.get('blob'), 16 * 1024):
                    return self._json(400, {'erro': 'código inválido'})
                with _trava, db() as c:
                    _limpar_blobs(c)
                    r = c.execute('select conta from pareamentos where id=?', (i,)).fetchone()
                    if not r:
                        return self._json(404, {'erro': 'código vencido ou já usado; gere outro no servidor'})
                    if r['conta']:
                        return self._json(409, {'erro': 'esse código já foi usado'})
                    c.execute('update pareamentos set conta=?, blob=?, aparelho=? where id=?',
                              (s['conta'], d['blob'], 'srv-' + secrets.token_hex(6), i))
                return self._json(200, {'ok': True})
            if self.path == '/v1/convite':   # o app gera um convite para instalar um servidor novo (vale 15 min)
                i = str(d.get('id', ''))
                if not _id_codigo(i) or not _blob_ok(d.get('blob'), 16 * 1024):
                    return self._json(400, {'erro': 'convite inválido'})
                with _trava, db() as c:
                    _limpar_blobs(c)
                    n = c.execute('select count(*) from pareamentos where conta=?', (s['conta'],)).fetchone()[0]
                    if n >= 10:
                        return self._json(429, {'erro': 'muitos convites abertos; espere alguns vencerem'})
                    agora = time.time()
                    c.execute('insert or replace into pareamentos(id, conta, blob, nome, criado, expira, aparelho) values(?,?,?,?,?,?,?)',
                              (i, s['conta'], d['blob'], str(d.get('nome', 'Servidor'))[:60], agora, agora + CONVITE_S, 'srv-' + secrets.token_hex(6)))
                return self._json(200, {'ok': True, 'expira': agora + CONVITE_S})
            if self.path == '/v1/blob/apagar':
                bid = str(d.get('id', ''))
                with db() as c:
                    n = c.execute('delete from rede_blobs where id=? and conta=?', (bid, s['conta'])).rowcount
                if n and re.fullmatch(r'[a-f0-9]{24}', bid):
                    try:
                        os.remove(_arq_blob(bid))
                    except FileNotFoundError:
                        pass
                return self._json(200, {'ok': True})
            if self.path == '/v1/recuperacao':
                verif = str(d.get('verificador', ''))
                if not re.fullmatch(r'[0-9a-f]{64}', verif):
                    return self._json(400, {'erro': 'verificador inválido'})
                with db() as c:
                    c.execute('update contas set recuperacao=? where id=?', (_hash_senha(verif), s['conta']))
                return self._json(200, {'ok': True})
            if self.path == '/v1/sair':
                with db() as c:
                    c.execute('delete from sessoes where token_hash=?', (s['token_hash'],))
                return self._json(200, {'ok': True})
            if self.path == '/v1/aparelho/remover':
                with db() as c:
                    c.execute('delete from sessoes where conta=? and aparelho=?', (s['conta'], str(d.get('id', ''))))
                    c.execute('delete from aparelhos where conta=? and id=?', (s['conta'], str(d.get('id', ''))))
                    c.execute('delete from rede_presenca where conta=? and aparelho=?', (s['conta'], str(d.get('id', ''))))
                    c.execute('delete from rede_msgs where conta=? and para=?', (s['conta'], str(d.get('id', ''))))
                return self._json(200, {'ok': True})
            if self.path == '/v1/rede/msg':
                para = str(d.get('para', ''))[:40]
                if not _blob_ok(d.get('blob'), MAX_MSG):
                    return self._json(400 if len(str(d.get('blob', ''))) <= MAX_MSG else 413, {'erro': 'mensagem inválida ou grande demais'})
                mid = secrets.token_hex(12)
                with _trava, db() as c:
                    if not c.execute('select 1 from aparelhos where conta=? and id=?', (s['conta'], para)).fetchone():
                        return self._json(404, {'erro': 'esse aparelho não está na sua conta'})
                    _limpar_rede(c)
                    n = c.execute('select count(*) from rede_msgs where conta=? and para=?', (s['conta'], para)).fetchone()[0]
                    if n >= MAX_PENDENTES:
                        return self._json(429, {'erro': 'a fila desse aparelho está cheia; espere ele ligar'})
                    c.execute('insert into rede_msgs values(?,?,?,?,?,?)', (mid, s['conta'], para, s['aparelho'], d['blob'], time.time()))
                with _caixa:
                    _caixa.notify_all()
                return self._json(200, {'id': mid})
            if self.path == '/v1/rede/ok':
                ids = [str(x)[:40] for x in (d.get('ids') or []) if isinstance(x, str)][:500]
                n = 0
                with db() as c:
                    for i in ids:
                        n += c.execute('delete from rede_msgs where id=? and conta=? and para=?', (i, s['conta'], s['aparelho'])).rowcount
                return self._json(200, {'ok': True, 'apagadas': n})
            if self.path == '/v1/senha':
                with _trava, db() as c:
                    r = c.execute('select senha from contas where id=?', (s['conta'],)).fetchone()
                    if not _confere(str(d.get('atual', '')), r['senha']):
                        return self._json(401, {'erro': 'senha atual incorreta'})
                    if len(str(d.get('nova', ''))) < 8:
                        return self._json(400, {'erro': 'a senha precisa de pelo menos 8 caracteres'})
                    c.execute('update contas set senha=? where id=?', (_hash_senha(str(d['nova'])), s['conta']))
                    c.execute('delete from sessoes where conta=? and token_hash<>?', (s['conta'], s['token_hash']))
                return self._json(200, {'ok': True})
            if self.path == '/v1/apagar-conta':
                with _trava, db() as c:
                    r = c.execute('select senha from contas where id=?', (s['conta'],)).fetchone()
                    if not _confere(str(d.get('senha', '')), r['senha']):
                        return self._json(401, {'erro': 'senha incorreta'})
                    for r in c.execute('select id from rede_blobs where conta=?', (s['conta'],)).fetchall():
                        try:
                            os.remove(_arq_blob(r['id']))
                        except FileNotFoundError:
                            pass
                    for t in ('sessoes', 'aparelhos', 'pacotes', 'rede_presenca', 'rede_msgs', 'rede_blobs', 'pareamentos'):
                        c.execute(f'delete from {t} where conta=?', (s['conta'],))
                    c.execute('delete from contas where id=?', (s['conta'],))
                try:
                    os.remove(_arquivo(s['conta']))
                except FileNotFoundError:
                    pass
                return self._json(200, {'ok': True})
            return self._json(404, {'erro': 'não encontrado'})
        except json.JSONDecodeError:
            return self._json(400, {'erro': 'JSON inválido'})
        except ValueError as e:
            return self._json(413, {'erro': str(e)})
        except Exception as e:
            return self._json(500, {'erro': str(e)[:200]})


if __name__ == '__main__':
    h, p = ESCUTA.rsplit(':', 1)
    print(f'Conta Gota em {h}:{p}', flush=True)
    ThreadingHTTPServer((h, int(p)), H).serve_forever()

#!/usr/bin/env python3
"""Cofre da Gota: senhas e logins, chaves de API, tokens, notas seguras, cartões e servidores (SSH), trancados no disco.

As gotas USAM o que está no cofre sem ver: escrevem {{cofre:nome}} (ou {{cofre:nome.campo}}) num comando; o cérebro troca
pelo valor só na hora de rodar e esconde o valor em tudo o que volta (saída do comando, histórico, registro, eventos).

Cripto (só biblioteca padrão: o Linux do app não tem `cryptography`):
  chave do aparelho  = 32 bytes aleatórios em <pasta>/cofre/chave (0600)
  com PIN (opcional) = PBKDF2-HMAC-SHA256(PIN, sal, 200000) entra junto: sem o PIN o cofre não abre
  K  = HMAC-SHA256(chave do aparelho, b'gota-cofre-v1' || pin_k)
  kc = HMAC(K, b'cifra'), km = HMAC(K, b'mac')
  fluxo = HMAC-SHA256(kc, nonce16 || i em 8 bytes), ct = texto XOR fluxo
  tag   = HMAC-SHA256(km, b'c1' || contexto || nonce || ct)      (o contexto impede trocar um blob por outro)
  blob  = base64url(b'c1' || nonce || ct || tag)

Arquivos (pasta 0700, arquivos 0600): chave, meta.json (sal/verificador do PIN, tentativas), itens.dat (um blob) e
auditoria.dat (um blob por linha). Nada em texto puro.

Limite honesto: a gota roda como o mesmo usuário do cérebro. O cofre a impede de VER os valores por acidente (saídas,
histórico) e registra/pede aprovação a cada uso, mas uma gota mal-intencionada que roda comandos poderia transformar o
valor antes de imprimir. Para itens sensíveis, ligue "pedir aprovação a cada uso" (você vê o comando antes).

Onde fica cada item (rodada 5):
  onde = 'local'       só no servidor onde está (padrão; itens antigos sem o campo também)
         'todos'       em todos os aparelhos da conta (cada um guarda uma cópia trancada com a chave dele)
         'escolhidos'  só nos servidores da lista `servidores` (ids de aparelho da Conta Gota)
  Quem pode usar: gotas = ['*'] (todas) | ['servidor/gota', 'gota-local', …] (escolhidas) | [] + so_eu (nenhuma: só a pessoa)
  Id sem "servidor/" = gota deste servidor. Ao mandar uma cópia, os ids locais viram "este-servidor/gota".
  ja_em (só local, nunca viaja): aparelhos que já receberam a cópia; quem deixou de estar no destino recebe a versão nova e
  apaga a cópia dele (sem lápide: o item continua existindo onde ainda deve estar).

Uso: python3 cofre.py teste
"""
import base64, csv, hashlib, hmac, io, json, os, re, secrets, shlex, string, struct, threading, time, unicodedata, urllib.parse

VERSAO = b'c1'
ITERACOES_PIN = 200000
ITERACOES_EXPORT = 300000
MAX_ITENS = 5000
MAX_CAMPO = 16000
MAX_AUDITORIA = 3000
PENDENTE_S = 24 * 3600          # sugestão "guardar no cofre?" esquecida some sozinha
TENTATIVAS_LIVRES = 5
NOME_RE = re.compile(r'[a-z0-9][a-z0-9_-]{0,47}')
ONDE = ('local', 'todos', 'escolhidos')
USO = ('todas', 'escolhidas', 'nenhuma')
CAMPOS_VIAJAM = ('id', 'nome', 'tipo', 'titulo', 'campos', 'gotas', 'aprovar', 'tags', 'criado', 'mudado', 'usado', 'usos', 'origem',
                 'onde', 'servidores', 'so_eu', 'pin_de')
MARCADOR = re.compile(r'\{\{\s*cofre:([A-Za-z0-9_-]{1,48})(?:\.([a-z_]{1,20}))?\s*\}\}')

# tipo -> (nome, [(campo, rótulo, segredo)], campo principal)
TIPOS = {
    'login': ('Senha / login', [('site', 'Site', False), ('usuario', 'Usuário ou e-mail', False), ('senha', 'Senha', True),
                                ('totp', 'Código 2FA (TOTP)', True), ('obs', 'Observações', True)], 'senha'),
    'api': ('Chave de API', [('servico', 'Serviço', False), ('chave', 'Chave', True), ('obs', 'Observações', True)], 'chave'),
    'token': ('Token', [('servico', 'Serviço', False), ('token', 'Token', True), ('obs', 'Observações', True)], 'token'),
    'nota': ('Nota segura', [('nota', 'Nota', True)], 'nota'),
    'cartao': ('Cartão', [('titular', 'Nome no cartão', False), ('numero', 'Número', True), ('validade', 'Validade (MM/AA)', False),
                          ('cvv', 'CVV', True), ('obs', 'Observações', True)], 'numero'),
    'ssh': ('Servidor (SSH)', [('host', 'Endereço', False), ('porta', 'Porta', False), ('usuario', 'Usuário', False),
                               ('senha', 'Senha', True), ('chave_privada', 'Chave privada', True), ('obs', 'Observações', True)], 'senha'),
}


class Erro(Exception):
    """Erro para mostrar à pessoa (texto em português)."""


class Trancado(Erro):
    pass


class Bloqueado(Erro):
    def __init__(self, segundos):
        self.segundos = int(segundos)
        super().__init__(f'muitas tentativas erradas: espere {self.segundos} s')


# ---------------- cripto ----------------

def _b64(b):
    return base64.urlsafe_b64encode(b).decode().rstrip('=')


def _deb64(s):
    s = s.strip() if isinstance(s, str) else s.decode().strip()
    return base64.urlsafe_b64decode(s + '=' * (-len(s) % 4))


def _fluxo(kc, nonce, n):
    return b''.join(hmac.new(kc, nonce + i.to_bytes(8, 'big'), hashlib.sha256).digest() for i in range((n + 31) // 32))[:n]


def _xor(a, b):
    return (int.from_bytes(a, 'big') ^ int.from_bytes(b, 'big')).to_bytes(len(a), 'big') if a else b''


def chaves_de(k):
    return hmac.new(k, b'cifra', hashlib.sha256).digest(), hmac.new(k, b'mac', hashlib.sha256).digest()


def cifrar(chaves, dados, contexto=b''):
    if not isinstance(dados, (bytes, bytearray)):
        dados = (dados if isinstance(dados, str) else json.dumps(dados, ensure_ascii=False)).encode()
    kc, km = chaves
    nonce = secrets.token_bytes(16)
    ct = _xor(bytes(dados), _fluxo(kc, nonce, len(dados)))
    tag = hmac.new(km, VERSAO + contexto + nonce + ct, hashlib.sha256).digest()
    return _b64(VERSAO + nonce + ct + tag)


def decifrar(chaves, blob, contexto=b''):
    try:
        b = _deb64(blob)
    except Exception:
        raise ValueError('formato inválido')
    if len(b) < 2 + 16 + 32 or b[:2] != VERSAO:
        raise ValueError('formato inválido')
    kc, km = chaves
    nonce, ct, tag = b[2:18], b[18:-32], b[-32:]
    if not hmac.compare_digest(tag, hmac.new(km, VERSAO + contexto + nonce + ct, hashlib.sha256).digest()):
        raise ValueError('não abriu (chave errada ou arquivo adulterado)')
    return _xor(ct, _fluxo(kc, nonce, len(ct)))


def _gravar(cam, texto):
    tmp = f'{cam}.{os.getpid()}-{threading.get_ident()}.novo'
    fd = os.open(tmp, os.O_WRONLY | os.O_CREAT | os.O_TRUNC, 0o600)
    with os.fdopen(fd, 'w') as f:
        f.write(texto)
        f.flush()
        os.fsync(f.fileno())
    os.replace(tmp, cam)


# ---------------- utilidades (sem estado) ----------------

def normalizar(s):
    s = unicodedata.normalize('NFD', str(s or '').strip().lower())
    return ''.join(c for c in s if unicodedata.category(c) != 'Mn')


def nome_de(texto):
    """'Gmail pessoal' -> 'gmail-pessoal' (o nome que vai no marcador {{cofre:…}})."""
    s = re.sub(r'[^a-z0-9_-]+', '-', normalizar(texto)).strip('-_')
    s = re.sub(r'-{2,}', '-', s)[:48].strip('-_')
    return s or 'item'


def totp(semente, t=None):
    """Código 2FA atual (RFC 6238). Aceita a semente base32 ou o endereço otpauth://. Devolve (código, segundos restantes)."""
    s, digitos, periodo, alg = str(semente or '').strip(), 6, 30, 'sha1'
    if s.lower().startswith('otpauth://'):
        p = urllib.parse.parse_qs(urllib.parse.urlparse(s).query)
        s = (p.get('secret') or [''])[0]
        digitos = int((p.get('digits') or ['6'])[0])
        periodo = int((p.get('period') or ['30'])[0])
        alg = (p.get('algorithm') or ['SHA1'])[0].lower()
    if alg not in ('sha1', 'sha256', 'sha512') or not (6 <= digitos <= 8) or not (10 <= periodo <= 120):
        raise Erro('código 2FA com formato que eu não conheço')
    s = re.sub(r'[\s-]', '', s).upper()
    try:
        k = base64.b32decode(s + '=' * (-len(s) % 8))
    except Exception:
        raise Erro('a semente do código 2FA não é base32 válida')
    if not k:
        raise Erro('semente do código 2FA vazia')
    agora = time.time() if t is None else t
    hm = hmac.new(k, struct.pack('>Q', int(agora // periodo)), alg).digest()
    o = hm[-1] & 15
    n = (struct.unpack('>I', hm[o:o + 4])[0] & 0x7fffffff) % (10 ** digitos)
    return str(n).zfill(digitos), periodo - int(agora % periodo)


PALAVRAS = ('agua', 'areia', 'balao', 'banana', 'barco', 'bolo', 'brisa', 'cacau', 'caju', 'canela', 'chuva', 'cidade', 'coruja',
            'doce', 'estrela', 'farol', 'feijao', 'floresta', 'fogo', 'folha', 'gato', 'girassol', 'gota', 'janela', 'jardim',
            'lagoa', 'limao', 'livro', 'lua', 'manga', 'mar', 'mel', 'montanha', 'neve', 'nuvem', 'onda', 'ouro', 'pedra',
            'peixe', 'pipoca', 'planeta', 'ponte', 'praia', 'quintal', 'rio', 'sabia', 'sol', 'tatu', 'trigo', 'trovao', 'uva',
            'vento', 'verde', 'vidro', 'violao', 'zebra', 'cometa', 'cereja', 'baleia', 'ipe', 'tucano', 'jabuti', 'acai', 'caqui')


def gerar_senha(tamanho=20, simbolos=True, palavras=False):
    """Senha forte com o gerador seguro do sistema. palavras=True: frase de 5 palavras (fácil de digitar)."""
    if palavras:
        n = max(4, min(int(tamanho) if int(tamanho) < 12 else 5, 10))
        return '-'.join(secrets.choice(PALAVRAS) for _ in range(n)) + '-' + str(secrets.randbelow(90) + 10)
    tamanho = max(8, min(int(tamanho), 128))
    grupos = [string.ascii_lowercase, string.ascii_uppercase, string.digits] + (['!@#$%&*-_=+?'] if simbolos else [])
    todos = ''.join(grupos)
    while True:
        s = ''.join(secrets.choice(todos) for _ in range(tamanho))
        if all(any(c in g for c in s) for g in grupos):
            return s


def forca(senha):
    """0 (muito fraca) … 4 (forte), por uma estimativa simples de entropia."""
    s = str(senha or '')
    if not s:
        return 0
    conj = sum(n for t, n in ((string.ascii_lowercase, 26), (string.ascii_uppercase, 26), (string.digits, 10)) if any(c in t for c in s))
    conj += 33 if any(not c.isalnum() for c in s) else 0
    bits = len(set(s)) / max(len(s), 1) * len(s) * __import__('math').log2(max(conj, 2))
    if s.lower() in ('123456', '12345678', 'senha', 'password', 'qwerty', 'senha123', 'abc123', '123456789') or bits < 28:
        return 0
    return 1 if bits < 40 else 2 if bits < 60 else 3 if bits < 80 else 4


def qualificar(gotas, eu):
    """Ids de gota sem servidor ('gota') viram 'eu/gota' (para a cópia em outro aparelho continuar falando da mesma gota)."""
    if not eu:
        return list(gotas or [])
    return [g if g == '*' or '/' in g else f'{eu}/{g}' for g in (gotas or [])]


def destino(x, aparelho):
    """Este item deve ter cópia no aparelho?"""
    onde = x.get('onde') or 'local'
    return onde == 'todos' or (onde == 'escolhidos' and aparelho in (x.get('servidores') or []))


def uso_de(x):
    if x.get('so_eu'):
        return 'nenhuma'
    return 'todas' if '*' in (x.get('gotas') or []) else 'escolhidas'


def validar_campos(tipo, campos, mudados):
    """Confere só os campos que a pessoa mudou agora (itens antigos com dado torto continuam editáveis)."""
    v = {k: campos.get(k, '') for k in mudados if campos.get(k)}
    if tipo == 'cartao':
        if 'numero' in v and not 12 <= len(re.sub(r'[\s.-]', '', v['numero'])) <= 19 or 'numero' in v and not re.fullmatch(r'[\d\s.-]+', v['numero']):
            raise Erro('O número do cartão precisa ter de 12 a 19 dígitos.')
        if 'validade' in v:
            m = re.fullmatch(r'(\d{1,2})\s*/\s*(\d{2}|\d{4})', v['validade'])
            if not m or not 1 <= int(m.group(1)) <= 12:
                raise Erro('Validade do cartão inválida: use MM/AA (ex.: 08/29).')
        if 'cvv' in v and not re.fullmatch(r'\d{3,4}', v['cvv']):
            raise Erro('O CVV precisa ter 3 ou 4 números.')
    if tipo == 'ssh' and 'porta' in v and not (v['porta'].isdigit() and 1 <= int(v['porta']) <= 65535):
        raise Erro('A porta precisa ser um número de 1 a 65535 (a do SSH costuma ser 22).')


def luhn(num):
    d = [int(c) for c in num if c.isdigit()]
    if not 13 <= len(d) <= 19:
        return False
    s = sum(d[-1::-2]) + sum(sum(divmod(2 * x, 10)) for x in d[-2::-2])
    return s % 10 == 0


# Padrões de segredo que as pessoas colam no chat (guardar no cofre antes de a IA ver)
PADROES = [
    ('anthropic', 'api', r'sk-ant-[A-Za-z0-9_\-]{20,}'),
    ('openai', 'api', r'sk-(?:proj-|svcacct-)?[A-Za-z0-9_\-]{32,}'),
    ('github', 'token', r'(?:gh[pousr]_[A-Za-z0-9]{30,}|github_pat_[A-Za-z0-9_]{40,})'),
    ('gitlab', 'token', r'glpat-[A-Za-z0-9_\-]{20,}'),
    ('slack', 'token', r'xox[abprs]-[A-Za-z0-9-]{10,}'),
    ('aws', 'api', r'\bAKIA[0-9A-Z]{16}\b'),
    ('google', 'api', r'\bAIza[0-9A-Za-z_\-]{35}\b'),
    ('stripe', 'api', r'\b[rs]k_live_[0-9a-zA-Z]{20,}'),
    ('mercadopago', 'token', r'\bAPP_USR-[0-9A-Za-z-]{30,}'),
    ('telegram', 'token', r'\b\d{8,10}:AA[A-Za-z0-9_-]{30,}\b'),
    ('jwt', 'token', r'\beyJ[A-Za-z0-9_-]{10,}\.eyJ[A-Za-z0-9_-]{10,}\.[A-Za-z0-9_-]{10,}'),
    ('chave-ssh', 'ssh', r'-----BEGIN [A-Z ]*PRIVATE KEY-----[\s\S]+?-----END [A-Z ]*PRIVATE KEY-----'),
]
# "a senha do meu banco é X", "minha senha do gmail: X", "senha do wifi da casa é X", "senha do banco Xk9#pL2$" (sem "é" só
# quando o valor tem cara de senha: número e símbolo). Grupos: 1 rótulo, 3 de quê (até 3 palavras), 4 valor.
_ROTULO = re.compile(r'(?i)\b(senha|password|passwd|pin|token|api[ _-]?key|chave(?: de api| da api| secreta)?|secret|segredo)'
                     r'((?:\s+(?:do|da|de|dos|das|no|na|pro|pra|para(?:\s+[oa])?)(?:\s+(?:meu|minha|meus|minhas|seu|sua|nosso|nossa|o|a))?'
                     r'((?:\s+[\w.@-]{2,30}){1,3}?))?)'
                     r'(?:\s+(?:é|eh|e)\s+|\s*[:=]\s*|\s+(?=\S*\d)(?=\S*[^\w\s]))["\'“]?([^\s"\'”]{6,200})')
_CARTAO = re.compile(r'(?<![\d-])(?:[3-6]\d{3})(?:[ -]?\d{4}){2}[ -]?\d{1,7}(?![\d-])')


def detectar(texto):
    """Segredos que parecem ter sido digitados no chat: [{valor, tipo, nome, inicio, fim}] (sem sobreposição)."""
    t = str(texto or '')
    achados = []

    def add(ini, fim, valor, tipo, nome):
        if any(not (fim <= a['inicio'] or ini >= a['fim']) for a in achados) or MARCADOR.search(valor):
            return
        achados.append({'valor': valor, 'tipo': tipo, 'nome': nome, 'inicio': ini, 'fim': fim})
    for nome, tipo, p in PADROES:
        for m in re.finditer(p, t):
            add(m.start(), m.end(), m.group(0), tipo, nome)
    for m in _ROTULO.finditer(t):
        v = m.group(4).rstrip('.,;:?)')   # '!' fica: é comum no fim de senha
        if len(v) < 6 or v.startswith(('{{', 'http://', 'https://')) or v.lower() in ('fraca', 'forte', 'errada', 'correta', 'segura'):
            continue
        if not (re.search(r'[\d\W_]', v) or len(v) >= 12):   # "a senha é ótima" não é senha
            continue
        rot = normalizar(m.group(1))
        tipo = 'login' if rot in ('senha', 'password', 'passwd', 'pin') else 'api' if 'api' in rot or 'chave' in rot else 'token'
        onde = nome_de(m.group(3).split()[0]) if (m.group(3) or '').strip() else ''
        base = {'login': 'senha', 'api': 'chave', 'token': 'token'}[tipo]
        ini = m.start(4)
        add(ini, ini + len(v), v, tipo, f'{base}-{onde}' if onde else base)
    for m in _CARTAO.finditer(t):
        if luhn(m.group(0)):
            add(m.start(), m.end(), m.group(0), 'cartao', 'cartao')
    return sorted(achados, key=lambda a: a['inicio'])


def mascarar_com(texto, mascaras):
    """Valores curtos (menos de 8 caracteres) só como palavra inteira: "claude" dentro de "claude-opus" não some."""
    if not texto or not mascaras:
        return texto
    t = str(texto)
    for v, n in mascaras:
        if v not in t:
            continue
        if len(v) >= 8:
            t = t.replace(v, f'[cofre:{n}]')
        else:
            t = re.sub(r'(?<![\w-])' + re.escape(v) + r'(?![\w-])', f'[cofre:{n}]', t)
    return t


def substituir_shell(comando, valores):
    """Troca cada marcador {{cofre:…}} pelo valor, com as aspas certas para o lugar onde ele está no comando
    (fora de aspas, entre aspas simples ou entre aspas duplas): senhas com $, aspas ou espaços não quebram o comando."""
    out, i, est, n = [], 0, None, len(comando)
    while i < n:
        m = MARCADOR.match(comando, i)
        if m and m.group(0) in valores:
            v = valores[m.group(0)]
            out.append(v.replace("'", "'\\''") if est == "'" else re.sub(r'([\\"$`])', r'\\\1', v) if est == '"' else shlex.quote(v))
            i = m.end()
            continue
        c = comando[i]
        if c == '\\' and est != "'" and i + 1 < n:
            out.append(comando[i:i + 2])
            i += 2
            continue
        if est is None and c in ('"', "'"):
            est = c
        elif est is not None and c == est:
            est = None
        out.append(c)
        i += 1
    return ''.join(out)


# ---------------- importação de CSV (Chrome, Firefox, Bitwarden, 1Password, LastPass, KeePass, genérico) ----------------

_COLS = {
    'titulo': ('name', 'title', 'titulo', 'título', 'account', 'nome'),
    'site': ('url', 'login_uri', 'website', 'web site', 'site', 'origin_url', 'uri'),
    'usuario': ('username', 'login_username', 'login name', 'user', 'usuario', 'usuário', 'email', 'e-mail', 'login'),
    'senha': ('password', 'login_password', 'senha', 'pass'),
    'totp': ('totp', 'login_totp', 'otpauth', 'otp', 'one-time password'),
    'obs': ('note', 'notes', 'comments', 'extra', 'observacoes', 'observações', 'nota'),
    'tipo': ('type',),
    'pasta': ('folder', 'grouping', 'group', 'pasta'),
}


def ler_csv(texto):
    """Devolve (formato, [itens novos], {'sem_senha': n, 'invalidas': n}) de um CSV exportado por um gerenciador de senhas
    ou navegador. Aceita bytes (UTF-8, UTF-16 com BOM ou, se não for UTF-8, Windows-1252/Latin-1 do Excel antigo).
    invalidas: linhas que não dá para ler direito (ex.: uma aspa sem fechar engole as linhas seguintes)."""
    if isinstance(texto, (bytes, bytearray)):
        texto = texto_de_bytes(texto)
    texto = str(texto or '').lstrip('﻿')
    if not texto.strip():
        raise Erro('arquivo vazio')
    try:
        dial = csv.Sniffer().sniff(texto[:4096], delimiters=',;\t')
    except Exception:
        dial = csv.excel
    linhas = list(csv.reader(io.StringIO(texto), dial))
    if len(linhas) < 2:
        raise Erro('o CSV não tem linhas de dados')
    cab = [normalizar(c) for c in linhas[0]]
    idx = {k: next((cab.index(n) for n in nomes if n in cab), None) for k, nomes in _COLS.items()}
    if idx['senha'] is None and idx['obs'] is None:
        raise Erro('não achei a coluna de senha (exporte do Chrome, Firefox, Bitwarden, 1Password, LastPass ou KeePass)')
    fmt = ('Bitwarden' if 'login_password' in cab else 'Firefox' if 'formactionorigin' in cab else 'Chrome' if cab[:4] == ['name', 'url', 'username', 'password']
           else 'LastPass' if 'grouping' in cab else '1Password' if 'otpauth' in cab else 'KeePass' if 'login name' in cab else 'CSV')
    itens = []
    info = {'sem_senha': 0, 'invalidas': 0}
    curtos = [idx[k] for k in ('titulo', 'site', 'usuario', 'senha', 'totp') if idx[k] is not None]
    for l in linhas[1:]:
        if not any(c.strip() for c in l):
            continue
        if len(l) > len(cab) or any(i < len(l) and '\n' in l[i] for i in curtos):   # aspa sem fechar: juntou linhas
            info['invalidas'] += 1 + sum(c.rstrip('\r\n').count('\n') for c in l)
            continue
        v = lambda k: (l[idx[k]].strip() if idx[k] is not None and idx[k] < len(l) else '')
        senha, obs, site = v('senha'), v('obs'), v('site')
        if v('tipo') in ('note', '2', 'securenote') or (not senha and obs and not site):
            if obs:
                itens.append({'tipo': 'nota', 'titulo': v('titulo') or 'Nota importada', 'campos': {'nota': obs}})
            continue
        if not senha:
            info['sem_senha'] += 1
            continue
        host = urllib.parse.urlparse(site if '://' in site else 'https://' + site).hostname or '' if site else ''
        titulo = v('titulo') or (host[4:] if host.startswith('www.') else host) or 'Login importado'
        itens.append({'tipo': 'login', 'titulo': titulo, 'tags': [v('pasta')] if v('pasta') else [],
                      'campos': {'site': site, 'usuario': v('usuario'), 'senha': senha, 'totp': v('totp'), 'obs': obs}})
    return fmt, itens, info


def texto_de_bytes(b):
    """Arquivo de texto em bytes: UTF-8 (com ou sem BOM), UTF-16 com BOM, senão Windows-1252 (Excel no Windows)."""
    b = bytes(b)
    if b[:2] in (b'\xff\xfe', b'\xfe\xff'):
        return b.decode('utf-16')
    try:
        return b.decode('utf-8-sig')
    except UnicodeDecodeError:
        return b.decode('cp1252', errors='replace')


# ---------------- o cofre ----------------

class Cofre:
    def __init__(self, pasta, log=None):
        self.dir = os.path.join(pasta, 'cofre')
        self.log = log or (lambda m: None)
        self._trava = threading.RLock()
        self._chaves = None          # (kc, km) só em memória, enquanto destrancado
        self._dados = None           # {'itens': [...], 'apagados': {id: t}}
        self._mascaras = []          # [(variação do valor, nome)], da maior para a menor
        self._ultimo_uso = time.time()
        self.fixos = set()           # nomes que nunca saem deste aparelho (ex.: o token do canal do Telegram)

    # ----- arquivos -----

    def _cam(self, n):
        return os.path.join(self.dir, n)

    def _meta(self):
        try:
            with open(self._cam('meta.json')) as f:
                m = json.load(f)
                return m if isinstance(m, dict) else {}
        except Exception:
            return {}

    def _gravar_meta(self, m):
        _gravar(self._cam('meta.json'), json.dumps(m))

    def _garantir(self):
        os.makedirs(self.dir, mode=0o700, exist_ok=True)
        try:
            os.chmod(self.dir, 0o700)
        except OSError:
            pass
        if not os.path.exists(self._cam('chave')):
            _gravar(self._cam('chave'), _b64(secrets.token_bytes(32)))
        else:
            os.chmod(self._cam('chave'), 0o600)

    def _chave_aparelho(self):
        with open(self._cam('chave')) as f:
            k = _deb64(f.read())
        if len(k) != 32:
            raise Erro('a chave do cofre está corrompida')
        return k

    def _k(self, pin_k=b''):
        return hmac.new(self._chave_aparelho(), b'gota-cofre-v1' + pin_k, hashlib.sha256).digest()

    def _verificador(self, k):
        return _b64(hmac.new(k, b'verificador', hashlib.sha256).digest())

    # ----- trancar / destrancar -----

    def tem_pin(self):
        return bool(self._meta().get('pin'))

    def trancado(self):
        return self._chaves is None

    def abrir(self):
        """Sem PIN: abre sozinho (chave do aparelho). Com PIN: continua trancado até destrancar(pin)."""
        with self._trava:
            self._garantir()
            if self._chaves is not None:
                return True
            m = self._meta()
            if m.get('pin'):
                return False
            k = self._k()
            if not m.get('verificador'):
                m['verificador'] = self._verificador(k)
                self._gravar_meta(m)
            elif not hmac.compare_digest(m['verificador'], self._verificador(k)):
                raise Erro('a chave deste aparelho não abre o cofre (o arquivo foi trocado?)')
            self._carregar(chaves_de(k))
            return True

    def destrancar(self, pin, origem=''):
        """Confere o PIN e abre. PIN errado entra na Atividade: na hora, se o cofre já está aberto (ver, copiar, exportar);
        senão fica anotado em meta.json (só a hora e de onde, nada secreto) e entra na Atividade quando o PIN certo abrir."""
        with self._trava:
            self._garantir()
            m = self._meta()
            if not m.get('pin'):
                return self.abrir()
            espera = float(m.get('bloqueado_ate') or 0) - time.time()
            if espera > 0:
                raise Bloqueado(espera + 1)
            p = m['pin']
            pin_k = hashlib.pbkdf2_hmac('sha256', str(pin or '').encode(), _deb64(p['sal']), int(p.get('it') or ITERACOES_PIN))
            k = self._k(pin_k)
            if not hmac.compare_digest(str(m.get('verificador') or ''), self._verificador(k)):
                m['falhas'] = int(m.get('falhas') or 0) + 1
                if m['falhas'] >= TENTATIVAS_LIVRES:
                    m['bloqueado_ate'] = time.time() + min(30 * 2 ** (m['falhas'] - TENTATIVAS_LIVRES), 3600)
                if self._chaves is None:
                    m['erros_pin'] = (list(m.get('erros_pin') or []) + [[round(time.time(), 3), str(origem or '')[:80]]])[-50:]
                self._gravar_meta(m)
                self.log(f'cofre: PIN errado ({m["falhas"]}ª vez)')
                if self._chaves is not None:
                    self.auditar(acao='pin_errado', gota='', itens=[], origem=origem, motivo=f'{m["falhas"]}ª tentativa errada seguida')
                raise Erro('PIN errado.')
            erros = m.pop('erros_pin', None) or []
            m['falhas'], m['bloqueado_ate'] = 0, 0
            self._gravar_meta(m)
            self._carregar(chaves_de(k))
            for t, de in erros:
                self.auditar(acao='pin_errado', gota='', itens=[], origem=de, motivo='com o cofre trancado', t=t)
            return True

    def trancar(self):
        with self._trava:
            if self.tem_pin():
                self._chaves, self._dados, self._mascaras = None, None, []

    def auto_trancar(self, minutos):
        """Com PIN, tranca depois de N minutos sem uso (0 = nunca)."""
        if minutos and self._chaves is not None and self.tem_pin() and time.time() - self._ultimo_uso > minutos * 60:
            self.trancar()
            self.log('cofre: trancado por falta de uso')

    def definir_pin(self, pin_atual, pin_novo):
        """Liga, troca ou tira (pin_novo vazio) o PIN. Recifra tudo com a chave nova."""
        with self._trava:
            if self.tem_pin():
                self.destrancar(pin_atual)
            else:
                self.abrir()
            pin_novo = str(pin_novo or '')
            if pin_novo and (len(pin_novo) < 4 or len(pin_novo) > 128):
                raise Erro('o PIN precisa ter de 4 a 128 caracteres')
            m = self._meta()
            if pin_novo:
                sal = secrets.token_bytes(16)
                k = self._k(hashlib.pbkdf2_hmac('sha256', pin_novo.encode(), sal, ITERACOES_PIN))
                m['pin'] = {'sal': _b64(sal), 'it': ITERACOES_PIN}
            else:
                k = self._k()
                m.pop('pin', None)
            auditoria = self.auditoria(MAX_AUDITORIA)
            self._chaves = chaves_de(k)
            m['verificador'], m['falhas'], m['bloqueado_ate'] = self._verificador(k), 0, 0
            self._salvar()
            linhas = [cifrar(self._chaves, a, b'auditoria') for a in reversed(auditoria)]
            _gravar(self._cam('auditoria.dat'), '\n'.join(linhas) + ('\n' if linhas else ''))
            self._gravar_meta(m)
            self.log('cofre: PIN ' + ('definido' if pin_novo else 'removido'))

    def _carregar(self, chaves):
        cam = self._cam('itens.dat')
        if os.path.exists(cam):
            with open(cam) as f:
                d = json.loads(decifrar(chaves, f.read(), b'itens').decode())
        else:
            d = {}
        d.setdefault('itens', [])
        d.setdefault('apagados', {})
        self._chaves, self._dados = chaves, d
        self._ultimo_uso = time.time()
        agora = time.time()
        velhos = [x for x in d['itens'] if x.get('pendente') and float(x.get('expira') or 0) < agora]
        if velhos:
            for x in velhos:
                d['itens'].remove(x)
            self._salvar()
        self._refazer_mascaras()

    def _exigir(self):
        if self._chaves is None:
            self.abrir()
        if self._chaves is None:
            raise Trancado('o cofre está trancado: destranque com o PIN em Cofre')
        self._ultimo_uso = time.time()
        return self._dados

    def _salvar(self):
        _gravar(self._cam('itens.dat'), cifrar(self._chaves, self._dados, b'itens'))
        self._refazer_mascaras()

    # ----- máscaras (redação) -----

    def _refazer_mascaras(self):
        l = []
        for x in (self._dados or {}).get('itens', []):
            for campo, _, seg in TIPOS.get(x['tipo'], ('', []))[1]:
                v = str((x.get('campos') or {}).get(campo) or '')
                if not seg or len(v) < 5:
                    continue
                for var in {v, urllib.parse.quote(v, safe=''), base64.b64encode(v.encode()).decode().rstrip('='),
                            json.dumps(v)[1:-1], v.strip()}:
                    if len(var) >= 5:
                        l.append((var, x['nome']))
                if '\n' in v:   # chave privada: cada linha longa também
                    l += [(ln.strip(), x['nome']) for ln in v.splitlines() if len(ln.strip()) >= 16]
        l.sort(key=lambda p: -len(p[0]))
        self._mascaras = l

    def mascarar(self, texto):
        """Troca qualquer valor do cofre que apareça no texto por [cofre:nome]."""
        return mascarar_com(texto, self._mascaras)

    def valores_para_mascarar(self, nomes=None):
        return [(v, n) for v, n in self._mascaras if nomes is None or n in nomes]

    # ----- itens -----

    @staticmethod
    def _resumo(x):
        tipo = TIPOS.get(x['tipo'])
        c = x.get('campos') or {}
        pub = {k: c.get(k, '') for k, _, seg in tipo[1] if not seg}
        return {'id': x['id'], 'nome': x['nome'], 'tipo': x['tipo'], 'tipo_nome': tipo[0], 'titulo': x.get('titulo') or x['nome'],
                'campos': pub, 'tem': [k for k, _, seg in tipo[1] if seg and c.get(k)], 'gotas': x.get('gotas') or [],
                'aprovar': bool(x.get('aprovar')), 'tags': x.get('tags') or [], 'criado': x.get('criado'), 'mudado': x.get('mudado'),
                'usado': x.get('usado'), 'usos': x.get('usos') or 0, 'forca': forca(c.get('senha')) if x['tipo'] == 'login' and c.get('senha') else None,
                'pendente': bool(x.get('pendente')), 'origem': x.get('origem') or '', 'onde': x.get('onde') or 'local',
                'servidores': x.get('servidores') or [], 'uso': uso_de(x), 'ja_em': x.get('ja_em') or [], 'pin_de': x.get('pin_de') or ''}

    def listar(self, q='', tipo='', eu=''):
        d = self._exigir()
        qn = normalizar(q)
        l = []
        for x in d['itens']:
            if tipo and x['tipo'] != tipo:
                continue
            r = self._resumo(x)
            if eu:
                r['gotas'] = qualificar(r['gotas'], eu)
            if qn and qn not in normalizar(' '.join([r['nome'], r['titulo'], *map(str, r['campos'].values()), *r['tags']])):
                continue
            l.append(r)
        senhas = [((x.get('campos') or {}).get('senha') or '') for x in d['itens'] if x['tipo'] == 'login']
        repetidas = {s for s in senhas if s and senhas.count(s) > 1}
        por_id = {x['id']: x for x in d['itens']}
        for r in l:
            r['repetida'] = bool(r['tipo'] == 'login' and ((por_id[r['id']].get('campos') or {}).get('senha') in repetidas))
        l.sort(key=lambda r: (not r['pendente'], normalizar(r['titulo'])))
        return l

    def _achar(self, ref):
        d = self._exigir()
        ref = str(ref or '')
        return next((x for x in d['itens'] if x['id'] == ref), None) or next((x for x in d['itens'] if x['nome'] == ref.lower()), None)

    def pegar(self, ref, revelar=False):
        x = self._achar(ref)
        if not x:
            raise Erro('item não encontrado no cofre')
        r = self._resumo(x)
        if revelar:
            r['segredos'] = {k: (x.get('campos') or {}).get(k, '') for k, _, seg in TIPOS[x['tipo']][1] if seg}
        return r

    def _nome_livre(self, base, menos=None):
        base = nome_de(base)
        usados = {x['nome'] for x in self._dados['itens'] if x['id'] != menos}
        if base not in usados:
            return base
        i = 2
        while f'{base[:44]}-{i}' in usados:
            i += 1
        return f'{base[:44]}-{i}'

    def salvar(self, item, origem=''):
        """Cria ou muda um item. Campos secretos ausentes (None) ficam como estavam (editar sem revelar)."""
        with self._trava:
            d = self._exigir()
            if not isinstance(item, dict):
                raise Erro('item inválido')
            atual = next((x for x in d['itens'] if x['id'] == item.get('id')), None) if item.get('id') else None
            tipo = str(item.get('tipo') or (atual or {}).get('tipo') or 'login')
            if tipo not in TIPOS:
                raise Erro('tipo inválido')
            if not atual and len(d['itens']) >= MAX_ITENS:
                raise Erro('o cofre está cheio')
            campos_in = item.get('campos') if isinstance(item.get('campos'), dict) else {}
            campos = dict((atual or {}).get('campos') or {}) if atual and atual['tipo'] == tipo else {}
            for k, _, seg in TIPOS[tipo][1]:
                if k in campos_in and campos_in[k] is not None:
                    v = str(campos_in[k])
                    if len(v) > MAX_CAMPO:
                        raise Erro(f'o campo {k} é grande demais')
                    campos[k] = v if k in ('nota', 'chave_privada', 'obs') else v.strip()
            campos = {k: v for k, v in campos.items() if v and k in {c for c, _, _ in TIPOS[tipo][1]}}
            validar_campos(tipo, campos, [k for k in campos_in if campos_in[k] is not None] if atual and atual['tipo'] == tipo else list(campos))
            if campos.get('totp') and (campos_in.get('totp') is not None or not atual):
                totp(campos['totp'])   # confere já (erro claro se a semente for inválida)
            if not any(campos.get(k) for k, _, seg in TIPOS[tipo][1] if seg):
                raise Erro('preencha pelo menos um campo secreto (senha, chave, token, nota…)')
            titulo = str(item.get('titulo') or (atual or {}).get('titulo') or campos.get('site') or campos.get('servico')
                         or campos.get('host') or TIPOS[tipo][0]).strip()[:120]
            nome_pedido = str(item.get('nome') or '').strip()
            if nome_pedido and not NOME_RE.fullmatch(nome_pedido):
                nome_pedido = nome_de(nome_pedido)
            nome = (nome_pedido if nome_pedido and not any(x['nome'] == nome_pedido and x is not atual for x in d['itens'])
                    else self._nome_livre(nome_pedido or titulo, (atual or {}).get('id'))) if (nome_pedido or not atual) else atual['nome']
            gotas = item.get('gotas', (atual or {}).get('gotas', ['*']))
            gotas = ['*'] if not isinstance(gotas, list) or '*' in gotas else [str(g)[:120] for g in gotas][:100]
            so_eu = bool((atual or {}).get('so_eu'))
            uso = item.get('uso')
            if uso is not None:
                if uso not in USO:
                    raise Erro('"quem pode usar" inválido')
                so_eu = uso == 'nenhuma'
                gotas = ['*'] if uso == 'todas' else [] if uso == 'nenhuma' else [g for g in gotas if g != '*']
            elif 'gotas' in item:
                so_eu = False
            onde = str(item.get('onde') or (atual or {}).get('onde') or 'local')
            if onde not in ONDE:
                raise Erro('"onde fica" inválido')
            servs = item.get('servidores', (atual or {}).get('servidores') or [])
            servs = [str(v)[:80] for v in servs if v][:50] if isinstance(servs, list) and onde == 'escolhidos' else []
            agora = round(time.time(), 3)
            novo = dict(atual or {}, tipo=tipo, titulo=titulo, nome=nome, campos=campos, gotas=gotas, so_eu=so_eu, onde=onde, servidores=servs,
                        aprovar=bool(item.get('aprovar', (atual or {}).get('aprovar', tipo == 'cartao'))),
                        tags=[str(t)[:30] for t in (item.get('tags') if isinstance(item.get('tags'), list) else (atual or {}).get('tags') or [])][:10],
                        mudado=agora)
            if 'pendente' in item and not item['pendente']:
                novo.pop('pendente', None)
                novo.pop('expira', None)
            if not so_eu:
                novo.pop('so_eu', None)
            if atual:
                d['itens'][d['itens'].index(atual)] = novo
            else:
                novo.update(id=secrets.token_hex(8), criado=agora, origem=origem or 'manual')
                novo.pop('ja_em', None)
                if item.get('pendente'):
                    novo.update(pendente=True, expira=agora + PENDENTE_S)
                d['itens'].append(novo)
            self._salvar()
            return self._resumo(novo)

    def apagar(self, ref):
        with self._trava:
            x = self._achar(ref)
            if not x:
                raise Erro('item não encontrado no cofre')
            self._dados['itens'].remove(x)
            self._dados['apagados'][x['id']] = round(time.time(), 3)
            if len(self._dados['apagados']) > 2000:
                for k in sorted(self._dados['apagados'], key=self._dados['apagados'].get)[:500]:
                    del self._dados['apagados'][k]
            self._salvar()
            return x['nome']

    def totp_de(self, ref):
        x = self._achar(ref)
        if not x or not (x.get('campos') or {}).get('totp'):
            raise Erro('esse item não tem código 2FA')
        return totp(x['campos']['totp'])

    # ----- uso pelas gotas -----

    @staticmethod
    def liberado(x, gota, eu=''):
        """A gota está na lista de quem pode usar? gota = 'id' (deste servidor) ou 'servidor/id' (de outro)."""
        if x.get('so_eu') or x.get('uso') == 'nenhuma':
            return False
        ids = x.get('gotas') or []
        if '*' in ids or gota in ids:
            return True
        if eu and '/' in gota and gota.split('/', 1)[0] == eu:
            return gota.split('/', 1)[1] in ids        # 'eu/gota' pedindo, item com o id antigo 'gota'
        return bool(eu) and '/' not in gota and f'{eu}/{gota}' in ids

    @staticmethod
    def permissao(resumo_ou_item, gota, eu=''):
        """'sim'; 'aprovar' (pedir à pessoa: não liberado ou aprovação a cada uso); 'nao' (item "só eu vejo")."""
        x = resumo_ou_item
        if x.get('so_eu') or x.get('uso') == 'nenhuma':
            return 'nao'
        return 'sim' if Cofre.liberado(x, gota, eu) and not x.get('aprovar') else 'aprovar'

    def referencias(self, texto):
        """Marcadores no texto: [(trecho, nome, campo)]. Erro se algum item não existe."""
        self._exigir()
        refs = []
        for m in MARCADOR.finditer(str(texto or '')):
            x = self._achar(m.group(1).lower())
            if not x:
                raise Erro(f'não há "{m.group(1)}" no cofre (veja os nomes com: cofre listar)')
            campo = m.group(2) or TIPOS[x['tipo']][2]
            if x['tipo'] == 'ssh' and not m.group(2) and not (x.get('campos') or {}).get('senha'):
                campo = 'chave_privada'
            validos = {c for c, _, _ in TIPOS[x['tipo']][1]}
            if campo not in validos:
                raise Erro(f'"{x["nome"]}" não tem o campo "{campo}" (campos: {", ".join(sorted(validos))})')
            refs.append((m.group(0), x['nome'], campo))
        return refs

    def valor(self, nome, campo):
        x = self._achar(nome)
        if not x:
            raise Erro(f'não há "{nome}" no cofre')
        v = (x.get('campos') or {}).get(campo) or ''
        if campo == 'totp' and v:
            return totp(v)[0]   # a gota recebe o código do momento, nunca a semente
        if not v:
            raise Erro(f'"{nome}" está sem {campo}')
        return v

    def marcar_uso(self, nomes):
        with self._trava:
            d = self._exigir()
            agora = round(time.time(), 3)
            for x in d['itens']:
                if x['nome'] in nomes:
                    x['usado'] = agora
                    x['usos'] = int(x.get('usos') or 0) + 1
            self._salvar()

    # ----- auditoria (cada linha um blob) -----

    def auditar(self, **e):
        with self._trava:
            if self._chaves is None:
                return
            e = dict(e, t=round(float(e.get('t') or time.time()), 3))
            cam = self._cam('auditoria.dat')
            with open(cam, 'a') as f:
                f.write(cifrar(self._chaves, e, b'auditoria') + '\n')
            os.chmod(cam, 0o600)
            if os.path.getsize(cam) > MAX_AUDITORIA * 900:
                linhas = open(cam).read().splitlines()[-MAX_AUDITORIA:]
                _gravar(cam, '\n'.join(linhas) + '\n')

    def auditoria(self, limite=200, item=None):
        self._exigir()
        cam = self._cam('auditoria.dat')
        if not os.path.exists(cam):
            return []
        l = []
        for ln in reversed(open(cam).read().splitlines()):
            try:
                e = json.loads(decifrar(self._chaves, ln, b'auditoria').decode())
            except Exception:
                continue
            if item and item not in (e.get('itens') or []) and e.get('item') != item:
                continue
            l.append(e)
            if len(l) >= limite:
                break
        return l

    # ----- importar / exportar / sincronizar -----

    def importar_csv(self, texto):
        fmt, novos, info = ler_csv(texto)
        with self._trava:
            d = self._exigir()
            ja = {(normalizar((x.get('campos') or {}).get('site')), normalizar((x.get('campos') or {}).get('usuario')),
                   (x.get('campos') or {}).get('senha')) for x in d['itens'] if x['tipo'] == 'login'}
            ok = rep = erro = 0
            for it in novos:
                c = it['campos']
                if it['tipo'] == 'login' and (normalizar(c.get('site')), normalizar(c.get('usuario')), c.get('senha')) in ja:
                    rep += 1
                    continue
                try:
                    self.salvar(it, origem='importado:' + fmt)
                    ok += 1
                except Erro:
                    erro += 1      # ex.: código 2FA que não é base32
            return {'formato': fmt, 'importados': ok, 'pulados': rep, 'sem_senha': info['sem_senha'], 'invalidas': info['invalidas'] + erro}

    def exportar(self, senha, sem_protegidos=False):
        """Arquivo cifrado com uma senha escolhida na hora (abre em outra Gota com importar_exportacao). Nada fica de fora da
        parte cifrada (nem quantos itens são). sem_protegidos: deixa de fora as cópias que vieram de um servidor com PIN."""
        if len(str(senha or '')) < 8:
            raise Erro('Use uma senha de exportação com pelo menos 8 caracteres.')
        d = self._exigir()
        sal = secrets.token_bytes(16)
        k = hashlib.pbkdf2_hmac('sha256', str(senha).encode(), sal, ITERACOES_EXPORT)
        corpo = {'itens': [{k2: v for k2, v in x.items() if k2 not in ('pendente', 'expira', 'ja_em')} for x in d['itens']
                           if not x.get('pendente') and not (sem_protegidos and x.get('pin_de'))]}
        return json.dumps({'formato': 'gota-cofre', 'versao': 1, 'sal': _b64(sal), 'it': ITERACOES_EXPORT,
                           'blob': cifrar(chaves_de(k), corpo, b'exportacao')})

    def importar_exportacao(self, texto, senha):
        try:
            o = json.loads(texto)
            assert o.get('formato') == 'gota-cofre'
        except Exception:
            raise Erro('esse arquivo não é uma exportação do cofre da Gota')
        k = hashlib.pbkdf2_hmac('sha256', str(senha or '').encode(), _deb64(o['sal']), int(o.get('it') or ITERACOES_EXPORT))
        try:
            corpo = json.loads(decifrar(chaves_de(k), o['blob'], b'exportacao').decode())
        except ValueError:
            raise Erro('senha de exportação errada')
        return self.mesclar(corpo)

    def pacote(self, para=None, eu='', sem_segredos=False):
        """Itens (com segredos) para outro aparelho da conta, pelo canal trancado da rede. para=None: mudança para o cofre
        central (tudo, MENOS os itens "só neste servidor", que nunca saem daqui). Com para: só o que deve ficar lá, mais o que
        já estava lá e saiu do destino (lá ele é apagado).
        Com PIN aqui, cada item leva pin_de (este servidor): lá ele só fica num cofre com PIN.
        sem_segredos (destino sem PIN): vai só um aviso sem valores para lá apagar as cópias que já tinha."""
        d = self._exigir()
        pin = self.tem_pin()
        l = []
        for x in d['itens']:
            if x.get('pendente') or x.get('nome') in self.fixos:
                continue
            if para is None and (x.get('onde') or 'local') == 'local':
                continue
            if para is not None and not (destino(x, para) or para in (x.get('ja_em') or [])):
                continue
            if sem_segredos:
                l.append({'id': x['id'], 'nome': x['nome'], 'tipo': x['tipo'], 'titulo': x.get('titulo') or x['nome'], 'campos': {},
                          'onde': 'local', 'servidores': [], 'mudado': round(float(x.get('mudado') or 0) + 0.001, 3)})
                continue
            y = {k: x[k] for k in CAMPOS_VIAJAM if k in x}
            y['gotas'] = qualificar(y.get('gotas'), eu)
            if pin and not y.get('pin_de'):
                y['pin_de'] = eu or 'local'
            l.append(y)
        return {'itens': l, 'apagados': d['apagados'] if para is not None else {}}

    def locais(self):
        """Quantos itens "só neste servidor" ficam aqui (não vão para o cofre central)."""
        d = self._exigir()
        return len([x for x in d['itens'] if not x.get('pendente') and x.get('nome') not in self.fixos and (x.get('onde') or 'local') == 'local'])

    def protegidos_de_fora(self, eu=''):
        """Ids das cópias que vieram de um servidor com PIN (saem daqui quando este cofre fica sem PIN)."""
        d = self._exigir()
        return {x['id'] for x in d['itens'] if x.get('pin_de') and x.get('pin_de') != (eu or 'local')}

    def tem_compartilhados(self):
        d = self._exigir()
        return any((x.get('onde') or 'local') != 'local' or x.get('ja_em') for x in d['itens'])

    def marcar_enviado(self, para, ids):
        """Depois de mandar o pacote: lembra quem tem cópia (para avisar quando sair do destino)."""
        with self._trava:
            d = self._exigir()
            mudou = False
            for x in d['itens']:
                if x['id'] not in ids:
                    continue
                ja = set(x.get('ja_em') or [])
                novo = (ja | {para}) if destino(x, para) else (ja - {para})
                if novo != ja:
                    x['ja_em'], mudou = sorted(novo), True
                    if not x['ja_em']:
                        x.pop('ja_em')
            if mudou:
                self._salvar()

    def retirar(self, ids=None):
        """Tira itens deste aparelho SEM lápide (o item continua nos outros). ids=None: todos (menos os fixos)."""
        with self._trava:
            d = self._exigir()
            antes = len(d['itens'])
            d['itens'] = [x for x in d['itens'] if x.get('nome') in self.fixos or (ids is not None and x['id'] not in ids)]
            if len(d['itens']) != antes:
                self._salvar()
            return antes - len(d['itens'])

    def compartilhar_todos(self):
        """O antigo "sincronizar tudo": todos os itens passam a ficar em todos os aparelhos."""
        with self._trava:
            d = self._exigir()
            n, agora = 0, round(time.time(), 3)
            for x in d['itens']:
                if not x.get('pendente') and x.get('nome') not in self.fixos and (x.get('onde') or 'local') != 'todos':
                    x.update(onde='todos', servidores=[], mudado=agora)
                    n += 1
            if n:
                self._salvar()
            return n

    def mesclar(self, p, eu=None, de=None):
        """Junta itens de outro aparelho ou de uma exportação: vale o mais novo (mudado); apagados também viajam.
        eu (sincronização por item): depois de juntar, o que veio e não deve ficar aqui sai (sem lápide).
        de: quem mandou (passa a constar em ja_em: as mudanças daqui voltam para lá)."""
        with self._trava:
            d = self._exigir()
            novos = mudados = recusados = 0
            vindos = set()
            sem_pin = de is not None and not self.tem_pin()
            apag = p.get('apagados') if isinstance(p.get('apagados'), dict) else {}
            por_id = {x['id']: x for x in d['itens']}
            for iid, t in apag.items():
                x = por_id.get(iid)
                if x and float(x.get('mudado') or 0) < float(t):
                    d['itens'].remove(x)
                    mudados += 1
                d['apagados'][iid] = max(float(t), float(d['apagados'].get(iid) or 0))
            for x in (p.get('itens') or [])[:MAX_ITENS]:
                if not isinstance(x, dict) or x.get('tipo') not in TIPOS or not isinstance(x.get('id'), str) or not NOME_RE.fullmatch(str(x.get('nome') or '')):
                    continue
                if float(d['apagados'].get(x['id']) or 0) >= float(x.get('mudado') or 0):
                    continue
                if sem_pin and x.get('pin_de') and x.get('campos'):   # veio de um cofre com PIN: só fica num cofre com PIN
                    recusados += 1
                    continue
                atual = next((y for y in d['itens'] if y['id'] == x['id']), None)
                limpo = {k: x[k] for k in CAMPOS_VIAJAM if k in x}
                if not isinstance(limpo.get('campos'), dict) or not isinstance(limpo.get('gotas', []), list):
                    continue
                if limpo.get('onde') not in (None,) + ONDE or not isinstance(limpo.get('servidores', []), list):
                    continue
                if atual:
                    if float(x.get('mudado') or 0) > float(atual.get('mudado') or 0):
                        if atual.get('ja_em'):
                            limpo['ja_em'] = atual['ja_em']
                        d['itens'][d['itens'].index(atual)] = limpo
                        mudados += 1
                        vindos.add(x['id'])
                    elif de:   # a versão daqui é mais nova: quem mandou tem uma cópia velha (a próxima ida leva a nova)
                        atual['ja_em'] = sorted(set(atual.get('ja_em') or []) | {de})
                    continue
                vindos.add(x['id'])
                if any(y['nome'] == limpo['nome'] for y in d['itens']):
                    limpo['nome'] = self._nome_livre(limpo['nome'])
                d['itens'].append(limpo)
                novos += 1
            saiu = 0
            if eu is not None:   # só o que veio de lá e ganhou: o que é daqui e mais novo fica
                for x in [y for y in d['itens'] if y['id'] in vindos]:
                    if not destino(x, eu):
                        d['itens'].remove(x)       # deixou de ser compartilhado com este aparelho: a cópia sai
                        saiu += 1
                    elif de:
                        x['ja_em'] = sorted(set(x.get('ja_em') or []) | {de})
            self._salvar()
            return {'novos': novos, 'mudados': mudados, 'saiu': saiu, 'recusados': recusados}

    def estado(self):
        m = self._meta()
        e = {'existe': os.path.exists(self._cam('itens.dat')), 'tem_pin': bool(m.get('pin')), 'trancado': self._chaves is None,
             'bloqueado': max(0, int(float(m.get('bloqueado_ate') or 0) - time.time())), 'tipos': {k: v[0] for k, v in TIPOS.items()}}
        if self._chaves is not None:
            e['itens'] = len(self._dados['itens'])
        return e


# ---------------- testes ----------------

def _testes():
    import tempfile, unittest

    class T(unittest.TestCase):
        def setUp(self):
            self.d = tempfile.mkdtemp()
            self.c = Cofre(self.d)
            self.c.abrir()

        def test_ida_volta_e_disco(self):
            self.c.salvar({'tipo': 'api', 'titulo': 'OpenAI', 'campos': {'servico': 'OpenAI', 'chave': 'sk-segredo-muito-secreto-123'}})
            for n in os.listdir(os.path.join(self.d, 'cofre')):
                self.assertNotIn(b'sk-segredo', open(os.path.join(self.d, 'cofre', n), 'rb').read())
                self.assertEqual(os.stat(os.path.join(self.d, 'cofre', n)).st_mode & 0o077, 0)
            c2 = Cofre(self.d)
            c2.abrir()
            self.assertEqual(c2.valor('openai', 'chave'), 'sk-segredo-muito-secreto-123')

        def test_adulterado(self):
            self.c.salvar({'tipo': 'nota', 'titulo': 'x', 'campos': {'nota': 'abcdefgh'}})
            cam = os.path.join(self.d, 'cofre', 'itens.dat')
            b = bytearray(_deb64(open(cam).read()))
            b[20] ^= 1
            open(cam, 'w').write(_b64(bytes(b)))
            with self.assertRaises(ValueError):
                Cofre(self.d).abrir()

        def test_contexto(self):
            k = chaves_de(b'k' * 32)
            with self.assertRaises(ValueError):
                decifrar(k, cifrar(k, 'x', b'itens'), b'auditoria')

        def test_pin_e_limite(self):
            self.c.salvar({'tipo': 'token', 'titulo': 'GH', 'campos': {'token': 'ghp_abcdefghijklmnop'}})
            self.c.definir_pin('', '4321')
            c2 = Cofre(self.d)
            self.assertFalse(c2.abrir())
            with self.assertRaises(Trancado):
                c2.listar()
            for _ in range(TENTATIVAS_LIVRES):
                with self.assertRaises(Erro):
                    c2.destrancar('0000')
            with self.assertRaises(Bloqueado):
                c2.destrancar('4321')
            m = c2._meta(); m['bloqueado_ate'] = 0; c2._gravar_meta(m)
            c2.destrancar('4321')
            self.assertEqual(c2.valor('gh', 'token'), 'ghp_abcdefghijklmnop')
            self.assertTrue(c2.auditoria() == [] or isinstance(c2.auditoria(), list))
            c2.definir_pin('4321', '')
            c3 = Cofre(self.d)
            self.assertTrue(c3.abrir())

        def test_mascarar(self):
            self.c.salvar({'tipo': 'login', 'titulo': 'Gmail', 'nome': 'gmail', 'campos': {'usuario': 'eu@x.com', 'senha': 'S3nh@-forte!'}})
            t = self.c.mascarar('a senha é S3nh@-forte! e em url S3nh%40-forte%21 e b64 ' + base64.b64encode(b'S3nh@-forte!').decode())
            self.assertNotIn('S3nh', t)
            self.assertIn('[cofre:gmail]', t)
            self.assertIn('eu@x.com', self.c.mascarar('eu@x.com'))   # usuário não é segredo

        def test_substituir_shell(self):
            import subprocess
            v = {'{{cofre:a}}': "x'y\"z $HOME `id` \\ fim"}
            for cmd in ("printf %s {{cofre:a}}", "printf %s '{{cofre:a}}'", 'printf %s "{{cofre:a}}"', 'printf %s "pre-{{cofre:a}}-pos"'):
                out = subprocess.run(['bash', '-c', substituir_shell(cmd, v)], capture_output=True, text=True).stdout
                self.assertEqual(out.replace('pre-', '').replace('-pos', ''), v['{{cofre:a}}'], cmd)

        def test_mascara_palavra(self):
            self.assertEqual(mascarar_com('claude-opus e claude', [('claude', 'x')]), 'claude-opus e [cofre:x]')

        def test_referencias(self):
            self.c.salvar({'tipo': 'ssh', 'titulo': 'VPS', 'nome': 'vps', 'campos': {'host': '1.2.3.4', 'usuario': 'root', 'chave_privada': 'AAAA\nBBBB'}})
            r = self.c.referencias('ssh {{cofre:vps.usuario}}@{{cofre:vps.host}} -i <(echo "{{cofre:vps}}")')
            self.assertEqual([x[2] for x in r], ['usuario', 'host', 'chave_privada'])
            with self.assertRaises(Erro):
                self.c.referencias('{{cofre:naoexiste}}')
            with self.assertRaises(Erro):
                self.c.referencias('{{cofre:vps.cvv}}')

        def test_totp(self):
            # RFC 6238, SHA1, T=59 -> 94287082 (8 dígitos)
            uri = 'otpauth://totp/x?secret=GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ&digits=8'
            self.assertEqual(totp(uri, 59)[0], '94287082')
            self.assertEqual(totp(uri, 1111111109)[0], '07081804')
            self.c.salvar({'tipo': 'login', 'titulo': 'X', 'nome': 'x', 'campos': {'senha': 'abcdefgh', 'totp': 'GEZDGNBVGY3TQOJQ'}})
            self.assertEqual(len(self.c.valor('x', 'totp')), 6)

        def test_editar_sem_revelar(self):
            r = self.c.salvar({'tipo': 'login', 'titulo': 'Banco', 'campos': {'usuario': 'a', 'senha': 'segredo123'}})
            self.c.salvar({'id': r['id'], 'titulo': 'Banco 2', 'campos': {'usuario': 'b'}})
            p = self.c.pegar(r['id'], revelar=True)
            self.assertEqual((p['titulo'], p['campos']['usuario'], p['segredos']['senha']), ('Banco 2', 'b', 'segredo123'))
            self.assertNotIn('segredos', self.c.pegar(r['id']))

        def test_nomes_unicos(self):
            a = self.c.salvar({'tipo': 'nota', 'titulo': 'Wi-Fi Casa', 'campos': {'nota': 'senha123'}})
            b = self.c.salvar({'tipo': 'nota', 'titulo': 'Wi-Fi Casa', 'campos': {'nota': 'senha456'}})
            self.assertEqual((a['nome'], b['nome']), ('wi-fi-casa', 'wi-fi-casa-2'))

        def test_detectar(self):
            t = 'minha chave é sk-ant-api03-abcdefghijklmnopqrstuvwxyz e a senha do gmail é Gato#2024 ok? a senha é ótima'
            l = detectar(t)
            self.assertEqual([x['nome'] for x in l], ['anthropic', 'senha-gmail'])
            self.assertEqual(l[1]['valor'], 'Gato#2024')
            # QA #3: frases comuns (possessivo, até 3 palavras, sem "é" quando o valor tem cara de senha)
            for frase, nome, valor in (('a senha do meu banco é Xk9#pL2$qR7!wZ', 'senha-banco', 'Xk9#pL2$qR7!wZ'),
                                       ('minha senha do gmail: Abc!12345', 'senha-gmail', 'Abc!12345'),
                                       ('Minha senha do Gmail é gato2024', 'senha-gmail', 'gato2024'),
                                       ('a senha do wifi da casa é casa2024!', 'senha-wifi', 'casa2024!'),
                                       ('a senha da minha conta do nubank é Nu#2024pass', 'senha-conta', 'Nu#2024pass'),
                                       ('senha do banco Xk9#pL2$qR7', 'senha-banco', 'Xk9#pL2$qR7'),
                                       ('minha senha é segredo123.', 'senha', 'segredo123'),
                                       ('o token da api: abcdef123456', 'token-api', 'abcdef123456')):
                l = detectar(frase)
                self.assertEqual([(x['nome'], x['valor']) for x in l], [(nome, valor)], frase)
                self.assertEqual(frase[l[0]['inicio']:l[0]['fim']], valor)
            for frase in ('qual é a senha do wifi?', 'a senha do wifi é fraca', 'minha senha do banco é muito difícil de lembrar',
                          'a senha é diferente', 'o pin do cartão é 1234', 'esqueci a senha do banco de novo', 'a senha do wifi mudou ontem',
                          'troque a senha do gmail amanhã', 'senha do e-mail da empresa?'):
                self.assertEqual(detectar(frase), [], frase)
            self.assertEqual(detectar('cartão 4111 1111 1111 1111')[0]['tipo'], 'cartao')
            self.assertEqual(detectar('número 4111 1111 1111 1112'), [])
            self.assertEqual(detectar('use {{cofre:openai}} no comando'), [])

        def test_csv(self):
            chrome = 'name,url,username,password,note\nGmail,https://accounts.google.com,eu@x.com,Abc!12345,\n,https://www.site.com/login,u,P@ss12345,obs\n'
            r = self.c.importar_csv(chrome)
            self.assertEqual((r['formato'], r['importados']), ('Chrome', 2))
            self.assertEqual(self.c.importar_csv(chrome)['importados'], 0)   # sem duplicar
            bw = ('folder,favorite,type,name,notes,fields,reprompt,login_uri,login_username,login_password,login_totp\n'
                  ',,login,GitHub,,,,https://github.com,dev,Gh!pass123,JBSWY3DPEHPK3PXP\n,,note,Wi-Fi,senha do wifi: abc,,,,,,\n')
            r = self.c.importar_csv(bw)
            self.assertEqual((r['formato'], r['importados']), ('Bitwarden', 2))
            self.assertTrue(any(x['titulo'] == 'site.com' for x in self.c.listar()))

        def test_csv_latin1_e_linhas_ruins(self):   # QA #16 e #17
            l1 = 'name,url,username,password\nJosé Araújo,https://banco.com,jose,Ação#2024\n'.encode('cp1252')
            r = self.c.importar_csv(l1)
            self.assertEqual(r['importados'], 1)
            x = self.c.listar()[0]
            self.assertEqual((x['titulo'], self.c.valor(x['nome'], 'senha')), ('José Araújo', 'Ação#2024'))
            self.assertEqual(texto_de_bytes('Ação'.encode('utf-8')), 'Ação')
            self.assertEqual(texto_de_bytes('Ação'.encode('utf-16')), 'Ação')
            ruim = ('name,url,username,password\nA,https://a.com,a,Senha#111\nB,https://b.com,b,\nC,https://c.com,c,"Sem#fechar\n'
                    'D,https://d.com,d,Senha#444\nE,https://e.com,e,Senha#555\n')
            r = self.c.importar_csv(ruim)
            self.assertEqual((r['importados'], r['sem_senha'], r['invalidas']), (1, 1, 3))   # C engoliu D e E

        def test_exportar_e_sincronizar(self):
            self.c.salvar({'tipo': 'api', 'titulo': 'A', 'campos': {'chave': 'k-aaaaaaaa'}})
            arq = self.c.exportar('senha-boa-123')
            self.assertNotIn('k-aaaaaaaa', arq)
            self.assertEqual(sorted(json.loads(arq)), ['blob', 'formato', 'it', 'sal', 'versao'])   # QA #11: nem quantos itens
            antigo = json.dumps(dict(json.loads(arq), itens=1))                                       # arquivo de antes continua abrindo
            c3 = Cofre(tempfile.mkdtemp()); c3.abrir()
            self.assertEqual(c3.importar_exportacao(antigo, 'senha-boa-123')['novos'], 1)
            d2 = tempfile.mkdtemp()
            c2 = Cofre(d2); c2.abrir()
            with self.assertRaises(Erro):
                c2.importar_exportacao(arq, 'errada!!')
            self.assertEqual(c2.importar_exportacao(arq, 'senha-boa-123')['novos'], 1)
            # sync (item compartilhado com todos): apagar num lado apaga no outro; o mais novo vence
            x = c2.listar()[0]
            time.sleep(0.01)
            c2.salvar({'id': x['id'], 'onde': 'todos', 'campos': {'chave': 'k-bbbbbbbb'}})
            self.c.mesclar(c2.pacote('um', 'dois'), eu='um', de='dois')
            self.assertEqual(self.c.valor('a', 'chave'), 'k-bbbbbbbb')
            time.sleep(0.01)
            self.c.apagar('a')
            c2.mesclar(self.c.pacote('dois', 'um'), eu='dois', de='um')
            self.assertEqual(c2.listar(), [])

        def test_senha(self):
            s = gerar_senha(24)
            self.assertEqual(len(s), 24)
            self.assertEqual(forca(s), 4)
            self.assertEqual(forca('123456'), 0)
            self.assertGreaterEqual(len(gerar_senha(palavras=True).split('-')), 5)

        def test_pendente_expira(self):
            self.c.salvar({'tipo': 'api', 'titulo': 'tmp', 'pendente': True, 'campos': {'chave': 'zzzzzzzz'}})
            x = self.c._dados['itens'][0]
            x['expira'] = time.time() - 1
            self.c._salvar()
            c2 = Cofre(self.d); c2.abrir()
            self.assertEqual(c2.listar(), [])

        def test_auditoria(self):
            self.c.auditar(gota='g1', itens=['a'], acao='usar', motivo='curl')
            self.assertEqual(self.c.auditoria()[0]['gota'], 'g1')
            self.assertNotIn(b'curl', open(os.path.join(self.d, 'cofre', 'auditoria.dat'), 'rb').read())

        def test_permissao_por_servidor(self):
            x = self.c.salvar({'tipo': 'api', 'titulo': 'K', 'gotas': ['A/g1', 'g2'], 'campos': {'chave': 'kkkkkkkk'}})
            P = Cofre.permissao
            self.assertEqual(P(x, 'A/g1', 'B'), 'sim')          # gota de outro servidor liberada
            self.assertEqual(P(x, 'B/g1', 'B'), 'aprovar')      # mesmo id de gota, outro servidor: não
            self.assertEqual(P(x, 'g1', 'B'), 'aprovar')
            self.assertEqual(P(x, 'g2', 'B'), 'sim')            # id antigo (sem servidor) = gota daqui
            self.assertEqual(P(x, 'B/g2', 'B'), 'sim')
            self.assertEqual(P(x, 'A/g2', 'B'), 'aprovar')
            y = self.c.salvar({'id': x['id'], 'uso': 'nenhuma'})
            self.assertEqual((y['uso'], P(y, 'A/g1', 'B')), ('nenhuma', 'nao'))
            y = self.c.salvar({'id': x['id'], 'uso': 'todas'})
            self.assertEqual((y['uso'], P(y, 'Z/qualquer', 'B')), ('todas', 'sim'))
            y = self.c.salvar({'id': x['id'], 'uso': 'escolhidas', 'gotas': ['C/g9']})
            self.assertEqual((y['uso'], y['gotas'], P(y, 'C/g9', 'B')), ('escolhidas', ['C/g9'], 'sim'))
            self.assertEqual(self.c.salvar({'id': x['id'], 'aprovar': True})['gotas'], ['C/g9'])
            self.assertEqual(P(self.c.pegar(x['id']), 'C/g9', 'B'), 'aprovar')

        def test_itens_antigos(self):
            # cofre da rodada 4 (sem onde/uso): continua só aqui e com as mesmas gotas
            self.c._dados['itens'].append({'id': 'velho1', 'nome': 'velho', 'tipo': 'token', 'titulo': 'Velho', 'gotas': ['gota'],
                                           'campos': {'token': 'tttttttt'}, 'mudado': 1})
            self.c._salvar()
            c2 = Cofre(self.d); c2.abrir()
            r = c2.pegar('velho')
            self.assertEqual((r['onde'], r['uso'], r['gotas']), ('local', 'escolhidas', ['gota']))
            self.assertEqual(c2.listar(eu='PC')[0]['gotas'], ['PC/gota'])
            self.assertEqual(Cofre.permissao(r, 'gota', 'PC'), 'sim')
            self.assertEqual(c2.pacote('VPS', 'PC')['itens'], [])          # só neste servidor: não viaja
            self.assertEqual(c2.compartilhar_todos(), 1)                    # o antigo "sincronizar tudo"
            p = c2.pacote('VPS', 'PC')
            self.assertEqual((len(p['itens']), p['itens'][0]['gotas'], p['itens'][0]['onde']), (1, ['PC/gota'], 'todos'))

        def test_compartilhar_e_descompartilhar(self):
            A, B = self.c, Cofre(tempfile.mkdtemp())
            B.abrir()
            A.salvar({'tipo': 'api', 'titulo': 'So aqui', 'campos': {'chave': 'aaaa1111'}})
            esc = A.salvar({'tipo': 'api', 'titulo': 'Escolhido', 'onde': 'escolhidos', 'servidores': ['A', 'B'], 'gotas': ['g'],
                            'campos': {'chave': 'bbbb2222'}})
            A.salvar({'tipo': 'api', 'titulo': 'Todos', 'onde': 'todos', 'campos': {'chave': 'cccc3333'}})
            A.salvar({'tipo': 'api', 'titulo': 'Outro', 'onde': 'escolhidos', 'servidores': ['A', 'C'], 'campos': {'chave': 'dddd4444'}})
            p = A.pacote('B', 'A')
            self.assertEqual(sorted(x['titulo'] for x in p['itens']), ['Escolhido', 'Todos'])
            self.assertEqual(B.mesclar(p, eu='B', de='A')['novos'], 2)
            A.marcar_enviado('B', [x['id'] for x in p['itens']])
            self.assertEqual(A.pegar(esc['id'])['ja_em'], ['B'])
            self.assertEqual(B.pegar(esc['id'])['gotas'], ['A/g'])               # a gota continua sendo a do A
            self.assertEqual(Cofre.permissao(B.pegar(esc['id']), 'g', 'B'), 'aprovar')
            self.assertEqual(Cofre.permissao(B.pegar(esc['id']), 'A/g', 'B'), 'sim')
            # B muda o item compartilhado: volta para A (o mais novo vence)
            time.sleep(0.01)
            B.salvar({'id': esc['id'], 'campos': {'chave': 'bbbb9999'}})
            A.mesclar(B.pacote('A', 'B'), eu='A', de='B')
            self.assertEqual(A.valor('escolhido', 'chave'), 'bbbb9999')
            # A deixa de compartilhar com B: a cópia de B sai, sem apagar no A
            time.sleep(0.01)
            A.salvar({'id': esc['id'], 'onde': 'local'})
            p = A.pacote('B', 'A')
            self.assertIn(esc['id'], [x['id'] for x in p['itens']])               # vai a versão nova (para B apagar)
            self.assertEqual(B.mesclar(p, eu='B', de='A')['saiu'], 1)
            A.marcar_enviado('B', [x['id'] for x in p['itens']])
            self.assertEqual(sorted(x['titulo'] for x in B.listar()), ['Todos'])
            self.assertNotIn(esc['id'], B._dados['apagados'])                      # sem lápide
            A.mesclar(B.pacote('A', 'B'), eu='A', de='B')                          # e B sincronizando não apaga no A
            self.assertEqual(A.valor('escolhido', 'chave'), 'bbbb9999')
            self.assertEqual(A.pegar(esc['id'])['ja_em'], [])
            self.assertEqual(A.pacote('B', 'A')['itens'][0]['titulo'], 'Todos')
            # uma cópia velha (ainda "todos") chegando de outro lado não apaga o item que ficou só aqui
            velho = {k: v for k, v in A._achar(esc['id']).items() if k in CAMPOS_VIAJAM}
            C = Cofre(tempfile.mkdtemp()); C.abrir()
            C.mesclar({'itens': [dict(velho, onde='todos', servidores=[], mudado=1.0)], 'apagados': {}})
            A.mesclar(C.pacote('A', 'C'), eu='A', de='C')
            self.assertEqual(A.valor('escolhido', 'chave'), 'bbbb9999')
            self.assertEqual(A.pegar(esc['id'])['onde'], 'local')
            # apagar um item compartilhado apaga as cópias
            time.sleep(0.01)
            A.apagar('todos')
            B.mesclar(A.pacote('B', 'A'), eu='B', de='A')
            self.assertEqual(B.listar(), [])
            for n in os.listdir(B.dir):
                self.assertNotIn(b'bbbb', open(os.path.join(B.dir, n), 'rb').read())

        def test_mudar_para_central(self):
            casa = Cofre(tempfile.mkdtemp()); casa.abrir()
            self.c.fixos = {'telegram-bot'}
            self.c.salvar({'tipo': 'token', 'titulo': 'Bot', 'nome': 'telegram-bot', 'gotas': [], 'campos': {'token': 'tg-token-1'}})
            self.c.salvar({'tipo': 'login', 'titulo': 'Banco', 'gotas': ['g'], 'onde': 'todos', 'campos': {'senha': 'banco-123'}})
            self.c.salvar({'tipo': 'cartao', 'titulo': 'Visa', 'campos': {'numero': '4111 1111 1111 1111', 'cvv': '123'}})   # só aqui
            self.c.salvar({'tipo': 'api', 'titulo': 'tmp', 'pendente': True, 'campos': {'chave': 'zzzzzzzz'}})
            p = self.c.pacote(None, 'B')
            self.assertEqual([x['titulo'] for x in p['itens']], ['Banco'])        # nem o fixo, nem o pendente, nem o "só aqui"
            self.assertEqual(self.c.locais(), 1)
            self.assertEqual(casa.mesclar(p)['novos'], 1)
            self.assertEqual(self.c.retirar({x['id'] for x in p['itens']}), 1)
            self.assertEqual(sorted(x['nome'] for x in self.c.listar()), ['telegram-bot', 'tmp', 'visa'])
            self.assertEqual(Cofre.permissao(casa.pegar('banco'), 'B/g', 'CASA'), 'sim')
            for n in os.listdir(self.c.dir):
                self.assertNotIn(b'banco-123', open(os.path.join(self.c.dir, n), 'rb').read())
            for n in os.listdir(casa.dir):
                self.assertNotIn(b'4111', open(os.path.join(casa.dir, n), 'rb').read())

        def test_com_pin_nao_vai_para_cofre_sem_pin(self):   # QA #1 e #2
            A, B, C = self.c, Cofre(tempfile.mkdtemp()), Cofre(tempfile.mkdtemp())
            B.abrir(); C.abrir()
            A.salvar({'tipo': 'login', 'titulo': 'Gmail', 'onde': 'todos', 'campos': {'senha': 'gmail-123', 'totp': 'JBSWY3DPEHPK3PXP'}})
            A.salvar({'tipo': 'cartao', 'titulo': 'Visa', 'campos': {'numero': '4111111111111111', 'cvv': '123'}})
            A.definir_pin('', '9876')
            p = A.pacote(None, 'A')
            self.assertEqual([(x['titulo'], x['pin_de']) for x in p['itens']], [('Gmail', 'A')])   # o local não sai; leva a regra do PIN
            r = B.mesclar(A.pacote('B', 'A'), eu='B', de='A')                    # B sem PIN recusa a cópia protegida
            self.assertEqual((r['novos'], r['recusados'], B.listar()), (0, 1, []))
            C.definir_pin('', '5555')
            self.assertEqual(C.mesclar(A.pacote('C', 'A'), eu='C', de='A')['novos'], 1)   # C com PIN aceita
            g = C.listar()[0]
            self.assertEqual(g['pin_de'], 'A')
            self.assertEqual(C.protegidos_de_fora('C'), {g['id']})
            D = Cofre(tempfile.mkdtemp()); D.abrir()                               # exportar sem PIN aqui não leva a cópia protegida
            self.assertEqual(D.importar_exportacao(C.exportar('exp-senha-1', sem_protegidos=True), 'exp-senha-1')['novos'], 0)
            self.assertEqual(D.importar_exportacao(C.exportar('exp-senha-1'), 'exp-senha-1')['novos'], 1)
            # cópia antiga (de antes da regra) num servidor sem PIN: o aviso sem valores apaga a cópia de lá
            B.mesclar({'itens': [dict(A.pacote('B', 'A')['itens'][0], pin_de='')], 'apagados': {}})
            self.assertEqual(len(B.listar()), 1)
            aviso = A.pacote('B', 'A', sem_segredos=True)
            self.assertNotIn('gmail-123', json.dumps(aviso))
            self.assertEqual(B.mesclar(aviso, eu='B', de='A')['saiu'], 1)
            self.assertEqual(B.listar(), [])
            self.assertNotIn(aviso['itens'][0]['id'], B._dados['apagados'])        # sem lápide: no A o item continua
            self.assertEqual(A.valor('gmail', 'senha'), 'gmail-123')

        def test_pin_errado_na_atividade(self):   # QA #6
            self.c.definir_pin('', '2468')
            with self.assertRaises(Erro):
                self.c.destrancar('0000', origem='este aparelho')                 # aberto: entra na hora
            self.assertEqual(self.c.auditoria()[0]['acao'], 'pin_errado')
            c2 = Cofre(self.d)
            self.assertFalse(c2.abrir())
            with self.assertRaises(Erro):
                c2.destrancar('1111', origem='remoto:VPS')                       # trancado: anota e entra depois
            c2.destrancar('2468')
            l = [e for e in c2.auditoria() if e['acao'] == 'pin_errado']
            self.assertEqual([e['origem'] for e in l], ['remoto:VPS', 'este aparelho'])
            self.assertNotIn('erros_pin', c2._meta())

        def test_validar_cartao_e_ssh(self):   # QA #12
            for campos in ({'numero': '4111111111111111', 'validade': '13/99'}, {'numero': '4111111111111111', 'cvv': '12345'},
                           {'numero': 'abc'}, {'numero': '4111111111111111', 'validade': '1299'}):
                with self.assertRaises(Erro):
                    self.c.salvar({'tipo': 'cartao', 'titulo': 'X', 'campos': campos})
            ok = self.c.salvar({'tipo': 'cartao', 'titulo': 'Ok', 'campos': {'numero': '4111 1111 1111 1111', 'validade': '08/29', 'cvv': '123'}})
            self.assertEqual(ok['campos']['validade'], '08/29')
            with self.assertRaises(Erro):
                self.c.salvar({'tipo': 'ssh', 'titulo': 'V', 'campos': {'host': 'x', 'porta': 'abc', 'senha': 'abcdefgh'}})
            with self.assertRaises(Erro):
                self.c.salvar({'tipo': 'ssh', 'titulo': 'V', 'campos': {'host': 'x', 'porta': '70000', 'senha': 'abcdefgh'}})
            s = self.c.salvar({'tipo': 'ssh', 'titulo': 'V', 'campos': {'host': 'x', 'porta': '2222', 'senha': 'abcdefgh'}})
            # item antigo com dado torto continua editável (só o que mudou é conferido)
            self.c._achar(s['id'])['campos']['porta'] = 'abc'
            self.assertEqual(self.c.salvar({'id': s['id'], 'titulo': 'V2'})['titulo'], 'V2')

    s = unittest.defaultTestLoader.loadTestsFromTestCase(T)
    return unittest.TextTestRunner(verbosity=1).run(s).wasSuccessful()


if __name__ == '__main__':
    import sys
    if sys.argv[1:] == ['teste']:
        sys.exit(0 if _testes() else 1)
    print(__doc__)

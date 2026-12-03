#!/usr/bin/env python3
"""Rede de gotas: as gotas de cada aparelho da mesma Conta Gota se enxergam e conversam entre si.

Tudo o que passa pelo servidor da conta vai trancado de ponta a ponta com a frase de segurança da pessoa (a mesma da
sincronização): o servidor só guarda e repassa blobs. Só biblioteca padrão (o Linux do app não tem `cryptography`).

Cripto (v1):
  chave = PBKDF2-HMAC-SHA256(frase, b'gota-rede:' + conta, 200000, 64 bytes) -> kc (32, cifra) + km (32, MAC)
  fluxo = HMAC-SHA256(kc, nonce16 || i em 8 bytes big-endian), i = 0, 1, …; ct = texto XOR fluxo
  tag   = HMAC-SHA256(km, b'v1' || nonce || ct)
  blob  = base64url(b'v1' || nonce || ct || tag), sem '='

Rede v2 (servidores): qualquer cérebro (Android, PC, VPS) é um "servidor" que hospeda gotas; os clientes (app, janela do
PC, Gota na web) conversam com elas por completo. Tudo continua dentro dos mesmos blobs trancados, com tipos novos
(aparelhos antigos ignoram tipos que não conhecem; os pedidos v1 continuam funcionando):
  v2.pedir   {op, args}            -> v2.resposta {ref, dados | erro}
      ops: info, gotas, historico{gota, antes, limite}, enviar{gota, texto, anexos}, parar{gota}, aprovar{id, resposta},
           assinar{ttl}, arquivo{caminho}, nova{gota}, reiniciar, config{nome?}
  v2.evento  {eventos: [...]}      eventos ao vivo do servidor para quem assinou: trabalho, parcial, pronto, aprovar,
                                    aprovado, mensagem, resposta
  Anexos e arquivos grandes vão como blobs trancados no servidor da conta (/v1/blob, com validade).
  Parear: códigos de uso único "ID.SEGREDO" (o servidor da conta só vê o ID; o SEGREDO tranca a frase no caminho).

Este arquivo é independente (não importa o servidor de nenhuma Gota): quem usa passa a pasta e os callbacks.
Uso: python3 rede.py teste   (testes da cripto)
"""
import base64, hashlib, hmac, json, os, re, secrets, threading, time, unicodedata, urllib.error, urllib.request, uuid

VERSAO = b'v1'
ITERACOES = 200000
ONLINE_S = 120
MAX_PRESENCA = 60 * 1024      # o servidor aceita até 64 KB
MAX_MSG = 250 * 1024          # o servidor aceita até 256 KB
PRESENCA_S = 60
TEXTO_MAX = 8000
PROTOCOLO = 2                 # versão da rede que este cérebro fala (vai na presença)
MAX_BLOB = 24 * 1024 * 1024   # blob trancado (texto) no servidor da conta
ARQUIVO_MAX = 12 * 1024 * 1024
ASSINATURA_S = 150            # quem assinou os eventos de um servidor precisa renovar antes disso
B32 = 'ABCDEFGHJKLMNPQRSTUVWXYZ23456789'   # sem 0/O, 1/I: fácil de ler e digitar


class SessaoExpirou(Exception):
    """O servidor da conta não reconhece mais a sessão (401)."""


class Indisponivel(Exception):
    """Rede desligada ou sem configuração."""


# ---------------- cripto ----------------

_chaves, _trava_chaves = {}, threading.Lock()


def derivar(frase, conta):
    """(kc, km) da frase + conta. PBKDF2 de 200 mil voltas é lento no celular: fica em memória."""
    f = frase.encode() if isinstance(frase, str) else frase
    c = conta.encode() if isinstance(conta, str) else conta
    k = hashlib.sha256(b'%d:' % len(f) + f + b':' + c).digest()
    with _trava_chaves:
        if k in _chaves:
            return _chaves[k]
    dk = hashlib.pbkdf2_hmac('sha256', f, b'gota-rede:' + c, ITERACOES, 64)
    with _trava_chaves:
        _chaves[k] = (dk[:32], dk[32:])
        while len(_chaves) > 8:
            _chaves.pop(next(iter(_chaves)))
        return _chaves[k]


def _fluxo(kc, nonce, n):
    partes = [hmac.new(kc, nonce + i.to_bytes(8, 'big'), hashlib.sha256).digest() for i in range((n + 31) // 32)]
    return b''.join(partes)[:n]


def _xor(a, b):
    return (int.from_bytes(a, 'big') ^ int.from_bytes(b, 'big')).to_bytes(len(a), 'big') if a else b''


def _b64(b):
    return base64.urlsafe_b64encode(b).decode().rstrip('=')


def _deb64(s):
    s = s.strip() if isinstance(s, str) else s.decode().strip()
    return base64.urlsafe_b64decode(s + '=' * (-len(s) % 4))


def cifrar(chaves, dados):
    """bytes/str/objeto JSON -> blob (texto base64url)."""
    if not isinstance(dados, (bytes, bytearray)):
        dados = (dados if isinstance(dados, str) else json.dumps(dados, ensure_ascii=False)).encode()
    kc, km = chaves
    nonce = secrets.token_bytes(16)
    ct = _xor(bytes(dados), _fluxo(kc, nonce, len(dados)))
    tag = hmac.new(km, VERSAO + nonce + ct, hashlib.sha256).digest()
    return _b64(VERSAO + nonce + ct + tag)


def decifrar(chaves, blob):
    """blob -> bytes. ValueError se não abrir (chave errada, adulterado, formato estranho)."""
    try:
        b = _deb64(blob)
    except Exception:
        raise ValueError('formato inválido')
    if len(b) < 2 + 16 + 32 or b[:2] != VERSAO:
        raise ValueError('formato inválido')
    kc, km = chaves
    nonce, ct, tag = b[2:18], b[18:-32], b[-32:]
    if not hmac.compare_digest(tag, hmac.new(km, VERSAO + nonce + ct, hashlib.sha256).digest()):
        raise ValueError('não abriu (frase diferente ou dado adulterado)')
    return _xor(ct, _fluxo(kc, nonce, len(ct)))


def decifrar_json(chaves, blob):
    o = json.loads(decifrar(chaves, blob).decode())
    if not isinstance(o, dict):
        raise ValueError('conteúdo inesperado')
    return o


# ---------------- utilidades ----------------

def normalizar(s):
    s = unicodedata.normalize('NFD', str(s or '').strip().lower())
    return ' '.join(''.join(c for c in s if unicodedata.category(c) != 'Mn').split())


def _gravar_privado(cam, obj):
    tmp = cam + '.novo'
    fd = os.open(tmp, os.O_WRONLY | os.O_CREAT | os.O_TRUNC, 0o600)
    with os.fdopen(fd, 'w') as f:
        json.dump(obj, f, ensure_ascii=False)
    os.chmod(tmp, 0o600)
    os.replace(tmp, cam)


def _ler(cam, padrao):
    try:
        with open(cam) as f:
            return json.load(f)
    except Exception:
        return padrao


def codigo_novo():
    """Código de uso único "ID.SEGREDO" (16 + 16 letras): o servidor da conta só conhece o ID."""
    gerar = lambda n: ''.join(secrets.choice(B32) for _ in range(n))
    return gerar(16) + '.' + gerar(16)


def codigo_ler(texto):
    """Aceita o código puro, com espaços/traços, ou dentro de gota://parear?c=… / --convite …. Devolve (id, segredo)."""
    t = str(texto or '').strip()
    if 'c=' in t:
        t = t.split('c=', 1)[1].split('&', 1)[0]
    t = ''.join(ch for ch in t.upper() if ch in B32 or ch == '.')
    if t.count('.') != 1:
        if len(t) == 32 and '.' not in t:
            t = t[:16] + '.' + t[16:]
        else:
            raise ValueError('código inválido')
    i, seg = t.split('.')
    if len(i) != 16 or len(seg) != 16:
        raise ValueError('código inválido')
    return i, seg


def codigo_bonito(codigo):
    """ABCD-EFGH-… para mostrar e digitar."""
    i, seg = codigo_ler(codigo)
    grupos = lambda x: '-'.join(x[k:k + 4] for k in range(0, len(x), 4))
    return grupos(i) + '.' + grupos(seg)


def chaves_codigo(i, seg):
    return derivar(seg, 'parear:' + i)


def _http_solto(url, metodo, rota, corpo=None, token=None, timeout=30):
    """HTTP com o servidor da conta sem uma Rede configurada (pareamento de um servidor novo)."""
    h = {'Content-Type': 'application/json', 'Accept': 'application/json', 'User-Agent': 'Gota-Rede/2'}
    if token:
        h['Authorization'] = 'Bearer ' + token
    req = urllib.request.Request(url.rstrip('/') + rota, method=metodo, headers=h,
                                 data=json.dumps(corpo).encode() if corpo is not None else None)
    try:
        with urllib.request.urlopen(req, timeout=timeout) as r:
            return json.loads(r.read() or b'{}')
    except urllib.error.HTTPError as ex:
        try:
            erro = json.loads(ex.read() or b'{}').get('erro') or f'erro {ex.code}'
        except Exception:
            erro = f'erro {ex.code}'
        raise RuntimeError(erro)


def parear_iniciar(url, nome):
    """No servidor novo: registra um código de 2 minutos. Devolve o código (para o QR)."""
    cod = codigo_novo()
    i, _ = codigo_ler(cod)
    _http_solto(url, 'POST', '/v1/parear/novo', {'id': i, 'nome': str(nome or 'Servidor')[:60]})
    return cod


def parear_buscar(url, codigo):
    """No servidor novo: o app já aceitou? Devolve None (ainda esperando) ou a configuração completa da rede
    {url, token, conta, aparelho, nome_aparelho, frase}. Serve tanto para o QR (parear) quanto para o convite."""
    i, seg = codigo_ler(codigo)
    r = _http_solto(url, 'GET', '/v1/parear/' + i)
    if r.get('estado') != 'pronto':
        return None
    dados = decifrar_json(chaves_codigo(i, seg), r.get('blob') or '')
    return {'url': str(dados.get('url') or url), 'token': r['token'], 'conta': r['conta'], 'aparelho': r['aparelho'],
            'nome_aparelho': str(r.get('nome') or dados.get('nome') or 'Servidor')[:60], 'frase': dados['frase'],
            'email': str(dados.get('email') or '')}


# ---------------- cliente ----------------

class Rede:
    """Cliente da rede de gotas de UM aparelho.

    pasta: onde ficam rede.json (configuração com token e frase, 600) e rede-pendentes.json (pedidos sem resposta).
    executar(pedido) -> texto: roda um pedido que chegou de outro aparelho (numa thread própria).
    ao_responder(msg, pendente): resposta/erro que chegou e ninguém estava esperando (pendente = o que foi pedido).
    gotas() -> lista [{id, nome, cor, provedor, descricao?}]: gotas deste aparelho para a presença.
    app: "produto" ou "pessoal".
    """

    def __init__(self, pasta, executar=None, ao_responder=None, gotas=None, app='produto', log=None, max_execucoes=2,
                 servir=None, ao_evento=None, extra_presenca=None):
        self.pasta = pasta
        self.arquivo = os.path.join(pasta, 'rede.json')
        self.arq_pend = os.path.join(pasta, 'rede-pendentes.json')
        self.executar = executar
        self.ao_responder = ao_responder
        self.gotas = gotas
        self.app = app
        self.log = log or (lambda m: None)
        self.cfg = None
        self.erro = ''
        self._trava = threading.RLock()
        self._cond = threading.Condition()
        self._respostas = {}      # id do pedido -> mensagem de resposta (para quem espera de forma síncrona)
        self._esperando = set()
        self._vistos = []         # ids de mensagens já tratadas (contra repetição)
        self._parar = threading.Event()
        self._mudou = threading.Event()
        self._threads = []
        self._geracao = 0
        self._sem = threading.Semaphore(max_execucoes)
        self._ultima_presenca = (None, 0.0)
        self._forcar = False
        # v2 (servidores)
        self.servir = servir                  # servir(op, args, msg) -> dados (dict): este cérebro como servidor
        self.ao_evento = ao_evento            # ao_evento(de_aparelho, de_nome, eventos): eventos ao vivo de outro servidor
        self.extra_presenca = extra_presenca  # () -> dict com dados do servidor (plataforma, versão…)
        self._sem_v2 = threading.Semaphore(6)
        self._fila_ev = {}                    # aparelho -> [eventos] esperando para ir juntos
        self._trava_ev = threading.Lock()
        self._acorda_ev = threading.Event()
        self._lista_cache = (0.0, None)

    # ----- configuração -----

    def configurar(self, url, token, conta, aparelho, nome_aparelho, frase):
        cfg = {'url': str(url).strip().rstrip('/'), 'token': str(token).strip(), 'conta': str(conta).strip(),
               'aparelho': str(aparelho).strip(), 'nome_aparelho': str(nome_aparelho or 'Aparelho').strip()[:60],
               'frase': str(frase)}
        if not cfg['url'].startswith(('https://', 'http://127.0.0.1', 'http://localhost')):
            raise ValueError('endereço da conta inválido')
        if not all(cfg[k] for k in ('token', 'conta', 'aparelho', 'frase')):
            raise ValueError('faltam dados da conta (token, conta, aparelho ou frase)')
        with self._trava:
            mesma = self.cfg == cfg and self.ligada()
            if not mesma:
                os.makedirs(self.pasta, exist_ok=True)
                _gravar_privado(self.arquivo, cfg)
                self.desligar()
                self.cfg = cfg
                derivar(cfg['frase'], cfg['conta'])
                self.ligar()
        return not mesma

    def carregar(self):
        """Liga sozinho se já houver rede.json. Devolve True se ligou."""
        cfg = _ler(self.arquivo, None)
        if not isinstance(cfg, dict) or not all(cfg.get(k) for k in ('url', 'token', 'conta', 'aparelho', 'frase')):
            return False
        try:
            os.chmod(self.arquivo, 0o600)
        except OSError:
            pass
        with self._trava:
            self.cfg = cfg
            self.ligar()
        return True

    def sair(self):
        """Desliga e apaga a configuração (sair da conta)."""
        with self._trava:
            self.desligar()
            self.cfg = None
            self.erro = ''
            for a in (self.arquivo, self.arq_pend):
                try:
                    os.remove(a)
                except FileNotFoundError:
                    pass

    def ligada(self):
        return bool(self.cfg) and any(t.is_alive() for t in self._threads) and not self._parar.is_set()

    def ligar(self):
        with self._trava:
            if not self.cfg or self.ligada():
                return
            self._parar = threading.Event()
            self._geracao += 1
            self.erro = ''
            g, parar = self._geracao, self._parar
            self._threads = [threading.Thread(target=self._laco_caixa, args=(g, parar), daemon=True, name='rede-caixa'),
                             threading.Thread(target=self._laco_presenca, args=(g, parar), daemon=True, name='rede-presenca')]
            for t in self._threads:
                t.start()
            self.log('rede: ligada')

    def desligar(self):
        with self._trava:
            self._parar.set()
            self._mudou.set()
            self._threads = []

    def estado(self):
        c = self.cfg or {}
        return {'ligada': self.ligada(), 'configurada': bool(self.cfg), 'erro': self.erro,
                'aparelho': c.get('aparelho', ''), 'nome_aparelho': c.get('nome_aparelho', '')}

    def chaves(self):
        if not self.cfg:
            raise Indisponivel('a rede de gotas está desligada (entre na Conta Gota)')
        return derivar(self.cfg['frase'], self.cfg['conta'])

    # ----- HTTP -----

    def _http(self, metodo, rota, corpo=None, timeout=30):
        c = self.cfg
        if not c:
            raise Indisponivel('a rede de gotas está desligada (entre na Conta Gota)')
        req = urllib.request.Request(c['url'] + rota, method=metodo,
                                     data=json.dumps(corpo).encode() if corpo is not None else None,
                                     headers={'Authorization': 'Bearer ' + c['token'], 'Content-Type': 'application/json',
                                              'Accept': 'application/json', 'User-Agent': 'Gota-Rede/1'})
        try:
            with urllib.request.urlopen(req, timeout=timeout) as r:
                return json.loads(r.read() or b'{}')
        except urllib.error.HTTPError as ex:
            try:
                erro = json.loads(ex.read() or b'{}').get('erro') or f'erro {ex.code}'
            except Exception:
                erro = f'erro {ex.code}'
            if ex.code == 401:
                self.erro = 'entre de novo na Conta Gota'
                self._parar.set()
                raise SessaoExpirou(self.erro)
            raise RuntimeError(erro)

    # ----- presença -----

    def minha_presenca(self):
        gs = []
        try:
            for g in (self.gotas() if self.gotas else [])[:40]:
                x = {k: str(g.get(k) or '')[:80] for k in ('id', 'nome', 'cor', 'provedor')}
                for k in ('papel', 'forma', 'roupa'):
                    if g.get(k):
                        x[k] = str(g[k])[:40]
                if g.get('descricao'):
                    x['descricao'] = str(g['descricao'])[:200]
                gs.append(x)
        except Exception as ex:
            self.log(f'rede: gotas: {ex}')
        p = {'nome_aparelho': (self.cfg or {}).get('nome_aparelho', ''), 'app': self.app, 'gotas': gs, 'v': PROTOCOLO}
        if self.extra_presenca:
            try:
                p['servidor'] = self.extra_presenca()
            except Exception as ex:
                self.log(f'rede: presença do servidor: {ex}')
        return p

    def publicar_presenca(self, gotas=None):
        p = self.minha_presenca() if gotas is None else {'nome_aparelho': self.cfg['nome_aparelho'], 'app': self.app, 'gotas': gotas,
                                                         'v': PROTOCOLO}
        blob = cifrar(self.chaves(), p)
        if len(blob) > MAX_PRESENCA:
            raise ValueError('lista de gotas grande demais')
        self._http('PUT', '/v1/rede/presenca', {'blob': blob})
        self._ultima_presenca = (json.dumps(p, sort_keys=True), time.time())

    def atualizar_presenca(self):
        """As gotas mudaram: publica logo."""
        self._forcar = True
        self._mudou.set()

    def _laco_presenca(self, g, parar):
        espera = 0
        while not parar.is_set() and g == self._geracao:
            try:
                p = json.dumps(self.minha_presenca(), sort_keys=True)
                if self._forcar or p != self._ultima_presenca[0] or time.time() - self._ultima_presenca[1] >= PRESENCA_S - 2:
                    self._forcar = False
                    self.publicar_presenca()
                espera = 0
            except SessaoExpirou:
                return
            except Exception as ex:
                espera = min(300, (espera or 5) * 2)
                self.log(f'rede: presença: {ex}')
            self._mudou.wait(espera or PRESENCA_S)
            self._mudou.clear()

    def listar(self):
        """Aparelhos da conta com as gotas decifradas (blob que não abre = aparelho sem gotas visíveis)."""
        r = self._http('GET', '/v1/rede', timeout=20)
        k = self.chaves()
        eu = self.cfg['aparelho']
        saida = []
        for a in r.get('aparelhos') or []:
            item = {'id': a.get('id'), 'nome': a.get('nome') or 'Aparelho', 'visto': a.get('visto') or 0,
                    'online': bool(a.get('online')), 'este': a.get('id') == eu, 'app': '', 'gotas': [], 'na_rede': False}
            if a.get('blob'):
                try:
                    p = decifrar_json(k, a['blob'])
                    item.update(na_rede=True, app=str(p.get('app') or '')[:20],
                                nome=str(p.get('nome_aparelho') or item['nome'])[:60],
                                gotas=[{x: str(gg.get(x) or '')[:200] for x in ('id', 'nome', 'cor', 'provedor', 'descricao', 'papel',
                                                                              'forma', 'roupa') if gg.get(x)}
                                       for gg in (p.get('gotas') or []) if isinstance(gg, dict)][:40])
                    try:
                        item['v'] = int(p.get('v') or 1)
                    except (TypeError, ValueError):
                        item['v'] = 1
                    if isinstance(p.get('servidor'), dict):
                        item['servidor'] = {str(k)[:30]: (v[:80] if isinstance(v, str) else v) for k, v in list(p['servidor'].items())[:20]
                                            if isinstance(v, (str, int, float, bool))}
                except Exception:
                    item['trancado'] = True   # outra frase (ou dado estranho): não mostra nada dele
            saida.append(item)
        self._lista_cache = (time.time(), saida)
        return saida

    def listar_cache(self, idade=15):
        """listar() guardado por alguns segundos (a janela pergunta muito)."""
        t, l = self._lista_cache
        if l is not None and time.time() - t < idade:
            return l
        return self.listar()

    @staticmethod
    def achar_aparelho(aparelhos, quem):
        q = normalizar(quem)
        if not q:
            return None
        for teste in (lambda a: a['id'] == quem, lambda a: normalizar(a['nome']) == q,
                      lambda a: normalizar(a['nome']).startswith(q), lambda a: q in normalizar(a['nome'])):
            achados = [a for a in aparelhos if teste(a)]
            if achados:
                fora = [a for a in achados if not a.get('este')]
                return (fora or achados)[0]
        return None

    @staticmethod
    def achar_gota(gotas, qual):
        q = normalizar(qual)
        if not q:
            return None
        for teste in (lambda x: x.get('id') == qual, lambda x: normalizar(x.get('nome')) == q, lambda x: normalizar(x.get('id')) == q,
                      lambda x: normalizar(x.get('nome')).startswith(q)):
            achados = [x for x in gotas if teste(x)]
            if achados:
                return achados[0]
        return None

    # ----- mensagens -----

    def _enviar(self, para, msg):
        blob = cifrar(self.chaves(), msg)
        if len(blob) > MAX_MSG:
            raise ValueError('mensagem grande demais')
        return self._http('POST', '/v1/rede/msg', {'para': para, 'blob': blob}).get('id')

    def _base(self, tipo, para):
        c = self.cfg
        return {'tipo': tipo, 'id': uuid.uuid4().hex, 'de_aparelho': c['aparelho'], 'de_nome': c['nome_aparelho'],
                'para_aparelho': para, 'hora': time.time()}

    def enviar_pedido(self, para_aparelho, para_gota, texto, de_gota='', de_gota_nome='', para_nome='', para_gota_nome='',
                      esperar=False):
        """Manda um pedido para uma gota de outro aparelho. Devolve o id do pedido. Com esperar=True, chame
        esperar_resposta(id) em seguida; sem isso, a resposta vai para ao_responder quando chegar."""
        texto = str(texto or '').strip()
        if not texto:
            raise ValueError('pedido vazio')
        m = self._base('pedido', para_aparelho)
        m.update(de_gota=str(de_gota or ''), de_gota_nome=str(de_gota_nome or de_gota or ''), para_gota=str(para_gota or ''),
                 texto=texto[:TEXTO_MAX])
        if esperar:
            with self._cond:
                self._esperando.add(m['id'])
        pend = _ler(self.arq_pend, {})
        pend = {k: v for k, v in pend.items() if time.time() - v.get('hora', 0) < 8 * 86400}
        pend[m['id']] = {'de_gota': m['de_gota'], 'para_aparelho': para_aparelho, 'para_nome': para_nome,
                         'para_gota': para_gota_nome or para_gota, 'texto': texto[:500], 'hora': m['hora']}
        _gravar_privado(self.arq_pend, dict(list(pend.items())[-300:]))
        try:
            self._enviar(para_aparelho, m)
        except Exception:
            self._esquecer(m['id'])
            raise
        return m['id']

    def _esquecer(self, mid):
        with self._cond:
            self._esperando.discard(mid)
            self._respostas.pop(mid, None)
        pend = _ler(self.arq_pend, {})
        if pend.pop(mid, None) is not None:
            _gravar_privado(self.arq_pend, pend)

    def esperar_resposta(self, mid, timeout=240):
        """Espera a resposta de um pedido. Devolve a mensagem (tipo resposta/erro) ou None se não chegou a tempo
        (aí, quando chegar, vai para ao_responder)."""
        fim = time.time() + timeout
        with self._cond:
            self._esperando.add(mid)
            while mid not in self._respostas:
                resta = fim - time.time()
                if resta <= 0:
                    self._esperando.discard(mid)
                    return None
                self._cond.wait(min(resta, 5))
            self._esperando.discard(mid)
            r = self._respostas.pop(mid)
        self._esquecer(mid)
        return r

    def _laco_caixa(self, g, parar):
        espera = 0
        while not parar.is_set() and g == self._geracao:
            try:
                r = self._http('GET', '/v1/rede/caixa?espera=25', timeout=45)
                if parar.is_set() or g != self._geracao:
                    return   # desligada no meio da espera: deixa as mensagens no servidor para a próxima vez
                espera = 0
                self.erro = ''   # voltou: não mostrar o erro velho (senão a lista de aparelhos some até reiniciar)
                ok = []
                for m in r.get('mensagens') or []:
                    ok.append(m.get('id'))
                    try:
                        self._tratar(m)
                    except Exception as ex:
                        self.log(f'rede: mensagem descartada: {ex}')
                if ok:
                    self._http('POST', '/v1/rede/ok', {'ids': [x for x in ok if x]})
            except SessaoExpirou:
                self.log('rede: sessão expirou; entre de novo na Conta Gota')
                return
            except Exception as ex:
                espera = min(120, (espera or 2) * 2)
                self.erro = f'sem conexão com a Conta Gota ({str(ex)[:80]})'
                self.log(f'rede: caixa: {ex}; nova tentativa em {espera}s')
                parar.wait(espera)

    def _tratar(self, envelope):
        m = decifrar_json(self.chaves(), envelope.get('blob') or '')   # não abre: ValueError (descartada com ok)
        eu = self.cfg['aparelho']
        if m.get('para_aparelho') not in (None, eu):
            raise ValueError('mensagem para outro aparelho')
        if m.get('de_aparelho') != envelope.get('de'):
            raise ValueError('remetente não confere')
        if time.time() - float(m.get('hora') or 0) > 8 * 86400:
            raise ValueError('mensagem velha demais')
        mid = str(m.get('id') or '')
        if not mid or mid in self._vistos:
            return
        self._vistos = (self._vistos + [mid])[-500:]
        tipo = m.get('tipo')
        if tipo == 'v2.pedir':
            threading.Thread(target=self._servir_v2, args=(m,), daemon=True, name='rede-v2').start()
            return
        if tipo == 'v2.resposta':
            ref = str(m.get('ref') or '')
            with self._cond:
                if ref in self._esperando:
                    self._respostas[ref] = m
                    self._cond.notify_all()
            return
        if tipo == 'v2.evento':
            if self.ao_evento and isinstance(m.get('eventos'), list):
                try:
                    self.ao_evento(m['de_aparelho'], str(m.get('de_nome') or ''), [e for e in m['eventos'] if isinstance(e, dict)][:200])
                except Exception as ex:
                    self.log(f'rede: ao_evento: {ex}')
            return
        if tipo == 'pedido':
            threading.Thread(target=self._executar, args=(m,), daemon=True, name='rede-pedido').start()
        elif tipo in ('resposta', 'erro'):
            ref = str(m.get('ref') or '')
            with self._cond:
                if ref in self._esperando:
                    self._respostas[ref] = m
                    self._cond.notify_all()
                    return
            pend = _ler(self.arq_pend, {})
            info = pend.pop(ref, None)
            if info is None:
                return   # resposta a um pedido que não é (mais) nosso
            _gravar_privado(self.arq_pend, pend)
            if self.ao_responder:
                try:
                    self.ao_responder(m, info)
                except Exception as ex:
                    self.log(f'rede: ao_responder: {ex}')

    def _executar(self, m):
        with self._sem:
            try:
                if not self.executar:
                    raise RuntimeError('este aparelho não executa pedidos')
                texto, tipo = str(self.executar(m) or '(sem resposta)'), 'resposta'
            except Exception as ex:
                texto, tipo = f'Não consegui fazer o pedido: {str(ex)[:300]}', 'erro'
            try:
                r = self._base(tipo, m['de_aparelho'])
                r.update(ref=m['id'], de_gota=m.get('para_gota', ''), para_gota=m.get('de_gota', ''), texto=texto[:TEXTO_MAX])
                self._enviar(m['de_aparelho'], r)
            except Exception as ex:
                self.log(f'rede: não consegui mandar a resposta: {ex}')


    # ----- v2: servidores -----

    def _servir_v2(self, m):
        with self._sem_v2:
            r = self._base('v2.resposta', m['de_aparelho'])
            r['ref'] = m['id']
            try:
                if not self.servir:
                    raise RuntimeError('este aparelho não é um servidor de gotas')
                args = m.get('args') if isinstance(m.get('args'), dict) else {}
                r['dados'] = self.servir(str(m.get('op') or ''), args, m) or {}
            except Exception as ex:
                r['erro'] = str(ex)[:300] or type(ex).__name__
            try:
                if len(cifrar(self.chaves(), r)) > MAX_MSG and 'dados' in r:
                    r = dict(r, dados={}, erro='resposta grande demais')
                self._enviar(m['de_aparelho'], r)
            except Exception as ex:
                self.log(f'rede v2: não consegui responder {m.get("op")}: {ex}')

    def rpc(self, para, op, args=None, timeout=40):
        """Chama uma operação num servidor (outro aparelho da conta) e espera a resposta (dados)."""
        m = self._base('v2.pedir', para)
        m.update(op=str(op), args=args or {})
        with self._cond:
            self._esperando.add(m['id'])
        try:
            self._enviar(para, m)
        except Exception:
            with self._cond:
                self._esperando.discard(m['id'])
            raise
        fim = time.time() + timeout
        with self._cond:
            while m['id'] not in self._respostas:
                resta = fim - time.time()
                if resta <= 0:
                    self._esperando.discard(m['id'])
                    raise TimeoutError('o servidor não respondeu a tempo (pode estar desligado ou sem internet)')
                self._cond.wait(min(resta, 5))
            self._esperando.discard(m['id'])
            r = self._respostas.pop(m['id'])
        if r.get('erro'):
            raise RuntimeError(str(r['erro']))
        return r.get('dados') if isinstance(r.get('dados'), dict) else {}

    def enviar_eventos(self, para_aparelhos, eventos):
        """Põe eventos na fila de cada aparelho; vão juntos (no máximo um envio a cada ~0,4 s por aparelho)."""
        if not self.cfg or not para_aparelhos or not eventos:
            return
        with self._trava_ev:
            for a in para_aparelhos:
                l = self._fila_ev.setdefault(a, [])
                l.extend(eventos)
                del l[:-200]
            if not getattr(self, '_thread_ev', None) or not self._thread_ev.is_alive():
                self._thread_ev = threading.Thread(target=self._laco_eventos, daemon=True, name='rede-eventos')
                self._thread_ev.start()
        self._acorda_ev.set()

    def _laco_eventos(self):
        while True:
            if not self._acorda_ev.wait(60):
                with self._trava_ev:
                    if not self._fila_ev:
                        return
            self._acorda_ev.clear()
            time.sleep(0.4)
            with self._trava_ev:
                filas, self._fila_ev = self._fila_ev, {}
            for a, evs in filas.items():
                try:
                    m = self._base('v2.evento', a)
                    m['eventos'] = evs
                    while len(cifrar(self.chaves(), m)) > MAX_MSG and len(m['eventos']) > 1:
                        m['eventos'] = m['eventos'][len(m['eventos']) // 2:]
                    self._enviar(a, m)
                except Exception as ex:
                    self.log(f'rede v2: eventos para {a}: {ex}')

    # ----- blobs (anexos e arquivos) -----

    def _http_texto(self, metodo, rota, texto=None, timeout=120):
        c = self.cfg
        if not c:
            raise Indisponivel('a rede de gotas está desligada (entre na Conta Gota)')
        req = urllib.request.Request(c['url'] + rota, method=metodo, data=texto.encode() if texto is not None else None,
                                     headers={'Authorization': 'Bearer ' + c['token'], 'Content-Type': 'text/plain',
                                              'User-Agent': 'Gota-Rede/2'})
        try:
            with urllib.request.urlopen(req, timeout=timeout) as r:
                return r.read()
        except urllib.error.HTTPError as ex:
            try:
                erro = json.loads(ex.read() or b'{}').get('erro') or f'erro {ex.code}'
            except Exception:
                erro = f'erro {ex.code}'
            raise RuntimeError(erro)

    def blob_enviar(self, dados, dias=3):
        """bytes -> id do blob trancado guardado no servidor da conta (apagado sozinho depois de `dias`)."""
        if len(dados) > ARQUIVO_MAX:
            raise ValueError(f'arquivo grande demais (máximo {ARQUIVO_MAX // 1024 // 1024} MB)')
        blob = cifrar(self.chaves(), bytes(dados))
        r = json.loads(self._http_texto('PUT', f'/v1/blob?dias={int(dias)}', blob) or b'{}')
        if not r.get('id'):
            raise RuntimeError(r.get('erro') or 'o servidor da conta não guardou o arquivo')
        return r['id']

    def blob_baixar(self, bid):
        if not re.fullmatch(r'[a-f0-9]{24}', str(bid or '')):
            raise ValueError('arquivo inválido')
        return decifrar(self.chaves(), self._http_texto('GET', '/v1/blob/' + bid).decode())

    # ----- pareamento (lado de quem já está na conta: o app) -----

    def parear_aceitar(self, codigo, extra=None):
        """O app leu o QR do servidor novo: manda a frase trancada com o segredo do código."""
        i, seg = codigo_ler(codigo)
        dados = dict(extra or {}, frase=self.cfg['frase'], url=self.cfg['url'])
        blob = cifrar(chaves_codigo(i, seg), dados)
        return self._http('POST', '/v1/parear/aceitar', {'id': i, 'blob': blob})

    def convite_criar(self, nome='Servidor', extra=None):
        """Convite para instalar um servidor novo (vale 15 min). Devolve o código ID.SEGREDO."""
        cod = codigo_novo()
        i, seg = codigo_ler(cod)
        dados = dict(extra or {}, frase=self.cfg['frase'], url=self.cfg['url'], nome=str(nome or 'Servidor')[:60])
        self._http('POST', '/v1/convite', {'id': i, 'blob': cifrar(chaves_codigo(i, seg), dados), 'nome': str(nome or 'Servidor')[:60]})
        return cod

    def remover_aparelho(self, aid):
        return self._http('POST', '/v1/aparelho/remover', {'id': str(aid)})


# ---------------- testes ----------------

def _testes():
    import unittest

    class T(unittest.TestCase):
        k = derivar('minha frase secreta 1', 'conta-x')

        def test_ida_e_volta(self):
            for dado in (b'', b'a', b'x' * 31, b'y' * 32, b'z' * 33, os.urandom(70000), 'ação ✓ 💧'.encode()):
                self.assertEqual(decifrar(self.k, cifrar(self.k, dado)), dado)
            self.assertEqual(decifrar_json(self.k, cifrar(self.k, {'a': 'é'})), {'a': 'é'})

        def test_nonce_aleatorio(self):
            self.assertNotEqual(cifrar(self.k, b'igual'), cifrar(self.k, b'igual'))

        def test_tag_adulterada(self):
            b = bytearray(_deb64(cifrar(self.k, b'segredo')))
            for pos in (2, 20, len(b) - 1):
                c = bytearray(b)
                c[pos] ^= 1
                with self.assertRaises(ValueError):
                    decifrar(self.k, _b64(bytes(c)))
            with self.assertRaises(ValueError):
                decifrar(self.k, 'lixo!!')
            with self.assertRaises(ValueError):
                decifrar(self.k, _b64(b'v2' + bytes(b[2:])))

        def test_chave_errada(self):
            blob = cifrar(self.k, b'segredo')
            with self.assertRaises(ValueError):
                decifrar(derivar('outra frase qualquer', 'conta-x'), blob)
            with self.assertRaises(ValueError):
                decifrar(derivar('minha frase secreta 1', 'conta-y'), blob)

        def test_cache(self):
            t = time.time()
            self.assertIs(derivar('minha frase secreta 1', 'conta-x'), self.k)
            self.assertLess(time.time() - t, 0.05)

        def test_codigo(self):
            c = codigo_novo()
            self.assertEqual(codigo_ler(c), tuple(c.split('.')))
            self.assertEqual(codigo_ler(codigo_bonito(c)), tuple(c.split('.')))
            self.assertEqual(codigo_ler('gota://parear?c=' + c.lower()), tuple(c.split('.')))
            with self.assertRaises(ValueError):
                codigo_ler('curto.demais')

        def test_formato(self):
            b = _deb64(cifrar(self.k, b'abc'))
            self.assertEqual(b[:2], b'v1')
            self.assertEqual(len(b), 2 + 16 + 3 + 32)

    import sys
    r = unittest.TextTestRunner(verbosity=2).run(unittest.TestLoader().loadTestsFromTestCase(T))
    sys.exit(0 if r.wasSuccessful() else 1)


if __name__ == '__main__':
    import sys
    if sys.argv[1:] == ['teste']:
        _testes()
    print(__doc__)

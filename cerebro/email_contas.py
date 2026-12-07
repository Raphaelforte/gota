#!/usr/bin/env python3
"""E-mail da Gota, de dois jeitos (a pessoa pode usar os dois):
1) App de e-mail do celular (padrão, sem senha): os e-mails que chegam como notificação ficam num histórico local
   (email_recebidos.py) e as respostas abrem no app de e-mail dela, já preenchidas — ela só toca em Enviar lá.
2) Contas de qualquer provedor (Gmail, Outlook, Yahoo, iCloud ou outro) por IMAP/SMTP com SENHA DE APP, sem depender de
   aprovação do Google. As senhas ficam só no aparelho (email-contas.json, modo 600) e nunca vão no backup.

As gotas LEEM livremente (contas, recentes, buscar, ler, pastas). Tudo que muda algo — enviar, mover, lixeira — só
PREPARA uma pendência e devolve uma linha de botões [[opções: …]]; quem executa é o servidor quando a pessoa toca no botão
(o /chat intercepta "Enviar e-mail XXXX", "Mover e-mail XXXX", "Apagar e-mail XXXX", "Editar XXXX", "Descartar XXXX").
As gotas não têm comando de envio — de propósito.

Uso pelas gotas (comando `email`):
  email recebidos [--dias N] [--max N]        e-mails que chegaram pelas notificações do app de e-mail (sem senha)
  email contas                                contas conectadas por senha de app
  email recentes [--conta C] [--dias N] [--max N] [--nao-lidos]   (sem conta: mostra os recebidos por notificação)
  email buscar "termo" [--conta C] [--dias N] [--max N]           (sem conta: procura nos recebidos por notificação)
  email ler ID                                (ID de conta, ex.: 1-2345, ou de notificação, ex.: n12)
  email pastas [--conta C]
  email mover ID "PASTA" | email lixeira ID                      (só contas; prepara, a pessoa confirma no botão)
  email preparar-resposta ID --texto "..." [--todos] [--para "a@b.com"]   (prepara; a pessoa envia no botão)
  email preparar-novo --para "a@b.com" --assunto "..." --texto "..." [--cc "..."] [--conta C]
  email atualizar RID [--texto ...] [--assunto ...] [--para ...] [--cc ...]
  email pendentes
Responder e escrever abrem no app de e-mail do celular, já preenchidos (botão "Abrir no app de e-mail"); com uma conta
em "Ler e preparar envios" aparece também "Enviar pela Gota".
"""
import argparse, base64, email, email.header, email.message, email.policy, email.utils, fcntl, html, imaplib, json, os, re
import smtplib, socket, ssl, sys, threading, time, uuid
import email_recebidos as R   # e-mails vindos das notificações do app de e-mail do celular
_pl = R._pl   # "1 dia" / "3 dias": plural de verdade, sem "(s)"

PASTA = os.environ.get('GOTA_DIR') or os.path.expanduser('~/gota')
ARQ = f'{PASTA}/email-contas.json'          # contas com senha: 600, nunca no backup
PEND = f'{PASTA}/email-pendentes.json'      # rascunhos e ações esperando o toque da pessoa (600)
AGENDA_PEND = f'{PASTA}/agenda-pendentes.json'   # só para não repetir ids com as pendências da agenda
VALIDADE = 7 * 86400                        # pendência mais velha que isso não é executada
MAX_TEXTO = 12000

# Servidores e passo a passo de cada provedor (conferidos nas páginas oficiais em 11/2026).
PROVEDORES = {
    'gmail': {
        'nome': 'Gmail', 'imap': ['imap.gmail.com', 993, 'ssl'], 'smtp': ['smtp.gmail.com', 465, 'ssl'],
        'dominios': ['gmail.com', 'googlemail.com'], 'guarda_enviados': True,
        'passos': ['A senha de app só existe com a verificação em duas etapas ligada. Se ainda não ligou, ligue primeiro (1º botão).',
                   'Abra a página de senhas de app (2º botão), dê um nome (ex.: Gota) e toque em Criar.',
                   'Copie a senha de 16 letras que aparece e cole aqui embaixo. A senha normal do Gmail NÃO funciona.'],
        'links': [['Ligar a verificação em duas etapas', 'https://myaccount.google.com/signinoptions/two-step-verification'],
                  ['Criar senha de app', 'https://myaccount.google.com/apppasswords']],
    },
    'outlook': {
        'nome': 'Outlook / Hotmail', 'imap': ['outlook.office365.com', 993, 'ssl'], 'smtp': ['smtp-mail.outlook.com', 587, 'starttls'],
        'dominios': ['outlook.com', 'hotmail.com', 'live.com', 'msn.com', 'outlook.com.br', 'hotmail.com.br', 'live.com.br'],
        'guarda_enviados': True,
        'passos': ['Ligue a verificação em duas etapas na conta Microsoft, se ainda não estiver ligada.',
                   'Abra a página de senhas de app (1º botão), crie uma senha e cole aqui embaixo.',
                   'No Outlook.com, o IMAP vem desligado: ligue em Configurações › E-mail › Encaminhamento e IMAP (2º botão).',
                   'Atenção: a Microsoft está exigindo login moderno em muitas contas pessoais. Se o teste falhar mesmo com '
                   'a senha de app, use o app de e-mail do celular (Outlook), que a Gota acompanha pelas notificações.'],
        'links': [['Criar senha de app', 'https://account.live.com/proofs/AppPassword'],
                  ['Ligar o IMAP no Outlook.com', 'https://outlook.live.com/mail/0/options/mail/forwarding']],
    },
    'yahoo': {
        'nome': 'Yahoo', 'imap': ['imap.mail.yahoo.com', 993, 'ssl'], 'smtp': ['smtp.mail.yahoo.com', 465, 'ssl'],
        'dominios': ['yahoo.com', 'yahoo.com.br', 'ymail.com', 'rocketmail.com'], 'guarda_enviados': False,
        'passos': ['Abra a segurança da conta Yahoo (1º botão) e procure "Senha de app" (em Conexões externas).',
                   'Dê um nome (ex.: Gota), toque em Gerar senha e cole a senha aqui embaixo.',
                   'Dica: use um navegador em que você já entra no Yahoo (não use aba anônima).'],
        'links': [['Segurança da conta Yahoo', 'https://login.yahoo.com/account/security'],
                  ['Ajuda do Yahoo', 'https://help.yahoo.com/kb/SLN15241.html']],
    },
    'icloud': {
        'nome': 'iCloud', 'imap': ['imap.mail.me.com', 993, 'ssl'], 'smtp': ['smtp.mail.me.com', 587, 'starttls'],
        'dominios': ['icloud.com', 'me.com', 'mac.com'], 'guarda_enviados': False,
        'passos': ['Precisa da autenticação de dois fatores da Apple ligada.',
                   'Abra a Conta Apple (1º botão) › Início de sessão e segurança › Senhas específicas de apps.',
                   'Crie uma senha (ex.: Gota) e cole aqui embaixo.'],
        'links': [['Abrir a Conta Apple', 'https://account.apple.com'],
                  ['Ajuda da Apple', 'https://support.apple.com/pt-br/102654']],
    },
    'outro': {
        'nome': 'Outro', 'imap': ['', 993, 'ssl'], 'smtp': ['', 465, 'ssl'], 'dominios': [], 'guarda_enviados': False,
        'passos': ['Pegue com o seu provedor (ou na ajuda dele) os endereços IMAP e SMTP, as portas e o tipo de segurança.',
                   'Se o provedor tiver "senha de app", use-a; senão, a senha do e-mail.'],
        'links': [],
    },
}
SEGURANCA = ('ssl', 'starttls')
NOMES_ENVIADOS = ('Sent', 'Sent Messages', 'Sent Items', 'Sent Mail', 'Enviados', 'Itens Enviados', 'Mensagens enviadas',
                  'INBOX.Sent', 'INBOX/Sent', 'INBOX.Enviados')
NOMES_LIXEIRA = ('Trash', 'Deleted Messages', 'Deleted Items', 'Lixeira', 'Lixo', 'Itens Excluídos', 'INBOX.Trash',
                 'INBOX/Trash', 'INBOX.Lixeira')


class Erro(Exception):
    """Erro com texto pronto para a pessoa (ou para a gota repassar)."""


# ---------------- arquivos ----------------

_trava_local = threading.local()


class _Trava:
    """Trava entre processos (flock); reentrante na mesma thread."""
    def __enter__(self):
        n = getattr(_trava_local, 'n', 0)
        if n == 0:
            os.makedirs(PASTA, exist_ok=True)
            _trava_local.f = open(f'{PASTA}/.email.lock', 'w'); fcntl.flock(_trava_local.f, fcntl.LOCK_EX)
        _trava_local.n = n + 1
        return self

    def __exit__(self, *a):
        _trava_local.n -= 1
        if _trava_local.n == 0:
            fcntl.flock(_trava_local.f, fcntl.LOCK_UN); _trava_local.f.close()


def _ler(p):
    try:
        return json.load(open(p))
    except Exception:
        return []


def _gravar(p, d):
    os.umask(0o077)
    json.dump(d, open(p + '.novo', 'w'), ensure_ascii=False, indent=1)
    os.replace(p + '.novo', p)
    os.chmod(p, 0o600)


def contas():
    return _ler(ARQ)


def publico(c):
    """O que o app e as gotas podem ver de uma conta (nunca a senha)."""
    return {'id': c['id'], 'email': c['email'], 'nome': c.get('nome', ''), 'provedor': c['provedor'],
            'provedor_nome': PROVEDORES.get(c['provedor'], PROVEDORES['outro'])['nome'], 'modo': c.get('modo', 'ler'),
            'imap': c['imap'][0], 'smtp': c['smtp'][0], 'criada': c.get('criada', 0)}


def listar():
    return [publico(c) for c in contas()]


def achar_conta(q):
    l = contas()
    if not l:
        raise Erro('Nenhuma conta de e-mail conectada. A pessoa conecta no app da Gota › Recursos extras › E-mail.')
    if not q:
        return l[0] if len(l) == 1 else None
    q = str(q).strip().lower()
    for c in l:
        if q == c['id'] or q == c['email'].lower():
            return c
    p = [c for c in l if q in c['email'].lower() or q in (c.get('nome') or '').lower()]
    if len(p) == 1:
        return p[0]
    raise Erro(f'Não achei a conta "{q}". Contas: ' + ', '.join(f'{c["id"]} = {c["email"]}' for c in l))


def provedores_app():
    return [{'id': k, 'nome': v['nome'], 'imap': v['imap'], 'smtp': v['smtp'], 'dominios': v['dominios'],
             'passos': v['passos'], 'links': v['links']}
            for k, v in PROVEDORES.items()]


# ---------------- conexão ----------------

def _ctx():
    # GOTA_EMAIL_CA: só para testes com servidor local (certificado próprio). Em uso normal, os certificados do sistema.
    return ssl.create_default_context(cafile=os.environ.get('GOTA_EMAIL_CA') or None)


def _usuario(c):
    return c.get('usuario') or c['email']


def imap(c):
    h, p, s = c['imap']
    try:
        if s == 'ssl':
            m = imaplib.IMAP4_SSL(h, int(p), ssl_context=_ctx(), timeout=40)
        else:
            m = imaplib.IMAP4(h, int(p), timeout=40)
            m.starttls(ssl_context=_ctx())
        m.login(_usuario(c), c['senha'])
        try:   # as capacidades mudam depois do login (MOVE, UIDPLUS, X-GM-EXT-1…)
            t, d = m.capability()
            if t == 'OK' and d and d[-1]:
                m.capabilities = tuple(d[-1].decode(errors='ignore').upper().split())
        except Exception:
            pass
        return m
    except Exception as ex:
        raise Erro(amigavel(ex, c, 'imap')) from ex


def smtp(c):
    h, p, s = c['smtp']
    try:
        if s == 'ssl':
            m = smtplib.SMTP_SSL(h, int(p), context=_ctx(), timeout=60)
        else:
            m = smtplib.SMTP(h, int(p), timeout=60)
            m.ehlo(); m.starttls(context=_ctx()); m.ehlo()
        m.login(c.get('usuario_smtp') or _usuario(c), c['senha'])
        return m
    except Exception as ex:
        raise Erro(amigavel(ex, c, 'smtp')) from ex


def amigavel(ex, c, lado):
    """Traduz o erro do servidor para algo que a pessoa entenda (e saiba o que fazer)."""
    h, p, _ = c[lado]
    t = str(ex)
    tl = t.lower()
    prov = c.get('provedor', 'outro')
    nome = PROVEDORES.get(prov, PROVEDORES['outro'])['nome']
    quem = 'O servidor' if prov == 'outro' else f'O {nome}'
    if isinstance(ex, Erro):   # já vem pronto
        return str(ex)
    if isinstance(ex, socket.gaierror):
        return f'Não achei o servidor {h}. Confira o endereço e a internet do aparelho.'
    if isinstance(ex, (socket.timeout, TimeoutError, ConnectionRefusedError)):
        return f'O servidor {h} não respondeu na porta {p}. Confira a porta e a internet.'
    if isinstance(ex, ssl.SSLError):
        return f'Falha na conexão segura com {h}:{p}. Confira a porta e o tipo de segurança (SSL ou STARTTLS).'
    if 'application-specific password' in tl or '5.7.9' in t or 'app password' in tl:
        return (f'{quem} recusou a senha normal: aqui precisa ser uma SENHA DE APP. Crie uma pelo passo a passo '
                'acima e cole no campo de senha.')
    if 'basicauthblocked' in tl or 'basic authentication is disabled' in tl or 'basic auth' in tl:
        return ('A Microsoft bloqueou o login por senha nesta conta (ela exige login moderno). Esta conta não funciona '
                'com senha de app; use o app de e-mail do celular (Outlook ou outro), que a Gota acompanha pelas '
                'notificações. Contas Gmail, Yahoo, iCloud e outras funcionam com senha de app.')
    if 'web login required' in tl or 'log in via your web browser' in tl or '5.7.14' in t:
        return (f'{quem} pediu para você entrar uma vez pelo navegador e confirmar que é você. Faça isso e tente de novo.')
    if 'not enabled for imap' in tl or 'imap access is disabled' in tl or 'imap is disabled' in tl:
        return f'O IMAP está desligado na sua conta {nome}. Ligue nas configurações do e-mail e tente de novo.'
    if ('authenticationfailed' in tl or 'invalid credentials' in tl or 'authenticate failed' in tl or 'login failed' in tl
            or 'auth' in tl and 'fail' in tl or '535' in t or isinstance(ex, smtplib.SMTPAuthenticationError)
            or isinstance(ex, imaplib.IMAP4.error) and 'login' in tl):
        if prov == 'outro':
            return 'E-mail ou senha recusados. Confira o e-mail, a senha e o usuário (alguns provedores pedem senha de app).'
        return (f'E-mail ou senha recusados pelo {nome}. Use uma SENHA DE APP (a senha normal não funciona) e confira '
                'se copiou inteira, sem espaços a mais.')
    return f'Não consegui conectar ({lado.upper()} {h}): {t[:160]}'


def _q(nome):
    return '"' + nome.replace('\\', '\\\\').replace('"', '\\"') + '"'


def _ok(r, oque):
    if r[0] != 'OK':
        raise Erro(f'O servidor recusou {oque}: ' + b' '.join(x for x in r[1] if isinstance(x, bytes)).decode(errors='ignore')[:160])
    return r[1]


# Nomes de pasta no IMAP usam "UTF-7 modificado" (RFC 3501): Lixeira, Itens Excluídos…
def de_utf7(s):
    def tr(m):
        b = m.group(1)
        if not b:
            return '&'
        b = b.replace(',', '/')
        return base64.b64decode(b + '=' * (-len(b) % 4)).decode('utf-16-be', errors='replace')
    return re.sub(r'&([^-]*)-', tr, s)


def para_utf7(s):
    out, buf = [], ''

    def solta():
        if buf:
            out.append('&' + base64.b64encode(buf.encode('utf-16-be')).decode().rstrip('=').replace('/', ',') + '-')
    for ch in s:
        if 0x20 <= ord(ch) <= 0x7e:
            solta(); buf = ''
            out.append('&-' if ch == '&' else ch)
        else:
            buf += ch
    solta()
    return ''.join(out)


def pastas(m):
    """[(nome_no_servidor, nome_legível, {flags})]"""
    l = []
    for linha in _ok(m.list(), 'a lista de pastas'):
        if not isinstance(linha, bytes):
            continue
        r = re.match(rb'\((?P<f>[^)]*)\) (?P<sep>"(?:[^"\\]|\\.)*"|NIL) (?P<n>.+)$', linha)
        if not r:
            continue
        n = r.group('n').decode(errors='ignore').strip()
        if n.startswith('"') and n.endswith('"'):
            n = n[1:-1].replace('\\"', '"').replace('\\\\', '\\')
        flags = {f.lower() for f in r.group('f').decode(errors='ignore').split()}
        if '\\noselect' in flags or '\\nonexistent' in flags:
            continue
        l.append((n, de_utf7(n), flags))
    return l


def especiais(m):
    """Descobre as pastas de Enviados, Lixeira e Todos os e-mails (Gmail) pelas marcas do servidor ou pelo nome."""
    ps, r = pastas(m), {}
    for chave, flag, nomes in (('enviados', '\\sent', NOMES_ENVIADOS), ('lixeira', '\\trash', NOMES_LIXEIRA), ('todos', '\\all', ())):
        x = next((n for n, _, f in ps if flag in f), None)
        if not x:
            low = {leg.lower(): n for n, leg, _ in ps}
            x = next((low[k.lower()] for k in nomes if k.lower() in low), None)
        r[chave] = x or ''
    return r


# ---------------- contas: adicionar (com teste), remover, modo ----------------

def adicionar(d):
    prov = d.get('provedor') if d.get('provedor') in PROVEDORES else 'outro'
    em = (d.get('email') or '').strip()
    if not re.fullmatch(r'[^@\s]+@[^@\s]+\.[^@\s]+', em):
        raise Erro('Digite o endereço de e-mail completo (ex.: nome@gmail.com).')
    senha = (d.get('senha') or '').strip()
    if prov != 'outro':
        senha = senha.replace(' ', '')   # senhas de app aparecem em blocos com espaços ("abcd efgh …")
    if not senha:
        raise Erro('Cole a senha de app.')
    P = PROVEDORES[prov]
    imap_ = list(P['imap']); smtp_ = list(P['smtp'])
    if prov == 'outro':
        try:
            imap_ = [(d.get('imap_host') or '').strip(), int(d.get('imap_porta') or 993), d.get('imap_seg') or 'ssl']
            smtp_ = [(d.get('smtp_host') or '').strip(), int(d.get('smtp_porta') or 465), d.get('smtp_seg') or 'ssl']
        except ValueError:
            raise Erro('A porta precisa ser um número (ex.: 993 e 465).')
        for x, oq in ((imap_, 'IMAP'), (smtp_, 'SMTP')):
            if not re.fullmatch(r'[A-Za-z0-9.-]+', x[0]) or not 0 < x[1] < 65536 or x[2] not in SEGURANCA:
                raise Erro(f'Confira o servidor {oq} (endereço, porta e segurança).')
    modo = 'agir' if d.get('modo') == 'agir' else 'ler'
    c = {'id': '', 'email': em, 'nome': (d.get('nome') or '').strip()[:60], 'provedor': prov, 'imap': imap_, 'smtp': smtp_,
         'usuario': (d.get('usuario') or '').strip() or em, 'senha': senha, 'modo': modo, 'criada': int(time.time())}
    # 1) IMAP (obrigatório). iCloud: o usuário do IMAP costuma ser só a parte antes do @.
    try:
        m = imap(c)
    except Erro:
        if prov == 'icloud' and not d.get('usuario'):
            c['usuario'] = em.split('@')[0]
            c['usuario_smtp'] = em
            m = imap(c)
        else:
            raise
    return _concluir(c, m, modo)


def _concluir(c, m, modo):
    """Com o IMAP já conectado: descobre as pastas especiais, testa o envio e salva (substitui a conta de mesmo e-mail)."""
    em = c['email']
    try:
        c.update(especiais(m))
        _ok(m.select('INBOX', readonly=True), 'a caixa de entrada')
    finally:
        try: m.logout()
        except Exception: pass
    # 2) SMTP: obrigatório se a conta pode preparar envios; se for só leitura, vira aviso
    aviso = ''
    try:
        s = smtp(c)
        try: s.quit()
        except Exception: pass
    except Erro as ex:
        if modo == 'agir':
            raise Erro('A leitura funcionou, mas o envio não: ' + str(ex))
        aviso = 'A leitura funcionou, mas o envio não (' + str(ex) + '). A conta fica só para leitura.'
    with _Trava():
        l = contas()
        velha = next((x for x in l if x['email'].lower() == em.lower()), None)
        if velha:
            c['id'] = velha['id']
            l[l.index(velha)] = c
        else:
            c['id'] = str(max([int(x['id']) for x in l if str(x['id']).isdigit()] + [0]) + 1)
            l.append(c)
        _gravar(ARQ, l)
    return {'ok': True, 'conta': publico(c), 'aviso': aviso}


def remover(cid):
    with _Trava():
        l = contas()
        _gravar(ARQ, [x for x in l if x['id'] != cid])
        p = _ler(PEND)
        _gravar(PEND, [x for x in p if x.get('conta') != cid or x.get('estado') != 'pendente'])
    return any(x['id'] == cid for x in l)


def mudar_modo(cid, modo):
    if modo not in ('ler', 'agir'):
        raise Erro('modo inválido')
    with _Trava():
        l = contas()
        c = next((x for x in l if x['id'] == cid), None)
        if not c:
            raise Erro('conta não encontrada')
        if modo == 'agir':   # para preparar envios, o envio (SMTP) precisa funcionar
            try:
                s = smtp(c)
                try: s.quit()
                except Exception: pass
            except Erro as ex:
                raise Erro('O envio não funcionou: ' + str(ex))
        c['modo'] = modo
        _gravar(ARQ, l)
    return publico(c)


def testar(cid):
    c = next((x for x in contas() if x['id'] == cid), None)
    if not c:
        raise Erro('conta não encontrada')
    m = imap(c)
    try: m.logout()
    except Exception: pass
    if c.get('modo') == 'agir':
        s = smtp(c)
        try: s.quit()
        except Exception: pass
    return 'Tudo certo: consegui entrar' + (' e enviar.' if c.get('modo') == 'agir' else ' (só leitura).')


# ---------------- leitura ----------------

def _dec(v):
    if not v:
        return ''
    try:
        return str(email.header.make_header(email.header.decode_header(str(v)))).replace('\n', ' ').strip()
    except Exception:
        return str(v).strip()


MESES = ('Jan', 'Feb', 'Mar', 'Apr', 'May', 'Jun', 'Jul', 'Aug', 'Sep', 'Oct', 'Nov', 'Dec')


def _data_imap(dias):
    t = time.localtime(time.time() - dias * 86400)
    return f'{t.tm_mday:02d}-{MESES[t.tm_mon - 1]}-{t.tm_year}'


def _data_curta(v):
    try:
        t = email.utils.parsedate_to_datetime(v)
        if t.tzinfo:
            t = t.astimezone()
        return t.strftime('%d/%m %H:%M')
    except Exception:
        return ''


def _respostas_fetch(dados):
    """Junta as partes do FETCH: [(meta_bytes, corpo_bytes)]."""
    out, atual = [], None
    for x in dados:
        if isinstance(x, tuple):
            atual = [x[0], x[1]]
            out.append(atual)
        elif isinstance(x, bytes) and atual is not None:
            atual[0] = atual[0] + b' ' + x
    return out


def _id(c, pasta_t, uid):
    return f'{c["id"]}{"t" if pasta_t else ""}-{int(uid)}'


_PASTAS_CACHE = {}   # conta -> nomes das pastas no servidor (a tela de e-mail usa o índice no ID: 1p3-2345)


def _pasta_indice(c, i):
    l = _PASTAS_CACHE.get(c['id'])
    if not l:
        m = imap(c)
        try:
            l = _PASTAS_CACHE[c['id']] = [n for n, _, _ in _ordenar_pastas(pastas(m))]   # mesma ordem da caixa()
        finally:
            try: m.logout()
            except Exception: pass
    if not 0 <= i < len(l):
        raise Erro('Essa pasta não existe mais. Atualize a lista de e-mails.')
    return l[i]


def _abrir_id(mid):
    rp = re.fullmatch(r'\s*(\d+)p(\d+)-(\d+)\s*', str(mid))
    if rp:
        c = next((x for x in contas() if x['id'] == rp.group(1)), None)
        if not c:
            raise Erro('Essa conta de e-mail não existe mais.')
        return c, _pasta_indice(c, int(rp.group(2))), rp.group(3), False
    r = re.fullmatch(r'\s*(\d+)(t?)-(\d+)\s*', str(mid))
    if not r:
        raise Erro(f'ID de e-mail inválido: {mid} (use o ID que aparece entre colchetes, ex.: 1-2345)')
    c = next((x for x in contas() if x['id'] == r.group(1)), None)
    if not c:
        raise Erro('Essa conta de e-mail não existe mais.')
    pasta = 'INBOX'
    if r.group(2):
        pasta = c.get('todos') or 'INBOX'
    return c, pasta, r.group(3), bool(r.group(2))


def _cabecalhos(m, c, pasta_t, uids):
    if not uids:
        return []
    res = _ok(m.uid('FETCH', ','.join(uids), '(UID FLAGS BODY.PEEK[HEADER.FIELDS (FROM SUBJECT DATE)])'), 'a leitura dos e-mails')
    l = []
    for meta, corpo in _respostas_fetch(res):
        u = re.search(rb'UID (\d+)', meta)
        if not u:
            continue
        h = email.message_from_bytes(corpo or b'')
        de = email.utils.parseaddr(_dec(h.get('From')))
        l.append({'id': _id(c, pasta_t, u.group(1).decode()), 'uid': int(u.group(1)), 'lido': b'\\Seen' in meta,
                  'de': (de[0] + ' <' + de[1] + '>') if de[0] else de[1], 'assunto': _dec(h.get('Subject')) or '(sem assunto)',
                  'data': _data_curta(h.get('Date'))})
    l.sort(key=lambda x: x['uid'], reverse=True)
    return l


def _linha(x):
    return f'[{x["id"]}] {"" if x["lido"] else "● "}{x["data"]} · {x["de"]} · {x["assunto"]}'


def _contas_alvo(conta):
    if conta:
        return [achar_conta(conta)]
    l = contas()
    if not l:
        achar_conta(None)
    return l


def recentes(conta=None, dias=3, maximo=20, nao_lidos=False):
    blocos = []
    for c in _contas_alvo(conta):
        try:
            m = imap(c)
        except Erro as ex:
            blocos.append(f'{c["email"]}: {ex}')
            continue
        try:
            _ok(m.select('INBOX', readonly=True), 'a caixa de entrada')
            crit = ['SINCE', _data_imap(dias)] + (['UNSEEN'] if nao_lidos else [])
            uids = _ok(m.uid('SEARCH', None, *crit), 'a busca')[0].split()
            total = len(uids)
            l = _cabecalhos(m, c, False, [u.decode() for u in uids[-maximo:]])
        finally:
            try: m.logout()
            except Exception: pass
        cab = (f'{c["email"]} (conta {c["id"]}): {_pl(total, "não lido", "não lidos") if nao_lidos else _pl(total, "e-mail", "e-mails")} na caixa de entrada '
               f'nos últimos {_pl(dias, "dia", "dias")}' + (f', mostrando os {len(l)} mais recentes' if total > len(l) else ''))
        blocos.append(cab + (':\n' + '\n'.join(_linha(x) for x in l) if l else '.'))
    return '\n\n'.join(blocos) + '\n(● = não lido. Para abrir: email ler ID)'


def _literal_ou_q(t):
    try:
        t.encode('ascii')
        return None, '"' + t.replace('\\', '\\\\').replace('"', '\\"') + '"'
    except UnicodeEncodeError:
        return t.encode('utf-8'), None


def buscar(termo, conta=None, dias=None, maximo=20):
    termo = (termo or '').strip()
    if not termo:
        raise Erro('Diga o que procurar: email buscar "termo"')
    blocos = []
    for c in _contas_alvo(conta):
        try:
            m = imap(c)
        except Erro as ex:
            blocos.append(f'{c["email"]}: {ex}')
            continue
        try:
            gmail = 'X-GM-EXT-1' in m.capabilities and c.get('todos')
            pasta_t = bool(gmail)
            _ok(m.select(_q(c['todos']) if gmail else 'INBOX', readonly=True), 'a pasta')
            if gmail:   # busca do próprio Gmail (mesma sintaxe da caixa de pesquisa: from:, has:attachment…)
                raw = termo + (f' newer_than:{int(dias)}d' if dias else '')
                lit, q = _literal_ou_q(raw)
                if lit is not None:
                    m.literal = lit
                    r = m.uid('SEARCH', 'CHARSET', 'UTF-8', 'X-GM-RAW')
                else:
                    r = m.uid('SEARCH', None, 'X-GM-RAW', q)
            else:
                crit = ['SINCE', _data_imap(int(dias))] if dias else []
                lit, q = _literal_ou_q(termo)
                if lit is not None:
                    m.literal = lit
                    r = m.uid('SEARCH', 'CHARSET', 'UTF-8', *crit, 'TEXT')
                else:
                    r = m.uid('SEARCH', None, *crit, 'TEXT', q)
            uids = _ok(r, 'a busca')[0].split()
            l = _cabecalhos(m, c, pasta_t, [u.decode() for u in uids[-maximo:]])
        finally:
            try: m.logout()
            except Exception: pass
        onde = 'todos os e-mails' if pasta_t else 'caixa de entrada'
        cab = f'{c["email"]} (conta {c["id"]}, {onde}): {_pl(len(uids), "resultado", "resultados")}' + (f', mostrando {len(l)}' if len(uids) > len(l) else '')
        blocos.append(cab + (':\n' + '\n'.join(_linha(x) for x in l) if l else '.'))
    return '\n\n'.join(blocos)


def _texto_html(h):
    h = re.sub(r'(?is)<(script|style|head)\b.*?</\1>', ' ', h)
    h = re.sub(r'(?i)<br\s*/?>|</p>|</div>|</tr>|</h\d>|</li>', '\n', h)
    h = re.sub(r'(?s)<[^>]+>', ' ', h)
    h = html.unescape(h)
    h = re.sub(r'[ \t\r\f\v]+', ' ', h)
    return re.sub(r'\n\s*\n+', '\n\n', h).strip()


def _corpo(msg):
    texto, html_, anexos = None, None, []
    for p in msg.walk():
        if p.is_multipart():
            continue
        nome = p.get_filename()
        disp = (p.get_content_disposition() or '')
        if nome or disp == 'attachment':
            anexos.append(f'{_dec(nome) or "anexo"} ({p.get_content_type()}, {len(p.get_payload(decode=True) or b"") // 1024} KB)')
            continue
        try:
            conteudo = p.get_content()
        except Exception:
            conteudo = (p.get_payload(decode=True) or b'').decode('utf-8', errors='replace')
        if p.get_content_type() == 'text/plain' and texto is None:
            texto = conteudo
        elif p.get_content_type() == 'text/html' and html_ is None:
            html_ = conteudo
    t = texto if texto and texto.strip() else _texto_html(html_ or '')
    return t.strip(), anexos


def _buscar_msg(mid, cabecalho=False):
    c, pasta, uid, pasta_t = _abrir_id(mid)
    m = imap(c)
    try:
        _ok(m.select(_q(pasta), readonly=True), 'a pasta')
        parte = 'BODY.PEEK[HEADER]' if cabecalho else 'BODY.PEEK[]'
        res = _respostas_fetch(_ok(m.uid('FETCH', uid, f'(UID FLAGS {parte})'), 'a leitura'))
    finally:
        try: m.logout()
        except Exception: pass
    if not res:
        raise Erro('Não achei esse e-mail (ele pode ter sido movido ou apagado).')
    return c, email.message_from_bytes(res[0][1] or b'', policy=email.policy.default), b'\\Seen' in res[0][0]


def ler(mid):
    if re.fullmatch(r'\s*[nN]\d+\s*', str(mid)):
        t = R.ler(mid)
        if t is None:
            raise Erro(f'Não achei o e-mail {mid.strip()} (o histórico das notificações guarda 30 dias). Rode email recebidos.')
        return t
    c, msg, lido = _buscar_msg(mid)
    t, anexos = _corpo(msg)
    if len(t) > MAX_TEXTO:
        t = t[:MAX_TEXTO] + '\n[… cortado: o e-mail é longo]'
    linhas = [f'ID: {mid.strip()} (conta {c["email"]})', f'De: {_dec(msg.get("From"))}', f'Para: {_dec(msg.get("To"))}']
    if msg.get('Cc'):
        linhas.append(f'Cc: {_dec(msg.get("Cc"))}')
    linhas += [f'Data: {_dec(msg.get("Date"))}', f'Assunto: {_dec(msg.get("Subject"))}']
    if anexos:
        linhas.append('Anexos: ' + '; '.join(anexos))
    return '\n'.join(linhas) + '\n\n' + (t or '(sem texto)')


def _ordenar_pastas(ps):
    """Caixa de entrada primeiro, depois as outras por nome (ordem estável: o índice vai no ID do e-mail)."""
    return sorted(ps, key=lambda x: (x[0].upper() != 'INBOX', x[0]))


def caixa(conta=None, pasta=0, dias=14, maximo=60, busca=''):
    """Para a tela de E-mail: pastas da conta e os e-mails de uma delas (estruturado, mais novos primeiro).
    pasta: índice na lista de pastas (0 = a caixa de entrada)."""
    c = achar_conta(conta) or contas()[0]
    m = imap(c)
    try:
        ps = pastas(m)
        ps = _ordenar_pastas(ps)
        nomes = [n for n, _, _ in ps]
        _PASTAS_CACHE[c['id']] = nomes
        legs = [leg for _, leg, _ in ps]
        i = pasta if 0 <= pasta < len(nomes) else 0
        _ok(m.select(_q(nomes[i]), readonly=True), 'a pasta')
        crit = ['SINCE', _data_imap(dias)]
        t, crit_b = (busca or '').strip(), None
        if t:
            lit, q = _literal_ou_q(t)
            if lit is not None:
                m.literal = lit
                crit = crit + ['TEXT']
            else:
                crit = crit + ['TEXT', q]
        uids = _ok(m.uid('SEARCH', 'CHARSET', 'UTF-8', *crit) if t else m.uid('SEARCH', None, *crit), 'a busca')[0].split()
        l = _cabecalhos(m, c, False, [u.decode() for u in uids[-maximo:]])
    finally:
        try: m.logout()
        except Exception: pass
    for x in l:
        x['id'] = f'{c["id"]}p{i}-{x["uid"]}' if i else x['id']
        x['conta'] = c['id']
    return {'conta': c['id'], 'email': c['email'], 'modo': c.get('modo', 'ler'), 'pasta': i,
            'pastas': [{'i': k, 'nome': legs[k]} for k in range(len(nomes))], 'itens': l}


def listar_pastas(conta=None):
    c = achar_conta(conta) or contas()[0]
    m = imap(c)
    try:
        ps = pastas(m)
    finally:
        try: m.logout()
        except Exception: pass
    return f'Pastas de {c["email"]}:\n' + '\n'.join('- ' + leg for _, leg, _ in ps)


# ---------------- pendências (rascunhos e ações): só executam com o toque da pessoa ----------------

def novo_id():
    usados = {x.get('id') for x in _ler(PEND)} | {x.get('id') for x in _ler(AGENDA_PEND)}
    while True:
        r = uuid.uuid4().hex[:4]
        if r not in usados:
            return r


def _guardar(r):
    with _Trava():
        l = _ler(PEND)
        r['id'] = novo_id()
        l.append(r)
        _gravar(PEND, [x for x in l if x.get('estado') == 'pendente' or time.time() - x.get('t', 0) < 30 * 86400][-200:])
    return r


def pegar(rid):
    return next((x for x in _ler(PEND) if x.get('id') == str(rid).lower()), None)


def mudar(rid, **k):
    with _Trava():
        l = _ler(PEND)
        r = next((x for x in l if x.get('id') == rid), None)
        if r:
            r.update(k)
            _gravar(PEND, l)
        return r


def _precisa_agir(c):
    if c.get('modo') != 'agir':
        raise Erro(f'A conta {c["email"]} está como "só ler". Para preparar envios ou organizar e-mails, a pessoa libera no '
                   'app da Gota › Recursos extras › E-mail.')


def _endereco_ok(lista):
    ends = [e for _, e in email.utils.getaddresses([lista])] if lista else []
    if not ends or any(not re.fullmatch(r'[^@\s]+@[^@\s]+\.[^@\s]+', e) for e in ends):
        return False
    return True


def _no_app(para, cc, assunto, texto, pacote='', original='', gota=''):
    """Rascunho que abre no app de e-mail do celular (a pessoa toca em Enviar lá). Sem senha nenhuma."""
    if (para and not _endereco_ok(para)) or (cc and not _endereco_ok(cc)):
        raise Erro('Destinatário inválido: use o e-mail completo (ex.: nome@exemplo.com) ou deixe sem --para (a pessoa '
                   'escolhe no app). Nunca invente endereços.')
    if not (texto or '').strip():
        raise Erro('O texto do e-mail está vazio.')
    return _guardar({'tipo': 'email_app', 'conta': '', 'de': '', 'para': (para or '').strip(), 'cc': (cc or '').strip(),
                     'assunto': (assunto or '').strip() or '(sem assunto)', 'texto': texto.strip(), 'pacote': pacote,
                     'original': original, 'gota': gota, 'estado': 'pendente', 't': time.time()})


def _re(assunto):
    assunto = (assunto or '').strip()
    return assunto if re.match(r'(?i)^(re|res|resp)\s*:', assunto) else 'Re: ' + assunto


def preparar_novo(conta, para, assunto, texto, cc='', gota=''):
    if not conta:   # sem conta escolhida: pela Gota só se houver UMA conta que pode enviar; senão, pelo app de e-mail
        agir = [x for x in contas() if x.get('modo') == 'agir']
        if len(agir) != 1:
            return _no_app(para, cc, assunto, texto, gota=gota)
        conta = agir[0]['id']
    c = achar_conta(conta)
    _precisa_agir(c)
    if not _endereco_ok(para) or (cc and not _endereco_ok(cc)):
        raise Erro('Destinatário inválido: use o e-mail completo (ex.: nome@exemplo.com). Nunca invente endereços.')
    if not (texto or '').strip():
        raise Erro('O texto do e-mail está vazio.')
    return _guardar({'tipo': 'email', 'conta': c['id'], 'de': c['email'], 'para': para.strip(), 'cc': (cc or '').strip(),
                     'assunto': (assunto or '').strip() or '(sem assunto)', 'texto': texto.strip(), 'responde': '',
                     'referencias': '', 'gota': gota, 'estado': 'pendente', 't': time.time()})


def preparar_resposta(mid, texto, todos=False, gota='', para_=''):
    if re.fullmatch(r'\s*[nN]\d+\s*', str(mid)):   # e-mail que chegou por notificação: responde pelo app de e-mail
        i = R.pegar(mid)
        if not i:
            raise Erro(f'Não achei o e-mail {mid.strip()}. Rode email recebidos.')
        return _no_app(para_ or i.get('de_email', ''), '', _re(i['assunto']), texto, i['pacote'], i['id'], gota)
    c, msg, _ = _buscar_msg(mid, cabecalho=True)
    if not (texto or '').strip():
        raise Erro('O texto da resposta está vazio.')
    para = para_ or _dec(msg.get('Reply-To')) or _dec(msg.get('From'))
    cc = ''
    if todos:
        eu = c['email'].lower()
        outros = [(n, e) for n, e in email.utils.getaddresses([_dec(msg.get('To')), _dec(msg.get('Cc'))])
                  if e and e.lower() != eu and e.lower() not in para.lower()]
        cc = ', '.join(email.utils.formataddr(x) for x in outros)
    assunto = _re(_dec(msg.get('Subject')))
    if c.get('modo') != 'agir':   # conta só de leitura: a resposta abre no app de e-mail do celular
        ends = ', '.join(e for _, e in email.utils.getaddresses([para]) if e)
        cc_ = ', '.join(e for _, e in email.utils.getaddresses([cc]) if e)
        return _no_app(ends, cc_, assunto, texto, original=mid.strip(), gota=gota)
    mid_orig = (msg.get('Message-ID') or '').strip()
    refs = ' '.join(x for x in ((msg.get('References') or '').strip(), mid_orig) if x)
    return _guardar({'tipo': 'email', 'conta': c['id'], 'de': c['email'], 'para': para, 'cc': cc, 'assunto': assunto,
                     'texto': texto.strip(), 'responde': mid_orig, 'referencias': refs, 'original': mid.strip(),
                     'gota': gota, 'estado': 'pendente', 't': time.time()})


def preparar_mover(mid, destino, gota=''):
    c, pasta, uid, pasta_t = _abrir_id(mid)
    _precisa_agir(c)
    _, msg, _ = _buscar_msg(mid, cabecalho=True)
    lixeira = destino is None
    m = imap(c)
    try:
        ps = pastas(m)
        if lixeira:
            alvo = c.get('lixeira') or especiais(m)['lixeira']
            if not alvo:
                raise Erro('Não achei a lixeira desta conta. Rode email pastas e use email mover ID "PASTA".')
        else:
            d = destino.strip().lower()
            alvo = next((n for n, leg, _ in ps if leg.lower() == d), None) or next((n for n, leg, _ in ps if leg.lower().endswith('/' + d)), None)
            if not alvo:
                raise Erro(f'Não achei a pasta "{destino}". Pastas: ' + ', '.join(leg for _, leg, _ in ps))
    finally:
        try: m.logout()
        except Exception: pass
    return _guardar({'tipo': 'lixeira' if lixeira else 'mover', 'conta': c['id'], 'de': c['email'], 'mensagem': mid.strip(),
                     'pasta': pasta, 'uid': uid, 'destino': alvo, 'destino_nome': de_utf7(alvo),
                     'resumo_msg': f'{_dec(msg.get("From"))} · {_dec(msg.get("Subject"))}', 'gota': gota,
                     'estado': 'pendente', 't': time.time()})


def atualizar(rid, texto=None, assunto=None, para=None, cc=None):
    r = pegar(rid)
    if not r or r.get('tipo') not in ('email', 'email_app'):
        raise Erro('Não achei esse rascunho.')
    if r['estado'] not in ('pendente', 'descartado', 'aberto'):
        raise Erro('Esse e-mail já foi enviado.')
    k = {'estado': 'pendente', 't': time.time()}
    if texto is not None and texto.strip():
        k['texto'] = texto.strip()
    if assunto is not None and assunto.strip():
        k['assunto'] = assunto.strip()
    if para is not None:
        if (para.strip() or r['tipo'] == 'email') and not _endereco_ok(para):
            raise Erro('Destinatário inválido.')
        k['para'] = para.strip()
    if cc is not None:
        if cc.strip() and not _endereco_ok(cc):
            raise Erro('Cópia (cc) inválida.')
        k['cc'] = cc.strip()
    return mudar(r['id'], **k)


def botoes(r):
    if r['tipo'] == 'email_app':
        return f'[[opções: Abrir no app de e-mail {r["id"]} | Editar {r["id"]} | Descartar {r["id"]}]]'
    if r['tipo'] == 'email':
        return f'[[opções: Abrir no app de e-mail {r["id"]} | Enviar pela Gota {r["id"]} | Editar {r["id"]} | Descartar {r["id"]}]]'
    if r['tipo'] == 'lixeira':
        return f'[[opções: Apagar e-mail {r["id"]} | Descartar {r["id"]}]]'
    return f'[[opções: Mover e-mail {r["id"]} | Descartar {r["id"]}]]'


def resumo(r):
    """Texto mostrado na conversa antes de executar: é a confirmação (o quê, de qual conta, para quem)."""
    if r['tipo'] == 'email_app':
        cab = ('E-mail pronto (' + (f'para {r["para"]}' if r['para'] else 'sem destinatário: você escolhe no app')
               + (f', cópia para {r["cc"]}' if r.get('cc') else '') + ')')
        return (f'{cab}\nAssunto: {r["assunto"]}\n\n{r["texto"]}\n\n"Abrir no app de e-mail" abre o seu app já preenchido: '
                f'confira e toque em Enviar lá.\n\n{botoes(r)}')
    if r['tipo'] == 'email':
        cab = f'E-mail pronto (de {r["de"]} para {r["para"]}' + (f', cópia para {r["cc"]}' if r.get('cc') else '') + ')'
        return f'{cab}\nAssunto: {r["assunto"]}\n\n{r["texto"]}\n\n{botoes(r)}'
    if r['tipo'] == 'lixeira':
        return f'Mandar para a lixeira ({r["de"]}): {r["resumo_msg"]}\n\n{botoes(r)}'
    return f'Mover para "{r["destino_nome"]}" ({r["de"]}): {r["resumo_msg"]}\n\n{botoes(r)}'


def pendentes():
    l = [x for x in _ler(PEND) if x.get('estado') == 'pendente']
    if not l:
        return 'Nada esperando confirmação.'
    return '\n'.join(f'{x["id"]} · {x["tipo"]} · {x.get("de") or "app de e-mail"} → '
                     + (x.get('para') or x.get('destino_nome', '') or '(a escolher no app)') +
                     f' · {(x.get("assunto") or x.get("resumo_msg", ""))[:60]}' for x in l[-20:])


# ---------------- execução (chamada SÓ pelo servidor, quando a pessoa toca no botão) ----------------

def _reservar(rid, tipos):
    """Marca a pendência como "em andamento" (dois toques seguidos não enviam duas vezes)."""
    with _Trava():
        l = _ler(PEND)
        r = next((x for x in l if x.get('id') == rid), None)
        if not r or r.get('tipo') not in tipos:
            raise Erro('Não achei esse pedido.')
        if r['estado'] == 'enviado' or r['estado'] == 'feito':
            raise Erro('Isso já foi feito.')
        if r['estado'] == 'andamento':
            raise Erro('Já estou fazendo isso.')
        if r['estado'] not in ('pendente', 'aberto'):
            raise Erro('Esse pedido foi descartado. Peça de novo à Gota se quiser.')
        if time.time() - r.get('t', 0) > VALIDADE:
            raise Erro('Esse pedido é antigo demais. Peça de novo à Gota.')
        r['estado'] = 'andamento'
        _gravar(PEND, l)
    c = next((x for x in contas() if x['id'] == r['conta']), None)
    if not c:
        mudar(rid, estado='pendente')
        raise Erro('A conta de e-mail desse pedido foi removida.')
    if c.get('modo') != 'agir':
        mudar(rid, estado='pendente')
        raise Erro(f'A conta {c["email"]} está como "só ler". Libere no app da Gota › Recursos extras › E-mail '
                   '(ou use "Abrir no app de e-mail").')
    return r, c


def montar(r, c):
    msg = email.message.EmailMessage()
    msg['From'] = email.utils.formataddr((c.get('nome') or '', c['email']))
    msg['To'] = r['para']
    if r.get('cc'):
        msg['Cc'] = r['cc']
    msg['Subject'] = r['assunto']
    msg['Date'] = email.utils.formatdate(localtime=True)
    msg['Message-ID'] = email.utils.make_msgid(domain=c['email'].split('@')[1])
    if r.get('responde'):
        msg['In-Reply-To'] = r['responde']
        msg['References'] = r.get('referencias') or r['responde']
    msg.set_content(r['texto'])
    return msg


def _guarda_sozinho(c):
    if PROVEDORES.get(c['provedor'], {}).get('guarda_enviados'):
        return True
    h = c['smtp'][0].lower()
    return any(x in h for x in ('gmail', 'googlemail', 'outlook', 'office365', 'hotmail'))


def enviar(rid):
    r, c = _reservar(rid, ('email',))
    try:
        msg = montar(r, c)
        s = smtp(c)
        try:
            s.send_message(msg)
        finally:
            try: s.quit()
            except Exception: pass
    except Exception as ex:
        mudar(rid, estado='pendente')
        raise Erro(str(ex) if isinstance(ex, Erro) else f'O envio falhou: {str(ex)[:160]}')
    aviso = ''
    # Gmail e Outlook guardam sozinhos a cópia em Enviados; nos outros, guardamos nós (APPEND)
    if not _guarda_sozinho(c):
        try:
            m = imap(c)
            try:
                pasta = c.get('enviados') or especiais(m)['enviados']
                if not pasta:
                    raise Erro('sem pasta de Enviados')
                _ok(m.append(_q(pasta), '\\Seen', imaplib.Time2Internaldate(time.time()), msg.as_bytes()), 'a cópia em Enviados')
            finally:
                try: m.logout()
                except Exception: pass
        except Exception as ex:
            aviso = f' (Enviado, mas não consegui guardar a cópia em Enviados: {str(ex)[:100]})'
    mudar(rid, estado='enviado', enviado=time.time())
    return r, aviso


def executar_mover(rid):
    r, c = _reservar(rid, ('mover', 'lixeira'))
    try:
        m = imap(c)
        try:
            _ok(m.select(_q(r['pasta'])), 'a pasta')
            if 'MOVE' in m.capabilities:
                _ok(m.uid('MOVE', r['uid'], _q(r['destino'])), 'mover')
            else:
                _ok(m.uid('COPY', r['uid'], _q(r['destino'])), 'copiar')
                _ok(m.uid('STORE', r['uid'], '+FLAGS', '(\\Deleted)'), 'marcar')
                if 'UIDPLUS' in m.capabilities:
                    m.uid('EXPUNGE', r['uid'])
                else:
                    m.expunge()
        finally:
            try: m.logout()
            except Exception: pass
    except Exception as ex:
        mudar(rid, estado='pendente')
        raise Erro(str(ex) if isinstance(ex, Erro) else f'Não consegui mover: {str(ex)[:160]}')
    mudar(rid, estado='feito', feito=time.time())
    return r


def abrir_no_app(rid):
    """Botão "Abrir no app de e-mail": devolve a ação que o app executa (mailto já preenchido). Não envia nada."""
    with _Trava():
        l = _ler(PEND)
        r = next((x for x in l if x.get('id') == rid), None)
        if not r or r.get('tipo') not in ('email', 'email_app'):
            raise Erro('Não achei esse rascunho.')
        if r['estado'] == 'enviado':
            raise Erro('Esse e-mail já foi enviado pela Gota.')
        if r['estado'] not in ('pendente', 'aberto'):
            raise Erro('Esse rascunho foi descartado. Peça de novo à Gota se quiser.')
        if time.time() - r.get('t', 0) > VALIDADE:
            raise Erro('Esse rascunho é antigo demais. Peça de novo à Gota.')
        r['estado'] = 'aberto'
        r['aberto'] = time.time()
        _gravar(PEND, l)
    def so_end(x):   # "Fulano <a@b.com>" → "a@b.com" (o mailto: quer só os endereços)
        return ', '.join(e for _, e in email.utils.getaddresses([x or '']) if e)
    a = {'acao': 'email', 'para': so_end(r.get('para')), 'assunto': r.get('assunto', ''), 'texto': r.get('texto', '')}
    if r.get('cc'):
        a['cc'] = so_end(r['cc'])
    if r.get('pacote'):
        a['pacote'] = r['pacote']   # o mesmo app em que o e-mail chegou (se ele aceitar)
    return r, a


def marca_acao(a):
    """[[gota:{…}]] numa linha só e sem "]" solto (o app procura o fim em "}]]")."""
    return '[[gota:' + json.dumps(a, ensure_ascii=False).replace(']', '\\u005d') + ']]'


def descartar(rid):
    r = pegar(rid)
    if not r or r['estado'] not in ('pendente', 'aberto'):
        return None
    return mudar(r['id'], estado='descartado')


# ---------------- linha de comando (para as gotas) ----------------

def main(argv=None):
    ap = argparse.ArgumentParser(prog='email', description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    sp = ap.add_subparsers(dest='cmd')
    sp.add_parser('ajuda')
    sp.add_parser('contas')
    a = sp.add_parser('recebidos'); a.add_argument('--dias', type=int, default=3); a.add_argument('--max', type=int, default=30)
    for n in ('recentes', 'buscar'):
        a = sp.add_parser(n)
        if n == 'buscar':
            a.add_argument('termo', nargs='+')
        a.add_argument('--conta', default='')
        a.add_argument('--dias', type=int, default=3 if n == 'recentes' else None)
        a.add_argument('--max', type=int, default=20)
        if n == 'recentes':
            a.add_argument('--nao-lidos', action='store_true')
    a = sp.add_parser('ler'); a.add_argument('id')
    a = sp.add_parser('pastas'); a.add_argument('--conta', default='')
    a = sp.add_parser('mover'); a.add_argument('id'); a.add_argument('pasta', nargs='+')
    a = sp.add_parser('lixeira'); a.add_argument('id')
    a = sp.add_parser('preparar-resposta'); a.add_argument('id'); a.add_argument('--texto', required=True); a.add_argument('--todos', action='store_true')
    a.add_argument('--para', default='')
    a = sp.add_parser('preparar-novo')
    for k in ('--conta', '--para', '--assunto', '--texto'):
        a.add_argument(k, required=k == '--texto', default='')
    a.add_argument('--cc', default='')
    a = sp.add_parser('atualizar'); a.add_argument('id')
    for k in ('--texto', '--assunto', '--para', '--cc'):
        a.add_argument(k, default=None)
    sp.add_parser('pendentes')
    o = ap.parse_args(argv)
    gota = os.environ.get('GOTA_ID', '')
    mostrar = 'Preparado (NADA foi enviado/alterado). Termine sua mensagem com este bloco, exatamente igual (a pessoa decide no botão):\n\n'
    try:
        if o.cmd in (None, 'ajuda'):
            print(__doc__.split('Uso pelas gotas')[1].split(':', 1)[1].rstrip())
        elif o.cmd == 'contas':
            l = contas()
            st = R.status()
            nota = (f'\nPelo app de e-mail do celular (notificações): {_pl(st["total"], "e-mail guardado", "e-mails guardados")}'
                    + (f' de {", ".join(st["apps"])}' if st['apps'] else '') + '. Veja com email recebidos.')
            print(('\n'.join(f'{c["id"]} · {c["email"]} ({publico(c)["provedor_nome"]}) · '
                             + ('lê e prepara envios' if c.get('modo') == 'agir' else 'só ler') for c in l)
                   if l else 'Nenhuma conta conectada por senha de app.') + nota)
        elif o.cmd == 'recebidos':
            print(R.listar(max(1, min(o.dias, 30)), max(1, min(o.max, 100))))
        elif o.cmd == 'recentes':
            if not contas() and not o.conta:
                print(R.listar(max(1, min(o.dias, 30)), max(1, min(o.max, 100))))
            else:
                print(recentes(o.conta, max(1, min(o.dias, 60)), max(1, min(o.max, 50)), o.nao_lidos))
        elif o.cmd == 'buscar':
            if not contas() and not o.conta:
                print(R.buscar(' '.join(o.termo), o.dias, max(1, min(o.max, 50))))
            else:
                print(buscar(' '.join(o.termo), o.conta, o.dias, max(1, min(o.max, 50))))
        elif o.cmd == 'ler':
            print(ler(o.id))
        elif o.cmd == 'pastas':
            print(listar_pastas(o.conta))
        elif o.cmd in ('mover', 'lixeira'):
            print(mostrar + resumo(preparar_mover(o.id, ' '.join(o.pasta) if o.cmd == 'mover' else None, gota)))
        elif o.cmd == 'preparar-resposta':
            print(mostrar + resumo(preparar_resposta(o.id, o.texto, o.todos, gota, o.para)))
        elif o.cmd == 'preparar-novo':
            print(mostrar + resumo(preparar_novo(o.conta, o.para, o.assunto, o.texto, o.cc, gota)))
        elif o.cmd == 'atualizar':
            print(mostrar + resumo(atualizar(o.id, o.texto, o.assunto, o.para, o.cc)))
        elif o.cmd == 'pendentes':
            print(pendentes())
    except Erro as ex:
        print(f'Erro: {ex}')
        return 1
    return 0


if __name__ == '__main__':
    sys.exit(main())

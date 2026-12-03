#!/usr/bin/env python3
"""Integrações das gotas (servidores MCP).

- Catálogo: registro oficial do MCP (registry.modelcontextprotocol.io), com destaques verificados.
- Login: OAuth do próprio app (descoberta + registro dinâmico + PKCE), com retorno em http://127.0.0.1:PORTA/integracoes/retorno
  (o navegador do aparelho volta para o cérebro, que ouve em 127.0.0.1). As chaves ficam só no aparelho (integracoes.json, modo 600).
- As gotas não falam direto com o app: falam com o servidor da Gota (/mcp/<integração>/<gota>), que põe o login,
  renova o token e aplica a permissão da gota (não usa / só lê / lê e age).
- Comandos locais (npx, uvx, custom) passam pelo mcp-filtro.py, que aplica a mesma permissão.
"""
import base64, fcntl, hashlib, json, os, re, secrets, shlex, sys, threading, time, urllib.error, urllib.parse, urllib.request

PASTA = os.environ.get('GOTA_DIR') or os.path.expanduser('~/gota')
PORTA = int(os.environ.get('GOTA_PORTA') or 8766)
CODIGO = os.path.dirname(os.path.abspath(__file__))   # onde estão servidor.py, integracoes.py e mcp-filtro.py
ARQ = f'{PASTA}/integracoes.json'
DIR_MCP = f'{PASTA}/mcp'
REG = 'https://registry.modelcontextprotocol.io/v0/servers'
RETORNO = f'http://127.0.0.1:{PORTA}/integracoes/retorno'
BASE_LOCAL = f'http://127.0.0.1:{PORTA}/mcp'
UA = 'Gota/1.0'

# Destaques: servidores oficiais (domínio verificado pelo registro) que fazem sentido para o dia a dia
DESTAQUES = [
    ('com.notion/mcp', 'Notion', 'Páginas, bancos de dados e anotações'),
    ('com.stripe/mcp', 'Stripe', 'Clientes, pagamentos, assinaturas e links de pagamento'),
    ('com.canva.mcp/mcp', 'Canva', 'Criar e editar designs, buscar modelos'),
    ('com.zapier/mcp', 'Zapier', 'Ponte para milhares de apps via suas automações do Zapier'),
    ('com.make/mcp-server', 'Make', 'Rodar e gerenciar cenários do Make'),
    ('com.airtable/mcp', 'Airtable', 'Bases, tabelas e registros'),
    ('app.linear/linear', 'Linear', 'Tarefas e projetos'),
    ('com.monday/monday.com', 'monday.com', 'Quadros, itens e tarefas'),
    ('com.atlassian/atlassian-mcp-server', 'Jira e Confluence', 'Tarefas do Jira e páginas do Confluence'),
    ('com.typeform/typeform', 'Typeform', 'Formulários e respostas'),
    ('com.jotform/mcp', 'Jotform', 'Formulários e envios'),
    ('com.buffer/mcp', 'Buffer', 'Agendar posts nas redes sociais'),
    ('com.figma.mcp/mcp', 'Figma', 'Ler e trabalhar com arquivos de design'),
    ('com.wix/mcp', 'Wix', 'Sites, lojas e conteúdo do Wix'),
    ('com.webflow/mcp', 'Webflow', 'Sites e CMS do Webflow'),
    ('com.paypal.mcp/mcp', 'PayPal', 'Faturas, pedidos e transações'),
    ('com.paddle/mcp', 'Paddle', 'Produtos, preços e assinaturas'),
    ('com.pandadoc.mcp/mcp', 'PandaDoc', 'Propostas e contratos'),
    ('com.supabase/mcp', 'Supabase', 'Bancos de dados e projetos'),
    ('com.posthog/mcp', 'PostHog', 'Análise de produto e eventos'),
    ('com.ahrefs/mcp', 'Ahrefs', 'SEO: palavras-chave e backlinks'),
    ('com.apify/apify-mcp-server', 'Apify', 'Raspagem de sites e robôs prontos'),
    ('io.github.github/github-mcp-server', 'GitHub', 'Repositórios, issues e pull requests'),
    ('com.vercel/vercel-mcp', 'Vercel', 'Projetos e publicações'),
    ('net.todoist/mcp', 'Todoist', 'Tarefas e projetos'),
    ('com.basecamp/mcp', 'Basecamp', 'Projetos, tarefas e mensagens'),
    ('com.beehiiv/beehiiv', 'beehiiv', 'Newsletters, posts e assinantes'),
    ('com.bitly/mcp', 'Bitly', 'Encurtar links, QR codes e cliques'),
    ('com.heygen/hyperframes', 'HeyGen', 'Edição de vídeo com legendas e efeitos'),
    ('ai.fireflies/fireflies', 'Fireflies', 'Transcrições e resumos de reuniões'),
    ('ai.fathom.api/mcp', 'Fathom', 'Gravações e notas de reuniões'),
    ('com.chatfuel/chatfuel', 'Chatfuel', 'Robôs de atendimento no WhatsApp e Instagram'),
    ('com.ifttt/mcp', 'IFTTT', 'Automações com mais de 1.000 serviços'),
    ('com.amplitude/mcp-server', 'Amplitude', 'Análise de uso e eventos'),
    ('ai.exa/exa', 'Exa', 'Pesquisa na web para a IA'),
    ('com.gitlab/mcp', 'GitLab', 'Repositórios, issues e merge requests'),
    ('do.craft.mcp/server', 'Craft', 'Documentos e anotações do Craft'),
]

# Servidores OFICIAIS que ainda não estão no registro (endereço publicado pela própria empresa; login com o app dela)
DIRETOS = [
    ('mercadopago', 'Mercado Pago', 'Pagamentos, cobranças e relatórios', 'https://mcp.mercadopago.com/mcp', 'mercadopago.com'),
    ('mailchimp', 'Mailchimp', 'Campanhas de e-mail, listas e relatórios', 'https://mcp.mailchimp.com/mcp', 'mailchimp.com'),
    ('klaviyo', 'Klaviyo', 'E-mail e SMS marketing, perfis e campanhas', 'https://mcp.klaviyo.com/mcp', 'klaviyo.com'),
    ('semrush', 'Semrush', 'SEO, palavras-chave e concorrentes', 'https://mcp.semrush.com/v1/mcp', 'semrush.com'),
    ('similarweb', 'Similarweb', 'Tráfego e audiência de sites', 'https://mcp.similarweb.com/mcp', 'similarweb.com'),
    ('pipedrive', 'Pipedrive', 'Funil de vendas, negócios e contatos', 'https://mcp.pipedrive.com/mcp', 'pipedrive.com'),
    ('attio', 'Attio', 'CRM: contatos, empresas e negócios', 'https://mcp.attio.com/mcp', 'attio.com'),
    ('close', 'Close', 'CRM de vendas: leads e ligações', 'https://mcp.close.com/mcp', 'close.com'),
    ('intercom', 'Intercom', 'Atendimento: conversas e contatos', 'https://mcp.intercom.com/mcp', 'intercom.com'),
    ('clickup', 'ClickUp', 'Tarefas, listas e documentos', 'https://mcp.clickup.com/mcp', 'clickup.com'),
    ('miro', 'Miro', 'Quadros, diagramas e post-its', 'https://mcp.miro.com/', 'miro.com'),
    ('gamma', 'Gamma', 'Apresentações e páginas com IA', 'https://mcp.gamma.app/mcp', 'gamma.app'),
    ('dropbox', 'Dropbox', 'Arquivos e pastas', 'https://mcp.dropbox.com/mcp', 'dropbox.com'),
    ('wordpress', 'WordPress.com', 'Sites, posts e páginas', 'https://public-api.wordpress.com/wpcom/v2/mcp/v1', 'wordpress.com'),
    ('square', 'Square', 'Vendas, pagamentos e catálogo', 'https://mcp.squareup.com/mcp', 'squareup.com'),
    ('cal', 'Cal.com', 'Agendamentos e horários disponíveis', 'https://mcp.cal.com/mcp', 'cal.com'),
    ('granola', 'Granola', 'Notas de reuniões', 'https://mcp.granola.ai/mcp', 'granola.ai'),
    ('otter', 'Otter.ai', 'Transcrições de reuniões', 'https://mcp.otter.ai/mcp', 'otter.ai'),
    ('sentry', 'Sentry', 'Erros e falhas de apps e sites', 'https://mcp.sentry.dev/mcp', 'sentry.io'),
]
_DIR = {f'oficial/{a}': (b, c, d, e) for a, b, c, d, e in DIRETOS}

# Categorias da Loja (seções com "Ver tudo"), pelo nome mostrado; o que não estiver aqui cai em "Outros"
CATEGORIAS = ['Produtividade', 'Vendas e finanças', 'Marketing', 'Documentos e design', 'Comunicação e reuniões', 'Automação', 'Dev e dados', 'Outros']
_CAT = {
    'Produtividade': ('Airtable', 'Linear', 'monday.com', 'Jira e Confluence', 'Todoist', 'Basecamp', 'ClickUp', 'Miro', 'Cal.com'),
    'Vendas e finanças': ('Stripe', 'PayPal', 'Paddle', 'Mercado Pago', 'Square', 'Pipedrive', 'Attio', 'Close'),
    'Marketing': ('Mailchimp', 'Klaviyo', 'Semrush', 'Similarweb', 'Ahrefs', 'Buffer', 'beehiiv', 'Bitly', 'Typeform', 'Jotform'),
    'Documentos e design': ('Notion', 'Craft', 'PandaDoc', 'Gamma', 'Dropbox', 'Canva', 'Figma', 'HeyGen', 'WordPress.com', 'Wix', 'Webflow'),
    'Comunicação e reuniões': ('Intercom', 'Chatfuel', 'Fireflies', 'Fathom', 'Granola', 'Otter.ai'),
    'Automação': ('Zapier', 'Make', 'IFTTT'),
    'Dev e dados': ('GitHub', 'GitLab', 'Vercel', 'Supabase', 'Sentry', 'Apify', 'Exa', 'PostHog', 'Amplitude'),
}
_CAT_DE = {n.lower(): c for c, ns in _CAT.items() for n in ns}


def categoria(nome):
    return _CAT_DE.get(str(nome or '').strip().lower(), 'Outros')

LEITURA = re.compile(r'^(get|list|search|read|fetch|query|find|retrieve|describe|view|show|lookup|count|check|export|download|'
                     r'whoami|me|info|status|preview|analy[sz]e|summar)', re.I)

_trava = threading.Lock()
_cache_reg = {}       # chave -> (t, dados)
_oauth_pend = {}      # state -> dados do login em andamento
_ferr_cache = {}      # iid -> {nome: leitura?}


# ---------------- armazenamento ----------------

class _Trava:
    def __enter__(self):
        self.f = open(f'{PASTA}/.integracoes.lock', 'w'); fcntl.flock(self.f, fcntl.LOCK_EX); return self
    def __exit__(self, *a):
        fcntl.flock(self.f, fcntl.LOCK_UN); self.f.close()


def ler():
    try:
        return json.load(open(ARQ))
    except Exception:
        return []


def gravar(l):
    os.umask(0o077)
    json.dump(l, open(ARQ + '.novo', 'w'), ensure_ascii=False, indent=1)
    os.replace(ARQ + '.novo', ARQ)
    os.chmod(ARQ, 0o600)


def pegar(iid):
    return next((x for x in ler() if x['id'] == iid), None)


def mudar(iid, **k):
    with _Trava():
        l = ler()
        x = next((i for i in l if i['id'] == iid), None)
        if x:
            x.update(k)
            gravar(l)
        return x


# ---------------- registro (catálogo) ----------------

def _get(url, timeout=25, headers=None):
    rq = urllib.request.Request(url, headers=dict({'User-Agent': UA, 'Accept': 'application/json'}, **(headers or {})))
    return json.load(urllib.request.urlopen(rq, timeout=timeout))


def _reg_busca(q, limite=60):
    k = ('b', q.lower(), limite)
    c = _cache_reg.get(k)
    if c and time.time() - c[0] < 3600:
        return c[1]
    d = _get(REG + '?' + urllib.parse.urlencode({'search': q, 'limit': limite, 'version': 'latest'}))
    out = [x['server'] for x in d.get('servers', [])]
    _cache_reg[k] = (time.time(), out)
    return out


def reg_servidor(nome):
    if nome in _DIR:
        n, d, url, dom = _DIR[nome]
        return {'name': nome, 'title': n, 'description': d, 'remotes': [{'type': 'streamable-http', 'url': url}]}
    k = ('s', nome)
    c = _cache_reg.get(k)
    if c and time.time() - c[0] < 6 * 3600:
        return c[1]
    s = next((x for x in _reg_busca(nome, 30) if x['name'] == nome), None)
    if not s:
        try:   # endpoint direto (algumas versões do registro)
            d = _get(f'{REG}/{urllib.parse.quote(nome, safe="")}/versions/latest')
            s = d.get('server') or d
        except Exception:
            s = None
    if s:
        _cache_reg[k] = (time.time(), s)
    return s


def verificado(nome):
    if nome in _DIR:
        return _DIR[nome][3]
    """Namespaces do registro são verificados: com.notion/... = dono do domínio notion.com; io.github.x/... = usuário x do GitHub."""
    ns = nome.split('/')[0]
    if ns.startswith('io.github.'):
        return 'github.com/' + ns[len('io.github.'):]
    partes = ns.split('.')
    if len(partes) >= 2:
        return '.'.join(reversed(partes))
    return ''


GRANDES = ('googleapis.com', 'google.com', 'microsoft.com', 'github.com/github', 'github.com/getsentry', 'github.com/paypal',
           'github.com/zoom', 'cloudflare.com', 'atlassian.com', 'amazon.com', 'aws.amazon.com')


def _oficial(nome, titulo, descricao=''):
    """Selo só quando o domínio verificado é da própria marca do serviço (ex.: com.notion/mcp → notion.com).
    Um terceiro verificado (ex.: ai.smithery/notion) NÃO ganha selo: ele é quem opera o servidor, não o Notion."""
    if nome in _DIR:
        return _DIR[nome][3]
    v = verificado(nome)
    if not v:
        return ''
    if any(v == g or v.endswith('.' + g) for g in GRANDES):
        return v
    if v.startswith('github.com/'):
        return ''
    partes = [p for p in v.split('.') if p not in ('mcp', 'api', 'www', 'app', 'apps', 'server', 'hq')]
    marca = partes[-2] if len(partes) >= 2 else partes[0]
    texto = (titulo + ' ' + descricao + ' ' + nome.split('/')[-1]).lower().replace(' ', '').replace('-', '')
    return v if marca.replace('-', '') in texto else ''


def _remoto_bom(s):
    for r in s.get('remotes') or []:
        if r.get('type') == 'streamable-http':
            return r
    return None


def _pacote_bom(s):
    for p in s.get('packages') or []:
        if (p.get('registryType') == 'npm' and _tem('npx')) or (p.get('registryType') == 'pypi' and _tem('uvx')):
            return p
    return None


def _tem(cmd):
    return any(os.access(os.path.join(d, cmd), os.X_OK) for d in os.environ.get('PATH', '/usr/bin').split(':'))


def suporte(s):
    if _remoto_bom(s) or _pacote_bom(s):
        return True, ''
    if s.get('remotes'):
        return False, 'Usa um tipo de conexão antigo (SSE) que ainda não suportamos'
    tipos = {p.get('registryType') for p in s.get('packages') or []}
    if 'npm' in tipos:
        return False, 'Precisa do Node.js: peça a uma gota do Claude ou do Codex "instale o nodejs e o npm" e tente de novo'
    if 'pypi' in tipos:
        return False, 'Precisa do uvx: peça a uma gota do Claude ou do Codex "instale o uv (uvx)" e tente de novo'
    if 'oci' in tipos:
        return False, 'Precisa de Docker, que não roda no celular'
    return False, 'Sem forma de conexão suportada'


def _item(s, conectadas=()):
    ok, motivo = suporte(s)
    return {'registro': s['name'], 'nome': s.get('title') or s['name'].split('/')[-1],
            'descricao': (s.get('description') or '')[:200], 'verificado': _oficial(s['name'], s.get('title') or '', s.get('description') or ''),
            'suportado': ok, 'motivo': motivo, 'conectada': s['name'] in conectadas, 'icone': tem_icone(s['name'])}


def _marca(v):
    partes = [p for p in v.split('.') if p not in ('mcp', 'api', 'www', 'app', 'apps', 'server', 'hq')]
    return (partes[-2] if len(partes) >= 2 else partes[0]).replace('-', '')


def buscar(q):
    q = (q or '').strip()
    if not q:
        return []
    conect = {x.get('registro') for x in ler()}
    qn = re.sub(r'[^a-z0-9]', '', q.lower())
    itens = []
    achados = _reg_busca(q)
    palavras = [w for w in re.split(r'\s+', q.lower()) if len(w) > 1]
    if not achados and len(palavras) > 1:   # o registro busca pelo nome; com várias palavras, busca cada uma e filtra
        vistos = {}
        for w in palavras:
            for s in _reg_busca(w, 100):
                vistos[s['name']] = s
        achados = [s for s in vistos.values() if all(w in (s['name'] + ' ' + (s.get('title') or '') + ' '
                                                          + (s.get('description') or '')).lower() for w in palavras)]
        qn = re.sub(r'[^a-z0-9]', '', palavras[0])
    qq = q.lower()
    # os destaques (registro + oficiais diretos) também respondem pelo nome e pela descrição em português
    fixos = [n for n, t, d in DESTAQUES if qq in (t + ' ' + d + ' ' + n).lower()] + \
            [k for k, v in _DIR.items() if qq in (v[0] + ' ' + v[1] + ' ' + k).lower()]
    vistos = set()
    for s in [x for x in (reg_servidor(k) for k in fixos) if x] + list(achados):
        if s['name'] in vistos:
            continue
        vistos.add(s['name'])
        i = _item(s, conect)
        if s['name'] in fixos:
            i['verificado'] = verificado(s['name'])
            nd = next(((t, d) for n, t, d in DESTAQUES if n == s['name']), None)
            if nd:
                i['nome'], i['descricao'] = nd
            itens.append(i)
            continue
        v = verificado(s['name'])
        # na busca, "oficial" = o domínio verificado é da marca procurada (notion.com para "notion"), ou um gigante conhecido
        if v and not v.startswith('github.com/') and qn and qn == _marca(v):
            i['verificado'] = v
        elif i['verificado'] and qn and _marca(i['verificado']) != qn and not any(i['verificado'].endswith(g) for g in GRANDES):
            i['verificado'] = ''
        itens.append(i)
    itens = [i for i in itens if i['verificado']]   # só servidores oficiais das próprias empresas
    # os do Google Cloud (googleapis) exigem um projeto próprio no Google Cloud: não dá para o usuário comum conectar
    itens = [i for i in itens if not str(i.get('registro', '')).startswith('com.googleapis.')]
    itens.sort(key=lambda i: not i['suportado'])   # estável: destaques continuam na frente
    for i in itens:
        i['categoria'] = categoria(i['nome'])
    return itens[:60]


def destaques():
    conect = {x.get('registro') for x in ler()}
    return [{'registro': f'oficial/{a}', 'nome': b, 'descricao': c, 'verificado': e, 'conectada': f'oficial/{a}' in conect,
             'categoria': categoria(b)} for a, b, c, d, e in DIRETOS] + [{'registro': n, 'nome': t, 'descricao': d, 'verificado': verificado(n), 'conectada': n in conect,
             'icone': tem_icone(n), 'categoria': categoria(t)} for n, t, d in DESTAQUES]


def _campos(s):
    """Campos que a pessoa precisa preencher (cabeçalhos com chave, variáveis da URL, variáveis de ambiente do pacote)."""
    out = []
    r = _remoto_bom(s)
    if r:
        for h in r.get('headers') or []:
            out.append({'chave': 'h:' + h['name'], 'rotulo': h['name'] if h['name'] != 'Authorization' else 'Chave de acesso (API key)',
                        'descricao': h.get('description') or '', 'segredo': bool(h.get('isSecret', True)),
                        'obrigatorio': bool(h.get('isRequired', False)), 'modelo': h.get('value') or ''})
        for k, v in (r.get('variables') or {}).items():
            out.append({'chave': 'u:' + k, 'rotulo': k, 'descricao': v.get('description') or '', 'segredo': bool(v.get('isSecret')),
                        'obrigatorio': bool(v.get('isRequired', True)), 'modelo': v.get('default') or ''})
        return out
    p = _pacote_bom(s)
    for e in (p or {}).get('environmentVariables') or []:
        out.append({'chave': 'e:' + e['name'], 'rotulo': e['name'], 'descricao': e.get('description') or '',
                    'segredo': bool(e.get('isSecret')), 'obrigatorio': bool(e.get('isRequired')), 'modelo': e.get('default') or ''})
    return out


_DICA_TOKEN = {
    'io.github.github/github-mcp-server': {
        'rotulo': 'Token do GitHub',
        'descricao': 'O GitHub não tem login direto para apps como a Gota. Crie um token em '
                     'https://github.com/settings/personal-access-tokens/new (escolha os repositórios e as permissões) e cole aqui.'},
}


def detalhe(registro):
    s = reg_servidor(registro)
    if not s:
        raise ValueError('não achei esse servidor no catálogo')
    it = _item(s)
    nome_dest = next((t for n, t, d in DESTAQUES if n == registro), None) or (_DIR[registro][0] if registro in _DIR else None)
    if nome_dest:
        it['nome'] = nome_dest
    campos = _campos(s)
    r = _remoto_bom(s)
    login = 'chave' if any(c['obrigatorio'] and c['segredo'] for c in campos) else ('oauth' if r else 'nenhum')
    if r and login == 'oauth':
        try:
            t, www = _sondar(r['url'])
            login = 'oauth' if t == 'oauth' else ('chave' if campos else 'nenhum')
            if t == 'oauth' and not _meta_auth(r['url'], www)[0].get('registration_endpoint'):
                # o app não deixa a Gota se registrar sozinha para o login: só entra com um token do próprio app
                seg = [c for c in campos if c['segredo']]
                if seg:
                    login = 'chave'
                    campos = [dict(c, obrigatorio=True, **_DICA_TOKEN.get(registro, {})) if c['segredo'] else c for c in campos]
                else:
                    it['suportado'] = False
                    it['motivo'] = 'Esse app ainda não libera o login para apps como a Gota.'
        except Exception:
            pass
    if login == 'oauth':
        # entra pelo login no navegador: não mostrar campos opcionais de chave (ex.: "Authorization" do GitHub/monday)
        campos = [c for c in campos if c['obrigatorio'] and not c['segredo']]
    return dict(it, campos=[{k: c[k] for k in ('chave', 'rotulo', 'descricao', 'segredo', 'obrigatorio')} for c in campos], login=login)


# ---------------- OAuth (MCP authorization) ----------------

def _post_json(url, corpo, headers=None, timeout=30, form=False):
    dados = urllib.parse.urlencode(corpo).encode() if form else json.dumps(corpo).encode()
    h = {'User-Agent': UA, 'Accept': 'application/json',
         'Content-Type': 'application/x-www-form-urlencoded' if form else 'application/json'}
    h.update(headers or {})
    return json.load(urllib.request.urlopen(urllib.request.Request(url, dados, h), timeout=timeout))


def _init_msg():
    return json.dumps({'jsonrpc': '2.0', 'id': 1, 'method': 'initialize',
                       'params': {'protocolVersion': '2025-06-18', 'capabilities': {}, 'clientInfo': {'name': 'gota', 'version': '1.0'}}}).encode()


def _sondar(url, headers=None):
    """('oauth', www-authenticate) | ('aberto', None) | ('erro', código)"""
    h = {'User-Agent': UA, 'Content-Type': 'application/json', 'Accept': 'application/json, text/event-stream'}
    h.update(headers or {})
    try:
        r = urllib.request.urlopen(urllib.request.Request(url, _init_msg(), h), timeout=25)
        r.close()
        return 'aberto', None
    except urllib.error.HTTPError as e:
        if e.code == 401:
            return 'oauth', e.headers.get('WWW-Authenticate') or ''
        return 'erro', e.code


def _meta_auth(url, www):
    """Descobre o servidor de autorização (RFC 9728 + RFC 8414), com as alternativas da especificação antiga."""
    u = urllib.parse.urlparse(url)
    origem = f'{u.scheme}://{u.netloc}'
    prm, escopo = None, ''
    m = re.search(r'resource_metadata="([^"]+)"', www or '')
    ms = re.search(r'scope="([^"]*)"', www or '')
    if ms:
        escopo = ms.group(1)
    cands = ([m.group(1)] if m else []) + [f'{origem}/.well-known/oauth-protected-resource{u.path.rstrip("/")}',
                                            f'{origem}/.well-known/oauth-protected-resource']
    for c in cands:
        try:
            prm = _get(c, 15); break
        except Exception:
            continue
    as_ = ((prm or {}).get('authorization_servers') or [origem])[0].rstrip('/')
    if not escopo and prm and prm.get('scopes_supported'):
        escopo = ' '.join(prm['scopes_supported'])
    a = urllib.parse.urlparse(as_)
    ao = f'{a.scheme}://{a.netloc}'
    meta = None
    for c in ([f'{ao}/.well-known/oauth-authorization-server{a.path}', f'{ao}/.well-known/openid-configuration{a.path}',
               f'{as_}/.well-known/openid-configuration'] if a.path not in ('', '/') else
              [f'{ao}/.well-known/oauth-authorization-server', f'{ao}/.well-known/openid-configuration']):
        try:
            meta = _get(c, 15); break
        except Exception:
            continue
    if not meta:
        meta = {'authorization_endpoint': ao + '/authorize', 'token_endpoint': ao + '/token', 'registration_endpoint': ao + '/register'}
    recurso = (prm or {}).get('resource') or url
    return meta, escopo, recurso


def iniciar_oauth(iid):
    x = pegar(iid)
    url = x['url']
    tipo, www = _sondar(url)
    if tipo != 'oauth':
        raise RuntimeError('esse servidor não pediu login')
    meta, escopo, recurso = _meta_auth(url, www)
    cli = (x.get('oauth') or {}).get('cliente')
    if not cli or cli.get('as') != meta['token_endpoint']:
        if not meta.get('registration_endpoint'):
            raise RuntimeError('o servidor não aceita registro automático de apps; use uma chave de acesso (personalizada)')
        reg = _post_json(meta['registration_endpoint'], {
            'client_name': 'Gota', 'redirect_uris': [RETORNO], 'grant_types': ['authorization_code', 'refresh_token'],
            'response_types': ['code'], 'token_endpoint_auth_method': 'none', **({'scope': escopo} if escopo else {})})
        cli = {'id': reg['client_id'], 'segredo': reg.get('client_secret', ''), 'as': meta['token_endpoint']}
    verif = secrets.token_urlsafe(48)
    desafio = base64.urlsafe_b64encode(hashlib.sha256(verif.encode()).digest()).rstrip(b'=').decode()
    state = secrets.token_urlsafe(24)
    q = {'response_type': 'code', 'client_id': cli['id'], 'redirect_uri': RETORNO, 'state': state,
         'code_challenge': desafio, 'code_challenge_method': 'S256', 'resource': recurso}
    if escopo:
        q['scope'] = escopo
    _oauth_pend[state] = {'iid': iid, 'verif': verif, 'cli': cli, 'token_ep': meta['token_endpoint'], 'recurso': recurso,
                          'escopo': escopo, 't': time.time()}
    mudar(iid, estado='login', erro='', oauth=dict(x.get('oauth') or {}, cliente=cli, token_ep=meta['token_endpoint'],
                                                    recurso=recurso, escopo=escopo))
    sep = '&' if '?' in meta['authorization_endpoint'] else '?'
    return meta['authorization_endpoint'] + sep + urllib.parse.urlencode(q)


def retorno_oauth(qs):
    """Chamado pelo navegador em /integracoes/retorno. Devolve (ok, nome, mensagem)."""
    q = {k: v[0] for k, v in urllib.parse.parse_qs(qs).items()}
    p = _oauth_pend.pop(q.get('state', ''), None)
    if not p or time.time() - p['t'] > 1800:
        return False, '', 'Esse login expirou. Volte ao app e toque em Conectar de novo.'
    x = pegar(p['iid'])
    if q.get('error'):
        mudar(p['iid'], estado='erro', erro=f'login recusado: {q.get("error_description") or q["error"]}'[:200])
        return False, x['nome'], 'O login foi cancelado ou recusado.'
    corpo = {'grant_type': 'authorization_code', 'code': q.get('code', ''), 'redirect_uri': RETORNO,
             'client_id': p['cli']['id'], 'code_verifier': p['verif'], 'resource': p['recurso']}
    if p['cli'].get('segredo'):
        corpo['client_secret'] = p['cli']['segredo']
    try:
        t = _post_json(p['token_ep'], corpo, form=True)
    except urllib.error.HTTPError as e:
        msg = e.read()[:200].decode(errors='ignore')
        mudar(p['iid'], estado='erro', erro=f'falha ao trocar o código ({e.code}): {msg}')
        return False, x['nome'], 'Não consegui concluir o login.'
    _guardar_token(p['iid'], t)
    threading.Thread(target=testar, args=(p['iid'],), daemon=True).start()
    return True, x['nome'], 'Conectado!'


def _guardar_token(iid, t):
    x = pegar(iid)
    o = dict(x.get('oauth') or {})
    o['acesso'] = t['access_token']
    if t.get('refresh_token'):
        o['renovar'] = t['refresh_token']
    o['expira'] = time.time() + int(t.get('expires_in') or 3600 * 24 * 30) - 60
    mudar(iid, oauth=o, estado='conectada', erro='')


def _renovar(iid):
    x = pegar(iid)
    o = x.get('oauth') or {}
    if not o.get('renovar'):
        return False
    corpo = {'grant_type': 'refresh_token', 'refresh_token': o['renovar'], 'client_id': o['cliente']['id'], 'resource': o.get('recurso', '')}
    if o['cliente'].get('segredo'):
        corpo['client_secret'] = o['cliente']['segredo']
    try:
        _guardar_token(iid, _post_json(o['token_ep'], corpo, form=True))
        return True
    except Exception as ex:
        mudar(iid, estado='login', erro=f'o login venceu; toque em Entrar de novo ({str(ex)[:80]})')
        return False


def cabecalhos_remotos(iid, forcar_renovar=False):
    with _trava:
        x = pegar(iid)
        h = dict(x.get('cabecalhos') or {})
        o = x.get('oauth') or {}
        if o.get('acesso'):
            if forcar_renovar or o.get('expira', 0) < time.time():
                if _renovar(iid):
                    o = pegar(iid)['oauth']
            h['Authorization'] = 'Bearer ' + o['acesso']
        return h


# ---------------- conectar / remover / permissões ----------------

def _novo_id(nome):
    base = re.sub(r'[^a-z0-9]+', '-', nome.lower()).strip('-')[:24] or 'app'
    ids = {x['id'] for x in ler()}
    i, n = base, 2
    while i in ids:
        i = f'{base}-{n}'; n += 1
    return i


def _salvar_nova(x):
    with _Trava():
        l = ler()
        if x.get('registro'):   # tentativa nova do mesmo app substitui a que ficou pela metade (erro/login)
            l = [y for y in l if not (y.get('registro') == x['registro'] and y.get('estado') != 'conectada')]
        l.append(x); gravar(l)


def conectar(registro=None, valores=None, gotas=None, custom=None):
    valores = {k: v.strip() for k, v in (valores or {}).items() if isinstance(v, str)}
    gotas = {k: v for k, v in (gotas or {}).items() if v in ('ler', 'agir')}
    x = {'gotas': gotas, 'criada': time.time(), 'estado': 'conectada', 'erro': '', 'cabecalhos': {}, 'env': {}}
    if custom:
        nome = (custom.get('nome') or '').strip()[:40]
        if not nome:
            raise ValueError('dê um nome para a integração')
        x.update(id=_novo_id(nome), nome=nome, descricao='Personalizada', origem='custom', registro='', verificado='')
        if (custom.get('url') or '').strip():
            url = custom['url'].strip()
            if not re.match(r'https?://', url):
                raise ValueError('o endereço precisa começar com https://')
            x.update(tipo='url', url=url)
            if (custom.get('cabecalho_valor') or '').strip():
                hn = (custom.get('cabecalho_nome') or 'Authorization').strip()
                hv = custom['cabecalho_valor'].strip()
                if hn.lower() == 'authorization' and not re.match(r'(Bearer|Basic|Token)\s', hv, re.I):
                    hv = 'Bearer ' + hv
                x['cabecalhos'] = {hn: hv}
        elif (custom.get('comando') or '').strip():
            cmd = shlex.split(custom['comando'].strip())
            x.update(tipo='comando', comando=cmd[0], args=cmd[1:])
            for linha in str(custom.get('env') or '').splitlines():
                if '=' in linha:
                    k, v = linha.split('=', 1)
                    if k.strip():
                        x['env'][k.strip()] = v.strip()
        else:
            raise ValueError('informe o endereço (URL) ou o comando')
    else:
        s = reg_servidor(registro or '')
        if not s:
            raise ValueError('não achei esse servidor no catálogo')
        ok, motivo = suporte(s)
        if not ok:
            raise ValueError(motivo)
        it = _item(s)
        nome = next((t for n, t, d in DESTAQUES if n == registro), None) or (_DIR[registro][0] if registro in _DIR else None) or it['nome']
        x.update(id=_novo_id(nome), nome=nome, descricao=it['descricao'] or nome, origem='catalogo', registro=registro,
                 verificado=it['verificado'])
        campos = _campos(s)
        faltam = [c['rotulo'] for c in campos if c['obrigatorio'] and not valores.get(c['chave'])]
        if faltam:
            raise ValueError('preencha: ' + ', '.join(faltam))
        r = _remoto_bom(s)
        if r:
            url = r['url']
            for c in campos:
                if c['chave'].startswith('u:'):
                    url = url.replace('{' + c['chave'][2:] + '}', valores.get(c['chave']) or c['modelo'])
                elif c['chave'].startswith('h:') and valores.get(c['chave']):
                    v = valores[c['chave']]
                    mod = c.get('modelo') or ''
                    if '{' in mod:
                        v = re.sub(r'\{[^}]+\}', v, mod, count=1)
                    elif c['chave'] == 'h:Authorization' and not re.match(r'(Bearer|Basic|Token)\s', v, re.I):
                        v = 'Bearer ' + v
                    x['cabecalhos'][c['chave'][2:]] = v
            x.update(tipo='url', url=url)
        else:
            p = _pacote_bom(s)
            ident = p['identifier'] + (f'@{p["version"]}' if p.get('version') and p['registryType'] == 'npm' else '')
            x.update(tipo='comando', comando='npx' if p['registryType'] == 'npm' else 'uvx',
                     args=(['-y', ident] if p['registryType'] == 'npm' else [ident]) +
                          [a.get('value') or a.get('default') or '' for a in p.get('packageArguments') or [] if a.get('value') or a.get('default')])
            for c in campos:
                if valores.get(c['chave']) or c['modelo']:
                    x['env'][c['chave'][2:]] = valores.get(c['chave']) or c['modelo']
    _salvar_nova(x)
    out = {'id': x['id'], 'estado': 'conectada'}
    if x['tipo'] == 'url':
        try:
            tipo, info = _sondar(x['url'], x['cabecalhos'])
        except Exception as ex:
            tipo, info = 'erro', str(ex)[:120]
        if tipo == 'oauth' and not x['cabecalhos']:
            try:
                out = {'id': x['id'], 'estado': 'login', 'abrir': iniciar_oauth(x['id'])}
            except Exception as ex:
                mudar(x['id'], estado='erro', erro=str(ex)[:200])
                out = {'id': x['id'], 'estado': 'erro', 'erro': str(ex)[:200]}
        elif tipo == 'oauth':
            mudar(x['id'], estado='erro', erro='a chave foi recusada pelo servidor')
            out = {'id': x['id'], 'estado': 'erro', 'erro': 'a chave foi recusada pelo servidor'}
        elif tipo == 'erro':
            mudar(x['id'], estado='erro', erro=f'o servidor respondeu com erro ({info})')
            out = {'id': x['id'], 'estado': 'erro', 'erro': f'o servidor respondeu com erro ({info})'}
    if out['estado'] == 'conectada':
        threading.Thread(target=testar, args=(x['id'],), daemon=True).start()
    escrever_configs()
    return out


def relogar(iid):
    return iniciar_oauth(iid)


def remover(iid):
    with _Trava():
        gravar([x for x in ler() if x['id'] != iid])
    _ferr_cache.pop(iid, None)
    escrever_configs()
    return True


def permissao(iid, gota, modo):
    x = pegar(iid)
    if not x:
        raise ValueError('integração não encontrada')
    g = dict(x.get('gotas') or {})
    if modo in ('ler', 'agir'):
        g[gota] = modo
    else:
        g.pop(gota, None)
    mudar(iid, gotas=g)
    escrever_configs()
    return True


def modo_de(x, gota):
    return (x.get('gotas') or {}).get(gota)


def publico(x):
    return {'id': x['id'], 'nome': x['nome'], 'descricao': x.get('descricao', ''), 'verificado': x.get('verificado', ''),
            'origem': x.get('origem', ''), 'tipo': x.get('tipo', ''), 'estado': x.get('estado', ''), 'erro': x.get('erro', ''),
            'ferramentas': x.get('n_ferramentas', 0), 'gotas': x.get('gotas') or {},
            'registro': x.get('registro', ''), 'icone': os.path.exists(_arq_icone(x.get('registro') or 'custom:' + x['id'])),
            'resumo': x.get('url') or ' '.join([x.get('comando', '')] + list(x.get('args') or []))[:120]}


def listar():
    return [publico(x) for x in ler()]


# ---------------- configuração das gotas ----------------

def _token_hook():
    return open(f'{PASTA}/token-hook').read().strip()


def nome_mcp(x):
    return 'gota_' + re.sub(r'[^a-zA-Z0-9_]', '_', x['id'])


def config_claude(gota):
    """Arquivo para --mcp-config de uma gota Claude."""
    serv = {}
    for x in ler():
        if not modo_de(x, gota) or x.get('estado') != 'conectada':   # pela metade (login não terminado) não entra
            continue
        if x['tipo'] == 'url':
            serv[nome_mcp(x)] = {'type': 'http', 'url': f'{BASE_LOCAL}/{x["id"]}/{gota}',
                                 'headers': {'Authorization': 'Bearer ' + _token_hook()}}
        else:
            serv[nome_mcp(x)] = {'type': 'stdio', 'command': sys.executable,
                                 'args': [f'{CODIGO}/mcp-filtro.py', x['id'], gota], 'env': {}}
    return {'mcpServers': serv}


def args_codex(gota):
    out = []
    for x in ler():
        if not modo_de(x, gota) or x.get('estado') != 'conectada':
            continue
        n = nome_mcp(x)
        if x['tipo'] == 'url':
            out += ['-c', f'mcp_servers.{n}.url="{BASE_LOCAL}/{x["id"]}/{gota}"',
                    '-c', f'mcp_servers.{n}.bearer_token_env_var="GOTA_MCP_TOKEN"']
        else:
            out += ['-c', f'mcp_servers.{n}.command="{sys.executable}"',
                    '-c', f'mcp_servers.{n}.args=["{CODIGO}/mcp-filtro.py", "{x["id"]}", "{gota}"]']
    return out


def arquivo_claude(gota):
    os.makedirs(DIR_MCP, exist_ok=True)
    cam = f'{DIR_MCP}/{re.sub(r"[^a-z0-9_-]", "", gota) or "x"}.json'
    os.umask(0o077)
    json.dump(config_claude(gota), open(cam + '.novo', 'w'), indent=1)
    os.replace(cam + '.novo', cam)
    return cam


def escrever_configs():
    try:
        ids = {g for x in ler() for g in (x.get('gotas') or {})}
        ids |= {f[:-5] for f in os.listdir(DIR_MCP) if f.endswith('.json')} if os.path.isdir(DIR_MCP) else set()
        for g in ids:
            arquivo_claude(g)
    except Exception:
        pass


# ---------------- filtro de permissão (ler × agir) ----------------

def eh_leitura(t):
    a = t.get('annotations') or {}
    if 'readOnlyHint' in a:
        return bool(a['readOnlyHint'])
    if a.get('destructiveHint'):
        return False
    return bool(LEITURA.match(t.get('name', '')))


def filtrar_msg(iid, gota, msg):
    """Aplica a permissão numa mensagem que VEM do servidor MCP (tools/list). Devolve a mensagem (talvez alterada)."""
    def um(m):
        if isinstance(m, dict) and isinstance(m.get('result'), dict) and isinstance(m['result'].get('tools'), list):
            tools = m['result']['tools']
            c = _ferr_cache.setdefault(iid, {})
            for t in tools:
                c[t.get('name')] = eh_leitura(t)
            if modo_de(pegar(iid) or {}, gota) == 'ler':
                m['result']['tools'] = [t for t in tools if eh_leitura(t)]
        return m
    return [um(m) for m in msg] if isinstance(msg, list) else um(msg)


def bloqueio(iid, gota, msg):
    """Para mensagens que VÃO para o servidor MCP: devolve lista de respostas de erro para chamadas proibidas (ou [])."""
    x = pegar(iid) or {}
    modo = modo_de(x, gota)
    erros = []
    for m in (msg if isinstance(msg, list) else [msg]):
        if not isinstance(m, dict) or m.get('method') != 'tools/call':
            continue
        nome = (m.get('params') or {}).get('name', '')
        if modo == 'agir':
            continue
        leit = _ferr_cache.get(iid, {}).get(nome)
        if leit is None:
            leit = bool(LEITURA.match(nome))
        if not modo or not leit:
            erros.append({'jsonrpc': '2.0', 'id': m.get('id'), 'error': {'code': -32001, 'message':
                          f'Bloqueado: esta gota só tem permissão de LEITURA em {x.get("nome", iid)}. Para agir, a pessoa precisa '
                          'liberar "Lê e age" para esta gota no app da Gota › Integrações.'}})
    return erros


# ---------------- teste (lista as ferramentas) ----------------

def _rpc_remoto(x, corpo, sessao=None):
    h = {'User-Agent': UA, 'Content-Type': 'application/json', 'Accept': 'application/json, text/event-stream',
         'MCP-Protocol-Version': '2025-06-18'}
    h.update(cabecalhos_remotos(x['id']))
    if sessao:
        h['Mcp-Session-Id'] = sessao
    r = urllib.request.urlopen(urllib.request.Request(x['url'], json.dumps(corpo).encode(), h), timeout=60)
    sid = r.headers.get('Mcp-Session-Id') or sessao
    ct = r.headers.get('Content-Type') or ''
    if r.status == 202:
        return None, sid
    if 'text/event-stream' in ct:
        for linha in r:
            linha = linha.decode(errors='ignore').strip()
            if linha.startswith('data:'):
                try:
                    m = json.loads(linha[5:].strip())
                except Exception:
                    continue
                if m.get('id') == corpo.get('id'):
                    r.close()
                    return m, sid
        return None, sid
    return json.load(r), sid


def _rpc_comando(x, msgs):
    import subprocess
    env = dict(os.environ, **(x.get('env') or {}))
    entrada = ''.join(json.dumps(m) + '\n' for m in msgs)
    p = subprocess.run([x['comando']] + list(x.get('args') or []), input=entrada, capture_output=True, text=True, timeout=180, env=env)
    out = []
    for l in p.stdout.splitlines():
        try:
            out.append(json.loads(l))
        except Exception:
            pass
    if not out:
        raise RuntimeError((p.stderr or 'o comando não respondeu')[-200:])
    return out


def testar(iid):
    x = pegar(iid)
    if not x:
        return {'ok': False, 'erro': 'não encontrada', 'ferramentas': []}
    ini = {'jsonrpc': '2.0', 'id': 1, 'method': 'initialize',
           'params': {'protocolVersion': '2025-06-18', 'capabilities': {}, 'clientInfo': {'name': 'gota', 'version': '1.0'}}}
    lst = {'jsonrpc': '2.0', 'id': 2, 'method': 'tools/list', 'params': {}}
    try:
        if x['tipo'] == 'url':
            try:
                _, sid = _rpc_remoto(x, ini)
            except urllib.error.HTTPError as e:
                if e.code != 401 or not _renovar(iid):
                    raise
                x = pegar(iid)
                _, sid = _rpc_remoto(x, ini)
            try:
                _rpc_remoto(x, {'jsonrpc': '2.0', 'method': 'notifications/initialized'}, sid)
            except Exception:
                pass
            m, _ = _rpc_remoto(x, lst, sid)
        else:
            res = _rpc_comando(x, [ini, {'jsonrpc': '2.0', 'method': 'notifications/initialized'}, lst])
            m = next((r for r in res if r.get('id') == 2), None)
        tools = ((m or {}).get('result') or {}).get('tools') or []
        if m and m.get('error'):
            raise RuntimeError(m['error'].get('message', 'erro'))
        _ferr_cache[iid] = {t.get('name'): eh_leitura(t) for t in tools}
        mudar(iid, estado='conectada', erro='', n_ferramentas=len(tools),
              ferramentas=[{'nome': t.get('name'), 'leitura': eh_leitura(t)} for t in tools][:300])
        return {'ok': True, 'erro': '', 'ferramentas': [t.get('name') + ('' if eh_leitura(t) else ' ✎') for t in tools]}
    except urllib.error.HTTPError as e:
        est = 'login' if e.code == 401 else 'erro'
        msg = 'o login venceu; toque em Entrar de novo' if e.code == 401 else f'erro {e.code} do servidor'
        mudar(iid, estado=est, erro=msg)
        return {'ok': False, 'erro': msg, 'ferramentas': []}
    except Exception as ex:
        mudar(iid, estado='erro', erro=str(ex)[:200])
        return {'ok': False, 'erro': str(ex)[:200], 'ferramentas': []}


# ---------------- logotipos dos apps ----------------
# URL do ícone: 1) campo "icons" do registro MCP; 2) domínio do app (apple-touch-icon, <link rel=icon> da home, favicon.ico);
# 3) personalizadas: domínio da URL. Baixa uma vez, converte para PNG de 96 px (se houver Pillow) e guarda em icones/.

DIR_ICONES = f'{PASTA}/icones'
UA_NAV = 'Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Mobile Safari/537.36'
LIMITE_ICONE = 300 * 1024
_TIPOS_ICONE = ('image/png', 'image/jpeg', 'image/jpg', 'image/webp', 'image/x-icon', 'image/vnd.microsoft.icon', 'image/svg+xml',
                'image/ico', 'application/octet-stream')
_trava_icone = {}
_trava_icones = threading.Lock()

try:
    from PIL import Image as _PIL
except Exception:
    _PIL = None
try:
    import cairosvg as _cairosvg
except Exception:
    _cairosvg = None


def _chave_icone(registro='', iid=''):
    """Chave do cache: o registro (catálogo) ou 'custom:<id>' para as personalizadas."""
    if registro:
        return registro
    x = pegar(iid) if iid else None
    if not x:
        return ''
    return x.get('registro') or ('custom:' + x['id'])


def _arq_icone(chave):
    return f'{DIR_ICONES}/{hashlib.sha1(chave.encode()).hexdigest()[:20]}.png'


def tem_icone(registro='', iid=''):
    c = _chave_icone(registro, iid)
    return bool(c) and os.path.exists(_arq_icone(c))


def _baixar(url, timeout=8, cortar=False):
    """(bytes, content-type, url final) — no máximo LIMITE_ICONE (cortar=True: só lê o começo, para o HTML da home)."""
    rq = urllib.request.Request(url, headers={'User-Agent': UA_NAV, 'Accept': 'image/avif,image/webp,image/png,image/*,text/html;q=0.8,*/*;q=0.5'})
    with urllib.request.urlopen(rq, timeout=timeout) as r:
        dados = r.read(LIMITE_ICONE + 1)
        if len(dados) > LIMITE_ICONE and not cortar:
            raise ValueError('grande demais')
        return dados, (r.headers.get('Content-Type') or '').split(';')[0].strip().lower(), r.geturl()


def _tamanho_png(b):
    if b[:8] == b'\x89PNG\r\n\x1a\n' and len(b) > 24:
        return int.from_bytes(b[16:20], 'big'), int.from_bytes(b[20:24], 'big')
    return None


def _png_do_ico(b):
    """Sem Pillow: um .ico muitas vezes traz um PNG dentro; pega a maior entrada que for PNG."""
    try:
        n = int.from_bytes(b[4:6], 'little')
        melhor = None
        for i in range(n):
            e = b[6 + 16 * i: 22 + 16 * i]
            tam, off = int.from_bytes(e[8:12], 'little'), int.from_bytes(e[12:16], 'little')
            lado = e[0] or 256
            parte = b[off:off + tam]
            if parte[:8] == b'\x89PNG\r\n\x1a\n' and (not melhor or lado > melhor[0]):
                melhor = (lado, parte)
        return melhor[1] if melhor else None
    except Exception:
        return None


def _normalizar(dados, tipo, url):
    """Devolve (png_bytes, lado) ou None se o Android não conseguiria mostrar."""
    import io
    eh_svg = 'svg' in tipo or url.lower().split('?')[0].endswith('.svg') or dados.lstrip()[:5] in (b'<svg ', b'<?xml')
    eh_ico = dados[:4] == b'\x00\x00\x01\x00'
    if eh_svg:
        if not _cairosvg:
            return None
        try:
            dados = _cairosvg.svg2png(bytestring=dados, output_width=192, output_height=192)
        except Exception:
            return None
    if _PIL:
        try:
            im = _PIL.open(io.BytesIO(dados))   # .ico: o Pillow abre a maior imagem
            im.load()
            lado = min(im.size)
            im = im.convert('RGBA')
            caixa = im.getchannel('A').getbbox()   # tira a margem transparente
            if caixa:
                im = im.crop(caixa)
            a = im.getchannel('A')
            w, h_ = im.size
            cheio = abs(w - h_) <= max(w, h_) * 0.06 and min(a.getpixel(p) for p in ((0, 0), (w - 1, 0), (0, h_ - 1), (w - 1, h_ - 1))) > 200
            # logo "cheio" (quadrado com fundo próprio) ocupa tudo; logo recortado vai num fundo branco com margem
            alvo = 96 if cheio else 72
            k = alvo / max(im.size)   # ajusta ao tamanho (aumenta os favicons pequenos também)
            im = im.resize((max(1, round(im.size[0] * k)), max(1, round(im.size[1] * k))), _PIL.LANCZOS)
            fundo = _PIL.new('RGBA', (96, 96), (0, 0, 0, 0) if cheio else (255, 255, 255, 255))
            fundo.paste(im, ((96 - im.size[0]) // 2, (96 - im.size[1]) // 2), im)
            out = io.BytesIO(); fundo.save(out, 'PNG', optimize=True)
            return out.getvalue(), lado
        except Exception:
            return None
    # sem Pillow: só formatos que o Android decodifica direto
    if eh_ico:
        dados = _png_do_ico(dados)
        if not dados:
            return None
    t = _tamanho_png(dados)
    if t:
        return dados, min(t)
    if dados[:3] == b'\xff\xd8\xff' or (dados[:4] == b'RIFF' and dados[8:12] == b'WEBP'):
        return dados, 64
    return None


def _links_icone(html, base):
    """<link rel="apple-touch-icon"/"icon"> da home, melhores primeiro."""
    out = []
    for tag in re.findall(r'<link\b[^>]*>', html[:200000], re.I):
        rel = (re.search(r'\brel\s*=\s*["\']?([^"\'>]+)', tag, re.I) or [None, ''])[1].lower()
        href = (re.search(r'\bhref\s*=\s*["\']?([^"\'\s>]+)', tag, re.I) or [None, ''])[1]
        if not href or 'icon' not in rel or 'mask' in rel:
            continue
        tams = re.search(r'\bsizes\s*=\s*["\']?(\d+)', tag, re.I)
        lado = int(tams.group(1)) if tams else (180 if 'apple' in rel else 32)
        svg = href.lower().split('?')[0].endswith('.svg') or 'svg' in tag.lower()
        nota = (2 if 'apple' in rel else 0) + (0 if svg and not _cairosvg else 1) + min(lado, 256) / 256
        out.append((nota, urllib.parse.urljoin(base, href.replace('&amp;', '&'))))
    return [u for n, u in sorted(out, reverse=True)]


def _dominio_raiz(host):
    """mcp.notion.com → notion.com (mantém co.uk, com.br etc.)."""
    p = host.lower().split(':')[0].split('.')
    if len(p) >= 3 and p[-2] in ('com', 'co', 'org', 'net', 'gov', 'edu', 'ac') and len(p[-1]) == 2:
        return '.'.join(p[-3:])
    return '.'.join(p[-2:])


def _candidatos_icone(chave):
    """URLs de imagem diretas e domínios a tentar, em ordem."""
    diretas, dominios = [], []
    if chave.startswith('custom:'):
        x = pegar(chave[7:])
        if x and x.get('url'):
            h = urllib.parse.urlparse(x['url']).hostname or ''
            dominios += [_dominio_raiz(h), h]
        return diretas, dominios
    s = None
    try:
        s = reg_servidor(chave)
    except Exception:
        pass
    ics = [i for i in ((s or {}).get('icons') or []) if i.get('src', '').startswith('https://')]
    ics.sort(key=lambda i: ('svg' in (i.get('mimeType') or '') or i['src'].lower().endswith('.svg'),
                            -max([int(z.split('x')[0]) for z in (i.get('sizes') or []) if re.match(r'^\d+x', z)] or [0])))
    diretas += [i['src'] for i in ics]
    v = verificado(chave)
    if v.startswith('github.com/'):
        dono = v.split('/')[1]
        if dono == 'github':
            dominios.append('github.com')
        else:
            diretas.append(f'https://github.com/{dono}.png?size=96')
    elif v:
        dominios += [_dominio_raiz(v), v]
    if (s or {}).get('websiteUrl'):
        h = urllib.parse.urlparse(s['websiteUrl']).hostname or ''
        if h and not h.endswith('github.com') and not h.endswith('github.io'):
            dominios.append(h)
    for r in (s or {}).get('remotes') or []:
        h = urllib.parse.urlparse(r.get('url', '')).hostname or ''
        if h:
            dominios.append(_dominio_raiz(h))
    vistos = set()
    dominios = [d for d in dominios if d and not (d in vistos or vistos.add(d))]
    return diretas, dominios[:3]


def _buscar_icone(chave):
    diretas, dominios = _candidatos_icone(chave)
    reserva = None   # melhor ícone pequeno (ex.: favicon 16/32 px), usado se nada maior aparecer

    def tentar(url):
        nonlocal reserva
        try:
            dados, tipo, final = _baixar(url)
        except Exception:
            return None
        if tipo.startswith('text/') or (tipo and tipo not in _TIPOS_ICONE and not tipo.startswith('image/')):
            return None
        r = _normalizar(dados, tipo, final)
        if not r:
            return None
        if r[1] >= 48:
            return r[0]
        if not reserva or r[1] > reserva[1]:
            reserva = r
        return None

    for u in diretas:
        p = tentar(u)
        if p:
            return p
    for d in dominios:
        p = tentar(f'https://{d}/apple-touch-icon.png')
        if p:
            return p
        try:
            html, tipo, final = _baixar(f'https://{d}/', timeout=8, cortar=True)
            links = _links_icone(html.decode('utf-8', 'ignore'), final) if 'html' in tipo or not tipo else []
        except Exception:
            links, final = [], f'https://{d}/'
        for u in links[:4]:
            p = tentar(u)
            if p:
                return p
        p = tentar(urllib.parse.urljoin(final, '/favicon.ico'))
        if p:
            return p
        if reserva:
            break
    return reserva[0] if reserva else None


def icone(registro='', iid=''):
    """PNG do logotipo (bytes) ou None. Baixa uma vez e guarda em icones/; falhas são lembradas por um dia."""
    chave = _chave_icone(registro, iid)
    if not chave:
        return None
    arq = _arq_icone(chave)
    if os.path.exists(arq):
        return open(arq, 'rb').read()
    falha = arq[:-4] + '.falha'
    if os.path.exists(falha) and time.time() - os.path.getmtime(falha) < 86400:
        return None
    with _trava_icones:
        tr = _trava_icone.setdefault(chave, threading.Lock())
    with tr:
        if os.path.exists(arq):
            return open(arq, 'rb').read()
        os.makedirs(DIR_ICONES, exist_ok=True)
        try:
            png = _buscar_icone(chave)
        except Exception:
            png = None
        if not png:
            open(falha, 'w').close()
            return None
        open(arq + '.novo', 'wb').write(png)
        os.replace(arq + '.novo', arq)
        if os.path.exists(falha):
            os.remove(falha)
        return png


def icone_base64(registro='', iid=''):
    p = icone(registro, iid)
    return base64.b64encode(p).decode() if p else ''


def precarregar_icones():
    """Em segundo plano: logotipos dos destaques e das conectadas (4 de cada vez)."""
    def rodar():
        from concurrent.futures import ThreadPoolExecutor
        chaves = [n for n, t, d in DESTAQUES] + [_chave_icone(iid=x['id']) for x in ler()]
        with ThreadPoolExecutor(4) as ex:
            list(ex.map(lambda c: icone(c), [c for c in dict.fromkeys(chaves) if c]))
    threading.Thread(target=rodar, daemon=True).start()


def carregar_cache():
    for x in ler():
        if x.get('ferramentas'):
            _ferr_cache[x['id']] = {t['nome']: t['leitura'] for t in x['ferramentas']}
    precarregar_icones()


if __name__ == '__main__':
    import argparse
    ap = argparse.ArgumentParser(description='Integrações das gotas')
    sp = ap.add_subparsers(dest='cmd', required=True)
    sp.add_parser('listar')
    a = sp.add_parser('buscar'); a.add_argument('q')
    a = sp.add_parser('testar'); a.add_argument('id')
    o = ap.parse_args()
    if o.cmd == 'listar':
        for x in listar():
            print(f'{x["id"]} [{x["estado"]}] {x["nome"]} — {x["ferramentas"]} ferramentas — gotas: {x["gotas"]}')
    elif o.cmd == 'buscar':
        for i in buscar(o.q):
            print(('✓ ' + i['verificado'] if i['verificado'] else '· terceiro'), '|', i['registro'], '|', i['descricao'][:80])
    elif o.cmd == 'testar':
        print(json.dumps(testar(o.id), ensure_ascii=False, indent=1))

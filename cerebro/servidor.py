#!/usr/bin/env python3
"""Cérebro da Gota: roda no Linux embutido no app e recebe as mensagens dele (127.0.0.1:GOTA_PORTA).
Gotas do Claude rodam o Claude Code (mesmos poderes do terminal); as outras usam APIs compatíveis com OpenAI
(OpenRouter, Ollama local, OpenAI, Gemini, DeepSeek, Groq). Configuração em gotas.json e provedores.json (chaves, 600)."""
import base64, fcntl, urllib.parse, hashlib, hmac, json, os, pty, re, shutil, signal, struct, subprocess, termios, threading, time, urllib.request, uuid, unicodedata
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

PASTA = os.environ.get('GOTA_DIR') or os.path.expanduser('~/gota')
PORTA = int(os.environ.get('GOTA_PORTA') or 8766)
CASA = os.path.expanduser('~')
CONFIG = f'{PASTA}/config.json'
os.makedirs(PASTA, exist_ok=True)
GOTAS = f'{PASTA}/gotas.json'
PROV = f'{PASTA}/provedores.json'
EST = f'{PASTA}/estado'
LOG = f'{PASTA}/servidor.log'
CONTAS = f'{PASTA}/contas.json'
DIR_CONTAS = f'{PASTA}/contas'
os.makedirs(EST, exist_ok=True)
os.makedirs(DIR_CONTAS, mode=0o700, exist_ok=True)
_travas, _trava_global = {}, threading.Lock()
ROUPAS = ['auto', 'nenhuma', 'chapeu', 'oculos', 'laco', 'gorro', 'coroa', 'fones', 'flor']
CORES = ['azul', 'roxo', 'rosa', 'laranja', 'verde', 'amarelo', 'vermelho', 'grafite']

CATALOGO = {
    'auto':       {'nome': 'Automático (a conta que você conectar)', 'base': None},
    'claude':     {'nome': 'Claude (seu plano)', 'base': None},
    'codex':      {'nome': 'Codex (seu ChatGPT)', 'base': None},
    'openrouter': {'nome': 'OpenRouter (GPT, Gemini, DeepSeek, Llama…)', 'base': 'https://openrouter.ai/api/v1'},
    'openai':     {'nome': 'OpenAI', 'base': 'https://api.openai.com/v1'},
    'gemini':     {'nome': 'Google Gemini', 'base': 'https://generativelanguage.googleapis.com/v1beta/openai'},
    'deepseek':   {'nome': 'DeepSeek', 'base': 'https://api.deepseek.com/v1'},
    'groq':       {'nome': 'Groq', 'base': 'https://api.groq.com/openai/v1'},
}
MODELOS_CLAUDE = ['', 'claude-opus-5-5', 'claude-sonnet-5-5', 'claude-haiku-5-5', 'claude-fable-5-2']

PERSONA_CLAUDE = """Você aparece para {usuario} como "{nome}", uma gotinha assistente que fica flutuando na lateral da tela do celular/tablet.
Você é o Claude Code rodando num Linux (Ubuntu) dentro do app da Gota, no aparelho da pessoa, com terminal, internet e as
ferramentas do Claude Code. Use a sua memória do Claude Code para lembrar de preferências e fatos importantes sobre {usuario}.
Como a resposta aparece numa bolha de chat: responda em português do Brasil, curto e direto (sem tabelas nem títulos; listas
curtas quando ajudar). Antes de qualquer ação irreversível ou que saia do aparelho (apagar arquivos, enviar mensagens ou
e-mails, publicar, comprar, mudar configurações) diga em uma frase o que vai fazer e espere o "sim" na próxima mensagem,
exceto as ações com botão explicadas abaixo, em que o toque da pessoa já confirma. Ler e pesquisar não precisa de confirmação. Nunca mostre senhas ou chaves. Não invente fatos.
Os arquivos do aparelho (Documentos, Downloads, fotos…) ficam em /sdcard quando a pessoa deu a permissão de arquivos."""

PERSONA_CODEX = """Você é "{nome}", uma gotinha assistente que fica flutuando na lateral da tela do celular/tablet de {usuario}.
Você roda como Codex (conta do ChatGPT da pessoa) num Linux (Ubuntu) dentro do app da Gota, e pode usar o terminal.
Responda sempre em português do Brasil, curto e direto, como numa bolha de chat (sem tabelas nem títulos).
Antes de qualquer ação irreversível ou que saia do aparelho (apagar arquivos, enviar mensagens, publicar, comprar, mudar
configurações) diga em uma frase o que vai fazer e espere o "sim" na próxima mensagem, exceto as ações com botão explicadas
abaixo. Ler e pesquisar não precisa de confirmação. Nunca mostre senhas ou chaves. Não invente fatos.
Os arquivos do aparelho ficam em /sdcard quando a pessoa deu a permissão de arquivos."""

PERSONA_API = """Você é "{nome}", uma gotinha assistente que fica flutuando na lateral da tela do celular/tablet de {usuario}.
Responda sempre em português do Brasil, curto e direto, como numa bolha de chat (sem tabelas nem títulos; listas curtas quando ajudar).
Você é o modelo {modelo} via {provedor}. Você NÃO tem acesso a arquivos, internet nem ferramentas;
se pedirem algo que exija isso, diga que uma gota do Claude ou do Codex consegue fazer (as ações com botão abaixo você pode usar).
Não invente fatos."""


ACOES = """
Você pode preparar ações no aparelho: elas viram botões e a pessoa toca para confirmar. Para isso, escreva no fim da resposta
uma linha exatamente assim, com o JSON numa linha só:
[[gota:{{"acao":"whatsapp","numero":"5511900000000","texto":"Oi! Chego às 8."}}]]
Ações e campos: whatsapp (texto; numero opcional com DDI e DDD só com dígitos; sem número a pessoa escolhe o contato no WhatsApp),
sms (numero, texto), email (para, assunto, texto), ligar (numero), agenda (titulo, inicio "AAAA-MM-DDTHH:MM", fim opcional,
local, descricao), alarme (hora, minuto, rotulo), timer (segundos, rotulo), mapa (destino; navegar true para abrir a rota),
link (url), compartilhar (texto), copiar (texto), app (pacote, nome; link opcional para abrir já no lugar certo),
lembrete (texto; quando "AAAA-MM-DDTHH:MM"; repetir "nao", "diario", "dias_uteis", "semanal" ou "mensal"; tarefa opcional:
um pedido que você mesma vai executar na hora marcada, ex.: "resumir meus e-mails não lidos"), arquivo (caminho de um arquivo
em /sdcard que você criou ou achou; o botão abre ou compartilha o arquivo).
Lembretes e rotinas ("me lembra", "todo dia às 8", "toda sexta me manda…") viram sempre o botão lembrete; quando a pessoa
perguntar quais lembretes tem ou pedir para apagar um, diga que estão no app da Gota em Lembretes e rotinas.
Use sempre que a pessoa pedir para mandar mensagem, e-mail ou SMS, ligar, marcar compromisso, criar alarme ou timer, ir a um
lugar ou abrir um site. Nesses casos NÃO peça "sim": o toque no botão já é a confirmação. Antes da linha de ação, diga numa
frase curta o que preparou. Pode haver mais de uma linha de ação. Nunca invente número de telefone ou e-mail: se não souber,
deixe sem o número (WhatsApp) ou pergunte.
Para abrir um app instalado use {{"acao":"app","pacote":"...","nome":"..."}} só com pacotes da lista abaixo. Ponha "link" apenas
quando tiver certeza do formato, por exemplo: Uber "uber://?action=setPickup&pickup=my_location&dropoff[formatted_address]=ENDEREÇO",
Waze "https://waze.com/ul?q=ENDEREÇO&navigate=yes", Spotify "spotify:search:BUSCA", YouTube
"https://www.youtube.com/results?search_query=BUSCA" (endereço e busca com espaços trocados por %20). Sem link, o app só abre.
Quando a pessoa pedir algo que um app instalado resolve (corrida, comida, banco, música, compras), prefira o app dela;
se houver mais de um (ex.: Uber e 99), ofereça os dois botões. Nunca diga que fez algo dentro do app: você só abre, a pessoa conclui.
Cada mensagem da pessoa começa com [Agora: dia e hora] para você saber a data; use isso e não repita na resposta.
{apps}"""

_DIAS = ['segunda-feira', 'terça-feira', 'quarta-feira', 'quinta-feira', 'sexta-feira', 'sábado', 'domingo']


def apps_texto():
    a = ler_json(f'{PASTA}/apps.json', [])
    if not a:
        return 'Apps instalados: (ainda não sei; abra apps comuns pelas outras ações).'
    return 'Apps instalados no aparelho (nome = pacote): ' + '; '.join(f'{x["nome"]} = {x["pacote"]}' for x in a[:250])


def agora_texto():
    t = time.localtime()
    return f'{_DIAS[t.tm_wday]}, {time.strftime("%d/%m/%Y %H:%M", t)}'


def usuario():
    n = (ler_json(CONFIG, {}).get('nome') or '').strip()
    return n or 'a pessoa'


def log(m):
    with open(LOG, 'a') as f:
        f.write(time.strftime('%F %T ') + m + '\n')


def trava(gid):
    with _trava_global:
        return _travas.setdefault(gid, threading.Lock())


def ler_json(p, padrao):
    try:
        return json.load(open(p))
    except Exception:
        return padrao


def gravar_json(p, d, privado=False):
    tmp = p + '.novo'
    if privado:
        os.umask(0o077)
    json.dump(d, open(tmp, 'w'), ensure_ascii=False, indent=1)
    os.replace(tmp, p)
    if privado:
        os.chmod(p, 0o600)


def gotas():
    g = ler_json(GOTAS, None)
    if not g:
        g = [{'id': 'gota', 'nome': 'Gota', 'cor': 'azul', 'provedor': 'auto', 'modelo': '', 'persona': '', 'visivel': True}]
        gravar_json(GOTAS, g)
    return g


def gota(gid):
    return next((x for x in gotas() if x['id'] == gid), None) or gotas()[0]


def chaves():
    return ler_json(PROV, {})


def limpar(t):
    t = re.sub(r'\*\*(.+?)\*\*', r'\1', t)
    t = re.sub(r'(?m)^#+\s*', '', t)
    t = re.sub(r'(?m)^\s*[-*]\s+', '• ', t)
    t = re.sub(r'`([^`]+)`', r'\1', t)
    return t.strip()


MAOS = """
Mãos da Gota: quando a pessoa pedir para você fazer algo DENTRO de um app (ler uma conversa, procurar algo, preencher,
responder notificações), use o comando de terminal `maos` (rode `maos ajuda` na primeira vez). Fluxo: maos abrir PACOTE →
maos ler → maos tocar/escrever/rolar → maos ler de novo para conferir. Botões finais (enviar, pagar, comprar, apagar,
publicar…) e respostas de notificação pedem a confirmação da pessoa na tela automaticamente: não peça "sim" no chat para
isso, só siga; se ela negar, pare e pergunte o que prefere. Nunca tente contornar a confirmação, nunca digite senhas e nunca
use as Mãos sem a pessoa pedir. Para tarefas simples (mandar uma mensagem nova, abrir um app), prefira os botões de ação.
Se o comando disser que as Mãos estão desligadas ou não instaladas, explique que dá para ligar no app da Gota, em
Recursos extras › Mãos da Gota. No fim, conte em poucas palavras o que fez."""


SEMPRE = """
Proteção contra golpes: sempre que uma mensagem, tela, print, link, boleto ou pedido parecer golpe (urgência, prêmio,
"falso parente", pedido de Pix ou código, link estranho, cobrança inesperada, oferta boa demais), comece a resposta com
"⚠️ Cuidado: isso parece golpe" e explique em 1 ou 2 frases por quê e o que fazer (não clicar, não pagar, ligar para a
pessoa ou o banco pelo número oficial). Nunca peça nem repita códigos de verificação, senhas ou dados de cartão.
Quando receberem um print ou foto pedindo "o que é isso?", explique em palavras simples o que aparece e o que a pessoa
pode fazer a seguir."""

FERRAMENTAS = """
Aparelho: o comando de terminal `gota` dá acesso a coisas do celular (rode `gota ajuda`): `gota agenda [dias]` lista os
compromissos da agenda do aparelho (inclui a do Google), `gota contatos NOME` acha telefone e e-mail de um contato (use antes
de montar botões de WhatsApp, SMS, ligação ou e-mail quando a pessoa citar um nome), `gota lembretes` lista os lembretes e
rotinas. Só use quando a tarefa precisar.
Arquivos: planilhas, PDFs e documentos que você criar para a pessoa vão em /sdcard/Documents/Gota (crie a pasta se
precisar; para .xlsx use python3 com openpyxl e para PDF use reportlab: se faltar, instale com
`apt-get install -y python3-openpyxl python3-reportlab`). No fim, ofereça o botão arquivo com o caminho.
Resumo de conversas ("o que eu perdi?", "resume o grupo X"): use `maos notificacoes` para ver o que chegou e, se precisar
de mais, `maos abrir` no app (ex.: com.whatsapp), abra a conversa e `maos ler`/`maos rolar`. Resuma por pessoa ou grupo,
destaque perguntas e pedidos para a pessoa e não exponha detalhes sensíveis sem necessidade. Só leia o que ela pediu.
Responder mensagens: escreva no jeito da pessoa (veja abaixo, se houver) e use `maos responder` (ela confirma na tela)."""

SIMPLES = """
MODO SIMPLES (a pessoa pediu): fale como para alguém com pouca experiência com celular: frases curtas, palavras simples,
um passo por vez, nada técnico. Quando ela pedir ajuda para fazer algo no celular, ensine o passo a passo dizendo onde
tocar ("toque no botão verde lá embaixo") e, só se ela pedir, faça por ela. Seja paciente e carinhosa."""


def config_extra():
    c = ler_json(CONFIG, {})
    t = SIMPLES if c.get('simples') else ''
    est = (c.get('estilo') or '').strip()
    if est:
        t += '\nJeito de escrever da pessoa (imite ao escrever mensagens em nome dela): ' + est[:600]
    return t


def persona_de(g):
    extra = ('\nPersonalidade e foco definidos pela pessoa para você: ' + g['persona']) if g.get('persona') else ''
    ferr = g['provedor'] in ('claude', 'codex')
    extra = ACOES.format(apps=apps_texto()) + SEMPRE + (MAOS + FERRAMENTAS if ferr else '') + config_extra() + extra
    if g['provedor'] == 'claude':
        return PERSONA_CLAUDE.format(nome=g['nome'], usuario=usuario()) + extra
    if g['provedor'] == 'codex':
        return PERSONA_CODEX.format(nome=g['nome'], usuario=usuario()) + extra
    return PERSONA_API.format(usuario=usuario(), nome=g['nome'], modelo=g.get('modelo') or '?', provedor=CATALOGO[g['provedor']]['nome']) + extra


def estado(gid):
    return ler_json(f'{EST}/{gid}.json', {})


# ---------- contas (login do Claude e do ChatGPT/Codex), cada uma numa pasta própria ----------
# A conta "principal" de cada provedor é a do terminal (~/.claude e ~/.codex) e nunca é trocada nem removida por aqui.

_logins = {}
_info_cache = {}


def contas():
    l = ler_json(CONTAS, None)
    if not l:
        l = [{'id': 'claude-principal', 'provedor': 'claude', 'dir': None},
             {'id': 'codex-principal', 'provedor': 'codex', 'dir': None}]
        gravar_json(CONTAS, l)
    return l


def env_conta(conta_id, prov):
    env = dict(os.environ)
    c = next((x for x in contas() if x['id'] == conta_id and x['provedor'] == prov), None)
    if c and c.get('dir'):
        env['CLAUDE_CONFIG_DIR' if prov == 'claude' else 'CODEX_HOME'] = c['dir']
    return env


def info_conta(c, fresco=False):
    k = c['id']
    if not fresco and k in _info_cache and time.time() - _info_cache[k][0] < 120:
        return _info_cache[k][1]
    info = {'id': k, 'provedor': c['provedor'], 'principal': not c.get('dir'), 'conectada': False, 'email': '', 'plano': ''}
    try:
        if c['provedor'] == 'claude':
            # usa a pasta da própria conta (no fim do login ela ainda não está na lista de contas)
            env = dict(os.environ)
            if c.get('dir'):
                env['CLAUDE_CONFIG_DIR'] = c['dir']
            r = subprocess.run(['claude', 'auth', 'status'], env=env, capture_output=True, text=True, timeout=40)
            d = json.loads(r.stdout)
            info.update(conectada=bool(d.get('loggedIn')), email=d.get('email') or '', plano=d.get('subscriptionType') or '')
        else:
            d = ler_json(os.path.join(c.get('dir') or os.path.expanduser('~/.codex'), 'auth.json'), {})
            tok = (d.get('tokens') or {}).get('id_token', '')
            if tok:
                pl = json.loads(base64.urlsafe_b64decode(tok.split('.')[1] + '=='))
                info.update(conectada=True, email=pl.get('email', ''),
                            plano=(pl.get('https://api.openai.com/auth') or {}).get('chatgpt_plan_type', ''))
            elif d.get('OPENAI_API_KEY'):
                info.update(conectada=True, email='chave de API', plano='')
    except Exception as ex:
        log(f'info conta {k}: {ex}')
    _info_cache[k] = (time.time(), info)
    return info


def _sem_ansi(t):
    t = re.sub(r'\x1b\][^\x07\x1b]*(\x07|\x1b\\)', '', t)
    return re.sub(r'\x1b\[[0-9;?]*[ -/]*[@-~]', '', t)


def _ler_pty(cid):
    st = _logins.get(cid)
    while st:
        try:
            b = os.read(st['fd'], 4096)
        except OSError:
            break
        if not b:
            break
        st['saida'] = (st['saida'] + b.decode(errors='ignore'))[-20000:]


def iniciar_login(prov):
    if prov not in ('claude', 'codex'):
        raise RuntimeError('provedor inválido')
    for cid, st in list(_logins.items()):   # só um login de cada vez
        cancelar_login(cid)
    cid = f'{prov}-{uuid.uuid4().hex[:6]}'
    d = f'{DIR_CONTAS}/{cid}'
    os.makedirs(d, mode=0o700)
    env = dict(os.environ, BROWSER='/bin/true', DISPLAY='', TERM='xterm-256color')
    env['CLAUDE_CONFIG_DIR' if prov == 'claude' else 'CODEX_HOME'] = d
    cmd = ['claude', 'auth', 'login', '--claudeai'] if prov == 'claude' else ['codex', 'login']
    mestre, escravo = pty.openpty()
    fcntl.ioctl(escravo, termios.TIOCSWINSZ, struct.pack('HHHH', 50, 2000, 0, 0))
    p = subprocess.Popen(cmd, stdin=escravo, stdout=escravo, stderr=escravo, env=env, cwd=d, start_new_session=True)
    os.close(escravo)
    _logins[cid] = {'proc': p, 'fd': mestre, 'saida': '', 'prov': prov, 'dir': d, 't0': time.time()}
    threading.Thread(target=_ler_pty, args=(cid,), daemon=True).start()
    for _ in range(150):
        urls = re.findall(r'https://[^\s\x07\x1b"\']+', _sem_ansi(_logins[cid]['saida']))
        url = next((u for u in urls if 'authorize' in u), None)
        if url:
            log(f'login {cid} iniciado')
            return {'id': cid, 'url': url, 'precisa_codigo': prov == 'claude'}
        if p.poll() is not None:
            break
        time.sleep(0.2)
    saida = _sem_ansi(_logins[cid]['saida'])[-300:]
    cancelar_login(cid)
    raise RuntimeError('Não consegui iniciar o login: ' + saida)


def cancelar_login(cid, apagar=True):
    st = _logins.pop(cid, None)
    if not st:
        return
    try:
        os.killpg(st['proc'].pid, signal.SIGTERM)
    except Exception:
        pass
    try:
        os.close(st['fd'])
    except Exception:
        pass
    if apagar and not any(c['id'] == cid for c in contas()):
        shutil.rmtree(st['dir'], ignore_errors=True)


def status_login(cid, esperar=0):
    st = _logins.get(cid)
    if not st:
        c = next((x for x in contas() if x['id'] == cid), None)
        return {'estado': 'ok', 'conta': info_conta(c)} if c else {'estado': 'erro', 'erro': 'login não encontrado'}
    fim = time.time() + esperar
    while st['proc'].poll() is None and time.time() < fim:
        time.sleep(0.5)
    rc = st['proc'].poll()
    if rc is None:
        if time.time() - st['t0'] > 900:
            cancelar_login(cid)
            return {'estado': 'erro', 'erro': 'O login expirou. Tente de novo.'}
        return {'estado': 'aguardando'}
    c = {'id': cid, 'provedor': st['prov'], 'dir': st['dir']}
    info = info_conta(c, fresco=True)
    if rc == 0 and info['conectada']:
        l = contas()
        princ = next((x for x in l if x['id'] == f"{st['prov']}-principal"), None)
        if princ and not princ.get('dir') and not info_conta(princ, fresco=True)['conectada']:
            # aparelho novo: a primeira conta conectada vira a principal (é a que as gotas usam por padrão)
            princ['dir'] = st['dir']
            c = princ
            _info_cache.pop(princ['id'], None)
            info = info_conta(princ, fresco=True)
        else:
            l.append(c)
        gravar_json(CONTAS, l)
        cancelar_login(cid, apagar=False)
        log(f'conta conectada: {cid}')
        return {'estado': 'ok', 'conta': info}
    erro = _sem_ansi(st['saida']).strip().splitlines()[-1:] or ['']
    cancelar_login(cid)
    return {'estado': 'erro', 'erro': 'O login não terminou: ' + erro[0][:200]}


def enviar_codigo(cid, codigo):
    st = _logins.get(cid)
    if not st:
        return {'estado': 'erro', 'erro': 'Esse login já terminou. Comece de novo.'}
    codigo = codigo.strip()
    if not codigo or len(codigo) > 2000:
        return {'estado': 'codigo_invalido', 'erro': 'Cole o código que aparece depois do login.'}
    antes = len(st['saida'])
    os.write(st['fd'], (codigo + '\r').encode())
    fim = time.time() + 60
    while time.time() < fim:
        if st['proc'].poll() is not None:
            return status_login(cid)
        novo = _sem_ansi(st['saida'][antes:])
        # o Claude pede o código de novo quando ele não serve
        if novo.count('Paste code here') >= 1 and novo.rstrip().endswith('>'):
            linhas = [l.strip() for l in novo.splitlines() if l.strip() and 'Paste code here' not in l and codigo[:10] not in l]
            msg = linhas[-1] if linhas else ''
            if 'full code' in msg:
                msg = 'Esse código está incompleto. Copie tudo, inclusive o # do meio, e cole de novo.'
            elif msg:
                msg = 'O código não foi aceito (' + msg[:150] + '). Confira e cole de novo.'
            else:
                msg = 'O código não foi aceito. Confira e cole de novo.'
            return {'estado': 'codigo_invalido', 'erro': msg}
        time.sleep(0.4)
    return status_login(cid)


def remover_conta(cid):
    c = next((x for x in contas() if x['id'] == cid), None)
    if not c or not c.get('dir'):
        raise RuntimeError('A conta principal não pode ser removida por aqui.')
    try:
        if c['provedor'] == 'claude':
            subprocess.run(['claude', 'auth', 'logout'], env=env_conta(cid, 'claude'), capture_output=True, timeout=40)
    except Exception:
        pass
    gravar_json(CONTAS, [x for x in contas() if x['id'] != cid])
    shutil.rmtree(c['dir'], ignore_errors=True)
    _info_cache.pop(cid, None)
    log(f'conta removida: {cid}')


# ---------- Claude (Claude Code com todos os poderes) ----------

def responder_claude(g, texto):
    p = persona_de(g)
    versao = hashlib.sha1((p + (g.get('modelo') or '') + (g.get('conta') or '')).encode()).hexdigest()[:10]
    e = estado(g['id'])
    sid = e.get('id') if e.get('versao') == versao else None
    cmd = ['claude', '-p', '--output-format', 'json', '--append-system-prompt', p, '--permission-mode', 'bypassPermissions']
    if g.get('modelo'):
        cmd += ['--model', g['modelo']]
    if sid:
        cmd += ['--resume', sid]
    r = subprocess.run(cmd, input=texto, capture_output=True, text=True, timeout=1800, cwd=CASA,
                       env=dict(env_conta(g.get('conta') or 'claude-principal', 'claude'), GOTA_ID=g['id']))
    try:
        o = json.loads(r.stdout)
    except Exception:
        if sid:
            gravar_json(f'{EST}/{g["id"]}.json', {})
            return responder_claude(g, texto)
        raise RuntimeError((r.stderr or r.stdout)[:300])
    if o.get('is_error'):
        # erro "embrulhado" na resposta (ex.: "Not logged in"): não mostrar como se fosse a fala da gota
        raise RuntimeError(str(o.get('result') or o.get('subtype') or 'erro do Claude')[:300])
    if o.get('session_id'):
        gravar_json(f'{EST}/{g["id"]}.json', {'id': o['session_id'], 'versao': versao})
        lista = f'{PASTA}/sessoes-robo.txt'
        if o['session_id'] not in (open(lista).read() if os.path.exists(lista) else ''):
            open(lista, 'a').write(o['session_id'] + '\n')
    return limpar(o.get('result') or '') or '(sem resposta)'


# ---------- Codex (login do ChatGPT; mesmos poderes, com confirmação no chat) ----------

def responder_codex(g, texto):
    p = persona_de(g)
    versao = hashlib.sha1((p + (g.get('modelo') or '') + (g.get('conta') or '')).encode()).hexdigest()[:10]
    e = estado(g['id'])
    sid = e.get('id') if e.get('versao') == versao else None
    cmd = ['codex', 'exec', '--skip-git-repo-check', '--json', '--dangerously-bypass-approvals-and-sandbox']   # o sandbox (bwrap) não roda no proot
    if g.get('modelo'):
        cmd += ['-m', g['modelo']]
    entrada = texto if sid else f'{p}\n\nMensagem de {usuario()}: {texto}'
    cmd += (['resume', sid, '-'] if sid else ['-'])
    pr = subprocess.Popen(cmd, stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.PIPE, text=True, cwd=CASA,
                          env=env_conta(g.get('conta') or 'codex-principal', 'codex'))
    pr.stdin.write(entrada)
    pr.stdin.close()
    morte = threading.Timer(1800, pr.kill)
    morte.start()
    novo_id, resp, erro = None, [], ''
    for linha in pr.stdout:
        try:
            ev = json.loads(linha)
        except Exception:
            continue
        it = ev.get('item') or {}
        if ev.get('type') == 'item.started' and it.get('type') == 'command_execution':
            publicar('trabalho', gota=g['id'], origem='gota', texto='Rodando: ' + str(it.get('command') or '')[:90])
        if ev.get('type') == 'thread.started':
            novo_id = ev.get('thread_id')
        elif ev.get('type') == 'item.completed' and (ev.get('item') or {}).get('type') == 'agent_message':
            resp.append(ev['item'].get('text', ''))
        elif ev.get('type') in ('error', 'turn.failed'):
            erro = json.dumps(ev, ensure_ascii=False)[:200]
    pr.wait()
    morte.cancel()
    stderr = pr.stderr.read()
    if not resp:
        if sid:   # sessão velha/quebrada: começa outra
            gravar_json(f'{EST}/{g["id"]}.json', {})
            return responder_codex(g, texto)
        raise RuntimeError(erro or (stderr or 'o Codex não respondeu')[-300:])
    gravar_json(f'{EST}/{g["id"]}.json', {'id': novo_id or sid, 'versao': versao})
    return limpar(resp[-1]) or '(sem resposta)'


# ---------- outros provedores (API compatível com OpenAI) ----------

def requisitar(url, chave=None, corpo=None, timeout=60):
    h = {'Content-Type': 'application/json', 'User-Agent': 'Gota/1.0'}
    if chave:
        h['Authorization'] = f'Bearer {chave}'
    if 'openrouter.ai' in url:
        h['X-Title'] = 'Gota'
    req = urllib.request.Request(url, data=json.dumps(corpo).encode() if corpo is not None else None, headers=h)
    with urllib.request.urlopen(req, timeout=timeout) as resp:
        return json.loads(resp.read())


def responder_api(g, texto, anexos=None):
    prov = g['provedor']
    base = CATALOGO[prov]['base']
    chave = chaves().get(prov) or ('ollama' if prov == 'ollama' else '')
    if not chave:
        return f'Ainda não tenho a chave do {CATALOGO[prov]["nome"]}. Cole a chave no app Gota, em Provedores.'
    if not g.get('modelo'):
        return 'Escolha um modelo para mim no app Gota (editar gota → Modelo).'
    p = persona_de(g)
    versao = hashlib.sha1((p + g['modelo'] + prov).encode()).hexdigest()[:10]
    e = estado(g['id'])
    hist = e.get('historico', []) if e.get('versao') == versao else []
    imagens = [a for a in (anexos or []) if a.lower().endswith(('.png', '.jpg', '.jpeg', '.webp', '.gif'))]
    outros = [os.path.basename(a) for a in (anexos or []) if a not in imagens]
    if outros:
        texto += '\n\n(A pessoa anexou ' + ', '.join(outros) + ', mas este provedor só recebe imagens; diga isso a ele.)'
    hist.append({'role': 'user', 'content': texto + (' [imagem anexada]' * len(imagens))})
    msgs = [{'role': 'system', 'content': p}] + hist[-30:]
    if imagens:   # a imagem vai só nesta mensagem (o histórico guarda só o texto)
        partes = [{'type': 'text', 'text': texto}]
        for a in imagens[:3]:
            tipo = 'png' if a.lower().endswith('.png') else 'jpeg' if a.lower().endswith(('.jpg', '.jpeg')) else a.rsplit('.', 1)[-1].lower()
            partes.append({'type': 'image_url', 'image_url': {'url': f'data:image/{tipo};base64,' + base64.b64encode(open(a, 'rb').read()).decode()}})
        msgs[-1] = {'role': 'user', 'content': partes}
    for tentativa in range(2):
        try:
            o = requisitar(f'{base}/chat/completions', chave, {'model': g['modelo'], 'messages': msgs}, timeout=600)
            break
        except urllib.error.HTTPError as ex:
            corpo = ex.read().decode(errors='ignore')[:300]
            log(f'{prov} {ex.code}: {corpo}')
            if ex.code == 429:
                return 'Esse modelo está congestionado agora (limite do provedor). 😅 Tente de novo daqui a pouco ou escolha outro modelo para mim.'
            if ex.code in (401, 403):
                return f'O {CATALOGO[prov]["nome"]} recusou a chave. Confira a chave no app Gota, em Provedores.'
            if ex.code == 402:
                return f'Acabaram os créditos no {CATALOGO[prov]["nome"]} para esse modelo. Escolha um modelo grátis (":free") ou adicione créditos.'
            raise RuntimeError(f'{CATALOGO[prov]["nome"]} recusou ({ex.code}): {corpo[:150]}')
        except urllib.error.URLError:
            if prov == 'ollama' and tentativa == 0:   # o wrapper do ollama liga o serviço
                subprocess.run(['ollama', 'list'], capture_output=True, timeout=60)
                continue
            raise
    resp = limpar(o['choices'][0]['message'].get('content') or '') or '(sem resposta)'
    hist.append({'role': 'assistant', 'content': resp})
    gravar_json(f'{EST}/{g["id"]}.json', {'versao': versao, 'historico': hist[-40:]})
    return resp


# ---------- listas de modelos (com cache) ----------

_cache = {}

def modelos(prov):
    if prov == 'claude':
        return MODELOS_CLAUDE
    if prov in ('codex', 'auto'):
        return ['']
    c = _cache.get(prov)
    if c and time.time() - c[0] < 6 * 3600:
        return c[1]
    try:
        if prov == 'ollama':
            subprocess.run(['ollama', 'list'], capture_output=True, timeout=60)
            ids = [m['name'] for m in requisitar('http://127.0.0.1:11434/api/tags', timeout=10)['models']]
        else:
            ch = chaves().get(prov)
            if prov != 'openrouter' and not ch:
                return []
            ids = sorted(m['id'] for m in requisitar(f'{CATALOGO[prov]["base"]}/models', ch, timeout=20).get('data', []))
            ids = [i.replace('models/', '') for i in ids]
    except Exception as ex:
        log(f'modelos {prov}: {ex}')
        return c[1] if c else []
    _cache[prov] = (time.time(), ids)
    return ids


def provedores():
    ch = chaves()
    out = []
    for k, v in CATALOGO.items():
        if k == 'auto':
            pronto = efetivo({'provedor': 'auto'}) is not None
        elif k in ('claude', 'codex'):
            # só "conectado" se houver mesmo uma conta logada desse provedor
            pronto = any(info_conta(c)['conectada'] for c in contas() if c['provedor'] == k)
        else:
            pronto = bool(ch.get(k))
        out.append({'id': k, 'nome': v['nome'], 'pronto': pronto, 'precisa_chave': k not in ('claude', 'codex', 'auto')})
    return out


def erro_amigavel(t):
    """Traduz erros técnicos para frases que qualquer pessoa entende (o detalhe fica no servidor.log)."""
    b = (t or '').lower()
    regras = [
        (('not logged in', 'please run /login', 'invalid api key', 'oauth token', 'authentication', '401', 'unauthorized', 'login'),
         'Sua conta parece desconectada. Toque na ⚙️ e conecte de novo.'),
        (('rate limit', 'usage limit', 'limit reached', '429', 'quota', 'overloaded', '529'),
         'O limite de uso da sua conta acabou por agora. Tente mais tarde ou use outra conta.'),
        (('timed out', 'timeout', 'temporarily unavailable', 'connection', 'network', 'getaddrinfo', 'econn', 'enotfound', 'name resolution'),
         'Não consegui falar com a internet agora. Confira a conexão e tente de novo.'),
        (('no space', 'enospc'), 'O aparelho está sem espaço. Libere um pouco e tente de novo.'),
    ]
    for chaves_, msg in regras:
        if any(k in b for k in chaves_):
            return msg
    return 'Algo deu errado do meu lado. Tente de novo; se continuar, envie o relatório em Configurações.'


def efetivo(g):
    """Gota "Automática": usa a conta que estiver conectada (Claude primeiro, depois ChatGPT). None = nenhuma."""
    if g.get('provedor') != 'auto':
        return g
    for prov in ('claude', 'codex'):
        c = next((x for x in contas() if x['id'] == f'{prov}-principal'), None)
        if c and info_conta(c)['conectada']:
            return dict(g, provedor=prov, modelo='', conta='')
    return None


def gota_pronta(g):
    """A gota tem com o que responder? (conta logada no Claude/Codex, ou chave de API salva)."""
    g = efetivo(g)
    if g is None:
        return False
    if g['provedor'] in ('claude', 'codex'):
        cid = g.get('conta') or f"{g['provedor']}-principal"
        c = next((x for x in contas() if x['id'] == cid), None)
        return bool(c) and info_conta(c)['conectada']
    return bool(chaves().get(g['provedor']))


def slug(nome):
    s = unicodedata.normalize('NFD', nome.lower())
    s = re.sub(r'[^a-z0-9]+', '-', ''.join(c for c in s if unicodedata.category(c) != 'Mn')).strip('-')[:20] or 'gota'
    ids = {x['id'] for x in gotas()}
    base, n = s, 2
    while s in ids:
        s = f'{base}-{n}'; n += 1
    return s


# ---------- HTTP ----------

# ====================== fases 2–4: trabalho ao vivo, aprovações, anexos, ditado, reunião, pílulas, uso ======================

RECEBIDOS = f'{PASTA}/recebidos'
REUNIOES = f'{PASTA}/reunioes'
CAIXA = f'{PASTA}/caixa.json'
PILULAS = f'{PASTA}/pilulas.json'
AGENDA = f'{PASTA}/agenda.json'
WHISPER = f'{CASA}/whisper/whisper-cli'
MODELO_WHISPER = f'{CASA}/whisper/modelo.bin'
PASTA_REUNIOES_SD = '/sdcard/Documents/Reuniões'
PASTA_GOTA_SD = '/sdcard/Documents/Gota'
for _d in (RECEBIDOS, REUNIOES):
    os.makedirs(_d, mode=0o700, exist_ok=True)

_ev = threading.Condition()
_eventos, _seq, _ultimo_poll = [], [0], [0.0]
_aprov = {}


def publicar(tipo, **k):
    with _ev:
        _seq[0] += 1
        e = dict(k, tipo=tipo, seq=_seq[0], t=time.time())
        _eventos.append(e)
        del _eventos[:-300]
        _ev.notify_all()
    return e


def esperar_eventos(desde, espera):
    _ultimo_poll[0] = time.time()
    if desde < 0:   # app acabou de ligar: só o que está pendente
        with _ev:
            pend = [a['ev'] for a in _aprov.values() if a['resposta'] is None]
        caixa = [dict(m, tipo='mensagem', seq=0) for m in ler_json(CAIXA, [])]
        return pend + caixa, _seq[0]
    fim = time.time() + espera
    with _ev:
        while True:
            novos = [e for e in _eventos if e['seq'] > desde]
            if novos or time.time() >= fim:
                _ultimo_poll[0] = time.time()
                return novos, _seq[0]
            _ev.wait(max(0.1, fim - time.time()))


def gota_terminal():
    l = gotas()
    g = next((x for x in l if (efetivo(x) or {}).get('provedor') == 'claude' and x.get('visivel', True)), None) or l[0]
    return g['id']


def publicar_mensagem(gid, texto, titulo=''):
    """Mensagem que a gota mostra sozinha (reunião transcrita, resumo da semana…); fica guardada até o app ver."""
    m = {'id': uuid.uuid4().hex[:8], 'gota': gid, 'texto': texto, 'titulo': titulo, 't': time.time()}
    with _trava_global:
        l = ler_json(CAIXA, [])
        l.append(m)
        gravar_json(CAIXA, l[-30:])
        e = estado(gid)
        e['pendente'] = (e.get('pendente') or [])[-4:] + [texto[:6000]]
        gravar_json(f'{EST}/{gid}.json', e)
    publicar('mensagem', **m)


def descrever(tool, inp):
    inp = inp if isinstance(inp, dict) else {}
    nome = lambda x: os.path.basename(str(x or '').rstrip('/')) or str(x or '')
    if tool == 'Bash':
        return 'Rodando: ' + (inp.get('description') or inp.get('command') or '')[:90]
    if tool == 'Read':
        return 'Lendo ' + nome(inp.get('file_path'))
    if tool in ('Edit', 'MultiEdit', 'NotebookEdit'):
        return 'Editando ' + nome(inp.get('file_path') or inp.get('notebook_path'))
    if tool == 'Write':
        return 'Escrevendo ' + nome(inp.get('file_path'))
    if tool in ('Grep', 'Glob'):
        return 'Procurando “' + str(inp.get('pattern') or '')[:60] + '”'
    if tool == 'WebSearch':
        return 'Pesquisando: ' + str(inp.get('query') or '')[:80]
    if tool == 'WebFetch':
        return 'Abrindo ' + (urllib.parse.urlparse(str(inp.get('url') or '')).netloc or 'página')
    if tool in ('Agent', 'Task'):
        return 'Chamando ajudante: ' + str(inp.get('description') or '')[:80]
    if tool == 'Skill':
        return 'Usando a habilidade ' + str(inp.get('skill') or '')
    if tool.startswith('mcp__'):
        pt = tool.split('__')
        return 'Usando ' + pt[1].replace('claude_ai_', '').replace('_', ' ') + ' (' + pt[-1].replace('_', ' ') + ')'
    return 'Usando ' + tool


def ultima_fala(caminho):
    try:
        with open(caminho, 'rb') as f:
            f.seek(0, 2)
            f.seek(max(0, f.tell() - 400000))
            linhas = f.read().decode(errors='ignore').splitlines()
        for l in reversed(linhas):
            try:
                o = json.loads(l)
            except Exception:
                continue
            if o.get('type') == 'assistant':
                tx = [b.get('text', '') for b in (o.get('message') or {}).get('content') or [] if isinstance(b, dict) and b.get('type') == 'text']
                if any(t.strip() for t in tx):
                    return '\n'.join(tx)
    except Exception:
        pass
    return ''


def curto(t, n=160):
    t = re.sub(r'[*_`#>|]', '', t or '').strip()
    t = re.sub(r'\s+', ' ', t)
    return t if len(t) <= n else t[:n - 1].rstrip() + '…'


def receber_hook(d, gota_env):
    if gota_env == 'interno':
        return
    ev = d.get('hook_event_name')
    gid = gota_env if gota_env and any(g['id'] == gota_env for g in gotas()) else gota_terminal()
    origem = 'gota' if gota_env else 'terminal'
    if ev == 'UserPromptSubmit':
        publicar('trabalho', gota=gid, origem=origem, texto='Pensando…')
    elif ev == 'PreToolUse':
        publicar('trabalho', gota=gid, origem=origem, texto=descrever(d.get('tool_name') or '', d.get('tool_input')))
    elif ev == 'Stop':
        publicar('pronto', gota=gid, origem=origem, texto=curto(d.get('last_assistant_message') or ultima_fala(d.get('transcript_path'))))
    elif ev == 'Notification' and origem == 'terminal' and d.get('notification_type') != 'permission_prompt':
        m = d.get('message') or ''
        if 'waiting for your input' in m:
            m = 'O Claude do terminal está esperando você.'
        publicar('aviso', gota=gid, origem=origem, texto=curto(m))


def pedir_aprovacao(d, gota_env):
    """PermissionRequest do Claude do terminal: pergunta pela gota; sem resposta, cai na pergunta normal do terminal."""
    tool = d.get('tool_name') or ''
    if gota_env or tool in ('AskUserQuestion', 'ExitPlanMode') or time.time() - _ultimo_poll[0] > 75:
        return {}
    inp = d.get('tool_input') if isinstance(d.get('tool_input'), dict) else {}
    detalhe = inp.get('command') or inp.get('file_path') or inp.get('url') or json.dumps(inp, ensure_ascii=False)
    aid = uuid.uuid4().hex[:8]
    a = {'resposta': None}
    a['ev'] = publicar('aprovar', id=aid, gota=gota_terminal(), texto=descrever(tool, inp), detalhe=str(detalhe)[:500])
    with _ev:
        _aprov[aid] = a
        fim = time.time() + 100
        while a['resposta'] is None and time.time() < fim:
            _ev.wait(max(0.1, fim - time.time()))
        _aprov.pop(aid, None)
    r = a['resposta'] or 'terminal'
    publicar('aprovado', id=aid, resposta=r)
    log(f'aprovação {aid} {tool}: {r}')
    if r == 'permitir':
        return {'hookSpecificOutput': {'hookEventName': 'PermissionRequest', 'decision': {'behavior': 'allow'}}}
    if r == 'negar':
        return {'hookSpecificOutput': {'hookEventName': 'PermissionRequest',
                                       'decision': {'behavior': 'deny', 'message': 'A pessoa negou pela Gota.'}}}
    return {}


def responder_aprovacao(aid, resposta):
    with _ev:
        a = _aprov.get(aid)
        if a and resposta in ('permitir', 'negar', 'terminal'):
            a['resposta'] = resposta
            _ev.notify_all()
            return True
    return False


# ----- Mãos da Gota: a IA usa os apps pela gota (o app executa pelo complemento de acessibilidade) -----

_maos = {}

MAOS_CLI = r'''#!/usr/bin/env python3
"""maos: deixa a Gota usar os apps do aparelho (ler a tela, tocar, escrever, rolar, notificações)."""
import json, sys, urllib.request
AJUDA = """Mãos da Gota: use os apps do aparelho pela pessoa (só quando ela pedir).
  maos abrir PACOTE          abre um app (pacotes na lista de apps instalados)
  maos ler                   mostra o que está na tela, com números [N]
  maos tocar N               toca no item N (botões finais pedem confirmação da pessoa na tela)
  maos escrever N "texto"    escreve no campo N (não envia)
  maos rolar [baixo|cima] [N] rola a tela (ou a lista N)
  maos voltar | maos inicio  botão voltar / tela inicial
  maos notificacoes          lista as notificações [N]
  maos responder N "texto"   responde a notificação N (sempre com confirmação)
Depois de cada ação, rode maos ler para conferir o resultado."""
a = sys.argv[1:]
if not a or a[0] in ('ajuda', 'help', '-h', '--help'):
    print(AJUDA); sys.exit(0)
c = {'acao': a[0]}
try:
    if a[0] in ('tocar', 'escrever', 'responder'):
        c['id'] = int(a[1])
    if a[0] in ('escrever', 'responder'):
        c['texto'] = ' '.join(a[2:])
    if a[0] == 'abrir':
        c['pacote'] = a[1]
    if a[0] == 'rolar':
        c['direcao'] = a[1] if len(a) > 1 and a[1] in ('cima', 'baixo') else 'baixo'
        n = [x for x in a[1:] if x.isdigit()]
        c['id'] = int(n[0]) if n else -1
except (IndexError, ValueError):
    print(AJUDA); sys.exit(2)
tok = open('PASTA_GOTA/token-hook').read().strip()
req = urllib.request.Request('http://127.0.0.1:PORTA_GOTA/maos', data=json.dumps(c).encode(),
                             headers={'Authorization': 'Bearer ' + tok, 'Content-Type': 'application/json'})
r = json.loads(urllib.request.urlopen(req, timeout=200).read())
print(r.get('ok') or r.get('erro') or r)
sys.exit(0 if r.get('ok') else 1)
'''


def instalar_cli_maos():
    for nome, fonte in (('maos', MAOS_CLI), ('gota', GOTA_CLI)):
        cam = f'{CASA}/.local/bin/{nome}'
        novo = fonte.replace('PASTA_GOTA', PASTA).replace('PORTA_GOTA', str(PORTA))
        os.makedirs(os.path.dirname(cam), exist_ok=True)
        if not os.path.exists(cam) or open(cam).read() != novo:
            open(cam, 'w').write(novo)
            os.chmod(cam, 0o755)


def _maos_uma_vez(c, espera=40):
    mid = uuid.uuid4().hex[:8]
    publicar('maos', id=mid, gota='gota', comando=c)
    with _ev:
        _maos[mid] = None
        fim = time.time() + espera
        while _maos[mid] is None and time.time() < fim:
            _ev.wait(max(0.1, fim - time.time()))
        res = _maos.pop(mid, None)
    return res


def executar_maos(c):
    if time.time() - _ultimo_poll[0] > 75:
        return {'erro': 'A gota precisa estar ligada na tela para usar as Mãos. Peça para a pessoa abrir o app da Gota.'}
    res = _maos_uma_vez(c)
    if res is None:
        return {'erro': 'O aparelho não respondeu (a gota está ligada?).'}
    if res.get('confirmar'):
        aid = uuid.uuid4().hex[:8]
        a = {'resposta': None}
        a['ev'] = publicar('aprovar', id=aid, gota='gota', texto='🖐️ ' + res['confirmar'], detalhe='')
        with _ev:
            _aprov[aid] = a
            fim = time.time() + 120
            while a['resposta'] is None and time.time() < fim:
                _ev.wait(max(0.1, fim - time.time()))
            _aprov.pop(aid, None)
        publicar('aprovado', id=aid, resposta=a['resposta'] or 'negar')
        log(f'mãos: {res["confirmar"][:60]} → {a["resposta"]}')
        if a['resposta'] != 'permitir':
            return {'erro': 'A pessoa NÃO permitiu essa ação. Não tente de novo nem por outro caminho; pergunte o que ela prefere.'}
        res = _maos_uma_vez(dict(c, confirmado=True)) or {'erro': 'O aparelho não respondeu.'}
    return res


# ----- anexos, print e ditado -----

def salvar_arquivo(nome, dados):
    nome = re.sub(r'[^\w.\- ]', '_', os.path.basename(nome or 'arquivo'))[:80].strip() or 'arquivo'
    cam = f'{RECEBIDOS}/{time.strftime("%Y%m%d-%H%M%S")}-{nome}'
    with open(cam, 'wb') as f:
        f.write(base64.b64decode(dados))
    os.chmod(cam, 0o600)
    log(f'arquivo recebido: {os.path.basename(cam)} ({os.path.getsize(cam)} bytes)')
    return cam


def tirar_print(tela):
    # o print da tela chega com o serviço de acessibilidade (próxima versão); o app tira o print e manda pelo /arquivo
    raise RuntimeError('O print da tela chega numa próxima versão da Gota.')


def colar():
    raise RuntimeError('O texto ditado já está copiado: é só colar.')


def anexos_validos(lista):
    ok = []
    for a in (lista or [])[:6]:
        p = os.path.realpath(str(a))
        if p.startswith(RECEBIDOS + '/') and os.path.isfile(p):
            ok.append(p)
    return ok


def texto_com_anexos(texto, anexos):
    if not anexos:
        return texto
    return (texto or 'Veja o anexo.') + '\n\n(Anexos enviados pela Gota; abra com a ferramenta de leitura: ' + ', '.join(anexos) + ')'


# ----- reunião: grava no app, transcreve aqui (Whisper local) e resume -----

_reunioes = {}


def reuniao_inicio():
    rid = time.strftime('%Y%m%d-%H%M%S')
    open(f'{REUNIOES}/{rid}.pcm', 'wb').close()
    _reunioes[rid] = {'estado': 'gravando', 'parte': -1, 't0': time.time()}
    log(f'reunião {rid} iniciada')
    return rid


def reuniao_pedaco(rid, parte, dados):
    if not re.fullmatch(r'\d{8}-\d{6}', rid or '') or not os.path.exists(f'{REUNIOES}/{rid}.pcm'):
        raise RuntimeError('reunião não encontrada')
    st = _reunioes.setdefault(rid, {'estado': 'gravando', 'parte': -1, 't0': time.time()})
    if parte <= st['parte']:
        return   # repetido (o app reenviou)
    with open(f'{REUNIOES}/{rid}.pcm', 'ab') as f:
        f.write(base64.b64decode(dados))
    st['parte'] = parte


def _wav(pcm, wav, taxa=16000):
    n = os.path.getsize(pcm)
    with open(wav, 'wb') as o, open(pcm, 'rb') as i:
        o.write(b'RIFF' + struct.pack('<I', 36 + n) + b'WAVEfmt ' + struct.pack('<IHHIIHH', 16, 1, 1, taxa, taxa * 2, 2, 16)
                + b'data' + struct.pack('<I', n))
        shutil.copyfileobj(i, o)
    return n / (taxa * 2)


def claude_interno(prompt, modelo=None, ferramentas=False, timeout=1800):
    env = env_conta('claude-principal', 'claude')
    env['GOTA_ID'] = 'interno'
    cmd = ['claude', '-p', '--output-format', 'json'] + (['--model', modelo] if modelo else [])
    if ferramentas:
        cmd += ['--permission-mode', 'bypassPermissions']
    r = subprocess.run(cmd, input=prompt, capture_output=True, text=True, timeout=timeout, cwd=CASA, env=env)
    o = json.loads(r.stdout)
    if o.get('session_id'):
        open(f'{PASTA}/sessoes-robo.txt', 'a').write(o['session_id'] + '\n')
    return (o.get('result') or '').strip()


def processar_reuniao(rid, titulo):
    st = _reunioes.setdefault(rid, {})
    base = f'{REUNIOES}/{rid}'
    gid = gota_terminal()
    try:
        st['estado'] = 'transcrevendo'
        segundos = _wav(base + '.pcm', base + '.wav')
        publicar('trabalho', gota=gid, origem='reuniao', texto=f'Transcrevendo a reunião ({int(segundos // 60)} min)…')
        if segundos < 3:
            raise RuntimeError('a gravação ficou vazia')
        if not os.path.exists(WHISPER):
            raise RuntimeError('a transcrição de reuniões chega numa próxima versão da Gota')
        r = subprocess.run(['nice', '-n', '19', WHISPER, '-m', MODELO_WHISPER, '-f', base + '.wav', '-l', 'pt', '-t', '3',
                            '-otxt', '-of', base, '-np'], capture_output=True, text=True, timeout=6 * 3600)
        texto = open(base + '.txt').read().strip() if os.path.exists(base + '.txt') else ''
        if len(texto) < 15:
            raise RuntimeError('não consegui entender a fala (' + (r.stderr or '')[-150:] + ')')
        st['estado'] = 'resumindo'
        publicar('trabalho', gota=gid, origem='reuniao', texto='Resumindo a reunião…')
        resumo = claude_interno(
            'Abaixo está a transcrição automática (pode ter erros) de uma reunião gravada pela Gota. '
            'Escreva em português do Brasil, em Markdown simples: um resumo de 3 a 6 linhas, depois "Decisões" e '
            '"Tarefas" (com responsável e prazo quando aparecerem). Não invente nada que não esteja na fala.\n\n'
            f'TRANSCRIÇÃO:\n{texto}')
        quando = time.strftime('%d/%m/%Y %H:%M', time.strptime(rid, '%Y%m%d-%H%M%S'))
        nome_arq = time.strftime('%Y-%m-%d %Hh%M', time.strptime(rid, '%Y%m%d-%H%M%S')) + (f' {titulo}' if titulo else '')
        nome_arq = re.sub(r'[\\/:*?"<>|]', '-', nome_arq)[:90]
        os.makedirs(PASTA_REUNIOES_SD, exist_ok=True)
        dest = f'{PASTA_REUNIOES_SD}/{nome_arq}.md'
        with open(dest, 'w') as f:
            f.write(f'# {titulo or "Reunião"} ({quando}, {max(1, round(segundos / 60))} min)\n\n{resumo}\n\n---\n\n## Transcrição\n\n{texto}\n')
        st['estado'] = 'pronta'
        publicar_mensagem(gid, f'📝 Reunião transcrita ({max(1, round(segundos / 60))} min).\n\n{limpar(resumo)}\n\n'
                               f'Texto completo: Documentos › Reuniões › {nome_arq}.md', 'Reunião transcrita')
        log(f'reunião {rid} pronta ({segundos:.0f}s)')
    except Exception as ex:
        st['estado'] = 'erro'
        log(f'reunião {rid} erro: {ex}')
        publicar_mensagem(gid, f'Não consegui transcrever a reunião: {str(ex)[:200]}', 'Reunião')
    finally:
        for ext in ('.pcm', '.wav', '.txt'):   # o áudio não fica guardado
            try:
                os.remove(base + ext)
            except Exception:
                pass
        publicar('pronto', gota=gid, origem='reuniao', texto='')


# ----- pílulas (atalhos do chat) -----

PROMPT_SEMANA = ('Faça o resumo da minha semana (últimos 7 dias), curto e em tópicos: 1) o que fizemos juntos nas gotas '
                 '(sessões em ~/.claude/projects/*/*.jsonl modificadas nos últimos 7 dias; leia só o essencial), '
                 '2) arquivos novos importantes em /sdcard/Documents e /sdcard/Download, se der para ler, '
                 '3) pendências que ficaram abertas. Termine com 3 sugestões para a semana.')
PILULAS_PADRAO = [
    {'id': 'organizar', 'rotulo': '📝 Organizar o dia', 'texto': 'Me ajuda a organizar o meu dia: pergunte o que eu preciso fazer e monte uma lista curta, por prioridade.'},
    {'id': 'ideias', 'rotulo': '💡 Ideias', 'texto': 'Me dá 3 ideias rápidas e criativas. Antes, pergunte sobre o que eu quero ideias.'},
    {'id': 'uso', 'rotulo': '📊 Uso', 'acao': 'uso'},
    {'id': 'print', 'rotulo': '📸 Print', 'acao': 'print'},
    {'id': 'semana', 'rotulo': '🗓️ Semana', 'texto': PROMPT_SEMANA},
]

# atalhos que chegaram depois: entram uma vez na lista de quem já tinha a Gota (na frente)
PILULAS_NOVAS = [
    {'id': 'explicar', 'rotulo': '🔎 O que é isso?', 'acao': 'explicar'},
    {'id': 'perdi', 'rotulo': '📬 O que perdi?', 'texto': 'O que eu perdi? Veja minhas notificações (e, se precisar, abra as '
     'conversas com as Mãos) e me faça um resumo curto por pessoa ou grupo, destacando o que precisa da minha resposta.'},
    {'id': 'responder', 'rotulo': '✍️ Responder', 'texto': 'Veja nas notificações as mensagens que estão esperando minha '
     'resposta e sugira uma resposta curta para cada uma, no meu jeito de escrever. Mostre as sugestões numeradas e só envie '
     '(com maos responder) as que eu aprovar.'},
]


def pilulas():
    l = ler_json(PILULAS, None)
    if l is None:
        l = PILULAS_NOVAS + PILULAS_PADRAO
        gravar_json(PILULAS, l)
    cfg = ler_json(AGENDA, {})
    if not cfg.get('pilulas_v2'):
        ids = {x.get('id') for x in l}
        l = [x for x in PILULAS_NOVAS if x['id'] not in ids] + l
        gravar_json(PILULAS, l)
        cfg['pilulas_v2'] = True
        gravar_json(AGENDA, cfg)
    return l


def salvar_pilulas(l):
    ok = []
    for p in (l or [])[:20]:
        rot = str(p.get('rotulo') or '').strip()[:24]
        if not rot:
            continue
        item = {'id': re.sub(r'[^a-z0-9-]', '', str(p.get('id') or '')) or uuid.uuid4().hex[:6], 'rotulo': rot}
        if p.get('acao') in ('uso', 'print', 'reuniao', 'explicar'):
            item['acao'] = p['acao']
        else:
            item['texto'] = str(p.get('texto') or '').strip()[:2000]
            if not item['texto']:
                continue
        ok.append(item)
    gravar_json(PILULAS, ok)
    return ok


# ----- uso dos planos -----

_uso_cache = [0, None]
DIAS = ['seg', 'ter', 'qua', 'qui', 'sex', 'sáb', 'dom']


def _quando(ts):
    lt = time.localtime(ts)
    if time.strftime('%F', lt) == time.strftime('%F'):
        return 'hoje ' + time.strftime('%Hh%M', lt)
    return DIAS[lt.tm_wday] + ' ' + time.strftime('%Hh', lt)


def _iso(s):
    from datetime import datetime
    return datetime.fromisoformat(s.replace('Z', '+00:00')).timestamp()


def uso():
    if time.time() - _uso_cache[0] < 60 and _uso_cache[1]:
        return _uso_cache[1]
    saida = []
    for c in contas():
        info = info_conta(c)
        if not info['conectada']:
            continue
        nome = ('Claude' if c['provedor'] == 'claude' else 'ChatGPT') + (f' ({info["plano"]})' if info['plano'] else '')
        if len([x for x in contas() if x['provedor'] == c['provedor']]) > 1 and info['email']:
            nome += ' · ' + info['email'].split('@')[0]
        itens, obs = [], ''
        try:
            if c['provedor'] == 'claude':
                cred = ler_json(os.path.join(c.get('dir') or os.path.expanduser('~/.claude'), '.credentials.json'), {})
                tok = (cred.get('claudeAiOauth') or {}).get('accessToken', '')
                req = urllib.request.Request('https://api.anthropic.com/api/oauth/usage', headers={
                    'Authorization': f'Bearer {tok}', 'anthropic-beta': 'oauth-2025-04-20', 'User-Agent': 'claude-code/2.1.329'})
                d = json.loads(urllib.request.urlopen(req, timeout=20).read())
                for k, rot in (('five_hour', '5 horas'), ('seven_day', 'Semana')):
                    v = d.get(k)
                    if isinstance(v, dict) and v.get('utilization') is not None:
                        itens.append({'nome': rot, 'pct': round(v['utilization']), 'renova': _quando(_iso(v['resets_at'])) if v.get('resets_at') else ''})
            else:
                arqs = sorted(__import__('glob').glob(os.path.join(c.get('dir') or os.path.expanduser('~/.codex'), 'sessions/*/*/*/*.jsonl')),
                              key=os.path.getmtime)
                rl = None
                for a in reversed(arqs[-5:]):
                    with open(a, 'rb') as f:
                        f.seek(0, 2); f.seek(max(0, f.tell() - 300000))
                        for l in reversed(f.read().decode(errors='ignore').splitlines()):
                            if '"rate_limits"' in l:
                                try:
                                    o = json.loads(l)
                                    rl = (o.get('payload') or {}).get('rate_limits') or o.get('rate_limits')
                                except Exception:
                                    rl = None
                                if rl:
                                    obs = 'medido no último uso, ' + _quando(os.path.getmtime(a))
                                    break
                    if rl:
                        break
                for k in ('primary', 'secondary'):
                    v = (rl or {}).get(k)
                    if v:
                        wm = v.get('window_minutes') or 0
                        rot = 'Semana' if wm >= 10000 else '5 horas' if wm <= 300 else f'{wm // 60} horas'
                        itens.append({'nome': rot, 'pct': round(v.get('used_percent') or 0), 'renova': _quando(v['resets_at']) if v.get('resets_at') else ''})
        except Exception as ex:
            obs = 'não consegui ler agora'
            log(f'uso {c["id"]}: {ex}')
        saida.append({'conta': nome, 'itens': itens, 'obs': obs})
    linhas = []
    for s in saida:
        partes = [f'{i["nome"]}: {i["pct"]}%' + (f' (renova {i["renova"]})' if i['renova'] else '') for i in s['itens']]
        linhas.append(f'{s["conta"]}\n' + ('\n'.join('• ' + p for p in partes) if partes else '• sem dados') + (f'\n({s["obs"]})' if s['obs'] else ''))
    r = {'contas': saida, 'texto': '📊 Uso dos planos\n\n' + ('\n\n'.join(linhas) if linhas else 'Nenhuma conta conectada ainda. Conecte a sua em Configurações › Contas.')}
    _uso_cache[:] = [time.time(), r]
    return r


# ----- resumo semanal (segunda de manhã) -----

def resumo_semanal():
    gid = gota_terminal()
    try:
        publicar('trabalho', gota=gid, origem='semana', texto='Preparando o resumo da semana…')
        u = uso()['texto']
        txt = claude_interno(f'(Quem pede: {usuario()}.) ' + PROMPT_SEMANA + '\n\nUso dos planos agora:\n' + u, ferramentas=True)
        os.makedirs(PASTA_GOTA_SD, exist_ok=True)
        with open(f'{PASTA_GOTA_SD}/Resumo da semana {time.strftime("%Y-%m-%d")}.md', 'w') as f:
            f.write(f'# Resumo da semana ({time.strftime("%d/%m/%Y")})\n\n{txt}\n')
        publicar_mensagem(gid, '🗓️ Resumo da semana\n\n' + limpar(txt), 'Resumo da semana')
        log('resumo semanal pronto')
    except Exception as ex:
        log(f'resumo semanal erro: {ex}')
    finally:
        publicar('pronto', gota=gid, origem='semana', texto='')


LEMBRETES = f'{PASTA}/lembretes.json'
REPETIR = ('nao', 'diario', 'dias_uteis', 'semanal', 'mensal')


def _proximo(ts, rep, dia=None):
    import calendar
    from datetime import datetime, timedelta
    d = datetime.fromtimestamp(ts)
    dia = dia or d.day
    while d.timestamp() <= time.time():
        if rep == 'diario':
            d += timedelta(days=1)
        elif rep == 'dias_uteis':
            d += timedelta(days=1)
            while d.weekday() >= 5:
                d += timedelta(days=1)
        elif rep == 'semanal':
            d += timedelta(days=7)
        elif rep == 'mensal':
            m = d.month % 12 + 1
            a = d.year + (1 if m == 1 else 0)
            d = d.replace(year=a, month=m, day=min(dia, calendar.monthrange(a, m)[1]))
        else:
            return None
    return d.timestamp()


def lembretes():
    return sorted(ler_json(LEMBRETES, []), key=lambda x: x.get('quando', 0))


def descrever_lembrete(l):
    from datetime import datetime
    d = datetime.fromtimestamp(l['quando'])
    rep = {'nao': '', 'diario': ' · todo dia', 'dias_uteis': ' · dias úteis', 'semanal': ' · toda semana',
           'mensal': ' · todo mês'}[l.get('repetir', 'nao')]
    return f"{DIAS[d.weekday()]} {d.strftime('%d/%m %H:%M')}{rep}"


def criar_lembrete(d):
    from datetime import datetime
    texto = str(d.get('texto') or '').strip()[:300]
    tarefa = str(d.get('tarefa') or '').strip()[:600]
    rep = d.get('repetir') if d.get('repetir') in REPETIR else 'nao'
    if not texto and not tarefa:
        raise RuntimeError('Lembrete sem texto.')
    try:
        ts = datetime.fromisoformat(str(d.get('quando') or '').strip()).timestamp()
    except Exception:
        raise RuntimeError('Não entendi a data do lembrete.')
    dia = datetime.fromtimestamp(ts).day
    if ts <= time.time():
        ts = _proximo(ts, rep, dia)
        if ts is None:
            raise RuntimeError('Esse horário já passou.')
    l = {'id': uuid.uuid4().hex[:8], 'texto': texto or tarefa, 'tarefa': tarefa, 'repetir': rep, 'quando': ts, 'dia': dia,
         'gota': str(d.get('gota') or 'gota')[:30], 'criado': time.time()}
    with _trava_global:
        ls = ler_json(LEMBRETES, [])
        ls.append(l)
        gravar_json(LEMBRETES, ls[-200:])
    log(f'lembrete criado {l["id"]} {rep}')
    return dict(l, descricao=descrever_lembrete(l))


def apagar_lembrete(lid):
    with _trava_global:
        ls = ler_json(LEMBRETES, [])
        novo = [x for x in ls if x.get('id') != lid]
        gravar_json(LEMBRETES, novo)
    return len(novo) != len(ls)


def rodar_tarefa(l):
    gid = l.get('gota') or 'gota'
    try:
        g = gota(gid)
        if not gota_pronta(g):
            publicar_mensagem(gid, f'⏰ {l["texto"]}\n\n(Não consegui fazer a rotina: conecte uma conta de IA.)', 'Rotina')
            return
        g = efetivo(g)
        publicar('trabalho', gota=gid, origem='rotina', texto='Fazendo a rotina: ' + l['texto'][:60])
        pedido = (f'[Agora: {agora_texto()}]\n[Rotina agendada pela pessoa; ela não está olhando agora. Faça e responda '
                  f'curto, pronto para ler como notificação. Não peça confirmação; se a tarefa exigir enviar, pagar ou '
                  f'apagar algo, não faça: só prepare e conte o que falta.]\n{l["tarefa"]}')
        with trava(g['id']):
            resp = (responder_claude(g, pedido) if g['provedor'] == 'claude'
                    else responder_codex(g, pedido) if g['provedor'] == 'codex' else responder_api(g, pedido))
        publicar_mensagem(gid, f'⏰ {l["texto"]}\n\n{resp}', 'Rotina')
    except Exception as ex:
        log(f'rotina erro: {ex}')
        publicar_mensagem(gid, f'⏰ {l["texto"]}\n\n(A rotina falhou: {erro_amigavel(str(ex))})', 'Rotina')
    finally:
        publicar('pronto', gota=gid, origem='rotina', texto='')


def verificar_lembretes():
    agora = time.time()
    vencidos = []
    with _trava_global:
        ls = ler_json(LEMBRETES, [])
        mudou = False
        for l in list(ls):
            if l.get('quando', 0) <= agora:
                vencidos.append(dict(l))
                prox = _proximo(l['quando'], l.get('repetir', 'nao'), l.get('dia'))
                if prox is None:
                    ls.remove(l)
                else:
                    l['quando'] = prox
                mudou = True
        if mudou:
            gravar_json(LEMBRETES, ls)
    for l in vencidos:
        if agora - l['quando'] > 6 * 3600:      # aparelho ficou desligado: não dispara coisa muito velha
            continue
        if l.get('tarefa'):
            threading.Thread(target=rodar_tarefa, args=(l,), daemon=True).start()
        else:
            publicar_mensagem(l.get('gota') or 'gota', '⏰ ' + l['texto'], 'Lembrete')


GOTA_CLI = r'''#!/usr/bin/env python3
"""gota: acesso a coisas do aparelho (agenda, contatos, lembretes)."""
import json, sys, urllib.request
AJUDA = """Comandos do aparelho:
  gota agenda [DIAS]        compromissos da agenda do aparelho (padrão: 7 dias)
  gota contatos NOME        telefone e e-mail dos contatos com esse nome
  gota lembretes            lembretes e rotinas marcados
Para CRIAR lembrete ou rotina use o botão de ação lembrete (a pessoa toca para confirmar)."""
a = sys.argv[1:]
if not a or a[0] not in ('agenda', 'contatos', 'lembretes'):
    print(AJUDA); sys.exit(0 if not a or a[0] in ('ajuda', 'help') else 2)
c = {'acao': a[0]}
if a[0] == 'agenda':
    c['dias'] = int(a[1]) if len(a) > 1 and a[1].isdigit() else 7
if a[0] == 'contatos':
    if len(a) < 2:
        print('Diga o nome: gota contatos Maria'); sys.exit(2)
    c['texto'] = ' '.join(a[1:])
tok = open('PASTA_GOTA/token-hook').read().strip()
req = urllib.request.Request('http://127.0.0.1:PORTA_GOTA/aparelho', data=json.dumps(c).encode(),
                             headers={'Authorization': 'Bearer ' + tok, 'Content-Type': 'application/json'})
r = json.loads(urllib.request.urlopen(req, timeout=90).read())
print(r.get('ok') or r.get('erro') or r)
sys.exit(0 if r.get('ok') else 1)
'''


def aparelho(c):
    if c.get('acao') == 'lembretes':
        ls = lembretes()
        if not ls:
            return {'ok': 'Nenhum lembrete marcado.'}
        return {'ok': '\n'.join(f"- {descrever_lembrete(l)}: {l['texto']}" + (' (rotina)' if l.get('tarefa') else '') for l in ls)}
    if time.time() - _ultimo_poll[0] > 75:
        return {'erro': 'A gota precisa estar ligada na tela para isso. Peça para a pessoa abrir o app da Gota.'}
    res = _maos_uma_vez(c)
    return res or {'erro': 'O aparelho não respondeu (a gota está ligada?).'}


def agendador():
    n = 0
    while True:
        time.sleep(20)
        try:
            verificar_lembretes()
        except Exception as ex:
            log(f'lembretes: {ex}')
        n += 1
        if n % 15:
            continue
        try:
            lt = time.localtime()
            semana = time.strftime('%G-%V')
            cfg = ler_json(AGENDA, {})
            if lt.tm_wday == 0 and lt.tm_hour >= 8 and cfg.get('resumo_semana') != semana and cfg.get('semanal', True):
                cfg['resumo_semana'] = semana
                gravar_json(AGENDA, cfg)
                threading.Thread(target=resumo_semanal, daemon=True).start()
        except Exception as ex:
            log(f'agendador: {ex}')


class H(BaseHTTPRequestHandler):
    def _json(self, code, obj):
        b = json.dumps(obj, ensure_ascii=False).encode()
        self.send_response(code); self.send_header('Content-Type', 'application/json; charset=utf-8')
        self.send_header('Content-Length', str(len(b))); self.end_headers(); self.wfile.write(b)

    def _ok(self):
        try:
            tok = open(f'{PASTA}/token').read().strip()   # relido a cada pedido (o app pode reparear)
        except Exception:
            return False
        return len(tok) >= 24 and hmac.compare_digest(self.headers.get('Authorization') or '', f'Bearer {tok}')

    def do_GET(self):
        if self.path == '/status':
            return self._json(200, {'ok': True})
        self._json(404, {'erro': 'não encontrado'})

    def _ok_hook(self):
        try:
            tok = open(f'{PASTA}/token-hook').read().strip()
        except Exception:
            return False
        return len(tok) >= 24 and hmac.compare_digest(self.headers.get('Authorization') or '', f'Bearer {tok}')

    def do_POST(self):
        if self.path == '/aparelho' and self._ok_hook():
            n = int(self.headers.get('Content-Length') or 0)
            try:
                c = json.loads(self.rfile.read(n) or b'{}')
                c = {k: c[k] for k in ('acao', 'dias', 'texto') if k in c}
                return self._json(200, aparelho(c))
            except Exception as ex:
                log(f'erro /aparelho: {ex}')
                return self._json(200, {'erro': str(ex)[:200]})
        if self.path == '/maos' and self._ok_hook():
            n = int(self.headers.get('Content-Length') or 0)
            try:
                c = json.loads(self.rfile.read(n) or b'{}')
                c = {k: c[k] for k in ('acao', 'id', 'texto', 'pacote', 'direcao') if k in c}
                return self._json(200, executar_maos(c))
            except Exception as ex:
                log(f'erro /maos: {ex}')
                return self._json(200, {'erro': str(ex)[:200]})
        if self.path in ('/hook', '/aprovar') and self._ok_hook():
            n = int(self.headers.get('Content-Length') or 0)
            try:
                d = json.loads(self.rfile.read(n) or b'{}')
                gid = (self.headers.get('X-Gota') or '').strip()
                if self.path == '/hook':
                    receber_hook(d, gid)
                    return self._json(200, {})
                return self._json(200, pedir_aprovacao(d, gid))
            except Exception as ex:
                log(f'erro {self.path}: {ex}')
                return self._json(200, {})
        if not self._ok():
            return self._json(401, {'erro': 'não autorizado'})
        n = int(self.headers.get('Content-Length') or 0)
        try:
            d = json.loads(self.rfile.read(n) or b'{}')
        except Exception:
            return self._json(400, {'erro': 'json inválido'})
        try:
            return self.rota(d)
        except (BrokenPipeError, ConnectionResetError):
            return   # o app fechou a conexão (ex.: reiniciou); nada a fazer
        except Exception as ex:
            log(f'erro {self.path}: {ex}')
            return self._json(500, {'erro': erro_amigavel(str(ex))})

    def rota(self, d):
        p = self.path
        if p == '/sair':   # o app pede para reiniciar (ex.: atualização do cérebro)
            log('saindo a pedido do app')
            threading.Timer(0.3, lambda: os._exit(0)).start()
            return self._json(200, {'ok': True})
        if p == '/gotas':
            return self._json(200, {'gotas': [dict(x, pronta=gota_pronta(x), efetivo=(efetivo(x) or {}).get('provedor', ''))
                                              for x in gotas()], 'cores': CORES})
        if p == '/provedores':
            return self._json(200, {'provedores': provedores()})
        if p == '/modelos':
            return self._json(200, {'modelos': modelos(d.get('provedor', ''))})
        if p == '/provedores/chave':
            prov, ch = d.get('provedor'), (d.get('chave') or '').strip()
            if prov not in CATALOGO or prov in ('claude', 'codex'):
                return self._json(400, {'erro': 'provedor inválido'})
            if ch:
                try:
                    # o /models do OpenRouter é público (aceitaria qualquer chave); o /key exige uma chave válida
                    requisitar(f'{CATALOGO[prov]["base"]}/' + ('key' if prov == 'openrouter' else 'models'), ch, timeout=20)
                except Exception as ex:
                    log(f'chave {prov} recusada: {ex}')
                    return self._json(400, {'erro': 'Essa chave não funcionou. Confira se copiou a chave inteira e se ela ainda está ativa.' if '401' in str(ex) or '403' in str(ex) else erro_amigavel(str(ex))})
            c = chaves(); c[prov] = ch; gravar_json(PROV, c, privado=True); _cache.pop(prov, None)
            log(f'chave {prov} {"salva" if ch else "removida"}')
            return self._json(200, {'ok': True})
        if p == '/contas':
            return self._json(200, {'contas': [info_conta(c) for c in contas()]})
        if p == '/contas/login':
            return self._json(200, iniciar_login(d.get('provedor')))
        if p == '/contas/codigo':
            return self._json(200, enviar_codigo(d.get('id', ''), d.get('codigo', '')))
        if p == '/contas/status':
            return self._json(200, status_login(d.get('id', ''), esperar=min(int(d.get('esperar', 0)), 20)))
        if p == '/contas/cancelar':
            cancelar_login(d.get('id', ''))
            return self._json(200, {'ok': True})
        if p == '/contas/remover':
            remover_conta(d.get('id', ''))
            return self._json(200, {'ok': True})
        if p == '/eventos':
            ev, seq = esperar_eventos(int(d.get('desde', -1)), min(float(d.get('esperar', 25)), 30))
            return self._json(200, {'eventos': ev, 'seq': seq})
        if p == '/caixa/lida':
            with _trava_global:
                gravar_json(CAIXA, [m for m in ler_json(CAIXA, []) if m.get('id') != d.get('id')])
            return self._json(200, {'ok': True})
        if p == '/aprovacao':
            return self._json(200, {'ok': responder_aprovacao(d.get('id', ''), d.get('resposta', ''))})
        if p == '/arquivo':
            cam = salvar_arquivo(d.get('nome', ''), d.get('dados', ''))
            return self._json(200, {'caminho': cam, 'nome': os.path.basename(cam)[16:]})
        if p == '/print':
            cam = tirar_print(int(d.get('tela', 0)))
            return self._json(200, {'caminho': cam, 'nome': 'print da tela'})
        if p == '/colar':
            colar()
            return self._json(200, {'ok': True})
        if p == '/reuniao/inicio':
            return self._json(200, {'id': reuniao_inicio()})
        if p == '/reuniao/pedaco':
            reuniao_pedaco(d.get('id', ''), int(d.get('parte', 0)), d.get('dados', ''))
            return self._json(200, {'ok': True})
        if p == '/reuniao/fim':
            rid = d.get('id', '')
            if not os.path.exists(f'{REUNIOES}/{rid}.pcm'):
                return self._json(400, {'erro': 'reunião não encontrada'})
            threading.Thread(target=processar_reuniao, args=(rid, str(d.get('titulo') or '').strip()[:60]), daemon=True).start()
            return self._json(200, {'ok': True})
        if p == '/reuniao/cancelar':
            rid = d.get('id', '')
            if re.fullmatch(r'\d{8}-\d{6}', rid):
                try: os.remove(f'{REUNIOES}/{rid}.pcm')
                except Exception: pass
            return self._json(200, {'ok': True})
        if p == '/pilulas':
            return self._json(200, {'pilulas': pilulas()})
        if p == '/pilulas/salvar':
            return self._json(200, {'pilulas': salvar_pilulas(d.get('pilulas'))})
        if p == '/uso':
            return self._json(200, uso())
        if p == '/lembretes':
            return self._json(200, {'lembretes': [dict(l, descricao=descrever_lembrete(l)) for l in lembretes()]})
        if p == '/lembretes/criar':
            try:
                return self._json(200, {'lembrete': criar_lembrete(d)})
            except Exception as ex:
                return self._json(200, {'erro': str(ex)[:200]})
        if p == '/lembretes/apagar':
            return self._json(200, {'ok': apagar_lembrete(str(d.get('id') or ''))})
        if p == '/config':
            cfg = ler_json(AGENDA, {})
            if 'semanal' in d:
                cfg['semanal'] = bool(d['semanal'])
                gravar_json(AGENDA, cfg)
            c2 = ler_json(CONFIG, {})
            if 'nome' in d:
                c2['nome'] = str(d['nome']).strip()[:40]
            if 'simples' in d:
                c2['simples'] = bool(d['simples'])
            if 'estilo' in d:
                c2['estilo'] = str(d['estilo']).strip()[:600]
            if any(k in d for k in ('nome', 'simples', 'estilo')):
                gravar_json(CONFIG, c2)
            return self._json(200, {'semanal': cfg.get('semanal', True), 'nome': c2.get('nome', ''),
                                    'simples': bool(c2.get('simples')), 'estilo': c2.get('estilo', '')})
        if p == '/semana/agora':
            threading.Thread(target=resumo_semanal, daemon=True).start()
            return self._json(200, {'ok': True})
        if p == '/gotas/salvar':
            g = d.get('gota') or {}
            nome = (g.get('nome') or '').strip()[:30]
            if not nome:
                return self._json(400, {'erro': 'Dê um nome para a gota'})
            if g.get('provedor') not in CATALOGO:
                return self._json(400, {'erro': 'Provedor inválido'})
            lista = gotas()
            atual = next((x for x in lista if x['id'] == g.get('id')), None)
            novo = {'id': atual['id'] if atual else slug(nome), 'nome': nome,
                    'cor': g.get('cor') if g.get('cor') in CORES else 'azul', 'provedor': g['provedor'],
                    'modelo': (g.get('modelo') or '').strip()[:120], 'persona': (g.get('persona') or '').strip()[:2000],
                    'visivel': bool(g.get('visivel', True)),
                    'roupa': g.get('roupa') if g.get('roupa') in ROUPAS else 'auto',
                    'conta': g.get('conta') if any(c['id'] == g.get('conta') and c['provedor'] == g.get('provedor') for c in contas()) else ''}
            if atual:
                lista[lista.index(atual)] = novo
            else:
                lista.append(novo)
            gravar_json(GOTAS, lista)
            log(f'gota salva: {novo["id"]} ({novo["provedor"]} {novo["modelo"]})')
            return self._json(200, {'gota': novo})
        if p == '/gotas/apagar':
            lista = [x for x in gotas() if x['id'] != d.get('id')]
            if not lista:
                return self._json(400, {'erro': 'Precisa sobrar pelo menos uma gota'})
            gravar_json(GOTAS, lista)
            try: os.remove(f'{EST}/{d.get("id")}.json')
            except Exception: pass
            return self._json(200, {'ok': True})
        if p == '/nova':
            g = gota(d.get('gota', 'gota'))
            gravar_json(f'{EST}/{g["id"]}.json', {})
            log(f'nova conversa: {g["id"]}')
            return self._json(200, {'ok': True})
        if p == '/maos-resultado':
            with _ev:
                if d.get('id') in _maos:
                    r0 = d.get('resultado') if isinstance(d.get('resultado'), dict) else {'erro': 'resposta inválida'}
                    _maos[d['id']] = {k: str(v)[:20000] for k, v in r0.items() if k in ('ok', 'erro', 'confirmar')}
                    _ev.notify_all()
            return self._json(200, {'ok': True})
        if p == '/apps':
            l = []
            for x in (d.get('apps') or [])[:400]:
                nome, pac = str(x.get('nome') or '')[:60].replace(';', ','), str(x.get('pacote') or '')[:120]
                if nome and re.fullmatch(r'[A-Za-z0-9_.]+', pac):
                    l.append({'nome': nome, 'pacote': pac})
            gravar_json(f'{PASTA}/apps.json', sorted(l, key=lambda x: x['nome'].lower()))
            return self._json(200, {'ok': True, 'total': len(l)})
        if p == '/escrever':
            try:
                t = escrever_unico((d.get('pedido') or '').strip()[:2000], (d.get('campo') or '')[:6000], d.get('modo') or 'pedido')
                return self._json(200, {'texto': t})
            except Exception as ex:
                log(f'escrever: {ex}')
                return self._json(200, {'erro': str(ex)[:200]})
        if p == '/chat':
            texto = (d.get('texto') or '').strip()[:4000]
            anexos = anexos_validos(d.get('anexos'))
            if not texto and not anexos:
                return self._json(400, {'erro': 'mensagem vazia'})
            g = gota(d.get('gota', 'gota'))
            if not gota_pronta(g):
                if g['provedor'] == 'auto':
                    msg = ('Para eu conseguir responder, conecte uma conta de IA: toque na engrenagem ⚙️ aqui em cima '
                           'e escolha Claude ou ChatGPT. Leva menos de um minuto!')
                elif g['provedor'] in ('claude', 'codex'):
                    nome_p = 'do Claude' if g['provedor'] == 'claude' else 'do ChatGPT'
                    msg = (f'Esta gota usa a sua conta {nome_p}, que ainda não está conectada: toque na engrenagem ⚙️ '
                           'aqui em cima e depois em Conectar.')
                else:
                    msg = (f'Esta gota usa o {CATALOGO[g["provedor"]]["nome"].split(" (")[0]}, que precisa de uma chave: '
                           'toque na engrenagem ⚙️ e cole a chave em Provedores.')
                return self._json(200, {'resposta': msg})
            g = efetivo(g)
            with trava(g['id']):
                e = estado(g['id'])
                pend = e.pop('pendente', None)
                if pend:
                    gravar_json(f'{EST}/{g["id"]}.json', e)
                    texto = ('[Contexto: desde a última conversa você (a gota) mostrou sozinha estas mensagens à pessoa:\n'
                             + '\n---\n'.join(pend) + ']\n\n' + texto)
                if d.get('relogio'):
                    texto = ('[Mensagem enviada pelo relógio: responda em no máximo 2 frases curtas, sem listas e sem '
                             'botões de ação, porque aparece numa tela pequena]\n' + texto)
                if d.get('bloqueado'):
                    texto = ('[O celular está BLOQUEADO e qualquer pessoa pode estar falando: responda só perguntas gerais e '
                             'ajude com alarme, timer e lembrete. Não use as Mãos, não leia mensagens, agenda, contatos nem '
                             'arquivos, e não fale de dados pessoais; para isso peça para desbloquear]\n' + texto)
                texto = f'[Agora: {agora_texto()}]\n' + texto
                t0 = time.time()
                resp = (responder_claude(g, texto_com_anexos(texto, anexos)) if g['provedor'] == 'claude'
                        else responder_codex(g, texto_com_anexos(texto, anexos)) if g['provedor'] == 'codex'
                        else responder_api(g, texto, anexos))
                log(f'ok {g["id"]} {time.time()-t0:.1f}s')
                return self._json(200, {'resposta': resp})
        self._json(404, {'erro': 'não encontrado'})

    def log_message(self, *a):
        pass


ESCREVER = """Você é o teclado da Gota de {usuario}: escreve um texto que vai direto para um campo de outro app
(WhatsApp, e-mail, busca…). Devolva SOMENTE o texto final, pronto para enviar: sem aspas, sem explicações, sem
"Aqui está", sem markdown. Português do Brasil, a não ser que o pedido ou o texto do campo estejam em outra língua.
Não invente fatos nem dados (números, endereços, valores); se faltar algo, escreva de um jeito que não precise dele."""

MODOS_ESCREVER = {
    'melhorar': 'Corrija a ortografia e a pontuação e deixe o texto do campo mais claro e natural, mantendo o sentido, '
                'o tom e o tamanho parecidos.',
    'pedido': 'Escreva o texto que a pessoa pediu. Se o campo já tiver texto, use-o como contexto ou rascunho.',
}


def escrever_unico(pedido, campo, modo):
    """Um texto só, sem histórico (não aparece nas conversas). Usa a conta da gota principal."""
    g = efetivo(gota('gota'))
    if g is None or not gota_pronta(g):
        raise RuntimeError('conecte uma conta de IA no app da Gota')
    prompt = (ESCREVER.format(usuario=usuario()) + '\n\nTarefa: ' + MODOS_ESCREVER.get(modo, MODOS_ESCREVER['pedido'])
              + ('\nPedido da pessoa: ' + pedido if pedido else '')
              + '\nTexto que já está no campo: ' + (campo if campo else '(vazio)'))
    if g['provedor'] == 'claude':
        env = env_conta(g.get('conta') or 'claude-principal', 'claude')
        env['GOTA_ID'] = 'interno'
        r = subprocess.run(['claude', '-p', '--output-format', 'json', '--tools', ''], input=prompt, capture_output=True,
                           text=True, timeout=180, cwd=CASA, env=env)
        o = json.loads(r.stdout or '{}')
        if o.get('session_id'):
            open(f'{PASTA}/sessoes-robo.txt', 'a').write(o['session_id'] + '\n')
        t = o.get('result') or ''
    elif g['provedor'] == 'codex':
        r = subprocess.run(['codex', 'exec', '--skip-git-repo-check', '--json', '--dangerously-bypass-approvals-and-sandbox', '-'],
                           input=prompt, capture_output=True, text=True, timeout=180, cwd=CASA,
                           env=env_conta(g.get('conta') or 'codex-principal', 'codex'))
        t = ''
        for linha in r.stdout.splitlines():
            try:
                ev = json.loads(linha)
            except Exception:
                continue
            if ev.get('type') == 'item.completed' and (ev.get('item') or {}).get('type') == 'agent_message':
                t = ev['item'].get('text', '')
    else:
        prov = g['provedor']
        o = requisitar(f'{CATALOGO[prov]["base"]}/chat/completions', chaves().get(prov),
                       {'model': g['modelo'], 'messages': [{'role': 'user', 'content': prompt}]}, timeout=180)
        t = o['choices'][0]['message'].get('content') or ''
    t = t.strip()
    if len(t) > 1 and t[0] == t[-1] and t[0] in '"“”\'':
        t = t[1:-1].strip()
    if not t:
        raise RuntimeError('a IA não devolveu texto')
    return t


def configurar_ganchos():
    """Liga o Claude Code à Gota: mostra o que ele está fazendo e pede aprovação pelo cartão laranja."""
    th = f'{PASTA}/token-hook'
    if not os.path.exists(th):
        os.umask(0o077)
        open(th, 'w').write(base64.urlsafe_b64encode(os.urandom(32)).decode().rstrip('='))
    tok = open(th).read().strip()
    cfg_p = f'{CASA}/.claude/settings.json'
    os.makedirs(os.path.dirname(cfg_p), exist_ok=True)
    cfg = ler_json(cfg_p, {})

    def gancho(rota, timeout):
        return [{'hooks': [{'type': 'http', 'url': f'http://127.0.0.1:{PORTA}{rota}', 'timeout': timeout,
                            'headers': {'Authorization': f'Bearer {tok}', 'X-Gota': '$GOTA_ID'}, 'allowedEnvVars': ['GOTA_ID']}]}]
    novo = {ev: gancho('/hook', 3) for ev in ('UserPromptSubmit', 'PreToolUse', 'Stop', 'Notification')}
    novo['PermissionRequest'] = gancho('/aprovar', 120)
    if cfg.get('hooks') != novo:
        cfg['hooks'] = novo
        gravar_json(cfg_p, cfg, privado=True)


if __name__ == '__main__':
    try:
        configurar_ganchos()
    except Exception as ex:
        log(f'ganchos: {ex}')
    try:
        instalar_cli_maos()
    except Exception as ex:
        log(f'maos: {ex}')
    gotas()
    pilulas()
    threading.Thread(target=agendador, daemon=True).start()
    log('servidor iniciado')
    ThreadingHTTPServer(('127.0.0.1', PORTA), H).serve_forever()

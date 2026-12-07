#!/usr/bin/env python3
"""Cérebro da Gota: roda no Linux embutido no app e recebe as mensagens dele (127.0.0.1:GOTA_PORTA).
Gotas do Claude rodam o Claude Code (mesmos poderes do terminal); as outras usam APIs compatíveis com OpenAI
(OpenRouter, Ollama local, OpenAI, Gemini, DeepSeek, Groq). Configuração em gotas.json e provedores.json (chaves, 600)."""
import base64, fcntl, secrets, tempfile, urllib.parse, hashlib, hmac, json, os, pty, re, shutil, signal, struct, subprocess, termios, threading, time, urllib.request, uuid, unicodedata
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
try:
    import integracoes as I   # Integrações (servidores MCP): catálogo, login, permissão por gota
except Exception as _ex:   # sem o arquivo (atualização incompleta): o resto do cérebro continua funcionando
    I = None
    _erro_integracoes = str(_ex)
try:
    import rede as R   # Rede de gotas: gotas dos outros aparelhos da mesma Conta Gota (mensagens trancadas com a frase)
except Exception as _ex:
    R = None
    _erro_rede = str(_ex)
try:
    import cofre as CF   # Cofre: senhas, logins, chaves e tokens trancados; as gotas usam sem ver ({{cofre:nome}})
except Exception as _ex:
    CF = None
    _erro_cofre = str(_ex)
try:
    import habilidades as HB   # Habilidades: pastas com SKILL.md (+ scripts) que se liga em cada gota
except Exception as _ex:
    HB = None
    _erro_habilidades = str(_ex)
try:
    import email_contas as E   # E-mail: app do celular (notificações) e contas por IMAP/SMTP com senha de app
except Exception as _ex:
    E = None
    _erro_email = str(_ex)

PASTA = os.environ.get('GOTA_DIR') or os.path.expanduser('~/gota')
PORTA = int(os.environ.get('GOTA_PORTA') or 8766)
CASA = os.path.expanduser('~')
PC = os.environ.get('GOTA_PLATAFORMA') == 'linux'   # Gota para computador (Linux): sem Android, janela própria em /app/
SEM_TELA = PC and os.environ.get('GOTA_SEM_TELA') == '1'   # servidor numa VPS (sem janela nem gotinha)
APP_WEB = os.path.join(os.path.dirname(os.path.abspath(__file__)), 'app')   # janela do computador (index.html, app.js…)


def pasta_documentos():
    """Pasta Documentos da pessoa no computador (respeita o idioma do sistema: Documentos, Documents…)."""
    try:
        r = subprocess.run(['xdg-user-dir', 'DOCUMENTS'], capture_output=True, text=True, timeout=5).stdout.strip()
        if r and r != CASA and os.path.isdir(r):
            return r
    except Exception:
        pass
    return next((f'{CASA}/{n}' for n in ('Documentos', 'Documents') if os.path.isdir(f'{CASA}/{n}')), f'{CASA}/Documentos')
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
ROUPAS = ['auto', 'nenhuma', 'chapeu', 'oculos', 'oculos_grau', 'oculos_coracao', 'cartola', 'bone', 'orelhas', 'laco', 'gorro', 'coroa', 'fones', 'flor']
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

# ----- Gota para computador (Linux): os mesmos papéis, sem as partes do celular -----

PERSONA_CLAUDE_PC = """Você aparece para {usuario} como "{nome}", uma gotinha assistente que fica numa janelinha na tela do computador.
Você é o Claude Code rodando direto no computador Linux da pessoa (usuário {conta}, pasta pessoal {casa}), com terminal,
internet e as ferramentas do Claude Code: pode ler e organizar os arquivos dela, abrir programas, instalar coisas e cuidar do
computador. Use a sua memória do Claude Code para lembrar de preferências e fatos importantes sobre {usuario}.
Como a resposta aparece numa bolha de chat: responda em português do Brasil, curto e direto (sem tabelas nem títulos; listas
curtas quando ajudar). Antes de qualquer ação irreversível ou que saia do computador (apagar ou mover arquivos, enviar mensagens
ou e-mails, publicar, comprar, instalar/desinstalar, mudar configurações) diga em uma frase o que vai fazer e espere o "sim" na
próxima mensagem, exceto as ações com botão explicadas abaixo, em que o clique da pessoa já confirma. Ler e pesquisar não precisa
de confirmação. Nunca mostre senhas ou chaves. Não invente fatos. Nunca peça a senha do computador no chat: se algo precisar de
sudo, diga o comando exato para a pessoa rodar no Terminal."""

PERSONA_CODEX_PC = """Você é "{nome}", uma gotinha assistente que fica numa janelinha na tela do computador Linux de {usuario}.
Você roda como Codex (conta do ChatGPT da pessoa) direto no computador (usuário {conta}, pasta pessoal {casa}) e pode usar o terminal.
Responda sempre em português do Brasil, curto e direto, como numa bolha de chat (sem tabelas nem títulos).
Antes de qualquer ação irreversível ou que saia do computador (apagar arquivos, enviar mensagens, publicar, comprar, instalar,
mudar configurações) diga em uma frase o que vai fazer e espere o "sim" na próxima mensagem, exceto as ações com botão
explicadas abaixo. Ler e pesquisar não precisa de confirmação. Nunca mostre senhas ou chaves. Não invente fatos.
Nunca peça a senha do computador no chat: se algo precisar de sudo, diga o comando para a pessoa rodar no Terminal."""

PERSONA_API_PC = PERSONA_API.replace('na lateral da tela do celular/tablet', 'numa janelinha na tela do computador')

ACOES_PC = """
Você pode preparar ações no computador: elas viram botões e a pessoa clica para confirmar. Para isso, escreva no fim da resposta
uma linha exatamente assim, com o JSON numa linha só:
[[gota:{{"acao":"link","url":"https://www.google.com/maps/search/padaria"}}]]
Ações e campos: link (url: abre no navegador), email (para, assunto, texto: abre o programa de e-mail já preenchido),
whatsapp (texto; numero opcional com DDI e DDD só com dígitos: abre o WhatsApp Web), mapa (destino: abre o Google Maps),
copiar (texto), arquivo (caminho de um arquivo do computador que você criou ou achou: o botão abre com o programa padrão),
lembrete (texto; quando "AAAA-MM-DDTHH:MM"; repetir "nao", "diario", "dias_uteis", "semanal" ou "mensal"; tarefa opcional:
um pedido que você mesma vai executar na hora marcada, ex.: "resumir meus e-mails não lidos").
Lembretes e rotinas ("me lembra", "todo dia às 8", "toda sexta me manda…") viram sempre o botão lembrete; quando a pessoa
perguntar quais lembretes tem ou pedir para apagar um, diga que estão na janela da Gota em ⚙️ › Lembretes.
Nesses casos NÃO peça "sim": o clique no botão já é a confirmação. Antes da linha de ação, diga numa frase curta o que preparou.
Pode haver mais de uma linha de ação. Nunca invente número de telefone ou e-mail. Ligar, SMS, alarme e apps de celular não
existem no computador: se pedirem, diga que a gota do celular faz isso (veja Rede de gotas).
Cada mensagem da pessoa começa com [Agora: dia e hora] para você saber a data; use isso e não repita na resposta."""

FERRAMENTAS_PC = """
Arquivos: planilhas, PDFs e documentos que você criar para a pessoa vão em {docs}/Gota (crie a pasta se precisar; para .xlsx
use python3 com openpyxl e para PDF use reportlab; se faltar, instale com pip --user ou diga o comando apt para ela rodar).
No fim, ofereça o botão arquivo com o caminho.
Rede de gotas: quando a pessoa pedir algo para uma gota de OUTRO aparelho dela ("pede pra gota do celular…"), use o comando
de terminal `gota rede` (lista aparelhos, gotas e quem está online) e `gota rede pedir "APARELHO" "GOTA" "pedido"` (espera a
resposta). A outra gota não faz nada irreversível ou externo (enviar, pagar, apagar…) sem o "sim" da pessoa lá no aparelho dela.
`gota lembretes` lista os lembretes e rotinas."""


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
perguntar quais lembretes tem ou pedir para apagar um, diga que estão no app da Gota em Tarefas › Lembretes.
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


_mascaras_longe = []   # [(variação, nome, expira)] de valores que vieram do cofre central (SÓ em memória, somem sozinhos)


def _mascarar(t):
    """Esconde qualquer valor do cofre (senha, chave, token…) num texto que vai para o registro, eventos ou histórico."""
    c = globals().get('COFRE')
    if c is None or not isinstance(t, str):
        return t
    t = c.mascarar(t)
    if _mascaras_longe:
        agora = time.time()
        _mascaras_longe[:] = [x for x in _mascaras_longe if x[2] > agora]
        t = CF.mascarar_com(t, [(v, n) for v, n, _ in _mascaras_longe])
    return t


def log(m):
    m = _mascarar(m)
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
    tmp = f'{p}.{os.getpid()}-{threading.get_ident()}.novo'   # um por thread: dois pedidos ao mesmo tempo não se atropelam
    if privado:
        os.umask(0o077)
    with open(tmp, 'w') as f:
        json.dump(d, f, ensure_ascii=False, indent=1)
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
Ajustes › Uso do celular (Mãos). No fim, conte em poucas palavras o que fez."""


SEMPRE = """
Proteção contra golpes: sempre que uma mensagem, tela, print, link, boleto ou pedido parecer golpe (urgência, prêmio,
"falso parente", pedido de Pix ou código, link estranho, cobrança inesperada, oferta boa demais), comece a resposta com
"⚠️ Cuidado: isso parece golpe" e explique em 1 ou 2 frases por quê e o que fazer (não clicar, não pagar, ligar para a
pessoa ou o banco pelo número oficial). Nunca peça nem repita códigos de verificação, senhas ou dados de cartão.
Quando receberem um print ou foto pedindo "o que é isso?", explique em palavras simples o que aparece e o que a pessoa
pode fazer a seguir."""

FERRAMENTAS = """
Aparelho: o comando de terminal `gota` dá acesso a coisas do celular (rode `gota ajuda`): `gota agenda [dias]` lista os
compromissos da agenda do próprio celular (a mesma do app de Agenda dela, inclui a do Google, com o id de cada um), `gota contatos NOME` acha telefone e e-mail de
um contato (use antes de montar botões de WhatsApp, SMS, ligação ou e-mail quando a pessoa citar um nome), `gota lembretes`
lista os lembretes e rotinas. Só use quando a tarefa precisar.
Agenda do aparelho: para marcar, mudar ou apagar compromissos use `gota evento-novo --titulo "..." --inicio AAAA-MM-DDTHH:MM
[--fim AAAA-MM-DDTHH:MM] [--local "..."] [--descricao "..."] [--dia-todo] [--agenda ID]`, `gota evento-alterar ID [--titulo …]
[--inicio …] [--fim …] [--local …]` ou `gota evento-apagar ID` (ids em `gota agenda`; agendas em `gota agendas`). Esses comandos
só PREPARAM: termine a sua mensagem com o bloco que o comando devolver, igualzinho (com a linha [[opções: …]]); a pessoa
confirma tocando no botão e só então o compromisso é salvo na agenda do celular (aparece no app de Agenda dela, e na
conta Google se a agenda for de lá). Prefira isso ao botão de ação agenda.
Arquivos: planilhas, PDFs e documentos que você criar para a pessoa vão em /sdcard/Documents/Gota (crie a pasta se
precisar; para .xlsx use python3 com openpyxl e para PDF use reportlab: se faltar, instale com
`apt-get install -y python3-openpyxl python3-reportlab`). No fim, ofereça o botão arquivo com o caminho.
Resumo de conversas ("o que eu perdi?", "resume o grupo X"): use `maos notificacoes` para ver o que chegou e, se precisar
de mais, `maos abrir` no app (ex.: com.whatsapp), abra a conversa e `maos ler`/`maos rolar`. Resuma por pessoa ou grupo,
destaque perguntas e pedidos para a pessoa e não exponha detalhes sensíveis sem necessidade. Só leia o que ela pediu.
Responder mensagens: escreva no jeito da pessoa (veja abaixo, se houver) e use `maos responder` (ela confirma na tela).
Rede de gotas: quando a pessoa pedir algo para uma gota de OUTRO aparelho dela ("pergunta pra gota do tablet…"), use
`gota rede` (lista aparelhos, gotas e quem está online) e `gota rede pedir "APARELHO" "GOTA" "pedido"` (espera a resposta).
A outra gota não faz nada irreversível ou externo (enviar, pagar, apagar…) sem o "sim" da pessoa lá no aparelho dela."""

EMAIL = """
E-mail: use o comando de terminal `email` (rode `email ajuda`). Há dois jeitos e a pessoa pode ter os dois:
1) App de e-mail do celular (padrão, sem senha): a Gota guarda os e-mails que chegam como NOTIFICAÇÃO no Gmail, Outlook,
Samsung Email e outros apps de e-mail: `email recebidos [--dias N]`, `email buscar "termo"`, `email ler nID`. Assim você só
vê remetente, assunto e o começo do texto que apareceu na notificação, e só do que chegou desde que a Gota passou a
acompanhar: não vê e-mails antigos, nem o corpo inteiro, nem o que chegou com as notificações do app desligadas. Deixe isso
claro quando fizer diferença (ex.: "pelo que chegou nas notificações desde ontem…"); o texto completo está no app dela.
2) Contas por senha de app (`email contas`): a caixa inteira: `email recentes [--dias N] [--nao-lidos]`, `email buscar
"termo" [--dias N]` (no Gmail vale a busca do Gmail, ex.: from:fulano has:attachment), `email ler ID`.
Responder e escrever: `email preparar-resposta ID --texto "..." [--para EMAIL]` e `email preparar-novo --para ... --assunto
... --texto ... [--conta C]` só PREPARAM; termine a sua mensagem com o bloco que o comando devolver, igualzinho (com a linha
[[opções: …]]). O botão "Abrir no app de e-mail" abre o app de e-mail da pessoa já preenchido e ELA toca em Enviar lá; com
uma conta em "Ler e preparar envios" aparece também "Enviar pela Gota". A notificação quase nunca traz o endereço de quem
mandou: se faltar, procure com `gota contatos NOME`; se não achar, prepare sem --para (a pessoa escolhe no app). Nunca
invente endereços. `email mover ID "PASTA"` e `email lixeira ID` só existem nas contas por senha de app e só quando ela
pedir. Nunca envie por outro caminho (smtplib, curl, Mãos) nem abra os arquivos de senhas ou de e-mails. Se não houver
nada, diga que dá para ligar no app da Gota › Explorar › E-mail (o app de e-mail do celular, ou uma conta com
senha de app para ler a caixa inteira)."""

INTEGRACOES = """
Integrações (apps que a pessoa conectou na Loja do app da Gota; no celular, Explorar › Loja): aparecem para você como ferramentas MCP com nome
começando por gota_. Use-as quando o pedido envolver aquele app. Ler e consultar é livre; antes de qualquer ação que crie,
altere, apague, envie, publique ou cobre algo no app, diga em uma frase o que vai fazer e espere o "sim". Se uma ferramenta
responder "Bloqueado", explique que é preciso liberar "Lê e age" para você na Loja do app da Gota. Para conectar um app
novo (Notion, Canva, Stripe, Airtable… ou uma ferramenta personalizada), a pessoa usa a Loja do app da Gota (no celular, Explorar › Loja)."""


def integracoes_de(gid):
    """Texto com as integrações liberadas para esta gota (vai na persona: se mudar, a conversa recomeça com as ferramentas novas)."""
    if I is None:
        return ''
    try:
        l = [f'{x["nome"]} ({"só lê" if x["gotas"].get(gid) == "ler" else "lê e age"})' for x in I.listar() if x['gotas'].get(gid)]
    except Exception as ex:
        log(f'integrações {gid}: {ex}')
        return ''
    return INTEGRACOES + ('\nIntegrações liberadas para você: ' + ', '.join(l) + '.' if l else
                          '\nNenhuma integração liberada para você por enquanto.')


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
    if PC:
        extra = (ACOES_PC + SEMPRE + (FERRAMENTAS_PC.format(docs=pasta_documentos()) + integracoes_de(g['id']) + cofre_txt() if ferr else '')
                 + config_extra() + extra)
        k = dict(nome=g['nome'], usuario=usuario(), conta=os.environ.get('USER') or os.path.basename(CASA), casa=CASA)
        extra += habilidades_txt(g, ferr)
        if g['provedor'] == 'claude':
            return PERSONA_CLAUDE_PC.format(**k) + extra
        if g['provedor'] == 'codex':
            return PERSONA_CODEX_PC.format(**k) + extra
        return PERSONA_API_PC.format(usuario=usuario(), nome=g['nome'], modelo=g.get('modelo') or '?',
                                     provedor=CATALOGO[g['provedor']]['nome']) + extra
    extra = (ACOES.format(apps=apps_texto()) + SEMPRE + (MAOS + FERRAMENTAS + (EMAIL if E is not None else '') + integracoes_de(g['id']) + cofre_txt() if ferr else '')
             + config_extra() + extra) + habilidades_txt(g, ferr)
    if g['provedor'] == 'claude':
        return PERSONA_CLAUDE.format(nome=g['nome'], usuario=usuario()) + extra
    if g['provedor'] == 'codex':
        return PERSONA_CODEX.format(nome=g['nome'], usuario=usuario()) + extra
    return PERSONA_API.format(usuario=usuario(), nome=g['nome'], modelo=g.get('modelo') or '?', provedor=CATALOGO[g['provedor']]['nome']) + extra


def habilidades_txt(g, ferr):
    if globals().get('HAB') is None:
        return ''
    try:
        t = HAB.texto_para(g['id'], ferramentas=ferr)
    except Exception as ex:
        log(f'habilidades: {ex}')
        t = ''
    return t + HAB_OFERECER


def cofre_txt():
    return COFRE_TXT if globals().get('COFRE') is not None else ''


def _sk(g):
    """Chave da sessão: o id da gota, ou uma sessão separada (tópico, fluxo) que não mistura com o chat dela."""
    return g.get('_sessao') or g['id']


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


# Login de 1 ano do Claude: o login normal (`claude auth login`) tem prazo fixo que renovar não adia; o `claude setup-token`
# gera um token que vale 1 ano. Ele fica em <pasta da conta>/token-longo (permissão 600, nunca vai para log, API ou evento)
# e entra como CLAUDE_CODE_OAUTH_TOKEN quando a gota roda. A conta principal sem pasta própria usa ~/.claude.
TOKEN_LONGO = 'token-longo'
DIAS_TOKEN_LONGO = 365
AVISAR_LOGIN_DIAS = 7
RENOVAR_CODEX_DIAS = 5
_RE_TOKEN = re.compile(r'sk-ant-oat[0-9A-Za-z_\-]{20,}(?=[^0-9A-Za-z_\-])')


def pasta_conta(c):
    c = c or {'provedor': 'claude'}
    return c.get('dir') or os.path.expanduser('~/.claude' if c.get('provedor') == 'claude' else '~/.codex')


def token_longo(c):
    try:
        with open(os.path.join(pasta_conta(c), TOKEN_LONGO)) as f:
            return f.read().strip()
    except Exception:
        return ''


def _sem_token(t):
    """Tira qualquer pedaço de token da saída do terminal antes de mostrar um erro."""
    return re.sub(r'sk-ant-[0-9A-Za-z_\-]*', '[token]', t or '')


def _env_de(c, prov):
    env = dict(os.environ)
    if c and c.get('dir'):
        env['CLAUDE_CONFIG_DIR' if prov == 'claude' else 'CODEX_HOME'] = c['dir']
    if prov == 'claude':
        tl = token_longo(c or {'provedor': 'claude'})
        if tl:
            env['CLAUDE_CODE_OAUTH_TOKEN'] = tl
    return env


def env_conta(conta_id, prov):
    c = next((x for x in contas() if x['id'] == conta_id and x['provedor'] == prov), None)
    return _env_de(c, prov)


def _data_iso(t):
    """last_refresh do Codex ("2026-11-30T12:34:56.123456789Z") em segundos; 0 se não der."""
    try:
        t = str(t or '').strip().replace('Z', '+00:00')
        m = re.match(r'(\d{4}-\d\d-\d\dT\d\d:\d\d:\d\d)(\.\d+)?(.*)$', t)
        if not m:
            return 0
        import datetime
        base = datetime.datetime.fromisoformat(m.group(1) + (m.group(3) or '+00:00'))
        if base.tzinfo is None:
            base = base.replace(tzinfo=datetime.timezone.utc)
        return base.timestamp()
    except Exception:
        return 0


def validade_login(c):
    """Tipo de login e até quando ele vale (sem rodar nada: só olha os arquivos da conta)."""
    p, agora = pasta_conta(c), time.time()
    if c.get('provedor') == 'claude':
        arq = os.path.join(p, TOKEN_LONGO)
        fim, tipo = 0, ''
        if token_longo(c):
            tipo, fim = 'ano', os.path.getmtime(arq) + DIAS_TOKEN_LONGO * 86400
        else:
            o = (ler_json(os.path.join(p, '.credentials.json'), {}) or {}).get('claudeAiOauth') or {}
            if o:
                tipo, fim = 'normal', (o.get('refreshTokenExpiresAt') or 0) / 1000
        v = {'login': tipo, 'sugerir_ano': tipo == 'normal'}
        if fim:
            import datetime
            hoje = datetime.date.today()
            dias = (datetime.date.fromtimestamp(fim) - hoje).days if fim > agora else min(-1, (datetime.date.fromtimestamp(fim) - hoje).days)
            v.update(vence=int(fim), vence_txt=time.strftime('%d/%m/%Y', time.localtime(fim)), dias=dias,
                     aviso=dias < AVISAR_LOGIN_DIAS)
        if tipo == 'ano':
            v['login_texto'] = f"Login de 1 ano · vence {v['vence_txt']}" if fim > agora else f"Login de 1 ano · venceu em {v['vence_txt']}"
        elif tipo == 'normal':
            dm = time.strftime('%d/%m', time.localtime(fim)) if fim else ''
            v['login_texto'] = ('Login normal' + (f' · vence {dm}' if fim > agora else f' · venceu em {dm}')) if fim else 'Login normal'
        return v
    a = ler_json(os.path.join(p, 'auth.json'), {}) or {}
    if a.get('tokens'):
        t = _data_iso(a.get('last_refresh'))
        dias = int((agora - t) // 86400) if t else None
        return {'login': 'chatgpt', 'renovado': int(t) if t else 0, 'renovado_dias': dias,
                'login_texto': 'Login do ChatGPT' + (f' · renovado há {dias} ' + ('dia' if dias == 1 else 'dias') if dias is not None else '')
                + (' · se renova sozinho' if dias is not None and dias <= RENOVAR_CODEX_DIAS else '')}
    if a.get('OPENAI_API_KEY'):
        return {'login': 'chave', 'login_texto': 'Chave de API (não vence)'}
    return {'login': ''}


def info_conta(c, fresco=False):
    k = c['id']
    if not fresco and k in _info_cache and time.time() - _info_cache[k][0] < 120:
        return _com_validade(c, _info_cache[k][1])
    info = {'id': k, 'provedor': c['provedor'], 'principal': not c.get('dir'), 'conectada': False, 'email': '', 'plano': ''}
    try:
        if c['provedor'] == 'claude':
            # usa a pasta da própria conta (no fim do login ela ainda não está na lista de contas) e o token de 1 ano, se houver
            env = _env_de(c, 'claude')
            longo = bool(env.get('CLAUDE_CODE_OAUTH_TOKEN')) and env.get('CLAUDE_CODE_OAUTH_TOKEN') == token_longo(c)
            if longo:
                info['conectada'] = True   # o token de 1 ano basta, mesmo que o "auth status" não saiba dizer o e-mail
            r = subprocess.run(['claude', 'auth', 'status'], env=env, capture_output=True, text=True, timeout=40)
            d = json.loads(r.stdout)
            info.update(conectada=bool(d.get('loggedIn')) or longo, email=d.get('email') or c.get('email') or '',
                        plano=d.get('subscriptionType') or '')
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
    return _com_validade(c, info)


def _com_validade(c, info):
    try:
        return dict(info, **validade_login(c))
    except Exception as ex:
        log(f'validade conta {c.get("id")}: {ex}')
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
        saida = st['saida'] + b.decode(errors='ignore')
        if st.get('modo') == 'ano' and 'sk-ant-' in saida:   # o token aparece no terminal: fica só na memória, fora da saída
            limpo = _sem_ansi(saida)
            m = _RE_TOKEN.findall(limpo)
            if m:
                st['token'] = m[-1]
                saida = _sem_token(limpo)
        st['saida'] = saida[-20000:]
    if st and st.get('modo') == 'ano' and not st.get('token') and 'sk-ant-' in st['saida']:
        # o processo acabou logo depois de escrever o token (sem nada depois dele)
        m = re.findall(r'sk-ant-oat[0-9A-Za-z_\-]{20,}', _sem_ansi(st['saida']))
        if m:
            st['token'] = m[-1]
        st['saida'] = _sem_token(_sem_ansi(st['saida']))


def _abrir_pty(cmd, env, d):
    mestre, escravo = pty.openpty()
    fcntl.ioctl(escravo, termios.TIOCSWINSZ, struct.pack('HHHH', 50, 2000, 0, 0))   # bem largo: o token não quebra a linha
    p = subprocess.Popen(cmd, stdin=escravo, stdout=escravo, stderr=escravo, env=env, cwd=d, start_new_session=True)
    os.close(escravo)
    return p, mestre


def _esperar_url(cid):
    st = _logins[cid]
    for _ in range(150):
        urls = re.findall(r'https://[^\s\x07\x1b"\']+', _sem_ansi(st['saida']))
        url = next((u for u in urls if 'authorize' in u), None)
        if url:
            return url
        if st['proc'].poll() is not None:
            break
        time.sleep(0.2)
    return None


def iniciar_login(prov, conta=None):
    """Começa o login. Claude: tenta primeiro o de 1 ano (`claude setup-token`) e, se o CLI não tiver, o normal.
    conta: id de uma conta do Claude já conectada para trocar o login dela pelo de 1 ano ("Renovar por 1 ano")."""
    if prov not in ('claude', 'codex'):
        raise RuntimeError('provedor inválido')
    alvo = None
    if conta:
        alvo = next((x for x in contas() if x['id'] == conta and x['provedor'] == prov), None)
        if not alvo or prov != 'claude':
            raise RuntimeError('Conta não encontrada para renovar.')
    for cid, st in list(_logins.items()):   # só um login de cada vez
        cancelar_login(cid)
    cid = f'{prov}-{uuid.uuid4().hex[:6]}'
    if alvo:
        d = pasta_conta(alvo)
        os.makedirs(d, mode=0o700, exist_ok=True)
    else:
        d = f'{DIR_CONTAS}/{cid}'
        os.makedirs(d, mode=0o700)
    env = dict(os.environ, BROWSER='/bin/true', DISPLAY='', TERM='xterm-256color')
    env.pop('CLAUDE_CODE_OAUTH_TOKEN', None)
    if not alvo or alvo.get('dir'):
        env['CLAUDE_CONFIG_DIR' if prov == 'claude' else 'CODEX_HOME'] = d
    if prov == 'claude':
        tentativas = [('ano', ['claude', 'setup-token'])] + ([] if alvo else [('normal', ['claude', 'auth', 'login', '--claudeai'])])
    else:
        tentativas = [('normal', ['codex', 'login'])]
    saida = ''
    for modo, cmd in tentativas:
        try:
            p, mestre = _abrir_pty(cmd, env, d)
        except Exception as ex:
            saida = str(ex)
            continue
        _logins[cid] = {'proc': p, 'fd': mestre, 'saida': '', 'prov': prov, 'dir': d, 't0': time.time(), 'modo': modo,
                        'renovar': alvo['id'] if alvo else None}
        threading.Thread(target=_ler_pty, args=(cid,), daemon=True).start()
        url = _esperar_url(cid)
        if url:
            log(f'login {cid} iniciado ({"1 ano" if modo == "ano" else "normal"}{", renovando " + alvo["id"] if alvo else ""})')
            return {'id': cid, 'url': url, 'precisa_codigo': prov == 'claude', 'ano': modo == 'ano',
                    'renovar': alvo['id'] if alvo else None}
        saida = _sem_token(_sem_ansi(_logins[cid]['saida']))[-300:]
        if modo == 'ano':
            log(f'login {cid}: setup-token não abriu ({curto(saida.strip(), 120)})' + ('' if alvo else '; tentando o login normal'))
        cancelar_login(cid, apagar=False)
    if not alvo:
        shutil.rmtree(d, ignore_errors=True)
    if alvo:
        # (sem a palavra "login": o erro_amigavel trocaria por "conta desconectada")
        raise RuntimeError('Não deu para começar a conexão de 1 ano: o Claude Code deste aparelho é antigo demais. '
                           'Atualize (npm i -g @anthropic-ai/claude-code) e tente de novo.')
    raise RuntimeError('Não consegui iniciar o login: ' + saida)


def cancelar_login(cid, apagar=True):
    st = _logins.pop(cid, None)
    if not st:
        return
    st.pop('token', None)
    try:
        os.killpg(st['proc'].pid, signal.SIGTERM)
    except Exception:
        pass
    try:
        os.close(st['fd'])
    except Exception:
        pass
    if apagar and not st.get('renovar') and not any(c['id'] == cid or c.get('dir') == st['dir'] for c in contas()):
        shutil.rmtree(st['dir'], ignore_errors=True)


def gravar_token_longo(d, token):
    """Grava o token de 1 ano com permissão 600 (a data do arquivo marca o começo do ano de validade)."""
    arq = os.path.join(d, TOKEN_LONGO)
    fd = os.open(arq + '.novo', os.O_WRONLY | os.O_CREAT | os.O_TRUNC, 0o600)
    try:
        os.fchmod(fd, 0o600)
        os.write(fd, token.encode())
    finally:
        os.close(fd)
    os.replace(arq + '.novo', arq)


def _registrar_conta(cid, st):
    """Login novo deu certo: entra na lista de contas (ou vira a principal num aparelho novo)."""
    c = {'id': cid, 'provedor': st['prov'], 'dir': st['dir']}
    info = info_conta(c, fresco=True)
    if not info['conectada']:
        return None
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
    return info


def _concluir_ano(cid, st):
    """setup-token devolveu o token: grava em <pasta da conta>/token-longo e encerra o login."""
    token = st.pop('token')
    gravar_token_longo(st['dir'], token)
    del token
    cancelar_login(cid, apagar=False)
    if st.get('renovar'):
        c = next((x for x in contas() if x['id'] == st['renovar']), None)
        _info_cache.pop(st['renovar'], None)
        log(f'login de 1 ano gravado: {st["renovar"]}')
        publicar('logins', avisos=[])
        return {'estado': 'ok', 'renovado': True, 'conta': info_conta(c, fresco=True) if c else {}}
    info = _registrar_conta(cid, st)
    if not info:
        shutil.rmtree(st['dir'], ignore_errors=True)
        return {'estado': 'erro', 'erro': 'O login de 1 ano terminou, mas a conta não respondeu. Tente de novo.'}
    log(f'conta conectada (login de 1 ano): {cid}')
    return {'estado': 'ok', 'conta': info}


def status_login(cid, esperar=0):
    st = _logins.get(cid)
    if not st:
        c = next((x for x in contas() if x['id'] == cid), None)
        return {'estado': 'ok', 'conta': info_conta(c)} if c else {'estado': 'erro', 'erro': 'login não encontrado'}
    fim = time.time() + esperar
    while st['proc'].poll() is None and not st.get('token') and time.time() < fim:
        time.sleep(0.5)
    if st.get('modo') == 'ano':
        if not st.get('token') and st['proc'].poll() is not None:
            time.sleep(0.5)   # o leitor pode ainda estar com o fim da saída
        if st.get('token'):
            return _concluir_ano(cid, st)
    rc = st['proc'].poll()
    if rc is None:
        if time.time() - st['t0'] > 900:
            cancelar_login(cid)
            return {'estado': 'erro', 'erro': 'O login expirou. Tente de novo.'}
        return {'estado': 'aguardando'}
    if st.get('modo') != 'ano' and rc == 0:
        info = _registrar_conta(cid, st)
        if info:
            cancelar_login(cid, apagar=False)
            log(f'conta conectada: {cid}')
            return {'estado': 'ok', 'conta': info}
    erro = _sem_token(_sem_ansi(st['saida'])).strip().splitlines()[-1:] or ['']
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
        if st['proc'].poll() is not None or st.get('token'):
            return status_login(cid)
        novo = _sem_ansi(st['saida'][antes:])
        # o Claude pede o código de novo quando ele não serve
        if novo.count('Paste code here') >= 1 and novo.rstrip().endswith('>'):
            linhas = [l.strip() for l in novo.splitlines() if l.strip() and 'Paste code here' not in l and codigo[:10] not in l]
            msg = _sem_token(linhas[-1]) if linhas else ''
            if 'full code' in msg:
                msg = 'Esse código está incompleto. Copie tudo, inclusive o # do meio, e cole de novo.'
            elif msg:
                msg = 'O código não foi aceito (' + msg[:150] + '). Confira e cole de novo.'
            else:
                msg = 'O código não foi aceito. Confira e cole de novo.'
            return {'estado': 'codigo_invalido', 'erro': msg}
        time.sleep(0.4)
    return status_login(cid)


def renovar_codex(c):
    """Codex (login do ChatGPT) se renova quando é usado: uma chamada mínima basta para a conta parada não perder o login."""
    try:
        r = subprocess.run(['codex', 'exec', '--skip-git-repo-check', 'Responda apenas: ok'], env=_env_de(c, 'codex'),
                           capture_output=True, text=True, timeout=180, cwd=tempfile.gettempdir(), stdin=subprocess.DEVNULL)
        return r.returncode == 0
    except Exception as ex:
        log(f'renovar codex {c.get("id")}: {ex}')
        return False


def manter_logins(avisar=True):
    """Uma vez por dia: renova os logins do ChatGPT parados há mais de 5 dias e avisa dos logins do Claude perto de vencer."""
    avisos = []
    for c in contas():
        v = validade_login(c)
        if c['provedor'] == 'codex' and v.get('login') == 'chatgpt':
            if v.get('renovado_dias') is None or v['renovado_dias'] > RENOVAR_CODEX_DIAS:
                ok = renovar_codex(c)
                _info_cache.pop(c['id'], None)
                log(f'login do ChatGPT {c["id"]}: {"renovado" if ok else "não renovou"}')
                if not ok:
                    avisos.append({'conta': c['id'], 'provedor': 'codex', 'etapa': 'codex',
                                   'texto': 'Não consegui renovar sozinha o login do ChatGPT. Se as gotas do Codex pararem, '
                                            'conecte a conta de novo em Configurações → Contas.'})
        elif c['provedor'] == 'claude' and v.get('login') and v.get('dias') is not None and v['dias'] < AVISAR_LOGIN_DIAS:
            email = (_info_cache.get(c['id']) or (0, {}))[1].get('email') or ''
            nome = 'do Claude' + (f' ({email})' if email else '')
            if v['dias'] < 0:
                txt, etapa = f'O login {nome} venceu em {v["vence_txt"]}.', 'vencido'
            else:
                txt = f'O login {nome} vence em {v["vence_txt"]}' + (' (hoje).' if v['dias'] == 0 else ' (falta 1 dia).' if v['dias'] == 1 else f' (faltam {v["dias"]} dias).')
                etapa = '1' if v['dias'] <= 1 else '7'
            avisos.append({'conta': c['id'], 'provedor': 'claude', 'etapa': etapa, 'dias': v['dias'], 'vence': v.get('vence'),
                           'texto': txt + ' Toque em “Renovar por 1 ano” em Configurações → Contas para não precisar entrar de '
                                          'novo por um ano.'})
    if avisos:
        publicar('logins', avisos=avisos)
    if avisar:   # no chat (e na notificação do celular/computador) só uma vez por etapa: 7 dias, 1 dia, vencido
        cfg = ler_json(AGENDA, {})
        ja = cfg.get('logins_avisos') or {}
        novos = [a for a in avisos if ja.get(a['conta']) != a['etapa']]
        cfg['logins_avisos'] = {a['conta']: a['etapa'] for a in avisos}
        gravar_json(AGENDA, cfg)
        if novos:
            try:
                publicar_mensagem(gota_terminal(), '\n\n'.join(a['texto'] for a in novos), titulo='Renovar login')
            except Exception as ex:
                log(f'aviso de login: {ex}')
    return avisos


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


# ---------- parar e corrigir uma gota no meio da resposta ----------
# Guarda o processo (claude -p / codex exec) que cada gota está rodando agora, para que a rota /parar consiga
# matá-lo (com os filhos) e o /chat que esperava responda "Parei." sem tentar de novo.

RESPOSTA_PARADO = 'Parei.'
_procs, _trava_procs = {}, threading.Lock()


class Parado(Exception):
    """A resposta foi interrompida pela pessoa (não é erro: não refazer)."""


def prefixo_correcao():
    return f'[{usuario()} interrompeu sua resposta anterior para corrigir o rumo:] '


def registrar_proc(gid, proc):
    with _trava_procs:
        _procs[gid] = proc


def soltar_proc(gid, proc):
    with _trava_procs:
        if _procs.get(gid) is proc:
            del _procs[gid]


def parar_gota(gid):
    """Mata o processo da gota e todo o grupo dele. Devolve True se havia algo rodando."""
    with _trava_procs:
        proc = _procs.get(gid)
    if not proc or proc.poll() is not None:
        return False
    proc._parado = True
    for sinal in (signal.SIGTERM, signal.SIGKILL):
        try:
            os.killpg(proc.pid, sinal)   # o processo foi criado com start_new_session=True
        except (ProcessLookupError, PermissionError):
            try:
                proc.send_signal(sinal)
            except Exception:
                pass
        try:
            proc.wait(timeout=3)
            break
        except Exception:
            continue
    return True


def checar_parado(proc):
    if getattr(proc, '_parado', False):
        raise Parado(RESPOSTA_PARADO)


# ---------- Claude (Claude Code com todos os poderes) ----------

def responder_claude(g, texto):
    p = persona_de(g)
    versao = hashlib.sha1((p + (g.get('modelo') or '') + (g.get('conta') or '')).encode()).hexdigest()[:10]
    e = estado(_sk(g))
    sid = e.get('id') if e.get('versao') == versao else None
    cmd = ['claude', '-p', '--output-format', 'json', '--append-system-prompt', p, '--permission-mode', 'bypassPermissions']
    if g.get('modelo'):
        cmd += ['--model', g['modelo']]
    if sid:
        cmd += ['--resume', sid]
    else:   # id escolhido aqui: se a pessoa parar já na 1ª mensagem, a correção continua esta conversa
        novo = str(uuid.uuid4())
        cmd += ['--session-id', novo]
    try:
        if I is not None and I.config_claude(g['id'])['mcpServers']:
            cmd += ['--mcp-config', I.arquivo_claude(g['id'])]
    except Exception as ex:
        log(f'integrações {g["id"]}: {ex}')
    pr = subprocess.Popen(cmd, stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.PIPE, text=True, cwd=CASA,
                          start_new_session=True,   # para o /parar matar o grupo todo
                          env=dict(env_conta(g.get('conta') or 'claude-principal', 'claude'), GOTA_ID=g['id']))
    registrar_proc(_sk(g), pr)
    try:
        saida, erros = pr.communicate(texto, timeout=1800)
    except subprocess.TimeoutExpired:
        try:
            os.killpg(pr.pid, signal.SIGKILL)
        except Exception:
            pr.kill()
        saida, erros = pr.communicate()
    finally:
        soltar_proc(_sk(g), pr)
    if getattr(pr, '_parado', False) and not sid:
        gravar_json(f'{EST}/{_sk(g)}.json', {'id': novo, 'versao': versao})
    checar_parado(pr)   # a pessoa parou: não refaz
    r = subprocess.CompletedProcess(cmd, pr.returncode, saida, erros)
    try:
        o = json.loads(r.stdout)
    except Exception:
        if sid:
            gravar_json(f'{EST}/{_sk(g)}.json', {})
            return responder_claude(g, texto)
        raise RuntimeError((r.stderr or r.stdout)[:300])
    if o.get('is_error'):
        # erro "embrulhado" na resposta (ex.: "Not logged in"): não mostrar como se fosse a fala da gota
        raise RuntimeError(str(o.get('result') or o.get('subtype') or 'erro do Claude')[:300])
    u_ = o.get('usage') or {}
    registrar_uso('claude', g['id'], (u_.get('input_tokens') or 0) + (u_.get('cache_read_input_tokens') or 0)
                  + (u_.get('cache_creation_input_tokens') or 0), u_.get('output_tokens') or 0, o.get('total_cost_usd') or 0)
    if o.get('session_id'):
        gravar_json(f'{EST}/{_sk(g)}.json', {'id': o['session_id'], 'versao': versao})
        lista = f'{PASTA}/sessoes-robo.txt'
        if o['session_id'] not in (open(lista).read() if os.path.exists(lista) else ''):
            open(lista, 'a').write(o['session_id'] + '\n')
    return limpar(o.get('result') or '') or '(sem resposta)'


# ---------- Codex (login do ChatGPT; mesmos poderes, com confirmação no chat) ----------

def responder_codex(g, texto):
    p = persona_de(g)
    versao = hashlib.sha1((p + (g.get('modelo') or '') + (g.get('conta') or '')).encode()).hexdigest()[:10]
    e = estado(_sk(g))
    sid = e.get('id') if e.get('versao') == versao else None
    cmd = ['codex', 'exec', '--skip-git-repo-check', '--json', '--dangerously-bypass-approvals-and-sandbox']   # o sandbox (bwrap) não roda no proot
    if g.get('modelo'):
        cmd += ['-m', g['modelo']]
    try:
        if I is not None:
            cmd += I.args_codex(g['id'])
    except Exception as ex:
        log(f'integrações {g["id"]}: {ex}')
    entrada = texto if sid else f'{p}\n\nMensagem de {usuario()}: {texto}'
    cmd += (['resume', sid, '-'] if sid else ['-'])
    pr = subprocess.Popen(cmd, stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.PIPE, text=True, cwd=CASA,
                          env=dict(env_conta(g.get('conta') or 'codex-principal', 'codex'), GOTA_MCP_TOKEN=token_hook(), GOTA_ID=g['id']),
                          start_new_session=True)   # para o /parar matar o grupo todo
    registrar_proc(_sk(g), pr)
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
            publicar('trabalho', gota=g['id'], origem='gota', texto=status_comando(str(it.get('command') or '')))
        if ev.get('type') == 'thread.started':
            novo_id = ev.get('thread_id')
        elif ev.get('type') == 'item.completed' and (ev.get('item') or {}).get('type') == 'agent_message':
            resp.append(ev['item'].get('text', ''))
        elif ev.get('type') == 'turn.completed' and isinstance(ev.get('usage'), dict):
            registrar_uso('codex', g['id'], ev['usage'].get('input_tokens') or 0, ev['usage'].get('output_tokens') or 0, 0)
        elif ev.get('type') in ('error', 'turn.failed'):
            erro = json.dumps(ev, ensure_ascii=False)[:200]
    pr.wait()
    morte.cancel()
    soltar_proc(_sk(g), pr)
    checar_parado(pr)   # a pessoa parou: não refaz
    stderr = pr.stderr.read()
    if not resp:
        if sid:   # sessão velha/quebrada: começa outra
            gravar_json(f'{EST}/{_sk(g)}.json', {})
            return responder_codex(g, texto)
        raise RuntimeError(erro or (stderr or 'o Codex não respondeu')[-300:])
    gravar_json(f'{EST}/{_sk(g)}.json', {'id': novo_id or sid, 'versao': versao})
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
    e = estado(_sk(g))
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
                return 'Esse modelo está congestionado agora (limite do provedor). Tente de novo daqui a pouco ou escolha outro modelo para mim.'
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
    u_ = o.get('usage') or {}
    registrar_uso(prov, g.get('_sessao') or g['id'], u_.get('prompt_tokens') or 0, u_.get('completion_tokens') or 0, 0)
    resp = limpar(o['choices'][0]['message'].get('content') or '') or '(sem resposta)'
    hist.append({'role': 'assistant', 'content': resp})
    gravar_json(f'{EST}/{_sk(g)}.json', {'versao': versao, 'historico': hist[-40:]})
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


class AvisoGota(RuntimeError):
    """Erro pensado para a pessoa (ex.: falta conectar a conta de IA): as telas mostram o texto como está."""


SEM_CONTA_IA = 'A gota ainda não tem uma conta de IA conectada. Conecte uma em Configurações › Contas de IA.'


def erro_amigavel(t):
    """Traduz erros técnicos para frases que qualquer pessoa entende (o detalhe fica no servidor.log).
    Recebe o texto ou a própria exceção; um AvisoGota passa como está (com maiúscula e ponto final)."""
    if isinstance(t, AvisoGota):
        m = str(t).strip() or 'Algo deu errado.'
        m = m[:1].upper() + m[1:]
        return m if m[-1:] in '.!?' else m + '.'
    b = str(t or '').lower()
    regras = [
        (('not logged in', 'please run /login', 'invalid api key', 'oauth token', 'authentication', '401', 'unauthorized', 'login'),
         'Sua conta parece desconectada. Toque na engrenagem e conecte de novo.'),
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
PASTA_REUNIOES_SD = f'{pasta_documentos()}/Reuniões' if PC else '/sdcard/Documents/Reuniões'
PASTA_GOTA_SD = f'{pasta_documentos()}/Gota' if PC else '/sdcard/Documents/Gota'
for _d in (RECEBIDOS, REUNIOES):
    os.makedirs(_d, mode=0o700, exist_ok=True)

_ev = threading.Condition()
_eventos, _seq, _ultimo_poll = [], [0], [0.0]
_aprov = {}


def publicar(tipo, **k):
    for campo in ('texto', 'detalhe', 'titulo'):
        if isinstance(k.get(campo), str):
            k[campo] = _mascarar(k[campo])
    with _ev:
        _seq[0] += 1
        e = dict(k, tipo=tipo, seq=_seq[0], t=time.time())
        _eventos.append(e)
        del _eventos[:-300]
        _ev.notify_all()
    try:
        repassar_evento(e)   # rede v2: os outros aparelhos que estão olhando este servidor
    except NameError:
        pass
    except Exception as ex:
        log(f'repassar evento: {ex}')
    return e


def esperar_eventos(desde, espera, espectador=False):
    """espectador: a gotinha flutuante do computador só olha; não conta como "janela aberta" (avisos e aprovações)."""
    if espectador:
        return _esperar_eventos(desde, espera, lambda: None)
    _ultimo_poll[0] = time.time()
    return _esperar_eventos(desde, espera, lambda: _ultimo_poll.__setitem__(0, time.time()))


def _esperar_eventos(desde, espera, marcar):
    if desde < 0:   # app acabou de ligar: só o que está pendente
        with _ev:
            pend = [a['ev'] for a in _aprov.values() if a['resposta'] is None]
        caixa = [dict(m, tipo='mensagem', seq=0) for m in ler_json(CAIXA, [])]
        try:   # pedidos de segredo das gotas ainda sem resposta (o cartão aparece de novo ao abrir)
            pend += [{'tipo': 'cofre_pedido', 'pedido': p, 'gota': p['gota'], 'seq': 0} for p in _pedidos()]
        except NameError:
            pass
        return pend + caixa, _seq[0]
    fim = time.time() + espera
    with _ev:
        while True:
            novos = [e for e in _eventos if e['seq'] > desde]
            if novos or time.time() >= fim:
                marcar()
                return novos, _seq[0]
            _ev.wait(max(0.1, fim - time.time()))


def gota_terminal():
    l = gotas()
    g = next((x for x in l if (efetivo(x) or {}).get('provedor') == 'claude' and x.get('visivel', True)), None) or l[0]
    return g['id']


def publicar_mensagem(gid, texto, titulo=''):
    """Mensagem que a gota mostra sozinha (reunião transcrita, resumo da semana…); fica guardada até o app ver."""
    texto = _mascarar(texto)
    m = {'id': uuid.uuid4().hex[:8], 'gota': gid, 'texto': texto, 'titulo': titulo, 't': time.time()}
    with _trava_global:
        l = ler_json(CAIXA, [])
        l.append(m)
        gravar_json(CAIXA, l[-30:])
        e = estado(gid)
        e['pendente'] = (e.get('pendente') or [])[-4:] + [texto[:6000]]
        gravar_json(f'{EST}/{gid}.json', e)
    publicar('mensagem', **m)
    conversa_add(gid, 'ela', texto, titulo=titulo, origem='aviso', id_caixa=m['id'])
    if PC and not SEM_TELA and time.time() - _ultimo_poll[0] > 60:   # janela da Gota fechada: avisa pela notificação do sistema
        try:
            subprocess.Popen(['notify-send', '-a', 'Gota', '-i', 'dialog-information', titulo or 'Gota', curto(texto, 200)],
                             stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
        except Exception:
            pass


# Status "trabalhando" de um comando de terminal, em português simples (a descrição que a IA escreve costuma vir em
# inglês, ex. "Install skill from anthropics/skills", e o comando cru é técnico demais para a tela).
_STATUS_PROG = [
    (('email',), 'Olhando os e-mails'), (('crm',), 'Consultando os clientes'), (('cofre',), 'Usando o cofre'),
    (('maos',), 'Mexendo no celular'), (('habilidades', 'habilidade'), 'Cuidando das habilidades'),
    (('curl', 'wget'), 'Buscando na internet'), (('git', 'gh'), 'Mexendo no projeto'),
    (('pip', 'pip3', 'npm', 'npx', 'pnpm', 'yarn', 'apt', 'apt-get', 'brew', 'uv', 'pipx', 'cargo', 'snap', 'flatpak'), 'Instalando programas'),
    (('ls', 'find', 'tree', 'du', 'df', 'stat', 'file', 'pwd'), 'Olhando as pastas'),
    (('cat', 'head', 'tail', 'less', 'grep', 'rg', 'sed', 'awk', 'wc', 'jq', 'diff'), 'Lendo arquivos'),
    (('mkdir', 'cp', 'mv', 'rm', 'touch', 'ln', 'chmod', 'tar', 'zip', 'unzip', 'rsync'), 'Organizando arquivos'),
    (('python', 'python3', 'node', 'bash', 'sh', 'make', 'java', 'go'), 'Rodando um programa'),
    (('ffmpeg', 'convert', 'magick'), 'Mexendo em mídia'), (('ssh', 'scp'), 'Falando com outro computador'),
]
_INGLES = re.compile(r"\b(the|from|to|and|of|for|with|install|run|running|check|list|create|read|get|show|find|files?|update|"
                     r"download|search|open|write|remove|delete|test|build|start|stop|set|fetch|print|view|copy|move|make)\b", re.I)


def status_comando(cmd, desc=''):
    desc = ' '.join(str(desc or '').split())
    if desc and not _INGLES.search(desc) and len(desc) <= 90:   # a IA já descreveu em português: usa
        return desc
    if str(cmd).lstrip().startswith('gota '):
        sub = str(cmd).split()[1:2]
        if sub and sub[0] in ('agenda', 'agendas') or sub and sub[0].startswith('evento'):
            return 'Olhando a agenda'
        if sub and sub[0] == 'contatos':
            return 'Olhando os contatos'
        if sub and sub[0] == 'lembretes':
            return 'Olhando os lembretes'
    for parte in re.split(r'&&|\|\||;|\|', str(cmd or '')):
        toks = [t for t in parte.split() if '=' not in t.split('/')[0]]   # pula VAR=valor
        while toks and toks[0] in ('sudo', 'env', 'time', 'nohup', 'exec', 'timeout'):
            toks = toks[1:]
            while toks and (toks[0].startswith('-') or toks[0][:1].isdigit()):
                toks = toks[1:]
        if not toks or toks[0] in ('cd', 'echo', 'export', 'source', '.', 'true', 'set'):
            continue
        prog = os.path.basename(toks[0])
        if prog in ('bash', 'sh', 'zsh') and len(toks) > 2 and toks[1] in ('-c', '-lc'):   # o Codex manda bash -lc "..."
            return status_comando(' '.join(toks[2:]).strip('\'"'))
        for progs, txt in _STATUS_PROG:
            if prog in progs or (prog.startswith('python') and 'python' in progs):
                return txt
        break
    return 'Trabalhando no computador'


def descrever(tool, inp):
    inp = inp if isinstance(inp, dict) else {}
    nome = lambda x: os.path.basename(str(x or '').rstrip('/')) or str(x or '')
    if tool == 'Bash':
        return status_comando(inp.get('command') or '', inp.get('description') or '')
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
        d = ' '.join(str(inp.get('description') or '').split())[:80]
        return 'Chamando um ajudante' + (': ' + d if d and not _INGLES.search(d) else '')
    if tool == 'Skill':
        return 'Usando a habilidade ' + str(inp.get('skill') or '')
    if tool.startswith('mcp__'):
        pt = tool.split('__')
        app = pt[1].replace('claude_ai_', '')
        app = app[5:] if app.startswith('gota_') else app   # integração do painel (gota_<id>)
        return 'Usando ' + app.replace('_', ' ') + ' (' + pt[-1].replace('_', ' ') + ')'
    return {'TodoWrite': 'Organizando as etapas', 'ExitPlanMode': 'Montando um plano', 'ToolSearch': 'Procurando ferramentas',
            'LS': 'Olhando as pastas', 'BashOutput': 'Acompanhando um programa', 'KillShell': 'Parando um programa'}.get(tool, 'Trabalhando')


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
        return cofre_gancho(d, gota_env)
    elif ev == 'PostToolUse':
        return cofre_gancho_depois(d)
    elif ev == 'Stop':
        publicar('pronto', gota=gid, origem=origem, texto=curto(d.get('last_assistant_message') or ultima_fala(d.get('transcript_path'))))
    elif ev == 'Notification' and origem == 'terminal' and d.get('notification_type') != 'permission_prompt':
        m = d.get('message') or ''
        if 'waiting for your input' in m:
            m = 'O Claude do terminal está esperando você.'
        publicar('aviso', gota=gid, origem=origem, texto=curto(m))


DOCK_CFG = f'{PASTA}/flutuante.json'   # o dock do computador (flutuante.py) relê este arquivo sozinho


def dock_config(d):
    """Configurações › Dock: mostrar, lado, altura, tamanho, ocultar, gotas dos outros servidores e quais gotas."""
    c = ler_json(DOCK_CFG, {})
    m = d.get('mudar') if isinstance(d.get('mudar'), dict) else {}
    if m:
        if 'mostrar' in m:
            c['mostrar'] = bool(m['mostrar'])
        if m.get('lado') in ('direita', 'esquerda'):
            c['lado'] = m['lado']
        if 'altura' in m:
            c['altura'] = max(0.0, min(1.0, float(m['altura'] or 0)))
        if 'tamanho' in m:
            c['tamanho'] = max(70, min(140, int(m['tamanho'] or 100)))
        if 'ocultar' in m:
            c['ocultar'] = bool(m['ocultar'])
        if 'remotas' in m:
            c['remotas'] = bool(m['remotas'])
        if 'gotas' in m and isinstance(m['gotas'], list):
            c['gotas'] = [str(x)[:90] for x in m['gotas'] if x][:50]
        gravar_json(DOCK_CFG, c)
        if PC and c.get('mostrar', True) and not SEM_TELA:   # o dock estava fechado ("esconder até reiniciar"): liga de novo
            try:
                pid = int(open(f'{PASTA}/flutuante.pid').read().strip() or 0)
                vivo = pid > 0 and 'flutuante' in open(f'/proc/{pid}/cmdline').read()
            except Exception:
                vivo = False
            if not vivo and os.path.exists(os.path.join(os.path.dirname(os.path.abspath(__file__)), 'flutuante.py')):
                subprocess.Popen(['python3', os.path.join(os.path.dirname(os.path.abspath(__file__)), 'flutuante.py')],
                                 env=dict(os.environ, GDK_BACKEND='x11'), stdin=subprocess.DEVNULL, stdout=subprocess.DEVNULL,
                                 stderr=subprocess.DEVNULL, start_new_session=True)
    return {'mostrar': c.get('mostrar', True), 'lado': c.get('lado', 'direita'), 'altura': c.get('altura', 0.45),
            'tamanho': c.get('tamanho', 100), 'ocultar': bool(c.get('ocultar')), 'remotas': c.get('remotas', True),
            'gotas': c.get('gotas') or [], 'pc': PC}


def pedir_aprovacao(d, gota_env):
    """PermissionRequest do Claude do terminal: pergunta pela gota; sem resposta, cai na pergunta normal do terminal."""
    tool = d.get('tool_name') or ''
    if ler_json(CONFIG, {}).get('aprov_terminal', True) is False:   # Configurações › Uso do computador
        return {}
    if gota_env or tool in ('AskUserQuestion', 'ExitPlanMode') or (time.time() - _ultimo_poll[0] > 75 and not assinantes_ativos()):
        return {}
    inp = d.get('tool_input') if isinstance(d.get('tool_input'), dict) else {}
    detalhe = inp.get('command') or inp.get('file_path') or inp.get('url') or json.dumps(inp, ensure_ascii=False)
    aid = uuid.uuid4().hex[:8]
    a = {'resposta': None}
    a['ev'] = publicar('aprovar', id=aid, gota=gota_terminal(), texto=descrever(tool, inp), detalhe=str(detalhe)[:500],
                       servidor_nome=nome_local())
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
    """Vale a primeira resposta (de qualquer janela ou aparelho); as outras recebem "aprovado" e fecham o cartão."""
    with _ev:
        a = _aprov.get(aid)
        if a and a['resposta'] is None and resposta in ('permitir', 'negar', 'terminal'):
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
    clis = [('gota', GOTA_CLI)] if PC else [('maos', MAOS_CLI), ('gota', GOTA_CLI)] + ([('email', EMAIL_CLI)] if E is not None else [])
    if COFRE is not None:
        clis.append(('cofre', COFRE_CLI))
    for nome, fonte in clis:
        cam = f'{CASA}/.local/bin/{nome}'
        novo = (fonte.replace('PASTA_GOTA', PASTA).replace('PORTA_GOTA', str(PORTA))
                .replace('CODIGO_GOTA', os.path.dirname(os.path.abspath(__file__))))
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
        a['ev'] = publicar('aprovar', id=aid, gota='gota', texto=res['confirmar'], detalhe='')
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
        publicar_mensagem(gid, f'Reunião transcrita ({max(1, round(segundos / 60))} min).\n\n{limpar(resumo)}\n\n'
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
    {'id': 'organizar', 'rotulo': 'Organizar o dia', 'texto': 'Me ajuda a organizar o meu dia: pergunte o que eu preciso fazer e monte uma lista curta, por prioridade.'},
    {'id': 'ideias', 'rotulo': 'Ideias', 'texto': 'Me dá 3 ideias rápidas e criativas. Antes, pergunte sobre o que eu quero ideias.'},
    {'id': 'uso', 'rotulo': 'Uso', 'acao': 'uso'},
    {'id': 'print', 'rotulo': 'Print', 'acao': 'print'},
    {'id': 'semana', 'rotulo': 'Semana', 'texto': PROMPT_SEMANA},
]

# atalhos que chegaram depois: entram uma vez na lista de quem já tinha a Gota (na frente)
PILULAS_NOVAS = [
    {'id': 'explicar', 'rotulo': 'O que é isso?', 'acao': 'explicar'},
    {'id': 'perdi', 'rotulo': 'O que perdi?', 'texto': 'O que eu perdi? Veja minhas notificações (e, se precisar, abra as '
     'conversas com as Mãos) e me faça um resumo curto por pessoa ou grupo, destacando o que precisa da minha resposta.'},
    {'id': 'responder', 'rotulo': 'Responder', 'texto': 'Veja nas notificações as mensagens que estão esperando minha '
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
    if not cfg.get('pilulas_v3'):   # atalhos padrão perderam o emoji do rótulo (só os que ninguém editou)
        antigos = {'📝 Organizar o dia', '💡 Ideias', '📊 Uso', '📸 Print', '🗓️ Semana', '🔎 O que é isso?', '📬 O que perdi?', '✍️ Responder'}
        for x in l:
            if x.get('rotulo') in antigos:
                x['rotulo'] = x['rotulo'].split(' ', 1)[1]
        gravar_json(PILULAS, l)
        cfg['pilulas_v3'] = True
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
                tok = (cred.get('claudeAiOauth') or {}).get('accessToken', '') or token_longo(c)   # conta só com o login de 1 ano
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
    r = {'contas': saida, 'texto': 'Uso dos planos\n\n' + ('\n\n'.join(linhas) if linhas else 'Nenhuma conta conectada ainda. Conecte a sua em Configurações › Contas.')}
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
        publicar_mensagem(gid, 'Resumo da semana\n\n' + limpar(txt), 'Resumo da semana')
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


# Lembretes e rotinas agora são fluxos simples (f['simples'] = True): o gatilho guarda o horário e as etapas são
# "Texto → Avisar no chat" (lembrete) ou "Gota → Avisar no chat" (rotina). As funções abaixo mantêm o formato antigo
# ({id, texto, tarefa, repetir, quando, dia, gota}) para o chat, o `gota lembretes` e os aparelhos de versões antigas.
# O lembretes.json antigo é migrado sozinho para fluxos (cópia em lembretes-migrados.json).

def _gatilho_de_repetir(ts, rep, dia=None):
    lt = time.localtime(ts)
    hora = time.strftime('%H:%M', lt)
    if rep == 'mensal':
        return {'tipo': 'mensal', 'hora': hora, 'dia': int(dia or lt.tm_mday)}
    if rep in ('diario', 'dias_uteis', 'semanal'):
        dias = {'diario': list(range(7)), 'dias_uteis': [0, 1, 2, 3, 4], 'semanal': [lt.tm_wday]}[rep]
        return {'tipo': 'horario', 'hora': hora, 'dias': dias}
    return {'tipo': 'data', 'quando': time.strftime('%Y-%m-%dT%H:%M', lt), 'hora': hora}


def _repetir_de_gatilho(g):
    t = (g or {}).get('tipo')
    if t == 'mensal':
        return 'mensal'
    if t == 'horario':
        d = sorted(g.get('dias') or range(7))
        return 'diario' if len(d) == 7 else 'dias_uteis' if d == [0, 1, 2, 3, 4] else 'semanal'
    return 'nao'


def _quando_gatilho(g, depois=None):
    """Próxima vez (timestamp) que o gatilho dispara; None se manual/intervalo ou se a data já passou."""
    import calendar
    from datetime import datetime, timedelta
    g = g or {}
    agora = depois if depois is not None else time.time()
    try:
        if g.get('tipo') == 'data':
            return datetime.fromisoformat(str(g.get('quando'))).timestamp()
        h, mi = (int(x) for x in str(g.get('hora') or '08:00').split(':'))
        base = datetime.fromtimestamp(agora).replace(hour=h, minute=mi, second=0, microsecond=0)
        if g.get('tipo') == 'horario':
            dias = g.get('dias') or list(range(7))
            for k in range(8):
                d = base + timedelta(days=k)
                if d.weekday() in dias and d.timestamp() > agora:
                    return d.timestamp()
        if g.get('tipo') == 'mensal':
            a, m = base.year, base.month
            for _ in range(3):
                d = base.replace(year=a, month=m, day=min(int(g.get('dia') or 1), calendar.monthrange(a, m)[1]))
                if d.timestamp() > agora:
                    return d.timestamp()
                a, m = (a + 1, 1) if m == 12 else (a, m + 1)
    except Exception:
        pass
    return None


def desc_gatilho(g):
    """"08:00 · todo dia", "qui 10/12 09:00", "todo dia 5 · 09:00" (mesmo texto das telas)."""
    from datetime import datetime
    g = g or {}
    t = g.get('tipo')
    if t == 'data':
        try:
            d = datetime.fromisoformat(str(g.get('quando')))
            return f"{DIAS[d.weekday()]} {d.strftime('%d/%m %H:%M')} · uma vez"
        except Exception:
            return 'uma vez'
    if t == 'mensal':
        return f"todo dia {g.get('dia') or 1} · {g.get('hora')}"
    if t == 'intervalo':
        m = int(g.get('minutos') or 60)
        return f"a cada {m // 60} h" if m % 60 == 0 else f'a cada {m} min'
    if t == 'horario':
        d = sorted(g.get('dias') or range(7))
        return f"{g.get('hora')} · " + ('todo dia' if len(d) == 7 else 'dias úteis' if d == [0, 1, 2, 3, 4] else ', '.join(DIAS[x] for x in d))
    return 'quando você mandar'


def _lembrete_de_fluxo(f):
    """Fluxo simples no formato antigo de lembrete."""
    nos = f.get('nos') or []
    texto = next((str(n.get('texto') or '') for n in nos if n.get('tipo') == 'texto'), '')
    tarefa = next((str(n.get('pedido') or '') for n in nos if n.get('tipo') == 'gota'), '')
    g = f.get('gatilho') or {}
    quando = _quando_gatilho(g) or 0
    return {'id': f['id'], 'texto': texto or f.get('nome') or '', 'tarefa': tarefa, 'repetir': _repetir_de_gatilho(g),
            'quando': quando, 'dia': g.get('dia') or (time.localtime(quando).tm_mday if quando else 1), 'gota': f.get('gota') or 'gota',
            'ativo': bool(f.get('ativo', True)), 'fluxo': True, 'gatilho': g, '_desc': desc_gatilho(g)}


def _fluxo_de_lembrete(l, lid=None):
    texto = str(l.get('texto') or '').strip()[:300]
    tarefa = str(l.get('tarefa') or '').strip()[:4000]
    etapas = ([{'tipo': 'gota', 'pedido': tarefa}, {'tipo': 'avisar', 'titulo': (texto or 'Rotina')[:80]}] if tarefa
              else [{'tipo': 'texto', 'texto': texto}, {'tipo': 'avisar', 'titulo': 'Lembrete'}])
    f = _limpar_fluxo({'nome': (texto or tarefa)[:60], 'icone': 'ic:relogio:ambar', 'gota': str(l.get('gota') or 'gota')[:40],
                       'gatilho': l['gatilho'], 'etapas': etapas, 'ativo': True, 'simples': True})
    if lid:
        f['id'] = lid
    return f


def _limitar_fluxos(l):
    """Fluxos comuns: os 100 mais novos; lembretes (fluxos simples) contam à parte, até 200 (como o lembretes.json antigo).
    Um não empurra o outro para fora."""
    comuns = [x for x in l if not x.get('simples')][-100:]
    simples = [x for x in l if x.get('simples')][-200:]
    manter = {id(x) for x in comuns + simples}
    return [x for x in l if id(x) in manter]


def _gravar_fluxo_simples(f):
    """Grava direto (sem o "incompleto fica desligado" do editor: um lembrete marcado continua marcado)."""
    with _trava_telas:
        l = [x for x in _fluxos() if x['id'] != f['id']]
        l.append(f)
        gravar_json(FLUXOS, _limitar_fluxos(l))


def migrar_lembretes():
    """lembretes.json (versões até o cérebro 38) vira fluxos simples, com o mesmo id e o mesmo horário."""
    with _trava_global:
        ls = ler_json(LEMBRETES, [])
        if not ls:
            return 0
        ids = {x['id'] for x in _fluxos()}
        n = 0
        for l in ls:
            try:
                if not l.get('id') or l['id'] in ids:
                    continue
                g = _gatilho_de_repetir(float(l['quando']), l.get('repetir', 'nao'), l.get('dia'))
                f = _fluxo_de_lembrete(dict(l, gatilho=g), l['id'])
                f['ultimo'] = 0   # um lembrete que já venceu (até 6 h) ainda dispara, como no agendador antigo
                _gravar_fluxo_simples(f)
                n += 1
            except Exception as ex:
                log(f'migrar lembrete {l.get("id")}: {ex}')
        antigos = ler_json(f'{PASTA}/lembretes-migrados.json', [])
        gravar_json(f'{PASTA}/lembretes-migrados.json', (antigos + ls)[-400:])
        gravar_json(LEMBRETES, [])
    log(f'lembretes: {n} migrados para fluxos')
    return n


def lembretes():
    """Lembretes e rotinas (fluxos simples) no formato antigo, do mais próximo para o mais longe."""
    migrar_lembretes()
    ls = [_lembrete_de_fluxo(f) for f in _fluxos() if f.get('simples')]
    return sorted(ls, key=lambda x: x.get('quando') or 9e12)


def descrever_lembrete(l):
    if l.get('_desc'):
        return l['_desc']
    from datetime import datetime
    d = datetime.fromtimestamp(l['quando'])
    rep = {'nao': '', 'diario': ' · todo dia', 'dias_uteis': ' · dias úteis', 'semanal': ' · toda semana',
           'mensal': ' · todo mês'}.get(l.get('repetir', 'nao'), '')
    return f"{DIAS[d.weekday()]} {d.strftime('%d/%m %H:%M')}{rep}"


def criar_lembrete(d):
    """Botão "Criar lembrete/rotina" do chat e /lembretes/criar: grava um fluxo simples."""
    from datetime import datetime
    texto = str(d.get('texto') or '').strip()[:300]
    tarefa = str(d.get('tarefa') or '').strip()[:600]
    rep = d.get('repetir') if d.get('repetir') in REPETIR else 'nao'
    if not texto and not tarefa:
        raise RuntimeError('Lembrete sem texto.')
    try:
        dt = datetime.fromisoformat(str(d.get('quando') or '').strip())
        if dt.tzinfo is None and str(d.get('fuso', '')).lstrip('-').isdigit():   # hora do aparelho que pediu (outro fuso)
            from datetime import timezone, timedelta
            dt = dt.replace(tzinfo=timezone(timedelta(minutes=int(d['fuso']))))
        ts = dt.timestamp()
    except Exception:
        raise RuntimeError('Não entendi a data do lembrete.')
    dia = datetime.fromtimestamp(ts).day
    if ts <= time.time():
        ts = _proximo(ts, rep, dia)
        if ts is None:
            raise RuntimeError('Esse horário já passou.')
    f = _fluxo_de_lembrete({'texto': texto or tarefa, 'tarefa': tarefa, 'gota': d.get('gota') or 'gota',
                            'gatilho': _gatilho_de_repetir(ts, rep, dia)})
    _gravar_fluxo_simples(f)
    log(f'lembrete criado {f["id"]} {rep} (fluxo simples)')
    l = _lembrete_de_fluxo(f)
    return dict(l, descricao=descrever_lembrete(l))


def apagar_lembrete(lid):
    with _trava_telas:
        fs = _fluxos()
        novo = [x for x in fs if not (x['id'] == lid and x.get('simples'))]
        if len(novo) != len(fs):
            gravar_json(FLUXOS, novo)
    with _trava_global:   # sobra de antes da migração
        ls = ler_json(LEMBRETES, [])
        resto = [x for x in ls if x.get('id') != lid]
        if len(resto) != len(ls):
            gravar_json(LEMBRETES, resto)
    return len(novo) != len(fs) or len(resto) != len(ls)


def verificar_lembretes():
    """Os lembretes rodam como fluxos (verificar_fluxos); aqui só migra o que um aparelho antigo ainda gravou."""
    migrar_lembretes()


GOTA_CLI = r'''#!/usr/bin/env python3
"""gota: acesso a coisas do aparelho (agenda, contatos, lembretes)."""
import json, os, sys, urllib.request
AJUDA = """Comandos do aparelho:
  gota agenda [DIAS]        compromissos da agenda do aparelho, com o id de cada um (padrão: 7 dias)
  gota agendas              agendas do aparelho (id, nome, se dá para escrever)
  gota evento ID            detalhes de um compromisso
  gota evento-novo --titulo "..." --inicio AAAA-MM-DDTHH:MM [--fim AAAA-MM-DDTHH:MM] [--dia-todo]
                   [--local "..."] [--descricao "..."] [--agenda ID]
                   (com --dia-todo as datas são AAAA-MM-DD e --fim é o último dia)
  gota evento-alterar ID [--titulo ...] [--inicio ...] [--fim ...] [--local ...] [--descricao ...]
  gota evento-apagar ID
      (os três só PREPARAM: mostre o bloco devolvido; a pessoa confirma no botão)
  gota contatos NOME        telefone e e-mail dos contatos com esse nome
  gota lembretes            lembretes e rotinas marcados
  gota rede                 aparelhos da Conta Gota, as gotas de cada um e quem está online
  gota rede pedir "APARELHO" "GOTA" "pedido"
                            pede algo para uma gota de outro aparelho e espera a resposta
Para CRIAR lembrete ou rotina use o botão de ação lembrete (a pessoa toca para confirmar)."""
CMDS = ('agenda', 'agendas', 'evento', 'evento-novo', 'evento-alterar', 'evento-apagar', 'contatos', 'lembretes', 'rede')
a = sys.argv[1:]
if a[:1] == ['servidor']:   # gota servidor …: este cérebro como servidor da Conta Gota (parear, convite, nome…)
    os.environ.setdefault('GOTA_DIR', 'PASTA_GOTA'); os.environ.setdefault('GOTA_PORTA', 'PORTA_GOTA')
    os.execvp('python3', ['python3', 'CODIGO_GOTA/gota_servidor.py'] + a[1:])
if not a or a[0] not in CMDS:
    print(AJUDA); sys.exit(0 if not a or a[0] in ('ajuda', 'help') else 2)


def chamar(rota, corpo, tempo=90):
    tok = open('PASTA_GOTA/token-hook').read().strip()
    req = urllib.request.Request('http://127.0.0.1:PORTA_GOTA' + rota, data=json.dumps(corpo).encode(),
                                 headers={'Authorization': 'Bearer ' + tok, 'Content-Type': 'application/json',
                                          'X-Gota': os.environ.get('GOTA_ID', '')})
    return json.loads(urllib.request.urlopen(req, timeout=tempo).read())


if a[0] == 'rede':
    if len(a) == 1:
        r = chamar('/rede', {})
        if r.get('erro'):
            print(r['erro']); sys.exit(1)
        for ap in r.get('aparelhos', []):
            on = 'online' if ap.get('online') else 'offline'
            print(f"- {ap['nome']}{' (este aparelho)' if ap.get('este') else ''} [{on}{', ' + ap['app'] if ap.get('app') else ''}]")
            for g in ap.get('gotas', []):
                print(f"    • {g.get('nome')} (id {g.get('id')}{', ' + g['provedor'] if g.get('provedor') else ''})"
                      + (f": {g['descricao'][:80]}" if g.get('descricao') else ''))
            if not ap.get('gotas'):
                print('    (sem gotas na rede: app antigo, desligado ou outra frase de segurança)')
        sys.exit(0)
    if len(a) >= 5 and a[1] == 'pedir':
        r = chamar('/rede/pedir', {'aparelho': a[2], 'gota': a[3], 'texto': ' '.join(a[4:]), 'esperar': True, 'tempo': 100}, 130)
        if r.get('erro'):
            print(r['erro']); sys.exit(1)
        print(r.get('resposta') or r.get('aviso') or r)
        sys.exit(0)
    print('Uso: gota rede   |   gota rede pedir "APARELHO" "GOTA" "pedido"'); sys.exit(2)
c = {'acao': a[0].replace('-', '_')}
if a[0] == 'agenda':
    c['dias'] = int(a[1]) if len(a) > 1 and a[1].isdigit() else 7
if a[0] == 'contatos':
    if len(a) < 2:
        print('Diga o nome: gota contatos Maria'); sys.exit(2)
    c['texto'] = ' '.join(a[1:])
if a[0].startswith('evento'):
    resto = a[1:]
    if a[0] != 'evento-novo':
        if not resto or not resto[0].isdigit():
            print('Diga o id do compromisso (veja em gota agenda).'); sys.exit(2)
        c['id'] = int(resto.pop(0))
    while resto:
        k = resto.pop(0)
        if k == '--dia-todo':
            c['dia_todo'] = True
        elif k.startswith('--') and k[2:] in ('titulo', 'inicio', 'fim', 'local', 'descricao', 'agenda') and resto:
            c[k[2:]] = resto.pop(0)
        else:
            print(f'Opção desconhecida: {k}\n\n' + AJUDA); sys.exit(2)
tok = open('PASTA_GOTA/token-hook').read().strip()
req = urllib.request.Request('http://127.0.0.1:PORTA_GOTA/aparelho', data=json.dumps(c).encode(),
                             headers={'Authorization': 'Bearer ' + tok, 'Content-Type': 'application/json',
                                      'X-Gota': os.environ.get('GOTA_ID', '')})
r = json.loads(urllib.request.urlopen(req, timeout=90).read())
print(r.get('ok') or r.get('erro') or r)
sys.exit(0 if r.get('ok') else 1)
'''

EMAIL_CLI = '''#!/bin/sh
# email: contas de e-mail da pessoa (ler; enviar/mover/apagar só com o toque dela no botão)
GOTA_DIR='PASTA_GOTA' exec python3 'CODIGO_GOTA/email_contas.py' "$@"
'''

# ----- agenda do aparelho: criar/alterar/apagar só depois do toque da pessoa no botão -----
AGENDA_PEND = f'{PASTA}/agenda-pendentes.json'
_trava_agenda = threading.Lock()


def _data_ok(s, dia_todo=False):
    import datetime
    s = (s or '').strip()
    try:
        if dia_todo:
            return datetime.datetime.strptime(s[:10], '%Y-%m-%d')
        return datetime.datetime.strptime(s[:16], '%Y-%m-%dT%H:%M')
    except ValueError:
        raise ValueError(f'data inválida "{s}": use ' + ('AAAA-MM-DD' if dia_todo else 'AAAA-MM-DDTHH:MM'))


def _quando_evento(ini, fim, dia_todo):
    d = lambda x: f'{_DIAS[x.weekday()][:3]} {x:%d/%m/%Y}'
    if dia_todo:
        return d(ini) + ' (dia todo)' + (f' até {d(fim)}' if fim and fim.date() != ini.date() else '')
    if fim and fim.date() == ini.date():
        return f'{d(ini)} {ini:%H:%M}–{fim:%H:%M}'
    return f'{d(ini)} {ini:%H:%M}' + (f' até {d(fim)} {fim:%H:%M}' if fim else '')


def _novo_id_agenda():
    if E is not None:
        return E.novo_id()
    usados = {x.get('id') for x in ler_json(AGENDA_PEND, [])}
    while True:
        r = uuid.uuid4().hex[:4]
        if r not in usados:
            return r


def preparar_evento(c):
    """evento_novo / evento_alterar / evento_apagar: guarda o pedido e devolve o resumo com os botões."""
    import datetime
    acao = c['acao']
    campos = {k: str(c[k]).strip()[:2000] for k in ('titulo', 'inicio', 'fim', 'local', 'descricao', 'agenda') if c.get(k) not in (None, '')}
    dia_todo = bool(c.get('dia_todo'))
    atual = ''
    if acao in ('evento_alterar', 'evento_apagar'):
        v = aparelho({'acao': 'agenda_ver', 'id': int(c.get('id') or 0)})
        if not v.get('ok'):
            return v
        atual = v['ok']
    ini = fim = None
    if acao == 'evento_novo':
        if not campos.get('titulo') or not campos.get('inicio'):
            return {'erro': 'Para marcar preciso de --titulo e --inicio AAAA-MM-DDTHH:MM.'}
    try:
        if campos.get('inicio'):
            ini = _data_ok(campos['inicio'], dia_todo)
        if campos.get('fim'):
            fim = _data_ok(campos['fim'], dia_todo)
    except ValueError as ex:
        return {'erro': str(ex)}
    if acao == 'evento_novo' and fim is None:
        fim = ini if dia_todo else ini + datetime.timedelta(hours=1)   # dia todo: --fim é o último dia (inclusive)
        campos['fim'] = fim.strftime('%Y-%m-%d' if dia_todo else '%Y-%m-%dT%H:%M')
    if ini and fim and fim < ini:
        return {'erro': 'O fim está antes do início.'}
    if acao == 'evento_alterar' and not campos:
        return {'erro': 'Diga o que mudar (--titulo, --inicio, --fim, --local ou --descricao).'}
    r = {'id': _novo_id_agenda(), 'acao': acao, 'evento': int(c.get('id') or 0), 'campos': campos, 'dia_todo': dia_todo,
         'estado': 'pendente', 't': time.time(), 'gota': c.get('gota', '')}
    with _trava_agenda:
        l = [x for x in ler_json(AGENDA_PEND, []) if x.get('estado') == 'pendente' or time.time() - x.get('t', 0) < 30 * 86400]
        l.append(r)
        gravar_json(AGENDA_PEND, l[-100:], privado=True)
    if acao == 'evento_novo':
        txt = (f'Novo compromisso: {campos["titulo"]}\nQuando: {_quando_evento(ini, fim, dia_todo)}'
               + (f'\nOnde: {campos["local"]}' if campos.get('local') else '')
               + (f'\nObs.: {campos["descricao"][:200]}' if campos.get('descricao') else '')
               + f'\n\n[[opções: Salvar na agenda {r["id"]} | Descartar {r["id"]}]]')
    elif acao == 'evento_alterar':
        mud = []
        if 'titulo' in campos: mud.append(f'título: {campos["titulo"]}')
        if ini or fim: mud.append('quando: ' + (_quando_evento(ini, fim, dia_todo) if ini else f'termina {fim:%d/%m %H:%M}'))
        if 'local' in campos: mud.append(f'local: {campos["local"]}')
        if 'descricao' in campos: mud.append('descrição nova')
        txt = (f'Mudar compromisso:\n{atual}\n\nFica assim → ' + '; '.join(mud)
               + f'\n\n[[opções: Alterar evento {r["id"]} | Descartar {r["id"]}]]')
    else:
        txt = f'Apagar compromisso:\n{atual}\n\n[[opções: Apagar evento {r["id"]} | Descartar {r["id"]}]]'
    log(f'agenda: {acao} preparado {r["id"]}')
    return {'ok': 'Preparado (NADA mudou ainda). Termine sua mensagem com este bloco, exatamente igual (a pessoa decide no botão):\n\n' + txt}


def executar_evento(rid):
    with _trava_agenda:
        l = ler_json(AGENDA_PEND, [])
        r = next((x for x in l if x.get('id') == rid), None)
        if not r:
            return None
        if r['estado'] != 'pendente':
            return '✓ Isso já foi feito.' if r['estado'] == 'feito' else 'Esse pedido foi descartado. Peça de novo se quiser.'
        if time.time() - r.get('t', 0) > 7 * 86400:
            return 'Esse pedido é antigo demais. Peça de novo à Gota.'
        r['estado'] = 'andamento'
        gravar_json(AGENDA_PEND, l, privado=True)
    cmd = dict(r['campos'], acao={'evento_novo': 'agenda_criar', 'evento_alterar': 'agenda_alterar',
                                  'evento_apagar': 'agenda_apagar'}[r['acao']], id=r['evento'], dia_todo=r['dia_todo'])
    res = aparelho(cmd)
    with _trava_agenda:
        l = ler_json(AGENDA_PEND, [])
        x = next((x for x in l if x.get('id') == rid), None)
        if x:
            x['estado'] = 'feito' if res.get('ok') else 'pendente'
            gravar_json(AGENDA_PEND, l, privado=True)
    log(f'agenda: {r["acao"]} {rid} → {"ok" if res.get("ok") else res.get("erro", "")[:80]}')
    return res['ok'] if res.get('ok') else ('Não consegui: ' + str(res.get('erro') or 'o aparelho não respondeu'))


def descartar_evento(rid):
    with _trava_agenda:
        l = ler_json(AGENDA_PEND, [])
        r = next((x for x in l if x.get('id') == rid and x.get('estado') == 'pendente'), None)
        if r:
            r['estado'] = 'descartado'
            gravar_json(AGENDA_PEND, l, privado=True)
        return r


ACOES_APARELHO = ('agenda', 'agendas', 'evento', 'evento_novo', 'evento_alterar', 'evento_apagar', 'contatos', 'lembretes')


def aparelho(c):
    if c.get('acao') == 'lembretes':
        ls = lembretes()
        if not ls:
            return {'ok': 'Nenhum lembrete marcado.'}
        return {'ok': '\n'.join(f"- {descrever_lembrete(l)}: {l['texto']}" + (' (rotina)' if l.get('tarefa') else '') for l in ls)}
    if c.get('acao') in ('evento_novo', 'evento_alterar', 'evento_apagar'):
        return preparar_evento(c)
    if c.get('acao') == 'evento':
        c = dict(c, acao='agenda_ver')
    if time.time() - _ultimo_poll[0] > 75:
        return {'erro': 'A gota precisa estar ligada na tela para isso. Peça para a pessoa abrir o app da Gota.'}
    res = _maos_uma_vez(c)
    return res or {'erro': 'O aparelho não respondeu (a gota está ligada?).'}


# ----- botões de confirmação ([[opções: …]]): o toque da pessoa chega como mensagem e o servidor executa -----

BOTOES = (r'(instalar habilidade|descartar habilidade|guardar no cofre|apagar do cofre|abrir no app de e-mail|enviar pela gota|enviar e-mail|editar|descartar|mover e-mail|apagar e-mail|salvar na agenda|'
          r'alterar evento|apagar evento) ([0-9a-f]{4})')


def lembrar_gota(gid, texto):
    """Conta à gota, na próxima mensagem, o que aconteceu fora dela (ex.: e-mail enviado pelo botão)."""
    with _trava_global:
        e = estado(gid)
        e['pendente'] = (e.get('pendente') or [])[-4:] + [texto[:1000]]
        gravar_json(f'{EST}/{gid}.json', e)


def tratar_botao(g, verbo, rid):
    """Devolve {'resposta': …} quando resolveu, um texto quando a gota precisa agir (Editar) ou None (não era botão)."""
    if verbo in ('guardar no cofre', 'apagar do cofre'):
        return cofre_botao(g, verbo, rid)
    if verbo == 'transformar em habilidade':
        return habilidade_botao(g, verbo)
    if verbo in ('instalar habilidade', 'descartar habilidade'):
        return habilidade_botao(g, verbo, rid)
    pe = E.pegar(rid) if E is not None else None
    pa = next((x for x in ler_json(AGENDA_PEND, []) if x.get('id') == rid), None)
    if verbo == 'descartar':
        if pe and E.descartar(rid):
            log(f'e-mail {rid} descartado')
            lembrar_gota(g['id'], f'(A pessoa descartou o pedido de e-mail {rid}.)')
            return {'resposta': 'Ok, descartei. Nada foi enviado nem mudado.'}
        if pa and descartar_evento(rid):
            lembrar_gota(g['id'], f'(A pessoa descartou o pedido de agenda {rid}.)')
            return {'resposta': 'Ok, descartei. A agenda não mudou.'}
        return {'resposta': 'Esse pedido já tinha sido resolvido.'} if (pe or pa) else None
    if verbo in ('salvar na agenda', 'alterar evento', 'apagar evento'):
        if not pa:
            return None
        r = executar_evento(rid)
        lembrar_gota(g['id'], f'(Pedido de agenda {rid}: {r})')
        return {'resposta': r}
    if not pe:
        return None
    if pe['estado'] in ('enviado', 'feito') and verbo != 'editar':
        return {'resposta': '✓ Isso já foi feito.'}
    try:
        if verbo == 'abrir no app de e-mail' and pe['tipo'] in ('email', 'email_app'):
            r, acao = E.abrir_no_app(rid)
            log(f'e-mail {rid} aberto no app de e-mail')
            lembrar_gota(g['id'], f'(A pessoa abriu o e-mail {rid} no app de e-mail dela, já preenchido'
                         + (f' para {r["para"]}' if r.get('para') else '') + f', assunto "{r["assunto"][:80]}". '
                         'Quem envia é ela, no app; você não sabe se ela enviou.)')
            return {'resposta': ('Abri o seu app de e-mail já preenchido: confira e toque em Enviar lá. '
                                 'Se não abriu, toque no botão abaixo.\n' + E.marca_acao(acao)), 'abrir': acao}
        if verbo in ('enviar e-mail', 'enviar pela gota') and pe['tipo'] == 'email':
            r, aviso = E.enviar(rid)
            log(f'e-mail {rid} enviado (conta {r["conta"]})')
            lembrar_gota(g['id'], f'(O e-mail {rid} para {r["para"]}, assunto "{r["assunto"][:80]}", foi ENVIADO pela pessoa no botão.)')
            return {'resposta': f'E-mail enviado de {r["de"]} para {r["para"]}.{aviso}'}
        if verbo in ('mover e-mail', 'apagar e-mail') and pe['tipo'] in ('mover', 'lixeira'):
            r = E.executar_mover(rid)
            log(f'e-mail {rid}: {r["tipo"]} ok')
            lembrar_gota(g['id'], f'(Pedido {rid} feito: e-mail movido para "{r["destino_nome"]}".)')
            return {'resposta': f'Pronto: movi para "{r["destino_nome"]}".' if r['tipo'] == 'mover' else 'Pronto: mandei para a lixeira.'}
        if verbo in ('enviar e-mail', 'enviar pela gota') and pe['tipo'] == 'email_app':
            return {'resposta': 'Este rascunho é para o seu app de e-mail: toque em "Abrir no app de e-mail" (lá você toca em Enviar).'}
    except E.Erro as ex:
        log(f'e-mail {rid}: {verbo} falhou')
        return {'resposta': f'Não consegui: {ex}'}
    if verbo == 'editar' and pe['tipo'] in ('email', 'email_app'):
        if pe['estado'] == 'enviado':
            return {'resposta': 'Esse e-mail já foi enviado.'}
        if g['provedor'] not in ('claude', 'codex', 'auto'):
            return {'resposta': 'Para editar, peça a uma gota do Claude ou do ChatGPT.'}
        quem = (f'de {pe["de"]} ' if pe.get('de') else '') + f'para {pe["para"] or "(sem destinatário)"}'
        return (f'[{usuario()} tocou em "Editar" no e-mail {rid} ({quem}, assunto "{pe["assunto"]}"). '
                f'Texto atual:\n{pe["texto"]}\n\nPergunte em uma frase curta o que mudar. Quando a pessoa disser, grave com '
                f'email atualizar {rid} --texto "NOVO TEXTO" (ou --assunto/--para/--cc) e termine sua mensagem com o bloco que o '
                'comando devolver (com os botões). NÃO envie por outro caminho.]')
    return None


def cofre_botao(g, verbo, rid):
    if COFRE is None:
        return {'resposta': 'O cofre não está disponível nesta versão da Gota.'}
    try:   # pela operação da tela: no modo "cofre central" o item está no outro servidor
        x = next((i for i in _extra_cofre({'acao': 'listar'}, {})['itens'] if i['pendente'] and i['id'].startswith(rid)), None)
        if not x:
            return {'resposta': 'Esse item já tinha sido resolvido (veja em Cofre).'}
        if verbo == 'guardar no cofre':
            _extra_cofre({'acao': 'salvar', 'item': {'id': x['id'], 'pendente': False}}, {})
            return {'resposta': f'Guardado no cofre: {x["titulo"]} ({{{{cofre:{x["nome"]}}}}}). Em Cofre dá para mudar o nome, '
                                'escolher quais gotas podem usar e pedir aprovação a cada uso.'}
        _extra_cofre({'acao': 'apagar', 'id': x['id']}, {})
        lembrar_gota(g['id'], f'(A pessoa apagou do cofre o valor {{{{cofre:{x["nome"]}}}}}: ele não existe mais.)')
        return {'resposta': 'Apaguei. O valor não ficou guardado em lugar nenhum da Gota (nem no histórico).'}
    except (CF.Erro, RuntimeError, TimeoutError) as ex:
        return {'resposta': f'Não consegui: {ex}'}


def agendador():
    n = 0
    while True:
        time.sleep(20)
        if COFRE is not None:
            try:
                COFRE.auto_trancar(int(ler_json(CONFIG, {}).get('cofre_auto_trancar') or 0))
            except Exception as ex:
                log(f'cofre: {ex}')
        try:
            verificar_lembretes()
        except Exception as ex:
            log(f'lembretes: {ex}')
        try:
            verificar_fluxos()
        except Exception as ex:
            log(f'fluxos: {ex}')
        n += 1
        if n % 15:
            continue
        try:
            hoje = time.strftime('%Y-%m-%d')
            if ler_json(AGENDA, {}).get('logins_dia') != hoje:   # logins (Claude perto de vencer, ChatGPT parado): 1x por dia
                cfg = ler_json(AGENDA, {})
                cfg['logins_dia'] = hoje
                gravar_json(AGENDA, cfg)
                threading.Thread(target=manter_logins, daemon=True, name='logins').start()
        except Exception as ex:
            log(f'logins: {ex}')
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


# ---------- rede de gotas (Conta Gota): ver e pedir coisas às gotas dos outros aparelhos ----------

def _norm(t):
    return R.normalizar(t) if R is not None else str(t or '').lower().strip()


def gotas_rede():
    """Gotas deste aparelho que aparecem para os outros (só as visíveis; nada de chaves nem contas)."""
    l = []
    for g in gotas():
        if not g.get('visivel', True):
            continue
        x = {'id': g['id'], 'nome': g['nome'], 'cor': g.get('cor', 'azul'), 'provedor': g.get('provedor', '')}
        for k in ('papel', 'forma', 'roupa'):
            if g.get(k):
                x[k] = g[k]
        if g.get('persona'):
            x['descricao'] = g['persona'][:160]
        l.append(x)
    return l


def gota_principal():
    l = gotas()
    return next((x for x in l if x.get('visivel', True)), l[0])


def achar_gota_local(q):
    q0, qn = str(q or '').strip(), _norm(q)
    l = gotas()
    return (next((x for x in l if x['id'] == q0), None) or next((x for x in l if _norm(x['nome']) == qn), None)
            or (next((x for x in l if _norm(x['nome']).startswith(qn)), None) if qn else None) or gota_principal())


def executar_pedido_rede(m):
    """Um pedido chegou de outro aparelho: roda na gota pedida como uma rotina e avisa a pessoa no chat desta gota."""
    g0 = achar_gota_local(m.get('para_gota'))
    gid = g0['id']
    de_ap = str(m.get('de_nome') or 'outro aparelho')[:60]
    de_g = str(m.get('de_gota_nome') or m.get('de_gota') or 'uma gota')[:40]
    texto = str(m.get('texto') or '').strip()[:4000]
    log(f'rede: pedido de {de_ap}/{de_g} para {gid}')
    if not gota_pronta(g0):
        resp = f'A gota {g0["nome"]} do aparelho de lá não tem uma conta de IA conectada, então não conseguiu responder.'
        publicar_mensagem(gid, f'Pedido da gota {de_g} do aparelho {de_ap}:\n{texto}\n\n(Não respondi: conecte uma conta de IA.)', 'Rede de gotas')
        return resp
    g = efetivo(g0)
    publicar('trabalho', gota=gid, origem='rede', texto=f'Pedido do aparelho {de_ap}…')
    pedido = (f'[Agora: {agora_texto()}]\n[pedido da gota {de_g} do aparelho {de_ap}] Outra gota da mesma pessoa, em outro '
              f'aparelho dela, pede o que está abaixo; a pessoa não está olhando este aparelho e a resposta volta para lá. '
              f'Responda curto. Ler e consultar pode. Ação irreversível ou externa (enviar mensagem ou e-mail, publicar, pagar, '
              f'comprar, apagar, mudar a agenda, mexer em arquivos dela…) NÃO faça: responda o que faria e diga que precisa do '
              f'"sim" de {usuario()} aqui neste aparelho.]\n{texto}')
    try:
        with trava(g['id']):
            resp = (responder_claude(g, pedido) if g['provedor'] == 'claude'
                    else responder_codex(g, pedido) if g['provedor'] == 'codex' else responder_api(g, pedido))
    except Parado:
        resp = '(O pedido foi interrompido no aparelho de lá.)'
    except Exception as ex:
        log(f'rede: pedido erro: {ex}')
        resp = f'(Não consegui fazer o pedido: {erro_amigavel(str(ex))})'
    finally:
        publicar('pronto', gota=gid, origem='rede', texto='')
    publicar_mensagem(gid, f'Pedido da gota {de_g} do aparelho {de_ap}:\n{texto}\n\nRespondi:\n{resp}', 'Rede de gotas')
    return resp


def resposta_rede_chegou(m, info):
    """Resposta de um pedido que ninguém estava esperando (ex.: o aparelho estava offline): vai para o chat da gota que pediu."""
    gid = info.get('de_gota') or ''
    rem = next((x for x in remotas() if x['id'] == gid), None)
    if rem:   # conversa direta com uma gota puxada de outro aparelho: a resposta entra no chat dela
        icone = 'Erro: ' if m.get('tipo') == 'erro' else ''
        publicar_mensagem(gid, icone + str(m.get('texto') or ''), 'Resposta que chegou depois')
        return
    gid = gid if any(x['id'] == gid for x in gotas()) else gota_principal()['id']
    quem = f'{info.get("para_gota") or "a gota"} no {m.get("de_nome") or info.get("para_nome") or "outro aparelho"}'
    pedido = str(info.get('texto') or '')[:300]
    icone = 'Erro na resposta' if m.get('tipo') == 'erro' else 'Resposta'
    publicar_mensagem(gid, f'{icone} de {quem}\n(você pediu: {pedido})\n\n{m.get("texto") or ""}', 'Rede de gotas')


REDE = R.Rede(PASTA, executar=executar_pedido_rede, ao_responder=resposta_rede_chegou, gotas=gotas_rede,
              app='computador' if PC else 'produto', log=log,
              servir=lambda op, a, m: servir_v2(op, a, m),                 # rede v2: este cérebro é um servidor de gotas
              ao_evento=lambda de, nome, evs: ao_evento_remoto(de, nome, evs),
              extra_presenca=lambda: info_servidor()) if R is not None else None


def rede_lista():
    if REDE is None:
        return {'erro': 'A rede de gotas não está disponível nesta versão da Gota.', 'aparelhos': []}
    est = REDE.estado()
    if not est['configurada']:
        return dict(est, aparelhos=[], erro='Entre na Conta Gota (no app, em Conta Gota) para ver as gotas dos seus outros aparelhos.')
    try:
        return dict(est, aparelhos=REDE.listar())
    except Exception as ex:
        return dict(REDE.estado(), aparelhos=[], erro=f'Não consegui ver a rede agora: {str(ex)[:160]}')


def rede_pedir(d, de_gota=''):
    if REDE is None or not REDE.estado()['configurada']:
        return {'erro': 'A rede de gotas está desligada: entre na Conta Gota no app.'}
    texto = str(d.get('texto') or '').strip()[:4000]
    if not texto:
        return {'erro': 'Diga o que pedir.'}
    aps = REDE.listar()
    ap = R.Rede.achar_aparelho(aps, str(d.get('aparelho') or ''))
    if not ap:
        return {'erro': 'Não achei esse aparelho na sua conta. Aparelhos: ' + ', '.join(a['nome'] for a in aps if not a['este'])}
    if ap['este']:
        return {'erro': 'Esse é este mesmo aparelho; fale direto com a gota aqui.'}
    g = R.Rede.achar_gota(ap['gotas'], str(d.get('gota') or ''))
    if not g and ap['gotas']:
        return {'erro': f'Não achei essa gota no {ap["nome"]}. Gotas de lá: ' + ', '.join(x['nome'] for x in ap['gotas'])}
    if not g:
        g = {'id': str(d.get('gota') or ''), 'nome': str(d.get('gota') or 'principal')}   # ainda sem presença: vai para a pedida ou a principal
    de = next((x for x in gotas() if x['id'] == de_gota), None)
    esperar = bool(d.get('esperar'))
    mid = REDE.enviar_pedido(ap['id'], g['id'], texto, de_gota=de['id'] if de else '', de_gota_nome=de['nome'] if de else 'app da Gota',
                             para_nome=ap['nome'], para_gota_nome=g['nome'], esperar=esperar)
    log(f'rede: pedido {mid[:8]} para {ap["id"]}/{g["id"]}')
    base = {'id': mid, 'aparelho': ap['nome'], 'gota': g['nome'], 'online': ap['online']}
    if not esperar:
        return dict(base, pendente=True, aviso=f'Pedido enviado para {g["nome"]} no {ap["nome"]}; a resposta aparece no chat quando chegar.')
    r = REDE.esperar_resposta(mid, max(5, min(float(d.get('tempo') or 240), 240)))
    if r is None:
        return dict(base, pendente=True, aviso=(f'{g["nome"]} no {ap["nome"]} ainda não respondeu'
                                                + ('' if ap['online'] else ' (o aparelho está offline)')
                                                + '. O pedido fica na fila e a resposta aparece no chat quando chegar.'))
    return dict(base, resposta=r.get('texto') or '', erro_remoto=r.get('tipo') == 'erro')


# ----- Gotas puxadas de outros aparelhos: aparecem aqui como gotas, mas quem responde é a gota de lá (pela rede) -----

REMOTAS = f'{PASTA}/remotas.json'


def remotas():
    return ler_json(REMOTAS, [])


def remotas_estado():
    l = remotas()
    aps, erro = {}, ''
    if l and REDE is not None and REDE.estado()['configurada']:
        try:
            aps = {a['id']: a for a in REDE.listar()}
        except Exception as ex:
            erro = str(ex)[:160]
    out = []
    for r in l:
        a = aps.get(r['aparelho'])
        g = next((x for x in (a or {}).get('gotas', []) if x.get('id') == r['gota']), None)
        out.append(dict(r, nome=(g or {}).get('nome') or r['nome'], cor=(g or {}).get('cor') or r['cor'],
                        aparelho_nome=(a or {}).get('nome') or r['aparelho_nome'], online=bool(a and a.get('online')),
                        sumiu=bool(aps) and not g))
    return {'remotas': out, 'erro': erro}


def remota_adicionar(d):
    if REDE is None or not REDE.estado()['configurada']:
        return {'erro': 'Entre na Conta Gota primeiro (Configurações › Conta Gota e rede).'}
    a = next((x for x in REDE.listar() if x['id'] == d.get('aparelho') and not x['este']), None)
    g = next((x for x in (a or {}).get('gotas', []) if x.get('id') == d.get('gota')), None)
    if not g:
        return {'erro': 'Não achei essa gota na rede agora.'}
    rid = 'r-' + hashlib.sha1(f'{a["id"]}/{g["id"]}'.encode()).hexdigest()[:10]
    with _trava_global:
        l = [x for x in remotas() if x['id'] != rid]
        l.append({'id': rid, 'aparelho': a['id'], 'gota': g['id'], 'nome': g.get('nome') or g['id'], 'cor': g.get('cor') or 'azul',
                  'provedor': g.get('provedor', ''), 'aparelho_nome': a['nome']})
        gravar_json(REMOTAS, l[-20:])
    log(f'gota puxada: {g["id"]} de {a["nome"]}')
    return {'ok': True, 'id': rid}


def remota_remover(rid):
    with _trava_global:
        gravar_json(REMOTAS, [x for x in remotas() if x['id'] != rid])
    try: os.remove(f'{EST}/{rid}.json')
    except Exception: pass
    return {'ok': True}


def remota_chat(d):
    r = next((x for x in remotas() if x['id'] == d.get('id')), None)
    if not r:
        return {'erro': 'Essa gota não está mais aqui.'}
    if REDE is None or not REDE.estado()['configurada']:
        return {'erro': 'A rede de gotas está desligada: entre na Conta Gota (Configurações › Conta Gota e rede).'}
    texto = str(d.get('texto') or '').strip()[:3600]
    if not texto:
        return {'erro': 'mensagem vazia'}
    onde = nome_pc() if PC else 'outro aparelho'
    pedido = (f'[{usuario()} está conversando DIRETO com você, pela Gota do {onde}: ele puxou você para a tela de lá. '
              f'Responda a ele normalmente, como numa conversa sua.]\n{texto}')
    mid = REDE.enviar_pedido(r['aparelho'], r['gota'], pedido, de_gota=r['id'], de_gota_nome=f'{usuario()} (direto, pelo {onde})',
                             para_nome=r['aparelho_nome'], para_gota_nome=r['nome'], esperar=True)
    publicar('trabalho', gota=r['id'], origem='rede', texto=f'Enviado para o {r["aparelho_nome"]}…')
    resp = REDE.esperar_resposta(mid, 240)
    publicar('pronto', gota=r['id'], origem='rede', texto='')
    if resp is None:
        return {'resposta': f'O {r["aparelho_nome"]} ainda não respondeu. A mensagem fica na fila (até 7 dias) e a resposta '
                            'aparece aqui quando chegar.', 'pendente': True}
    return {'resposta': ('Erro: ' if resp.get('tipo') == 'erro' else '') + (resp.get('texto') or '(sem resposta)')}


# ----- Conta Gota no computador (no celular quem entra é o app; aqui é o próprio cérebro) -----

CONTA_GOTA_URL = os.environ.get('GOTA_CONTA_URL') or 'https://getgota.com.br/conta'
CONTA_PC = f'{PASTA}/conta-gota.json'


def aparelho_pc():
    """Id deste computador na Conta Gota (fixo; criado na primeira vez)."""
    arq = f'{PASTA}/aparelho-id'
    try:
        v = open(arq).read().strip()
    except Exception:
        v = ''
    if not re.fullmatch(r'pc-[a-f0-9]{16}', v):
        v = 'pc-' + uuid.uuid4().hex[:16]
        open(arq, 'w').write(v)
    return v


def nome_pc():
    try:
        n = subprocess.run(['hostnamectl', '--pretty'], capture_output=True, text=True, timeout=5).stdout.strip()
    except Exception:
        n = ''
    return (n or os.uname().nodename or 'Computador')[:60]


def _verificador_frase(email, frase):
    """O mesmo verificador do app (Sincronia.verificador): PBKDF2(frase, 'gota-recuperar:'+e-mail) → sha256, em hex.
    A Conta Gota guarda só um hash disso; serve para o "Esqueci a senha" sem e-mail (quem sabe a frase cria senha nova)."""
    k = hashlib.pbkdf2_hmac('sha256', frase.encode(), ('gota-recuperar:' + email.strip().lower()).encode(), 200000, 32)
    return hashlib.sha256(k).hexdigest()


def _conta_post(rota, corpo, token=''):
    h = {'Content-Type': 'application/json', 'User-Agent': 'Gota-Computador/1'}
    if token:
        h['Authorization'] = 'Bearer ' + token
    rq = urllib.request.Request(CONTA_GOTA_URL + rota, data=json.dumps(corpo).encode(), method='POST', headers=h)
    with urllib.request.urlopen(rq, timeout=30) as r:
        return json.loads(r.read())


def conta_gota_entrar(d):
    """Entrar, criar conta (modo 'criar') ou criar senha nova com a frase (modo 'recuperar', o "Esqueci a senha")."""
    modo = d.get('modo') if d.get('modo') in ('criar', 'recuperar') else 'entrar'
    email = str(d.get('email') or '').strip().lower()
    senha, frase = str(d.get('senha') or ''), str(d.get('frase') or '')
    if not email or not senha:
        return {'erro': 'Preencha o e-mail e a ' + ('senha nova.' if modo == 'recuperar' else 'senha da Conta Gota.')}
    if len(frase) < 8:
        return {'erro': 'A frase de segurança tem pelo menos 8 caracteres' + ('.' if modo == 'criar' else ' (é a mesma do app no celular).')}
    if modo != 'entrar' and len(senha) < 8:
        return {'erro': 'A senha precisa de pelo menos 8 caracteres.'}
    if modo == 'criar' and frase == senha:
        return {'erro': 'Use uma frase de segurança diferente da senha da conta.'}
    if REDE is None:
        return {'erro': 'A rede de gotas não está disponível nesta versão.'}
    ap, nome = aparelho_pc(), str(d.get('nome_aparelho') or '').strip()[:60] or nome_pc()
    corpo = {'email': email, 'senha': senha, 'aparelho': ap, 'nome_aparelho': nome}
    if modo == 'recuperar':
        corpo = {'email': email, 'verificador': _verificador_frase(email, frase), 'nova': senha, 'aparelho': ap, 'nome_aparelho': nome}
    try:
        o = _conta_post({'entrar': '/v1/entrar', 'criar': '/v1/criar', 'recuperar': '/v1/recuperar'}[modo], corpo)
    except urllib.error.HTTPError as ex:
        try:
            msg = json.loads(ex.read()).get('erro') or ''
        except Exception:
            msg = ''
        msg = (msg[:1].upper() + msg[1:]) if msg else f'A Conta Gota recusou ({ex.code}).'
        return {'erro': msg if msg.endswith(('.', ')')) else msg + '.'}
    except Exception as ex:
        return {'erro': f'Não consegui falar com a Conta Gota: {erro_amigavel(str(ex))}'}
    try:
        REDE.configurar(CONTA_GOTA_URL, o['token'], o.get('conta', ''), o.get('aparelho') or ap, nome, frase)
        outros = [a for a in REDE.listar() if not a.get('este') and (a.get('na_rede') or a.get('trancado'))]
    except Exception as ex:
        REDE.sair()
        return {'erro': f'Entrei na conta, mas não consegui ligar a rede: {str(ex)[:160]}'}
    if outros and all(a.get('trancado') for a in outros):
        REDE.sair()
        return {'erro': 'Essa frase de segurança não abre as gotas dos seus outros aparelhos. Use a mesma frase do app.'}
    # liga o "Esqueci a senha" desta conta (como o app faz): só com a frase já conferida (conta nova, ou outro aparelho abriu)
    if modo == 'criar' or any(not a.get('trancado') for a in outros):
        try:
            _conta_post('/v1/recuperacao', {'verificador': _verificador_frase(email, frase)}, o['token'])
        except Exception as ex:
            log(f'conta gota: recuperação não ligada: {ex}')
    gravar_json(CONTA_PC, {'email': email}, privado=True)
    log('conta gota: ' + {'entrar': 'entrou', 'criar': 'conta criada', 'recuperar': 'senha nova criada'}[modo] + ' neste computador')
    return {'ok': True, 'email': email, 'aparelhos': len(outros)}


def conta_gota_estado():
    est = REDE.estado() if REDE is not None else {'ligada': False, 'configurada': False}
    return dict(est, email=ler_json(CONTA_PC, {}).get('email', '') if est.get('configurada') else '')


def abrir_no_pc(d):
    """Botões da janela do computador: abre um arquivo da pessoa ou um endereço com o programa padrão."""
    alvo = str(d.get('caminho') or d.get('url') or '').strip()
    if d.get('caminho'):
        alvo = os.path.realpath(os.path.expanduser(alvo))
        if not (alvo.startswith(CASA + os.sep) or alvo.startswith('/tmp/')) or not os.path.exists(alvo):
            return {'erro': 'Arquivo não encontrado.'}
    elif not re.match(r'(https?://|mailto:)', alvo):
        return {'erro': 'Endereço inválido.'}
    if SEM_TELA:
        return {'erro': 'Este servidor não tem tela: baixe o arquivo pelo app ou pela janela de outro aparelho.'}
    subprocess.Popen(['xdg-open', alvo], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, start_new_session=True)
    return {'ok': True}


# ====================== conversa (a mesma para o app, a janela do PC e os outros aparelhos) ======================
# O histórico de cada gota fica também aqui no cérebro (conversas/<gota>.jsonl), para os outros aparelhos da conta
# verem a conversa completa (rede v2). O app do celular continua com o histórico próprio dele.

CONVERSAS = f'{PASTA}/conversas'
LIDAS = f'{PASTA}/conversas-lidas.json'
os.makedirs(CONVERSAS, mode=0o700, exist_ok=True)
_trava_conv = threading.Lock()
CONV_MAX_BYTES = 3 * 1024 * 1024


def _arq_conversa(gid):
    gid = str(gid or '')
    if not re.fullmatch(r'[A-Za-z0-9_-]{1,40}', gid):
        raise ValueError('gota inválida')
    return f'{CONVERSAS}/{gid}.jsonl'


def conversa_add(gid, de, texto, **extra):
    """Guarda uma mensagem no histórico da gota e avisa as janelas (e os aparelhos que assinaram) com o evento "conversa".
    de: 'eu' (a pessoa), 'ela' (a gota) ou 'sistema'. lida=True: quem pediu já está vendo (não conta como não lida)."""
    lida = extra.pop('lida', False)
    m = {'id': uuid.uuid4().hex[:12], 'de': de, 'texto': _mascarar(str(texto or ''))[:20000], 't': round(time.time(), 3)}
    m.update({k: v for k, v in extra.items() if v not in (None, '', [], False)})
    try:
        arq = _arq_conversa(gid)
    except ValueError:
        return m
    with _trava_conv:
        with open(arq, 'a') as f:
            f.write(json.dumps(m, ensure_ascii=False) + '\n')
        os.chmod(arq, 0o600)
        if os.path.getsize(arq) > CONV_MAX_BYTES:   # guarda só o fim (as conversas antigas continuam no app de cada aparelho)
            linhas = open(arq).read().splitlines()[-1500:]
            with open(arq + '.novo', 'w') as f:
                f.write('\n'.join(linhas) + '\n')
            os.replace(arq + '.novo', arq)
        if lida or de == 'eu':
            l = ler_json(LIDAS, {})
            l[gid] = m['t']
            gravar_json(LIDAS, l)
    publicar('conversa', gota=gid, msg=m)
    return m


def conversa_ler(gid, antes=None, limite=30):
    """Mensagens da gota (as mais novas por último). antes: só as de antes desse horário (para ir carregando para cima)."""
    try:
        arq = _arq_conversa(gid)
    except ValueError:
        return [], False
    if not os.path.exists(arq):
        return [], False
    l = []
    for linha in open(arq, errors='ignore'):
        try:
            m = json.loads(linha)
        except Exception:
            continue
        if antes is None or float(m.get('t') or 0) < float(antes):
            l.append(m)
    return l[-limite:], len(l) > limite


def conversa_resumo(gid):
    """Última mensagem e quantas não lidas (para a lista de conversas e os contadores nos avatares)."""
    try:
        arq = _arq_conversa(gid)
    except ValueError:
        return {}
    if not os.path.exists(arq):
        return {'nao_lidas': 0}
    with open(arq, 'rb') as f:
        f.seek(0, 2)
        f.seek(max(0, f.tell() - 65536))
        linhas = f.read().decode(errors='ignore').splitlines()[1:] if f.tell() > 65536 else None
    if linhas is None:
        linhas = open(arq, errors='ignore').read().splitlines()
    msgs = []
    for x in linhas:
        try:
            msgs.append(json.loads(x))
        except Exception:
            pass
    lida = float(ler_json(LIDAS, {}).get(gid) or 0)
    ult = next((m for m in reversed(msgs) if m.get('de') in ('eu', 'ela')), None)
    return {'nao_lidas': sum(1 for m in msgs if m.get('de') == 'ela' and float(m.get('t') or 0) > lida),
            'ultima': {'de': ult['de'], 'texto': curto(ult.get('texto') or '', 90), 't': ult.get('t')} if ult else None}


def conversa_lida(gid):
    with _trava_conv:
        l = ler_json(LIDAS, {})
        l[str(gid)] = time.time()
        gravar_json(LIDAS, l)
    publicar('lida', gota=str(gid))


def conversa_apagar(gid):
    try:
        os.remove(_arq_conversa(gid))
    except Exception:
        pass


# ----- gota reserva: o plano chegou no limite → tenta outra conta/provedor e avisa no chat -----

LIMITE_RE = re.compile(r'usage limit|limit reached|rate.?limit|hit your limit|usage_limit|quota|\b429\b|limite de uso|out of credits|'
                       r'insufficient_quota', re.I)


def nome_conta(g):
    prov = g.get('provedor')
    base = 'Claude' if prov == 'claude' else 'ChatGPT' if prov == 'codex' else CATALOGO.get(prov, {}).get('nome', prov or '?').split(' (')[0]
    c = next((x for x in contas() if x['id'] == g.get('conta')), None)
    if c and c.get('dir'):
        em = info_conta(c).get('email') or ''
        base += f' ({em.split("@")[0]})' if em else ' (conta extra)'
    return base


def reserva_para(g):
    """Outra conta conectada (mesmo provedor primeiro, depois o outro plano). None = não há reserva."""
    if not ler_json(CONFIG, {}).get('reserva', True) or g.get('provedor') not in ('claude', 'codex'):
        return None
    atual = g.get('conta') or f"{g['provedor']}-principal"
    ordem = [g['provedor'], 'codex' if g['provedor'] == 'claude' else 'claude']
    for prov in ordem:
        for c in contas():
            if c['provedor'] != prov or c['id'] == atual:
                continue
            if info_conta(c).get('conectada'):
                return dict(g, provedor=prov, conta='' if not c.get('dir') else c['id'], modelo=g.get('modelo') if prov == g['provedor'] else '')
    return None


def responder_com(g, texto, anexos):
    return (responder_claude(g, texto_com_anexos(texto, anexos)) if g['provedor'] == 'claude'
            else responder_codex(g, texto_com_anexos(texto, anexos)) if g['provedor'] == 'codex'
            else responder_api(g, texto, anexos))


def msg_sem_ia(g, remoto=False):
    """O que a gota responde quando não tem conta de IA (o chat e a "pergunta à parte" usam o mesmo texto)."""
    if g['provedor'] == 'auto':
        msg = ('Para eu conseguir responder, conecte uma conta de IA: toque na engrenagem aqui em cima '
               'e escolha Claude ou ChatGPT. Leva menos de um minuto!')
    elif g['provedor'] in ('claude', 'codex'):
        nome_p = 'do Claude' if g['provedor'] == 'claude' else 'do ChatGPT'
        msg = (f'Esta gota usa a sua conta {nome_p}, que ainda não está conectada: toque na engrenagem '
               'aqui em cima e depois em Conectar.')
    else:
        msg = (f'Esta gota usa o {CATALOGO[g["provedor"]]["nome"].split(" (")[0]}, que precisa de uma chave: '
               'toque na engrenagem e cole a chave em Provedores.')
    if PC:
        msg = (msg.replace('toque na engrenagem aqui em cima e escolha', 'clique em Configurações (a engrenagem embaixo, à esquerda) › Contas de IA e escolha')
               .replace('toque na engrenagem aqui em cima', 'clique em Configurações (a engrenagem embaixo, à esquerda)')
               .replace('toque na engrenagem', 'clique em Configurações').replace('depois em Conectar', 'depois em Contas de IA › Conectar')
               .replace('em Provedores', 'em Contas de IA'))
    if SEM_TELA:   # VPS: não há janela aqui; a conta se conecta pela janela/app de outro aparelho
        msg = (f'Para eu conseguir responder, conecte uma conta de IA neste servidor ({nome_local()}): abra a Gota no '
               'computador › menu de servidores (no topo da lista) › Configurações do servidor › Contas de IA.')
    elif remoto:
        msg += f' (Isso é no aparelho {nome_local()}.)'
    return msg


MAX_MSG_CHAT = 16000   # caracteres de uma mensagem do chat (a janela avisa e não deixa passar de 12.000; o resto é folga para citação/habilidade)


def conversar(d, origem='app'):
    """Uma mensagem para uma gota deste cérebro. d: {gota, texto, anexos, mostrar?, relogio?, bloqueado?}.
    origem: 'app' (o app/janela daqui) ou 'remoto:<aparelho>' (outro aparelho da conta, pela rede v2)."""
    texto = (d.get('texto') or '').strip()
    cortada = len(texto) > MAX_MSG_CHAT
    texto = texto[:MAX_MSG_CHAT]
    anexos = anexos_validos(d.get('anexos'))
    if not texto and not anexos:
        return {'erro': 'mensagem vazia', '_codigo': 400}
    g = gota(d.get('gota', 'gota'))
    gid0 = g['id']
    remoto = origem.startswith('remoto')
    lida = not remoto or bool(d.get('lida'))
    mb = re.fullmatch(BOTOES, texto.strip().lower())
    if not mb and texto.strip().lower() == 'transformar em habilidade':
        mb = re.fullmatch(r'(transformar em habilidade)()', 'transformar em habilidade')
    guardados = []
    if not mb:   # senha/chave digitada no chat: vai para o cofre antes de a IA (ou o histórico) ver
        texto, mostrar_c, guardados = cofre_no_chat(texto, d.get('mostrar'))
        if guardados:
            d = dict(d, mostrar=mostrar_c)
    conversa_add(gid0, 'eu', str(d.get('mostrar') or texto)[:MAX_MSG_CHAT], origem=origem,
                 anexos=[os.path.basename(a)[16:] for a in anexos])
    if cortada:   # nunca corta calado: avisa no chat (e a gota sabe que o fim ficou de fora)
        conversa_add(gid0, 'sistema', f'A mensagem passou de {MAX_MSG_CHAT:,} caracteres; o final ficou de fora.'.replace(',', '.'), origem=origem)
        texto += '\n\n[Nota da Gota: a mensagem era maior e foi cortada aqui; avise a pessoa se faltar alguma parte.]'
    if guardados:
        texto += ('\n\n[Nota da Gota: o que parecia senha/chave nesta mensagem foi guardado no cofre e trocado por '
                  + ', '.join('{{cofre:%s}}' % x['nome'] for x in guardados)
                  + '. Você não vê o valor: para usar, ponha o marcador num comando (cofre ajuda). A pessoa decide se mantém.]')
    if mb:
        r_ = tratar_botao(g, mb.group(1), mb.group(2))
        if isinstance(r_, dict):
            conversa_add(gid0, 'ela', r_.get('resposta') or r_.get('erro') or '', origem=origem, lida=lida)
            return r_
        if r_:   # "Editar": vira um pedido para a gota reescrever
            texto = r_
    if not gota_pronta(g):
        msg = msg_sem_ia(g, remoto)
        msg += cartao_cofre(guardados)
        conversa_add(gid0, 'ela', msg, origem=origem, lida=lida)
        return {'resposta': msg}
    g = efetivo(g)
    if d.get('modelo_conversa') and g['provedor'] in ('claude', 'codex', 'openrouter', 'openai', 'gemini', 'deepseek', 'groq', 'ollama'):
        g = dict(g, modelo=str(d['modelo_conversa'])[:120])   # seletor de modelo da conversa (sem mudar a gota)
    if remoto:
        publicar('trabalho', gota=gid0, origem='remoto', texto='Pensando…')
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
        if remoto:
            texto = (f'[{usuario()} está escrevendo de outro aparelho dele ({origem[7:] or "outro aparelho"}), pela Conta Gota; '
                     f'é a mesma pessoa, converse normalmente. Botões de ação de celular só funcionam se este aparelho for um celular.]\n' + texto)
        esforco = d.get('esforco') if d.get('esforco') is not None else gota(d.get('gota', 'gota')).get('esforco')   # o da conversa ou o guardado na gota
        if esforco in ('rapido', 'profundo'):
            texto = ('[Responda rápido e direto, sem pesquisar a fundo]\n' if esforco == 'rapido'
                     else '[Capriche: pense com calma, confira e aprofunde antes de responder]\n') + texto
        texto = f'[Agora: {agora_texto()}]\n' + texto
        t0 = time.time()
        aviso_reserva = ''
        try:
            try:
                resp = responder_com(g, texto, anexos)
                if g['provedor'] in ('claude', 'codex') and LIMITE_RE.search(resp or '') and len(resp or '') < 300:
                    raise RuntimeError(resp)
            except Parado:
                raise
            except Exception as ex:
                g2 = reserva_para(g) if LIMITE_RE.search(str(ex)) else None
                if not g2:
                    raise
                log(f'reserva {g["id"]}: {g["provedor"]} no limite; usando {g2["provedor"]} {g2.get("conta") or "principal"}')
                aviso_reserva = f'O limite do plano {nome_conta(g)} acabou por agora; respondi usando {nome_conta(g2)}.\n\n'
                publicar('trabalho', gota=gid0, origem='gota', texto=f'Plano no limite: usando {nome_conta(g2)}…')
                resp = responder_com(g2, texto, anexos)
        except Parado:
            log(f'parado {g["id"]} {time.time()-t0:.1f}s')
            conversa_add(gid0, 'ela', RESPOSTA_PARADO, origem=origem, lida=lida)
            return {'resposta': RESPOSTA_PARADO, 'parado': True}
        except Exception as ex:
            if remoto:   # o app local trata o erro sozinho; o remoto precisa ver a mensagem no histórico
                conversa_add(gid0, 'ela', erro_amigavel(str(ex)), origem=origem, lida=lida, erro=True)
            raise
        finally:
            if remoto:
                publicar('pronto', gota=gid0, origem='remoto', texto='')
        resp = aviso_reserva + resp
        log(f'ok {g["id"]} {time.time()-t0:.1f}s')
        resp += cartao_cofre(guardados)   # "Guardar no cofre?" no fim da resposta (os botões aparecem em todos os aparelhos)
        conversa_add(gid0, 'ela', resp, origem=origem, lida=lida)
        return {'resposta': resp}


# ====================== rede v2: este cérebro como servidor de gotas (e cliente dos outros) ======================

_assinantes, _trava_ass = {}, threading.Lock()      # aparelho -> até quando quer receber os eventos daqui
TIPOS_REPASSE = ('trabalho', 'parcial', 'pronto', 'aprovar', 'aprovado', 'mensagem', 'conversa', 'lida', 'topico', 'fluxo', 'msg', 'pergunta',
                 'cofre_pedido', 'cofre_pedido_fim')
_inicio = time.time()


def versao_cerebro():
    try:
        return open(os.path.join(os.path.dirname(os.path.abspath(__file__)), 'VERSAO')).read().strip()
    except Exception:
        return ''


def nome_local():
    c = (REDE.cfg or {}) if REDE is not None else {}
    return c.get('nome_aparelho') or (nome_pc() if PC else 'este celular')


def info_servidor():
    """O que este cérebro conta de si para os outros aparelhos (vai trancado na presença)."""
    c = ler_json(CONFIG, {})
    i = {'plataforma': 'vps' if SEM_TELA else 'linux' if PC else 'android', 'versao': versao_cerebro(),
         'aceita': bool(c.get('servidor', True)), 'desde': int(_inicio)}
    if c.get('cofre_modo_t'):   # onde fica o cofre (vale para a conta: o mais novo vence)
        i.update(cofre_modo=c.get('cofre_modo') or 'cada', cofre_casa=str(c.get('cofre_casa') or ''), cofre_t=float(c['cofre_modo_t']))
    return i


def gotas_v2():
    out = []
    for g in gotas():
        if not g.get('visivel', True):
            continue
        x = {k: g.get(k) for k in ('id', 'nome', 'cor', 'provedor', 'modelo', 'roupa', 'forma', 'papel', 'pasta') if g.get(k)}
        x['esforco'] = g.get('esforco') or ''   # esforço guardado na gota (Normal = ''), igual em todos os aparelhos
        x.update(pronta=gota_pronta(g), ocupada=trava(g['id']).locked(), **conversa_resumo(g['id']))
        out.append(x)
    return out


def assinantes_ativos():
    agora = time.time()
    with _trava_ass:
        for a in [a for a, t in _assinantes.items() if t < agora]:
            del _assinantes[a]
        return list(_assinantes)


def repassar_evento(e):
    """publicar() → eventos ao vivo para os aparelhos que estão olhando este servidor."""
    if REDE is None or e.get('tipo') not in TIPOS_REPASSE:
        return
    para = assinantes_ativos()
    if para:
        x = {k: v for k, v in e.items() if k != 'ev'}
        REDE.enviar_eventos(para, [x])


def _gota_v2(a):
    gid = str(a.get('gota') or '')
    if not any(x['id'] == gid for x in gotas()):
        raise RuntimeError('essa gota não existe neste servidor')
    return gid


def _caminho_permitido(c):
    c = os.path.realpath(os.path.expanduser(str(c or '')))
    ok = (c.startswith(CASA + os.sep) or c.startswith('/tmp/') or c.startswith(RECEBIDOS + os.sep)
          or c.startswith(PASTA_GOTA_SD + os.sep) or (not PC and c.startswith('/sdcard/')))
    pasta_gota = os.path.realpath(PASTA) + os.sep
    if c.startswith(pasta_gota) and not c.startswith(os.path.realpath(RECEBIDOS) + os.sep):
        ok = False   # dados da Gota (chaves, tokens, a frase da rede): nunca saem daqui
    if not ok or not os.path.isfile(c) or '/.' in c.replace(CASA, ''):
        raise RuntimeError('arquivo não encontrado ou fora das pastas permitidas')
    return c


def servir_v2(op, a, m):
    """Uma operação pedida por outro aparelho da conta (já conferido: a mensagem abriu com a frase da conta)."""
    de, de_nome = m.get('de_aparelho', ''), str(m.get('de_nome') or 'outro aparelho')[:60]
    cfg = ler_json(CONFIG, {})
    if op == 'info':
        return {'servidor': dict(info_servidor(), nome=nome_local()), 'gotas': gotas_v2()}
    if not cfg.get('servidor', True) and de:   # de == '': a janela/app deste próprio aparelho
        raise RuntimeError(f'O {nome_local()} não está aceitando conversas de outros aparelhos (Configurações do servidor).')
    if op == 'gotas':
        return {'gotas': gotas_v2()}
    if op == 'historico':
        gid = _gota_v2(a)
        limite = max(1, min(int(a.get('limite') or 30), 60))
        msgs, mais = conversa_ler(gid, a.get('antes'), limite)
        while msgs and len(json.dumps(msgs, ensure_ascii=False)) > 170000:   # cabe numa mensagem da rede
            msgs, mais = msgs[1:], True
        return {'mensagens': msgs, 'mais': mais}
    if op == 'enviar':
        gid = _gota_v2(a)
        caminhos = []
        for x in (a.get('anexos') or [])[:6]:
            if isinstance(x, dict) and x.get('blob'):
                dados = REDE.blob_baixar(x['blob'])
                caminhos.append(salvar_arquivo(str(x.get('nome') or 'anexo'), base64.b64encode(dados).decode()))
        d = {'gota': gid, 'texto': str(a.get('texto') or '')[:MAX_MSG_CHAT + 1], 'anexos': caminhos, 'mostrar': a.get('mostrar'),
             'modelo_conversa': a.get('modelo'), 'esforco': a.get('esforco')}
        if not d['texto'] and not caminhos:
            raise RuntimeError('mensagem vazia')
        _assinar(de, ASSINATURA_PADRAO)

        def rodar():
            try:
                conversar(d, origem='remoto:' + de_nome)
            except Exception as ex:
                log(f'v2 enviar {gid}: {ex}')
        threading.Thread(target=rodar, daemon=True, name='v2-conversa').start()
        return {'aceito': True}
    if op == 'parar':
        return {'ok': parar_gota(_gota_v2(a))}
    if op == 'aprovar':
        ok = responder_aprovacao(str(a.get('id') or ''), str(a.get('resposta') or ''))
        return {'ok': ok, 'motivo': '' if ok else 'já respondida em outro aparelho'}
    if op == 'assinar':
        _assinar(de, float(a.get('ttl') or ASSINATURA_PADRAO))
        with _ev:
            pend = [x['ev'] for x in _aprov.values() if x['resposta'] is None]
        return {'aprovacoes': pend, 'gotas': gotas_v2()}
    if op == 'cancelar':
        with _trava_ass:
            _assinantes.pop(de, None)
        return {'ok': True}
    if op == 'lida':
        conversa_lida(_gota_v2(a))
        return {'ok': True}
    if op == 'nova':
        gid = _gota_v2(a)
        gravar_json(f'{EST}/{gid}.json', {})
        conversa_add(gid, 'sistema', 'Nova conversa', origem='remoto:' + de_nome)
        return {'ok': True}
    if op == 'arquivo':
        c = _caminho_permitido(a.get('caminho'))
        if os.path.getsize(c) > R.ARQUIVO_MAX:
            raise RuntimeError('arquivo grande demais para mandar pela rede (máximo 12 MB)')
        return {'blob': REDE.blob_enviar(open(c, 'rb').read(), dias=1), 'nome': os.path.basename(c), 'tamanho': os.path.getsize(c)}
    if op == 'reiniciar':
        log(f'reiniciando a pedido de {de_nome}')
        threading.Timer(1.5, lambda: os._exit(0)).start()
        return {'ok': True}
    if op == 'config':
        if a.get('nome'):
            servidor_renomear(str(a['nome']))
        if 'aceita' in a:
            c2 = ler_json(CONFIG, {})
            c2['servidor'] = bool(a['aceita'])
            gravar_json(CONFIG, c2)
        return {'servidor': dict(info_servidor(), nome=nome_local())}
    extra = servir_extra(op, a, m)
    if extra is not None:
        return extra
    raise RuntimeError(f'operação desconhecida: {op} (atualize a Gota deste aparelho)')


def salvar_gota(g):
    nome = (g.get('nome') or '').strip()[:30]
    if not nome:
        return {'erro': 'Dê um nome para a gota'}
    if g.get('provedor') not in CATALOGO:
        return {'erro': 'Provedor inválido'}
    lista = gotas()
    atual = next((x for x in lista if x['id'] == g.get('id')), None)
    novo = {'id': atual['id'] if atual else slug(nome), 'nome': nome,
            'cor': g.get('cor') if g.get('cor') in CORES else 'azul', 'provedor': g['provedor'],
            'modelo': (g.get('modelo') or '').strip()[:120], 'persona': (g.get('persona') or '').strip()[:2000],
            'visivel': bool(g.get('visivel', True)),
            'roupa': g.get('roupa') if g.get('roupa') in ROUPAS else 'auto',
            'conta': g.get('conta') if any(c['id'] == g.get('conta') and c['provedor'] == g.get('provedor') for c in contas()) else ''}
    # campos novos (tela nova e pelúcias); gotas antigas sem eles continuam iguais
    for k, lim in (('papel', 30), ('pasta', 30), ('forma', 20), ('esforco', 10)):
        v = str(g.get(k) if g.get(k) is not None else (atual or {}).get(k) or '').strip()[:lim]
        if v:
            novo[k] = v
    if novo.get('forma') and novo['forma'] not in FORMAS:
        novo.pop('forma')
    if atual:
        lista[lista.index(atual)] = novo
    else:
        lista.append(novo)
    gravar_json(GOTAS, lista)
    if REDE is not None:
        REDE.atualizar_presenca()
    log(f'gota salva: {novo["id"]} ({novo["provedor"]} {novo["modelo"]})')
    return {'gota': novo}


FORMAS = ['gota', 'nuvem', 'seixo', 'fantasma', 'agua-viva', 'polvo', 'circulo', 'estrela']


def _extra_contas(a, m):
    return {'contas': [info_conta(c) for c in contas()], 'provedores': provedores()}


def _extra_login(a, m):
    return iniciar_login(a.get('provedor'), conta=str(a.get('conta') or '') or None)


def _extra_manter(a, m):
    return {'avisos': manter_logins(avisar=False)}


def _extra_codigo(a, m):
    return enviar_codigo(str(a.get('id', '')), str(a.get('codigo', '')))


def _extra_status(a, m):
    return status_login(str(a.get('id', '')), esperar=min(int(a.get('esperar') or 0), 15))


def _extra_cancelar(a, m):
    cancelar_login(str(a.get('id', '')))
    return {'ok': True}


def _extra_gotas_todas(a, m):
    return {'gotas': [dict(x, pronta=gota_pronta(x)) for x in gotas()], 'cores': CORES, 'roupas': ROUPAS, 'formas': FORMAS,
            'provedores': provedores()}


def _extra_gota_salvar(a, m):
    return salvar_gota(a.get('gota') or {})


def _extra_modelos(a, m):
    return {'modelos': modelos(str(a.get('provedor', '')))}


def servir_extra(op, a, m):
    """Operações das telas novas (tópicos, biblioteca, uso, fluxos…): preenchidas mais abaixo."""
    f = _SERVIR_EXTRA.get(op)
    return f(a, m) if f else None


_SERVIR_EXTRA = {'contas': _extra_contas, 'contas_login': _extra_login, 'contas_codigo': _extra_codigo,
                 'contas_status': _extra_status, 'contas_cancelar': _extra_cancelar, 'contas_manter': _extra_manter, 'gotas_todas': _extra_gotas_todas,
                 'gota_salvar': _extra_gota_salvar, 'modelos': _extra_modelos}
# ----- ações por mensagem (reagir, fixar, apagar) e "pergunta à parte" -----
# A conversa fica em conversas/<gota>.jsonl; a mudança vale para todos os aparelhos que olham este servidor (evento "msg").

def conversa_mudar(gid, mid, acao, valor=None):
    """reagir: liga/desliga um emoji na mensagem · fixar: valor True/False · apagar: tira a mensagem do histórico."""
    arq = _arq_conversa(gid)
    mid = str(mid or '')
    if acao not in ('reagir', 'fixar', 'apagar') or not mid or not os.path.exists(arq):
        raise RuntimeError('mensagem não encontrada')
    achada = None
    with _trava_conv:
        novas = []
        for x in open(arq, errors='ignore').read().splitlines():
            try:
                m = json.loads(x)
            except Exception:
                novas.append(x)
                continue
            if m.get('id') != mid:
                novas.append(x)
                continue
            achada = m
            if acao == 'apagar':
                continue
            if acao == 'reagir':
                e = str(valor or '').strip()[:16]
                r = [y for y in (m.get('reacoes') or []) if isinstance(y, str)]
                if e in r:
                    r.remove(e)
                elif e:
                    r = (r + [e])[-8:]
                if r:
                    m['reacoes'] = r
                else:
                    m.pop('reacoes', None)
            else:
                if valor:
                    m['fixada'] = True
                else:
                    m.pop('fixada', None)
            novas.append(json.dumps(m, ensure_ascii=False))
        if achada is None:
            raise RuntimeError('mensagem não encontrada (pode já ter sido apagada)')
        with open(arq + '.novo', 'w') as f:
            f.write('\n'.join(novas) + ('\n' if novas else ''))
        os.chmod(arq + '.novo', 0o600)
        os.replace(arq + '.novo', arq)
    apagada = acao == 'apagar'
    publicar('msg', gota=gid, id=mid, msg=None if apagada else achada, apagada=apagada)
    return {'ok': True, 'msg': None if apagada else achada, 'apagada': apagada}


def _extra_msg(a, m):
    return conversa_mudar(_gota_v2(a), a.get('id'), str(a.get('acao') or ''), a.get('valor'))


_perguntas = {}   # id -> {gota, pergunta, estado: trabalhando|pronta|erro, resposta, t}


def _extra_pergunta(a, m):
    """Pergunta à parte: a gota responde numa sessão separada (não entra no chat nem no contexto dele)."""
    gid = _gota_v2(a)
    texto = str(a.get('texto') or '').strip()[:4000]
    if not texto:
        raise RuntimeError('pergunta vazia')
    pid = _id_curto()
    ctx = str(a.get('contexto') or '').strip()[:3000]
    pedido = ('Pergunta rápida, à parte da conversa principal. Responda de forma curta e direta.\n'
              + (f'Trecho da conversa para contexto:\n"""\n{ctx}\n"""\n\n' if ctx else '') + f'Pergunta: {texto}')
    _perguntas[pid] = {'id': pid, 'gota': gid, 'pergunta': texto, 'estado': 'trabalhando', 'resposta': '', 't': time.time()}
    for velho in sorted(_perguntas, key=lambda k: _perguntas[k]['t'])[:-30]:
        _perguntas.pop(velho, None)
    if not gota_pronta(gota(gid)):   # sem conta de IA: o mesmo aviso do chat, como resposta normal (não como erro)
        _perguntas[pid].update(estado='pronta', resposta=msg_sem_ia(gota(gid), bool((m or {}).get('de_aparelho'))))
        return {'id': pid, 'estado': 'pronta'}

    def rodar():
        p = _perguntas.get(pid)
        try:
            r = rodar_sessao(gota(gid), 'parte', pedido, nova=True)
            p.update(estado='pronta', resposta=str(r or '')[:20000])
        except Exception as ex:
            p.update(estado='erro', resposta=str(ex)[:300])
        publicar('pergunta', gota=gid, id=pid, estado=p['estado'])
    threading.Thread(target=rodar, daemon=True, name='pergunta-parte').start()
    return {'id': pid, 'estado': 'trabalhando'}


def _extra_pergunta_estado(a, m):
    p = _perguntas.get(str(a.get('id') or ''))
    if not p:
        raise RuntimeError('essa pergunta não existe mais')
    return dict(p)


def _extra_habilidades(a, m):
    if globals().get('HAB') is not None:
        try:
            g = gota(str(a.get('gota') or 'gota')) if a.get('gota') else None
            return {'habilidades': HAB.para_uma_vez(ferramentas=not g or g.get('provedor') in ('claude', 'codex', 'auto'))
                    or [{k: h[k] for k in ('id', 'nome', 'descricao', 'texto')} for h in HABILIDADES]}
        except Exception as ex:
            log(f'habilidades: {ex}')
    return {'habilidades': [{k: h[k] for k in ('id', 'nome', 'descricao', 'texto')} for h in HABILIDADES]}


_SERVIR_EXTRA.update({'msg': _extra_msg, 'pergunta': _extra_pergunta, 'pergunta_estado': _extra_pergunta_estado,
                      'habilidades': _extra_habilidades})


# ====================== telas novas: tópicos, biblioteca, uso, fluxos, CRM, e-mail e loja ======================
# Tudo pelo /servidores/op (servir_extra): funciona igual neste cérebro ("local") e nos outros servidores da conta.

TOPICOS = f'{PASTA}/topicos.json'
USO_DIARIO = f'{PASTA}/uso-diario.json'
FLUXOS = f'{PASTA}/fluxos.json'
FLUXOS_EXEC = f'{PASTA}/fluxos-execucoes.json'
CRM = f'{PASTA}/crm.json'
EMAIL_TAGS = f'{PASTA}/email-etiquetas.json'
_trava_telas = threading.Lock()
_vagas_topicos = threading.Semaphore(2)   # no máximo 2 tópicos trabalhando ao mesmo tempo; os outros ficam "em espera"


def _id_curto():
    return uuid.uuid4().hex[:8]


def rodar_sessao(g0, sessao, pedido, nova=False):
    """Roda um pedido numa sessão separada da gota (tópico, fluxo), sem misturar com o chat dela. Devolve o texto."""
    if not gota_pronta(g0):
        raise AvisoGota(SEM_CONTA_IA)
    g = dict(efetivo(g0), _sessao=f'{g0["id"]}~{sessao}')
    if nova:
        gravar_json(f'{EST}/{_sk(g)}.json', {})
    with trava(_sk(g)):
        try:
            return responder_com(g, pedido, [])
        except Parado:
            raise
        except Exception as ex:
            g2 = reserva_para(g) if LIMITE_RE.search(str(ex)) else None
            if not g2:
                raise
            return responder_com(dict(g2, _sessao=g['_sessao']), pedido, [])


# ----- uso: mensagens e tokens por dia e por provedor (custo quando o provedor informa) -----

def registrar_uso(prov, gid, tin, tout, custo):
    try:
        dia = time.strftime('%Y-%m-%d')
        with _trava_telas:
            u = ler_json(USO_DIARIO, {})
            d = u.setdefault(dia, {})
            p = d.setdefault(str(prov), {'msgs': 0, 'tin': 0, 'tout': 0, 'custo': 0.0})
            p['msgs'] += 1; p['tin'] += int(tin or 0); p['tout'] += int(tout or 0); p['custo'] = round(p['custo'] + float(custo or 0), 5)
            gs = d.setdefault('_gotas', {})
            base = str(gid).split('~')[0]
            gs[base] = gs.get(base, 0) + 1
            for velho in sorted(u)[:-90]:
                u.pop(velho, None)
            gravar_json(USO_DIARIO, u)
    except Exception as ex:
        log(f'uso diário: {ex}')


def _extra_uso(a, m):
    if a.get('so_planos'):   # os limites dos planos vêm dos provedores (pode demorar): a tela pede separado
        return {'planos': uso().get('contas', [])}
    u = ler_json(USO_DIARIO, {})
    dias, totais, por_gota = [], {}, {}
    for k in range(29, -1, -1):
        dia = time.strftime('%Y-%m-%d', time.localtime(time.time() - k * 86400))
        d = u.get(dia, {})
        item = {'dia': dia, 'msgs': 0, 'tokens': 0, 'custo': 0.0, 'por': {}}
        for prov, v in d.items():
            if prov == '_gotas':
                for gid, n in v.items():
                    por_gota[gid] = por_gota.get(gid, 0) + n
                continue
            item['msgs'] += v['msgs']; item['tokens'] += v['tin'] + v['tout']; item['custo'] += v['custo']
            item['por'][prov] = v['msgs']
            t = totais.setdefault(prov, {'provedor': prov, 'nome': CATALOGO.get(prov, {}).get('nome', prov), 'msgs': 0, 'tin': 0, 'tout': 0, 'custo': 0.0})
            t['msgs'] += v['msgs']; t['tin'] += v['tin']; t['tout'] += v['tout']; t['custo'] = round(t['custo'] + v['custo'], 4)
        item['custo'] = round(item['custo'], 4)
        dias.append(item)
    planos = []
    if not a.get('sem_planos'):
        try:
            planos = uso().get('contas', [])
        except Exception as ex:
            log(f'uso planos: {ex}')
    nomes = {g['id']: g['nome'] for g in gotas()}
    lista_g = [{'id': k, 'nome': nomes[k], 'msgs': v} for k, v in por_gota.items() if k in nomes]
    apagadas = sum(v for k, v in por_gota.items() if k not in nomes)   # gota que não existe mais: sem o id cru
    if apagadas:
        lista_g.append({'id': '', 'nome': 'Gota apagada' if len(por_gota) - len(lista_g) == 1 else 'Gotas apagadas', 'msgs': apagadas, 'apagada': True})
    return {'dias': dias, 'provedores': sorted(totais.values(), key=lambda x: -x['msgs']), 'planos': planos,
            'gotas': sorted(lista_g, key=lambda x: -x['msgs'])}


# ----- tópicos: "delegue e volte para uma resposta" (tarefas em paralelo, cada uma numa sessão própria) -----

def _topicos():
    return ler_json(TOPICOS, [])


def _topico_mudar(tid, **k):
    with _trava_telas:
        l = _topicos()
        t = next((x for x in l if x['id'] == tid), None)
        if not t:
            return None
        msg = k.pop('msg', None)
        if msg:
            t.setdefault('mensagens', []).append(dict(msg, t=round(time.time(), 3)))
            t['mensagens'] = t['mensagens'][-60:]
        t.update(k)
        t['atualizado'] = time.time()
        gravar_json(TOPICOS, l[-200:])
    publicar('topico', id=tid, estado=t.get('estado'), titulo=t.get('titulo'), gota=t.get('gota'))
    return t


def _precisa_de_voce(resp):
    fim = semmarcas_txt(resp)[-260:]
    return bool(re.search(r'\[\[op[çc][õo]es:', resp or '', re.I)) or fim.rstrip().endswith('?')


def semmarcas_txt(s):
    return re.sub(r'\[\[(gota|op[çc][õo]es):.*?\]\]', '', str(s or ''), flags=re.S | re.I).strip()


def _rodar_topico(tid, texto):
    t = _topico_mudar(tid, estado='espera')
    if not t:
        return
    with _vagas_topicos:
        atual = next((x for x in _topicos() if x['id'] == tid), None)
        if not atual or atual.get('estado') != 'espera':   # parado, concluído ou apagado enquanto esperava a vez
            return
        t = _topico_mudar(tid, estado='trabalhando')
        if not t:
            return
        g0 = gota(t['gota'])
        primeira = len([x for x in t.get('mensagens', []) if x.get('de') == 'ela']) == 0
        pedido = f'[Agora: {agora_texto()}]\n'
        if primeira:
            pedido += ('[Tópico delegado pela pessoa: ela vai voltar depois para ler. Trabalhe sozinha até ter uma resposta '
                       'completa e organizada. Se precisar de uma decisão dela, termine com UMA pergunta objetiva. Não envie, '
                       'pague nem apague nada sem ela confirmar.]\n')
        pedido += texto
        try:
            resp = rodar_sessao(g0, 't' + tid, pedido)
            _topico_mudar(tid, estado='precisa' if _precisa_de_voce(resp) else 'pronto', msg={'de': 'ela', 'texto': resp}, lido=False)
            if PC and not SEM_TELA and time.time() - _ultimo_poll[0] > 60:
                try:
                    subprocess.Popen(['notify-send', '-a', 'Gota', 'Tópico: ' + t['titulo'], curto(semmarcas_txt(resp), 180)],
                                     stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
                except Exception:
                    pass
        except Parado:
            _topico_mudar(tid, estado='pronto', msg={'de': 'sistema', 'texto': 'Parado.'})
        except Exception as ex:
            if not isinstance(ex, AvisoGota):
                log(f'tópico {tid}: {ex}')
            texto = erro_amigavel(ex) if isinstance(ex, AvisoGota) else 'Não consegui terminar. ' + erro_amigavel(ex)
            _topico_mudar(tid, estado='erro', msg={'de': 'ela', 'texto': texto, 'erro': True})


def _extra_topicos(a, m):
    nomes = {g['id']: g for g in gotas()}
    l = sorted(_topicos(), key=lambda x: -x.get('atualizado', 0))
    if not a.get('completo'):
        l = [dict({k: v for k, v in t.items() if k != 'mensagens'}, ultima=curto(semmarcas_txt(((t.get('mensagens') or [{}])[-1]).get('texto', '')), 140),
                  n=len(t.get('mensagens') or [])) for t in l]
    for t in l:
        g = nomes.get(t.get('gota')) or {}
        t['gota_nome'], t['cor'], t['forma'] = g.get('nome', t.get('gota')), g.get('cor', 'azul'), g.get('forma', '')
    return {'topicos': l}


def _extra_topico(a, m):
    t = next((x for x in _topicos() if x['id'] == str(a.get('id'))), None)
    if not t:
        raise RuntimeError('tópico não encontrado')
    if not t.get('lido'):
        _topico_mudar(t['id'], lido=True)
    # pela rede a resposta tem limite de tamanho: as mensagens mais novas primeiro, cortando as antigas e longas
    msgs, total = [], 0
    for x in reversed(t.get('mensagens') or []):
        x = dict(x, texto=str(x.get('texto') or '')[:30000])
        total += len(x['texto'])
        if msgs and total > 120000:
            msgs.append({'de': 'sistema', 'texto': 'mensagens antigas ocultas', 't': x.get('t')})
            break
        msgs.append(x)
    return {'topico': dict(t, mensagens=msgs[::-1])}


def _extra_topico_criar(a, m):
    texto = str(a.get('texto') or '').strip()[:4000]
    if not texto:
        raise RuntimeError('escreva o que a gota deve fazer')
    g = gota(str(a.get('gota') or 'gota'))
    tid = _id_curto()
    titulo = str(a.get('titulo') or '').strip()[:80] or curto(texto.split('\n')[0], 60)
    t = {'id': tid, 'titulo': titulo, 'gota': g['id'], 'estado': 'espera', 'criado': time.time(), 'atualizado': time.time(),
         'lido': True, 'de': m.get('de_nome') or 'este aparelho', 'mensagens': [{'de': 'eu', 'texto': texto, 't': round(time.time(), 3)}]}
    with _trava_telas:
        l = _topicos()
        l.append(t)
        gravar_json(TOPICOS, l[-200:])
    threading.Thread(target=_rodar_topico, args=(tid, texto), daemon=True).start()
    return {'topico': t}


def _extra_topico_responder(a, m):
    tid, texto = str(a.get('id') or ''), str(a.get('texto') or '').strip()[:4000]
    t = next((x for x in _topicos() if x['id'] == tid), None)
    if not t or not texto:
        raise RuntimeError('tópico não encontrado ou mensagem vazia')
    if t.get('estado') in ('trabalhando', 'espera'):
        raise RuntimeError('a gota ainda está trabalhando neste tópico')
    _topico_mudar(tid, msg={'de': 'eu', 'texto': texto}, lido=True)
    threading.Thread(target=_rodar_topico, args=(tid, texto), daemon=True).start()
    return {'ok': True}


def _extra_topico_parar(a, m):
    t = next((x for x in _topicos() if x['id'] == str(a.get('id'))), None)
    if t:
        if not parar_gota(f'{t["gota"]}~t{t["id"]}') and t.get('estado') in ('espera', 'trabalhando'):
            _topico_mudar(t['id'], estado='pronto', msg={'de': 'sistema', 'texto': 'Parado.'})   # na fila ou sem processo
    return {'ok': True}


def limpar_interrompidos():
    """Na partida: tópicos e execuções de fluxo que estavam rodando quando o cérebro parou não ficam presos."""
    with _trava_telas:
        l, mudou = _topicos(), False
        for t in l:
            if t.get('estado') in ('trabalhando', 'espera'):
                t['estado'] = 'erro'
                t.setdefault('mensagens', []).append({'de': 'sistema', 'texto': 'Interrompido (o cérebro reiniciou). Responda para tentar de novo.', 't': time.time()})
                mudou = True
        if mudou:
            gravar_json(TOPICOS, l)
        ex, mudou = ler_json(FLUXOS_EXEC, []), False
        for x in ex:
            if x.get('estado') in ('rodando', 'esperando'):
                x['estado'], x['fim'], mudou = 'erro', x.get('fim') or time.time(), True
                for e in x.get('etapas') or []:
                    if e.get('estado') in ('rodando', 'esperando'):
                        e.update(estado='erro', saida='Interrompido: o cérebro reiniciou.')
                        e.pop('aprovacao', None)
        if mudou:
            gravar_json(FLUXOS_EXEC, ex)


def _extra_topico_apagar(a, m):
    tid = str(a.get('id') or '')
    with _trava_telas:
        l = _topicos()
        t = next((x for x in l if x['id'] == tid), None)
        gravar_json(TOPICOS, [x for x in l if x['id'] != tid])
    if t:
        parar_gota(f'{t["gota"]}~t{tid}')
        try: os.remove(f'{EST}/{t["gota"]}~t{tid}.json')
        except Exception: pass
    return {'ok': True}


def _extra_topico_concluir(a, m):
    return {'topico': _topico_mudar(str(a.get('id') or ''), estado='concluido', lido=True)}


# ----- biblioteca: os arquivos que as gotas criaram (pasta Gota, recebidos e os citados nas conversas) -----

TIPOS_ARQ = {'imagem': ('png', 'jpg', 'jpeg', 'gif', 'webp', 'svg', 'bmp', 'heic'),
             'documento': ('pdf', 'doc', 'docx', 'odt', 'txt', 'md', 'rtf', 'html', 'pptx', 'odp', 'epub'),
             'planilha': ('xls', 'xlsx', 'ods', 'csv', 'tsv', 'json'),
             'audio': ('mp3', 'wav', 'ogg', 'm4a', 'opus', 'flac', 'aac'),
             'video': ('mp4', 'webm', 'mkv', 'mov', 'avi'),
             'codigo': ('py', 'js', 'ts', 'sh', 'java', 'kt', 'c', 'cpp', 'go', 'rs', 'css', 'sql', 'zip', 'tar', 'gz')}
_EXT_TIPO = {e: t for t, es in TIPOS_ARQ.items() for e in es}
_RE_CAMINHO = re.compile(r'(?:(?<=\s)|(?<=^)|(?<=[`"\'(\[]))((?:~|/)[^\s`"\'<>|*?\[\]()]{2,300}\.(?:' + '|'.join(sorted(_EXT_TIPO)) + r'))\b', re.M)


def _arquivo_info(c, origem, t_msg=None):
    try:
        st = os.stat(c)
    except OSError:
        return None
    ext = c.rsplit('.', 1)[-1].lower() if '.' in os.path.basename(c) else ''
    return {'caminho': c, 'nome': os.path.basename(c), 'tipo': _EXT_TIPO.get(ext, 'outro'), 'ext': ext, 'tamanho': st.st_size,
            't': t_msg or st.st_mtime, 'origem': origem}


ARQ_FLUXOS = f'{PASTA}/arquivos-fluxos.json'   # {caminho: {fluxo, fluxo_nome, gota, t}}: quem criou cada arquivo dos fluxos
_trava_arq_fluxos = threading.Lock()
_RE_SAIDA_FLUXO = re.compile(r'(?:Salvo em |Imagem: )(/[^\n]+?\.(?:md|txt|png))(?=\s|$)')


def _anotar_arquivo_fluxo(cam, f, gid):
    """Guarda que este arquivo saiu deste fluxo (a Biblioteca mostra "Por fluxo")."""
    if not cam:
        return
    try:
        with _trava_arq_fluxos:
            d = ler_json(ARQ_FLUXOS, {})
            d[cam] = {'fluxo': f.get('id', ''), 'fluxo_nome': f.get('nome', ''), 'gota': gid or '', 't': time.time()}
            if len(d) > 800:   # só os mais novos
                d = dict(sorted(d.items(), key=lambda kv: -float(kv[1].get('t') or 0))[:600])
            gravar_json(ARQ_FLUXOS, d)
    except Exception as ex:
        log(f'biblioteca: anotar arquivo do fluxo: {ex}')


def _origem_fluxos():
    """Caminho -> fluxo: o índice novo e, para arquivos de antes dele, as saídas gravadas no histórico das execuções."""
    d = {}
    gota_fluxo = {f['id']: f.get('gota') or 'gota' for f in _fluxos()}
    for ex in ler_json(FLUXOS_EXEC, []):
        for e in ex.get('etapas') or []:
            for c in _RE_SAIDA_FLUXO.findall(str(e.get('saida') or '')):
                d[c.strip()] = {'fluxo': ex.get('fluxo', ''), 'fluxo_nome': ex.get('nome', ''), 'gota': gota_fluxo.get(ex.get('fluxo'), '')}
    d.update(ler_json(ARQ_FLUXOS, {}))
    nomes = {f['id']: f['nome'] for f in _fluxos()}
    for x in d.values():   # nome atual do fluxo (se foi renomeado)
        x['fluxo_nome'] = nomes.get(x.get('fluxo'), x.get('fluxo_nome') or '')
    return d


def _extra_biblioteca(a, m):
    """Arquivos das gotas. Filtros: tipo, busca e escopo ('', 'recentes', 'sem_gota', 'gota:<id>', 'fluxo:<id>').
    Devolve também as contagens da navegação lateral (por gota, por fluxo, recentes e sem gota)."""
    achados = {}
    # 1) citados pelas gotas nas conversas (o caminho do arquivo aparece na resposta)
    nomes = {g['id']: g['nome'] for g in gotas()}
    try:
        arqs = [x for x in os.listdir(CONVERSAS) if x.endswith('.jsonl')]
    except OSError:
        arqs = []
    for arq in arqs:
        gid = arq[:-6]
        try:
            with open(f'{CONVERSAS}/{arq}', 'rb') as f:
                f.seek(0, 2); f.seek(max(0, f.tell() - 600000))
                linhas = f.read().decode(errors='ignore').splitlines()
        except OSError:
            continue
        for linha in linhas:
            if '"ela"' not in linha or '/' not in linha:
                continue
            try:
                msg = json.loads(linha)
            except Exception:
                continue
            for c in _RE_CAMINHO.findall(msg.get('texto') or ''):
                try:
                    c = _caminho_permitido(c)
                except Exception:
                    continue
                inf = _arquivo_info(c, nomes.get(gid, gid), msg.get('t'))
                if inf:
                    inf['gota'] = gid
                    achados[c] = inf
    # 2) pastas da Gota (documentos/Gota, inclusive Fluxos) e arquivos recebidos
    for base, origem in ((PASTA_GOTA_SD, 'Pasta Gota'), (RECEBIDOS, 'Recebidos')):
        for raiz, subs, fs in os.walk(base):
            if raiz[len(base):].count(os.sep) > 3:
                subs[:] = []
                continue
            subs[:] = [s for s in subs if not s.startswith('.')]
            for f in fs:
                c = os.path.join(raiz, f)
                if f.startswith('.') or c in achados:
                    continue
                inf = _arquivo_info(c, 'Fluxos' if '/Fluxos/' in c else origem)
                if inf:
                    achados[c] = inf
            if len(achados) > 1500:
                break
    # 3) de qual fluxo saiu cada arquivo (e a gota do fluxo, quando ninguém citou o arquivo numa conversa)
    try:
        orig = _origem_fluxos()
    except Exception:
        orig = {}
    for c, inf in achados.items():
        o = orig.get(c)
        if o:
            inf['fluxo'], inf['fluxo_nome'] = o.get('fluxo', ''), o.get('fluxo_nome', '')
            if not inf.get('gota') and o.get('gota'):
                inf['gota'] = o['gota']
        elif '/Fluxos/' in c:
            inf['fluxo'], inf['fluxo_nome'] = '?', ''
    l = sorted(achados.values(), key=lambda x: -float(x['t'] or 0))
    # contagens da navegação lateral (sobre tudo)
    recente = time.time() - 7 * 86400
    por_gota, por_fluxo = {}, {}
    for x in l:
        if x.get('gota'):
            por_gota[x['gota']] = por_gota.get(x['gota'], 0) + 1
        if x.get('fluxo'):
            fx = por_fluxo.setdefault(x['fluxo'], {'id': x['fluxo'], 'nome': x.get('fluxo_nome') or '', 'n': 0})
            fx['n'] += 1
    nav = {'total': len(l), 'recentes': sum(1 for x in l if float(x['t'] or 0) >= recente),
           'sem_gota': sum(1 for x in l if not x.get('gota')), 'por_gota': por_gota,
           'por_fluxo': sorted(por_fluxo.values(), key=lambda x: (x['id'] == '?', -x['n']))}
    esc = str(a.get('escopo') or '')
    if esc == 'recentes':
        l = [x for x in l if float(x['t'] or 0) >= recente]
    elif esc == 'sem_gota':
        l = [x for x in l if not x.get('gota')]
    elif esc.startswith('gota:'):
        l = [x for x in l if x.get('gota') == esc[5:]]
    elif esc.startswith('fluxo:'):
        l = [x for x in l if x.get('fluxo') == esc[6:]]
    tipo, q = str(a.get('tipo') or ''), str(a.get('busca') or '').strip().lower()
    contagem = {}
    for x in l:
        contagem[x['tipo']] = contagem.get(x['tipo'], 0) + 1
    total_escopo = len(l)
    if tipo:
        l = [x for x in l if x['tipo'] == tipo]
    if q:
        l = [x for x in l if q in x['nome'].lower() or q in str(x.get('origem', '')).lower() or q in str(x.get('fluxo_nome', '')).lower()]
    return {'arquivos': l[:400], 'contagem': contagem, 'total': total_escopo, 'nav': nav}


def _extra_miniatura(a, m):
    c = _caminho_permitido(a.get('caminho'))
    limite = 150_000 if m.get('de_aparelho') else 1_500_000   # pela rede a mensagem tem limite de tamanho
    if _EXT_TIPO.get(c.rsplit('.', 1)[-1].lower()) != 'imagem' or os.path.getsize(c) > limite:
        return {'erro': 'sem miniatura'}
    ext = c.rsplit('.', 1)[-1].lower()
    mime = {'jpg': 'jpeg', 'svg': 'svg+xml'}.get(ext, ext)
    return {'dados': f'data:image/{mime};base64,' + base64.b64encode(open(c, 'rb').read()).decode()}


def _extra_biblioteca_arquivo(a, m):
    """Biblioteca num servidor sem tela ou pela web: o conteúdo do arquivo, para a prévia e o "Baixar" do navegador.
    Pela rede a mensagem tem limite: arquivo grande volta só com 'grande' (aí a web baixa pelo /servidores/arquivo)."""
    import mimetypes
    c = _caminho_permitido(a.get('caminho'))
    tam = os.path.getsize(c)
    mime = mimetypes.guess_type(c)[0] or ('text/markdown' if c.lower().endswith('.md') else 'application/octet-stream')
    r = {'nome': os.path.basename(c), 'tamanho': tam, 'mime': mime}
    limite = int(a.get('limite') or 0) or (120_000 if m.get('de_aparelho') else 40_000_000)
    if tam > min(limite, 120_000 if m.get('de_aparelho') else 40_000_000):
        return dict(r, grande=True)
    with open(c, 'rb') as f:
        return dict(r, dados=base64.b64encode(f.read()).decode())


_SERVIR_EXTRA['biblioteca_arquivo'] = _extra_biblioteca_arquivo


def _arquivo_da_biblioteca(c):
    """Apagar e renomear pela Biblioteca: só arquivos das pastas da Biblioteca (pasta Gota e Recebidos), nunca o
    'token' nem arquivos ocultos, e nada fora delas (um arquivo citado numa conversa em outra pasta só abre/baixa)."""
    c = _caminho_permitido(c)
    raizes = [os.path.realpath(x) + os.sep for x in (PASTA_GOTA_SD, RECEBIDOS)]
    nome = os.path.basename(c)
    if not any(c.startswith(r) for r in raizes):
        raise RuntimeError('Só dá para mudar arquivos da pasta Gota ou dos Recebidos. Este fica em outra pasta do servidor.')
    if nome == 'token' or nome.startswith('.') or os.path.islink(c):
        raise RuntimeError('Esse arquivo não pode ser mudado pela Biblioteca.')
    return c


def _extra_biblioteca_apagar(a, m):
    c = _arquivo_da_biblioteca(a.get('caminho'))
    os.remove(c)
    log(f'biblioteca: apagado {c} (por {m.get("de_nome") or "este aparelho"})')
    return {'ok': True}


def _extra_biblioteca_renomear(a, m):
    c = _arquivo_da_biblioteca(a.get('caminho'))
    novo = ' '.join(str(a.get('nome') or '').split())
    if not novo or novo in ('.', '..') or '/' in novo or '\\' in novo or novo.startswith('.') or len(novo) > 120 or '\x00' in novo:
        raise RuntimeError('Escolha um nome sem barras e que não comece com ponto.')
    if novo == 'token':
        raise RuntimeError('Esse nome não pode ser usado.')
    if '.' not in novo and '.' in os.path.basename(c):   # sem extensão: mantém a do arquivo
        novo += '.' + os.path.basename(c).rsplit('.', 1)[1]
    dest = os.path.join(os.path.dirname(c), novo)
    if os.path.exists(dest):
        raise RuntimeError('Já existe um arquivo com esse nome nessa pasta.')
    os.rename(c, dest)
    try:   # o arquivo continua marcado com o fluxo de onde saiu
        with _trava_arq_fluxos:
            d = ler_json(ARQ_FLUXOS, {})
            if c in d:
                d[dest] = d.pop(c)
                gravar_json(ARQ_FLUXOS, d)
    except Exception as ex:
        log(f'biblioteca: renomear no índice dos fluxos: {ex}')
    return {'ok': True, 'caminho': dest, 'nome': novo}


_SERVIR_EXTRA['biblioteca_apagar'] = _extra_biblioteca_apagar


def _extra_gota_esforco(a, m):
    """Esforço da gota (Normal, Rápido ou Profundo), escolhido no topo da conversa: fica guardado na gota."""
    esf = str(a.get('esforco') or '')
    if esf not in ('', 'rapido', 'profundo'):
        raise RuntimeError('Esforço inválido.')
    with _trava_gotas_esforco:
        lista = gotas()
        g = next((x for x in lista if x['id'] == str(a.get('gota') or '')), None)
        if not g:
            raise RuntimeError('Gota não encontrada.')
        if esf:
            g['esforco'] = esf
        else:
            g.pop('esforco', None)
        gravar_json(GOTAS, lista)
    return {'ok': True, 'esforco': esf}


_trava_gotas_esforco = threading.Lock()
_SERVIR_EXTRA['gota_esforco'] = _extra_gota_esforco
_SERVIR_EXTRA['biblioteca_renomear'] = _extra_biblioteca_renomear


# ----- fluxos: rotinas visuais em grafo (nós ligados por setas), gatilho por horário, intervalo, dia do mês ou manual -----
# Um fluxo tem 'nos' [{id, tipo, x, y, ...campos}] e 'arestas' [{de, para}]; o nó 'gatilho' é a entrada (a configuração
# do horário fica em f['gatilho']). 'etapas' continua gravado (os nós em ordem) para os aparelhos antigos.

TIPOS_NO = ('gatilho', 'texto', 'gota', 'web', 'imagem', 'esperar', 'condicao', 'aprovacao', 'avisar', 'arquivo')
TIPOS_ETAPA = TIPOS_NO[1:]
NOMES_NO = {'gatilho': 'Gatilho', 'texto': 'Texto', 'gota': 'Gota', 'web': 'Ler página', 'imagem': 'Criar imagem', 'esperar': 'Esperar',
            'condicao': 'Condição', 'aprovacao': 'Aprovação', 'avisar': 'Avisar no chat', 'arquivo': 'Salvar arquivo'}
CAMPOS_NO = (('gota', 40), ('pedido', 4000), ('texto', 300), ('url', 500), ('contem', 200), ('nao_contem', 200), ('titulo', 80), ('arquivo', 80))
MAX_NOS, MAX_ARESTAS = 40, 80
_SEG_MINUTO = 60   # nó "Esperar" (os testes encurtam)


def _num(v, padrao=0.0):
    try:
        v = float(v)
    except (TypeError, ValueError):
        return padrao
    return padrao if v != v else v   # NaN


def _no_limpo(n):
    t = n.get('tipo')
    if t not in TIPOS_NO:
        return None
    nid = 'gatilho' if t == 'gatilho' else str(n.get('id') or '')
    if not re.fullmatch(r'[A-Za-z0-9_-]{1,16}', nid) or (nid == 'gatilho' and t != 'gatilho'):
        return None
    n2 = {'id': nid, 'tipo': t, 'x': round(max(-20000.0, min(_num(n.get('x')), 20000.0)), 1),
          'y': round(max(-20000.0, min(_num(n.get('y')), 20000.0)), 1)}
    if t == 'gatilho':
        return n2
    for k, lim in CAMPOS_NO:
        v = n.get(k)
        if v not in (None, '') and isinstance(v, (str, int, float)) and not isinstance(v, bool):
            n2[k] = str(v)[:4000 if (k == 'texto' and t == 'texto') else lim]
    if t == 'esperar':
        n2['minutos'] = int(max(1, min(_num(n.get('minutos'), 5), 1440)))
    if t == 'arquivo':
        n2['formato'] = 'txt' if n.get('formato') == 'txt' else 'md'
    return n2


def _alcanca(filhos, de, ate):
    """Há caminho de 'de' até 'ate'? (para recusar setas que fariam um ciclo)"""
    vistos, pilha = set(), [de]
    while pilha:
        x = pilha.pop()
        if x == ate:
            return True
        if x not in vistos:
            vistos.add(x)
            pilha.extend(filhos.get(x, ()))
    return False


def _ordem_topologica(nos, arestas):
    """Ordem de execução: cada nó depois dos pais; empates pela posição (esquerda→direita, cima→baixo)."""
    pos = {n['id']: (n['id'] != 'gatilho', n.get('x', 0), n.get('y', 0)) for n in nos}
    grau, filhos = {i: 0 for i in pos}, {i: [] for i in pos}
    for a in arestas:
        grau[a['para']] += 1
        filhos[a['de']].append(a['para'])
    prontos, ordem = [i for i in pos if not grau[i]], []
    while prontos:
        prontos.sort(key=lambda i: pos[i])
        i = prontos.pop(0)
        ordem.append(i)
        for j in filhos[i]:
            grau[j] -= 1
            if not grau[j]:
                prontos.append(j)
    return ordem


def _grafo_de_etapas(etapas, modelo=''):
    """Fluxo antigo (só 'etapas'): vira uma corrente gatilho → etapa 1 → etapa 2…
    Se veio de um modelo conhecido com as mesmas etapas (ex.: criado pelo celular), usa o desenho do modelo."""
    m = next((x for x in MODELOS_FLUXO if x['modelo'] == modelo), None) if modelo else None
    if m and [e.get('tipo') for e in etapas] == [e['tipo'] for e in m['etapas']]:
        pos = {n['id']: n for n in m['nos']}
        nos = [dict(pos['gatilho'])] + [dict(e, id=me['no'], x=pos[me['no']]['x'], y=pos[me['no']]['y']) for e, me in zip(etapas, m['etapas'])]
        return nos, [dict(a) for a in m['arestas']]
    nos = [{'id': 'gatilho', 'tipo': 'gatilho', 'x': 0, 'y': 0}]
    arestas = []
    for i, e in enumerate(etapas[:MAX_NOS - 1]):
        nos.append(dict(e, id=f'n{i + 1}', x=(i + 1) * 340, y=0))
        arestas.append({'de': nos[-2]['id'], 'para': nos[-1]['id']})
    return nos, arestas


def _limpar_grafo(nos_in, arestas_in):
    nos, ids, gat = [], set(), None
    for n in (nos_in or [])[:MAX_NOS * 3]:
        n2 = _no_limpo(n) if isinstance(n, dict) else None
        if not n2 or n2['id'] in ids:
            continue
        if n2['tipo'] == 'gatilho':
            gat = n2
        elif len(nos) < MAX_NOS - 1:
            nos.append(n2)
        else:
            continue
        ids.add(n2['id'])
    if not gat:   # o gatilho sempre existe: à esquerda do nó mais à esquerda
        gat = {'id': 'gatilho', 'tipo': 'gatilho', 'x': min([n['x'] for n in nos] or [340]) - 340, 'y': nos[0]['y'] if nos else 0}
        ids.add('gatilho')
    nos = [gat] + nos
    arestas, filhos, vistos = [], {}, set()
    for a in (arestas_in or [])[:MAX_ARESTAS * 3]:
        if not isinstance(a, dict) or len(arestas) >= MAX_ARESTAS:
            continue
        de, para = str(a.get('de') or ''), str(a.get('para') or '')
        if de not in ids or para not in ids or de == para or para == 'gatilho' or (de, para) in vistos or _alcanca(filhos, para, de):
            continue
        vistos.add((de, para))
        filhos.setdefault(de, []).append(para)
        arestas.append({'de': de, 'para': para})
    return nos, arestas


def _etapas_do_grafo(nos, arestas):
    por_id = {n['id']: n for n in nos}
    return [dict({k: v for k, v in por_id[i].items() if k not in ('id', 'x', 'y')}, no=i)
            for i in _ordem_topologica(nos, arestas) if i != 'gatilho']


def _modelo(modelo, nome, icone, descricao, gatilho, nos, arestas=None):
    """Modelo da galeria: sem 'arestas' os nós viram uma corrente na ordem dada (depois do gatilho)."""
    nos = [{'id': 'gatilho', 'tipo': 'gatilho', 'x': 0, 'y': 0}] + nos
    if arestas is None:
        arestas = [{'de': a['id'], 'para': b['id']} for a, b in zip(nos, nos[1:])]
    else:
        arestas = [{'de': a, 'para': b} for a, b in arestas]
    nos, arestas = _limpar_grafo(nos, arestas)
    # modelo com campo a preencher (ex.: endereço da página) começa desligado: não roda sozinho pela metade
    return {'modelo': modelo, 'nome': nome, 'icone': icone, 'descricao': descricao, 'gatilho': gatilho,
            'nos': nos, 'arestas': arestas, 'etapas': _etapas_do_grafo(nos, arestas), 'ativo': not _campos_faltando(nos)}


_RE_URL_OK = re.compile(r'https?://[^/\s]+\.[^/\s]+')


def _campos_faltando(nos):
    """O que falta preencher nos nós para o fluxo poder rodar sozinho (frases curtas para a tela)."""
    falta = []
    for n in nos:
        if n.get('tipo') == 'web' and not _RE_URL_OK.match(str(n.get('url') or '')):
            falta.append({'no': n.get('id'), 'campo': 'url', 'texto': 'o endereço da página no nó "Ler página"'})
    return falta


def _fluxo_falta(f):
    """Campos vazios e, se algum nó usa uma gota, a conta de IA conectada."""
    falta = _campos_faltando(f.get('nos') or [])
    gids = {n.get('gota') or f.get('gota') or 'gota' for n in f.get('nos') or [] if n.get('tipo') == 'gota'}
    try:
        sem = [g for g in gids if not gota_pronta(gota(g))]
    except Exception:
        sem = []
    if sem:
        falta.append({'no': '', 'campo': 'conta', 'texto': 'uma conta de IA conectada (Configurações › Contas de IA)'})
    return falta


MODELOS_FLUXO = [
    _modelo('resumo-manha', 'Resumo da manhã', '☀️', 'Todo dia útil cedo: agenda, e-mails importantes e prioridades.',
            {'tipo': 'horario', 'hora': '07:30', 'dias': [0, 1, 2, 3, 4]},
            [{'id': 'resumo', 'tipo': 'gota', 'x': 340, 'y': -30,
              'pedido': 'Monte o meu resumo da manhã de {data}: compromissos de hoje, e-mails importantes não lidos, '
                        'lembretes e as 3 prioridades do dia. Curto, em tópicos.'},
             {'id': 'aviso', 'tipo': 'avisar', 'x': 700, 'y': 0, 'titulo': 'Resumo da manhã'}]),
    _modelo('noticias-2-fontes', 'Resumo de notícias com 2 fontes', '📰',
            'Lê duas páginas de notícias ao mesmo tempo e a gota junta tudo num resumo só.',
            {'tipo': 'horario', 'hora': '07:00', 'dias': [0, 1, 2, 3, 4, 5, 6]},
            [{'id': 'fonte1', 'tipo': 'web', 'x': 340, 'y': -130, 'url': 'https://g1.globo.com/'},
             {'id': 'fonte2', 'tipo': 'web', 'x': 340, 'y': 110, 'url': 'https://www.bbc.com/portuguese'},
             {'id': 'junta', 'tipo': 'gota', 'x': 700, 'y': -40,
              'pedido': 'Abaixo está o texto de duas páginas de notícias. Faça um resumo de {data} com as 6 notícias mais importantes '
                        '(sem repetir a mesma notícia das duas fontes), uma linha cada, e diga de qual fonte veio.\n\n{anterior}'},
             {'id': 'aviso', 'tipo': 'avisar', 'x': 1060, 'y': -10, 'titulo': 'Notícias do dia'}],
            [('gatilho', 'fonte1'), ('gatilho', 'fonte2'), ('fonte1', 'junta'), ('fonte2', 'junta'), ('junta', 'aviso')]),
    _modelo('relatorio-semanal', 'Relatório semanal com aprovação', '📊',
            'Segunda de manhã a gota escreve o relatório, você aprova e ela prepara o envio.',
            {'tipo': 'horario', 'hora': '09:00', 'dias': [0]},
            [{'id': 'escreve', 'tipo': 'gota', 'x': 340, 'y': -30,
              'pedido': 'Escreva o relatório da semana passada: o que foi feito (pelas conversas, agenda e e-mails), '
                        'o que ficou pendente e os próximos passos. Formato pronto para enviar.'},
             {'id': 'aprova', 'tipo': 'aprovacao', 'x': 700, 'y': 0, 'texto': 'Aprovar o relatório semanal?'},
             {'id': 'email', 'tipo': 'gota', 'x': 1060, 'y': -30,
              'pedido': 'O relatório abaixo foi aprovado. Prepare o e-mail com ele (rascunho, sem enviar sozinha) '
                        'e me diga para quem vai.\n\n{anterior}'},
             {'id': 'aviso', 'tipo': 'avisar', 'x': 1420, 'y': 0, 'titulo': 'Relatório semanal'}]),
    _modelo('contas-mes', 'Lembrete de contas do mês', '🧾',
            'Todo dia 5 a gota lista as contas do mês, você confere e ela avisa o que falta pagar.',
            {'tipo': 'mensal', 'hora': '09:00', 'dia': 5},
            [{'id': 'lista', 'tipo': 'gota', 'x': 340, 'y': -30,
              'pedido': 'Hoje é {data}. Liste as contas deste mês (aluguel, luz, água, internet, cartão e as que você souber pelos '
                        'e-mails e conversas), com valor e vencimento quando houver, e marque as que parecem já pagas.'},
             {'id': 'confere', 'tipo': 'aprovacao', 'x': 700, 'y': 0, 'texto': 'A lista de contas está certa?'},
             {'id': 'aviso', 'tipo': 'avisar', 'x': 1060, 'y': 0, 'titulo': 'Contas do mês'}]),
    _modelo('monitor-preco', 'Monitor de preço', '🏷️', 'Olha uma página de tempos em tempos e avisa quando o preço cair.',
            {'tipo': 'intervalo', 'minutos': 360},
            [{'id': 'pagina', 'tipo': 'web', 'x': 340, 'y': 0, 'url': 'https://'},
             {'id': 'preco', 'tipo': 'gota', 'x': 700, 'y': -30,
              'pedido': 'Do texto da página abaixo, ache o preço do produto. Se for menor ou igual a R$ 100,00, '
                        'responda começando com ALERTA: e o preço; senão responda só NADA.\n\n{anterior}'},
             {'id': 'caiu', 'tipo': 'condicao', 'x': 1060, 'y': 0, 'contem': 'ALERTA'},
             {'id': 'aviso', 'tipo': 'avisar', 'x': 1420, 'y': 0, 'titulo': 'O preço caiu!'}]),
    _modelo('resumo-semana-arquivo', 'Salvar resumo da semana em arquivo', '🗂️',
            'Sexta no fim do dia a gota resume a semana e guarda num arquivo na Biblioteca (e avisa você).',
            {'tipo': 'horario', 'hora': '18:00', 'dias': [4]},
            [{'id': 'resume', 'tipo': 'gota', 'x': 340, 'y': -30,
              'pedido': 'Faça o resumo da minha semana até {data}: o que foi feito, decisões, pendências e o que vem na próxima '
                        'semana. Em Markdown, com títulos.'},
             {'id': 'salva', 'tipo': 'arquivo', 'x': 700, 'y': -110, 'arquivo': 'Resumo da semana {data}', 'formato': 'md'},
             {'id': 'aviso', 'tipo': 'avisar', 'x': 700, 'y': 130, 'titulo': 'Resumo da semana'}],
            [('gatilho', 'resume'), ('resume', 'salva'), ('resume', 'aviso')]),
    _modelo('post-imagem', 'Post com imagem', '🖼️', 'Você dá o tema, a gota escreve o post, cria a imagem e espera a sua aprovação.',
            {'tipo': 'manual'},
            [{'id': 'tema', 'tipo': 'texto', 'x': 340, 'y': 0, 'texto': 'Tema do post: (escreva aqui o tema)'},
             {'id': 'post', 'tipo': 'gota', 'x': 700, 'y': -30,
              'pedido': 'Escreva um post curto e envolvente para Instagram sobre o tema abaixo. '
                        'Na última linha, começando com IMAGEM:, descreva a imagem ideal para o post.\n\n{anterior}'},
             {'id': 'imagem', 'tipo': 'imagem', 'x': 1060, 'y': 0},
             {'id': 'aprova', 'tipo': 'aprovacao', 'x': 1420, 'y': 0, 'texto': 'Aprovar o post e a imagem?'},
             {'id': 'aviso', 'tipo': 'avisar', 'x': 1780, 'y': 0, 'titulo': 'Post pronto'}]),
    _modelo('branco', 'Canvas em branco', '✨', 'Comece do zero e monte os nós.', {'tipo': 'manual'}, []),
]
_fluxos_rodando = {}
_fluxos_parar = {}   # id do fluxo -> Event (botão Parar)


def _fluxos():
    return ler_json(FLUXOS, [])


def _limpar_fluxo(f, atual=None):
    if isinstance(f.get('nos'), list) and f['nos']:
        nos, arestas = _limpar_grafo(f['nos'], f.get('arestas') if isinstance(f.get('arestas'), list) else [])
    else:   # fluxo antigo (ou do celular): só a lista de etapas
        etapas = [e for e in (f.get('etapas') or [])[:MAX_NOS] if isinstance(e, dict) and e.get('tipo') in TIPOS_ETAPA]
        a_nos, a_et = (atual or {}).get('nos') or [], (atual or {}).get('etapas') or []
        pos = {n['id']: n for n in a_nos}
        if a_nos and [e.get('tipo') for e in etapas] == [e.get('tipo') for e in a_et] and all(e.get('no') in pos for e in a_et):
            # aparelho antigo editou só as etapas de um fluxo em grafo: mantém o desenho e as setas, troca os campos
            nos_in = [pos['gatilho']] + [dict(e, id=ae['no'], x=pos[ae['no']]['x'], y=pos[ae['no']]['y']) for e, ae in zip(etapas, a_et)]
            nos, arestas = _limpar_grafo(nos_in, atual.get('arestas') or [])
        else:
            nos, arestas = _limpar_grafo(*_grafo_de_etapas(etapas, str(f.get('modelo') or '')))
    gt = f.get('gatilho') if isinstance(f.get('gatilho'), dict) else {}
    tipo = gt.get('tipo') if gt.get('tipo') in ('manual', 'horario', 'intervalo', 'mensal', 'data') else 'manual'
    g2 = {'tipo': tipo}
    if tipo == 'data':   # uma vez, numa data e hora ("AAAA-MM-DDTHH:MM")
        try:
            from datetime import datetime
            d = datetime.fromisoformat(str(gt.get('quando') or '').strip()[:16])
            g2.update(quando=d.strftime('%Y-%m-%dT%H:%M'), hora=d.strftime('%H:%M'))
        except Exception:
            g2 = {'tipo': 'manual'}
    if tipo in ('horario', 'mensal'):
        g2['hora'] = str(gt.get('hora') or '08:00')[:5] if re.fullmatch(r'\d{1,2}:\d{2}', str(gt.get('hora') or '')) else '08:00'
    if tipo == 'horario':
        g2['dias'] = sorted({int(x) for x in (gt.get('dias') or range(7)) if str(x).isdigit() and 0 <= int(x) <= 6}) or list(range(7))
    if tipo == 'mensal':
        # dia do mês (1–31); em meses mais curtos roda no último dia
        g2['dia'] = max(1, min(int(gt.get('dia')) if str(gt.get('dia') or '').isdigit() else 1, 31))
    if tipo == 'intervalo':
        g2['minutos'] = int(max(15, min(_num(gt.get('minutos'), 60), 7 * 1440)))
    return {'id': (atual or {}).get('id') or _id_curto(), 'nome': str(f.get('nome') or 'Fluxo').strip()[:60] or 'Fluxo',
            'icone': str(f.get('icone') or '🔀')[:24], 'gota': str(f.get('gota') or 'gota')[:40], 'ativo': bool(f.get('ativo', True)),
            'gatilho': g2, 'nos': nos, 'arestas': arestas, 'etapas': _etapas_do_grafo(nos, arestas),
            'criado': (atual or {}).get('criado') or time.time(),
            'ultimo': (atual or {}).get('ultimo', time.time()), 'modelo': str(f.get('modelo') or (atual or {}).get('modelo') or '')[:30],
            'simples': bool(f.get('simples', (atual or {}).get('simples', False)))}


def _com_grafo(f):
    """Fluxos gravados antes do editor em grafo ganham nós e setas na leitura (sem regravar)."""
    return f if isinstance(f.get('nos'), list) and f['nos'] else _limpar_fluxo(f, f)


def _extra_fluxos(a, m):
    ex = ler_json(FLUXOS_EXEC, [])
    migrar_lembretes()   # as rotinas antigas já viram fluxos simples (f['simples']); a lista fica para telas antigas
    rotinas = []
    return {'fluxos': [_com_grafo(f) for f in _fluxos()], 'modelos': MODELOS_FLUXO, 'execucoes': ex[-40:][::-1],
            'rodando': list(_fluxos_rodando), 'rotinas': rotinas, 'tipos': list(TIPOS_ETAPA)}


def _extra_fluxo_salvar(a, m):
    f = a.get('fluxo') if isinstance(a.get('fluxo'), dict) else {}
    with _trava_telas:
        l = _fluxos()
        atual = next((x for x in l if x['id'] == f.get('id')), None)
        novo = _limpar_fluxo(f, atual)
        falta = _fluxo_falta(novo) if novo['ativo'] else []
        if falta:   # incompleto não fica ligado: rodaria sozinho só para dar erro
            novo['ativo'] = False
        if atual:
            l[l.index(atual)] = novo
        else:
            l.append(novo)
        gravar_json(FLUXOS, _limitar_fluxos(l))
    log(f'fluxo salvo: {novo["id"]} {novo["nome"]}')
    # falta: só quando a pessoa pediu Ligado e o fluxo ficou desligado por estar incompleto (a tela avisa e marca o campo)
    return {'fluxo': novo, 'falta': falta}


def _extra_fluxo_apagar(a, m):
    with _trava_telas:
        gravar_json(FLUXOS, [x for x in _fluxos() if x['id'] != str(a.get('id'))])
    return {'ok': True}


def _extra_fluxo_rodar(a, m):
    f = next((x for x in _fluxos() if x['id'] == str(a.get('id'))), None)
    if not f:
        raise RuntimeError('fluxo não encontrado')
    if f['id'] in _fluxos_rodando:
        raise RuntimeError('este fluxo já está rodando')
    threading.Thread(target=rodar_fluxo, args=(f, 'manual'), daemon=True).start()
    return {'ok': True}


def _extra_fluxo_parar(a, m):
    """Botão Parar: interrompe a espera, a aprovação pendente e a gota que estiver trabalhando no fluxo."""
    fid = str(a.get('id') or '')
    ev = _fluxos_parar.get(fid)
    if not ev or fid not in _fluxos_rodando:
        return {'ok': False}
    ev.set()
    with _ev:
        for x in _aprov.values():
            if x.get('fluxo') == fid and x['resposta'] is None:
                x['resposta'] = 'parar'
        _ev.notify_all()
    f = next((x for x in _fluxos() if x['id'] == fid), None) or {}
    for g in {f.get('gota') or 'gota'} | {e.get('gota') for e in f.get('etapas') or [] if e.get('gota')}:
        parar_gota(f'{g}~f{fid}')
    return {'ok': True}


def _extra_fluxo_aprovar(a, m):
    """Aprovar/negar pelo nó de aprovação no editor (mesma regra dos cartões: vale a primeira resposta)."""
    r = str(a.get('resposta') or '')
    if r not in ('permitir', 'negar'):
        raise RuntimeError('resposta inválida')
    ok = responder_aprovacao(str(a.get('id') or ''), r)
    return {'ok': ok, 'motivo': '' if ok else 'já respondida em outro aparelho'}


def _extra_rotina_para_fluxo(a, m):
    """Telas antigas: "transformar a rotina em fluxo". Hoje a rotina já é um fluxo simples: vira um fluxo comum."""
    migrar_lembretes()
    with _trava_telas:
        l = _fluxos()
        f = next((x for x in l if x['id'] == str(a.get('id'))), None)
        if not f:
            raise RuntimeError('rotina não encontrada')
        f['simples'] = False
        gravar_json(FLUXOS, l)
    return {'fluxo': f, 'falta': []}


def _aprovacao_fluxo(f, texto, detalhe, ao_criar=None):
    """Nó de aprovação: o cartão vai para todas as janelas e aparelhos; vale a primeira resposta (até 12 horas)."""
    aid = _id_curto()
    a = {'resposta': None, 'fluxo': f['id']}
    a['ev'] = publicar('aprovar', id=aid, gota=f.get('gota') or 'gota', texto=f'{f["nome"]}: {texto}', detalhe=str(detalhe)[-500:],
                       servidor_nome=nome_local(), fluxo=f['id'])
    if PC and not SEM_TELA:
        try:
            subprocess.Popen(['notify-send', '-a', 'Gota', 'Fluxo pede aprovação', f'{f["nome"]}: {texto}'],
                             stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
        except Exception:
            pass
    with _ev:
        _aprov[aid] = a
    if ao_criar:
        ao_criar(aid)
    with _ev:
        fim = time.time() + 12 * 3600
        while a['resposta'] is None and time.time() < fim:
            _ev.wait(min(60, max(0.1, fim - time.time())))
        _aprov.pop(aid, None)
    publicar('aprovado', id=aid, resposta=a['resposta'] or 'vencido')
    return a['resposta']


def _pagina_texto(url):
    if not re.match(r'https?://[^/\s]+\.[^/\s]+', url or ''):
        raise AvisoGota('O endereço no nó "Ler página" está vazio ou incompleto. Escreva o endereço inteiro, começando com https://.')
    rq = urllib.request.Request(url, headers={'User-Agent': 'Mozilla/5.0 (Gota)', 'Accept-Language': 'pt-BR,pt;q=0.9'})
    with urllib.request.urlopen(rq, timeout=40) as r:
        html = r.read(3_000_000).decode(r.headers.get_content_charset() or 'utf-8', errors='ignore')
    html = re.sub(r'(?is)<(script|style|noscript|svg)[^>]*>.*?</\1>', ' ', html)
    txt = re.sub(r'<[^>]+>', ' ', html)
    txt = re.sub(r'&nbsp;', ' ', txt)
    txt = re.sub(r'&amp;', '&', txt)
    return re.sub(r'\s+', ' ', txt).strip()[:12000]


def _gerar_imagem(descricao, nome):
    chave = chaves().get('openai')
    if not chave:
        return None, 'sem chave da OpenAI (Configurações › Contas de IA) para criar a imagem'
    o = requisitar('https://api.openai.com/v1/images/generations', chave,
                   {'model': 'gpt-image-1', 'prompt': descricao[:3000], 'size': '1024x1024', 'n': 1}, timeout=240)
    dados = (o.get('data') or [{}])[0].get('b64_json')
    if not dados:
        return None, 'o provedor não devolveu a imagem'
    pasta = f'{PASTA_GOTA_SD}/Fluxos'
    os.makedirs(pasta, exist_ok=True)
    cam = f'{pasta}/{time.strftime("%Y%m%d-%H%M%S")}-{re.sub(r"[^A-Za-z0-9_-]+", "-", nome)[:30]}.png'
    with open(cam, 'wb') as fp:
        fp.write(base64.b64decode(dados))
    return cam, ''


def _com_nome_fluxo(t, nome):
    """{fluxo} vira o nome atual do fluxo. Fluxos de antes do {fluxo} gravaram no campo o nome provisório
    "Novo fluxo": ele também segue o nome atual (quem renomeou o fluxo não fica com "Novo fluxo" no arquivo)."""
    t = str(t or '')
    if nome != 'Novo fluxo' and (t == 'Novo fluxo' or t.startswith('Novo fluxo ')):
        t = '{fluxo}' + t[len('Novo fluxo'):]
    return t.replace('{fluxo}', nome)


def _salvar_arquivo_fluxo(nome, texto, fluxo_nome, formato='md'):
    """Nó "Salvar arquivo": grava o texto em Gota › Fluxos (aparece na Biblioteca). {data} no nome vira a data de hoje
    e {fluxo}, o nome do fluxo."""
    pasta = f'{PASTA_GOTA_SD}/Fluxos'
    os.makedirs(pasta, exist_ok=True)
    ext = 'txt' if formato == 'txt' else 'md'
    base = re.sub(r'(?i)\.(md|txt)$', '', _com_nome_fluxo(nome, fluxo_nome).replace('{data}', time.strftime('%Y-%m-%d')))
    base = re.sub(r'\s+', ' ', re.sub(r'[^\w .-]+', '', base)).strip(' .-')[:60]
    if not base:
        base = (re.sub(r'\s+', ' ', re.sub(r'[^\w .-]+', '', fluxo_nome)).strip(' .-')[:40] or 'Fluxo') + time.strftime(' %Y-%m-%d %H%M')
    cam = f'{pasta}/{base}.{ext}'
    if os.path.exists(cam):
        cam = f'{pasta}/{base} {time.strftime("%H%M%S")}.{ext}'
    with open(cam, 'w', encoding='utf-8') as fp:
        fp.write(texto if texto.endswith('\n') else texto + '\n')
    return cam


def _trecho(t, n=1000):
    """Saída de um nó no histórico: mantém as quebras de linha (a tela mostra o começo e "ver saída completa")."""
    t = re.sub(r'\n{3,}', '\n\n', re.sub(r'[ \t]+', ' ', str(t or ''))).strip()
    return t if len(t) <= n else t[:n - 1].rstrip() + '…'


def _rotulo_no(n):
    t = n['tipo']
    if t == 'web':
        return 'Ler página: ' + re.sub(r'^https?://(www\.)?', '', n.get('url') or '').split('/')[0]
    if t == 'texto':
        return 'Texto: ' + curto(n.get('texto') or '', 40)
    return n.get('titulo') or NOMES_NO.get(t, t)


_trava_rodando = threading.Lock()


def rodar_fluxo(f, motivo='horario'):
    """Roda os nós em ordem a partir do gatilho. A entrada de cada nó é a saída dos pais (vários pais: juntadas com
    títulos). Condição falsa ou aprovação negada param só o caminho que sai daquele nó."""
    with _trava_rodando:   # manual e agendador (ou dois aparelhos) ao mesmo tempo: só uma execução
        if f['id'] in _fluxos_rodando:
            return
        _fluxos_rodando[f['id']] = time.time()
        parar = _fluxos_parar[f['id']] = threading.Event()
    f = _com_grafo(f)
    ex = {'id': _id_curto(), 'fluxo': f['id'], 'nome': f['nome'], 'icone': f.get('icone', '🔀'), 'motivo': motivo,
          'inicio': time.time(), 'fim': 0, 'estado': 'rodando', 'etapas': []}
    gid = f.get('gota') or 'gota'

    def guardar():
        with _trava_telas:
            l = [x for x in ler_json(FLUXOS_EXEC, []) if x['id'] != ex['id']]
            l.append(ex)
            gravar_json(FLUXOS_EXEC, l[-60:])
        publicar('fluxo', id=f['id'], execucao=ex['id'], estado=ex['estado'], nome=f['nome'])

    def checar():
        if parar.is_set():
            raise Parado()

    guardar()
    passo = None
    try:
        with _trava_telas:
            l = _fluxos()
            x = next((y for y in l if y['id'] == f['id']), None)
            if x:
                x['ultimo'] = time.time()
                gravar_json(FLUXOS, l)
        nos = {n['id']: n for n in f['nos']}
        pais, filhos = {i: [] for i in nos}, {i: [] for i in nos}
        for a in f['arestas']:
            pais[a['para']].append(a['de'])
            filhos[a['de']].append(a['para'])
        alcance, pilha = set(), ['gatilho']   # nós sem caminho a partir do gatilho não rodam
        while pilha:
            i = pilha.pop()
            if i not in alcance:
                alcance.add(i)
                pilha.extend(filhos[i])
        ordem = [i for i in _ordem_topologica(f['nos'], f['arestas']) if i in alcance and i != 'gatilho']
        saida, estado = {'gatilho': ''}, {'gatilho': 'ok'}
        primeira_gota = True
        for k, nid in enumerate(ordem):
            checar()
            n, t = nos[nid], nos[nid]['tipo']
            passo = {'no': nid, 'tipo': t, 'estado': 'rodando', 'saida': '', 'inicio': time.time(), 'fim': 0}
            ex['etapas'].append(passo)
            ativos = [p for p in pais[nid] if estado.get(p) == 'ok']
            if not ativos:
                estado[nid] = 'pulado'
                passo.update(estado='pulado', saida='Pulado: o caminho até aqui parou antes.', fim=passo['inicio'])
                continue
            com_texto = [p for p in ativos if saida.get(p)]
            if len(com_texto) > 1:
                entrada = '\n\n'.join(f'### {_rotulo_no(nos[p])}\n{saida[p]}' for p in com_texto)
            else:
                entrada = saida[com_texto[0]] if com_texto else ''
            guardar()
            out, nota, fim_estado = entrada, '', 'ok'
            if t == 'texto':
                out = str(n.get('texto') or '').replace('{data}', agora_texto()).replace('{fluxo}', f['nome']).replace('{anterior}', entrada)
            elif t == 'gota':
                g0 = gota(n.get('gota') or gid)
                pedido = str(n.get('pedido') or '').replace('{data}', agora_texto()).replace('{fluxo}', f['nome'])
                if '{anterior}' in pedido:
                    pedido = pedido.replace('{anterior}', entrada)
                elif entrada:
                    pedido += '\n\nResultado da etapa anterior:\n' + entrada
                pedido = (f'[Agora: {agora_texto()}]\n[Etapa {k + 1} do fluxo automático "{f["nome"]}"; a pessoa não está olhando. '
                          'Faça e responda pronto para ler. Não envie, pague nem apague nada sozinha: só prepare.]\n' + pedido)
                publicar('trabalho', gota=g0['id'], origem='rotina', texto=f'Fluxo {f["nome"]}: etapa {k + 1}')
                try:
                    out = semmarcas_txt(rodar_sessao(g0, 'f' + f['id'], pedido, nova=primeira_gota))
                finally:
                    publicar('pronto', gota=g0['id'], origem='rotina', texto='')
                primeira_gota = False
                checar()
            elif t == 'web':
                out = _pagina_texto(n.get('url'))
            elif t == 'condicao':
                if not ((not n.get('contem') or n['contem'].lower() in entrada.lower()) and
                        (not n.get('nao_contem') or n['nao_contem'].lower() not in entrada.lower())):
                    fim_estado, out, nota = 'parou', '', 'A condição não foi atendida: este caminho parou aqui (normal).'
            elif t == 'imagem':
                m_ = re.search(r'(?im)^\s*IMAGEM:\s*(.+)$', entrada)
                desc = m_.group(1) if m_ else entrada[-800:]
                cam, erro = _gerar_imagem(desc, f['nome'])
                _anotar_arquivo_fluxo(cam, f, gid)
                if cam:
                    out = (entrada[:m_.start()].rstrip() if m_ else entrada) + f'\n\nImagem: {cam}'
                else:
                    out = entrada + f'\n\n(Imagem não criada: {erro}.)'
            elif t == 'esperar':
                mins = int(n.get('minutos') or 5)
                passo['saida'] = f'Esperando {mins} min (até {time.strftime("%H:%M", time.localtime(time.time() + mins * 60))}).'
                guardar()
                if parar.wait(mins * _SEG_MINUTO):
                    raise Parado()
                nota = f'Esperou {mins} min.'
            elif t == 'aprovacao':
                passo['estado'] = ex['estado'] = 'esperando'

                def criado(aid):
                    passo['aprovacao'] = aid
                    guardar()
                r = _aprovacao_fluxo(f, n.get('texto') or 'Pode continuar?', entrada, criado)
                passo.pop('aprovacao', None)
                ex['estado'] = 'rodando'
                checar()
                if r != 'permitir':
                    fim_estado, out = 'negado', ''
                    nota = 'Não aprovado: este caminho parou aqui.' if r == 'negar' else 'Ninguém respondeu em 12 horas.'
                else:
                    nota = 'Aprovado.'
            elif t == 'avisar':
                titulo = _com_nome_fluxo(n.get('titulo'), f['nome']).replace('{data}', time.strftime('%d/%m/%Y')).strip()
                publicar_mensagem(n.get('gota') or gid, entrada or f'O fluxo "{f["nome"]}" terminou.', titulo or f['nome'])
                nota = 'Aviso enviado no chat.'
            elif t == 'arquivo':
                cam = _salvar_arquivo_fluxo(n.get('arquivo'), entrada or '(vazio)', f['nome'], n.get('formato'))
                _anotar_arquivo_fluxo(cam, f, gid)
                nota = f'Salvo em {cam}'
            estado[nid], saida[nid] = fim_estado, out
            passo.update(estado=fim_estado, saida=nota or _trecho(out), fim=time.time())
        folhas = [i for i in ordem if not filhos[i]]
        if folhas and all(estado.get(i) != 'ok' for i in folhas):
            ex['estado'] = 'negado' if any(estado.get(i) == 'negado' for i in ordem) else 'sem-novidade'
        else:
            ex['estado'] = 'ok'
    except Parado:
        ex['estado'] = 'parado'
        if passo and passo['estado'] in ('rodando', 'esperando'):
            passo.update(estado='parado', saida='Parado por você.', fim=time.time())
    except Exception as exc:
        log(f'fluxo {f["id"]}: {exc}')
        if passo and passo['estado'] in ('rodando', 'esperando'):
            passo.update(estado='erro', saida=erro_amigavel(exc), fim=time.time())
        ex['estado'] = 'erro'
        publicar_mensagem(gid, f'O fluxo "{f["nome"]}" falhou. {erro_amigavel(exc)}', 'Fluxo')
    finally:
        ex['fim'] = time.time()
        _fluxos_rodando.pop(f['id'], None)
        _fluxos_parar.pop(f['id'], None)
        guardar()


def _fluxo_uma_vez_feito(f):
    """Gatilho "uma vez": o lembrete simples sai da lista (como os lembretes antigos); o fluxo comum fica desligado."""
    with _trava_telas:
        l = _fluxos()
        x = next((y for y in l if y['id'] == f['id']), None)
        if not x:
            return
        if x.get('simples'):
            l.remove(x)
        else:
            x['ativo'] = False
        gravar_json(FLUXOS, l)


def verificar_fluxos():
    agora = time.time()
    lt = time.localtime(agora)
    for f in _fluxos():
        if not f.get('ativo') or f['id'] in _fluxos_rodando or _campos_faltando(f.get('nos') or f.get('etapas') or []):
            continue   # incompleto (salvo ligado por uma versão antiga): não roda sozinho só para dar erro
        g = f.get('gatilho') or {}
        ult = float(f.get('ultimo') or 0)
        if g.get('tipo') == 'intervalo':
            vence = agora - ult >= int(g.get('minutos') or 60) * 60
        elif g.get('tipo') == 'horario':
            h, mi = (int(x) for x in str(g.get('hora') or '08:00').split(':'))
            alvo = time.mktime((lt.tm_year, lt.tm_mon, lt.tm_mday, h, mi, 0, 0, 0, -1))
            vence = lt.tm_wday in (g.get('dias') or range(7)) and alvo <= agora < alvo + 3 * 3600 and ult < alvo
        elif g.get('tipo') == 'mensal':
            import calendar
            h, mi = (int(x) for x in str(g.get('hora') or '08:00').split(':'))
            dia = min(int(g.get('dia') or 1), calendar.monthrange(lt.tm_year, lt.tm_mon)[1])
            alvo = time.mktime((lt.tm_year, lt.tm_mon, dia, h, mi, 0, 0, 0, -1))
            vence = alvo <= agora < alvo + 3 * 3600 and ult < alvo
        elif g.get('tipo') == 'data':
            alvo = _quando_gatilho(g) or 0
            vence = 0 < alvo <= agora and ult < alvo
            if vence or (alvo and agora - alvo > 6 * 3600):
                _fluxo_uma_vez_feito(f)
            vence = vence and agora - alvo <= 6 * 3600   # aparelho ficou desligado: não dispara coisa muito velha
        else:
            vence = False
        if vence:
            log(f'fluxo {f["id"]} ({f["nome"]}): hora de rodar')
            threading.Thread(target=rodar_fluxo, args=(f, 'horario'), daemon=True).start()


# ----- CRM simples: clientes e pagamentos -----

ETAPAS_CRM = ['lead', 'conversa', 'proposta', 'cliente', 'perdido']
ESTADOS_CRM = ('pendente', 'pago', 'cancelado', 'reembolsado')   # cancelado e reembolsado ficam fora das cobranças
CAMPOS_CLIENTE = (('nome', 80), ('email', 120), ('telefone', 40), ('empresa', 80), ('etapa', 20), ('notas', 3000), ('etiquetas', 200))
CAMPOS_PAGAMENTO = (('cliente', 20), ('descricao', 120), ('valor', 20), ('vencimento', 10), ('estado', 12), ('pago_em', 10),
                    ('origem', 20), ('link', 500), ('ref', 80))


def _num_br(texto):
    """Número escrito por gente ou por planilha: "1.500" → 1500, "1.500,50" → 1500.5, "1,234.56" → 1234.56, "R$ 2.000" → 2000,
    "12.5" → 12.5, "-3,00" → -3.0. Com "." e "," juntos, o último é o decimal; "." seguido de exatamente 3 dígitos é milhar.
    Levanta ValueError quando não dá para ler."""
    if isinstance(texto, (int, float)) and not isinstance(texto, bool):
        return float(texto)
    t = re.sub(r'\s+', '', str(texto or '').replace(' ', ''))
    neg = False
    if t.startswith('(') and t.endswith(')'):   # (3,00) = negativo, como nas planilhas de contabilidade
        neg, t = True, t[1:-1]
    if t.startswith('-'):
        neg, t = True, t[1:]
    sem_moeda = re.sub(r'(?i)^(r\$|us\$|brl|usd|\$)', '', t)
    if sem_moeda != t and sem_moeda.startswith('-') and not neg:   # R$ -3,00
        sem_moeda, neg = sem_moeda[1:], True
    t = sem_moeda
    t = re.sub(r'(?i)(r\$|brl)$', '', t)
    if not re.fullmatch(r'\d[\d.,]*', t) or t[-1] in '.,':
        raise ValueError(f'número inválido: {texto!r}')
    if '.' in t and ',' in t:
        dec = '.' if t.rfind('.') > t.rfind(',') else ','
        mil = ',' if dec == '.' else '.'
        inteiro, _, frac = t.rpartition(dec)
        if dec in inteiro or not re.fullmatch(r'\d{1,3}(\%s\d{3})*' % mil, inteiro):
            raise ValueError(f'número inválido: {texto!r}')
        t = inteiro.replace(mil, '') + '.' + frac
    elif ',' in t:
        partes = t.split(',')
        if len(partes) > 2:   # 1,234,567 → milhar
            if not all(len(p) == 3 for p in partes[1:]):
                raise ValueError(f'número inválido: {texto!r}')
            t = ''.join(partes)
        else:
            t = t.replace(',', '.')   # vírgula sozinha é o decimal (jeito brasileiro): 1,5 · 1,234
    elif '.' in t:
        partes = t.split('.')
        if len(partes) > 2:   # 1.234.567 → milhar
            if not all(len(p) == 3 for p in partes[1:]):
                raise ValueError(f'número inválido: {texto!r}')
            t = ''.join(partes)
        elif len(partes[1]) == 3 and partes[0].lstrip('0'):   # 1.500 → milhar; 0.500 continua decimal
            t = ''.join(partes)
    v = float(t)
    return -v if neg else v


def _estado_crm(texto):
    """Situação de um pagamento vinda de planilha (pt/en) → pendente, pago, cancelado ou reembolsado.
    As palavras negativas vêm primeiro: "Não pago" e "unpaid" não podem virar Pago só porque contêm "pago"/"paid"."""
    t = unicodedata.normalize('NFKD', str(texto or '').lower()).encode('ascii', 'ignore').decode()
    t = re.sub(r'[^a-z]+', ' ', t).strip()
    if not t:
        return 'pendente'
    if re.search(r'reembols|estorn|chargeback|charged back|refund|devolvid|contestad|disput', t):
        return 'reembolsado'
    if re.search(r'cancel|reprov|recus|rejeit|reject|declin|negad|denied|falh|fail|expirad|expired', t):
        return 'cancelado'
    if re.search(r'\b(nao|not|sem|no)\b|\bun[a-z]|\bin(complet|adimpl)|pend|aguard|aberto|open|wait|process|analis|review|atras|overdue|\bdue\b', t):
        return 'pendente'
    if re.search(r'\b(pag[oa]s?|paid|aprovad[oa]s?|approved|aprovacao|complet[oa]|complete|completed|conclu[a-z]*|'
                 r'liquidad[oa]|recebid[oa]|settled|succeeded|success|sucesso|confirmad[oa]|accredited|creditad[oa]|quitad[oa])\b', t):
        return 'pago'
    return 'pendente'


def _data_crm(texto):
    """Data de planilha → AAAA-MM-DD ("7/11/2026", "07/11/2026 14:33", "2026-11-07T10:00", "07-11-26"). '' se vazia; None se não der."""
    import datetime
    t = str(texto or '').strip()
    if not t:
        return ''
    m_ = re.match(r'(\d{4})[-/.](\d{1,2})[-/.](\d{1,2})(?!\d)', t)
    if m_:
        a_, mes, d = (int(x) for x in m_.groups())
    else:
        m_ = re.match(r'(\d{1,2})[-/.](\d{1,2})[-/.](\d{4}|\d{2})(?!\d)', t)
        if not m_:
            return None
        d, mes, a_ = (int(x) for x in m_.groups())
        if a_ < 100:
            a_ += 2000
    try:
        return datetime.date(a_, mes, d).isoformat()
    except ValueError:
        return None


def _crm():
    c = ler_json(CRM, {})
    return {'clientes': c.get('clientes') or [], 'pagamentos': c.get('pagamentos') or []}


def _extra_crm(a, m):
    """Clientes e pagamentos com o resumo. Com "limite" (e "pagina", 1 = a primeira, ou "inicio", a partir do item n) vem por
    partes, para caber numa mensagem da rede; "q" filtra pelo texto. O resumo vale para o CRM inteiro; total_* conta o que passou no filtro."""
    c = _crm()
    hoje = time.strftime('%Y-%m-%d')
    for p in c['pagamentos']:
        if p.get('estado') == 'pendente' and p.get('vencimento') and p['vencimento'] < hoje:
            p['estado_visto'] = 'atrasado'
        else:
            p['estado_visto'] = p.get('estado', 'pendente')
    mes = time.strftime('%Y-%m')
    soma = lambda f: round(sum(_num(p.get('valor')) for p in c['pagamentos'] if f(p)), 2)
    c['resumo'] = {'recebido_mes': soma(lambda p: p.get('estado') == 'pago' and str(p.get('pago_em') or p.get('vencimento') or '').startswith(mes)),
                   'a_receber': soma(lambda p: p.get('estado') == 'pendente'),
                   'atrasado': soma(lambda p: p['estado_visto'] == 'atrasado'),
                   'clientes': sum(1 for x in c['clientes'] if x.get('etapa') == 'cliente'),
                   'leads': sum(1 for x in c['clientes'] if x.get('etapa') in ('lead', 'conversa', 'proposta'))}
    c['etapas'] = ETAPAS_CRM
    q = str(a.get('q') or '').strip().lower()
    if q:
        nomes = {x.get('id'): str(x.get('nome') or '').lower() for x in c['clientes']}
        c['clientes'] = [x for x in c['clientes'] if any(q in str(x.get(k) or '').lower() for k in ('nome', 'email', 'telefone', 'empresa', 'notas', 'etiquetas'))]
        c['pagamentos'] = [x for x in c['pagamentos'] if q in nomes.get(x.get('cliente'), '') or
                           any(q in str(x.get(k) or '').lower() for k in ('descricao', 'valor', 'origem', 'vencimento'))]
    try:
        lim = max(0, int(a.get('limite') or 0))
        pag = max(1, int(a.get('pagina') or 1))
        ini = max(0, int(a['inicio'])) if a.get('inicio') is not None else (pag - 1) * lim   # "inicio": a partir do item n
    except (TypeError, ValueError):
        raise RuntimeError('Página inválida.')
    if lim:
        tc, tp = len(c['clientes']), len(c['pagamentos'])
        c['clientes'], c['pagamentos'] = c['clientes'][ini:ini + lim], c['pagamentos'][ini:ini + lim]
        c.update(total_clientes=tc, total_pagamentos=tp, pagina=pag, paginas=max(1, -(-max(tc, tp) // lim)))
        if len(json.dumps(c, ensure_ascii=False).encode()) > 170000:   # bytes (acentos contam 2): não cabe na mensagem da rede, a tela pede menos por vez
            raise RuntimeError('Página grande demais. Peça menos itens por vez.')
    return c


def _pasta_downloads():
    """Pasta Downloads da pessoa (respeita o idioma: Downloads, Transferências…); no celular, /sdcard/Download."""
    if not PC:
        return '/sdcard/Download' if os.path.isdir('/sdcard/Download') else PASTA_GOTA_SD
    try:
        r = subprocess.run(['xdg-user-dir', 'DOWNLOAD'], capture_output=True, text=True, timeout=5).stdout.strip()
        if r and r != CASA and os.path.isdir(r):
            return r
    except Exception:
        pass
    return next((f'{CASA}/{n}' for n in ('Downloads', 'Transferências') if os.path.isdir(f'{CASA}/{n}')), f'{CASA}/Downloads')


def _extra_crm_exportar(a, m):
    """Exportar do CRM: grava o CSV (montado pela tela, com as colunas visíveis) na pasta Downloads e devolve o caminho."""
    texto = str(a.get('csv') or '')
    if not texto.strip():
        raise RuntimeError('nada para exportar')
    if len(texto) > 5_000_000:
        raise RuntimeError('o CSV ficou grande demais')
    base = re.sub(r'\s+', ' ', re.sub(r'[^\w .-]+', '', str(a.get('nome') or 'CRM'))).strip(' .-')[:60] or 'CRM'
    pasta = _pasta_downloads()
    os.makedirs(pasta, exist_ok=True)
    cam = f'{pasta}/{base}.csv'
    n = 2
    while os.path.exists(cam):
        cam = f'{pasta}/{base} ({n}).csv'; n += 1
    with open(cam, 'w', encoding='utf-8-sig', newline='') as fp:   # com BOM: o Excel abre os acentos certo
        fp.write(texto)
    return {'caminho': cam}


def _crm_novo_item(atual, item, campos):
    novo = dict(atual or {'id': _id_curto(), 'criado': time.time()})
    for k, lim in campos:
        if k in item:
            novo[k] = str(item[k] if item[k] is not None else '').strip()[:lim]
    return novo


def _crm_salvar_item(lista, item, campos):
    with _trava_telas:
        c = _crm()
        l = c[lista]
        atual = next((x for x in l if x.get('id') == item.get('id')), None) if item.get('id') else None
        if item.get('id') and not atual:   # apagado em outro aparelho: não recria pela metade (ex.: só com a etapa)
            raise RuntimeError('Este item não existe mais. Abra o CRM de novo.')
        novo = _crm_novo_item(atual, item, campos)
        if atual:
            l[l.index(atual)] = novo
        else:
            l.append(novo)
        gravar_json(CRM, c, privado=True)
    return novo


def _crm_conferir_contato(x):
    """E-mail e telefone digitados no formulário: avisa quando claramente não são (ex.: "jose@" ou "abc")."""
    email = str(x.get('email') or '').strip()
    if email and not re.fullmatch(r'[^@\s]+@[^@\s]+\.[^@\s.]{2,}', email):
        raise RuntimeError(f'O e-mail "{email[:60]}" parece incompleto. Confira (ex.: nome@empresa.com.br).')
    tel = str(x.get('telefone') or '').strip()
    if tel and (not re.fullmatch(r'[\d\s()+.\-]+', tel) or len(re.sub(r'\D', '', tel)) < 8):
        raise RuntimeError(f'O telefone "{tel[:40]}" não parece um número. Use só números, com DDD (ex.: 11 98765-4321).')


def _extra_crm_cliente(a, m):
    x = a.get('cliente') if isinstance(a.get('cliente'), dict) else {}
    if ('nome' in x or not x.get('id')) and not str(x.get('nome') or '').strip():
        raise RuntimeError('Dê um nome para o cliente.')
    if x.get('etapa') and x['etapa'] not in ETAPAS_CRM:
        x['etapa'] = 'lead'
    _crm_conferir_contato(x)
    return {'cliente': _crm_salvar_item('clientes', x, CAMPOS_CLIENTE)}


def _extra_crm_pagamento(a, m):
    x = a.get('pagamento') if isinstance(a.get('pagamento'), dict) else {}
    if 'valor' in x:
        try:
            x['valor'] = '%.2f' % _num_br(x['valor'])
        except ValueError:
            raise RuntimeError('Valor inválido. Use só números, como 1.500,00.')
    if not x.get('id') and not x.get('estado'):
        x['estado'] = 'pendente'
    if x.get('estado') not in (None, *ESTADOS_CRM):
        x['estado'] = 'pendente'
    if x.get('estado') == 'pago' and not x.get('pago_em'):
        x['pago_em'] = time.strftime('%Y-%m-%d')
    return {'pagamento': _crm_salvar_item('pagamentos', x, tuple(c for c in CAMPOS_PAGAMENTO if c[0] != 'ref'))}


def _extra_crm_apagar(a, m):
    lista = 'clientes' if a.get('tipo') == 'cliente' else 'pagamentos'
    with _trava_telas:
        c = _crm()
        c[lista] = [x for x in c[lista] if x.get('id') != str(a.get('id'))]
        gravar_json(CRM, c, privado=True)
    return {'ok': True}


def _extra_crm_importar(a, m):
    """Importa um CSV (Mercado Pago, Hotmart ou planilha). Com coluna de valor: pagamentos (procura nome, valor, data e
    situação). Sem coluna de valor (ou origem "clientes"): só a lista de clientes. Lê tudo, confere e grava uma vez só."""
    import csv, io
    texto = str(a.get('csv') or '').lstrip('﻿')
    if not texto.strip():
        raise RuntimeError('Cole ou escolha o arquivo CSV.')
    if len(texto) > 2_000_000:
        raise RuntimeError('Este pedaço do CSV é grande demais. Atualize a Gota e tente de novo.')
    cab = texto.split('\n', 1)[0]
    sep = max((';', ',', '\t'), key=cab.count)
    leitor = csv.DictReader(io.StringIO(texto), delimiter=sep)
    linhas = list(leitor)
    if not linhas:
        raise RuntimeError('Não achei linhas no CSV.')
    cols = {k.lower().strip(): k for k in (leitor.fieldnames or []) if k}

    def achar(*ns):
        # vale a ordem dos nomes (o primeiro é o preferido); nome exato antes de "contém"
        for n in ns:
            if n in cols:
                return cols[n]
        return next((cols[c] for n in ns for c in cols if n in c), None)
    c_nome, c_valor = achar('comprador', 'cliente', 'nome', 'pagador', 'buyer', 'name'), achar('valor', 'amount', 'preço', 'preco', 'price', 'total')
    c_data, c_estado = achar('data', 'date', 'criado', 'aprovação', 'aprovacao'), achar('status', 'estado', 'situação', 'situacao')
    c_desc, c_email = achar('produto', 'descrição', 'descricao', 'item', 'product', 'title'), achar('email', 'e-mail')
    c_tel, c_emp = achar('telefone', 'celular', 'whatsapp', 'phone', 'fone'), achar('empresa', 'company', 'organização', 'organizacao')
    c_notas, c_etapa = achar('notas', 'observações', 'observacoes', 'obs', 'notes'), achar('etapa', 'stage', 'funil')
    # coluna com o código único da venda (só nomes bem específicos: "Código do produto" ou "Data da transação" não servem)
    c_ref = next((cols[n] for n in ('transação', 'transacao', 'transaction', 'id', 'código', 'codigo', 'referência', 'referencia',
                                    'reference', 'operation_id', 'payment_id', 'order_id') if n in cols), None) or \
        next((cols[c] for n in ('id da transa', 'código da transa', 'codigo da transa', 'id da opera', 'número da opera',
                                'numero da opera', 'código da opera', 'codigo da opera', 'transaction id', 'operation id',
                                'payment id', 'order id', 'id do pagamento', 'id do pedido') for c in cols if n in c), None)
    origem = str(a.get('origem') or 'csv')[:20]
    so_clientes = origem == 'clientes' or not c_valor
    if so_clientes and not (c_nome or c_email):
        raise RuntimeError('Não achei a coluna de valor nem a de nome no CSV. A primeira linha precisa ter os títulos (ex.: Nome; Valor; Data).')
    if origem == 'clientes':
        origem = 'csv'
    hoje = time.strftime('%Y-%m-%d')
    cel = lambda ln, c_, lim: str(ln.get(c_) or '').strip()[:lim] if c_ else ''
    etapas_txt = {'lead': 'lead', 'em conversa': 'conversa', 'conversa': 'conversa', 'proposta': 'proposta', 'cliente': 'cliente', 'perdido': 'perdido'}
    r = {'ok': True, 'importados': 0, 'clientes_novos': 0, 'repetidos': 0, 'invalidas': 0, 'datas_hoje': 0}
    with _trava_telas:   # lê, confere e grava uma vez só (antes regravava o arquivo inteiro a cada linha)
        atual = _crm()
        clientes = {x.get('nome', '').lower(): x for x in atual['clientes'] if x.get('nome')}
        por_email = {x.get('email', '').lower(): x for x in atual['clientes'] if x.get('email')}

        def cliente_de(nome, email, extra=None):
            cl = (por_email.get(email.lower()) if email else None) or (clientes.get(nome.lower()) if nome else None)
            if cl or not (nome or email):
                return cl, False
            cl = _crm_novo_item(None, dict({'nome': nome or email, 'email': email, 'etapa': 'cliente'}, **(extra or {})), CAMPOS_CLIENTE)
            atual['clientes'].append(cl)
            clientes[(nome or email).lower()] = cl
            if email:
                por_email[email.lower()] = cl
            r['clientes_novos'] += 1
            return cl, True

        # sem duplicar ao importar o mesmo arquivo de novo: pela coluna de transação/código, senão por cliente+valor+data+descrição
        refs = {x['ref'] for x in atual['pagamentos'] if x.get('ref')}
        marca = lambda cid, valor, data, desc: '|'.join((cid, '%.2f' % valor, data, desc.strip().lower()))
        vistos = {marca(x.get('cliente', ''), _num(x.get('valor')), x.get('vencimento', ''), x.get('descricao', '')) for x in atual['pagamentos']}
        desc_padrao = {'mercadopago': 'Venda do Mercado Pago', 'hotmart': 'Venda da Hotmart'}.get(origem, 'Importado da planilha')
        for ln in linhas:
            # uma aspa sem fechar engole as linhas seguintes numa célula só: não dá para confiar nessa linha
            colada = [v for v in ln.values() if isinstance(v, str) and '\n' in v and sep in v]
            if colada or None in ln:
                r['invalidas'] += 1 + sum(v.rstrip('\r\n').count('\n') for v in colada)
                continue
            nome, email = cel(ln, c_nome, 80), cel(ln, c_email, 120)
            if so_clientes:
                if not (nome or email):
                    r['invalidas'] += 1
                    continue
                et = etapas_txt.get(cel(ln, c_etapa, 20).lower(), 'lead')
                _, novo = cliente_de(nome, email, {'telefone': cel(ln, c_tel, 40), 'empresa': cel(ln, c_emp, 80),
                                                   'notas': cel(ln, c_notas, 3000), 'etapa': et})
                r['repetidos'] += 0 if novo else 1
                continue
            try:
                valor = _num_br(ln.get(c_valor))
            except ValueError:
                r['invalidas'] += 1
                continue
            ref = cel(ln, c_ref, 60)
            ref = f'{origem}:{ref}' if ref else ''
            if ref and ref in refs:
                r['repetidos'] += 1
                continue
            estado = _estado_crm(cel(ln, c_estado, 60)) if c_estado else 'pendente'
            data = _data_crm(cel(ln, c_data, 40)) if c_data else ''
            if not data:
                data = hoje
                r['datas_hoje'] += 1
            desc = cel(ln, c_desc, 120) or desc_padrao
            cl = (por_email.get(email.lower()) if email else None) or (clientes.get(nome.lower()) if nome else None)
            cid = cl['id'] if cl else ''
            if not ref and (marca(cid, valor, data, desc) in vistos or (not c_desc and marca(cid, valor, data, origem) in vistos)):
                r['repetidos'] += 1   # (o segundo teste pega o que foi importado antes com a descrição antiga, igual à origem)
                continue
            cl, _ = cliente_de(nome, email, {'telefone': cel(ln, c_tel, 40), 'empresa': cel(ln, c_emp, 80)})   # cliente novo leva telefone e empresa da planilha
            p = _crm_novo_item(None, {'cliente': cl['id'] if cl else '', 'descricao': desc, 'valor': '%.2f' % valor, 'vencimento': data,
                                      'estado': estado, 'pago_em': data if estado == 'pago' else '', 'origem': origem, 'ref': ref},
                               CAMPOS_PAGAMENTO)
            atual['pagamentos'].append(p)
            vistos.add(marca(p['cliente'], valor, data, desc))
            if ref:
                refs.add(ref)
            r['importados'] += 1
        if r['importados'] or r['clientes_novos']:
            gravar_json(CRM, atual, privado=True)
    r['modo'] = 'clientes' if so_clientes else 'pagamentos'
    return r


# ----- e-mail completo: pastas, etiquetas e responder com IA (contas por senha de app; leitura e rascunho) -----

ETIQUETAS_PADRAO = ['Follow up', 'Urgente', 'Aguardando', 'Pessoal']


def _extra_email_caixa(a, m):
    if E is None:
        raise RuntimeError('o e-mail não está disponível neste servidor')
    tags = ler_json(EMAIL_TAGS, {})
    contas_ = E.listar()
    conta = str(a.get('conta') or '')
    if a.get('pasta') == 'notificacoes' or not contas_:
        itens = [{'id': i['id'], 'de': i.get('de') or i.get('app', ''), 'assunto': i.get('assunto', ''), 'data': time.strftime('%d/%m %H:%M', time.localtime(i['t'])),
                  'previa': curto(i.get('previa') or '', 140), 'lido': True, 'conta': 'notificacoes'} for i in reversed(E.R.itens(30))][:80]
        pastas_, conta = [], ''
    else:
        r = E.caixa(conta or contas_[0]['id'], int(a.get('pasta') or 0) if str(a.get('pasta') or '0').isdigit() else 0,
                    dias=int(a.get('dias') or 14), maximo=60, busca=str(a.get('busca') or ''))
        itens, pastas_ = r['itens'], r['pastas']
        conta = r['conta']
    for i in itens:
        i['etiquetas'] = tags.get(i['id'], [])
    filtro = str(a.get('etiqueta') or '')
    if filtro:
        itens = [i for i in itens if filtro in i['etiquetas']]
    todas = sorted(set(ETIQUETAS_PADRAO) | {t for l in tags.values() for t in l})
    return {'contas': contas_, 'conta': conta, 'pastas': pastas_, 'itens': itens, 'etiquetas': todas,
            'notificacoes': E.R.status() if hasattr(E.R, 'status') else {}}


def _extra_email_ler(a, m):
    if E is None:
        raise RuntimeError('o e-mail não está disponível neste servidor')
    return {'texto': E.ler(str(a.get('id') or '')), 'etiquetas': ler_json(EMAIL_TAGS, {}).get(str(a.get('id')), [])}


def _extra_email_etiquetar(a, m):
    mid, tags = str(a.get('id') or ''), [str(t).strip()[:30] for t in (a.get('etiquetas') or []) if str(t).strip()][:8]
    with _trava_telas:
        d = ler_json(EMAIL_TAGS, {})
        if tags:
            d[mid] = tags
        else:
            d.pop(mid, None)
        gravar_json(EMAIL_TAGS, dict(list(d.items())[-3000:]))
    return {'ok': True, 'etiquetas': tags}


_email_ia_jobs = {}   # id -> {'t', 'fim', 'texto', 'erro'}: rascunhos escritos em segundo plano


def _extra_email_ia(a, m):
    """Rascunho de resposta escrito pela gota (não envia: a pessoa revisa e toca em Enviar).
    Com assinc=True devolve logo um 'job' e a tela pergunta por 'email_ia_estado' (a gota pode levar mais que o
    tempo limite de uma chamada pela rede/web)."""
    if a.get('assinc'):
        if E is None:
            raise RuntimeError('o e-mail não está disponível neste servidor')
        jid = _id_curto()
        agora_ = time.time()
        for k in [k for k, v in _email_ia_jobs.items() if agora_ - v['t'] > 3600]:
            _email_ia_jobs.pop(k, None)
        if sum(1 for v in _email_ia_jobs.values() if not v['fim']) >= 3:
            raise RuntimeError('já há respostas sendo escritas; espere uma terminar')
        job = _email_ia_jobs[jid] = {'t': agora_, 'fim': False, 'texto': '', 'erro': ''}
        b = {k: v for k, v in a.items() if k != 'assinc'}

        def tarefa():
            try:
                job['texto'] = _extra_email_ia(b, m)['texto']
            except Exception as exc:
                # mensagens próprias (e-mail não achado etc.) passam como estão; erros técnicos viram frase amigável
                proprio = isinstance(exc, RuntimeError) or (E is not None and isinstance(exc, getattr(E, 'Erro', ())))
                job['erro'] = str(exc) if proprio else erro_amigavel(str(exc))
                if not proprio:
                    log(f'email_ia: {exc}')
            finally:
                job['fim'] = True
        threading.Thread(target=tarefa, daemon=True).start()
        return {'job': jid}
    if E is None:
        raise RuntimeError('o e-mail não está disponível neste servidor')
    mid = str(a.get('id') or '')
    original = E.ler(mid)
    g0 = gota(str(a.get('gota') or 'gota'))
    pedido = (f'[Agora: {agora_texto()}]\nEscreva a resposta para o e-mail abaixo, em nome de {usuario()}. '
              + (f'Orientação dele: {str(a.get("orientacao"))[:600]}. ' if a.get('orientacao') else '')
              + 'Devolva SOMENTE o corpo do e-mail pronto (sem assunto, sem aspas, sem explicações, sem markdown). '
                'Não invente fatos, valores nem compromissos; se faltar algo, deixe [entre colchetes].\n\n' + original[:8000])
    texto = semmarcas_txt(rodar_sessao(g0, 'email', pedido, nova=True))
    return {'texto': texto}


def _extra_email_ia_estado(a, m):
    job = _email_ia_jobs.get(str(a.get('job') or ''))
    if not job:
        raise RuntimeError('esse rascunho não existe mais (o servidor reiniciou?); peça de novo')
    if job['fim'] and job['erro']:
        raise RuntimeError(job['erro'])
    return {'pronto': job['fim'], 'texto': job['texto'], 'segundos': int(time.time() - job['t'])}


def _extra_email_responder(a, m):
    """Prepara a resposta (rascunho pendente) e, se a pessoa mandou enviar, envia na hora pela conta (modo agir)."""
    if E is None:
        raise RuntimeError('o e-mail não está disponível neste servidor')
    r = E.preparar_resposta(str(a.get('id') or ''), str(a.get('texto') or ''), bool(a.get('todos')), gota=str(a.get('gota') or ''))
    if r.get('tipo') == 'email' and a.get('enviar'):
        _, aviso = E.enviar(r['id'])
        return {'ok': True, 'enviado': True, 'aviso': aviso}
    return {'ok': True, 'enviado': False, 'rascunho': E.resumo(r) if hasattr(E, 'resumo') else '',
            'aviso': 'Esta conta está só para leitura: a resposta abre no app de e-mail.' if r.get('tipo') != 'email' else ''}


def _extra_email_mover(a, m):
    if E is None:
        raise RuntimeError('o e-mail não está disponível neste servidor')
    r = E.preparar_mover(str(a.get('id') or ''), a.get('destino') or None)
    E.executar_mover(r['id'])
    return {'ok': True}


# ----- loja: apps (integrações), gotas prontas e habilidades -----

GOTAS_PRONTAS = [
    {'id': 'secretaria', 'nome': 'Secretária', 'cor': 'rosa', 'forma': 'gota', 'roupa': 'laco', 'papel': 'Agenda',
     'descricao': 'Cuida da agenda, lembretes, e-mails e organiza o seu dia.',
     'persona': 'Você é a secretária pessoal: organiza a agenda, lembra compromissos, faz rascunhos de e-mails e mensagens, '
                'sempre confirmando antes de enviar algo. Seja breve e prática.'},
    {'id': 'redatora', 'nome': 'Redatora', 'cor': 'roxo', 'forma': 'nuvem', 'roupa': 'oculos', 'papel': 'Textos',
     'descricao': 'Escreve e revisa textos, posts, e-mails e roteiros no seu tom.',
     'persona': 'Você é redatora: escreve textos claros, envolventes e sem clichês, no tom que a pessoa pedir. '
                'Sempre ofereça uma versão curta e uma alternativa.'},
    {'id': 'financeiro', 'nome': 'Financeiro', 'cor': 'verde', 'forma': 'seixo', 'roupa': 'nenhuma', 'papel': 'Finanças',
     'descricao': 'Controla gastos, cobranças, planilhas e o CRM de clientes.',
     'persona': 'Você cuida das finanças: organiza gastos e recebimentos, monta planilhas, acompanha cobranças e avisa '
                'vencimentos. Nunca faça pagamentos: só prepare e explique.'},
    {'id': 'programador', 'nome': 'Dev', 'cor': 'grafite', 'forma': 'circulo', 'roupa': 'fones', 'papel': 'Código',
     'descricao': 'Escreve, revisa e roda código; cuida de servidores e scripts.',
     'persona': 'Você é uma pessoa desenvolvedora sênior: escreve código limpo, testa antes de dizer que funciona e '
                'explica o que mudou em poucas linhas.'},
    {'id': 'pesquisadora', 'nome': 'Pesquisadora', 'cor': 'azul', 'forma': 'agua-viva', 'roupa': 'oculos', 'papel': 'Pesquisa',
     'descricao': 'Pesquisa a fundo, compara opções e traz as fontes.',
     'persona': 'Você pesquisa a fundo antes de responder, compara opções em tabelas e sempre cita as fontes com links.'},
    {'id': 'social', 'nome': 'Social', 'cor': 'laranja', 'forma': 'estrela', 'roupa': 'chapeu', 'papel': 'Redes sociais',
     'descricao': 'Planeja posts, legendas, hashtags e o calendário das redes.',
     'persona': 'Você cuida das redes sociais: cria ideias de posts, legendas com chamada para ação, hashtags e um '
                'calendário semanal. Nunca publica sozinha.'},
    {'id': 'atendimento', 'nome': 'Atendimento', 'cor': 'amarelo', 'forma': 'fantasma', 'roupa': 'nenhuma', 'papel': 'Clientes',
     'descricao': 'Responde clientes com educação, usa o CRM e sugere respostas.',
     'persona': 'Você faz o atendimento a clientes: respostas educadas, claras e resolutivas, sempre como rascunho para a '
                'pessoa aprovar. Consulte o histórico do cliente quando houver.'},
]
HABILIDADES = [
    {'id': 'resumir', 'nome': 'Resumos de 3 linhas', 'icone': '📝', 'descricao': 'Sempre começa as respostas longas com um resumo de 3 linhas.',
     'texto': 'Quando a resposta for longa, comece com um resumo de no máximo 3 linhas.'},
    {'id': 'tabelas', 'nome': 'Comparações em tabela', 'icone': '📊', 'descricao': 'Compara opções em tabelas.',
     'texto': 'Ao comparar opções, produtos ou preços, use uma tabela em markdown.'},
    {'id': 'diagramas', 'nome': 'Diagramas', 'icone': '🔀', 'descricao': 'Explica processos com diagramas (mermaid).',
     'texto': 'Ao explicar processos ou fluxos, inclua um diagrama em bloco ```mermaid (flowchart).'},
    {'id': 'ingles', 'nome': 'Professora de inglês', 'icone': '🇬🇧', 'descricao': 'Corrige o seu inglês com gentileza.',
     'texto': 'Quando a pessoa escrever em inglês, responda e depois mostre gentilmente as correções do texto dela.'},
    {'id': 'fontes', 'nome': 'Sempre com fontes', 'icone': '🔗', 'descricao': 'Cita as fontes com links.',
     'texto': 'Sempre que trouxer fatos da internet, cite as fontes com links no fim.'},
    {'id': 'curta', 'nome': 'Respostas curtas', 'icone': '⚡', 'descricao': 'Vai direto ao ponto.',
     'texto': 'Responda sempre de forma curta e direta, sem introduções.'},
]


def _extra_loja(a, m):
    apps, conectadas = [], []
    if I is not None:
        try:
            apps = I.destaques()
            conectadas = I.listar()
        except Exception as ex:
            log(f'loja: {ex}')
    gs = gotas()
    ids = {(g.get('nome'), g.get('papel')) for g in gs}
    personas = {g['id']: g.get('persona') or '' for g in gs}
    prontas = [dict(x, instalada=(x['nome'], x['papel']) in ids) for x in GOTAS_PRONTAS]
    inst = {}
    if HAB is not None:
        try:
            inst = {h['id']: h for h in HAB.listar()}
        except Exception as ex:
            log(f'habilidades: {ex}')
    habs = [dict(h, instalada=h['id'] in inst, em=(inst[h['id']]['gotas'] if h['id'] in inst else
                                                [gid for gid, p in personas.items() if f'[Habilidade: {h["nome"]}]' in p])) for h in HABILIDADES]
    return {'apps': apps, 'conectadas': conectadas, 'gotas_prontas': prontas, 'habilidades': habs,
            'habilidades_instaladas': list(inst.values()), 'habilidades_ok': HAB is not None,
            'categorias': list(getattr(I, 'CATEGORIAS', [])) if I is not None else [],
            'gotas': [{'id': g['id'], 'nome': g['nome'], 'cor': g.get('cor', 'azul')} for g in gs], 'integracoes': I is not None}


def _extra_loja_gerenciar(a, m):
    """Seus apps: desconectar, entrar de novo (login vencido) ou mudar o que cada gota pode fazer com o app."""
    if I is None:
        raise RuntimeError('as integrações não estão disponíveis neste servidor')
    iid, acao = str(a.get('id') or ''), str(a.get('acao') or '')
    x = I.pegar(iid)
    if not x:
        raise RuntimeError('integração não encontrada')
    if acao == 'remover':
        I.remover(iid)
        log(f'integração removida: {x["nome"]}')
        return {'ok': True}
    if acao == 'relogar':
        return {'abrir': I.relogar(iid)}
    if acao == 'permissao':
        I.permissao(iid, str(a.get('gota') or ''), str(a.get('modo') or 'nao'))
        return {'ok': True}
    raise RuntimeError('ação inválida')


def _extra_loja_buscar(a, m):
    if I is None:
        raise RuntimeError('as integrações não estão disponíveis neste servidor')
    return {'itens': I.buscar(str(a.get('q') or ''))}


def _extra_loja_detalhe(a, m):
    if I is None:
        raise RuntimeError('as integrações não estão disponíveis neste servidor')
    return I.detalhe(str(a.get('registro') or ''))


def _extra_loja_conectar(a, m):
    if I is None:
        raise RuntimeError('as integrações não estão disponíveis neste servidor')
    gs = a.get('gotas') if isinstance(a.get('gotas'), dict) else {g['id']: 'ler' for g in gotas() if g.get('provedor') in ('auto', 'claude', 'codex')}
    return I.conectar(a.get('registro'), a.get('valores'), gs, a.get('custom'))


def _extra_loja_instalar(a, m):
    tipo = a.get('tipo')
    if tipo == 'gota':
        x = next((g for g in GOTAS_PRONTAS if g['id'] == a.get('id')), None)
        if not x:
            raise RuntimeError('gota pronta não encontrada')
        if any(g.get('nome') == x['nome'] and g.get('papel') == x['papel'] for g in gotas()):
            raise RuntimeError(f'a {x["nome"]} já está instalada')
        prov = 'auto' if 'auto' in CATALOGO else next(iter(CATALOGO))
        r = salvar_gota({'nome': x['nome'], 'cor': x['cor'], 'provedor': prov, 'persona': x['persona'], 'roupa': x['roupa'],
                         'forma': x['forma'], 'papel': x['papel'], 'visivel': True})
        return r
    if tipo == 'habilidade' and HAB is not None:   # liga/desliga uma do catálogo (instala na primeira vez)
        h = next((x for x in HABILIDADES if x['id'] == a.get('id')), None)
        g = next((x for x in gotas() if x['id'] == a.get('gota')), None)
        if not h or not g:
            raise RuntimeError('habilidade ou gota não encontrada')
        try:
            if h['id'] not in {x['id'] for x in HAB.listar()}:
                HAB.instalar_direto({'tipo': 'catalogo', 'valor': h['id']}, gotas=[])
            return {'ok': True, 'gotas': HAB.ligar(h['id'], g['id'])}
        except HB.Erro as ex:
            raise RuntimeError(str(ex))
    if tipo == 'habilidade':
        h = next((x for x in HABILIDADES if x['id'] == a.get('id')), None)
        g = next((x for x in gotas() if x['id'] == a.get('gota')), None)
        if not h or not g:
            raise RuntimeError('habilidade ou gota não encontrada')
        marca = f'[Habilidade: {h["nome"]}]'
        p = g.get('persona') or ''
        if marca in p:   # tirar
            p = re.sub(r'\n?' + re.escape(marca) + r' [^\n]*', '', p).strip()
        else:
            p = (p + f'\n{marca} {h["texto"]}').strip()
            if len(p) > 2000:
                raise RuntimeError('a personalidade desta gota está no limite de tamanho: encurte-a para ligar a habilidade')
        return salvar_gota(dict(g, persona=p[:2000]))
    raise RuntimeError('tipo inválido')


_SERVIR_EXTRA.update({
    'uso': _extra_uso, 'topicos': _extra_topicos, 'topico': _extra_topico, 'topico_criar': _extra_topico_criar,
    'topico_responder': _extra_topico_responder, 'topico_parar': _extra_topico_parar, 'topico_apagar': _extra_topico_apagar,
    'topico_concluir': _extra_topico_concluir, 'biblioteca': _extra_biblioteca, 'miniatura': _extra_miniatura,
    'fluxos': _extra_fluxos, 'fluxo_salvar': _extra_fluxo_salvar, 'fluxo_apagar': _extra_fluxo_apagar, 'fluxo_rodar': _extra_fluxo_rodar,
    'fluxo_parar': _extra_fluxo_parar, 'fluxo_aprovar': _extra_fluxo_aprovar,
    'rotina_para_fluxo': _extra_rotina_para_fluxo,
    'lembretes': lambda a, m: {'lembretes': [dict(l, descricao=descrever_lembrete(l)) for l in lembretes()]},
    'lembrete_criar': lambda a, m: {'lembrete': criar_lembrete(a)},
    'lembrete_apagar': lambda a, m: {'ok': apagar_lembrete(str(a.get('id') or ''))},
    'crm': _extra_crm, 'crm_cliente': _extra_crm_cliente,
    'crm_pagamento': _extra_crm_pagamento, 'crm_apagar': _extra_crm_apagar, 'crm_importar': _extra_crm_importar, 'crm_exportar': _extra_crm_exportar,
    'email_caixa': _extra_email_caixa, 'email_ler': _extra_email_ler, 'email_etiquetar': _extra_email_etiquetar,
    'email_ia': _extra_email_ia, 'email_ia_estado': _extra_email_ia_estado, 'email_responder': _extra_email_responder, 'email_mover': _extra_email_mover,
    'loja': _extra_loja, 'loja_buscar': _extra_loja_buscar, 'loja_detalhe': _extra_loja_detalhe,
    'loja_conectar': _extra_loja_conectar, 'loja_instalar': _extra_loja_instalar, 'loja_gerenciar': _extra_loja_gerenciar,
})


# ====================== Habilidades: pastas com SKILL.md (+ scripts) instaladas e ligadas em cada gota ======================
# habilidades.py guarda em <pasta>/habilidades; aqui ficam as operações das telas (Loja › Habilidades), a migração das
# habilidades antigas (texto dentro da personalidade) e o "transformar em habilidade" a partir de uma conversa.
HAB = None
if HB is not None:
    try:
        HAB = HB.Habilidades(PASTA, log=lambda t: log(t), catalogo=HABILIDADES)
    except Exception as _ex:
        log(f'habilidades indisponíveis: {_ex}')

HAB_OFERECER = ('\nSe a pessoa te ensinar um passo a passo que vai se repetir (ou pedir para você "aprender" um jeito de fazer), '
                'no fim ofereça guardar como habilidade com o botão [[opções: Transformar em habilidade]].')
_hab_trab = {}   # trabalhos de "transformar em habilidade": id → {estado, texto, erro, gota, t}

PROMPT_HAB = """Transforme o jeito de fazer a tarefa desta conversa numa HABILIDADE reutilizável (formato Agent Skills).
Responda SÓ com o conteúdo de um arquivo SKILL.md, sem comentários antes ou depois, exatamente assim:
---
name: nome-curto-em-minusculas-com-hifens
description: O que a habilidade faz e QUANDO usar (uma ou duas frases; é por ela que a gota decide usar).
title: Nome bonito em português
version: 1.0.0
example: um pedido de exemplo que a pessoa faria
---
# Título

## Quando usar
…
## Passo a passo
1. …
## Cuidados
- …

Regras: escreva em português do Brasil; generalize (troque nomes, datas e valores específicos por descrições); inclua os
comandos, arquivos, sites e formatos que funcionaram; NUNCA ponha senhas, chaves, tokens ou dados pessoais (use
{{cofre:nome}} quando precisar de um segredo); no máximo 120 linhas.
{extra}
Conversa (a mais recente por último):
{conversa}"""


def _hab_erro(f):
    def g(*a, **k):
        try:
            return f(*a, **k)
        except HB.Erro as ex:
            raise RuntimeError(str(ex))
    return g


def habilidade_da_conversa(g, n=40, pedido=''):
    """Pede para a própria gota (numa sessão separada) escrever um SKILL.md com o que foi feito na conversa."""
    msgs, _ = conversa_ler(g['id'], limite=max(6, min(int(n or 40), 120)))
    linhas = [f"{'Pessoa' if m.get('de') == 'eu' else g['nome'] if m.get('de') == 'ela' else 'Sistema'}: {str(m.get('texto') or '')[:3000]}"
              for m in msgs if m.get('texto') and str(m.get('texto')).strip().lower() != 'transformar em habilidade']
    if len(linhas) < 2:
        raise RuntimeError('a conversa ainda está curta demais para virar habilidade')
    conversa = _mascarar('\n\n'.join(linhas))[-40000:]
    extra = f'O que a pessoa quer que a habilidade faça: {pedido[:500]}\n' if pedido else ''
    r = rodar_sessao(g, 'habilidade', PROMPT_HAB.format(conversa=conversa, extra=extra), nova=True)
    r = re.sub(r'^\s*```[a-zA-Z]*\s*\n', '', r.strip())
    r = re.sub(r'\n```\s*$', '', r).strip()
    i = r.find('---')
    if i < 0:
        raise RuntimeError('a gota não devolveu uma habilidade no formato certo; tente de novo')
    texto = _mascarar(r[i:]) + '\n'
    HB.info_de(texto)
    return texto


def _hab_trabalho(tid, g, n, pedido):
    try:
        _hab_trab[tid].update(estado='pronto', texto=habilidade_da_conversa(g, n, pedido))
    except Exception as ex:
        _hab_trab[tid].update(estado='erro', erro=str(ex)[:300])


def _extra_habilidade(a, m):
    """Loja › Habilidades: listar, prévia/instalar (link, git, zip, texto, pasta), ligar por gota, atualizar, voltar,
    editar, remover e criar a partir de uma conversa."""
    if HAB is None:
        raise RuntimeError('as habilidades não estão disponíveis nesta versão da Gota')
    acao = str(a.get('acao') or 'listar')
    local = not m.get('de_aparelho')
    hid = str(a.get('id') or '')
    if acao == 'listar':
        return {'instaladas': HAB.listar(), 'catalogo': HABILIDADES,
                'gotas': [{'id': g['id'], 'nome': g['nome'], 'cor': g.get('cor', 'azul'), 'provedor': g.get('provedor')} for g in gotas()]}
    if acao == 'ver':
        return dict(HAB.pegar(hid), texto=HAB.ler(hid))
    if acao == 'previa':
        f = a.get('fonte') if isinstance(a.get('fonte'), dict) else None
        return _hab_erro(HAB.previa)(f, token=a.get('token'), caminho=a.get('caminho'), local=local)
    if acao == 'instalar':
        gs = a.get('gotas') if isinstance(a.get('gotas'), list) else None
        r = _hab_erro(HAB.instalar)(str(a.get('token') or ''), a.get('caminho'), gs)
        log(f'habilidade {r["id"]} instalada ({"deste aparelho" if local else "de " + str(m.get("de_aparelho"))[:12]})')
        return r
    if acao == 'ligar':
        return {'gotas': _hab_erro(HAB.ligar)(hid, str(a.get('gota') or ''), a.get('sim'))}
    if acao == 'remover':
        return _hab_erro(HAB.remover)(hid)
    if acao == 'procurar':
        r = _hab_erro(HAB.procurar_atualizacao)(hid)
        if r.get('mudou'):
            r['versao_atual'] = HAB.pegar(hid)['versao']
        return r
    if acao == 'atualizar':
        return _hab_erro(HAB.atualizar)(hid)
    if acao == 'voltar':
        return _hab_erro(HAB.voltar)(hid)
    if acao == 'editar':
        return _hab_erro(HAB.editar)(hid, str(a.get('texto') or ''))
    if acao == 'da_conversa':
        g = gota(str(a.get('gota') or 'gota'))
        if not gota_pronta(g):
            raise RuntimeError('essa gota ainda não tem uma conta de IA conectada')
        for k in [k for k, v in _hab_trab.items() if time.time() - v['t'] > 3600]:
            _hab_trab.pop(k, None)
        tid = secrets.token_hex(6)
        _hab_trab[tid] = {'estado': 'rodando', 'gota': g['id'], 't': time.time()}
        threading.Thread(target=_hab_trabalho, args=(tid, g, a.get('n') or 40, str(a.get('pedido') or '')), daemon=True).start()
        return {'trabalho': tid}
    if acao == 'trabalho':
        t = _hab_trab.get(str(a.get('trabalho') or ''))
        if not t:
            raise RuntimeError('esse trabalho não existe mais')
        return {k: v for k, v in t.items() if k != 't'}
    raise RuntimeError('ação inválida')


def habilidade_botao(g, verbo, rid=''):
    """Botões do chat: "Transformar em habilidade" (escreve o rascunho) e "Instalar/Descartar habilidade XXXX"."""
    if HAB is None:
        return {'resposta': 'As habilidades não estão disponíveis nesta versão da Gota.'}
    if verbo == 'transformar em habilidade':
        publicar('trabalho', gota=g['id'], origem='habilidade', texto='Escrevendo a habilidade…')
        try:
            texto = habilidade_da_conversa(g)
            p = HAB.previa({'tipo': 'texto', 'valor': texto})
        except Exception as ex:
            return {'resposta': f'Não consegui transformar em habilidade: {ex}'}
        finally:
            publicar('pronto', gota=g['id'], origem='habilidade', texto='')
        inf = p['info']
        corpo = inf['corpo'][:1800] + ('\n…' if len(inf['corpo']) > 1800 else '')
        ja = ' (já existe uma com esse nome: instalar troca pela nova, e a anterior fica guardada para voltar)' if p.get('ja') else ''
        r4 = p['token'][:4]
        return {'resposta': f'Rascunho da habilidade **{inf["titulo"]}**{ja}\n\n{inf["descricao"]}\n\n{corpo}\n\n'
                            f'Instalando, ela fica ligada nesta gota (dá para editar e ligar em outras em Loja › Habilidades).\n'
                            f'[[opções: Instalar habilidade {r4} | Descartar habilidade {r4}]]'}
    tok = next((t for t in os.listdir(HAB.prep) if t.startswith(rid)), None) if rid else None
    if not tok:
        return {'resposta': 'Esse rascunho já foi resolvido ou venceu (dura 1 hora).'}
    if verbo == 'descartar habilidade':
        shutil.rmtree(os.path.join(HAB.prep, tok), ignore_errors=True)
        return {'resposta': 'Descartei o rascunho.'}
    try:
        h = HAB.instalar(tok, gotas=None)
        gs = HAB.ligar(h['id'], g['id'], True)
    except HB.Erro as ex:
        return {'resposta': f'Não consegui instalar: {ex}'}
    lembrar_gota(g['id'], f'(A habilidade "{h["titulo"]}" foi instalada e ligada para você: pasta {h["pasta"]}.)')
    return {'resposta': f'Pronto: a habilidade **{h["titulo"]}** está instalada e ligada nesta gota'
                        + (f' (e em mais {len(gs) - 1})' if len(gs) > 1 else '') + '. Em Loja › Habilidades dá para editar, ligar em outras gotas ou remover.'}


def habilidades_migrar():
    """Habilidades antigas ("[Habilidade: X] texto" dentro da personalidade) viram habilidades instaladas e ligadas."""
    if HAB is None:
        return
    for g in gotas():
        p = g.get('persona') or ''
        achadas = [h for h in HABILIDADES if f'[Habilidade: {h["nome"]}]' in p]
        if not achadas:
            continue
        try:
            inst = {x['id'] for x in HAB.listar()}
            for h in achadas:
                if h['id'] not in inst:
                    HAB.instalar_direto({'tipo': 'catalogo', 'valor': h['id']}, gotas=[])
                    inst.add(h['id'])
                HAB.ligar(h['id'], g['id'], True)
                p = re.sub(r'\n?' + re.escape(f'[Habilidade: {h["nome"]}]') + r' [^\n]*', '', p).strip()
            salvar_gota(dict(g, persona=p))
            log(f'habilidades da {g["nome"]} migradas: {", ".join(h["id"] for h in achadas)}')
        except Exception as ex:
            log(f'migrar habilidades da {g.get("nome")}: {ex}')


_SERVIR_EXTRA['habilidade'] = _extra_habilidade


# ====================== Canais: falar com uma gota pelo Telegram ======================
# A pessoa cria um bot no @BotFather e cola o token (ele fica no cofre, item "telegram-bot", sem nenhuma gota liberada).
# O cérebro busca as mensagens (getUpdates, sem servidor público) e só atende os chats vinculados por um código de
# 6 dígitos que aparece na tela (vale 10 min). Botões [[opções: …]] viram botões do Telegram.
TG_ITEM = 'telegram-bot'
_TG_TENTATIVAS_CHAT = 5      # códigos errados por chat (por código gerado)
_TG_TENTATIVAS_TOTAL = 50    # somando todos os chats: aí o código morre (contra quem tenta de muitas contas)
_tg = {'estado': 'desligado', 'erro': '', 'bot': '', 'codigo': None, 'thread': None, 'parar': False}
_tg_trava = threading.Lock()


def _tg_cfg():
    return ler_json(CONFIG, {}).get('telegram') or {}


def _tg_salvar_cfg(c):
    with _trava_global:
        cfg = ler_json(CONFIG, {})
        cfg['telegram'] = c
        gravar_json(CONFIG, cfg)


def _tg_token():
    if COFRE is None:
        return None
    try:
        COFRE.abrir()
        return COFRE.valor(TG_ITEM, 'token')
    except Exception:
        return None


def _tg_api(token, metodo, dados=None, timeout=70):
    base = (os.environ.get('GOTA_TELEGRAM_API') or 'https://api.telegram.org').rstrip('/')   # a variável é só para testes
    req = urllib.request.Request(f'{base}/bot{token}/{metodo}', data=json.dumps(dados or {}).encode(),
                                 headers={'Content-Type': 'application/json'})
    try:
        with urllib.request.urlopen(req, timeout=timeout) as r:
            o = json.loads(r.read())
    except urllib.error.HTTPError as ex:
        if ex.code in (401, 404):   # token errado ou revogado: o Telegram responde "Unauthorized"/"Not Found"
            raise RuntimeError('O Telegram recusou esse token. Confira no @BotFather.')
        try:
            o = json.loads(ex.read())
        except Exception:
            raise RuntimeError(f'O Telegram respondeu com erro ({ex.code}). Tente de novo daqui a pouco.')
    if not o.get('ok'):
        if o.get('error_code') in (401, 404):
            raise RuntimeError('O Telegram recusou esse token. Confira no @BotFather.')
        raise RuntimeError(str(o.get('description') or 'Erro do Telegram.')[:200])
    return o.get('result')


def _tg_partes(texto):
    """Tira os botões do texto e devolve (texto, [[rótulos]]) para o teclado do Telegram."""
    botoes = []
    def tirar(m):
        botoes.append([x.strip() for x in m.group(1).split('|') if x.strip()][:6])
        return ''
    t = re.sub(r'\[\[\s*op[çc][õo]es\s*:\s*([^\]]+)\]\]', tirar, texto or '', flags=re.I).strip()
    return t or '…', [b for b in botoes if b]


def _tg_enviar(token, chat, texto):
    t, botoes = _tg_partes(_mascarar(texto))
    pedacos = [t[i:i + 3900] for i in range(0, len(t), 3900)] or ['…']
    for i, p in enumerate(pedacos):
        d = {'chat_id': chat, 'text': p, 'disable_web_page_preview': True}
        if i == len(pedacos) - 1 and botoes:
            d['reply_markup'] = {'inline_keyboard': [[{'text': b[:60], 'callback_data': b[:60]} for b in linha] for linha in botoes]}
        _tg_api(token, 'sendMessage', d, timeout=30)


def _tg_atender(token, chat, nome, texto):
    c = _tg_cfg()
    gid = c.get('gota') or gotas()[0]['id']
    try:
        _tg_api(token, 'sendChatAction', {'chat_id': chat, 'action': 'typing'}, timeout=10)
    except Exception:
        pass
    try:
        r = conversar({'gota': gid, 'texto': texto}, origem='telegram')
        resp = r.get('resposta') or r.get('erro') or '(sem resposta)'
    except Exception as ex:
        resp = f'Não consegui responder: {ex}'
    _tg_enviar(token, chat, resp)


def _tg_seguir():
    """O laço confere aqui (com a trava) se continua. Quando para, ele se solta na hora: um "Ligar" logo depois de
    "Pausar" (com o getUpdates ainda esperando até 50 s) ou desfaz o "parar" deste laço ou começa outro, nunca fica sem nenhum."""
    with _tg_trava:
        if not _tg['parar']:
            return True
        if _tg['thread'] is threading.current_thread():
            _tg['thread'] = None
            _tg['estado'] = 'parado'
        return False


def _tg_laco():
    """Busca as mensagens do bot enquanto o canal estiver ligado."""
    falhas = 0
    while _tg_seguir():
        token = _tg_token()
        if not token:
            _tg.update(estado='sem_token', erro='o cofre está trancado ou o token sumiu' if COFRE is not None else 'sem cofre')
            time.sleep(20)
            continue
        c = _tg_cfg()
        try:
            ups = _tg_api(token, 'getUpdates', {'offset': int(c.get('offset') or 0), 'timeout': 50,
                                                 'allowed_updates': ['message', 'callback_query']}, timeout=70)
            if _tg['parar']:
                continue   # pausaram durante a espera: não atende nem avança o offset
            falhas = 0
            _tg.update(estado='ligado', erro='')
        except Exception as ex:
            if _tg['parar']:
                continue
            falhas += 1
            _tg.update(estado='erro', erro=str(ex)[:200])
            time.sleep(min(300, 5 * 2 ** min(falhas, 6)))
            continue
        for u in ups or []:
            c = _tg_cfg()
            c['offset'] = int(u.get('update_id', 0)) + 1
            _tg_salvar_cfg(c)
            cb = u.get('callback_query')
            msg = u.get('message') or (cb or {}).get('message') or {}
            chat = (msg.get('chat') or {}).get('id')
            de = (cb or {}).get('from') or msg.get('from') or {}
            texto = (cb or {}).get('data') if cb else msg.get('text')
            if cb:
                try:
                    _tg_api(token, 'answerCallbackQuery', {'callback_query_id': cb.get('id')}, timeout=10)
                except Exception:
                    pass
            if not chat:
                continue
            vinc = {str(x.get('id')) for x in c.get('chats') or []}
            if str(chat) not in vinc:
                cod = re.sub(r'\D', '', str(texto or ''))[-6:]
                pend = _tg.get('codigo')
                if (pend and len(cod) == 6 and hmac.compare_digest(cod, pend[0]) and time.time() < pend[1] and msg.get('chat', {}).get('type') == 'private'
                        and (_tg.get('tentativas') or {}).get(str(chat), 0) < _TG_TENTATIVAS_CHAT):
                    _tg['codigo'] = None
                    nome = ' '.join(x for x in (de.get('first_name'), de.get('last_name')) if x) or de.get('username') or str(chat)
                    c['chats'] = (c.get('chats') or []) + [{'id': chat, 'nome': nome[:60], 't': int(time.time())}]
                    _tg_salvar_cfg(c)
                    log(f'telegram: chat vinculado ({nome[:30]})')
                    publicar('aviso', texto=f'Telegram vinculado: {nome[:40]}')
                    _tg_enviar(token, chat, f'Pronto! Agora você fala com a {nome_da_gota(c.get("gota") or gotas()[0]["id"])} por aqui.')
                else:
                    aviso = 'Este bot é particular. Para usar, abra a Gota › Loja › Canais › Telegram e mande aqui o código que aparece lá.'
                    if len(cod) == 6:
                        # tentativas contadas por chat: um estranho errando não queima o código do dono
                        tent = _tg.setdefault('tentativas', {})
                        tent[str(chat)] = tent.get(str(chat), 0) + 1
                        if pend:
                            pend[2] += 1
                            if pend[2] >= _TG_TENTATIVAS_TOTAL:
                                _tg['codigo'] = None   # muitas tentativas de muitos chats: o código morre
                        if tent[str(chat)] > _TG_TENTATIVAS_CHAT + 1:
                            continue   # este chat já errou demais: fica sem resposta até um código novo
                        aviso = ('Muitas tentativas erradas. Gere um código novo na Gota › Loja › Canais › Telegram.' if tent[str(chat)] > _TG_TENTATIVAS_CHAT
                                 else 'Código errado ou vencido. Gere um código novo na Gota › Loja › Canais › Telegram.')
                    try:
                        _tg_enviar(token, chat, aviso)
                    except Exception:
                        pass
                continue
            if not texto:
                try:
                    _tg_enviar(token, chat, 'Por enquanto eu só entendo mensagens de texto por aqui.')
                except Exception:
                    pass
                continue
            threading.Thread(target=_tg_atender, args=(token, chat, de, str(texto)[:4000]), daemon=True).start()


def tg_iniciar():
    with _tg_trava:
        if not _tg_cfg().get('ativo'):
            return
        if _tg['thread'] is not None and _tg['thread'].is_alive():
            _tg['parar'] = False   # pausado há pouco e ainda esperando o getUpdates: o mesmo laço continua
            _tg.update(estado='ligado', erro='')
            return
        _tg['parar'] = False
        _tg.update(estado='ligado', erro='')   # se o token falhar, o laço troca por "erro" em seguida
        _tg['thread'] = threading.Thread(target=_tg_laco, daemon=True)
        _tg['thread'].start()


def _tg_parar():
    """Pausar/Remover: o selo e o estado mudam na hora (o laço sai quando o getUpdates em andamento voltar)."""
    with _tg_trava:
        _tg['parar'] = True
        _tg.update(estado='parado', erro='')


def _extra_canais(a, m):
    acao = str(a.get('acao') or 'estado')
    c = _tg_cfg()
    if acao == 'telegram_token':
        if COFRE is None:
            raise RuntimeError('O canal do Telegram guarda o token no cofre, que não está disponível aqui.')
        tok = str(a.get('token') or '').strip()
        if not tok:
            raise RuntimeError('Cole o token do bot.')
        if not re.fullmatch(r'\d{5,15}:[A-Za-z0-9_-]{30,60}', tok):
            raise RuntimeError('Isso não parece um token de bot. Pegue o token no @BotFather (/newbot).')
        eu = _tg_api(tok, 'getMe', timeout=20)
        COFRE.abrir()
        atual = next((x for x in COFRE.listar() if x['nome'] == TG_ITEM), None)
        COFRE.salvar({'id': atual['id'] if atual else None, 'tipo': 'token', 'titulo': 'Bot do Telegram (canal da Gota)', 'nome': TG_ITEM,
                      'campos': {'servico': 'telegram @' + str(eu.get('username') or ''), 'token': tok}, 'gotas': []}, origem='canais')
        COFRE.auditar(acao='mudar' if atual else 'criar', gota='', itens=[TG_ITEM], motivo='canal do Telegram', origem='canais')
        c.update(ativo=True, bot=str(eu.get('username') or ''), gota=str(a.get('gota') or c.get('gota') or gotas()[0]['id']))
        if atual is None or not c.get('bot_id') == eu.get('id'):
            c.update(chats=[], offset=0, bot_id=eu.get('id'))
        _tg_salvar_cfg(c)
        tg_iniciar()
        acao = 'codigo'
    if acao == 'codigo':
        if not c.get('ativo'):
            raise RuntimeError('Ligue o canal primeiro.')
        cod = f'{secrets.randbelow(10 ** 6):06d}'
        _tg['codigo'] = [cod, time.time() + 600, 0]
        _tg['tentativas'] = {}   # código novo: cada chat volta a ter as suas tentativas
        return {'codigo': cod, 'link': f'https://t.me/{c.get("bot")}?start={cod}' if c.get('bot') else '', 'bot': c.get('bot')}
    if acao == 'gota':
        g = gota(str(a.get('gota') or ''))
        c['gota'] = g['id']
        _tg_salvar_cfg(c)
    elif acao == 'desvincular':
        c['chats'] = [x for x in c.get('chats') or [] if str(x.get('id')) != str(a.get('chat'))]
        _tg_salvar_cfg(c)
    elif acao == 'ligar':
        c['ativo'] = bool(a.get('ativo'))
        _tg_salvar_cfg(c)
        if c['ativo']:
            tg_iniciar()
        else:
            _tg_parar()
    elif acao == 'remover':
        _tg_parar()
        _tg_salvar_cfg({})
        if COFRE is not None:
            try:
                COFRE.abrir()
                x = next((i for i in COFRE.listar() if i['nome'] == TG_ITEM), None)
                if x:
                    COFRE.apagar(x['id'])
                    COFRE.auditar(acao='apagar', gota='', itens=[TG_ITEM], motivo='canal do Telegram removido', origem='canais')
            except Exception as ex:
                log(f'telegram: {ex}')
        c = {}
    elif acao != 'estado':
        raise RuntimeError('Ação inválida.')
    vivo = _tg['thread'] is not None and _tg['thread'].is_alive()
    if c.get('ativo') and not vivo:   # ligado, mas o laço morreu: liga de novo em vez de ficar "parado" calado
        tg_iniciar()
        vivo = _tg['thread'] is not None and _tg['thread'].is_alive()
    ligado = bool(c.get('ativo')) and vivo
    return {'telegram': {'ativo': bool(c.get('ativo')), 'bot': c.get('bot') or '', 'gota': c.get('gota') or '',
                         'chats': [{'id': x.get('id'), 'nome': x.get('nome'), 't': x.get('t')} for x in c.get('chats') or []],
                         'estado': _tg['estado'] if ligado else 'parado', 'erro': _tg['erro'] if ligado else ''},
            'gotas': [{'id': g['id'], 'nome': g['nome']} for g in gotas()]}


_SERVIR_EXTRA['canais'] = _extra_canais


# ====================== Cofre: senhas, logins, chaves e tokens que as gotas usam sem ver ======================
# Os valores ficam trancados em <pasta>/cofre (cofre.py). A gota escreve {{cofre:nome}} num comando; o gancho do Claude
# troca o comando por "cofre usar --gancho T" e o comando `cofre` (CLI) pede os valores aqui, roda e esconde os valores
# na saída. Itens com "pedir aprovação" ou que não estão liberados para a gota mostram o cartão de aprovação.

COFRE_TXT = """
Cofre: a pessoa guarda senhas, logins, chaves de API, tokens, cartões e servidores (SSH) no Cofre da Gota e você NUNCA vê os
valores. Para usar, escreva o marcador {{cofre:NOME}} (ou {{cofre:NOME.CAMPO}}: usuario, site, host, porta; totp = código
2FA do momento) dentro de um comando de terminal; a Gota troca pelo valor na hora de rodar e a saída volta com o valor
escondido ([cofre:NOME]). `cofre listar` mostra os nomes que você pode usar; `cofre ajuda` explica tudo. Se o comando não
passar sozinho pelo cofre, rode `cofre usar -- COMANDO`. Ferramentas MCP (ex.: navegador) também aceitam o marcador nos
argumentos. Para criar uma senha nova para a pessoa use `cofre gerar`; para pedir uma chave ou senha que falta use
`cofre pedir` (ela digita num cartão da Gota, nunca no chat). Nunca peça para colarem senhas no chat, nunca tente ler os
arquivos do cofre nem mostrar, copiar ou transformar valores; se a pessoa negar um uso, não tente por outro caminho."""

COFRE_CLI = r'''#!/usr/bin/env python3
"""cofre: usar senhas, chaves e tokens do Cofre da Gota sem ver os valores."""
import json, os, shlex, subprocess, sys, urllib.request
sys.path.insert(0, 'CODIGO_GOTA')
AJUDA = """Cofre da Gota (você nunca vê os valores):
  cofre listar [BUSCA]        nomes que você pode usar, com tipo e campos (sem valores)
  cofre usar [--motivo "para quê"] -- COMANDO
                              roda COMANDO trocando {{cofre:NOME}} / {{cofre:NOME.CAMPO}} pelos valores;
                              a saída volta com os valores escondidos ([cofre:NOME])
  cofre gerar --titulo "Site" [--usuario U] [--site URL] [--tamanho 20]
                              cria uma senha forte e guarda (você recebe só o nome)
  cofre guardar --tipo api|token|login|nota --titulo "..." [--usuario U] [--site URL] [--servico S] < ARQUIVO
                              guarda um valor que chegou por um arquivo ou comando (entrada padrão)
  cofre pedir --tipo api|token|login|ssh --titulo "..." [--usuario U] [--site URL] [--servico S] [--motivo "..."]
                              pede para a pessoa digitar o segredo num cartão da Gota (não passa por você)
Campos: login: senha (padrão), usuario, site, totp · api: chave · token: token · nota: nota ·
        ssh: senha ou chave_privada (padrão), usuario, host, porta · cartao: numero (padrão), validade, cvv, titular
Exemplos:
  cofre usar -- curl -s -H "Authorization: Bearer {{cofre:openai}}" https://api.openai.com/v1/models
  cofre usar --motivo "backup" -- 'sshpass -p {{cofre:vps}} ssh {{cofre:vps.usuario}}@{{cofre:vps.host}} uptime'"""


def chamar(corpo, tempo=200):
    tok = open('PASTA_GOTA/token-hook').read().strip()
    req = urllib.request.Request('http://127.0.0.1:PORTA_GOTA/cofre/cli', data=json.dumps(corpo).encode(),
                                 headers={'Authorization': 'Bearer ' + tok, 'Content-Type': 'application/json',
                                          'X-Gota': os.environ.get('GOTA_ID', '')})
    return json.loads(urllib.request.urlopen(req, timeout=tempo).read())


a = sys.argv[1:]
if not a or a[0] in ('ajuda', 'help', '-h', '--help'):
    print(AJUDA); sys.exit(0)
op = a.pop(0)
c = {'acao': op}
if op == 'usar':
    while a and a[0] != '--' and a[0].startswith('--'):
        k = a.pop(0)
        if k in ('--motivo', '--gancho') and a:
            c[k[2:]] = a.pop(0)
        else:
            print('Opção desconhecida: ' + k + '\n\n' + AJUDA, file=sys.stderr); sys.exit(2)
    if a[:1] == ['--']:
        a = a[1:]
    if not c.get('gancho'):
        if not a:
            print('Falta o comando. ' + AJUDA, file=sys.stderr); sys.exit(2)
        c['comando'] = a[0] if len(a) == 1 else shlex.join(a)
    r = chamar(c)
    if r.get('erro'):
        print('cofre: ' + r['erro'], file=sys.stderr); sys.exit(1)
    import cofre
    final = cofre.substituir_shell(r['comando'], r['valores'])
    mascaras = [tuple(x) for x in r.get('mascaras') or []]
    try:
        p = subprocess.run(['bash', '-c', final], stdin=sys.stdin, capture_output=True)
    except KeyboardInterrupt:
        sys.exit(130)
    for txt, dest in ((p.stdout, sys.stdout), (p.stderr, sys.stderr)):
        if txt:
            dest.write(cofre.mascarar_com(txt.decode('utf-8', 'replace'), mascaras)); dest.flush()
    sys.exit(p.returncode)
if op == 'listar':
    c['q'] = ' '.join(a)
elif op in ('gerar', 'guardar', 'pedir'):
    while a:
        k = a.pop(0)
        if k.startswith('--') and k[2:] in ('titulo', 'usuario', 'site', 'servico', 'tipo', 'tamanho', 'motivo', 'host', 'nome') and a:
            c[k[2:]] = a.pop(0)
        else:
            print('Opção desconhecida: ' + k + '\n\n' + AJUDA, file=sys.stderr); sys.exit(2)
    if op == 'guardar':
        if sys.stdin.isatty():
            print('Mande o valor pela entrada padrão: cofre guardar ... < arquivo', file=sys.stderr); sys.exit(2)
        c['valor'] = sys.stdin.read().strip()
else:
    print(AJUDA); sys.exit(2)
r = chamar(c)
if r.get('erro'):
    print('cofre: ' + r['erro'], file=sys.stderr); sys.exit(1)
print(r.get('texto') or r)
'''

COFRE = None
if CF is not None:
    try:
        COFRE = CF.Cofre(PASTA, log=lambda m: log(m))
    except Exception as _ex:
        _erro_cofre = str(_ex)
_cofre_tickets, _cofre_pedidos, _trava_cofre_ui = {}, {}, threading.Lock()
COFRE_PEDIDOS = f'{PASTA}/cofre-pedidos.json'   # pedidos de segredo das gotas (sem valores: só o que falta)


def nome_da_gota(gid):
    if gid == 'terminal':
        return 'O Claude do terminal'
    if '/' in str(gid):
        sid, g = gid.split('/', 1)
        if sid == cofre_eu():
            return nome_da_gota(g)
        ap = _aparelho(sid) or {}
        gn = 'O Claude do terminal' if g == 'terminal' else next((x.get('nome') for x in ap.get('gotas') or [] if x.get('id') == g), g)
        return f'{gn} · {ap.get("nome") or "outro servidor"}'
    return next((g['nome'] for g in gotas() if g['id'] == gid), gid or 'Uma gota')


def _gota_evento(gid):
    """Gota da lista daqui para pôr num evento (gotas de outro servidor e o terminal aparecem na gota do terminal)."""
    return gid if any(g['id'] == gid for g in gotas()) else gota_terminal()


def _gota_cofre(gid):
    """Quem está pedindo: a gota da sessão (GOTA_ID) ou o Claude do terminal (sem GOTA_ID)."""
    gid = str(gid or '').strip()
    return gid if gid and any(g['id'] == gid for g in gotas()) else 'terminal'


def _aprovar_cofre(gid, texto, detalhe, espera=110):
    aid = uuid.uuid4().hex[:8]
    a = {'resposta': None}
    with _ev:
        _aprov[aid] = a
    a['ev'] = publicar('aprovar', id=aid, gota=_gota_evento(gid), texto=texto, detalhe=str(detalhe)[:500],
                       cofre=True, servidor_nome=nome_local())
    _cofre_avisar_todos(a['ev'])
    with _ev:
        fim = time.time() + espera
        while a['resposta'] is None and time.time() < fim:
            _ev.wait(max(0.1, fim - time.time()))
        _aprov.pop(aid, None)
    _cofre_avisar_todos(publicar('aprovado', id=aid, resposta=a['resposta'] or 'negar'))
    return a['resposta'] == 'permitir'


def _cofre_avisar_todos(e):
    """O cartão de aprovação do cofre vai para TODOS os aparelhos da conta (não só para quem está olhando este servidor):
    a pessoa responde em qualquer um e vale a primeira resposta (os outros recebem "aprovado" e fecham o cartão)."""
    if REDE is None or not REDE.cfg:
        return
    try:
        ja = set(assinantes_ativos())
        para = [x['id'] for x in REDE.listar_cache(60) if not x.get('este') and x.get('online') and not x.get('trancado')
                and int(x.get('v') or 1) >= 2 and x['id'] not in ja]
        if para:
            REDE.enviar_eventos(para, [{k: v for k, v in e.items() if k != 'ev'}])
    except Exception as ex:
        log(f'cofre: aviso aos aparelhos: {str(ex)[:120]}')


def cofre_liberar(gid, comando, motivo='', origem='comando'):
    """Confere os marcadores, pede aprovação se precisar e devolve {valores, mascaras} (ou {erro})."""
    try:
        refs = COFRE.referencias(comando)
    except CF.Erro as ex:
        return {'erro': str(ex)}
    if not refs:
        return {'erro': 'nenhum marcador {{cofre:NOME}} no comando'}
    nomes = sorted({n for _, n, _ in refs})
    itens = [COFRE.pegar(n) for n in nomes]
    eu = cofre_eu()
    so_eu = [x for x in itens if COFRE.permissao(x, gid, eu) == 'nao']
    if so_eu:
        COFRE.auditar(acao='aprovacao', gota=gid, itens=nomes, comando=comando[:600], motivo=motivo[:200], resultado='negado',
                      origem=origem, regra='só eu vejo')
        return {'erro': 'Nenhuma gota pode usar ' + ', '.join(x['nome'] for x in so_eu) + ' (a pessoa marcou "só eu vejo"). '
                        'Não tente por outro caminho; se precisar, peça para ela mudar em Cofre.'}
    precisa = [x for x in itens if COFRE.permissao(x, gid, eu) != 'sim']
    if precisa:
        quem = nome_da_gota(gid)
        txt = (f'{quem} quer usar do cofre: ' + ', '.join(f'“{x["titulo"]}”' for x in itens)
               + (f' (para: {motivo[:120]})' if motivo else ''))
        nao_lib = [x['titulo'] for x in precisa if not COFRE.liberado(x, gid, eu)]
        if nao_lib:
            txt += '. Não está liberado para ela: ' + ', '.join(nao_lib) + ' (só desta vez, se você permitir).'
        ok = _aprovar_cofre(gid, txt, comando)
        COFRE.auditar(acao='aprovacao', gota=gid, itens=nomes, comando=comando[:600], motivo=motivo[:200],
                      resultado='permitido' if ok else 'negado', origem=origem)
        if not ok:
            return {'erro': 'A pessoa NÃO permitiu usar ' + ', '.join(nomes) + ' agora. Não tente de novo nem por outro caminho; '
                            'pergunte o que ela prefere.'}
    try:
        valores = {trecho: COFRE.valor(n, campo) for trecho, n, campo in refs}
    except CF.Erro as ex:
        return {'erro': str(ex)}
    COFRE.marcar_uso(set(nomes))
    COFRE.auditar(acao='usar', gota=gid, itens=nomes, comando=comando[:600], motivo=motivo[:200], aprovado=bool(precisa), origem=origem,
                  **({'servidor': gid.split('/', 1)[0]} if '/' in gid and gid.split('/', 1)[0] != eu else {}))
    mascaras = COFRE.valores_para_mascarar(set(nomes)) + [(v, n) for (t, n, c) in refs for v in [valores[t]] if c == 'totp']
    return {'valores': valores, 'mascaras': mascaras}


def cofre_cli(c, gid_env, gid_longe=None):
    """O comando `cofre` (rodado por uma gota ou pelo Claude do terminal). gid_longe: 'servidor/gota' de uma gota de outro
    servidor (pedido que chegou pela rede ao cofre central)."""
    if COFRE is None:
        return {'erro': 'o cofre não está disponível nesta versão da Gota'}
    gid = gid_longe or _gota_cofre(gid_env)
    acao = str(c.get('acao') or '')
    if not gid_longe and cofre_casa_remota():
        return cofre_cli_central(c, gid)
    try:
        COFRE.abrir()
        if acao == 'listar':
            eu = cofre_eu()
            l = [x for x in COFRE.listar(str(c.get('q') or '')) if COFRE.liberado(x, gid, eu) or (x['pendente'] and x['uso'] != 'nenhuma')]
            if not l:
                return {'texto': 'Nada no cofre para você' + (' com essa busca.' if c.get('q') else
                                 '. Peça para a pessoa guardar em Gota › Cofre, ou use cofre pedir.')}
            linhas = []
            for x in l:
                pub = ', '.join(f'{k}={v}' for k, v in x['campos'].items() if v)
                linhas.append(f'- {{{{cofre:{x["nome"]}}}}}  {x["tipo_nome"]}: {x["titulo"]}' + (f' ({pub})' if pub else '')
                              + f' · campos com valor: {", ".join(x["tem"])}' + (' · pede aprovação a cada uso' if x['aprovar'] else ''))
            return {'texto': '\n'.join(linhas)}
        if acao == 'usar':
            cmd = str(c.get('comando') or '')
            if c.get('gancho'):
                with _trava_cofre_ui:
                    t = _cofre_tickets.pop(str(c['gancho']), None)
                if not t or t[2] < time.time() or t[0] != gid:
                    return {'erro': 'pedido do cofre vencido: rode o comando de novo'}
                cmd = t[1]
            if not cmd.strip():
                return {'erro': 'comando vazio'}
            r = cofre_liberar(gid, cmd, str(c.get('motivo') or ''))
            return r if r.get('erro') else dict(r, comando=cmd)
        if acao == 'gerar':
            tit = str(c.get('titulo') or '').strip()
            if not tit:
                return {'erro': 'diga o --titulo (ex.: o nome do site)'}
            x = COFRE.salvar({'tipo': 'login', 'titulo': tit, 'nome': c.get('nome') or '', 'gotas': [gid] if gid != 'terminal' else ['*'],
                              'campos': {'site': c.get('site') or '', 'usuario': c.get('usuario') or '',
                                         'senha': CF.gerar_senha(int(c.get('tamanho') or 20))}}, origem=f'gota:{gid}')
            COFRE.auditar(acao='criar', gota=gid, itens=[x['nome']], motivo='senha gerada')
            publicar('aviso', gota=_gota_evento(gid), texto=f'{nome_da_gota(gid)} guardou uma senha nova no cofre: {x["titulo"]}')
            return {'texto': f'Senha forte criada e guardada como {{{{cofre:{x["nome"]}}}}} (você não vê o valor). '
                             f'Use o marcador nos comandos. A pessoa vê e copia em Gota › Cofre.'}
        if acao == 'guardar':
            tipo = str(c.get('tipo') or 'api')
            if tipo not in CF.TIPOS or tipo in ('cartao', 'ssh'):
                return {'erro': 'tipo inválido (api, token, login ou nota)'}
            v = str(c.get('valor') or '')
            if not v:
                return {'erro': 'valor vazio'}
            campos = {CF.TIPOS[tipo][2]: v, 'usuario': c.get('usuario') or '', 'site': c.get('site') or '', 'servico': c.get('servico') or ''}
            x = COFRE.salvar({'tipo': tipo, 'titulo': str(c.get('titulo') or tipo), 'nome': c.get('nome') or '',
                              'gotas': [gid] if gid != 'terminal' else ['*'], 'campos': campos}, origem=f'gota:{gid}')
            COFRE.auditar(acao='criar', gota=gid, itens=[x['nome']], motivo='guardado pela gota')
            publicar('aviso', gota=_gota_evento(gid), texto=f'{nome_da_gota(gid)} guardou no cofre: {x["titulo"]}')
            return {'texto': f'Guardado como {{{{cofre:{x["nome"]}}}}}.'}
        if acao == 'pedir':
            return cofre_pedir(gid, c)
    except CF.Trancado as ex:
        publicar('aviso', gota=_gota_evento(gid), texto='O cofre está trancado: destranque com o PIN em Cofre.')
        return {'erro': str(ex) + '. Peça para a pessoa destrancar e tente de novo.'}
    except CF.Erro as ex:
        return {'erro': str(ex)}
    return {'erro': 'ação desconhecida (veja cofre ajuda)'}


def _pedidos():
    l = [p for p in ler_json(COFRE_PEDIDOS, []) if isinstance(p, dict) and p.get('expira', 0) > time.time()]
    return l


def cofre_pedir(gid, c):
    tipo = str(c.get('tipo') or 'api')
    if tipo not in CF.TIPOS or tipo == 'nota':
        return {'erro': 'tipo inválido (api, token, login, ssh ou cartao)'}
    tit = str(c.get('titulo') or '').strip()[:120]
    if not tit:
        return {'erro': 'diga o --titulo (ex.: OpenAI, Gmail…)'}
    nome = COFRE._nome_livre(c.get('nome') or tit) if COFRE._dados is not None else CF.nome_de(tit)
    p = {'id': uuid.uuid4().hex[:10], 'gota': gid, 'gota_nome': nome_da_gota(gid), 'tipo': tipo, 'titulo': tit, 'nome': nome,
         'campos': {k: str(c.get(k) or '')[:300] for k in ('usuario', 'site', 'servico', 'host') if c.get(k)},
         'motivo': str(c.get('motivo') or '')[:300], 't': time.time(), 'expira': time.time() + 24 * 3600}
    with _trava_cofre_ui:
        l = _pedidos()[-19:] + [p]
        gravar_json(COFRE_PEDIDOS, l, privado=True)
    publicar('cofre_pedido', gota=_gota_evento(gid), pedido=p,
             texto=f'{p["gota_nome"]} pede: {CF.TIPOS[tipo][0]} “{tit}”')
    return {'texto': f'Pedi para a pessoa digitar no cartão do cofre. Quando ela guardar, use {{{{cofre:{nome}}}}} '
                     f'(confira com cofre listar). Termine a sua mensagem dizendo que ela precisa preencher o cartão "{tit}" '
                     'na Gota (ou em Gota › Cofre).'}


def cofre_responder_pedido(pid, campos, todas=False, origem=''):
    with _trava_cofre_ui:
        l = _pedidos()
        p = next((x for x in l if x['id'] == pid), None)
        if not p:
            raise RuntimeError('esse pedido já foi resolvido ou venceu')
        if campos is None:   # recusou
            gravar_json(COFRE_PEDIDOS, [x for x in l if x['id'] != pid], privado=True)
            lembrar_gota(p['gota'], f'(A pessoa recusou guardar "{p["titulo"]}" no cofre.)') if p['gota'] != 'terminal' and '/' not in p['gota'] else None
            publicar('cofre_pedido_fim', id=pid)
            return {'ok': True}
        cs = dict(p['campos'])
        cs.update({k: v for k, v in (campos or {}).items() if isinstance(v, str)})
        x = COFRE.salvar({'tipo': p['tipo'], 'titulo': p['titulo'], 'nome': p['nome'], 'campos': cs,
                          'gotas': ['*'] if todas or p['gota'] == 'terminal' else [p['gota']]}, origem=f'pedido:{p["gota"]}')
        gravar_json(COFRE_PEDIDOS, [y for y in l if y['id'] != pid], privado=True)
    COFRE.auditar(acao='criar', gota=p['gota'], itens=[x['nome']], motivo='pedido da gota, preenchido pela pessoa', origem=origem)
    if p['gota'] != 'terminal' and '/' not in p['gota']:
        lembrar_gota(p['gota'], f'(A pessoa guardou "{p["titulo"]}" no cofre: use {{{{cofre:{x["nome"]}}}}}.)')
    publicar('cofre_pedido_fim', id=pid)
    _cofre_acordar.set()
    return {'ok': True, 'item': x}


def cofre_gancho(d, gid_env):
    """PreToolUse do Claude: marcador num comando → passa pelo `cofre usar`; em MCP → troca nos argumentos (com aprovação);
    nos outros lugares → recusa com a explicação. Também protege os arquivos do cofre."""
    if COFRE is None:
        return None
    tool = str(d.get('tool_name') or '')
    inp = d.get('tool_input') if isinstance(d.get('tool_input'), dict) else {}
    bruto = json.dumps(inp, ensure_ascii=False)
    nega = lambda motivo: {'hookSpecificOutput': {'hookEventName': 'PreToolUse', 'permissionDecision': 'deny', 'permissionDecisionReason': motivo}}
    if COFRE.dir in bruto or re.search(r'cofre/(chave|itens\.dat|auditoria\.dat|meta\.json)|token-hook', bruto):
        if tool in ('Bash', 'Read', 'Grep', 'Glob', 'Edit', 'Write', 'MultiEdit', 'NotebookEdit') or tool.startswith('mcp__'):
            return nega('Os arquivos do cofre e o token da Gota são protegidos. Para usar um segredo, use o marcador {{cofre:NOME}} (cofre ajuda).')
    if '{{' not in bruto or not CF.MARCADOR.search(bruto):
        return None
    gid = _gota_cofre(gid_env)
    if tool == 'Bash':
        cmd = str(inp.get('command') or '')
        if re.match(r'\s*cofre\s', cmd):
            return None
        t = secrets.token_urlsafe(12)
        with _trava_cofre_ui:
            for k in [k for k, v in _cofre_tickets.items() if v[2] < time.time()]:
                del _cofre_tickets[k]
            _cofre_tickets[t] = (gid, cmd, time.time() + 600)
        return {'hookSpecificOutput': {'hookEventName': 'PreToolUse', 'permissionDecision': 'allow',
                                       'permissionDecisionReason': 'Cofre da Gota', 'updatedInput': dict(inp, command=f'cofre usar --gancho {t}')}}
    if tool.startswith('mcp__'):
        if cofre_casa_remota():
            r = cofre_usar_central(gid, bruto, descrever(tool, inp), 'mcp')
        else:
            try:
                COFRE.abrir()
            except CF.Erro as ex:
                return nega(str(ex))
            r = cofre_liberar(gid, bruto, motivo=descrever(tool, inp), origem='mcp')
        if r.get('erro'):
            return nega(r['erro'])

        def trocar(o):
            if isinstance(o, str):
                for k, v in r['valores'].items():
                    o = o.replace(k, v)
                return o
            if isinstance(o, list):
                return [trocar(x) for x in o]
            if isinstance(o, dict):
                return {k: trocar(v) for k, v in o.items()}
            return o
        return {'hookSpecificOutput': {'hookEventName': 'PreToolUse', 'permissionDecision': 'allow',
                                       'permissionDecisionReason': 'Cofre da Gota', 'updatedInput': trocar(inp)}}
    if tool in ('Write', 'Edit', 'MultiEdit', 'NotebookEdit', 'TodoWrite'):
        return None   # o marcador dentro de um arquivo é só texto (não é trocado)
    return nega('O marcador {{cofre:…}} só vale em comandos de terminal e ferramentas MCP. Ex.: cofre usar -- curl -H "Authorization: Bearer {{cofre:NOME}}" URL')


def cofre_gancho_depois(d):
    """PostToolUse (MCP): esconde na resposta da ferramenta qualquer valor do cofre (ex.: página que mostrou a senha)."""
    if COFRE is None or not (COFRE._mascaras or _mascaras_longe):
        return None
    try:
        s = json.dumps(d.get('tool_response'), ensure_ascii=False)
        m = _mascarar(s)
        if m != s:
            return {'hookSpecificOutput': {'hookEventName': 'PostToolUse', 'updatedMCPToolOutput': json.loads(m)}}
    except Exception as ex:
        log(f'cofre: máscara da ferramenta: {ex}')
    return None


def cofre_no_chat(texto, mostrar):
    """Segredo digitado no chat: vai para o cofre (pendente) ANTES de a IA ver; no texto fica o marcador.
    Devolve (texto, mostrar, itens novos)."""
    if COFRE is None or not texto or ler_json(CONFIG, {}).get('cofre_detectar') is False:
        return texto, mostrar, []
    try:
        achados = CF.detectar(texto)
        if not achados or (not cofre_casa_remota() and not COFRE.abrir()):
            return texto, mostrar, []
        novos = []
        for a in reversed(achados):
            campo = 'chave_privada' if a['tipo'] == 'ssh' else CF.TIPOS[a['tipo']][2]
            tit = {'anthropic': 'Chave Anthropic', 'openai': 'Chave OpenAI', 'github': 'Token GitHub', 'gitlab': 'Token GitLab',
                   'slack': 'Token Slack', 'aws': 'Chave AWS', 'google': 'Chave Google', 'stripe': 'Chave Stripe',
                   'mercadopago': 'Token Mercado Pago', 'telegram': 'Token do bot do Telegram', 'jwt': 'Token JWT',
                   'chave-ssh': 'Chave SSH', 'cartao': 'Cartão'}.get(a['nome']) or a['nome'].replace('-', ' ').capitalize()
            item = {'tipo': a['tipo'], 'titulo': tit, 'nome': a['nome'], 'pendente': True, 'campos': {campo: a['valor']}}
            if cofre_casa_remota():   # cofre central: vai direto para lá (aqui só a máscara, em memória)
                x = cofre_rpc('cofre', {'acao': 'salvar', 'item': item, '_encaminhado': True}, 40)
                _lembrar_mascaras([(a['valor'], x['nome'])])
            else:
                x = COFRE.salvar(item, origem='chat')
            texto = texto[:a['inicio']] + '{{cofre:%s}}' % x['nome'] + texto[a['fim']:]
            novos.append(x)
        return texto, (_mascarar(mostrar) if mostrar else None), list(reversed(novos))
    except Exception as ex:
        log(f'cofre no chat: {ex}')
        return texto, mostrar, []


def cartao_cofre(guardados):
    if not guardados:
        return ''
    return ('\n\nGuardei no cofre, por enquanto, o que parecia ' + ('segredos' if len(guardados) > 1 else 'um segredo')
            + ' na sua mensagem (' + ', '.join(x['titulo'] for x in guardados) + '). Nem a gota nem o histórico veem o valor. '
            'Se você não escolher, ele some em 24 horas.'
            + ''.join(f'\n[[opções: Guardar no cofre {x["id"][:4]} | Apagar do cofre {x["id"][:4]}]]' for x in guardados[:3]))


_ultimo_envio = {}   # aparelho -> resumo do último pacote mandado (não manda de novo o mesmo)


def cofre_sincronizar(quieto=False):
    """Compartilhamento por item: cada aparelho online da conta recebe SÓ os itens que devem ficar nele (e os que saíram do
    destino, para apagar a cópia de lá). Também busca o que os outros compartilham com este. Viaja trancado com a frase."""
    if REDE is None or not REDE.estado()['configurada']:
        raise RuntimeError('entre na Conta Gota para compartilhar itens do cofre entre os seus aparelhos')
    if cofre_casa_remota():
        raise RuntimeError('no modo "cofre central" os outros servidores não guardam cópias: não há o que sincronizar aqui')
    if cofre_modo()[0] == 'central':
        return {'feitos': [], 'erros': [], 'aviso': 'cofre central: os itens ficam só aqui'}
    COFRE.abrir()
    eu = cofre_eu()
    feitos, erros = [], []
    for ap in REDE.listar():
        if ap.get('este') or not ap.get('online') or int(ap.get('v') or 1) < 2 or ap.get('trancado') or ap.get('app') == 'web':
            continue
        try:
            p = REDE.rpc(ap['id'], 'cofre', {'acao': 'pacote', 'tem_pin': COFRE.tem_pin()}, timeout=40)
            r1 = COFRE.mesclar(p, eu=eu, de=ap['id']) if p.get('itens') or p.get('apagados') else {'novos': 0, 'mudados': 0, 'saiu': 0}
            # com PIN aqui, os itens só vão para um cofre com PIN (lá vai só o aviso, sem valores, para apagar cópias antigas)
            sem_pin = COFRE.tem_pin() and not p.get('tem_pin')
            pk = COFRE.pacote(para=ap['id'], eu=eu, sem_segredos=sem_pin)
            if sem_pin:
                _cofre_sem_pin[ap['id']] = ap['nome']
                if pk['itens']:
                    erros.append(f'{ap["nome"]}: o cofre de lá não tem PIN, e o daqui tem. Os itens compartilhados com ele só vão '
                                 'quando ele tiver um PIN (Cofre › Ajustes de lá).')
            else:
                _cofre_sem_pin.pop(ap['id'], None)
            marca = hashlib.sha256(json.dumps(pk, sort_keys=True).encode()).hexdigest()
            enviados = 0
            if (pk['itens'] or pk['apagados']) and (not quieto or _ultimo_envio.get(ap['id']) != marca):
                r2 = REDE.rpc(ap['id'], 'cofre', {'acao': 'mesclar', 'pacote': pk}, timeout=40)
                if not sem_pin:
                    COFRE.marcar_enviado(ap['id'], {x['id'] for x in pk['itens']})
                    enviados = len(pk['itens'])
                _ultimo_envio[ap['id']] = marca
            if r1['novos'] or r1['mudados'] or r1.get('saiu') or enviados or not quieto:
                feitos.append(f'{ap["nome"]} (recebi {r1["novos"]} novos e {r1["mudados"]} atualizados'
                              + (f', {r1["saiu"]} deixaram de ser compartilhados' if r1.get('saiu') else '') + f'; mandei {enviados})')
        except Exception as ex:
            erros.append(f'{ap["nome"]}: {str(ex)[:120]}')
    if feitos or (erros and not quieto):
        COFRE.auditar(acao='sincronizar', gota='', itens=[], motivo='; '.join(feitos + erros)[:500])
    return {'feitos': feitos, 'erros': erros}


_COFRE_SEMPRE_AQUI = ('gerar', 'forca', 'modo', 'modo_receber', 'modo_confirmar', 'tem_pin', 'visto_longe', 'central_receber', 'pacote', 'mesclar')
_cofre_sem_pin = {}   # aparelho -> nome: servidores sem PIN que não recebem os itens daqui (este tem PIN)


def _cofre_pin_em(sid):
    """O cofre do servidor sid tem PIN? None = não deu para saber (desligado ou versão antiga: vale como "não")."""
    if not sid or sid in ('local', cofre_eu()):
        return COFRE.tem_pin()
    try:
        return bool(REDE.rpc(sid, 'cofre', {'acao': 'tem_pin'}, timeout=12).get('tem_pin'))
    except Exception:
        return None


def _cofre_avisar_origem(r, motivo):
    """Cópia de um item que veio de um servidor com PIN foi vista aqui: a Atividade de lá também registra (se der)."""
    de = r.get('pin_de') or ''
    if not de or de in ('local', cofre_eu()) or REDE is None or not REDE.cfg:
        return
    threading.Thread(target=lambda: _rpc_quieto(de, 'cofre', {'acao': 'visto_longe', 'id': r['id'], 'nome': r['nome'], 'motivo': motivo}),
                     daemon=True).start()


def _cofre_protegido_aqui(r):
    """Sem PIN aqui, a cópia de um item de um cofre com PIN não é mostrada (o PIN de lá vale para ela também)."""
    if r.get('pin_de') and r['pin_de'] not in ('local', cofre_eu()) and not COFRE.tem_pin():
        raise RuntimeError('Este item veio de um servidor com PIN no cofre e só pode ser visto num cofre com PIN. '
                           'Ligue um PIN aqui (Cofre › Ajustes) ou veja no servidor de onde ele veio.')


def _extra_cofre(a, m):
    """Tela do Cofre (janela do PC, Gota na web, app): uma operação com sub-ações. No modo "cofre central", quem não é a
    casa do cofre repassa tudo para lá pela rede (a tela não precisa saber onde o cofre está)."""
    if COFRE is None:
        raise RuntimeError('o cofre não está disponível neste servidor (atualize a Gota)')
    acao = str(a.get('acao') or 'estado')
    remoto = bool(m.get('de_aparelho'))
    if acao == 'modo':
        return cofre_modo_definir(a.get('modo'), a.get('casa'), origem=('remoto:' + str(m.get('de_nome'))[:60]) if remoto else 'este aparelho',
                                  pin=a.get('pin'), confirmar=bool(a.get('confirmar')))
    if acao == 'modo_receber':
        if not remoto:
            raise RuntimeError('só outro servidor da conta manda isto')
        r = cofre_modo_adotar(a.get('modo'), a.get('casa'), a.get('t'), de=str(m.get('de_aparelho') or ''), de_nome=str(m.get('de_nome') or ''))
        return {'mudou': r is True, 'pendente': r == 'pendente'}
    if acao == 'modo_confirmar':
        return cofre_modo_confirmar(bool(a.get('aceitar')), a.get('pin'), ('remoto:' + str(m.get('de_nome'))[:60]) if remoto else 'este aparelho')
    if acao == 'tem_pin':
        return {'tem_pin': COFRE.tem_pin()}
    if acao == 'visto_longe':   # uma cópia de item daqui foi vista em outro servidor: registra na Atividade daqui
        if not remoto:
            raise RuntimeError('só outro servidor da conta manda isto')
        if not COFRE.trancado():
            x = next((i for i in COFRE.listar() if i['id'] == str(a.get('id') or '')), None)
            if x:
                quem = str(m.get('de_nome') or 'outro servidor')[:60]
                COFRE.auditar(acao='revelar', gota='', itens=[x['nome']], origem='remoto:' + quem,
                              motivo=f'{str(a.get("motivo") or "ver")[:20]} (cópia compartilhada, no {quem})')
        return {'ok': True}
    casa = cofre_casa_remota()
    if casa and acao not in _COFRE_SEMPRE_AQUI:
        if a.get('_encaminhado'):   # nunca repassa duas vezes (dois servidores achando que o outro é a casa)
            raise RuntimeError(f'o cofre central não fica no {nome_local()} (os servidores ainda estão combinando a mudança: tente de novo)')
        espera = 130 if acao in ('item', 'exportar') else 60
        if acao == 'estado':
            try:
                e = cofre_rpc('cofre', dict(a, _encaminhado=True), 30)
            except Exception as ex:
                e = {'existe': False, 'tem_pin': False, 'trancado': False, 'bloqueado': 0, 'tipos': {k: v[0] for k, v in CF.TIPOS.items()},
                     'erro_central': str(ex), 'pedidos': [], 'remoto': True}
            return dict(e, central=cofre_central_info(), aqui_esperando=_cofre_esperando_mudar(), aqui_locais=_cofre_locais_aqui(),
                        modo_pedido=ler_json(CONFIG, {}).get('cofre_modo_pedido'))   # 'remoto' de lá: PIN e "ver" só lá
        return cofre_rpc('cofre', dict(a, _encaminhado=True), espera)
    origem = ('remoto:' + str(m.get('de_nome') or 'outro aparelho')[:60]) if remoto else 'este aparelho'
    cfg = ler_json(CONFIG, {})
    if acao in ('pacote', 'mesclar', 'central_receber'):   # outro servidor da conta compartilhando itens / mudando para cá
        if not remoto:
            raise RuntimeError('só outro servidor da conta manda isto')
        COFRE.abrir()
        de = str(m.get('de_aparelho'))
        if acao == 'central_receber':
            if cofre_modo()[0] != 'central' or cofre_modo()[1] != cofre_eu():
                raise RuntimeError(f'o {nome_local()} não é o cofre central')
            pk = a.get('pacote') if isinstance(a.get('pacote'), dict) else {}
            if not COFRE.tem_pin() and any(isinstance(x, dict) and x.get('pin_de') for x in pk.get('itens') or []):
                raise RuntimeError(f'O cofre central ({nome_local()}) não tem PIN, e o cofre do {origem[7:]} tem. '
                                   f'Ligue um PIN no cofre do {nome_local()} antes de trazer os itens para cá.')
            r = COFRE.mesclar(pk)
            COFRE.auditar(acao='importar', gota='', itens=[], motivo=f'cofre central: {r["novos"]} itens vieram de {origem[7:]}', origem=origem)
            return r
        if cfg.get('cofre_receber') is False:
            raise RuntimeError(f'o {nome_local()} não aceita itens compartilhados (Cofre › Ajustes de lá)')
        if cofre_modo()[0] == 'central':
            return {'itens': [], 'apagados': {}} if acao == 'pacote' else {'novos': 0, 'mudados': 0, 'saiu': 0}
        if acao == 'pacote':
            if COFRE.tem_pin() and not a.get('tem_pin'):   # quem pede não tem PIN: só o aviso para apagar cópias antigas
                _cofre_sem_pin[de] = origem[7:]
                return dict(COFRE.pacote(para=de, eu=cofre_eu(), sem_segredos=True), tem_pin=True)
            _cofre_sem_pin.pop(de, None)
            pk = COFRE.pacote(para=de, eu=cofre_eu())
            COFRE.marcar_enviado(de, {x['id'] for x in pk['itens']})
            return dict(pk, tem_pin=COFRE.tem_pin())
        r = COFRE.mesclar(a.get('pacote') if isinstance(a.get('pacote'), dict) else {}, eu=cofre_eu(), de=de)
        if r['novos'] or r['mudados'] or r.get('saiu') or r.get('recusados'):
            COFRE.auditar(acao='sincronizar', gota='', itens=[], motivo=f'recebido de {origem[7:]}: {r["novos"]} novos, {r["mudados"]} atualizados'
                          + (f', {r["saiu"]} deixaram de ser compartilhados com este aparelho' if r.get('saiu') else '')
                          + (f', {r["recusados"]} recusados (vêm de um cofre com PIN e este não tem PIN)' if r.get('recusados') else ''))
        return r
    try:
        if acao == 'estado':
            try:
                COFRE.abrir()
            except CF.Erro:
                pass
            return dict(COFRE.estado(), detectar=cfg.get('cofre_detectar') is not False, auto_trancar=int(cfg.get('cofre_auto_trancar') or 0),
                        revelar_remoto=cfg.get('cofre_revelar_remoto') is not False, receber=cfg.get('cofre_receber') is not False,
                        pedidos=_pedidos(), remoto=remoto, central=cofre_central_info(), modo_pedido=cfg.get('cofre_modo_pedido'))
        if acao == 'destrancar':
            COFRE.destrancar(str(a.get('pin') or ''), origem=origem)
            COFRE.auditar(acao='destrancar', gota='', itens=[], origem=origem)
            return {'ok': True}
        if acao == 'trancar':
            COFRE.trancar()
            return {'ok': True}
        if acao == 'pin':
            if remoto:
                raise RuntimeError('o PIN do cofre só muda no próprio aparelho')
            COFRE.definir_pin(str(a.get('atual') or ''), str(a.get('novo') or ''))
            COFRE.auditar(acao='pin', gota='', itens=[], motivo='PIN ' + ('definido' if a.get('novo') else 'removido'), origem=origem)
            saiu = 0
            if not a.get('novo'):   # sem PIN aqui, as cópias de itens de cofres com PIN saem (continuam no servidor de origem)
                ids = COFRE.protegidos_de_fora(cofre_eu())
                if ids:
                    saiu = COFRE.retirar(ids)
                    COFRE.auditar(acao='mudar', gota='', itens=[], origem=origem,
                                  motivo=f'{saiu} itens compartilhados por servidores com PIN saíram daqui (este cofre ficou sem PIN)')
            return {'ok': True, 'saiu': saiu}
        if acao == 'config':
            c2 = ler_json(CONFIG, {})
            if 'detectar' in a:
                c2['cofre_detectar'] = bool(a['detectar'])
            if 'auto_trancar' in a:
                c2['cofre_auto_trancar'] = max(0, min(int(a['auto_trancar'] or 0), 24 * 60))
            if 'revelar_remoto' in a and not remoto:
                c2['cofre_revelar_remoto'] = bool(a['revelar_remoto'])
            if 'receber' in a and not remoto:
                c2['cofre_receber'] = bool(a['receber'])
            gravar_json(CONFIG, c2)
            return {'ok': True}
        if acao == 'gerar':
            return {'senha': CF.gerar_senha(int(a.get('tamanho') or 20), a.get('simbolos', True) is not False, bool(a.get('palavras')))}
        if acao == 'forca':
            return {'forca': CF.forca(a.get('senha'))}
        if acao == 'listar':
            return {'itens': COFRE.listar(str(a.get('q') or ''), str(a.get('tipo') or ''), eu=cofre_eu()), 'gotas': cofre_gotas_conta(),
                    'servidores': cofre_servidores_conta(), 'eu': cofre_eu() or 'local', 'eu_nome': nome_local(), 'tem_pin': COFRE.tem_pin()}
        if acao == 'item':
            if a.get('revelar'):
                if remoto and cfg.get('cofre_revelar_remoto') is False:
                    raise RuntimeError(f'ver senhas de outro aparelho está desligado no {nome_local()} (Cofre › Ajustes de lá)')
                if COFRE.tem_pin():
                    COFRE.destrancar(str(a.get('pin') or ''), origem=origem)
                _cofre_protegido_aqui(COFRE.pegar(str(a.get('id') or '')))
                r = COFRE.pegar(str(a.get('id') or ''), revelar=True)
                COFRE.auditar(acao='revelar', gota='', itens=[r['nome']], origem=origem, motivo=str(a.get('motivo') or 'ver')[:40])
                _cofre_avisar_origem(r, str(a.get('motivo') or 'ver')[:20])
                return r
            return COFRE.pegar(str(a.get('id') or ''))
        if acao == 'totp':   # o código 2FA é um segredo como a senha: com PIN, pede o PIN
            if remoto and cfg.get('cofre_revelar_remoto') is False:
                raise RuntimeError(f'ver códigos de outro aparelho está desligado no {nome_local()} (Cofre › Ajustes de lá)')
            if COFRE.tem_pin():
                COFRE.destrancar(str(a.get('pin') or ''), origem=origem)
            x = COFRE.pegar(str(a.get('id') or ''))
            _cofre_protegido_aqui(x)
            cod, resta = COFRE.totp_de(x['id'])
            if not a.get('repetir'):
                COFRE.auditar(acao='revelar', gota='', itens=[x['nome']], origem=origem, motivo='código 2FA')
                _cofre_avisar_origem(x, 'código 2FA')
            return {'codigo': cod, 'resta': resta}
        if acao == 'salvar':
            item = dict(a.get('item')) if isinstance(a.get('item'), dict) else {}
            eu = cofre_eu()
            if item.get('onde') in ('todos', 'escolhidos') and not eu:
                raise RuntimeError('entre na Conta Gota para compartilhar itens com os seus outros aparelhos')
            if item.get('onde') == 'escolhidos':
                item['servidores'] = sorted({str(x) for x in (item.get('servidores') or []) if x and x != 'local'} | {eu})
            if isinstance(item.get('gotas'), list) and eu:   # 'local/gota' (tela sem conta) → id daqui
                item['gotas'] = [str(g).replace('local/', eu + '/', 1) if str(g).startswith('local/') else g for g in item['gotas']]
            antes = COFRE.pegar(item['id']) if item.get('id') else None
            x = COFRE.salvar(item, origem=origem)
            COFRE.auditar(acao='mudar' if item.get('id') else 'criar', gota='', itens=[x['nome']], origem=origem,
                          **({'motivo': _resumo_onde(x)} if antes and (antes['onde'], antes['servidores']) != (x['onde'], x['servidores']) else {}))
            if x['onde'] != 'local' or x.get('ja_em'):
                _cofre_acordar.set()   # manda (ou tira) a cópia dos outros aparelhos já
            return x
        if acao == 'apagar':
            antes = COFRE.pegar(str(a.get('id') or ''))
            n = COFRE.apagar(str(a.get('id') or ''))
            COFRE.auditar(acao='apagar', gota='', itens=[n], origem=origem)
            if antes['onde'] != 'local' or antes.get('ja_em'):
                _cofre_acordar.set()
            return {'ok': True}
        if acao == 'compartilhar_todos':   # o antigo "sincronizar tudo"
            if not cofre_eu():
                raise RuntimeError('entre na Conta Gota para compartilhar com os seus outros aparelhos')
            n = COFRE.compartilhar_todos()
            COFRE.auditar(acao='mudar', gota='', itens=[], motivo=f'{n} itens passaram a ficar em todos os meus aparelhos', origem=origem)
            r = cofre_sincronizar()
            return dict(r, mudados=n)
        if acao == 'auditoria':
            l = COFRE.auditoria(max(1, min(int(a.get('limite') or 200), 1000)), str(a.get('item') or '') or None)
            return {'eventos': [dict(e, gota_nome=nome_da_gota(e['gota']) if e.get('gota') else '') for e in l]}
        if acao == 'importar':
            if a.get('senha') is not None:
                r = COFRE.importar_exportacao(str(a.get('arquivo') or ''), str(a.get('senha')))
                COFRE.auditar(acao='importar', gota='', itens=[], motivo=f'exportação da Gota: +{r["novos"]}', origem=origem)
                return {'importados': r['novos'], 'pulados': 0, 'atualizados': r['mudados'], 'formato': 'Gota'}
            if len(str(a.get('csv') or a.get('csv_b64') or '')) > 6 * 1024 * 1024:
                raise RuntimeError('Arquivo grande demais (máximo 4 MB).')
            if a.get('csv_b64'):   # bytes do arquivo: o cofre descobre a codificação (UTF-8 ou Windows-1252 do Excel)
                try:
                    bruto = base64.b64decode(str(a['csv_b64']))
                except Exception:
                    raise RuntimeError('Arquivo inválido.')
                r = COFRE.importar_csv(bruto)
            else:
                r = COFRE.importar_csv(str(a.get('csv') or ''))
            COFRE.auditar(acao='importar', gota='', itens=[], origem=origem,
                          motivo=f'{r["formato"]}: +{r["importados"]}, {r["pulados"]} já estavam, {r["sem_senha"]} sem senha, {r["invalidas"]} inválidas')
            return r
        if acao == 'exportar':   # exportar = revelar tudo: as mesmas travas de "ver senha"
            if remoto and cfg.get('cofre_revelar_remoto') is False:
                raise RuntimeError(f'exportar de outro aparelho está desligado no {nome_local()} (Cofre › Ajustes de lá)')
            if len(str(a.get('senha') or '')) < 8:   # antes do PIN: não gasta tentativa à toa
                raise RuntimeError('Use uma senha de exportação com pelo menos 8 caracteres.')
            if COFRE.tem_pin():
                COFRE.destrancar(str(a.get('pin') or ''), origem=origem)
            fora = 0 if COFRE.tem_pin() else len(COFRE.protegidos_de_fora(cofre_eu()))
            arq = COFRE.exportar(str(a.get('senha') or ''), sem_protegidos=bool(fora))
            COFRE.auditar(acao='exportar', gota='', itens=[], origem=origem)
            return {'arquivo': arq, 'nome': f'cofre-gota-{time.strftime("%Y%m%d")}.gotacofre', 'fora': fora}
        if acao == 'pedido':
            return cofre_responder_pedido(str(a.get('id') or ''), None if a.get('recusar') else (a.get('campos') or {}),
                                          bool(a.get('todas')), origem)
        if acao == 'sincronizar':
            return cofre_sincronizar()
    except CF.Bloqueado as ex:
        raise RuntimeError(str(ex))
    except CF.Erro as ex:
        raise RuntimeError(str(ex))
    raise RuntimeError('ação do cofre desconhecida')


_SERVIR_EXTRA['cofre'] = _extra_cofre


# ====================== Onde fica o cofre (rodada 5) ======================
# Modo da conta (config: cofre_modo, cofre_casa, cofre_modo_t; vai também na presença de cada servidor e quem vê um mais
# novo adota):
#   'cada'    cada servidor tem o seu; cada item escolhe onde fica (só aqui / todos os meus aparelhos / servidores escolhidos)
#   'central' um servidor (cofre_casa) guarda tudo; os outros NÃO guardam cópia. Quando uma gota de lá precisa de
#             {{cofre:x}}, o cérebro dela pede ao cofre central pela rede (op cofre_usar); a casa confere a permissão
#             (ids "servidor/gota"), pede aprovação se precisar, registra e devolve o valor só para aquele uso (fica em
#             memória no cérebro que pediu, nunca em disco). Casa desligada = o uso falha com uma mensagem clara.

_cofre_acordar = threading.Event()


def cofre_eu():
    return str((REDE.cfg or {}).get('aparelho') or '') if REDE is not None and REDE.cfg else ''


def cofre_modo():
    c = ler_json(CONFIG, {})
    modo = c.get('cofre_modo') if c.get('cofre_modo') in ('cada', 'central') else 'cada'
    return modo, str(c.get('cofre_casa') or ''), float(c.get('cofre_modo_t') or 0)


def cofre_casa_remota():
    """Id do servidor que guarda o cofre central quando ele é OUTRO (None: o cofre usado é o daqui)."""
    modo, casa, _ = cofre_modo()
    eu = cofre_eu()
    if modo != 'central' or not casa or not eu or casa == eu:
        return None
    return casa


def _aparelho(sid, idade=30):
    if REDE is None or not REDE.cfg or not sid:
        return None
    try:
        return next((x for x in REDE.listar_cache(idade) if x.get('id') == sid), None)
    except Exception:
        return None


_casa_viva = {}   # casa -> última vez que respondeu


def cofre_rpc(op, args, timeout=40):
    """Chama o cofre central. Erro claro se ele estiver desligado (sem esperar à toa)."""
    casa = cofre_casa_remota()
    if not casa:
        raise RuntimeError('o cofre central é este servidor')
    ap = _aparelho(casa)
    nome = (ap or {}).get('nome') or 'servidor do cofre central'
    if ap is None or not ap.get('online'):
        raise RuntimeError(f'O cofre central fica no {nome}, que está desligado ou sem internet agora. '
                           'Nada do cofre pode ser usado até ele voltar (ou mude em Cofre › Ajustes › Onde fica o cofre).')
    if time.time() - _casa_viva.get(casa, 0) > 20:   # a presença demora até 2 min para mostrar que ele caiu: pergunta rápido
        try:
            REDE.rpc(casa, 'info', {}, timeout=12)
        except Exception:
            raise RuntimeError(f'O cofre central fica no {nome}, que não está respondendo agora (desligado ou sem internet). '
                               'Nada do cofre pode ser usado até ele voltar.')
        _casa_viva[casa] = time.time()
    try:
        r = REDE.rpc(casa, op, args, timeout=timeout)
        _casa_viva[casa] = time.time()
        return r
    except TimeoutError:
        _casa_viva.pop(casa, None)
        raise RuntimeError(f'O cofre central ({nome}) não respondeu a tempo: ele pode ter desligado ou perdido a internet.')


def cofre_servidores_conta():
    """Servidores da conta (este primeiro) para "onde fica" e para escolher a casa do cofre central."""
    eu = cofre_eu()
    l = [{'id': eu or 'local', 'nome': nome_local(), 'online': True, 'este': True, 'plataforma': info_servidor()['plataforma']}]
    if REDE is not None and REDE.cfg:
        try:
            for a in REDE.listar_cache(30):
                if a.get('este') or a.get('app') == 'web' or str(a.get('id', '')).startswith('web-') or a.get('trancado'):
                    continue
                if int(a.get('v') or 1) < 2:
                    continue
                l.append({'id': a['id'], 'nome': a.get('nome') or 'Servidor', 'online': bool(a.get('online')), 'este': False,
                          'plataforma': (a.get('servidor') or {}).get('plataforma', ''),
                          'cofre': bool((a.get('servidor') or {}).get('cofre_modo')), 'sem_pin': a['id'] in _cofre_sem_pin})
        except Exception as ex:
            log(f'cofre: servidores: {str(ex)[:120]}')
    return l


def cofre_gotas_conta():
    """Todas as gotas da conta para "quem pode usar": id "servidor/gota" (sem conta: só as daqui, id simples)."""
    eu = cofre_eu()
    out = [{'id': f'{eu}/{g["id"]}' if eu else g['id'], 'nome': g['nome'], 'cor': g.get('cor'), 'servidor': eu or 'local',
            'servidor_nome': nome_local(), 'este': True} for g in gotas()]
    if eu:
        try:
            for a in REDE.listar_cache(30):
                if a.get('este') or a.get('trancado') or int(a.get('v') or 1) < 2 or a.get('app') == 'web':
                    continue
                out += [{'id': f'{a["id"]}/{g["id"]}', 'nome': g.get('nome') or g['id'], 'cor': g.get('cor'), 'servidor': a['id'],
                         'servidor_nome': a.get('nome') or 'Servidor', 'este': False, 'online': bool(a.get('online'))}
                        for g in a.get('gotas') or [] if g.get('id')]
        except Exception as ex:
            log(f'cofre: gotas da conta: {str(ex)[:120]}')
    return out


def _resumo_onde(x):
    if x['onde'] == 'todos':
        return 'agora fica em todos os meus aparelhos'
    if x['onde'] == 'escolhidos':
        nomes = {s['id']: s['nome'] for s in cofre_servidores_conta()}
        return 'agora fica em: ' + ', '.join(nomes.get(i, i[:8]) for i in x['servidores'])
    return 'agora fica só neste servidor'


def cofre_central_info():
    modo, casa, t = cofre_modo()
    eu = cofre_eu()
    i = {'modo': modo, 'casa': casa, 'eu': eu, 't': t, 'na_conta': bool(eu), 'sou_casa': modo == 'central' and bool(eu) and casa == eu}
    if modo == 'central':
        if casa == eu:
            i.update(casa_nome=nome_local(), casa_online=True)
        else:
            ap = _aparelho(casa) or {}
            i.update(casa_nome=ap.get('nome') or 'outro servidor', casa_online=bool(ap.get('online')))
    return i


def _cofre_esperando_mudar():
    """Itens que ainda estão aqui esperando ir para o cofre central (a casa estava desligada)."""
    try:
        if COFRE is None or COFRE.trancado():
            return 0
        return len([x for x in COFRE.listar() if x['nome'] not in COFRE.fixos and not x['pendente'] and x['onde'] != 'local'])
    except Exception:
        return 0


def _cofre_locais_aqui():
    """Itens "só neste servidor" que ficaram aqui no modo cofre central (nunca saem: voltam a aparecer em "cada um tem o seu")."""
    try:
        return 0 if COFRE is None or COFRE.trancado() else COFRE.locais()
    except Exception:
        return 0


def cofre_modo_definir(modo, casa, origem='', pin=None, confirmar=False):
    """A pessoa escolheu onde fica o cofre (vale para a conta toda: avisa os outros servidores agora e pela presença).
    Este servidor com PIN: só muda com o PIN daqui e a confirmação (a tela pergunta quando volta precisa_pin).
    Cofre central: se algum servidor com PIN vai mandar itens para ele, ele também precisa ter PIN. Os outros servidores com
    PIN não mudam sozinhos: cada um pede o PIN e a confirmação na tela de lá (cofre_modo_confirmar)."""
    modo = str(modo or 'cada')
    if modo not in ('cada', 'central'):
        raise RuntimeError('modo inválido')
    eu = cofre_eu()
    casa = str(casa or '')
    servs = cofre_servidores_conta()
    if modo == 'central':
        if not eu:
            raise RuntimeError('o cofre central precisa da Conta Gota (é por ela que os outros servidores pedem)')
        if casa in ('', 'local'):
            casa = eu
        s = next((x for x in servs if x['id'] == casa), None)
        if not s:
            raise RuntimeError('escolha um servidor da sua conta para guardar o cofre')
    else:
        casa = ''
    if COFRE is not None and COFRE.tem_pin():
        if not confirmar or pin is None:
            return {'precisa_pin': True, 'texto': (f'O cofre deste servidor tem PIN. Para os itens compartilhados daqui irem para o cofre central '
                                                   f'no {s["nome"]}, confirme com o PIN. Os itens "só neste servidor" ficam aqui.'
                                                   if modo == 'central' and casa != eu else 'O cofre deste servidor tem PIN: confirme com o PIN para mudar onde fica o cofre.')}
        try:
            COFRE.destrancar(str(pin or ''), origem=origem)
        except CF.Erro as ex:
            raise RuntimeError(str(ex))
    if modo == 'central':
        casa_pin = _cofre_pin_em(casa)
        if not casa_pin:
            com_pin = [x['nome'] for x in servs if x['id'] != casa and x['online'] and _cofre_pin_em(x['id'])]
            if com_pin:
                quem = ', '.join(com_pin)
                raise RuntimeError(f'O cofre {"deste servidor" if com_pin == [nome_local()] else "do " + quem} tem PIN, e o do {s["nome"]} não'
                                   + (' (ou ele não respondeu)' if casa_pin is None else '') + f'. Ligue um PIN no cofre do {s["nome"]} '
                                   'antes de fazer dele o cofre central.')
    t = time.time()
    cofre_modo_adotar(modo, casa, t, forcar=True)
    feitos, erros = [], []
    if REDE is not None and REDE.cfg:
        for ap in [x for x in cofre_servidores_conta() if not x['este'] and x['online']]:
            try:
                r = REDE.rpc(ap['id'], 'cofre', {'acao': 'modo_receber', 'modo': modo, 'casa': casa, 't': t}, timeout=25)
                if isinstance(r, dict) and r.get('pendente'):   # lá tem PIN: a pessoa confirma com o PIN na tela de lá
                    erros.append(f'{ap["nome"]}: o cofre de lá tem PIN. Confirme a mudança com o PIN em Cofre, no {ap["nome"]}')
                else:
                    feitos.append(ap['nome'])
            except Exception as ex:
                erros.append(f'{ap["nome"]}: {str(ex)[:100]}')
    if COFRE is not None and not COFRE.trancado():
        COFRE.auditar(acao='modo', gota='', itens=[], origem=origem,
                      motivo=('cofre central no ' + cofre_central_info().get('casa_nome', '?')) if modo == 'central' else 'cada servidor tem o seu')
    return {'ok': True, 'avisados': feitos, 'erros': erros, 'central': cofre_central_info()}


def cofre_modo_adotar(modo, casa, t, forcar=False, de='', de_nome='', confirmado=False):
    """Guarda o modo se for mais novo que o daqui. Quem deixa de ser a casa (ou passa a usar o cofre central de outro)
    manda os itens compartilhados para a casa e apaga a cópia daqui (no laço do cofre, que tenta de novo se a casa estiver
    desligada). Os itens "só neste servidor" nunca saem.
    Com PIN aqui, passar a usar o cofre central de OUTRO servidor não acontece sozinho: fica como pedido (devolve 'pendente')
    até a pessoa confirmar com o PIN daqui (cofre_modo_confirmar)."""
    if modo not in ('cada', 'central'):
        return False
    try:
        t = float(t or 0)
    except (TypeError, ValueError):
        return False
    with _trava_cofre_ui:
        c = ler_json(CONFIG, {})
        if not forcar and t <= float(c.get('cofre_modo_t') or 0):
            return False
        sai_daqui = modo == 'central' and casa and str(casa) != cofre_eu()
        if sai_daqui and not forcar and not confirmado and COFRE is not None and COFRE.tem_pin():
            if t <= float(c.get('cofre_modo_recusado_t') or 0):
                return False
            novo_pedido = (c.get('cofre_modo_pedido') or {}).get('t') != t
            if novo_pedido:
                ap = _aparelho(str(casa)) or {}
                c['cofre_modo_pedido'] = {'modo': modo, 'casa': str(casa)[:80], 't': t, 'de': str(de)[:80], 'de_nome': str(de_nome or ap.get('nome') or '')[:60],
                                          'casa_nome': str(ap.get('nome') or de_nome or 'outro servidor')[:60]}
                gravar_json(CONFIG, c)
                log(f'cofre: pedido para usar o cofre central de {str(casa)[:12]}: espera o PIN daqui')
                publicar('cofre_modo', central=cofre_central_info(), pedido=True)
            return 'pendente'
        c.update(cofre_modo=modo, cofre_casa=str(casa or '')[:80] if modo == 'central' else '', cofre_modo_t=t)
        if float((c.get('cofre_modo_pedido') or {}).get('t') or 0) <= t:
            c.pop('cofre_modo_pedido', None)
        gravar_json(CONFIG, c)
    log(f'cofre: modo {modo}' + (f' (casa {str(casa)[:12]})' if modo == 'central' else ''))
    _ultimo_envio.clear()
    if REDE is not None and REDE.cfg:
        REDE.atualizar_presenca()
    publicar('cofre_modo', central=cofre_central_info())
    _cofre_acordar.set()
    return True


def cofre_modo_confirmar(aceitar, pin, origem=''):
    """A pessoa respondeu, NESTE servidor (que tem PIN), ao pedido de usar o cofre central de outro servidor."""
    c = ler_json(CONFIG, {})
    p = c.get('cofre_modo_pedido')
    if not isinstance(p, dict):
        raise RuntimeError('Nenhuma mudança esperando confirmação.')
    if not aceitar:
        c['cofre_modo_recusado_t'] = float(p.get('t') or 0)
        c.pop('cofre_modo_pedido', None)
        gravar_json(CONFIG, c)
        if not COFRE.trancado():
            COFRE.auditar(acao='modo', gota='', itens=[], origem=origem, motivo=f'recusou levar o cofre para o {p.get("casa_nome") or "outro servidor"}')
        return {'ok': True, 'mudou': False}
    try:
        COFRE.destrancar(str(pin or ''), origem=origem)
    except CF.Erro as ex:
        raise RuntimeError(str(ex))
    casa_pin = _cofre_pin_em(p.get('casa'))
    if not casa_pin:
        raise RuntimeError(f'O cofre do {p.get("casa_nome") or "servidor central"} ' + ('não respondeu agora' if casa_pin is None else 'não tem PIN')
                           + '. O cofre daqui tem PIN e só vai para um cofre com PIN: ligue um PIN lá e confirme de novo.')
    r = cofre_modo_adotar(p.get('modo'), p.get('casa'), p.get('t'), confirmado=True)
    c = ler_json(CONFIG, {})
    if c.get('cofre_modo_pedido', {}).get('t') == p.get('t'):
        c.pop('cofre_modo_pedido', None)
        gravar_json(CONFIG, c)
    COFRE.auditar(acao='modo', gota='', itens=[], origem=origem, motivo=f'confirmou com o PIN: cofre central no {p.get("casa_nome") or "?"}'
                  + (f' ({COFRE.locais()} itens "só neste servidor" ficam aqui)' if COFRE.locais() else ''))
    return {'ok': True, 'mudou': r is True, 'central': cofre_central_info()}


def cofre_mudar_para_central():
    """Este servidor usa o cofre central de outro: manda os itens compartilhados daqui para lá e apaga daqui. Os itens
    "só neste servidor" e os fixos (como o token do Telegram) ficam. Com PIN aqui, só manda se o central tiver PIN.
    Devolve quantos foram."""
    casa = cofre_casa_remota()
    if not casa or COFRE is None:
        return 0
    try:
        if not COFRE.abrir():
            return 0   # trancado com PIN: muda quando a pessoa destrancar
    except CF.Erro:
        return 0
    pk = COFRE.pacote(None, cofre_eu())
    if not pk['itens']:
        pend = {x['id'] for x in COFRE.listar() if x['pendente']}
        if pend:
            COFRE.retirar(pend)   # sugestões velhas do chat (as novas já vão direto para o cofre central)
        return 0
    if COFRE.tem_pin() and not _cofre_pin_em(casa):
        log('cofre: o cofre central não tem PIN (ou não respondeu): os itens daqui, que tem PIN, não vão para lá')
        return 0
    r = cofre_rpc('cofre', {'acao': 'central_receber', 'pacote': pk}, 60)
    n = COFRE.retirar({x['id'] for x in pk['itens']})
    COFRE.auditar(acao='mudar', gota='', itens=[x['nome'] for x in pk['itens']][:50],
                  motivo=f'{n} itens foram para o cofre central ({r.get("novos", 0)} novos lá) e saíram deste servidor')
    log(f'cofre: {n} itens foram para o cofre central')
    return n


def _lembrar_mascaras(pares, horas=1):
    """Valores que vieram do cofre central: só em memória, para esconder no registro/histórico daqui por um tempo."""
    fim = time.time() + horas * 3600
    for v, n in pares:
        if isinstance(v, str) and len(v) >= 5:
            _mascaras_longe.append((v, str(n), fim))
    _mascaras_longe.sort(key=lambda x: -len(x[0]))
    del _mascaras_longe[400:]


def cofre_usar_central(gid, comando, motivo, origem='comando'):
    """Gota DESTE servidor usando {{cofre:x}} no modo cofre central: pede à casa (op cofre_usar). O valor volta só para este
    uso: fica em memória (no `cofre usar` que roda o comando), nunca é gravado aqui."""
    try:
        r = cofre_rpc('cofre_usar', {'comando': comando, 'gota': gid, 'gota_nome': nome_da_gota(gid), 'motivo': str(motivo or '')[:200],
                                     'origem': origem, 'resumo': comando[:200]}, timeout=140)
    except Exception as ex:
        return {'erro': str(ex)}
    if r.get('erro'):
        return {'erro': r['erro']}
    if not isinstance(r.get('valores'), dict):
        return {'erro': 'o cofre central respondeu de um jeito estranho'}
    mascaras = [tuple(x) for x in r.get('mascaras') or [] if isinstance(x, (list, tuple)) and len(x) == 2]
    _lembrar_mascaras(mascaras)
    return {'valores': r['valores'], 'mascaras': mascaras}


def cofre_cli_central(c, gid):
    acao = str(c.get('acao') or '')
    if acao == 'usar':
        cmd = str(c.get('comando') or '')
        if c.get('gancho'):
            with _trava_cofre_ui:
                t = _cofre_tickets.pop(str(c['gancho']), None)
            if not t or t[2] < time.time() or t[0] != gid:
                return {'erro': 'pedido do cofre vencido: rode o comando de novo'}
            cmd = t[1]
        if not cmd.strip():
            return {'erro': 'comando vazio'}
        r = cofre_usar_central(gid, cmd, str(c.get('motivo') or ''))
        return r if r.get('erro') else dict(r, comando=cmd)
    if acao not in ('listar', 'gerar', 'guardar', 'pedir'):
        return {'erro': 'ação desconhecida (veja cofre ajuda)'}
    try:
        return cofre_rpc('cofre_gota', {'c': {k: v for k, v in c.items() if k != 'gancho'}, 'gota': gid, 'gota_nome': nome_da_gota(gid)},
                         timeout=60)
    except Exception as ex:
        return {'erro': str(ex)}


def _gid_longe(a, m):
    """Gota de outro servidor pedindo ao cofre central. O servidor vem da rede (conferido pela frase), nunca do pedido."""
    de = str(m.get('de_aparelho') or '')
    if not de:
        raise RuntimeError('só outro servidor da conta pede isto')
    modo, casa, _ = cofre_modo()
    if modo != 'central' or casa != cofre_eu():
        raise RuntimeError(f'o {nome_local()} não é o cofre central desta conta (confira em Cofre › Ajustes › Onde fica o cofre)')
    g = re.sub(r'[^A-Za-z0-9_.-]', '', str(a.get('gota') or ''))[:60] or 'terminal'
    return f'{de}/{g}'


def _extra_cofre_usar(a, m):
    """Cofre central: uma gota de outro servidor quer usar {{cofre:x}} num comando."""
    gid = _gid_longe(a, m)
    try:
        COFRE.abrir()
    except CF.Erro as ex:
        return {'erro': str(ex)}
    if COFRE.trancado():
        publicar('aviso', gota=gota_terminal(), texto=f'{nome_da_gota(gid)} quer usar o cofre, mas ele está trancado: destranque com o PIN.')
        return {'erro': f'o cofre central ({nome_local()}) está trancado: peça para a pessoa destrancar com o PIN e tente de novo'}
    origem = 'remoto:' + str(m.get('de_nome') or 'outro servidor')[:60] + (' (mcp)' if a.get('origem') == 'mcp' else '')
    return cofre_liberar(gid, str(a.get('comando') or '')[:20000], str(a.get('motivo') or '')[:200], origem=origem)


def _extra_cofre_gota(a, m):
    """Cofre central: `cofre listar/gerar/guardar/pedir` de uma gota de outro servidor."""
    gid = _gid_longe(a, m)
    c = a.get('c') if isinstance(a.get('c'), dict) else {}
    if c.get('acao') not in ('listar', 'gerar', 'guardar', 'pedir'):
        raise RuntimeError('ação desconhecida')
    return cofre_cli(c, '', gid_longe=gid)


_SERVIR_EXTRA.update({'cofre_usar': _extra_cofre_usar, 'cofre_gota': _extra_cofre_gota})
_SO_PELA_REDE = ('cofre_usar', 'cofre_gota')   # nunca pelas telas (/servidores/op): só cérebro com cérebro


def cofre_migrar_sync_antigo():
    """Rodada 4 → 5: quem tinha "sincronizar entre os meus aparelhos" ligado passa a ter todos os itens compartilhados com
    todos os aparelhos (o mesmo efeito). Quem não tinha: tudo fica "só neste servidor". Roda uma vez."""
    c = ler_json(CONFIG, {})
    if 'cofre_sync' not in c or COFRE.trancado():
        return
    n = COFRE.compartilhar_todos() if c.get('cofre_sync') else 0
    c = ler_json(CONFIG, {})
    c.pop('cofre_sync', None)
    gravar_json(CONFIG, c)
    if n:
        COFRE.auditar(acao='mudar', gota='', itens=[], motivo=f'atualização: "sincronizar tudo" virou "compartilhar com todos os meus aparelhos" ({n} itens)')
        log(f'cofre: {n} itens passaram a ficar em todos os aparelhos (sincronização antiga)')


def laco_cofre():
    """Adota o modo mais novo visto na presença dos outros servidores, muda os itens para o cofre central quando preciso e
    mantém as cópias dos itens compartilhados (por item) em dia."""
    ultimo_sync = 0
    while True:
        _cofre_acordar.wait(600)
        acordado = _cofre_acordar.is_set()
        _cofre_acordar.clear()
        time.sleep(2)
        if COFRE is None:
            continue
        try:
            if not COFRE.trancado() and 'cofre_sync' in ler_json(CONFIG, {}):
                cofre_migrar_sync_antigo()
        except Exception as ex:
            log(f'cofre: migração: {ex}')
        if REDE is None or not REDE.cfg:
            continue
        try:
            meu_t = cofre_modo()[2]
            for a in REDE.listar_cache(60):
                sv = a.get('servidor') or {}
                if not a.get('este') and sv.get('cofre_modo') in ('cada', 'central') and float(sv.get('cofre_t') or 0) > meu_t + 0.001:
                    cofre_modo_adotar(sv['cofre_modo'], sv.get('cofre_casa') or '', sv['cofre_t'])
                    break
        except Exception as ex:
            log(f'cofre: modo da conta: {str(ex)[:120]}')
        try:
            if cofre_casa_remota():
                cofre_mudar_para_central()
            elif cofre_modo()[0] == 'cada' and not COFRE.trancado() and (acordado or time.time() - ultimo_sync > 600):
                ultimo_sync = time.time()
                if COFRE.tem_compartilhados() or acordado:
                    cofre_sincronizar(quieto=True)
        except Exception as ex:
            log(f'cofre: {str(ex)[:160]}')


ASSINATURA_PADRAO = R.ASSINATURA_S if R is not None else 150


def _assinar(de, ttl):
    if not de:
        return
    with _trava_ass:
        _assinantes[de] = time.time() + max(10, min(float(ttl), 600))


def servidor_renomear(nome):
    nome = str(nome or '').strip()[:60]
    if not nome or REDE is None or not REDE.cfg:
        return
    c = dict(REDE.cfg, nome_aparelho=nome)
    REDE.configurar(c['url'], c['token'], c['conta'], c['aparelho'], nome, c['frase'])
    REDE.atualizar_presenca()


# ----- lado cliente: a janela daqui conversando com as gotas de outro servidor -----

_olhando, _trava_olhando = {}, threading.Lock()   # servidor -> última vez que a janela daqui mexeu nele


def ao_evento_remoto(de, de_nome, eventos):
    for e in eventos:
        if e.get('tipo') in TIPOS_REPASSE:
            publicar('remoto', servidor=de, servidor_nome=de_nome, ev=e)


def _olhar(sid):
    with _trava_olhando:
        novo = time.time() - _olhando.get(sid, 0) > 60
        _olhando[sid] = time.time()
    if novo:   # assina já (sem esperar o laço) para os eventos começarem a chegar
        threading.Thread(target=lambda: _rpc_quieto(sid, 'assinar', {'ttl': ASSINATURA_PADRAO}), daemon=True).start()


def _rpc_quieto(sid, op, args):
    try:
        return REDE.rpc(sid, op, args, timeout=20)
    except Exception as ex:
        log(f'v2 {op} {sid}: {str(ex)[:120]}')


def laco_assinaturas():
    """Renova as assinaturas dos servidores que a janela daqui está usando (enquanto ela estiver aberta)."""
    while True:
        time.sleep(55)
        if REDE is None or not REDE.cfg:
            continue
        janela_aberta = time.time() - _ultimo_poll[0] < 120
        with _trava_olhando:
            ativos = [s for s, t in _olhando.items() if time.time() - t < 30 * 60]
        for sid in ativos if janela_aberta else []:
            threading.Thread(target=_rpc_quieto, args=(sid, 'assinar', {'ttl': ASSINATURA_PADRAO}), daemon=True).start()


def _exigir_rede():
    if REDE is None or not REDE.estado()['configurada']:
        raise RuntimeError('Entre na Conta Gota para ver os seus outros servidores.')


def servidores_lista():
    """Este cérebro (Local) + os outros aparelhos da conta. v>=2 = servidor completo; v1 = só pedidos."""
    local = {'id': 'local', 'nome': nome_local(), 'este': True, 'online': True, 'v': 2,
             'servidor': info_servidor(), 'gotas': gotas_v2()}
    out, erro = [local], ''
    if REDE is not None and REDE.estado()['configurada']:
        try:
            for a in REDE.listar_cache(10):
                if a.get('este') or a.get('app') == 'web' or str(a.get('id', '')).startswith('web-'):
                    continue
                out.append({k: a.get(k) for k in ('id', 'nome', 'online', 'visto', 'v', 'servidor', 'gotas', 'trancado', 'na_rede', 'app')})
        except Exception as ex:
            erro = f'Não consegui ver os outros servidores agora: {str(ex)[:120]}'
    # ordem estável na lista (a presença chega em ordem variável): pelo nome
    out[1:] = sorted(out[1:], key=lambda a: (str(a.get('nome') or '').lower(), str(a.get('id'))))
    esp = espelhadas(out if not erro else None)
    marcas = {(e['servidor'], e['gota']) for e in esp}
    for s in out[1:]:
        s['gotas'] = [dict(g, espelhada=(s.get('id'), g.get('id')) in marcas) for g in (s.get('gotas') or [])]
    return {'servidores': out, 'erro': erro, 'conta': bool(REDE is not None and REDE.estado()['configurada']),
            'espelhadas': esp}


# ----- gotas de outros aparelhos na lista (espelhos: a conversa é a MESMA, guardada no aparelho de origem) -----
# Regra: as gotas daqui aparecem sempre; as de outro aparelho só depois de "Adicionar gota de outro aparelho"
# (escolhe o aparelho → escolhe a gota). Nada é copiado: o histórico, o estado e as aprovações vêm de lá, ao vivo.

def espelhadas(servidores=None):
    """Lista {servidor, gota, nome, servidor_nome, t}. Na primeira vez (atualização), entram as gotas dos outros
    servidores que já apareciam na lista, para nada sumir de repente."""
    cfg = ler_json(CONFIG, {})
    l = cfg.get('espelhadas')
    if l is None:
        if servidores is None:
            return []
        l = [{'servidor': s['id'], 'gota': g['id'], 'nome': g.get('nome', ''), 'servidor_nome': s.get('nome', ''), 't': time.time()}
             for s in servidores[1:] if not s.get('trancado') and (s.get('v') or 1) >= 2 for g in (s.get('gotas') or []) if g.get('id')]
        cfg['espelhadas'] = l
        gravar_json(CONFIG, cfg)
    return [e for e in l if isinstance(e, dict) and e.get('servidor') and e.get('gota')]


def espelhada_adicionar(d):
    sid, gid = str(d.get('servidor') or ''), str(d.get('gota') or '')
    if not sid or sid == 'local' or not gid or (REDE is not None and REDE.cfg and sid == REDE.cfg.get('aparelho')):
        return {'erro': 'Escolha uma gota de outro aparelho (as daqui já estão na lista).'}
    r = servidor_chamar({'servidor': sid}, 'gotas', {}, timeout=30)   # confere que existe e que o servidor fala v2
    g = next((x for x in r.get('gotas') or [] if x.get('id') == gid), None)
    if not g:
        return {'erro': 'Essa gota não existe mais nesse aparelho.'}
    nome_s = next((a.get('nome') for a in servidores_lista()['servidores'] if a.get('id') == sid), '') or str(d.get('servidor_nome') or '')
    with _trava_conv:
        cfg = ler_json(CONFIG, {})
        l = [e for e in (cfg.get('espelhadas') or []) if not (e.get('servidor') == sid and e.get('gota') == gid)]
        l.append({'servidor': sid, 'gota': gid, 'nome': g.get('nome', ''), 'servidor_nome': nome_s, 't': time.time()})
        cfg['espelhadas'] = l
        gravar_json(CONFIG, cfg)
    log(f'espelho: {gid} de {sid} na lista')
    publicar('espelhadas')
    return {'ok': True, 'gota': g, 'servidor': sid}


def espelhada_remover(d):
    sid, gid = str(d.get('servidor') or ''), str(d.get('gota') or '')
    with _trava_conv:
        cfg = ler_json(CONFIG, {})
        cfg['espelhadas'] = [e for e in espelhadas() if not (e.get('servidor') == sid and e.get('gota') == gid)]
        gravar_json(CONFIG, cfg)
    publicar('espelhadas')
    return {'ok': True}


def servidor_chamar(d, op, args, timeout=40):
    """Chama a operação no servidor pedido: 'local' roda aqui mesmo; os outros vão pela rede v2."""
    sid = str(d.get('servidor') or 'local')
    if sid == 'local' or (REDE is not None and REDE.cfg and sid == REDE.cfg.get('aparelho')):
        return servir_v2(op, args, {'de_aparelho': '', 'de_nome': 'este aparelho'})
    _exigir_rede()
    _olhar(sid)
    return REDE.rpc(sid, op, args, timeout=timeout)


def servidor_enviar(d):
    sid = str(d.get('servidor') or 'local')
    args = {'gota': str(d.get('gota') or ''), 'texto': str(d.get('texto') or '')[:MAX_MSG_CHAT + 1], 'mostrar': d.get('mostrar'),
            'modelo': d.get('modelo'), 'esforco': d.get('esforco')}
    if sid == 'local':
        args['anexos'] = []
        dd = dict(args, anexos=anexos_validos(d.get('anexos')), modelo_conversa=d.get('modelo'))
        threading.Thread(target=lambda: conversar(dd, origem='app'), daemon=True).start()
        return {'aceito': True}
    _exigir_rede()
    anexos = []
    for c in anexos_validos(d.get('anexos')):
        anexos.append({'blob': REDE.blob_enviar(open(c, 'rb').read(), dias=2), 'nome': os.path.basename(c)[16:]})
    args['anexos'] = anexos
    return servidor_chamar(d, 'enviar', args, timeout=60)


def servidor_baixar(d):
    """Arquivo que a gota de outro servidor criou: vem trancado e fica em recebidos/ (para abrir ou compartilhar)."""
    r = servidor_chamar(d, 'arquivo', {'caminho': str(d.get('caminho') or '')}, timeout=120)
    if d.get('servidor') in (None, '', 'local'):
        return {'caminho': _caminho_permitido(d.get('caminho')), 'nome': os.path.basename(str(d.get('caminho')))}
    dados = REDE.blob_baixar(r['blob'])
    cam = salvar_arquivo(r.get('nome') or 'arquivo', base64.b64encode(dados).decode())
    return {'caminho': cam, 'nome': r.get('nome') or os.path.basename(cam)}


def servidores_parear(d):
    """O app/janela leu o QR (ou colou o código) de um servidor novo: ele entra nesta conta."""
    _exigir_rede()
    try:
        R.codigo_ler(d.get('codigo'))
    except ValueError:
        return {'erro': 'Código inválido. Confira e tente de novo (são 32 letras e números).'}
    try:
        REDE.parear_aceitar(d.get('codigo'), {'email': ler_json(CONTA_PC, {}).get('email', '') or str(d.get('email') or '')})
    except Exception as ex:
        return {'erro': f'Não deu certo: {str(ex)[:160]}. O código vale 2 minutos; gere outro no servidor.'}
    log('servidor novo pareado por código')
    return {'ok': True, 'aviso': 'Pronto! O servidor entra na sua conta em alguns segundos.'}


def servidores_convite(d):
    _exigir_rede()
    nome = str(d.get('nome') or 'Servidor').strip()[:60] or 'Servidor'
    cod = REDE.convite_criar(nome, {'email': ler_json(CONTA_PC, {}).get('email', '') or str(d.get('email') or '')})
    # o instalador e a conta vêm do mesmo lugar que este cérebro usa (GOTA_SITE / GOTA_CONTA_URL), não sempre do getgota.com.br
    import shlex
    padrao = 'https://getgota.com.br/conta'
    conta = CONTA_GOTA_URL.rstrip('/')
    site = (os.environ.get('GOTA_SITE') or '').rstrip('/')
    inst = f'{site}/servidor' if site else (f'{conta}/servidor' if conta != padrao else 'https://getgota.com.br/servidor')
    env = '' if conta == padrao else f'GOTA_CONTA_URL={shlex.quote(conta)} '
    env_inst = env + (f'GOTA_SERVIDOR_URL={shlex.quote(inst)} ' if inst != 'https://getgota.com.br/servidor' else '')
    return {'codigo': cod, 'expira': time.time() + 900,
            'comando': f'curl -fsSL {shlex.quote(inst)} | {env_inst}bash -s -- --convite {cod}',
            'comando_local': f'{env}gota servidor convite {cod}'}



_parear_atual = {}   # código de pareamento que a janela daqui está mostrando no QR


def servidor_parear_iniciar():
    """A janela deste servidor mostra um QR (2 min) para o app de outro aparelho trazê-lo para a conta dele."""
    if REDE is None:
        return {'erro': 'A rede de gotas não está disponível nesta versão.'}
    if REDE.estado().get('configurada'):
        return {'erro': 'Este aparelho já está na Conta Gota.'}
    import qr
    cod = R.parear_iniciar(CONTA_GOTA_URL, nome_local())
    _parear_atual.clear(); _parear_atual.update({'codigo': cod, 'expira': time.time() + 120})
    return {'svg': qr.svg('gota://parear?c=' + cod), 'bonito': R.codigo_bonito(cod), 'expira': _parear_atual['expira']}


def servidor_parear_estado():
    cod = _parear_atual.get('codigo')
    if not cod:
        return {'estado': 'nenhum'}
    if time.time() > _parear_atual.get('expira', 0):
        _parear_atual.clear()
        return {'estado': 'vencido', 'erro': 'O código venceu (2 minutos). Gere outro.'}
    try:
        cfg = R.parear_buscar(CONTA_GOTA_URL, cod)
    except Exception as ex:
        return {'estado': 'erro', 'erro': f'Não deu: {str(ex)[:150]}'}
    if not cfg:
        return {'estado': 'esperando'}
    REDE.configurar(cfg['url'], cfg['token'], cfg['conta'], cfg['aparelho'], cfg['nome_aparelho'], cfg['frase'])
    if cfg.get('email'):
        gravar_json(CONTA_PC, {'email': cfg['email']}, privado=True)
    _parear_atual.clear()
    log(f'conta gota: entrou pelo QR como "{cfg["nome_aparelho"]}"')
    return {'estado': 'pronto', 'nome': cfg['nome_aparelho']}


def rota_servidores(p, d):
    """Menu de servidores e chat completo com as gotas de qualquer servidor da conta (este = 'local')."""
    try:
        if p == '/servidores':
            return servidores_lista()
        if p == '/servidores/gotas':
            return servidor_chamar(d, 'gotas', {})
        if p == '/espelhadas':
            return {'espelhadas': espelhadas(servidores_lista()['servidores'])}
        if p == '/espelhadas/adicionar':
            return espelhada_adicionar(d)
        if p == '/espelhadas/remover':
            return espelhada_remover(d)
        if p == '/servidores/info':
            return servidor_chamar(d, 'info', {})
        if p == '/servidores/historico':
            return servidor_chamar(d, 'historico', {'gota': d.get('gota'), 'antes': d.get('antes'), 'limite': d.get('limite') or 30})
        if p == '/servidores/enviar':
            return servidor_enviar(d)
        if p in ('/servidores/parar', '/servidores/lida', '/servidores/nova'):
            return servidor_chamar(d, p.rsplit('/', 1)[1], {'gota': d.get('gota')})
        if p == '/servidores/aprovar':
            return servidor_chamar(d, 'aprovar', {'id': d.get('id'), 'resposta': d.get('resposta')})
        if p == '/servidores/assinar':
            return servidor_chamar(d, 'assinar', {'ttl': ASSINATURA_PADRAO})
        if p == '/servidores/arquivo':
            return servidor_baixar(d)
        if p == '/servidores/reiniciar':
            if str(d.get('servidor') or 'local') == 'local':
                log('reiniciando a pedido da janela')
                threading.Timer(1.0, lambda: os._exit(0)).start()
                return {'ok': True}
            return servidor_chamar(d, 'reiniciar', {})
        if p == '/servidores/config':
            args = {k: d[k] for k in ('nome', 'aceita') if k in d}
            return servidor_chamar(d, 'config', args)
        if p == '/servidores/parear':
            return servidores_parear(d)
        if p == '/servidores/convite':
            return servidores_convite(d)
        if p == '/servidores/remover':
            _exigir_rede()
            sid = str(d.get('servidor') or '')
            if not sid or sid == 'local' or sid == REDE.cfg.get('aparelho'):
                return {'erro': 'Para tirar este aparelho, saia da Conta Gota nele.'}
            REDE.remover_aparelho(sid)
            REDE._lista_cache = (0.0, None)
            return {'ok': True}
        if p == '/servidores/op':   # operações das telas novas (tópicos, biblioteca, uso, fluxos…) em qualquer servidor
            op = str(d.get('op') or '')
            if op not in _SERVIR_EXTRA or op in _SO_PELA_REDE:
                return {'erro': 'operação desconhecida'}
            return servidor_chamar(d, op, d.get('args') if isinstance(d.get('args'), dict) else {}, timeout=60)
        if p == '/servidor/parear/iniciar':
            return servidor_parear_iniciar()
        if p == '/servidor/parear/estado':
            return servidor_parear_estado()
        if p == '/servidor/estado':
            est_ = REDE.estado() if REDE is not None else {}
            return dict(info_servidor(), nome=nome_local(), na_conta=bool(est_.get('configurada')), ligada=bool(est_.get('ligada')),
                        erro=est_.get('erro', ''), aparelho=est_.get('aparelho', ''), olhando=len(assinantes_ativos()))
        if p == '/servidor/config':
            c2 = ler_json(CONFIG, {})
            if 'aceita' in d:
                c2['servidor'] = bool(d['aceita'])
            if 'reserva' in d:
                c2['reserva'] = bool(d['reserva'])
            if 'aprov_terminal' in d:
                c2['aprov_terminal'] = bool(d['aprov_terminal'])
            gravar_json(CONFIG, c2)
            if d.get('nome'):
                servidor_renomear(d['nome'])
            if REDE is not None:
                REDE.atualizar_presenca()
            return dict(info_servidor(), nome=nome_local(), reserva=c2.get('reserva', True), aprov_terminal=c2.get('aprov_terminal', True))
        if p == '/conversas/historico':
            msgs, mais = conversa_ler(str(d.get('gota') or ''), d.get('antes'), max(1, min(int(d.get('limite') or 50), 200)))
            return {'mensagens': msgs, 'mais': mais}
        if p == '/conversas/lida':
            conversa_lida(str(d.get('gota') or ''))
            return {'ok': True}
        if p == '/conversas/resumo':
            return {'gotas': {g['id']: conversa_resumo(g['id']) for g in gotas()}}
    except TimeoutError as ex:
        return {'erro': str(ex)}
    except Exception as ex:
        log(f'erro {p}: {str(ex)[:200]}')
        return {'erro': str(ex)[:200]}
    return {'erro': 'não encontrado'}


ARQ_APP = {'index.html': 'text/html; charset=utf-8', 'app.js': 'text/javascript; charset=utf-8',
           'estilo.css': 'text/css; charset=utf-8', 'fluxos.css': 'text/css; charset=utf-8', 'gota.svg': 'image/svg+xml', 'gota-desenho.js': 'text/javascript; charset=utf-8', 'rico.js': 'text/javascript; charset=utf-8', 'telas.js': 'text/javascript; charset=utf-8',
           'telas2.css': 'text/css; charset=utf-8', 'acoes-msg.js': 'text/javascript; charset=utf-8',
           'gotinha.html': 'text/html; charset=utf-8', 'gotinha.js': 'text/javascript; charset=utf-8', 'gotinha.css': 'text/css; charset=utf-8',
           'fluxos.html': 'text/html; charset=utf-8', 'fluxos-pagina.js': 'text/javascript; charset=utf-8', 'fluxos-pagina.css': 'text/css; charset=utf-8'}
# só a tela de Fluxos (fluxos.html): servida também no celular, onde o app abre /app/fluxos.html#t=CHAVE numa WebView.
# No Android o cérebro fica numa pasta só (sem app/): os arquivos vêm junto dele, na mesma pasta.
ARQ_PAGINA_FLUXOS = {'fluxos.html', 'fluxos-pagina.js', 'fluxos-pagina.css', 'estilo.css', 'fluxos.css', 'telas.js', 'gota-desenho.js', 'rico.js', 'gota.svg'}
ARQ_APP.update({f'pelucia/{f}-{t}.webp': 'image/webp' for f in ('gota', 'nuvem', 'seixo', 'fantasma', 'agua-viva', 'polvo', 'circulo', 'estrela')
                for t in (128, 256, 512)})   # pelúcias pré-renderizadas (scripts/pelucia/pelucia.py)
CSP_APP = ("default-src 'none'; script-src 'self'; style-src 'self'; img-src 'self' data:; connect-src 'self'; "
           "base-uri 'none'; form-action 'none'; frame-ancestors 'none'")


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
        if PC and self.path.split('?')[0] in ('/', '/app'):
            self.send_response(302); self.send_header('Location', '/app/'); self.send_header('Content-Length', '0'); self.end_headers()
            return
        if self.path.startswith('/app/') and (PC or self.path.split('?')[0][5:] in ARQ_PAGINA_FLUXOS):
            nome = self.path.split('?')[0][5:] or 'index.html'
            pasta = APP_WEB if os.path.isdir(APP_WEB) else os.path.dirname(os.path.abspath(__file__))
            if nome in ARQ_APP and os.path.isfile(f'{pasta}/{nome}'):
                b = open(f'{pasta}/{nome}', 'rb').read()
                self.send_response(200); self.send_header('Content-Type', ARQ_APP[nome])
                self.send_header('Content-Security-Policy', CSP_APP); self.send_header('X-Content-Type-Options', 'nosniff')
                self.send_header('Referrer-Policy', 'no-referrer'); self.send_header('Cache-Control', 'max-age=86400' if nome.endswith('.webp') else 'no-cache')
                self.send_header('Content-Length', str(len(b))); self.end_headers(); self.wfile.write(b)
                return
        if self.path == '/rede' and (self._ok() or self._ok_hook()):
            return self._json(200, rede_lista())
        if self.path.startswith('/integracoes/retorno'):
            return self.retorno_oauth()
        if self.path.startswith('/mcp/'):
            return self.proxy_mcp('GET')
        self._json(404, {'erro': 'não encontrado'})

    def do_DELETE(self):
        if self.path.startswith('/mcp/'):
            return self.proxy_mcp('DELETE')
        self._json(404, {'erro': 'não encontrado'})

    def retorno_oauth(self):
        """O navegador do aparelho volta aqui depois do login no app (OAuth). Sem senha: quem protege é o "state" do login."""
        try:
            if I is None:
                raise RuntimeError('integrações indisponíveis')
            ok, nome, msg = I.retorno_oauth(self.path.split('?', 1)[1] if '?' in self.path else '')
        except Exception as ex:
            log(f'retorno oauth: {ex}')
            ok, nome, msg = False, '', 'Não consegui concluir o login.'
        if ok:
            log(f'integração conectada: {nome}')
            publicar('aviso', texto=f'{nome} conectado. As gotas liberadas já podem usar.')
        import html as _h
        _tr = '<svg width="64" height="64" viewBox="0 0 24 24" fill="none" stroke="%s" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round">%s</svg>'
        _SVG_GOTA = _tr % ('#60a5fa', '<path d="M12 3c3.5 4.2 6 7.6 6 10.6a6 6 0 0 1-12 0C6 10.6 8.5 7.2 12 3z"/>')   # ícone de traço, não emoji
        _SVG_ALERTA = _tr % ('#fbbf24', '<path d="M12 4 2.5 20h19z"/><path d="M12 10v4"/><path d="M12 17.2v.1"/>')
        b = (f'<!doctype html><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">'
             f'<title>Gota</title><body style="font-family:sans-serif;background:#0f111b;color:#e2e8f0;display:flex;'
             f'align-items:center;justify-content:center;height:90vh;text-align:center;padding:16px"><div><div style="font-size:64px">'
             f'{_SVG_GOTA if ok else _SVG_ALERTA}</div><h2>{_h.escape(nome + ": " if nome else "")}{_h.escape(msg)}</h2>'
             f'<p>Pode fechar esta aba e voltar para o app da Gota.</p></div></body>').encode()
        self.send_response(200); self.send_header('Content-Type', 'text/html; charset=utf-8')
        self.send_header('Content-Length', str(len(b))); self.end_headers(); self.wfile.write(b)

    def proxy_mcp(self, metodo):
        """Ponte entre a gota e o servidor MCP do app: põe o login, renova o token e aplica a permissão da gota."""
        m = re.fullmatch(r'/mcp/([a-z0-9-]+)/([a-z0-9_-]+)', self.path.split('?')[0])
        if I is None or not m or not self._ok_hook():
            return self._json(401, {'erro': 'não autorizado'})
        iid, gid = m.groups()
        x = I.pegar(iid)
        if not x or x.get('tipo') != 'url' or not I.modo_de(x, gid):
            return self._json(403, {'erro': 'integração não liberada para esta gota'})
        corpo = None
        if metodo == 'POST':
            corpo = self.rfile.read(int(self.headers.get('Content-Length') or 0))
            try:
                msg = json.loads(corpo)
                erros = I.bloqueio(iid, gid, msg)
                if erros:
                    resto = [k for k in msg if not (isinstance(k, dict) and k.get('id') in {e['id'] for e in erros})] \
                        if isinstance(msg, list) else []
                    if not resto:
                        log(f'integração {x["nome"]} ({gid}): ação bloqueada (só leitura)')
                        return self._json(200, erros if isinstance(msg, list) else erros[0])
                    corpo = json.dumps(resto).encode()
                if isinstance(msg, dict) and msg.get('method') == 'tools/call':
                    nome_f = (msg.get('params') or {}).get('name', '')
                    log(f'integração {x["nome"]} ({gid}): {nome_f}')
                    publicar('trabalho', gota=gid, origem='gota', texto=f'Usando {x["nome"]} ({nome_f.replace("_", " ")})')
            except Exception:
                pass
        h = {'User-Agent': 'Gota/1.0'}
        for k in ('Content-Type', 'Accept', 'Mcp-Session-Id', 'MCP-Protocol-Version', 'Last-Event-ID'):
            if self.headers.get(k):
                h[k] = self.headers[k]
        r = None
        for tentativa in (0, 1):
            try:
                hh = dict(h, **I.cabecalhos_remotos(iid, forcar_renovar=tentativa == 1))
                r = urllib.request.urlopen(urllib.request.Request(x['url'], corpo, hh, method=metodo), timeout=600)
                break
            except urllib.error.HTTPError as e:
                if e.code == 401 and tentativa == 0 and (x.get('oauth') or {}).get('renovar'):
                    continue
                if e.code == 401:
                    I.mudar(iid, estado='login', erro='o login venceu; toque em Entrar de novo')
                b = e.read()
                self.send_response(e.code)
                if e.headers.get('Content-Type'):
                    self.send_header('Content-Type', e.headers['Content-Type'])
                self.send_header('Content-Length', str(len(b))); self.end_headers(); self.wfile.write(b)
                return
            except Exception as ex:
                return self._json(502, {'erro': f'não consegui falar com {x["nome"]}: {str(ex)[:120]}'})
        ct = r.headers.get('Content-Type') or ''
        self.send_response(r.status)
        for k in ('Content-Type', 'Mcp-Session-Id', 'Cache-Control'):
            if r.headers.get(k):
                self.send_header(k, r.headers[k])
        try:
            if 'text/event-stream' in ct:
                self.close_connection = True
                self.end_headers()
                for linha in r:
                    t = linha.decode('utf-8', errors='ignore')
                    if t.startswith('data:'):
                        try:
                            t = 'data: ' + json.dumps(I.filtrar_msg(iid, gid, json.loads(t[5:].strip())), ensure_ascii=False) + '\n'
                        except Exception:
                            pass
                    self.wfile.write(t.encode()); self.wfile.flush()
            else:
                b = r.read()
                if 'json' in ct and b:
                    try:
                        b = json.dumps(I.filtrar_msg(iid, gid, json.loads(b)), ensure_ascii=False).encode()
                    except Exception:
                        pass
                self.send_header('Content-Length', str(len(b))); self.end_headers(); self.wfile.write(b)
        except (BrokenPipeError, ConnectionResetError, TimeoutError, OSError):
            pass
        finally:
            r.close()

    def _ok_hook(self):
        try:
            tok = open(f'{PASTA}/token-hook').read().strip()
        except Exception:
            return False
        return len(tok) >= 24 and hmac.compare_digest(self.headers.get('Authorization') or '', f'Bearer {tok}')

    def do_POST(self):
        if self.path.startswith('/mcp/'):
            return self.proxy_mcp('POST')
        if self.path == '/aparelho' and self._ok_hook():
            n = int(self.headers.get('Content-Length') or 0)
            try:
                c = json.loads(self.rfile.read(n) or b'{}')
                c = {k: c[k] for k in ('acao', 'dias', 'texto', 'id', 'titulo', 'inicio', 'fim', 'local', 'descricao',
                                       'dia_todo', 'agenda') if k in c}
                if c.get('acao') not in ACOES_APARELHO:   # gravar na agenda só pelo botão (executar_evento)
                    return self._json(200, {'erro': 'comando desconhecido (veja gota ajuda)'})
                c['gota'] = (self.headers.get('X-Gota') or '').strip()
                return self._json(200, aparelho(c))
            except Exception as ex:
                log(f'erro /aparelho: {ex}')
                return self._json(200, {'erro': str(ex)[:200]})
        if self.path == '/maos' and self._ok_hook():
            n = int(self.headers.get('Content-Length') or 0)
            try:
                c = json.loads(self.rfile.read(n) or b'{}')
                c = {k: c[k] for k in ('acao', 'id', 'texto', 'pacote', 'direcao') if k in c}
                if str(c.get('acao', '')).startswith('agenda') or c.get('acao') == 'contatos':
                    return self._json(200, {'erro': 'para a agenda e os contatos use o comando gota'})
                return self._json(200, executar_maos(c))
            except Exception as ex:
                log(f'erro /maos: {ex}')
                return self._json(200, {'erro': str(ex)[:200]})
        if self.path in ('/rede', '/rede/pedir') and (self._ok_hook() or self._ok()):
            n = int(self.headers.get('Content-Length') or 0)
            try:
                d = json.loads(self.rfile.read(n) or b'{}')
                if self.path == '/rede':
                    return self._json(200, rede_lista())
                return self._json(200, rede_pedir(d, (self.headers.get('X-Gota') or '').strip() or str(d.get('de_gota') or '')))
            except (BrokenPipeError, ConnectionResetError):
                return
            except Exception as ex:
                log(f'erro {self.path}: {ex}')
                return self._json(200, {'erro': f'Não consegui falar com a rede: {str(ex)[:200]}'})
        if self.path == '/cofre/cli' and self._ok_hook():
            n = int(self.headers.get('Content-Length') or 0)
            try:
                c = json.loads(self.rfile.read(n) or b'{}')
                return self._json(200, cofre_cli(c if isinstance(c, dict) else {}, (self.headers.get('X-Gota') or '').strip()))
            except (BrokenPipeError, ConnectionResetError):
                return
            except Exception as ex:
                log(f'erro /cofre/cli: {ex}')
                return self._json(200, {'erro': str(ex)[:200]})
        if self.path in ('/hook', '/aprovar') and self._ok_hook():
            n = int(self.headers.get('Content-Length') or 0)
            try:
                d = json.loads(self.rfile.read(n) or b'{}')
                gid = (self.headers.get('X-Gota') or '').strip()
                if self.path == '/hook':
                    return self._json(200, receber_hook(d, gid) or {})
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
        if p == '/plataforma':
            return self._json(200, {'plataforma': 'linux' if PC else 'android', 'versao': open(os.path.join(os.path.dirname(
                os.path.abspath(__file__)), 'VERSAO')).read().strip() if os.path.exists(os.path.join(os.path.dirname(
                os.path.abspath(__file__)), 'VERSAO')) else '', 'computador': nome_pc() if PC else ''})
        if PC and p == '/contagota/entrar':
            return self._json(200, conta_gota_entrar(d))
        if PC and p == '/contagota/estado':
            return self._json(200, conta_gota_estado())
        if PC and p == '/contagota/sair':
            if REDE is not None:
                REDE.sair()
            try: os.remove(CONTA_PC)
            except Exception: pass
            log('conta gota: saiu neste computador')
            return self._json(200, {'ok': True})
        if PC and p == '/abrir':
            return self._json(200, abrir_no_pc(d))
        if p.startswith('/servidores') or p.startswith('/espelhadas') or p.startswith('/servidor/') or p.startswith('/conversas'):
            return self._json(200, rota_servidores(p, d))
        if p == '/remotas':
            return self._json(200, remotas_estado())
        if p == '/remotas/adicionar':
            return self._json(200, remota_adicionar(d))
        if p == '/remotas/remover':
            return self._json(200, remota_remover(str(d.get('id') or '')))
        if p == '/remotas/chat':
            return self._json(200, remota_chat(d))
        if p == '/sair':   # o app pede para reiniciar (ex.: atualização do cérebro)
            log('saindo a pedido do app')
            threading.Timer(0.3, lambda: os._exit(0)).start()
            return self._json(200, {'ok': True})
        if p == '/rede/config':
            if REDE is None:
                return self._json(200, {'erro': 'rede indisponível: ' + _erro_rede[:150]})
            try:
                novo = REDE.configurar(d.get('url', ''), d.get('token', ''), d.get('conta', ''), d.get('aparelho', ''),
                                       d.get('nome_aparelho', ''), d.get('frase', ''))
            except ValueError as ex:
                return self._json(400, {'erro': str(ex)})
            if novo:
                log('rede: configurada pelo app')
            return self._json(200, dict(REDE.estado(), ok=True))
        if p == '/rede/sair':
            if REDE is not None:
                REDE.sair()
                log('rede: desligada (saiu da conta)')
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
            return self._json(200, iniciar_login(d.get('provedor'), conta=str(d.get('conta') or '') or None))
        if p == '/contas/manter':   # confere agora (sem mandar aviso no chat): renova o ChatGPT parado e lista o que vence
            return self._json(200, {'avisos': manter_logins(avisar=False)})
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
            ev, seq = esperar_eventos(int(d.get('desde', -1)), min(float(d.get('esperar', 25)), 30), bool(d.get('espectador')))
            return self._json(200, {'eventos': ev, 'seq': seq})
        if p == '/caixa/lida':
            with _trava_global:
                caixa_ = ler_json(CAIXA, [])
                gravar_json(CAIXA, [m for m in caixa_ if m.get('id') != d.get('id')])
            gm = next((m.get('gota') for m in caixa_ if m.get('id') == d.get('id')), None)
            if gm:
                conversa_lida(gm)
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
        if p == '/dock/config':
            return self._json(200, dock_config(d))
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
            r_ = salvar_gota(d.get('gota') or {})
            return self._json(400 if r_.get('erro') else 200, r_)
        if p == '/gotas/apagar':
            lista = [x for x in gotas() if x['id'] != d.get('id')]
            if not lista:
                return self._json(400, {'erro': 'Precisa sobrar pelo menos uma gota'})
            gravar_json(GOTAS, lista)
            if REDE is not None:
                REDE.atualizar_presenca()
            try: os.remove(f'{EST}/{d.get("id")}.json')
            except Exception: pass
            conversa_apagar(d.get('id'))
            return self._json(200, {'ok': True})
        if p == '/nova':
            g = gota(d.get('gota', 'gota'))
            gravar_json(f'{EST}/{g["id"]}.json', {})
            conversa_add(g['id'], 'sistema', 'Nova conversa', origem='app')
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
        if p.startswith('/integracoes'):
            return self.rota_integracoes(p, d)
        if p.startswith('/email'):
            return self.rota_email(p, d)
        if p == '/parar':   # interrompe a resposta em andamento (gotas do Claude e do ChatGPT)
            gid = gota(d.get('gota', 'gota'))['id']
            ok = parar_gota(gid)
            log(f'parar {gid}: {"ok" if ok else "nada rodando"}')
            return self._json(200, {'ok': ok})
        if p == '/corrigir':   # para a resposta atual e manda a correção na mesma conversa
            texto_ = (d.get('texto') or '').strip()
            if not texto_:
                return self._json(400, {'erro': 'mensagem vazia'})
            parar_gota(gota(d.get('gota', 'gota'))['id'])
            d = dict(d, texto=prefixo_correcao() + texto_, mostrar=d.get('mostrar') or texto_)
            p = '/chat'
        if p == '/chat':
            r_ = conversar(d, origem='app')
            return self._json(r_.pop('_codigo', 200), r_)
        self._json(404, {'erro': 'não encontrado'})

    def rota_integracoes(self, p, d):
        """Painel de Integrações do app (servidores MCP)."""
        if I is None:
            return self._json(200, {'erro': 'As integrações não estão disponíveis nesta versão do cérebro.'})
        if p == '/integracoes':
            # só gotas que usam ferramentas (Claude, Codex ou Automática); as de API não têm acesso a ferramentas
            gs = [{'id': x['id'], 'nome': x['nome'], 'cor': x.get('cor', 'azul')} for x in gotas()
                  if x.get('provedor') in ('auto', 'claude', 'codex')]
            return self._json(200, {'conectadas': I.listar(), 'destaques': I.destaques(), 'gotas': gs})
        if p == '/integracoes/buscar':
            try:
                return self._json(200, {'itens': I.buscar(d.get('q', ''))})
            except Exception as ex:
                return self._json(200, {'itens': [], 'erro': f'catálogo indisponível: {str(ex)[:120]}'})
        if p == '/integracoes/detalhe':
            try:
                return self._json(200, I.detalhe(d.get('registro', '')))
            except Exception as ex:
                return self._json(200, {'erro': str(ex)[:200]})
        if p == '/integracoes/conectar':
            try:
                r_ = I.conectar(d.get('registro'), d.get('valores'), d.get('gotas'), d.get('custom'))
                x_ = I.pegar(r_['id'])
                log(f'integração adicionada: {x_["nome"] if x_ else r_["id"]}')
                return self._json(200, r_)
            except Exception as ex:
                log(f'integração conectar: {ex}')
                return self._json(200, {'erro': str(ex)[:200]})
        if p == '/integracoes/status':
            x_ = I.pegar(d.get('id', ''))
            return self._json(200, {'estado': x_['estado'], 'erro': x_.get('erro', ''), 'ferramentas': x_.get('n_ferramentas', 0)}
                              if x_ else {'estado': 'removida', 'erro': '', 'ferramentas': 0})
        if p == '/integracoes/permissao':
            try:
                I.permissao(d.get('id', ''), d.get('gota', ''), d.get('modo', 'nao'))
                return self._json(200, {'ok': True})
            except Exception as ex:
                return self._json(200, {'erro': str(ex)[:200]})
        if p == '/integracoes/icone':   # logotipo do app (PNG em base64; vazio se não houver)
            try:
                return self._json(200, {'png_base64': I.icone_base64(d.get('registro', ''), d.get('id', ''))})
            except Exception as ex:
                return self._json(200, {'png_base64': '', 'erro': str(ex)[:120]})
        if p == '/integracoes/testar':
            return self._json(200, I.testar(d.get('id', '')))
        if p == '/integracoes/relogar':
            try:
                return self._json(200, {'abrir': I.relogar(d.get('id', ''))})
            except Exception as ex:
                return self._json(200, {'erro': str(ex)[:200]})
        if p == '/integracoes/remover':
            x_ = I.pegar(d.get('id', ''))
            I.remover(d.get('id', ''))
            if x_:
                log(f'integração removida: {x_["nome"]}')
            return self._json(200, {'ok': True})
        self._json(404, {'erro': 'não encontrado'})

    def rota_email(self, p, d):
        """Tela de E-mail do app: e-mails vindos das notificações do app do celular e contas por senha de app."""
        if E is None:
            return self._json(200, {'erro': 'O e-mail não está disponível nesta versão do cérebro.'})
        try:
            if p == '/email':
                return self._json(200, {'contas': E.listar(), 'provedores': E.provedores_app(), 'recebidos': E.R.status()})
            if p == '/email/notificacao':   # o app repassa as notificações dos apps de e-mail (Mãos da Gota)
                n = E.R.guardar(d.get('itens') if isinstance(d.get('itens'), list) else [])
                return self._json(200, {'ok': True, 'novos': n})
            if p == '/email/recebidos/apagar':
                E.R.apagar_tudo()
                log('e-mail: histórico das notificações apagado')
                return self._json(200, {'ok': True})
            if p == '/email/adicionar':
                r_ = E.adicionar(d)
                log(f'e-mail conectado: conta {r_["conta"]["id"]} ({r_["conta"]["provedor"]}, {r_["conta"]["modo"]})')
                return self._json(200, r_)
            if p == '/email/remover':
                E.remover(str(d.get('id', '')))
                log(f'e-mail removido: conta {d.get("id")}')
                return self._json(200, {'ok': True})
            if p == '/email/modo':
                return self._json(200, {'conta': E.mudar_modo(str(d.get('id', '')), d.get('modo', ''))})
            if p == '/email/testar':
                return self._json(200, {'ok': E.testar(str(d.get('id', '')))})
        except E.Erro as ex:
            return self._json(200, {'erro': str(ex)})
        except Exception as ex:
            log(f'erro {p}: {type(ex).__name__}')
            return self._json(200, {'erro': f'Algo deu errado: {str(ex)[:160]}'})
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


def token_hook():
    try:
        return open(f'{PASTA}/token-hook').read().strip()
    except Exception:
        return ''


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
    novo = {ev: gancho('/hook', 3) for ev in ('UserPromptSubmit', 'Stop', 'Notification')}
    novo['PreToolUse'] = gancho('/hook', 130)   # o cofre pode esperar a aprovação da pessoa (ferramentas MCP)
    novo['PostToolUse'] = [dict(gancho('/hook', 5)[0], matcher='mcp__.*')]   # esconde valores do cofre nas respostas MCP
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
    if COFRE is not None:
        COFRE.fixos = {TG_ITEM}   # o token do canal do Telegram fica sempre no servidor do canal
        try:
            COFRE.abrir()   # sem PIN abre sozinho; com PIN espera a pessoa destrancar
            cofre_migrar_sync_antigo()
        except Exception as ex:
            log(f'cofre: {ex}')
        _cofre_acordar.set()
        threading.Thread(target=laco_cofre, daemon=True, name='cofre').start()
    else:
        log(f'cofre indisponível: {globals().get("_erro_cofre")}')
    gotas()
    try:
        tg_iniciar()
    except Exception as ex:
        log(f'telegram: {ex}')
    if HAB is not None:
        habilidades_migrar()
    else:
        log(f'habilidades indisponíveis: {globals().get("_erro_habilidades")}')
    pilulas()
    if I is not None:
        try:
            I.carregar_cache()
            I.escrever_configs()
        except Exception as ex:
            log(f'integrações: {ex}')
    else:
        log(f'integrações indisponíveis: {_erro_integracoes}')
    try:
        limpar_interrompidos()
    except Exception as ex:
        log(f'limpar interrompidos: {ex}')
    threading.Thread(target=agendador, daemon=True).start()
    threading.Thread(target=laco_assinaturas, daemon=True).start()
    if REDE is not None:
        try:
            REDE.carregar()   # já estava na Conta Gota: liga a rede sozinha
        except Exception as ex:
            log(f'rede: {ex}')
    else:
        log(f'rede indisponível: {_erro_rede}')
    log('servidor iniciado')
    ThreadingHTTPServer(('127.0.0.1', PORTA), H).serve_forever()

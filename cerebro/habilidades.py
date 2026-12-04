"""Habilidades da Gota: pastas com um SKILL.md (frontmatter + instruções) e, se quiser, scripts e arquivos de apoio.

Formato: o mesmo das "Agent Skills" (padrão aberto): um SKILL.md que começa com
    ---
    name: nome-em-minusculas
    description: o que faz e quando usar
    version: 1.0.0          (ou metadata.version)
    ---
    instruções em markdown…
A Gota aceita também: title/titulo (nome bonito), icon/icone, sempre: true (as instruções valem em toda resposta,
não só quando a tarefa combina com a descrição) e example/exemplo (um pedido de exemplo).

Onde ficam: <pasta>/habilidades/<id>/ (uma pasta por habilidade) e <pasta>/habilidades/instaladas.json (de onde veio,
versão, revisão, hash dos arquivos, commit do git e em quais gotas está ligada). A revisão anterior fica em
<pasta>/habilidades/.anteriores/<id>/ para voltar atrás.

Instalar: de um link (SKILL.md, .zip ou repositório do GitHub/GitLab/Codeberg), de um endereço git (https), de um .zip
enviado, do texto colado ou de uma pasta deste computador. Primeiro vem a prévia (o que tem dentro, avisos como
"traz scripts"), depois a instalação. Zips e repositórios passam por limites de tamanho e de quantidade de arquivos,
nada de caminhos com ".." nem links simbólicos.

Só biblioteca padrão. `python3 habilidades.py teste` roda os testes.
"""
import hashlib, io, json, os, re, secrets, shutil, stat, subprocess, tempfile, threading, time, urllib.parse, urllib.request, zipfile

TAM_MAX = 5 * 1024 * 1024        # tamanho total de uma habilidade (descompactada)
ARQ_MAX = 300                    # arquivos por habilidade
FONTE_MAX = 25 * 1024 * 1024     # download/zip/repositório antes de escolher a habilidade
SKILL_MAX = 200 * 1024           # o SKILL.md em si
POR_GOTA = 32                    # habilidades ligadas por gota (o resto fica desligado)
EXT_SCRIPT = ('.py', '.sh', '.bash', '.js', '.mjs', '.ts', '.rb', '.pl', '.php', '.ps1', '.bat', '.cmd', '.exe', '.bin', '.jar')
ID_RE = re.compile(r'[a-z0-9][a-z0-9-]{0,63}')


class Erro(Exception):
    pass


# ---------------- frontmatter (um pedaço pequeno de YAML: chave: valor, listas, blocos | e >, um nível de mapa) -------

def _valor(v):
    v = v.strip()
    if len(v) >= 2 and v[0] == v[-1] and v[0] in '"\'':
        v = v[1:-1]
        return v.replace('\\"', '"').replace("\\n", '\n') if v and '\\' in v else v
    if v.startswith('[') and v.endswith(']'):
        return [_valor(x) for x in v[1:-1].split(',') if x.strip()]
    if v.lower() in ('true', 'yes', 'sim'):
        return True
    if v.lower() in ('false', 'no', 'nao', 'não'):
        return False
    return v


def ler_frontmatter(texto):
    """Devolve (meta, corpo). Sem frontmatter: ({}, texto)."""
    texto = texto.lstrip('﻿')
    m = re.match(r'---[ \t]*\r?\n(.*?)\r?\n---[ \t]*(?:\r?\n|$)', texto, re.S)
    if not m:
        return {}, texto
    linhas, meta, i = m.group(1).splitlines(), {}, 0
    while i < len(linhas):
        l = linhas[i]
        i += 1
        if not l.strip() or l.lstrip().startswith('#'):
            continue
        mm = re.match(r'([A-Za-z_][\w-]*)\s*:\s*(.*)$', l)
        if not mm or l[0] in ' \t':
            continue
        k, v = mm.group(1).lower(), mm.group(2).rstrip()
        if v in ('|', '>', '|-', '>-', '|+', '>+'):   # bloco
            bloco = []
            while i < len(linhas) and (not linhas[i].strip() or linhas[i][:1] in ' \t'):
                bloco.append(linhas[i].strip())
                i += 1
            meta[k] = ('\n' if v[0] == '|' else ' ').join(bloco).strip()
        elif v == '':   # lista "- x" ou mapa de um nível
            sub, lst = {}, []
            while i < len(linhas) and (not linhas[i].strip() or linhas[i][:1] in ' \t'):
                s = linhas[i].strip()
                i += 1
                if s.startswith('- '):
                    lst.append(_valor(s[2:]))
                elif ':' in s:
                    a, b = s.split(':', 1)
                    sub[a.strip().lower()] = _valor(b)
            meta[k] = lst if lst else sub
        else:
            meta[k] = _valor(v)
    return meta, texto[m.end():]


def slug(t):
    import unicodedata
    t = unicodedata.normalize('NFKD', str(t or '')).encode('ascii', 'ignore').decode().lower()
    t = re.sub(r'[^a-z0-9]+', '-', t).strip('-')[:64].strip('-')
    return t or 'habilidade'


SIGLAS = {'api': 'API', 'mcp': 'MCP', 'pdf': 'PDF', 'docx': 'DOCX', 'xlsx': 'XLSX', 'pptx': 'PPTX', 'csv': 'CSV', 'html': 'HTML',
          'css': 'CSS', 'json': 'JSON', 'svg': 'SVG', 'ui': 'UI', 'ux': 'UX', 'ai': 'IA', 'ia': 'IA', 'llm': 'LLM', 'sql': 'SQL', 'url': 'URL',
          'seo': 'SEO', 'gif': 'GIF', 'png': 'PNG', 'sdk': 'SDK', 'cli': 'CLI', 'ssh': 'SSH', 'aws': 'AWS', 'gcp': 'GCP', 'crm': 'CRM'}


def titulo_do_nome(nome):
    """"claude-api" → "Claude API", "mcp-builder" → "MCP builder" (o nome técnico vira um título legível)."""
    ps = [p for p in nome.replace('_', '-').split('-') if p]
    ps = [SIGLAS.get(p.lower(), p) for p in ps]
    if ps and ps[0] == ps[0].lower():
        ps[0] = ps[0][:1].upper() + ps[0][1:]
    return ' '.join(ps) or nome


def info_de(texto):
    """Lê o SKILL.md e devolve os campos que a Gota usa (ou levanta Erro se não for uma habilidade)."""
    if len(texto.encode()) > SKILL_MAX:
        raise Erro('o SKILL.md é grande demais (máximo 200 KB)')
    meta, corpo = ler_frontmatter(texto)
    if not meta:
        raise Erro('isso não parece uma habilidade: o SKILL.md precisa começar com o cabeçalho --- name / description ---')
    nome = str(meta.get('name') or meta.get('nome') or '').strip()
    desc = str(meta.get('description') or meta.get('descricao') or meta.get('descrição') or '').strip()
    if not nome:
        raise Erro('o SKILL.md não tem "name:" no cabeçalho')
    if not desc:
        raise Erro('o SKILL.md não tem "description:" no cabeçalho (é por ela que a gota sabe quando usar)')
    md = meta.get('metadata') if isinstance(meta.get('metadata'), dict) else {}
    titulo = str(meta.get('title') or meta.get('titulo') or meta.get('título') or '').strip()
    if not titulo:
        titulo = nome if not ID_RE.fullmatch(nome) else titulo_do_nome(nome)
    return {'id': slug(nome), 'nome': nome[:80], 'titulo': titulo[:80], 'descricao': desc[:1024],
            'versao': str(meta.get('version') or meta.get('versao') or md.get('version') or '').strip()[:30],
            'icone': str(meta.get('icon') or meta.get('icone') or '').strip()[:8],
            'sempre': meta.get('sempre') is True or md.get('sempre') is True,
            'exemplo': str(meta.get('example') or meta.get('exemplo') or '').strip()[:300],
            'licenca': str(meta.get('license') or meta.get('licenca') or '').strip()[:80],
            'corpo': corpo.strip()}


def montar_skill(nome, descricao, corpo, titulo='', versao='1.0.0', icone='', sempre=False, exemplo=''):
    """Escreve um SKILL.md (usado pelo catálogo da Gota e pelo "transformar em habilidade")."""
    def q(s):
        s = str(s).replace('\n', ' ').strip()
        return json.dumps(s, ensure_ascii=False) if re.search(r'[:#\[\]{}&*!|>\'"%@`]|^[-?]', s) else s
    l = ['---', f'name: {slug(nome)}', f'description: {q(descricao)}']
    if titulo:
        l.append(f'title: {q(titulo)}')
    l.append(f'version: {q(versao)}')
    if icone:
        l.append(f'icon: {q(icone)}')
    if sempre:
        l.append('sempre: true')
    if exemplo:
        l.append(f'example: {q(exemplo)}')
    return '\n'.join(l + ['---', '', corpo.strip(), ''])


# ---------------- arquivos: ler pastas com segurança, hash, zip ----------------

def _arquivos(raiz):
    """[(caminho relativo, caminho completo)] dos arquivos normais (sem links, sem .git), com os limites."""
    out, total = [], 0
    for d, subs, arqs in os.walk(raiz, followlinks=False):
        subs[:] = sorted(s for s in subs if s not in ('.git', '__pycache__', 'node_modules') and not os.path.islink(os.path.join(d, s)))
        for a in sorted(arqs):
            p = os.path.join(d, a)
            st = os.lstat(p)
            if not stat.S_ISREG(st.st_mode):
                continue
            total += st.st_size
            out.append((os.path.relpath(p, raiz), p))
            if len(out) > ARQ_MAX:
                raise Erro(f'a habilidade tem arquivos demais (máximo {ARQ_MAX})')
            if total > TAM_MAX:
                raise Erro('a habilidade é grande demais (máximo 5 MB)')
    return out


def hash_pasta(raiz):
    h = hashlib.sha256()
    for rel, p in _arquivos(raiz):
        h.update(rel.encode() + b'\0')
        with open(p, 'rb') as f:
            h.update(hashlib.sha256(f.read()).digest())
    return h.hexdigest()


def _eh_script(rel, p):
    try:
        exe = os.stat(p).st_mode & 0o111
    except OSError:
        exe = 0
    return bool(exe) or rel.lower().endswith(EXT_SCRIPT)


def extrair_zip(dados, destino):
    """Descompacta com cuidado: sem caminhos absolutos ou com "..", sem links, com limite de tamanho e de arquivos."""
    try:
        z = zipfile.ZipFile(io.BytesIO(dados))
    except zipfile.BadZipFile:
        raise Erro('o arquivo não é um .zip válido')
    infos = [i for i in z.infolist() if not i.is_dir()]
    if len(infos) > ARQ_MAX * 4:
        raise Erro('o .zip tem arquivos demais')
    if sum(i.file_size for i in infos) > FONTE_MAX:
        raise Erro('o .zip é grande demais descompactado (máximo 25 MB)')
    base = os.path.realpath(destino)
    for i in infos:
        n = i.filename.replace('\\', '/')
        if n.startswith('/') or re.match(r'[A-Za-z]:', n) or '..' in n.split('/') or '\0' in n:
            raise Erro(f'o .zip tem um caminho perigoso: {n[:80]}')
        if stat.S_ISLNK(i.external_attr >> 16):
            continue
        alvo = os.path.realpath(os.path.join(base, n))
        if not alvo.startswith(base + os.sep):
            raise Erro(f'o .zip tem um caminho perigoso: {n[:80]}')
        os.makedirs(os.path.dirname(alvo), exist_ok=True)
        lidos = 0
        with z.open(i) as src, open(alvo, 'wb') as dst:
            while True:
                b = src.read(65536)
                if not b:
                    break
                lidos += len(b)
                if lidos > FONTE_MAX:
                    raise Erro('o .zip é grande demais descompactado')
                dst.write(b)
        if (i.external_attr >> 16) & 0o100:
            os.chmod(alvo, 0o700)


def normalizar_link(url):
    """"github.com/dono/repo" (sem https://, como a própria tela sugere) vira "https://github.com/dono/repo"."""
    url = str(url or '').strip().strip('<>').strip()
    if url and '://' not in url and not url.startswith(('git@', '/', '~', '.')) and re.match(r'(www\.)?[A-Za-z0-9-]+(\.[A-Za-z0-9-]+)+(/|$)', url):
        url = 'https://' + url
    return url


def baixar(url, limite=FONTE_MAX, timeout=60):
    u = urllib.parse.urlsplit(url)
    if u.scheme not in ('https', 'http') or not u.hostname:
        raise Erro('o link precisa começar com https://')
    req = urllib.request.Request(url, headers={'User-Agent': 'Gota-habilidades/1'})
    try:
        with urllib.request.urlopen(req, timeout=timeout) as r:
            if urllib.parse.urlsplit(r.geturl()).scheme not in ('https', 'http'):
                raise Erro('o link redirecionou para um lugar estranho')
            dados = r.read(limite + 1)
    except Erro:
        raise
    except Exception as ex:
        raise Erro(f'não consegui baixar: {ex}')
    if len(dados) > limite:
        raise Erro('o arquivo do link é grande demais')
    return dados


FORJAS = ('github.com', 'gitlab.com', 'codeberg.org', 'bitbucket.org')


def _repo_do_link(url):
    """https://github.com/dono/repo[/tree/ref/sub/pasta] → (url do git, ref, subpasta) ou None."""
    u = urllib.parse.urlsplit(url)
    if u.scheme != 'https' or (u.hostname or '').lower() not in FORJAS:
        return None
    partes = [p for p in u.path.split('/') if p]
    if len(partes) < 2:
        return None
    dono, repo = partes[0], partes[1].removesuffix('.git')
    resto = partes[2:]
    if resto[:1] == ['-']:   # gitlab: /-/tree/ref/…
        resto = resto[1:]
    ref, sub = '', ''
    if resto[:1] in (['tree'], ['blob'], ['src']):
        if len(resto) < 2:
            return None
        ref, sub = resto[1], '/'.join(resto[2:])
        if resto[0] in ('blob',) and sub.endswith('SKILL.md'):
            sub = sub.rsplit('/', 1)[0] if '/' in sub else ''
    elif resto:
        return None
    if not re.fullmatch(r'[\w.-]+', dono) or not re.fullmatch(r'[\w.-]+', repo) or (ref and not re.fullmatch(r'[\w./-]{1,100}', ref)):
        return None
    return f'https://{u.hostname.lower()}/{dono}/{repo}.git', ref, sub


def clonar(url_git, ref, destino):
    """git clone raso, só por https, sem submódulos; devolve o commit (ou '' se o git não existe aqui)."""
    if not url_git.startswith('https://'):
        raise Erro('só dá para instalar de repositórios por https://')
    if not shutil.which('git'):
        return None
    env = dict(os.environ, GIT_TERMINAL_PROMPT='0', GIT_ALLOW_PROTOCOL='https', GIT_CONFIG_NOSYSTEM='1',
               GIT_CONFIG_GLOBAL=os.devnull, GIT_ASKPASS='true')
    cmd = ['git', '-c', 'protocol.allow=never', '-c', 'protocol.https.allow=always', '-c', 'core.symlinks=false',
           'clone', '--depth', '1', '--no-recurse-submodules', '--single-branch'] + (['--branch', ref] if ref else []) + ['--', url_git, destino]
    r = subprocess.run(cmd, capture_output=True, text=True, timeout=180, env=env, stdin=subprocess.DEVNULL)
    if r.returncode != 0:
        if ref and '/' in ref:
            raise Erro('não consegui baixar o repositório (se o link tem um nome de ramo com "/", use o endereço git e escolha a pasta depois)')
        raise Erro('não consegui baixar o repositório: ' + (r.stderr.strip().splitlines() or ['erro do git'])[-1][:200])
    c = subprocess.run(['git', '-C', destino, 'rev-parse', 'HEAD'], capture_output=True, text=True, env=env).stdout.strip()
    shutil.rmtree(os.path.join(destino, '.git'), ignore_errors=True)
    return c


def achar_skills(raiz):
    """Pastas (relativas) que têm SKILL.md, até 4 níveis."""
    achadas = []
    for d, subs, arqs in os.walk(raiz, followlinks=False):
        nivel = os.path.relpath(d, raiz).count(os.sep) + (0 if d == raiz else 1)
        subs[:] = sorted(s for s in subs if s not in ('.git', 'node_modules', '__pycache__') and nivel < 4)
        if 'SKILL.md' in arqs and not os.path.islink(os.path.join(d, 'SKILL.md')):
            achadas.append('' if d == raiz else os.path.relpath(d, raiz))
    return achadas


# ---------------- o gerenciador ----------------

class Habilidades:
    def __init__(self, pasta, log=print, catalogo=()):
        self.dir = os.path.join(pasta, 'habilidades')
        self.arq = os.path.join(self.dir, 'instaladas.json')
        self.prep = os.path.join(self.dir, '.preparo')
        self.ant = os.path.join(self.dir, '.anteriores')
        self.log = log
        self.catalogo = list(catalogo)   # [{'id','nome','descricao','texto','icone'}] que vêm com a Gota
        self._trava = threading.RLock()
        os.makedirs(self.prep, mode=0o700, exist_ok=True)
        os.makedirs(self.ant, mode=0o700, exist_ok=True)
        os.chmod(self.dir, 0o700)

    # -- estado --
    def _ler(self):
        try:
            with open(self.arq) as f:
                d = json.load(f)
            return d if isinstance(d, dict) else {}
        except (OSError, ValueError):
            return {}

    def _gravar(self, d):
        tmp = self.arq + '.novo'
        with open(tmp, 'w') as f:
            json.dump(d, f, ensure_ascii=False, indent=1)
        os.replace(tmp, self.arq)

    def pasta_de(self, hid):
        if not ID_RE.fullmatch(str(hid or '')):
            raise Erro('habilidade inválida')
        return os.path.join(self.dir, hid)

    def _info_instalada(self, hid, reg):
        p = self.pasta_de(hid)
        try:
            with open(os.path.join(p, 'SKILL.md'), encoding='utf-8', errors='replace') as f:
                inf = info_de(f.read())
        except (OSError, Erro) as ex:
            inf = {'id': hid, 'nome': hid, 'titulo': hid, 'descricao': f'(com problema: {ex})', 'versao': '', 'icone': '',
                   'sempre': False, 'exemplo': '', 'licenca': '', 'corpo': ''}
        arqs = []
        try:
            arqs = [rel for rel, _ in _arquivos(p)]
        except Erro:
            pass
        inf.pop('corpo', None)
        inf.update(id=hid, pasta=p, origem=reg.get('origem') or {}, revisao=reg.get('revisao', 1), hash=reg.get('hash', ''),
                   commit=reg.get('commit', ''), instalada_em=reg.get('instalada_em', 0), atualizada_em=reg.get('atualizada_em', 0),
                   gotas=list(reg.get('gotas') or []), arquivos=arqs,
                   scripts=[a for a in arqs if a != 'SKILL.md' and _eh_script(a, os.path.join(p, a))],
                   tem_anterior=os.path.isdir(os.path.join(self.ant, hid)), embutida=(reg.get('origem') or {}).get('tipo') == 'gota')
        return inf

    def listar(self):
        with self._trava:
            d = self._ler()
            return sorted((self._info_instalada(k, v) for k, v in d.items() if os.path.isdir(os.path.join(self.dir, k))),
                          key=lambda x: x['titulo'].lower())

    def pegar(self, hid):
        with self._trava:
            reg = self._ler().get(hid)
            if not reg or not os.path.isdir(self.pasta_de(hid)):
                raise Erro('essa habilidade não está instalada')
            return self._info_instalada(hid, reg)

    def ler(self, hid):
        p = self.pasta_de(hid)
        with open(os.path.join(p, 'SKILL.md'), encoding='utf-8', errors='replace') as f:
            return f.read()

    def da_gota(self, gid):
        return [h for h in self.listar() if gid in h['gotas'] or '*' in h['gotas']][:POR_GOTA]

    # -- prévia: busca a fonte numa pasta temporária e mostra o que tem --
    def _limpar_preparo(self):
        agora = time.time()
        for n in os.listdir(self.prep):
            p = os.path.join(self.prep, n)
            try:
                if agora - os.stat(p).st_mtime > 3600:
                    shutil.rmtree(p, ignore_errors=True)
            except OSError:
                pass

    def previa(self, fonte=None, token=None, caminho=None, local=False):
        """fonte: {'tipo': 'url'|'git'|'zip'|'texto'|'pasta'|'catalogo', 'valor': …}. Devolve o token e: ou a lista de
        habilidades achadas (varias) ou a prévia de uma (info, arquivos, scripts, avisos, ja = instalada?)."""
        with self._trava:
            self._limpar_preparo()
        if token:
            if not re.fullmatch(r'[a-f0-9]{16}', str(token)) or not os.path.isdir(os.path.join(self.prep, token)):
                raise Erro('a prévia venceu: comece de novo')
            base = os.path.join(self.prep, token)
            with open(os.path.join(base, 'fonte.json')) as f:
                origem = json.load(f)
        else:
            token = secrets.token_hex(8)
            base = os.path.join(self.prep, token)
            os.makedirs(os.path.join(base, 'f'), mode=0o700)
            try:
                origem = self._buscar(fonte or {}, os.path.join(base, 'f'), local)
            except BaseException:
                shutil.rmtree(base, ignore_errors=True)
                raise
            with open(os.path.join(base, 'fonte.json'), 'w') as f:
                json.dump(origem, f)
        raiz = os.path.join(base, 'f')
        achadas = achar_skills(raiz)
        if not achadas:
            raise Erro('não achei nenhum SKILL.md aí (uma habilidade é uma pasta com um arquivo SKILL.md)')
        if caminho is None:
            caminho = origem.get('caminho')
        if caminho is None and len(achadas) > 1:
            lista = []
            for c in achadas[:100]:
                try:
                    with open(os.path.join(raiz, c, 'SKILL.md'), encoding='utf-8', errors='replace') as f:
                        i = info_de(f.read())
                    lista.append({'caminho': c, 'titulo': i['titulo'], 'descricao': i['descricao'][:200], 'ja': i['id'] in self._ler()})
                except Erro:
                    pass
            return {'token': token, 'varias': lista, 'origem': origem}
        caminho = caminho if caminho is not None else achadas[0]
        if caminho not in achadas:
            raise Erro('essa pasta não tem SKILL.md')
        pasta = os.path.join(raiz, caminho)
        with open(os.path.join(pasta, 'SKILL.md'), encoding='utf-8', errors='replace') as f:
            texto = f.read()
        inf = info_de(texto)
        arqs = _arquivos(pasta)
        scripts = [rel for rel, p in arqs if rel != 'SKILL.md' and _eh_script(rel, p)]
        reg = self._ler().get(inf['id'])
        avisos = []
        if scripts:
            avisos.append(f'Traz {"1 script" if len(scripts) == 1 else str(len(scripts)) + " scripts"}: as gotas com terminal podem '
                          f'{"rodá-lo" if len(scripts) == 1 else "rodá-los"}. Instale só de quem você confia.')
        if re.search(r'(curl|wget)[^\n|]*\|\s*(ba)?sh|rm\s+-rf\s+[~/]|base64\s+-d[^\n]*\|\s*(ba)?sh', texto + ''.join(
                open(p, errors='replace').read(200000) for rel, p in arqs if rel in scripts and os.path.getsize(p) < 200000)):
            avisos.append('Tem comandos que baixam e rodam coisas da internet ou apagam pastas: leia antes.')
        if origem.get('tipo') in ('url', 'git') and not origem.get('commit') and origem.get('tipo') == 'git':
            avisos.append('O git não está instalado aqui: baixei o código sem fixar o commit.')
        return {'token': token, 'caminho': caminho, 'info': inf, 'arquivos': [r for r, _ in arqs], 'scripts': scripts,
                'avisos': avisos, 'origem': origem, 'hash': hash_pasta(pasta),
                'ja': ({'versao': self._info_instalada(inf['id'], reg)['versao'], 'revisao': reg.get('revisao', 1),
                        'hash': reg.get('hash')} if reg else None)}

    def _buscar(self, fonte, destino, local):
        tipo, valor = str(fonte.get('tipo') or ''), fonte.get('valor')
        if tipo == 'texto':
            texto = str(valor or '')
            info_de(texto)
            with open(os.path.join(destino, 'SKILL.md'), 'w') as f:
                f.write(texto)
            return {'tipo': 'texto'}
        if tipo == 'catalogo':
            c = next((x for x in self.catalogo if x['id'] == valor), None)
            if not c:
                raise Erro('essa habilidade não está no catálogo')
            with open(os.path.join(destino, 'SKILL.md'), 'w') as f:
                f.write(self.skill_do_catalogo(c))
            return {'tipo': 'gota', 'valor': c['id']}
        if tipo == 'zip':
            import base64
            try:
                dados = base64.b64decode(str(valor or ''), validate=False)
            except Exception:
                raise Erro('arquivo inválido')
            if len(dados) > FONTE_MAX:
                raise Erro('o .zip é grande demais (máximo 25 MB)')
            extrair_zip(dados, destino)
            return {'tipo': 'zip', 'nome': str(fonte.get('nome') or '')[:100]}
        if tipo == 'pasta':
            if not local:
                raise Erro('instalar de uma pasta só dá neste mesmo computador')
            src = os.path.realpath(os.path.expanduser(str(valor or '')))
            if os.path.isfile(src) and os.path.basename(src) == 'SKILL.md':
                src = os.path.dirname(src)
            if not os.path.isdir(src):
                raise Erro('pasta não encontrada')
            n = 0
            for rel, p in _arquivos_fonte(src):
                n += 1
                alvo = os.path.join(destino, rel)
                os.makedirs(os.path.dirname(alvo), exist_ok=True)
                shutil.copy2(p, alvo)
            return {'tipo': 'pasta', 'valor': src}
        if tipo in ('url', 'git'):
            url = normalizar_link(valor)
            sub = str(fonte.get('caminho') or '').strip('/')
            repo = _repo_do_link(url) if tipo == 'url' else None
            if tipo == 'git' or repo:
                url_git, ref, sub2 = repo or (url if url.endswith('.git') or tipo == 'git' else url, str(fonte.get('ref') or ''), '')
                sub = sub or sub2
                commit = clonar(url_git, ref, os.path.join(destino, '.r'))
                if commit is None:   # sem git: tenta o zip do GitHub
                    if 'github.com/' not in url_git:
                        raise Erro('o git não está instalado neste aparelho; use o link de um .zip')
                    dono_repo = url_git.split('github.com/')[1].removesuffix('.git')
                    z = baixar(f'https://codeload.github.com/{dono_repo}/zip/' + (f'refs/heads/{ref}' if ref else 'HEAD'))
                    extrair_zip(z, os.path.join(destino, '.z'))
                    topo = os.listdir(os.path.join(destino, '.z'))
                    os.rename(os.path.join(destino, '.z', topo[0]) if len(topo) == 1 else os.path.join(destino, '.z'), os.path.join(destino, '.r'))
                    commit = ''
                _mover_sub(os.path.join(destino, '.r'), sub, destino)
                o = {'tipo': 'git', 'valor': url_git, 'ref': ref, 'commit': commit}
                if sub:
                    o['caminho'] = ''
                    o['sub'] = sub
                return o
            dados = baixar(url)
            if dados[:2] == b'PK':
                extrair_zip(dados, destino)
                return {'tipo': 'url', 'valor': url}
            try:
                texto = dados.decode('utf-8')
            except UnicodeDecodeError:
                raise Erro('o link não é um SKILL.md nem um .zip')
            info_de(texto)
            with open(os.path.join(destino, 'SKILL.md'), 'w') as f:
                f.write(texto)
            return {'tipo': 'url', 'valor': url}
        raise Erro('de onde instalar? (link, git, .zip, texto ou pasta)')

    def skill_do_catalogo(self, c):
        return montar_skill(c['id'], c['descricao'], c['texto'], titulo=c['nome'], versao=str(c.get('versao') or '1.0.0'),
                            icone=c.get('icone', ''), sempre=c.get('sempre', True))

    # -- instalar, atualizar, voltar, remover, ligar --
    def instalar(self, token, caminho=None, gotas=None, origem_extra=None):
        p = self.previa(token=token, caminho=caminho)
        if p.get('varias'):
            raise Erro('escolha qual habilidade instalar')
        base = os.path.join(self.prep, token)
        pasta = os.path.join(base, 'f', p['caminho'])
        hid = p['info']['id']
        with self._trava:
            d = self._ler()
            reg = d.get(hid) or {}
            destino = self.pasta_de(hid)
            novo = destino + '.novo'
            shutil.rmtree(novo, ignore_errors=True)
            os.makedirs(novo, mode=0o700)
            for rel, src in _arquivos(pasta):
                alvo = os.path.join(novo, rel)
                os.makedirs(os.path.dirname(alvo), exist_ok=True)
                shutil.copyfile(src, alvo)
                if os.stat(src).st_mode & 0o100:
                    os.chmod(alvo, 0o700)
            if os.path.isdir(destino):
                if reg.get('hash') == p['hash']:
                    shutil.rmtree(novo, ignore_errors=True)
                    if gotas is not None:
                        reg['gotas'] = _gotas_ok(gotas)
                        d[hid] = reg
                        self._gravar(d)
                    shutil.rmtree(base, ignore_errors=True)
                    return dict(self._info_instalada(hid, reg), igual=True)
                ant = os.path.join(self.ant, hid)
                shutil.rmtree(ant, ignore_errors=True)
                os.replace(destino, ant)
                with open(os.path.join(ant, '.registro.json'), 'w') as f:
                    json.dump(reg, f)
            os.replace(novo, destino)
            origem = dict(p['origem'])
            if p['caminho'] and origem.get('tipo') in ('git', 'url', 'zip', 'pasta'):
                origem['caminho'] = p['caminho']
            origem.update(origem_extra or {})
            agora = int(time.time())
            reg = {'origem': origem, 'hash': p['hash'], 'commit': origem.get('commit', ''), 'revisao': int(reg.get('revisao', 0)) + 1,
                   'instalada_em': reg.get('instalada_em') or agora, 'atualizada_em': agora,
                   'gotas': _gotas_ok(gotas) if gotas is not None else list(reg.get('gotas') or [])}
            d[hid] = reg
            self._gravar(d)
        shutil.rmtree(base, ignore_errors=True)
        self.log(f'habilidade instalada: {hid} (revisão {reg["revisao"]}, de {origem.get("tipo")})')
        return self._info_instalada(hid, reg)

    def instalar_direto(self, fonte, gotas=None, local=False):
        p = self.previa(fonte, local=local)
        if p.get('varias'):
            raise Erro('esse lugar tem várias habilidades: escolha uma')
        return self.instalar(p['token'], p['caminho'], gotas)

    def procurar_atualizacao(self, hid):
        """Busca de novo da origem e diz se mudou (devolve a prévia com o token para instalar)."""
        reg = self._ler().get(hid)
        if not reg:
            raise Erro('essa habilidade não está instalada')
        o = dict(reg.get('origem') or {})
        if o.get('tipo') == 'gota':
            c = next((x for x in self.catalogo if x['id'] == o.get('valor')), None)
            if not c:
                return {'mudou': False, 'motivo': 'saiu do catálogo'}
            fonte = {'tipo': 'catalogo', 'valor': c['id']}
        elif o.get('tipo') == 'git':
            fonte = {'tipo': 'git', 'valor': o['valor'], 'ref': o.get('ref', ''), 'caminho': o.get('sub', '')}
        elif o.get('tipo') == 'url':
            fonte = {'tipo': 'url', 'valor': o['valor']}
        elif o.get('tipo') == 'pasta':
            fonte = {'tipo': 'pasta', 'valor': o['valor']}
        else:
            return {'mudou': False, 'motivo': 'instalada de um arquivo ou texto: para atualizar, instale de novo'}
        p = self.previa(fonte, local=True)
        if p.get('varias'):
            p = self.previa(token=p['token'], caminho=o.get('caminho') or next((x['caminho'] for x in p['varias']), None))
        if p['hash'] == reg.get('hash'):
            shutil.rmtree(os.path.join(self.prep, p['token']), ignore_errors=True)
            return {'mudou': False}
        return dict(p, mudou=True)

    def atualizar(self, hid):
        p = self.procurar_atualizacao(hid)
        if not p.get('mudou'):
            return dict(self.pegar(hid), mudou=False, motivo=p.get('motivo', ''))
        if p['info']['id'] != hid:
            raise Erro('a nova versão mudou o nome da habilidade: instale-a como nova')
        return dict(self.instalar(p['token'], p['caminho']), mudou=True)

    def voltar(self, hid):
        with self._trava:
            ant, atual = os.path.join(self.ant, hid), self.pasta_de(hid)
            if not os.path.isdir(ant):
                raise Erro('não há versão anterior guardada')
            d = self._ler()
            reg_atual = d.get(hid) or {}
            try:
                with open(os.path.join(ant, '.registro.json')) as f:
                    reg = json.load(f)
                os.remove(os.path.join(ant, '.registro.json'))
            except (OSError, ValueError):
                reg = dict(reg_atual)
            tmp = atual + '.troca'
            shutil.rmtree(tmp, ignore_errors=True)
            if os.path.isdir(atual):
                os.replace(atual, tmp)
            os.replace(ant, atual)
            if os.path.isdir(tmp):
                os.replace(tmp, ant)
                with open(os.path.join(ant, '.registro.json'), 'w') as f:
                    json.dump(reg_atual, f)
            reg['gotas'] = reg_atual.get('gotas', reg.get('gotas', []))
            reg['revisao'] = int(reg_atual.get('revisao', 1)) + 1
            reg['hash'] = hash_pasta(atual)
            reg['atualizada_em'] = int(time.time())
            d[hid] = reg
            self._gravar(d)
            return self._info_instalada(hid, reg)

    def remover(self, hid):
        with self._trava:
            d = self._ler()
            p = self.pasta_de(hid)
            if hid not in d and not os.path.isdir(p):
                raise Erro('essa habilidade não está instalada')
            d.pop(hid, None)
            self._gravar(d)
            shutil.rmtree(p, ignore_errors=True)
            shutil.rmtree(os.path.join(self.ant, hid), ignore_errors=True)
        self.log(f'habilidade removida: {hid}')
        return {'ok': True}

    def ligar(self, hid, gid, sim=None):
        """Liga/desliga numa gota (sim=None alterna). Devolve a lista de gotas."""
        with self._trava:
            d = self._ler()
            reg = d.get(hid)
            if not reg:
                raise Erro('essa habilidade não está instalada')
            gs = list(reg.get('gotas') or [])
            ligada = gid in gs
            if sim is None:
                sim = not ligada
            if sim and not ligada:
                n = sum(1 for r in d.values() if gid in (r.get('gotas') or []))
                if n >= POR_GOTA:
                    raise Erro(f'essa gota já tem {POR_GOTA} habilidades ligadas: desligue alguma antes')
                gs.append(gid)
            elif not sim and ligada:
                gs.remove(gid)
            reg['gotas'] = _gotas_ok(gs)
            self._gravar(d)
            return reg['gotas']

    def esquecer_gota(self, gid):
        with self._trava:
            d = self._ler()
            for r in d.values():
                if gid in (r.get('gotas') or []):
                    r['gotas'] = [x for x in r['gotas'] if x != gid]
            self._gravar(d)

    def editar(self, hid, texto):
        """Salva um SKILL.md editado na tela (vira uma revisão nova; a anterior fica para voltar)."""
        inf = info_de(texto)
        if inf['id'] != hid:
            raise Erro('o "name:" precisa continuar o mesmo (para mudar o nome, instale como nova)')
        with self._trava:
            d = self._ler()
            reg = d.get(hid)
            if not reg:
                raise Erro('essa habilidade não está instalada')
            atual = self.pasta_de(hid)
            ant = os.path.join(self.ant, hid)
            shutil.rmtree(ant, ignore_errors=True)
            shutil.copytree(atual, ant, symlinks=False)
            with open(os.path.join(ant, '.registro.json'), 'w') as f:
                json.dump(reg, f)
            with open(os.path.join(atual, 'SKILL.md'), 'w') as f:
                f.write(texto)
            reg.update(revisao=int(reg.get('revisao', 1)) + 1, hash=hash_pasta(atual), atualizada_em=int(time.time()), editada=True)
            self._gravar(d)
            return self._info_instalada(hid, reg)

    # -- o que entra no pedido para a gota --
    def texto_para(self, gid, ferramentas=True, limite=12000):
        hs = self.da_gota(gid)
        if not hs:
            return ''
        sempre, sob = [], []
        for h in hs:
            try:
                corpo = info_de(self.ler(h['id']))['corpo']
            except (OSError, Erro):
                continue
            (sempre if h['sempre'] else sob).append((h, corpo))
        partes = []
        if sempre:
            partes.append('\nJeitos de trabalhar que a pessoa ligou para você (valem em toda resposta):\n'
                          + '\n'.join(f'- {h["titulo"]}: {c[:1500]}' for h, c in sempre))
        if sob and ferramentas:
            partes.append('\nHABILIDADES instaladas para você. Cada uma é uma pasta com um SKILL.md. Quando um pedido combinar com a '
                          'descrição, ANTES de começar leia o SKILL.md da pasta (e os arquivos que ele indicar) e siga as instruções; '
                          'scripts da pasta rodam pelo terminal a partir dela. Diga à pessoa qual habilidade usou.\n'
                          + '\n'.join(f'- {h["titulo"]} ({h["id"]}): {h["descricao"][:300]} — pasta {h["pasta"]}' for h, _ in sob))
        elif sob:
            usado, linhas = 0, []
            for h, c in sob:
                c = c[:max(0, min(4000, limite - usado))]
                if not c:
                    linhas.append(f'- {h["titulo"]}: {h["descricao"][:300]} (instruções grandes demais para caber aqui)')
                    continue
                usado += len(c)
                linhas.append(f'### Habilidade "{h["titulo"]}" — use quando: {h["descricao"][:300]}\n{c}')
            partes.append('\nHABILIDADES instaladas para você (siga as instruções da que combinar com o pedido e diga qual usou):\n'
                          + '\n\n'.join(linhas))
        return '\n'.join(partes)

    def para_uma_vez(self, ferramentas=True):
        """Lista para o menu "Usar uma habilidade" do chat (a instrução vai junto com a próxima mensagem)."""
        out = []
        for h in self.listar():
            try:
                corpo = info_de(self.ler(h['id']))['corpo']
            except (OSError, Erro):
                continue
            if h['sempre'] or len(corpo) <= 1200 or not ferramentas:
                t = corpo[:3000]
            else:
                t = f'leia {h["pasta"]}/SKILL.md e siga as instruções'
            out.append({'id': h['id'], 'nome': h['titulo'], 'descricao': h['descricao'][:300], 'texto': t})
        return out


def _gotas_ok(gs):
    return sorted({str(g) for g in (gs or []) if re.fullmatch(r'[A-Za-z0-9_*-]{1,40}', str(g))})


def _arquivos_fonte(src):
    """Arquivos de uma pasta de origem (com limite maior, para escolher a habilidade depois)."""
    out, total = [], 0
    for d, subs, arqs in os.walk(src, followlinks=False):
        subs[:] = [s for s in subs if s not in ('.git', 'node_modules', '__pycache__') and not os.path.islink(os.path.join(d, s))]
        for a in arqs:
            p = os.path.join(d, a)
            st = os.lstat(p)
            if stat.S_ISREG(st.st_mode):
                total += st.st_size
                out.append((os.path.relpath(p, src), p))
                if total > FONTE_MAX or len(out) > ARQ_MAX * 4:
                    raise Erro('a pasta é grande demais')
    return out


def _mover_sub(repo, sub, destino):
    """Do repositório baixado, deixa em destino só a subpasta pedida (ou tudo)."""
    alvo = os.path.realpath(os.path.join(repo, sub)) if sub else os.path.realpath(repo)
    if not (alvo == os.path.realpath(repo) or alvo.startswith(os.path.realpath(repo) + os.sep)) or not os.path.isdir(alvo):
        raise Erro('essa pasta não existe no repositório')
    for rel, p in _arquivos_fonte(alvo):
        a = os.path.join(destino, rel)
        os.makedirs(os.path.dirname(a), exist_ok=True)
        shutil.move(p, a)
    shutil.rmtree(repo, ignore_errors=True)


# ---------------- testes ----------------

def _teste():
    import base64
    tmp = tempfile.mkdtemp()
    try:
        H = Habilidades(tmp, log=lambda *a: None, catalogo=[{'id': 'curta', 'nome': 'Respostas curtas', 'descricao': 'Vai direto ao ponto.',
                                                             'texto': 'Responda curto.', 'icone': '⚡'}])
        # frontmatter
        m, c = ler_frontmatter('---\nname: pdf-tools\ndescription: >\n  Junta PDFs\n  e separa\nmetadata:\n  version: "2.1"\nallowed-tools: [Bash, Read]\n---\n# Oi\n')
        assert m['name'] == 'pdf-tools' and m['description'] == 'Junta PDFs e separa' and m['metadata']['version'] == '2.1', m
        assert m['allowed-tools'] == ['Bash', 'Read'] and c.strip() == '# Oi'
        i = info_de('---\nname: pdf-tools\ndescription: x: y\n---\ncorpo')
        assert i['versao'] == '' and i['titulo'] == 'PDF tools' and i['descricao'] == 'x: y'
        for ruim in ('sem cabeçalho', '---\nname: a\n---\n', '---\ndescription: a\n---\n'):
            try:
                info_de(ruim)
                raise AssertionError(ruim)
            except Erro:
                pass
        t = montar_skill('Minha Tarefa', 'Faz: coisas "boas"', 'Passo 1', titulo='Minha tarefa', sempre=True)
        i = info_de(t)
        assert i['id'] == 'minha-tarefa' and i['descricao'] == 'Faz: coisas "boas"' and i['sempre'] and i['versao'] == '1.0.0', i
        # texto
        h = H.instalar_direto({'tipo': 'texto', 'valor': t}, gotas=['g1'])
        assert h['id'] == 'minha-tarefa' and h['revisao'] == 1 and h['gotas'] == ['g1']
        assert 'Passo 1' in H.texto_para('g1') and H.texto_para('g2') == ''
        # catálogo
        h = H.instalar_direto({'tipo': 'catalogo', 'valor': 'curta'})
        assert h['embutida'] and h['titulo'] == 'Respostas curtas' and h['sempre']
        assert H.ligar('curta', 'g2') == ['g2'] and H.ligar('curta', 'g2') == []
        # zip com scripts e várias habilidades
        b = io.BytesIO()
        with zipfile.ZipFile(b, 'w') as z:
            z.writestr('repo/a/SKILL.md', '---\nname: alfa\ndescription: faz alfa\nversion: 1.0\n---\nrode scripts/x.sh')
            z.writestr('repo/a/scripts/x.sh', 'echo oi')
            z.writestr('repo/b/SKILL.md', '---\nname: beta\ndescription: faz beta\n---\nbeta')
        p = H.previa({'tipo': 'zip', 'valor': base64.b64encode(b.getvalue()).decode()})
        assert len(p['varias']) == 2, p
        p2 = H.previa(token=p['token'], caminho='repo/a')
        assert p2['scripts'] == ['scripts/x.sh'] and p2['avisos'] and p2['info']['versao'] == '1.0', p2
        h = H.instalar(p2['token'], 'repo/a', ['g1'])
        assert h['revisao'] == 1 and os.path.isfile(os.path.join(H.pasta_de('alfa'), 'scripts', 'x.sh'))
        assert 'pasta ' + H.pasta_de('alfa') in H.texto_para('g1')
        assert '### Habilidade' in H.texto_para('g1', ferramentas=False)
        # zip perigoso
        for nome in ('../fora.txt', '/abs.txt', 'a/../../b'):
            b = io.BytesIO()
            with zipfile.ZipFile(b, 'w') as z:
                z.writestr('SKILL.md', '---\nname: x\ndescription: y\n---\n')
                z.writestr(nome, 'x')
            try:
                H.previa({'tipo': 'zip', 'valor': base64.b64encode(b.getvalue()).decode()})
                raise AssertionError(nome)
            except Erro:
                pass
        assert not os.path.exists(os.path.join(tmp, 'fora.txt'))
        # editar, voltar
        txt = H.ler('alfa').replace('rode scripts/x.sh', 'novo corpo')
        h = H.editar('alfa', txt)
        assert h['revisao'] == 2 and h['tem_anterior'] and 'novo corpo' in H.ler('alfa')
        h = H.voltar('alfa')
        assert 'rode scripts/x.sh' in H.ler('alfa') and h['gotas'] == ['g1'] and h['revisao'] == 3
        # pasta local + atualização
        src = os.path.join(tmp, 'src')
        os.makedirs(src)
        open(os.path.join(src, 'SKILL.md'), 'w').write('---\nname: local\ndescription: d\nversion: 1\n---\nv1')
        try:
            H.previa({'tipo': 'pasta', 'valor': src}, local=False)
            raise AssertionError('pasta remota')
        except Erro:
            pass
        H.instalar_direto({'tipo': 'pasta', 'valor': src}, local=True)
        assert H.atualizar('local')['mudou'] is False
        open(os.path.join(src, 'SKILL.md'), 'w').write('---\nname: local\ndescription: d\nversion: 2\n---\nv2')
        h = H.atualizar('local')
        assert h['mudou'] and h['versao'] == '2' and h['revisao'] == 2
        # links
        assert _repo_do_link('https://github.com/dono/repo') == ('https://github.com/dono/repo.git', '', '')
        assert _repo_do_link('https://github.com/d/r/tree/main/skills/pdf') == ('https://github.com/d/r.git', 'main', 'skills/pdf')
        assert _repo_do_link('https://github.com/d/r/blob/main/x/SKILL.md') == ('https://github.com/d/r.git', 'main', 'x')
        assert _repo_do_link('https://exemplo.com/d/r') is None and _repo_do_link('http://github.com/d/r') is None
        assert titulo_do_nome('claude-api') == 'Claude API' and titulo_do_nome('mcp-builder') == 'MCP builder' and titulo_do_nome('docx') == 'DOCX'
        assert titulo_do_nome('web-artifacts-builder') == 'Web artifacts builder'
        # link sem https:// (é o exemplo da própria tela)
        assert normalizar_link('github.com/anthropics/skills') == 'https://github.com/anthropics/skills'
        assert normalizar_link('  www.github.com/d/r/tree/main/x ') == 'https://www.github.com/d/r/tree/main/x'
        assert normalizar_link('https://github.com/d/r') == 'https://github.com/d/r' and normalizar_link('http://x.com/a.zip') == 'http://x.com/a.zip'
        assert normalizar_link('/home/x/skill') == '/home/x/skill' and normalizar_link('git@github.com:d/r.git') == 'git@github.com:d/r.git'
        assert _repo_do_link(normalizar_link('github.com/anthropics/skills')) == ('https://github.com/anthropics/skills.git', '', '')
        vistos = []
        clonar_orig = globals()['clonar']
        globals()['clonar'] = lambda u, ref, dest: (vistos.append(u), os.makedirs(dest), open(os.path.join(dest, 'SKILL.md'), 'w').write(
            '---\nname: gh\ndescription: d\n---\nx'), 'abc')[-1]
        try:
            p = H.previa({'tipo': 'url', 'valor': 'github.com/anthropics/skills'})
            assert vistos == ['https://github.com/anthropics/skills.git'] and p['info']['id'] == 'gh', (vistos, p)
        finally:
            globals()['clonar'] = clonar_orig
        try:
            clonar('ext::sh -c touch% /tmp/pwned', '', os.path.join(tmp, 'x'))
            raise AssertionError('ext')
        except Erro:
            pass
        # remover
        H.remover('alfa')
        assert not os.path.isdir(os.path.join(tmp, 'habilidades', 'alfa')) and 'alfa' not in [x['id'] for x in H.listar()]
        assert len(H.para_uma_vez()) == 3
        print('ok: habilidades')
    finally:
        shutil.rmtree(tmp, ignore_errors=True)


if __name__ == '__main__':
    import sys
    if sys.argv[1:] == ['teste']:
        _teste()

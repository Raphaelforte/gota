#!/usr/bin/env python3
"""E-mails que chegaram pelo app de e-mail do celular (Gmail, Outlook, Samsung Email…), SEM senha nenhuma.

O app da Gota recebe das Mãos da Gota (leitor de notificações) as notificações dos apps de e-mail e manda para cá
(rota /email/notificacao). Guardamos um histórico local: remetente, assunto, o começo do texto que apareceu na
notificação, horário, app e conta (quando o app mostra). Limite: 500 itens e 30 dias. Arquivo email-recebidos.json,
modo 600, fora do backup.

Limitação honesta: só existe o que chegou como notificação desde que a Gota foi ligada. Não há e-mails antigos nem o
corpo inteiro; com as notificações do app de e-mail desligadas, nada chega.
"""
import json, os, re, time, unicodedata

PASTA = os.environ.get('GOTA_DIR') or os.path.expanduser('~/gota')
ARQ = f'{PASTA}/email-recebidos.json'
MAX_ITENS = 500
MAX_DIAS = 30
MAX_CORPO = 4000
_EMAIL = re.compile(r'[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}')
# notificações dos apps de e-mail que não são e-mail (sincronizando, enviando, falhas…)
_RUIDO = re.compile(r'(?i)^(sincroniz|checking|verificando|enviando|sending|não foi possível enviar|couldn.t send|'
                    r'falha ao enviar|\d+ (novas? mensage|novos? e-?mail|new (message|email)))')


def _ler():
    try:
        d = json.load(open(ARQ))
        if isinstance(d, dict) and isinstance(d.get('itens'), list):
            return d
    except Exception:
        pass
    return {'seq': 0, 'itens': []}


def _gravar(d):
    os.makedirs(PASTA, exist_ok=True)
    os.umask(0o077)
    json.dump(d, open(ARQ + '.novo', 'w'), ensure_ascii=False)
    os.replace(ARQ + '.novo', ARQ)
    os.chmod(ARQ, 0o600)


def _trava():
    import fcntl
    os.makedirs(PASTA, exist_ok=True)
    f = open(f'{PASTA}/.email-recebidos.lock', 'w')
    fcntl.flock(f, fcntl.LOCK_EX)
    return f


def _limpo(s, n):
    s = re.sub(r'[​-‏‪-‮﻿]', '', str(s or ''))
    return re.sub(r'[ \t\r\f\v]+', ' ', s).strip()[:n]


def _sem_acento(s):
    return ''.join(c for c in unicodedata.normalize('NFD', s.lower()) if unicodedata.category(c) != 'Mn')


def montar(x):
    """Notificação crua do app → item do histórico (ou None se não parece um e-mail)."""
    titulo = _limpo(x.get('titulo'), 200)
    texto = str(x.get('texto') or '').strip()
    grande = str(x.get('grande') or '').strip()
    linhas = [str(l).strip() for l in (x.get('linhas') or []) if str(l).strip()][:20]
    if not titulo and not texto and not grande:
        return None
    if _RUIDO.match(titulo) or (not grande and not linhas and _RUIDO.match(texto)):
        return None
    # Gmail/Outlook/Samsung: título = remetente, texto = assunto, texto expandido = assunto + começo do e-mail
    assunto = _limpo(texto.split('\n')[0], 300)
    corpo = grande or '\n'.join(linhas) or texto
    if assunto and corpo.startswith(assunto):
        corpo = corpo[len(assunto):]
    elif not assunto and corpo:
        assunto = _limpo(corpo.split('\n')[0], 300)
        corpo = corpo[len(corpo.split('\n')[0]):]
    corpo = re.sub(r'\n\s*\n+', '\n\n', corpo.replace('\r', '')).strip()[:MAX_CORPO]
    sub = _limpo(x.get('sub'), 120)
    m = _EMAIL.search(titulo) or _EMAIL.search(str(x.get('remetente') or ''))
    try:
        quando = int(x.get('quando') or 0) / 1000 or time.time()
    except (TypeError, ValueError):
        quando = time.time()
    if quando > time.time() + 300 or quando < time.time() - MAX_DIAS * 86400:
        quando = time.time()
    pac = str(x.get('pacote') or '')[:120]
    if not re.fullmatch(r'[A-Za-z0-9_.]+', pac):
        return None
    return {'pacote': pac, 'app': _limpo(x.get('app'), 60) or pac, 'de': titulo or '(sem remetente)',
            'de_email': m.group(0) if m else '', 'assunto': assunto or '(sem assunto)', 'previa': corpo,
            'conta': sub if '@' in sub else '', 't': round(quando, 3)}


def guardar(itens):
    """Junta as notificações novas ao histórico (sem repetir: o app às vezes reposta a mesma notificação)."""
    novos = [y for y in (montar(x) for x in (itens or [])[:200] if isinstance(x, dict)) if y]
    if not novos:
        return 0
    f = _trava()
    try:
        d = _ler()
        lim = time.time() - MAX_DIAS * 86400
        l = [i for i in d['itens'] if i.get('t', 0) >= lim]
        n = 0
        for y in novos:
            igual = next((i for i in reversed(l[-80:]) if i['pacote'] == y['pacote'] and i['de'] == y['de']
                          and i['assunto'] == y['assunto'] and abs(i['t'] - y['t']) < 2 * 86400
                          and (i['previa'][:120] == y['previa'][:120] or y['previa'].startswith(i['previa'][:60])
                               or i['previa'].startswith(y['previa'][:60]))), None)
            if igual:   # mesma notificação de novo: fica com o texto mais completo
                if len(y['previa']) > len(igual['previa']):
                    igual['previa'] = y['previa']
                igual['conta'] = igual['conta'] or y['conta']
                igual['de_email'] = igual['de_email'] or y['de_email']
                continue
            d['seq'] = int(d.get('seq', 0)) + 1
            y['id'] = f'n{d["seq"]}'
            l.append(y)
            n += 1
        l.sort(key=lambda i: i['t'])
        d['itens'] = l[-MAX_ITENS:]
        _gravar(d)
        return n
    finally:
        f.close()


def itens(dias=None):
    l = _ler()['itens']
    if dias:
        lim = time.time() - dias * 86400
        l = [i for i in l if i['t'] >= lim]
    return l


def pegar(iid):
    iid = str(iid).strip().lower()
    return next((i for i in _ler()['itens'] if i.get('id') == iid), None)


def apagar_tudo():
    f = _trava()
    try:
        d = _ler()
        d['itens'] = []
        _gravar(d)
    finally:
        f.close()


def status():
    l = _ler()['itens']
    apps = sorted({i['app'] for i in l})
    return {'total': len(l), 'ultimo': l[-1]['t'] if l else 0, 'primeiro': l[0]['t'] if l else 0, 'apps': apps}


def _data(t):
    return time.strftime('%d/%m %H:%M', time.localtime(t))


def _linha(i, previa=110):
    p = i['previa'].replace('\n', ' ')
    p = (p[:previa] + '…') if len(p) > previa else p
    conta = f' ({i["conta"]})' if i.get('conta') else ''
    return f'[{i["id"]}] {_data(i["t"])} · {i["app"]}{conta} · {i["de"]} · {i["assunto"]}' + (f' — {p}' if p else '')


AVISO = ('(Vindos das notificações do app de e-mail do celular: só o que chegou desde que a Gota passou a acompanhar, '
         'com remetente, assunto e o começo do texto. Para abrir um: email ler ID.)')


def vazio():
    return ('Ainda não chegou nenhum e-mail pelas notificações. Para a Gota acompanhar o app de e-mail do celular, a pessoa '
            'liga em app da Gota › Recursos extras › E-mail › "Usar o app de e-mail do celular" (precisa das Mãos da Gota '
            'com o acesso a notificações ligado). Só aparecem os e-mails que chegarem depois disso.')


def _pl(n, um, varios):
    return f'{n} {um if n == 1 else varios}'


def listar(dias=3, maximo=30):
    l = itens(dias)
    if not _ler()['itens']:
        return vazio()
    if not l:
        return f'Nenhum e-mail chegou pelas notificações nos últimos {_pl(dias, "dia", "dias")}.\n' + AVISO
    mostra = l[-maximo:][::-1]
    cab = ((f'1 e-mail chegou' if len(l) == 1 else f'{len(l)} e-mails chegaram') + f' pelas notificações nos últimos {_pl(dias, "dia", "dias")}'
           + (f', mostrando os {len(mostra)} mais recentes' if len(l) > len(mostra) else '') + ':')
    return cab + '\n' + '\n'.join(_linha(i) for i in mostra) + '\n' + AVISO


def buscar(termo, dias=None, maximo=20):
    ps = [_sem_acento(p) for p in re.findall(r'\S+', termo or '')]
    if not ps:
        return 'Diga o que procurar: email buscar "termo"'
    if not _ler()['itens']:
        return vazio()
    achou = []
    for i in itens(dias):
        alvo = _sem_acento(' '.join((i['de'], i['de_email'], i['assunto'], i['previa'], i['app'], i['conta'])))
        if all(p in alvo for p in ps):
            achou.append(i)
    if not achou:
        return f'Nada com "{termo}" nos e-mails que chegaram pelas notificações' + (f' nos últimos {_pl(dias, "dia", "dias")}.' if dias else '.') + '\n' + AVISO
    mostra = achou[-maximo:][::-1]
    return (f'{_pl(len(achou), "e-mail", "e-mails")} com "{termo}" nas notificações' + (f', mostrando {len(mostra)}' if len(achou) > len(mostra) else '')
            + ':\n' + '\n'.join(_linha(i) for i in mostra) + '\n' + AVISO)


def ler(iid):
    i = pegar(iid)
    if not i:
        return None
    linhas = [f'ID: {i["id"]} (chegou pelo app {i["app"]}' + (f', conta {i["conta"]}' if i.get('conta') else '') + ')',
              f'De: {i["de"]}' + ('' if i.get('de_email') == i['de'] else f' <{i["de_email"]}>' if i.get('de_email')
                                  else ' (o endereço não aparece na notificação)'),
              f'Data: {time.strftime("%d/%m/%Y %H:%M", time.localtime(i["t"]))}', f'Assunto: {i["assunto"]}']
    return ('\n'.join(linhas) + '\n\n' + (i['previa'] or '(a notificação não trouxe texto)')
            + '\n\n(Só o que apareceu na notificação: o e-mail pode ser maior. O texto completo está no app '
            + f'{i["app"]}.)')

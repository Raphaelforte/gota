#!/usr/bin/env python3
"""gota servidor: este cérebro como servidor de gotas da Conta Gota (no terminal do computador, da VPS ou do celular).
  gota servidor                     mostra o estado
  gota servidor parear [--nome X]   mostra um QR (vale 2 minutos): leia com o app da Gota (Servidores › Adicionar › Ler QR)
  gota servidor convite CODIGO      entra na conta com o convite gerado pelo app (vale 15 minutos)
  gota servidor nome "Nome"         muda o nome deste servidor na conta
  gota servidor aceitar sim|nao     aceita (ou não) conversas vindas dos outros aparelhos
  gota servidor sair                tira este servidor da conta
Fala com o cérebro daqui (127.0.0.1) com a chave dele; a frase de segurança chega trancada pelo código."""
import json, os, socket, sys, time, urllib.request

AQUI = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, AQUI)
import qr      # noqa: E402
import rede    # noqa: E402

PASTA = os.environ.get('GOTA_DIR') or os.path.expanduser('~/gota')
PORTA = int(os.environ.get('GOTA_PORTA') or 8766)
CONTA_URL = os.environ.get('GOTA_CONTA_URL') or 'https://getgota.com.br/conta'
AZUL, VERDE, VERM, FIM = '\033[1;34m', '\033[1;32m', '\033[1;31m', '\033[0m'


def diga(t, cor=AZUL):
    print(f'{cor}💧 {t}{FIM}', flush=True)


def cerebro(rota, corpo=None, tempo=30):
    try:
        tok = open(f'{PASTA}/token').read().strip()
    except OSError:
        sys.exit(f'Não achei a chave do cérebro em {PASTA}/token (a Gota está instalada? use GOTA_DIR=…)')
    req = urllib.request.Request(f'http://127.0.0.1:{PORTA}{rota}', data=json.dumps(corpo or {}).encode(),
                                 headers={'Authorization': 'Bearer ' + tok, 'Content-Type': 'application/json'})
    try:
        return json.loads(urllib.request.urlopen(req, timeout=tempo).read())
    except urllib.error.HTTPError as ex:
        try:
            return json.loads(ex.read())
        except Exception:
            return {'erro': f'erro {ex.code}'}
    except OSError:
        sys.exit(f'O cérebro da Gota não está respondendo na porta {PORTA}. Ligue com: systemctl --user start gota')


def nome_padrao():
    return (socket.gethostname() or 'Servidor')[:60]


def entrar(cfg):
    r = cerebro('/rede/config', {k: cfg[k] for k in ('url', 'token', 'conta', 'aparelho', 'nome_aparelho', 'frase')})
    if r.get('erro'):
        diga('Recebi o acesso, mas o cérebro recusou: ' + r['erro'], VERM)
        sys.exit(1)
    if cfg.get('email'):
        try:
            caminho = f'{PASTA}/conta-gota.json'
            with open(caminho, 'w') as f:
                json.dump({'email': cfg['email']}, f)
            os.chmod(caminho, 0o600)
        except OSError:
            pass
    diga(f'Pronto! "{cfg["nome_aparelho"]}" entrou na sua Conta Gota como servidor. As gotas daqui já aparecem nos seus aparelhos.', VERDE)


def parear(nome):
    est = cerebro('/servidor/estado')
    if est.get('na_conta'):
        diga(f'Este servidor já está na Conta Gota como "{est.get("nome")}". Para trocar de conta, rode primeiro: gota servidor sair')
        return
    try:
        cod = rede.parear_iniciar(CONTA_URL, nome)
    except Exception as ex:
        diga(f'Não consegui falar com a Conta Gota ({CONTA_URL}): {ex}', VERM)
        sys.exit(1)
    print()
    print(qr.terminal('gota://parear?c=' + cod))
    print()
    diga('No app da Gota: Servidores › + Adicionar servidor › Ler QR (ou "Colar código") e aponte para o QR acima.')
    print(f'   Código: {rede.codigo_bonito(cod)}')
    print('   Vale 2 minutos e só uma vez. Esperando…', flush=True)
    fim = time.time() + rede_validade()
    while time.time() < fim:
        try:
            cfg = rede.parear_buscar(CONTA_URL, cod)
        except Exception as ex:
            diga(f'O código venceu ou deu erro: {ex}. Rode de novo: gota servidor parear', VERM)
            sys.exit(1)
        if cfg:
            cfg['nome_aparelho'] = nome or cfg['nome_aparelho']
            entrar(cfg)
            return
        time.sleep(2)
    diga('O código venceu (2 minutos). Rode de novo: gota servidor parear', VERM)
    sys.exit(1)


def rede_validade():
    return 120


def convite(cod, nome):
    try:
        cfg = rede.parear_buscar(CONTA_URL, cod)
    except ValueError:
        diga('Convite inválido: confira se copiou o comando inteiro.', VERM)
        sys.exit(1)
    except Exception as ex:
        diga(f'O convite não funcionou: {ex}. Gere outro no app (vale 15 minutos e só uma vez).', VERM)
        sys.exit(1)
    if not cfg:
        diga('O convite ainda não está pronto. Gere outro no app.', VERM)
        sys.exit(1)
    if nome:
        cfg['nome_aparelho'] = nome
    entrar(cfg)


def estado():
    e = cerebro('/servidor/estado')
    plat = {'vps': 'servidor sem tela (VPS)', 'linux': 'computador Linux', 'android': 'celular Android'}.get(e.get('plataforma'), '?')
    print(f'Servidor: {e.get("nome")}  ({plat}, cérebro {e.get("versao")})')
    if not e.get('na_conta'):
        print('Conta Gota: fora da conta. Para entrar: gota servidor parear   (ou o comando com --convite gerado pelo app)')
        return
    print(f'Conta Gota: {"🟢 ligado" if e.get("ligada") else "🟡 desligado"}{" · " + e["erro"] if e.get("erro") else ""}')
    print(f'Aceita conversas dos outros aparelhos: {"sim" if e.get("aceita") else "não"}')
    print(f'Aparelhos olhando agora: {e.get("olhando", 0)}')


def main(a):
    nome = ''
    if '--nome' in a:
        i = a.index('--nome')
        nome = ' '.join(a[i + 1:i + 2])[:60]
        del a[i:i + 2]
    if not a or a[0] in ('estado', 'status'):
        return estado()
    if a[0] in ('ajuda', 'help', '-h', '--help'):
        return print(__doc__)
    if a[0] == 'parear':
        return parear(nome or nome_padrao())
    if a[0] == 'convite' and len(a) > 1:
        return convite(a[1], nome)
    if a[0] == 'nome' and len(a) > 1:
        r = cerebro('/servidor/config', {'nome': ' '.join(a[1:])})
        return print(r.get('erro') or f'Nome: {r.get("nome")}')
    if a[0] == 'aceitar' and len(a) > 1:
        r = cerebro('/servidor/config', {'aceita': a[1].lower() in ('sim', 's', 'yes', 'on', '1')})
        return print(r.get('erro') or ('Aceita conversas dos outros aparelhos.' if r.get('aceita') else 'Não aceita mais conversas dos outros aparelhos.'))
    if a[0] == 'sair':
        cerebro('/rede/sair')
        return diga('Este servidor saiu da Conta Gota.')
    print(__doc__)
    sys.exit(2)


if __name__ == '__main__':
    main(sys.argv[1:])

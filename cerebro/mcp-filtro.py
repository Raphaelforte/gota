#!/usr/bin/env python3
"""Ponte stdio para integrações locais (comando): roda o servidor MCP com as variáveis guardadas e aplica a permissão
da gota (só lê × lê e age). Uso: mcp-filtro.py <integração> <gota>"""
import json, os, subprocess, sys, threading

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import integracoes as I

iid, gota = sys.argv[1], sys.argv[2]
x = I.pegar(iid)
if not x or x.get('tipo') != 'comando' or not I.modo_de(x, gota):
    sys.stderr.write('integração indisponível para esta gota\n')
    sys.exit(1)
I.carregar_cache()
p = subprocess.Popen([x['comando']] + list(x.get('args') or []), stdin=subprocess.PIPE, stdout=subprocess.PIPE,
                     env=dict(os.environ, **(x.get('env') or {})), text=True, bufsize=1)
trava = threading.Lock()


def escrever(obj_ou_linha):
    with trava:
        sys.stdout.write((obj_ou_linha if isinstance(obj_ou_linha, str) else json.dumps(obj_ou_linha)) + '\n')
        sys.stdout.flush()


def de_volta():
    for linha in p.stdout:
        try:
            m = json.loads(linha)
        except Exception:
            escrever(linha.rstrip('\n'))
            continue
        escrever(I.filtrar_msg(iid, gota, m))
    os._exit(0)


threading.Thread(target=de_volta, daemon=True).start()
for linha in sys.stdin:
    try:
        m = json.loads(linha)
    except Exception:
        p.stdin.write(linha); p.stdin.flush()
        continue
    erros = I.bloqueio(iid, gota, m)
    if erros:
        for e in erros:
            escrever(e)
        if isinstance(m, list):
            ids = {e['id'] for e in erros}
            m = [k for k in m if not (isinstance(k, dict) and k.get('id') in ids)]
            if not m:
                continue
        else:
            continue
    p.stdin.write(json.dumps(m) + '\n'); p.stdin.flush()
p.stdin.close()
p.wait()

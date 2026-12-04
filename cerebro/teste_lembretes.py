#!/usr/bin/env python3
"""Testes dos lembretes como fluxos simples (cérebro 39): migração do lembretes.json antigo, criar/listar/apagar no
formato antigo, gatilho "uma vez" (data) e o agendador. Roda num cérebro descartável: `python3 cerebro/teste_lembretes.py`."""
import os, sys, tempfile, time
from datetime import datetime, timedelta

_tmp = tempfile.mkdtemp(prefix='gota-teste-lembretes-')
os.environ.update(HOME=f'{_tmp}/h', GOTA_DIR=f'{_tmp}/d', GOTA_PLATAFORMA='linux', GOTA_SEM_TELA='1')
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import servidor as S  # noqa: E402

falhas = 0


def igual(obtido, esperado, rotulo):
    global falhas
    if obtido != esperado:
        falhas += 1
        print(f'FALHOU {rotulo}: esperado {esperado!r}, veio {obtido!r}')


def iso(dt):
    return dt.strftime('%Y-%m-%dT%H:%M')


amanha9 = (datetime.now() + timedelta(days=1)).replace(hour=9, minute=0, second=0, microsecond=0)

# ----- migração: o lembretes.json de antes vira fluxos simples, com o mesmo id e o mesmo horário -----
S.gravar_json(S.LEMBRETES, [
    {'id': 'aaa11111', 'texto': 'Tomar remédio', 'tarefa': '', 'repetir': 'diario', 'quando': amanha9.timestamp(), 'dia': amanha9.day, 'gota': 'gota'},
    {'id': 'bbb22222', 'texto': 'Resumo dos e-mails', 'tarefa': 'resumir meus e-mails', 'repetir': 'dias_uteis', 'quando': amanha9.timestamp(), 'dia': amanha9.day, 'gota': 'gota'},
    {'id': 'ccc33333', 'texto': 'Pagar luz', 'tarefa': '', 'repetir': 'nao', 'quando': amanha9.timestamp(), 'dia': amanha9.day, 'gota': 'gota'},
    {'id': 'ddd44444', 'texto': 'Aluguel', 'tarefa': '', 'repetir': 'mensal', 'quando': amanha9.timestamp(), 'dia': 5, 'gota': 'gota'},
])
ls = {l['id']: l for l in S.lembretes()}
igual(sorted(ls), ['aaa11111', 'bbb22222', 'ccc33333', 'ddd44444'], 'ids migrados')
igual(S.ler_json(S.LEMBRETES, None), [], 'lembretes.json esvaziado')
igual(len(S.ler_json(f'{S.PASTA}/lembretes-migrados.json', [])), 4, 'cópia dos antigos')
fs = {f['id']: f for f in S._fluxos()}
igual(fs['aaa11111']['gatilho'], {'tipo': 'horario', 'hora': '09:00', 'dias': list(range(7))}, 'diário')
igual(fs['bbb22222']['gatilho']['dias'], [0, 1, 2, 3, 4], 'dias úteis')
igual(fs['ccc33333']['gatilho'], {'tipo': 'data', 'quando': iso(amanha9), 'hora': '09:00'}, 'uma vez')
igual(fs['ddd44444']['gatilho'], {'tipo': 'mensal', 'hora': '09:00', 'dia': 5}, 'mensal')
igual([n['tipo'] for n in fs['aaa11111']['nos']], ['gatilho', 'texto', 'avisar'], 'lembrete = texto → avisar')
igual([n['tipo'] for n in fs['bbb22222']['nos']], ['gatilho', 'gota', 'avisar'], 'rotina = gota → avisar')
igual(all(f['simples'] and f['ativo'] for f in fs.values()), True, 'simples e ligados')
igual(ls['bbb22222']['tarefa'], 'resumir meus e-mails', 'tarefa no formato antigo')
igual(ls['aaa11111']['repetir'], 'diario', 'repetir no formato antigo')
igual(ls['ccc33333']['quando'], amanha9.timestamp(), 'quando no formato antigo')
igual(S.migrar_lembretes(), 0, 'migrar de novo não duplica')
igual(len(S._fluxos()), 4, 'sem duplicados')

# ----- criar e apagar pelo caminho antigo (botão do chat, /lembretes/criar) -----
l = S.criar_lembrete({'texto': 'Ligar para a Ana', 'quando': iso(amanha9), 'repetir': 'semanal'})
igual(l['repetir'], 'semanal', 'criar semanal')
igual(S._fluxos()[-1]['gatilho']['dias'], [amanha9.weekday()], 'semanal no dia certo')
igual(bool(l.get('descricao')), True, 'descrição')
igual(S.apagar_lembrete(l['id']), True, 'apagar')
igual(S.apagar_lembrete(l['id']), False, 'apagar de novo')
igual(S.apagar_lembrete('aaa11111') and 'aaa11111' not in {f['id'] for f in S._fluxos()}, True, 'apagar migrado')

# um fluxo comum não é lembrete e não sai pelo apagar_lembrete
r = S._extra_fluxo_salvar({'fluxo': {'nome': 'Comum', 'etapas': [{'tipo': 'texto', 'texto': 'x'}]}}, {})
igual(r['fluxo']['simples'], False, 'fluxo comum não é simples')
igual(S.apagar_lembrete(r['fluxo']['id']), False, 'apagar_lembrete não apaga fluxo comum')
igual(r['fluxo']['id'] in {x['id'] for x in S.lembretes()}, False, 'fluxo comum fora dos lembretes')
# salvar pelo editor (sem o campo "simples") mantém a marca
f = dict(next(x for x in S._fluxos() if x['id'] == 'ccc33333'))
f.pop('simples')
igual(S._extra_fluxo_salvar({'fluxo': f}, {})['fluxo']['simples'], True, 'editor mantém simples')

# ----- gatilho "uma vez": dispara, sai da lista; muito velho não dispara -----
rodou = []
S.rodar_fluxo = lambda f, motivo='horario': rodou.append(f['id'])
passou = datetime.now() - timedelta(minutes=2)
velho = datetime.now() - timedelta(hours=8)
for lid, quando in (('eee55555', passou), ('fff66666', velho)):
    S._gravar_fluxo_simples(S._fluxo_de_lembrete({'texto': lid, 'gatilho': {'tipo': 'data', 'quando': iso(quando)}}, lid))
S.gravar_json(S.FLUXOS, [dict(f, ultimo=time.time() - 86400) if f['id'] in ('eee55555', 'fff66666') else f for f in S._fluxos()])
S.verificar_fluxos()
time.sleep(0.3)
igual(rodou, ['eee55555'], 'só o recente dispara')
ids = {f['id'] for f in S._fluxos()}
igual('eee55555' in ids or 'fff66666' in ids, False, 'uma vez sai da lista')
# fluxo comum com "uma vez" fica desligado depois de rodar
r = S._extra_fluxo_salvar({'fluxo': {'nome': 'Uma vez', 'gatilho': {'tipo': 'data', 'quando': iso(passou)}, 'etapas': [{'tipo': 'texto', 'texto': 'x'}]}}, {})
S.gravar_json(S.FLUXOS, [dict(f, ultimo=time.time() - 86400) if f['id'] == r['fluxo']['id'] else f for f in S._fluxos()])
S.verificar_fluxos()
time.sleep(0.3)
igual(next(f for f in S._fluxos() if f['id'] == r['fluxo']['id'])['ativo'], False, 'fluxo comum "uma vez" desliga')
igual(S._limpar_fluxo({'gatilho': {'tipo': 'data', 'quando': 'xx'}})['gatilho'], {'tipo': 'manual'}, 'data inválida vira manual')

# ----- ops por servidor (Tarefas › Lembretes no celular) -----
r = S._SERVIR_EXTRA['lembrete_criar']({'texto': 'Op', 'quando': iso(amanha9), 'repetir': 'nao'}, {})
igual(r['lembrete']['repetir'], 'nao', 'op lembrete_criar')
igual(r['lembrete']['id'] in {x['id'] for x in S._SERVIR_EXTRA['lembretes']({}, {})['lembretes']}, True, 'op lembretes')
igual(S._SERVIR_EXTRA['lembrete_apagar']({'id': r['lembrete']['id']}, {})['ok'], True, 'op lembrete_apagar')

# ----- limite: lembretes não empurram fluxos comuns para fora -----
S.gravar_json(S.FLUXOS, [])
for i in range(5):
    S._extra_fluxo_salvar({'fluxo': {'nome': f'F{i}', 'etapas': [{'tipo': 'texto', 'texto': 'x'}]}}, {})
for i in range(150):
    S.criar_lembrete({'texto': f'L{i}', 'quando': iso(amanha9), 'repetir': 'diario'})
igual(len([f for f in S._fluxos() if not f.get('simples')]), 5, 'fluxos comuns ficam')
igual(len(S.lembretes()), 150, 'lembretes até 200')
# fuso do aparelho: 09:00 em UTC-3 pedido a um servidor = 12:00 UTC
l = S.criar_lembrete({'texto': 'fuso', 'quando': iso(amanha9), 'repetir': 'nao', 'fuso': -180})
from datetime import timezone
igual(l['quando'], amanha9.replace(tzinfo=timezone(timedelta(minutes=-180))).timestamp(), 'fuso convertido')

print('ok' if not falhas else f'{falhas} falha(s)')
sys.exit(1 if falhas else 0)

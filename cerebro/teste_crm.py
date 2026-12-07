#!/usr/bin/env python3
"""Testes do CRM (números, situação e datas do import, import em lote, páginas da op "crm").
Roda num cérebro descartável (pasta temporária), sem subir o servidor: `python3 cerebro/teste_crm.py`."""
import os, sys, tempfile, time

_tmp = tempfile.mkdtemp(prefix='gota-teste-crm-')
os.environ.update(HOME=f'{_tmp}/h', GOTA_DIR=f'{_tmp}/d', GOTA_PLATAFORMA='linux', GOTA_SEM_TELA='1')
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import servidor as S  # noqa: E402  (importar só cria as pastas em GOTA_DIR; o servidor não sobe)

falhas = 0


def igual(obtido, esperado, rotulo):
    global falhas
    if obtido != esperado:
        falhas += 1
        print(f'FALHOU {rotulo}: esperado {esperado!r}, veio {obtido!r}')


def erro(f, rotulo):
    global falhas
    try:
        f()
    except (ValueError, RuntimeError):
        return
    falhas += 1
    print(f'FALHOU {rotulo}: devia dar erro')


# ----- #18 números -----
for txt, v in [('1.500', 1500.0), ('1.500,50', 1500.5), ('1,234.56', 1234.56), ('1,5', 1.5), ('R$ 2.000', 2000.0), ('12.5', 12.5),
               ('-3,00', -3.0), ('R$ -3,00', -3.0), ('(3,00)', -3.0), ('1500', 1500.0), ('1500.00', 1500.0), ('1500,00', 1500.0),
               ('1.234.567,89', 1234567.89), ('1,234,567.89', 1234567.89), ('1.234.567', 1234567.0), ('0.500', 0.5), ('R$1.500,00', 1500.0),
               ('97,00', 97.0), (' 1 500,00', 1500.0), (' 49.90 ', 49.9), ('BRL 10,00', 10.0), (12, 12.0), (12.5, 12.5)]:
    igual(S._num_br(txt), v, f'_num_br({txt!r})')
for txt in ['', 'abc', '1,2,3', '1.2.3', '12,', '1.50,0', 'R$', '--1']:
    erro(lambda t=txt: S._num_br(t), f'_num_br({txt!r})')

# ----- #19 situação -----
for txt, est in [('Não pago', 'pendente'), ('nao pago', 'pendente'), ('unpaid', 'pendente'), ('Cancelado', 'cancelado'),
                 ('Reembolsado', 'reembolsado'), ('Estornado', 'reembolsado'), ('chargeback', 'reembolsado'), ('refunded', 'reembolsado'),
                 ('Pago', 'pago'), ('paid', 'pago'), ('aprovado', 'pago'), ('Aprovada', 'pago'), ('approved', 'pago'), ('Completo', 'pago'),
                 ('pendente', 'pendente'), ('pending', 'pendente'), ('Aguardando pagamento', 'pendente'), ('Recusado', 'cancelado'),
                 ('rejected', 'cancelado'), ('Expirado', 'cancelado'), ('', 'pendente'), ('qualquer coisa', 'pendente'),
                 ('Pagamento aprovado', 'pago'), ('Não aprovado', 'pendente'), ('Concluída', 'pago')]:
    igual(S._estado_crm(txt), est, f'_estado_crm({txt!r})')

# ----- #30 datas -----
for txt, d in [('7/11/2026', '2026-11-07'), ('07/11/2026', '2026-11-07'), ('07/11/2026 14:33', '2026-11-07'), ('7/1/2026', '2026-01-07'),
               ('2026-11-07', '2026-11-07'), ('2026-11-07T14:33:00.000-03:00', '2026-11-07'), ('07-11-26', '2026-11-07'),
               ('07.11.2026', '2026-11-07'), ('', ''), ('31/02/2026', None), ('ontem', None)]:
    igual(S._data_crm(txt), d, f'_data_crm({txt!r})')

# ----- import -----
hoje = time.strftime('%Y-%m-%d')
csv1 = ('Comprador;E-mail;Valor;Data;Status;Produto\n'
        'José Araújo;jose@x.com;1.500;7/11/2026;Não pago;Curso\n'
        'Ana;ana@x.com;1,234.56;07/11/2026;unpaid;Curso\n'
        'Bia;;R$ 2.000;;Cancelado;Mentoria\n'
        'Caio;;97,00;01/12/2026;Reembolsado;\n'
        'Duda;;abc;01/12/2026;Pago;Curso\n'
        'Eva;;10,00;01/12/2026;paid;Curso\n')
r = S._extra_crm_importar({'csv': csv1, 'origem': 'csv'}, {})
igual((r['importados'], r['invalidas'], r['datas_hoje'], r['modo']), (5, 1, 1, 'pagamentos'), 'import: contagem')
c = S._crm()
por_nome = {x['nome']: x['id'] for x in c['clientes']}
pg = {next(n for n, i in por_nome.items() if i == p['cliente']): p for p in c['pagamentos']}
igual(pg['José Araújo']['valor'], '1500.00', 'import: 1.500')
igual(pg['Ana']['valor'], '1234.56', 'import: 1,234.56')
igual(pg['José Araújo']['estado'], 'pendente', 'import: Não pago')
igual(pg['Ana']['estado'], 'pendente', 'import: unpaid')
igual(pg['Bia']['estado'], 'cancelado', 'import: Cancelado')
igual(pg['Bia']['vencimento'], hoje, 'import: data vazia = hoje')
igual(pg['Caio']['estado'], 'reembolsado', 'import: Reembolsado')
igual(pg['Caio']['descricao'], 'Importado da planilha', 'import: sem produto')
igual(pg['Eva']['estado'], 'pago', 'import: paid')
igual(pg['José Araújo']['vencimento'], '2026-11-07', 'import: 7/11/2026')
resumo = S._extra_crm({}, {})
igual([p['estado_visto'] for p in resumo['pagamentos'] if p['estado'] in ('cancelado', 'reembolsado')].count('atrasado'), 0, 'cancelado nunca atrasado')
r = S._extra_crm_importar({'csv': csv1, 'origem': 'csv'}, {})
igual((r['importados'], r['repetidos']), (0, 5), 'import de novo: nada duplicado')

# #17 aspa sem fechar
r = S._extra_crm_importar({'csv': 'Nome;Valor\n"Fulano;10,00\nCiclano;20,00\nBeltrano;30,00\n', 'origem': 'csv'}, {})
igual((r['importados'], r['invalidas']), (0, 3), 'aspa sem fechar: as 3 linhas avisadas')
r = S._extra_crm_importar({'csv': 'Nome;Valor\nZé;10,00\nLu;"30,00\nMia;40,00\n', 'origem': 'csv'}, {})
igual((r['importados'], r['invalidas']), (1, 2), 'aspa sem fechar no meio')

# #24 só clientes
r = S._extra_crm_importar({'csv': 'Nome,Email,Telefone,Empresa\nZeca,zeca@x.com,11 99999-0000,Padaria\nAna,ana@x.com,,\n', 'origem': 'csv'}, {})
igual((r['modo'], r['clientes_novos'], r['repetidos']), ('clientes', 1, 1), 'import só clientes')

# #22 nome vazio e #28 contato
cid = por_nome['Eva']
erro(lambda: S._extra_crm_cliente({'cliente': {'id': cid, 'nome': '  '}}, {}), 'editar sem nome')
erro(lambda: S._extra_crm_cliente({'cliente': {'nome': 'X', 'email': 'jose@'}}, {}), 'e-mail jose@')
erro(lambda: S._extra_crm_cliente({'cliente': {'nome': 'X', 'telefone': 'abc'}}, {}), 'telefone abc')
igual(S._extra_crm_cliente({'cliente': {'id': cid, 'etapa': 'proposta'}}, {})['cliente']['nome'], 'Eva', 'mudar só a etapa')
igual(S._extra_crm_pagamento({'pagamento': {'valor': '1.500', 'descricao': 'x'}}, {})['pagamento']['valor'], '1500.00', 'formulário: 1.500')

# ----- #20 import grande e #21 páginas -----
n = 5000
grande = 'Nome;Valor;Data;Status;Transação\n' + ''.join(f'Cliente {i % 2000};{i},50;{1 + i % 28}/11/2026;Pago;T{i}\n' for i in range(n))
ini = time.time()
tot = 0
partes, lin = [], grande.split('\n')
cab, corpo = lin[0] + '\n', [x + '\n' for x in lin[1:] if x]
for k in range(0, len(corpo), 700):   # como a tela: pedaços com o cabeçalho
    tot += S._extra_crm_importar({'csv': cab + ''.join(corpo[k:k + 700]), 'origem': 'csv'}, {})['importados']
dt = time.time() - ini
igual(tot, n, 'import de 5.000 linhas: todas')
print(f'import de {n} linhas: {dt:.1f} s')
c = S._extra_crm({}, {})
tp, tc = len(c['pagamentos']), len(c['clientes'])
vistos, pag = 0, 1
while True:
    p = S._extra_crm({'limite': 300, 'pagina': pag}, {})
    vistos += len(p['pagamentos'])
    if pag >= p['paginas']:
        break
    pag += 1
igual((vistos, p['total_pagamentos'], p['total_clientes']), (tp, tp, tc), 'páginas: todos os pagamentos')
igual(len(S._extra_crm({'q': 'cliente 1999'}, {})['clientes']), 1, 'busca q')
igual(S._extra_crm({'limite': 10, 'inicio': 4995}, {})['pagamentos'], c['pagamentos'][4995:5005], 'inicio')
for i in range(60):   # notas longas com acento: a página passa do limite em bytes e a tela pede menos
    S._extra_crm_cliente({'cliente': {'nome': f'Notas {i}', 'notas': 'á' * 3000}}, {})
erro(lambda: S._extra_crm({'limite': 400, 'inicio': tc}, {}), 'página grande demais (bytes)')
igual(len(S._extra_crm({'limite': 20, 'inicio': tc}, {})['clientes']), 20, 'página menor cabe')

import shutil  # noqa: E402
shutil.rmtree(_tmp, ignore_errors=True)
print('ok' if not falhas else f'{falhas} falhas')
sys.exit(1 if falhas else 0)

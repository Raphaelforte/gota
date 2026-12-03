// Telas da barra lateral (além das conversas): Tópicos, Uso, Biblioteca, Fluxos, E-mail, CRM e Loja.
// Cada tela fala com o servidor escolhido (este computador = "local", ou outro servidor da conta) pelo /servidores/op.
// Sem innerHTML: todo texto entra como texto; a resposta da IA passa pelo textoRico.

let C = null;   // contexto que o app.js entrega (api, el, icone, conversas…)
const T = { serv: 'local', topico: null, rascunho: '', bib: '', bibBusca: '', crmAba: 'clientes', lojaAba: 'apps', email: { conta: '', pasta: 0, aberto: null, etiqueta: '', busca: '' }, editor: null };

export function ctxTelas(o) { C = o; return o; }

// ---------- utilidades ----------

const op = (nome, args = {}) => C.apiOk('/servidores/op', { servidor: T.serv, op: nome, args });
const h = (...a) => C.el(...a);
const reais = v => 'R$ ' + Number(v || 0).toLocaleString('pt-BR', { minimumFractionDigits: 2, maximumFractionDigits: 2 });
const tamanho = b => b > 1e6 ? (b / 1e6).toFixed(1) + ' MB' : b > 1e3 ? Math.round(b / 1e3) + ' KB' : b + ' B';
const dataCurta = t => { const d = new Date(t * 1000); return d.toLocaleDateString('pt-BR', { day: '2-digit', month: '2-digit' }) + ' ' + d.toLocaleTimeString('pt-BR', { hour: '2-digit', minute: '2-digit' }); };
const DIAS = ['Seg', 'Ter', 'Qua', 'Qui', 'Sex', 'Sáb', 'Dom'];

function servidoresV2() { return C.servidores().filter(s => s.v >= 2 && !s.trancado && (s.online || s.id === 'local')); }
function gotasDoServ() { const s = C.servidores().find(x => x.id === T.serv); return (s && s.gotas) || []; }

/** Seletor de servidor no topo da tela (quando a conta tem mais de um). */
function seletorServidor() {
  const l = servidoresV2();
  const f = C.servidorFiltro();
  if (f !== 'todos' && l.some(s => s.id === f) && !T.servEscolhido) T.serv = f;
  if (!l.some(s => s.id === T.serv)) T.serv = (l.find(s => s.id === 'local') || l[0] || { id: 'local' }).id;   // na web não há "local"
  if (l.length < 2) return null;
  const sel = h('select', { class: 'sel-serv', title: 'Servidor', onchange: ev => { T.serv = ev.target.value; T.servEscolhido = true; T.topico = null; C.recarregar(); } },
    ...l.map(s => h('option', { value: s.id, selected: s.id === T.serv }, s.nome + (s.id === 'local' ? ' (este)' : ''))));
  return sel;
}

function acoes(...nos) { const box = C.acoes(); box.replaceChildren(...nos.filter(Boolean)); }

function botao(txt, fn, cls = 'secundario') {
  return h('button', { class: cls, onclick: async ev => { const b = ev.currentTarget; b.disabled = true; try { await fn(ev); } catch (e) { C.aviso(e.message); } finally { b.disabled = false; } } }, txt);
}

function vazio(txt, sub, forma = 'gota', cor = 'azul') {
  const cv = h('canvas', {});
  if (C.Desenho) cv._gota = new C.Desenho(cv, { cor, forma, mini: true, roupa: 'nenhuma' });
  return h('div', { class: 'vazio-tela' }, cv, h('p', {}, txt), sub ? h('p', { class: 'pequeno' }, sub) : null);
}

/** Janela simples por cima (formulários). Devolve uma função para fechar. */
function dialogo(titulo, corpo, botoes = []) {
  const fundo = h('div', { class: 'fundo-modal' });
  const fechar = () => fundo.remove();
  fundo.append(h('div', { class: 'modal modal-auto' },
    h('header', { class: 'modal-cab' }, h('button', { class: 'redondo', title: 'Fechar', onclick: fechar }, C.icone('fechar', 18)), h('b', {}, titulo)),
    h('div', { class: 'modal-corpo' }, ...[].concat(corpo)),
    botoes.length ? h('div', { class: 'linha modal-pe' }, ...botoes) : null));
  fundo.addEventListener('click', ev => { if (ev.target === fundo) fechar(); });
  document.body.append(fundo);
  return fechar;
}

function campo(rotulo, entrada) { return h('label', {}, rotulo, entrada); }
function selGotas(atual, todas = gotasDoServ()) {
  return h('select', {}, ...todas.map(g => h('option', { value: g.id, selected: g.id === atual }, g.nome + (g.papel ? ' · ' + g.papel : ''))));
}

// ---------- Tópicos: delegue e volte para uma resposta ----------

const EST_TOP = { precisa: ['Precisa de você', 'laranja'], erro: ['Deu erro', 'vermelha'], trabalhando: ['Trabalhando', 'azul'], espera: ['Em espera', ''], pronto: ['Pronto', 'verde'], concluido: ['Concluído', ''] };

async function telaTopicos() {
  acoes(seletorServidor(), h('button', { class: 'secundario', onclick: novoTopico }, '＋ Novo tópico'));
  if (T.topico) return detalheTopico(T.topico);
  const r = await op('topicos');
  const l = r.topicos || [];
  const gs = gotasDoServ();
  // compositor no meio da tela: escolhe a gota, escreve e delega (sem abrir janela)
  const sel = h('select', { title: 'Gota' }, ...gs.map(g => h('option', { value: g.id, selected: g.id === (T.topGota || 'gota') }, g.nome)));
  sel.addEventListener('change', () => { T.topGota = sel.value; });
  const campoT = h('input', { placeholder: 'O que você quer que seja feito?', maxlength: 4000 });
  const delegar = async () => {
    const texto = campoT.value.trim(); if (!texto) return;
    campoT.disabled = true;
    try { const x = await op('topico_criar', { gota: sel.value, titulo: '', texto }); T.topico = x.topico.id; C.recarregar(); }
    catch (e) { C.aviso(e.message); campoT.disabled = false; }
  };
  campoT.addEventListener('keydown', ev => { if (ev.key === 'Enter') { ev.preventDefault(); delegar(); } });
  const nos = [h('div', { class: 'topicos-hero' },
      h('h1', {}, h('span', { class: 'apagado' }, 'Delegue o trabalho.'), h('br'), 'Volte para uma ', h('span', { class: 'destaque' }, 'resposta'), '.'),
      h('p', {}, 'As gotas trabalham em tópicos em paralelo, separados do chat. Cada resposta espera você aqui.')),
    gs.length ? h('div', { class: 'compositor-central' }, sel, campoT, h('button', { class: 'enviar pronto', title: 'Delegar', onclick: delegar }, C.icone('enviar', 18))) : null];
  if (!l.length) return nos;
  const grupos = [['precisa', 'erro'], ['trabalhando'], ['espera'], ['pronto'], ['concluido']];
  const lista = h('div', { class: 'grupo-top' });
  for (const g of grupos) {
    const itens = l.filter(t => g.includes(t.estado));
    if (!itens.length) continue;
    const [nome, cor] = EST_TOP[g[0]];
    lista.append(h('h5', {}, nome, h('span', {}, String(itens.length))));
    for (const t of itens.slice(0, g[0] === 'concluido' ? 12 : 60)) {
      const estado = t.estado === 'trabalhando' ? (t.ultima || 'Trabalhando…') : t.estado === 'espera' ? 'Na fila' : (EST_TOP[t.estado] || [t.estado])[0];
      lista.append(h('button', { class: 'linha-top', onclick: () => { T.topico = t.id; C.recarregar(); } },
        h('span', { class: 'etiqueta ' + cor, style: 'margin:0' }, t.lido ? '·' : '●'),
        h('span', { class: 't' }, t.titulo), h('span', { class: 'e corta', style: 'max-width:220px' }, estado),
        C.bolinha(t.cor, 22, 'auto', t.forma)));
    }
  }
  nos.push(lista);
  return nos;
}

function novoTopico() {
  const gs = gotasDoServ();
  if (!gs.length) return C.aviso('Este servidor não tem gotas.');
  const sel = selGotas((gs.find(g => g.id === 'gota') || gs[0]).id, gs);
  const titulo = h('input', { placeholder: 'Ex.: Pesquisa de fornecedores', maxlength: 80 });
  const texto = h('textarea', { rows: 6, placeholder: 'O que a gota deve fazer? Dê o contexto e o que você espera de resultado.' });
  const fechar = dialogo('Novo tópico', [campo('Gota', sel), campo('Título (opcional)', titulo), campo('Tarefa', texto)], [
    botao('Delegar', async () => {
      const r = await op('topico_criar', { gota: sel.value, titulo: titulo.value, texto: texto.value });
      fechar(); T.topico = r.topico.id; C.recarregar();
    }, 'principal')]);
  setTimeout(() => texto.focus(), 50);
}

async function detalheTopico(id) {
  let r;
  try { r = await op('topico', { id }); } catch (e) { T.topico = null; return telaTopicos(); }
  const t = r.topico;
  const g = gotasDoServ().find(x => x.id === t.gota) || { nome: t.gota, cor: 'azul' };
  const [nome, cor] = EST_TOP[t.estado] || [t.estado, ''];
  const msgs = h('div', { class: 'topico-msgs' });
  for (const m of t.mensagens || []) {
    if (m.de === 'sistema') { msgs.append(h('div', { class: 'sistema' }, '— ' + m.texto + ' —')); continue; }
    msgs.append(h('div', { class: 'msg ' + (m.de === 'eu' ? 'eu' : 'dela') + (m.erro ? ' erro' : '') }, m.de === 'eu' ? m.texto : C.textoRico(m.texto), h('span', { class: 'hora' }, C.hora(m.t))));
  }
  if (t.estado === 'trabalhando' || t.estado === 'espera') msgs.append(h('div', { class: 'digitando' }, h('i'), h('i'), h('i'), h('span', {}, t.estado === 'espera' ? 'Na fila: começa quando outro tópico terminar' : 'Trabalhando…')));
  const resp = h('textarea', { rows: 2, placeholder: 'Responder ou pedir um ajuste…', oninput: ev => { T.rascunho = ev.target.value; } }, T.rascunho);
  const ocupado = t.estado === 'trabalhando' || t.estado === 'espera';
  return [
    h('div', { class: 'linha', style: 'margin-top:0' }, h('button', { class: 'link', onclick: () => { T.topico = null; T.rascunho = ''; C.recarregar(); } }, '← Todos os tópicos'),
      h('span', { class: 'etiqueta ' + cor }, nome)),
    h('h3', { class: 'topico-tit' }, C.bolinha(g.cor, 26, g.roupa, g.forma), ' ', t.titulo),
    h('p', { class: 'fraco pequeno' }, `${g.nome} · começou ${dataCurta(t.criado)}` + (t.de ? ` · pedido de ${t.de}` : '')),
    msgs,
    h('div', { class: 'responder-topico' }, resp, h('div', { class: 'linha' },
      botao('Enviar', async () => { if (!resp.value.trim()) return; await op('topico_responder', { id, texto: resp.value }); T.rascunho = ''; C.recarregar(); }, 'principal'),
      ocupado ? botao('Parar', async () => { await op('topico_parar', { id }); C.recarregar(); }, 'perigo') : null,
      !ocupado && t.estado !== 'concluido' ? botao('✓ Concluir', async () => { await op('topico_concluir', { id }); T.topico = null; C.recarregar(); }) : null,
      botao('Levar para o chat', async () => {
        const ult = [...(t.mensagens || [])].reverse().find(m => m.de === 'ela');
        await C.enviarPara(T.serv, t.gota, `Sobre o tópico "${t.titulo}", que você fez separado, o resultado foi:\n\n${(ult || {}).texto || ''}\n\nGuarde isso no contexto desta conversa.`);
      }, 'link'),
      botao('Apagar', async () => { if (!confirm('Apagar este tópico?')) return; await op('topico_apagar', { id }); T.topico = null; C.recarregar(); }, 'link perigo-txt')))];
}

// ---------- Uso ----------

async function telaUso() {
  acoes(seletorServidor());
  const r = await op('uso', { sem_planos: true });
  const nos = [];
  // limites dos planos (janela de 5 horas e semanal): vêm dos provedores, carregam depois
  const planos = h('div', { class: 'grade' }, h('p', { class: 'fraco pequeno' }, 'Lendo os limites dos planos…'));
  const secPlanos = h('div', { class: 'secao' }, h('h3', {}, 'Limites das assinaturas'), planos);
  op('uso', { so_planos: true }).then(x => desenharPlanos(planos, x.planos || [])).catch(e => planos.replaceChildren(h('p', { class: 'erro-txt pequeno' }, e.message)));
  return usoDiario(r).concat(nos, [secPlanos]);
}

function desenharPlanos(planos, l) {
  planos.replaceChildren();
  for (const p of l) {
    const c = h('div', { class: 'cartao' }, h('h4', {}, p.conta));
    if (!p.itens.length) c.append(h('p', { class: 'fraco pequeno' }, p.obs || 'sem dados ainda'));
    for (const i of p.itens) {
      c.append(h('div', { class: 'pequeno linha-entre' }, h('span', {}, i.nome), h('b', {}, (100 - i.pct) + '% restante')),
        h('div', { class: 'medidor' + (i.pct >= 80 ? ' alto' : '') }, h('i', { style: `width:${Math.min(100, i.pct)}%` })),
        i.renova ? h('small', { class: 'fraco' }, 'renova ' + i.renova) : null);
    }
    if (p.obs && p.itens.length) c.append(h('p', { class: 'fraco pequeno' }, p.obs));
    planos.append(c);
  }
  if (!l.length) planos.append(h('p', { class: 'fraco pequeno' }, 'Nenhuma conta de assinatura (Claude/ChatGPT) conectada neste servidor.'));
}

const CORES_PROV = ['#5eead4', '#c4b5fd', '#f472b6', '#fb923c', '#93c5fd', '#fde68a', '#86efac'];
const numCurto = n => n >= 1e6 ? (n / 1e6).toLocaleString('pt-BR', { maximumFractionDigits: 2 }) + ' mi' : n >= 1e3 ? Math.round(n / 1e3).toLocaleString('pt-BR') + ' mil' : String(n);

function usoDiario(r) {
  const dias = r.dias || [], provs = r.provedores || [];
  const tot = dias.reduce((s, d) => s + d.msgs, 0), custo = dias.reduce((s, d) => s + d.custo, 0);
  const tin = provs.reduce((s, p) => s + p.tin, 0), tout = provs.reduce((s, p) => s + p.tout, 0);
  if (!tot) return [vazio('Ainda não há uso para mostrar.', 'A contagem começa nesta versão: cada resposta das gotas aparece aqui, por dia, provedor e gota.', 'circulo', 'verde')];
  const cor = {}; provs.forEach((p, i) => { cor[p.provedor] = CORES_PROV[i % CORES_PROV.length]; });
  const max = Math.max(1, ...dias.map(d => d.msgs));
  const esquerda = h('div', {},
    h('div', { class: 'uso-total' }, custo ? 'US$ ' + custo.toLocaleString('pt-BR', { minimumFractionDigits: 2, maximumFractionDigits: 2 }) : tot.toLocaleString('pt-BR')),
    h('small', { class: 'fraco' }, custo ? `${tot} respostas · custo informado pelas APIs · 30 dias` : 'respostas nos últimos 30 dias (assinaturas não informam custo)'),
    h('div', { class: 'uso-prov' }, ...provs.map(p => h('div', { class: 'p' }, h('i', { style: 'background:' + cor[p.provedor] }), h('span', {}, p.nome),
      h('b', {}, p.custo ? 'US$ ' + p.custo.toFixed(2) : String(p.msgs)),
      h('small', {}, `${Math.round(p.msgs / tot * 100)}% das respostas · ${numCurto(p.tin + p.tout)} tokens`)))));
  const barras = h('div', { class: 'barras-emp' }, ...dias.map(d => h('div', { class: 'col', style: `height:${d.msgs / max * 100}%`, 'data-v': `${d.dia.slice(8)}/${d.dia.slice(5, 7)}: ${d.msgs} resposta(s)` },
    ...Object.entries(d.por || {}).map(([pv, n]) => h('i', { style: `display:block;height:${n / d.msgs * 100}%;background:${cor[pv] || '#888'}` })))));
  const direita = h('div', {}, h('div', { class: 'linha-entre' }, h('b', {}, 'Respostas por dia'), h('small', { class: 'fraco' }, 'últimos 30 dias')), barras,
    h('div', { class: 'eixo' }, ...dias.map((d, i) => h('span', {}, i % 6 === 0 ? d.dia.slice(8) + '/' + d.dia.slice(5, 7) : ''))));
  const nos = [h('div', { class: 'uso-topo' }, esquerda, direita),
    h('div', { class: 'secao' }, h('h3', {}, 'Totais'), h('div', { class: 'totais' },
      h('div', {}, h('small', {}, 'Respostas'), h('b', {}, tot.toLocaleString('pt-BR'))),
      h('div', {}, h('small', {}, 'Tokens de entrada'), h('b', {}, numCurto(tin))),
      h('div', {}, h('small', {}, 'Tokens de saída'), h('b', {}, numCurto(tout))),
      h('div', {}, h('small', {}, 'Custo informado'), h('b', {}, 'US$ ' + custo.toFixed(2)))))];
  if ((r.gotas || []).length) {
    nos.push(h('div', { class: 'secao' }, h('h3', {}, 'Detalhamento por gota'), h('table', { class: 'tabela' },
      h('tr', {}, h('th', {}, 'Gota'), h('th', {}, 'Respostas'), h('th', {}, 'Participação')),
      ...r.gotas.map(g => h('tr', {}, h('td', {}, g.nome), h('td', {}, String(g.msgs)), h('td', {}, Math.round(g.msgs / tot * 100) + '%'))))));
  }
  return nos;
}

// ---------- Biblioteca ----------

const TIPOS_BIB = [['', 'Tudo', 'pasta'], ['imagem', 'Imagens', 'imagem'], ['documento', 'Documentos', 'documento'], ['planilha', 'Planilhas', 'planilha'], ['audio', 'Áudio', 'audio'], ['video', 'Vídeo', 'video'], ['codigo', 'Código', 'codigo'], ['outro', 'Outros', 'clipe']];

async function telaBiblioteca() {
  const busca = h('input', { type: 'search', placeholder: 'Buscar arquivo…', value: T.bibBusca, class: 'busca-tela' });
  busca.addEventListener('change', () => { T.bibBusca = busca.value; C.recarregar(); });
  acoes(seletorServidor(), busca);
  const r = await op('biblioteca', { tipo: T.bib, busca: T.bibBusca });
  const chips = h('div', { class: 'abas-tela' }, ...TIPOS_BIB.filter(([t]) => !t || r.contagem[t]).map(([t, n, ic]) =>
    h('button', { class: 'aba-sub' + (T.bib === t ? ' sel' : ''), onclick: () => { T.bib = t; C.recarregar(); } }, C.icone(ic, 15), n, h('span', { class: 'conta-sub' }, String(t ? r.contagem[t] : r.total)))));
  if (!r.arquivos.length) return [chips, vazio(T.bib || T.bibBusca ? 'Nada com esse filtro.' : 'Nenhum arquivo ainda.', 'Planilhas, PDFs, imagens e áudios que as gotas criarem aparecem aqui, junto com os arquivos que você mandou para elas.')];
  const grade = h('div', { class: 'grade grade-arq' });
  const gs = Object.fromEntries(gotasDoServ().map(g => [g.id, g]));
  for (const a of r.arquivos) {
    const ic = (TIPOS_BIB.find(x => x[0] === a.tipo) || TIPOS_BIB[7])[2];
    const mini = h('div', { class: 'miniatura' }, C.icone(ic, 30));
    if (a.tipo === 'imagem' && a.tamanho < 1500000) carregarMiniatura(mini, a.caminho);
    const g = gs[a.gota];
    grade.append(h('button', { class: 'cartao clicavel arq', title: a.caminho, onclick: () => abrirArquivo(a) }, mini,
      h('div', { class: 'arq-nome' }, a.nome),
      h('small', { class: 'fraco' }, (g ? g.nome : a.origem) + ' · ' + tamanho(a.tamanho) + ' · ' + dataCurta(a.t))));
  }
  return [chips, grade];
}

const filaMini = [];
let miniAtivas = 0;
function carregarMiniatura(box, caminho) {
  filaMini.push(async () => {
    try { const r = await op('miniatura', { caminho }); if (r.dados) box.replaceChildren(h('img', { src: r.dados, alt: '', loading: 'lazy' })); } catch {}
  });
  proximaMini();
}
function proximaMini() {
  while (miniAtivas < 3 && filaMini.length) { miniAtivas++; filaMini.shift()().finally(() => { miniAtivas--; proximaMini(); }); }
}

async function abrirArquivo(a) {
  try {
    if (T.serv === 'local') return C.abrir({ caminho: a.caminho });
    C.aviso('Baixando do servidor…');
    const r = await C.apiOk('/servidores/arquivo', { servidor: T.serv, caminho: a.caminho });
    await C.abrir({ caminho: r.caminho });
  } catch (e) { C.aviso(e.message); }
}

// ---------- Fluxos (rotinas visuais) ----------

const ETAPAS = {
  gota: { nome: 'Gota faz', ic: '💧', desc: 'Uma gota faz um pedido (recebe o resultado da etapa anterior).' },
  aprovacao: { nome: 'Aprovação', ic: '✋', desc: 'Para e pede a sua aprovação (em qualquer aparelho).' },
  web: { nome: 'Ler página', ic: '🌐', desc: 'Lê o texto de uma página da internet.' },
  condicao: { nome: 'Condição', ic: '🔀', desc: 'Só continua se o resultado tiver (ou não tiver) um texto.' },
  imagem: { nome: 'Criar imagem', ic: '🖼️', desc: 'Cria uma imagem a partir da linha IMAGEM: (precisa da chave da OpenAI).' },
  avisar: { nome: 'Avisar no chat', ic: '🔔', desc: 'Manda o resultado como mensagem da gota (com notificação).' },
};

function descGatilho(g) {
  if (!g || g.tipo === 'manual') return '▶️ Manual';
  if (g.tipo === 'mensal') return `📅 Todo dia ${g.dia || 1} · ${g.hora}`;
  if (g.tipo === 'intervalo') return `🔁 A cada ${g.minutos >= 60 ? (g.minutos / 60).toLocaleString('pt-BR') + ' h' : g.minutos + ' min'}`;
  const d = g.dias || [];
  return `⏰ ${g.hora} · ` + (d.length === 7 ? 'todo dia' : d.join() === '0,1,2,3,4' ? 'dias úteis' : d.map(x => DIAS[x]).join(', '));
}

async function telaFluxos() {
  if (T.editor) return editorFluxo();
  acoes(seletorServidor(), h('button', { class: 'principal', onclick: escolherModelo }, '＋ Novo fluxo'));
  const r = await op('fluxos');
  T.modelos = r.modelos;
  const nos = [h('p', { class: 'fraco pequeno' }, 'Fluxos são rotinas em etapas: uma gota faz, outra revisa, você aprova e a gota avisa. Rodam sozinhos no horário ou quando você mandar.')];
  if (!r.fluxos.length) nos.push(h('div', { class: 'secao' }, h('h3', {}, 'Comece por um modelo'), gradeModelos(r.modelos)));
  else {
    const grade = h('div', { class: 'grade' });
    for (const f of r.fluxos) {
      const rodando = r.rodando.includes(f.id);
      const ult = r.execucoes.find(x => x.fluxo === f.id);
      grade.append(h('div', { class: 'cartao fluxo-cartao' + (f.ativo ? '' : ' desligado') },
        h('div', { class: 'linha-topo' }, h('span', { class: 'fluxo-ic' }, f.icone || '🔀'), h('h4', {}, f.nome)),
        h('p', { class: 'pequeno' }, descGatilho(f.gatilho) + (f.ativo ? '' : ' · desligado')),
        h('div', { class: 'cadeia' }, ...f.etapas.map(e => h('span', { class: 'elo', title: ETAPAS[e.tipo].nome }, ETAPAS[e.tipo].ic))),
        ult ? h('p', { class: 'fraco pequeno' }, 'Última vez: ' + dataCurta(ult.inicio) + ' · ' + estadoExec(ult.estado)) : null,
        h('div', { class: 'linha' },
          rodando ? h('span', { class: 'etiqueta azul' }, '⏳ rodando') : botao('▶ Rodar', async () => { await op('fluxo_rodar', { id: f.id }); C.aviso('Fluxo iniciado.'); setTimeout(C.recarregar, 800); }, 'principal'),
          botao('Editar', () => { T.editor = JSON.parse(JSON.stringify(f)); C.recarregar(); }),
          botao(f.ativo ? 'Desligar' : 'Ligar', async () => { await op('fluxo_salvar', { fluxo: Object.assign({}, f, { ativo: !f.ativo }) }); C.recarregar(); }, 'link'),
          botao('Apagar', async () => { if (!confirm(`Apagar o fluxo "${f.nome}"?`)) return; await op('fluxo_apagar', { id: f.id }); C.recarregar(); }, 'link perigo-txt'))));
    }
    nos.push(grade);
  }
  if (r.execucoes.length) {
    nos.push(h('div', { class: 'secao' }, h('h3', {}, 'Execuções recentes'), ...r.execucoes.slice(0, 12).map(x => {
      const det = h('details', { class: 'exec' }, h('summary', {}, `${x.icone || '🔀'} ${x.nome} · ${dataCurta(x.inicio)} · ${estadoExec(x.estado)}`),
        ...x.etapas.map((e, i) => h('div', { class: 'exec-etapa' }, h('b', {}, `${i + 1}. ${ETAPAS[e.tipo] ? ETAPAS[e.tipo].ic + ' ' + ETAPAS[e.tipo].nome : e.tipo}`), ' — ', estadoExec(e.estado),
          e.saida ? h('div', { class: 'fraco pequeno pre' }, e.saida) : null)));
      return det;
    })));
  }
  if ((r.rotinas || []).length) {
    nos.push(h('div', { class: 'secao' }, h('h3', {}, 'Rotinas antigas'), h('p', { class: 'fraco pequeno' }, 'Rotinas criadas pelo chat ("todo dia às 8…"). Transforme em fluxo para editar as etapas.'),
      ...r.rotinas.map(l => h('div', { class: 'cartao linha-entre', style: 'margin-top:8px' }, h('span', {}, '⏰ ', h('b', {}, l.texto), h('small', { class: 'fraco' }, ' · ' + l.descricao)),
        botao('Transformar em fluxo', async () => { await op('rotina_para_fluxo', { id: l.id }); C.aviso('Pronto: agora é um fluxo.'); C.recarregar(); })))));
  }
  return nos;
}

function estadoExec(e) {
  return { rodando: '⏳ rodando', esperando: '✋ esperando aprovação', ok: '✅ ok', erro: '⚠️ erro', negado: '🚫 não aprovado', parado: '⏹️ parado', 'sem-novidade': '💤 sem novidade', parou: '💤 parou aqui' }[e] || e;
}

function gradeModelos(modelos, aoEscolher) {
  return h('div', { class: 'grade' }, ...modelos.map(m => h('button', { class: 'cartao clicavel', onclick: () => {
    if (aoEscolher) aoEscolher();
    T.editor = { nome: m.nome === 'Canvas em branco' ? 'Novo fluxo' : m.nome, icone: m.icone, gatilho: JSON.parse(JSON.stringify(m.gatilho)), etapas: JSON.parse(JSON.stringify(m.etapas)), ativo: true, modelo: m.modelo, gota: 'gota' };
    C.recarregar();
  } }, h('div', { class: 'fluxo-ic grande' }, m.icone), h('h4', {}, m.nome), h('p', { class: 'fraco pequeno' }, m.descricao),
    h('div', { class: 'cadeia' }, ...m.etapas.map(e => h('span', { class: 'elo' }, ETAPAS[e.tipo].ic))))));
}

function escolherModelo() {
  const fechar = dialogo('Novo fluxo: escolha um modelo', [gradeModelos(T.modelos || [], () => fechar())]);
}

/** Editor visual: gatilho no topo e as etapas encadeadas, com "+" entre elas. */
function editorFluxo() {
  const f = T.editor;
  const gs = gotasDoServ();
  acoes(botao('Cancelar', () => { T.editor = null; C.recarregar(); }, 'link'),
    botao('Salvar', async () => {
      if (!f.nome.trim()) throw new Error('Dê um nome ao fluxo.');
      const r = await op('fluxo_salvar', { fluxo: f }); T.editor = null; C.aviso('Fluxo salvo.'); C.recarregar(); return r;
    }, 'principal'));
  const redesenhar = () => C.recarregar();
  const nome = h('input', { value: f.nome, maxlength: 60, class: 'nome-fluxo', oninput: ev => { f.nome = ev.target.value; } });
  const icone = h('input', { value: f.icone || '🔀', maxlength: 4, class: 'icone-fluxo', oninput: ev => { f.icone = ev.target.value; } });
  // gatilho
  const g = f.gatilho = f.gatilho || { tipo: 'manual' };
  const tipoG = h('select', { onchange: ev => { g.tipo = ev.target.value; if (g.tipo === 'horario') { g.hora = g.hora || '08:00'; g.dias = g.dias || [0, 1, 2, 3, 4]; } if (g.tipo === 'intervalo') g.minutos = g.minutos || 60; if (g.tipo === 'mensal') { g.hora = g.hora || '08:00'; g.dia = g.dia || 1; } redesenhar(); } },
    ...[['manual', '▶️ Quando eu mandar'], ['horario', '⏰ Num horário'], ['mensal', '📅 Todo mês, num dia'], ['intervalo', '🔁 A cada X minutos']].map(([v, n]) => h('option', { value: v, selected: g.tipo === v }, n)));
  const extraG = [];
  if (g.tipo === 'horario') {
    extraG.push(h('input', { type: 'time', value: g.hora, class: 'curto', onchange: ev => { g.hora = ev.target.value; } }),
      h('div', { class: 'dias' }, ...DIAS.map((d, i) => h('button', { class: 'chip-op' + (g.dias.includes(i) ? ' sel' : ''), onclick: ev => {
        g.dias = g.dias.includes(i) ? g.dias.filter(x => x !== i) : [...g.dias, i].sort(); ev.currentTarget.classList.toggle('sel');
      } }, d))));
  }
  if (g.tipo === 'mensal') {
    extraG.push(h('span', { class: 'fraco pequeno' }, 'dia '), h('input', { type: 'number', min: 1, max: 31, value: g.dia, class: 'curto', title: 'Dia do mês (em meses mais curtos, roda no último dia)', onchange: ev => { g.dia = Math.max(1, Math.min(31, +ev.target.value || 1)); } }),
      h('span', { class: 'fraco pequeno' }, ' às '), h('input', { type: 'time', value: g.hora, class: 'curto', onchange: ev => { g.hora = ev.target.value; } }));
  }
  if (g.tipo === 'intervalo') extraG.push(h('input', { type: 'number', min: 15, step: 15, value: g.minutos, class: 'curto', onchange: ev => { g.minutos = +ev.target.value; } }), h('span', { class: 'fraco pequeno' }, ' minutos (mínimo 15)'));
  const canvas = h('div', { class: 'canvas-fluxo' },
    h('div', { class: 'no-fluxo gatilho' }, h('div', { class: 'no-cab' }, h('span', {}, '⚡'), h('b', {}, 'Gatilho')), h('div', { class: 'linha' }, tipoG, ...extraG),
      h('label', {}, 'Gota principal (usada nas etapas sem gota escolhida e no aviso)', selGotasCom(f.gota, gs, v => { f.gota = v; }))));
  const mais = i => h('div', { class: 'conector' }, h('i', { class: 'seta' }), h('button', { class: 'mais-etapa', title: 'Adicionar etapa aqui', onclick: ev => menuEtapa(ev, i) }, '＋'));
  canvas.append(mais(0));
  f.etapas.forEach((e, i) => { canvas.append(noEtapa(e, i, gs)); canvas.append(mais(i + 1)); });
  if (!f.etapas.length) canvas.append(h('p', { class: 'fraco pequeno centro' }, 'Clique no ＋ para adicionar a primeira etapa.'));
  return [h('div', { class: 'linha', style: 'margin-top:0' }, icone, nome, h('label', { class: 'check' }, h('input', { type: 'checkbox', checked: f.ativo !== false, onchange: ev => { f.ativo = ev.target.checked; } }), 'Ligado')),
    h('p', { class: 'fraco pequeno' }, 'Dica: no pedido, {anterior} é o resultado da etapa anterior e {data} é a data e hora de agora.'), canvas];
}

function selGotasCom(atual, gs, aoMudar) {
  const s = selGotas(atual, gs); s.addEventListener('change', () => aoMudar(s.value)); return s;
}

function menuEtapa(ev, pos) {
  const m = document.querySelector('#menu-flutuante');
  m.replaceChildren(h('div', { class: 'menu-tit' }, 'Adicionar etapa'), ...Object.entries(ETAPAS).map(([t, e]) => h('button', { class: 'menu-linha', title: e.desc, onclick: () => {
    m.hidden = true;
    const nova = { tipo: t };
    if (t === 'gota') nova.pedido = '';
    if (t === 'aprovacao') nova.texto = 'Pode continuar?';
    if (t === 'web') nova.url = 'https://';
    if (t === 'condicao') nova.contem = '';
    if (t === 'avisar') nova.titulo = T.editor.nome;
    T.editor.etapas.splice(pos, 0, nova); C.recarregar();
  } }, e.ic + ' ' + e.nome)));
  const r = ev.currentTarget.getBoundingClientRect();
  m.hidden = false;
  m.style.left = Math.min(r.left, innerWidth - m.offsetWidth - 8) + 'px';
  m.style.top = Math.min(r.bottom + 4, innerHeight - m.offsetHeight - 8) + 'px';
  ev.stopPropagation();
}

function noEtapa(e, i, gs) {
  const f = T.editor, info = ETAPAS[e.tipo];
  const mover = d => { const j = i + d; if (j < 0 || j >= f.etapas.length) return; [f.etapas[i], f.etapas[j]] = [f.etapas[j], f.etapas[i]]; C.recarregar(); };
  const corpo = [];
  const txt = (k, ph, rows = 0) => rows ? h('textarea', { rows, placeholder: ph, oninput: ev => { e[k] = ev.target.value; } }, e[k] || '') : h('input', { value: e[k] || '', placeholder: ph, oninput: ev => { e[k] = ev.target.value; } });
  if (e.tipo === 'gota') corpo.push(h('label', {}, 'Gota', selGotasCom(e.gota || f.gota, gs, v => { e.gota = v; })), h('label', {}, 'Pedido', txt('pedido', 'O que a gota deve fazer nesta etapa?', 4)));
  if (e.tipo === 'aprovacao') corpo.push(h('label', {}, 'Pergunta', txt('texto', 'Pode continuar?')), h('p', { class: 'fraco pequeno' }, 'O pedido aparece em todos os seus aparelhos com o resultado até aqui; vale a primeira resposta (espera até 12 horas).'));
  if (e.tipo === 'web') corpo.push(h('label', {}, 'Endereço da página', txt('url', 'https://…')));
  if (e.tipo === 'condicao') corpo.push(h('label', {}, 'Continua se o resultado tiver', txt('contem', 'Ex.: ALERTA')), h('label', {}, '…e não tiver (opcional)', txt('nao_contem', '')));
  if (e.tipo === 'imagem') corpo.push(h('p', { class: 'fraco pequeno' }, info.desc + ' A imagem fica na Biblioteca (pasta Gota › Fluxos).'));
  if (e.tipo === 'avisar') corpo.push(h('label', {}, 'Título do aviso', txt('titulo', f.nome)), h('label', {}, 'Gota que avisa', selGotasCom(e.gota || f.gota, gs, v => { e.gota = v; })));
  return h('div', { class: 'no-fluxo t-' + e.tipo },
    h('div', { class: 'no-cab' }, h('span', {}, info.ic), h('b', {}, `${i + 1}. ${info.nome}`),
      h('span', { class: 'no-bts' },
        h('button', { class: 'mini-bt', title: 'Subir', onclick: () => mover(-1) }, '↑'), h('button', { class: 'mini-bt', title: 'Descer', onclick: () => mover(1) }, '↓'),
        h('button', { class: 'mini-bt', title: 'Tirar etapa', onclick: () => { f.etapas.splice(i, 1); C.recarregar(); } }, '✕'))),
    ...corpo);
}

// ---------- E-mail ----------

async function telaEmail() {
  const E = T.email;
  const busca = h('input', { type: 'search', placeholder: 'Buscar e-mails…', value: E.busca, class: 'busca-tela' });
  busca.addEventListener('change', () => { E.busca = busca.value; C.recarregar(); });
  acoes(seletorServidor(), busca, botao('↻', () => C.recarregar(), 'secundario'));
  let r;
  try { r = await op('email_caixa', { conta: E.conta, pasta: E.pasta, etiqueta: E.etiqueta, busca: E.busca }); }
  catch (e) { return [h('p', { class: 'erro-txt' }, e.message)]; }
  if (!r.contas.length && !r.itens.length) return vazio('Nenhuma conta de e-mail neste servidor.', 'Conecte com senha de app (Gmail, Outlook, iCloud…) no app da Gota do celular, em Recursos extras › E-mail, ou peça para a gota: "conecte meu e-mail".');
  E.conta = r.conta;
  const lado = h('div', { class: 'email-lado' });
  for (const c of r.contas) {
    lado.append(h('div', { class: 'email-conta' }, C.icone('email', 14), ' ' + c.email, c.modo === 'agir' ? null : h('small', { class: 'fraco' }, ' (só leitura)')));
    if (c.id === r.conta) for (const p of r.pastas) lado.append(h('button', { class: 'pasta-bt' + (E.pasta === p.i && E.pasta !== 'notificacoes' ? ' ativo' : ''), onclick: () => { E.pasta = p.i; E.aberto = null; C.recarregar(); } }, p.nome === 'INBOX' ? 'Caixa de entrada' : p.nome));
    if (c.id !== r.conta || !r.pastas.length) lado.append(h('button', { class: 'pasta-bt', onclick: () => { E.conta = c.id; E.pasta = 0; E.aberto = null; C.recarregar(); } }, 'Caixa de entrada'));
  }
  if ((r.notificacoes || {}).total) lado.append(h('button', { class: 'pasta-bt' + (E.pasta === 'notificacoes' ? ' ativo' : ''), onclick: () => { E.pasta = 'notificacoes'; E.aberto = null; C.recarregar(); } }, C.icone('celular', 14), ' Notificações do celular'));
  lado.append(h('div', { class: 'email-conta' }, C.icone('etiqueta', 14), ' Etiquetas'), h('button', { class: 'pasta-bt' + (!E.etiqueta ? ' ativo' : ''), onclick: () => { E.etiqueta = ''; C.recarregar(); } }, 'Todas'),
    ...r.etiquetas.map(t => h('button', { class: 'pasta-bt' + (E.etiqueta === t ? ' ativo' : ''), onclick: () => { E.etiqueta = t; C.recarregar(); } }, corEtiqueta(t), ' ', t)));
  const lista = h('div', { class: 'email-lista' });
  if (!r.itens.length) lista.append(h('p', { class: 'fraco pequeno centro' }, 'Nenhum e-mail aqui nos últimos 14 dias.'));
  for (const m of r.itens) {
    lista.append(h('button', { class: 'email-item' + (m.lido ? '' : ' nao-lido') + (E.aberto === m.id ? ' ativo' : ''), onclick: ev => { E.aberto = m.id; for (const x of lista.children) x.classList.remove('ativo'); ev.currentTarget.classList.add('ativo'); abrirEmail(m, r, leitura); } },
      h('div', { class: 'linha-entre' }, h('b', { class: 'corta' }, m.de.replace(/<.*>/, '').trim() || m.de), h('small', { class: 'fraco' }, m.data)),
      h('div', { class: 'corta' }, m.assunto), m.previa ? h('small', { class: 'fraco corta' }, m.previa) : null,
      m.etiquetas.length ? h('div', {}, ...m.etiquetas.map(t => h('span', { class: 'etiqueta ' + classeEtiqueta(t) }, t))) : null));
  }
  const leitura = h('div', { class: 'email-leitura' }, h('p', { class: 'fraco centro', style: 'margin-top:40px' }, 'Escolha um e-mail.'));
  const aberto = E.aberto && r.itens.find(m => m.id === E.aberto);
  if (aberto) abrirEmail(aberto, r, leitura);
  return [h('div', { class: 'email-grade' }, lado, lista, leitura)];
}

const classeEtiqueta = t => ({ Urgente: 'vermelha', 'Follow up': 'laranja', Aguardando: 'azul', Pessoal: 'verde' })[t] || '';
const corEtiqueta = t => h('i', { class: 'ponto-et', style: 'background:' + ({ Urgente: '#ef4444', 'Follow up': '#f59e0b', Aguardando: '#3b82f6', Pessoal: '#22c55e' }[t] || '#8e8e95') });

async function abrirEmail(m, r, box) {
  box.replaceChildren(h('p', { class: 'fraco' }, 'Abrindo…'));
  let d;
  try { d = await op('email_ler', { id: m.id }); } catch (e) { box.replaceChildren(h('p', { class: 'erro-txt' }, e.message)); return; }
  const conta = r.contas.find(c => c.id === m.conta) || {};
  let tags = d.etiquetas || [];
  const tagsBox = h('div', { class: 'abas-tela' });
  const desenharTags = () => tagsBox.replaceChildren(...r.etiquetas.map(t => h('button', { class: 'chip-op' + (tags.includes(t) ? ' sel' : ''), onclick: async () => {
    tags = tags.includes(t) ? tags.filter(x => x !== t) : [...tags, t];
    await op('email_etiquetar', { id: m.id, etiquetas: tags }); m.etiquetas = tags; desenharTags();
  } }, corEtiqueta(t) + ' ' + t)), h('button', { class: 'chip-op', onclick: async () => {
    const t = (prompt('Nome da etiqueta nova:') || '').trim(); if (!t) return;
    tags = [...tags, t]; r.etiquetas.push(t); await op('email_etiquetar', { id: m.id, etiquetas: tags }); desenharTags();
  } }, '＋'));
  desenharTags();
  const resposta = h('div', { class: 'resposta-ia' });
  const gs = gotasDoServ();
  const orient = h('input', { placeholder: 'Orientação para a resposta (opcional): ex. aceite e proponha terça' });
  const selG = selGotas((gs[0] || {}).id, gs);
  const responder = async () => {
    const prog = h('span', {}, 'A gota está escrevendo…');
    resposta.replaceChildren(h('div', { class: 'digitando' }, h('i'), h('i'), h('i'), prog));
    try {
      // em segundo plano: a gota pode levar mais que o tempo limite de uma chamada (outro servidor ou web)
      let x = await op('email_ia', { id: m.id, orientacao: orient.value, gota: selG.value, assinc: true });
      if (x.job) {
        const ini = Date.now();
        for (;;) {
          await new Promise(r => setTimeout(r, 2500));
          if (!resposta.isConnected) return;   // saiu do e-mail: a tela não espera mais
          let e;
          try { e = await op('email_ia_estado', { job: x.job }); } catch (err) { if (/não existe|reiniciou/.test(err.message) || Date.now() - ini > 600000) throw err; continue; }
          if (e.pronto) { x = e; break; }
          prog.textContent = `A gota está escrevendo… ${e.segundos || Math.round((Date.now() - ini) / 1000)} s`;
          if (Date.now() - ini > 600000) throw new Error('A gota demorou demais (10 min). Tente de novo.');
        }
      }
      const ta = h('textarea', { rows: 10 }, x.texto);
      resposta.replaceChildren(h('label', {}, 'Rascunho (revise antes de enviar)', ta), h('div', { class: 'linha' },
        conta.modo === 'agir' ? botao('Enviar', async () => {
          if (!confirm('Enviar esta resposta agora?')) return;
          const s = await op('email_responder', { id: m.id, texto: ta.value, enviar: true });
          C.aviso('Enviado!' + (s.aviso || '')); resposta.replaceChildren(h('p', { class: 'bom-txt' }, '✅ Resposta enviada.'));
        }, 'principal') : h('small', { class: 'fraco' }, 'Conta só de leitura: copie o texto e envie pelo seu programa de e-mail.'),
        botao('Copiar', async () => { await navigator.clipboard.writeText(ta.value); C.aviso('Copiado.'); }),
        botao('Escrever de novo', responder, 'link')));
    } catch (e) { resposta.replaceChildren(h('p', { class: 'erro-txt' }, e.message)); }
  };
  box.replaceChildren(tagsBox, h('div', { class: 'email-texto' }, d.texto),
    m.id.startsWith('n') ? null : h('div', { class: 'cartao' }, h('b', { class: 'com-icone' }, C.icone('brilho', 15), ' Responder com IA'), orient, h('div', { class: 'linha' }, selG, botao('Escrever resposta', responder, 'principal'),
      conta.modo === 'agir' ? botao('Lixeira', async () => { if (!confirm('Mover para a lixeira?')) return; await op('email_mover', { id: m.id }); T.email.aberto = null; C.recarregar(); }, 'link perigo-txt') : null)),
    resposta);
}

// ---------- CRM ----------

const NOMES_ETAPA = { lead: 'Lead', conversa: 'Em conversa', proposta: 'Proposta', cliente: 'Cliente', perdido: 'Perdido' };

async function telaCrm() {
  acoes(seletorServidor(), botao('＋ Cliente', () => editarCliente({})), botao('＋ Pagamento', () => editarPagamento({})), botao('Importar CSV', importarCsv, 'link'));
  const r = await op('crm');
  T.crm = r;
  const s = r.resumo;
  const nos = [h('div', { class: 'grade grade-num' },
    h('div', { class: 'cartao' }, h('small', { class: 'fraco' }, 'Recebido no mês'), h('div', { class: 'numero bom-txt' }, reais(s.recebido_mes))),
    h('div', { class: 'cartao' }, h('small', { class: 'fraco' }, 'A receber'), h('div', { class: 'numero' }, reais(s.a_receber))),
    h('div', { class: 'cartao' }, h('small', { class: 'fraco' }, 'Atrasado'), h('div', { class: 'numero' + (s.atrasado ? ' erro-txt' : '') }, reais(s.atrasado))),
    h('div', { class: 'cartao' }, h('small', { class: 'fraco' }, 'Clientes · negociações'), h('div', { class: 'numero' }, `${s.clientes} · ${s.leads}`))),
  h('div', { class: 'abas-tela', style: 'margin-top:14px' }, ...[['clientes', 'Clientes', 'pessoas'], ['pagamentos', 'Pagamentos', 'dinheiro']].map(([a, n, ic]) =>
    h('button', { class: 'aba-sub' + (T.crmAba === a ? ' sel' : ''), onclick: () => { T.crmAba = a; C.recarregar(); } }, C.icone(ic, 15), n)),
    botao('Perguntar à gota', () => C.enviarPara(T.serv, (gotasDoServ().find(g => g.id === 'gota') || gotasDoServ()[0] || { id: 'gota' }).id, 'Analise meu CRM e diga quem preciso cobrar ou contatar esta semana:\n\n' + resumoCrm(r)), 'link'))];
  const nomeCli = id => (r.clientes.find(c => c.id === id) || {}).nome || '—';
  if (T.crmAba === 'clientes') {
    if (!r.clientes.length) nos.push(vazio('Nenhum cliente ainda.', 'Adicione clientes e acompanhe do primeiro contato até o pagamento.'));
    else nos.push(h('div', { class: 'kanban' }, ...r.etapas.map(et => {
      const cs = r.clientes.filter(c => (c.etapa || 'lead') === et);
      return h('div', { class: 'coluna' }, h('div', { class: 'coluna-cab' }, NOMES_ETAPA[et], h('span', { class: 'etiqueta' }, String(cs.length))),
        ...cs.map(c => {
          const devido = r.pagamentos.filter(p => p.cliente === c.id && p.estado === 'pendente').reduce((s2, p) => s2 + +p.valor, 0);
          return h('button', { class: 'cartao clicavel cli', onclick: () => editarCliente(c) }, h('b', {}, c.nome), c.empresa ? h('small', { class: 'fraco' }, ' · ' + c.empresa) : null,
            c.email || c.telefone ? h('div', { class: 'fraco pequeno corta' }, [c.email, c.telefone].filter(Boolean).join(' · ')) : null,
            devido ? h('div', { class: 'pequeno laranja-txt' }, 'a receber ' + reais(devido)) : null);
        }));
    })));
  } else {
    const ps = [...r.pagamentos].sort((a, b) => String(b.vencimento || '').localeCompare(String(a.vencimento || '')));
    if (!ps.length) nos.push(vazio('Nenhum pagamento ainda.', 'Registre cobranças ou importe o CSV do Mercado Pago ou da Hotmart.'));
    else nos.push(h('table', { class: 'tabela' }, h('tr', {}, h('th', {}, 'Vencimento'), h('th', {}, 'Cliente'), h('th', {}, 'Descrição'), h('th', {}, 'Valor'), h('th', {}, 'Situação')),
      ...ps.map(p => h('tr', { class: 'clicavel', onclick: () => editarPagamento(p) }, h('td', {}, (p.vencimento || '').split('-').reverse().join('/')), h('td', {}, nomeCli(p.cliente)),
        h('td', {}, p.descricao || ''), h('td', {}, reais(p.valor)),
        h('td', {}, h('span', { class: 'etiqueta ' + ({ pago: 'verde', atrasado: 'vermelha', pendente: 'laranja' }[p.estado_visto] || '') }, { pago: 'Pago', atrasado: 'Atrasado', pendente: 'Pendente', cancelado: 'Cancelado' }[p.estado_visto] || p.estado_visto),
          p.origem && p.origem !== 'manual' ? h('small', { class: 'fraco' }, ' ' + p.origem) : null)))));
  }
  return nos;
}

function resumoCrm(r) {
  const nome = id => (r.clientes.find(c => c.id === id) || {}).nome || 'sem cliente';
  return 'Clientes:\n' + r.clientes.map(c => `- ${c.nome} (${NOMES_ETAPA[c.etapa] || 'Lead'})${c.notas ? ': ' + c.notas.slice(0, 120) : ''}`).join('\n') +
    '\n\nPagamentos pendentes:\n' + r.pagamentos.filter(p => p.estado === 'pendente').map(p => `- ${nome(p.cliente)}: ${reais(p.valor)} vence ${p.vencimento || '?'} (${p.descricao || ''})`).join('\n');
}

function editarCliente(c) {
  const f = {};
  const inp = (k, rot, tipo = 'text') => campo(rot, f[k] = h('input', { type: tipo, value: c[k] || '' }));
  f.etapa = h('select', {}, ...Object.entries(NOMES_ETAPA).map(([k, n]) => h('option', { value: k, selected: (c.etapa || 'lead') === k }, n)));
  f.notas = h('textarea', { rows: 4 }, c.notas || '');
  const pags = c.id ? (T.crm.pagamentos || []).filter(p => p.cliente === c.id) : [];
  const fechar = dialogo(c.id ? c.nome : 'Novo cliente', [inp('nome', 'Nome'), inp('empresa', 'Empresa'), inp('email', 'E-mail', 'email'), inp('telefone', 'Telefone'),
    campo('Etapa', f.etapa), campo('Notas', f.notas),
    pags.length ? h('div', { class: 'pequeno', style: 'margin-top:10px' }, h('b', {}, 'Pagamentos'), ...pags.map(p => h('div', { class: 'fraco' }, `${(p.vencimento || '').split('-').reverse().join('/')} · ${reais(p.valor)} · ${p.estado}`))) : null], [
    botao('Salvar', async () => {
      await op('crm_cliente', { cliente: { id: c.id, nome: f.nome.value, empresa: f.empresa.value, email: f.email.value, telefone: f.telefone.value, etapa: f.etapa.value, notas: f.notas.value } });
      fechar(); C.recarregar();
    }, 'principal'),
    c.id ? botao('＋ Pagamento', () => { fechar(); editarPagamento({ cliente: c.id }); }) : null,
    c.id ? botao('Apagar', async () => { if (!confirm('Apagar este cliente?')) return; await op('crm_apagar', { tipo: 'cliente', id: c.id }); fechar(); C.recarregar(); }, 'link perigo-txt') : null].filter(Boolean));
}

function editarPagamento(p) {
  const cs = (T.crm && T.crm.clientes) || [];
  const cli = h('select', {}, h('option', { value: '' }, '— sem cliente —'), ...cs.map(c => h('option', { value: c.id, selected: p.cliente === c.id }, c.nome)));
  const desc = h('input', { value: p.descricao || '', placeholder: 'Ex.: Mensalidade de dezembro' });
  const valor = h('input', { value: p.valor ? Number(p.valor).toFixed(2).replace('.', ',') : '', placeholder: '0,00', inputmode: 'decimal' });
  const venc = h('input', { type: 'date', value: p.vencimento || new Date(Date.now() - new Date().getTimezoneOffset() * 60000).toISOString().slice(0, 10) });
  const estado = h('select', {}, ...[['pendente', 'Pendente'], ['pago', 'Pago'], ['cancelado', 'Cancelado']].map(([k, n]) => h('option', { value: k, selected: (p.estado || 'pendente') === k }, n)));
  const link = h('input', { value: p.link || '', placeholder: 'Link de pagamento (Mercado Pago, Hotmart…) opcional' });
  const fechar = dialogo(p.id ? 'Pagamento' : 'Novo pagamento', [campo('Cliente', cli), campo('Descrição', desc), campo('Valor (R$)', valor), campo('Vencimento', venc), campo('Situação', estado), campo('Link', link)], [
    botao('Salvar', async () => {
      await op('crm_pagamento', { pagamento: { id: p.id, cliente: cli.value, descricao: desc.value, valor: valor.value, vencimento: venc.value, estado: estado.value, link: link.value, origem: p.origem || 'manual' } });
      fechar(); C.recarregar();
    }, 'principal'),
    p.link ? botao('Abrir link', () => C.abrir({ url: p.link })) : null,
    p.id ? botao('Apagar', async () => { if (!confirm('Apagar este pagamento?')) return; await op('crm_apagar', { tipo: 'pagamento', id: p.id }); fechar(); C.recarregar(); }, 'link perigo-txt') : null].filter(Boolean));
}

/** Divide um CSV em pedaços de até ~max caracteres, só em quebras de linha fora de aspas, repetindo o cabeçalho. */
function partesCsv(texto, max) {
  if (texto.length <= max) return [texto];
  const linhas = []; let ini = 0, aspas = false;
  for (let i = 0; i < texto.length; i++) {
    const c = texto[i];
    if (c === '"') aspas = !aspas;
    else if (c === '\n' && !aspas) { linhas.push(texto.slice(ini, i + 1)); ini = i + 1; }
  }
  if (ini < texto.length) linhas.push(texto.slice(ini));
  const cab = linhas.shift() || '', out = []; let atual = '';
  for (const l of linhas) { if (atual && atual.length + l.length > max) { out.push(cab + atual); atual = ''; } atual += l; }
  if (atual) out.push(cab + atual);
  return out.length ? out : [texto];
}

function importarCsv() {
  const arq = h('input', { type: 'file', accept: '.csv,text/csv' });
  const origem = h('select', {}, ...[['mercadopago', 'Mercado Pago'], ['hotmart', 'Hotmart'], ['csv', 'Planilha (CSV)']].map(([k, n]) => h('option', { value: k }, n)));
  const fechar = dialogo('Importar pagamentos', [h('p', { class: 'fraco pequeno' }, 'Exporte o relatório de vendas/pagamentos em CSV (Mercado Pago › Relatórios, Hotmart › Vendas) e escolha o arquivo. A Gota acha as colunas de nome, valor, data e situação.'),
    campo('De onde vem', origem), campo('Arquivo CSV', arq)], [
    botao('Importar', async () => {
      const f = arq.files[0]; if (!f) throw new Error('Escolha o arquivo.');
      // arquivo grande vai em partes (cada uma com o cabeçalho), para caber no limite de mensagem da rede
      const partes = partesCsv(await f.text(), 150000);
      let importados = 0, repetidos = 0;
      for (const p of partes) { const r = await op('crm_importar', { csv: p, origem: origem.value }); importados += r.importados || 0; repetidos += r.repetidos || 0; }
      fechar(); C.aviso(`${importados} pagamento(s) importado(s).` + (repetidos ? ` ${repetidos} já estavam no CRM e foram pulados.` : '')); T.crmAba = 'pagamentos'; C.recarregar();
    }, 'principal')]);
}

// ---------- Loja: apps, gotas prontas e habilidades ----------

async function telaLoja() {
  acoes(seletorServidor());
  const r = await op('loja');
  const abas = h('div', { class: 'abas-tela' }, ...[['apps', 'Apps', 'loja'], ['gotas', 'Gotas prontas', 'gotas'], ['habilidades', 'Habilidades', 'brilho'], ['custom', 'Adicionar personalizado', 'mais']].map(([a, n, ic]) =>
    h('button', { class: 'aba-sub' + (T.lojaAba === a ? ' sel' : ''), onclick: () => { T.lojaAba = a; C.recarregar(); } }, C.icone(ic, 15), n)));
  const nos = [abas];
  if (T.lojaAba === 'apps') {
    if (!r.integracoes) return [abas, vazio('As integrações não estão disponíveis neste servidor.')];
    const busca = h('input', { type: 'search', placeholder: 'Buscar no catálogo (Notion, Canva, Stripe…)' });
    const grade = h('div', { class: 'lista-apps' });
    // linhas compactas: inicial colorida, nome e descrição, e o botão com contorno à direita
    const tom = n => { let x = 0; for (const ch of n) x = (x * 31 + ch.charCodeAt(0)) % 360; return `hsl(${x} 55% 42%)`; };
    const desenhar = itens => grade.replaceChildren(...itens.map(a => h('div', { class: 'app-linha' },
      h('span', { class: 'app-logo', style: 'background:' + tom(a.nome) }, a.nome.trim().slice(0, 1).toUpperCase()),
      h('span', { class: 'app-txt' }, h('b', {}, a.nome, a.verificado ? h('span', { class: 'verif', title: 'Oficial: ' + a.verificado }, C.icone('check', 11)) : null), h('small', {}, a.descricao || '')),
      a.conectada ? h('span', { class: 'etiqueta verde' }, 'Conectado') : a.suportado === false ? h('small', { class: 'fraco' }, a.motivo || 'não suportado aqui') : botao('＋ Conectar', () => conectarApp(a), 'secundario'))));
    busca.addEventListener('change', async () => {
      if (!busca.value.trim()) return desenhar(r.apps);
      grade.replaceChildren(h('p', { class: 'fraco' }, 'Buscando…'));
      try { desenhar((await op('loja_buscar', { q: busca.value })).itens || []); } catch (e) { grade.replaceChildren(h('p', { class: 'erro-txt' }, e.message)); }
    });
    desenhar(r.apps);
    nos.push(busca, grade);
    if (r.conectadas.length) nos.push(h('div', { class: 'secao' }, h('h3', {}, 'Conectados'), ...r.conectadas.map(x => h('div', { class: 'fraco pequeno' }, x.nome + ' · ' + (x.estado || '')))));
  }
  if (T.lojaAba === 'gotas') {
    nos.push(h('p', { class: 'fraco pequeno' }, 'Gotas com papel e jeito prontos. Depois de instalar, dá para mudar tudo em Ajustes › Gotas.'),
      h('div', { class: 'grade' }, ...r.gotas_prontas.map(g => h('div', { class: 'cartao' }, h('div', { class: 'linha-topo' }, C.bolinha(g.cor, 40, g.roupa, g.forma), h('h4', {}, g.nome, h('em', { class: 'papel' }, g.papel))),
        h('p', { class: 'fraco pequeno' }, g.descricao),
        g.instalada ? h('span', { class: 'etiqueta verde' }, 'Instalada') : botao('Instalar', async () => { await op('loja_instalar', { tipo: 'gota', id: g.id }); C.aviso(`A ${g.nome} chegou!`); await C.atualizarServidores(); C.recarregar(); }, 'principal')))));
  }
  if (T.lojaAba === 'habilidades') {
    nos.push(h('p', { class: 'fraco pequeno' }, 'Habilidades são jeitos de trabalhar que você liga em cada gota.'),
      h('div', { class: 'grade' }, ...r.habilidades.map(hb => h('div', { class: 'cartao' }, h('h4', {}, hb.icone + ' ' + hb.nome), h('p', { class: 'fraco pequeno' }, hb.descricao),
        h('div', { class: 'abas-tela' }, ...r.gotas.map(g => h('button', { class: 'chip-op' + (hb.em.includes(g.id) ? ' sel' : ''), title: hb.em.includes(g.id) ? 'Tirar desta gota' : 'Ligar nesta gota',
          onclick: async () => { try { await op('loja_instalar', { tipo: 'habilidade', id: hb.id, gota: g.id }); C.recarregar(); } catch (e) { C.aviso(e.message); } } }, (hb.em.includes(g.id) ? '✓ ' : '') + g.nome)))))));
  }
  if (T.lojaAba === 'custom') {
    const nome = h('input', { placeholder: 'Ex.: Meu sistema' }), url = h('input', { placeholder: 'https://… (servidor MCP remoto)' });
    const cabN = h('input', { placeholder: 'Authorization', value: 'Authorization' }), cabV = h('input', { placeholder: 'Token ou chave (opcional)', type: 'password' });
    const cmd = h('input', { placeholder: 'ou um comando local: npx -y pacote-mcp' }), env = h('textarea', { rows: 2, placeholder: 'Variáveis (uma por linha): CHAVE=valor' });
    nos.push(h('div', { class: 'cartao', style: 'max-width:560px' }, h('h4', {}, 'Integração personalizada (MCP)'),
      h('p', { class: 'fraco pequeno' }, 'Conecte qualquer servidor MCP pelo endereço ou por um comando. As gotas Claude/ChatGPT passam a usar as ferramentas dele (só leitura até você liberar "Lê e age").'),
      campo('Nome', nome), campo('Endereço (URL)', url), h('div', { class: 'linha' }, campo('Cabeçalho', cabN), campo('Valor', cabV)), campo('Comando', cmd), campo('Variáveis', env),
      h('div', { class: 'linha' }, botao('Adicionar', async () => {
        const x = await op('loja_conectar', { custom: { nome: nome.value, url: url.value, cabecalho_nome: cabN.value, cabecalho_valor: cabV.value, comando: cmd.value, env: env.value } });
        if (x.abrir) C.abrir({ url: x.abrir });
        C.aviso('Integração adicionada.'); T.lojaAba = 'apps'; C.recarregar();
      }, 'principal'))));
  }
  return nos;
}

async function conectarApp(a) {
  let d;
  try { d = await op('loja_detalhe', { registro: a.registro }); } catch (e) { return C.aviso(e.message); }
  const campos = (d.campos || []).map(c => ({ c, inp: h('input', { type: c.segredo ? 'password' : 'text', placeholder: c.descricao || c.rotulo, value: c.modelo || '' }) }));
  const fechar = dialogo('Conectar ' + (d.nome || a.nome), [h('p', { class: 'fraco pequeno' }, d.descricao || a.descricao || ''),
    d.dica ? h('p', { class: 'pequeno' }, d.dica) : null,
    ...campos.map(({ c, inp }) => campo(c.rotulo + (c.obrigatorio ? ' *' : ''), inp)),
    d.login === 'oauth' ? h('p', { class: 'fraco pequeno' }, 'Vai abrir o navegador para você entrar na sua conta.') : null].filter(Boolean), [
    botao('Conectar', async () => {
      const valores = Object.fromEntries(campos.map(({ c, inp }) => [c.chave, inp.value]));
      const r = await op('loja_conectar', { registro: a.registro, valores });
      if (r.abrir) C.abrir({ url: r.abrir });
      fechar(); C.aviso(r.abrir ? 'Termine o login no navegador.' : 'Conectado!'); C.recarregar();
    }, 'principal')]);
}

export const TELAS = { topicos: telaTopicos, uso: telaUso, biblioteca: telaBiblioteca, fluxos: telaFluxos, email: telaEmail, crm: telaCrm, loja: telaLoja };
export function telaAtiva() { return T; }

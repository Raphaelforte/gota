// Telas da barra lateral (além das conversas): Tópicos, Uso, Biblioteca, Fluxos, E-mail, CRM e Loja.
// Cada tela fala com o servidor escolhido (este computador = "local", ou outro servidor da conta) pelo /servidores/op.
// Sem innerHTML: todo texto entra como texto; a resposta da IA passa pelo textoRico.

let C = null;   // contexto que o app.js entrega (api, el, icone, conversas…)
const T = { serv: 'local', topico: null, rascunho: '', bib: '', bibBusca: '', bibEsc: '', crmAba: 'clientes', lojaAba: 'apps', email: { conta: '', pasta: 0, aberto: null, etiqueta: '', busca: '' }, editor: null };

export function ctxTelas(o) { C = o; return o; }
// "1 nó" / "3 nós": plural de verdade, sem "(s)".
export function plural(n, um, varios) { n = Number(n) || 0; return n.toLocaleString('pt-BR') + ' ' + (n === 1 ? um : varios); }

// ---------- utilidades ----------

const op = (nome, args = {}) => C.apiOk('/servidores/op', { servidor: T.serv, op: nome, args });
const h = (...a) => C.el(...a);
const dolares = v => 'US$ ' + Number(v || 0).toLocaleString('pt-BR', { minimumFractionDigits: 2, maximumFractionDigits: 2 });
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
  // botão + menu (como Colunas/Exportar), não o <select> nativo
  const nomeServ = s => s.nome + (s.id === 'local' ? ' (este)' : '');
  const icServ = s => C.icone((C.PLAT || {})[(s.servidor || {}).plataforma] || 'servidor', 15);
  const atual = l.find(s => s.id === T.serv) || l[0];
  const bt = h('button', { class: 'secundario com-icone sel-serv-bt', title: 'Servidor', 'aria-haspopup': 'menu', onclick: () => {
    if (document.querySelector('.pop-tela.pop-serv')) return document.querySelector('.pop-tela.pop-serv')._fechar();
    const p = popover(bt, h('div', { class: 'pop-tit' }, 'Servidor'), ...l.map(s => h('button', { class: 'menu-linha' + (s.id === T.serv ? ' sel' : ''), role: 'menuitemradio', 'aria-checked': String(s.id === T.serv),
      onclick: () => { p._fechar(); if (s.id === T.serv) return; T.serv = s.id; T.servEscolhido = true; T.topico = null; C.recarregar(); } },
      icServ(s), h('span', { class: 'corta' }, nomeServ(s)), s.id === T.serv ? C.icone('check', 14) : null)));
    p.classList.add('pop-serv');
  } }, icServ(atual), h('span', { class: 'corta' }, nomeServ(atual)), C.icone('seta_baixo', 13));
  return bt;
}

function acoes(...nos) {
  document.querySelectorAll('.pop-tela').forEach(p => p._fechar());   // trocou de tela: fecha a janelinha de Colunas/Exportar
  const box = C.acoes(); box.replaceChildren(...nos.filter(Boolean));
}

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
  // Esc fecha só o diálogo de cima (o último aberto)
  const tecla = ev => { if (ev.key === 'Escape' && !ev.defaultPrevented && [...document.querySelectorAll('.fundo-modal')].pop() === fundo) { ev.preventDefault(); fechar(); } };
  const fechar = () => { fundo.remove(); document.removeEventListener('keydown', tecla); };
  document.addEventListener('keydown', tecla);
  fundo.append(h('div', { class: 'modal modal-auto' },
    h('header', { class: 'modal-cab' }, h('button', { class: 'redondo', title: 'Fechar', onclick: fechar }, C.icone('fechar', 18)), h('b', {}, titulo)),
    h('div', { class: 'modal-corpo' }, ...[].concat(corpo)),
    botoes.length ? h('div', { class: 'linha modal-pe' }, ...botoes) : null));
  fundo.addEventListener('click', ev => { if (ev.target === fundo) fechar(); });
  document.body.append(fundo);
  return fechar;
}

/** Busca enquanto digita: espera 300 ms sem tecla antes de chamar fn. */
function aoDigitar(fn, ms = 300) { let t = 0; return () => { clearTimeout(t); t = setTimeout(fn, ms); }; }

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
  const grupos = [['precisa'], ['erro'], ['trabalhando'], ['espera'], ['pronto'], ['concluido']];
  const lista = h('div', { class: 'grupo-top' });
  for (const g of grupos) {
    const itens = l.filter(t => g.includes(t.estado));
    if (!itens.length) continue;
    const [nome, cor] = EST_TOP[g[0]];
    lista.append(h('h5', {}, nome, h('span', {}, String(itens.length))));
    for (const t of itens.slice(0, g[0] === 'concluido' ? 12 : 60)) {
      const estado = t.estado === 'trabalhando' ? (t.ultima || 'Trabalhando…') : t.estado === 'espera' ? 'Na fila' : (EST_TOP[t.estado] || [t.estado])[0];
      lista.append(h('button', { class: 'linha-top' + (t.lido ? '' : ' nao-lido'), onclick: () => { T.topico = t.id; C.recarregar(); } },
        h('span', { class: 'top-ponto ' + cor, title: t.lido ? null : 'Resposta nova', 'aria-label': t.lido ? null : 'Resposta nova' }),
        h('span', { class: 't' }, t.titulo), h('span', { class: 'e corta' + (t.estado === 'erro' ? ' erro' : ''), style: 'max-width:220px' }, estado),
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
  // "Levar para o chat" leva a última resposta de verdade da gota (nunca uma mensagem de erro)
  const resultado = [...(t.mensagens || [])].reverse().find(m => m.de === 'ela' && !m.erro && String(m.texto || '').trim());
  return [
    h('div', { class: 'linha', style: 'margin-top:0' }, h('button', { class: 'link', onclick: () => { T.topico = null; T.rascunho = ''; C.recarregar(); } }, '← Todos os tópicos'),
      h('span', { class: 'etiqueta ' + cor }, nome)),
    h('h3', { class: 'topico-tit' }, C.bolinha(g.cor, 26, g.roupa, g.forma), ' ', t.titulo),
    h('p', { class: 'fraco pequeno' }, `${g.nome} · começou ${dataCurta(t.criado)}` + (!t.de ? '' : t.de === 'este aparelho' ? ' · pedido deste aparelho' : ` · pedido de ${t.de}`)),
    msgs,
    h('div', { class: 'responder-topico' }, resp, h('div', { class: 'linha' },
      botao('Enviar', async () => { if (!resp.value.trim()) return; await op('topico_responder', { id, texto: resp.value }); T.rascunho = ''; C.recarregar(); }, 'principal'),
      ocupado ? botao('Parar', async () => { await op('topico_parar', { id }); C.recarregar(); }, 'perigo') : null,
      !ocupado && t.estado !== 'concluido' ? botao('✓ Concluir', async () => { await op('topico_concluir', { id }); T.topico = null; C.recarregar(); }) : null,
      resultado ? botao('Levar para o chat', async () => {
        await C.enviarPara(T.serv, t.gota, `Sobre o tópico "${t.titulo}", que você fez separado, o resultado foi:\n\n${resultado.texto}\n\nGuarde isso no contexto desta conversa.`);
      }, 'link') : null,
      botao('Apagar', async () => { if (!confirm('Apagar este tópico?')) return; await op('topico_apagar', { id }); T.topico = null; C.recarregar(); }, 'link perigo-txt')))];
}

// ---------- Uso ----------

async function telaUso() {
  acoes(seletorServidor());
  const r = await op('uso', { sem_planos: true });
  const nos = [];
  // limites dos planos (janela de 5 horas e semanal): vêm dos provedores, carregam depois
  const planos = h('div', { class: 'grade grade-planos' }, h('p', { class: 'fraco pequeno' }, 'Lendo os limites dos planos…'));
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
        i.renova ? h('small', { class: 'fraco' }, 'renova ' + i.renova) : '');   // append(null) escreve "null"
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
    h('div', { class: 'uso-total' }, custo ? dolares(custo) : tot.toLocaleString('pt-BR')),
    h('small', { class: 'fraco' }, custo ? `custo das chaves de API em 30 dias (assinaturas não entram) · ${tot.toLocaleString('pt-BR')} ${tot === 1 ? 'resposta' : 'respostas'}`
      : 'respostas nos últimos 30 dias (as assinaturas não informam custo)'),
    h('div', { class: 'uso-prov' }, ...provs.map(p => h('div', { class: 'p' }, h('i', { style: 'background:' + cor[p.provedor] }), h('span', {}, p.nome),
      h('b', {}, p.custo ? dolares(p.custo) : String(p.msgs)),
      h('small', {}, `${Math.round(p.msgs / tot * 100)}% das respostas · ${numCurto(p.tin + p.tout)} tokens`)))));
  // valor de cada dia: com o mouse por cima ou com um toque (celular)
  const tocar = ev => { const c = ev.currentTarget, v = c.classList.contains('ver'); barras.querySelectorAll('.col.ver').forEach(x => x.classList.remove('ver')); if (!v) c.classList.add('ver'); };
  const barras = h('div', { class: 'barras-emp' }, ...dias.map(d => h('div', { class: 'col', style: `height:${d.msgs / max * 100}%`, onclick: tocar,
    'data-v': `${d.dia.slice(8)}/${d.dia.slice(5, 7)}: ${d.msgs === 1 ? '1 resposta' : d.msgs + ' respostas'}` + (d.custo ? ' · ' + dolares(d.custo) : '') },
    ...Object.entries(d.por || {}).map(([pv, n]) => h('i', { style: `display:block;height:${n / d.msgs * 100}%;background:${cor[pv] || '#888'}` })))));
  const direita = h('div', {}, h('div', { class: 'linha-entre' }, h('b', {}, 'Respostas por dia'), h('small', { class: 'fraco' }, 'últimos 30 dias')), barras,
    h('div', { class: 'eixo' }, ...dias.map((d, i) => h('span', {}, i % 6 === 0 ? d.dia.slice(8) + '/' + d.dia.slice(5, 7) : ''))));
  const nos = [h('div', { class: 'uso-topo' }, esquerda, direita),
    h('div', { class: 'secao' }, h('h3', {}, 'Totais'), h('div', { class: 'totais' },
      h('div', {}, h('small', {}, 'Respostas'), h('b', {}, tot.toLocaleString('pt-BR'))),
      h('div', {}, h('small', {}, 'Tokens de entrada'), h('b', {}, numCurto(tin))),
      h('div', {}, h('small', {}, 'Tokens de saída'), h('b', {}, numCurto(tout))),
      h('div', {}, h('small', {}, 'Custo das chaves de API'), h('b', {}, dolares(custo)))))];
  if ((r.gotas || []).length) {
    nos.push(h('div', { class: 'secao' }, h('h3', {}, 'Detalhamento por gota'), h('table', { class: 'tabela' },
      h('tr', {}, h('th', {}, 'Gota'), h('th', {}, 'Respostas'), h('th', {}, 'Participação')),
      ...r.gotas.map(g => h('tr', {}, h('td', {}, g.nome), h('td', {}, String(g.msgs)), h('td', {}, Math.round(g.msgs / tot * 100) + '%'))))));
  }
  return nos;
}

// ---------- Biblioteca ----------

// preferências pequenas das telas (vista, colunas, ordem) guardadas neste navegador
const pref = (k, padrao) => { try { const v = JSON.parse(localStorage.getItem('gota.' + k)); return v == null ? padrao : v; } catch { return padrao; } };
const guardarPref = (k, v) => { try { localStorage.setItem('gota.' + k, JSON.stringify(v)); } catch {} };

/** Navegação lateral dentro da tela (Biblioteca, Loja). Em telas estreitas vira uma fileira de chips (telas2.css). */
function navLado(...itens) { return h('nav', { class: 'lado-nav' }, ...itens.filter(Boolean)); }
function navItem(ic, txt, n, sel, fn, titulo) {
  return h('button', { class: 'lado-bt' + (sel ? ' sel' : ''), title: titulo || txt, onclick: fn },
    typeof ic === 'string' ? C.icone(ic, 16) : ic, h('span', { class: 'lado-txt' }, txt), n != null ? h('span', { class: 'lado-n' }, String(n)) : null);
}
const navTit = txt => h('div', { class: 'lado-tit' }, txt);

/** Janelinha presa a um botão (Colunas, Exportar…). Fecha ao clicar fora ou com Esc. */
function popover(ancora, ...conteudo) {
  document.querySelectorAll('.pop-tela').forEach(p => p._fechar());
  const r = ancora.getBoundingClientRect();
  const p = h('div', { class: 'pop-tela' }, ...conteudo);
  const fora = ev => { if (!p.contains(ev.target) && !ancora.contains(ev.target)) p._fechar(); };
  const esc = ev => { if (ev.key === 'Escape') p._fechar(); };
  p._fechar = () => { p.remove(); document.removeEventListener('mousedown', fora, true); document.removeEventListener('keydown', esc); };
  document.body.append(p);
  const larg = p.offsetWidth;
  p.style.top = Math.max(8, Math.min(r.bottom + 6, innerHeight - p.offsetHeight - 8)) + 'px';
  p.style.left = Math.max(8, Math.min(r.right - larg, innerWidth - larg - 8)) + 'px';
  setTimeout(() => { document.addEventListener('mousedown', fora, true); document.addEventListener('keydown', esc); });
  return p;
}

const TIPOS_BIB = [['', 'Tudo', 'pasta'], ['imagem', 'Imagens', 'imagem'], ['documento', 'Documentos', 'documento'], ['planilha', 'Planilhas', 'planilha'], ['audio', 'Áudio', 'audio'], ['video', 'Vídeo', 'video'], ['codigo', 'Código', 'codigo'], ['outro', 'Outros', 'clipe']];
// cor da etiqueta de tipo (MD, PDF, XLSX…), pela extensão; o resto pela categoria
const COR_EXT = { md: '#93c5fd', txt: '#cbd5e1', pdf: '#f87171', doc: '#60a5fa', docx: '#60a5fa', odt: '#60a5fa', rtf: '#60a5fa', html: '#fb923c', pptx: '#fb923c', odp: '#fb923c', epub: '#a78bfa',
  xlsx: '#4ade80', xls: '#4ade80', ods: '#4ade80', csv: '#34d399', tsv: '#34d399', json: '#fbbf24' };
const COR_TIPO = { imagem: '#f472b6', audio: '#c084fc', video: '#fb923c', codigo: '#fde68a', documento: '#93c5fd', planilha: '#4ade80', outro: '#a1a1aa' };
const corArq = a => COR_EXT[a.ext] || COR_TIPO[a.tipo] || '#a1a1aa';
const rotuloExt = a => (a.ext || '?').slice(0, 4).toUpperCase();

async function telaBiblioteca() {
  const busca = h('input', { type: 'search', placeholder: 'Buscar arquivo…', value: T.bibBusca, class: 'busca-tela' });
  busca.addEventListener('input', aoDigitar(() => { if (busca.value === T.bibBusca) return; T.bibBusca = busca.value; T.bibFoco = true; C.recarregar(); }));
  acoes(seletorServidor(), busca);
  if (T.bibFoco) { T.bibFoco = false; busca.focus(); busca.setSelectionRange(busca.value.length, busca.value.length); }   // a tela redesenha enquanto a pessoa digita
  let r = await op('biblioteca', { tipo: T.bib, busca: T.bibBusca, escopo: T.bibEsc });
  if (T.bibEsc && !r.total && !T.bib && !T.bibBusca) { T.bibEsc = ''; r = await op('biblioteca', { tipo: T.bib, busca: T.bibBusca }); }   // a gota/o fluxo sumiu
  const nav = r.nav || { total: r.total, recentes: 0, sem_gota: 0, por_gota: {}, por_fluxo: [] };   // servidor antigo: só "Todos"
  const vista = pref('bib.vista', 'grade');
  const ir = esc => () => { T.bibEsc = esc; T.bib = ''; C.recarregar(); };
  const gs = Object.fromEntries(gotasDoServ().map(g => [g.id, g]));
  const idsGota = Object.keys(nav.por_gota || {}).sort((a, b) => nav.por_gota[b] - nav.por_gota[a]);

  const lado = navLado(
    navItem('pasta', 'Todos os arquivos', nav.total, !T.bibEsc, ir('')),
    r.nav ? navItem('relogio', 'Recentes', nav.recentes, T.bibEsc === 'recentes', ir('recentes'), 'Últimos 7 dias') : null,
    nav.sem_gota ? navItem('clipe', 'Sem gota', nav.sem_gota, T.bibEsc === 'sem_gota', ir('sem_gota'), 'Arquivos que você mandou ou que estão na pasta Gota sem uma gota dona') : null,
    idsGota.length ? navTit('Por gota') : null,
    ...idsGota.map(id => { const g = gs[id] || { nome: id, cor: 'azul' }; return navItem(C.bolinha(g.cor, 18, g.roupa, g.forma), g.nome, nav.por_gota[id], T.bibEsc === 'gota:' + id, ir('gota:' + id)); }),
    (nav.por_fluxo || []).length ? navTit('Por fluxo') : null,
    ...(nav.por_fluxo || []).map(f => navItem('fluxos', f.id === '?' ? 'Fluxos antigos' : f.nome || 'Fluxo apagado', f.n, T.bibEsc === 'fluxo:' + f.id, ir('fluxo:' + f.id),
      f.id === '?' ? 'Arquivos da pasta Fluxos de antes da Biblioteca guardar de qual fluxo vieram' : null)));

  const abas = h('div', { class: 'abas-tela bib-abas' }, ...TIPOS_BIB.filter(([t]) => !t || r.contagem[t] || T.bib === t).map(([t, n, ic]) =>
    h('button', { class: 'aba-sub' + (T.bib === t ? ' sel' : ''), onclick: () => { T.bib = t; C.recarregar(); } }, C.icone(ic, 15), n, h('span', { class: 'conta-sub' }, String(t ? r.contagem[t] || 0 : r.total)))));
  const trocaVista = h('div', { class: 'troca-vista' }, ...[['grade', 'Grade'], ['lista', 'Lista']].map(([v, n]) =>
    h('button', { class: vista === v ? 'sel' : '', title: n, 'aria-label': n, onclick: () => { guardarPref('bib.vista', v); C.recarregar(); } }, C.icone(v, 15))));
  const topo = h('div', { class: 'bib-topo' }, abas, trocaVista);

  let corpo;
  if (!r.arquivos.length) {
    const esc = T.bibEsc, g = esc.startsWith('gota:') && gs[esc.slice(5)];
    corpo = T.bib || T.bibBusca ? vazio('Nada com esse filtro.', T.bibBusca ? `Nenhum arquivo com "${T.bibBusca}" aqui.` : 'Tente outro tipo de arquivo ou volte para Tudo.')
      : esc === 'recentes' ? vazio('Nada novo nos últimos 7 dias.', 'Os arquivos que as gotas e os fluxos criarem esta semana aparecem aqui.')
      : esc ? vazio('Nenhum arquivo aqui ainda.', g ? `Quando a ${g.nome} criar um arquivo, ele aparece aqui.` : 'Os arquivos deste grupo aparecem aqui.', g ? g.forma || 'gota' : 'gota', g ? g.cor : 'azul')
      : vazio('Nenhum arquivo ainda.', 'Planilhas, PDFs, imagens e áudios que as gotas e os fluxos criarem aparecem aqui, junto com os arquivos que você mandou para elas.');
  } else {
    const quem = a => { const g = gs[a.gota]; return a.fluxo_nome ? 'Fluxo ' + a.fluxo_nome : g ? g.nome : a.origem; };
    const etiqueta = a => h('span', { class: 'tipo-arq', style: '--cor-tipo:' + corArq(a) }, rotuloExt(a));
    if (vista === 'lista') {
      corpo = h('table', { class: 'tabela bib-lista' }, h('tr', {}, h('th', {}, 'Nome'), h('th', {}, 'De onde'), h('th', { class: 'num' }, 'Tamanho'), h('th', {}, 'Data')),
        ...r.arquivos.map(a => h('tr', { class: 'clicavel', title: a.caminho, onclick: () => abrirArquivo(a) },
          h('td', {}, h('span', { class: 'bib-nome' }, etiqueta(a), h('span', { class: 'corta' }, a.nome))), h('td', { class: 'fraco' }, quem(a)),
          h('td', { class: 'num fraco' }, tamanho(a.tamanho)), h('td', { class: 'fraco sem-quebra' }, dataCurta(a.t)))));
    } else {
      // "masonry" com colunas de CSS: imagens na proporção delas, documentos como cartões baixos com a etiqueta de tipo
      corpo = h('div', { class: 'bib-grade' }, ...r.arquivos.map(a => {
        const img = a.tipo === 'imagem' && a.tamanho < 1500000;
        const mini = img ? h('div', { class: 'bib-mini' }, C.icone('imagem', 28)) : null;
        if (mini) carregarMiniatura(mini, a.caminho);
        return h('button', { class: 'bib-item' + (img ? ' com-mini' : ''), title: a.caminho, onclick: () => abrirArquivo(a) }, mini,
          h('div', { class: 'bib-cab' }, etiqueta(a), h('b', { class: 'corta' }, a.nome)),
          h('small', { class: 'fraco corta' }, quem(a) + ' · ' + dataCurta(a.t) + ' · ' + tamanho(a.tamanho)));
      }));
    }
  }
  return h('div', { class: 'tela-lado' }, h('div', { class: 'tela-lado-in' }, lado, h('div', { class: 'lado-corpo' }, topo, corpo)));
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

// Na web não existe o servidor "local" (a página fala com os servidores pela conta).
const naWeb = () => !C.servidores().some(s => s.id === 'local');
const EXT_TEXTO = /^(txt|md|markdown|csv|tsv|json|log|xml|ya?ml|ini|toml|py|js|ts|sh|css|html?|sql)$/i;

/** Clicar num arquivo: neste computador com tela abre no programa padrão; num servidor sem tela ou pela web, abre a
 *  janela com prévia (imagem, texto, PDF, áudio e vídeo) e "Baixar". */
async function abrirArquivo(a) {
  try {
    if (!naWeb()) {
      let r = null;
      try {
        if (T.serv === 'local') r = await C.api('/abrir', { caminho: a.caminho });
        else {
          C.aviso('Baixando do servidor…');
          const x = await C.apiOk('/servidores/arquivo', { servidor: T.serv, caminho: a.caminho });
          r = await C.api('/abrir', { caminho: x.caminho });
        }
      } catch (e) { r = { erro: e.message }; }
      if (!r || !r.erro) return;
      if (!/tela/i.test(r.erro)) return C.aviso(r.erro);   // sem tela (servidor numa VPS): segue para a prévia com Baixar
    }
    await janelaArquivo(a);
  } catch (e) { C.aviso(e.message); }
}

const bytesDe64 = b64 => { const s = atob(b64), u = new Uint8Array(s.length); for (let i = 0; i < s.length; i++) u[i] = s.charCodeAt(i); return u; };

async function janelaArquivo(a) {
  const previa = h('div', { class: 'arq-previa' }, h('p', { class: 'fraco pequeno', style: 'padding:10px 12px;margin:0' }, 'Carregando a prévia…'));
  const urls = [];
  let blob = null;
  // o conteúdo vem pelo /servidores/op; pela web (rede da conta) só arquivos pequenos, os grandes baixam trancados
  const pegar = async () => {
    if (blob) return blob;
    const r = await op('biblioteca_arquivo', { caminho: a.caminho });
    if (r.grande) return null;
    return (blob = new Blob([bytesDe64(r.dados)], { type: r.mime || 'application/octet-stream' }));
  };
  const urlDe = b => { const u = URL.createObjectURL(b); urls.push(u); return u; };
  const baixar = async () => {
    let b = await pegar();
    if (!b && naWeb()) return C.apiOk('/servidores/arquivo', { servidor: T.serv, caminho: a.caminho });   // a web baixa o blob trancado
    if (!b && T.serv !== 'local') {   // janela deste computador, arquivo grande de outro servidor: traz para cá primeiro
      const x = await C.apiOk('/servidores/arquivo', { servidor: T.serv, caminho: a.caminho });
      const r = await C.apiOk('/servidores/op', { servidor: 'local', op: 'biblioteca_arquivo', args: { caminho: x.caminho } });
      if (r.dados) b = new Blob([bytesDe64(r.dados)], { type: r.mime });
    }
    if (!b) throw new Error('Esse arquivo é grande demais para baixar por aqui (máximo 40 MB).');
    const l = h('a', { href: urlDe(b), download: a.nome });
    document.body.append(l); l.click(); l.remove();
  };
  // Renomear e Apagar (o servidor só aceita arquivos das pastas da Biblioteca: pasta Gota e Recebidos)
  const editar = h('div', { class: 'linha arq-renomear', style: 'display:none' });
  const renomear = () => {
    const ent = h('input', { value: a.nome, maxlength: 120, 'aria-label': 'Novo nome do arquivo' });
    const salvar = async () => {
      const r = await op('biblioteca_renomear', { caminho: a.caminho, nome: ent.value });
      fechar(); C.aviso(`Pronto: agora se chama "${r.nome}".`); C.recarregar();
    };
    ent.addEventListener('keydown', ev => { if (ev.key === 'Enter') { ev.preventDefault(); salvar().catch(e => C.aviso(e.message)); } });
    editar.replaceChildren(ent, botao('Salvar nome', salvar, 'principal'), botao('Cancelar', () => { editar.style.display = 'none'; }));
    editar.style.display = ''; ent.focus();
    const ponto = a.nome.lastIndexOf('.'); ent.setSelectionRange(0, ponto > 0 ? ponto : a.nome.length);   // seleciona o nome sem a extensão
  };
  const apagar = async () => {
    if (!confirm(`Apagar "${a.nome}" do servidor? Não dá para desfazer.`)) return;
    await op('biblioteca_apagar', { caminho: a.caminho });
    fechar(); C.aviso('Arquivo apagado.'); C.recarregar();
  };
  const fechar = dialogo(a.nome, [previa, h('p', { class: 'fraco pequeno' }, [tamanho(a.tamanho), dataCurta(a.t)].join(' · ')), editar],
    [botao('Baixar', baixar, 'principal'), botao('Renomear', renomear), botao('Apagar', apagar, 'link perigo-txt')]);
  const fundo = [...document.querySelectorAll('.fundo-modal')].pop();
  new MutationObserver((_, ob) => { if (!fundo.isConnected) { ob.disconnect(); setTimeout(() => urls.forEach(u => URL.revokeObjectURL(u)), 60000); } }).observe(document.body, { childList: true });
  const ext = (a.ext || '').toLowerCase(), cabe = a.tamanho <= (naWeb() ? 120000 : 15000000);
  const nada = txt => previa.replaceChildren(h('p', { class: 'fraco pequeno', style: 'padding:10px 12px;margin:0' }, txt));
  const tipoPrevia = a.tipo === 'imagem' ? 'imagem' : ext === 'pdf' ? 'pdf' : EXT_TEXTO.test(ext) ? 'texto' : ['audio', 'video'].includes(a.tipo) ? a.tipo : '';
  if (!tipoPrevia) return nada('Sem prévia para este tipo de arquivo. Use "Baixar".');
  if (!cabe) return nada('Arquivo grande demais para a prévia. Use "Baixar".');
  try {
    const b = await pegar();
    if (!b) return nada('Arquivo grande demais para a prévia. Use "Baixar".');
    if (tipoPrevia === 'texto') {
      const t = await b.slice(0, 200000).text();
      previa.replaceChildren(ext === 'md' && C.textoRico ? h('div', { style: 'padding:10px 12px' }, C.textoRico(t)) : h('pre', {}, t));
    } else if (tipoPrevia === 'imagem') previa.replaceChildren(h('img', { src: urlDe(b), alt: a.nome }));
    else if (tipoPrevia === 'pdf') previa.replaceChildren(h('iframe', { src: urlDe(new Blob([b], { type: 'application/pdf' })), title: a.nome }));
    else previa.replaceChildren(h(tipoPrevia, { src: urlDe(b), controls: true, style: 'display:block;width:100%' }));
  } catch (e) { nada(e.message); }
  return fechar;
}

// ---------- Fluxos: editor visual em grafo (nós ligados por setas), modelos com miniatura e histórico por nó ----------

const NOS = {
  gatilho: { nome: 'Gatilho', grupo: 'Entradas', ic: 'raio', desc: 'Quando o fluxo começa: num horário, num dia do mês, a cada X minutos ou quando você mandar.' },
  texto: { nome: 'Texto', grupo: 'Entradas', ic: 'texto', desc: 'Um texto fixo (tema, instruções, lista). {data} vira a data de hoje.' },
  gota: { nome: 'Gota', grupo: 'Etapas', ic: 'gotas', desc: 'Uma gota faz um pedido com o que chega pelas setas.' },
  web: { nome: 'Ler página', grupo: 'Etapas', ic: 'rede', desc: 'Lê o texto de uma página da internet.' },
  imagem: { nome: 'Criar imagem', grupo: 'Etapas', ic: 'imagem', desc: 'Cria uma imagem a partir da linha IMAGEM: (precisa da chave da OpenAI).' },
  esperar: { nome: 'Esperar', grupo: 'Etapas', ic: 'relogio', desc: 'Espera alguns minutos antes de seguir.' },
  condicao: { nome: 'Condição', grupo: 'Fluxo', ic: 'ramo', desc: 'Só segue se o texto tiver (ou não tiver) uma palavra; se não, para só este caminho.' },
  aprovacao: { nome: 'Aprovação', grupo: 'Fluxo', ic: 'aprovar', desc: 'Para e pede a sua aprovação (em qualquer aparelho). Negado: para só este caminho.' },
  avisar: { nome: 'Avisar no chat', grupo: 'Saídas', ic: 'sino', desc: 'Manda o resultado como mensagem da gota (com notificação).' },
  arquivo: { nome: 'Salvar arquivo', grupo: 'Saídas', ic: 'arquivo', desc: 'Guarda o texto num arquivo .md ou .txt na Biblioteca (pasta Gota › Fluxos).' },
};
const GRUPOS_NO = ['Entradas', 'Etapas', 'Fluxo', 'Saídas'];
const COR_NO = { gatilho: '#f5b544', texto: '#f5b544', gota: '#a78bfa', web: '#22d3ee', imagem: '#f472b6', esperar: '#94a3b8',
  condicao: '#fb923c', aprovacao: '#4ade80', avisar: '#60a5fa', arquivo: '#60a5fa' };
const LARG_NO = 280, PORTA_Y = 23, MAX_NOS = 40;
const URL_OK = /^https?:\/\/[^/\s]+\.[^/\s]+/;   // mesma regra do cérebro para o nó "Ler página"
const EST_EXEC = { rodando: ['relogio', 'Rodando', 'azul'], esperando: ['aprovar', 'Esperando aprovação', 'ambar'], ok: ['check', 'Concluído', 'verde'],
  erro: ['alerta', 'Erro', 'vermelho'], negado: ['fechar', 'Não aprovado', 'vermelho'], parado: ['parar', 'Parado', 'cinza'], 'sem-novidade': ['menos', 'Sem novidade', 'cinza'] };
const EST_PASSO = { ok: ['check', 'ok', 'verde'], erro: ['alerta', 'erro', 'vermelho'], pulado: ['seta', 'pulado', 'cinza'], esperando: ['aprovar', 'esperando', 'ambar'],
  rodando: ['relogio', 'rodando', 'azul'], parado: ['parar', 'parado', 'cinza'], negado: ['fechar', 'negado', 'vermelho'], parou: ['parar', 'parou aqui', 'cinza'] };
const SVGNS = 'http://www.w3.org/2000/svg';

function sv(tag, a = {}, ...filhos) {
  const e = document.createElementNS(SVGNS, tag);
  for (const [k, v] of Object.entries(a)) if (v != null) e.setAttribute(k, v);
  for (const f of filhos) if (f) e.append(f);
  return e;
}

function botaoIc(ic, txt, fn, cls = 'secundario') {
  const b = botao('', fn, cls + ' fx-bt');
  b.append(...[C.icone(ic, 15), txt ? h('span', { class: 'rot' }, txt) : null].filter(Boolean));
  if (txt) b.title = txt;
  return b;
}

function chip(est, tabela = EST_EXEC, extra = '') {
  const [ic, nome, cor] = tabela[est] || ['menos', est || '?', 'cinza'];
  return h('span', { class: 'fx-chip ' + cor }, C.icone(ic, 11), ' ' + nome + (extra ? ' · ' + extra : ''));
}

function duracao(a, b) {
  if (!a) return '';
  const s = Math.max(0, Math.round((b || Date.now() / 1000) - a));
  return s < 1 ? '<1 s' : s < 60 ? s + ' s' : s < 3600 ? Math.floor(s / 60) + ' min' + (s % 60 && s < 600 ? ' ' + (s % 60) + ' s' : '') : (s / 3600).toFixed(1).replace('.', ',') + ' h';
}

function descGatilho(g) {
  if (!g || g.tipo === 'manual') return 'Quando você mandar';
  if (g.tipo === 'mensal') return `Todo dia ${g.dia || 1} · ${g.hora}`;
  if (g.tipo === 'data') { const d = new Date(g.quando || ''); return isNaN(d) ? 'Uma vez' : `Uma vez · ${DIAS[(d.getDay() + 6) % 7]} ${d.toLocaleDateString('pt-BR', { day: '2-digit', month: '2-digit' })} ${g.hora || ''}`; }
  if (g.tipo === 'intervalo') return `A cada ${g.minutos >= 60 ? (g.minutos / 60).toLocaleString('pt-BR') + ' h' : g.minutos + ' min'}`;
  const d = g.dias || [];
  return `${g.hora} · ` + (d.length === 7 ? 'todo dia' : d.join() === '0,1,2,3,4' ? 'dias úteis' : d.map(x => DIAS[x]).join(', '));
}

// ícone do fluxo: "ic:nome:cor" (ícone de traço do app) ou, nos fluxos antigos, um emoji (mostrado como texto)
const ICONES_FLUXO = ['fluxos', 'raio', 'gotas', 'sol', 'relogio', 'calendario', 'sino', 'email', 'documento', 'pasta', 'planilha', 'nuvem',
  'imagem', 'rede', 'busca', 'ideia', 'brilho', 'dinheiro', 'etiqueta', 'pessoas', 'codigo', 'uso', 'loja', 'coracao'];
const CORES_FLUXO = { cinza: '#c9c9d3', violeta: '#a78bfa', azul: '#60a5fa', ciano: '#22d3ee', verde: '#4ade80', ambar: '#f5b544', laranja: '#fb923c', rosa: '#f472b6' };
const ICONE_MODELO = { 'resumo-manha': 'ic:sol:ambar', 'noticias-2-fontes': 'ic:documento:ciano', 'relatorio-semanal': 'ic:uso:verde', 'contas-mes': 'ic:dinheiro:ambar',
  'monitor-preco': 'ic:etiqueta:laranja', 'resumo-semana-arquivo': 'ic:pasta:azul', 'post-imagem': 'ic:imagem:rosa', branco: 'ic:fluxos:violeta' };
const ICONE_PADRAO = 'ic:fluxos:violeta';

function lerIcone(v) {
  if (!v || v === '🔀') v = ICONE_PADRAO;
  const m = /^ic:([a-z_]+)(?::([a-z]+))?$/.exec(v);
  if (!m) return null;
  return { ic: ICONES_FLUXO.includes(m[1]) ? m[1] : 'fluxos', cor: CORES_FLUXO[m[2]] ? m[2] : 'cinza' };   // nome cortado por um cérebro antigo: ícone padrão
}
function iconeFluxo(v, tam = 16) {
  const p = lerIcone(v);
  if (!p) return h('span', { class: 'fx-ic-fluxo txt' }, String(v));
  return h('span', { class: 'fx-ic-fluxo', style: '--fx-ic:' + CORES_FLUXO[p.cor] }, C.icone(p.ic, tam));
}

/** Escolher o ícone do fluxo: grade de ícones de traço + algumas cores (popover; folha de baixo na tela estreita). */
function escolherIcone(ancora, atual, aoEscolher) {
  const velho = document.querySelector('.fx-pop-ic');
  if (velho) { velho.remove(); return; }
  let sel = lerIcone(atual) || lerIcone(ICONE_PADRAO);
  const pop = h('div', { class: 'fx-pop-ic', role: 'dialog', 'aria-label': 'Ícone do fluxo' });
  const fechar = () => { pop.remove(); removeEventListener('pointerdown', fora, true); removeEventListener('keydown', esc, true); };
  const fora = ev => { if (!pop.contains(ev.target) && !ancora.contains(ev.target)) fechar(); };
  const esc = ev => { if (ev.key === 'Escape') { ev.stopPropagation(); fechar(); } };
  const aplicar = () => { aoEscolher(`ic:${sel.ic}:${sel.cor}`); desenhar(); };
  const desenhar = () => pop.replaceChildren(
    h('div', { class: 'fx-pop-tit' }, 'Ícone do fluxo'),
    h('div', { class: 'fx-pop-grade', style: '--fx-ic:' + CORES_FLUXO[sel.cor] }, ...ICONES_FLUXO.map(ic => h('button', {
      class: 'fx-pop-ic-bt' + (ic === sel.ic ? ' sel' : ''), title: ic, 'aria-label': ic, onclick: () => { sel = { ic, cor: sel.cor }; aplicar(); } }, C.icone(ic, 18)))),
    h('div', { class: 'fx-pop-cores' }, ...Object.entries(CORES_FLUXO).map(([nome, cor]) => h('button', {
      class: 'fx-pop-cor' + (nome === sel.cor ? ' sel' : ''), title: nome, 'aria-label': 'Cor ' + nome, style: 'background:' + cor,
      onclick: () => { sel = { ic: sel.ic, cor: nome }; aplicar(); } }))));
  desenhar();
  document.body.append(pop);
  const r = ancora.getBoundingClientRect();
  if (innerWidth >= 600) {
    pop.style.left = Math.max(8, Math.min(r.left, innerWidth - pop.offsetWidth - 8)) + 'px';
    pop.style.top = Math.min(r.bottom + 6, innerHeight - pop.offsetHeight - 8) + 'px';
  }
  setTimeout(() => { addEventListener('pointerdown', fora, true); addEventListener('keydown', esc, true); }, 0);
}

/** Nós e setas do fluxo (os antigos, só com etapas, viram uma corrente). */
function grafo(f) {
  if (f.nos && f.nos.length) return { nos: f.nos, arestas: f.arestas || [] };
  const nos = [{ id: 'gatilho', tipo: 'gatilho', x: 0, y: 0 }], arestas = [];
  (f.etapas || []).forEach((e, i) => { nos.push(Object.assign({}, e, { id: 'n' + (i + 1), x: (i + 1) * 340, y: 0 })); arestas.push({ de: nos[i].id, para: nos[i + 1].id }); });
  return { nos, arestas };
}

function curva(x1, y1, x2, y2) {
  const dx = Math.max(40, Math.abs(x2 - x1) * 0.5);
  return `M${x1} ${y1} C${x1 + dx} ${y1}, ${x2 - dx} ${y2}, ${x2} ${y2}`;
}

/** Miniatura do grafo (galeria de modelos e lista de fluxos): retângulos coloridos por tipo ligados por curvas. */
function miniGrafo(f) {
  const { nos, arestas } = grafo(f);
  const box = h('div', { class: 'fx-mini' });
  if (!nos.length) return box;
  const W = 280, H = 120, NH = 100;
  const x1 = Math.min(...nos.map(n => n.x)), y1 = Math.min(...nos.map(n => n.y));
  const bw = Math.max(...nos.map(n => n.x)) + LARG_NO - x1, bh = Math.max(...nos.map(n => n.y)) + NH - y1;
  const s = Math.min((W - 36) / bw, (H - 30) / bh, 0.2);
  const ox = (W - bw * s) / 2 - x1 * s, oy = (H - bh * s) / 2 - y1 * s;
  const P = n => [ox + n.x * s, oy + n.y * s];
  const por = Object.fromEntries(nos.map(n => [n.id, n]));
  const svg = sv('svg', { viewBox: `0 0 ${W} ${H}`, preserveAspectRatio: 'xMidYMid meet', 'aria-hidden': 'true' });
  for (const a of arestas) {
    const A = por[a.de], B = por[a.para];
    if (!A || !B) continue;
    const [ax, ay] = P(A), [bx, by] = P(B);
    svg.append(sv('path', { d: curva(ax + LARG_NO * s, ay + NH * s / 2, bx, by + NH * s / 2), class: 'fx-mini-seta' }));
  }
  for (const n of nos) {
    const [x, y] = P(n), cor = COR_NO[n.tipo] || '#888';
    svg.append(sv('rect', { x, y, width: LARG_NO * s, height: NH * s, rx: 5, fill: cor, 'fill-opacity': 0.2, stroke: cor, 'stroke-opacity': 0.85, 'stroke-width': 1.2 }),
      sv('rect', { x: x + 5, y: y + 5, width: Math.min(22, LARG_NO * s * 0.4), height: 3, rx: 1.5, fill: cor, 'fill-opacity': 0.9 }));
  }
  box.append(svg);
  return box;
}

async function telaFluxos() {
  if (T.editor) return editorFluxo();
  acoes(seletorServidor(), h('button', { class: 'principal', onclick: escolherModelo }, '＋ Novo fluxo'));
  const r = await op('fluxos');
  T.modelos = r.modelos;
  const nos = [h('p', { class: 'fraco pequeno' }, 'Fluxos são rotinas montadas como um desenho: nós ligados por setas. Uma gota faz, outra revisa, você aprova e a gota avisa. Rodam sozinhos no horário ou quando você mandar.')];
  if (!r.fluxos.length) nos.push(h('div', { class: 'secao' }, h('h3', {}, 'Comece com um modelo'), gradeModelos(r.modelos)));
  else {
    const grade = h('div', { class: 'grade fx-grade' });
    for (const f of r.fluxos) {
      const rodando = r.rodando.includes(f.id);
      const ult = r.execucoes.find(x => x.fluxo === f.id);
      const abrir = () => abrirEditor(f);
      grade.append(h('div', { class: 'fx-cartao' + (f.ativo ? '' : ' desligado') },
        h('button', { class: 'fx-cartao-mini', title: 'Abrir no editor', onclick: abrir }, miniGrafo(f)),
        h('div', { class: 'fx-cartao-txt' },
          h('div', { class: 'linha-topo' }, h('span', { class: 'fluxo-ic' }, iconeFluxo(f.icone, 17)), h('h4', {}, f.nome)),
          h('p', { class: 'pequeno fraco' }, descGatilho(f.gatilho) + (f.ativo ? '' : ' · desligado') + (k => k === 1 ? ' · 1 nó' : ` · ${k} nós`)(grafo(f).nos.length - 1)),
          ult ? h('p', { class: 'pequeno fx-ult' }, chip(ult.estado), h('span', { class: 'fraco' }, ' ' + dataCurta(ult.inicio))) : h('p', { class: 'pequeno fraco' }, 'Ainda não rodou.'),
          h('div', { class: 'linha fx-cartao-bts' },
            rodando ? botao('Parar', async () => { await op('fluxo_parar', { id: f.id }); C.aviso('Parando…'); setTimeout(C.recarregar, 800); }, 'perigo')
              : botao('▶ Rodar', async () => { await op('fluxo_rodar', { id: f.id }); C.aviso('Fluxo iniciado.'); setTimeout(C.recarregar, 800); }, 'principal'),
            botao('Editar', abrir),
            botao(f.ativo ? 'Desligar' : 'Ligar', async () => {
              const x = await op('fluxo_salvar', { fluxo: Object.assign({}, f, { ativo: !f.ativo }) });
              const falta = (x.falta || []).map(y => y.texto);
              if (falta.length) C.aviso(`Não deu para ligar: falta ${falta.length < 2 ? falta[0] : falta.slice(0, -1).join(', ') + ' e ' + falta[falta.length - 1]}. Abra o fluxo e complete.`);
              C.recarregar();
            }, 'link'),
            botao('Apagar', async () => { if (!confirm(`Apagar o fluxo "${f.nome}"?`)) return; await op('fluxo_apagar', { id: f.id }); C.recarregar(); }, 'link perigo-txt')))));
    }
    nos.push(grade);
  }
  if (r.execucoes.length) {
    const porId = Object.fromEntries(r.fluxos.map(f => [f.id, f]));
    nos.push(h('div', { class: 'secao' }, h('h3', {}, 'Execuções recentes'), ...r.execucoes.slice(0, 12).map((x, i) => execDetalhe(x, porId[x.fluxo], i === 0 && ['rodando', 'esperando'].includes(x.estado)))));
  }
  if ((r.rotinas || []).length) {
    nos.push(h('div', { class: 'secao' }, h('h3', {}, 'Rotinas antigas'), h('p', { class: 'fraco pequeno' }, 'Rotinas criadas pelo chat ("todo dia às 8…"). Transforme em fluxo para editar as etapas.'),
      ...r.rotinas.map(l => h('div', { class: 'cartao linha-entre', style: 'margin-top:8px' }, h('span', {}, C.icone('relogio', 14), ' ', h('b', {}, l.texto), h('small', { class: 'fraco' }, ' · ' + l.descricao)),
        botao('Transformar em fluxo', async () => { await op('rotina_para_fluxo', { id: l.id }); C.aviso('Pronto: agora é um fluxo.'); C.recarregar(); })))));
  }
  return nos;
}

/** Nome de cada passo de uma execução (pelo nó do fluxo; execuções antigas não têm o id do nó). */
function nomePasso(p, i, f) {
  const n = f && grafo(f).nos.find(x => x.id === (p.no || 'n' + (i + 1)));
  const base = (NOS[p.tipo] || { nome: p.tipo }).nome;
  if (n && n.tipo === 'web' && n.url) return base + ': ' + n.url.replace(/^https?:\/\/(www\.)?/, '').split('/')[0];
  if (n && n.titulo) return base + ': ' + n.titulo;
  return base;
}

function execDetalhe(x, f, aberto) {
  return h('details', { class: 'fx-exec', open: aberto },
    h('summary', {}, chip(x.estado), h('span', { class: 'fx-exec-nome' }, iconeFluxo(x.icone, 14), ' ' + x.nome),
      h('span', { class: 'fraco pequeno' }, dataCurta(x.inicio) + (x.fim ? ' · ' + duracao(x.inicio, x.fim) : '') + (x.motivo === 'horario' ? ' · no horário' : x.motivo === 'manual' ? ' · manual' : ''))),
    h('div', { class: 'fx-exec-passos' }, ...x.etapas.map((p, i) => h('div', { class: 'fx-passo' },
      h('span', { class: 'fx-passo-ic fx-t-' + p.tipo }, C.icone((NOS[p.tipo] || NOS.gota).ic, 13)),
      h('div', { class: 'fx-passo-txt' },
        h('div', { class: 'fx-passo-linha' }, h('b', {}, nomePasso(p, i, f)), chip(p.estado, EST_PASSO), p.inicio && p.fim ? h('small', { class: 'fraco' }, duracao(p.inicio, p.fim)) : null),
        p.saida ? h('div', { class: 'fraco pequeno pre' }, p.saida) : null)))));
}

function abrirEditor(f) {
  const c = JSON.parse(JSON.stringify(f));
  Object.assign(c, JSON.parse(JSON.stringify(grafo(c))));
  T.editor = { f: c, sel: null, vista: null, hist: false, exec: null, execs: [], rodando: false, sujo: false, novo: !c.id };
  C.recarregar();
}

function gradeModelos(modelos, aoEscolher) {
  const g0 = (gotasDoServ().find(g => g.id === 'gota') || gotasDoServ()[0] || { id: 'gota' }).id;
  return h('div', { class: 'grade fx-galeria' }, ...modelos.map(m => {
    const branco = m.modelo === 'branco';
    return h('button', { class: 'fx-modelo' + (branco ? ' branco' : ''), onclick: () => {
      if (aoEscolher) aoEscolher();
      abrirEditor({ nome: branco ? 'Novo fluxo' : m.nome, icone: ICONE_MODELO[m.modelo] || m.icone, gatilho: m.gatilho, nos: m.nos, arestas: m.arestas, ativo: m.ativo !== false, modelo: m.modelo, gota: g0 });
    } }, branco ? h('div', { class: 'fx-mini fx-mini-branco' }, h('span', {}, '＋')) : miniGrafo(m),
    h('h4', {}, iconeFluxo(ICONE_MODELO[m.modelo] || m.icone, 15), ' ' + m.nome), h('p', { class: 'fraco pequeno' }, m.descricao));
  }));
}

function escolherModelo() {
  const fechar = dialogo('Novo fluxo: escolha um modelo', [gradeModelos(T.modelos || [], () => fechar())]);
  const m = [...document.querySelectorAll('.fundo-modal .modal')].pop();
  if (m) m.classList.add('fx-modal-largo');
}

// F5 ou fechar a janela com mudanças não salvas no editor de fluxos: o navegador pergunta antes de perder tudo
addEventListener('beforeunload', ev => { if (T.editor && T.editor.sujo) { ev.preventDefault(); ev.returnValue = ''; } });

/** Editor visual: canvas com grade de pontos, nós arrastáveis, setas entre as portas, zoom e histórico por nó. */
async function editorFluxo() {
  const E = T.editor, f = E.f;
  if (!f.nos.some(n => n.id === 'gatilho')) f.nos.unshift({ id: 'gatilho', tipo: 'gatilho', x: -340, y: 0 });
  f.gatilho = f.gatilho || { tipo: 'manual' };
  const gs = gotasDoServ();
  const no = id => f.nos.find(n => n.id === id);

  // ----- desfazer/refazer: fotos do grafo (nós, posições, setas, campos e gatilho); digitação e arrastos viram um passo só -----
  const foto = () => JSON.stringify({ nos: f.nos, arestas: f.arestas, gatilho: f.gatilho, gota: f.gota });
  E.desf = E.desf || []; E.ref = E.ref || [];
  if (E.foto == null) E.foto = foto();
  let tReg = 0;
  function registrar() {
    clearTimeout(tReg); tReg = 0;
    const s = foto();
    if (s !== E.foto) { E.desf.push(E.foto); if (E.desf.length > 100) E.desf.shift(); E.ref = []; E.foto = s; }
    botoesHist();
  }
  /** Algo mudou no fluxo: agora = vira um passo do desfazer já; senão, espera a digitação parar. */
  const mudou = agora => { E.sujo = true; clearTimeout(tReg); if (agora) registrar(); else { tReg = setTimeout(registrar, 500); botoesHist(true); } };
  function voltarPara(de, para) {
    registrar();
    if (!de.length) return;
    para.push(E.foto);
    E.foto = de.pop();
    const o = JSON.parse(E.foto);
    f.nos = o.nos; f.arestas = o.arestas; f.gatilho = o.gatilho; f.gota = o.gota;
    E.sujo = true;
    E.sel = { nos: new Set([...E.sel.nos].filter(id => no(id))), aresta: null };
    montarTudo(); botoesHist();
  }
  const desfazer = () => voltarPara(E.desf, E.ref), refazer = () => voltarPara(E.ref, E.desf);
  if (!(E.sel && E.sel.nos)) E.sel = { nos: new Set(), aresta: null };
  E.banda = false; E.cursor = null;

  async function lerExecs() {
    if (!f.id) return;
    try {
      const r = await op('fluxos');
      E.execs = r.execucoes.filter(x => x.fluxo === f.id);
      E.rodando = r.rodando.includes(f.id);
      if (E.esperaNovo) { const x = E.execs.find(x => x.inicio >= E.esperaNovo); if (x) { E.exec = x.id; E.esperaNovo = 0; } }
    } catch (e) { /* sem rede: tenta de novo depois */ }
  }
  await lerExecs();

  // ----- topo: nome, ícone, ligado, histórico, executar, salvar, cancelar -----
  const btExec = h('span', { class: 'fx-lugar-exec' });
  const desenharBtExec = () => btExec.replaceChildren(E.rodando
    ? botaoIc('parar', 'Parar', async () => { await op('fluxo_parar', { id: f.id }); C.aviso('Parando…'); setTimeout(async () => { await lerExecs(); desenharExec(); }, 900); }, 'perigo')
    : botaoIc('play', 'Executar fluxo', executar, 'principal'));
  desenharBtExec();
  const btIcone = h('button', { class: 'fx-icone', title: 'Ícone do fluxo', 'aria-label': 'Escolher o ícone do fluxo',
    onclick: ev => { ev.stopPropagation(); escolherIcone(btIcone, f.icone, v => { f.icone = v; btIcone.replaceChildren(iconeFluxo(v, 18)); E.sujo = true; }); } }, iconeFluxo(f.icone, 18));
  const chkLigado = h('input', { type: 'checkbox', checked: f.ativo !== false, onchange: ev => { f.ativo = ev.target.checked; mudou(); } });
  acoes(btIcone,
    h('input', { class: 'fx-nome', value: f.nome || '', maxlength: 60, placeholder: 'Nome do fluxo', oninput: ev => { f.nome = ev.target.value; mudou(); } }),
    h('label', { class: 'fx-ligado', title: 'Ligado: roda sozinho conforme o gatilho' }, chkLigado, h('i'), h('span', {}, 'Ligado')),
    botaoIc('historico', 'Histórico', () => { E.hist = !E.hist; hist.hidden = !E.hist; desenharExec(); if (E.hist) naoCobrir(); }),
    btExec,
    botao('Salvar', async () => {
      const r = await salvar();
      if (r.falta.some(x => x.no)) return;   // fica no editor com o campo marcado
      T.editor = null; if (!r.falta.length) C.aviso('Fluxo salvo.'); C.recarregar();
    }, 'principal fx-salvar'),
    botao('Cancelar', cancelar, 'link fx-cancelar'));

  const juntar = l => l.length < 2 ? (l[0] || '') : l.slice(0, -1).join(', ') + ' e ' + l[l.length - 1];
  /** Campos que faltam e a tela sabe conferir sozinha (endereço da página). */
  const faltaLocal = () => f.nos.filter(n => n.tipo === 'web' && !URL_OK.test(String(n.url || '').trim()))
    .map(n => ({ no: n.id, campo: 'url', texto: 'o endereço da página no nó "Ler página"' }));
  function marcarFalta(l) {
    for (const x of l) {
      const c = x.no && cartoes.get(x.no), e = c && c.querySelector(`[data-campo="${x.campo}"]`);
      if (e) { e.classList.add('fx-falta'); e.setAttribute('aria-invalid', 'true'); }
    }
    const pri = l.find(x => x.no && no(x.no));
    if (pri) { visivel(no(pri.no)); const c = cartoes.get(pri.no), e = c && c.querySelector(`[data-campo="${pri.campo}"]`); if (e) e.focus({ preventScroll: true }); }
  }

  async function salvar(rodando) {
    if (!String(f.nome || '').trim()) throw new Error('Dê um nome ao fluxo.');
    const r = await op('fluxo_salvar', { fluxo: f });
    Object.assign(f, r.fluxo);
    chkLigado.checked = f.ativo !== false;
    E.sujo = false;
    clearTimeout(tReg); tReg = 0; E.foto = foto();
    montarTudo();
    const falta = r.falta || [], locais = faltaLocal();
    const todas = falta.concat(locais.filter(x => !falta.some(y => y.no === x.no && y.campo === x.campo)));
    if (todas.length && !rodando) {
      marcarFalta(todas);
      C.aviso(falta.length ? `Fluxo salvo, mas desligado até completar: falta ${juntar(falta.map(x => x.texto))}.`
        : `Fluxo salvo. Para ele funcionar, falta ${juntar(locais.map(x => x.texto))}.`);
    }
    return { fluxo: r.fluxo, falta: todas };
  }

  function sair() { T.editor = null; C.recarregar(); }
  async function cancelar() {
    if (E.sujo && !confirm('Sair sem salvar as mudanças?')) return;
    if (!(E.novo && f.id)) return sair();
    // fluxo novo que foi salvo só porque você clicou em Executar: manter ou apagar
    const fechar = dialogo('Manter este fluxo?', [h('p', {}, `O fluxo "${f.nome}" foi salvo quando você clicou em Executar fluxo` + (f.ativo !== false ? ' e está ligado.' : '.') + ' Quer manter ou apagar?')], [
      botao('Apagar o fluxo', async () => {
        if (E.rodando) await op('fluxo_parar', { id: f.id }).catch(() => {});
        await op('fluxo_apagar', { id: f.id }); fechar(); C.aviso('Fluxo apagado.'); sair();
      }, 'perigo'),
      botao('Manter', () => { fechar(); sair(); }, 'principal')]);
  }

  async function executar() {
    const locais = faltaLocal();
    if (locais.length) { marcarFalta(locais); throw new Error(`Antes de executar, preencha ${juntar(locais.map(x => x.texto))}.`); }
    await salvar(true);
    await op('fluxo_rodar', { id: f.id });
    E.esperaNovo = Date.now() / 1000 - 3; E.rodando = true; E.hist = true; hist.hidden = false;
    desenharBtExec();
    C.aviso('Fluxo iniciado.');
    naoCobrir();
    await lerExecs(); desenharExec();
  }

  // ----- canvas -----
  const raiz = h('div', { class: 'fx-editor' });
  const palco = h('div', { class: 'fx-palco' });
  const camada = h('div', { class: 'fx-camada' });
  const gSetas = sv('g');
  const svg = sv('svg', { class: 'fx-setas' }, gSetas);
  const xAresta = h('button', { class: 'fx-x-aresta', title: 'Tirar esta ligação (Delete)', hidden: true, onclick: ev => { ev.stopPropagation(); if (E.sel.aresta != null) tirarAresta(E.sel.aresta); } }, C.icone('fechar', 11));
  const dica = h('div', { class: 'fx-dica', hidden: true }, (matchMedia('(pointer: coarse)').matches ? 'Toque' : 'Clique') + ' em “Adicionar nó” ou arraste da bolinha à direita do Gatilho até outro nó para ligar.');
  camada.append(svg, xAresta);
  palco.append(camada, dica);
  const cartoes = new Map();
  const pct = h('button', { class: 'fx-pct', title: 'Voltar para 100%', onclick: () => zoomEm(null, null, 1) }, '100%');
  const menu = h('div', { class: 'fx-menu', hidden: true });
  const ctxMenu = h('div', { class: 'fx-ctx', hidden: true, role: 'menu' });   // menu do botão direito / toque longo
  const btAdd = h('button', { class: 'fx-add', title: 'Adicionar nó', onclick: ev => { ev.stopPropagation(); E.posAdd = null; menu.hidden ? abrirMenu() : (menu.hidden = true); } }, C.icone('mais', 15), h('span', {}, 'Adicionar nó'));
  const icBt = (ic, tit, fn, cls = '') => h('button', { class: 'fx-ic-bt ' + cls, title: tit, 'aria-label': tit, onclick: fn }, C.icone(ic, 16));
  const btDesf = icBt('desfazer', 'Desfazer (Ctrl+Z)', () => desfazer()), btRef = icBt('refazer', 'Refazer (Ctrl+Shift+Z)', () => refazer());
  const btSel = icBt('selecao', 'Selecionar vários: arraste no canvas para marcar, toque nos nós para somar (ou Shift + arrastar)', () => ferramenta(!E.ferramenta), 'fx-bt-sel');
  const barra = h('div', { class: 'fx-barra' }, btDesf, btRef, btSel, h('span', { class: 'fx-sep' }),
    icBt('menos', 'Diminuir (Ctrl + rolar)', () => zoomEm(null, null, E.vista.z / 1.2), 'fx-zoom'), pct,
    icBt('mais', 'Aumentar (Ctrl + rolar)', () => zoomEm(null, null, E.vista.z * 1.2), 'fx-zoom'),
    icBt('ajustar', 'Ajustar à tela', () => ajustar()), h('span', { class: 'fx-sep' }), btAdd);
  const hist = h('aside', { class: 'fx-hist', hidden: !E.hist });
  const vendo = h('div', { class: 'fx-vendo', hidden: true });   // execução mostrada no canvas (com o histórico fechado)
  const avisoSel = h('div', { class: 'fx-avisosel', hidden: true });
  raiz.append(palco, vendo, avisoSel, barra, menu, ctxMenu, hist);
  function botoesHist(pendente) { btDesf.disabled = !E.desf.length && !pendente && !tReg; btRef.disabled = !E.ref.length; }
  function ferramenta(on) {
    E.ferramenta = !!on;
    btSel.classList.toggle('ativo', E.ferramenta); btSel.setAttribute('aria-pressed', String(E.ferramenta));
    raiz.classList.toggle('modo-sel', E.ferramenta);
    mostrarAvisoSel();
  }
  function mostrarAvisoSel() {
    const n = E.sel.nos.size;
    avisoSel.hidden = !E.ferramenta && n < 2;
    if (avisoSel.hidden) return;
    avisoSel.replaceChildren(h('span', {}, n ? (n === 1 ? '1 selecionado' : `${n} selecionados`) : 'Arraste para marcar nós'),
      n ? h('button', { class: 'fx-ic-bt', title: 'Apagar seleção', 'aria-label': 'Apagar seleção', onclick: () => tirarNos(selNos()) }, C.icone('lixo', 14)) : '',
      n ? h('button', { class: 'fx-ic-bt', title: 'Duplicar seleção', 'aria-label': 'Duplicar seleção', onclick: () => duplicar(selNos()) }, C.icone('copiar', 14)) : '',   // replaceChildren(null) escreve "null"
      h('button', { class: 'fx-ic-bt', title: 'Sair da seleção (Esc)', 'aria-label': 'Sair da seleção', onclick: () => { selecionar(); ferramenta(false); } }, C.icone('fechar', 13)));
  }
  // tela estreita (celular): painéis viram folhas de baixo e a barra fica compacta
  if (window.ResizeObserver) new ResizeObserver(() => raiz.classList.toggle('estreito', raiz.clientWidth > 0 && raiz.clientWidth < 600)).observe(raiz);

  function aplicarVista() {
    const v = E.vista;
    camada.style.transform = `translate(${v.x}px, ${v.y}px) scale(${v.z})`;
    palco.style.backgroundSize = `${20 * v.z}px ${20 * v.z}px`;
    palco.style.backgroundPosition = `${v.x}px ${v.y}px`;
    pct.textContent = Math.round(v.z * 100) + '%';
  }
  const limZ = z => Math.min(2, Math.max(0.25, z));
  function zoomEm(cx, cy, z) {
    const r = palco.getBoundingClientRect(), v = E.vista;
    if (cx == null) { cx = r.left + r.width / 2; cy = r.top + r.height / 2; }
    z = limZ(z);
    const wx = (cx - r.left - v.x) / v.z, wy = (cy - r.top - v.y) / v.z;
    E.vista = { z, x: cx - r.left - wx * z, y: cy - r.top - wy * z };
    aplicarVista();
  }
  /** Largura do canvas que fica à mostra (o painel Histórico, aberto ao lado, cobre a direita). */
  const largLivre = () => palco.clientWidth - (E.hist && !hist.hidden && !raiz.classList.contains('estreito') ? (hist.offsetWidth || 310) + 20 : 0);
  const caixaNos = () => {
    let x1 = Infinity, y1 = Infinity, x2 = -Infinity, y2 = -Infinity;
    for (const n of f.nos) {
      const c = cartoes.get(n.id), hh = (c && c.offsetHeight) || 140;
      x1 = Math.min(x1, n.x); y1 = Math.min(y1, n.y); x2 = Math.max(x2, n.x + LARG_NO); y2 = Math.max(y2, n.y + hh);
    }
    return { x1, y1, x2, y2 };
  };
  const Z_LEGIVEL = 0.75;   // abaixo disso o texto dos nós fica pequeno demais para ler
  function ajustar() {
    const W = largLivre(), H = palco.clientHeight - 64;
    if (W <= 0 || H <= 0) return;
    const { x1, y1, x2, y2 } = caixaNos();
    // cabe tudo se der; senão fica legível (mínimo 75%) e começa pelo gatilho, à esquerda
    const caber = Math.min(1, (W - 80) / (x2 - x1), (H - 60) / (y2 - y1));
    const z = Math.max(Z_LEGIVEL, caber);
    const x = (x2 - x1) * z <= W - 80 ? (W - (x2 - x1) * z) / 2 - x1 * z : 40 - x1 * z;
    const y = (y2 - y1) * z <= H - 60 ? (H - (y2 - y1) * z) / 2 - y1 * z + 8 : 30 - y1 * z;
    E.vista = { z, x, y };
    aplicarVista();
  }
  /** O Histórico abriu: se ele cobre algum nó, reajusta a vista para a parte que sobra. */
  function naoCobrir() {
    if (!E.vista || raiz.classList.contains('estreito')) return;
    const { x2 } = caixaNos();
    if (x2 * E.vista.z + E.vista.x > largLivre() - 10) ajustar();
  }
  const mundo = ev => { const r = palco.getBoundingClientRect(); return { x: (ev.clientX - r.left - E.vista.x) / E.vista.z, y: (ev.clientY - r.top - E.vista.y) / E.vista.z }; };

  /** Arrastar com o ponteiro (mouse, caneta ou dedo); chama aoMover(dx, dy) em pixels de tela. */
  function arrastar(ev, aoMover, aoSoltar) {
    const x0 = ev.clientX, y0 = ev.clientY;
    let moveu = false;
    const mv = e => { if (e.pointerId !== ev.pointerId) return; const dx = e.clientX - x0, dy = e.clientY - y0; if (!moveu && Math.hypot(dx, dy) < 3) return; moveu = true; aoMover(dx, dy, e); };
    const fim = e => {
      if (e.pointerId !== ev.pointerId) return;
      removeEventListener('pointermove', mv); removeEventListener('pointerup', fim); removeEventListener('pointercancel', fim);
      if (aoSoltar) aoSoltar(moveu, e);
    };
    addEventListener('pointermove', mv); addEventListener('pointerup', fim); addEventListener('pointercancel', fim);
  }

  // ----- seleção (vários nós), remoção, copiar/colar -----
  const selNos = () => [...E.sel.nos].filter(id => no(id));
  function marcar() { for (const [id, c] of cartoes) c.classList.toggle('sel', E.sel.nos.has(id)); mostrarAvisoSel(); }
  function selecionar(ids = [], aresta = null) { E.sel = { nos: new Set(ids), aresta }; marcar(); desenharSetas(); }
  function alternar(id) { const s = new Set(E.sel.nos); if (s.has(id)) s.delete(id); else s.add(id); selecionar([...s]); }
  function tirarNos(ids) {
    ids = ids.filter(id => id !== 'gatilho' && no(id));
    if (!ids.length) return;
    const fora = new Set(ids);
    f.nos = f.nos.filter(n => !fora.has(n.id));
    f.arestas = f.arestas.filter(a => !fora.has(a.de) && !fora.has(a.para));
    for (const id of ids) { const c = cartoes.get(id); if (c) c.remove(); cartoes.delete(id); }
    mudou(true); selecionar(); mostrarDica();
  }
  const tirarNo = id => tirarNos([id]);
  function tirarAresta(i) { f.arestas.splice(i, 1); mudou(true); selecionar(); }
  function desligar(ids) {
    const s = new Set(ids), antes = f.arestas.length;
    f.arestas = f.arestas.filter(a => !s.has(a.de) && !s.has(a.para));
    if (f.arestas.length !== antes) { mudou(true); desenharSetas(); }
  }
  const CLIPE = 'gota-fluxos-clipe';   // área de transferência dos nós (vale entre fluxos e entre janelas)
  function dadosDe(ids) {
    const s = new Set(ids.filter(id => id !== 'gatilho'));
    return { nos: f.nos.filter(n => s.has(n.id)), arestas: f.arestas.filter(a => s.has(a.de) && s.has(a.para)) };
  }
  function copiar(ids) {
    const d = dadosDe(ids);
    if (!d.nos.length) { C.aviso('Selecione um ou mais nós para copiar (o Gatilho fica).'); return false; }
    try { localStorage.setItem(CLIPE, JSON.stringify(d)); } catch (e) { /* sem armazenamento: não copia */ }
    E.colagens = 0;
    C.aviso(d.nos.length === 1 ? 'Nó copiado.' : `${d.nos.length} nós copiados.`);
    return true;
  }
  function lerClipe() { try { const d = JSON.parse(localStorage.getItem(CLIPE) || 'null'); return d && Array.isArray(d.nos) && d.nos.length ? d : null; } catch (e) { return null; } }
  /** Cola nós (com as setas entre eles), com ids novos; em pos (canto de cima à esquerda) ou um pouco ao lado do original. */
  function colar(d, pos) {
    d = d || lerClipe();
    if (!d) return C.aviso('Nada copiado ainda: selecione nós e use Copiar (Ctrl+C).');
    const nos = d.nos.filter(n => n && NOS[n.tipo] && n.tipo !== 'gatilho');
    if (!nos.length) return;
    if (f.nos.length + nos.length > MAX_NOS) return C.aviso(`No máximo ${MAX_NOS} nós por fluxo.`);
    const x1 = Math.min(...nos.map(n => +n.x || 0)), y1 = Math.min(...nos.map(n => +n.y || 0));
    let dx, dy;
    if (pos) { dx = pos.x - x1; dy = pos.y - y1; } else { E.colagens = (E.colagens || 0) + 1; dx = dy = 40 * E.colagens; }
    const mapa = {};
    const novos = nos.map(n => {
      let id;
      do id = 'n' + Math.random().toString(36).slice(2, 7); while (no(id) || Object.values(mapa).includes(id));
      mapa[n.id] = id;
      return Object.assign(JSON.parse(JSON.stringify(n)), { id, x: Math.round(((+n.x || 0) + dx) / 10) * 10, y: Math.round(((+n.y || 0) + dy) / 10) * 10 });
    });
    f.nos.push(...novos);
    for (const a of d.arestas || []) if (mapa[a.de] && mapa[a.para] && f.arestas.length < 80) f.arestas.push({ de: mapa[a.de], para: mapa[a.para] });
    for (const n of novos) { const c = cartao(n); cartoes.set(n.id, c); camada.append(c); }
    mudou(true); mostrarDica();
    E.sel = { nos: new Set(novos.map(n => n.id)), aresta: null };
    marcar(); desenharExec();
    requestAnimationFrame(() => visivel(novos[0]));
  }
  function duplicar(ids) {
    const d = dadosDe(ids);
    if (!d.nos.length) return C.aviso('O Gatilho não se duplica: selecione outros nós.');
    colar(d, { x: Math.min(...d.nos.map(n => n.x)) + 40, y: Math.min(...d.nos.map(n => n.y)) + 40 });
  }
  const alcanca = (de, ate) => { const vis = new Set(), p = [de]; while (p.length) { const x = p.pop(); if (x === ate) return true; if (vis.has(x)) continue; vis.add(x); for (const a of f.arestas) if (a.de === x) p.push(a.para); } return false; };
  const podeLigar = (de, para) => para !== 'gatilho' && de !== para && !f.arestas.some(a => a.de === de && a.para === para) && !alcanca(para, de);
  function ligar(de, para) {
    if (para === 'gatilho') return C.aviso('O Gatilho é o começo: ele não recebe setas.');
    if (f.arestas.some(a => a.de === de && a.para === para)) return;
    if (alcanca(para, de)) return C.aviso('Essa ligação faria um ciclo: o fluxo precisa sempre andar para a frente.');
    if (f.arestas.length >= 80) return C.aviso('No máximo 80 ligações por fluxo.');
    f.arestas.push({ de, para }); mudou(); desenharSetas();
  }

  const tecla = ev => {
    if (!raiz.isConnected) { removeEventListener('keydown', tecla); return; }
    if (document.querySelector('.fundo-modal:not([hidden]), .fx-pop-ic')) return;
    const a = document.activeElement, emCampo = a && (a.matches('input, textarea, select') || a.isContentEditable);
    const k = (ev.key || '').toLowerCase(), ctrl = ev.ctrlKey || ev.metaKey;
    if (ev.key === 'Escape') {
      if (!menu.hidden || !ctxMenu.hidden) fecharMenus();
      else if (emCampo) a.blur();
      else { selecionar(); ferramenta(false); }
      return;
    }
    if (emCampo || ev.altKey) return;   // digitando: Delete, Ctrl+Z, Ctrl+C… são do texto
    if (ctrl && (k === 'z' || k === 'y')) { ev.preventDefault(); if (k === 'y' || ev.shiftKey) refazer(); else desfazer(); return; }
    if (ctrl && k === 'a') { ev.preventDefault(); selecionar(f.nos.map(n => n.id)); return; }
    if (ctrl && k === 'c') {
      const t = getSelection && getSelection();
      if (t && !t.isCollapsed && String(t).trim()) return;   // copiando a saída de um nó
      if (selNos().length) { ev.preventDefault(); copiar(selNos()); }
      return;
    }
    if (ctrl && k === 'v') { ev.preventDefault(); colar(null, E.cursor || null); return; }
    if (ctrl && k === 'd') { ev.preventDefault(); if (selNos().length) duplicar(selNos()); return; }
    if (ev.key !== 'Delete' && ev.key !== 'Backspace') return;
    if (selNos().length) { ev.preventDefault(); tirarNos(selNos()); } else if (E.sel.aresta != null) { ev.preventDefault(); tirarAresta(E.sel.aresta); }
  };
  addEventListener('keydown', tecla);

  // ----- setas (curvas SVG na mesma camada transformada) -----
  function desenharSetas() {
    const x = execAtual(), m = x ? passosPorNo(x) : null;
    let x1 = -600, y1 = -600, x2 = 600, y2 = 600;
    for (const n of f.nos) { x1 = Math.min(x1, n.x - 600); y1 = Math.min(y1, n.y - 600); x2 = Math.max(x2, n.x + LARG_NO + 600); y2 = Math.max(y2, n.y + 900); }
    if (E.ligando) { x1 = Math.min(x1, E.ligando.x - 300); y1 = Math.min(y1, E.ligando.y - 300); x2 = Math.max(x2, E.ligando.x + 300); y2 = Math.max(y2, E.ligando.y + 300); }
    svg.setAttribute('viewBox', `${x1} ${y1} ${x2 - x1} ${y2 - y1}`);
    svg.setAttribute('width', x2 - x1); svg.setAttribute('height', y2 - y1);
    svg.style.left = x1 + 'px'; svg.style.top = y1 + 'px';
    gSetas.replaceChildren();
    xAresta.hidden = true;
    f.arestas.forEach((a, i) => {
      const A = no(a.de), B = no(a.para);
      if (!A || !B) return;
      const p0 = [A.x + LARG_NO, A.y + PORTA_Y], p3 = [B.x, B.y + PORTA_Y];
      const d = curva(p0[0], p0[1], p3[0], p3[1]);
      const sel = E.sel.aresta === i;
      const est = m ? (m[a.para] && m[a.de] && m[a.de].estado === 'ok' && m[a.para].estado !== 'pulado' ? ' e-ok' : ' e-apagada') : '';
      const hit = sv('path', { d, class: 'fx-seta-hit' });
      hit.addEventListener('pointerdown', ev => { if (ev.pointerType === 'mouse' && ev.button !== 0) return; ev.stopPropagation(); fecharMenus(); selecionar([], i); });
      gSetas.append(sv('path', { d, class: 'fx-seta' + (sel ? ' sel' : '') + est }), hit);
      if (sel) {
        const dx = Math.max(40, Math.abs(p3[0] - p0[0]) * 0.5);
        const mx = (p0[0] + 3 * (p0[0] + dx) + 3 * (p3[0] - dx) + p3[0]) / 8, my = (p0[1] + p3[1]) / 2;
        xAresta.style.left = mx + 'px'; xAresta.style.top = my + 'px'; xAresta.hidden = false;
      }
    });
    if (E.ligando) {
      const A = no(E.ligando.de);
      gSetas.append(sv('path', { d: curva(A.x + LARG_NO, A.y + PORTA_Y, E.ligando.x, E.ligando.y), class: 'fx-seta viva' }));
    }
  }

  // ----- cartões dos nós -----
  function campos(n) {
    const editou = (k, ev) => { n[k] = ev.target.value; ev.target.classList.remove('fx-falta'); ev.target.removeAttribute('aria-invalid'); mudou(); };
    const txt = (k, ph, rows) => rows
      ? h('textarea', { rows, placeholder: ph, spellcheck: 'false', 'data-campo': k, oninput: ev => editou(k, ev) }, n[k] || '')
      : h('input', { value: n[k] || '', placeholder: ph, 'data-campo': k, oninput: ev => editou(k, ev) });
    const rot = (r, e) => h('label', { class: 'fx-campo' }, h('span', {}, r), e);
    const nota = t => h('p', { class: 'fx-nota' }, t);
    const selG = (atual, fn) => { const s = selGotas(atual, gs.length ? gs : [{ id: atual || 'gota', nome: atual || 'gota' }]); s.addEventListener('change', () => { fn(s.value); mudou(); }); return s; };
    switch (n.tipo) {
      case 'gatilho': return camposGatilho(n, rot, selG);
      case 'texto': return [txt('texto', 'Escreva o texto (tema, instruções, lista…)', 4), nota('{data} vira a data e hora de agora.')];
      case 'gota': return [rot('Gota', selG(n.gota || f.gota, v => { n.gota = v; })), rot('Pedido', txt('pedido', 'O que a gota deve fazer? {anterior} = o que chega pelas setas.', 5))];
      case 'web': {
        const e = txt('url', 'https://…');
        e.addEventListener('blur', () => { if (!URL_OK.test(String(n.url || '').trim())) { e.classList.add('fx-falta'); e.setAttribute('aria-invalid', 'true'); } });
        return [rot('Endereço da página', e)];
      }
      case 'imagem': return [nota('Usa a linha “IMAGEM: …” do texto que chega (ou o fim dele). A imagem fica na Biblioteca, em Gota › Fluxos.')];
      case 'esperar': return [rot('Esperar', h('div', { class: 'fx-linha' }, h('input', { type: 'number', min: 1, max: 1440, value: n.minutos || 10, class: 'fx-num',
        onchange: ev => { n.minutos = Math.max(1, Math.min(1440, Math.round(+ev.target.value) || 1)); ev.target.value = n.minutos; mudou(); } }), h('span', { class: 'fraco' }, 'minutos (até 24 h)')))];
      case 'condicao': return [rot('Segue se o texto tiver', txt('contem', 'Ex.: ALERTA')), rot('…e não tiver (opcional)', txt('nao_contem', '')),
        nota('Se não bater, só este caminho para; os outros seguem.')];
      case 'aprovacao': return [rot('Pergunta', txt('texto', 'Pode continuar?')), nota('Aparece em todos os seus aparelhos com o resultado até aqui (espera até 12 h).')];
      case 'avisar': return [rot('Título do aviso', txt('titulo', 'Vazio: o nome do fluxo')), rot('Gota que avisa', selG(n.gota || f.gota, v => { n.gota = v; }))];
      case 'arquivo': return [rot('Nome do arquivo', txt('arquivo', 'Ex.: Resumo {data}')),
        rot('Formato', h('select', { onchange: ev => { n.formato = ev.target.value; mudou(); } }, h('option', { value: 'md', selected: n.formato !== 'txt' }, 'Markdown (.md)'), h('option', { value: 'txt', selected: n.formato === 'txt' }, 'Texto (.txt)'))),
        nota('{fluxo} vira o nome do fluxo e {data}, a data de hoje. Fica na Biblioteca, em Gota › Fluxos.')];
    }
    return [];
  }

  function camposGatilho(n, rot, selG) {
    const g = f.gatilho;
    const tipo = h('select', { onchange: ev => {
      g.tipo = ev.target.value;
      if (g.tipo === 'horario') { g.hora = g.hora || '08:00'; g.dias = g.dias || [0, 1, 2, 3, 4]; }
      if (g.tipo === 'intervalo') g.minutos = g.minutos || 60;
      if (g.tipo === 'mensal') { g.hora = g.hora || '08:00'; g.dia = g.dia || 1; }
      if (g.tipo === 'data' && !g.quando) { const d = new Date(Date.now() + 3600e3); d.setMinutes(0, 0, 0); const p = x => String(x).padStart(2, '0');
        g.quando = `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())}T${p(d.getHours())}:00`; g.hora = g.quando.slice(11); }
      mudou(); trocarCartao(n);
    } }, ...[['manual', 'Quando eu mandar'], ['horario', 'Num horário'], ['mensal', 'Todo mês, num dia'], ['intervalo', 'A cada X minutos'], ['data', 'Uma vez, numa data']].map(([v, t]) => h('option', { value: v, selected: g.tipo === v }, t)));
    const out = [rot('Quando começa', tipo)];
    if (g.tipo === 'horario') {
      out.push(h('div', { class: 'fx-linha' }, h('input', { type: 'time', value: g.hora, class: 'fx-hora', onchange: ev => { g.hora = ev.target.value; mudou(); } })),
        h('div', { class: 'fx-dias' }, ...DIAS.map((d, i) => h('button', { class: 'fx-dia' + (g.dias.includes(i) ? ' sel' : ''), onclick: ev => {
          g.dias = g.dias.includes(i) ? g.dias.filter(x => x !== i) : [...g.dias, i].sort(); ev.currentTarget.classList.toggle('sel'); mudou();
        } }, d))));
    }
    if (g.tipo === 'mensal') {
      out.push(h('div', { class: 'fx-linha' }, h('span', { class: 'fraco' }, 'dia'), h('input', { type: 'number', min: 1, max: 31, value: g.dia, class: 'fx-num', title: 'Dia do mês (em meses mais curtos, roda no último dia)', onchange: ev => { g.dia = Math.max(1, Math.min(31, +ev.target.value || 1)); mudou(); } }),
        h('span', { class: 'fraco' }, 'às'), h('input', { type: 'time', value: g.hora, class: 'fx-hora', onchange: ev => { g.hora = ev.target.value; mudou(); } })));
    }
    if (g.tipo === 'data') {
      out.push(h('div', { class: 'fx-linha' }, h('input', { type: 'datetime-local', value: g.quando || '', class: 'fx-hora', onchange: ev => { g.quando = ev.target.value.slice(0, 16); g.hora = g.quando.slice(11); mudou(); } })));
    }
    if (g.tipo === 'intervalo') {
      out.push(h('div', { class: 'fx-linha' }, h('input', { type: 'number', min: 15, step: 15, value: g.minutos, class: 'fx-num', onchange: ev => { g.minutos = Math.max(15, +ev.target.value || 60); mudou(); } }), h('span', { class: 'fraco' }, 'minutos (mínimo 15)')));
    }
    out.push(rot('Gota principal', selG(f.gota, v => { f.gota = v; })));
    return out;
  }

  function cartao(n) {
    const info = NOS[n.tipo] || NOS.gota;
    const c = h('div', { class: `fx-no fx-t-${n.tipo}` + (E.sel.nos.has(n.id) ? ' sel' : ''), 'data-id': n.id, style: `left:${n.x}px;top:${n.y}px` },
      n.tipo !== 'gatilho' ? h('span', { class: 'fx-porta fx-ent', title: 'Entrada' }) : null,
      h('span', { class: 'fx-porta fx-sai', title: 'Arraste até outro nó para ligar' }),
      h('div', { class: 'fx-no-cab', title: 'Arraste para mover' }, h('span', { class: 'fx-selo' }, C.icone(info.ic, 14)), h('b', {}, info.nome),
        h('span', { class: 'fx-no-chip' }),
        n.tipo !== 'gatilho' ? h('button', { class: 'fx-no-x', title: 'Tirar nó (Delete)', onclick: ev => { ev.stopPropagation(); tirarNo(n.id); } }, C.icone('fechar', 12)) : null),
      h('div', { class: 'fx-no-corpo' }, ...campos(n)),
      h('div', { class: 'fx-no-exec' }));
    c.addEventListener('pointerdown', ev => {
      if (ev.pointerType === 'mouse' && ev.button !== 0) return;
      if (ev.pointerType === 'touch' && toques.size) return;   // segundo dedo: vai para a pinça do canvas
      ev.stopPropagation();
      fecharMenus();
      if (ev.target.closest('.fx-sai')) { ev.preventDefault(); return comecarLigacao(ev, n); }
      const emCampo = ev.target.closest('button, input, select, textarea, .fx-saida');
      if ((ev.shiftKey || ev.ctrlKey || ev.metaKey || E.ferramenta) && !emCampo) {   // somar/tirar da seleção
        ev.preventDefault(); alternar(n.id); return;
      }
      const jaSel = E.sel.nos.has(n.id);
      if (!jaSel) selecionar([n.id]);
      else if (E.sel.aresta != null) { E.sel.aresta = null; desenharSetas(); }
      if (emCampo) return;
      const lp = toqueLongo(ev, () => abrirCtx(ev.clientX, ev.clientY, n.id));
      if (!ev.target.closest('.fx-no-cab')) return;
      ev.preventDefault();
      if (document.activeElement && document.activeElement.blur) document.activeElement.blur();
      // arrasta o grupo selecionado inteiro (ou só este nó)
      const grupo = (E.sel.nos.has(n.id) ? selNos() : [n.id]).map(no).filter(Boolean).map(m => [m, m.x, m.y, cartoes.get(m.id)]);
      let movendo = false;
      arrastar(ev, (dx, dy) => {
        if (lp.foi) return;
        if (!movendo && ev.pointerType !== 'mouse' && Math.hypot(dx, dy) < 8) return;   // dedo tremendo não arrasta (e deixa o toque longo)
        if (!movendo) { movendo = true; lp.parar(); for (const g of grupo) if (g[3]) g[3].classList.add('arrastando'); }
        for (const [m, x0, y0, el] of grupo) {
          m.x = Math.round(x0 + dx / E.vista.z); m.y = Math.round(y0 + dy / E.vista.z);
          if (el) { el.style.left = m.x + 'px'; el.style.top = m.y + 'px'; }
        }
        desenharSetas();
      }, () => {
        for (const g of grupo) if (g[3]) g[3].classList.remove('arrastando');
        if (movendo) mudou(true);
        else if (!lp.foi && jaSel && E.sel.nos.size > 1) selecionar([n.id]);   // clique simples num nó do grupo: fica só ele
      });
    });
    return c;
  }

  /** Toque longo (dedo ou caneta, ~500 ms parado): chama fn. Devolve { foi, parar }. */
  function toqueLongo(ev, fn) {
    const st = { foi: false, parar: () => {} };
    if (ev.pointerType === 'mouse') return st;
    const fim = () => { clearTimeout(t); removeEventListener('pointermove', mv); removeEventListener('pointerup', fim); removeEventListener('pointercancel', fim); };
    const mv = e => { if (e.pointerId === ev.pointerId && Math.hypot(e.clientX - ev.clientX, e.clientY - ev.clientY) > 8) fim(); };
    const t = setTimeout(() => { fim(); st.foi = true; try { if (navigator.vibrate) navigator.vibrate(12); } catch (e) { /* sem vibração */ } fn(); }, 500);
    addEventListener('pointermove', mv); addEventListener('pointerup', fim); addEventListener('pointercancel', fim);
    st.parar = fim;
    return st;
  }

  function comecarLigacao(ev, n) {
    E.ligando = Object.assign({ de: n.id }, mundo(ev));
    raiz.classList.add('ligando');
    let alvo = null;
    const achar = e => {
      const el = document.elementFromPoint(e.clientX, e.clientY), c = el && el.closest('.fx-no');
      const id = c && c.dataset.id;
      return id && podeLigar(n.id, id) ? id : null;
    };
    desenharSetas();
    arrastar(ev, (dx, dy, e) => {
      Object.assign(E.ligando, mundo(e));
      const a = achar(e);
      if (a !== alvo) { if (alvo && cartoes.get(alvo)) cartoes.get(alvo).classList.remove('alvo'); alvo = a; if (alvo) cartoes.get(alvo).classList.add('alvo'); }
      desenharSetas();
    }, (moveu, e) => {
      if (alvo && cartoes.get(alvo)) cartoes.get(alvo).classList.remove('alvo');
      const a = moveu ? achar(e) : null;
      E.ligando = null; raiz.classList.remove('ligando');
      if (a) ligar(n.id, a);
      else if (moveu) { const el = document.elementFromPoint(e.clientX, e.clientY), c = el && el.closest('.fx-no'); if (c && c.dataset.id !== n.id) ligar(n.id, c.dataset.id); }
      desenharSetas();
    });
  }

  function trocarCartao(n) {
    const velho = cartoes.get(n.id), novo = cartao(n);
    cartoes.set(n.id, novo);
    if (velho) velho.replaceWith(novo); else camada.append(novo);
    desenharExec();
  }
  function mostrarDica() { dica.hidden = f.nos.length > 1; }
  function montarTudo() {
    for (const c of cartoes.values()) c.remove();
    cartoes.clear();
    for (const n of f.nos) { const c = cartao(n); cartoes.set(n.id, c); camada.append(c); }
    mostrarDica();
    desenharExec();
  }

  // ----- adicionar nó (menu agrupado com busca) -----
  function abrirMenu() {
    const busca = h('input', { type: 'search', class: 'fx-busca', placeholder: 'Buscar nós', spellcheck: 'false' });
    const lista = h('div', { class: 'fx-menu-lista' });
    const desenhar = () => {
      const q = busca.value.trim().toLowerCase().normalize('NFD').replace(/[̀-ͯ]/g, '');
      const casa = ([t, i]) => !q || (i.nome + ' ' + i.desc + ' ' + i.grupo).toLowerCase().normalize('NFD').replace(/[̀-ͯ]/g, '').includes(q);
      lista.replaceChildren();
      for (const g of GRUPOS_NO) {
        const itens = Object.entries(NOS).filter(([t, i]) => i.grupo === g).filter(casa);
        if (!itens.length) continue;
        lista.append(h('div', { class: 'fx-menu-grupo' }, g), ...itens.map(([t, i]) => h('button', { class: 'fx-menu-item fx-t-' + t, title: i.desc, onclick: () => { menu.hidden = true; adicionar(t); } },
          h('span', { class: 'fx-selo' }, C.icone(i.ic, 14)), h('span', {}, i.nome), t === 'gatilho' ? h('small', { class: 'fraco' }, 'sempre presente') : null)));
      }
      if (!lista.children.length) lista.append(h('p', { class: 'fx-nota', style: 'padding:8px 10px' }, 'Nenhum nó com esse nome.'));
    };
    busca.addEventListener('input', desenhar);
    busca.addEventListener('keydown', ev => { if (ev.key === 'Enter') { const b = lista.querySelector('.fx-menu-item'); if (b) b.click(); } if (ev.key === 'Escape') { menu.hidden = true; E.posAdd = null; } });
    desenhar();
    menu.replaceChildren(h('div', { class: 'fx-menu-busca' }, C.icone('busca', 14), busca), lista);
    menu.hidden = false;
    setTimeout(() => busca.focus(), 20);
  }
  function fecharMenus() { menu.hidden = true; ctxMenu.hidden = true; }
  raiz.addEventListener('pointerdown', ev => {
    E.ultimoPonteiro = ev.pointerType;
    if (!menu.hidden && !menu.contains(ev.target) && !btAdd.contains(ev.target)) menu.hidden = true;
    if (!ctxMenu.hidden && !ctxMenu.contains(ev.target)) ctxMenu.hidden = true;
  }, true);

  // ----- menu de contexto: botão direito do mouse ou toque longo (no nó ou no canvas vazio) -----
  function abrirCtx(cx, cy, id) {
    fecharMenus();
    const pos = mundo({ clientX: cx, clientY: cy });
    const item = (ic, txt, atalho, fn, off, cls = '') => h('button', { class: 'fx-ctx-item ' + cls, role: 'menuitem', disabled: !!off, onclick: () => { ctxMenu.hidden = true; fn(); } },
      C.icone(ic, 15), h('span', {}, txt), atalho ? h('kbd', {}, atalho) : null);
    const clipe = !!lerClipe();
    let itens;
    if (id && no(id)) {
      if (!E.sel.nos.has(id)) selecionar([id]);
      const ids = selNos(), sem = ids.filter(x => x !== 'gatilho');
      const ligado = f.arestas.some(a => ids.includes(a.de) || ids.includes(a.para));
      itens = [h('div', { class: 'fx-ctx-tit' }, ids.length > 1 ? `${ids.length} nós selecionados` : (NOS[no(id).tipo] || NOS.gota).nome),
        item('copiar', 'Duplicar', 'Ctrl+D', () => duplicar(sem), !sem.length),
        item('documento', 'Copiar', 'Ctrl+C', () => copiar(sem), !sem.length),
        item('colar', 'Colar', 'Ctrl+V', () => colar(null, { x: pos.x + 30, y: pos.y + 30 }), !clipe),
        item('selecao', 'Selecionar vários', '', () => { ferramenta(true); if (!E.sel.nos.has(id)) alternar(id); }),
        item('desligar', ids.length > 1 ? 'Remover ligações' : 'Desligar entradas e saídas', '', () => desligar(ids), !ligado),
        h('div', { class: 'fx-ctx-sep' }),
        item('lixo', ids.length > 1 ? `Apagar ${sem.length} nós` : 'Apagar', 'Delete', () => tirarNos(sem), !sem.length, 'perigo')];
    } else {
      itens = [h('div', { class: 'fx-ctx-tit' }, 'Canvas'),
        item('colar', 'Colar aqui', 'Ctrl+V', () => colar(null, pos), !clipe),
        item('mais', 'Adicionar nó aqui', '', () => { E.posAdd = { x: Math.round(pos.x / 10) * 10, y: Math.round(pos.y / 10) * 10 }; abrirMenu(); }),
        item('selecao', 'Selecionar tudo', 'Ctrl+A', () => selecionar(f.nos.map(n => n.id))),
        item('ajustar', 'Ajustar à tela', '', () => ajustar())];
    }
    ctxMenu.replaceChildren(...itens);
    ctxMenu.style.left = ''; ctxMenu.style.top = '';
    ctxMenu.hidden = false;
    if (!raiz.classList.contains('estreito')) {   // na tela estreita é uma folha de baixo (CSS)
      const r = raiz.getBoundingClientRect();
      ctxMenu.style.left = Math.max(6, Math.min(cx - r.left, r.width - ctxMenu.offsetWidth - 6)) + 'px';
      ctxMenu.style.top = Math.max(6, Math.min(cy - r.top, r.height - ctxMenu.offsetHeight - 6)) + 'px';
    }
    const b = ctxMenu.querySelector('.fx-ctx-item:not(:disabled)');
    if (b && E.ultimoPonteiro === 'mouse') b.focus({ preventScroll: true });
  }
  raiz.addEventListener('contextmenu', ev => {
    if (ev.target.closest('input, textarea, select, .fx-saida, .fx-menu, .fx-ctx, .fx-hist, .fx-barra')) return;   // menu do texto fica o do navegador
    ev.preventDefault();
    if (E.ultimoPonteiro && E.ultimoPonteiro !== 'mouse') return;   // no toque quem abre é o toque longo
    if (!palco.contains(ev.target)) return;
    const c = ev.target.closest('.fx-no');
    abrirCtx(ev.clientX, ev.clientY, c ? c.dataset.id : null);
  });
  ctxMenu.addEventListener('keydown', ev => {
    const l = [...ctxMenu.querySelectorAll('.fx-ctx-item:not(:disabled)')], i = l.indexOf(document.activeElement);
    if (ev.key === 'ArrowDown' || ev.key === 'ArrowUp') { ev.preventDefault(); const j = (i + (ev.key === 'ArrowDown' ? 1 : -1) + l.length) % l.length; if (l[j]) l[j].focus(); }
  });

  function adicionar(tipo) {
    if (tipo === 'gatilho') { const g = no('gatilho'); centrar(g); selecionar(['gatilho']); return; }
    if (f.nos.length >= MAX_NOS) return C.aviso(`No máximo ${MAX_NOS} nós por fluxo.`);
    const um = selNos().length === 1 ? no(selNos()[0]) : null, aqui = E.posAdd;
    E.posAdd = null;
    const base = aqui ? null : um || (f.nos.length === 1 ? no('gatilho') : null);   // canvas vazio: liga no gatilho
    let x, y;
    if (aqui) { x = aqui.x; y = aqui.y; }
    else if (base) { x = base.x + 340; y = base.y; }
    else { const W = largLivre(); x = (W / 2 - E.vista.x) / E.vista.z - LARG_NO / 2; y = (palco.clientHeight / 2 - E.vista.y) / E.vista.z - 90; }
    const alt = m => ((cartoes.get(m.id) || {}).offsetHeight || 160);
    if (base && !aqui) {
      // a fila de nós não pode crescer para a direita além do que cabe na tela (legível): o gatilho sumiria pela
      // esquerda. Quando passaria da largura, o nó novo vai para baixo do anterior (a fila "quebra a linha").
      const W = largLivre(), x1 = Math.min(...f.nos.map(m => m.x));
      if ((x + LARG_NO - x1) * Math.max(Z_LEGIVEL, Math.min(1, E.vista.z)) > W - 80) { x = base.x; y = base.y + alt(base) + 60; }
    }
    x = Math.round(x / 10) * 10; y = Math.round(y / 10) * 10;
    for (let i = 0; i < 40; i++) {   // não cair em cima de outro nó: desce até achar lugar livre
      const m = f.nos.find(m => m.x < x + LARG_NO + 30 && x < m.x + LARG_NO + 30 && m.y < y + 170 && y < m.y + alt(m) + 30);
      if (!m) break;
      y = Math.round((m.y + alt(m) + 40) / 10) * 10;
    }
    let id;
    do id = 'n' + Math.random().toString(36).slice(2, 7); while (no(id));
    const n = Object.assign({ id, tipo, x, y }, {
      texto: { texto: '' }, gota: { gota: f.gota, pedido: '' }, web: { url: 'https://' }, esperar: { minutos: 10 }, condicao: { contem: '' },
      aprovacao: { texto: 'Pode continuar?' }, avisar: { titulo: '' }, arquivo: { arquivo: '{fluxo} {data}', formato: 'md' },
    }[tipo] || {});
    f.nos.push(n);
    if (base) f.arestas.push({ de: base.id, para: n.id });
    mudou(true);
    const c = cartao(n); cartoes.set(id, c); camada.append(c);
    mostrarDica(); selecionar([id]);
    requestAnimationFrame(() => visivel(n));
  }
  function centrar(n) {
    const c = cartoes.get(n.id), W = largLivre();
    E.vista.x = W / 2 - (n.x + LARG_NO / 2) * E.vista.z;
    E.vista.y = (palco.clientHeight - 64) / 2 - (n.y + ((c && c.offsetHeight) || 140) / 2) * E.vista.z;
    aplicarVista();
  }
  /** Traz o nó para a vista sem jogar os outros para fora: se tudo cabe (mesmo a 75%), enquadra tudo;
   *  senão anda só o necessário para o nó aparecer. */
  function visivel(n) {
    const v = E.vista, W = largLivre(), H = palco.clientHeight - 64;
    const c = cartoes.get(n.id), hh = ((c && c.offsetHeight) || 160) * v.z;
    const x = n.x * v.z + v.x, y = n.y * v.z + v.y, w = LARG_NO * v.z;
    if (x >= 10 && y >= 10 && x + w <= W - 10 && y + hh <= H) return;
    const { x1, y1, x2, y2 } = caixaNos();
    const z = Math.min(v.z, (W - 80) / (x2 - x1), (H - 60) / (y2 - y1));
    if (z >= Math.min(v.z, Z_LEGIVEL)) {   // tudo cabe sem ficar pequeno demais
      E.vista = { z, x: (W - (x2 - x1) * z) / 2 - x1 * z, y: (H - (y2 - y1) * z) / 2 - y1 * z + 8 };
      return aplicarVista();
    }
    if (v.z > Z_LEGIVEL) {   // não cabe: afasta até o mínimo legível (mantendo a ponta esquerda no lugar) para mostrar mais
      const ex = Math.max(40, x1 * v.z + v.x);
      v.y = v.y + (y1 * v.z) - y1 * Z_LEGIVEL; v.x = ex - x1 * Z_LEGIVEL; v.z = Z_LEGIVEL;
      return visivel(n);
    }
    if (x + w > W - 10) v.x -= x + w - (W - 40); else if (x < 10) v.x += 40 - x;
    if (y + hh > H) v.y -= y + hh - (H - 20); else if (y < 10) v.y += 30 - y;
    aplicarVista();
  }

  // ----- arrastar o fundo (mover a vista), pinça com dois dedos, rodinha, seleção por área e toque longo -----
  const toques = new Map();
  let G = null;
  const fotoGesto = () => { G = { v: Object.assign({}, E.vista), p: [...toques.values()].map(q => ({ x: q.x, y: q.y })), moveu: G ? G.moveu : false, lp: G ? G.lp : null }; };
  palco.addEventListener('pointerdown', ev => {
    const pinca = ev.pointerType === 'touch' && toques.size > 0;   // segundo dedo (mesmo em cima de um nó) entra na pinça
    if (!pinca && ev.target.closest('.fx-no, .fx-x-aresta, .fx-seta-hit')) return;
    if (ev.pointerType === 'mouse' && ev.button !== 0 && ev.button !== 1) return;
    if (E.banda) return;
    if (!pinca && ((ev.pointerType === 'mouse' && ev.button === 0 && ev.shiftKey) || E.ferramenta)) { fecharMenus(); return comecarBanda(ev); }
    ev.preventDefault(); ev.stopPropagation();
    if (document.activeElement && document.activeElement.blur && raiz.contains(document.activeElement)) document.activeElement.blur();
    try { palco.setPointerCapture(ev.pointerId); } catch (e) { /* ponteiro já saiu */ }
    if (!toques.size) G = null;
    toques.set(ev.pointerId, { x: ev.clientX, y: ev.clientY });
    fotoGesto();
    if (toques.size === 1) G.lp = toqueLongo(ev, () => { if (G) G.moveu = true; abrirCtx(ev.clientX, ev.clientY, null); });
    else if (G.lp) G.lp.parar();
    palco.classList.add('movendo');
  });
  palco.addEventListener('pointermove', ev => {
    if (ev.pointerType === 'mouse') E.cursor = mundo(ev);   // Ctrl+V cola onde está o mouse
    const t = toques.get(ev.pointerId);
    if (!t || !G) return;
    t.x = ev.clientX; t.y = ev.clientY;
    const p = [...toques.values()];
    if (p.length === 1) {
      const dx = p[0].x - G.p[0].x, dy = p[0].y - G.p[0].y;
      if (!G.moveu && Math.hypot(dx, dy) < (ev.pointerType === 'mouse' ? 3 : 8)) return;
      G.moveu = true;
      E.vista = { z: G.v.z, x: G.v.x + dx, y: G.v.y + dy };
    } else {
      const d = (a, b) => Math.hypot(a.x - b.x, a.y - b.y) || 1;
      const r = palco.getBoundingClientRect(), z = limZ(G.v.z * d(p[0], p[1]) / d(G.p[0], G.p[1]));
      const m0 = { x: (G.p[0].x + G.p[1].x) / 2 - r.left, y: (G.p[0].y + G.p[1].y) / 2 - r.top }, m1 = { x: (p[0].x + p[1].x) / 2 - r.left, y: (p[0].y + p[1].y) / 2 - r.top };
      const wx = (m0.x - G.v.x) / G.v.z, wy = (m0.y - G.v.y) / G.v.z;
      G.moveu = true;
      E.vista = { z, x: m1.x - wx * z, y: m1.y - wy * z };
    }
    if (G.lp) G.lp.parar();
    aplicarVista();
  });
  palco.addEventListener('pointerleave', ev => { if (ev.pointerType === 'mouse') E.cursor = null; });
  const soltar = ev => {
    if (!toques.has(ev.pointerId)) return;
    toques.delete(ev.pointerId);
    if (!toques.size) { palco.classList.remove('movendo'); if (G && G.lp) G.lp.parar(); if (G && !G.moveu) selecionar(); G = null; } else fotoGesto();
  };
  palco.addEventListener('pointerup', soltar);
  palco.addEventListener('pointercancel', soltar);

  /** Seleção por área: Shift + arrastar no canvas (ou com a ferramenta "Selecionar vários" ligada, no toque). */
  function comecarBanda(ev) {
    ev.preventDefault();
    const r = palco.getBoundingClientRect(), p0 = mundo(ev);
    const base = ev.shiftKey || ev.ctrlKey || ev.metaKey || E.ferramenta ? [...E.sel.nos] : [];
    const caixa = h('div', { class: 'fx-banda', hidden: true });
    palco.append(caixa);
    E.banda = true;
    arrastar(ev, (dx, dy, e) => {
      caixa.hidden = false;
      const x = Math.min(ev.clientX, e.clientX) - r.left, y = Math.min(ev.clientY, e.clientY) - r.top;
      caixa.style.left = x + 'px'; caixa.style.top = y + 'px';
      caixa.style.width = Math.abs(e.clientX - ev.clientX) + 'px'; caixa.style.height = Math.abs(e.clientY - ev.clientY) + 'px';
      const p1 = mundo(e), ax = Math.min(p0.x, p1.x), bx = Math.max(p0.x, p1.x), ay = Math.min(p0.y, p1.y), by = Math.max(p0.y, p1.y);
      const dentro = f.nos.filter(n => { const hh = (cartoes.get(n.id) || {}).offsetHeight || 140; return n.x < bx && n.x + LARG_NO > ax && n.y < by && n.y + hh > ay; }).map(n => n.id);
      selecionar([...new Set([...base, ...dentro])]);
    }, moveu => {
      caixa.remove(); E.banda = false;
      if (!moveu && !base.length) selecionar();
    });
  }
  palco.addEventListener('wheel', ev => {
    const rolavel = ev.target.closest('textarea, .fx-saida.aberta');
    if (!ev.ctrlKey && !ev.metaKey && rolavel && rolavel.scrollHeight > rolavel.clientHeight + 1) return;   // rolar o texto do nó
    ev.preventDefault();
    const k = ev.deltaMode === 1 ? 16 : 1;
    if (ev.ctrlKey || ev.metaKey) zoomEm(ev.clientX, ev.clientY, E.vista.z * Math.exp(-Math.max(-60, Math.min(60, ev.deltaY * k)) * 0.004));
    else { E.vista.x -= ev.deltaX * k; E.vista.y -= ev.deltaY * k; aplicarVista(); }
  }, { passive: false });

  // ----- histórico: execuções deste fluxo e o resultado de cada nó no canvas -----
  const execAtual = () => (E.exec && E.execs.find(x => x.id === E.exec)) || null;
  function passosPorNo(x) {
    const m = {};
    x.etapas.forEach((p, i) => { m[p.no || 'n' + (i + 1)] = p; });
    m.gatilho = { estado: 'ok', inicio: x.inicio, fim: x.inicio };
    return m;
  }
  function desenharExec() {
    const x = execAtual(), m = x ? passosPorNo(x) : {};
    raiz.classList.toggle('com-exec', !!x);
    vendo.hidden = !x || E.hist;
    if (x) vendo.replaceChildren(chip(x.estado), h('span', {}, 'Execução de ' + dataCurta(x.inicio)),
      h('button', { class: 'fx-ic-bt', title: 'Parar de mostrar esta execução', onclick: () => { E.exec = null; desenharExec(); } }, C.icone('fechar', 13)));
    for (const [id, c] of cartoes) {
      const n = no(id), p = m[id];
      const lugar = c.querySelector('.fx-no-chip'), box = c.querySelector('.fx-no-exec');
      c.dataset.estado = x ? (p ? p.estado : 'nada') : '';
      lugar.replaceChildren();
      box.replaceChildren();
      if (!x) continue;
      if (id === 'gatilho') { lugar.append(h('span', { class: 'fx-chip azul' }, '▶ ' + new Date(x.inicio * 1000).toLocaleTimeString('pt-BR', { hour: '2-digit', minute: '2-digit' }))); continue; }
      if (!p) { lugar.append(h('span', { class: 'fx-chip cinza' }, 'não rodou')); continue; }
      lugar.append(chip(p.estado, EST_PASSO, p.fim ? duracao(p.inicio, p.fim) : ''));
      if (p.saida) {
        const s = h('div', { class: 'fx-saida' }, p.saida);
        const longa = p.saida.length > 140 || p.saida.split('\n').length > 3;
        box.append(s);
        if (longa) box.append(h('button', { class: 'fx-ver', onclick: ev => { const ab = s.classList.toggle('aberta'); ev.currentTarget.textContent = ab ? 'ver menos' : 'ver saída completa'; } }, 'ver saída completa'));
      }
      if (n && n.tipo === 'aprovacao' && p.estado === 'esperando') {
        box.append(p.aprovacao
          ? h('div', { class: 'fx-aprovar' }, h('span', {}, 'Esperando a sua aprovação'),
            botao('Permitir', async () => { const r = await op('fluxo_aprovar', { id: p.aprovacao, resposta: 'permitir' }); if (!r.ok) C.aviso('Já tinha sido respondido.'); await lerExecs(); desenharExec(); }, 'principal'),
            botao('Negar', async () => { const r = await op('fluxo_aprovar', { id: p.aprovacao, resposta: 'negar' }); if (!r.ok) C.aviso('Já tinha sido respondido.'); await lerExecs(); desenharExec(); }, 'perigo'))
          : h('p', { class: 'fx-nota' }, 'Esperando sua aprovação: responda no cartão do chat.'));
      }
    }
    desenharSetas();
    desenharHist();
    desenharBtExec();
  }
  function desenharHist() {
    if (hist.hidden) return;
    const motivo = x => x.motivo === 'horario' ? 'no horário' : x.motivo === 'manual' ? 'manual' : (x.motivo || '');
    hist.replaceChildren(
      h('div', { class: 'fx-hist-cab' }, C.icone('historico', 15), h('b', {}, 'Histórico'), h('span', { class: 'fraco pequeno' }, E.execs.length ? String(E.execs.length) : ''),
        h('button', { class: 'fx-ic-bt', title: 'Fechar', onclick: () => { E.hist = false; hist.hidden = true; desenharExec(); } }, C.icone('fechar', 14))),
      !f.id ? h('p', { class: 'fx-nota' }, 'Salve e execute o fluxo para ver as execuções aqui.')
        : !E.execs.length ? h('p', { class: 'fx-nota' }, 'Nenhuma execução ainda. ' + (matchMedia('(pointer: coarse)').matches ? 'Toque' : 'Clique') + ' em “Executar fluxo”.')
          : h('p', { class: 'fx-nota' }, E.exec ? 'O resultado de cada nó aparece no canvas. ' + (matchMedia('(pointer: coarse)').matches ? 'Toque' : 'Clique') + ' de novo para limpar.'
            : (matchMedia('(pointer: coarse)').matches ? 'Toque' : 'Clique') + ' numa execução para ver o resultado de cada nó.'),
      h('div', { class: 'fx-hist-lista' }, ...E.execs.map(x => h('button', { class: 'fx-hist-item' + (x.id === E.exec ? ' sel' : ''), onclick: () => {
        E.exec = E.exec === x.id ? null : x.id;
        if (E.exec && palco.clientWidth < 760) { E.hist = false; hist.hidden = true; }   // tela estreita: o painel sai da frente do canvas
        desenharExec();
      } },
        h('div', { class: 'linha-entre' }, chip(x.estado), h('small', { class: 'fraco' }, x.fim ? duracao(x.inicio, x.fim) : duracao(x.inicio))),
        h('div', { class: 'fx-hist-data' }, dataCurta(x.inicio) + ' · ' + motivo(x)),
        h('div', { class: 'fx-hist-passos' }, ...x.etapas.map((p, i) => h('i', { class: 'p-' + p.estado, title: nomePasso(p, i, f) + ': ' + ((EST_PASSO[p.estado] || [])[1] || p.estado) })))))));
  }
  // enquanto roda, o histórico se atualiza sozinho
  const vigiar = () => setTimeout(async () => {
    if (!raiz.isConnected || T.editor !== E) return;
    const x = execAtual();
    if (E.rodando || E.esperaNovo || (x && ['rodando', 'esperando'].includes(x.estado))) { await lerExecs(); if (raiz.isConnected) desenharExec(); }
    vigiar();
  }, 2000);

  ferramenta(E.ferramenta); botoesHist();
  const ajustarNaEntrada = !E.vista;
  if (!E.vista) E.vista = { x: 40, y: 40, z: 1 };
  aplicarVista();
  montarTudo();
  let tentativas = 0;
  const iniciar = () => {   // a vista só se ajusta depois que o canvas entra na tela (precisa do tamanho dos cartões)
    if (!raiz.isConnected || !palco.clientWidth) { if (tentativas++ < 300) requestAnimationFrame(iniciar); return; }
    if (ajustarNaEntrada) ajustar();
    vigiar();
  };
  requestAnimationFrame(iniciar);
  return [raiz];
}

// ---------- E-mail ----------

/** Conectar uma conta de e-mail neste computador (senha de app; o cérebro testa a leitura e o envio antes de salvar). */
async function formEmail(box) {
  let provs = [];
  try { provs = (await C.apiOk('/email', {})).provedores || []; } catch (e) { C.aviso(e.message); return; }
  const prov = h('select', { class: 'sel-cfg' }, ...provs.map(p => h('option', { value: p.id }, p.nome)));
  const email = h('input', { type: 'email', placeholder: 'nome@gmail.com', autocomplete: 'off' });
  const senha = h('input', { type: 'password', placeholder: 'Senha de app', autocomplete: 'new-password' });
  const modo = h('select', { class: 'sel-cfg' }, h('option', { value: 'ler' }, 'Só ler'), h('option', { value: 'agir' }, 'Ler e preparar envios'));
  const outro = { imap_host: h('input', { placeholder: 'imap.exemplo.com' }), imap_porta: h('input', { value: '993', inputmode: 'numeric' }),
    smtp_host: h('input', { placeholder: 'smtp.exemplo.com' }), smtp_porta: h('input', { value: '465', inputmode: 'numeric' }) };
  const caixaOutro = h('div', { class: 'email-form-outro', style: 'display:grid;grid-template-columns:1fr 90px;gap:8px' }, h('label', {}, 'Servidor IMAP', outro.imap_host), h('label', {}, 'Porta IMAP', outro.imap_porta),
    h('label', {}, 'Servidor SMTP', outro.smtp_host), h('label', {}, 'Porta SMTP', outro.smtp_porta));
  const passos = h('div', { class: 'pequeno' });
  const msg = h('p', { class: 'pequeno' });
  const mostrar = () => {
    const p = provs.find(x => x.id === prov.value) || {};
    caixaOutro.hidden = p.id !== 'outro';
    passos.replaceChildren(h('ol', {}, ...(p.passos || []).map(t => h('li', {}, t))),
      h('div', { class: 'linha' }, ...(p.links || []).map(([t, u]) => h('button', { class: 'link', type: 'button', onclick: () => C.abrir({ url: u }) }, t))));
  };
  prov.addEventListener('change', mostrar);
  email.addEventListener('change', () => {   // adivinha o provedor pelo domínio
    const dom = (email.value.split('@')[1] || '').toLowerCase();
    const p = provs.find(x => (x.dominios || []).includes(dom));
    if (p && p.id !== prov.value) { prov.value = p.id; mostrar(); }
  });
  const bt = h('button', { class: 'principal', type: 'submit' }, 'Conectar');
  const form = h('form', { class: 'email-form cartao2', style: 'display:flex;flex-direction:column;gap:10px;max-width:460px;width:100%;margin:0 auto;padding:16px;text-align:left' }, h('h3', {}, 'Conectar e-mail'),
    h('label', {}, 'Provedor', prov), passos, h('label', {}, 'E-mail', email), h('label', {}, 'Senha de app', senha), caixaOutro,
    h('label', {}, 'O que a Gota pode fazer', modo), msg,
    h('div', { class: 'linha', style: 'justify-content:flex-end' }, h('button', { class: 'secundario', type: 'button', onclick: () => C.recarregar() }, 'Cancelar'), bt));
  for (const l of form.querySelectorAll('label')) l.style.cssText = 'display:flex;flex-direction:column;gap:4px';
  form.addEventListener('submit', async ev => {
    ev.preventDefault();
    bt.disabled = true; msg.className = 'fraco pequeno'; msg.textContent = 'Conectando e testando a leitura e o envio…';
    const d = { provedor: prov.value, email: email.value, senha: senha.value, modo: modo.value };
    if (prov.value === 'outro') for (const [k, i] of Object.entries(outro)) d[k] = i.value;
    try { const r = await C.apiOk('/email/adicionar', d); C.aviso('E-mail conectado: ' + ((r.conta || {}).email || email.value)); C.recarregar(); }
    catch (e) { msg.className = 'erro-txt pequeno'; msg.textContent = e.message; }
    finally { bt.disabled = false; senha.value = ''; }
  });
  mostrar();
  box.replaceChildren(form);
  email.focus();
}

async function telaEmail() {
  const E = T.email;
  const busca = h('input', { type: 'search', placeholder: 'Buscar e-mails…', value: E.busca, class: 'busca-tela' });
  busca.addEventListener('change', () => { E.busca = busca.value; C.recarregar(); });
  acoes(seletorServidor(), busca, botao('↻', () => C.recarregar(), 'secundario'));
  let r;
  try { r = await op('email_caixa', { conta: E.conta, pasta: E.pasta, etiqueta: E.etiqueta, busca: E.busca }); }
  catch (e) { return [h('p', { class: 'erro-txt' }, e.message)]; }
  if (!r.contas.length && !r.itens.length) {
    if (T.serv === 'local' && C.api) {   // a janela deste computador conecta aqui mesmo (a senha fica só neste computador)
      const v = vazio('Nenhuma conta de e-mail neste computador.', 'Conecte o Gmail, o Outlook, o iCloud ou outro com uma senha de app. A Gota lê a caixa de entrada e prepara respostas; só envia quando você mandar.');
      v.append(h('button', { class: 'principal', onclick: () => formEmail(v) }, 'Conectar e-mail'));
      return v;
    }
    const sv = C.servidores().find(x => x.id === T.serv);
    return vazio(`Nenhuma conta de e-mail ${sv ? 'no ' + sv.nome : 'neste servidor'}.`, 'O e-mail se conecta no aparelho onde ele fica (a senha não sai de lá): no computador, abra a Gota › E-mail › Conectar e-mail; no celular, Recursos extras › E-mail. Ou peça para a gota de lá: "conecte meu e-mail".');
  }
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
          C.aviso('Enviado!' + (s.aviso || '')); resposta.replaceChildren(h('p', { class: 'bom-txt' }, 'Resposta enviada.'));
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
const NOMES_EST = { pago: 'Pago', atrasado: 'Atrasado', pendente: 'Pendente', cancelado: 'Cancelado', reembolsado: 'Reembolsado' };
const COR_EST = { pago: 'verde', atrasado: 'vermelha', pendente: 'laranja' };
const dataBr = d => (d || '').split('-').reverse().join('/');
const dataT = t => t ? new Date(t * 1000).toLocaleDateString('pt-BR') : '';
const numBr = v => Number(v || 0).toLocaleString('pt-BR', { minimumFractionDigits: 2, maximumFractionDigits: 2, useGrouping: false });

/** Colunas das tabelas do CRM: k (chave), n (título), v (valor para ordenar/exportar), td (célula), num, oculta (padrão). */
function colunasCrm(r, aba) {
  const ix = indiceCrm(r);
  const nomeCli = id => (ix.cli.get(id) || {}).nome || '';
  if (aba === 'clientes') {
    const pags = id => ix.pags.get(id) || [];
    const soma = (id, f) => pags(id).filter(f).reduce((s, p) => s + +p.valor, 0);
    return [
      { k: 'nome', n: 'Nome', v: c => c.nome || '', td: c => h('b', {}, c.nome || '—') },
      { k: 'empresa', n: 'Empresa', v: c => c.empresa || '' },
      { k: 'email', n: 'E-mail', v: c => c.email || '' },
      { k: 'telefone', n: 'Telefone', v: c => c.telefone || '' },
      { k: 'etapa', n: 'Etapa', v: c => NOMES_ETAPA[c.etapa || 'lead'] || c.etapa, ord: c => r.etapas.indexOf(c.etapa || 'lead'),
        td: c => h('span', { class: 'etiqueta ' + ({ cliente: 'verde', proposta: 'laranja', conversa: 'azul', perdido: 'vermelha' }[c.etapa] || '') }, NOMES_ETAPA[c.etapa || 'lead'] || c.etapa) },
      { k: 'a_receber', n: 'A receber', num: true, v: c => soma(c.id, p => p.estado === 'pendente'), td: c => { const v = soma(c.id, p => p.estado === 'pendente'); return v ? h('span', { class: 'laranja-txt' }, reais(v)) : h('span', { class: 'fraco' }, '—'); } },
      { k: 'recebido', n: 'Recebido', num: true, oculta: true, v: c => soma(c.id, p => p.estado === 'pago'), td: c => reais(soma(c.id, p => p.estado === 'pago')) },
      { k: 'n_pag', n: 'Pagamentos', num: true, oculta: true, v: c => pags(c.id).length },
      { k: 'notas', n: 'Notas', oculta: true, v: c => c.notas || '', td: c => h('span', { class: 'fraco corta-cel', title: c.notas || '' }, c.notas || '') },
      { k: 'criado', n: 'Criado em', oculta: true, v: c => dataT(c.criado), ord: c => +c.criado || 0 },
    ];
  }
  return [
    { k: 'vencimento', n: 'Vencimento', v: p => dataBr(p.vencimento), ord: p => p.vencimento || '' },
    { k: 'cliente', n: 'Cliente', v: p => nomeCli(p.cliente), td: p => nomeCli(p.cliente) || h('span', { class: 'fraco' }, '—') },
    { k: 'descricao', n: 'Descrição', v: p => p.descricao || '' },
    { k: 'valor', n: 'Valor', num: true, v: p => +p.valor || 0, td: p => reais(p.valor) },
    { k: 'situacao', n: 'Situação', v: p => NOMES_EST[p.estado_visto] || p.estado_visto, td: p => h('span', { class: 'etiqueta ' + (COR_EST[p.estado_visto] || '') }, NOMES_EST[p.estado_visto] || p.estado_visto) },
    { k: 'origem', n: 'Origem', v: p => p.origem || 'manual' },
    { k: 'pago_em', n: 'Pago em', oculta: true, v: p => dataBr(p.pago_em), ord: p => p.pago_em || '' },
    { k: 'link', n: 'Link', oculta: true, v: p => p.link || '', td: p => p.link ? h('span', { class: 'fraco corta-cel', title: p.link }, p.link) : '' },
    { k: 'criado', n: 'Criado em', oculta: true, v: p => dataT(p.criado), ord: p => +p.criado || 0 },
  ];
}

/** Clientes por id e pagamentos por cliente (com milhares de registros, procurar na lista a cada célula travava a tela). */
function indiceCrm(r) {
  if (r._ix) return r._ix;
  const cli = new Map(r.clientes.map(c => [c.id, c])), pags = new Map();
  for (const p of r.pagamentos) { if (!pags.has(p.cliente)) pags.set(p.cliente, []); pags.get(p.cliente).push(p); }
  return (r._ix = { cli, pags });
}

/** Pede o CRM em páginas: com milhares de registros, tudo de uma vez não cabe numa mensagem da rede. */
async function carregarCrm() {
  let r = null, ini = 0, lim = 400;
  for (;;) {
    let x;
    try { x = await op('crm', { limite: lim, inicio: ini }); } catch (e) {
      if (/página grande demais/i.test(e.message) && lim > 10) { lim = Math.floor(lim / 2); continue; }   // notas longas: menos itens nesse trecho
      if (/grande demais/i.test(e.message)) throw new Error('O CRM deste servidor está grande demais para abrir daqui. Atualize a Gota nesse servidor e tente de novo.');
      throw e;
    }
    if (!r) r = x; else { r.clientes.push(...x.clientes); r.pagamentos.push(...x.pagamentos); }
    if (x.total_clientes == null) return r;   // servidor sem páginas (versão antiga) já manda tudo
    ini += lim;
    if (ini >= Math.max(x.total_clientes, x.total_pagamentos)) return r;
    lim = Math.min(400, lim * 2);
  }
}

async function telaCrm() {
  acoes(seletorServidor(), botao('＋ Cliente', () => editarCliente({})), botao('＋ Pagamento', () => editarPagamento({})), botao('Importar CSV', importarCsv, 'link'));
  const r = await carregarCrm();
  T.crm = r;
  const s = r.resumo, aba = T.crmAba;
  T.crmFiltro = T.crmFiltro || { clientes: { q: '', est: '' }, pagamentos: { q: '', est: '' } };
  const filtro = T.crmFiltro[aba];
  const cols = colunasCrm(r, aba);
  const chaveOcultas = 'crm.ocultas.' + aba, chaveOrdem = 'crm.ordem.' + aba;
  let ocultas = pref(chaveOcultas, cols.filter(c => c.oculta).map(c => c.k));
  let ordem = pref(chaveOrdem, aba === 'pagamentos' ? { k: 'vencimento', d: -1 } : null);
  const vistaCli = pref('crm.vista', 'tabela');

  const nos = [h('div', { class: 'grade grade-num' },
    h('div', { class: 'cartao' }, h('small', { class: 'fraco' }, 'Recebido no mês'), h('div', { class: 'numero bom-txt' }, reais(s.recebido_mes))),
    h('div', { class: 'cartao' }, h('small', { class: 'fraco' }, 'A receber'), h('div', { class: 'numero' }, reais(s.a_receber))),
    h('div', { class: 'cartao' }, h('small', { class: 'fraco' }, 'Atrasado'), h('div', { class: 'numero' + (s.atrasado ? ' erro-txt' : '') }, reais(s.atrasado))),
    h('div', { class: 'cartao' }, h('small', { class: 'fraco' }, 'Clientes · negociações'), h('div', { class: 'numero' }, `${s.clientes} · ${s.leads}`))),
  h('div', { class: 'abas-tela', style: 'margin-top:14px' }, ...[['clientes', 'Clientes', 'pessoas'], ['pagamentos', 'Pagamentos', 'dinheiro']].map(([a, n, ic]) =>
    h('button', { class: 'aba-sub' + (aba === a ? ' sel' : ''), onclick: () => { T.crmAba = a; C.recarregar(); } }, C.icone(ic, 15), n,
      h('span', { class: 'conta-sub' }, String(a === 'clientes' ? r.clientes.length : r.pagamentos.length)))),
    botao('Perguntar à gota', () => C.enviarPara(T.serv, (gotasDoServ().find(g => g.id === 'gota') || gotasDoServ()[0] || { id: 'gota' }).id, 'Analise meu CRM e diga quem preciso cobrar ou contatar esta semana:\n\n' + resumoCrm(r)), 'link'))];

  const todos = aba === 'clientes' ? r.clientes : r.pagamentos;
  if (!todos.length) {
    nos.push(aba === 'clientes' ? vazio('Nenhum cliente ainda.', 'Adicione clientes e acompanhe do primeiro contato até o pagamento.')
      : vazio('Nenhum pagamento ainda.', 'Registre cobranças ou importe o CSV do Mercado Pago ou da Hotmart.'));
    return nos;
  }

  // barra: contagem, busca, situação, vista, Colunas (ocultas: N) e Exportar
  const conta = h('span', { class: 'crm-conta fraco' });
  const busca = h('input', { type: 'search', class: 'busca-tela', placeholder: aba === 'clientes' ? 'Buscar cliente…' : 'Buscar pagamento…', value: filtro.q });
  const opcoesEst = aba === 'clientes' ? [['', 'Todas as etapas'], ...r.etapas.map(e => [e, NOMES_ETAPA[e] || e])]
    : [['', 'Todas as situações'], ...Object.entries(NOMES_EST)];
  const selEst = h('select', { class: 'sel-serv', title: aba === 'clientes' ? 'Etapa' : 'Situação' }, ...opcoesEst.map(([k, n]) => h('option', { value: k, selected: filtro.est === k }, n)));
  const btCols = h('button', { class: 'secundario com-icone' });
  const btExp = h('button', { class: 'secundario com-icone', title: 'Exportar as linhas e colunas visíveis em CSV' }, C.icone('baixar', 15), 'Exportar');
  const ehTabela = aba === 'pagamentos' || vistaCli === 'tabela';
  const trocaVista = aba === 'clientes' ? h('div', { class: 'troca-vista' }, ...[['tabela', 'Tabela', 'lista'], ['quadro', 'Quadro por etapa', 'colunas']].map(([v, n, ic]) =>
    h('button', { class: vistaCli === v ? 'sel' : '', title: n, 'aria-label': n, onclick: () => { guardarPref('crm.vista', v); C.recarregar(); } }, C.icone(ic, 15)))) : null;
  const caixa = h('div', { class: 'crm-caixa' });
  nos.push(h('div', { class: 'crm-barra' }, conta, busca, selEst, h('span', { class: 'espaco' }), trocaVista, ehTabela ? btCols : null, btExp), caixa);

  const visiveis = () => cols.filter(c => !ocultas.includes(c.k));
  const linhas = () => {
    const q = filtro.q.trim().toLowerCase();
    let l = todos.filter(x => !filtro.est || (aba === 'clientes' ? (x.etapa || 'lead') : x.estado_visto) === filtro.est);
    if (q) l = l.filter(x => cols.some(c => String(c.v(x)).toLowerCase().includes(q)));
    if (ordem) {
      const c = cols.find(x => x.k === ordem.k);
      if (c) {
        const f = c.ord || c.v;
        l = [...l].sort((a, b) => { const x = f(a), y = f(b); return (typeof x === 'number' && typeof y === 'number' ? x - y : String(x).localeCompare(String(y), 'pt-BR', { numeric: true })) * ordem.d; });
      }
    }
    return l;
  };
  const desenhar = () => {
    const l = linhas(), vs = visiveis();
    conta.textContent = `${l.length} ${aba === 'clientes' ? (l.length === 1 ? 'cliente' : 'clientes') : (l.length === 1 ? 'pagamento' : 'pagamentos')}` + (l.length < todos.length ? ` de ${todos.length}` : '');
    btCols.replaceChildren(C.icone('colunas', 15), 'Colunas', ...(ocultas.length ? [h('span', { class: 'conta-sub' }, 'ocultas: ' + ocultas.length)] : []));
    if (!l.length) return caixa.replaceChildren(vazio('Nada com esse filtro.', 'Mude a busca ou a situação para ver mais linhas.'));
    if (!ehTabela) return caixa.replaceChildren(kanbanCrm(r, l));
    const abrir = aba === 'clientes' ? editarCliente : editarPagamento;
    caixa.replaceChildren(h('div', { class: 'crm-rolagem' }, h('table', { class: 'tabela crm-tabela' },
      h('thead', {}, h('tr', {}, ...vs.map(c => h('th', { class: (c.num ? 'num ' : '') + 'ordenavel' + (ordem && ordem.k === c.k ? ' ordenado' : ''), title: 'Ordenar por ' + c.n.toLowerCase(),
        onclick: () => { ordem = !ordem || ordem.k !== c.k ? { k: c.k, d: 1 } : ordem.d === 1 ? { k: c.k, d: -1 } : null; guardarPref(chaveOrdem, ordem); desenhar(); } },
        c.n, h('span', { class: 'seta-ord' }, ordem && ordem.k === c.k ? (ordem.d === 1 ? '↑' : '↓') : ''))))),
      h('tbody', {}, ...l.map(x => h('tr', { class: 'clicavel', onclick: () => abrir(x) }, ...vs.map(c => {
        const v = c.td ? c.td(x) : c.v(x);
        return h('td', { class: c.num ? 'num' : '' }, v === '' || v == null ? '' : typeof v === 'number' ? (c.k === 'n_pag' ? String(v) : reais(v)) : v);
      })))))));
  };
  busca.addEventListener('input', () => { filtro.q = busca.value; desenhar(); });
  selEst.addEventListener('change', () => { filtro.est = selEst.value; desenhar(); });
  btCols.addEventListener('click', () => {
    const marcar = (k, on) => { ocultas = on ? ocultas.filter(x => x !== k) : [...new Set([...ocultas, k])]; guardarPref(chaveOcultas, ocultas); desenhar(); };
    popover(btCols, h('div', { class: 'pop-tit' }, 'Colunas visíveis'),
      ...cols.map(c => h('label', { class: 'pop-check' }, h('input', { type: 'checkbox', checked: !ocultas.includes(c.k), disabled: c.k === cols[0].k, onchange: ev => marcar(c.k, ev.target.checked) }), c.n)),
      h('button', { class: 'link', onclick: ev => { ocultas = cols.filter(c => c.oculta).map(c => c.k); guardarPref(chaveOcultas, ocultas); desenhar(); ev.target.closest('.pop-tela')._fechar(); } }, 'Voltar ao padrão'));
  });
  btExp.addEventListener('click', () => {
    const vs = ehTabela ? visiveis() : cols.filter(c => !c.oculta), l = linhas();
    if (!l.length) return C.aviso('Nenhuma linha para exportar com esse filtro.');
    const nome = `CRM ${aba} ${new Date().toISOString().slice(0, 10)}`;
    const csv = csvDe(vs, l);
    const local = servidoresV2().some(x => x.id === 'local');
    if (!local) return baixarCsv(csv, nome);   // na web: download do navegador
    // na janela do computador o download do navegador pode não funcionar: o cérebro grava em Downloads e abre
    popover(btExp, h('div', { class: 'pop-tit' }, `Exportar ${l.length === 1 ? '1 linha' : l.length.toLocaleString('pt-BR') + ' linhas'} · ${vs.length === 1 ? '1 coluna' : vs.length + ' colunas'}`),
      h('button', { class: 'menu-linha', onclick: async ev => { ev.target.closest('.pop-tela')._fechar(); try { const x = await C.apiOk('/servidores/op', { servidor: 'local', op: 'crm_exportar', args: { csv, nome } }); C.aviso('Salvo em ' + x.caminho); C.abrir({ caminho: x.caminho }); } catch (e) { C.aviso(e.message); } } },
        C.icone('pasta', 15), 'Salvar em Downloads e abrir'),
      h('button', { class: 'menu-linha', onclick: ev => { ev.target.closest('.pop-tela')._fechar(); baixarCsv(csv, nome); } }, C.icone('baixar', 15), 'Baixar pelo navegador'));
  });
  desenhar();
  return nos;
}

/** CSV com ";" e vírgula decimal (abre direto no Excel em português e no Google Planilhas). */
function csvDe(cols, linhas) {
  const cel = v => {
    let t = typeof v === 'number' ? numBr(v) : String(v == null ? '' : v);
    if (typeof v !== 'number' && /^[=+\-@\t\r]/.test(t)) t = "'" + t;   // o Excel não roda como fórmula um nome como =HYPERLINK(…)
    return /[";\n\r]/.test(t) ? '"' + t.replace(/"/g, '""') + '"' : t;
  };
  return [cols.map(c => cel(c.n)).join(';'), ...linhas.map(x => cols.map(c => cel(c.v(x))).join(';'))].join('\r\n') + '\r\n';
}
function baixarCsv(csv, nome) {
  const url = URL.createObjectURL(new Blob(['﻿' + csv], { type: 'text/csv;charset=utf-8' }));
  const a = h('a', { href: url, download: nome + '.csv', style: 'display:none' });
  document.body.append(a); a.click(); a.remove();
  setTimeout(() => URL.revokeObjectURL(url), 5000);
}

/** Quadro por etapa: arraste o cartão para outra coluna para mudar a etapa; até 50 cartões por coluna, com "Ver mais". */
function kanbanCrm(r, clientes) {
  const ix = indiceCrm(r);
  T.crmKanbanMais = T.crmKanbanMais || {};
  const cartao = c => {
    const devido = (ix.pags.get(c.id) || []).filter(p => p.estado === 'pendente').reduce((s2, p) => s2 + +p.valor, 0);
    return h('button', { class: 'cartao clicavel cli', draggable: 'true', title: 'Clique para abrir; arraste para outra etapa', onclick: () => editarCliente(c),
      ondragstart: ev => { ev.dataTransfer.setData('text/plain', c.id); ev.dataTransfer.effectAllowed = 'move'; ev.currentTarget.classList.add('arrastando'); },
      ondragend: ev => ev.currentTarget.classList.remove('arrastando') },
    h('b', {}, c.nome || '(sem nome)'), c.empresa ? h('small', { class: 'fraco' }, ' · ' + c.empresa) : null,
    c.email || c.telefone ? h('div', { class: 'fraco pequeno corta' }, [c.email, c.telefone].filter(Boolean).join(' · ')) : null,
    devido ? h('div', { class: 'pequeno laranja-txt' }, 'a receber ' + reais(devido)) : null);
  };
  return h('div', { class: 'kanban' }, ...r.etapas.map(et => {
    const cs = clientes.filter(c => (c.etapa || 'lead') === et);
    let mostra = T.crmKanbanMais[et] || 50;
    const lista = h('div', { class: 'coluna-lista' });
    const desenhar = () => {
      const resto = cs.length - mostra;
      lista.replaceChildren(...cs.slice(0, mostra).map(cartao),
        ...(resto > 0 ? [h('button', { class: 'link pequeno', onclick: () => { mostra += 50; T.crmKanbanMais[et] = mostra; desenhar(); } }, `Ver mais (${resto === 1 ? '1 restante' : resto.toLocaleString('pt-BR') + ' restantes'})`)] : []));   // replaceChildren escreve "null" na tela
    };
    desenhar();
    const col = h('div', { class: 'coluna', 'data-etapa': et,
      ondragover: ev => { if ([...ev.dataTransfer.types].includes('text/plain')) { ev.preventDefault(); col.classList.add('soltar'); } },
      ondragleave: ev => { if (!col.contains(ev.relatedTarget)) col.classList.remove('soltar'); },
      ondrop: async ev => {
        ev.preventDefault(); col.classList.remove('soltar');
        const c = ix.cli.get(ev.dataTransfer.getData('text/plain'));
        if (!c || (c.etapa || 'lead') === et) return;
        try { await op('crm_cliente', { cliente: { id: c.id, etapa: et } }); C.aviso(`${c.nome || 'Cliente'} agora está em ${NOMES_ETAPA[et]}.`); C.recarregar(); } catch (e) { C.aviso(e.message); }
      } },
    h('div', { class: 'coluna-cab' }, NOMES_ETAPA[et], h('span', { class: 'etiqueta' }, String(cs.length))), lista);
    return col;
  }));
}

/** Resumo para "Perguntar à gota": no máximo 50 linhas de cada tipo (o CRM inteiro não cabe no pedido). */
function resumoCrm(r) {
  const ix = indiceCrm(r), MAX = 50;
  const nome = id => (ix.cli.get(id) || {}).nome || 'sem cliente';
  const ativos = r.clientes.filter(c => c.etapa !== 'perdido');
  const pend = r.pagamentos.filter(p => p.estado === 'pendente').sort((a, b) => String(a.vencimento || '9').localeCompare(String(b.vencimento || '9')));
  const mais = (n, tipo) => n > MAX ? `\n(e mais ${(n - MAX).toLocaleString('pt-BR')} ${tipo})` : '';
  return 'Clientes:\n' + ativos.slice(0, MAX).map(c => `- ${c.nome} (${NOMES_ETAPA[c.etapa] || 'Lead'})${c.notas ? ': ' + c.notas.slice(0, 120) : ''}`).join('\n') + mais(ativos.length, 'clientes') +
    '\n\nPagamentos pendentes (os que vencem primeiro):\n' + pend.slice(0, MAX).map(p => `- ${nome(p.cliente)}: ${reais(p.valor)} vence ${p.vencimento || '?'} (${p.descricao || ''})`).join('\n') + mais(pend.length, 'pagamentos pendentes');
}

function editarCliente(c) {
  const f = {};
  const inp = (k, rot, tipo = 'text') => campo(rot, f[k] = h('input', { type: tipo, value: c[k] || '' }));
  f.etapa = h('select', {}, ...Object.entries(NOMES_ETAPA).map(([k, n]) => h('option', { value: k, selected: (c.etapa || 'lead') === k }, n)));
  f.notas = h('textarea', { rows: 4 }, c.notas || '');
  const pags = c.id ? (T.crm.pagamentos || []).filter(p => p.cliente === c.id) : [];
  const fechar = dialogo(c.id ? c.nome || 'Cliente' : 'Novo cliente', [inp('nome', 'Nome'), inp('empresa', 'Empresa'), inp('email', 'E-mail', 'email'), inp('telefone', 'Telefone'),
    campo('Etapa', f.etapa), campo('Notas', f.notas),
    pags.length ? h('div', { class: 'pequeno', style: 'margin-top:10px' }, h('b', {}, 'Pagamentos'), ...pags.map(p => h('div', { class: 'fraco' }, `${(p.vencimento || '').split('-').reverse().join('/')} · ${reais(p.valor)} · ${p.estado}`))) : null], [
    botao('Salvar', async () => {
      await op('crm_cliente', { cliente: { id: c.id, nome: f.nome.value, empresa: f.empresa.value, email: f.email.value, telefone: f.telefone.value, etapa: f.etapa.value, notas: f.notas.value } });
      fechar(); C.recarregar();
    }, 'principal'),
    c.id ? botao('＋ Pagamento', () => { fechar(); editarPagamento({ cliente: c.id }); }) : null,
    c.id ? botao('Apagar', async () => { if (!confirm('Apagar este cliente?')) return; await op('crm_apagar', { tipo: 'cliente', id: c.id }); fechar(); C.recarregar(); }, 'link perigo-txt') : null].filter(Boolean));
  f.nome.focus();
}

function editarPagamento(p) {
  const cs = (T.crm && T.crm.clientes) || [];
  const cli = h('select', {}, h('option', { value: '' }, '— sem cliente —'), ...cs.map(c => h('option', { value: c.id, selected: p.cliente === c.id }, c.nome)));
  const desc = h('input', { value: p.descricao || '', placeholder: 'Ex.: Mensalidade de dezembro' });
  const valor = h('input', { value: p.valor ? Number(p.valor).toFixed(2).replace('.', ',') : '', placeholder: '0,00', inputmode: 'decimal' });
  const venc = h('input', { type: 'date', value: p.vencimento || new Date(Date.now() - new Date().getTimezoneOffset() * 60000).toISOString().slice(0, 10) });
  const estado = h('select', {}, ...[['pendente', 'Pendente'], ['pago', 'Pago'], ['cancelado', 'Cancelado'], ['reembolsado', 'Reembolsado']].map(([k, n]) => h('option', { value: k, selected: (p.estado || 'pendente') === k }, n)));
  const link = h('input', { value: p.link || '', placeholder: 'Link de pagamento (Mercado Pago, Hotmart…) opcional' });
  const fechar = dialogo(p.id ? 'Pagamento' : 'Novo pagamento', [campo('Cliente', cli), campo('Descrição', desc), campo('Valor (R$)', valor), campo('Vencimento', venc), campo('Situação', estado), campo('Link', link)], [
    botao('Salvar', async () => {
      await op('crm_pagamento', { pagamento: { id: p.id, cliente: cli.value, descricao: desc.value, valor: valor.value, vencimento: venc.value, estado: estado.value, link: link.value, origem: p.origem || 'manual' } });
      fechar(); C.recarregar();
    }, 'principal'),
    p.link ? botao('Abrir link', () => C.abrir({ url: p.link })) : null,
    p.id ? botao('Apagar', async () => { if (!confirm('Apagar este pagamento?')) return; await op('crm_apagar', { tipo: 'pagamento', id: p.id }); fechar(); C.recarregar(); }, 'link perigo-txt') : null].filter(Boolean));
  (p.cliente || p.id ? desc : cli).focus();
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

/** Texto do arquivo CSV: UTF-8 quando for, senão Windows-1252 (o Excel e sistemas antigos gravam assim; "José" não vira "Jos�"). */
async function textoCsv(f) {
  const b = await f.arrayBuffer();
  try { return new TextDecoder('utf-8', { fatal: true }).decode(b); } catch { return new TextDecoder('windows-1252').decode(b); }
}

function importarCsv() {
  const arq = h('input', { type: 'file', accept: '.csv,text/csv' });
  const origem = h('select', {}, ...[['mercadopago', 'Mercado Pago'], ['hotmart', 'Hotmart'], ['csv', 'Planilha de pagamentos (CSV)'], ['clientes', 'Lista de clientes (CSV)']].map(([k, n]) => h('option', { value: k }, n)));
  const prog = h('p', { class: 'pequeno', hidden: true });
  const fechar = dialogo('Importar CSV', [h('p', { class: 'fraco pequeno' }, 'Exporte o relatório de vendas/pagamentos em CSV (Mercado Pago › Relatórios, Hotmart › Vendas) e escolha o arquivo. A Gota acha as colunas de nome, valor, data e situação. Sem coluna de valor, o arquivo entra como lista de clientes (nome, e-mail, telefone, empresa).'),
    campo('De onde vem', origem), campo('Arquivo CSV', arq), prog], [
    botao('Importar', async () => {
      const f = arq.files[0]; if (!f) throw new Error('Escolha o arquivo.');
      // arquivo grande vai em partes pequenas (cada uma com o cabeçalho): cabe na mensagem da rede e dá para mostrar o progresso
      const texto = await textoCsv(f);
      const partes = partesCsv(texto, 40000);
      const total = partes.reduce((s, p) => s + Math.max(0, p.split('\n').filter(l => l.trim()).length - 1), 0);
      let importados = 0, novos = 0, repetidos = 0, invalidas = 0, feitas = 0, modo = 'pagamentos';
      prog.hidden = false;
      for (const p of partes) {
        prog.textContent = `Importando… ${feitas.toLocaleString('pt-BR')}/${total.toLocaleString('pt-BR')}`;
        const r = await op('crm_importar', { csv: p, origem: origem.value });
        importados += r.importados || 0; novos += r.clientes_novos || 0; repetidos += r.repetidos || 0; invalidas += r.invalidas || 0; modo = r.modo || modo;
        feitas += Math.max(0, p.split('\n').filter(l => l.trim()).length - 1);
      }
      fechar();
      const n = x => x.toLocaleString('pt-BR'), cli = modo === 'clientes';
      C.aviso((cli ? (novos === 1 ? '1 cliente importado.' : `${n(novos)} clientes importados.`) : (importados === 1 ? '1 pagamento importado.' : `${n(importados)} pagamentos importados.`)) +
        (repetidos ? (repetidos === 1 ? ' 1 já estava no CRM e foi pulado.' : ` ${n(repetidos)} já estavam no CRM e foram pulados.`) : '') +
        (invalidas ? ` ${invalidas === 1 ? '1 linha ficou' : n(invalidas) + ' linhas ficaram'} de fora (${cli ? 'sem nome nem e-mail' : 'valor ilegível'} ou aspas sem fechar).` : ''));
      T.crmAba = cli ? 'clientes' : 'pagamentos'; C.recarregar();
    }, 'principal')]);
}

// ---------- Loja: apps por categoria, gotas prontas, habilidades e "Seus apps" ----------

const tomApp = n => { let x = 0; for (const ch of n) x = (x * 31 + ch.charCodeAt(0)) % 360; return `hsl(${x} 55% 42%)`; };
const logoApp = a => h('span', { class: 'app-logo', style: 'background:' + tomApp(a.nome) }, a.nome.trim().slice(0, 1).toUpperCase());
const EST_APP = { conectada: ['Conectado', 'verde'], login: ['Precisa entrar', 'laranja'], erro: ['Com erro', 'vermelha'] };

/** Linha compacta: logo, nome com selo, descrição e "＋ Conectar" com contorno (ou o estado). */
function linhaApp(a) {
  return h('div', { class: 'app-linha' }, logoApp(a),
    h('span', { class: 'app-txt' }, h('b', {}, a.nome, a.verificado ? h('span', { class: 'verif', title: 'Oficial: ' + a.verificado }, C.icone('check', 11)) : null), h('small', {}, a.descricao || '')),
    a.conectada ? h('button', { class: 'etiqueta verde etq-bt', title: 'Ver em Seus apps', onclick: () => { T.lojaAba = 'seus'; C.recarregar(); } }, 'Conectado')
      : a.suportado === false ? h('small', { class: 'fraco' }, a.motivo || 'não suportado aqui') : botao('＋ Conectar', () => conectarApp(a), 'secundario'));
}

async function telaLoja() {
  acoes(seletorServidor());
  const r = await op('loja');
  const ir = (aba, cat = null) => () => { T.lojaAba = aba; T.lojaCat = cat; C.recarregar(); };
  const prontasInst = (r.gotas_prontas || []).filter(g => g.instalada);
  const nSeus = (r.conectadas || []).length + prontasInst.length;
  const lado = navLado(
    navItem('loja', 'Apps', null, T.lojaAba === 'apps', ir('apps')),
    navItem('gotas', 'Gotas prontas', null, T.lojaAba === 'gotas', ir('gotas')),
    navItem('brilho', 'Habilidades', null, T.lojaAba === 'habilidades', ir('habilidades')),
    navItem('enviar', 'Canais', null, T.lojaAba === 'canais', ir('canais'), 'Falar com as gotas pelo Telegram'),
    navItem('check', 'Seus apps', nSeus, T.lojaAba === 'seus', ir('seus'), 'Apps conectados e gotas prontas instaladas'),
    ...(r.conectadas || []).slice(0, 8).map(x => h('button', { class: 'lado-bt lado-sub', title: x.nome + ' · ' + (EST_APP[x.estado] || [x.estado])[0], onclick: ir('seus') },
      h('i', { class: 'ponto-est ' + ((EST_APP[x.estado] || [])[1] || '') }), h('span', { class: 'lado-txt' }, x.nome),
      x.estado !== 'conectada' ? h('span', { class: 'lado-n' }, (EST_APP[x.estado] || [x.estado])[0]) : null)),
    navItem('mais', 'Adicionar personalizado', null, T.lojaAba === 'custom', ir('custom')));
  const tit = (t, sub) => h('div', { class: 'loja-tit' }, h('h2', {}, t), sub ? h('p', { class: 'fraco' }, sub) : null);
  const nos = [];

  if (T.lojaAba === 'apps') {
    nos.push(tit('Apps', 'Conecte as ferramentas e os serviços com que suas gotas trabalham.'));
    if (!r.integracoes) nos.push(vazio('As integrações não estão disponíveis neste servidor.'));
    else {
      const busca = h('input', { type: 'search', class: 'loja-busca', placeholder: 'Buscar no catálogo (Notion, Canva, Stripe…)' });
      const corpo = h('div', {});
      const cats = (r.categorias && r.categorias.length ? r.categorias : ['Outros']);
      const porCat = c => r.apps.filter(a => (a.categoria || 'Outros') === c);
      const secoes = () => {
        if (T.lojaCat) {   // "Ver tudo" de uma categoria
          const l = porCat(T.lojaCat);
          return corpo.replaceChildren(h('button', { class: 'link voltar-cat', onclick: ir('apps') }, C.icone('voltar', 14), 'Todos os apps'),
            h('div', { class: 'cat-cab' }, h('h3', {}, T.lojaCat, h('span', { class: 'fraco' }, String(l.length)))), h('div', { class: 'lista-apps' }, ...l.map(linhaApp)));
        }
        const usadas = cats.concat(r.apps.map(a => a.categoria || 'Outros').filter(c => !cats.includes(c)));
        corpo.replaceChildren(...[...new Set(usadas)].map(c => [c, porCat(c)]).filter(([, l]) => l.length).map(([c, l]) =>
          h('section', { class: 'cat-secao' }, h('div', { class: 'cat-cab' }, h('h3', {}, c, h('span', { class: 'fraco' }, String(l.length))),
            l.length > 6 ? h('button', { class: 'link ver-tudo', onclick: ir('apps', c) }, 'Ver tudo', C.icone('seta', 13)) : null),
          h('div', { class: 'lista-apps' }, ...l.slice(0, 6).map(linhaApp)))));
      };
      let vez = 0;
      busca.addEventListener('input', aoDigitar(async () => {
        const minha = ++vez;   // respostas atrasadas de uma busca anterior não sobrescrevem a atual
        if (!busca.value.trim()) return secoes();
        corpo.replaceChildren(h('p', { class: 'fraco' }, 'Buscando…'));
        try {
          const itens = (await op('loja_buscar', { q: busca.value })).itens || [];
          if (minha !== vez) return;
          corpo.replaceChildren(h('div', { class: 'cat-cab' }, h('h3', {}, 'Resultados', h('span', { class: 'fraco' }, String(itens.length)))),
            itens.length ? h('div', { class: 'lista-apps' }, ...itens.map(linhaApp)) : vazio('Nada no catálogo com esse nome.', 'Tente outra palavra ou adicione uma integração personalizada.'));
        } catch (e) { if (minha === vez) corpo.replaceChildren(h('p', { class: 'erro-txt' }, e.message)); }
      }));
      secoes();
      nos.push(h('div', { class: 'loja-barra' }, busca, h('button', { class: 'principal', onclick: ir('custom') }, '＋ Adicionar personalizado')), corpo);
    }
  }
  if (T.lojaAba === 'gotas') {
    nos.push(tit('Gotas prontas', 'Gotas com papel e jeito prontos. Depois de instalar, dá para mudar tudo em Ajustes › Gotas.'),
      h('div', { class: 'lista-apps' }, ...r.gotas_prontas.map(g => h('div', { class: 'app-linha' }, C.bolinha(g.cor, 34, g.roupa, g.forma),
        h('span', { class: 'app-txt' }, h('b', {}, g.nome, h('span', { class: 'fraco papel-loja' }, g.papel)), h('small', { title: g.descricao }, g.descricao)),
        g.instalada ? h('span', { class: 'etiqueta verde' }, 'Instalada')
          : botao('＋ Instalar', async () => { await op('loja_instalar', { tipo: 'gota', id: g.id }); C.aviso(`A ${g.nome} chegou!`); await C.atualizarServidores(); C.recarregar(); }, 'secundario')))));
  }
  if (T.lojaAba === 'habilidades') {
    nos.push(tit('Habilidades', 'Pastas de instruções (SKILL.md) e scripts que ensinam as gotas a fazer tarefas. Ligue cada uma nas gotas que vão usar.'));
    if (r.habilidades_ok === false || !r.habilidades_instaladas) nos.push(h('p', { class: 'fraco' }, 'Este servidor ainda não instala habilidades de fora (atualize a Gota lá). Dá para ligar as do catálogo:'));
    else {
      nos.push(h('div', { class: 'loja-barra' }, h('span', { class: 'fraco pequeno', style: 'flex:1 1 240px' }, 'Instale de um link (GitHub, .zip, SKILL.md), de um arquivo ou criando a partir de uma conversa.'),
        botao('Criar de uma conversa', () => habDaConversa(r.gotas), 'secundario'), botao('＋ Instalar habilidade', () => instalarHab(r.gotas), 'principal')));
      const inst = r.habilidades_instaladas.filter(x => !x.embutida);
      nos.push(h('div', { class: 'cat-cab' }, h('h3', {}, 'Instaladas', h('span', { class: 'fraco' }, String(inst.length)))),
        inst.length ? h('div', { class: 'lista-seus' }, ...inst.map(x => linhaHab(x, r.gotas)))
          : vazio('Nenhuma habilidade instalada ainda.', 'Tente: github.com/anthropics/skills (PDF, planilhas, apresentações…) ou peça para uma gota "transformar em habilidade" o que ela acabou de fazer.', 'gota', 'roxo'));
    }
    nos.push(h('div', { class: 'cat-cab' }, h('h3', {}, 'Jeitos de responder', h('span', { class: 'fraco' }, String(r.habilidades.length)))),
      h('p', { class: 'fraco pequeno' }, 'Vêm com a Gota e valem em toda resposta da gota onde estiverem ligados.'),
      h('div', { class: 'grade' }, ...r.habilidades.map(hb => h('div', { class: 'cartao' }, h('h4', {}, hb.nome), h('p', { class: 'fraco pequeno' }, hb.descricao),
        h('div', { class: 'abas-tela' }, ...r.gotas.map(g => h('button', { class: 'chip-op' + (hb.em.includes(g.id) ? ' sel' : ''), title: hb.em.includes(g.id) ? 'Tirar desta gota' : 'Ligar nesta gota',
          onclick: async () => { try { await op('loja_instalar', { tipo: 'habilidade', id: hb.id, gota: g.id }); C.aviso(`"${hb.nome}" ${hb.em.includes(g.id) ? 'desligado' : 'ligado'} na ${g.nome}.`); C.recarregar(); } catch (e) { C.aviso(e.message); } } }, (hb.em.includes(g.id) ? '✓ ' : '') + g.nome)))))));
  }
  if (T.lojaAba === 'canais') {
    nos.push(tit('Canais', 'Fale com uma gota fora do app. As mensagens chegam e saem por este servidor; só os chats que você vincular são atendidos.'));
    let c = null;
    try { c = await op('canais', { acao: 'estado' }); } catch (e) { nos.push(h('p', { class: 'fraco' }, 'Este servidor ainda não tem canais (atualize a Gota lá).')); }
    if (c) nos.push(cartaoTelegram(c));
  }
  if (T.lojaAba === 'seus') {
    nos.push(tit('Seus apps', 'O que está conectado neste servidor e o que cada gota pode fazer com cada app.'));
    const cs = r.conectadas || [];
    if (!cs.length && !prontasInst.length) nos.push(vazio('Nada conectado ainda.', 'Conecte um app em Apps ou instale uma gota pronta: eles aparecem aqui com o estado de cada um.'));
    if (cs.length) nos.push(h('div', { class: 'cat-cab' }, h('h3', {}, 'Apps conectados', h('span', { class: 'fraco' }, String(cs.length)))),
      h('div', { class: 'lista-seus' }, ...cs.map(x => {
        const [nomeEst, corEst] = EST_APP[x.estado] || [x.estado || '—', ''];
        const nG = Object.keys(x.gotas || {}).length;
        return h('div', { class: 'app-linha' }, logoApp(x),
          h('span', { class: 'app-txt' }, h('b', {}, x.nome, x.verificado ? h('span', { class: 'verif', title: 'Oficial: ' + x.verificado }, C.icone('check', 11)) : null),
            h('small', { title: x.erro || '' }, x.erro || [x.ferramentas ? x.ferramentas + ' ferramentas' : '', nG ? `${nG} gota${nG > 1 ? 's' : ''} com acesso` : 'nenhuma gota com acesso'].filter(Boolean).join(' · '))),
          h('span', { class: 'etiqueta ' + corEst }, nomeEst),
          x.estado !== 'conectada' ? botao('Entrar de novo', () => gerenciarApp(x, 'relogar'), 'secundario') : null,
          botao('Gerenciar', () => gerenciarApp(x, null, r.gotas), 'secundario'));
      })));
    if (prontasInst.length) nos.push(h('div', { class: 'cat-cab' }, h('h3', {}, 'Gotas prontas instaladas', h('span', { class: 'fraco' }, String(prontasInst.length)))),
      h('div', { class: 'lista-seus' }, ...prontasInst.map(g => h('div', { class: 'app-linha' }, C.bolinha(g.cor, 34, g.roupa, g.forma),
        h('span', { class: 'app-txt' }, h('b', {}, g.nome, h('span', { class: 'fraco papel-loja' }, g.papel)), h('small', {}, 'Mude o jeito dela em Ajustes › Gotas.')),
        h('span', { class: 'etiqueta verde' }, 'Instalada')))));
  }
  if (T.lojaAba === 'custom') {
    const nome = h('input', { placeholder: 'Ex.: Meu sistema' }), url = h('input', { placeholder: 'https://… (servidor MCP remoto)' });
    const cabN = h('input', { placeholder: 'Authorization', value: 'Authorization' }), cabV = h('input', { placeholder: 'Token ou chave (opcional)', type: 'password' });
    const cmd = h('input', { placeholder: 'ou um comando local: npx -y pacote-mcp' }), env = h('textarea', { rows: 2, placeholder: 'Variáveis (uma por linha): CHAVE=valor' });
    nos.push(tit('Adicionar personalizado', 'Conecte qualquer servidor MCP pelo endereço ou por um comando. As gotas Claude/ChatGPT passam a usar as ferramentas dele (só leitura até você liberar "Lê e age").'),
      h('div', { class: 'cartao', style: 'max-width:560px' },
      campo('Nome', nome), campo('Endereço (URL)', url), h('div', { class: 'linha' }, campo('Cabeçalho', cabN), campo('Valor', cabV)), campo('Comando', cmd), campo('Variáveis', env),
      h('div', { class: 'linha' }, botao('Adicionar', async () => {
        const x = await op('loja_conectar', { custom: { nome: nome.value, url: url.value, cabecalho_nome: cabN.value, cabecalho_valor: cabV.value, comando: cmd.value, env: env.value } });
        if (x.abrir) C.abrir({ url: x.abrir });
        C.aviso('Integração adicionada.'); T.lojaAba = 'seus'; C.recarregar();
      }, 'principal'))));
  }
  return h('div', { class: 'tela-lado' }, h('div', { class: 'tela-lado-in' }, lado, h('div', { class: 'lado-corpo loja-corpo' }, ...nos)));
}

/** Seus apps › Gerenciar: o que cada gota pode fazer, entrar de novo e desconectar. */
// ----- Canais (Loja): Telegram -----

const EST_TG = { ligado: ['Ligado', 'verde'], sem_token: ['Sem acesso ao token', 'laranja'], erro: ['Com erro', 'vermelha'], parado: ['Pausado', ''], desligado: ['Desligado', ''] };

function cartaoTelegram(c) {
  const t = c.telegram, gs = c.gotas || [];
  const ctx = h('div', { class: 'canal-cartao' });
  // muda o cartão na hora com a resposta do servidor (sem recarregar a Loja inteira), com "…" no botão enquanto espera
  const agir = (txt, cls, rotuloEspera, args, antes) => botao(txt, async ev => {
    if (antes && !antes()) return;
    const b = ev.currentTarget; b.textContent = rotuloEspera; ctx.classList.add('esperando');
    try { const r = await op('canais', args); ctx.replaceWith(cartaoTelegram(r)); }
    finally { b.textContent = txt; ctx.classList.remove('esperando'); }
  }, cls);
  const cab = h('div', { class: 'app-linha' }, h('span', { class: 'app-logo', style: 'background:#229ED9' }, 'T'),
    h('span', { class: 'app-txt' }, h('b', {}, 'Telegram', t.bot ? h('span', { class: 'fraco papel-loja' }, '@' + t.bot) : null),
      h('small', {}, t.bot ? 'Mensagens para o bot vão para a gota escolhida, e a resposta volta no Telegram (com os botões).' : 'Crie um bot no @BotFather (/newbot), copie o token e cole aqui.')),
    t.bot ? h('span', { class: 'etiqueta ' + ((EST_TG[t.estado] || [])[1] || '') }, (EST_TG[t.estado] || [t.estado])[0]) : null);
  ctx.append(cab);
  if (t.erro && t.estado !== 'ligado') ctx.append(h('p', { class: 'erro-txt pequeno' }, t.erro));
  if (!t.bot) {
    const tok = h('input', { type: 'password', autocomplete: 'off', placeholder: '123456789:ABC…' });
    const sg = h('select', {}, ...gs.map(g => h('option', { value: g.id }, g.nome)));
    ctx.append(h('div', { class: 'canal-form' }, campo('Token do bot', tok), campo('Gota que responde', sg),
      h('p', { class: 'fraco pequeno' }, 'O token fica guardado no Cofre (nenhuma gota tem acesso a ele).'),
      botao('Ligar o Telegram', async () => { if (!tok.value.trim()) throw new Error('Cole o token do bot.'); const r = await op('canais', { acao: 'telegram_token', token: tok.value.trim(), gota: sg.value }); tok.value = ''; mostrarCodigoTg(r); }, 'principal')));
    return ctx;
  }
  const sg = h('select', {}, ...gs.map(g => h('option', { value: g.id, selected: g.id === t.gota }, g.nome)));
  sg.addEventListener('change', async () => { try { await op('canais', { acao: 'gota', gota: sg.value }); C.aviso('Pronto: agora a ' + sg.selectedOptions[0].textContent + ' responde no Telegram.'); } catch (e) { C.aviso(e.message); } });
  ctx.append(h('div', { class: 'canal-form' }, campo('Gota que responde', sg)),
    h('div', { class: 'cat-cab' }, h('h3', {}, 'Chats vinculados', h('span', { class: 'fraco' }, String(t.chats.length)))),
    t.chats.length ? h('div', { class: 'lista-seus' }, ...t.chats.map(x => h('div', { class: 'app-linha' }, h('span', { class: 'app-txt' }, h('b', {}, x.nome), h('small', { class: 'fraco' }, 'desde ' + dataCurta(x.t))),
      agir('Desvincular', 'secundario', 'Desvinculando…', { acao: 'desvincular', chat: x.id }))))
      : h('p', { class: 'fraco pequeno' }, 'Nenhum chat ainda. Toque em "Vincular meu Telegram".'),
    h('div', { class: 'linha' },
      botao('Vincular meu Telegram', async () => mostrarCodigoTg(await op('canais', { acao: 'codigo' })), 'principal'),
      agir(t.ativo ? 'Pausar' : 'Ligar', 'secundario', t.ativo ? 'Pausando…' : 'Ligando…', { acao: 'ligar', ativo: !t.ativo }),
      agir('Remover', 'secundario', 'Removendo…', { acao: 'remover' }, () => confirm('Remover o canal do Telegram? O token sai do cofre e os chats são desvinculados.'))));
  return ctx;
}

function mostrarCodigoTg(r) {
  dialogo('Vincular o Telegram', [h('p', {}, 'No Telegram, abra o bot ', h('b', {}, '@' + r.bot), ' e mande este código (vale 10 minutos):'),
    h('div', { class: 'canal-codigo' }, r.codigo),
    r.link ? h('p', {}, h('a', { href: r.link, target: '_blank', rel: 'noopener' }, 'Abrir o bot no Telegram'), h('span', { class: 'fraco pequeno' }, ' (o código já vai junto)')) : null,
    h('p', { class: 'fraco pequeno' }, 'Depois de vincular, feche esta janela: o chat aparece na lista.')],
    [botao('Pronto', async ev => { ev.target.closest('.fundo-modal').remove(); C.recarregar(); }, 'principal')]);
}

// ----- Habilidades (Loja): instalar de link/zip/texto/pasta, ligar por gota, atualizar, voltar, editar, criar de uma conversa -----

const ORIGEM_HAB = o => ({ git: 'Git', url: 'Link', zip: 'Arquivo .zip', texto: 'Texto', pasta: 'Pasta', gota: 'Gota' })[o.tipo] || o.tipo || '?';
const dominio = u => { try { return new URL(u).hostname.replace(/^www\./, ''); } catch { return ''; } };

function chipsGotas(gotas, sel, aoMudar) {
  return h('div', { class: 'abas-tela' }, ...gotas.map(g => h('button', { class: 'chip-op' + (sel.includes(g.id) ? ' sel' : ''), title: sel.includes(g.id) ? 'Desligar nesta gota' : 'Ligar nesta gota',
    onclick: () => aoMudar(g.id, !sel.includes(g.id)) }, (sel.includes(g.id) ? '✓ ' : '') + g.nome)));
}

function linhaHab(x, gotas) {
  const origem = ORIGEM_HAB(x.origem) + (x.origem.valor && /^https?:/.test(x.origem.valor) ? ' · ' + dominio(x.origem.valor) : '');
  const ligar = async (gid, sim) => {
    try {
      await op('habilidade', { acao: 'ligar', id: x.id, gota: gid, sim });
      const g = gotas.find(y => y.id === gid);
      C.aviso(`"${x.titulo}" ${sim ? 'ligada' : 'desligada'} na ${g ? g.nome : 'gota'}.`);
      C.recarregar();
    } catch (e) { C.aviso(e.message); }
  };
  const mais = ev => popover(ev.currentTarget,
    h('button', { class: 'menu-linha', onclick: ev => { ev.target.closest('.pop-tela')._fechar(); verHab(x).catch(e => C.aviso(e.message)); } }, C.icone('editar', 15), 'Ver e editar'),
    ['git', 'url', 'pasta', 'gota'].includes(x.origem.tipo) ? h('button', { class: 'menu-linha', onclick: ev => { ev.target.closest('.pop-tela')._fechar(); atualizarHab(x); } }, C.icone('reiniciar', 15), 'Procurar atualização') : null,
    x.tem_anterior ? h('button', { class: 'menu-linha', onclick: async ev => { ev.target.closest('.pop-tela')._fechar(); try { await op('habilidade', { acao: 'voltar', id: x.id }); C.aviso('Voltei para a versão anterior.'); C.recarregar(); } catch (e) { C.aviso(e.message); } } }, C.icone('voltar', 15), 'Voltar à versão anterior') : null,
    h('button', { class: 'menu-linha perigo', onclick: async ev => { ev.target.closest('.pop-tela')._fechar(); if (!confirm(`Remover a habilidade "${x.titulo}"? As gotas deixam de usá-la.`)) return; try { await op('habilidade', { acao: 'remover', id: x.id }); C.recarregar(); } catch (e) { C.aviso(e.message); } } }, C.icone('lixo', 15), 'Remover'));
  return h('div', { class: 'seu-app hab-linha' },
    h('div', { class: 'app-linha' }, h('span', { class: 'app-logo hab-logo', style: 'background:' + tomApp(x.id) }, x.icone || C.icone('brilho', 18)),
      h('span', { class: 'app-txt' }, h('b', {}, x.titulo, x.versao ? h('span', { class: 'etiqueta' }, 'v' + x.versao) : null,
        x.scripts.length ? h('span', { class: 'etiqueta laranja', title: x.scripts.join('\n') }, x.scripts.length + ' script' + (x.scripts.length > 1 ? 's' : '')) : null),
        h('small', { title: x.descricao }, x.descricao), h('small', { class: 'fraco' }, `${origem} · revisão ${x.revisao}` + (x.commit ? ' · ' + x.commit.slice(0, 7) : '') + ' · ' + dataCurta(x.atualizada_em))),
      h('button', { class: 'redondo', title: 'Mais opções', 'aria-label': 'Mais opções', onclick: mais }, C.icone('mais-h', 18))),
    chipsGotas(gotas, x.gotas, ligar));
}

async function verHab(x) {
  const r = await op('habilidade', { acao: 'ver', id: x.id });
  const txt = h('textarea', { class: 'hab-texto', spellcheck: 'false' }); txt.value = r.texto;
  const deFora = ['git', 'url', 'pasta'].includes((x.origem || {}).tipo);
  const fechar = dialogo(x.titulo, [
    r.arquivos.length > 1 ? h('details', {}, h('summary', { class: 'pequeno' }, `${r.arquivos.length} arquivos`), h('pre', { class: 'pequeno hab-arqs' }, r.arquivos.join('\n'))) : null,
    txt, h('p', { class: 'fraco pequeno' }, 'Salvar cria uma revisão nova; a anterior fica guardada para voltar.'),
    deFora ? h('p', { class: 'fraco pequeno' }, 'Atenção: se depois você usar "Procurar atualização" e atualizar, a versão de quem fez a habilidade substitui as suas edições (a sua fica guardada em "Voltar à versão anterior").') : null], [
    botao('Salvar', async () => { await op('habilidade', { acao: 'editar', id: x.id, texto: txt.value }); fechar(); C.aviso('Habilidade salva.'); C.recarregar(); }, 'principal')]);
}

async function atualizarHab(x) {
  C.aviso('Procurando atualização…');
  const r = await op('habilidade', { acao: 'procurar', id: x.id }).catch(e => { C.aviso(e.message); return null; });
  if (!r) return;
  if (!r.mudou) return C.aviso(r.motivo ? 'Não dá para procurar: ' + r.motivo : 'Já está na versão mais nova.');
  const fechar = dialogo('Atualização de ' + x.titulo, [h('p', {}, `Versão instalada: ${r.versao_atual || '—'} · nova: ${r.info.versao || '—'}`),
    x.revisao > 1 ? h('p', { class: 'fraco pequeno' }, 'Atualizar troca o texto atual (inclusive edições feitas aqui) pela versão nova. A atual fica guardada para voltar.') : null, ...avisosHab(r)], [
    botao('Atualizar', async () => { await op('habilidade', { acao: 'instalar', token: r.token, caminho: r.caminho }); fechar(); C.aviso('Atualizada. A versão anterior ficou guardada.'); C.recarregar(); }, 'principal')]);
}

function avisosHab(p) {
  return [p.avisos && p.avisos.length ? h('div', { class: 'hab-aviso' }, C.icone('alerta', 16), h('div', {}, ...p.avisos.map(a => h('p', {}, a)))) : null,
    h('details', {}, h('summary', { class: 'pequeno' }, (p.arquivos.length === 1 ? '1 arquivo' : p.arquivos.length + ' arquivos') + (p.scripts.length ? ', ' + (p.scripts.length === 1 ? '1 script' : p.scripts.length + ' scripts') : '')), h('pre', { class: 'pequeno hab-arqs' }, p.arquivos.join('\n')))];
}

/** "github.com/dono/repo" (sem https://, como a dica da tela) vira "https://github.com/dono/repo". */
const linkComEsquema = v => { v = String(v || '').trim(); return v && !/^[a-z][a-z0-9+.-]*:\/\//i.test(v) && /^(www\.)?[a-z0-9-]+(\.[a-z0-9-]+)+(\/|$)/i.test(v) ? 'https://' + v : v; };

const lerB64 = f => new Promise((ok, erro) => { const fr = new FileReader(); fr.onload = () => ok(String(fr.result).split(',')[1] || ''); fr.onerror = () => erro(new Error('não consegui ler o arquivo')); fr.readAsDataURL(f); });

function instalarHab(gotas) {
  let aba = 'link';
  const corpo = h('div', { class: 'hab-inst' });
  const link = h('input', { type: 'text', inputmode: 'url', autocapitalize: 'off', spellcheck: 'false', placeholder: 'https://github.com/dono/repositorio  ou link de um .zip / SKILL.md' });
  const arq = h('input', { type: 'file', accept: '.zip,.md,application/zip,text/markdown' });
  const texto = h('textarea', { class: 'hab-texto', placeholder: '---\nname: minha-habilidade\ndescription: O que faz e quando usar\n---\n\nInstruções…' });
  const pasta = h('input', { type: 'text', placeholder: '/home/voce/minhas-habilidades/relatorio' });
  const abas = h('div', { class: 'abas-tela' });
  const desenhar = () => {
    abas.replaceChildren(...[['link', 'Link'], ['arquivo', 'Arquivo'], ['texto', 'Colar texto'], ['pasta', 'Pasta']].map(([k, n]) => h('button', { class: 'chip-op' + (aba === k ? ' sel' : ''), onclick: () => { aba = k; desenhar(); } }, n)));
    corpo.replaceChildren(aba === 'link' ? campo('Link', link) : aba === 'arquivo' ? campo('Arquivo .zip ou SKILL.md', arq) : aba === 'texto' ? campo('SKILL.md', texto)
      : h('div', {}, campo('Pasta neste servidor', pasta), h('p', { class: 'fraco pequeno' }, 'Só funciona quando a janela está no mesmo computador do servidor.')));
  };
  desenhar();
  const fechar = dialogo('Instalar habilidade', [abas, corpo, h('p', { class: 'fraco pequeno' }, 'Primeiro você vê o que tem dentro; nada é instalado antes de confirmar.')], [
    botao('Ver o que tem dentro', async () => {
      let fonte;
      if (aba === 'link') { if (!link.value.trim()) throw new Error('Cole o link.'); link.value = linkComEsquema(link.value); fonte = { tipo: 'url', valor: link.value }; }
      else if (aba === 'arquivo') {
        const f = arq.files[0]; if (!f) throw new Error('Escolha o arquivo.');
        if (/\.md$/i.test(f.name)) fonte = { tipo: 'texto', valor: await f.text() };
        else { if (f.size > 180000 && T.serv !== 'local') throw new Error('Arquivo grande demais para mandar a outro aparelho: use um link.'); fonte = { tipo: 'zip', valor: await lerB64(f), nome: f.name }; }
      } else if (aba === 'texto') fonte = { tipo: 'texto', valor: texto.value };
      else fonte = { tipo: 'pasta', valor: pasta.value.trim() };
      const p = await op('habilidade', { acao: 'previa', fonte });
      fechar(); previaHab(p, gotas);
    }, 'principal')]);
}

function previaHab(p, gotas, gotasSel) {
  if (p.varias) {
    const linhas = p.varias.map(v => {
      const el = h('div', { class: 'app-linha' }, h('span', { class: 'app-txt' }, h('b', {}, v.titulo, v.ja ? h('span', { class: 'etiqueta verde' }, 'instalada') : null), h('small', { title: v.descricao }, v.descricao)),
        botao('Escolher', async () => { const q = await op('habilidade', { acao: 'previa', token: p.token, caminho: v.caminho }); fechar(); previaHab(q, gotas, gotasSel); }, 'secundario'));
      el._busca = (v.titulo + ' ' + v.caminho + ' ' + v.descricao).toLowerCase();
      return el;
    });
    const nada = h('p', { class: 'fraco pequeno', style: 'display:none' }, 'Nenhuma habilidade com esse nome.');
    const busca = h('input', { type: 'search', placeholder: 'Buscar (ex.: pdf, planilha, apresentação)…', class: 'hab-busca' });
    busca.addEventListener('input', () => {
      const q = busca.value.trim().toLowerCase(); let n = 0;
      for (const el of linhas) { const ok = !q || el._busca.includes(q); el.style.display = ok ? '' : 'none'; n += ok ? 1 : 0; }
      nada.style.display = n ? 'none' : '';
    });
    const fechar = dialogo('Escolha a habilidade', [h('p', { class: 'fraco pequeno' }, `Achei ${p.varias.length} habilidades aí. Os nomes e as descrições vêm de quem fez cada uma (às vezes em inglês).`),
      p.varias.length > 6 ? busca : null, h('div', { class: 'lista-apps hab-varias' }, ...linhas), nada]);
    if (p.varias.length > 6) setTimeout(() => busca.focus(), 50);
    return;
  }
  const i = p.info;
  let sel = gotasSel || gotas.filter(g => ['claude', 'codex', 'auto'].includes(g.provedor)).map(g => g.id).slice(0, 1);
  const chips = h('div', {});
  const des = () => chips.replaceChildren(chipsGotas(gotas, sel, (gid, sim) => { sel = sim ? [...sel, gid] : sel.filter(x => x !== gid); des(); }),
    sel.length ? null : h('p', { class: 'aviso-hab pequeno' }, 'Nenhuma gota marcada: a habilidade fica instalada, mas desligada em todas. Dá para ligar depois na lista.'));
  // "Complete terms in LICENSE.txt" e parecidos: a licença está num arquivo da habilidade
  const arqLic = i.licenca && /licen[sc]e|terms/i.test(i.licenca) && i.licenca.length > 16 ? ((i.licenca.match(/[\w.-]*licen[sc]e[\w.-]*/i) || ['LICENSE'])[0]) : '';
  const licenca = !i.licenca ? '' : arqLic ? 'licença no arquivo ' + arqLic : 'licença ' + i.licenca;
  des();
  const fechar = dialogo(i.titulo, [
    h('p', {}, i.descricao),
    h('p', { class: 'fraco pequeno' }, [i.versao ? 'versão ' + i.versao : 'sem versão', licenca, p.origem.commit ? 'commit ' + p.origem.commit.slice(0, 7) : '',
      p.ja ? `já instalada (revisão ${p.ja.revisao}${p.ja.hash === p.hash ? ', igual' : ': esta substitui'})` : ''].filter(Boolean).join(' · ')),
    ...avisosHab(p),
    h('details', {}, h('summary', { class: 'pequeno' }, 'Instruções (SKILL.md)'), h('pre', { class: 'pequeno hab-arqs' }, i.corpo.slice(0, 6000))),
    h('p', { class: 'pequeno' }, 'Ligar nas gotas:'), chips], [
    botao('Instalar', async () => { const r = await op('habilidade', { acao: 'instalar', token: p.token, caminho: p.caminho, gotas: sel }); fechar(); C.aviso(r.igual ? 'Já estava instalada (sem mudanças).' : `Habilidade "${r.titulo}" instalada` + (sel.length ? '.' : ', desligada em todas as gotas.')); T.lojaAba = 'habilidades'; C.recarregar(); }, 'principal')]);
}

function habDaConversa(gotas) {
  const sg = h('select', {}, ...gotas.map(g => h('option', { value: g.id }, g.nome)));
  const pedido = h('input', { type: 'text', placeholder: 'Opcional: o que a habilidade deve fazer (ex.: "o relatório semanal de vendas")' });
  const n = h('select', {}, ...[[20, 'últimas 20 mensagens'], [40, 'últimas 40'], [100, 'últimas 100']].map(([v, t]) => h('option', { value: v, selected: v === 40 }, t)));
  const fechar = dialogo('Criar habilidade de uma conversa', [h('p', { class: 'fraco pequeno' }, 'A gota lê a conversa e escreve um passo a passo reutilizável (sem senhas nem dados pessoais). Você revisa antes de instalar.'),
    campo('Conversa com', sg), campo('Quanto da conversa', n), campo('Foco', pedido)], [
    botao('Escrever rascunho', async ev => {
      const b = ev.currentTarget; const t0 = b.textContent;
      const { trabalho } = await op('habilidade', { acao: 'da_conversa', gota: sg.value, n: +n.value, pedido: pedido.value });
      let r;
      for (let k = 0; k < 200; k++) {
        b.textContent = 'Escrevendo… ' + (k * 2) + 's';
        await new Promise(ok => setTimeout(ok, 2000));
        r = await op('habilidade', { acao: 'trabalho', trabalho });
        if (r.estado !== 'rodando') break;
      }
      b.textContent = t0;
      if (r.estado === 'erro') throw new Error(r.erro);
      if (r.estado !== 'pronto') throw new Error('Demorou demais; tente de novo.');
      fechar();
      const txt = h('textarea', { class: 'hab-texto', spellcheck: 'false' }); txt.value = r.texto;
      const f2 = dialogo('Rascunho da habilidade', [h('p', { class: 'fraco pequeno' }, 'Revise e ajuste à vontade.'), txt], [
        botao('Continuar', async () => { const p = await op('habilidade', { acao: 'previa', fonte: { tipo: 'texto', valor: txt.value } }); f2(); previaHab(p, gotas, [sg.value]); }, 'principal')]);
    }, 'principal')]);
}

async function gerenciarApp(x, acao, gotas = []) {
  const fazer = (ac, extra = {}) => op('loja_gerenciar', Object.assign({ id: x.id, acao: ac }, extra));
  if (acao === 'relogar') {
    try { const r = await fazer('relogar'); if (r.abrir) { C.abrir({ url: r.abrir }); C.aviso('Termine o login no navegador.'); } } catch (e) { C.aviso(e.message); }
    return;
  }
  const MODOS = [['nao', 'Sem acesso'], ['ler', 'Só lê'], ['agir', 'Lê e age']];
  const linhas = gotas.map(g => h('div', { class: 'opcao-linha' }, h('span', { class: 'opcao-txt' }, h('b', {}, g.nome)),
    h('select', { class: 'curto-cfg', onchange: async ev => { try { await fazer('permissao', { gota: g.id, modo: ev.target.value }); C.aviso('Salvo.'); } catch (e) { C.aviso(e.message); } } },
      ...MODOS.map(([k, n]) => h('option', { value: k, selected: ((x.gotas || {})[g.id] || 'nao') === k }, n)))));
  const fechar = dialogo(x.nome, [
    h('p', { class: 'fraco pequeno' }, [(EST_APP[x.estado] || [x.estado])[0], x.ferramentas ? x.ferramentas + ' ferramentas' : '', x.resumo].filter(Boolean).join(' · ')),
    x.erro ? h('p', { class: 'erro-txt pequeno' }, x.erro) : null,
    h('div', { class: 'cfg-sec' }, 'O que cada gota pode fazer'),
    linhas.length ? h('div', { class: 'cfg-grupo' }, ...linhas) : h('p', { class: 'fraco pequeno' }, 'Nenhuma gota deste servidor usa integrações.')].filter(Boolean), [
    x.estado !== 'conectada' ? botao('Entrar de novo', () => gerenciarApp(x, 'relogar')) : null,
    botao('Desconectar', async () => {
      if (!confirm(`Desconectar ${x.nome}? As gotas deixam de usar este app.`)) return;
      await fazer('remover'); fechar(); C.aviso(`${x.nome} desconectado.`); C.recarregar();
    }, 'link perigo-txt'),
    botao('Pronto', () => { fechar(); C.recarregar(); }, 'principal')].filter(Boolean));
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

// ---------- Cofre: senhas, logins, chaves e tokens que as gotas usam sem ver ----------
// Os valores ficam no cérebro do servidor escolhido (trancados). A tela só recebe um valor quando a pessoa pede para ver
// ou copiar (e isso entra na atividade do cofre). As gotas usam {{cofre:nome}} nos comandos.

const TIPOS_COFRE = {
  login: ['Senhas', 'cadeado', [['site', 'Site', 0], ['usuario', 'Usuário ou e-mail', 0], ['senha', 'Senha', 1], ['totp', 'Código 2FA (chave ou otpauth://)', 1], ['obs', 'Observações', 2]]],
  api: ['Chaves de API', 'chave', [['servico', 'Serviço', 0], ['chave', 'Chave', 1], ['obs', 'Observações', 2]]],
  token: ['Tokens', 'raio', [['servico', 'Serviço', 0], ['token', 'Token', 1], ['obs', 'Observações', 2]]],
  nota: ['Notas seguras', 'documento', [['nota', 'Nota', 2]]],
  cartao: ['Cartões', 'dinheiro', [['titular', 'Nome no cartão', 0], ['numero', 'Número', 1], ['validade', 'Validade (MM/AA)', 0], ['cvv', 'CVV', 1], ['obs', 'Observações', 2]]],
  ssh: ['Servidores (SSH)', 'servidor', [['host', 'Endereço', 0], ['porta', 'Porta', 0], ['usuario', 'Usuário', 0], ['senha', 'Senha', 1], ['chave_privada', 'Chave privada', 2], ['obs', 'Observações', 2]]],
};
const NOME_TIPO = { login: 'Senha / login', api: 'Chave de API', token: 'Token', nota: 'Nota segura', cartao: 'Cartão', ssh: 'Servidor (SSH)' };
const FORCA = [['muito fraca', 'vermelha'], ['fraca', 'vermelha'], ['razoável', 'laranja'], ['boa', 'verde'], ['forte', 'verde']];
const opCofre = (acao, args = {}) => op('cofre', Object.assign({ acao }, args));
let limparCopia = 0;

/** Copia e apaga da área de transferência depois de 30 s (se ainda for o mesmo valor). */
async function copiarSegredo(v, oque = 'Copiado') {
  try { await navigator.clipboard.writeText(v); } catch { return C.aviso('Não consegui copiar (o navegador bloqueou).'); }
  C.aviso(oque + '. Sai da área de transferência em 30 s.');
  clearTimeout(limparCopia);
  limparCopia = setTimeout(async () => { try { if (document.hasFocus() && await navigator.clipboard.readText() === v) await navigator.clipboard.writeText(''); } catch {} }, 30000);
}

const qtdC = (n, um, varios) => n === 1 ? '1 ' + um : n + ' ' + varios;

/** Janela com campos escondidos (PIN, senhas), no lugar do prompt() do navegador, que mostra o que se digita.
 *  campos: [{ rotulo, nome, dica }]. validar(v) devolve o erro ('' = ok); aviso(v) mostra um alerta sem impedir.
 *  Devolve { nome: valor } ou null (fechou). */
function pedirSegredos(titulo, texto, campos, { validar, aviso, botaoTxt = 'Confirmar' } = {}) {
  return new Promise(res => {
    const ents = {};
    const msg = h('p', { class: 'erro-txt pequeno' }), av = h('p', { class: 'laranja-txt pequeno' });
    let feito = false;
    const valores = () => Object.fromEntries(Object.entries(ents).map(([k, i]) => [k, i.value]));
    const ir = () => { const v = valores(); const e = validar ? validar(v) : ''; if (e) { msg.textContent = e; return; } feito = true; fechar(); res(v); };
    const linhas = campos.map((c, i) => {
      const inp = h('input', { type: 'password', autocomplete: 'off', maxlength: 128, placeholder: c.dica || '', spellcheck: false });
      ents[c.nome] = inp;
      inp.addEventListener('keydown', ev => { if (ev.key !== 'Enter') return; ev.preventDefault(); const prox = Object.values(ents)[i + 1]; prox ? prox.focus() : ir(); });
      inp.addEventListener('input', () => { msg.textContent = ''; av.textContent = aviso ? aviso(valores()) : ''; });
      return h('label', { class: 'cofre-campo' }, c.rotulo, inp);
    });
    const fechar = dialogo(titulo, [texto ? h('p', { class: 'fraco pequeno' }, texto) : null, ...linhas, av, msg].filter(Boolean), [botao(botaoTxt, async () => ir(), 'principal')]);
    const primeiro = Object.values(ents)[0];
    const obs = new MutationObserver(() => { if (!primeiro.isConnected) { obs.disconnect(); if (!feito) res(null); } });
    obs.observe(document.body, { childList: true });
    setTimeout(() => primeiro.focus(), 50);
  });
}

function pedirPin(titulo = 'PIN do cofre', texto = 'Para ver ou copiar com o PIN ligado, confirme o PIN do cofre.') {
  return pedirSegredos(titulo, texto, [{ rotulo: 'PIN', nome: 'pin' }]).then(v => v && v.pin);
}

const PINS_COMUNS = ['1234', '0000', '1111', '1212', '4321', '2580', '6969', '1122', '1010', '123456', '654321', '000000', '111111', '121212', '123123',
  '112233', '159753', '147258', '12345678', '87654321', 'senha', 'password', 'abcd', 'qwerty'];
/** Aviso de PIN fácil de adivinhar ('' = ok). Não impede: a pessoa decide. */
function pinFraco(p) {
  if (!p || p.length < 4) return '';
  const s = p.toLowerCase();
  if (PINS_COMUNS.includes(s) || /^(.)\1+$/.test(s) || /^(..)\1+$/.test(s) || '01234567890123'.includes(s) || '98765432109876'.includes(s) || /^(19|20)\d\d$/.test(s))
    return 'PIN fácil de adivinhar (sequência, repetição ou muito comum). Prefira 6 ou mais números sem padrão, ou uma frase.';
  if (p.length < 6 && /^\d+$/.test(p)) return 'PIN curto: com 6 ou mais caracteres fica bem mais difícil de adivinhar.';
  return '';
}

/** Código 2FA do momento. Com PIN, pede o PIN (o código vale tanto quanto a senha). */
async function codigoTotp(it, pin) {
  if (pin == null && T.cofre && T.cofre.tem_pin) { pin = await pedirPin('PIN do cofre', 'Para ver o código 2FA com o PIN ligado, confirme o PIN do cofre.'); if (pin == null) return null; }
  return Object.assign(await opCofre('totp', { id: it.id, pin: pin || '' }), { pin: pin || '' });
}

/** Busca os valores de um item (pede o PIN se precisar). */
async function revelar(it, motivo = 'ver') {
  let pin = '';
  if (T.cofre && T.cofre.tem_pin) { pin = await pedirPin(); if (pin == null) return null; }
  try { return await opCofre('item', { id: it.id, revelar: true, pin, motivo }); } catch (e) { C.aviso(e.message); return null; }
}

function principal(it) { return it.tipo === 'ssh' ? (it.tem.includes('senha') ? 'senha' : 'chave_privada') : (TIPOS_COFRE[it.tipo][2].find(c => c[2] && c[0] !== 'totp') || [])[0]; }
function subtitulo(it) {
  const c = it.campos || {};
  if (it.tipo === 'login') return [c.usuario, (c.site || '').replace(/^https?:\/\//, '').replace(/\/.*$/, '')].filter(Boolean).join(' · ');
  if (it.tipo === 'ssh') return [c.usuario && c.host ? c.usuario + '@' + c.host : c.host, c.porta && c.porta !== '22' ? 'porta ' + c.porta : ''].filter(Boolean).join(' · ');
  if (it.tipo === 'cartao') return [c.titular, c.validade].filter(Boolean).join(' · ');
  return c.servico || NOME_TIPO[it.tipo];
}

const ehCentral = () => !!(T.cofre && T.cofre.central && T.cofre.central.modo === 'central');
const ONDE_TXT = { local: 'Só neste servidor', todos: 'Em todos os meus aparelhos', escolhidos: 'Em servidores escolhidos' };

/** Onde o item fica, em palavras ("Só no PC", "Em todos os meus aparelhos", "No PC e na VPS", "No cofre central (VPS)"). */
function ondeResumo(it) {
  const c = (T.cofre || {}).central || {};
  if (ehCentral()) return 'No cofre central (' + (c.casa_nome || 'outro servidor') + ')';
  if (it.onde === 'todos') return 'Em todos os meus aparelhos';
  const nomes = Object.fromEntries((T.cofreServs || []).map(s => [s.id, s.nome]));
  if (it.onde === 'escolhidos') return 'Em: ' + (it.servidores || []).map(i => nomes[i] || 'servidor removido').join(', ');
  return 'Só no ' + (T.cofreEuNome || 'servidor daqui');
}
function usoResumo(it) {
  if (it.uso === 'nenhuma') return 'só eu vejo';
  if (it.uso === 'todas' || (it.gotas || []).includes('*')) return 'todas as gotas';
  const n = (it.gotas || []).length;
  return n ? `${n} gota${n > 1 ? 's' : ''}` : 'nenhuma gota liberada (pede aprovação)';
}
function seloOnde(it) {
  if (ehCentral()) return h('span', { class: 'etiqueta selo-central', title: ondeResumo(it) }, C.icone('servidor', 11), ' Central');
  if (it.onde && it.onde !== 'local') return h('span', { class: 'etiqueta selo-compart', title: ondeResumo(it) }, C.icone('rede', 11), ' Compartilhado');
  return h('span', { class: 'etiqueta selo-local', title: ondeResumo(it) }, 'Local');
}

async function telaCofre() {
  let e;
  try { e = T.cofre = await opCofre('estado'); } catch (x) { acoes(seletorServidor()); return vazio('O cofre não está disponível neste servidor.', x.message); }
  const central = e.central && e.central.modo === 'central';
  const seletor = central ? h('span', { class: 'etiqueta selo-central cofre-chip', title: 'Cofre central: ' + (e.central.sou_casa ? 'este servidor' : e.central.casa_nome) + '. Todos os servidores usam o mesmo cofre.' },
    C.icone('servidor', 12), h('span', { class: 'cofre-chip-txt' }, h('span', { class: 'cofre-chip-pre' }, 'Cofre central: '), e.central.sou_casa ? 'este servidor' : e.central.casa_nome)) : seletorServidor();
  if (e.erro_central) { acoes(seletor); return h('div', { class: 'cofre-tranca' }, h('span', { class: 'cofre-ic grande' }, C.icone('servidor', 30)), h('h2', {}, 'Cofre central fora do ar'), h('p', { class: 'fraco' }, e.erro_central),
    e.aqui_esperando ? h('p', { class: 'pequeno laranja-txt' }, `${qtdC(e.aqui_esperando, 'item deste servidor esperando', 'itens deste servidor esperando')} para ir ao cofre central.`) : null,
    h('div', { class: 'linha', style: 'justify-content:center' }, botao('Tentar de novo', () => C.recarregar(), 'principal'), botao('Onde fica o cofre', () => ondeFicaCofre(e)))); }
  if (e.trancado) { acoes(seletor); return destrancarCofre(e); }
  const busca = h('input', { type: 'search', class: 'busca-tela busca-cofre', placeholder: 'Buscar no cofre', value: T.cofreBusca || '' });
  busca.addEventListener('input', () => { T.cofreBusca = busca.value; desenhar(); });
  acoes(seletor, busca, botaoIc('mais', 'Novo', () => editarItem(null), 'principal cofre-novo'));
  const r = await opCofre('listar');
  T.cofreGotas = r.gotas || [];
  T.cofreServs = r.servidores || [];
  T.cofreEu = r.eu || 'local'; T.cofreEuNome = r.eu_nome || ''; T.cofreTemPin = !!r.tem_pin;
  const itens = r.itens || [];
  const aba = T.cofreAba || '';
  const ir = a => () => { T.cofreAba = a; C.recarregar(); };
  const n = t => itens.filter(x => x.tipo === t).length;
  const fracas = itens.filter(x => x.tipo === 'login' && (x.forca != null && x.forca < 2 || x.repetida));
  const lado = navLado(
    navItem('cofre', 'Tudo', itens.length, aba === '', ir('')),
    ...Object.entries(TIPOS_COFRE).map(([t, [nome, ic]]) => n(t) || aba === t ? navItem(ic, nome, n(t), aba === t, ir(t)) : null),
    navTit('Cofre'),
    e.pedidos && e.pedidos.length ? navItem('sino', 'Pedidos das gotas', e.pedidos.length, aba === 'pedidos', ir('pedidos')) : null,
    fracas.length ? navItem('alerta', 'Senhas fracas', fracas.length, aba === 'fracas', ir('fracas'), 'Fracas ou repetidas em mais de um site') : null,
    navItem('relogio', 'Atividade', null, aba === 'atividade', ir('atividade'), 'Quem usou o quê, quando e para quê'),
    navItem('config', 'Ajustes', null, aba === 'ajustes', ir('ajustes'), 'Onde fica o cofre, PIN, trancar sozinho, importar, exportar, compartilhar'));
  const corpo = h('div', { class: 'lado-corpo cofre' });
  function desenhar() {
    if (aba === 'atividade') return atividadeCofre(corpo);
    if (aba === 'ajustes') return ajustesCofre(corpo, e);
    if (aba === 'pedidos') return pedidosCofre(corpo, e.pedidos || []);
    const q = (T.cofreBusca || '').toLowerCase();
    const l = (aba === 'fracas' ? fracas : itens.filter(x => !aba || x.tipo === aba)).filter(x => !q || [x.titulo, x.nome, ...Object.values(x.campos || {}), ...(x.tags || [])].join(' ').toLowerCase().includes(q));
    const tit = h('div', { class: 'loja-tit' }, h('h2', {}, aba === 'fracas' ? 'Senhas fracas ou repetidas' : aba ? TIPOS_COFRE[aba][0] : 'Cofre'),
      h('p', { class: 'fraco' }, aba === 'fracas' ? 'Troque estas senhas no site e atualize aqui (use “Gerar” para criar uma forte).'
        : 'Suas gotas usam o que está aqui sem ver os valores: elas escrevem {{cofre:nome}} e a Gota troca na hora, escondendo o valor nas respostas.'),
      central ? h('p', { class: 'pequeno cofre-onde' }, C.icone('servidor', 13), e.central.sou_casa ? ' Este servidor é o cofre central: as gotas dos outros servidores pedem para cá a cada uso (nada fica guardado lá).'
        : ` Cofre central no ${e.central.casa_nome}: os itens ficam só lá; este servidor pede cada uso pela rede trancada.`) : null);
    if (e.modo_pedido) tit.append(cartaoModoPedido(e.modo_pedido));
    if (!itens.length) return corpo.replaceChildren(tit, vazio('O cofre está vazio.', 'Guarde senhas, chaves de API, tokens e servidores. Ou importe do Chrome, Bitwarden ou 1Password em Ajustes.', 'gota', 'grafite'),
      h('div', { class: 'linha', style: 'justify-content:center' }, botaoIc('mais', 'Guardar o primeiro', () => editarItem(null), 'principal'), botao('Importar', () => { T.cofreAba = 'ajustes'; C.recarregar(); })));
    corpo.replaceChildren(tit, l.length ? h('div', { class: 'cofre-lista' }, ...l.map(linhaCofre)) : h('p', { class: 'fraco' }, 'Nada com essa busca.'));
  }
  desenhar();
  return h('div', { class: 'tela-lado cofre-tela' }, h('div', { class: 'tela-lado-in' }, lado, corpo));
}

function linhaCofre(it) {
  const [, ic] = TIPOS_COFRE[it.tipo] || ['', 'cadeado'];
  const nG = (it.gotas || []).includes('*') ? null : (it.gotas || []).length;
  const selos = [
    it.pendente ? h('span', { class: 'etiqueta laranja', title: 'Veio do chat: guarde ou apague (some em 24 h)' }, 'do chat') : seloOnde(it),
    it.uso === 'nenhuma' ? h('span', { class: 'etiqueta', title: 'Nenhuma gota pode usar' }, 'só eu') : null,
    it.aprovar ? h('span', { class: 'etiqueta', title: 'Pede a sua aprovação a cada uso' }, C.icone('cadeado', 11), ' aprovação') : null,
    nG != null && it.uso !== 'nenhuma' ? h('span', { class: 'etiqueta', title: 'Só algumas gotas podem usar' }, nG ? `${nG} gota${nG > 1 ? 's' : ''}` : 'nenhuma gota') : null,
    it.forca != null && it.forca < 2 ? h('span', { class: 'etiqueta vermelha' }, 'fraca') : null,
    it.repetida ? h('span', { class: 'etiqueta laranja', title: 'A mesma senha está em outro item' }, 'repetida') : null,
  ].filter(Boolean);
  const copiar = async ev => {
    ev.stopPropagation();
    const r = await revelar(it, 'copiar'); if (!r) return;
    const v = (r.segredos || {})[principal(it)]; if (v) copiarSegredo(v, 'Copiado');
  };
  const linha = h('div', { class: 'cofre-linha', tabindex: 0, onclick: () => editarItem(it), onkeydown: ev => { if (ev.key === 'Enter') editarItem(it); } },
    h('span', { class: 'cofre-ic tipo-' + it.tipo }, C.icone(ic, 16)),
    h('span', { class: 'app-txt' }, h('b', {}, it.titulo, h('code', { class: 'cofre-marca', title: 'Marcador que as gotas usam' }, `{{cofre:${it.nome}}}`)),
      h('small', {}, subtitulo(it) || NOME_TIPO[it.tipo], it.usado ? ' · usado ' + dataCurta(it.usado) : ''),
      h('small', { class: 'cofre-compart' }, ondeResumo(it) + ' · ' + usoResumo(it))),
    h('span', { class: 'cofre-selos' }, ...selos),
    it.tem.includes('totp') ? h('button', { class: 'mini-bt', title: 'Copiar o código 2FA', onclick: async ev => { ev.stopPropagation(); try { const x = await codigoTotp(it); if (x) copiarSegredo(x.codigo, `Código ${x.codigo} copiado (vale mais ${x.resta} s)`); } catch (e) { C.aviso(e.message); } } }, C.icone('relogio', 14)) : null,
    it.tipo === 'login' && it.campos.usuario ? h('button', { class: 'mini-bt', title: 'Copiar o usuário', onclick: ev => { ev.stopPropagation(); navigator.clipboard.writeText(it.campos.usuario).then(() => C.aviso('Usuário copiado.')); } }, C.icone('pessoa', 14)) : null,
    principal(it) && it.tem.length ? h('button', { class: 'mini-bt', title: 'Copiar ' + (it.tipo === 'login' ? 'a senha' : 'o valor'), onclick: copiar }, C.icone('copiar', 14)) : null);
  return linha;
}

function destrancarCofre(e) {
  const pin = h('input', { type: 'password', autocomplete: 'off', placeholder: 'PIN do cofre', maxlength: 128 });
  const msg = h('p', { class: 'erro-txt pequeno' }, e.bloqueado ? `Muitas tentativas erradas: espere ${e.bloqueado} s.` : '');
  const ir = async () => {
    try { await opCofre('destrancar', { pin: pin.value }); C.recarregar(); }
    catch (x) { msg.textContent = x.message; pin.value = ''; pin.focus(); }
  };
  pin.addEventListener('keydown', ev => { if (ev.key === 'Enter') ir(); });
  setTimeout(() => pin.focus(), 60);
  return h('div', { class: 'cofre-tranca' }, h('span', { class: 'cofre-ic grande' }, C.icone('cadeado', 30)), h('h2', {}, 'Cofre trancado'),
    h('p', { class: 'fraco' }, 'Digite o PIN para abrir. Enquanto estiver trancado, as gotas não conseguem usar nada do cofre.'), pin, msg, botao('Destrancar', ir, 'principal'));
}

/** Gerador de senha. aoUsar(senha) quando chamado do editor. */
function gerador(aoUsar) {
  const tam = h('input', { type: 'range', min: 8, max: 64, value: T.genTam || 20 });
  const sim = h('input', { type: 'checkbox', class: 'alternador', checked: T.genSim !== false });
  const pal = h('input', { type: 'checkbox', class: 'alternador', checked: !!T.genPal });
  const saida = h('code', { class: 'cofre-gerada' }, '…'), rot = h('span', { class: 'fraco pequeno' });
  let atual = '';
  const gerar = async () => {
    T.genTam = +tam.value; T.genSim = sim.checked; T.genPal = pal.checked;
    tam.disabled = tam.hidden = sim.disabled = pal.checked;   // frase de palavras: sempre 5 palavras e um número (tamanho e símbolos não valem; sem a barra o texto não quebra palavra por palavra)
    rot.textContent = pal.checked ? '5 palavras e um número (o tamanho não muda)' : tam.value + ' caracteres';
    try { atual = (await opCofre('gerar', { tamanho: +tam.value, simbolos: sim.checked, palavras: pal.checked })).senha; saida.textContent = atual; } catch (e) { saida.textContent = e.message; }
  };
  [tam, sim, pal].forEach(x => x.addEventListener('input', gerar));
  gerar();
  const fechar = dialogo('Gerar senha forte', [saida,
    h('div', { class: 'opcao-linha' }, h('div', { class: 'opcao-txt' }, h('b', {}, 'Tamanho'), rot), tam),
    h('div', { class: 'opcao-linha' }, h('div', { class: 'opcao-txt' }, h('b', {}, 'Símbolos'), h('small', {}, '!@#$%&*…')), sim),
    h('div', { class: 'opcao-linha' }, h('div', { class: 'opcao-txt' }, h('b', {}, 'Palavras'), h('small', {}, 'fácil de digitar (ex.: chuva-farol-mel-…)')), pal)], [
    botaoIc('refazer', 'Outra', gerar), botaoIc('copiar', 'Copiar', () => copiarSegredo(atual)),
    aoUsar ? botao('Usar esta', () => { aoUsar(atual); fechar(); }, 'principal') : null].filter(Boolean));
}

const DICAS_COFRE = { 'cartao.numero': ['0000 0000 0000 0000', 23], 'cartao.validade': ['MM/AA', 7], 'cartao.cvv': ['3 ou 4 números', 4], 'ssh.porta': ['22', 5] };
/** A mesma conferência do cofre (cofre.py validar_campos), antes de mandar. Só o que mudou: item antigo continua editável. */
function conferirCampos(tipo, cs, it) {
  const v = Object.fromEntries(Object.entries(cs).filter(([k, x]) => x && !(it && it.campos && it.campos[k] === x)).map(([k, x]) => [k, x.trim()]));
  if (tipo === 'cartao') {
    if (v.numero && (!/^[\d\s.-]+$/.test(v.numero) || !(v.numero.replace(/\D/g, '').length >= 12 && v.numero.replace(/\D/g, '').length <= 19))) return 'O número do cartão precisa ter de 12 a 19 dígitos.';
    if (v.validade) { const m = /^(\d{1,2})\s*\/\s*(\d{2}|\d{4})$/.exec(v.validade); if (!m || +m[1] < 1 || +m[1] > 12) return 'Validade do cartão inválida: use MM/AA (ex.: 08/29).'; }
    if (v.cvv && !/^\d{3,4}$/.test(v.cvv)) return 'O CVV precisa ter 3 ou 4 números.';
  }
  if (tipo === 'ssh' && v.porta && !(/^\d+$/.test(v.porta) && +v.porta >= 1 && +v.porta <= 65535)) return 'A porta precisa ser um número de 1 a 65535 (a do SSH costuma ser 22).';
  return '';
}

/** Criar ou editar um item. Segredos só aparecem se a pessoa pedir ("Mostrar"); vazio = sem mudança. */
async function editarItem(it) {
  const novo = !it;
  let tipo = it ? it.tipo : (T.cofreAba && TIPOS_COFRE[T.cofreAba] ? T.cofreAba : 'login');
  let revelado = null;
  const tit = h('input', { placeholder: 'Ex.: Gmail pessoal, OpenAI, VPS…', value: it ? it.titulo : '', maxlength: 120 });
  const nome = h('input', { placeholder: 'gerado do título', value: it ? it.nome : '', maxlength: 48, pattern: '[a-z0-9][a-z0-9_-]*' });
  const selTipo = h('select', { disabled: !novo }, ...Object.keys(TIPOS_COFRE).map(t => h('option', { value: t, selected: t === tipo }, NOME_TIPO[t])));
  const campos = h('div', {});
  const entradas = {};
  const aprovar = h('input', { type: 'checkbox', class: 'alternador', checked: it ? !!it.aprovar : tipo === 'cartao' });
  // Quem pode usar: todas / escolhidas (de qualquer servidor da conta) / nenhuma (só eu vejo)
  const usoAtual = it ? (it.uso || ((it.gotas || []).includes('*') ? 'todas' : 'escolhidas')) : 'todas';
  const selUso = h('select', { class: 'curto-cfg' }, ...[['todas', 'Todas as gotas'], ['escolhidas', 'Gotas escolhidas'], ['nenhuma', 'Nenhuma (só eu vejo)']].map(([v, n]) => h('option', { value: v, selected: v === usoAtual }, n)));
  const listaG = h('div', { class: 'cofre-gotas' });
  const marcadas = new Set(it ? (it.gotas || []).filter(g => g !== '*') : []);
  const central = ehCentral(), naConta = (T.cofreServs || []).length > 1 || (T.cofreEu && T.cofreEu !== 'local');
  // Onde fica este item: só aqui / todos os meus aparelhos / servidores escolhidos
  const selOnde = h('select', { class: 'curto-cfg', disabled: !naConta }, ...Object.entries(ONDE_TXT).map(([v, n]) => h('option', { value: v, selected: v === ((it && it.onde) || 'local') }, n)));
  const servsMarcados = new Set(it ? (it.servidores || []) : []);
  const listaS = h('div', { class: 'cofre-gotas' });
  const aviso = h('p', { class: 'pequeno laranja-txt' }), avisoP = h('p', { class: 'pequeno laranja-txt' });
  const desenharServs = () => {
    listaS.hidden = selOnde.value !== 'escolhidos';
    listaS.replaceChildren(...(T.cofreServs || []).map(sv => h('label', { class: 'pop-check' }, h('input', { type: 'checkbox', value: sv.id, checked: sv.este || servsMarcados.has(sv.id), disabled: sv.este,
      onchange: ev => { ev.target.checked ? servsMarcados.add(sv.id) : servsMarcados.delete(sv.id); conferir(); } }), sv.nome + (sv.este ? ' (este)' : sv.online ? '' : ' · desligado') + (sv.sem_pin ? ' · sem PIN' : ''))));
    avisoPin();
  };
  /** Este cofre tem PIN: o item só vai para servidores com PIN (QA #2). */
  const avisoPin = () => {
    const sem = (T.cofreServs || []).filter(sv => sv.sem_pin && !sv.este && (selOnde.value === 'todos' || (selOnde.value === 'escolhidos' && servsMarcados.has(sv.id))));
    avisoP.textContent = T.cofreTemPin && sem.length ? `${sem.map(s => s.nome).join(', ')} não ${sem.length === 1 ? 'tem' : 'têm'} PIN no cofre: o item só vai para lá depois que ${sem.length === 1 ? 'ele tiver' : 'eles tiverem'} um PIN.` : '';
  };
  /** Gota de outro servidor marcada e o item não está lá: o item passa a ficar lá também (no cofre central não precisa). */
  const conferir = () => {
    aviso.textContent = '';
    if (central || selUso.value !== 'escolhidas') return;
    const fora = (T.cofreGotas || []).filter(g => marcadas.has(g.id) && !g.este && selOnde.value !== 'todos' && !(selOnde.value === 'escolhidos' && servsMarcados.has(g.servidor)));
    if (!fora.length) return;
    if (selOnde.value === 'local') selOnde.value = 'escolhidos';
    fora.forEach(g => servsMarcados.add(g.servidor));
    desenharServs();
    aviso.textContent = 'Para ' + fora.map(g => g.nome).join(', ') + ' usar, o item passa a ficar também em ' + [...new Set(fora.map(g => g.servidor_nome))].join(', ') + '.';
  };
  const desenharGotas = () => {
    listaG.hidden = selUso.value !== 'escolhidas';
    const porServ = {};
    for (const g of T.cofreGotas || []) (porServ[g.servidor_nome] = porServ[g.servidor_nome] || []).push(g);
    listaG.replaceChildren(...Object.entries(porServ).map(([sn, gs]) => h('div', { class: 'cofre-gotas-serv' }, h('small', { class: 'fraco' }, sn),
      ...gs.map(g => h('label', { class: 'pop-check', title: g.id }, h('input', { type: 'checkbox', value: g.id, checked: marcadas.has(g.id) || (g.este && it && (it.gotas || []).includes(g.id.split('/').pop())),
        onchange: ev => { ev.target.checked ? marcadas.add(g.id) : marcadas.delete(g.id); conferir(); } }), g.nome + ' · ' + g.servidor_nome)))));
  };
  selUso.addEventListener('change', () => { desenharGotas(); conferir(); });
  selOnde.addEventListener('change', () => { desenharServs(); conferir(); });
  desenharGotas(); desenharServs();
  const desenharCampos = () => {
    for (const k in entradas) delete entradas[k];
    campos.replaceChildren(...TIPOS_COFRE[tipo][2].map(([k, rot, seg]) => {
      const atual = seg ? ((revelado && revelado[k]) || '') : ((it && it.campos[k]) || '');
      const tem = it && it.tem.includes(k);
      const inp = seg === 2 ? h('textarea', { rows: k === 'chave_privada' ? 5 : 3, placeholder: tem && !revelado ? '•••••• (guardado; deixe vazio para não mudar)' : '', spellcheck: false }, atual)
        : h('input', { type: seg ? 'password' : 'text', value: atual, autocomplete: 'off', spellcheck: false, placeholder: tem && !revelado ? '•••••• (guardado; deixe vazio para não mudar)' : '' });
      if (seg === 2 && !revelado && tem) inp.classList.add('cofre-oculto');
      const dica = DICAS_COFRE[tipo + '.' + k];
      if (dica) { if (!inp.placeholder) inp.placeholder = dica[0]; inp.maxLength = dica[1]; inp.inputMode = 'numeric'; }
      entradas[k] = inp;
      const extra = [];
      if (seg === 1) extra.push(h('button', { type: 'button', class: 'mini-bt', title: 'Mostrar/ocultar', onclick: () => { inp.type = inp.type === 'password' ? 'text' : 'password'; } }, C.icone('olho', 14)));
      if (k === 'senha') extra.push(h('button', { type: 'button', class: 'mini-bt', title: 'Gerar senha forte', onclick: () => gerador(s => { inp.value = s; inp.type = 'text'; medir(); }) }, C.icone('brilho', 14)));
      const medidor = k === 'senha' ? h('small', { class: 'fraco cofre-forca' }) : null;
      const medir = async () => { if (!medidor) return; if (!inp.value) { medidor.textContent = ''; return; } try { const f = (await opCofre('forca', { senha: inp.value })).forca; medidor.textContent = 'Força: ' + FORCA[f][0]; medidor.className = 'cofre-forca ' + FORCA[f][1] + '-txt'; } catch {} };
      if (medidor) { let t = 0; inp.addEventListener('input', () => { clearTimeout(t); t = setTimeout(medir, 250); }); if (inp.value) medir(); }
      return h('label', { class: 'cofre-campo' }, rot, h('span', { class: 'cofre-inp' }, inp, ...extra), medidor);
    }));
  };
  selTipo.addEventListener('change', () => { tipo = selTipo.value; aprovar.checked = tipo === 'cartao'; desenharCampos(); });
  desenharCampos();
  const totp = h('p', { class: 'pequeno cofre-totp' });
  let relogio = 0, pinTotp = null;   // com PIN: o código só aparece depois do PIN (e o PIN só fica nesta janela)
  const atualizarTotp = async () => {
    if (!it || !it.tem.includes('totp') || !totp.isConnected) return;
    try {
      const x = pinTotp == null ? await codigoTotp(it) : Object.assign(await opCofre('totp', { id: it.id, pin: pinTotp, repetir: true }), { pin: pinTotp });
      if (!x) return;
      pinTotp = x.pin;
      totp.replaceChildren(C.icone('relogio', 13), ' Código agora: ', h('b', {}, x.codigo.replace(/(\d{3})(\d+)/, '$1 $2')), h('span', { class: 'fraco' }, ` (mais ${x.resta} s)`)); clearTimeout(relogio); relogio = setTimeout(atualizarTotp, Math.min(x.resta, 10) * 1000 + 200);
    } catch (e) { pinTotp = null; totp.replaceChildren(h('span', { class: 'erro-txt' }, e.message)); }
  };
  if (it && it.tem.includes('totp')) {
    if (T.cofre && T.cofre.tem_pin) totp.replaceChildren(botaoIc('relogio', 'Ver código 2FA', atualizarTotp));
    else setTimeout(atualizarTotp, 50);
  }
  const mostrar = it && it.tem.length ? botaoIc('olho', 'Mostrar valores', async ev => { const r = await revelar(it); if (!r) return; revelado = r.segredos || {}; desenharCampos(); ev.target.closest('button').remove(); }) : null;
  const marcador = h('p', { class: 'pequeno fraco' }, 'Nas gotas: ', h('code', {}, `{{cofre:${(it && it.nome) || 'nome'}}}`), ' (ou {{cofre:nome.usuario}}, .site, .host, .totp…)');
  nome.addEventListener('input', () => { marcador.querySelector('code').textContent = `{{cofre:${nome.value || 'nome'}}}`; });
  const salvar = async () => {
    const cs = {};
    for (const [k, inp] of Object.entries(entradas)) {
      const seg = TIPOS_COFRE[tipo][2].find(c => c[0] === k)[2];
      if (seg && !inp.value && it && it.tem.includes(k) && !revelado) continue;   // não mexeu: fica como estava
      cs[k] = inp.value;
    }
    const errado = conferirCampos(tipo, cs, it);
    if (errado) return C.aviso(errado);
    const uso = selUso.value;
    const gs = uso === 'todas' ? ['*'] : uso === 'nenhuma' ? [] : [...listaG.querySelectorAll('input:checked')].map(x => x.value);
    const item = { id: it && it.id, tipo, titulo: tit.value, nome: nome.value, campos: cs, gotas: gs, uso, aprovar: aprovar.checked, pendente: false };
    if (!central && naConta) { item.onde = selOnde.value; item.servidores = [...listaS.querySelectorAll('input:checked')].map(x => x.value); }
    const antes = it ? it.onde || 'local' : 'local';
    if (it && antes !== 'local' && item.onde === 'local' && !confirm('Deixar de compartilhar? As cópias deste item nos outros aparelhos serão apagadas (aqui ele continua).')) return;
    const x = await opCofre('salvar', { item });
    clearTimeout(relogio); fechar(); C.aviso(novo ? `Guardado: use {{cofre:${x.nome}}} nas gotas.` : 'Salvo.'); C.recarregar();
  };
  const fechar = dialogo(novo ? 'Guardar no cofre' : it.titulo, [
    novo ? campo('Tipo', selTipo) : h('p', { class: 'fraco pequeno' }, NOME_TIPO[tipo] + (it.criado ? ' · criado ' + dataCurta(it.criado) : '') + (it.usos ? ` · usado ${it.usos}×` : '') + (it.origem && it.origem !== 'este aparelho' ? ' · ' + it.origem.replace('gota:', 'por gota ').replace('importado:', 'importado do ') : '')),
    it && it.pendente ? h('p', { class: 'laranja-txt pequeno' }, 'Veio do chat e está guardado só por 24 h. Salve para manter.') : null,
    h('div', { class: 'linha cofre-2col' }, campo('Título', tit), campo('Nome nas gotas', nome)), marcador, campos, totp, mostrar,
    h('div', { class: 'cfg-sec' }, 'Onde fica este item'),
    h('div', { class: 'cfg-grupo' }, central
      ? h('div', { class: 'opcao-linha' }, h('div', { class: 'opcao-txt' }, h('b', {}, ondeResumo(it || {})), h('small', {}, 'Com o cofre central, os itens ficam só lá; os outros servidores pedem cada uso pela rede (Ajustes › Onde fica o cofre).')))
      : h('div', {}, h('div', { class: 'opcao-linha' }, h('div', { class: 'opcao-txt' }, h('b', {}, 'Guardar em'), h('small', {}, naConta ? 'Cada aparelho guarda a cópia trancada com a chave dele. Deixar de compartilhar apaga as cópias.' : 'Entre na Conta Gota para levar o item aos seus outros aparelhos.')), selOnde), listaS, avisoP)),
    h('div', { class: 'cfg-sec' }, 'Quem pode usar'),
    h('div', { class: 'cfg-grupo' },
      h('div', { class: 'opcao-linha' }, h('div', { class: 'opcao-txt' }, h('b', {}, 'Gotas'), h('small', {}, 'Escolha gotas de qualquer servidor da conta. As outras precisam da sua aprovação; com "só eu vejo", nenhuma gota usa.')), selUso),
      listaG, aviso,
      h('div', { class: 'opcao-linha' }, h('div', { class: 'opcao-txt' }, h('b', {}, 'Pedir aprovação a cada uso'), h('small', {}, 'Você vê o comando no cartão e decide (Permitir ou Negar).')), aprovar))].filter(Boolean), [
    !novo ? botao('Apagar', async () => { if (!confirm(`Apagar “${it.titulo}” do cofre? As gotas deixam de conseguir usar.`)) return; await opCofre('apagar', { id: it.id }); clearTimeout(relogio); fechar(); C.aviso('Apagado.'); C.recarregar(); }, 'link perigo-txt') : null,
    !novo ? botao('Atividade', () => { clearTimeout(relogio); fechar(); T.cofreAba = 'atividade'; T.cofreItem = it.nome; C.recarregar(); }, 'link') : null,
    botao(it && it.pendente ? 'Guardar' : 'Salvar', salvar, 'principal')].filter(Boolean));
  setTimeout(() => (novo ? tit : null) && tit.focus(), 60);
}

const ACOES_COFRE = { usar: 'usou', aprovacao: 'pediu aprovação', criar: 'guardou', mudar: 'mudou', apagar: 'apagou', revelar: 'viu', importar: 'importou', exportar: 'exportou', destrancar: 'destrancou', pin: 'mudou o PIN', sincronizar: 'sincronizou', pin_errado: 'errou o PIN', modo: 'mudou onde fica o cofre' };

async function atividadeCofre(corpo) {
  corpo.replaceChildren(h('p', { class: 'fraco' }, 'Carregando…'));
  let r;
  try { r = await opCofre('auditoria', { item: T.cofreItem || '', limite: 300 }); } catch (e) { return corpo.replaceChildren(h('p', { class: 'erro-txt' }, e.message)); }
  const l = r.eventos || [];
  corpo.replaceChildren(h('div', { class: 'loja-tit' }, h('h2', {}, 'Atividade' + (T.cofreItem ? ': ' + T.cofreItem : '')),
    h('p', { class: 'fraco' }, 'Cada uso pelas gotas (com o comando, sem os valores), aprovações, quem viu ou copiou e mudanças. Fica trancado junto com o cofre.'),
    T.cofreItem ? h('button', { class: 'link', onclick: () => { T.cofreItem = ''; C.recarregar(); } }, 'Ver tudo') : null),
    l.length ? h('div', { class: 'cofre-ativ' }, ...l.map(x => h('div', { class: 'cofre-ev' + (x.resultado === 'negado' ? ' negado' : '') },
      h('span', { class: 'c-hora fraco' }, dataCurta(x.t)),
      h('span', {}, h('b', {}, x.gota ? (x.gota_nome || x.gota) : (x.origem && x.origem !== 'este aparelho' ? x.origem.replace('remoto:', '') : 'Você')), ' ', ACOES_COFRE[x.acao] || x.acao, ' ',
        ...(x.itens || []).map(n => h('code', {}, n)), x.resultado ? h('span', { class: 'etiqueta ' + (x.resultado === 'negado' ? 'vermelha' : 'verde') }, x.resultado) : null,
        x.motivo ? h('small', { class: 'fraco' }, ' · ' + x.motivo) : null,
        x.comando ? h('code', { class: 'cofre-cmd' }, x.comando) : null)))) : vazio('Nada por aqui ainda.', 'Quando uma gota usar algo do cofre, aparece aqui.'));
}

function pedidosCofre(corpo, l) {
  corpo.replaceChildren(h('div', { class: 'loja-tit' }, h('h2', {}, 'Pedidos das gotas'), h('p', { class: 'fraco' }, 'Uma gota precisa de uma senha ou chave. Digite aqui: o valor vai direto para o cofre e a gota recebe só o nome.')),
    ...(l.length ? l.map(p => cartaoPedido(p, () => C.recarregar())) : [vazio('Nenhum pedido.')]));
}

/** Cartão de pedido de segredo (também usado na conversa). */
export function cartaoPedido(p, depois, servidor) {
  const tipo = TIPOS_COFRE[p.tipo] ? p.tipo : 'api';
  const ents = {};
  const linhas = TIPOS_COFRE[tipo][2].filter(([k, , seg]) => k !== 'obs' && k !== 'totp' && (seg || !p.campos[k])).slice(0, 4).map(([k, rot, seg]) => {
    const inp = seg === 2 ? h('textarea', { rows: 3, spellcheck: false }) : h('input', { type: seg ? 'password' : 'text', autocomplete: 'off', spellcheck: false });
    ents[k] = inp; return campo(rot, inp);
  });
  const todas = h('input', { type: 'checkbox', class: 'alternador' });
  const fazer = args => (servidor ? C.apiOk('/servidores/op', { servidor, op: 'cofre', args: Object.assign({ acao: 'pedido' }, args) }) : opCofre('pedido', args));
  return h('div', { class: 'cartao cofre-pedido' },
    h('b', {}, C.icone('cadeado', 14), ` ${p.gota_nome} pede: ${NOME_TIPO[tipo]} “${p.titulo}”`),
    p.motivo ? h('p', { class: 'fraco pequeno' }, p.motivo) : null,
    Object.keys(p.campos || {}).length ? h('p', { class: 'pequeno' }, Object.entries(p.campos).map(([k, v]) => `${k}: ${v}`).join(' · ')) : null,
    ...linhas,
    h('div', { class: 'opcao-linha' }, h('div', { class: 'opcao-txt' }, h('b', {}, 'Todas as gotas podem usar'), h('small', {}, 'Desligado: só ' + p.gota_nome)), todas),
    h('div', { class: 'linha' },
      botao('Guardar no cofre', async () => { const cs = {}; for (const [k, i] of Object.entries(ents)) if (i.value) cs[k] = i.value; await fazer({ id: p.id, campos: cs, todas: todas.checked }); C.aviso(`Guardado. A gota usa {{cofre:${p.nome}}}.`); depois && depois(); }, 'principal'),
      botao('Recusar', async () => { await fazer({ id: p.id, recusar: true }); depois && depois(); }, 'link')));
}

/** Texto de um arquivo: UTF-8 (com ou sem BOM), UTF-16 com BOM ou, se não for UTF-8, Windows-1252 (CSV do Excel no Windows). */
function textoDoArquivo(buf) {
  const b = new Uint8Array(buf);
  if ((b[0] === 0xff && b[1] === 0xfe) || (b[0] === 0xfe && b[1] === 0xff)) return new TextDecoder(b[0] === 0xff ? 'utf-16le' : 'utf-16be').decode(b);
  try { return new TextDecoder('utf-8', { fatal: true }).decode(b); } catch { return new TextDecoder('windows-1252').decode(b); }
}

function ajustesCofre(corpo, e) {
  const linha = (t, d, ctl) => h('div', { class: 'opcao-linha' }, h('div', { class: 'opcao-txt' }, h('b', {}, t), d ? h('small', {}, d) : null), ctl);
  const alt = (v, fn) => { const i = h('input', { type: 'checkbox', class: 'alternador', checked: !!v }); i.addEventListener('change', async () => { try { await fn(i.checked); C.aviso('Salvo.'); } catch (x) { C.aviso(x.message); i.checked = !i.checked; } }); return i; };
  const cfg = args => opCofre('config', args);
  const auto = h('select', { class: 'curto-cfg', disabled: !e.tem_pin, onchange: ev => cfg({ auto_trancar: +ev.target.value }).then(() => C.aviso('Salvo.')) },
    ...[[0, 'Nunca'], [5, '5 min'], [15, '15 min'], [60, '1 hora'], [240, '4 horas'], [1440, '1 dia']].map(([v, n]) => h('option', { value: v, selected: +e.auto_trancar === v }, n)));
  const arquivo = h('input', { type: 'file', accept: '.csv,.gotacofre,.json,text/csv', hidden: true });
  arquivo.addEventListener('change', async () => {
    const f = arquivo.files[0]; if (!f) return;
    if (f.size > 4e6) return C.aviso('Arquivo grande demais (máximo 4 MB).');
    const txt = textoDoArquivo(await f.arrayBuffer()); arquivo.value = '';
    try {
      let r;
      if (/^\s*\{/.test(txt)) {
        const v = await pedirSegredos('Importar do cofre da Gota', 'Digite a senha escolhida quando o arquivo foi exportado.', [{ rotulo: 'Senha do arquivo', nome: 's' }], { botaoTxt: 'Importar' });
        if (!v) return;
        r = await opCofre('importar', { arquivo: txt, senha: v.s });
        C.aviso('Exportação da Gota: ' + qtdC(r.importados, 'item novo', 'itens novos') + (r.atualizados ? ' e ' + qtdC(r.atualizados, 'atualizado', 'atualizados') : '') + '.');
      } else {
        r = await opCofre('importar', { csv: txt });
        const fora = [r.pulados ? qtdC(r.pulados, 'já estava no cofre', 'já estavam no cofre') : '', r.sem_senha ? qtdC(r.sem_senha, 'linha sem senha', 'linhas sem senha') : '',
          r.invalidas ? qtdC(r.invalidas, 'linha que não deu para ler (aspas sem fechar ou dado inválido)', 'linhas que não deu para ler (aspas sem fechar ou dado inválido)') : ''].filter(Boolean);
        C.aviso(`${r.formato}: ${qtdC(r.importados, 'item importado', 'itens importados')}.` + (fora.length ? ' Ficaram de fora: ' + fora.join(', ') + '.' : '') + ' Apague o arquivo CSV: ele tem as senhas em texto puro.');
      }
      T.cofreAba = ''; C.recarregar();
    } catch (x) { C.aviso(x.message); }
  });
  const exportar = async () => {
    const campos = [{ rotulo: 'Senha do arquivo', nome: 's1', dica: 'mínimo 8 caracteres' }, { rotulo: 'Repita a senha', nome: 's2' }]
      .concat(e.tem_pin ? [{ rotulo: 'PIN do cofre', nome: 'pin' }] : []);
    const v = await pedirSegredos('Exportar o cofre', 'Escolha uma senha para o arquivo. Sem ela ninguém abre a exportação (e não dá para recuperar).', campos,
      { validar: v => v.s1.length < 8 ? 'A senha do arquivo precisa ter pelo menos 8 caracteres.' : v.s1 !== v.s2 ? 'As senhas não batem.' : e.tem_pin && !v.pin ? 'Digite o PIN do cofre.' : '', botaoTxt: 'Exportar' });
    if (!v) return;
    try {
      const r = await opCofre('exportar', { senha: v.s1, pin: v.pin || '' });
      const url = URL.createObjectURL(new Blob([r.arquivo], { type: 'application/json' })); const a = h('a', { href: url, download: r.nome }); document.body.append(a); a.click(); a.remove(); setTimeout(() => URL.revokeObjectURL(url), 5000);
      C.aviso('Exportado (cifrado com a sua senha).' + (r.fora ? ` ${qtdC(r.fora, 'item ficou', 'itens ficaram')} de fora: ${r.fora === 1 ? 'veio' : 'vieram'} de um servidor com PIN, e este cofre não tem PIN.` : ''));
    } catch (x) { C.aviso(x.message); }
  };
  const pin = async () => {
    const campos = (e.tem_pin ? [{ rotulo: 'PIN atual', nome: 'atual' }] : [])
      .concat([{ rotulo: e.tem_pin ? 'PIN novo' : 'PIN', nome: 'novo', dica: e.tem_pin ? 'vazio para tirar o PIN' : '4 a 128 caracteres' }, { rotulo: 'Repita o PIN', nome: 'rep' }]);
    const v = await pedirSegredos(e.tem_pin ? 'Mudar o PIN do cofre' : 'Ligar o PIN do cofre',
      e.tem_pin ? 'Para tirar o PIN, deixe o PIN novo vazio.' : 'Com PIN, o cofre só abre com ele depois de reiniciar. Um PIN esquecido não pode ser recuperado.', campos,
      { validar: v => (e.tem_pin && !v.atual) ? 'Digite o PIN atual.' : (!e.tem_pin && !v.novo) ? 'Escolha um PIN.' : v.novo && v.novo.length < 4 ? 'O PIN precisa ter pelo menos 4 caracteres.' : v.novo !== v.rep ? 'Os PINs não batem.' : '',
        aviso: v => pinFraco(v.novo), botaoTxt: e.tem_pin ? 'Mudar' : 'Ligar PIN' });
    if (!v) return;
    if (!v.novo && !confirm('Tirar o PIN do cofre? Ele passa a abrir sozinho com a chave deste aparelho.')) return;
    try {
      const r = await opCofre('pin', { atual: v.atual || '', novo: v.novo });
      C.aviso((v.novo ? (e.tem_pin ? 'PIN trocado.' : 'PIN ligado.') : 'PIN removido.') + (r.saiu ? ` ${qtdC(r.saiu, 'item compartilhado por um servidor com PIN saiu', 'itens compartilhados por servidores com PIN saíram')} daqui (${r.saiu === 1 ? 'continua' : 'continuam'} lá).` : ''));
      C.recarregar();
    } catch (x) { C.aviso(x.message); }
  };
  const c = e.central || {}, central = c.modo === 'central';
  corpo.replaceChildren(h('div', { class: 'loja-tit' }, h('h2', {}, 'Ajustes do cofre'), h('p', { class: 'fraco' }, `${qtdC(e.itens || 0, 'item', 'itens')} · trancado no disco ${central && !c.sou_casa ? 'do ' + c.casa_nome : 'deste servidor'} (nada em texto puro).`)),
    ...(e.modo_pedido ? [cartaoModoPedido(e.modo_pedido)] : []),   // replaceChildren escreve "null" na tela
    h('div', { class: 'cfg-sec' }, 'Onde fica o cofre'),
    h('div', { class: 'cfg-grupo' },
      linha(central ? (c.sou_casa ? 'Cofre central neste servidor' : 'Cofre central no ' + c.casa_nome) : 'Cada servidor tem o seu',
        central ? (c.sou_casa ? 'Os outros servidores não guardam cópia: pedem cada uso para cá pela rede trancada.' : (c.casa_online ? 'Ligado agora. ' : 'Desligado agora: as gotas não conseguem usar o cofre até ele voltar. ') + 'Este servidor não guarda cópia.')
          : 'Cada servidor guarda os próprios itens. Em cada item você escolhe se ele fica só ali, em todos os seus aparelhos ou em alguns.',
        botao('Mudar', () => ondeFicaCofre(e))),
      e.aqui_esperando ? linha(qtdC(e.aqui_esperando, 'item esperando', 'itens esperando'), 'Ainda estão neste servidor e vão para o cofre central assim que ele estiver online.', null) : null,
      e.aqui_locais ? linha(qtdC(e.aqui_locais, 'item ficou só neste servidor', 'itens ficaram só neste servidor'), 'Itens marcados "só neste servidor" nunca saem daqui. Eles voltam a aparecer quando o cofre voltar a ser "cada servidor tem o seu".', null) : null),
    h('div', { class: 'cfg-sec' }, 'Segurança'),
    h('div', { class: 'cfg-grupo' },
      e.remoto ? linha('PIN do cofre', (e.tem_pin ? 'Ligado. ' : 'Sem PIN. ') + 'O PIN só muda no próprio servidor do cofre.', null) : linha('PIN do cofre', e.tem_pin ? 'Ligado: depois de reiniciar, o cofre só abre com o PIN.' : 'Sem PIN: o cofre abre com a chave deste aparelho (arquivo protegido). Com PIN, nem quem copiar os arquivos consegue abrir.', botao(e.tem_pin ? 'Mudar' : 'Ligar PIN', pin)),
      e.tem_pin ? linha('Trancar sozinho', 'Tranca depois de um tempo sem uso.', auto) : null,
      e.tem_pin ? linha('Trancar agora', '', botao('Trancar', async () => { await opCofre('trancar'); C.recarregar(); })) : null,
      e.remoto ? null : linha('Ver senhas de outros aparelhos', 'Deixa a janela do PC, a Gota na web e o app de outros aparelhos da conta verem e copiarem valores (pela rede trancada).', alt(e.revelar_remoto, v => cfg({ revelar_remoto: v })))),
    h('div', { class: 'cfg-sec' }, 'Chat'),
    h('div', { class: 'cfg-grupo' }, linha('Guardar senhas digitadas no chat', 'Quando você cola uma senha ou chave numa conversa, ela vai para o cofre antes de a IA ver, e você decide se mantém.', alt(e.detectar, v => cfg({ detectar: v })))),
    h('div', { class: 'cfg-sec' }, 'Importar e exportar'),
    h('div', { class: 'cfg-grupo' },
      linha('Importar', 'CSV do Chrome, Edge, Firefox, Bitwarden, 1Password, LastPass ou KeePass, ou uma exportação da Gota (.gotacofre).', h('span', {}, arquivo, botao('Escolher arquivo', () => arquivo.click()))),
      linha('Exportar', 'Arquivo cifrado com uma senha que você escolhe (abre em outra Gota).', botao('Exportar', exportar))),
    ...(central ? [] : [h('div', { class: 'cfg-sec' }, 'Compartilhar com os meus aparelhos'),
    h('div', { class: 'cfg-grupo' },
      linha('Compartilhar todos com os meus aparelhos', 'Todos os itens passam a ficar em todos os servidores da conta (cada um com a cópia trancada). Depois dá para mudar item por item.',
        botao('Compartilhar todos', async () => { if (!confirm('Levar TODOS os itens do cofre para todos os seus aparelhos?')) return; try { const r = await opCofre('compartilhar_todos'); C.aviso((r.mudados === 1 ? '1 item compartilhado.' : `${r.mudados} itens compartilhados.`) + (r.erros && r.erros.length ? ' · ' + r.erros.join('; ') : '')); C.recarregar(); } catch (x) { C.aviso(x.message); } })),
      linha('Atualizar as cópias agora', 'Acontece sozinho ao salvar um item compartilhado e a cada 10 minutos.', botao('Atualizar', async () => { try { const r = await opCofre('sincronizar'); C.aviso((r.feitos.length ? 'Feito: ' + r.feitos.join(', ') : 'Nenhum outro aparelho online.') + (r.erros.length ? ' · ' + r.erros.join('; ') : '')); C.recarregar(); } catch (x) { C.aviso(x.message); } })),
      e.remoto ? null : linha('Aceitar itens compartilhados', 'Deixa os seus outros aparelhos guardarem aqui os itens que você compartilhar com este servidor.', alt(e.receber, v => cfg({ receber: v }))))]));
}

/** Outro servidor da conta pediu para ser o cofre central. Este tem PIN: só muda com o PIN daqui e a confirmação. */
function cartaoModoPedido(p) {
  const resp = async aceitar => {
    let pin = '';
    if (aceitar) { pin = await pedirPin('Levar o cofre para o ' + p.casa_nome, 'Digite o PIN do cofre deste servidor para confirmar. Os itens compartilhados daqui vão para o cofre central; os itens "só neste servidor" ficam aqui.'); if (pin == null) return; }
    try { const r = await opCofre('modo_confirmar', { aceitar, pin }); C.aviso(aceitar ? (r.mudou ? 'Pronto: cofre central no ' + p.casa_nome + '.' : 'Essa mudança já foi substituída por outra mais nova.') : 'Recusado: este servidor continua com o cofre dele.'); C.recarregar(); } catch (x) { C.aviso(x.message); }
  };
  return h('div', { class: 'cartao cofre-pedido' },
    h('b', {}, C.icone('cadeado', 14), ` ${p.de_nome || 'Outro servidor'} quer usar um cofre central no ${p.casa_nome}`),
    h('p', { class: 'fraco pequeno' }, 'O cofre deste servidor tem PIN, então nada sai daqui sem a sua confirmação. O cofre central também precisa ter PIN.'),
    h('div', { class: 'linha' }, botao('Confirmar com o PIN', () => resp(true), 'principal'), botao('Recusar', () => resp(false), 'link')));
}

/** "Onde fica o cofre": cada servidor tem o seu, ou um cofre central num servidor escolhido (vale para a conta toda). */
async function ondeFicaCofre(e) {
  const c = e.central || {};
  let servs = T.cofreServs || [];
  if (!servs.length || e.erro_central) { try { servs = (await op('cofre', { acao: 'listar' })).servidores || []; } catch { servs = C.servidores().filter(s => s.v >= 2).map(s => ({ id: s.id, nome: s.nome, online: s.online, este: s.id === 'local' })); } }
  const modo = h('div', { class: 'cofre-modos' });
  const opc = (v, tit, txt) => h('label', { class: 'cofre-modo' }, h('input', { type: 'radio', name: 'cofre-modo', value: v, checked: (c.modo || 'cada') === v }), h('span', {}, h('b', {}, tit), h('small', { class: 'fraco' }, txt)));
  const casa = h('select', {}, ...servs.map(s => h('option', { value: s.este ? (c.eu || 'local') : s.id, selected: c.casa ? c.casa === s.id || (s.este && c.casa === c.eu) : s.este }, s.nome + (s.este ? ' (este)' : '') + (s.online ? '' : ' · desligado'))));
  modo.append(opc('cada', 'Cada servidor tem o seu', 'Cada servidor guarda os próprios itens. Em cada item você escolhe se ele fica só ali, em todos os seus aparelhos ou em alguns.'),
    opc('central', 'Cofre central num servidor', 'Um servidor guarda tudo (ex.: o PC ou a VPS). Os outros não guardam cópia: quando uma gota de lá precisa de um segredo, pede ao cofre central a cada uso. Se ele estiver desligado, o uso falha.'));
  const linhaCasa = h('label', { class: 'cofre-campo' }, 'Servidor do cofre central', casa);
  const ver = () => { linhaCasa.hidden = modo.querySelector('input:checked').value !== 'central'; };
  modo.addEventListener('change', ver); ver();
  const fechar = dialogo('Onde fica o cofre', [modo, linhaCasa,
    h('p', { class: 'pequeno fraco' }, 'Vale para todos os servidores da sua Conta Gota. Ao escolher um cofre central, os itens compartilhados dos outros servidores vão para ele e saem de lá; os itens "só neste servidor" nunca saem. Servidor com PIN só muda depois de confirmar com o PIN dele, e o cofre central precisa ter PIN se algum deles tiver. Voltando para "cada servidor tem o seu", o que está no central fica nele (compartilhe item por item depois).')], [
    botao('Aplicar', async () => {
      const m = modo.querySelector('input:checked').value;
      const args = { acao: 'modo', modo: m, casa: casa.value };
      try {
        let r = await C.apiOk('/servidores/op', { servidor: 'local', op: 'cofre', args });
        if (r.precisa_pin) {   // este servidor tem PIN: confirma com ele (nada sai daqui sem isso)
          const pin = await pedirPin('Confirmar com o PIN', r.texto); if (pin == null) return;
          r = await C.apiOk('/servidores/op', { servidor: 'local', op: 'cofre', args: Object.assign(args, { pin, confirmar: true }) });
        }
        fechar(); C.aviso('Pronto: ' + (m === 'central' ? 'cofre central no ' + (r.central.casa_nome || '?') : 'cada servidor tem o seu') + (r.erros && r.erros.length ? '. Falta: ' + r.erros.join('; ') + '.' : '.')); T.cofreAba = ''; setTimeout(() => C.recarregar(), 800);
      } catch (x) { C.aviso(x.message); }
    }, 'principal')]);
}

export const TELAS = { topicos: telaTopicos, uso: telaUso, biblioteca: telaBiblioteca, fluxos: telaFluxos, email: telaEmail, crm: telaCrm, loja: telaLoja, cofre: telaCofre };
export function telaAtiva() { return T; }

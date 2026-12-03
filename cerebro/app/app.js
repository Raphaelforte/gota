// Gota para computador: barra lateral de ícones, lista de conversas com as gotas de TODOS os servidores da conta
// (este computador = "Local", o celular, a VPS…), abas de conversas, seletor de modelo e esforço, mensagens ricas.
// Conversa com o cérebro deste computador (127.0.0.1) com a chave dele; os outros servidores vão pela rede v2.
// Sem innerHTML: todo texto entra como texto (a resposta da IA nunca vira HTML).
import { Gota as Desenho, PARADO, PENSANDO, FELIZ, PRECISA, cores, hex, escurecer, icone, CORES as CORES_G } from './gota-desenho.js';
import { textoRico, configurarRico, el } from './rico.js';
import { TELAS, ctxTelas, telaAtiva } from './telas.js';

const $ = s => document.querySelector(s);
const CORES = Object.fromEntries(Object.entries(CORES_G).map(([k, c]) => [k, [hex(c[0]), hex(c[1])]]));
const est = { token: '', servidores: [], erroServ: '', conta: false, abas: [], atual: null, vista: 'gotas', ocupada: {}, estado: {},
  conv: {}, mais: {}, aprov: {}, anexos: [], seq: -1, filtro: 'todos', busca: '', filtroServ: 'todos', pilulas: [], nome: '',
  provedores: [], aba: 'geral', versao: '', computador: '', modelos: {}, cfgConv: {} };
const chave = (s, g) => s + '/' + g;
const PLAT = { android: '📱', linux: '💻', vps: '☁️' };
const ICONE_PLAT = { android: 'celular', linux: 'computador', vps: 'nuvem' };
const Reconhecedor = window.SpeechRecognition || window.webkitSpeechRecognition;

// ---------- utilidades ----------

function bolinha(cor, tam = 30, roupa = 'auto', forma) {
  const cv = el('canvas', { style: `width:${tam}px;height:${tam}px;flex-shrink:0` });
  cv._gota = new Desenho(cv, { cor, roupa, mini: true, forma });
  return cv;
}

function tema(g) {
  const c = cores(g && g.cor), r = document.documentElement.style;
  r.setProperty('--c1', hex(c[0])); r.setProperty('--c2', hex(c[1])); r.setProperty('--c1e', hex(escurecer(c[0])));
}

function hora(seg) {
  const d = new Date(seg * 1000), hoje = new Date().toDateString() === d.toDateString();
  return d.toLocaleString('pt-BR', hoje ? { hour: '2-digit', minute: '2-digit' } : { day: '2-digit', month: '2-digit', hour: '2-digit', minute: '2-digit' });
}

let avisoT;
function aviso(t) {
  const a = $('#aviso'); a.textContent = t; a.hidden = false;
  clearTimeout(avisoT); avisoT = setTimeout(() => { a.hidden = true; }, 4500);
}

const esperar = ms => new Promise(r => setTimeout(r, ms));
const guardar = (k, v) => localStorage.setItem(k, JSON.stringify(v));
const ler = (k, p) => { try { return JSON.parse(localStorage.getItem(k)) ?? p; } catch { return p; } };

// ---------- cérebro ----------

class SemAcesso extends Error {}

async function api(rota, corpo = {}) {
  let r;
  try {
    r = await fetch(rota, { method: 'POST', headers: { 'Authorization': 'Bearer ' + est.token, 'Content-Type': 'application/json' },
      body: JSON.stringify(corpo), cache: 'no-store' });
  } catch { throw new Error('O cérebro da Gota não está respondendo. Ele reinicia sozinho; espere alguns segundos.'); }
  if (r.status === 401) throw new SemAcesso();
  let j = {};
  try { j = await r.json(); } catch {}
  if (!r.ok) throw new Error(j.erro || `Erro ${r.status}`);
  return j;
}

/** como api(), mas transforma {erro} em exceção */
async function apiOk(rota, corpo = {}) { const r = await api(rota, corpo); if (r.erro) throw new Error(r.erro); return r; }

async function abrir(o) { try { const r = await api('/abrir', o); if (r.erro) aviso(r.erro); } catch (e) { aviso(e.message); } }
configurarRico({ abrirLink: url => abrir({ url }), aviso });

// ---------- marcas de ação na resposta ----------

const MARCA_ACAO = /\[\[gota:(\{.*?\})\]\]/gs;
const MARCA_OPCOES = /\[\[op[çc][õo]es:\s*(.+?)\]\]/gis;
function semMarcas(s) { return String(s || '').replace(MARCA_ACAO, '').replace(MARCA_OPCOES, '').replace(/\n{3,}/g, '\n\n').trim(); }
function acoesDe(s) { const l = []; for (const m of String(s || '').matchAll(MARCA_ACAO)) { try { const o = JSON.parse(m[1]); if (o && o.acao) l.push(o); } catch {} } return l; }
function opcoesDe(s) {
  const l = [];
  for (const m of String(s || '').matchAll(MARCA_OPCOES))
    for (const o of m[1].split('|')) { const t = o.trim(); if (t && t.length <= 60 && l.length < 6 && !l.includes(t)) l.push(t); }
  return l;
}

function rotulo(a, remoto) {
  switch (a.acao) {
    case 'link': return '🔗 Abrir';
    case 'email': return '✉️ Abrir no programa de e-mail';
    case 'whatsapp': return '💬 Abrir no WhatsApp Web';
    case 'mapa': return a.navegar ? '🧭 Ver rota' : '🗺️ Ver no mapa';
    case 'copiar': return '📋 Copiar';
    case 'arquivo': return a.caminho ? (remoto ? '⬇️ Baixar ' : '📄 Abrir ') + a.caminho.split('/').pop().slice(0, 40) : null;
    case 'lembrete': return remoto ? '📱 Só no aparelho da gota' : a.tarefa ? '🔁 Criar rotina' : '⏰ Criar lembrete';
    case 'sms': case 'ligar': case 'alarme': case 'timer': case 'app': case 'agenda': case 'compartilhar': return '📱 Só no celular';
    default: return null;
  }
}

function detalhe(a) {
  const c = (t, n) => { t = String(t || ''); return t.length > n ? t.slice(0, n) + '…' : t; };
  switch (a.acao) {
    case 'link': return c(a.url, 60);
    case 'email': return (a.para ? 'Para ' + a.para + ' · ' : '') + c(a.assunto, 50);
    case 'whatsapp': return (a.numero ? 'Para ' + a.numero + ': ' : '') + '"' + c(a.texto, 60) + '"';
    case 'mapa': return c(a.destino, 60);
    case 'copiar': return c(a.texto, 60);
    case 'arquivo': return c(a.caminho, 70);
    case 'lembrete': {
      const q = a.quando ? new Date(a.quando).toLocaleString('pt-BR', { weekday: 'short', day: '2-digit', month: '2-digit', hour: '2-digit', minute: '2-digit' }) : '';
      const r = { diario: ' · todo dia', dias_uteis: ' · dias úteis', semanal: ' · toda semana', mensal: ' · todo mês' }[a.repetir] || '';
      return q + r + ' · ' + c(a.texto || a.tarefa, 40);
    }
    default: return 'Peça para a gota do celular';
  }
}

async function executar(a, conv) {
  const enc = encodeURIComponent;
  switch (a.acao) {
    case 'link': return abrir({ url: a.url });
    case 'email': return abrir({ url: `mailto:${a.para || ''}?subject=${enc(a.assunto || '')}&body=${enc(a.texto || '')}` });
    case 'whatsapp': {
      const n = String(a.numero || '').replace(/\D/g, '');
      return abrir({ url: `https://web.whatsapp.com/send?${n ? 'phone=' + n + '&' : ''}text=${enc(a.texto || '')}` });
    }
    case 'mapa': return abrir({ url: a.navegar ? `https://www.google.com/maps/dir/?api=1&destination=${enc(a.destino || '')}`
      : `https://www.google.com/maps/search/?api=1&query=${enc(a.destino || '')}` });
    case 'copiar': await navigator.clipboard.writeText(a.texto || ''); return aviso('Copiado.');
    case 'arquivo':
      if (conv.s === 'local') return abrir({ caminho: a.caminho });
      aviso('Baixando do ' + conv.servidor_nome + '…');
      { const r = await apiOk('/servidores/arquivo', { servidor: conv.s, caminho: a.caminho }); return abrir({ caminho: r.caminho }); }
    case 'lembrete': {
      const r = await apiOk('/lembretes/criar', { texto: a.texto || '', tarefa: a.tarefa || '', quando: a.quando || '', repetir: a.repetir || 'nao', gota: conv.g });
      return aviso('⏰ ' + (r.lembrete.descricao || 'Lembrete criado'));
    }
  }
}

// ---------- servidores e conversas ----------

/** Todas as conversas (uma por gota de cada servidor), na ordem da lista. */
function conversas() {
  const l = [];
  for (const s of est.servidores) {
    if (s.trancado || !(s.gotas || []).length) continue;
    for (const g of s.gotas) {
      l.push(Object.assign({}, g, { s: s.id, g: g.id, servidor_nome: s.nome, online: s.online, v: s.v || 1, plataforma: (s.servidor || {}).plataforma || '',
        local: s.id === 'local', ocupada: g.ocupada || est.ocupada[chave(s.id, g.id)] }));
    }
  }
  return l;
}
const convDe = (s, g) => conversas().find(c => c.s === s && c.g === g);
const convAtual = () => est.atual && convDe(est.atual.s, est.atual.g);

async function carregarServidores() {
  const r = await api('/servidores', {});
  est.servidores = r.servidores || []; est.erroServ = r.erro || ''; est.conta = !!r.conta;
  for (const s of est.servidores) for (const g of s.gotas || []) {   // o que já sabemos ao vivo vale mais que a lista (presença não traz não lidas)
    const k = chave(s.id, g.id), ant = est.ultimas && est.ultimas[k];
    if (g.nao_lidas == null && ant) Object.assign(g, ant);
  }
  if (!est.atual || !convAtual()) {
    const salvo = ler('gota-atual2', null), l = conversas();
    const c = (salvo && l.find(x => x.s === salvo.s && x.g === salvo.g)) || l.find(x => x.local) || l[0];
    if (c) est.atual = { s: c.s, g: c.g };
  }
  desenharLista(); desenharAbas();
}

/** Não lidas e última mensagem das gotas dos servidores v2 (pergunta a cada um). */
async function atualizarRemotos() {
  est.ultimas = est.ultimas || {};
  await Promise.all(est.servidores.filter(s => s.id !== 'local' && s.v >= 2 && s.online).map(async s => {
    try {
      const r = await api('/servidores/gotas', { servidor: s.id });
      if (r.gotas) {
        for (const g of r.gotas) est.ultimas[chave(s.id, g.id)] = { nao_lidas: g.nao_lidas, ultima: g.ultima, ocupada: g.ocupada };
        s.gotas = s.gotas.map(g => Object.assign({}, g, r.gotas.find(x => x.id === g.id) || {}));
      }
    } catch {}
  }));
  desenharLista(); desenharAbas();
}

function desenharLista() {
  const box = $('#lista-conversas');
  for (const c of box.querySelectorAll('canvas')) c._gota && c._gota.parar();
  box.replaceChildren();
  let l = conversas();
  const total = l.reduce((s, c) => s + (c.nao_lidas || 0), 0);
  $('#total-nl').textContent = total ? String(total) : ''; $('#total-nl').hidden = !total;
  if (est.filtroServ !== 'todos') l = l.filter(c => c.s === est.filtroServ);
  if (est.filtro === 'nao-lidas') l = l.filter(c => c.nao_lidas);
  const q = est.busca.trim().toLowerCase();
  if (q) l = l.filter(c => (c.nome + ' ' + (c.papel || '') + ' ' + c.servidor_nome + ' ' + ((c.ultima || {}).texto || '')).toLowerCase().includes(q));
  const sv = est.servidores.find(s => s.id === est.filtroServ);
  $('#servidor-nome').textContent = sv ? (PLAT[(sv.servidor || {}).plataforma] || '') + ' ' + sv.nome : 'Todos os servidores';
  if (est.erroServ) box.append(el('p', { class: 'erro-txt pequeno' }, est.erroServ));
  if (!l.length) box.append(el('p', { class: 'fraco pequeno centro' }, est.filtro === 'nao-lidas' ? 'Nada novo por aqui. 🎉' : 'Nenhuma conversa.'));
  // grupos: a pasta da gota (se tiver) ou o servidor
  const grupos = new Map();
  for (const c of l) {
    const nome = c.pasta ? 'pasta:' + c.pasta : c.servidor_nome + (c.local ? ' (este)' : '') + '\u0000' + (c.pasta ? '' : c.plataforma || '');
    if (!grupos.has(nome)) grupos.set(nome, []);
    grupos.get(nome).push(c);
  }
  const fechados = ler('gota-grupos-fechados', []);
  for (const [nome, itens] of grupos) {
    const fechado = fechados.includes(nome);
    const nl = itens.reduce((s, c) => s + (c.nao_lidas || 0), 0);
    box.append(el('button', { class: 'grupo', onclick: () => { guardar('gota-grupos-fechados', fechado ? fechados.filter(x => x !== nome) : [...fechados, nome]); desenharLista(); } },
      el('span', {}, el('i', { class: 'seta-g' }, fechado ? '▸' : '▾'), icone(nome.startsWith('pasta:') ? 'pasta' : ICONE_PLAT[nome.split('\u0000')[1]] || 'rede', 14),
        nome.startsWith('pasta:') ? nome.slice(6) : nome.split('\u0000')[0]), nl && fechado ? el('b', { class: 'selo-peq' }, String(nl)) : null));
    if (fechado) continue;
    for (const c of itens) box.append(itemConversa(c));
  }
  desenharTrilho();   // contador de não lidas no ícone de Gotas
}

function itemConversa(c) {
  const ativa = est.atual && est.atual.s === c.s && est.atual.g === c.g;
  const ult = c.ultima ? (c.ultima.de === 'eu' ? 'Você: ' : '') + c.ultima.texto : c.v < 2 ? 'versão antiga (só pedidos)' : '';
  return el('button', { class: 'conversa' + (ativa ? ' ativa' : '') + (c.nao_lidas ? ' nova' : ''), title: `${c.nome} · ${c.servidor_nome}`, onclick: () => abrirConversa(c.s, c.g) },
    el('span', { class: 'av-caixa' }, bolinha(c.cor, 38, c.roupa, c.forma),
      c.nao_lidas ? el('b', { class: 'selo' }, c.nao_lidas > 99 ? '99+' : String(c.nao_lidas)) : null,
      !c.local ? el('i', { class: 'ponto' + (c.online ? ' on' : '') }) : null,
      c.ocupada ? el('i', { class: 'ocupada' }) : null),
    el('span', { class: 'c-txt' },
      el('span', { class: 'c-linha' }, el('b', {}, c.nome), c.papel ? el('em', { class: 'papel' }, c.papel) : null,
        el('small', { class: 'c-hora' }, c.ultima && c.ultima.t ? hora(c.ultima.t) : '')),
      el('small', { class: 'c-prev' }, est.estado[chave(c.s, c.g)] || ult || (c.local ? 'Este computador' : c.servidor_nome))));
}

// ---------- abas de conversas ----------

function abrirConversa(s, g) {
  est.atual = { s, g };
  guardar('gota-atual2', est.atual);
  if (!est.abas.some(a => a.s === s && a.g === g)) {
    est.abas.push({ s, g });
    const fixas = est.abas.filter(a => a.fixa), soltas = est.abas.filter(a => !a.fixa);
    est.abas = [...fixas, ...soltas.slice(-Math.max(1, 8 - fixas.length))];
    guardar('gota-abas', est.abas);
  }
  document.body.classList.remove('lista-aberta');
  mostrarVista('gotas');
  const c = convAtual();
  if (c) { c.nao_lidas = 0; const u = (est.ultimas || {})[chave(s, g)]; if (u) u.nao_lidas = 0; }
  desenharLista(); desenharAbas(); desenharCab(); desenharModelos(); desenharPilulas();
  carregarConversa(true);
  if (c && c.v >= 2) {
    api(c.local ? '/conversas/lida' : '/servidores/lida', { servidor: s, gota: g }).catch(() => {});
    if (!c.local) api('/servidores/assinar', { servidor: s }).catch(() => {});
  }
  $('#texto').focus();
}

function fecharAba(i, ev) {
  ev.stopPropagation();
  const a = est.abas[i];
  est.abas.splice(i, 1); guardar('gota-abas', est.abas);
  if (est.atual && a.s === est.atual.s && a.g === est.atual.g) {
    const prox = est.abas[Math.max(0, i - 1)];
    if (prox) return abrirConversa(prox.s, prox.g);
  }
  desenharAbas();
}

function desenharAbas() {
  const box = $('#abas-conversa');
  for (const c of box.querySelectorAll('canvas')) c._gota && c._gota.parar();
  box.replaceChildren();
  est.abas = est.abas.filter(a => convDe(a.s, a.g));
  est.abas.forEach((a, i) => {
    const c = convDe(a.s, a.g);
    const ativa = est.vista === 'gotas' && est.atual && a.s === est.atual.s && a.g === est.atual.g;
    box.append(el('div', { class: 'aba-conv' + (ativa ? ' ativa' : '') + (a.fixa ? ' fixa' : ''), onclick: () => abrirConversa(a.s, a.g), title: c.nome + ' · ' + c.servidor_nome },
      bolinha(c.cor, 20, c.roupa, c.forma), el('span', {}, c.nome), c.nao_lidas ? el('b', { class: 'selo-peq' }, String(c.nao_lidas)) : null,
      el('button', { class: 'fixar' + (a.fixa ? ' on' : ''), title: a.fixa ? 'Desafixar' : 'Fixar', onclick: ev => { ev.stopPropagation(); a.fixa = !a.fixa; guardar('gota-abas', est.abas); desenharAbas(); } }, icone('fixar', 13)),
      a.fixa ? null : el('button', { class: 'x', title: 'Fechar', onclick: ev => fecharAba(i, ev) }, '✕')));
  });
  box.hidden = !est.abas.length;
}

// ---------- conversa aberta ----------

let avatar = null, felizAte = 0;

function desenharCab() {
  const c = convAtual(); if (!c) return;
  tema(c);
  if (!avatar) avatar = new Desenho($('#avatar'), { cor: c.cor, roupa: c.roupa, mini: true, forma: c.forma });
  avatar.setCor(c.cor); avatar.setRoupa(c.roupa); avatar.setForma && avatar.setForma(c.forma);
  const k = chave(c.s, c.g);
  const temAprov = Object.values(est.aprov).some(a => a.servidor === c.s);
  avatar.setEstado(est.ocupada[k] ? PENSANDO : temAprov ? PRECISA : Date.now() < felizAte ? FELIZ : PARADO);
  $('#cab-nome').replaceChildren(c.nome, c.papel ? el('em', { class: 'papel' }, c.papel) : '');
  $('#anexar').hidden = true;   // anexar fica no menu "+" (e arrastar/colar continua valendo)
  const pt = $('#parte'); if (pt && !pt.hidden && pt._k !== k) pt.hidden = true;
  $('#texto').placeholder = 'Mensagem para ' + c.nome + '…';
  const ocupada = !!est.ocupada[k];
  const b = $('#enviar'); b.replaceChildren(icone(ocupada && c.v >= 2 ? 'parar' : 'enviar', 20));
  b.classList.toggle('parar', ocupada && c.v >= 2);
  b.title = ocupada ? 'Parar' : 'Enviar';
  b.disabled = ocupada && c.v < 2;
  prontoParaEnviar();
  const onde = c.local ? '' : `${PLAT[c.plataforma] || '🌐'} ${c.servidor_nome} · ${c.online ? 'online' : 'offline (fica na fila)'} · `;
  const prov = c.local ? ((est.provedores.find(p => p.id === (c.efetivo || c.provedor)) || {}).nome || '').replace(/ \(.*/, '') : (c.provedor || '');
  $('#cab-estado').textContent = est.estado[k] || (onde + (c.v < 2 ? 'versão antiga: só pedidos' : c.pronta === false ? '⚠️ Sem conta de IA' : prov || 'pronta'));
}

function prontoParaEnviar() {
  const b = $('#enviar');
  b.classList.toggle('pronto', b.classList.contains('parar') || !!$('#texto').value.trim() || est.anexos.length > 0);
}

function saudacao(c) {
  const h = new Date().getHours(), nome = est.nome;
  const oi = h < 5 ? 'Ainda acordado' : h < 12 ? 'Bom dia' : h < 18 ? 'Boa tarde' : 'Boa noite';
  const abre = oi + (nome ? ', ' + nome : '') + (h < 5 ? '? 🌙' : h < 12 ? '! ☀️' : h < 18 ? '! 👋' : '! 🌙');
  if (!c.local) return [abre, `Aqui é a ${c.nome}, do ${c.servidor_nome}. Eu rodo lá e respondo aqui, com a conversa completa.`];
  if (c.pronta === false) return [abre, `Aqui é a ${c.nome}. Para a gente começar, conecte uma conta de IA em Ajustes › Contas de IA. É rapidinho!`];
  const conv = ['Em que posso te ajudar agora?', 'O que vamos resolver juntos?', 'Quer que eu adiante alguma coisa pra você?', 'Tô por aqui. É só pedir!'];
  return [abre, `Aqui é a ${c.nome}. ${conv[(new Date().getDate() + h) % conv.length]}`];
}

/** Histórico de antes (guardado só neste computador pela janela antiga) — aparece antes do histórico do cérebro. */
function histAntigo(c) {
  if (!c.local) return [];
  try { return JSON.parse(localStorage.getItem('gota-hist-' + c.g) || '[]').map((m, i) => ({ id: 'antiga-' + i, de: m.de === 'eu' ? 'eu' : 'ela', texto: m.de === 'eu' ? (m.mostrar || m.texto) : m.texto, t: (m.t || 0) / 1000, titulo: m.titulo, erro: m.erro, antiga: true })); }
  catch { return []; }
}

async function carregarConversa(primeira) {
  const c = convAtual(); if (!c) return;
  const k = chave(c.s, c.g);
  if (c.v < 2) { est.conv[k] = ler('gota-hist-v1-' + k, []); desenharMensagens(true); return; }
  const l = primeira ? [] : (est.conv[k] || []).filter(m => !m.antiga);
  if (primeira && est.conv[k]) desenharMensagens(true);
  try {
    const r = await apiOk('/servidores/historico', { servidor: c.s, gota: c.g, antes: l.length ? l[0].t : null, limite: 40 });
    const ids = new Set(l.map(m => m.id));
    let novo = [...(r.mensagens || []).filter(m => !ids.has(m.id)), ...l];
    if (primeira && est.conv[k]) {   // eventos que chegaram enquanto carregava
      const ids2 = new Set(novo.map(m => m.id));
      novo = novo.concat(est.conv[k].filter(m => !m.antiga && !ids2.has(m.id) && m.t > ((novo[novo.length - 1] || {}).t || 0)));
    }
    est.mais[k] = !!r.mais;
    if (!est.mais[k]) {
      const antigas = histAntigo(c).filter(m => !novo.length || m.t < novo[0].t);
      novo = [...antigas, ...novo];
    }
    est.conv[k] = novo;
  } catch (e) {
    if (e instanceof SemAcesso) return semAcesso();
    est.conv[k] = est.conv[k] || [];
    aviso(e.message);
  }
  if (est.atual && chave(est.atual.s, est.atual.g) === k) desenharMensagens(primeira);
}

function desenharMensagens(rolarFim) {
  const c = convAtual(); if (!c) return;
  const k = chave(c.s, c.g), box = $('#mensagens');
  const perto = box.scrollHeight - box.scrollTop - box.clientHeight < 80, alturaAntes = box.scrollHeight - box.scrollTop;
  for (const cv of box.querySelectorAll('canvas')) cv._gota && cv._gota.parar();
  box.replaceChildren();
  const l = est.conv[k];
  if (est.mais[k]) box.append(el('button', { class: 'link pequeno mais-msgs', onclick: () => carregarConversa(false) }, 'Carregar mensagens anteriores'));
  if (l && !l.length) {
    const [a, b] = saudacao(c);
    const cv = el('canvas', { class: 'gota-grande' });
    box.append(el('div', { class: 'ola' }, cv, el('p', {}, el('b', {}, a)), el('p', {}, b),
      el('p', { class: 'fraco' }, c.local ? 'Posso organizar arquivos, pesquisar, escrever, instalar programas e falar com as gotas dos seus outros servidores.'
        : 'Ações que não têm volta (enviar, apagar, pagar…) eu confirmo com você antes.')));
    cv._gota = new Desenho(cv, { cor: c.cor, roupa: c.roupa, forma: c.forma });
  }
  if (!l) box.append(el('p', { class: 'fraco pequeno centro' }, 'Carregando a conversa…'));
  (l || []).forEach((m, i) => {
    const ultima = i === l.length - 1;
    if (m.de === 'sistema') { box.append(el('div', { class: 'sistema' }, '— ' + m.texto + ' —')); return; }
    if (m.de === 'eu') {
      box.append(el('div', { class: 'msg eu' + (m.fixada ? ' fixada' : ''), 'data-id': m.id }, acoesMsg(m, c, l, i), textoRico(m.texto),
        (m.anexos || []).length ? el('div', { class: 'pequeno' }, m.anexos.map(n => '📎 ' + n).join('  ')) : null,
        el('span', { class: 'hora' }, m.fixada ? icone('fixar', 11) : null, hora(m.t) + (m.origem && m.origem.startsWith('remoto:') ? ' · pelo ' + m.origem.slice(7) : ''))),
        ...[reacoesMsg(m, c)].filter(Boolean));
      return;
    }
    box.append(el('div', { class: 'msg dela' + (m.erro ? ' erro' : '') + (m.fixada ? ' fixada' : ''), 'data-id': m.id }, acoesMsg(m, c, l, i), m.titulo ? el('div', { class: 'titulo' }, m.titulo) : null,
      textoRico(semMarcas(m.texto) || '(sem texto)'), el('span', { class: 'hora' }, m.fixada ? icone('fixar', 11) : null, hora(m.t))), ...[reacoesMsg(m, c)].filter(Boolean));
    for (const a of acoesDe(m.texto)) {
      const r = rotulo(a, !c.local); if (!r) continue;
      const so = r.startsWith('📱');
      box.append(el('button', { class: 'acao' + (so ? ' so-celular' : ''), disabled: so, onclick: async ev => {
        const b = ev.currentTarget; b.disabled = true;
        try { await executar(a, c); } catch (e) { aviso(e.message); } finally { setTimeout(() => { b.disabled = false; }, 1200); }
      } }, el('b', {}, r), el('small', {}, detalhe(a))));
    }
    const ops = ultima ? opcoesDe(m.texto) : [];
    if (ops.length) {
      const col = el('div', { class: 'opcoes' });
      ops.forEach((o, j) => {
        const vis = o.replace(/\s+[0-9a-f]{4}$/, '');
        col.append(el('button', { class: 'opcao' + (j === 0 ? ' primeira' : ''), disabled: !!est.ocupada[k], onclick: () => enviar(o, vis === o ? o : `${vis} (${o.slice(-4)})`) }, vis));
      });
      box.append(col);
    }
  });
  desenharFixadas(c, l || []);
  if (est.ocupada[k]) box.append(el('div', { class: 'digitando' }, el('i'), el('i'), el('i'),
    est.estado[k] && est.estado[k] !== 'Pensando…' ? el('span', {}, est.estado[k]) : null));
  if (rolarFim || perto) box.scrollTop = box.scrollHeight;
  else box.scrollTop = box.scrollHeight - alturaAntes;
}

function desenharPilulas() {
  const box = $('#pilulas'); box.replaceChildren();
  const c = convAtual();
  const l = c && c.local ? est.pilulas : [];
  box.hidden = !l.length;
  for (const p of l) box.append(el('button', { class: 'pilula', onclick: () => pilula(p) }, icone(iconePilula(p), 15), semEmoji(p.rotulo)));
}

async function pilula(p) {
  if (p.acao === 'uso') return mostrarVista('uso');
  if (p.texto) enviar(p.texto, p.rotulo);
}

/** Tira o emoji do começo de um rótulo (a interface usa os ícones de traço no lugar). */
function semEmoji(t) { return String(t || '').replace(/^[\p{Extended_Pictographic}\u{FE0F}\u{200D}\s]+/u, '') || t; }
function iconePilula(p) {
  const r = (p.rotulo || '').toLowerCase();
  return p.acao === 'uso' || r.includes('uso') ? 'uso' : r.includes('dia') ? 'dia' : r.includes('ideia') ? 'ideia' : r.includes('semana') || r.includes('agenda') ? 'calendario' : 'brilho';
}

const REACOES = ['👍', '❤️', '😂', '🎉', '🙏', '👀', '✅', '🔥'];
const v2 = c => c && c.v >= 2;

/** Barra que aparece ao passar o mouse numa mensagem: reagir, responder e "…" (todas as ações). */
function acoesMsg(m, c, l, i) {
  const bt = (ic, dica, fn) => el('button', { type: 'button', title: dica, 'aria-label': dica, onclick: ev => { ev.stopPropagation(); fn(ev); } }, icone(ic, 15));
  const real = v2(c) && !m.antiga && !String(m.id || '').startsWith('erro-');
  return el('span', { class: 'msg-acoes' },
    real ? bt('emoji', 'Reagir', ev => menuReagir(ev.currentTarget, m, c)) : null,
    bt('responder', 'Responder', () => citar(semMarcas(m.texto || ''))),
    bt('mais-h', 'Mais ações', ev => menuMsg(ev.currentTarget, m, c, l, i)));
}

/** Linha de item dos menus: ícone + texto (+ "›" quando abre um submenu). */
function itemMenu(ic, txt, fn, extra = {}) {
  return el('button', { class: 'menu-linha' + (extra.perigo ? ' perigo-txt' : ''), disabled: !!extra.desligado, onclick: ev => { ev.stopPropagation(); if (!extra.sub) fecharMenu(); fn(ev); } },
    icone(ic, 16), el('span', { class: 'menu-txt' }, txt), extra.sub ? el('span', { class: 'menu-sub' }, '›') : null, extra.dica ? el('small', { class: 'menu-dica' }, extra.dica) : null);
}

function menuEm(ancora, filhos, lado = 'baixo') {
  const m = $('#menu-flutuante');
  m.replaceChildren(...filhos.filter(Boolean));
  m.hidden = false;
  const r = ancora.getBoundingClientRect();
  const x = lado === 'cima' ? r.left : Math.min(r.left, innerWidth - m.offsetWidth - 8);
  m.style.left = Math.max(8, Math.min(x, innerWidth - m.offsetWidth - 8)) + 'px';
  let y = lado === 'cima' ? r.top - m.offsetHeight - 6 : r.bottom + 4;
  if (y + m.offsetHeight > innerHeight - 8) y = r.top - m.offsetHeight - 4;
  m.style.top = Math.max(8, y) + 'px';
  m._ancora = ancora;
}

/** O "…" da mensagem: responder, copiar, reagir, ouvir, encaminhar, fixar, refazer e apagar. */
function menuMsg(ancora, m, c, l, i) {
  const texto = semMarcas(m.texto || '');
  const real = v2(c) && !m.antiga && !String(m.id || '').startsWith('erro-');
  const ultimaDela = m.de === 'ela' && l && i === l.length - 1;
  const pedido = ultimaDela ? [...l.slice(0, i)].reverse().find(x => x.de === 'eu') : null;
  const k = chave(c.s, c.g);
  menuEm(ancora, [
    itemMenu('responder', 'Responder', () => citar(texto)),
    itemMenu('copiar', 'Copiar mensagem', async () => { try { await navigator.clipboard.writeText(texto); aviso('Copiado.'); } catch { aviso('Não deu para copiar.'); } }),
    real ? itemMenu('emoji', 'Reagir', () => menuReagir(ancora, m, c), { sub: true }) : null,
    'speechSynthesis' in window ? itemMenu('ouvir', 'Ler em voz alta', () => lerEmVozAlta(texto)) : null,
    itemMenu('encaminhar', 'Encaminhar para outra gota', () => menuEncaminhar(ancora, m, c), { sub: true }),
    el('div', { class: 'menu-sep' }),
    real ? itemMenu('fixar', m.fixada ? 'Desafixar' : 'Fixar', () => mudarMsg(c, m, 'fixar', !m.fixada)) : null,
    pedido && v2(c) ? itemMenu('refazer', 'Refazer resposta', () => refazer(c, m, pedido), { desligado: !!est.ocupada[k] }) : null,
    real ? el('div', { class: 'menu-sep' }) : null,
    real ? itemMenu('lixo', 'Apagar', async () => { if (confirm('Apagar esta mensagem da conversa? Some em todos os aparelhos.')) await mudarMsg(c, m, 'apagar'); }, { perigo: true }) : null,
  ]);
}

function menuReagir(ancora, m, c) {
  const minhas = m.reacoes || [];
  menuEm(ancora, [el('div', { class: 'reagir-linha' }, ...REACOES.map(e => el('button', { class: 'reagir-bt' + (minhas.includes(e) ? ' sel' : ''), title: 'Reagir com ' + e,
    onclick: ev => { ev.stopPropagation(); fecharMenu(); mudarMsg(c, m, 'reagir', e); } }, e)))]);
}

function menuEncaminhar(ancora, m, c) {
  const alvos = conversas().filter(x => x.v >= 2 && !(x.s === c.s && x.g === c.g));
  menuEm(ancora, [el('div', { class: 'menu-tit' }, 'Encaminhar para'),
    ...alvos.slice(0, 30).map(x => el('button', { class: 'menu-linha', onclick: async ev => {
      ev.stopPropagation(); fecharMenu();
      const quem = m.de === 'eu' ? 'você' : c.nome;
      const texto = `Encaminhado da conversa com ${c.nome} (${quem} escreveu):\n\n` + semMarcas(m.texto || '').split('\n').map(t => '> ' + t).join('\n');
      try { await apiOk('/servidores/enviar', { servidor: x.s, gota: x.g, texto }); aviso('Encaminhado para ' + x.nome + '.'); }
      catch (e) { aviso(e.message); }
    } }, bolinha(x.cor, 20, x.roupa, x.forma), el('span', { class: 'menu-txt' }, x.nome), el('small', { class: 'menu-dica' }, x.local ? '' : x.servidor_nome))),
    alvos.length ? null : el('p', { class: 'fraco pequeno', style: 'padding:6px 10px' }, 'Nenhuma outra gota com conversa completa.')]);
}

/** Reagir, fixar ou apagar no servidor da gota (o evento "msg" atualiza as outras janelas). */
async function mudarMsg(c, m, acao, valor) {
  const k = chave(c.s, c.g);
  try {
    const r = await apiOk('/servidores/op', { servidor: c.s, op: 'msg', args: { gota: c.g, id: m.id, acao, valor } });
    aplicarMsg(k, m.id, r.apagada ? null : r.msg);
    if (acao === 'fixar') aviso(valor ? 'Mensagem fixada.' : 'Mensagem desafixada.');
  } catch (e) { aviso(/desconhecida/.test(e.message) ? 'O servidor dessa gota é de uma versão antiga: atualize a Gota lá.' : e.message); }
}

function aplicarMsg(k, id, msg) {
  const l = est.conv[k]; if (!l) return;
  const i = l.findIndex(x => x.id === id); if (i < 0) return;
  if (msg) l[i] = Object.assign({}, l[i], { reacoes: msg.reacoes, fixada: msg.fixada });
  else l.splice(i, 1);
  if (est.atual && chave(est.atual.s, est.atual.g) === k && est.vista === 'gotas') desenharMensagens(false);
}

/** Refazer: apaga a última resposta e o pedido dela e manda o pedido de novo. */
async function refazer(c, resp, pedido) {
  try {
    await apiOk('/servidores/op', { servidor: c.s, op: 'msg', args: { gota: c.g, id: resp.id, acao: 'apagar' } });
    await apiOk('/servidores/op', { servidor: c.s, op: 'msg', args: { gota: c.g, id: pedido.id, acao: 'apagar' } });
    const k = chave(c.s, c.g);
    est.conv[k] = (est.conv[k] || []).filter(x => x.id !== resp.id && x.id !== pedido.id);
    enviar('Responda de novo, de outro jeito, a este pedido:\n\n' + pedido.texto, pedido.texto);
  } catch (e) { aviso(e.message); }
}

function reacoesMsg(m, c) {
  if (!(m.reacoes || []).length) return null;
  return el('div', { class: 'reacoes ' + (m.de === 'eu' ? 'eu' : 'dela') }, ...m.reacoes.map(e => el('button', { class: 'reacao', title: 'Tirar a reação', onclick: () => mudarMsg(c, m, 'reagir', e) }, e)));
}

/** Faixa com as mensagens fixadas da conversa (clicar leva até a mensagem). */
function desenharFixadas(c, l) {
  const fx = l.filter(m => m.fixada);
  let b = $('#fixadas');
  if (!fx.length) { if (b) b.hidden = true; return; }
  if (!b) { b = el('div', { id: 'fixadas' }); $('#mensagens').before(b); }
  b.hidden = false;
  const ult = fx[fx.length - 1];
  b.replaceChildren(...[icone('fixar', 14), el('button', { class: 'fixadas-txt', onclick: () => irPara(ult.id) }, el('b', {}, fx.length > 1 ? `${fx.length} fixadas` : 'Fixada'), ' ', semMarcas(ult.texto).replace(/\s+/g, ' ').slice(0, 140)),
    fx.length > 1 ? el('button', { class: 'link pequeno', onclick: ev => menuEm(ev.currentTarget, fx.slice().reverse().map(m => itemMenu('fixar', semMarcas(m.texto).replace(/\s+/g, ' ').slice(0, 60), () => irPara(m.id)))) }, 'Ver todas') : null].filter(Boolean));
}

function irPara(id) {
  const e = $('#mensagens').querySelector(`[data-id="${CSS.escape(id)}"]`);
  if (!e) { aviso('Essa mensagem é mais antiga: carregue as anteriores.'); return; }
  e.scrollIntoView({ block: 'center', behavior: 'smooth' });
  e.classList.add('piscar'); setTimeout(() => e.classList.remove('piscar'), 1600);
}

// ---------- menu "+" do compositor: anexar, habilidade, pergunta à parte, nova conversa ----------

function menuMaisCompositor(ev) {
  const c = convAtual(); if (!c) return;
  menuEm(ev.currentTarget, [
    itemMenu('clipe', 'Anexar arquivos', () => $('#arquivo').click(), { desligado: !v2(c) }),
    itemMenu('brilho', 'Usar uma habilidade', () => menuHabilidades(ev.currentTarget || $('#mais-comp')), { sub: true, desligado: !v2(c) }),
    itemMenu('pergunta', 'Pergunta à parte', () => abrirParte(), { desligado: !v2(c), dica: 'fora do chat' }),
    Reconhecedor ? itemMenu('mic', 'Ditar', () => ditar()) : null,
    el('div', { class: 'menu-sep' }),
    itemMenu('nova', 'Nova conversa', () => $('#nova-conversa').click()),
  ], 'cima');
}

async function menuHabilidades(ancora) {
  const c = convAtual(); if (!c) return;
  if (!est.habilidades || est.habServ !== c.s) {
    try { est.habilidades = (await apiOk('/servidores/op', { servidor: c.s, op: 'habilidades', args: {} })).habilidades || []; est.habServ = c.s; }
    catch { est.habilidades = []; }
  }
  menuEm(ancora, [el('div', { class: 'menu-tit' }, 'Só para a próxima mensagem'),
    ...est.habilidades.map(h => itemMenu('brilho', h.nome, () => { est.habilidade = h; desenharHabilidade(); $('#texto').focus(); }, { dica: '' })),
    est.habilidades.length ? null : el('p', { class: 'fraco pequeno', style: 'padding:6px 10px' }, 'Esse servidor ainda não tem habilidades (atualize a Gota lá).'),
    el('div', { class: 'menu-sep' }), itemMenu('loja', 'Ver todas na Loja', () => mostrarVista('loja'))], 'cima');
}

function desenharHabilidade() {
  let b = $('#hab-resp');
  if (!est.habilidade) { if (b) b.remove(); return; }
  if (!b) { b = el('div', { id: 'hab-resp', class: 'citacao-resp hab' }); $('#form-msg').before(b); }
  b.replaceChildren(icone('brilho', 14), el('span', {}, 'Habilidade: ', el('b', {}, est.habilidade.nome)), el('button', { type: 'button', title: 'Tirar', onclick: () => { est.habilidade = null; desenharHabilidade(); } }, icone('fechar', 14)));
}

// pergunta à parte: painel ao lado; a gota responde numa sessão separada, sem entrar na conversa
function abrirParte() {
  const c = convAtual(); if (!c) return;
  let p = $('#parte');
  if (!p) { p = el('aside', { id: 'parte' }); $('#vista-gotas').append(p); }
  const k = chave(c.s, c.g);
  est.partes = est.partes || {};
  const lista = est.partes[k] = est.partes[k] || [];
  const campo = el('textarea', { rows: 2, maxlength: 4000, placeholder: `Pergunte à ${c.nome} sem mexer na conversa…` });
  const corpo = el('div', { class: 'parte-corpo' });
  const desenhar = () => {
    corpo.replaceChildren(...(lista.length ? [] : [el('p', { class: 'fraco pequeno' }, 'Use para tirar uma dúvida rápida. A resposta fica só aqui: não entra no chat nem no que a gota lembra da conversa.')]),
      ...lista.map(x => el('div', { class: 'parte-item' }, el('div', { class: 'parte-q' }, x.pergunta),
        x.estado === 'trabalhando' ? el('div', { class: 'digitando' }, el('i'), el('i'), el('i'))
          : el('div', { class: 'parte-r' + (x.estado === 'erro' ? ' erro-txt' : '') }, textoRico(semMarcas(x.resposta)),
            x.estado === 'pronta' ? el('div', { class: 'linha' }, el('button', { class: 'link pequeno', onclick: () => navigator.clipboard.writeText(semMarcas(x.resposta)).then(() => aviso('Copiado.')) }, 'Copiar'),
              el('button', { class: 'link pequeno', onclick: () => citar(semMarcas(x.resposta)) }, 'Citar na conversa')) : null))));
    corpo.scrollTop = corpo.scrollHeight;
  };
  const perguntar = async () => {
    const t = campo.value.trim(); if (!t) return;
    campo.value = '';
    const ctxTxt = (est.conv[k] || []).filter(m => m.de !== 'sistema').slice(-6).map(m => (m.de === 'eu' ? 'Pessoa: ' : c.nome + ': ') + semMarcas(m.texto).slice(0, 600)).join('\n');
    const x = { pergunta: t, estado: 'trabalhando', resposta: '' };
    lista.push(x); desenhar();
    try {
      const r = await apiOk('/servidores/op', { servidor: c.s, op: 'pergunta', args: { gota: c.g, texto: t, contexto: ctxTxt } });
      for (let n = 0; n < 200 && x.estado === 'trabalhando'; n++) {
        await esperar(n < 5 ? 1500 : 3000);
        const e = await apiOk('/servidores/op', { servidor: c.s, op: 'pergunta_estado', args: { id: r.id } });
        if (e.estado !== 'trabalhando') Object.assign(x, { estado: e.estado, resposta: e.resposta });
      }
    } catch (e) { Object.assign(x, { estado: 'erro', resposta: /desconhecida/.test(e.message) ? 'O servidor dessa gota é de uma versão antiga.' : e.message }); }
    if ($('#parte') === p && !p.hidden) desenhar();
  };
  campo.addEventListener('keydown', ev => { if (ev.key === 'Enter' && !ev.shiftKey) { ev.preventDefault(); perguntar(); } });
  p.hidden = false; p._k = k;
  p.replaceChildren(el('header', {}, icone('pergunta', 16), el('b', {}, 'Pergunta à parte'), el('span', { class: 'fraco pequeno' }, c.nome),
    el('button', { class: 'redondo', title: 'Fechar', onclick: () => { p.hidden = true; } }, icone('fechar', 16))),
    corpo, el('div', { class: 'parte-campo' }, campo, el('button', { class: 'enviar pronto', title: 'Perguntar', onclick: perguntar }, icone('enviar', 18))));
  desenhar(); campo.focus();
}

function citar(t) {
  est.citacao = t.replace(/\s+/g, ' ').slice(0, 280);
  let c = $('#citacao-resp');
  if (!c) { c = el('div', { id: 'citacao-resp', class: 'citacao-resp' }); $('#form-msg').before(c); }
  c.replaceChildren(icone('responder', 14), el('span', {}, est.citacao), el('button', { type: 'button', title: 'Tirar a citação', onclick: () => { est.citacao = ''; c.remove(); } }, icone('fechar', 14)));
  $('#texto').focus();
}

function lerEmVozAlta(t) {
  const s = window.speechSynthesis;
  if (s.speaking) { s.cancel(); return; }
  const u = new SpeechSynthesisUtterance(t.replace(/[*_`#>|]/g, '').slice(0, 4000));
  u.lang = 'pt-BR';
  s.speak(u);
}

let ditado = null;
/** Ditado pelo reconhecimento de voz do navegador (o texto vai para o campo; você revisa e envia). */
function ditar() {
  const b = $('#ditar');
  if (ditado) { ditado.stop(); return; }
  const r = new Reconhecedor();
  r.lang = 'pt-BR'; r.interimResults = true; r.continuous = true;
  const base = $('#texto').value ? $('#texto').value.replace(/\s*$/, ' ') : '';
  r.onresult = ev => { $('#texto').value = base + [...ev.results].map(x => x[0].transcript).join(''); ajustarTexto(); };
  r.onend = () => { ditado = null; b.classList.remove('ditando'); };
  r.onerror = ev => { if (ev.error !== 'aborted' && ev.error !== 'no-speech') aviso('Ditado: ' + (ev.error === 'not-allowed' ? 'o microfone não foi liberado.' : ev.error)); };
  try { r.start(); ditado = r; b.classList.add('ditando'); } catch (e) { aviso(e.message); }
}

// ---------- modelo e esforço por conversa ----------

async function desenharModelos() {
  const c = convAtual(), sel = $('#sel-modelo'), esf = $('#sel-esforco');
  if (!c) return;
  const k = chave(c.s, c.g), cfg = est.cfgConv[k] || {};
  esf.value = cfg.esforco || ''; esf.hidden = c.v < 2;
  sel.hidden = c.v < 2;
  sel.replaceChildren(el('option', { value: '' }, 'Modelo da gota'));
  if (c.v < 2) return;
  const prov = c.efetivo || c.provedor;
  const mk = c.s + ':' + prov;
  if (!est.modelos[mk]) {
    est.modelos[mk] = [];
    try {
      const r = c.local ? await api('/modelos', { provedor: prov }) : await apiOk('/servidores/op', { servidor: c.s, op: 'modelos', args: { provedor: prov } });
      est.modelos[mk] = (r.modelos || []).filter(Boolean).slice(0, 200);
    } catch {}
  }
  for (const m of est.modelos[mk]) sel.append(el('option', { value: m, selected: m === cfg.modelo }, m.replace(/^claude-/, '')));
  if (cfg.modelo && !est.modelos[mk].includes(cfg.modelo)) sel.append(el('option', { value: cfg.modelo, selected: true }, cfg.modelo));
}

function salvarCfgConv() {
  const c = convAtual(); if (!c) return;
  est.cfgConv[chave(c.s, c.g)] = { modelo: $('#sel-modelo').value, esforco: $('#sel-esforco').value };
  guardar('gota-cfg-conversas', est.cfgConv);
}

// ---------- enviar ----------

async function enviar(texto, mostrar) {
  const c = convAtual();
  texto = String(texto || '').trim();
  if (!c) return;
  const k = chave(c.s, c.g);
  const anexos = est.anexos.map(a => a.caminho);
  if (est.ocupada[k] || (!texto && !anexos.length)) return;
  est.anexos = []; desenharAnexos();
  est.ocupada[k] = true; est.estado[k] = c.local ? 'Pensando…' : 'Enviando…';
  desenharCab(); desenharMensagens(true); desenharLista();
  if (c.v < 2) return enviarV1(c, texto);
  const cfg = est.cfgConv[k] || {};
  try {
    await apiOk('/servidores/enviar', { servidor: c.s, gota: c.g, texto, mostrar: mostrar || undefined, anexos, modelo: cfg.modelo || undefined, esforco: cfg.esforco || undefined });
    if (!c.local) est.estado[k] = c.online ? 'Pensando…' : 'Guardado: será feito quando o servidor ligar';
  } catch (e) {
    est.ocupada[k] = false; delete est.estado[k];
    if (e instanceof SemAcesso) return semAcesso();
    (est.conv[k] = est.conv[k] || []).push({ id: 'erro-' + Date.now(), de: 'ela', texto: 'Não consegui enviar: ' + e.message, t: Date.now() / 1000, erro: true });
  }
  desenharCab(); desenharMensagens(true); desenharLista();
}

async function enviarV1(c, texto) {
  const k = chave(c.s, c.g), l = est.conv[k] = est.conv[k] || [];
  l.push({ id: 'eu-' + Date.now(), de: 'eu', texto, t: Date.now() / 1000 });
  desenharMensagens(true);
  try {
    const r = await api('/rede/pedir', { aparelho: c.s, gota: c.g, texto, esperar: true, tempo: 200 });
    l.push({ id: 'ela-' + Date.now(), de: 'ela', texto: r.erro || r.resposta || r.aviso || '(sem resposta)', erro: !!r.erro || r.erro_remoto, t: Date.now() / 1000 });
  } catch (e) { l.push({ id: 'erro-' + Date.now(), de: 'ela', texto: e.message, erro: true, t: Date.now() / 1000 }); }
  guardar('gota-hist-v1-' + k, l.slice(-300));
  est.ocupada[k] = false; delete est.estado[k];
  desenharCab(); desenharMensagens(true);
}

function notificar(c, texto) {
  if (!('Notification' in window) || Notification.permission !== 'granted') return;
  try {
    const n = new Notification(c ? c.nome : 'Gota', { body: String(texto || '').slice(0, 180), icon: 'gota.svg', tag: 'gota-' + (c ? chave(c.s, c.g) : '') });
    n.onclick = () => { window.focus(); if (c) abrirConversa(c.s, c.g); n.close(); };
  } catch {}
}

async function anexar(arquivos) {
  for (const f of arquivos) {
    if (est.anexos.length >= 6) { aviso('No máximo 6 anexos por mensagem.'); break; }
    const c = convAtual();
    const max = c && !c.local ? 12 : 25;
    if (f.size > max * 1024 * 1024) { aviso(`${f.name}: grande demais (máximo ${max} MB${c && !c.local ? ' para outro servidor' : ''}).`); continue; }
    try {
      const dados = await new Promise((ok, erro) => {
        const r = new FileReader(); r.onload = () => ok(String(r.result).split(',')[1] || ''); r.onerror = erro; r.readAsDataURL(f);
      });
      const r = await api('/arquivo', { nome: f.name || 'colado.png', dados });
      est.anexos.push({ nome: r.nome || f.name, caminho: r.caminho });
    } catch (e) { aviso(e.message); }
  }
  desenharAnexos();
}

function desenharAnexos() {
  const box = $('#anexos'); box.replaceChildren();
  est.anexos.forEach((a, i) => box.append(el('span', { class: 'chip' }, '📎 ' + a.nome,
    el('button', { title: 'Tirar', onclick: () => { est.anexos.splice(i, 1); desenharAnexos(); } }, '✕'))));
  prontoParaEnviar();
}

// ---------- eventos (deste cérebro e, pelo tipo "remoto", dos outros servidores) ----------

function tratarEvento(s, e) {
  const k = chave(s, e.gota || '');
  const c = e.gota ? convDe(s, e.gota) : null;
  const aberta = est.vista === 'gotas' && est.atual && est.atual.s === s && est.atual.g === e.gota;
  switch (e.tipo) {
    case 'conversa': {
      const m = e.msg; if (!m) break;
      const l = est.conv[k];
      if (l && !l.some(x => x.id === m.id)) l.push(m);
      if (c && m.de !== 'sistema') {
        c.ultima = { de: m.de, texto: String(m.texto || '').slice(0, 90), t: m.t };
        const g = (est.servidores.find(x => x.id === s) || { gotas: [] }).gotas.find(x => x.id === e.gota);
        if (g) g.ultima = c.ultima;
        if (m.de === 'ela') {
          est.ocupada[k] = false; delete est.estado[k];
          if (aberta && !document.hidden) { felizAte = Date.now() + 1400; api(s === 'local' ? '/conversas/lida' : '/servidores/lida', { servidor: s, gota: e.gota }).catch(() => {}); }
          else if (g) { g.nao_lidas = (g.nao_lidas || 0) + 1; if (est.ultimas && est.ultimas[k]) est.ultimas[k].nao_lidas = g.nao_lidas; }
          if (document.hidden || !aberta) notificar(c, (m.titulo ? m.titulo + ': ' : '') + semMarcas(m.texto));
        }
      }
      break;
    }
    case 'trabalho':
      if (c && e.texto) { est.estado[k] = (e.origem === 'terminal' ? '🖥️ Terminal: ' : '') + e.texto; if (e.origem !== 'terminal') est.ocupada[k] = true; }
      break;
    case 'parcial': if (c && e.texto) est.estado[k] = String(e.texto).slice(-140); break;
    case 'pronto': if (c) { delete est.estado[k]; if (e.origem === 'remoto' || e.origem === 'rotina' || e.origem === 'rede') est.ocupada[k] = false; } break;
    case 'lida': { const g = (est.servidores.find(x => x.id === s) || { gotas: [] }).gotas.find(x => x.id === e.gota); if (g) g.nao_lidas = 0; break; }
    case 'aviso': if (e.texto) aviso(e.texto); break;
    case 'logins': if ((e.avisos || []).length) aviso('🔑 ' + e.avisos[0].texto); break;   // login perto de vencer (Renovar por 1 ano)
    case 'aprovar': est.aprov[s + ':' + e.id] = Object.assign({}, e, { servidor: s }); desenharAprovacoes(); if (document.hidden) notificar(null, 'Pedido de permissão: ' + e.texto); break;
    case 'aprovado': delete est.aprov[s + ':' + e.id]; desenharAprovacoes(); break;
    case 'msg': aplicarMsg(k, e.id, e.apagada ? null : e.msg); break;
    case 'topico': TELAS.topicos && est.vista === 'topicos' && mostrarVista('topicos'); break;
    case 'fluxo': if (est.vista === 'fluxos' && !telaAtiva().editor) mostrarVista('fluxos'); break;
  }
}

function aplicarEvento(e) {
  if (e.tipo === 'remoto' && e.ev) {
    const s = est.servidores.find(x => x.id === e.servidor);
    if (s && e.servidor_nome) s.nome = e.servidor_nome;
    tratarEvento(e.servidor, e.ev);
  } else if (e.tipo !== 'mensagem') tratarEvento('local', e);
  desenharCab();
  if (est.vista === 'gotas') desenharMensagens(false);
  agendarLista();
}

let listaT = 0;
function agendarLista() { clearTimeout(listaT); listaT = setTimeout(() => { desenharLista(); desenharAbas(); }, 250); }

function desenharAprovacoes() {
  const box = $('#aprovacoes'); box.replaceChildren();
  for (const [ch, a] of Object.entries(est.aprov)) {
    const s = est.servidores.find(x => x.id === a.servidor);
    const responder = async r => {
      delete est.aprov[ch]; desenharAprovacoes(); desenharCab();
      try {
        const res = a.servidor === 'local' ? await api('/aprovacao', { id: a.id, resposta: r }) : await apiOk('/servidores/aprovar', { servidor: a.servidor, id: a.id, resposta: r });
        if (!res.ok) aviso('Já tinha sido respondido em outro aparelho.');
      } catch (e) { aviso(e.message); }
    };
    box.append(el('div', { class: 'aprovar' }, el('b', {}, a.fluxo ? `🔀 Fluxo pede aprovação${a.servidor !== 'local' && s ? ' (' + s.nome + ')' : ''}` : `🔐 ${a.servidor === 'local' ? 'O Claude do Terminal' : (s ? s.nome : 'Um servidor')} pede permissão`), el('div', {}, a.texto || ''),
      a.detalhe ? el('div', { class: 'det' }, a.detalhe) : null,
      el('div', { class: 'linha' }, el('button', { class: 'principal', onclick: () => responder('permitir') }, 'Permitir'),
        el('button', { class: 'perigo', onclick: () => responder('negar') }, 'Negar'),
        a.servidor === 'local' && !a.fluxo ? el('button', { class: 'link', onclick: () => responder('terminal') }, 'Responder no Terminal') : null)));
  }
}

async function ouvirEventos() {
  for (;;) {
    try {
      const r = await api('/eventos', { desde: est.seq, esperar: 25 });
      const primeira = est.seq < 0;
      est.seq = r.seq;
      for (const e of r.eventos || []) if (!primeira || e.tipo === 'aprovar') aplicarEvento(e);
    } catch (e) {
      if (e instanceof SemAcesso) return semAcesso();
      await esperar(3000);
    }
  }
}

// ---------- barra lateral (trilho) e outras telas ----------

const ITENS = [
  { id: 'gotas', nome: 'Gotas', icone: 'gotas' }, { id: 'fluxos', nome: 'Fluxos', icone: 'fluxos' }, { id: 'topicos', nome: 'Tópicos', icone: 'topicos' },
  { id: 'uso', nome: 'Uso', icone: 'uso' }, { id: 'biblioteca', nome: 'Biblioteca', icone: 'biblioteca' }, { id: 'email', nome: 'E-mail', icone: 'email' },
  { id: 'crm', nome: 'CRM', icone: 'crm' }, { id: 'loja', nome: 'Loja', icone: 'loja' },
];
const FIXOS_PADRAO = ['gotas', 'fluxos', 'topicos', 'uso', 'biblioteca', 'email'];

function desenharTrilho() {
  const fixos = ler('gota-trilho', FIXOS_PADRAO);
  const box = $('#trilho-itens'); box.replaceChildren();
  for (const it of ITENS.filter(i => i.id === 'gotas' || fixos.includes(i.id))) {
    const nl = it.id === 'gotas' ? conversas().reduce((s, c) => s + (c.nao_lidas || 0), 0) : 0;
    box.append(el('button', { class: 'trilho-bt' + (est.vista === it.id ? ' ativo' : ''), 'data-dica': it.nome, 'aria-label': it.nome, onclick: () => mostrarVista(it.id) },
      el('span', { class: 'ic' }, icone(it.icone, 21)), el('small', {}, it.nome), nl ? el('b', { class: 'selo-peq' }, nl > 99 ? '99+' : String(nl)) : null));
  }
}

function menuMais(ev) {
  const fixos = ler('gota-trilho', FIXOS_PADRAO);
  const m = $('#menu-flutuante');
  m.replaceChildren(el('div', { class: 'menu-tit' }, 'Todas as telas'), ...ITENS.filter(i => i.id !== 'gotas').map(i => el('div', { class: 'menu-item' },
    el('button', { class: 'menu-abrir', onclick: () => { fecharMenu(); mostrarVista(i.id); } }, icone(i.icone, 18), ' ', i.nome),
    el('button', { class: 'fixar' + (fixos.includes(i.id) ? ' on' : ''), title: fixos.includes(i.id) ? 'Desafixar da barra' : 'Fixar na barra', onclick: () => {
      guardar('gota-trilho', fixos.includes(i.id) ? fixos.filter(x => x !== i.id) : [...fixos, i.id]); desenharTrilho(); menuMais(ev);
    } }, icone('fixar', 15)))));
  abrirMenu(ev.currentTarget || $('#bt-mais'));
}

function abrirMenu(ancora) {
  const m = $('#menu-flutuante'), r = ancora.getBoundingClientRect();
  m.hidden = false;
  m.style.left = Math.min(r.right + 6, innerWidth - m.offsetWidth - 8) + 'px';
  m.style.top = Math.max(8, Math.min(r.top, innerHeight - m.offsetHeight - 8)) + 'px';
}
function fecharMenu() { const m = $('#menu-flutuante'); m.hidden = true; m._ancora = null; }

function menuServidores(ev) {
  const m = $('#menu-flutuante');
  const sv = est.servidores.find(s => s.id === est.filtroServ);
  const item = (txt, fn, cls = '') => el('button', { class: 'menu-linha ' + cls, onclick: () => { fecharMenu(); fn(); } }, txt);
  m.replaceChildren(el('div', { class: 'menu-tit' }, 'Servidores'),
    item((est.filtroServ === 'todos' ? '✓ ' : '') + 'Todos os servidores', () => { est.filtroServ = 'todos'; desenharLista(); }),
    ...est.servidores.map(s => item((est.filtroServ === s.id ? '✓ ' : '') + (PLAT[(s.servidor || {}).plataforma] || '🌐') + ' ' + s.nome + (s.id === 'local' ? ' (Local)' : s.online ? '' : ' · offline'),
      () => { est.filtroServ = s.id; desenharLista(); })),
    el('div', { class: 'menu-sep' }),
    item('＋ Adicionar servidor', () => abrirConfig('servidores')),
    item('↻ Reiniciar ' + (sv ? sv.nome : 'este computador'), () => reiniciarServidor(sv ? sv.id : 'local')),
    item('⚙️ Configurações do servidor', () => abrirConfig('servidores', sv ? sv.id : 'local')));
  abrirMenu(ev.currentTarget);
}

async function reiniciarServidor(sid) {
  const s = est.servidores.find(x => x.id === sid);
  if (!confirm(`Reiniciar o cérebro do ${s ? s.nome : 'servidor'}? As respostas em andamento param.`)) return;
  try { await apiOk('/servidores/reiniciar', { servidor: sid }); aviso('Reiniciando… volta em alguns segundos.'); } catch (e) { aviso(e.message); }
}

function mostrarVista(v) {
  est.vista = v;
  fecharMenu();
  $('#vista-gotas').hidden = v !== 'gotas';
  $('#vista-outra').hidden = v === 'gotas';
  document.body.classList.toggle('vendo-tela', v !== 'gotas');
  desenharTrilho(); desenharAbas();
  if (v === 'gotas') { desenharMensagens(true); return; }
  const it = ITENS.find(i => i.id === v), t = TELAS[v];
  $('#vista-titulo').textContent = it ? it.nome : v;
  $('#vista-acoes').replaceChildren();
  const box = $('#vista-conteudo');
  box.replaceChildren(el('p', { class: 'fraco' }, 'Carregando…'));
  if (!t) { box.replaceChildren(el('p', { class: 'fraco' }, 'Em breve.')); return; }
  Promise.resolve(t(ctx)).then(nos => { if (est.vista === v) box.replaceChildren(...[].concat(nos || [])); })
    .catch(e => { if (e instanceof SemAcesso) return semAcesso(); box.replaceChildren(el('p', { class: 'erro-txt' }, e.message)); });
}

const ctx = ctxTelas({ Desenho, api, apiOk, aviso, abrir, bolinha, hora, el, icone, textoRico, conversas, servidores: () => est.servidores,
  servidorFiltro: () => est.filtroServ, abrirConversa, recarregar: () => mostrarVista(est.vista), acoes: () => $('#vista-acoes'),
  enviarPara: (s, g, texto) => { abrirConversa(s, g); return enviar(texto); }, PLAT, atualizarServidores: () => carregarServidores() });

// ---------- configurações ----------

const ABAS = { geral: abaGeral, contas: abaContas, gotas: abaGotas, servidores: abaServidores, rede: abaRede, lembretes: abaLembretes, novidades: abaNovidades };
const BUSCA_CONFIG = { geral: 'nome jeito escrever modo simples notificações avisos sobre aparência', contas: 'claude chatgpt codex conta ia chave api openrouter gemini provedor login reserva',
  gotas: 'gota nova cor roupa forma pelúcia papel pasta persona modelo', servidores: 'servidor vps parear qr convite reiniciar instalar aceitar celular computador',
  rede: 'conta gota entrar sair frase senha rede', lembretes: 'lembrete rotina alarme', novidades: 'novidades ajuda changelog versão' };

function abrirConfig(aba, extra) { $('#config').hidden = false; fecharMenu(); est.extraAba = extra; return mostrarAba(aba || est.aba); }

async function mostrarAba(aba) {
  est.aba = aba;
  for (const b of document.querySelectorAll('.aba')) b.classList.toggle('ativa', b.dataset.aba === aba);
  const box = $('#conteudo-config');
  box.replaceChildren(el('p', { class: 'fraco' }, 'Carregando…'));
  try { box.replaceChildren(...(await ABAS[aba]())); }
  catch (e) { if (e instanceof SemAcesso) return semAcesso(); box.replaceChildren(el('p', { class: 'erro-txt' }, e.message)); }
}

/** Linha de opção no padrão das configurações: título e descrição à esquerda, controle à direita. */
function opcao(titulo, desc, controle) {
  return el('div', { class: 'opcao-linha' }, el('div', { class: 'opcao-txt' }, el('b', {}, titulo), desc ? el('small', {}, desc) : null), controle);
}
function alternador(ligado, aoMudar) {
  const i = el('input', { type: 'checkbox', class: 'alternador', role: 'switch' }); i.checked = !!ligado;
  i.addEventListener('change', () => aoMudar(i.checked));
  return i;
}

async function abaGeral() {
  const c = await api('/config', {});
  const salvar = async extra => {
    try { await api('/config', Object.assign({ nome: c.nome || '', simples: !!c.simples, estilo: c.estilo || '' }, extra)); Object.assign(c, extra); aviso('Salvo.'); }
    catch (e) { aviso(e.message); }
  };
  const nome = el('input', { value: c.nome || '', maxlength: 40, placeholder: 'Ex.: Raphael', class: 'curto-cfg' });
  nome.addEventListener('change', () => salvar({ nome: nome.value }));
  const estilo = el('textarea', { rows: 3, maxlength: 600, placeholder: 'Ex.: escrevo curto, sem emoji, trato todo mundo por você' }, c.estilo || '');
  estilo.addEventListener('change', () => salvar({ estilo: estilo.value }));
  const notif = 'Notification' in window ? (Notification.permission === 'granted' ? el('span', { class: 'etiqueta verde' }, 'Ligadas')
    : el('button', { class: 'secundario', onclick: async () => { const p = await Notification.requestPermission(); aviso(p === 'granted' ? 'Notificações ligadas.' : 'As notificações ficaram desligadas.'); mostrarAba('geral'); } }, 'Ligar')) : el('span', { class: 'fraco pequeno' }, 'indisponível');
  return [
    el('h2', { class: 'cfg-tit' }, 'Geral'),
    el('h4', { class: 'cfg-sec' }, 'Você'),
    el('div', { class: 'cfg-grupo' },
      opcao('Como as gotas devem te chamar', 'Aparece nas saudações e nas mensagens.', nome),
      opcao('Modo simples', 'Respostas com palavras simples, um passo por vez.', alternador(c.simples, v => salvar({ simples: v }))),
      el('div', { class: 'opcao-linha empilha' }, el('div', { class: 'opcao-txt' }, el('b', {}, 'Seu jeito de escrever'), el('small', {}, 'As gotas escrevem rascunhos e respostas no seu estilo. Salva ao sair do campo.')), estilo)),
    el('h4', { class: 'cfg-sec' }, 'Avisos'),
    el('div', { class: 'cfg-grupo' },
      opcao('Notificações da janela', 'Com a janela fechada, lembretes e mensagens das gotas chegam como notificação do sistema.', notif)),
    el('h4', { class: 'cfg-sec' }, 'Barra lateral'),
    el('div', { class: 'cfg-grupo' },
      opcao('Telas fixadas', 'Em “Mais” (embaixo, na barra da esquerda) você fixa ou tira telas da barra.', el('button', { class: 'secundario', onclick: ev => { $('#config').hidden = true; menuMais({ currentTarget: $('#bt-mais') }); ev.stopPropagation(); } }, 'Abrir'))),
    el('h4', { class: 'cfg-sec' }, 'Sobre'),
    el('div', { class: 'cfg-grupo' }, opcao('Gota para computador', `cérebro ${est.versao || '?'} · ${est.computador || ''}`, null)),
  ];
}

async function abaContas() {
  const [c, p, s] = await Promise.all([api('/contas', {}), api('/provedores', {}), api('/servidor/config', {}).catch(() => ({}))]);
  est.provedores = p.provedores || [];
  const out = [el('p', { class: 'fraco pequeno' }, 'As gotas do Claude e do Codex usam o seu próprio plano (assinatura) e rodam com os mesmos poderes do Terminal neste computador.')];
  const vencendo = (c.contas || []).filter(k => k.conectada && k.aviso);
  if (vencendo.length) out.push(avisoLogin(vencendo));
  for (const k of c.contas || []) {
    const nomeP = k.provedor === 'claude' ? 'Claude' : 'ChatGPT (Codex)';
    out.push(el('div', { class: 'cartao2' }, el('div', { class: 'topo' },
      el('div', { class: 't' }, el('b', {}, nomeP + (k.principal ? '' : ' · conta extra')),
        el('div', { class: 'fraco pequeno' }, k.conectada ? `✅ ${k.email || 'conectada'}${k.plano ? ' · plano ' + k.plano : ''}` : 'Não conectada'),
        k.conectada ? linhaValidade(k) : null),
      k.conectada && precisaRenovar(k) ? el('button', { class: k.aviso ? 'principal' : 'secundario', onclick: () => conectar('claude', 'local', k.id) }, 'Renovar por 1 ano') : null,
      !k.conectada ? el('button', { class: 'principal', onclick: () => conectar(k.provedor) }, 'Conectar') : null,
      !k.principal ? el('button', { class: 'perigo', onclick: async () => { if (confirm('Remover esta conta da Gota?')) { await api('/contas/remover', { id: k.id }); mostrarAba('contas'); } } }, 'Remover') : null)));
  }
  out.push(el('div', { class: 'linha' }, el('button', { class: 'secundario', onclick: () => conectar('claude') }, '+ Outra conta do Claude'),
    el('button', { class: 'secundario', onclick: () => conectar('codex') }, '+ Outra conta do ChatGPT')));
  const reserva = el('input', { type: 'checkbox', onchange: async () => { await api('/servidor/config', { reserva: reserva.checked }); aviso(reserva.checked ? 'Gota reserva ligada.' : 'Gota reserva desligada.'); } });
  reserva.checked = s.reserva !== false;
  out.push(el('h3', {}, '🔁 Gota reserva'), el('label', {}, reserva, 'Quando o plano chegar no limite, responder com outra conta conectada (e avisar no chat)'));
  out.push(el('h3', {}, 'Chaves de API (opcional)'));
  for (const pv of est.provedores.filter(x => x.precisa_chave)) {
    const inp = el('input', { type: 'password', placeholder: pv.pronto ? '•••••• (salva)' : 'Cole a chave', autocomplete: 'off' });
    const m = el('span', { class: 'pequeno' });
    out.push(el('label', {}, pv.nome, el('div', { class: 'linha', style: 'margin-top:4px;flex-wrap:nowrap' }, inp,
      el('button', { class: 'secundario', onclick: async () => {
        try { await api('/provedores/chave', { provedor: pv.id, chave: inp.value }); m.textContent = inp.value ? '✅' : 'removida'; inp.value = ''; }
        catch (e) { m.textContent = e.message; m.className = 'pequeno erro-txt'; }
      } }, 'Salvar'), m)));
  }
  return out;
}

/** Login de 1 ano: o Claude que ainda está no login normal (ou perto de vencer) ganha o botão "Renovar por 1 ano". */
const precisaRenovar = k => k.provedor === 'claude' && (k.login !== 'ano' || k.aviso);

/** "Login de 1 ano · vence 03/12/2027" ou "Login normal · vence 06/12" (+ dica de renovar por 1 ano). */
function linhaValidade(k) {
  if (!k.login_texto) return null;
  const cor = k.aviso ? 'erro-txt pequeno' : 'fraco pequeno';
  const falta = k.aviso && k.dias != null ? (k.dias < 0 ? ' · vencido' : k.dias === 0 ? ' · vence hoje' : ` · faltam ${k.dias} dia(s)`) : '';
  return el('div', {}, el('div', { class: cor }, (k.login === 'ano' ? '🔑 ' : '') + k.login_texto + falta),
    k.provedor === 'claude' && k.login === 'normal' && !k.aviso ? el('div', { class: 'fraco pequeno' }, 'Dica: renove por 1 ano para não precisar entrar de novo tão cedo.') : null);
}

function avisoLogin(l) {
  const txt = l.map(k => `${k.provedor === 'claude' ? 'Claude' : 'ChatGPT'}${k.email ? ' (' + k.email + ')' : ''}: ${k.dias < 0 ? 'venceu' : 'vence'} em ${k.vence_txt}`).join(' · ');
  return el('div', { class: 'cartao2', style: 'border:1px solid #f59e0b' }, el('b', {}, '🔑 Renovar login'),
    el('div', { class: 'pequeno' }, txt),
    el('div', { class: 'fraco pequeno' }, 'Toque em “Renovar por 1 ano” na conta para as gotas não pararem.'));
}

/** Login do Claude/ChatGPT neste computador ou (servidor ≠ local) num servidor sem tela, pelo navegador daqui.
 *  conta: id de uma conta do Claude já conectada para trocar o login dela pelo de 1 ano ("Renovar por 1 ano"). */
async function conectar(prov, servidor = 'local', conta = null) {
  const box = $('#conteudo-config');
  const chamar = (op, args) => servidor === 'local' ? api({ contas_login: '/contas/login', contas_codigo: '/contas/codigo', contas_status: '/contas/status', contas_cancelar: '/contas/cancelar' }[op], args)
    : apiOk('/servidores/op', { servidor, op, args });
  const voltar = () => mostrarAba(servidor === 'local' ? 'contas' : 'servidores');
  box.replaceChildren(el('p', {}, 'Abrindo o login…'));
  let r;
  try { r = await chamar('contas_login', conta ? { provedor: prov, conta } : { provedor: prov }); } catch (e) { box.replaceChildren(el('p', { class: 'erro-txt' }, e.message)); return; }
  if (r.erro || !r.id) { box.replaceChildren(el('p', { class: 'erro-txt' }, r.erro || 'Não consegui começar o login.')); return; }
  if (r.url) abrir({ url: r.url });
  const st = el('p', { class: 'fraco' }, conta ? 'Entre com a MESMA conta do Claude na página que abriu no navegador e autorize.'
    : 'Faça o login na página que abriu no navegador.');
  const cod = el('input', { placeholder: 'Cole aqui o código que aparece no fim do login', autocomplete: 'off' });
  let ativo = true;
  const cancelar = el('button', { class: 'link', onclick: async () => { ativo = false; await chamar('contas_cancelar', { id: r.id }).catch(() => {}); voltar(); } }, 'Cancelar');
  const fim = async s => {
    if (s.estado === 'ok') { ativo = false; aviso(s.renovado ? 'Pronto: login de 1 ano salvo!' : (s.conta || {}).login === 'ano' ? 'Conta conectada por 1 ano!' : 'Conta conectada!'); await carregarServidores(); voltar(); return true; }
    if (s.estado === 'erro') { ativo = false; st.textContent = s.erro; st.className = 'erro-txt'; return true; }
    if (s.estado === 'codigo_invalido') { st.textContent = s.erro; st.className = 'erro-txt'; }
    return false;
  };
  box.replaceChildren(el('h3', {}, (conta ? 'Renovar o Claude por 1 ano' : prov === 'claude' ? 'Conectar o Claude' : 'Conectar o ChatGPT') + (servidor === 'local' ? '' : ' no servidor')), st,
    prov === 'claude' && r.ano === false ? el('p', { class: 'fraco pequeno' }, 'O Claude Code daqui é antigo: este será o login normal (vence em algumas semanas). Atualize o Claude Code para o login de 1 ano.') : null,
    r.url ? el('p', { class: 'pequeno' }, 'Não abriu? ', el('a', { href: r.url, onclick: ev => { ev.preventDefault(); abrir({ url: r.url }); } }, 'abra o login')) : null,
    r.precisa_codigo ? el('div', {}, cod, el('div', { class: 'linha' }, el('button', { class: 'principal', onclick: async () => {
      if (!cod.value.trim()) return;
      st.textContent = 'Conferindo…'; st.className = 'fraco';
      try { await fim(await chamar('contas_codigo', { id: r.id, codigo: cod.value.trim() })); } catch (e) { st.textContent = e.message; }
    } }, 'Continuar'), cancelar)) : el('div', { class: 'linha' }, cancelar));
  while (ativo && !$('#config').hidden) {
    try { if (await fim(await chamar('contas_status', { id: r.id, esperar: servidor === 'local' ? 20 : 10 }))) break; } catch { await esperar(3000); }
  }
}

async function abaGotas() {
  const [r, p] = await Promise.all([api('/gotas', {}), api('/provedores', {})]);
  est.provedores = p.provedores || [];
  const out = [el('p', { class: 'fraco pequeno' }, 'Cada gota é uma assistente com nome, cor, forma, jeito e conta de IA próprios. As visíveis aparecem nos seus outros aparelhos.')];
  for (const g of r.gotas || []) {
    out.push(el('div', { class: 'cartao2' }, el('div', { class: 'topo' }, bolinha(g.cor, 34, g.roupa, g.forma),
      el('div', { class: 't' }, el('b', {}, g.nome, g.papel ? el('em', { class: 'papel' }, g.papel) : ''), el('div', { class: 'fraco pequeno' },
        ((est.provedores.find(x => x.id === g.provedor) || {}).nome || g.provedor) + (g.modelo ? ' · ' + g.modelo : '') + (g.pasta ? ' · 📁 ' + g.pasta : '') + (g.visivel === false ? ' · escondida' : ''))),
      el('button', { class: 'secundario', onclick: () => editarGota(g) }, 'Editar'))));
  }
  out.push(el('div', { class: 'linha' }, el('button', { class: 'principal', onclick: () => editarGota(null) }, '+ Nova gota')));
  return out;
}

const NOMES_FORMA = { gota: 'Gota', nuvem: 'Nuvem', seixo: 'Seixo', fantasma: 'Fantasminha', 'agua-viva': 'Água-viva', polvo: 'Polvinho', circulo: 'Bolinha', estrela: 'Estrelinha' };
const NOMES_ROUPA = { auto: 'Da época', nenhuma: 'Nenhuma', chapeu: 'Chapéu', oculos: 'Óculos', laco: 'Laço', gorro: 'Gorro', coroa: 'Coroa', fones: 'Fones', flor: 'Flor' };

async function editarGota(g, servidor = 'local') {
  if (!est.provedores.length) est.provedores = (await api('/provedores', {})).provedores || [];
  const novo = !g; g = g || { nome: '', cor: 'roxo', provedor: 'claude', modelo: '', persona: '', visivel: true, roupa: 'auto', forma: 'gota' };
  const nome = el('input', { value: g.nome, maxlength: 30, placeholder: 'Ex.: Master' });
  const papel = el('input', { value: g.papel || '', maxlength: 30, placeholder: 'Ex.: Líder, Pesquisa, Financeiro' });
  const pasta = el('input', { value: g.pasta || '', maxlength: 30, placeholder: 'Ex.: Trabalho (agrupa na lista)' });
  let cor = g.cor, forma = g.forma || 'gota', roupa = g.roupa || 'auto';
  const previa = el('canvas', { class: 'previa-gota' });
  const des = new Desenho(previa, { cor, roupa, forma });
  const cores_ = el('div', { class: 'cores' }), formas = el('div', { class: 'formas' });
  const desenharCores = () => { cores_.replaceChildren(...Object.keys(CORES).map(c => el('button', { class: 'cor' + (c === cor ? ' sel' : ''), title: c,
    style: `background:linear-gradient(135deg, ${CORES[c][0]}, ${CORES[c][1]})`, onclick: () => { cor = c; des.setCor(c); desenharCores(); desenharFormas(); } }))); };
  const desenharFormas = () => {   // cada forma aparece como uma pelúcia pequena, na cor escolhida
    for (const cv of formas.querySelectorAll('canvas')) cv._gota && cv._gota.parar();
    formas.replaceChildren(...Object.entries(NOMES_FORMA).map(([f, n]) => el('button', { class: 'forma-bt' + (f === forma ? ' sel' : ''), title: n, 'aria-label': n,
      onclick: () => { forma = f; des.setForma && des.setForma(f); des.splat(); desenharFormas(); } }, bolinha(cor, 36, 'nenhuma', f))));
  };
  desenharCores(); desenharFormas();
  const selRoupa = el('select', { onchange: () => { roupa = selRoupa.value; des.setRoupa(roupa); } }, ...Object.entries(NOMES_ROUPA).map(([k, n]) => el('option', { value: k, selected: k === roupa }, n)));
  const prov = el('select', {}, ...est.provedores.map(p => el('option', { value: p.id, selected: p.id === g.provedor }, p.nome + (p.pronto ? '' : ' (não conectado)'))));
  const lista = el('datalist', { id: 'lista-modelos' });
  const modelo = el('input', { value: g.modelo || '', list: 'lista-modelos', placeholder: 'Padrão (deixe vazio)' });
  const carregarModelos = async () => {
    lista.replaceChildren();
    try { const r = await api('/modelos', { provedor: prov.value }); for (const m of r.modelos || []) if (m) lista.append(el('option', { value: m.id || m })); } catch {}
  };
  prov.addEventListener('change', carregarModelos); carregarModelos();
  const persona = el('textarea', { rows: 4, maxlength: 2000, placeholder: 'Ex.: cuida dos meus e-mails e da minha agenda; é direta e organizada' }, g.persona || '');
  const visivel = el('input', { type: 'checkbox' }); visivel.checked = g.visivel !== false;
  const msg = el('p', { class: 'erro-txt pequeno' });
  const salvar = async () => {
    const gota = { id: g.id, nome: nome.value, cor, provedor: prov.value, modelo: modelo.value, persona: persona.value, visivel: visivel.checked, roupa, conta: g.conta, forma, papel: papel.value, pasta: pasta.value };
    try {
      if (servidor === 'local') { const r = await api('/gotas/salvar', { gota }); if (r.erro) throw new Error(r.erro); }
      else await apiOk('/servidores/op', { servidor, op: 'gota_salvar', args: { gota } });
      await carregarServidores(); mostrarAba(servidor === 'local' ? 'gotas' : 'servidores');
    } catch (e) { msg.textContent = e.message; }
  };
  // sugestões prontas (só na gota nova): preenchem nome, papel, cor, forma e personalidade
  const SUGESTOES = [
    ['E-mail', 'Assistente', 'rosa', 'nuvem', 'Cuida dos meus e-mails: resume o que chegou, rascunha respostas e não deixa nenhum retorno passar.'],
    ['Viagens', 'Planejador', 'azul', 'gota', 'Compara opções de voo e hospedagem e monta roteiros práticos, com custos.'],
    ['Agenda', 'Organizadora', 'amarelo', 'estrela', 'Transforma notas, pendências e tarefas num plano simples para o dia e a semana.'],
    ['Compras', 'Consultor', 'verde', 'seixo', 'Compara produtos, preços e avaliações antes de eu comprar.'],
    ['Escrita', 'Parceira', 'roxo', 'fantasma', 'Rascunha mensagens, posts e documentos com um tom natural e direto.'],
    ['Estudos', 'Tutora', 'laranja', 'polvo', 'Explica temas difíceis com exemplos e cria planos de estudo.'],
  ];
  const sugestoes = novo ? el('div', { class: 'sugestoes' }, ...SUGESTOES.map(([n, pp, c, f, txt]) => el('button', { class: 'sugestao', onclick: () => {
    nome.value = n; papel.value = pp; persona.value = txt; cor = c; forma = f; des.setCor(c); des.setForma(f); des.splat(); desenharCores(); desenharFormas();
  } }, bolinha(c, 34, 'nenhuma', f), el('span', {}, el('b', {}, n + ' · ' + pp), el('small', {}, txt))))) : null;
  $('#conteudo-config').replaceChildren(el('h3', {}, novo ? 'Nova gota' : 'Editar ' + g.nome),
    el('div', { class: 'editor-gota' }, previa, el('div', { style: 'flex:1;min-width:0' },
      el('label', {}, 'Nome', nome), el('label', {}, 'Papel (aparece ao lado do nome)', papel), el('label', {}, 'Pasta', pasta))),
    el('label', {}, 'Cor'), cores_, el('label', {}, 'Forma'), formas, el('label', {}, 'Roupa', selRoupa),
    el('label', {}, 'Conta de IA', prov), el('label', {}, 'Modelo', modelo, lista), el('label', {}, 'Personalidade e foco', persona),
    el('label', {}, visivel, 'Aparece na lista e para os outros aparelhos'), msg,
    el('div', { class: 'linha' },
      el('button', { class: 'principal', onclick: salvar }, 'Salvar'),
      el('button', { class: 'link', onclick: () => mostrarAba(servidor === 'local' ? 'gotas' : 'servidores') }, 'Voltar'),
      !novo && servidor === 'local' ? el('button', { class: 'perigo', style: 'margin-left:auto', onclick: async () => {
        if (!confirm(`Apagar a gota ${g.nome}? A conversa dela também some.`)) return;
        try { await api('/gotas/apagar', { id: g.id }); localStorage.removeItem('gota-hist-' + g.id); await carregarServidores(); mostrarAba('gotas'); }
        catch (e) { msg.textContent = e.message; }
      } }, 'Apagar') : null),
    novo ? el('h3', {}, 'Sugestões') : null, sugestoes);
}

/** Servidores: este computador (nome, aceitar conversas), parear, convite para VPS e os outros servidores da conta. */
async function abaServidores() {
  const [eu, lista] = await Promise.all([api('/servidor/estado', {}), api('/servidores', {})]);
  est.servidores = lista.servidores || est.servidores;
  const out = [];
  const nomeEu = el('input', { value: eu.nome || '', maxlength: 60 });
  const aceita = el('input', { type: 'checkbox' }); aceita.checked = eu.aceita !== false;
  out.push(el('div', { class: 'cartao2' }, el('b', {}, `💻 Este computador (Local)`),
    el('div', { class: 'fraco pequeno' }, eu.na_conta ? `${eu.ligada ? '🟢 servidor ligado' : '🟡 rede desligada'} · cérebro ${eu.versao} · ${eu.olhando || 0} aparelho(s) olhando agora` : 'Fora da Conta Gota: entre na aba Conta Gota ou pareie com o celular (abaixo).'),
    eu.erro ? el('div', { class: 'erro-txt pequeno' }, eu.erro) : null,
    el('label', {}, 'Nome deste servidor na conta', el('div', { class: 'linha', style: 'margin-top:4px;flex-wrap:nowrap' }, nomeEu,
      el('button', { class: 'secundario', onclick: async () => { await api('/servidor/config', { nome: nomeEu.value }); aviso('Nome salvo.'); carregarServidores(); } }, 'Salvar'))),
    el('label', {}, aceita, 'Aceitar conversas vindas dos meus outros aparelhos'),
    el('div', { class: 'linha' }, el('button', { class: 'secundario', onclick: () => reiniciarServidor('local') }, '↻ Reiniciar o cérebro'))));
  aceita.addEventListener('change', () => api('/servidor/config', { aceita: aceita.checked }).then(() => aviso('Salvo.')));
  if (!eu.na_conta) {
    const qrBox = el('div', { class: 'qr' });
    out.push(el('h3', {}, 'Parear este computador com o celular'),
      el('p', { class: 'fraco pequeno' }, 'No app da Gota no celular: Servidores › + Adicionar servidor › Ler QR. O código vale 2 minutos.'),
      el('div', { class: 'linha' }, el('button', { class: 'principal', onclick: () => mostrarQr(qrBox) }, 'Mostrar QR')), qrBox);
    return out;
  }
  // adicionar servidor
  const cod = el('input', { placeholder: 'Cole o código (ABCD-…) ou o link gota://parear…', autocomplete: 'off' });
  const nomeNovo = el('input', { placeholder: 'Nome do servidor novo (ex.: VPS)', maxlength: 60 });
  const cmd = el('div');
  out.push(el('h3', {}, '＋ Adicionar servidor'),
    el('p', { class: 'fraco pequeno' }, 'Já tem a Gota instalada lá? Rode "gota servidor parear" no servidor e cole aqui o código que aparece embaixo do QR.'),
    el('div', { class: 'linha', style: 'flex-wrap:nowrap' }, cod, el('button', { class: 'principal', onclick: async () => {
      try { const r = await apiOk('/servidores/parear', { codigo: cod.value }); aviso(r.aviso || 'Pronto!'); cod.value = ''; setTimeout(carregarServidores, 4000); }
      catch (e) { aviso(e.message); }
    } }, 'Adicionar')),
    el('p', { class: 'fraco pequeno' }, 'Servidor novo (VPS ou outro computador Linux)? Gere um convite e cole o comando no terminal de lá (vale 15 minutos):'),
    el('div', { class: 'linha', style: 'flex-wrap:nowrap' }, nomeNovo, el('button', { class: 'secundario', onclick: async () => {
      try {
        const r = await apiOk('/servidores/convite', { nome: nomeNovo.value || 'Servidor' });
        cmd.replaceChildren(el('pre', { class: 'comando' }, r.comando), el('div', { class: 'linha' },
          el('button', { class: 'secundario', onclick: () => navigator.clipboard.writeText(r.comando).then(() => aviso('Comando copiado.')) }, '📋 Copiar'),
          el('span', { class: 'fraco pequeno' }, 'Já tem a Gota lá? Use: ' + r.comando_local)));
      } catch (e) { aviso(e.message); }
    } }, 'Gerar convite')), cmd);
  // outros servidores
  out.push(el('h3', {}, 'Seus servidores'));
  const foco = est.extraAba && est.extraAba !== 'local' ? est.extraAba : null;
  for (const s of est.servidores.filter(x => x.id !== 'local')) {
    const det = el('div');
    const v2 = s.v >= 2;
    const cart = el('div', { class: 'cartao2' + (foco === s.id ? ' foco' : '') }, el('div', { class: 'topo' },
      el('div', { class: 't' }, el('b', {}, (s.online ? '🟢 ' : '⚪ ') + (PLAT[(s.servidor || {}).plataforma] || '🌐') + ' ' + s.nome),
        el('div', { class: 'fraco pequeno' }, s.trancado ? '🔒 usa outra frase de segurança' : v2 ? `cérebro ${(s.servidor || {}).versao || '?'} · ${(s.gotas || []).length} gota(s)` + ((s.servidor || {}).aceita === false ? ' · não aceita conversas' : '')
          : s.na_rede ? 'versão antiga: só pedidos (atualize a Gota de lá)' : 'sem a rede de gotas ligada')),
      v2 && s.online ? el('button', { class: 'secundario', onclick: () => configServidor(s, det) }, 'Configurar') : null), det);
    out.push(cart);
    if (foco === s.id) {
      if (v2 && s.online) configServidor(s, det);
      setTimeout(() => cart.scrollIntoView({ block: 'start', behavior: 'smooth' }), 150);   // veio do menu "Configurações do servidor"
    }
  }
  if (est.servidores.length < 2) out.push(el('p', { class: 'fraco pequeno' }, 'Nenhum outro servidor ainda.'));
  return out;
}

async function mostrarQr(box) {
  box.replaceChildren(el('p', { class: 'fraco' }, 'Gerando…'));
  try {
    const r = await apiOk('/servidor/parear/iniciar', {});
    const img = el('img', { src: 'data:image/svg+xml;base64,' + btoa(r.svg), alt: 'QR para parear', class: 'qr-img' });
    const st = el('p', { class: 'fraco pequeno' }, 'Código: ' + r.bonito + ' · esperando o celular…');
    box.replaceChildren(img, st);
    for (let i = 0; i < 70 && !$('#config').hidden; i++) {
      await esperar(2000);
      const e = await api('/servidor/parear/estado', {});
      if (e.estado === 'pronto') { aviso('Pronto! Este computador entrou na sua Conta Gota.'); await carregarServidores(); return mostrarAba('servidores'); }
      if (e.estado === 'erro' || e.estado === 'vencido') { st.textContent = e.erro || 'O código venceu. Gere outro.'; st.className = 'erro-txt pequeno'; return; }
    }
  } catch (e) { box.replaceChildren(el('p', { class: 'erro-txt' }, e.message)); }
}

async function configServidor(s, det) {
  det.replaceChildren(el('p', { class: 'fraco pequeno' }, 'Perguntando ao servidor…'));
  try {
    const [info, cts, gs] = await Promise.all([apiOk('/servidores/info', { servidor: s.id }), apiOk('/servidores/op', { servidor: s.id, op: 'contas' }),
      apiOk('/servidores/op', { servidor: s.id, op: 'gotas_todas' })]);
    const nome = el('input', { value: info.servidor.nome || s.nome, maxlength: 60 });
    const aceita = el('input', { type: 'checkbox' }); aceita.checked = info.servidor.aceita !== false;
    aceita.addEventListener('change', () => apiOk('/servidores/config', { servidor: s.id, aceita: aceita.checked }).then(() => aviso('Salvo.')).catch(e => aviso(e.message)));
    det.replaceChildren(
      el('label', {}, 'Nome', el('div', { class: 'linha', style: 'margin-top:4px;flex-wrap:nowrap' }, nome,
        el('button', { class: 'secundario', onclick: () => apiOk('/servidores/config', { servidor: s.id, nome: nome.value }).then(() => { aviso('Nome salvo.'); setTimeout(carregarServidores, 3000); }).catch(e => aviso(e.message)) }, 'Salvar'))),
      el('label', {}, aceita, 'Aceitar conversas dos outros aparelhos'),
      el('div', { class: 'pequeno', style: 'margin-top:10px' }, el('b', {}, 'Contas de IA lá')),
      ...(cts.contas || []).map(k => el('div', { class: 'linha' }, el('span', { style: 'flex:1' }, (k.provedor === 'claude' ? 'Claude' : 'ChatGPT') + (k.principal ? '' : ' (extra)') + ': ' + (k.conectada ? '✅ ' + (k.email || 'conectada') : 'não conectada'),
          k.conectada ? linhaValidade(k) : null),
        k.conectada && precisaRenovar(k) ? el('button', { class: 'secundario', onclick: () => conectar('claude', s.id, k.id) }, 'Renovar por 1 ano') : null,
        !k.conectada ? el('button', { class: 'secundario', onclick: () => conectar(k.provedor, s.id) }, 'Conectar') : null)),
      el('div', { class: 'pequeno', style: 'margin-top:10px' }, el('b', {}, 'Gotas lá')),
      ...(gs.gotas || []).map(g => el('div', { class: 'linha' }, bolinha(g.cor, 22, g.roupa, g.forma), el('span', { style: 'flex:1' }, g.nome + (g.papel ? ' · ' + g.papel : '')),
        el('button', { class: 'link', onclick: () => editarGota(g, s.id) }, 'Editar'))),
      el('div', { class: 'linha' }, el('button', { class: 'link', onclick: () => editarGota(null, s.id) }, '+ Nova gota lá'),
        el('button', { class: 'secundario', onclick: () => reiniciarServidor(s.id) }, '↻ Reiniciar'),
        el('button', { class: 'perigo', onclick: async () => {
          if (!confirm(`Tirar o ${s.nome} da sua Conta Gota? Para voltar, será preciso parear de novo.`)) return;
          try { await apiOk('/servidores/remover', { servidor: s.id }); await carregarServidores(); mostrarAba('servidores'); } catch (e) { aviso(e.message); }
        } }, 'Tirar da conta')));
  } catch (e) { det.replaceChildren(el('p', { class: 'erro-txt pequeno' }, e.message)); }
}

async function abaRede() {
  const s = await api('/contagota/estado', {});
  if (!s.configurada) {
    const email = el('input', { type: 'email', autocomplete: 'username' });
    const senha = el('input', { type: 'password', autocomplete: 'current-password' });
    const frase = el('input', { type: 'password', autocomplete: 'off' });
    const nomeAp = el('input', { value: est.computador || '', maxlength: 60 });
    const msg = el('p', { class: 'erro-txt pequeno' });
    const bt = el('button', { class: 'principal' }, 'Entrar');
    bt.onclick = async () => {
      bt.disabled = true; msg.className = 'fraco pequeno'; msg.textContent = 'Entrando e conferindo a frase…';
      try {
        const r = await api('/contagota/entrar', { email: email.value, senha: senha.value, frase: frase.value, nome_aparelho: nomeAp.value });
        if (r.erro) { msg.className = 'erro-txt pequeno'; msg.textContent = r.erro; return; }
        aviso('Pronto: este computador entrou na Conta Gota.'); await carregarServidores(); mostrarAba('rede');
      } catch (e) { msg.className = 'erro-txt pequeno'; msg.textContent = e.message; } finally { bt.disabled = false; senha.value = ''; }
    };
    return [el('p', { class: 'fraco pequeno' }, 'Entre com a mesma Conta Gota e a mesma frase de segurança do app no celular. Assim as gotas deste computador e as dos seus outros servidores aparecem juntas, com a conversa completa (tudo trancado com a frase).'),
      el('label', {}, 'E-mail', email), el('label', {}, 'Senha da Conta Gota', senha), el('label', {}, 'Frase de segurança', frase),
      el('label', {}, 'Nome deste computador na conta', nomeAp), msg, el('div', { class: 'linha' }, bt),
      el('p', { class: 'fraco pequeno' }, 'Sem senha por perto? Em Servidores, mostre o QR e leia com o app do celular.')];
  }
  return [el('div', { class: 'cartao2' }, el('div', { class: 'topo' }, el('div', { class: 't' },
    el('b', {}, s.ligada ? '🟢 Na Conta Gota' : '🟡 Rede desligada'),
    el('div', { class: 'fraco pequeno' }, `${s.email || ''} · este computador: ${s.nome_aparelho || ''}`), s.erro ? el('div', { class: 'erro-txt pequeno' }, s.erro) : null),
    el('button', { class: 'perigo', onclick: async () => { if (confirm('Sair da Conta Gota neste computador? As gotas daqui saem da rede.')) { await api('/contagota/sair', {}); await carregarServidores(); mostrarAba('rede'); } } }, 'Sair'))),
    el('p', { class: 'fraco pequeno' }, 'Os seus servidores e as gotas de cada um aparecem na lista de conversas. Veja e configure cada um em Servidores.')];
}

async function abaLembretes() {
  const r = await api('/lembretes', {});
  const l = r.lembretes || [];
  const out = [el('p', { class: 'fraco pequeno' }, 'Para criar, peça para uma gota ("me lembra amanhã às 9 de…") ou monte um fluxo na tela Fluxos.')];
  if (!l.length) out.push(el('p', { class: 'fraco' }, 'Nenhum lembrete ou rotina.'));
  for (const x of l) {
    out.push(el('div', { class: 'cartao2' }, el('div', { class: 'topo' }, el('div', { class: 't' }, el('b', {}, (x.tarefa ? '🔁 ' : '⏰ ') + x.texto),
      el('div', { class: 'fraco pequeno' }, x.descricao || '')),
      el('button', { class: 'perigo', onclick: async () => { await api('/lembretes/apagar', { id: x.id }); mostrarAba('lembretes'); } }, 'Apagar'))));
  }
  return out;
}

async function abaNovidades() {
  const it = (t, d) => el('div', { class: 'cartao2' }, el('b', {}, t), el('div', { class: 'fraco pequeno' }, d));
  return [el('h3', {}, 'Novidades desta versão'),
    it('🌐 Servidores', 'As gotas de todos os seus servidores (este computador, o celular, uma VPS) aparecem juntas, com a conversa completa, aprovações e arquivos. Menu de servidores no topo da lista.'),
    it('🗂️ Nova janela', 'Barra lateral de ícones, conversas com Todos/Não lidas, pastas, contador nos avatares, abas no topo e modelo/esforço por conversa.'),
    it('📊 Mensagens ricas', 'Tabelas e diagramas (fluxo, sequência, pizza) com Prévia, Código, Copiar e Expandir.'),
    it('🧵 Tópicos, Biblioteca e Uso', 'Delegue tarefas em paralelo, ache todo arquivo que as gotas criaram e veja o uso de cada plano.'),
    it('🔀 Fluxos', 'Rotinas visuais com etapas entre gotas e etapa de aprovação, com modelos prontos.'),
    it('🧸 Pelúcias e dock', 'Cada gota pode ter forma (gota, nuvem, seixo, fantasminha, água-viva, polvinho…), cor e roupa próprias. A gotinha da tela vira um dock com várias gotas e mini chat.'),
    it('✉️ E-mail, 👥 CRM e 🧩 Loja', 'Pastas, etiquetas e resposta escrita pela IA; clientes e pagamentos (importa CSV do Mercado Pago e da Hotmart); apps, gotas prontas e habilidades.'),
    el('h3', {}, 'Ajuda rápida'),
    el('p', { class: 'fraco pequeno' }, 'Enter envia, Shift+Enter quebra a linha. Arraste arquivos para a conversa para anexar. Ctrl+K busca uma conversa. Esc fecha as janelas.'),
    el('p', { class: 'fraco pequeno' }, 'Terminal: "gota servidor" mostra o estado deste servidor; "gota servidor parear" mostra um QR para outro aparelho.')];
}

// ---------- início ----------

async function carregarBasico() {
  const [p, c, pl] = await Promise.all([api('/provedores', {}), api('/config', {}).catch(() => ({})), api('/pilulas', {}).catch(() => ({}))]);
  est.provedores = p.provedores || [];
  est.nome = (c.nome || '').split(' ')[0];
  const PC = new Set(['organizar', 'ideias', 'uso', 'semana']);
  est.pilulas = (pl.pilulas || []).filter(x => PC.has(x.id) || (x.texto && !/notifica|maos|mãos|print/i.test(x.texto) && !x.acao));
}

function semAcesso() {
  localStorage.removeItem('gota-token');
  $('#app').hidden = true; $('#config').hidden = true; $('#sem-acesso').hidden = false;
  new Desenho($('#gota-sem-acesso'), { cor: 'azul' });
}

async function iniciar() {
  for (const [id, ic] of [['nova-conversa', 'nova'], ['anexar', 'clipe'], ['mais-comp', 'mais-c'], ['fechar-config', 'voltar'], ['abrir-lista', 'menu'], ['abrir-lista2', 'menu']])
    $('#' + id).append(icone(ic, ic === 'clipe' ? 20 : 18));
  $('#bt-mais .ic').append(icone('mais', 20)); $('#bt-config .ic').append(icone('config', 20));
  for (const id of ['bt-mais', 'bt-config']) { const b = $('#' + id); b.dataset.dica = b.title; b.setAttribute('aria-label', b.title); b.removeAttribute('title'); }
  if (Reconhecedor) { const m = el('button', { id: 'ditar', type: 'button', class: 'redondo r38', title: 'Ditar (fale e eu escrevo)' }, icone('mic', 18)); $('#enviar').before(m); m.addEventListener('click', ditar); }
  $('#enviar').append(icone('enviar', 20));
  const h = new URLSearchParams(location.hash.slice(1));
  const pedida = (h.get('conversa') || '').split('/');   // do mini chat do dock: abrir direto nessa conversa
  if (h.get('t')) { localStorage.setItem('gota-token', h.get('t')); history.replaceState(null, '', location.pathname); }
  est.token = localStorage.getItem('gota-token') || '';
  if (!est.token) return semAcesso();
  est.abas = ler('gota-abas', []); est.cfgConv = ler('gota-cfg-conversas', {});
  try {
    const p = await api('/plataforma', {});
    est.versao = p.versao; est.computador = p.computador;
    await Promise.all([carregarBasico(), carregarServidores()]);
  } catch (e) {
    if (e instanceof SemAcesso) return semAcesso();
    document.body.replaceChildren(el('div', { class: 'centro-vazio', style: 'padding-top:20vh' }, el('h2', {}, '💧 A Gota está ligando…'), el('p', { class: 'fraco' }, e.message)));
    setTimeout(() => location.reload(), 4000);
    return;
  }
  $('#app').hidden = false;
  desenharTrilho();
  if (pedida.length === 2 && convDe(pedida[0], pedida[1])) est.atual = { s: pedida[0], g: pedida[1] };
  if (est.atual) abrirConversa(est.atual.s, est.atual.g);
  addEventListener('hashchange', () => {   // a janela já aberta recebe o pedido do dock pelo #
    const x = new URLSearchParams(location.hash.slice(1)), c = (x.get('conversa') || '').split('/');
    if (x.get('t')) history.replaceState(null, '', location.pathname);
    if (c.length === 2 && convDe(c[0], c[1])) abrirConversa(c[0], c[1]);
  });
  ouvirEventos();
  atualizarRemotos();
  setInterval(() => carregarServidores().then(atualizarRemotos).catch(() => {}), 30000);
  setInterval(() => { if (!document.hidden && est.vista === 'gotas') desenharCab(); }, 1500);   // a gota volta de "feliz" para "parada"
  if (!est.provedores.some(p => p.pronto)) abrirConfig('contas');
}

// ---------- ligações da tela ----------

$('#form-msg').addEventListener('submit', ev => {
  ev.preventDefault();
  const c = convAtual();
  if (c && est.ocupada[chave(c.s, c.g)] && c.v >= 2) { api('/servidores/parar', { servidor: c.s, gota: c.g }).catch(e => aviso(e.message)); return; }
  let t = $('#texto').value; $('#texto').value = ''; ajustarTexto();
  if (est.citacao && t.trim()) { t = '> ' + est.citacao + '\n\n' + t; est.citacao = ''; const q = $('#citacao-resp'); if (q) q.remove(); }
  if (est.habilidade && t.trim()) {   // habilidade só nesta mensagem: a instrução vai junto, mas o chat mostra só o seu texto
    const h = est.habilidade; est.habilidade = null; desenharHabilidade();
    return enviar(t + `\n\n(Para esta resposta, use a habilidade "${h.nome}": ${h.texto})`, t);
  }
  enviar(t);
});
function ajustarTexto() { const t = $('#texto'); t.style.height = 'auto'; t.style.height = Math.min(t.scrollHeight, 140) + 'px'; prontoParaEnviar(); }
$('#texto').addEventListener('input', ajustarTexto);
$('#texto').addEventListener('keydown', ev => { if (ev.key === 'Enter' && !ev.shiftKey && !ev.isComposing) { ev.preventDefault(); if ($('#texto').value.trim() || est.anexos.length) $('#form-msg').requestSubmit(); } });
$('#texto').addEventListener('paste', ev => { const fs = [...(ev.clipboardData?.files || [])]; if (fs.length) { ev.preventDefault(); anexar(fs); } });
$('#anexar').addEventListener('click', () => $('#arquivo').click());
$('#mais-comp').addEventListener('click', menuMaisCompositor);
$('#arquivo').addEventListener('change', ev => { anexar([...ev.target.files]); ev.target.value = ''; });
const vg = $('#vista-gotas');
vg.addEventListener('dragover', ev => { if (ev.dataTransfer?.types?.includes('Files')) { ev.preventDefault(); vg.classList.add('arrastando'); } });
vg.addEventListener('dragleave', ev => { if (!vg.contains(ev.relatedTarget)) vg.classList.remove('arrastando'); });
vg.addEventListener('drop', ev => { ev.preventDefault(); vg.classList.remove('arrastando'); const c = convAtual(); if (c && c.v >= 2) anexar([...(ev.dataTransfer?.files || [])]); });
$('#avatar').addEventListener('dblclick', () => avatar && avatar.carinho());
$('#nova-conversa').addEventListener('click', async () => {
  const c = convAtual(); if (!c || est.ocupada[chave(c.s, c.g)]) return;
  if (!confirm(`Começar uma conversa nova com a ${c.nome}? Ela esquece o contexto desta conversa (a memória de longo prazo continua).`)) return;
  try { if (c.v >= 2) await apiOk('/servidores/nova', { servidor: c.s, gota: c.g }); else { guardar('gota-hist-v1-' + chave(c.s, c.g), []); est.conv[chave(c.s, c.g)] = []; desenharMensagens(true); } }
  catch (e) { aviso(e.message); }
});
$('#sel-modelo').addEventListener('change', salvarCfgConv);
$('#sel-esforco').addEventListener('change', salvarCfgConv);
$('#bt-config').addEventListener('click', () => abrirConfig());
$('#bt-mais').addEventListener('click', menuMais);
$('#servidor-menu').addEventListener('click', menuServidores);
$('#nova-gota').addEventListener('click', async () => { await abrirConfig('gotas'); editarGota(null); });
for (const id of ['#abrir-lista', '#abrir-lista2']) $(id).addEventListener('click', () => document.body.classList.toggle('lista-aberta'));
$('#busca').addEventListener('input', ev => { est.busca = ev.target.value; desenharLista(); });
for (const b of document.querySelectorAll('.filtro')) b.addEventListener('click', () => {
  est.filtro = b.dataset.filtro;
  for (const x of document.querySelectorAll('.filtro')) x.classList.toggle('ativo', x === b);
  desenharLista();
});
$('#fechar-config').addEventListener('click', () => { $('#config').hidden = true; carregarServidores().then(() => { desenharCab(); desenharMensagens(false); }).catch(() => {}); });
$('#config').addEventListener('click', ev => { if (ev.target.id === 'config') $('#fechar-config').click(); });
$('#busca-config').addEventListener('input', ev => {
  const q = ev.target.value.trim().toLowerCase(); if (!q) return;
  const aba = Object.keys(BUSCA_CONFIG).find(a => BUSCA_CONFIG[a].includes(q)) || Object.keys(BUSCA_CONFIG).find(a => BUSCA_CONFIG[a].split(' ').some(p => p.startsWith(q)));
  if (aba && aba !== est.aba) mostrarAba(aba);
});
document.addEventListener('click', ev => { const m = $('#menu-flutuante'); if (!m.hidden && !m.contains(ev.target) && !ev.target.closest('#bt-mais, #servidor-menu') && !(m._ancora && m._ancora.contains(ev.target))) fecharMenu(); });
document.addEventListener('keydown', ev => {
  if (ev.key === 'Escape') { if (!$('#menu-flutuante').hidden) fecharMenu(); else if (!$('#config').hidden) $('#fechar-config').click(); else document.body.classList.remove('lista-aberta'); }
  if ((ev.ctrlKey || ev.metaKey) && ev.key.toLowerCase() === 'k') { ev.preventDefault(); document.body.classList.add('lista-aberta'); $('#busca').focus(); }
});
for (const b of document.querySelectorAll('.aba')) b.addEventListener('click', () => mostrarAba(b.dataset.aba));

iniciar();

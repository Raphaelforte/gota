// Gota para computador: o chat no mesmo visual do painel da Gota no celular. Conversa só com o cérebro deste
// computador (127.0.0.1), com a chave dele. Sem innerHTML: todo texto entra como texto (a resposta da IA nunca vira HTML).
import { Gota as Desenho, CORES as CORES_G, PARADO, PENSANDO, FELIZ, PRECISA, cores, hex, escurecer, icone } from './gota-desenho.js';

const $ = s => document.querySelector(s);
const CORES = Object.fromEntries(Object.entries(CORES_G).map(([k, c]) => [k, [hex(c[0]), hex(c[1])]]));
const HIST_MAX = 300;
const est = { token: '', gotas: [], atual: null, ocupada: {}, estado: {}, novas: {}, anexos: [], seq: -1, aprov: {}, aba: 'geral',
  provedores: [], contas: [], remotas: [], pilulas: [], nome: '' };
const todas = () => [...est.gotas.filter(g => g.visivel !== false), ...est.remotas];
const ehRemota = g => !!(g && g.aparelho);

// ---------- utilidades ----------

function el(tag, attrs = {}, ...filhos) {
  const e = document.createElement(tag);
  for (const [k, v] of Object.entries(attrs)) {
    if (v == null || v === false) continue;
    if (k === 'class') e.className = v;
    else if (k === 'style') e.style.cssText = v;
    else if (k.startsWith('on')) e.addEventListener(k.slice(2), v);
    else e.setAttribute(k, v === true ? '' : v);
  }
  for (const f of filhos) if (f != null && f !== false) e.append(f);
  return e;
}

/** Gotinha desenhada (a mesma do app), num canvas do tamanho pedido. */
function bolinha(cor, tam = 30, roupa = 'auto') {
  const cv = el('canvas', { style: `width:${tam}px;height:${tam}px;flex-shrink:0` });
  cv._gota = new Desenho(cv, { cor, roupa, mini: true });
  return cv;
}

function tema(g) {
  const c = cores(g && g.cor), r = document.documentElement.style;
  r.setProperty('--c1', hex(c[0])); r.setProperty('--c2', hex(c[1])); r.setProperty('--c1e', hex(escurecer(c[0])));
}

function hora(ms) {
  const d = new Date(ms), hoje = new Date().toDateString() === d.toDateString();
  return d.toLocaleString('pt-BR', hoje ? { hour: '2-digit', minute: '2-digit' } : { day: '2-digit', month: '2-digit', hour: '2-digit', minute: '2-digit' });
}

let avisoT;
function aviso(t) {
  const a = $('#aviso'); a.textContent = t; a.hidden = false;
  clearTimeout(avisoT); avisoT = setTimeout(() => { a.hidden = true; }, 4500);
}

const esperar = ms => new Promise(r => setTimeout(r, ms));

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

async function abrir(o) {
  try { const r = await api('/abrir', o); if (r.erro) aviso(r.erro); } catch (e) { aviso(e.message); }
}

// ---------- texto rico (markdown simples, sem HTML) ----------

const MARCA_ACAO = /\[\[gota:(\{.*?\})\]\]/gs;
const MARCA_OPCOES = /\[\[op[çc][õo]es:\s*(.+?)\]\]/gis;

function semMarcas(s) { return String(s || '').replace(MARCA_ACAO, '').replace(MARCA_OPCOES, '').replace(/\n{3,}/g, '\n\n').trim(); }

function acoesDe(s) {
  const l = [];
  for (const m of String(s || '').matchAll(MARCA_ACAO)) { try { const o = JSON.parse(m[1]); if (o && o.acao) l.push(o); } catch {} }
  return l;
}

function opcoesDe(s) {
  const l = [];
  for (const m of String(s || '').matchAll(MARCA_OPCOES))
    for (const o of m[1].split('|')) { const t = o.trim(); if (t && t.length <= 60 && l.length < 6 && !l.includes(t)) l.push(t); }
  return l;
}

function linkEl(texto, url) {
  return el('a', { href: url, onclick: ev => { ev.preventDefault(); abrir({ url }); } }, texto);
}

function inline(s) {
  const frag = document.createDocumentFragment();
  const re = /(\*\*[^*\n]+\*\*|`[^`\n]+`|\[[^\]\n]+\]\((?:https?:\/\/|mailto:)[^)\s]+\)|(?:https?:\/\/)[^\s<>()]+[^\s<>().,;:!?'"])/g;
  let i = 0;
  for (const m of s.matchAll(re)) {
    if (m.index > i) frag.append(s.slice(i, m.index));
    const p = m[0];
    if (p.startsWith('**')) frag.append(el('strong', {}, p.slice(2, -2)));
    else if (p.startsWith('`')) frag.append(el('code', {}, p.slice(1, -1)));
    else if (p.startsWith('[')) { const mm = p.match(/^\[([^\]]+)\]\(([^)]+)\)$/); frag.append(linkEl(mm[1], mm[2])); }
    else frag.append(linkEl(p, p));
    i = m.index + p.length;
  }
  if (i < s.length) frag.append(s.slice(i));
  return frag;
}

function textoRico(s) {
  const frag = document.createDocumentFragment();
  const partes = String(s).split(/```[a-zA-Z0-9_-]*\n?([\s\S]*?)```/);
  partes.forEach((p, k) => {
    if (k % 2) { frag.append(el('pre', {}, el('code', {}, p.replace(/\n$/, '')))); return; }
    if (k > 0) p = p.replace(/^\n+/, '');
    if (k < partes.length - 1) p = p.replace(/\n+$/, '');
    const linhas = p.split('\n');
    linhas.forEach((ln, j) => {
      const t = ln.replace(/^#{1,6}\s+/, '');
      if (t !== ln) frag.append(el('strong', {}, inline(t)));
      else frag.append(inline(ln.replace(/^(\s*)[-*]\s+/, '$1• ')));
      if (j < linhas.length - 1) frag.append('\n');
    });
  });
  return frag;
}

// ---------- histórico (fica neste computador) ----------

function hist(gid) { try { return JSON.parse(localStorage.getItem('gota-hist-' + gid) || '[]'); } catch { return []; } }
function salvarHist(gid, l) { localStorage.setItem('gota-hist-' + gid, JSON.stringify(l.slice(-HIST_MAX))); }
function adicionar(gid, m) {
  const l = hist(gid); l.push(Object.assign({ t: Date.now() }, m)); salvarHist(gid, l);
  if (est.atual === gid) desenharMensagens(); else { est.novas[gid] = (est.novas[gid] || 0) + 1; desenharGotas(); }
}

// ---------- ações (botões) ----------

function rotulo(a) {
  switch (a.acao) {
    case 'link': return '🔗 Abrir';
    case 'email': return '✉️ Abrir no programa de e-mail';
    case 'whatsapp': return '💬 Abrir no WhatsApp Web';
    case 'mapa': return a.navegar ? '🧭 Ver rota' : '🗺️ Ver no mapa';
    case 'copiar': return '📋 Copiar';
    case 'arquivo': return a.caminho ? '📄 Abrir ' + a.caminho.split('/').pop().slice(0, 40) : null;
    case 'lembrete': return a.tarefa ? '🔁 Criar rotina' : '⏰ Criar lembrete';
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

async function executar(a, gid) {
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
    case 'arquivo': return abrir({ caminho: a.caminho });
    case 'lembrete': {
      const r = await api('/lembretes/criar', { texto: a.texto || '', tarefa: a.tarefa || '', quando: a.quando || '', repetir: a.repetir || 'nao', gota: gid });
      if (r.erro) throw new Error(r.erro);
      return aviso('⏰ ' + (r.lembrete.descricao || 'Lembrete criado'));
    }
  }
}

// ---------- desenho ----------

let avatar = null, felizAte = 0;
function gotaAtual() { return todas().find(g => g.id === est.atual) || est.gotas[0]; }

function desenharGotas() {
  const box = $('#gotas'); box.replaceChildren();
  const l = todas();
  box.hidden = l.length < 2;
  for (const g of l) {
    const remota = ehRemota(g);
    box.append(el('button', { class: 'trocar' + (g.id === est.atual ? ' ativa' : ''), title: remota ? `${g.nome} · ${g.aparelho_nome} · ${g.online ? 'online' : 'offline'}` : g.nome,
      onclick: () => escolher(g.id) },
      bolinha(g.cor, 36, g.roupa), el('span', {}, g.nome),
      remota ? el('i', { class: 'globo' }, '🌐') : null, remota ? el('i', { class: 'ponto' + (g.online ? ' on' : '') }) : null,
      est.ocupada[g.id] ? el('i', { class: 'ocupada' }) : null));
    const cv = box.lastChild.querySelector('canvas');
    if (est.novas[g.id]) cv._gota.setNovidade(true);
  }
}

function desenharCab() {
  const g = gotaAtual(); if (!g) return;
  tema(g);
  if (!avatar) avatar = new Desenho($('#avatar'), { cor: g.cor, roupa: g.roupa, mini: true });
  avatar.setCor(g.cor); avatar.setRoupa(g.roupa);
  avatar.setEstado(est.ocupada[g.id] ? PENSANDO : est.aprov && Object.keys(est.aprov).length ? PRECISA : Date.now() < felizAte ? FELIZ : PARADO);
  $('#cab-nome').textContent = g.nome;
  $('#anexar').hidden = ehRemota(g);
  const b = $('#enviar'); b.replaceChildren(icone(est.ocupada[g.id] && !ehRemota(g) ? 'parar' : 'enviar', 20));
  b.classList.toggle('parar', !!est.ocupada[g.id] && !ehRemota(g));
  b.title = b.classList.contains('parar') ? 'Parar' : 'Enviar';
  b.disabled = !!est.ocupada[g.id] && ehRemota(g);
  prontoParaEnviar();
  if (ehRemota(g)) {
    $('#cab-estado').textContent = est.estado[g.id] || `🌐 ${g.aparelho_nome} · ${g.online ? '🟢 online' : '⚪ offline (a mensagem fica na fila)'}`
      + (g.sumiu ? ' · ⚠️ não aparece mais lá' : '');
    return;
  }
  const prov = (est.provedores.find(p => p.id === (g.efetivo || g.provedor)) || {}).nome || '';
  $('#cab-estado').textContent = est.estado[g.id] || (g.pronta ? 'Online · ' + prov.replace(/ \(.*/, '') : '⚠️ Sem conta de IA: abra ⚙️ › Contas de IA');
}

function prontoParaEnviar() {
  const b = $('#enviar');
  b.classList.toggle('pronto', b.classList.contains('parar') || !!$('#texto').value.trim() || est.anexos.length > 0);
}

function saudacao(g) {
  const h = new Date().getHours(), nome = est.nome;
  const oi = h < 5 ? 'Ainda acordado' : h < 12 ? 'Bom dia' : h < 18 ? 'Boa tarde' : 'Boa noite';
  const abre = oi + (nome ? ', ' + nome : '') + (h < 5 ? '? 🌙' : h < 12 ? '! ☀️' : h < 18 ? '! 👋' : '! 🌙');
  if (ehRemota(g)) return [abre, `Aqui é a ${g.nome}, do ${g.aparelho_nome}. Você está falando comigo pela rede de gotas.`];
  if (!g.pronta) return [abre, `Aqui é a ${g.nome}. Para a gente começar, conecte uma conta de IA na ⚙️ aqui em cima. É rapidinho!`];
  const conv = ['Em que posso te ajudar agora?', 'O que vamos resolver juntos?', 'Quer que eu adiante alguma coisa pra você?', 'Tô por aqui. É só pedir!'];
  return [abre, `Aqui é a ${g.nome}. ${conv[(new Date().getDate() + h) % conv.length]}`];
}

function desenharMensagens() {
  const g = gotaAtual(); if (!g) return;
  const box = $('#mensagens'); const fim = box.scrollHeight - box.scrollTop - box.clientHeight < 80;
  box.replaceChildren();
  const l = hist(g.id);
  if (!l.length) {
    const [a, b] = saudacao(g);
    const cv = el('canvas', { class: 'gota-grande' });
    box.append(el('div', { class: 'ola' }, cv, el('p', {}, el('b', {}, a)), el('p', {}, b),
      el('p', { class: 'fraco' }, ehRemota(g) ? 'Eu respondo lá do meu aparelho. Ações que não têm volta (enviar, apagar, pagar…) eu só faço com o seu "sim" lá.'
        : 'Posso organizar arquivos, pesquisar, escrever, instalar programas e falar com as gotas dos seus outros aparelhos.')));
    new Desenho(cv, { cor: g.cor, roupa: g.roupa });
  }
  l.forEach((m, i) => {
    const ultima = i === l.length - 1;
    if (m.de === 'eu') { box.append(el('div', { class: 'msg eu' }, textoRico(m.mostrar || m.texto), el('span', { class: 'hora' }, hora(m.t)))); return; }
    box.append(el('div', { class: 'msg dela' + (m.erro ? ' erro' : '') }, m.titulo ? el('div', { class: 'titulo' }, m.titulo) : null,
      textoRico(semMarcas(m.texto) || '(sem texto)'), el('span', { class: 'hora' }, hora(m.t))));
    for (const a of acoesDe(m.texto).filter(a => rotulo(a))) {
      const soCel = rotulo(a) === '📱 Só no celular';
      box.append(el('button', { class: 'acao' + (soCel ? ' so-celular' : ''), disabled: soCel, onclick: async ev => {
        const b = ev.currentTarget; b.disabled = true;
        try { await executar(a, g.id); } catch (e) { aviso(e.message); } finally { setTimeout(() => { b.disabled = false; }, 1200); }
      } }, el('b', {}, rotulo(a)), el('small', {}, detalhe(a))));
    }
    const ops = opcoesDe(m.texto);
    if (ops.length && ultima) {
      const col = el('div', { class: 'opcoes' });
      ops.forEach((o, k) => {
        const vis = o.replace(/\s+[0-9a-f]{4}$/, '');
        col.append(el('button', { class: 'opcao' + (k === 0 ? ' primeira' : ''), disabled: !!est.ocupada[g.id], onclick: () => enviar(o, vis === o ? o : `${vis} (${o.slice(-4)})`) }, vis));
      });
      box.append(col);
    }
  });
  if (est.ocupada[g.id]) box.append(el('div', { class: 'digitando' }, el('i'), el('i'), el('i'),
    est.estado[g.id] && est.estado[g.id] !== 'Pensando…' ? el('span', {}, est.estado[g.id]) : null));
  if (fim || l.length < 3) box.scrollTop = box.scrollHeight;
}

function desenharPilulas() {
  const box = $('#pilulas'); box.replaceChildren();
  const g = gotaAtual();
  const l = ehRemota(g) ? [] : est.pilulas;
  box.hidden = !l.length;
  for (const p of l) box.append(el('button', { class: 'pilula', onclick: () => pilula(p) }, p.rotulo));
}

async function pilula(p) {
  const g = gotaAtual(); if (!g || est.ocupada[g.id]) return;
  if (p.acao === 'uso') {
    adicionar(g.id, { de: 'ela', texto: '📊 Vendo o uso dos planos…' });
    try { const r = await api('/uso', {}); const l = hist(g.id); l[l.length - 1].texto = r.texto || r.erro || '(sem dados)'; salvarHist(g.id, l); desenharMensagens(); }
    catch (e) { aviso(e.message); }
    return;
  }
  if (p.texto) enviar(p.texto, p.rotulo);
}

function escolher(gid) {
  est.atual = gid; delete est.novas[gid];
  localStorage.setItem('gota-atual', gid);
  desenharGotas(); desenharCab(); desenharPilulas(); desenharMensagens();
  $('#mensagens').scrollTop = $('#mensagens').scrollHeight;
  $('#texto').focus();
}

// ---------- conversar ----------

async function enviar(texto, mostrar) {
  const g = gotaAtual();
  texto = String(texto || '').trim();
  const anexos = est.anexos.map(a => a.caminho);
  if (!g || est.ocupada[g.id] || (!texto && !anexos.length)) return;
  const nomes = est.anexos.map(a => '📎 ' + a.nome).join('\n');
  adicionar(g.id, { de: 'eu', texto, mostrar: [mostrar || texto, nomes].filter(Boolean).join('\n') });
  est.anexos = []; desenharAnexos();
  est.ocupada[g.id] = true; est.estado[g.id] = 'Pensando…';
  desenharGotas(); desenharCab(); desenharMensagens();
  let ok = false;
  try {
    const r = ehRemota(g) ? await api('/remotas/chat', { id: g.id, texto }) : await api('/chat', { gota: g.id, texto, anexos });
    est.ocupada[g.id] = false; delete est.estado[g.id];
    adicionar(g.id, r.erro ? { de: 'ela', texto: r.erro, erro: true } : { de: 'ela', texto: r.resposta || '(sem resposta)' });
    ok = !r.erro;
    if (document.hidden && ok) notificar(g, semMarcas(r.resposta));
  } catch (e) {
    est.ocupada[g.id] = false; delete est.estado[g.id];
    if (e instanceof SemAcesso) return semAcesso();
    adicionar(g.id, { de: 'ela', texto: e.message, erro: true });
  }
  if (ok && est.atual === g.id) felizAte = Date.now() + 1400;
  desenharGotas(); desenharCab(); desenharMensagens();
}

function notificar(g, texto) {
  if (!('Notification' in window) || Notification.permission !== 'granted') return;
  try {
    const n = new Notification(g ? g.nome : 'Gota', { body: String(texto || '').slice(0, 180), icon: 'gota.svg', tag: 'gota-' + (g ? g.id : '') });
    n.onclick = () => { window.focus(); if (g) escolher(g.id); n.close(); };
  } catch {}
}

async function anexar(arquivos) {
  for (const f of arquivos) {
    if (est.anexos.length >= 6) { aviso('No máximo 6 anexos por mensagem.'); break; }
    if (f.size > 25 * 1024 * 1024) { aviso(`${f.name}: grande demais (máximo 25 MB).`); continue; }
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

// ---------- eventos do cérebro (trabalho, aprovações, mensagens sozinhas) ----------

function tratarEvento(e) {
  const gid = e.gota && todas().some(g => g.id === e.gota) ? e.gota : null;
  switch (e.tipo) {
    case 'trabalho':
      if (gid && e.texto) est.estado[gid] = (e.origem === 'terminal' ? '🖥️ Terminal: ' : e.origem === 'rede' ? '📨 ' : '') + e.texto;
      break;
    case 'pronto':
      if (gid && !est.ocupada[gid]) delete est.estado[gid];
      else if (gid) est.estado[gid] = 'Pensando…';
      break;
    case 'mensagem':
      if (e.id) {
        const g = todas().find(x => x.id === e.gota) || est.gotas[0];
        const vistas = JSON.parse(sessionStorage.getItem('gota-vistas') || '[]');
        if (g && !vistas.includes(e.id)) {
          vistas.push(e.id); sessionStorage.setItem('gota-vistas', JSON.stringify(vistas.slice(-100)));
          adicionar(g.id, { de: 'ela', texto: e.texto, titulo: e.titulo || '' });
          if (document.hidden || est.atual !== g.id) notificar(g, (e.titulo ? e.titulo + ': ' : '') + e.texto);
        }
        api('/caixa/lida', { id: e.id }).catch(() => {});
      }
      break;
    case 'aviso': if (e.texto) aviso(e.texto); break;
    case 'aprovar': est.aprov[e.id] = e; desenharAprovacoes(); if (document.hidden) notificar(null, 'Pedido de permissão: ' + e.texto); break;
    case 'aprovado': delete est.aprov[e.id]; desenharAprovacoes(); break;
  }
  desenharGotas(); desenharCab();
  if (gid === est.atual) desenharMensagens();
}

function desenharAprovacoes() {
  const box = $('#aprovacoes'); box.replaceChildren();
  for (const a of Object.values(est.aprov)) {
    const responder = async r => { delete est.aprov[a.id]; desenharAprovacoes(); desenharCab(); try { await api('/aprovacao', { id: a.id, resposta: r }); } catch (e) { aviso(e.message); } };
    box.append(el('div', { class: 'aprovar' }, el('b', {}, '🖥️ O Claude do Terminal pede permissão'), el('div', {}, a.texto || ''),
      a.detalhe ? el('div', { class: 'det' }, a.detalhe) : null,
      el('div', { class: 'linha' }, el('button', { class: 'principal', onclick: () => responder('permitir') }, 'Permitir'),
        el('button', { class: 'perigo', onclick: () => responder('negar') }, 'Negar'),
        el('button', { class: 'link', onclick: () => responder('terminal') }, 'Responder no Terminal'))));
  }
}

async function ouvirEventos() {
  for (;;) {
    try {
      const r = await api('/eventos', { desde: est.seq, esperar: 25 });
      const primeira = est.seq < 0;
      est.seq = r.seq;
      for (const e of r.eventos || []) if (!primeira || ['aprovar', 'mensagem'].includes(e.tipo)) tratarEvento(e);
    } catch (e) {
      if (e instanceof SemAcesso) return semAcesso();
      await esperar(3000);
    }
  }
}

// ---------- configurações ----------

const ABAS = { geral: abaGeral, contas: abaContas, gotas: abaGotas, rede: abaRede, lembretes: abaLembretes };

function abrirConfig(aba) {
  $('#config').hidden = false;
  mostrarAba(aba || est.aba);
}

async function mostrarAba(aba) {
  est.aba = aba;
  for (const b of document.querySelectorAll('.aba')) b.classList.toggle('ativa', b.dataset.aba === aba);
  const box = $('#conteudo-config');
  box.replaceChildren(el('p', { class: 'fraco' }, 'Carregando…'));
  try { box.replaceChildren(...(await ABAS[aba]())); }
  catch (e) { if (e instanceof SemAcesso) return semAcesso(); box.replaceChildren(el('p', { class: 'erro-txt' }, e.message)); }
}

async function abaGeral() {
  const c = await api('/config', {});
  const nome = el('input', { value: c.nome || '', maxlength: 40, placeholder: 'Ex.: Raphael' });
  const simples = el('input', { type: 'checkbox' }); simples.checked = !!c.simples;
  const estilo = el('textarea', { rows: 3, maxlength: 600, placeholder: 'Ex.: escrevo curto, sem emoji, trato todo mundo por você' }, c.estilo || '');
  const notif = el('button', { class: 'secundario', onclick: async () => { const p = await Notification.requestPermission(); aviso(p === 'granted' ? 'Notificações ligadas.' : 'As notificações ficaram desligadas.'); } }, '🔔 Ligar notificações da janela');
  const msg = el('span', { class: 'pequeno' });
  return [
    el('label', {}, 'Como as gotas devem te chamar', nome),
    el('label', {}, 'Seu jeito de escrever (para as gotas escreverem como você)', estilo),
    el('label', {}, simples, 'Modo simples: respostas com palavras simples, um passo por vez'),
    el('div', { class: 'linha' }, el('button', { class: 'principal', onclick: async () => {
      try { await api('/config', { nome: nome.value, simples: simples.checked, estilo: estilo.value }); msg.textContent = 'Salvo.'; msg.className = 'pequeno bom-txt'; }
      catch (e) { msg.textContent = e.message; msg.className = 'pequeno erro-txt'; }
    } }, 'Salvar'), msg),
    el('h3', {}, 'Avisos'),
    el('p', { class: 'fraco pequeno' }, 'Com a janela fechada, lembretes e pedidos de outros aparelhos chegam como notificação do sistema.'),
    'Notification' in window && Notification.permission !== 'granted' ? notif : null,
    el('h3', {}, 'Sobre'),
    el('p', { class: 'fraco pequeno' }, `Gota para computador · cérebro ${est.versao || '?'} · ${est.computador || ''}`),
  ];
}

async function abaContas() {
  const [c, p] = await Promise.all([api('/contas', {}), api('/provedores', {})]);
  est.contas = c.contas || []; est.provedores = p.provedores || [];
  const out = [el('p', { class: 'fraco pequeno' }, 'As gotas do Claude e do Codex usam o seu próprio plano (assinatura) e rodam com os mesmos poderes do Terminal neste computador.')];
  for (const k of est.contas) {
    const nomeP = k.provedor === 'claude' ? 'Claude' : 'ChatGPT (Codex)';
    out.push(el('div', { class: 'cartao2' }, el('div', { class: 'topo' },
      el('div', { class: 't' }, el('b', {}, nomeP + (k.principal ? '' : ' · conta extra')),
        el('div', { class: 'fraco pequeno' }, k.conectada ? `✅ ${k.email || 'conectada'}${k.plano ? ' · plano ' + k.plano : ''}` : 'Não conectada')),
      !k.conectada ? el('button', { class: 'principal', onclick: () => conectar(k.provedor) }, 'Conectar') : null,
      !k.principal ? el('button', { class: 'perigo', onclick: async () => { if (confirm('Remover esta conta da Gota?')) { await api('/contas/remover', { id: k.id }); mostrarAba('contas'); } } }, 'Remover') : null)));
  }
  out.push(el('div', { class: 'linha' }, el('button', { class: 'secundario', onclick: () => conectar('claude') }, '+ Outra conta do Claude'),
    el('button', { class: 'secundario', onclick: () => conectar('codex') }, '+ Outra conta do ChatGPT')));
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

async function conectar(prov) {
  const box = $('#conteudo-config');
  box.replaceChildren(el('p', {}, 'Abrindo o login…'));
  let r;
  try { r = await api('/contas/login', { provedor: prov }); } catch (e) { box.replaceChildren(el('p', { class: 'erro-txt' }, e.message)); return; }
  if (r.erro || !r.id) { box.replaceChildren(el('p', { class: 'erro-txt' }, r.erro || 'Não consegui começar o login.')); return; }
  if (r.url) abrir({ url: r.url });
  const st = el('p', { class: 'fraco' }, 'Faça o login na página que abriu no navegador.');
  const cod = el('input', { placeholder: 'Cole aqui o código que aparece no fim do login', autocomplete: 'off' });
  let ativo = true;
  const cancelar = el('button', { class: 'link', onclick: async () => { ativo = false; await api('/contas/cancelar', { id: r.id }).catch(() => {}); mostrarAba('contas'); } }, 'Cancelar');
  const fim = async s => {
    if (s.estado === 'ok') { ativo = false; aviso('Conta conectada!'); await carregarGotas(); mostrarAba('contas'); return true; }
    if (s.estado === 'erro') { ativo = false; st.textContent = s.erro; st.className = 'erro-txt'; return true; }
    if (s.estado === 'codigo_invalido') { st.textContent = s.erro; st.className = 'erro-txt'; }
    return false;
  };
  box.replaceChildren(el('h3', {}, prov === 'claude' ? 'Conectar o Claude' : 'Conectar o ChatGPT'), st,
    r.url ? el('p', { class: 'pequeno' }, 'Não abriu? ', linkEl('abra o login', r.url)) : null,
    r.precisa_codigo ? el('div', {}, cod, el('div', { class: 'linha' }, el('button', { class: 'principal', onclick: async () => {
      if (!cod.value.trim()) return;
      st.textContent = 'Conferindo…'; st.className = 'fraco';
      try { await fim(await api('/contas/codigo', { id: r.id, codigo: cod.value.trim() })); } catch (e) { st.textContent = e.message; }
    } }, 'Continuar'), cancelar)) : el('div', { class: 'linha' }, cancelar));
  while (ativo && !$('#config').hidden) {
    try { if (await fim(await api('/contas/status', { id: r.id, esperar: 20 }))) break; } catch { await esperar(3000); }
  }
}

async function abaGotas() {
  await carregarGotas();
  const out = [el('p', { class: 'fraco pequeno' }, 'Cada gota é uma assistente com nome, cor, jeito e conta de IA próprios. As visíveis aparecem para os seus outros aparelhos na rede de gotas.')];
  for (const g of est.gotas) {
    out.push(el('div', { class: 'cartao2' }, el('div', { class: 'topo' }, bolinha(g.cor),
      el('div', { class: 't' }, el('b', {}, g.nome), el('div', { class: 'fraco pequeno' },
        ((est.provedores.find(p => p.id === g.provedor) || {}).nome || g.provedor) + (g.modelo ? ' · ' + g.modelo : '') + (g.visivel === false ? ' · escondida' : ''))),
      el('button', { class: 'secundario', onclick: () => editarGota(g) }, 'Editar'))));
  }
  out.push(el('div', { class: 'linha' }, el('button', { class: 'principal', onclick: () => editarGota(null) }, '+ Nova gota')));
  return out;
}

async function editarGota(g) {
  if (!est.provedores.length) est.provedores = (await api('/provedores', {})).provedores || [];
  const novo = !g; g = g || { nome: '', cor: 'roxo', provedor: 'claude', modelo: '', persona: '', visivel: true };
  const nome = el('input', { value: g.nome, maxlength: 30, placeholder: 'Ex.: Master' });
  let cor = g.cor;
  const cores = el('div', { class: 'cores' });
  const desenharCores = () => { cores.replaceChildren(...Object.keys(CORES).map(c => {
    const b = el('button', { class: 'cor' + (c === cor ? ' sel' : ''), title: c, style: `background:linear-gradient(135deg, ${CORES[c][0]}, ${CORES[c][1]})`, onclick: () => { cor = c; desenharCores(); } });
    return b; })); };
  desenharCores();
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
  $('#conteudo-config').replaceChildren(el('h3', {}, novo ? 'Nova gota' : 'Editar ' + g.nome),
    el('label', {}, 'Nome', nome), el('label', {}, 'Cor'), cores, el('label', {}, 'Conta de IA', prov),
    el('label', {}, 'Modelo', modelo, lista), el('label', {}, 'Personalidade e foco', persona),
    el('label', {}, visivel, 'Aparece na lista e para os outros aparelhos'), msg,
    el('div', { class: 'linha' },
      el('button', { class: 'principal', onclick: async () => {
        try {
          const r = await api('/gotas/salvar', { gota: { id: g.id, nome: nome.value, cor, provedor: prov.value, modelo: modelo.value, persona: persona.value, visivel: visivel.checked, roupa: g.roupa, conta: g.conta } });
          await carregarGotas(); if (novo) escolher(r.gota.id); mostrarAba('gotas');
        } catch (e) { msg.textContent = e.message; }
      } }, 'Salvar'),
      el('button', { class: 'link', onclick: () => mostrarAba('gotas') }, 'Voltar'),
      !novo ? el('button', { class: 'perigo', style: 'margin-left:auto', onclick: async () => {
        if (!confirm(`Apagar a gota ${g.nome}? A conversa dela neste computador também some.`)) return;
        try { await api('/gotas/apagar', { id: g.id }); localStorage.removeItem('gota-hist-' + g.id); await carregarGotas(); mostrarAba('gotas'); }
        catch (e) { msg.textContent = e.message; }
      } }, 'Apagar') : null));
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
      bt.disabled = true; msg.textContent = ''; msg.className = 'fraco pequeno'; msg.textContent = 'Entrando e conferindo a frase…';
      try {
        const r = await api('/contagota/entrar', { email: email.value, senha: senha.value, frase: frase.value, nome_aparelho: nomeAp.value });
        if (r.erro) { msg.className = 'erro-txt pequeno'; msg.textContent = r.erro; return; }
        aviso('Pronto: este computador entrou na rede de gotas.'); mostrarAba('rede'); atualizarRede();
      } catch (e) { msg.className = 'erro-txt pequeno'; msg.textContent = e.message; } finally { bt.disabled = false; senha.value = ''; }
    };
    return [el('p', { class: 'fraco pequeno' }, 'Entre com a mesma Conta Gota e a mesma frase de segurança do app no celular. Assim as gotas deste computador e as dos seus outros aparelhos conversam entre si (tudo trancado com a frase).'),
      el('label', {}, 'E-mail', email), el('label', {}, 'Senha da Conta Gota', senha), el('label', {}, 'Frase de segurança', frase),
      el('label', {}, 'Nome deste computador na rede', nomeAp), msg, el('div', { class: 'linha' }, bt),
      el('p', { class: 'fraco pequeno' }, 'Ainda não tem conta? Crie no app da Gota no celular, em Conta Gota.')];
  }
  const r = await api('/rede', {}).catch(e => ({ erro: e.message, aparelhos: [] }));
  const out = [el('div', { class: 'cartao2' }, el('div', { class: 'topo' }, el('div', { class: 't' },
    el('b', {}, s.ligada ? '🟢 Na rede de gotas' : '🟡 Rede desligada'),
    el('div', { class: 'fraco pequeno' }, `${s.email || ''} · este computador: ${s.nome_aparelho || ''}`), s.erro ? el('div', { class: 'erro-txt pequeno' }, s.erro) : null),
    el('button', { class: 'perigo', onclick: async () => { if (confirm('Sair da Conta Gota neste computador? As gotas daqui saem da rede.')) { await api('/contagota/sair', {}); mostrarAba('rede'); atualizarRede(); } } }, 'Sair')))];
  out.push(el('h3', {}, 'Seus aparelhos'));
  if (r.erro) out.push(el('p', { class: 'erro-txt pequeno' }, r.erro));
  for (const a of r.aparelhos || []) {
    const cart = el('div', { class: 'cartao2' }, el('b', {}, (a.online ? '🟢 ' : '⚪ ') + a.nome + (a.este ? ' (este)' : '')),
      el('div', { class: 'fraco pequeno' }, a.trancado ? '🔒 usa outra frase de segurança' : a.na_rede ? (a.este ? (a.gotas || []).map(g => g.nome).join(', ') : '') || (a.este ? 'sem gotas visíveis' : '') : 'sem a rede de gotas ligada'));
    if (!a.este && a.na_rede) {
      if (!(a.gotas || []).length) cart.append(el('div', { class: 'fraco pequeno' }, 'sem gotas visíveis'));
      for (const g of a.gotas || []) {
        const ja = est.remotas.find(x => x.aparelho === a.id && x.gota === g.id);
        cart.append(el('div', { class: 'linha', style: 'margin-top:8px' }, bolinha(g.cor, 22), el('span', { style: 'flex:1' }, g.nome),
          ja ? el('button', { class: 'perigo', onclick: async () => { await api('/remotas/remover', { id: ja.id }); localStorage.removeItem('gota-hist-' + ja.id); await carregarRemotas(); mostrarAba('rede'); } }, 'Tirar da tela')
             : el('button', { class: 'secundario', onclick: async () => {
               const x = await api('/remotas/adicionar', { aparelho: a.id, gota: g.id });
               if (x.erro) return aviso(x.erro);
               await carregarRemotas(); aviso(`${g.nome} do ${a.nome} está na sua lista.`); mostrarAba('rede');
             } }, '🌐 Trazer para a tela')));
      }
    }
    out.push(cart);
  }
  out.push(el('p', { class: 'fraco pequeno' }, 'Para pedir algo a uma gota de outro aparelho, é só falar com uma gota daqui: "pede pra gota do celular…".'));
  return out;
}

async function abaLembretes() {
  const r = await api('/lembretes', {});
  const l = r.lembretes || [];
  const out = [el('p', { class: 'fraco pequeno' }, 'Para criar, peça para uma gota: "me lembra amanhã às 9 de…" ou "todo dia às 8 me resume os e-mails".')];
  if (!l.length) out.push(el('p', { class: 'fraco' }, 'Nenhum lembrete ou rotina.'));
  for (const x of l) {
    out.push(el('div', { class: 'cartao2' }, el('div', { class: 'topo' }, el('div', { class: 't' }, el('b', {}, (x.tarefa ? '🔁 ' : '⏰ ') + x.texto),
      el('div', { class: 'fraco pequeno' }, x.descricao || '')),
      el('button', { class: 'perigo', onclick: async () => { await api('/lembretes/apagar', { id: x.id }); mostrarAba('lembretes'); } }, 'Apagar'))));
  }
  return out;
}

async function atualizarRede() {}

// ---------- início ----------

async function carregarRemotas(desenhar = true) {
  try { est.remotas = (await api('/remotas', {})).remotas || []; } catch (e) { if (e instanceof SemAcesso) throw e; }
  if (desenhar) { desenharGotas(); if (ehRemota(gotaAtual())) desenharCab(); }
}

const PILULAS_PC = new Set(['organizar', 'ideias', 'uso', 'semana']);

async function carregarGotas() {
  const [r, p, c, pl] = await Promise.all([api('/gotas', {}), est.provedores.length ? null : api('/provedores', {}),
    api('/config', {}).catch(() => ({})), api('/pilulas', {}).catch(() => ({}))]);
  est.gotas = r.gotas || [];
  if (p) est.provedores = p.provedores || [];
  est.nome = (c.nome || '').split(' ')[0];
  // atalhos do celular que dependem de notificações, Mãos ou print ficam de fora no computador
  est.pilulas = (pl.pilulas || []).filter(x => PILULAS_PC.has(x.id) || (x.texto && !/notifica|maos|mãos|print/i.test(x.texto) && !x.acao));
  await carregarRemotas(false);
  if (!todas().some(g => g.id === est.atual)) est.atual = (todas()[0] || est.gotas[0] || {}).id;
  desenharGotas(); desenharCab(); desenharPilulas();
}

function semAcesso() {
  localStorage.removeItem('gota-token');
  $('#painel').hidden = true; $('#config').hidden = true; $('#sem-acesso').hidden = false;
  new Desenho($('#gota-sem-acesso'), { cor: 'azul' });
}

async function iniciar() {
  for (const [id, ic] of [['nova-conversa', 'nova'], ['trazer-gota', 'rede'], ['abrir-config', 'config'], ['anexar', 'clipe'], ['fechar-config', 'voltar']])
    $('#' + id).append(icone(ic, ic === 'clipe' ? 20 : 18));
  $('#enviar').append(icone('enviar', 20));
  const h = new URLSearchParams(location.hash.slice(1));
  if (h.get('t')) { localStorage.setItem('gota-token', h.get('t')); history.replaceState(null, '', location.pathname); }
  est.token = localStorage.getItem('gota-token') || '';
  if (!est.token) return semAcesso();
  try {
    const p = await api('/plataforma', {});
    est.versao = p.versao; est.computador = p.computador;
    est.atual = localStorage.getItem('gota-atual');
    await carregarGotas();
  } catch (e) {
    if (e instanceof SemAcesso) return semAcesso();
    document.body.replaceChildren(el('div', { class: 'centro-vazio', style: 'padding-top:20vh' }, el('h2', {}, '💧 A Gota está ligando…'), el('p', { class: 'fraco' }, e.message)));
    setTimeout(() => location.reload(), 4000);
    return;
  }
  $('#painel').hidden = false;
  escolher(est.atual);
  setInterval(() => carregarRemotas().catch(() => {}), 30000);
  setInterval(() => { if (!document.hidden) desenharCab(); }, 1500);   // a gota volta de "feliz" para "parada"
  ouvirEventos();
  if (!est.gotas.some(g => g.pronta)) abrirConfig('contas');
}

// ---------- ligações da tela ----------

$('#form-msg').addEventListener('submit', ev => {
  ev.preventDefault();
  const g = gotaAtual();
  if (g && est.ocupada[g.id] && !ehRemota(g)) { api('/parar', { gota: g.id }).catch(e => aviso(e.message)); return; }
  const t = $('#texto').value; $('#texto').value = ''; ajustarTexto(); enviar(t);
});
function ajustarTexto() { const t = $('#texto'); t.style.height = 'auto'; t.style.height = Math.min(t.scrollHeight, 140) + 'px'; prontoParaEnviar(); }
$('#texto').addEventListener('input', ajustarTexto);
$('#texto').addEventListener('keydown', ev => { if (ev.key === 'Enter' && !ev.shiftKey && !ev.isComposing) { ev.preventDefault(); if ($('#texto').value.trim() || est.anexos.length) $('#form-msg').requestSubmit(); } });
$('#texto').addEventListener('paste', ev => { const fs = [...(ev.clipboardData?.files || [])]; if (fs.length) { ev.preventDefault(); anexar(fs); } });
$('#anexar').addEventListener('click', () => $('#arquivo').click());
$('#arquivo').addEventListener('change', ev => { anexar([...ev.target.files]); ev.target.value = ''; });
const painel = $('#painel');
painel.addEventListener('dragover', ev => { if (ev.dataTransfer?.types?.includes('Files')) { ev.preventDefault(); painel.classList.add('arrastando'); } });
painel.addEventListener('dragleave', ev => { if (!painel.contains(ev.relatedTarget)) painel.classList.remove('arrastando'); });
painel.addEventListener('drop', ev => { ev.preventDefault(); painel.classList.remove('arrastando'); if (!ehRemota(gotaAtual())) anexar([...(ev.dataTransfer?.files || [])]); });
$('#avatar').addEventListener('dblclick', () => avatar && avatar.carinho());
$('#nova-conversa').addEventListener('click', async () => {
  const g = gotaAtual(); if (!g || est.ocupada[g.id]) return;
  if (!confirm(`Começar uma conversa nova com a ${g.nome}? Ela esquece o contexto desta conversa (a memória de longo prazo continua).`)) return;
  try { if (!ehRemota(g)) await api('/nova', { gota: g.id }); salvarHist(g.id, []); desenharMensagens(); } catch (e) { aviso(e.message); }
});
$('#abrir-config').addEventListener('click', () => abrirConfig());
$('#trazer-gota').addEventListener('click', () => abrirConfig('rede'));
$('#fechar-config').addEventListener('click', () => { $('#config').hidden = true; carregarGotas().then(() => desenharMensagens()).catch(() => {}); });
$('#config').addEventListener('click', ev => { if (ev.target.id === 'config') $('#fechar-config').click(); });
document.addEventListener('keydown', ev => { if (ev.key === 'Escape' && !$('#config').hidden) $('#fechar-config').click(); });
for (const b of document.querySelectorAll('.aba')) b.addEventListener('click', () => mostrarAba(b.dataset.aba));

iniciar();

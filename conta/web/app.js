// Gota na web: um "aparelho" da Conta Gota que só conversa com as gotas dos outros aparelhos.
// Tudo o que vai para o servidor sai trancado com a frase (cripto.js); a frase fica só na memória desta aba.
import * as C from './cripto.js';

const API = location.pathname.replace(/\/web(\/.*)?$/, '') || '/conta';   // /conta/web/ → /conta; getgota.com.br/web/ → /conta
const $ = s => document.querySelector(s);
const PRESENCA_MS = 60000, LISTA_MS = 30000, HIST_MAX = 400;

const est = { token: '', conta: '', email: '', chaves: null, aparelhos: [], atual: null, hist: [], ligado: false, nome: '' };

// ---------- utilidades ----------

function el(tag, attrs = {}, ...filhos) {
  const e = document.createElement(tag);
  for (const [k, v] of Object.entries(attrs)) {
    if (v == null || v === false) continue;
    if (k === 'class') e.className = v;
    else if (k.startsWith('on')) e.addEventListener(k.slice(2), v);
    else e.setAttribute(k, v === true ? '' : v);
  }
  for (const f of filhos) if (f != null) e.append(f);
  return e;
}

function hex(n) { return [...crypto.getRandomValues(new Uint8Array(n))].map(b => b.toString(16).padStart(2, '0')).join(''); }

function idAparelho() {
  let id = localStorage.getItem('gota-web-aparelho');
  if (!/^web-[0-9a-f]{12}$/.test(id || '')) { id = 'web-' + hex(6); localStorage.setItem('gota-web-aparelho', id); }
  return id;
}

function nomeNavegador() {
  const u = navigator.userAgent;
  const nav = /Edg\//.test(u) ? 'Edge' : /OPR\//.test(u) ? 'Opera' : /Firefox\//.test(u) ? 'Firefox' : /Chrome\//.test(u) ? 'Chrome' : /Safari\//.test(u) ? 'Safari' : 'navegador';
  const so = /Android/.test(u) ? 'Android' : /iPhone|iPad/.test(u) ? 'iPhone' : /Windows/.test(u) ? 'Windows' : /Mac OS/.test(u) ? 'Mac' : /Linux/.test(u) ? 'Linux' : '';
  return `Navegador (${nav}${so ? ', ' + so : ''})`;
}

function haQuanto(seg) {
  const d = Date.now() / 1000 - seg;
  if (!seg) return 'nunca visto';
  if (d < 120) return 'agora';
  if (d < 3600) return `visto há ${Math.round(d / 60)} min`;
  if (d < 86400) return `visto há ${Math.round(d / 3600)} h`;
  return `visto há ${Math.round(d / 86400)} dia(s)`;
}

function hora(seg) { return new Date(seg * 1000).toLocaleString('pt-BR', { day: '2-digit', month: '2-digit', hour: '2-digit', minute: '2-digit' }); }

const esperar = ms => new Promise(r => setTimeout(r, ms));

function carregando(texto) {
  $('#carregando').hidden = !texto;
  $('#carregando-texto').textContent = texto || '';
}

/** texto com **negrito** e links, sem innerHTML */
function textoRico(s) {
  const frag = document.createDocumentFragment();
  for (const parte of String(s).split(/(\*\*[^*\n]+\*\*|https?:\/\/[^\s<>()]+)/)) {
    if (!parte) continue;
    if (/^\*\*[^*\n]+\*\*$/.test(parte)) frag.append(el('strong', {}, parte.slice(2, -2)));
    else if (/^https?:\/\//.test(parte)) frag.append(el('a', { href: parte, target: '_blank', rel: 'noopener noreferrer' }, parte));
    else frag.append(parte);
  }
  return frag;
}

// ---------- servidor ----------

class SessaoExpirou extends Error {}

async function api(metodo, rota, corpo, semSessao = false) {
  const h = { 'Accept': 'application/json' };
  if (corpo !== undefined) h['Content-Type'] = 'application/json';
  if (!semSessao) h['Authorization'] = 'Bearer ' + est.token;
  let r;
  try { r = await fetch(API + rota, { method: metodo, headers: h, body: corpo !== undefined ? JSON.stringify(corpo) : undefined, cache: 'no-store' }); }
  catch { throw new Error('Sem conexão com a Conta Gota. Confira a internet.'); }
  let j = {};
  try { j = await r.json(); } catch {}
  if (r.status === 401 && !semSessao) throw new SessaoExpirou(j.erro || 'Entre de novo.');
  if (!r.ok) {
    const e = String(j.erro || `Erro ${r.status}`);
    throw new Error(e.charAt(0).toUpperCase() + e.slice(1));
  }
  return j;
}

// ---------- histórico (fica neste navegador, trancado com a frase) ----------

const chaveHist = () => 'gota-web-hist-' + est.conta;

async function carregarHist() {
  est.hist = [];
  const b = localStorage.getItem(chaveHist());
  if (!b) return;
  try { const o = JSON.parse(await C.decifrar(est.chaves, b)); if (Array.isArray(o)) est.hist = o; } catch {}
}

let gravando = null;
function gravarHist() {
  clearTimeout(gravando);
  gravando = setTimeout(async () => {
    est.hist = est.hist.slice(-HIST_MAX);
    try { localStorage.setItem(chaveHist(), await C.cifrar(est.chaves, JSON.stringify(est.hist))); } catch {}
  }, 300);
}

// ---------- entrar / sair ----------

async function entrar(ev) {
  ev.preventDefault();
  const email = $('#email').value.trim(), senha = $('#senha').value, frase = $('#frase').value;
  const aviso = $('#aviso-entrar');
  aviso.hidden = true;
  if (frase.length < 8) { mostrarAvisoEntrar('A frase de segurança tem pelo menos 8 caracteres.'); return; }
  $('#botao-entrar').disabled = true;
  carregando('Entrando…');
  try {
    const r = await api('POST', '/v1/entrar', { email, senha, aparelho: idAparelho(), nome_aparelho: nomeNavegador() }, true);
    est.token = r.token; est.conta = r.conta; est.email = email.toLowerCase();
    carregando('Abrindo com a sua frase…');
    est.chaves = await C.derivar(frase, est.conta);
    await listar();
    const comGotas = est.aparelhos.filter(a => a.temBlob && !a.este);
    if (comGotas.length && comGotas.every(a => a.trancado)) {
      await api('POST', '/v1/aparelho/remover', { id: idAparelho() }).catch(() => {});
      limparSessao();
      mostrarAvisoEntrar('Essa frase de segurança não abre as gotas dos seus aparelhos. Use a mesma frase do app.');
      return;
    }
    sessionStorage.setItem('gota-web', JSON.stringify({ token: est.token, conta: est.conta, email: est.email }));
    $('#senha').value = ''; $('#frase').value = '';
    await abrirPainel();
  } catch (e) {
    mostrarAvisoEntrar(e.message);
  } finally {
    $('#botao-entrar').disabled = false;
    carregando('');
  }
}

function mostrarAvisoEntrar(t) { const a = $('#aviso-entrar'); a.textContent = t; a.hidden = false; }

function limparSessao() {
  est.ligado = false; est.token = ''; est.chaves = null; est.atual = null; est.hist = [];
  sessionStorage.removeItem('gota-web');
}

async function sair() {
  if (!confirm('Sair e tirar este navegador da sua Conta Gota? As conversas guardadas aqui são apagadas.')) return;
  try { await api('POST', '/v1/aparelho/remover', { id: idAparelho() }); } catch {}
  localStorage.removeItem(chaveHist());
  limparSessao();
  location.reload();
}

function sessaoExpirou(msg) {
  limparSessao();
  mostrarTela('entrar');
  mostrarAvisoEntrar(msg || 'Sua sessão expirou. Entre de novo.');
}

function mostrarTela(qual) {
  $('#entrar').hidden = qual !== 'entrar';
  $('#painel').hidden = qual !== 'painel';
  $('#sair').hidden = qual !== 'painel';
  $('#quem').textContent = qual === 'painel' ? est.email : '';
}

// ---------- painel ----------

async function abrirPainel() {
  est.nome = nomeNavegador();
  await carregarHist();
  mostrarTela('painel');
  desenharLista();
  est.ligado = true;
  lacoCaixa();
  lacoPresenca();
  lacoLista();
}

async function listar() {
  const r = await api('GET', '/v1/rede');
  const eu = idAparelho(), saida = [];
  for (const a of r.aparelhos || []) {
    const item = { id: a.id, nome: a.nome || 'Aparelho', visto: a.visto || 0, online: !!a.online, este: a.id === eu, app: '', gotas: [], temBlob: !!a.blob, trancado: false };
    if (a.blob) {
      try {
        const p = await C.decifrarJson(est.chaves, a.blob);
        item.app = String(p.app || '');
        item.nome = String(p.nome_aparelho || item.nome).slice(0, 60);
        item.gotas = (p.gotas || []).filter(g => g && typeof g === 'object' && g.id).slice(0, 40)
          .map(g => ({ id: String(g.id), nome: String(g.nome || g.id).slice(0, 80), cor: String(g.cor || ''), descricao: String(g.descricao || '').slice(0, 200) }));
      } catch { item.trancado = true; }
    }
    saida.push(item);
  }
  est.aparelhos = saida;
}

function desenharLista() {
  const box = $('#aparelhos');
  box.replaceChildren();
  const visiveis = est.aparelhos.filter(a => !a.este && a.app !== 'web' && !/^web-/.test(a.id));
  if (!visiveis.length) {
    box.append(el('p', { class: 'fraco pequeno' }, 'Nenhum aparelho com a rede de gotas ligada ainda. No app da Gota, entre na Conta Gota com a mesma conta e frase.'));
    return;
  }
  for (const a of visiveis) {
    const card = el('div', { class: 'aparelho' },
      el('div', { class: 'nome' }, el('span', { class: 'ponto' + (a.online ? ' on' : '') }), a.nome),
      el('div', { class: 'visto' }, a.online ? 'ligado agora' : haQuanto(a.visto)));
    if (a.trancado) card.append(el('div', { class: 'fraco pequeno' }, '🔒 Este aparelho usa outra frase de segurança.'));
    else if (!a.gotas.length) card.append(el('div', { class: 'fraco pequeno' }, a.temBlob ? 'Sem gotas.' : 'A rede de gotas não está ligada nele.'));
    for (const g of a.gotas) {
      const ativa = est.atual && est.atual.ap === a.id && est.atual.gota === g.id;
      const cor = /^#[0-9a-fA-F]{6}$/.test(g.cor) ? g.cor : '#4f46e5';
      const b = el('button', { class: 'gota' + (ativa ? ' ativa' : ''), onclick: () => abrirChat(a.id, g.id) },
        el('span', { class: 'bolinha', style: `background:${cor}` }, '💧'),
        el('span', {}, g.nome, g.descricao ? el('small', {}, g.descricao) : null));
      card.append(b);
    }
    box.append(card);
  }
}

function achar(apId, gotaId) {
  const a = est.aparelhos.find(x => x.id === apId);
  return { a, g: a && a.gotas.find(x => x.id === gotaId) };
}

function abrirChat(apId, gotaId) {
  est.atual = { ap: apId, gota: gotaId };
  document.body.classList.add('vendo-chat');
  $('#voltar').hidden = false;
  $('#vazio').hidden = true;
  $('#conversa').hidden = false;
  desenharLista();
  desenharChat();
  $('#texto').focus();
}

function fecharChat() {
  document.body.classList.remove('vendo-chat');
  $('#voltar').hidden = true;
}

function desenharChat() {
  if (!est.atual) return;
  const { a, g } = achar(est.atual.ap, est.atual.gota);
  $('#nome-chat').textContent = `💧 ${g ? g.nome : est.atual.gota} · ${a ? a.nome : 'aparelho'}`;
  $('#estado-chat').textContent = !a ? 'Aparelho fora da conta.' : a.online ? 'Ligado: responde em instantes.'
    : `Desligado (${haQuanto(a.visto)}). O pedido fica guardado até 7 dias e é feito quando ele ligar.`;
  const box = $('#mensagens');
  box.replaceChildren();
  const chave = est.atual.ap + '/' + est.atual.gota;
  const minhas = est.hist.filter(m => m.k === chave);
  if (!minhas.length) box.append(el('p', { class: 'fraco pequeno centro' }, 'A gota recebe o pedido no aparelho dela e responde aqui. Ações como enviar, pagar ou apagar ela não faz daqui: pede o seu "sim" no próprio aparelho.'));
  for (const m of minhas) {
    box.append(el('div', { class: 'msg ' + (m.de === 'eu' ? 'eu' : 'dela') + (m.erro ? ' erro' : '') }, textoRico(m.texto), el('span', { class: 'hora' }, hora(m.hora))));
    if (m.de === 'eu' && m.estado !== 'respondido') {
      box.append(el('div', { class: 'estado espera' }, m.estado === 'falhou' ? '⚠️ não foi enviado' : a && a.online ? '⏳ esperando a resposta…' : '⏳ guardado: será feito quando o aparelho ligar'));
    }
  }
  box.scrollTop = box.scrollHeight;
}

async function enviar(ev) {
  ev.preventDefault();
  const caixa = $('#texto'), texto = caixa.value.trim();
  if (!texto || !est.atual) return;
  const m = { tipo: 'pedido', id: hex(16), de_aparelho: idAparelho(), de_nome: est.nome, para_aparelho: est.atual.ap,
              hora: Date.now() / 1000, de_gota: 'web', de_gota_nome: 'Navegador', para_gota: est.atual.gota, texto };
  const item = { k: est.atual.ap + '/' + est.atual.gota, de: 'eu', id: m.id, texto, hora: m.hora, estado: 'enviando' };
  est.hist.push(item);
  caixa.value = ''; ajustarAltura();
  desenharChat();
  try {
    await api('POST', '/v1/rede/msg', { para: m.para_aparelho, blob: await C.cifrar(est.chaves, m) });
    item.estado = 'enviado';
  } catch (e) {
    if (e instanceof SessaoExpirou) return sessaoExpirou(e.message);
    item.estado = 'falhou';
    est.hist.push({ k: item.k, de: 'gota', erro: true, texto: 'Não consegui enviar: ' + e.message, hora: Date.now() / 1000 });
  }
  gravarHist();
  desenharChat();
}

// ---------- laços ----------

async function tratar(env) {
  const m = await C.decifrarJson(est.chaves, env.blob || '');
  if (m.para_aparelho && m.para_aparelho !== idAparelho()) throw new Error('mensagem para outro aparelho');
  if (m.de_aparelho !== env.de) throw new Error('remetente não confere');
  if (m.tipo === 'resposta' || m.tipo === 'erro') {
    const pedido = est.hist.find(x => x.id === m.ref);
    if (pedido) pedido.estado = 'respondido';
    if (est.hist.some(x => x.resp_id === m.id)) return;
    est.hist.push({ k: pedido ? pedido.k : `${m.de_aparelho}/${m.de_gota || ''}`, de: 'gota', resp_id: m.id, erro: m.tipo === 'erro',
                    texto: String(m.texto || '(sem resposta)'), hora: Number(m.hora) || Date.now() / 1000 });
    gravarHist();
    if (document.hidden && 'Notification' in window && Notification.permission === 'granted') {
      new Notification('💧 Gota respondeu', { body: String(m.texto || '').slice(0, 140) });
    }
  } else if (m.tipo === 'pedido') {
    // alguém pediu algo ao navegador: ele não executa pedidos
    const r = { tipo: 'erro', id: hex(16), de_aparelho: idAparelho(), de_nome: est.nome, para_aparelho: m.de_aparelho, hora: Date.now() / 1000,
                ref: m.id, de_gota: m.para_gota || '', para_gota: m.de_gota || '', texto: 'O navegador não executa pedidos; peça para uma gota de um aparelho.' };
    await api('POST', '/v1/rede/msg', { para: m.de_aparelho, blob: await C.cifrar(est.chaves, r) }).catch(() => {});
  }
}

async function lacoCaixa() {
  let espera = 0;
  while (est.ligado) {
    try {
      const r = await api('GET', '/v1/rede/caixa?espera=25');
      espera = 0;
      const ok = [];
      for (const env of r.mensagens || []) {
        ok.push(env.id);
        try { await tratar(env); } catch (e) { console.warn('mensagem descartada:', e.message); }
      }
      if (ok.length) { await api('POST', '/v1/rede/ok', { ids: ok }); desenharChat(); }
    } catch (e) {
      if (e instanceof SessaoExpirou) return sessaoExpirou(e.message);
      espera = Math.min(60000, (espera || 2000) * 2);
      await esperar(espera);
    }
  }
}

async function lacoPresenca() {
  while (est.ligado) {
    try {
      const blob = await C.cifrar(est.chaves, { nome_aparelho: est.nome, app: 'web', gotas: [] });
      await api('PUT', '/v1/rede/presenca', { blob });
    } catch (e) { if (e instanceof SessaoExpirou) return; }
    await esperar(PRESENCA_MS);
  }
}

async function lacoLista() {
  while (est.ligado) {
    await esperar(LISTA_MS);
    if (!est.ligado) return;
    await atualizarLista(false);
  }
}

async function atualizarLista(mostrarErro = true) {
  try { await listar(); desenharLista(); desenharChat(); }
  catch (e) {
    if (e instanceof SessaoExpirou) return sessaoExpirou(e.message);
    if (mostrarErro) alert(e.message);
  }
}

function ajustarAltura() {
  const t = $('#texto');
  t.style.height = 'auto';
  t.style.height = Math.min(t.scrollHeight + 2, 180) + 'px';
}

// ---------- início ----------

async function iniciar() {
  $('#form-entrar').addEventListener('submit', entrar);
  $('#form-msg').addEventListener('submit', enviar);
  $('#sair').addEventListener('click', sair);
  $('#voltar').addEventListener('click', fecharChat);
  $('#atualizar').addEventListener('click', () => atualizarLista(true));
  $('#texto').addEventListener('input', ajustarAltura);
  $('#texto').addEventListener('keydown', e => { if (e.key === 'Enter' && !e.shiftKey && !e.isComposing) { e.preventDefault(); $('#form-msg').requestSubmit(); } });
  if ('Notification' in window && Notification.permission === 'default') {
    $('#form-msg').addEventListener('submit', () => Notification.requestPermission().catch(() => {}), { once: true });
  }
  // sessão desta aba: só falta a frase (ela nunca é guardada)
  const s = JSON.parse(sessionStorage.getItem('gota-web') || 'null');
  if (s && s.token) {
    $('#email').value = s.email || '';
  }
  mostrarTela('entrar');
}

iniciar();

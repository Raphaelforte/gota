// Gota na web: um cliente da Conta Gota (não hospeda gotas). Conversa por completo com as gotas de todos os servidores
// da conta (rede v2: histórico, enviar com anexos, trabalho ao vivo, aprovações, parar) e, com aparelhos antigos (v1),
// manda pedidos como antes. Tudo o que vai para o servidor sai trancado com a frase (cripto.js); a frase fica só na
// memória desta aba.
import * as C from './cripto.js';
import { textoRico, configurarRico, el } from './rico.js';
import { Gota as Desenho, PARADO, PENSANDO, PRECISA, cores, hex as hexCor, icone } from './gota-desenho.js';
import { TELAS, ctxTelas, telaAtiva, cartaoPedido, plural } from './telas.js';
import { criarAcoesMsg } from './acoes-msg.js';

const API = location.pathname.replace(/\/web(\/.*)?$/, '') || '/conta';   // /conta/web/ → /conta; getgota.com.br/web/ → /conta
const $ = s => document.querySelector(s);
const PRESENCA_MS = 60000, LISTA_MS = 30000, HIST_MAX = 400, ASSINAR_MS = 55000, ANEXO_MAX = 5 * 1024 * 1024;

const est = { token: '', conta: '', email: '', chaves: null, aparelhos: [], atual: null, hist: [], ligado: false, nome: '',
  gotasV2: {}, conversa: {}, mais: {}, trabalho: {}, aprov: {}, cofrePed: {}, anexos: [], filtro: 'todos', olhando: {} };
const pend = new Map();   // id do pedido v2 -> {ok, erro, fim}

// ---------- utilidades ----------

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
  return 'visto há ' + plural(Math.round(d / 86400), 'dia', 'dias');
}

function hora(seg) { return new Date(seg * 1000).toLocaleString('pt-BR', { day: '2-digit', month: '2-digit', hour: '2-digit', minute: '2-digit' }); }
const esperar = ms => new Promise(r => setTimeout(r, ms));
function carregando(texto) { $('#carregando').hidden = !texto; $('#carregando-texto').textContent = texto || ''; }
let avisoT;
function frase(t) {   // 1ª letra maiúscula e ponto final (só se começar/terminar com letra ou número)
  t = String(t ?? '').trim();
  if (/^\p{Ll}/u.test(t)) t = t[0].toLocaleUpperCase('pt-BR') + t.slice(1);
  if (/[\p{L}\p{N}]$/u.test(t)) t += '.';
  return t;
}
function aviso(t) { const a = $('#avisinho'); a.textContent = frase(t); a.hidden = false; clearTimeout(avisoT); avisoT = setTimeout(() => { a.hidden = true; }, 4000); }
configurarRico({ aviso });

const PLATAFORMA = { android: 'celular', linux: 'computador', windows: 'computador', mac: 'computador', vps: 'nuvem' };   // ícones de traço

// ---------- servidor da conta ----------

class SessaoExpirou extends Error {}

async function api(metodo, rota, corpo, semSessao = false, texto = false) {
  const h = { 'Accept': 'application/json' };
  if (corpo !== undefined) h['Content-Type'] = texto ? 'text/plain' : 'application/json';
  if (!semSessao) h['Authorization'] = 'Bearer ' + est.token;
  let r;
  try { r = await fetch(API + rota, { method: metodo, headers: h, body: corpo !== undefined ? (texto ? corpo : JSON.stringify(corpo)) : undefined, cache: 'no-store' }); }
  catch { throw new Error('Sem conexão com a Conta Gota. Confira a internet.'); }
  if (r.ok && (r.headers.get('Content-Type') || '').startsWith('text/plain')) return r.text();
  let j = {};
  try { j = await r.json(); } catch {}
  if (r.status === 401 && !semSessao) throw new SessaoExpirou(j.erro || 'Entre de novo.');
  if (!r.ok) { const e = String(j.erro || `Erro ${r.status}`); throw new Error(e.charAt(0).toUpperCase() + e.slice(1)); }
  return j;
}

function base(tipo, para) {
  return { tipo, id: hex(16), de_aparelho: idAparelho(), de_nome: est.nome, para_aparelho: para, hora: Date.now() / 1000 };
}

async function mandar(para, m) { await api('POST', '/v1/rede/msg', { para, blob: await C.cifrar(est.chaves, m) }); }

/** Operação num servidor v2; espera a resposta (que chega pela caixa). */
async function rpc(sid, op, args = {}, tempo = 40000) {
  const m = Object.assign(base('v2.pedir', sid), { op, args });
  const p = new Promise((ok, erro) => pend.set(m.id, { ok, erro, fim: Date.now() + tempo }));
  try { await mandar(sid, m); } catch (e) { pend.delete(m.id); throw e; }
  return p;
}
setInterval(() => { for (const [id, x] of pend) if (Date.now() > x.fim) { pend.delete(id); x.erro(new Error('O servidor não respondeu a tempo (pode estar desligado ou sem internet).')); } }, 2000);

// ---------- histórico dos aparelhos antigos (v1: fica neste navegador, trancado com a frase) ----------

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

// Entrar, Criar conta e Esqueci a senha. Sem e-mail de recuperação: quem sabe a frase de segurança prova isso com um
// verificador derivado dela (o mesmo do app: PBKDF2 → sha256); a Conta Gota guarda só um hash, nunca a frase.
async function verificadorFrase(email, frase) {
  const s = crypto.subtle, cod = new TextEncoder();
  const base = await s.importKey('raw', cod.encode(frase), 'PBKDF2', false, ['deriveBits']);
  const k = await s.deriveBits({ name: 'PBKDF2', hash: 'SHA-256', salt: cod.encode('gota-recuperar:' + email.trim().toLowerCase()), iterations: 200000 }, base, 256);
  return [...new Uint8Array(await s.digest('SHA-256', k))].map(b => b.toString(16).padStart(2, '0')).join('');
}

const MODOS_ENTRAR = {
  entrar: { titulo: 'Entrar na Conta Gota', botao: 'Entrar', senha: 'Senha da conta' },
  criar: { titulo: 'Criar conta na Gota', botao: 'Criar conta', senha: 'Senha da conta (pelo menos 8 caracteres)' },
  recuperar: { titulo: 'Esqueci a senha', botao: 'Criar senha nova', senha: 'Senha nova (pelo menos 8 caracteres)' },
};
const DICA_ENTRAR = {
  entrar: 'Use a mesma conta e a mesma frase de segurança do app da Gota.',
  criar: 'São duas senhas: a senha da conta (para entrar) e a frase de segurança, que tranca tudo antes de sair do aparelho. Anote a frase em lugar seguro: sem ela não dá para abrir o que está na nuvem, nem pela Gota.',
  recuperar: 'Com a sua frase de segurança dá para criar uma senha nova. Os outros aparelhos vão pedir para entrar de novo. Esqueceu a frase também? Veja-a num aparelho que ainda está na conta (no celular: Conta Gota › Ver minha frase).',
};

/** Monta as três formas da tela de entrar em cima do formulário do index.html (Entrar | Criar conta, e Esqueci a senha). */
function montarEntrar() {
  const form = $('#form-entrar'), cartao = form.parentElement;
  const campo = (id, rotulo, tipo = 'password') => { const i = el('input', { id, type: tipo, autocomplete: 'off' }); const l = el('label', { hidden: true }, rotulo, i); return l; };
  const lFrase2 = campo('frase2', 'Repita a frase de segurança'), lSenha2 = campo('senha2', 'Repita a senha nova');
  $('#frase').closest('label').after(lFrase2);
  $('#senha').closest('label').after(lSenha2);
  const seg = el('div', { class: 'seg-entrar', role: 'tablist', style: 'display:flex;gap:6px;margin:4px 0 6px' },
    ...[['entrar', 'Entrar'], ['criar', 'Criar conta']].map(([m, n]) => el('button', { type: 'button', role: 'tab', class: 'secundario', 'data-modo': m, onclick: () => modoEntrar(m) }, n)));
  form.before(seg);
  const esqueci = el('p', { class: 'pequeno', id: 'esqueci' }, el('button', { type: 'button', class: 'link', onclick: () => modoEntrar(est.modoEntrar === 'recuperar' ? 'entrar' : 'recuperar') }, 'Esqueci a senha'));
  $('#aviso-entrar').after(esqueci);
  const info = [...cartao.querySelectorAll('p.fraco.pequeno')].pop();
  if (info) info.id = 'dica-entrar';
  modoEntrar('entrar');
}

function modoEntrar(m) {
  est.modoEntrar = m;
  const x = MODOS_ENTRAR[m];
  $('#entrar h1').textContent = x.titulo;
  $('#botao-entrar').textContent = x.botao;
  const senha = $('#senha'); senha.closest('label').firstChild.textContent = x.senha;
  senha.autocomplete = m === 'entrar' ? 'current-password' : 'new-password';
  $('#frase2').closest('label').hidden = m !== 'criar';
  $('#senha2').closest('label').hidden = m !== 'recuperar';
  for (const b of document.querySelectorAll('.seg-entrar button')) {
    const on = b.dataset.modo === m || (m === 'recuperar' && b.dataset.modo === 'entrar');
    b.setAttribute('aria-selected', String(on)); b.style.borderColor = on ? 'rgba(255,255,255,.5)' : ''; b.style.opacity = on ? '1' : '.7';
  }
  $('#esqueci button').textContent = m === 'recuperar' ? '‹ Voltar para Entrar' : 'Esqueci a senha';
  $('#esqueci').hidden = m === 'criar';
  const d = $('#dica-entrar'); if (d) d.textContent = DICA_ENTRAR[m];
  $('#aviso-entrar').hidden = true;
}

async function entrar(ev) {
  ev.preventDefault();
  const modo = est.modoEntrar || 'entrar';
  const email = $('#email').value.trim(), senha = $('#senha').value, frase = $('#frase').value;
  $('#aviso-entrar').hidden = true;
  if (!email || !senha || !frase) { mostrarAvisoEntrar(!email ? 'Digite o e-mail da sua Conta Gota.' : !senha ? (modo === 'recuperar' ? 'Digite a senha nova.' : 'Digite a senha da Conta Gota.') : 'Digite a sua frase de segurança (a mesma do app).'); (!email ? $('#email') : !senha ? $('#senha') : $('#frase')).focus(); return; }
  if (!/^[^@\s]+@[^@\s]+\.[^@\s]+$/.test(email)) { mostrarAvisoEntrar('Confira o e-mail: ele precisa ser completo, como nome@gmail.com.'); $('#email').focus(); return; }
  if (frase.length < 8) { mostrarAvisoEntrar('A frase de segurança tem pelo menos 8 caracteres.'); return; }
  if (modo !== 'entrar' && senha.length < 8) { mostrarAvisoEntrar('A senha precisa de pelo menos 8 caracteres.'); return; }
  if (modo === 'criar' && frase !== $('#frase2').value) { mostrarAvisoEntrar('As duas frases de segurança não são iguais.'); return; }
  if (modo === 'criar' && frase === senha) { mostrarAvisoEntrar('Use uma frase de segurança diferente da senha da conta.'); return; }
  if (modo === 'recuperar' && senha !== $('#senha2').value) { mostrarAvisoEntrar('As duas senhas novas não são iguais.'); return; }
  $('#botao-entrar').disabled = true;
  carregando(modo === 'criar' ? 'Criando a conta…' : modo === 'recuperar' ? 'Conferindo a frase…' : 'Entrando…');
  try {
    const ap = { aparelho: idAparelho(), nome_aparelho: nomeNavegador() };
    const r = modo === 'recuperar'
      ? await api('POST', '/v1/recuperar', { email, verificador: await verificadorFrase(email, frase), nova: senha, ...ap }, true)
      : await api('POST', modo === 'criar' ? '/v1/criar' : '/v1/entrar', { email, senha, ...ap }, true);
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
    // liga o "Esqueci a senha" desta conta, só com a frase já conferida (conta nova, ou um aparelho abriu com ela)
    if (modo === 'criar' || comGotas.some(a => !a.trancado))
      verificadorFrase(email, frase).then(v => api('POST', '/v1/recuperacao', { verificador: v })).catch(() => {});
    sessionStorage.setItem('gota-web', JSON.stringify({ token: est.token, conta: est.conta, email: est.email }));
    $('#senha').value = ''; $('#frase').value = ''; $('#frase2').value = ''; $('#senha2').value = '';
    if (modo !== 'entrar') { aviso(modo === 'criar' ? 'Conta criada. Agora entre com ela no app da Gota e nos seus computadores.' : 'Senha nova criada.'); modoEntrar('entrar'); }
    await abrirPainel();
  } catch (e) {
    mostrarAvisoEntrar(/[.!?)]$/.test(e.message) ? e.message : e.message + '.');
  } finally {
    $('#botao-entrar').disabled = false;
    carregando('');
  }
}

function mostrarAvisoEntrar(t) { const a = $('#aviso-entrar'); a.textContent = t; a.hidden = false; }
function limparSessao() { est.ligado = false; est.token = ''; est.chaves = null; est.atual = null; est.hist = []; sessionStorage.removeItem('gota-web'); }

async function sair() {
  if (!confirm('Sair e tirar este navegador da sua Conta Gota? As conversas guardadas aqui são apagadas.')) return;
  try { await api('POST', '/v1/aparelho/remover', { id: idAparelho() }); } catch {}
  localStorage.removeItem(chaveHist());
  limparSessao();
  location.reload();
}

function sessaoExpirou(msg) { limparSessao(); mostrarTela('entrar'); mostrarAvisoEntrar(msg || 'Sua sessão expirou. Entre de novo.'); }

function mostrarTela(qual) {
  $('#entrar').hidden = qual !== 'entrar';
  $('#painel').hidden = qual !== 'painel';
  $('#sair').hidden = qual !== 'painel';
  $('#abrir-config').hidden = qual !== 'painel';
  if (qual !== 'painel') $('#config').hidden = true;
  $('#quem').textContent = qual === 'painel' ? est.email : '';
}

// ---------- servidores e gotas ----------

async function abrirPainel() {
  est.nome = prefs.nome || nomeNavegador();
  await carregarHist();
  mostrarTela('painel');
  desenharLista(); desenharTelasNav();
  est.ligado = true;
  lacoCaixa(); lacoPresenca(); lacoLista(); lacoAssinar();
  atualizarGotasV2();
}

async function listar() {
  const r = await api('GET', '/v1/rede');
  const eu = idAparelho(), saida = [];
  for (const a of r.aparelhos || []) {
    const item = { id: a.id, nome: a.nome || 'Aparelho', visto: a.visto || 0, online: !!a.online, este: a.id === eu, app: '', gotas: [], temBlob: !!a.blob, trancado: false, v: 1, servidor: null };
    if (a.blob) {
      try {
        const p = await C.decifrarJson(est.chaves, a.blob);
        item.app = String(p.app || '');
        item.nome = String(p.nome_aparelho || item.nome).slice(0, 60);
        item.v = Number(p.v) || 1;
        item.servidor = p.servidor && typeof p.servidor === 'object' ? p.servidor : null;
        item.gotas = (p.gotas || []).filter(g => g && typeof g === 'object' && g.id).slice(0, 40)
          .map(g => ({ id: String(g.id), nome: String(g.nome || g.id).slice(0, 80), cor: String(g.cor || ''), descricao: String(g.descricao || '').slice(0, 200),
                       papel: String(g.papel || '').slice(0, 40), roupa: String(g.roupa || ''), forma: String(g.forma || '') }));
      } catch { item.trancado = true; }
    }
    saida.push(item);
  }
  est.aparelhos = saida;
}

const servidores = () => est.aparelhos.filter(a => !a.este && a.app !== 'web' && !/^web-/.test(a.id));
const ehV2 = a => a && a.v >= 2;

/** Pergunta aos servidores v2 ligados o estado das gotas (não lidas, ocupada, última mensagem). */
async function atualizarGotasV2() {
  await Promise.all(servidores().filter(a => ehV2(a) && a.online).map(async a => {
    try { const r = await rpc(a.id, 'gotas', {}, 20000); est.gotasV2[a.id] = r.gotas || []; } catch {}
  }));
  desenharLista();
}

function infoGota(a, g) { return (est.gotasV2[a.id] || []).find(x => x.id === g.id) || {}; }

function avatar(cor, tam, roupa) {
  const cv = el('canvas', { class: 'av', style: `width:${tam}px;height:${tam}px` });
  try { cv._g = new Desenho(cv, { cor: cores(cor) ? cor : 'azul', roupa, mini: true }); } catch {}
  return cv;
}

function desenharLista() {
  const box = $('#aparelhos');
  for (const c of box.querySelectorAll('canvas')) c._g && c._g.parar();
  box.replaceChildren();
  const lista = servidores();
  if (!lista.length) {
    box.append(el('p', { class: 'fraco pequeno' }, 'Nenhum servidor com a rede de gotas ligada ainda. No app da Gota, entre na Conta Gota com a mesma conta e frase.'));
    return;
  }
  for (const a of lista) {
    const ic = PLATAFORMA[(a.servidor || {}).plataforma] || (a.app === 'computador' ? 'computador' : 'celular');
    const card = el('div', { class: 'aparelho' },
      el('div', { class: 'nome' }, el('span', { class: 'ponto' + (a.online ? ' on' : '') }), icone(ic, 14), ' ' + a.nome),
      el('div', { class: 'visto' }, (a.online ? 'ligado agora' : haQuanto(a.visto)) + (ehV2(a) || !a.temBlob ? '' : ' · versão antiga (só pedidos)')));
    if (a.trancado) card.append(el('div', { class: 'fraco pequeno' }, 'Este aparelho usa outra frase de segurança.'));
    else if (!a.gotas.length) card.append(el('div', { class: 'fraco pequeno' }, a.temBlob ? 'Sem gotas.' : 'Entrou na conta, mas ainda não ligou a rede de gotas (um login sem gotas, ou a Gota de lá está fechada).'));
    for (const g of a.gotas) {
      const inf = infoGota(a, g);
      const nl = inf.nao_lidas || 0;
      if (est.filtro === 'nao-lidas' && !nl) continue;
      const ativa = est.atual && est.atual.ap === a.id && est.atual.gota === g.id;
      const prev = inf.ultima ? (inf.ultima.de === 'eu' ? 'Você: ' : '') + inf.ultima.texto : (g.descricao || '');
      card.append(el('button', { class: 'gota' + (ativa ? ' ativa' : ''), onclick: () => abrirChat(a.id, g.id) },
        el('span', { class: 'av-caixa' }, avatar(g.cor, 34, g.roupa), nl ? el('b', { class: 'selo' }, nl > 99 ? '99+' : String(nl)) : null,
          inf.ocupada || est.trabalho[a.id + '/' + g.id] ? el('i', { class: 'ocupada' }) : null),
        el('span', { class: 'gtxt' }, el('span', { class: 'gnome' }, g.nome, g.papel ? el('em', { class: 'papel' }, g.papel) : null),
          prev ? el('small', {}, prev) : null)));
    }
    box.append(card);
  }
}

function achar(apId, gotaId) {
  const a = est.aparelhos.find(x => x.id === apId);
  return { a, g: a && a.gotas.find(x => x.id === gotaId) };
}

const chaveConv = () => est.atual ? est.atual.ap + '/' + est.atual.gota : '';

async function abrirChat(apId, gotaId) {
  if (est.vista) fecharVista();
  est.atual = { ap: apId, gota: gotaId };
  document.body.classList.add('vendo-chat');
  $('#voltar').hidden = false; $('#vazio').hidden = true; $('#conversa').hidden = false;
  est.anexos = []; desenharAnexos();
  desenharLista(); desenharChat();
  $('#texto').focus();
  const { a } = achar(apId, gotaId);
  if (ehV2(a)) {
    est.olhando[apId] = Date.now();
    rpc(apId, 'assinar', { ttl: 150 }).then(r => {
      for (const ev of r.aprovacoes || []) est.aprov[apId + ':' + ev.id] = Object.assign({ servidor: apId }, ev);
      if (r.gotas) est.gotasV2[apId] = r.gotas;
      desenharAprovacoes(); desenharLista();
    }).catch(() => {});
    if (!est.conversa[chaveConv()]) await carregarMais(true);
    rpc(apId, 'lida', { gota: gotaId }).catch(() => {});
    const inf = infoGota(a, { id: gotaId }); inf.nao_lidas = 0;
  }
}

// ---------- telas novas (as mesmas da janela do computador, em telas.js) pela rede v2 ----------

const NOMES_TELAS = [['topicos', 'Tópicos'], ['fluxos', 'Fluxos'], ['uso', 'Uso'], ['biblioteca', 'Biblioteca'], ['email', 'E-mail'], ['crm', 'CRM'], ['loja', 'Loja'], ['cofre', 'Cofre']];   // o ícone de traço tem o mesmo nome do id

function desenharTelasNav() {
  $('#telas-nav').replaceChildren(...NOMES_TELAS.map(([id, nome]) => el('button', { class: 'tela-bt' + (est.vista === id ? ' ativo' : ''), onclick: () => mostrarVista(id) }, icone(id, 14), ' ' + nome)));
}

function fecharVista() { est.vista = ''; $('#vista-outra').hidden = true; $('#vazio').hidden = !!est.atual; $('#conversa').hidden = !est.atual; desenharTelasNav(); }

function mostrarVista(v) {
  est.vista = v;
  document.body.classList.add('vendo-chat'); $('#voltar').hidden = false;
  $('#vazio').hidden = true; $('#conversa').hidden = true; $('#vista-outra').hidden = false;
  desenharTelasNav();
  $('#vista-titulo').textContent = (NOMES_TELAS.find(x => x[0] === v) || ['', v])[1];
  $('#vista-acoes').replaceChildren();
  const box = $('#vista-conteudo');
  box.replaceChildren(el('p', { class: 'fraco' }, 'Carregando…'));
  if (!servidores().some(ehV2)) { box.replaceChildren(el('p', { class: 'fraco' }, 'Estas telas precisam de um servidor com a Gota atualizada (cérebro 27 ou mais novo) ligado.')); return; }
  Promise.resolve(TELAS[v](ctxWeb)).then(nos => { if (est.vista === v) box.replaceChildren(...[].concat(nos || [])); })
    .catch(e => { if (e instanceof SessaoExpirou) return sessaoExpirou(); box.replaceChildren(el('p', { class: 'aviso' }, e.message)); });
}

const ctxWeb = ctxTelas({
  Desenho, el, icone, textoRico, aviso, hora: t => hora(t), PLAT: PLATAFORMA,
  bolinha: (cor, tam, roupa, forma) => { const cv = el('canvas', { class: 'av', style: `width:${tam}px;height:${tam}px` }); try { cv._g = new Desenho(cv, { cor: cores(cor) ? cor : 'azul', roupa, mini: true, forma }); } catch {} return cv; },
  servidores: () => servidores().filter(ehV2).map(a => ({ id: a.id, nome: a.nome, v: a.v, online: a.online, servidor: a.servidor, gotas: est.gotasV2[a.id] || a.gotas || [] })),
  servidorFiltro: () => 'todos', conversas: () => [], acoes: () => $('#vista-acoes'), recarregar: () => est.vista && mostrarVista(est.vista),
  atualizarServidores: () => atualizarLista(false),
  abrirConversa: (s, g) => abrirChat(s, g),
  enviarPara: async (s, g, texto) => { await abrirChat(s, g); return enviarTexto(texto); },
  abrir: async o => { if (o && o.url) window.open(o.url, '_blank', 'noopener'); },
  api: async (rota, corpo) => ctxWeb.apiOk(rota, corpo),
  apiOk: async (rota, corpo = {}) => {
    if (rota === '/servidores/op') return rpc(corpo.servidor, corpo.op, corpo.args || {}, 70000);
    if (rota === '/servidores/arquivo') { await baixar(corpo.servidor, corpo.caminho); return { caminho: '' }; }
    throw new Error('Não disponível na web.');
  },
});

async function carregarMais(primeira = false) {
  const k = chaveConv(), { a } = achar(est.atual.ap, est.atual.gota);
  if (!ehV2(a)) return;
  const l = est.conversa[k] || [];
  try {
    const r = await rpc(a.id, 'historico', { gota: est.atual.gota, antes: primeira || !l.length ? null : l[0].t, limite: 30 });
    const ids = new Set(l.map(m => m.id));
    est.conversa[k] = [...(r.mensagens || []).filter(m => !ids.has(m.id)), ...l];
    est.mais[k] = !!r.mais;
  } catch (e) {
    est.conversa[k] = l;
    aviso(e.message);
  }
  if (chaveConv() === k) desenharChat(primeira);
}

function fecharChat() { document.body.classList.remove('vendo-chat'); $('#voltar').hidden = true; }

const MARCA_ACAO = /\[\[gota:(\{.*?\})\]\]/gs, MARCA_OPCOES = /\[\[op[çc][õo]es:\s*(.+?)\]\]/gis;
const semMarcas = s => String(s || '').replace(MARCA_ACAO, '').replace(MARCA_OPCOES, '').replace(/\n{3,}/g, '\n\n').trim();
function acoesDe(s) { const l = []; for (const m of String(s || '').matchAll(MARCA_ACAO)) { try { const o = JSON.parse(m[1]); if (o && o.acao) l.push(o); } catch {} } return l; }
function opcoesDe(s) { const l = []; for (const m of String(s || '').matchAll(MARCA_OPCOES)) for (const o of m[1].split('|')) { const t = o.trim(); if (t && t.length <= 60 && l.length < 6 && !l.includes(t)) l.push(t); } return l; }

let avChat = null;
function desenharChat(rolarFim = true) {
  if (!est.atual) return;
  const { a, g } = achar(est.atual.ap, est.atual.gota);
  const k = chaveConv(), v2 = ehV2(a);
  const trab = est.trabalho[k];
  const cAtual = convWeb(a, g || { id: est.atual.gota });
  if (!avChat) avChat = new Desenho($('#avatar-chat'), { cor: 'azul', mini: true });
  avChat.setCor(g ? g.cor : 'azul'); avChat.setRoupa(g ? g.roupa : 'auto');
  avChat.setEstado(Object.values(est.aprov).some(x => x.servidor === est.atual.ap) ? PRECISA : trab ? PENSANDO : PARADO);
  $('#nome-chat').replaceChildren(g ? g.nome : est.atual.gota, g && g.papel ? el('em', { class: 'papel' }, g.papel) : '', el('span', { class: 'fraco' }, ' · ' + (a ? a.nome : 'aparelho')));
  $('#estado-chat').textContent = !a ? 'Aparelho fora da conta.' : trab ? trab : a.online ? (v2 ? 'Online' : 'Ligado: responde em instantes.')
    : `Desligado (${haQuanto(a.visto)}). ${v2 ? 'A mensagem fica guardada e é feita quando ele ligar.' : 'O pedido fica guardado até 7 dias e é feito quando ele ligar.'}`;
  $('#parar').hidden = !(v2 && trab);
  $('#nova').hidden = !v2;
  const box = $('#mensagens');
  const alturaAntes = box.scrollHeight - box.scrollTop;
  box.replaceChildren();
  if (v2) {
    const l = est.conversa[k];
    if (est.mais[k]) box.append(el('button', { class: 'link pequeno centro mais', onclick: () => carregarMais(false) }, 'Carregar mensagens anteriores'));
    if (!l) box.append(el('p', { class: 'fraco pequeno centro' }, 'Carregando a conversa…'));
    else if (!l.length) box.append(el('p', { class: 'fraco pequeno centro' }, `Comece a conversa: a ${g ? g.nome : 'gota'} roda no ${a.nome} e responde aqui. Ações como enviar, pagar ou apagar ela confirma com você antes.`));
    (l || []).forEach((m, i) => {
      if (m.de === 'sistema') { box.append(el('div', { class: 'sistema' }, '— ' + m.texto + ' —')); return; }
      const eu = m.de === 'eu';
      box.append(el('div', { class: 'msg ' + (eu ? 'eu' : 'dela') + (m.erro ? ' erro' : '') + (m.fixada ? ' fixada' : ''), 'data-id': m.id || '',
        oncontextmenu: ev => { if (getSelection().toString()) return; ev.preventDefault(); AM.menuMsg(ev.currentTarget, m, cAtual, l, i); } },   // botão direito / toque longo
        AM.acoesMsg(m, cAtual, l, i),
        m.titulo ? el('div', { class: 'titulo' }, m.titulo) : null,
        textoRico(eu ? m.texto : semMarcas(m.texto) || '(sem texto)'),
        (m.anexos || []).length ? el('div', { class: 'pequeno' }, icone('clipe', 12), ' ' + m.anexos.join('  ')) : null,
        el('span', { class: 'hora' }, m.fixada ? icone('fixar', 11) : null, hora(m.t) + (m.origem && m.origem.startsWith('remoto:') && eu ? ' · pelo ' + m.origem.slice(7) : ''))),
        ...[AM.reacoesMsg(m, cAtual)].filter(Boolean));
      if (!eu) {
        for (const ac of acoesDe(m.texto)) {
          if (ac.acao === 'arquivo' && ac.caminho) box.append(el('button', { class: 'acao', onclick: () => baixar(a.id, ac.caminho) }, el('b', {}, icone('baixar', 14), ' Baixar ' + ac.caminho.split('/').pop().slice(0, 40)), el('small', {}, 'arquivo no ' + a.nome)));
          else if (ac.acao === 'link' && /^https?:\/\//.test(ac.url || '')) box.append(el('a', { class: 'acao', href: ac.url, target: '_blank', rel: 'noopener noreferrer' }, el('b', {}, icone('seta', 14), ' Abrir'), el('small', {}, String(ac.url).slice(0, 60))));
          else if (ac.acao === 'copiar') box.append(el('button', { class: 'acao', onclick: () => navigator.clipboard.writeText(ac.texto || '').then(() => aviso('Copiado.')) }, el('b', {}, icone('copiar', 14), ' Copiar'), el('small', {}, String(ac.texto || '').slice(0, 60))));
          else box.append(el('div', { class: 'acao so-aparelho' }, el('b', {}, icone('celular', 14), ' Ação no aparelho'), el('small', {}, `Abra a Gota no ${a.nome} para fazer isto.`)));
        }
        const ops = i === l.length - 1 ? opcoesDe(m.texto) : [];
        if (ops.length) box.append(el('div', { class: 'opcoes' }, ...ops.map((o, j) => el('button', { class: 'opcao' + (j ? '' : ' primeira'), onclick: () => enviarTexto(o) }, o.replace(/\s+[0-9a-f]{4}$/, '')))));
      }
    });
    AM.desenharFixadas(cAtual, l || []);
    if (trab) box.append(el('div', { class: 'digitando' }, el('i'), el('i'), el('i'), el('span', {}, trab)));
  } else {
    const fx = $('#fixadas'); if (fx) fx.hidden = true;
    const minhas = est.hist.filter(m => m.k === k);
    if (!minhas.length) box.append(el('p', { class: 'fraco pequeno centro' }, 'Este aparelho tem uma versão antiga da Gota: a gota recebe o pedido e responde aqui. Atualize o app de lá para ver a conversa completa.'));
    for (const m of minhas) {
      box.append(el('div', { class: 'msg ' + (m.de === 'eu' ? 'eu' : 'dela') + (m.erro ? ' erro' : '') }, textoRico(m.texto), el('span', { class: 'hora' }, hora(m.hora))));
      if (m.de === 'eu' && m.estado !== 'respondido') box.append(el('div', { class: 'estado espera' }, m.estado === 'falhou' ? 'não foi enviado' : a && a.online ? 'esperando a resposta…' : 'guardado: será feito quando o aparelho ligar'));
    }
  }
  box.scrollTop = rolarFim ? box.scrollHeight : box.scrollHeight - alturaAntes;
  desenharAprovacoes();
  const parte = $('#parte'); if (parte && parte._k !== k) parte.hidden = true;
}

function desenharAprovacoes() {
  const box = $('#aprovacoes'); box.replaceChildren();
  for (const [chave, x] of Object.entries(est.aprov)) {
    const a = est.aparelhos.find(y => y.id === x.servidor);
    const responder = async r => {
      delete est.aprov[chave]; desenharAprovacoes();
      try { const res = await rpc(x.servidor, 'aprovar', { id: x.id, resposta: r }); if (!res.ok) aviso('Já tinha sido respondido em outro aparelho.'); }
      catch (e) { aviso(e.message); }
    };
    box.append(el('div', { class: 'aprovar' }, el('b', {}, icone(x.fluxo ? 'fluxos' : x.cofre ? 'cadeado' : 'aprovar', 15), x.fluxo ? ` Fluxo pede aprovação (${a ? a.nome : 'servidor'})` : x.cofre ? ` Cofre (${a ? a.nome : 'servidor'}): pedido de uso` : ` ${a ? a.nome : 'Servidor'} pede permissão`), el('div', {}, x.texto || ''),
      x.detalhe ? el('div', { class: 'det' + (x.fluxo ? ' previa' : '') }, x.detalhe) : null,
      el('div', { class: 'linha' }, el('button', { class: 'principal', onclick: () => responder('permitir') }, 'Permitir'),
        el('button', { class: 'perigo', onclick: () => responder('negar') }, 'Negar'))));
  }
  for (const [ch, x] of Object.entries(est.cofrePed))
    box.append(cartaoPedido(x.p, () => { delete est.cofrePed[ch]; desenharAprovacoes(); }, x.servidor));
}

async function baixar(sid, caminho) {
  carregando('Baixando o arquivo trancado…');
  try {
    const r = await rpc(sid, 'arquivo', { caminho }, 120000);
    const b = await C.decifrarBytes(est.chaves, await api('GET', '/v1/blob/' + r.blob));
    const url = URL.createObjectURL(new Blob([b]));
    const link = el('a', { href: url, download: r.nome || 'arquivo' });
    document.body.append(link); link.click(); link.remove();
    setTimeout(() => URL.revokeObjectURL(url), 60000);
  } catch (e) { aviso(e.message); } finally { carregando(''); }
}

// ---------- enviar ----------

async function enviarTexto(texto, mostrar) {
  texto = String(texto || '').trim();
  if ((!texto && !est.anexos.length) || !est.atual) return;
  const { a } = achar(est.atual.ap, est.atual.gota);
  if (ehV2(a)) {
    const anexos = est.anexos.slice(); est.anexos = []; desenharAnexos();
    const k = chaveConv();
    est.trabalho[k] = anexos.length ? 'Enviando os anexos…' : 'Enviando…'; desenharChat();
    try {
      const lista = [];
      for (const f of anexos) {
        const bytes = new Uint8Array(await f.arrayBuffer());
        const id = (await api('PUT', '/v1/blob?dias=2', await C.cifrar(est.chaves, bytes), false, true));
        lista.push({ blob: (typeof id === 'string' ? JSON.parse(id) : id).id, nome: f.name });
      }
      await rpc(a.id, 'enviar', { gota: est.atual.gota, texto, mostrar: mostrar || undefined, anexos: lista }, 60000);
      est.olhando[a.id] = Date.now();
      if (est.trabalho[k] && est.trabalho[k].startsWith('Enviando')) est.trabalho[k] = a.online ? 'Pensando…' : 'Guardado: será feito quando o servidor ligar';
    } catch (e) {
      if (e instanceof SessaoExpirou) return sessaoExpirou(e.message);
      delete est.trabalho[k];
      aviso('Não consegui enviar: ' + e.message);
    }
    desenharChat();
    return;
  }
  // aparelho antigo (v1): pedido
  const m = Object.assign(base('pedido', est.atual.ap), { de_gota: 'web', de_gota_nome: 'Navegador', para_gota: est.atual.gota, texto });
  const item = { k: chaveConv(), de: 'eu', id: m.id, texto, hora: m.hora, estado: 'enviando' };
  est.hist.push(item); desenharChat();
  try { await mandar(m.para_aparelho, m); item.estado = 'enviado'; }
  catch (e) {
    if (e instanceof SessaoExpirou) return sessaoExpirou(e.message);
    item.estado = 'falhou';
    est.hist.push({ k: item.k, de: 'gota', erro: true, texto: 'Não consegui enviar: ' + e.message, hora: Date.now() / 1000 });
  }
  gravarHist(); desenharChat();
}

async function enviar(ev) {
  ev.preventDefault();
  const caixa = $('#texto');
  const { a } = est.atual ? achar(est.atual.ap, est.atual.gota) : {};
  if (ehV2(a) && est.trabalho[chaveConv()] && !caixa.value.trim() && !est.anexos.length) return;
  const p = ehV2(a) ? AM.prepararEnvio(caixa.value) : { texto: caixa.value };
  caixa.value = ''; ajustarAltura();
  await enviarTexto(p.texto, p.mostrar);
}

function desenharAnexos() {
  const box = $('#anexos'); box.replaceChildren();
  est.anexos.forEach((f, i) => box.append(el('span', { class: 'chip' }, icone('clipe', 12), ' ' + f.name, el('button', { title: 'Tirar', onclick: () => { est.anexos.splice(i, 1); desenharAnexos(); } }, '✕'))));
}

function anexar(lista) {
  for (const f of lista) {
    if (est.anexos.length >= 6) { aviso('No máximo 6 anexos por mensagem.'); break; }
    if (f.size > ANEXO_MAX) { aviso(`${f.name}: grande demais (no navegador, até 5 MB).`); continue; }
    est.anexos.push(f);
  }
  desenharAnexos();
}

// ---------- eventos que chegam ----------

function tratarEvento(sid, e) {
  const k = sid + '/' + (e.gota || '');
  switch (e.tipo) {
    case 'conversa': {
      const l = est.conversa[k];
      if (l && e.msg && !l.some(m => m.id === e.msg.id)) l.push(e.msg);
      const inf = (est.gotasV2[sid] || []).find(x => x.id === e.gota);
      if (inf && e.msg && e.msg.de !== 'sistema') {
        inf.ultima = { de: e.msg.de, texto: String(e.msg.texto || '').slice(0, 90), t: e.msg.t };
        if (e.msg.de === 'ela') {
          if (chaveConv() === k && !document.hidden) rpc(sid, 'lida', { gota: e.gota }).catch(() => {});
          else inf.nao_lidas = (inf.nao_lidas || 0) + 1;
        }
      }
      if (e.msg && e.msg.de === 'ela') {
        delete est.trabalho[k];
        if (document.hidden || chaveConv() !== k) tocarSom();
        if (document.hidden && 'Notification' in window && Notification.permission === 'granted') new Notification(((achar(sid, e.gota).g || {}).nome || 'Gota'), { body: prefs.previa ? semMarcas(e.msg.texto).slice(0, 140) : 'Respondeu.' });
      }
      break;
    }
    case 'trabalho': if (e.gota && e.texto) est.trabalho[k] = (e.origem === 'terminal' ? 'Terminal: ' : '') + e.texto; break;
    case 'parcial': if (e.gota && e.texto) est.trabalho[k] = String(e.texto).slice(-120); break;
    case 'pronto': delete est.trabalho[k]; break;
    case 'lida': { const inf = (est.gotasV2[sid] || []).find(x => x.id === e.gota); if (inf) inf.nao_lidas = 0; break; }
    case 'msg': aplicarMsg(k, e.id, e.apagada ? null : e.msg); break;
    case 'aprovar': est.aprov[sid + ':' + e.id] = Object.assign({ servidor: sid }, e); break;
    case 'aprovado': delete est.aprov[sid + ':' + e.id]; break;
    case 'cofre_pedido': if (e.pedido) est.cofrePed[sid + ':' + e.pedido.id] = { servidor: sid, p: e.pedido }; break;
    case 'cofre_pedido_fim': delete est.cofrePed[sid + ':' + e.id]; break;
    case 'topico': if (est.vista === 'topicos') mostrarVista('topicos'); break;
    case 'fluxo': if (est.vista === 'fluxos' && !telaAtiva().editor) mostrarVista('fluxos'); break;
  }
}

async function tratar(env) {
  const m = await C.decifrarJson(est.chaves, env.blob || '');
  if (m.para_aparelho && m.para_aparelho !== idAparelho()) throw new Error('mensagem para outro aparelho');
  if (m.de_aparelho !== env.de) throw new Error('remetente não confere');
  if (m.tipo === 'v2.resposta') {
    const p = pend.get(m.ref);
    if (p) { pend.delete(m.ref); m.erro ? p.erro(new Error(m.erro)) : p.ok(m.dados || {}); }
  } else if (m.tipo === 'v2.evento') {
    for (const e of m.eventos || []) if (e && typeof e === 'object') tratarEvento(m.de_aparelho, e);
  } else if (m.tipo === 'resposta' || m.tipo === 'erro') {
    const pedido = est.hist.find(x => x.id === m.ref);
    if (pedido) pedido.estado = 'respondido';
    if (est.hist.some(x => x.resp_id === m.id)) return;
    est.hist.push({ k: pedido ? pedido.k : `${m.de_aparelho}/${m.de_gota || ''}`, de: 'gota', resp_id: m.id, erro: m.tipo === 'erro', texto: String(m.texto || '(sem resposta)'), hora: Number(m.hora) || Date.now() / 1000 });
    gravarHist();
  } else if (m.tipo === 'pedido' || m.tipo === 'v2.pedir') {
    // o navegador não hospeda gotas
    const tipo = m.tipo === 'pedido' ? 'erro' : 'v2.resposta';
    const r = Object.assign(base(tipo, m.de_aparelho), { ref: m.id, de_gota: m.para_gota || '', para_gota: m.de_gota || '', texto: 'O navegador não executa pedidos; peça para uma gota de um aparelho.', erro: 'o navegador não é um servidor' });
    await mandar(m.de_aparelho, r).catch(() => {});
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
      if (ok.length) { await api('POST', '/v1/rede/ok', { ids: ok }); desenharChat(); desenharLista(); }
    } catch (e) {
      if (e instanceof SessaoExpirou) return sessaoExpirou(e.message);
      espera = Math.min(60000, (espera || 2000) * 2);
      await esperar(espera);
    }
  }
}

async function lacoPresenca() {
  while (est.ligado) {
    try { await api('PUT', '/v1/rede/presenca', { blob: await C.cifrar(est.chaves, { nome_aparelho: est.nome, app: 'web', gotas: [], v: 2 }) }); }
    catch (e) { if (e instanceof SessaoExpirou) return; }
    await esperar(PRESENCA_MS);
  }
}

async function lacoAssinar() {
  while (est.ligado) {
    await esperar(ASSINAR_MS);
    if (document.hidden) continue;
    for (const [sid, t] of Object.entries(est.olhando)) if (Date.now() - t < 30 * 60000) rpc(sid, 'assinar', { ttl: 150 }).catch(() => {});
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
  try { await listar(); desenharLista(); desenharChat(false); atualizarGotasV2(); }
  catch (e) { if (e instanceof SessaoExpirou) return sessaoExpirou(e.message); if (mostrarErro) aviso(e.message); }
}

function ajustarAltura() { const t = $('#texto'); t.style.height = 'auto'; t.style.height = Math.min(t.scrollHeight + 2, 180) + 'px'; }

function ajudaServidor() {
  alert('Para colocar mais um servidor na conta (outro computador, uma VPS ou outro celular):\n\n'
    + '• No app da Gota: Servidores › + Adicionar servidor. Ele mostra um comando com convite (vale 15 minutos) para colar no terminal do servidor novo.\n'
    + '• Ou, no servidor novo com a Gota instalada, rode: gota servidor parear  e leia o QR com o app.');
}

// ---------- ações das mensagens e "+" do compositor (acoes-msg.js, o mesmo da janela do computador) ----------

/** A conversa no formato do acoes-msg.js: {s: servidor, g: gota, nome, v, cor, roupa, forma, servidor_nome}. */
function convWeb(a, g) {
  const inf = a && g ? infoGota(a, g) : {};
  return { s: a ? a.id : '', g: g ? g.id : '', nome: (g && g.nome) || inf.nome || 'gota', v: a ? a.v : 1, cor: (g && g.cor) || inf.cor, roupa: g && g.roupa, forma: g && g.forma, servidor_nome: a ? a.nome : '' };
}
function conversasWeb() { return servidores().filter(a => ehV2(a) && !a.trancado).flatMap(a => a.gotas.map(g => convWeb(a, g))); }

function aplicarMsg(k, id, msg) {
  const l = est.conversa[k]; if (!l) return;
  const i = l.findIndex(x => x.id === id); if (i < 0) return;
  if (msg) l[i] = Object.assign({}, l[i], { reacoes: msg.reacoes, fixada: msg.fixada });
  else l.splice(i, 1);
  if (chaveConv() === k && !est.vista) desenharChat(false);
}

async function novaConversa() {
  if (!est.atual || !confirm('Começar uma conversa nova? A gota esquece o contexto desta (a memória de longo prazo continua).')) return;
  try { await rpc(est.atual.ap, 'nova', { gota: est.atual.gota }); } catch (e) { aviso(e.message); }
}

const Reconhecedor = window.SpeechRecognition || window.webkitSpeechRecognition;
let ditado = null;
function ditar() {
  if (ditado) { ditado.stop(); return; }
  const r = new Reconhecedor();
  r.lang = 'pt-BR'; r.interimResults = true; r.continuous = true;
  const base = $('#texto').value ? $('#texto').value.replace(/\s*$/, ' ') : '';
  r.onresult = ev => { $('#texto').value = base + [...ev.results].map(x => x[0].transcript).join(''); ajustarAltura(); };
  r.onend = () => { ditado = null; };
  r.onerror = ev => { if (ev.error !== 'aborted' && ev.error !== 'no-speech') aviso('Ditado: ' + (ev.error === 'not-allowed' ? 'o microfone não foi liberado.' : ev.error)); };
  try { r.start(); ditado = r; aviso('Ditando… toque em Ditar de novo para parar.'); } catch (e) { aviso(e.message); }
}

function lerEmVozAlta(t) {
  const s = window.speechSynthesis;
  if (s.speaking) { s.cancel(); return; }
  const u = new SpeechSynthesisUtterance(String(t).replace(/[*_`#>|]/g, '').slice(0, 4000));
  u.lang = 'pt-BR'; u.rate = prefs.velocidade || 1;
  const v = prefs.voz && s.getVoices().find(x => x.voiceURI === prefs.voz); if (v) { u.voice = v; u.lang = v.lang; }
  s.speak(u);
}

const AM = criarAcoesMsg({
  el, icone, textoRico, aviso, semMarcas: s => semMarcas(s),
  bolinha: (cor, tam, roupa, forma) => { const cv = el('canvas', { class: 'av', style: `width:${tam}px;height:${tam}px` }); try { cv._g = new Desenho(cv, { cor: cores(cor) ? cor : 'azul', roupa, mini: true, forma }); } catch {} return cv; },
  est, atual: () => { if (!est.atual) return null; const { a, g } = achar(est.atual.ap, est.atual.gota); return convWeb(a, g || { id: est.atual.gota }); },
  conversas: conversasWeb, lista: k => est.conversa[k], ocupada: k => !!est.trabalho[k],
  op: (servidor, op, args) => rpc(servidor, op, args || {}, 70000),
  enviarPara: (servidor, gota, texto) => rpc(servidor, 'enviar', { gota, texto, anexos: [] }, 60000),
  enviar: (t, mostrar) => enviarTexto(t, mostrar), aplicarMsg,
  parteEm: () => $('#chat'), novaConversa, verLoja: () => mostrarVista('loja'),
  ditar: Reconhecedor ? ditar : null, lerEmVozAlta,
});

// ---------- preferências deste navegador ----------

const PREFS_PADRAO = { tamanho: 100, acento: '', baloesNeutros: false, fundoEscuro: false, som: false, previa: true, enterEnvia: true, velocidade: 1, voz: '', nome: '' };
const prefs = Object.assign({}, PREFS_PADRAO, (() => { try { return JSON.parse(localStorage.getItem('gota-web-prefs')) || {}; } catch { return {}; } })());
function salvarPref(k, v) { prefs[k] = v; localStorage.setItem('gota-web-prefs', JSON.stringify(prefs)); aplicarPrefs(); }
function aplicarPrefs() {
  const r = document.documentElement.style;
  if (prefs.acento) { r.setProperty('--acento', prefs.acento); r.setProperty('--roxo', prefs.acento); } else { r.removeProperty('--acento'); r.removeProperty('--roxo'); }
  document.body.classList.toggle('baloes-neutros', !!prefs.baloesNeutros);
  document.body.classList.toggle('fundo-escuro', !!prefs.fundoEscuro);
  document.body.style.zoom = prefs.tamanho && prefs.tamanho !== 100 ? prefs.tamanho / 100 : '';
}
let somCtx = null;
function tocarSom() {
  if (!prefs.som) return;
  try {
    somCtx = somCtx || new AudioContext();
    const o = somCtx.createOscillator(), g = somCtx.createGain();
    o.frequency.value = 880; g.gain.setValueAtTime(0.06, somCtx.currentTime); g.gain.exponentialRampToValueAtTime(0.0001, somCtx.currentTime + 0.25);
    o.connect(g).connect(somCtx.destination); o.start(); o.stop(somCtx.currentTime + 0.26);
  } catch {}
}

// ---------- configurações: a mesma página da janela do computador (navegação lateral, busca, linhas) ----------

const SECOES = [
  { grupo: '', itens: [['geral', 'Geral', 'config'], ['aparencia', 'Aparência', 'aparencia'], ['notificacoes', 'Notificações', 'sino'], ['voz', 'Voz', 'mic'], ['teclado', 'Teclado', 'teclado']] },
  { grupo: 'Conta', itens: [['conta', 'Conta Gota', 'rede']] },
  { grupo: 'Seus aparelhos', itens: [['servidores', 'Servidores', 'servidor'], ['gotas', 'Gotas', 'gotas']] },
  { grupo: '', itens: [['novidades', 'Novidades e ajuda', 'ajuda']] },
];
const NOME_SECAO = Object.fromEntries(SECOES.flatMap(g => g.itens.map(([id, n]) => [id, n])));
const BUSCA_CONFIG = { geral: 'nome deste navegador versão atualizar lista', aparencia: 'tema cor destaque tamanho zoom fonte balões fundo escuro',
  notificacoes: 'notificações avisos som prévia permissão', voz: 'voz ler em voz alta velocidade ditado microfone', teclado: 'teclado atalhos enter enviar ctrl',
  conta: 'conta gota e-mail sair frase senha navegador', servidores: 'servidor vps celular computador tablet versão antiga reiniciar adicionar ligado',
  gotas: 'gota conversa não lidas provedor', novidades: 'novidades ajuda espelho mesma conversa' };
const BUSCA_LINHAS = ['geral', 'aparencia', 'notificacoes', 'voz', 'teclado', 'conta'];
const ABAS = { geral: abaGeral, aparencia: abaAparencia, notificacoes: abaNotificacoes, voz: abaVoz, teclado: abaTeclado, conta: abaConta, servidores: abaServidores, gotas: abaGotas, novidades: abaNovidades };
const semAcento = t => String(t || '').normalize('NFD').replace(/[̀-ͯ]/g, '').toLowerCase();
let buscaCfgT = 0, buscaCfgN = 0;

function desenharNavConfig(q = '') {
  const nav = $('#abas'); nav.replaceChildren();
  const qq = semAcento(q.trim());
  for (const g of SECOES) {
    const itens = g.itens.filter(([id, n]) => !qq || semAcento(n + ' ' + BUSCA_CONFIG[id]).includes(qq));
    if (!itens.length) continue;
    if (g.grupo) nav.append(el('div', { class: 'cfg-nav-grupo' }, g.grupo));
    for (const [id, n, ic] of itens) nav.append(el('button', { class: 'aba' + (est.aba === id && !qq ? ' ativa' : ''), 'data-aba': id, onclick: () => { $('#busca-config').value = ''; desenharNavConfig(); mostrarAba(id); } }, icone(ic, 16), el('span', {}, n)));
  }
  if (!nav.children.length) nav.append(el('p', { class: 'fraco pequeno', style: 'padding:6px 10px' }, 'Nada encontrado.'));
}
function abrirConfig(aba) {
  $('#config').hidden = false; AM.fecharMenu();
  if (!ABAS[aba || est.aba]) est.aba = 'geral';
  desenharNavConfig();
  return mostrarAba(aba || est.aba);
}
function fecharConfig() { $('#config').hidden = true; $('#busca-config').value = ''; }
async function mostrarAba(aba) {
  est.aba = ABAS[aba] ? aba : 'geral';
  for (const b of document.querySelectorAll('#abas .aba')) b.classList.toggle('ativa', b.dataset.aba === est.aba);
  const box = $('#conteudo-config');
  box.replaceChildren(el('p', { class: 'fraco' }, 'Carregando…'));
  try { box.replaceChildren(el('h1', { class: 'cfg-tit' }, NOME_SECAO[est.aba]), ...(await ABAS[est.aba]()).filter(Boolean)); box.scrollTop = 0; }
  catch (e) { box.replaceChildren(el('p', { class: 'aviso' }, e.message)); }
}
async function buscarConfig(q) {
  desenharNavConfig(q);
  const qq = semAcento(q.trim());
  if (!qq) return mostrarAba(est.aba);
  const n = ++buscaCfgN, box = $('#conteudo-config');
  const out = [el('h1', { class: 'cfg-tit' }, 'Resultados')];
  for (const id of BUSCA_LINHAS) {
    let nos = [];
    try { nos = await ABAS[id](); } catch { continue; }
    if (n !== buscaCfgN) return;
    const linhas = [];
    for (const no of nos) if (no && no.querySelectorAll) for (const l of no.querySelectorAll('.opcao-linha')) if (semAcento(l.textContent).includes(qq)) linhas.push(l);
    if (linhas.length) out.push(el('h4', { class: 'cfg-sec' }, NOME_SECAO[id]), el('div', { class: 'cfg-grupo' }, ...linhas));
  }
  const secoes = Object.keys(BUSCA_CONFIG).filter(id => !BUSCA_LINHAS.includes(id) && semAcento(NOME_SECAO[id] + ' ' + BUSCA_CONFIG[id]).includes(qq));
  if (secoes.length) out.push(el('h4', { class: 'cfg-sec' }, 'Seções'), el('div', { class: 'cfg-grupo' }, ...secoes.map(id =>
    opcao(NOME_SECAO[id], 'Abrir a seção', el('button', { class: 'secundario', onclick: () => { $('#busca-config').value = ''; desenharNavConfig(); mostrarAba(id); } }, 'Abrir')))));
  if (out.length === 1) out.push(el('p', { class: 'fraco' }, `Nada sobre “${q}”.`));
  box.replaceChildren(...out);
}

function opcao(titulo, desc, controle) {
  return el('div', { class: 'opcao-linha' }, el('div', { class: 'opcao-txt' }, el('b', {}, titulo), desc ? el('small', {}, desc) : null), controle || null);
}
function alternador(ligado, aoMudar) { const i = el('input', { type: 'checkbox', class: 'alternador' }); i.checked = !!ligado; i.addEventListener('change', () => aoMudar(i.checked)); return i; }
function escolha(opcoes, valor, aoMudar) {
  const s = el('select', { class: 'sel-cfg' }, ...opcoes.map(([v, t]) => { const o = el('option', { value: v }, t); if (String(v) === String(valor)) o.selected = true; return o; }));
  s.addEventListener('change', () => aoMudar(s.value)); return s;
}
function faixa(min, max, passo, valor, fmt, aoMudar) {
  const v = el('span', { class: 'faixa-valor' }, fmt(valor));
  const i = el('input', { type: 'range', class: 'faixa-cfg', min, max, step: passo, value: valor });
  i.addEventListener('input', () => { v.textContent = fmt(Number(i.value)); });
  i.addEventListener('change', () => aoMudar(Number(i.value)));
  return el('div', { class: 'faixa-caixa' }, i, v);
}
const grupo = (titulo, ...linhas) => [titulo ? el('h4', { class: 'cfg-sec' }, titulo) : null, el('div', { class: 'cfg-grupo' }, ...linhas.filter(Boolean))];
const ACENTOS = ['#8b7cf6', '#60a5fa', '#34d399', '#fbbf24', '#f87171', '#f472b6', '#a3a3a3'];

async function abaGeral() {
  const nome = el('input', { type: 'text', value: prefs.nome || est.nome, maxlength: 60 });
  nome.addEventListener('change', () => { salvarPref('nome', nome.value.trim()); est.nome = prefs.nome || nomeNavegador(); aviso('Nome salvo: os outros aparelhos veem na próxima presença.'); });
  return grupo('',
    opcao('Nome deste navegador', 'Como ele aparece para os seus outros aparelhos.', nome),
    opcao('Lista de conversas', 'Busca agora o estado das gotas em todos os servidores.', el('button', { class: 'secundario', onclick: () => atualizarLista(true) }, 'Atualizar')),
    opcao('Gota na web', 'Um cliente da sua Conta Gota: as conversas ficam nos seus aparelhos, aqui é a mesma conversa ao vivo.', null));
}
async function abaAparencia() {
  return grupo('',
    opcao('Tamanho', 'Aumenta ou diminui tudo nesta página.', faixa(80, 130, 5, prefs.tamanho, v => v + '%', v => salvarPref('tamanho', v))),
    opcao('Cor de destaque', 'Botões, seleção e as suas mensagens.', el('div', { class: 'acentos' }, ...ACENTOS.map(c => el('button', { class: 'acento' + ((prefs.acento || ACENTOS[0]) === c ? ' sel' : ''), style: 'background:' + c, title: c,
      onclick: ev => { salvarPref('acento', c === ACENTOS[0] ? '' : c); for (const b of ev.currentTarget.parentNode.children) b.classList.toggle('sel', b === ev.currentTarget); } })))),
    opcao('Balões neutros', 'As suas mensagens em cinza, sem a cor de destaque.', alternador(prefs.baloesNeutros, v => salvarPref('baloesNeutros', v))),
    opcao('Fundo mais escuro', 'Fundo quase preto.', alternador(prefs.fundoEscuro, v => salvarPref('fundoEscuro', v))));
}
async function abaNotificacoes() {
  const perm = 'Notification' in window ? Notification.permission : 'indisponivel';
  return grupo('',
    opcao('Avisos do navegador', perm === 'granted' ? 'Ligados: quando a aba está em segundo plano, a resposta aparece como aviso.' : perm === 'denied' ? 'Bloqueados nas permissões do navegador para este site.' : 'Avisa quando uma gota responde e esta aba não está à vista.',
      perm === 'default' ? el('button', { class: 'secundario', onclick: () => Notification.requestPermission().then(() => mostrarAba('notificacoes')) }, 'Permitir') : null),
    opcao('Mostrar o texto no aviso', 'Desligado, o aviso diz só qual gota respondeu.', alternador(prefs.previa, v => salvarPref('previa', v))),
    opcao('Som', 'Um toque curto quando chega uma resposta.', alternador(prefs.som, v => { salvarPref('som', v); if (v) tocarSom(); })));
}
async function abaVoz() {
  const vozes = 'speechSynthesis' in window ? speechSynthesis.getVoices().filter(v => /^pt/i.test(v.lang)) : [];
  return grupo('',
    opcao('Velocidade da leitura', '"Ler em voz alta" no menu "…" das mensagens.', faixa(0.6, 1.8, 0.1, prefs.velocidade, v => v.toFixed(1) + 'x', v => salvarPref('velocidade', v))),
    opcao('Voz', vozes.length ? 'Vozes em português deste navegador.' : 'Este navegador não mostrou vozes em português.', vozes.length ? escolha([['', 'Padrão'], ...vozes.map(v => [v.voiceURI, v.name])], prefs.voz, v => salvarPref('voz', v)) : null),
    opcao('Ditado', Reconhecedor ? 'No "+" do compositor: Ditar. O texto vai para o campo e você revisa antes de enviar.' : 'Este navegador não tem reconhecimento de voz.', null));
}
async function abaTeclado() {
  const k = (...t) => el('span', { class: 'teclas' }, ...t.map(x => el('kbd', {}, x)));
  return [...grupo('',
    opcao('Enter envia', 'Desligado, Enter quebra a linha e Ctrl+Enter envia.', alternador(prefs.enterEnvia, v => salvarPref('enterEnvia', v)))),
    ...grupo('Atalhos',
      opcao('Abrir as configurações', '', k('Ctrl', ',')),
      opcao('Quebrar a linha', '', k('Shift', 'Enter')),
      opcao('Fechar menu ou configurações', '', k('Esc')))];
}
async function abaConta() {
  return grupo('',
    opcao('E-mail', est.email || '', null),
    opcao('Este navegador', `${est.nome} · ${idAparelho()}`, null),
    opcao('Frase de segurança', 'Fica só na memória desta aba e nunca é enviada: tudo sai trancado com ela.', null),
    opcao('Sair', 'Tira este navegador da conta e apaga o que ficou guardado aqui.', el('button', { class: 'perigo', onclick: sair }, 'Sair')));
}
async function abaServidores() {
  const lista = servidores();
  const linhas = lista.map(a => {
    const ic = { android: 'celular', linux: 'computador', windows: 'computador', mac: 'computador', vps: 'nuvem' }[(a.servidor || {}).plataforma] || (a.app === 'computador' ? 'computador' : 'celular');
    const desc = [(a.online ? 'ligado agora' : haQuanto(a.visto)), ehV2(a) ? ('Gota ' + (((a.servidor || {}).versao) || 'v2')) : 'versão antiga: só pedidos (atualize a Gota lá)',
      a.trancado ? 'outra frase de segurança' : `${a.gotas.length} gota${a.gotas.length === 1 ? '' : 's'}`].join(' · ');
    return el('div', { class: 'opcao-linha' }, el('span', { class: 'serv-ic' }, icone(ic, 16)), el('span', { class: 'ponto-status' + (a.online ? ' on' : '') }),
      el('div', { class: 'opcao-txt' }, el('b', {}, a.nome), el('small', {}, desc)),
      ehV2(a) && a.online ? el('button', { class: 'secundario', onclick: async () => {
        if (!confirm(`Reiniciar a Gota do ${a.nome}? As conversas não se perdem.`)) return;
        try { await rpc(a.id, 'reiniciar', {}); aviso('Reiniciando o ' + a.nome + '…'); } catch (e) { aviso(e.message); }
      } }, 'Reiniciar') : null);
  });
  return [...grupo('', ...(linhas.length ? linhas : [opcao('Nenhum servidor ainda', 'No app da Gota, entre na Conta Gota com a mesma conta e frase.', null)])),
    ...grupo('', opcao('Adicionar servidor', 'Outro computador, uma VPS ou outro celular.', el('button', { class: 'secundario', onclick: ajudaServidor }, 'Como adicionar')))];
}
async function abaGotas() {
  const out = [];
  for (const a of servidores().filter(x => !x.trancado && x.gotas.length)) {
    out.push(...grupo(a.nome, ...a.gotas.map(g => {
      const inf = infoGota(a, g);
      const cv = el('canvas', { class: 'av' }); try { cv._g = new Desenho(cv, { cor: cores(g.cor) ? g.cor : 'azul', roupa: g.roupa, mini: true, forma: g.forma }); } catch {}
      return el('div', { class: 'opcao-linha' }, cv, el('div', { class: 'opcao-txt' }, el('b', {}, g.nome),
        el('small', {}, [inf.provedor || '', inf.nao_lidas ? `${inf.nao_lidas} não lida${inf.nao_lidas > 1 ? 's' : ''}` : '', ehV2(a) ? 'conversa completa' : 'só pedidos'].filter(Boolean).join(' · '))),
        el('button', { class: 'secundario', onclick: () => { fecharConfig(); abrirChat(a.id, g.id); } }, 'Abrir'));
    })));
  }
  return out.length ? out : [el('p', { class: 'fraco' }, 'Nenhuma gota à vista: ligue a rede de gotas nos seus aparelhos.')];
}
async function abaNovidades() {
  return grupo('',
    opcao('Mesma conversa em todo lugar', 'Uma gota de outro aparelho não é uma cópia: o histórico, o trabalho ao vivo, as aprovações e as mensagens são os mesmos no celular, no computador e aqui.', null),
    opcao('Menu "…" nas mensagens', 'Responder, copiar, reagir, ouvir, encaminhar, fixar, refazer e apagar (some em todos os aparelhos).', null),
    opcao('"+" no compositor', 'Anexar, usar uma habilidade, pergunta à parte (fora do chat), ditar e nova conversa.', null),
    opcao('Ajuda', 'getgota.com.br', null));
}

// ---------- início ----------

async function iniciar() {
  montarEntrar();
  $('#form-entrar').addEventListener('submit', entrar);
  $('#form-msg').addEventListener('submit', enviar);
  $('#sair').addEventListener('click', sair);
  $('#voltar').addEventListener('click', () => { if (est.vista) fecharVista(); fecharChat(); });
  $('#fechar-tela').addEventListener('click', () => { fecharVista(); fecharChat(); });
  document.addEventListener('click', ev => { const m = $('#menu-flutuante'); if (!m.hidden && !m.contains(ev.target) && !(m._ancora && m._ancora.contains(ev.target))) AM.fecharMenu(); });
  $('#atualizar').addEventListener('click', () => atualizarLista(true));
  $('#add-servidor').addEventListener('click', ajudaServidor);
  $('#mais-comp').addEventListener('click', ev => { ev.stopPropagation(); AM.menuMaisCompositor(ev); });
  $('#mais-comp').append(icone('mais-c', 20));
  $('#abrir-config').append(icone('config', 18)); $('#fechar-config').append(icone('fechar', 16)); $('#busca-ic').append(icone('busca', 14));
  $('#abrir-config').addEventListener('click', () => abrirConfig());
  $('#fechar-config').addEventListener('click', fecharConfig);
  $('#config').addEventListener('click', ev => { if (ev.target.id === 'config') fecharConfig(); });
  $('#busca-config').addEventListener('input', ev => { clearTimeout(buscaCfgT); buscaCfgT = setTimeout(() => buscarConfig(ev.target.value), 150); });
  document.addEventListener('keydown', ev => {
    if ((ev.ctrlKey || ev.metaKey) && ev.key === ',' && est.ligado) { ev.preventDefault(); abrirConfig(); }
    else if (ev.key === 'Escape') { if (!$('#menu-flutuante').hidden) AM.fecharMenu(); else if (!$('#config').hidden) fecharConfig(); }
  });
  aplicarPrefs();
  $('#arquivo').addEventListener('change', ev => { anexar([...ev.target.files]); ev.target.value = ''; });
  $('#parar').addEventListener('click', () => est.atual && rpc(est.atual.ap, 'parar', { gota: est.atual.gota }).catch(e => aviso(e.message)));
  $('#nova').addEventListener('click', novaConversa);
  for (const b of document.querySelectorAll('.filtro')) b.addEventListener('click', () => {
    est.filtro = b.dataset.filtro;
    for (const x of document.querySelectorAll('.filtro')) x.classList.toggle('ativo', x === b);
    desenharLista();
  });
  $('#texto').addEventListener('input', ajustarAltura);
  $('#texto').addEventListener('keydown', e => { if (e.key === 'Enter' && !e.isComposing && (prefs.enterEnvia ? !e.shiftKey : (e.ctrlKey || e.metaKey))) { e.preventDefault(); $('#form-msg').requestSubmit(); } });
  $('#texto').addEventListener('paste', ev => { const fs = [...(ev.clipboardData?.files || [])]; if (fs.length) { ev.preventDefault(); anexar(fs); } });
  if ('Notification' in window && Notification.permission === 'default') {
    $('#form-msg').addEventListener('submit', () => Notification.requestPermission().catch(() => {}), { once: true });
  }
  const s = JSON.parse(sessionStorage.getItem('gota-web') || 'null');
  if (s && s.token) $('#email').value = s.email || '';
  mostrarTela('entrar');
}

iniciar();

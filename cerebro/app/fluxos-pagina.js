// Página só com a tela de Fluxos (lista → editor em canvas), para o app do celular abrir numa WebView
// e para quem quiser os Fluxos numa janela própria. Usa o mesmo telas.js da janela do computador.
//
// Endereço: /app/fluxos.html#t=CHAVE[&servidor=ID]
//   t        = a chave do cérebro (a mesma do /token); é lida e tirada do endereço
//   servidor = opcional: começa nesse servidor da conta (padrão: este aparelho, "local")
// O app nativo pode chamar window.gotaVoltar() no botão Voltar: devolve true se a página fechou algo
// (menu, janela, editor) e false quando já está na lista (aí o app fecha a tela).
import { Gota as Desenho, icone } from './gota-desenho.js';
import { textoRico, configurarRico, el } from './rico.js';
import { TELAS, ctxTelas, telaAtiva } from './telas.js';

const $ = s => document.querySelector(s);
const est = { token: '', servidores: [], servidor: 'todos' };
const PLAT = { android: 'celular', linux: 'computador', vps: 'nuvem' };   // ícones de traço (nome do icone())

class SemAcesso extends Error {}

let avisoT;
function aviso(t) {
  const a = $('#aviso'); a.textContent = t; a.hidden = false;
  clearTimeout(avisoT); avisoT = setTimeout(() => { a.hidden = true; }, 4000);
}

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
async function apiOk(rota, corpo = {}) { const r = await api(rota, corpo); if (r.erro) throw new Error(r.erro); return r; }

async function abrir(o) { try { const r = await api('/abrir', o); if (r.erro) aviso(r.erro); } catch (e) { aviso(e.message); } }
configurarRico({ abrirLink: url => abrir({ url }), aviso });

function bolinha(cor, tam = 30, roupa = 'auto', forma) {
  const cv = el('canvas', { style: `width:${tam}px;height:${tam}px;flex-shrink:0` });
  cv._gota = new Desenho(cv, { cor, roupa, mini: true, forma });
  return cv;
}
function hora(seg) {
  const d = new Date(seg * 1000), hoje = new Date().toDateString() === d.toDateString();
  return d.toLocaleString('pt-BR', hoje ? { hour: '2-digit', minute: '2-digit' } : { day: '2-digit', month: '2-digit', hour: '2-digit', minute: '2-digit' });
}

async function carregarServidores() {
  try {
    const r = await api('/servidores', {});
    est.servidores = r.servidores || [];
  } catch (e) {
    if (e instanceof SemAcesso) throw e;
    if (!est.servidores.length) est.servidores = [{ id: 'local', nome: 'Este aparelho', este: true, online: true, v: 2, gotas: [] }];
  }
}

let carregando = 0;
function mostrar() {
  const box = $('#vista-conteudo'), n = ++carregando;
  $('#vista-acoes').replaceChildren();
  if (!box.children.length) box.replaceChildren(el('p', { class: 'fraco' }, 'Carregando…'));
  Promise.resolve(TELAS.fluxos(ctx)).then(nos => {
    if (n !== carregando) return;
    box.replaceChildren(...[].concat(nos || []));
    document.body.classList.toggle('no-editor', !!telaAtiva().editor);
  }).catch(e => { if (e instanceof SemAcesso) return semAcesso(); box.replaceChildren(el('p', { class: 'erro-txt' }, e.message)); });
}

const ctx = ctxTelas({ Desenho, api, apiOk, aviso, abrir, bolinha, hora, el, icone, textoRico, conversas: () => [],
  servidores: () => est.servidores, servidorFiltro: () => est.servidor, abrirConversa: () => {}, recarregar: mostrar, acoes: () => $('#vista-acoes'),
  enviarPara: () => aviso('Abra a conversa no app.'), PLAT, atualizarServidores: () => carregarServidores() });

function semAcesso() {
  $('#vista-outra').hidden = true; $('#sem-acesso').hidden = false;
}

/** Botão Voltar do Android: fecha o que estiver por cima; true = tratou, false = pode fechar a tela. */
window.gotaVoltar = () => {
  const pop = $('.fx-pop-ic');
  if (pop) { pop.remove(); return true; }
  const ctxMenu = $('.fx-ctx:not([hidden]), .fx-menu:not([hidden])');
  if (ctxMenu) { ctxMenu.hidden = true; return true; }
  const modal = [...document.querySelectorAll('.fundo-modal')].pop();
  if (modal) { modal.remove(); return true; }
  const hist = $('.fx-hist:not([hidden]) .fx-hist-cab .fx-ic-bt');
  if (hist) { hist.click(); return true; }
  if (telaAtiva().editor) { const c = $('#vista-acoes .fx-cancelar'); if (c) c.click(); return true; }
  return false;
};

async function ouvirEventos() {   // fluxo terminou/começou em outro lugar: atualiza a lista (o editor se atualiza sozinho)
  let seq = -1;
  for (;;) {
    try {
      const r = await api('/eventos', { desde: seq, esperar: 25 });
      const primeira = seq < 0;
      seq = r.seq;
      if (!primeira && (r.eventos || []).some(e => e.tipo === 'fluxo') && !telaAtiva().editor && !$('.fundo-modal:not([hidden])')) mostrar();
    } catch (e) {
      if (e instanceof SemAcesso) return semAcesso();
      await new Promise(r => setTimeout(r, 5000));
    }
  }
}

async function iniciar() {
  const h = new URLSearchParams(location.hash.slice(1));
  if (h.get('t')) { try { localStorage.setItem('gota-token', h.get('t')); } catch {} est.token = h.get('t'); }
  if (h.get('servidor')) est.servidor = h.get('servidor');
  if (location.hash) history.replaceState(null, '', location.pathname);
  if (!est.token) { try { est.token = localStorage.getItem('gota-token') || ''; } catch {} }
  if (!est.token) return semAcesso();
  try { await carregarServidores(); } catch (e) { if (e instanceof SemAcesso) return semAcesso(); }
  $('#vista-outra').hidden = false;
  mostrar();
  ouvirEventos();
  setInterval(() => carregarServidores().catch(() => {}), 60000);
}

iniciar();

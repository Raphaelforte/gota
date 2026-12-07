// Gota para computador: barra lateral de ícones, lista de conversas com as gotas de TODOS os servidores da conta
// (este computador = "Local", o celular, a VPS…), abas de conversas, seletor de modelo e esforço, mensagens ricas.
// Conversa com o cérebro deste computador (127.0.0.1) com a chave dele; os outros servidores vão pela rede v2.
// Sem innerHTML: todo texto entra como texto (a resposta da IA nunca vira HTML).
import { Gota as Desenho, PARADO, PENSANDO, FELIZ, PRECISA, cores, hex, escurecer, icone, roupaEfetiva, CORES as CORES_G } from './gota-desenho.js';
import { textoRico, configurarRico, el } from './rico.js';
import { TELAS, ctxTelas, telaAtiva, cartaoPedido, plural } from './telas.js';
import { criarAcoesMsg } from './acoes-msg.js';

const $ = s => document.querySelector(s);
const CORES = Object.fromEntries(Object.entries(CORES_G).map(([k, c]) => [k, [hex(c[0]), hex(c[1])]]));
const est = { token: '', servidores: [], erroServ: '', conta: false, abas: [], atual: null, vista: 'gotas', ocupada: {}, estado: {},
  conv: {}, mais: {}, aprov: {}, cofrePed: {}, anexos: [], seq: -1, filtro: 'todos', busca: '', filtroServ: 'todos', pilulas: [], nome: '',
  provedores: [], aba: 'geral', versao: '', computador: '', modelos: {}, cfgConv: {} };
const chave = (s, g) => s + '/' + g;
const nGotas = n => n === 1 ? '1 gota' : n + ' gotas';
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
/** aviso como frase: 1ª letra maiúscula e ponto final (só mexe se começar/terminar com letra ou número) */
function frase(t) {
  t = String(t ?? '').trim();
  if (/^\p{Ll}/u.test(t)) t = t[0].toLocaleUpperCase('pt-BR') + t.slice(1);
  if (/[\p{L}\p{N}]$/u.test(t)) t += '.';
  return t;
}
function aviso(t) {
  const a = $('#aviso'); a.textContent = frase(t); a.hidden = false;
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
    case 'link': return 'Abrir';
    case 'email': return 'Abrir no programa de e-mail';
    case 'whatsapp': return 'Abrir no WhatsApp Web';
    case 'mapa': return a.navegar ? 'Ver rota' : 'Ver no mapa';
    case 'copiar': return 'Copiar';
    case 'arquivo': return a.caminho ? (remoto ? 'Baixar ' : 'Abrir ') + a.caminho.split('/').pop().slice(0, 40) : null;
    case 'lembrete': return remoto ? 'Só no aparelho da gota' : a.tarefa ? 'Criar rotina' : 'Criar lembrete';
    case 'sms': case 'ligar': case 'alarme': case 'timer': case 'app': case 'agenda': case 'compartilhar': return 'Só no celular';
    default: return null;
  }
}

// ícone de traço de cada botão de ação (no lugar dos emojis)
const SO_CELULAR = ['sms', 'ligar', 'alarme', 'timer', 'app', 'agenda', 'compartilhar'];
function iconeAcao(a, remoto) {
  if (SO_CELULAR.includes(a.acao)) return 'celular';
  return { link: 'encaminhar', email: 'email', whatsapp: 'responder', mapa: 'seta', copiar: 'copiar', lembrete: 'relogio',
    arquivo: remoto ? 'baixar' : 'documento' }[a.acao] || 'raio';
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
      return aviso(r.lembrete.descricao ? 'Lembrete criado: ' + r.lembrete.descricao : 'Lembrete criado.');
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
      if (s.id !== 'local' && est.espelhadas && !g.espelhada) continue;   // de outro aparelho: só as que a pessoa adicionou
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
  est.espelhadas = Array.isArray(r.espelhadas) ? r.espelhadas : null;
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
        for (const g of r.gotas) est.ultimas[chave(s.id, g.id)] = { nao_lidas: g.nao_lidas, ultima: g.ultima, ocupada: g.ocupada, pronta: g.pronta };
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
  document.title = prefs.contador && total ? `(${total}) Gota` : 'Gota';
  if (est.filtroServ !== 'todos') l = l.filter(c => c.s === est.filtroServ);
  if (est.filtro === 'nao-lidas') l = l.filter(c => c.nao_lidas);
  const q = est.busca.trim().toLowerCase();
  if (q) l = l.filter(c => (c.nome + ' ' + (c.papel || '') + ' ' + c.servidor_nome + ' ' + ((c.ultima || {}).texto || '')).toLowerCase().includes(q));
  const sv = est.servidores.find(s => s.id === est.filtroServ);
  $('#servidor-nome').textContent = sv ? sv.nome : 'Todos os servidores';
  if (est.erroServ) box.append(el('p', { class: 'erro-txt pequeno' }, est.erroServ));
  if (!l.length) box.append(el('p', { class: 'fraco pequeno centro' }, est.filtro === 'nao-lidas' ? 'Nada novo por aqui.' : 'Nenhuma conversa.'));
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
  if (est.conta) box.append(el('button', { class: 'conversa add-espelho', onclick: adicionarEspelho }, el('span', { class: 'av-caixa' }, icone('mais', 18)),
    el('span', { class: 'c-txt' }, el('b', {}, 'Adicionar gota de outro aparelho'), el('small', { class: 'c-prev' }, 'A mesma conversa, ao vivo, em todos os aparelhos'))));
  desenharTrilho();   // contador de não lidas no ícone de Gotas
  desenharServidorTrilho();
}

function itemConversa(c) {
  const ativa = est.atual && est.atual.s === c.s && est.atual.g === c.g;
  const ult = c.ultima ? (c.ultima.de === 'eu' ? 'Você: ' : '') + c.ultima.texto : c.v < 2 ? 'versão antiga (só pedidos)' : '';
  return el('button', { class: 'conversa' + (ativa ? ' ativa' : '') + (c.nao_lidas ? ' nova' : ''), title: `${c.nome} · ${c.servidor_nome}`, onclick: () => abrirConversa(c.s, c.g),
    oncontextmenu: c.local ? null : ev => { ev.preventDefault(); menuEspelho(ev, c); } },
    el('span', { class: 'av-caixa' }, bolinha(c.cor, 38, c.roupa, c.forma),
      c.nao_lidas ? el('b', { class: 'selo' }, c.nao_lidas > 99 ? '99+' : String(c.nao_lidas)) : null,
      !c.local ? el('i', { class: 'ponto' + (c.online ? ' on' : '') }) : null,
      c.ocupada ? el('i', { class: 'ocupada' }) : null),
    el('span', { class: 'c-txt' },
      el('span', { class: 'c-linha' }, el('b', {}, c.nome), c.papel ? el('em', { class: 'papel' }, c.papel) : null,
        !c.local && c.pasta ? el('em', { class: 'selo-serv', title: 'Espelho da gota do ' + c.servidor_nome + ' (a mesma conversa)' }, icone(ICONE_PLAT[c.plataforma] || 'rede', 11), c.servidor_nome) : null,
        el('small', { class: 'c-hora' }, c.ultima && c.ultima.t ? hora(c.ultima.t) : '')),
      el('small', { class: 'c-prev' }, est.estado[chave(c.s, c.g)] || ult || (c.local ? 'Este computador' : 'A mesma conversa, ao vivo'))));
}

// ---------- gotas de outros aparelhos (espelhos: a MESMA conversa, guardada no aparelho de origem) ----------

function janelaEspelho(titulo) {
  const fundo = el('div', { class: 'fundo-modal' });
  const corpo = el('div', { class: 'modal-corpo lista-espelho' });
  const fechar = () => { for (const c of fundo.querySelectorAll('canvas')) c._gota && c._gota.parar(); fundo.remove(); };
  const tit = el('b', {}, titulo);
  fundo.append(el('div', { class: 'modal modal-auto' },
    el('header', { class: 'modal-cab' }, el('button', { class: 'redondo', title: 'Fechar', onclick: fechar }, icone('fechar', 18)), tit), corpo));
  fundo.addEventListener('click', ev => { if (ev.target === fundo) fechar(); });
  document.body.append(fundo);
  return { corpo, fechar, tit };
}

/** Confirmação dentro da janela (no lugar do confirm() do navegador). Enter confirma, Esc ou clicar fora cancela. */
function confirmar(titulo, texto, sim = 'Confirmar', perigo = false) {
  return new Promise(ok => {
    const j = janelaEspelho(titulo);
    j.corpo.closest('.modal').classList.add('modal-confirmar');
    const fim = v => { document.removeEventListener('keydown', tecla, true); j.fechar(); ok(v); };
    const tecla = ev => { if (ev.key === 'Escape') { ev.stopPropagation(); fim(false); } };
    document.addEventListener('keydown', tecla, true);
    const bt = el('button', { class: perigo ? 'perigo' : 'principal', onclick: () => fim(true) }, sim);
    j.corpo.replaceChildren(el('p', {}, texto), el('div', { class: 'linha', style: 'justify-content:flex-end' }, el('button', { class: 'secundario', onclick: () => fim(false) }, 'Cancelar'), bt));
    j.corpo.closest('.fundo-modal').addEventListener('click', ev => { if (ev.target === ev.currentTarget) fim(false); });
    j.corpo.closest('.modal').querySelector('.modal-cab .redondo').addEventListener('click', () => fim(false));
    bt.focus();
  });
}

/** Adicionar gota de outro aparelho: escolhe o aparelho → escolhe a gota → ela entra na lista (espelho, não cópia). */
async function adicionarEspelho() {
  const j = janelaEspelho('Adicionar gota de outro aparelho');
  const passo1 = () => {
    j.tit.textContent = 'Adicionar gota de outro aparelho';
    const outros = est.servidores.filter(s => s.id !== 'local' && !s.trancado);
    j.corpo.replaceChildren(el('p', { class: 'fraco pequeno' }, 'Escolha o aparelho. A gota continua morando lá: aqui aparece a mesma conversa, com o estado e as aprovações ao vivo, e o que você mandar daqui aparece lá também.'),
      ...(outros.length ? outros.map(s => {
        const v2 = (s.v || 1) >= 2;
        return el('button', { class: 'menu-linha linha-espelho' + (v2 ? '' : ' desligada'), disabled: !v2, onclick: () => passo2(s) },
          icone(ICONE_PLAT[(s.servidor || {}).plataforma] || 'rede', 18),
          el('span', { class: 'c-txt' }, el('b', {}, s.nome), el('small', { class: 'c-prev' }, !s.na_rede ? 'Sem gotas na rede: abra a Gota de lá' : !v2 ? 'Versão antiga: atualize a Gota de lá' : (s.online ? 'ligado agora' : 'offline') + ' · ' + nGotas((s.gotas || []).length))));
      }) : [el('p', { class: 'fraco centro' }, est.conta ? 'Nenhum outro aparelho na sua Conta Gota ainda.' : 'Entre na Conta Gota para ver os seus outros aparelhos.')]));
  };
  const passo2 = async s => {
    j.tit.textContent = s.nome;
    j.corpo.replaceChildren(el('p', { class: 'fraco pequeno' }, 'Buscando as gotas do ' + s.nome + '…'));
    let gs = s.gotas || [];
    try { gs = (await apiOk('/servidores/gotas', { servidor: s.id })).gotas || gs; } catch (e) { if (!gs.length) { j.corpo.replaceChildren(el('p', { class: 'erro-txt' }, e.message)); return; } }
    j.corpo.replaceChildren(el('button', { class: 'link', onclick: passo1 }, '‹ Outros aparelhos'),
      ...gs.map(g => {
        const ja = ((est.servidores.find(x => x.id === s.id) || {}).gotas || []).some(x => x.id === g.id && x.espelhada);
        return el('div', { class: 'linha-espelho' }, bolinha(g.cor, 34, g.roupa, g.forma),
          el('span', { class: 'c-txt' }, el('b', {}, g.nome), el('small', { class: 'c-prev' }, [g.papel, g.provedor, g.ultima ? (g.ultima.de === 'eu' ? 'Você: ' : '') + g.ultima.texto : ''].filter(Boolean).join(' · '))),
          ja ? el('button', { class: 'secundario', onclick: () => { j.fechar(); abrirConversa(s.id, g.id); } }, 'Abrir')
            : el('button', { class: 'principal', onclick: async ev => {
              ev.target.disabled = true; ev.target.textContent = 'Adicionando…';
              try { await apiOk('/espelhadas/adicionar', { servidor: s.id, gota: g.id }); await carregarServidores(); j.fechar(); abrirConversa(s.id, g.id); aviso(g.nome + ' do ' + s.nome + ' está na sua lista.'); }
              catch (e) { ev.target.disabled = false; ev.target.textContent = 'Adicionar'; aviso(e.message); }
            } }, 'Adicionar'));
      }));
  };
  passo1();
}

function menuEspelho(ev, c) {
  const m = $('#menu-flutuante');
  const item = (txt, fn) => el('button', { class: 'menu-linha', onclick: () => { fecharMenu(); fn(); } }, txt);
  m.replaceChildren(el('div', { class: 'menu-tit' }, c.nome + ' · ' + c.servidor_nome),
    item('Abrir a conversa', () => abrirConversa(c.s, c.g)),
    item('Tirar da lista', async () => {
      try { await apiOk('/espelhadas/remover', { servidor: c.s, gota: c.g }); await carregarServidores(); aviso('Tirei da lista. A conversa continua no ' + c.servidor_nome + '.'); }
      catch (e) { aviso(e.message); }
    }));
  abrirMenu(ev.currentTarget);
}

// ---------- abas de conversas ----------

function abrirConversa(s, g) {
  est.atual = { s, g };
  guardar('gota-atual2', est.atual);
  if (!est.abas.some(a => a.s === s && a.g === g)) {
    est.abas.push({ s, g });
    const fixas = est.abas.filter(a => a.fixa), soltas = est.abas.filter(a => !a.fixa);
    const fora = soltas.slice(0, -Math.max(1, 8 - fixas.length));
    est.abas = [...fixas, ...soltas.slice(-Math.max(1, 8 - fixas.length))];
    guardar('gota-abas', est.abas);
    if (fora.length) {   // no máximo 8 abas: avisa qual fechou (a conversa continua na lista)
      const n = fora.map(a => (convDe(a.s, a.g) || {}).nome).filter(Boolean);
      aviso((n.length === 1 ? `Fechei a aba ${n[0]}` : `Fechei ${fora.length} abas`) + ': cabem 8 abertas. Fixe as que quiser manter.');
    }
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
      bolinha(c.cor, 20, c.roupa, c.forma), el('span', {}, c.local ? c.nome : c.nome + ' · ' + c.servidor_nome), c.nao_lidas ? el('b', { class: 'selo-peq' }, String(c.nao_lidas)) : null,
      el('button', { class: 'fixar' + (a.fixa ? ' on' : ''), title: a.fixa ? 'Desafixar' : 'Fixar', onclick: ev => { ev.stopPropagation(); a.fixa = !a.fixa; guardar('gota-abas', est.abas); desenharAbas(); } }, icone('fixar', 13)),
      a.fixa ? null : el('button', { class: 'x', title: 'Fechar', onclick: ev => fecharAba(i, ev) }, '✕')));
  });
  box.hidden = !est.abas.length;
  const ativa = box.querySelector('.aba-conv.ativa');   // com muitas abas, a ativa não fica cortada
  if (ativa) ativa.scrollIntoView({ block: 'nearest', inline: 'nearest' });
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
  $('#texto').placeholder = innerWidth < 560 || c.nome.length > 18 ? 'Mensagem…' : 'Mensagem para ' + c.nome + '…';
  const ocupada = !!est.ocupada[k];
  const b = $('#enviar'); b.replaceChildren(icone(ocupada && c.v >= 2 ? 'parar' : 'enviar', 20));
  b.classList.toggle('parar', ocupada && c.v >= 2);
  b.title = ocupada ? 'Parar' : 'Enviar';
  b.disabled = ocupada && c.v < 2;
  prontoParaEnviar();
  const onde = c.local ? '' : `${c.servidor_nome} · ${c.online ? 'online' : 'offline (fica na fila)'} · `;
  const prov = c.local ? ((est.provedores.find(p => p.id === (c.efetivo || c.provedor)) || {}).nome || '').replace(/ \(.*/, '')
    : ({ claude: 'Claude', codex: 'ChatGPT', auto: '' }[c.provedor] ?? (c.provedor || ''));
  $('#cab-estado').textContent = est.estado[k] || (onde + (c.v < 2 ? 'versão antiga: só pedidos' : c.pronta === false ? 'Sem conta de IA' : prov || 'pronta'));
}

function prontoParaEnviar() {
  const b = $('#enviar');
  b.classList.toggle('pronto', b.classList.contains('parar') || !!$('#texto').value.trim() || est.anexos.length > 0);
}

const recorte = (t, n) => { t = String(t || '').replace(/\s+/g, ' ').trim(); return t.length > n ? t.slice(0, n - 1).replace(/\s+\S*$/, '') + '…' : t; };

function saudacao(c) {
  const h = new Date().getHours(), nome = est.nome;
  const oi = h < 5 ? 'Ainda acordado' : h < 12 ? 'Bom dia' : h < 18 ? 'Boa tarde' : 'Boa noite';
  const abre = oi + (nome ? ', ' + nome : '') + (h < 5 ? '?' : '!');
  // "a gota E-mail" (o artigo fica com "gota", serve para qualquer nome) e o papel dela, se tiver
  const quem = (/^gota$/i.test(c.nome.trim()) ? 'a Gota' : `a gota ${c.nome}`) + (c.papel ? `, ${c.papel.toLowerCase()}` : '');
  if (!c.local) return [abre, `Aqui é ${quem}, do ${c.servidor_nome}. Eu rodo lá e respondo aqui, com a conversa completa.`];
  if (c.pronta === false) return [abre, `Aqui é ${quem}. Para a gente começar, conecte uma conta de IA (Claude ou ChatGPT). É rapidinho!`];
  const conv = ['Em que posso te ajudar agora?', 'O que vamos resolver juntos?', 'Quer que eu adiante alguma coisa pra você?', 'Tô por aqui. É só pedir!'];
  return [abre, `Aqui é ${quem}. ${conv[(new Date().getDate() + h) % conv.length]}`];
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
      c.local && c.pronta === false ? el('p', {}, el('button', { class: 'principal', onclick: () => abrirConfig('contas') }, 'Conectar agora')) : null,
      el('p', { class: 'fraco' }, c.local && (est.personas || {})[c.g] ? 'Como você me descreveu: “' + recorte(est.personas[c.g], 200) + '”'
        : c.local ? 'Posso organizar arquivos, pesquisar, escrever, instalar programas e falar com as gotas dos seus outros servidores.'
          : 'Ações que não têm volta (enviar, apagar, pagar…) eu confirmo com você antes.')));
    cv._gota = new Desenho(cv, { cor: c.cor, roupa: c.roupa, forma: c.forma });
  }
  if (!l) box.append(el('p', { class: 'fraco pequeno centro' }, 'Carregando a conversa…'));
  (l || []).forEach((m, i) => {
    const ultima = i === l.length - 1;
    if (m.de === 'sistema') { box.append(el('div', { class: 'sistema' }, '— ' + m.texto + ' —')); return; }
    if (m.de === 'eu') {
      box.append(el('div', { class: 'msg eu' + (m.fixada ? ' fixada' : ''), 'data-id': m.id }, acoesMsg(m, c, l, i), textoRico(m.texto),
        (m.anexos || []).length ? el('div', { class: 'pequeno' }, icone('clipe', 12), ' ', m.anexos.join(' · ')) : null,
        el('span', { class: 'hora' }, m.fixada ? icone('fixar', 11) : null, hora(m.t) + (m.origem && m.origem.startsWith('remoto:') ? ' · pelo ' + m.origem.slice(7) : ''))),
        ...[reacoesMsg(m, c)].filter(Boolean));
      return;
    }
    box.append(el('div', { class: 'msg dela' + (m.erro ? ' erro' : '') + (m.fixada ? ' fixada' : ''), 'data-id': m.id }, acoesMsg(m, c, l, i), m.titulo ? el('div', { class: 'titulo' }, m.titulo) : null,
      textoRico(semMarcas(m.texto) || '(sem texto)'), el('span', { class: 'hora' }, m.fixada ? icone('fixar', 11) : null, hora(m.t))), ...[reacoesMsg(m, c)].filter(Boolean));
    for (const a of acoesDe(m.texto)) {
      const r = rotulo(a, !c.local); if (!r) continue;
      const so = SO_CELULAR.includes(a.acao);
      box.append(el('button', { class: 'acao' + (so ? ' so-celular' : ''), disabled: so, onclick: async ev => {
        const b = ev.currentTarget; b.disabled = true;
        try { await executar(a, c); } catch (e) { aviso(e.message); } finally { setTimeout(() => { b.disabled = false; }, 1200); }
      } }, el('b', {}, icone(iconeAcao(a, !c.local), 14), ' ', r), el('small', {}, detalhe(a))));
    }
    const ops = ultima ? opcoesDe(m.texto) : [];
    if (ops.length) {
      const col = el('div', { class: 'opcoes' });
      ops.forEach(o => {
        const vis = o.replace(/\s+[0-9a-f]{4}$/, '');
        col.append(el('button', { class: 'opcao', disabled: !!est.ocupada[k], onclick: () => enviar(o, vis === o ? o : `${vis} (${o.slice(-4)})`) }, vis));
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

const v2 = c => c && c.v >= 2;

// ações das mensagens, reações, fixadas, citação, "+" do compositor e pergunta à parte: o mesmo arquivo da Gota na web
const AM = criarAcoesMsg({
  el, icone, textoRico, aviso, semMarcas, bolinha, est, atual: () => convAtual(), conversas: () => conversas(),
  lista: k => est.conv[k], ocupada: k => !!est.ocupada[k],
  op: (servidor, op, args) => apiOk('/servidores/op', { servidor, op, args }),
  enviarPara: (servidor, gota, texto) => apiOk('/servidores/enviar', { servidor, gota, texto }),
  enviar: (t, mostrar) => enviar(t, mostrar), aplicarMsg: (k, id, msg) => aplicarMsg(k, id, msg),
  parteEm: () => $('#vista-gotas'), novaConversa: () => $('#nova-conversa').click(), verLoja: () => mostrarVista('loja'),
  ditar: Reconhecedor ? () => ditar() : null, lerEmVozAlta: t => lerEmVozAlta(t),
});
const { itemMenu, menuEm, acoesMsg, reacoesMsg, desenharFixadas, menuMaisCompositor, desenharHabilidade, citar, abrirParte } = AM;

function aplicarMsg(k, id, msg) {
  const l = est.conv[k]; if (!l) return;
  const i = l.findIndex(x => x.id === id); if (i < 0) return;
  if (msg) l[i] = Object.assign({}, l[i], { reacoes: msg.reacoes, fixada: msg.fixada });
  else l.splice(i, 1);
  if (est.atual && chave(est.atual.s, est.atual.g) === k && est.vista === 'gotas') desenharMensagens(false);
}

function lerEmVozAlta(t, fila) {
  const s = window.speechSynthesis;
  if (s.speaking && !fila) { s.cancel(); return; }
  const u = new SpeechSynthesisUtterance(t.replace(/[*_`#>|]/g, '').slice(0, 4000));
  u.lang = 'pt-BR'; u.rate = prefs.velocidade || 1;
  const v = prefs.voz && s.getVoices().find(x => x.voiceURI === prefs.voz); if (v) { u.voice = v; u.lang = v.lang; }
  s.speak(u);
}

let ditado = null;
/** Ditado pelo reconhecimento de voz do navegador (o texto vai para o campo; você revisa e envia). */
function ditar() {
  const b = $('#ditar');
  if (ditado) { ditado.stop(); return; }
  const r = new Reconhecedor();
  r.lang = prefs.ditado || 'pt-BR'; r.interimResults = true; r.continuous = true;
  const base = $('#texto').value ? $('#texto').value.replace(/\s*$/, ' ') : '';
  r.onresult = ev => { $('#texto').value = base + [...ev.results].map(x => x[0].transcript).join(''); ajustarTexto(); };
  r.onend = () => { ditado = null; b.classList.remove('ditando'); };
  r.onerror = ev => {
    if (ev.error === 'aborted' || ev.error === 'no-speech') return;
    aviso(ev.error === 'not-allowed' || ev.error === 'service-not-allowed'
      ? 'O microfone está bloqueado para a Gota. Para liberar, clique no cadeado (ou no ícone de microfone) ao lado do endereço, escolha Microfone › Permitir e toque no microfone de novo.'
      : ev.error === 'audio-capture' ? 'Não achei nenhum microfone ligado neste computador.'
        : ev.error === 'network' ? 'O ditado precisa de internet. Confira a conexão e tente de novo.' : 'O ditado não funcionou agora. Tente de novo.');
  };
  try { r.start(); ditado = r; b.classList.add('ditando'); } catch (e) { aviso(e.message); }
}

// ---------- modelo e esforço por conversa ----------

async function desenharModelos() {
  const c = convAtual(), sel = $('#sel-modelo'), esf = $('#sel-esforco');
  if (!c) return;
  const k = chave(c.s, c.g), cfg = est.cfgConv[k] || {};
  esf.value = esforcoDe(c); esf.hidden = c.v < 2;
  sel.hidden = c.v < 2;
  sel.replaceChildren(el('option', { value: '' }, 'Modelo padrão'));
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
  for (const m of est.modelos[mk]) sel.append(el('option', { value: m, selected: m === cfg.modelo }, nomeModelo(m)));
  if (cfg.modelo && !est.modelos[mk].includes(cfg.modelo)) sel.append(el('option', { value: cfg.modelo, selected: true }, nomeModelo(cfg.modelo)));
  sel.hidden = sel.options.length < 2;   // sem lista de modelos (gota Automática sem conta, Codex…): não mostra um seletor vazio
}

/** "claude-opus-5-5" → "Opus 5.5", "gpt-5.1-codex" → "GPT 5.1 Codex" (o id continua sendo o valor). */
function nomeModelo(m) {
  const t = String(m || '').replace(/^claude-/, '').replace(/-(\d+)-(\d+)(?=$|-)/, ' $1.$2').replace(/[-_]/g, ' ').trim();
  return t.replace(/\bgpt\b/gi, 'GPT').replace(/(^|\s)([a-z])/g, (x, e, l) => e + l.toUpperCase());
}

/** Esforço da conversa: o guardado na gota (cérebros novos mandam 'esforco' na lista) ou, nos antigos, o deste computador. */
function esforcoDe(c) { return ('esforco' in c ? c.esforco : (est.cfgConv[chave(c.s, c.g)] || {}).esforco) || ''; }

function salvarCfgConv(ev) {
  const c = convAtual(); if (!c) return;
  const esforco = $('#sel-esforco').value;
  est.cfgConv[chave(c.s, c.g)] = { modelo: $('#sel-modelo').value, esforco };
  guardar('gota-cfg-conversas', est.cfgConv);
  if (ev && ev.target && ev.target.id === 'sel-esforco' && 'esforco' in c) {   // guarda na gota, no servidor dela (vale em todos os aparelhos)
    const g = ((est.servidores.find(s => s.id === c.s) || {}).gotas || []).find(x => x.id === c.g); if (g) g.esforco = esforco;
    apiOk('/servidores/op', { servidor: c.s, op: 'gota_esforco', args: { gota: c.g, esforco } }).catch(e => aviso(e.message));
  }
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
    await apiOk('/servidores/enviar', { servidor: c.s, gota: c.g, texto, mostrar: mostrar || undefined, anexos, modelo: cfg.modelo || undefined, esforco: esforcoDe(c) || undefined });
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
    const n = new Notification(c ? c.nome : 'Gota', { body: prefs.previa ? String(texto || '').slice(0, 180) : 'Nova mensagem', icon: 'gota.svg', tag: 'gota-' + (c ? chave(c.s, c.g) : '') });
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
  est.anexos.forEach((a, i) => box.append(el('span', { class: 'chip' }, icone('clipe', 12), ' ' + a.nome,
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
          if (document.hidden || !aberta) { notificar(c, (m.titulo ? m.titulo + ': ' : '') + semMarcas(m.texto)); if (prefs.som) tocarSom(); }
          else if (prefs.vozAuto && 'speechSynthesis' in window) lerEmVozAlta(semMarcas(m.texto), true);
        }
      }
      break;
    }
    case 'trabalho':
      if (c && e.texto) { est.estado[k] = (e.origem === 'terminal' ? 'Terminal: ' : '') + e.texto; if (e.origem !== 'terminal') est.ocupada[k] = true; }
      break;
    case 'parcial': if (c && e.texto) est.estado[k] = String(e.texto).slice(-140); break;
    case 'pronto': if (c) { delete est.estado[k]; if (e.origem === 'remoto' || e.origem === 'rotina' || e.origem === 'rede') est.ocupada[k] = false; } break;
    case 'lida': { const g = (est.servidores.find(x => x.id === s) || { gotas: [] }).gotas.find(x => x.id === e.gota); if (g) g.nao_lidas = 0; break; }
    case 'aviso': if (e.texto) aviso(e.texto); break;
    case 'logins': if ((e.avisos || []).length) aviso(e.avisos[0].texto); break;   // login perto de vencer (Renovar por 1 ano)
    case 'aprovar': est.aprov[s + ':' + e.id] = Object.assign({}, e, { servidor: s }); desenharAprovacoes(); if (document.hidden) notificar(null, 'Pedido de permissão: ' + e.texto); break;
    case 'aprovado': delete est.aprov[s + ':' + e.id]; desenharAprovacoes(); break;
    case 'cofre_pedido': if (e.pedido) { est.cofrePed[s + ':' + e.pedido.id] = { servidor: s, p: e.pedido }; desenharAprovacoes(); if (document.hidden) notificar(null, e.texto || 'Uma gota pediu uma senha'); } break;
    case 'cofre_pedido_fim': delete est.cofrePed[s + ':' + e.id]; desenharAprovacoes(); if (est.vista === 'cofre') mostrarVista('cofre'); break;
    case 'msg': aplicarMsg(k, e.id, e.apagada ? null : e.msg); break;
    case 'espelhadas': if (s === 'local') carregarServidores().catch(() => {}); break;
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
    box.append(el('div', { class: 'aprovar' }, el('b', {}, icone(a.fluxo ? 'fluxos' : a.cofre ? 'cadeado' : 'aprovar', 14), a.fluxo ? ` Fluxo pede aprovação${a.servidor !== 'local' && s ? ' (' + s.nome + ')' : ''}` : a.cofre ? ` Cofre${a.servidor !== 'local' && s ? ' (' + s.nome + ')' : ''}: pedido de uso` : ` ${a.servidor === 'local' ? 'O Claude do Terminal' : (s ? s.nome : 'Um servidor')} pede permissão`), el('div', {}, a.texto || ''),
      a.detalhe ? el('div', { class: 'det' + (a.fluxo ? ' previa' : '') }, a.detalhe) : null,
      el('div', { class: 'linha' }, el('button', { class: 'principal', onclick: () => responder('permitir') }, 'Permitir'),
        el('button', { class: 'perigo', onclick: () => responder('negar') }, 'Negar'),
        a.servidor === 'local' && !a.fluxo && !a.cofre ? el('button', { class: 'link', onclick: () => responder('terminal') }, 'Responder no Terminal') : null)));
  }
  for (const [ch, x] of Object.entries(est.cofrePed || {}))
    box.append(cartaoPedido(x.p, () => { delete est.cofrePed[ch]; desenharAprovacoes(); }, x.servidor));
}

async function ouvirEventos() {
  for (;;) {
    try {
      const r = await api('/eventos', { desde: est.seq, esperar: 25 });
      const primeira = est.seq < 0;
      est.seq = r.seq;
      for (const e of r.eventos || []) if (!primeira || e.tipo === 'aprovar' || e.tipo === 'cofre_pedido') aplicarEvento(e);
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
  { id: 'crm', nome: 'CRM', icone: 'crm' }, { id: 'loja', nome: 'Loja', icone: 'loja' }, { id: 'cofre', nome: 'Cofre', icone: 'cofre' },
];
const FIXOS_PADRAO = ['gotas', 'fluxos', 'topicos', 'uso', 'biblioteca', 'email', 'cofre'];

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
const fecharMenu = () => AM.fecharMenu();

function menuServidores(ev) {
  const m = $('#menu-flutuante');
  const sv = est.servidores.find(s => s.id === est.filtroServ);
  const alvo = sv || est.servidores.find(s => s.id === 'local');
  const filtro = (id, txt, ic) => itemMenu(est.filtroServ === id ? 'check' : ic, txt, () => { est.filtroServ = id; desenharLista(); desenharServidorTrilho(); });
  m.replaceChildren(el('div', { class: 'menu-tit' }, 'Servidores'),
    filtro('todos', 'Todos os servidores', 'servidor'),
    ...est.servidores.map(s => filtro(s.id, s.nome + (s.id === 'local' ? ' (este)' : s.online ? '' : ' · offline'), ICONE_PLAT[(s.servidor || {}).plataforma] || 'rede')),
    el('div', { class: 'menu-sep' }),
    itemMenu('mais', 'Adicionar gota de outro aparelho', adicionarEspelho),
    itemMenu('mais', 'Adicionar servidor', () => abrirConfig('servidores')),
    itemMenu('reiniciar', nomeReiniciar(alvo), () => reiniciarServidor(alvo ? alvo.id : 'local'), { desligado: alvo && alvo.id !== 'local' && !alvo.online }),
    itemMenu('config', 'Configurações do servidor', () => abrirConfig('servidores', alvo ? alvo.id : 'local')));
  abrirMenu(ev.currentTarget);
}

/** Reiniciar só reinicia a Gota (o cérebro), não o computador: o texto diz isso. */
const nomeReiniciar = alvo => alvo && alvo.id !== 'local' ? 'Reiniciar a Gota do ' + alvo.nome : 'Reiniciar a Gota deste computador';

// ---------- trilho: anéis de uso dos planos e o avatar do servidor (menu de servidores) ----------

/** Anéis de uso: um por assinatura conectada (Claude/ChatGPT), com a janela de 5 horas (ou a mais cheia). */
async function atualizarUsoTrilho() {
  try {
    const r = await apiOk('/servidores/op', { servidor: 'local', op: 'uso', args: { so_planos: true } });
    est.planos = (r.planos || []).filter(p => p.itens && p.itens.length);
  } catch { est.planos = est.planos || []; }
  desenharUsoTrilho();
}

function anel(pct, tam = 30, letra = '') {
  const ns = 'http://www.w3.org/2000/svg', r = tam / 2 - 2.5, circ = 2 * Math.PI * r;
  const cor = pct >= 85 ? '#f87171' : pct >= 60 ? '#fbbf24' : '#4ade80';
  const s = document.createElementNS(ns, 'svg');
  s.setAttribute('width', tam); s.setAttribute('height', tam); s.setAttribute('viewBox', `0 0 ${tam} ${tam}`);
  const c = (extra) => { const e = document.createElementNS(ns, 'circle'); e.setAttribute('cx', tam / 2); e.setAttribute('cy', tam / 2); e.setAttribute('r', r); e.setAttribute('fill', 'none'); for (const [k, v] of Object.entries(extra)) e.setAttribute(k, v); return e; };
  s.append(c({ stroke: 'rgba(255,255,255,.12)', 'stroke-width': 2.5 }),
    c({ stroke: cor, 'stroke-width': 2.5, 'stroke-linecap': 'round', 'stroke-dasharray': `${circ * Math.max(0.02, (100 - pct) / 100)} ${circ}`, transform: `rotate(-90 ${tam / 2} ${tam / 2})` }));
  if (letra) { const t = document.createElementNS(ns, 'text'); t.setAttribute('x', tam / 2); t.setAttribute('y', tam / 2 + 4); t.setAttribute('text-anchor', 'middle'); t.setAttribute('font-size', 11); t.setAttribute('font-weight', 600); t.setAttribute('fill', 'currentColor'); t.textContent = letra; s.append(t); }
  return s;
}
const maiorUso = p => Math.max(...p.itens.map(i => i.pct));

function desenharUsoTrilho() {
  const box = $('#trilho-uso'); box.replaceChildren();
  for (const p of est.planos || []) {
    const pct = maiorUso(p), letra = /^claude/i.test(p.conta) ? 'C' : /^chatgpt/i.test(p.conta) ? 'G' : p.conta[0];
    box.append(el('button', { class: 'trilho-uso', 'data-dica': `${p.conta}: ${100 - pct}% restante`, 'aria-label': `Uso de ${p.conta}`, onclick: ev => menuUso(ev.currentTarget) }, anel(pct, 30, letra)));
  }
}

function menuUso(ancora) {
  const m = $('#menu-flutuante');
  m.replaceChildren(el('div', { class: 'menu-tit' }, 'Uso dos planos'),
    ...(est.planos || []).map(p => el('div', { class: 'uso-menu' }, el('b', {}, p.conta),
      ...p.itens.map(i => el('div', { class: 'uso-linha' }, el('span', {}, i.nome), el('small', {}, `${100 - i.pct}% restante` + (i.renova ? ' · renova ' + i.renova : '')),
        el('div', { class: 'medidor' + (i.pct >= 85 ? ' alto' : '') }, el('i', { style: `width:${Math.min(100, i.pct)}%` })))))),
    el('div', { class: 'menu-sep' }), itemMenu('uso', 'Ver uso detalhado', () => mostrarVista('uso')));
  abrirMenu(ancora);
  m._ancora = ancora;
}

/** O avatar do servidor no pé do trilho: a inicial do servidor filtrado (ou de todos) com o ponto de estado. */
function desenharServidorTrilho() {
  const b = $('#bt-servidor'); if (!b) return;
  const sv = est.servidores.find(s => s.id === est.filtroServ);
  const on = sv ? sv.online !== false : est.servidores.some(s => s.id === 'local');
  b.replaceChildren(sv ? el('span', { class: 'ini' }, sv.nome.trim()[0].toUpperCase()) : icone('servidor', 18), el('i', { class: 'ponto' + (on ? ' on' : '') }));
  b.dataset.dica = sv ? sv.nome : 'Servidores';
}

async function menuServidorTrilho(ev) {
  const ancora = ev.currentTarget;
  const sv = est.servidores.find(s => s.id === est.filtroServ);
  const alvo = sv || est.servidores.find(s => s.id === 'local');
  const linha = (s, sel, fn) => el('button', { class: 'menu-linha serv-linha', onclick: ev2 => { ev2.stopPropagation(); fecharMenu(); fn(); } },
    s ? el('span', { class: 'serv-ini' }, s.nome.trim()[0].toUpperCase(), el('i', { class: 'ponto' + (s.online !== false ? ' on' : '') })) : el('span', { class: 'serv-ini todos' }, icone('servidor', 15)),
    el('span', { class: 'menu-txt' }, s ? s.nome + (s.id === 'local' ? ' (este)' : '') : 'Todos os servidores',
      el('small', {}, s ? (s.id === 'local' ? 'Local' : s.online ? 'online' : 'offline') + ((s.servidor || {}).versao ? ' · cérebro ' + s.servidor.versao : '') + ' · ' + plural((s.gotas || []).length, 'gota', 'gotas') : plural(est.servidores.length, 'servidor', 'servidores'))),
    sel ? el('span', { class: 'check' }, icone('check', 16)) : null);
  const hoje = el('div', { class: 'uso-hoje fraco pequeno' }, 'Hoje: …');
  const m = $('#menu-flutuante');
  m.replaceChildren(...[
    el('div', { class: 'menu-tit' }, 'Uso'), hoje,
    ...(est.planos || []).map(p => el('button', { class: 'menu-linha', onclick: () => { fecharMenu(); mostrarVista('uso'); } }, anel(maiorUso(p), 20), el('span', { class: 'menu-txt' }, p.conta), el('small', { class: 'menu-dica' }, `${100 - maiorUso(p)}% restante`))),
    el('div', { class: 'menu-sep' }), el('div', { class: 'menu-tit' }, 'Servidores'),
    linha(null, est.filtroServ === 'todos', () => { est.filtroServ = 'todos'; desenharLista(); desenharServidorTrilho(); }),
    ...est.servidores.map(s => linha(s, est.filtroServ === s.id, () => { est.filtroServ = s.id; desenharLista(); desenharServidorTrilho(); })),
    itemMenu('mais', 'Adicionar gota de outro aparelho', adicionarEspelho),
    itemMenu('mais', 'Adicionar servidor', () => abrirConfig('servidores')),
    el('div', { class: 'menu-sep' }),
    itemMenu('config', 'Configurações do servidor', () => abrirConfig('servidores', alvo ? alvo.id : 'local'), { dica: alvo ? alvo.nome : '' }),
    itemMenu('reiniciar', nomeReiniciar(alvo), () => reiniciarServidor(alvo ? alvo.id : 'local'), { desligado: alvo && alvo.id !== 'local' && !alvo.online }),
    alvo && alvo.id !== 'local' ? itemMenu('lixo', 'Remover ' + alvo.nome, () => removerServidor(alvo), { perigo: true }) : null].filter(Boolean));
  abrirMenu(ancora);
  const r0 = ancora.getBoundingClientRect();
  m.style.top = Math.max(8, Math.min(r0.bottom - m.offsetHeight, innerHeight - m.offsetHeight - 8)) + 'px';
  m._ancora = ancora;
  try {
    const u = await apiOk('/servidores/op', { servidor: 'local', op: 'uso', args: { sem_planos: true } });
    const d = (u.dias || [])[u.dias.length - 1] || {};
    hoje.textContent = `Hoje: ${plural(d.msgs, 'resposta', 'respostas')} · ${((d.tokens || 0) / 1000).toLocaleString('pt-BR', { maximumFractionDigits: 1 })} mil tokens` + (d.custo ? ` · US$ ${d.custo.toLocaleString('pt-BR', { minimumFractionDigits: 2, maximumFractionDigits: 2 })}` : '');
  } catch { hoje.textContent = ''; }
}

async function reiniciarServidor(sid) {
  const s = est.servidores.find(x => x.id === sid);
  if (!confirm(`Reiniciar o cérebro do ${s ? s.nome : 'servidor'}? As respostas em andamento param.`)) return;
  try { await apiOk('/servidores/reiniciar', { servidor: sid }); aviso('Reiniciando… volta em alguns segundos.'); } catch (e) { aviso(e.message); }
}

function mostrarVista(v) {
  if (v !== est.vista) $('#aviso').hidden = true;   // o aviso era da tela anterior
  est.vista = v;
  document.body.classList.remove('lista-aberta');   // no celular, o trilho e a lista fecham ao escolher uma tela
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
  enviarPara: (s, g, texto) => { abrirConversa(s, g); return enviar(texto); }, PLAT: ICONE_PLAT, atualizarServidores: () => carregarServidores() });

// ---------- configurações: página com navegação lateral, busca e linhas "título + descrição | controle" ----------

const SECOES = [
  { grupo: '', itens: [['geral', 'Geral', 'config'], ['aparencia', 'Aparência', 'aparencia'], ['notificacoes', 'Notificações', 'sino'], ['voz', 'Voz', 'mic'], ['teclado', 'Teclado', 'teclado']] },
  { grupo: 'Conta', itens: [['perfil', 'Perfil', 'perfil'], ['contas', 'Contas de IA', 'chave'], ['rede', 'Conta Gota', 'rede']] },
  { grupo: 'Gotas', itens: [['gotas', 'Suas gotas', 'gotas'], ['lembretes', 'Lembretes e rotinas', 'relogio']] },
  { grupo: 'Este computador', itens: [['dock', 'Dock de gotas', 'dock'], ['uso-pc', 'Uso do computador', 'cursor'], ['servidores', 'Servidores', 'servidor']] },
  { grupo: '', itens: [['novidades', 'Novidades e ajuda', 'ajuda']] },
];
const NOME_SECAO = Object.fromEntries(SECOES.flatMap(g => g.itens.map(([id, n]) => [id, n])));
const ABAS = { geral: abaGeral, aparencia: abaAparencia, notificacoes: abaNotificacoes, voz: abaVoz, teclado: abaTeclado, perfil: abaPerfil,
  contas: abaContas, rede: abaRede, gotas: abaGotas, lembretes: abaLembretes, dock: abaDock, 'uso-pc': abaUsoPc, servidores: abaServidores, novidades: abaNovidades };
const BUSCA_CONFIG = { geral: 'modo simples resumo semanal barra lateral telas fixadas sobre versão reiniciar', aparencia: 'aparência tema claro escuro cor destaque tamanho zoom fonte letra balões fundo preto animações densidade lista',
  notificacoes: 'notificação notificações avisos som prévia contador título', voz: 'voz ler em voz alta velocidade ditado idioma microfone falar',
  teclado: 'teclado atalhos enter enviar ctrl', perfil: 'nome perfil jeito de escrever estilo email', contas: 'claude chatgpt codex conta ia chave api openrouter gemini provedor login reserva gota reserva limite plano renovar',
  gotas: 'gota gotas nova cor roupa forma pelúcia papel pasta persona modelo', servidores: 'servidor vps parear qr convite reiniciar instalar celular computador remover aceitar conversas aparelhos',
  rede: 'conta gota entrar sair frase senha rede', lembretes: 'lembrete rotina alarme', dock: 'dock gotinha flutuante borda lado tamanho ocultar esconder',
  'uso-pc': 'uso do computador terminal aprovação permissão poderes', novidades: 'novidades ajuda changelog versão atalhos' };
/** Telas fora das configurações que a busca também acha (abre a tela). */
const BUSCA_TELAS = { cofre: ['Cofre', 'cadeado', 'cofre senha senhas pin 2fa código autenticador cartão login segredo chave guardar'],
  email: ['E-mail', 'email', 'email e-mail gmail outlook caixa de entrada conectar'], loja: ['Loja', 'loja', 'loja apps canais telegram habilidades integrações'] };
/** Seções leves (só linhas): entram na busca por linha. */
const BUSCA_LINHAS = ['geral', 'aparencia', 'notificacoes', 'voz', 'teclado', 'perfil', 'dock', 'uso-pc'];
const semAcento = t => String(t || '').normalize('NFD').replace(/[̀-ͯ]/g, '').toLowerCase();
/** Busca sem acento e pelo começo das palavras ("tema" não acha "sistema"); "notificacao" acha "notificações". */
function bateBusca(texto, qq) {
  if (!qq) return true;
  const t = ' ' + semAcento(texto).replace(/[^a-z0-9]+/g, ' ');
  const q = qq.replace(/[^a-z0-9]+/g, ' ').trim();
  if (!q) return false;
  return t.includes(' ' + q) || (q.length > 4 && t.includes(' ' + q.replace(/(oes|aes|ao|es|s)$/, '')));
}
const secoesQueBatem = qq => Object.keys(BUSCA_CONFIG).filter(id => bateBusca(NOME_SECAO[id] + ' ' + BUSCA_CONFIG[id], qq));
const telasQueBatem = qq => Object.keys(BUSCA_TELAS).filter(id => bateBusca(BUSCA_TELAS[id][0] + ' ' + BUSCA_TELAS[id][2], qq));
function abrirTelaDaBusca(id) { $('#busca-config').value = ''; $('#fechar-config').click(); mostrarVista(id); }

/** Navegação lateral. Com busca, mostra exatamente as seções (e telas) dos resultados. */
function desenharNavConfig(q = '', achadas = null) {
  const nav = $('#abas'); nav.replaceChildren();
  const qq = semAcento(q.trim());
  const ids = qq ? new Set(achadas || secoesQueBatem(qq)) : null;
  for (const g of SECOES) {
    const itens = g.itens.filter(([id]) => !ids || ids.has(id));
    if (!itens.length) continue;
    if (g.grupo) nav.append(el('div', { class: 'cfg-nav-grupo' }, g.grupo));
    for (const [id, n, ic] of itens) nav.append(el('button', { class: 'aba' + (est.aba === id && !qq ? ' ativa' : ''), 'data-aba': id, onclick: () => { $('#busca-config').value = ''; desenharNavConfig(); mostrarAba(id); } }, icone(ic, 16), el('span', {}, n)));
  }
  const telas = qq ? telasQueBatem(qq) : [];
  if (telas.length) {
    nav.append(el('div', { class: 'cfg-nav-grupo' }, 'Telas'));
    for (const id of telas) nav.append(el('button', { class: 'aba', onclick: () => abrirTelaDaBusca(id) }, icone(BUSCA_TELAS[id][1], 16), el('span', {}, BUSCA_TELAS[id][0])));
  }
  if (!nav.children.length) nav.append(el('p', { class: 'fraco pequeno', style: 'padding:6px 10px' }, 'Nada encontrado.'));
}

function abrirConfig(aba, extra) {
  $('#config').hidden = false; fecharMenu(); est.extraAba = extra;
  if (!ABAS[aba || est.aba]) est.aba = 'geral';
  $('#busca-config').value = '';
  desenharNavConfig();
  return mostrarAba(aba || est.aba);
}

async function mostrarAba(aba) {
  est.aba = ABAS[aba] ? aba : 'geral';
  for (const b of document.querySelectorAll('#abas .aba')) b.classList.toggle('ativa', b.dataset.aba === est.aba);
  const box = $('#conteudo-config');
  box.replaceChildren(el('p', { class: 'fraco' }, 'Carregando…'));
  try { box.replaceChildren(el('h1', { class: 'cfg-tit' }, NOME_SECAO[est.aba]), ...(await ABAS[est.aba]()).filter(Boolean)); box.scrollTop = 0; }
  catch (e) { if (e instanceof SemAcesso) return semAcesso(); box.replaceChildren(el('p', { class: 'erro-txt' }, e.message)); }
}

/** Busca: as seções e telas que tratam do assunto e, embaixo, as linhas que batem (das seções leves). */
let buscaCfgN = 0;
async function buscarConfig(q) {
  const qq = semAcento(q.trim());
  desenharNavConfig(q);
  if (!qq) return mostrarAba(est.aba);
  const n = ++buscaCfgN, box = $('#conteudo-config');
  const secoes = secoesQueBatem(qq), telas = telasQueBatem(qq);
  const out = [el('h1', { class: 'cfg-tit' }, 'Resultados')];
  const abrir = id => el('button', { class: 'secundario', onclick: () => { $('#busca-config').value = ''; desenharNavConfig(); mostrarAba(id); } }, 'Abrir');
  if (secoes.length || telas.length) out.push(el('h4', { class: 'cfg-sec' }, 'Seções'), el('div', { class: 'cfg-grupo' },
    ...secoes.map(id => opcao(NOME_SECAO[id], 'Configurações', abrir(id))),
    ...telas.map(id => opcao(BUSCA_TELAS[id][0], 'Abre a tela ' + BUSCA_TELAS[id][0], el('button', { class: 'secundario', onclick: () => abrirTelaDaBusca(id) }, 'Abrir')))));
  const comLinhas = [];
  for (const id of BUSCA_LINHAS) {
    let nos = [];
    try { nos = await ABAS[id](); } catch { continue; }
    if (n !== buscaCfgN) return;
    const linhas = [];
    for (const no of nos) if (no && no.querySelectorAll) for (const l of no.querySelectorAll('.opcao-linha')) if (bateBusca(l.textContent, qq)) linhas.push(l);
    if (linhas.length) { comLinhas.push(id); out.push(el('h4', { class: 'cfg-sec' }, NOME_SECAO[id]), el('div', { class: 'cfg-grupo' }, ...linhas)); }
  }
  if (out.length === 1) out.push(el('p', { class: 'fraco' }, `Nada sobre “${q.trim()}”.`));
  desenharNavConfig(q, [...new Set([...secoes, ...comLinhas])]);   // a lista lateral concorda com os resultados
  box.replaceChildren(...out);
}

/** Linha de opção no padrão das configurações: título e descrição à esquerda, controle à direita. */
function opcao(titulo, desc, controle) {
  return el('div', { class: 'opcao-linha' }, el('div', { class: 'opcao-txt' }, el('b', {}, titulo), desc ? el('small', {}, desc) : null), controle || null);
}
function alternador(ligado, aoMudar) {
  const i = el('input', { type: 'checkbox', class: 'alternador', role: 'switch' }); i.checked = !!ligado;
  i.addEventListener('change', () => aoMudar(i.checked));
  return i;
}
function escolha(opcoes, valor, aoMudar) {
  const s = el('select', { class: 'sel-cfg' }, ...opcoes.map(([v, n]) => el('option', { value: v, selected: String(v) === String(valor) }, n)));
  s.addEventListener('change', () => aoMudar(s.value));
  return s;
}
function faixa(min, max, passo, valor, fmt, aoMudar) {
  const r = el('input', { type: 'range', min, max, step: passo, value: valor, class: 'faixa-cfg' });
  const v = el('span', { class: 'faixa-valor' }, fmt(valor));
  r.addEventListener('input', () => { v.textContent = fmt(r.value); });
  r.addEventListener('change', () => aoMudar(Number(r.value)));
  return el('div', { class: 'faixa-caixa' }, r, v);
}
const grupo = (titulo, desc, ...linhas) => [titulo ? el('h4', { class: 'cfg-sec' }, titulo) : null, desc ? el('p', { class: 'cfg-desc' }, desc) : null,
  el('div', { class: 'cfg-grupo' }, ...linhas.flat().filter(Boolean))];

// preferências desta janela (ficam neste computador)
const PREFS_PADRAO = { tamanho: 100, acento: '#8b7cf6', baloes: 'gota', fundo: 'padrao', animacoes: true, densidade: 'normal',
  som: false, previa: true, contador: true, vozAuto: false, voz: '', velocidade: 1, ditado: 'pt-BR', enterEnvia: true };
const prefs = Object.assign({}, PREFS_PADRAO, ler('gota-prefs', {}));
function salvarPref(k, v) { prefs[k] = v; guardar('gota-prefs', prefs); aplicarPrefs(); }
function aplicarPrefs() {
  const b = document.body, r = document.documentElement.style;
  b.style.zoom = prefs.tamanho !== 100 ? prefs.tamanho / 100 : '';
  r.setProperty('--acento', prefs.acento);
  b.classList.toggle('baloes-neutros', prefs.baloes === 'neutro');
  b.classList.toggle('fundo-escuro', prefs.fundo === 'escuro');
  b.classList.toggle('fundo-preto', prefs.fundo === 'preto');
  b.classList.toggle('sem-animacao', !prefs.animacoes);
  b.classList.toggle('lista-compacta', prefs.densidade === 'compacta');
  b.classList.toggle('lista-confortavel', prefs.densidade === 'confortavel');
}
const ACENTOS = ['#8b7cf6', '#60a5fa', '#34d399', '#fbbf24', '#f87171', '#f472b6', '#a3a3a3', '#ececef'];

let somCtx = null;
function tocarSom() {
  try {
    somCtx = somCtx || new (window.AudioContext || window.webkitAudioContext)();
    const o = somCtx.createOscillator(), g = somCtx.createGain(), t = somCtx.currentTime;
    o.type = 'sine'; o.frequency.setValueAtTime(880, t); o.frequency.exponentialRampToValueAtTime(1320, t + 0.09);
    g.gain.setValueAtTime(0.0001, t); g.gain.exponentialRampToValueAtTime(0.12, t + 0.015); g.gain.exponentialRampToValueAtTime(0.0001, t + 0.28);
    o.connect(g).connect(somCtx.destination); o.start(t); o.stop(t + 0.3);
  } catch {}
}

async function abaGeral() {
  const c = await api('/config', {});
  const salvar = async extra => { try { await api('/config', extra); aviso('Salvo.'); } catch (e) { aviso(e.message); } };
  return [
    ...grupo('Jeito das gotas', '',
      opcao('Modo simples', 'Respostas com palavras simples, um passo por vez.', alternador(c.simples, v => salvar({ simples: v }))),
      opcao('Resumo da semana', 'Toda segunda, a gota principal manda um resumo do que aconteceu e do que vem pela frente.', alternador(c.semanal, v => salvar({ semanal: v })))),
    ...grupo('Barra lateral', '',
      opcao('Telas fixadas', 'Escolha quais telas ficam na barra da esquerda (as outras ficam em “Mais”).', el('button', { class: 'secundario', onclick: ev => { $('#config').hidden = true; menuMais({ currentTarget: $('#bt-mais') }); ev.stopPropagation(); } }, 'Escolher'))),
    ...grupo('Sobre', '',
      opcao('Gota para computador', `cérebro ${est.versao || '?'} · ${est.computador || ''}`, el('button', { class: 'secundario', onclick: () => mostrarAba('novidades') }, 'Novidades')),
      opcao('Reiniciar o cérebro', 'Resolve a maioria dos travamentos. As respostas em andamento param.', el('button', { class: 'secundario', onclick: () => reiniciarServidor('local') }, 'Reiniciar'))),
  ];
}

async function abaAparencia() {
  const cores = el('div', { class: 'acentos' }, ...ACENTOS.map(c => el('button', { class: 'acento' + (c === prefs.acento ? ' sel' : ''), style: `background:${c}`, title: c, 'aria-label': 'Cor ' + c,
    onclick: ev => { salvarPref('acento', c); for (const b of cores.children) b.classList.toggle('sel', b === ev.currentTarget); } })));
  return [
    ...grupo('Cores', '',
      opcao('Fundo', 'Grafite é o padrão. “Preto” economiza bateria em telas OLED.', escolha([['padrao', 'Grafite'], ['escuro', 'Grafite escuro'], ['preto', 'Preto']], prefs.fundo, v => salvarPref('fundo', v))),
      opcao('Cor de destaque', 'Selos de não lidas, seleção e detalhes. O botão principal continua claro.', cores),
      opcao('Seus balões', 'Na conversa, os seus balões ficam na cor da gota ou num cinza neutro.', escolha([['gota', 'Cor da gota'], ['neutro', 'Neutro']], prefs.baloes, v => salvarPref('baloes', v)))),
    ...grupo('Texto e espaço', '',
      opcao('Tamanho da interface', 'Texto e controles desta janela.', escolha([[90, '90%'], [100, '100%'], [110, '110%'], [125, '125%'], [140, '140%']], prefs.tamanho, v => salvarPref('tamanho', Number(v)))),
      opcao('Densidade da lista', 'Quanto espaço cada conversa ocupa na lista.', escolha([['compacta', 'Compacta'], ['normal', 'Normal'], ['confortavel', 'Confortável']], prefs.densidade, v => salvarPref('densidade', v)))),
    ...grupo('Movimento', '',
      opcao('Animações', 'Transições e as pelúcias se mexendo. Desligue se a janela ficar lenta.', alternador(prefs.animacoes, v => salvarPref('animacoes', v)))),
  ];
}

async function abaNotificacoes() {
  const perm = 'Notification' in window ? Notification.permission : 'indisponivel';
  const ctrl = perm === 'granted' ? el('span', { class: 'etiqueta verde' }, 'Ligadas') : perm === 'indisponivel' ? el('span', { class: 'fraco pequeno' }, 'Indisponível')
    : el('button', { class: 'secundario', onclick: async () => { const p = await Notification.requestPermission(); aviso(p === 'granted' ? 'Notificações ligadas.' : 'As notificações ficaram desligadas.'); mostrarAba('notificacoes'); } }, 'Ligar');
  return [
    ...grupo('Avisos do sistema', '',
      opcao('Notificações', 'Com a janela fechada ou em outra conversa, as respostas das gotas chegam como notificação.', ctrl),
      opcao('Mostrar o texto', 'A notificação traz o começo da resposta. Desligue para mostrar só “Nova mensagem”.', alternador(prefs.previa, v => salvarPref('previa', v))),
      opcao('Som', 'Um toque curto quando chega mensagem de uma gota que você não está vendo.', el('div', { class: 'linha', style: 'flex-wrap:nowrap' }, el('button', { class: 'link pequeno', onclick: tocarSom }, 'Ouvir'), alternador(prefs.som, v => salvarPref('som', v))))),
    ...grupo('Na janela', '',
      opcao('Contador no título', 'O título da janela mostra quantas mensagens não lidas há, como “(3) Gota”.', alternador(prefs.contador, v => { salvarPref('contador', v); desenharLista(); }))),
  ];
}

async function abaVoz() {
  const tem = 'speechSynthesis' in window;
  const vozes = tem ? speechSynthesis.getVoices().filter(v => /^(pt|en|es)/i.test(v.lang)) : [];
  if (tem && !vozes.length && !est.esperouVozes) { est.esperouVozes = true; speechSynthesis.onvoiceschanged = () => { if (est.aba === 'voz' && !$('#config').hidden) mostrarAba('voz'); }; }
  return [
    ...grupo('Ler em voz alta', tem ? '' : 'Este navegador não tem voz.',
      opcao('Ler as respostas sozinho', 'Na conversa aberta, cada resposta nova da gota é lida em voz alta.', alternador(prefs.vozAuto, v => salvarPref('vozAuto', v))),
      opcao('Voz', 'As vozes vêm do sistema.', escolha([['', 'Padrão do sistema'], ...vozes.map(v => [v.voiceURI, `${v.name} (${v.lang})`])], prefs.voz, v => salvarPref('voz', v))),
      opcao('Velocidade', '', faixa(0.6, 1.6, 0.1, prefs.velocidade, x => Number(x).toFixed(1) + '×', v => salvarPref('velocidade', v))),
      opcao('Testar', '', el('button', { class: 'secundario', disabled: !tem, onclick: () => lerEmVozAlta('Oi! Eu sou a Gota. É assim que eu leio as respostas.') }, 'Ouvir'))),
    ...grupo('Ditado', Reconhecedor ? '' : 'Este navegador não tem reconhecimento de voz: o botão de microfone não aparece.',
      opcao('Idioma do ditado', 'O microfone do compositor escreve neste idioma.', escolha([['pt-BR', 'Português (Brasil)'], ['pt-PT', 'Português (Portugal)'], ['en-US', 'English (US)'], ['es-ES', 'Español']], prefs.ditado, v => salvarPref('ditado', v)))),
  ];
}

async function abaTeclado() {
  const atalho = (teclas, desc) => opcao(desc, '', el('span', { class: 'teclas' }, ...teclas.map(t => el('kbd', {}, t))));
  return [
    ...grupo('Enviar', '',
      opcao('Enter envia a mensagem', 'Desligado: Enter quebra a linha e Ctrl+Enter envia.', alternador(prefs.enterEnvia, v => salvarPref('enterEnvia', v)))),
    ...grupo('Atalhos', '',
      atalho(['Ctrl', 'K'], 'Buscar uma conversa'), atalho(['Ctrl', ','], 'Abrir as configurações'), atalho(['Alt', '1…9'], 'Ir para a aba de conversa'),
      atalho([prefs.enterEnvia ? 'Shift' : 'Ctrl', 'Enter'], prefs.enterEnvia ? 'Quebrar a linha' : 'Enviar'), atalho(['Esc'], 'Fechar menus e janelas'),
      atalho(['Ctrl', 'V'], 'Colar uma imagem ou arquivo como anexo')),
  ];
}

async function abaPerfil() {
  const [c, cg] = await Promise.all([api('/config', {}), api('/contagota/estado', {}).catch(() => ({}))]);
  const salvar = async extra => { try { await api('/config', extra); aviso('Salvo.'); } catch (e) { aviso(e.message); } };
  const nome = el('input', { value: c.nome || '', maxlength: 40, placeholder: 'Ex.: Raphael', class: 'curto-cfg' });
  nome.addEventListener('change', () => { salvar({ nome: nome.value }); est.nome = nome.value.split(' ')[0]; });
  const estilo = el('textarea', { rows: 3, maxlength: 600, placeholder: 'Ex.: escrevo curto, sem emoji, trato todo mundo por você' }, c.estilo || '');
  estilo.addEventListener('change', () => salvar({ estilo: estilo.value }));
  return [
    ...grupo('Você', '',
      opcao('Como as gotas devem te chamar', 'Aparece nas saudações e nas mensagens.', nome),
      el('div', { class: 'opcao-linha empilha' }, el('div', { class: 'opcao-txt' }, el('b', {}, 'Seu jeito de escrever'), el('small', {}, 'As gotas escrevem rascunhos e respostas no seu estilo. Salva ao sair do campo.')), estilo)),
    ...grupo('Conta Gota', '',
      opcao(cg.configurada ? (cg.email || 'Conectada') : 'Fora da Conta Gota', cg.configurada ? `Este computador aparece como “${cg.nome_aparelho || est.computador}”.` : 'Entre para ver as gotas de todos os seus aparelhos juntas.',
        el('button', { class: 'secundario', onclick: () => mostrarAba('rede') }, cg.configurada ? 'Gerenciar' : 'Entrar'))),
  ];
}

async function abaDock() {
  const d = await api('/dock/config', {});
  if (!d.pc) return [el('p', { class: 'fraco' }, 'O dock é deste computador. No celular, ajuste em Configurações › Dock no app da Gota.')];
  const mudar = async m => { try { Object.assign(d, await api('/dock/config', { mudar: m })); aviso('Salvo. O dock muda em instantes.'); } catch (e) { aviso(e.message); } };
  const todas = conversas();
  let escolhidas = new Set(d.gotas.length ? d.gotas : todas.map(c => chave(c.s, c.g)));
  const linhasGotas = todas.map(c => opcao(c.nome, (c.local ? 'Este computador' : c.servidor_nome) + (c.papel ? ' · ' + c.papel : ''),
    alternador(escolhidas.has(chave(c.s, c.g)), v => {
      if (v) escolhidas.add(chave(c.s, c.g)); else escolhidas.delete(chave(c.s, c.g));
      if (!escolhidas.size) { aviso('Deixe pelo menos uma gota no dock.'); escolhidas.add(chave(c.s, c.g)); mostrarAba('dock'); return; }
      mudar({ gotas: escolhidas.size === todas.length ? [] : [...escolhidas] });
    })));
  for (const [i, l] of linhasGotas.entries()) l.prepend(bolinha(todas[i].cor, 28, todas[i].roupa, todas[i].forma));
  return [
    ...grupo('Comportamento', '',
      opcao('Mostrar o dock de gotas', 'As gotas ficam na borda da tela, prontas para uma conversa rápida (mini chat ao lado).', alternador(d.mostrar, v => mudar({ mostrar: v }))),
      opcao('Borda da tela', 'Você também pode arrastar o dock para a outra borda.', escolha([['direita', 'Direita'], ['esquerda', 'Esquerda']], d.lado, v => mudar({ lado: v }))),
      opcao('Altura na borda', 'Onde o dock fica, de cima (0%) a baixo (100%).', faixa(0, 100, 1, Math.round(d.altura * 100), x => x + '%', v => mudar({ altura: v / 100 }))),
      opcao('Tamanho do dock', '', faixa(70, 140, 5, d.tamanho, x => x + '%', v => mudar({ tamanho: v }))),
      opcao('Ocultar quando não estiver em uso', 'Depois de alguns segundos parado, o dock entra na borda e deixa só uma faixa fina. Leve o mouse até ela para mostrar.', alternador(d.ocultar, v => mudar({ ocultar: v }))),
      opcao('Gotas dos outros servidores', 'Mostra também as gotas do celular, da VPS… (as que estão online).', alternador(d.remotas, v => mudar({ remotas: v })))),
    ...grupo('Gotas no dock', 'No máximo 6 aparecem; as outras ficam no app.', ...linhasGotas),
  ];
}

async function abaUsoPc() {
  const s = await api('/servidor/config', {});
  const salvar = async m => { try { await api('/servidor/config', m); aviso('Salvo.'); } catch (e) { aviso(e.message); } };
  return [
    ...grupo('Poderes das gotas', '',
      opcao('Mesmos poderes do Terminal', 'As gotas do Claude e do Codex rodam neste computador como você: leem e criam arquivos, rodam programas e instalam coisas. Ações sem volta (enviar, apagar, pagar) elas confirmam antes.', null),
      opcao('Perguntar pela Gota quando o Claude do Terminal pedir permissão', 'Com a janela aberta (ou outro aparelho olhando), o pedido aparece aqui para Permitir ou Negar. Desligado: só no Terminal.', alternador(s.aprov_terminal !== false, v => salvar({ aprov_terminal: v })))),
    // "Aceitar conversas dos meus outros aparelhos" fica em Servidores, e "Gota reserva" em Contas de IA (um lugar só para cada)
    ...grupo('Veja também', '',
      opcao('Conversas de outros aparelhos', 'Em Servidores.', el('button', { class: 'secundario', onclick: () => mostrarAba('servidores') }, 'Abrir')),
      opcao('Gota reserva', 'Em Contas de IA.', el('button', { class: 'secundario', onclick: () => mostrarAba('contas') }, 'Abrir'))),
  ];
}

/** Contas que podem responder: assinaturas conectadas + provedores com chave. */
async function contasProntas() {
  const [c, p] = await Promise.all([api('/contas', {}).catch(() => ({})), api('/provedores', {}).catch(() => ({}))]);
  return (c.contas || []).filter(k => k.conectada).length + (p.provedores || []).filter(x => x.precisa_chave && x.pronto).length;
}

/** Gota reserva: só faz sentido com duas contas; com menos, aparece desligada e explica (a escolha fica guardada). */
function linhaReserva(s, prontas, aoMudar) {
  const pode = prontas >= 2;
  const alt = alternador(pode && s.reserva !== false, aoMudar);
  alt.disabled = !pode;
  return opcao('Gota reserva', 'Quando o plano chegar no limite, responder com outra conta conectada (e avisar no chat).'
    + (pode ? '' : prontas ? ' Precisa de mais uma conta conectada.' : ' Precisa de pelo menos duas contas conectadas.'), alt);
}

async function abaContas() {
  const [c, p, s] = await Promise.all([api('/contas', {}), api('/provedores', {}), api('/servidor/config', {}).catch(() => ({}))]);
  est.provedores = p.provedores || [];
  const out = [];
  const vencendo = (c.contas || []).filter(k => k.conectada && k.aviso);
  if (vencendo.length) out.push(avisoLogin(vencendo));
  out.push(...grupo('Assinaturas', 'As gotas do Claude e do Codex usam o seu próprio plano e rodam com os mesmos poderes do Terminal neste computador.',
    ...(c.contas || []).map(k => {
      const nomeP = k.provedor === 'claude' ? 'Claude' : 'ChatGPT (Codex)';
      const desc = el('span', {}, k.conectada ? `${k.email || 'Conectada'}${k.plano ? ' · plano ' + k.plano : ''}` : 'Não conectada', k.conectada ? linhaValidade(k) : null);
      return el('div', { class: 'opcao-linha' }, el('span', { class: 'ponto-status' + (k.conectada ? ' on' : '') }),
        el('div', { class: 'opcao-txt' }, el('b', {}, nomeP + (k.principal ? '' : ' · conta extra')), el('small', {}, desc)),
        el('div', { class: 'linha', style: 'flex-wrap:nowrap' },
          k.conectada && precisaRenovar(k) ? el('button', { class: k.aviso ? 'principal' : 'secundario', onclick: () => conectar('claude', 'local', k.id) }, 'Renovar por 1 ano') : null,
          !k.conectada ? el('button', { class: 'principal', onclick: () => conectar(k.provedor) }, 'Conectar') : null,
          !k.principal ? el('button', { class: 'secundario perigo-txt', onclick: async () => { if (confirm('Remover esta conta da Gota?')) { await api('/contas/remover', { id: k.id }); mostrarAba('contas'); } } }, 'Remover') : null));
    }),
    opcao('Adicionar outra conta', 'Para dividir o uso entre planos ou separar trabalho e pessoal.', el('div', { class: 'linha', style: 'flex-wrap:nowrap' },
      el('button', { class: 'secundario', onclick: () => conectar('claude') }, '+ Claude'), el('button', { class: 'secundario', onclick: () => conectar('codex') }, '+ ChatGPT')))));
  const prontas = (c.contas || []).filter(k => k.conectada).length + est.provedores.filter(x => x.precisa_chave && x.pronto).length;
  out.push(...grupo('Quando o plano acabar', '',
    linhaReserva(s, prontas, async v => { await api('/servidor/config', { reserva: v }); aviso(v ? 'Gota reserva ligada.' : 'Gota reserva desligada.'); })));
  out.push(...grupo('Chaves de API', 'Opcional: outros provedores pagos por uso.', ...est.provedores.filter(x => x.precisa_chave).map(pv => {
    const inp = el('input', { type: 'password', placeholder: pv.pronto ? '•••••• (salva)' : 'Cole a chave', autocomplete: 'off', class: 'curto-cfg' });
    return opcao(pv.nome, pv.pronto ? 'Chave salva neste computador.' : 'Sem chave.', el('div', { class: 'linha', style: 'flex-wrap:nowrap' }, inp,
      el('button', { class: 'secundario', onclick: async () => {
        try { await api('/provedores/chave', { provedor: pv.id, chave: inp.value }); aviso(inp.value ? 'Chave salva.' : 'Chave removida.'); inp.value = ''; mostrarAba('contas'); }
        catch (e) { aviso(e.message); }
      } }, 'Salvar')));
  })));
  return out;
}

/** Login de 1 ano: o Claude que ainda está no login normal (ou perto de vencer) ganha o botão "Renovar por 1 ano". */
const precisaRenovar = k => k.provedor === 'claude' && (k.login !== 'ano' || k.aviso);

/** "Login de 1 ano · vence 03/12/2027" ou "Login normal · vence 06/12" (+ dica de renovar por 1 ano). */
function linhaValidade(k) {
  if (!k.login_texto) return null;
  const cor = k.aviso ? 'erro-txt pequeno' : 'fraco pequeno';
  const falta = k.aviso && k.dias != null ? (k.dias < 0 ? ' · vencido' : k.dias === 0 ? ' · vence hoje' : (k.dias === 1 ? ' · falta 1 dia' : ` · faltam ${k.dias} dias`)) : '';
  return el('div', {}, el('div', { class: cor }, k.login_texto + falta),
    k.provedor === 'claude' && k.login === 'normal' && !k.aviso ? el('div', { class: 'fraco pequeno' }, 'Dica: renove por 1 ano para não precisar entrar de novo tão cedo.') : null);
}

function avisoLogin(l) {
  const txt = l.map(k => `${k.provedor === 'claude' ? 'Claude' : 'ChatGPT'}${k.email ? ' (' + k.email + ')' : ''}: ${k.dias < 0 ? 'venceu' : 'vence'} em ${k.vence_txt}`).join(' · ');
  return el('div', { class: 'cartao2', style: 'border:1px solid #f59e0b' }, el('b', {}, 'Renovar login'),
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
    prov === 'claude' && r.ano === false ? el('p', { class: 'fraco pequeno' }, 'O Claude Code daqui é antigo: este será o login normal (vence em algumas semanas). Atualize o Claude Code para o login de 1 ano.') : '',   // replaceChildren(null) escreve "null"
    r.url ? el('p', { class: 'pequeno' }, 'Não abriu? ', el('a', { href: r.url, onclick: ev => { ev.preventDefault(); abrir({ url: r.url }); } }, 'abra o login')) : '',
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
  return [...grupo('Gotas deste computador', 'Cada gota tem nome, cor, forma, jeito e conta de IA próprios. As visíveis aparecem nos seus outros aparelhos.',
    ...(r.gotas || []).map(g => {
      const l = opcao(g.nome + (g.papel ? ' · ' + g.papel : ''), ((est.provedores.find(x => x.id === g.provedor) || {}).nome || g.provedor) + (g.modelo ? ' · ' + g.modelo : '') + (g.pasta ? ' · pasta ' + g.pasta : '') + (g.visivel === false ? ' · escondida' : ''),
        el('button', { class: 'secundario', onclick: () => editarGota(g) }, 'Editar'));
      l.prepend(bolinha(g.cor, 34, g.roupa, g.forma));
      return l;
    }),
    opcao('Nova gota', 'Comece do zero ou de uma sugestão pronta.', el('button', { class: 'principal', onclick: () => editarGota(null) }, '+ Nova gota')))];
}

const NOMES_FORMA = { gota: 'Gota', nuvem: 'Nuvem', seixo: 'Seixo', fantasma: 'Fantasminha', 'agua-viva': 'Água-viva', polvo: 'Polvinho', circulo: 'Bolinha', estrela: 'Estrelinha' };
const NOMES_ROUPA = { auto: 'Da época', nenhuma: 'Nenhuma', chapeu: 'Chapéu de festa', oculos: 'Óculos escuros', oculos_grau: 'Óculos redondos', oculos_coracao: 'Óculos de coração', cartola: 'Cartola', bone: 'Boné', orelhas: 'Orelhas de gato', laco: 'Laço', gorro: 'Gorro', coroa: 'Coroa', fones: 'Fones', flor: 'Flor' };
/** "Da época (agora: Gorro)": a roupa que muda com o mês mostra o que está valendo, para não parecer igual ao Gorro. */
const nomeRoupa = k => k === 'auto' ? `Da época (agora: ${roupaEfetiva('auto') === 'nenhuma' ? 'nenhuma' : NOMES_ROUPA[roupaEfetiva('auto')] || 'nenhuma'})` : NOMES_ROUPA[k];
/** Nome do provedor sem parênteses duplos: "Claude (seu plano) · não conectado". */
const nomeProv = p => p.nome + (p.pronto ? '' : ' · não conectado');

async function editarGota(g, servidor = 'local') {
  if (!est.provedores.length) est.provedores = (await api('/provedores', {})).provedores || [];
  // gota nova: "Automático" (a conta que estiver conectada), como a 1ª gota; sem roupa (a "Da época" fica para quem escolher)
  const novo = !g; g = g || { nome: '', cor: 'roxo', provedor: 'auto', modelo: '', persona: '', visivel: true, roupa: 'nenhuma', forma: 'gota' };
  const nome = el('input', { value: g.nome, maxlength: 30, placeholder: 'Ex.: Master' });
  const papel = el('input', { value: g.papel || '', maxlength: 30, placeholder: 'Ex.: Líder, Pesquisa, Financeiro' });
  const pasta = el('input', { value: g.pasta || '', maxlength: 30, placeholder: 'Ex.: Trabalho (agrupa na lista)' });
  let cor = g.cor, forma = g.forma || 'gota', roupa = g.roupa || 'auto', mudou = false;
  const previa = el('canvas', { class: 'previa-gota' });
  const des = new Desenho(previa, { cor, roupa, forma });
  const cores_ = el('div', { class: 'cores' }), formas = el('div', { class: 'formas' });
  const desenharCores = () => { cores_.replaceChildren(...Object.keys(CORES).map(c => el('button', { class: 'cor' + (c === cor ? ' sel' : ''), title: c,
    style: `background:linear-gradient(135deg, ${CORES[c][0]}, ${CORES[c][1]})`, onclick: () => { cor = c; mudou = true; des.setCor(c); desenharCores(); desenharFormas(); } }))); };
  const desenharFormas = () => {   // cada forma aparece como uma pelúcia pequena, na cor escolhida
    for (const cv of formas.querySelectorAll('canvas')) cv._gota && cv._gota.parar();
    formas.replaceChildren(...Object.entries(NOMES_FORMA).map(([f, n]) => el('button', { class: 'forma-bt' + (f === forma ? ' sel' : ''), title: n, 'aria-label': n,
      onclick: () => { forma = f; mudou = true; des.setForma && des.setForma(f); des.splat(); desenharFormas(); } }, bolinha(cor, 36, 'nenhuma', f))));
  };
  desenharCores(); desenharFormas();
  const selRoupa = el('select', { onchange: () => { roupa = selRoupa.value; mudou = true; des.setRoupa(roupa); } }, ...Object.keys(NOMES_ROUPA).map(k => el('option', { value: k, selected: k === roupa }, nomeRoupa(k))));
  const prov = el('select', {}, ...est.provedores.map(p => el('option', { value: p.id, selected: p.id === g.provedor }, nomeProv(p))));
  const lista = el('datalist', { id: 'lista-modelos' });
  const modelo = el('input', { value: g.modelo || '', list: 'lista-modelos', placeholder: 'Padrão (deixe vazio)' });
  const carregarModelos = async () => {
    lista.replaceChildren();
    try { const r = await api('/modelos', { provedor: prov.value }); for (const m of r.modelos || []) if (m) lista.append(el('option', { value: m.id || m })); } catch {}
  };
  prov.addEventListener('change', carregarModelos); carregarModelos();
  const persona = el('textarea', { rows: 4, maxlength: 2000, placeholder: 'Ex.: cuida dos meus e-mails e da minha agenda; é direta e organizada' }, g.persona || '');
  const visivel = el('input', { type: 'checkbox' }); visivel.checked = g.visivel !== false;
  const msg = el('p', { class: 'erro-txt pequeno', role: 'alert' });
  for (const i of [nome, papel, pasta, prov, modelo, persona, visivel]) i.addEventListener(i.tagName === 'SELECT' || i.type === 'checkbox' ? 'change' : 'input', () => { mudou = true; });
  nome.addEventListener('input', () => { if (nome.value.trim()) { msg.textContent = ''; nome.removeAttribute('aria-invalid'); } });   // o erro "Dê um nome" some ao preencher
  const voltarLista = () => mostrarAba(servidor === 'local' ? 'gotas' : 'servidores');
  const btSalvar = el('button', { class: 'principal' }, 'Salvar');
  const salvar = async () => {
    const nm = nome.value.trim();
    if (!nm) { msg.textContent = 'Dê um nome para a gota.'; nome.setAttribute('aria-invalid', 'true'); nome.focus(); return; }
    // nome repetido: avisa (duas gotas com o mesmo nome se confundem na lista e nas abas)
    const doServ = (est.servidores.find(s => s.id === servidor) || {}).gotas || [];
    const igual = doServ.find(x => x.id !== g.id && semAcento(x.nome).trim() === semAcento(nm));
    if (igual && !await confirmar('Já existe uma gota com esse nome', `Já existe uma gota chamada “${igual.nome}”${servidor === 'local' ? ' neste computador' : ''}. Salvar assim mesmo? Dá para diferenciar pelo papel ou pela cor.`, 'Salvar assim mesmo')) { nome.focus(); return; }
    const gota = { id: g.id, nome: nm, cor, provedor: prov.value, modelo: modelo.value, persona: persona.value, visivel: visivel.checked, roupa, conta: g.conta, forma, papel: papel.value, pasta: pasta.value };
    btSalvar.disabled = true;
    try {
      let salva = null;
      if (servidor === 'local') { const r = await api('/gotas/salvar', { gota }); if (r.erro) throw new Error(r.erro); salva = r.gota; }
      else salva = (await apiOk('/servidores/op', { servidor, op: 'gota_salvar', args: { gota } })).gota;
      mudou = false;
      await carregarServidores(); carregarPersonas();
      if (novo && salva && salva.id && convDe(servidor, salva.id)) {   // gota nova: abre a conversa com ela
        $('#config').hidden = true;
        aviso(`Gota ${salva.nome} criada.`);
        abrirConversa(servidor, salva.id);
        return;
      }
      aviso(novo ? `Gota ${nm} criada.` : 'Gota salva.');
      voltarLista();
    } catch (e) { msg.textContent = /[.!?)]$/.test(e.message) ? e.message : e.message + '.'; }
    finally { btSalvar.disabled = false; }
  };
  btSalvar.addEventListener('click', salvar);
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
    nome.value = n; papel.value = pp; persona.value = txt; cor = c; forma = f; mudou = true; msg.textContent = ''; des.setCor(c); des.setForma(f); des.splat(); desenharCores(); desenharFormas();
  } }, bolinha(c, 34, 'nenhuma', f), el('span', {}, el('b', {}, n + ' · ' + pp), el('small', {}, txt))))) : null;
  const voltar = async () => {   // Voltar com mudanças: pergunta antes de descartar
    if (mudou && !await confirmar('Descartar as mudanças?', novo ? 'A gota nova ainda não foi salva.' : `As mudanças em ${g.nome} ainda não foram salvas.`, 'Descartar', true)) return;
    voltarLista();
  };
  $('#conteudo-config').replaceChildren(el('h3', {}, novo ? 'Nova gota' : 'Editar ' + g.nome),
    novo ? el('details', { class: 'sugestoes-caixa' }, el('summary', {}, 'Começar de uma sugestão pronta'), sugestoes) : '',
    el('div', { class: 'editor-gota' }, previa, el('div', { style: 'flex:1;min-width:0' },
      el('label', {}, 'Nome', nome), el('label', {}, 'Papel (aparece ao lado do nome)', papel), el('label', {}, 'Pasta', pasta))),
    el('label', {}, 'Cor'), cores_, el('label', {}, 'Forma'), formas, el('label', {}, 'Roupa', selRoupa),
    el('label', {}, 'Conta de IA', prov), el('label', {}, 'Modelo', modelo, lista), el('label', {}, 'Personalidade e foco', persona),
    el('label', {}, visivel, 'Aparece na lista e para os outros aparelhos'),
    el('div', { class: 'linha editor-pe' }, msg,
      btSalvar,
      el('button', { class: 'link', onclick: voltar }, 'Voltar'),
      !novo && servidor === 'local' ? el('button', { class: 'perigo', style: 'margin-left:auto', onclick: async () => {
        if (!await confirmar(`Apagar a gota ${g.nome}?`, 'A conversa dela também some.', 'Apagar', true)) return;
        try { await api('/gotas/apagar', { id: g.id }); localStorage.removeItem('gota-hist-' + g.id); await carregarServidores(); mostrarAba('gotas'); }
        catch (e) { msg.textContent = e.message; }
      } }, 'Apagar') : null));
  nome.focus();
}

/** Servidores: este computador (nome, aceitar conversas), parear, convite para VPS e os outros servidores da conta. */
async function abaServidores() {
  const [eu, lista] = await Promise.all([api('/servidor/estado', {}), api('/servidores', {})]);
  est.servidores = lista.servidores || est.servidores;
  const out = [];
  const nomeEu = el('input', { value: eu.nome || '', maxlength: 60, class: 'curto-cfg' });
  nomeEu.addEventListener('change', async () => { await api('/servidor/config', { nome: nomeEu.value }); aviso('Nome salvo.'); carregarServidores(); });
  out.push(...grupo('Este computador', '',
    el('div', { class: 'opcao-linha' }, el('span', { class: 'ponto-status' + (eu.na_conta && eu.ligada ? ' on' : '') }),
      el('div', { class: 'opcao-txt' }, el('b', {}, 'Estado'), el('small', {}, eu.na_conta ? `${eu.ligada ? 'Servidor ligado' : 'Rede desligada'} · cérebro ${eu.versao} · ${(eu.olhando || 0) === 1 ? '1 aparelho olhando' : (eu.olhando || 0) + ' aparelhos olhando'} agora` : 'Fora da Conta Gota: entre em Conta Gota ou pareie com o celular (abaixo).'),
        eu.erro ? el('small', { class: 'erro-txt' }, eu.erro) : null),
      el('button', { class: 'secundario', onclick: () => reiniciarServidor('local') }, 'Reiniciar')),
    opcao('Nome na conta', 'Como este computador aparece nos seus outros aparelhos.', nomeEu),
    opcao('Aceitar conversas dos meus outros aparelhos', 'O celular e os outros servidores da sua Conta Gota podem conversar com as gotas daqui.', alternador(eu.aceita !== false, v => api('/servidor/config', { aceita: v }).then(() => aviso('Salvo.')).catch(e => aviso(e.message))))));
  if (!eu.na_conta) {
    const qrBox = el('div', { class: 'qr' });
    out.push(...grupo('Parear com o celular', 'No app da Gota no celular: Servidores › + Adicionar servidor › Ler QR. O código vale 2 minutos.',
      opcao('Mostrar o QR', '', el('button', { class: 'principal', onclick: () => mostrarQr(qrBox) }, 'Mostrar QR'))), qrBox);
    return out;
  }
  const foco = est.extraAba && est.extraAba !== 'local' ? est.extraAba : null;
  const linhas = [];
  for (const s of est.servidores.filter(x => x.id !== 'local')) {
    const det = el('div', { class: 'serv-det' });
    const v2 = s.v >= 2;
    const plat = (s.servidor || {}).plataforma;
    const l = el('div', { class: 'opcao-linha' + (foco === s.id ? ' foco' : '') }, el('span', { class: 'ponto-status' + (s.online ? ' on' : '') }),
      el('span', { class: 'serv-ic' }, icone(ICONE_PLAT[plat] || 'rede', 18)),
      el('div', { class: 'opcao-txt' }, el('b', {}, s.nome), el('small', {}, s.trancado ? 'Usa outra frase de segurança' : v2 ? `${s.online ? 'Online' : 'Offline'} · cérebro ${(s.servidor || {}).versao || '?'} · ${nGotas((s.gotas || []).length)}` + ((s.servidor || {}).aceita === false ? ' · não aceita conversas' : '')
        : s.na_rede ? 'Versão antiga: só pedidos (atualize a Gota de lá)' : 'Entrou na conta, mas ainda não ligou a rede de gotas (um login sem gotas, ou a Gota de lá está fechada)')),
      v2 && s.online ? el('button', { class: 'secundario', onclick: () => det.childElementCount ? det.replaceChildren() : configServidor(s, det) }, 'Configurar') : null,
      el('button', { class: 'redondo', title: 'Mais', onclick: ev => { const b = ev.currentTarget; menuEm(b, [
        v2 && s.online ? itemMenu('reiniciar', 'Reiniciar', () => reiniciarServidor(s.id)) : null,
        itemMenu('lixo', 'Tirar da conta', () => removerServidor(s), { perigo: true })]);
        const m = $('#menu-flutuante'); m.style.left = Math.max(8, b.getBoundingClientRect().right - m.offsetWidth) + 'px'; } }, icone('mais-h', 16)));   // abre para dentro do modal
    linhas.push(l, det);
    if (foco === s.id) {
      if (v2 && s.online) configServidor(s, det);
      setTimeout(() => l.scrollIntoView({ block: 'start', behavior: 'smooth' }), 150);   // veio do menu "Configurações do servidor"
    }
  }
  if (!linhas.length) linhas.push(opcao('Nenhum outro servidor ainda', 'Adicione o celular, uma VPS ou outro computador.', null));
  out.push(...grupo('Seus servidores', '', ...linhas));
  // adicionar servidor
  const cod = el('input', { placeholder: 'ABCD-… ou gota://parear…', autocomplete: 'off', class: 'curto-cfg' });
  const nomeNovo = el('input', { placeholder: 'Ex.: VPS', maxlength: 60, class: 'curto-cfg' });
  const cmd = el('div', { class: 'serv-det' });
  out.push(...grupo('Adicionar servidor', '',
    opcao('Já tem a Gota instalada lá', 'Rode “gota servidor parear” no servidor e cole o código que aparece embaixo do QR.', el('div', { class: 'linha', style: 'flex-wrap:nowrap' }, cod, el('button', { class: 'principal', onclick: async () => {
      try { const r = await apiOk('/servidores/parear', { codigo: cod.value }); aviso(r.aviso || 'Pronto!'); cod.value = ''; setTimeout(carregarServidores, 4000); }
      catch (e) { aviso(e.message); }
    } }, 'Adicionar'))),
    opcao('Servidor novo (VPS ou outro Linux)', 'Gere um convite e cole o comando no terminal de lá (vale 15 minutos).', el('div', { class: 'linha', style: 'flex-wrap:nowrap' }, nomeNovo, el('button', { class: 'secundario', onclick: async () => {
      try {
        const r = await apiOk('/servidores/convite', { nome: nomeNovo.value || 'Servidor' });
        cmd.replaceChildren(el('pre', { class: 'comando' }, r.comando), el('div', { class: 'linha' },
          el('button', { class: 'secundario', onclick: () => navigator.clipboard.writeText(r.comando).then(() => aviso('Comando copiado.')) }, 'Copiar'),
          el('span', { class: 'fraco pequeno' }, 'Já tem a Gota lá? Use: ' + r.comando_local)));
      } catch (e) { aviso(e.message); }
    } }, 'Gerar convite'))), cmd));
  return out;
}

async function removerServidor(s) {
  if (!confirm(`Tirar o ${s.nome} da sua Conta Gota? Para voltar, será preciso parear de novo.`)) return;
  try { await apiOk('/servidores/remover', { servidor: s.id }); await carregarServidores(); if (!$('#config').hidden && est.aba === 'servidores') mostrarAba('servidores'); aviso(s.nome + ' saiu da conta.'); }
  catch (e) { aviso(e.message); }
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
      ...(cts.contas || []).map(k => el('div', { class: 'linha' }, el('span', { style: 'flex:1' }, (k.provedor === 'claude' ? 'Claude' : 'ChatGPT') + (k.principal ? '' : ' (extra)') + ': ' + (k.conectada ? (k.email || 'conectada') : 'não conectada'),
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
    // Entrar, Criar conta ou Esqueci a senha (a frase de segurança prova quem é: a Conta Gota não tem e-mail de recuperação)
    const modo = est.modoConta || 'entrar';
    const trocar = m => { est.modoConta = m; mostrarAba('rede'); };
    const email = el('input', { type: 'email', autocomplete: 'username', class: 'curto-cfg', value: est.emailConta || '', required: true });
    const senha = el('input', { type: 'password', autocomplete: modo === 'entrar' ? 'current-password' : 'new-password', class: 'curto-cfg', required: true, minlength: modo === 'entrar' ? null : 8 });
    const senha2 = el('input', { type: 'password', autocomplete: 'new-password', class: 'curto-cfg' });
    const frase = el('input', { type: 'password', autocomplete: 'off', class: 'curto-cfg', required: true, minlength: 8 });
    const frase2 = el('input', { type: 'password', autocomplete: 'off', class: 'curto-cfg' });
    const nomeAp = el('input', { value: est.computador || '', maxlength: 60, class: 'curto-cfg' });
    const msg = el('p', { class: 'erro-txt pequeno', role: 'status' });
    const NOMES = { entrar: 'Entrar', criar: 'Criar conta', recuperar: 'Criar senha nova' };
    const bt = el('button', { class: 'principal', type: 'submit' }, NOMES[modo]);
    const erro = t => { msg.className = 'erro-txt pequeno'; msg.textContent = t; };
    email.addEventListener('input', () => { est.emailConta = email.value; });
    const form = el('form', { class: 'form-conta', novalidate: true });
    form.addEventListener('submit', async ev => {
      ev.preventDefault();
      if (!email.value.trim() || !senha.value) return erro(modo === 'recuperar' ? 'Preencha o e-mail e a senha nova.' : 'Preencha o e-mail e a senha.');
      if (frase.value.length < 8) return erro('A frase de segurança tem pelo menos 8 caracteres.');
      if (modo !== 'entrar' && senha.value.length < 8) return erro('A senha precisa de pelo menos 8 caracteres.');
      if (modo === 'recuperar' && senha.value !== senha2.value) return erro('As duas senhas novas não são iguais.');
      if (modo === 'criar' && frase.value !== frase2.value) return erro('As duas frases de segurança não são iguais.');
      if (modo === 'criar' && frase.value === senha.value) return erro('Use uma frase de segurança diferente da senha da conta.');
      bt.disabled = true; msg.className = 'fraco pequeno';
      msg.textContent = modo === 'criar' ? 'Criando a conta…' : modo === 'recuperar' ? 'Conferindo a frase…' : 'Entrando e conferindo a frase…';
      try {
        const r = await api('/contagota/entrar', { modo, email: email.value, senha: senha.value, frase: frase.value, nome_aparelho: nomeAp.value });
        if (r.erro) return erro(r.erro);
        est.modoConta = 'entrar';
        aviso(modo === 'criar' ? 'Pronto: conta criada, e este computador já está nela.' : modo === 'recuperar' ? 'Pronto: senha nova criada, e este computador entrou na Conta Gota.' : 'Pronto: este computador entrou na Conta Gota.');
        await carregarServidores(); mostrarAba('rede');
      } catch (e) { erro(e.message); } finally { bt.disabled = false; }
    });
    const abas = el('div', { class: 'seg-conta', role: 'tablist' }, ...[['entrar', 'Entrar'], ['criar', 'Criar conta']].map(([m, n]) =>
      el('button', { type: 'button', role: 'tab', 'aria-selected': String(modo === m || (m === 'entrar' && modo === 'recuperar')), class: 'seg' + (modo === m || (m === 'entrar' && modo === 'recuperar') ? ' ativo' : ''), onclick: () => trocar(m) }, n)));
    const DESC = {
      entrar: 'Use a mesma Conta Gota e a mesma frase de segurança do app no celular. Assim as gotas de todos os seus aparelhos aparecem juntas, com a conversa completa (tudo trancado com a frase).',
      criar: 'São duas senhas: a senha da conta (para entrar) e a frase de segurança, que tranca as suas gotas antes de saírem deste computador. Anote a frase em lugar seguro: ela vai ser pedida em cada aparelho novo, e sem ela não dá para abrir o que está na nuvem, nem pela Gota.',
      recuperar: 'Com a sua frase de segurança dá para criar uma senha nova. Os outros aparelhos vão pedir para entrar de novo. Esqueceu a frase também? Veja-a num aparelho que ainda está na conta (no celular: Conta Gota › Ver minha frase).',
    };
    const linhas = modo === 'recuperar'
      ? [opcao('E-mail', '', email), opcao('Frase de segurança', 'A mesma dos seus aparelhos.', frase), opcao('Senha nova', 'Pelo menos 8 caracteres.', senha), opcao('Repita a senha nova', '', senha2)]
      : [opcao('E-mail', '', email), opcao('Senha da Conta Gota', modo === 'criar' ? 'Pelo menos 8 caracteres.' : '', senha),
        opcao('Frase de segurança', modo === 'criar' ? 'Pelo menos 8 caracteres e diferente da senha. Nunca sai dos seus aparelhos.' : 'Nunca sai dos seus aparelhos.', frase),
        modo === 'criar' ? opcao('Repita a frase', '', frase2) : null];
    form.append(...grupo(modo === 'recuperar' ? 'Esqueci a senha' : '', DESC[modo], ...linhas, opcao('Nome deste computador', '', nomeAp),
      opcao('', '', el('div', { class: 'linha' }, msg, bt))).filter(Boolean));
    return [modo === 'recuperar' ? el('button', { class: 'link', type: 'button', onclick: () => trocar('entrar') }, '‹ Voltar para Entrar') : abas, form,
      modo === 'entrar' ? el('p', { class: 'pequeno' }, el('button', { class: 'link', type: 'button', onclick: () => trocar('recuperar') }, 'Esqueci a senha')) : null,
      el('p', { class: 'fraco pequeno' }, 'Sem senha por perto? Em Servidores, mostre o QR e leia com o app do celular.')];
  }
  return grupo('Conta', '',
    el('div', { class: 'opcao-linha' }, el('span', { class: 'ponto-status' + (s.ligada ? ' on' : '') }), el('div', { class: 'opcao-txt' }, el('b', {}, s.email || 'Conta Gota'),
      el('small', {}, `${s.ligada ? 'Na rede' : 'Rede desligada'} · este computador: ${s.nome_aparelho || ''}`), s.erro ? el('small', { class: 'erro-txt' }, s.erro) : null),
      el('button', { class: 'secundario perigo-txt', onclick: async () => { if (confirm('Sair da Conta Gota neste computador? As gotas daqui saem da rede.')) { await api('/contagota/sair', {}); await carregarServidores(); mostrarAba('rede'); } } }, 'Sair')),
    opcao('Servidores', 'Veja e configure cada aparelho da conta.', el('button', { class: 'secundario', onclick: () => mostrarAba('servidores') }, 'Abrir')));
}

async function abaLembretes() {
  const r = await api('/lembretes', {});
  const l = r.lembretes || [];
  return grupo('', 'Para criar, peça para uma gota (“me lembra amanhã às 9 de…”) ou monte um fluxo na tela Fluxos.',
    ...(l.length ? l.map(x => { const o = opcao(x.texto, x.descricao || '', el('button', { class: 'secundario perigo-txt', onclick: async () => { await api('/lembretes/apagar', { id: x.id }); mostrarAba('lembretes'); } }, 'Apagar'));
      o.prepend(el('span', { class: 'serv-ic' }, icone(x.tarefa ? 'refazer' : 'relogio', 18))); return o; })
      : [opcao('Nenhum lembrete ou rotina', '', el('button', { class: 'secundario', onclick: () => { $('#config').hidden = true; mostrarVista('fluxos'); } }, 'Abrir Fluxos'))]));
}

async function abaNovidades() {
  const it = (ic, t, d) => { const o = opcao(t, d, null); o.prepend(el('span', { class: 'serv-ic' }, icone(ic, 18))); return o; };
  return [...grupo('Nesta versão', '',
    it('cadeado', 'Cofre', 'Senhas, logins, cartões, chaves e códigos 2FA trancados no aparelho, com PIN. As gotas usam sem ver o valor, e você aprova cada uso.'),
    it('servidor', 'Cofre central', 'Escolha se cada servidor tem o seu cofre ou se todos usam o cofre de um servidor só, e compartilhe item por item.'),
    it('loja', 'Canais', 'Fale com uma gota pelo Telegram (Loja › Canais), só nos chats que você vincular com um código.'),
    it('biblioteca', 'Habilidades', 'Instale habilidades por link, arquivo ou texto, com prévia antes, e ligue em cada gota.'),
    it('emoji', 'Ações nas mensagens', 'Reagir, responder, encaminhar para outra gota, fixar, refazer a resposta e apagar. No “+” do compositor: habilidade, pergunta à parte e nova conversa.'),
    it('config', 'Configurações novas', 'Navegação lateral com busca, Aparência, Notificações, Voz, Teclado, Perfil, Dock e Uso do computador.'),
    it('servidor', 'Servidores no trilho', 'O avatar embaixo da barra abre os servidores, com estado, reiniciar e remover, e os anéis mostram o uso de cada plano.'),
    it('fluxos', 'Fluxos', 'Canvas com nós e setas, seleção múltipla, desfazer, copiar e colar.'),
    it('gotas', 'Pelúcias', 'Pelo de verdade, desenhado pela própria Gota, em 8 formas.')),
  ...grupo('Ajuda rápida', '',
    opcao('Enviar e anexar', 'Enter envia, Shift+Enter quebra a linha. Arraste ou cole arquivos na conversa para anexar.', null),
    opcao('Terminal', '“gota servidor” mostra o estado deste servidor; “gota servidor parear” mostra um QR para outro aparelho.', null),
    opcao('Atalhos', 'Ctrl+K busca uma conversa, Ctrl+, abre as configurações, Esc fecha.', el('button', { class: 'secundario', onclick: () => mostrarAba('teclado') }, 'Ver todos')))];
}

// ---------- início ----------

async function carregarBasico() {
  const [p, c, pl] = await Promise.all([api('/provedores', {}), api('/config', {}).catch(() => ({})), api('/pilulas', {}).catch(() => ({})), carregarPersonas()]);
  est.provedores = p.provedores || [];
  est.nome = (c.nome || '').split(' ')[0];
  const PC = new Set(['organizar', 'ideias', 'uso', 'semana']);
  est.pilulas = (pl.pilulas || []).filter(x => PC.has(x.id) || (x.texto && !/notifica|maos|mãos|print/i.test(x.texto) && !x.acao));
}

/** Personalidade de cada gota daqui (a saudação de uma conversa vazia mostra o jeito dela). */
async function carregarPersonas() {
  try { est.personas = Object.fromEntries(((await api('/gotas', {})).gotas || []).filter(g => g.persona).map(g => [g.id, g.persona])); } catch {}
}

function semAcesso() {
  sessionStorage.removeItem('gota-token');
  $('#app').hidden = true; $('#config').hidden = true; $('#sem-acesso').hidden = false;
  new Desenho($('#gota-sem-acesso'), { cor: 'azul' });
}

async function iniciar() {
  // a chave chega em #t=… (gota-abrir, gotinha, instalador): sai do endereço antes de tudo, para não ir ao histórico,
  // e fica só nesta janela (sessionStorage some ao fechar). Quem abre de novo pelo atalho recebe a chave de novo.
  const h = new URLSearchParams(location.hash.slice(1));
  if (location.hash) history.replaceState(null, '', location.pathname);
  try { localStorage.removeItem('gota-token'); } catch {}   // versões antigas guardavam para sempre
  if (h.get('t')) sessionStorage.setItem('gota-token', h.get('t'));
  aplicarPrefs();
  $('#busca-cfg-ic').append(icone('busca', 15));
  for (const [id, ic] of [['nova-conversa', 'nova'], ['anexar', 'clipe'], ['mais-comp', 'mais-c'], ['fechar-config', 'fechar'], ['abrir-lista', 'menu'], ['abrir-lista2', 'menu']])
    $('#' + id).append(icone(ic, ic === 'clipe' ? 20 : 18));
  $('#bt-mais .ic').append(icone('mais', 20)); $('#bt-config .ic').append(icone('config', 20));
  for (const id of ['bt-mais', 'bt-config']) { const b = $('#' + id); b.dataset.dica = b.title; b.setAttribute('aria-label', b.title); b.removeAttribute('title'); }
  if (Reconhecedor) { const m = el('button', { id: 'ditar', type: 'button', class: 'redondo r38', title: 'Ditar (fale e eu escrevo)' }, icone('mic', 18)); $('#enviar').before(m); m.addEventListener('click', ditar); }
  $('#enviar').append(icone('enviar', 20));
  const pedida = (h.get('conversa') || '').split('/');   // do mini chat do dock: abrir direto nessa conversa
  est.token = sessionStorage.getItem('gota-token') || '';
  if (!est.token) return semAcesso();
  est.abas = ler('gota-abas', []); est.cfgConv = ler('gota-cfg-conversas', {});
  try {
    const p = await api('/plataforma', {});
    est.versao = p.versao; est.computador = p.computador;
    await Promise.all([carregarBasico(), carregarServidores()]);
  } catch (e) {
    if (e instanceof SemAcesso) return semAcesso();
    document.body.replaceChildren(el('div', { class: 'centro-vazio', style: 'padding-top:20vh' }, el('h2', {}, 'A Gota está ligando…'), el('p', { class: 'fraco' }, e.message)));
    setTimeout(() => location.reload(), 4000);
    return;
  }
  $('#app').hidden = false;
  desenharTrilho();
  if (pedida.length === 2 && convDe(pedida[0], pedida[1])) est.atual = { s: pedida[0], g: pedida[1] };
  if (est.atual) abrirConversa(est.atual.s, est.atual.g);
  addEventListener('hashchange', () => {   // a janela já aberta recebe o pedido do dock pelo #
    const x = new URLSearchParams(location.hash.slice(1)), c = (x.get('conversa') || '').split('/');
    if (location.hash) history.replaceState(null, '', location.pathname);
    if (x.get('t') && x.get('t') !== est.token) { est.token = x.get('t'); sessionStorage.setItem('gota-token', est.token); }
    if (c.length === 2 && convDe(c[0], c[1])) abrirConversa(c[0], c[1]);
  });
  ouvirEventos();
  atualizarRemotos();
  atualizarUsoTrilho(); setInterval(atualizarUsoTrilho, 5 * 60 * 1000);
  setInterval(() => carregarServidores().then(atualizarRemotos).catch(() => {}), 30000);
  setInterval(() => { if (!document.hidden && est.vista === 'gotas') desenharCab(); }, 1500);   // a gota volta de "feliz" para "parada"
  desenharCartaoIA();
}

/** Sem nenhuma conta de IA: um cartão "Conecte sua IA" em cima da conversa (em vez de abrir as Configurações sozinhas).
 *  "Agora não" esconde até a janela ser aberta de novo. */
function desenharCartaoIA() {
  const box = $('#cartao-ia'); if (!box) return;
  const falta = est.provedores.length && !est.provedores.some(p => p.pronto) && !sessionStorage.getItem('gota-ia-depois');
  box.hidden = !falta;
  if (!falta) { box.replaceChildren(); return; }
  box.replaceChildren(el('span', { class: 'serv-ic' }, icone('chave', 18)),
    el('div', { class: 'opcao-txt' }, el('b', {}, 'Conecte sua IA'), el('small', {}, 'As gotas precisam de uma conta do Claude ou do ChatGPT para responder. Leva menos de um minuto.')),
    el('button', { class: 'principal', onclick: () => abrirConfig('contas') }, 'Conectar agora'),
    el('button', { class: 'link', onclick: () => { sessionStorage.setItem('gota-ia-depois', '1'); desenharCartaoIA(); } }, 'Agora não'));
}

// ---------- ligações da tela ----------

$('#form-msg').addEventListener('submit', ev => {
  ev.preventDefault();
  const c = convAtual();
  if (c && est.ocupada[chave(c.s, c.g)] && c.v >= 2) { api('/servidores/parar', { servidor: c.s, gota: c.g }).catch(e => aviso(e.message)); return; }
  let t = $('#texto').value;
  if (t.length > MAX_TEXTO) { aviso(`A mensagem tem ${t.length.toLocaleString('pt-BR')} caracteres; o máximo é ${MAX_TEXTO.toLocaleString('pt-BR')}. Divida em partes ou anexe como arquivo.`); return; }
  $('#texto').value = ''; ajustarTexto();
  if (est.citacao && t.trim()) { t = '> ' + est.citacao + '\n\n' + t; est.citacao = ''; const q = $('#citacao-resp'); if (q) q.remove(); }
  if (est.habilidade && t.trim()) {   // habilidade só nesta mensagem: a instrução vai junto, mas o chat mostra só o seu texto
    const h = est.habilidade; est.habilidade = null; desenharHabilidade();
    return enviar(t + `\n\n(Para esta resposta, use a habilidade "${h.nome}": ${h.texto})`, t);
  }
  enviar(t);
});
const MAX_TEXTO = 12000;   // o cérebro aceita um pouco mais (citação e habilidade vão junto); passou disso, avisa em vez de cortar
function ajustarTexto() {
  const t = $('#texto'), n = t.value.length, cont = $('#contador');
  t.style.height = 'auto'; t.style.height = Math.min(t.scrollHeight, 140) + 'px';
  cont.hidden = n < MAX_TEXTO * 0.8;
  cont.textContent = n.toLocaleString('pt-BR') + ' / ' + MAX_TEXTO.toLocaleString('pt-BR');
  cont.classList.toggle('erro-txt', n > MAX_TEXTO);
  prontoParaEnviar();
}
$('#texto').addEventListener('input', ajustarTexto);
$('#texto').addEventListener('keydown', ev => { if (ev.key === 'Enter' && !ev.isComposing && (prefs.enterEnvia ? !ev.shiftKey : (ev.ctrlKey || ev.metaKey))) { ev.preventDefault(); if ($('#texto').value.trim() || est.anexos.length) $('#form-msg').requestSubmit(); } });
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
  if (!await confirmar('Começar uma conversa nova?', `${c.nome} esquece o contexto desta conversa. A memória de longo prazo continua, e as mensagens antigas continuam aqui para você ler.`, 'Nova conversa')) return;
  try { if (c.v >= 2) await apiOk('/servidores/nova', { servidor: c.s, gota: c.g }); else { guardar('gota-hist-v1-' + chave(c.s, c.g), []); est.conv[chave(c.s, c.g)] = []; desenharMensagens(true); } }
  catch (e) { aviso(e.message); }
});
$('#sel-modelo').addEventListener('change', salvarCfgConv);
$('#sel-esforco').addEventListener('change', salvarCfgConv);
$('#bt-config').addEventListener('click', () => abrirConfig());
$('#bt-mais').addEventListener('click', menuMais);
$('#servidor-menu').addEventListener('click', menuServidores);
$('#bt-servidor').addEventListener('click', menuServidorTrilho);
$('#nova-gota').addEventListener('click', async () => { await abrirConfig('gotas'); editarGota(null); });
for (const id of ['#abrir-lista', '#abrir-lista2']) $(id).addEventListener('click', () => document.body.classList.toggle('lista-aberta'));
$('#busca').addEventListener('input', ev => { est.busca = ev.target.value; desenharLista(); });
for (const b of document.querySelectorAll('.filtro')) b.addEventListener('click', () => {
  est.filtro = b.dataset.filtro;
  for (const x of document.querySelectorAll('.filtro')) x.classList.toggle('ativo', x === b);
  desenharLista();
});
$('#fechar-config').addEventListener('click', () => {
  $('#config').hidden = true;
  carregarServidores().then(() => { desenharCab(); desenharMensagens(false); }).catch(() => {});
  api('/provedores', {}).then(p => { est.provedores = p.provedores || est.provedores; desenharCartaoIA(); }).catch(() => {});
});
$('#config').addEventListener('click', ev => { if (ev.target.id === 'config') $('#fechar-config').click(); });
let buscaCfgT = 0;
$('#busca-config').addEventListener('input', ev => { clearTimeout(buscaCfgT); buscaCfgT = setTimeout(() => buscarConfig(ev.target.value), 180); });
document.addEventListener('click', ev => { const m = $('#menu-flutuante'); if (!m.hidden && !m.contains(ev.target) && !ev.target.closest('#bt-mais, #servidor-menu, #bt-servidor') && !(m._ancora && m._ancora.contains(ev.target))) fecharMenu(); });
document.addEventListener('keydown', ev => {
  if (ev.key === 'Escape') { if (!$('#menu-flutuante').hidden) fecharMenu(); else if (!$('#config').hidden) $('#fechar-config').click(); else document.body.classList.remove('lista-aberta'); }
  if ((ev.ctrlKey || ev.metaKey) && ev.key === ',') { ev.preventDefault(); abrirConfig(); }
  if (ev.altKey && /^[1-9]$/.test(ev.key) && est.abas[Number(ev.key) - 1]) { ev.preventDefault(); const a = est.abas[Number(ev.key) - 1]; abrirConversa(a.s, a.g); }
  if ((ev.ctrlKey || ev.metaKey) && ev.key.toLowerCase() === 'k') { ev.preventDefault(); document.body.classList.add('lista-aberta'); $('#busca').focus(); }
});

iniciar();

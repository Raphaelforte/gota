// A gotinha flutuante do computador: o mesmo personagem do celular, numa janela transparente sempre por cima.
// Dois jeitos (pelo #modo= do endereço):
//  - dock (padrão): as gotas empilhadas na borda da tela. A janela (flutuante.py) manda a lista e avisa:
//    window.gotinha.dock(lista, passo), .chat(aberto, chave), .lado(-1|1, parede), .solta(s), .toque(i), .carinho(i), .tonta()
//  - chat: o mini chat de uma gota (de qualquer servidor) ao lado do dock, sem abrir o app.
//    Para falar com a janela, a página troca o título ("gota:fechar:N", "gota:app:N"); o flutuante.py ouve.
import { Gota, PARADO, PENSANDO, FELIZ, PRECISA, cores, hex } from './gota-desenho.js';
import { el, textoRico } from './rico.js';

const h = new URLSearchParams(location.hash.slice(1));
const token = h.get('t') || '';

async function api(rota, corpo = {}, sinal) {
  const r = await fetch(rota, { method: 'POST', headers: { 'Authorization': 'Bearer ' + token, 'Content-Type': 'application/json' }, body: JSON.stringify(corpo), signal: sinal, cache: 'no-store' });
  let j = {};
  try { j = await r.json(); } catch {}
  if (!r.ok || j.erro) throw new Error(j.erro || `Erro ${r.status}`);
  return j;
}
const dormir = ms => new Promise(r => setTimeout(r, ms));
const sono = () => { const hr = new Date().getHours(); return hr >= 23 || hr < 6 ? 0.6 : 0; };

/** Ouve os eventos do cérebro (os dos outros servidores chegam embrulhados no tipo "remoto") → fn(servidor, evento). */
async function ouvir(fn, espectador, vivo = () => true) {
  let seq = -1;
  while (vivo()) {
    try {
      const r = await api('/eventos', { desde: seq, esperar: 25, espectador });
      const primeira = seq < 0; seq = r.seq;
      if (!vivo()) return;
      for (const e of r.eventos || []) {
        if (primeira && e.tipo !== 'aprovar') continue;
        if (e.tipo === 'remoto') { if (e.ev) fn(e.servidor, e.ev, e); }
        else fn('local', e, e);
      }
    } catch { await dormir(3000); }
  }
}

if (h.get('modo') === 'chat') miniChat(); else dock();

// ---------------------------------------------------------------- dock

function dock() {
  document.body.classList.add('modo-dock');
  const caixa = document.getElementById('dock');
  let lado = Number(h.get('lado') || 1), chatAberto = false, chaveAberta = null, solta = false, passo = 66;
  let pw = h.has('parede') ? Number(h.get('parede')) : NaN;
  let itens = [];      // {k, s, g, nome, cv, gota, nl, ocupada, desde, aprov:Set}
  let assinatura = '';

  function criar(x) {
    const cv = el('canvas', { class: 'gota-dock' });
    caixa.append(cv);
    const gota = new Gota(cv, { cor: x.cor, roupa: x.roupa, forma: x.forma });
    return { k: x.s + '/' + x.g, s: x.s, g: x.g, nome: x.nome, cv, gota, nl: Number(x.nao_lidas) || 0, ocupada: false, desde: 0, aprov: new Set() };
  }

  function montar(lista) {
    const nova = lista.map(x => x.s + '/' + x.g).join('|');
    if (nova !== assinatura) {
      const velhos = new Map(itens.map(i => [i.k, i]));
      itens = lista.map(x => {
        const v = velhos.get(x.s + '/' + x.g);
        if (v) { velhos.delete(v.k); return v; }
        return criar(x);
      });
      for (const v of velhos.values()) { v.gota.parar(); v.cv.remove(); }
      assinatura = nova;
      itens.forEach(i => caixa.append(i.cv));   // na ordem da lista
    }
    const tam = window.innerWidth || 96;
    itens.forEach((it, n) => {
      const x = lista[n];
      it.nome = x.nome;
      it.gota.setCor(x.cor); it.gota.setRoupa(x.roupa); it.gota.setForma(x.forma);
      // o número do cérebro vale para as daqui; das outras, fica o maior (o aviso pode chegar antes da lista)
      if (x.nao_lidas !== undefined) it.nl = it.s === 'local' ? Number(x.nao_lidas) || 0 : Math.max(it.nl, Number(x.nao_lidas) || 0);
      if (chatAberto && chaveAberta === it.k) it.nl = 0;
      Object.assign(it.cv.style, { top: (n * passo) + 'px', height: tam + 'px' });
    });
    encaixar(); atualizar();
  }

  const parede = () => Number.isNaN(pw) ? (window.innerWidth || 96) / 2 : pw;   // grudada: o corpo estica até a borda da tela
  function encaixar() {
    for (const it of itens) {
      if (solta) it.gota.setEncaixe(0, lado, NaN);
      else if (chatAberto) it.gota.setEncaixe(it.k === chaveAberta || !chaveAberta ? 0.35 : 0.6, lado, NaN);
      else it.gota.setEncaixe(1, lado, parede());
    }
  }

  function atualizar() {
    for (const it of itens) {
      if (it.ocupada && Date.now() - it.desde > 15 * 60000) it.ocupada = false;
      it.gota.setEstado(it.aprov.size ? PRECISA : it.ocupada ? PENSANDO : it.gota.est === FELIZ ? FELIZ : PARADO);
      it.gota.setAnel(it.nl);
      it.gota.setSono(sono());
    }
  }

  const achar = (s, g) => itens.find(i => i.s === s && i.g === g) || null;

  function evento(s, e) {
    let it = e.gota ? achar(s, e.gota) : null;
    switch (e.tipo) {
      case 'trabalho': if (it && e.origem !== 'terminal') { it.ocupada = true; it.desde = Date.now(); } break;
      case 'pronto': if (it) { it.ocupada = false; it.gota.setEstado(FELIZ); } break;
      case 'conversa': {
        const m = e.msg || {};
        if (!it || m.de !== 'ela') break;
        it.ocupada = false;
        if (!(chatAberto && chaveAberta === it.k)) { it.nl++; it.gota.splat(); }
        break;
      }
      case 'lida': if (it) it.nl = 0; break;
      case 'aprovar': (it || itens.find(i => i.s === s) || itens[0])?.aprov.add(s + ':' + e.id); break;
      case 'aprovado': for (const i of itens) i.aprov.delete(s + ':' + e.id); break;
    }
    atualizar();
  }

  // antes da janela mandar a lista (ou sem ela): uma gota só, com a cor da primeira gota visível, como sempre foi
  async function inicial() {
    try {
      const l = (await api('/gotas')).gotas.filter(x => x.visivel !== false);
      if (!assinatura && l.length) montar([{ s: 'local', g: l[0].id, nome: l[0].nome, cor: l[0].cor, roupa: l[0].roupa, forma: l[0].forma }]);
    } catch {}
  }
  montar([{ s: 'local', g: 'gota', nome: 'Gota', cor: 'azul', roupa: 'auto', forma: 'gota' }]);
  assinatura = '';   // a lista de verdade substitui esta
  inicial();

  const it = i => itens[Math.max(0, Math.min(itens.length - 1, Number(i) || 0))];
  window.gotinha = {
    dock(lista, p) { if (p) passo = p; if (Array.isArray(lista) && lista.length) montar(lista); },
    chat(aberto, chave) {
      chatAberto = !!aberto; chaveAberta = aberto ? (chave || null) : null;
      for (const x of itens) {
        if (aberto && chave && x.k === chave) { x.nl = 0; x.gota.splat(); }   // as do app completo zeram pelo aviso "lida" do cérebro
        if (aberto && !chave) x.aprov.clear();
      }
      encaixar(); atualizar();
    },
    lado(l, p) { lado = l; if (p !== undefined) pw = p; encaixar(); itens.forEach(x => x.gota.splat()); },
    solta(s) { solta = !!s; encaixar(); itens.forEach(x => x.gota.splat()); },
    toque(i) { it(i)?.gota.splat(); },
    carinho(i) { it(i)?.gota.carinho(); },
    tonta() { itens.forEach(x => x.gota.tonta()); },
  };
  setInterval(atualizar, 2000);
  ouvir(evento, true);
}

// ---------------------------------------------------------------- mini chat

function miniChat() {
  document.body.classList.add('modo-chat');
  let geracao = 0;
  const avisar = (() => { let n = 0; return acao => { document.title = `gota:${acao}:${++n}`; }; })();
  document.addEventListener('keydown', ev => { if (ev.key === 'Escape') avisar('fechar'); });
  window.addEventListener('hashchange', () => iniciar(new URLSearchParams(location.hash.slice(1))));
  iniciar(h);

  function iniciar(p) {
    const minha = ++geracao, vivo = () => minha === geracao;
    const s = p.get('s') || 'local', gid = p.get('g') || 'gota';
    const local = s === 'local';
    let msgs = [], ocupada = false, estado = '', info = { nome: p.get('nome') || 'Gota', cor: p.get('cor') || 'azul', roupa: p.get('roupa') || 'auto', forma: p.get('forma') || 'gota' };
    let servNome = p.get('servidor_nome') || '';
    const pendentes = [];   // mensagens minhas que ainda não voltaram do cérebro (para não aparecerem duas vezes)
    const aprov = new Map();

    for (const c of document.querySelectorAll('#chat canvas')) c._gota && c._gota.parar();
    const av = el('canvas', { class: 'av' });
    const nome = el('b', {}, info.nome), sub = el('small', {});
    const lista = el('div', { class: 'msgs' });
    const cartoes = el('div', { class: 'cartoes' });
    const campo = el('textarea', { rows: 1, placeholder: 'Escreva para ' + info.nome + '…' });
    const enviar = el('button', { class: 'enviar', title: 'Enviar', onclick: () => mandar() }, '➤');
    const painel = el('div', { class: 'painel' },
      el('div', { class: 'topo' }, av, el('div', { class: 'nomes' }, nome, sub),
        el('button', { class: 'bt', title: 'Abrir no app da Gota', onclick: () => avisar('app') }, '⤢'),
        el('button', { class: 'bt', title: 'Fechar (Esc)', onclick: () => avisar('fechar') }, '✕')),
      lista, cartoes,
      el('div', { class: 'baixo' }, campo, enviar));
    document.getElementById('chat').replaceChildren(painel);
    const des = new Gota(av, { cor: info.cor, roupa: info.roupa, forma: info.forma, mini: true });
    av._gota = des;

    campo.addEventListener('keydown', ev => { if (ev.key === 'Enter' && !ev.shiftKey && !ev.isComposing) { ev.preventDefault(); mandar(); } });
    campo.addEventListener('input', () => { campo.style.height = 'auto'; campo.style.height = Math.min(campo.scrollHeight, 120) + 'px'; });
    setTimeout(() => campo.focus(), 60);

    const limpo = t => String(t || '').replace(/\[\[[\s\S]*?\]\]/g, '').trim();
    function desenhar(rolar = true) {
      const perto = lista.scrollHeight - lista.scrollTop - lista.clientHeight < 80;
      lista.replaceChildren();
      if (!msgs.length && !ocupada) lista.append(el('p', { class: 'vazio' }, `Oi! Aqui é a ${info.nome}. Em que posso ajudar?`));
      for (const m of msgs) {
        if (m.de === 'sistema') { lista.append(el('div', { class: 'sistema' }, '— ' + m.texto + ' —')); continue; }
        const b = el('div', { class: 'msg ' + (m.de === 'eu' ? 'eu' : 'ela') + (m.pendente ? ' pendente' : '') });
        if (m.titulo) b.append(el('b', {}, m.titulo), '\n');
        b.append(m.de === 'eu' ? String(m.texto || '') : textoRico(limpo(m.texto)));
        lista.append(b);
      }
      if (ocupada) lista.append(el('div', { class: 'msg ela digitando' }, estado ? el('small', {}, estado) : el('span', { class: 'pontos' }, el('i'), el('i'), el('i'))));
      if (rolar || perto) lista.scrollTop = lista.scrollHeight;
    }
    function cabecalho() {
      nome.textContent = info.nome;
      sub.textContent = (local ? '' : '🌐 ' + (servNome || 'outro servidor') + ' · ') + (ocupada ? 'pensando…' : 'online');
      des.setCor(info.cor); des.setRoupa(info.roupa); des.setForma(info.forma);
      des.setEstado(aprov.size ? PRECISA : ocupada ? PENSANDO : des.est === FELIZ ? FELIZ : PARADO);
      const c = cores(info.cor);
      document.documentElement.style.setProperty('--c1', hex(c[0])); document.documentElement.style.setProperty('--c2', hex(c[1]));
    }
    const lida = () => api(local ? '/conversas/lida' : '/servidores/lida', { servidor: s, gota: gid }).catch(() => {});

    function desenharCartoes() {
      cartoes.replaceChildren(...[...aprov.values()].map(a => el('div', { class: 'aprovar' },
        el('b', {}, '✋ ' + info.nome + ' pede sua permissão'), el('div', {}, a.texto || ''), a.detalhe ? el('code', {}, a.detalhe) : null,
        el('div', { class: 'linha' },
          el('button', { onclick: () => responder(a, 'negar') }, 'Negar'),
          el('button', { class: 'sim', onclick: () => responder(a, 'permitir') }, 'Permitir')))));
    }
    async function responder(a, r) {
      aprov.delete(a.id); desenharCartoes(); cabecalho();
      try { local ? await api('/aprovacao', { id: a.id, resposta: r }) : await api('/servidores/aprovar', { servidor: s, id: a.id, resposta: r }); } catch {}
    }

    async function carregar() {
      try {
        const r = local ? await api('/conversas/historico', { gota: gid, limite: 40 }) : await api('/servidores/historico', { servidor: s, gota: gid, limite: 40 });
        if (!vivo()) return;
        msgs = (r.mensagens || []).filter(m => m.de !== 'sistema' || m.texto);
      } catch (e) {
        if (!vivo()) return;
        msgs = [{ de: 'sistema', texto: 'Não consegui abrir a conversa: ' + e.message }];
      }
      desenhar(); lida();
    }
    async function dados() {
      try {
        const r = local ? await api('/gotas') : await api('/servidores/gotas', { servidor: s });   // também mantém os avisos do outro servidor chegando
        const g = (r.gotas || []).find(x => x.id === gid);
        if (g && vivo()) { info = { nome: g.nome || info.nome, cor: g.cor || info.cor, roupa: g.roupa || info.roupa, forma: g.forma || info.forma }; if (g.ocupada) ocupada = true; cabecalho(); }
      } catch {}
    }

    async function mandar() {
      const texto = campo.value.trim();
      if (!texto) return;
      campo.value = ''; campo.style.height = 'auto';
      const m = { de: 'eu', texto, t: Date.now() / 1000, pendente: true };
      msgs.push(m); pendentes.push(m); ocupada = true; estado = '';
      desenhar(); cabecalho();
      try { await api('/servidores/enviar', { servidor: s, gota: gid, texto }); }
      catch (e) {
        if (!vivo()) return;
        m.pendente = false; ocupada = false;
        msgs.push({ de: 'sistema', texto: 'Não consegui enviar: ' + e.message });
        desenhar(); cabecalho();
      }
    }

    function evento(sv, e) {
      if (sv !== s || !vivo()) return;
      if (e.tipo === 'aprovado') { if (aprov.delete(e.id)) { desenharCartoes(); cabecalho(); } return; }
      if (e.gota !== gid) return;
      switch (e.tipo) {
        case 'conversa': {
          const m = e.msg; if (!m || msgs.some(x => x.id && x.id === m.id)) return;
          if (m.de === 'eu') {
            const i = pendentes.findIndex(x => x.texto === m.texto || x.texto === m.mostrar);
            if (i >= 0) { Object.assign(pendentes[i], m, { pendente: false }); pendentes.splice(i, 1); desenhar(false); return; }
          }
          msgs.push(m);
          if (m.de === 'ela') { ocupada = false; estado = ''; des.setEstado(FELIZ); lida(); }
          desenhar(m.de === 'eu'); cabecalho();
          return;
        }
        case 'trabalho': if (e.origem !== 'terminal') { ocupada = true; estado = e.texto && e.texto !== 'Pensando…' ? e.texto : ''; } break;
        case 'parcial': if (e.texto) { ocupada = true; estado = String(e.texto).slice(-140); } break;
        case 'pronto': estado = ''; if (e.origem === 'remoto' || e.origem === 'rotina' || e.origem === 'rede') ocupada = false; break;
        case 'aprovar': aprov.set(e.id, e); desenharCartoes(); break;
        default: return;
      }
      desenhar(false); cabecalho();
    }

    cabecalho(); desenhar();
    dados(); carregar();
    ouvir(evento, false, vivo);
    (async () => { while (vivo()) { await dormir(60000); if (vivo()) dados(); } })();
    (async () => { while (vivo()) { await dormir(1500); if (vivo()) cabecalho(); } })();   // a gota volta de "feliz" para "parada"
  }
}


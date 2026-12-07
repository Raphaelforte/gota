// Ações das mensagens e do compositor, iguais na janela do computador (cerebro/app) e na Gota na web (conta/web):
// barra ao passar o mouse (reagir, responder, "…"), menu "…" (responder, copiar, reagir, ouvir, encaminhar, fixar,
// refazer, apagar), reações, faixa de fixadas, citação, menu "+" do compositor (anexar, habilidade, pergunta à parte,
// ditar, nova conversa) e o painel da pergunta à parte. Tudo vai para o servidor da gota pela operação v2 "msg",
// "habilidades", "pergunta" e "pergunta_estado"; quem usa passa como falar com ele (ctx.op).
//
// ctx: { el, icone, textoRico, aviso, semMarcas, bolinha, est, atual(), conversas(), lista(k), ocupada(k),
//        op(servidor, op, args), enviarPara(servidor, gota, texto), enviar(texto, mostrar), aplicarMsg(k, id, msg),
//        parteEm(), novaConversa(), verLoja?(), ditar?(), lerEmVozAlta?(t) }
// Conversa (c): { s: servidor, g: gota, nome, v, cor, roupa, forma, local?, servidor_nome? }.  Chave: "s/g".

export const REACOES = ['👍', '❤️', '😂', '🎉', '🙏', '👀', '✅', '🔥'];

export function criarAcoesMsg(x) {
  const { el, icone } = x;
  const $ = s => document.querySelector(s);
  const chave = c => c.s + '/' + c.g;
  const v2 = c => c && c.v >= 2;
  const real = (c, m) => v2(c) && !m.antiga && !String(m.id || '').startsWith('erro-');
  const esperar = ms => new Promise(r => setTimeout(r, ms));
  const antiga = e => /desconhecida/.test(e.message) ? 'O servidor dessa gota é de uma versão antiga: atualize a Gota lá.' : e.message;
  const est = x.est;
  /** Mensagem de erro como frase: começa com maiúscula e termina com ponto. */
  const frase = t => { t = String(t || 'Algo deu errado').trim(); t = t.charAt(0).toUpperCase() + t.slice(1); return /[.!?)]$/.test(t) ? t : t + '.'; };

  function fecharMenu() { const m = $('#menu-flutuante'); m.hidden = true; m._ancora = null; }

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
    const px = lado === 'cima' ? r.left : Math.min(r.left, innerWidth - m.offsetWidth - 8);
    m.style.left = Math.max(8, Math.min(px, innerWidth - m.offsetWidth - 8)) + 'px';
    let y = lado === 'cima' ? r.top - m.offsetHeight - 6 : r.bottom + 4;
    if (y + m.offsetHeight > innerHeight - 8) y = r.top - m.offsetHeight - 4;
    m.style.top = Math.max(8, y) + 'px';
    m._ancora = ancora;
  }

  /** Barra que aparece ao passar o mouse numa mensagem: reagir, responder e "…" (todas as ações). */
  function acoesMsg(m, c, l, i) {
    const bt = (ic, dica, fn) => el('button', { type: 'button', title: dica, 'aria-label': dica, onclick: ev => { ev.stopPropagation(); fn(ev); } }, icone(ic, 15));
    return el('span', { class: 'msg-acoes' },
      real(c, m) ? bt('emoji', 'Reagir', ev => menuReagir(ev.currentTarget, m, c)) : null,
      bt('responder', 'Responder', () => citar(x.semMarcas(m.texto || ''))),
      bt('mais-h', 'Mais ações', ev => menuMsg(ev.currentTarget, m, c, l, i)));
  }

  /** O "…" da mensagem: responder, copiar, reagir, ouvir, encaminhar, fixar, refazer e apagar. */
  function menuMsg(ancora, m, c, l, i) {
    const texto = x.semMarcas(m.texto || '');
    const ok = real(c, m);
    const ultimaDela = m.de === 'ela' && l && i === l.length - 1;
    const pedido = ultimaDela ? [...l.slice(0, i)].reverse().find(y => y.de === 'eu') : null;
    menuEm(ancora, [
      itemMenu('responder', 'Responder', () => citar(texto)),
      itemMenu('copiar', 'Copiar mensagem', async () => { try { await navigator.clipboard.writeText(texto); x.aviso('Copiado.'); } catch { x.aviso('Não deu para copiar.'); } }),
      m.de === 'eu' ? itemMenu('editar', 'Editar e reenviar', () => editarReenviar(texto)) : null,
      ok ? itemMenu('emoji', 'Reagir', () => menuReagir(ancora, m, c), { sub: true }) : null,
      'speechSynthesis' in window ? itemMenu('ouvir', 'Ler em voz alta', () => lerEmVozAlta(texto)) : null,
      itemMenu('encaminhar', 'Encaminhar para outra gota', () => menuEncaminhar(ancora, m, c), { sub: true }),
      el('div', { class: 'menu-sep' }),
      ok ? itemMenu('fixar', m.fixada ? 'Desafixar' : 'Fixar', () => mudarMsg(c, m, 'fixar', !m.fixada)) : null,
      pedido && v2(c) ? itemMenu('refazer', 'Refazer resposta', () => refazer(c, m, pedido), { desligado: !!x.ocupada(chave(c)) }) : null,
      ok ? el('div', { class: 'menu-sep' }) : null,
      ok ? itemMenu('lixo', 'Apagar', async () => { if (confirm('Apagar esta mensagem da conversa? Some em todos os aparelhos.')) await mudarMsg(c, m, 'apagar'); }, { perigo: true }) : null,
    ]);
  }

  /** Editar e reenviar: o texto da sua mensagem volta para o compositor, para mudar e mandar de novo. */
  function editarReenviar(texto) {
    const t = $('#texto');
    t.value = texto; t.dispatchEvent(new Event('input'));
    t.focus(); t.setSelectionRange(t.value.length, t.value.length);
  }

  function menuReagir(ancora, m, c) {
    const minhas = m.reacoes || [];
    menuEm(ancora, [el('div', { class: 'reagir-linha' }, ...REACOES.map(e => el('button', { class: 'reagir-bt' + (minhas.includes(e) ? ' sel' : ''), title: 'Reagir com ' + e,
      onclick: ev => { ev.stopPropagation(); fecharMenu(); mudarMsg(c, m, 'reagir', e); } }, e)))]);
  }

  function menuEncaminhar(ancora, m, c) {
    const alvos = x.conversas().filter(y => y.v >= 2 && !(y.s === c.s && y.g === c.g));
    menuEm(ancora, [el('div', { class: 'menu-tit' }, 'Encaminhar para'),
      ...alvos.slice(0, 30).map(y => el('button', { class: 'menu-linha', onclick: async ev => {
        ev.stopPropagation(); fecharMenu();
        const quem = m.de === 'eu' ? 'você' : c.nome;
        const texto = `Encaminhado da conversa com ${c.nome} (${quem} escreveu):\n\n` + x.semMarcas(m.texto || '').split('\n').map(t => '> ' + t).join('\n');
        try { await x.enviarPara(y.s, y.g, texto); x.aviso('Encaminhado para ' + y.nome + '.'); }
        catch (e) { x.aviso(e.message); }
      } }, x.bolinha(y.cor, 20, y.roupa, y.forma), el('span', { class: 'menu-txt' }, y.nome), el('small', { class: 'menu-dica' }, y.local ? '' : (y.servidor_nome || '')))),
      alvos.length ? null : el('p', { class: 'fraco pequeno', style: 'padding:6px 10px' }, 'Nenhuma outra gota com conversa completa.')]);
  }

  /** Reagir, fixar ou apagar no servidor da gota (o evento "msg" atualiza os outros aparelhos). */
  async function mudarMsg(c, m, acao, valor) {
    try {
      const r = await x.op(c.s, 'msg', { gota: c.g, id: m.id, acao, valor });
      x.aplicarMsg(chave(c), m.id, r.apagada ? null : r.msg);
      if (acao === 'fixar') x.aviso(valor ? 'Mensagem fixada.' : 'Mensagem desafixada.');
    } catch (e) { x.aviso(antiga(e)); }
  }

  /** Refazer: apaga a última resposta e o pedido dela e manda o pedido de novo. */
  async function refazer(c, resp, pedido) {
    try {
      await x.op(c.s, 'msg', { gota: c.g, id: resp.id, acao: 'apagar' });
      await x.op(c.s, 'msg', { gota: c.g, id: pedido.id, acao: 'apagar' });
      x.aplicarMsg(chave(c), resp.id, null); x.aplicarMsg(chave(c), pedido.id, null);
      x.enviar('Responda de novo, de outro jeito, a este pedido:\n\n' + pedido.texto, pedido.texto);
    } catch (e) { x.aviso(antiga(e)); }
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
    const curto = m => x.semMarcas(m.texto).replace(/[*_`#>]+/g, '').replace(/\s+/g, ' ').trim();
    b.replaceChildren(...[icone('fixar', 14), el('button', { class: 'fixadas-txt', onclick: () => irPara(ult.id) }, el('b', {}, fx.length > 1 ? `${fx.length} fixadas` : 'Fixada'), ' ', curto(ult).slice(0, 140)),
      fx.length > 1 ? el('button', { class: 'link pequeno', onclick: ev => menuEm(ev.currentTarget, fx.slice().reverse().map(m => itemMenu('fixar', curto(m).slice(0, 60), () => irPara(m.id)))) }, 'Ver todas') : null].filter(Boolean));
  }

  function irPara(id) {
    const e = $('#mensagens').querySelector(`[data-id="${CSS.escape(id)}"]`);
    if (!e) { x.aviso('Essa mensagem é mais antiga: carregue as anteriores.'); return; }
    e.scrollIntoView({ block: 'center', behavior: 'smooth' });
    e.classList.add('piscar'); setTimeout(() => e.classList.remove('piscar'), 1600);
  }

  // ---------- compositor ----------

  /** Menu "+" do compositor: anexar, habilidade, pergunta à parte, ditar e nova conversa. */
  function menuMaisCompositor(ev) {
    const c = x.atual(); if (!c) return;
    const ancora = ev.currentTarget;
    menuEm(ancora, [
      itemMenu('clipe', 'Anexar arquivos', () => $('#arquivo').click(), { desligado: !v2(c) }),
      itemMenu('brilho', 'Usar uma habilidade', () => menuHabilidades(ancora), { sub: true, desligado: !v2(c) }),
      itemMenu('pergunta', 'Pergunta à parte', () => abrirParte(), { desligado: !v2(c), dica: 'fora do chat' }),
      x.ditar ? itemMenu('mic', 'Ditar', () => x.ditar()) : null,
      el('div', { class: 'menu-sep' }),
      itemMenu('nova', 'Nova conversa', () => x.novaConversa(), { desligado: !v2(c) }),
    ], 'cima');
  }

  async function menuHabilidades(ancora) {
    const c = x.atual(); if (!c) return;
    if (!est.habilidades || est.habServ !== c.s + '/' + c.g) {
      try { est.habilidades = (await x.op(c.s, 'habilidades', { gota: c.g })).habilidades || []; est.habServ = c.s + '/' + c.g; }
      catch { est.habilidades = []; }
    }
    menuEm(ancora, [el('div', { class: 'menu-tit' }, 'Só para a próxima mensagem'),
      ...est.habilidades.map(h => itemMenu('brilho', h.nome, () => { est.habilidade = h; desenharHabilidade(); $('#texto').focus(); })),
      est.habilidades.length ? null : el('p', { class: 'fraco pequeno', style: 'padding:6px 10px' }, 'Esse servidor ainda não tem habilidades (atualize a Gota lá).'),
      x.verLoja ? el('div', { class: 'menu-sep' }) : null, x.verLoja ? itemMenu('loja', 'Ver todas na Loja', () => x.verLoja()) : null], 'cima');
  }

  function desenharHabilidade() {
    let b = $('#hab-resp');
    if (!est.habilidade) { if (b) b.remove(); return; }
    if (!b) { b = el('div', { id: 'hab-resp', class: 'citacao-resp hab' }); $('#form-msg').before(b); }
    b.replaceChildren(icone('brilho', 14), el('span', {}, 'Habilidade: ', el('b', {}, est.habilidade.nome)), el('button', { type: 'button', title: 'Tirar', onclick: () => { est.habilidade = null; desenharHabilidade(); } }, icone('fechar', 14)));
  }

  function citar(t) {
    est.citacao = t.replace(/\s+/g, ' ').slice(0, 280);
    let c = $('#citacao-resp');
    if (!c) { c = el('div', { id: 'citacao-resp', class: 'citacao-resp' }); $('#form-msg').before(c); }
    c.replaceChildren(icone('responder', 14), el('span', {}, est.citacao), el('button', { type: 'button', title: 'Tirar a citação', onclick: () => { est.citacao = ''; c.remove(); } }, icone('fechar', 14)));
    $('#texto').focus();
  }

  /** Junta a citação e a habilidade escolhidas ao texto que vai ser enviado: {texto, mostrar}. */
  function prepararEnvio(t) {
    let mostrar;
    if (est.citacao && t.trim()) { t = '> ' + est.citacao + '\n\n' + t; est.citacao = ''; const q = $('#citacao-resp'); if (q) q.remove(); }
    if (est.habilidade && t.trim()) {   // habilidade só nesta mensagem: a instrução vai junto, mas o chat mostra só o seu texto
      const h = est.habilidade; est.habilidade = null; desenharHabilidade();
      mostrar = t;
      t = t + `\n\n(Para esta resposta, use a habilidade "${h.nome}": ${h.texto || h.descricao || ''})`;
    }
    return { texto: t, mostrar };
  }

  function lerEmVozAlta(t) {
    if (x.lerEmVozAlta) return x.lerEmVozAlta(t);
    if (!('speechSynthesis' in window)) return;
    speechSynthesis.cancel();
    const u = new SpeechSynthesisUtterance(String(t).replace(/[*_`#>]/g, '').slice(0, 4000)); u.lang = 'pt-BR';
    speechSynthesis.speak(u);
  }

  // pergunta à parte: painel ao lado; a gota responde numa sessão separada, sem entrar na conversa
  function abrirParte() {
    const c = x.atual(); if (!c) return;
    let p = $('#parte');
    if (!p) { p = el('aside', { id: 'parte' }); x.parteEm().append(p); }
    const k = chave(c);
    est.partes = est.partes || {};
    const lista = est.partes[k] = est.partes[k] || [];
    const campo = el('textarea', { rows: 2, maxlength: 4000, placeholder: `Pergunte à ${c.nome} sem mexer na conversa…` });
    const corpo = el('div', { class: 'parte-corpo' });
    const desenhar = () => {
      corpo.replaceChildren(...(lista.length ? [] : [el('p', { class: 'fraco pequeno' }, 'Use para tirar uma dúvida rápida. A resposta fica só aqui: não entra no chat nem no que a gota lembra da conversa.')]),
        ...lista.map(y => el('div', { class: 'parte-item' }, el('div', { class: 'parte-q' }, y.pergunta),
          y.estado === 'trabalhando' ? el('div', { class: 'digitando' }, el('i'), el('i'), el('i'))
            : el('div', { class: 'parte-r' + (y.estado === 'erro' ? ' erro-txt' : '') }, x.textoRico(x.semMarcas(y.resposta)),
              y.estado === 'pronta' ? el('div', { class: 'linha' }, el('button', { class: 'link pequeno', onclick: () => navigator.clipboard.writeText(x.semMarcas(y.resposta)).then(() => x.aviso('Copiado.')) }, 'Copiar'),
                el('button', { class: 'link pequeno', onclick: () => citar(x.semMarcas(y.resposta)) }, 'Citar na conversa')) : null))));
      corpo.scrollTop = corpo.scrollHeight;
    };
    const perguntar = async () => {
      const t = campo.value.trim(); if (!t) return;
      campo.value = '';
      const ctxTxt = (x.lista(k) || []).filter(m => m.de !== 'sistema').slice(-6).map(m => (m.de === 'eu' ? 'Pessoa: ' : c.nome + ': ') + x.semMarcas(m.texto).slice(0, 600)).join('\n');
      const y = { pergunta: t, estado: 'trabalhando', resposta: '' };
      lista.push(y); desenhar();
      try {
        const r = await x.op(c.s, 'pergunta', { gota: c.g, texto: t, contexto: ctxTxt });
        for (let n = 0; n < 200 && y.estado === 'trabalhando'; n++) {
          await esperar(n < 5 ? 1500 : 3000);
          const e = await x.op(c.s, 'pergunta_estado', { id: r.id });
          if (e.estado !== 'trabalhando') Object.assign(y, { estado: e.estado, resposta: e.estado === 'erro' ? frase(e.resposta) : e.resposta });
        }
      } catch (e) { Object.assign(y, { estado: 'erro', resposta: /desconhecida/.test(e.message) ? 'O servidor dessa gota é de uma versão antiga.' : frase(e.message) }); }
      if ($('#parte') === p && !p.hidden) desenhar();
    };
    campo.addEventListener('keydown', ev => { if (ev.key === 'Enter' && !ev.shiftKey) { ev.preventDefault(); perguntar(); } });
    p.hidden = false; p._k = k;
    p.replaceChildren(el('header', {}, icone('pergunta', 16), el('b', {}, 'Pergunta à parte'), el('span', { class: 'fraco pequeno' }, c.nome),
      el('button', { class: 'redondo', title: 'Fechar', onclick: () => { p.hidden = true; } }, icone('fechar', 16))),
      corpo, el('div', { class: 'parte-campo' }, campo, el('button', { class: 'enviar pronto', title: 'Perguntar', onclick: perguntar }, icone('enviar', 18))));
    desenhar(); campo.focus();
  }

  return { fecharMenu, itemMenu, menuEm, acoesMsg, menuMsg, menuReagir, menuEncaminhar, mudarMsg, refazer, reacoesMsg, desenharFixadas, irPara,
    menuMaisCompositor, menuHabilidades, desenharHabilidade, citar, prepararEnvio, abrirParte, lerEmVozAlta };
}

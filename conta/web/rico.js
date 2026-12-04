// Texto rico das mensagens (sem innerHTML: a resposta da IA nunca vira HTML).
// Markdown simples (negrito, itálico, código, links, títulos, listas), tabelas e diagramas no estilo Mermaid
// (flowchart/graph, sequenceDiagram, pie) desenhados por nós em SVG, com Prévia / Código / Copiar / Expandir.
// O mesmo arquivo vai para a janela do computador (cerebro/app) e para a Gota na web (conta/web).

const SVG = 'http://www.w3.org/2000/svg';

export function el(tag, attrs = {}, ...filhos) {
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

function sv(tag, attrs = {}, ...filhos) {
  const e = document.createElementNS(SVG, tag);
  for (const [k, v] of Object.entries(attrs)) if (v != null) e.setAttribute(k, v);
  for (const f of filhos) if (f != null) e.append(f);
  return e;
}

let opcoes = { abrirLink: url => window.open(url, '_blank', 'noopener,noreferrer'), aviso: t => {} };
/** abrirLink(url): como abrir links (no PC passa pelo cérebro); aviso(texto): avisinho na tela. */
export function configurarRico(o) { opcoes = Object.assign(opcoes, o); }

function linkEl(texto, url) {
  return el('a', { href: url, rel: 'noopener noreferrer', onclick: ev => { ev.preventDefault(); opcoes.abrirLink(url); } }, texto);
}

export function inline(s) {
  const frag = document.createDocumentFragment();
  const re = /(\*\*[^*\n]+\*\*|~~[^~\n]+~~|(?<![\w*])\*[^*\s][^*\n]*\*(?!\w)|`[^`\n]+`|\[[^\]\n]+\]\((?:https?:\/\/|mailto:)[^)\s]+\)|(?:https?:\/\/)[^\s<>()]+[^\s<>().,;:!?'"])/g;
  let i = 0;
  for (const m of s.matchAll(re)) {
    if (m.index > i) frag.append(s.slice(i, m.index));
    const p = m[0];
    if (p.startsWith('**')) frag.append(el('strong', {}, p.slice(2, -2)));
    else if (p.startsWith('~~')) frag.append(el('del', {}, p.slice(2, -2)));
    else if (p.startsWith('*')) frag.append(el('em', {}, p.slice(1, -1)));
    else if (p.startsWith('`')) frag.append(el('code', {}, p.slice(1, -1)));
    else if (p.startsWith('[')) { const mm = p.match(/^\[([^\]]+)\]\(([^)]+)\)$/); frag.append(linkEl(mm[1], mm[2])); }
    else frag.append(linkEl(p, p));
    i = m.index + p.length;
  }
  if (i < s.length) frag.append(s.slice(i));
  return frag;
}

// ---------- tabelas ----------

const ehLinhaTabela = l => /^\s*\|.*\|\s*$/.test(l);
const ehSeparador = l => /^\s*\|?\s*:?-{2,}:?\s*(\|\s*:?-{2,}:?\s*)*\|?\s*$/.test(l);
const celulas = l => l.trim().replace(/^\|/, '').replace(/\|$/, '').split('|').map(c => c.trim());

function tabela(linhas) {
  const cab = celulas(linhas[0]);
  const alin = celulas(linhas[1]).map(c => c.endsWith(':') ? (c.startsWith(':') ? 'center' : 'right') : 'left');
  const corpo = linhas.slice(2).map(celulas);
  const t = el('table', { class: 'rico-tabela' },
    el('thead', {}, el('tr', {}, ...cab.map((c, i) => el('th', { style: `text-align:${alin[i] || 'left'}` }, inline(c))))),
    el('tbody', {}, ...corpo.map(r => el('tr', {}, ...cab.map((_, i) => el('td', { style: `text-align:${alin[i] || 'left'}` }, inline(r[i] || '')))))));
  const copiar = el('button', { class: 'rico-bt', title: 'Copiar a tabela', onclick: () => copiarTexto([cab, ...corpo].map(r => r.join('\t')).join('\n')) }, 'Copiar');
  return el('div', { class: 'rico-bloco' }, el('div', { class: 'rico-barra' }, el('span', {}, 'Tabela'), copiar), el('div', { class: 'rico-rolar' }, t));
}

function copiarTexto(t) {
  (navigator.clipboard ? navigator.clipboard.writeText(t) : Promise.reject()).then(() => opcoes.aviso('Copiado.'), () => opcoes.aviso('Não consegui copiar.'));
}

// ---------- diagramas (subconjunto do Mermaid, desenhado aqui) ----------

function medir(t, tam = 13) { return Math.max(24, String(t).length * tam * 0.56); }

function lerFluxo(src) {
  const linhas = src.split(/\n|;/).map(l => l.replace(/%%.*$/, '').trim()).filter(Boolean);
  const m0 = /^(graph|flowchart)\s*(TD|TB|LR|RL|BT)?/i.exec(linhas[0] || '');
  if (!m0) return null;
  const dir = (m0[2] || 'TD').toUpperCase();
  const nos = new Map(), arestas = [];
  const NO = /([A-Za-z0-9_À-ú]+)\s*(\(\(([^)]*)\)\)|\[\[([^\]]*)\]\]|\[\(([^)]*)\)\]|\(\[([^\]]*)\]\)|\[([^\]]*)\]|\(([^)]*)\)|\{([^}]*)\})?/y;
  const noEm = (s, pos) => {
    NO.lastIndex = pos;
    const m = NO.exec(s);
    if (!m) return null;
    const id = m[1];
    let forma = 'ret', texto = null;
    if (m[3] != null) { forma = 'circ'; texto = m[3]; }
    else if (m[4] != null) { forma = 'ret'; texto = m[4]; }
    else if (m[5] != null) { forma = 'cil'; texto = m[5]; }
    else if (m[6] != null) { forma = 'pilula'; texto = m[6]; }
    else if (m[7] != null) { forma = 'ret'; texto = m[7]; }
    else if (m[8] != null) { forma = 'redondo'; texto = m[8]; }
    else if (m[9] != null) { forma = 'losango'; texto = m[9]; }
    const ja = nos.get(id);
    if (!ja) nos.set(id, { id, texto: (texto ?? id).replace(/^"|"$/g, ''), forma });
    else if (texto != null) Object.assign(ja, { texto: texto.replace(/^"|"$/g, ''), forma });
    return NO.lastIndex;
  };
  const SETA = /\s*(-->|---|-\.->|-\.-|==>|===|--\s*([^-|>][^>]*?)\s*-->|-->\s*\|([^|]*)\||--\s*([^-|>][^>]*?)\s*---)\s*/y;
  for (const l of linhas.slice(1)) {
    if (/^(subgraph|end|style|classDef|class|click|linkStyle)\b/.test(l)) continue;
    for (const parte of l.split(';')) {
      let pos = noEm(parte, 0);
      if (pos == null) continue;
      let ant = /([A-Za-z0-9_À-ú]+)/.exec(parte)[1];
      for (;;) {
        SETA.lastIndex = pos;
        const s = SETA.exec(parte);
        if (!s) break;
        let rot = s[2] || s[3] || s[4] || '';
        let p2 = SETA.lastIndex;
        const mr = /^\|([^|]*)\|\s*/.exec(parte.slice(p2));
        if (mr) { rot = mr[1]; p2 += mr[0].length; }
        const idm = /^([A-Za-z0-9_À-ú]+)/.exec(parte.slice(p2));
        if (!idm) break;
        const fim = noEm(parte, p2);
        arestas.push({ de: ant, para: idm[1], rot: rot.trim(), tracejada: s[1].includes('.'), grossa: s[1].includes('=') });
        ant = idm[1]; pos = fim;
      }
    }
  }
  if (!nos.size) return null;
  return { dir, nos: [...nos.values()], arestas };
}

function desenharFluxo(g) {
  // camadas: caminho mais longo a partir das raízes (ciclos são cortados)
  const nivel = new Map(g.nos.map(n => [n.id, 0]));
  for (let k = 0; k < g.nos.length; k++) {
    let mudou = false;
    for (const a of g.arestas) {
      if (a.de === a.para) continue;
      const n = (nivel.get(a.de) ?? 0) + 1;
      if (n > (nivel.get(a.para) ?? 0) && n < g.nos.length) { nivel.set(a.para, n); mudou = true; }
    }
    if (!mudou) break;
  }
  const camadas = [];
  for (const n of g.nos) (camadas[nivel.get(n.id)] ||= []).push(n);
  const horiz = g.dir === 'LR' || g.dir === 'RL';
  const tam = new Map(g.nos.map(n => [n.id, { w: Math.min(220, medir(n.texto) + 26), h: n.forma === 'losango' ? 54 : n.forma === 'circ' ? 54 : 38 }]));
  for (const n of g.nos) if (n.forma === 'circ') { const t = tam.get(n.id); t.w = t.h = Math.max(54, t.w * 0.75); }
  const passo = horiz ? 70 : 60, lado = horiz ? 22 : 26;
  const pos = new Map();
  let maxCruz = 0, eixo = 20;
  const tamCam = camadas.map(c => c.reduce((s, n) => s + (horiz ? tam.get(n.id).h : tam.get(n.id).w) + lado, -lado));
  maxCruz = Math.max(...tamCam, 0);
  camadas.forEach((c, i) => {
    const prof = Math.max(...c.map(n => horiz ? tam.get(n.id).w : tam.get(n.id).h));
    let cruz = 20 + (maxCruz - tamCam[i]) / 2;
    for (const n of c) {
      const t = tam.get(n.id);
      const x = horiz ? eixo + (prof - t.w) / 2 : cruz, y = horiz ? cruz : eixo + (prof - t.h) / 2;
      pos.set(n.id, { x, y, w: t.w, h: t.h });
      cruz += (horiz ? t.h : t.w) + lado;
    }
    eixo += prof + passo;
  });
  const W = horiz ? eixo - passo + 20 : maxCruz + 40, H = horiz ? maxCruz + 40 : eixo - passo + 20;
  const svg = sv('svg', { viewBox: `0 0 ${W} ${H}`, width: W, height: H, class: 'rico-svg', role: 'img' });
  const defs = sv('defs', {}, sv('marker', { id: 'ponta', viewBox: '0 0 10 10', refX: 9, refY: 5, markerWidth: 7, markerHeight: 7, orient: 'auto-start-reverse' },
    sv('path', { d: 'M0,0 L10,5 L0,10 z', fill: 'currentColor' })));
  svg.append(defs);
  const centro = p => ({ x: p.x + p.w / 2, y: p.y + p.h / 2 });
  const borda = (p, para) => {   // ponto na borda do retângulo na direção de "para"
    const c = centro(p), dx = para.x - c.x, dy = para.y - c.y;
    const k = Math.min(Math.abs((p.w / 2) / (dx || 1e-9)), Math.abs((p.h / 2) / (dy || 1e-9)));
    return { x: c.x + dx * k, y: c.y + dy * k };
  };
  for (const a of g.arestas) {
    const p1 = pos.get(a.de), p2 = pos.get(a.para);
    if (!p1 || !p2) continue;
    const b1 = borda(p1, centro(p2)), b2 = borda(p2, centro(p1));
    svg.append(sv('line', { x1: b1.x, y1: b1.y, x2: b2.x, y2: b2.y, class: 'rico-aresta' + (a.tracejada ? ' tracejada' : '') + (a.grossa ? ' grossa' : ''), 'marker-end': 'url(#ponta)' }));
    if (a.rot) {
      const mx = (b1.x + b2.x) / 2, my = (b1.y + b2.y) / 2, w = medir(a.rot, 11) + 8;
      svg.append(sv('rect', { x: mx - w / 2, y: my - 9, width: w, height: 18, rx: 6, class: 'rico-rotulo-fundo' }),
        sv('text', { x: mx, y: my + 4, 'text-anchor': 'middle', class: 'rico-rotulo' }, a.rot));
    }
  }
  for (const n of g.nos) {
    const p = pos.get(n.id), c = centro(p);
    let forma;
    if (n.forma === 'losango') forma = sv('polygon', { points: `${c.x},${p.y} ${p.x + p.w},${c.y} ${c.x},${p.y + p.h} ${p.x},${c.y}`, class: 'rico-no' });
    else if (n.forma === 'circ') forma = sv('ellipse', { cx: c.x, cy: c.y, rx: p.w / 2, ry: p.h / 2, class: 'rico-no' });
    else forma = sv('rect', { x: p.x, y: p.y, width: p.w, height: p.h, rx: n.forma === 'pilula' ? p.h / 2 : n.forma === 'redondo' ? 12 : n.forma === 'cil' ? 16 : 6, class: 'rico-no' });
    const t = n.texto.length > 34 ? n.texto.slice(0, 33) + '…' : n.texto;
    svg.append(forma, sv('text', { x: c.x, y: c.y + 4.5, 'text-anchor': 'middle', class: 'rico-texto' }, t));
  }
  return svg;
}

function desenharSequencia(src) {
  const linhas = src.split('\n').map(l => l.trim()).filter(Boolean).slice(1);
  const part = [], msgs = [];
  const add = n => { if (!part.includes(n)) part.push(n); };
  for (const l of linhas) {
    let m = /^(participant|actor)\s+(\S+)(?:\s+as\s+(.+))?$/i.exec(l);
    if (m) { add(m[2]); continue; }
    m = /^([^-\s>]+)\s*(-->>|->>|-->|->|--x|-x)\s*([^:\s]+)\s*:\s*(.*)$/.exec(l);
    if (m) { add(m[1]); add(m[3]); msgs.push({ de: m[1], para: m[3], txt: m[4], volta: m[2].startsWith('--') }); }
  }
  if (!part.length) return null;
  const larg = Math.max(120, ...msgs.map(x => medir(x.txt, 12) + 30));
  const W = part.length * larg, H = 70 + msgs.length * 42 + 20;
  const svg = sv('svg', { viewBox: `0 0 ${W} ${H}`, width: W, height: H, class: 'rico-svg' });
  svg.append(sv('defs', {}, sv('marker', { id: 'ponta2', viewBox: '0 0 10 10', refX: 9, refY: 5, markerWidth: 7, markerHeight: 7, orient: 'auto' }, sv('path', { d: 'M0,0 L10,5 L0,10 z', fill: 'currentColor' }))));
  const x = n => part.indexOf(n) * larg + larg / 2;
  for (const p of part) {
    const w = Math.min(larg - 16, medir(p) + 20);
    svg.append(sv('line', { x1: x(p), y1: 44, x2: x(p), y2: H - 6, class: 'rico-aresta tracejada' }),
      sv('rect', { x: x(p) - w / 2, y: 8, width: w, height: 34, rx: 8, class: 'rico-no' }),
      sv('text', { x: x(p), y: 30, 'text-anchor': 'middle', class: 'rico-texto' }, p));
  }
  msgs.forEach((m, i) => {
    const y = 74 + i * 42, x1 = x(m.de), x2 = x(m.para);
    if (x1 === x2) svg.append(sv('path', { d: `M${x1},${y} h30 v14 h-26`, fill: 'none', class: 'rico-aresta', 'marker-end': 'url(#ponta2)' }));
    else svg.append(sv('line', { x1, y1: y, x2: x2 + (x2 > x1 ? -3 : 3), y2: y, class: 'rico-aresta' + (m.volta ? ' tracejada' : ''), 'marker-end': 'url(#ponta2)' }));
    svg.append(sv('text', { x: (x1 + x2) / 2 + (x1 === x2 ? 40 : 0), y: y - 7, 'text-anchor': x1 === x2 ? 'start' : 'middle', class: 'rico-rotulo' }, m.txt));
  });
  return svg;
}

const PALETA = ['#7DD3FC', '#C4B5FD', '#F9A8D4', '#FDBA74', '#86EFAC', '#FDE68A', '#FCA5A5', '#94A3B8'];

function desenharPizza(src) {
  const linhas = src.split('\n').map(l => l.trim()).filter(Boolean);
  const titulo = (/^pie\s+title\s+(.*)$/i.exec(linhas[0]) || [])[1] || (/^title\s+(.*)$/i.exec(linhas[1] || '') || [])[1] || '';
  const fatias = [];
  for (const l of linhas) { const m = /^"([^"]+)"\s*:\s*([\d.]+)/.exec(l); if (m) fatias.push({ n: m[1], v: Number(m[2]) }); }
  const tot = fatias.reduce((s, f) => s + f.v, 0);
  if (!tot) return null;
  const W = 360, H = 40 + Math.max(180, fatias.length * 22), r = 80, cx = 100, cy = H / 2 + 8;
  const svg = sv('svg', { viewBox: `0 0 ${W} ${H}`, width: W, height: H, class: 'rico-svg' });
  if (titulo) svg.append(sv('text', { x: W / 2, y: 20, 'text-anchor': 'middle', class: 'rico-texto' }, titulo));
  let ang = -Math.PI / 2;
  fatias.forEach((f, i) => {
    const a2 = ang + (f.v / tot) * Math.PI * 2, grande = a2 - ang > Math.PI ? 1 : 0;
    const p = (a) => `${cx + r * Math.cos(a)},${cy + r * Math.sin(a)}`;
    const d = fatias.length === 1 ? `M${cx - r},${cy} a${r},${r} 0 1,0 ${2 * r},0 a${r},${r} 0 1,0 ${-2 * r},0` : `M${cx},${cy} L${p(ang)} A${r},${r} 0 ${grande},1 ${p(a2)} z`;
    svg.append(sv('path', { d, fill: PALETA[i % PALETA.length], stroke: 'var(--rico-fundo, #181B29)', 'stroke-width': 2 }));
    const y = cy - (fatias.length * 22) / 2 + i * 22 + 12;
    svg.append(sv('rect', { x: 200, y: y - 10, width: 12, height: 12, rx: 3, fill: PALETA[i % PALETA.length] }),
      sv('text', { x: 218, y, class: 'rico-rotulo' }, `${f.n} (${Math.round(f.v / tot * 100)}%)`));
    ang = a2;
  });
  return svg;
}

export function diagrama(src) {
  const t = src.trim(), primeira = (t.split('\n')[0] || '').trim();
  try {
    if (/^(graph|flowchart)\b/i.test(primeira)) { const g = lerFluxo(t); return g ? desenharFluxo(g) : null; }
    if (/^sequenceDiagram\b/.test(primeira)) return desenharSequencia(t);
    if (/^pie\b/.test(primeira)) return desenharPizza(t);
  } catch (e) { console.warn('diagrama:', e); }
  return null;
}

function blocoDiagrama(src) {
  const svg = diagrama(src);
  const codigo = el('pre', { hidden: !!svg }, el('code', {}, src));
  const previa = el('div', { class: 'rico-rolar rico-previa', hidden: !svg }, svg || '');
  const bPrev = el('button', { class: 'rico-bt' + (svg ? ' ativo' : ''), disabled: !svg, onclick: () => { previa.hidden = false; codigo.hidden = true; bPrev.classList.add('ativo'); bCod.classList.remove('ativo'); } }, 'Prévia');
  const bCod = el('button', { class: 'rico-bt' + (svg ? '' : ' ativo'), onclick: () => { previa.hidden = true; codigo.hidden = false; bCod.classList.add('ativo'); bPrev.classList.remove('ativo'); } }, 'Código');
  const bCop = el('button', { class: 'rico-bt', onclick: () => copiarTexto(src) }, 'Copiar');
  const bExp = el('button', { class: 'rico-bt', disabled: !svg, onclick: () => expandir(svg) }, 'Expandir');
  return el('div', { class: 'rico-bloco' }, el('div', { class: 'rico-barra' }, el('span', {}, svg ? 'Diagrama' : 'Diagrama (não consegui desenhar este tipo)'), bPrev, bCod, bCop, bExp), previa, codigo);
}

function expandir(svg) {
  const copia = svg.cloneNode(true);
  copia.removeAttribute('width'); copia.removeAttribute('height');
  const fundo = el('div', { class: 'rico-expandido', onclick: ev => { if (ev.target === fundo) fundo.remove(); } },
    el('div', { class: 'rico-expandido-caixa' }, el('button', { class: 'rico-bt rico-fechar', onclick: () => fundo.remove() }, 'Fechar ✕'), copia));
  const esc = ev => { if (ev.key === 'Escape') { fundo.remove(); document.removeEventListener('keydown', esc); } };
  document.addEventListener('keydown', esc);
  document.body.append(fundo);
}

function blocoCodigo(lang, src) {
  return el('div', { class: 'rico-bloco' }, el('div', { class: 'rico-barra' }, el('span', {}, lang || 'Código'),
    el('button', { class: 'rico-bt', onclick: () => copiarTexto(src) }, 'Copiar')), el('pre', {}, el('code', {}, src)));
}

/** Texto da gota → fragmento com tudo formatado. */
export function textoRico(s) {
  const frag = document.createDocumentFragment();
  const partes = String(s ?? '').split(/```([a-zA-Z0-9_+-]*)[ \t]*\n?([\s\S]*?)```/);
  for (let k = 0; k < partes.length; k += 3) {
    let p = partes[k];
    if (k > 0) p = p.replace(/^\n+/, '');
    if (k + 3 < partes.length) p = p.replace(/\n+$/, '');
    const linhas = p.split('\n');
    for (let j = 0; j < linhas.length; j++) {
      if (ehLinhaTabela(linhas[j]) && j + 1 < linhas.length && ehSeparador(linhas[j + 1])) {
        let f = j + 2;
        while (f < linhas.length && ehLinhaTabela(linhas[f])) f++;
        frag.append(tabela(linhas.slice(j, f)));
        j = f - 1;
        continue;
      }
      const ln = linhas[j];
      const t = ln.replace(/^#{1,6}\s+/, '');
      if (t !== ln) frag.append(el('strong', { class: 'rico-titulo n' + Math.min(3, ln.match(/^#+/)[0].length) }, inline(t)));   // # > ## > ###
      else if (/^\s*[-*_]{3,}\s*$/.test(ln)) frag.append(el('hr', { class: 'rico-hr' }));
      else if (/^\s*>\s?/.test(ln)) frag.append(el('span', { class: 'rico-citacao' }, inline(ln.replace(/^\s*>\s?/, ''))));
      else frag.append(inline(ln.replace(/^(\s*)[-*]\s+/, '$1• ')));
      if (j < linhas.length - 1) frag.append('\n');
    }
    if (k + 2 < partes.length) {
      const lang = partes[k + 1], src = partes[k + 2].replace(/\n$/, '');
      frag.append(lang.toLowerCase() === 'mermaid' || /^(graph|flowchart)\s+(TD|TB|LR|RL|BT)\b|^sequenceDiagram\b|^pie\b/.test(src.trim()) ? blocoDiagrama(src) : blocoCodigo(lang, src));
    }
  }
  return frag;
}

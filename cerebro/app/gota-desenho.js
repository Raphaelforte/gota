// A gota: o mesmo personagem do app (GotaView.java), desenhado num <canvas> — um bonequinho de pelúcia (feltro, costura e pelinhos).
// Flutua, balança como gelatina, pisca, olha em volta, muda de cor conforme o estado e, encaixada, gruda na lateral.

export const PARADO = 0, PENSANDO = 1, FALANDO = 2, OUVINDO = 3, FELIZ = 4, PRECISA = 5;
const TOM = [[0, 0], [0xC4B5FD, 0x7C3AED], [0xA5F3FC, 0x0891B2], [0xFDA4AF, 0xE11D48], [0x6EE7B7, 0x10B981], [0xFDBA74, 0xEA580C]];
const FORCA = [0, 0.5, 0.2, 0.65, 0.45, 0.8];

export const CORES = {
  azul: [0x7DD3FC, 0x6366F1], roxo: [0xD8B4FE, 0x7C3AED], rosa: [0xFBCFE8, 0xDB2777], laranja: [0xFED7AA, 0xEA580C],
  verde: [0xA7F3D0, 0x059669], amarelo: [0xFEF08A, 0xD97706], vermelho: [0xFECACA, 0xDC2626], grafite: [0xCBD5E1, 0x334155],
};

export function cores(cor) { return CORES[cor] || CORES.azul; }
export const hex = c => '#' + (c & 0xFFFFFF).toString(16).padStart(6, '0');
/** Tom mais escuro (o mesmo das bolhas e botões do app). */
export function escurecer(c) { return (Math.round(((c >> 16) & 255) * 0.7) << 16) | (Math.round(((c >> 8) & 255) * 0.7) << 8) | Math.round((c & 255) * 0.75); }

/** A roupa "auto" muda com a época (dezembro = gorro, 1º de janeiro = chapéu de festa, junho = flor). */
export function roupaEfetiva(r) {
  if (r && r !== 'auto') return r;
  const d = new Date();
  if (d.getMonth() === 11) return 'gorro';
  if (d.getMonth() === 0 && d.getDate() === 1) return 'chapeu';
  if (d.getMonth() === 5) return 'flor';
  return 'nenhuma';
}

function mistura(a, b, f) {
  const c = s => [(a >> s) & 255, (b >> s) & 255];
  const m = s => { const [x, y] = c(s); return Math.round(x + (y - x) * f); };
  return (m(16) << 16) | (m(8) << 8) | m(0);
}
const rgba = (c, a) => `rgba(${(c >> 16) & 255},${(c >> 8) & 255},${c & 255},${a})`;

/** Formas do bonequinho de pelúcia (as mesmas que o cérebro aceita). Forma desconhecida ou vazia = gota. */
export const FORMAS = ['gota', 'nuvem', 'seixo', 'fantasma', 'agua-viva', 'polvo', 'circulo', 'estrela'];
export function formaValida(f) { return FORMAS.includes(f) ? f : 'gota'; }

/** Raio do contorno (múltiplo de R) no ângulo a, para cada forma. Tudo em coordenadas polares: assim a gelatina,
 *  o encaixe na parede e a costura servem para todas. a: 0 = direita, π/2 = embaixo (y do canvas cresce para baixo). */
function elipse(a, rx, ry) { const c = Math.cos(a) / rx, s = Math.sin(a) / ry; return 1 / Math.sqrt(c * c + s * s); }
export function raioForma(forma, a, t, ondula) {
  const s = Math.sin(a), topo = Math.max(0, -s), baixo = Math.max(0, s);
  const vivo = ondula * Math.sin(3 * a + t * 2.4) + 0.012 * Math.sin(5 * a - t * 3.1);
  switch (forma) {
    case 'circulo': return 1 + vivo * 0.6;
    case 'seixo': return elipse(a, 1.16, 0.86) * (1 + 0.035 * Math.sin(2 * a + 0.7)) + vivo * 0.5;
    case 'nuvem': return elipse(a, 1.12, 0.94) * (0.8 + 0.24 * Math.pow(Math.abs(Math.cos(3.5 * (a + Math.PI / 2))), 0.45)) * (1 - 0.14 * baixo) + vivo * 0.4;
    case 'estrela': return 0.86 + 0.32 * Math.pow((1 + Math.cos(5 * (a + Math.PI / 2))) / 2, 1.5) + vivo * 0.4;
    case 'fantasma': return elipse(a, 0.94, 1) * (1 + 0.3 * Math.pow(baixo, 1.2)) + 0.11 * Math.pow(baixo, 3) * Math.cos(10 * a + t * 3) + vivo * 0.5;
    case 'agua-viva': return (1.02 + 0.04 * topo) * (1 - 0.36 * Math.pow(baixo, 1.3)) + 0.045 * baixo * Math.sin(10 * a + t * 2) + vivo * 0.5;
    case 'polvo': return (1 + 0.08 * topo * topo) * (1 - 0.12 * baixo) + Math.pow(baixo, 1.3) * 0.4 * Math.sqrt(Math.max(0, Math.cos(10 * a + Math.sin(t * 2) * 0.6))) + vivo * 0.5;
    default: return 1 + 0.34 * Math.pow(topo, 9) + vivo;   // gota: ponta para cima
  }
}

// Textura de feltro: pintinhas claras/escuras e fibrinhas curvas, gerada uma vez (semente fixa) e repetida.
let feltroCv = null;
function feltro() {
  if (feltroCv) return feltroCv;
  const T = 96, cv = document.createElement('canvas');
  cv.width = cv.height = T;
  const c = cv.getContext('2d');
  let sem = 20241203;
  const rnd = () => (sem = (sem * 16807) % 2147483647) / 2147483647;
  for (let i = 0; i < 1100; i++) {
    const claro = rnd() < 0.5;
    c.fillStyle = claro ? `rgba(255,255,255,${0.05 + rnd() * 0.10})` : `rgba(0,0,0,${0.04 + rnd() * 0.08})`;
    c.fillRect(Math.floor(rnd() * T), Math.floor(rnd() * T), 1, 1);
  }
  c.lineCap = 'round'; c.lineWidth = 0.6;
  for (let i = 0; i < 150; i++) {
    const x = rnd() * T, y = rnd() * T, a = rnd() * Math.PI * 2, l = 2 + rnd() * 5, curva = (rnd() - 0.5) * 1.4;
    c.strokeStyle = rnd() < 0.55 ? `rgba(255,255,255,${0.08 + rnd() * 0.12})` : `rgba(0,0,0,${0.05 + rnd() * 0.07})`;
    for (const dx of [0, -T]) for (const dy of [0, -T]) {   // as fibras da beirada continuam do outro lado (sem emenda)
      if ((dx && x + l < T) || (dy && y + l < T)) continue;
      c.beginPath(); c.moveTo(x + dx, y + dy);
      c.quadraticCurveTo(x + dx + Math.cos(a + curva) * l * 0.5, y + dy + Math.sin(a + curva) * l * 0.5, x + dx + Math.cos(a) * l, y + dy + Math.sin(a) * l);
      c.stroke();
    }
  }
  feltroCv = cv;
  return cv;
}


// ---- Pelúcia pré-renderizada (scripts/pelucia/pelucia.py) ----
// Cada forma vem num mapa neutro: R = sombreamento, G = brilho do pelo, A = cobertura (com os pelinhos soltos).
// Aqui ele é colorido com uma rampa de tons da cor da gota (sombra funda → c2 → c1 → luz) e guardado em cache.
// Se a imagem ainda não carregou (ou faltar), o desenho antigo em código entra no lugar.
const PEL = { cx: 0.5, cy: 0.53, r: 0.30 };
const pelImgs = new Map();   // 'forma-tam' -> { ok, dados, w, baixo }
const pelCores = new Map();  // 'forma-tam-c1-c2' -> canvas colorido (LRU simples)
function pelBase(forma, tam) {
  const k = forma + '-' + tam;
  let e = pelImgs.get(k);
  if (e) return e.ok ? e : null;
  e = { ok: false };
  pelImgs.set(k, e);
  if (typeof Image === 'undefined') return null;
  const im = new Image();
  im.onload = () => {
    try {
      const cv = document.createElement('canvas'); cv.width = im.width; cv.height = im.height;
      const c = cv.getContext('2d', { willReadFrequently: true }); c.drawImage(im, 0, 0);
      e.dados = c.getImageData(0, 0, im.width, im.height); e.w = im.width;
      // onde termina o corpo embaixo (para a sombra no chão), em múltiplos de R a partir do centro
      const d = e.dados.data, w = im.width; let fundo = 0;
      for (let y = w - 1; y > 0 && !fundo; y--) for (let x = Math.floor(w * 0.3); x < w * 0.7; x++) if (d[(y * w + x) * 4 + 3] > 140) { fundo = y; break; }
      e.baixo = fundo ? (fundo / w - PEL.cy) / PEL.r : 1;
      e.ok = true;
    } catch (_) { /* sem permissão de ler pixels: fica no desenho antigo */ }
  };
  im.src = new URL(`pelucia/${k}.webp`, import.meta.url).href;
  return null;
}
const _rgb = c => [((c >> 16) & 255) / 255, ((c >> 8) & 255) / 255, (c & 255) / 255];
function pelRampa(c1, c2) {
  const a = _rgb(c1), b = _rgb(c2), mix = (p, q, f) => p.map((v, i) => v + (q[i] - v) * f);
  const meio = mix(b, a, 0.5);
  // sombra funda ainda colorida, corpo saturado (c2 puxado para c1) e pontas claras: mais vivo em 40 px, sem lavar no grande
  const sat = (p, f) => { const m = (p[0] + p[1] + p[2]) / 3; return p.map(v => Math.min(1, Math.max(0, m + (v - m) * f))); };
  const pts = [[0, sat([b[0] * 0.40, b[1] * 0.38, b[2] * 0.50], 1.15)], [0.30, sat(mix(b, a, 0.10).map(v => v * 0.9), 1.18)], [0.58, sat(mix(b, a, 0.40), 1.12)],
    [0.85, sat(mix(meio, a, 0.62), 1.06)], [1, a.map(v => v * 0.9 + 0.1)]];
  const r = new Float32Array(768);
  for (let i = 0; i < 256; i++) {
    const t = i / 255; let j = 1; while (j < pts.length - 1 && t > pts[j][0]) j++;
    const [t0, p0] = pts[j - 1], [t1, p1] = pts[j]; let u = Math.min(1, Math.max(0, (t - t0) / (t1 - t0))); u = u * u * (3 - 2 * u);
    for (let k = 0; k < 3; k++) r[i * 3 + k] = p0[k] + (p1[k] - p0[k]) * u;
  }
  return r;
}
function pelucia(forma, tam, c1, c2) {
  const base = pelBase(forma, tam);
  if (!base) return null;
  c1 &= 0xF8F8F8; c2 &= 0xF8F8F8;   // tons próximos dividem a mesma imagem (as transições de cor não recolorem a cada quadro)
  const k = `${forma}-${tam}-${c1}-${c2}`;
  let cv = pelCores.get(k);
  if (cv) { pelCores.delete(k); pelCores.set(k, cv); return cv; }
  const w = base.w, src = base.dados.data;
  cv = document.createElement('canvas'); cv.width = cv.height = w;
  const c = cv.getContext('2d'), out = c.createImageData(w, w), o = out.data;
  const ram = pelRampa(c1, c2), a = _rgb(c1), luz = [a[0] * 0.48 + 0.32, a[1] * 0.48 + 0.32, a[2] * 0.48 + 0.32];
  for (let i = 0; i < src.length; i += 4) {
    const al = src[i + 3];
    if (!al) continue;
    const s3 = src[i] * 3, b = src[i + 1] / 255;
    o[i] = Math.min(255, (ram[s3] + b * luz[0]) * 255);
    o[i + 1] = Math.min(255, (ram[s3 + 1] + b * luz[1]) * 255);
    o[i + 2] = Math.min(255, (ram[s3 + 2] + b * luz[2]) * 255);
    o[i + 3] = al;
  }
  c.putImageData(out, 0, 0);
  pelCores.set(k, cv);
  if (pelCores.size > 80) pelCores.delete(pelCores.keys().next().value);
  return cv;
}
/** true quando a pelúcia daquela forma já carregou (senão o desenho em código está valendo). */
export function peluciaPronta(forma) { return !!pelBase(formaValida(forma), 128); }

const todas = new Set();
let laco = 0;
function quadro() {
  laco = 0;
  const agora = performance.now();
  for (const g of todas) {
    if (!g.canvas.isConnected) { todas.delete(g); continue; }
    if (g.mini && agora - g.ultimoQuadro < 66) continue;   // retratinhos de lista: ~15 quadros por segundo bastam
    g.ultimoQuadro = agora;
    g.desenhar();
  }
  if (todas.size) laco = requestAnimationFrame(quadro);
}

export class Gota {
  /** opcoes: { cor, roupa, mini, forma } — mini = retrato pequeno (avatar), sem a sombra grande. */
  constructor(canvas, opcoes = {}) {
    this.canvas = canvas;
    this.ctx = canvas.getContext('2d');
    this.mini = !!opcoes.mini;
    this.base = cores(opcoes.cor);
    this.c1 = this.base[0]; this.c2 = this.base[1];
    this.roupa = roupaEfetiva(opcoes.roupa);
    this.forma = formaValida(opcoes.forma);
    this.anel = 0;
    this.est = PARADO; this.novidade = false; this.sono = 0;
    this.encaixe = 0; this.lado = 1; this.parede = NaN;
    this.t0 = performance.now(); this.ultimoQuadro = 0;
    this.gx = 0; this.gy = 0; this.alvoX = 0; this.alvoY = 0;
    this.proxOlhar = 0; this.proxPiscar = 0; this.piscarAte = 0; this.felizAte = 0; this.splatEm = -1e5; this.tontaAte = 0; this.coracaoEm = -1e5;
    this.olharPara = null;
    // pelinhos da beirada (posição no contorno, tamanho, inclinação, claro/escuro): sorteados uma vez por boneco
    this.pelos = Array.from({ length: 90 }, () => ({ u: Math.random(), l: 0.015 + Math.random() * 0.035, a: (Math.random() - 0.5) * 1.2, claro: Math.random() < 0.6 }));
    todas.add(this);
    if (!laco) laco = requestAnimationFrame(quadro);
  }

  setCor(cor) { this.base = cores(cor); }
  setRoupa(r) { this.roupa = roupaEfetiva(r); }
  setForma(f) { const n = formaValida(f); if (n !== this.forma) { this.forma = n; this.splat(); } }
  /** Rosto de pelúcia: olhos de botão (pretinhos e brilhantes, com reflexo), bochechas rosadas e boquinha bordada. */
  desenharRosto(c, ex, ey, R, esp, abre, est, estaTonta, sono, t, c2) {
    const escuro = '#1a1426', pequeno = R < 13;
    const ew = R * (est === OUVINDO || est === PRECISA ? 0.24 : 0.215);
    const eh = R * (est === OUVINDO || est === PRECISA ? 0.3 : est === PENSANDO ? 0.24 : 0.275);
    // bochechas (feltro rosado, bem macio)
    if (!estaTonta) for (const s of [-1, 1]) {
      const bx = ex + s * esp * 0.86, by = ey + R * 0.25, br = R * (pequeno ? 0.2 : 0.17);
      const g = c.createRadialGradient(bx, by, 0, bx, by, br);
      g.addColorStop(0, `rgba(255,110,150,${est === FELIZ ? 0.62 : 0.46})`); g.addColorStop(1, 'rgba(255,110,150,0)');
      c.fillStyle = g; c.beginPath(); c.arc(bx, by, br, 0, 2 * Math.PI); c.fill();
    }
    c.lineCap = 'round'; c.lineJoin = 'round';
    if (estaTonta) {
      c.strokeStyle = escuro; c.lineWidth = Math.max(1, R * 0.05);
      for (const s of [-1, 1]) {
        const ox = ex + s * esp / 2, rr = ew * 0.75, a0 = ((t * 720 * s) % 360) * Math.PI / 180;
        c.beginPath(); c.arc(ox, ey, rr, a0, a0 + 1.5 * Math.PI); c.stroke();
        c.beginPath(); c.arc(ox, ey, rr * 0.4, a0 + Math.PI, a0 + Math.PI + 240 * Math.PI / 180); c.stroke();
      }
    } else if (est === FELIZ || abre < 0.5 || sono > 0.7) {
      // olhinhos fechados: ^ ^ (feliz) ou ‿ ‿ (piscando / dormindo)
      c.strokeStyle = escuro; c.lineWidth = Math.max(1.1, R * 0.06);
      for (const s of [-1, 1]) {
        const ox = ex + s * esp / 2, w = ew * 0.62;
        c.beginPath();
        if (est === FELIZ) { c.moveTo(ox - w, ey + eh * 0.12); c.quadraticCurveTo(ox, ey - eh * 0.5, ox + w, ey + eh * 0.12); }
        else { c.moveTo(ox - w, ey); c.quadraticCurveTo(ox, ey + eh * 0.36, ox + w, ey); }
        c.stroke();
      }
    } else {
      const ab = Math.max(0.3, 1 - 0.55 * sono);
      for (const s of [-1, 1]) {
        const ox = ex + s * esp / 2, rx = ew / 2, ry = eh / 2 * ab;
        if (!pequeno) {   // sombrinha onde o olho afunda no pelo
          c.fillStyle = 'rgba(0,0,0,.22)'; c.beginPath(); c.ellipse(ox, ey + ry * 0.18, rx * 1.18, ry * 1.14, 0, 0, 2 * Math.PI); c.fill();
        }
        const g = c.createRadialGradient(ox - rx * 0.3, ey - ry * 0.35, 0, ox, ey, Math.max(rx, ry) * 1.1);
        g.addColorStop(0, '#3b3352'); g.addColorStop(0.55, '#17121f'); g.addColorStop(1, '#0a0810');
        c.fillStyle = g; c.beginPath(); c.ellipse(ox, ey, rx, ry, 0, 0, 2 * Math.PI); c.fill();
        if (!pequeno) {   // luz refletida embaixo (bolinha de vidro)
          c.strokeStyle = rgba(c2, 0.55); c.lineWidth = Math.max(0.8, R * 0.022);
          c.beginPath(); c.ellipse(ox, ey, rx * 0.78, ry * 0.8, 0, 0.25 * Math.PI, 0.75 * Math.PI); c.stroke();
        }
        c.fillStyle = 'rgba(255,255,255,.96)';
        c.beginPath(); c.ellipse(ox - rx * 0.3, ey - ry * 0.36, rx * 0.36, ry * 0.3, -0.4, 0, 2 * Math.PI); c.fill();
        if (!pequeno) { c.fillStyle = 'rgba(255,255,255,.75)'; c.beginPath(); c.arc(ox + rx * 0.34, ey + ry * 0.34, rx * 0.15, 0, 2 * Math.PI); c.fill(); }
      }
    }
    // boquinha bordada
    if (R >= 11 && !estaTonta) {
      const my = ey + R * 0.25, mw = R * 0.075;
      c.strokeStyle = escuro; c.lineWidth = Math.max(1, R * 0.04);
      if (est === FALANDO) {
        const m = R * (0.04 + 0.1 * Math.abs(Math.sin(t * 9)));
        c.fillStyle = '#3a1020'; c.beginPath(); c.ellipse(ex, my + m * 0.3, mw * 1.1, m * 0.7 + R * 0.02, 0, 0, 2 * Math.PI); c.fill();
      } else if (est === FELIZ) {
        c.fillStyle = '#3a1020'; c.beginPath(); c.moveTo(ex - mw * 1.4, my - R * 0.01); c.quadraticCurveTo(ex, my + R * 0.16, ex + mw * 1.4, my - R * 0.01); c.closePath(); c.fill();
        c.fillStyle = '#ff7a9a'; c.beginPath(); c.ellipse(ex, my + R * 0.05, mw * 0.7, R * 0.025, 0, 0, 2 * Math.PI); c.fill();
      } else if (est === PRECISA || est === OUVINDO) {
        c.fillStyle = '#3a1020'; c.beginPath(); c.ellipse(ex, my + R * 0.02, mw * 0.55, R * 0.045, 0, 0, 2 * Math.PI); c.fill();
      } else {   // "w" de bichinho
        c.beginPath(); c.moveTo(ex - mw * 1.25, my - R * 0.012);
        c.quadraticCurveTo(ex - mw * 0.62, my + R * 0.06, ex, my); c.quadraticCurveTo(ex + mw * 0.62, my + R * 0.06, ex + mw * 1.25, my - R * 0.012);
        c.stroke();
      }
    }
  }

  /** Anel de notificação: n > 0 = anel com o número de mensagens não lidas; 0 = sem anel. */
  setAnel(n) { this.anel = Math.max(0, Math.floor(Number(n) || 0)); }
  setNovidade(n) { this.novidade = !!n; }
  setSono(s) { this.sono = Math.max(0, Math.min(1, s)); }
  setEncaixe(k, lado, parede = NaN) { this.encaixe = k; this.lado = lado; this.parede = parede; }
  setEstado(e) {
    if (e === this.est) return;
    this.est = e;
    if (e === FELIZ) this.felizAte = performance.now() + 1400;
    this.splat();
  }
  splat() { this.splatEm = performance.now(); }
  tonta() { this.tontaAte = performance.now() + 1800; this.splat(); }
  carinho() { this.coracaoEm = performance.now(); this.setEstado(FELIZ); this.felizAte = this.coracaoEm + 1400; this.splat(); }
  /** olhar para um ponto (x, y de -1 a 1) ou null para voltar a passear */
  olhar(p) { this.olharPara = p; }
  parar() { todas.delete(this); }

  desenhar() {
    const cv = this.canvas, dpr = window.devicePixelRatio || 1;
    const Wc = cv.clientWidth, Hc = cv.clientHeight;
    if (!Wc || !Hc) return;
    if (cv.width !== Math.round(Wc * dpr) || cv.height !== Math.round(Hc * dpr)) { cv.width = Math.round(Wc * dpr); cv.height = Math.round(Hc * dpr); }
    const c = this.ctx;
    c.setTransform(dpr, 0, 0, dpr, 0, 0);
    c.clearRect(0, 0, Wc, Hc);
    const agora = performance.now(), t = (agora - this.t0) / 1000;
    const W = Wc, H = Hc, mini = this.mini, fm = this.forma;
    const L = mini ? Math.min(W, H) : H;
    const R = L * (mini ? 0.36 : 0.29);
    if (this.est === FELIZ && agora > this.felizAte) this.est = PARADO;
    const est = this.est;

    const alvo1 = est === PARADO ? this.base[0] : mistura(this.base[0], TOM[est][0], FORCA[est]);
    const alvo2 = est === PARADO ? this.base[1] : mistura(this.base[1], TOM[est][1], FORCA[est]);
    this.c1 = mistura(this.c1, alvo1, 0.10);
    this.c2 = mistura(this.c2, alvo2, 0.10);
    const c1 = this.c1, c2 = this.c2;

    const enc = this.encaixe, lado = this.lado;
    const cx = W / 2;
    let achata = 1 - 0.38 * enc;
    if (!Number.isNaN(this.parede)) achata = Math.max(achata, (this.parede + 0.16 * R) / R);
    let cy = H * (mini ? 0.55 : 0.56);
    if (mini && (fm === 'agua-viva' || fm === 'fantasma')) cy -= R * 0.12;   // tentáculos/barra precisam de espaço embaixo
    else if (mini && fm === 'polvo') cy -= R * 0.07;
    const cy0 = cy, livre = 1 - enc * 0.7;
    cy += Math.sin(t * (est === PENSANDO ? 4.5 : est === PRECISA ? 7 : 1.8 - this.sono * 0.9)) * R * (est === PENSANDO ? 0.035 : est === PRECISA ? 0.05 : 0.06) * livre;
    const estaTonta = agora < this.tontaAte;

    // gelatina: mola amortecida + respiração + fala
    const ts = (agora - this.splatEm) / 1000;
    const mola = ts < 1.2 ? Math.exp(-ts * 5) * Math.sin(ts * 22) * 0.10 : 0;
    const resp = Math.sin(t * 1.6) * 0.018;
    const fala = est === FALANDO ? Math.abs(Math.sin(t * 9)) * 0.045 : 0;
    const sx = 1 + mola + resp - fala * 0.5, sy = 1 - mola - resp + fala;

    // contorno da forma; a gota gira para apontar para dentro quando encaixada (as outras só achatam na parede)
    const rot = fm === 'gota' ? (-lado * 90 * enc) * Math.PI / 180 : 0, cr = Math.cos(rot), sr = Math.sin(rot);
    const ondula = est === PENSANDO ? 0.045 : est === OUVINDO ? 0.035 : 0.02;
    const N = 90;
    const contorno = (k, pts) => {
      const p = new Path2D();
      for (let i = 0; i <= N; i++) {
        const a = 2 * Math.PI * i / N;
        const raio = R * k * raioForma(fm, a, t, ondula);
        const x = raio * Math.cos(a), y = raio * Math.sin(a);
        let xr = x * cr - y * sr; const yr = x * sr + y * cr;
        if (lado * xr > 0) xr *= achata;
        const px = cx + xr * sx, py = cy + yr * sy;
        if (pts) pts.push(px, py);
        if (i === 0) p.moveTo(px, py); else p.lineTo(px, py);
      }
      p.closePath();
      return p;
    };
    const pts = [];
    const forma = contorno(1, pts);

    // pelúcia pré-renderizada (quando a imagem já carregou); senão, o desenho em código
    const tamPx = R * (window.devicePixelRatio || 1), tamSpr = tamPx > 70 ? 512 : tamPx > 34 ? 256 : 128;
    const spr = pelucia(fm, tamSpr, c1, c2);
    if (spr) {
      const base = pelImgs.get(fm + '-' + tamSpr);
      // sombra macia no chão (fica parada enquanto o corpo flutua)
      const chao = cy0 + R * Math.min(1.25, base.baixo || 1) * (mini ? 0.96 : 1.0);
      const sw = R * (mini ? 0.95 : 1.05) * (1 - 0.3 * enc), sh2 = R * (mini ? 0.2 : 0.24);
      const sg = c.createRadialGradient(cx, chao, 0, cx, chao, sw);
      sg.addColorStop(0, `rgba(0,0,0,${mini ? 0.5 : 0.6})`); sg.addColorStop(0.5, 'rgba(0,0,0,.28)'); sg.addColorStop(1, 'rgba(0,0,0,0)');
      c.save(); c.translate(cx, chao); c.scale(1, sh2 / sw); c.translate(-cx, -chao);
      c.fillStyle = sg; c.beginPath(); c.arc(cx, chao, sw, 0, 2 * Math.PI); c.fill(); c.restore();
      // brilho colorido em volta (só o grande)
      if (!mini) {
        const gl = c.createRadialGradient(cx, cy, R * 0.6, cx, cy, R * 1.7);
        gl.addColorStop(0, rgba(c2, 0.22)); gl.addColorStop(1, rgba(c2, 0));
        c.fillStyle = gl; c.fillRect(cx - R * 2, cy - R * 2, R * 4, R * 4);
      }
      const esc = R / (PEL.r * spr.width);
      const meia = 1 - (1 - achata) / 2;
      c.save();
      c.translate(cx - lado * R * (1 - achata) * 0.5, cy);
      c.rotate(rot);
      c.scale(esc * sx * meia, esc * sy);
      c.imageSmoothingEnabled = true; c.imageSmoothingQuality = 'high';
      c.drawImage(spr, -PEL.cx * spr.width, -PEL.cy * spr.width);
      c.restore();
    } else {
    // água-viva: tentáculos de feltro balançando atrás do corpo
    if (fm === 'agua-viva') {
      c.save(); c.lineCap = 'round'; c.lineWidth = R * 0.1;
      const comp = R * (mini ? 0.62 : 0.78);
      for (let k = 0; k < 5; k++) {
        const x0 = cx + (k - 2) * R * 0.3 * achata, y0 = cy + R * 0.45;
        c.strokeStyle = rgba(k % 2 ? c1 : c2, 0.85);
        c.beginPath(); c.moveTo(x0, y0);
        for (let j = 1; j <= 6; j++) c.lineTo(x0 + Math.sin(t * 2.6 + k * 1.3 + j * 0.9) * R * 0.07 * j / 3, y0 + comp * j / 6);
        c.stroke();
      }
      c.restore();
    }

    // corpo com sombra colorida em volta (no retratinho, só uma beirada macia)
    c.save();
    if (!mini) { c.shadowColor = rgba(c2, 110 / 255); c.shadowBlur = R * 0.38 * 2; c.shadowOffsetY = R * 0.14; }
    else { c.shadowColor = rgba(c2, 0.5); c.shadowBlur = Math.max(1, R * 0.1); }
    const gr = c.createLinearGradient(cx - R, cy - R * 1.2, cx + R * 0.8, cy + R);
    gr.addColorStop(0, hex(c1)); gr.addColorStop(1, hex(c2));
    c.fillStyle = gr;
    c.fill(forma);
    c.restore();

    }

    // anel de "pensando" (girando), de "ouvindo" (pulsando) e de "precisa de você"
    c.lineCap = 'round';
    if (!mini && est === PENSANDO) {
      c.lineWidth = R * 0.07;
      const rr = R * 1.42, ang = ((t * 260) % 360) * Math.PI / 180;
      c.strokeStyle = 'rgba(255,255,255,.86)'; c.beginPath(); c.arc(cx, cy, rr, ang, ang + 70 * Math.PI / 180); c.stroke();
      c.strokeStyle = 'rgba(255,255,255,.43)'; c.beginPath(); c.arc(cx, cy, rr, ang + Math.PI, ang + Math.PI + 40 * Math.PI / 180); c.stroke();
    }
    if (!mini && est === OUVINDO) {
      c.lineWidth = R * 0.06;
      for (let k = 0; k < 2; k++) {
        const f = ((t * 0.9) + k * 0.5) % 1;
        c.strokeStyle = `rgba(255,160,180,${0.78 * (1 - f)})`; c.beginPath(); c.arc(cx, cy, R * (1.1 + 0.45 * f), 0, 2 * Math.PI); c.stroke();
      }
    }
    if (est === PRECISA) {   // no retratinho também (é o "precisa de você" das listas e do dock), mas sem sair do quadro
      c.lineWidth = Math.max(1.5, R * 0.08);
      const f = (t * 1.4) % 1;
      c.strokeStyle = `rgba(253,186,116,${0.9 * (1 - f)})`; c.beginPath(); c.arc(cx, cy, R * (mini ? 1.04 + 0.22 * f : 1.05 + 0.5 * f), 0, 2 * Math.PI); c.stroke();
    }

    if (!spr) {
    // feltro: volume macio (luz em cima, sombra na beirada), textura de fibras, brilho fosco e a costura
    c.save();
    c.clip(forma);
    const luz = c.createRadialGradient(cx - R * 0.35, cy - R * 0.5, 0, cx - R * 0.35, cy - R * 0.5, R * 1.3);
    luz.addColorStop(0, 'rgba(255,255,255,.30)'); luz.addColorStop(1, 'rgba(255,255,255,0)');
    c.fillStyle = luz; c.fillRect(cx - R * 2, cy - R * 2, R * 4, R * 4);
    const fundo = c.createRadialGradient(cx, cy + R * 0.1, R * 0.5, cx, cy + R * 0.1, R * 1.45);
    fundo.addColorStop(0, rgba(escurecer(c2), 0)); fundo.addColorStop(1, rgba(escurecer(c2), 0.42));
    c.fillStyle = fundo; c.fillRect(cx - R * 2, cy - R * 2, R * 4, R * 4);
    if (!this.padrao || this.padraoCtx !== c) { this.padrao = c.createPattern(feltro(), 'repeat'); this.padraoCtx = c; }
    if (this.padrao) {
      const esc = Math.max(0.6, Math.min(1.6, R / 30));
      if (this.padrao.setTransform && typeof DOMMatrix !== 'undefined') this.padrao.setTransform(new DOMMatrix([esc, 0, 0, esc, 0, 0]));
      c.fillStyle = this.padrao; c.fillRect(cx - R * 2, cy - R * 2, R * 4, R * 4);
    }
    c.fillStyle = 'rgba(255,255,255,.26)';
    c.save(); c.translate(cx - R * 0.48, cy - R * 0.38); c.rotate(-35 * Math.PI / 180);
    c.beginPath(); c.ellipse(0, 0, R * 0.24, R * 0.1, 0, 0, 2 * Math.PI); c.fill(); c.restore();
    c.restore();
    if (R >= 11) {
      const costura = contorno(0.82);
      c.lineWidth = Math.max(0.8, R * 0.03);
      c.strokeStyle = rgba(escurecer(c2), 0.22); c.stroke(costura);
      c.setLineDash([R * 0.075, R * 0.065]);
      c.lineDashOffset = R * 0.02;
      c.strokeStyle = 'rgba(255,255,255,.42)'; c.stroke(costura);
      c.setLineDash([]);
    }
    // beirada felpuda: pelinhos saindo do contorno
    if (R >= 12) {
      c.lineWidth = Math.max(0.6, R * 0.022); c.lineCap = 'round';
      for (const pe of this.pelos) {
        const i = Math.floor(pe.u * N) * 2, x = pts[i], y = pts[i + 1];
        const a = Math.atan2(y - cy, x - cx) + pe.a, l = R * pe.l;
        c.strokeStyle = pe.claro ? rgba(c1, 0.4) : rgba(c2, 0.35);
        c.beginPath(); c.moveTo(x - Math.cos(a) * l * 0.6, y - Math.sin(a) * l * 0.6); c.lineTo(x + Math.cos(a) * l, y + Math.sin(a) * l); c.stroke();
      }
    } else {
      c.lineWidth = Math.max(0.6, R * 0.04); c.strokeStyle = 'rgba(255,255,255,.18)'; c.stroke(forma);
    }

    }

    // olhar: passeia; encaixada, espia para dentro; pensando, olha para cima
    if (agora > this.proxOlhar) {
      this.alvoX = (Math.random() * 2 - 1) * 0.8; this.alvoY = (Math.random() * 2 - 1) * 0.5;
      this.proxOlhar = agora + 1500 + Math.random() * 2500;
    }
    let ax = this.alvoX, ay = this.alvoY;
    if (this.olharPara) { ax = this.olharPara[0]; ay = this.olharPara[1]; }
    else if (enc > 0.5) { ax = -lado * 0.9; ay = 0.1; }
    if (est === PENSANDO) { ax = Math.sin(t * 1.3) * 0.6; ay = -0.8; }
    if (est === OUVINDO || est === FALANDO || est === PRECISA) { ax = 0; ay = 0; }
    this.gx += (ax - this.gx) * 0.12; this.gy += (ay - this.gy) * 0.12;
    if (agora > this.proxPiscar) { this.piscarAte = agora + 150; this.proxPiscar = agora + 2200 + Math.random() * 3000; }
    const abre = agora < this.piscarAte ? 0.12 : 1;

    const ex = cx - lado * enc * R * 0.42 + this.gx * R * 0.16;
    const ey = cy + R * (fm === 'agua-viva' ? -0.06 : fm === 'gota' ? 0.08 : 0.02) + this.gy * R * 0.12;
    const esp = R * 0.5;
    const sonoAgora = est === PARADO ? this.sono : this.sono * 0.3;
    this.desenharRosto(c, ex, ey, R, esp, abre, est, estaTonta, sonoAgora, t, c2);

    this.desenharRoupa(c, ex, ey, R, esp, t);

    if (!mini && agora - this.coracaoEm < 1400) {
      const f = (agora - this.coracaoEm) / 1400;
      this.coracao(c, cx + R * 0.6 * (1 - enc) - lado * enc * R * 0.6, cy - R * (1.1 + 0.9 * f), R * 0.32 * (0.6 + 0.6 * f), 1 - f);
    }
    if (!mini && sonoAgora > 0.45 && est === PARADO) {
      c.font = `bold ${R * 0.42}px sans-serif`;
      for (let k = 0; k < 2; k++) {
        const f = ((t * 0.35) + k * 0.5) % 1;
        c.fillStyle = `rgba(255,255,255,${0.86 * (1 - f)})`;
        c.fillText('z', ex - lado * enc * R * 0.4 + R * 0.5 * (1 - enc) + f * R * 0.3, ey - R * (0.9 + f * 0.7));
      }
    }
    if (this.anel > 0) this.desenharAnel(c, cx, cy, R, W, H, t, enc, lado);
    else if (this.novidade) {   // bolinha de mensagem nova
      const bx = cx - lado * enc * R * 0.55 + (1 - enc) * R * 0.75, by = cy - R * 0.8, pulso = 1 + 0.12 * Math.sin(t * 6);
      c.fillStyle = '#fff'; c.beginPath(); c.arc(bx, by, R * 0.2 * pulso, 0, 2 * Math.PI); c.fill();
      c.fillStyle = '#FF3B5C'; c.beginPath(); c.arc(bx, by, R * 0.14 * pulso, 0, 2 * Math.PI); c.fill();
    }
  }

  /** Anel de notificação: aro rosado em volta do boneco + selozinho com quantas mensagens não lidas. */
  desenharAnel(c, cx, cy, R, W, H, t, enc, lado) {
    const rr = R * (this.mini ? 1.2 : 1.3), pulso = 0.75 + 0.25 * Math.sin(t * 3);
    c.lineWidth = Math.max(1.5, R * 0.07);
    c.strokeStyle = `rgba(255,59,92,${0.85 * pulso})`;
    c.beginPath(); c.arc(cx, cy, rr, 0, 2 * Math.PI); c.stroke();
    const br = Math.max(7, R * (this.mini ? 0.34 : 0.26));
    const ang = enc > 0.5 ? (lado > 0 ? -135 : -45) * Math.PI / 180 : -45 * Math.PI / 180;   // encaixada: o selo fica do lado de dentro
    const bx = Math.max(br + 1, Math.min(W - br - 1, cx + rr * Math.cos(ang))), by = Math.max(br + 1, Math.min(H - br - 1, cy + rr * Math.sin(ang)));
    const txt = this.anel > 9 ? '9+' : String(this.anel);
    c.fillStyle = '#fff'; c.beginPath(); c.arc(bx, by, br + Math.max(1, br * 0.15), 0, 2 * Math.PI); c.fill();
    c.fillStyle = '#FF3B5C'; c.beginPath(); c.arc(bx, by, br, 0, 2 * Math.PI); c.fill();
    c.fillStyle = '#fff'; c.font = `bold ${Math.round(br * (txt.length > 1 ? 1.05 : 1.25))}px sans-serif`;
    c.textAlign = 'center'; c.textBaseline = 'middle';
    c.fillText(txt, bx, by + br * 0.06);
    c.textAlign = 'start'; c.textBaseline = 'alphabetic';
  }

  coracao(c, x, y, k, alfa) {
    c.fillStyle = `rgba(255,92,138,${alfa})`;
    c.beginPath(); c.moveTo(x, y + k * 0.9);
    c.bezierCurveTo(x - k * 1.6, y - k * 0.2, x - k * 0.7, y - k * 1.3, x, y - k * 0.4);
    c.bezierCurveTo(x + k * 0.7, y - k * 1.3, x + k * 1.6, y - k * 0.2, x, y + k * 0.9);
    c.fill();
  }

  /** Roupinhas (sempre em pé, presas acima dos olhos). */
  desenharRoupa(c, ex, ey, R, esp, t) {
    const roupa = this.roupa;
    if (!roupa || roupa === 'nenhuma' || roupa === 'auto') return;
    const topo = ey - R * 0.62;
    c.save();
    // os enfeites pendem para +x; encostada na borda direita, espelha para cair para dentro da tela
    if (this.encaixe > 0.5 && this.lado > 0) { c.translate(ex, 0); c.scale(-1, 1); c.translate(-ex, 0); }
    switch (roupa) {
      case 'chapeu': {
        const b = R * 0.40, hgt = R * 0.95, ax = ex + R * 0.1;
        const q = new Path2D(); q.moveTo(ex - b, topo); q.lineTo(ex + b, topo); q.lineTo(ax, topo - hgt); q.closePath();
        const g = c.createLinearGradient(ex - b, topo, ex + b, topo - hgt); g.addColorStop(0, '#F472B6'); g.addColorStop(1, '#FACC15');
        c.fillStyle = g; c.fill(q);
        c.save(); c.clip(q); c.strokeStyle = 'rgba(255,255,255,.78)'; c.lineWidth = R * 0.07;
        for (let k = 1; k <= 3; k++) { c.beginPath(); c.moveTo(ex - b, topo - hgt * k / 4 + R * 0.12); c.lineTo(ex + b, topo - hgt * k / 4 - R * 0.12); c.stroke(); }
        c.restore();
        c.fillStyle = '#60A5FA'; c.beginPath(); c.arc(ax, topo - hgt, R * 0.12, 0, 2 * Math.PI); c.fill();
        break;
      }
      case 'gorro': {
        const b = R * 0.52;
        c.fillStyle = '#DC2626';
        c.beginPath(); c.moveTo(ex - b, topo);
        c.bezierCurveTo(ex - b * 0.6, topo - R * 0.9, ex + b * 0.9, topo - R * 1.05, ex + b * 1.35, topo - R * 0.35);
        c.lineTo(ex + b, topo); c.closePath(); c.fill();
        c.fillStyle = '#fff';
        c.beginPath(); c.roundRect(ex - b * 1.1, topo - R * 0.13, b * 2.2, R * 0.26, R * 0.13); c.fill();
        c.beginPath(); c.arc(ex + b * 1.35, topo - R * 0.35, R * 0.14, 0, 2 * Math.PI); c.fill();
        break;
      }
      case 'coroa': {
        const b = R * 0.40, hgt = R * 0.45;
        const g = c.createLinearGradient(ex, topo - hgt, ex, topo); g.addColorStop(0, '#FDE68A'); g.addColorStop(1, '#F59E0B');
        c.fillStyle = g;
        c.beginPath(); c.moveTo(ex - b, topo); c.lineTo(ex - b, topo - hgt); c.lineTo(ex - b * 0.5, topo - hgt * 0.45);
        c.lineTo(ex, topo - hgt * 1.15); c.lineTo(ex + b * 0.5, topo - hgt * 0.45); c.lineTo(ex + b, topo - hgt); c.lineTo(ex + b, topo); c.closePath(); c.fill();
        c.fillStyle = '#EF4444'; c.beginPath(); c.arc(ex, topo - hgt * 0.35, R * 0.06, 0, 2 * Math.PI); c.fill();
        c.fillStyle = '#3B82F6';
        for (const s of [-1, 1]) { c.beginPath(); c.arc(ex + s * b * 0.6, topo - hgt * 0.3, R * 0.05, 0, 2 * Math.PI); c.fill(); }
        break;
      }
      case 'laco': {   // laço de fita: grande, vermelho-cereja com contorno escuro (aparece até numa gota rosa)
        const x = ex + R * 0.38, y = topo - R * 0.06, k = R * 0.34;
        const alca = s => { const p = new Path2D();
          p.moveTo(x, y); p.bezierCurveTo(x + s * k * 0.5, y - k * 1.15, x + s * k * 1.55, y - k * 0.95, x + s * k * 1.35, y);
          p.bezierCurveTo(x + s * k * 1.55, y + k * 0.95, x + s * k * 0.5, y + k * 1.15, x, y); return p; };
        const fita = s => { const p = new Path2D();
          p.moveTo(x - k * 0.1 * s, y + k * 0.2); p.lineTo(x + s * k * 0.55, y + k * 1.25); p.lineTo(x + s * k * 0.3, y + k * 1.12);
          p.lineTo(x + s * k * 0.18, y + k * 1.32); p.lineTo(x + s * k * 0.12, y + k * 0.3); p.closePath(); return p; };
        const g = c.createLinearGradient(x, y - k, x, y + k); g.addColorStop(0, '#FB7185'); g.addColorStop(1, '#BE123C');
        c.lineJoin = 'round';
        for (const s of [-1, 1]) {   // halo claro por baixo (separa do corpo) + fita + alça
          c.strokeStyle = 'rgba(255,255,255,.55)'; c.lineWidth = R * 0.09; c.stroke(fita(s)); c.stroke(alca(s));
        }
        for (const s of [-1, 1]) {
          c.fillStyle = '#9F1239'; c.fill(fita(s));
          c.fillStyle = g; c.fill(alca(s));
          c.strokeStyle = '#881337'; c.lineWidth = R * 0.035; c.stroke(alca(s));
          c.strokeStyle = 'rgba(255,255,255,.5)'; c.lineWidth = R * 0.03; c.lineCap = 'round';   // brilho do cetim
          c.beginPath(); c.moveTo(x + s * k * 0.45, y - k * 0.55); c.quadraticCurveTo(x + s * k * 0.95, y - k * 0.75, x + s * k * 1.15, y - k * 0.35); c.stroke();
        }
        c.fillStyle = '#9F1239'; c.beginPath(); c.ellipse(x, y, k * 0.3, k * 0.38, 0, 0, 2 * Math.PI); c.fill();
        c.strokeStyle = '#881337'; c.lineWidth = R * 0.03; c.stroke();
        break;
      }
      case 'flor': {
        const x = ex + R * 0.45, y = topo, k = R * 0.13;
        c.fillStyle = '#fff';
        for (let i = 0; i < 5; i++) { const a = t * 0.4 + i * Math.PI * 2 / 5; c.beginPath(); c.arc(x + Math.cos(a) * k * 1.3, y + Math.sin(a) * k * 1.3, k, 0, 2 * Math.PI); c.fill(); }
        c.fillStyle = '#FACC15'; c.beginPath(); c.arc(x, y, k * 0.9, 0, 2 * Math.PI); c.fill();
        break;
      }
      case 'oculos': {
        const w = esp * 0.5 + R * 0.16, hh = R * 0.26;
        c.fillStyle = 'rgba(17,24,39,.94)';
        for (const s of [-1, 1]) { const ox = ex + s * esp / 2; c.beginPath(); c.roundRect(ox - w / 2, ey - hh / 2, w, hh, hh * 0.45); c.fill(); }
        c.strokeStyle = 'rgba(17,24,39,.94)'; c.lineWidth = R * 0.05;
        c.beginPath(); c.moveTo(ex - esp / 2 + w / 2, ey - hh * 0.2); c.lineTo(ex + esp / 2 - w / 2, ey - hh * 0.2); c.stroke();
        c.strokeStyle = 'rgba(255,255,255,.59)'; c.lineWidth = R * 0.035;
        for (const s of [-1, 1]) { const ox = ex + s * esp / 2; c.beginPath(); c.moveTo(ox - w * 0.3, ey - hh * 0.1); c.lineTo(ox - w * 0.1, ey - hh * 0.32); c.stroke(); }
        break;
      }
      case 'fones': {
        const rr = R * 0.78;
        c.strokeStyle = '#1F2937'; c.lineWidth = R * 0.1; c.lineCap = 'round';
        c.beginPath(); c.ellipse(ex, ey - rr * 0.05, rr, rr, 0, 200 * Math.PI / 180, 340 * Math.PI / 180); c.stroke();
        c.fillStyle = '#374151';
        for (const s of [-1, 1]) { const ox = ex + s * rr * 0.92; c.beginPath(); c.roundRect(ox - R * 0.13, ey - R * 0.38, R * 0.26, R * 0.4, R * 0.1); c.fill(); }
        break;
      }
      case 'oculos_grau': {
        const rr = R * 0.2;
        c.lineCap = 'round';
        for (const s of [-1, 1]) {
          const ox = ex + s * esp / 2;
          c.fillStyle = 'rgba(255,255,255,.15)'; c.beginPath(); c.arc(ox, ey, rr, 0, 2 * Math.PI); c.fill();
          c.strokeStyle = '#4A3426'; c.lineWidth = R * 0.055; c.stroke();
          c.beginPath(); c.moveTo(ox + s * rr, ey - rr * 0.2); c.lineTo(ox + s * (rr + R * 0.22), ey - rr * 0.45); c.stroke();
        }
        c.beginPath(); c.ellipse(ex, ey - rr * 0.2, esp / 2 - rr * 0.9, rr * 0.35, 0, 200 * Math.PI / 180, 340 * Math.PI / 180); c.stroke();
        c.strokeStyle = 'rgba(255,255,255,.67)'; c.lineWidth = R * 0.03;
        for (const s of [-1, 1]) { const ox = ex + s * esp / 2; c.beginPath(); c.arc(ox, ey, rr * 0.7, 200 * Math.PI / 180, 250 * Math.PI / 180); c.stroke(); }
        break;
      }
      case 'oculos_coracao': {
        const k = R * 0.2;
        c.lineCap = 'round';
        for (const s of [-1, 1]) {
          const ox = ex + s * esp / 2, oy = ey + k * 0.05;
          c.beginPath(); c.moveTo(ox, oy + k * 0.95);
          c.bezierCurveTo(ox - k * 1.7, oy - k * 0.1, ox - k * 0.8, oy - k * 1.35, ox, oy - k * 0.45);
          c.bezierCurveTo(ox + k * 0.8, oy - k * 1.35, ox + k * 1.7, oy - k * 0.1, ox, oy + k * 0.95);
          c.fillStyle = 'rgba(225,29,72,.95)'; c.fill();
          c.strokeStyle = '#9F1239'; c.lineWidth = R * 0.035; c.stroke();
          c.strokeStyle = 'rgba(255,255,255,.67)';
          c.beginPath(); c.moveTo(ox - k * 0.65, oy - k * 0.35); c.lineTo(ox - k * 0.35, oy - k * 0.62); c.stroke();
        }
        c.strokeStyle = '#9F1239'; c.lineWidth = R * 0.05;
        c.beginPath(); c.moveTo(ex - esp / 2 + k * 0.7, ey - k * 0.35); c.lineTo(ex + esp / 2 - k * 0.7, ey - k * 0.35); c.stroke();
        break;
      }
      case 'cartola': {
        c.translate(ex, topo); c.rotate(10 * Math.PI / 180); c.translate(-ex, -topo);
        const b = R * 0.56, cw = R * 0.36, hgt = R * 0.72;
        const g = c.createLinearGradient(ex - cw, 0, ex + cw, 0); g.addColorStop(0, '#374151'); g.addColorStop(1, '#111827');
        c.fillStyle = g; c.beginPath(); c.roundRect(ex - cw, topo - hgt, cw * 2, hgt, R * 0.05); c.fill();
        c.fillStyle = '#DC2626'; c.fillRect(ex - cw, topo - R * 0.2, cw * 2, R * 0.12);
        c.fillStyle = '#1F2937'; c.beginPath(); c.roundRect(ex - b, topo - R * 0.07, b * 2, R * 0.14, R * 0.07); c.fill();
        c.fillStyle = 'rgba(255,255,255,.24)'; c.fillRect(ex - cw * 0.8, topo - hgt + R * 0.04, cw * 0.25, hgt - R * 0.28);
        break;
      }
      case 'bone': {   // encaixado na cabeça: mais largo, mais baixo, com a barra curva e uma sombrinha no corpo
        const b = R * 0.64, base = topo + R * 0.12, alt = R * 0.6, cv = R * 0.1;
        const copa = new Path2D();
        copa.ellipse(ex, base, b, alt, 0, Math.PI, 2 * Math.PI);
        copa.ellipse(ex, base, b, cv, 0, 0, Math.PI);   // a barra acompanha a curva da testa
        c.fillStyle = 'rgba(0,0,0,.2)'; c.beginPath(); c.ellipse(ex, base + R * 0.04, b * 0.96, cv * 1.25, 0, 0, Math.PI); c.fill();   // sombra na cabeça
        c.fillStyle = '#1D4ED8';   // aba
        c.beginPath(); c.ellipse(ex + b * 0.95, base + cv * 0.55, b * 0.62, R * 0.1, 0.08, 0, 2 * Math.PI); c.fill();
        const g = c.createLinearGradient(0, base - alt, 0, base); g.addColorStop(0, '#3B82F6'); g.addColorStop(1, '#2563EB');
        c.fillStyle = g; c.fill(copa);
        c.strokeStyle = 'rgba(255,255,255,.43)'; c.lineWidth = R * 0.03;
        c.beginPath(); c.moveTo(ex, base - alt + R * 0.02); c.lineTo(ex, base + cv * 0.9); c.stroke();
        c.strokeStyle = '#1E40AF'; c.lineWidth = R * 0.045; c.beginPath(); c.ellipse(ex, base, b * 0.99, cv, 0, 0.05, Math.PI - 0.05); c.stroke();
        c.fillStyle = '#1E40AF'; c.beginPath(); c.arc(ex, base - alt, R * 0.065, 0, 2 * Math.PI); c.fill();
        break;
      }
      case 'orelhas': {   // orelhas de pelúcia na cor da gota: feltro com pelinhos e o miolo rosado (sem tiara)
        const c1 = this.c1, c2 = this.c2;
        for (const s of [-1, 1]) {
          const bx = ex + s * R * 0.46, by = topo + R * 0.06, tx = ex + s * R * 0.7, ty = topo - R * 0.72, w = R * 0.3;
          const ext = new Path2D();
          ext.moveTo(bx - w, by);
          ext.quadraticCurveTo(bx - w * 0.75 + s * R * 0.08, ty + R * 0.12, tx, ty);
          ext.quadraticCurveTo(bx + w * 0.75 + s * R * 0.08, ty + R * 0.16, bx + w, by);
          ext.quadraticCurveTo(bx, by + R * 0.1, bx - w, by); ext.closePath();
          const g = c.createLinearGradient(tx, ty, bx, by); g.addColorStop(0, rgba(c1, 1)); g.addColorStop(1, rgba(c2, 1));
          c.fillStyle = g; c.fill(ext);
          if (this.padrao && this.padraoCtx === c) { c.save(); c.clip(ext); c.fillStyle = this.padrao; c.fillRect(tx - R, ty - R * 0.2, R * 2, R * 1.2); c.restore(); }   // a mesma textura de feltro do corpo
          c.strokeStyle = rgba(escurecer(c2), 0.55); c.lineWidth = R * 0.03; c.stroke(ext);
          // pelinhos na beirada de cima
          c.strokeStyle = rgba(c1, 0.9); c.lineWidth = R * 0.018; c.lineCap = 'round';
          for (let i = 1; i < 8; i++) {
            const f = i / 8, lx = (bx - w) + (tx - (bx - w)) * f, ly = by + (ty - by) * f, rx = (bx + w) + (tx - (bx + w)) * f;
            for (const [px, dx] of [[lx, -1], [rx, 1]]) { c.beginPath(); c.moveTo(px, ly); c.lineTo(px + dx * R * 0.04, ly - R * 0.03); c.stroke(); }
          }
          const inn = new Path2D();
          inn.moveTo(bx - w * 0.48, by - R * 0.02);
          inn.quadraticCurveTo(bx - w * 0.3 + s * R * 0.06, ty + R * 0.3, tx - s * R * 0.03, ty + R * 0.16);
          inn.quadraticCurveTo(bx + w * 0.3 + s * R * 0.06, ty + R * 0.32, bx + w * 0.48, by - R * 0.02);
          inn.quadraticCurveTo(bx, by + R * 0.03, bx - w * 0.48, by - R * 0.02); inn.closePath();
          const gi = c.createLinearGradient(tx, ty, bx, by); gi.addColorStop(0, '#FBCFE8'); gi.addColorStop(1, '#F472B6');
          c.fillStyle = gi; c.fill(inn);
        }
        break;
      }
    }
    c.restore();
  }
}

/** Ícones do app (mesmos desenhos do Icone.java, em SVG). */
const ICONES = {
  // conjunto do Visual 2 (traço 2px, 24×24) — usados no lugar de emojis na interface
  copiar: '<rect x="8.5" y="8.5" width="11" height="11" rx="2.2"/><path d="M15.5 8.5V6.2A1.7 1.7 0 0013.8 4.5H6.2A1.7 1.7 0 004.5 6.2v7.6a1.7 1.7 0 001.7 1.7h2.3"/>',
  responder: '<path d="M9.5 7L4.5 12l5 5"/><path d="M4.5 12H14a5.5 5.5 0 015.5 5.5V19"/>',
  ouvir: '<path d="M4.5 9.5v5h3.2l4.3 3.6V5.9L7.7 9.5z"/><path d="M15.5 9a4 4 0 010 6M18 6.5a7.5 7.5 0 010 11"/>',
  mic: '<rect x="9" y="3.5" width="6" height="11" rx="3"/><path d="M5.5 11.5a6.5 6.5 0 0013 0M12 18v2.5"/>',
  seta: '<path d="M9 6l6 6-6 6"/>',
  seta_baixo: '<path d="M6 9l6 6 6-6"/>',
  computador: '<rect x="3.5" y="4.5" width="17" height="11.5" rx="2"/><path d="M8.5 19.5h7M12 16v3.5"/>',
  celular: '<rect x="7" y="3" width="10" height="18" rx="2.4"/><path d="M11 17.5h2"/>',
  nuvem: '<path d="M7 18.5h10a4 4 0 00.6-7.95A5.5 5.5 0 006.9 9.6 4.5 4.5 0 007 18.5z"/>',
  pasta: '<path d="M3.5 7.5A1.5 1.5 0 015 6h4.5l2 2H19a1.5 1.5 0 011.5 1.5v8A1.5 1.5 0 0119 19H5a1.5 1.5 0 01-1.5-1.5z"/>',
  dia: '<path d="M5 5.5h14M5 10h14M5 14.5h9M5 19h6"/>',
  ideia: '<path d="M9 18.5h6M10 21h4"/><path d="M12 3.5a6 6 0 00-3.6 10.8c.7.6 1.1 1.3 1.1 2.2h5c0-.9.4-1.6 1.1-2.2A6 6 0 0012 3.5z"/>',
  calendario: '<rect x="3.5" y="5" width="17" height="15.5" rx="2.2"/><path d="M3.5 10h17M8 3v4M16 3v4"/>',
  brilho: '<path d="M12 3.5l1.9 5.1 5.1 1.9-5.1 1.9L12 17.5l-1.9-5.1L5 10.5l5.1-1.9z"/><path d="M18.5 15.5l.8 2 2 .8-2 .8-.8 2-.8-2-2-.8 2-.8z"/>',
  lixo: '<path d="M4.5 7h15M10 11v6M14 11v6"/><path d="M6.5 7l.9 11.2A2 2 0 009.4 20h5.2a2 2 0 002-1.8L17.5 7M9.5 7V5a1 1 0 011-1h3a1 1 0 011 1v2"/>',
  editar: '<path d="M4 20h4L19 9a2.8 2.8 0 00-4-4L4 16v4z"/>',
  busca: '<circle cx="11" cy="11" r="6.5"/><path d="M20 20l-4.2-4.2"/>',
  check: '<path d="M5 12.5l4.5 4.5L19 7.5"/>',
  documento: '<path d="M13.5 3.5H7.2A1.7 1.7 0 005.5 5.2v13.6a1.7 1.7 0 001.7 1.7h9.6a1.7 1.7 0 001.7-1.7V8.5z"/><path d="M13.5 3.5v5h5M9 13h6M9 16.5h4"/>',
  planilha: '<rect x="4" y="4.5" width="16" height="15" rx="2.5"/><path d="M4 10h16M4 15h16M10 4.5v15"/>',
  audio: '<path d="M9 18V6.5l10-2V16"/><circle cx="6.5" cy="18" r="2.5"/><circle cx="16.5" cy="16" r="2.5"/>',
  video: '<rect x="3.5" y="6" width="12.5" height="12" rx="2.5"/><path d="M16 10.5l4.5-2.5v8L16 13.5"/>',
  codigo: '<path d="M8.5 7.5L4 12l4.5 4.5M15.5 7.5L20 12l-4.5 4.5M13.5 5l-3 14"/>',
  pessoas: '<circle cx="9" cy="8.5" r="3.2"/><path d="M3.5 19c.6-3 2.8-4.8 5.5-4.8s4.9 1.8 5.5 4.8"/><path d="M15.5 5.6a3 3 0 010 5.8M17.5 14.6c1.6.6 2.7 2.1 3 4.4"/>',
  dinheiro: '<rect x="3" y="6.5" width="18" height="11" rx="2.5"/><circle cx="12" cy="12" r="2.5"/><path d="M6.5 12h.01M17.5 12h.01"/>',
  etiqueta: '<path d="M3.8 12.3V5.5a1.7 1.7 0 011.7-1.7h6.8l8 8a1.7 1.7 0 010 2.4l-6.4 6.4a1.7 1.7 0 01-2.4 0z"/><circle cx="8.3" cy="8.3" r="1.3"/>',
  enviar: '<path d="M5 12h12M12 6l6 6-6 6" stroke-width="2.4"/>',
  clipe: '<path d="M16.5 8.5l-7 7a2.5 2.5 0 01-3.5-3.5l7.5-7.5a4 4 0 015.7 5.7l-7.7 7.7a5.5 5.5 0 01-7.8-7.8L11 3.8"/>',
  config: '<circle cx="12" cy="12" r="3"/><path d="M19.4 15a1.65 1.65 0 00.33 1.82l.06.06a2 2 0 01-2.83 2.83l-.06-.06a1.65 1.65 0 00-1.82-.33 1.65 1.65 0 00-1 1.51V21a2 2 0 01-4 0v-.09A1.65 1.65 0 009 19.4a1.65 1.65 0 00-1.82.33l-.06.06a2 2 0 01-2.83-2.83l.06-.06a1.65 1.65 0 00.33-1.82 1.65 1.65 0 00-1.51-1H3a2 2 0 010-4h.09A1.65 1.65 0 004.6 9a1.65 1.65 0 00-.33-1.82l-.06-.06a2 2 0 012.83-2.83l.06.06a1.65 1.65 0 001.82.33H9a1.65 1.65 0 001-1.51V3a2 2 0 014 0v.09a1.65 1.65 0 001 1.51 1.65 1.65 0 001.82-.33l.06-.06a2 2 0 012.83 2.83l-.06.06a1.65 1.65 0 00-.33 1.82V9a1.65 1.65 0 001.51 1H21a2 2 0 010 4h-.09a1.65 1.65 0 00-1.51 1z"/>',
  fechar: '<path d="M6.5 6.5l11 11M17.5 6.5l-11 11"/>',
  mais: '<path d="M12 5v14M5 12h14"/>',
  nova: '<path d="M5 4.5h14A1.5 1.5 0 0120.5 6v9a1.5 1.5 0 01-1.5 1.5h-8L6.5 20v-3.5H5A1.5 1.5 0 013.5 15V6A1.5 1.5 0 015 4.5z"/><path d="M12 7.5v5.5M9.25 10.25h5.5"/>',   // nova conversa: balão com +
  parar: '<rect x="7" y="7" width="10" height="10" rx="2" fill="currentColor" stroke="none"/>',
  rede: '<circle cx="12" cy="12" r="8.5"/><path d="M3.5 12h17M12 3.5c2.6 2.8 2.6 14.2 0 17M12 3.5c-2.6 2.8-2.6 14.2 0 17"/>',
  voltar: '<path d="M15 5l-7 7 7 7"/>',
  gotas: '<path d="M12 3.5c3.4 4.1 6 7.4 6 10.6a6 6 0 01-12 0c0-3.2 2.6-6.5 6-10.6z"/><path d="M9.5 14.5a2.6 2.6 0 002.5 2.4"/>',
  fluxos: '<rect x="3" y="4" width="6" height="5" rx="1.5"/><rect x="15" y="15" width="6" height="5" rx="1.5"/><path d="M6 9v3.5a2 2 0 002 2h6M15 17.5h-1"/><circle cx="18" cy="6.5" r="2.5"/><path d="M9 6.5h6.5"/>',
  topicos: '<path d="M5 6h10M5 12h14M5 18h8"/><circle cx="19" cy="6" r="2"/><circle cx="17" cy="18" r="2"/>',
  uso: '<path d="M4 20V10M10 20V4M16 20v-7M21 20H3"/>',
  biblioteca: '<path d="M4 5.5A1.5 1.5 0 015.5 4H10l2 2.5h6.5A1.5 1.5 0 0120 8v10.5a1.5 1.5 0 01-1.5 1.5h-13A1.5 1.5 0 014 18.5z"/><path d="M8 13h8M8 16h5"/>',
  email: '<rect x="3" y="5" width="18" height="14" rx="2.5"/><path d="M4 7l8 6 8-6"/>',
  crm: '<circle cx="9" cy="9" r="3.2"/><path d="M3.5 19a5.5 5.5 0 0111 0"/><path d="M16 7.5h5M16 11h5M17.5 14.5H21"/>',
  loja: '<path d="M4 9l1.5-4.5h13L20 9"/><path d="M4 9h16v1.5a2.7 2.7 0 01-5.3.7 2.7 2.7 0 01-5.4 0 2.7 2.7 0 01-5.3-.7z"/><path d="M5.5 12.5V20h13v-7.5"/><path d="M10 20v-4h4v4"/>',
  servidor: '<rect x="4" y="4" width="16" height="6.5" rx="1.8"/><rect x="4" y="13.5" width="16" height="6.5" rx="1.8"/><path d="M8 7.2h.01M8 16.7h.01M12 7.2h5M12 16.7h5"/>',
  menu: '<path d="M4 7h16M4 12h16M4 17h16"/>',
  fixar: '<path d="M9 4h6l-1 5 3 3H7l3-3z"/><path d="M12 12v8"/>',
  pastas: '<path d="M3.5 7.5A1.5 1.5 0 015 6h4.5l2 2H19a1.5 1.5 0 011.5 1.5v8A1.5 1.5 0 0119 19H5a1.5 1.5 0 01-1.5-1.5z"/>',
  // ações por mensagem, compositor, trilho e configurações (rodada 2)
  emoji: '<circle cx="12" cy="12" r="8.5"/><path d="M8.5 14a4 4 0 007 0"/><path d="M9 9.5h.01M15 9.5h.01" stroke-width="2.6"/>',
  'mais-h': '<path d="M6 12h.01M12 12h.01M18 12h.01" stroke-width="2.8"/>',
  'mais-c': '<circle cx="12" cy="12" r="8.5"/><path d="M12 8v8M8 12h8"/>',
  encaminhar: '<path d="M14.5 7l5 5-5 5"/><path d="M19.5 12H10a5.5 5.5 0 00-5.5 5.5V19"/>',
  refazer: '<path d="M19.5 12a7.5 7.5 0 11-2.2-5.3"/><path d="M19.5 4.5v4h-4"/>',
  pergunta: '<path d="M4.5 18.5V6A1.5 1.5 0 016 4.5h12A1.5 1.5 0 0119.5 6v9a1.5 1.5 0 01-1.5 1.5H8z"/><path d="M10 8.8a2 2 0 113 1.8c-.6.3-1 .8-1 1.4M12 14.2h.01"/>',
  aparencia: '<circle cx="12" cy="12" r="8.5"/><path d="M12 3.5v17A8.5 8.5 0 0012 3.5z" fill="currentColor" stroke="none"/>',
  teclado: '<rect x="2.5" y="6" width="19" height="12" rx="2"/><path d="M6 10h.01M10 10h.01M14 10h.01M18 10h.01M8 14h8"/>',
  perfil: '<circle cx="12" cy="8.5" r="3.8"/><path d="M4.5 20c.9-3.8 3.9-6 7.5-6s6.6 2.2 7.5 6"/>',
  dock: '<rect x="3.5" y="4" width="17" height="16" rx="2.5"/><path d="M16 8v8"/><circle cx="18.2" cy="9.5" r=".6"/><circle cx="18.2" cy="14.5" r=".6"/>',
  cursor: '<path d="M5.5 4l12 6.2-5.2 1.6-2.3 5.2z"/><path d="M12.3 11.8l5.2 5.7"/>',
  chave: '<circle cx="8" cy="15" r="3.8"/><path d="M10.8 12.3l8-8M16 7l2.5 2.5M13.8 9.2l2 2"/>',
  ajuda: '<circle cx="12" cy="12" r="8.5"/><path d="M9.7 9.5a2.4 2.4 0 114 1.8c-.8.5-1.7 1-1.7 2.1M12 16.5h.01"/>',
  reiniciar: '<path d="M4.5 12a7.5 7.5 0 0113-5.1L19.5 9"/><path d="M19.5 4.5V9H15"/><path d="M19.5 12a7.5 7.5 0 01-13 5.1L4.5 15"/><path d="M4.5 19.5V15H9"/>',
  // biblioteca, loja e CRM: vista em grade/lista, colunas, exportar e filtro
  grade: '<rect x="4" y="4" width="7" height="7" rx="1.5"/><rect x="13" y="4" width="7" height="7" rx="1.5"/><rect x="4" y="13" width="7" height="7" rx="1.5"/><rect x="13" y="13" width="7" height="7" rx="1.5"/>',
  lista: '<path d="M9 6.5h11M9 12h11M9 17.5h11"/><path d="M4.5 6.5h.01M4.5 12h.01M4.5 17.5h.01"/>',
  colunas: '<rect x="3.5" y="4.5" width="17" height="15" rx="2"/><path d="M9.5 4.5v15M14.5 4.5v15"/>',
  baixar: '<path d="M12 4v11M7.5 10.5L12 15l4.5-4.5"/><path d="M4.5 16.5v2A1.5 1.5 0 006 20h12a1.5 1.5 0 001.5-1.5v-2"/>',
  filtro: '<path d="M4 5.5h16l-6.2 7.2v5.3l-3.6 1.8v-7.1z"/>',
  ordem: '<path d="M8 5v14M5 16l3 3 3-3M16 19V5M13 8l3-3 3 3"/>',
  // editor de fluxos (nós, barra de zoom e histórico)
  raio: '<path d="M13 3L5 13.5h6L10 21l8-10.5h-6z"/>',
  texto: '<path d="M5 6.5V5h14v1.5M12 5v14M9 19h6"/>',
  imagem: '<rect x="3.5" y="4.5" width="17" height="15" rx="2.5"/><circle cx="9" cy="10" r="1.8"/><path d="M20.5 16l-5-5-8.5 8.5"/>',
  relogio: '<circle cx="12" cy="12" r="8.5"/><path d="M12 7.5V12l3 2"/>',
  ramo: '<circle cx="6" cy="5.5" r="2.2"/><circle cx="6" cy="18.5" r="2.2"/><circle cx="18" cy="8" r="2.2"/><path d="M6 7.7v8.6M6 15c0-4 3.5-7 9.8-7"/>',
  aprovar: '<path d="M12 3l7 3v5c0 4.5-3 8-7 10-4-2-7-5.5-7-10V6z"/><path d="M8.8 12l2.2 2.2 4.2-4.4"/>',
  sino: '<path d="M6 16v-5a6 6 0 0112 0v5l1.5 2h-15z"/><path d="M10 20.5a2 2 0 004 0"/>',
  arquivo: '<path d="M14 3.5H7A1.5 1.5 0 005.5 5v14A1.5 1.5 0 007 20.5h10a1.5 1.5 0 001.5-1.5V8z"/><path d="M14 3.5V8h4.5M9 13h6M9 16.5h4"/>',
  menos: '<path d="M5 12h14"/>',
  ajustar: '<path d="M4 9V5.5A1.5 1.5 0 015.5 4H9M15 4h3.5A1.5 1.5 0 0120 5.5V9M20 15v3.5a1.5 1.5 0 01-1.5 1.5H15M9 20H5.5A1.5 1.5 0 014 18.5V15"/>',
  historico: '<path d="M3.5 12a8.5 8.5 0 102.5-6"/><path d="M3.5 4v4h4"/><path d="M12 8v4.5l3 1.8"/>',
  play: '<path d="M7.5 5.5l11 6.5-11 6.5z" fill="currentColor"/>',
  desfazer: '<path d="M8.5 5L4.5 9l4 4"/><path d="M4.5 9h10a5 5 0 010 10H11"/>',
  refazer: '<path d="M15.5 5l4 4-4 4"/><path d="M19.5 9h-10a5 5 0 000 10H13"/>',
  selecao: '<path d="M4 8V5.5A1.5 1.5 0 015.5 4H8M12 4h2M4 12v2M18 4h.5A1.5 1.5 0 0120 5.5V8M8 20H5.5A1.5 1.5 0 014 18.5V18"/><path d="M12 12l8.5 3-3.6 1.3L15.5 20z"/>',
  colar: '<rect x="5" y="5" width="14" height="15.5" rx="2"/><path d="M9 5V4a1 1 0 011-1h4a1 1 0 011 1v1a1 1 0 01-1 1h-4a1 1 0 01-1-1zM9 11h6M9 15h4"/>',
  sol: '<circle cx="12" cy="12" r="4"/><path d="M12 3v1.5M12 19.5V21M3 12h1.5M19.5 12H21M5.6 5.6l1.1 1.1M17.3 17.3l1.1 1.1M5.6 18.4l1.1-1.1M17.3 6.7l1.1-1.1"/>',
  coracao: '<path d="M12 19.5s-7.5-4.4-7.5-9.7A4.3 4.3 0 0112 7.3a4.3 4.3 0 017.5 2.5c0 5.3-7.5 9.7-7.5 9.7z"/>',
  cofre: '<rect x="4" y="4" width="16" height="16" rx="2.5"/><circle cx="12" cy="12" r="3.2"/><path d="M12 8.8v-1M12 16.2v-1M8.8 12h-1M16.2 12h-1M7 20v1.5M17 20v1.5"/>',
  cadeado: '<rect x="5" y="10.5" width="14" height="10" rx="2"/><path d="M8 10.5V7.5a4 4 0 0 1 8 0v3M12 14.5v2.5"/>',
  olho: '<path d="M2.5 12s3.5-6.5 9.5-6.5S21.5 12 21.5 12 18 18.5 12 18.5 2.5 12 2.5 12z"/><circle cx="12" cy="12" r="2.8"/>',
  alerta: '<path d="M12 3.5l9.5 16.5h-19z"/><path d="M12 10v4.5M12 17.6v.2"/>',
  pessoa: '<circle cx="12" cy="8" r="3.8"/><path d="M4.5 20.5c1-4 4-6 7.5-6s6.5 2 7.5 6"/>',
  desligar: '<path d="M9.5 14.5l-2.2 2.2a3 3 0 01-4.2-4.2l2.2-2.2M14.5 9.5l2.2-2.2a3 3 0 014.2 4.2l-2.2 2.2M4.5 4.5l15 15"/>',
};

export function icone(nome, tam = 20) {
  const ns = 'http://www.w3.org/2000/svg';
  const s = document.createElementNS(ns, 'svg');
  s.setAttribute('viewBox', '0 0 24 24'); s.setAttribute('width', tam); s.setAttribute('height', tam);
  s.setAttribute('fill', 'none'); s.setAttribute('stroke', 'currentColor'); s.setAttribute('stroke-width', '2');
  s.setAttribute('stroke-linecap', 'round'); s.setAttribute('stroke-linejoin', 'round');
  const tmp = new DOMParser().parseFromString(`<svg xmlns="${ns}">${ICONES[nome] || ''}</svg>`, 'image/svg+xml');
  for (const n of [...tmp.documentElement.childNodes]) s.append(document.importNode(n, true));
  return s;
}

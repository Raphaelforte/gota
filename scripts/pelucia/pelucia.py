#!/usr/bin/env python3
"""Pelúcias da Gota — renderizador procedural (nosso, feito do zero).

Gera, para cada forma, um mapa RGBA "neutro" (sem cor) que o app colore na hora:
  R = sombreamento (0 = sombra funda … 255 = luz plena)  → índice de uma rampa de 3 tons da cor da gota
  G = brilho (lustro do pelo + luz de contorno)         → somado por cima, num tom claro da cor
  B = profundidade (altura do volume, 0..255)           → reservado (oclusão de olhos/bochechas)
  A = cobertura (corpo + pelinhos soltos da beirada)

Assim uma só imagem por forma serve para qualquer cor (e para os tons de "pensando", "ouvindo"…), tanto no
<canvas> do PC/web (gota-desenho.js) quanto no Android (Pelucia.java).

Como é feito:
 1. máscara da forma (contornos polares iguais aos do app, sem a gelatina) em alta resolução;
 2. volume "inflado" a partir da distância até a borda (travesseiro) + uma cúpula suave → normais;
 3. luz principal em cima/esquerda (difusa "embrulhada", macia como tecido), luz de céu, oclusão nas bordas
    e embaixo, luz de contorno vinda de trás/direita e um lustro largo;
 4. pelo: dezenas de milhares de fios curtos que nascem na superfície, penteados por um campo de direção
    (para fora perto da borda, para baixo no meio, com tufos de ruído), encurtados pela perspectiva;
    os da beirada saem do contorno e formam a silhueta felpuda;
 5. redução com média pré-multiplicada (antisserrilhado de verdade) para 512, 256 e 128 px.

Uso: python3 pelucia.py SAIDA_DIR [forma ...]
Precisa de numpy, scipy e pillow (ex.: python3 -m venv /tmp/v && /tmp/v/bin/pip install numpy scipy pillow).
"""
import json
import math
import os
import sys

import numpy as np
from PIL import Image, ImageDraw
from scipy import ndimage

FORMAS = ['gota', 'nuvem', 'seixo', 'fantasma', 'agua-viva', 'polvo', 'circulo', 'estrela']

S = 1536            # resolução interna (4× o sprite grande)
CX, CY = S / 2, S * 0.53
R = S * 0.30        # raio de referência da forma (o "R" do app)
SAIDAS = (512, 256, 128)


def elipse(a, rx, ry):
    c, s = np.cos(a) / rx, np.sin(a) / ry
    return 1 / np.sqrt(c * c + s * s)


def raio_forma(f, a):
    """Contorno polar (múltiplo de R) no ângulo a (0 = direita, π/2 = embaixo). Igual ao app, parado."""
    s = np.sin(a)
    topo, baixo = np.maximum(0, -s), np.maximum(0, s)
    if f == 'circulo':
        return np.ones_like(a)
    if f == 'seixo':
        return elipse(a, 1.16, 0.86) * (1 + 0.035 * np.sin(2 * a + 0.7))
    if f == 'nuvem':
        return elipse(a, 1.12, 0.94) * (0.8 + 0.24 * np.abs(np.cos(3.5 * (a + np.pi / 2))) ** 0.45) * (1 - 0.14 * baixo)
    if f == 'estrela':
        return 0.86 + 0.32 * ((1 + np.cos(5 * (a + np.pi / 2))) / 2) ** 1.5
    if f == 'fantasma':
        return elipse(a, 0.94, 1) * (1 + 0.3 * baixo ** 1.2) + 0.11 * baixo ** 3 * np.cos(10 * a)
    if f == 'agua-viva':
        return (1.02 + 0.04 * topo) * (1 - 0.36 * baixo ** 1.3)
    if f == 'polvo':
        return (1 + 0.08 * topo * topo) * (1 - 0.12 * baixo) + baixo ** 1.3 * 0.4 * np.sqrt(np.maximum(0, np.cos(10 * a)))
    return 1 + 0.34 * topo ** 9   # gota: ponta para cima


def mascara(f):
    """Máscara binária da forma em S×S (com tentáculos de feltro na água-viva)."""
    yy, xx = np.mgrid[0:S, 0:S].astype(np.float32)
    dx, dy = xx - CX, yy - CY
    a = np.arctan2(dy, dx)
    r = np.hypot(dx, dy)
    m = r <= R * raio_forma(f, a)
    if f == 'agua-viva':   # cinco tentáculos curtos e gordinhos, ondulados
        img = Image.fromarray((m * 255).astype(np.uint8))
        d = ImageDraw.Draw(img)
        for k in range(5):
            x0, y0 = CX + (k - 2) * R * 0.3, CY + R * 0.4
            pts = [(x0 + math.sin(k * 1.3 + j * 0.9) * R * 0.05 * j / 3, y0 + R * 0.62 * j / 6) for j in range(7)]
            w = int(R * 0.15)
            d.line(pts, fill=255, width=w, joint='curve')
            ex, ey = pts[-1]
            d.ellipse([ex - w / 2, ey - w / 2, ex + w / 2, ey + w / 2], fill=255)
        m = np.array(img) > 127
    # arredonda quinas (a estrela e o polvo têm pontas finas): abre e fecha com um disco
    m = ndimage.binary_closing(ndimage.binary_opening(m, iterations=6), iterations=4)
    return m


def ruido(sh, escala, semente):
    """Ruído de valor suave (interpolação bicúbica de uma grade aleatória), em −1..1."""
    rng = np.random.default_rng(semente)
    gh, gw = int(sh[0] / escala) + 4, int(sh[1] / escala) + 4
    g = rng.uniform(-1, 1, (gh, gw)).astype(np.float32)
    return ndimage.zoom(g, (sh[0] / (gh - 3), sh[1] / (gw - 3)), order=3)[:sh[0], :sh[1]]


def normalizar(v):
    n = np.linalg.norm(v, axis=-1, keepdims=True)
    return v / np.maximum(n, 1e-6)


def renderizar(f, semente=7):
    rng = np.random.default_rng(semente + FORMAS.index(f) * 101)
    m = mascara(f)
    d = ndimage.distance_transform_edt(m).astype(np.float32)          # distância até a borda (dentro)
    fora = ndimage.distance_transform_edt(~m).astype(np.float32)      # distância até a borda (fora)

    # ---- volume: travesseiro inflado + cúpula ----
    D = float(d.max())                                                 # meia-esfera até o miolo (sem platô)
    k = np.clip(d / D, 0, 1)
    h = np.sqrt(1 - (1 - k) ** 2) * D * 0.8
    yy, xx = np.mgrid[0:S, 0:S].astype(np.float32)
    rr = np.hypot((xx - CX) / (R * 1.5), (yy - CY) / (R * 1.5))
    h = h + np.clip(1 - rr * rr, 0, 1) * R * 0.15 * m
    h = ndimage.gaussian_filter(h, R * 0.1)
    gy, gx = np.gradient(h)
    n = normalizar(np.stack([-gx, -gy, np.ones_like(h)], -1))
    nx, ny, nz = n[..., 0], n[..., 1], n[..., 2]

    # ---- luz ----
    L1 = np.array([-0.5, -0.72, 0.62]); L1 /= np.linalg.norm(L1)
    dif = np.clip((n @ L1 + 0.45) / 1.45, 0, 1)                         # difusa embrulhada (tecido)
    ceu = 0.55 + 0.45 * np.clip(-ny * 0.8 + nz * 0.4, 0, 1)            # luz de céu: mais em cima
    hn = h / max(h.max(), 1)
    ao = 0.55 + 0.45 * np.clip(hn * 1.6, 0, 1) ** 0.6                  # oclusão: beirada e fundo mais escuros
    baixo = np.clip((yy - CY) / (R * 1.1), 0, 1)
    ao *= 1 - 0.22 * baixo ** 1.5
    sombra = np.clip(0.03 + 0.97 * (0.78 * dif + 0.22 * ceu) * ao * (0.8 + 0.2 * nz), 0, 1) ** 1.15
    Hh = (L1 + np.array([0, 0, 1])); Hh /= np.linalg.norm(Hh)
    lustro = np.clip(n @ Hh, 0, 1) ** 10 * 0.22                        # lustro largo do pelo
    RIM = normalizar(np.array([0.75, -0.55, 0]))
    borda = np.clip(1 - nz, 0, 1) ** 1.6
    contorno = borda * np.clip(nx * RIM[0] + ny * RIM[1], 0, 1) * 0.4   # luz de contorno (atrás, à direita)
    brilho = np.clip(lustro + contorno, 0, 1)

    # ---- direção do pelo ----
    ex, ey = -np.gradient(ndimage.gaussian_filter(d, 6))[1], -np.gradient(ndimage.gaussian_filter(d, 6))[0]
    sai = normalizar(np.stack([ex, ey], -1))                               # para fora (normal da borda)
    perto = np.clip(1 - d / (R * 0.45), 0, 1)
    grosso = np.clip(ndimage.maximum_filter(d, size=int(R * 0.5)) / (R * 0.35), 0.25, 1)   # partes finas: pelo curto
    tufo = ruido((S, S), R * 0.18, semente) * 1.1 + ruido((S, S), R * 0.05, semente + 1) * 0.5
    ang_flux = np.arctan2(1.0, 0.0) + tufo * 0.5                            # para baixo, com tufos
    fl = np.stack([np.cos(ang_flux), np.sin(ang_flux)], -1)
    dirp = normalizar(sai * (0.2 + 0.9 * perto[..., None]) + fl * (1 - 0.5 * perto[..., None]))
    clareza = ruido((S, S), R * 0.09, semente + 2)                          # tufos um pouco mais claros/escuros

    # ---- base (sob o pelo) ----
    base = ndimage.binary_erosion(m, iterations=2)
    camS = Image.fromarray((np.clip(sombra * 0.97, 0, 1) * 255 * base).astype(np.uint8))
    camB = Image.fromarray((brilho * 0.5 * 255 * base).astype(np.uint8))
    camA = Image.fromarray((base * 255).astype(np.uint8))
    dS, dB, dA = ImageDraw.Draw(camS), ImageDraw.Draw(camB), ImageDraw.Draw(camA)

    # ---- fios ----
    area = m.sum()
    nfios = int(area / 7)
    ys, xs = np.nonzero(m)
    idx = rng.integers(0, len(xs), nfios)
    # fios soltos: poucos, nascendo na beirada, de tamanhos bem variados (a silhueta fica felpuda, não "embaçada")
    fy, fx = np.nonzero(m & (d < R * 0.03))
    fid = rng.integers(0, len(fx), int(len(fx) * 0.25))
    lin = np.ravel_multi_index((ys, xs), m.shape)
    pos = np.searchsorted(lin, np.ravel_multi_index((fy[fid], fx[fid]), m.shape))
    solto = np.concatenate([np.zeros(nfios, bool), np.ones(len(pos), bool)])
    idx = np.concatenate([idx, pos])
    nfios = len(idx)
    px = xs[idx] + rng.uniform(-0.5, 0.5, nfios)
    py = ys[idx] + rng.uniform(-0.5, 0.5, nfios)
    ix, iy = xs[idx], ys[idx]
    hh = h[iy, ix]
    ordem = np.argsort(hh + rng.uniform(0, R * 0.04, nfios))               # de trás para a frente
    for i in ordem:
        x, y = px[i], py[i]
        jx, jy = ix[i], iy[i]
        dv = dirp[jy, jx]
        a = math.atan2(dv[1], dv[0]) + rng.normal(0, 0.1)
        pert = perto[jy, jx]
        comp = (R * (0.075 + 0.02 * pert ** 2)) * rng.uniform(0.6, 1.25)
        comp *= grosso[jy, jx]
        comp *= 0.6 + 0.4 * (1 - nz[jy, jx] * (1 - pert))                # de frente o fio aparece curto
        if solto[i]:   # fio solto: aponta para fora, comprimento "cauda longa", fininho
            a = math.atan2(sai[jy, jx, 1], sai[jy, jx, 0]) * 0.7 + a * 0.3 if abs(a - math.atan2(sai[jy, jx, 1], sai[jy, jx, 0])) < math.pi else a
            comp = R * rng.exponential(0.035) * grosso[jy, jx]
        curva = rng.normal(0, 0.25)
        x1 = x + math.cos(a) * comp * 0.5
        y1 = y + math.sin(a) * comp * 0.5
        a2 = a + curva
        x2 = x1 + math.cos(a2) * comp * 0.5
        y2 = y1 + math.sin(a2) * comp * 0.5
        sv = sombra[jy, jx] * (0.9 + 0.14 * rng.random() + 0.08 * clareza[jy, jx])
        bv = brilho[jy, jx] * (0.75 + 0.35 * rng.random())
        w = 3 if rng.random() < 0.4 else 2
        if solto[i]:
            w = 1 if rng.random() < 0.6 else 2
        # raiz mais escura, ponta mais clara (o fio é translúcido)
        dS.line([(x, y), (x1, y1)], fill=int(np.clip(sv * (0.8 - 0.08 * pert), 0, 1) * 255), width=w)
        dS.line([(x1, y1), (x2, y2)], fill=int(np.clip(sv * 1.07 + 0.03, 0, 1) * 255), width=max(1, w - 1))
        dB.line([(x, y), (x1, y1)], fill=int(np.clip(bv * 0.7, 0, 1) * 255), width=w)
        dB.line([(x1, y1), (x2, y2)], fill=int(np.clip(bv * 1.15 + 0.04 * pert, 0, 1) * 255), width=max(1, w - 1))
        dA.line([(x, y), (x1, y1)], fill=255, width=w)
        dA.line([(x1, y1), (x2, y2)], fill=230, width=max(1, w - 1))

    Sm = np.asarray(camS, np.float32) / 255
    Bm = np.asarray(camB, np.float32) / 255
    Am = np.asarray(camA, np.float32) / 255
    # o miolo fica 100% coberto mesmo onde nenhum fio caiu (os fios só texturizam)
    Am = np.maximum(Am, ndimage.binary_erosion(m, iterations=3).astype(np.float32))
    # pelinhos soltos: um véu fininho em volta (névoa de pelo)
    veu = np.clip(1 - fora / (R * 0.02), 0, 1) * (~m) * 0.08
    Am = np.maximum(Am, veu)
    Hm = (h / max(h.max(), 1)).astype(np.float32)
    return Sm, Bm, Hm, Am


def reduzir(Sm, Bm, Hm, Am, tam):
    f = S // tam
    def media(x):
        return x[:tam * f, :tam * f].reshape(tam, f, tam, f).mean(axis=(1, 3))
    a = media(Am)
    out = []
    for c in (Sm, Bm, Hm):
        out.append(media(c * Am) / np.maximum(a, 1e-4))
    rgba = np.stack(out + [a], -1)
    return Image.fromarray((np.clip(rgba, 0, 1) * 255 + 0.5).astype(np.uint8), 'RGBA')


def main():
    saida = sys.argv[1] if len(sys.argv) > 1 else 'pelucia'
    formas = sys.argv[2:] or FORMAS
    os.makedirs(saida, exist_ok=True)
    for f in formas:
        Sm, Bm, Hm, Am = renderizar(f)
        for tam in SAIDAS:
            im = reduzir(Sm, Bm, Hm, Am, tam)
            im.save(os.path.join(saida, f'{f}-{tam}.webp'), 'WEBP', lossless=True, quality=100, method=6)
        print('ok', f, flush=True)
    # geometria (em frações do sprite): centro e raio de referência — o app posiciona olhos/sombra com isso
    with open(os.path.join(saida, 'pelucia.json'), 'w') as fp:
        json.dump({'cx': CX / S, 'cy': CY / S, 'r': R / S, 'formas': FORMAS}, fp)


if __name__ == '__main__':
    main()

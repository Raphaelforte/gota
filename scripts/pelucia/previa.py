#!/usr/bin/env python3
"""Prévia das pelúcias: colore os mapas (mesma conta do app) e monta uma folha em fundo escuro.
Uso: python3 previa.py DIR_SPRITES saida.png [tam_exibicao ...]"""
import sys

import numpy as np
from PIL import Image

CORES = {'azul': (0x7DD3FC, 0x6366F1), 'roxo': (0xD8B4FE, 0x7C3AED), 'laranja': (0xFED7AA, 0xEA580C), 'verde': (0xA7F3D0, 0x059669),
         'rosa': (0xFBCFE8, 0xDB2777), 'amarelo': (0xFEF08A, 0xD97706), 'vermelho': (0xFECACA, 0xDC2626), 'grafite': (0xCBD5E1, 0x334155)}
import os
FORMAS = [f for f in ['gota', 'nuvem', 'seixo', 'fantasma', 'agua-viva', 'polvo', 'circulo', 'estrela'] if os.path.exists(f'{sys.argv[1]}/{f}-128.webp')]


def rgb(c):
    return np.array([(c >> 16) & 255, (c >> 8) & 255, c & 255], np.float32) / 255


def rampa(c1, c2):
    """Rampa de 256 tons: sombra funda (c2 escurecido, puxado para o frio) → c2 → c1 → luz (c1 clareado)."""
    a, b = rgb(c1), rgb(c2)
    meio = b * 0.5 + a * 0.5
    funda = b * np.array([0.30, 0.28, 0.40])
    luz = a * 0.9 + 0.1
    pts = [(0.0, funda), (0.32, b * 0.78), (0.6, b * 0.6 + a * 0.4), (0.86, meio * 0.4 + a * 0.6), (1.0, luz)]
    r = np.zeros((256, 3), np.float32)
    for i in range(256):
        t = i / 255
        for (t0, c0), (t1, cc) in zip(pts, pts[1:]):
            if t <= t1:
                u = (t - t0) / (t1 - t0)
                u = u * u * (3 - 2 * u)
                r[i] = c0 + (cc - c0) * u
                break
    return r


def colorir(im, c1, c2):
    a = np.asarray(im, np.float32)
    s, b, al = a[..., 0].astype(int), a[..., 1] / 255, a[..., 3] / 255
    cor = rampa(c1, c2)[s]
    luz = rgb(c1) * 0.6 + 0.4
    cor = np.clip(cor + b[..., None] * luz * 0.8, 0, 1)
    return np.concatenate([cor, al[..., None]], -1)


def main():
    d, out = sys.argv[1], sys.argv[2]
    tams = [int(x) for x in sys.argv[3:]] or [160, 40]
    cores = list(CORES)
    linhas = []
    for tam in tams:
        src = 512 if tam > 100 else 128
        cel = tam + 12
        folha = np.zeros((cel, cel * len(FORMAS), 3), np.float32) + np.array([0x1b, 0x1b, 0x1f]) / 255
        for i, f in enumerate(FORMAS):
            im = Image.open(f'{d}/{f}-{src}.webp').resize((tam, tam), Image.LANCZOS)
            c = colorir(im, *CORES[cores[i % len(cores)]])
            x0 = i * cel + 6
            reg = folha[6:6 + tam, x0:x0 + tam]
            folha[6:6 + tam, x0:x0 + tam] = reg * (1 - c[..., 3:]) + c[..., :3] * c[..., 3:]
        linhas.append(folha)
    w = max(l.shape[1] for l in linhas)
    tot = np.concatenate([np.pad(l, ((0, 0), (0, w - l.shape[1]), (0, 0))) for l in linhas], 0)
    Image.fromarray((tot * 255).astype(np.uint8)).save(out)


if __name__ == '__main__':
    main()

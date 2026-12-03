#!/usr/bin/env python3
"""QR Code feito aqui (só biblioteca padrão): modo byte, correção M, versões 1 a 10 (até 213 bytes).
Usado por "gota servidor parear" (QR no terminal) e pela janela do computador (QR em SVG).
  qr.matriz(texto) -> lista de linhas de bool (True = módulo escuro)
  qr.terminal(texto) -> texto com cores ANSI (funciona em terminal claro e escuro)
  qr.svg(texto) -> <svg> com fundo branco
Uso: python3 qr.py "texto"   (mostra no terminal)"""

# (total de codewords, ec por bloco, [(blocos, dados por bloco), ...]) — nível M
_TABELA_M = {1: (26, 10, [(1, 16)]), 2: (44, 16, [(1, 28)]), 3: (70, 26, [(1, 44)]), 4: (100, 18, [(2, 32)]),
             5: (134, 24, [(2, 43)]), 6: (172, 16, [(4, 27)]), 7: (196, 18, [(4, 31)]), 8: (242, 22, [(2, 38), (2, 39)]),
             9: (292, 22, [(3, 36), (2, 37)]), 10: (346, 26, [(4, 43), (1, 44)])}
_ALINHAMENTO = {1: [], 2: [6, 18], 3: [6, 22], 4: [6, 26], 5: [6, 30], 6: [6, 34], 7: [6, 22, 38], 8: [6, 24, 42],
                9: [6, 26, 46], 10: [6, 28, 50]}
_SOBRA = {1: 0, 2: 7, 3: 7, 4: 7, 5: 7, 6: 7, 7: 0, 8: 0, 9: 0, 10: 0}

# ---------- Reed-Solomon em GF(256), polinômio 0x11D ----------
_EXP, _LOG = [0] * 512, [0] * 256
_x = 1
for _i in range(255):
    _EXP[_i] = _x
    _LOG[_x] = _i
    _x <<= 1
    if _x & 0x100:
        _x ^= 0x11D
for _i in range(255, 512):
    _EXP[_i] = _EXP[_i - 255]


def _mult(a, b):
    return 0 if a == 0 or b == 0 else _EXP[_LOG[a] + _LOG[b]]


def _gerador(n):
    g = [1]
    for i in range(n):
        g = [a ^ b for a, b in zip(g + [0], [0] + [_mult(c, _EXP[i]) for c in g])]
    return g   # coeficientes do grau maior para o menor


def _rs(dados, n):
    g = _gerador(n)
    resto = list(dados) + [0] * n
    for i in range(len(dados)):
        c = resto[i]
        if c:
            for j in range(1, len(g)):
                resto[i + j] ^= _mult(g[j], c)
    return resto[len(dados):]


# ---------- dados ----------

def _codewords(texto):
    b = texto.encode('utf-8') if isinstance(texto, str) else bytes(texto)
    for v in range(1, 11):
        total, ec, grupos = _TABELA_M[v]
        cap = sum(n * k for n, k in grupos)
        bits_cont = 8 if v < 10 else 16
        if 4 + bits_cont + 8 * len(b) <= cap * 8:
            break
    else:
        raise ValueError('texto grande demais para o QR (máximo ~213 bytes)')
    bits = [0, 1, 0, 0] + [(len(b) >> i) & 1 for i in range(bits_cont - 1, -1, -1)]
    for x in b:
        bits += [(x >> i) & 1 for i in range(7, -1, -1)]
    bits += [0] * min(4, cap * 8 - len(bits))
    bits += [0] * (-len(bits) % 8)
    dados = [int(''.join(map(str, bits[i:i + 8])), 2) for i in range(0, len(bits), 8)]
    pad = 0
    while len(dados) < cap:
        dados.append((0xEC, 0x11)[pad % 2])
        pad += 1
    blocos, pos = [], 0
    for n, k in grupos:
        for _ in range(n):
            blocos.append(dados[pos:pos + k])
            pos += k
    ecs = [_rs(bl, ec) for bl in blocos]
    final = []
    for i in range(max(len(bl) for bl in blocos)):
        final += [bl[i] for bl in blocos if i < len(bl)]
    for i in range(ec):
        final += [e[i] for e in ecs]
    assert len(final) == total
    return v, final


# ---------- matriz ----------

_MASCARAS = [lambda x, y: (x + y) % 2 == 0, lambda x, y: y % 2 == 0, lambda x, y: x % 3 == 0, lambda x, y: (x + y) % 3 == 0,
             lambda x, y: (x // 3 + y // 2) % 2 == 0, lambda x, y: x * y % 2 + x * y % 3 == 0,
             lambda x, y: (x * y % 2 + x * y % 3) % 2 == 0, lambda x, y: ((x + y) % 2 + x * y % 3) % 2 == 0]


class _Matriz:
    def __init__(self, v):
        self.v, self.n = v, 4 * v + 17
        self.m = [[False] * self.n for _ in range(self.n)]
        self.f = [[False] * self.n for _ in range(self.n)]   # módulos de função (não recebem dados nem máscara)

    def por(self, x, y, escuro):
        self.m[y][x] = escuro
        self.f[y][x] = True

    def funcoes(self):
        n = self.n
        for i in range(n):
            self.por(6, i, i % 2 == 0)
            self.por(i, 6, i % 2 == 0)
        for cx, cy in ((3, 3), (n - 4, 3), (3, n - 4)):
            for dy in range(-4, 5):
                for dx in range(-4, 5):
                    x, y = cx + dx, cy + dy
                    if 0 <= x < n and 0 <= y < n:
                        self.por(x, y, max(abs(dx), abs(dy)) not in (2, 4))
        al = _ALINHAMENTO[self.v]
        for i, a in enumerate(al):
            for j, b in enumerate(al):
                if (i == 0 and j == 0) or (i == 0 and j == len(al) - 1) or (i == len(al) - 1 and j == 0):
                    continue
                for dy in range(-2, 3):
                    for dx in range(-2, 3):
                        self.por(a + dx, b + dy, max(abs(dx), abs(dy)) != 1)
        self.formato(0)   # reserva (o valor certo vem depois da máscara)
        if self.v >= 7:
            r = self.v
            for _ in range(12):
                r = (r << 1) ^ ((r >> 11) * 0x1F25)
            bits = self.v << 12 | r
            for i in range(18):
                bit = (bits >> i) & 1 == 1
                a, b = n - 11 + i % 3, i // 3
                self.por(a, b, bit)
                self.por(b, a, bit)

    def formato(self, mascara):
        dados = (0 << 3) | mascara   # nível M = 00
        r = dados
        for _ in range(10):
            r = (r << 1) ^ ((r >> 9) * 0x537)
        bits = ((dados << 10) | r) ^ 0x5412
        b = lambda i: (bits >> i) & 1 == 1
        n = self.n
        for i in range(6):
            self.por(8, i, b(i))
        self.por(8, 7, b(6))
        self.por(8, 8, b(7))
        self.por(7, 8, b(8))
        for i in range(9, 15):
            self.por(14 - i, 8, b(i))
        for i in range(8):
            self.por(n - 1 - i, 8, b(i))
        for i in range(8, 15):
            self.por(8, n - 15 + i, b(i))
        self.por(8, n - 8, True)

    def colocar(self, cw):
        n, i, total = self.n, 0, len(cw) * 8
        direita = n - 1
        while direita >= 1:
            if direita == 6:
                direita = 5
            for vert in range(n):
                for j in range(2):
                    x = direita - j
                    subindo = ((direita + 1) & 2) == 0
                    y = n - 1 - vert if subindo else vert
                    if not self.f[y][x] and i < total:
                        self.m[y][x] = (cw[i >> 3] >> (7 - (i & 7))) & 1 == 1
                        i += 1
            direita -= 2

    def mascarar(self, k):
        f = _MASCARAS[k]
        for y in range(self.n):
            for x in range(self.n):
                if not self.f[y][x] and f(x, y):
                    self.m[y][x] = not self.m[y][x]

    def penalidade(self):
        m, n, p = self.m, self.n, 0
        for linhas in (m, [list(c) for c in zip(*m)]):
            for l in linhas:
                seq, cor = 1, l[0]
                for x in l[1:]:
                    if x == cor:
                        seq += 1
                    else:
                        p += seq - 2 if seq >= 5 else 0
                        seq, cor = 1, x
                p += seq - 2 if seq >= 5 else 0
                s = ''.join('1' if x else '0' for x in l)
                p += 40 * (s.count('10111010000') + s.count('00001011101'))
        for y in range(n - 1):
            for x in range(n - 1):
                if m[y][x] == m[y][x + 1] == m[y + 1][x] == m[y + 1][x + 1]:
                    p += 3
        escuros = sum(map(sum, m))
        p += 10 * (abs(escuros * 20 - n * n * 10) // (n * n))
        return p


def matriz(texto):
    v, cw = _codewords(texto)
    melhor = None
    for k in range(8):
        q = _Matriz(v)
        q.funcoes()
        q.colocar(cw)
        q.mascarar(k)
        q.formato(k)
        p = q.penalidade()
        if melhor is None or p < melhor[0]:
            melhor = (p, q)
    return melhor[1].m


def terminal(texto, borda=2):
    """Duas linhas da matriz por linha de texto (▀ com cor de frente e de fundo): lê bem no celular."""
    m = matriz(texto)
    n = len(m) + 2 * borda
    claro = lambda x, y: not (borda <= x < n - borda and borda <= y < n - borda and m[y - borda][x - borda])
    linhas = []
    for y in range(0, n, 2):
        s = ''
        for x in range(n):
            cima, baixo = claro(x, y), (claro(x, y + 1) if y + 1 < n else True)
            s += f'\033[{97 if cima else 30};{107 if baixo else 40}m▀'
        linhas.append(s + '\033[0m')
    return '\n'.join(linhas)


def svg(texto, borda=4, escala=6):
    m = matriz(texto)
    n = len(m) + 2 * borda
    partes = [f'<path d="' + ''.join(f'M{x + borda},{y + borda}h1v1h-1z' for y, l in enumerate(m) for x, v in enumerate(l) if v) + '" fill="#000"/>']
    return (f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 {n} {n}" width="{n * escala}" height="{n * escala}" '
            f'shape-rendering="crispEdges"><rect width="{n}" height="{n}" fill="#fff"/>{"".join(partes)}</svg>')


if __name__ == '__main__':
    import sys
    print(terminal(' '.join(sys.argv[1:]) or 'https://getgota.com.br'))

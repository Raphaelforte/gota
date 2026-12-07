package app.gota;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;

/** Ícones simples desenhados em código (nítidos em qualquer tela). */
public class Icone extends View {
    static final int MAIS = 0, FECHAR = 1, SOM = 2, MUDO = 3, MIC = 4, ENVIAR = 5, CONFIG = 6, CLIPE = 7, TECLADO = 8, CAMERA = 9,
            BUSCA = 10, PONTOS = 11, VOLTAR = 12, SETA = 13, CHECK = 14, CELULAR = 15, COMPUTADOR = 16, NUVEM = 17, ATUALIZAR = 18,
            TOPICOS = 19, FLUXOS = 20, USO = 21, BIBLIOTECA = 22, CRM = 23, DOCK = 24, PASTA = 25, CHAT = 26, LIXO = 27,
            DOCUMENTO = 28, IMAGEM = 29, DINHEIRO = 30, RELOGIO = 31, PLAY = 32,
            CADEADO = 33, COPIAR = 34, CHAVE = 35, RAIO = 36,
            ABAIXO = 37, TAREFAS = 38, EXPLORAR = 39, ENVELOPE = 40, SACOLA = 41, BRILHO = 42, SINO = 43, MAO = 44, CAIXA = 45,
            AJUDA = 46, PALETA = 47, AJUSTES = 48;
    private int tipo, cor = Color.WHITE;
    private float traco = 0.065f;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF r = new RectF();

    public Icone(Context c, int tipo) { super(c); this.tipo = tipo; }

    public Icone(Context c, int tipo, int cor) { super(c); this.tipo = tipo; this.cor = cor; traco = 0.075f; }

    void setTipo(int t) { tipo = t; invalidate(); }

    void setCor(int c) { cor = c; invalidate(); }

    @Override
    protected void onDraw(Canvas c) {
        // respeita o padding: botões com alvo de toque grande mantêm o desenho do tamanho da área de dentro
        int lw = getWidth() - getPaddingLeft() - getPaddingRight(), lh = getHeight() - getPaddingTop() - getPaddingBottom();
        float w = Math.min(lw, lh), cx = getPaddingLeft() + lw / 2f, cy = getPaddingTop() + lh / 2f, s = w * 0.2f;
        p.setColor(cor);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
        p.setStrokeWidth(w * traco);
        p.setStyle(Paint.Style.STROKE);
        if (tipo >= BUSCA) { novos(c, w, cx, cy, s * 1.6f); return; }
        switch (tipo) {
            case MAIS:
                c.drawLine(cx - s, cy, cx + s, cy, p);
                c.drawLine(cx, cy - s, cx, cy + s, p);
                break;
            case FECHAR:
                float k = s * 0.8f;
                c.drawLine(cx - k, cy - k, cx + k, cy + k, p);
                c.drawLine(cx - k, cy + k, cx + k, cy - k, p);
                break;
            case SOM:
            case MUDO:
                path.reset();
                path.moveTo(cx - s, cy - s * 0.35f);
                path.lineTo(cx - s * 0.5f, cy - s * 0.35f);
                path.lineTo(cx + s * 0.05f, cy - s * 0.9f);
                path.lineTo(cx + s * 0.05f, cy + s * 0.9f);
                path.lineTo(cx - s * 0.5f, cy + s * 0.35f);
                path.lineTo(cx - s, cy + s * 0.35f);
                path.close();
                p.setStyle(Paint.Style.FILL_AND_STROKE);
                p.setStrokeWidth(w * 0.03f);
                c.drawPath(path, p);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(w * 0.065f);
                if (tipo == SOM) {
                    r.set(cx - s * 0.35f, cy - s * 0.55f, cx + s * 0.75f, cy + s * 0.55f);
                    c.drawArc(r, -50, 100, false, p);
                    r.set(cx - s * 0.55f, cy - s * 1.0f, cx + s * 1.25f, cy + s * 1.0f);
                    c.drawArc(r, -50, 100, false, p);
                } else {
                    c.drawLine(cx + s * 0.5f, cy - s * 0.4f, cx + s * 1.2f, cy + s * 0.4f, p);
                    c.drawLine(cx + s * 0.5f, cy + s * 0.4f, cx + s * 1.2f, cy - s * 0.4f, p);
                }
                break;
            case MIC:
                r.set(cx - s * 0.42f, cy - s * 1.05f, cx + s * 0.42f, cy + s * 0.25f);
                c.drawRoundRect(r, s * 0.42f, s * 0.42f, p);
                r.set(cx - s * 0.8f, cy - s * 0.55f, cx + s * 0.8f, cy + s * 0.6f);
                c.drawArc(r, 10, 160, false, p);
                c.drawLine(cx, cy + s * 0.62f, cx, cy + s * 1.05f, p);
                break;
            case CLIPE: {
                float a = s * 0.42f, L = s * 1.05f;
                c.save();
                c.rotate(40, cx, cy);
                path.reset();
                path.moveTo(cx + a, cy - 0.3f * L);
                path.lineTo(cx + a, cy + 0.6f * L);
                r.set(cx - a, cy + 0.6f * L - a, cx + a, cy + 0.6f * L + a);
                path.arcTo(r, 0, 180, false);
                path.lineTo(cx - a, cy - 0.75f * L);
                r.set(cx - a, cy - 0.75f * L - 0.7f * a, cx + 0.4f * a, cy - 0.75f * L + 0.7f * a);
                path.arcTo(r, 180, 180, false);
                path.lineTo(cx + 0.4f * a, cy + 0.45f * L);
                c.drawPath(path, p);
                c.restore();
                break;
            }
            case CONFIG:
                // engrenagem: 8 dentes + anel + furo
                for (int i = 0; i < 8; i++) {
                    double a = Math.PI * 2 * i / 8;
                    float x1 = cx + (float) Math.cos(a) * s * 0.75f, y1 = cy + (float) Math.sin(a) * s * 0.75f;
                    float x2 = cx + (float) Math.cos(a) * s * 1.08f, y2 = cy + (float) Math.sin(a) * s * 1.08f;
                    p.setStrokeWidth(w * 0.085f);
                    c.drawLine(x1, y1, x2, y2, p);
                }
                p.setStrokeWidth(w * 0.065f);
                c.drawCircle(cx, cy, s * 0.72f, p);
                c.drawCircle(cx, cy, s * 0.28f, p);
                break;
            case TECLADO: {
                r.set(cx - s * 1.15f, cy - s * 0.75f, cx + s * 1.15f, cy + s * 0.75f);
                c.drawRoundRect(r, s * 0.25f, s * 0.25f, p);
                p.setStyle(Paint.Style.FILL);
                float d = s * 0.11f;
                for (int i = 0; i < 4; i++) {
                    float x = cx - s * 0.66f + i * s * 0.44f;
                    c.drawCircle(x, cy - s * 0.3f, d, p);
                    c.drawCircle(x, cy + s * 0.05f, d, p);
                }
                p.setStyle(Paint.Style.STROKE);
                c.drawLine(cx - s * 0.45f, cy + s * 0.42f, cx + s * 0.45f, cy + s * 0.42f, p);
                break;
            }
            case CAMERA: {
                r.set(cx - s * 1.1f, cy - s * 0.55f, cx + s * 1.1f, cy + s * 0.85f);
                c.drawRoundRect(r, s * 0.25f, s * 0.25f, p);
                path.reset();
                path.moveTo(cx - s * 0.45f, cy - s * 0.55f);
                path.lineTo(cx - s * 0.3f, cy - s * 0.85f);
                path.lineTo(cx + s * 0.3f, cy - s * 0.85f);
                path.lineTo(cx + s * 0.45f, cy - s * 0.55f);
                c.drawPath(path, p);
                c.drawCircle(cx, cy + s * 0.15f, s * 0.38f, p);
                break;
            }
            case ENVIAR:
                c.drawLine(cx, cy + s, cx, cy - s, p);
                c.drawLine(cx - s * 0.75f, cy - s * 0.25f, cx, cy - s, p);
                c.drawLine(cx + s * 0.75f, cy - s * 0.25f, cx, cy - s, p);
                break;
        }
    }

    /** Ícones de traço das telas (lista, Mais, Servidores, Dock): k = meia largura útil do desenho. */
    private void novos(Canvas c, float w, float cx, float cy, float k) {
        switch (tipo) {
            case BUSCA:
                c.drawCircle(cx - k * 0.15f, cy - k * 0.15f, k * 0.55f, p);
                c.drawLine(cx + k * 0.25f, cy + k * 0.25f, cx + k * 0.7f, cy + k * 0.7f, p);
                break;
            case PONTOS:
                p.setStyle(Paint.Style.FILL);
                for (int i = -1; i <= 1; i++) c.drawCircle(cx, cy + i * k * 0.55f, w * 0.055f, p);
                break;
            case VOLTAR:
                c.drawLine(cx + k * 0.25f, cy - k * 0.6f, cx - k * 0.35f, cy, p);
                c.drawLine(cx - k * 0.35f, cy, cx + k * 0.25f, cy + k * 0.6f, p);
                break;
            case SETA:
                c.drawLine(cx - k * 0.2f, cy - k * 0.5f, cx + k * 0.3f, cy, p);
                c.drawLine(cx + k * 0.3f, cy, cx - k * 0.2f, cy + k * 0.5f, p);
                break;
            case CHECK:
                c.drawLine(cx - k * 0.6f, cy + k * 0.02f, cx - k * 0.15f, cy + k * 0.45f, p);
                c.drawLine(cx - k * 0.15f, cy + k * 0.45f, cx + k * 0.65f, cy - k * 0.45f, p);
                break;
            case CELULAR:
                r.set(cx - k * 0.45f, cy - k * 0.75f, cx + k * 0.45f, cy + k * 0.75f);
                c.drawRoundRect(r, k * 0.15f, k * 0.15f, p);
                c.drawLine(cx - k * 0.12f, cy + k * 0.52f, cx + k * 0.12f, cy + k * 0.52f, p);
                break;
            case COMPUTADOR:
                r.set(cx - k * 0.75f, cy - k * 0.6f, cx + k * 0.75f, cy + k * 0.3f);
                c.drawRoundRect(r, k * 0.1f, k * 0.1f, p);
                c.drawLine(cx, cy + k * 0.3f, cx, cy + k * 0.6f, p);
                c.drawLine(cx - k * 0.4f, cy + k * 0.65f, cx + k * 0.4f, cy + k * 0.65f, p);
                break;
            case NUVEM:
                path.reset();
                path.moveTo(cx - k * 0.5f, cy + k * 0.45f);
                r.set(cx - k * 0.85f, cy - k * 0.15f, cx - k * 0.15f, cy + k * 0.45f);
                path.arcTo(r, 90, 180, false);
                r.set(cx - k * 0.45f, cy - k * 0.6f, cx + k * 0.35f, cy + k * 0.2f);
                path.arcTo(r, 190, 150, false);
                r.set(cx + k * 0.05f, cy - k * 0.25f, cx + k * 0.8f, cy + k * 0.45f);
                path.arcTo(r, 260, 190, false);
                path.close();
                c.drawPath(path, p);
                break;
            case ATUALIZAR:
                r.set(cx - k * 0.6f, cy - k * 0.6f, cx + k * 0.6f, cy + k * 0.6f);
                c.drawArc(r, -60, 290, false, p);
                c.drawLine(cx + k * 0.3f, cy - k * 0.52f, cx + k * 0.62f, cy - k * 0.6f, p);
                c.drawLine(cx + k * 0.62f, cy - k * 0.6f, cx + k * 0.55f, cy - k * 0.25f, p);
                break;
            case TOPICOS:
                for (int i = -1; i <= 1; i++) {
                    float y = cy + i * k * 0.5f;
                    c.drawCircle(cx - k * 0.6f, y, w * 0.03f, p);
                    c.drawLine(cx - k * 0.3f, y, cx + k * 0.7f, y, p);
                }
                break;
            case FLUXOS:
                r.set(cx - k * 0.8f, cy - k * 0.7f, cx - k * 0.2f, cy - k * 0.2f);
                c.drawRoundRect(r, k * 0.1f, k * 0.1f, p);
                r.set(cx + k * 0.2f, cy + k * 0.2f, cx + k * 0.8f, cy + k * 0.7f);
                c.drawRoundRect(r, k * 0.1f, k * 0.1f, p);
                path.reset();
                path.moveTo(cx - k * 0.5f, cy - k * 0.2f);
                path.cubicTo(cx - k * 0.5f, cy + k * 0.45f, cx - k * 0.1f, cy + k * 0.45f, cx + k * 0.2f, cy + k * 0.45f);
                c.drawPath(path, p);
                break;
            case USO:
                c.drawLine(cx - k * 0.55f, cy + k * 0.6f, cx - k * 0.55f, cy + k * 0.05f, p);
                c.drawLine(cx, cy + k * 0.6f, cx, cy - k * 0.6f, p);
                c.drawLine(cx + k * 0.55f, cy + k * 0.6f, cx + k * 0.55f, cy - k * 0.25f, p);
                break;
            case BIBLIOTECA:
            case PASTA:
                path.reset();
                path.moveTo(cx - k * 0.8f, cy - k * 0.55f);
                path.lineTo(cx - k * 0.25f, cy - k * 0.55f);
                path.lineTo(cx - k * 0.1f, cy - k * 0.35f);
                path.lineTo(cx + k * 0.8f, cy - k * 0.35f);
                path.lineTo(cx + k * 0.8f, cy + k * 0.6f);
                path.lineTo(cx - k * 0.8f, cy + k * 0.6f);
                path.close();
                c.drawPath(path, p);
                break;
            case CRM:
                c.drawCircle(cx - k * 0.25f, cy - k * 0.3f, k * 0.28f, p);
                r.set(cx - k * 0.8f, cy + k * 0.1f, cx + k * 0.3f, cy + k * 1.0f);
                c.drawArc(r, 180, 180, false, p);
                c.drawCircle(cx + k * 0.42f, cy - k * 0.2f, k * 0.2f, p);
                r.set(cx + k * 0.1f, cy + k * 0.15f, cx + k * 0.85f, cy + k * 0.85f);
                c.drawArc(r, 220, 140, false, p);
                break;
            case DOCK:
                r.set(cx - k * 0.75f, cy - k * 0.75f, cx + k * 0.75f, cy + k * 0.75f);
                c.drawRoundRect(r, k * 0.15f, k * 0.15f, p);
                p.setStyle(Paint.Style.FILL);
                for (int i = -1; i <= 1; i++) c.drawCircle(cx + k * 0.42f, cy + i * k * 0.4f, w * 0.045f, p);
                break;
            case CHAT:
                r.set(cx - k * 0.75f, cy - k * 0.6f, cx + k * 0.75f, cy + k * 0.4f);
                c.drawRoundRect(r, k * 0.25f, k * 0.25f, p);
                c.drawLine(cx - k * 0.35f, cy + k * 0.4f, cx - k * 0.5f, cy + k * 0.75f, p);
                c.drawLine(cx - k * 0.5f, cy + k * 0.75f, cx, cy + k * 0.4f, p);
                break;
            case LIXO:
                c.drawLine(cx - k * 0.7f, cy - k * 0.45f, cx + k * 0.7f, cy - k * 0.45f, p);
                c.drawLine(cx - k * 0.2f, cy - k * 0.65f, cx + k * 0.2f, cy - k * 0.65f, p);
                path.reset();
                path.moveTo(cx - k * 0.5f, cy - k * 0.45f);
                path.lineTo(cx - k * 0.4f, cy + k * 0.7f);
                path.lineTo(cx + k * 0.4f, cy + k * 0.7f);
                path.lineTo(cx + k * 0.5f, cy - k * 0.45f);
                c.drawPath(path, p);
                break;
            case DOCUMENTO:
                path.reset();
                path.moveTo(cx - k * 0.55f, cy - k * 0.75f);
                path.lineTo(cx + k * 0.2f, cy - k * 0.75f);
                path.lineTo(cx + k * 0.55f, cy - k * 0.4f);
                path.lineTo(cx + k * 0.55f, cy + k * 0.75f);
                path.lineTo(cx - k * 0.55f, cy + k * 0.75f);
                path.close();
                c.drawPath(path, p);
                c.drawLine(cx - k * 0.28f, cy, cx + k * 0.28f, cy, p);
                c.drawLine(cx - k * 0.28f, cy + k * 0.35f, cx + k * 0.28f, cy + k * 0.35f, p);
                break;
            case IMAGEM:
                r.set(cx - k * 0.75f, cy - k * 0.6f, cx + k * 0.75f, cy + k * 0.6f);
                c.drawRoundRect(r, k * 0.12f, k * 0.12f, p);
                c.drawCircle(cx + k * 0.3f, cy - k * 0.22f, k * 0.13f, p);
                path.reset();
                path.moveTo(cx - k * 0.75f, cy + k * 0.4f);
                path.lineTo(cx - k * 0.25f, cy - k * 0.05f);
                path.lineTo(cx + k * 0.25f, cy + k * 0.4f);
                c.drawPath(path, p);
                break;
            case DINHEIRO:
                c.drawCircle(cx, cy, k * 0.72f, p);
                c.drawLine(cx, cy - k * 0.45f, cx, cy + k * 0.45f, p);
                r.set(cx - k * 0.25f, cy - k * 0.3f, cx + k * 0.25f, cy);
                c.drawArc(r, 0, -270, false, p);
                r.set(cx - k * 0.25f, cy, cx + k * 0.25f, cy + k * 0.3f);
                c.drawArc(r, 270, 270, false, p);
                break;
            case CADEADO:
                r.set(cx - k * 0.6f, cy - k * 0.05f, cx + k * 0.6f, cy + k * 0.75f);
                c.drawRoundRect(r, k * 0.15f, k * 0.15f, p);
                r.set(cx - k * 0.38f, cy - k * 0.75f, cx + k * 0.38f, cy + k * 0.05f);
                c.drawArc(r, 180, 180, false, p);
                c.drawLine(cx - k * 0.38f, cy - k * 0.35f, cx - k * 0.38f, cy - k * 0.05f, p);
                c.drawLine(cx + k * 0.38f, cy - k * 0.35f, cx + k * 0.38f, cy - k * 0.05f, p);
                c.drawLine(cx, cy + k * 0.25f, cx, cy + k * 0.45f, p);
                break;
            case COPIAR:
                r.set(cx - k * 0.35f, cy - k * 0.35f, cx + k * 0.7f, cy + k * 0.7f);
                c.drawRoundRect(r, k * 0.15f, k * 0.15f, p);
                path.reset();
                path.moveTo(cx - k * 0.7f, cy + k * 0.35f);
                path.lineTo(cx - k * 0.7f, cy - k * 0.7f);
                path.lineTo(cx + k * 0.35f, cy - k * 0.7f);
                c.drawPath(path, p);
                break;
            case CHAVE:
                c.drawCircle(cx - k * 0.35f, cy + k * 0.35f, k * 0.32f, p);
                c.drawLine(cx - k * 0.12f, cy + k * 0.12f, cx + k * 0.65f, cy - k * 0.65f, p);
                c.drawLine(cx + k * 0.4f, cy - k * 0.4f, cx + k * 0.62f, cy - k * 0.18f, p);
                c.drawLine(cx + k * 0.2f, cy - k * 0.2f, cx + k * 0.38f, cy - k * 0.02f, p);
                break;
            case RAIO:
                path.reset();
                path.moveTo(cx + k * 0.12f, cy - k * 0.78f);
                path.lineTo(cx - k * 0.5f, cy + k * 0.1f);
                path.lineTo(cx, cy + k * 0.1f);
                path.lineTo(cx - k * 0.12f, cy + k * 0.78f);
                path.lineTo(cx + k * 0.5f, cy - k * 0.1f);
                path.lineTo(cx, cy - k * 0.1f);
                path.close();
                c.drawPath(path, p);
                break;
            case RELOGIO:
                c.drawCircle(cx, cy, k * 0.72f, p);
                c.drawLine(cx, cy, cx, cy - k * 0.42f, p);
                c.drawLine(cx, cy, cx + k * 0.3f, cy + k * 0.15f, p);
                break;
            case PLAY:
                path.reset();
                path.moveTo(cx - k * 0.35f, cy - k * 0.55f);
                path.lineTo(cx + k * 0.55f, cy);
                path.lineTo(cx - k * 0.35f, cy + k * 0.55f);
                path.close();
                c.drawPath(path, p);
                break;
            case ABAIXO:   // ▾ do seletor de servidor
                c.drawLine(cx - k * 0.45f, cy - k * 0.2f, cx, cy + k * 0.25f, p);
                c.drawLine(cx, cy + k * 0.25f, cx + k * 0.45f, cy - k * 0.2f, p);
                break;
            case TAREFAS:   // prancheta com check
                r.set(cx - k * 0.62f, cy - k * 0.62f, cx + k * 0.62f, cy + k * 0.8f);
                c.drawRoundRect(r, k * 0.14f, k * 0.14f, p);
                r.set(cx - k * 0.28f, cy - k * 0.82f, cx + k * 0.28f, cy - k * 0.5f);
                c.drawRoundRect(r, k * 0.08f, k * 0.08f, p);
                c.drawLine(cx - k * 0.3f, cy + k * 0.1f, cx - k * 0.05f, cy + k * 0.35f, p);
                c.drawLine(cx - k * 0.05f, cy + k * 0.35f, cx + k * 0.35f, cy - k * 0.12f, p);
                break;
            case EXPLORAR:   // grade 2×2 de cantos redondos
                for (int i = 0; i < 2; i++)
                    for (int j = 0; j < 2; j++) {
                        float x = cx - k * 0.72f + i * k * 0.8f, y = cy - k * 0.72f + j * k * 0.8f;
                        r.set(x, y, x + k * 0.64f, y + k * 0.64f);
                        c.drawRoundRect(r, k * 0.16f, k * 0.16f, p);
                    }
                break;
            case ENVELOPE:
                r.set(cx - k * 0.78f, cy - k * 0.55f, cx + k * 0.78f, cy + k * 0.55f);
                c.drawRoundRect(r, k * 0.12f, k * 0.12f, p);
                path.reset();
                path.moveTo(cx - k * 0.7f, cy - k * 0.42f);
                path.lineTo(cx, cy + k * 0.08f);
                path.lineTo(cx + k * 0.7f, cy - k * 0.42f);
                c.drawPath(path, p);
                break;
            case SACOLA:
                path.reset();
                path.moveTo(cx - k * 0.62f, cy - k * 0.32f);
                path.lineTo(cx + k * 0.62f, cy - k * 0.32f);
                path.lineTo(cx + k * 0.52f, cy + k * 0.78f);
                path.lineTo(cx - k * 0.52f, cy + k * 0.78f);
                path.close();
                c.drawPath(path, p);
                r.set(cx - k * 0.3f, cy - k * 0.8f, cx + k * 0.3f, cy - k * 0.1f);
                c.drawArc(r, 180, 180, false, p);
                break;
            case BRILHO: {   // estrela de 4 pontas (habilidades)
                path.reset();
                float a = k * 0.8f, b = k * 0.16f;
                path.moveTo(cx, cy - a);
                path.quadTo(cx + b, cy - b, cx + a, cy);
                path.quadTo(cx + b, cy + b, cx, cy + a);
                path.quadTo(cx - b, cy + b, cx - a, cy);
                path.quadTo(cx - b, cy - b, cx, cy - a);
                path.close();
                c.drawPath(path, p);
                break;
            }
            case SINO:
                path.reset();
                path.moveTo(cx - k * 0.6f, cy + k * 0.42f);
                path.cubicTo(cx - k * 0.45f, cy + k * 0.2f, cx - k * 0.5f, cy - k * 0.65f, cx, cy - k * 0.65f);
                path.cubicTo(cx + k * 0.5f, cy - k * 0.65f, cx + k * 0.45f, cy + k * 0.2f, cx + k * 0.6f, cy + k * 0.42f);
                path.close();
                c.drawPath(path, p);
                c.drawLine(cx - k * 0.15f, cy + k * 0.68f, cx + k * 0.15f, cy + k * 0.68f, p);
                c.drawLine(cx, cy - k * 0.65f, cx, cy - k * 0.8f, p);
                break;
            case MAO:   // mão aberta: palma e quatro dedos + polegar
                for (int i = 0; i < 4; i++) {
                    float x = cx - k * 0.42f + i * k * 0.26f, topo = cy - k * (i == 0 || i == 3 ? 0.5f : 0.75f);
                    c.drawLine(x, cy + k * 0.05f, x, topo, p);
                }
                path.reset();
                path.moveTo(cx - k * 0.42f, cy + k * 0.05f);
                path.lineTo(cx - k * 0.42f, cy + k * 0.4f);
                path.quadTo(cx - k * 0.3f, cy + k * 0.8f, cx + k * 0.1f, cy + k * 0.8f);
                path.quadTo(cx + k * 0.4f, cy + k * 0.8f, cx + k * 0.45f, cy + k * 0.45f);
                path.lineTo(cx + k * 0.75f, cy + k * 0.05f);
                c.drawPath(path, p);
                c.drawLine(cx + k * 0.36f, cy + k * 0.05f, cx + k * 0.36f, cy + k * 0.45f, p);
                break;
            case CAIXA:   // caixa de arquivo (backup)
                r.set(cx - k * 0.75f, cy - k * 0.62f, cx + k * 0.75f, cy - k * 0.22f);
                c.drawRoundRect(r, k * 0.08f, k * 0.08f, p);
                r.set(cx - k * 0.62f, cy - k * 0.22f, cx + k * 0.62f, cy + k * 0.7f);
                c.drawRoundRect(r, k * 0.08f, k * 0.08f, p);
                c.drawLine(cx - k * 0.2f, cy + k * 0.08f, cx + k * 0.2f, cy + k * 0.08f, p);
                break;
            case AJUDA:
                c.drawCircle(cx, cy, k * 0.75f, p);
                r.set(cx - k * 0.25f, cy - k * 0.45f, cx + k * 0.25f, cy + k * 0.05f);
                c.drawArc(r, 180, 250, false, p);
                c.drawLine(cx + k * 0.02f, cy + k * 0.05f, cx, cy + k * 0.2f, p);
                p.setStyle(Paint.Style.FILL);
                c.drawCircle(cx, cy + k * 0.42f, w * 0.035f, p);
                break;
            case PALETA:   // aparência: círculo meio cheio (claro/escuro)
                c.drawCircle(cx, cy, k * 0.72f, p);
                path.reset();
                r.set(cx - k * 0.72f, cy - k * 0.72f, cx + k * 0.72f, cy + k * 0.72f);
                path.addArc(r, -90, 180);
                path.close();
                p.setStyle(Paint.Style.FILL);
                c.drawPath(path, p);
                break;
            case AJUSTES:   // três trilhos com botões (geral)
                for (int i = -1; i <= 1; i++) {
                    float y = cy + i * k * 0.5f, x = cx + (i == 0 ? k * 0.3f : -k * 0.25f);
                    c.drawLine(cx - k * 0.75f, y, x - k * 0.15f, y, p);
                    c.drawLine(x + k * 0.15f, y, cx + k * 0.75f, y, p);
                    c.drawCircle(x, y, k * 0.15f, p);
                }
                break;
        }
    }
}

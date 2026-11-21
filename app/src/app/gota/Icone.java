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
    static final int MAIS = 0, FECHAR = 1, SOM = 2, MUDO = 3, MIC = 4, ENVIAR = 5, CONFIG = 6, CLIPE = 7, TECLADO = 8, CAMERA = 9;
    private int tipo;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF r = new RectF();

    public Icone(Context c, int tipo) { super(c); this.tipo = tipo; }

    void setTipo(int t) { tipo = t; invalidate(); }

    @Override
    protected void onDraw(Canvas c) {
        float w = Math.min(getWidth(), getHeight()), cx = getWidth() / 2f, cy = getHeight() / 2f, s = w * 0.2f;
        p.setColor(Color.WHITE);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
        p.setStrokeWidth(w * 0.065f);
        p.setStyle(Paint.Style.STROKE);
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
}

package app.gota;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.SystemClock;
import android.view.View;
import java.util.Random;

/**
 * A gota: um personagem líquido, desenhado em código. Flutua, balança como gelatina, pisca, olha em volta,
 * muda de cor conforme o estado e, quando encaixada, gruda achatada na lateral da tela espiando para dentro.
 */
public class GotaView extends View {
    static final int PARADO = 0, PENSANDO = 1, FALANDO = 2, OUVINDO = 3, FELIZ = 4, PRECISA = 5;
    // cada estado puxa a cor própria da gota um pouco para um tom (pensando = violeta, ouvindo = rosa, feliz = menta, precisa de você = laranja)
    private static final int[][] TOM = {{0, 0}, {0xFFC4B5FD, 0xFF7C3AED}, {0xFFA5F3FC, 0xFF0891B2}, {0xFFFDA4AF, 0xFFE11D48}, {0xFF6EE7B7, 0xFF10B981}, {0xFFFDBA74, 0xFFEA580C}};
    private static final float[] FORCA = {0f, 0.5f, 0.2f, 0.65f, 0.45f, 0.8f};

    // humor e enfeites
    private String roupa = "nenhuma";
    private float sono = 0f;                 // 0 acordada … 1 dormindo (noite / bateria fraca)
    private boolean carregando = false, gravando = false;
    private long tontaAte = 0, coracaoEm = -10000;

    void setRoupa(String r) { roupa = r == null ? "nenhuma" : r; invalidate(); }
    void setHumor(float sono, boolean carregando) { this.sono = sono; this.carregando = carregando; }
    void setGravando(boolean g) { gravando = g; }
    /** Sacudiram a gota: fica tonta um pouquinho. */
    void tonta() { tontaAte = SystemClock.uptimeMillis() + 1800; splat(); }
    /** Carinho (toque duplo): pula feliz e solta um coração. */
    void carinho() { coracaoEm = SystemClock.uptimeMillis(); estado = FELIZ; felizAte = coracaoEm + 1400; splat(); }

    /** Desenha a gota parada num bitmap (para o widget). */
    static android.graphics.Bitmap retrato(Context c, Gota g, int px) {
        GotaView v = new GotaView(c, true);
        v.setCor(Gota.cores(g.cor));
        v.setRoupa(g.roupaEfetiva());
        v.c1 = v.base[0]; v.c2 = v.base[1];
        v.measure(MeasureSpec.makeMeasureSpec(px, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(px, MeasureSpec.EXACTLY));
        v.layout(0, 0, px, px);
        android.graphics.Bitmap b = android.graphics.Bitmap.createBitmap(px, px, android.graphics.Bitmap.Config.ARGB_8888);
        v.draw(new Canvas(b));
        return b;
    }
    private int[] base = {0xFF7DD3FC, 0xFF6366F1};

    private int estado = PARADO;
    private boolean novidade = false, mini = false;
    private float encaixe = 0f;   // 0 = solta, 1 = grudada na lateral
    private int lado = 1;         // +1 direita, -1 esquerda
    private int c1 = 0xFF7DD3FC, c2 = 0xFF6366F1;

    void setCor(int[] cor) { base = cor; }
    private final Paint corpo = new Paint(Paint.ANTI_ALIAS_FLAG), p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path forma = new Path();
    private final RectF r = new RectF();
    private final Random rnd = new Random();
    private final long t0 = SystemClock.uptimeMillis();
    private float gx, gy, alvoX, alvoY;
    private long proxOlhar, proxPiscar, piscarAte, felizAte, splatEm = -10000;

    public GotaView(Context c) { this(c, false); }

    public GotaView(Context c, boolean mini) {
        super(c);
        this.mini = mini;
        setLayerType(LAYER_TYPE_HARDWARE, null);
    }

    void setEstado(int e) {
        if (e == estado) return;
        estado = e;
        if (e == FELIZ) felizAte = SystemClock.uptimeMillis() + 1400;
        splat();
    }

    int getEstado() { return estado; }

    void setNovidade(boolean n) { novidade = n; }

    void setEncaixe(float k, int lado) { encaixe = k; this.lado = lado; parede = Float.NaN; }

    /** parede = distância (px) do centro até a borda da tela; enquanto colada, o corpo estica até tocá-la. */
    void setEncaixe(float k, int lado, float parede) { encaixe = k; this.lado = lado; this.parede = parede; }

    private float parede = Float.NaN;

    float getEncaixe() { return encaixe; }

    /** Balanço de gelatina (ao grudar, soltar ou mudar de estado). */
    void splat() { splatEm = SystemClock.uptimeMillis(); }

    private static int mistura(int a, int b, float f) {
        return Color.argb(
                (int) (Color.alpha(a) + (Color.alpha(b) - Color.alpha(a)) * f),
                (int) (Color.red(a) + (Color.red(b) - Color.red(a)) * f),
                (int) (Color.green(a) + (Color.green(b) - Color.green(a)) * f),
                (int) (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * f));
    }

    @Override
    protected void onDraw(Canvas c) {
        long agora = SystemClock.uptimeMillis();
        float t = (agora - t0) / 1000f;
        float W = getWidth(), H = getHeight();
        float L = mini ? Math.min(W, H) : H;
        float R = L * (mini ? 0.36f : 0.29f);
        int est = (estado == FELIZ && agora > felizAte) ? PARADO : estado;
        if (estado == FELIZ && agora > felizAte) estado = PARADO;

        int alvo1 = est == PARADO ? base[0] : mistura(base[0], TOM[est][0], FORCA[est]);
        int alvo2 = est == PARADO ? base[1] : mistura(base[1], TOM[est][1], FORCA[est]);
        c1 = mistura(c1, alvo1, 0.10f);
        c2 = mistura(c2, alvo2, 0.10f);

        // centro: solta no meio; encaixada, passa um pouco da borda (o corpo "gruda" na lateral)
        float cx = W / 2f;   // a janela acompanha o centro; aqui só muda a forma
        double achata = 1 - 0.38 * encaixe;
        if (!Float.isNaN(parede)) achata = Math.max(achata, (parede + 0.16f * R) / R);   // estica até a borda (gelatina)
        float cy = H * (mini ? 0.55f : 0.56f);
        float livre = 1f - encaixe * 0.7f;
        cy += (float) Math.sin(t * (est == PENSANDO ? 4.5 : est == PRECISA ? 7 : 1.8 - sono * 0.9)) * R * (est == PENSANDO ? 0.035f : est == PRECISA ? 0.05f : 0.06f) * livre;
        boolean estaTonta = agora < tontaAte;

        // gelatina: mola amortecida + respiração + fala
        float ts = (agora - splatEm) / 1000f;
        float mola = ts < 1.2f ? (float) (Math.exp(-ts * 5) * Math.sin(ts * 22)) * 0.10f : 0f;
        float resp = (float) Math.sin(t * 1.6) * 0.018f;
        float fala = est == FALANDO ? (float) Math.abs(Math.sin(t * 9)) * 0.045f : 0f;
        float sx = 1 + mola + resp - fala * 0.5f, sy = 1 - mola - resp + fala;

        // forma de gota (ponta para cima), girada para apontar para dentro quando encaixada
        double rot = Math.toRadians(-lado * 90 * encaixe);
        double cr = Math.cos(rot), sr = Math.sin(rot);
        float ondula = est == PENSANDO ? 0.045f : est == OUVINDO ? 0.035f : 0.02f;
        forma.reset();
        int N = 90;
        for (int i = 0; i <= N; i++) {
            double a = 2 * Math.PI * i / N;
            double topo = Math.max(0, -Math.sin(a));
            double raio = R * (1 + 0.34 * Math.pow(topo, 9) + ondula * Math.sin(3 * a + t * 2.4) + 0.012 * Math.sin(5 * a - t * 3.1));
            double x = raio * Math.cos(a), y = raio * Math.sin(a);
            double xr = x * cr - y * sr, yr = x * sr + y * cr;
            if (lado * xr > 0) xr *= achata;   // achata contra a parede / estica até ela
            float px = (float) (cx + xr * sx), py = (float) (cy + yr * sy);
            if (i == 0) forma.moveTo(px, py); else forma.lineTo(px, py);
        }
        forma.close();

        // brilho/sombra colorida em volta
        corpo.setShader(null);
        corpo.setStyle(Paint.Style.FILL);
        if (!mini) corpo.setShadowLayer(R * 0.38f, 0, R * 0.14f, Color.argb(110, Color.red(c2), Color.green(c2), Color.blue(c2)));
        corpo.setShader(new LinearGradient(cx - R, cy - R * 1.2f, cx + R * 0.8f, cy + R, c1, c2, Shader.TileMode.CLAMP));
        c.drawPath(forma, corpo);
        corpo.clearShadowLayer();

        // anel de "pensando" (girando) e de "ouvindo" (pulsando)
        if (!mini && est == PENSANDO) {
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeWidth(R * 0.07f);
            float rr = R * 1.42f;
            r.set(cx - rr, cy - rr, cx + rr, cy + rr);
            float ang = (t * 260) % 360;
            p.setColor(Color.argb(220, 255, 255, 255));
            c.drawArc(r, ang, 70, false, p);
            p.setColor(Color.argb(110, 255, 255, 255));
            c.drawArc(r, ang + 180, 40, false, p);
        }
        if (!mini && est == OUVINDO) {
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(R * 0.06f);
            for (int k = 0; k < 2; k++) {
                float f = ((t * 0.9f) + k * 0.5f) % 1f;
                p.setColor(Color.argb((int) (200 * (1 - f)), 255, 160, 180));
                c.drawCircle(cx, cy, R * (1.1f + 0.45f * f), p);
            }
        }

        if (!mini && est == PRECISA) {
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(R * 0.08f);
            float f = (t * 1.4f) % 1f;
            p.setColor(Color.argb((int) (230 * (1 - f)), 253, 186, 116));
            c.drawCircle(cx, cy, R * (1.05f + 0.5f * f), p);
        }

        // reflexo de vidro + borda clarinha
        c.save();
        c.clipPath(forma);
        p.setStyle(Paint.Style.FILL);
        p.setShader(new LinearGradient(cx, cy - R * 1.3f, cx, cy + R, Color.argb(90, 255, 255, 255), Color.argb(0, 255, 255, 255), Shader.TileMode.CLAMP));
        c.drawCircle(cx - R * 0.15f, cy - R * 0.55f, R * 0.95f, p);
        p.setShader(null);
        p.setColor(Color.argb(150, 255, 255, 255));
        c.save();
        c.rotate(-35, cx - R * 0.48f, cy - R * 0.38f);
        r.set(cx - R * 0.72f, cy - R * 0.47f, cx - R * 0.24f, cy - R * 0.29f);
        c.drawOval(r, p);
        c.restore();
        c.restore();
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Math.max(1f, R * 0.035f));
        p.setColor(Color.argb(70, 255, 255, 255));
        c.drawPath(forma, p);

        // olhar: passeia; encaixada, espia para dentro; pensando, olha para cima
        if (agora > proxOlhar) {
            alvoX = (rnd.nextFloat() * 2 - 1) * 0.8f;
            alvoY = (rnd.nextFloat() * 2 - 1) * 0.5f;
            proxOlhar = agora + 1500 + rnd.nextInt(2500);
        }
        float ax = alvoX, ay = alvoY;
        if (encaixe > 0.5f) { ax = -lado * 0.9f; ay = 0.1f; }
        if (est == PENSANDO) { ax = (float) Math.sin(t * 1.3) * 0.6f; ay = -0.8f; }
        if (est == OUVINDO || est == FALANDO || est == PRECISA) { ax = 0; ay = 0; }
        gx += (ax - gx) * 0.12f;
        gy += (ay - gy) * 0.12f;

        if (agora > proxPiscar) { piscarAte = agora + 150; proxPiscar = agora + 2200 + rnd.nextInt(3000); }
        float abre = agora < piscarAte ? 0.12f : 1f;

        float ex = cx - lado * encaixe * R * 0.42f + gx * R * 0.16f;
        float ey = cy + R * 0.02f + gy * R * 0.12f;
        float esp = R * 0.36f;
        float sonoAgora = (est == PARADO) ? sono : sono * 0.3f;
        float ew = R * (est == OUVINDO || est == PRECISA ? 0.21f : 0.17f),
              eh = R * (est == OUVINDO || est == PRECISA ? 0.36f : est == PENSANDO ? 0.24f : 0.30f) * abre * (1 - 0.6f * sonoAgora);
        p.setStyle(Paint.Style.FILL);
        p.setColor(Color.WHITE);
        if (estaTonta) {
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeWidth(R * 0.06f);
            for (int s = -1; s <= 1; s += 2) {
                float ox = ex + s * esp / 2, rr = ew * 0.95f;
                r.set(ox - rr, ey - rr, ox + rr, ey + rr);
                c.drawArc(r, (t * 720 * s) % 360, 270, false, p);
                r.set(ox - rr * 0.45f, ey - rr * 0.45f, ox + rr * 0.45f, ey + rr * 0.45f);
                c.drawArc(r, (t * 720 * s + 180) % 360, 240, false, p);
            }
        } else if (est == FELIZ) {
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeWidth(R * 0.09f);
            for (int s = -1; s <= 1; s += 2) {
                r.set(ex + s * esp / 2 - ew * 0.9f, ey - eh * 0.25f, ex + s * esp / 2 + ew * 0.9f, ey + eh * 0.55f);
                c.drawArc(r, 200, 140, false, p);
            }
        } else {
            for (int s = -1; s <= 1; s += 2) {
                float ox = ex + s * esp / 2;
                r.set(ox - ew / 2, ey - eh / 2, ox + ew / 2, ey + eh / 2);
                c.drawRoundRect(r, ew / 2, ew / 2, p);
            }
        }
        // boquinha falando
        if (est == FALANDO) {
            float m = R * (0.05f + 0.12f * (float) Math.abs(Math.sin(t * 9)));
            p.setStyle(Paint.Style.FILL);
            p.setColor(Color.argb(220, 255, 255, 255));
            r.set(ex - R * 0.1f, ey + R * 0.27f - m / 2, ex + R * 0.1f, ey + R * 0.27f + m / 2);
            c.drawRoundRect(r, R * 0.1f, R * 0.1f, p);
        }

        desenharRoupa(c, ex, ey, R, esp, t);

        if (!mini && agora - coracaoEm < 1400) {
            float f = (agora - coracaoEm) / 1400f;
            desenharCoracao(c, cx + lado * 0 + R * 0.6f * (1 - encaixe) - lado * encaixe * R * 0.6f, cy - R * (1.1f + 0.9f * f), R * 0.32f * (0.6f + 0.6f * f), (int) (255 * (1 - f)));
        }
        if (!mini && sonoAgora > 0.45f && est == PARADO) {
            p.setStyle(Paint.Style.FILL);
            p.setTextSize(R * 0.42f);
            p.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
            for (int k = 0; k < 2; k++) {
                float f = ((t * 0.35f) + k * 0.5f) % 1f;
                p.setColor(Color.argb((int) (220 * (1 - f)), 255, 255, 255));
                c.drawText("z", ex - lado * encaixe * R * 0.4f + R * 0.5f * (1 - encaixe) + f * R * 0.3f, ey - R * (0.9f + f * 0.7f), p);
            }
        }
        if (!mini && carregando) {
            float f = (float) (0.5 + 0.5 * Math.sin(t * 3));
            p.setStyle(Paint.Style.FILL);
            p.setColor(Color.argb((int) (120 + 135 * f), 254, 240, 138));
            float bx = ex + R * 0.62f * (1 - encaixe) - lado * encaixe * R * 0.1f, by = cy + R * 0.55f, k = R * 0.16f;
            Path raio = new Path();
            raio.moveTo(bx + k * 0.2f, by - k); raio.lineTo(bx - k * 0.5f, by + k * 0.1f); raio.lineTo(bx, by + k * 0.1f);
            raio.lineTo(bx - k * 0.2f, by + k); raio.lineTo(bx + k * 0.5f, by - k * 0.1f); raio.lineTo(bx, by - k * 0.1f); raio.close();
            c.drawPath(raio, p);
        }
        if (gravando) {
            float f = (float) (0.5 + 0.5 * Math.sin(t * 5));
            p.setStyle(Paint.Style.FILL);
            p.setColor(Color.WHITE);
            float gx2 = ex - lado * encaixe * R * 0.1f - R * 0.55f * (1 - encaixe), gy2 = cy + R * 0.6f;
            c.drawCircle(gx2, gy2, R * 0.15f, p);
            p.setColor(Color.argb((int) (160 + 95 * f), 239, 68, 68));
            c.drawCircle(gx2, gy2, R * 0.1f, p);
        }

        // bolinha de mensagem nova
        if (novidade) {
            float bx = cx - lado * encaixe * R * 0.55f + (1 - encaixe) * R * 0.75f, by = cy - R * 0.8f;
            float pulso = 1 + 0.12f * (float) Math.sin(t * 6);
            p.setStyle(Paint.Style.FILL);
            p.setColor(Color.WHITE);
            c.drawCircle(bx, by, R * 0.2f * pulso, p);
            p.setColor(0xFFFF3B5C);
            c.drawCircle(bx, by, R * 0.14f * pulso, p);
        }

        if (encaixe > 0.99f && est == PARADO && !novidade && !gravando && !carregando && sono < 0.45f && agora > tontaAte) postInvalidateDelayed(33);
        else postInvalidateOnAnimation();
    }

    private void desenharCoracao(Canvas c, float x, float y, float k, int alfa) {
        Path h = new Path();
        h.moveTo(x, y + k * 0.9f);
        h.cubicTo(x - k * 1.6f, y - k * 0.2f, x - k * 0.7f, y - k * 1.3f, x, y - k * 0.4f);
        h.cubicTo(x + k * 0.7f, y - k * 1.3f, x + k * 1.6f, y - k * 0.2f, x, y + k * 0.9f);
        p.setStyle(Paint.Style.FILL);
        p.setColor(Color.argb(alfa, 255, 92, 138));
        c.drawPath(h, p);
    }

    /** Roupinhas desenhadas em código (sempre em pé, presas acima dos olhos). */
    private void desenharRoupa(Canvas c, float ex, float ey, float R, float esp, float t) {
        if (roupa == null || roupa.equals("nenhuma") || roupa.equals("auto")) return;
        float topo = ey - R * 0.62f;   // "testa" da gota
        Path q = new Path();
        p.setShader(null);
        switch (roupa) {
            case "chapeu": {   // chapéu de festa
                float b = R * 0.40f, hgt = R * 0.95f, ax = ex + R * 0.1f;
                q.moveTo(ex - b, topo); q.lineTo(ex + b, topo); q.lineTo(ax, topo - hgt); q.close();
                p.setStyle(Paint.Style.FILL);
                p.setShader(new LinearGradient(ex - b, topo, ex + b, topo - hgt, 0xFFF472B6, 0xFFFACC15, Shader.TileMode.CLAMP));
                c.drawPath(q, p);
                p.setShader(null);
                c.save(); c.clipPath(q);
                p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(R * 0.07f); p.setColor(Color.argb(200, 255, 255, 255));
                for (int k = 1; k <= 3; k++) c.drawLine(ex - b, topo - hgt * k / 4f + R * 0.12f, ex + b, topo - hgt * k / 4f - R * 0.12f, p);
                c.restore();
                p.setStyle(Paint.Style.FILL); p.setColor(0xFF60A5FA);
                c.drawCircle(ax, topo - hgt, R * 0.12f, p);
                break;
            }
            case "gorro": {   // gorro de Natal
                float b = R * 0.52f;
                q.moveTo(ex - b, topo);
                q.cubicTo(ex - b * 0.6f, topo - R * 0.9f, ex + b * 0.9f, topo - R * 1.05f, ex + b * 1.35f, topo - R * 0.35f);
                q.lineTo(ex + b, topo); q.close();
                p.setStyle(Paint.Style.FILL); p.setColor(0xFFDC2626);
                c.drawPath(q, p);
                p.setColor(Color.WHITE);
                r.set(ex - b * 1.1f, topo - R * 0.13f, ex + b * 1.1f, topo + R * 0.13f);
                c.drawRoundRect(r, R * 0.13f, R * 0.13f, p);
                c.drawCircle(ex + b * 1.35f, topo - R * 0.35f, R * 0.14f, p);
                break;
            }
            case "coroa": {
                float b = R * 0.40f, hgt = R * 0.45f;
                q.moveTo(ex - b, topo); q.lineTo(ex - b, topo - hgt); q.lineTo(ex - b * 0.5f, topo - hgt * 0.45f);
                q.lineTo(ex, topo - hgt * 1.15f); q.lineTo(ex + b * 0.5f, topo - hgt * 0.45f); q.lineTo(ex + b, topo - hgt);
                q.lineTo(ex + b, topo); q.close();
                p.setStyle(Paint.Style.FILL);
                p.setShader(new LinearGradient(ex, topo - hgt, ex, topo, 0xFFFDE68A, 0xFFF59E0B, Shader.TileMode.CLAMP));
                c.drawPath(q, p);
                p.setShader(null);
                p.setColor(0xFFEF4444); c.drawCircle(ex, topo - hgt * 0.35f, R * 0.06f, p);
                p.setColor(0xFF3B82F6); c.drawCircle(ex - b * 0.6f, topo - hgt * 0.3f, R * 0.05f, p);
                c.drawCircle(ex + b * 0.6f, topo - hgt * 0.3f, R * 0.05f, p);
                break;
            }
            case "laco": {   // laço no alto, de lado
                float x = ex + R * 0.42f, y = topo - R * 0.05f, k = R * 0.26f;
                p.setStyle(Paint.Style.FILL); p.setColor(0xFFF472B6);
                q.moveTo(x, y); q.lineTo(x - k * 1.2f, y - k * 0.8f); q.lineTo(x - k * 1.2f, y + k * 0.8f); q.close();
                q.moveTo(x, y); q.lineTo(x + k * 1.2f, y - k * 0.8f); q.lineTo(x + k * 1.2f, y + k * 0.8f); q.close();
                c.drawPath(q, p);
                p.setColor(0xFFDB2777); c.drawCircle(x, y, k * 0.38f, p);
                break;
            }
            case "flor": {
                float x = ex - R * 0.45f, y = topo, k = R * 0.13f;
                p.setStyle(Paint.Style.FILL); p.setColor(Color.WHITE);
                for (int i = 0; i < 5; i++) {
                    double a = t * 0.4 + i * Math.PI * 2 / 5;
                    c.drawCircle(x + (float) Math.cos(a) * k * 1.3f, y + (float) Math.sin(a) * k * 1.3f, k, p);
                }
                p.setColor(0xFFFACC15); c.drawCircle(x, y, k * 0.9f, p);
                break;
            }
            case "oculos": {   // óculos escuros
                float w = esp * 0.5f + R * 0.16f, hh = R * 0.26f;
                p.setStyle(Paint.Style.FILL); p.setColor(0xF0111827);
                for (int s = -1; s <= 1; s += 2) {
                    float ox = ex + s * esp / 2;
                    r.set(ox - w / 2, ey - hh / 2, ox + w / 2, ey + hh / 2);
                    c.drawRoundRect(r, hh * 0.45f, hh * 0.45f, p);
                }
                p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(R * 0.05f); p.setColor(0xF0111827);
                c.drawLine(ex - esp / 2 + w / 2, ey - hh * 0.2f, ex + esp / 2 - w / 2, ey - hh * 0.2f, p);
                p.setColor(Color.argb(150, 255, 255, 255)); p.setStrokeWidth(R * 0.035f);
                for (int s = -1; s <= 1; s += 2) {
                    float ox = ex + s * esp / 2;
                    c.drawLine(ox - w * 0.3f, ey - hh * 0.1f, ox - w * 0.1f, ey - hh * 0.32f, p);
                }
                break;
            }
            case "fones": {
                p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(R * 0.1f); p.setStrokeCap(Paint.Cap.ROUND); p.setColor(0xFF1F2937);
                float rr = R * 0.78f;
                r.set(ex - rr, ey - rr * 1.05f, ex + rr, ey + rr * 0.95f);
                c.drawArc(r, 200, 140, false, p);
                p.setStyle(Paint.Style.FILL); p.setColor(0xFF374151);
                for (int s = -1; s <= 1; s += 2) {
                    float ox = ex + s * rr * 0.92f;
                    r.set(ox - R * 0.13f, ey - R * 0.38f, ox + R * 0.13f, ey + R * 0.02f);
                    c.drawRoundRect(r, R * 0.1f, R * 0.1f, p);
                }
                break;
            }
        }
        p.setShader(null);
    }
}

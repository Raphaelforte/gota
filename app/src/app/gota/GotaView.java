package app.gota;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.DashPathEffect;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.SystemClock;
import android.view.View;
import java.util.Random;

/**
 * A gota: um personagem líquido, desenhado em código. Flutua, balança como gelatina, pisca, olha em volta,
 * muda de cor conforme o estado e, quando encaixada, gruda achatada na lateral da tela espiando para dentro.
 * É um bonequinho de pelúcia: feltro (textura de fibras), costura e pelinhos na beirada, em várias formas
 * (as mesmas do gota-desenho.js do computador).
 */
public class GotaView extends View {
    static final int PARADO = 0, PENSANDO = 1, FALANDO = 2, OUVINDO = 3, FELIZ = 4, PRECISA = 5;
    // cada estado puxa a cor própria da gota um pouco para um tom (pensando = violeta, ouvindo = rosa, feliz = menta, precisa de você = laranja)
    private static final int[][] TOM = {{0, 0}, {0xFFC4B5FD, 0xFF7C3AED}, {0xFFA5F3FC, 0xFF0891B2}, {0xFFFDA4AF, 0xFFE11D48}, {0xFF6EE7B7, 0xFF10B981}, {0xFFFDBA74, 0xFFEA580C}};
    private static final float[] FORCA = {0f, 0.5f, 0.2f, 0.65f, 0.45f, 0.8f};

    /** Formas do bonequinho (as mesmas que o cérebro aceita). Desconhecida ou vazia = gota. */
    static final String[] FORMAS = {"gota", "nuvem", "seixo", "fantasma", "agua-viva", "polvo", "circulo", "estrela"};

    static String formaValida(String f) {
        if (f != null) for (String x : FORMAS) if (x.equals(f)) return x;
        return "gota";
    }

    private static double elipse(double a, double rx, double ry) { double c = Math.cos(a) / rx, s = Math.sin(a) / ry; return 1 / Math.sqrt(c * c + s * s); }

    /** Raio do contorno (múltiplo de R) no ângulo a (0 = direita, π/2 = embaixo), igual ao raioForma() do gota-desenho.js. */
    static double raioForma(String f, double a, double t, double ondula) {
        double s = Math.sin(a), topo = Math.max(0, -s), baixo = Math.max(0, s);
        double vivo = ondula * Math.sin(3 * a + t * 2.4) + 0.012 * Math.sin(5 * a - t * 3.1);
        switch (f) {
            case "circulo": return 1 + vivo * 0.6;
            case "seixo": return elipse(a, 1.16, 0.86) * (1 + 0.035 * Math.sin(2 * a + 0.7)) + vivo * 0.5;
            case "nuvem": return elipse(a, 1.12, 0.94) * (0.8 + 0.24 * Math.pow(Math.abs(Math.cos(3.5 * (a + Math.PI / 2))), 0.45)) * (1 - 0.14 * baixo) + vivo * 0.4;
            case "estrela": return 0.86 + 0.32 * Math.pow((1 + Math.cos(5 * (a + Math.PI / 2))) / 2, 1.5) + vivo * 0.4;
            case "fantasma": return elipse(a, 0.94, 1) * (1 + 0.3 * Math.pow(baixo, 1.2)) + 0.11 * Math.pow(baixo, 3) * Math.cos(10 * a + t * 3) + vivo * 0.5;
            case "agua-viva": return (1.02 + 0.04 * topo) * (1 - 0.36 * Math.pow(baixo, 1.3)) + 0.045 * baixo * Math.sin(10 * a + t * 2) + vivo * 0.5;
            case "polvo": return (1 + 0.08 * topo * topo) * (1 - 0.12 * baixo) + Math.pow(baixo, 1.3) * 0.4 * Math.sqrt(Math.max(0, Math.cos(10 * a + Math.sin(t * 2) * 0.6))) + vivo * 0.5;
            default: return 1 + 0.34 * Math.pow(topo, 9) + vivo;   // gota: ponta para cima
        }
    }

    // textura de feltro: pintinhas e fibrinhas, gerada uma vez (semente fixa) e repetida por um BitmapShader
    private static Bitmap feltro;

    private static synchronized Bitmap feltro() {
        if (feltro != null) return feltro;
        int T = 96;
        Bitmap b = Bitmap.createBitmap(T, T, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        Paint q = new Paint(Paint.ANTI_ALIAS_FLAG);
        Random r = new Random(20241203);
        for (int i = 0; i < 1100; i++) {
            boolean claro = r.nextFloat() < 0.5f;
            q.setColor(claro ? Color.argb((int) (255 * (0.05f + r.nextFloat() * 0.10f)), 255, 255, 255) : Color.argb((int) (255 * (0.04f + r.nextFloat() * 0.08f)), 0, 0, 0));
            int x = r.nextInt(T), y = r.nextInt(T);
            c.drawRect(x, y, x + 1, y + 1, q);
        }
        q.setStyle(Paint.Style.STROKE);
        q.setStrokeWidth(0.6f);
        q.setStrokeCap(Paint.Cap.ROUND);
        Path f = new Path();
        for (int i = 0; i < 150; i++) {
            float x = r.nextFloat() * T, y = r.nextFloat() * T, a = (float) (r.nextFloat() * Math.PI * 2), l = 2 + r.nextFloat() * 5, curva = (r.nextFloat() - 0.5f) * 1.4f;
            q.setColor(r.nextFloat() < 0.55f ? Color.argb((int) (255 * (0.08f + r.nextFloat() * 0.12f)), 255, 255, 255) : Color.argb((int) (255 * (0.05f + r.nextFloat() * 0.07f)), 0, 0, 0));
            for (int dx = 0; dx >= -T; dx -= T) for (int dy = 0; dy >= -T; dy -= T) {   // as fibras da beirada continuam do outro lado
                if ((dx != 0 && x + l < T) || (dy != 0 && y + l < T)) continue;
                f.reset();
                f.moveTo(x + dx, y + dy);
                f.quadTo(x + dx + (float) Math.cos(a + curva) * l * 0.5f, y + dy + (float) Math.sin(a + curva) * l * 0.5f, x + dx + (float) Math.cos(a) * l, y + dy + (float) Math.sin(a) * l);
                c.drawPath(f, q);
            }
        }
        feltro = b;
        return b;
    }

    private String forma = "gota";
    private int anel = 0;
    private BitmapShader texturaFeltro;
    private final Matrix matrizFeltro = new Matrix();
    private final Path costura = new Path(), tentaculo = new Path();
    private final float[] pts = new float[2 * 91];
    private final float[][] pelos = new float[90][];   // posição no contorno, tamanho, inclinação, claro (1) ou escuro (0)
    private final Paint textoAnel = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint sprPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Path boca = new Path();

    /** Forma do bonequinho (gota, nuvem, seixo, fantasma, agua-viva, polvo, circulo, estrela). */
    void setForma(String f) { String n = formaValida(f); if (!n.equals(forma)) { forma = n; splat(); invalidate(); } }
    String getForma() { return forma; }
    /** Anel de notificação: n > 0 = aro com o número de mensagens não lidas; 0 = sem anel. */
    void setAnel(int n) { n = Math.max(0, n); if (n != anel) { anel = n; invalidate(); } }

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
    static android.graphics.Bitmap retrato(Context c, Gota g, int px) { return retrato(c, g, px, null); }

    static android.graphics.Bitmap retrato(Context c, Gota g, int px, String forma) {
        GotaView v = new GotaView(c, true);
        v.setForma(forma);
        v.setCor(Gota.cores(g.cor));
        v.setRoupa(g.roupaEfetiva());
        v.c1 = v.base[0]; v.c2 = v.base[1];
        v.measure(MeasureSpec.makeMeasureSpec(px, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(px, MeasureSpec.EXACTLY));
        v.layout(0, 0, px, px);
        android.graphics.Bitmap b = android.graphics.Bitmap.createBitmap(px, px, android.graphics.Bitmap.Config.ARGB_8888);
        v.draw(new Canvas(b));
        return b;
    }
    /** Retrato parado de uma cor/forma/roupa (testes e prévias). */
    static android.graphics.Bitmap retrato(Context c, String cor, String forma, String roupa, int px, int estado) {
        GotaView v = new GotaView(c, true);
        v.setForma(forma);
        v.setCor(Gota.cores(cor));
        v.setRoupa(roupa);
        v.c1 = v.base[0]; v.c2 = v.base[1];
        v.estado = estado; v.felizAte = Long.MAX_VALUE; v.proxPiscar = Long.MAX_VALUE;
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
    private final Path contorno = new Path();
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
        for (int i = 0; i < pelos.length; i++)
            pelos[i] = new float[]{rnd.nextFloat(), 0.015f + rnd.nextFloat() * 0.035f, (rnd.nextFloat() - 0.5f) * 1.2f, rnd.nextFloat() < 0.6f ? 1 : 0};
        textoAnel.setColor(Color.WHITE);
        textoAnel.setTextAlign(Paint.Align.CENTER);
        textoAnel.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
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
        if (mini && (forma.equals("agua-viva") || forma.equals("fantasma"))) cy -= R * 0.12f;   // tentáculos/barra precisam de espaço embaixo
        else if (mini && forma.equals("polvo")) cy -= R * 0.07f;   // os tentáculos precisam de espaço embaixo
        float cy0 = cy, livre = 1f - encaixe * 0.7f;
        cy += (float) Math.sin(t * (est == PENSANDO ? 4.5 : est == PRECISA ? 7 : 1.8 - sono * 0.9)) * R * (est == PENSANDO ? 0.035f : est == PRECISA ? 0.05f : 0.06f) * livre;
        boolean estaTonta = agora < tontaAte;

        // gelatina: mola amortecida + respiração + fala
        float ts = (agora - splatEm) / 1000f;
        float mola = ts < 1.2f ? (float) (Math.exp(-ts * 5) * Math.sin(ts * 22)) * 0.10f : 0f;
        float resp = (float) Math.sin(t * 1.6) * 0.018f;
        float fala = est == FALANDO ? (float) Math.abs(Math.sin(t * 9)) * 0.045f : 0f;
        float sx = 1 + mola + resp - fala * 0.5f, sy = 1 - mola - resp + fala;

        // contorno da forma; a gota gira para apontar para dentro quando encaixada (as outras só achatam na parede)
        String fm = forma;
        double rot = fm.equals("gota") ? Math.toRadians(-lado * 90 * encaixe) : 0;
        double cr = Math.cos(rot), sr = Math.sin(rot);
        float ondula = est == PENSANDO ? 0.045f : est == OUVINDO ? 0.035f : 0.02f;
        contorno.reset();
        costura.reset();
        int N = 90;
        for (int i = 0; i <= N; i++) {
            double a = 2 * Math.PI * i / N;
            double raio = R * raioForma(fm, a, t, ondula);
            for (int k = 0; k < 2; k++) {   // k = 0: contorno; k = 1: costura (um pouco para dentro)
                double rr = k == 0 ? raio : raio * 0.82;
                double x = rr * Math.cos(a), y = rr * Math.sin(a);
                double xr = x * cr - y * sr, yr = x * sr + y * cr;
                if (lado * xr > 0) xr *= achata;   // achata contra a parede / estica até ela
                float px = (float) (cx + xr * sx), py = (float) (cy + yr * sy);
                Path alvo = k == 0 ? contorno : costura;
                if (i == 0) alvo.moveTo(px, py); else alvo.lineTo(px, py);
                if (k == 0) { pts[2 * i] = px; pts[2 * i + 1] = py; }
            }
        }
        contorno.close();
        costura.close();
        Path forma = contorno;

        // pelúcia pré-renderizada (assets/pelucia); se faltar, o desenho em código
        int tamSpr = Pelucia.tamanho(R);
        Bitmap spr = Pelucia.colorida(getContext(), fm, tamSpr, c1, c2);
        if (spr != null) {
            // sombra macia no chão (fica parada enquanto o corpo flutua)
            float chao = cy0 + R * Math.min(1.25f, Pelucia.baixo(getContext(), fm, tamSpr)) * (mini ? 0.96f : 1f);
            float sw = R * (mini ? 0.95f : 1.05f) * (1 - 0.3f * encaixe), sh2 = R * (mini ? 0.2f : 0.24f);
            p.setStyle(Paint.Style.FILL);
            p.setColor(Color.BLACK);
            p.setShader(new RadialGradient(cx, chao, sw, new int[]{Color.argb(mini ? 128 : 153, 0, 0, 0), Color.argb(71, 0, 0, 0), 0}, new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP));
            c.save(); c.scale(1, sh2 / sw, cx, chao); c.drawCircle(cx, chao, sw, p); c.restore();
            if (!mini) {   // brilho colorido em volta
                p.setShader(new RadialGradient(cx, cy, R * 1.7f, new int[]{Color.argb(56, Color.red(c2), Color.green(c2), Color.blue(c2)), Color.argb(56, Color.red(c2), Color.green(c2), Color.blue(c2)), Color.argb(0, Color.red(c2), Color.green(c2), Color.blue(c2))}, new float[]{0f, 0.35f, 1f}, Shader.TileMode.CLAMP));
                c.drawRect(cx - R * 2, cy - R * 2, cx + R * 2, cy + R * 2, p);
            }
            p.setShader(null);
            float escS = R / (Pelucia.RAIO * spr.getWidth()), meia = (float) (1 - (1 - achata) / 2);
            c.save();
            c.translate(cx - lado * R * (float) (1 - achata) * 0.5f, cy);
            c.rotate((float) Math.toDegrees(rot));
            c.scale(escS * sx * meia, escS * sy);
            sprPaint.setAlpha(255);
            c.drawBitmap(spr, -Pelucia.CX * spr.getWidth(), -Pelucia.CY * spr.getWidth(), sprPaint);
            c.restore();
        } else {
            // água-viva: tentáculos de feltro balançando atrás do corpo
            if (fm.equals("agua-viva")) {
                p.setShader(null);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeCap(Paint.Cap.ROUND);
                p.setStrokeJoin(Paint.Join.ROUND);
                p.setStrokeWidth(R * 0.1f);
                float comp = R * (mini ? 0.62f : 0.78f);
                for (int k = 0; k < 5; k++) {
                    float x0 = (float) (cx + (k - 2) * R * 0.3f * achata), y0 = cy + R * 0.45f;
                    int cc = k % 2 == 1 ? c1 : c2;
                    p.setColor(Color.argb(217, Color.red(cc), Color.green(cc), Color.blue(cc)));
                    tentaculo.reset();
                    tentaculo.moveTo(x0, y0);
                    for (int j = 1; j <= 6; j++) tentaculo.lineTo(x0 + (float) Math.sin(t * 2.6 + k * 1.3 + j * 0.9) * R * 0.07f * j / 3f, y0 + comp * j / 6f);
                    c.drawPath(tentaculo, p);
                }
            }

            // brilho/sombra colorida em volta (no retratinho, só uma beirada macia)
            corpo.setShader(null);
            corpo.setStyle(Paint.Style.FILL);
            if (!mini) corpo.setShadowLayer(R * 0.38f, 0, R * 0.14f, Color.argb(110, Color.red(c2), Color.green(c2), Color.blue(c2)));
            else corpo.setShadowLayer(Math.max(1f, R * 0.1f), 0, 0, Color.argb(128, Color.red(c2), Color.green(c2), Color.blue(c2)));
            corpo.setShader(new LinearGradient(cx - R, cy - R * 1.2f, cx + R * 0.8f, cy + R, c1, c2, Shader.TileMode.CLAMP));
            c.drawPath(forma, corpo);
            corpo.clearShadowLayer();

        }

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

        if (est == PRECISA) {   // no retratinho também (é o "precisa de você" do dock), mas sem sair do quadro
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(Math.max(2f, R * 0.08f));
            float f = (t * 1.4f) % 1f;
            p.setColor(Color.argb((int) (230 * (1 - f)), 253, 186, 116));
            c.drawCircle(cx, cy, R * (mini ? 1.04f + 0.22f * f : 1.05f + 0.5f * f), p);
        }

        float dens = getResources().getDisplayMetrics().density;
        if (spr == null) {
        // feltro: volume macio (luz em cima, sombra na beirada), textura de fibras, brilho fosco e a costura
        int esc = GotaViewMistura.escurecer(c2);
        c.save();
        c.clipPath(forma);
        p.setStyle(Paint.Style.FILL);
        p.setShader(new RadialGradient(cx - R * 0.35f, cy - R * 0.5f, R * 1.3f, Color.argb(77, 255, 255, 255), Color.argb(0, 255, 255, 255), Shader.TileMode.CLAMP));
        c.drawRect(cx - R * 2, cy - R * 2, cx + R * 2, cy + R * 2, p);
        p.setShader(new RadialGradient(cx, cy + R * 0.1f, R * 1.45f,
                new int[]{Color.argb(0, Color.red(esc), Color.green(esc), Color.blue(esc)), Color.argb(0, Color.red(esc), Color.green(esc), Color.blue(esc)),
                        Color.argb(107, Color.red(esc), Color.green(esc), Color.blue(esc))}, new float[]{0f, 0.345f, 1f}, Shader.TileMode.CLAMP));
        c.drawRect(cx - R * 2, cy - R * 2, cx + R * 2, cy + R * 2, p);
        if (texturaFeltro == null) texturaFeltro = new BitmapShader(feltro(), Shader.TileMode.REPEAT, Shader.TileMode.REPEAT);
        float escala = Math.max(0.6f, Math.min(1.6f, R / (30f * dens))) * dens;
        matrizFeltro.setScale(escala, escala);
        texturaFeltro.setLocalMatrix(matrizFeltro);
        p.setShader(texturaFeltro);
        c.drawRect(cx - R * 2, cy - R * 2, cx + R * 2, cy + R * 2, p);
        p.setShader(null);
        p.setColor(Color.argb(66, 255, 255, 255));
        c.save();
        c.rotate(-35, cx - R * 0.48f, cy - R * 0.38f);
        r.set(cx - R * 0.72f, cy - R * 0.48f, cx - R * 0.24f, cy - R * 0.28f);
        c.drawOval(r, p);
        c.restore();
        c.restore();
        p.setStyle(Paint.Style.STROKE);
        if (R >= 11 * dens * 0.9f || !mini) {
            p.setStrokeWidth(Math.max(0.8f * dens, R * 0.03f));
            p.setColor(Color.argb(56, Color.red(esc), Color.green(esc), Color.blue(esc)));
            c.drawPath(costura, p);
            p.setPathEffect(new DashPathEffect(new float[]{R * 0.075f, R * 0.065f}, R * 0.02f));
            p.setColor(Color.argb(107, 255, 255, 255));
            c.drawPath(costura, p);
            p.setPathEffect(null);
        }
        // beirada felpuda: pelinhos saindo do contorno
        if (R >= 12 * dens * 0.9f || !mini) {
            p.setStrokeWidth(Math.max(0.6f * dens, R * 0.022f));
            p.setStrokeCap(Paint.Cap.ROUND);
            for (float[] pe : pelos) {
                int i = (int) (pe[0] * N) * 2;
                float x = pts[i], y = pts[i + 1];
                double a = Math.atan2(y - cy, x - cx) + pe[2];
                float l = R * pe[1], ca = (float) Math.cos(a), sa = (float) Math.sin(a);
                p.setColor(pe[3] > 0 ? Color.argb(102, Color.red(c1), Color.green(c1), Color.blue(c1)) : Color.argb(89, Color.red(c2), Color.green(c2), Color.blue(c2)));
                c.drawLine(x - ca * l * 0.6f, y - sa * l * 0.6f, x + ca * l, y + sa * l, p);
            }
        } else {
            p.setStrokeWidth(Math.max(1f, R * 0.04f));
            p.setColor(Color.argb(46, 255, 255, 255));
            c.drawPath(forma, p);
        }

        }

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
        float ey = cy + R * (fm.equals("agua-viva") ? -0.06f : fm.equals("gota") ? 0.08f : 0.02f) + gy * R * 0.12f;
        float esp = R * 0.5f;
        float sonoAgora = (est == PARADO) ? sono : sono * 0.3f;
        desenharRosto(c, ex, ey, R, esp, abre, est, estaTonta, sonoAgora, t, dens);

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

        // anel de notificação (mensagens não lidas) ou bolinha de mensagem nova
        if (anel > 0) desenharAnel(c, cx, cy, R, W, H, t);
        else if (novidade) {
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

    /** Aro rosado em volta do boneco + selozinho com quantas mensagens não lidas (encaixada: o selo fica do lado de dentro). */
    private void desenharAnel(Canvas c, float cx, float cy, float R, float W, float H, float t) {
        float rr = R * (mini ? 1.2f : 1.3f), pulso = 0.75f + 0.25f * (float) Math.sin(t * 3);
        p.setShader(null);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Math.max(2f, R * 0.07f));
        p.setColor(Color.argb((int) (217 * pulso), 255, 59, 92));
        c.drawCircle(cx, cy, rr, p);
        float dens = getResources().getDisplayMetrics().density;
        float br = Math.max(7 * dens, R * (mini ? 0.34f : 0.26f));
        double ang = Math.toRadians(encaixe > 0.5f ? (lado > 0 ? -135 : -45) : -45);
        float bx = Math.max(br + 1, Math.min(W - br - 1, cx + rr * (float) Math.cos(ang)));
        float by = Math.max(br + 1, Math.min(H - br - 1, cy + rr * (float) Math.sin(ang)));
        String txt = anel > 9 ? "9+" : String.valueOf(anel);
        p.setStyle(Paint.Style.FILL);
        p.setColor(Color.WHITE);
        c.drawCircle(bx, by, br + Math.max(1f, br * 0.15f), p);
        p.setColor(0xFFFF3B5C);
        c.drawCircle(bx, by, br, p);
        textoAnel.setTextSize(br * (txt.length() > 1 ? 1.05f : 1.25f));
        c.drawText(txt, bx, by - (textoAnel.descent() + textoAnel.ascent()) / 2, textoAnel);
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
        Paint.Cap capAntes = p.getStrokeCap();
        c.save();
        // os enfeites pendem para +x; encostada na borda direita, espelha para cair para dentro da tela
        if (encaixe > 0.5f && lado > 0) c.scale(-1, 1, ex, ey);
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
                float x = ex + R * 0.45f, y = topo, k = R * 0.13f;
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
            case "oculos_grau": {   // óculos redondos de armação fina
                float rr = R * 0.2f;
                for (int s = -1; s <= 1; s += 2) {
                    float ox = ex + s * esp / 2;
                    p.setStyle(Paint.Style.FILL); p.setColor(Color.argb(38, 255, 255, 255));
                    c.drawCircle(ox, ey, rr, p);
                    p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(R * 0.055f); p.setColor(0xFF4A3426);
                    c.drawCircle(ox, ey, rr, p);
                    c.drawLine(ox + s * rr, ey - rr * 0.2f, ox + s * (rr + R * 0.22f), ey - rr * 0.45f, p);
                }
                r.set(ex - esp / 2 + rr * 0.9f, ey - rr * 0.55f, ex + esp / 2 - rr * 0.9f, ey + rr * 0.15f);
                c.drawArc(r, 200, 140, false, p);
                p.setColor(Color.argb(170, 255, 255, 255)); p.setStrokeWidth(R * 0.03f);
                for (int s = -1; s <= 1; s += 2) {
                    float ox = ex + s * esp / 2;
                    r.set(ox - rr * 0.7f, ey - rr * 0.7f, ox + rr * 0.7f, ey + rr * 0.7f);
                    c.drawArc(r, 200, 50, false, p);
                }
                break;
            }
            case "oculos_coracao": {   // óculos de coração
                float k = R * 0.2f;
                for (int s = -1; s <= 1; s += 2) {
                    float ox = ex + s * esp / 2, oy = ey + k * 0.05f;
                    Path h = new Path();
                    h.moveTo(ox, oy + k * 0.95f);
                    h.cubicTo(ox - k * 1.7f, oy - k * 0.1f, ox - k * 0.8f, oy - k * 1.35f, ox, oy - k * 0.45f);
                    h.cubicTo(ox + k * 0.8f, oy - k * 1.35f, ox + k * 1.7f, oy - k * 0.1f, ox, oy + k * 0.95f);
                    p.setStyle(Paint.Style.FILL); p.setColor(0xF2E11D48); c.drawPath(h, p);
                    p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(R * 0.035f); p.setColor(0xFF9F1239); c.drawPath(h, p);
                    p.setColor(Color.argb(170, 255, 255, 255)); p.setStrokeWidth(R * 0.035f); p.setStrokeCap(Paint.Cap.ROUND);
                    c.drawLine(ox - k * 0.65f, oy - k * 0.35f, ox - k * 0.35f, oy - k * 0.62f, p);
                }
                p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(R * 0.05f); p.setColor(0xFF9F1239);
                c.drawLine(ex - esp / 2 + k * 0.7f, ey - k * 0.35f, ex + esp / 2 - k * 0.7f, ey - k * 0.35f, p);
                break;
            }
            case "cartola": {   // cartola levemente inclinada
                c.save(); c.rotate(10, ex, topo);
                float b = R * 0.56f, cw = R * 0.36f, hgt = R * 0.72f;
                p.setStyle(Paint.Style.FILL);
                p.setShader(new LinearGradient(ex - cw, 0, ex + cw, 0, 0xFF374151, 0xFF111827, Shader.TileMode.CLAMP));
                r.set(ex - cw, topo - hgt, ex + cw, topo); c.drawRoundRect(r, R * 0.05f, R * 0.05f, p);
                p.setShader(null);
                p.setColor(0xFFDC2626); r.set(ex - cw, topo - R * 0.2f, ex + cw, topo - R * 0.08f); c.drawRect(r, p);
                p.setColor(0xFF1F2937); r.set(ex - b, topo - R * 0.07f, ex + b, topo + R * 0.07f); c.drawRoundRect(r, R * 0.07f, R * 0.07f, p);
                p.setColor(Color.argb(60, 255, 255, 255)); r.set(ex - cw * 0.8f, topo - hgt + R * 0.04f, ex - cw * 0.55f, topo - R * 0.24f); c.drawRect(r, p);
                c.restore();
                break;
            }
            case "bone": {   // boné com aba para o lado
                float b = R * 0.5f;
                p.setStyle(Paint.Style.FILL); p.setColor(0xFF1D4ED8);
                r.set(ex + b * 0.2f, topo - R * 0.08f, ex + b * 1.55f, topo + R * 0.1f); c.drawOval(r, p);
                p.setShader(new LinearGradient(ex, topo - R * 0.55f, ex, topo, 0xFF3B82F6, 0xFF2563EB, Shader.TileMode.CLAMP));
                r.set(ex - b, topo - R * 0.55f, ex + b, topo + R * 0.45f); c.drawArc(r, 180, 180, true, p);
                p.setShader(null);
                p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(R * 0.03f); p.setColor(Color.argb(110, 255, 255, 255));
                c.drawLine(ex, topo - R * 0.54f, ex, topo - R * 0.02f, p);
                p.setStyle(Paint.Style.FILL); p.setColor(0xFF1E40AF); c.drawCircle(ex, topo - R * 0.55f, R * 0.06f, p);
                break;
            }
            case "orelhas": {   // tiara de orelhinhas de gato
                p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(R * 0.07f); p.setStrokeCap(Paint.Cap.ROUND); p.setColor(0xFF1F2937);
                r.set(ex - R * 0.62f, topo - R * 0.2f, ex + R * 0.62f, topo + R * 0.9f); c.drawArc(r, 200, 140, false, p);
                p.setStyle(Paint.Style.FILL);
                for (int s = -1; s <= 1; s += 2) {
                    float x = ex + s * R * 0.4f, y = topo + R * 0.02f;
                    Path o = new Path();
                    o.moveTo(x - R * 0.25f, y + R * 0.04f); o.lineTo(x + s * R * 0.07f, y - R * 0.55f); o.lineTo(x + R * 0.25f, y + R * 0.04f); o.close();
                    p.setColor(0xFF1F2937); c.drawPath(o, p);
                    o = new Path();
                    o.moveTo(x - R * 0.1f, y - R * 0.04f); o.lineTo(x + s * R * 0.045f, y - R * 0.32f); o.lineTo(x + R * 0.1f, y - R * 0.04f); o.close();
                    p.setColor(0xFFF9A8D4); c.drawPath(o, p);
                }
                break;
            }
        }
        c.restore();
        p.setShader(null);
        p.setStrokeCap(capAntes);
    }

    private static final int ESCURO = 0xFF1A1426;

    /** Rosto de pelúcia: olhos de botão (pretinhos e brilhantes, com reflexo), bochechas rosadas e boquinha bordada. */
    private void desenharRosto(Canvas c, float ex, float ey, float R, float esp, float abre, int est, boolean tonta, float sono, float t, float dens) {
        boolean pequeno = R < 13 * dens;
        float ew = R * (est == OUVINDO || est == PRECISA ? 0.24f : 0.215f);
        float eh = R * (est == OUVINDO || est == PRECISA ? 0.30f : est == PENSANDO ? 0.24f : 0.275f);
        p.setStyle(Paint.Style.FILL);
        if (!tonta) for (int s = -1; s <= 1; s += 2) {   // bochechas
            float bx = ex + s * esp * 0.86f, by = ey + R * 0.25f, br = R * (pequeno ? 0.2f : 0.17f);
            p.setColor(Color.BLACK);   // o alfa da tinta multiplica o gradiente
            p.setShader(new RadialGradient(bx, by, br, Color.argb(est == FELIZ ? 158 : 117, 255, 110, 150), Color.argb(0, 255, 110, 150), Shader.TileMode.CLAMP));
            c.drawCircle(bx, by, br, p);
        }
        p.setShader(null);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
        if (tonta) {
            p.setStyle(Paint.Style.STROKE);
            p.setColor(ESCURO);
            p.setStrokeWidth(Math.max(1f, R * 0.05f));
            for (int s = -1; s <= 1; s += 2) {
                float ox = ex + s * esp / 2, rr = ew * 0.75f;
                r.set(ox - rr, ey - rr, ox + rr, ey + rr);
                c.drawArc(r, (t * 720 * s) % 360, 270, false, p);
                r.set(ox - rr * 0.4f, ey - rr * 0.4f, ox + rr * 0.4f, ey + rr * 0.4f);
                c.drawArc(r, (t * 720 * s + 180) % 360, 240, false, p);
            }
        } else if (est == FELIZ || abre < 0.5f || sono > 0.7f) {   // ^ ^ (feliz) ou ‿ ‿ (piscando / dormindo)
            p.setStyle(Paint.Style.STROKE);
            p.setColor(ESCURO);
            p.setStrokeWidth(Math.max(1.1f, R * 0.06f));
            for (int s = -1; s <= 1; s += 2) {
                float ox = ex + s * esp / 2, w = ew * 0.62f;
                boca.reset();
                if (est == FELIZ) { boca.moveTo(ox - w, ey + eh * 0.12f); boca.quadTo(ox, ey - eh * 0.5f, ox + w, ey + eh * 0.12f); }
                else { boca.moveTo(ox - w, ey); boca.quadTo(ox, ey + eh * 0.36f, ox + w, ey); }
                c.drawPath(boca, p);
            }
        } else {
            float ab = Math.max(0.3f, 1 - 0.55f * sono);
            for (int s = -1; s <= 1; s += 2) {
                float ox = ex + s * esp / 2, rx = ew / 2, ry = eh / 2 * ab;
                p.setStyle(Paint.Style.FILL);
                if (!pequeno) {   // sombrinha onde o olho afunda no pelo
                    p.setColor(Color.argb(56, 0, 0, 0));
                    r.set(ox - rx * 1.18f, ey + ry * 0.18f - ry * 1.14f, ox + rx * 1.18f, ey + ry * 0.18f + ry * 1.14f);
                    c.drawOval(r, p);
                }
                p.setColor(Color.BLACK);
                p.setShader(new RadialGradient(ox - rx * 0.3f, ey - ry * 0.35f, Math.max(rx, ry) * 1.1f, new int[]{0xFF3B3352, 0xFF17121F, 0xFF0A0810}, new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
                r.set(ox - rx, ey - ry, ox + rx, ey + ry);
                c.drawOval(r, p);
                p.setShader(null);
                if (!pequeno) {   // luz refletida embaixo (bolinha de vidro)
                    p.setStyle(Paint.Style.STROKE);
                    p.setStrokeWidth(Math.max(0.8f, R * 0.022f));
                    p.setColor(Color.argb(140, Color.red(c2), Color.green(c2), Color.blue(c2)));
                    r.set(ox - rx * 0.78f, ey - ry * 0.8f, ox + rx * 0.78f, ey + ry * 0.8f);
                    c.drawArc(r, 45, 90, false, p);
                    p.setStyle(Paint.Style.FILL);
                }
                p.setColor(Color.argb(245, 255, 255, 255));
                c.save();
                c.rotate(-23, ox - rx * 0.3f, ey - ry * 0.36f);
                r.set(ox - rx * 0.3f - rx * 0.36f, ey - ry * 0.36f - ry * 0.3f, ox - rx * 0.3f + rx * 0.36f, ey - ry * 0.36f + ry * 0.3f);
                c.drawOval(r, p);
                c.restore();
                if (!pequeno) { p.setColor(Color.argb(190, 255, 255, 255)); c.drawCircle(ox + rx * 0.34f, ey + ry * 0.34f, rx * 0.15f, p); }
            }
        }
        if (R >= 11 * dens && !tonta) {   // boquinha bordada
            float my = ey + R * 0.25f, mw = R * 0.075f;
            p.setStyle(Paint.Style.FILL);
            if (est == FALANDO) {
                float m = R * (0.04f + 0.1f * (float) Math.abs(Math.sin(t * 9)));
                p.setColor(0xFF3A1020);
                r.set(ex - mw * 1.1f, my + m * 0.3f - (m * 0.7f + R * 0.02f), ex + mw * 1.1f, my + m * 0.3f + (m * 0.7f + R * 0.02f));
                c.drawOval(r, p);
            } else if (est == FELIZ) {
                p.setColor(0xFF3A1020);
                boca.reset(); boca.moveTo(ex - mw * 1.4f, my - R * 0.01f); boca.quadTo(ex, my + R * 0.16f, ex + mw * 1.4f, my - R * 0.01f); boca.close();
                c.drawPath(boca, p);
                p.setColor(0xFFFF7A9A);
                r.set(ex - mw * 0.7f, my + R * 0.025f, ex + mw * 0.7f, my + R * 0.075f);
                c.drawOval(r, p);
            } else if (est == PRECISA || est == OUVINDO) {
                p.setColor(0xFF3A1020);
                r.set(ex - mw * 0.55f, my + R * 0.02f - R * 0.045f, ex + mw * 0.55f, my + R * 0.02f + R * 0.045f);
                c.drawOval(r, p);
            } else {   // "w" de bichinho
                p.setStyle(Paint.Style.STROKE);
                p.setColor(ESCURO);
                p.setStrokeWidth(Math.max(1f, R * 0.04f));
                boca.reset();
                boca.moveTo(ex - mw * 1.25f, my - R * 0.012f);
                boca.quadTo(ex - mw * 0.62f, my + R * 0.06f, ex, my);
                boca.quadTo(ex + mw * 0.62f, my + R * 0.06f, ex + mw * 1.25f, my - R * 0.012f);
                c.drawPath(boca, p);
            }
        }
        p.setStyle(Paint.Style.FILL);
    }

}

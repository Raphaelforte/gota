package app.gota;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.util.LruCache;
import java.io.InputStream;
import java.util.HashMap;

/**
 * Pelúcia pré-renderizada (scripts/pelucia/pelucia.py), igual à do gota-desenho.js do computador.
 * Cada forma vem num mapa neutro (assets/pelucia/FORMA-TAM.webp): R = sombreamento, G = brilho do pelo,
 * A = cobertura com os pelinhos soltos. Aqui ele é colorido com uma rampa de tons da cor da gota
 * (sombra funda → c2 → c1 → luz) e guardado num cache. Se faltar o arquivo, devolve null e o GotaView
 * continua com o desenho em código.
 */
final class Pelucia {
    static final float CX = 0.5f, CY = 0.53f, RAIO = 0.30f;   // geometria do sprite (frações do lado)

    private static final class Base { int w; int[] px; float baixo = 1f; }
    private static final HashMap<String, Base> bases = new HashMap<>();
    private static final LruCache<String, Bitmap> cores = new LruCache<String, Bitmap>(24 * 1024 * 1024) {
        @Override protected int sizeOf(String k, Bitmap b) { return b.getByteCount(); }
    };

    private Pelucia() {}

    /** Tamanho do sprite para um raio R (px na tela): a escala fica sempre ≥ 0,5 (sem serrilhado no filtro bilinear). */
    static int tamanho(float R) { return R > 70 ? 512 : R > 34 ? 256 : 128; }

    private static synchronized Base base(Context c, String forma, int tam) {
        String k = forma + "-" + tam;
        if (bases.containsKey(k)) return bases.get(k);
        Base b = null;
        try (InputStream in = c.getAssets().open("pelucia/" + k + ".webp")) {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inPremultiplied = false;   // os canais R/G são dados, não cor: sem pré-multiplicar pelo alfa
            o.inScaled = false;
            Bitmap bm = BitmapFactory.decodeStream(in, null, o);
            if (bm != null) {
                b = new Base();
                b.w = bm.getWidth();
                b.px = new int[b.w * b.w];
                bm.getPixels(b.px, 0, b.w, 0, 0, b.w, b.w);
                bm.recycle();
                int fundo = 0;
                for (int y = b.w - 1; y > 0 && fundo == 0; y--)
                    for (int x = (int) (b.w * 0.3f); x < b.w * 0.7f; x++) if ((b.px[y * b.w + x] >>> 24) > 140) { fundo = y; break; }
                if (fundo > 0) b.baixo = ((float) fundo / b.w - CY) / RAIO;
            }
        } catch (Exception ignored) { }
        bases.put(k, b);
        return b;
    }

    /** Onde o corpo termina embaixo (múltiplos de R a partir do centro), para a sombra no chão. */
    static float baixo(Context c, String forma, int tam) { Base b = base(c, forma, tam); return b == null ? 1f : b.baixo; }

    private static float[] rgb(int c) { return new float[]{((c >> 16) & 255) / 255f, ((c >> 8) & 255) / 255f, (c & 255) / 255f}; }

    /** Satura um tom em volta da média (f > 1 = mais vivo). */
    private static float[] sat(float[] p, float f) {
        float m = (p[0] + p[1] + p[2]) / 3f;
        float[] o = new float[3];
        for (int k = 0; k < 3; k++) o[k] = Math.max(0f, Math.min(1f, m + (p[k] - m) * f));
        return o;
    }

    /** Mesma rampa do gota-desenho.js: sombra funda ainda colorida, corpo saturado e pontas claras. */
    private static float[] rampa(int c1, int c2) {
        float[] a = rgb(c1), b = rgb(c2), r = new float[768];
        float[][] p = new float[5][3];
        float[] tt = {0f, 0.30f, 0.58f, 0.85f, 1f};
        float[] p0 = new float[3], p1 = new float[3], p2 = new float[3], p3 = new float[3];
        for (int k = 0; k < 3; k++) {
            float meio = b[k] + (a[k] - b[k]) * 0.5f;
            p0[k] = b[k] * (k == 2 ? 0.50f : k == 1 ? 0.38f : 0.40f);
            p1[k] = (b[k] + (a[k] - b[k]) * 0.10f) * 0.9f;
            p2[k] = b[k] + (a[k] - b[k]) * 0.40f;
            p3[k] = meio + (a[k] - meio) * 0.62f;
            p[4][k] = a[k] * 0.9f + 0.1f;
        }
        p[0] = sat(p0, 1.15f); p[1] = sat(p1, 1.18f); p[2] = sat(p2, 1.12f); p[3] = sat(p3, 1.06f);
        for (int i = 0; i < 256; i++) {
            float t = i / 255f;
            int j = 1;
            while (j < 4 && t > tt[j]) j++;
            float u = Math.max(0f, Math.min(1f, (t - tt[j - 1]) / (tt[j] - tt[j - 1])));
            u = u * u * (3 - 2 * u);
            for (int k = 0; k < 3; k++) r[i * 3 + k] = p[j - 1][k] + (p[j][k] - p[j - 1][k]) * u;
        }
        return r;
    }

    /** Sprite colorido (ARGB, com mipmaps) ou null se a forma não tiver pelúcia pré-renderizada. */
    static Bitmap colorida(Context ctx, String forma, int tam, int c1, int c2) {
        c1 &= 0xF8F8F8; c2 &= 0xF8F8F8;   // tons vizinhos dividem a mesma imagem (as transições não recolorem a cada quadro)
        String k = forma + "-" + tam + "-" + c1 + "-" + c2;
        Bitmap bm = cores.get(k);
        if (bm != null) return bm;
        Base b = base(ctx, forma, tam);
        if (b == null) return null;
        float[] ram = rampa(c1, c2), a = rgb(c1);
        float l0 = a[0] * 0.48f + 0.32f, l1 = a[1] * 0.48f + 0.32f, l2 = a[2] * 0.48f + 0.32f;
        int[] out = new int[b.px.length];
        for (int i = 0; i < out.length; i++) {
            int v = b.px[i], al = v >>> 24;
            if (al == 0) continue;
            int s3 = ((v >> 16) & 255) * 3;
            float br = ((v >> 8) & 255) / 255f;
            int r = Math.min(255, (int) ((ram[s3] + br * l0) * 255));
            int g = Math.min(255, (int) ((ram[s3 + 1] + br * l1) * 255));
            int bl = Math.min(255, (int) ((ram[s3 + 2] + br * l2) * 255));
            out[i] = (al << 24) | (r << 16) | (g << 8) | bl;
        }
        bm = Bitmap.createBitmap(out, b.w, b.w, Bitmap.Config.ARGB_8888);
        bm.setHasMipMap(true);
        cores.put(k, bm);
        return bm;
    }
}

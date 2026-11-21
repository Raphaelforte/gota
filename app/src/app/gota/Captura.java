package app.gota;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.PixelFormat;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.Image;
import android.media.ImageReader;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.util.DisplayMetrics;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.ByteBuffer;

/**
 * Print da tela pela captura padrão do Android: a cada print o próprio Android pergunta "Começar agora?".
 * Não usa acessibilidade (o Play Protect bloqueia apps baixados fora da loja que pedem acessibilidade).
 */
public class Captura extends Activity {
    interface Pronto { void pronto(File png, String erro); }
    private static Pronto pendente;

    /** Pede a captura; o resultado chega no callback (fora da thread principal). */
    static void pedir(Context c, int tela, Pronto cb) {
        pendente = cb;
        // tarefa própria: não traz a tela de configurações da Gota para a frente (o print é do app que está aberto)
        Intent i = new Intent(c, Captura.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_MULTIPLE_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION);
        try { c.startActivity(i, android.app.ActivityOptions.makeBasic().setLaunchDisplayId(tela).toBundle()); }
        catch (Exception e) { entregar(null, "não consegui abrir a captura"); }
    }

    private static synchronized void entregar(File f, String erro) {
        FloatService.modoCaptura(false);
        Pronto cb = pendente; pendente = null;
        if (cb != null) cb.pronto(f, erro);
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        try {
            MediaProjectionManager m = getSystemService(MediaProjectionManager.class);
            // já pede a tela inteira (no Android 14+ o padrão seria "compartilhar um app")
            startActivityForResult(android.os.Build.VERSION.SDK_INT >= 34
                    ? m.createScreenCaptureIntent(android.media.projection.MediaProjectionConfig.createConfigForDefaultDisplay())
                    : m.createScreenCaptureIntent(), 1);
        } catch (Exception e) { entregar(null, "este aparelho não deixa capturar a tela"); finish(); }
    }

    @Override protected void onActivityResult(int req, int res, Intent dados) {
        finish();
        overridePendingTransition(0, 0);
        if (res != RESULT_OK || dados == null) { entregar(null, "cancelado"); return; }
        if (!FloatService.modoCaptura(true)) { entregar(null, "a Gota precisa estar ligada na tela"); return; }
        capturar(getApplicationContext(), res, dados);
    }

    private static void capturar(Context c, int res, Intent dados) {
        HandlerThread t = new HandlerThread("gota-print"); t.start();
        Handler h = new Handler(t.getLooper());
        try {
            MediaProjection mp = c.getSystemService(MediaProjectionManager.class).getMediaProjection(res, dados);
            if (mp == null) { entregar(null, "o Android recusou a captura"); t.quitSafely(); return; }
            mp.registerCallback(new MediaProjection.Callback() {}, h);
            DisplayMetrics dm = new DisplayMetrics();
            c.getSystemService(DisplayManager.class).getDisplay(android.view.Display.DEFAULT_DISPLAY).getRealMetrics(dm);
            int w = dm.widthPixels, hh = dm.heightPixels;
            ImageReader ir = ImageReader.newInstance(w, hh, PixelFormat.RGBA_8888, 2);
            VirtualDisplay vd = mp.createVirtualDisplay("gota-print", w, hh, dm.densityDpi,
                    DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, ir.getSurface(), null, h);
            long inicio = System.currentTimeMillis();
            // espera a janelinha "Começar agora?" sumir antes de pegar o quadro
            Runnable pegar = new Runnable() {
                @Override public void run() {
                    Image im = null;
                    try { im = ir.acquireLatestImage(); } catch (Exception ignored) {}
                    if (im == null) {
                        if (System.currentTimeMillis() - inicio < 6000) { h.postDelayed(this, 200); return; }
                        fim(null, "a tela não respondeu");
                        return;
                    }
                    try {
                        Image.Plane p = im.getPlanes()[0];
                        ByteBuffer buf = p.getBuffer();
                        int px = p.getPixelStride(), linha = p.getRowStride();
                        Bitmap larga = Bitmap.createBitmap(linha / px, hh, Bitmap.Config.ARGB_8888);
                        larga.copyPixelsFromBuffer(buf);
                        Bitmap bmp = Bitmap.createBitmap(larga, 0, 0, w, hh);
                        File f = new File(c.getCacheDir(), "print-" + System.currentTimeMillis() + ".png");
                        try (FileOutputStream o = new FileOutputStream(f)) { bmp.compress(Bitmap.CompressFormat.PNG, 100, o); }
                        fim(f, null);
                    } catch (Exception e) { fim(null, String.valueOf(e.getMessage())); }
                    finally { im.close(); }
                }
                void fim(File f, String erro) {
                    try { vd.release(); } catch (Exception ignored) {}
                    try { mp.stop(); } catch (Exception ignored) {}
                    try { ir.close(); } catch (Exception ignored) {}
                    t.quitSafely();
                    entregar(f, erro);
                }
            };
            h.postDelayed(pegar, 700);
        } catch (Exception e) { entregar(null, String.valueOf(e.getMessage())); t.quitSafely(); }
    }
}

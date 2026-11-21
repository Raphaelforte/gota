package app.gota;

import android.content.Context;
import java.io.File;
import java.io.FileWriter;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Log técnico da instalação (só para o "Enviar relatório"; a pessoa nunca vê isto na tela). */
final class Log {
    static synchronized void escrever(Context c, String s) {
        try {
            File f = new File(c.getFilesDir(), "instalacao.log");
            if (f.length() > 2_000_000) f.delete();
            try (FileWriter w = new FileWriter(f, true)) {
                w.write(new SimpleDateFormat("HH:mm:ss", Locale.ROOT).format(new Date()) + " " + s + "\n");
            }
        } catch (Exception ignored) {}
    }
}

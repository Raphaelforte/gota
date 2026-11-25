package app.gota;

import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;

/**
 * Instala o complemento opcional "Mãos da Gota" pelo instalador oficial do Android (sessão),
 * com a própria Gota como instaladora — não pelo navegador ou gerenciador de arquivos.
 */
public class Complemento extends BroadcastReceiver {
    static final String PACOTE = "app.gota.maos";

    /** Instala a cópia das Mãos que vem dentro do app da Gota. */
    static void instalarEmbutido(Context c) throws Exception {
        File apk = new File(c.getCacheDir(), "maos.apk");
        try (InputStream in = c.getAssets().open("maos.apk")) { Files.copy(in, apk.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING); }
        instalar(c, apk);
    }

    static void instalar(Context c, File apk) throws Exception {
        PackageInstaller pi = c.getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams p = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        p.setAppPackageName(PACOTE);
        int id = pi.createSession(p);
        try (PackageInstaller.Session s = pi.openSession(id)) {
            try (InputStream in = new FileInputStream(apk); OutputStream o = s.openWrite("maos.apk", 0, apk.length())) {
                in.transferTo(o);
                s.fsync(o);
            }
            Intent r = new Intent(c, Complemento.class);
            s.commit(PendingIntent.getBroadcast(c, id, r, PendingIntent.FLAG_MUTABLE | PendingIntent.FLAG_UPDATE_CURRENT).getIntentSender());
        }
        registrar(c, "sessão enviada");
    }

    @Override public void onReceive(Context c, Intent i) {
        int st = i.getIntExtra(PackageInstaller.EXTRA_STATUS, -99);
        String msg = i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);
        registrar(c, "status " + st + " " + msg);
        if (st == PackageInstaller.STATUS_SUCCESS) {
            android.widget.Toast.makeText(c, "Mãos da Gota instaladas! Volte à Gota para ligar.", android.widget.Toast.LENGTH_LONG).show();
            if (Cerebro.prefs(c).getBoolean("maos_volta_email", false)) {   // instalou pela tela de E-mail: volta para ela
                Cerebro.prefs(c).edit().remove("maos_volta_email").apply();
                c.startActivity(new Intent(c, EmailActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP));
            } else
                c.startActivity(new Intent(c, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP).putExtra("maos", true));
        }
        if (st == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            Intent conf = i.getParcelableExtra(Intent.EXTRA_INTENT, Intent.class);
            if (conf != null) c.startActivity(conf.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        }
    }

    static void registrar(Context c, String s) {
        Log.escrever(c, "complemento: " + s);
        try { Files.write(new File(c.getCacheDir(), "complemento.txt").toPath(), (s + "\n").getBytes(), java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND); } catch (Exception ignored) {}
    }
}

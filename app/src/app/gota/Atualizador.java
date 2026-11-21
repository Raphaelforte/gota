package app.gota;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.X509EncodedKeySpec;
import org.json.JSONObject;

/**
 * Atualizações:
 *  - cérebro (servidor.py e companhia): automático, sem a pessoa fazer nada;
 *  - app (APK): baixa e o Android pergunta "Atualizar?" (um toque).
 * Tudo vem de um manifesto no GitHub ASSINADO com a chave do projeto; sem assinatura válida, nada é instalado.
 */
final class Atualizador {
    /** Manifesto oficial (definido na publicação). Pode ser trocado em prefs "url_atualizacao" (canal beta/testes). */
    static final String MANIFESTO_PADRAO = "https://github.com/Raphaelforte/gota/releases/latest/download/manifesto.json";
    private static final String CHAVE_PUBLICA = "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAE/W0RerbCep/kIKP8keLK6W/RUZEgwbjWTYWG0mSfpMX0oqZj3fq/itnfFYP6nGkpWtwpDqOH9r7WTxafgnRx1A==";

    static String manifesto(Context c) { return Cerebro.prefs(c).getString("url_atualizacao", MANIFESTO_PADRAO); }

    // ---------- cérebro embutido no APK (assets/cerebro) ----------

    static int versaoInstalada(Context c) {
        try { return Integer.parseInt(new String(java.nio.file.Files.readAllBytes(new File(Linux.pastaCerebro(c), "VERSAO").toPath())).trim()); }
        catch (Exception e) { return 0; }
    }

    static int versaoEmbutida(Context c) {
        try (InputStream in = c.getAssets().open("cerebro/VERSAO")) { return Integer.parseInt(new String(in.readAllBytes()).trim()); }
        catch (Exception e) { return 0; }
    }

    /** Copia o cérebro que veio dentro do APK, se ele for mais novo que o instalado (ex.: depois de atualizar o app). */
    static synchronized void instalarCerebroEmbutido(Context c) throws Exception {
        if (versaoEmbutida(c) <= versaoInstalada(c)) return;
        File dest = Linux.pastaCerebro(c);
        dest.mkdirs();
        for (String nome : c.getAssets().list("cerebro")) {
            try (InputStream in = c.getAssets().open("cerebro/" + nome); OutputStream o = new FileOutputStream(new File(dest, nome + ".novo"))) {
                in.transferTo(o);
            }
        }
        for (String nome : c.getAssets().list("cerebro"))
            if (!new File(dest, nome + ".novo").renameTo(new File(dest, nome))) throw new Exception("não consegui gravar " + nome);
        Log.escrever(c, "cérebro embutido instalado: v" + versaoEmbutida(c));
    }

    // ---------- atualização pela internet ----------

    /** Confere o manifesto (fora da thread principal). */
    static void verificar(Context c) {
        String url = manifesto(c);
        if (url.isEmpty() || !Linux.pronto(c)) return;
        try {
            byte[] man = baixar(url, 1 << 20);
            byte[] sig = android.util.Base64.decode(baixar(url + ".sig", 4096), android.util.Base64.DEFAULT);
            if (!assinaturaOk(man, sig)) { Log.escrever(c, "atualização recusada: assinatura inválida"); return; }
            JSONObject m = new JSONObject(new String(man, "UTF-8"));
            JSONObject cer = m.optJSONObject("cerebro");
            if (cer != null && cer.optInt("versao") > versaoInstalada(c)) atualizarCerebro(c, cer);
            JSONObject app = m.optJSONObject("app");
            long minha = c.getPackageManager().getPackageInfo(c.getPackageName(), 0).getLongVersionCode();
            if (app != null && app.optLong("versao") > minha) atualizarApp(c, app);
            Log.escrever(c, "atualização conferida: cérebro v" + (cer == null ? "?" : cer.optInt("versao")) + ", app v" + (app == null ? "?" : app.optLong("versao")));
        } catch (Exception e) {
            Log.escrever(c, "verificação de atualização falhou: " + e);
        }
    }

    static boolean assinaturaOk(byte[] dados, byte[] sig) {
        try {
            PublicKey k = KeyFactory.getInstance("EC").generatePublic(new X509EncodedKeySpec(android.util.Base64.decode(CHAVE_PUBLICA, 0)));
            Signature s = Signature.getInstance("SHA256withECDSA");
            s.initVerify(k);
            s.update(dados);
            return s.verify(sig);
        } catch (Exception e) {
            return false;
        }
    }

    private static void atualizarCerebro(Context c, JSONObject cer) throws Exception {
        File tgz = new File(c.getCacheDir(), "cerebro.tar.gz");
        baixarPara(cer.getString("url"), tgz, cer.getString("sha256"));
        File dest = Linux.pastaCerebro(c), novo = new File(dest.getParentFile(), "gota.novo");
        Instalador.deletar(novo);
        novo.mkdirs();
        Tar.extrair(tgz, novo);
        tgz.delete();
        // só os arquivos do programa; dados da pessoa (gotas, contas, memória…) ficam onde estão
        for (File f : novo.listFiles()) {
            if (f.isDirectory()) continue;
            if (!f.renameTo(new File(dest, f.getName()))) throw new Exception("não consegui gravar " + f.getName());
        }
        Instalador.deletar(novo);
        Log.escrever(c, "cérebro atualizado pela internet: v" + cer.optInt("versao"));
        Linux.desligarCerebro(c);
        Linux.ligarCerebro(c);
        avisar(c, 51, "A Gota aprendeu coisas novas ✨", cer.optString("novidades", "Atualizei sozinha para a versão mais nova."), null);
    }

    private static void atualizarApp(Context c, JSONObject app) throws Exception {
        File apk = new File(c.getCacheDir(), "gota-nova.apk");
        baixarPara(app.getString("url"), apk, app.getString("sha256"));
        PackageInstaller pi = c.getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams p = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        p.setAppPackageName(c.getPackageName());
        int id = pi.createSession(p);
        try (PackageInstaller.Session s = pi.openSession(id)) {
            try (InputStream in = new FileInputStream(apk); OutputStream o = s.openWrite("gota.apk", 0, apk.length())) {
                in.transferTo(o);
                s.fsync(o);
            }
            Intent r = new Intent(c, AtualizacaoReceiver.class);
            s.commit(PendingIntent.getBroadcast(c, id, r, PendingIntent.FLAG_MUTABLE | PendingIntent.FLAG_UPDATE_CURRENT).getIntentSender());
        }
        apk.delete();
        Log.escrever(c, "nova versão do app baixada: " + app.optLong("versao"));
    }

    static void avisar(Context c, int id, String titulo, String texto, PendingIntent acao) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel("novidades", "Novidades da Gota", NotificationManager.IMPORTANCE_DEFAULT));
        Notification.Builder b = new Notification.Builder(c, "novidades").setSmallIcon(android.R.drawable.star_on)
                .setContentTitle(titulo).setContentText(texto).setStyle(new Notification.BigTextStyle().bigText(texto)).setAutoCancel(true);
        if (acao != null) b.setContentIntent(acao);
        nm.notify(id, b.build());
    }

    private static byte[] baixar(String u, int max) throws Exception {
        HttpURLConnection h = (HttpURLConnection) new URL(u).openConnection();
        h.setConnectTimeout(15000);
        h.setReadTimeout(30000);
        if (h.getResponseCode() != 200) throw new Exception("HTTP " + h.getResponseCode());
        try (InputStream in = h.getInputStream()) {
            byte[] b = in.readNBytes(max + 1);
            if (b.length > max) throw new Exception("arquivo grande demais");
            return b;
        }
    }

    private static void baixarPara(String u, File f, String sha256) throws Exception {
        HttpURLConnection h = (HttpURLConnection) new URL(u).openConnection();
        h.setConnectTimeout(15000);
        h.setReadTimeout(60000);
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        try (InputStream in = h.getInputStream(); OutputStream o = new FileOutputStream(f)) {
            byte[] b = new byte[65536]; int n;
            while ((n = in.read(b)) > 0) { o.write(b, 0, n); md.update(b, 0, n); }
        }
        StringBuilder hex = new StringBuilder();
        for (byte x : md.digest()) hex.append(String.format("%02x", x));
        if (!hex.toString().equalsIgnoreCase(sha256)) { f.delete(); throw new Exception("arquivo não confere com o manifesto"); }
    }
}

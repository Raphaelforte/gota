package app.gota;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.net.Uri;
import android.os.Bundle;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * E-mail pelo app do celular (sem senha): as Mãos da Gota repassam as notificações dos apps de e-mail (PonteGota "email"),
 * guardamos numa fila pequena e mandamos ao cérebro, que mantém o histórico local (email-recebidos.json).
 * Se o cérebro estiver desligado, a fila espera a próxima conversa (não acordamos o Linux por causa de um e-mail).
 */
final class EmailApp {
    /** Apps de e-mail conhecidos (as Mãos também têm esta lista); somam-se os que abrem "mailto:" neste aparelho. */
    static final String[] CONHECIDOS = {"com.google.android.gm", "com.google.android.gm.lite", "com.microsoft.office.outlook",
            "com.samsung.android.email.provider", "com.yahoo.mobile.client.android.mail", "ch.protonmail.android",
            "me.proton.android.mail", "com.android.email", "com.google.android.email", "com.fsck.k9", "net.thunderbird.android",
            "me.bluemail.mail", "com.easilydo.mail", "com.readdle.spark", "com.zoho.mail", "de.tutao.tutanota"};
    private static final int MAX_FILA = 200;
    private static final ExecutorService envio = Executors.newSingleThreadExecutor();

    static boolean ligado(Context c) { return Cerebro.prefs(c).getBoolean("email_app", true); }

    /** pacote → nome dos apps de e-mail instalados (os que tratam mailto: e os conhecidos). */
    static Map<String, String> instalados(Context c) {
        PackageManager pm = c.getPackageManager();
        LinkedHashMap<String, String> m = new LinkedHashMap<>();
        try {
            for (ResolveInfo r : pm.queryIntentActivities(new Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:")), 0)) {
                String p = r.activityInfo.packageName;
                if (!p.startsWith("app.gota")) m.put(p, String.valueOf(r.loadLabel(pm)).trim());
            }
        } catch (Exception ignored) {}
        for (String p : CONHECIDOS) {
            if (m.containsKey(p)) continue;
            try { m.put(p, String.valueOf(pm.getApplicationLabel(pm.getApplicationInfo(p, 0))).trim()); } catch (Exception ignored) {}
        }
        return m;
    }

    /** O app padrão de e-mail (quem abre "mailto:" sem perguntar), ou null. */
    static String padrao(Context c) {
        try {
            ResolveInfo r = c.getPackageManager().resolveActivity(new Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:")), PackageManager.MATCH_DEFAULT_ONLY);
            if (r == null || r.activityInfo == null || "android".equals(r.activityInfo.packageName)) return null;
            return r.activityInfo.packageName;
        } catch (Exception e) { return null; }
    }

    static ArrayList<String> pacotes(Context c) { return new ArrayList<>(instalados(c).keySet()); }

    private static File fila(Context c) { return new File(c.getFilesDir(), "email-fila.json"); }

    private static synchronized JSONArray lerFila(Context c) {
        try { return new JSONArray(new String(Files.readAllBytes(fila(c).toPath()), StandardCharsets.UTF_8)); }
        catch (Exception e) { return new JSONArray(); }
    }

    private static synchronized void gravarFila(Context c, JSONArray a) {
        try {
            File f = fila(c), n = new File(f.getPath() + ".novo");
            Files.write(n.toPath(), a.toString().getBytes(StandardCharsets.UTF_8));
            if (!n.renameTo(f)) f.delete();
        } catch (Exception ignored) {}
    }

    /** Chamado pela PonteGota (thread do binder): guarda na fila e tenta mandar ao cérebro em segundo plano. */
    static void receber(Context c, Bundle x) {
        if (!ligado(c)) return;
        try {
            String pac = x.getString("pacote", "");
            if (!pac.matches("[A-Za-z0-9_.]{3,120}")) return;
            String nome = pac;
            try { PackageManager pm = c.getPackageManager(); nome = String.valueOf(pm.getApplicationLabel(pm.getApplicationInfo(pac, 0))); }
            catch (Exception ignored) {}
            JSONObject o = new JSONObject().put("pacote", pac).put("app", nome)
                    .put("titulo", x.getString("titulo", "")).put("texto", x.getString("texto", ""))
                    .put("grande", x.getString("grande", "")).put("sub", x.getString("sub", ""))
                    .put("quando", x.getLong("quando", System.currentTimeMillis()));
            JSONArray ls = new JSONArray();
            for (String l : x.getString("linhas", "").split("\n")) if (!l.trim().isEmpty()) ls.put(l);
            o.put("linhas", ls);
            synchronized (EmailApp.class) {
                JSONArray a = lerFila(c);
                a.put(o);
                while (a.length() > MAX_FILA) a.remove(0);
                gravarFila(c, a);
            }
        } catch (Exception ignored) {}
        envio.submit(() -> enviar(c, false));
    }

    /**
     * Manda a fila ao cérebro. acordar=false: só se ele já estiver de pé (não liga o Linux por causa de um e-mail);
     * acordar=true: usado antes de uma conversa (o cérebro já vai ser ligado mesmo).
     */
    static void enviar(Context c, boolean acordar) {
        JSONArray a;
        synchronized (EmailApp.class) { a = lerFila(c); }
        if (a.length() == 0 || !Linux.pronto(c)) return;
        try {
            JSONObject q = new JSONObject().put("itens", a);
            JSONObject r = acordar ? Cerebro.chamar(c, "/email/notificacao", q, 20000, null)
                                   : Api.post("/email/notificacao", q, Cerebro.token(c), 20000);
            if (!r.optBoolean("ok")) return;
            synchronized (EmailApp.class) {   // tira só o que foi mandado (pode ter chegado mais no meio)
                JSONArray agora = lerFila(c), resto = new JSONArray();
                for (int i = a.length(); i < agora.length(); i++) resto.put(agora.get(i));
                gravarFila(c, resto);
            }
        } catch (Exception ignored) {}   // cérebro desligado: fica para a próxima
    }

    static void apagarFila(Context c) { synchronized (EmailApp.class) { fila(c).delete(); } }
}

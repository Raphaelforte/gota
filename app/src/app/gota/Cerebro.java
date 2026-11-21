package app.gota;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.JSONObject;

/** Fala com o cérebro (o servidor que roda no Linux do próprio app): liga-o se estiver desligado e cuida da senha. */
final class Cerebro {
    interface Status { void mostrar(String s); }

    static SharedPreferences prefs(Context c) { return c.getSharedPreferences("robo", Context.MODE_PRIVATE); }

    static synchronized String token(Context c) {
        String t = prefs(c).getString("token", null);
        if (t == null || !new java.io.File(Linux.pastaCerebro(c), "token").exists()) t = parear(c);
        return t;
    }

    /** Cria uma senha nova e grava direto na pasta do cérebro (só este app enxerga essa pasta). */
    static synchronized String parear(Context c) {
        byte[] b = new byte[32];
        new java.security.SecureRandom().nextBytes(b);
        String t = android.util.Base64.encodeToString(b, android.util.Base64.URL_SAFE | android.util.Base64.NO_WRAP | android.util.Base64.NO_PADDING);
        try {
            java.io.File f = new java.io.File(Linux.pastaCerebro(c), "token");
            f.getParentFile().mkdirs();
            Linux.escrever(f, t);
            f.setReadable(false, false); f.setReadable(true, true);
        } catch (Exception ignored) {}
        prefs(c).edit().putString("token", t).commit();
        return t;
    }

    static void acordar(Context c) { Linux.ligarCerebro(c); }

    /** Chama o cérebro (fora da thread principal), ligando-o ou pareando quando preciso. */
    static JSONObject chamar(Context c, String caminho, JSONObject corpo, int timeoutMs, Status st) throws Exception {
        if (!Linux.pronto(c)) throw new Exception("A Gota ainda está terminando de se instalar.");
        boolean acordou = false, pareou = false;
        for (int i = 0; i < 45; i++) {
            try {
                return Api.post(caminho, corpo, token(c), timeoutMs);
            } catch (java.net.ConnectException e) {
                if (!acordou) { acordou = true; if (st != null) st.mostrar("acordando…"); }
                acordar(c);
                Thread.sleep(1000);
            } catch (Api.NaoAutorizado e) {
                if (!pareou) { pareou = true; parear(c); }
                Thread.sleep(1000);
            }
        }
        throw new Exception("Não consegui acordar a Gota. Feche e abra o app de novo.");
    }
}

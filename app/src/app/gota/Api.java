package app.gota;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import org.json.JSONObject;

/** Conversa com o "cérebro" que roda no Linux do aparelho (127.0.0.1, porta própria). */
final class Api {
    static final String BASE = "http://127.0.0.1:" + Linux.PORTA;

    /** O cérebro não reconheceu a senha deste app: é preciso parear de novo. */
    static final class NaoAutorizado extends Exception {}

    static JSONObject post(String caminho, JSONObject corpo, String token, int timeoutMs) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(BASE + caminho).openConnection();
        c.setRequestMethod("POST");
        c.setConnectTimeout(4000);
        c.setReadTimeout(timeoutMs);
        c.setDoOutput(true);
        c.setRequestProperty("Content-Type", "application/json; charset=utf-8");
        c.setRequestProperty("Authorization", "Bearer " + token);
        try (OutputStream o = c.getOutputStream()) {
            o.write(corpo.toString().getBytes(StandardCharsets.UTF_8));
        }
        int code = c.getResponseCode();
        if (code == 401) throw new NaoAutorizado();
        InputStream in = code < 400 ? c.getInputStream() : c.getErrorStream();
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int n;
        while (in != null && (n = in.read(buf)) > 0) b.write(buf, 0, n);
        JSONObject r = new JSONObject(b.toString("UTF-8"));
        if (code >= 400) throw new Exception(r.optString("erro", "Erro " + code));
        return r;
    }
}

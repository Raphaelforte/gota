package app.gota;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.provider.AlarmClock;
import android.provider.CalendarContract;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.json.JSONObject;

/**
 * Ações que a IA prepara numa linha [[gota:{...}]] no fim da resposta. Viram botões no chat;
 * nada é enviado sozinho: o toque da pessoa abre o app certo já preenchido (e lá ela confirma).
 */
final class Acoes {
    private static final Pattern MARCA = Pattern.compile("\\[\\[gota:(\\{.*?\\})\\]\\]", Pattern.DOTALL);

    static List<JSONObject> extrair(String s) {
        List<JSONObject> l = new ArrayList<>();
        if (s == null) return l;
        Matcher m = MARCA.matcher(s);
        while (m.find()) {
            try { JSONObject o = new JSONObject(m.group(1)); if (rotulo(o) != null) l.add(o); } catch (Exception ignored) {}
        }
        return l;
    }

    /** O texto sem as linhas de ação (para mostrar, copiar e falar). */
    static String semAcoes(String s) {
        return s == null ? "" : MARCA.matcher(s).replaceAll("").replaceAll("\\n{3,}", "\n\n").trim();
    }

    static String rotulo(JSONObject a) {
        switch (a.optString("acao")) {
            case "whatsapp": return "💬 Enviar no WhatsApp";
            case "sms": return "💬 Enviar SMS";
            case "email": return "✉️ Escrever e-mail";
            case "ligar": return "📞 Ligar";
            case "agenda": return "📅 Pôr na agenda";
            case "alarme": return "⏰ Criar alarme";
            case "timer": return "⏱️ Iniciar timer";
            case "mapa": return a.optBoolean("navegar") ? "🧭 Ir até lá" : "🗺️ Ver no mapa";
            case "link": return "🔗 Abrir";
            case "compartilhar": return "📤 Compartilhar";
            case "copiar": return "📋 Copiar";
            case "app": return a.optString("pacote").isEmpty() ? null : "📱 Abrir " + (a.optString("nome").isEmpty() ? "app" : a.optString("nome"));
            case "lembrete": return a.optString("tarefa").isEmpty() ? "⏰ Criar lembrete" : "🔁 Criar rotina";
            case "arquivo": return a.optString("caminho").isEmpty() ? null : "📄 Abrir " + curto(new java.io.File(a.optString("caminho")).getName(), 32);
            default: return null;
        }
    }

    /** Linha pequena embaixo do botão: para quem, quando, onde. */
    static String detalhe(JSONObject a) {
        switch (a.optString("acao")) {
            case "whatsapp": case "sms": {
                String n = a.optString("numero");
                String t = a.optString("texto");
                return (n.isEmpty() ? "" : "Para " + n + ": ") + "\"" + curto(t, 60) + "\"";
            }
            case "email": return (a.optString("para").isEmpty() ? "" : "Para " + a.optString("para") + " · ") + curto(a.optString("assunto"), 50);
            case "ligar": return a.optString("numero");
            case "agenda": return curto(a.optString("titulo"), 40) + " · " + quando(a.optString("inicio"));
            case "alarme": return String.format(Locale.ROOT, "%02d:%02d", a.optInt("hora"), a.optInt("minuto")) + (a.optString("rotulo").isEmpty() ? "" : " · " + a.optString("rotulo"));
            case "timer": { int s = a.optInt("segundos"); return (s >= 60 ? (s / 60) + " min" : "") + (s % 60 > 0 ? " " + (s % 60) + " s" : ""); }
            case "mapa": return curto(a.optString("destino"), 60);
            case "link": return curto(a.optString("url"), 60);
            case "app": return a.optString("link").isEmpty() ? "" : "Já no lugar certo";
            case "lembrete": return quando(a.optString("quando")) + repetir(a.optString("repetir")) + " · " + curto(a.optString("texto"), 40);
            case "arquivo": return "Abrir ou compartilhar";
            default: return curto(a.optString("texto"), 60);
        }
    }

    static Intent intent(Context c, JSONObject a) throws Exception {
        String t = a.optString("texto");
        switch (a.optString("acao")) {
            case "whatsapp": {
                String n = a.optString("numero").replaceAll("\\D", "");
                if (!n.isEmpty()) return new Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/" + n + "?text=" + Uri.encode(t)));
                Intent i = new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, t);
                if (instalado(c, "com.whatsapp")) return i.setPackage("com.whatsapp");
                if (instalado(c, "com.whatsapp.w4b")) return i.setPackage("com.whatsapp.w4b");
                return Intent.createChooser(i, "Enviar com…");
            }
            case "sms":
                return new Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:" + a.optString("numero").replaceAll("[^\\d+]", ""))).putExtra("sms_body", t);
            case "email": {
                Intent i = new Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:"));
                if (!a.optString("para").isEmpty()) i.putExtra(Intent.EXTRA_EMAIL, a.optString("para").split("[,; ]+"));
                return i.putExtra(Intent.EXTRA_SUBJECT, a.optString("assunto")).putExtra(Intent.EXTRA_TEXT, t);
            }
            case "ligar":
                return new Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + a.optString("numero").replaceAll("[^\\d+*#]", "")));
            case "agenda": {
                long ini = data(a.optString("inicio"));
                long fim = a.optString("fim").isEmpty() ? ini + 3600_000L : data(a.optString("fim"));
                return new Intent(Intent.ACTION_INSERT, CalendarContract.Events.CONTENT_URI)
                        .putExtra(CalendarContract.Events.TITLE, a.optString("titulo"))
                        .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, ini)
                        .putExtra(CalendarContract.EXTRA_EVENT_END_TIME, fim)
                        .putExtra(CalendarContract.Events.EVENT_LOCATION, a.optString("local"))
                        .putExtra(CalendarContract.Events.DESCRIPTION, a.optString("descricao"));
            }
            case "alarme":
                return new Intent(AlarmClock.ACTION_SET_ALARM).putExtra(AlarmClock.EXTRA_HOUR, a.optInt("hora"))
                        .putExtra(AlarmClock.EXTRA_MINUTES, a.optInt("minuto")).putExtra(AlarmClock.EXTRA_MESSAGE, a.optString("rotulo"));
            case "timer":
                return new Intent(AlarmClock.ACTION_SET_TIMER).putExtra(AlarmClock.EXTRA_LENGTH, a.optInt("segundos"))
                        .putExtra(AlarmClock.EXTRA_MESSAGE, a.optString("rotulo")).putExtra(AlarmClock.EXTRA_SKIP_UI, false);
            case "mapa": {
                String d = Uri.encode(a.optString("destino"));
                return new Intent(Intent.ACTION_VIEW, Uri.parse(a.optBoolean("navegar") ? "google.navigation:q=" + d : "geo:0,0?q=" + d));
            }
            case "link": {
                String u = a.optString("url");
                if (!u.matches("(?i)^https?://.*")) u = "https://" + u;
                return new Intent(Intent.ACTION_VIEW, Uri.parse(u));
            }
            case "app":
                return Apps.abrir(c, a);
            case "compartilhar":
                return Intent.createChooser(new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, t), "Compartilhar");
            default: throw new Exception("ação desconhecida");
        }
    }

    private static boolean instalado(Context c, String p) {
        try { c.getPackageManager().getPackageInfo(p, 0); return true; } catch (Exception e) { return false; }
    }

    private static long data(String s) throws Exception {
        return new SimpleDateFormat("yyyy-MM-dd'T'HH:mm", Locale.ROOT).parse(s.length() > 16 ? s.substring(0, 16) : s).getTime();
    }

    private static String quando(String s) {
        try { return new SimpleDateFormat("dd/MM 'às' HH:mm", new Locale("pt", "BR")).format(data(s)); } catch (Exception e) { return s; }
    }

    private static String repetir(String r) {
        switch (r) {
            case "diario": return " · todo dia";
            case "dias_uteis": return " · dias úteis";
            case "semanal": return " · toda semana";
            case "mensal": return " · todo mês";
            default: return "";
        }
    }

    /** Caminho do Linux (/sdcard/...) para o caminho real do Android. Só arquivos do armazenamento compartilhado. */
    static java.io.File arquivo(JSONObject a) throws Exception {
        String c = a.optString("caminho").trim();
        if (c.startsWith("/sdcard/")) c = "/storage/emulated/0/" + c.substring(8);
        java.io.File f = new java.io.File(c).getCanonicalFile();
        if (!f.getPath().startsWith("/storage/emulated/0/")) throw new Exception("só consigo abrir arquivos da memória do aparelho");
        if (!f.isFile()) throw new Exception("o arquivo não existe mais");
        return f;
    }

    static String tipo(java.io.File f) {
        String ext = android.webkit.MimeTypeMap.getFileExtensionFromUrl(Uri.fromFile(f).toString()).toLowerCase(Locale.ROOT);
        String t = android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext);
        return t == null ? "*/*" : t;
    }

    private static String curto(String s, int n) { return s == null ? "" : s.length() > n ? s.substring(0, n - 1) + "…" : s; }
}

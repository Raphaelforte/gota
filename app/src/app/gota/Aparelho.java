package app.gota;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.provider.CalendarContract;
import android.provider.ContactsContract;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.json.JSONObject;

/**
 * Agenda e contatos do próprio aparelho (inclui a agenda do Google sincronizada), lidos pelo Android, sem login extra.
 * Só leitura: criar compromisso continua sendo o botão "Pôr na agenda" (a pessoa confirma).
 */
final class Aparelho {
    static boolean pode(Context c, String perm) { return c.checkSelfPermission(perm) == PackageManager.PERMISSION_GRANTED; }

    static JSONObject executar(Context c, JSONObject cmd) throws Exception {
        String acao = cmd.optString("acao");
        JSONObject r = new JSONObject();
        if (acao.equals("agenda")) {
            if (!pode(c, Manifest.permission.READ_CALENDAR))
                return r.put("erro", "A Gota não tem permissão para ver a agenda. A pessoa pode liberar no app da Gota, em Recursos extras › Agenda e contatos.");
            return r.put("ok", agenda(c, Math.max(1, Math.min(60, cmd.optInt("dias", 7)))));
        }
        if (acao.equals("contatos")) {
            if (!pode(c, Manifest.permission.READ_CONTACTS))
                return r.put("erro", "A Gota não tem permissão para ver os contatos. A pessoa pode liberar no app da Gota, em Recursos extras › Agenda e contatos.");
            return r.put("ok", contatos(c, cmd.optString("texto")));
        }
        return r.put("erro", "comando desconhecido");
    }

    static String agenda(Context c, int dias) {
        long ini = System.currentTimeMillis() - 3600_000L, fim = ini + dias * 86400_000L;
        Uri.Builder u = CalendarContract.Instances.CONTENT_URI.buildUpon();
        android.content.ContentUris.appendId(u, ini);
        android.content.ContentUris.appendId(u, fim);
        String[] col = {CalendarContract.Instances.TITLE, CalendarContract.Instances.BEGIN, CalendarContract.Instances.END,
                CalendarContract.Instances.ALL_DAY, CalendarContract.Instances.EVENT_LOCATION};
        SimpleDateFormat dia = new SimpleDateFormat("EEE dd/MM", new Locale("pt", "BR")), hora = new SimpleDateFormat("HH:mm", Locale.ROOT);
        StringBuilder sb = new StringBuilder();
        int n = 0;
        try (Cursor k = c.getContentResolver().query(u.build(), col, null, null, CalendarContract.Instances.BEGIN + " ASC")) {
            while (k != null && k.moveToNext() && n < 80) {
                Date b = new Date(k.getLong(1));
                sb.append("- ").append(dia.format(b)).append(k.getInt(3) == 1 ? " (dia todo)" : " " + hora.format(b) + "–" + hora.format(new Date(k.getLong(2))))
                  .append(": ").append(k.getString(0) == null ? "(sem título)" : k.getString(0));
                if (k.getString(4) != null && !k.getString(4).isEmpty()) sb.append(" · ").append(k.getString(4));
                sb.append('\n');
                n++;
            }
        }
        return n == 0 ? "Nenhum compromisso nos próximos " + dias + " dias." : sb.toString().trim();
    }

    /** Compromissos que começam nos próximos N minutos: {chave, título, "em X min", local}. */
    static List<String[]> proximos(Context c, int minutos) {
        List<String[]> l = new ArrayList<>();
        long ag = System.currentTimeMillis();
        Uri.Builder u = CalendarContract.Instances.CONTENT_URI.buildUpon();
        android.content.ContentUris.appendId(u, ag);
        android.content.ContentUris.appendId(u, ag + minutos * 60_000L);
        try (Cursor k = c.getContentResolver().query(u.build(), new String[]{CalendarContract.Instances.EVENT_ID,
                CalendarContract.Instances.TITLE, CalendarContract.Instances.BEGIN, CalendarContract.Instances.ALL_DAY,
                CalendarContract.Instances.EVENT_LOCATION}, null, null, CalendarContract.Instances.BEGIN + " ASC")) {
            while (k != null && k.moveToNext()) {
                long b = k.getLong(2);
                if (k.getInt(3) == 1 || b < ag) continue;
                long min = Math.max(1, Math.round((b - ag) / 60_000.0));
                l.add(new String[]{k.getLong(0) + "@" + b, k.getString(1) == null ? "Compromisso" : k.getString(1),
                        "em " + min + " min", k.getString(4) == null ? "" : k.getString(4)});
            }
        } catch (Exception ignored) {}
        return l;
    }

    static String contatos(Context c, String busca) {
        busca = busca == null ? "" : busca.trim();
        if (busca.length() < 2) return "Diga um nome com pelo menos 2 letras.";
        Map<String, List<String>> m = new LinkedHashMap<>();
        String sel = ContactsContract.Data.DISPLAY_NAME + " LIKE ? AND " + ContactsContract.Data.MIMETYPE + " IN (?,?)";
        String[] args = {"%" + busca + "%", ContactsContract.CommonDataKinds.Phone.CONTENT_ITEM_TYPE, ContactsContract.CommonDataKinds.Email.CONTENT_ITEM_TYPE};
        try (Cursor k = c.getContentResolver().query(ContactsContract.Data.CONTENT_URI,
                new String[]{ContactsContract.Data.DISPLAY_NAME, ContactsContract.Data.MIMETYPE, ContactsContract.Data.DATA1},
                sel, args, ContactsContract.Data.DISPLAY_NAME + " ASC")) {
            while (k != null && k.moveToNext() && m.size() < 15) {
                String nome = k.getString(0), v = k.getString(2);
                if (nome == null || v == null) continue;
                boolean tel = ContactsContract.CommonDataKinds.Phone.CONTENT_ITEM_TYPE.equals(k.getString(1));
                String item = tel ? "tel " + v.replaceAll("[^\\d+]", "") : "e-mail " + v;
                List<String> l = m.computeIfAbsent(nome, x -> new ArrayList<>());
                if (!l.contains(item)) l.add(item);
            }
        }
        if (m.isEmpty()) return "Nenhum contato com \"" + busca + "\".";
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, List<String>> e : m.entrySet()) sb.append("- ").append(e.getKey()).append(": ").append(String.join(", ", e.getValue())).append('\n');
        return sb.toString().trim() + "\n(Telefones sem DDI: para WhatsApp use 55 + DDD + número.)";
    }
}

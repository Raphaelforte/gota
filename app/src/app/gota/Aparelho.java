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
 * Agenda e contatos do próprio aparelho (inclui a agenda do Google sincronizada), pelo Android, sem login extra.
 * Ler é livre. Criar, alterar e apagar compromisso (agenda_criar/alterar/apagar) só chegam aqui depois que a pessoa
 * tocou no botão de confirmação no chat: o cérebro guarda o pedido e só o envia ao receber o toque.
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
        if (acao.startsWith("agenda_") || acao.equals("agendas")) {
            if (!pode(c, Manifest.permission.READ_CALENDAR))
                return r.put("erro", "A Gota não tem permissão para ver a agenda. A pessoa pode liberar no app da Gota, em Recursos extras › Agenda e contatos.");
            if (acao.equals("agendas")) return r.put("ok", agendas(c));
            if (acao.equals("agenda_ver")) return r.put("ok", ver(c, cmd.optLong("id")));
            if (!pode(c, Manifest.permission.WRITE_CALENDAR))
                return r.put("erro", "A Gota pode ler, mas ainda não tem permissão para mexer na agenda. A pessoa libera no app da Gota, em Recursos extras › Agenda e contatos.");
            if (acao.equals("agenda_criar")) return r.put("ok", criar(c, cmd));
            if (acao.equals("agenda_alterar")) return r.put("ok", alterar(c, cmd));
            if (acao.equals("agenda_apagar")) return r.put("ok", apagar(c, cmd.optLong("id")));
            return r.put("erro", "comando desconhecido");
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
                CalendarContract.Instances.ALL_DAY, CalendarContract.Instances.EVENT_LOCATION, CalendarContract.Instances.EVENT_ID};
        SimpleDateFormat dia = new SimpleDateFormat("EEE dd/MM", new Locale("pt", "BR")), hora = new SimpleDateFormat("HH:mm", Locale.ROOT);
        StringBuilder sb = new StringBuilder();
        int n = 0;
        try (Cursor k = c.getContentResolver().query(u.build(), col, null, null, CalendarContract.Instances.BEGIN + " ASC")) {
            while (k != null && k.moveToNext() && n < 80) {
                Date b = new Date(k.getLong(1));
                sb.append("- ").append(dia.format(b)).append(k.getInt(3) == 1 ? " (dia todo)" : " " + hora.format(b) + "–" + hora.format(new Date(k.getLong(2))))
                  .append(": ").append(k.getString(0) == null ? "(sem título)" : k.getString(0));
                if (k.getString(4) != null && !k.getString(4).isEmpty()) sb.append(" · ").append(k.getString(4));
                sb.append(" [id ").append(k.getLong(5)).append("]\n");
                n++;
            }
        }
        return n == 0 ? "Nenhum compromisso nos próximos " + dias + " dias." : sb.toString().trim();
    }

    // ---------- escrever na agenda (só depois do toque da pessoa no botão) ----------

    private static long quando(String s, boolean diaTodo) throws Exception {
        if (diaTodo) {   // dia todo: o Android guarda à meia-noite UTC
            SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT);
            f.setTimeZone(java.util.TimeZone.getTimeZone("UTC"));
            return f.parse(s.substring(0, Math.min(10, s.length()))).getTime();
        }
        return new SimpleDateFormat("yyyy-MM-dd'T'HH:mm", Locale.ROOT).parse(s.length() > 16 ? s.substring(0, 16) : s).getTime();
    }

    /** Agendas em que dá para escrever (a principal primeiro). */
    static String agendas(Context c) {
        StringBuilder sb = new StringBuilder();
        try (Cursor k = c.getContentResolver().query(CalendarContract.Calendars.CONTENT_URI, new String[]{CalendarContract.Calendars._ID,
                CalendarContract.Calendars.CALENDAR_DISPLAY_NAME, CalendarContract.Calendars.ACCOUNT_NAME,
                CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL, CalendarContract.Calendars.IS_PRIMARY, CalendarContract.Calendars.VISIBLE},
                null, null, CalendarContract.Calendars.IS_PRIMARY + " DESC")) {
            while (k != null && k.moveToNext()) {
                boolean escreve = k.getInt(3) >= CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR;
                sb.append("- [").append(k.getLong(0)).append("] ").append(k.getString(1)).append(" (").append(k.getString(2)).append(")")
                  .append(escreve ? "" : " · só leitura").append(k.getInt(4) == 1 ? " · principal" : "").append(k.getInt(5) == 1 ? "" : " · escondida").append('\n');
            }
        }
        return sb.length() == 0 ? "Nenhuma agenda no aparelho." : sb.toString().trim();
    }

    private static long agendaPadrao(Context c, long pedida) throws Exception {
        try (Cursor k = c.getContentResolver().query(CalendarContract.Calendars.CONTENT_URI, new String[]{CalendarContract.Calendars._ID,
                CalendarContract.Calendars.IS_PRIMARY, CalendarContract.Calendars.VISIBLE},
                CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL + " >= ?", new String[]{String.valueOf(CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR)},
                CalendarContract.Calendars.IS_PRIMARY + " DESC, " + CalendarContract.Calendars.VISIBLE + " DESC")) {
            long primeira = -1;
            while (k != null && k.moveToNext()) {
                if (pedida > 0 && k.getLong(0) == pedida) return pedida;
                if (primeira < 0) primeira = k.getLong(0);
            }
            if (pedida > 0) throw new Exception("não dá para escrever na agenda " + pedida + " (veja gota agendas)");
            if (primeira < 0) throw new Exception("nenhuma agenda do aparelho aceita compromissos novos");
            return primeira;
        }
    }

    /** Um compromisso, em texto (é o que aparece no pedido de confirmação de alterar/apagar). */
    static String ver(Context c, long id) throws Exception {
        try (Cursor k = c.getContentResolver().query(android.content.ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, id),
                new String[]{CalendarContract.Events.TITLE, CalendarContract.Events.DTSTART, CalendarContract.Events.DTEND,
                        CalendarContract.Events.ALL_DAY, CalendarContract.Events.EVENT_LOCATION, CalendarContract.Events.RRULE,
                        CalendarContract.Events.CALENDAR_DISPLAY_NAME, CalendarContract.Events.CALENDAR_ACCESS_LEVEL,
                        CalendarContract.Events.DESCRIPTION, CalendarContract.Events.DELETED}, null, null, null)) {
            if (k == null || !k.moveToFirst() || k.getInt(9) == 1) throw new Exception("não achei o compromisso " + id + " (veja os ids em gota agenda)");
            SimpleDateFormat dia = new SimpleDateFormat("EEE dd/MM/yyyy", new Locale("pt", "BR")), hora = new SimpleDateFormat("HH:mm", Locale.ROOT);
            if (k.getInt(3) == 1) dia.setTimeZone(java.util.TimeZone.getTimeZone("UTC"));
            Date b = new Date(k.getLong(1));
            StringBuilder sb = new StringBuilder(k.getString(0) == null ? "(sem título)" : k.getString(0)).append(" · ").append(dia.format(b));
            if (k.getInt(3) == 1) sb.append(" (dia todo)");
            else { sb.append(" ").append(hora.format(b)); if (!k.isNull(2)) sb.append("–").append(hora.format(new Date(k.getLong(2)))); }
            if (k.getString(4) != null && !k.getString(4).isEmpty()) sb.append(" · ").append(k.getString(4));
            sb.append(" · agenda ").append(k.getString(6)).append(" [id ").append(id).append("]");
            if (k.getString(5) != null && !k.getString(5).isEmpty()) sb.append("\n⚠️ Compromisso que se repete: a mudança vale para TODAS as vezes.");
            if (k.getInt(7) < CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR) sb.append("\n⚠️ Agenda só de leitura: não dá para mudar.");
            if (k.getString(8) != null && !k.getString(8).trim().isEmpty()) sb.append("\nDescrição: ").append(k.getString(8).trim().length() > 300 ? k.getString(8).trim().substring(0, 300) + "…" : k.getString(8).trim());
            return sb.toString();
        }
    }

    private static boolean repete(Context c, long id) {
        try (Cursor k = c.getContentResolver().query(android.content.ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, id),
                new String[]{CalendarContract.Events.RRULE}, null, null, null)) {
            return k != null && k.moveToFirst() && k.getString(0) != null && !k.getString(0).isEmpty();
        } catch (Exception e) { return false; }
    }

    static String criar(Context c, JSONObject cmd) throws Exception {
        boolean diaTodo = cmd.optBoolean("dia_todo");
        long ini = quando(cmd.optString("inicio"), diaTodo);
        long fim = cmd.optString("fim").isEmpty() ? ini + (diaTodo ? 86400_000L : 3600_000L)
                : quando(cmd.optString("fim"), diaTodo) + (diaTodo ? 86400_000L : 0);   // dia todo: o fim do Android é o dia seguinte
        long cal = agendaPadrao(c, cmd.optString("agenda").matches("\\d+") ? Long.parseLong(cmd.optString("agenda")) : -1);
        android.content.ContentValues v = new android.content.ContentValues();
        v.put(CalendarContract.Events.CALENDAR_ID, cal);
        v.put(CalendarContract.Events.TITLE, cmd.optString("titulo"));
        v.put(CalendarContract.Events.DTSTART, ini);
        v.put(CalendarContract.Events.DTEND, fim);
        v.put(CalendarContract.Events.ALL_DAY, diaTodo ? 1 : 0);
        v.put(CalendarContract.Events.EVENT_TIMEZONE, diaTodo ? "UTC" : java.util.TimeZone.getDefault().getID());
        if (!cmd.optString("local").isEmpty()) v.put(CalendarContract.Events.EVENT_LOCATION, cmd.optString("local"));
        if (!cmd.optString("descricao").isEmpty()) v.put(CalendarContract.Events.DESCRIPTION, cmd.optString("descricao"));
        Uri u = c.getContentResolver().insert(CalendarContract.Events.CONTENT_URI, v);
        if (u == null) throw new Exception("o Android não aceitou o compromisso");
        long id = android.content.ContentUris.parseId(u);
        try (Cursor k = c.getContentResolver().query(android.content.ContentUris.withAppendedId(CalendarContract.Calendars.CONTENT_URI, cal),
                new String[]{CalendarContract.Calendars.CALENDAR_DISPLAY_NAME}, null, null, null)) {
            String nome = k != null && k.moveToFirst() ? k.getString(0) : "do aparelho";
            return "Compromisso \"" + cmd.optString("titulo") + "\" salvo na agenda " + nome + " [id " + id + "].";
        }
    }

    static String alterar(Context c, JSONObject cmd) throws Exception {
        long id = cmd.optLong("id");
        ver(c, id);   // existe?
        boolean diaTodo = cmd.optBoolean("dia_todo");
        android.content.ContentValues v = new android.content.ContentValues();
        if (!cmd.optString("titulo").isEmpty()) v.put(CalendarContract.Events.TITLE, cmd.optString("titulo"));
        if (!cmd.optString("local").isEmpty()) v.put(CalendarContract.Events.EVENT_LOCATION, cmd.optString("local"));
        if (!cmd.optString("descricao").isEmpty()) v.put(CalendarContract.Events.DESCRIPTION, cmd.optString("descricao"));
        if (!cmd.optString("inicio").isEmpty() || !cmd.optString("fim").isEmpty()) {
            if (repete(c, id)) throw new Exception("esse compromisso se repete; para mudar o horário, use o app de agenda");
            try (Cursor k = c.getContentResolver().query(android.content.ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, id),
                    new String[]{CalendarContract.Events.DTSTART, CalendarContract.Events.DTEND}, null, null, null)) {
                k.moveToFirst();
                long dur = Math.max(0, k.getLong(1) - k.getLong(0));
                long ini = cmd.optString("inicio").isEmpty() ? k.getLong(0) : quando(cmd.optString("inicio"), diaTodo);
                long fim = cmd.optString("fim").isEmpty() ? ini + dur : quando(cmd.optString("fim"), diaTodo) + (diaTodo ? 86400_000L : 0);
                if (fim < ini) throw new Exception("o fim ficaria antes do início");
                v.put(CalendarContract.Events.DTSTART, ini);
                v.put(CalendarContract.Events.DTEND, fim);
                if (diaTodo) { v.put(CalendarContract.Events.ALL_DAY, 1); v.put(CalendarContract.Events.EVENT_TIMEZONE, "UTC"); }
            }
        }
        if (v.size() == 0) throw new Exception("nada para mudar");
        int n = c.getContentResolver().update(android.content.ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, id), v, null, null);
        if (n < 1) throw new Exception("o Android não aceitou a mudança");
        return "Compromisso alterado: " + ver(c, id).split("\n")[0];
    }

    static String apagar(Context c, long id) throws Exception {
        String antes = ver(c, id).split("\n")[0];
        int n = c.getContentResolver().delete(android.content.ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, id), null, null);
        if (n < 1) throw new Exception("o Android não deixou apagar");
        return "Compromisso apagado: " + antes;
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

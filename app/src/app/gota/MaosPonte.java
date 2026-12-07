package app.gota;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import org.json.JSONObject;

/** Fala com o complemento "Mãos da Gota" (app separado, mesma assinatura) pela porta dele. */
final class MaosPonte {
    static final String PACOTE = "app.gota.maos";
    static final int VERSAO = 7;   // 1.5: repassa as notificações dos apps de e-mail
    private static final Uri PORTA = Uri.parse("content://app.gota.maos.ponte");

    /** Pedido parado pela pessoa (tocou na gota enquanto ela usava o celular). */
    static volatile long paradoAte;

    static boolean instalado(Context c) { return versaoInstalada(c) > 0; }

    static long versaoInstalada(Context c) {
        try { return c.getPackageManager().getPackageInfo(PACOTE, 0).getLongVersionCode(); } catch (Exception e) { return 0; }
    }

    /** Passa para as Mãos as escolhas de proteção (desligar com banco aberto e depois de X minutos sem uso) e do e-mail. */
    static void configurar(Context c) {
        try {
            Bundle x = new Bundle();
            x.putBoolean("bancos", Cerebro.prefs(c).getBoolean("maos_bancos", true));
            x.putInt("minutos", Cerebro.prefs(c).getInt("maos_minutos", 5));
            x.putBoolean("email", EmailApp.ligado(c));
            x.putStringArrayList("email_apps", EmailApp.pacotes(c));
            c.getContentResolver().call(PORTA, "config", null, x);
        } catch (Exception ignored) {}
    }

    /** A tela do Android com a chave "Mãos da Gota" (direto nela quando o aparelho deixa). */
    static Intent telaLigar() {
        return new Intent("android.settings.ACCESSIBILITY_DETAILS_SETTINGS")
                .putExtra(Intent.EXTRA_COMPONENT_NAME, PACOTE + "/" + PACOTE + ".Maos")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    }

    static void abrirTelaLigar(Context c) {
        try { c.startActivity(telaLigar()); }
        catch (Exception e) { c.startActivity(new Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); }
    }

    static boolean ligadas(Context c) {
        Bundle st = status(c);
        return st != null && st.getBoolean("acessibilidade");
    }

    static void desligar(Context c) {
        try { c.getContentResolver().call(PORTA, "desligar", null, null); } catch (Exception ignored) {}
    }

    /** A tela do Android com a chave de acesso a notificações das Mãos (direto nela quando o aparelho deixa). */
    static void abrirTelaNotificacoes(Context c) {
        try {
            c.startActivity(new Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                    .putExtra(android.provider.Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME,
                            new android.content.ComponentName(PACOTE, PACOTE + ".Avisos").flattenToString())
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Exception e) {
            c.startActivity(new Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        }
    }

    /** {acessibilidade, notificacoes} ou null se não instalado / sem resposta. */
    static Bundle status(Context c) {
        try { return c.getContentResolver().call(PORTA, "status", null, null); } catch (Exception e) { return null; }
    }

    /** "… em com.whatsapp" → "… no WhatsApp" (para a pessoa entender o cartão de permissão). */
    private static String nomeDoApp(Context c, String s) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile(" em ([A-Za-z0-9_.]+)$").matcher(s);
        if (!m.find()) return s;
        try {
            CharSequence n = c.getPackageManager().getApplicationLabel(c.getPackageManager().getApplicationInfo(m.group(1), 0));
            return s.substring(0, m.start()) + " no app " + n;
        } catch (Exception e) { return s; }
    }

    static JSONObject executar(Context c, JSONObject cmd) {
        JSONObject r = new JSONObject();
        try {
            String acao = cmd.optString("acao");
            if (System.currentTimeMillis() < paradoAte)
                return r.put("erro", "A pessoa tocou na gota para PARAR. Não continue; pergunte o que ela quer.");
            if (acao.equals("abrir")) {
                Intent i = c.getPackageManager().getLaunchIntentForPackage(cmd.optString("pacote"));
                if (i == null) return r.put("erro", "Esse app não está instalado (confira o pacote na lista de apps).");
                c.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                Thread.sleep(1800);
                return r.put("ok", "Abri o app. Rode maos ler para ver a tela.");
            }
            if (acao.startsWith("agenda") || acao.equals("contatos")) return Aparelho.executar(c, cmd);
            if (!instalado(c))
                return r.put("erro", "As Mãos da Gota não estão instaladas. A pessoa pode instalar no app da Gota, em Ajustes › Uso do celular (Mãos).");
            Bundle x = new Bundle();
            if (cmd.has("id")) x.putInt("id", cmd.optInt("id"));
            if (cmd.has("texto")) x.putString("texto", cmd.optString("texto"));
            if (cmd.has("direcao")) x.putString("direcao", cmd.optString("direcao"));
            x.putBoolean("confirmado", cmd.optBoolean("confirmado"));
            Bundle b = c.getContentResolver().call(PORTA, acao, null, x);
            if (b == null) return r.put("erro", "As Mãos não responderam.");
            String er = b.getString("erro");
            if (er != null && er.contains("desligadas na Acessibilidade")) {
                Pulso.pedirMaos(c);
                return r.put("erro", "As Mãos estão DESLIGADAS (ficam desligadas por segurança dos apps de banco). Já apareceu uma notificação "
                        + "\"Ligar as Mãos para esta tarefa\": peça para a pessoa tocar nela e ligar, ou usar o botão rápido \"Mãos da Gota\". "
                        + "Depois que ela disser que ligou, tente de novo. Lembre que elas se desligam sozinhas após 5 min sem uso.");
            }
            for (String k : new String[]{"ok", "erro", "confirmar"}) if (b.getString(k) != null) r.put(k, b.getString(k));
            if (r.has("confirmar")) r.put("confirmar", nomeDoApp(c, r.getString("confirmar")));
            if (acao.matches("tocar|voltar|inicio|rolar")) Thread.sleep(700);   // dá tempo da tela mudar
            return r;
        } catch (IllegalArgumentException e) {
            try { return r.put("erro", "As Mãos da Gota não estão instaladas ou precisam ser abertas de novo."); } catch (Exception ignored) { return r; }
        } catch (Exception e) {
            try { return r.put("erro", "Falhou: " + e.getMessage()); } catch (Exception ignored) { return r; }
        }
    }
}

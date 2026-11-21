package app.gota.maos;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.regex.Pattern;

/**
 * Proteção para apps de banco: eles bloqueiam o celular quando veem um app de fora da loja com Acessibilidade ligada.
 * Por isso as Mãos se desligam sozinhas (Acessibilidade OFF de verdade) ao abrir um app de banco e depois de um tempo sem uso.
 */
final class Protecao {
    private Protecao() {}

    static SharedPreferences prefs(Context c) { return c.getSharedPreferences("protecao", Context.MODE_PRIVATE); }
    static boolean bancos(Context c) { return prefs(c).getBoolean("bancos", true); }
    /** Minutos sem uso até desligar (0 = nunca). */
    static int minutos(Context c) { return prefs(c).getInt("minutos", 5); }

    // pacotes conhecidos e pedaços de nome típicos de bancos, carteiras e corretoras
    private static final Pattern BANCO = Pattern.compile(
            "^(com\\.nu\\.production|com\\.itau(\\..*)?|br\\.com\\.bb\\..*|br\\.com\\.gabba\\.caixa|br\\.gov\\.caixa\\..*|com\\.bradesco(\\..*)?"
            + "|br\\.com\\.bradesco\\..*|com\\.santander\\..*|br\\.com\\.santander\\..*|br\\.com\\.intermedium|com\\.c6bank\\..*|com\\.picpay.*"
            + "|com\\.mercadopago\\..*|br\\.com\\.uol\\.ps\\..*|com\\.btg.*|br\\.com\\.xp\\..*|com\\.xp\\..*|com\\.google\\.android\\.apps\\.walletnfcrel"
            + "|com\\.samsung\\.android\\.spay|com\\.paypal\\..*)$"
            + "|(^|\\.)(banco[a-z0-9_]*|nubank|itau[a-z0-9_]*|bradesco[a-z0-9_]*|santander[a-z0-9_]*|caixa|sicoob[a-z0-9_]*|sicredi[a-z0-9_]*|banrisul|"
            + "safra|banestes|brb|neon|original|bmg|daycoval|agibank|pagbank|pagseguro|picpay|mercadopago|[a-z0-9_]*wallet|carteira[a-z0-9_]*)(\\.|$)");

    static boolean ehBanco(String pacote) {
        if (pacote == null) return false;
        String p = pacote.toLowerCase(java.util.Locale.ROOT);
        return !p.startsWith("app.gota") && (BANCO.matcher(p).find() || p.contains("bank"));
    }

    static boolean gotaInstalada(Context c) {
        try { c.getPackageManager().getPackageInfo("app.gota", 0); return true; } catch (Exception e) { return false; }
    }

    /** Conta para a Gota que as Mãos desligaram (ela mostra o aviso para a pessoa). */
    static void avisarGota(Context c, String motivo, String app) {
        try {
            android.os.Bundle b = new android.os.Bundle();
            b.putString("motivo", motivo);
            b.putString("app", app == null ? "" : app);
            c.getContentResolver().call(android.net.Uri.parse("content://app.gota.ponte"), "ligou".equals(motivo) ? "maos_ligou" : "maos_desligou", null, b);
        } catch (Exception ignored) {}
    }
}

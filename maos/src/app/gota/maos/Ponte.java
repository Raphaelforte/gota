package app.gota.maos;

import android.accessibilityservice.AccessibilityService;
import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Binder;
import android.os.Bundle;

/** A única porta das Mãos: só o app da Gota (mesma assinatura) consegue chamar. */
public class Ponte extends ContentProvider {
    @Override public boolean onCreate() { return true; }

    @Override
    public Bundle call(String metodo, String arg, Bundle x) {
        Bundle b = new Bundle();
        PackageManager pm = getContext().getPackageManager();
        if (pm.checkSignatures(Binder.getCallingUid(), android.os.Process.myUid()) != PackageManager.SIGNATURE_MATCH) {
            b.putString("erro", "não autorizado");
            return b;
        }
        if (x == null) x = new Bundle();
        Maos m = Maos.instancia;
        if (metodo.equals("config")) {
            android.content.SharedPreferences.Editor e = Protecao.prefs(getContext()).edit()
                    .putBoolean("bancos", x.getBoolean("bancos", true)).putInt("minutos", x.getInt("minutos", 5));
            if (x.containsKey("email")) e.putBoolean("email", x.getBoolean("email", true));   // e-mails pelo app do celular
            java.util.ArrayList<String> apps = x.getStringArrayList("email_apps");
            if (apps != null) e.putStringSet("email_apps", new java.util.HashSet<>(apps));
            e.apply();
            b.putString("ok", "ok");
            return b;
        }
        if (metodo.equals("desligar")) {
            if (m != null) m.desligar("pedido", null);
            b.putString("ok", "As Mãos foram desligadas.");
            return b;
        }
        Avisos av = Avisos.instancia;
        if (metodo.equals("status")) {
            b.putBoolean("acessibilidade", m != null);
            b.putBoolean("notificacoes", av != null);
            b.putInt("versao", 7);
            return b;
        }
        Maos.usado();   // pedido de verdade (status e config não contam como uso)
        if (metodo.equals("notificacoes") || metodo.equals("responder")) {
            if (av == null) { b.putString("erro", "A leitura de notificações das Mãos da Gota está desligada."); return b; }
            if (metodo.equals("notificacoes")) { b.putString("ok", av.listar()); return b; }
            return av.responder(x.getInt("id", -1), x.getString("texto", ""), x.getBoolean("confirmado"));
        }
        if (m == null) { b.putString("erro", "As Mãos da Gota estão desligadas na Acessibilidade."); return b; }
        switch (metodo) {
            case "ler": b.putString("ok", m.ler()); return b;
            case "tocar": return m.tocar(x.getInt("id", -1), x.getBoolean("confirmado"));
            case "escrever": return m.escrever(x.getInt("id", -1), x.getString("texto", ""));
            case "rolar": return m.rolar(x.getInt("id", -1), !"cima".equals(x.getString("direcao")));
            case "voltar": return m.global(AccessibilityService.GLOBAL_ACTION_BACK, "Voltei uma tela.");
            case "inicio": return m.global(AccessibilityService.GLOBAL_ACTION_HOME, "Fui para a tela inicial.");
            default: b.putString("erro", "comando desconhecido"); return b;
        }
    }

    @Override public Cursor query(Uri u, String[] p, String s, String[] a, String o) { return null; }
    @Override public String getType(Uri u) { return null; }
    @Override public Uri insert(Uri u, ContentValues v) { return null; }
    @Override public int delete(Uri u, String s, String[] a) { return 0; }
    @Override public int update(Uri u, ContentValues v, String s, String[] a) { return 0; }
}

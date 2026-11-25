package app.gota;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Binder;
import android.os.Bundle;

/**
 * Porta de entrada das Mãos da Gota para a Gota (só aceita quem tem a MESMA assinatura).
 * "codigo" = chegou um código de verificação numa notificação (só com a Gota proativa ligada). O código fica no
 * aparelho: vira um botão "Copiar", nunca vai para a IA.
 * "email" = chegou uma notificação de app de e-mail (vai para o histórico local do cérebro, se a pessoa deixou ligado).
 */
public class PonteGota extends ContentProvider {
    @Override public boolean onCreate() { return true; }

    @Override
    public Bundle call(String metodo, String arg, Bundle extras) {
        int uid = Binder.getCallingUid();
        if (getContext().getPackageManager().checkSignatures(uid, android.os.Process.myUid()) != PackageManager.SIGNATURE_MATCH) return null;
        Bundle r = new Bundle();
        if ("maos_ligou".equals(metodo)) {
            long id = Binder.clearCallingIdentity();
            try { Pulso.maosLigadas(getContext()); } finally { Binder.restoreCallingIdentity(id); }
            MaosTile.atualizar(getContext());
            r.putBoolean("ok", true);
            return r;
        }
        if ("maos_desligou".equals(metodo) && extras != null) {
            long id = Binder.clearCallingIdentity();
            try { Pulso.maosDesligadas(getContext(), extras.getString("motivo", ""), extras.getString("app", "")); }
            finally { Binder.restoreCallingIdentity(id); }
            MaosTile.atualizar(getContext());
            r.putBoolean("ok", true);
            return r;
        }
        if ("email".equals(metodo) && extras != null) {
            EmailApp.receber(getContext(), extras);
            r.putBoolean("ok", true);
            return r;
        }
        if ("codigo".equals(metodo) && extras != null) {
            if (!Cerebro.prefs(getContext()).getBoolean("proativa", false)) { r.putBoolean("ok", false); return r; }
            String cod = extras.getString("codigo", "");
            if (!cod.matches("[0-9A-Za-z-]{4,10}")) return r;
            long id = Binder.clearCallingIdentity();
            try {
                getContext().startForegroundService(new Intent(getContext(), FloatService.class).setAction("CODIGO").putExtra("codigo", cod));
                r.putBoolean("ok", true);
            } catch (Exception e) { r.putBoolean("ok", false); }
            finally { Binder.restoreCallingIdentity(id); }
        }
        return r;
    }

    @Override public Cursor query(Uri u, String[] p, String s, String[] a, String o) { return null; }
    @Override public String getType(Uri u) { return null; }
    @Override public Uri insert(Uri u, ContentValues v) { return null; }
    @Override public int delete(Uri u, String s, String[] a) { return 0; }
    @Override public int update(Uri u, ContentValues v, String s, String[] a) { return 0; }
}

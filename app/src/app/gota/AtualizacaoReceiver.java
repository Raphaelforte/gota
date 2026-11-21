package app.gota;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;

/** Resposta do instalador do Android: quando precisa do "Atualizar" da pessoa, mostra a tela dele. */
public class AtualizacaoReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent i) {
        int st = i.getIntExtra(PackageInstaller.EXTRA_STATUS, -999);
        if (st == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            Intent conf = i.getParcelableExtra(Intent.EXTRA_INTENT);
            if (conf != null) {
                conf.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                try { c.startActivity(conf); }
                catch (Exception e) {
                    Atualizador.avisar(c, 52, "Nova versão da Gota", "Toque para atualizar.",
                            android.app.PendingIntent.getActivity(c, 0, conf, android.app.PendingIntent.FLAG_IMMUTABLE));
                }
            }
        } else if (st != PackageInstaller.STATUS_SUCCESS) {
            Log.escrever(c, "atualização do app não concluída: " + st + " " + i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE));
        }
    }
}

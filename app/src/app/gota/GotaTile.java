package app.gota;

import android.app.PendingIntent;
import android.content.Intent;
import android.service.quicksettings.TileService;

/** Botão nas configurações rápidas (puxando a barra de cima, até com a tela bloqueada): abre "Falar com a Gota". */
public class GotaTile extends TileService {
    @Override
    public void onClick() {
        Intent i = new Intent(this, FalarActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if (android.os.Build.VERSION.SDK_INT >= 34)
            startActivityAndCollapse(PendingIntent.getActivity(this, 7, i, PendingIntent.FLAG_IMMUTABLE));
        else startActivityAndCollapse(i);
    }
}

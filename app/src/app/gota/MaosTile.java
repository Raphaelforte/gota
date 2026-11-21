package app.gota;

import android.app.PendingIntent;
import android.content.ComponentName;
import android.content.Context;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

/** Botão rápido "Mãos da Gota": ligado = toque desliga na hora; desligado = toque abre a chave para ligar. */
public class MaosTile extends TileService {
    static void atualizar(Context c) {
        try { TileService.requestListeningState(c, new ComponentName(c, MaosTile.class)); } catch (Exception ignored) {}
    }

    private void mostrar(boolean ligadas) {
        Tile t = getQsTile();
        if (t == null) return;
        t.setState(ligadas ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE);
        t.setLabel("Mãos da Gota");
        if (android.os.Build.VERSION.SDK_INT >= 29) t.setSubtitle(ligadas ? "ligadas · desligue p/ banco" : "desligadas");
        t.updateTile();
    }

    @Override public void onStartListening() { new Thread(() -> { boolean l = MaosPonte.instalado(this) && MaosPonte.ligadas(this); getMainExecutor().execute(() -> mostrar(l)); }).start(); }

    @Override
    public void onClick() {
        if (!MaosPonte.instalado(this)) return;
        if (MaosPonte.ligadas(this)) {
            new Thread(() -> { MaosPonte.desligar(this); getMainExecutor().execute(() -> mostrar(false)); }).start();
            return;
        }
        if (android.os.Build.VERSION.SDK_INT >= 34)
            startActivityAndCollapse(PendingIntent.getActivity(this, 8, MaosPonte.telaLigar(), PendingIntent.FLAG_IMMUTABLE));
        else startActivityAndCollapse(MaosPonte.telaLigar());
    }
}

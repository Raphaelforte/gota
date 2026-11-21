package app.gota;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.provider.Settings;

/** Liga a Gota sozinha quando o aparelho reinicia (se ela estava ligada). */
public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context ctx, Intent intent) {
        // ligou o aparelho ou o app acabou de ser atualizado: a gota volta sozinha
        if (!Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction()) && !Intent.ACTION_MY_PACKAGE_REPLACED.equals(intent.getAction())) return;
        boolean ligado = ctx.getSharedPreferences("robo", Context.MODE_PRIVATE).getBoolean("ligado", false);
        if (ligado && Settings.canDrawOverlays(ctx)) {
            ctx.startForegroundService(new Intent(ctx, FloatService.class));
        }
    }
}

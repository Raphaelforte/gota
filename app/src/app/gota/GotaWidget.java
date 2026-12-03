package app.gota;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.widget.RemoteViews;
import org.json.JSONArray;

/** Widget da tela inicial: a gota principal, o que ela fez por último e um toque para abrir a conversa. */
public class GotaWidget extends AppWidgetProvider {
    @Override
    public void onUpdate(Context c, AppWidgetManager m, int[] ids) { atualizar(c, null); }

    static void atualizar(Context c, String linha) {
        try {
            AppWidgetManager m = AppWidgetManager.getInstance(c);
            int[] ids = m.getAppWidgetIds(new ComponentName(c, GotaWidget.class));
            if (linha != null) Cerebro.prefs(c).edit().putString("widget_linha", linha).apply();
            if (ids == null || ids.length == 0) return;
            Gota g = null;
            JSONArray a = new JSONArray(Cerebro.prefs(c).getString("gotas", "[]"));
            for (int k = 0; k < a.length() && g == null; k++) { Gota x = Gota.de(a.getJSONObject(k)); if (x.visivel) g = x; }
            if (g == null) { g = new Gota(); g.id = "gota"; }
            RemoteViews rv = new RemoteViews(c.getPackageName(), R.layout.widget);
            rv.setTextViewText(R.id.nome, g.nome);
            rv.setTextViewText(R.id.linha, Cerebro.prefs(c).getString("widget_linha", "Toque para conversar"));
            rv.setImageViewBitmap(R.id.gota, GotaView.retrato(c, g, 156, g.forma.isEmpty() ? null : g.forma));
            PendingIntent pi = PendingIntent.getForegroundService(c, 7,
                    new Intent(c, FloatService.class).setAction("ABRIR").putExtra("gota", g.id),
                    PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
            rv.setOnClickPendingIntent(R.id.raiz, pi);
            m.updateAppWidget(ids, rv);
        } catch (Exception ignored) {}
    }
}

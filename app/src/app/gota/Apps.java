package app.gota;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ResolveInfo;
import java.util.List;
import java.util.TreeMap;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Lista dos apps que a pessoa tem (só nome e pacote dos que aparecem na gaveta de apps), para a IA saber o que
 * pode abrir. Fica no aparelho e vai só para o cérebro local; é reenviada apenas quando muda.
 */
final class Apps {
    static void sincronizar(Context c) {
        try {
            Intent i = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
            List<ResolveInfo> l = c.getPackageManager().queryIntentActivities(i, 0);
            TreeMap<String, String> m = new TreeMap<>();
            for (ResolveInfo r : l) {
                String p = r.activityInfo.packageName;
                if (p.startsWith("app.gota")) continue;
                m.put(p, String.valueOf(r.loadLabel(c.getPackageManager())).trim());
            }
            JSONArray a = new JSONArray();
            for (java.util.Map.Entry<String, String> e : m.entrySet()) a.put(new JSONObject().put("pacote", e.getKey()).put("nome", e.getValue()));
            String marca = Integer.toHexString(a.toString().hashCode());
            if (marca.equals(Cerebro.prefs(c).getString("apps_marca", ""))) return;
            Cerebro.chamar(c, "/apps", new JSONObject().put("apps", a), 15000, null);
            Cerebro.prefs(c).edit().putString("apps_marca", marca).apply();
        } catch (Exception e) {
            Log.escrever(c, "lista de apps: " + e.getMessage());
        }
    }

    /** Abre o app (no link indicado, se houver e o app aceitar; senão na tela inicial dele). */
    static Intent abrir(Context c, JSONObject a) throws Exception {
        String p = a.optString("pacote"), link = a.optString("link");
        if (!link.isEmpty()) {
            Intent v = new Intent(Intent.ACTION_VIEW, android.net.Uri.parse(link)).setPackage(p);
            if (v.resolveActivity(c.getPackageManager()) != null) return v;
        }
        Intent l = c.getPackageManager().getLaunchIntentForPackage(p);
        if (l == null) throw new android.content.ActivityNotFoundException();
        return l;
    }
}

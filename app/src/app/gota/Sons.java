package app.gota;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.SoundPool;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** Sonzinhos das gotas (criados para o app). Desligáveis no app, em Ajustes › Notificações. */
final class Sons {
    private static SoundPool sp;
    private static final Map<Integer, Integer> ids = new HashMap<>();
    private static final Set<Integer> esperando = new HashSet<>();

    static synchronized void tocar(Context c, int raw) {
        if (!Cerebro.prefs(c).getBoolean("sons", true)) return;
        if (sp == null) {
            sp = new SoundPool.Builder().setMaxStreams(3).setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()).build();
            sp.setOnLoadCompleteListener((s, id, st) -> {
                synchronized (Sons.class) { if (st == 0 && esperando.remove(id)) s.play(id, 0.7f, 0.7f, 1, 0, 1f); }
            });
        }
        Integer id = ids.get(raw);
        if (id == null) {
            id = sp.load(c.getApplicationContext(), raw, 1);
            ids.put(raw, id);
            esperando.add(id);
            return;
        }
        sp.play(id, 0.7f, 0.7f, 1, 0, 1f);
    }
}

package app.gota;

import android.graphics.Color;

/** Pequenos ajustes de cor. */
final class GotaViewMistura {
    static int escurecer(int c) {
        return Color.argb(255, (int) (Color.red(c) * 0.7), (int) (Color.green(c) * 0.7), (int) (Color.blue(c) * 0.75));
    }
}

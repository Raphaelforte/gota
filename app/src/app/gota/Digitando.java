package app.gota;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.os.SystemClock;
import android.view.View;

/** Três pontinhos pulando enquanto a resposta não chega. */
public class Digitando extends View {
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

    public Digitando(Context c) { super(c); }

    @Override
    protected void onDraw(Canvas c) {
        float t = SystemClock.uptimeMillis() / 1000f;
        float h = getHeight(), r = h * 0.13f, esp = r * 3.2f, x0 = getWidth() / 2f - esp;
        for (int i = 0; i < 3; i++) {
            float f = (float) Math.max(0, Math.sin(t * 7 - i * 0.8));
            p.setColor(Color.argb((int) (110 + 145 * f), 255, 255, 255));
            c.drawCircle(x0 + i * esp, h / 2f - f * r * 1.4f, r, p);
        }
        postInvalidateOnAnimation();
    }
}

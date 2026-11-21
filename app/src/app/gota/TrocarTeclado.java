package app.gota;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.view.inputmethod.InputMethodInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.Toast;

/**
 * Tela invisível que abre a lista de teclados do Android (o Android só mostra essa lista para quem está em
 * primeiro plano). Se o teclado da Gota ainda não estiver ligado, leva para onde ligar.
 */
public class TrocarTeclado extends Activity {
    private boolean mostrou;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (!ligado()) {
            Toast.makeText(this, "Ligue \"Teclado da Gota\" nesta lista e volte", Toast.LENGTH_LONG).show();
            try { startActivity(new Intent(android.provider.Settings.ACTION_INPUT_METHOD_SETTINGS)); } catch (Exception ignored) {}
            finish();
        }
    }

    private boolean ligado() {
        for (InputMethodInfo i : getSystemService(InputMethodManager.class).getEnabledInputMethodList())
            if (i.getPackageName().equals(getPackageName())) return true;
        return false;
    }

    private final android.os.Handler h = new android.os.Handler(android.os.Looper.getMainLooper());
    private int tentativas;

    @Override
    public void onWindowFocusChanged(boolean foco) {
        super.onWindowFocusChanged(foco);
        if (foco && !mostrou) {
            // vindo da notificação, a cortina ainda está fechando: espera um pouco antes de pedir a lista
            h.removeCallbacksAndMessages(null);
            h.postDelayed(this::pedirLista, 450);
        } else if (!foco && mostrou) {
            h.removeCallbacksAndMessages(null);   // a lista apareceu por cima
        } else if (foco) {
            finish();   // a lista fechou (escolheu ou cancelou): volta para onde a pessoa estava
        }
    }

    private void pedirLista() {
        if (isFinishing()) return;
        if (++tentativas > 4) { finish(); return; }   // nunca fica presa por cima da tela
        mostrou = true;
        getSystemService(InputMethodManager.class).showInputMethodPicker();
        h.postDelayed(() -> { if (hasWindowFocus()) { mostrou = false; pedirLista(); } }, 600);
    }

    @Override
    public boolean onTouchEvent(android.view.MotionEvent e) { finish(); return true; }

    @Override
    protected void onPause() {
        super.onPause();
        h.removeCallbacksAndMessages(null);
        if (!hasWindowFocus() && !mostrou) finish();
    }

    @Override
    protected void onStop() { super.onStop(); finish(); }
}

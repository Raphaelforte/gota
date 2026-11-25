package app.gota;

import android.app.Activity;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;

/** Tela própria das Integrações (o mesmo painel da aba Integrações das Configurações). */
public class IntegracoesActivity extends Activity {
    private LinearLayout lista;
    private PainelIntegracoes painel;

    private int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(0xFF0F111B);
        lista = new LinearLayout(this);
        lista.setOrientation(LinearLayout.VERTICAL);
        lista.setPadding(dp(22), dp(28), dp(22), dp(40));
        FrameLayout centro = new FrameLayout(this);
        centro.addView(lista, larguraLista());
        sv.addView(centro);
        sv.setOnApplyWindowInsetsListener((v, ins) -> {   // borda a borda (targetSdk 35): nada atrás das barras nem do teclado
            android.graphics.Insets bs = ins.getInsets(android.view.WindowInsets.Type.systemBars() | android.view.WindowInsets.Type.ime());
            v.setPadding(bs.left, bs.top, bs.right, bs.bottom);
            return android.view.WindowInsets.CONSUMED;
        });
        setContentView(sv);
        painel = new PainelIntegracoes(this, lista, false);
        painel.pausar();   // o onResume logo abaixo retoma (evita carregar duas vezes seguidas)
    }

    private FrameLayout.LayoutParams larguraLista() {
        int max = getResources().getConfiguration().screenWidthDp >= 840 ? dp(1100) : dp(560);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(Math.min(max, getResources().getDisplayMetrics().widthPixels), -2);
        lp.gravity = Gravity.CENTER_HORIZONTAL;
        return lp;
    }

    @Override
    public void onConfigurationChanged(android.content.res.Configuration c) {
        super.onConfigurationChanged(c);
        lista.setLayoutParams(larguraLista());
        painel.remontar();
    }

    @Override protected void onResume() { super.onResume(); painel.retomar(); }
    @Override protected void onPause() { super.onPause(); painel.pausar(); }
}

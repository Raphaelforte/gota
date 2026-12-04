package app.gota;

import android.app.Activity;
import android.os.Bundle;
import android.widget.LinearLayout;

/** Loja (Explorar › Loja): apps e integrações deste celular (catálogo MCP, conectadas, personalizadas), como a Loja do PC. */
public class IntegracoesActivity extends Activity {
    private LinearLayout lista, corpo;
    private PainelIntegracoes painel;

    private int dp(float v) { return Ui.dp(this, v); }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        lista = new LinearLayout(this);
        lista.setOrientation(LinearLayout.VERTICAL);
        lista.setPadding(dp(16), dp(4), dp(16), dp(40));
        setContentView(Ui.tela(this, lista, getResources().getConfiguration().screenWidthDp >= 840 ? 1100 : 600));
        lista.addView(Ui.cabecalho(this, "Loja", this::onBackPressed), Ui.sangrar(this));
        corpo = new LinearLayout(this);
        corpo.setOrientation(LinearLayout.VERTICAL);
        lista.addView(corpo);
        painel = new PainelIntegracoes(this, corpo, true);
        painel.pausar();   // o onResume logo abaixo retoma (evita carregar duas vezes seguidas)
    }

    @Override
    public void onConfigurationChanged(android.content.res.Configuration c) {
        super.onConfigurationChanged(c);
        // girou a tela: a largura da lista acompanha (Ui.tela calcula uma vez)
        android.widget.FrameLayout.LayoutParams lp = (android.widget.FrameLayout.LayoutParams) lista.getLayoutParams();
        lp.width = Math.min(dp(c.screenWidthDp >= 840 ? 1100 : 600), Math.round(c.screenWidthDp * getResources().getDisplayMetrics().density));
        lista.setLayoutParams(lp);
        painel.remontar();
    }

    @Override protected void onResume() { super.onResume(); painel.retomar(); }
    @Override protected void onPause() { super.onPause(); painel.pausar(); }
}

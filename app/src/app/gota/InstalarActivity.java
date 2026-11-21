package app.gota;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ClipDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

/** A única tela da instalação: a gotinha "pensando", uma frase simples e a porcentagem. Nada técnico. */
public class InstalarActivity extends Activity {
    private static final int FUNDO = 0xFF0F111B, TEXTO_2 = 0xFF9AA3B8;
    private final Handler h = new Handler(Looper.getMainLooper());
    private GotaView gota;
    private TextView titulo, frase, pct, detalhe;
    private ProgressBar barra;
    private Button botao;
    private TextView dica;
    private boolean comemorou = false;

    private int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setStatusBarColor(FUNDO);
        getWindow().setNavigationBarColor(FUNDO);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER);
        col.setBackgroundColor(FUNDO);
        col.setPadding(dp(32), dp(32), dp(32), dp(32));

        gota = new GotaView(this);
        gota.setCor(Gota.cores("azul"));
        gota.setEstado(GotaView.PENSANDO);
        col.addView(gota, new LinearLayout.LayoutParams(dp(150), dp(150)));

        titulo = texto("Preparando sua Gota", 24, true, Color.WHITE);
        col.addView(titulo);
        frase = texto("", 16, false, TEXTO_2);
        col.addView(frase);

        barra = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        barra.setMax(1000);
        GradientDrawable trilho = new GradientDrawable(); trilho.setColor(0xFF1F2433); trilho.setCornerRadius(dp(6));
        GradientDrawable cheio = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, new int[]{0xFF6366F1, 0xFF38BDF8});
        cheio.setCornerRadius(dp(6));
        LayerDrawable ld = new LayerDrawable(new android.graphics.drawable.Drawable[]{trilho, new ClipDrawable(cheio, Gravity.START, ClipDrawable.HORIZONTAL)});
        ld.setId(0, android.R.id.background); ld.setId(1, android.R.id.progress);
        barra.setProgressDrawable(ld);
        LinearLayout.LayoutParams lb = new LinearLayout.LayoutParams(Math.min(dp(420), getResources().getDisplayMetrics().widthPixels - dp(64)), dp(10));
        lb.topMargin = dp(26);
        col.addView(barra, lb);

        pct = texto("0%", 15, true, Color.WHITE);
        col.addView(pct);
        detalhe = texto("", 13, false, TEXTO_2);
        col.addView(detalhe);

        dica = texto("Pode usar o aparelho normalmente enquanto isso.\nLeva poucos minutos e só acontece uma vez.", 13, false, TEXTO_2);
        LinearLayout.LayoutParams ld2 = new LinearLayout.LayoutParams(-2, -2);
        ld2.topMargin = dp(28);
        col.addView(dica, ld2);

        botao = new Button(this);
        botao.setAllCaps(false);
        botao.setTextSize(16);
        botao.setTextColor(Color.WHITE);
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{0xFF6366F1, 0xFF3B82F6});
        g.setCornerRadius(dp(26));
        botao.setBackground(g);
        botao.setVisibility(View.GONE);
        LinearLayout.LayoutParams lbt = new LinearLayout.LayoutParams(dp(240), dp(52));
        lbt.topMargin = dp(26);
        col.addView(botao, lbt);
        col.setOnApplyWindowInsetsListener((v, ins) -> {
            android.graphics.Insets bs = ins.getInsets(android.view.WindowInsets.Type.systemBars());
            v.setPadding(dp(32) + bs.left, dp(32) + bs.top, dp(32) + bs.right, dp(32) + bs.bottom);
            return android.view.WindowInsets.CONSUMED;
        });
        setContentView(col);

        if (!Linux.pronto(this)) {
            // pede para o Android não congelar a Gota com a tela apagada (senão a instalação e o cérebro param)
            Linux.pedirLiberacaoBateria(this);
            Instalador.iniciar(this);
        }
        h.post(atualizar);
    }

    private TextView texto(String s, float tam, boolean negrito, int cor) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(tam);
        t.setTextColor(cor);
        t.setGravity(Gravity.CENTER);
        if (negrito) t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        t.setPadding(0, dp(6), 0, 0);
        return t;
    }

    private final Runnable atualizar = new Runnable() {
        @Override public void run() {
            boolean pronto = Linux.pronto(InstalarActivity.this);
            int alvo = pronto ? 1000 : Instalador.progresso * 10;
            // a barra anda suave até o valor real
            barra.setProgress(barra.getProgress() + Math.max(1, (alvo - barra.getProgress()) / 8) * (alvo > barra.getProgress() ? 1 : 0));
            pct.setText((pronto ? 100 : Instalador.progresso) + "%");
            frase.setText(pronto ? "Tudo pronto!" : Instalador.frase);
            detalhe.setText(pronto ? "" : Instalador.detalhe);
            if (pronto && !comemorou) {
                comemorou = true;
                titulo.setText("Sua Gota está pronta! 🎉");
                dica.setVisibility(View.GONE);
                gota.setEstado(GotaView.FELIZ);
                botao.setText("Começar");
                botao.setVisibility(View.VISIBLE);
                botao.setOnClickListener(v -> { startActivity(new Intent(InstalarActivity.this, MainActivity.class)); finish(); });
            } else if (!pronto && Instalador.falhou && !Instalador.rodando) {
                titulo.setText("Ops, a instalação parou");
                gota.setEstado(GotaView.PRECISA);
                botao.setText("Tentar de novo");
                botao.setVisibility(View.VISIBLE);
                botao.setOnClickListener(v -> {
                    Instalador.falhou = false;
                    titulo.setText("Preparando sua Gota");
                    gota.setEstado(GotaView.PENSANDO);
                    botao.setVisibility(View.GONE);
                    Instalador.iniciar(InstalarActivity.this);
                });
            } else if (!pronto && !Instalador.rodando && !Instalador.falhou) {
                Instalador.iniciar(InstalarActivity.this);   // ex.: o app foi fechado no meio; continua de onde parou
            }
            h.postDelayed(this, 120);
        }
    };

    @Override
    protected void onDestroy() {
        h.removeCallbacks(atualizar);
        super.onDestroy();
    }
}

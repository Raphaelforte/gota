package app.gota;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.view.Window;
import android.app.AlertDialog;
import android.webkit.JsResult;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.TextView;

/**
 * Fluxos no celular: o mesmo editor em canvas da janela do computador (nós, setas, adicionar nó, histórico),
 * servido pelo cérebro deste aparelho em http://127.0.0.1:PORTA/app/fluxos.html#t=TOKEN.
 * Links de fora abrem no navegador; o botão voltar do Android volta dentro do editor antes de sair.
 */
public class FluxosActivity extends Activity {
    private WebView web;
    private TextView aviso;

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Window w = getWindow();
        w.setStatusBarColor(Color.parseColor("#171719"));
        w.setNavigationBarColor(Color.parseColor("#171719"));
        FrameLayout raiz = new FrameLayout(this);
        raiz.setBackgroundColor(Color.parseColor("#171719"));
        raiz.setFitsSystemWindows(true);
        web = new WebView(this);
        web.setBackgroundColor(Color.parseColor("#171719"));
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setSupportZoom(false);
        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                Uri u = r.getUrl();
                if ("127.0.0.1".equals(u.getHost())) return false;
                try { startActivity(new Intent(Intent.ACTION_VIEW, u)); } catch (Exception ignored) { }
                return true;
            }

            @Override
            public void onReceivedError(WebView v, android.webkit.WebResourceRequest r, android.webkit.WebResourceError e) {
                if (r.isForMainFrame()) mostrarAviso("O cérebro da Gota ainda está ligando. Tente de novo em alguns segundos.");
            }

            @Override
            public void onPageFinished(WebView v, String url) { aviso.setVisibility(View.GONE); }
        });
        // confirm()/alert() da página (ex.: "Sair sem salvar?"): sem isto a WebView trava esperando
        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onJsConfirm(WebView v, String url, String msg, JsResult r) {
                new AlertDialog.Builder(FluxosActivity.this, Ui.DIALOGO).setMessage(msg)
                        .setPositiveButton("OK", (d, w) -> r.confirm()).setNegativeButton("Cancelar", (d, w) -> r.cancel())
                        .setOnCancelListener(d -> r.cancel()).show();
                return true;
            }

            @Override
            public boolean onJsAlert(WebView v, String url, String msg, JsResult r) {
                new AlertDialog.Builder(FluxosActivity.this, Ui.DIALOGO).setMessage(msg).setPositiveButton("OK", (d, w) -> r.confirm())
                        .setOnCancelListener(d -> r.confirm()).show();
                return true;
            }
        });
        aviso = new TextView(this);
        aviso.setTextColor(Color.parseColor("#8E8E95"));
        aviso.setTextSize(14);
        aviso.setPadding(48, 48, 48, 48);
        aviso.setText("Carregando os fluxos…");
        aviso.setOnClickListener(v -> carregar());
        raiz.addView(web, new FrameLayout.LayoutParams(-1, -1));
        raiz.addView(aviso, new FrameLayout.LayoutParams(-1, -2));
        setContentView(raiz);
        carregar();
    }

    private void mostrarAviso(String t) {
        aviso.setText(t + "\n\nToque aqui para tentar de novo.");
        aviso.setVisibility(View.VISIBLE);
    }

    private void carregar() {
        aviso.setVisibility(View.VISIBLE);
        new Thread(() -> {
            String tok;
            try { tok = Cerebro.token(this); } catch (Exception e) { tok = null; }
            final String t = tok;
            runOnUiThread(() -> {
                if (t == null) { mostrarAviso("Não consegui falar com o cérebro da Gota."); return; }
                String sv = getIntent().getStringExtra("servidor");
                web.loadUrl("http://127.0.0.1:" + Linux.PORTA + "/app/fluxos.html#t=" + Uri.encode(t)
                        + (sv != null && !sv.isEmpty() && !sv.equals("local") ? "&servidor=" + Uri.encode(sv) : ""));
            });
        }).start();
    }

    @Override
    public void onBackPressed() {
        // o editor trata o "voltar" (fecha o editor, menus e painéis); só sai quando já está na lista
        web.evaluateJavascript("(window.gotaVoltar && window.gotaVoltar()) ? 'sim' : 'nao'", r -> {
            if (r == null || !r.contains("sim")) FluxosActivity.super.onBackPressed();
        });
    }

    @Override
    protected void onDestroy() {
        if (web != null) { web.destroy(); web = null; }
        super.onDestroy();
    }
}

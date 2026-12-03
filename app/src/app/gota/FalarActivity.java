package app.gota;

import android.Manifest;
import android.app.Activity;
import android.app.KeyguardManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.speech.tts.TextToSpeech;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.Locale;

/**
 * "Falar com a Gota": abre por cima de tudo, inclusive da tela bloqueada (botão rápido, botão lateral, ícone).
 * Com o celular bloqueado, a Gota fica no modo seguro (sem Mãos, mensagens, agenda nem dados pessoais).
 */
public class FalarActivity extends Activity {
    private final Handler h = new Handler(Looper.getMainLooper());
    private GotaView gota;
    private TextView status, resposta, botaoChat;
    private SpeechRecognizer ouvido;
    private TextToSpeech tts;
    private boolean ocupado, temAcoes;

    private int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        setShowWhenLocked(true);
        setTurnScreenOn(true);
        getWindow().setStatusBarColor(0xFF171719);
        getWindow().setNavigationBarColor(0xFF171719);
        boolean simples = Cerebro.prefs(this).getBoolean("simples", false);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        col.setBackgroundColor(0xFF171719);
        col.setPadding(dp(24), dp(48), dp(24), dp(24));
        gota = new GotaView(this);
        gota.setCor(Gota.cores("azul"));
        gota.setEstado(GotaView.PARADO);
        col.addView(gota, new LinearLayout.LayoutParams(dp(130), dp(130)));
        status = texto("", simples ? 22 : 18, Color.WHITE);
        col.addView(status);
        resposta = texto("", simples ? 22 : 17, 0xFFDDE3F0);
        resposta.setGravity(Gravity.START);
        ScrollView sv = new ScrollView(this);
        sv.addView(resposta);
        LinearLayout.LayoutParams ls = new LinearLayout.LayoutParams(-1, 0, 1);
        ls.topMargin = dp(16);
        col.addView(sv, ls);
        LinearLayout bts = new LinearLayout(this);
        bts.setGravity(Gravity.CENTER);
        bts.addView(botao("🎤 Falar", this::ouvir));
        botaoChat = botao("💬 Abrir o chat", this::abrirChat);
        bts.addView(botaoChat);
        bts.addView(botao("Fechar", this::finish));
        col.addView(bts);
        // não deixa os botões ficarem embaixo da barra de navegação / do relógio
        col.setOnApplyWindowInsetsListener((v, ins) -> {
            android.graphics.Insets bs = ins.getInsets(android.view.WindowInsets.Type.systemBars());
            v.setPadding(dp(24) + bs.left, dp(48) + bs.top, dp(24) + bs.right, dp(24) + bs.bottom);
            return android.view.WindowInsets.CONSUMED;
        });
        setContentView(col);
        h.postDelayed(this::ouvir, 350);
    }

    private TextView texto(String s, float tam, int cor) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(tam);
        t.setTextColor(cor);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, dp(10), 0, 0);
        return t;
    }

    private TextView botao(String s, Runnable acao) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(16);
        t.setTextColor(Color.WHITE);
        GradientDrawable g = new GradientDrawable();
        g.setColor(0xFF2A3045);
        g.setCornerRadius(dp(22));
        t.setBackground(g);
        t.setPadding(dp(16), dp(12), dp(16), dp(12));
        t.setOnClickListener(v -> acao.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.setMargins(dp(5), dp(10), dp(5), 0);
        t.setLayoutParams(lp);
        return t;
    }

    private boolean bloqueado() { return getSystemService(KeyguardManager.class).isKeyguardLocked(); }

    private void ouvir() {
        if (ocupado) return;
        if (tts != null) tts.stop();
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            status.setText("Permita o microfone no app da Gota para falar comigo.");
            return;
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) { status.setText("O reconhecimento de voz não está disponível."); return; }
        if (ouvido == null) ouvido = SpeechRecognizer.createSpeechRecognizer(this);
        ouvido.setRecognitionListener(new RecognitionListener() {
            @Override public void onReadyForSpeech(Bundle b) { gota.setEstado(GotaView.OUVINDO); status.setText("🎙️ Pode falar…"); }
            @Override public void onBeginningOfSpeech() {}
            @Override public void onRmsChanged(float v) {}
            @Override public void onBufferReceived(byte[] b) {}
            @Override public void onEndOfSpeech() { gota.setEstado(GotaView.PENSANDO); }
            @Override public void onError(int e) { gota.setEstado(GotaView.PARADO); status.setText("Não entendi. Toque em 🎤 Falar."); }
            @Override public void onResults(Bundle b) {
                ArrayList<String> l = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                if (l == null || l.isEmpty()) { gota.setEstado(GotaView.PARADO); status.setText("Não entendi. Toque em 🎤 Falar."); return; }
                perguntar(l.get(0));
            }
            @Override public void onPartialResults(Bundle b) {}
            @Override public void onEvent(int t, Bundle b) {}
        });
        Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "pt-BR");
        ouvido.startListening(i);
    }

    private void perguntar(String texto) {
        ocupado = true;
        gota.setEstado(GotaView.PENSANDO);
        status.setText("“" + texto + "”");
        resposta.setText("pensando…");
        FloatService.garantir(this);
        tentar(texto, 0);
    }

    private void tentar(String texto, int n) {
        boolean foi = FloatService.falarDeFora(texto, bloqueado(), r -> h.post(() -> mostrar(r)));
        if (foi) return;
        if (n < 8) { h.postDelayed(() -> tentar(texto, n + 1), 700); return; }
        mostrar("A gota está desligada. Abra o app da Gota e ligue as gotas.");
    }

    private void mostrar(String r) {
        if (isFinishing()) return;
        ocupado = false;
        temAcoes = !Acoes.extrair(r).isEmpty();
        String limpo = Acoes.semAcoes(r);
        resposta.setText(limpo + (temAcoes ? "\n\n👉 Preparei um botão: toque em 💬 Abrir o chat." : ""));
        gota.setEstado(GotaView.FALANDO);
        h.postDelayed(() -> gota.setEstado(GotaView.FELIZ), 3000);
        if (tts == null) tts = new TextToSpeech(this, st -> { if (st == TextToSpeech.SUCCESS) { tts.setLanguage(new Locale("pt", "BR")); tts.speak(limpo, TextToSpeech.QUEUE_FLUSH, null, "f"); } });
        else tts.speak(limpo, TextToSpeech.QUEUE_FLUSH, null, "f");
    }

    /** O chat (e os botões de ação) só abrem com o celular desbloqueado. */
    private void abrirChat() {
        Runnable abrir = () -> {
            startForegroundService(new Intent(this, FloatService.class).setAction("ABRIR"));
            finish();
        };
        if (!bloqueado()) { abrir.run(); return; }
        getSystemService(KeyguardManager.class).requestDismissKeyguard(this, new KeyguardManager.KeyguardDismissCallback() {
            @Override public void onDismissSucceeded() { abrir.run(); }
        });
    }

    @Override
    protected void onDestroy() {
        if (ouvido != null) ouvido.destroy();
        if (tts != null) tts.shutdown();
        super.onDestroy();
    }
}

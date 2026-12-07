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
    private TextView status, resposta;
    private android.view.View botaoChat;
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
        // a mesma gota que responde (a do chat do dock): cor, roupinha e forma dela, não uma gota azul genérica
        Gota g = gotaQueResponde();
        gotaId = g.id;
        gota.setCor(Gota.cores(g.cor));
        gota.setRoupa(g.roupaEfetiva());
        if (!g.forma.isEmpty()) gota.setForma(g.forma);
        gota.setEstado(GotaView.PARADO);
        col.addView(gota, new LinearLayout.LayoutParams(dp(130), dp(130)));
        status = texto("", simples ? 22 : 18, Color.WHITE);
        col.addView(status);
        resposta = texto("", simples ? 22 : 17, Ui.TEXTO);
        resposta.setGravity(Gravity.START);
        ScrollView sv = new ScrollView(this);
        sv.addView(resposta);
        LinearLayout.LayoutParams ls = new LinearLayout.LayoutParams(-1, 0, 1);
        ls.topMargin = dp(16);
        col.addView(sv, ls);
        LinearLayout bts = new LinearLayout(this);
        bts.setGravity(Gravity.CENTER);
        bts.setBaselineAligned(false);
        bts.setPadding(0, dp(10), 0, 0);
        // padrão do PC: principal claro (Falar), secundário com contorno (Abrir o chat), Fechar só texto; ícones de traço, sem emoji
        LinearLayout falar = botao("Falar", Icone.MIC, 0, this::ouvir);
        LinearLayout chat = botao("Abrir o chat", Icone.CHAT, 1, this::abrirChat);
        botaoChat = chat;
        LinearLayout fechar = botao("Fechar", -1, 2, this::finish);
        if (getResources().getConfiguration().screenWidthDp < 600) {
            // celular: os três lado a lado mal cabiam (e passavam da tela com letra grande); Falar e Abrir o chat dividem a
            // largura e o Fechar vai embaixo, só texto
            for (LinearLayout bt : new LinearLayout[]{falar, chat}) {
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(48), 1);
                lp.setMargins(bt == falar ? 0 : dp(8), 0, 0, 0);
                bts.addView(bt, lp);
            }
            col.addView(bts, new LinearLayout.LayoutParams(-1, -2));
            col.addView(fechar, new LinearLayout.LayoutParams(-1, dp(48)));
        } else {
            bts.addView(falar);
            bts.addView(chat);
            bts.addView(fechar);
            col.addView(bts);
        }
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

    /** tipo 0 = principal (claro), 1 = secundário (contorno), 2 = só texto. icone -1 = sem ícone. */
    private LinearLayout botao(String s, int icone, int tipo, Runnable acao) {
        LinearLayout b = new LinearLayout(this);
        b.setGravity(Gravity.CENTER);
        int cor = tipo == 0 ? Ui.ESCURO : tipo == 1 ? Ui.TEXTO : Ui.TEXTO_2;
        if (icone >= 0) {
            Icone ic = new Icone(this, icone, cor);
            LinearLayout.LayoutParams li = new LinearLayout.LayoutParams(dp(icone == Icone.MIC ? 30 : 22), dp(icone == Icone.MIC ? 30 : 22));
            li.rightMargin = dp(icone == Icone.MIC ? 2 : 6);
            b.addView(ic, li);
        }
        TextView t = Ui.texto(this, s, 15, true, cor);
        b.addView(t);
        GradientDrawable g = Ui.fundo(this, tipo == 0 ? Ui.CLARO : 0x00000000, 10);
        if (tipo == 1) g.setStroke(Math.max(1, dp(1)), 0x33FFFFFF);
        b.setBackground(new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(tipo == 0 ? 0x22000000 : 0x1FFFFFFF), g, Ui.fundo(this, Color.WHITE, 10)));
        b.setPadding(dp(icone >= 0 ? 14 : 16), 0, dp(16), 0);
        b.setOnClickListener(v -> acao.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, dp(48));
        lp.setMargins(dp(5), 0, dp(5), 0);
        b.setLayoutParams(lp);
        return b;
    }

    private String gotaId = "";

    /** Igual ao FloatService.bolhaTerminal: a primeira gota daqui do Claude; senão, a primeira daqui. */
    private Gota gotaQueResponde() {
        Gota prim = null;
        try {
            org.json.JSONArray a = new org.json.JSONArray(Cerebro.prefs(this).getString("gotas", "[]"));
            for (int i = 0; i < a.length(); i++) {
                Gota g = Gota.de(a.getJSONObject(i));
                if (prim == null) prim = g;
                if (g.provedor.equals("claude")) return g;
            }
        } catch (Exception ignored) {}
        return prim != null ? prim : new Gota();
    }

    /** O motivo de verdade quando o reconhecimento de voz falha (antes era sempre "Não entendi"). */
    static String erroVoz(int e) {
        switch (e) {
            case SpeechRecognizer.ERROR_NO_MATCH:
            case SpeechRecognizer.ERROR_SPEECH_TIMEOUT: return "Não ouvi nada. Fale mais perto do celular.";
            case SpeechRecognizer.ERROR_NETWORK:
            case SpeechRecognizer.ERROR_NETWORK_TIMEOUT:
            case SpeechRecognizer.ERROR_SERVER:
            case SpeechRecognizer.ERROR_SERVER_DISCONNECTED: return "Sem internet para entender a voz. Tente de novo.";
            case SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS: return "Permita o microfone no app da Gota.";
            case SpeechRecognizer.ERROR_RECOGNIZER_BUSY: return "O microfone está ocupado. Tente de novo em instantes.";
            case SpeechRecognizer.ERROR_AUDIO: return "Não consegui usar o microfone. Tente de novo.";
            case SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED:
            case SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE: return "O reconhecimento de voz em português não está disponível neste celular.";
            case SpeechRecognizer.ERROR_TOO_MANY_REQUESTS: return "Muitos pedidos seguidos. Espere um pouco e tente de novo.";
            default: return "Não entendi. Tente de novo.";
        }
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
            @Override public void onReadyForSpeech(Bundle b) { gota.setEstado(GotaView.OUVINDO); status.setText("Pode falar…"); }
            @Override public void onBeginningOfSpeech() {}
            @Override public void onRmsChanged(float v) {}
            @Override public void onBufferReceived(byte[] b) {}
            @Override public void onEndOfSpeech() { gota.setEstado(GotaView.PENSANDO); }
            @Override public void onError(int e) {
                gota.setEstado(GotaView.PARADO);
                if (e != SpeechRecognizer.ERROR_CLIENT) status.setText(erroVoz(e) + " Toque em Falar.");
            }
            @Override public void onResults(Bundle b) {
                ArrayList<String> l = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                if (l == null || l.isEmpty()) { gota.setEstado(GotaView.PARADO); status.setText("Não entendi. Toque em Falar."); return; }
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
        String limpo = Md.plano(Acoes.semAcoes(r));
        resposta.setText(limpo + (temAcoes ? "\n\nPreparei um botão: toque em Abrir o chat." : ""));
        gota.setEstado(GotaView.FALANDO);
        h.postDelayed(() -> gota.setEstado(GotaView.FELIZ), 3000);
        if (tts == null) tts = new TextToSpeech(this, st -> { if (st == TextToSpeech.SUCCESS) { tts.setLanguage(new Locale("pt", "BR")); tts.speak(limpo, TextToSpeech.QUEUE_FLUSH, null, "f"); } });
        else tts.speak(limpo, TextToSpeech.QUEUE_FLUSH, null, "f");
    }

    /** O chat (e os botões de ação) só abrem com o celular desbloqueado. */
    private void abrirChat() {
        Runnable abrir = () -> {
            startForegroundService(new Intent(this, FloatService.class).setAction("ABRIR").putExtra("gota", gotaId));
            finish();
        };
        if (!bloqueado()) { abrir.run(); return; }
        // celular bloqueado: pede o desbloqueio (digital, rosto ou PIN) e só então abre o chat
        status.setText("Desbloqueie o celular para abrir o chat.");
        if (tts != null) tts.stop();
        getSystemService(KeyguardManager.class).requestDismissKeyguard(this, new KeyguardManager.KeyguardDismissCallback() {
            @Override public void onDismissSucceeded() { abrir.run(); }
            @Override public void onDismissCancelled() { status.setText("O chat abre depois de desbloquear. Toque em Abrir o chat de novo."); }
            @Override public void onDismissError() {
                // alguns aparelhos não mostram o desbloqueio por cima: manda para a tela de bloqueio e abre o chat quando destravar
                status.setText("Desbloqueie o celular: o chat abre em seguida.");
                abrirDepoisDeDesbloquear(abrir);
            }
        });
    }

    private android.content.BroadcastReceiver aoDesbloquear;

    private void abrirDepoisDeDesbloquear(Runnable abrir) {
        if (aoDesbloquear != null) return;
        aoDesbloquear = new android.content.BroadcastReceiver() {
            @Override public void onReceive(android.content.Context c, Intent i) {
                try { unregisterReceiver(this); } catch (Exception ignored) {}
                aoDesbloquear = null;
                abrir.run();
            }
        };
        registerReceiver(aoDesbloquear, new android.content.IntentFilter(Intent.ACTION_USER_PRESENT));
        moveTaskToBack(true);
    }

    @Override
    protected void onDestroy() {
        if (aoDesbloquear != null) { try { unregisterReceiver(aoDesbloquear); } catch (Exception ignored) {} }
        if (ouvido != null) ouvido.destroy();
        if (tts != null) tts.shutdown();
        super.onDestroy();
    }
}

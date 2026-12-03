package app.gota;

import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.inputmethodservice.InputMethodService;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.text.InputType;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.ExtractedText;
import android.view.inputmethod.ExtractedTextRequest;
import android.view.inputmethod.InputConnection;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Teclado da Gota: ditado direto no campo, "pedir à Gota" (ela escreve o texto), melhorar o que já está escrito
 * e colar a última resposta do chat. Para letras, um toque em 🌐 volta ao teclado de sempre.
 * Campos de senha nunca são lidos nem enviados para a IA.
 */
public class Teclado extends InputMethodService {
    private static final int FUNDO = 0xFF171719, TECLA = 0xFF29292D, TEXTO_2 = 0xFF8E8E95;
    private final Handler h = new Handler(Looper.getMainLooper());
    private final ExecutorService rede = Executors.newSingleThreadExecutor();
    private GotaView gota;
    private TextView status, desfazer;
    private SpeechRecognizer ouvido;
    private boolean ocupado;
    private String antes;   // texto do campo antes da última troca (para desfazer)

    private int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    @Override
    public void onCreate() {
        super.onCreate();
        FloatService.garantir(this);
    }

    @Override
    public View onCreateInputView() {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setBackgroundColor(FUNDO);
        col.setPadding(dp(8), dp(6), dp(8), dp(8));

        LinearLayout topo = new LinearLayout(this);
        topo.setGravity(Gravity.CENTER_VERTICAL);
        gota = new GotaView(this);
        gota.setCor(Gota.cores("azul"));
        topo.addView(gota, new LinearLayout.LayoutParams(dp(34), dp(34)));
        status = new TextView(this);
        status.setTextColor(TEXTO_2);
        status.setTextSize(13);
        status.setMaxLines(2);
        status.setPadding(dp(8), 0, dp(8), 0);
        topo.addView(status, new LinearLayout.LayoutParams(0, -2, 1));
        desfazer = tecla("↶ Desfazer", 13, v -> desfazer());
        desfazer.setVisibility(View.GONE);
        topo.addView(desfazer, new LinearLayout.LayoutParams(-2, dp(34)));
        col.addView(topo, new LinearLayout.LayoutParams(-1, -2));

        LinearLayout l1 = linha();
        l1.addView(grande("🎤", "Ditar", v -> ouvir(false)), peso());
        l1.addView(grande("💬", "Pedir à Gota", v -> ouvir(true)), peso());
        col.addView(l1);
        LinearLayout l2 = linha();
        l2.addView(grande("✨", "Melhorar texto", v -> melhorar()), peso());
        l2.addView(grande("📋", "Última resposta", v -> ultimaResposta()), peso());
        col.addView(l2);

        LinearLayout l3 = linha();
        l3.addView(tecla("🌐", 18, v -> trocarTeclado()), new LinearLayout.LayoutParams(dp(56), dp(48)));
        TextView espaco = tecla("espaço", 14, v -> { InputConnection ic = getCurrentInputConnection(); if (ic != null) ic.commitText(" ", 1); });
        LinearLayout.LayoutParams le = new LinearLayout.LayoutParams(0, dp(48), 1);
        le.leftMargin = le.rightMargin = dp(6);
        l3.addView(espaco, le);
        TextView apagar = tecla("⌫", 20, null);
        repetir(apagar);
        l3.addView(apagar, new LinearLayout.LayoutParams(dp(56), dp(48)));
        LinearLayout.LayoutParams lent = new LinearLayout.LayoutParams(dp(56), dp(48));
        lent.leftMargin = dp(6);
        l3.addView(tecla("↵", 20, v -> enter()), lent);
        col.addView(l3);
        return col;
    }

    @Override
    public void onStartInputView(EditorInfo info, boolean restarting) {
        super.onStartInputView(info, restarting);
        if (!restarting) { antes = null; if (desfazer != null) desfazer.setVisibility(View.GONE); }
        if (!ocupado) dizer(senha() ? "Campo de senha: aqui a Gota não lê nada. Toque em 🌐 para digitar." : "Toque em 🎤 para ditar ou 💬 para eu escrever por você.", GotaView.PARADO);
    }

    @Override
    public void onFinishInputView(boolean finishing) {
        if (ouvido != null) ouvido.cancel();
        super.onFinishInputView(finishing);
    }

    @Override
    public void onDestroy() {
        if (ouvido != null) ouvido.destroy();
        rede.shutdownNow();
        super.onDestroy();
    }

    // ----- ações -----

    private void ouvir(boolean pedido) {
        if (ocupado) return;
        if (pedido && senha()) { dizer("Campo de senha: aqui a Gota não escreve.", GotaView.PRECISA); return; }
        if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            dizer("Preciso do microfone: abra o app da Gota e permita.", GotaView.PRECISA);
            try { startActivity(new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); } catch (Exception ignored) {}
            return;
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) { dizer("Este aparelho não tem reconhecimento de voz.", GotaView.PRECISA); return; }
        if (ouvido == null) ouvido = SpeechRecognizer.createSpeechRecognizer(this);
        ocupado = true;
        dizer(pedido ? "Pode pedir… (ex.: \"responde que chego às 8\")" : "Pode falar…", GotaView.OUVINDO);
        ouvido.setRecognitionListener(new RecognitionListener() {
            @Override public void onReadyForSpeech(Bundle b) {}
            @Override public void onBeginningOfSpeech() {}
            @Override public void onRmsChanged(float v) {}
            @Override public void onBufferReceived(byte[] b) {}
            @Override public void onEndOfSpeech() {}
            @Override public void onEvent(int t, Bundle b) {}
            @Override public void onError(int e) {
                ocupado = false;
                dizer(e == SpeechRecognizer.ERROR_NO_MATCH || e == SpeechRecognizer.ERROR_SPEECH_TIMEOUT ? "Não ouvi nada. Toque e fale de novo." : "Não consegui ouvir (erro " + e + ").", GotaView.PRECISA);
            }
            @Override public void onPartialResults(Bundle b) {
                ArrayList<String> l = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                if (l != null && !l.isEmpty() && !l.get(0).isEmpty()) dizer("“" + l.get(0) + "”", GotaView.OUVINDO);
            }
            @Override public void onResults(Bundle b) {
                ArrayList<String> l = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                String t = l == null || l.isEmpty() ? "" : l.get(0).trim();
                ocupado = false;
                if (t.isEmpty()) { dizer("Não ouvi nada. Toque e fale de novo.", GotaView.PRECISA); return; }
                if (pedido) escrever("pedido", t);
                else inserir(t);
            }
        });
        Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "pt-BR");
        i.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
        ouvido.startListening(i);
    }

    private void melhorar() {
        if (ocupado) return;
        if (senha()) { dizer("Campo de senha: aqui a Gota não lê nada.", GotaView.PRECISA); return; }
        if (textoDoCampo().trim().isEmpty()) { dizer("Escreva ou dite algo primeiro; aí eu melhoro.", GotaView.PRECISA); return; }
        escrever("melhorar", "");
    }

    /** Pede o texto ao cérebro e troca o conteúdo do campo (dá para desfazer). */
    private void escrever(String modo, String pedido) {
        ocupado = true;
        String campo = textoDoCampo();
        dizer(modo.equals("melhorar") ? "Melhorando o texto…" : "Escrevendo: “" + pedido + "”", GotaView.PENSANDO);
        rede.submit(() -> {
            String t = null, erro = null;
            try {
                JSONObject r = Cerebro.chamar(this, "/escrever", new JSONObject().put("modo", modo).put("pedido", pedido).put("campo", campo), 240000, null);
                t = r.optString("texto", null);
                if (t == null || t.isEmpty()) erro = r.optString("erro", "não veio texto");
            } catch (Exception e) { erro = e.getMessage(); }
            final String fim = t, err = erro;
            h.post(() -> {
                ocupado = false;
                if (fim == null) { dizer("Não consegui: " + err, GotaView.PRECISA); return; }
                trocarCampo(campo, fim);
                dizer(modo.equals("melhorar") ? "Pronto, melhorei. Confira antes de enviar." : "Pronto! Confira antes de enviar.", GotaView.FELIZ);
            });
        });
    }

    private void ultimaResposta() {
        if (senha()) { dizer("Campo de senha: aqui a Gota não escreve.", GotaView.PRECISA); return; }
        String ultima = null;
        try {
            JSONArray hs = new JSONArray(new String(java.nio.file.Files.readAllBytes(new java.io.File(getFilesDir(), "historico-gota.json").toPath()), "UTF-8"));
            for (int i = hs.length() - 1; i >= 0 && ultima == null; i--) {
                JSONObject o = hs.getJSONObject(i);
                if (!o.optBoolean("eu")) ultima = Acoes.semAcoes(o.optString("t"));
            }
        } catch (Exception ignored) {}
        if (ultima == null || ultima.isEmpty()) { dizer("Ainda não tem resposta no chat da Gota.", GotaView.PRECISA); return; }
        inserir(ultima);
    }

    // ----- campo de texto -----

    private boolean senha() {
        EditorInfo e = getCurrentInputEditorInfo();
        if (e == null) return false;
        int cls = e.inputType & InputType.TYPE_MASK_CLASS, v = e.inputType & InputType.TYPE_MASK_VARIATION;
        return (cls == InputType.TYPE_CLASS_TEXT && (v == InputType.TYPE_TEXT_VARIATION_PASSWORD || v == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD
                || v == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD)) || (cls == InputType.TYPE_CLASS_NUMBER && v == InputType.TYPE_NUMBER_VARIATION_PASSWORD);
    }

    private String textoDoCampo() {
        InputConnection ic = getCurrentInputConnection();
        if (ic == null) return "";
        ExtractedText et = ic.getExtractedText(new ExtractedTextRequest(), 0);
        if (et != null && et.text != null) return et.text.toString();
        CharSequence a = ic.getTextBeforeCursor(8000, 0), d = ic.getTextAfterCursor(8000, 0);
        return (a == null ? "" : a.toString()) + (d == null ? "" : d.toString());
    }

    private void inserir(String t) {
        InputConnection ic = getCurrentInputConnection();
        if (ic == null) return;
        CharSequence a = ic.getTextBeforeCursor(1, 0);
        boolean espaco = a != null && a.length() > 0 && !Character.isWhitespace(a.charAt(0));
        ic.commitText((espaco ? " " : "") + t, 1);
        dizer("Escrevi no campo. Toque em 🎤 para continuar.", GotaView.FELIZ);
    }

    private void trocarCampo(String velho, String novo) {
        InputConnection ic = getCurrentInputConnection();
        if (ic == null) return;
        antes = velho;
        ic.beginBatchEdit();
        ic.setSelection(0, textoDoCampo().length());
        ic.commitText(novo, 1);
        ic.endBatchEdit();
        desfazer.setVisibility(View.VISIBLE);
    }

    private void desfazer() {
        if (antes == null) return;
        String v = antes;
        trocarCampo(null, v);
        antes = null;
        desfazer.setVisibility(View.GONE);
        dizer("Voltei o texto de antes.", GotaView.PARADO);
    }

    private void enter() {
        InputConnection ic = getCurrentInputConnection();
        if (ic == null) return;
        EditorInfo e = getCurrentInputEditorInfo();
        int acao = e == null ? EditorInfo.IME_ACTION_NONE : e.imeOptions & EditorInfo.IME_MASK_ACTION;
        boolean multilinha = e != null && (e.inputType & InputType.TYPE_TEXT_FLAG_MULTI_LINE) != 0;
        if (!multilinha && acao != EditorInfo.IME_ACTION_NONE && acao != EditorInfo.IME_ACTION_UNSPECIFIED
                && (e.imeOptions & EditorInfo.IME_FLAG_NO_ENTER_ACTION) == 0) ic.performEditorAction(acao);
        else sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER);
    }

    private void trocarTeclado() {
        if (!switchToPreviousInputMethod())
            getSystemService(android.view.inputmethod.InputMethodManager.class).showInputMethodPicker();
    }

    // ----- visual -----

    private void dizer(String s, int estado) {
        if (status != null) status.setText(s);
        if (gota != null) gota.setEstado(estado);
    }

    private LinearLayout linha() {
        LinearLayout l = new LinearLayout(this);
        l.setPadding(0, dp(6), 0, 0);
        return l;
    }

    private LinearLayout.LayoutParams peso() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(58), 1);
        lp.leftMargin = lp.rightMargin = dp(3);
        return lp;
    }

    private TextView grande(String icone, String rotulo, View.OnClickListener ok) {
        TextView t = tecla(icone + "  " + rotulo, 15, ok);
        t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        GradientDrawable d = new GradientDrawable();   // tecla principal clara, como os botões principais da janela do PC
        d.setColor(Ui.CLARO);
        d.setCornerRadius(dp(10));
        t.setBackground(d);
        t.setTextColor(Ui.ESCURO);
        return t;
    }

    private TextView tecla(String s, float tam, View.OnClickListener ok) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextColor(Color.WHITE);
        t.setTextSize(tam);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(10), 0, dp(10), 0);
        GradientDrawable d = new GradientDrawable();
        d.setColor(TECLA);
        d.setCornerRadius(dp(10));
        t.setBackground(d);
        if (ok != null) t.setOnClickListener(v -> { v.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP); ok.onClick(v); });
        return t;
    }

    /** ⌫ que repete enquanto o dedo estiver em cima. */
    private void repetir(View v) {
        Runnable apaga = new Runnable() {
            @Override public void run() { sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL); h.postDelayed(this, 70); }
        };
        v.setOnTouchListener((x, ev) -> {
            if (ev.getAction() == MotionEvent.ACTION_DOWN) {
                x.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP);
                sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL);
                h.postDelayed(apaga, 450);
            } else if (ev.getAction() == MotionEvent.ACTION_UP || ev.getAction() == MotionEvent.ACTION_CANCEL) h.removeCallbacks(apaga);
            return true;
        });
    }
}

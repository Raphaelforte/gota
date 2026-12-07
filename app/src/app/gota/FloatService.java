package app.gota;

import android.Manifest;
import android.animation.ValueAnimator;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.BatteryManager;
import android.os.SystemClock;
import android.widget.HorizontalScrollView;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.hardware.display.DisplayManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.speech.tts.TextToSpeech;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Display;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.PathInterpolator;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.JSONArray;
import org.json.JSONObject;

/** Mantém as gotas na tela (encaixadas na lateral quando minimizadas) e cuida das janelas de conversa. */
public class FloatService extends Service {
    static boolean rodando = false;

    private static final int FUNDO_1 = 0xFF1E1E21, FUNDO_2 = 0xFF171719, BOLHA_ELE = 0xFF29292D, CAMPO = 0xFF232326;
    private static final int TEXTO_2 = 0xFF8E8E95;

    private final Handler h = new Handler(Looper.getMainLooper());
    private final ExecutorService rede = Executors.newCachedThreadPool();
    private final Map<String, Bolha> bolhas = new LinkedHashMap<>();
    private WindowManager wm;
    private Context tela;
    private SharedPreferences prefs;
    private int telaAtual = 0;
    private DisplayManager.DisplayListener ouvinteTelas;
    private boolean falar = false;
    private TextToSpeech tts;
    private SpeechRecognizer ouvido;
    private int nivelBateria = -1;
    private boolean carregando = false, avisouBateria = false;
    private long ultimoWidget = 0;
    private BroadcastReceiver bateria;
    private final Runnable relogio = new Runnable() { @Override public void run() { aplicarHumor(); cuidarDoCerebro(); avisarCompromissos(); atualizarDock(); h.postDelayed(this, 60000); } };
    /** Forma do bonequinho de cada gota daqui (id → forma; o Gota.java ainda não guarda a forma). */
    private final Map<String, String> formas = new java.util.HashMap<>();
    private static final int MAX_DOCK = 6;   // mais gotas que isso ficam só no app
    private String pedida;   // gota de outro aparelho aberta pela lista (servidor/gota)

    static final String EXPLICAR = "O que é isso na tela? Explique em palavras simples o que aparece e o que eu posso fazer. "
            + "Se tiver qualquer sinal de golpe, me avise primeiro.";

    private final java.util.Set<String> avisados = new java.util.HashSet<>();

    /** Gota proativa: avisa ~15 min antes dos compromissos da agenda (só com a chave ligada e a permissão da agenda). */
    private void avisarCompromissos() {
        if (!prefs.getBoolean("proativa", false) || !Aparelho.pode(this, Manifest.permission.READ_CALENDAR)) return;
        rede.submit(() -> {
            for (String[] ev : Aparelho.proximos(this, 16)) {
                if (!avisados.add(ev[0])) continue;
                h.post(() -> {
                    Bolha t = bolhaTerminal();
                    String msg = ev[1] + " " + ev[2] + (ev[3].isEmpty() ? "" : " · " + ev[3]);
                    if (t != null) t.etiqueta(msg, 12000);
                    Pulso.aviso(this, 300 + Math.abs(ev[0].hashCode() % 500), "Daqui a pouco", msg, null);
                });
            }
            if (avisados.size() > 300) avisados.clear();
        });
    }

    /** Chamado pela tela "Falar com a Gota" (inclusive com o celular bloqueado). */
    static boolean falarDeFora(String texto, boolean bloqueado, java.util.function.Consumer<String> depois) {
        FloatService s = instancia;
        if (s == null) return false;
        s.h.post(() -> {
            Bolha b = s.bolhaTerminal();
            if (b == null) { depois.accept("A gota está desligada. Abra o app da Gota."); return; }
            if (b.painel == null) b.construirPainel();
            JSONObject x = new JSONObject();
            try { if (bloqueado) x.put("bloqueado", true); } catch (Exception ignored) {}
            b.enviarTexto(texto, texto, x, depois);
        });
        return true;
    }
    private android.net.ConnectivityManager.NetworkCallback redeCallback;

    private long ultimaChecagem = 0;

    /** Mantém o cérebro ligado (religa se cair) e procura atualizações a cada 6 horas. */
    private void cuidarDoCerebro() {
        Sincronia.talvezAutomatico(this, false);   // Conta Gota: a cada 30 min enquanto o serviço roda
        new Thread(() -> {
            Linux.ligarCerebro(this);
            long ag = System.currentTimeMillis();
            if (ag - ultimaChecagem > 6 * 3600_000L) { ultimaChecagem = ag; Atualizador.verificar(this); }
        }, "cuidador").start();
    }

    private int dp(float v) { return Math.round(v * (tela != null ? tela : this).getResources().getDisplayMetrics().density); }
    /** Tamanho do dock (Configurações › Dock › Tamanho, 70–140%). */
    private float escalaDock() { return Math.max(70, Math.min(140, prefs != null ? prefs.getInt("dock_tamanho", 100) : 100)) / 100f; }
    private int tamGota() { return Math.round(dp(74) * escalaDock()); }
    private int largEncaixe() { return Math.round(tamGota() * 0.56f); }
    private Rect limites() { return wm.getCurrentWindowMetrics().getBounds(); }

    @Override public IBinder onBind(Intent i) { return null; }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        prefs = Cerebro.prefs(this);
        String acao = intent != null ? intent.getAction() : null;
        if ("PARAR".equals(acao)) {
            prefs.edit().putBoolean("ligado", false).apply();
            stopSelf();
            return START_NOT_STICKY;
        }
        if (!rodando) {
            primeiroPlano();
            rodando = true;
            falar = prefs.getBoolean("falar", false);
            ouvinteTelas = new DisplayManager.DisplayListener() {
                @Override public void onDisplayAdded(int id) {}
                @Override public void onDisplayChanged(int id) {}
                @Override public void onDisplayRemoved(int id) {
                    if (id == telaAtual) {
                        prefs.edit().putInt("tela", Display.DEFAULT_DISPLAY).apply();
                        h.post(() -> mostrarNaTela(Display.DEFAULT_DISPLAY));
                    }
                }
            };
            getSystemService(DisplayManager.class).registerDisplayListener(ouvinteTelas, h);
            bateria = new BroadcastReceiver() {
                @Override public void onReceive(Context c, Intent i) {
                    int sc = Math.max(1, i.getIntExtra(BatteryManager.EXTRA_SCALE, 100));
                    nivelBateria = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) * 100 / sc;
                    int st = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
                    carregando = st == BatteryManager.BATTERY_STATUS_CHARGING || st == BatteryManager.BATTERY_STATUS_FULL;
                    aplicarHumor();
                }
            };
            registerReceiver(bateria, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            h.postDelayed(relogio, 60000);
            cuidarDoCerebro();
            new Thread(this::ouvirEventos, "eventos").start();
            prefs.registerOnSharedPreferenceChangeListener(ouvintePrefs);   // Configurações › Dock aplicadas na hora
            acompanharApp(getApplication());
            appNaFrente = telasAbertas > 0;
        }
        if (("ANEXO".equals(acao) || "ABRIR".equals(acao) || "REUNIAO".equals(acao) || "PULSO".equals(acao) || "CODIGO".equals(acao)) && intent != null) {
            if (wm == null) mostrarNaTela(intent.getIntExtra("tela", prefs.getInt("tela", 0)));
            final Intent it = intent;
            h.postDelayed(() -> tratar(it), 120);
            return START_STICKY;
        }
        if ("RECARREGAR".equals(acao) && wm != null) {
            carregarGotas();
            return START_STICKY;
        }
        int id = intent != null ? intent.getIntExtra("tela", prefs.getInt("tela", 0)) : prefs.getInt("tela", 0);
        prefs.edit().putInt("tela", id).apply();
        mostrarNaTela(id);
        return START_STICKY;
    }

    static volatile FloatService instancia;

    /** Liga/desliga a gota falar as respostas em voz alta (o modo simples liga). */
    static void definirFala(android.content.Context c, boolean v) {
        Cerebro.prefs(c).edit().putBoolean("falar", v).apply();
        FloatService s = instancia;
        if (s != null) s.falar = v;
    }

    /** Rede de segurança: se a gota estava ligada mas o serviço não está rodando (ex.: o Android não avisou da
     *  atualização do app), liga de novo. Chamado ao abrir o app e o teclado. */
    static void garantir(android.content.Context c) {
        if (instancia != null || !Cerebro.prefs(c).getBoolean("ligado", false) || !android.provider.Settings.canDrawOverlays(c)) return;
        try { c.startForegroundService(new Intent(c, FloatService.class)); } catch (Exception e) { Log.escrever(c, "gota não voltou: " + e); }
    }
    private Notification aviso;

    /** O Android exige um serviço do tipo "captura de tela" ativo enquanto o print é tirado. */
    static boolean modoCaptura(boolean ligar) {
        FloatService s = instancia;
        if (s == null || s.aviso == null) return false;
        try {
            s.startForeground(1, s.aviso, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                    | (ligar ? ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION : 0));
            return true;
        } catch (Exception e) { return false; }
    }

    private void primeiroPlano() {
        instancia = this;
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel("robo", "Gotas na tela", NotificationManager.IMPORTANCE_MIN));
        PendingIntent abrir = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        PendingIntent parar = PendingIntent.getService(this, 1, new Intent(this, FloatService.class).setAction("PARAR"), PendingIntent.FLAG_IMMUTABLE);
        Notification n = new Notification.Builder(this, "robo")
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle("As gotas estão na tela")
                .setContentText("Toque para configurar as gotas")
                .setContentIntent(abrir)
                .addAction(new Notification.Action.Builder(null, "Teclado", PendingIntent.getActivity(this, 2,
                        new Intent(this, TrocarTeclado.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE)).build())
                .addAction(new Notification.Action.Builder(null, "Dock", PendingIntent.getActivity(this, 3,
                        new Intent(this, DockActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE)).build())
                .addAction(new Notification.Action.Builder(null, "Desligar", parar).build())
                .setOngoing(true)
                .build();
        aviso = n;
        startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        if (prefs.getBoolean("relogio", false)) Pulso.convite(this, true);
    }

    private void mostrarNaTela(int id) {
        if (wm != null) tirarAbaDock();
        dockOculto = false;
        for (Bolha b : bolhas.values()) b.remover();
        bolhas.clear();
        DisplayManager dm = getSystemService(DisplayManager.class);
        Display d = dm.getDisplay(id);
        if (d == null) d = dm.getDisplay(Display.DEFAULT_DISPLAY);
        telaAtual = d.getDisplayId();
        tela = createDisplayContext(d).createWindowContext(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, null);
        wm = tela.getSystemService(WindowManager.class);
        // mostra logo as gotas da última vez (sem esperar o cérebro) e depois atualiza
        aplicar(gotasSalvas());
        carregarGotas();
        cutucar();
    }

    private List<Gota> gotasSalvas() {
        List<Gota> l = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(prefs.getString("gotas", "[]"));
            for (int i = 0; i < a.length(); i++) { JSONObject o = a.getJSONObject(i); l.add(Gota.de(o)); formas.put(o.optString("id"), o.optString("forma", "gota")); }
        } catch (Exception ignored) {}
        if (l.isEmpty()) { Gota g = new Gota(); g.id = "gota"; l.add(g); }
        return l;
    }

    private void carregarGotas() {
        rede.submit(() -> {
            try {
                JSONObject r = Cerebro.chamar(this, "/gotas", new JSONObject(), 15000, null);
                JSONArray a = r.getJSONArray("gotas");
                prefs.edit().putString("gotas", a.toString()).apply();
                List<Gota> l = new ArrayList<>();
                Map<String, String> fs = new java.util.HashMap<>();
                for (int i = 0; i < a.length(); i++) { JSONObject o = a.getJSONObject(i); l.add(Gota.de(o)); fs.put(o.optString("id"), o.optString("forma", "gota")); }
                h.post(() -> { formas.putAll(fs); aplicar(l); GotaWidget.atualizar(this, null); atualizarDock(); });
                JSONObject pl = Cerebro.chamar(this, "/pilulas", new JSONObject(), 15000, null);
                prefs.edit().putString("pilulas", pl.getJSONArray("pilulas").toString()).apply();
                h.post(() -> { for (Bolha b : bolhas.values()) b.montarPilulas(); });
            } catch (Exception ignored) {}
        });
    }

    private Bolha bolhaTerminal() {
        for (Bolha b : bolhas.values()) if (!b.remota() && b.g.provedor.equals("claude")) return b;
        for (Bolha b : bolhas.values()) if (!b.remota()) return b;
        return null;
    }

    /** Pedidos vindos de fora: arquivo compartilhado, abrir pelo widget/notificação, gravação de reunião. */
    private void tratar(Intent it) {
        String acao = it.getAction();
        if ("REUNIAO".equals(acao)) {
            String est = it.getStringExtra("estado");
            for (Bolha b : bolhas.values()) { b.gota.setGravando(GravadorService.gravando); b.montarPilulas(); }
            Bolha t = bolhaTerminal();
            if (t == null) return;
            if ("gravando".equals(est)) t.etiqueta("Gravando a reunião. Para parar, toque em Parar reunião no chat ou na notificação", 7000);
            else if ("enviada".equals(est)) t.etiqueta("Reunião enviada! Aviso quando estiver transcrita", 8000);
            else if ("erro".equals(est)) t.etiqueta("Algo deu errado com a gravação", 6000);
            return;
        }
        Bolha b = bolhas.get(it.getStringExtra("gota"));
        if (b == null && it.getBooleanExtra("exata", false)) {   // aberta pela lista do app: só a gota pedida
            int tent = it.getIntExtra("tentativa", 0);
            String pedida_ = it.getStringExtra("gota") + "";
            if (tent < 50 && pedida_.contains("/")) {   // as dos outros servidores chegam depois (ou acabaram de ser adicionadas)
                if (tent == 0) { pedida = pedida_; atualizarDock(); }   // relê os servidores já, e deixa essa entrar no dock
                it.putExtra("tentativa", tent + 1);
                h.postDelayed(() -> tratar(it), 500);
                return;
            }
            Toast.makeText(this, "Essa gota não está no dock agora (veja Ajustes › Dock e gotinha).", Toast.LENGTH_LONG).show();
            return;
        }
        if (b == null) b = bolhaTerminal();
        if (b == null) return;
        cutucar();
        if ("PULSO".equals(acao)) {   // resposta escrita ou falada no relógio (ou na notificação)
            String tx = it.getStringExtra("texto");
            if (tx == null || tx.trim().isEmpty()) return;
            final Bolha bb = b;
            Pulso.mostrarConversa(this, bb.g, tx.trim(), null);
            if (bb.painel == null) bb.construirPainel();
            JSONObject x = new JSONObject();
            try { x.put("relogio", true); } catch (Exception ignored) {}
            bb.enviarTexto("Relógio: " + tx.trim(), tx.trim(), x, resp -> Pulso.mostrarConversa(this, bb.g, null, Md.plano(Acoes.semAcoes(resp))));
            return;
        }
        if ("CODIGO".equals(acao)) {
            String cod = it.getStringExtra("codigo");
            if (cod != null) {
                b.etiqueta("Chegou o código " + cod + " (copie na notificação)", 10000);
                Pulso.aviso(this, 299, "Código de verificação: " + cod, "Toque em Copiar para colar onde precisar. A Gota não envia esse código para a IA.",
                        new String[]{"Copiar", cod});
            }
            return;
        }
        if ("ANEXO".equals(acao)) {
            ArrayList<String> cs = it.getStringArrayListExtra("caminhos"), ns = it.getStringArrayListExtra("nomes");
            if (cs != null) for (int i = 0; i < cs.size(); i++) b.adicionarAnexo(cs.get(i), ns != null && i < ns.size() ? ns.get(i) : "arquivo");
            String tx = it.getStringExtra("texto");
            if (tx != null && !tx.isEmpty()) { if (b.painel == null) b.construirPainel(); b.campo.setText(tx); }
        }
        b.abrir();
    }

    // ---------- humor (bateria e hora) ----------

    private void aplicarHumor() {
        int hora = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY);
        float sono = (hora >= 23 || hora < 6) ? 0.7f : 0f;
        boolean fraca = !carregando && nivelBateria >= 0 && nivelBateria <= 15;
        if (fraca) sono = Math.max(sono, 0.6f);
        for (Bolha b : bolhas.values()) b.gota.setHumor(sono, carregando);
        if (fraca && !avisouBateria) {
            avisouBateria = true;
            Bolha t = bolhaTerminal();
            if (t != null) t.etiqueta("Bateria em " + nivelBateria + "%… tô ficando com soninho", 6000);
        }
        if (!fraca) avisouBateria = false;
    }

    // ---------- eventos ao vivo (trabalho, aprovações, mensagens) ----------

    private void ouvirEventos() {
        long desde = -1;
        while (rodando) {
            try {
                JSONObject r = Cerebro.chamar(this, "/eventos", new JSONObject().put("desde", desde).put("esperar", 25), 40000, null);
                long seq = r.optLong("seq");
                if (desde >= 0 && seq < desde) { desde = -1; continue; }   // o cérebro reiniciou
                desde = seq;
                JSONArray a = r.optJSONArray("eventos");
                for (int i = 0; a != null && i < a.length(); i++) {
                    JSONObject e = a.getJSONObject(i);
                    h.post(() -> evento(e));
                }
            } catch (Exception e) {
                try { Thread.sleep(15000); } catch (InterruptedException ie) { return; }
            }
        }
    }

    private void evento(JSONObject e) {
        String tipo = e.optString("tipo"), origem = e.optString("origem"), txt = e.optString("texto");
        if (tipo.equals("remoto")) { eventoRemoto(e.optString("servidor"), e.optJSONObject("ev")); return; }
        if (tipo.equals("cofre_pedido")) { avisarPedidoCofre(e, "local"); return; }
        if (tipo.equals("conversa") || tipo.equals("lida")) {   // mensagens novas e "já li" (contador do anel do dock)
            Bolha c = bolhas.get(e.optString("gota"));
            if (c != null) { if (tipo.equals("lida")) c.marcarNaoLidas(0); else c.conversa(e.optJSONObject("msg")); }
            return;
        }
        Bolha b = bolhas.get(e.optString("gota"));
        if (b == null) b = bolhaTerminal();
        if (b == null) return;
        switch (tipo) {
            case "trabalho": b.trabalhando(txt, origem); break;
            case "pronto": b.pronto(txt, origem); break;
            case "aviso":
                b.etiqueta(txt, 9000);
                Sons.tocar(this, R.raw.gota_msg);
                break;
            case "aprovar": b.pedirAprovacao(e); break;
            case "aprovado": for (Bolha x : bolhas.values()) x.aprovacaoResolvida(e.optString("id")); break;
            case "mensagem": b.mensagemAutomatica(e); break;
            case "maos": b.usarMaos(e); break;
        }
    }

    /** Uma gota pediu uma senha/chave: a pessoa digita no Cofre (nunca pelo chat). Toque abre o Cofre daquele servidor. */
    private void avisarPedidoCofre(JSONObject e, String servidor) {
        JSONObject p = e.optJSONObject("pedido");
        if (p == null) return;
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel("gota_cofre", "Cofre (pedidos das gotas)", NotificationManager.IMPORTANCE_HIGH));
        PendingIntent pi = PendingIntent.getActivity(this, p.optString("id").hashCode(),
                new Intent(this, CofreActivity.class).putExtra("servidor", servidor).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification n = new Notification.Builder(this, "gota_cofre")
                .setSmallIcon(android.R.drawable.ic_lock_lock)
                .setContentTitle(p.optString("gota_nome", "Uma gota") + " pede: " + p.optString("titulo"))
                .setContentText("Toque para digitar no Cofre (o valor não passa pelo chat nem pela IA).")
                .setContentIntent(pi).setAutoCancel(true).build();
        nm.notify(700 + Math.abs(p.optString("id").hashCode() % 100), n);
        Sons.tocar(this, R.raw.gota_alerta);
    }

    /** Eventos das gotas dos outros servidores (o cérebro daqui repassa embrulhados no tipo "remoto"). */
    private void eventoRemoto(String sid, JSONObject ev) {
        if (ev == null) return;
        if (ev.optString("tipo").equals("cofre_pedido")) { avisarPedidoCofre(ev, sid); return; }
        Bolha b = bolhas.get(sid + "/" + ev.optString("gota"));
        if (ev.optString("tipo").equals("aprovado")) {   // respondida em qualquer aparelho: some de todos
            for (Bolha x : bolhas.values()) if (sid.equals(x.servidor)) x.aprovacaoResolvida(ev.optString("id"));
            return;
        }
        if (b == null && ev.optString("tipo").equals("aprovar"))   // aprovação do servidor sem gota certa: a primeira de lá
            for (Bolha x : bolhas.values()) if (sid.equals(x.servidor)) { b = x; break; }
        if (b == null) return;
        switch (ev.optString("tipo")) {
            case "aprovar": b.pedirAprovacao(ev); break;
            case "conversa": b.conversa(ev.optJSONObject("msg")); break;
            case "lida": b.marcarNaoLidas(0); break;
            case "trabalho":
                if ("terminal".equals(ev.optString("origem"))) break;
                if (b.gota.getEstado() != GotaView.PRECISA) b.estado(GotaView.PENSANDO);
                if (b.ocupado && !ev.optString("texto").isEmpty()) b.definirStatus(ev.optString("texto"));
                h.removeCallbacks(b.fimTrabalho);
                h.postDelayed(b.fimTrabalho, 120000);
                break;
            case "pronto": if (!b.ocupado && b.gota.getEstado() == GotaView.PENSANDO) b.estado(GotaView.PARADO); break;
        }
    }

    // ---------- dock: com mais de uma gota, elas ficam empilhadas na mesma borda ----------

    private int passoDock() { return Math.round(dp(62) * escalaDock()); }
    private boolean emDock() { return bolhas.size() > 1; }

    /** As daqui primeiro (na ordem do cérebro), depois as dos outros servidores. */
    private List<Bolha> ordemDock() {
        List<Bolha> l = new ArrayList<>(bolhas.values());
        l.sort((a, b) -> Integer.compare(a.ordem, b.ordem));
        return l;
    }

    private int ladoDock() { return ladoDock(prefs); }

    /** dock_lado: "direita" | "esquerda" (versões antigas gravavam 1/-1 como número). */
    static int ladoDock(SharedPreferences p) {
        Object v = p.getAll().get("dock_lado");
        if (v instanceof String) return "esquerda".equals(v) ? -1 : 1;
        if (v instanceof Integer) return (Integer) v < 0 ? -1 : 1;
        Object l = p.getAll().get("lado");
        return l instanceof Integer && (Integer) l < 0 ? -1 : 1;
    }

    /** dock_altura: 0 = alto da tela, 1 = embaixo (sem ela, começa perto do alto, como antes). */
    static float alturaDock(SharedPreferences p) {
        Object v = p.getAll().get("dock_altura");
        if (v instanceof Float) return Math.max(0f, Math.min(1f, (Float) v));
        return 0.18f;
    }

    /** Altura (y da janela) da gota no dock: a pilha começa na dock_altura e sempre cabe na tela. */
    private int yDock(Bolha b) {
        List<Bolha> l = ordemDock();
        int i = Math.max(0, l.indexOf(b)), n = Math.max(1, l.size());
        int[] f = faixaDock(n);
        return Math.round(f[0] + alturaDock(prefs) * (f[1] - f[0])) + i * passoDock();
    }

    /** Onde o topo da pilha pode ficar: {mínimo, máximo} em pixels. */
    private int[] faixaDock(int n) {
        Rect r = limites();
        int min = dp(40), max = Math.max(min, r.height() - tamGota() - dp(60) - (n - 1) * passoDock());
        return new int[]{min, max};
    }

    private boolean gravandoDock = false;

    /** Depois de arrastar uma gota: a pilha passa a começar onde ela ficou (e na borda dela): grava dock_altura e dock_lado. */
    private void guardarDock(Bolha guia) {
        int i = Math.max(0, ordemDock().indexOf(guia));
        int[] f = faixaDock(Math.max(1, bolhas.size()));
        float alt = f[1] <= f[0] ? 0f : Math.max(0f, Math.min(1f, (guia.lpGota.y - i * passoDock() - f[0]) / (float) (f[1] - f[0])));
        gravandoDock = true;
        prefs.edit().putFloat("dock_altura", alt).putString("dock_lado", guia.lado > 0 ? "direita" : "esquerda").remove("dock_y").apply();
        gravandoDock = false;
    }

    /** Configurações › Dock › Quais gotas aparecem: lista de "servidor/gota" ("local/…" para as daqui); vazia = todas. */
    private boolean noDock(String servidor, String gota) {
        String s = prefs.getString("dock_gotas", "[]");
        if (s == null || s.trim().isEmpty() || s.trim().equals("[]")) return true;
        try {
            JSONArray a = new JSONArray(s);
            if (a.length() == 0) return true;
            String k = (servidor == null ? "local" : servidor) + "/" + gota;
            for (int i = 0; i < a.length(); i++) if (k.equals(a.optString(i))) return true;
            return false;
        } catch (Exception e) { return true; }
    }

    // ---------- Configurações do dock ao vivo (a DockActivity grava; aqui aplica) ----------

    private final java.util.Set<String> mudancasDock = new java.util.HashSet<>();
    private final Runnable aplicarDockR = this::aplicarConfigDock;
    private final SharedPreferences.OnSharedPreferenceChangeListener ouvintePrefs = (p, k) -> {
        if (k == null || !k.startsWith("dock_") || gravandoDock) return;
        mudancasDock.add(k);
        h.removeCallbacks(aplicarDockR);
        h.postDelayed(aplicarDockR, 120);
    };

    private void aplicarConfigDock() {
        if (wm == null) { mudancasDock.clear(); return; }
        java.util.Set<String> m = new java.util.HashSet<>(mudancasDock);
        mudancasDock.clear();
        if (m.contains("dock_tamanho")) { mostrarNaTela(telaAtual); cutucar(); return; }   // recria as gotas no tamanho novo
        if (m.contains("dock_gotas") || m.contains("dock_remotas")) { aplicar(gotasSalvas()); atualizarDock(); }
        if (m.contains("dock_mostrar")) visibilidadeDock();
        if (m.contains("dock_lado") || m.contains("dock_altura") || m.contains("dock_gotas") || m.contains("dock_remotas")) {
            int lado = ladoDock();
            for (Bolha b : bolhas.values()) {
                if (b.painelAberto || b.lpGota == null) continue;
                if (b.anim != null) b.anim.cancel();
                b.tirarEtiqueta();
                b.lado = lado;
                if (!emDock()) b.lpGota.y = b.yLivre(yDock(b));
                b.mover(true, null);
            }
        }
        cutucar();
    }

    private boolean dockVisivel() { return prefs.getBoolean("dock_mostrar", true) && !appNaFrente; }

    // ---------- o app da Gota aberto: o dock sai da frente (senão cobre botões e textos do próprio app) ----------

    /** Telas do app abertas agora (as transparentes, como Falar, Anexo e Teclado, não contam: elas convivem com o dock;
     *  a tela Dock também não: ela mostra as mudanças de lado, altura e tamanho ao vivo, no próprio dock). */
    private static int telasAbertas = 0;
    private static boolean acompanhando = false;
    private boolean appNaFrente = false;
    private final Runnable conferirApp = this::conferirApp;

    private static boolean contaComoApp(android.app.Activity a) {
        return !(a instanceof FalarActivity || a instanceof AnexoActivity || a instanceof GravadorActivity
                || a instanceof TrocarTeclado || a instanceof Captura || a instanceof DockActivity);
    }

    /** Passa a contar as telas do app abertas (chamado pelo serviço e pela tela principal; só registra uma vez). */
    static void acompanharApp(android.app.Application app) {
        if (acompanhando || app == null) return;
        acompanhando = true;
        app.registerActivityLifecycleCallbacks(new android.app.Application.ActivityLifecycleCallbacks() {
            @Override public void onActivityStarted(android.app.Activity a) { if (contaComoApp(a)) { telasAbertas++; avisar(); } }
            @Override public void onActivityStopped(android.app.Activity a) { if (contaComoApp(a)) { telasAbertas = Math.max(0, telasAbertas - 1); avisar(); } }
            @Override public void onActivityCreated(android.app.Activity a, Bundle b) {}
            @Override public void onActivityResumed(android.app.Activity a) {}
            @Override public void onActivityPaused(android.app.Activity a) {}
            @Override public void onActivitySaveInstanceState(android.app.Activity a, Bundle b) {}
            @Override public void onActivityDestroyed(android.app.Activity a) {}
            private void avisar() {
                FloatService s = instancia;
                if (s == null) return;
                s.h.removeCallbacks(s.conferirApp);
                // ao entrar, esconde logo; ao sair, espera um pouco (trocar de uma tela do app para outra não pisca o dock)
                s.h.postDelayed(s.conferirApp, telasAbertas > 0 ? 0 : 350);
            }
        });
    }

    private void conferirApp() {
        boolean agora = telasAbertas > 0;
        if (agora == appNaFrente || wm == null) { appNaFrente = agora; return; }
        appNaFrente = agora;
        if (agora) { h.removeCallbacks(ocultarR); dockOculto = false; }
        visibilidadeDock();
        if (!agora) cutucar();
    }

    /** "Mostrar o dock" desligado: as gotas somem da borda (o serviço, os avisos e o chat aberto pelo app continuam). */
    private void visibilidadeDock() {
        boolean v = dockVisivel() && !dockOculto;
        for (Bolha b : bolhas.values()) {
            if (b.gota == null) continue;
            b.gota.animate().cancel();
            b.gota.setAlpha(1f);
            b.gota.setTranslationX(0);
            b.gota.setVisibility(v || b.painelAberto ? View.VISIBLE : View.INVISIBLE);
            if (!v) b.tirarEtiqueta();
        }
        if (!dockVisivel()) { tirarAbaDock(); dockOculto = false; }
    }

    // ---------- ocultar quando não estiver em uso: o dock vira uma faixa fina na borda ----------

    private boolean dockOculto = false;
    private FrameLayout abaDock;
    private WindowManager.LayoutParams lpAba;
    private final Runnable ocultarR = this::ocultarDock;

    /** Qualquer uso (toque, aviso, chat): mostra o dock e reinicia a contagem para ocultar. */
    private void cutucar() {
        h.removeCallbacks(ocultarR);
        if (dockOculto) mostrarDockOculto();
        if (prefs != null && prefs.getBoolean("dock_ocultar", false) && dockVisivel()) h.postDelayed(ocultarR, 5000);
    }

    private void ocultarDock() {
        if (wm == null || dockOculto || !prefs.getBoolean("dock_ocultar", false) || !dockVisivel() || bolhas.isEmpty()) return;
        for (Bolha b : bolhas.values())
            if (b.painelAberto || b.cartao != null || !b.encaixada || b.lpGota == null || (b.anim != null && b.anim.isRunning())
                    || (b.etiqueta != null && b.etiqueta.getParent() != null)) { h.postDelayed(ocultarR, 3000); return; }
        dockOculto = true;
        int topo = Integer.MAX_VALUE, base = 0;
        for (Bolha b : bolhas.values()) {
            topo = Math.min(topo, b.lpGota.y);
            base = Math.max(base, b.lpGota.y + b.lpGota.height);
            final GotaView gv = b.gota;
            gv.animate().alpha(0f).translationX(ladoDock() * dp(16)).setDuration(220)
                    .withEndAction(() -> { if (dockOculto) gv.setVisibility(View.INVISIBLE); }).start();
        }
        mostrarAbaDock(topo + dp(10), Math.max(dp(44), base - topo - dp(20)));
    }

    private void mostrarDockOculto() {
        dockOculto = false;
        tirarAbaDock();
        for (Bolha b : bolhas.values()) {
            if (b.gota == null) continue;
            b.gota.setVisibility(dockVisivel() || b.painelAberto ? View.VISIBLE : View.INVISIBLE);
            b.gota.animate().alpha(1f).translationX(0).setDuration(200).start();
        }
    }

    /** Faixa fina na borda (5dp visível, 22dp de área de toque): tocar ou arrastar mostra o dock. */
    private void mostrarAbaDock(int y, int altura) {
        tirarAbaDock();
        int lado = ladoDock();
        abaDock = new FrameLayout(tela);
        View faixa = new View(tela);
        GradientDrawable d = new GradientDrawable();
        d.setColor(0xB38E8E95);
        d.setCornerRadius(dp(3));
        faixa.setBackground(d);
        FrameLayout.LayoutParams fl = new FrameLayout.LayoutParams(dp(5), -1, (lado > 0 ? Gravity.END : Gravity.START) | Gravity.CENTER_VERTICAL);
        fl.setMargins(dp(2), 0, dp(2), 0);
        abaDock.addView(faixa, fl);
        abaDock.setContentDescription("Mostrar o dock");
        abaDock.setOnTouchListener((v, e) -> {
            if (e.getActionMasked() == MotionEvent.ACTION_DOWN) cutucar();
            return true;
        });
        lpAba = new WindowManager.LayoutParams(dp(22), altura, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS, PixelFormat.TRANSLUCENT);
        lpAba.gravity = Gravity.TOP | Gravity.START;
        lpAba.x = lado > 0 ? limites().width() - dp(22) : 0;
        lpAba.y = y;
        try { wm.addView(abaDock, lpAba); abaDock.setAlpha(0f); abaDock.animate().alpha(1f).setDuration(200).start(); }
        catch (Exception e) { abaDock = null; }
    }

    private void tirarAbaDock() {
        if (abaDock != null) { try { wm.removeView(abaDock); } catch (Exception ignored) {} abaDock = null; }
    }

    /** Leva as gotas para o lugar delas no dock (menos a do chat aberto, a que está sendo arrastada e as que já estão lá). */
    private void arrumarDock(Bolha exceto) {
        if (!emDock() || wm == null) return;
        int lado = ladoDock();
        for (Bolha b : ordemDock()) {
            if (b == exceto || b.painelAberto || b.lpGota == null || (b.anim != null && b.anim.isRunning())) continue;
            if (b.encaixada && b.lado == lado && Math.abs(b.lpGota.y - yDock(b)) < 2) continue;
            b.lado = lado;
            b.mover(true, null);
        }
    }

    /** Dock: as gotas dos outros servidores online da conta (pelo /servidores do cérebro) e as não lidas de todas. */
    private void atualizarDock() {
        if (wm == null) return;
        rede.submit(() -> {
            JSONArray sv;
            try { sv = Cerebro.chamar(this, "/servidores", new JSONObject(), 30000, null).optJSONArray("servidores"); }
            catch (Exception e) { return; }   // cérebro antigo (sem /servidores): ficam só as gotas daqui
            if (sv != null) h.post(() -> aplicarServidores(sv));
        });
    }

    private void aplicarServidores(JSONArray sv) {
        if (wm == null) return;
        boolean remotas = prefs.getBoolean("dock_remotas", true);
        int locais = 0;
        for (Bolha b : bolhas.values()) if (!b.remota()) locais++;
        List<String> manter = new ArrayList<>();
        int ordem = 1000;   // depois das daqui
        for (int i = 0; i < sv.length(); i++) {
            JSONObject s = sv.optJSONObject(i);
            JSONArray gs = s == null ? null : s.optJSONArray("gotas");
            if (gs == null) continue;
            String sid = s.optString("id");
            boolean local = sid.equals("local");
            if (!local && (!remotas || !s.optBoolean("online") || s.optInt("v", 1) < 2)) continue;
            for (int k = 0; k < gs.length(); k++) {
                JSONObject o = gs.optJSONObject(k);
                if (o == null || o.optString("id").isEmpty() || !o.optBoolean("visivel", true)) continue;
                if (!local && o.has("espelhada") && !o.optBoolean("espelhada")) continue;   // de outro aparelho: só as adicionadas
                if (local) {   // as daqui já estão na tela: só o contador de não lidas
                    Bolha b = bolhas.get(o.optString("id"));
                    if (b != null && !b.painelAberto && o.has("nao_lidas")) b.marcarNaoLidas(o.optInt("nao_lidas"));
                    continue;
                }
                String chave = sid + "/" + o.optString("id");
                boolean pedidaAgora = chave.equals(pedida);   // aberta pela lista: entra mesmo fora do filtro do dock
                if (!pedidaAgora && (locais + manter.size() >= MAX_DOCK || !noDock(sid, o.optString("id")))) continue;
                manter.add(chave);
                Gota g = Gota.de(o);
                Bolha b = bolhas.get(chave);
                if (b == null) { b = new Bolha(g, ordem, sid, s.optString("nome"), o.optString("forma")); bolhas.put(chave, b); }
                else { b.servidorNome = s.optString("nome"); b.ordem = ordem; b.atualizar(g, o.optString("forma")); }
                if (!b.painelAberto && o.has("nao_lidas")) b.marcarNaoLidas(o.optInt("nao_lidas"));
                ordem++;
            }
        }
        for (String id : new ArrayList<>(bolhas.keySet())) {
            Bolha b = bolhas.get(id);
            if (b.remota() && !manter.contains(id)) { b.remover(); bolhas.remove(id); }
        }
        arrumarDock(null);
    }

    private int telaAltura() {
        android.util.DisplayMetrics m = new android.util.DisplayMetrics();
        wm.getDefaultDisplay().getRealMetrics(m);
        return m.heightPixels;
    }

    private long faixaLida = 0;
    private float[] faixaCache;

    /** Faixa vertical (em pixels da tela) ocupada pelo puxador do Painel Edge no lado dado; null se não houver. */
    int[] faixaPainelSamsung(int lado, int H) {
        if (!"samsung".equalsIgnoreCase(android.os.Build.MANUFACTURER)) return null;
        long ag = SystemClock.uptimeMillis();
        if (faixaCache == null || ag - faixaLida > 5000) {
            android.content.ContentResolver cr = getContentResolver();
            float ligado = 1, pos = -1, tam = -1, area = -1;
            try { ligado = android.provider.Settings.Secure.getInt(cr, "edge_enable", 1); } catch (Exception ignored) {}
            try { pos = android.provider.Settings.System.getFloat(cr, "edge_handler_position_percent", -1f); } catch (Exception ignored) {}
            try { tam = android.provider.Settings.Secure.getFloat(cr, "edge_handle_size_percent", -1f); } catch (Exception ignored) {}
            try { area = android.provider.Settings.System.getInt(cr, "active_edge_area", -1); } catch (Exception ignored) {}
            faixaCache = new float[]{ligado, pos, tam, area};
            faixaLida = ag;
        }
        if (faixaCache[0] == 0) return null;                                   // painel desligado
        int area = (int) faixaCache[3];
        if ((area == 1 && lado < 0) || (area == 0 && lado > 0)) return null;   // puxador do outro lado
        float pos = faixaCache[1], tam = faixaCache[2];
        if (pos < 0) return new int[]{Math.round(H * 0.30f), Math.round(H * 0.70f)};   // não deu para ler: evita o meio da borda
        float alt = Math.max(H * Math.max(tam, 8f) / 100f, dp(90));
        float y = H * pos / 100f;
        return new int[]{Math.round(y - alt * 0.6f), Math.round(y + alt * 1.1f)};
    }

    private void widget(String linha, boolean sempre) {
        long agora = SystemClock.uptimeMillis();
        if (!sempre && agora - ultimoWidget < 4000) return;
        ultimoWidget = agora;
        GotaWidget.atualizar(this, linha);
    }

    /** Cria, atualiza ou remove as gotas da tela conforme a lista. */
    private void aplicar(List<Gota> lista) {
        if (wm == null) return;
        List<String> manter = new ArrayList<>();
        int i = 0;
        for (Gota g : lista) {
            if (!g.visivel || !noDock(null, g.id)) continue;
            manter.add(g.id);
            Bolha b = bolhas.get(g.id);
            if (b == null) { b = new Bolha(g, i); bolhas.put(g.id, b); }
            else { b.ordem = i; b.atualizar(g, formas.get(g.id)); }
            i++;
        }
        for (String id : new ArrayList<>(bolhas.keySet())) {
            if (!bolhas.get(id).remota() && !manter.contains(id)) { bolhas.get(id).remover(); bolhas.remove(id); }
        }
        arrumarDock(null);
    }

    // ---------- voz (compartilhada) ----------

    private void dizer(String s) {
        if (tts == null) {
            tts = new TextToSpeech(this, st -> {
                if (st == TextToSpeech.SUCCESS) {
                    tts.setLanguage(new Locale("pt", "BR"));
                    tts.speak(s, TextToSpeech.QUEUE_FLUSH, null, "r");
                }
            });
        } else {
            tts.speak(s, TextToSpeech.QUEUE_FLUSH, null, "r");
        }
    }

    // ---------- uma gota na tela ----------

    private final class Bolha {
        // botão do microfone: fica vermelho e pulsa com a voz enquanto está ouvindo
        Icone botaoMic;
        boolean micOuvindo;
        android.animation.ValueAnimator micPulso;
        final Runnable micSeguranca = () -> micVisual(false);

        void micVisual(boolean on) {
            micOuvindo = on;
            if (botaoMic == null) return;
            if (micPulso != null) { micPulso.cancel(); micPulso = null; }
            h.removeCallbacks(micSeguranca);
            if (on) {
                GradientDrawable d = new GradientDrawable();
                d.setShape(GradientDrawable.OVAL);
                d.setColor(0xFFE5484D);
                botaoMic.setBackground(d);
                micPulso = android.animation.ValueAnimator.ofFloat(1f, 0.55f);
                micPulso.setDuration(650);
                micPulso.setRepeatMode(android.animation.ValueAnimator.REVERSE);
                micPulso.setRepeatCount(android.animation.ValueAnimator.INFINITE);
                micPulso.addUpdateListener(a -> { if (botaoMic != null) botaoMic.setAlpha((float) a.getAnimatedValue()); });
                micPulso.start();
                botaoMic.setContentDescription("Ouvindo… toque para parar");
                h.postDelayed(micSeguranca, 30000);
            } else {
                botaoMic.setBackground(circulo(Color.argb(22, 255, 255, 255)));
                botaoMic.setAlpha(1f);
                botaoMic.animate().scaleX(1f).scaleY(1f).setDuration(120).start();
                botaoMic.setContentDescription("Falar");
            }
        }

        void micNivel(float rms) {
            if (!micOuvindo || botaoMic == null) return;
            float n = Math.max(0f, Math.min(1f, (rms + 2f) / 12f));   // rms vem de ~-2 a ~10 dB
            float esc = 1f + n * 0.3f;
            botaoMic.animate().scaleX(esc).scaleY(esc).setDuration(90).start();
        }

        Gota g;
        GotaView gota, avatar;
        WindowManager.LayoutParams lpGota, lpPainel;
        FrameLayout raizPainel;
        LinearLayout painel, mensagens;
        ScrollView rolagem;
        EditText campo;
        TextView nome, status;
        Icone iconeSom;
        View botaoEnviar;
        boolean painelAberto = false, encaixada = true, ocupado = false, tecladoAjustado = false;
        int lado;
        ValueAnimator anim;
        TextView etiqueta;
        WindowManager.LayoutParams lpEtiqueta, lpCartao;
        View cartao;
        LinearLayout pilulasView, anexosView;
        HorizontalScrollView anexosRolagem;
        final List<String[]> anexos = new ArrayList<>();
        final List<JSONObject> aprovacoes = new ArrayList<>();
        long ultimoToque = 0;
        final Runnable tirarEtiquetaR = this::tirarEtiqueta;
        final Runnable voltarStatus = () -> { if (!ocupado) definirStatus(null); };
        final Runnable fimTrabalho = () -> { if (!ocupado && gota.getEstado() == GotaView.PENSANDO) estado(GotaView.PARADO); tirarEtiqueta(); };
        final Runnable toqueSimples = this::tocar;

        // dock: servidor = null para as gotas daqui; "id do aparelho" para as gotas dos outros servidores da conta
        String servidor, servidorNome = "", forma = "gota";
        int ordem, naoLidas = 0;

        boolean remota() { return servidor != null; }
        String chave() { return servidor == null ? g.id : servidor + "/" + g.id; }

        Bolha(Gota g, int ordem) { this(g, ordem, null, "", formas.get(g.id)); }

        Bolha(Gota g, int ordem, String servidor, String servidorNome, String forma) {
            this.g = g;
            this.ordem = ordem;
            this.servidor = servidor;
            this.servidorNome = servidorNome == null ? "" : servidorNome;
            this.forma = GotaView.formaValida(forma);
            if (servidor != null) gravarHist = false;   // a conversa delas mora no outro servidor
            lado = ladoDock();   // Configurações › Dock › Lado (arrastar uma gota também muda)
            criarGota(ordem);
        }

        void atualizar(Gota novo, String forma) {
            this.forma = GotaView.formaValida(forma);
            gota.setForma(this.forma);
            if (avatar != null) avatar.setForma(this.forma);
            atualizar(novo);
        }

        void atualizar(Gota novo) {
            g = novo;
            gota.setCor(Gota.cores(g.cor));
            gota.setRoupa(g.roupaEfetiva());
            if (avatar != null) { avatar.setCor(Gota.cores(g.cor)); avatar.setRoupa(g.roupaEfetiva()); }
            if (nome != null) nome.setText(g.nome);
            definirStatus(null);
        }

        void remover() {
            if (anim != null) anim.cancel();
            tirarEtiqueta();
            removerCartao();
            if (painelAberto) { try { wm.removeView(raizPainel); } catch (Exception ignored) {} painelAberto = false; }
            try { wm.removeView(gota); } catch (Exception ignored) {}
        }

        void criarGota(int ordem) {
            gota = new GotaView(tela);
            gota.setCor(Gota.cores(g.cor));
            gota.setRoupa(g.roupaEfetiva());
            gota.setForma(forma);
            gota.setAnel(naoLidas);
            gota.setGravando(GravadorService.gravando);
            h.post(FloatService.this::aplicarHumor);
            int tam = tamGota();
            Rect b = limites();
            lpGota = new WindowManager.LayoutParams(tam, tam, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS, PixelFormat.TRANSLUCENT);
            lpGota.gravity = Gravity.TOP | Gravity.START;
            centro = cBorda(lado);
            lpGota.x = Math.round(centro - tam / 2f);
            // começa alta (20% da tela): longe da aba do painel lateral (Edge) da Samsung, que fica no meio da borda
            // começa na altura do dock (Configurações › Dock › Altura na borda); arrumarDock empilha as outras depois
            lpGota.y = yLivre(Math.max(dp(40), Math.min(yDock(this), b.height() - tam - dp(60))));
            gota.setEncaixe(1f, lado, lado > 0 ? b.width() - centro : centro);
            gota.setOnTouchListener(new View.OnTouchListener() {
                float rx, ry, ultX, c0; int px, py, dirAnt, viradas, ladoIni; boolean moveu, segurou, colada; long inicioViradas;
                final int slop = ViewConfiguration.get(tela).getScaledTouchSlop();
                final Runnable segurar = () -> { segurou = true; ditar(); };
                @Override public boolean onTouch(View v, MotionEvent e) {
                    switch (e.getActionMasked()) {
                        case MotionEvent.ACTION_DOWN:
                            cutucar();
                            rx = e.getRawX(); ry = e.getRawY(); px = lpGota.x; py = lpGota.y; moveu = false; segurou = false; ladoIni = lado; c0 = centro;
                            ultX = rx; dirAnt = 0; viradas = 0;
                            h.postDelayed(segurar, 550);
                            return true;
                        case MotionEvent.ACTION_MOVE:
                            float dx = e.getRawX() - rx, dy = e.getRawY() - ry;
                            if (segurou) return true;
                            if (!moveu && Math.hypot(dx, dy) > slop) {
                                moveu = true;
                                h.removeCallbacks(segurar);
                                tirarEtiqueta();
                                removerCartao();
                                if (anim != null) anim.cancel();
                                if (painelAberto) fecharPainel(false);
                                encaixada = false; colada = true;
                            }
                            if (moveu) {
                                float mx = e.getRawX() - ultX;
                                if (Math.abs(mx) > dp(14)) {
                                    int d = mx > 0 ? 1 : -1;
                                    long ag = SystemClock.uptimeMillis();
                                    if (dirAnt != 0 && d != dirAnt) {
                                        if (ag - inicioViradas > 1300) { viradas = 0; inicioViradas = ag; }
                                        if (++viradas >= 4) { gota.tonta(); viradas = 0; }
                                    }
                                    dirAnt = d; ultX = e.getRawX();
                                }
                                Rect l = limites();
                                float R = raio();
                                // segue o dedo 1:1; só a forma muda. Perto da borda fica colada e estica; longe, descola com um "ploc"
                                float C = Math.max(cBorda(-1), Math.min(cBorda(1), c0 + dx));
                                lado = ladoDe(C, l.width(), ladoIni);
                                float dw = lado > 0 ? l.width() - C : C;
                                if (colada && dw > 1.7f * R) { colada = false; gota.splat(); }
                                else if (!colada && dw < 1.15f * R) { colada = true; gota.splat(); }
                                lpGota.y = Math.max(0, Math.min(l.height() - tamGota(), py + (int) dy));
                                float k = colada ? 1f - suave((dw + 0.12f * R) / (1.82f * R)) : 0f;
                                posicionar(C, k, colada);
                                if (emDock()) for (Bolha o : bolhas.values()) if (o != Bolha.this && !o.painelAberto) o.seguir(Bolha.this, C, k, colada);
                            }
                            return true;
                        case MotionEvent.ACTION_CANCEL:
                            h.removeCallbacks(segurar);
                            return true;
                        case MotionEvent.ACTION_UP:
                            h.removeCallbacks(segurar);
                            if (segurou) return true;
                            if (!moveu) {
                                long ag = SystemClock.uptimeMillis();
                                if (ag - ultimoToque < 300) { h.removeCallbacks(toqueSimples); ultimoToque = 0; carinho(); }
                                else { ultimoToque = ag; h.postDelayed(toqueSimples, 270); }
                                return true;
                            }
                            Rect lim = limites();
                            float fx = e.getRawX(), mdx = fx - rx, mdy = e.getRawY() - ry;
                            lado = ladoDe(fx, lim.width(), ladoIni);
                            prefs.edit().putInt("y_" + chave(), lpGota.y).putInt("lado_" + chave(), lado).apply();
                            guardarDock(Bolha.this);   // o dock passa a começar aqui, nesta borda (dock_altura e dock_lado)
                            // puxou para dentro da tela (mesmo um pouquinho, na horizontal): abre a conversa
                            float paraDentro = ladoIni > 0 ? -mdx : mdx;
                            float daBorda = lado > 0 ? lim.width() - fx : fx;
                            boolean puxou = paraDentro > dp(56) && Math.abs(mdx) > Math.abs(mdy) * 0.8f;
                            if (lado == ladoIni && (puxou || daBorda > lim.width() / 4f)) {   // trocou de borda: só gruda do outro lado
                                for (Bolha o : bolhas.values()) if (o != Bolha.this && o.painelAberto) o.fecharPainel(true);
                                mover(false, Bolha.this::abrirPainel);
                            } else mover(true, Bolha.this::mostrarCartao);
                            arrumarDock(Bolha.this);   // as outras do dock voltam para a borda, empilhadas
                            return true;
                    }
                    return false;
                }
            });
            if (!dockVisivel() || dockOculto) gota.setVisibility(View.INVISIBLE);
            wm.addView(gota, lpGota);
        }

        /**
         * Samsung: o puxador do Painel Edge fica na borda e "rouba" toques e arrastos da gota.
         * Se a gota encaixada cair na faixa dele (do mesmo lado), ela vai para logo acima ou abaixo.
         */
        int yLivre(int y) {
            int[] f = faixaPainelSamsung(lado, telaAltura());
            if (f == null) return y;
            int tam = tamGota(), c = y + tam / 2, folga = tam / 2 + dp(12);
            int topo = f[0] - folga, base = f[1] + folga;
            if (c <= topo || c >= base) return y;
            int min = dp(40), max = limites().height() - tam - dp(60);
            int acima = topo - tam / 2, abaixo = base - tam / 2;
            boolean cabeAcima = acima >= min, cabeAbaixo = abaixo <= max;
            if (cabeAcima && (!cabeAbaixo || c - topo <= base - c)) return acima;
            if (cabeAbaixo) return abaixo;
            return y;
        }

        /** Dock: acompanha a gota que está sendo arrastada, mantendo a distância dela na pilha. */
        void seguir(Bolha guia, float C, float k, boolean colada) {
            if (anim != null) anim.cancel();
            List<Bolha> l = ordemDock();
            int d = l.indexOf(this) - l.indexOf(guia);
            lado = guia.lado;
            encaixada = false;
            tirarEtiqueta();
            lpGota.y = Math.max(0, Math.min(limites().height() - tamGota(), guia.lpGota.y + d * passoDock()));
            posicionar(C, k, colada);
        }

        float centro;
        float raio() { return tamGota() * 0.29f; }
        float cBorda(int l) { return l > 0 ? limites().width() + 0.12f * raio() : -0.12f * raio(); }
        float suave(float x) { x = Math.max(0f, Math.min(1f, x)); return x * x * (3 - 2 * x); }

        /** Põe o centro visual da gota em C (coordenada da tela), com encaixe k; colada = estica até a parede. */
        void posicionar(float C, float k, boolean colada) {
            centro = C;
            int W = limites().width();
            lpGota.width = tamGota();
            lpGota.x = Math.round(C - tamGota() / 2f);
            float dw = lado > 0 ? W - C : C;
            gota.setEncaixe(k, lado, colada ? dw : Float.NaN);
            try { wm.updateViewLayout(gota, lpGota); } catch (Exception ignored) {}
        }

        void mover(boolean encaixar, Runnable depois) {
            if (anim != null) anim.cancel();
            Rect b = limites();
            int tam = tamGota();
            float cFim = encaixar ? cBorda(lado) : (lado > 0 ? b.width() - tam / 2f - dp(14) : tam / 2f + dp(14));
            float cIni = centro, k0 = gota.getEncaixe(), kFim = encaixar ? 1f : 0f, R = raio();
            final int yIni = lpGota.y, yFim = encaixar ? (emDock() ? yDock(this) : yLivre(lpGota.y)) : lpGota.y;
            if (yFim != yIni) prefs.edit().putInt("y_" + chave(), yFim).apply();
            encaixada = encaixar;
            anim = ValueAnimator.ofFloat(0f, 1f);
            anim.setDuration(encaixar ? 520 : 380);
            anim.setInterpolator(new PathInterpolator(0.2f, 0.9f, 0.25f, 1f));
            final boolean[] colada = { encaixar || (lado > 0 ? b.width() - cIni : cIni) < 1.7f * R };
            anim.addUpdateListener(a -> {
                float f = (float) a.getAnimatedValue();
                float C = cIni + (cFim - cIni) * f;
                float dw = lado > 0 ? b.width() - C : C;
                if (colada[0] && !encaixar && dw > 1.7f * R) { colada[0] = false; gota.splat(); }
                lpGota.y = Math.round(yIni + (yFim - yIni) * f);
                posicionar(C, k0 + (kFim - k0) * f, colada[0]);
            });
            anim.addListener(new android.animation.AnimatorListenerAdapter() {
                boolean cancelado;
                @Override public void onAnimationCancel(android.animation.Animator a) { cancelado = true; }
                @Override public void onAnimationEnd(android.animation.Animator a) {
                    if (cancelado) return;
                    gota.splat();
                    if (depois != null) depois.run();
                }
            });
            anim.start();
        }

        long maosAte;

        /** A IA pediu para usar o celular: fecha o chat (para ela ver o app de baixo), mostra o aviso e executa. */
        void usarMaos(JSONObject e) {
            JSONObject cmd = e.optJSONObject("comando");
            if (cmd == null) return;
            String acao = cmd.optString("acao");
            boolean consulta = acao.startsWith("agenda") || acao.equals("contatos");   // agenda e contatos do Android: o chat fica aberto
            if (!consulta) {
                if (!acao.equals("notificacoes") && painelAberto) fecharPainel(true);
                maosAte = SystemClock.uptimeMillis() + 15000;
                etiqueta("Usando o celular… (toque na gota para parar)", 15000);
            } else definirStatus(acao.equals("contatos") ? "procurando o contato…" : acao.matches("agenda_(criar|alterar|apagar)") ? "mexendo na agenda…" : "olhando a agenda…");
            estado(GotaView.PENSANDO);
            rede.submit(() -> {
                try { Thread.sleep(350); } catch (InterruptedException ignored) {}
                JSONObject r = MaosPonte.executar(FloatService.this, cmd);
                try { Cerebro.chamar(FloatService.this, "/maos-resultado", new JSONObject().put("id", e.optString("id")).put("resultado", r), 15000, null); }
                catch (Exception ignored) {}
            });
        }

        void tocar() {
            if (SystemClock.uptimeMillis() < maosAte) {   // a Gota estava usando o celular: o toque é o "pare"
                maosAte = 0;
                MaosPonte.paradoAte = System.currentTimeMillis() + 60000;
                etiqueta("Parei de usar o celular", 4000);
                return;
            }
            if (painelAberto) { fecharPainel(true); return; }
            // só um chat aberto por vez
            for (Bolha o : bolhas.values()) if (o != this && o.painelAberto) o.fecharPainel(true);
            if (encaixada) mover(false, this::abrirPainel); else abrirPainel();
        }

        // ----- janela de conversa -----

        GradientDrawable fundo(int cor, float raio) {
            GradientDrawable d = new GradientDrawable();
            d.setColor(cor);
            d.setCornerRadius(dp(raio));
            return d;
        }

        GradientDrawable circulo(int cor) {
            GradientDrawable d = new GradientDrawable();
            d.setShape(GradientDrawable.OVAL);
            d.setColor(cor);
            return d;
        }

        /** Botão redondo: o círculo tem "tam" dp, mas o alvo de toque tem pelo menos 44dp (a folga fica transparente). */
        View botaoIcone(int tipo, int tam, GradientDrawable bg, Runnable acao) {
            Icone i = new Icone(tela, tipo);
            int alvo = Math.max(tam, 44), folga = dp((alvo - tam) / 2f);
            i.setBackground(new android.graphics.drawable.InsetDrawable(bg, folga));
            i.setPadding(folga, folga, folga, folga);
            i.setOnClickListener(v -> acao.run());
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(alvo), dp(alvo));
            lp.leftMargin = dp(alvo > tam ? 0 : 6);
            i.setLayoutParams(lp);
            return i;
        }

        /** Celular (tela estreita): menos botões soltos no topo e no campo, para o nome e o texto caberem. */
        boolean estreito() {
            android.util.DisplayMetrics m = tela.getResources().getDisplayMetrics();
            return Math.min(m.widthPixels, m.heightPixels) / m.density < 600;
        }

        void trocarTeclado() {
            fecharPainel(true);
            boolean ligado = false;
            for (android.view.inputmethod.InputMethodInfo i : getSystemService(android.view.inputmethod.InputMethodManager.class).getEnabledInputMethodList())
                if (i.getPackageName().equals(getPackageName())) ligado = true;
            // Teclado da Gota ligado: a lista para trocar de teclado. Desligado: o app explica o que é antes (não pula direto
            // para os ajustes de teclado do Android, que pareciam não ter nada a ver)
            if (ligado) startActivity(new Intent(FloatService.this, TrocarTeclado.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            else startActivity(new Intent(FloatService.this, MainActivity.class).putExtra("teclado", true)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP));
        }

        void construirPainel() {
            raizPainel = new FrameLayout(tela) {
                @Override public boolean dispatchKeyEvent(KeyEvent e) {
                    if (e.getKeyCode() == KeyEvent.KEYCODE_BACK && e.getAction() == KeyEvent.ACTION_UP) { fecharPainel(true); return true; }
                    return super.dispatchKeyEvent(e);
                }
                @Override public boolean dispatchTouchEvent(MotionEvent e) {
                    // tocou fora do chat: solta o teclado para o app de trás; tocou no chat: pega de volta
                    if (e.getActionMasked() == MotionEvent.ACTION_OUTSIDE) { focavel(false); return false; }
                    if (e.getActionMasked() == MotionEvent.ACTION_DOWN) focavel(true);
                    return super.dispatchTouchEvent(e);
                }
            };
            painel = new LinearLayout(tela);
            painel.setOrientation(LinearLayout.VERTICAL);
            GradientDrawable fp = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{FUNDO_1, FUNDO_2});
            fp.setCornerRadius(dp(16));
            fp.setStroke(dp(1), Color.argb(34, 255, 255, 255));
            painel.setBackground(fp);
            painel.setPadding(dp(16), dp(14), dp(16), dp(14));
            painel.setElevation(dp(14));
            FrameLayout.LayoutParams flp = new FrameLayout.LayoutParams(-1, -1);
            flp.setMargins(dp(14), dp(14), dp(14), dp(20));
            raizPainel.addView(painel, flp);

            LinearLayout topo = new LinearLayout(tela);
            topo.setGravity(Gravity.CENTER_VERTICAL);
            avatar = new GotaView(tela, true);
            avatar.setCor(Gota.cores(g.cor));
            avatar.setRoupa(g.roupaEfetiva());
            avatar.setForma(forma);
            topo.addView(avatar, new LinearLayout.LayoutParams(dp(40), dp(40)));
            LinearLayout nomes = new LinearLayout(tela);
            nomes.setOrientation(LinearLayout.VERTICAL);
            nomes.setPadding(dp(10), 0, 0, 0);
            nome = new TextView(tela);
            nome.setText(g.nome);
            nome.setTextColor(Color.WHITE);
            nome.setTextSize(16);
            nome.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL));
            status = new TextView(tela);
            status.setTextSize(12);
            status.setSingleLine(true);
            status.setEllipsize(android.text.TextUtils.TruncateAt.END);
            nomes.addView(nome);
            nomes.addView(status);
            topo.addView(nomes, new LinearLayout.LayoutParams(0, -2, 1));
            int bgTopo = Color.argb(22, 255, 255, 255);
            boolean estreito = estreito();
            if (!estreito) {   // no celular o teclado vai para o menu da engrenagem
                View tec = botaoIcone(Icone.TECLADO, 34, circulo(bgTopo), this::trocarTeclado);
                tec.setContentDescription("Teclado da Gota");
                topo.addView(tec);
            }
            View cfg = botaoIcone(Icone.CONFIG, 34, circulo(bgTopo), this::menuConfiguracoes);
            cfg.setTag("config");
            cfg.setContentDescription("Configurações");
            topo.addView(cfg);
            iconeSom = (Icone) botaoIcone(falar ? Icone.SOM : Icone.MUDO, 34, circulo(bgTopo), () -> {
                falar = !falar;
                prefs.edit().putBoolean("falar", falar).apply();
                for (Bolha o : bolhas.values()) if (o.iconeSom != null) o.iconeSom.setTipo(falar ? Icone.SOM : Icone.MUDO);
                Toast.makeText(FloatService.this, falar ? "Vou ler as respostas em voz alta" : "Respostas sem voz", Toast.LENGTH_SHORT).show();
                if (!falar && tts != null) tts.stop();
            });
            iconeSom.setContentDescription("Ler as respostas em voz alta");
            topo.addView(iconeSom);
            View fechar = botaoIcone(Icone.FECHAR, 34, circulo(bgTopo), () -> fecharPainel(true));
            fechar.setContentDescription("Fechar");
            topo.addView(fechar);
            painel.addView(topo);

            View linha = new View(tela);
            linha.setBackgroundColor(Color.argb(20, 255, 255, 255));
            LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(-1, dp(1));
            llp.topMargin = dp(12);
            painel.addView(linha, llp);

            HorizontalScrollView hs = new HorizontalScrollView(tela);
            hs.setHorizontalScrollBarEnabled(false);
            hs.setOverScrollMode(View.OVER_SCROLL_NEVER);
            pilulasView = new LinearLayout(tela);
            pilulasView.setPadding(0, dp(10), 0, dp(2));
            hs.addView(pilulasView);
            painel.addView(hs);
            montarPilulas();

            rolagem = new ScrollView(tela);
            rolagem.setVerticalScrollBarEnabled(false);
            rolagem.setOverScrollMode(View.OVER_SCROLL_NEVER);
            mensagens = new LinearLayout(tela);
            mensagens.setOrientation(LinearLayout.VERTICAL);
            mensagens.setPadding(0, dp(6), 0, dp(10));
            rolagem.addView(mensagens);
            painel.addView(rolagem, new LinearLayout.LayoutParams(-1, 0, 1));

            anexosRolagem = new HorizontalScrollView(tela);
            anexosRolagem.setHorizontalScrollBarEnabled(false);
            anexosView = new LinearLayout(tela);
            anexosRolagem.addView(anexosView);
            anexosRolagem.setVisibility(View.GONE);
            painel.addView(anexosRolagem);

            LinearLayout baixo = new LinearLayout(tela);
            baixo.setGravity(Gravity.CENTER_VERTICAL);
            GradientDrawable gb = fundo(CAMPO, 12);
            gb.setStroke(dp(1), Color.argb(26, 255, 255, 255));
            baixo.setBackground(gb);
            baixo.setPadding(dp(4), dp(2), dp(4), dp(2));
            campo = new EditText(tela);
            campo.setHint("Pergunte qualquer coisa…");
            campo.setTextColor(Color.WHITE);
            campo.setHintTextColor(Color.argb(120, 255, 255, 255));
            campo.setTextSize(15);
            campo.setMaxLines(5);
            campo.setBackground(null);
            campo.setPadding(dp(12), dp(8), dp(8), dp(8));
            campo.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
            campo.setImeOptions(EditorInfo.IME_ACTION_SEND);
            campo.setOnEditorActionListener((v, acao, ev) -> { if (acao == EditorInfo.IME_ACTION_SEND) { enviar(); return true; } return false; });
            campo.setOnKeyListener((v, cod, ev) -> {
                if (cod == KeyEvent.KEYCODE_ENTER && ev.getAction() == KeyEvent.ACTION_DOWN && !ev.isShiftPressed()) { enviar(); return true; }
                return false;
            });
            baixo.addView(campo, new LinearLayout.LayoutParams(0, -2, 1));
            if (estreito) {   // celular: arquivo e foto num "+" só (o campo de texto ganha espaço)
                View mais = botaoIcone(Icone.MAIS, 38, circulo(Color.argb(22, 255, 255, 255)), null);
                mais.setContentDescription("Anexar");
                mais.setOnClickListener(v -> {
                    android.widget.PopupMenu pm = new android.widget.PopupMenu(new android.view.ContextThemeWrapper(tela, R.style.Gota), v);
                    pm.getMenu().add(0, 1, 0, "Arquivo ou foto da galeria");
                    pm.getMenu().add(0, 2, 1, "Tirar foto");
                    pm.setOnMenuItemClickListener(it -> { if (it.getItemId() == 2) tirarFoto(); else escolherArquivo(); return true; });
                    pm.show();
                });
                baixo.addView(mais);
            } else {
                View clipe = botaoIcone(Icone.CLIPE, 38, circulo(Color.argb(22, 255, 255, 255)), this::escolherArquivo);
                clipe.setContentDescription("Anexar arquivo");
                baixo.addView(clipe);
                View cam = botaoIcone(Icone.CAMERA, 38, circulo(Color.argb(22, 255, 255, 255)), this::tirarFoto);
                cam.setContentDescription("Tirar foto");
                baixo.addView(cam);
            }
            botaoMic = (Icone) botaoIcone(Icone.MIC, 38, circulo(Color.argb(22, 255, 255, 255)), this::ouvir);
            botaoMic.setContentDescription("Falar");
            baixo.addView(botaoMic);
            int[] cg = Gota.cores(g.cor);
            GradientDrawable ge = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{cg[0], cg[1]});
            ge.setShape(GradientDrawable.OVAL);
            botaoEnviar = botaoIcone(Icone.ENVIAR, 38, ge, this::enviar);
            botaoEnviar.setContentDescription("Enviar");
            botaoEnviar.setAlpha(0.45f);
            baixo.addView(botaoEnviar);
            campo.addTextChangedListener(new TextWatcher() {
                @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
                @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
                @Override public void afterTextChanged(Editable s) { botaoEnviar.setAlpha(s.toString().trim().isEmpty() ? 0.45f : 1f); }
            });
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(-1, -2);
            blp.topMargin = dp(8);
            painel.addView(baixo, blp);

            lpPainel = new WindowManager.LayoutParams(dp(380), dp(500), WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL | WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH, PixelFormat.TRANSLUCENT);
            lpPainel.gravity = Gravity.TOP | Gravity.START;
            lpPainel.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING;
            // janela flutuante não é empurrada pelo teclado: nós mesmos subimos/encolhemos o chat para caber acima dele
            raizPainel.setOnApplyWindowInsetsListener((v, ins) -> { ajustarTeclado(ins); return ins; });
            definirStatus(null);
            if (remota()) { carregarRemoto(); return; }   // a conversa vem do outro servidor
            // a conversa continua de onde parou (fica salva no aparelho); a saudação só aparece na primeira vez
            gravarHist = false;
            org.json.JSONArray hist = lerHist();
            for (int i = 0; i < hist.length(); i++) {
                JSONObject m = hist.optJSONObject(i);
                if (m != null) bolha(m.optString("t"), m.optBoolean("eu"));
            }
            if (hist.length() == 0) { boasVindas = bolha(saudacao(), false); boasVindasSemConta = !g.pronta; }
            gravarHist = true;
        }

        // ----- histórico da conversa (arquivo privado do app, um por gota) -----
        boolean gravarHist = true;

        java.io.File arqHist() { return new java.io.File(getFilesDir(), "historico-" + g.id + ".json"); }

        org.json.JSONArray lerHist() {
            try { return new org.json.JSONArray(new String(java.nio.file.Files.readAllBytes(arqHist().toPath()), "UTF-8")); }
            catch (Exception e) { return new org.json.JSONArray(); }
        }

        void registrar(String texto, boolean eu) {
            if (texto == null || texto.isEmpty() || remota()) return;
            try {
                org.json.JSONArray h0 = lerHist(), h1 = new org.json.JSONArray();
                h0.put(new JSONObject().put("t", texto).put("eu", eu).put("em", System.currentTimeMillis()));
                for (int i = Math.max(0, h0.length() - 150); i < h0.length(); i++) h1.put(h0.get(i));
                java.io.File tmp = new java.io.File(arqHist().getPath() + ".novo");
                java.nio.file.Files.write(tmp.toPath(), h1.toString().getBytes("UTF-8"));
                tmp.renameTo(arqHist());
            } catch (Exception ignored) {}
        }

        /** Saudação pessoal: nome de quem usa, hora do dia e um convite que varia. */
        String saudacao() {
            String nome = prefs.getString("apelido", "").trim();
            int hora = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY);
            String oi = hora < 5 ? "Ainda acordado" : hora < 12 ? "Bom dia" : hora < 18 ? "Boa tarde" : "Boa noite";
            String abre = oi + (nome.isEmpty() ? "" : ", " + nome) + (hora < 5 ? "?" : "!");
            String[] convites = {
                "Em que posso te ajudar agora?",
                "O que vamos resolver juntos?",
                "Me conta o que você precisa: pode escrever ou falar no microfone.",
                "Quer que eu adiante alguma coisa pra você?",
                "Tô por aqui. É só pedir!"
            };
            String convite = convites[new java.util.Random().nextInt(convites.length)];
            if (!g.pronta) return abre + " Aqui é a " + g.nome + ". Para a gente começar, conecte uma conta de IA: toque na engrenagem aqui em cima e escolha Claude ou ChatGPT. É rapidinho!";
            return abre + " Aqui é a " + g.nome + ". " + convite;
        }

        void focavel(boolean f) {
            if (!painelAberto || lpPainel == null) return;
            boolean agora = (lpPainel.flags & WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE) == 0;
            if (agora == f) return;
            if (f) lpPainel.flags &= ~WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
            else {
                getSystemService(android.view.inputmethod.InputMethodManager.class).hideSoftInputFromWindow(campo.getWindowToken(), 0);
                campo.clearFocus();
                lpPainel.flags |= WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
            }
            try { wm.updateViewLayout(raizPainel, lpPainel); } catch (Exception ignored) {}
        }

        void definirStatus(String s) {
            if (status == null) return;
            if (s == null && remota()) {
                status.setOnClickListener(null);
                status.setClickable(false);
                status.setText("● " + (servidorNome.isEmpty() ? "outro servidor" : servidorNome) + " · " + g.rotulo());
                status.setTextColor(0xFF6EE7B7);
                return;
            }
            if (s == null && !g.pronta) {
                status.setText(g.provedor.equals("auto") ? "○ conecte uma conta de IA"
                        : g.provedor.equals("claude") || g.provedor.equals("codex") ? "○ " + g.rotulo().split(" · ")[0] + " · conecte sua conta"
                        : "○ " + g.rotulo().split(" · ")[0] + " · falta a chave");
                status.setTextColor(0xFFFDBA74);
                status.setOnClickListener(v -> abrirConfiguracoes());
                return;
            }
            status.setOnClickListener(null);
            status.setClickable(false);
            status.setText(s != null ? s : "● " + g.rotulo());
            status.setTextColor(s != null ? 0xFFC4B5FD : 0xFF6EE7B7);
        }

        void estado(int e) {
            gota.setEstado(e);
            if (avatar != null) avatar.setEstado(e);
        }

        /** Só troca de borda depois de passar 60% da largura rumo ao outro lado; antes disso, soltar abre o chat (bom em celular). */
        int ladoDe(float x, int largura, int ladoInicial) {
            float f = x / largura;
            return ladoInicial > 0 ? (f < 0.4f ? -1 : 1) : (f > 0.6f ? 1 : -1);
        }

        void ajustarTeclado(android.view.WindowInsets ins) {
            if (!painelAberto || lpPainel == null || raizPainel == null) return;
            boolean visivel = ins.isVisible(android.view.WindowInsets.Type.ime());
            int sobre = ins.getInsets(android.view.WindowInsets.Type.ime()).bottom;
            if (visivel && sobre > 0) {
                int[] loc = new int[2];
                raizPainel.getLocationOnScreen(loc);
                // a janela tem uma margem transparente (sombra) de 14dp: ela pode ficar atrás do teclado (que fica por cima e
                // recebe os toques), senão sobrava uma faixa vazia entre o chat e o teclado
                int topoTeclado = loc[1] + raizPainel.getHeight() - sobre + dp(14) - dp(4);
                int topoMin = ins.getInsets(android.view.WindowInsets.Type.statusBars()).top + dp(4);
                int alt = Math.max(dp(220), Math.min(lpPainel.height, topoTeclado - topoMin));
                lpPainel.y += (topoTeclado - alt) - loc[1];
                lpPainel.height = alt;
                tecladoAjustado = true;
                try { wm.updateViewLayout(raizPainel, lpPainel); } catch (Exception ignored) {}
            } else if (!visivel && tecladoAjustado) {
                tecladoAjustado = false;
                posicionarPainel();
                try { wm.updateViewLayout(raizPainel, lpPainel); } catch (Exception ignored) {}
            }
        }

        void posicionarPainel() {
            Rect b = limites();
            int m = dp(14);
            int w = Math.min(dp(400), b.width() - dp(24)) + 2 * m;
            int hh = Math.min(dp(600), (int) (b.height() * 0.66)) + 2 * m;
            lpPainel.width = w;
            lpPainel.height = hh;
            lpPainel.x = lado > 0 ? Math.max(0, lpGota.x - w + m / 2) : Math.min(b.width() - w, lpGota.x + lpGota.width - m / 2);
            int cyGota = lpGota.y + lpGota.height / 2;
            lpPainel.y = Math.max(dp(16), Math.min(cyGota - hh / 3, b.height() - hh - dp(56)));
        }

        TextView boasVindas;
        boolean boasVindasSemConta;

        void abrirPainel() {
            // a saudação foi feita antes de conectar a conta: troca pelo convite normal
            if (boasVindas != null && boasVindasSemConta && g.pronta) { boasVindas.setText(saudacao()); boasVindasSemConta = false; }
            if (painel == null) construirPainel();
            posicionarPainel();
            tirarEtiqueta();
            Sons.tocar(FloatService.this, R.raw.gota_pop);
            lpPainel.flags &= ~WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
            try { wm.addView(raizPainel, lpPainel); } catch (Exception e) { return; }
            painelAberto = true;
            gota.setNovidade(false);
            if (naoLidas > 0) lida();
            int cyGota = lpGota.y + lpGota.height / 2 - lpPainel.y;
            painel.setPivotX(lado > 0 ? lpPainel.width : 0);
            painel.setPivotY(Math.max(0, cyGota));
            painel.setAlpha(0f);
            painel.setScaleX(0.86f);
            painel.setScaleY(0.86f);
            painel.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(260).setInterpolator(new DecelerateInterpolator(2.2f)).start();
            rolarFim();
            campo.requestFocus();
        }

        void fecharPainel(boolean encaixar) {
            if (!painelAberto) return;
            painelAberto = false;
            h.post(FloatService.this::cutucar);
            final View raiz = raizPainel;
            painel.animate().alpha(0f).scaleX(0.9f).scaleY(0.9f).setDuration(170).setInterpolator(new DecelerateInterpolator())
                    .withEndAction(() -> { try { wm.removeView(raiz); } catch (Exception ignored) {} }).start();
            if (encaixar) h.postDelayed(() -> { if (!painelAberto) mover(true, () -> { if (!painelAberto && (!dockVisivel() || dockOculto)) gota.setVisibility(View.INVISIBLE); }); }, 120);
            else if (!dockVisivel()) gota.setVisibility(View.INVISIBLE);
        }

        TextView bolha(String s, boolean meu) {
            TextView t = new TextView(tela);
            java.util.List<JSONObject> acoes = meu ? new java.util.ArrayList<>() : Acoes.extrair(s);
            t.setText(meu ? s : Md.render(Acoes.semAcoes(s)));
            if (!meu && t.getText() instanceof android.text.Spanned && ((android.text.Spanned) t.getText()).getSpans(0, t.length(), android.text.style.URLSpan.class).length > 0) {
                t.setLinkTextColor(0xFF9DB8FF);
                t.setMovementMethod(android.text.method.LinkMovementMethod.getInstance());
            }
            t.setTextColor(Color.WHITE);
            t.setTextSize(prefs.getBoolean("simples", false) ? 19 : 15);
            t.setLineSpacing(0, 1.18f);
            t.setPadding(dp(14), dp(10), dp(14), dp(10));
            float r = dp(18), q = dp(6);
            GradientDrawable d;
            if (meu) {
                int[] cg = Gota.cores(g.cor);
                d = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{GotaViewMistura.escurecer(cg[0]), cg[1]});
                d.setCornerRadii(new float[]{r, r, q, q, r, r, r, r});
            } else {
                d = new GradientDrawable();
                d.setColor(BOLHA_ELE);
                d.setCornerRadii(new float[]{q, q, r, r, r, r, r, r});
            }
            t.setBackground(d);
            t.setMaxWidth((int) (dp(400) * 0.82));
            t.setOnLongClickListener(v -> {
                getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText(g.nome, t.getText()));
                Toast.makeText(FloatService.this, "Copiado", Toast.LENGTH_SHORT).show();
                return true;
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            lp.gravity = meu ? Gravity.END : Gravity.START;
            lp.topMargin = dp(8);
            mensagens.addView(t, lp);
            for (JSONObject a : acoes) mensagens.addView(botaoAcao(a));
            java.util.List<String> ops = meu ? new java.util.ArrayList<>() : Acoes.opcoes(s);
            if (!ops.isEmpty()) mensagens.addView(linhaOpcoes(ops));
            if (gravarHist) registrar(s, meu);
            t.setAlpha(0f);
            t.setTranslationY(dp(8));
            t.animate().alpha(1f).translationY(0).setDuration(200).start();
            rolarFim();
            return t;
        }

        String chaveLembrete(JSONObject a) { return g.id + ":" + Integer.toHexString(a.toString().hashCode()); }

        boolean lembreteFeito(JSONObject a) { return prefs.getStringSet("lembretes_feitos", java.util.Collections.emptySet()).contains(chaveLembrete(a)); }

        void criarLembrete(JSONObject a, View botao, TextView rot) {
            if (!botao.isEnabled()) return;
            botao.setEnabled(false);
            rede.submit(() -> {
                try {
                    JSONObject q = new JSONObject(a.toString()).put("gota", g.id);
                    JSONObject res = Cerebro.chamar(FloatService.this, "/lembretes/criar", q, 20000, null);
                    JSONObject l = res.optJSONObject("lembrete");
                    h.post(() -> {
                        if (l != null) {
                            java.util.Set<String> f = new java.util.HashSet<>(prefs.getStringSet("lembretes_feitos", java.util.Collections.emptySet()));
                            if (f.size() > 300) f.clear();
                            f.add(chaveLembrete(a));
                            prefs.edit().putStringSet("lembretes_feitos", f).apply();
                            rot.setText("✓ " + (a.optString("tarefa").isEmpty() ? "Lembrete criado" : "Rotina criada"));
                            botao.setAlpha(0.75f);
                            Toast.makeText(FloatService.this, l.optString("descricao"), Toast.LENGTH_LONG).show();
                        } else {
                            botao.setEnabled(true);
                            Toast.makeText(FloatService.this, res.optString("erro", "Não consegui criar"), Toast.LENGTH_LONG).show();
                        }
                    });
                } catch (Exception e) {
                    h.post(() -> { botao.setEnabled(true); Toast.makeText(FloatService.this, "Não consegui: " + e.getMessage(), Toast.LENGTH_LONG).show(); });
                }
            });
        }

        /** Arquivo criado pela IA (planilha, PDF…): pergunta ao Android o endereço dele e abre a lista "abrir com / compartilhar". */
        void abrirArquivo(JSONObject a) {
            java.io.File f;
            try { f = Acoes.arquivo(a); }
            catch (Exception e) { Toast.makeText(FloatService.this, "Não consegui: " + e.getMessage(), Toast.LENGTH_LONG).show(); return; }
            String tipo = Acoes.tipo(f);
            android.media.MediaScannerConnection.scanFile(FloatService.this, new String[]{f.getPath()}, new String[]{tipo}, (cam, uri) -> h.post(() -> {
                if (uri == null) { Toast.makeText(FloatService.this, "O Android não achou o arquivo", Toast.LENGTH_LONG).show(); return; }
                Intent ver = new Intent(Intent.ACTION_VIEW).setDataAndType(uri, tipo).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                Intent env = new Intent(Intent.ACTION_SEND).setType(tipo).putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                Intent esc = Intent.createChooser(ver, f.getName()).putExtra(Intent.EXTRA_INITIAL_INTENTS, new android.os.Parcelable[]{
                        Intent.createChooser(env, "Compartilhar")}).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_GRANT_READ_URI_PERMISSION);
                fecharPainel(true);
                try { startActivity(esc); }
                catch (Exception e) { Toast.makeText(FloatService.this, "Não achei um app para abrir esse arquivo", Toast.LENGTH_LONG).show(); }
            }));
        }

        /** Botão de uma ação preparada pela IA: o toque é a confirmação (abre o app certo já preenchido). */
        /** Abre o app certo já preenchido (botão de ação ou pedido do cérebro logo depois de um toque da pessoa). */
        void executarAcao(JSONObject a) {
            try {
                Intent i = Acoes.intent(FloatService.this, a).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                fecharPainel(true);
                startActivity(i, android.app.ActivityOptions.makeBasic().setLaunchDisplayId(telaAtual).toBundle());
            } catch (android.content.ActivityNotFoundException e) {
                Toast.makeText(FloatService.this, "Não achei um app para isso neste aparelho", Toast.LENGTH_LONG).show();
            } catch (Exception e) {
                Toast.makeText(FloatService.this, "Não consegui: " + e.getMessage(), Toast.LENGTH_LONG).show();
            }
        }

        View botaoAcao(JSONObject a) {
            LinearLayout b = new LinearLayout(tela);
            b.setOrientation(LinearLayout.VERTICAL);
            int[] cg = Gota.cores(g.cor);
            GradientDrawable d = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{GotaViewMistura.escurecer(cg[0]), cg[1]});
            d.setCornerRadius(dp(16));
            b.setBackground(d);
            b.setPadding(dp(14), dp(9), dp(14), dp(9));
            TextView r = new TextView(tela);
            r.setText(Acoes.rotulo(a));
            r.setTextColor(Color.WHITE);
            r.setTextSize(15);
            r.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL));
            b.addView(r);
            String det = Acoes.detalhe(a);
            if (det != null && !det.trim().isEmpty()) {
                TextView dt = new TextView(tela);
                dt.setText(det.trim());
                dt.setTextColor(Color.argb(210, 255, 255, 255));
                dt.setTextSize(12);
                dt.setMaxLines(2);
                b.addView(dt);
            }
            if (a.optString("acao").equals("lembrete") && lembreteFeito(a)) {   // já criado antes (a conversa foi recarregada)
                r.setText("✓ " + (a.optString("tarefa").isEmpty() ? "Lembrete criado" : "Rotina criada"));
                b.setAlpha(0.75f);
                b.setEnabled(false);
            }
            b.setOnClickListener(v -> {
                if (a.optString("acao").equals("lembrete")) { criarLembrete(a, b, r); return; }
                if (a.optString("acao").equals("arquivo")) { abrirArquivo(a); return; }
                if (a.optString("acao").equals("copiar")) {
                    getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText(g.nome, a.optString("texto")));
                    Toast.makeText(FloatService.this, "Copiado", Toast.LENGTH_SHORT).show();
                    return;
                }
                executarAcao(a);
            });
            b.setMinimumWidth(dp(200));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            lp.gravity = Gravity.START;
            lp.topMargin = dp(6);
            b.setAlpha(0f);
            b.animate().alpha(1f).setDuration(250).setStartDelay(120).start();
            return wrap(b, lp);
        }

        private View wrap(View v, LinearLayout.LayoutParams lp) { v.setLayoutParams(lp); return v; }

        /** Escolhas da IA ([[opções: …]]): o toque manda o texto da escolha como mensagem. Confirmações de e-mail e agenda
         *  ("Enviar e-mail 1a2b", "Salvar na agenda 1a2b"…) são executadas pelo cérebro só nesse toque. */
        View linhaOpcoes(java.util.List<String> ops) {
            LinearLayout col = new LinearLayout(tela);
            col.setOrientation(LinearLayout.VERTICAL);
            int[] cg = Gota.cores(g.cor);
            for (int i = 0; i < ops.size(); i++) {
                final String o = ops.get(i);
                String vis = o.replaceAll("\\s+[0-9a-f]{4}$", "");   // o código do pedido vai na mensagem, não precisa aparecer no botão
                TextView b = botaoTexto(vis, 0xFF303035, () -> {});
                if (i == 0) {
                    GradientDrawable d = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{GotaViewMistura.escurecer(cg[0]), cg[1]});
                    d.setCornerRadius(dp(18));
                    b.setBackground(d);
                }
                b.setPadding(dp(16), dp(9), dp(16), dp(9));
                b.setOnClickListener(v -> {
                    if (ocupado) { Toast.makeText(FloatService.this, "Espere eu terminar a resposta", Toast.LENGTH_SHORT).show(); return; }
                    for (int k = 0; k < col.getChildCount(); k++) { col.getChildAt(k).setEnabled(false); col.getChildAt(k).setAlpha(0.45f); }
                    v.setAlpha(1f);
                    enviarTexto(vis.equals(o) ? o : vis + " (" + o.substring(o.length() - 4) + ")", o);
                });
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
                lp.topMargin = dp(6);
                col.addView(b, lp);
            }
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            lp.gravity = Gravity.START;
            col.setLayoutParams(lp);
            col.setAlpha(0f);
            col.animate().alpha(1f).setDuration(250).setStartDelay(120).start();
            return col;
        }

        View bolhaDigitando() {
            FrameLayout f = new FrameLayout(tela);
            GradientDrawable d = new GradientDrawable();
            d.setColor(BOLHA_ELE);
            float r = dp(18), q = dp(6);
            d.setCornerRadii(new float[]{q, q, r, r, r, r, r, r});
            f.setBackground(d);
            f.addView(new Digitando(tela), new FrameLayout.LayoutParams(dp(56), dp(38)));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            lp.gravity = Gravity.START;
            lp.topMargin = dp(8);
            if (!podeParar()) {
                mensagens.addView(f, lp);
                rolarFim();
                return f;
            }
            // gotas do Claude/ChatGPT: botão "Parar" ao lado do pensando
            LinearLayout linha = new LinearLayout(tela);
            linha.setOrientation(LinearLayout.HORIZONTAL);
            linha.setGravity(Gravity.CENTER_VERTICAL);
            linha.addView(f, new LinearLayout.LayoutParams(-2, -2));
            TextView parar = botaoTexto("Parar", 0xFF303035, null);
            parar.setTextSize(13);
            parar.setPadding(dp(14), dp(7), dp(14), dp(7));
            parar.setOnClickListener(v -> { v.setEnabled(false); v.setAlpha(0.5f); parar(); });
            LinearLayout.LayoutParams lb = new LinearLayout.LayoutParams(-2, -2);
            lb.leftMargin = dp(8);
            linha.addView(parar, lb);
            mensagens.addView(linha, lp);
            rolarFim();
            return linha;
        }

        // ----- parar / corrigir a gota no meio da resposta (rotas /parar e /corrigir do cérebro) -----

        /** Só as gotas que rodam o Claude Code ou o Codex podem ser paradas (a Automática usa um dos dois). */
        boolean podeParar() { return !remota() && (g.provedor.equals("claude") || g.provedor.equals("codex") || g.provedor.equals("auto")); }

        /** Conta os envios: um /chat substituído por um /corrigir não mexe mais na tela quando volta. */
        int geracao = 0;
        View linhaCorrigir, digitandoAtual;

        void parar() {
            definirStatus("parando…");
            final String gid = g.id, sid = servidor;
            rede.submit(() -> {
                try {
                    if (sid != null) Cerebro.chamar(FloatService.this, "/servidores/parar", new JSONObject().put("servidor", sid).put("gota", gid), 30000, null);
                    else Cerebro.chamar(FloatService.this, "/parar", new JSONObject().put("gota", gid), 15000, null);
                }
                catch (Exception ignored) {}
            });
        }

        void tirarCorrigir() {
            if (linhaCorrigir != null) { mensagens.removeView(linhaCorrigir); linhaCorrigir = null; }
        }

        /** Mensagem nova com a gota ocupada: "Corrigir agora" para a resposta e manda a correção na mesma conversa;
         *  "Pôr na fila" mostra a mensagem marcada "na fila" e manda junto com as outras quando ela terminar. */
        void oferecerCorrigir(String texto) {
            tirarCorrigir();
            LinearLayout l = new LinearLayout(tela);
            l.setOrientation(LinearLayout.HORIZONTAL);
            int[] cg = Gota.cores(g.cor);
            TextView agora = botaoTexto("✎  Corrigir agora", cg[1], () -> {
                tirarCorrigir();
                if (!ocupado) { enviar(); return; }   // a resposta já chegou: vira mensagem normal
                String t = campo.getText().toString().trim();
                if (t.isEmpty()) return;
                campo.setText("");
                definirStatus("✎ corrigindo o rumo…");
                enviarAgora(t, t, null, null, "/corrigir");
            });
            TextView esperar = botaoTexto("Pôr na fila", 0xFF303035, () -> {
                tirarCorrigir();
                String t = campo.getText().toString().trim();
                if (t.isEmpty()) return;
                campo.setText("");
                if (!ocupado) { enviarTexto(t, t); return; }   // a resposta já chegou: vira mensagem normal
                porNaFila(t);
            });
            for (TextView b : new TextView[]{agora, esperar}) { b.setTextSize(13); b.setPadding(dp(14), dp(7), dp(14), dp(7)); }
            l.addView(agora, new LinearLayout.LayoutParams(-2, -2));
            LinearLayout.LayoutParams lb = new LinearLayout.LayoutParams(-2, -2);
            lb.leftMargin = dp(8);
            l.addView(esperar, lb);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            lp.gravity = Gravity.END;
            lp.topMargin = dp(6);
            mensagens.addView(l, lp);
            linhaCorrigir = l;
            l.setAlpha(0f);
            l.animate().alpha(1f).setDuration(200).start();
            rolarFim();
        }

        // ----- fila: mensagens escritas enquanto a gota responde vão todas juntas quando ela terminar -----

        /** Textos na fila e as marquinhas "na fila" das bolhas (tiradas quando a fila é enviada). */
        final List<String> fila = new ArrayList<>();
        final List<View> marcasFila = new ArrayList<>();

        void porNaFila(String t) {
            boolean antes = gravarHist;
            gravarHist = false;   // vai para o histórico só quando for enviada de verdade
            bolha(t, true);
            gravarHist = antes;
            TextView marca = new TextView(tela);
            marca.setText("na fila");
            marca.setTextSize(11);
            marca.setTextColor(0xFFC4B5FD);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            lp.gravity = Gravity.END;
            lp.topMargin = dp(2);
            lp.rightMargin = dp(6);
            mensagens.addView(marca, lp);
            fila.add(t);
            marcasFila.add(marca);
            definirStatus(fila.size() + (fila.size() == 1 ? " mensagem" : " mensagens") + " na fila: mando assim que eu terminar");
            rolarFim();
        }

        /** Resposta chegou (ou foi parada): manda a fila inteira numa mensagem só. */
        void mandarFila() {
            if (fila.isEmpty() || ocupado) return;
            for (View m : marcasFila) mensagens.removeView(m);
            marcasFila.clear();
            for (String t : fila) registrar(t, true);
            String junto = "[Mandei estas mensagens enquanto você respondia:]\n- " + String.join("\n- ", fila);
            fila.clear();
            enviarAgora(null, junto, null, null, "/chat");
        }

        void rolarFim() { if (rolagem != null) rolagem.post(() -> rolagem.fullScroll(View.FOCUS_DOWN)); }

        void enviar() {
            String texto = campo.getText().toString().trim();
            if (ocupado && !texto.isEmpty() && anexos.isEmpty()) {
                if (podeParar()) oferecerCorrigir(texto);
                else { campo.setText(""); porNaFila(texto); }   // gotas de API não param: vai direto para a fila
                return;
            }
            if ((texto.isEmpty() && anexos.isEmpty()) || ocupado) return;
            campo.setText("");
            enviarTexto(texto, texto);
        }

        void enviarTexto(String mostrar, String texto) { enviarTexto(mostrar, texto, null, null); }

        /** extra: campos a mais para o /chat (relogio, bloqueado); depois: recebe a resposta (relógio, tela de falar). */
        void enviarTexto(String mostrar, String texto, JSONObject extra, java.util.function.Consumer<String> depois) {
            if ((texto.isEmpty() && anexos.isEmpty()) || ocupado) {
                if (depois != null) depois.accept(ocupado ? "Estou terminando outra resposta. Tente de novo em instantes." : "");
                return;
            }
            enviarAgora(mostrar, texto, extra, depois, "/chat");
        }

        /** rota "/chat" ou "/corrigir" (este só com a gota ocupada: substitui a espera atual). */
        void enviarAgora(String mostrar, String texto, JSONObject extra, java.util.function.Consumer<String> depois, String rota) {
            ocupado = true;
            final int minha = ++geracao;
            if (digitandoAtual != null) { mensagens.removeView(digitandoAtual); digitandoAtual = null; }
            JSONArray ax = new JSONArray();
            StringBuilder nomesAx = new StringBuilder();
            for (String[] a : anexos) { ax.put(a[0]); nomesAx.append("\nAnexo: ").append(a[1]); }
            anexos.clear();
            montarAnexos();
            if (mostrar != null) bolha((mostrar + nomesAx).trim(), true);
            else if (nomesAx.length() > 0) bolha(nomesAx.toString().trim(), true);   // null: o texto já está na conversa (fila)
            View digitando = bolhaDigitando();
            digitandoAtual = digitando;
            estado(GotaView.PENSANDO);
            if (rota.equals("/chat")) definirStatus("pensando…");
            final String gid = g.id;
            if (remota()) { enviarRemoto(minha, digitando, mostrar, texto, ax, depois); return; }
            rede.submit(() -> {
                String r;
                JSONObject abrir = null;   // ação que o cérebro manda executar já (ex.: "Abrir no app de e-mail" tocado)
                Apps.sincronizar(FloatService.this);
                EmailApp.enviar(FloatService.this, true);   // e-mails que chegaram com o cérebro desligado
                MaosPonte.paradoAte = 0;   // nova mensagem: a pessoa voltou a falar com a gota
                try {
                    JSONObject q = new JSONObject().put("gota", gid).put("texto", texto).put("anexos", ax);
                    if (extra != null) for (java.util.Iterator<String> k = extra.keys(); k.hasNext(); ) { String n = k.next(); q.put(n, extra.get(n)); }
                    JSONObject res = Cerebro.chamar(FloatService.this, rota, q, 30 * 60 * 1000, s -> h.post(() -> definirStatus(s)));
                    r = res.optString("resposta", "(sem resposta)");
                    abrir = res.optJSONObject("abrir");
                } catch (Exception e) {
                    r = "Ops, não consegui responder: " + e.getMessage();
                }
                final String fim = r;
                final JSONObject abrirJa = abrir;
                h.post(() -> concluir(minha, digitando, fim, abrirJa, depois));
            });
        }

        /** A resposta chegou (pelo /chat daqui ou, nas gotas de outro servidor, pelo aviso "conversa"): mostra e reage. */
        void concluir(int minha, View digitando, String fim, JSONObject abrirJa, java.util.function.Consumer<String> depois) {
            mensagens.removeView(digitando);
            if (minha != geracao) {   // foi substituída por uma correção: a nova resposta é que vale
                if (depois != null) depois.accept(fim);
                return;
            }
            digitandoAtual = null;
            tirarCorrigir();
            ocupado = false;
            h.removeCallbacks(fimTrabalho);
            tirarEtiqueta();
            bolha(fim, false);
            if (abrirJa != null && Acoes.rotulo(abrirJa) != null) executarAcao(abrirJa);   // o toque no botão foi agora
            if (depois != null) depois.accept(fim);
            if (!painelAberto && depois == null) { Sons.tocar(FloatService.this, R.raw.gota_msg); etiqueta("Respondi! Toque para ver", 6000); }
            definirStatus(null);
            estado(GotaView.FALANDO);
            if (!painelAberto) gota.setNovidade(true);
            if (falar && depois == null) dizer(Md.plano(Acoes.semAcoes(fim)));
            h.postDelayed(() -> { if (gota.getEstado() == GotaView.FALANDO) estado(GotaView.FELIZ); },
                    Math.min(Math.max(fim.length() * 50L, 1400L), 6000L));
            if (!fila.isEmpty()) h.postDelayed(this::mandarFila, 700);
            if (painelAberto) lida();   // viu a resposta aqui: não conta como não lida
        }

        // ----- gotas de outro servidor: manda pelo cérebro daqui e espera a resposta chegar como aviso -----

        View esperaRemota;
        String chegouAntes;
        java.util.function.Consumer<String> depoisRemoto;
        final Runnable desistirRemoto = () -> {
            if (esperaRemota == null) return;
            View d = esperaRemota;
            esperaRemota = null;
            concluir(geracao, d, "O " + (servidorNome.isEmpty() ? "outro servidor" : servidorNome) + " ainda não respondeu. Quando responder, a mensagem aparece aqui.", null, depoisRemoto);
            depoisRemoto = null;
        };

        /** Textos mandados deste painel há pouco: o eco "eu" que volta do cérebro não aparece duas vezes. */
        final java.util.Map<String, Long> enviadosAqui = new java.util.HashMap<>();

        void lembrarEnviado(String t) {
            long agora = System.currentTimeMillis();
            enviadosAqui.values().removeIf(x -> agora - x > 180000);
            if (t != null) enviadosAqui.put(t.trim(), agora);
        }

        /** Alguém escreveu nesta conversa em outro aparelho (ou na janela do PC): aparece aqui também. */
        void mensagemDeOutroAparelho(JSONObject m) {
            String t = m.optString("texto").trim();
            lembrarEnviado(null);
            String semAnexo = t.replace("\n\n(com anexo)", "").trim();
            if (enviadosAqui.remove(t) != null || enviadosAqui.remove(semAnexo) != null || (t.equals("(anexo)") && !enviadosAqui.isEmpty())) return;   // fui eu, deste painel
            String origem = m.optString("origem");
            if (!remota() && !origem.startsWith("remoto:")) return;   // gota daqui: o que veio do próprio app já está na tela
            if (painel == null) return;   // a conversa aparece inteira quando o painel abrir
            String de = origem.startsWith("remoto:") ? origem.substring(7) : origem.equals("app") ? "" : origem;
            bolha((de.isEmpty() || de.equals("historico") ? "" : "Pelo " + de + ": ") + t, true);
            if (!ocupado) estado(GotaView.PENSANDO);
        }

        void enviarRemoto(int minha, View digitando, String mostrar, String texto, JSONArray ax, java.util.function.Consumer<String> depois) {
            final String sid = servidor, gid = g.id;
            lembrarEnviado(texto);
            if (mostrar != null) lembrarEnviado(mostrar);
            rede.submit(() -> {
                String erro = null;
                try {
                    JSONObject q = new JSONObject().put("servidor", sid).put("gota", gid).put("texto", texto).put("anexos", ax);
                    if (mostrar != null && !mostrar.equals(texto)) q.put("mostrar", mostrar);
                    JSONObject res = Cerebro.chamar(FloatService.this, "/servidores/enviar", q, 90000, null);
                    if (res.has("erro")) erro = res.optString("erro");
                } catch (Exception e) { erro = e.getMessage(); }
                final String er = erro;
                h.post(() -> {
                    if (minha != geracao) return;
                    if (chegouAntes != null) { String t = chegouAntes; chegouAntes = null; concluir(minha, digitando, t, null, depois); return; }
                    if (er != null) { concluir(minha, digitando, "Ops, não consegui mandar para o " + (servidorNome.isEmpty() ? "outro servidor" : servidorNome) + ": " + er, null, depois); return; }
                    esperaRemota = digitando;
                    depoisRemoto = depois;
                    h.removeCallbacks(desistirRemoto);
                    h.postDelayed(desistirRemoto, 15 * 60 * 1000);
                });
            });
        }

        /** Conversa de uma gota de outro servidor: as últimas mensagens vêm de lá (nada fica salvo neste aparelho). */
        void carregarRemoto() {
            TextView carregando = bolha("Abrindo a conversa com o " + (servidorNome.isEmpty() ? "outro servidor" : servidorNome) + "…", false);
            final String sid = servidor, gid = g.id;
            rede.submit(() -> {
                JSONArray l = null;
                String erro = null;
                try {
                    JSONObject r = Cerebro.chamar(FloatService.this, "/servidores/historico",
                            new JSONObject().put("servidor", sid).put("gota", gid).put("limite", 40), 60000, null);
                    if (r.has("erro")) erro = r.optString("erro"); else { l = r.optJSONArray("mensagens"); maisAntigas = r.optBoolean("mais"); }
                } catch (Exception e) { erro = e.getMessage(); }
                final JSONArray ms = l;
                final String er = erro;
                h.post(() -> {
                    if (mensagens == null) return;
                    mensagens.removeView(carregando);
                    if (er != null) { bolha("Não consegui abrir a conversa: " + er, false); return; }
                    int n = mostrarHistoricoRemoto(ms, false);
                    if (n == 0 && !maisAntigas) bolha(saudacao(), false);
                    rolagem.post(() -> rolagem.fullScroll(View.FOCUS_DOWN));
                });
            });
        }

        boolean maisAntigas = false;
        double primeiraT = 0;
        TextView botaoAntigas;

        /** Põe as mensagens do outro servidor na tela (no fim, ou no começo quando são as mais antigas). */
        int mostrarHistoricoRemoto(JSONArray ms, boolean noComeco) {
            if (botaoAntigas != null) { mensagens.removeView(botaoAntigas); botaoAntigas = null; }
            int antes = mensagens.getChildCount(), n = 0;
            for (int i = 0; ms != null && i < ms.length(); i++) {
                JSONObject m = ms.optJSONObject(i);
                if (m == null) continue;
                double tm = m.optDouble("t", 0);
                if (tm > 0 && (primeiraT == 0 || tm < primeiraT)) primeiraT = tm;
                String de = m.optString("de");
                if (de.equals("eu") || de.equals("ela")) { bolha(m.optString("texto"), de.equals("eu")); n++; }
                else if (de.equals("sistema") && !m.optString("texto").isEmpty()) { divisor(m.optString("texto")); n++; }
            }
            if (noComeco) {   // move o que acabou de entrar (no fim) para o topo, na mesma ordem
                int depois = mensagens.getChildCount();
                java.util.List<View> novas = new java.util.ArrayList<>();
                for (int i = antes; i < depois; i++) novas.add(mensagens.getChildAt(i));
                for (View v : novas) mensagens.removeView(v);
                for (int i = 0; i < novas.size(); i++) mensagens.addView(novas.get(i), i);
            }
            if (maisAntigas) {
                botaoAntigas = new TextView(tela);
                botaoAntigas.setText("Carregar mensagens mais antigas");
                botaoAntigas.setTextColor(0xB3FFFFFF);
                botaoAntigas.setTextSize(13);
                botaoAntigas.setGravity(Gravity.CENTER);
                botaoAntigas.setPadding(dp(10), dp(10), dp(10), dp(6));
                botaoAntigas.setOnClickListener(v -> carregarAntigas());
                mensagens.addView(botaoAntigas, 0, new LinearLayout.LayoutParams(-1, -2));
            }
            return n;
        }

        void divisor(String t) {
            TextView d = new TextView(tela);
            d.setText(t);
            d.setTextColor(0x80FFFFFF);
            d.setTextSize(11.5f);
            d.setGravity(Gravity.CENTER);
            d.setPadding(dp(8), dp(10), dp(8), dp(2));
            mensagens.addView(d, new LinearLayout.LayoutParams(-1, -2));
        }

        void carregarAntigas() {
            if (botaoAntigas == null) return;
            botaoAntigas.setText("Carregando…");
            botaoAntigas.setEnabled(false);
            final String sid = servidor, gid = g.id;
            final double antes = primeiraT;
            rede.submit(() -> {
                JSONArray l = null;
                boolean mais = false;
                try {
                    JSONObject r = Cerebro.chamar(FloatService.this, "/servidores/historico",
                            new JSONObject().put("servidor", sid).put("gota", gid).put("limite", 40).put("antes", antes), 60000, null);
                    l = r.optJSONArray("mensagens");
                    mais = r.optBoolean("mais");
                } catch (Exception ignored) {}
                final JSONArray ms = l;
                final boolean m2 = mais;
                h.post(() -> {
                    if (mensagens == null) return;
                    if (ms == null) { if (botaoAntigas != null) { botaoAntigas.setText("Não consegui carregar. Toque para tentar de novo"); botaoAntigas.setEnabled(true); } return; }
                    maisAntigas = m2;
                    mostrarHistoricoRemoto(ms, true);
                });
            });
        }

        // ----- não lidas (anel do dock) -----

        void marcarNaoLidas(int n) {
            if (n > naoLidas) cutucar();   // novidade: o dock oculto aparece
            naoLidas = Math.max(0, n);
            gota.setAnel(naoLidas);
        }

        /** Marca a conversa como lida no cérebro (daqui ou do outro servidor); ele avisa os outros aparelhos. */
        void lida() {
            marcarNaoLidas(0);
            final String sid = servidor, gid = g.id;
            rede.submit(() -> {
                try {
                    if (sid == null) Cerebro.chamar(FloatService.this, "/conversas/lida", new JSONObject().put("gota", gid), 10000, null);
                    else Cerebro.chamar(FloatService.this, "/servidores/lida", new JSONObject().put("servidor", sid).put("gota", gid), 30000, null);
                } catch (Exception ignored) {}   // cérebro antigo: sem contador
            });
        }

        /** Mensagem nova na conversa desta gota no cérebro (aviso "conversa"). */
        void conversa(JSONObject m) {
            if (m == null) return;
            if ("eu".equals(m.optString("de"))) { mensagemDeOutroAparelho(m); return; }
            if (!"ela".equals(m.optString("de"))) return;
            String texto = m.optString("texto");
            if (!remota() && m.optString("origem").startsWith("remoto:") && painel != null) {   // resposta a quem escreveu de outro aparelho
                bolha(texto, false);
                if (painelAberto) { lida(); return; }
                marcarNaoLidas(naoLidas + 1);
                gota.splat();
                return;
            }
            if (remota() && esperaRemota == null && ocupado) { chegouAntes = texto; return; }   // chegou antes do "aceito"
            if (remota() && esperaRemota != null) {   // a resposta do que foi mandado daqui
                View d = esperaRemota;
                esperaRemota = null;
                h.removeCallbacks(desistirRemoto);
                java.util.function.Consumer<String> dep = depoisRemoto;
                depoisRemoto = null;
                concluir(geracao, d, texto, null, dep);
                return;
            }
            if (ocupado) return;   // é a resposta do pedido feito aqui mesmo (chega também pelo /chat)
            if (remota()) {
                if (painel != null) bolha(texto, false);
                if (painelAberto) { lida(); return; }
            } else if (painelAberto) return;
            marcarNaoLidas(naoLidas + 1);
            gota.splat();
        }

        void abrir() {
            if (painelAberto) return;
            h.removeCallbacks(toqueSimples);
            if (gota.getVisibility() != View.VISIBLE) {   // dock escondido (ex.: app da Gota aberto): a gota do chat aparece junto
                gota.animate().cancel(); gota.setAlpha(1f); gota.setTranslationX(0); gota.setVisibility(View.VISIBLE);
            }
            if (encaixada) mover(false, this::abrirPainel); else abrirPainel();
        }

        // ----- etiqueta: o balãozinho ao lado da gota com o que ela está fazendo -----

        void etiqueta(String s, long ms) {
            if (!painelAberto && !dockVisivel()) return;   // dock escondido: sem balãozinho
            if (!painelAberto) cutucar();
            if (painelAberto) {
                definirStatus(s);
                h.removeCallbacks(voltarStatus);
                if (ms > 0) h.postDelayed(voltarStatus, ms);
                return;
            }
            if (etiqueta == null) {
                etiqueta = new TextView(tela);
                GradientDrawable d = fundo(0xF21E1E21, 10);
                d.setStroke(dp(1), Color.argb(40, 255, 255, 255));
                etiqueta.setBackground(d);
                etiqueta.setTextColor(Color.WHITE);
                etiqueta.setTextSize(13);
                etiqueta.setMaxLines(2);
                etiqueta.setEllipsize(android.text.TextUtils.TruncateAt.END);
                etiqueta.setMaxWidth(dp(270));
                etiqueta.setPadding(dp(12), dp(8), dp(12), dp(8));
                lpEtiqueta = new WindowManager.LayoutParams(-2, -2, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                                | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS, PixelFormat.TRANSLUCENT);
                lpEtiqueta.gravity = Gravity.TOP | Gravity.START;
            }
            etiqueta.setText(s);
            etiqueta.measure(View.MeasureSpec.makeMeasureSpec(dp(270), View.MeasureSpec.AT_MOST), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
            int w = etiqueta.getMeasuredWidth(), hh = etiqueta.getMeasuredHeight();
            lpEtiqueta.x = lado > 0 ? lpGota.x - w - dp(2) : lpGota.x + lpGota.width + dp(2);
            lpEtiqueta.y = lpGota.y + lpGota.height / 2 - hh / 2;
            try {
                if (etiqueta.getParent() == null) {
                    wm.addView(etiqueta, lpEtiqueta);
                    etiqueta.setAlpha(0f);
                    etiqueta.setTranslationX(lado * dp(10));
                    etiqueta.animate().alpha(1f).translationX(0).setDuration(200).start();
                } else wm.updateViewLayout(etiqueta, lpEtiqueta);
            } catch (Exception ignored) {}
            h.removeCallbacks(tirarEtiquetaR);
            if (ms > 0) h.postDelayed(tirarEtiquetaR, ms);
        }

        void tirarEtiqueta() {
            h.removeCallbacks(tirarEtiquetaR);
            if (etiqueta != null && etiqueta.getParent() != null) { try { wm.removeView(etiqueta); } catch (Exception ignored) {} }
        }

        /** O status vem do que a IA está rodando, às vezes técnico e em inglês ("Rodando: Install skill…"): vira "Trabalhando…". */
        String statusClaro(String t) {
            if (t == null) return "";
            if (t.matches("(?is)^(rodando\\b|(running|reading|searching|fetching|writing|editing|using|install|run|read|search|fetch|write|edit|list|check|create|update|download|open)\\b).*"))
                return "Trabalhando…";
            return t;
        }

        void trabalhando(String txt, String origem) {
            if (origem.equals("gota") && !ocupado) return;   // resto de uma conversa que já respondeu
            if (gota.getEstado() != GotaView.PRECISA) estado(GotaView.PENSANDO);
            if (aprovacoes.isEmpty()) etiqueta(origem.equals("terminal") ? "Terminal: " + txt : statusClaro(txt), 0);
            h.removeCallbacks(fimTrabalho);
            h.postDelayed(fimTrabalho, 120000);
            if (origem.equals("terminal")) widget(txt, false);
        }

        void pronto(String txt, String origem) {
            h.removeCallbacks(fimTrabalho);
            if (origem.equals("terminal")) {
                if (!ocupado && aprovacoes.isEmpty()) estado(GotaView.FELIZ);
                etiqueta("✓ " + (txt.isEmpty() ? "Terminei" : txt), 9000);
                Sons.tocar(FloatService.this, R.raw.gota_pronto);
                widget("✓ " + (txt.isEmpty() ? "Terminei" : txt), true);
            } else if (origem.equals("gota")) {
                if (!ocupado) tirarEtiqueta();
            } else {
                tirarEtiqueta();
                if (!ocupado && gota.getEstado() == GotaView.PENSANDO) estado(GotaView.PARADO);
            }
        }

        // ----- aprovações do Claude do terminal -----

        void pedirAprovacao(JSONObject e) {
            for (JSONObject x : aprovacoes) if (x.optString("id").equals(e.optString("id"))) return;
            aprovacoes.add(e);
            estado(GotaView.PRECISA);
            cutucar();
            tirarEtiqueta();
            Sons.tocar(FloatService.this, R.raw.gota_alerta);
            mostrarCartao();
            widget("O Claude precisa da sua permissão", true);
        }

        void aprovacaoResolvida(String id) {
            boolean mudou = aprovacoes.removeIf(x -> x.optString("id").equals(id));
            if (!mudou) return;
            mostrarCartao();
            if (aprovacoes.isEmpty() && gota.getEstado() == GotaView.PRECISA) estado(GotaView.PENSANDO);
        }

        void removerCartao() {
            if (cartao != null) { try { wm.removeView(cartao); } catch (Exception ignored) {} cartao = null; }
        }

        TextView botaoTexto(String s, int cor, Runnable acao) {
            TextView b = new TextView(tela);
            b.setText(s);
            b.setTextColor(Color.WHITE);
            b.setTextSize(14);
            b.setGravity(Gravity.CENTER);
            b.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL));
            b.setBackground(fundo(cor, 24));
            b.setPadding(dp(8), dp(10), dp(8), dp(10));
            b.setMinimumHeight(dp(48));   // alvo de toque de 48dp (Negar / Permitir)
            b.setOnClickListener(v -> acao.run());
            return b;
        }

        void mostrarCartao() {
            removerCartao();
            if (aprovacoes.isEmpty()) return;
            JSONObject e = aprovacoes.get(0);
            String id = e.optString("id");
            LinearLayout c = new LinearLayout(tela);
            c.setOrientation(LinearLayout.VERTICAL);
            GradientDrawable fc = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{FUNDO_1, FUNDO_2});
            fc.setCornerRadius(dp(14));
            fc.setStroke(dp(2), 0xFFF97316);
            c.setBackground(fc);
            c.setPadding(dp(16), dp(14), dp(16), dp(14));
            TextView t1 = new TextView(tela);
            t1.setText("A Gota pede sua permissão" + (aprovacoes.size() > 1 ? " (" + aprovacoes.size() + ")" : ""));
            t1.setTextColor(0xFFFDBA74);
            t1.setTextSize(13);
            c.addView(t1);
            TextView t2 = new TextView(tela);
            t2.setText(Md.render(Acoes.semAcoes(e.optString("texto"))));
            t2.setTextColor(Color.WHITE);
            t2.setTextSize(15);
            t2.setPadding(0, dp(6), 0, dp(6));
            c.addView(t2);
            String det = e.optString("detalhe");
            if (!det.isEmpty()) {
                TextView t3 = new TextView(tela);
                t3.setText(det);
                t3.setTextColor(0xB3FFFFFF);
                t3.setTextSize(12);
                t3.setTypeface(android.graphics.Typeface.MONOSPACE);
                t3.setMaxLines(5);
                t3.setEllipsize(android.text.TextUtils.TruncateAt.END);
                t3.setBackground(fundo(CAMPO, 10));
                t3.setPadding(dp(10), dp(8), dp(10), dp(8));
                c.addView(t3);
            }
            LinearLayout bt = new LinearLayout(tela);
            bt.setPadding(0, dp(12), 0, 0);
            LinearLayout.LayoutParams lb = new LinearLayout.LayoutParams(0, -2, 1);
            lb.setMargins(dp(4), 0, dp(4), 0);
            bt.addView(botaoTexto("Negar", 0xFF303035, () -> responderAprovacao(id, "negar")), lb);
            bt.addView(botaoTexto("Permitir", 0xFFEA580C, () -> responderAprovacao(id, "permitir")), lb);
            c.addView(bt);
            Rect b = limites();
            int w = Math.min(dp(340), b.width() - dp(24));
            lpCartao = new WindowManager.LayoutParams(w, -2, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS, PixelFormat.TRANSLUCENT);
            lpCartao.gravity = Gravity.TOP | Gravity.START;
            lpCartao.x = Math.max(dp(8), Math.min(b.width() - w - dp(8), lado > 0 ? lpGota.x - w - dp(2) : lpGota.x + lpGota.width + dp(2)));
            lpCartao.y = Math.max(dp(24), Math.min(lpGota.y - dp(30), b.height() - dp(320)));
            cartao = c;
            try { wm.addView(c, lpCartao); } catch (Exception ex) { cartao = null; return; }
            c.setAlpha(0f);
            c.setScaleX(0.9f);
            c.setScaleY(0.9f);
            c.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(220).setInterpolator(new DecelerateInterpolator(2f)).start();
        }

        void responderAprovacao(String id, String resposta) {
            aprovacoes.removeIf(x -> x.optString("id").equals(id));
            mostrarCartao();
            if (aprovacoes.isEmpty()) estado(GotaView.PENSANDO);
            etiqueta(resposta.equals("permitir") ? "Permitido" : resposta.equals("negar") ? "Negado" : "Ok, responda no terminal", 3000);
            final String sid = servidor;
            rede.submit(() -> {
                try {
                    if (sid == null) Cerebro.chamar(FloatService.this, "/aprovacao", new JSONObject().put("id", id).put("resposta", resposta), 15000, null);
                    else {   // aprovação de outro servidor: vale a primeira resposta, de qualquer aparelho
                        JSONObject r = Cerebro.chamar(FloatService.this, "/servidores/aprovar", new JSONObject().put("servidor", sid).put("id", id).put("resposta", resposta), 30000, null);
                        if (!r.optBoolean("ok", true)) h.post(() -> etiqueta("Já tinha sido respondida em outro aparelho", 4000));
                    }
                } catch (Exception ignored) {}
            });
        }

        // ----- mensagens que chegam sozinhas (reunião transcrita, resumo da semana…) -----

        void mensagemAutomatica(JSONObject e) {
            if (painel == null) construirPainel();
            bolha(e.optString("texto"), false);
            String titulo = e.optString("titulo");
            if (!painelAberto) {
                gota.setNovidade(true);
                etiqueta((titulo.isEmpty() ? "Mensagem nova" : titulo), 9000);
                notificar(titulo, Md.plano(Acoes.semAcoes(e.optString("texto"))), e.optString("id"));
            }
            Sons.tocar(FloatService.this, R.raw.gota_msg);
            widget((titulo.isEmpty() ? "Mensagem nova" : titulo), true);
            String mid = e.optString("id");
            rede.submit(() -> { try { Cerebro.chamar(FloatService.this, "/caixa/lida", new JSONObject().put("id", mid), 15000, null); } catch (Exception ignored) {} });
        }

        void notificar(String titulo, String texto, String mid) {
            NotificationManager nm = getSystemService(NotificationManager.class);
            nm.createNotificationChannel(new NotificationChannel("gota_msgs", "Mensagens das gotas", NotificationManager.IMPORTANCE_DEFAULT));
            PendingIntent pi = PendingIntent.getService(FloatService.this, g.id.hashCode(),
                    new Intent(FloatService.this, FloatService.class).setAction("ABRIR").putExtra("gota", g.id),
                    PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
            Notification n = new Notification.Builder(FloatService.this, "gota_msgs")
                    .setSmallIcon(android.R.drawable.ic_dialog_email)
                    .setContentTitle(g.nome + (titulo.isEmpty() ? "" : " · " + titulo))
                    .setContentText(texto.length() > 120 ? texto.substring(0, 117) + "…" : texto)
                    .setStyle(new Notification.BigTextStyle().bigText(texto))
                    .setContentIntent(pi)
                    .setAutoCancel(true)
                    .addAction(Pulso.acaoResponder(FloatService.this, g.id))
                    .build();
            nm.notify(100 + Math.abs(mid.hashCode() % 1000), n);
        }

        // ----- pílulas (atalhos no topo do chat) -----

        void montarPilulas() {
            if (pilulasView == null) return;
            pilulasView.removeAllViews();
            JSONArray a;
            try { a = new JSONArray(prefs.getString("pilulas", "[]")); } catch (Exception e) { a = new JSONArray(); }
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.optJSONObject(i);
                if (o == null) continue;
                boolean grava = o.optString("acao").equals("reuniao") && GravadorService.gravando;
                TextView t = new TextView(tela);
                t.setText(grava ? "Parar reunião" : Ui.semEmoji(o.optString("rotulo")));
                t.setTextColor(Ui.TEXTO);
                t.setTextSize(13);
                t.setSingleLine(true);
                // pílula com contorno, como os chips da janela do PC (sem emoji de ícone)
                GradientDrawable d = fundo(grava ? 0xFFB91C1C : 0x00000000, 8);
                if (!grava) d.setStroke(Math.max(1, dp(1)), 0x29FFFFFF);
                t.setBackground(d);
                t.setPadding(dp(12), dp(7), dp(12), dp(7));
                t.setOnClickListener(v -> pilula(o));
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
                lp.rightMargin = dp(6);
                pilulasView.addView(t, lp);
            }
            pilulasView.setVisibility(a.length() == 0 ? View.GONE : View.VISIBLE);
        }

        void pilula(JSONObject o) {
            String acao = o.optString("acao");
            if (acao.equals("uso")) {
                gravarHist = false;
                TextView t = bolha("Vendo o uso dos planos…", false);
                gravarHist = true;
                rede.submit(() -> {
                    String s;
                    try { s = Cerebro.chamar(FloatService.this, "/uso", new JSONObject(), 90000, null).optString("texto"); }
                    catch (Exception e) { s = "Não consegui ver o uso: " + e.getMessage(); }
                    final String fim = s;
                    h.post(() -> { t.setText(fim); registrar(fim, false); rolarFim(); });
                });
            } else if (acao.equals("print")) tirarPrint();
            else if (acao.equals("explicar")) tirarPrint(o.optString("rotulo"), EXPLICAR);
            else if (acao.equals("reuniao")) alternarReuniao();
            else if (!ocupado) enviarTexto(o.optString("rotulo"), o.optString("texto"));
        }

        void alternarReuniao() {
            if (GravadorService.gravando) {
                startService(new Intent(FloatService.this, GravadorService.class).setAction("PARAR"));
                return;
            }
            Intent i = new Intent(FloatService.this, GravadorActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION);
            try { startActivity(i, android.app.ActivityOptions.makeBasic().setLaunchDisplayId(telaAtual).toBundle()); }
            catch (Exception e) { Toast.makeText(FloatService.this, "Não consegui ligar o gravador", Toast.LENGTH_LONG).show(); }
        }

        // ----- anexos e print -----

        void adicionarAnexo(String caminho, String nome) {
            if (painel == null) construirPainel();
            anexos.add(new String[]{caminho, nome});
            montarAnexos();
        }

        void montarAnexos() {
            if (anexosView == null) return;
            anexosView.removeAllViews();
            for (String[] a : new ArrayList<>(anexos)) {
                TextView t = new TextView(tela);
                t.setText(a[1] + "   ✕");
                t.setTextColor(Color.WHITE);
                t.setTextSize(13);
                t.setSingleLine(true);
                t.setBackground(fundo(BOLHA_ELE, 14));
                t.setPadding(dp(12), dp(7), dp(12), dp(7));
                t.setOnClickListener(v -> { anexos.remove(a); montarAnexos(); });
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
                lp.rightMargin = dp(6);
                lp.topMargin = dp(8);
                anexosView.addView(t, lp);
            }
            anexosRolagem.setVisibility(anexos.isEmpty() ? View.GONE : View.VISIBLE);
            if (botaoEnviar != null) botaoEnviar.setAlpha(anexos.isEmpty() && campo.getText().toString().trim().isEmpty() ? 0.45f : 1f);
        }

        void escolherArquivo() {
            fecharPainel(false);
            Intent i = new Intent(FloatService.this, AnexoActivity.class).setAction("ESCOLHER").putExtra("gota", chave())
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            try { startActivity(i, android.app.ActivityOptions.makeBasic().setLaunchDisplayId(telaAtual).toBundle()); }
            catch (Exception e) { Toast.makeText(FloatService.this, "Não consegui abrir os arquivos", Toast.LENGTH_LONG).show(); }
        }

        void tirarFoto() {
            fecharPainel(false);
            Intent i = new Intent(FloatService.this, AnexoActivity.class).setAction("CAMERA").putExtra("gota", chave())
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            try { startActivity(i, android.app.ActivityOptions.makeBasic().setLaunchDisplayId(telaAtual).toBundle()); }
            catch (Exception e) { Toast.makeText(FloatService.this, "Não consegui abrir a câmera", Toast.LENGTH_LONG).show(); }
        }

        void tirarPrint() { tirarPrint(null, null); }

        /** Print; com texto, já manda a pergunta junto (ex.: "O que é isso?"). */
        void tirarPrint(String mostrar, String pergunta) {
            fecharPainel(false);
            for (Bolha o : bolhas.values()) { o.gota.setVisibility(View.INVISIBLE); o.tirarEtiqueta(); o.removerCartao(); }
            // o Android pergunta "Começar agora?"; a gota e o chat ficam escondidos para não aparecerem no print
            h.postDelayed(() -> Captura.pedir(FloatService.this, telaAtual, (f, erro) -> rede.submit(() -> {
                String cam = null, err = erro;
                if (f != null) try {
                    byte[] dados = java.nio.file.Files.readAllBytes(f.toPath());
                    f.delete();
                    cam = Cerebro.chamar(FloatService.this, "/arquivo", new JSONObject().put("nome", "print.png")
                            .put("dados", android.util.Base64.encodeToString(dados, android.util.Base64.NO_WRAP)), 120000, null).getString("caminho");
                } catch (Exception e) { err = e.getMessage(); }
                final String c = cam, er = err;
                h.post(() -> {
                    for (Bolha o : bolhas.values()) { o.gota.setVisibility(dockVisivel() && !dockOculto ? View.VISIBLE : View.INVISIBLE); o.mostrarCartao(); }
                    if (c != null) adicionarAnexo(c, "print da tela");
                    else if (!"cancelado".equals(er)) Toast.makeText(FloatService.this, "Print: " + er, Toast.LENGTH_LONG).show();
                    abrirPainel();
                    if (c != null && pergunta != null) enviarTexto(mostrar, pergunta);
                });
            })), 300);
        }

        // ----- reações e ditado -----

        void carinho() {
            gota.carinho();
            Sons.tocar(FloatService.this, R.raw.gota_risada);
            String[] f = {"hihi", "Que carinho bom!", "Hehe", "Eba!", "Tô aqui!"};
            etiqueta(f[(int) (Math.random() * f.length)], 1800);
        }

        /** Segurar a gota: dita em qualquer app. O texto vai para o campo onde você está escrevendo. */
        void ditar() {
            if (painelAberto) fecharPainel(true);
            if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                etiqueta("Permita o microfone no app Gota", 4000);
                return;
            }
            if (!SpeechRecognizer.isRecognitionAvailable(FloatService.this)) {
                etiqueta("O reconhecimento de voz não está disponível", 4000);
                return;
            }
            gota.splat();
            Sons.tocar(FloatService.this, R.raw.gota_pop);
            if (ouvido == null) ouvido = SpeechRecognizer.createSpeechRecognizer(FloatService.this);
            ouvido.setRecognitionListener(new RecognitionListener() {
                @Override public void onReadyForSpeech(Bundle b) { estado(GotaView.OUVINDO); etiqueta("Pode falar… vou escrever onde você está digitando", 0); }
                @Override public void onBeginningOfSpeech() {}
                @Override public void onRmsChanged(float v) {}
                @Override public void onBufferReceived(byte[] b) {}
                @Override public void onEndOfSpeech() { estado(GotaView.PENSANDO); }
                @Override public void onError(int e) {
                    estado(GotaView.PARADO);
                    etiqueta(e == SpeechRecognizer.ERROR_CLIENT ? "Ditado cancelado" : FalarActivity.erroVoz(e), 3000);
                }
                @Override public void onResults(Bundle b) {
                    ArrayList<String> l = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                    if (l == null || l.isEmpty()) { estado(GotaView.PARADO); tirarEtiqueta(); return; }
                    String texto = l.get(0);
                    estado(GotaView.FELIZ);
                    getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("Ditado da Gota", texto));
                    etiqueta(texto, 3500);
                    // fica copiado: a pessoa segura o campo e toca em Colar
                    h.postDelayed(() -> etiqueta("Copiei o texto: segure o campo e toque em Colar", 5000), 250);
                }
                @Override public void onPartialResults(Bundle b) {
                    ArrayList<String> l = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                    if (l != null && !l.isEmpty() && !l.get(0).isEmpty()) etiqueta(l.get(0), 0);
                }
                @Override public void onEvent(int t, Bundle b) {}
            });
            Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
            i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
            i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "pt-BR");
            i.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
            ouvido.startListening(i);
        }

        /** Engrenagem do mini chat: Configurações do app ou do dock. */
        void menuConfiguracoes() {
            View ancora = painel != null ? painel.findViewWithTag("config") : null;
            try {
                android.widget.PopupMenu pm = new android.widget.PopupMenu(new android.view.ContextThemeWrapper(tela, R.style.Gota), ancora);
                pm.getMenu().add(0, 1, 0, "Configurações da Gota");
                pm.getMenu().add(0, 2, 1, "Configurações do dock");
                if (estreito()) pm.getMenu().add(0, 3, 2, "Teclado da Gota");
                pm.setOnMenuItemClickListener(it -> {
                    if (it.getItemId() == 3) trocarTeclado(); else if (it.getItemId() == 2) abrirDock(); else abrirConfiguracoes();
                    return true;
                });
                pm.show();
            } catch (Exception e) { abrirConfiguracoes(); }
        }

        void abrirDock() {
            fecharPainel(true);
            // "chat": ao voltar, a tela do dock reabre este mini chat (antes caía na lista do app)
            Intent i = new Intent(FloatService.this, DockActivity.class).putExtra("chat", chave()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            try { startActivity(i, android.app.ActivityOptions.makeBasic().setLaunchDisplayId(telaAtual).toBundle()); }
            catch (Exception e) { Toast.makeText(FloatService.this, "Abra o app Gota › Ajustes › Dock e gotinha", Toast.LENGTH_LONG).show(); }
        }

        /** Abre o app de configuração na mesma tela em que a gota está. */
        void abrirConfiguracoes() {
            fecharPainel(true);
            Intent i = new Intent(FloatService.this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            android.app.ActivityOptions o = android.app.ActivityOptions.makeBasic().setLaunchDisplayId(telaAtual);
            try { startActivity(i, o.toBundle()); }
            catch (Exception e) { Toast.makeText(FloatService.this, "Abra o app Gota para configurar", Toast.LENGTH_LONG).show(); }
        }

        void novaConversa() {
            mensagens.removeAllViews();
            bolha("Começamos do zero. Em que posso ajudar?", false);
            final String gid = g.id, sid = servidor;
            rede.submit(() -> {
                try {
                    if (sid != null) Cerebro.chamar(FloatService.this, "/servidores/nova", new JSONObject().put("servidor", sid).put("gota", gid), 30000, null);
                    else Cerebro.chamar(FloatService.this, "/nova", new JSONObject().put("gota", gid), 10000, null);
                } catch (Exception ignored) {}
            });
        }

        void ouvir() {
            if (micOuvindo) {   // tocar de novo enquanto ouve = parar (na hora: antes o "ouvindo…" ficava mais uns 2 s)
                micVisual(false);
                estado(GotaView.PARADO);
                if (campo.getText().toString().trim().isEmpty()) {   // nada entendido ainda: cancela
                    if (ouvido != null) ouvido.cancel();
                    definirStatus(null);
                } else {   // já tem texto: termina e envia o que entendeu
                    if (ouvido != null) ouvido.stopListening();
                    definirStatus("entendendo…");
                }
                return;
            }
            if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                Toast.makeText(FloatService.this, "Permita o microfone no app Gota", Toast.LENGTH_LONG).show();
                return;
            }
            if (!SpeechRecognizer.isRecognitionAvailable(FloatService.this)) {
                Toast.makeText(FloatService.this, "O reconhecimento de voz não está disponível", Toast.LENGTH_LONG).show();
                return;
            }
            if (ouvido == null) ouvido = SpeechRecognizer.createSpeechRecognizer(FloatService.this);
            ouvido.setRecognitionListener(new RecognitionListener() {
                @Override public void onReadyForSpeech(Bundle b) { if (!micOuvindo) return; estado(GotaView.OUVINDO); definirStatus("ouvindo…"); micVisual(true); }
                @Override public void onBeginningOfSpeech() {}
                @Override public void onRmsChanged(float v) { micNivel(v); }
                @Override public void onBufferReceived(byte[] b) {}
                @Override public void onEndOfSpeech() { estado(GotaView.PARADO); definirStatus(null); micVisual(false); }
                @Override public void onError(int e) {
                    estado(GotaView.PARADO);
                    definirStatus(null);
                    micVisual(false);
                    if (e != SpeechRecognizer.ERROR_CLIENT) Toast.makeText(FloatService.this, FalarActivity.erroVoz(e), Toast.LENGTH_SHORT).show();
                }
                @Override public void onResults(Bundle b) {
                    ArrayList<String> l = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                    micVisual(false);
                    definirStatus(null);
                    if (l != null && !l.isEmpty()) { campo.setText(l.get(0)); enviar(); }
                }
                @Override public void onPartialResults(Bundle b) {   // mostra no campo o que está entendendo
                    ArrayList<String> l = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                    if (l != null && !l.isEmpty() && !l.get(0).isEmpty()) { campo.setText(l.get(0)); campo.setSelection(campo.getText().length()); }
                }
                @Override public void onEvent(int t, Bundle b) {}
            });
            Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
            i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
            i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "pt-BR");
            i.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
            micVisual(true);   // reage na hora do toque, antes do reconhecedor ficar pronto
            ouvido.startListening(i);
        }
    }

    @Override
    public void onDestroy() {
        instancia = null;
        if (prefs != null) prefs.unregisterOnSharedPreferenceChangeListener(ouvintePrefs);
        h.removeCallbacks(ocultarR);
        h.removeCallbacks(aplicarDockR);
        if (wm != null) tirarAbaDock();
        for (Bolha b : bolhas.values()) b.remover();
        bolhas.clear();
        rodando = false;
        if (ouvinteTelas != null) getSystemService(DisplayManager.class).unregisterDisplayListener(ouvinteTelas);
        if (bateria != null) { try { unregisterReceiver(bateria); } catch (Exception ignored) {} }
        h.removeCallbacks(relogio);
        if (redeCallback != null) { try { getSystemService(android.net.ConnectivityManager.class).unregisterNetworkCallback(redeCallback); } catch (Exception ignored) {} }
        if (tts != null) tts.shutdown();
        if (ouvido != null) ouvido.destroy();
        rede.shutdownNow();
        new Thread(() -> Linux.desligarCerebro(getApplicationContext())).start();
        super.onDestroy();
    }
}

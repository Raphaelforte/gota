package app.gota;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.AutoCompleteTextView;
import android.widget.Button;
import android.widget.EditText;
import android.widget.Filter;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.JSONArray;
import org.json.JSONObject;

/** Configuração: permissões, ligar/desligar, criar e editar gotas, chaves dos provedores. */
public class MainActivity extends Activity {
    private static final int FUNDO = 0xFF171719, CARTAO = 0xFF212124, TEXTO_2 = 0xFF8E8E95;
    private LinearLayout lista;
    private final ExecutorService rede = Executors.newSingleThreadExecutor();
    private final android.os.Handler h = new android.os.Handler(android.os.Looper.getMainLooper());
    private List<Gota> gotas = new ArrayList<>();
    private JSONArray provedores = new JSONArray(), contas = new JSONArray();
    private boolean editando = false;

    private int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(FUNDO);
        lista = new LinearLayout(this);
        lista.setOrientation(LinearLayout.VERTICAL);
        lista.setPadding(dp(22), dp(28), dp(22), dp(40));
        FrameLayout centro = new FrameLayout(this);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(Math.min(dp(largo() ? 980 : 560), getResources().getDisplayMetrics().widthPixels), -2);   // tela larga: cartões em 2 colunas
        lp.gravity = Gravity.CENTER_HORIZONTAL;
        centro.addView(lista, lp);
        sv.addView(centro);
        sv.setOnApplyWindowInsetsListener((v, ins) -> {
            android.graphics.Insets bs = ins.getInsets(android.view.WindowInsets.Type.systemBars() | android.view.WindowInsets.Type.ime());
            v.setPadding(bs.left, bs.top, bs.right, bs.bottom);
            return android.view.WindowInsets.CONSUMED;
        });
        setContentView(sv);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!Linux.pronto(this)) {   // primeira vez: instala tudo antes de qualquer configuração
            startActivity(new Intent(this, InstalarActivity.class));
            finish();
            return;
        }
        if (MaosPonte.instalado(this)) rede.submit(() -> MaosPonte.configurar(this));
        if (getIntent().getBooleanExtra("ligar", false) && Settings.canDrawOverlays(this)) {
            getIntent().removeExtra("ligar");
            ligar();
            return;
        }
        FloatService.garantir(this);
        ServidorService.garantir(this);   // "Este celular é servidor" volta sozinho se o Android derrubou o serviço
        Sincronia.talvezAutomatico(this, true);   // Conta Gota: sincroniza ao abrir o app (só quando não há conflito)
        Sincronia.redeAoAbrir(this);   // rede de gotas: o cérebro vê e conversa com as gotas dos outros aparelhos
        if (Cerebro.prefs(this).getBoolean("maos_instalar", false) && getPackageManager().canRequestPackageInstalls()) {
            Cerebro.prefs(this).edit().remove("maos_instalar").apply();
            instalarMaos();
        } else if (getIntent().getBooleanExtra("maos", false)) {
            getIntent().removeExtra("maos");
            Cerebro.prefs(this).edit().putBoolean("maos_guia", true).apply();
            h.postDelayed(this::guiaMaos, 400);
        } else if (Cerebro.prefs(this).getBoolean("maos_guia", false)) {
            // voltando das configurações no meio do passo a passo: mostra o próximo passo
            h.postDelayed(() -> {
                Bundle st = MaosPonte.status(this);
                if (st != null && st.getBoolean("acessibilidade")) Cerebro.prefs(this).edit().remove("maos_guia").apply();
                guiaMaos();
            }, 600);
        }
        if (!editando) montar();
    }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        setIntent(i);
    }

    private void ligar() {
        Intent i = new Intent(this, FloatService.class);
        i.putExtra("tela", getDisplay() != null ? getDisplay().getDisplayId() : 0);
        startForegroundService(i);
        Cerebro.prefs(this).edit().putBoolean("ligado", true).apply();
        finish();
    }

    private void recarregarTela() {
        if (FloatService.rodando) startForegroundService(new Intent(this, FloatService.class).setAction("RECARREGAR"));
    }

    // ---------- peças de interface ----------

    private TextView texto(String s, float tam, boolean negrito, int cor) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(tam);
        t.setTextColor(cor);
        if (negrito) t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        t.setPadding(0, dp(4), 0, dp(4));
        return t;
    }

    private TextView titulo(String s) {
        TextView t = texto(s, 13, true, TEXTO_2);
        t.setAllCaps(true);
        t.setLetterSpacing(0.08f);
        t.setPadding(dp(4), dp(22), 0, dp(6));
        return t;
    }

    private GradientDrawable fundo(int cor, float raio) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(cor);
        g.setCornerRadius(dp(raio));
        return g;
    }

    private Button botao(String s, boolean principal, Runnable acao) {
        Button bt = new Button(this);
        bt.setText(s);
        bt.setAllCaps(false);
        bt.setTextSize(15);
        bt.setTextColor(Color.WHITE);
        GradientDrawable g;
        if (principal) {
            g = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{0xFF6366F1, 0xFF3B82F6});
            g.setCornerRadius(dp(24));
        } else g = fundo(0xFF29292D, 24);
        bt.setBackground(g);
        bt.setStateListAnimator(null);
        bt.setOnClickListener(v -> acao.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, dp(50));
        lp.topMargin = dp(10);
        bt.setLayoutParams(lp);
        return bt;
    }

    private EditText campo(String dica, String valor, boolean multilinha) {
        EditText e = new EditText(this);
        e.setHint(dica);
        e.setText(valor);
        e.setTextColor(Color.WHITE);
        e.setHintTextColor(0x88FFFFFF);
        e.setTextSize(15);
        e.setBackground(fundo(CARTAO, 14));
        e.setPadding(dp(14), dp(12), dp(14), dp(12));
        if (multilinha) {
            e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
            e.setMinLines(3);
            e.setGravity(Gravity.TOP);
        } else e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        return e;
    }

    private LinearLayout cabecalho(String sub) {
        LinearLayout topo = new LinearLayout(this);
        topo.setGravity(Gravity.CENTER_VERTICAL);
        GotaView g = new GotaView(this, true);
        topo.addView(g, new LinearLayout.LayoutParams(dp(64), dp(64)));
        LinearLayout t = new LinearLayout(this);
        t.setOrientation(LinearLayout.VERTICAL);
        t.setPadding(dp(12), 0, 0, 0);
        t.addView(texto("Gotas", 26, true, Color.WHITE));
        t.addView(texto(sub, 14, false, TEXTO_2));
        topo.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
        lista.addView(topo);
        return topo;
    }

    /** Atalho para os Servidores no topo, com a bolinha verde quando "Este celular é servidor" está ligado. */
    private View botaoServidores() {
        LinearLayout b = new LinearLayout(this);
        b.setOrientation(LinearLayout.VERTICAL);
        b.setGravity(Gravity.CENTER_HORIZONTAL);
        b.setBackground(fundo(CARTAO, 16));
        b.setPadding(dp(12), dp(6), dp(12), dp(6));
        TextView t = texto("Servidores", 13, true, Color.WHITE);
        t.setPadding(0, 0, 0, 0);
        b.addView(t);
        if (ServidorService.ligado(this)) {
            TextView l = texto("● servidor ligado", 11, false, 0xFF6EE7B7);
            l.setPadding(0, 0, 0, 0);
            b.addView(l);
        }
        b.setOnClickListener(v -> startActivity(new Intent(this, ServidoresActivity.class)));
        return b;
    }

    /** Atalho para a tela "Mais" (tópicos, fluxos, uso, biblioteca, CRM). */
    private View botaoMais() {
        TextView t = texto("✨ Mais", 13, true, Color.WHITE);
        t.setGravity(Gravity.CENTER);
        t.setBackground(fundo(CARTAO, 16));
        t.setPadding(dp(12), dp(8), dp(12), dp(8));
        t.setOnClickListener(v -> startActivity(new Intent(this, MaisActivity.class)));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.rightMargin = dp(6);
        t.setLayoutParams(lp);
        return t;
    }

    // ---------- tela principal ----------

    private void montar() {
        if (painelInteg != null) painelInteg.pausar();   // a aba Integrações retoma o painel se continuar nela
        editando = false;
        lista.removeAllViews();
        boolean sobrepor = Settings.canDrawOverlays(this);
        boolean mic = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
        boolean notif = checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED;
        LinearLayout topo = cabecalho("Assistentes em forma de gota, por cima de qualquer app.");
        android.content.SharedPreferences pf = Cerebro.prefs(this);

        if (!pf.getBoolean("bemvindo", false)) { boasVindas(); return; }
        if (!sobrepor) {
            lista.addView(titulo("Passo 1"));
            lista.addView(texto("Permita que as gotas apareçam sobre outros apps.", 15, false, Color.WHITE));
            lista.addView(botao("Permitir sobreposição", true, () ->
                    startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName())))));
            return;
        }
        boolean arquivos = android.os.Environment.isExternalStorageManager();
        if ((!mic || !arquivos) && !Cerebro.prefs(this).getBoolean("pulou", false)) {
            lista.addView(titulo("Passo 2"));
            lista.addView(texto("Permita o microfone (para falar com a Gota) e os arquivos (para ela te ajudar a organizar "
                    + "Documentos, Downloads e fotos quando você pedir).", 15, false, Color.WHITE));
            boolean pediuMic = pf.getBoolean("pediu_mic", false);
            if (!mic && !pediuMic) {
                lista.addView(botao("Permitir o microfone", true, () -> {
                    pf.edit().putBoolean("pediu_mic", true).apply();
                    requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO, Manifest.permission.POST_NOTIFICATIONS}, 1);
                }));
            } else {
                lista.addView(texto("Agora os arquivos: na tela que abrir, ligue a chave da Gota e volte aqui.", 14, false, TEXTO_2));
                lista.addView(botao("Permitir os arquivos", true, this::pedirArquivos));
            }
            lista.addView(botao("Pular", false, () -> { Cerebro.prefs(this).edit().putBoolean("pulou", true).apply(); montar(); }));
            return;
        }

        if (!Linux.livreDaBateria(this) && !pf.getBoolean("pulou_bateria", false)) {
            lista.addView(titulo("Passo 3"));
            lista.addView(texto("Deixe a Gota funcionar com a tela apagada. Sem isso, o Android pode pausar a Gota no meio de uma tarefa.", 15, false, Color.WHITE));
            lista.addView(botao("Permitir", true, () -> Linux.pedirLiberacaoBateria(this)));
            lista.addView(botao("Pular", false, () -> { Cerebro.prefs(this).edit().putBoolean("pulou_bateria", true).apply(); montar(); }));
            return;
        }
        if (!pf.getBoolean("conta_ok", false)) { passoConta(); return; }
        if (!pf.getBoolean("mostrou_gota", false)) {
            // fim do cadastro: a gotinha aparece sozinha na lateral (a pessoa não precisa achar o botão)
            pf.edit().putBoolean("mostrou_gota", true).putBoolean("ligado", true).apply();
            Intent fs = new Intent(this, FloatService.class);
            fs.putExtra("tela", getDisplay() != null ? getDisplay().getDisplayId() : 0);
            startForegroundService(fs);
            new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                    .setTitle("Pronto! 💧")
                    .setMessage("Sua Gota está na lateral da tela, por cima de qualquer app.\n\n"
                            + "• Toque nela para falar.\n• Arraste para o meio da tela para abrir o chat.\n• Arraste para a outra borda para trocar de lado.")
                    .setPositiveButton("Entendi", null).show();
        }

        topo.addView(botaoMais());
        topo.addView(botaoServidores());

        // ----- abas -----
        HorizontalScrollView rolaAbas = new HorizontalScrollView(this);
        rolaAbas.setHorizontalScrollBarEnabled(false);
        rolaAbas.setFillViewport(true);   // cabendo, as pílulas dividem a largura; senão, rola para o lado
        LinearLayout abas = new LinearLayout(this);
        String[][] nomes = {{"gotas", "Gotas"}, {"conexoes", "Conexões"}, {"integracoes", "Integrações"}, {"automacoes", "Automações"}, {"prefs", "Preferências"}};
        View[] ativa = {null};
        for (String[] a : nomes) {
            boolean ativo = a[0].equals(aba);
            TextView t = texto(a[1], 13, ativo, ativo ? Color.WHITE : TEXTO_2);
            t.setGravity(Gravity.CENTER);
            t.setSingleLine(true);
            t.setBackground(fundo(ativo ? 0xFF6D5EF0 : CARTAO, 20));
            t.setPadding(dp(11), dp(10), dp(11), dp(10));
            t.setOnClickListener(v -> { if (!a[0].equals(aba)) { aba = a[0]; montar(); } });
            LinearLayout.LayoutParams lt = new LinearLayout.LayoutParams(-2, -2, 1);
            lt.setMargins(dp(3), 0, dp(3), 0);
            abas.addView(t, lt);
            if (ativo) ativa[0] = t;
        }
        rolaAbas.addView(abas, new FrameLayout.LayoutParams(-2, -2));
        if (ativa[0] != null) rolaAbas.post(() -> {   // aba escolhida sempre à vista no celular estreito
            View v = ativa[0];
            if (v.getRight() > rolaAbas.getWidth() || v.getLeft() < rolaAbas.getScrollX()) rolaAbas.scrollTo(Math.max(0, v.getLeft() - dp(24)), 0);
        });
        LinearLayout.LayoutParams lpa = new LinearLayout.LayoutParams(-1, -2);
        lpa.topMargin = dp(16);
        lista.addView(rolaAbas, lpa);

        if (aba.equals("integracoes")) {
            // o painel de integrações mora dentro da aba; ao voltar de outra tela, reaproveita (mantém busca e login em andamento)
            if (painelInteg == null || corpoInteg == null) {
                corpoInteg = new LinearLayout(this);
                corpoInteg.setOrientation(LinearLayout.VERTICAL);
                lista.addView(corpoInteg);
                painelInteg = new PainelIntegracoes(this, corpoInteg, true);
            } else {
                if (corpoInteg.getParent() != null) ((ViewGroup) corpoInteg.getParent()).removeView(corpoInteg);
                lista.addView(corpoInteg);
                painelInteg.retomar();
            }
            carregarDados(null, null, null, null, null, null);
            return;
        }
        painelInteg = null;
        corpoInteg = null;

        LinearLayout corpo = lista;   // os blocos de cada aba entram direto na lista, como antes
        Blocos b = new Blocos();
        if (aba.equals("gotas")) abaGotas(corpo, b);
        else if (aba.equals("conexoes")) abaConexoes(corpo, b);
        else if (aba.equals("automacoes")) abaAutomacoes(corpo, b);
        else abaPrefs(corpo, b, arquivos);
        carregarDados(b.cartoes, b.ctas, b.provs, b.usoTxt, b.pils, b.semanal);
    }

    private String aba = "gotas";
    private PainelIntegracoes painelInteg;
    private LinearLayout corpoInteg;

    /** Blocos que o carregamento assíncrono preenche (null quando não estão na aba atual). */
    private static final class Blocos {
        LinearLayout cartoes, ctas, provs, pils;
        TextView usoTxt;
        Switch semanal;
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (painelInteg != null) painelInteg.pausar();
    }

    @Override
    protected void onSaveInstanceState(Bundle s) {
        super.onSaveInstanceState(s);
        s.putString("aba", aba);
    }

    @Override
    protected void onRestoreInstanceState(Bundle s) {
        super.onRestoreInstanceState(s);
        aba = s.getString("aba", aba);
    }

    private boolean largo() { return getResources().getConfiguration().screenWidthDp >= 840; }

    /** Distribui os cartões em colunas (2 em tela larga). */
    private LinearLayout grade(List<View> itens, int cols) {
        LinearLayout g = new LinearLayout(this);
        g.setOrientation(LinearLayout.VERTICAL);
        LinearLayout linha = null;
        for (int i = 0; i < itens.size(); i++) {
            if (i % cols == 0) {
                linha = new LinearLayout(this);
                g.addView(linha, new LinearLayout.LayoutParams(-1, -2));
            }
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -1, 1);
            lp.setMargins(i % cols == 0 ? 0 : dp(5), dp(7), i % cols == cols - 1 ? 0 : dp(5), 0);
            View v = itens.get(i);
            if (v.getParent() != null) ((ViewGroup) v.getParent()).removeView(v);
            linha.addView(v, lp);
        }
        if (linha != null) for (int k = itens.size() % cols; k > 0 && k < cols; k++) linha.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
        return g;
    }

    /** Põe os itens no destino: um embaixo do outro no celular, em 2 colunas na tela larga. */
    private void por(LinearLayout destino, List<View> itens) {
        if (largo() && itens.size() > 1) destino.addView(grade(itens, 2));
        else for (View v : itens) destino.addView(v);
    }

    private LinearLayout caixa() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    // ----- aba Gotas -----
    private void abaGotas(LinearLayout corpo, Blocos b) {
        corpo.addView(botao(FloatService.rodando ? "Trazer as gotas para esta tela" : "Mostrar as gotas nesta tela", true, this::ligar));
        if (FloatService.rodando) corpo.addView(botao("Esconder todas as gotas", false, () -> {
            stopService(new Intent(this, FloatService.class));
            Cerebro.prefs(this).edit().putBoolean("ligado", false).apply();
            lista.postDelayed(this::montar, 300);
        }));

        corpo.addView(titulo("Suas gotas"));
        b.cartoes = caixa();
        b.cartoes.addView(texto("Carregando…", 14, false, TEXTO_2));
        corpo.addView(b.cartoes);
        corpo.addView(botao("+  Nova gota", true, () -> editar(null)));
    }

    // ----- aba Conexões: contas, provedores, uso, e-mail, agenda -----
    private void abaConexoes(LinearLayout corpo, Blocos b) {
        // Conta Gota (sincronização entre aparelhos) no topo
        android.content.SharedPreferences cg = Sincronia.prefs(this);
        boolean logado = Sincronia.logado(this);
        String estado = !logado ? "entrar" : cg.getBoolean("conflito", false) || !Sincronia.temFrase(this) ? "⚠️ ver" : "✓ " + cg.getString("email", "");
        LinearLayout conta = new LinearLayout(this);
        conta.setOrientation(LinearLayout.VERTICAL);
        conta.setBackground(fundo(CARTAO, 14));
        conta.setPadding(dp(14), dp(12), dp(14), dp(12));
        LinearLayout lc = new LinearLayout(this);
        lc.setGravity(Gravity.CENTER_VERTICAL);
        lc.addView(texto("☁️ Conta Gota", 16, true, Color.WHITE), new LinearLayout.LayoutParams(0, -2, 1));
        lc.addView(texto(estado, 13, true, logado && estado.startsWith("✓") ? 0xFF6EE7B7 : 0xFF93C5FD));
        conta.addView(lc);
        conta.addView(texto("Suas gotas, atalhos, preferências, conversas e memória iguais em todos os seus aparelhos, trancados com uma frase que só você sabe.", 13, false, TEXTO_2));
        conta.setOnClickListener(v -> startActivity(new Intent(this, ContaActivity.class)));
        LinearLayout.LayoutParams lpc = new LinearLayout.LayoutParams(-1, -2);
        lpc.topMargin = dp(16);
        corpo.addView(conta, lpc);

        // Servidores: este celular, computadores e VPS da conta
        corpo.addView(linhaAcao("Servidores (este celular, computador, VPS)", ServidorService.ligado(this) ? "● servidor ligado" : "abrir", false,
                () -> startActivity(new Intent(this, ServidoresActivity.class))));

        corpo.addView(titulo("Contas"));
        b.ctas = caixa();
        corpo.addView(b.ctas);
        corpo.addView(botao("+  Conectar conta do Claude", false, () -> conectar("claude")));
        corpo.addView(botao("+  Conectar conta do ChatGPT (Codex)", false, () -> conectar("codex")));

        corpo.addView(titulo("Provedores"));
        b.provs = caixa();
        corpo.addView(b.provs);

        corpo.addView(titulo("Uso dos planos"));
        b.usoTxt = texto("Carregando…", 14, false, TEXTO_2);
        b.usoTxt.setBackground(fundo(CARTAO, 14));
        b.usoTxt.setPadding(dp(14), dp(12), dp(14), dp(12));
        corpo.addView(b.usoTxt);

        corpo.addView(titulo("E-mail e agenda"));
        List<View> l = new ArrayList<>();
        l.add(linhaAcao("✉️ E-mail (pelo app de e-mail do celular, sem senha; ou senha de app para a caixa inteira)", "abrir", false,
                () -> startActivity(new Intent(this, EmailActivity.class))));
        boolean agCt = Aparelho.pode(this, Manifest.permission.READ_CALENDAR) && Aparelho.pode(this, Manifest.permission.WRITE_CALENDAR)
                && Aparelho.pode(this, Manifest.permission.READ_CONTACTS);
        l.add(linhaAcao("📅 Agenda e contatos do celular (a Gota usa a agenda do próprio aparelho, inclusive a do Google, e marca compromissos com o seu toque de confirmação)", agCt ? "✓ permitido" : "permitir", agCt,
                () -> requestPermissions(new String[]{Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR, Manifest.permission.READ_CONTACTS}, 31)));
        por(corpo, l);
    }

    // ----- aba Automações: lembretes, atalhos do chat, gota proativa -----
    private void abaAutomacoes(LinearLayout corpo, Blocos b) {
        corpo.addView(titulo("Lembretes e rotinas"));
        corpo.addView(linhaAcao("⏰ Lembretes e rotinas", "ver", false, this::verLembretes));

        corpo.addView(titulo("Atalhos do chat"));
        corpo.addView(texto("Botões no topo da conversa. Toque para editar.", 13, false, TEXTO_2));
        b.pils = caixa();
        corpo.addView(b.pils);
        corpo.addView(botao("+  Novo atalho", false, () -> editarPilula(-1)));

        corpo.addView(titulo("Gota proativa"));
        corpo.addView(chave("✨ Gota proativa: avisa antes dos compromissos e oferece copiar códigos que chegam", Cerebro.prefs(this).getBoolean("proativa", false), v -> {
            Cerebro.prefs(this).edit().putBoolean("proativa", v).apply();
            if (v && !Aparelho.pode(this, Manifest.permission.READ_CALENDAR)) requestPermissions(new String[]{Manifest.permission.READ_CALENDAR}, 32);
            if (v) Toast.makeText(this, "Para os códigos, as Mãos da Gota precisam estar com \"Ler notificações\" ligado.", Toast.LENGTH_LONG).show();
        }));
    }

    // ----- aba Preferências: tudo que liga/desliga num lugar só -----
    private void abaPrefs(LinearLayout corpo, Blocos bl, boolean arquivos) {
        corpo.addView(titulo("Preferências"));
        corpo.addView(texto("Como a gota deve te chamar", 13, false, TEXTO_2));
        EditText apelido = campo("Seu nome ou apelido", Cerebro.prefs(this).getString("apelido", ""), false);
        apelido.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence c, int a, int b, int n) {}
            public void onTextChanged(CharSequence c, int a, int b, int n) {}
            final Runnable enviar = () -> {
                String n = Cerebro.prefs(MainActivity.this).getString("apelido", "");
                rede.submit(() -> { try { Cerebro.chamar(MainActivity.this, "/config", new JSONObject().put("nome", n), 15000, null); } catch (Exception ignored) {} });
            };
            public void afterTextChanged(android.text.Editable e) {
                Cerebro.prefs(MainActivity.this).edit().putString("apelido", e.toString().trim()).apply();
                lista.removeCallbacks(enviar);
                lista.postDelayed(enviar, 900);
            }
        });
        corpo.addView(apelido);
        List<View> l = new ArrayList<>();
        l.add(chave("Sons das gotas", Cerebro.prefs(this).getBoolean("sons", true),
                v -> Cerebro.prefs(this).edit().putBoolean("sons", v).apply()));
        // o FloatService lê "dock_remotas" ao montar o dock: mostra também as gotas dos outros servidores da conta
        l.add(chave("Gotas dos outros servidores no dock", Cerebro.prefs(this).getBoolean("dock_remotas", true), v -> {
            Cerebro.prefs(this).edit().putBoolean("dock_remotas", v).apply();
            recarregarTela();
        }));
        View semanal = chave("Resumo da semana (segunda, 8h)", true, v -> rede.submit(() -> {
            try { Cerebro.chamar(this, "/config", new JSONObject().put("semanal", v), 15000, null); } catch (Exception ignored) {}
        }));
        bl.semanal = (Switch) ((LinearLayout) semanal).getChildAt(1);
        l.add(semanal);
        l.add(chave("🧓 Modo simples: letra grande, voz e passo a passo", Cerebro.prefs(this).getBoolean("simples", false), v -> {
            Cerebro.prefs(this).edit().putBoolean("simples", v).apply();
            FloatService.definirFala(this, v);
            rede.submit(() -> { try { Cerebro.chamar(this, "/config", new JSONObject().put("simples", v), 15000, null); } catch (Exception ignored) {} });
            startService(new Intent(this, FloatService.class).setAction("RECARREGAR"));
        }));
        l.add(linhaAcao("✍️ Como eu escrevo (a Gota imita nas mensagens)", "contar", false, this::editarEstilo));
        l.add(chave("⌚ Conversar pelo relógio (Galaxy Watch e outros)", Cerebro.prefs(this).getBoolean("relogio", false), v -> {
            Cerebro.prefs(this).edit().putBoolean("relogio", v).apply();
            Pulso.convite(this, v);
            if (v) new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert).setTitle("⌚ Gota no relógio")
                    .setMessage("No relógio, abra as notificações e toque em \"💧 Falar com a Gota\" › Responder. Fale ou escreva: a resposta chega ali mesmo e você pode continuar a conversa.\n\n"
                            + "Se não aparecer no relógio, no app Galaxy Wearable › Configurações do relógio › Notificações:\n"
                            + "1) ligue a Gota nas notificações de apps;\n"
                            + "2) ligue \"mostrar mesmo com o celular em uso\" (senão só chega com a tela do celular apagada).\n\n"
                            + "Dica: depois de mudar, desligue e ligue esta chave de novo.")
                    .setPositiveButton("Entendi", null).show();
        }));
        l.add(linhaAcao("🔒 Falar com a Gota com o celular bloqueado", "como", false, this::guiaBloqueado));
        por(corpo, l);

        corpo.addView(titulo("Recursos extras"));
        l = new ArrayList<>();
        boolean bateria = Linux.livreDaBateria(this);
        l.add(linhaAcao("🔋 Funcionar com a tela apagada", bateria ? "✓ liberado" : "liberar", bateria, () -> Linux.pedirLiberacaoBateria(this)));
        l.add(linhaAcao("📁 Organizar seus arquivos", arquivos ? "✓ permitido" : "permitir", arquivos, this::pedirArquivos));
        boolean maosOk = MaosPonte.instalado(this) && MaosPonte.versaoInstalada(this) >= MaosPonte.VERSAO;
        if (!maosOk) l.add(linhaAcao("🖐️ Mãos da Gota (usar os apps por você)", maosEstado(), false, this::guiaMaos));
        else {
            l.add(chave("🖐️ Mãos da Gota (usar os apps por você)\n⚠️ Desligue antes de abrir apps de banco", maosProntas(), v -> {
                if (v) ligarMaos(); else desligarMaos();
            }));
            l.add(chave("⏱️ Desligar as Mãos sozinha depois de 5 minutos sem uso",
                    Cerebro.prefs(this).getInt("maos_minutos", 5) > 0, v -> {
                        Cerebro.prefs(this).edit().putInt("maos_minutos", v ? 5 : 0).apply();
                        rede.submit(() -> MaosPonte.configurar(this));
                        if (!v) Toast.makeText(this, "Atenção: com as Mãos ligadas, apps de banco bloqueiam o celular.", Toast.LENGTH_LONG).show();
                    }));
            if (android.os.Build.VERSION.SDK_INT >= 33)
                l.add(linhaAcao("⚡ Botão rápido das Mãos (ligar/desligar puxando a barra de cima)", "adicionar", false, () ->
                        getSystemService(android.app.StatusBarManager.class).requestAddTileService(
                                new android.content.ComponentName(this, MaosTile.class), "Mãos da Gota",
                                android.graphics.drawable.Icon.createWithResource(this, R.drawable.ic_maos_tile), getMainExecutor(), r -> {})));
        }
        boolean teclado = tecladoLigado();
        l.add(linhaAcao("⌨️ Teclado da Gota (ditar e escrever em qualquer app)", teclado ? "trocar" : "ligar", teclado, this::ligarTeclado));
        por(corpo, l);

        corpo.addView(titulo("Backup"));
        corpo.addView(texto("Guarda gotas, atalhos, conversas e memória num arquivo seu (Drive, e-mail, pendrive…). "
                + "Logins e chaves nunca vão junto.", 13, false, TEXTO_2));
        corpo.addView(botao("Fazer backup", false, this::fazerBackup));
        corpo.addView(botao("Restaurar um backup", false, this::escolherBackup));

        corpo.addView(titulo("Ajuda"));
        corpo.addView(botao("Enviar relatório para o suporte", false, () -> rede.submit(() -> Relatorio.enviar(this))));
        corpo.addView(botao("Como a Gota trata seus dados", false, this::mostrarPrivacidade));

        corpo.addView(texto("Segure a gota para ditar em qualquer app · toque duas vezes para um carinho · "
                + "em qualquer app, Compartilhar → Gota manda arquivos para ela.", 13, false, TEXTO_2));
    }

    /** Busca gotas, provedores e contas (o editor de gota precisa deles em qualquer aba) e preenche só os blocos presentes. */
    private void carregarDados(LinearLayout cartoes, LinearLayout ctas, LinearLayout provs, TextView usoTxt, LinearLayout pils, Switch semanal) {
        rede.submit(() -> {
            try {
                JSONObject r = Cerebro.chamar(this, "/gotas", new JSONObject(), 15000, null);
                JSONObject p = Cerebro.chamar(this, "/provedores", new JSONObject(), 15000, null);
                JSONObject ct = Cerebro.chamar(this, "/contas", new JSONObject(), 90000, null);
                List<Gota> l = new ArrayList<>();
                JSONArray a = r.getJSONArray("gotas");
                for (int i = 0; i < a.length(); i++) l.add(Gota.de(a.getJSONObject(i)));
                runOnUiThread(() -> {
                    gotas = l;
                    provedores = p.optJSONArray("provedores");
                    contas = ct.optJSONArray("contas");
                    if (cartoes != null) {
                        cartoes.removeAllViews();
                        List<View> vs = new ArrayList<>();
                        for (Gota g : gotas) vs.add(cartao(g));
                        por(cartoes, vs);
                    }
                    if (provs != null) {
                        provs.removeAllViews();
                        List<View> vs = new ArrayList<>();
                        for (int i = 0; i < provedores.length(); i++)
                            if (!provedores.optJSONObject(i).optString("id").equals("auto")) vs.add(linhaProvedor(provedores.optJSONObject(i)));
                        por(provs, vs);
                    }
                    if (ctas != null) {
                        ctas.removeAllViews();
                        View av = avisoLogin(contas);
                        if (av != null) ctas.addView(av);
                        for (int i = 0; i < contas.length(); i++) {
                            JSONObject ci = contas.optJSONObject(i);
                            // conta que nunca foi conectada não aparece: os botões "Conectar…" logo abaixo já resolvem
                            if (ci.optBoolean("conectada") || !ci.optString("email").isEmpty()) ctas.addView(linhaConta(ci));
                        }
                    }
                });
                JSONObject pl = Cerebro.chamar(this, "/pilulas", new JSONObject(), 15000, null);
                JSONObject cf = semanal != null ? Cerebro.chamar(this, "/config", new JSONObject(), 15000, null) : null;
                runOnUiThread(() -> {
                    pilulas = pl.optJSONArray("pilulas");
                    Cerebro.prefs(this).edit().putString("pilulas", pilulas.toString()).apply();
                    if (pils != null) {
                        pils.removeAllViews();
                        List<View> vs = new ArrayList<>();
                        for (int i = 0; i < pilulas.length(); i++) vs.add(linhaPilula(i));
                        por(pils, vs);
                    }
                    if (semanal != null && cf != null) semanal.setChecked(cf.optBoolean("semanal", true));
                });
                if (usoTxt != null) {
                    JSONObject u = Cerebro.chamar(this, "/uso", new JSONObject(), 90000, null);
                    runOnUiThread(() -> usoTxt.setText(u.optString("texto").replaceFirst("^📊 Uso dos planos\\s*", "")));
                }
            } catch (Exception e) {
                LinearLayout onde = cartoes != null ? cartoes : ctas != null ? ctas : pils;
                runOnUiThread(() -> {
                    String msg = "Não consegui falar com o cérebro: " + e.getMessage();
                    if (onde != null) { onde.removeAllViews(); onde.addView(texto(msg, 14, false, 0xFFFCA5A5)); }
                    if (usoTxt != null && onde == null) usoTxt.setText(msg);
                });
            }
        });
    }

    private JSONArray pilulas = new JSONArray();

    private View chave(String rotulo, boolean valor, java.util.function.Consumer<Boolean> mudou) {
        LinearLayout l = new LinearLayout(this);
        l.setGravity(Gravity.CENTER_VERTICAL);
        l.setBackground(fundo(CARTAO, 14));
        l.setPadding(dp(14), dp(8), dp(10), dp(8));
        l.addView(texto(rotulo, 15, false, Color.WHITE), new LinearLayout.LayoutParams(0, -2, 1));
        Switch s = new Switch(this);
        s.setChecked(valor);
        s.setOnCheckedChangeListener((b, v) -> mudou.accept(v));
        l.addView(s);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(6);
        l.setLayoutParams(lp);
        return l;
    }

    private View linhaPilula(int i) {
        JSONObject o = pilulas.optJSONObject(i);
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setBackground(fundo(CARTAO, 14));
        l.setPadding(dp(14), dp(10), dp(14), dp(10));
        l.addView(texto(o.optString("rotulo"), 15, true, Color.WHITE));
        String acao = o.optString("acao");
        String sub = acao.equals("uso") ? "Mostra o uso dos planos" : acao.equals("explicar") ? "Print da tela + explicação e alerta de golpe" : acao.equals("print") ? "Tira um print da tela e anexa"
                : acao.equals("reuniao") ? "Grava, transcreve e resume uma reunião" : o.optString("texto");
        TextView t = texto(sub, 13, false, TEXTO_2);
        t.setMaxLines(2);
        t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        l.addView(t);
        l.setOnClickListener(v -> editarPilula(i));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(6);
        l.setLayoutParams(lp);
        return l;
    }

    private void editarPilula(int i) {
        JSONObject o = i >= 0 ? pilulas.optJSONObject(i) : new JSONObject();
        boolean acao = !o.optString("acao").isEmpty();
        LinearLayout f = new LinearLayout(this);
        f.setOrientation(LinearLayout.VERTICAL);
        f.setPadding(dp(20), dp(8), dp(20), 0);
        EditText rot = campo("Nome no botão (ex.: 💰 Vendas)", o.optString("rotulo"), false);
        f.addView(rot);
        EditText txt = campo("O que a gota deve fazer quando tocar", o.optString("texto"), true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(10);
        if (!acao) f.addView(txt, lp);
        AlertDialog.Builder b = new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle(i >= 0 ? "Editar atalho" : "Novo atalho")
                .setView(f)
                .setPositiveButton("Salvar", (d, w) -> {
                    try {
                        JSONObject n = new JSONObject(o.toString()).put("rotulo", rot.getText().toString().trim());
                        if (!acao) n.put("texto", txt.getText().toString().trim());
                        JSONArray a = new JSONArray(pilulas.toString());
                        if (i >= 0) a.put(i, n); else a.put(n);
                        salvarPilulas(a);
                    } catch (Exception ignored) {}
                })
                .setNegativeButton("Cancelar", null);
        if (i >= 0) b.setNeutralButton("Remover", (d, w) -> {
            JSONArray a = new JSONArray();
            for (int k = 0; k < pilulas.length(); k++) if (k != i) a.put(pilulas.opt(k));
            salvarPilulas(a);
        });
        b.show();
    }

    private void salvarPilulas(JSONArray a) {
        rede.submit(() -> {
            try {
                JSONObject r = Cerebro.chamar(this, "/pilulas/salvar", new JSONObject().put("pilulas", a), 15000, null);
                Cerebro.prefs(this).edit().putString("pilulas", r.getJSONArray("pilulas").toString()).apply();
                runOnUiThread(() -> { recarregarTela(); montar(); });
            } catch (Exception ex) { runOnUiThread(() -> Toast.makeText(this, ex.getMessage(), Toast.LENGTH_LONG).show()); }
        });
    }

    private View cartao(Gota g) {
        LinearLayout c = new LinearLayout(this);
        c.setGravity(Gravity.CENTER_VERTICAL);
        c.setBackground(fundo(CARTAO, 14));
        c.setPadding(dp(10), dp(8), dp(12), dp(8));
        GotaView v = new GotaView(this, true);
        v.setCor(Gota.cores(g.cor));
        v.setForma(g.forma.isEmpty() ? null : g.forma);   // a pelúcia de cada gota (forma e roupa), igual à lista do computador
        v.setRoupa(g.roupaEfetiva());
        c.addView(v, new LinearLayout.LayoutParams(dp(52), dp(52)));
        LinearLayout t = new LinearLayout(this);
        t.setOrientation(LinearLayout.VERTICAL);
        t.setPadding(dp(12), 0, dp(8), 0);
        t.addView(texto(g.nome, 17, true, Color.WHITE));
        t.addView(texto(g.rotulo(), 13, false, TEXTO_2));
        c.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
        Switch s = new Switch(this);
        s.setChecked(g.visivel);
        s.setOnCheckedChangeListener((b, marcado) -> {
            g.visivel = marcado;
            salvar(g, false);
        });
        c.addView(s);
        c.setOnClickListener(x -> editar(g));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(8);
        c.setLayoutParams(lp);
        return c;
    }

    private View linhaProvedor(JSONObject p) {
        LinearLayout c = new LinearLayout(this);
        c.setGravity(Gravity.CENTER_VERTICAL);
        c.setBackground(fundo(CARTAO, 14));
        c.setPadding(dp(14), dp(12), dp(14), dp(12));
        boolean pronto = p.optBoolean("pronto");
        TextView n = texto(p.optString("nome"), 15, false, Color.WHITE);
        c.addView(n, new LinearLayout.LayoutParams(0, -2, 1));
        boolean chave = p.optBoolean("precisa_chave");
        TextView st = texto(pronto ? "✓ conectado" : chave ? "colar chave" : "conectar", 13, true, pronto ? 0xFF6EE7B7 : 0xFF93C5FD);
        c.addView(st);
        if (chave) c.setOnClickListener(v -> pedirChave(p));
        else if (!pronto) c.setOnClickListener(v -> conectar(p.optString("id")));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(6);
        c.setLayoutParams(lp);
        return c;
    }

    private void pedirChave(JSONObject p) {
        EditText e = campo("Cole a chave da API aqui", "", false);
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        FrameLayout f = new FrameLayout(this);
        f.setPadding(dp(20), dp(8), dp(20), 0);
        f.addView(e);
        AlertDialog.Builder b = new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle(p.optString("nome"))
                .setMessage(p.optBoolean("pronto") ? "Já tem uma chave salva. Cole outra para trocar." : "A chave fica guardada só neste aparelho, num arquivo protegido.")
                .setView(f)
                .setPositiveButton("Salvar", (d, w) -> {
                    String ch = e.getText().toString().trim();
                    if (ch.isEmpty()) return;   // vazio não apaga nada
                    enviarChave(p, ch);
                })
                .setNegativeButton("Cancelar", null);
        if (p.optBoolean("pronto")) b.setNeutralButton("Remover chave", (d, w) ->
                new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                        .setTitle("Remover a chave do " + p.optString("nome") + "?")
                        .setMessage("As gotas desse provedor param de funcionar até você colar outra chave.")
                        .setPositiveButton("Remover", (d2, w2) -> enviarChave(p, ""))
                        .setNegativeButton("Cancelar", null).show());
        b.show();
    }

    private void enviarChave(JSONObject p, String ch) {
        rede.submit(() -> {
            try {
                Cerebro.chamar(this, "/provedores/chave", new JSONObject().put("provedor", p.optString("id")).put("chave", ch), 30000, null);
                runOnUiThread(() -> { Toast.makeText(this, ch.isEmpty() ? "Chave removida" : "Chave conectada!", Toast.LENGTH_SHORT).show(); montar(); });
            } catch (Exception ex) {
                runOnUiThread(() -> Toast.makeText(this, ex.getMessage(), Toast.LENGTH_LONG).show());
            }
        });
    }

    // ---------- contas (login) ----------

    private static String nomeConta(JSONObject c) {
        String prov = c.optString("provedor").equals("claude") ? "Claude" : "ChatGPT";
        String email = c.optString("email");
        return prov + (email.isEmpty() ? "" : " · " + email);
    }

    private View linhaConta(JSONObject c) {
        LinearLayout l = new LinearLayout(this);
        l.setGravity(Gravity.CENTER_VERTICAL);
        l.setBackground(fundo(CARTAO, 14));
        l.setPadding(dp(14), dp(10), dp(14), dp(10));
        LinearLayout t = new LinearLayout(this);
        t.setOrientation(LinearLayout.VERTICAL);
        t.addView(texto(nomeConta(c), 15, false, Color.WHITE));
        String plano = c.optString("plano");
        String sub = (plano.isEmpty() ? "" : "plano " + plano) + (c.optBoolean("principal") && c.optBoolean("conectada") ? (plano.isEmpty() ? "" : " · ") + "principal (usada pelas gotas)" : "");
        if (!sub.isEmpty()) t.addView(texto(sub, 12, false, TEXTO_2));
        boolean ok = c.optBoolean("conectada");
        // validade do login: "Login de 1 ano · vence 03/12/2027" ou "Login normal · vence 06/12"
        String val = c.optString("login_texto");
        boolean aviso = c.optBoolean("aviso");
        if (ok && !val.isEmpty()) {
            int dias = c.optInt("dias", 999);
            String falta = !aviso ? "" : dias < 0 ? " · vencido" : dias == 0 ? " · vence hoje" : " · faltam " + dias + " dia(s)";
            t.addView(texto(("ano".equals(c.optString("login")) ? "🔑 " : "") + val + falta, 12, aviso, aviso ? 0xFFFCD34D : TEXTO_2));
        }
        boolean renovar = ok && precisaRenovar(c);
        if (renovar) {
            if ("normal".equals(c.optString("login")) && !aviso)
                t.addView(texto("Dica: renove por 1 ano para não precisar entrar de novo tão cedo.", 12, false, TEXTO_2));
            TextView b = texto("Renovar por 1 ano", 13, true, 0xFF93C5FD);
            b.setPadding(0, dp(6), 0, dp(2));
            b.setOnClickListener(v -> renovarAno(c));
            t.addView(b);
        }
        l.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
        l.addView(texto(ok ? "✓ conectada" : "desconectada", 13, true, ok ? 0xFF6EE7B7 : 0xFFFCA5A5));
        if (!c.optBoolean("principal")) l.setOnClickListener(v ->
                new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                        .setTitle("Remover " + nomeConta(c) + "?")
                        .setMessage("A conta sai deste aparelho. As gotas que usavam essa conta passam a usar a principal.")
                        .setPositiveButton("Remover", (d, w) -> rede.submit(() -> {
                            try {
                                Cerebro.chamar(this, "/contas/remover", new JSONObject().put("id", c.optString("id")), 60000, null);
                                runOnUiThread(() -> { Toast.makeText(this, "Conta removida", Toast.LENGTH_SHORT).show(); montar(); });
                            } catch (Exception ex) { runOnUiThread(() -> Toast.makeText(this, ex.getMessage(), Toast.LENGTH_LONG).show()); }
                        }))
                        .setNegativeButton("Cancelar", null).show());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(6);
        l.setLayoutParams(lp);
        return l;
    }

    /** Login de 1 ano: Claude no login normal (ou perto de vencer) ganha o "Renovar por 1 ano". */
    private static boolean precisaRenovar(JSONObject c) {
        return c.optString("provedor").equals("claude") && (!"ano".equals(c.optString("login")) || c.optBoolean("aviso"));
    }

    /** Faixa no topo das contas quando algum login vence em até 7 dias (ou já venceu). */
    private View avisoLogin(JSONArray cs) {
        if (cs == null) return null;
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < cs.length(); i++) {
            JSONObject c = cs.optJSONObject(i);
            if (c == null || !c.optBoolean("conectada") || !c.optBoolean("aviso")) continue;
            if (sb.length() > 0) sb.append("\n");
            sb.append(nomeConta(c)).append(c.optInt("dias") < 0 ? ": venceu em " : ": vence em ").append(c.optString("vence_txt"));
        }
        if (sb.length() == 0) return null;
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setBackground(fundo(0xFF3B2F12, 14));
        l.setPadding(dp(14), dp(10), dp(14), dp(10));
        l.addView(texto("🔑 Renovar login", 15, true, 0xFFFCD34D));
        l.addView(texto(sb.toString(), 13, false, Color.WHITE));
        l.addView(texto("Toque em “Renovar por 1 ano” na conta para as gotas não pararem.", 12, false, TEXTO_2));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(6);
        l.setLayoutParams(lp);
        return l;
    }

    private void renovarAno(JSONObject c) {
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Renovar por 1 ano")
                .setMessage("Vai abrir a página do Claude. Entre com a MESMA conta" + (c.optString("email").isEmpty() ? "" : " (" + c.optString("email") + ")")
                        + ", autorize e cole o código aqui. Depois disso, não precisa entrar de novo por um ano.")
                .setPositiveButton("Continuar", (d, w) -> conectar("claude", c.optString("id")))
                .setNegativeButton("Agora não", null).show();
    }

    private void abrirLink(String url) {
        try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); }
        catch (Exception e) { Toast.makeText(this, "Não consegui abrir o navegador", Toast.LENGTH_LONG).show(); }
    }

    private void conectar(String prov) { conectar(prov, null); }

    /** conta: id de uma conta do Claude já conectada para trocar o login dela pelo de 1 ano. */
    private void conectar(String prov, String conta) {
        Toast.makeText(this, "Abrindo a página de login…", Toast.LENGTH_SHORT).show();
        rede.submit(() -> {
            try {
                JSONObject pedido = new JSONObject().put("provedor", prov);
                if (conta != null) pedido.put("conta", conta);
                JSONObject r = Cerebro.chamar(this, "/contas/login", pedido, 60000, null);
                String id = r.getString("id"), url = r.getString("url");
                runOnUiThread(() -> {
                    abrirLink(url);
                    renovando = conta != null;
                    if (prov.equals("claude") && !r.optBoolean("ano", true))
                        Toast.makeText(this, "O Claude Code do cérebro é antigo: este será o login normal (vence em algumas semanas).", Toast.LENGTH_LONG).show();
                    if (r.optBoolean("precisa_codigo")) pedirCodigo(id, url, null); else aguardarLogin(id, url);
                });
            } catch (Exception ex) {
                runOnUiThread(() -> Toast.makeText(this, ex.getMessage(), Toast.LENGTH_LONG).show());
            }
        });
    }

    private void cancelarLogin(String id) {
        rede.submit(() -> { try { Cerebro.chamar(this, "/contas/cancelar", new JSONObject().put("id", id), 15000, null); } catch (Exception ignored) {} });
    }

    private boolean renovando = false;

    private void contaConectada(JSONObject r) {
        JSONObject c = r.optJSONObject("conta");
        String ano = c != null && "ano".equals(c.optString("login")) ? " por 1 ano" : "";
        if (r.optBoolean("renovado")) Toast.makeText(this, "Pronto: login de 1 ano salvo" + (c != null && !c.optString("vence_txt").isEmpty() ? " (vence " + c.optString("vence_txt") + ")" : "") + " ✓", Toast.LENGTH_LONG).show();
        else Toast.makeText(this, "Conta conectada" + ano + (c != null && !c.optString("email").isEmpty() ? ": " + c.optString("email") : "") + " ✓", Toast.LENGTH_LONG).show();
        Cerebro.prefs(this).edit().putBoolean("conta_ok", true).apply();
        recarregarTela();
        if (!editando) montar();
    }

    /** Claude: depois do login, a página mostra um código que precisa ser colado aqui. */
    private void pedirCodigo(String id, String url, String erro) {
        EditText e = campo("Cole aqui o código", "", false);
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
        LinearLayout f = new LinearLayout(this);
        f.setOrientation(LinearLayout.VERTICAL);
        f.setPadding(dp(20), dp(8), dp(20), 0);
        if (erro != null) f.addView(texto(erro, 14, true, 0xFFFCA5A5));
        f.addView(e);
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle(renovando ? "Renovar o Claude por 1 ano" : "Conectar conta do Claude")
                .setMessage((renovando ? "1. Entre com a MESMA conta na página que abriu no navegador e autorize." : "1. Entre na conta na página que abriu no navegador.")
                        + "\n2. No fim aparece um código: toque em copiar (ou copie ele todo).\n3. Volte aqui e cole.")
                .setView(f)
                .setCancelable(false)
                .setPositiveButton("Conectar", (d, w) -> {
                    String cod = e.getText().toString().trim();
                    Toast.makeText(this, "Conectando…", Toast.LENGTH_SHORT).show();
                    rede.submit(() -> {
                        try {
                            JSONObject r = Cerebro.chamar(this, "/contas/codigo", new JSONObject().put("id", id).put("codigo", cod), 90000, null);
                            String st = r.optString("estado");
                            runOnUiThread(() -> {
                                if (st.equals("ok")) contaConectada(r);
                                else if (st.equals("codigo_invalido") || st.equals("aguardando")) pedirCodigo(id, url, r.optString("erro", "O código não foi aceito. Confira e cole de novo."));
                                else Toast.makeText(this, r.optString("erro", "O login não deu certo"), Toast.LENGTH_LONG).show();
                            });
                        } catch (Exception ex) {
                            runOnUiThread(() -> Toast.makeText(this, ex.getMessage(), Toast.LENGTH_LONG).show());
                        }
                    });
                })
                .setNeutralButton("Abrir a página de novo", (d, w) -> { abrirLink(url); pedirCodigo(id, url, erro); })
                .setNegativeButton("Cancelar", (d, w) -> cancelarLogin(id))
                .show();
    }

    /** ChatGPT/Codex: o login volta sozinho para o aparelho; só esperamos ele terminar. */
    private void aguardarLogin(String id, String url) {
        final boolean[] ativo = {true};
        AlertDialog dlg = new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Conectar conta do ChatGPT")
                .setMessage("Entre na conta na página que abriu no navegador. Quando terminar, volte aqui: a conta aparece sozinha.")
                .setCancelable(false)
                .setNeutralButton("Abrir a página de novo", null)
                .setNegativeButton("Cancelar", (d, w) -> { ativo[0] = false; cancelarLogin(id); })
                .create();
        dlg.setOnShowListener(x -> dlg.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> abrirLink(url)));
        dlg.show();
        rede.submit(() -> {
            while (ativo[0]) {
                try {
                    JSONObject r = Cerebro.chamar(this, "/contas/status", new JSONObject().put("id", id).put("esperar", 15), 40000, null);
                    String st = r.optString("estado");
                    if (st.equals("aguardando")) continue;
                    ativo[0] = false;
                    runOnUiThread(() -> {
                        try { dlg.dismiss(); } catch (Exception ignored) {}
                        if (st.equals("ok")) contaConectada(r);
                        else Toast.makeText(this, r.optString("erro", "O login não deu certo"), Toast.LENGTH_LONG).show();
                    });
                } catch (Exception ex) {
                    try { Thread.sleep(3000); } catch (InterruptedException ie) { return; }
                }
            }
        });
    }

    // ---------- editor de gota ----------

    /** Adaptador que acha o modelo por qualquer pedaço do nome (ex.: "gpt", "gemini", "free"). */
    private static final class Contem extends ArrayAdapter<String> {
        private final List<String> todos;
        private List<String> vis;
        Contem(Activity a, List<String> l) { super(a, android.R.layout.simple_dropdown_item_1line, new ArrayList<>(l)); todos = l; vis = l; }
        @Override public int getCount() { return vis.size(); }
        @Override public String getItem(int i) { return vis.get(i); }
        @Override public Filter getFilter() {
            return new Filter() {
                @Override protected FilterResults performFiltering(CharSequence q) {
                    List<String> r = new ArrayList<>();
                    String s = q == null ? "" : q.toString().toLowerCase();
                    for (String x : todos) if (x.toLowerCase().contains(s)) { r.add(x); if (r.size() > 80) break; }
                    FilterResults f = new FilterResults(); f.values = r; f.count = r.size(); return f;
                }
                @SuppressWarnings("unchecked")
                @Override protected void publishResults(CharSequence q, FilterResults f) {
                    vis = f.values == null ? todos : (List<String>) f.values;
                    notifyDataSetChanged();
                }
            };
        }
    }

    private void editar(Gota original) {
        editando = true;
        final Gota g = new Gota();
        boolean nova = original == null;
        if (!nova) { g.id = original.id; g.nome = original.nome; g.cor = original.cor; g.provedor = original.provedor; g.modelo = original.modelo; g.persona = original.persona; g.visivel = original.visivel; }
        else { g.nome = ""; g.cor = Gota.CORES[gotas.size() % Gota.CORES.length]; }
        lista.removeAllViews();
        cabecalho(nova ? "Nova gota" : "Editar " + original.nome);

        lista.addView(titulo("Nome"));
        EditText nome = campo("Ex.: Finanças, Estudos, Ideias…", g.nome, false);
        lista.addView(nome);

        lista.addView(titulo("Cor"));
        LinearLayout cores = new LinearLayout(this);
        List<View> bolinhas = new ArrayList<>();
        for (String cor : Gota.CORES) {
            View b = new View(this);
            int[] c = Gota.cores(cor);
            GradientDrawable d = new GradientDrawable(GradientDrawable.Orientation.TL_BR, c);
            d.setShape(GradientDrawable.OVAL);
            if (cor.equals(g.cor)) d.setStroke(dp(3), Color.WHITE);
            b.setBackground(d);
            b.setTag(cor);
            b.setOnClickListener(v -> {
                g.cor = cor;
                for (View o : bolinhas) {
                    GradientDrawable od = new GradientDrawable(GradientDrawable.Orientation.TL_BR, Gota.cores((String) o.getTag()));
                    od.setShape(GradientDrawable.OVAL);
                    if (o.getTag().equals(cor)) od.setStroke(dp(3), Color.WHITE);
                    o.setBackground(od);
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(38), dp(38));
            lp.rightMargin = dp(10);
            cores.addView(b, lp);
            bolinhas.add(b);
        }
        lista.addView(cores);

        lista.addView(titulo("Provedor"));
        Spinner prov = new Spinner(this, Spinner.MODE_DROPDOWN);
        prov.setBackground(fundo(CARTAO, 14));
        prov.setPadding(dp(6), dp(6), dp(6), dp(6));
        List<String> ids = new ArrayList<>(), nomes = new ArrayList<>();
        for (int i = 0; i < provedores.length(); i++) {
            JSONObject p = provedores.optJSONObject(i);
            ids.add(p.optString("id"));
            nomes.add(p.optString("nome") + (p.optBoolean("pronto") || p.optString("id").equals("auto") ? ""
                    : p.optBoolean("precisa_chave") ? "  (precisa de chave)" : "  (conecte a conta)"));
        }
        ArrayAdapter<String> pa = new ArrayAdapter<String>(this, android.R.layout.simple_spinner_item, nomes) {
            @Override public View getView(int i, View cv, ViewGroup p) {
                TextView t = (TextView) super.getView(i, cv, p); t.setTextColor(Color.WHITE); t.setTextSize(15); return t;
            }
        };
        pa.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        prov.setAdapter(pa);
        prov.setSelection(Math.max(0, ids.indexOf(g.provedor)));
        lista.addView(prov, new LinearLayout.LayoutParams(-1, dp(52)));
        TextView aviso = texto("", 13, false, TEXTO_2);
        lista.addView(aviso);

        TextView tituloConta = titulo("Conta");
        lista.addView(tituloConta);
        Spinner conta = new Spinner(this, Spinner.MODE_DROPDOWN);
        conta.setBackground(fundo(CARTAO, 14));
        conta.setPadding(dp(6), dp(6), dp(6), dp(6));
        lista.addView(conta, new LinearLayout.LayoutParams(-1, dp(52)));
        List<String> idsConta = new ArrayList<>();
        Runnable montarContas = () -> {
            idsConta.clear();
            List<String> nomesConta = new ArrayList<>();
            for (int i = 0; i < contas.length(); i++) {
                JSONObject c = contas.optJSONObject(i);
                if (!c.optString("provedor").equals(g.provedor) || !c.optBoolean("conectada")) continue;
                idsConta.add(c.optString("id"));
                nomesConta.add(nomeConta(c) + (c.optBoolean("principal") ? "  (principal)" : ""));
            }
            boolean usa = g.provedor.equals("claude") || g.provedor.equals("codex");
            tituloConta.setVisibility(usa ? View.VISIBLE : View.GONE);
            conta.setVisibility(usa ? View.VISIBLE : View.GONE);
            conta.setAdapter(adaptadorBranco(nomesConta));
            int sel = idsConta.indexOf(g.conta);
            conta.setSelection(Math.max(0, sel));
        };
        conta.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> a, View v, int pos, long id) { if (pos < idsConta.size()) g.conta = idsConta.get(pos); }
            @Override public void onNothingSelected(AdapterView<?> a) {}
        });

        TextView tituloModelo = titulo("Modelo");
        lista.addView(tituloModelo);
        AutoCompleteTextView modelo = new AutoCompleteTextView(this);
        modelo.setHint("Digite para buscar (ex.: gpt, gemini, deepseek, free)");
        modelo.setText(g.modelo);
        modelo.setTextColor(Color.WHITE);
        modelo.setHintTextColor(0x88FFFFFF);
        modelo.setTextSize(15);
        modelo.setSingleLine(true);
        modelo.setThreshold(0);
        modelo.setBackground(fundo(CARTAO, 14));
        modelo.setPadding(dp(14), dp(12), dp(14), dp(12));
        modelo.setOnClickListener(v -> modelo.showDropDown());
        lista.addView(modelo);

        prov.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            boolean primeiro = true;
            @Override public void onItemSelected(AdapterView<?> a, View v, int pos, long id) {
                String pid = ids.get(pos);
                if (!primeiro || !pid.equals(g.provedor)) modelo.setText("");
                primeiro = false;
                g.provedor = pid;
                montarContas.run();
                boolean auto = pid.equals("auto");
                modelo.setVisibility(auto ? View.GONE : View.VISIBLE);
                tituloModelo.setVisibility(auto ? View.GONE : View.VISIBLE);
                aviso.setText(auto
                        ? "Usa a conta de IA que você conectar (Claude ou ChatGPT), com todos os poderes. Se tiver as duas, usa o Claude."
                        : pid.equals("claude")
                        ? "Usa o seu plano do Claude e tem todos os poderes (internet, arquivos, programas). Deixe o modelo vazio para usar o padrão."
                        : pid.equals("codex")
                        ? "Usa a sua conta do ChatGPT (login do Codex) e tem os mesmos poderes, pedindo seu \"sim\" antes de ações sem volta."
                        : "Só conversa: não mexe em arquivos nem usa a internet.");
                modelo.setHint(pid.equals("claude") ? "Vazio = padrão (Opus 5.5) · ou claude-haiku-5-5 (mais rápido)"
                        : pid.equals("codex") ? "Vazio = modelo padrão do Codex" : "Digite para buscar (ex.: gpt, gemini, deepseek, free)");
                rede.submit(() -> {
                    try {
                        JSONArray m = Cerebro.chamar(MainActivity.this, "/modelos", new JSONObject().put("provedor", pid), 60000, null).getJSONArray("modelos");
                        List<String> l = new ArrayList<>();
                        for (int i = 0; i < m.length(); i++) if (!m.optString(i).isEmpty()) l.add(m.optString(i));
                        runOnUiThread(() -> modelo.setAdapter(new Contem(MainActivity.this, l)));
                    } catch (Exception ignored) {}
                });
            }
            @Override public void onNothingSelected(AdapterView<?> a) {}
        });

        lista.addView(titulo("Roupinha"));
        android.widget.HorizontalScrollView hr = new android.widget.HorizontalScrollView(this);
        hr.setHorizontalScrollBarEnabled(false);
        LinearLayout roupas = new LinearLayout(this);
        hr.addView(roupas);
        lista.addView(hr);
        List<TextView> chips = new ArrayList<>();
        for (int k = 0; k < Gota.ROUPAS.length; k++) {
            String id = Gota.ROUPAS[k];
            TextView t = texto(Gota.NOMES_ROUPAS[k], 14, false, Color.WHITE);
            t.setPadding(dp(14), dp(8), dp(14), dp(8));
            t.setTag(id);
            t.setOnClickListener(v -> {
                g.roupa = id;
                for (TextView x : chips) x.setBackground(fundo(id.equals(x.getTag()) ? 0xFF6366F1 : CARTAO, 16));
            });
            t.setBackground(fundo(id.equals(g.roupa) ? 0xFF6366F1 : CARTAO, 16));
            LinearLayout.LayoutParams lr = new LinearLayout.LayoutParams(-2, -2);
            lr.rightMargin = dp(6);
            roupas.addView(t, lr);
            chips.add(t);
        }
        lista.addView(texto("Automática: gorro em dezembro, chapéu no Ano-Novo, flor em junho.", 12, false, TEXTO_2));

        lista.addView(titulo("Personalidade e foco"));
        EditText persona = campo("Ex.: especialista em finanças pessoais; fala de forma direta e divertida.", g.persona, true);
        lista.addView(persona);

        LinearLayout tela = new LinearLayout(this);
        tela.setGravity(Gravity.CENTER_VERTICAL);
        tela.setPadding(dp(4), dp(16), 0, 0);
        tela.addView(texto("Mostrar na tela", 15, false, Color.WHITE), new LinearLayout.LayoutParams(0, -2, 1));
        Switch vis = new Switch(this);
        vis.setChecked(g.visivel);
        tela.addView(vis);
        lista.addView(tela);

        lista.addView(botao(nova ? "Criar gota" : "Salvar", true, () -> {
            g.nome = nome.getText().toString().trim();
            g.modelo = modelo.getText().toString().trim();
            g.persona = persona.getText().toString().trim();
            g.visivel = vis.isChecked();
            if (g.nome.isEmpty()) { Toast.makeText(this, "Dê um nome para a gota", Toast.LENGTH_SHORT).show(); return; }
            if (!g.provedor.equals("claude") && !g.provedor.equals("codex") && !g.provedor.equals("auto") && g.modelo.isEmpty()) { Toast.makeText(this, "Escolha um modelo", Toast.LENGTH_SHORT).show(); return; }
            salvar(g, true);
        }));
        if (!nova) lista.addView(botao("Apagar esta gota", false, () ->
                new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                        .setTitle("Apagar " + g.nome + "?")
                        .setMessage("A conversa dela também será apagada.")
                        .setPositiveButton("Apagar", (d, w) -> rede.submit(() -> {
                            try {
                                Cerebro.chamar(this, "/gotas/apagar", new JSONObject().put("id", g.id), 15000, null);
                                runOnUiThread(() -> { recarregarTela(); montar(); });
                            } catch (Exception ex) {
                                runOnUiThread(() -> Toast.makeText(this, ex.getMessage(), Toast.LENGTH_LONG).show());
                            }
                        }))
                        .setNegativeButton("Cancelar", null).show()));
        lista.addView(botao("Voltar", false, this::montar));
    }

    private ArrayAdapter<String> adaptadorBranco(List<String> itens) {
        ArrayAdapter<String> a = new ArrayAdapter<String>(this, android.R.layout.simple_spinner_item, itens) {
            @Override public View getView(int i, View cv, ViewGroup p) {
                TextView t = (TextView) super.getView(i, cv, p); t.setTextColor(Color.WHITE); t.setTextSize(15); return t;
            }
        };
        a.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        return a;
    }

    private void salvar(Gota g, boolean voltar) {
        rede.submit(() -> {
            try {
                Cerebro.chamar(this, "/gotas/salvar", new JSONObject().put("gota", g.json()), 15000, null);
                runOnUiThread(() -> { recarregarTela(); if (voltar) montar(); });
            } catch (Exception ex) {
                runOnUiThread(() -> Toast.makeText(this, ex.getMessage(), Toast.LENGTH_LONG).show());
            }
        });
    }

    @Override
    public void onBackPressed() {
        if (editando) montar(); else super.onBackPressed();
    }

    @Override
    public void onRequestPermissionsResult(int req, String[] p, int[] r) { montar(); }

    /** Acesso aos arquivos (Documentos, Downloads, fotos): no Android novo é a chave "gerenciar todos os arquivos". */
    private void pedirArquivos() {
        try {
            startActivity(new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:" + getPackageName())));
        } catch (Exception e) {
            try { startActivity(new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)); } catch (Exception ignored) {}
        }
    }

    // ---------- primeira abertura ----------

    private void boasVindas() {
        lista.addView(titulo("Bem-vindo(a)"));
        lista.addView(texto("Olá! 👋 Eu sou a Gota. Vou ficar na lateral da sua tela para te ajudar em qualquer app.", 17, true, Color.WHITE));
        lista.addView(texto("Como você quer que eu te chame?", 14, false, TEXTO_2));
        EditText nome = campo("Seu nome ou apelido", Cerebro.prefs(this).getString("apelido", ""), false);
        lista.addView(nome);
        TextView priv = texto("Suas conversas vão direto para a IA da sua conta; tudo fica no seu aparelho. Toque para ler como a Gota trata seus dados.", 13, false, 0xFF93C5FD);
        priv.setOnClickListener(v -> mostrarPrivacidade());
        lista.addView(priv);
        lista.addView(botao("Continuar", true, () -> {
            String n = nome.getText().toString().trim();
            Cerebro.prefs(this).edit().putString("apelido", n).putBoolean("bemvindo", true).apply();
            rede.submit(() -> { try { Cerebro.chamar(this, "/config", new JSONObject().put("nome", n), 15000, null); } catch (Exception ignored) {} });
            montar();
        }));
        lista.addView(botao("☁️ Já uso a Gota: entrar na Conta Gota", false, () -> {
            // traz gotas, atalhos, conversas e memória da nuvem; o apelido vem junto
            Cerebro.prefs(this).edit().putBoolean("bemvindo", true).apply();
            startActivity(new Intent(this, ContaActivity.class));
        }));
        TextView arq = texto("Tenho um arquivo de backup (.gota)", 13, false, 0xFF93C5FD);
        arq.setGravity(Gravity.CENTER);
        arq.setPadding(0, dp(10), 0, dp(4));
        arq.setOnClickListener(v -> escolherBackup());
        lista.addView(arq);
    }

    private void passoConta() {
        lista.addView(titulo("Último passo"));
        lista.addView(texto("Conecte a IA que você já usa. A Gota usa a SUA assinatura ou chave: nada passa por nós.", 15, false, Color.WHITE));
        TextView st = texto("Verificando…", 13, false, TEXTO_2);
        lista.addView(st);
        lista.addView(botao("Conectar o Claude", true, () -> conectar("claude")));
        lista.addView(botao("Conectar o ChatGPT", true, () -> conectar("codex")));
        lista.addView(botao("Tenho uma chave de API", false, () -> {
            Cerebro.prefs(this).edit().putBoolean("conta_ok", true).apply();
            montar();
            Toast.makeText(this, "Cole a chave em Provedores, mais abaixo", Toast.LENGTH_LONG).show();
        }));
        lista.addView(botao("Fazer isso depois", false, () -> { Cerebro.prefs(this).edit().putBoolean("conta_ok", true).apply(); montar(); }));
        rede.submit(() -> {
            boolean alguma = false;
            try {
                JSONArray cs = Cerebro.chamar(this, "/contas", new JSONObject(), 90000, null).optJSONArray("contas");
                for (int i = 0; cs != null && i < cs.length(); i++) alguma |= cs.optJSONObject(i).optBoolean("conectada");
            } catch (Exception ignored) {}
            final boolean ok = alguma;
            runOnUiThread(() -> {
                if (ok) { Cerebro.prefs(this).edit().putBoolean("conta_ok", true).apply(); if (!editando) montar(); }
                else st.setText("");
            });
        });
    }

    // ----- Mãos da Gota: instalar e ligar, passo a passo -----

    private boolean maosProntas() {
        android.os.Bundle st = MaosPonte.status(this);
        // notificações são opcionais: com a acessibilidade ligada, as Mãos já funcionam
        boolean ok = st != null && st.getBoolean("acessibilidade") && MaosPonte.versaoInstalada(this) >= MaosPonte.VERSAO;
        if (ok) Cerebro.prefs(this).edit().putBoolean("maos_ja_ligou", true).apply();
        return ok;
    }

    /** Ligar: na primeira vez o passo a passo (o Android pede "configurações restritas"); depois, direto na chave. */
    private void ligarMaos() {
        if (!Cerebro.prefs(this).getBoolean("maos_ja_ligou", false)) { guiaMaos(); return; }
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert).setTitle("🖐️ Ligar as Mãos")
                .setMessage("Na próxima tela, ligue \"Mãos da Gota\" e toque em Permitir.\n\n"
                        + "⚠️ Desligue as Mãos ANTES de abrir qualquer app de banco: o banco bloqueia o celular quando vê a Acessibilidade ligada.\n\n"
                        + "Enquanto estiverem ligadas, fica um aviso na barra de notificações com o botão \"Desligar agora\". "
                        + "E elas se desligam sozinhas depois de 5 minutos sem uso.")
                .setPositiveButton("Ligar", (d, w) -> MaosPonte.abrirTelaLigar(this))
                .setNegativeButton("Cancelar", (d, w) -> montar())
                .setOnCancelListener(d -> montar())
                .show();
    }

    private String maosEstado() {
        if (!MaosPonte.instalado(this)) return "instalar";
        if (MaosPonte.versaoInstalada(this) < MaosPonte.VERSAO) return "atualizar";
        return maosProntas() ? "✓ ligadas" : "ligar";
    }

    private void instalarMaos() {
        if (!getPackageManager().canRequestPackageInstalls()) {
            Cerebro.prefs(this).edit().putBoolean("maos_instalar", true).apply();
            Toast.makeText(this, "Ligue a chave da Gota (\"Autorizar permissão\" ou \"Permitir desta fonte\") e volte aqui", Toast.LENGTH_LONG).show();
            startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, android.net.Uri.parse("package:" + getPackageName())));
            return;
        }
        rede.submit(() -> {
            try { Complemento.instalarEmbutido(this); }
            catch (Exception e) { h.post(() -> Toast.makeText(this, "Não consegui instalar: " + e.getMessage(), Toast.LENGTH_LONG).show()); }
        });
    }

    private void guiaMaos() {
        android.os.Bundle st = MaosPonte.status(this);
        boolean inst = MaosPonte.instalado(this) && MaosPonte.versaoInstalada(this) >= MaosPonte.VERSAO;
        boolean acess = st != null && st.getBoolean("acessibilidade"), avisos = st != null && st.getBoolean("notificacoes");
        String passos = (inst ? "✅" : "1️⃣") + " Instalar as Mãos (um complemento da Gota)\n"
                + (acess ? "✅" : "2️⃣") + " Liberar e ligar na Acessibilidade\n"
                + (avisos ? "✅" : "3️⃣") + " Ler notificações (opcional)";
        String msg = "Com as Mãos, a Gota usa os apps por você quando você pedir: lê a tela, toca, escreve e rola.\n\n"
                + "🔒 Ela nunca age sozinha, não lê senhas e mostra um cartão pedindo sua permissão antes de enviar, "
                + "pagar, comprar ou apagar qualquer coisa. Para parar na hora, toque na gota.\n\n"
                + "⚠️ Apps de banco bloqueiam o celular quando veem a Acessibilidade ligada. Por isso as Mãos ficam desligadas: "
                + "ligue só quando for usar e desligue antes de abrir o banco (tem o botão \"Desligar agora\" no aviso da barra de cima). "
                + "Elas também se desligam sozinhas depois de 5 minutos sem uso.\n\n" + passos;
        AlertDialog.Builder b = new AlertDialog.Builder(this).setTitle("🖐️ Mãos da Gota").setMessage(msg)
                .setNegativeButton("Agora não", (d, w) -> Cerebro.prefs(this).edit().remove("maos_guia").apply());
        if (!inst) {
            b.setPositiveButton(MaosPonte.instalado(this) ? "Atualizar" : "Instalar", (d, w) -> instalarMaos());
        } else if (!acess) {
            b.setMessage(msg + "\n\nO Android protege esta permissão, então são 3 toques:\n"
                    + "a) \"Ligar\": tente ligar \"Mãos da Gota\" (na Samsung fica em Aplicativos instalados). Se aparecer \"Acesso negado\", toque em Fechar e volte aqui.\n"
                    + "b) \"Liberar\": toque nos ⋮ (canto de cima) › \"Permitir configurações restritas\" e volte.\n"
                    + "c) \"Ligar\" de novo: ligue e toque em Permitir.");
            b.setNeutralButton("Liberar", (d, w) -> {
                Cerebro.prefs(this).edit().putBoolean("maos_guia", true).apply();
                startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:" + MaosPonte.PACOTE)));
            });
            b.setPositiveButton("Ligar", (d, w) -> {
                Cerebro.prefs(this).edit().putBoolean("maos_guia", true).apply();
                try {
                    startActivity(new Intent("android.settings.ACCESSIBILITY_DETAILS_SETTINGS")
                            .putExtra(Intent.EXTRA_COMPONENT_NAME, MaosPonte.PACOTE + "/" + MaosPonte.PACOTE + ".Maos"));
                } catch (Exception e) { startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)); }
            });
        } else if (!avisos) {
            b.setNeutralButton("Desligar agora", (d, w) -> desligarMaos());
            b.setPositiveButton("Ligar notificações", (d, w) -> startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                    .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, MaosPonte.PACOTE + "/" + MaosPonte.PACOTE + ".Avisos")));
        } else {
            Cerebro.prefs(this).edit().remove("maos_guia").apply();
            b.setMessage(msg + "\n\nTudo ligado! Peça no chat, por exemplo: \"lê as últimas mensagens do grupo da família\".");
            b.setPositiveButton("Ok", null);
            b.setNeutralButton("Desligar agora", (d, w) -> desligarMaos());
        }
        b.show();
    }

    private void desligarMaos() {
        rede.submit(() -> {
            MaosPonte.desligar(this);
            h.postDelayed(() -> { Toast.makeText(this, "Mãos desligadas. Para usar de novo, é só religar aqui.", Toast.LENGTH_LONG).show(); recreate(); }, 600);
        });
    }

    private boolean tecladoLigado() {
        for (android.view.inputmethod.InputMethodInfo i : getSystemService(android.view.inputmethod.InputMethodManager.class).getEnabledInputMethodList())
            if (i.getPackageName().equals(getPackageName())) return true;
        return false;
    }

    /** Desligado: abre a lista de teclados do Android. Ligado: mostra o seletor para trocar de teclado. */
    private void ligarTeclado() {
        if (tecladoLigado()) {
            getSystemService(android.view.inputmethod.InputMethodManager.class).showInputMethodPicker();
            return;
        }
        new android.app.AlertDialog.Builder(this)
                .setTitle("Teclado da Gota ⌨️")
                .setMessage("Com ele você dita direto no WhatsApp, e-mail ou qualquer campo, pede para a Gota escrever "
                        + "a mensagem e melhora textos. Para trocar de teclado, toque em ⌨️ no chat da Gota (ou na notificação dela); "
                        + "para letras, o 🌐 volta ao seu teclado de sempre.\n\n"
                        + "Na tela que abrir, ligue \"Teclado da Gota\" e volte aqui. O Android mostra um aviso padrão para "
                        + "qualquer teclado novo: a Gota nunca lê campos de senha e só envia o texto para a sua IA quando você toca em 💬 ou ✨.")
                .setPositiveButton("Abrir", (d, w) -> startActivity(new Intent(android.provider.Settings.ACTION_INPUT_METHOD_SETTINGS)))
                .setNegativeButton("Agora não", null).show();
    }

    private View linhaAcao(String rotulo, String estado, boolean ok, Runnable acao) {
        LinearLayout c = new LinearLayout(this);
        c.setGravity(Gravity.CENTER_VERTICAL);
        c.setBackground(fundo(CARTAO, 14));
        c.setPadding(dp(14), dp(12), dp(14), dp(12));
        c.addView(texto(rotulo, 15, false, Color.WHITE), new LinearLayout.LayoutParams(0, -2, 1));
        c.addView(texto(estado, 13, true, ok ? 0xFF6EE7B7 : 0xFF93C5FD));
        if (!ok) c.setOnClickListener(v -> acao.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(6);
        c.setLayoutParams(lp);
        return c;
    }

    // ---------- lembretes, estilo, tela bloqueada ----------

    private void verLembretes() {
        rede.submit(() -> {
            try {
                JSONArray l = Cerebro.chamar(this, "/lembretes", new JSONObject(), 15000, null).optJSONArray("lembretes");
                runOnUiThread(() -> {
                    if (l == null || l.length() == 0) {
                        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert).setTitle("⏰ Lembretes e rotinas")
                                .setMessage("Nenhum por enquanto. Peça no chat, por exemplo:\n• \"me lembra de tomar o remédio todo dia às 8\"\n• \"toda sexta às 18h me manda um resumo dos e-mails\"")
                                .setPositiveButton("Ok", null).show();
                        return;
                    }
                    String[] itens = new String[l.length()];
                    for (int i = 0; i < l.length(); i++) {
                        JSONObject o = l.optJSONObject(i);
                        itens[i] = (o.optString("tarefa").isEmpty() ? "⏰ " : "🔁 ") + o.optString("texto") + "\n    " + o.optString("descricao");
                    }
                    new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert).setTitle("Toque para apagar")
                            .setItems(itens, (d, w) -> {
                                JSONObject o = l.optJSONObject(w);
                                new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert).setMessage("Apagar \"" + o.optString("texto") + "\"?")
                                        .setPositiveButton("Apagar", (d2, w2) -> rede.submit(() -> {
                                            try { Cerebro.chamar(this, "/lembretes/apagar", new JSONObject().put("id", o.optString("id")), 15000, null); } catch (Exception ignored) {}
                                            runOnUiThread(this::verLembretes);
                                        }))
                                        .setNegativeButton("Cancelar", null).show();
                            })
                            .setPositiveButton("Fechar", null).show();
                });
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this, "Não consegui ver: " + e.getMessage(), Toast.LENGTH_LONG).show());
            }
        });
    }

    private void editarEstilo() {
        rede.submit(() -> {
            String atual = "";
            try { atual = Cerebro.chamar(this, "/config", new JSONObject(), 15000, null).optString("estilo"); } catch (Exception ignored) {}
            final String a = atual;
            runOnUiThread(() -> {
                EditText e = campo("Ex.: escrevo curto, sem ponto final, uso \"kkk\" e 😅, chamo amigos de \"mano\"", a, true);
                LinearLayout f = new LinearLayout(this);
                f.setPadding(dp(20), dp(8), dp(20), 0);
                f.addView(e, new LinearLayout.LayoutParams(-1, -2));
                new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert).setTitle("✍️ Como você escreve?")
                        .setMessage("A Gota usa isso quando escreve mensagens por você. Pode colar 2 ou 3 mensagens suas como exemplo.")
                        .setView(f)
                        .setPositiveButton("Salvar", (d, w) -> rede.submit(() -> {
                            try { Cerebro.chamar(this, "/config", new JSONObject().put("estilo", e.getText().toString()), 15000, null); } catch (Exception ignored) {}
                        }))
                        .setNegativeButton("Cancelar", null).show();
            });
        });
    }

    private void guiaBloqueado() {
        AlertDialog.Builder b = new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert).setTitle("🔒 Falar com o celular bloqueado")
                .setMessage("Com o celular bloqueado a Gota fica no modo seguro: responde perguntas e ajuda com alarme, timer e lembrete, mas não lê mensagens, agenda nem usa as Mãos.\n\n"
                        + "1️⃣ Botão rápido: puxe a barra de cima e adicione \"Falar com a Gota\" (toque em Adicionar abaixo).\n\n"
                        + "2️⃣ Botão lateral (Samsung): Configurações › Recursos avançados › Botão lateral › Pressionar duas vezes › Abrir app › \"Falar com a Gota\".\n\n"
                        + "3️⃣ Ícone: \"Falar com a Gota\" também aparece na sua lista de apps.")
                .setPositiveButton("Fechar", null);
        if (android.os.Build.VERSION.SDK_INT >= 33)
            b.setNeutralButton("Adicionar", (d, w) -> getSystemService(android.app.StatusBarManager.class).requestAddTileService(
                    new android.content.ComponentName(this, GotaTile.class), "Falar com a Gota",
                    android.graphics.drawable.Icon.createWithResource(this, R.drawable.ic_gota_tile), getMainExecutor(), r -> {}));
        b.show();
    }

    private void mostrarPrivacidade() {
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Seus dados").setMessage(Relatorio.PRIVACIDADE).setPositiveButton("Entendi", null).show();
    }

    // ---------- backup ----------

    private String senhaBackup;

    private void fazerBackup() {
        EditText e = campo("Senha (opcional, mas recomendada)", "", false);
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        FrameLayout f = new FrameLayout(this);
        f.setPadding(dp(20), dp(8), dp(20), 0);
        f.addView(e);
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Fazer backup")
                .setMessage("Com senha, só quem souber a senha consegue abrir o arquivo. Não esqueça dela: sem a senha não dá para restaurar.")
                .setView(f)
                .setPositiveButton("Escolher onde salvar", (d, w) -> {
                    senhaBackup = e.getText().toString();
                    Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/octet-stream")
                            .putExtra(Intent.EXTRA_TITLE, "Gota-backup-" + new java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.ROOT).format(new java.util.Date()) + ".gota");
                    startActivityForResult(i, 10);
                })
                .setNegativeButton("Cancelar", null).show();
    }

    private void escolherBackup() {
        startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), 11);
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (res != RESULT_OK || data == null || data.getData() == null) return;
        Uri u = data.getData();
        if (req == 10) {
            String senha = senhaBackup;
            senhaBackup = null;
            rede.submit(() -> {
                String msg;
                try (java.io.OutputStream o = getContentResolver().openOutputStream(u, "w")) {
                    o.write(Backup.criar(this, senha));
                    msg = "Backup salvo ✓";
                } catch (Exception ex) { msg = "Não consegui salvar o backup: " + ex.getMessage(); }
                final String m = msg;
                runOnUiThread(() -> Toast.makeText(this, m, Toast.LENGTH_LONG).show());
            });
        } else if (req == 11) {
            rede.submit(() -> {
                try (java.io.InputStream in = getContentResolver().openInputStream(u)) {
                    byte[] b = Backup.ler(in);
                    runOnUiThread(() -> restaurar(b, null));
                } catch (Exception ex) {
                    runOnUiThread(() -> Toast.makeText(this, "Não consegui abrir o arquivo.", Toast.LENGTH_LONG).show());
                }
            });
        }
    }

    private void restaurar(byte[] b, String senha) {
        if (Backup.temSenha(b) && senha == null) {
            EditText e = campo("Senha do backup", "", false);
            e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
            FrameLayout f = new FrameLayout(this);
            f.setPadding(dp(20), dp(8), dp(20), 0);
            f.addView(e);
            new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                    .setTitle("Backup com senha").setView(f)
                    .setPositiveButton("Restaurar", (d, w) -> restaurar(b, e.getText().toString()))
                    .setNegativeButton("Cancelar", null).show();
            return;
        }
        rede.submit(() -> {
            String msg;
            try {
                Backup.restaurar(this, b, senha);
                Cerebro.prefs(this).edit().putBoolean("bemvindo", true).apply();
                msg = "Tudo de volta! ✓";
            } catch (Backup.SenhaErrada ex) { msg = "Senha errada. Tente de novo.";
            } catch (Exception ex) { msg = ex.getMessage() != null ? ex.getMessage() : "Não consegui restaurar."; }
            final String m = msg;
            runOnUiThread(() -> {
                Toast.makeText(this, m, Toast.LENGTH_LONG).show();
                lista.postDelayed(() -> { recarregarTela(); montar(); }, 2500);
            });
        });
    }
}

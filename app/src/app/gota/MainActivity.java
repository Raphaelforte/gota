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

/**
 * Tela principal do app, com a barra de baixo: Conversas · Tarefas · Explorar · Ajustes.
 * Conversas: a lista de gotas (deste celular e espelhos). Tarefas: Tópicos, Fluxos e Lembretes (PainelMais) do servidor
 * escolhido no cabeçalho. Explorar: atalhos para Biblioteca, E-mail, CRM, Habilidades, Loja, Cofre, Uso e Servidores.
 * Ajustes: busca + seções com página própria, no padrão das Configurações do PC. Antes do cadastro terminar, mostra os passos
 * (sem a barra). Também edita as gotas.
 */
public class MainActivity extends Activity {
    private static final int FUNDO = Ui.FUNDO, CARTAO = Ui.PAINEL, TEXTO_2 = Ui.TEXTO_2;
    private LinearLayout lista, raiz, cabBox, navBox;
    private ScrollView rolagem;
    private boolean casca = false;   // barra de baixo e cabeçalho fixo visíveis (falsos nos passos do cadastro)
    private android.graphics.Insets barras = android.graphics.Insets.NONE, teclado = android.graphics.Insets.NONE;
    private final ExecutorService rede = Executors.newSingleThreadExecutor();
    private final android.os.Handler h = new android.os.Handler(android.os.Looper.getMainLooper());
    private List<Gota> gotas = new ArrayList<>();
    private JSONArray provedores = new JSONArray(), contas = new JSONArray();
    private boolean editando = false;

    private int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    @Override
    protected void onCreate(Bundle b) {
        FloatService.acompanharApp(getApplication());   // o dock sai da frente enquanto o app está aberto
        super.onCreate(b);
        if (b != null) { tab = b.getString("tab", tab); sub = b.getString("sub", sub); }
        lista = new LinearLayout(this);
        lista.setOrientation(LinearLayout.VERTICAL);
        lista.setPadding(dp(16), dp(6), dp(16), dp(28));
        raiz = new LinearLayout(this);
        raiz.setOrientation(LinearLayout.VERTICAL);
        raiz.setBackgroundColor(FUNDO);
        cabBox = new LinearLayout(this);
        cabBox.setOrientation(LinearLayout.VERTICAL);
        raiz.addView(cabBox, new LinearLayout.LayoutParams(-1, -2));
        rolagem = new ScrollView(this);
        rolagem.setFillViewport(true);
        FrameLayout centro = new FrameLayout(this);
        FrameLayout.LayoutParams lc = new FrameLayout.LayoutParams(Math.min(dp(largo() ? 760 : 600), getResources().getDisplayMetrics().widthPixels), -2);
        lc.gravity = Gravity.CENTER_HORIZONTAL;
        centro.addView(lista, lc);
        rolagem.addView(centro);
        raiz.addView(rolagem, new LinearLayout.LayoutParams(-1, 0, 1));
        navBox = new LinearLayout(this);
        navBox.setOrientation(LinearLayout.VERTICAL);
        navBox.setBackgroundColor(0xFF1B1B1E);
        raiz.addView(navBox, new LinearLayout.LayoutParams(-1, -2));
        // borda a borda: o conteúdo fica entre a barra de status e a barra de baixo; com o teclado aberto a barra sai da frente
        raiz.setOnApplyWindowInsetsListener((v, ins) -> {
            barras = ins.getInsets(android.view.WindowInsets.Type.systemBars());
            teclado = ins.getInsets(android.view.WindowInsets.Type.ime());
            ajustarBordas();
            return android.view.WindowInsets.CONSUMED;
        });
        setContentView(raiz);
    }

    private void ajustarBordas() {
        boolean tec = teclado.bottom > barras.bottom;
        boolean nav = casca && !tec;
        navBox.setVisibility(nav ? View.VISIBLE : View.GONE);
        navBox.setPadding(barras.left, 0, barras.right, barras.bottom);
        raiz.setPadding(0, barras.top, 0, tec ? teclado.bottom : nav ? 0 : barras.bottom);
        cabBox.setPadding(barras.left, 0, barras.right, 0);   // barra do sistema de lado (paisagem): nada embaixo dela
        rolagem.setPadding(barras.left, 0, barras.right, 0);
    }

    /** Liga/desliga a casca (cabeçalho fixo + barra de baixo). Sem ela, a tela é só a lista rolável (cadastro). */
    private void modoCasca(boolean ligar) {
        casca = ligar;
        if (!ligar) { cabBox.removeAllViews(); navBox.removeAllViews(); }
        cabBox.setVisibility(ligar ? View.VISIBLE : View.GONE);
        ajustarBordas();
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
        } else if (getIntent().getBooleanExtra("teclado", false)) {   // ícone de teclado do mini chat com o Teclado da Gota desligado
            getIntent().removeExtra("teclado");
            tab = "ajustes"; sub = "voz";
            h.postDelayed(this::ligarTeclado, 300);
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
        if (getIntent().getStringExtra("ir") != null) {   // atalho de outra tela/notificação (ex.: Mais antigo → Tarefas)
            tab = getIntent().getStringExtra("ir");
            sub = getIntent().getStringExtra("sub") == null ? "" : getIntent().getStringExtra("sub");
            getIntent().removeExtra("ir");
            getIntent().removeExtra("sub");
            editando = false;
        } else if (painel != null && casca && !editando) {   // voltando para Tarefas/Explorar: mantém o tópico aberto e a rolagem
            painel.retomar();
            return;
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

    // ---------- peças de interface (padrão da janela do PC: ver Ui) ----------

    private TextView texto(String s, float tam, boolean negrito, int cor) {
        TextView t = Ui.texto(this, s, tam, negrito, cor == Color.WHITE ? Ui.TEXTO : cor);
        t.setPadding(0, dp(3), 0, dp(3));
        return t;
    }

    private TextView titulo(String s) { return Ui.grupo(this, s); }

    private GradientDrawable fundo(int cor, float raio) { return Ui.fundo(this, cor, raio); }

    private TextView botao(String s, boolean principal, Runnable acao) { return Ui.botao(this, s, principal, acao); }

    private EditText campo(String dica, String valor, boolean multilinha) {
        EditText e = Ui.campo(this, dica, valor);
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
        topo.addView(g, new LinearLayout.LayoutParams(dp(38), dp(38)));
        LinearLayout t = new LinearLayout(this);
        t.setOrientation(LinearLayout.VERTICAL);
        t.setPadding(dp(10), 0, dp(6), 0);
        t.addView(Ui.texto(this, "Gotas", 20, true, Ui.TEXTO));
        TextView st = Ui.texto(this, sub, 12.5f, false, Ui.TEXTO_2);
        st.setMaxLines(2);   // com os botões Mais e Servidores ao lado, numa linha só era cortado
        st.setEllipsize(android.text.TextUtils.TruncateAt.END);
        t.addView(st);
        topo.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
        lista.addView(topo);
        return topo;
    }

    // ---------- tela principal ----------

    private void montar() {
        if (painel != null) { painel.parar(); painel = null; }
        editando = false;
        lista.removeAllViews();
        modoCasca(false);
        boolean sobrepor = Settings.canDrawOverlays(this);
        boolean mic = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
        boolean notif = checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED;
        cabecalho("Assistentes por cima de qualquer app.");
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
            new AlertDialog.Builder(this, Ui.DIALOGO)
                    .setTitle("Pronto!")
                    .setMessage("Sua Gota está na lateral da tela, por cima de qualquer app.\n\n"
                            + "• Toque nela para falar.\n• Arraste para o meio da tela para abrir o chat.\n• Arraste para a outra borda para trocar de lado.")
                    .setPositiveButton("Entendi", null).show();
        }

        lista.removeAllViews();   // cadastro feito: a casca (cabeçalho + barra de baixo) no lugar do logo
        desenharCasca(arquivos);
    }

    // ---------- casca: cabeçalho fixo, conteúdo e barra de baixo ----------

    private String tab = "conversas", sub = "";   // sub: Tarefas = topicos|fluxos|lembretes; Explorar/Ajustes = página aberta ("" = raiz)
    private PainelMais painel;
    private static final String[][] NAV = {{"conversas", "Conversas"}, {"tarefas", "Tarefas"}, {"explorar", "Explorar"}, {"ajustes", "Ajustes"}};
    private static final int[] NAV_IC = {Icone.CHAT, Icone.TAREFAS, Icone.EXPLORAR, Icone.CONFIG};

    /** Vai para uma aba (e página dela). Usado pela barra de baixo, pelos atalhos e pelo PainelMais. */
    void irPara(String t, String s) {
        tab = t;
        sub = s == null ? "" : s;
        if (!editando) montar();
        rolagem.scrollTo(0, 0);
    }

    private void desenharCasca(boolean arquivos) {
        modoCasca(true);
        navBox.removeAllViews();
        navBox.addView(Ui.barraNav(this, NAV, NAV_IC, tab, id -> {
            if (id.equals(tab) && (sub.isEmpty() || id.equals("tarefas"))) { rolagem.smoothScrollTo(0, 0); return; }
            irPara(id, null);
        }));
        cabBox.removeAllViews();
        Blocos b = new Blocos();
        switch (tab) {
            case "tarefas": telaTarefas(); break;
            case "explorar": telaExplorar(); break;
            case "ajustes": telaAjustes(b, arquivos); break;
            default:
                tab = "conversas";
                cabBox.addView(Ui.cabecalho(this, "Conversas", null, Ui.botaoIcone(this, Icone.MAIS, "Nova gota", () -> editar(null))));
                abaGotas(lista, b);
        }
        // gotas, provedores e contas: a lista e as páginas dos Ajustes (e o editor, que abre de lá) usam
        if (tab.equals("conversas") || tab.equals("ajustes")) carregarDados(b.cartoes, b.ctas, b.provs, b.usoTxt, b.pils, b.semanal);
    }

    /** Seletor de servidor do cabeçalho: trocar redesenha a tela no servidor novo. */
    private View seletor() { return Ui.seletorServidor(this, id -> { if (!editando) montar(); }); }

    /** Painel das telas por servidor (Tópicos, Fluxos, Lembretes, Uso, Biblioteca, CRM) dentro da lista. */
    private void abrirPainel(String qual) {
        TextView aviso = Ui.aviso(this);
        lista.addView(aviso, Ui.margem(-1, dp(10)));
        LinearLayout corpo = caixa();
        lista.addView(corpo);
        painel = new PainelMais(this, corpo, aviso);
        painel.mostrar(qual, Ui.servidorEscolhido(this));
    }

    // ----- Tarefas: Tópicos · Fluxos · Lembretes -----
    private void telaTarefas() {
        if (!sub.equals("fluxos") && !sub.equals("lembretes")) sub = "topicos";
        cabBox.addView(Ui.cabecalho(this, "Tarefas", null, seletor()));
        String[][] seg = {{"topicos", "Tópicos"}, {"fluxos", "Fluxos"}, {"lembretes", "Lembretes"}};
        lista.addView(Ui.segmentosLargos(this, seg, sub, id -> { if (!id.equals(sub)) irPara("tarefas", id); }), Ui.margem(-1, dp(6)));
        abrirPainel(sub);
    }

    // ----- Explorar: grade de atalhos (Uso, Biblioteca e CRM abrem aqui mesmo, com o seletor de servidor) -----
    private void telaExplorar() {
        if (sub.equals("uso") || sub.equals("biblioteca") || sub.equals("crm")) {
            String t = sub.equals("uso") ? "Uso" : sub.equals("crm") ? "CRM" : "Biblioteca";
            cabBox.addView(Ui.cabecalho(this, t, () -> irPara("explorar", null), seletor()));
            abrirPainel(sub);
            return;
        }
        sub = "";
        cabBox.addView(Ui.cabecalho(this, "Explorar", null));
        lista.addView(titulo("Trabalho"));
        lista.addView(Ui.grade(this, 3, new String[][]{{"Biblioteca", "Arquivos das gotas"}, {"E-mail", "Caixa e respostas"}, {"CRM", "Clientes e pagamentos"}},
                new int[]{Icone.BIBLIOTECA, Icone.ENVELOPE, Icone.CRM},
                new Runnable[]{() -> irPara("explorar", "biblioteca"), () -> startActivity(new Intent(this, EmailActivity.class)), () -> irPara("explorar", "crm")}));
        lista.addView(titulo("Ferramentas"));
        lista.addView(Ui.grade(this, 3, new String[][]{{"Habilidades", "Ensine tarefas às gotas"}, {"Loja", "Apps e integrações"}, {"Cofre", "Senhas e chaves"}},
                new int[]{Icone.BRILHO, Icone.SACOLA, Icone.CADEADO},
                new Runnable[]{() -> startActivity(new Intent(this, HabilidadesActivity.class)), () -> startActivity(new Intent(this, IntegracoesActivity.class)),
                        () -> startActivity(new Intent(this, CofreActivity.class))}));
        lista.addView(titulo("Conta"));
        lista.addView(Ui.grade(this, 3, new String[][]{{"Uso", "Planos e consumo"}, {"Servidores", ServidorService.ligado(this) ? "Servidor ligado" : "Celular, PC e VPS"}},
                new int[]{Icone.USO, Icone.COMPUTADOR},
                new Runnable[]{() -> irPara("explorar", "uso"), () -> startActivity(new Intent(this, ServidoresActivity.class))}));
    }

    // ----- Ajustes: busca + seções com página própria (padrão das Configurações do PC) -----

    /** {id, nome, descrição, palavras da busca}. */
    private static final String[][] SECOES = {
            {"geral", "Geral", "Seu nome, jeito de escrever, permissões", "nome apelido como me chamar estilo escrevo resumo semana semanal bateria tela apagada arquivos documentos agenda contatos calendário"},
            {"aparencia", "Aparência", "Letra grande, cores e roupinhas", "aparência modo simples letra grande fonte cor cores roupinha roupa tamanho visual"},
            {"notificacoes", "Notificações", "Avisos, sons e gota proativa", "notificação notificações aviso avisos som sons proativa compromisso códigos"},
            {"voz", "Voz e relógio", "Microfone, teclado, relógio, celular bloqueado", "voz microfone falar ditar teclado relógio watch galaxy bloqueado tela bloqueada botão lateral"},
            {"dock", "Dock e gotinha", "Mostrar, esconder, lado e tamanho", "dock gotinha gotinhas flutuante mostrar esconder lado altura tamanho ocultar borda tela"},
            {"maos", "Uso do celular (Mãos)", "A Gota usa os apps por você", "mãos maos acessibilidade apps tocar ler tela banco botão rápido desligar"},
            {"contas", "Contas de IA", "Conta Gota, Claude, ChatGPT e provedores", "conta contas claude chatgpt codex ia chave api provedor provedores openrouter gemini login renovar plano uso conta gota sincronizar"},
            {"atalhos", "Atalhos do chat", "Botões no topo da conversa", "atalho atalhos pílula pílulas botões chat automações"},
            {"backup", "Backup", "Guardar e restaurar num arquivo", "backup restaurar copia cópia arquivo senha"},
            {"ajuda", "Ajuda e novidades", "Novidades, suporte e privacidade", "ajuda novidades suporte relatório privacidade dados versão dicas"},
    };
    private static final int[] SECOES_IC = {Icone.AJUSTES, Icone.PALETA, Icone.SINO, Icone.MIC, Icone.DOCK, Icone.MAO, Icone.CHAVE, Icone.RAIO, Icone.CAIXA, Icone.AJUDA};

    /** Itens que a busca acha dentro das seções: {seção, título}. */
    private static final String[][] ITENS_AJUSTES = {
            {"geral", "Como a gota deve te chamar"}, {"geral", "Como eu escrevo"}, {"geral", "Resumo da semana"}, {"geral", "Funcionar com a tela apagada"},
            {"geral", "Organizar seus arquivos"}, {"geral", "Agenda e contatos do celular"},
            {"aparencia", "Modo simples (letra grande)"}, {"aparencia", "Cores e roupinhas das gotas"}, {"aparencia", "Tamanho e lado das gotinhas"},
            {"notificacoes", "Permitir notificações"}, {"notificacoes", "Sons das gotas"}, {"notificacoes", "Gota proativa"},
            {"voz", "Microfone"}, {"voz", "Teclado da Gota"}, {"voz", "Conversar pelo relógio"}, {"voz", "Falar com o celular bloqueado"},
            {"dock", "Mostrar as gotinhas na tela"}, {"dock", "Ajustes do dock"},
            {"maos", "Mãos da Gota"}, {"maos", "Desligar as Mãos sozinha"}, {"maos", "Botão rápido das Mãos"},
            {"contas", "Conta Gota"}, {"contas", "Conectar conta do Claude"}, {"contas", "Conectar conta do ChatGPT"}, {"contas", "Provedores e chaves de API"}, {"contas", "Uso dos planos"},
            {"atalhos", "Novo atalho"}, {"backup", "Fazer backup"}, {"backup", "Restaurar um backup"},
            {"ajuda", "Novidades"}, {"ajuda", "Enviar relatório para o suporte"}, {"ajuda", "Como a Gota trata seus dados"},
    };

    private String buscaAjustes = "";

    private static String semAcento(String s) {
        return java.text.Normalizer.normalize(s == null ? "" : s, java.text.Normalizer.Form.NFD).replaceAll("\\p{M}", "").toLowerCase(java.util.Locale.ROOT);
    }

    private int indiceSecao(String id) {
        for (int i = 0; i < SECOES.length; i++) if (SECOES[i][0].equals(id)) return i;
        return -1;
    }

    private void telaAjustes(Blocos b, boolean arquivos) {
        int k = indiceSecao(sub);
        if (k >= 0) {
            cabBox.addView(Ui.cabecalho(this, SECOES[k][1], () -> irPara("ajustes", null)));
            switch (sub) {
                case "geral": secGeral(b, arquivos); break;
                case "aparencia": secAparencia(); break;
                case "notificacoes": secNotificacoes(); break;
                case "voz": secVoz(); break;
                case "dock": secDock(); break;
                case "maos": secMaos(); break;
                case "contas": secContas(b); break;
                case "atalhos": secAtalhos(b); break;
                case "backup": secBackup(); break;
                default: secAjuda();
            }
            return;
        }
        sub = "";
        cabBox.addView(Ui.cabecalho(this, "Ajustes", null));
        EditText[] e = new EditText[1];
        lista.addView(Ui.busca(this, "Buscar nos ajustes…", e), Ui.margem(-1, dp(6)));
        LinearLayout res = caixa();
        lista.addView(res);
        e[0].setText(buscaAjustes);
        Runnable desenhar = () -> desenharAjustes(res);
        e[0].addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence c, int a, int x, int n) {}
            public void onTextChanged(CharSequence c, int a, int x, int n) {}
            public void afterTextChanged(android.text.Editable s) { buscaAjustes = s.toString().trim(); desenhar.run(); }
        });
        desenhar.run();
    }

    private void desenharAjustes(LinearLayout res) {
        res.removeAllViews();
        String q = semAcento(buscaAjustes);
        if (q.isEmpty()) {
            List<View> l = new ArrayList<>();
            for (int i = 0; i < SECOES.length; i++) l.add(linhaSecao(i));
            res.addView(new View(this), new LinearLayout.LayoutParams(1, dp(8)));
            por(res, l);
            return;
        }
        // resultados: itens das seções primeiro (vão direto para a página), depois as seções
        List<View> l = new ArrayList<>();
        for (String[] it : ITENS_AJUSTES) {
            int k = indiceSecao(it[0]);
            if (!semAcento(it[1]).contains(q)) continue;
            l.add(Ui.linha(this, Ui.icone(this, SECOES_IC[k], Ui.TEXTO_2, 20), it[1], SECOES[k][1],
                    Ui.icone(this, Icone.SETA, Ui.TEXTO_3, 16), () -> irPara("ajustes", it[0])));
        }
        for (int i = 0; i < SECOES.length; i++)
            if (semAcento(SECOES[i][1] + " " + SECOES[i][2] + " " + SECOES[i][3]).contains(q)) l.add(linhaSecao(i));
        if (l.isEmpty()) { res.addView(texto("Nada encontrado com \"" + buscaAjustes + "\".", 13.5f, false, TEXTO_2), Ui.margem(-1, dp(14))); return; }
        res.addView(new View(this), new LinearLayout.LayoutParams(1, dp(8)));
        por(res, l);
    }

    private View linhaSecao(int i) {
        String id = SECOES[i][0];
        return Ui.linha(this, Ui.icone(this, SECOES_IC[i], Ui.TEXTO_2, 20), SECOES[i][1], SECOES[i][2],
                Ui.icone(this, Icone.SETA, Ui.TEXTO_3, 16), () -> irPara("ajustes", id));
    }

    /** Blocos que o carregamento assíncrono preenche (null quando não estão na tela atual). */
    private static final class Blocos {
        LinearLayout cartoes, ctas, provs, pils;
        TextView usoTxt;
        Switch semanal;
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (painel != null) painel.parar();
    }

    @Override
    protected void onSaveInstanceState(Bundle s) {
        super.onSaveInstanceState(s);
        s.putString("tab", tab);
        s.putString("sub", sub);
    }

    private boolean largo() { return getResources().getConfiguration().screenWidthDp >= 840; }

    /** Põe os itens num bloco de linhas planas separadas por fios finos (padrão das Configurações do PC). */
    private void por(LinearLayout destino, List<View> itens) {
        if (itens.isEmpty()) return;
        LinearLayout b = Ui.bloco(this);
        for (View v : itens) {
            Ui.soltar(v);
            v.setLayoutParams(new LinearLayout.LayoutParams(-1, -2));
            Ui.por(b, v);
        }
        destino.addView(b, Ui.margem(-1, dp(4)));
    }

    private void por(LinearLayout destino, View item) {
        List<View> l = new ArrayList<>();
        l.add(item);
        por(destino, l);
    }

    private LinearLayout caixa() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    // ----- aba Conversas: a lista de gotas no padrão do PC -----
    // busca + "＋", abas "Todos | Não lidas N", grupos por servidor (e pasta), linhas densas com avatar, papel, hora e prévia.

    private String filtroLista = "todos", buscaLista = "";
    private JSONArray servidoresLista;   // última resposta de /servidores: resumo das conversas daqui e as gotas dos outros servidores
    private LinearLayout listaConversas, abasConversas;

    private void abaGotas(LinearLayout corpo, Blocos b) {
        if (!FloatService.rodando) {   // gotinhas escondidas: um aviso discreto para trazer de volta (o resto fica em Ajustes › Dock e gotinha)
            LinearLayout av = Ui.bloco(this);
            av.addView(Ui.linha(this, Ui.icone(this, Icone.DOCK, Ui.TEXTO_2, 20), "As gotinhas estão escondidas",
                    "Elas ficam na lateral, por cima de qualquer app.", Ui.botaoLinha(this, "Mostrar", true, this::ligar), null));
            corpo.addView(av, Ui.margem(-1, dp(8)));
        }
        LinearLayout lb = new LinearLayout(this);
        lb.setGravity(Gravity.CENTER_VERTICAL);
        EditText[] e = new EditText[1];
        lb.addView(Ui.busca(this, "Buscar conversa…", e), new LinearLayout.LayoutParams(0, -2, 1));
        corpo.addView(lb, Ui.margem(-1, dp(8)));
        e[0].setText(buscaLista);
        e[0].addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence c, int a, int x, int n) {}
            public void onTextChanged(CharSequence c, int a, int x, int n) {}
            public void afterTextChanged(android.text.Editable s) { buscaLista = s.toString().trim(); desenharLista(); }
        });

        abasConversas = caixa();
        corpo.addView(abasConversas, Ui.margem(-1, dp(4)));
        b.cartoes = caixa();
        listaConversas = b.cartoes;
        try { servidoresLista = new JSONArray(Cerebro.prefs(this).getString("lista_servidores", "[]")); } catch (Exception ignored) {}
        if (gotas.isEmpty()) b.cartoes.addView(texto("Carregando…", 14, false, Ui.TEXTO_2));
        else desenharLista();
        corpo.addView(b.cartoes);
        carregarServidoresLista();
    }

    /** /servidores traz a última mensagem e as não lidas de cada gota, e as gotas dos outros servidores da conta. */
    private void carregarServidoresLista() {
        new Thread(() -> {
            try {
                JSONObject r = Cerebro.chamar(this, "/servidores", new JSONObject(), 30000, null);
                JSONArray sv = r.optJSONArray("servidores");
                if (sv == null) return;
                Cerebro.prefs(this).edit().putString("lista_servidores", sv.toString()).apply();
                runOnUiThread(() -> { servidoresLista = sv; if (!editando && tab.equals("conversas") && listaConversas != null) desenharLista(); });
            } catch (Exception ignored) {}   // cérebro antigo ou sem rede: fica só a lista local
        }, "lista").start();
    }

    private static final class Item {
        Gota g; JSONObject resumo; String servidor, grupo, papel, pasta; boolean online; int plataforma;
    }

    private void desenharLista() {
        if (listaConversas == null || editando) return;
        List<Item> itens = new ArrayList<>();
        java.util.Map<String, JSONObject> resumoLocal = new java.util.HashMap<>();
        java.util.Map<String, JSONObject> jsonLocal = new java.util.HashMap<>();
        String nomeLocal = "Este celular";
        JSONObject servLocal = null;
        for (int i = 0; servidoresLista != null && i < servidoresLista.length(); i++) {
            JSONObject s = servidoresLista.optJSONObject(i);
            if (s == null || !s.optString("id").equals("local")) continue;
            servLocal = s;
            if (!s.optString("nome").isEmpty()) nomeLocal = s.optString("nome") + " (este)";
            JSONArray gs = s.optJSONArray("gotas");
            for (int k = 0; gs != null && k < gs.length(); k++) { JSONObject o = gs.optJSONObject(k); if (o != null) resumoLocal.put(o.optString("id"), o); }
        }
        try {
            JSONArray a = new JSONArray(Cerebro.prefs(this).getString("gotas", "[]"));
            for (int i = 0; i < a.length(); i++) { JSONObject o = a.optJSONObject(i); if (o != null) jsonLocal.put(o.optString("id"), o); }
        } catch (Exception ignored) {}
        for (Gota g : gotas) {
            Item it = new Item();
            it.g = g;
            it.resumo = resumoLocal.get(g.id);
            JSONObject o = jsonLocal.get(g.id);
            it.papel = o != null ? o.optString("papel") : it.resumo != null ? it.resumo.optString("papel") : "";
            it.pasta = o != null ? o.optString("pasta") : it.resumo != null ? it.resumo.optString("pasta") : "";
            it.grupo = nomeLocal;
            it.online = true;
            it.plataforma = Icone.CELULAR;
            itens.add(it);
        }
        for (int i = 0; servidoresLista != null && i < servidoresLista.length(); i++) {
            JSONObject s = servidoresLista.optJSONObject(i);
            if (s == null || s.optString("id").equals("local") || s.optBoolean("trancado") || s.optInt("v", 1) < 2) continue;
            JSONArray gs = s.optJSONArray("gotas");
            for (int k = 0; gs != null && k < gs.length(); k++) {
                JSONObject o = gs.optJSONObject(k);
                if (o == null || o.optString("id").isEmpty()) continue;
                if (o.has("espelhada") && !o.optBoolean("espelhada")) continue;   // de outro aparelho: só as que a pessoa adicionou
                Item it = new Item();
                it.g = Gota.de(o);
                it.resumo = o;
                it.servidor = s.optString("id");
                it.papel = o.optString("papel");
                it.pasta = o.optString("pasta");
                it.grupo = s.optString("nome", "Servidor");
                it.online = s.optBoolean("online");
                it.plataforma = Ui.iconePlataforma(s);
                itens.add(it);
            }
        }
        int naoLidas = 0;
        for (Item it : itens) if (it.resumo != null && it.resumo.optInt("nao_lidas") > 0) naoLidas++;
        // (antes, sem não lidas, a aba voltava sozinha para "Todos": o toque em "Não lidas" parecia não fazer nada)

        abasConversas.removeAllViews();
        String[][] abas = {{"todos", "Todos"}, {"naolidas", naoLidas > 0 ? "Não lidas  " + naoLidas : "Não lidas"}};
        abasConversas.addView(Ui.abas(this, abas, filtroLista, id -> { filtroLista = id; desenharLista(); }));

        listaConversas.removeAllViews();
        String q = buscaLista.toLowerCase(java.util.Locale.ROOT);
        String grupoAtual = null;
        int mostradas = 0;
        for (Item it : itens) {
            int nl = it.resumo == null ? 0 : it.resumo.optInt("nao_lidas");
            if (filtroLista.equals("naolidas") && nl == 0) continue;
            if (!q.isEmpty() && !(it.g.nome + " " + it.papel + " " + it.pasta + " " + it.grupo).toLowerCase(java.util.Locale.ROOT).contains(q)) continue;
            String grupo = it.grupo + (it.pasta.isEmpty() ? "" : "  ›  " + it.pasta);
            if (!grupo.equals(grupoAtual)) {
                grupoAtual = grupo;
                listaConversas.addView(cabecalhoGrupo(grupo, it.plataforma, it.servidor != null && !it.online));
            }
            listaConversas.addView(linhaConversa(it));
            mostradas++;
        }
        if (mostradas == 0)
            listaConversas.addView(texto(gotas.isEmpty() ? "Nenhuma gota ainda. Toque em ＋ para criar."
                    : filtroLista.equals("naolidas") && q.isEmpty() ? "Tudo lido. As conversas com mensagens novas aparecem aqui." : "Nada encontrado com \"" + buscaLista + "\".", 13.5f, false, Ui.TEXTO_2),
                    Ui.margem(-1, dp(16)));
        if (Sincronia.logado(this) && !filtroLista.equals("naolidas")) listaConversas.addView(linhaAdicionarEspelho());
    }

    private View cabecalhoGrupo(String nome, int icone, boolean offline) {
        LinearLayout l = new LinearLayout(this);
        l.setGravity(Gravity.CENTER_VERTICAL);
        l.setPadding(dp(4), dp(16), dp(4), dp(4));
        Icone ic = Ui.icone(this, icone, Ui.TEXTO_2, 16);
        ((LinearLayout.LayoutParams) ic.getLayoutParams()).rightMargin = dp(8);
        l.addView(ic);
        l.addView(Ui.umaLinha(Ui.texto(this, nome + (offline ? " · offline" : ""), 13, true, Ui.TEXTO_2)), new LinearLayout.LayoutParams(0, -2, 1));
        return l;
    }

    /** Uma conversa: avatar 40dp (com selo de não lidas e bolinha de online), nome + papel + hora, prévia numa linha. */
    private View linhaConversa(Item it) {
        Gota g = it.g;
        JSONObject res = it.resumo;
        LinearLayout l = new LinearLayout(this);
        l.setGravity(Gravity.CENTER_VERTICAL);
        l.setBaselineAligned(false);
        l.setMinimumHeight(dp(60));
        l.setPadding(dp(6), dp(8), dp(8), dp(8));
        l.setBackground(Ui.toque(this, 0, 8));

        FrameLayout av = new FrameLayout(this);
        GotaView v = new GotaView(this, true);
        v.setCor(Gota.cores(g.cor));
        v.setForma(g.forma.isEmpty() ? null : g.forma);
        v.setRoupa(g.roupaEfetiva());
        FrameLayout.LayoutParams lv = new FrameLayout.LayoutParams(dp(40), dp(40), Gravity.BOTTOM | Gravity.START);
        av.addView(v, lv);
        if (it.online && g.visivel && g.pronta) {
            View p = new View(this);
            GradientDrawable d = Ui.circulo(Ui.VERDE);
            d.setStroke(dp(2), Ui.FUNDO);
            p.setBackground(d);
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(dp(12), dp(12), Gravity.BOTTOM | Gravity.START);
            lp.leftMargin = dp(30);
            av.addView(p, lp);
        }
        int nl = res == null ? 0 : res.optInt("nao_lidas");
        if (nl > 0) {
            TextView bd = Ui.texto(this, nl > 99 ? "99+" : String.valueOf(nl), 10, true, Color.WHITE);
            bd.setGravity(Gravity.CENTER);
            GradientDrawable d = Ui.fundo(this, Ui.ROXO, 9);
            d.setStroke(dp(2), Ui.FUNDO);
            bd.setBackground(d);
            bd.setMinWidth(dp(18));
            bd.setPadding(dp(4), 0, dp(4), 0);
            av.addView(bd, new FrameLayout.LayoutParams(-2, dp(18), Gravity.TOP | Gravity.END));
        }
        LinearLayout.LayoutParams la = new LinearLayout.LayoutParams(dp(48), dp(46));
        la.rightMargin = dp(8);
        l.addView(av, la);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        LinearLayout l1 = new LinearLayout(this);
        l1.setGravity(Gravity.CENTER_VERTICAL);
        TextView nome = Ui.umaLinha(Ui.texto(this, g.nome, 15, true, Ui.TEXTO));
        l1.addView(nome, new LinearLayout.LayoutParams(-2, -2, 0));
        if (!it.papel.isEmpty()) {
            TextView pp = Ui.etiqueta(this, it.papel);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            lp.leftMargin = dp(6);
            l1.addView(pp, lp);
        }
        if (it.servidor != null && largo()) {   // espelho: selo com o aparelho onde a gota mora (no celular o cabeçalho do grupo já diz, e o selo cortava o nome)
            LinearLayout selo = new LinearLayout(this);
            selo.setGravity(Gravity.CENTER_VERTICAL);
            selo.setPadding(dp(5), 0, dp(6), 0);
            GradientDrawable sd = Ui.fundo(this, Color.TRANSPARENT, 5);
            sd.setStroke(dp(1), 0x33FFFFFF);
            selo.setBackground(sd);
            Icone si = Ui.icone(this, it.plataforma, Ui.TEXTO_3, 11);
            ((LinearLayout.LayoutParams) si.getLayoutParams()).rightMargin = dp(3);
            selo.addView(si);
            selo.addView(Ui.umaLinha(Ui.texto(this, it.grupo, 10.5f, false, Ui.TEXTO_3)));
            LinearLayout.LayoutParams ls = new LinearLayout.LayoutParams(-2, -2, 0);
            ls.leftMargin = dp(6);
            l1.addView(selo, ls);
        }
        l1.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
        JSONObject ult = res == null ? null : res.optJSONObject("ultima");
        TextView hora = Ui.texto(this, ult == null ? "" : Ui.hora(ult.optDouble("t", 0)), 12, false, nl > 0 ? Ui.ROXO : Ui.TEXTO_3);
        LinearLayout.LayoutParams lh = new LinearLayout.LayoutParams(-2, -2);
        lh.leftMargin = dp(8);
        l1.addView(hora, lh);
        col.addView(l1);

        String previa;
        int corPrevia = Ui.TEXTO_2;
        if (res != null && res.optBoolean("ocupada")) { previa = "pensando…"; corPrevia = Ui.ROXO; }
        else if (ult != null && !ult.optString("texto").isEmpty())
            previa = ("eu".equals(ult.optString("de")) ? "Você: " : "") + Md.plano(Acoes.semAcoes(ult.optString("texto"))).replace('\n', ' ');
        else if (!g.pronta) { previa = "conecte uma conta de IA"; corPrevia = Ui.LARANJA; }
        else previa = g.rotulo();
        if (!g.visivel) previa = "escondida da tela · " + previa;
        TextView pv = Ui.umaLinha(Ui.texto(this, previa, 13, false, corPrevia));
        pv.setPadding(0, dp(2), 0, 0);
        col.addView(pv);
        l.addView(col, new LinearLayout.LayoutParams(0, -2, 1));
        if (!g.visivel) l.setAlpha(0.6f);

        if (it.servidor == null) {
            l.setOnClickListener(x -> abrirConversa(g.id));   // tocar abre a conversa; Editar fica no toque longo
            l.setOnLongClickListener(x -> { menuConversa(it); return true; });
        } else {
            l.setOnClickListener(x -> abrirConversa(it.servidor + "/" + g.id));
            l.setOnLongClickListener(x -> { menuConversa(it); return true; });
        }
        return l;
    }

    /** Toque longo: abrir a conversa no dock, editar, mostrar/esconder na tela. */
    private void menuConversa(Item it) {
        Gota g = it.g;
        if (it.servidor != null) {
            Ui.dialogo(this).setTitle(g.nome + " · " + it.grupo)
                    .setItems(new String[]{"Abrir a conversa", "Tirar da lista"}, (d, w) -> {
                        if (w == 0) abrirConversa(it.servidor + "/" + g.id);
                        else espelhoMudar("/espelhadas/remover", it.servidor, g.id, "Tirei da lista. A conversa continua no " + it.grupo + ".", false);
                    }).show();
            return;
        }
        String[] ops = {"Abrir a conversa", "Editar", g.visivel ? "Esconder da tela" : "Mostrar na tela"};
        Ui.dialogo(this).setTitle(g.nome)
                .setItems(ops, (d, w) -> {
                    if (w == 0) abrirConversa(g.id);
                    else if (w == 1) editar(g);
                    else { g.visivel = !g.visivel; salvar(g, true); }
                }).show();
    }

    // ----- gotas de outros aparelhos (espelhos): a MESMA conversa, que mora no aparelho de origem -----

    private View linhaAdicionarEspelho() {
        LinearLayout l = new LinearLayout(this);
        l.setGravity(Gravity.CENTER_VERTICAL);
        l.setMinimumHeight(dp(56));
        l.setPadding(dp(6), dp(8), dp(8), dp(8));
        l.setBackground(Ui.toque(this, 0, 8));
        FrameLayout av = new FrameLayout(this);
        GradientDrawable d = Ui.circulo(Color.TRANSPARENT);
        d.setStroke(dp(1), Ui.BORDA);
        av.setBackground(d);
        av.addView(Ui.icone(this, Icone.MAIS, Ui.TEXTO_2, 18), new FrameLayout.LayoutParams(dp(18), dp(18), Gravity.CENTER));
        LinearLayout.LayoutParams la = new LinearLayout.LayoutParams(dp(40), dp(40));   // mesmo eixo e coluna de texto dos avatares
        la.rightMargin = dp(16);
        l.addView(av, la);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.addView(Ui.texto(this, "Adicionar gota de outro aparelho", 15, true, Ui.TEXTO_2));
        TextView sub = Ui.texto(this, "A mesma conversa, ao vivo, em todos os aparelhos", 13, false, Ui.TEXTO_3);
        sub.setPadding(0, dp(2), 0, 0);
        col.addView(sub);
        l.addView(col, new LinearLayout.LayoutParams(0, -2, 1));
        l.setOnClickListener(x -> adicionarEspelho());
        return l;
    }

    /** Passo 1: escolher o aparelho. Passo 2: escolher a gota de lá. Ela entra na lista como espelho (não é cópia). */
    private void adicionarEspelho() {
        List<JSONObject> outros = new ArrayList<>();
        for (int i = 0; servidoresLista != null && i < servidoresLista.length(); i++) {
            JSONObject s = servidoresLista.optJSONObject(i);
            if (s != null && !s.optString("id").equals("local") && !s.optBoolean("trancado")) outros.add(s);
        }
        if (outros.isEmpty()) {
            Ui.dialogo(this).setTitle("Adicionar gota de outro aparelho")
                    .setMessage("Nenhum outro aparelho na sua Conta Gota ainda. Entre na mesma conta no outro aparelho (ou adicione um servidor) e tente de novo.")
                    .setPositiveButton("Ok", null).show();
            return;
        }
        CharSequence[] nomes = new CharSequence[outros.size()];
        for (int i = 0; i < nomes.length; i++) {
            JSONObject s = outros.get(i);
            int n = s.optJSONArray("gotas") == null ? 0 : s.optJSONArray("gotas").length();
            nomes[i] = Ui.duasLinhas(this, s.optString("nome", "Aparelho"), s.optInt("v", 1) < 2 ? "versão antiga: atualize a Gota de lá"
                    : (s.optBoolean("online") ? "ligado agora" : "offline") + " · " + n + (n == 1 ? " gota" : " gotas"));
        }
        Ui.dialogo(this).setTitle("De qual aparelho?")
                .setItems(nomes, (d, w) -> {
                    JSONObject s = outros.get(w);
                    if (s.optInt("v", 1) < 2) {
                        Toast.makeText(this, "Esse aparelho tem uma versão antiga da Gota: atualize lá para espelhar as gotas.", Toast.LENGTH_LONG).show();
                        return;
                    }
                    escolherGotaEspelho(s);
                }).setNegativeButton("Cancelar", null).show();
    }

    private void escolherGotaEspelho(JSONObject s) {
        final String sid = s.optString("id"), snome = s.optString("nome", "Aparelho");
        Toast.makeText(this, "Buscando as gotas do " + snome + "…", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            JSONArray gs = s.optJSONArray("gotas");
            String erro = null;
            try {
                JSONObject r = Cerebro.chamar(this, "/servidores/gotas", new JSONObject().put("servidor", sid), 40000, null);
                if (r.optJSONArray("gotas") != null) gs = r.optJSONArray("gotas");
                else if (r.has("erro")) erro = r.optString("erro");
            } catch (Exception e) { erro = e.getMessage(); }
            final JSONArray lista = gs;
            final String er = erro;
            runOnUiThread(() -> {
                if (lista == null || lista.length() == 0) {
                    Ui.dialogo(this).setTitle(snome).setMessage(er != null ? "Não consegui ver as gotas de lá: " + er : "Nenhuma gota nesse aparelho.")
                            .setPositiveButton("Ok", null).show();
                    return;
                }
                java.util.Set<String> ja = new java.util.HashSet<>();
                for (int k = 0; k < s.optJSONArray("gotas").length(); k++) {
                    JSONObject o = s.optJSONArray("gotas").optJSONObject(k);
                    if (o != null && o.optBoolean("espelhada")) ja.add(o.optString("id"));
                }
                CharSequence[] itens = new CharSequence[lista.length()];
                for (int i = 0; i < itens.length; i++) {
                    JSONObject g = lista.optJSONObject(i);
                    String sub = g.optString("papel");
                    if (sub.isEmpty()) sub = g.optString("provedor");
                    itens[i] = Ui.duasLinhas(this, g.optString("nome") + (ja.contains(g.optString("id")) ? "  (já na lista)" : ""), sub);
                }
                Ui.dialogo(this).setTitle("Gotas do " + snome)
                        .setItems(itens, (d, w) -> {
                            JSONObject g = lista.optJSONObject(w);
                            espelhoMudar("/espelhadas/adicionar", sid, g.optString("id"), g.optString("nome") + " do " + snome + " está na sua lista.", true);
                        }).setNegativeButton("Voltar", (d, w) -> adicionarEspelho()).show();
            });
        }, "espelho").start();
    }

    private void espelhoMudar(String rota, String sid, String gid, String ok, boolean abrir) {
        new Thread(() -> {
            String erro = null;
            try {
                JSONObject r = Cerebro.chamar(this, rota, new JSONObject().put("servidor", sid).put("gota", gid), 40000, null);
                if (r.has("erro")) erro = r.optString("erro");
            } catch (Exception e) { erro = e.getMessage(); }
            final String er = erro;
            runOnUiThread(() -> {
                Toast.makeText(this, er != null ? er : ok, Toast.LENGTH_LONG).show();
                if (er == null) {
                    carregarServidoresLista();
                    if (abrir) abrirConversa(sid + "/" + gid);
                }
            });
        }, "espelho").start();
    }

    /** Abre o chat da gota por cima (no dock). */
    private void abrirConversa(String chave) {
        if (!Settings.canDrawOverlays(this)) { Toast.makeText(this, "Permita a sobreposição para abrir o chat.", Toast.LENGTH_LONG).show(); return; }
        Intent i = new Intent(this, FloatService.class).setAction("ABRIR").putExtra("gota", chave).putExtra("exata", true);
        i.putExtra("tela", getDisplay() != null ? getDisplay().getDisplayId() : 0);
        startForegroundService(i);
        Cerebro.prefs(this).edit().putBoolean("ligado", true).apply();
    }

    // ----- seções dos Ajustes (cada uma com página própria) -----

    /** Geral: como a gota te chama, jeito de escrever, resumo da semana e as permissões de fundo. */
    private void secGeral(Blocos bl, boolean arquivos) {
        lista.addView(titulo("Você"));
        lista.addView(texto("Como a gota deve te chamar", 13, false, TEXTO_2));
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
        lista.addView(apelido);
        List<View> l = new ArrayList<>();
        l.add(linhaAcao("Como eu escrevo (a Gota imita nas mensagens)", "contar", false, this::editarEstilo));
        View semanal = chave("Resumo da semana\nToda segunda, às 8h, no chat", true, v -> rede.submit(() -> {
            try { Cerebro.chamar(this, "/config", new JSONObject().put("semanal", v), 15000, null); } catch (Exception ignored) {}
        }));
        bl.semanal = (Switch) ((LinearLayout) semanal).getChildAt(1);
        l.add(semanal);
        por(lista, l);

        lista.addView(titulo("Permissões"));
        l = new ArrayList<>();
        boolean bateria = Linux.livreDaBateria(this);
        l.add(linhaAcao("Funcionar com a tela apagada (sem isso o Android pode pausar a Gota no meio de uma tarefa)", bateria ? "✓ liberado" : "liberar", bateria, () -> Linux.pedirLiberacaoBateria(this)));
        l.add(linhaAcao("Organizar seus arquivos (Documentos, Downloads e fotos, quando você pedir)", arquivos ? "✓ permitido" : "permitir", arquivos, this::pedirArquivos));
        boolean agCt = Aparelho.pode(this, Manifest.permission.READ_CALENDAR) && Aparelho.pode(this, Manifest.permission.WRITE_CALENDAR)
                && Aparelho.pode(this, Manifest.permission.READ_CONTACTS);
        l.add(linhaAcao("Agenda e contatos do celular (a Gota usa a agenda do aparelho, inclusive a do Google, e marca compromissos com o seu toque de confirmação)", agCt ? "✓ permitido" : "permitir", agCt,
                () -> requestPermissions(new String[]{Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR, Manifest.permission.READ_CONTACTS}, 31)));
        por(lista, l);
    }

    /** Aparência: letra grande (modo simples), cores e roupinhas de cada gota, tamanho das gotinhas. */
    private void secAparencia() {
        lista.addView(titulo("Texto e leitura"));
        por(lista, chave("Modo simples\nLetra grande, voz e passo a passo", Cerebro.prefs(this).getBoolean("simples", false), v -> {
            Cerebro.prefs(this).edit().putBoolean("simples", v).apply();
            FloatService.definirFala(this, v);
            rede.submit(() -> { try { Cerebro.chamar(this, "/config", new JSONObject().put("simples", v), 15000, null); } catch (Exception ignored) {} });
            startService(new Intent(this, FloatService.class).setAction("RECARREGAR"));
        }));
        lista.addView(titulo("Gotas"));
        List<View> l = new ArrayList<>();
        l.add(Ui.linha(this, null, "Cores e roupinhas das gotas", "Cada gota tem a sua cor, roupinha e personalidade",
                Ui.icone(this, Icone.SETA, Ui.TEXTO_3, 16), this::escolherGotaParaEditar));
        l.add(Ui.linha(this, null, "Tamanho e lado das gotinhas", "Lado, altura, tamanho e quais gotas aparecem na tela",
                Ui.icone(this, Icone.SETA, Ui.TEXTO_3, 16), () -> startActivity(new Intent(this, DockActivity.class))));
        por(lista, l);
        lista.addView(texto("Da época: gorro em dezembro, chapéu de festa no Ano-Novo, flor em junho.", 12.5f, false, TEXTO_2));
    }

    private void escolherGotaParaEditar() {
        if (gotas.isEmpty()) { Toast.makeText(this, "Nenhuma gota ainda. Crie uma em Conversas › ＋.", Toast.LENGTH_LONG).show(); return; }
        String[] nomes = new String[gotas.size()];
        for (int i = 0; i < nomes.length; i++) nomes[i] = gotas.get(i).nome;
        Ui.dialogo(this).setTitle("Qual gota?").setItems(nomes, (d, w) -> editar(gotas.get(w))).setNegativeButton("Cancelar", null).show();
    }

    /** Notificações: a permissão do Android, os sons e a gota proativa. */
    private void secNotificacoes() {
        boolean notif = checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED;
        List<View> l = new ArrayList<>();
        l.add(linhaAcao("Permitir notificações (respostas, lembretes e avisos quando o chat está fechado)", notif ? "✓ permitido" : "permitir", notif,
                () -> requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 33)));
        l.add(chave("Sons das gotas", Cerebro.prefs(this).getBoolean("sons", true),
                v -> Cerebro.prefs(this).edit().putBoolean("sons", v).apply()));
        l.add(chave("Gota proativa\nAvisa antes dos compromissos e oferece copiar códigos que chegam", Cerebro.prefs(this).getBoolean("proativa", false), v -> {
            Cerebro.prefs(this).edit().putBoolean("proativa", v).apply();
            if (v && !Aparelho.pode(this, Manifest.permission.READ_CALENDAR)) requestPermissions(new String[]{Manifest.permission.READ_CALENDAR}, 32);
            if (v) Toast.makeText(this, "Para os códigos, as Mãos da Gota precisam estar com \"Ler notificações\" ligado.", Toast.LENGTH_LONG).show();
        }));
        lista.addView(new View(this), new LinearLayout.LayoutParams(1, dp(8)));
        por(lista, l);
        lista.addView(texto("Os lembretes e rotinas ficam em Tarefas › Lembretes.", 12.5f, false, TEXTO_2));
    }

    /** Voz e relógio: microfone, Teclado da Gota, relógio e celular bloqueado. */
    private void secVoz() {
        boolean mic = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
        List<View> l = new ArrayList<>();
        l.add(linhaAcao("Microfone (para falar com a Gota)", mic ? "✓ permitido" : "permitir", mic,
                () -> requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 34)));
        boolean tec = tecladoLigado();
        l.add(linhaAcao("Teclado da Gota (ditar e escrever em qualquer app)", tec ? "trocar" : "ligar", false, this::ligarTeclado));
        l.add(chave("Conversar pelo relógio\nGalaxy Watch e outros, pelas notificações", Cerebro.prefs(this).getBoolean("relogio", false), v -> {
            Cerebro.prefs(this).edit().putBoolean("relogio", v).apply();
            Pulso.convite(this, v);
            if (v) new AlertDialog.Builder(this, Ui.DIALOGO).setTitle("Gota no relógio")
                    .setMessage("No relógio, abra as notificações e toque em \"Falar com a Gota\" › Responder. Fale ou escreva: a resposta chega ali mesmo e você pode continuar a conversa.\n\n"
                            + "Se não aparecer no relógio, no app Galaxy Wearable › Configurações do relógio › Notificações:\n"
                            + "1) ligue a Gota nas notificações de apps;\n"
                            + "2) ligue \"mostrar mesmo com o celular em uso\" (senão só chega com a tela do celular apagada).\n\n"
                            + "Dica: depois de mudar, desligue e ligue esta chave de novo.")
                    .setPositiveButton("Entendi", null).show();
        }));
        l.add(linhaAcao("Falar com a Gota com o celular bloqueado", "como", false, this::guiaBloqueado));
        lista.addView(new View(this), new LinearLayout.LayoutParams(1, dp(8)));
        por(lista, l);
        lista.addView(texto("Segure a gota para ditar em qualquer app.", 12.5f, false, TEXTO_2));
    }

    /** Dock e gotinha: mostrar/esconder as gotinhas, trazer para esta tela e os ajustes do dock. */
    private void secDock() {
        List<View> l = new ArrayList<>();
        l.add(chave("Mostrar as gotinhas na tela\nNa lateral, por cima de qualquer app (somem enquanto o app da Gota está aberto)", FloatService.rodando, v -> {
            if (v) {   // sem fechar o app: as gotinhas aparecem quando a pessoa sair (enquanto o app está aberto elas ficam fora da frente)
                Intent i = new Intent(this, FloatService.class).putExtra("tela", getDisplay() != null ? getDisplay().getDisplayId() : 0);
                startForegroundService(i);
                Cerebro.prefs(this).edit().putBoolean("ligado", true).apply();
                Toast.makeText(this, "Pronto: as gotinhas aparecem na lateral quando você sair do app.", Toast.LENGTH_LONG).show();
            } else {
                stopService(new Intent(this, FloatService.class));
                Cerebro.prefs(this).edit().putBoolean("ligado", false).apply();
            }
        }));
        if (FloatService.rodando)   // gotinhas em outra tela (DeX, monitor): traz para esta
            l.add(linhaAcao("Trazer as gotas para esta tela", "trazer", false, this::ligar));
        l.add(Ui.linha(this, null, "Ajustes do dock", "Lado, altura, tamanho, ocultar e quais gotas aparecem",
                Ui.icone(this, Icone.SETA, Ui.TEXTO_3, 16), () -> startActivity(new Intent(this, DockActivity.class))));
        lista.addView(new View(this), new LinearLayout.LayoutParams(1, dp(8)));
        por(lista, l);
        lista.addView(texto("Toque na gota para falar · arraste para o meio para abrir o chat · toque duas vezes para um carinho · "
                + "em qualquer app, Compartilhar › Gota manda arquivos para ela.", 12.5f, false, TEXTO_2));
    }

    /** Uso do celular (Mãos): instalar, ligar/desligar, desligar sozinha e o botão rápido. */
    private void secMaos() {
        lista.addView(texto("Com as Mãos, a Gota usa os apps por você quando você pedir: lê a tela, toca, escreve e rola. "
                + "Ela pede sua permissão antes de enviar, pagar, comprar ou apagar.", 13, false, TEXTO_2), Ui.margem(-1, dp(8)));
        List<View> l = new ArrayList<>();
        boolean maosOk = MaosPonte.instalado(this) && MaosPonte.versaoInstalada(this) >= MaosPonte.VERSAO;
        if (!maosOk) l.add(linhaAcao("Mãos da Gota (usar os apps por você)", maosEstado(), false, this::guiaMaos));
        else {
            l.add(chave("Mãos da Gota\nUsa os apps por você. Desligue antes de abrir apps de banco", maosProntas(), v -> {
                if (v) ligarMaos(); else desligarMaos();
            }));
            l.add(chave("Desligar as Mãos sozinha\nDepois de 5 minutos sem uso",
                    Cerebro.prefs(this).getInt("maos_minutos", 5) > 0, v -> {
                        Cerebro.prefs(this).edit().putInt("maos_minutos", v ? 5 : 0).apply();
                        rede.submit(() -> MaosPonte.configurar(this));
                        if (!v) Toast.makeText(this, "Atenção: com as Mãos ligadas, apps de banco bloqueiam o celular.", Toast.LENGTH_LONG).show();
                    }));
            if (android.os.Build.VERSION.SDK_INT >= 33)
                l.add(linhaAcao("Botão rápido das Mãos (ligar/desligar puxando a barra de cima)", "adicionar", false, () ->
                        getSystemService(android.app.StatusBarManager.class).requestAddTileService(
                                new android.content.ComponentName(this, MaosTile.class), "Mãos da Gota",
                                android.graphics.drawable.Icon.createWithResource(this, R.drawable.ic_maos_tile), getMainExecutor(), r -> {})));
            l.add(linhaAcao("Passo a passo e permissões", "ver", false, this::guiaMaos));
        }
        por(lista, l);
    }

    /** Contas de IA: Conta Gota, logins do Claude e do ChatGPT, provedores (chaves de API) e uso dos planos. */
    private void secContas(Blocos b) {
        android.content.SharedPreferences cg = Sincronia.prefs(this);
        boolean logado = Sincronia.logado(this);
        // o e-mail vai na descrição: à direita, como estado, ele espremia a descrição em 4 linhas no celular
        String estado = !logado ? "entrar" : cg.getBoolean("conflito", false) || !Sincronia.temFrase(this) ? "ver" : "✓ conectada";
        String email = logado ? cg.getString("email", "") : "";
        lista.addView(titulo("Conta Gota"));
        por(lista, Ui.linha(this, Ui.icone(this, Icone.NUVEM, Ui.TEXTO_2, 20), "Conta Gota",
                (email.isEmpty() ? "" : email + "\n") + "Gotas, atalhos, preferências, conversas e memória iguais em todos os seus aparelhos, trancados com uma frase que só você sabe.",
                Ui.estado(this, estado, logado && estado.startsWith("✓")), () -> startActivity(new Intent(this, ContaActivity.class))));

        lista.addView(titulo("Contas"));
        b.ctas = caixa();
        lista.addView(b.ctas);
        lista.addView(botao("+  Conectar conta do Claude", false, () -> conectar("claude")));
        lista.addView(botao("+  Conectar conta do ChatGPT (Codex)", false, () -> conectar("codex")));

        lista.addView(titulo("Provedores"));
        b.provs = caixa();
        lista.addView(b.provs);

        lista.addView(titulo("Uso dos planos"));
        b.usoTxt = texto("Carregando…", 14, false, TEXTO_2);
        b.usoTxt.setBackground(Ui.contorno(this, CARTAO, 10));
        b.usoTxt.setPadding(dp(14), dp(12), dp(14), dp(12));
        lista.addView(b.usoTxt);
        TextView mais = texto("Uso detalhado por dia, provedor e gota em Explorar › Uso ›", 13, false, Ui.ROXO);
        mais.setPadding(dp(4), dp(8), 0, 0);
        mais.setOnClickListener(v -> irPara("explorar", "uso"));
        lista.addView(mais);
    }

    /** Atalhos do chat: os botões no topo da conversa. */
    private void secAtalhos(Blocos b) {
        lista.addView(texto("Botões no topo da conversa. Toque para editar.", 13, false, TEXTO_2), Ui.margem(-1, dp(8)));
        b.pils = caixa();
        lista.addView(b.pils);
        lista.addView(botao("+  Novo atalho", false, () -> editarPilula(-1)));
    }

    private void secBackup() {
        lista.addView(texto("Guarda gotas, atalhos, conversas e memória num arquivo seu (Drive, e-mail, pendrive…). "
                + "Logins e chaves nunca vão junto.", 13, false, TEXTO_2), Ui.margem(-1, dp(8)));
        lista.addView(botao("Fazer backup", true, this::fazerBackup));
        lista.addView(botao("Restaurar um backup", false, this::escolherBackup));
    }

    /** Ajuda e novidades: o que mudou nesta versão, dicas rápidas, suporte e privacidade. */
    private void secAjuda() {
        lista.addView(titulo("Nesta versão"));
        List<View> l = new ArrayList<>();
        l.add(Ui.linha(this, Ui.icone(this, Icone.EXPLORAR, Ui.TEXTO_2, 20), "Navegação nova",
                "Barra de baixo com Conversas, Tarefas, Explorar e Ajustes, como no computador.", null, null));
        l.add(Ui.linha(this, Ui.icone(this, Icone.TAREFAS, Ui.TEXTO_2, 20), "Tarefas",
                "Tópicos, fluxos e lembretes num lugar só. Lembretes e rotinas agora são fluxos simples, com o mesmo horário.", null, null));
        l.add(Ui.linha(this, Ui.icone(this, Icone.COMPUTADOR, Ui.TEXTO_2, 20), "Um seletor de servidor",
                "No topo das telas de cada servidor: \"Este celular ▾\" vale para Tarefas, Uso, Biblioteca, CRM, Habilidades e Cofre.", null, null));
        l.add(Ui.linha(this, Ui.icone(this, Icone.DOCK, Ui.TEXTO_2, 20), "Gotinhas fora da frente",
                "Enquanto o app da Gota está aberto, as gotinhas somem da borda e voltam quando você sai.", null, null));
        por(lista, l);
        lista.addView(titulo("Ajuda rápida"));
        l = new ArrayList<>();
        l.add(Ui.linha(this, null, "Falar", "Toque na gota da lateral (ou segure para ditar em qualquer app).", null, null));
        l.add(Ui.linha(this, null, "Abrir o chat", "Arraste a gota para o meio da tela, ou toque numa conversa aqui.", null, null));
        l.add(Ui.linha(this, null, "Mandar arquivos", "Em qualquer app, Compartilhar › Gota.", null, null));
        l.add(Ui.linha(this, null, "Editar uma gota", "Em Conversas, segure a gota › Editar.", null, null));
        por(lista, l);
        lista.addView(titulo("Suporte"));
        l = new ArrayList<>();
        l.add(Ui.linha(this, null, "Enviar relatório para o suporte", "Escolha por onde mandar (e-mail, WhatsApp…)", Ui.icone(this, Icone.SETA, Ui.TEXTO_3, 16),
                () -> { rede.submit(() -> Relatorio.enviar(this)); Toast.makeText(this, "Preparando o relatório…", Toast.LENGTH_SHORT).show(); }));
        l.add(Ui.linha(this, null, "Como a Gota trata seus dados", null, Ui.icone(this, Icone.SETA, Ui.TEXTO_3, 16), this::mostrarPrivacidade));
        por(lista, l);
        String versao = "";
        try { versao = getPackageManager().getPackageInfo(getPackageName(), 0).versionName; } catch (Exception ignored) {}
        lista.addView(texto("Gota " + versao + " · cérebro " + Atualizador.versaoInstalada(this), 12, false, Ui.TEXTO_3), Ui.margem(-1, dp(14)));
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
                    Cerebro.prefs(this).edit().putString("gotas", a.toString()).apply();   // papel e pasta para a lista
                    if (cartoes != null) desenharLista();
                    if (provs != null) {
                        provs.removeAllViews();
                        List<View> vs = new ArrayList<>();
                        for (int i = 0; i < provedores.length(); i++)
                            // Claude e ChatGPT (Codex) já aparecem em Contas: aqui só as chaves de API
                            if (!provedores.optJSONObject(i).optString("id").matches("auto|claude|codex")) vs.add(linhaProvedor(provedores.optJSONObject(i)));
                        por(provs, vs);
                    }
                    if (ctas != null) {
                        ctas.removeAllViews();
                        View av = avisoLogin(contas);
                        if (av != null) ctas.addView(av);
                        List<View> vs = new ArrayList<>();
                        for (int i = 0; i < contas.length(); i++) {
                            JSONObject ci = contas.optJSONObject(i);
                            // conta que nunca foi conectada não aparece: os botões "Conectar…" logo abaixo já resolvem
                            if (ci.optBoolean("conectada") || !ci.optString("email").isEmpty()) vs.add(linhaConta(ci));
                        }
                        por(ctas, vs);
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
                    runOnUiThread(() -> usoTxt.setText(u.optString("texto").replaceFirst("^(\\S+ )?Uso dos planos\\s*", "")));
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

    /** Linha com chave à direita; "Título\nDescrição" vira título e descrição. */
    private View chave(String rotulo, boolean valor, java.util.function.Consumer<Boolean> mudou) {
        String[] p = rotulo.split("\n", 2);
        return Ui.linha(this, null, p[0], p.length > 1 ? p[1] : null, Ui.chave(this, valor, mudou), null);
    }

    private GradientDrawable chipFundo(boolean sel) {
        GradientDrawable d = Ui.fundo(this, sel ? Ui.ELEVADO : CARTAO, 8);
        d.setStroke(Math.max(1, dp(1)), sel ? Ui.ROXO : Ui.BORDA);
        return d;
    }

    private View linhaPilula(int i) {
        JSONObject o = pilulas.optJSONObject(i);
        String acao = o.optString("acao");
        String sub = acao.equals("uso") ? "Mostra o uso dos planos" : acao.equals("explicar") ? "Print da tela + explicação e alerta de golpe" : acao.equals("print") ? "Tira um print da tela e anexa"
                : acao.equals("reuniao") ? "Grava, transcreve e resume uma reunião" : o.optString("texto");
        LinearLayout l = Ui.linha(this, null, o.optString("rotulo"), curtoUmaLinha(sub), Ui.icone(this, Icone.SETA, Ui.TEXTO_3, 16), () -> editarPilula(i));
        return l;
    }

    private static String curtoUmaLinha(String s) { s = s == null ? "" : s.replace('\n', ' ').trim(); return s.length() > 90 ? s.substring(0, 89) + "…" : s; }

    private void editarPilula(int i) {
        JSONObject o = i >= 0 ? pilulas.optJSONObject(i) : new JSONObject();
        boolean acao = !o.optString("acao").isEmpty();
        LinearLayout f = new LinearLayout(this);
        f.setOrientation(LinearLayout.VERTICAL);
        f.setPadding(dp(20), dp(8), dp(20), 0);
        EditText rot = campo("Nome no botão (ex.: Vendas)", o.optString("rotulo"), false);
        f.addView(rot);
        EditText txt = campo("O que a gota deve fazer quando tocar", o.optString("texto"), true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(10);
        if (!acao) f.addView(txt, lp);
        AlertDialog.Builder b = new AlertDialog.Builder(this, Ui.DIALOGO)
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

    private View linhaProvedor(JSONObject p) {
        boolean pronto = p.optBoolean("pronto");
        boolean chave = p.optBoolean("precisa_chave");
        TextView st = Ui.estado(this, pronto ? "✓ conectado" : chave ? "colar chave" : "conectar", pronto);
        Runnable r = chave ? () -> pedirChave(p) : !pronto ? () -> conectar(p.optString("id")) : null;
        return Ui.linha(this, null, p.optString("nome"), null, st, r);
    }

    private void pedirChave(JSONObject p) {
        EditText e = campo("Cole a chave da API aqui", "", false);
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        FrameLayout f = new FrameLayout(this);
        f.setPadding(dp(20), dp(8), dp(20), 0);
        f.addView(e);
        AlertDialog.Builder b = new AlertDialog.Builder(this, Ui.DIALOGO)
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
                new AlertDialog.Builder(this, Ui.DIALOGO)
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
        l.setMinimumHeight(dp(56));
        l.setPadding(dp(14), dp(8), dp(14), dp(8));
        LinearLayout t = new LinearLayout(this);
        t.setOrientation(LinearLayout.VERTICAL);
        t.addView(texto(nomeConta(c), 14.5f, false, Color.WHITE));
        String plano = c.optString("plano");
        String sub = (plano.isEmpty() ? "" : "plano " + plano) + (c.optBoolean("principal") && c.optBoolean("conectada") ? (plano.isEmpty() ? "" : " · ") + "principal (usada pelas gotas)" : "");
        if (!sub.isEmpty()) t.addView(texto(sub, 12, false, TEXTO_2));
        boolean ok = c.optBoolean("conectada");
        // validade do login: "Login de 1 ano · vence 03/12/2027" ou "Login normal · vence 06/12"
        String val = c.optString("login_texto");
        boolean aviso = c.optBoolean("aviso");
        if (ok && !val.isEmpty()) {
            int dias = c.optInt("dias", 999);
            String falta = !aviso ? "" : dias < 0 ? " · vencido" : dias == 0 ? " · vence hoje" : " · faltam " + Ui.qtd(dias, "dia", "dias");
            t.addView(texto(val + falta, 12, aviso, aviso ? 0xFFFCD34D : TEXTO_2));
        }
        boolean renovar = ok && precisaRenovar(c);
        if (renovar) {
            if ("normal".equals(c.optString("login")) && !aviso)
                t.addView(texto("Dica: renove por 1 ano para não precisar entrar de novo tão cedo.", 12, false, TEXTO_2));
            TextView b = texto("Renovar por 1 ano", 13, true, Ui.ROXO);
            b.setPadding(0, dp(6), 0, dp(2));
            b.setOnClickListener(v -> renovarAno(c));
            t.addView(b);
        }
        l.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
        l.addView(texto(ok ? "✓ conectada" : "desconectada", 13, true, ok ? Ui.VERDE_T : 0xFFFCA5A5));
        if (!c.optBoolean("principal")) l.setOnClickListener(v ->
                new AlertDialog.Builder(this, Ui.DIALOGO)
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
        l.addView(texto("Renovar login", 15, true, 0xFFFCD34D));
        l.addView(texto(sb.toString(), 13, false, Color.WHITE));
        l.addView(texto("Toque em “Renovar por 1 ano” na conta para as gotas não pararem.", 12, false, TEXTO_2));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(6);
        l.setLayoutParams(lp);
        return l;
    }

    private void renovarAno(JSONObject c) {
        new AlertDialog.Builder(this, Ui.DIALOGO)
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
        new AlertDialog.Builder(this, Ui.DIALOGO)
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
        AlertDialog dlg = new AlertDialog.Builder(this, Ui.DIALOGO)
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
        if (painel != null) { painel.parar(); painel = null; }
        lista.removeAllViews();
        modoCasca(true);   // cabeçalho com ‹ e sem a barra de baixo (volta para onde estava)
        cabBox.removeAllViews();
        navBox.removeAllViews();
        navBox.setVisibility(View.GONE);
        cabBox.addView(Ui.cabecalho(this, nova ? "Nova gota" : "Editar " + original.nome, this::montar));
        casca = false;
        ajustarBordas();
        rolagem.scrollTo(0, 0);

        lista.addView(titulo("Nome"));
        EditText nome = campo("Ex.: Finanças, Estudos, Ideias…", g.nome, false);
        lista.addView(nome);

        lista.addView(titulo("Cor"));
        LinearLayout cores = new LinearLayout(this);
        List<View> bolinhas = new ArrayList<>();
        for (String cor : Gota.CORES) {
            // as 8 cores dividem a largura (antes 8 × 48dp passavam da tela do celular e a última era cortada); alvo de 48dp
            FrameLayout cel = new FrameLayout(this);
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
            b.setContentDescription("Cor " + cor);
            cel.addView(b, new FrameLayout.LayoutParams(dp(36), dp(36), Gravity.CENTER));
            cel.setOnClickListener(v -> b.performClick());
            cores.addView(cel, new LinearLayout.LayoutParams(0, dp(48), 1));
            bolinhas.add(b);
        }
        lista.addView(cores);

        lista.addView(titulo("Provedor"));
        Spinner prov = new Spinner(this, Spinner.MODE_DROPDOWN);
        prov.setBackground(Ui.fundoLista(this));
        prov.setPopupBackgroundDrawable(Ui.contorno(this, Ui.ELEVADO, 10));
        prov.setPadding(dp(2), 0, dp(40), 0);
        List<String> ids = new ArrayList<>(), nomes = new ArrayList<>();
        for (int i = 0; i < provedores.length(); i++) {
            JSONObject p = provedores.optJSONObject(i);
            ids.add(p.optString("id"));
            nomes.add(p.optString("nome") + (p.optBoolean("pronto") || p.optString("id").equals("auto") ? ""
                    : p.optBoolean("precisa_chave") ? "  (precisa de chave)" : "  (conecte a conta)"));
        }
        prov.setAdapter(Ui.adaptadorLista(this, nomes));
        prov.setSelection(Math.max(0, ids.indexOf(g.provedor)));
        lista.addView(prov, new LinearLayout.LayoutParams(-1, dp(48)));
        TextView aviso = texto("", 13, false, TEXTO_2);
        lista.addView(aviso);

        TextView tituloConta = titulo("Conta");
        lista.addView(tituloConta);
        Spinner conta = new Spinner(this, Spinner.MODE_DROPDOWN);
        conta.setBackground(Ui.fundoLista(this));
        conta.setPopupBackgroundDrawable(Ui.contorno(this, Ui.ELEVADO, 10));
        conta.setPadding(dp(2), 0, dp(40), 0);
        lista.addView(conta, new LinearLayout.LayoutParams(-1, dp(48)));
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
        modelo.setBackground(Ui.contorno(this, Ui.PAINEL, 10));
        modelo.setDropDownBackgroundDrawable(Ui.contorno(this, Ui.ELEVADO, 10));
        modelo.setMinimumHeight(dp(48));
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
        // em várias linhas (numa fileira só, "Óculos de coração" e as seguintes ficavam cortadas na borda)
        ViewGroup roupas = Ui.quebra(this, 8);
        lista.addView(roupas, new LinearLayout.LayoutParams(-1, -2));
        List<TextView> chips = new ArrayList<>();
        for (int k = 0; k < Gota.ROUPAS.length; k++) {
            String id = Gota.ROUPAS[k];
            TextView t = texto(Gota.nomeRoupa(k), 14, false, Color.WHITE);
            t.setPadding(dp(14), 0, dp(14), 0);
            t.setGravity(Gravity.CENTER_VERTICAL);
            t.setMinimumHeight(dp(40));
            t.setTag(id);
            t.setOnClickListener(v -> {
                g.roupa = id;
                for (TextView x : chips) x.setBackground(chipFundo(id.equals(x.getTag())));
            });
            t.setBackground(chipFundo(id.equals(g.roupa)));
            t.setSingleLine(true);
            roupas.addView(t, new ViewGroup.LayoutParams(-2, -2));
            chips.add(t);
        }
        lista.addView(texto("Da época: gorro em dezembro, chapéu de festa no Ano-Novo, flor em junho.", 12, false, TEXTO_2));

        lista.addView(titulo("Personalidade e foco"));
        EditText persona = campo("Ex.: especialista em finanças pessoais; fala de forma direta e divertida.", g.persona, true);
        lista.addView(persona);

        LinearLayout tela = new LinearLayout(this);
        tela.setGravity(Gravity.CENTER_VERTICAL);
        tela.setPadding(0, dp(16), 0, 0);   // alinhado aos campos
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
                new AlertDialog.Builder(this, Ui.DIALOGO)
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
        return Ui.adaptadorLista(this, itens);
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
        if (editando) { montar(); return; }
        if (!casca) { super.onBackPressed(); return; }   // passos do cadastro
        if (painel != null && painel.voltar()) return;   // tópico aberto → lista de tópicos
        if (!sub.isEmpty() && !tab.equals("tarefas")) { irPara(tab, null); return; }   // página de Explorar/Ajustes → raiz
        if (!tab.equals("conversas")) { irPara("conversas", null); return; }
        super.onBackPressed();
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
        lista.addView(texto("Olá! Eu sou a Gota. Vou ficar na lateral da sua tela para te ajudar em qualquer app.", 17, true, Color.WHITE));
        lista.addView(texto("Como você quer que eu te chame?", 14, false, TEXTO_2));
        EditText nome = campo("Seu nome ou apelido", Cerebro.prefs(this).getString("apelido", ""), false);
        lista.addView(nome);
        TextView priv = texto("Suas conversas vão direto para a IA da sua conta; tudo fica no seu aparelho. Toque para ler como a Gota trata seus dados.", 13, false, Ui.ROXO);
        priv.setOnClickListener(v -> mostrarPrivacidade());
        lista.addView(priv);
        lista.addView(botao("Continuar", true, () -> {
            String n = nome.getText().toString().trim();
            Cerebro.prefs(this).edit().putString("apelido", n).putBoolean("bemvindo", true).apply();
            rede.submit(() -> { try { Cerebro.chamar(this, "/config", new JSONObject().put("nome", n), 15000, null); } catch (Exception ignored) {} });
            montar();
        }));
        lista.addView(botao("Já uso a Gota: entrar na Conta Gota", false, () -> {
            // traz gotas, atalhos, conversas e memória da nuvem; o apelido vem junto
            Cerebro.prefs(this).edit().putBoolean("bemvindo", true).apply();
            startActivity(new Intent(this, ContaActivity.class));
        }));
        TextView arq = texto("Tenho um arquivo de backup (.gota)", 13, false, Ui.ROXO);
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
            irPara("ajustes", "contas");
            Toast.makeText(this, "Cole a chave em Provedores, aqui embaixo", Toast.LENGTH_LONG).show();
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
        new AlertDialog.Builder(this, Ui.DIALOGO).setTitle("Ligar as Mãos")
                .setMessage("Na próxima tela, ligue \"Mãos da Gota\" e toque em Permitir.\n\n"
                        + "Atenção: desligue as Mãos ANTES de abrir qualquer app de banco: o banco bloqueia o celular quando vê a Acessibilidade ligada.\n\n"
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
        String passos = (inst ? "✓" : "1.") + " Instalar as Mãos (um complemento da Gota)\n"
                + (acess ? "✓" : "2.") + " Liberar e ligar na Acessibilidade\n"
                + (avisos ? "✓" : "3.") + " Ler notificações (opcional)";
        String msg = "Com as Mãos, a Gota usa os apps por você quando você pedir: lê a tela, toca, escreve e rola.\n\n"
                + "Ela nunca age sozinha, não lê senhas e mostra um cartão pedindo sua permissão antes de enviar, "
                + "pagar, comprar ou apagar qualquer coisa. Para parar na hora, toque na gota.\n\n"
                + "Atenção: apps de banco bloqueiam o celular quando veem a Acessibilidade ligada. Por isso as Mãos ficam desligadas: "
                + "ligue só quando for usar e desligue antes de abrir o banco (tem o botão \"Desligar agora\" no aviso da barra de cima). "
                + "Elas também se desligam sozinhas depois de 5 minutos sem uso.\n\n" + passos;
        AlertDialog.Builder b = new AlertDialog.Builder(this).setTitle("Mãos da Gota").setMessage(msg)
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
                .setTitle("Teclado da Gota")
                .setMessage("Com ele você dita direto no WhatsApp, e-mail ou qualquer campo, pede para a Gota escrever "
                        + "a mensagem e melhora textos. Para trocar de teclado, toque no ícone de teclado no chat da Gota (ou na notificação dela); "
                        + "para letras, a tecla ABC volta ao seu teclado de sempre.\n\n"
                        + "Na tela que abrir, ligue \"Teclado da Gota\" e volte aqui. O Android mostra um aviso padrão para "
                        + "qualquer teclado novo: a Gota nunca lê campos de senha e só envia o texto para a sua IA quando você toca em Pedir à Gota ou Melhorar texto.")
                .setPositiveButton("Abrir", (d, w) -> startActivity(new Intent(android.provider.Settings.ACTION_INPUT_METHOD_SETTINGS)))
                .setNegativeButton("Agora não", null).show();
    }

    /** Linha de ação: "Título (descrição)" vira título e descrição; o estado fica à direita. */
    private View linhaAcao(String rotulo, String estado, boolean ok, Runnable acao) {
        String tit = rotulo, desc = null;
        int k = rotulo.indexOf(" (");
        if (k > 0 && rotulo.endsWith(")")) { tit = rotulo.substring(0, k); desc = rotulo.substring(k + 2, rotulo.length() - 1); }
        desc = desc == null ? null : desc.substring(0, 1).toUpperCase() + desc.substring(1);
        return Ui.linha(this, null, tit, desc, Ui.estado(this, estado, ok), ok ? null : acao);
    }

    // ---------- estilo, tela bloqueada ----------

    private void editarEstilo() {
        rede.submit(() -> {
            String atual = "";
            try { atual = Cerebro.chamar(this, "/config", new JSONObject(), 15000, null).optString("estilo"); } catch (Exception ignored) {}
            final String a = atual;
            runOnUiThread(() -> {
                EditText e = campo("Ex.: escrevo curto, sem ponto final, uso \"kkk\" e emojis, chamo amigos de \"mano\"", a, true);
                LinearLayout f = new LinearLayout(this);
                f.setPadding(dp(20), dp(8), dp(20), 0);
                f.addView(e, new LinearLayout.LayoutParams(-1, -2));
                new AlertDialog.Builder(this, Ui.DIALOGO).setTitle("Como você escreve?")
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
        AlertDialog.Builder b = new AlertDialog.Builder(this, Ui.DIALOGO).setTitle("Falar com o celular bloqueado")
                .setMessage("Com o celular bloqueado a Gota fica no modo seguro: responde perguntas e ajuda com alarme, timer e lembrete, mas não lê mensagens, agenda nem usa as Mãos.\n\n"
                        + "1. Botão rápido: puxe a barra de cima e adicione \"Falar com a Gota\" (toque em Adicionar abaixo).\n\n"
                        + "2. Botão lateral (Samsung): Configurações › Recursos avançados › Botão lateral › Pressionar duas vezes › Abrir app › \"Falar com a Gota\".\n\n"
                        + "3. Ícone: \"Falar com a Gota\" também aparece na sua lista de apps.")
                .setPositiveButton("Fechar", null);
        if (android.os.Build.VERSION.SDK_INT >= 33)
            b.setNeutralButton("Adicionar", (d, w) -> getSystemService(android.app.StatusBarManager.class).requestAddTileService(
                    new android.content.ComponentName(this, GotaTile.class), "Falar com a Gota",
                    android.graphics.drawable.Icon.createWithResource(this, R.drawable.ic_gota_tile), getMainExecutor(), r -> {}));
        b.show();
    }

    private void mostrarPrivacidade() {
        new AlertDialog.Builder(this, Ui.DIALOGO)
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
        new AlertDialog.Builder(this, Ui.DIALOGO)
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
            new AlertDialog.Builder(this, Ui.DIALOGO)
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

package app.gota;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * E-mail, de dois jeitos:
 *  1) App de e-mail do celular (recomendado, sem senha): as Mãos da Gota leem as notificações dos apps de e-mail e o
 *     cérebro guarda um histórico local; responder abre o app de e-mail da pessoa já preenchido (ela toca em Enviar).
 *  2) Acesso completo (opcional): contas de qualquer provedor por IMAP/SMTP com SENHA DE APP. O cérebro testa o login
 *     antes de salvar e guarda a senha só no aparelho (arquivo 600, nunca no backup).
 * As gotas leem quando a pessoa pede; enviar, mover e apagar só acontecem quando ela toca no botão de confirmação.
 */
public class EmailActivity extends Activity {
    private static final int FUNDO = 0xFF171719, CARTAO = 0xFF212124, TEXTO_2 = 0xFF8E8E95, VERDE = 0xFF86EFAC, VERMELHO = 0xFFFCA5A5, ROXO = 0xFFA78BFA;
    private LinearLayout lista, contasBox, formBox, appBox;
    private TextView aviso;
    private JSONArray provedores = new JSONArray();
    private String provedor = null;
    private JSONObject recebidos = new JSONObject();   // {total, primeiro, ultimo, apps} do histórico das notificações
    private final Handler h = new Handler(Looper.getMainLooper());
    private final ExecutorService rede = Executors.newSingleThreadExecutor();

    private int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }
    private AlertDialog.Builder dialogo() { return new AlertDialog.Builder(this, Ui.DIALOGO); }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(FUNDO);
        lista = new LinearLayout(this);
        lista.setOrientation(LinearLayout.VERTICAL);
        lista.setPadding(dp(16), dp(4), dp(16), dp(40));
        FrameLayout centro = new FrameLayout(this);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(Math.min(dp(560), getResources().getDisplayMetrics().widthPixels), -2);
        lp.gravity = Gravity.CENTER_HORIZONTAL;
        centro.addView(lista, lp);
        sv.addView(centro);
        sv.setOnApplyWindowInsetsListener((v, ins) -> {   // borda a borda: nada atrás das barras nem do teclado
            android.graphics.Insets bs = ins.getInsets(android.view.WindowInsets.Type.systemBars() | android.view.WindowInsets.Type.ime());
            v.setPadding(bs.left, bs.top, bs.right, bs.bottom);
            return android.view.WindowInsets.CONSUMED;
        });
        setContentView(sv);
        montar();
        carregar();
    }

    @Override
    protected void onResume() {
        super.onResume();
        SharedPreferences p = Cerebro.prefs(this);
        if (p.getBoolean("email_maos_instalar", false) && getPackageManager().canRequestPackageInstalls()) {
            p.edit().remove("email_maos_instalar").apply();   // voltou da permissão de instalar: segue a instalação
            instalarMaos();
        }
        atualizarApp();   // voltando das configurações do Android: a permissão pode ter mudado
    }

    @Override
    protected void onPause() { super.onPause(); h.removeCallbacksAndMessages(null); }

    // ---------- peças ----------

    private TextView texto(String s, float tam, boolean negrito, int cor) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(tam);
        t.setTextColor(cor);
        if (negrito) t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        t.setPadding(0, dp(3), 0, dp(3));
        return t;
    }

    private TextView titulo(String s) {
        TextView t = texto(s, 13, true, TEXTO_2);
        t.setPadding(0, dp(22), 0, dp(6));   // na margem de 16dp, como os outros cabeçalhos de grupo
        return t;
    }

    /** Padrão do PC: raio de 8 a 10dp e contorno fino nos painéis. */
    private GradientDrawable fundo(int cor, float raio) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(cor);
        g.setCornerRadius(dp(Math.min(raio, 10)));
        if (cor == CARTAO || cor == 0xFF29292D) g.setStroke(Math.max(1, dp(1)), Ui.BORDA);
        return g;
    }

    private Button botao(String s, boolean principal, Runnable acao) {
        Button bt = new Button(this);
        bt.setText(s);
        bt.setAllCaps(false);
        bt.setTextSize(15);
        bt.setTextColor(principal ? Ui.ESCURO : Ui.TEXTO);   // padrão do PC: principal claro, secundário com contorno
        bt.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL));
        GradientDrawable g = Ui.fundo(bt.getContext(), principal ? Ui.CLARO : 0x00000000, 8);
        if (!principal) g.setStroke(Math.max(1, dp(1)), 0x29FFFFFF);
        bt.setBackground(g);
        bt.setStateListAnimator(null);
        bt.setOnClickListener(v -> acao.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, dp(48));
        lp.topMargin = dp(12);
        bt.setLayoutParams(lp);
        return bt;
    }

    private TextView acao(String s, int cor, Runnable r) {
        TextView t = texto(s, 14, true, cor);
        t.setBackground(fundo(0xFF29292D, 20));
        t.setPadding(dp(14), 0, dp(14), 0);
        t.setGravity(android.view.Gravity.CENTER);
        t.setMinimumHeight(dp(40));   // alvo de toque (com 13sp e 6dp de folga ficava com ~30dp)
        t.setOnClickListener(v -> r.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.rightMargin = dp(6);
        lp.topMargin = dp(8);
        t.setLayoutParams(lp);
        return t;
    }

    private LinearLayout cartao() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setBackground(fundo(CARTAO, 14));
        l.setPadding(dp(14), dp(10), dp(14), dp(12));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(8);
        l.setLayoutParams(lp);
        return l;
    }

    private EditText campo(String dica, int tipo) {
        EditText e = new EditText(this);
        e.setHint(dica);
        e.setTextColor(Color.WHITE);
        e.setHintTextColor(TEXTO_2);
        e.setSingleLine(true);
        e.setInputType(tipo);
        e.setBackground(fundo(0xFF29292D, 14));
        e.setPadding(dp(14), dp(10), dp(14), dp(10));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(8);
        e.setLayoutParams(lp);
        return e;
    }

    private RadioGroup escolha(String[] rotulos, int marcado) {
        RadioGroup g = new RadioGroup(this);
        for (int i = 0; i < rotulos.length; i++) {
            RadioButton r = new RadioButton(this);
            r.setId(View.generateViewId());
            r.setText(rotulos[i]);
            r.setTextColor(Color.WHITE);
            r.setTextSize(14);
            g.addView(r);
            if (i == marcado) r.setChecked(true);
        }
        return g;
    }

    private int marcado(RadioGroup g) {
        for (int i = 0; i < g.getChildCount(); i++) if (((RadioButton) g.getChildAt(i)).isChecked()) return i;
        return 0;
    }

    private void mostrarAviso(String s, boolean ruim) {
        runOnUiThread(() -> {
            aviso.setText(s);
            aviso.setTextColor(ruim ? VERMELHO : VERDE);
            aviso.setVisibility(s == null || s.isEmpty() ? View.GONE : View.VISIBLE);
        });
    }

    private JSONObject chamar(String rota, JSONObject corpo, int timeout) throws Exception {
        return Cerebro.chamar(this, rota, corpo, timeout, null);
    }

    private void abrir(String url) {
        try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url))); }
        catch (Exception e) { mostrarAviso("Não achei um navegador para abrir o link.", true); }
    }

    // ---------- tela ----------

    private void montar() {
        lista.removeAllViews();
        lista.addView(Ui.cabecalho(this, "E-mail", this::onBackPressed), Ui.sangrar(this));   // mesmo cabeçalho das outras telas
        lista.addView(texto("A Gota usa o app de e-mail do seu celular: acompanha os e-mails que chegam e, para responder, abre o seu app já preenchido. Você só confere e toca em Enviar.", 13, false, TEXTO_2));

        aviso = texto("", 14, false, VERDE);
        aviso.setVisibility(View.GONE);
        aviso.setBackground(fundo(CARTAO, 12));
        aviso.setPadding(dp(14), dp(10), dp(14), dp(10));
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(-1, -2);
        alp.topMargin = dp(12);
        lista.addView(aviso, alp);

        lista.addView(titulo("Usar o app de e-mail do celular (recomendado)"));
        appBox = cartao();
        appBox.addView(texto("Carregando…", 14, false, TEXTO_2));
        lista.addView(appBox);

        lista.addView(titulo("Acesso completo (opcional): senha de app"));
        lista.addView(texto("Para a Gota ler a caixa inteira (e-mails antigos, o texto completo, pastas) e, se você quiser, enviar por ela. "
                + "Funciona com Gmail, Yahoo, iCloud e outros; no Outlook/Hotmail a Microsoft pode exigir login moderno e recusar a senha de app.", 13, false, TEXTO_2));
        lista.addView(titulo("Suas contas"));
        contasBox = new LinearLayout(this);
        contasBox.setOrientation(LinearLayout.VERTICAL);
        contasBox.addView(texto("Carregando…", 14, false, TEXTO_2));
        lista.addView(contasBox);

        lista.addView(titulo("Adicionar conta"));
        formBox = new LinearLayout(this);
        formBox.setOrientation(LinearLayout.VERTICAL);
        lista.addView(formBox);

        lista.addView(texto("\nTudo fica só neste aparelho e nunca vai no backup: o histórico dos e-mails que chegaram (até 500, por 30 dias) e a senha de app, num arquivo protegido. "
                + "A senha de app não abre a sua conta pelo site: serve só para ler e enviar e-mail, e você pode apagá-la quando quiser no site do seu e-mail.", 13, false, TEXTO_2));
    }

    private void carregar() {
        rede.submit(() -> {
            EmailApp.enviar(this, true);   // e-mails que esperavam o cérebro ligar
            try {
                JSONObject r = chamar("/email", new JSONObject(), 20000);
                if (r.has("erro")) { mostrarAviso(r.optString("erro"), true); return; }
                JSONArray cs = r.optJSONArray("contas");
                if (r.optJSONObject("recebidos") != null) recebidos = r.optJSONObject("recebidos");
                provedores = r.optJSONArray("provedores") == null ? new JSONArray() : r.optJSONArray("provedores");
                runOnUiThread(() -> { mostrarContas(cs == null ? new JSONArray() : cs); mostrarFormulario(); });
                atualizarApp();
            } catch (Exception e) {
                mostrarAviso("Não consegui falar com a Gota: " + e.getMessage(), true);
            }
        });
    }

    private void mostrarContas(JSONArray cs) {
        contasBox.removeAllViews();
        if (cs.length() == 0) {
            contasBox.addView(texto("Nenhuma conta ainda. Adicione abaixo.", 14, false, TEXTO_2));
            return;
        }
        for (int i = 0; i < cs.length(); i++) {
            JSONObject c = cs.optJSONObject(i);
            String id = c.optString("id");
            boolean agir = c.optString("modo").equals("agir");
            LinearLayout k = cartao();
            k.addView(texto(c.optString("email"), 16, true, Color.WHITE));
            k.addView(texto(c.optString("provedor_nome") + " · " + (agir ? "lê e prepara envios (você confirma cada um)" : "só leitura"), 13, false, agir ? ROXO : TEXTO_2));
            android.view.ViewGroup linha = Ui.quebra(this, 8);   // as três ações passavam da largura do celular: descem quando não cabem
            linha.setPadding(0, dp(4), 0, 0);
            linha.addView(acao(agir ? "Mudar para só ler" : "Permitir preparar envios", Color.WHITE, () -> mudarModo(id, agir ? "ler" : "agir")));
            linha.addView(acao("Testar", Color.WHITE, () -> testar(id)));
            linha.addView(acao("Remover", VERMELHO, () -> dialogo().setTitle("Remover " + c.optString("email") + "?")
                    .setMessage("A Gota esquece a senha de app deste e-mail. Para cortar o acesso de vez, apague também a senha de app no site do seu e-mail.")
                    .setPositiveButton("Remover", (d, w) -> remover(id)).setNegativeButton("Cancelar", null).show()));
            k.addView(linha);
            contasBox.addView(k);
        }
    }

    private void mostrarFormulario() {
        formBox.removeAllViews();
        formBox.addView(texto("1. Qual é o seu e-mail?", 15, true, Color.WHITE));
        LinearLayout grade = new LinearLayout(this);
        grade.setOrientation(LinearLayout.VERTICAL);
        LinearLayout linha = null;
        for (int i = 0; i < provedores.length(); i++) {
            JSONObject p = provedores.optJSONObject(i);
            if (i % 2 == 0) { linha = new LinearLayout(this); grade.addView(linha); }
            String pid = p.optString("id");
            boolean sel = pid.equals(provedor);
            TextView b = texto(p.optString("nome"), 14, true, Color.WHITE);
            b.setGravity(Gravity.CENTER);
            if (sel) {
                GradientDrawable g = Ui.fundo(this, Ui.ELEVADO, 8);
                g.setStroke(Math.max(1, dp(1)), Ui.ROXO);
                b.setBackground(g);
            } else b.setBackground(Ui.contorno(this, CARTAO, 8));
            b.setPadding(dp(8), dp(12), dp(8), dp(12));
            b.setOnClickListener(v -> { provedor = pid; mostrarFormulario(); });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
            lp.setMargins(i % 2 == 0 ? 0 : dp(5), dp(7), i % 2 == 0 ? dp(5) : 0, 0);
            linha.addView(b, lp);
        }
        if (provedores.length() % 2 == 1 && linha != null) linha.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
        formBox.addView(grade);
        if (provedor == null) return;
        JSONObject p = null;
        for (int i = 0; i < provedores.length(); i++) if (provedores.optJSONObject(i).optString("id").equals(provedor)) p = provedores.optJSONObject(i);
        if (p == null) return;
        boolean outro = provedor.equals("outro");

        formBox.addView(titulo("2. Crie a senha de app"));
        LinearLayout passos = cartao();
        JSONArray ps = p.optJSONArray("passos");
        for (int i = 0; ps != null && i < ps.length(); i++) passos.addView(texto((i + 1) + ". " + ps.optString(i), 14, false, Color.WHITE));
        JSONArray ls = p.optJSONArray("links");
        for (int i = 0; ls != null && i < ls.length(); i++) {
            JSONArray l = ls.optJSONArray(i);
            passos.addView(acao(l.optString(0), ROXO, () -> abrir(l.optString(1))));
        }
        formBox.addView(passos);

        formBox.addView(titulo("3. Cole aqui e teste"));
        EditText email = campo("seu e-mail completo", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
        EditText senha = campo(outro ? "senha (de app, se o provedor tiver)" : "senha de app", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        formBox.addView(email);
        formBox.addView(senha);
        EditText[] srv = new EditText[5];
        RadioGroup[] seg = new RadioGroup[2];
        if (outro) {
            formBox.addView(texto("Servidores (pegue na ajuda do seu provedor):", 13, false, TEXTO_2));
            srv[0] = campo("IMAP: endereço (ex.: imap.seuprovedor.com)", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
            srv[1] = campo("IMAP: porta (ex.: 993)", InputType.TYPE_CLASS_NUMBER);
            srv[1].setText("993");
            formBox.addView(srv[0]); formBox.addView(srv[1]);
            seg[0] = escolha(new String[]{"IMAP com SSL/TLS", "IMAP com STARTTLS"}, 0);
            formBox.addView(seg[0]);
            srv[2] = campo("SMTP: endereço (ex.: smtp.seuprovedor.com)", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
            srv[3] = campo("SMTP: porta (465 para SSL, 587 para STARTTLS)", InputType.TYPE_CLASS_NUMBER);
            srv[3].setText("465");
            formBox.addView(srv[2]); formBox.addView(srv[3]);
            seg[1] = escolha(new String[]{"SMTP com SSL/TLS", "SMTP com STARTTLS"}, 0);
            formBox.addView(seg[1]);
            srv[4] = campo("usuário (deixe vazio se for o próprio e-mail)", InputType.TYPE_CLASS_TEXT);
            formBox.addView(srv[4]);
        }
        formBox.addView(texto("O que as gotas podem fazer com este e-mail?", 13, false, TEXTO_2));
        RadioGroup modo = escolha(new String[]{"Só ler e resumir", "Ler e preparar respostas e envios (você confirma cada um com um toque)"}, 0);
        formBox.addView(modo);
        Button salvar = botao("Testar e salvar", true, () -> {});
        salvar.setOnClickListener(v -> {
            try {
                JSONObject d = new JSONObject().put("provedor", provedor).put("email", email.getText().toString().trim())
                        .put("senha", senha.getText().toString()).put("modo", marcado(modo) == 1 ? "agir" : "ler");
                if (outro) {
                    d.put("imap_host", srv[0].getText().toString().trim()).put("imap_porta", srv[1].getText().toString().trim())
                     .put("imap_seg", marcado(seg[0]) == 1 ? "starttls" : "ssl")
                     .put("smtp_host", srv[2].getText().toString().trim()).put("smtp_porta", srv[3].getText().toString().trim())
                     .put("smtp_seg", marcado(seg[1]) == 1 ? "starttls" : "ssl").put("usuario", srv[4].getText().toString().trim());
                }
                salvar.setEnabled(false);
                salvar.setText("Testando a conexão…");
                mostrarAviso("", false);
                rede.submit(() -> {
                    String erro = null, aviso2 = "";
                    try {
                        JSONObject r = chamar("/email/adicionar", d, 120000);
                        if (r.has("erro")) erro = r.optString("erro");
                        else aviso2 = r.optString("aviso");
                    } catch (Exception e) { erro = "Não consegui falar com a Gota: " + e.getMessage(); }
                    final String er = erro, av = aviso2;
                    runOnUiThread(() -> {
                        salvar.setEnabled(true);
                        salvar.setText("Testar e salvar");
                        if (er != null) { mostrarAviso(er, true); return; }
                        provedor = null;
                        mostrarAviso(av.isEmpty() ? "✓ Conectado! Peça à Gota: \"resume meus e-mails de hoje\"." : "✓ Conectado. " + av, !av.isEmpty());
                        carregar();
                    });
                });
            } catch (Exception e) { mostrarAviso(e.getMessage(), true); }
        });
        formBox.addView(salvar);
    }

    // ---------- app de e-mail do celular (notificações pelas Mãos da Gota) ----------

    /** Confere as Mãos e os apps de e-mail fora da thread principal e redesenha o cartão. */
    private void atualizarApp() {
        rede.submit(() -> {
            long ver = MaosPonte.versaoInstalada(this);
            Bundle st = ver > 0 ? MaosPonte.status(this) : null;
            if (ver >= MaosPonte.VERSAO) MaosPonte.configurar(this);   // passa às Mãos a lista de apps de e-mail
            java.util.Map<String, String> apps = EmailApp.instalados(this);
            String padrao = EmailApp.padrao(this);
            runOnUiThread(() -> mostrarApp(ver, st != null && st.getBoolean("notificacoes"), apps, padrao));
        });
    }

    private void mostrarApp(long ver, boolean notif, java.util.Map<String, String> apps, String padrao) {
        appBox.removeAllViews();
        boolean pronto = ver >= MaosPonte.VERSAO;
        if (!pronto) {
            appBox.addView(texto("Para ver os e-mails que chegam, a Gota usa as Mãos da Gota (o complemento dela) só para ler as notificações. "
                    + "A acessibilidade das Mãos pode continuar desligada: o e-mail não precisa dela.", 14, false, Color.WHITE));
            appBox.addView(botao(ver > 0 ? "Atualizar as Mãos da Gota" : "Instalar as Mãos da Gota", true, this::instalarMaos));
        } else if (!notif) {
            appBox.addView(texto("✗ A leitura de notificações está desligada", 15, true, VERMELHO));
            appBox.addView(texto("Na tela que abrir, ligue \"Mãos da Gota\" e toque em Permitir.", 13, false, TEXTO_2));
            appBox.addView(botao("Permitir leitura de notificações", true, () -> MaosPonte.abrirTelaNotificacoes(this)));
        } else {
            appBox.addView(texto("✓ Leitura de notificações ligada", 15, true, VERDE));
        }

        StringBuilder nomes = new StringBuilder();
        for (java.util.Map.Entry<String, String> e : apps.entrySet()) {
            if (e.getValue() == null || e.getValue().trim().isEmpty()) continue;   // app sem nome aparecia como ", ,"
            if (nomes.length() > 0) nomes.append(", ");
            nomes.append(e.getValue()).append(e.getKey().equals(padrao) ? " (padrão)" : "");
        }
        appBox.addView(texto(apps.isEmpty() ? "Nenhum app de e-mail encontrado neste celular. Instale o Gmail, o Outlook ou outro da sua preferência."
                : "Apps de e-mail neste celular: " + nomes, 14, false, apps.isEmpty() ? VERMELHO : Color.WHITE));
        appBox.addView(texto("Deixe as notificações do seu app de e-mail ligadas: é por elas que a Gota fica sabendo dos e-mails.", 13, false, TEXTO_2));

        Switch guardar = new Switch(this);
        guardar.setText("Guardar os e-mails que chegam");
        guardar.setTextColor(Color.WHITE);
        guardar.setTextSize(15);
        guardar.setChecked(EmailApp.ligado(this));
        guardar.setPadding(0, dp(10), 0, dp(4));
        guardar.setOnCheckedChangeListener((v, on) -> {
            Cerebro.prefs(this).edit().putBoolean("email_app", on).apply();
            if (!on) EmailApp.apagarFila(this);
            rede.submit(() -> MaosPonte.configurar(this));
        });
        appBox.addView(guardar);

        int total = recebidos.optInt("total");
        if (total > 0) {
            JSONArray de = recebidos.optJSONArray("apps");
            StringBuilder ds = new StringBuilder();
            for (int i = 0; de != null && i < de.length(); i++) ds.append(i == 0 ? "" : ", ").append(de.optString(i));
            String desde = new java.text.SimpleDateFormat("dd/MM", java.util.Locale.ROOT).format(new java.util.Date((long) (recebidos.optDouble("primeiro") * 1000)));
            appBox.addView(texto(String.valueOf(total) + (total == 1 ? " e-mail guardado" : " e-mails guardados") + " desde " + desde
                    + (ds.length() > 0 ? " · " + ds : ""), 14, false, Color.WHITE));
            appBox.addView(acao("Apagar histórico", VERMELHO, () -> dialogo().setTitle("Apagar os e-mails guardados?")
                    .setMessage("A Gota esquece os e-mails que chegaram pelas notificações. Nada muda no seu app de e-mail.")
                    .setPositiveButton("Apagar", (d, w) -> apagarHistorico()).setNegativeButton("Cancelar", null).show()));
        } else {
            appBox.addView(texto("Nenhum e-mail guardado ainda. Os que chegarem a partir de agora aparecem para a Gota.", 14, false, TEXTO_2));
        }
        appBox.addView(texto("\nAssim a Gota vê só o que aparece na notificação (quem mandou, o assunto e o começo do texto) e só do que chegar "
                + "depois de ligado: e-mails antigos e o texto completo continuam só no seu app. Para responder, ela prepara o texto e o botão "
                + "\"Abrir no app de e-mail\" abre o seu app já preenchido; quem toca em Enviar é você.", 13, false, TEXTO_2));
    }

    private void instalarMaos() {
        if (!getPackageManager().canRequestPackageInstalls()) {
            Cerebro.prefs(this).edit().putBoolean("email_maos_instalar", true).apply();
            Toast.makeText(this, "Ligue a chave da Gota (\"Autorizar permissão\" ou \"Permitir desta fonte\") e volte aqui", Toast.LENGTH_LONG).show();
            startActivity(new Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + getPackageName())));
            return;
        }
        Cerebro.prefs(this).edit().putBoolean("maos_volta_email", true).apply();   // instalou: volta para esta tela
        mostrarAviso("Instalando as Mãos da Gota… confirme na tela do Android.", false);
        rede.submit(() -> {
            try { Complemento.instalarEmbutido(this); }
            catch (Exception e) { mostrarAviso("Não consegui instalar: " + e.getMessage(), true); }
        });
    }

    private void apagarHistorico() {
        EmailApp.apagarFila(this);
        rede.submit(() -> {
            try {
                JSONObject r = chamar("/email/recebidos/apagar", new JSONObject(), 20000);
                if (r.has("erro")) mostrarAviso(r.optString("erro"), true);
                else mostrarAviso("✓ Histórico apagado.", false);
            } catch (Exception e) { mostrarAviso(e.getMessage(), true); }
            carregar();
        });
    }

    private void mudarModo(String id, String modo) {
        rede.submit(() -> {
            try {
                JSONObject r = chamar("/email/modo", new JSONObject().put("id", id).put("modo", modo), 20000);
                if (r.has("erro")) mostrarAviso(r.optString("erro"), true);
                else mostrarAviso(modo.equals("agir") ? "✓ As gotas podem preparar envios desta conta. Nada sai sem o seu toque em \"Enviar e-mail\"." : "✓ Agora as gotas só leem esta conta.", false);
            } catch (Exception e) { mostrarAviso(e.getMessage(), true); }
            carregar();
        });
    }

    private void testar(String id) {
        mostrarAviso("Testando…", false);
        rede.submit(() -> {
            try {
                JSONObject r = chamar("/email/testar", new JSONObject().put("id", id), 120000);
                if (r.has("erro")) mostrarAviso(r.optString("erro"), true);
                else mostrarAviso("✓ " + r.optString("ok"), false);
            } catch (Exception e) { mostrarAviso(e.getMessage(), true); }
        });
    }

    private void remover(String id) {
        rede.submit(() -> {
            try { chamar("/email/remover", new JSONObject().put("id", id), 20000); mostrarAviso("Conta removida.", false); }
            catch (Exception e) { mostrarAviso(e.getMessage(), true); }
            carregar();
        });
    }
}

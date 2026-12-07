package app.gota;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Conta Gota: entrar/criar conta e sincronizar gotas, atalhos, preferências, conversas e memória entre aparelhos.
 * A senha da conta vai para o servidor; a frase de segurança fica só no aparelho e tranca o pacote (ver Sincronia).
 */
public class ContaActivity extends Activity {
    private static final int FUNDO = 0xFF171719, CARTAO = 0xFF212124, TEXTO_2 = 0xFF8E8E95, VERDE = 0xFF86EFAC, VERMELHO = 0xFFFCA5A5,
            AMARELO = 0xFFFDE68A, ROXO = 0xFFA78BFA;
    private static final String SINCRONIZA = "Sincroniza: gotas, atalhos, preferências, conversas e memória.";
    private static final String NAO_SINCRONIZA = "Não sincroniza: logins do Claude/ChatGPT, integrações e e-mail: entre de novo em cada aparelho.";
    private static final String DUAS_SENHAS = "São duas senhas: a senha da conta serve para entrar; a frase de segurança tranca os seus dados "
            + "antes de saírem do aparelho, e nem a Gota consegue ler sem ela.";

    private LinearLayout lista, corpo;
    private TextView aviso;
    private boolean criando = false, ocupado = false;
    private JSONObject eu;   // última resposta de /v1/eu
    private JSONObject redeInfo;   // última resposta de /rede do cérebro (gotas dos aparelhos da conta)
    private LinearLayout secaoRede;
    private boolean carregandoRede = false;
    private final ExecutorService rede = Executors.newSingleThreadExecutor();

    private int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }
    private AlertDialog.Builder dialogo() { return new AlertDialog.Builder(this, Ui.DIALOGO); }
    private SharedPreferences pc() { return Sincronia.prefs(this); }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(FUNDO);
        lista = new LinearLayout(this);
        lista.setOrientation(LinearLayout.VERTICAL);
        lista.setPadding(dp(16), dp(28), dp(16), dp(40));   // 16dp: a mesma margem das outras telas
        FrameLayout centro = new FrameLayout(this);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(Math.min(dp(560), getResources().getDisplayMetrics().widthPixels), -2);
        lp.gravity = Gravity.CENTER_HORIZONTAL;
        centro.addView(lista, lp);
        sv.addView(centro);
        sv.setOnApplyWindowInsetsListener((v, ins) -> {
            android.graphics.Insets bs = ins.getInsets(android.view.WindowInsets.Type.systemBars() | android.view.WindowInsets.Type.ime());
            v.setPadding(bs.left, bs.top, bs.right, bs.bottom);
            return android.view.WindowInsets.CONSUMED;
        });
        setContentView(sv);
        montarTopo();
        montar();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (Sincronia.logado(this)) carregar();
        if (Sincronia.logado(this) && Sincronia.temFrase(this)) carregarRede();
    }

    @Override
    protected void onDestroy() { super.onDestroy(); rede.shutdown(); }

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
        t.setPadding(0, dp(22), 0, dp(6));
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

    private EditText campo(String dica, boolean senha) {
        EditText e = new EditText(this);
        e.setHint(dica);
        e.setTextColor(Color.WHITE);
        e.setHintTextColor(TEXTO_2);
        e.setSingleLine(true);
        e.setInputType(senha ? InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD
                : InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
        e.setBackground(fundo(0xFF29292D, 14));
        e.setPadding(dp(14), dp(10), dp(14), dp(10));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(8);
        e.setLayoutParams(lp);
        return e;
    }

    /** Vários campos dentro de um diálogo. */
    private LinearLayout caixaDialogo(View... vs) {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(dp(20), dp(8), dp(20), 0);
        for (View v : vs) l.addView(v);
        return l;
    }

    private void mostrarAviso(String s, boolean ruim) {
        runOnUiThread(() -> {
            aviso.setText(s);
            aviso.setTextColor(ruim ? VERMELHO : VERDE);
            aviso.setVisibility(s == null || s.isEmpty() ? View.GONE : View.VISIBLE);
        });
    }

    private static String quando(double segundos) {
        return new java.text.SimpleDateFormat("dd/MM 'às' HH:mm", new java.util.Locale("pt", "BR")).format(new java.util.Date((long) (segundos * 1000)));
    }

    private String msg(Exception e) { return e.getMessage() != null ? e.getMessage() : "Algo deu errado. Tente de novo."; }

    /** Roda fora da thread principal; erros viram aviso; sessão expirada volta para a tela de entrar. */
    private interface Trabalho { void rodar() throws Exception; }

    private void emSegundoPlano(String esperando, Trabalho t) {
        if (ocupado) return;
        ocupado = true;
        if (esperando != null) mostrarAviso(esperando, false);
        rede.submit(() -> {
            try { t.rodar(); }
            catch (Sincronia.SessaoExpirou e) {
                runOnUiThread(() -> { eu = null; montar(); mostrarAviso(e.getMessage(), true); });
            } catch (Exception e) { mostrarAviso(msg(e), true); }
            finally { ocupado = false; }
        });
    }

    // ---------- tela ----------

    private void montarTopo() {
        LinearLayout topo = new LinearLayout(this);
        topo.setGravity(Gravity.CENTER_VERTICAL);
        topo.addView(new GotaView(this, true), new LinearLayout.LayoutParams(dp(56), dp(56)));
        LinearLayout t = new LinearLayout(this);
        t.setOrientation(LinearLayout.VERTICAL);
        t.setPadding(dp(12), 0, 0, 0);
        t.addView(texto("Conta Gota", 24, true, Color.WHITE));
        t.addView(texto("Suas gotas e conversas iguais em todos os seus aparelhos.", 14, false, TEXTO_2));
        topo.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
        lista.addView(topo);

        aviso = texto("", 14, false, VERDE);
        aviso.setVisibility(View.GONE);
        aviso.setBackground(fundo(CARTAO, 12));
        aviso.setPadding(dp(14), dp(10), dp(14), dp(10));
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(-1, -2);
        alp.topMargin = dp(12);
        lista.addView(aviso, alp);

        corpo = new LinearLayout(this);
        corpo.setOrientation(LinearLayout.VERTICAL);
        lista.addView(corpo);
    }

    private void montar() {
        corpo.removeAllViews();
        if (!Sincronia.logado(this)) montarEntrar();
        else if (!Sincronia.temFrase(this)) montarFrase();
        else montarLogado();
    }

    private void textosDoQueSincroniza(LinearLayout destino) {
        LinearLayout k = cartao();
        k.addView(texto("✓ " + SINCRONIZA, 14, false, Color.WHITE));
        k.addView(texto("✗ " + NAO_SINCRONIZA, 14, false, TEXTO_2));
        destino.addView(k);
    }

    // ----- deslogado: entrar / criar -----

    private void montarEntrar() {
        LinearLayout abas = new LinearLayout(this);
        String[] rot = {"Entrar", "Criar conta"};
        for (int i = 0; i < 2; i++) {
            boolean ativo = (i == 1) == criando;
            boolean criar = i == 1;
            TextView t = texto(rot[i], 14, ativo, ativo ? Color.WHITE : TEXTO_2);
            t.setGravity(Gravity.CENTER);
            t.setBackground(ativo ? Ui.fundo(this, Ui.ELEVADO, 8) : Ui.contorno(this, 0x00000000, 8));
            t.setPadding(dp(11), dp(10), dp(11), dp(10));
            t.setOnClickListener(v -> { if (criando != criar) { criando = criar; mostrarAviso("", false); montar(); } });
            LinearLayout.LayoutParams lt = new LinearLayout.LayoutParams(0, -2, 1);
            lt.setMargins(dp(3), 0, dp(3), 0);
            abas.addView(t, lt);
        }
        LinearLayout.LayoutParams la = new LinearLayout.LayoutParams(-1, -2);
        la.topMargin = dp(16);
        corpo.addView(abas, la);

        corpo.addView(texto(DUAS_SENHAS, 13, false, TEXTO_2));
        EditText email = campo("seu e-mail", false);
        email.setText(pc().getString("email", ""));
        EditText senha = campo(criando ? "senha da conta (pelo menos 8 caracteres)" : "senha da conta", true);
        EditText frase = campo(criando ? "frase de segurança (pelo menos 8 caracteres)" : "frase de segurança", true);
        EditText frase2 = campo("repita a frase de segurança", true);
        corpo.addView(email);
        corpo.addView(senha);
        corpo.addView(titulo("Frase de segurança"));
        corpo.addView(texto(criando ? "Fica só neste aparelho e tranca seus dados antes de irem para a nuvem. Use uma frase que você não esqueça "
                + "(por exemplo, três palavras e um número) e anote em lugar seguro: você vai precisar dela em cada aparelho novo."
                : "A mesma frase que você criou no primeiro aparelho. É ela que abre o que está na nuvem.", 13, false, TEXTO_2));
        corpo.addView(frase);
        if (criando) corpo.addView(frase2);
        corpo.addView(texto("Se você esquecer a frase de segurança, os dados da nuvem não podem ser recuperados — nem pela Gota.", 13, true, AMARELO));
        if (!criando) corpo.addView(texto(ONDE_VER_FRASE, 13, false, TEXTO_2));

        Button ir = botao(criando ? "Criar conta" : "Entrar", true, () -> {});
        ir.setOnClickListener(v -> {
            String em = email.getText().toString().trim(), se = senha.getText().toString(), fr = frase.getText().toString();
            if (em.isEmpty() || se.isEmpty()) { mostrarAviso("Preencha o e-mail e a senha da conta.", true); return; }
            if (fr.length() < 8) { mostrarAviso("A frase de segurança precisa de pelo menos 8 caracteres.", true); return; }
            if (criando && !fr.equals(frase2.getText().toString())) { mostrarAviso("As duas frases de segurança não são iguais.", true); return; }
            if (criando && fr.equals(se)) { mostrarAviso("Use uma frase de segurança diferente da senha da conta.", true); return; }
            boolean criar = criando;
            emSegundoPlano(criar ? "Criando a conta…" : "Entrando…", () -> {
                Sincronia.entrar(this, criar, em, se);
                boolean ok;
                try { ok = Sincronia.guardarFrase(this, fr); }
                catch (Exception e) { runOnUiThread(this::montar); throw e; }   // entrou, mas falta a frase: mostra o pedido dela
                runOnUiThread(this::montar);
                if (!ok) { mostrarAviso("Entrou na conta, mas essa frase de segurança não abre o que está na nuvem. Digite a frase de novo.", true); return; }
                mostrarAviso(criar ? "✓ Conta criada. Sincronizando…" : "✓ Você entrou. Sincronizando…", false);
                sincronizarAqui(Sincronia.AUTO, null);
            });
        });
        corpo.addView(ir);
        if (!criando) {
            TextView esqueci = texto("Esqueci a senha da conta", 14, true, Ui.ROXO);
            esqueci.setPadding(0, dp(12), 0, dp(4));
            esqueci.setOnClickListener(v -> esqueciSenha(email.getText().toString().trim()));
            corpo.addView(esqueci);
        }
        textosDoQueSincroniza(corpo);
    }

    // ----- logado, sem frase (frase errada ou sessão nova) -----

    private void montarFrase() {
        corpo.addView(titulo("Frase de segurança"));
        LinearLayout k = cartao();
        k.addView(texto("Conectado como " + pc().getString("email", ""), 15, true, Color.WHITE));
        k.addView(texto("Para abrir o que está na nuvem, digite a frase de segurança que você criou no primeiro aparelho. " + DUAS_SENHAS, 13, false, TEXTO_2));
        EditText frase = campo("frase de segurança", true);
        k.addView(frase);
        k.addView(texto("Se você esquecer a frase de segurança, os dados da nuvem não podem ser recuperados.", 13, true, AMARELO));
        k.addView(texto(ONDE_VER_FRASE, 13, false, TEXTO_2));
        k.addView(botao("Confirmar a frase", true, () -> {
            String fr = frase.getText().toString();
            if (fr.length() < 8) { mostrarAviso("A frase de segurança tem pelo menos 8 caracteres.", true); return; }
            emSegundoPlano("Conferindo…", () -> {
                if (!Sincronia.guardarFrase(this, fr)) { mostrarAviso("Essa frase não abre o que está na nuvem. Confira e tente de novo.", true); return; }
                runOnUiThread(this::montar);
                mostrarAviso("✓ Frase confirmada. Sincronizando…", false);
                sincronizarAqui(Sincronia.AUTO, null);
            });
        }));
        corpo.addView(k);
        corpo.addView(botao("Sair da conta", false, this::confirmarSair));
    }

    // ----- logado -----

    private void montarLogado() {
        SharedPreferences p = pc();
        LinearLayout k = cartao();
        k.addView(texto(p.getString("email", ""), 17, true, Color.WHITE));
        String meuId = Sincronia.aparelho(this);
        JSONObject pac = eu == null ? null : eu.optJSONObject("pacote");
        if (eu == null) k.addView(texto("Carregando…", 14, false, TEXTO_2));
        else if (pac == null) k.addView(texto("Nada na nuvem ainda.", 14, false, TEXTO_2));
        else {
            String quem = nomeDoAparelho(pac.optString("aparelho"));
            k.addView(texto("Último envio: " + quando(pac.optDouble("atualizado")) + " · " + (pac.optString("aparelho").equals(meuId) ? "deste aparelho" : quem), 14, false, Color.WHITE));
            long base = p.getLong("versao_base", 0);
            k.addView(texto(base == pac.optLong("versao") ? "Este aparelho está com a versão mais nova." : "Há uma versão mais nova na nuvem.", 13, false, TEXTO_2));
        }
        long ult = p.getLong("ultima_sinc", 0);
        if (ult > 0) k.addView(texto("Última sincronização deste aparelho: " + quando(ult / 1000.0), 13, false, TEXTO_2));
        String erro = p.getString("ultimo_erro", "");
        if (!erro.isEmpty()) k.addView(texto(erro, 13, false, VERMELHO));
        k.addView(botao("Sincronizar agora", true, () -> sincronizar(Sincronia.AUTO, null)));
        Switch auto = new Switch(this);
        auto.setText("Sincronizar sozinha (ao abrir o app e a cada 30 min)");
        auto.setTextColor(Color.WHITE);
        auto.setTextSize(14);
        auto.setChecked(Sincronia.automatico(this));
        auto.setPadding(0, dp(10), 0, dp(4));
        auto.setOnCheckedChangeListener((v, on) -> p.edit().putBoolean("auto", on).apply());
        k.addView(auto);
        corpo.addView(k);

        if (p.getBoolean("conflito", false)) {
            LinearLayout c = cartao();
            c.addView(texto("Mudou aqui e em outro aparelho", 15, true, AMARELO));
            c.addView(texto("A sincronização automática parou para você escolher qual versão fica.", 13, false, TEXTO_2));
            c.addView(botao("Usar o que está na nuvem", false, () -> sincronizar(Sincronia.NUVEM, null)));
            c.addView(botao("Usar o deste aparelho", false, () -> sincronizar(Sincronia.APARELHO, null)));
            corpo.addView(c);
        }

        textosDoQueSincroniza(corpo);
        corpo.addView(texto(DUAS_SENHAS + " Se esquecer a frase, os dados da nuvem não podem ser recuperados.", 13, false, TEXTO_2));

        corpo.addView(titulo("Aparelhos"));
        JSONArray aps = eu == null ? null : eu.optJSONArray("aparelhos");
        if (aps == null) corpo.addView(texto("Carregando…", 14, false, TEXTO_2));
        else for (int i = 0; i < aps.length(); i++) {
            JSONObject a = aps.optJSONObject(i);
            String id = a.optString("id"), nome = a.optString("nome");
            boolean este = id.equals(meuId);
            LinearLayout linha = new LinearLayout(this);
            linha.setGravity(Gravity.CENTER_VERTICAL);
            linha.setBackground(fundo(CARTAO, 14));
            linha.setPadding(dp(14), dp(10), dp(14), dp(10));
            LinearLayout info = new LinearLayout(this);
            info.setOrientation(LinearLayout.VERTICAL);
            info.addView(texto(nome + (este ? " (este aparelho)" : ""), 15, true, Color.WHITE));
            info.addView(texto("Visto em " + quando(a.optDouble("visto")), 12, false, TEXTO_2));
            linha.addView(info, new LinearLayout.LayoutParams(0, -2, 1));
            if (!este) linha.addView(acao("Remover", VERMELHO, () -> dialogo().setTitle("Remover " + nome + "?")
                    .setMessage("Esse aparelho sai da conta e para de sincronizar. Os dados que já estão nele continuam lá.")
                    .setPositiveButton("Remover", (d, w) -> emSegundoPlano("Removendo…", () -> {
                        Sincronia.postar(this, "/v1/aparelho/remover", new JSONObject().put("id", id));
                        mostrarAviso("✓ Aparelho removido.", false);
                        carregarSemAviso();
                    })).setNegativeButton("Cancelar", null).show()));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.topMargin = dp(6);
            corpo.addView(linha, lp);
        }

        corpo.addView(titulo("Gotas dos seus aparelhos"));
        secaoRede = new LinearLayout(this);
        secaoRede.setOrientation(LinearLayout.VERTICAL);
        corpo.addView(secaoRede);
        desenharRede();

        corpo.addView(titulo("Conta"));
        corpo.addView(botao("Ver minha frase de segurança", false, this::verFrase));
        if (eu != null && !eu.optBoolean("recuperacao", true))
            corpo.addView(texto("O \"Esqueci a senha\" desta conta é ligado na próxima sincronização.", 12, false, TEXTO_2));
        corpo.addView(botao("Trocar senha da conta", false, this::trocarSenha));
        corpo.addView(botao("Sair da conta", false, this::confirmarSair));
        Button apagar = botao("Apagar conta", false, this::apagarConta);
        apagar.setTextColor(VERMELHO);
        corpo.addView(apagar);
    }

    // ---------- rede de gotas ----------

    /** Pede ao cérebro a lista de aparelhos e gotas (ele decifra com a frase) e redesenha a seção. */
    private void carregarRede() {
        if (carregandoRede) return;
        carregandoRede = true;
        new Thread(() -> {
            JSONObject r;
            try {
                r = Cerebro.chamar(this, "/rede", new JSONObject(), 30_000, null);
                if (!r.optBoolean("configurada", true) && Sincronia.temFrase(this)) {   // o cérebro ainda não sabia da conta
                    Sincronia.ligarRede(this);
                    Thread.sleep(1500);
                    r = Cerebro.chamar(this, "/rede", new JSONObject(), 30_000, null);
                }
            } catch (Exception e) {
                r = new JSONObject();
                try { r.put("erro", msg(e)); } catch (Exception ignored) {}
            }
            JSONObject f = r;
            runOnUiThread(() -> { carregandoRede = false; redeInfo = f; desenharRede(); });
        }).start();
    }

    private static String haQuanto(double visto) {
        long s = Math.max(0, System.currentTimeMillis() / 1000 - (long) visto);
        if (visto <= 0) return "nunca visto";
        if (s < 3600) return "visto há " + Math.max(1, s / 60) + " min";
        if (s < 86400) return "visto há " + (s / 3600) + " h";
        return "visto em " + quando(visto);
    }

    private void desenharRede() {
        if (secaoRede == null) return;
        secaoRede.removeAllViews();
        secaoRede.addView(texto("Veja as gotas de cada aparelho da sua conta e peça coisas para elas. Os pedidos vão trancados "
                + "com a sua frase de segurança. Ações como enviar, pagar ou apagar sempre esperam o seu \"sim\" no aparelho de lá.", 13, false, TEXTO_2));
        if (redeInfo == null) { secaoRede.addView(texto("Carregando…", 14, false, TEXTO_2)); return; }
        JSONArray aps = redeInfo.optJSONArray("aparelhos");
        String erro = redeInfo.optString("erro");
        if (!erro.isEmpty()) secaoRede.addView(texto(erro, 13, false, AMARELO));
        for (int i = 0; aps != null && i < aps.length(); i++) {
            JSONObject a = aps.optJSONObject(i);
            String nome = a.optString("nome");
            boolean este = a.optBoolean("este");
            LinearLayout k = cartao();
            k.addView(texto(nome + (este ? " (este aparelho)" : ""), 15, true, Color.WHITE));
            String app = a.optString("app");
            String linha = (a.optBoolean("online") ? "online" : haQuanto(a.optDouble("visto")))
                    + (app.equals("pessoal") ? " · Gota pessoal" : app.equals("produto") ? " · app Gota" : "");
            k.addView(texto(linha, 12, false, a.optBoolean("online") ? VERDE : TEXTO_2));
            JSONArray gs = a.optJSONArray("gotas");
            if (gs == null || gs.length() == 0) {
                k.addView(texto(a.optBoolean("trancado") ? "As gotas deste aparelho estão trancadas com outra frase de segurança."
                        : "Nenhuma gota na rede (o app pode estar desatualizado ou desligado).", 13, false, TEXTO_2));
            } else for (int j = 0; j < gs.length(); j++) {
                JSONObject g = gs.optJSONObject(j);
                String gnome = g.optString("nome"), desc = g.optString("descricao");
                TextView t = texto(gnome + (desc.isEmpty() ? "" : "  ·  " + (desc.length() > 60 ? desc.substring(0, 60) + "…" : desc)),
                        14, false, este ? TEXTO_2 : Color.WHITE);
                t.setPadding(dp(10), dp(8), dp(10), dp(8));
                if (!este) {
                    t.setBackground(fundo(0xFF29292D, 12));
                    t.setOnClickListener(v -> pedirParaGota(a.optString("id"), nome, g.optString("id"), gnome, a.optBoolean("online")));
                }
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
                lp.topMargin = dp(6);
                k.addView(t, lp);
            }
            secaoRede.addView(k);
        }
        TextView at = acao("↻ Atualizar", ROXO, () -> { redeInfo = null; desenharRede(); carregarRede(); });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.topMargin = dp(10);
        secaoRede.addView(at, lp);
    }

    private void pedirParaGota(String aparelhoId, String aparelhoNome, String gotaId, String gotaNome, boolean online) {
        EditText e = campo("o que você quer pedir?", false);
        e.setSingleLine(false);
        e.setMinLines(2);
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        dialogo().setTitle("Pedir para " + gotaNome + " no " + aparelhoNome)
                .setMessage(online ? "A resposta aparece aqui." : "Esse aparelho está offline: o pedido fica na fila e a resposta aparece no chat quando ele voltar.")
                .setView(caixaDialogo(e))
                .setPositiveButton("Pedir", (d, w) -> {
                    String txt = e.getText().toString().trim();
                    if (txt.isEmpty()) return;
                    AlertDialog espera = dialogo().setTitle(gotaNome + " no " + aparelhoNome)
                            .setMessage("Esperando resposta…").setPositiveButton("Fechar", null).show();
                    new Thread(() -> {
                        String titulo, corpo;
                        try {
                            JSONObject r = Cerebro.chamar(this, "/rede/pedir", new JSONObject().put("aparelho", aparelhoId)
                                    .put("gota", gotaId).put("texto", txt).put("esperar", true), 260_000, null);
                            if (!r.optString("erro").isEmpty()) { titulo = "Não deu certo"; corpo = r.optString("erro"); }
                            else if (r.has("resposta")) { titulo = gotaNome + (r.optBoolean("erro_remoto") ? " não conseguiu responder" : " respondeu"); corpo = r.optString("resposta"); }
                            else {
                                titulo = "Ainda sem resposta";
                                corpo = (online ? "O aparelho não respondeu a tempo." : "O aparelho está offline.")
                                        + " O pedido fica na fila e a resposta aparece no chat quando o aparelho voltar.";
                            }
                        } catch (Exception ex) {
                            titulo = "Não deu certo";
                            corpo = msg(ex);
                        }
                        String t0 = titulo, c0 = corpo;
                        runOnUiThread(() -> { if (espera.isShowing()) { espera.setTitle(t0); espera.setMessage(c0); } });
                    }).start();
                })
                .setNegativeButton("Cancelar", null).show();
    }

    private String nomeDoAparelho(String id) {
        JSONArray aps = eu == null ? null : eu.optJSONArray("aparelhos");
        for (int i = 0; aps != null && i < aps.length(); i++)
            if (aps.optJSONObject(i).optString("id").equals(id)) return aps.optJSONObject(i).optString("nome");
        return "um aparelho que saiu da conta";
    }

    private void carregar() {
        rede.submit(() -> {
            try { carregarSemAviso(); } catch (Exception e) { mostrarAviso(msg(e), true); }
        });
    }

    /** Busca /v1/eu (chamar fora da thread principal) e redesenha. */
    private void carregarSemAviso() throws Exception {
        try {
            JSONObject r = Sincronia.eu(this);
            runOnUiThread(() -> { eu = r; montar(); });
        } catch (Sincronia.SessaoExpirou e) {
            runOnUiThread(() -> { eu = null; montar(); mostrarAviso(e.getMessage(), true); });
        }
    }

    // ---------- sincronizar ----------

    private void sincronizar(int escolha, String fraseNova) {
        emSegundoPlano("Sincronizando…", () -> sincronizarAqui(escolha, fraseNova));
    }

    /** Uma rodada de sincronização (já fora da thread principal) e o que mostrar depois dela. */
    private void sincronizarAqui(int escolha, String fraseNova) throws Exception {
        Sincronia.Resultado r = Sincronia.sincronizar(this, escolha, fraseNova);
        runOnUiThread(() -> {
            switch (r.fim) {
                case EM_DIA: mostrarAviso("✓ Tudo em dia.", false); break;
                case ENVIADO: mostrarAviso("✓ Enviado para a nuvem.", false); break;
                case BAIXADO: mostrarAviso("✓ Trouxe da nuvem o que mudou nos outros aparelhos.", false); break;
                case CONFLITO: mostrarAviso("", false); perguntarConflito(); break;
                case FRASE_ERRADA: mostrarAviso("", false); pedirFrase(escolha); break;
                case SEM_FRASE: case DESLOGADO: mostrarAviso("", false); break;
            }
        });
        carregarSemAviso();
    }

    private void perguntarConflito() {
        boolean primeira = pc().getLong("versao_base", 0) == 0;
        dialogo().setTitle(primeira ? "Este aparelho e a nuvem têm dados" : "Mudou aqui e em outro aparelho")
                .setMessage((primeira ? "Este aparelho ainda não tinha sincronizado com a sua conta, e a nuvem já tem dados de outro aparelho."
                        : "Desde a última sincronização, houve mudanças neste aparelho e também em outro.")
                        + "\n\nQual versão fica?\n\n• Usar o que está na nuvem: este aparelho recebe as gotas, conversas e memória da nuvem.\n"
                        + "• Usar o deste aparelho: a nuvem (e depois os outros aparelhos) passa a ter o que está aqui.")
                .setPositiveButton("Usar o que está na nuvem", (d, w) -> sincronizar(Sincronia.NUVEM, null))
                .setNegativeButton("Usar o deste aparelho", (d, w) -> sincronizar(Sincronia.APARELHO, null))
                .setNeutralButton("Agora não", (d, w) -> montar())
                .show();
    }

    private void pedirFrase(int escolha) {
        EditText e = campo("frase de segurança", true);
        dialogo().setTitle("Frase de segurança")
                .setMessage("A frase deste aparelho não abre o que está na nuvem. Digite a frase de segurança da sua conta "
                        + "(a mesma do primeiro aparelho).\n\nSe você esqueceu a frase, os dados da nuvem não podem ser recuperados.")
                .setView(caixaDialogo(e))
                .setPositiveButton("Tentar", (d, w) -> {
                    String fr = e.getText().toString();
                    if (fr.isEmpty()) return;
                    sincronizar(escolha, fr);
                })
                .setNegativeButton("Cancelar", null).show();
    }

    // ---------- conta ----------

    private void trocarSenha() {
        EditText atual = campo("senha atual da conta", true), nova = campo("nova senha (pelo menos 8 caracteres)", true), nova2 = campo("repita a nova senha", true);
        dialogo().setTitle("Trocar senha da conta")
                .setMessage("Os outros aparelhos vão precisar entrar de novo. A frase de segurança não muda.")
                .setView(caixaDialogo(atual, nova, nova2))
                .setPositiveButton("Trocar", (d, w) -> {
                    String a = atual.getText().toString(), n = nova.getText().toString();
                    if (!n.equals(nova2.getText().toString())) { mostrarAviso("As duas senhas novas não são iguais.", true); return; }
                    if (n.length() < 8) { mostrarAviso("A senha precisa de pelo menos 8 caracteres.", true); return; }
                    emSegundoPlano("Trocando…", () -> {
                        Sincronia.postar(this, "/v1/senha", new JSONObject().put("atual", a).put("nova", n));
                        mostrarAviso("✓ Senha trocada. Os outros aparelhos vão pedir para entrar de novo.", false);
                        carregarSemAviso();
                    });
                })
                .setNegativeButton("Cancelar", null).show();
    }

    private static final String ONDE_VER_FRASE = "Esqueceu a frase? Ela fica guardada em todo aparelho que ainda está na conta: "
            + "abra lá a Conta Gota e toque em \"Ver minha frase de segurança\".";
    private static final int PEDIDO_FRASE = 71;

    /** Esqueci a senha: e-mail + frase de segurança → senha nova (sem e-mail de recuperação; a frase é a prova). */
    private void esqueciSenha(String emailDigitado) {
        EditText email = campo("seu e-mail", false), frase = campo("frase de segurança", true),
                nova = campo("nova senha (pelo menos 8 caracteres)", true), nova2 = campo("repita a nova senha", true);
        email.setText(emailDigitado.isEmpty() ? pc().getString("email", "") : emailDigitado);
        dialogo().setTitle("Esqueci a senha da conta")
                .setMessage("Com a sua frase de segurança dá para criar uma senha nova. Os outros aparelhos vão pedir para entrar de novo.\n\n"
                        + "Se você esqueceu a frase também, veja-a num aparelho que ainda está na conta (Conta Gota › Ver minha frase).")
                .setView(caixaDialogo(email, frase, nova, nova2))
                .setPositiveButton("Criar senha nova", (d, w) -> {
                    String em = email.getText().toString().trim(), fr = frase.getText().toString(), n = nova.getText().toString();
                    if (em.isEmpty() || fr.isEmpty()) { mostrarAviso("Preencha o e-mail e a frase de segurança.", true); return; }
                    if (n.length() < 8) { mostrarAviso("A senha nova precisa de pelo menos 8 caracteres.", true); return; }
                    if (!n.equals(nova2.getText().toString())) { mostrarAviso("As duas senhas novas não são iguais.", true); return; }
                    emSegundoPlano("Conferindo a frase…", () -> {
                        Sincronia.recuperar(this, em, fr, n);
                        boolean ok = Sincronia.guardarFrase(this, fr);
                        runOnUiThread(this::montar);
                        if (!ok) { mostrarAviso("Senha trocada, mas a frase não abriu o que está na nuvem. Digite a frase de novo.", true); return; }
                        mostrarAviso("✓ Senha nova criada e você entrou. Sincronizando…", false);
                        sincronizarAqui(Sincronia.AUTO, null);
                    });
                })
                .setNegativeButton("Cancelar", null).show();
    }

    /** Mostra a frase guardada neste aparelho, depois de confirmar o bloqueio de tela (digital/PIN). */
    private void verFrase() {
        android.app.KeyguardManager km = (android.app.KeyguardManager) getSystemService(KEYGUARD_SERVICE);
        if (km != null && km.isDeviceSecure()) {
            @SuppressWarnings("deprecation")
            android.content.Intent i = km.createConfirmDeviceCredentialIntent("Ver a frase de segurança", "Confirme que é você.");
            if (i != null) { startActivityForResult(i, PEDIDO_FRASE); return; }
        }
        mostrarFrase();
    }

    @Override
    protected void onActivityResult(int pedido, int resultado, android.content.Intent dados) {
        super.onActivityResult(pedido, resultado, dados);
        if (pedido == PEDIDO_FRASE && resultado == RESULT_OK) mostrarFrase();
    }

    private void mostrarFrase() {
        String f = pc().getString("frase", "");
        if (f.isEmpty()) { mostrarAviso("Este aparelho ainda não tem a frase de segurança guardada.", true); return; }
        TextView t = texto(f, 19, true, Color.WHITE);
        t.setTextIsSelectable(true);
        t.setPadding(0, dp(8), 0, dp(8));
        AlertDialog d = dialogo().setTitle("Sua frase de segurança")
                .setMessage("Anote num lugar seguro, fora do celular. Ninguém da Gota vai pedir essa frase.")
                .setView(caixaDialogo(t))
                .setPositiveButton("Fechar", null)
                .setNeutralButton("Copiar", (x, w) -> {
                    android.content.ClipboardManager cm = (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                    android.content.ClipData clip = android.content.ClipData.newPlainText("frase", f);
                    android.os.PersistableBundle extras = new android.os.PersistableBundle();
                    extras.putBoolean("android.content.extra.IS_SENSITIVE", true);   // não aparece na prévia do teclado/área de transferência
                    clip.getDescription().setExtras(extras);
                    cm.setPrimaryClip(clip);
                    mostrarAviso("Frase copiada.", false);
                }).show();
        if (d.getWindow() != null) d.getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE);   // não sai em print
    }

    private void confirmarSair() {
        dialogo().setTitle("Sair da conta?")
                .setMessage("Este aparelho para de sincronizar. Nada é apagado: suas gotas e conversas continuam aqui e na nuvem.")
                .setPositiveButton("Sair", (d, w) -> emSegundoPlano("Saindo…", () -> {
                    Sincronia.sair(this, true);
                    runOnUiThread(() -> { eu = null; criando = false; montar(); mostrarAviso("Você saiu da conta.", false); });
                }))
                .setNegativeButton("Cancelar", null).show();
    }

    private void apagarConta() {
        EditText senha = campo("senha da conta", true);
        dialogo().setTitle("Apagar a conta?")
                .setMessage("A conta e tudo o que está na nuvem são apagados para sempre, e todos os aparelhos saem dela. "
                        + "O que está em cada aparelho continua lá. Para confirmar, digite a senha da conta.")
                .setView(caixaDialogo(senha))
                .setPositiveButton("Apagar para sempre", (d, w) -> {
                    String s = senha.getText().toString();
                    if (s.isEmpty()) { mostrarAviso("Digite a senha da conta para apagar.", true); return; }
                    emSegundoPlano("Apagando…", () -> {
                        Sincronia.postar(this, "/v1/apagar-conta", new JSONObject().put("senha", s));
                        Sincronia.esquecer(this);
                        runOnUiThread(() -> { eu = null; criando = false; montar(); mostrarAviso("Conta apagada.", false); });
                    });
                })
                .setNegativeButton("Cancelar", null).show();
    }
}

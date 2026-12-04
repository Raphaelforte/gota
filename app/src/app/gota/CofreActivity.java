package app.gota;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.KeyguardManager;
import android.content.ClipData;
import android.content.ClipDescription;
import android.content.ClipboardManager;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.hardware.biometrics.BiometricManager;
import android.hardware.biometrics.BiometricPrompt;
import android.net.Uri;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.Handler;
import android.os.Looper;
import android.os.PersistableBundle;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Cofre: senhas, logins, chaves de API, tokens, notas, cartões e servidores que as gotas usam sem ver ({{cofre:nome}}).
 * Os valores ficam trancados no cérebro do servidor escolhido; esta tela só recebe um valor quando a pessoa pede para
 * ver ou copiar, depois da digital/rosto ou do bloqueio do aparelho (ou do PIN do cofre, se ele tiver PIN).
 * A janela não aparece em prints nem na lista de apps recentes (FLAG_SECURE).
 */
public class CofreActivity extends Activity {
    private static final int ABRIR_CSV = 41;
    private static final String[][] TIPOS = {{"", "Tudo"}, {"login", "Senhas"}, {"api", "Chaves de API"}, {"token", "Tokens"},
            {"nota", "Notas"}, {"cartao", "Cartões"}, {"ssh", "Servidores"}};
    // campo, rótulo, 0 = público, 1 = segredo (uma linha), 2 = segredo (várias linhas)
    private static final Object[][][] CAMPOS = {
            {{"site", "Site", 0}, {"usuario", "Usuário ou e-mail", 0}, {"senha", "Senha", 1}, {"totp", "Código 2FA (chave ou otpauth://)", 1}, {"obs", "Observações", 2}},
            {{"servico", "Serviço", 0}, {"chave", "Chave", 1}, {"obs", "Observações", 2}},
            {{"servico", "Serviço", 0}, {"token", "Token", 1}, {"obs", "Observações", 2}},
            {{"nota", "Nota", 2}},
            {{"titular", "Nome no cartão", 0}, {"numero", "Número", 1}, {"validade", "Validade (MM/AA)", 0}, {"cvv", "CVV", 1}, {"obs", "Observações", 2}},
            {{"host", "Endereço", 0}, {"porta", "Porta", 0}, {"usuario", "Usuário", 0}, {"senha", "Senha", 1}, {"chave_privada", "Chave privada", 2}, {"obs", "Observações", 2}},
    };
    private static final String[] ORDEM = {"login", "api", "token", "nota", "cartao", "ssh"};
    private static final String[] NOMES = {"Senha / login", "Chave de API", "Token", "Nota segura", "Cartão", "Servidor (SSH)"};

    private LinearLayout raiz, seletor, corpo;
    private TextView aviso;
    private String serv = "local", tipo = "", busca = "";
    private JSONObject estado = new JSONObject();
    private JSONArray itens = new JSONArray(), gotas = new JSONArray(), servidores = new JSONArray(), servsConta = new JSONArray();
    private String euNome = "";
    private boolean temPinLista = false;   // o cofre que listou os itens tem PIN (itens compartilhados só vão para cofres com PIN)
    private long confirmadoAte = 0;   // depois da digital, 60 s sem perguntar de novo
    private final Handler h = new Handler(Looper.getMainLooper());
    private int geracao = 0;

    private int dp(float v) { return Ui.dp(this, v); }
    private AlertDialog.Builder dialogo() { return Ui.dialogo(this); }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        boolean prints = (getApplicationInfo().flags & android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0
                && Cerebro.prefs(this).getBoolean("cofre_prints", false);   // só na versão de desenvolvimento, para os prints de teste
        if (!prints) getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);   // sem prints nem miniatura nos recentes
        if (getIntent().getStringExtra("servidor") != null) serv = getIntent().getStringExtra("servidor");
        raiz = new LinearLayout(this);
        raiz.setOrientation(LinearLayout.VERTICAL);
        raiz.setPadding(dp(16), dp(10), dp(16), dp(40));
        setContentView(Ui.tela(this, raiz, 680));
        LinearLayout topo = Ui.topo(this, "Cofre", true);
        topo.addView(Ui.botaoIcone(this, Icone.MAIS, "Guardar no cofre", () -> editar(null)));
        topo.addView(Ui.botaoIcone(this, Icone.PONTOS, "Mais opções", this::menu));
        raiz.addView(topo);
        seletor = new LinearLayout(this);
        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        hs.addView(seletor);
        raiz.addView(hs, Ui.margem(-1, dp(4)));
        aviso = Ui.aviso(this);
        raiz.addView(aviso, Ui.margem(-1, dp(8)));
        corpo = new LinearLayout(this);
        corpo.setOrientation(LinearLayout.VERTICAL);
        raiz.addView(corpo);
        if (!Linux.pronto(this)) {
            corpo.addView(Ui.texto(this, "A Gota ainda está terminando de se instalar. Volte aqui quando ela terminar.", 15, false, Ui.TEXTO));
            return;
        }
        carregarServidores();
        carregar();
    }

    @Override
    protected void onDestroy() { super.onDestroy(); h.removeCallbacksAndMessages(null); }

    // ---------- cérebro ----------

    private JSONObject op(JSONObject args, int tempo) throws Exception {
        JSONObject r = Cerebro.chamar(this, "/servidores/op", new JSONObject().put("servidor", serv).put("op", "cofre").put("args", args), tempo, null);
        String e = r.optString("erro");
        if (!e.isEmpty()) throw new Exception(e.contains("operação desconhecida") || e.contains("ação do cofre")
                ? "O cérebro desse servidor ainda não tem o cofre. Atualize a Gota lá." : e);
        return r;
    }

    private interface Feito { void usar(JSONObject r) throws Exception; }

    /** Roda fora da tela e entrega o resultado na tela (erros viram aviso vermelho). */
    private void fazer(JSONObject args, int tempo, Feito ok) {
        new Thread(() -> {
            try {
                JSONObject r = op(args, tempo);
                runOnUiThread(() -> { try { ok.usar(r); } catch (Exception e) { mostrar(e.getMessage(), true); } });
            } catch (Exception e) {
                mostrar(e.getMessage(), true);
            }
        }).start();
    }

    /** Plural de verdade: qtd(1, "item", "itens") = "1 item"; qtd(3, ...) = "3 itens". */
    static String qtd(int n, String um, String varios) { return n == 1 ? "1 " + um : n + " " + varios; }

    private static JSONObject a(Object... kv) {
        JSONObject o = new JSONObject();
        try { for (int i = 0; i + 1 < kv.length; i += 2) o.put((String) kv[i], kv[i + 1]); } catch (Exception ignored) {}
        return o;
    }

    private void mostrar(String s, boolean ruim) {
        runOnUiThread(() -> {
            aviso.setText(s == null ? "" : s);
            aviso.setTextColor(ruim ? Ui.VERMELHO : Ui.VERDE_T);
            aviso.setVisibility(s == null || s.isEmpty() ? View.GONE : View.VISIBLE);
        });
    }

    private void carregarServidores() {
        new Thread(() -> {
            JSONArray out = new JSONArray();
            try {
                JSONArray l = Cerebro.chamar(this, "/servidores", new JSONObject(), 30_000, null).optJSONArray("servidores");
                for (int i = 0; l != null && i < l.length(); i++) {
                    JSONObject s = l.optJSONObject(i);
                    if (s != null && s.optInt("v", 1) >= 2 && !s.optBoolean("trancado") && (s.optString("id").equals("local") || s.optBoolean("online"))) out.put(s);
                }
            } catch (Exception ignored) {}
            runOnUiThread(() -> { servidores = out; desenharSeletor(); });
        }).start();
    }

    private boolean central() { JSONObject c = estado.optJSONObject("central"); return c != null && "central".equals(c.optString("modo")); }
    private String casaNome() { JSONObject c = estado.optJSONObject("central"); return c == null ? "" : c.optBoolean("sou_casa") ? "este servidor" : c.optString("casa_nome", "outro servidor"); }

    private void desenharSeletor() {
        seletor.removeAllViews();
        if (central()) {   // todos os servidores usam o mesmo cofre: não há o que escolher
            TextView t = pilula("Cofre central: " + casaNome(), true, this::ondeFicaCofre);
            t.setTextColor(0xFFC4B5FD);
            seletor.addView(t, margemDir());
            return;
        }
        if (servidores.length() < 2) return;
        for (int i = 0; i < servidores.length(); i++) {
            JSONObject s = servidores.optJSONObject(i);
            String id = s.optString("id");
            seletor.addView(pilula(id.equals("local") ? "Este celular" : s.optString("nome", "Servidor"), id.equals(serv), () -> {
                serv = id; confirmadoAte = 0; desenharSeletor(); carregar();
            }), margemDir());
        }
    }

    private void carregar() {
        int g = ++geracao;
        corpo.removeAllViews();
        corpo.addView(Ui.texto(this, "Abrindo o cofre…", 14, false, Ui.TEXTO_2));
        new Thread(() -> {
            try {
                JSONObject e = op(a("acao", "estado"), 30_000);
                JSONObject l = e.optBoolean("trancado") ? new JSONObject() : op(a("acao", "listar"), 30_000);
                runOnUiThread(() -> {
                    if (g != geracao) return;
                    estado = e;
                    itens = l.optJSONArray("itens") == null ? new JSONArray() : l.optJSONArray("itens");
                    gotas = l.optJSONArray("gotas") == null ? new JSONArray() : l.optJSONArray("gotas");
                    servsConta = l.optJSONArray("servidores") == null ? new JSONArray() : l.optJSONArray("servidores");
                    euNome = l.optString("eu_nome");
                    temPinLista = l.optBoolean("tem_pin");
                    mostrar("", false);
                    desenharSeletor();
                    desenhar();
                });
            } catch (Exception ex) {
                runOnUiThread(() -> { if (g == geracao) { corpo.removeAllViews(); mostrar(ex.getMessage(), true); } });
            }
        }).start();
    }

    // ---------- tela ----------

    private TextView pilula(String s, boolean ativo, Runnable r) {
        TextView t = Ui.texto(this, s, 13, ativo, ativo ? Ui.TEXTO : Ui.TEXTO_2);
        t.setSingleLine(true);
        GradientDrawable g = Ui.fundo(this, ativo ? Ui.ELEVADO : 0x00000000, 8);
        g.setStroke(Math.max(1, dp(1)), ativo ? 0x33FFFFFF : Ui.BORDA);
        t.setBackground(g);
        t.setPadding(dp(11), dp(6), dp(11), dp(6));
        t.setOnClickListener(v -> r.run());
        return t;
    }

    private LinearLayout.LayoutParams margemDir() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.rightMargin = dp(6);
        return lp;
    }

    private void desenhar() {
        corpo.removeAllViews();
        JSONObject pedidoModo = estado.optJSONObject("modo_pedido");
        if (pedidoModo != null) corpo.addView(cartaoModoPedido(pedidoModo), Ui.margem(-1, dp(8)));
        if (!estado.optString("erro_central").isEmpty()) {
            corpo.addView(Ui.texto(this, "Cofre central fora do ar", 18, true, Ui.TEXTO), Ui.margem(-1, dp(14)));
            corpo.addView(Ui.texto(this, estado.optString("erro_central"), 14, false, Ui.TEXTO_2), Ui.margem(-1, dp(6)));
            int esp = estado.optInt("aqui_esperando");
            if (esp > 0)
                corpo.addView(Ui.texto(this, qtd(esp, "item deste servidor esperando", "itens deste servidor esperando") + " para ir ao cofre central.", 13, false, Ui.LARANJA), Ui.margem(-1, dp(6)));
            if (estado.optInt("aqui_locais") > 0) corpo.addView(textoLocais(), Ui.margem(-1, dp(6)));
            corpo.addView(Ui.botaoLinha(this, "Tentar de novo", true, this::carregar), Ui.margem(-1, dp(12)));
            corpo.addView(Ui.botaoLinha(this, "Onde fica o cofre", false, this::ondeFicaCofre), Ui.margem(-1, dp(6)));
            return;
        }
        if (estado.optBoolean("trancado")) { desenharTrancado(); return; }
        if (central()) corpo.addView(Ui.texto(this, estado.optJSONObject("central").optBoolean("sou_casa")
                ? "Este servidor é o cofre central: as gotas dos outros servidores pedem para cá a cada uso (nada fica guardado lá)."
                : "Cofre central no " + casaNome() + ": os itens ficam só lá; este servidor pede cada uso pela rede trancada.", 12.5f, false, 0xFFC4B5FD), Ui.margem(-1, dp(8)));
        if (central()) {
            int esp = estado.optInt("aqui_esperando");
            if (esp > 0) corpo.addView(Ui.texto(this, qtd(esp, "item esperando", "itens esperando") + " neste servidor: vão para o cofre central assim que ele estiver online.", 12.5f, false, Ui.LARANJA), Ui.margem(-1, dp(6)));
            if (estado.optInt("aqui_locais") > 0) corpo.addView(textoLocais(), Ui.margem(-1, dp(6)));
        }
        JSONArray ped = estado.optJSONArray("pedidos");
        for (int i = 0; ped != null && i < ped.length(); i++) corpo.addView(cartaoPedido(ped.optJSONObject(i)), Ui.margem(-1, dp(8)));
        EditText[] e = new EditText[1];
        LinearLayout b = Ui.busca(this, "Buscar no cofre", e);
        e[0].setText(busca);
        corpo.addView(b, Ui.margem(-1, dp(6)));
        LinearLayout pils = new LinearLayout(this);
        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        hs.addView(pils);
        for (String[] t : TIPOS) {
            int n = 0;
            for (int i = 0; i < itens.length(); i++) if (t[0].isEmpty() || t[0].equals(itens.optJSONObject(i).optString("tipo"))) n++;
            if (n == 0 && !t[0].isEmpty() && !t[0].equals(tipo)) continue;
            pils.addView(pilula(t[1] + " " + n, t[0].equals(tipo), () -> { tipo = t[0]; desenhar(); }), margemDir());
        }
        corpo.addView(hs, Ui.margem(-1, dp(10)));
        LinearLayout lista = Ui.bloco(this);
        corpo.addView(lista, Ui.margem(-1, dp(10)));
        Runnable preencher = () -> {
            lista.removeAllViews();
            String q = busca.toLowerCase(Locale.ROOT);
            int n = 0;
            for (int i = 0; i < itens.length(); i++) {
                JSONObject it = itens.optJSONObject(i);
                if (!tipo.isEmpty() && !tipo.equals(it.optString("tipo"))) continue;
                if (!q.isEmpty() && !(it.optString("titulo") + " " + it.optString("nome") + " " + it.optJSONObject("campos")).toLowerCase(Locale.ROOT).contains(q)) continue;
                Ui.por(lista, linhaItem(it));
                n++;
            }
            if (n == 0) {
                TextView t = Ui.texto(this, itens.length() == 0 ? "O cofre está vazio. Toque em ＋ para guardar uma senha, chave de API, token ou servidor. "
                        + "Suas gotas usam o que está aqui sem ver os valores." : "Nada com essa busca.", 14, false, Ui.TEXTO_2);
                t.setPadding(dp(14), dp(16), dp(14), dp(16));
                lista.addView(t);
            }
        };
        e[0].addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b2, int c) {}
            public void onTextChanged(CharSequence s, int a, int b2, int c) {}
            public void afterTextChanged(Editable s) { busca = s.toString(); preencher.run(); }
        });
        preencher.run();
        TextView rodape = Ui.texto(this, "As gotas usam {{cofre:nome}} nos comandos: a Gota troca pelo valor na hora e esconde o valor nas respostas.", 12, false, Ui.TEXTO_3);
        corpo.addView(rodape, Ui.margem(-1, dp(12)));
    }

    /** Itens "só neste servidor" que ficaram aqui no modo cofre central (nunca saem; a janela do PC mostra a mesma conta). */
    private TextView textoLocais() {
        int n = estado.optInt("aqui_locais");
        return Ui.texto(this, qtd(n, "item ficou só neste servidor", "itens ficaram só neste servidor") + ". Itens marcados \"só neste servidor\" nunca saem daqui. "
                + (n == 1 ? "Ele volta" : "Eles voltam") + " a aparecer quando o cofre voltar a ser \"cada servidor tem o seu\".", 12.5f, false, Ui.TEXTO_2);
    }

    private int indice(String t) { for (int i = 0; i < ORDEM.length; i++) if (ORDEM[i].equals(t)) return i; return 0; }

    private int iconeTipo(String t) {
        switch (t) {
            case "api": return Icone.CHAVE;
            case "token": return Icone.RAIO;
            case "nota": return Icone.DOCUMENTO;
            case "cartao": return Icone.DINHEIRO;
            case "ssh": return Icone.COMPUTADOR;
            default: return Icone.CADEADO;
        }
    }

    private int corTipo(String t) {
        switch (t) {
            case "api": return 0xFFD8B4FE;
            case "token": return 0xFFFDE68A;
            case "nota": return 0xFFCBD5E1;
            case "cartao": return 0xFF86EFAC;
            case "ssh": return 0xFFFDBA74;
            default: return 0xFF93C5FD;
        }
    }

    private String subtitulo(JSONObject it) {
        JSONObject c = it.optJSONObject("campos");
        if (c == null) c = new JSONObject();
        List<String> p = new ArrayList<>();
        switch (it.optString("tipo")) {
            case "login": p.add(c.optString("usuario")); p.add(c.optString("site").replaceAll("^https?://", "").replaceAll("/.*$", "")); break;
            case "ssh": p.add(c.optString("usuario").isEmpty() ? c.optString("host") : c.optString("usuario") + "@" + c.optString("host")); break;
            case "cartao": p.add(c.optString("titular")); p.add(c.optString("validade")); break;
            default: p.add(c.optString("servico"));
        }
        if (it.optBoolean("aprovar")) p.add("pede aprovação");
        if (it.optBoolean("pendente")) p.add("do chat (24 h)");
        if (it.optBoolean("repetida")) p.add("senha repetida");
        if (!it.isNull("forca") && it.optInt("forca", 4) < 2) p.add("senha fraca");
        StringBuilder sb = new StringBuilder();
        for (String s : p) if (s != null && !s.isEmpty()) sb.append(sb.length() > 0 ? " · " : "").append(s);
        return sb.length() > 0 ? sb.toString() : NOMES[indice(it.optString("tipo"))];
    }

    private View linhaItem(JSONObject it) {
        FrameLayout ic = new FrameLayout(this);
        String t = it.optString("tipo");
        ic.setBackground(Ui.fundo(this, (corTipo(t) & 0x00FFFFFF) | 0x26000000, 9));
        Icone i = Ui.icone(this, iconeTipo(t), corTipo(t), 18);
        FrameLayout.LayoutParams fl = new FrameLayout.LayoutParams(dp(18), dp(18));
        fl.gravity = Gravity.CENTER;
        ic.addView(i, fl);
        ic.setLayoutParams(new LinearLayout.LayoutParams(dp(36), dp(36)));
        LinearLayout dir = new LinearLayout(this);
        dir.setGravity(Gravity.CENTER_VERTICAL);
        dir.addView(selo(it), margemDir());
        if (temSegredo(it)) dir.addView(Ui.botaoIcone(this, Icone.COPIAR, "Copiar", () -> copiarPrincipal(it)));
        return Ui.linha(this, ic, it.optString("titulo"), subtitulo(it) + "\n" + ondeResumo(it) + " · " + usoResumo(it), dir, () -> detalhe(it));
    }

    /** Selo de onde o item fica: Local, Compartilhado ou Central. */
    private TextView selo(JSONObject it) {
        String txt; int cor;
        if (it.optBoolean("pendente")) { txt = "do chat"; cor = Ui.LARANJA; }
        else if (central()) { txt = "Central"; cor = 0xFFC4B5FD; }
        else if (!"local".equals(it.optString("onde", "local"))) { txt = "Compartilhado"; cor = 0xFF7DD3FC; }
        else { txt = "Local"; cor = 0xFFCBD5E1; }
        TextView t = Ui.texto(this, txt, 11, true, cor);
        t.setBackground(Ui.fundo(this, (cor & 0x00FFFFFF) | 0x26000000, 6));
        t.setPadding(dp(7), dp(2), dp(7), dp(2));
        return t;
    }

    private String nomeServ(String id) {
        for (int i = 0; i < servsConta.length(); i++) if (id.equals(servsConta.optJSONObject(i).optString("id"))) return servsConta.optJSONObject(i).optString("nome");
        return "servidor removido";
    }

    private String ondeResumo(JSONObject it) {
        if (central()) return "No cofre central (" + casaNome() + ")";
        String o = it.optString("onde", "local");
        if (o.equals("todos")) return "Em todos os meus aparelhos";
        if (o.equals("escolhidos")) {
            JSONArray s = it.optJSONArray("servidores");
            StringBuilder b = new StringBuilder("Em: ");
            for (int i = 0; s != null && i < s.length(); i++) b.append(i > 0 ? ", " : "").append(nomeServ(s.optString(i)));
            return b.toString();
        }
        return "Só no " + (euNome.isEmpty() ? "servidor daqui" : euNome);
    }

    private static String usoResumo(JSONObject it) {
        String u = it.optString("uso");
        JSONArray g = it.optJSONArray("gotas");
        if (u.equals("nenhuma")) return "só eu vejo";
        if (u.equals("todas") || (g != null && g.toString().contains("\"*\""))) return "todas as gotas";
        int n = g == null ? 0 : g.length();
        return n == 0 ? "nenhuma gota liberada" : n + (n > 1 ? " gotas" : " gota");
    }

    private static boolean temSegredo(JSONObject it) { JSONArray t = it.optJSONArray("tem"); return t != null && t.length() > 0; }

    private static boolean tem(JSONObject it, String campo) {
        JSONArray t = it.optJSONArray("tem");
        for (int i = 0; t != null && i < t.length(); i++) if (campo.equals(t.optString(i))) return true;
        return false;
    }

    private static String principal(JSONObject it) {
        switch (it.optString("tipo")) {
            case "api": return "chave";
            case "token": return "token";
            case "nota": return "nota";
            case "cartao": return "numero";
            case "ssh": return tem(it, "senha") ? "senha" : "chave_privada";
            default: return "senha";
        }
    }

    private void desenharTrancado() {
        int s = estado.optInt("bloqueado");
        corpo.addView(Ui.texto(this, "Cofre trancado", 20, true, Ui.TEXTO), Ui.margem(-1, dp(24)));
        corpo.addView(Ui.texto(this, "Digite o PIN do cofre. Enquanto estiver trancado, as gotas não conseguem usar nada daqui.", 14, false, Ui.TEXTO_2), Ui.margem(-1, dp(6)));
        EditText pin = Ui.campo(this, "PIN", "");
        pin.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        corpo.addView(pin, Ui.margem(-1, dp(14)));
        if (s > 0) corpo.addView(Ui.texto(this, "Muitas tentativas erradas: espere " + s + " s.", 13, false, Ui.VERMELHO), Ui.margem(-1, dp(6)));
        corpo.addView(Ui.botao(this, "Destrancar", true, () -> fazer(a("acao", "destrancar", "pin", pin.getText().toString()), 30_000, r -> carregar())), Ui.margem(-2, dp(12)));
    }

    // ---------- confirmar a pessoa (digital, rosto ou bloqueio do aparelho; ou PIN do cofre) ----------

    private interface ComPin { void usar(String pin); }

    private void confirmar(String porque, ComPin ok) {
        if (estado.optBoolean("tem_pin")) {
            EditText pin = Ui.campo(this, "PIN do cofre", "");
            pin.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
            FrameLayout f = new FrameLayout(this);
            f.setPadding(dp(20), dp(8), dp(20), 0);
            f.addView(pin);
            dialogo().setTitle(porque).setView(f).setPositiveButton("Confirmar", (d, w) -> ok.usar(pin.getText().toString())).setNegativeButton("Cancelar", null).show();
            return;
        }
        if (System.currentTimeMillis() < confirmadoAte) { ok.usar(""); return; }
        KeyguardManager km = getSystemService(KeyguardManager.class);
        if (km == null || !km.isDeviceSecure()) {   // sem bloqueio de tela: pergunta simples
            dialogo().setTitle(porque).setMessage("Este celular não tem bloqueio de tela. Recomendo ligar um PIN no aparelho ou no cofre.")
                    .setPositiveButton("Continuar", (d, w) -> ok.usar("")).setNegativeButton("Cancelar", null).show();
            return;
        }
        BiometricPrompt p = new BiometricPrompt.Builder(this).setTitle("Cofre da Gota").setSubtitle(porque)
                .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG | BiometricManager.Authenticators.DEVICE_CREDENTIAL).build();
        p.authenticate(new CancellationSignal(), getMainExecutor(), new BiometricPrompt.AuthenticationCallback() {
            @Override public void onAuthenticationSucceeded(BiometricPrompt.AuthenticationResult r) { confirmadoAte = System.currentTimeMillis() + 60_000; ok.usar(""); }
            @Override public void onAuthenticationError(int codigo, CharSequence msg) { if (codigo != BiometricPrompt.BIOMETRIC_ERROR_USER_CANCELED && codigo != BiometricPrompt.BIOMETRIC_ERROR_CANCELED) mostrar(String.valueOf(msg), true); }
        });
    }

    /** Pede o PIN do cofre (campo escondido). Usado quando o servidor responde que a ação precisa do PIN. */
    private void pedirPin(String titulo, String texto, ComPin ok) {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(dp(20), dp(8), dp(20), 0);
        if (texto != null && !texto.isEmpty()) l.addView(Ui.texto(this, texto, 13, false, Ui.TEXTO_2), Ui.margem(-1, dp(4)));
        EditText pin = Ui.campo(this, "PIN do cofre", "");
        pin.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        l.addView(pin, Ui.margem(-1, dp(8)));
        dialogo().setTitle(titulo).setView(l).setPositiveButton("Confirmar", (d, w) -> {
            if (pin.getText().length() == 0) { mostrar("Digite o PIN do cofre.", true); return; }
            ok.usar(pin.getText().toString());
        }).setNegativeButton("Cancelar", null).show();
    }

    /** Código 2FA do momento: vale tanto quanto a senha, então pede o PIN do cofre (ou a digital, sem PIN). */
    private void codigo2fa(JSONObject it) {
        confirmar("Código 2FA de " + it.optString("titulo"), pin ->
                fazer(a("acao", "totp", "id", it.optString("id"), "pin", pin), 20_000, r ->
                        copiar(r.optString("codigo"), "Código " + r.optString("codigo") + " (vale mais " + r.optInt("resta") + " s)")));
    }

    private interface ComSegredos { void usar(JSONObject segredos); }

    private void revelar(JSONObject it, String motivo, ComSegredos ok) {
        confirmar(motivo.equals("copiar") ? "Copiar " + it.optString("titulo") : "Ver " + it.optString("titulo"), pin ->
                fazer(a("acao", "item", "id", it.optString("id"), "revelar", true, "pin", pin, "motivo", motivo), 30_000, r -> {
                    JSONObject s = r.optJSONObject("segredos");
                    ok.usar(s == null ? new JSONObject() : s);
                }));
    }

    /** Copia marcado como sensível (não aparece na prévia do teclado/área de transferência) e apaga em 30 s. */
    private void copiar(String valor, String oque) {
        if (valor == null || valor.isEmpty()) { mostrar("Esse campo está vazio.", true); return; }
        ClipboardManager cm = getSystemService(ClipboardManager.class);
        ClipData cd = ClipData.newPlainText("Gota", valor);
        PersistableBundle ex = new PersistableBundle();
        ex.putBoolean("android.content.extra.IS_SENSITIVE", true);
        cd.getDescription().setExtras(ex);
        cm.setPrimaryClip(cd);
        mostrar(oque + " copiado. Sai da área de transferência em 30 s.", false);
        h.postDelayed(() -> {
            try {
                ClipData atual = cm.getPrimaryClip();
                if (atual != null && atual.getItemCount() > 0 && valor.contentEquals(atual.getItemAt(0).coerceToText(this))) cm.clearPrimaryClip();
            } catch (Exception ignored) {}
        }, 30_000);
    }

    private void copiarPrincipal(JSONObject it) {
        revelar(it, "copiar", s -> copiar(s.optString(principal(it)), it.optString("tipo").equals("login") ? "Senha" : "Valor"));
    }

    // ---------- detalhe, editar, gerar ----------

    private void detalhe(JSONObject it) {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(dp(20), dp(6), dp(20), dp(6));
        JSONObject c = it.optJSONObject("campos");
        l.addView(Ui.texto(this, NOMES[indice(it.optString("tipo"))] + (it.optInt("usos") > 0 ? " · usado " + it.optInt("usos") + "×" : ""), 12.5f, false, Ui.TEXTO_2));
        TextView marca = Ui.texto(this, "Nas gotas: {{cofre:" + it.optString("nome") + "}}", 13, false, Ui.TEXTO);
        marca.setTypeface(android.graphics.Typeface.MONOSPACE);
        l.addView(marca, Ui.margem(-1, dp(6)));
        l.addView(Ui.texto(this, "Onde fica: " + ondeResumo(it) + "\nQuem pode usar: " + usoResumo(it), 13, false, Ui.TEXTO_2), Ui.margem(-1, dp(6)));
        if (c != null) for (java.util.Iterator<String> k = c.keys(); k.hasNext(); ) {
            String n = k.next();
            if (!c.optString(n).isEmpty()) l.addView(Ui.texto(this, rotulo(it.optString("tipo"), n) + ": " + c.optString(n), 14, false, Ui.TEXTO), Ui.margem(-1, dp(6)));
        }
        LinearLayout segs = new LinearLayout(this);
        segs.setOrientation(LinearLayout.VERTICAL);
        l.addView(segs, Ui.margem(-1, dp(6)));
        LinearLayout bts = new LinearLayout(this);
        bts.setOrientation(LinearLayout.VERTICAL);
        l.addView(bts, Ui.margem(-1, dp(10)));
        AlertDialog[] d = new AlertDialog[1];
        if (temSegredo(it)) bts.addView(Ui.botaoLinha(this, it.optString("tipo").equals("login") ? "Copiar senha" : "Copiar valor", true, () -> copiarPrincipal(it)));
        if (it.optString("tipo").equals("login") && c != null && !c.optString("usuario").isEmpty())
            bts.addView(Ui.botaoLinha(this, "Copiar usuário", false, () -> copiar(c.optString("usuario"), "Usuário")), Ui.margem(-1, dp(6)));
        if (tem(it, "totp")) bts.addView(Ui.botaoLinha(this, "Código 2FA agora", false, () -> codigo2fa(it)), Ui.margem(-1, dp(6)));
        if (temSegredo(it)) bts.addView(Ui.botaoLinha(this, "Mostrar valores", false, () -> revelar(it, "ver", s -> {
            segs.removeAllViews();
            for (java.util.Iterator<String> k = s.keys(); k.hasNext(); ) {
                String n = k.next();
                if (s.optString(n).isEmpty()) continue;
                TextView t = Ui.texto(this, rotulo(it.optString("tipo"), n) + ": " + s.optString(n), 14, false, Ui.TEXTO);
                t.setTextIsSelectable(true);
                t.setTypeface(android.graphics.Typeface.MONOSPACE);
                segs.addView(t, Ui.margem(-1, dp(6)));
            }
        })), Ui.margem(-1, dp(6)));
        ScrollView sv = new ScrollView(this);
        sv.addView(l);
        d[0] = dialogo().setTitle(it.optString("titulo")).setView(sv)
                .setPositiveButton("Editar", (x, w) -> editar(it))
                .setNeutralButton("Apagar", (x, w) -> dialogo().setTitle("Apagar “" + it.optString("titulo") + "”?")
                        .setMessage("As gotas deixam de conseguir usar.").setPositiveButton("Apagar", (y, z) -> fazer(a("acao", "apagar", "id", it.optString("id")), 30_000, r -> { mostrar("Apagado.", false); carregar(); }))
                        .setNegativeButton("Cancelar", null).show())
                .setNegativeButton("Fechar", null).show();
    }

    private String rotulo(String t, String campo) {
        for (Object[] f : CAMPOS[indice(t)]) if (f[0].equals(campo)) return (String) f[1];
        return campo;
    }

    private void editar(JSONObject it) {
        boolean novo = it == null;
        String[] t = {novo ? (tipo.isEmpty() ? "login" : tipo) : it.optString("tipo")};
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(dp(20), dp(6), dp(20), dp(6));
        LinearLayout tipos = new LinearLayout(this);
        if (novo) {
            HorizontalScrollView hs = new HorizontalScrollView(this);
            hs.setHorizontalScrollBarEnabled(false);
            hs.addView(tipos);
            l.addView(hs);
        }
        EditText tit = Ui.campo(this, "Título (ex.: Gmail, OpenAI, VPS)", novo ? "" : it.optString("titulo"));
        EditText nome = Ui.campo(this, "Nome nas gotas (gerado do título)", novo ? "" : it.optString("nome"));
        nome.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
        l.addView(tit, Ui.margem(-1, dp(8)));
        l.addView(nome, Ui.margem(-1, dp(8)));
        LinearLayout campos = new LinearLayout(this);
        campos.setOrientation(LinearLayout.VERTICAL);
        l.addView(campos);
        List<Object[]> entradas = new ArrayList<>();
        Runnable montar = () -> {
            campos.removeAllViews();
            entradas.clear();
            for (Object[] f : CAMPOS[indice(t[0])]) {
                String k = (String) f[0];
                int seg = (Integer) f[2];
                boolean guardado = !novo && tem(it, k);
                String atual = seg == 0 && !novo && it.optJSONObject("campos") != null ? it.optJSONObject("campos").optString(k) : "";
                EditText e = Ui.campo(this, (String) f[1] + (guardado ? " (guardado; vazio = não muda)" : ""), atual);
                if (seg == 1) e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
                else if (seg == 2) { e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS); e.setMinLines(2); }
                else e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
                campos.addView(e, Ui.margem(-1, dp(8)));
                if (k.equals("senha")) campos.addView(Ui.botaoLinha(this, "Gerar senha forte", false, () -> gerar(s -> {
                    e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD); e.setText(s);
                })), Ui.margem(-1, dp(4)));
                entradas.add(new Object[]{k, seg, e, guardado});
            }
        };
        Runnable[] desenharTipos = new Runnable[1];
        desenharTipos[0] = () -> {
            tipos.removeAllViews();
            for (int i = 0; i < ORDEM.length; i++) {
                String o = ORDEM[i];
                tipos.addView(pilula(NOMES[i], o.equals(t[0]), () -> { t[0] = o; montar.run(); desenharTipos[0].run(); }), margemDir());
            }
        };
        if (novo) desenharTipos[0].run();
        montar.run();
        // ----- onde fica este item -----
        boolean naConta = servsConta.length() > 1, cen = central();
        String[] onde = {novo ? "local" : it.optString("onde", "local")};
        java.util.Set<String> servSel = new java.util.HashSet<>();
        JSONArray sa = novo ? null : it.optJSONArray("servidores");
        for (int i = 0; sa != null && i < sa.length(); i++) servSel.add(sa.optString(i));
        l.addView(Ui.texto(this, "Onde fica este item", 13, true, Ui.TEXTO_2), Ui.margem(-1, dp(14)));
        LinearLayout pilsOnde = new LinearLayout(this), ls = new LinearLayout(this);
        ls.setOrientation(LinearLayout.VERTICAL);
        ls.setPadding(dp(14), 0, 0, 0);
        TextView avisoOnde = Ui.texto(this, "", 12.5f, false, Ui.LARANJA);
        List<CheckBox> marcasS = new ArrayList<>();
        Runnable[] desenharOnde = new Runnable[1];
        if (cen) l.addView(Ui.texto(this, ondeResumo(novo ? new JSONObject() : it) + ". Com o cofre central, os outros servidores pedem cada uso pela rede.", 13, false, Ui.TEXTO_2), Ui.margem(-1, dp(4)));
        else if (!naConta) l.addView(Ui.texto(this, "Só neste servidor. Entre na Conta Gota para levar itens aos seus outros aparelhos.", 13, false, Ui.TEXTO_2), Ui.margem(-1, dp(4)));
        else {
            HorizontalScrollView hs2 = new HorizontalScrollView(this);
            hs2.setHorizontalScrollBarEnabled(false);
            hs2.addView(pilsOnde);
            l.addView(hs2, Ui.margem(-1, dp(4)));
            for (int i = 0; i < servsConta.length(); i++) {
                JSONObject sv = servsConta.optJSONObject(i);
                CheckBox cb = new CheckBox(this);
                cb.setText(sv.optString("nome") + (sv.optBoolean("este") ? " (este)" : sv.optBoolean("online") ? "" : " · desligado") + (sv.optBoolean("sem_pin") ? " · sem PIN" : ""));
                cb.setTextColor(Ui.TEXTO);
                cb.setTag(sv.optString("id"));
                cb.setChecked(sv.optBoolean("este") || servSel.contains(sv.optString("id")));
                cb.setEnabled(!sv.optBoolean("este"));
                marcasS.add(cb);
                ls.addView(cb);
            }
            l.addView(ls);
        }
        TextView avisoPin = Ui.texto(this, "", 12.5f, false, Ui.LARANJA);
        Runnable conferirPin = () -> {   // este cofre tem PIN: o item só vai para servidores com PIN
            List<String> sem = new ArrayList<>();
            for (int i = 0; i < servsConta.length(); i++) {
                JSONObject sv = servsConta.optJSONObject(i);
                if (!sv.optBoolean("sem_pin") || sv.optBoolean("este")) continue;
                if (onde[0].equals("todos") || (onde[0].equals("escolhidos") && servSel.contains(sv.optString("id")))) sem.add(sv.optString("nome"));
            }
            avisoPin.setText(temPinLista && !sem.isEmpty() ? String.join(", ", sem) + (sem.size() == 1 ? " não tem" : " não têm") + " PIN no cofre: o item só vai para lá depois que "
                    + (sem.size() == 1 ? "ele tiver" : "eles tiverem") + " um PIN." : "");
            avisoPin.setVisibility(avisoPin.getText().length() == 0 ? View.GONE : View.VISIBLE);
        };
        if (!cen && naConta) l.addView(avisoPin, Ui.margem(-1, dp(4)));
        desenharOnde[0] = () -> {
            pilsOnde.removeAllViews();
            String[][] os = {{"local", "Só neste servidor"}, {"todos", "Todos os meus aparelhos"}, {"escolhidos", "Servidores escolhidos"}};
            for (String[] o : os) pilsOnde.addView(pilula(o[1], o[0].equals(onde[0]), () -> { onde[0] = o[0]; desenharOnde[0].run(); }), margemDir());
            ls.setVisibility(onde[0].equals("escolhidos") ? View.VISIBLE : View.GONE);
            conferirPin.run();
        };
        desenharOnde[0].run();
        // ----- quem pode usar -----
        String[] uso = {novo ? "todas" : it.optString("uso", it.optJSONArray("gotas") != null && it.optJSONArray("gotas").toString().contains("\"*\"") ? "todas" : "escolhidas")};
        JSONArray gs = novo ? new JSONArray() : it.optJSONArray("gotas");
        l.addView(Ui.texto(this, "Quem pode usar", 13, true, Ui.TEXTO_2), Ui.margem(-1, dp(14)));
        LinearLayout pilsUso = new LinearLayout(this);
        HorizontalScrollView hs3 = new HorizontalScrollView(this);
        hs3.setHorizontalScrollBarEnabled(false);
        hs3.addView(pilsUso);
        l.addView(hs3, Ui.margem(-1, dp(4)));
        LinearLayout lg = new LinearLayout(this);
        lg.setOrientation(LinearLayout.VERTICAL);
        lg.setPadding(dp(14), 0, 0, 0);
        List<CheckBox> marcas = new ArrayList<>();
        Runnable conferir = () -> {   // gota de outro servidor marcada: o item passa a ficar lá também
            avisoOnde.setText("");
            if (cen || !naConta || !uso[0].equals("escolhidas") || onde[0].equals("todos")) return;
            List<String> nomes = new ArrayList<>();
            for (int i = 0; i < marcas.size(); i++) {
                JSONObject g = gotas.optJSONObject(i);
                if (!marcas.get(i).isChecked() || g.optBoolean("este")) continue;
                String sid = g.optString("servidor");
                if (onde[0].equals("escolhidos") && servSel.contains(sid)) continue;
                servSel.add(sid);
                for (CheckBox cs : marcasS) if (sid.equals(cs.getTag())) cs.setChecked(true);
                nomes.add(g.optString("servidor_nome"));
            }
            if (nomes.isEmpty()) return;
            if (!onde[0].equals("escolhidos")) { onde[0] = "escolhidos"; desenharOnde[0].run(); }
            avisoOnde.setText("Para essas gotas usarem, o item passa a ficar também em " + String.join(", ", new java.util.LinkedHashSet<>(nomes)) + ".");
        };
        for (CheckBox cs : marcasS) cs.setOnCheckedChangeListener((b, v) -> { if (v) servSel.add((String) cs.getTag()); else servSel.remove(cs.getTag()); conferirPin.run(); });
        for (int i = 0; i < gotas.length(); i++) {
            JSONObject g = gotas.optJSONObject(i);
            CheckBox cb = new CheckBox(this);
            cb.setText(g.optString("nome") + " · " + g.optString("servidor_nome"));
            cb.setTextColor(Ui.TEXTO);
            cb.setTag(g.optString("id"));
            String gid = g.optString("id"), curto = gid.contains("/") ? gid.substring(gid.indexOf('/') + 1) : gid;
            cb.setChecked(gs != null && (gs.toString().contains("\"" + gid + "\"") || (g.optBoolean("este") && gs.toString().contains("\"" + curto + "\""))));
            cb.setOnCheckedChangeListener((b, v) -> conferir.run());
            marcas.add(cb);
            lg.addView(cb);
        }
        Runnable[] desenharUso = new Runnable[1];
        desenharUso[0] = () -> {
            pilsUso.removeAllViews();
            String[][] us = {{"todas", "Todas as gotas"}, {"escolhidas", "Gotas escolhidas"}, {"nenhuma", "Nenhuma (só eu vejo)"}};
            for (String[] u : us) pilsUso.addView(pilula(u[1], u[0].equals(uso[0]), () -> { uso[0] = u[0]; desenharUso[0].run(); conferir.run(); }), margemDir());
            lg.setVisibility(uso[0].equals("escolhidas") ? View.VISIBLE : View.GONE);
        };
        desenharUso[0].run();
        l.addView(lg);
        l.addView(avisoOnde);
        Switch aprovar = new Switch(this);
        aprovar.setChecked(novo ? false : it.optBoolean("aprovar"));
        l.addView(Ui.linha(this, null, "Pedir aprovação a cada uso", "Você vê o comando e decide.", aprovar, null));
        ScrollView sv = new ScrollView(this);
        sv.addView(l);
        dialogo().setTitle(novo ? "Guardar no cofre" : it.optString("titulo")).setView(sv)
                .setPositiveButton("Salvar", (d, w) -> {
                    try {
                        JSONObject cs = new JSONObject();
                        for (Object[] x : entradas) {
                            String v = ((EditText) x[2]).getText().toString();
                            if ((Integer) x[1] > 0 && v.isEmpty() && (Boolean) x[3]) continue;   // não mexeu: fica como estava
                            cs.put((String) x[0], v);
                        }
                        JSONArray gsel = new JSONArray();
                        if (uso[0].equals("todas")) gsel.put("*");
                        else if (uso[0].equals("escolhidas")) for (CheckBox cb : marcas) if (cb.isChecked()) gsel.put(cb.getTag());
                        JSONObject item = a("tipo", t[0], "titulo", tit.getText().toString(), "nome", nome.getText().toString(), "campos", cs,
                                "gotas", gsel, "uso", uso[0], "aprovar", aprovar.isChecked(), "pendente", false);
                        if (!cen && naConta) {
                            JSONArray ss = new JSONArray();
                            for (CheckBox cb : marcasS) if (cb.isChecked()) ss.put(cb.getTag());
                            item.put("onde", onde[0]).put("servidores", ss);
                        }
                        if (!novo) item.put("id", it.optString("id"));
                        fazer(a("acao", "salvar", "item", item), 30_000, r -> { mostrar("Guardado: as gotas usam {{cofre:" + r.optString("nome") + "}}.", false); carregar(); });
                    } catch (Exception e) { mostrar(e.getMessage(), true); }
                })
                .setNegativeButton("Cancelar", null).show();
    }

    private interface ComTexto { void usar(String s); }

    private void gerar(ComTexto usar) {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(dp(20), dp(8), dp(20), dp(4));
        TextView saida = Ui.texto(this, "…", 17, false, Ui.TEXTO);
        saida.setTypeface(android.graphics.Typeface.MONOSPACE);
        saida.setTextIsSelectable(true);
        saida.setBackground(Ui.fundo(this, Ui.ELEVADO, 8));
        saida.setPadding(dp(12), dp(12), dp(12), dp(12));
        l.addView(saida);
        TextView rot = Ui.texto(this, "20 caracteres", 13, false, Ui.TEXTO_2);
        l.addView(rot, Ui.margem(-1, dp(10)));
        SeekBar tam = new SeekBar(this);
        tam.setMax(56);
        tam.setProgress(12);
        l.addView(tam);
        Switch sim = new Switch(this);
        sim.setChecked(true);
        l.addView(Ui.linha(this, null, "Símbolos", "!@#$%&*…", sim, null));
        Switch pal = new Switch(this);
        l.addView(Ui.linha(this, null, "Palavras", "fácil de digitar", pal, null));
        String[] atual = {""};
        Runnable fazerSenha = () -> {
            rot.setText(pal.isChecked() ? "5 palavras" : (tam.getProgress() + 8) + " caracteres");
            fazer(a("acao", "gerar", "tamanho", tam.getProgress() + 8, "simbolos", sim.isChecked(), "palavras", pal.isChecked()), 20_000, r -> {
                atual[0] = r.optString("senha"); saida.setText(atual[0]);
            });
        };
        tam.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar s, int p, boolean u) { rot.setText((p + 8) + " caracteres"); }
            public void onStartTrackingTouch(SeekBar s) {}
            public void onStopTrackingTouch(SeekBar s) { fazerSenha.run(); }
        });
        sim.setOnCheckedChangeListener((b, v) -> fazerSenha.run());
        pal.setOnCheckedChangeListener((b, v) -> fazerSenha.run());
        fazerSenha.run();
        AlertDialog.Builder b = dialogo().setTitle("Gerar senha forte").setView(l).setNeutralButton("Copiar", (d, w) -> copiar(atual[0], "Senha"));
        if (usar != null) b.setPositiveButton("Usar esta", (d, w) -> usar.usar(atual[0]));
        b.setNegativeButton("Fechar", null).show();
    }

    // ---------- pedidos das gotas ----------

    private View cartaoPedido(JSONObject p) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable g = Ui.fundo(this, Ui.PAINEL, 10);
        g.setStroke(Math.max(1, dp(1)), 0x59FB923C);
        c.setBackground(g);
        c.setPadding(dp(14), dp(12), dp(14), dp(12));
        String tp = p.optString("tipo");
        c.addView(Ui.texto(this, p.optString("gota_nome") + " pede: " + NOMES[indice(tp)] + " “" + p.optString("titulo") + "”", 14.5f, true, Ui.TEXTO));
        if (!p.optString("motivo").isEmpty()) c.addView(Ui.texto(this, p.optString("motivo"), 13, false, Ui.TEXTO_2), Ui.margem(-1, dp(4)));
        JSONObject ja = p.optJSONObject("campos");
        List<Object[]> ents = new ArrayList<>();
        int n = 0;
        for (Object[] f : CAMPOS[indice(tp)]) {
            String k = (String) f[0];
            int seg = (Integer) f[2];
            if (k.equals("obs") || k.equals("totp") || (seg == 0 && ja != null && !ja.optString(k).isEmpty()) || n >= 4) continue;
            EditText e = Ui.campo(this, (String) f[1], "");
            e.setInputType(seg == 1 ? InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD
                    : InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
            c.addView(e, Ui.margem(-1, dp(8)));
            ents.add(new Object[]{k, e});
            n++;
        }
        Switch todas = new Switch(this);
        c.addView(Ui.linha(this, null, "Todas as gotas podem usar", "Desligado: só " + p.optString("gota_nome"), todas, null));
        LinearLayout bts = new LinearLayout(this);
        bts.addView(Ui.botao(this, "Guardar no cofre", true, () -> {
            try {
                JSONObject cs = new JSONObject();
                for (Object[] x : ents) { String v = ((EditText) x[1]).getText().toString(); if (!v.isEmpty()) cs.put((String) x[0], v); }
                fazer(a("acao", "pedido", "id", p.optString("id"), "campos", cs, "todas", todas.isChecked()), 30_000, r -> { mostrar("Guardado. A gota usa {{cofre:" + p.optString("nome") + "}}.", false); carregar(); });
            } catch (Exception e) { mostrar(e.getMessage(), true); }
        }));
        TextView rec = Ui.botao(this, "Recusar", false, () -> fazer(a("acao", "pedido", "id", p.optString("id"), "recusar", true), 30_000, r -> carregar()));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.leftMargin = dp(8);
        bts.addView(rec, lp);
        c.addView(bts, Ui.margem(-1, dp(10)));
        return c;
    }

    // ---------- menu: gerar, atividade, ajustes, importar, sincronizar ----------

    private void menu() {
        boolean pin = estado.optBoolean("tem_pin"), det = estado.optBoolean("detectar", true);
        List<String> ops = new ArrayList<>();
        ops.add("Gerar senha forte");
        ops.add("Atividade (quem usou o quê)");
        ops.add("Importar CSV (Chrome, Bitwarden, 1Password…)");
        ops.add(det ? "Parar de guardar senhas digitadas no chat" : "Guardar senhas digitadas no chat");
        ops.add(pin ? "Mudar ou tirar o PIN do cofre" : "Ligar PIN do cofre");
        if (pin) ops.add("Trancar agora");
        ops.add("Onde fica o cofre");
        if (!central()) { ops.add("Compartilhar todos com os meus aparelhos"); ops.add("Atualizar as cópias agora"); }
        dialogo().setTitle("Cofre").setItems(ops.toArray(new String[0]), (d, w) -> {
            String o = ops.get(w);
            if (o.startsWith("Gerar")) gerar(null);
            else if (o.startsWith("Atividade")) atividade();
            else if (o.startsWith("Importar")) {
                Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
                        .putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"text/csv", "text/comma-separated-values", "text/plain", "application/octet-stream"});
                startActivityForResult(i, ABRIR_CSV);
            }
            else if (o.contains("chat")) fazer(a("acao", "config", "detectar", !det), 20_000, r -> { mostrar("Salvo.", false); carregar(); });
            else if (o.contains("PIN")) mudarPin(pin);
            else if (o.startsWith("Trancar")) fazer(a("acao", "trancar"), 20_000, r -> carregar());
            else if (o.startsWith("Onde fica")) ondeFicaCofre();
            else if (o.startsWith("Compartilhar todos")) dialogo().setTitle("Compartilhar todos?")
                    .setMessage("Todos os itens passam a ficar em todos os seus aparelhos (cada um guarda a cópia trancada). Depois dá para mudar item por item.")
                    .setPositiveButton("Compartilhar", (x, y) -> fazer(a("acao", "compartilhar_todos"), 90_000, r -> { mostrar(qtd(r.optInt("mudados"), "item compartilhado.", "itens compartilhados."), false); carregar(); }))
                    .setNegativeButton("Cancelar", null).show();
            else if (o.startsWith("Atualizar")) sincronizar();
        }).show();
    }

    private void mudarPin(boolean tem) {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(dp(20), dp(8), dp(20), 0);
        EditText atual = Ui.campo(this, "PIN atual", "");
        EditText novo = Ui.campo(this, tem ? "PIN novo (vazio = tirar o PIN)" : "PIN novo (4 ou mais)", "");
        EditText rep = Ui.campo(this, "Repita o PIN novo", "");
        for (EditText e : new EditText[]{atual, novo, rep}) e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        if (tem) l.addView(atual);
        l.addView(novo, Ui.margem(-1, dp(8)));
        l.addView(rep, Ui.margem(-1, dp(8)));
        l.addView(Ui.texto(this, "Com PIN, depois de reiniciar o celular o cofre só abre com ele (nem quem copiar os arquivos consegue abrir). "
                + "Se esquecer o PIN, os itens não voltam.", 12.5f, false, Ui.TEXTO_2), Ui.margem(-1, dp(8)));
        dialogo().setTitle("PIN do cofre").setView(l).setPositiveButton("Salvar", (d, w) -> {
            if (!novo.getText().toString().equals(rep.getText().toString())) { mostrar("Os PINs não batem.", true); return; }
            fazer(a("acao", "pin", "atual", atual.getText().toString(), "novo", novo.getText().toString()), 60_000,
                    r -> {
                        int saiu = r.optInt("saiu");
                        mostrar((novo.getText().length() > 0 ? (tem ? "PIN trocado." : "PIN ligado.") : "PIN removido.")
                                + (saiu > 0 ? " " + qtd(saiu, "item compartilhado por um servidor com PIN saiu", "itens compartilhados por servidores com PIN saíram")
                                + " daqui (" + (saiu == 1 ? "continua" : "continuam") + " lá)." : ""), false);
                        carregar();
                    });
        }).setNegativeButton("Cancelar", null).show();
    }

    /** Onde fica o cofre (vale para a conta): cada servidor tem o seu, ou cofre central num servidor escolhido. */
    private void ondeFicaCofre() {
        JSONObject c = estado.optJSONObject("central");
        boolean ehCentral = central();
        List<String> nomes = new ArrayList<>(), ids = new ArrayList<>();
        nomes.add("Cada servidor tem o seu");
        ids.add("");
        int marcado = 0;
        for (int i = 0; i < servsConta.length(); i++) {
            JSONObject sv = servsConta.optJSONObject(i);
            String id = sv.optString("id");
            nomes.add("Cofre central no " + sv.optString("nome") + (sv.optBoolean("este") ? " (este)" : sv.optBoolean("online") ? "" : " · desligado"));
            ids.add(id);
            if (ehCentral && c != null && id.equals(c.optString("casa"))) marcado = ids.size() - 1;
        }
        int[] esc = {marcado};
        dialogo().setTitle("Onde fica o cofre")
                .setSingleChoiceItems(nomes.toArray(new String[0]), marcado, (d, w) -> esc[0] = w)
                .setPositiveButton("Aplicar", (d, w) -> {
                    boolean cen = esc[0] > 0;
                    mudarModo(a("acao", "modo", "modo", cen ? "central" : "cada", "casa", ids.get(esc[0])));
                })
                .setNegativeButton("Cancelar", null).show();
    }

    /** Pede ao cérebro deste aparelho para mudar onde fica o cofre. Com PIN aqui, o servidor responde precisa_pin:
     *  pergunta o PIN e manda de novo com confirmar (nada sai daqui sem isso). */
    private void mudarModo(JSONObject args) {
        boolean cen = "central".equals(args.optString("modo"));
        new Thread(() -> {
            try {
                JSONObject r = Cerebro.chamar(this, "/servidores/op", new JSONObject().put("servidor", "local").put("op", "cofre").put("args", args), 90_000, null);
                if (!r.optString("erro").isEmpty()) { mostrar(r.optString("erro"), true); return; }
                if (r.optBoolean("precisa_pin")) {
                    runOnUiThread(() -> pedirPin("Confirmar com o PIN", r.optString("texto"), pin -> {
                        try { mudarModo(new JSONObject(args.toString()).put("pin", pin).put("confirmar", true)); } catch (Exception e) { mostrar(e.getMessage(), true); }
                    }));
                    return;
                }
                JSONObject c = r.optJSONObject("central");
                JSONArray er = r.optJSONArray("erros");
                mostrar("Pronto: " + (cen ? "cofre central no " + (c == null ? "?" : c.optString("casa_nome", "?")) : "cada servidor tem o seu")
                        + (er != null && er.length() > 0 ? ". Falta: " + er.join("; ").replace("\"", "") + "." : "."), false);
                h.postDelayed(this::carregar, 900);
            } catch (Exception e) { mostrar(e.getMessage(), true); }
        }).start();
    }

    /** Outro servidor da conta pediu para ser o cofre central. Este tem PIN: só muda com o PIN daqui e a confirmação (como no PC). */
    private View cartaoModoPedido(JSONObject p) {
        String casa = p.optString("casa_nome", "outro servidor");
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable g = Ui.fundo(this, Ui.PAINEL, 10);
        g.setStroke(Math.max(1, dp(1)), 0x59FB923C);
        c.setBackground(g);
        c.setPadding(dp(14), dp(12), dp(14), dp(12));
        c.addView(Ui.texto(this, (p.optString("de_nome").isEmpty() ? "Outro servidor" : p.optString("de_nome")) + " quer usar um cofre central no " + casa, 14.5f, true, Ui.TEXTO));
        c.addView(Ui.texto(this, "O cofre deste servidor tem PIN, então nada sai daqui sem a sua confirmação. O cofre central também precisa ter PIN.", 13, false, Ui.TEXTO_2), Ui.margem(-1, dp(4)));
        LinearLayout bts = new LinearLayout(this);
        bts.addView(Ui.botao(this, "Confirmar com o PIN", true, () -> pedirPin("Levar o cofre para o " + casa,
                "Digite o PIN do cofre deste servidor para confirmar. Os itens compartilhados daqui vão para o cofre central; os itens \"só neste servidor\" ficam aqui.",
                pin -> fazer(a("acao", "modo_confirmar", "aceitar", true, "pin", pin), 60_000, r -> {
                    mostrar(r.optBoolean("mudou") ? "Pronto: cofre central no " + casa + "." : "Essa mudança já foi substituída por outra mais nova.", false);
                    carregar();
                }))));
        TextView rec = Ui.botao(this, "Recusar", false, () -> fazer(a("acao", "modo_confirmar", "aceitar", false), 30_000, r -> {
            mostrar("Recusado: este servidor continua com o cofre dele.", false);
            carregar();
        }));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.leftMargin = dp(8);
        bts.addView(rec, lp);
        c.addView(bts, Ui.margem(-1, dp(10)));
        return c;
    }

    private void sincronizar() {
        mostrar("Atualizando as cópias…", false);
        fazer(a("acao", "sincronizar"), 90_000, r -> {
            JSONArray f = r.optJSONArray("feitos"), e = r.optJSONArray("erros");
            mostrar(f != null && f.length() > 0 ? "Feito: " + f.join(", ").replace("\"", "") : "Nenhum outro aparelho online."
                    + (e != null && e.length() > 0 ? " " + e.join("; ").replace("\"", "") : ""), f == null || f.length() == 0);
            carregar();
        });
    }

    private void atividade() {
        fazer(a("acao", "auditoria", "limite", 200), 30_000, r -> {
            LinearLayout l = new LinearLayout(this);
            l.setOrientation(LinearLayout.VERTICAL);
            l.setPadding(dp(20), dp(6), dp(20), dp(6));
            JSONArray ev = r.optJSONArray("eventos");
            if (ev == null || ev.length() == 0) l.addView(Ui.texto(this, "Nada ainda. Quando uma gota usar algo do cofre, aparece aqui.", 14, false, Ui.TEXTO_2));
            for (int i = 0; ev != null && i < ev.length(); i++) {
                JSONObject e = ev.optJSONObject(i);
                String quem = !e.optString("gota").isEmpty() ? (e.optString("gota_nome").isEmpty() ? e.optString("gota") : e.optString("gota_nome"))
                        : e.optString("origem").startsWith("remoto:") ? e.optString("origem").substring(7) : "Você";
                JSONArray its = e.optJSONArray("itens");
                String linha = Ui.hora(e.optDouble("t")) + " · " + quem + " " + acao(e.optString("acao")) + " " + (its == null ? "" : its.join(", ").replace("\"", ""))
                        + (e.optString("resultado").isEmpty() ? "" : " (" + e.optString("resultado") + ")")
                        + (e.optString("motivo").isEmpty() ? "" : " · " + e.optString("motivo"));
                l.addView(Ui.texto(this, linha, 13.5f, false, Ui.TEXTO), Ui.margem(-1, dp(8)));
                if (!e.optString("comando").isEmpty()) {
                    TextView cmd = Ui.texto(this, e.optString("comando"), 12, false, Ui.TEXTO_2);
                    cmd.setTypeface(android.graphics.Typeface.MONOSPACE);
                    l.addView(cmd);
                }
            }
            ScrollView sv = new ScrollView(this);
            sv.addView(l);
            dialogo().setTitle("Atividade do cofre").setView(sv).setPositiveButton("Fechar", null).show();
        });
    }

    private static String acao(String a) {
        switch (a) {
            case "usar": return "usou";
            case "aprovacao": return "pediu";
            case "criar": return "guardou";
            case "mudar": return "mudou";
            case "apagar": return "apagou";
            case "revelar": return "viu";
            case "importar": return "importou";
            case "exportar": return "exportou";
            case "destrancar": return "destrancou";
            case "sincronizar": return "sincronizou";
            case "pin": return "mudou o PIN";
            case "pin_errado": return "errou o PIN";
            case "modo": return "mudou onde fica o cofre";
            default: return a;
        }
    }

    @Override
    protected void onActivityResult(int req, int res, Intent dados) {
        super.onActivityResult(req, res, dados);
        if (req != ABRIR_CSV || res != RESULT_OK || dados == null || dados.getData() == null) return;
        Uri u = dados.getData();
        new Thread(() -> {
            try (InputStream in = getContentResolver().openInputStream(u)) {
                ByteArrayOutputStream o = new ByteArrayOutputStream();
                byte[] b = new byte[65536];
                int n;
                while ((n = in.read(b)) > 0) { o.write(b, 0, n); if (o.size() > 4_000_000) throw new Exception("Arquivo grande demais (máximo 4 MB)."); }
                String txt = o.toString("UTF-8");
                JSONObject r = op(a("acao", "importar", "csv", txt), 120_000);
                mostrar(r.optString("formato") + ": " + qtd(r.optInt("importados"), "importado", "importados") + (r.optInt("pulados") > 0 ? ", " + (r.optInt("pulados") == 1 ? "1 já estava" : r.optInt("pulados") + " já estavam") : "")
                        + ". Apague o arquivo CSV: ele tem as senhas em texto puro.", false);
                runOnUiThread(this::carregar);
            } catch (Exception e) {
                mostrar(e.getMessage(), true);
            }
        }).start();
    }
}

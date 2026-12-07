package app.gota;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.util.Base64;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.JSONArray;
import org.json.JSONObject;

/** Painel de Integrações: catálogo de servidores MCP, conectadas, destaques e ferramentas personalizadas.
 *  Usado na Loja (IntegracoesActivity, embutido: sem o título grande nem o "Voltar", que ficam no cabeçalho da tela). */
public class PainelIntegracoes {
    private static final int FUNDO = 0xFF171719, CARTAO = 0xFF212124, TEXTO_2 = 0xFF8E8E95, VERDE = 0xFF86EFAC, VERMELHO = 0xFFFCA5A5, ROXO = 0xFFA78BFA;
    private LinearLayout lista, conectadasBox, destaquesBox, resultadosBox;
    private TextView aviso;
    private EditText busca;
    private JSONArray gotas = new JSONArray();
    private final ExecutorService rede = Executors.newSingleThreadExecutor();
    private final Handler h = new Handler(Looper.getMainLooper());
    private boolean vivo = false;
    private String esperandoLogin = null;
    private long esperaAte = 0;

    private final Activity act;
    private final boolean embutido;

    private int dp(float v) { return Math.round(v * act.getResources().getDisplayMetrics().density); }
    private AlertDialog.Builder dialogo() { return new AlertDialog.Builder(act, Ui.DIALOGO); }
    private boolean largo() { return act.getResources().getConfiguration().screenWidthDp >= 840; }
    private int cols() { return largo() ? 2 : 1; }

    /** Monta o painel dentro de "destino" (aba das Configurações ou tela própria). */
    public PainelIntegracoes(Activity a, LinearLayout destino, boolean embutido) {
        this.act = a;
        this.embutido = embutido;
        this.lista = destino;
        montar();
        retomar();
    }

    /** Chamar no onResume de quem hospeda: recarrega e volta a acompanhar um login em andamento. */
    public void retomar() {
        vivo = true;
        synchronized (LOGOS) { SEM_LOGO.clear(); }   // tenta de novo os que faltaram
        carregar();
        if (esperandoLogin != null) acompanhar();
    }

    public void pausar() { vivo = false; h.removeCallbacksAndMessages(null); }

    /** Ao girar/redimensionar: remonta mantendo a busca. */
    public void remontar() {
        String q = busca == null ? "" : busca.getText().toString();
        montar();
        carregar();
        if (!q.isEmpty()) { busca.setText(q); buscar(); }
    }

    // ---------- peças ----------

    private TextView texto(String s, float tam, boolean negrito, int cor) {
        TextView t = new TextView(act);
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
        Button bt = new Button(act);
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

    /** Botão pequeno para dentro dos cartões. */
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

    private LinearLayout caixa() {
        LinearLayout l = new LinearLayout(act);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    private LinearLayout cartao() {
        LinearLayout l = caixa();
        l.setBackground(fundo(CARTAO, 14));
        l.setPadding(dp(14), dp(10), dp(14), dp(10));
        return l;
    }

    private LinearLayout grade(List<View> itens, int cols) {
        LinearLayout g = caixa();
        LinearLayout linha = null;
        for (int i = 0; i < itens.size(); i++) {
            if (i % cols == 0) {
                linha = new LinearLayout(act);
                linha.setBaselineAligned(false);
                g.addView(linha, new LinearLayout.LayoutParams(-1, -2));
            }
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -1, 1);
            lp.setMargins(i % cols == 0 ? 0 : dp(5), dp(7), i % cols == cols - 1 ? 0 : dp(5), 0);
            View v = itens.get(i);
            if (v.getParent() != null) ((ViewGroup) v.getParent()).removeView(v);
            linha.addView(v, lp);
        }
        if (linha != null) for (int k = itens.size() % cols; k > 0 && k < cols; k++) linha.addView(new View(act), new LinearLayout.LayoutParams(0, 1, 1));
        return g;
    }

    private TextView selo(String verificado) {
        boolean v = verificado != null && !verificado.isEmpty();
        TextView t = texto(v ? "✓ oficial: " + verificado : "personalizada", 11, true, v ? VERDE : TEXTO_2);
        t.setBackground(fundo(v ? 0xFF14532D : 0xFF29292D, 10));
        t.setPadding(dp(8), dp(2), dp(8), dp(2));
        return t;
    }

    private void mostrarAviso(String s, boolean ruim) {
        // aviso flutuante (Toast): não empurra a lista, então a tela não "pula"
        if (s == null || s.isEmpty()) return;
        act.runOnUiThread(() -> android.widget.Toast.makeText(act, s, ruim || s.length() > 40 ? android.widget.Toast.LENGTH_LONG : android.widget.Toast.LENGTH_SHORT).show());
    }

    private static String curto(String s, int n) {
        if (s == null) return "";
        s = s.trim();
        return s.length() > n ? s.substring(0, n - 1) + "…" : s;
    }

    private JSONObject chamar(String rota, JSONObject corpo, int timeout) throws Exception {
        return Cerebro.chamar(act, rota, corpo, timeout, null);
    }

    // ---------- logotipos dos apps ----------
    // Cache em memória (vale enquanto o app está aberto); o cérebro guarda os PNG em disco.
    private static final Map<String, Bitmap> LOGOS = new HashMap<>();
    private static final Set<String> SEM_LOGO = new HashSet<>();
    private static final Map<String, List<ImageView>> ESPERANDO = new HashMap<>();
    private static final ExecutorService REDE_LOGOS = Executors.newFixedThreadPool(3);

    /** Quadrado arredondado de 40 dp: inicial num círculo colorido até o logotipo chegar (registro do catálogo ou id da conectada). */
    private View logo(String nome, String registro, String id) {
        FrameLayout f = new FrameLayout(act);
        String n = nome == null || nome.trim().isEmpty() ? "?" : nome.trim();
        TextView ini = new TextView(act);
        ini.setText(n.substring(0, n.offsetByCodePoints(0, 1)).toUpperCase());
        ini.setTextSize(17);
        ini.setTextColor(Color.WHITE);
        ini.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        ini.setGravity(Gravity.CENTER);
        GradientDrawable c = new GradientDrawable();
        c.setShape(GradientDrawable.OVAL);
        c.setColor(Color.HSVToColor(new float[]{(n.toLowerCase().hashCode() & 0x7fffffff) % 360, 0.55f, 0.72f}));
        ini.setBackground(c);
        f.addView(ini, new FrameLayout.LayoutParams(-1, -1));
        ImageView im = new ImageView(act);
        im.setScaleType(ImageView.ScaleType.CENTER_CROP);
        im.setBackground(fundo(Color.WHITE, 10));
        im.setClipToOutline(true);
        im.setVisibility(View.GONE);
        f.addView(im, new FrameLayout.LayoutParams(-1, -1));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(40), dp(40));
        lp.rightMargin = dp(12);
        f.setLayoutParams(lp);
        String chave = registro != null && !registro.isEmpty() ? "r:" + registro : (id != null && !id.isEmpty() ? "i:" + id : "");
        if (chave.isEmpty()) return f;
        synchronized (LOGOS) {
            Bitmap b = LOGOS.get(chave);
            if (b != null) { im.setImageBitmap(b); im.setVisibility(View.VISIBLE); return f; }
            if (SEM_LOGO.contains(chave)) return f;
            List<ImageView> fila = ESPERANDO.get(chave);
            if (fila != null) { fila.add(im); return f; }
            fila = new ArrayList<>();
            fila.add(im);
            ESPERANDO.put(chave, fila);
        }
        REDE_LOGOS.submit(() -> {
            Bitmap b = null;
            try {
                JSONObject corpo = chave.startsWith("r:") ? new JSONObject().put("registro", registro) : new JSONObject().put("id", id);
                String b64 = chamar("/integracoes/icone", corpo, 30000).optString("png_base64");
                if (!b64.isEmpty()) {
                    byte[] bs = Base64.decode(b64, Base64.DEFAULT);
                    b = BitmapFactory.decodeByteArray(bs, 0, bs.length);
                }
            } catch (Exception ignored) {}
            final Bitmap fb = b;
            List<ImageView> fila;
            synchronized (LOGOS) {
                fila = ESPERANDO.remove(chave);
                if (fb != null) LOGOS.put(chave, fb); else SEM_LOGO.add(chave);
            }
            if (fb != null && fila != null) act.runOnUiThread(() -> { for (ImageView v : fila) { v.setImageBitmap(fb); v.setVisibility(View.VISIBLE); } });
        });
        return f;
    }

    // ---------- tela ----------

    private void montar() {
        lista.removeAllViews();
        String desc = "Conecte apps (Notion, Canva, Stripe…) para a Gota usar quando você pedir. Você escolhe quais gotas usam cada um e se elas só leem ou também agem.";
        if (embutido) lista.addView(texto(desc, 13, false, TEXTO_2));   // dentro da Loja: o cabeçalho da tela já diz onde está
        else {
            LinearLayout topo = new LinearLayout(act);
            topo.setGravity(Gravity.CENTER_VERTICAL);
            topo.addView(new GotaView(act, true), new LinearLayout.LayoutParams(dp(56), dp(56)));
            LinearLayout t = caixa();
            t.setPadding(dp(12), 0, 0, 0);
            t.addView(texto("Integrações", 24, true, Color.WHITE));
            t.addView(texto(desc, 14, false, TEXTO_2));
            topo.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
            lista.addView(topo);
        }

        aviso = texto("", 14, false, VERDE);
        aviso.setVisibility(View.GONE);
        aviso.setBackground(fundo(CARTAO, 12));
        aviso.setPadding(dp(14), dp(10), dp(14), dp(10));
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(-1, -2);
        alp.topMargin = dp(12);
        lista.addView(aviso, alp);

        // busca
        lista.addView(titulo("Catálogo"));
        LinearLayout linhaBusca = new LinearLayout(act);
        linhaBusca.setGravity(Gravity.CENTER_VERTICAL);
        busca = new EditText(act);
        busca.setHint("Buscar app (ex.: notion)");
        busca.setTextColor(Color.WHITE);
        busca.setHintTextColor(TEXTO_2);
        busca.setSingleLine(true);
        busca.setInputType(android.text.InputType.TYPE_CLASS_TEXT);
        busca.setImeOptions(EditorInfo.IME_ACTION_SEARCH | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        busca.setBackground(fundo(CARTAO, 24));
        busca.setPadding(dp(16), dp(10), dp(16), dp(10));
        busca.setOnEditorActionListener((v, id, ev) -> {
            // alguns teclados mandam "concluído" ou "ir" em vez de "buscar": qualquer ação do teclado (ou o Enter) busca
            if (ev == null || (ev.getKeyCode() == KeyEvent.KEYCODE_ENTER && ev.getAction() == KeyEvent.ACTION_DOWN)) { buscar(); return true; }
            return ev.getKeyCode() == KeyEvent.KEYCODE_ENTER;
        });
        linhaBusca.addView(busca, new LinearLayout.LayoutParams(0, dp(48), 1));
        Button bb = botao("Buscar", true, this::buscar);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(dp(110), dp(48));
        blp.leftMargin = dp(8);
        linhaBusca.addView(bb, blp);
        lista.addView(linhaBusca);
        lista.addView(texto("Mostramos só servidores oficiais, feitos pelas próprias empresas. Se o app não aparecer, use “Conectar ferramenta personalizada”.", 12, false, TEXTO_2));
        resultadosBox = caixa();
        lista.addView(resultadosBox);

        lista.addView(titulo("Conectadas"));
        conectadasBox = caixa();
        conectadasBox.addView(texto("Carregando…", 14, false, TEXTO_2));
        lista.addView(conectadasBox);
        lista.addView(botao("+  Conectar ferramenta personalizada", false, this::personalizada));

        lista.addView(titulo("Destaques"));
        destaquesBox = caixa();
        lista.addView(destaquesBox);

        if (!embutido) lista.addView(botao("Voltar", false, act::finish));
    }

    private void carregar() {
        rede.submit(() -> {
            try {
                JSONObject r = chamar("/integracoes", new JSONObject(), 30000);
                act.runOnUiThread(() -> {
                    if (!r.optString("erro").isEmpty()) { conectadasBox.removeAllViews(); conectadasBox.addView(texto(r.optString("erro"), 14, false, VERMELHO)); return; }
                    gotas = r.optJSONArray("gotas") == null ? new JSONArray() : r.optJSONArray("gotas");
                    conectadasBox.removeAllViews();
                    if (gotas.length() == 0) conectadasBox.addView(texto("Só gotas do Claude, do ChatGPT (Codex) ou Automáticas usam integrações. Crie ou mude uma gota em Configurações.", 13, false, VERMELHO));
                    JSONArray c = r.optJSONArray("conectadas");
                    if (c == null || c.length() == 0) conectadasBox.addView(texto("Nenhuma ainda. Escolha um destaque ou busque no catálogo.", 14, false, TEXTO_2));
                    else {
                        List<View> vs = new ArrayList<>();
                        for (int i = 0; i < c.length(); i++) vs.add(cartaoConectada(c.optJSONObject(i)));
                        conectadasBox.addView(grade(vs, cols()));
                    }
                    destaquesBox.removeAllViews();
                    JSONArray d = r.optJSONArray("destaques");
                    List<View> ds = new ArrayList<>();
                    for (int i = 0; d != null && i < d.length(); i++) ds.add(cartaoCatalogo(d.optJSONObject(i), true));
                    if (ds.isEmpty()) destaquesBox.addView(texto("Sem destaques.", 14, false, TEXTO_2));
                    else destaquesBox.addView(grade(ds, largo() ? 3 : 1));
                });
            } catch (Exception e) {
                act.runOnUiThread(() -> { conectadasBox.removeAllViews(); conectadasBox.addView(texto("Não consegui falar com o cérebro: " + e.getMessage(), 14, false, VERMELHO)); });
            }
        });
    }

    private void buscar() {
        String q = busca.getText().toString().trim();
        resultadosBox.removeAllViews();
        if (q.isEmpty()) {
            resultadosBox.addView(texto("Escreva o nome de um app para buscar (ex.: notion).", 14, false, TEXTO_2));
            busca.requestFocus();
            ((android.view.inputmethod.InputMethodManager) act.getSystemService(android.content.Context.INPUT_METHOD_SERVICE)).showSoftInput(busca, 0);
            return;
        }
        // fecha o teclado para o resultado aparecer (ele cobria a lista)
        ((android.view.inputmethod.InputMethodManager) act.getSystemService(android.content.Context.INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(busca.getWindowToken(), 0);
        busca.clearFocus();
        resultadosBox.addView(texto("Buscando “" + q + "”…", 14, false, TEXTO_2));
        rede.submit(() -> {
            try {
                JSONObject r = chamar("/integracoes/buscar", new JSONObject().put("q", q), 40000);
                JSONArray a = r.optJSONArray("itens");
                act.runOnUiThread(() -> {
                    resultadosBox.removeAllViews();
                    if (a == null || a.length() == 0) { resultadosBox.addView(texto("Nada encontrado para “" + q + "”. Você pode conectar uma ferramenta personalizada.", 14, false, TEXTO_2)); return; }
                    List<View> vs = new ArrayList<>();
                    for (int i = 0; i < a.length(); i++) vs.add(cartaoCatalogo(a.optJSONObject(i), false));
                    resultadosBox.addView(grade(vs, cols()));
                });
            } catch (Exception e) {
                act.runOnUiThread(() -> { resultadosBox.removeAllViews(); resultadosBox.addView(texto("Erro na busca: " + e.getMessage(), 14, false, VERMELHO)); });
            }
        });
    }

    private View cartaoCatalogo(JSONObject o, boolean destaque) {
        LinearLayout k = cartao();
        LinearLayout cab = new LinearLayout(act);
        cab.setGravity(Gravity.CENTER_VERTICAL);
        String nm = o.optString("nome", o.optString("registro"));
        cab.addView(logo(nm, o.optString("registro"), ""));
        cab.addView(texto(nm, 15, true, Color.WHITE), new LinearLayout.LayoutParams(0, -2, 1));
        k.addView(cab);
        String desc = o.optString("descricao");
        if (!desc.isEmpty()) k.addView(texto(curto(desc, 140), 13, false, TEXTO_2));
        LinearLayout baixo = new LinearLayout(act);
        baixo.setBaselineAligned(false);
        baixo.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(-1, -2);
        blp.topMargin = dp(8);
        baixo.addView(selo(o.optString("verificado")));
        baixo.addView(new View(act), new LinearLayout.LayoutParams(0, 1, 1));
        boolean suportado = o.optBoolean("suportado", true);
        if (o.optBoolean("conectada")) baixo.addView(texto("Conectado ✓", 13, true, VERDE));
        else if (!suportado) baixo.addView(texto("Indisponível", 13, false, TEXTO_2));
        else {
            TextView c = acao("Conectar", ROXO, () -> iniciarConexao(o));
            LinearLayout.LayoutParams clp = (LinearLayout.LayoutParams) c.getLayoutParams();
            clp.rightMargin = 0; clp.topMargin = 0;
            baixo.addView(c);
        }
        k.addView(baixo, blp);
        if (!suportado && !o.optString("motivo").isEmpty()) k.addView(texto(o.optString("motivo"), 12, false, TEXTO_2));
        return k;
    }

    private String nomeGota(String id) {
        for (int i = 0; i < gotas.length(); i++) if (gotas.optJSONObject(i).optString("id").equals(id)) return gotas.optJSONObject(i).optString("nome");
        return id;
    }

    private View cartaoConectada(JSONObject o) {
        String id = o.optString("id");
        LinearLayout k = cartao();
        LinearLayout cima = new LinearLayout(act);
        cima.setGravity(Gravity.CENTER_VERTICAL);
        cima.addView(logo(o.optString("nome"), o.optString("registro"), id));
        cima.addView(texto(o.optString("nome"), 16, true, Color.WHITE), new LinearLayout.LayoutParams(0, -2, 1));
        String est = o.optString("estado");
        String rot = est.equals("conectada") ? "Conectada ✓" : est.equals("login") ? "Precisa entrar de novo" : "Erro" + (o.optString("erro").isEmpty() ? "" : ": " + curto(o.optString("erro"), 60));
        cima.addView(texto(rot, 12, true, est.equals("conectada") ? VERDE : VERMELHO));
        k.addView(cima);
        String origem = o.optString("origem").equals("custom") ? "personalizada" : "";
        LinearLayout info = new LinearLayout(act);
        info.setGravity(Gravity.CENTER_VERTICAL);
        if (!o.optString("origem").equals("custom")) info.addView(selo(o.optString("verificado")));
        String linha = (origem.isEmpty() ? "" : origem + " · ") + Ui.qtd(o.optInt("ferramentas"), "ferramenta", "ferramentas");
        TextView tl = texto((o.optString("origem").equals("custom") ? "" : "  ") + linha, 12, false, TEXTO_2);
        info.addView(tl);
        k.addView(info);
        if (!o.optString("resumo").isEmpty()) k.addView(texto(curto(o.optString("resumo"), 80), 12, false, TEXTO_2));

        k.addView(texto(gotas.length() == 1 ? "Permissão da gota" : "Quais gotas usam", 12, true, TEXTO_2));
        JSONObject perm = o.optJSONObject("gotas");
        for (int i = 0; i < gotas.length(); i++) {
            JSONObject g = gotas.optJSONObject(i);
            String gid = g.optString("id");
            String modo = perm == null ? "nao" : perm.optString(gid, "nao");
            if (modo.isEmpty()) modo = "nao";
            k.addView(linhaPermissao(id, gid, g.optString("nome"), modo));
        }

        LinearLayout bts = new LinearLayout(act);
        bts.addView(acao("Testar", Color.WHITE, () -> testar(id, o.optString("nome"))));
        if (!est.equals("conectada")) bts.addView(acao("Entrar de novo", ROXO, () -> relogar(id)));
        bts.addView(acao("Remover", VERMELHO, () -> dialogo().setMessage("Remover a integração “" + o.optString("nome") + "”? As gotas deixam de usar.")
                .setPositiveButton("Remover", (d, w) -> rede.submit(() -> {
                    try { chamar("/integracoes/remover", new JSONObject().put("id", id), 20000); mostrarAviso("Removida: " + o.optString("nome"), false); act.runOnUiThread(this::carregar); }
                    catch (Exception e) { mostrarAviso("Não consegui remover: " + e.getMessage(), true); }
                })).setNegativeButton("Cancelar", null).show()));
        k.addView(bts);
        return k;
    }

    private View linhaPermissao(String id, String gid, String nome, String modo) {
        LinearLayout l = new LinearLayout(act);
        l.setGravity(Gravity.CENTER_VERTICAL);
        l.addView(texto(nome, 14, false, Color.WHITE), new LinearLayout.LayoutParams(dp(90), -2));
        String[][] ops = {{"nao", "Não usa"}, {"ler", "Só lê"}, {"agir", "Lê e age"}};
        List<TextView> chips = new ArrayList<>();
        String[] atual = {modo};
        for (String[] op : ops) {
            TextView t = texto(op[1], 12, true, Color.WHITE);
            t.setPadding(dp(10), dp(5), dp(10), dp(5));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            lp.rightMargin = dp(4);
            chips.add(t);
            l.addView(t, lp);
        }
        Runnable pintar = () -> {
            for (int i = 0; i < ops.length; i++) {
                boolean on = ops[i][0].equals(atual[0]);
                chips.get(i).setBackground(on ? Ui.fundo(act, Ui.ELEVADO, 8) : Ui.contorno(act, 0x00000000, 8));
                chips.get(i).setTextColor(on ? Color.WHITE : TEXTO_2);
            }
        };
        pintar.run();
        for (int i = 0; i < ops.length; i++) {
            String m = ops[i][0];
            chips.get(i).setOnClickListener(v -> {
                if (m.equals(atual[0])) return;
                String antes = atual[0];
                atual[0] = m;
                pintar.run();
                rede.submit(() -> {
                    try {
                        JSONObject r = chamar("/integracoes/permissao", new JSONObject().put("id", id).put("gota", gid).put("modo", m), 20000);
                        if (!r.optBoolean("ok", true)) throw new Exception(r.optString("erro", "recusado"));
                    } catch (Exception e) {
                        act.runOnUiThread(() -> { atual[0] = antes; pintar.run(); });
                        mostrarAviso("Não consegui mudar a permissão: " + e.getMessage(), true);
                    }
                });
            });
        }
        return l;
    }

    private void testar(String id, String nome) {
        mostrarAviso("Testando " + nome + "…", false);
        rede.submit(() -> {
            try {
                JSONObject r = chamar("/integracoes/testar", new JSONObject().put("id", id), 60000);
                act.runOnUiThread(() -> {
                    aviso.setVisibility(View.GONE);
                    StringBuilder s = new StringBuilder();
                    if (r.optBoolean("ok")) {
                        JSONArray f = r.optJSONArray("ferramentas");
                        s.append(f == null ? 0 : f.length()).append(" ferramentas disponíveis:\n\n");
                        for (int i = 0; f != null && i < f.length(); i++) s.append("• ").append(f.optString(i)).append('\n');
                    } else s.append("Falhou: ").append(r.optString("erro", "sem detalhes"));
                    dialogo().setTitle(nome).setMessage(s.toString()).setPositiveButton("Fechar", null).show();
                    carregar();
                });
            } catch (Exception e) { mostrarAviso("Teste falhou: " + e.getMessage(), true); }
        });
    }

    private void relogar(String id) {
        rede.submit(() -> {
            try {
                JSONObject r = chamar("/integracoes/relogar", new JSONObject().put("id", id), 30000);
                String url = r.optString("abrir");
                if (url.isEmpty()) throw new Exception(r.optString("erro", "o servidor não mandou o endereço de login"));
                act.runOnUiThread(() -> abrirLogin(id, url));
            } catch (Exception e) { mostrarAviso("Não consegui iniciar o login: " + e.getMessage(), true); }
        });
    }

    // ---------- conectar ----------

    private void iniciarConexao(JSONObject o) {
        String v = o.optString("verificado");
        if (v.isEmpty()) {
            dialogo().setTitle(o.optString("nome"))
                    .setMessage("Este servidor não é da empresa oficial; seus dados passam por ele. Conectar mesmo assim?")
                    .setPositiveButton("Conectar", (d, w) -> detalhe(o.optString("registro")))
                    .setNegativeButton("Cancelar", null).show();
        } else detalhe(o.optString("registro"));
    }

    private void detalhe(String registro) {
        // sem aviso aqui: o diálogo abre logo em seguida
        rede.submit(() -> {
            try {
                JSONObject r = chamar("/integracoes/detalhe", new JSONObject().put("registro", registro), 40000);
                act.runOnUiThread(() -> { aviso.setVisibility(View.GONE); dialogoConectar(r); });
            } catch (Exception e) { mostrarAviso("Não consegui abrir: " + e.getMessage(), true); }
        });
    }

    /** Checkboxes de gotas + "Permitir agir". Devolve um leitor do JSON de permissões. */
    private java.util.function.Supplier<JSONObject> escolhaGotas(LinearLayout onde) {
        onde.addView(texto(gotas.length() == 1 ? "Quem pode usar" : "Quais gotas podem usar", 13, true, TEXTO_2));
        List<CheckBox> cbs = new ArrayList<>();
        List<String> ids = new ArrayList<>();
        for (int i = 0; i < gotas.length(); i++) {
            JSONObject g = gotas.optJSONObject(i);
            CheckBox c = new CheckBox(act);
            c.setText(g.optString("nome"));
            c.setChecked(true);
            onde.addView(c);
            cbs.add(c);
            ids.add(g.optString("id"));
        }
        CheckBox agir = new CheckBox(act);
        agir.setText("Permitir agir (não só ler)");
        agir.setChecked(false);
        onde.addView(agir);
        onde.addView(texto("Mesmo podendo agir, a gota pede o seu “sim” antes de mudar algo no app.", 12, false, TEXTO_2));
        return () -> {
            JSONObject p = new JSONObject();
            try { for (int i = 0; i < cbs.size(); i++) if (cbs.get(i).isChecked()) p.put(ids.get(i), agir.isChecked() ? "agir" : "ler"); } catch (Exception ignored) {}
            return p;
        };
    }

    private LinearLayout corpoDialogo() {
        LinearLayout l = caixa();
        l.setPadding(dp(22), dp(8), dp(22), dp(4));
        return l;
    }

    private ScrollView rolar(View v) {
        ScrollView s = new ScrollView(act);
        s.addView(v);
        return s;
    }

    private void dialogoConectar(JSONObject d) {
        LinearLayout l = corpoDialogo();
        String desc = d.optString("descricao");
        if (!desc.isEmpty()) l.addView(texto(curto(desc, 300), 13, false, TEXTO_2));
        String login = d.optString("login");
        if (login.equals("oauth")) l.addView(texto("Ao conectar, abre a página de login do app no navegador.", 13, false, TEXTO_2));
        JSONArray campos = d.optJSONArray("campos");
        List<EditText> eds = new ArrayList<>();
        List<JSONObject> defs = new ArrayList<>();
        for (int i = 0; campos != null && i < campos.length(); i++) {
            JSONObject c = campos.optJSONObject(i);
            l.addView(texto(c.optString("rotulo", c.optString("chave")) + (c.optBoolean("obrigatorio") ? " *" : ""), 14, true, Color.WHITE));
            if (!c.optString("descricao").isEmpty()) {
                TextView dt = texto(c.optString("descricao"), 12, false, TEXTO_2);
                dt.setAutoLinkMask(android.text.util.Linkify.WEB_URLS);   // link para criar o token fica clicável
                dt.setLinkTextColor(0xFF8AB4F8);
                dt.setText(c.optString("descricao"));
                l.addView(dt);
            }
            EditText e = new EditText(act);
            e.setSingleLine(true);
            if (c.optBoolean("segredo")) e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
            l.addView(e);
            eds.add(e);
            defs.add(c);
        }
        java.util.function.Supplier<JSONObject> perm = escolhaGotas(l);
        AlertDialog dlg = dialogo().setTitle("Conectar " + d.optString("nome", d.optString("registro")))
                .setView(rolar(l)).setPositiveButton("Conectar", null).setNegativeButton("Cancelar", null).create();
        dlg.setOnShowListener(x -> dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            JSONObject valores = new JSONObject();
            try {
                for (int i = 0; i < eds.size(); i++) {
                    String val = eds.get(i).getText().toString().trim();
                    if (val.isEmpty() && defs.get(i).optBoolean("obrigatorio")) { eds.get(i).setError("Obrigatório"); return; }
                    if (!val.isEmpty()) valores.put(defs.get(i).optString("chave"), val);
                }
                JSONObject corpo = new JSONObject().put("registro", d.optString("registro")).put("valores", valores).put("gotas", perm.get());
                dlg.dismiss();
                enviarConexao(corpo, d.optString("nome", d.optString("registro")));
            } catch (Exception ignored) {}
        }));
        dlg.show();
    }

    private void personalizada() {
        LinearLayout l = corpoDialogo();
        l.addView(texto("Conecte um servidor MCP que não está no catálogo: um endereço (URL) ou um comando que roda no Linux da Gota, aqui no aparelho.", 13, false, TEXTO_2));
        EditText nome = campo(l, "Nome", "Ex.: Minha API", false);
        RadioGroup tipo = new RadioGroup(act);
        tipo.setOrientation(RadioGroup.HORIZONTAL);
        RadioButton rUrl = new RadioButton(act);
        rUrl.setText("Endereço MCP (URL)");
        rUrl.setId(View.generateViewId());
        RadioButton rCmd = new RadioButton(act);
        rCmd.setText("Comando local");
        rCmd.setId(View.generateViewId());
        tipo.addView(rUrl);
        tipo.addView(rCmd);
        rUrl.setChecked(true);
        l.addView(tipo);

        LinearLayout pUrl = caixa();
        EditText url = campo(pUrl, "Endereço", "https://exemplo.com/mcp", false);
        url.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        EditText cabNome = campo(pUrl, "Nome do cabeçalho (opcional)", "Authorization", false);
        cabNome.setText("Authorization");
        EditText cabValor = campo(pUrl, "Chave / valor do cabeçalho (opcional)", "Bearer sk-… (deixe vazio se o app pede login)", true);
        l.addView(pUrl);

        LinearLayout pCmd = caixa();
        EditText cmd = campo(pCmd, "Comando", "npx -y @empresa/mcp-server", false);
        EditText env = campo(pCmd, "Variáveis de ambiente (opcional, uma por linha)", "API_KEY=…", false);
        env.setSingleLine(false);
        env.setMinLines(3);
        env.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
        pCmd.setVisibility(View.GONE);
        l.addView(pCmd);
        tipo.setOnCheckedChangeListener((g, id) -> {
            boolean u = id == rUrl.getId();
            pUrl.setVisibility(u ? View.VISIBLE : View.GONE);
            pCmd.setVisibility(u ? View.GONE : View.VISIBLE);
        });
        java.util.function.Supplier<JSONObject> perm = escolhaGotas(l);
        AlertDialog dlg = dialogo().setTitle("Ferramenta personalizada").setView(rolar(l))
                .setPositiveButton("Conectar", null).setNegativeButton("Cancelar", null).create();
        dlg.setOnShowListener(x -> dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String n = nome.getText().toString().trim();
            if (n.isEmpty()) { nome.setError("Dê um nome"); return; }
            JSONObject c = new JSONObject();
            try {
                c.put("nome", n);
                if (rUrl.isChecked()) {
                    String u = url.getText().toString().trim();
                    if (!u.startsWith("http")) { url.setError("Use um endereço http(s)://"); return; }
                    c.put("url", u);
                    String cv = cabValor.getText().toString().trim();
                    if (!cv.isEmpty()) {
                        String cn = cabNome.getText().toString().trim();
                        c.put("cabecalho_nome", cn.isEmpty() ? "Authorization" : cn);
                        c.put("cabecalho_valor", cv);
                    }
                } else {
                    String k = cmd.getText().toString().trim();
                    if (k.isEmpty()) { cmd.setError("Informe o comando"); return; }
                    c.put("comando", k);
                    c.put("env", env.getText().toString());
                }
                JSONObject corpo = new JSONObject().put("custom", c).put("gotas", perm.get());
                dlg.dismiss();
                enviarConexao(corpo, n);
            } catch (Exception ignored) {}
        }));
        dlg.show();
    }

    private EditText campo(LinearLayout onde, String rotulo, String dica, boolean segredo) {
        onde.addView(texto(rotulo, 14, true, Color.WHITE));
        EditText e = new EditText(act);
        e.setHint(dica);
        e.setSingleLine(true);
        if (segredo) e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        onde.addView(e);
        return e;
    }

    private void enviarConexao(JSONObject corpo, String nome) {
        mostrarAviso("Conectando " + nome + "…", false);
        rede.submit(() -> {
            try {
                JSONObject r = chamar("/integracoes/conectar", corpo, 90000);
                if (!r.optString("erro").isEmpty()) throw new Exception(r.optString("erro"));
                String url = r.optString("abrir");
                if (r.optString("estado").equals("login") && !url.isEmpty()) act.runOnUiThread(() -> abrirLogin(r.optString("id"), url));
                else { mostrarAviso("✓ " + nome + " conectado.", false); act.runOnUiThread(this::carregar); }
            } catch (Exception e) { mostrarAviso("Não consegui conectar " + nome + ": " + e.getMessage(), true); }
        });
    }

    private void abrirLogin(String id, String url) {
        esperandoLogin = id;
        esperaAte = System.currentTimeMillis() + 5 * 60 * 1000;
        FloatService.garantir(act);   // o serviço da Gota mantém o cérebro acordado enquanto você está no navegador
        mostrarAviso("Faça o login no navegador; quando aparecer “Pode fechar esta aba”, volte aqui."
                + (FloatService.rodando ? "" : " Dica: deixe as gotas ligadas durante o login, senão o Android pode pausar a Gota."), false);
        try { act.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); }
        catch (Exception e) { mostrarAviso("Não consegui abrir o navegador: " + e.getMessage(), true); esperandoLogin = null; return; }
        acompanhar();
    }

    /** Pergunta ao cérebro a cada 2 s se o login terminou (até 5 min). */
    private void acompanhar() {
        String id = esperandoLogin;
        if (id == null) return;
        if (System.currentTimeMillis() > esperaAte) { esperandoLogin = null; mostrarAviso("O login não terminou a tempo. Toque em “Entrar de novo” para tentar outra vez.", true); return; }
        rede.submit(() -> {
            try {
                JSONObject r = chamar("/integracoes/status", new JSONObject().put("id", id), 15000);
                String e = r.optString("estado");
                if (e.equals("conectada")) {
                    esperandoLogin = null;
                    mostrarAviso("✓ Conectado! " + (r.optInt("ferramentas") == 1 ? "1 ferramenta disponível." : r.optInt("ferramentas") + " ferramentas disponíveis."), false);
                    act.runOnUiThread(this::carregar);
                    return;
                }
                if (e.equals("erro")) {
                    esperandoLogin = null;
                    mostrarAviso("O login falhou: " + r.optString("erro", "sem detalhes"), true);
                    act.runOnUiThread(this::carregar);
                    return;
                }
            } catch (Exception ignored) {}
            h.postDelayed(this::acompanharSeVivo, 2000);
        });
    }

    private void acompanharSeVivo() { if (esperandoLogin != null) acompanhar(); }
}

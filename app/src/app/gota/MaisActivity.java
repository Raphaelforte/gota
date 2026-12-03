package app.gota;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.ArrayAdapter;
import android.widget.TextView;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * "Mais": as telas novas do cérebro no celular — Tópicos (tarefas delegadas), Fluxos, Uso, Biblioteca e CRM.
 * Tudo vai por /servidores/op para o servidor escolhido no topo (este celular ou outro servidor da conta).
 * A edição detalhada de fluxos e do CRM fica na janela do computador / Gota na web.
 */
public class MaisActivity extends Activity {
    private static final int FUNDO = 0xFF171719, CARTAO = 0xFF212124, CARTAO_2 = 0xFF29292D, TEXTO_2 = 0xFF8E8E95, VERDE = 0xFF86EFAC,
            VERMELHO = 0xFFFCA5A5, AMARELO = 0xFFFDE68A, LARANJA = 0xFFFDBA74, AZUL = 0xFF93C5FD, ROXO = 0xFF818CF8;
    private static final String ANTIGO = "O cérebro desse servidor é de uma versão antiga e ainda não tem esta tela. Atualize a Gota lá e tente de novo.";
    private static final String[][] ABAS = {{"topicos", "Tópicos"}, {"fluxos", "Fluxos"}, {"uso", "Uso"}, {"biblioteca", "Biblioteca"}, {"crm", "CRM"}};
    private static final Pattern MARCAS = Pattern.compile("\\[\\[(gota|op[çc][õo]es):.*?\\]\\]", Pattern.DOTALL | Pattern.CASE_INSENSITIVE);
    private static final Pattern OPCOES = Pattern.compile("\\[\\[op[çc][õo]es:(.*?)\\]\\]", Pattern.DOTALL | Pattern.CASE_INSENSITIVE);

    private LinearLayout lista, seletor, abasView, corpo;
    private TextView aviso;
    private String aba = "topicos", serv = "local", topicoAberto = null;
    private String bibTipo = "", bibBusca = "";
    private JSONArray servidores = new JSONArray();   // servidores v2 (Local + online) de /servidores
    private int geracao = 0;   // descarta respostas de uma aba/servidor que a pessoa já deixou
    private final android.os.Handler h = new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable atualizarTopico = () -> { if (topicoAberto != null && !isFinishing()) abrirTopico(topicoAberto, false); };

    private int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }
    private AlertDialog.Builder dialogo() { return new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert); }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (b != null) { aba = b.getString("aba", aba); serv = b.getString("serv", serv); }
        else if (getIntent().getStringExtra("aba") != null) aba = getIntent().getStringExtra("aba");
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(FUNDO);
        lista = new LinearLayout(this);
        lista.setOrientation(LinearLayout.VERTICAL);
        lista.setPadding(dp(18), dp(24), dp(18), dp(40));
        FrameLayout centro = new FrameLayout(this);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(Math.min(dp(640), getResources().getDisplayMetrics().widthPixels), -2);
        lp.gravity = Gravity.CENTER_HORIZONTAL;
        centro.addView(lista, lp);
        sv.addView(centro);
        sv.setOnApplyWindowInsetsListener((v, ins) -> {
            android.graphics.Insets bs = ins.getInsets(android.view.WindowInsets.Type.systemBars() | android.view.WindowInsets.Type.ime());
            v.setPadding(bs.left, bs.top, bs.right, bs.bottom);
            return android.view.WindowInsets.CONSUMED;
        });
        setContentView(sv);

        LinearLayout topo = new LinearLayout(this);
        topo.setGravity(Gravity.CENTER_VERTICAL);
        topo.addView(new GotaView(this, true), new LinearLayout.LayoutParams(dp(52), dp(52)));
        LinearLayout t = new LinearLayout(this);
        t.setOrientation(LinearLayout.VERTICAL);
        t.setPadding(dp(12), 0, 0, 0);
        t.addView(texto("✨ Mais", 24, true, Color.WHITE));
        t.addView(texto("Tópicos, fluxos, uso, biblioteca e clientes.", 14, false, TEXTO_2));
        topo.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
        lista.addView(topo);

        seletor = new LinearLayout(this);
        lista.addView(rolavel(seletor), margemTopo(-1, dp(12)));
        abasView = new LinearLayout(this);
        lista.addView(rolavel(abasView), margemTopo(-1, dp(8)));

        aviso = texto("", 14, false, VERDE);
        aviso.setVisibility(View.GONE);
        aviso.setBackground(fundo(CARTAO, 12));
        aviso.setPadding(dp(14), dp(10), dp(14), dp(10));
        lista.addView(aviso, margemTopo(-1, dp(10)));

        corpo = new LinearLayout(this);
        corpo.setOrientation(LinearLayout.VERTICAL);
        lista.addView(corpo);

        if (!Linux.pronto(this)) {
            corpo.addView(texto("A Gota ainda está terminando de se instalar. Abra o app da Gota, espere terminar e volte aqui.", 15, false, Color.WHITE));
            return;
        }
        desenharSeletor();
        desenharAbas();
        carregarServidores();
        carregarAba();
    }

    @Override
    protected void onSaveInstanceState(Bundle s) {
        super.onSaveInstanceState(s);
        s.putString("aba", aba);
        s.putString("serv", serv);
    }

    @Override
    protected void onDestroy() { super.onDestroy(); h.removeCallbacksAndMessages(null); }

    @Override
    public void onBackPressed() {
        if (topicoAberto != null) { topicoAberto = null; h.removeCallbacks(atualizarTopico); carregarAba(); return; }
        super.onBackPressed();
    }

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
        t.setAllCaps(true);
        t.setLetterSpacing(0.08f);
        t.setPadding(dp(4), dp(20), 0, dp(4));
        return t;
    }

    private GradientDrawable fundo(int cor, float raio) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(cor);
        g.setCornerRadius(dp(raio));
        return g;
    }

    private LinearLayout.LayoutParams margemTopo(int largura, int topo) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(largura, -2);
        lp.topMargin = topo;
        return lp;
    }

    private HorizontalScrollView rolavel(LinearLayout dentro) {
        HorizontalScrollView r = new HorizontalScrollView(this);
        r.setHorizontalScrollBarEnabled(false);
        r.addView(dentro, new FrameLayout.LayoutParams(-2, -2));
        return r;
    }

    private TextView pilula(String s, boolean ativo, Runnable r) {
        TextView t = texto(s, 13, ativo, ativo ? Color.WHITE : TEXTO_2);
        t.setSingleLine(true);
        t.setBackground(fundo(ativo ? 0xFF6D5EF0 : CARTAO, 18));
        t.setPadding(dp(12), dp(8), dp(12), dp(8));
        t.setOnClickListener(v -> r.run());
        return t;
    }

    private void porPilula(LinearLayout l, TextView t) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.rightMargin = dp(6);
        l.addView(t, lp);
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
        } else g = fundo(CARTAO_2, 24);
        bt.setBackground(g);
        bt.setStateListAnimator(null);
        bt.setOnClickListener(v -> acao.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, dp(48));
        lp.topMargin = dp(10);
        bt.setLayoutParams(lp);
        return bt;
    }

    private TextView acao(String s, int cor, Runnable r) {
        TextView t = texto(s, 13, true, cor);
        t.setBackground(fundo(CARTAO_2, 14));
        t.setPadding(dp(12), dp(6), dp(12), dp(6));
        t.setOnClickListener(v -> r.run());
        return t;
    }

    private LinearLayout linhaAcoes(View... vs) {
        LinearLayout l = new LinearLayout(this);
        l.setPadding(0, dp(8), 0, 0);
        for (View v : vs) {
            if (v == null) continue;
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            lp.rightMargin = dp(8);
            l.addView(v, lp);
        }
        return l;
    }

    private LinearLayout cartao() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setBackground(fundo(CARTAO, 14));
        l.setPadding(dp(14), dp(10), dp(14), dp(12));
        l.setLayoutParams(margemTopo(-1, dp(8)));
        return l;
    }

    private EditText campo(String dica, boolean multilinha) {
        EditText e = new EditText(this);
        e.setHint(dica);
        e.setTextColor(Color.WHITE);
        e.setHintTextColor(TEXTO_2);
        e.setTextSize(15);
        e.setBackground(fundo(CARTAO_2, 14));
        e.setPadding(dp(14), dp(10), dp(14), dp(10));
        if (multilinha) {
            e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
            e.setMinLines(3);
            e.setGravity(Gravity.TOP);
        } else {
            e.setSingleLine(true);
            e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        }
        e.setLayoutParams(margemTopo(-1, dp(8)));
        return e;
    }

    private LinearLayout caixaDialogo(View... vs) {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(dp(20), dp(8), dp(20), 0);
        for (View v : vs) if (v != null) l.addView(v);
        return l;
    }

    private void mostrarAviso(String s, boolean ruim) {
        runOnUiThread(() -> {
            aviso.setText(s);
            aviso.setTextColor(ruim ? VERMELHO : VERDE);
            aviso.setVisibility(s == null || s.isEmpty() ? View.GONE : View.VISIBLE);
        });
    }

    private void carregando() {
        corpo.removeAllViews();
        corpo.addView(texto("Carregando…", 14, false, TEXTO_2), margemTopo(-1, dp(14)));
    }

    private static String amigavel(String erro) {
        if (erro == null || erro.isEmpty()) return "Algo deu errado. Tente de novo.";
        String e = erro.toLowerCase(Locale.ROOT);
        if (e.contains("não encontrado") && !e.contains("tópico") && !e.contains("fluxo") || e.contains("operação desconhecida")
                || e.contains("erro 404")) return ANTIGO;
        return erro;
    }

    private static String semMarcas(String s) { return MARCAS.matcher(s == null ? "" : s).replaceAll("").trim(); }

    private static String curto(String s, int n) { s = s == null ? "" : s.replace('\n', ' ').trim(); return s.length() > n ? s.substring(0, n - 1) + "…" : s; }

    private static String quando(double seg) {
        if (seg <= 0) return "";
        long s = Math.max(0, System.currentTimeMillis() / 1000 - (long) seg);
        if (s < 60) return "agora";
        if (s < 3600) return "há " + s / 60 + " min";
        if (s < 86400) return "há " + s / 3600 + " h";
        return new java.text.SimpleDateFormat("dd/MM HH:mm", new Locale("pt", "BR")).format(new java.util.Date((long) (seg * 1000)));
    }

    private static String reais(double v) {
        return java.text.NumberFormat.getCurrencyInstance(new Locale("pt", "BR")).format(v);
    }

    private static String tamanho(long b) {
        if (b < 1024) return b + " B";
        if (b < 1024 * 1024) return (b / 1024) + " KB";
        return String.format(Locale.ROOT, "%.1f MB", b / 1048576.0).replace('.', ',');
    }

    // ---------- conversa com o cérebro ----------

    private interface Resposta { void usar(JSONObject r); }

    /** Chama uma operação no servidor escolhido (fora da thread principal); erro vira exceção com texto amigável. */
    private JSONObject op(String nome, JSONObject args, int tempo) throws Exception {
        JSONObject r = Cerebro.chamar(this, "/servidores/op", new JSONObject().put("servidor", serv).put("op", nome)
                .put("args", args == null ? new JSONObject() : args), tempo, null);
        String erro = r.optString("erro");
        if (!erro.isEmpty()) throw new Exception(amigavel(erro));
        return r;
    }

    /** Busca e entrega na tela (só se a pessoa ainda estiver na mesma aba/servidor). */
    private void buscar(String nome, JSONObject args, int tempo, Resposta ok) {
        int g = geracao;
        new Thread(() -> {
            try {
                JSONObject r = op(nome, args, tempo);
                runOnUiThread(() -> { if (g == geracao && !isFinishing()) ok.usar(r); });
            } catch (Exception e) {
                String m = amigavel(e.getMessage());
                runOnUiThread(() -> {
                    if (g != geracao || isFinishing()) return;
                    corpo.removeAllViews();
                    corpo.addView(texto("⚠️ " + m, 14, false, AMARELO), margemTopo(-1, dp(14)));
                    corpo.addView(botao("Tentar de novo", false, this::carregarAba));
                });
            }
        }).start();
    }

    private interface Trabalho { JSONObject rodar() throws Exception; }

    /** Ação (criar, rodar, apagar…): mostra o aviso e depois recarrega a aba. */
    private void fazer(String esperando, String pronto, Trabalho t, Resposta depois) {
        if (esperando != null) mostrarAviso(esperando, false);
        new Thread(() -> {
            try {
                JSONObject r = t.rodar();
                mostrarAviso(pronto == null ? "" : pronto, false);
                runOnUiThread(() -> { if (!isFinishing()) { if (depois != null) depois.usar(r); else carregarAba(); } });
            } catch (Exception e) { mostrarAviso("⚠️ " + amigavel(e.getMessage()), true); }
        }).start();
    }

    // ---------- servidor e abas ----------

    private void carregarServidores() {
        new Thread(() -> {
            JSONArray out = new JSONArray();
            try {
                JSONObject r = Cerebro.chamar(this, "/servidores", new JSONObject(), 30_000, null);
                JSONArray l = r.optJSONArray("servidores");
                for (int i = 0; l != null && i < l.length(); i++) {
                    JSONObject s = l.optJSONObject(i);
                    if (s == null) continue;
                    boolean local = s.optString("id").equals("local");
                    if (s.optInt("v", 1) >= 2 && !s.optBoolean("trancado") && (local || s.optBoolean("online"))) out.put(s);
                }
            } catch (Exception ignored) {}
            runOnUiThread(() -> { servidores = out; desenharSeletor(); });
        }).start();
    }

    private JSONObject servidorAtual() {
        for (int i = 0; i < servidores.length(); i++) {
            JSONObject s = servidores.optJSONObject(i);
            if (s != null && s.optString("id").equals(serv)) return s;
        }
        return null;
    }

    private void desenharSeletor() {
        seletor.removeAllViews();
        if (servidores.length() < 2) {   // só este celular: nem mostra o seletor
            seletor.setVisibility(View.GONE);
            return;
        }
        seletor.setVisibility(View.VISIBLE);
        for (int i = 0; i < servidores.length(); i++) {
            JSONObject s = servidores.optJSONObject(i);
            String id = s.optString("id");
            JSONObject info = s.optJSONObject("servidor");
            String p = info != null ? info.optString("plataforma") : "";
            String ic = p.equals("vps") ? "☁️" : p.equals("android") || p.isEmpty() ? "📱" : "💻";
            String nome = id.equals("local") ? "Este celular" : s.optString("nome", "Servidor");
            porPilula(seletor, pilula(ic + " " + nome, id.equals(serv), () -> {
                if (id.equals(serv)) return;
                serv = id;
                topicoAberto = null;
                mostrarAviso("", false);
                desenharSeletor();
                carregarAba();
            }));
        }
    }

    private void desenharAbas() {
        abasView.removeAllViews();
        for (String[] a : ABAS) porPilula(abasView, pilula(a[1], a[0].equals(aba), () -> {
            if (a[0].equals(aba) && topicoAberto == null) return;
            aba = a[0];
            topicoAberto = null;
            mostrarAviso("", false);
            desenharAbas();
            carregarAba();
        }));
    }

    private void carregarAba() {
        geracao++;
        h.removeCallbacks(atualizarTopico);
        carregando();
        switch (aba) {
            case "fluxos": buscar("fluxos", null, 75_000, this::desenharFluxos); break;
            case "uso": carregarUso(); break;
            case "biblioteca": buscar("biblioteca", bibArgs(), 75_000, this::desenharBiblioteca); break;
            case "crm": buscar("crm", null, 75_000, this::desenharCrm); break;
            default: buscar("topicos", null, 75_000, this::desenharTopicos);
        }
    }

    /** Gotas do servidor escolhido (para criar tópico/fluxo): vêm na lista de servidores. */
    private List<String[]> gotasDoServidor() {
        List<String[]> l = new ArrayList<>();
        JSONObject s = servidorAtual();
        JSONArray gs = s == null ? null : s.optJSONArray("gotas");
        for (int i = 0; gs != null && i < gs.length(); i++) {
            JSONObject g = gs.optJSONObject(i);
            if (g != null) l.add(new String[]{g.optString("id"), g.optString("nome", g.optString("id"))});
        }
        if (l.isEmpty()) l.add(new String[]{"gota", "Gota"});
        return l;
    }

    private Spinner escolhaDeGota(List<String[]> gs) {
        List<String> nomes = new ArrayList<>();
        for (String[] g : gs) nomes.add("💧 " + g[1]);
        Spinner sp = new Spinner(this);
        ArrayAdapter<String> ad = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, nomes);
        ad.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        sp.setAdapter(ad);
        sp.setBackground(fundo(CARTAO_2, 14));
        sp.setLayoutParams(margemTopo(-1, dp(8)));
        return sp;
    }

    // ---------- Tópicos ----------

    private static final String[][] GRUPOS = {{"precisa erro", "🙋 Precisa de você"}, {"trabalhando", "⏳ Trabalhando"},
            {"espera", "🕒 Em espera"}, {"pronto", "✅ Pronto"}, {"concluido", "📦 Concluído"}};

    private static String nomeEstado(String e) {
        switch (e) {
            case "precisa": return "precisa de você";
            case "erro": return "deu erro";
            case "trabalhando": return "trabalhando…";
            case "espera": return "na fila";
            case "pronto": return "pronto";
            case "concluido": return "concluído";
            default: return e;
        }
    }

    private static int corEstado(String e) {
        switch (e) {
            case "precisa": return LARANJA;
            case "erro": return VERMELHO;
            case "trabalhando": return AZUL;
            case "pronto": return VERDE;
            default: return TEXTO_2;
        }
    }

    private void desenharTopicos(JSONObject r) {
        corpo.removeAllViews();
        corpo.addView(texto("Delegue uma tarefa e volte depois para a resposta. Cada tópico roda numa conversa separada da gota.", 13, false, TEXTO_2), margemTopo(-1, dp(10)));
        corpo.addView(botao("+  Novo tópico", true, this::novoTopico));
        JSONArray l = r.optJSONArray("topicos");
        if (l == null || l.length() == 0) {
            corpo.addView(texto("Nenhum tópico ainda. Ex.: \"pesquise 3 opções de notebook até R$ 4 mil e compare\".", 14, false, TEXTO_2), margemTopo(-1, dp(14)));
            return;
        }
        boolean algumTrabalhando = false;
        for (String[] g : GRUPOS) {
            List<JSONObject> doGrupo = new ArrayList<>();
            for (int i = 0; i < l.length(); i++) {
                JSONObject t = l.optJSONObject(i);
                if (t != null && (" " + g[0] + " ").contains(" " + t.optString("estado") + " ")) doGrupo.add(t);
            }
            if (doGrupo.isEmpty()) continue;
            corpo.addView(titulo(g[1] + " (" + doGrupo.size() + ")"));
            for (JSONObject t : doGrupo) {
                String est = t.optString("estado");
                if (est.equals("trabalhando") || est.equals("espera")) algumTrabalhando = true;
                LinearLayout k = cartao();
                k.addView(texto((t.optBoolean("lido", true) ? "" : "● ") + t.optString("titulo", "Tópico"), 15, true, Color.WHITE));
                k.addView(texto("💧 " + t.optString("gota_nome", t.optString("gota")) + " · " + nomeEstado(est) + " · " + quando(t.optDouble("atualizado", 0)),
                        12, false, corEstado(est)));
                String ult = est.equals("trabalhando") ? "⏳ trabalhando…" : est.equals("espera") ? "🕒 na fila" : t.optString("ultima");
                if (!ult.isEmpty()) k.addView(texto(curto(semMarcas(ult), 140), 13, false, TEXTO_2));
                String id = t.optString("id");
                k.setOnClickListener(v -> abrirTopico(id, true));
                corpo.addView(k);
            }
        }
        // enquanto alguma gota trabalha, atualiza a lista sozinha
        if (algumTrabalhando) {
            int g = geracao;
            h.postDelayed(() -> { if (g == geracao && topicoAberto == null && aba.equals("topicos")) { geracao++; buscar("topicos", null, 75_000, this::desenharTopicos); } }, 8000);   // sem piscar "Carregando…"
        }
    }

    private void novoTopico() {
        List<String[]> gs = gotasDoServidor();
        Spinner sp = escolhaDeGota(gs);
        EditText txt = campo("O que a gota deve fazer?", true);
        dialogo().setTitle("Novo tópico")
                .setView(caixaDialogo(texto("Gota", 13, false, TEXTO_2), sp, txt))
                .setPositiveButton("Delegar", (d, w) -> {
                    String t = txt.getText().toString().trim();
                    if (t.isEmpty()) { Toast.makeText(this, "Escreva o que a gota deve fazer.", Toast.LENGTH_SHORT).show(); return; }
                    String gid = gs.get(Math.max(0, sp.getSelectedItemPosition()))[0];
                    fazer("Delegando…", "✓ Tópico criado. A gota já começou.", () ->
                            op("topico_criar", new JSONObject().put("gota", gid).put("texto", t), 75_000), null);
                })
                .setNegativeButton("Cancelar", null).show();
    }

    private void abrirTopico(String id, boolean mostrarCarregando) {
        topicoAberto = id;
        h.removeCallbacks(atualizarTopico);
        if (mostrarCarregando) { geracao++; carregando(); }
        int g = geracao;
        new Thread(() -> {
            try {
                JSONObject r = op("topico", new JSONObject().put("id", id), 75_000);
                runOnUiThread(() -> { if (g == geracao && id.equals(topicoAberto) && !isFinishing()) desenharTopico(r.optJSONObject("topico")); });
            } catch (Exception e) {
                String m = amigavel(e.getMessage());
                runOnUiThread(() -> {
                    if (g != geracao || !id.equals(topicoAberto)) return;
                    if (mostrarCarregando) {
                        corpo.removeAllViews();
                        corpo.addView(acao("‹ Tópicos", ROXO, () -> { topicoAberto = null; carregarAba(); }), margemTopo(-2, dp(12)));
                        corpo.addView(texto("⚠️ " + m, 14, false, AMARELO));
                    } else h.postDelayed(atualizarTopico, 6000);
                });
            }
        }).start();
    }

    private void desenharTopico(JSONObject t) {
        if (t == null) { topicoAberto = null; carregarAba(); return; }
        String id = t.optString("id"), est = t.optString("estado");
        boolean ocupado = est.equals("trabalhando") || est.equals("espera");
        corpo.removeAllViews();
        corpo.addView(acao("‹ Tópicos", ROXO, () -> { topicoAberto = null; carregarAba(); }), margemTopo(-2, dp(12)));
        corpo.addView(texto(t.optString("titulo", "Tópico"), 19, true, Color.WHITE), margemTopo(-1, dp(8)));
        corpo.addView(texto("💧 " + t.optString("gota") + " · " + nomeEstado(est), 13, false, corEstado(est)));

        JSONArray ms = t.optJSONArray("mensagens");
        List<String> opcoes = new ArrayList<>();
        for (int i = 0; ms != null && i < ms.length(); i++) {
            JSONObject m = ms.optJSONObject(i);
            if (m == null) continue;
            String de = m.optString("de"), txt = m.optString("texto");
            boolean eu = de.equals("eu"), sistema = de.equals("sistema");
            TextView b = texto(semMarcas(txt), 14, false, sistema ? TEXTO_2 : m.optBoolean("erro") ? VERMELHO : Color.WHITE);
            b.setTextIsSelectable(true);
            b.setBackground(fundo(eu ? 0xFF312E81 : CARTAO, 14));
            b.setPadding(dp(12), dp(8), dp(12), dp(8));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            lp.topMargin = dp(8);
            lp.gravity = eu ? Gravity.END : Gravity.START;
            if (eu) lp.leftMargin = dp(40); else lp.rightMargin = dp(24);
            corpo.addView(b, lp);
            if (i == ms.length() - 1 && de.equals("ela")) {   // botões que a gota ofereceu no fim da última resposta
                Matcher mt = OPCOES.matcher(txt);
                String ultimo = null;
                while (mt.find()) ultimo = mt.group(1);
                if (ultimo != null) for (String o : ultimo.split("\\|")) if (!o.trim().isEmpty()) opcoes.add(o.trim());
            }
        }
        if (ocupado) {
            corpo.addView(texto(est.equals("espera") ? "🕒 Na fila: começa quando outro tópico terminar." : "⏳ Trabalhando…", 14, false, AZUL), margemTopo(-1, dp(10)));
            h.postDelayed(atualizarTopico, 4000);
        } else {
            if (!opcoes.isEmpty()) {
                LinearLayout ops = new LinearLayout(this);
                for (String o : opcoes) porPilula(ops, pilula(o, false, () -> responderTopico(id, o)));
                corpo.addView(rolavel(ops), margemTopo(-1, dp(10)));
            }
            EditText resp = campo("Responder…", true);
            resp.setMinLines(2);
            corpo.addView(resp);
            corpo.addView(botao("Enviar", true, () -> {
                String s = resp.getText().toString().trim();
                if (!s.isEmpty()) responderTopico(id, s);
            }));
        }
        corpo.addView(linhaAcoes(
                est.equals("concluido") ? null : acao("✓ Concluir", VERDE, () -> fazer(null, "✓ Tópico concluído.", () ->
                        op("topico_concluir", new JSONObject().put("id", id), 75_000), r -> { topicoAberto = null; carregarAba(); })),
                ocupado ? acao("■ Parar", AMARELO, () -> fazer("Parando…", "", () ->
                        op("topico_parar", new JSONObject().put("id", id), 75_000), r -> abrirTopico(id, false))) : null,
                acao("Apagar", VERMELHO, () -> dialogo().setTitle("Apagar este tópico?")
                        .setMessage("A conversa dele some de vez.")
                        .setPositiveButton("Apagar", (d, w) -> fazer(null, "Tópico apagado.", () ->
                                op("topico_apagar", new JSONObject().put("id", id), 75_000), r -> { topicoAberto = null; carregarAba(); }))
                        .setNegativeButton("Cancelar", null).show())));
    }

    private void responderTopico(String id, String texto) {
        fazer("Enviando…", "", () -> op("topico_responder", new JSONObject().put("id", id).put("texto", texto), 75_000),
                r -> abrirTopico(id, false));
    }

    // ---------- Fluxos ----------

    private static final String[] DIAS = {"Seg", "Ter", "Qua", "Qui", "Sex", "Sáb", "Dom"};

    private static String iconeEtapa(String tipo) {
        switch (tipo) {
            case "gota": return "💧";
            case "aprovacao": return "✋";
            case "web": return "🌐";
            case "condicao": return "🔀";
            case "imagem": return "🖼️";
            case "avisar": return "🔔";
            default: return "•";
        }
    }

    private static String gatilho(JSONObject g) {
        if (g == null) return "▶ quando você mandar";
        switch (g.optString("tipo")) {
            case "horario": {
                JSONArray d = g.optJSONArray("dias");
                StringBuilder s = new StringBuilder();
                for (int i = 0; d != null && i < d.length(); i++) s.append(i > 0 ? "," : "").append(d.optInt(i));
                String dias = d == null || d.length() == 7 ? "todo dia" : s.toString().equals("0,1,2,3,4") ? "dias úteis" : "";
                if (dias.isEmpty()) {
                    StringBuilder n = new StringBuilder();
                    for (int i = 0; i < d.length(); i++) { int x = d.optInt(i); if (x >= 0 && x < 7) n.append(n.length() > 0 ? ", " : "").append(DIAS[x]); }
                    dias = n.toString();
                }
                return "⏰ " + g.optString("hora") + " · " + dias;
            }
            case "mensal":
                return "📅 todo dia " + g.optInt("dia", 1) + " · " + g.optString("hora");
            case "intervalo": {
                int m = g.optInt("minutos", 60);
                return "🔁 a cada " + (m % 60 == 0 ? (m / 60) + " h" : m + " min");
            }
            default: return "▶ quando você mandar";
        }
    }

    private static String etapas(JSONArray es) {
        if (es == null || es.length() == 0) return "sem etapas ainda";
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < es.length(); i++) s.append(i > 0 ? " → " : "").append(iconeEtapa(es.optJSONObject(i) == null ? "" : es.optJSONObject(i).optString("tipo")));
        return s.toString();
    }

    private static String nomeExecucao(String e) {
        switch (e) {
            case "ok": return "✅ concluído";
            case "rodando": return "⏳ rodando";
            case "esperando": return "✋ esperando aprovação";
            case "negado": return "🚫 não aprovado";
            case "sem-novidade": return "➖ sem novidade";
            case "parado": return "■ parado";
            case "erro": return "⚠️ erro";
            default: return e;
        }
    }

    private void desenharFluxos(JSONObject r) {
        corpo.removeAllViews();
        corpo.addView(texto("Fluxos são rotinas em etapas: uma gota faz, você aprova e a gota avisa. Rodam sozinhos no horário ou quando você mandar. "
                + "Para montar ou editar as etapas, use a janela da Gota no computador ou a Gota na web.", 13, false, TEXTO_2), margemTopo(-1, dp(10)));
        JSONArray modelos = r.optJSONArray("modelos");
        corpo.addView(botao("+  Novo fluxo a partir de um modelo", true, () -> escolherModelo(modelos)));
        JSONArray fs = r.optJSONArray("fluxos");
        JSONArray rodando = r.optJSONArray("rodando");
        List<String> rod = new ArrayList<>();
        for (int i = 0; rodando != null && i < rodando.length(); i++) rod.add(rodando.optString(i));
        corpo.addView(titulo("Seus fluxos"));
        if (fs == null || fs.length() == 0) corpo.addView(texto("Nenhum fluxo ainda. Comece por um modelo.", 14, false, TEXTO_2));
        for (int i = 0; fs != null && i < fs.length(); i++) {
            JSONObject f = fs.optJSONObject(i);
            if (f == null) continue;
            String id = f.optString("id");
            boolean ativo = f.optBoolean("ativo", true), roda = rod.contains(id);
            LinearLayout k = cartao();
            k.addView(texto(f.optString("icone", "🔀") + " " + f.optString("nome", "Fluxo"), 16, true, ativo ? Color.WHITE : TEXTO_2));
            k.addView(texto(gatilho(f.optJSONObject("gatilho")) + (ativo ? "" : " · desligado"), 12, false, ativo ? AZUL : TEXTO_2));
            k.addView(texto(etapas(f.optJSONArray("etapas")), 15, false, Color.WHITE));
            String ult = quando(f.optDouble("ultimo", 0));
            if (roda) k.addView(texto("⏳ rodando agora", 12, false, AZUL));
            else if (!ult.isEmpty()) k.addView(texto("Última vez: " + ult, 12, false, TEXTO_2));
            k.addView(linhaAcoes(
                    roda ? null : acao("▶ Rodar", VERDE, () -> fazer("Rodando…", "✓ O fluxo começou. Acompanhe em Últimas execuções.", () ->
                            op("fluxo_rodar", new JSONObject().put("id", id), 75_000), null)),
                    acao(ativo ? "Desligar" : "Ligar", ativo ? AMARELO : VERDE, () -> {
                        try {
                            JSONObject novo = new JSONObject(f.toString()).put("ativo", !ativo);
                            fazer(null, ativo ? "Fluxo desligado." : "✓ Fluxo ligado.", () -> op("fluxo_salvar", new JSONObject().put("fluxo", novo), 75_000), null);
                        } catch (Exception ignored) {}
                    }),
                    acao("Apagar", VERMELHO, () -> dialogo().setTitle("Apagar " + f.optString("nome") + "?")
                            .setPositiveButton("Apagar", (d, w) -> fazer(null, "Fluxo apagado.", () ->
                                    op("fluxo_apagar", new JSONObject().put("id", id), 75_000), null))
                            .setNegativeButton("Cancelar", null).show())));
            corpo.addView(k);
        }

        JSONArray ex = r.optJSONArray("execucoes");
        if (ex != null && ex.length() > 0) {
            corpo.addView(titulo("Últimas execuções"));
            for (int i = 0; i < Math.min(ex.length(), 15); i++) {
                JSONObject e = ex.optJSONObject(i);
                if (e == null) continue;
                LinearLayout k = cartao();
                k.addView(texto(e.optString("icone", "🔀") + " " + e.optString("nome"), 14, true, Color.WHITE));
                k.addView(texto(nomeExecucao(e.optString("estado")) + " · " + quando(e.optDouble("inicio", 0))
                        + (e.optString("motivo").isEmpty() ? "" : " · " + e.optString("motivo")), 12, false, TEXTO_2));
                k.setOnClickListener(v -> verExecucao(e));
                corpo.addView(k);
            }
        }
        if (fs != null && fs.length() > 0 && rod.size() > 0) {   // atualiza enquanto algo roda
            int g = geracao;
            h.postDelayed(() -> { if (g == geracao && aba.equals("fluxos")) { geracao++; buscar("fluxos", null, 75_000, this::desenharFluxos); } }, 8000);
        }
    }

    private void verExecucao(JSONObject e) {
        StringBuilder s = new StringBuilder();
        JSONArray ps = e.optJSONArray("etapas");
        for (int i = 0; ps != null && i < ps.length(); i++) {
            JSONObject p = ps.optJSONObject(i);
            if (p == null) continue;
            s.append(iconeEtapa(p.optString("tipo"))).append(" ").append(nomeExecucao(p.optString("estado")));
            String saida = semMarcas(p.optString("saida"));
            if (!saida.isEmpty()) s.append("\n").append(saida.length() > 600 ? saida.substring(0, 600) + "…" : saida);
            s.append("\n\n");
        }
        if (s.length() == 0) s.append("Sem detalhes das etapas.");
        TextView t = texto(s.toString().trim(), 13, false, Color.WHITE);
        t.setTextIsSelectable(true);
        ScrollView sv = new ScrollView(this);
        sv.addView(caixaDialogo(t));
        dialogo().setTitle(e.optString("icone", "🔀") + " " + e.optString("nome") + " · " + nomeExecucao(e.optString("estado")))
                .setView(sv).setPositiveButton("Fechar", null).show();
    }

    private void escolherModelo(JSONArray modelos) {
        List<JSONObject> ms = new ArrayList<>();
        List<String> nomes = new ArrayList<>();
        for (int i = 0; modelos != null && i < modelos.length(); i++) {
            JSONObject m = modelos.optJSONObject(i);
            if (m == null || m.optString("modelo").equals("branco")) continue;   // em branco: só dá para montar no computador/web
            ms.add(m);
            nomes.add(m.optString("icone") + " " + m.optString("nome") + "\n" + m.optString("descricao"));
        }
        if (ms.isEmpty()) { mostrarAviso("⚠️ Esse servidor não mandou modelos de fluxo.", true); return; }
        dialogo().setTitle("Escolha um modelo")
                .setItems(nomes.toArray(new String[0]), (d, w) -> criarDoModelo(ms.get(w)))
                .setNegativeButton("Cancelar", null).show();
    }

    private void criarDoModelo(JSONObject m) {
        List<String[]> gs = gotasDoServidor();
        Spinner sp = escolhaDeGota(gs);
        EditText nome = campo("Nome do fluxo", false);
        nome.setText(m.optString("nome"));
        TextView info = texto(gatilho(m.optJSONObject("gatilho")) + "\n" + etapas(m.optJSONArray("etapas"))
                + "\n\nOs textos das etapas (ex.: o endereço do monitor de preço) se ajustam na janela do computador ou na Gota na web.", 13, false, TEXTO_2);
        dialogo().setTitle(m.optString("icone") + " Novo fluxo")
                .setView(caixaDialogo(nome, texto("Gota que faz as etapas", 13, false, TEXTO_2), sp, info))
                .setPositiveButton("Criar", (d, w) -> {
                    try {
                        JSONObject f = new JSONObject().put("nome", nome.getText().toString().trim().isEmpty() ? m.optString("nome") : nome.getText().toString().trim())
                                .put("icone", m.optString("icone", "🔀")).put("gatilho", m.optJSONObject("gatilho"))
                                .put("etapas", m.optJSONArray("etapas")).put("ativo", true).put("modelo", m.optString("modelo"))
                                .put("gota", gs.get(Math.max(0, sp.getSelectedItemPosition()))[0]);
                        fazer("Criando…", "✓ Fluxo criado.", () -> op("fluxo_salvar", new JSONObject().put("fluxo", f), 75_000), null);
                    } catch (Exception ignored) {}
                })
                .setNegativeButton("Cancelar", null).show();
    }

    // ---------- Uso ----------

    private LinearLayout blocoPlanos, blocoDias;

    private void carregarUso() {
        corpo.removeAllViews();
        corpo.addView(titulo("Limites dos planos"));
        blocoPlanos = new LinearLayout(this);
        blocoPlanos.setOrientation(LinearLayout.VERTICAL);
        blocoPlanos.addView(texto("Perguntando aos provedores…", 14, false, TEXTO_2));
        corpo.addView(blocoPlanos);
        blocoDias = new LinearLayout(this);
        blocoDias.setOrientation(LinearLayout.VERTICAL);
        blocoDias.addView(texto("Carregando…", 14, false, TEXTO_2));
        corpo.addView(blocoDias);
        int g = geracao;
        // os 30 dias são rápidos; os limites dos planos vêm dos provedores e demoram: cada um no seu tempo
        new Thread(() -> {
            try {
                JSONObject r = op("uso", new JSONObject().put("sem_planos", true), 75_000);
                runOnUiThread(() -> { if (g == geracao) desenharDias(r); });
            } catch (Exception e) {
                String m = amigavel(e.getMessage());
                runOnUiThread(() -> { if (g == geracao) { blocoDias.removeAllViews(); blocoDias.addView(texto("⚠️ " + m, 14, false, AMARELO)); } });
            }
        }).start();
        new Thread(() -> {
            try {
                JSONObject r = op("uso", new JSONObject().put("so_planos", true), 90_000);
                runOnUiThread(() -> { if (g == geracao) desenharPlanos(r.optJSONArray("planos")); });
            } catch (Exception e) {
                String m = amigavel(e.getMessage());
                runOnUiThread(() -> { if (g == geracao) { blocoPlanos.removeAllViews(); blocoPlanos.addView(texto("⚠️ " + m, 14, false, AMARELO)); } });
            }
        }).start();
    }

    private void desenharPlanos(JSONArray ps) {
        blocoPlanos.removeAllViews();
        if (ps == null || ps.length() == 0) { blocoPlanos.addView(texto("Nenhuma conta do Claude ou do ChatGPT conectada nesse servidor.", 14, false, TEXTO_2)); return; }
        for (int i = 0; i < ps.length(); i++) {
            JSONObject c = ps.optJSONObject(i);
            if (c == null) continue;
            LinearLayout k = cartao();
            k.addView(texto(c.optString("conta"), 15, true, Color.WHITE));
            JSONArray its = c.optJSONArray("itens");
            if (its == null || its.length() == 0) k.addView(texto("sem dados", 13, false, TEXTO_2));
            for (int j = 0; its != null && j < its.length(); j++) {
                JSONObject it = its.optJSONObject(j);
                int pct = Math.max(0, Math.min(100, it.optInt("pct")));
                String renova = it.optString("renova");
                k.addView(texto(it.optString("nome") + ": " + pct + "%" + (renova.isEmpty() ? "" : " · renova " + renova), 13, false,
                        pct >= 90 ? VERMELHO : pct >= 70 ? AMARELO : Color.WHITE));
                ProgressBar pb = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
                pb.setMax(100);
                pb.setProgress(pct);
                pb.setProgressTintList(android.content.res.ColorStateList.valueOf(pct >= 90 ? 0xFFF87171 : pct >= 70 ? 0xFFFBBF24 : 0xFF6366F1));
                k.addView(pb, new LinearLayout.LayoutParams(-1, dp(10)));
            }
            if (!c.optString("obs").isEmpty()) k.addView(texto("(" + c.optString("obs") + ")", 12, false, TEXTO_2));
            blocoPlanos.addView(k);
        }
    }

    private void desenharDias(JSONObject r) {
        blocoDias.removeAllViews();
        JSONArray dias = r.optJSONArray("dias");
        long msgs = 0, tokens = 0;
        double custo = 0;
        int max = 1;
        for (int i = 0; dias != null && i < dias.length(); i++) {
            JSONObject d = dias.optJSONObject(i);
            msgs += d.optLong("msgs"); tokens += d.optLong("tokens"); custo += d.optDouble("custo", 0);
            max = Math.max(max, d.optInt("msgs"));
        }
        blocoDias.addView(titulo("Últimos 30 dias"));
        LinearLayout k = cartao();
        k.addView(texto(msgs + (msgs == 1 ? " mensagem" : " mensagens") + " · " + String.format(new Locale("pt", "BR"), "%,d", tokens) + " tokens"
                + (custo > 0 ? " · US$ " + String.format(Locale.ROOT, "%.2f", custo) : ""), 15, true, Color.WHITE));
        // barrinhas por dia (altura = mensagens)
        LinearLayout barras = new LinearLayout(this);
        barras.setGravity(Gravity.BOTTOM);
        for (int i = 0; dias != null && i < dias.length(); i++) {
            int n = dias.optJSONObject(i).optInt("msgs");
            View b = new View(this);
            b.setBackground(fundo(n > 0 ? 0xFF6366F1 : CARTAO_2, 2));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, Math.max(dp(2), dp(70) * n / max), 1);
            lp.setMargins(dp(1), 0, dp(1), 0);
            barras.addView(b, lp);
        }
        k.addView(barras, margemTopo(-1, dp(8)));
        if (dias != null && dias.length() > 0) {
            LinearLayout datas = new LinearLayout(this);
            TextView a = texto(dataCurta(dias.optJSONObject(0).optString("dia")), 11, false, TEXTO_2);
            TextView z = texto("hoje", 11, false, TEXTO_2);
            z.setGravity(Gravity.END);
            datas.addView(a, new LinearLayout.LayoutParams(0, -2, 1));
            datas.addView(z, new LinearLayout.LayoutParams(0, -2, 1));
            k.addView(datas);
        }
        blocoDias.addView(k);

        JSONArray ps = r.optJSONArray("provedores");
        if (ps != null && ps.length() > 0) {
            blocoDias.addView(titulo("Por provedor"));
            for (int i = 0; i < ps.length(); i++) {
                JSONObject p = ps.optJSONObject(i);
                LinearLayout c = cartao();
                c.addView(texto(p.optString("nome", p.optString("provedor")), 15, true, Color.WHITE));
                double cu = p.optDouble("custo", 0);
                c.addView(texto(p.optInt("msgs") + " mensagens · " + String.format(new Locale("pt", "BR"), "%,d", p.optLong("tin") + p.optLong("tout")) + " tokens"
                        + (cu > 0 ? " · US$ " + String.format(Locale.ROOT, "%.2f", cu) : ""), 13, false, TEXTO_2));
                blocoDias.addView(c);
            }
        }
        JSONArray gs = r.optJSONArray("gotas");
        if (gs != null && gs.length() > 0) {
            blocoDias.addView(titulo("Por gota"));
            LinearLayout c = cartao();
            for (int i = 0; i < Math.min(gs.length(), 12); i++) {
                JSONObject g = gs.optJSONObject(i);
                c.addView(texto("💧 " + g.optString("nome") + " · " + g.optInt("msgs") + " mensagens", 14, false, Color.WHITE));
            }
            blocoDias.addView(c);
        }
        if (msgs == 0) blocoDias.addView(texto("Ainda sem uso registrado nesse servidor (a contagem começou nesta versão).", 13, false, TEXTO_2));
    }

    private static String dataCurta(String iso) {
        return iso.length() >= 10 ? iso.substring(8, 10) + "/" + iso.substring(5, 7) : iso;
    }

    // ---------- Biblioteca ----------

    private static final String[][] TIPOS = {{"", "Tudo", "🗂️"}, {"imagem", "Imagens", "🖼️"}, {"documento", "Documentos", "📄"},
            {"planilha", "Planilhas", "📊"}, {"audio", "Áudios", "🎵"}, {"video", "Vídeos", "🎬"}, {"codigo", "Código", "💻"}, {"outro", "Outros", "📎"}};

    private JSONObject bibArgs() {
        try { return new JSONObject().put("tipo", bibTipo).put("busca", bibBusca); } catch (Exception e) { return new JSONObject(); }
    }

    private static String iconeTipo(String t) {
        for (String[] x : TIPOS) if (x[0].equals(t) && !t.isEmpty()) return x[2];
        return "📎";
    }

    private void desenharBiblioteca(JSONObject r) {
        corpo.removeAllViews();
        corpo.addView(texto("Os arquivos que as gotas criaram ou receberam. Toque para abrir ou compartilhar.", 13, false, TEXTO_2), margemTopo(-1, dp(10)));
        JSONObject cont = r.optJSONObject("contagem");
        LinearLayout tipos = new LinearLayout(this);
        for (String[] t : TIPOS) {
            int n = t[0].isEmpty() ? r.optInt("total") : cont == null ? 0 : cont.optInt(t[0]);
            if (n == 0 && !t[0].isEmpty() && !t[0].equals(bibTipo)) continue;
            porPilula(tipos, pilula(t[2] + " " + t[1] + " " + n, t[0].equals(bibTipo), () -> { bibTipo = t[0]; carregarAba(); }));
        }
        corpo.addView(rolavel(tipos), margemTopo(-1, dp(8)));
        EditText busca = campo("Buscar pelo nome…", false);
        busca.setText(bibBusca);
        busca.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        busca.setOnEditorActionListener((v, a, ev) -> { bibBusca = busca.getText().toString().trim(); carregarAba(); return true; });
        corpo.addView(busca);
        JSONArray l = r.optJSONArray("arquivos");
        if (l == null || l.length() == 0) {
            corpo.addView(texto(bibBusca.isEmpty() ? "Nenhum arquivo ainda." : "Nada encontrado com \"" + bibBusca + "\".", 14, false, TEXTO_2), margemTopo(-1, dp(12)));
            return;
        }
        for (int i = 0; i < Math.min(l.length(), 200); i++) {
            JSONObject a = l.optJSONObject(i);
            if (a == null) continue;
            LinearLayout k = cartao();
            k.addView(texto(iconeTipo(a.optString("tipo")) + " " + a.optString("nome"), 14, true, Color.WHITE));
            k.addView(texto(a.optString("origem") + " · " + tamanho(a.optLong("tamanho")) + " · " + quando(a.optDouble("t", 0)), 12, false, TEXTO_2));
            k.setOnClickListener(v -> abrirArquivo(a.optString("caminho"), a.optString("nome")));
            corpo.addView(k);
        }
        if (l.length() > 200) corpo.addView(texto("Mostrando os 200 mais recentes. Use a busca para achar os outros.", 12, false, TEXTO_2));
    }

    /**
     * Abre um arquivo da biblioteca. Neste celular, /sdcard/… abre direto; o que está dentro do Linux da Gota (ex.: recebidos)
     * ou em outro servidor (baixado pelo cérebro para recebidos/) é copiado para Download/Gota antes de abrir.
     */
    private void abrirArquivo(String caminho, String nome) {
        mostrarAviso("Abrindo " + nome + "…", false);
        new Thread(() -> {
            try {
                String c = caminho;
                if (!serv.equals("local")) {
                    JSONObject r = Cerebro.chamar(this, "/servidores/arquivo", new JSONObject().put("servidor", serv).put("caminho", caminho), 150_000, null);
                    if (!r.optString("erro").isEmpty()) throw new Exception(amigavel(r.optString("erro")));
                    c = r.optString("caminho");
                }
                java.io.File f;
                if (c.startsWith("/sdcard/") || c.startsWith("/storage/")) f = Acoes.arquivo(new JSONObject().put("caminho", c));
                else f = copiarParaDownload(c, nome);
                mostrarAviso("", false);
                java.io.File ff = f;
                String tipo = Acoes.tipo(f);
                android.media.MediaScannerConnection.scanFile(this, new String[]{f.getPath()}, new String[]{tipo}, (cam, uri) -> runOnUiThread(() -> {
                    if (uri == null) { mostrarAviso("⚠️ O Android não achou o arquivo.", true); return; }
                    Intent ver = new Intent(Intent.ACTION_VIEW).setDataAndType(uri, tipo).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    Intent env = new Intent(Intent.ACTION_SEND).setType(tipo).putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    Intent esc = Intent.createChooser(ver, ff.getName()).putExtra(Intent.EXTRA_INITIAL_INTENTS, new android.os.Parcelable[]{
                            Intent.createChooser(env, "Compartilhar")}).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    try { startActivity(esc); }
                    catch (Exception e) { mostrarAviso("⚠️ Não achei um app para abrir esse arquivo.", true); }
                }));
            } catch (Exception e) { mostrarAviso("⚠️ Não consegui abrir: " + amigavel(e.getMessage()), true); }
        }).start();
    }

    /** Arquivo de dentro do Linux da Gota (área privada do app) → Download/Gota, onde os outros apps conseguem abrir. */
    private java.io.File copiarParaDownload(String caminhoLinux, String nome) throws Exception {
        java.io.File raiz = Linux.raiz(this).getCanonicalFile();
        java.io.File origem = new java.io.File(raiz, caminhoLinux.startsWith("/") ? caminhoLinux.substring(1) : caminhoLinux).getCanonicalFile();
        if (!origem.getPath().startsWith(raiz.getPath() + "/") || !origem.isFile()) throw new Exception("o arquivo não existe mais");
        if (!android.os.Environment.isExternalStorageManager())
            throw new Exception("permita os arquivos da Gota (Preferências › Organizar seus arquivos) para abrir arquivos recebidos");
        java.io.File pasta = new java.io.File(android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS), "Gota");
        pasta.mkdirs();
        String n = (nome == null || nome.isEmpty() ? origem.getName() : nome).replaceAll("[/\\\\]", "_");
        java.io.File destino = new java.io.File(pasta, n);
        try (java.io.InputStream in = new java.io.FileInputStream(origem); java.io.OutputStream out = new java.io.FileOutputStream(destino)) {
            byte[] b = new byte[65536];
            int k;
            while ((k = in.read(b)) > 0) out.write(b, 0, k);
        }
        return destino;
    }

    // ---------- CRM (só leitura) ----------

    private static String nomeEtapa(String e) {
        switch (e) {
            case "lead": return "Leads";
            case "conversa": return "Em conversa";
            case "proposta": return "Proposta";
            case "cliente": return "Clientes";
            case "perdido": return "Perdidos";
            default: return e;
        }
    }

    private void desenharCrm(JSONObject r) {
        corpo.removeAllViews();
        corpo.addView(texto("Clientes e pagamentos que as gotas anotam. Para editar ou importar, use a janela da Gota no computador ou a Gota na web "
                + "(ou peça para a gota).", 13, false, TEXTO_2), margemTopo(-1, dp(10)));
        JSONObject res = r.optJSONObject("resumo");
        if (res != null) {
            LinearLayout k = cartao();
            k.addView(texto("💰 Recebido no mês: " + reais(res.optDouble("recebido_mes", 0)), 15, true, VERDE));
            k.addView(texto("A receber: " + reais(res.optDouble("a_receber", 0)), 14, false, Color.WHITE));
            double atr = res.optDouble("atrasado", 0);
            if (atr > 0) k.addView(texto("Atrasado: " + reais(atr), 14, true, VERMELHO));
            k.addView(texto(res.optInt("clientes") + " clientes · " + res.optInt("leads") + " em negociação", 13, false, TEXTO_2));
            corpo.addView(k);
        }
        JSONArray cl = r.optJSONArray("clientes");
        java.util.Map<String, String> nomes = new java.util.HashMap<>();
        for (int i = 0; cl != null && i < cl.length(); i++) {
            JSONObject c = cl.optJSONObject(i);
            if (c != null) nomes.put(c.optString("id"), c.optString("nome"));
        }
        // pagamentos em aberto primeiro (atrasados no topo)
        JSONArray pg = r.optJSONArray("pagamentos");
        List<JSONObject> abertos = new ArrayList<>();
        for (int i = 0; pg != null && i < pg.length(); i++) {
            JSONObject p = pg.optJSONObject(i);
            if (p != null && (p.optString("estado_visto").equals("atrasado") || p.optString("estado_visto").equals("pendente"))) abertos.add(p);
        }
        abertos.sort((a, b) -> {
            boolean xa = a.optString("estado_visto").equals("atrasado"), xb = b.optString("estado_visto").equals("atrasado");
            if (xa != xb) return xa ? -1 : 1;
            return a.optString("vencimento").compareTo(b.optString("vencimento"));
        });
        if (!abertos.isEmpty()) {
            corpo.addView(titulo("Pagamentos em aberto"));
            for (JSONObject p : abertos) {
                boolean atrasado = p.optString("estado_visto").equals("atrasado");
                LinearLayout k = cartao();
                String quem = nomes.getOrDefault(p.optString("cliente"), "");
                k.addView(texto(p.optString("descricao", "Pagamento") + (quem.isEmpty() ? "" : " · " + quem), 14, true, Color.WHITE));
                double v = 0;
                try { v = Double.parseDouble(p.optString("valor", "0")); } catch (Exception ignored) {}
                String venc = p.optString("vencimento");
                k.addView(texto(reais(v) + (venc.length() >= 10 ? " · vence " + venc.substring(8, 10) + "/" + venc.substring(5, 7) : "")
                        + (atrasado ? " · atrasado" : ""), 13, false, atrasado ? VERMELHO : TEXTO_2));
                corpo.addView(k);
            }
        }
        JSONArray etapas = r.optJSONArray("etapas");
        if (cl == null || cl.length() == 0) {
            corpo.addView(texto("Nenhum cliente ainda. Peça para a gota: \"anota o cliente Maria, da Padaria Sol, proposta de R$ 800\".", 14, false, TEXTO_2), margemTopo(-1, dp(14)));
            return;
        }
        for (int e = 0; etapas != null && e < etapas.length(); e++) {
            String et = etapas.optString(e);
            List<JSONObject> doGrupo = new ArrayList<>();
            for (int i = 0; i < cl.length(); i++) {
                JSONObject c = cl.optJSONObject(i);
                if (c != null && c.optString("etapa", "lead").equals(et)) doGrupo.add(c);
            }
            if (doGrupo.isEmpty()) continue;
            corpo.addView(titulo(nomeEtapa(et) + " (" + doGrupo.size() + ")"));
            for (JSONObject c : doGrupo) {
                LinearLayout k = cartao();
                k.addView(texto(c.optString("nome") + (c.optString("empresa").isEmpty() ? "" : " · " + c.optString("empresa")), 14, true, Color.WHITE));
                String contato = (c.optString("telefone") + "  " + c.optString("email")).trim();
                if (!contato.isEmpty()) k.addView(texto(contato, 12, false, TEXTO_2));
                String notas = c.optString("notas");
                if (!notas.isEmpty()) {
                    k.addView(texto(curto(notas, 120), 12, false, TEXTO_2));
                    k.setOnClickListener(v -> dialogo().setTitle(c.optString("nome")).setMessage(notas).setPositiveButton("Fechar", null).show());
                }
                corpo.addView(k);
            }
        }
    }
}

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
 * Telas por servidor dentro do app: Tarefas (Tópicos, Fluxos e Lembretes) e, em Explorar, Uso, Biblioteca e CRM.
 * Desenha dentro de "corpo" da tela que hospeda (MainActivity) e vai por /servidores/op para o servidor escolhido no
 * seletor do cabeçalho (Ui.seletorServidor). A edição detalhada de fluxos e do CRM fica no editor / na janela do computador.
 */
final class PainelMais {
    private static final int FUNDO = 0xFF171719, CARTAO = 0xFF212124, CARTAO_2 = 0xFF29292D, TEXTO_2 = 0xFF8E8E95, VERDE = 0xFF86EFAC,
            VERMELHO = 0xFFFCA5A5, AMARELO = 0xFFFDE68A, LARANJA = 0xFFFDBA74, AZUL = 0xFFC4B5FD, ROXO = 0xFF818CF8;   // AZUL: violeta claro ("trabalhando"), sem azul na interface
    private static final String ANTIGO = "O cérebro desse servidor é de uma versão antiga e ainda não tem esta tela. Atualize a Gota lá e tente de novo.";
    private static final Pattern MARCAS = Pattern.compile("\\[\\[(gota|op[çc][õo]es):.*?\\]\\]", Pattern.DOTALL | Pattern.CASE_INSENSITIVE);
    private static final Pattern OPCOES = Pattern.compile("\\[\\[op[çc][õo]es:(.*?)\\]\\]", Pattern.DOTALL | Pattern.CASE_INSENSITIVE);

    private final Activity act;
    private final LinearLayout corpo;
    private final TextView aviso;
    private String aba = "topicos", serv = "local", topicoAberto = null;
    private String bibTipo = "", bibBusca = "";
    private boolean parado = false;
    private int geracao = 0;   // descarta respostas de uma aba/servidor que a pessoa já deixou
    private final android.os.Handler h = new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable atualizarTopico = () -> { if (topicoAberto != null && !morto()) abrirTopico(topicoAberto, false); };

    PainelMais(Activity act, LinearLayout corpo, TextView aviso) {
        this.act = act;
        this.corpo = corpo;
        this.aviso = aviso;
    }

    /** Mostra uma das telas ("topicos", "fluxos", "lembretes", "uso", "biblioteca", "crm") do servidor escolhido. */
    void mostrar(String aba, String serv) {
        parado = false;
        this.aba = aba;
        this.serv = serv;
        topicoAberto = null;
        mostrarAviso("", false);
        if (!Linux.pronto(act)) {
            corpo.removeAllViews();
            corpo.addView(texto("A Gota ainda está terminando de se instalar. Espere terminar e volte aqui.", 15, false, Color.WHITE));
            return;
        }
        carregarAba();
    }

    /** Voltar do Android: fecha o tópico aberto (true) ou deixa quem hospeda voltar (false). */
    boolean voltar() {
        if (topicoAberto == null) return false;
        topicoAberto = null;
        h.removeCallbacks(atualizarTopico);
        carregarAba();
        return true;
    }

    /** A tela saiu (outra aba, outra tela): para as atualizações automáticas e ignora respostas atrasadas. */
    void parar() {
        parado = true;
        geracao++;
        h.removeCallbacksAndMessages(null);
    }

    /** Voltando para a tela (depois de outra tela ou do celular bloqueado): recarrega sem perder o tópico aberto. */
    void retomar() {
        parado = false;
        if (topicoAberto != null) abrirTopico(topicoAberto, false);
        else { geracao++; carregarSemPiscar = true; carregarAba(); }
    }

    private boolean carregarSemPiscar = false;

    private boolean morto() { return parado || act.isFinishing(); }

    private int dp(float v) { return Math.round(v * act.getResources().getDisplayMetrics().density); }
    private AlertDialog.Builder dialogo() { return new AlertDialog.Builder(act, Ui.DIALOGO); }

    // ---------- peças (padrão da janela do PC: ver Ui) ----------

    private TextView texto(String s, float tam, boolean negrito, int cor) {
        TextView t = Ui.texto(act, s, tam, negrito, cor == Color.WHITE ? Ui.TEXTO : cor);
        t.setPadding(0, dp(2), 0, dp(2));
        return t;
    }

    private TextView titulo(String s) { return Ui.grupo(act, s); }

    private GradientDrawable fundo(int cor, float raio) { return Ui.fundo(act, cor, raio); }

    private LinearLayout.LayoutParams margemTopo(int largura, int topo) { return Ui.margem(largura, topo); }

    private HorizontalScrollView rolavel(LinearLayout dentro) {
        HorizontalScrollView r = new HorizontalScrollView(act);
        r.setHorizontalScrollBarEnabled(false);
        r.addView(dentro, new FrameLayout.LayoutParams(-2, -2));
        return r;
    }

    /** Chip com contorno; o escolhido fica com fundo elevado e texto claro (sem azul nem roxo cheio). */
    private TextView pilula(String s, boolean ativo, Runnable r) {
        TextView t = Ui.texto(act, s, 13, ativo, ativo ? Ui.TEXTO : Ui.TEXTO_2);
        t.setSingleLine(true);
        GradientDrawable g = Ui.fundo(act, ativo ? Ui.ELEVADO : 0x00000000, 8);
        g.setStroke(Math.max(1, dp(1)), ativo ? 0x33FFFFFF : Ui.BORDA);
        t.setBackground(g);
        t.setPadding(dp(12), 0, dp(12), 0);
        t.setGravity(Gravity.CENTER);
        t.setMinimumHeight(dp(36));
        t.setOnClickListener(v -> r.run());
        return t;
    }

    private void porPilula(LinearLayout l, TextView t) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.rightMargin = dp(6);
        l.addView(t, lp);
    }

    private TextView botao(String s, boolean principal, Runnable acao) { return Ui.botao(act, s, principal, acao); }

    /** Ação pequena com contorno (Rodar, Desligar, Apagar…): a cor só no texto. */
    private TextView acao(String s, int cor, Runnable r) {
        TextView t = Ui.texto(act, s, 14, true, cor == ROXO ? Ui.TEXTO : cor);
        GradientDrawable g = Ui.fundo(act, 0x00000000, 10);
        g.setStroke(Math.max(1, dp(1)), 0x29FFFFFF);
        t.setBackground(g);
        t.setSingleLine(true);
        t.setGravity(Gravity.CENTER);
        t.setMinimumHeight(dp(40));   // alvo de toque: com 13sp e 5dp de folga ficava com ~28dp
        t.setPadding(dp(14), 0, dp(14), 0);
        t.setOnClickListener(v -> { if (r != null) r.run(); });
        return t;
    }

    private LinearLayout linhaAcoes(View... vs) {
        LinearLayout l = new LinearLayout(act);
        l.setPadding(0, dp(8), 0, 0);
        for (View v : vs) {
            if (v == null) continue;
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            lp.rightMargin = dp(8);
            l.addView(v, lp);
        }
        return l;
    }

    /** Bloco com contorno fino (usado pelos Fluxos e por avisos isolados). */
    private LinearLayout cartao() {
        LinearLayout l = new LinearLayout(act);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setBackground(Ui.contorno(act, CARTAO, 10));
        l.setPadding(dp(16), dp(12), dp(16), dp(14));
        l.setLayoutParams(margemTopo(-1, dp(8)));
        return l;
    }

    /** Linha plana para pôr num bloco (Ui.bloco + Ui.por): fios finos entre as linhas, sem cartões empilhados. */
    private LinearLayout linhaBloco() {
        LinearLayout l = new LinearLayout(act);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setMinimumHeight(dp(56));
        l.setGravity(Gravity.CENTER_VERTICAL);
        l.setPadding(dp(16), dp(10), dp(16), dp(10));
        return l;
    }

    /** Bloco de linhas já posto no corpo. */
    private LinearLayout bloco() {
        LinearLayout b = Ui.bloco(act);
        corpo.addView(b, margemTopo(-1, dp(4)));
        return b;
    }

    /** Linha de tabela compacta: rótulo à esquerda e valores alinhados à direita. */
    private LinearLayout linhaTabela(String rotulo, int corRotulo, String... valores) {
        LinearLayout l = new LinearLayout(act);
        l.setGravity(Gravity.CENTER_VERTICAL);
        l.setMinimumHeight(dp(48));
        l.setPadding(dp(16), dp(6), dp(16), dp(6));
        l.addView(Ui.umaLinha(Ui.texto(act, rotulo, 14, false, corRotulo)), new LinearLayout.LayoutParams(0, -2, 1));
        for (int i = 0; i < valores.length; i++) {
            TextView v = Ui.texto(act, valores[i], 13, i == valores.length - 1, i == valores.length - 1 ? Ui.TEXTO : Ui.TEXTO_2);
            v.setGravity(Gravity.END);
            v.setSingleLine(true);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(i == valores.length - 1 ? 84 : 72), -2);
            lp.leftMargin = dp(6);
            l.addView(v, lp);
        }
        return l;
    }

    private EditText campo(String dica, boolean multilinha) {
        EditText e = Ui.campo(act, dica, null);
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
        LinearLayout l = new LinearLayout(act);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(dp(24), dp(4), dp(24), 0);   // alinhado ao título do diálogo (24dp)
        for (View v : vs) if (v == null) continue; else {
            android.view.ViewGroup.LayoutParams lp = v.getLayoutParams();
            LinearLayout.LayoutParams ll = lp instanceof LinearLayout.LayoutParams ? (LinearLayout.LayoutParams) lp : new LinearLayout.LayoutParams(-1, -2);
            if (l.getChildCount() > 0 && ll.topMargin == 0) ll.topMargin = dp(10);
            l.addView(v, ll);
        }
        return l;
    }

    private void mostrarAviso(String s, boolean ruim) {
        act.runOnUiThread(() -> {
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
        JSONObject r = Cerebro.chamar(act, "/servidores/op", new JSONObject().put("servidor", serv).put("op", nome)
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
                act.runOnUiThread(() -> { if (g == geracao && !morto()) ok.usar(r); });
            } catch (Exception e) {
                String m = amigavel(e.getMessage());
                act.runOnUiThread(() -> {
                    if (g != geracao || morto()) return;
                    corpo.removeAllViews();
                    corpo.addView(texto(m, 14, false, AMARELO), margemTopo(-1, dp(14)));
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
                act.runOnUiThread(() -> { if (!morto()) { if (depois != null) depois.usar(r); else carregarAba(); } });
            } catch (Exception e) { mostrarAviso(amigavel(e.getMessage()), true); }
        }).start();
    }

    // ---------- servidor e abas ----------

    private JSONObject servidorAtual() {
        for (JSONObject s : Ui.servidoresAbertos(act)) if (s.optString("id").equals(serv)) return s;
        return null;
    }

    private void carregarAba() {
        geracao++;
        h.removeCallbacks(atualizarTopico);
        if (carregarSemPiscar && corpo.getChildCount() > 0) carregarSemPiscar = false;   // fica o que já está na tela até chegar o novo
        else carregando();
        switch (aba) {
            case "fluxos": buscar("fluxos", null, 75_000, this::desenharFluxos); break;
            case "lembretes": buscar("lembretes", null, 75_000, this::desenharLembretes); break;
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
        for (String[] g : gs) nomes.add(g[1]);
        Spinner sp = Ui.listaSuspensa(act, nomes);
        sp.setLayoutParams(margemTopo(-1, dp(6)));
        return sp;
    }

    // ---------- Tópicos ----------

    private static final String[][] GRUPOS = {{"precisa erro", "Precisa de você"}, {"trabalhando", "Trabalhando"},
            {"espera", "Em espera"}, {"pronto", "Pronto"}, {"concluido", "Concluído"}};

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
        LinearLayout cab = new LinearLayout(act);
        cab.setGravity(Gravity.CENTER_VERTICAL);
        TextView d = texto("Delegue uma tarefa e volte depois para a resposta. Cada tópico roda numa conversa separada da gota.", 13, false, Ui.TEXTO_2);
        cab.addView(d, new LinearLayout.LayoutParams(0, -2, 1));
        TextView novo = Ui.botaoLinha(act, "＋ Novo tópico", true, this::novoTopico);
        ((LinearLayout.LayoutParams) novo.getLayoutParams()).leftMargin = dp(10);
        cab.addView(novo);
        corpo.addView(cab, margemTopo(-1, dp(12)));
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
            corpo.addView(titulo(g[1] + "  " + doGrupo.size()));
            LinearLayout bl = bloco();
            for (JSONObject t : doGrupo) {
                String est = t.optString("estado");
                if (est.equals("trabalhando") || est.equals("espera")) algumTrabalhando = true;
                LinearLayout k = new LinearLayout(act);
                k.setGravity(Gravity.CENTER_VERTICAL);
                k.setMinimumHeight(dp(56));
                k.setPadding(dp(14), dp(9), dp(12), dp(9));
                k.setBackground(Ui.toque(act, 0, 0));
                View p = Ui.ponto(act, corEstado(est), 8);
                ((LinearLayout.LayoutParams) p.getLayoutParams()).rightMargin = dp(12);
                k.addView(p);
                LinearLayout col = new LinearLayout(act);
                col.setOrientation(LinearLayout.VERTICAL);
                LinearLayout l1 = new LinearLayout(act);
                l1.setGravity(Gravity.CENTER_VERTICAL);
                boolean naoLido = !t.optBoolean("lido", true);
                l1.addView(Ui.umaLinha(Ui.texto(act, t.optString("titulo", "Tópico"), 14.5f, naoLido, Ui.TEXTO)), new LinearLayout.LayoutParams(0, -2, 1));
                TextView q = Ui.texto(act, quando(t.optDouble("atualizado", 0)), 12, false, naoLido ? Ui.ROXO : Ui.TEXTO_3);
                q.setPadding(dp(8), 0, 0, 0);
                l1.addView(q);
                col.addView(l1);
                String ult = est.equals("trabalhando") ? "trabalhando…" : est.equals("espera") ? "na fila" : t.optString("ultima");
                String sub = t.optString("gota_nome", t.optString("gota")) + " · " + nomeEstado(est) + (ult.isEmpty() || ult.equals(nomeEstado(est)) ? "" : " · " + curto(semMarcas(ult), 120));
                TextView s = Ui.umaLinha(Ui.texto(act, sub, 12.5f, false, Ui.TEXTO_2));
                s.setPadding(0, dp(2), 0, 0);
                col.addView(s);
                k.addView(col, new LinearLayout.LayoutParams(0, -2, 1));
                String id = t.optString("id");
                k.setOnClickListener(v -> abrirTopico(id, true));
                Ui.por(bl, k);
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
        AlertDialog dl = dialogo().setTitle("Novo tópico")
                .setView(caixaDialogo(texto("Gota", 13, false, TEXTO_2), sp, txt))
                .setPositiveButton("Delegar", null)
                .setNegativeButton("Cancelar", null).show();
        // o diálogo só fecha quando dá para delegar: com o texto vazio ele fica aberto (e a gota escolhida continua lá)
        dl.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String t = txt.getText().toString().trim();
            if (t.isEmpty()) { txt.setError("Escreva o que a gota deve fazer."); txt.requestFocus(); return; }
            String gid = gs.get(Math.max(0, sp.getSelectedItemPosition()))[0];
            dl.dismiss();
            fazer("Delegando…", "✓ Tópico criado. A gota já começou.", () ->
                    op("topico_criar", new JSONObject().put("gota", gid).put("texto", t), 75_000), null);
        });
    }

    private void abrirTopico(String id, boolean mostrarCarregando) {
        topicoAberto = id;
        h.removeCallbacks(atualizarTopico);
        if (mostrarCarregando) { geracao++; carregando(); }
        int g = geracao;
        new Thread(() -> {
            try {
                JSONObject r = op("topico", new JSONObject().put("id", id), 75_000);
                act.runOnUiThread(() -> { if (g == geracao && id.equals(topicoAberto) && !morto()) desenharTopico(r.optJSONObject("topico")); });
            } catch (Exception e) {
                String m = amigavel(e.getMessage());
                act.runOnUiThread(() -> {
                    if (g != geracao || !id.equals(topicoAberto)) return;
                    if (mostrarCarregando) {
                        corpo.removeAllViews();
                        corpo.addView(acao("‹ Tópicos", ROXO, () -> { topicoAberto = null; carregarAba(); }), margemTopo(-2, dp(12)));
                        corpo.addView(texto(m, 14, false, AMARELO));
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
        corpo.addView(texto(t.optString("gota") + " · " + nomeEstado(est), 13, false, corEstado(est)));

        JSONArray ms = t.optJSONArray("mensagens");
        List<String> opcoes = new ArrayList<>();
        for (int i = 0; ms != null && i < ms.length(); i++) {
            JSONObject m = ms.optJSONObject(i);
            if (m == null) continue;
            String de = m.optString("de"), txt = m.optString("texto");
            boolean eu = de.equals("eu"), sistema = de.equals("sistema");
            TextView b = texto(semMarcas(txt), 14, false, sistema ? TEXTO_2 : m.optBoolean("erro") ? VERMELHO : Color.WHITE);
            b.setTextIsSelectable(true);
            b.setBackground(eu ? fundo(CARTAO_2, 12) : Ui.contorno(act, CARTAO, 12));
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
            corpo.addView(texto(est.equals("espera") ? "Na fila: começa quando outro tópico terminar." : "Trabalhando…", 14, false, AZUL), margemTopo(-1, dp(10)));
            h.postDelayed(atualizarTopico, 4000);
        } else {
            if (!opcoes.isEmpty()) {
                LinearLayout ops = new LinearLayout(act);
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
    // Tudo da aba Fluxos fica aqui (abrirFluxos e o que ele usa). Para trocar a aba por outra tela (ex.: uma WebView),
    // basta mudar abrirFluxos(): o resto da MaisActivity não depende destes métodos.

    /** Editor em canvas (o mesmo do computador) numa WebView, já no servidor escolhido. */
    private void abrirEditor() {
        act.startActivity(new android.content.Intent(act, FluxosActivity.class).putExtra("servidor", serv));
    }

    /** Ícone do fluxo para a lista nativa: "ic:nome:cor" é ícone de traço do editor, não texto. */
    private static String iconeFluxo(JSONObject f) {
        String i = f.optString("icone", "");
        return i.isEmpty() || i.startsWith("ic:") ? "" : i + " ";
    }


    private static final String[] DIAS = {"Seg", "Ter", "Qua", "Qui", "Sex", "Sáb", "Dom"};

    private static String iconeEtapa(String tipo) {
        switch (tipo) {
            case "gota": return "Gota";
            case "aprovacao": return "Aprovação";
            case "web": return "Web";
            case "condicao": return "Condição";
            case "imagem": return "Imagem";
            case "avisar": return "Aviso";
            default: return "Etapa";
        }
    }

    private static String gatilho(JSONObject g) {
        if (g == null) return "quando você mandar";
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
                return g.optString("hora") + " · " + dias;
            }
            case "mensal":
                return "todo dia " + g.optInt("dia", 1) + " · " + g.optString("hora");
            case "data": {
                String q = g.optString("quando");
                return q.length() >= 16 ? "uma vez · " + q.substring(8, 10) + "/" + q.substring(5, 7) + " " + q.substring(11, 16) : "uma vez";
            }
            case "intervalo": {
                int m = g.optInt("minutos", 60);
                return "a cada " + (m % 60 == 0 ? (m / 60) + " h" : m + " min");
            }
            default: return "quando você mandar";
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
            case "ok": return "concluído";
            case "rodando": return "rodando";
            case "esperando": return "esperando aprovação";
            case "negado": return "não aprovado";
            case "sem-novidade": return "sem novidade";
            case "parado": return "■ parado";
            case "erro": return "erro";
            default: return e;
        }
    }

    private void desenharFluxos(JSONObject r) {
        corpo.removeAllViews();
        corpo.addView(texto("Rotinas em etapas: uma gota faz, você aprova e a gota avisa. Rodam sozinhas no horário ou quando você mandar.",
                13, false, TEXTO_2), margemTopo(-1, dp(10)));
        JSONArray modelos = r.optJSONArray("modelos");
        LinearLayout bts = new LinearLayout(act);
        TextView btNovo = botao("＋ Novo de um modelo", true, () -> escolherModelo(modelos));
        TextView ed = botao("Abrir o editor", false, this::abrirEditor);
        bts.addView(btNovo, new LinearLayout.LayoutParams(0, dp(48), 1));
        LinearLayout.LayoutParams le = new LinearLayout.LayoutParams(0, dp(48), 1);
        le.leftMargin = dp(8);
        bts.addView(ed, le);
        corpo.addView(bts, margemTopo(-1, dp(10)));
        JSONArray fs = r.optJSONArray("fluxos");
        JSONArray rodando = r.optJSONArray("rodando");
        List<String> rod = new ArrayList<>();
        for (int i = 0; rodando != null && i < rodando.length(); i++) rod.add(rodando.optString(i));
        int simples = 0, comuns = 0;
        for (int i = 0; fs != null && i < fs.length(); i++) if (fs.optJSONObject(i) != null && fs.optJSONObject(i).optBoolean("simples")) simples++; else comuns++;
        corpo.addView(titulo("Seus fluxos"));
        if (comuns == 0) corpo.addView(texto("Nenhum fluxo ainda. Comece por um modelo.", 14, false, TEXTO_2));
        if (simples > 0) {   // lembretes e rotinas são fluxos simples: moram na aba Lembretes
            TextView t = texto(Ui.qtd(simples, "lembrete fica", "lembretes ficam") + " em Lembretes ›", 13, false, Ui.ROXO);
            t.setPadding(dp(4), dp(4), 0, dp(4));
            t.setOnClickListener(v -> { if (act instanceof MainActivity) ((MainActivity) act).irPara("tarefas", "lembretes"); });
            corpo.addView(t);
        }
        for (int i = 0; fs != null && i < fs.length(); i++) {
            JSONObject f = fs.optJSONObject(i);
            if (f == null || f.optBoolean("simples")) continue;
            String id = f.optString("id");
            boolean ativo = f.optBoolean("ativo", true), roda = rod.contains(id);
            LinearLayout k = cartao();
            k.addView(texto(iconeFluxo(f) + f.optString("nome", "Fluxo"), 16, true, ativo ? Color.WHITE : TEXTO_2));
            k.addView(texto(gatilho(f.optJSONObject("gatilho")) + (ativo ? "" : " · desligado"), 12, false, ativo ? AZUL : TEXTO_2));
            k.addView(texto(etapas(f.optJSONArray("etapas")), 15, false, Color.WHITE));
            String ult = quando(f.optDouble("ultimo", 0));
            if (roda) k.addView(texto("rodando agora", 12, false, AZUL));
            else if (!ult.isEmpty()) k.addView(texto("Última vez: " + ult, 12, false, TEXTO_2));
            k.addView(linhaAcoes(
                    roda ? null : acao("Rodar", VERDE, () -> fazer("Rodando…", "✓ O fluxo começou. Acompanhe em Últimas execuções.", () ->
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
                k.addView(texto(iconeFluxo(e) + e.optString("nome"), 14, true, Color.WHITE));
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
            s.append(iconeEtapa(p.optString("tipo"))).append(": ").append(nomeExecucao(p.optString("estado")));
            String saida = semMarcas(p.optString("saida"));
            if (!saida.isEmpty()) s.append("\n").append(saida.length() > 600 ? saida.substring(0, 600) + "…" : saida);
            s.append("\n\n");
        }
        if (s.length() == 0) s.append("Sem detalhes das etapas.");
        TextView t = texto(s.toString().trim(), 13, false, Color.WHITE);
        t.setTextIsSelectable(true);
        ScrollView sv = new ScrollView(act);
        sv.addView(caixaDialogo(t));
        dialogo().setTitle(iconeFluxo(e) + e.optString("nome") + " · " + nomeExecucao(e.optString("estado")))
                .setView(sv).setPositiveButton("Fechar", null).show();
    }

    private void escolherModelo(JSONArray modelos) {
        List<JSONObject> ms = new ArrayList<>();
        List<String> nomes = new ArrayList<>();
        for (int i = 0; modelos != null && i < modelos.length(); i++) {
            JSONObject m = modelos.optJSONObject(i);
            if (m == null || m.optString("modelo").equals("branco")) continue;   // em branco: só dá para montar no computador/web
            ms.add(m);
            nomes.add(iconeFluxo(m) + m.optString("nome") + "\n" + m.optString("descricao"));
        }
        if (ms.isEmpty()) { mostrarAviso("Esse servidor não mandou modelos de fluxo.", true); return; }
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
        dialogo().setTitle(iconeFluxo(m) + "Novo fluxo")
                .setView(caixaDialogo(nome, texto("Gota que faz as etapas", 13, false, TEXTO_2), sp, info))
                .setPositiveButton("Criar", (d, w) -> {
                    try {
                        JSONObject f = new JSONObject().put("nome", nome.getText().toString().trim().isEmpty() ? m.optString("nome") : nome.getText().toString().trim())
                                .put("icone", m.optString("icone", "")).put("gatilho", m.optJSONObject("gatilho"))
                                .put("etapas", m.optJSONArray("etapas")).put("ativo", true).put("modelo", m.optString("modelo"))
                                .put("gota", gs.get(Math.max(0, sp.getSelectedItemPosition()))[0]);
                        fazer("Criando…", "✓ Fluxo criado.", () -> op("fluxo_salvar", new JSONObject().put("fluxo", f), 75_000), null);
                    } catch (Exception ignored) {}
                })
                .setNegativeButton("Cancelar", null).show();
    }

    // ---------- Lembretes (fluxos simples: "Texto → Avisar" ou "Gota → Avisar", com horário) ----------

    private static final String[][] REPETIR = {{"nao", "Uma vez"}, {"diario", "Todo dia"}, {"dias_uteis", "Dias úteis"}, {"semanal", "Toda semana"}, {"mensal", "Todo mês"}};

    private void desenharLembretes(JSONObject r) {
        corpo.removeAllViews();
        corpo.addView(texto("Lembretes avisam no chat na hora marcada; rotinas fazem um pedido para a gota e mandam a resposta. "
                + "Também dá para pedir no chat: \"me lembra amanhã às 9 de pagar a luz\".", 13, false, TEXTO_2), margemTopo(-1, dp(10)));
        corpo.addView(botao("＋ Novo lembrete", true, this::novoLembrete));
        JSONArray l = r.optJSONArray("lembretes");
        if (l == null || l.length() == 0) {
            corpo.addView(texto("Nenhum lembrete ou rotina ainda.", 14, false, TEXTO_2), margemTopo(-1, dp(14)));
            return;
        }
        List<JSONObject> lembretes = new ArrayList<>(), rotinas = new ArrayList<>();
        for (int i = 0; i < l.length(); i++) {
            JSONObject o = l.optJSONObject(i);
            if (o != null) (o.optString("tarefa").isEmpty() ? lembretes : rotinas).add(o);
        }
        for (int k = 0; k < 2; k++) {
            List<JSONObject> grupo = k == 0 ? lembretes : rotinas;
            if (grupo.isEmpty()) continue;
            corpo.addView(titulo((k == 0 ? "Lembretes" : "Rotinas") + "  " + grupo.size()));
            LinearLayout bl = bloco();
            for (JSONObject o : grupo) {
                boolean ativo = o.optBoolean("ativo", true);
                String desc = o.optString("descricao") + (ativo ? "" : " · desligado")
                        + (o.optString("tarefa").isEmpty() ? "" : "\nA gota faz: " + curto(o.optString("tarefa"), 90));
                LinearLayout row = Ui.linha(act, Ui.icone(act, k == 0 ? Icone.RELOGIO : Icone.RAIO, ativo ? Ui.TEXTO_2 : Ui.TEXTO_3, 20),
                        o.optString("texto"), desc, Ui.icone(act, Icone.SETA, Ui.TEXTO_3, 16), () -> verLembrete(o));
                if (!ativo) row.setAlpha(0.6f);
                Ui.por(bl, row);
            }
        }
    }

    private void verLembrete(JSONObject o) {
        String id = o.optString("id");
        String msg = o.optString("descricao") + (o.optString("tarefa").isEmpty() ? "" : "\n\nA gota faz: " + o.optString("tarefa"))
                + "\n\nÉ um fluxo simples: dá para mudar o horário ou as etapas no editor de fluxos.";
        dialogo().setTitle(o.optString("texto")).setMessage(msg)
                .setPositiveButton("Fechar", null)
                .setNeutralButton("Abrir no editor", (d, w) -> abrirEditor())
                .setNegativeButton("Apagar", (d, w) -> dialogo().setTitle("Apagar \"" + curto(o.optString("texto"), 40) + "\"?")
                        .setPositiveButton("Apagar", (d2, w2) -> fazer(null, null, () ->
                                op("lembrete_apagar", new JSONObject().put("id", id), 75_000), res -> {
                            mostrarAviso(res.optBoolean("ok") ? "Lembrete apagado." : "Esse lembrete já não existia (talvez já tenha sido apagado ou já tocou).", !res.optBoolean("ok"));
                            carregarAba();
                        }))
                        .setNegativeButton("Cancelar", null).show())
                .show();
    }

    /** Novo lembrete (ou rotina, com "A gota faz…"): texto, dia, hora e repetição. Vira um fluxo simples no servidor escolhido. */
    private void novoLembrete() {
        java.util.Calendar quando = java.util.Calendar.getInstance();
        quando.add(java.util.Calendar.HOUR_OF_DAY, 1);
        quando.set(java.util.Calendar.MINUTE, 0);
        String[] repetir = {"nao"};
        EditText txt = campo("Do que lembrar? (ex.: pagar a luz)", false);
        EditText tarefa = campo("Opcional: o que a gota faz na hora (ex.: resumir meus e-mails)", true);
        tarefa.setMinLines(2);
        TextView dia = acao("", Ui.TEXTO, null), hora = acao("", Ui.TEXTO, null);
        Runnable mostrar = () -> {
            dia.setText(new java.text.SimpleDateFormat("EEE, dd/MM", new Locale("pt", "BR")).format(quando.getTime()));
            hora.setText(String.format(Locale.ROOT, "%02d:%02d", quando.get(java.util.Calendar.HOUR_OF_DAY), quando.get(java.util.Calendar.MINUTE)));
        };
        mostrar.run();
        dia.setOnClickListener(v -> new android.app.DatePickerDialog(act, Ui.DIALOGO, (dp, y, m, d) -> { quando.set(y, m, d); mostrar.run(); },
                quando.get(java.util.Calendar.YEAR), quando.get(java.util.Calendar.MONTH), quando.get(java.util.Calendar.DAY_OF_MONTH)).show());
        hora.setOnClickListener(v -> new android.app.TimePickerDialog(act, Ui.DIALOGO, (tp, hh, mm) -> {
            quando.set(java.util.Calendar.HOUR_OF_DAY, hh); quando.set(java.util.Calendar.MINUTE, mm); mostrar.run(); },
                quando.get(java.util.Calendar.HOUR_OF_DAY), quando.get(java.util.Calendar.MINUTE), true).show());
        LinearLayout dh = linhaAcoes(dia, hora);
        android.view.ViewGroup reps = Ui.quebra(act, 6);
        List<TextView> chips = new ArrayList<>();
        for (String[] rp : REPETIR) {
            TextView[] t = new TextView[1];
            t[0] = pilula(rp[1], rp[0].equals(repetir[0]), () -> {
                repetir[0] = rp[0];
                for (TextView x : chips) {
                    boolean on = x == t[0];
                    GradientDrawable g = Ui.fundo(act, on ? Ui.ELEVADO : 0x00000000, 8);
                    g.setStroke(Math.max(1, dp(1)), on ? 0x33FFFFFF : Ui.BORDA);
                    x.setBackground(g);
                    x.setTextColor(on ? Ui.TEXTO : Ui.TEXTO_2);
                }
            });
            chips.add(t[0]);
            reps.addView(t[0]);
        }
        List<String[]> gs = gotasDoServidor();
        Spinner sp = escolhaDeGota(gs);
        TextView rotRep = texto("Repetir", 13, false, TEXTO_2);
        rotRep.setPadding(0, dp(12), 0, dp(6));
        AlertDialog dl = dialogo().setTitle("Novo lembrete")
                .setView(new ScrollView(act) {{ addView(caixaDialogo(txt, dh, rotRep, reps, tarefa, texto("Gota", 13, false, TEXTO_2), sp)); }})
                .setPositiveButton("Criar", null)
                .setNegativeButton("Cancelar", null).show();
        dl.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String t = txt.getText().toString().trim(), tf = tarefa.getText().toString().trim();
            if (t.isEmpty() && tf.isEmpty()) { txt.setError("Escreva do que lembrar."); txt.requestFocus(); return; }
            if (repetir[0].equals("nao") && quando.getTimeInMillis() <= System.currentTimeMillis()) {
                Toast.makeText(act, "Esse horário já passou. Escolha outro.", Toast.LENGTH_LONG).show();
                return;
            }
            String iso = new java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm", Locale.ROOT).format(quando.getTime());
            String gid = gs.get(Math.max(0, sp.getSelectedItemPosition()))[0];
            dl.dismiss();
            fazer("Criando…", null, () -> op("lembrete_criar", new JSONObject().put("texto", t).put("tarefa", tf)
                    .put("quando", iso).put("repetir", repetir[0]).put("gota", gid)
                    .put("fuso", java.util.TimeZone.getDefault().getOffset(quando.getTimeInMillis()) / 60000), 75_000), res -> {
                JSONObject lb = res.optJSONObject("lembrete");
                mostrarAviso("✓ " + (tf.isEmpty() ? "Lembrete" : "Rotina") + " criado" + (tf.isEmpty() ? "" : "a")
                        + (lb != null && !lb.optString("descricao").isEmpty() ? ": " + lb.optString("descricao") : "."), false);
                carregarAba();
            });
        });
    }

    // ---------- Uso ----------

    private LinearLayout blocoPlanos, blocoDias;

    private void carregarUso() {
        corpo.removeAllViews();
        corpo.addView(titulo("Limites dos planos"));
        blocoPlanos = new LinearLayout(act);
        blocoPlanos.setOrientation(LinearLayout.VERTICAL);
        blocoPlanos.addView(texto("Perguntando aos provedores…", 14, false, TEXTO_2));
        corpo.addView(blocoPlanos);
        blocoDias = new LinearLayout(act);
        blocoDias.setOrientation(LinearLayout.VERTICAL);
        blocoDias.addView(texto("Carregando…", 14, false, TEXTO_2));
        corpo.addView(blocoDias);
        int g = geracao;
        // os 30 dias são rápidos; os limites dos planos vêm dos provedores e demoram: cada um no seu tempo
        new Thread(() -> {
            try {
                JSONObject r = op("uso", new JSONObject().put("sem_planos", true), 75_000);
                act.runOnUiThread(() -> { if (g == geracao) desenharDias(r); });
            } catch (Exception e) {
                String m = amigavel(e.getMessage());
                act.runOnUiThread(() -> { if (g == geracao) { blocoDias.removeAllViews(); blocoDias.addView(texto(m, 14, false, AMARELO)); } });
            }
        }).start();
        new Thread(() -> {
            try {
                JSONObject r = op("uso", new JSONObject().put("so_planos", true), 90_000);
                act.runOnUiThread(() -> { if (g == geracao) desenharPlanos(r.optJSONArray("planos")); });
            } catch (Exception e) {
                String m = amigavel(e.getMessage());
                act.runOnUiThread(() -> { if (g == geracao) { blocoPlanos.removeAllViews(); blocoPlanos.addView(texto(m, 14, false, AMARELO)); } });
            }
        }).start();
    }

    private void desenharPlanos(JSONArray ps) {
        blocoPlanos.removeAllViews();
        if (ps == null || ps.length() == 0) { blocoPlanos.addView(texto("Nenhuma conta do Claude ou do ChatGPT conectada nesse servidor.", 14, false, TEXTO_2)); return; }
        LinearLayout bl = Ui.bloco(act);
        blocoPlanos.addView(bl);
        for (int i = 0; i < ps.length(); i++) {
            JSONObject c = ps.optJSONObject(i);
            if (c == null) continue;
            LinearLayout k = linhaBloco();
            k.addView(Ui.umaLinha(Ui.texto(act, c.optString("conta"), 14, true, Ui.TEXTO)));
            JSONArray its = c.optJSONArray("itens");
            if (its == null || its.length() == 0) k.addView(texto("sem dados", 13, false, TEXTO_2));
            for (int j = 0; its != null && j < its.length(); j++) {
                JSONObject it = its.optJSONObject(j);
                int pct = Math.max(0, Math.min(100, it.optInt("pct")));
                String renova = it.optString("renova");
                LinearLayout l = new LinearLayout(act);
                l.setGravity(Gravity.CENTER_VERTICAL);
                l.setPadding(0, dp(6), 0, dp(2));
                l.addView(Ui.umaLinha(Ui.texto(act, it.optString("nome") + (renova.isEmpty() ? "" : " · renova " + renova), 12.5f, false, Ui.TEXTO_2)),
                        new LinearLayout.LayoutParams(0, -2, 1));
                l.addView(Ui.texto(act, pct + "%", 13, true, pct >= 90 ? VERMELHO : pct >= 70 ? AMARELO : Ui.TEXTO));
                k.addView(l);
                k.addView(barra(pct, pct >= 90 ? 0xFFF87171 : pct >= 70 ? 0xFFFBBF24 : 0xFFBDBDC2), new LinearLayout.LayoutParams(-1, dp(4)));
            }
            if (!c.optString("obs").isEmpty()) k.addView(texto("(" + c.optString("obs") + ")", 12, false, TEXTO_2));
            Ui.por(bl, k);
        }
    }

    /** Barra fina de porcentagem (trilho elevado + preenchimento). */
    private View barra(int pct, int cor) {
        FrameLayout f = new FrameLayout(act);
        f.setBackground(fundo(CARTAO_2, 2));
        View v = new View(act);
        v.setBackground(fundo(cor, 2));
        f.addView(v, new FrameLayout.LayoutParams(0, -1));
        f.addOnLayoutChangeListener((x, l, t, r, b, ol, ot, or, ob) -> {
            int w = Math.round((r - l) * pct / 100f);
            if (v.getLayoutParams().width != w) { v.getLayoutParams().width = w; v.post(v::requestLayout); }
        });
        return f;
    }

    private void desenharDias(JSONObject r) {
        blocoDias.removeAllViews();
        JSONArray dias = r.optJSONArray("dias");
        long msgs = 0, tokens = 0;
        double custo = 0;
        int max = 1;
        for (int i = 0; dias != null && i < dias.length(); i++) {
            JSONObject d = dias.optJSONObject(i);
            msgs += d.optLong("msgs"); tokens += d.optLong("tokens");
            max = Math.max(max, d.optInt("msgs"));
        }
        // custo = só o das APIs pagas por uso; as assinaturas (Claude e ChatGPT do seu plano) não cobram por resposta
        JSONArray ps = r.optJSONArray("provedores");
        for (int i = 0; ps != null && i < ps.length(); i++) {
            JSONObject p = ps.optJSONObject(i);
            if (p != null && !assinatura(p.optString("provedor"))) custo += p.optDouble("custo", 0);
        }
        blocoDias.addView(titulo("Últimos 30 dias"));
        LinearLayout bl = Ui.bloco(act);
        blocoDias.addView(bl);
        // números em destaque, lado a lado (como o topo da tela Uso do PC)
        LinearLayout nums = new LinearLayout(act);
        nums.setPadding(dp(14), dp(12), dp(14), dp(10));
        nums.addView(numero(custo > 0 ? dolar(custo) : "—", "custo das APIs"), new LinearLayout.LayoutParams(0, -2, 1));
        nums.addView(numero(String.valueOf(msgs), msgs == 1 ? "mensagem" : "mensagens"), new LinearLayout.LayoutParams(0, -2, 1));
        nums.addView(numero(compacto(tokens), "tokens"), new LinearLayout.LayoutParams(0, -2, 1));
        Ui.por(bl, nums);
        // barrinhas por dia (altura = mensagens)
        LinearLayout graf = linhaBloco();
        LinearLayout barras = new LinearLayout(act);
        barras.setGravity(Gravity.BOTTOM);
        for (int i = 0; dias != null && i < dias.length(); i++) {
            int n = dias.optJSONObject(i).optInt("msgs");
            View b = new View(act);
            b.setBackground(fundo(n > 0 ? 0xFFBDBDC2 : CARTAO_2, 2));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, Math.max(dp(2), dp(64) * n / max), 1);
            lp.setMargins(dp(1), 0, dp(1), 0);
            barras.addView(b, lp);
        }
        graf.addView(barras, new LinearLayout.LayoutParams(-1, dp(66)));
        if (dias != null && dias.length() > 0) {
            LinearLayout datas = new LinearLayout(act);
            TextView a = texto(dataCurta(dias.optJSONObject(0).optString("dia")), 11, false, TEXTO_2);
            TextView z = texto("hoje", 11, false, TEXTO_2);
            z.setGravity(Gravity.END);
            datas.addView(a, new LinearLayout.LayoutParams(0, -2, 1));
            datas.addView(z, new LinearLayout.LayoutParams(0, -2, 1));
            graf.addView(datas);
        }
        Ui.por(bl, graf);

        if (ps != null && ps.length() > 0) {
            blocoDias.addView(titulo("Por provedor"));
            LinearLayout t = Ui.bloco(act);
            blocoDias.addView(t);
            Ui.por(t, cabecalhoTabela("Provedor", "Msgs", "Tokens", "Custo"));
            for (int i = 0; i < ps.length(); i++) {
                JSONObject p = ps.optJSONObject(i);
                double cu = p.optDouble("custo", 0);
                String vc = assinatura(p.optString("provedor")) ? "no plano" : cu > 0 ? dolar(cu) : "—";
                Ui.por(t, linhaTabela(p.optString("nome", p.optString("provedor")), Ui.TEXTO, String.valueOf(p.optInt("msgs")),
                        compacto(p.optLong("tin") + p.optLong("tout")), vc));
            }
        }
        JSONArray gs = r.optJSONArray("gotas");
        if (gs != null && gs.length() > 0) {
            blocoDias.addView(titulo("Por gota"));
            LinearLayout t = Ui.bloco(act);
            blocoDias.addView(t);
            for (int i = 0; i < Math.min(gs.length(), 12); i++) {
                JSONObject g = gs.optJSONObject(i);
                Ui.por(t, linhaTabela(g.optString("nome"), Ui.TEXTO, Ui.qtd(g.optInt("msgs"), "mensagem", "mensagens")));
            }
        }
        if (msgs == 0) blocoDias.addView(texto("Ainda sem uso registrado nesse servidor (a contagem começou nesta versão).", 13, false, TEXTO_2));
    }

    /** Valor em dólar no formato daqui: "US$ 1.234,56". */
    static String dolar(double v) { return "US$ " + String.format(new Locale("pt", "BR"), "%,.2f", v); }

    /** Claude e ChatGPT pelo seu plano: assinatura mensal, sem custo por resposta. */
    private static boolean assinatura(String provedor) { return "claude".equals(provedor) || "codex".equals(provedor); }

    private LinearLayout numero(String valor, String rotulo) {
        LinearLayout l = new LinearLayout(act);
        l.setOrientation(LinearLayout.VERTICAL);
        l.addView(Ui.umaLinha(Ui.texto(act, valor, 19, true, Ui.TEXTO)));
        l.addView(Ui.texto(act, rotulo, 12, false, Ui.TEXTO_2));
        return l;
    }

    private LinearLayout cabecalhoTabela(String rotulo, String... cols) {
        LinearLayout l = linhaTabela(rotulo, Ui.TEXTO_3, cols);
        l.setMinimumHeight(dp(34));
        for (int i = 0; i < l.getChildCount(); i++) {
            TextView t = (TextView) l.getChildAt(i);
            t.setTextColor(Ui.TEXTO_3);
            t.setTextSize(11.5f);
            t.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL));
        }
        return l;
    }

    private static String compacto(long n) {
        if (n >= 1_000_000) return String.format(Locale.ROOT, "%.1f mi", n / 1e6).replace('.', ',');
        if (n >= 10_000) return (n / 1000) + " mil";
        return String.format(new Locale("pt", "BR"), "%,d", n);
    }

    private static String dataCurta(String iso) {
        return iso.length() >= 10 ? iso.substring(8, 10) + "/" + iso.substring(5, 7) : iso;
    }

    // ---------- Biblioteca ----------

    private static final String[][] TIPOS = {{"", "Tudo"}, {"imagem", "Imagens"}, {"documento", "Documentos"},
            {"planilha", "Planilhas"}, {"audio", "Áudios"}, {"video", "Vídeos"}, {"codigo", "Código"}, {"outro", "Outros"}};

    private JSONObject bibArgs() {
        try { return new JSONObject().put("tipo", bibTipo).put("busca", bibBusca); } catch (Exception e) { return new JSONObject(); }
    }

    /** Ícone de traço do tipo de arquivo. */
    private static int iconeTipo(String t) {
        switch (t) {
            case "imagem": case "video": return Icone.IMAGEM;
            case "planilha": return Icone.USO;
            case "audio": return Icone.SOM;
            case "codigo": return Icone.TECLADO;
            case "documento": return Icone.DOCUMENTO;
            default: return Icone.CLIPE;
        }
    }

    private void desenharBiblioteca(JSONObject r) {
        corpo.removeAllViews();
        corpo.addView(texto("Os arquivos que as gotas criaram ou receberam. Toque para abrir ou compartilhar.", 13, false, TEXTO_2), margemTopo(-1, dp(12)));
        JSONObject cont = r.optJSONObject("contagem");
        LinearLayout tipos = new LinearLayout(act);
        for (String[] t : TIPOS) {
            int n = t[0].isEmpty() ? r.optInt("total") : cont == null ? 0 : cont.optInt(t[0]);
            if (n == 0 && !t[0].isEmpty() && !t[0].equals(bibTipo)) continue;
            porPilula(tipos, pilula(t[1] + "  " + n, t[0].equals(bibTipo), () -> { bibTipo = t[0]; carregarAba(); }));
        }
        corpo.addView(rolavel(tipos), margemTopo(-1, dp(8)));
        EditText[] be = new EditText[1];
        LinearLayout busca = Ui.busca(act, "Buscar pelo nome…", be);
        be[0].setText(bibBusca);
        be[0].setOnEditorActionListener((v, a, ev) -> { bibBusca = be[0].getText().toString().trim(); carregarAba(); return true; });
        corpo.addView(busca, margemTopo(-1, dp(10)));
        JSONArray l = r.optJSONArray("arquivos");
        if (l == null || l.length() == 0) {
            corpo.addView(texto(bibBusca.isEmpty() ? "Nenhum arquivo ainda." : "Nada encontrado com \"" + bibBusca + "\".", 14, false, TEXTO_2), margemTopo(-1, dp(12)));
            return;
        }
        corpo.addView(new View(act), new LinearLayout.LayoutParams(1, dp(8)));
        LinearLayout bl = bloco();
        for (int i = 0; i < Math.min(l.length(), 200); i++) {
            JSONObject a = l.optJSONObject(i);
            if (a == null) continue;
            View ic = Ui.icone(act, iconeTipo(a.optString("tipo")), Ui.TEXTO_2, 20);
            LinearLayout k = Ui.linha(act, ic, a.optString("nome"),
                    a.optString("origem") + " · " + tamanho(a.optLong("tamanho")) + " · " + quando(a.optDouble("t", 0)), null,
                    () -> abrirArquivo(a.optString("caminho"), a.optString("nome")));
            Ui.umaLinha((TextView) ((LinearLayout) k.getChildAt(1)).getChildAt(0));
            Ui.umaLinha((TextView) ((LinearLayout) k.getChildAt(1)).getChildAt(1));
            Ui.por(bl, k);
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
                    JSONObject r = Cerebro.chamar(act, "/servidores/arquivo", new JSONObject().put("servidor", serv).put("caminho", caminho), 150_000, null);
                    if (!r.optString("erro").isEmpty()) throw new Exception(amigavel(r.optString("erro")));
                    c = r.optString("caminho");
                }
                java.io.File f;
                if (c.startsWith("/sdcard/") || c.startsWith("/storage/")) f = Acoes.arquivo(new JSONObject().put("caminho", c));
                else f = copiarParaDownload(c, nome);
                mostrarAviso("", false);
                java.io.File ff = f;
                String tipo = Acoes.tipo(f);
                android.media.MediaScannerConnection.scanFile(act, new String[]{f.getPath()}, new String[]{tipo}, (cam, uri) -> act.runOnUiThread(() -> {
                    if (uri == null) { mostrarAviso("O Android não achou o arquivo.", true); return; }
                    Intent ver = new Intent(Intent.ACTION_VIEW).setDataAndType(uri, tipo).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    Intent env = new Intent(Intent.ACTION_SEND).setType(tipo).putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    Intent esc = Intent.createChooser(ver, ff.getName()).putExtra(Intent.EXTRA_INITIAL_INTENTS, new android.os.Parcelable[]{
                            Intent.createChooser(env, "Compartilhar")}).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    try { act.startActivity(esc); }
                    catch (Exception e) { mostrarAviso("Não achei um app para abrir esse arquivo.", true); }
                }));
            } catch (Exception e) { mostrarAviso("Não consegui abrir: " + amigavel(e.getMessage()), true); }
        }).start();
    }

    /** Arquivo de dentro do Linux da Gota (área privada do app) → Download/Gota, onde os outros apps conseguem abrir. */
    private java.io.File copiarParaDownload(String caminhoLinux, String nome) throws Exception {
        java.io.File raiz = Linux.raiz(act).getCanonicalFile();
        java.io.File origem = new java.io.File(raiz, caminhoLinux.startsWith("/") ? caminhoLinux.substring(1) : caminhoLinux).getCanonicalFile();
        if (!origem.getPath().startsWith(raiz.getPath() + "/") || !origem.isFile()) throw new Exception("o arquivo não existe mais");
        if (!android.os.Environment.isExternalStorageManager())
            throw new Exception("permita os arquivos da Gota (Ajustes › Geral › Organizar seus arquivos) para abrir arquivos recebidos");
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
                + "(ou peça para a gota).", 13, false, TEXTO_2), margemTopo(-1, dp(12)));
        JSONObject res = r.optJSONObject("resumo");
        if (res != null) {
            LinearLayout bl = bloco();
            ((LinearLayout.LayoutParams) bl.getLayoutParams()).topMargin = dp(10);
            LinearLayout nums = new LinearLayout(act);
            nums.setPadding(dp(14), dp(12), dp(14), dp(10));
            nums.addView(numero(reais(res.optDouble("recebido_mes", 0)), "recebido no mês"), new LinearLayout.LayoutParams(0, -2, 1));
            nums.addView(numero(reais(res.optDouble("a_receber", 0)), "a receber"), new LinearLayout.LayoutParams(0, -2, 1));
            double atr = res.optDouble("atrasado", 0);
            LinearLayout na = numero(reais(atr), "atrasado");
            if (atr > 0) ((TextView) na.getChildAt(0)).setTextColor(VERMELHO);
            nums.addView(na, new LinearLayout.LayoutParams(0, -2, 1));
            Ui.por(bl, nums);
            Ui.por(bl, linhaTabela(Ui.qtd(res.optInt("clientes"), "cliente", "clientes") + " · " + res.optInt("leads") + " em negociação", Ui.TEXTO_2));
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
            corpo.addView(titulo("Pagamentos em aberto  " + abertos.size()));
            LinearLayout bl = bloco();
            Ui.por(bl, cabecalhoTabela("Descrição", "Vence", "Valor"));
            for (JSONObject p : abertos) {
                boolean atrasado = p.optString("estado_visto").equals("atrasado");
                String quem = nomes.getOrDefault(p.optString("cliente"), "");
                double v = 0;
                try { v = Double.parseDouble(p.optString("valor", "0")); } catch (Exception ignored) {}
                String venc = p.optString("vencimento");
                LinearLayout k = linhaTabela(p.optString("descricao", "Pagamento") + (quem.isEmpty() ? "" : " · " + quem), Ui.TEXTO,
                        venc.length() >= 10 ? venc.substring(8, 10) + "/" + venc.substring(5, 7) : "—", reais(v));
                if (atrasado) ((TextView) k.getChildAt(1)).setTextColor(VERMELHO);
                Ui.por(bl, k);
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
            corpo.addView(titulo(nomeEtapa(et) + "  " + doGrupo.size()));
            LinearLayout bl = bloco();
            for (JSONObject c : doGrupo) {
                String contato = (c.optString("telefone") + "  " + c.optString("email")).trim();
                String notas = c.optString("notas");
                String sub = contato.isEmpty() ? curto(notas, 90) : contato;
                TextView inicial = Ui.texto(act, c.optString("nome", "?").isEmpty() ? "?" : c.optString("nome").substring(0, 1).toUpperCase(Locale.ROOT), 13, true, Ui.TEXTO);
                inicial.setGravity(Gravity.CENTER);
                inicial.setBackground(Ui.circulo(CARTAO_2));
                inicial.setLayoutParams(new LinearLayout.LayoutParams(dp(30), dp(30)));
                LinearLayout k = Ui.linha(act, inicial, c.optString("nome") + (c.optString("empresa").isEmpty() ? "" : " · " + c.optString("empresa")), sub,
                        notas.isEmpty() ? null : Ui.icone(act, Icone.SETA, Ui.TEXTO_3, 16),
                        notas.isEmpty() ? null : () -> dialogo().setTitle(c.optString("nome")).setMessage(notas).setPositiveButton("Fechar", null).show());
                Ui.por(bl, k);
            }
        }
    }
}

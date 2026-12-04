package app.gota;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.InputType;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

/**
 * Peças de interface no padrão da janela do PC: paleta grafite, linhas planas separadas por fios finos,
 * cabeçalhos de grupo pequenos, abas sublinhadas, botão principal claro e secundário com contorno.
 * O violeta (ROXO) é só para destaques (aba ativa, contador de não lidas).
 */
final class Ui {
    private Ui() {}

    static final int FUNDO = 0xFF171719, PAINEL = 0xFF212124, ELEVADO = 0xFF29292D, BORDA = 0x14FFFFFF,
            TEXTO = 0xEBFFFFFF, TEXTO_2 = 0x8CFFFFFF, TEXTO_3 = 0x5CFFFFFF, CLARO = 0xFFECECEC, ESCURO = 0xFF161618,
            ROXO = 0xFFA78BFA, VERDE = 0xFF4ADE80, VERDE_T = 0xFF86EFAC, VERMELHO = 0xFFF87171, AMARELO = 0xFFFCD34D,
            LARANJA = 0xFFFDBA74;
    static final int DIALOGO = R.style.Gota_Dialogo;

    static int dp(Context c, float v) { return Math.round(v * c.getResources().getDisplayMetrics().density); }

    static AlertDialog.Builder dialogo(Context c) { return new AlertDialog.Builder(c, DIALOGO); }

    /** Plural de verdade (sem "(s)"): qtd(1, "dia", "dias") = "1 dia"; qtd(3, ...) = "3 dias". */
    static String qtd(int n, String um, String varios) { return n == 1 ? "1 " + um : n + " " + varios; }

    static TextView texto(Context c, String s, float tam, boolean medio, int cor) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(tam);
        t.setTextColor(cor);
        if (medio) t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return t;
    }

    static TextView umaLinha(TextView t) {
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        return t;
    }

    /** Cabeçalho de grupo: pequeno, cinza, semibold (como "Você", "Avisos" nas Configurações do PC). */
    static TextView grupo(Context c, String s) {
        TextView t = texto(c, s, 12.5f, true, TEXTO_2);
        t.setPadding(dp(c, 4), dp(c, 18), dp(c, 4), dp(c, 6));
        return t;
    }

    static GradientDrawable fundo(Context c, int cor, float raio) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(cor);
        g.setCornerRadius(dp(c, raio));
        return g;
    }

    static GradientDrawable contorno(Context c, int cor, float raio) {
        GradientDrawable g = fundo(c, cor, raio);
        g.setStroke(Math.max(1, dp(c, 1)), BORDA);
        return g;
    }

    static GradientDrawable circulo(int cor) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(cor);
        return g;
    }

    /** Fundo que acende de leve ao tocar (sem contorno colorido). */
    static RippleDrawable toque(Context c, int cor, float raio) {
        GradientDrawable base = cor == 0 ? null : fundo(c, cor, raio);
        return new RippleDrawable(ColorStateList.valueOf(0x1FFFFFFF), base, fundo(c, Color.WHITE, raio));
    }

    /** Botão: principal = claro com texto quase preto; secundário = contorno fino. Altura 40dp, raio 8dp. */
    static TextView botao(Context c, String s, boolean principal, Runnable acao) {
        TextView b = texto(c, s, 14, true, principal ? ESCURO : TEXTO);
        b.setGravity(Gravity.CENTER);
        b.setSingleLine(true);
        GradientDrawable g = principal ? fundo(c, CLARO, 8) : contorno(c, 0x00000000, 8);
        if (!principal) g.setStroke(Math.max(1, dp(c, 1)), 0x29FFFFFF);
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(principal ? 0x22000000 : 0x1FFFFFFF), g, null));
        b.setPadding(dp(c, 14), 0, dp(c, 14), 0);
        b.setMinHeight(dp(c, 40));
        b.setOnClickListener(v -> { if (acao != null) acao.run(); });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, dp(c, 40));
        lp.topMargin = dp(c, 10);
        b.setLayoutParams(lp);
        return b;
    }

    /** Botão pequeno para a direita de uma linha (ex.: "Ligar", "Abrir"). */
    static TextView botaoLinha(Context c, String s, boolean principal, Runnable acao) {
        TextView b = botao(c, s, principal, acao);
        b.setTextSize(13);
        b.setPadding(dp(c, 12), 0, dp(c, 12), 0);
        b.setLayoutParams(new LinearLayout.LayoutParams(-2, dp(c, 32)));
        b.setMinHeight(dp(c, 32));
        return b;
    }

    static View fio(Context c) {
        View v = new View(c);
        v.setBackgroundColor(BORDA);
        v.setLayoutParams(new LinearLayout.LayoutParams(-1, Math.max(1, dp(c, 1))));
        return v;
    }

    /** Bloco de linhas: painel com contorno fino e raio 10dp; as linhas são separadas por fios (ver por()). */
    static LinearLayout bloco(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setBackground(contorno(c, PAINEL, 10));
        l.setClipToOutline(true);
        return l;
    }

    /** Põe a linha no bloco, com um fio antes quando não é a primeira. */
    static void por(LinearLayout bloco, View linha) {
        if (bloco.getChildCount() > 0) {
            View f = fio(c(bloco));
            ((LinearLayout.LayoutParams) f.getLayoutParams()).leftMargin = dp(c(bloco), 14);
            bloco.addView(f);
        }
        bloco.addView(linha);
    }

    private static Context c(View v) { return v.getContext(); }

    /**
     * Linha "título + descrição + controle à direita" (56–64dp). esquerda: ícone/avatar (ou null).
     * toque: ação ao tocar a linha (ou null).
     */
    static LinearLayout linha(Context c, View esquerda, String titulo, String descricao, View direita, Runnable toque) {
        LinearLayout l = new LinearLayout(c);
        l.setGravity(Gravity.CENTER_VERTICAL);
        l.setBaselineAligned(false);
        l.setMinimumHeight(dp(c, 56));
        l.setPadding(dp(c, 14), dp(c, 10), dp(c, 12), dp(c, 10));
        if (esquerda != null) {
            LinearLayout.LayoutParams le = esquerda.getLayoutParams() instanceof LinearLayout.LayoutParams
                    ? (LinearLayout.LayoutParams) esquerda.getLayoutParams() : new LinearLayout.LayoutParams(dp(c, 20), dp(c, 20));
            le.rightMargin = dp(c, 12);
            l.addView(esquerda, le);
        }
        LinearLayout t = new LinearLayout(c);
        t.setOrientation(LinearLayout.VERTICAL);
        TextView tt = texto(c, titulo, 14.5f, false, TEXTO);
        t.addView(tt);
        if (descricao != null && !descricao.isEmpty()) {
            TextView d = texto(c, descricao, 12.5f, false, TEXTO_2);
            d.setPadding(0, dp(c, 2), 0, 0);
            t.addView(d);
        }
        l.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
        if (direita != null) {
            LinearLayout.LayoutParams ld = direita.getLayoutParams() instanceof LinearLayout.LayoutParams
                    ? (LinearLayout.LayoutParams) direita.getLayoutParams() : new LinearLayout.LayoutParams(-2, -2);
            ld.leftMargin = dp(c, 10);
            l.addView(direita, ld);
        }
        if (toque != null) {
            l.setBackground(toque(c, 0, 0));
            l.setOnClickListener(v -> toque.run());
        }
        return l;
    }

    /** Texto de estado à direita de uma linha (ex.: "✓ permitido" em verde, "ligar" em cinza). */
    static TextView estado(Context c, String s, boolean ok) {
        return texto(c, s, 13, ok, ok ? VERDE_T : TEXTO_2);
    }

    static Switch chave(Context c, boolean valor, java.util.function.Consumer<Boolean> mudou) {
        Switch s = new Switch(c);
        s.setChecked(valor);
        s.setOnCheckedChangeListener((b, v) -> mudou.accept(v));
        return s;
    }

    static Icone icone(Context c, int tipo, int cor, int tamDp) {
        Icone i = new Icone(c, tipo, cor);
        i.setLayoutParams(new LinearLayout.LayoutParams(dp(c, tamDp), dp(c, tamDp)));
        return i;
    }

    /** Botão só de ícone (32dp, fundo que acende ao tocar). */
    static Icone botaoIcone(Context c, int tipo, String descricao, Runnable acao) {
        Icone i = new Icone(c, tipo, TEXTO);
        i.setContentDescription(descricao);
        i.setPadding(dp(c, 6), dp(c, 6), dp(c, 6), dp(c, 6));
        i.setBackground(toque(c, 0, 8));
        i.setOnClickListener(v -> acao.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(c, 36), dp(c, 36));
        lp.leftMargin = dp(c, 2);
        i.setLayoutParams(lp);
        return i;
    }

    static View ponto(Context c, int cor, int tamDp) {
        View v = new View(c);
        v.setBackground(circulo(cor));
        v.setLayoutParams(new LinearLayout.LayoutParams(dp(c, tamDp), dp(c, tamDp)));
        return v;
    }

    /** Etiqueta pequena (papel da gota, versão, "oculta"…). */
    static TextView etiqueta(Context c, String s) {
        TextView t = texto(c, s, 11, false, TEXTO_2);
        t.setSingleLine(true);
        t.setBackground(fundo(c, ELEVADO, 4));
        t.setPadding(dp(c, 6), dp(c, 1), dp(c, 6), dp(c, 1));
        return t;
    }

    /** Abas sublinhadas (Todos | Não lidas; Tópicos | Fluxos | …). itens: {id, rótulo}. */
    static HorizontalScrollView abas(Context c, String[][] itens, String ativa, java.util.function.Consumer<String> escolher) {
        HorizontalScrollView r = new HorizontalScrollView(c);
        r.setHorizontalScrollBarEnabled(false);
        r.setOverScrollMode(View.OVER_SCROLL_NEVER);
        r.setHorizontalFadingEdgeEnabled(true);   // esmaecido na borda: mostra que tem mais abas para o lado
        r.setFadingEdgeLength(dp(c, 32));
        LinearLayout l = new LinearLayout(c);
        l.setBaselineAligned(false);
        View[] sel = {null};
        for (String[] a : itens) {
            boolean on = a[0].equals(ativa);
            LinearLayout col = new LinearLayout(c);
            col.setOrientation(LinearLayout.VERTICAL);
            col.setGravity(Gravity.CENTER_HORIZONTAL);
            TextView t = texto(c, a[1], 14, on, on ? TEXTO : TEXTO_2);
            t.setSingleLine(true);
            t.setPadding(dp(c, 2), dp(c, 8), dp(c, 2), dp(c, 8));
            col.addView(t);
            View sub = new View(c);
            sub.setBackground(fundo(c, on ? TEXTO : 0x00000000, 1));
            col.addView(sub, new LinearLayout.LayoutParams(-1, dp(c, 2)));
            col.setOnClickListener(v -> escolher.accept(a[0]));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            lp.rightMargin = dp(c, 18);
            l.addView(col, lp);
            if (on) sel[0] = col;
        }
        r.addView(l, new FrameLayout.LayoutParams(-2, -2));
        if (sel[0] != null) r.post(() -> {
            View v = sel[0];
            if (v.getRight() > r.getWidth() + r.getScrollX() || v.getLeft() < r.getScrollX()) r.scrollTo(Math.max(0, v.getLeft() - dp(c, 24)), 0);
        });
        return r;
    }

    /** Fileira que quebra linha (como texto): os filhos vão lado a lado e descem quando não cabem. */
    static ViewGroup quebra(Context c, int espacoDp) {
        final int esp = dp(c, espacoDp);
        return new ViewGroup(c) {
            @Override protected void onMeasure(int wm, int hm) {
                int larg = MeasureSpec.getSize(wm), x = 0, y = 0, alt = 0;
                for (int i = 0; i < getChildCount(); i++) {
                    View v = getChildAt(i);
                    if (v.getVisibility() == GONE) continue;
                    v.measure(MeasureSpec.makeMeasureSpec(larg, MeasureSpec.AT_MOST), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
                    if (x > 0 && x + v.getMeasuredWidth() > larg) { x = 0; y += alt + esp; alt = 0; }
                    x += v.getMeasuredWidth() + esp;
                    alt = Math.max(alt, v.getMeasuredHeight());
                }
                setMeasuredDimension(larg, y + alt);
            }
            @Override protected void onLayout(boolean m, int l, int t, int r, int b) {
                int larg = r - l, x = 0, y = 0, alt = 0;
                for (int i = 0; i < getChildCount(); i++) {
                    View v = getChildAt(i);
                    if (v.getVisibility() == GONE) continue;
                    if (x > 0 && x + v.getMeasuredWidth() > larg) { x = 0; y += alt + esp; alt = 0; }
                    v.layout(x, y, x + v.getMeasuredWidth(), y + v.getMeasuredHeight());
                    x += v.getMeasuredWidth() + esp;
                    alt = Math.max(alt, v.getMeasuredHeight());
                }
            }
        };
    }

    /** Abas + fio fino embaixo, como na janela do PC. */
    static LinearLayout abasComFio(Context c, String[][] itens, String ativa, java.util.function.Consumer<String> escolher) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        l.addView(abas(c, itens, ativa, escolher), new LinearLayout.LayoutParams(-1, -2));
        l.addView(fio(c));
        return l;
    }

    /** Controle segmentado (ex.: Esquerda | Direita). */
    static LinearLayout segmentos(Context c, String[][] itens, String ativo, java.util.function.Consumer<String> escolher) {
        LinearLayout l = new LinearLayout(c);
        l.setBackground(contorno(c, PAINEL, 8));
        l.setPadding(dp(c, 2), dp(c, 2), dp(c, 2), dp(c, 2));
        java.util.List<TextView> ts = new java.util.ArrayList<>();
        for (String[] a : itens) {
            TextView t = texto(c, a[1], 13, true, TEXTO_2);
            t.setGravity(Gravity.CENTER);
            t.setPadding(dp(c, 12), dp(c, 6), dp(c, 12), dp(c, 6));
            t.setTag(a[0]);
            ts.add(t);
            t.setOnClickListener(v -> {
                for (TextView x : ts) {
                    boolean on = x.getTag().equals(a[0]);
                    x.setTextColor(on ? TEXTO : TEXTO_2);
                    x.setBackground(on ? fundo(c, ELEVADO, 6) : null);
                }
                escolher.accept(a[0]);
            });
            boolean on = a[0].equals(ativo);
            t.setTextColor(on ? TEXTO : TEXTO_2);
            if (on) t.setBackground(fundo(c, ELEVADO, 6));
            l.addView(t);
        }
        return l;
    }

    static EditText campo(Context c, String dica, String valor) {
        EditText e = new EditText(c);
        e.setHint(dica);
        if (valor != null) e.setText(valor);
        e.setTextColor(TEXTO);
        e.setHintTextColor(TEXTO_3);
        e.setTextSize(14.5f);
        e.setBackground(contorno(c, PAINEL, 8));
        e.setPadding(dp(c, 12), dp(c, 10), dp(c, 12), dp(c, 10));
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        return e;
    }

    /** Campo de busca com lupa (altura 40dp). */
    static LinearLayout busca(Context c, String dica, EditText[] saida) {
        LinearLayout l = new LinearLayout(c);
        l.setGravity(Gravity.CENTER_VERTICAL);
        l.setBackground(contorno(c, PAINEL, 8));
        l.setPadding(dp(c, 10), 0, dp(c, 6), 0);
        l.addView(icone(c, Icone.BUSCA, TEXTO_3, 18));
        EditText e = new EditText(c);
        e.setHint(dica);
        e.setTextColor(TEXTO);
        e.setHintTextColor(TEXTO_3);
        e.setTextSize(14);
        e.setSingleLine(true);
        e.setBackground(null);
        e.setPadding(dp(c, 8), 0, 0, 0);
        e.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
        l.addView(e, new LinearLayout.LayoutParams(0, dp(c, 40), 1));
        if (saida != null) saida[0] = e;
        return l;
    }

    /** Raiz rolável centralizada (largura máxima) que respeita as barras do sistema e o teclado. */
    static ScrollView tela(Activity a, LinearLayout conteudo, int largMaxDp) {
        ScrollView sv = new ScrollView(a);
        sv.setBackgroundColor(FUNDO);
        sv.setFillViewport(true);
        FrameLayout centro = new FrameLayout(a);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(Math.min(dp(a, largMaxDp), a.getResources().getDisplayMetrics().widthPixels), -2);
        lp.gravity = Gravity.CENTER_HORIZONTAL;
        centro.addView(conteudo, lp);
        sv.addView(centro);
        sv.setOnApplyWindowInsetsListener((v, ins) -> {
            android.graphics.Insets bs = ins.getInsets(android.view.WindowInsets.Type.systemBars() | android.view.WindowInsets.Type.ime());
            v.setPadding(bs.left, bs.top, bs.right, bs.bottom);
            return android.view.WindowInsets.CONSUMED;
        });
        return sv;
    }

    /** Topo de tela: ‹ voltar (opcional), título e um espaço à direita para botões. Devolve a linha para pôr ações. */
    static LinearLayout topo(Activity a, String titulo, boolean voltar) {
        LinearLayout l = new LinearLayout(a);
        l.setGravity(Gravity.CENTER_VERTICAL);
        l.setMinimumHeight(dp(a, 48));
        if (voltar) {
            Icone v = botaoIcone(a, Icone.VOLTAR, "Voltar", a::onBackPressed);
            ((LinearLayout.LayoutParams) v.getLayoutParams()).leftMargin = -dp(a, 8);
            l.addView(v);
        }
        TextView t = texto(a, titulo, 20, true, TEXTO);
        t.setPadding(voltar ? dp(a, 4) : 0, 0, 0, 0);
        umaLinha(t);
        l.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
        return l;
    }

    /** Faixa de aviso discreta (verde = ok, vermelho = erro). */
    static TextView aviso(Context c) {
        TextView t = texto(c, "", 13.5f, false, VERDE_T);
        t.setVisibility(View.GONE);
        t.setBackground(contorno(c, PAINEL, 8));
        t.setPadding(dp(c, 12), dp(c, 9), dp(c, 12), dp(c, 9));
        return t;
    }

    static LinearLayout.LayoutParams margem(int largura, int topoPx) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(largura, -2);
        lp.topMargin = topoPx;
        return lp;
    }

    /** Tira emoji/símbolos do começo de um rótulo ("🔎 O que é isso?" -> "O que é isso?"): no padrão do PC, sem emoji como ícone. */
    static String semEmoji(String s) {
        if (s == null) return "";
        int i = 0;
        while (i < s.length()) {
            int cp = s.codePointAt(i);
            if (Character.isLetterOrDigit(cp) || cp == '"' || cp == '(' || cp == '\'') break;
            i += Character.charCount(cp);
        }
        String r = s.substring(i).trim();
        return r.isEmpty() ? s.trim() : r;
    }

    /** Hora curta à direita da linha: "14:05" hoje, "ontem", ou "03/12". t em segundos. */
    static String hora(double t) {
        if (t <= 0) return "";
        java.util.Calendar k = java.util.Calendar.getInstance(), h = java.util.Calendar.getInstance();
        k.setTimeInMillis((long) (t * 1000));
        if (k.get(java.util.Calendar.YEAR) == h.get(java.util.Calendar.YEAR) && k.get(java.util.Calendar.DAY_OF_YEAR) == h.get(java.util.Calendar.DAY_OF_YEAR))
            return String.format(java.util.Locale.ROOT, "%02d:%02d", k.get(java.util.Calendar.HOUR_OF_DAY), k.get(java.util.Calendar.MINUTE));
        h.add(java.util.Calendar.DAY_OF_YEAR, -1);
        if (k.get(java.util.Calendar.YEAR) == h.get(java.util.Calendar.YEAR) && k.get(java.util.Calendar.DAY_OF_YEAR) == h.get(java.util.Calendar.DAY_OF_YEAR)) return "ontem";
        return String.format(java.util.Locale.ROOT, "%02d/%02d", k.get(java.util.Calendar.DAY_OF_MONTH), k.get(java.util.Calendar.MONTH) + 1);
    }

    /** Remove a view do pai (para reaproveitar). */
    static void soltar(View v) { if (v.getParent() != null) ((ViewGroup) v.getParent()).removeView(v); }

    /** Ícone da plataforma do servidor (celular, computador, VPS/nuvem). */
    static int iconePlataforma(org.json.JSONObject s) {
        org.json.JSONObject info = s == null ? null : s.optJSONObject("servidor");
        String p = info != null ? info.optString("plataforma") : "";
        if (p.equals("vps")) return Icone.NUVEM;
        if (p.equals("linux") || p.equals("windows") || p.equals("mac") || p.equals("pc")) return Icone.COMPUTADOR;
        return Icone.CELULAR;
    }
}

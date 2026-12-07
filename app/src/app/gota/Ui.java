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

    /** Item de lista de diálogo com título e uma linha secundária menor e cinza (sem isso as duas linhas tinham o mesmo peso). */
    static CharSequence duasLinhas(Context c, String titulo, String sub) {
        if (sub == null || sub.isEmpty()) return titulo;
        android.text.SpannableStringBuilder b = new android.text.SpannableStringBuilder(titulo).append('\n');
        int i = b.length();
        b.append(sub);
        b.setSpan(new android.text.style.RelativeSizeSpan(0.87f), i, b.length(), 0);
        b.setSpan(new android.text.style.ForegroundColorSpan(TEXTO_2), i, b.length(), 0);
        return b;
    }

    static TextView umaLinha(TextView t) {
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        return t;
    }

    /** Cabeçalho de grupo: pequeno, cinza, semibold (como "Você", "Avisos" nas Configurações do PC). */
    static TextView grupo(Context c, String s) {
        TextView t = texto(c, s, 13, true, TEXTO_2);
        t.setPadding(0, dp(c, 20), 0, dp(c, 8));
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

    /** Botão: principal = claro com texto quase preto; secundário = contorno fino. Altura 48dp (alvo de toque), raio 10dp. */
    static TextView botao(Context c, String s, boolean principal, Runnable acao) {
        TextView b = texto(c, s, 15, true, principal ? ESCURO : TEXTO);
        b.setEllipsize(TextUtils.TruncateAt.END);
        b.setGravity(Gravity.CENTER);
        b.setSingleLine(true);
        GradientDrawable g = principal ? fundo(c, CLARO, 10) : contorno(c, 0x00000000, 10);
        if (!principal) g.setStroke(Math.max(1, dp(c, 1)), 0x29FFFFFF);
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(principal ? 0x22000000 : 0x1FFFFFFF), g, null));
        b.setPadding(dp(c, 16), 0, dp(c, 16), 0);
        b.setMinimumHeight(dp(c, 48));
        b.setOnClickListener(v -> { if (acao != null) acao.run(); });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, dp(c, 48));
        lp.topMargin = dp(c, 12);
        b.setLayoutParams(lp);
        return b;
    }

    /** Botão pequeno para a direita de uma linha (ex.: "Ligar", "Abrir"). */
    static TextView botaoLinha(Context c, String s, boolean principal, Runnable acao) {
        TextView b = botao(c, s, principal, acao);
        b.setTextSize(14);
        b.setPadding(dp(c, 14), 0, dp(c, 14), 0);
        b.setLayoutParams(new LinearLayout.LayoutParams(-2, dp(c, 40)));
        b.setMinimumHeight(dp(c, 40));
        b.setMinWidth(dp(c, 48));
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
            ((LinearLayout.LayoutParams) f.getLayoutParams()).leftMargin = dp(c(bloco), 16);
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
        l.setMinimumHeight(dp(c, 60));
        l.setPadding(dp(c, 16), dp(c, 12), dp(c, 14), dp(c, 12));
        if (esquerda != null) {
            LinearLayout.LayoutParams le = esquerda.getLayoutParams() instanceof LinearLayout.LayoutParams
                    ? (LinearLayout.LayoutParams) esquerda.getLayoutParams() : new LinearLayout.LayoutParams(dp(c, 20), dp(c, 20));
            le.rightMargin = dp(c, 12);
            l.addView(esquerda, le);
        }
        LinearLayout t = new LinearLayout(c);
        t.setOrientation(LinearLayout.VERTICAL);
        TextView tt = texto(c, titulo, 15, false, TEXTO);
        t.addView(tt);
        if (descricao != null && !descricao.isEmpty()) {
            TextView d = texto(c, descricao, 13, false, TEXTO_2);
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

    /** Botão só de ícone: o desenho do tamanho de antes (área de 36dp) num alvo de toque de 48dp (fundo redondo que acende ao tocar). */
    static Icone botaoIcone(Context c, int tipo, String descricao, Runnable acao) {
        Icone i = new Icone(c, tipo, TEXTO);
        i.setContentDescription(descricao);
        i.setPadding(dp(c, 6), dp(c, 6), dp(c, 6), dp(c, 6));
        i.setBackground(toque(c, 0, 24));
        i.setOnClickListener(v -> acao.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(c, 48), dp(c, 48));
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
        t.setPadding(dp(c, 6), dp(c, 2), dp(c, 6), dp(c, 2));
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
            TextView t = texto(c, a[1], 15, on, on ? TEXTO : TEXTO_2);
            t.setSingleLine(true);
            t.setPadding(dp(c, 4), dp(c, 12), dp(c, 4), dp(c, 12));
            col.addView(t);
            View sub = new View(c);
            sub.setBackground(fundo(c, on ? TEXTO : 0x00000000, 1));
            col.addView(sub, new LinearLayout.LayoutParams(-1, dp(c, 2)));
            col.setOnClickListener(v -> escolher.accept(a[0]));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            lp.rightMargin = dp(c, 16);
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
            TextView t = texto(c, a[1], 14, true, TEXTO_2);
            t.setGravity(Gravity.CENTER);
            t.setSingleLine(true);
            t.setEllipsize(TextUtils.TruncateAt.END);
            t.setMinimumHeight(dp(c, 36));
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

    /** Seta "▾" desenhada (para a lista suspensa sem o fundo padrão do Android). */
    private static final class Seta extends android.graphics.drawable.Drawable {
        private final android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final float d;
        Seta(Context c) { d = c.getResources().getDisplayMetrics().density; p.setColor(TEXTO_2); p.setStyle(android.graphics.Paint.Style.STROKE);
            p.setStrokeWidth(1.8f * d); p.setStrokeCap(android.graphics.Paint.Cap.ROUND); p.setStrokeJoin(android.graphics.Paint.Join.ROUND); }
        @Override public void draw(android.graphics.Canvas k) {
            android.graphics.Rect b = getBounds();
            float cx = b.right - 22 * d, cy = b.exactCenterY();
            android.graphics.Path pt = new android.graphics.Path();
            pt.moveTo(cx - 5 * d, cy - 2.5f * d); pt.lineTo(cx, cy + 2.5f * d); pt.lineTo(cx + 5 * d, cy - 2.5f * d);
            k.drawPath(pt, p);
        }
        @Override public void setAlpha(int a) {}
        @Override public void setColorFilter(android.graphics.ColorFilter f) {}
        @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
    }

    /** Fundo de lista suspensa: o mesmo contorno dos campos, com a seta à direita. */
    static android.graphics.drawable.Drawable fundoLista(Context c) {
        return new android.graphics.drawable.LayerDrawable(new android.graphics.drawable.Drawable[]{contorno(c, PAINEL, 10), new Seta(c)});
    }

    /**
     * Lista suspensa no padrão dos campos (48dp, contorno, texto 15sp, seta à direita, menu grafite).
     * Use sp.setAdapter(Ui.adaptadorLista(...)) para trocar os itens depois.
     */
    static android.widget.Spinner listaSuspensa(Context c, java.util.List<String> itens) {
        android.widget.Spinner sp = new android.widget.Spinner(c, android.widget.Spinner.MODE_DROPDOWN);
        sp.setBackground(fundoLista(c));
        sp.setPopupBackgroundDrawable(contorno(c, ELEVADO, 10));
        sp.setPadding(dp(c, 2), 0, dp(c, 40), 0);
        sp.setMinimumHeight(dp(c, 48));
        sp.setAdapter(adaptadorLista(c, itens));
        return sp;
    }

    static android.widget.ArrayAdapter<String> adaptadorLista(Context c, java.util.List<String> itens) {
        android.widget.ArrayAdapter<String> a = new android.widget.ArrayAdapter<String>(c, android.R.layout.simple_spinner_item, itens) {
            @Override public View getView(int i, View cv, ViewGroup p) {
                TextView t = (TextView) super.getView(i, cv, p);
                t.setTextColor(TEXTO); t.setTextSize(15); t.setSingleLine(true); t.setEllipsize(TextUtils.TruncateAt.END);
                t.setPadding(dp(c, 12), dp(c, 12), 0, dp(c, 12));
                return t;
            }
            @Override public View getDropDownView(int i, View cv, ViewGroup p) {
                TextView t = (TextView) super.getDropDownView(i, cv, p);
                t.setTextColor(TEXTO); t.setTextSize(15); t.setMinimumHeight(dp(c, 48));
                t.setPadding(dp(c, 16), 0, dp(c, 16), 0);
                return t;
            }
        };
        a.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        return a;
    }

    static EditText campo(Context c, String dica, String valor) {
        EditText e = new EditText(c);
        e.setHint(dica);
        if (valor != null) e.setText(valor);
        e.setTextColor(TEXTO);
        e.setHintTextColor(TEXTO_3);
        e.setTextSize(15);
        e.setBackground(contorno(c, PAINEL, 10));
        e.setMinimumHeight(dp(c, 48));
        e.setPadding(dp(c, 14), dp(c, 12), dp(c, 14), dp(c, 12));
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        return e;
    }

    /** Campo de busca com lupa (altura 48dp). */
    static LinearLayout busca(Context c, String dica, EditText[] saida) {
        LinearLayout l = new LinearLayout(c);
        l.setGravity(Gravity.CENTER_VERTICAL);
        l.setBackground(contorno(c, PAINEL, 24));
        l.setPadding(dp(c, 14), 0, dp(c, 8), 0);
        l.addView(icone(c, Icone.BUSCA, TEXTO_3, 18));
        EditText e = new EditText(c);
        e.setHint(dica);
        e.setTextColor(TEXTO);
        e.setHintTextColor(TEXTO_3);
        e.setTextSize(15);
        e.setSingleLine(true);
        e.setBackground(null);
        e.setPadding(dp(c, 10), 0, 0, 0);
        e.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
        l.addView(e, new LinearLayout.LayoutParams(0, dp(c, 48), 1));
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
            ((LinearLayout.LayoutParams) v.getLayoutParams()).leftMargin = -dp(a, 12);
            l.addView(v);
        }
        TextView t = texto(a, titulo, 22, true, TEXTO);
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

    // ---------- navegação do app: barra de baixo, grade de atalhos e seletor de servidor ----------

    /** Barra de navegação fixa embaixo (Conversas · Tarefas · Explorar · Ajustes): ícone de traço + rótulo; o item ativo
     *  ganha a "pílula" elevada atrás do ícone e o texto claro. itens: {id, rótulo}; icones na mesma ordem. */
    static LinearLayout barraNav(Context c, String[][] itens, int[] icones, String ativo, java.util.function.Consumer<String> escolher) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setBackgroundColor(0xFF1B1B1E);
        l.addView(fio(c));
        LinearLayout fila = new LinearLayout(c);
        fila.setGravity(Gravity.CENTER_VERTICAL);
        fila.setPadding(dp(c, 4), dp(c, 4), dp(c, 4), dp(c, 4));
        for (int i = 0; i < itens.length; i++) {
            String id = itens[i][0];
            boolean on = id.equals(ativo);
            LinearLayout col = new LinearLayout(c);
            col.setOrientation(LinearLayout.VERTICAL);
            col.setGravity(Gravity.CENTER_HORIZONTAL);
            col.setPadding(0, dp(c, 4), 0, dp(c, 4));
            col.setBackground(toque(c, 0, 12));
            FrameLayout pil = new FrameLayout(c);
            if (on) pil.setBackground(fundo(c, ELEVADO, 16));
            Icone ic = new Icone(c, icones[i], on ? TEXTO : TEXTO_2);
            pil.addView(ic, new FrameLayout.LayoutParams(dp(c, 22), dp(c, 22), Gravity.CENTER));
            col.addView(pil, new LinearLayout.LayoutParams(dp(c, 60), dp(c, 32)));
            TextView t = texto(c, itens[i][1], 12, on, on ? TEXTO : TEXTO_2);
            t.setSingleLine(true);
            t.setGravity(Gravity.CENTER);   // o rótulo ocupa a largura da coluna: sem isto ficava encostado à esquerda
            t.setPadding(0, dp(c, 3), 0, 0);
            col.addView(t);
            col.setContentDescription(itens[i][1] + (on ? " (aberta)" : ""));
            col.setSelected(on);
            col.setOnClickListener(v -> escolher.accept(id));
            fila.addView(col, new LinearLayout.LayoutParams(0, -2, 1));
        }
        l.addView(fila);
        return l;
    }

    /** Grade de atalhos (Explorar): quadrados com ícone de traço, nome e uma linha de descrição; "colunas" por fileira.
     *  itens: {rótulo, descrição}; icones e acoes na mesma ordem. */
    static LinearLayout grade(Context c, int colunas, String[][] itens, int[] icones, Runnable[] acoes) {
        LinearLayout g = new LinearLayout(c);
        g.setOrientation(LinearLayout.VERTICAL);
        LinearLayout fila = null;
        for (int i = 0; i < itens.length; i++) {
            if (i % colunas == 0) {
                fila = new LinearLayout(c);
                fila.setBaselineAligned(false);
                LinearLayout.LayoutParams lf = new LinearLayout.LayoutParams(-1, -2);
                if (i > 0) lf.topMargin = dp(c, 8);
                g.addView(fila, lf);
            }
            LinearLayout q = new LinearLayout(c);
            q.setOrientation(LinearLayout.VERTICAL);
            q.setPadding(dp(c, 12), dp(c, 14), dp(c, 10), dp(c, 12));
            q.setMinimumHeight(dp(c, 96));
            q.setBackground(new RippleDrawable(ColorStateList.valueOf(0x1FFFFFFF), contorno(c, PAINEL, 12), null));
            q.addView(icone(c, icones[i], TEXTO, 24));
            TextView t = umaLinha(texto(c, itens[i][0], 15, true, TEXTO));
            t.setPadding(0, dp(c, 10), 0, 0);
            q.addView(t);
            if (itens[i][1] != null && !itens[i][1].isEmpty()) {
                TextView d = texto(c, itens[i][1], 12, false, TEXTO_2);
                d.setMaxLines(2);
                d.setEllipsize(TextUtils.TruncateAt.END);
                d.setPadding(0, dp(c, 2), 0, 0);
                q.addView(d);
            }
            Runnable r = acoes[i];
            q.setOnClickListener(v -> { if (r != null) r.run(); });
            q.setContentDescription(itens[i][0]);
            LinearLayout.LayoutParams lq = new LinearLayout.LayoutParams(0, -1, 1);
            if (i % colunas > 0) lq.leftMargin = dp(c, 8);
            fila.addView(q, lq);
        }
        if (fila != null) for (int k = fila.getChildCount(); k < colunas; k++) {   // completa a última fileira (mesma largura)
            LinearLayout.LayoutParams lq = new LinearLayout.LayoutParams(0, -1, 1);   // -1 como os quadrados (com altura fixa a fileira encolhia); LinearLayout vazio mede 0, uma View pura tomaria a tela toda
            lq.leftMargin = dp(c, 8);
            fila.addView(new LinearLayout(c), lq);
        }
        return g;
    }

    /** Controle segmentado de largura inteira (Tópicos | Fluxos | Lembretes), padrão da janela do PC. */
    static LinearLayout segmentosLargos(Context c, String[][] itens, String ativo, java.util.function.Consumer<String> escolher) {
        LinearLayout l = segmentos(c, itens, ativo, escolher);
        for (int i = 0; i < l.getChildCount(); i++) l.getChildAt(i).setLayoutParams(new LinearLayout.LayoutParams(0, dp(c, 40), 1));
        return l;
    }

    // ----- servidor escolhido: um só para todas as telas que mostram dados de um servidor -----

    static final String PREF_SERVIDOR = "servidor_tela";

    /** Servidores que dá para abrir agora (este celular + os da conta online, com cérebro novo), da última lista guardada. */
    static java.util.List<org.json.JSONObject> servidoresAbertos(Context c) {
        java.util.List<org.json.JSONObject> out = new java.util.ArrayList<>();
        try {
            org.json.JSONArray l = new org.json.JSONArray(Cerebro.prefs(c).getString("lista_servidores", "[]"));
            for (int i = 0; i < l.length(); i++) {
                org.json.JSONObject s = l.optJSONObject(i);
                if (s == null) continue;
                boolean local = s.optString("id").equals("local");
                if (local || (s.optInt("v", 1) >= 2 && !s.optBoolean("trancado") && s.optBoolean("online"))) out.add(s);
            }
        } catch (Exception ignored) {}
        boolean temLocal = false;
        for (org.json.JSONObject s : out) temLocal |= s.optString("id").equals("local");
        if (!temLocal) try { out.add(0, new org.json.JSONObject().put("id", "local")); } catch (Exception ignored) {}
        return out;
    }

    /** O servidor escolhido no topo ("local" = este celular). Se ele saiu da lista (offline, removido), volta a ser este celular. */
    static String servidorEscolhido(Context c) {
        String id = Cerebro.prefs(c).getString(PREF_SERVIDOR, "local");
        for (org.json.JSONObject s : servidoresAbertos(c)) if (s.optString("id").equals(id)) return id;
        return "local";
    }

    static void escolherServidor(Context c, String id) { Cerebro.prefs(c).edit().putString(PREF_SERVIDOR, id).apply(); }

    static String nomeServidor(org.json.JSONObject s) {
        return s == null || s.optString("id").equals("local") ? "Este celular" : s.optString("nome", "Servidor");
    }

    /** Busca a lista de servidores (/servidores) fora da tela, guarda e avisa na tela (depois pode ser null). */
    static void atualizarServidores(Activity a, Runnable depois) {
        new Thread(() -> {
            try {
                org.json.JSONArray sv = Cerebro.chamar(a, "/servidores", new org.json.JSONObject(), 30000, null).optJSONArray("servidores");
                if (sv != null) Cerebro.prefs(a).edit().putString("lista_servidores", sv.toString()).apply();
            } catch (Exception ignored) {}   // sem rede: fica a última lista
            if (depois != null) a.runOnUiThread(() -> { if (!a.isFinishing()) depois.run(); });
        }, "servidores").start();
    }

    /**
     * Seletor de servidor do cabeçalho: "[ícone] Este celular ▾". Abre um menu no estilo do app com os servidores que dá para
     * abrir agora e "Gerenciar servidores". A escolha vale para todas as telas por servidor (Tarefas, Uso, Biblioteca, CRM,
     * Habilidades, Cofre). mudou recebe o id escolhido (só quando muda).
     */
    static LinearLayout seletorServidor(Activity a, java.util.function.Consumer<String> mudou) {
        LinearLayout b = new LinearLayout(a);
        b.setGravity(Gravity.CENTER_VERTICAL);
        GradientDrawable g = fundo(a, 0x00000000, 8);
        g.setStroke(Math.max(1, dp(a, 1)), 0x29FFFFFF);
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(0x1FFFFFFF), g, null));
        b.setPadding(dp(a, 12), 0, dp(a, 8), 0);
        b.setMinimumHeight(dp(a, 40));
        Runnable[] desenhar = new Runnable[1];
        desenhar[0] = () -> {
            b.removeAllViews();
            String id = servidorEscolhido(a);
            org.json.JSONObject atual = null;
            for (org.json.JSONObject s : servidoresAbertos(a)) if (s.optString("id").equals(id)) atual = s;
            Icone ic = icone(a, iconePlataforma(atual), TEXTO_2, 16);
            ((LinearLayout.LayoutParams) ic.getLayoutParams()).rightMargin = dp(a, 6);
            b.addView(ic);
            TextView t = umaLinha(texto(a, nomeServidor(atual), 13, true, TEXTO));
            t.setMaxWidth(dp(a, 150));
            b.addView(t);
            Icone seta = icone(a, Icone.ABAIXO, TEXTO_2, 16);
            ((LinearLayout.LayoutParams) seta.getLayoutParams()).leftMargin = dp(a, 2);
            b.addView(seta);
            b.setContentDescription("Servidor: " + nomeServidor(atual) + ". Toque para trocar.");
        };
        desenhar[0].run();
        b.setOnClickListener(v -> menuServidores(a, b, id -> {
            if (!id.equals(servidorEscolhido(a))) { escolherServidor(a, id); desenhar[0].run(); mudou.accept(id); }
        }));
        b.setTag(desenhar[0]);   // quem hospeda pode redesenhar depois de atualizar a lista: ((Runnable) v.getTag()).run()
        String antes = servidorEscolhido(a);
        atualizarServidores(a, () -> {
            desenhar[0].run();
            // o servidor escolhido saiu da lista (offline, removido): a tela segue o seletor, que voltou para este celular
            if (!servidorEscolhido(a).equals(antes)) mudou.accept(servidorEscolhido(a));
        });
        return b;
    }

    private static void menuServidores(Activity a, View ancora, java.util.function.Consumer<String> escolher) {
        LinearLayout m = new LinearLayout(a);
        m.setOrientation(LinearLayout.VERTICAL);
        m.setBackground(contorno(a, ELEVADO, 10));
        m.setPadding(0, dp(a, 4), 0, dp(a, 4));
        m.setElevation(dp(a, 8));
        android.widget.PopupWindow pw = new android.widget.PopupWindow(m, dp(a, 250), -2, true);
        pw.setOutsideTouchable(true);
        pw.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(0));
        pw.setElevation(dp(a, 8));
        String atual = servidorEscolhido(a);
        TextView cab = texto(a, "Mostrar dados de", 11.5f, true, TEXTO_3);
        cab.setPadding(dp(a, 14), dp(a, 6), dp(a, 14), dp(a, 4));
        m.addView(cab);
        for (org.json.JSONObject s : servidoresAbertos(a)) {
            String id = s.optString("id");
            boolean on = id.equals(atual);
            LinearLayout l = new LinearLayout(a);
            l.setGravity(Gravity.CENTER_VERTICAL);
            l.setMinimumHeight(dp(a, 48));
            l.setPadding(dp(a, 14), 0, dp(a, 12), 0);
            l.setBackground(toque(a, 0, 0));
            Icone ic = icone(a, iconePlataforma(s), on ? TEXTO : TEXTO_2, 18);
            ((LinearLayout.LayoutParams) ic.getLayoutParams()).rightMargin = dp(a, 10);
            l.addView(ic);
            l.addView(umaLinha(texto(a, nomeServidor(s), 14, on, on ? TEXTO : TEXTO_2)), new LinearLayout.LayoutParams(0, -2, 1));
            if (on) l.addView(icone(a, Icone.CHECK, TEXTO, 16));
            l.setOnClickListener(v -> { pw.dismiss(); escolher.accept(id); });
            m.addView(l);
        }
        View f = fio(a);
        ((LinearLayout.LayoutParams) f.getLayoutParams()).setMargins(0, dp(a, 4), 0, dp(a, 4));
        m.addView(f);
        LinearLayout g = new LinearLayout(a);
        g.setGravity(Gravity.CENTER_VERTICAL);
        g.setMinimumHeight(dp(a, 48));
        g.setPadding(dp(a, 14), 0, dp(a, 12), 0);
        g.setBackground(toque(a, 0, 0));
        Icone gi = icone(a, Icone.CONFIG, TEXTO_2, 18);
        ((LinearLayout.LayoutParams) gi.getLayoutParams()).rightMargin = dp(a, 10);
        g.addView(gi);
        g.addView(texto(a, "Gerenciar servidores", 14, false, TEXTO_2));
        g.setOnClickListener(v -> { pw.dismiss(); a.startActivity(new android.content.Intent(a, ServidoresActivity.class)); });
        m.addView(g);
        pw.showAsDropDown(ancora, ancora.getWidth() - dp(a, 250), dp(a, 4));
    }

    /** Para pôr o cabeçalho() numa lista que já tem 16dp de margem: estica até as bordas (o cabeçalho tem a própria margem). */
    static LinearLayout.LayoutParams sangrar(Context c) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.leftMargin = -dp(c, 16);
        lp.rightMargin = -dp(c, 16);
        return lp;
    }

    /** Cabeçalho de tela: ‹ (opcional), título grande e, à direita, o que vier em "direita" (seletor de servidor, botões). */
    static LinearLayout cabecalho(Activity a, String titulo, Runnable voltar, View... direita) {
        LinearLayout l = new LinearLayout(a);
        l.setGravity(Gravity.CENTER_VERTICAL);
        l.setMinimumHeight(dp(a, 56));
        // margem de 16dp até o desenho: o ‹ e os botões de ícone têm 12dp de folga dentro do alvo de 48dp
        View ult = null;
        for (View v : direita) if (v != null) ult = v;
        l.setPadding(dp(a, voltar != null ? 4 : 16), dp(a, 4), dp(a, ult instanceof Icone ? 4 : 16), dp(a, 4));
        if (voltar != null) l.addView(botaoIcone(a, Icone.VOLTAR, "Voltar", voltar));
        TextView t = umaLinha(texto(a, titulo, 22, true, TEXTO));
        t.setPadding(0, 0, dp(a, 8), 0);
        l.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
        for (View v : direita) if (v != null) {
            soltar(v);
            LinearLayout.LayoutParams lp = v.getLayoutParams() instanceof LinearLayout.LayoutParams
                    ? (LinearLayout.LayoutParams) v.getLayoutParams() : new LinearLayout.LayoutParams(-2, -2);
            lp.leftMargin = v instanceof Icone ? 0 : dp(a, 8);
            l.addView(v, lp);
        }
        return l;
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

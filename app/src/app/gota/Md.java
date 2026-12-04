package app.gota;

import android.graphics.Typeface;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.BackgroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.text.style.StrikethroughSpan;
import android.text.style.StyleSpan;
import android.text.style.TypefaceSpan;
import android.text.style.URLSpan;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Markdown simples das respostas (negrito, itálico, código, links, títulos, listas) para texto formatado do Android. */
final class Md {
    private Md() {}

    private static final Pattern INLINE = Pattern.compile(
            "`([^`\\n]+)`"                                   // 1 código
            + "|\\*\\*(.+?)\\*\\*"                             // 2 negrito
            + "|__(.+?)__"                                     // 3 negrito
            + "|~~(.+?)~~"                                     // 4 riscado
            + "|\\[([^\\]\\n]+)\\]\\((https?://[^)\\s]+)\\)"   // 5,6 link
            + "|(?<![\\w*])\\*(?!\\s)([^*\\n]+?)\\*(?![\\w*])" // 7 itálico
            + "|(?<!\\w)_(?!\\s)([^_\\n]+?)_(?!\\w)");         // 8 itálico

    /** Texto formatado para mostrar numa bolha. */
    static CharSequence render(String s) {
        if (s == null) return "";
        SpannableStringBuilder out = new SpannableStringBuilder();
        String[] linhas = s.replace("\r", "").split("\n", -1);
        boolean emBloco = false;
        for (int i = 0; i < linhas.length; i++) {
            String l = linhas[i];
            if (l.trim().startsWith("```")) { emBloco = !emBloco; continue; }
            int ini = out.length();
            if (emBloco) {
                out.append(l);
                out.setSpan(new TypefaceSpan("monospace"), ini, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                out.setSpan(new BackgroundColorSpan(0x22FFFFFF), ini, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            } else {
                Matcher h = Pattern.compile("^\\s{0,3}(#{1,6})\\s+(.*)$").matcher(l);
                Matcher b = Pattern.compile("^(\\s*)[-*+]\\s+(.*)$").matcher(l);
                Matcher n = Pattern.compile("^(\\s*)(\\d+[.)])\\s+(.*)$").matcher(l);
                if (h.matches()) {
                    inline(out, h.group(2));
                    out.setSpan(new StyleSpan(Typeface.BOLD), ini, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    if (h.group(1).length() <= 2)
                        out.setSpan(new RelativeSizeSpan(1.12f), ini, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                } else if (b.matches()) {
                    out.append(b.group(1).isEmpty() ? "• " : "    ◦ ");
                    inline(out, b.group(2));
                } else if (n.matches()) {
                    out.append(n.group(1).isEmpty() ? "" : "    ").append(n.group(2)).append(' ');
                    inline(out, n.group(3));
                } else if (l.trim().matches("^(-{3,}|\\*{3,}|_{3,})$")) {
                    out.append("──────────");
                } else if (l.startsWith("> ")) {
                    inline(out, l.substring(2));
                    out.setSpan(new StyleSpan(Typeface.ITALIC), ini, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                } else {
                    inline(out, l);
                }
            }
            if (i < linhas.length - 1) out.append('\n');
        }
        return out;
    }

    private static void inline(SpannableStringBuilder out, String l) {
        Matcher m = INLINE.matcher(l);
        int pos = 0;
        while (m.find()) {
            out.append(l, pos, m.start());
            int ini = out.length();
            if (m.group(1) != null) {
                out.append(m.group(1));
                out.setSpan(new TypefaceSpan("monospace"), ini, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                out.setSpan(new BackgroundColorSpan(0x22FFFFFF), ini, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            } else if (m.group(2) != null || m.group(3) != null) {
                inline(out, m.group(2) != null ? m.group(2) : m.group(3));
                out.setSpan(new StyleSpan(Typeface.BOLD), ini, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            } else if (m.group(4) != null) {
                inline(out, m.group(4));
                out.setSpan(new StrikethroughSpan(), ini, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            } else if (m.group(5) != null) {
                out.append(m.group(5));
                out.setSpan(new URLSpan(m.group(6)), ini, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            } else {
                inline(out, m.group(7) != null ? m.group(7) : m.group(8));
                out.setSpan(new StyleSpan(Typeface.ITALIC), ini, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            pos = m.end();
        }
        out.append(l, pos, l.length());
    }

    /** Sem marcação: para prévias, notificações, relógio e voz. */
    static String plano(String s) {
        return s == null ? "" : render(s).toString();
    }
}

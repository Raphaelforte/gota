package app.gota.maos;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.graphics.Path;
import android.graphics.Rect;
import android.os.Bundle;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * As mãos: lê o que está na tela e toca/escreve/rola quando a Gota pede (a pedido da pessoa).
 * Botões "finais" (enviar, pagar, apagar…) e botões sem nome só são tocados depois da confirmação da pessoa.
 * Campos de senha nunca são lidos.
 */
public class Maos extends AccessibilityService {
    static volatile Maos instancia;
    private final List<AccessibilityNodeInfo> vistos = new ArrayList<>();
    private String appVisto = "";

    // palavras de ações que saem do aparelho, gastam dinheiro ou apagam coisas (sem acento, minúsculas)
    private static final Pattern FINAL = Pattern.compile(
            "\\b(envia\\w*|envie|mandar|send|pag(ar|ue|amento|amentos|o|ou)|pay\\w*|compr\\w*|buy|checkout|finaliz\\w*|conclu\\w*|confirm\\w*|transfer\\w*|pix|"
            + "exclu\\w*|apag\\w*|delet\\w*|remov\\w*|publica\\w*|postar|post|compartilh\\w*|share|ligar|chamar|call|assin\\w*|subscribe|"
            + "aceit\\w*|accept|contrat\\w*|pedir|fazer pedido|reservar|book|sair|logout|desinstal\\w*|bloque\\w*|denunci\\w*|resgat\\w*|sacar|investir)\\b");

    // ---------- proteção: desliga sozinha (banco aberto, tempo sem uso, Gota desinstalada) ----------

    static volatile long ultimoUso;
    private final android.os.Handler h = new android.os.Handler(android.os.Looper.getMainLooper());
    private boolean desligando;

    static void usado() { ultimoUso = android.os.SystemClock.elapsedRealtime(); }

    private final Runnable relogio = new Runnable() {
        @Override public void run() {
            int min = Protecao.minutos(Maos.this);
            if (min > 0 && android.os.SystemClock.elapsedRealtime() - ultimoUso > min * 60_000L) { desligar("tempo", null); return; }
            h.postDelayed(this, 60_000);
        }
    };

    private final android.content.BroadcastReceiver removido = new android.content.BroadcastReceiver() {
        @Override public void onReceive(android.content.Context c, android.content.Intent i) {
            android.net.Uri u = i.getData();
            if (u != null && "app.gota".equals(u.getSchemeSpecificPart()) && !i.getBooleanExtra(android.content.Intent.EXTRA_REPLACING, false))
                semGota();
        }
    };

    @Override protected void onServiceConnected() {
        instancia = this;
        usado();
        if (!Protecao.gotaInstalada(this)) { semGota(); return; }
        android.content.IntentFilter f = new android.content.IntentFilter(android.content.Intent.ACTION_PACKAGE_REMOVED);
        f.addDataScheme("package");
        registerReceiver(removido, f);
        h.postDelayed(relogio, 60_000);
        Protecao.avisarGota(this, "ligou", null);   // a Gota mostra o aviso fixo "Mãos ligadas" com o botão Desligar
    }

    @Override public void onAccessibilityEvent(AccessibilityEvent e) {
        if (e.getEventType() != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED || e.getPackageName() == null) return;
        String p = e.getPackageName().toString();
        if (Protecao.bancos(this) && Protecao.ehBanco(p)) desligar("banco", p);
    }

    /** Desliga a Acessibilidade de verdade (some da lista de serviços ligados, que é o que os bancos olham). */
    synchronized void desligar(String motivo, String app) {
        if (desligando) return;
        desligando = true;
        h.removeCallbacks(relogio);
        String nome = app;
        try { if (app != null) nome = getPackageManager().getApplicationLabel(getPackageManager().getApplicationInfo(app, 0)).toString(); } catch (Exception ignored) {}
        if (!"gota".equals(motivo)) Protecao.avisarGota(this, motivo, nome);
        else Protecao.avisarGota(this, "pedido", null);
        instancia = null;
        disableSelf();
    }

    /** A Gota foi desinstalada: as Mãos não ficam esquecidas ligadas; oferece desinstalar também. */
    private void semGota() {
        try {
            startActivity(new android.content.Intent(android.content.Intent.ACTION_DELETE, android.net.Uri.parse("package:" + getPackageName()))
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Exception ignored) {}
        desligar("gota", null);
    }

    @Override public void onInterrupt() {}
    @Override public boolean onUnbind(android.content.Intent i) {
        if (!desligando) Protecao.avisarGota(this, "sistema", null);   // desligada nas configurações do Android
        instancia = null;
        h.removeCallbacks(relogio);
        try { unregisterReceiver(removido); } catch (Exception ignored) {}
        return super.onUnbind(i);
    }

    /** Janela do app que a pessoa está usando (pula as janelas da própria Gota). */
    private AccessibilityNodeInfo raiz() {
        try {
            for (AccessibilityWindowInfo w : getWindows()) {
                if (w.getType() != AccessibilityWindowInfo.TYPE_APPLICATION) continue;
                AccessibilityNodeInfo r = w.getRoot();
                if (r == null || r.getPackageName() == null) continue;
                String p = r.getPackageName().toString();
                if (p.startsWith("app.gota")) continue;
                return r;
            }
        } catch (Exception ignored) {}
        return getRootInActiveWindow();
    }

    synchronized String ler() {
        vistos.clear();
        AccessibilityNodeInfo r = raiz();
        if (r == null) return "Não consegui ler a tela (talvez esteja bloqueada ou o app não permita).";
        appVisto = r.getPackageName() == null ? "" : r.getPackageName().toString();
        StringBuilder s = new StringBuilder("App na tela: " + appVisto + "\n");
        andar(r, s, 0);
        if (vistos.isEmpty()) s.append("(a tela não tem nada que eu consiga ler; o app pode bloquear a leitura)\n");
        s.append("Use o número entre colchetes para tocar/escrever. Depois de agir, leia de novo.");
        return s.toString();
    }

    private void andar(AccessibilityNodeInfo n, StringBuilder s, int fundo) {
        if (n == null || fundo > 40 || vistos.size() >= 300) return;
        if (!n.isVisibleToUser()) return;
        String txt = texto(n);
        boolean clica = n.isClickable() || n.isLongClickable(), edita = n.isEditable(),
                rola = n.isScrollable(), marca = n.isCheckable();
        if (!txt.isEmpty() || clica || edita || rola) {
            int id = vistos.size();
            vistos.add(n);
            String tipo = edita ? "campo" : n.isPassword() ? "senha" : clica ? "botão" : rola ? "lista" : "texto";
            s.append('[').append(id).append("] ").append(tipo);
            if (txt.isEmpty() && clica && !edita) txt = rotulo(n, 0);
            if (n.isPassword()) s.append(" (senha, conteúdo oculto)");
            else if (!txt.isEmpty()) s.append(" \"").append(txt.length() > 160 ? txt.substring(0, 159) + "…" : txt).append('"');
            if (marca) s.append(n.isChecked() ? " ☑" : " ☐");
            if (rola) s.append(" (rolável)");
            if (!n.isEnabled()) s.append(" (desativado)");
            s.append('\n');
        }
        for (int i = 0; i < n.getChildCount(); i++) andar(n.getChild(i), s, fundo + 1);
    }

    private static String texto(AccessibilityNodeInfo n) {
        if (n.isPassword()) return "";
        CharSequence t = n.getText(), d = n.getContentDescription(), h = n.getHintText();
        String r = t != null && t.length() > 0 ? t.toString() : d != null && d.length() > 0 ? d.toString() : "";
        if (n.isEditable() && h != null && h.length() > 0 && !h.toString().equals(r)) r = r.isEmpty() ? "(vazio; dica: " + h + ")" : r;
        r = r.replace('\n', ' ').trim();
        return r.length() > 160 ? r.substring(0, 159) + "…" : r;
    }

    /** Texto do nó e dos filhos (para entender um botão que só tem ícone + legenda dentro). */
    private static String rotulo(AccessibilityNodeInfo n, int fundo) {
        if (n == null || fundo > 3) return "";
        StringBuilder b = new StringBuilder(texto(n));
        for (int i = 0; i < n.getChildCount() && b.length() < 120; i++) {
            String f = rotulo(n.getChild(i), fundo + 1);
            if (!f.isEmpty()) b.append(' ').append(f);
        }
        return b.toString().trim();
    }

    /** A própria chave/caixa de marcar, ou uma dentro da linha (até 2 níveis). */
    private static AccessibilityNodeInfo chave(AccessibilityNodeInfo n, int fundo) {
        if (n == null || fundo > 2) return null;
        if (n.isCheckable()) return n;
        for (int i = 0; i < n.getChildCount(); i++) { AccessibilityNodeInfo c = chave(n.getChild(i), fundo + 1); if (c != null) return c; }
        return null;
    }

    static boolean ehFinal(String rotulo) {
        String s = Normalizer.normalize(rotulo.toLowerCase(), Normalizer.Form.NFD).replaceAll("\\p{M}", "");
        return FINAL.matcher(s).find();
    }

    private synchronized AccessibilityNodeInfo no(int id) {
        if (id < 0 || id >= vistos.size()) return null;
        AccessibilityNodeInfo n = vistos.get(id);
        return n.refresh() ? n : null;
    }

    /** Resultado: Bundle com "ok"/"erro" ou "confirmar" (texto para a pessoa aprovar). */
    Bundle tocar(int id, boolean confirmado) {
        Bundle b = new Bundle();
        AccessibilityNodeInfo n = no(id);
        if (n == null) { b.putString("erro", "Esse item não está mais na tela. Rode maos ler de novo."); return b; }
        String r = rotulo(n, 0);
        AccessibilityNodeInfo chave = chave(n, 0);
        if (!confirmado && chave != null) {   // ligar/desligar algo muda uma configuração: sempre pergunta
            b.putString("confirmar", (chave.isChecked() ? "Desligar" : "Ligar") + " \"" + (r.isEmpty() ? "uma opção" : r) + "\" em " + appVisto);
            return b;
        }
        if (!confirmado && (r.isEmpty() || ehFinal(r))) {
            b.putString("confirmar", r.isEmpty() ? "Tocar num botão sem nome em " + appVisto : "Tocar em \"" + r + "\" em " + appVisto);
            return b;
        }
        AccessibilityNodeInfo alvo = n;
        while (alvo != null && !alvo.isClickable()) alvo = alvo.getParent();
        boolean ok = alvo != null && alvo.performAction(AccessibilityNodeInfo.ACTION_CLICK);
        if (!ok) ok = gesto(n);
        if (ok) b.putString("ok", "Toquei em " + (r.isEmpty() ? "[" + id + "]" : "\"" + r + "\"") + ". Leia a tela de novo para conferir.");
        else b.putString("erro", "Não consegui tocar nesse item.");
        return b;
    }

    private boolean gesto(AccessibilityNodeInfo n) {
        Rect r = new Rect();
        n.getBoundsInScreen(r);
        if (r.isEmpty()) return false;
        Path p = new Path();
        p.moveTo(r.exactCenterX(), r.exactCenterY());
        return dispatchGesture(new GestureDescription.Builder().addStroke(new GestureDescription.StrokeDescription(p, 0, 60)).build(), null, null);
    }

    Bundle escrever(int id, String texto) {
        Bundle b = new Bundle();
        AccessibilityNodeInfo n = no(id);
        if (n == null) { b.putString("erro", "Esse campo não está mais na tela. Rode maos ler de novo."); return b; }
        if (n.isPassword()) { b.putString("erro", "É um campo de senha: a Gota não escreve senhas. Peça para a pessoa digitar."); return b; }
        if (!n.isEditable()) { b.putString("erro", "Esse item não é um campo de texto."); return b; }
        n.performAction(AccessibilityNodeInfo.ACTION_FOCUS);
        Bundle a = new Bundle();
        a.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, texto);
        boolean ok = n.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, a);
        if (ok) b.putString("ok", "Escrevi no campo (ainda não enviei nada).");
        else b.putString("erro", "O app não aceitou o texto nesse campo.");
        return b;
    }

    Bundle rolar(int id, boolean paraBaixo) {
        Bundle b = new Bundle();
        List<AccessibilityNodeInfo> candidatos = new ArrayList<>();
        if (id >= 0) {
            AccessibilityNodeInfo n = no(id);
            if (n == null) { b.putString("erro", "Esse item não está mais na tela. Rode maos ler de novo."); return b; }
            candidatos.add(n);
        } else {   // sem número: as listas da tela, da maior para a menor
            AccessibilityNodeInfo r = raiz();
            juntarRolaveis(r, candidatos, 0);
            candidatos.sort((x, y) -> Integer.compare(area(y), area(x)));
        }
        if (candidatos.isEmpty()) { b.putString("erro", "Não achei nada para rolar nesta tela."); return b; }
        int acao = paraBaixo ? AccessibilityNodeInfo.ACTION_SCROLL_FORWARD : AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD;
        for (AccessibilityNodeInfo n : candidatos) {
            String antes = assinatura(raiz());
            if (!n.performAction(acao)) continue;
            try { Thread.sleep(450); } catch (InterruptedException ignored) {}
            if (!assinatura(raiz()).equals(antes)) { b.putString("ok", "Rolei. Leia a tela de novo."); return b; }
        }
        b.putString("erro", paraBaixo ? "Não deu para rolar mais para baixo (fim da lista?)." : "Já está no topo.");
        return b;
    }

    private static int area(AccessibilityNodeInfo n) { Rect r = new Rect(); n.getBoundsInScreen(r); return r.width() * r.height(); }

    private static void juntarRolaveis(AccessibilityNodeInfo n, List<AccessibilityNodeInfo> l, int fundo) {
        if (n == null || fundo > 40) return;
        if (n.isScrollable() && n.isVisibleToUser()) l.add(n);
        for (int i = 0; i < n.getChildCount(); i++) juntarRolaveis(n.getChild(i), l, fundo + 1);
    }

    /** Os textos visíveis em ordem (para saber se a tela mudou depois de rolar). */
    private static String assinatura(AccessibilityNodeInfo n) {
        StringBuilder s = new StringBuilder();
        juntarTextos(n, s, 0);
        return s.toString();
    }

    private static void juntarTextos(AccessibilityNodeInfo n, StringBuilder s, int fundo) {
        if (n == null || fundo > 40 || s.length() > 4000) return;
        if (n.isVisibleToUser()) { s.append(texto(n)).append('|'); Rect r = new Rect(); n.getBoundsInScreen(r); s.append(r.top).append(';'); }
        for (int i = 0; i < n.getChildCount(); i++) juntarTextos(n.getChild(i), s, fundo + 1);
    }

    Bundle global(int acao, String feito) {
        Bundle b = new Bundle();
        boolean ok = performGlobalAction(acao);
        b.putString(ok ? "ok" : "erro", ok ? feito : "Não consegui.");
        return b;
    }
}

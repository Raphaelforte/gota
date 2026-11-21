package app.gota.maos;

import android.app.Notification;
import android.app.PendingIntent;
import android.app.RemoteInput;
import android.content.Intent;
import android.os.Bundle;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

/** Lê as notificações (quando a pessoa pede) e responde pelas que têm "Responder" (sempre com confirmação). */
public class Avisos extends NotificationListenerService {
    static volatile Avisos instancia;

    @Override public void onListenerConnected() {
        instancia = this;
        if (!Protecao.gotaInstalada(this)) { instancia = null; requestUnbind(); }   // Gota desinstalada: para de ler
    }

    // código de verificação: palavra-chave + 4 a 8 dígitos (aceita "123-456" e "123 456")
    private static final java.util.regex.Pattern PALAVRA = java.util.regex.Pattern.compile(
            "(?i)(c[óo]digo|code|senha|token|verifica|otp|\\bpin\\b|autentica)");
    private static final java.util.regex.Pattern CODIGO = java.util.regex.Pattern.compile("(?<!\\d)(?<!\\d[,.])(\\d{3}[- ]\\d{3}|\\d{4,8})(?!\\d)(?![,.]\\d)(?!\\s*(?:pontos|reais|%|min|km|vezes|x\\b))");
    private String ultimoCodigo = "";

    /** Só repassa o código para a Gota (mesma assinatura), que decide se mostra "Copiar" (Gota proativa ligada). */
    @Override public void onNotificationPosted(StatusBarNotification sb) {
        try {
            if (sb.getPackageName().startsWith("app.gota") || sb.isOngoing()) return;
            Bundle x = sb.getNotification().extras;
            CharSequence t = x.getCharSequence(Notification.EXTRA_TITLE), c = x.getCharSequence(Notification.EXTRA_BIG_TEXT);
            if (c == null) c = x.getCharSequence(Notification.EXTRA_TEXT);
            String tudo = (t == null ? "" : t) + " " + (c == null ? "" : c);
            if (tudo.length() > 600 || !PALAVRA.matcher(tudo).find()) return;
            java.util.regex.Matcher m = CODIGO.matcher(tudo);
            if (!m.find()) return;
            String cod = m.group(1).replaceAll("[- ]", "");
            if (cod.equals(ultimoCodigo)) return;
            ultimoCodigo = cod;
            Bundle b = new Bundle();
            b.putString("codigo", cod);
            getContentResolver().call(android.net.Uri.parse("content://app.gota.ponte"), "codigo", null, b);
        } catch (Exception ignored) {}
    }
    @Override public void onListenerDisconnected() { instancia = null; }

    private StatusBarNotification[] lista() {
        try { StatusBarNotification[] a = getActiveNotifications(); return a == null ? new StatusBarNotification[0] : a; }
        catch (Exception e) { return new StatusBarNotification[0]; }
    }

    String listar() {
        StringBuilder s = new StringBuilder();
        int n = 0;
        for (StatusBarNotification sb : lista()) {
            if (sb.getPackageName().startsWith("app.gota") || sb.isOngoing()) continue;
            Bundle x = sb.getNotification().extras;
            CharSequence t = x.getCharSequence(Notification.EXTRA_TITLE), c = x.getCharSequence(Notification.EXTRA_BIG_TEXT);
            if (c == null) c = x.getCharSequence(Notification.EXTRA_TEXT);
            if (t == null && c == null) continue;
            s.append('[').append(sb.getKey().hashCode() & 0xffff).append("] ").append(sb.getPackageName()).append(" · ")
                    .append(t == null ? "" : t).append(": ").append(c == null ? "" : c.toString().replace('\n', ' '))
                    .append(resposta(sb.getNotification()) != null ? "  (dá para responder)" : "").append('\n');
            if (++n >= 40) break;
        }
        return n == 0 ? "Nenhuma notificação agora." : s.toString().trim();
    }

    private static Notification.Action resposta(Notification n) {
        if (n.actions == null) return null;
        for (Notification.Action a : n.actions) if (a.getRemoteInputs() != null && a.getRemoteInputs().length > 0) return a;
        return null;
    }

    private StatusBarNotification achar(int id) {
        for (StatusBarNotification sb : lista()) if ((sb.getKey().hashCode() & 0xffff) == id) return sb;
        return null;
    }

    Bundle responder(int id, String texto, boolean confirmado) {
        Bundle b = new Bundle();
        StatusBarNotification sb = achar(id);
        if (sb == null) { b.putString("erro", "Essa notificação não existe mais. Rode maos notificacoes."); return b; }
        Notification.Action a = resposta(sb.getNotification());
        if (a == null) { b.putString("erro", "Essa notificação não tem \"Responder\"."); return b; }
        CharSequence t = sb.getNotification().extras.getCharSequence(Notification.EXTRA_TITLE);
        if (!confirmado) { b.putString("confirmar", "Responder " + (t == null ? sb.getPackageName() : t) + ": \"" + texto + "\""); return b; }
        Intent i = new Intent();
        Bundle r = new Bundle();
        for (RemoteInput ri : a.getRemoteInputs()) r.putCharSequence(ri.getResultKey(), texto);
        RemoteInput.addResultsToIntent(a.getRemoteInputs(), i, r);
        try { a.actionIntent.send(this, 0, i); b.putString("ok", "Resposta enviada."); }
        catch (PendingIntent.CanceledException e) { b.putString("erro", "O app não aceitou a resposta."); }
        return b;
    }
}

package app.gota;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Person;
import android.app.RemoteInput;
import android.content.BroadcastReceiver;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import java.util.ArrayList;
import java.util.List;

/**
 * Conversa pelas notificações, que o Galaxy Watch (ou qualquer relógio pareado) espelha:
 * a resposta da Gota chega no pulso com "Responder", e a pessoa responde falando ou digitando no relógio.
 * Também cuida dos avisos simples (compromisso chegando, código de verificação com "Copiar").
 * Nada de bibliotecas: só notificações do Android com RemoteInput.
 */
final class Pulso {
    static final String CANAL = "pulso", CANAL_AVISOS = "avisos", CHAVE = "texto";
    static final int ID_CONVERSA = 280, ID_CONVITE = 281;
    private static final List<String[]> historico = new ArrayList<>();   // {quem, texto}

    private static void canais(Context c) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel(CANAL, "Conversa pelo relógio", NotificationManager.IMPORTANCE_HIGH));
        nm.createNotificationChannel(new NotificationChannel(CANAL_AVISOS, "Avisos da Gota", NotificationManager.IMPORTANCE_HIGH));
        NotificationChannel quieto = new NotificationChannel("convite", "Falar com a Gota (relógio)", NotificationManager.IMPORTANCE_DEFAULT);
        quieto.setSound(null, null);
        quieto.enableVibration(false);
        nm.createNotificationChannel(quieto);
    }

    /** Botão "Responder" (no relógio vira ditado/teclado). */
    static Notification.Action acaoResponder(Context c, String gid) {
        Intent i = new Intent(c, Receptor.class).setAction("RESPONDER").putExtra("gota", gid);
        PendingIntent pi = PendingIntent.getBroadcast(c, ("r" + gid).hashCode(), i, PendingIntent.FLAG_MUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        RemoteInput ri = new RemoteInput.Builder(CHAVE).setLabel("Falar com a Gota").build();
        return new Notification.Action.Builder(null, "💬 Responder", pi).addRemoteInput(ri)
                .setAllowGeneratedReplies(true).setSemanticAction(Notification.Action.SEMANTIC_ACTION_REPLY).build();
    }

    /** Atualiza a conversa (eu = o que a pessoa falou; ela = resposta da gota). */
    static synchronized void mostrarConversa(Context c, Gota g, String eu, String ela) {
        canais(c);
        if (eu != null) historico.add(new String[]{"eu", eu});
        if (ela != null) historico.add(new String[]{"ela", ela.length() > 1500 ? ela.substring(0, 1497) + "…" : ela});
        while (historico.size() > 8) historico.remove(0);
        Person voce = new Person.Builder().setName("Você").setKey("eu").build();
        Person gota = new Person.Builder().setName(g.nome).setKey("gota-" + g.id).setBot(true).build();
        Notification.MessagingStyle st = new Notification.MessagingStyle(voce).setConversationTitle("💧 " + g.nome);
        long t = System.currentTimeMillis() - historico.size() * 1000L;
        for (String[] m : historico) st.addMessage(m[1], t += 1000, m[0].equals("eu") ? null : gota);
        if (ela == null) st.addMessage("pensando…", t + 1000, gota);
        PendingIntent abrir = PendingIntent.getService(c, ("a" + g.id).hashCode(),
                new Intent(c, FloatService.class).setAction("ABRIR").putExtra("gota", g.id), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification n = new Notification.Builder(c, CANAL)
                .setSmallIcon(android.R.drawable.ic_dialog_email)
                .setStyle(st)
                .setContentIntent(abrir)
                .setOnlyAlertOnce(ela == null)
                .setCategory(Notification.CATEGORY_MESSAGE)
                .addAction(acaoResponder(c, g.id))
                .build();
        c.getSystemService(NotificationManager.class).notify(ID_CONVERSA, n);
    }

    /** "Falar com a Gota" parado na lista de notificações (e no relógio), pronto para responder. */
    static void convite(Context c, boolean ligar) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        if (!ligar) { nm.cancel(ID_CONVITE); return; }
        canais(c);
        Notification n = new Notification.Builder(c, "convite")
                .setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .setContentTitle("💧 Falar com a Gota")
                .setContentText("No relógio: toque em Responder e fale.")
                .setOnlyAlertOnce(true)
                .addAction(acaoResponder(c, "gota"))
                .build();
        nm.notify(ID_CONVITE, n);
    }

    /** Aviso simples; copiar = {rótulo, texto} põe um botão que copia o texto. */
    static final int MAOS_LIGADAS = 291, MAOS_PEDIDO = 292;

    /** Aviso fixo enquanto as Mãos estão ligadas: lembra do banco e tem o botão Desligar. */
    static void maosLigadas(Context c) {
        canais(c);
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        nm.cancel(290);
        nm.cancel(MAOS_PEDIDO);
        PendingIntent desligar = PendingIntent.getBroadcast(c, 291, new Intent(c, Receptor.class).setAction("MAOS_OFF"), PendingIntent.FLAG_IMMUTABLE);
        String t = "⚠️ Desligue antes de abrir apps de banco. Elas se desligam sozinhas depois de 5 minutos sem uso.";
        Notification n = new Notification.Builder(c, "convite")
                .setSmallIcon(android.R.drawable.ic_menu_manage)
                .setContentTitle("🖐️ Mãos da Gota ligadas")
                .setContentText(t)
                .setStyle(new Notification.BigTextStyle().bigText(t))
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .addAction(new Notification.Action.Builder(null, "Desligar agora", desligar).build())
                .setContentIntent(desligar)
                .build();
        nm.notify(MAOS_LIGADAS, n);
    }

    /** A Gota precisou das Mãos e elas estão desligadas: um toque leva direto à chave delas. */
    static void pedirMaos(Context c) {
        canais(c);
        String t = "Para fazer isso eu preciso das Mãos. Toque aqui e ligue \"Mãos da Gota\". Lembre de desligar antes de abrir o banco.";
        Notification n = new Notification.Builder(c, CANAL_AVISOS)
                .setSmallIcon(android.R.drawable.ic_menu_manage)
                .setContentTitle("🖐️ Ligar as Mãos para esta tarefa")
                .setContentText(t)
                .setStyle(new Notification.BigTextStyle().bigText(t))
                .setContentIntent(PendingIntent.getActivity(c, 292, MaosPonte.telaLigar(), PendingIntent.FLAG_IMMUTABLE))
                .setAutoCancel(true)
                .setTimeoutAfter(5 * 60_000)
                .build();
        c.getSystemService(NotificationManager.class).notify(MAOS_PEDIDO, n);
    }

    /** As Mãos desligaram: tira o aviso fixo; se foi sozinha (tempo/banco), conta o porquê. */
    static void maosDesligadas(Context c, String motivo, String app) {
        canais(c);
        if (app != null && app.matches("[A-Za-z0-9_]+(\\.[A-Za-z0-9_]+)+")) {   // veio o nome técnico (as Mãos não enxergam o nome do app)
            try { app = c.getPackageManager().getApplicationLabel(c.getPackageManager().getApplicationInfo(app, 0)).toString(); }
            catch (Exception e) { app = ""; }
        }
        c.getSystemService(NotificationManager.class).cancel(MAOS_LIGADAS);
        if (!"banco".equals(motivo) && !"tempo".equals(motivo)) return;
        String texto = "banco".equals(motivo)
                ? "Você abriu " + (app.isEmpty() ? "um app de banco" : app) + ", então as Mãos se desligaram para o banco não bloquear o celular. Quando terminar, toque aqui para religar."
                : "tempo".equals(motivo) ? "Ficaram 5 minutos sem uso e se desligaram, para não atrapalhar os apps de banco."
                : "As Mãos foram desligadas. Toque aqui quando quiser religar.";
        android.content.Intent i = new android.content.Intent(c, MainActivity.class).putExtra("maos", true)
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK | android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP);
        if ("tempo".equals(motivo)) i = new Intent(c, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        Notification n = new Notification.Builder(c, "banco".equals(motivo) ? CANAL_AVISOS : "convite")
                .setSmallIcon(android.R.drawable.ic_lock_idle_lock)
                .setContentTitle("🖐️ Mãos da Gota desligadas")
                .setContentText(texto)
                .setStyle(new Notification.BigTextStyle().bigText(texto))
                .setContentIntent(PendingIntent.getActivity(c, 290, i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT))
                .setAutoCancel(true)
                .setTimeoutAfter(30 * 60_000)
                .build();
        c.getSystemService(NotificationManager.class).notify(290, n);
    }

    static void aviso(Context c, int id, String titulo, String texto, String[] copiar) {
        canais(c);
        Notification.Builder b = new Notification.Builder(c, CANAL_AVISOS)
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle(titulo)
                .setContentText(texto)
                .setStyle(new Notification.BigTextStyle().bigText(texto))
                .setAutoCancel(true);
        if (copiar != null) {
            Intent i = new Intent(c, Receptor.class).setAction("COPIAR").putExtra("texto", copiar[1]).putExtra("id", id);
            b.addAction(new Notification.Action.Builder(null, copiar[0],
                    PendingIntent.getBroadcast(c, id, i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT)).build());
            b.setTimeoutAfter(10 * 60_000L);
        }
        c.getSystemService(NotificationManager.class).notify(id, b.build());
    }

    /** Recebe "Responder" (relógio/notificação) e "Copiar". */
    public static class Receptor extends BroadcastReceiver {
        @Override public void onReceive(Context c, Intent i) {
            if ("COPIAR".equals(i.getAction())) {
                c.getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("Gota", i.getStringExtra("texto")));
                c.getSystemService(NotificationManager.class).cancel(i.getIntExtra("id", 0));
                android.widget.Toast.makeText(c, "Copiado", android.widget.Toast.LENGTH_SHORT).show();
                return;
            }
            if ("MAOS_OFF".equals(i.getAction())) {
                PendingResult pr = goAsync();
                new Thread(() -> {
                    MaosPonte.desligar(c);
                    c.getSystemService(NotificationManager.class).cancel(MAOS_LIGADAS);
                    MaosTile.atualizar(c);
                    pr.finish();
                }).start();
                return;
            }
            if (!"RESPONDER".equals(i.getAction())) return;
            Bundle r = RemoteInput.getResultsFromIntent(i);
            CharSequence tx = r == null ? null : r.getCharSequence(CHAVE);
            if (tx == null || tx.toString().trim().isEmpty()) return;
            try {
                c.startForegroundService(new Intent(c, FloatService.class).setAction("PULSO")
                        .putExtra("gota", i.getStringExtra("gota")).putExtra("texto", tx.toString()));
            } catch (Exception e) { Log.escrever(c, "relógio: " + e); }
        }
    }
}

package app.gota;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.IBinder;
import android.os.PowerManager;

/**
 * "Este celular é servidor": mantém o app (e o cérebro dentro dele) vivo em primeiro plano, para as gotas daqui
 * atenderem os outros aparelhos da conta mesmo com a gotinha escondida e a tela apagada.
 * É separado do FloatService (a gotinha na tela) para um ligar e desligar sem mexer no outro.
 */
public class ServidorService extends Service {
    static volatile boolean rodando = false;
    private static final int AVISO = 43;
    private static final String CHAVE = "servidor_ligado";
    private volatile boolean vivo = false;
    private PowerManager.WakeLock trava;

    /** A pessoa ligou "Este celular é servidor" (vale também depois de reiniciar o aparelho). */
    static boolean ligado(Context c) { return Cerebro.prefs(c).getBoolean(CHAVE, false); }

    static void definir(Context c, boolean ligar) {
        Cerebro.prefs(c).edit().putBoolean(CHAVE, ligar).apply();
        if (ligar) iniciar(c);
        else c.stopService(new Intent(c, ServidorService.class));
    }

    /** Rede de segurança: ligado mas o serviço não está rodando (ex.: app atualizado) → liga de novo. */
    static void garantir(Context c) {
        if (ligado(c) && !rodando && Linux.pronto(c)) iniciar(c);
    }

    private static void iniciar(Context c) {
        try { c.startForegroundService(new Intent(c, ServidorService.class)); }
        catch (Exception e) { Log.escrever(c, "servidor não ligou: " + e); }
    }

    @Override
    public IBinder onBind(Intent i) { return null; }

    @Override
    public void onCreate() {
        super.onCreate();
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel("servidor", "Servidor Gota", NotificationManager.IMPORTANCE_MIN));
        PendingIntent abrir = PendingIntent.getActivity(this, 0, new Intent(this, ServidoresActivity.class), PendingIntent.FLAG_IMMUTABLE);
        PendingIntent parar = PendingIntent.getService(this, 1, new Intent(this, ServidorService.class).setAction("PARAR"), PendingIntent.FLAG_IMMUTABLE);
        Notification n = new Notification.Builder(this, "servidor")
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle("Servidor Gota ligado")
                .setContentText("As gotas deste celular atendem os seus outros aparelhos")
                .setContentIntent(abrir)
                .addAction(new Notification.Action.Builder(null, "Desligar", parar).build())
                .setOngoing(true)
                .build();
        startForeground(AVISO, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        rodando = true;
        vivo = true;
        // sem isto o processador dorme com a tela apagada e o servidor some da rede (o celular-servidor costuma ficar na tomada)
        try {
            trava = getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "gota:servidor");
            trava.setReferenceCounted(false);
            trava.acquire();
        } catch (Exception e) { Log.escrever(this, "servidor: sem trava de energia: " + e); }
        Log.escrever(this, "servidor ligado");
        new Thread(this::vigiar, "gota-servidor").start();
    }

    /** De minuto em minuto: se o cérebro caiu (ex.: a gotinha foi desligada e levou o cérebro junto), liga de novo. */
    private void vigiar() {
        Context c = getApplicationContext();
        while (vivo) {
            try {
                if (Linux.pronto(c) && !Linux.cerebroVivo()) Linux.ligarCerebro(c);
            } catch (Exception e) { Log.escrever(c, "servidor: " + e); }
            for (int i = 0; i < 60 && vivo; i++) {
                try { Thread.sleep(1000); } catch (InterruptedException e) { return; }
            }
        }
    }

    @Override
    public int onStartCommand(Intent i, int flags, int id) {
        if (i != null && "PARAR".equals(i.getAction())) {
            Cerebro.prefs(this).edit().putBoolean(CHAVE, false).apply();
            // avisa o cérebro para não aceitar mais conversas de fora (só se ele já estiver de pé: não acorda à toa)
            String tok = Cerebro.prefs(this).getString("token", "");
            new Thread(() -> {
                try { Api.post("/servidor/config", new org.json.JSONObject().put("aceita", false), tok, 8000); }
                catch (Exception ignored) {}
            }).start();
            stopSelf();
            return START_NOT_STICKY;
        }
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        vivo = false;
        rodando = false;
        try { if (trava != null && trava.isHeld()) trava.release(); } catch (Exception ignored) {}
        Log.escrever(this, "servidor desligado");
        super.onDestroy();   // o cérebro continua de pé (a gotinha pode estar usando); só não é mais mantido acordado
    }

    /** Liga o servidor sozinho quando o aparelho reinicia ou o app é atualizado (se estava ligado). */
    public static class Inicio extends BroadcastReceiver {
        @Override
        public void onReceive(Context c, Intent i) {
            String a = i.getAction();
            if (Intent.ACTION_BOOT_COMPLETED.equals(a) || Intent.ACTION_MY_PACKAGE_REPLACED.equals(a)) garantir(c);
        }
    }
}

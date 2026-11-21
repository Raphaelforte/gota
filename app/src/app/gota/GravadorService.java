package app.gota;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.util.Base64;
import android.widget.Toast;
import java.io.ByteArrayOutputStream;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.JSONObject;

/**
 * Grava a reunião (16 kHz, mono) e manda para o cérebro em pedaços de 20 s enquanto grava.
 * Lá ela é transcrita no próprio aparelho (Whisper), resumida e o áudio é apagado.
 */
public class GravadorService extends Service {
    static volatile boolean gravando = false;
    static volatile long inicio = 0;
    private static final int TAXA = 16000, PEDACO = TAXA * 2 * 20;

    private final ExecutorService envio = Executors.newSingleThreadExecutor();
    private final Handler h = new Handler(Looper.getMainLooper());
    private volatile String rid;
    private int parte = 0;

    @Override public IBinder onBind(Intent i) { return null; }

    private void avisarGota(String estado) {
        try { startService(new Intent(this, FloatService.class).setAction("REUNIAO").putExtra("estado", estado)); } catch (Exception ignored) {}
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && "PARAR".equals(intent.getAction())) {
            gravando = false;
            return START_NOT_STICKY;
        }
        if (gravando) return START_NOT_STICKY;
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel("reuniao", "Gravação de reunião", NotificationManager.IMPORTANCE_LOW));
        PendingIntent parar = PendingIntent.getService(this, 3, new Intent(this, GravadorService.class).setAction("PARAR"), PendingIntent.FLAG_IMMUTABLE);
        inicio = System.currentTimeMillis();
        Notification n = new Notification.Builder(this, "reuniao")
                .setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .setContentTitle("Gravando a reunião")
                .setContentText("A Gota transcreve e resume quando você parar")
                .setUsesChronometer(true).setWhen(inicio)
                .setOngoing(true)
                .addAction(new Notification.Action.Builder(null, "Parar e transcrever", parar).build())
                .build();
        startForeground(2, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE);
        gravando = true;
        avisarGota("gravando");
        new Thread(this::gravar, "gravador").start();
        return START_NOT_STICKY;
    }

    private void gravar() {
        AudioRecord rec = null;
        try {
            rid = Cerebro.chamar(this, "/reuniao/inicio", new JSONObject(), 60000, null).getString("id");
            int min = AudioRecord.getMinBufferSize(TAXA, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
            rec = new AudioRecord(MediaRecorder.AudioSource.MIC, TAXA, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, Math.max(min * 4, 64000));
            rec.startRecording();
            ByteArrayOutputStream buf = new ByteArrayOutputStream();
            byte[] b = new byte[3200];
            while (gravando) {
                int n = rec.read(b, 0, b.length);
                if (n > 0) buf.write(b, 0, n);
                if (buf.size() >= PEDACO) { enviar(buf.toByteArray()); buf.reset(); }
            }
            if (buf.size() > 0) enviar(buf.toByteArray());
            envio.submit(() -> {
                try {
                    Cerebro.chamar(this, "/reuniao/fim", new JSONObject().put("id", rid), 60000, null);
                    avisarGota("enviada");
                } catch (Exception e) { avisarGota("erro"); }
                encerrar();
            });
        } catch (Exception e) {
            gravando = false;
            h.post(() -> Toast.makeText(this, "Não consegui gravar: " + e.getMessage(), Toast.LENGTH_LONG).show());
            avisarGota("erro");
            encerrar();
        } finally {
            if (rec != null) { try { rec.stop(); } catch (Exception ignored) {} rec.release(); }
        }
    }

    private void enviar(byte[] dados) {
        final int p = parte++;
        envio.submit(() -> {
            for (int t = 0; t < 60; t++) {
                try {
                    Cerebro.chamar(this, "/reuniao/pedaco", new JSONObject().put("id", rid).put("parte", p)
                            .put("dados", Base64.encodeToString(dados, Base64.NO_WRAP)), 60000, null);
                    return;
                } catch (Exception e) {
                    try { Thread.sleep(5000); } catch (InterruptedException ie) { return; }
                }
            }
        });
    }

    private void encerrar() {
        gravando = false;
        h.post(() -> { stopForeground(STOP_FOREGROUND_REMOVE); stopSelf(); });
    }
}

package app.gota;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.os.IBinder;
import android.os.PowerManager;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Instala tudo sozinho, num serviço em primeiro plano (o Android corta a internet de apps em segundo plano):
 * Ubuntu → ferramentas → Claude Code → Codex → cérebro. Cada etapa concluída fica marcada, então se a internet cair
 * ou o app fechar, ele continua de onde parou. A tela só mostra frases simples e a porcentagem.
 */
public class Instalador extends Service {
    // estado lido pela tela de instalação
    static volatile int progresso = 0;
    static volatile String frase = "Preparando…", detalhe = "";
    static volatile boolean rodando = false, terminou = false, falhou = false;

    private static final String[][] ETAPAS = {
        // id, frase, início %, fim %
        {"baixar", "Baixando o sistema da Gota", "0", "22"},
        {"extrair", "Organizando os arquivos", "22", "32"},
        {"ferramentas", "Instalando as ferramentas", "32", "68"},
        {"claude", "Instalando o Claude", "68", "88"},
        {"codex", "Instalando o Codex (ChatGPT)", "88", "95"},
        {"cerebro", "Acordando a sua Gota", "95", "100"},
    };
    private static final String PACOTES = "python3 git curl ca-certificates procps ripgrep less unzip";

    private PowerManager.WakeLock trava;
    private NotificationManager nm;

    static void iniciar(Context c) {
        if (rodando) return;
        c.startForegroundService(new Intent(c, Instalador.class));
    }

    @Override public IBinder onBind(Intent i) { return null; }

    @Override
    public int onStartCommand(Intent i, int f, int id) {
        nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel("instalar", "Instalação da Gota", NotificationManager.IMPORTANCE_LOW));
        startForeground(41, notificacao(), android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
        if (!rodando) {
            rodando = true; falhou = false; terminou = false;
            trava = getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "gota:instalar");
            trava.acquire(60 * 60 * 1000L);
            new Thread(this::instalar, "instalador").start();
        }
        return START_NOT_STICKY;
    }

    private Notification notificacao() {
        PendingIntent abrir = PendingIntent.getActivity(this, 0, new Intent(this, InstalarActivity.class),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        return new Notification.Builder(this, "instalar")
                .setSmallIcon(android.R.drawable.stat_sys_download)
                .setContentTitle(falhou ? "A instalação parou" : terminou ? "Sua Gota está pronta!" : "Preparando sua Gota… " + progresso + "%")
                .setContentText(frase)
                .setProgress(100, progresso, false)
                .setOnlyAlertOnce(true)
                .setContentIntent(abrir)
                .build();
    }

    private long ultimaNotif;
    private void avancar(int pct, String fr) {
        progresso = Math.max(progresso, Math.min(100, pct));
        if (fr != null) frase = fr;
        long ag = System.currentTimeMillis();
        if (ag - ultimaNotif > 700) { ultimaNotif = ag; nm.notify(41, notificacao()); }
    }

    private void instalar() {
        Log.escrever(this, "=== instalação iniciada (Android " + android.os.Build.VERSION.RELEASE + ", " + android.os.Build.MODEL + ")");
        try {
            for (String[] e : ETAPAS) {
                File ok = new File(getFilesDir(), "etapas/" + e[0] + ".ok");
                int ini = Integer.parseInt(e[2]), fim = Integer.parseInt(e[3]);
                if (ok.exists()) { avancar(fim, null); continue; }
                avancar(ini, e[1] + "…");
                detalhe = "";
                Exception ultimo = null;
                for (int tent = 1; tent <= 4; tent++) {
                    try {
                        esperarInternet(e[1]);
                        etapa(e[0], ini, fim);
                        ultimo = null;
                        break;
                    } catch (Exception ex) {
                        ultimo = ex;
                        Log.escrever(this, "etapa " + e[0] + " tentativa " + tent + " falhou: " + ex);
                        if (e[0].equals("codex")) break;   // opcional: segue sem o Codex
                        frase = "A conexão oscilou. Tentando de novo…";
                        Thread.sleep(tent * 5000L);
                        frase = e[1] + "…";
                    }
                }
                if (ultimo != null && !e[0].equals("codex")) throw ultimo;
                ok.getParentFile().mkdirs();
                ok.createNewFile();
                avancar(fim, null);
            }
            Linux.marca(this).createNewFile();
            terminou = true;
            frase = "Tudo pronto!";
            Log.escrever(this, "=== instalação concluída");
        } catch (Throwable t) {
            falhou = true;
            frase = sem(t) ? "Sem espaço no aparelho. Libere uns 2 GB e toque em Tentar de novo."
                    : "Não consegui terminar. Verifique sua internet e toque em Tentar de novo.";
            Log.escrever(this, "=== falhou: " + android.util.Log.getStackTraceString(t));
        } finally {
            rodando = false;
            nm.notify(41, notificacao());
            if (trava.isHeld()) trava.release();
            if (terminou) Linux.ligarCerebro(this);
            stopForeground(terminou ? STOP_FOREGROUND_REMOVE : STOP_FOREGROUND_DETACH);
            stopSelf();
        }
    }

    private static boolean sem(Throwable t) {
        String s = String.valueOf(t.getMessage()) + t;
        return s.contains("ENOSPC") || s.contains("No space");
    }

    private void esperarInternet(String fr) throws InterruptedException {
        ConnectivityManager cm = getSystemService(ConnectivityManager.class);
        boolean avisou = false;
        while (true) {
            NetworkCapabilities nc = cm.getNetworkCapabilities(cm.getActiveNetwork());
            if (nc != null && nc.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) break;
            if (!avisou) { avisou = true; frase = "Esperando a internet voltar…"; nm.notify(41, notificacao()); }
            Thread.sleep(3000);
        }
        if (avisou) frase = fr + "…";
    }

    private void etapa(String id, int ini, int fim) throws Exception {
        switch (id) {
            case "baixar": baixarUbuntu(ini, fim); break;
            case "extrair": {
                File tgz = new File(getFilesDir(), "ubuntu.tar.gz"), r = Linux.raiz(this);
                deletar(r);
                r.mkdirs();
                Tar.extrair(tgz, r, (lidos, total) -> avancar(ini + (int) ((fim - ini) * lidos / Math.max(1, total)), null));
                tgz.delete();
                Linux.preparar(this);
                break;
            }
            case "ferramentas": {
                int[] total = {0}, feitos = {0};
                Pattern novos = Pattern.compile("(\\d+) newly installed");
                int rc = Linux.rodar(this,
                        "rm -f /var/lib/dpkg/lock* /var/cache/apt/archives/lock; dpkg --configure -a; "
                        + "apt-get update && apt-get install -y --no-install-recommends " + PACOTES, l -> {
                    Matcher m = novos.matcher(l);
                    if (m.find()) total[0] = Integer.parseInt(m.group(1)) * 3;
                    if (l.startsWith("Get:") || l.startsWith("Unpacking") || l.startsWith("Setting up")) feitos[0]++;
                    if (total[0] > 0) avancar(ini + 4 + (fim - ini - 4) * Math.min(feitos[0], total[0]) / total[0], null);
                });
                if (rc != 0) throw new Exception("apt rc=" + rc);
                break;
            }
            case "claude": {
                avancar(ini + 3, null);
                int[] n = {0};
                int rc = Linux.rodar(this,
                        "set -o pipefail; curl -fsSL --retry 5 https://claude.ai/install.sh -o /tmp/install.sh && bash /tmp/install.sh "
                        + "&& /root/.local/bin/claude --version", l -> avancar(ini + 3 + Math.min(fim - ini - 4, ++n[0]), null));
                if (rc != 0) throw new Exception("claude rc=" + rc);
                break;
            }
            case "codex": {
                int rc = Linux.rodar(this,
                        "set -e; cd /tmp; curl -fsSL --retry 5 -o codex.tgz "
                        + "https://github.com/openai/codex/releases/latest/download/codex-aarch64-unknown-linux-musl.tar.gz; "
                        + "tar xzf codex.tgz; install -m 755 codex-aarch64-unknown-linux-musl /usr/local/bin/codex; rm -f codex.tgz codex-aarch64-*; "
                        + "codex --version", null);
                if (rc != 0) throw new Exception("codex rc=" + rc);
                break;
            }
            case "cerebro": {
                Atualizador.instalarCerebroEmbutido(this);
                break;
            }
        }
    }

    // ---------- download do Ubuntu oficial (imagem do Docker Hub, arm64) ----------

    private void baixarUbuntu(int ini, int fim) throws Exception {
        File tgz = new File(getFilesDir(), "ubuntu.tar.gz");
        String tok = new JSONObject(texto(abrir("https://auth.docker.io/token?service=registry.docker.io&scope=repository:library/ubuntu:pull", null, null)))
                .getString("token");
        JSONArray ms = new JSONObject(texto(abrir("https://registry-1.docker.io/v2/library/ubuntu/manifests/24.04", tok,
                "application/vnd.oci.image.index.v1+json, application/vnd.docker.distribution.manifest.list.v2+json"))).getJSONArray("manifests");
        JSONObject m = null;
        for (int i = 0; i < ms.length(); i++) {
            JSONObject p = ms.getJSONObject(i).getJSONObject("platform");
            if ("arm64".equals(p.optString("architecture")) && "linux".equals(p.optString("os"))) m = ms.getJSONObject(i);
        }
        if (m == null) throw new Exception("sem imagem arm64");
        JSONObject man = new JSONObject(texto(abrir("https://registry-1.docker.io/v2/library/ubuntu/manifests/" + m.getString("digest"), tok, m.getString("mediaType"))));
        JSONObject camada = man.getJSONArray("layers").getJSONObject(0);
        String dig = camada.getString("digest");
        long total = camada.optLong("size", 30_000_000);
        // continua um download interrompido (Range), em vez de começar do zero
        long ja = tgz.exists() ? tgz.length() : 0;
        HttpURLConnection c = abrir("https://registry-1.docker.io/v2/library/ubuntu/blobs/" + dig, tok, null);
        if (ja > 0 && ja < total) c.setRequestProperty("Range", "bytes=" + ja + "-");
        boolean continua = c.getResponseCode() == 206;
        if (!continua) ja = 0;
        java.security.MessageDigest sha = java.security.MessageDigest.getInstance("SHA-256");
        if (continua) try (InputStream old = new java.io.FileInputStream(tgz)) {
            byte[] b = new byte[65536]; int n;
            while ((n = old.read(b)) > 0) sha.update(b, 0, n);
        }
        try (InputStream in = c.getInputStream(); OutputStream o = new FileOutputStream(tgz, continua)) {
            byte[] b = new byte[65536]; int n; long feito = ja;
            while ((n = in.read(b)) > 0) {
                o.write(b, 0, n); sha.update(b, 0, n); feito += n;
                avancar(ini + (int) ((fim - ini) * feito / total), null);
                detalhe = (feito / 1048576) + " de " + (total / 1048576) + " MB";
            }
        }
        StringBuilder hex = new StringBuilder();
        for (byte x : sha.digest()) hex.append(String.format("%02x", x));
        if (!dig.equals("sha256:" + hex)) { tgz.delete(); throw new Exception("arquivo corrompido (sha256)"); }
        detalhe = "";
    }

    private static HttpURLConnection abrir(String u, String auth, String accept) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(u).openConnection();
        if (auth != null) c.setRequestProperty("Authorization", "Bearer " + auth);
        if (accept != null) c.setRequestProperty("Accept", accept);
        c.setConnectTimeout(20000);
        c.setReadTimeout(60000);
        return c;
    }

    private static String texto(HttpURLConnection c) throws Exception {
        try (InputStream in = c.getInputStream()) { return new String(in.readAllBytes(), "UTF-8"); }
    }

    static void deletar(File f) {
        if (f.isDirectory() && !java.nio.file.Files.isSymbolicLink(f.toPath())) {
            File[] l = f.listFiles();
            if (l != null) for (File x : l) deletar(x);
        }
        f.delete();
    }
}

package app.gota;

import android.content.Context;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileWriter;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * O Linux (Ubuntu) escondido dentro do app: fica em files/ubuntu e roda com o proot que vem nos jniLibs.
 * A pessoa nunca vê nada disto; o instalador e o cérebro usam {@link #comando}.
 */
final class Linux {
    interface Linha { void ler(String l); }

    /** Sem isto, alguns Android (ex.: Samsung) congelam o app com a tela apagada, mesmo com o serviço em primeiro plano. */
    static boolean livreDaBateria(Context c) {
        return c.getSystemService(android.os.PowerManager.class).isIgnoringBatteryOptimizations(c.getPackageName());
    }

    static void pedirLiberacaoBateria(android.app.Activity a) {
        if (livreDaBateria(a)) return;
        try {
            a.startActivity(new android.content.Intent(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    android.net.Uri.parse("package:" + a.getPackageName())));
        } catch (Exception e) {
            try { a.startActivity(new android.content.Intent(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)); } catch (Exception ignored) {}
        }
    }

    static File raiz(Context c) { return new File(c.getFilesDir(), "ubuntu"); }

    /** Pasta do cérebro dentro do Linux (/root/gota). */
    static File pastaCerebro(Context c) { return new File(raiz(c), "root/gota"); }

    static File marca(Context c) { return new File(c.getFilesDir(), "instalado.ok"); }

    /** Tudo instalado (Linux, ferramentas, Claude Code e cérebro). */
    static boolean pronto(Context c) { return marca(c).exists(); }

    static final String PATH = "/root/.local/bin:/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin";

    private static final String[][] FAKES = {
        {"loadavg", "/proc/loadavg", "0.12 0.07 0.02 2/165 765\n"},
        {"stat", "/proc/stat", "cpu  1957 0 2877 93280 262 342 254 87 0 0\ncpu0 31 0 226 12027 82 10 4 9 0 0\nintr 63361 0 0 0 0 0 0 0 0 0 0 0\nctxt 38014093\nbtime 1694292441\nprocesses 26442\nprocs_running 1\nprocs_blocked 0\nsoftirq 75663 0 5903 6 25375 10774 0 243 11685 0 21677\n"},
        {"uptime", "/proc/uptime", "124.08 932.80\n"},
        {"version", "/proc/version", "Linux version 6.2.1 (gota@localhost) (gcc 12) #1 SMP PREEMPT_DYNAMIC\n"},
        {"vmstat", "/proc/vmstat", "nr_free_pages 1743136\nnr_zone_inactive_anon 179281\nnr_zone_active_anon 7183\n"},
        {"cap_last_cap", "/proc/sys/kernel/cap_last_cap", "40\n"},
        {"max_user_watches", "/proc/sys/fs/inotify/max_user_watches", "4096\n"},
        {"overflowuid", "/proc/sys/kernel/overflowuid", "65534\n"},
        {"overflowgid", "/proc/sys/kernel/overflowgid", "65534\n"}};

    /** Arquivos de configuração que o Linux precisa para funcionar dentro do Android (refeitos a cada uso). */
    static void preparar(Context c) throws Exception {
        File r = raiz(c), fake = new File(c.getFilesDir(), "fake");
        new File(fake, "sys_empty").mkdirs();
        new File(fake, "shm").mkdirs();
        for (String[] f : FAKES) escrever(new File(fake, f[0]), f[2]);
        escrever(new File(r, "etc/resolv.conf"), "nameserver 8.8.8.8\nnameserver 1.1.1.1\n");
        escrever(new File(r, "etc/apt/apt.conf.d/99gota"), "APT::Sandbox::User \"root\";\nAcquire::Retries \"5\";\nDpkg::Use-Pty \"0\";\n");
        if (!new File(r, "etc/hosts").exists() || new File(r, "etc/hosts").length() == 0)
            escrever(new File(r, "etc/hosts"), "127.0.0.1 localhost\n::1 localhost\n");
    }

    static void escrever(File f, String s) throws Exception {
        f.getParentFile().mkdirs();
        try (FileWriter w = new FileWriter(f)) { w.write(s); }
    }

    /** Monta o processo que roda um script bash dentro do Ubuntu, como root, com os sinais destravados. */
    static ProcessBuilder comando(Context c, String script, String... env) {
        String nat = c.getApplicationInfo().nativeLibraryDir;
        File fake = new File(c.getFilesDir(), "fake");
        List<String> a = new ArrayList<>(Arrays.asList(nat + "/libproot.so",
                "--kill-on-exit", "--link2symlink", "--sysvipc", "-L", "-0",
                "--kernel-release=\\Linux\\localhost\\6.2.1\\#1 SMP PREEMPT_DYNAMIC\\aarch64\\localdomain\\-1\\",
                "-r", raiz(c).getAbsolutePath(), "-b", "/dev", "-b", "/proc", "-b", "/sys",
                "-b", "/dev/urandom:/dev/random", "-b", "/proc/self/fd:/dev/fd",
                "-b", "/proc/self/fd/0:/dev/stdin", "-b", "/proc/self/fd/1:/dev/stdout", "-b", "/proc/self/fd/2:/dev/stderr",
                "-b", new File(fake, "shm").getAbsolutePath() + ":/dev/shm",
                "-b", new File(fake, "sys_empty").getAbsolutePath() + ":/sys/fs/selinux"));
        for (String[] f : FAKES) { a.add("-b"); a.add(new File(fake, f[0]).getAbsolutePath() + ":" + f[1]); }
        // armazenamento compartilhado (Documentos, Downloads…), quando a pessoa der a permissão
        if (new File("/storage/emulated/0").canRead()) { a.add("-b"); a.add("/storage/emulated/0:/sdcard"); }
        a.addAll(Arrays.asList("-w", "/root", "/usr/bin/env", "-i", "HOME=/root", "PATH=" + PATH, "LANG=C.UTF-8",
                "TERM=xterm-256color", "DEBIAN_FRONTEND=noninteractive", "TZ=" + java.util.TimeZone.getDefault().getID()));
        a.addAll(Arrays.asList(env));
        a.addAll(Arrays.asList("/usr/bin/perl", "-e",
                "use POSIX; $SIG{PIPE}=\"DEFAULT\"; sigprocmask(SIG_SETMASK, POSIX::SigSet->new); exec @ARGV or die",
                "/bin/bash", "-c", script));
        ProcessBuilder pb = new ProcessBuilder(a).redirectErrorStream(true);
        pb.environment().put("PROOT_LOADER", nat + "/libproot-loader.so");
        pb.environment().put("PROOT_TMP_DIR", c.getCacheDir().getAbsolutePath());
        pb.environment().put("LD_LIBRARY_PATH", nat);
        return pb;
    }

    /** Roda e espera; cada linha de saída vai para o leitor (e para o log de instalação). */
    static int rodar(Context c, String script, Linha leitor) throws Exception {
        preparar(c);
        Process p = comando(c, script).start();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
            String l;
            while ((l = r.readLine()) != null) {
                Log.escrever(c, "  " + l);
                if (leitor != null) leitor.ler(l);
            }
        }
        return p.waitFor();
    }

    // ---------- o cérebro (servidor da Gota) ----------

    static final int PORTA = 8766;
    private static Process cerebro;

    static synchronized boolean cerebroVivo() { return (cerebro != null && cerebro.isAlive()) || portaResponde(); }

    /** Já tem um cérebro atendendo na porta (ex.: de antes de o app reiniciar)? */
    static boolean portaResponde() {
        try {
            java.net.HttpURLConnection h = (java.net.HttpURLConnection) new java.net.URL("http://127.0.0.1:" + PORTA + "/status").openConnection();
            h.setConnectTimeout(800); h.setReadTimeout(1500);
            return h.getResponseCode() == 200;
        } catch (Exception e) { return false; }
    }

    /** Liga o cérebro se ainda não estiver rodando (chamado de dentro do serviço em primeiro plano). */
    static synchronized void ligarCerebro(Context c) {
        if (!pronto(c) || cerebroVivo()) return;
        try {
            Atualizador.instalarCerebroEmbutido(c);
            preparar(c);
            ProcessBuilder pb = comando(c, "cd /root/gota && exec python3 -u servidor.py",
                    "GOTA_PORTA=" + PORTA, "GOTA_DIR=/root/gota",
                    // o Linux já fica isolado dentro do app (área privada do Android): é a "sandbox deliberada" que o Claude Code exige para rodar como root
                    "IS_SANDBOX=1");
            pb.redirectOutput(new File(c.getFilesDir(), "cerebro.log"));
            cerebro = pb.start();
            Log.escrever(c, "cérebro ligado");
        } catch (Exception e) {
            Log.escrever(c, "falha ao ligar o cérebro: " + e);
        }
    }

    /** Desliga de verdade: pede para o cérebro sair, força o fim do processo e espera a porta ficar livre. */
    static synchronized void desligarCerebro(Context c) {
        try { Api.post("/sair", new org.json.JSONObject(), Cerebro.prefs(c).getString("token", ""), 3000); } catch (Exception ignored) {}
        if (cerebro != null) { cerebro.destroyForcibly(); cerebro = null; }
        for (int i = 0; i < 25 && portaResponde(); i++) {
            try { Thread.sleep(200); } catch (InterruptedException e) { return; }
        }
    }
}

package app.gota;

import android.content.Context;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.SecureRandom;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;
import javax.crypto.Cipher;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;
import org.json.JSONObject;

/**
 * Backup da Gota: um arquivo .gota com gotas, atalhos, preferências, conversas e a memória do Claude.
 * NUNCA leva logins, senhas nem chaves de API (no aparelho novo é só conectar a conta de novo).
 * Com senha, o arquivo é cifrado (AES-256-GCM, chave derivada da senha com PBKDF2).
 */
final class Backup {
    private static final byte[] MAGICO = "GOTA1".getBytes(StandardCharsets.US_ASCII);
    static final class SenhaErrada extends Exception {}
    static final class PrecisaSenha extends Exception {}

    // o que vai (relativo à pasta /root do Linux) — e o que nunca vai
    private static final String[] DO_CEREBRO = {"gota/gotas.json", "gota/pilulas.json", "gota/config.json", "gota/agenda.json", "gota/caixa.json"};
    private static final String[] PREFS = {"apelido", "sons"};

    /** Recebe cada item do pacote (nome dentro do .gota e o conteúdo). */
    private interface Item { void por(String nome, byte[] b) throws Exception; }

    /** A lista única do que vai no pacote (menos o sobre.json): usada pelo backup e pelo hash da sincronização. */
    private static void conteudo(Context c, Item saida) throws Exception {
        File root = new File(Linux.raiz(c), "root");
        for (String rel : DO_CEREBRO) adicionar(saida, "linux/" + rel, new File(root, rel));
        // memória do Claude Code (notas que ele guarda sobre a pessoa); nada de credenciais
        File proj = new File(root, ".claude/projects");
        File[] ps = proj.listFiles();
        if (ps != null) for (File p : ps) {
            File mem = new File(p, "memory");
            File[] ms = mem.listFiles();
            if (ms != null) for (File m : ms) if (m.isFile()) adicionar(saida, "linux/.claude/projects/" + p.getName() + "/memory/" + m.getName(), m);
        }
        adicionar(saida, "linux/.claude/CLAUDE.md", new File(root, ".claude/CLAUDE.md"));
        // conversas de cada gota
        File[] hs = c.getFilesDir().listFiles((d, n) -> n.startsWith("historico-") && n.endsWith(".json"));
        if (hs != null) for (File h : hs) adicionar(saida, "app/" + h.getName(), h);
        JSONObject pr = new JSONObject();
        for (String k : PREFS) if (Cerebro.prefs(c).contains(k)) pr.put(k, Cerebro.prefs(c).getAll().get(k));
        saida.por("app/prefs.json", pr.toString().getBytes(StandardCharsets.UTF_8));
    }

    static byte[] criar(Context c, String senha) throws Exception { return criar(c, senha, null); }

    /**
     * Cria o pacote. Se {@code hash} não for nulo, hash[0] recebe o hash estável do conteúdo que foi junto
     * (o mesmo de {@link #hashConteudo}), sem o sobre.json (que tem data) e antes da criptografia (que tem sal/IV aleatórios).
     */
    static byte[] criar(Context c, String senha, String[] hash) throws Exception {
        ByteArrayOutputStream bruto = new ByteArrayOutputStream();
        java.util.TreeMap<String, byte[]> itens = new java.util.TreeMap<>();
        try (ZipOutputStream z = new ZipOutputStream(bruto)) {
            conteudo(c, (nome, b) -> {
                z.putNextEntry(new ZipEntry(nome));
                z.write(b);
                z.closeEntry();
                if (hash != null) itens.put(nome, b);
            });
            z.putNextEntry(new ZipEntry("sobre.json"));
            z.write(new JSONObject().put("versao", 1).put("criado", System.currentTimeMillis())
                    .put("aparelho", android.os.Build.MODEL).toString().getBytes(StandardCharsets.UTF_8));
            z.closeEntry();
        }
        if (hash != null) hash[0] = resumo(itens);
        byte[] zip = bruto.toByteArray();
        return senha == null || senha.isEmpty() ? zip : cifrar(zip, senha);
    }

    /** SHA-256 do conteúdo atual (mesma lista do pacote, em ordem de nome): só muda quando algo sincronizável muda. */
    static String hashConteudo(Context c) throws Exception {
        java.util.TreeMap<String, byte[]> itens = new java.util.TreeMap<>();
        conteudo(c, itens::put);
        return resumo(itens);
    }

    private static String resumo(java.util.TreeMap<String, byte[]> itens) throws Exception {
        java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
        for (java.util.Map.Entry<String, byte[]> e : itens.entrySet()) {
            md.update(e.getKey().getBytes(StandardCharsets.UTF_8));
            md.update((byte) 0);
            md.update(Long.toString(e.getValue().length).getBytes(StandardCharsets.US_ASCII));
            md.update((byte) 0);
            md.update(e.getValue());
        }
        StringBuilder s = new StringBuilder();
        for (byte b : md.digest()) s.append(String.format(java.util.Locale.ROOT, "%02x", b));
        return s.toString();
    }

    private static void adicionar(Item saida, String nome, File f) throws Exception {
        if (!f.isFile()) return;
        saida.por(nome, Files.readAllBytes(f.toPath()));
    }

    /** Confere a senha de um pacote sem restaurar nada (lança SenhaErrada / PrecisaSenha). */
    static void conferirSenha(byte[] dados, String senha) throws Exception {
        if (!comecaCom(dados, MAGICO)) return;
        if (senha == null || senha.isEmpty()) throw new PrecisaSenha();
        decifrar(dados, senha);
    }

    /** Restaura por cima do que existe (logins e chaves do aparelho continuam como estão). */
    static void restaurar(Context c, byte[] dados, String senha) throws Exception {
        if (comecaCom(dados, MAGICO)) {
            if (senha == null || senha.isEmpty()) throw new PrecisaSenha();
            dados = decifrar(dados, senha);
        }
        File root = new File(Linux.raiz(c), "root"), app = c.getFilesDir();
        String cRoot = root.getCanonicalPath() + File.separator, cApp = app.getCanonicalPath() + File.separator;
        boolean achou = false;
        try (ZipInputStream z = new ZipInputStream(new ByteArrayInputStream(dados))) {
            ZipEntry e;
            while ((e = z.getNextEntry()) != null) {
                String n = e.getName();
                byte[] b = z.readAllBytes();
                if (n.equals("sobre.json")) { achou = true; continue; }
                if (n.equals("app/prefs.json")) {
                    JSONObject pr = new JSONObject(new String(b, StandardCharsets.UTF_8));
                    android.content.SharedPreferences.Editor ed = Cerebro.prefs(c).edit();
                    if (pr.has("apelido")) ed.putString("apelido", pr.optString("apelido"));
                    if (pr.has("sons")) ed.putBoolean("sons", pr.optBoolean("sons", true));
                    ed.apply();
                    continue;
                }
                File destino;
                if (n.startsWith("linux/")) destino = new File(root, n.substring(6));
                else if (n.startsWith("app/historico-")) destino = new File(app, n.substring(4));
                else continue;
                String can = destino.getCanonicalPath();
                if (!can.startsWith(cRoot) && !can.startsWith(cApp)) continue;   // nada fora das pastas da Gota
                if (can.contains("/contas") || can.endsWith("token") || can.endsWith("token-longo") || can.endsWith("provedores.json") || can.contains(".credentials")
                        || can.endsWith("integracoes.json") || can.contains("/gota/mcp/")   // chaves das integrações também nunca
                        || can.contains("/gota/email-") || can.endsWith("agenda-pendentes.json")   // nem senhas de e-mail e pedidos pendentes
                        || can.contains("/gota/rede")) continue;   // nem a rede de gotas (token da conta e frase)
                destino.getParentFile().mkdirs();
                try (FileOutputStream o = new FileOutputStream(destino)) { o.write(b); }
            }
        }
        if (!achou) throw new Exception("Esse arquivo não é um backup da Gota.");
        // o nome da pessoa também vive no cérebro (config.json): leva para o campo do app se ele estiver vazio
        try {
            JSONObject cfg = new JSONObject(new String(Files.readAllBytes(new File(root, "gota/config.json").toPath()), StandardCharsets.UTF_8));
            if (Cerebro.prefs(c).getString("apelido", "").isEmpty() && !cfg.optString("nome").isEmpty())
                Cerebro.prefs(c).edit().putString("apelido", cfg.optString("nome")).apply();
        } catch (Exception ignored) {}
        Linux.desligarCerebro(c);
        new Thread(() -> Linux.ligarCerebro(c)).start();
    }

    static boolean temSenha(byte[] dados) { return comecaCom(dados, MAGICO); }

    private static boolean comecaCom(byte[] d, byte[] p) {
        if (d.length < p.length) return false;
        for (int i = 0; i < p.length; i++) if (d[i] != p[i]) return false;
        return true;
    }

    private static SecretKeySpec chave(String senha, byte[] sal) throws Exception {
        PBEKeySpec spec = new PBEKeySpec(senha.toCharArray(), sal, 210_000, 256);
        return new SecretKeySpec(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded(), "AES");
    }

    private static byte[] cifrar(byte[] claro, String senha) throws Exception {
        byte[] sal = new byte[16], iv = new byte[12];
        SecureRandom r = new SecureRandom();
        r.nextBytes(sal); r.nextBytes(iv);
        Cipher ci = Cipher.getInstance("AES/GCM/NoPadding");
        ci.init(Cipher.ENCRYPT_MODE, chave(senha, sal), new GCMParameterSpec(128, iv));
        byte[] cif = ci.doFinal(claro);
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        o.write(MAGICO); o.write(sal); o.write(iv); o.write(cif);
        return o.toByteArray();
    }

    private static byte[] decifrar(byte[] d, String senha) throws Exception {
        int p = MAGICO.length;
        byte[] sal = java.util.Arrays.copyOfRange(d, p, p + 16), iv = java.util.Arrays.copyOfRange(d, p + 16, p + 28);
        Cipher ci = Cipher.getInstance("AES/GCM/NoPadding");
        ci.init(Cipher.DECRYPT_MODE, chave(senha, sal), new GCMParameterSpec(128, iv));
        try { return ci.doFinal(d, p + 28, d.length - p - 28); }
        catch (javax.crypto.AEADBadTagException e) { throw new SenhaErrada(); }
    }

    static byte[] ler(InputStream in) throws Exception {
        byte[] b = in.readNBytes(200 << 20);
        if (b.length >= (200 << 20)) throw new Exception("Arquivo grande demais.");
        return b;
    }
}

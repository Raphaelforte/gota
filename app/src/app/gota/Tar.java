package app.gota;

import android.system.Os;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.zip.GZIPInputStream;

/** Extrai .tar.gz sem ferramentas externas. Hardlinks viram cópias (o Android não permite hardlinks em dados de app). */
final class Tar {
    interface Progresso { void mostrar(long lidos, long total); }

    static void extrair(File tgz, File destino) throws IOException { extrair(tgz, destino, null); }

    static void extrair(File tgz, File destino, Progresso prog) throws IOException {
        String canon = destino.getCanonicalPath() + File.separator;
        final long total = tgz.length();
        final long[] lidos = {0};
        InputStream bruto = new FilterInputStream(new FileInputStream(tgz)) {
            @Override public int read(byte[] b, int o, int n) throws IOException {
                int r = super.read(b, o, n);
                if (r > 0) { lidos[0] += r; if (prog != null) prog.mostrar(lidos[0], total); }
                return r;
            }
        };
        try (InputStream in = new BufferedInputStream(new GZIPInputStream(bruto, 65536), 65536)) {
            byte[] h = new byte[512];
            String nomeLongo = null, linkLongo = null;
            java.util.List<String[]> hardlinks = new java.util.ArrayList<>();
            while (true) {
                if (!ler(in, h)) break;
                if (vazio(h)) break;
                String nome = str(h, 0, 100), prefixo = str(h, 345, 155), link = str(h, 157, 100);
                if (!prefixo.isEmpty() && h[257] == 'u') nome = prefixo + "/" + nome;
                long tam = oct(h, 124, 12);
                int modo = (int) oct(h, 100, 8);
                char tipo = (char) h[156];
                if (tipo == 'L' || tipo == 'K' || tipo == 'x' || tipo == 'g') {
                    byte[] d = new byte[(int) tam];
                    ler(in, d);
                    pular(in, (512 - tam % 512) % 512);
                    if (tipo == 'L') nomeLongo = cstr(d);
                    else if (tipo == 'K') linkLongo = cstr(d);
                    else if (tipo == 'x') {
                        for (String l : new String(d, StandardCharsets.UTF_8).split("\n")) {
                            int e = l.indexOf(' '), q = l.indexOf('=');
                            if (e < 0 || q < 0) continue;
                            String k = l.substring(e + 1, q), v = l.substring(q + 1);
                            if (k.equals("path")) nomeLongo = v;
                            if (k.equals("linkpath")) linkLongo = v;
                        }
                    }
                    continue;
                }
                if (nomeLongo != null) { nome = nomeLongo; nomeLongo = null; }
                if (linkLongo != null) { link = linkLongo; linkLongo = null; }
                while (nome.startsWith("./")) nome = nome.substring(2);
                File f = new File(destino, nome);
                if (!(f.getCanonicalPath() + (tipo == '5' ? File.separator : "")).startsWith(canon) && !f.getCanonicalPath().equals(destino.getCanonicalPath()))
                    throw new IOException("caminho inválido no arquivo: " + nome);
                if (f.getParentFile() != null) f.getParentFile().mkdirs();
                switch (tipo) {
                    case '5':
                        f.mkdirs();
                        chmod(f, modo | 0700);
                        break;
                    case '2':
                        f.delete();
                        try { Os.symlink(link, f.getPath()); } catch (Exception e) { throw new IOException("symlink " + nome + ": " + e); }
                        break;
                    case '1':
                        hardlinks.add(new String[]{link, nome});
                        break;
                    case '0': case '\0': case '7': {
                        f.delete();
                        try (OutputStream o = new FileOutputStream(f)) { copiar(in, o, tam); }
                        pular(in, (512 - tam % 512) % 512);
                        chmod(f, modo | 0600);
                        continue;
                    }
                    default:   // dispositivos e fifos: ignorados
                        break;
                }
                pular(in, tam + (512 - tam % 512) % 512);
            }
            for (String[] hl : hardlinks) {   // cópia depois, quando o original já existe
                File de = new File(destino, hl[0].replaceFirst("^\\./", "")), para = new File(destino, hl[1]);
                para.delete();
                if (de.exists()) { Files.copy(de.toPath(), para.toPath()); chmod(para, 0755); }
            }
        }
    }

    private static void chmod(File f, int m) { try { Os.chmod(f.getPath(), m & 07777); } catch (Exception ignored) {} }
    private static boolean ler(InputStream in, byte[] b) throws IOException {
        int n = 0;
        while (n < b.length) { int r = in.read(b, n, b.length - n); if (r < 0) return false; n += r; }
        return true;
    }
    private static void pular(InputStream in, long n) throws IOException {
        while (n > 0) { long s = in.skip(n); if (s <= 0) { if (in.read() < 0) return; s = 1; } n -= s; }
    }
    private static void copiar(InputStream in, OutputStream o, long n) throws IOException {
        byte[] b = new byte[65536];
        while (n > 0) { int r = in.read(b, 0, (int) Math.min(b.length, n)); if (r < 0) throw new EOFException(); o.write(b, 0, r); n -= r; }
    }
    private static boolean vazio(byte[] h) { for (byte x : h) if (x != 0) return false; return true; }
    private static String str(byte[] h, int o, int n) { int e = o; while (e < o + n && h[e] != 0) e++; return new String(h, o, e - o, StandardCharsets.UTF_8); }
    private static String cstr(byte[] d) { int e = 0; while (e < d.length && d[e] != 0) e++; return new String(d, 0, e, StandardCharsets.UTF_8); }
    private static long oct(byte[] h, int o, int n) {
        if ((h[o] & 0x80) != 0) { long v = 0; for (int i = o + 1; i < o + n; i++) v = (v << 8) | (h[i] & 0xff); return v; }
        String s = str(h, o, n).trim();
        return s.isEmpty() ? 0 : Long.parseLong(s, 8);
    }
}

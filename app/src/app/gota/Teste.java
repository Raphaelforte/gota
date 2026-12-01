package app.gota;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import java.io.File;
import java.nio.file.Files;

/**
 * Testes automáticos por adb (am broadcast). SÓ funciona em versão de desenvolvimento (debuggable);
 * na versão publicada não faz nada.
 */
public class Teste extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent i) {
        if ((c.getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) == 0) return;
        PendingResult pr = goAsync();
        new Thread(() -> {
            StringBuilder s = new StringBuilder();
            try {
                String acao = String.valueOf(i.getStringExtra("acao"));
                if (acao.equals("backup")) {
                    File d = c.getCacheDir();
                    byte[] sem = Backup.criar(c, ""), com = Backup.criar(c, "senha-teste-123");
                    Files.write(new File(d, "teste-sem.gota").toPath(), sem);
                    Files.write(new File(d, "teste-com.gota").toPath(), com);
                    s.append("criado sem senha: ").append(sem.length).append(" bytes; com senha: ").append(com.length).append(" bytes\n");
                    s.append("cifrado? ").append(Backup.temSenha(com)).append(" / sem senha cifrado? ").append(Backup.temSenha(sem)).append('\n');
                    try { Backup.restaurar(c, com, "errada"); s.append("ERRO: aceitou senha errada\n"); }
                    catch (Backup.SenhaErrada e) { s.append("senha errada recusada: ok\n"); }
                    try { Backup.restaurar(c, com, null); s.append("ERRO: restaurou sem senha\n"); }
                    catch (Backup.PrecisaSenha e) { s.append("pediu a senha: ok\n"); }
                    Backup.restaurar(c, com, "senha-teste-123");
                    s.append("restaurado com a senha certa: ok\n");
                } else if (acao.equals("restaurar")) {
                    Backup.restaurar(c, Files.readAllBytes(new File(c.getCacheDir(), i.getStringExtra("arquivo")).toPath()), i.getStringExtra("senha"));
                    s.append("restaurado: ok\n");
                } else if (acao.equals("conta_url")) {   // aponta a Conta Gota para um servidor de teste (vazio = padrão)
                    String u = i.getStringExtra("url");
                    if (u == null || u.isEmpty()) Sincronia.prefs(c).edit().remove("conta_url").commit();
                    else Sincronia.prefs(c).edit().putString("conta_url", u).commit();
                    s.append("conta_url=").append(Sincronia.url(c)).append('\n');
                } else if (acao.equals("conta_hash")) {
                    s.append("hash=").append(Backup.hashConteudo(c)).append(" de novo=").append(Backup.hashConteudo(c)).append('\n');
                } else if (acao.equals("relatorio")) {
                    s.append(Relatorio.montar(c));
                } else if (acao.equals("complemento")) {
                    Complemento.instalar(c, new File(c.getCacheDir(), "maos.apk"));
                    s.append("instalação do complemento pedida\n");
                } else if (acao.equals("estado")) {
                    s.append("pronto=").append(Linux.pronto(c)).append(" cerebro=").append(Linux.cerebroVivo())
                     .append(" versaoCerebro=").append(Atualizador.versaoInstalada(c)).append('\n');
                }
            } catch (Throwable t) {
                s.append("FALHOU: ").append(android.util.Log.getStackTraceString(t));
            }
            try { Files.write(new File(c.getCacheDir(), "teste.txt").toPath(), s.toString().getBytes("UTF-8")); } catch (Exception ignored) {}
            pr.finish();
        }).start();
    }
}

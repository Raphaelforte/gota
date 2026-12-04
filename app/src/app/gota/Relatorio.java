package app.gota;

import android.content.Context;
import android.content.Intent;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;

/** "Enviar relatório": junta os logs técnicos (sem senhas, tokens nem chaves) para a pessoa mandar ao suporte. */
final class Relatorio {
    static String montar(Context c) {
        StringBuilder s = new StringBuilder("Relatório da Gota\n");
        try {
            s.append("App: ").append(c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName)
             .append(" (").append(c.getPackageManager().getPackageInfo(c.getPackageName(), 0).getLongVersionCode()).append(")\n");
        } catch (Exception ignored) {}
        s.append("Cérebro: v").append(Atualizador.versaoInstalada(c)).append(Linux.cerebroVivo() ? " (ligado)" : " (desligado)").append('\n');
        s.append("Aparelho: ").append(android.os.Build.MANUFACTURER).append(' ').append(android.os.Build.MODEL)
         .append(", Android ").append(android.os.Build.VERSION.RELEASE).append('\n');
        s.append("Instalado: ").append(Linux.pronto(c) ? "sim" : "não").append('\n');
        File livre = c.getFilesDir();
        s.append("Espaço livre: ").append(livre.getUsableSpace() / 1048576).append(" MB\n");
        s.append("\n--- instalação ---\n").append(fim(new File(c.getFilesDir(), "instalacao.log"), 250));
        s.append("\n--- cérebro ---\n").append(fim(new File(Linux.pastaCerebro(c), "servidor.log"), 120));
        s.append("\n--- saída do cérebro ---\n").append(fim(new File(c.getFilesDir(), "cerebro.log"), 60));
        return limpar(s.toString());
    }

    private static String fim(File f, int linhas) {
        try {
            List<String> l = Files.readAllLines(f.toPath(), StandardCharsets.UTF_8);
            return String.join("\n", l.subList(Math.max(0, l.size() - linhas), l.size())) + "\n";
        } catch (Exception e) { return "(sem registro)\n"; }
    }

    /** Apaga qualquer coisa que pareça senha, token, chave ou e-mail antes de compartilhar. */
    static String limpar(String t) {
        return t.replaceAll("(?i)(bearer|token|authorization|api[_-]?key|senha|password|secret|code)([\"'=: ]+)[^\\s\"',}]+", "$1$2[removido]")
                .replaceAll("\\bsk-[A-Za-z0-9_\\-]{8,}", "[chave removida]")
                .replaceAll("\\b[A-Za-z0-9_\\-]{32,}\\b", "[removido]")
                .replaceAll("[A-Za-z0-9._%+\\-]+@[A-Za-z0-9.\\-]+\\.[A-Za-z]{2,}", "[e-mail]")
                .replaceAll("(?i)https://[^\\s]*(oauth|authorize|callback)[^\\s]*", "[link de login removido]");
    }

    static void enviar(Context c) {
        String t = montar(c);
        if (t.length() > 90_000) t = t.substring(t.length() - 90_000);
        Intent i = new Intent(Intent.ACTION_SEND).setType("text/plain")
                .putExtra(Intent.EXTRA_SUBJECT, "Relatório da Gota")
                .putExtra(Intent.EXTRA_TEXT, t);
        c.startActivity(Intent.createChooser(i, "Enviar relatório").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }

    static final String PRIVACIDADE =
        "Como a Gota trata os seus dados\n\n"
        + "• Tudo fica no seu aparelho. A Gota instala um pequeno Linux dentro dela mesma, numa área privada que outros apps não acessam.\n\n"
        + "• Conversas vão direto para a IA que você escolheu (Anthropic/Claude, OpenAI/ChatGPT ou o provedor da sua chave), "
        + "usando a SUA conta. Nós, que fazemos a Gota, não recebemos nem guardamos suas conversas.\n\n"
        + "• Logins e chaves de API ficam só no aparelho, em arquivos protegidos, e nunca entram no backup.\n\n"
        + "• Apps instalados: a Gota lê só o nome dos apps do seu aparelho para saber o que pode abrir por você (ex.: Uber, iFood). A lista fica no aparelho e vai apenas para a IA que você conectou, junto com as suas mensagens.\n\n"
        + "• Teclado da Gota: só envia texto para a sua IA quando você toca em Pedir à Gota ou Melhorar texto, e nunca lê campos de senha.\n\n"
        + "• Agenda e contatos (opcional): a Gota usa a agenda e os contatos do próprio celular (inclusive a agenda do Google que já está nele), sem login extra. Ela só consulta quando você pede algo que precise (ex.: \"quando é minha reunião?\", \"manda pra Maria\"), e o que ela lê vai só para a sua IA. Ela só cria, muda ou apaga um compromisso depois que você toca no botão de confirmação.\n\n"
        + "• E-mail pelo app do celular (opcional, sem senha): com as Mãos da Gota lendo notificações, a Gota guarda no aparelho remetente, assunto e o começo dos e-mails que chegam como notificação nos seus apps de e-mail (até 500 e-mails, por 30 dias, fora do backup). O que ela lê vai só para a sua IA quando você pede. Respostas abrem no seu app de e-mail já preenchidas e quem toca em Enviar é você. Dá para desligar e apagar o histórico em E-mail.\n\n"
        + "• E-mail por senha de app (opcional): a senha de app (não a senha principal) fica só no aparelho, em arquivo protegido, e nunca vai no backup. A Gota lê quando você pede; enviar, mover ou apagar só acontece quando você toca no botão. Para cortar o acesso, remova a conta na Gota ou apague a senha de app no site do seu e-mail.\n\n"
        + "• Gota proativa (opcional): os avisos de compromisso e os códigos de verificação ficam no aparelho. Os códigos viram só um botão \"Copiar\" e nunca vão para a IA.\n\n"
        + "• Relógio e tela bloqueada: com o celular bloqueado a Gota não lê mensagens, agenda nem dados pessoais. A conversa no relógio passa pelas notificações do próprio celular.\n\n"
        + "• Fotos da câmera: são diminuídas, mandadas para a sua IA e apagadas da galeria.\n\n"
        + "• Mãos da Gota (opcional): só leem a tela e as notificações quando você pede uma tarefa (a exceção são as notificações dos apps de e-mail, se você usar o e-mail pelo app do celular), nunca leem senhas e pedem sua permissão antes de enviar, pagar, comprar, apagar ou mudar configurações.\n\n"
        + "• Print da tela: só acontece quando você toca em Print, e o próprio Android pede a sua confirmação a cada vez. A Gota não lê a tela por conta própria.\n\n"
        + "• Arquivos (Documentos, Downloads…): só são lidos quando você pede algo que precise deles.\n\n"
        + "• Atualizações: a Gota consulta o nosso repositório público para saber se há versão nova. Nenhum dado seu é enviado nessa consulta.\n\n"
        + "• Backup: só é feito quando você pede, e vai para onde você escolher. Com senha, ele fica cifrado.\n\n"
        + "• Relatório: só é enviado se você tocar em \"Enviar relatório\", e senhas, chaves e e-mails são apagados antes.\n\n"
        + "• Para apagar tudo, é só desinstalar a Gota: o Linux, as conversas e os logins vão embora junto.";
}

package app.gota;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.JSONObject;

/**
 * Conta Gota: sincroniza o pacote do Backup (gotas, atalhos, preferências, conversas e memória) entre aparelhos.
 * Duas senhas: a da CONTA (vai para o servidor, só para entrar) e a FRASE DE SEGURANÇA (fica só no aparelho e tranca
 * o pacote antes de sair; o servidor nunca a vê). Token e frase ficam nas SharedPreferences privadas "conta".
 *
 * Estado local: versao_base (última versão do servidor que este aparelho conhece) e hash_local (hash estável do
 * conteúdo enviado/recebido por último — {@link Backup#hashConteudo}). Usável pela tela e pelo agendamento automático.
 */
final class Sincronia {
    static final String URL_PADRAO = "https://getgota.com.br/conta";
    static final long INTERVALO_AUTO = 30 * 60_000L;   // a cada 30 min enquanto o app/serviço roda
    private static final long INTERVALO_ABRIR = 2 * 60_000L;   // ao abrir o app (sem repetir a cada volta de tela)
    private static final int TEMPO = 20_000, TEMPO_PACOTE = 120_000;

    static final int AUTO = 0, NUVEM = 1, APARELHO = 2;
    enum Fim { EM_DIA, ENVIADO, BAIXADO, CONFLITO, FRASE_ERRADA, SEM_FRASE, DESLOGADO }

    static final class Resultado {
        final Fim fim; final long versao;
        Resultado(Fim f, long v) { fim = f; versao = v; }
    }

    /** O servidor não reconhece mais a sessão (401): é preciso entrar de novo. */
    static final class SessaoExpirou extends Exception {
        SessaoExpirou() { super("Sua sessão expirou. Entre na sua conta de novo."); }
    }

    /** Erro vindo do servidor, com o código HTTP e a mensagem (em português) do campo "erro". */
    static final class ErroConta extends Exception {
        final int codigo;
        ErroConta(int cod, String msg) { super(msg); codigo = cod; }
    }

    private static final Object TRAVA = new Object();
    private static final ExecutorService fila = Executors.newSingleThreadExecutor();

    static SharedPreferences prefs(Context c) { return c.getSharedPreferences("conta", Context.MODE_PRIVATE); }

    /** Endereço do servidor: constante única, que dá para trocar pela preferência "conta_url" (testes). */
    static String url(Context c) {
        String u = prefs(c).getString("conta_url", null);
        if (u == null || u.trim().isEmpty()) u = Cerebro.prefs(c).getString("conta_url", null);
        if (u == null || u.trim().isEmpty()) u = URL_PADRAO;
        u = u.trim();
        while (u.endsWith("/")) u = u.substring(0, u.length() - 1);
        return u;
    }

    static boolean logado(Context c) { return !prefs(c).getString("token", "").isEmpty(); }
    static boolean temFrase(Context c) { return !prefs(c).getString("frase", "").isEmpty(); }
    static boolean automatico(Context c) { return prefs(c).getBoolean("auto", true); }

    /** Id estável deste aparelho (gerado uma vez; continua o mesmo depois de sair da conta). */
    static synchronized String aparelho(Context c) {
        String a = prefs(c).getString("aparelho", "");
        if (a.isEmpty()) {
            byte[] b = new byte[10];
            new java.security.SecureRandom().nextBytes(b);
            StringBuilder s = new StringBuilder("a");
            for (byte x : b) s.append(String.format(java.util.Locale.ROOT, "%02x", x));
            a = s.toString();
            prefs(c).edit().putString("aparelho", a).commit();
        }
        return a;
    }

    static String nomeAparelho(Context c) {
        // nome que a pessoa deu em Servidores › Configurações (senão o ligarRede de cada abertura desfaria a troca)
        String proprio = prefs(c).getString("nome_proprio", "").trim();
        if (!proprio.isEmpty()) return proprio;
        try {
            String n = android.provider.Settings.Global.getString(c.getContentResolver(), "device_name");
            if (n != null && !n.trim().isEmpty()) return n.trim();
        } catch (Exception ignored) {}
        return android.os.Build.MODEL;
    }

    // ---------- conta ----------

    /** Cria a conta ou entra. Guarda o token; a frase é guardada à parte (ver {@link #guardarFrase}). */
    static JSONObject entrar(Context c, boolean criar, String email, String senha) throws Exception {
        JSONObject d = new JSONObject().put("email", email).put("senha", senha)
                .put("aparelho", aparelho(c)).put("nome_aparelho", nomeAparelho(c));
        JSONObject r = json(http(c, "POST", criar ? "/v1/criar" : "/v1/entrar", d.toString().getBytes(StandardCharsets.UTF_8), null, TEMPO, false));
        guardarSessao(c, r, email, criar);
        return r;
    }

    private static void guardarSessao(Context c, JSONObject r, String email, boolean criar) throws Exception {
        String email0 = prefs(c).getString("email", "");
        SharedPreferences.Editor ed = prefs(c).edit()
                .putString("token", r.getString("token"))
                .putString("conta", r.optString("conta"))
                .putString("email", email.trim().toLowerCase(java.util.Locale.ROOT))
                .putBoolean("auto", true)
                .remove("conflito").remove("ultimo_erro").remove("rec_ok");
        if (!r.optString("aparelho").isEmpty()) ed.putString("aparelho", r.optString("aparelho"));
        if (criar || !email0.equalsIgnoreCase(email.trim())) {
            // outra conta (ou conta nova): este aparelho ainda não conhece nada dela
            ed.remove("versao_base").remove("hash_local").remove("frase");
        }
        ed.commit();
    }

    // ---------- esqueci a senha (sem e-mail: quem sabe a frase de segurança prova isso) ----------

    /** Verificador da frase: PBKDF2 (frase, e-mail) → sha256, em hex. O servidor guarda só um hash disso; a frase nunca sai. */
    static String verificador(String email, String frase) throws Exception {
        String em = email.trim().toLowerCase(java.util.Locale.ROOT);
        javax.crypto.SecretKeyFactory f = javax.crypto.SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256");
        byte[] k = f.generateSecret(new javax.crypto.spec.PBEKeySpec(frase.toCharArray(),
                ("gota-recuperar:" + em).getBytes(StandardCharsets.UTF_8), 200_000, 256)).getEncoded();
        byte[] h = java.security.MessageDigest.getInstance("SHA-256").digest(k);
        StringBuilder sb = new StringBuilder();
        for (byte b : h) sb.append(String.format("%02x", b));
        return sb.toString();
    }

    /** Liga a recuperação de senha desta conta (uma vez por aparelho/conta; chamar fora da thread principal). */
    static void garantirRecuperacao(Context c) {
        SharedPreferences p = prefs(c);
        String email = p.getString("email", ""), frase = p.getString("frase", "");
        if (!logado(c) || frase.isEmpty() || email.isEmpty() || p.getBoolean("rec_ok", false)) return;
        try {
            postar(c, "/v1/recuperacao", new JSONObject().put("verificador", verificador(email, frase)));
            p.edit().putBoolean("rec_ok", true).apply();
        } catch (Exception e) { Log.escrever(c, "recuperação da conta: " + e); }
    }

    /** Esqueci a senha: com e-mail + frase de segurança, cria uma senha nova e já entra (os outros aparelhos saem). */
    static void recuperar(Context c, String email, String frase, String nova) throws Exception {
        JSONObject d = new JSONObject().put("email", email.trim()).put("verificador", verificador(email, frase)).put("nova", nova)
                .put("aparelho", aparelho(c)).put("nome_aparelho", nomeAparelho(c));
        JSONObject r = json(http(c, "POST", "/v1/recuperar", d.toString().getBytes(StandardCharsets.UTF_8), null, TEMPO, false));
        guardarSessao(c, r, email, false);
    }

    static JSONObject eu(Context c) throws Exception { return json(http(c, "GET", "/v1/eu", null, null, TEMPO, true)); }

    static JSONObject postar(Context c, String rota, JSONObject corpo) throws Exception {
        return json(http(c, "POST", rota, corpo.toString().getBytes(StandardCharsets.UTF_8), null, TEMPO, true));
    }

    /** Sai da conta neste aparelho: esquece token, frase e o estado da sincronização (o id do aparelho fica). */
    static void sair(Context c, boolean avisarServidor) {
        if (avisarServidor) try { postar(c, "/v1/sair", new JSONObject()); } catch (Exception ignored) {}
        esquecer(c);
    }

    static void esquecer(Context c) {
        Context app = c.getApplicationContext();
        new Thread(() -> desligarRede(app)).start();   // a rede de gotas do cérebro também sai da conta
        prefs(c).edit().remove("token").remove("frase").remove("conta").remove("versao_base").remove("hash_local")
                .remove("conflito").remove("ultimo_erro").remove("ultima_sinc").remove("ultimo_auto").remove("rec_ok").commit();
    }

    /**
     * Confere a frase contra o pacote que está na nuvem (sem restaurar nada) e, se servir, guarda.
     * Sem pacote na nuvem ainda, qualquer frase serve (ela passa a trancar o primeiro envio).
     */
    static boolean guardarFrase(Context c, String frase) throws Exception {
        byte[] p = baixar(c, null);
        if (p != null) {
            try { Backup.conferirSenha(p, frase); }
            catch (Backup.SenhaErrada | Backup.PrecisaSenha e) { return false; }
        }
        prefs(c).edit().putString("frase", frase).remove("rec_ok").commit();
        Context app = c.getApplicationContext();
        new Thread(() -> {
            garantirRecuperacao(app);
            try { ligarRede(app); } catch (Exception e) { Log.escrever(app, "rede de gotas: " + e); }
        }).start();
        return true;
    }

    // ---------- rede de gotas (o cérebro fala com a Conta Gota; as mensagens vão trancadas com a frase) ----------

    private static long ultimaRede = 0;

    /** Passa ao cérebro os dados da conta para ele ligar a rede de gotas (chamar fora da thread principal). */
    static void ligarRede(Context c) throws Exception {
        if (!logado(c) || !temFrase(c) || !Linux.pronto(c)) return;
        String conta = prefs(c).getString("conta", "");
        if (conta.isEmpty()) {   // entrou numa versão antiga do app: pergunta à conta
            conta = eu(c).optString("conta");
            if (conta.isEmpty()) return;
            prefs(c).edit().putString("conta", conta).apply();
        }
        JSONObject d = new JSONObject().put("url", url(c)).put("token", prefs(c).getString("token", ""))
                .put("conta", conta).put("aparelho", aparelho(c)).put("nome_aparelho", nomeAparelho(c))
                .put("frase", prefs(c).getString("frase", ""));
        JSONObject r = Cerebro.chamar(c, "/rede/config", d, 30_000, null);
        if (!r.optString("erro").isEmpty()) throw new Exception(r.optString("erro"));
        ultimaRede = System.currentTimeMillis();
    }

    /** Ao abrir o app (já logado): garante que o cérebro está na rede (no máximo a cada 10 min). */
    static void redeAoAbrir(Context c) {
        Context app = c.getApplicationContext();
        if (!logado(app) || !temFrase(app) || System.currentTimeMillis() - ultimaRede < 10 * 60_000L) return;
        ultimaRede = System.currentTimeMillis();
        fila.submit(() -> { try { ligarRede(app); } catch (Exception e) { ultimaRede = 0; Log.escrever(app, "rede de gotas: " + e); } });
    }

    static void desligarRede(Context c) {
        ultimaRede = 0;
        try { if (Linux.pronto(c)) Cerebro.chamar(c, "/rede/sair", new JSONObject(), 20_000, null); }
        catch (Exception e) { Log.escrever(c, "rede de gotas (sair): " + e); }
    }

    // ---------- sincronização ----------

    /**
     * Uma rodada de sincronização (chamar fora da thread principal).
     * escolha: AUTO (só age sem conflito), NUVEM (em conflito, fica com a nuvem) ou APARELHO (em conflito, envia o deste).
     * fraseNova: se não for nula, tenta com ela e, dando certo, passa a guardá-la.
     */
    static Resultado sincronizar(Context c, int escolha, String fraseNova) throws Exception {
        synchronized (TRAVA) {
            if (!logado(c)) return new Resultado(Fim.DESLOGADO, 0);
            if (!Linux.pronto(c)) throw new Exception("A Gota ainda está terminando de se instalar.");
            // frase digitada de novo: só passa a valer se abrir o que está na nuvem
            if (fraseNova != null && !guardarFrase(c, fraseNova)) return new Resultado(Fim.FRASE_ERRADA, 0);
            String frase = prefs(c).getString("frase", "");
            if (frase.isEmpty()) return new Resultado(Fim.SEM_FRASE, 0);
            for (int tentativa = 0; tentativa < 4; tentativa++) {
                JSONObject pac = eu(c).optJSONObject("pacote");
                long srv = pac == null ? 0 : pac.optLong("versao");
                long base = prefs(c).getLong("versao_base", 0);
                String hashGuardado = prefs(c).getString("hash_local", "");
                boolean localMudou = hashGuardado.isEmpty() || !Backup.hashConteudo(c).equals(hashGuardado);
                boolean nuvemMudou = srv != base;

                boolean enviar, baixar = false;
                long baseEnvio = base;
                if (srv == 0) { enviar = true; baseEnvio = 0; }   // nada na nuvem ainda: este aparelho começa
                else if (!nuvemMudou && !localMudou) { concluir(c, -1); return new Resultado(Fim.EM_DIA, srv); }
                else if (!nuvemMudou) enviar = true;
                else if (!localMudou) { enviar = false; baixar = true; }
                else if (escolha == NUVEM) { enviar = false; baixar = true; }
                else if (escolha == APARELHO) { enviar = true; baseEnvio = srv; }
                else {
                    prefs(c).edit().putBoolean("conflito", true).apply();
                    return new Resultado(Fim.CONFLITO, srv);
                }

                if (baixar) {
                    String[] versao = new String[1];
                    byte[] dados = baixar(c, versao);
                    if (dados == null) continue;   // sumiu do servidor entre as chamadas: analisa de novo
                    long v = Long.parseLong(versao[0].trim());
                    try { Backup.restaurar(c, dados, frase); }
                    catch (Backup.SenhaErrada | Backup.PrecisaSenha e) { return new Resultado(Fim.FRASE_ERRADA, srv); }
                    concluir(c, v);
                    prefs(c).edit().putString("hash_local", Backup.hashConteudo(c)).apply();
                    recarregarGotas(c);
                    return new Resultado(Fim.BAIXADO, v);
                }

                if (baseEnvio > 0 && escolha == APARELHO) {
                    // antes de passar por cima da nuvem, confere se a frase é a mesma que trancou o pacote de lá
                    byte[] atual = baixar(c, null);
                    if (atual != null) {
                        try { Backup.conferirSenha(atual, frase); }
                        catch (Backup.SenhaErrada | Backup.PrecisaSenha e) { return new Resultado(Fim.FRASE_ERRADA, srv); }
                    }
                }
                String[] hash = new String[1];
                byte[] pacote = Backup.criar(c, frase, hash);
                Resp r = http(c, "PUT", "/v1/pacote", pacote, Long.toString(baseEnvio), TEMPO_PACOTE, true);
                if (r.cod == 409) { escolha = AUTO; continue; }   // outro aparelho enviou antes: refaz a análise
                long v = json(r).getLong("versao");
                concluir(c, v);
                prefs(c).edit().putString("hash_local", hash[0]).apply();
                return new Resultado(Fim.ENVIADO, v);
            }
            throw new Exception("Outros aparelhos estão sincronizando ao mesmo tempo. Tente de novo daqui a pouco.");
        }
    }

    private static void concluir(Context c, long versao) {
        SharedPreferences.Editor ed = prefs(c).edit().remove("conflito").remove("ultimo_erro")
                .putLong("ultima_sinc", System.currentTimeMillis());
        if (versao >= 0) ed.putLong("versao_base", versao);
        ed.commit();
    }

    /** Depois de trazer da nuvem, a gota na tela recarrega (conversas e gotas novas). */
    private static void recarregarGotas(Context c) {
        if (!FloatService.rodando) return;
        try { c.startService(new Intent(c, FloatService.class).setAction("RECARREGAR")); } catch (Exception ignored) {}
    }

    /**
     * Sincronização automática (fora da thread principal): só age sem conflito; conflito e erros ficam anotados
     * para a tela da conta mostrar. abrindo=true é "o app acabou de abrir" (intervalo curto); senão, a cada 30 min.
     */
    static void talvezAutomatico(Context c, boolean abrindo) {
        Context app = c.getApplicationContext();
        SharedPreferences p = prefs(app);
        if (!logado(app) || !temFrase(app) || !automatico(app)) return;
        long agora = System.currentTimeMillis(), ultimo = p.getLong("ultimo_auto", 0);
        if (agora - ultimo < (abrindo ? INTERVALO_ABRIR : INTERVALO_AUTO)) return;
        p.edit().putLong("ultimo_auto", agora).apply();
        fila.submit(() -> {
            try {
                Resultado r = sincronizar(app, AUTO, null);
                if (r.fim == Fim.FRASE_ERRADA)
                    p.edit().putString("ultimo_erro", "A frase de segurança deste aparelho não abre o que está na nuvem. Abra a Conta Gota e digite a frase de novo.").apply();
                else garantirRecuperacao(app);   // contas criadas antes da 0.5.0 ganham o "Esqueci a senha"
            } catch (SessaoExpirou e) {
                p.edit().remove("token").putString("ultimo_erro", e.getMessage()).apply();
            } catch (Exception e) {
                p.edit().putString("ultimo_erro", "Última sincronização automática falhou: " + e.getMessage()).apply();
            }
        });
    }

    // ---------- HTTP ----------

    static final class Resp {
        int cod; byte[] corpo; String versao;
    }

    /** Baixa o pacote da nuvem (null se ainda não há nada). versao[0] recebe o cabeçalho X-Versao. */
    private static byte[] baixar(Context c, String[] versao) throws Exception {
        Resp r = http(c, "GET", "/v1/pacote", null, null, TEMPO_PACOTE, true);
        if (r.cod == 404) return null;
        if (r.cod != 200) json(r);   // lança o erro do servidor
        if (r.versao == null) throw new Exception("Resposta estranha da Conta Gota (sem versão).");
        if (versao != null) versao[0] = r.versao;
        return r.corpo;
    }

    /** Faz a chamada. 401 numa rota com sessão vira SessaoExpirou (e o token é esquecido). */
    private static Resp http(Context c, String metodo, String rota, byte[] corpo, String versaoBase, int tempo, boolean comSessao) throws Exception {
        String token = prefs(c).getString("token", "");
        if (comSessao && token.isEmpty()) throw new SessaoExpirou();
        HttpURLConnection h = null;
        try {
            h = (HttpURLConnection) new URL(url(c) + rota).openConnection();
            h.setRequestMethod(metodo);
            h.setConnectTimeout(TEMPO);
            h.setReadTimeout(tempo);
            h.setUseCaches(false);
            h.setRequestProperty("Accept", "application/json");
            if (comSessao) h.setRequestProperty("Authorization", "Bearer " + token);
            if (versaoBase != null) h.setRequestProperty("X-Versao-Base", versaoBase);
            if (corpo != null) {
                h.setDoOutput(true);
                h.setRequestProperty("Content-Type", versaoBase != null ? "application/octet-stream" : "application/json; charset=utf-8");
                h.setFixedLengthStreamingMode(corpo.length);
                try (OutputStream o = h.getOutputStream()) { o.write(corpo); }
            }
            Resp r = new Resp();
            r.cod = h.getResponseCode();
            r.versao = h.getHeaderField("X-Versao");
            InputStream in = r.cod < 400 ? h.getInputStream() : h.getErrorStream();
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            if (in != null) try (InputStream i = in) {
                byte[] buf = new byte[16384];
                int n;
                while ((n = i.read(buf)) > 0) b.write(buf, 0, n);
            }
            r.corpo = b.toByteArray();
            if (r.cod == 401 && comSessao) {
                // nas rotas que conferem a senha (trocar senha, apagar conta), 401 é "senha incorreta"
                String erro = erroDe(r);
                boolean conferindoSenha = rota.equals("/v1/senha") || rota.equals("/v1/apagar-conta");
                if (!conferindoSenha || erro.contains("entre na sua conta")) {
                    prefs(c).edit().remove("token").apply();
                    throw new SessaoExpirou();
                }
            }
            return r;
        } catch (java.net.UnknownHostException | java.net.ConnectException | java.net.NoRouteToHostException e) {
            throw new Exception("Não consegui falar com a Conta Gota. Confira a internet e tente de novo.");
        } catch (java.net.SocketTimeoutException e) {
            throw new Exception("A Conta Gota demorou demais para responder. Tente de novo.");
        } catch (javax.net.ssl.SSLException e) {
            throw new Exception("Não consegui uma conexão segura com a Conta Gota. Confira a data e a hora do aparelho.");
        } finally {
            if (h != null) h.disconnect();
        }
    }

    private static String erroDe(Resp r) {
        try { return new JSONObject(new String(r.corpo, StandardCharsets.UTF_8)).optString("erro", ""); }
        catch (Exception e) { return ""; }
    }

    /** Corpo JSON de uma resposta 2xx; senão lança ErroConta com a mensagem do servidor. */
    private static JSONObject json(Resp r) throws Exception {
        if (r.cod >= 200 && r.cod < 300) {
            try { return new JSONObject(new String(r.corpo, StandardCharsets.UTF_8)); }
            catch (Exception e) { throw new Exception("Resposta estranha da Conta Gota (" + r.cod + ")."); }
        }
        String erro = erroDe(r);
        if (erro.isEmpty()) erro = r.cod >= 500 ? "A Conta Gota está com problemas agora. Tente de novo mais tarde." : "Erro " + r.cod + " na Conta Gota.";
        else erro = Character.toUpperCase(erro.charAt(0)) + erro.substring(1) + (erro.endsWith(".") ? "" : ".");
        throw new ErroConta(r.cod, erro);
    }
}

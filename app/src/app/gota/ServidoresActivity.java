package app.gota;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Servidores: onde as gotas moram (este celular, um computador, uma VPS). Lista os servidores da conta,
 * adiciona um novo (QR pela câmera do celular, código colado ou convite para instalar numa VPS),
 * reinicia, remove e configura. Também é aqui que se liga "Este celular é servidor" (ver ServidorService).
 * Abre sozinha pelo link gota://parear?c=… (o QR que o servidor novo mostra).
 */
public class ServidoresActivity extends Activity {
    private static final int FUNDO = 0xFF171719, CARTAO = 0xFF212124, TEXTO_2 = 0xFF8E8E95, VERDE = 0xFF86EFAC, VERMELHO = 0xFFFCA5A5,
            AMARELO = 0xFFFDE68A, ROXO = 0xFF818CF8;
    private static final String ANTIGO = "O cérebro desta Gota é de uma versão antiga e ainda não sabe fazer isso. Atualize o app e tente de novo.";

    private LinearLayout lista, corpo;
    private TextView aviso;
    private JSONObject servidores;   // última resposta de /servidores
    private JSONObject estado;       // última resposta de /servidor/estado (este celular)
    private boolean carregando = false, ocupado = false;
    private String codigoPendente;   // veio pelo QR, mas a pessoa ainda precisa entrar na Conta Gota
    private final ExecutorService rede = Executors.newSingleThreadExecutor();

    private int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }
    private AlertDialog.Builder dialogo() { return new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert); }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(FUNDO);
        lista = new LinearLayout(this);
        lista.setOrientation(LinearLayout.VERTICAL);
        lista.setPadding(dp(22), dp(28), dp(22), dp(40));
        FrameLayout centro = new FrameLayout(this);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(Math.min(dp(560), getResources().getDisplayMetrics().widthPixels), -2);
        lp.gravity = Gravity.CENTER_HORIZONTAL;
        centro.addView(lista, lp);
        sv.addView(centro);
        sv.setOnApplyWindowInsetsListener((v, ins) -> {
            android.graphics.Insets bs = ins.getInsets(android.view.WindowInsets.Type.systemBars() | android.view.WindowInsets.Type.ime());
            v.setPadding(bs.left, bs.top, bs.right, bs.bottom);
            return android.view.WindowInsets.CONSUMED;
        });
        setContentView(sv);
        montarTopo();
        montar();
        tratarLink(getIntent());
    }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        setIntent(i);
        tratarLink(i);
    }

    @Override
    protected void onResume() {
        super.onResume();
        montar();   // a bateria pode ter mudado nas configurações
        carregar();
        if (codigoPendente != null && contaPronta()) { String c = codigoPendente; codigoPendente = null; confirmarParear(c); }
    }

    @Override
    protected void onDestroy() { super.onDestroy(); rede.shutdown(); }

    // ---------- peças ----------

    private TextView texto(String s, float tam, boolean negrito, int cor) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(tam);
        t.setTextColor(cor);
        if (negrito) t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        t.setPadding(0, dp(3), 0, dp(3));
        return t;
    }

    private TextView titulo(String s) {
        TextView t = texto(s, 13, true, TEXTO_2);
        t.setAllCaps(true);
        t.setLetterSpacing(0.08f);
        t.setPadding(dp(4), dp(22), 0, dp(6));
        return t;
    }

    private GradientDrawable fundo(int cor, float raio) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(cor);
        g.setCornerRadius(dp(raio));
        return g;
    }

    private Button botao(String s, boolean principal, Runnable acao) {
        Button bt = new Button(this);
        bt.setText(s);
        bt.setAllCaps(false);
        bt.setTextSize(15);
        bt.setTextColor(Color.WHITE);
        GradientDrawable g;
        if (principal) {
            g = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{0xFF6366F1, 0xFF3B82F6});
            g.setCornerRadius(dp(24));
        } else g = fundo(0xFF29292D, 24);
        bt.setBackground(g);
        bt.setStateListAnimator(null);
        bt.setOnClickListener(v -> acao.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, dp(50));
        lp.topMargin = dp(10);
        bt.setLayoutParams(lp);
        return bt;
    }

    private TextView acao(String s, int cor, Runnable r) {
        TextView t = texto(s, 13, true, cor);
        t.setBackground(fundo(0xFF29292D, 14));
        t.setPadding(dp(12), dp(6), dp(12), dp(6));
        t.setOnClickListener(v -> r.run());
        return t;
    }

    private LinearLayout cartao() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setBackground(fundo(CARTAO, 14));
        l.setPadding(dp(14), dp(10), dp(14), dp(12));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(8);
        l.setLayoutParams(lp);
        return l;
    }

    private EditText campo(String dica, String valor) {
        EditText e = new EditText(this);
        e.setHint(dica);
        e.setText(valor);
        e.setTextColor(Color.WHITE);
        e.setHintTextColor(TEXTO_2);
        e.setSingleLine(true);
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        e.setBackground(fundo(0xFF29292D, 14));
        e.setPadding(dp(14), dp(10), dp(14), dp(10));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(8);
        e.setLayoutParams(lp);
        return e;
    }

    private LinearLayout caixaDialogo(View... vs) {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(dp(20), dp(8), dp(20), 0);
        for (View v : vs) l.addView(v);
        return l;
    }

    private void mostrarAviso(String s, boolean ruim) {
        runOnUiThread(() -> {
            aviso.setText(s);
            aviso.setTextColor(ruim ? VERMELHO : VERDE);
            aviso.setVisibility(s == null || s.isEmpty() ? View.GONE : View.VISIBLE);
        });
    }

    /** Erro do cérebro em texto para a pessoa (cérebro antigo responde "não encontrado" para rotas novas). */
    private static String amigavel(String erro) {
        if (erro == null || erro.isEmpty()) return "Algo deu errado. Tente de novo.";
        String e = erro.toLowerCase(java.util.Locale.ROOT);
        if (e.contains("não encontrado") || e.contains("nao encontrado") || e.contains("erro 404") || e.contains("operação desconhecida")) return ANTIGO;
        return erro;
    }

    private String msg(Exception e) { return amigavel(e.getMessage()); }

    private boolean contaPronta() { return Sincronia.logado(this) && Sincronia.temFrase(this); }

    private interface Trabalho { void rodar() throws Exception; }

    /** Roda fora da thread principal; erros viram aviso. */
    private void emSegundoPlano(String esperando, Trabalho t) {
        if (ocupado) return;
        ocupado = true;
        if (esperando != null) mostrarAviso(esperando, false);
        rede.submit(() -> {
            try { t.rodar(); }
            catch (Exception e) { mostrarAviso("⚠️ " + msg(e), true); }
            finally { ocupado = false; }
        });
    }

    /** Chama o cérebro; resposta com "erro" vira exceção (já com texto amigável). */
    private JSONObject cerebro(String rota, JSONObject corpo, int tempo) throws Exception {
        JSONObject r = Cerebro.chamar(this, rota, corpo, tempo, null);
        String erro = r.optString("erro");
        if (!erro.isEmpty()) throw new Exception(amigavel(erro));
        return r;
    }

    // ---------- tela ----------

    private void montarTopo() {
        LinearLayout topo = new LinearLayout(this);
        topo.setGravity(Gravity.CENTER_VERTICAL);
        topo.addView(new GotaView(this, true), new LinearLayout.LayoutParams(dp(56), dp(56)));
        LinearLayout t = new LinearLayout(this);
        t.setOrientation(LinearLayout.VERTICAL);
        t.setPadding(dp(12), 0, 0, 0);
        t.addView(texto("🖥️ Servidores", 24, true, Color.WHITE));
        t.addView(texto("Onde as suas gotas moram: este celular, um computador ou uma VPS.", 14, false, TEXTO_2));
        topo.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
        lista.addView(topo);

        aviso = texto("", 14, false, VERDE);
        aviso.setVisibility(View.GONE);
        aviso.setBackground(fundo(CARTAO, 12));
        aviso.setPadding(dp(14), dp(10), dp(14), dp(10));
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(-1, -2);
        alp.topMargin = dp(12);
        lista.addView(aviso, alp);

        corpo = new LinearLayout(this);
        corpo.setOrientation(LinearLayout.VERTICAL);
        lista.addView(corpo);
    }

    private void montar() {
        corpo.removeAllViews();
        if (!Linux.pronto(this)) {
            corpo.addView(texto("A Gota ainda está terminando de se instalar. Abra o app da Gota, espere terminar e volte aqui.", 15, false, Color.WHITE));
            corpo.addView(botao("Abrir a Gota", true, () -> { startActivity(new Intent(this, MainActivity.class)); finish(); }));
            return;
        }
        montarEsteCelular();
        montarLista();
    }

    /** Cartão "Este celular": é servidor? bateria liberada? quantos estão olhando agora? */
    private void montarEsteCelular() {
        corpo.addView(titulo("Este celular"));
        LinearLayout k = cartao();
        boolean ligado = ServidorService.ligado(this);
        String nome = estado != null ? estado.optString("nome") : "";
        k.addView(texto("📱 " + (nome.isEmpty() ? "Este celular" : nome), 16, true, Color.WHITE));
        if (ligado) {
            int olhando = estado != null ? estado.optInt("olhando") : 0;
            k.addView(texto("🟢 servidor ligado" + (olhando > 0 ? " · " + olhando + (olhando == 1 ? " aparelho olhando agora" : " aparelhos olhando agora") : ""), 13, true, VERDE));
        } else k.addView(texto("⚪ servidor desligado: as gotas daqui só atendem quando o app está aberto ou a gotinha está na tela.", 13, false, TEXTO_2));
        if (estado != null) {
            String erro = estado.optString("erro");
            if (!estado.optBoolean("na_conta")) k.addView(texto("Fora da Conta Gota: os outros aparelhos ainda não enxergam este celular.", 13, false, AMARELO));
            else if (!erro.isEmpty()) k.addView(texto("⚠️ " + erro, 13, false, AMARELO));
        }
        Switch s = new Switch(this);
        s.setText("Este celular é servidor (fica ligado e atende as conversas dos seus outros aparelhos)");
        s.setTextColor(Color.WHITE);
        s.setTextSize(14);
        s.setChecked(ligado);
        s.setPadding(0, dp(10), 0, dp(4));
        s.setOnCheckedChangeListener((v, on) -> ligarServidor(on));
        k.addView(s);
        corpo.addView(k);

        if (ligado && !Linux.livreDaBateria(this)) {
            LinearLayout b = cartao();
            b.addView(texto("🔋 Para o servidor não dormir", 15, true, AMARELO));
            b.addView(texto("Para o servidor não dormir, deixe a bateria da Gota como \"Sem restrição\". "
                    + "Sem isso, o Android pausa a Gota com a tela apagada e os outros aparelhos não conseguem falar com ela.", 13, false, TEXTO_2));
            b.addView(botao("Liberar a bateria", true, () -> Linux.pedirLiberacaoBateria(this)));
            corpo.addView(b);
        }
    }

    private void ligarServidor(boolean on) {
        ServidorService.definir(this, on);
        rede.submit(() -> {
            try {
                cerebro("/servidor/config", new JSONObject().put("aceita", on), 20_000);
                mostrarAviso(on ? "✓ Este celular agora é servidor." : "Servidor desligado. As gotas daqui não atendem mais os outros aparelhos.", false);
            } catch (Exception e) {
                // cérebro antigo: o serviço continua mantendo a Gota acordada, só não dá para mudar o "aceita"
                mostrarAviso(on ? "✓ Servidor ligado. (" + msg(e) + ")" : "⚠️ " + msg(e), !on);
            }
            carregarAgora();
        });
        montar();
    }

    private static String emojiPlataforma(JSONObject s) {
        JSONObject info = s.optJSONObject("servidor");
        String p = info != null ? info.optString("plataforma") : "";
        if (p.equals("vps")) return "☁️";
        if (p.equals("linux") || p.equals("windows") || p.equals("mac") || p.equals("pc")) return "💻";
        return "📱";   // android, ou aparelho antigo (antes dos servidores só havia celulares)
    }

    private static String nomePlataforma(JSONObject s) {
        JSONObject info = s.optJSONObject("servidor");
        String p = info != null ? info.optString("plataforma") : "";
        switch (p) {
            case "vps": return "VPS";
            case "linux": return "computador";
            case "windows": return "computador (Windows)";
            case "mac": return "Mac";
            case "android": return "celular";
            default: return "";
        }
    }

    private static String haQuanto(double visto) {
        if (visto <= 0) return "nunca visto";
        long s = Math.max(0, System.currentTimeMillis() / 1000 - (long) visto);
        if (s < 3600) return "visto há " + Math.max(1, s / 60) + " min";
        if (s < 86400) return "visto há " + (s / 3600) + " h";
        return "visto há " + (s / 86400) + " dias";
    }

    private void montarLista() {
        corpo.addView(titulo("Servidores da conta"));
        if (servidores == null) { corpo.addView(texto(carregando ? "Carregando…" : "Não consegui carregar agora.", 14, false, TEXTO_2)); }
        else {
            String erro = servidores.optString("erro");
            if (!erro.isEmpty()) corpo.addView(texto("⚠️ " + amigavel(erro), 13, false, AMARELO));
            JSONArray l = servidores.optJSONArray("servidores");
            for (int i = 0; l != null && i < l.length(); i++) {
                JSONObject s = l.optJSONObject(i);
                if (s != null) corpo.addView(linhaServidor(s));
            }
            if (!servidores.optBoolean("conta") || !contaPronta()) {
                LinearLayout k = cartao();
                k.addView(texto("☁️ Entre na Conta Gota para juntar servidores", 15, true, Color.WHITE));
                k.addView(texto("Com a conta, as gotas do seu computador, da sua VPS e dos seus outros celulares aparecem aqui, e as daqui aparecem lá.", 13, false, TEXTO_2));
                k.addView(botao("Abrir a Conta Gota", false, () -> startActivity(new Intent(this, ContaActivity.class))));
                corpo.addView(k);
            }
        }
        corpo.addView(botao("+  Adicionar servidor", true, this::adicionar));
        TextView at = acao("↻ Atualizar", ROXO, this::carregar);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.topMargin = dp(12);
        corpo.addView(at, lp);
    }

    private View linhaServidor(JSONObject s) {
        String id = s.optString("id"), nome = s.optString("nome", "Servidor");
        boolean este = s.optBoolean("este") || id.equals("local");
        boolean online = este || s.optBoolean("online");
        LinearLayout k = cartao();
        k.addView(texto(emojiPlataforma(s) + " " + nome + (este ? " (este celular · Local)" : ""), 16, true, Color.WHITE));
        JSONArray gs = s.optJSONArray("gotas");
        int n = gs == null ? 0 : gs.length();
        String plat = nomePlataforma(s);
        String linha = (online ? "🟢 online" : "⚪ " + haQuanto(s.optDouble("visto", 0)))
                + (plat.isEmpty() ? "" : " · " + plat)
                + " · " + (n == 1 ? "1 gota" : n + " gotas");
        k.addView(texto(linha, 12, false, online ? VERDE : TEXTO_2));
        if (s.optBoolean("trancado")) k.addView(texto("🔒 Trancado com outra frase de segurança.", 12, false, AMARELO));
        else if (!este && s.optInt("v", 1) < 2) k.addView(texto("Versão antiga: só recebe pedidos. Atualize a Gota lá para o chat completo.", 12, false, TEXTO_2));
        JSONObject info = s.optJSONObject("servidor");
        if (!este && info != null && info.has("aceita") && !info.optBoolean("aceita"))
            k.addView(texto("Não está aceitando conversas de outros aparelhos.", 12, false, AMARELO));

        LinearLayout acoes = new LinearLayout(this);
        acoes.setPadding(0, dp(8), 0, 0);
        LinearLayout.LayoutParams la = new LinearLayout.LayoutParams(-2, -2);
        la.rightMargin = dp(8);
        acoes.addView(acao("⚙️ Configurar", ROXO, () -> configurar(s, este)), la);
        if (este || online) acoes.addView(acao("↻ Reiniciar", ROXO, () -> reiniciar(id, nome, este)), new LinearLayout.LayoutParams(la));
        if (!este) acoes.addView(acao("Remover", VERMELHO, () -> remover(id, nome)), new LinearLayout.LayoutParams(la));
        k.addView(acoes);
        return k;
    }

    // ---------- carregar ----------

    private void carregar() {
        if (carregando || !Linux.pronto(this)) return;
        carregando = true;
        if (servidores == null) montar();
        new Thread(this::carregarAgora).start();
    }

    /** Busca a lista e o estado deste celular (fora da thread principal) e redesenha. */
    private void carregarAgora() {
        carregando = true;
        JSONObject l, e = null;
        try {
            l = Cerebro.chamar(this, "/servidores", new JSONObject(), 30_000, null);
            if (l.optJSONArray("servidores") == null && !l.optString("erro").isEmpty()) l.put("erro", amigavel(l.optString("erro")));
        } catch (Exception ex) {
            l = new JSONObject();
            try { l.put("erro", msg(ex)).put("conta", contaPronta()); } catch (Exception ignored) {}
        }
        try { e = Cerebro.chamar(this, "/servidor/estado", new JSONObject(), 15_000, null); }
        catch (Exception ignored) {}
        if (e != null && e.has("erro") && !e.has("nome")) e = null;   // cérebro antigo
        JSONObject fl = l, fe = e;
        runOnUiThread(() -> { carregando = false; servidores = fl; estado = fe; montar(); });
    }

    // ---------- ações ----------

    private void reiniciar(String id, String nome, boolean este) {
        dialogo().setTitle("Reiniciar " + nome + "?")
                .setMessage(este ? "A Gota deste celular reinicia (leva alguns segundos). Conversas em andamento são interrompidas."
                        : "O servidor reinicia e volta sozinho em alguns segundos. Conversas em andamento lá são interrompidas.")
                .setPositiveButton("Reiniciar", (d, w) -> emSegundoPlano("Reiniciando…", () -> {
                    cerebro("/servidores/reiniciar", new JSONObject().put("servidor", id), 30_000);
                    Thread.sleep(este ? 4000 : 2000);
                    mostrarAviso("✓ " + nome + " reiniciado.", false);
                    carregarAgora();
                }))
                .setNegativeButton("Cancelar", null).show();
    }

    private void remover(String id, String nome) {
        dialogo().setTitle("Remover " + nome + "?")
                .setMessage("Esse servidor sai da sua conta: as gotas dele somem daqui e ele para de receber conversas. "
                        + "O que já está nele continua lá. Para trazê-lo de volta, pareie de novo.")
                .setPositiveButton("Remover", (d, w) -> emSegundoPlano("Removendo…", () -> {
                    cerebro("/servidores/remover", new JSONObject().put("servidor", id), 30_000);
                    mostrarAviso("✓ " + nome + " removido da conta.", false);
                    carregarAgora();
                }))
                .setNegativeButton("Cancelar", null).show();
    }

    /** Configurações do servidor: nome e se ele atende os outros aparelhos. */
    private void configurar(JSONObject s, boolean este) {
        String id = s.optString("id"), nomeAtual = s.optString("nome");
        JSONObject info = s.optJSONObject("servidor");
        EditText nome = campo("nome do servidor", nomeAtual);
        TextView dica = texto("O nome aparece nos seus outros aparelhos.", 12, false, TEXTO_2);
        Switch aceita = new Switch(this);
        aceita.setTextColor(Color.WHITE);
        aceita.setTextSize(14);
        aceita.setPadding(0, dp(12), 0, dp(4));
        if (este) {
            aceita.setText("Este celular é servidor (fica ligado e atende os outros aparelhos)");
            aceita.setChecked(ServidorService.ligado(this));
        } else {
            aceita.setText("Aceitar conversas dos outros aparelhos");
            aceita.setChecked(info == null || info.optBoolean("aceita", true));
        }
        String versao = info != null ? info.optString("versao") : "";
        TextView v = texto(versao.isEmpty() ? "" : "Versão do cérebro: " + versao, 12, false, TEXTO_2);
        dialogo().setTitle("⚙️ " + (nomeAtual.isEmpty() ? "Servidor" : nomeAtual))
                .setView(caixaDialogo(nome, dica, aceita, v))
                .setPositiveButton("Salvar", (d, w) -> {
                    String novo = nome.getText().toString().trim();
                    boolean on = aceita.isChecked();
                    if (este && on != ServidorService.ligado(this)) ServidorService.definir(this, on);
                    emSegundoPlano("Salvando…", () -> {
                        JSONObject c = new JSONObject().put("aceita", on);
                        if (!novo.isEmpty() && !novo.equals(nomeAtual)) c.put("nome", novo);
                        if (este) {
                            if (c.has("nome")) Sincronia.prefs(this).edit().putString("nome_proprio", novo).apply();
                            cerebro("/servidor/config", c, 20_000);
                        } else cerebro("/servidores/config", c.put("servidor", id), 40_000);
                        mostrarAviso("✓ Configurações salvas.", false);
                        carregarAgora();
                    });
                    montar();
                })
                .setNegativeButton("Cancelar", null).show();
    }

    // ---------- adicionar servidor ----------

    private void adicionar() {
        if (!contaPronta()) {
            dialogo().setTitle("Entre na Conta Gota primeiro")
                    .setMessage("Os servidores ficam juntos na sua Conta Gota. Entre (ou crie a conta) e volte aqui.")
                    .setPositiveButton("Abrir a Conta Gota", (d, w) -> startActivity(new Intent(this, ContaActivity.class)))
                    .setNegativeButton("Cancelar", null).show();
            return;
        }
        String[] opcoes = {"📷 Ler o QR do servidor com a câmera", "⌨️ Colar o código do servidor", "☁️ Instalar numa VPS ou computador (convite)"};
        dialogo().setTitle("+ Adicionar servidor")
                .setItems(opcoes, (d, w) -> {
                    if (w == 0) lerQr();
                    else if (w == 1) colarCodigo();
                    else convite();
                })
                .setNegativeButton("Cancelar", null).show();
    }

    /** Sem biblioteca de câmera: a câmera do próprio celular lê o QR e abre o link gota://parear, que cai aqui. */
    private void lerQr() {
        dialogo().setTitle("📷 Ler o QR")
                .setMessage("1. No servidor novo, mostre o QR: na janela da Gota do computador, em Servidores › Mostrar QR, "
                        + "ou no terminal com \"gota servidor parear\".\n\n"
                        + "2. Aponte a câmera do celular para o QR e toque no link que aparecer. A Gota abre e pede a sua confirmação.\n\n"
                        + "Se a câmera não oferecer o link, use \"Colar o código\": ele aparece embaixo do QR.")
                .setPositiveButton("Abrir a câmera", (d, w) -> {
                    try { startActivity(new Intent(android.provider.MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)); }
                    catch (Exception e) { Toast.makeText(this, "Não achei o app da câmera. Abra a câmera pelo celular.", Toast.LENGTH_LONG).show(); }
                })
                .setNeutralButton("Colar o código", (d, w) -> colarCodigo())
                .setNegativeButton("Cancelar", null).show();
    }

    private void colarCodigo() {
        EditText e = campo("ABCD-EFGH-….WXYZ", "");
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        // já tem um código ou link copiado? sugere
        try {
            ClipboardManager cb = getSystemService(ClipboardManager.class);
            ClipData cd = cb.getPrimaryClip();
            if (cd != null && cd.getItemCount() > 0) {
                CharSequence t = cd.getItemAt(0).getText();
                if (t != null && pareceCodigo(t.toString())) e.setText(t.toString().trim());
            }
        } catch (Exception ignored) {}
        dialogo().setTitle("⌨️ Código do servidor")
                .setMessage("O código aparece embaixo do QR no servidor novo (vale 2 minutos).")
                .setView(caixaDialogo(e))
                .setPositiveButton("Adicionar", (d, w) -> {
                    String c = e.getText().toString().trim();
                    if (c.isEmpty()) return;
                    parear(c);
                })
                .setNegativeButton("Cancelar", null).show();
    }

    private static boolean pareceCodigo(String t) {
        t = t.trim();
        if (t.contains("parear?c=")) return true;
        String s = t.toUpperCase(java.util.Locale.ROOT).replaceAll("[^A-Z2-7.]", "");
        return s.length() >= 32 && s.length() <= 33 && t.length() < 60;
    }

    private void parear(String codigo) {
        emSegundoPlano("Adicionando o servidor…", () -> {
            JSONObject r = cerebro("/servidores/parear", new JSONObject().put("codigo", codigo)
                    .put("email", Sincronia.prefs(this).getString("email", "")), 60_000);
            mostrarAviso("✓ " + r.optString("aviso", "Pronto! O servidor entra na sua conta em alguns segundos."), false);
            Thread.sleep(4000);
            carregarAgora();
        });
    }

    /** Convite: o comando de instalação para uma VPS/PC que ainda não tem a Gota (vale 15 minutos). */
    private void convite() {
        EditText nome = campo("nome (ex.: Minha VPS)", "Minha VPS");
        nome.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        dialogo().setTitle("☁️ Instalar numa VPS ou computador")
                .setMessage("Gera um comando para rodar no terminal do servidor (Linux). Ele instala a Gota lá e já entra na sua conta.")
                .setView(caixaDialogo(nome))
                .setPositiveButton("Gerar comando", (d, w) -> {
                    String n = nome.getText().toString().trim();
                    emSegundoPlano("Gerando o convite…", () -> {
                        JSONObject r = cerebro("/servidores/convite", new JSONObject().put("nome", n.isEmpty() ? "Servidor" : n)
                                .put("email", Sincronia.prefs(this).getString("email", "")), 30_000);
                        mostrarAviso("", false);
                        runOnUiThread(() -> mostrarComando(r));
                    });
                })
                .setNegativeButton("Cancelar", null).show();
    }

    private void mostrarComando(JSONObject r) {
        String cmd = r.optString("comando"), local = r.optString("comando_local");
        TextView t = texto(cmd, 13, false, Color.WHITE);
        t.setTypeface(Typeface.MONOSPACE);
        t.setTextIsSelectable(true);
        t.setBackground(fundo(0xFF29292D, 10));
        t.setPadding(dp(12), dp(10), dp(12), dp(10));
        TextView dica = texto("Vale 15 minutos e serve uma vez só. Pode rodar como root (a Gota cria um usuário isolado para ela) ou como um usuário comum."
                + (local.isEmpty() ? "" : "\n\nJá tem a Gota instalada lá? Rode só:\n" + local), 12, false, TEXTO_2);
        dialogo().setTitle("Comando de instalação")
                .setView(caixaDialogo(t, dica))
                .setPositiveButton("Copiar", (d, w) -> {
                    getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("Gota", cmd));
                    Toast.makeText(this, "Comando copiado. Cole no terminal do servidor.", Toast.LENGTH_LONG).show();
                })
                .setNeutralButton("Compartilhar", (d, w) -> {
                    try {
                        startActivity(Intent.createChooser(new Intent(Intent.ACTION_SEND).setType("text/plain")
                                .putExtra(Intent.EXTRA_TEXT, cmd), "Enviar o comando"));
                    } catch (Exception ignored) {}
                })
                .setNegativeButton("Fechar", null).show();
    }

    // ---------- link do QR (gota://parear?c=…) ----------

    private void tratarLink(Intent i) {
        if (i == null || !Intent.ACTION_VIEW.equals(i.getAction()) || i.getData() == null) return;
        Uri u = i.getData();
        String c = null;
        try { c = u.getQueryParameter("c"); } catch (Exception ignored) {}
        i.setData(null);   // não repetir a pergunta ao girar a tela / voltar
        i.setAction(null);
        if (c == null || c.trim().isEmpty()) {
            mostrarAviso("⚠️ Esse link não tem um código de servidor. Gere outro QR no servidor.", true);
            return;
        }
        if (!Linux.pronto(this)) return;   // a tela já explica que a Gota está se instalando
        if (!contaPronta()) {
            codigoPendente = c.trim();
            dialogo().setTitle("Entre na Conta Gota primeiro")
                    .setMessage("Para adicionar esse servidor, este celular precisa estar na sua Conta Gota. Entre e volte: "
                            + "a Gota pergunta de novo (se passar de 2 minutos, gere outro QR no servidor).")
                    .setPositiveButton("Abrir a Conta Gota", (d, w) -> startActivity(new Intent(this, ContaActivity.class)))
                    .setNegativeButton("Cancelar", (d, w) -> codigoPendente = null).show();
            return;
        }
        confirmarParear(c.trim());
    }

    private void confirmarParear(String codigo) {
        String conta = Sincronia.prefs(this).getString("email", "");
        dialogo().setTitle("Adicionar servidor?")
                .setMessage("Adicionar o servidor que mostrou este QR à sua Conta Gota" + (conta.isEmpty() ? "" : " (" + conta + ")") + "?\n\n"
                        + "As gotas dele passam a aparecer nos seus aparelhos e ele recebe a sua frase de segurança para conversar com eles. "
                        + "Só confirme se o servidor é seu.")
                .setPositiveButton("Adicionar", (d, w) -> parear(codigo))
                .setNegativeButton("Cancelar", null).show();
    }
}

package app.gota;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.util.Base64;
import android.view.Gravity;
import android.view.View;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Habilidades: pastas com um SKILL.md (instruções) e, às vezes, scripts, que ensinam as gotas a fazer tarefas.
 * Instala de um link (GitHub, .zip, SKILL.md), de um arquivo .zip/.md do celular ou do texto colado; mostra o que tem
 * dentro antes; liga em cada gota; procura atualização, volta à versão anterior e remove. "Criar de uma conversa" pede
 * para a gota escrever uma habilidade com o que foi feito no chat. Tudo mora no cérebro do servidor escolhido.
 */
public class HabilidadesActivity extends Activity {
    private static final int ABRIR_ARQ = 42;

    private LinearLayout raiz, seletor, corpo;
    private TextView aviso;
    private String serv = "local";
    private JSONArray instaladas = new JSONArray(), catalogo = new JSONArray(), gotas = new JSONArray(), servidores = new JSONArray();
    private final Handler h = new Handler(Looper.getMainLooper());
    private int geracao = 0;
    private AlertDialog dialogoInstalar;

    private int dp(float v) { return Ui.dp(this, v); }
    private AlertDialog.Builder dialogo() { return Ui.dialogo(this); }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (getIntent().getStringExtra("servidor") != null) serv = getIntent().getStringExtra("servidor");
        raiz = new LinearLayout(this);
        raiz.setOrientation(LinearLayout.VERTICAL);
        raiz.setPadding(dp(16), dp(10), dp(16), dp(40));
        setContentView(Ui.tela(this, raiz, 680));
        // mesmo cabeçalho e mesmas abas da tela Mais: Habilidades parece (e funciona como) mais uma aba
        LinearLayout topo = Ui.topo(this, "Mais", true);
        topo.addView(Ui.botaoIcone(this, Icone.RAIO, "Criar de uma conversa", this::criarDaConversa));
        topo.addView(Ui.botaoIcone(this, Icone.MAIS, "Instalar habilidade", this::instalar));
        raiz.addView(topo);
        raiz.addView(Ui.abasComFio(this, MaisActivity.ABAS, "habilidades", id -> {
            if (id.equals("habilidades")) return;
            startActivity(new Intent(this, MaisActivity.class).putExtra("aba", id).putExtra("servidor", serv)
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP));
            finish();
            overridePendingTransition(0, 0);
        }), Ui.margem(-1, dp(6)));
        seletor = new LinearLayout(this);
        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        hs.addView(seletor);
        raiz.addView(hs, Ui.margem(-1, dp(4)));
        aviso = Ui.aviso(this);
        raiz.addView(aviso, Ui.margem(-1, dp(8)));
        corpo = new LinearLayout(this);
        corpo.setOrientation(LinearLayout.VERTICAL);
        raiz.addView(corpo);
        if (!Linux.pronto(this)) {
            corpo.addView(Ui.texto(this, "A Gota ainda está terminando de se instalar. Volte aqui quando ela terminar.", 15, false, Ui.TEXTO));
            return;
        }
        carregarServidores();
        carregar();
    }

    @Override
    protected void onDestroy() { super.onDestroy(); h.removeCallbacksAndMessages(null); }

    // ---------- cérebro ----------

    private JSONObject op(String nome, JSONObject args, int tempo) throws Exception {
        JSONObject r = Cerebro.chamar(this, "/servidores/op", new JSONObject().put("servidor", serv).put("op", nome).put("args", args), tempo, null);
        String e = r.optString("erro");
        if (!e.isEmpty()) throw new Exception(e.contains("operação desconhecida")
                ? "O cérebro desse servidor ainda não instala habilidades. Atualize a Gota lá." : e);
        return r;
    }

    private JSONObject op(JSONObject args, int tempo) throws Exception { return op("habilidade", args, tempo); }

    private interface Feito { void usar(JSONObject r) throws Exception; }

    private void fazer(JSONObject args, int tempo, Feito ok) {
        new Thread(() -> {
            try {
                JSONObject r = op(args, tempo);
                runOnUiThread(() -> { try { ok.usar(r); } catch (Exception e) { mostrar(e.getMessage(), true); } });
            } catch (Exception e) {
                mostrar(e.getMessage(), true);
            }
        }).start();
    }

    private static JSONObject a(Object... kv) {
        JSONObject o = new JSONObject();
        try { for (int i = 0; i + 1 < kv.length; i += 2) o.put((String) kv[i], kv[i + 1]); } catch (Exception ignored) {}
        return o;
    }

    private void mostrar(String s, boolean ruim) {
        runOnUiThread(() -> {
            aviso.setText(s == null ? "" : s);
            aviso.setTextColor(ruim ? Ui.VERMELHO : Ui.VERDE_T);
            aviso.setVisibility(s == null || s.isEmpty() ? View.GONE : View.VISIBLE);
        });
    }

    private void carregarServidores() {
        new Thread(() -> {
            JSONArray out = new JSONArray();
            try {
                JSONArray l = Cerebro.chamar(this, "/servidores", new JSONObject(), 30_000, null).optJSONArray("servidores");
                for (int i = 0; l != null && i < l.length(); i++) {
                    JSONObject s = l.optJSONObject(i);
                    if (s != null && s.optInt("v", 1) >= 2 && !s.optBoolean("trancado") && (s.optString("id").equals("local") || s.optBoolean("online"))) out.put(s);
                }
            } catch (Exception ignored) {}
            runOnUiThread(() -> { servidores = out; desenharSeletor(); });
        }).start();
    }

    private void desenharSeletor() {
        seletor.removeAllViews();
        if (servidores.length() < 2) return;
        for (int i = 0; i < servidores.length(); i++) {
            JSONObject s = servidores.optJSONObject(i);
            String id = s.optString("id");
            seletor.addView(pilula(id.equals("local") ? "Este celular" : s.optString("nome", "Servidor"), id.equals(serv), () -> {
                serv = id; desenharSeletor(); carregar();
            }), margemDir());
        }
    }

    private void carregar() {
        int g = ++geracao;
        if (corpo.getChildCount() == 0) corpo.addView(Ui.texto(this, "Carregando…", 14, false, Ui.TEXTO_2));
        new Thread(() -> {
            try {
                JSONObject r = op(a("acao", "listar"), 45_000);
                JSONObject loja = op("loja", new JSONObject(), 45_000);
                runOnUiThread(() -> {
                    if (g != geracao) return;
                    instaladas = r.optJSONArray("instaladas") == null ? new JSONArray() : r.optJSONArray("instaladas");
                    gotas = r.optJSONArray("gotas") == null ? new JSONArray() : r.optJSONArray("gotas");
                    catalogo = loja.optJSONArray("habilidades") == null ? new JSONArray() : loja.optJSONArray("habilidades");
                    mostrar("", false);
                    desenhar();
                });
            } catch (Exception ex) {
                runOnUiThread(() -> { if (g == geracao) { corpo.removeAllViews(); mostrar(ex.getMessage(), true); } });
            }
        }).start();
    }

    // ---------- tela ----------

    private TextView pilula(String s, boolean ativo, Runnable r) {
        TextView t = Ui.texto(this, s, 13, ativo, ativo ? Ui.TEXTO : Ui.TEXTO_2);
        t.setSingleLine(true);
        GradientDrawable g = Ui.fundo(this, ativo ? Ui.ELEVADO : 0x00000000, 8);
        g.setStroke(Math.max(1, dp(1)), ativo ? 0x33FFFFFF : Ui.BORDA);
        t.setBackground(g);
        t.setPadding(dp(11), dp(6), dp(11), dp(6));
        t.setOnClickListener(v -> r.run());
        return t;
    }

    private LinearLayout.LayoutParams margemDir() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.rightMargin = dp(6);
        return lp;
    }

    private String nomeGota(String id) {
        for (int i = 0; i < gotas.length(); i++) if (gotas.optJSONObject(i).optString("id").equals(id)) return gotas.optJSONObject(i).optString("nome");
        return null;
    }

    private String nomesGotas(JSONArray ids) {
        List<String> l = new ArrayList<>();
        for (int i = 0; ids != null && i < ids.length(); i++) { String n = nomeGota(ids.optString(i)); if (n != null) l.add(n); }
        return l.isEmpty() ? "Desligada · toque para ligar numa gota" : "Ligada em " + String.join(", ", l);
    }

    private static String plural(int n, String um, String varios) { return n + " " + (n == 1 ? um : varios); }

    private static String origem(JSONObject o) {
        switch (o.optString("tipo")) {
            case "git": return "Git";
            case "url": return "Link";
            case "zip": return "Arquivo .zip";
            case "texto": return "Texto";
            case "pasta": return "Pasta";
            case "gota": return "Gota";
            default: return o.optString("tipo");
        }
    }

    private View letra(String s, String id) {
        // sempre a inicial do nome (os emojis do catálogo misturavam desenhos com letras)
        s = Ui.semEmoji(s).trim();
        String l = s.isEmpty() ? "?" : new String(Character.toChars(s.codePointAt(0))).toUpperCase();
        TextView t = Ui.texto(this, l, 15, true, 0xFFFFFFFF);
        t.setGravity(Gravity.CENTER);
        int x = 0;
        for (char ch : id.toCharArray()) x = (x * 31 + ch) % 360;
        t.setBackground(Ui.fundo(this, android.graphics.Color.HSVToColor(new float[]{x, 0.6f, 0.62f}), 9));
        t.setLayoutParams(new LinearLayout.LayoutParams(dp(34), dp(34)));
        return t;
    }

    private void desenhar() {
        corpo.removeAllViews();
        List<JSONObject> fora = new ArrayList<>();
        for (int i = 0; i < instaladas.length(); i++) if (!instaladas.optJSONObject(i).optBoolean("embutida")) fora.add(instaladas.optJSONObject(i));
        corpo.addView(Ui.grupo(this, "Instaladas · " + fora.size()));
        LinearLayout lista = Ui.bloco(this);
        corpo.addView(lista, Ui.margem(-1, dp(6)));
        for (JSONObject x : fora) {
            String icone = x.optString("icone");
            int ns = x.optJSONArray("scripts") == null ? 0 : x.optJSONArray("scripts").length();
            String desc = x.optString("descricao");
            if (desc.length() > 110) desc = desc.substring(0, 107) + "…";
            String meta = origem(x.optJSONObject("origem") == null ? new JSONObject() : x.optJSONObject("origem"))
                    + (x.optString("versao").isEmpty() ? "" : " · v" + x.optString("versao"))
                    + " · revisão " + x.optInt("revisao", 1) + (ns > 0 ? " · " + (ns == 1 ? "1 script" : ns + " scripts") : "")
                    + "\n" + nomesGotas(x.optJSONArray("gotas"));
            Ui.por(lista, Ui.linha(this, letra(x.optString("titulo"), x.optString("id")), x.optString("titulo"),
                    desc + "\n" + meta, Ui.icone(this, Icone.SETA, Ui.TEXTO_3, 16), () -> detalhe(x)));
        }
        if (fora.isEmpty()) {
            LinearLayout v = new LinearLayout(this);
            v.setOrientation(LinearLayout.VERTICAL);
            v.setPadding(dp(14), dp(16), dp(14), dp(16));
            v.addView(Ui.texto(this, "Nenhuma habilidade instalada ainda. Uma habilidade ensina as gotas a fazer uma tarefa nova, "
                    + "como ler PDFs, montar planilhas ou apresentações.", 14, false, Ui.TEXTO_2));
            v.addView(Ui.botaoLinha(this, "Instalar uma habilidade", true, this::instalar), Ui.margem(-1, dp(12)));
            v.addView(Ui.botaoLinha(this, "Criar a partir de uma conversa", false, this::criarDaConversa), Ui.margem(-1, dp(8)));
            lista.addView(v);
        }
        corpo.addView(Ui.grupo(this, "Jeitos de responder"), Ui.margem(-1, dp(18)));
        TextView sub = Ui.texto(this, "Vêm com a Gota e valem em toda resposta da gota onde estiverem ligados. Toque num deles para escolher as gotas.", 12.5f, false, Ui.TEXTO_2);
        corpo.addView(sub, Ui.margem(-1, dp(2)));
        LinearLayout cat = Ui.bloco(this);
        corpo.addView(cat, Ui.margem(-1, dp(6)));
        for (int i = 0; i < catalogo.length(); i++) {
            JSONObject c = catalogo.optJSONObject(i);
            JSONArray em = c.optJSONArray("em");
            boolean ligado = false;
            for (int k = 0; em != null && k < em.length(); k++) if (nomeGota(em.optString(k)) != null) ligado = true;
            Ui.por(cat, Ui.linha(this, letra(c.optString("nome"), c.optString("id")), c.optString("nome"),
                    c.optString("descricao") + "\n" + nomesGotas(em), Ui.estado(this, ligado ? "ligado" : "ligar", ligado), () -> ligarCatalogo(c)));
        }
    }

    /** Caixinhas por gota; cada toque liga/desliga na hora. */
    private LinearLayout caixasGotas(JSONArray ligadas, java.util.function.BiConsumer<String, Boolean> mudou) {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        for (int i = 0; i < gotas.length(); i++) {
            JSONObject g = gotas.optJSONObject(i);
            CheckBox cb = new CheckBox(this);
            cb.setText(g.optString("nome"));
            cb.setTextColor(Ui.TEXTO);
            boolean on = false;
            for (int k = 0; ligadas != null && k < ligadas.length(); k++) if (ligadas.optString(k).equals(g.optString("id"))) on = true;
            cb.setChecked(on);
            cb.setOnCheckedChangeListener((b, v) -> mudou.accept(g.optString("id"), v));
            l.addView(cb);
        }
        return l;
    }

    private void ligarCatalogo(JSONObject c) {
        LinearLayout f = new LinearLayout(this);
        f.setOrientation(LinearLayout.VERTICAL);
        f.setPadding(dp(20), dp(8), dp(20), 0);
        f.addView(Ui.texto(this, c.optString("descricao"), 14, false, Ui.TEXTO_2));
        f.addView(caixasGotas(c.optJSONArray("em"), (gid, sim) -> new Thread(() -> {
            try { op("loja_instalar", a("tipo", "habilidade", "id", c.optString("id"), "gota", gid), 30_000); }
            catch (Exception e) { mostrar(e.getMessage(), true); }
        }).start()));
        dialogo().setTitle(c.optString("nome")).setView(f).setPositiveButton("Pronto", (d, w) -> carregar()).show();
    }

    private void detalhe(JSONObject x) {
        String id = x.optString("id");
        LinearLayout f = new LinearLayout(this);
        f.setOrientation(LinearLayout.VERTICAL);
        f.setPadding(dp(20), dp(8), dp(20), 0);
        f.addView(Ui.texto(this, x.optString("descricao"), 14, false, Ui.TEXTO));
        JSONObject o = x.optJSONObject("origem") == null ? new JSONObject() : x.optJSONObject("origem");
        String meta = origem(o) + (o.optString("valor").startsWith("http") ? " · " + o.optString("valor") : "")
                + (x.optString("commit").isEmpty() ? "" : " · commit " + x.optString("commit").substring(0, Math.min(7, x.optString("commit").length())))
                + "\nRevisão " + x.optInt("revisao", 1) + (x.optString("versao").isEmpty() ? "" : " · versão " + x.optString("versao"))
                + " · " + plural(x.optJSONArray("arquivos") == null ? 0 : x.optJSONArray("arquivos").length(), "arquivo", "arquivos");
        TextView m = Ui.texto(this, meta, 12.5f, false, Ui.TEXTO_2);
        m.setPadding(0, dp(8), 0, dp(4));
        f.addView(m);
        int ns = x.optJSONArray("scripts") == null ? 0 : x.optJSONArray("scripts").length();
        if (ns > 0) f.addView(Ui.texto(this, "Traz " + plural(ns, "script", "scripts") + ": as gotas com terminal podem rodá-los.", 12.5f, false, Ui.LARANJA));
        f.addView(Ui.grupo(this, "Ligada nas gotas"), Ui.margem(-1, dp(10)));
        f.addView(caixasGotas(x.optJSONArray("gotas"), (gid, sim) -> new Thread(() -> {
            try { op(a("acao", "ligar", "id", id, "gota", gid, "sim", sim), 30_000); }
            catch (Exception e) { mostrar(e.getMessage(), true); }
        }).start()));
        LinearLayout bts = new LinearLayout(this);
        bts.setOrientation(LinearLayout.VERTICAL);
        AlertDialog[] d = new AlertDialog[1];
        String t = o.optString("tipo");
        if (t.equals("git") || t.equals("url") || t.equals("pasta") || t.equals("gota"))
            bts.addView(Ui.botaoLinha(this, "Procurar atualização", false, () -> { d[0].dismiss(); procurarAtualizacao(x); }), Ui.margem(-1, dp(10)));
        if (x.optBoolean("tem_anterior"))
            bts.addView(Ui.botaoLinha(this, "Voltar à versão anterior", false, () -> { d[0].dismiss();
                fazer(a("acao", "voltar", "id", id), 60_000, r -> { mostrar("Voltei para a versão anterior.", false); carregar(); }); }), Ui.margem(-1, dp(8)));
        bts.addView(Ui.botaoLinha(this, "Ver instruções (SKILL.md)", false, () -> verTexto(id)), Ui.margem(-1, dp(8)));
        f.addView(bts);
        ScrollView sv = new ScrollView(this);
        sv.addView(f);
        d[0] = dialogo().setTitle(x.optString("titulo")).setView(sv)
                .setPositiveButton("Pronto", (q, w) -> carregar())
                .setNeutralButton("Remover", (q, w) -> dialogo().setTitle("Remover " + x.optString("titulo") + "?")
                        .setMessage("As gotas deixam de usar essa habilidade.")
                        .setPositiveButton("Remover", (q2, w2) -> fazer(a("acao", "remover", "id", id), 30_000, r -> { mostrar("Removida.", false); carregar(); }))
                        .setNegativeButton("Cancelar", null).show())
                .show();
    }

    private void verTexto(String id) {
        fazer(a("acao", "ver", "id", id), 30_000, r -> {
            TextView t = Ui.texto(this, r.optString("texto"), 12.5f, false, Ui.TEXTO);
            t.setTypeface(android.graphics.Typeface.MONOSPACE);
            t.setTextIsSelectable(true);
            t.setPadding(dp(20), dp(8), dp(20), dp(8));
            ScrollView sv = new ScrollView(this);
            sv.addView(t);
            dialogo().setTitle("SKILL.md").setView(sv).setPositiveButton("Fechar", null).show();
        });
    }

    private void procurarAtualizacao(JSONObject x) {
        mostrar("Procurando atualização de " + x.optString("titulo") + "…", false);
        fazer(a("acao", "procurar", "id", x.optString("id")), 240_000, r -> {
            if (!r.optBoolean("mudou")) { mostrar(r.optString("motivo").isEmpty() ? "Já está na versão mais nova." : "Não dá para procurar: " + r.optString("motivo"), false); return; }
            mostrar("", false);
            previa(r, x.optJSONArray("gotas"));
        });
    }

    // ---------- instalar ----------

    private void instalar() {
        LinearLayout f = new LinearLayout(this);
        f.setOrientation(LinearLayout.VERTICAL);
        f.setPadding(dp(20), dp(8), dp(20), 0);
        f.addView(Ui.texto(this, "Cole o link de um repositório do GitHub, de um .zip ou de um SKILL.md. Também dá para colar o texto do SKILL.md.", 13, false, Ui.TEXTO_2));
        EditText e = Ui.campo(this, "https://github.com/dono/repositorio", "");
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        e.setMaxLines(8);
        f.addView(e, Ui.margem(-1, dp(10)));
        f.addView(Ui.botaoLinha(this, "Escolher um arquivo .zip ou .md", false, () -> {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
                    .putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"application/zip", "application/x-zip-compressed", "text/markdown", "text/plain", "application/octet-stream"});
            startActivityForResult(i, ABRIR_ARQ);
        }), Ui.margem(-1, dp(10)));
        TextView nota = Ui.texto(this, "Primeiro você vê o que tem dentro; nada é instalado antes de confirmar.", 12, false, Ui.TEXTO_2);
        f.addView(nota, Ui.margem(-1, dp(10)));
        dialogoInstalar = dialogo().setTitle("Instalar habilidade").setView(f)
                .setPositiveButton("Ver o que tem dentro", (d, w) -> {
                    String v = e.getText().toString().trim();
                    if (v.isEmpty()) return;
                    JSONObject fonte = v.startsWith("---") ? a("tipo", "texto", "valor", v)
                            : a("tipo", "url", "valor", v.startsWith("http") ? v : "https://" + v);
                    pedirPrevia(fonte);
                })
                .setNegativeButton("Cancelar", null).show();
    }

    private void pedirPrevia(JSONObject fonte) {
        mostrar("Buscando a habilidade…", false);
        fazer(a("acao", "previa", "fonte", fonte), 240_000, r -> { mostrar("", false); previa(r, null); });
    }

    @Override
    protected void onActivityResult(int req, int res, Intent dados) {
        super.onActivityResult(req, res, dados);
        if (req != ABRIR_ARQ || res != RESULT_OK || dados == null || dados.getData() == null) return;
        if (dialogoInstalar != null) dialogoInstalar.dismiss();
        Uri u = dados.getData();
        new Thread(() -> {
            try (InputStream in = getContentResolver().openInputStream(u)) {
                ByteArrayOutputStream o = new ByteArrayOutputStream();
                byte[] b = new byte[65536];
                int n;
                int max = serv.equals("local") ? 20_000_000 : 180_000;
                while ((n = in.read(b)) > 0) { o.write(b, 0, n); if (o.size() > max) throw new Exception(serv.equals("local") ? "Arquivo grande demais." : "Arquivo grande demais para mandar a outro aparelho: use um link."); }
                byte[] d = o.toByteArray();
                JSONObject fonte = d.length > 1 && d[0] == 'P' && d[1] == 'K'
                        ? a("tipo", "zip", "valor", Base64.encodeToString(d, Base64.NO_WRAP))
                        : a("tipo", "texto", "valor", new String(d, "UTF-8"));
                runOnUiThread(() -> pedirPrevia(fonte));
            } catch (Exception e) {
                mostrar(e.getMessage(), true);
            }
        }).start();
    }

    private void previa(JSONObject p, JSONArray gotasAntes) {
        String token = p.optString("token");
        JSONArray varias = p.optJSONArray("varias");
        if (varias != null) {
            String[] nomes = new String[varias.length()];
            for (int i = 0; i < varias.length(); i++) {
                JSONObject v = varias.optJSONObject(i);
                nomes[i] = v.optString("titulo") + (v.optBoolean("ja") ? "  ✓" : "");
            }
            dialogo().setTitle("Achei " + varias.length() + " habilidades: escolha uma").setItems(nomes, (d, w) ->
                    fazer(a("acao", "previa", "token", token, "caminho", varias.optJSONObject(w).optString("caminho")), 120_000, r -> previa(r, gotasAntes)))
                    .setNegativeButton("Cancelar", null).show();
            return;
        }
        JSONObject inf = p.optJSONObject("info") == null ? new JSONObject() : p.optJSONObject("info");
        LinearLayout f = new LinearLayout(this);
        f.setOrientation(LinearLayout.VERTICAL);
        f.setPadding(dp(20), dp(8), dp(20), 0);
        f.addView(Ui.texto(this, inf.optString("descricao"), 14, false, Ui.TEXTO));
        JSONObject ja = p.optJSONObject("ja");
        JSONObject o = p.optJSONObject("origem") == null ? new JSONObject() : p.optJSONObject("origem");
        String meta = (inf.optString("versao").isEmpty() ? "sem versão" : "versão " + inf.optString("versao"))
                + (inf.optString("licenca").isEmpty() ? "" : " · licença: " + inf.optString("licenca"))
                + (o.optString("commit").isEmpty() ? "" : " · commit " + o.optString("commit").substring(0, Math.min(7, o.optString("commit").length())))
                + " · " + plural(p.optJSONArray("arquivos") == null ? 0 : p.optJSONArray("arquivos").length(), "arquivo", "arquivos")
                + (ja == null ? "" : "\nJá instalada (revisão " + ja.optInt("revisao") + (ja.optString("hash").equals(p.optString("hash")) ? ", igual)" : "): esta substitui, e a anterior fica guardada"));
        TextView m = Ui.texto(this, meta, 12.5f, false, Ui.TEXTO_2);
        m.setPadding(0, dp(8), 0, dp(4));
        f.addView(m);
        JSONArray av = p.optJSONArray("avisos");
        for (int i = 0; av != null && i < av.length(); i++) {
            TextView t = Ui.texto(this, "⚠ " + av.optString(i), 13, false, Ui.LARANJA);
            t.setPadding(0, dp(4), 0, 0);
            f.addView(t);
        }
        TextView corpoTxt = Ui.texto(this, inf.optString("corpo").length() > 1500 ? inf.optString("corpo").substring(0, 1500) + "…" : inf.optString("corpo"), 12, false, Ui.TEXTO_2);
        corpoTxt.setTypeface(android.graphics.Typeface.MONOSPACE);
        corpoTxt.setPadding(dp(10), dp(8), dp(10), dp(8));
        corpoTxt.setBackground(Ui.fundo(this, Ui.ELEVADO, 8));
        f.addView(corpoTxt, Ui.margem(-1, dp(10)));
        f.addView(Ui.grupo(this, "Ligar nas gotas"), Ui.margem(-1, dp(10)));
        List<String> sel = new ArrayList<>();
        if (gotasAntes != null) for (int i = 0; i < gotasAntes.length(); i++) sel.add(gotasAntes.optString(i));
        else for (int i = 0; i < gotas.length(); i++) {
            String pv = gotas.optJSONObject(i).optString("provedor");
            if (pv.equals("claude") || pv.equals("codex") || pv.equals("auto")) { sel.add(gotas.optJSONObject(i).optString("id")); break; }
        }
        f.addView(caixasGotas(new JSONArray(sel), (gid, sim) -> { if (sim) { if (!sel.contains(gid)) sel.add(gid); } else sel.remove(gid); }));
        ScrollView sv = new ScrollView(this);
        sv.addView(f);
        dialogo().setTitle(inf.optString("titulo")).setView(sv)
                .setPositiveButton("Instalar", (d, w) -> {
                    JSONObject args = a("acao", "instalar", "token", token, "caminho", p.optString("caminho"));
                    try { args.put("gotas", new JSONArray(sel)); } catch (Exception ignored) {}
                    fazer(args, 120_000, r -> {
                        mostrar(r.optBoolean("igual") ? "Já estava instalada (sem mudanças)." : "Habilidade \"" + r.optString("titulo") + "\" instalada.", false);
                        carregar();
                    });
                })
                .setNegativeButton("Cancelar", null).show();
    }

    // ---------- criar de uma conversa ----------

    private void criarDaConversa() {
        if (gotas.length() == 0) { mostrar("Nenhuma gota neste servidor.", true); return; }
        String[] nomes = new String[gotas.length()];
        for (int i = 0; i < gotas.length(); i++) nomes[i] = gotas.optJSONObject(i).optString("nome");
        dialogo().setTitle("Transformar a conversa com qual gota?").setItems(nomes, (d, w) -> {
            String gid = gotas.optJSONObject(w).optString("id");
            mostrar("A " + nomes[w] + " está escrevendo a habilidade a partir da conversa…", false);
            fazer(a("acao", "da_conversa", "gota", gid, "n", 40), 30_000, r -> esperarRascunho(r.optString("trabalho"), gid, 0));
        }).setNegativeButton("Cancelar", null).show();
    }

    private void esperarRascunho(String trabalho, String gid, int n) {
        if (n > 150) { mostrar("Demorou demais; tente de novo.", true); return; }
        h.postDelayed(() -> fazer(a("acao", "trabalho", "trabalho", trabalho), 30_000, r -> {
            String e = r.optString("estado");
            if (e.equals("rodando")) { esperarRascunho(trabalho, gid, n + 1); return; }
            if (e.equals("erro")) { mostrar(r.optString("erro"), true); return; }
            mostrar("", false);
            EditText t = Ui.campo(this, "", r.optString("texto"));
            t.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
            t.setTypeface(android.graphics.Typeface.MONOSPACE);
            t.setTextSize(12);
            t.setMaxLines(18);
            LinearLayout f = new LinearLayout(this);
            f.setPadding(dp(20), dp(8), dp(20), 0);
            f.addView(t, new LinearLayout.LayoutParams(-1, -2));
            dialogo().setTitle("Rascunho da habilidade").setView(f)
                    .setPositiveButton("Continuar", (d, w) -> fazer(a("acao", "previa", "fonte", a("tipo", "texto", "valor", t.getText().toString())), 60_000,
                            p -> previa(p, new JSONArray().put(gid))))
                    .setNegativeButton("Descartar", null).show();
        }), 2000);
    }
}

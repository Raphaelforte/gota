package app.gota;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Configurações do Dock (as gotas na borda da tela), no padrão "título + descrição + controle à direita".
 * Tudo fica em Cerebro.prefs; o FloatService ouve as mudanças e aplica na hora:
 *   dock_mostrar (bool), dock_lado ("direita"|"esquerda"), dock_altura (0..1), dock_tamanho (70..140 %),
 *   dock_ocultar (bool), dock_remotas (bool), dock_gotas (JSON com "servidor/gota"; "[]" = todas).
 * Abre pelo app (Ajustes › Dock e gotinha), pela engrenagem do mini chat e pela notificação do dock.
 */
public class DockActivity extends Activity {
    private SharedPreferences prefs;
    private LinearLayout lista, blocoGotas;
    private final Set<String> marcadas = new LinkedHashSet<>();

    private int dp(float v) { return Ui.dp(this, v); }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = Cerebro.prefs(this);
        try {
            JSONArray a = new JSONArray(prefs.getString("dock_gotas", "[]"));
            for (int i = 0; i < a.length(); i++) if (!a.optString(i).isEmpty()) marcadas.add(a.optString(i));
        } catch (Exception ignored) {}
        lista = new LinearLayout(this);
        lista.setOrientation(LinearLayout.VERTICAL);
        lista.setPadding(dp(16), dp(4), dp(16), dp(40));
        setContentView(Ui.tela(this, lista, 640));
        montar();
        carregarServidores();
    }

    /** Aberta pela engrenagem do mini chat: o Voltar reabre o mini chat (e não a lista do app, que podia estar embaixo). */
    @Override
    public void onBackPressed() {
        String chat = getIntent().getStringExtra("chat");
        if (chat != null && android.provider.Settings.canDrawOverlays(this)) {
            try { startForegroundService(new Intent(this, FloatService.class).setAction("ABRIR").putExtra("gota", chat)); } catch (Exception ignored) {}
            finishAndRemoveTask();
            return;
        }
        super.onBackPressed();
    }

    private void montar() {
        lista.removeAllViews();
        lista.addView(Ui.cabecalho(this, "Dock", this::onBackPressed), Ui.sangrar(this));
        TextView sub = Ui.texto(this, "As gotas na borda da tela, prontas para uma conversa rápida por cima de qualquer app. Enquanto o app da Gota está aberto, elas saem da frente e voltam quando você sai.", 13, false, Ui.TEXTO_2);
        sub.setPadding(0, 0, 0, dp(4));
        lista.addView(sub);

        lista.addView(Ui.grupo(this, "Comportamento"));
        LinearLayout c = Ui.bloco(this);
        Ui.por(c, Ui.linha(this, null, "Mostrar o dock", "Suas gotas na borda da tela, por cima dos outros apps.",
                Ui.chave(this, prefs.getBoolean("dock_mostrar", true), v -> {
                    prefs.edit().putBoolean("dock_mostrar", v).apply();
                    if (v && !FloatService.rodando && prefs.getBoolean("ligado", false)) FloatService.garantir(this);
                }), null));
        int lado = FloatService.ladoDock(prefs);
        Ui.por(c, Ui.linha(this, null, "Lado", "Em que borda da tela o dock fica. Arrastar uma gota para a outra borda também muda.",
                Ui.segmentos(this, new String[][]{{"esquerda", "Esquerda"}, {"direita", "Direita"}}, lado < 0 ? "esquerda" : "direita",
                        v -> prefs.edit().putString("dock_lado", v).apply()), null));
        Ui.por(c, deslizante("Altura na borda", "Onde a pilha de gotas começa: 0% é o alto da tela, 100% é embaixo. Arrastar uma gota também muda.",
                0, 100, Math.round(FloatService.alturaDock(prefs) * 100), v -> prefs.edit().putFloat("dock_altura", v / 100f).apply()));
        Ui.por(c, deslizante("Tamanho", "Tamanho das gotas no dock.", 70, 140, Math.max(70, Math.min(140, prefs.getInt("dock_tamanho", 100))),
                v -> prefs.edit().putInt("dock_tamanho", v).apply()));
        Ui.por(c, Ui.linha(this, null, "Ocultar quando não estiver em uso",
                "Depois de alguns segundos parado, o dock vira uma faixa fina na borda. Toque ou arraste a faixa para mostrar.",
                Ui.chave(this, prefs.getBoolean("dock_ocultar", false), v -> prefs.edit().putBoolean("dock_ocultar", v).apply()), null));
        lista.addView(c);

        lista.addView(Ui.grupo(this, "Gotas no dock"));
        LinearLayout g = Ui.bloco(this);
        Ui.por(g, Ui.linha(this, null, "Mostrar gotas dos outros servidores",
                "As gotas do seu computador, da VPS e dos outros celulares da Conta Gota (quando estão online).",
                Ui.chave(this, prefs.getBoolean("dock_remotas", true), v -> { prefs.edit().putBoolean("dock_remotas", v).apply(); desenharGotas(); }), null));
        lista.addView(g);
        TextView q = Ui.texto(this, "Quais gotas aparecem", 14.5f, false, Ui.TEXTO);
        q.setPadding(0, dp(16), 0, 0);   // na margem de 16dp
        lista.addView(q);
        TextView qd = Ui.texto(this, "Nenhuma marcada = todas. O dock mostra até 6 gotas.", 12.5f, false, Ui.TEXTO_2);
        qd.setPadding(0, dp(2), 0, dp(8));
        lista.addView(qd);
        blocoGotas = Ui.bloco(this);
        lista.addView(blocoGotas);
        desenharGotas();
    }

    private interface Valor { void mudou(int v); }

    /** Linha com título e valor à direita, descrição e um controle deslizante embaixo (grava ao soltar). */
    private View deslizante(String titulo, String desc, int min, int max, int atual, Valor gravar) {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(dp(14), dp(12), dp(14), dp(8));
        LinearLayout t = new LinearLayout(this);
        t.setGravity(Gravity.CENTER_VERTICAL);
        t.addView(Ui.texto(this, titulo, 14.5f, false, Ui.TEXTO), new LinearLayout.LayoutParams(0, -2, 1));
        TextView val = Ui.texto(this, atual + "%", 13, true, Ui.TEXTO_2);
        t.addView(val);
        l.addView(t);
        TextView d = Ui.texto(this, desc, 12.5f, false, Ui.TEXTO_2);
        d.setPadding(0, dp(2), 0, dp(4));
        l.addView(d);
        SeekBar sb = new SeekBar(this);
        sb.setMax(max - min);
        sb.setProgress(atual - min);
        sb.setPadding(dp(4), dp(8), dp(4), dp(8));
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean u) { val.setText((p + min) + "%"); }
            @Override public void onStartTrackingTouch(SeekBar s) {}
            @Override public void onStopTrackingTouch(SeekBar s) { gravar.mudou(s.getProgress() + min); }
        });
        l.addView(sb, new LinearLayout.LayoutParams(-1, -2));
        return l;
    }

    // ---------- quais gotas ----------

    private JSONArray servidores;

    private void carregarServidores() {
        try { servidores = new JSONArray(prefs.getString("lista_servidores", "[]")); } catch (Exception ignored) {}
        desenharGotas();
        if (!Linux.pronto(this)) return;
        new Thread(() -> {
            try {
                JSONArray sv = Cerebro.chamar(this, "/servidores", new JSONObject(), 30000, null).optJSONArray("servidores");
                if (sv == null) return;
                prefs.edit().putString("lista_servidores", sv.toString()).apply();
                runOnUiThread(() -> { servidores = sv; if (!isFinishing()) desenharGotas(); });
            } catch (Exception ignored) {}
        }, "dock-servidores").start();
    }

    private void desenharGotas() {
        if (blocoGotas == null) return;
        blocoGotas.removeAllViews();
        List<Object[]> l = new ArrayList<>();   // {chave, Gota, nome do servidor}
        try {
            JSONArray a = new JSONArray(prefs.getString("gotas", "[]"));
            for (int i = 0; i < a.length(); i++) {
                Gota g = Gota.de(a.getJSONObject(i));
                if (g.visivel) l.add(new Object[]{"local/" + g.id, g, "Este celular"});
            }
        } catch (Exception ignored) {}
        boolean remotas = prefs.getBoolean("dock_remotas", true);
        for (int i = 0; remotas && servidores != null && i < servidores.length(); i++) {
            JSONObject s = servidores.optJSONObject(i);
            if (s == null || s.optString("id").equals("local") || s.optBoolean("trancado") || s.optInt("v", 1) < 2) continue;
            JSONArray gs = s.optJSONArray("gotas");
            for (int k = 0; gs != null && k < gs.length(); k++) {
                JSONObject o = gs.optJSONObject(k);
                if (o == null || o.optString("id").isEmpty() || !o.optBoolean("visivel", true)) continue;
                l.add(new Object[]{s.optString("id") + "/" + o.optString("id"), Gota.de(o),
                        s.optString("nome", "Servidor") + (s.optBoolean("online") ? "" : " · offline")});
            }
        }
        if (l.isEmpty()) {
            TextView t = Ui.texto(this, "Nenhuma gota visível ainda.", 13.5f, false, Ui.TEXTO_2);
            t.setPadding(dp(14), dp(14), dp(14), dp(14));
            blocoGotas.addView(t);
            return;
        }
        for (Object[] o : l) {
            String chave = (String) o[0];
            Gota g = (Gota) o[1];
            GotaView av = new GotaView(this, true);
            av.setCor(Gota.cores(g.cor));
            av.setForma(g.forma.isEmpty() ? null : g.forma);
            av.setRoupa(g.roupaEfetiva());
            av.setLayoutParams(new LinearLayout.LayoutParams(dp(32), dp(32)));
            CheckBox cb = new CheckBox(this);
            cb.setChecked(marcadas.contains(chave));
            cb.setOnCheckedChangeListener((x, v) -> {
                if (v) marcadas.add(chave); else marcadas.remove(chave);
                prefs.edit().putString("dock_gotas", new JSONArray(marcadas).toString()).apply();
            });
            LinearLayout linha = Ui.linha(this, av, g.nome, (String) o[2], cb, () -> cb.setChecked(!cb.isChecked()));
            Ui.por(blocoGotas, linha);
        }
    }
}

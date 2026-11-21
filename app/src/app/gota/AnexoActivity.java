package app.gota;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.util.Base64;
import android.widget.Toast;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

/** Recebe arquivos ("Compartilhar → Gota" em qualquer app, ou o clipe do chat) e entrega para a gota escolhida. */
public class AnexoActivity extends Activity {
    private static final long LIMITE = 25L * 1024 * 1024;
    private String gotaId, texto;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Intent i = getIntent();
        gotaId = i.getStringExtra("gota");
        if ("ESCOLHER".equals(i.getAction())) {
            Intent e = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
                    .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
            try { startActivityForResult(e, 1); } catch (Exception ex) { finish(); }
            return;
        }
        List<Uri> uris = new ArrayList<>();
        if (Intent.ACTION_SEND.equals(i.getAction())) {
            Uri u = i.getParcelableExtra(Intent.EXTRA_STREAM, Uri.class);
            if (u != null) uris.add(u);
            texto = i.getStringExtra(Intent.EXTRA_TEXT);
        } else if (Intent.ACTION_SEND_MULTIPLE.equals(i.getAction())) {
            ArrayList<Uri> l = i.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri.class);
            if (l != null) uris.addAll(l);
        }
        escolherGota(uris);
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        List<Uri> uris = new ArrayList<>();
        if (res == RESULT_OK && data != null) {
            if (data.getClipData() != null) for (int k = 0; k < data.getClipData().getItemCount(); k++) uris.add(data.getClipData().getItemAt(k).getUri());
            else if (data.getData() != null) uris.add(data.getData());
        }
        if (uris.isEmpty()) { finish(); return; }
        escolherGota(uris);
    }

    private void escolherGota(List<Uri> uris) {
        if (uris.isEmpty() && (texto == null || texto.isEmpty())) { finish(); return; }
        if (gotaId != null) { enviar(uris); return; }
        List<String> ids = new ArrayList<>(), nomes = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(Cerebro.prefs(this).getString("gotas", "[]"));
            for (int k = 0; k < a.length(); k++) {
                Gota g = Gota.de(a.getJSONObject(k));
                if (g.visivel) { ids.add(g.id); nomes.add(g.nome + " · " + g.rotulo()); }
            }
        } catch (Exception ignored) {}
        if (ids.size() <= 1) { gotaId = ids.isEmpty() ? "gota" : ids.get(0); enviar(uris); return; }
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Mandar para qual gota?")
                .setItems(nomes.toArray(new String[0]), (d, w) -> { gotaId = ids.get(w); enviar(uris); })
                .setOnCancelListener(d -> finish())
                .show();
    }

    private void enviar(List<Uri> uris) {
        if (!uris.isEmpty()) Toast.makeText(this, "Mandando para a gota…", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            ArrayList<String> caminhos = new ArrayList<>(), nomes = new ArrayList<>();
            String erro = null;
            for (Uri u : uris) {
                try {
                    String nome = nomeDe(u);
                    byte[] dados = ler(u);
                    JSONObject r = Cerebro.chamar(this, "/arquivo", new JSONObject().put("nome", nome)
                            .put("dados", Base64.encodeToString(dados, Base64.NO_WRAP)), 120000, null);
                    caminhos.add(r.getString("caminho"));
                    nomes.add(nome);
                } catch (Exception e) { erro = e.getMessage(); }
            }
            final String err = erro;
            runOnUiThread(() -> {
                if (err != null) Toast.makeText(this, "Algum arquivo não foi: " + err, Toast.LENGTH_LONG).show();
                Intent s = new Intent(this, FloatService.class).setAction("ANEXO").putExtra("gota", gotaId)
                        .putStringArrayListExtra("caminhos", caminhos).putStringArrayListExtra("nomes", nomes);
                if (texto != null) s.putExtra("texto", texto);
                if (getDisplay() != null) s.putExtra("tela", getDisplay().getDisplayId());
                startForegroundService(s);
                finish();
            });
        }).start();
    }

    private String nomeDe(Uri u) {
        try (Cursor c = getContentResolver().query(u, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst()) return c.getString(0);
        } catch (Exception ignored) {}
        String s = u.getLastPathSegment();
        return s != null ? s : "arquivo";
    }

    private byte[] ler(Uri u) throws Exception {
        try (InputStream in = getContentResolver().openInputStream(u)) {
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            byte[] b = new byte[65536];
            int n;
            while ((n = in.read(b)) > 0) {
                o.write(b, 0, n);
                if (o.size() > LIMITE) throw new Exception("arquivo maior que 25 MB");
            }
            return o.toByteArray();
        }
    }
}

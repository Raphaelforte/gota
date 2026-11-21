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
        if ("CAMERA".equals(i.getAction())) {
            try {
                android.content.ContentValues v = new android.content.ContentValues();
                v.put(android.provider.MediaStore.Images.Media.DISPLAY_NAME, "gota-foto-" + System.currentTimeMillis() + ".jpg");
                v.put(android.provider.MediaStore.Images.Media.MIME_TYPE, "image/jpeg");
                v.put(android.provider.MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Gota");
                foto = getContentResolver().insert(android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v);
                Intent e = new Intent(android.provider.MediaStore.ACTION_IMAGE_CAPTURE).putExtra(android.provider.MediaStore.EXTRA_OUTPUT, foto)
                        .addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_READ_URI_PERMISSION);
                startActivityForResult(e, 2);
            } catch (Exception ex) {
                Toast.makeText(this, "Não consegui abrir a câmera", Toast.LENGTH_LONG).show();
                apagarFoto();
                finish();
            }
            return;
        }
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

    private Uri foto;

    private void apagarFoto() {
        if (foto == null) return;
        try { getContentResolver().delete(foto, null, null); } catch (Exception ignored) {}
        foto = null;
    }

    /** Foto da câmera: diminui (no máximo 1600 px, JPEG) para gastar menos da IA, manda e apaga da galeria. */
    private void fotoPronta() {
        Toast.makeText(this, "Mandando a foto para a gota…", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            String cam = null, erro = null;
            try {
                byte[] bruto = ler(foto);
                android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options();
                o.inJustDecodeBounds = true;
                android.graphics.BitmapFactory.decodeByteArray(bruto, 0, bruto.length, o);
                int amostra = 1;
                while (Math.max(o.outWidth, o.outHeight) / (amostra * 2) >= 1600) amostra *= 2;
                o = new android.graphics.BitmapFactory.Options();
                o.inSampleSize = amostra;
                android.graphics.Bitmap bm = android.graphics.BitmapFactory.decodeByteArray(bruto, 0, bruto.length, o);
                float k = Math.min(1f, 1600f / Math.max(bm.getWidth(), bm.getHeight()));
                if (k < 1f) bm = android.graphics.Bitmap.createScaledBitmap(bm, Math.round(bm.getWidth() * k), Math.round(bm.getHeight() * k), true);
                bm = girar(bruto, bm);
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                bm.compress(android.graphics.Bitmap.CompressFormat.JPEG, 85, out);
                cam = Cerebro.chamar(this, "/arquivo", new JSONObject().put("nome", "foto.jpg")
                        .put("dados", Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)), 120000, null).getString("caminho");
            } catch (Exception e) { erro = e.getMessage(); }
            final String c = cam, er = erro;
            runOnUiThread(() -> {
                apagarFoto();
                if (c == null) { Toast.makeText(this, "A foto não foi: " + er, Toast.LENGTH_LONG).show(); finish(); return; }
                ArrayList<String> cs = new ArrayList<>(), ns = new ArrayList<>();
                cs.add(c); ns.add("foto da câmera");
                Intent s2 = new Intent(this, FloatService.class).setAction("ANEXO").putExtra("gota", gotaId)
                        .putStringArrayListExtra("caminhos", cs).putStringArrayListExtra("nomes", ns);
                if (getDisplay() != null) s2.putExtra("tela", getDisplay().getDisplayId());
                startForegroundService(s2);
                finish();
            });
        }).start();
    }

    /** Fotos de celular vêm "deitadas" com uma marca de rotação (EXIF): aplica a rotação de verdade. */
    private static android.graphics.Bitmap girar(byte[] jpeg, android.graphics.Bitmap bm) {
        try {
            android.media.ExifInterface ex = new android.media.ExifInterface(new java.io.ByteArrayInputStream(jpeg));
            int o = ex.getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, 1);
            int g = o == 6 ? 90 : o == 3 ? 180 : o == 8 ? 270 : 0;
            if (g == 0) return bm;
            android.graphics.Matrix m = new android.graphics.Matrix();
            m.postRotate(g);
            return android.graphics.Bitmap.createBitmap(bm, 0, 0, bm.getWidth(), bm.getHeight(), m, true);
        } catch (Exception e) { return bm; }
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        if (req == 2) {
            if (res == RESULT_OK && foto != null) fotoPronta();
            else { apagarFoto(); finish(); }
            return;
        }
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

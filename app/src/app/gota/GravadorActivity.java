package app.gota;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.widget.Toast;

/** Tela invisível que só liga o gravador de reunião (o Android exige um app em primeiro plano para usar o microfone). */
public class GravadorActivity extends Activity {
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 1);
            return;
        }
        ligar();
    }

    private void ligar() {
        startForegroundService(new Intent(this, GravadorService.class));
        finish();
    }

    @Override
    public void onRequestPermissionsResult(int req, String[] p, int[] r) {
        if (r.length > 0 && r[0] == PackageManager.PERMISSION_GRANTED) ligar();
        else { Toast.makeText(this, "Sem o microfone não dá para gravar a reunião", Toast.LENGTH_LONG).show(); finish(); }
    }
}

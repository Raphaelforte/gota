package app.gota;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;

/**
 * Atalho antigo para "Mais" (Tópicos, Fluxos, Uso, Biblioteca, CRM, Habilidades). Essas telas agora moram na tela principal:
 * Tópicos e Fluxos em Tarefas; Uso, Biblioteca e CRM em Explorar; Habilidades na sua própria tela. Quem ainda abre
 * MaisActivity (com "aba" e "servidor") cai no lugar novo.
 */
public class MaisActivity extends Activity {
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Intent i = getIntent();
        String aba = i.getStringExtra("aba"), serv = i.getStringExtra("servidor");
        if (serv != null) Ui.escolherServidor(this, serv);
        if ("habilidades".equals(aba)) startActivity(new Intent(this, HabilidadesActivity.class));
        else {
            boolean tarefa = aba == null || aba.equals("topicos") || aba.equals("fluxos") || aba.equals("lembretes");
            startActivity(new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    .putExtra("ir", tarefa ? "tarefas" : "explorar").putExtra("sub", aba == null ? "topicos" : aba));
        }
        finish();
        overridePendingTransition(0, 0);
    }
}

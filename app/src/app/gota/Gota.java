package app.gota;

import org.json.JSONObject;

/** Uma gota: nome, cor, provedor, modelo e personalidade (configurados no cérebro). */
final class Gota {
    String id = "", nome = "Gota", cor = "azul", provedor = "claude", modelo = "", persona = "", conta = "", roupa = "auto";
    boolean visivel = true, pronta = true;
    String efetivo = "";   // gota Automática: provedor que ela está usando agora
    String forma = "";     // desenho da gota (vazio = a gota de sempre); ver GotaView.setForma

    static final String[] CORES = {"azul", "roxo", "rosa", "laranja", "verde", "amarelo", "vermelho", "grafite"};

    static Gota de(JSONObject o) {
        Gota g = new Gota();
        g.id = o.optString("id");
        g.nome = o.optString("nome", "Gota");
        g.cor = o.optString("cor", "azul");
        g.provedor = o.optString("provedor", "claude");
        g.modelo = o.optString("modelo", "");
        g.persona = o.optString("persona", "");
        g.visivel = o.optBoolean("visivel", true);
        g.conta = o.optString("conta", "");
        g.roupa = o.optString("roupa", "auto");
        g.pronta = o.optBoolean("pronta", true);
        g.efetivo = o.optString("efetivo", "");
        g.forma = o.optString("forma", "");
        return g;
    }

    JSONObject json() throws Exception {
        JSONObject o = new JSONObject().put("id", id).put("nome", nome).put("cor", cor).put("provedor", provedor)
                .put("modelo", modelo).put("persona", persona).put("visivel", visivel).put("conta", conta).put("roupa", roupa);
        if (!forma.isEmpty()) o.put("forma", forma);   // vazia: o cérebro mantém a que já estava
        return o;
    }

    /** Cor clara (topo) e escura (base) do degradê. */
    static int[] cores(String cor) {
        switch (cor) {
            case "roxo": return new int[]{0xFFD8B4FE, 0xFF7C3AED};
            case "rosa": return new int[]{0xFFFBCFE8, 0xFFDB2777};
            case "laranja": return new int[]{0xFFFED7AA, 0xFFEA580C};
            case "verde": return new int[]{0xFFA7F3D0, 0xFF059669};
            case "amarelo": return new int[]{0xFFFEF08A, 0xFFD97706};
            case "vermelho": return new int[]{0xFFFECACA, 0xFFDC2626};
            case "grafite": return new int[]{0xFFCBD5E1, 0xFF334155};
            default: return new int[]{0xFF7DD3FC, 0xFF6366F1};
        }
    }

    String rotulo() {
        if (provedor.equals("auto")) {
            if (efetivo.isEmpty() || efetivo.equals("auto")) return "Automática";
            Gota e = new Gota(); e.provedor = efetivo;
            return e.rotulo();
        }
        String p;
        switch (provedor) {
            case "claude": p = "Claude"; break;
            case "codex": p = "Codex"; break;
            case "openrouter": p = "OpenRouter"; break;
            case "ollama": p = "Ollama"; break;
            case "openai": p = "OpenAI"; break;
            case "gemini": p = "Gemini"; break;
            case "deepseek": p = "DeepSeek"; break;
            case "groq": p = "Groq"; break;
            default: p = provedor;
        }
        String m = modelo;
        if (m.contains("/")) m = m.substring(m.lastIndexOf('/') + 1);
        if ((provedor.equals("claude") || provedor.equals("codex")) && m.isEmpty()) m = "todos os poderes";
        return m.isEmpty() ? p : p + " · " + m;
    }

    static final String[] ROUPAS = {"auto", "nenhuma", "chapeu", "gorro", "coroa", "laco", "flor", "oculos", "oculos_grau", "oculos_coracao", "cartola", "bone", "orelhas", "fones"};
    static final String[] NOMES_ROUPAS = {"Da época", "Nenhuma", "Chapéu de festa", "Gorro", "Coroa", "Laço", "Flor", "Óculos escuros", "Óculos redondos", "Óculos de coração", "Cartola", "Boné", "Orelhas de gato", "Fones"};

    /** Nome para a tela (igual ao da janela do PC): a "Da época" mostra o que está valendo agora, para não parecer igual ao Gorro. */
    static String nomeRoupa(int k) {
        if (!"auto".equals(ROUPAS[k])) return NOMES_ROUPAS[k];
        String e = roupaDaEpoca();
        for (int i = 0; i < ROUPAS.length; i++) if (ROUPAS[i].equals(e) && !e.equals("nenhuma")) return "Da época (agora: " + NOMES_ROUPAS[i] + ")";
        return "Da época (agora: nenhuma)";
    }

    /** "Da época" muda com o mês: gorro em dezembro, chapéu de festa no Ano-Novo, flor em junho, nada no resto. */
    String roupaEfetiva() {
        return "auto".equals(roupa) ? roupaDaEpoca() : roupa;
    }

    static String roupaDaEpoca() {
        java.util.Calendar k = java.util.Calendar.getInstance();
        int mes = k.get(java.util.Calendar.MONTH), dia = k.get(java.util.Calendar.DAY_OF_MONTH);
        if (mes == java.util.Calendar.DECEMBER) return "gorro";
        if (mes == java.util.Calendar.JANUARY && dia == 1) return "chapeu";
        if (mes == java.util.Calendar.JUNE) return "flor";
        return "nenhuma";
    }
}

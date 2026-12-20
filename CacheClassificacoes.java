import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Guarda num arquivo local o que a IA já classificou, usando o ID da faixa no Spotify como chave.
 * Na próxima rodada, uma música já conhecida não precisa chamar a API de novo:
 * o resultado sai igual e não gera custo.
 *
 * A "versao" identifica o modelo e a instrução usados. Se ela mudar, o arquivo antigo é ignorado,
 * porque os resultados guardados não valem mais para a nova instrução.
 */
public class CacheClassificacoes {

    /** O que fica guardado de cada faixa: a classificação e o texto das medidas (pode ser null). */
    public static final class Entrada {
        public final Classificacao classificacao;
        public final String medidas;

        public Entrada(Classificacao classificacao, String medidas) {
            this.classificacao = classificacao;
            this.medidas = medidas;
        }
    }

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private final Path arquivo;
    private final String versao;
    private final Map<String, Entrada> entradas = new LinkedHashMap<>();

    public CacheClassificacoes(Path arquivo, String versao) {
        this.arquivo = arquivo;
        this.versao = versao;
        carregar();
    }

    public synchronized Entrada buscar(String idFaixa) {
        return entradas.get(idFaixa);
    }

    public synchronized int tamanho() {
        return entradas.size();
    }

    /** Guarda a faixa e já grava o arquivo, para não perder nada se o programa for interrompido. */
    public synchronized void guardar(String idFaixa, Entrada entrada) {
        entradas.put(idFaixa, entrada);
        salvar();
    }

    private void carregar() {
        if (!Files.exists(arquivo)) {
            return;
        }
        try {
            String texto = Files.readString(arquivo, StandardCharsets.UTF_8);
            JsonObject raiz = JsonParser.parseString(texto).getAsJsonObject();
            if (!versao.equals(raiz.get("versao").getAsString())) {
                System.out.println("Cache antigo ignorado (modelo ou instrução mudaram).");
                return;
            }
            JsonObject faixas = raiz.getAsJsonObject("faixas");
            for (Map.Entry<String, com.google.gson.JsonElement> par : faixas.entrySet()) {
                JsonObject f = par.getValue().getAsJsonObject();
                Classificacao c = new Classificacao(
                        f.get("genero").getAsString(),
                        f.get("vibe").getAsString(),
                        f.get("confianca").getAsString());
                String medidas = f.has("medidas") && !f.get("medidas").isJsonNull()
                        ? f.get("medidas").getAsString() : null;
                entradas.put(par.getKey(), new Entrada(c, medidas));
            }
        } catch (Exception e) {
            // Arquivo corrompido ou em formato inesperado: começa vazio, sem derrubar o programa.
            entradas.clear();
            System.out.println("Não consegui ler o cache (" + e.getMessage() + "). Começando um novo.");
        }
    }

    private void salvar() {
        JsonObject raiz = new JsonObject();
        raiz.addProperty("versao", versao);
        JsonObject faixas = new JsonObject();
        for (Map.Entry<String, Entrada> par : entradas.entrySet()) {
            Classificacao c = par.getValue().classificacao;
            JsonObject f = new JsonObject();
            f.addProperty("genero", c.genero);
            f.addProperty("vibe", c.vibe);
            f.addProperty("confianca", c.confianca);
            if (par.getValue().medidas != null) {
                f.addProperty("medidas", par.getValue().medidas);
            }
            faixas.add(par.getKey(), f);
        }
        raiz.add("faixas", faixas);
        try {
            Files.writeString(arquivo, GSON.toJson(raiz), StandardCharsets.UTF_8);
        } catch (IOException e) {
            System.out.println("Aviso: não consegui gravar o cache (" + e.getMessage() + ").");
        }
    }
}

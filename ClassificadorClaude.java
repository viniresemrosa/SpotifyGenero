import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

// Classifica músicas chamando a API de mensagens do Claude.
// A chave é lida da variável de ambiente ANTHROPIC_API_KEY (nunca fica no código).
public class ClassificadorClaude implements ClassificadorDeMusica {

    private static final String URL = "https://api.anthropic.com/v1/messages";
    private static final String MODELO = "claude-haiku-5-5";

    // Identifica o modelo e a instrução. Ao mudar a INSTRUCAO, aumente o número:
    // assim o cache antigo deixa de valer e as músicas são classificadas de novo.
    public static final String VERSAO = MODELO + "/instrucao-2";

    private static final String INSTRUCAO =
            "Você classifica músicas. Responda SOMENTE com um objeto JSON, sem texto extra, "
            + "no formato {\"genero\": \"...\", \"vibe\": \"...\"}. "
            + "\"genero\" é o gênero amplo e mais conhecido da música, em poucas palavras. "
            + "Se não houver base para decidir o gênero (você não reconhece a música nem os artistas e não há pistas "
            + "no título ou no álbum), responda \"Desconhecido\" em genero, em vez de chutar. "
            + "Qualquer gênero do mundo é permitido. Prefira o gênero amplo a um subgênero muito específico "
            + "e escreva sempre pelo nome mais usual, com a mesma grafia (ex: \"Hip Hop\", nunca \"Hip-Hop\" ou \"Rap\"). "
            + "\"vibe\" é o clima da música em uma ou duas palavras (ex: Animada, Calma, Nostálgica). "
            + "Use todas as pistas recebidas: todos os artistas, o título e o nome do álbum "
            + "(coletâneas costumam ser de um único gênero). "
            + "Quando houver \"Medidas do áudio\", elas foram medidas na própria faixa e valem mais que o título "
            + "para decidir a vibe. valence (0 a 1) é o quanto a música soa positiva e alegre; "
            + "energy (0 a 1) é a intensidade; danceability (0 a 1) é o quanto é dançante. "
            + "Valence e energy altos indicam uma vibe animada ou festiva. "
            + "Valence baixo com energy alta indica uma vibe intensa, sombria ou agressiva. "
            + "Valence e energy baixos indicam uma vibe calma ou melancólica. "
            + "Valores no meio: decida também pelas pistas de texto. "
            + "Sem medidas, estime só pelas pistas de texto. "
            + "Responda sempre com a sua melhor estimativa e nunca use \"Incerta\".";

    private final HttpClient client = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .build();
    private final String apiKey;

    public ClassificadorClaude() {
        this.apiKey = System.getenv("ANTHROPIC_API_KEY");
        if (apiKey == null || apiKey.isBlank()) {
            throw new IllegalStateException(
                    "Variável de ambiente ANTHROPIC_API_KEY não encontrada. "
                    + "Defina a chave e abra um terminal novo.");
        }
    }

    @Override
    public Classificacao classificar(String artistas, String musica, String album, ReccoBeats.Medidas medidas)
            throws IOException, InterruptedException {
        String pedido = montarPedido(artistas, musica, album, medidas);

        JsonObject mensagem = new JsonObject();
        mensagem.addProperty("role", "user");
        mensagem.addProperty("content", pedido);
        JsonArray mensagens = new JsonArray();
        mensagens.add(mensagem);

        JsonObject corpo = new JsonObject();
        corpo.addProperty("model", MODELO);
        corpo.addProperty("max_tokens", 1000);
        corpo.addProperty("system", INSTRUCAO);
        corpo.add("messages", mensagens);

        HttpRequest requisicao = HttpRequest.newBuilder()
                .uri(URI.create(URL))
                .timeout(Duration.ofSeconds(30))
                .header("x-api-key", apiKey)
                .header("anthropic-version", "2023-06-01")
                .header("content-type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(corpo.toString()))
                .build();

        HttpResponse<String> resposta = client.send(requisicao, HttpResponse.BodyHandlers.ofString());

        if (resposta.statusCode() != 200) {
            throw new IOException("Erro da API (" + resposta.statusCode() + "): " + resposta.body());
        }
        // Com medidas medidas na faixa, a vibe é firme; sem elas, é só uma estimativa.
        String confianca = medidas != null ? "alta" : "baixa";
        return lerResposta(resposta.body(), confianca);
    }

    // Monta o texto enviado à IA. As medidas só entram quando existem.
    static String montarPedido(String artistas, String musica, String album, ReccoBeats.Medidas medidas) {
        String pedido = "Artistas: " + artistas + "\nMúsica: " + musica + "\nÁlbum: " + album;
        if (medidas != null) {
            pedido += "\nMedidas do áudio: " + medidas.paraPrompt();
        }
        return pedido;
    }

    // Extrai o texto da resposta da API e converte o JSON de classificação.
    static Classificacao lerResposta(String corpoDaResposta, String confianca) {
        JsonObject raiz = JsonParser.parseString(corpoDaResposta).getAsJsonObject();
        // A resposta traz uma lista de blocos. Procuramos o primeiro bloco do tipo "text".
        for (JsonElement bloco : raiz.getAsJsonArray("content")) {
            JsonObject objeto = bloco.getAsJsonObject();
            if (objeto.has("text")) {
                return converterTexto(objeto.get("text").getAsString(), confianca);
            }
        }
        throw new IllegalStateException("A resposta não trouxe texto. Resposta completa: " + corpoDaResposta);
    }

    // Aceita o JSON puro ou envolvido em ```json ... ``` (o modelo às vezes faz isso).
    static Classificacao converterTexto(String texto, String confianca) {
        String limpo = texto.trim();
        int inicio = limpo.indexOf('{');
        int fim = limpo.lastIndexOf('}');
        if (inicio < 0 || fim < inicio) {
            throw new IllegalArgumentException("Resposta sem JSON: " + texto);
        }
        JsonObject json = JsonParser.parseString(limpo.substring(inicio, fim + 1)).getAsJsonObject();
        return new Classificacao(json.get("genero").getAsString(), json.get("vibe").getAsString(), confianca);
    }
}

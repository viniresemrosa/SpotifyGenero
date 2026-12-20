import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

/**
 * Busca no ReccoBeats as medidas de uma faixa (valence, energy, danceability, tempo).
 * Serve de fonte de dados para a IA decidir a vibe com base em números, e não só no título.
 */
public class ReccoBeats {

    private static final String BASE = "https://api.reccobeats.com/v1";

    private final HttpClient client = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .build();

    /**
     * Devolve as medidas da faixa, ou null se o ReccoBeats não conhece essa faixa.
     */
    public Medidas buscar(String spotifyId) throws IOException, InterruptedException {
        // Passo 1: trocar o ID do Spotify pelo ID interno do ReccoBeats
        String respostaTrack = get(BASE + "/track?ids=" + spotifyId);
        JsonArray content = JsonParser.parseString(respostaTrack)
                .getAsJsonObject().getAsJsonArray("content");
        if (content == null || content.size() == 0) {
            return null;
        }
        String idInterno = content.get(0).getAsJsonObject().get("id").getAsString();

        // Passo 2: pedir as medidas dessa faixa
        String respostaFeatures = get(BASE + "/track/" + idInterno + "/audio-features");
        JsonObject f = JsonParser.parseString(respostaFeatures).getAsJsonObject();
        return new Medidas(
                numero(f, "valence"),
                numero(f, "energy"),
                numero(f, "danceability"),
                numero(f, "tempo"));
    }

    private static double numero(JsonObject obj, String campo) {
        return obj.has(campo) && !obj.get(campo).isJsonNull() ? obj.get(campo).getAsDouble() : Double.NaN;
    }

    private String get(String url) throws IOException, InterruptedException {
        for (int tentativa = 0; tentativa < 2; tentativa++) {
            HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                    .header("Accept", "application/json")
                    .timeout(Duration.ofSeconds(20))
                    .GET()
                    .build();
            HttpResponse<String> resp = client.send(req, HttpResponse.BodyHandlers.ofString());
            if (resp.statusCode() == 200) {
                return resp.body();
            }
            if (resp.statusCode() == 429 && tentativa == 0) {
                // Muitas chamadas seguidas: espera um pouco e tenta de novo uma vez
                Thread.sleep(2000);
                continue;
            }
            throw new IOException("ReccoBeats HTTP " + resp.statusCode() + " em " + url);
        }
        throw new IOException("ReccoBeats: falhou depois de tentar de novo");
    }

    /** As medidas de uma faixa. Valores de 0 a 1, menos o tempo (batidas por minuto). */
    public static final class Medidas {
        public final double valence;
        public final double energy;
        public final double danceability;
        public final double tempo;

        public Medidas(double valence, double energy, double danceability, double tempo) {
            this.valence = valence;
            this.energy = energy;
            this.danceability = danceability;
            this.tempo = tempo;
        }

        /** Texto enviado à IA. O tempo fica de fora porque veio impreciso nos testes. */
        public String paraPrompt() {
            return String.format(java.util.Locale.US,
                    "valence=%.2f, energy=%.2f, danceability=%.2f",
                    valence, energy, danceability);
        }

        @Override
        public String toString() {
            return String.format(java.util.Locale.US,
                    "valence=%.2f energy=%.2f dance=%.2f tempo=%.0f",
                    valence, energy, danceability, tempo);
        }
    }
}

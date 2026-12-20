import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

public class TesteReccoBeats {

    private static final String BASE = "https://api.reccobeats.com/v1";

    public static void main(String[] args) throws Exception {
        // ID do Spotify de "Bohemian Rhapsody" (Queen). Pode trocar por outro.
        if (args.length == 0) {
            varrerVarias();
            return;
        }
        String entrada = args[0];
        String spotifyId = limparId(entrada);
        System.out.println("ID usado: " + spotifyId);

        HttpClient client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .build();

        // Passo 1: descobrir o ID interno do ReccoBeats a partir do ID do Spotify
        String respostaTrack = get(client, BASE + "/track?ids=" + spotifyId);
        System.out.println("Resposta do passo 1 (busca da faixa):");
        System.out.println(respostaTrack);

        JsonArray content = JsonParser.parseString(respostaTrack)
                .getAsJsonObject().getAsJsonArray("content");
        if (content == null || content.size() == 0) {
            System.out.println("O ReccoBeats nao encontrou essa faixa.");
            return;
        }
        JsonObject faixa = content.get(0).getAsJsonObject();
        String idInterno = faixa.get("id").getAsString();
        System.out.println("\nID interno: " + idInterno);

        // Passo 2: pedir as features dessa faixa
        String respostaFeatures = get(client, BASE + "/track/" + idInterno + "/audio-features");
        System.out.println("\nResposta do passo 2 (features):");
        System.out.println(respostaFeatures);

        JsonObject f = JsonParser.parseString(respostaFeatures).getAsJsonObject();
        System.out.println("\nResumo -> valence=" + f.get("valence")
                + " energy=" + f.get("energy")
                + " danceability=" + f.get("danceability")
                + " tempo=" + f.get("tempo"));
    }

    // Sem argumento: testa varias musicas e mostra so se o ReccoBeats achou ou nao
    private static void varrerVarias() throws Exception {
        String[][] faixas = {
            {"Blinding Lights (The Weeknd)", "0VjIjW4GlUZAMYd2vXMi3b"},
            {"Shape of You (Ed Sheeran)", "7qiZfU4dY1lWllzX7mPBI3"},
            {"Bohemian Rhapsody (Queen)", "7tFiyTwD0nx5a1eklYtX2J"},
            {"Sua musica (a do seu teste)", "2gLUZtZN1gfercLP9guft3"}
        };
        HttpClient client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .build();
        for (String[] f : faixas) {
            try {
                String resp = get(client, BASE + "/track?ids=" + f[1]);
                JsonArray content = JsonParser.parseString(resp)
                        .getAsJsonObject().getAsJsonArray("content");
                int n = content == null ? 0 : content.size();
                System.out.println(f[0] + " -> " + n + " resultado(s)");
            } catch (Exception e) {
                System.out.println(f[0] + " -> erro: " + e.getMessage());
            }
        }
    }

    // Aceita o link inteiro ou so o ID: remove tudo ate "/track/" e tudo depois do "?"
    private static String limparId(String texto) {
        String id = texto.trim();
        int posTrack = id.indexOf("/track/");
        if (posTrack >= 0) {
            id = id.substring(posTrack + "/track/".length());
        }
        int posInterrogacao = id.indexOf('?');
        if (posInterrogacao >= 0) {
            id = id.substring(0, posInterrogacao);
        }
        return id;
    }

    private static String get(HttpClient client, String url) throws Exception {
        HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                .header("Accept", "application/json")
                .timeout(Duration.ofSeconds(20))
                .GET()
                .build();
        HttpResponse<String> resp = client.send(req, HttpResponse.BodyHandlers.ofString());
        if (resp.statusCode() != 200) {
            throw new IllegalStateException("HTTP " + resp.statusCode() + " em " + url
                    + "\nCorpo: " + resp.body());
        }
        return resp.body();
    }
}

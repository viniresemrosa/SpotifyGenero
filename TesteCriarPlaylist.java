import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

/**
 * Teste de escrita no Spotify: cria UMA playlist privada de teste e adiciona UMA música a ela.
 * Serve para descobrir se o seu app (em modo de desenvolvimento) pode criar playlists.
 * Depois do teste, apague a playlist "TESTE SpotifyGenero (pode apagar)" pelo app do Spotify.
 *
 * Uso: java -cp ".;lib/gson-2.14.0.jar" TesteCriarPlaylist [ID_DE_UMA_MUSICA]
 */
public class TesteCriarPlaylist {

    private static final HttpClient CLIENT = HttpClient.newHttpClient();

    public static void main(String[] args) throws Exception {
        String clientId = System.getenv("SPOTIFY_CLIENT_ID");
        String clientSecret = System.getenv("SPOTIFY_CLIENT_SECRET");
        if (clientId == null || clientId.isBlank() || clientSecret == null || clientSecret.isBlank()) {
            System.out.println("Defina as variáveis SPOTIFY_CLIENT_ID e SPOTIFY_CLIENT_SECRET e abra um terminal novo.");
            return;
        }
        // Se você passar um ID de música, usa esse. Senão, usa uma música conhecida.
        String idMusica = args.length > 0 ? limparId(args[0]) : "0VjIjW4GlUZAMYd2vXMi3b";

        String token = SpotifyAuth.obterToken(clientId, clientSecret,
                "playlist-read-private", "playlist-modify-private", "playlist-modify-public");
        System.out.println("Login feito.\n");

        // Passo 1: criar a playlist privada de teste
        JsonObject corpoCriar = new JsonObject();
        corpoCriar.addProperty("name", "TESTE SpotifyGenero (pode apagar)");
        corpoCriar.addProperty("description", "Criada pelo teste do projeto SpotifyGenero.");
        corpoCriar.addProperty("public", false);

        HttpResponse<String> criar = enviar("POST", "https://api.spotify.com/v1/me/playlists", token, corpoCriar.toString());
        System.out.println("Passo 1 - criar playlist: HTTP " + criar.statusCode());
        if (criar.statusCode() != 200 && criar.statusCode() != 201) {
            System.out.println("ERRO ao criar. Resposta do Spotify:\n" + criar.body());
            return;
        }
        String idPlaylist = JsonParser.parseString(criar.body()).getAsJsonObject().get("id").getAsString();
        System.out.println("OK. Playlist criada com o nome: TESTE SpotifyGenero (pode apagar)\n");

        // Passo 2: adicionar uma música a ela
        JsonArray uris = new JsonArray();
        uris.add("spotify:track:" + idMusica);
        JsonObject corpoAdicionar = new JsonObject();
        corpoAdicionar.add("uris", uris);

        HttpResponse<String> adicionar = enviar("POST",
                "https://api.spotify.com/v1/playlists/" + idPlaylist + "/items", token, corpoAdicionar.toString());
        System.out.println("Passo 2 - adicionar música: HTTP " + adicionar.statusCode());
        if (adicionar.statusCode() != 200 && adicionar.statusCode() != 201) {
            System.out.println("ERRO ao adicionar. Resposta do Spotify:\n" + adicionar.body());
            return;
        }
        System.out.println("OK. Música adicionada.\n");
        System.out.println("Teste concluído. Confira no Spotify e depois apague a playlist de teste.");
    }

    private static HttpResponse<String> enviar(String metodo, String url, String token, String corpo) throws Exception {
        HttpRequest requisicao = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .header("Authorization", "Bearer " + token)
                .header("Content-Type", "application/json")
                .method(metodo, HttpRequest.BodyPublishers.ofString(corpo))
                .build();
        return CLIENT.send(requisicao, HttpResponse.BodyHandlers.ofString());
    }

    // Aceita o link inteiro da música ou só o ID.
    private static String limparId(String texto) {
        String id = texto.trim();
        int pos = id.indexOf("/track/");
        if (pos >= 0) {
            id = id.substring(pos + "/track/".length());
        }
        int interrogacao = id.indexOf('?');
        return interrogacao >= 0 ? id.substring(0, interrogacao) : id;
    }
}

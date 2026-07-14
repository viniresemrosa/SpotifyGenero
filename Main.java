import com.sun.net.httpserver.HttpServer;
import java.awt.Desktop;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Base64;
import java.util.Scanner;
import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonArray;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;


public class Main {
    static final HttpClient client = HttpClient.newHttpClient();
    static final Gson gson = new Gson();
    public static void main(String[] args) {
        
        String url = "https://accounts.spotify.com/authorize?client_id=c98b4a6ea2a946ab9d18eb13cdb5448f&response_type=code&redirect_uri=http://127.0.0.1:8888/callback&scope=playlist-modify-public+playlist-modify-private+playlist-read-private";
        try {
            Desktop.getDesktop().browse(new URI(url));
        } catch (IOException | URISyntaxException e) {
            System.out.println("Url dando erro " +e);
        }
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress(8888), 0);
            
            server.createContext("/callback", exchange -> {
            String query = exchange.getRequestURI().getQuery();
            String code = query.substring(5);
            System.out.println("Código capturado: " + code);
            String resposta = "Autorizado! Pode fechar essa aba.";
            exchange.sendResponseHeaders(200, resposta.length());
            exchange.getResponseBody().write(resposta.getBytes());
            exchange.getResponseBody().close();
            // 1. Montar as credenciais em Base64
            String clientId = ""SEU_CLIENT_ID_AQUI"";
            String clientSecret = ""SEU_CLIENT_SECRET_AQUI"";
            try {
                Scanner scanner= new Scanner(System.in);
                String credenciais = clientId + ":" + clientSecret;
                String credenciaisBase64 = Base64.getEncoder().encodeToString(credenciais.getBytes());

            // 2. Montar o corpo da requisição
            String body = "grant_type=authorization_code" +
                        "&code=" + code +
                        "&redirect_uri=http://127.0.0.1:8888/callback";

            // 3. Montar a requisição POST
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create("https://accounts.spotify.com/api/token"))
                    .header("Content-Type", "application/x-www-form-urlencoded")
                    .header("Authorization", "Basic " + credenciaisBase64)
                    .POST(HttpRequest.BodyPublishers.ofString(body))
                    .build();

            // 4. Enviar e pegar a resposta
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());

            System.out.println(response.body());
            JsonObject jsonResposta = gson.fromJson(response.body(), JsonObject.class);
            String accessToken = jsonResposta.get("access_token").getAsString();
            System.out.println("Informe o link da playlist");
            String link = scanner.nextLine();

            int fim;
            if (link.indexOf("?") == -1) {
                fim = link.length();
            } else {
                fim = link.indexOf("?");
            }
            String id = link.substring(link.indexOf("/playlist/") + 10, fim);
            HttpRequest requestPlaylist = HttpRequest.newBuilder()
            .uri(URI.create("https://api.spotify.com/v1/playlists/" + id + "/items"))
            .header("Authorization", "Bearer " + accessToken)
            .GET()
            .build();

            HttpResponse<String> responsePlaylist = client.send(requestPlaylist, HttpResponse.BodyHandlers.ofString());

            System.out.println(responsePlaylist.body());
            JsonObject jsonPlaylist = gson.fromJson(responsePlaylist.body(), JsonObject.class);
            JsonArray items = jsonPlaylist.getAsJsonArray("items");

        for (int i = 0; i < items.size(); i++) {
            JsonObject item = items.get(i).getAsJsonObject();
            JsonObject track = item.getAsJsonObject("item");
            String nomeMusica = track.get("name").getAsString();
            
            JsonArray artistas = track.getAsJsonArray("artists");
            JsonObject primeiroArtista = artistas.get(0).getAsJsonObject();
            String nomeArtista = primeiroArtista.get("name").getAsString();
            String idArtista = primeiroArtista.get("id").getAsString();  // ← nova linha

            String genero = buscarGeneroArtista(idArtista, accessToken);  // ← passa o ID, não o nome
            System.out.println(nomeMusica + " - " + nomeArtista + " [" + genero + "]");

        }
            System.out.println("ID extraído: " + id);

            } catch (IOException | InterruptedException e) {
            System.out.println("Erro ao trocar codigo por token"+ e.getMessage());
        }

            
            
});
            server.start();
        }
        catch (IOException e) {
    }

}
static String buscarGeneroArtista(String artistId, String accessToken) throws IOException, InterruptedException {
    HttpRequest requestArtista = HttpRequest.newBuilder()
            .uri(URI.create("https://api.spotify.com/v1/artists/" + artistId))
            .header("Authorization", "Bearer " + accessToken)
            .GET()
            .build();

    HttpResponse<String> responseArtista = client.send(requestArtista, HttpResponse.BodyHandlers.ofString());
    JsonObject artista = gson.fromJson(responseArtista.body(), JsonObject.class);

    if (artista.has("error")) {
        return "Erro ao buscar artista";
    }

    JsonArray generos = artista.getAsJsonArray("genres");
    if (generos == null || generos.size() == 0) {
        return "Sem gênero definido";
    }
    return generos.get(0).getAsString();
}
}

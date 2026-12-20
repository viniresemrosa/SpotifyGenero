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

        // As credenciais ficam em variáveis de ambiente, nunca dentro do código.
        String clientId = System.getenv("SPOTIFY_CLIENT_ID");
        String clientSecret = System.getenv("SPOTIFY_CLIENT_SECRET");
        if (clientId == null || clientId.isBlank() || clientSecret == null || clientSecret.isBlank()) {
            System.out.println("Defina as variáveis SPOTIFY_CLIENT_ID e SPOTIFY_CLIENT_SECRET e abra um terminal novo.");
            return;
        }

        // Classificador de gênero e vibe (usa a chave ANTHROPIC_API_KEY).
        ClassificadorDeMusica classificador = new ClassificadorClaude();

        String url = "https://accounts.spotify.com/authorize?client_id=" + clientId + "&response_type=code&redirect_uri=http://127.0.0.1:8888/callback&scope=playlist-modify-public+playlist-modify-private+playlist-read-private";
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

            JsonObject jsonPlaylist = gson.fromJson(responsePlaylist.body(), JsonObject.class);
            JsonArray items = jsonPlaylist.getAsJsonArray("items");

        ReccoBeats reccoBeats = new ReccoBeats();
        CacheClassificacoes cache = new CacheClassificacoes(
                java.nio.file.Path.of("cache-classificacoes.json"), ClassificadorClaude.VERSAO);
        System.out.println("Cache: " + cache.tamanho() + " música(s) já classificada(s).");
        int comMedidas = 0;
        int doCache = 0;
        int chamadasIA = 0;
        for (int i = 0; i < items.size(); i++) {
            JsonObject item = items.get(i).getAsJsonObject();
            JsonObject track = item.getAsJsonObject("item");
            String nomeMusica = track.get("name").getAsString();
            
            JsonArray artistas = track.getAsJsonArray("artists");
            JsonObject primeiroArtista = artistas.get(0).getAsJsonObject();
            String nomeArtista = primeiroArtista.get("name").getAsString();

            // Pistas extras para a IA: todos os artistas da faixa e o nome do álbum.
            StringBuilder todosArtistas = new StringBuilder();
            for (int a = 0; a < artistas.size(); a++) {
                if (a > 0) {
                    todosArtistas.append(", ");
                }
                todosArtistas.append(artistas.get(a).getAsJsonObject().get("name").getAsString());
            }
            String nomeAlbum = track.getAsJsonObject("album").get("name").getAsString();

            // ID da faixa no Spotify. Arquivos locais da playlist não têm ID.
            String idFaixa = null;
            try {
                idFaixa = track.get("id").getAsString();
            } catch (Exception e) {
                idFaixa = null;
            }
            CacheClassificacoes.Entrada guardada = idFaixa == null ? null : cache.buscar(idFaixa);

            String resultado;
            String textoMedidas;
            String avisos = "";

            if (guardada != null && guardada.classificacao.confianca.equals("alta")) {
                // Já classificada com medidas: reaproveita, sem chamar ReccoBeats nem a IA.
                resultado = guardada.classificacao.toString();
                textoMedidas = guardada.medidas == null ? "sem medidas" : guardada.medidas;
                avisos = " (do cache)";
                doCache++;
                if (guardada.medidas != null) {
                    comMedidas++;
                }
            } else {
                // 1) Medidas reais da faixa (ReccoBeats). Se não houver, segue sem elas.
                ReccoBeats.Medidas medidas = null;
                try {
                    medidas = idFaixa == null ? null : reccoBeats.buscar(idFaixa);
                    if (medidas != null) {
                        comMedidas++;
                    }
                } catch (Exception e) {
                    avisos = " (erro no ReccoBeats: " + e.getMessage() + ")";
                }
                textoMedidas = medidas == null ? "sem medidas" : medidas.toString();

                if (guardada != null && medidas == null) {
                    // Já estava guardada sem medidas e continua sem: nada de novo para a IA usar.
                    resultado = guardada.classificacao.toString();
                    avisos += " (do cache)";
                    doCache++;
                } else {
                    // 2) O Spotify parou de informar o gênero, então quem classifica é a IA,
                    //    usando as pistas de texto e, quando existem, as medidas.
                    try {
                        Classificacao nova = classificador.classificar(
                                todosArtistas.toString(), nomeMusica, nomeAlbum, medidas);
                        chamadasIA++;
                        resultado = nova.toString();
                        if (idFaixa != null) {
                            cache.guardar(idFaixa, new CacheClassificacoes.Entrada(
                                    nova, medidas == null ? null : medidas.toString()));
                        }
                    } catch (Exception e) {
                        resultado = "não classificada: " + e.getMessage();
                    }
                }
            }

            System.out.println(nomeMusica + " - " + nomeArtista + " [" + resultado + "] {" + textoMedidas + "}" + avisos);

        }
        System.out.println("ReccoBeats tinha dados de " + comMedidas + " de " + items.size() + " músicas.");
        System.out.println("Vieram do cache: " + doCache + ". Chamadas à IA nesta rodada: " + chamadasIA + ".");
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

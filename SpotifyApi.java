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
import java.util.ArrayList;
import java.util.List;

/**
 * Conversa com o Spotify: lê seu perfil, suas playlists e as músicas de cada playlist e,
 * quando você confirma, cria playlists e ADICIONA músicas a elas.
 * Este programa nunca remove músicas nem apaga playlists.
 */
public class SpotifyApi {

    private static final String BASE = "https://api.spotify.com/v1";

    private final HttpClient client = HttpClient.newHttpClient();
    private final String token;
    private int puladas;

    public SpotifyApi(String token) {
        this.token = token;
    }

    /** Quantas entradas da última playlist lida foram ignoradas (arquivos locais, podcasts, indisponíveis). */
    public int puladas() {
        return puladas;
    }

    public String meuId() throws IOException, InterruptedException {
        return get(BASE + "/me").get("id").getAsString();
    }

    public List<PlaylistInfo> listarPlaylists(String meuId) throws IOException, InterruptedException {
        List<PlaylistInfo> lista = new ArrayList<>();
        String url = BASE + "/me/playlists?limit=50";
        while (url != null) {
            JsonObject pagina = get(url);
            for (JsonElement el : pagina.getAsJsonArray("items")) {
                PlaylistInfo p = lerPlaylist(el, meuId);
                if (p != null) {
                    lista.add(p);
                }
            }
            url = proximaPagina(pagina);
        }
        return lista;
    }

    public List<Faixa> listarFaixas(String idPlaylist) throws IOException, InterruptedException {
        List<Faixa> lista = new ArrayList<>();
        puladas = 0;
        String url = BASE + "/playlists/" + idPlaylist + "/items?limit=50";
        while (url != null) {
            JsonObject pagina = get(url);
            JsonArray itens = pagina.getAsJsonArray("items");
            if (itens != null) {
                for (JsonElement el : itens) {
                    Faixa f = lerFaixa(el);
                    if (f == null) {
                        puladas++;
                    } else {
                        lista.add(f);
                    }
                }
            }
            url = proximaPagina(pagina);
        }
        return lista;
    }

    // ---- Leitura do JSON (separada da rede para poder testar sem internet) ----

    static PlaylistInfo lerPlaylist(JsonElement el, String meuId) {
        if (el == null || !el.isJsonObject()) {
            return null;
        }
        JsonObject p = el.getAsJsonObject();
        String id = texto(p, "id", null);
        if (id == null) {
            return null;
        }
        String dono = p.has("owner") && p.get("owner").isJsonObject()
                ? texto(p.getAsJsonObject("owner"), "id", "") : "";
        int total = -1;
        // Desde fevereiro de 2026 o campo se chama "items"; "tracks" é o nome antigo.
        for (String campo : new String[] {"items", "tracks"}) {
            if (p.has(campo) && p.get(campo).isJsonObject() && p.getAsJsonObject(campo).has("total")) {
                total = p.getAsJsonObject(campo).get("total").getAsInt();
                break;
            }
        }
        return new PlaylistInfo(id, texto(p, "name", "(sem nome)"), total, dono.equals(meuId));
    }

    static Faixa lerFaixa(JsonElement el) {
        if (el == null || !el.isJsonObject()) {
            return null;
        }
        JsonObject envoltorio = el.getAsJsonObject();
        // O campo novo é "item"; "track" é o nome antigo.
        JsonElement conteudo = envoltorio.has("item") ? envoltorio.get("item") : envoltorio.get("track");
        if (conteudo == null || !conteudo.isJsonObject()) {
            return null;
        }
        JsonObject t = conteudo.getAsJsonObject();
        if (!"track".equals(texto(t, "type", "track"))) {
            return null; // podcast, por exemplo
        }
        if (t.has("is_local") && !t.get("is_local").isJsonNull() && t.get("is_local").getAsBoolean()) {
            return null; // arquivo local, sem ID no Spotify
        }
        String id = texto(t, "id", null);
        if (id == null) {
            return null;
        }
        StringBuilder artistas = new StringBuilder();
        if (t.has("artists") && t.get("artists").isJsonArray()) {
            for (JsonElement a : t.getAsJsonArray("artists")) {
                if (a.isJsonObject()) {
                    if (artistas.length() > 0) {
                        artistas.append(", ");
                    }
                    artistas.append(texto(a.getAsJsonObject(), "name", ""));
                }
            }
        }
        String album = t.has("album") && t.get("album").isJsonObject()
                ? texto(t.getAsJsonObject("album"), "name", "") : "";
        return new Faixa(id, texto(t, "name", "(sem nome)"), artistas.toString(), album);
    }

    private static String texto(JsonObject obj, String campo, String padrao) {
        if (obj.has(campo) && !obj.get(campo).isJsonNull()) {
            return obj.get(campo).getAsString();
        }
        return padrao;
    }

    private static String proximaPagina(JsonObject pagina) {
        return pagina.has("next") && !pagina.get("next").isJsonNull() ? pagina.get("next").getAsString() : null;
    }


    // ---- Escrita (só criar e adicionar) ----

    /** Cria uma playlist privada e devolve o ID dela. */
    public String criarPlaylist(String nome) throws IOException, InterruptedException {
        JsonObject corpo = new JsonObject();
        corpo.addProperty("name", nome);
        corpo.addProperty("description", "Criada pelo Bardfy 4 u.");
        corpo.addProperty("public", false);
        return post(BASE + "/me/playlists", corpo).get("id").getAsString();
    }

    /** Adiciona músicas ao fim da playlist, no máximo 100 por chamada (limite do Spotify). */
    public void adicionarFaixas(String idPlaylist, List<String> idsFaixas) throws IOException, InterruptedException {
        for (int inicio = 0; inicio < idsFaixas.size(); inicio += 100) {
            JsonArray uris = new JsonArray();
            for (String id : idsFaixas.subList(inicio, Math.min(inicio + 100, idsFaixas.size()))) {
                uris.add("spotify:track:" + id);
            }
            JsonObject corpo = new JsonObject();
            corpo.add("uris", uris);
            post(BASE + "/playlists/" + idPlaylist + "/items", corpo);
        }
    }

    private JsonObject post(String url, JsonObject corpo) throws IOException, InterruptedException {
        for (int tentativa = 0; tentativa < 4; tentativa++) {
            HttpRequest requisicao = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .timeout(Duration.ofSeconds(30))
                    .header("Authorization", "Bearer " + token)
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(corpo.toString()))
                    .build();
            HttpResponse<String> resposta = client.send(requisicao, HttpResponse.BodyHandlers.ofString());
            if (resposta.statusCode() == 200 || resposta.statusCode() == 201) {
                return JsonParser.parseString(resposta.body()).getAsJsonObject();
            }
            if (resposta.statusCode() == 429) {
                long segundos = resposta.headers().firstValue("Retry-After").map(Long::parseLong).orElse(2L);
                Thread.sleep(Math.min(segundos, 30) * 1000);
                continue;
            }
            throw new IOException("Spotify respondeu HTTP " + resposta.statusCode() + " ao escrever: " + resposta.body());
        }
        throw new IOException("O Spotify limitou as chamadas. Tente de novo em alguns minutos.");
    }

    // ---- Rede ----

    private JsonObject get(String url) throws IOException, InterruptedException {
        for (int tentativa = 0; tentativa < 4; tentativa++) {
            HttpRequest requisicao = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .timeout(Duration.ofSeconds(30))
                    .header("Authorization", "Bearer " + token)
                    .GET()
                    .build();
            HttpResponse<String> resposta = client.send(requisicao, HttpResponse.BodyHandlers.ofString());
            if (resposta.statusCode() == 200) {
                return JsonParser.parseString(resposta.body()).getAsJsonObject();
            }
            if (resposta.statusCode() == 429) {
                // Muitas chamadas seguidas: o Spotify diz quantos segundos esperar.
                long segundos = resposta.headers().firstValue("Retry-After").map(Long::parseLong).orElse(2L);
                Thread.sleep(Math.min(segundos, 30) * 1000);
                continue;
            }
            throw new IOException("Spotify respondeu HTTP " + resposta.statusCode() + " em " + url
                    + ": " + resposta.body());
        }
        throw new IOException("O Spotify limitou as chamadas. Tente de novo em alguns minutos.");
    }
}

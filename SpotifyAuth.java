import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpServer;

import java.awt.Desktop;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/**
 * Login no Spotify (Authorization Code Flow), reutilizável por qualquer parte do programa.
 * Abre o navegador, espera o Spotify devolver o código no endereço local e troca o código por um token.
 * O token é devolvido para quem chamou e nunca é impresso.
 */
public class SpotifyAuth {

    private static final String REDIRECT_URI = "http://127.0.0.1:8888/callback";
    private static final HttpClient CLIENT = HttpClient.newHttpClient();

    public static String obterToken(String clientId, String clientSecret, String... escopos) throws Exception {
        CompletableFuture<Map<String, String>> retorno = new CompletableFuture<>();

        HttpServer servidor = HttpServer.create(new InetSocketAddress("127.0.0.1", 8888), 0);
        servidor.createContext("/callback", exchange -> {
            Map<String, String> params = lerQuery(exchange.getRequestURI().getRawQuery());
            String mensagem = params.containsKey("code")
                    ? "Autorizado! Pode fechar essa aba."
                    : "Autorização não concluída. Pode fechar essa aba.";
            byte[] bytes = mensagem.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "text/plain; charset=utf-8");
            exchange.sendResponseHeaders(200, bytes.length);
            try (var saida = exchange.getResponseBody()) {
                saida.write(bytes);
            }
            retorno.complete(params);
        });
        servidor.start();

        try {
            String url = "https://accounts.spotify.com/authorize"
                    + "?client_id=" + codificar(clientId)
                    + "&response_type=code"
                    + "&redirect_uri=" + codificar(REDIRECT_URI)
                    + "&scope=" + codificar(String.join(" ", escopos));
            System.out.println("Abrindo o navegador para o login no Spotify...");
            Desktop.getDesktop().browse(new URI(url));

            // Espera até 3 minutos pelo seu login no navegador.
            Map<String, String> params = retorno.get(3, TimeUnit.MINUTES);
            if (!params.containsKey("code")) {
                throw new IllegalStateException("Login não autorizado: " + params.getOrDefault("error", "sem código"));
            }
            return trocarCodigoPorToken(clientId, clientSecret, params.get("code"));
        } finally {
            servidor.stop(0);
        }
    }

    private static String trocarCodigoPorToken(String clientId, String clientSecret, String codigo)
            throws IOException, InterruptedException {
        String credenciais = Base64.getEncoder()
                .encodeToString((clientId + ":" + clientSecret).getBytes(StandardCharsets.UTF_8));
        String corpo = "grant_type=authorization_code"
                + "&code=" + codificar(codigo)
                + "&redirect_uri=" + codificar(REDIRECT_URI);

        HttpRequest requisicao = HttpRequest.newBuilder()
                .uri(URI.create("https://accounts.spotify.com/api/token"))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .header("Authorization", "Basic " + credenciais)
                .POST(HttpRequest.BodyPublishers.ofString(corpo))
                .build();
        HttpResponse<String> resposta = CLIENT.send(requisicao, HttpResponse.BodyHandlers.ofString());

        if (resposta.statusCode() != 200) {
            // Respostas de erro não trazem token, então é seguro mostrar o corpo.
            throw new IllegalStateException("O Spotify recusou a troca do código (HTTP "
                    + resposta.statusCode() + "): " + resposta.body());
        }
        JsonObject json = JsonParser.parseString(resposta.body()).getAsJsonObject();
        return json.get("access_token").getAsString();
    }

    // Transforma "code=abc&state=x" em um mapa {code=abc, state=x}.
    static Map<String, String> lerQuery(String query) {
        Map<String, String> mapa = new HashMap<>();
        if (query == null || query.isEmpty()) {
            return mapa;
        }
        for (String par : query.split("&")) {
            int igual = par.indexOf('=');
            String chave = igual < 0 ? par : par.substring(0, igual);
            String valor = igual < 0 ? "" : par.substring(igual + 1);
            mapa.put(URLDecoder.decode(chave, StandardCharsets.UTF_8),
                    URLDecoder.decode(valor, StandardCharsets.UTF_8));
        }
        return mapa;
    }

    private static String codificar(String texto) {
        return URLEncoder.encode(texto, StandardCharsets.UTF_8);
    }
}

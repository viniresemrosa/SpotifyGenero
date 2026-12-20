import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Testes offline do servidor e da criação de playlists, com um Spotify de mentira. Uso: java -cp ".;lib/gson-2.14.0.jar" TesteServidor */
public class TesteServidor {

    static int ok = 0, falhas = 0;

    static void confere(boolean condicao, String nome) {
        if (condicao) { ok++; } else { falhas++; System.out.println("FALHOU: " + nome); }
    }

    /** Spotify de mentira: guarda tudo na memória e registra as escritas. */
    static class SpotifyFalso extends SpotifyApi {
        final List<PlaylistInfo> contas = new ArrayList<>();
        final Map<String, List<Faixa>> conteudo = new LinkedHashMap<>();
        final List<String> criadas = new ArrayList<>();
        int adicoes = 0;

        SpotifyFalso() { super("token-falso"); }
        @Override public String meuId() { return "eu"; }
        @Override public List<PlaylistInfo> listarPlaylists(String meuId) { return new ArrayList<>(contas); }
        @Override public List<Faixa> listarFaixas(String id) { return new ArrayList<>(conteudo.getOrDefault(id, List.of())); }
        @Override public String criarPlaylist(String nome) {
            String id = "nova" + criadas.size();
            criadas.add(nome);
            contas.add(new PlaylistInfo(id, nome, 0, true));
            conteudo.put(id, new ArrayList<>());
            return id;
        }
        @Override public void adicionarFaixas(String id, List<String> ids) {
            adicoes += ids.size();
            for (String x : ids) { conteudo.get(id).add(new Faixa(x, x, "a", "b")); }
        }
    }

    static JsonElement chamar(HttpClient c, String metodo, String caminho, String corpo, String host) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + ServidorWeb.PORTA + caminho));
        if (metodo.equals("POST")) {
            b.header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(corpo));
        } else { b.GET(); }
        HttpResponse<String> r = c.send(b.build(), HttpResponse.BodyHandlers.ofString());
        return JsonParser.parseString("{\"status\":" + r.statusCode() + ",\"corpo\":" + (r.body().isBlank() ? "null" : r.body()) + "}");
    }

    public static void main(String[] args) {
        try {
            executar();
        } catch (Throwable e) {
            e.printStackTrace();
            System.exit(2);
        }
    }

    static void executar() throws Exception {
        // --- regras puras ---
        confere(ServidorWeb.hostPermitido("127.0.0.1:" + ServidorWeb.PORTA), "host local aceito");
        confere(ServidorWeb.hostPermitido("localhost:" + ServidorWeb.PORTA), "localhost aceito");
        confere(!ServidorWeb.hostPermitido("evil.com:" + ServidorWeb.PORTA), "outro host recusado");
        confere(!ServidorWeb.hostPermitido(null), "sem host recusado");
        JsonObject m = ServidorWeb.lerMedidas("valence=0.50 energy=0.80 dance=0.60 tempo=120");
        confere(m != null && m.get("energy").getAsDouble() == 0.80 && m.get("danceability").getAsDouble() == 0.60, "lê medidas");
        confere(ServidorWeb.lerMedidas("valence=NaN energy=0.8") == null, "NaN descarta medidas");
        confere(ServidorWeb.lerMedidas(null) == null, "sem medidas");

        confere(PlanoPlaylists.criadaPeloPrograma("Gênero: Funk") && PlanoPlaylists.criadaPeloPrograma("genero: funk")
                && PlanoPlaylists.criadaPeloPrograma("VIBE: Calma") && PlanoPlaylists.criadaPeloPrograma("Não categorizadas"), "reconhece nomes do programa");
        confere(!PlanoPlaylists.criadaPeloPrograma("Gêneros favoritos") && !PlanoPlaylists.criadaPeloPrograma("Vibes de verão"), "não esconde playlists comuns");

        // --- servidor completo com Spotify de mentira ---
        Path pastaCache = Files.createTempDirectory("bardfy");
        SpotifyFalso spotify = new SpotifyFalso();
        spotify.contas.add(new PlaylistInfo("p1", "Mistura", 8, true));
        spotify.contas.add(new PlaylistInfo("alheia", "De outra pessoa", 5, false));
        spotify.contas.add(new PlaylistInfo("v1", "Vibe: Calma", 3, true));
        spotify.contas.add(new PlaylistInfo("g1", "gênero: funk", 1, true)); // já existe, com grafia diferente
        List<Faixa> mistura = new ArrayList<>();
        for (int i = 0; i < 8; i++) { mistura.add(new Faixa("t" + i, "Musica " + i, "Artista " + i + ", Outro", "Album")); }
        spotify.conteudo.put("p1", mistura);
        spotify.conteudo.put("v1", new ArrayList<>());
        spotify.conteudo.put("g1", new ArrayList<>(List.of(new Faixa("t0", "Musica 0", "Artista 0", "Album"))));

        ClassificadorDeMusica falso = (artistas, musica, album, medidas) ->
                musica.equals("Musica 7") ? new Classificacao("Desconhecido", "Calma", "baixa")
                        : new Classificacao("Funk", i(musica) % 2 == 0 ? "Intensa" : "Calma", "baixa");
        ReccoBeats semMedidas = new ReccoBeats() {
            @Override public Medidas buscar(String id) { return null; }
        };
        ServicoClassificacao servico = new ServicoClassificacao(falso, semMedidas,
                new CacheClassificacoes(pastaCache.resolve("cache.json"), "teste"));
        new ServidorWeb(spotify, "eu", servico, new RegistroRevisoes(pastaCache.resolve("rev.json"))).iniciar();
        HttpClient c = HttpClient.newHttpClient();

        confere(chamar(c, "GET", "/api/ping", null, null).getAsJsonObject().getAsJsonObject("corpo").get("programa").getAsString().equals("bardfy"), "ping");
        JsonArray pl = chamar(c, "GET", "/api/playlists", null, null).getAsJsonObject().getAsJsonArray("corpo");
        confere(pl.size() == 2 && !pl.toString().contains("Gênero") && !pl.toString().contains("Vibe"), "playlists criadas pelo programa ficam ocultas");
        confere(pl.size() == 2 && !pl.get(1).getAsJsonObject().get("selectable").getAsBoolean(), "playlist de outra pessoa trancada");
        JsonObject resumo = chamar(c, "POST", "/api/selecao", "{\"ids\":[\"p1\"]}", null).getAsJsonObject().getAsJsonObject("corpo");
        confere(resumo.get("unique").getAsInt() == 8 && resumo.get("newSongs").getAsInt() == 8, "resumo da seleção");
        confere(chamar(c, "POST", "/api/selecao", "{\"ids\":[\"alheia\"]}", null).getAsJsonObject().get("status").getAsInt() == 400, "recusa playlist alheia");

        chamar(c, "POST", "/api/iniciar", "{\"ids\":[\"p1\"]}", null);
        JsonObject st = null;
        for (int i = 0; i < 100; i++) {
            st = chamar(c, "GET", "/api/status", null, null).getAsJsonObject().getAsJsonObject("corpo");
            if (st.get("state").getAsString().equals("completed")) { break; }
            Thread.sleep(50);
        }
        confere(st.get("state").getAsString().equals("completed") && st.getAsJsonArray("rows").size() == 8, "classificação termina com 8 linhas");
        confere(st.getAsJsonObject("counts").get("ai").getAsInt() == 8, "contou 8 pela IA");

        JsonArray depois = chamar(c, "GET", "/api/playlists", null, null).getAsJsonObject().getAsJsonArray("corpo");
        JsonObject mistura1 = depois.get(0).getAsJsonObject();
        confere(mistura1.has("review") && !mistura1.getAsJsonObject("review").get("changed").getAsBoolean(), "playlist marcada como revisada, sem mudança");
        confere(!depois.get(1).getAsJsonObject().has("review"), "playlist não revisada fica sem marca");
        spotify.contas.set(0, new PlaylistInfo("p1", "Mistura", 11, true));
        JsonObject mudada = chamar(c, "GET", "/api/playlists", null, null).getAsJsonObject().getAsJsonArray("corpo").get(0).getAsJsonObject();
        confere(mudada.getAsJsonObject("review").get("changed").getAsBoolean() && mudada.getAsJsonObject("review").get("was").getAsInt() == 8, "detecta que a playlist mudou");
        spotify.contas.set(0, new PlaylistInfo("p1", "Mistura", 8, true));

        JsonObject res = chamar(c, "GET", "/api/resultados", null, null).getAsJsonObject().getAsJsonObject("corpo");
        confere(res.getAsJsonObject("groups").getAsJsonArray("uncategorized").get(0).getAsJsonObject().getAsJsonArray("tracks").size() == 1, "1 não categorizada");

        JsonArray previa = chamar(c, "GET", "/api/previa", null, null).getAsJsonObject().getAsJsonArray("corpo");
        JsonObject funk = null;
        for (JsonElement e : previa) { if (e.getAsJsonObject().get("name").getAsString().equals("Gênero: Funk")) { funk = e.getAsJsonObject(); } }
        confere(funk != null && funk.get("exists").getAsBoolean() && funk.get("newSongCount").getAsInt() == 6, "reconhece playlist existente e só 6 novas (t0 já está)");
        confere(spotify.criadas.isEmpty(), "prévia não cria nada");

        JsonArray feitas = chamar(c, "POST", "/api/criar", "{\"nomes\":[\"Gênero: Funk\",\"Vibe: Intensa\",\"Vibe: Calma\",\"Não categorizadas\"]}", null)
                .getAsJsonObject().getAsJsonArray("corpo");
        confere(!spotify.criadas.contains("Gênero: Funk"), "não criou segunda playlist de funk");
        confere(spotify.criadas.contains("Vibe: Intensa") && spotify.criadas.contains("Não categorizadas"), "criou as novas");
        confere(feitas.size() == 4, "4 playlists atualizadas");
        int totalAntes = spotify.adicoes;

        // segunda rodada: nada novo, nada duplicado
        JsonArray segunda = chamar(c, "POST", "/api/criar", "{\"nomes\":[\"Gênero: Funk\",\"Vibe: Intensa\",\"Vibe: Calma\",\"Não categorizadas\"]}", null)
                .getAsJsonObject().getAsJsonArray("corpo");
        confere(segunda.size() == 0 && spotify.adicoes == totalAntes, "repetir não adiciona nem duplica");
        long iguais = spotify.contas.stream().map(p -> Agrupador.chave(p.nome)).distinct().count();
        confere(iguais == spotify.contas.size(), "nenhum nome de playlist repetido na conta");
        confere(chamar(c, "GET", "/api/nada", null, null).getAsJsonObject().get("status").getAsInt() == 404, "rota desconhecida 404");
        confere(chamar(c, "GET", "/../etc/passwd", null, null).getAsJsonObject().get("status").getAsInt() >= 400, "sem acesso fora de web/");

        System.out.println(ok + " ok, " + falhas + " falhas.");
        System.exit(falhas == 0 ? 0 : 1);
    }

    static int i(String musica) { return Integer.parseInt(musica.replace("Musica ", "")); }
}

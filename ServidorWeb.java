import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.awt.Desktop;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executors;

/**
 * Site local do Bardfy 4 u. Escuta SÓ em 127.0.0.1 (outros aparelhos da rede não alcançam),
 * serve a pasta "web/" e responde aos pedidos do site em /api/*.
 * Nenhuma resposta contém chaves ou tokens.
 *
 * Uso: java -cp ".;lib/gson-2.14.0.jar" ServidorWeb
 */
public class ServidorWeb {

    static final int PORTA = 8765;
    private static final Path PASTA_WEB = Path.of("web");
    private static final int MINIMO_POR_PLAYLIST = 3;
    private static final String[] ICONES = {"record", "waveform", "coffee", "bolt", "headphones", "sparkle"};
    private static final Gson GSON = new Gson();

    private final SpotifyApi api;
    private final String meuId;
    private final ServicoClassificacao servico;
    private final RegistroRevisoes revisoes;
    private final Object trava = new Object();

    // Estado da sessão (protegido por "trava").
    private List<PlaylistInfo> playlists = new ArrayList<>();
    private final Map<String, List<Faixa>> faixasPorPlaylist = new LinkedHashMap<>();
    private Map<String, Faixa> unicas = new LinkedHashMap<>();
    private final List<JsonObject> linhas = new ArrayList<>();
    private final List<Agrupador.Item> classificadas = new ArrayList<>();
    private final Map<String, String> origemPorId = new LinkedHashMap<>();
    private String estado = "idle";
    private int doCache, daIA, erros;
    private boolean cancelar;
    private boolean criando;
    private List<String> selecionadas = new ArrayList<>();

    ServidorWeb(SpotifyApi api, String meuId, ServicoClassificacao servico, RegistroRevisoes revisoes) {
        this.revisoes = revisoes;
        this.api = api;
        this.meuId = meuId;
        this.servico = servico;
    }

    public static void main(String[] args) throws Exception {
        String clientId = System.getenv("SPOTIFY_CLIENT_ID");
        String clientSecret = System.getenv("SPOTIFY_CLIENT_SECRET");
        if (clientId == null || clientId.isBlank() || clientSecret == null || clientSecret.isBlank()) {
            System.out.println("Defina as variáveis SPOTIFY_CLIENT_ID e SPOTIFY_CLIENT_SECRET e abra um terminal novo.");
            return;
        }
        // O login pede também permissão para criar playlists, mas só escrevemos depois do seu OK na Missão 4.
        String token = SpotifyAuth.obterToken(clientId, clientSecret,
                "playlist-read-private", "playlist-modify-private", "playlist-modify-public");
        System.out.println("Login feito.");

        SpotifyApi api = new SpotifyApi(token);
        CacheClassificacoes cache = new CacheClassificacoes(Path.of("cache-classificacoes.json"), ClassificadorClaude.VERSAO);
        ServicoClassificacao servico = new ServicoClassificacao(new ClassificadorClaude(), new ReccoBeats(), cache);
        ServidorWeb servidor = new ServidorWeb(api, api.meuId(), servico, new RegistroRevisoes(Path.of("playlists-revisadas.json")));
        servidor.iniciar();
    }

    void iniciar() throws IOException {
        HttpServer http = HttpServer.create(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), PORTA), 0);
        http.createContext("/", this::atender);
        http.setExecutor(Executors.newFixedThreadPool(4));
        http.start();
        String endereco = "http://127.0.0.1:" + PORTA + "/";
        System.out.println("Bardfy 4 u rodando em " + endereco + " (só neste computador). Feche esta janela para encerrar.");
        try {
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
                Desktop.getDesktop().browse(URI.create(endereco));
            }
        } catch (Exception e) {
            System.out.println("Abra o endereço acima no navegador.");
        }
    }

    // ---- Roteamento ----

    private void atender(HttpExchange troca) throws IOException {
        try {
            if (!hostPermitido(troca.getRequestHeaders().getFirst("Host"))) {
                responder(troca, 403, erro("Acesso negado."));
                return;
            }
            String caminho = troca.getRequestURI().getPath();
            String metodo = troca.getRequestMethod();
            if (!caminho.startsWith("/api/")) {
                if (!metodo.equals("GET")) {
                    responder(troca, 405, erro("Método não permitido."));
                    return;
                }
                arquivoEstatico(troca, caminho);
                return;
            }
            if (metodo.equals("POST")) {
                String tipo = troca.getRequestHeaders().getFirst("Content-Type");
                if (tipo == null || !tipo.toLowerCase(Locale.ROOT).startsWith("application/json")) {
                    responder(troca, 415, erro("Envie JSON."));
                    return;
                }
            }
            JsonObject corpo = metodo.equals("POST") ? lerCorpo(troca) : new JsonObject();
            JsonElement resposta;
            switch (caminho) {
                case "/api/ping":
                    JsonObject ping = new JsonObject();
                    ping.addProperty("programa", "bardfy");
                    resposta = ping;
                    break;
                case "/api/playlists": resposta = listarPlaylists(); break;
                case "/api/selecao": resposta = resumoSelecao(ids(corpo, "ids")); break;
                case "/api/iniciar": resposta = iniciarClassificacao(ids(corpo, "ids")); break;
                case "/api/status": resposta = status(); break;
                case "/api/cancelar": resposta = cancelar(); break;
                case "/api/resultados": resposta = resultados(); break;
                case "/api/previa": resposta = previa(); break;
                case "/api/criar": resposta = criar(ids(corpo, "nomes")); break;
                default:
                    responder(troca, 404, erro("Não encontrado."));
                    return;
            }
            responder(troca, 200, resposta);
        } catch (ErroDeUso e) {
            responder(troca, 400, erro(e.getMessage()));
        } catch (Exception e) {
            responder(troca, 500, erro(mensagemAmigavel(e)));
        }
    }

    static final class ErroDeUso extends RuntimeException {
        ErroDeUso(String mensagem) { super(mensagem); }
    }

    /** Aceita só pedidos feitos ao endereço local (protege contra páginas de outros sites). */
    static boolean hostPermitido(String host) {
        if (host == null) {
            return false;
        }
        String h = host.toLowerCase(Locale.ROOT);
        return h.equals("127.0.0.1:" + PORTA) || h.equals("localhost:" + PORTA);
    }

    private static String mensagemAmigavel(Exception e) {
        String m = e.getMessage() == null ? e.toString() : e.getMessage();
        if (m.contains("HTTP 401")) {
            return "A sessão do Spotify expirou. Feche o programa e abra de novo.";
        }
        return m;
    }

    // ---- Missão 1: playlists e resumo da seleção ----

    private JsonElement listarPlaylists() throws Exception {
        List<PlaylistInfo> lista = new ArrayList<>();
        for (PlaylistInfo p : api.listarPlaylists(meuId)) {
            if (!PlanoPlaylists.criadaPeloPrograma(p.nome)) {
                lista.add(p);
            }
        }
        synchronized (trava) {
            playlists = lista;
        }
        JsonArray saida = new JsonArray();
        int i = 0;
        for (PlaylistInfo p : lista) {
            JsonObject o = new JsonObject();
            o.addProperty("id", p.id);
            o.addProperty("name", p.nome);
            o.addProperty("songCount", Math.max(p.total, 0));
            o.addProperty("selectable", p.minha);
            o.addProperty("preselected", false);
            o.addProperty("icon", ICONES[i++ % ICONES.length]);
            RegistroRevisoes.Registro r = revisoes.buscar(p.id);
            if (r != null) {
                JsonObject rev = new JsonObject();
                rev.addProperty("date", r.data);
                rev.addProperty("changed", RegistroRevisoes.mudou(r, p.total));
                rev.addProperty("was", r.total);
                o.add("review", rev);
            }
            saida.add(o);
        }
        return saida;
    }

    private List<Faixa> faixasDe(String idPlaylist) throws Exception {
        synchronized (trava) {
            List<Faixa> guardadas = faixasPorPlaylist.get(idPlaylist);
            if (guardadas != null) {
                return guardadas;
            }
        }
        PlaylistInfo escolhida = null;
        synchronized (trava) {
            for (PlaylistInfo p : playlists) {
                if (p.id.equals(idPlaylist)) {
                    escolhida = p;
                }
            }
        }
        if (escolhida == null || !escolhida.minha) {
            throw new ErroDeUso("Essa playlist não está disponível para organizar.");
        }
        List<Faixa> lidas;
        try {
            lidas = api.listarFaixas(idPlaylist);
        } catch (Exception e) {
            throw new IOException("Não consegui ler '" + escolhida.nome + "': " + mensagemAmigavel(e));
        }
        synchronized (trava) {
            faixasPorPlaylist.put(idPlaylist, lidas);
        }
        return lidas;
    }

    private Map<String, Faixa> juntarSelecao(List<String> idsPlaylists, int[] totalERepetidas) throws Exception {
        Map<String, Faixa> mapa = new LinkedHashMap<>();
        int total = 0;
        int repetidas = 0;
        for (String id : idsPlaylists) {
            for (Faixa f : faixasDe(id)) {
                total++;
                if (mapa.putIfAbsent(f.id, f) != null) {
                    repetidas++;
                }
            }
        }
        totalERepetidas[0] = total;
        totalERepetidas[1] = repetidas;
        return mapa;
    }

    private JsonElement resumoSelecao(List<String> idsPlaylists) throws Exception {
        int[] contagem = new int[2];
        Map<String, Faixa> mapa = juntarSelecao(idsPlaylists, contagem);
        int novas = 0;
        for (Faixa f : mapa.values()) {
            if (servico.precisaDaIA(f)) {
                novas++;
            }
        }
        JsonObject o = new JsonObject();
        o.addProperty("total", contagem[0]);
        o.addProperty("unique", mapa.size());
        o.addProperty("overlapping", contagem[1]);
        o.addProperty("fromCache", mapa.size() - novas);
        o.addProperty("newSongs", novas);
        return o;
    }

    // ---- Missão 2: classificar ----

    private JsonElement iniciarClassificacao(List<String> idsPlaylists) throws Exception {
        synchronized (trava) {
            if (estado.equals("running")) {
                throw new ErroDeUso("Já existe uma classificação em andamento.");
            }
        }
        int[] contagem = new int[2];
        Map<String, Faixa> mapa = juntarSelecao(idsPlaylists, contagem);
        if (mapa.isEmpty()) {
            throw new ErroDeUso("Nenhuma música para classificar nessas playlists.");
        }
        synchronized (trava) {
            unicas = mapa;
            selecionadas = new ArrayList<>(idsPlaylists);
            linhas.clear();
            classificadas.clear();
            origemPorId.clear();
            doCache = 0;
            daIA = 0;
            erros = 0;
            cancelar = false;
            estado = "running";
        }
        Thread fio = new Thread(this::classificarTudo, "classificacao");
        fio.setDaemon(true);
        fio.start();
        return status();
    }

    private void classificarTudo() {
        List<Faixa> fila;
        synchronized (trava) {
            fila = new ArrayList<>(unicas.values());
        }
        for (Faixa f : fila) {
            synchronized (trava) {
                if (cancelar) {
                    estado = "idle";
                    return;
                }
            }
            ServicoClassificacao.Saida s = servico.classificar(f);
            synchronized (trava) {
                if (s.classificacao == null) {
                    erros++;
                    linhas.add(linha(musicaJson(f, null, null, "IA"), s.erro == null ? "Falhou." : s.erro));
                } else {
                    if (s.origem.equals("cache")) {
                        doCache++;
                    } else {
                        daIA++;
                    }
                    classificadas.add(new Agrupador.Item(f, s.classificacao, s.medidas));
                    origemPorId.put(f.id, s.origem.equals("cache") ? "cache" : "IA");
                    linhas.add(linha(musicaJson(f, s.classificacao, s.medidas, s.origem.equals("cache") ? "cache" : "IA"), null));
                }
            }
        }
        synchronized (trava) {
            if (estado.equals("running")) {
                estado = "completed";
                registrarRevisoes();
            }
        }
    }

    /** Marca como revisada cada playlist escolhida em que todas as músicas foram classificadas (chamar com "trava"). */
    private void registrarRevisoes() {
        Set<String> feitas = new LinkedHashSet<>();
        classificadas.forEach(i -> feitas.add(i.faixa.id));
        for (String idPlaylist : selecionadas) {
            List<Faixa> faixas = faixasPorPlaylist.get(idPlaylist);
            PlaylistInfo info = null;
            for (PlaylistInfo p : playlists) {
                if (p.id.equals(idPlaylist)) {
                    info = p;
                }
            }
            if (faixas == null || info == null || !feitas.containsAll(idsDe(faixas))) {
                continue; // alguma música falhou: não conta como revisada
            }
            revisoes.marcar(idPlaylist, info.total);
        }
    }

    private static Set<String> idsDe(List<Faixa> faixas) {
        Set<String> ids = new LinkedHashSet<>();
        faixas.forEach(f -> ids.add(f.id));
        return ids;
    }

    private static JsonObject linha(JsonObject musica, String erro) {
        JsonObject o = new JsonObject();
        o.add("song", musica);
        if (erro != null) {
            o.addProperty("error", erro);
        }
        return o;
    }

    private JsonElement status() {
        synchronized (trava) {
            JsonObject o = new JsonObject();
            o.addProperty("state", estado);
            o.addProperty("total", unicas.size());
            JsonArray rows = new JsonArray();
            linhas.forEach(rows::add);
            o.add("rows", rows);
            JsonObject c = new JsonObject();
            c.addProperty("cache", doCache);
            c.addProperty("ai", daIA);
            c.addProperty("errors", erros);
            o.add("counts", c);
            o.addProperty("canSimulateError", false);
            o.addProperty("errorScheduled", false);
            return o;
        }
    }

    private JsonElement cancelar() {
        synchronized (trava) {
            if (estado.equals("running")) {
                cancelar = true;
            }
            estado = "idle";
        }
        return new JsonObject();
    }

    // ---- Missão 3: resultado ----

    private JsonElement resultados() {
        List<Agrupador.Item> itens;
        Map<String, String> origens;
        synchronized (trava) {
            itens = new ArrayList<>(classificadas);
            origens = new LinkedHashMap<>(origemPorId);
        }
        Agrupador.Grupos g = Agrupador.agrupar(itens, MINIMO_POR_PLAYLIST);
        JsonObject o = new JsonObject();
        JsonArray todas = new JsonArray();
        for (Agrupador.Item i : itens) {
            todas.add(musicaJson(i, origens));
        }
        o.add("tracks", todas);
        JsonObject grupos = new JsonObject();
        grupos.add("genre", gruposJson(g.porGenero, origens));
        grupos.add("vibe", gruposJson(g.porVibe, origens));
        Map<String, List<Agrupador.Item>> nao = new LinkedHashMap<>();
        nao.put(PlanoPlaylists.NAO_CATEGORIZADAS, g.naoCategorizadas);
        grupos.add("uncategorized", gruposJson(nao, origens));
        o.add("groups", grupos);
        return o;
    }

    private static JsonArray gruposJson(Map<String, List<Agrupador.Item>> mapa, Map<String, String> origens) {
        JsonArray lista = new JsonArray();
        mapa.forEach((nome, itens) -> {
            JsonObject grupo = new JsonObject();
            grupo.addProperty("name", nome);
            JsonArray musicas = new JsonArray();
            itens.forEach(i -> musicas.add(musicaJson(i, origens)));
            grupo.add("tracks", musicas);
            lista.add(grupo);
        });
        return lista;
    }

    private static JsonObject musicaJson(Agrupador.Item i, Map<String, String> origens) {
        return musicaJson(i.faixa, i.classificacao, i.medidas, origens.getOrDefault(i.faixa.id, "cache"));
    }

    static JsonObject musicaJson(Faixa f, Classificacao c, String medidas, String origem) {
        JsonObject o = new JsonObject();
        o.addProperty("id", f.id);
        o.addProperty("title", f.nome);
        JsonArray artistas = new JsonArray();
        for (String a : f.artistas.split(", ")) {
            if (!a.isBlank()) {
                artistas.add(a);
            }
        }
        o.add("artists", artistas);
        o.addProperty("album", f.album);
        o.addProperty("genre", c == null ? "" : c.genero);
        o.addProperty("vibe", c == null ? "" : c.vibe);
        o.addProperty("confidence", c != null && "alta".equals(c.confianca) ? "alta" : "baixa");
        o.addProperty("source", origem);
        JsonObject m = lerMedidas(medidas);
        if (m != null) {
            o.add("measures", m);
        }
        return o;
    }

    /** Converte "valence=0.50 energy=0.80 dance=0.60 tempo=120" em medidas; null se faltar valência ou energia. */
    static JsonObject lerMedidas(String texto) {
        if (texto == null || texto.isBlank()) {
            return null;
        }
        Map<String, Double> valores = new LinkedHashMap<>();
        for (String parte : texto.trim().split("\\s+")) {
            int pos = parte.indexOf('=');
            if (pos > 0) {
                try {
                    double v = Double.parseDouble(parte.substring(pos + 1));
                    if (!Double.isNaN(v)) {
                        valores.put(parte.substring(0, pos), v);
                    }
                } catch (NumberFormatException ignorar) {
                    // medida ilegível: fica de fora
                }
            }
        }
        if (!valores.containsKey("valence") || !valores.containsKey("energy")) {
            return null;
        }
        JsonObject o = new JsonObject();
        o.addProperty("valence", valores.get("valence"));
        o.addProperty("energy", valores.get("energy"));
        o.addProperty("danceability", valores.getOrDefault("dance", 0.0));
        return o;
    }

    // ---- Missão 4: prévia e criação (só criar e adicionar) ----

    private List<PlanoPlaylists.Item> montarPlano() throws Exception {
        List<Agrupador.Item> itens;
        synchronized (trava) {
            itens = new ArrayList<>(classificadas);
        }
        if (itens.isEmpty()) {
            return List.of();
        }
        Agrupador.Grupos g = Agrupador.agrupar(itens, MINIMO_POR_PLAYLIST);
        // Lista atualizada agora, para não duplicar uma playlist criada há pouco.
        Map<String, PlaylistInfo> existentes = PlanoPlaylists.porNome(api.listarPlaylists(meuId));
        Exception[] falha = new Exception[1];
        List<PlanoPlaylists.Item> plano = PlanoPlaylists.montar(PlanoPlaylists.desejadas(g), existentes, p -> {
            try {
                Set<String> ids = new LinkedHashSet<>();
                api.listarFaixas(p.id).forEach(f -> ids.add(f.id));
                return ids;
            } catch (Exception e) {
                falha[0] = e;
                return Set.of();
            }
        });
        if (falha[0] != null) {
            // Sem ler o que já existe não dá para evitar repetidas: melhor parar.
            throw new IOException("Não consegui ler uma playlist existente: " + mensagemAmigavel(falha[0]));
        }
        return plano;
    }

    private JsonElement previa() throws Exception {
        JsonArray lista = new JsonArray();
        for (PlanoPlaylists.Item i : montarPlano()) {
            JsonObject o = new JsonObject();
            o.addProperty("name", i.nome);
            o.addProperty("songCount", i.faixas.size());
            o.addProperty("exists", i.existente != null);
            o.addProperty("newSongCount", i.novas.size());
            lista.add(o);
        }
        return lista;
    }

    private JsonElement criar(List<String> nomes) throws Exception {
        if (nomes.isEmpty()) {
            throw new ErroDeUso("Escolha ao menos uma playlist.");
        }
        synchronized (trava) {
            if (criando) {
                throw new ErroDeUso("Já estou criando as playlists. Aguarde.");
            }
            criando = true;
        }
        try {
            Set<String> pedidos = new LinkedHashSet<>(nomes);
            Map<String, String> origens;
            Map<String, Agrupador.Item> porId = new LinkedHashMap<>();
            synchronized (trava) {
                origens = new LinkedHashMap<>(origemPorId);
                classificadas.forEach(i -> porId.put(i.faixa.id, i));
            }
            JsonArray feitas = new JsonArray();
            for (PlanoPlaylists.Item item : montarPlano()) {
                if (!pedidos.contains(item.nome) || item.novas.isEmpty()) {
                    continue;
                }
                try {
                    String id = item.existente != null ? item.existente.id : api.criarPlaylist(item.nome);
                    List<String> idsNovas = new ArrayList<>();
                    item.novas.forEach(f -> idsNovas.add(f.id));
                    api.adicionarFaixas(id, idsNovas);
                } catch (Exception e) {
                    throw new IOException("Parei em '" + item.nome + "': " + mensagemAmigavel(e)
                            + " O que já foi feito continua no Spotify. Veja a prévia de novo: só as músicas que faltam serão adicionadas.");
                }
                JsonObject o = new JsonObject();
                o.addProperty("name", item.nome);
                JsonArray musicas = new JsonArray();
                for (Faixa f : item.novas) {
                    Agrupador.Item i = porId.get(f.id);
                    if (i != null) {
                        musicas.add(musicaJson(i, origens));
                    }
                }
                o.add("songs", musicas);
                o.addProperty("addedCount", item.novas.size());
                feitas.add(o);
            }
            return feitas;
        } finally {
            synchronized (trava) {
                criando = false;
            }
        }
    }

    // ---- Utilidades de HTTP ----

    private static List<String> ids(JsonObject corpo, String campo) {
        List<String> lista = new ArrayList<>();
        JsonElement e = corpo.get(campo);
        if (e == null || !e.isJsonArray()) {
            throw new ErroDeUso("Pedido inválido.");
        }
        for (JsonElement x : e.getAsJsonArray()) {
            lista.add(x.getAsString());
        }
        return lista;
    }

    private static JsonObject lerCorpo(HttpExchange troca) throws IOException {
        byte[] bytes = troca.getRequestBody().readNBytes(1_000_000);
        String texto = new String(bytes, StandardCharsets.UTF_8);
        try {
            JsonElement e = JsonParser.parseString(texto.isBlank() ? "{}" : texto);
            return e.isJsonObject() ? e.getAsJsonObject() : new JsonObject();
        } catch (RuntimeException e) {
            throw new ErroDeUso("Pedido inválido.");
        }
    }

    private static JsonObject erro(String mensagem) {
        JsonObject o = new JsonObject();
        o.addProperty("erro", mensagem);
        return o;
    }

    private static void responder(HttpExchange troca, int codigo, JsonElement json) throws IOException {
        enviar(troca, codigo, "application/json; charset=utf-8", GSON.toJson(json).getBytes(StandardCharsets.UTF_8));
    }

    private static void enviar(HttpExchange troca, int codigo, String tipo, byte[] bytes) throws IOException {
        troca.getResponseHeaders().set("Content-Type", tipo);
        troca.getResponseHeaders().set("Cache-Control", "no-store");
        troca.getResponseHeaders().set("X-Content-Type-Options", "nosniff");
        troca.sendResponseHeaders(codigo, bytes.length);
        try (OutputStream saida = troca.getResponseBody()) {
            saida.write(bytes);
        }
    }

    private static void arquivoEstatico(HttpExchange troca, String caminho) throws IOException {
        Path raiz = PASTA_WEB.toAbsolutePath().normalize();
        Path arquivo = raiz.resolve("/".equals(caminho) ? "index.html" : caminho.substring(1)).normalize();
        if (!arquivo.startsWith(raiz) || !Files.isRegularFile(arquivo)) {
            responder(troca, 404, erro("Arquivo não encontrado. A pasta web/ está no lugar?"));
            return;
        }
        enviar(troca, 200, tipoDe(arquivo.getFileName().toString()), Files.readAllBytes(arquivo));
    }

    static String tipoDe(String nome) {
        String n = nome.toLowerCase(Locale.ROOT);
        if (n.endsWith(".html")) return "text/html; charset=utf-8";
        if (n.endsWith(".js")) return "text/javascript; charset=utf-8";
        if (n.endsWith(".css")) return "text/css; charset=utf-8";
        if (n.endsWith(".json")) return "application/json; charset=utf-8";
        if (n.endsWith(".svg")) return "image/svg+xml";
        if (n.endsWith(".png")) return "image/png";
        if (n.endsWith(".txt")) return "text/plain; charset=utf-8";
        return "application/octet-stream";
    }
}

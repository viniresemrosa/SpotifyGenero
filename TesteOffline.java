// Teste sem rede: confere a montagem do pedido e a leitura da resposta da IA.
// Não usa chave nenhuma. Rode com: java -cp ".;lib/gson-2.14.0.jar" TesteOffline
public class TesteOffline {

    private static int falhas = 0;

    public static void main(String[] args) {
        // 1) Pedido COM medidas inclui a linha das medidas, sem o tempo
        ReccoBeats.Medidas m = new ReccoBeats.Medidas(0.27, 0.79, 0.69, 130);
        String comMedidas = ClassificadorClaude.montarPedido("MC Sapinha", "Eu Vou pro Baile", "Baile", m);
        confere("pedido com medidas traz valence", comMedidas.contains("valence=0.27"));
        confere("pedido com medidas traz energy", comMedidas.contains("energy=0.79"));
        confere("pedido não traz o tempo", !comMedidas.contains("tempo") && !comMedidas.contains("130"));

        // 2) Pedido SEM medidas não menciona medidas
        String semMedidas = ClassificadorClaude.montarPedido("MC Sapinha", "Eu Vou pro Baile", "Baile", null);
        confere("pedido sem medidas não cita medidas", !semMedidas.contains("Medidas"));
        confere("pedido sem medidas mantém artista/música/álbum",
                semMedidas.contains("Artistas: MC Sapinha")
                && semMedidas.contains("Música: Eu Vou pro Baile")
                && semMedidas.contains("Álbum: Baile"));

        // 3) Leitura da resposta: JSON puro e JSON dentro de ```json
        Classificacao c1 = ClassificadorClaude.converterTexto("{\"genero\":\"Funk\",\"vibe\":\"Intensa\"}", "alta");
        confere("JSON puro", c1.genero.equals("Funk") && c1.vibe.equals("Intensa") && c1.confianca.equals("alta"));

        Classificacao c2 = ClassificadorClaude.converterTexto(
                "```json\n{\"genero\":\"Pop\",\"vibe\":\"Calma\"}\n```", "baixa");
        confere("JSON dentro de cerca de código", c2.genero.equals("Pop") && c2.confianca.equals("baixa"));

        // 4) Resposta da API com primeiro bloco sem texto (o caso que já deu erro antes)
        String resposta = "{\"content\":[{\"type\":\"thinking\"},"
                + "{\"type\":\"text\",\"text\":\"{\\\"genero\\\":\\\"Rock\\\",\\\"vibe\\\":\\\"Animada\\\"}\"}]}";
        Classificacao c3 = ClassificadorClaude.lerResposta(resposta, "alta");
        confere("pula bloco sem texto", c3.genero.equals("Rock"));

        // 5) Resposta sem nenhum texto gera erro claro
        boolean deuErro = false;
        try {
            ClassificadorClaude.lerResposta("{\"content\":[{\"type\":\"thinking\"}]}", "alta");
        } catch (IllegalStateException e) {
            deuErro = true;
        }
        confere("sem texto lança erro", deuErro);

        // 6) Como a música aparece impressa
        confere("toString mostra a confiança", c1.toString().equals("Funk / Intensa (confiança alta)"));

        testarCache();
        testarLoginQuery();
        testarLeituraSpotify();
        testarAgrupamento();
        testarSelecao();

        System.out.println(falhas == 0 ? "\nTodos os testes passaram." : "\n" + falhas + " teste(s) falharam.");
    }

    // Leitura do JSON que o Spotify devolve (formato novo e antigo).
    private static void testarLeituraSpotify() {
        com.google.gson.JsonArray lista = com.google.gson.JsonParser.parseString(
                "[{\"id\":\"p1\",\"name\":\"Minha\",\"owner\":{\"id\":\"eu\"},\"items\":{\"total\":12}},"
                + "null,"
                + "{\"id\":\"p2\",\"name\":\"Alheia\",\"owner\":{\"id\":\"outro\"},\"tracks\":{\"total\":5}}]")
                .getAsJsonArray();
        PlaylistInfo p1 = SpotifyApi.lerPlaylist(lista.get(0), "eu");
        PlaylistInfo nula = SpotifyApi.lerPlaylist(lista.get(1), "eu");
        PlaylistInfo p2 = SpotifyApi.lerPlaylist(lista.get(2), "eu");
        confere("playlist minha com total em 'items'", p1 != null && p1.minha && p1.total == 12 && p1.nome.equals("Minha"));
        confere("playlist nula é ignorada", nula == null);
        confere("playlist de outra pessoa com total em 'tracks'", p2 != null && !p2.minha && p2.total == 5);

        com.google.gson.JsonArray itens = com.google.gson.JsonParser.parseString(
                "[{\"item\":{\"id\":\"t1\",\"type\":\"track\",\"name\":\"Song\","
                + "\"artists\":[{\"name\":\"A\"},{\"name\":\"B\"}],\"album\":{\"name\":\"Alb\"},\"is_local\":false}},"
                + "{\"item\":null},"
                + "{\"item\":{\"id\":null,\"type\":\"track\",\"name\":\"Local\",\"is_local\":true,\"artists\":[],\"album\":{\"name\":\"x\"}}},"
                + "{\"item\":{\"id\":\"e1\",\"type\":\"episode\",\"name\":\"Pod\"}},"
                + "{\"track\":{\"id\":\"t2\",\"type\":\"track\",\"name\":\"Old\",\"artists\":[{\"name\":\"C\"}],\"album\":{\"name\":\"Z\"}}}]")
                .getAsJsonArray();
        Faixa f1 = SpotifyApi.lerFaixa(itens.get(0));
        confere("faixa lida do formato novo", f1 != null && f1.id.equals("t1") && f1.artistas.equals("A, B")
                && f1.album.equals("Alb") && f1.primeiroArtista().equals("A"));
        confere("item nulo é ignorado", SpotifyApi.lerFaixa(itens.get(1)) == null);
        confere("arquivo local é ignorado", SpotifyApi.lerFaixa(itens.get(2)) == null);
        confere("podcast é ignorado", SpotifyApi.lerFaixa(itens.get(3)) == null);
        Faixa f2 = SpotifyApi.lerFaixa(itens.get(4));
        confere("faixa lida do formato antigo", f2 != null && f2.id.equals("t2"));
    }

    private static Agrupador.Item item(String id, String genero, String vibe) {
        return new Agrupador.Item(new Faixa(id, "Musica " + id, "Artista", "Album"),
                new Classificacao(genero, vibe, "alta"), null);
    }

    // Agrupamento por gênero e vibe.
    private static void testarAgrupamento() {
        java.util.List<Agrupador.Item> itens = new java.util.ArrayList<>();
        itens.add(item("1", "Hip Hop", "Intensa"));
        itens.add(item("2", "Hip-Hop", "Intensa"));
        itens.add(item("3", "hip hop", "Animada"));
        for (int i = 4; i <= 7; i++) {
            itens.add(item("" + i, "Funk", "Animada"));
        }
        itens.add(item("8", "Pop", "Calma"));
        itens.add(item("9", "Reggae", "Calma"));
        itens.add(item("10", "Reggae", "Calma"));
        itens.add(item("11", "Desconhecido", "Animada"));
        itens.add(item("12", "desconhecido", "Calma"));

        Agrupador.Grupos g = Agrupador.agrupar(itens, 3);
        java.util.List<String> nomes = new java.util.ArrayList<>(g.porGenero.keySet());
        confere("Hip Hop, Hip-Hop e hip hop viram um grupo só", g.porGenero.containsKey("Hip Hop")
                && g.porGenero.get("Hip Hop").size() == 3);
        confere("gêneros pequenos vão para Outros", g.porGenero.containsKey("Outros") && g.porGenero.get("Outros").size() == 3);
        confere("grupos ordenados do maior para o menor", nomes.equals(java.util.Arrays.asList("Funk", "Hip Hop", "Outros")));
        confere("desconhecidos vão para não categorizadas", g.naoCategorizadas.size() == 2);
        confere("não categorizadas não entram nas vibes",
                g.porVibe.values().stream().mapToInt(java.util.List::size).sum() == 10);
        confere("vibe Animada tem 5 músicas", g.porVibe.containsKey("Animada") && g.porVibe.get("Animada").size() == 5);
        confere("chave ignora acento e hífen", Agrupador.chave("Forró").equals("forro") && Agrupador.chave("Hip-Hop").equals("hiphop"));
        confere("lista vazia não quebra", Agrupador.agrupar(new java.util.ArrayList<>(), 3).porGenero.isEmpty());
    }

    // Escolha das playlists pelo número.
    private static void testarSelecao() {
        confere("seleção '1, 3,4'", Organizador.lerSelecao("1, 3,4", 5).equals(java.util.Arrays.asList(0, 2, 3)));
        confere("seleção sem repetir", Organizador.lerSelecao("2,2", 5).equals(java.util.Arrays.asList(1)));
        boolean fora = false;
        try {
            Organizador.lerSelecao("7", 5);
        } catch (IllegalArgumentException e) {
            fora = true;
        }
        confere("número fora da lista dá erro", fora);
        boolean letra = false;
        try {
            Organizador.lerSelecao("a", 5);
        } catch (IllegalArgumentException e) {
            letra = true;
        }
        confere("texto no lugar de número dá erro", letra);
    }

    // Login: leitura do que o Spotify devolve no endereço local.
    private static void testarLoginQuery() {
        java.util.Map<String, String> ok = SpotifyAuth.lerQuery("code=AQB-x_9%2Fy&state=abc");
        confere("login lê o code", "AQB-x_9/y".equals(ok.get("code")) && "abc".equals(ok.get("state")));
        java.util.Map<String, String> negado = SpotifyAuth.lerQuery("error=access_denied");
        confere("login lê erro de acesso negado", !negado.containsKey("code") && "access_denied".equals(negado.get("error")));
        confere("login aceita query vazia", SpotifyAuth.lerQuery(null).isEmpty() && SpotifyAuth.lerQuery("").isEmpty());
    }

    // Cache: grava, relê, ignora versão antiga e arquivo corrompido.
    private static void testarCache() {
        try {
            java.nio.file.Path tmp = java.nio.file.Files.createTempFile("cache-teste", ".json");
            java.nio.file.Files.delete(tmp);

            CacheClassificacoes a = new CacheClassificacoes(tmp, "v1");
            a.guardar("id1", new CacheClassificacoes.Entrada(new Classificacao("Funk", "Intensa", "alta"), "valence=0.27"));
            a.guardar("id2", new CacheClassificacoes.Entrada(new Classificacao("Pop", "Calma", "baixa"), null));

            CacheClassificacoes b = new CacheClassificacoes(tmp, "v1");
            CacheClassificacoes.Entrada e1 = b.buscar("id1");
            CacheClassificacoes.Entrada e2 = b.buscar("id2");
            confere("cache relê o que gravou",
                    b.tamanho() == 2 && e1 != null && e1.classificacao.genero.equals("Funk")
                    && e1.classificacao.confianca.equals("alta") && "valence=0.27".equals(e1.medidas));
            confere("cache guarda medidas ausentes como null", e2 != null && e2.medidas == null);
            confere("cache devolve null para faixa desconhecida", b.buscar("naoexiste") == null);

            CacheClassificacoes c = new CacheClassificacoes(tmp, "v2");
            confere("cache de outra versão é ignorado", c.tamanho() == 0);

            java.nio.file.Files.writeString(tmp, "isto nao e json {{{");
            CacheClassificacoes d = new CacheClassificacoes(tmp, "v1");
            confere("cache corrompido começa vazio sem erro", d.tamanho() == 0);

            java.nio.file.Files.deleteIfExists(tmp);
        } catch (Exception e) {
            confere("testes do cache sem exceção (" + e + ")", false);
        }
    }

    private static void confere(String nome, boolean ok) {
        System.out.println((ok ? "OK    " : "FALHA ") + nome);
        if (!ok) {
            falhas++;
        }
    }
}

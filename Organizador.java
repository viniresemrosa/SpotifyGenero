import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Scanner;
import java.util.Set;

/**
 * Passa pelas playlists que você escolher, classifica cada música (gênero e vibe) e mostra
 * como ficariam as playlists novas. Esta etapa só lê e classifica: NADA é criado no Spotify.
 *
 * Uso: java -cp ".;lib/gson-2.14.0.jar" Organizador
 */
public class Organizador {

    // Grupos com menos músicas que isso vão para "Outros" / "Outras vibes".
    private static final int MINIMO_POR_PLAYLIST = 3;
    private static final String ARQUIVO_PREVIA = "previa-organizacao.txt";

    public static void main(String[] args) throws Exception {
        String clientId = System.getenv("SPOTIFY_CLIENT_ID");
        String clientSecret = System.getenv("SPOTIFY_CLIENT_SECRET");
        if (clientId == null || clientId.isBlank() || clientSecret == null || clientSecret.isBlank()) {
            System.out.println("Defina as variáveis SPOTIFY_CLIENT_ID e SPOTIFY_CLIENT_SECRET e abra um terminal novo.");
            return;
        }
        ClassificadorDeMusica classificador = new ClassificadorClaude();

        // Só precisa de permissão de leitura nesta etapa.
        String token = SpotifyAuth.obterToken(clientId, clientSecret, "playlist-read-private");
        System.out.println("Login feito.\n");

        SpotifyApi api = new SpotifyApi(token);
        String meuId = api.meuId();
        List<PlaylistInfo> playlists = api.listarPlaylists(meuId);
        if (playlists.isEmpty()) {
            System.out.println("Nenhuma playlist encontrada na sua conta.");
            return;
        }

        System.out.println("Suas playlists:");
        for (int i = 0; i < playlists.size(); i++) {
            PlaylistInfo p = playlists.get(i);
            String total = p.total >= 0 ? p.total + " músicas" : "? músicas";
            String aviso = p.minha ? "" : "   [de outra pessoa: o Spotify não deixa ler as músicas]";
            System.out.println("  " + (i + 1) + ") " + p.nome + " (" + total + ")" + aviso);
        }

        Scanner teclado = new Scanner(System.in);
        System.out.println("\nQuais playlists organizar? Digite os números separados por vírgula (ex: 1,3,4) ou 'todas'.");
        List<PlaylistInfo> escolhidas = escolher(teclado.nextLine(), playlists);
        if (escolhidas.isEmpty()) {
            System.out.println("Nenhuma playlist válida escolhida.");
            return;
        }

        // Lê as músicas e junta as repetidas (a mesma música em várias playlists conta uma vez).
        Map<String, Faixa> unicas = new LinkedHashMap<>();
        int repetidas = 0;
        for (PlaylistInfo p : escolhidas) {
            try {
                List<Faixa> faixas = api.listarFaixas(p.id);
                System.out.println("Lida: " + p.nome + " (" + faixas.size() + " músicas"
                        + (api.puladas() > 0 ? ", " + api.puladas() + " ignoradas: locais ou podcasts" : "") + ")");
                for (Faixa f : faixas) {
                    if (unicas.putIfAbsent(f.id, f) != null) {
                        repetidas++;
                    }
                }
            } catch (Exception e) {
                System.out.println("Não consegui ler '" + p.nome + "': " + e.getMessage());
            }
        }
        if (unicas.isEmpty()) {
            System.out.println("Nenhuma música para classificar.");
            return;
        }

        CacheClassificacoes cache = new CacheClassificacoes(Path.of("cache-classificacoes.json"), ClassificadorClaude.VERSAO);
        ServicoClassificacao servico = new ServicoClassificacao(classificador, new ReccoBeats(), cache);

        int novas = 0;
        for (Faixa f : unicas.values()) {
            if (servico.precisaDaIA(f)) {
                novas++;
            }
        }
        System.out.println("\n" + unicas.size() + " músicas únicas (" + repetidas + " repetidas entre as playlists).");
        System.out.println("Já classificadas no cache: " + (unicas.size() - novas) + ". Novas, que vão usar a IA: " + novas + ".");
        System.out.println("Continuar? (s/n)");
        if (!teclado.nextLine().trim().toLowerCase().startsWith("s")) {
            System.out.println("Cancelado. Nada foi feito.");
            return;
        }

        List<Agrupador.Item> classificadas = new ArrayList<>();
        List<String> falhas = new ArrayList<>();
        int n = 0;
        for (Faixa f : unicas.values()) {
            n++;
            ServicoClassificacao.Saida s = servico.classificar(f);
            if (s.classificacao == null) {
                falhas.add(f + ": " + s.erro);
                System.out.println("[" + n + "/" + unicas.size() + "] " + f + " -> ERRO");
            } else {
                classificadas.add(new Agrupador.Item(f, s.classificacao, s.medidas));
                System.out.println("[" + n + "/" + unicas.size() + "] " + f + " -> " + s.classificacao + " (" + s.origem + ")");
            }
        }

        Agrupador.Grupos grupos = Agrupador.agrupar(classificadas, MINIMO_POR_PLAYLIST);
        System.out.println("\n==== PRÉ-VISUALIZAÇÃO ====\n");
        System.out.println(Agrupador.resumo(grupos));

        Files.writeString(Path.of(ARQUIVO_PREVIA), Agrupador.completo(grupos), StandardCharsets.UTF_8);
        System.out.println("A lista completa, música por música, foi salva em " + ARQUIVO_PREVIA + ".");
        if (!falhas.isEmpty()) {
            System.out.println("\n" + falhas.size() + " música(s) falharam e não entram nos grupos (rode de novo para tentar outra vez):");
            falhas.forEach(x -> System.out.println("  - " + x));
        }
        System.out.println("\nNada foi criado no Spotify. Esta é só a pré-visualização.");
    }

    // 'todas' ou números separados por vírgula. Playlists de outras pessoas são ignoradas.
    private static List<PlaylistInfo> escolher(String entrada, List<PlaylistInfo> playlists) {
        List<PlaylistInfo> resultado = new ArrayList<>();
        if (entrada.trim().equalsIgnoreCase("todas")) {
            for (PlaylistInfo p : playlists) {
                if (p.minha) {
                    resultado.add(p);
                }
            }
            return resultado;
        }
        try {
            for (int indice : lerSelecao(entrada, playlists.size())) {
                PlaylistInfo p = playlists.get(indice);
                if (p.minha) {
                    resultado.add(p);
                } else {
                    System.out.println("Ignorada (é de outra pessoa): " + p.nome);
                }
            }
        } catch (IllegalArgumentException e) {
            System.out.println(e.getMessage());
        }
        return resultado;
    }

    /** Converte "1, 3,4" em posições começando do zero ([0, 2, 3]), sem repetir. */
    static List<Integer> lerSelecao(String entrada, int maximo) {
        Set<Integer> indices = new LinkedHashSet<>();
        for (String parte : entrada.split(",")) {
            String limpo = parte.trim();
            if (limpo.isEmpty()) {
                continue;
            }
            int numero;
            try {
                numero = Integer.parseInt(limpo);
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("'" + limpo + "' não é um número de playlist.");
            }
            if (numero < 1 || numero > maximo) {
                throw new IllegalArgumentException("A playlist " + numero + " não existe (use de 1 a " + maximo + ").");
            }
            indices.add(numero - 1);
        }
        return new ArrayList<>(indices);
    }
}

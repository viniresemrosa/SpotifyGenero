import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Junta as músicas classificadas em grupos por gênero e por vibe.
 * Nomes que só diferem em maiúsculas, acentos ou hífens ("Hip Hop" e "Hip-Hop") caem no mesmo grupo.
 */
public class Agrupador {

    public static final String OUTROS_GENERO = "Outros";
    public static final String OUTRAS_VIBES = "Outras vibes";
    public static final String DESCONHECIDO = "desconhecido";

    /** Uma música já classificada. */
    public static final class Item {
        public final Faixa faixa;
        public final Classificacao classificacao;
        public final String medidas;

        public Item(Faixa faixa, Classificacao classificacao, String medidas) {
            this.faixa = faixa;
            this.classificacao = classificacao;
            this.medidas = medidas;
        }
    }

    /** O resultado do agrupamento. Os grupos já vêm do maior para o menor. */
    public static final class Grupos {
        public final Map<String, List<Item>> porGenero;
        public final Map<String, List<Item>> porVibe;
        public final List<Item> naoCategorizadas;

        Grupos(Map<String, List<Item>> porGenero, Map<String, List<Item>> porVibe, List<Item> naoCategorizadas) {
            this.porGenero = porGenero;
            this.porVibe = porVibe;
            this.naoCategorizadas = naoCategorizadas;
        }
    }

    /** Chave de comparação: sem acentos, sem maiúsculas e sem símbolos. "Hip-Hop" vira "hiphop". */
    public static String chave(String texto) {
        if (texto == null) {
            return "";
        }
        String semAcento = Normalizer.normalize(texto, Normalizer.Form.NFD).replaceAll("\\p{M}+", "");
        return semAcento.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
    }

    /**
     * Agrupa as músicas. Grupos com menos de "minimo" músicas vão para "Outros" (gêneros) ou
     * "Outras vibes". Músicas com gênero desconhecido vão para as não categorizadas e não entram
     * nas playlists de vibe, porque a vibe delas seria um palpite sem base.
     */
    public static Grupos agrupar(List<Item> itens, int minimo) {
        List<Item> naoCategorizadas = new ArrayList<>();
        Map<String, List<Item>> brutoGenero = new LinkedHashMap<>();
        Map<String, List<Item>> brutoVibe = new LinkedHashMap<>();

        for (Item item : itens) {
            String kGenero = chave(item.classificacao.genero);
            if (kGenero.isEmpty() || kGenero.equals(DESCONHECIDO)) {
                naoCategorizadas.add(item);
                continue;
            }
            brutoGenero.computeIfAbsent(kGenero, k -> new ArrayList<>()).add(item);
            String kVibe = chave(item.classificacao.vibe);
            if (!kVibe.isEmpty()) {
                brutoVibe.computeIfAbsent(kVibe, k -> new ArrayList<>()).add(item);
            }
        }
        return new Grupos(
                consolidar(brutoGenero, i -> i.classificacao.genero, minimo, OUTROS_GENERO),
                consolidar(brutoVibe, i -> i.classificacao.vibe, minimo, OUTRAS_VIBES),
                naoCategorizadas);
    }

    private static Map<String, List<Item>> consolidar(
            Map<String, List<Item>> bruto, Function<Item, String> original, int minimo, String nomeOutros) {
        Map<String, List<Item>> grandes = new HashMap<>();
        List<Item> outros = new ArrayList<>();

        for (List<Item> lista : bruto.values()) {
            if (lista.size() >= minimo) {
                grandes.computeIfAbsent(nomeMaisComum(lista, original), k -> new ArrayList<>()).addAll(lista);
            } else {
                outros.addAll(lista);
            }
        }
        if (!outros.isEmpty()) {
            grandes.computeIfAbsent(nomeOutros, k -> new ArrayList<>()).addAll(outros);
        }

        // Do maior para o menor; empate pelo nome.
        Map<String, List<Item>> ordenado = new LinkedHashMap<>();
        grandes.entrySet().stream()
                .sorted(Comparator.comparing((Map.Entry<String, List<Item>> e) -> -e.getValue().size())
                        .thenComparing(Map.Entry::getKey))
                .forEach(e -> ordenado.put(e.getKey(), e.getValue()));
        return ordenado;
    }

    // A grafia que mais aparece no grupo vira o nome de exibição.
    private static String nomeMaisComum(List<Item> lista, Function<Item, String> original) {
        Map<String, Long> contagem = lista.stream()
                .map(i -> original.apply(i).trim())
                .collect(Collectors.groupingBy(Function.identity(), Collectors.counting()));
        return contagem.entrySet().stream()
                .sorted(Comparator.comparing((Map.Entry<String, Long> e) -> -e.getValue())
                        .thenComparing(Map.Entry::getKey))
                .findFirst().get().getKey();
    }

    // ---- Texto da pré-visualização ----

    public static String resumo(Grupos g) {
        StringBuilder sb = new StringBuilder();
        sb.append("PLAYLISTS POR GÊNERO\n");
        g.porGenero.forEach((nome, lista) -> sb.append("  ").append(nome).append(": ").append(lista.size()).append('\n'));
        sb.append("\nPLAYLISTS POR VIBE\n");
        g.porVibe.forEach((nome, lista) -> sb.append("  ").append(nome).append(": ").append(lista.size()).append('\n'));
        sb.append("\nNÃO CATEGORIZADAS: ").append(g.naoCategorizadas.size()).append('\n');
        return sb.toString();
    }

    public static String completo(Grupos g) {
        StringBuilder sb = new StringBuilder();
        sb.append("=== POR GÊNERO ===\n");
        g.porGenero.forEach((nome, lista) -> escreverGrupo(sb, nome, lista));
        sb.append("\n=== POR VIBE ===\n");
        g.porVibe.forEach((nome, lista) -> escreverGrupo(sb, nome, lista));
        sb.append("\n=== NÃO CATEGORIZADAS ===\n");
        escreverGrupo(sb, "Não categorizadas", g.naoCategorizadas);
        return sb.toString();
    }

    private static void escreverGrupo(StringBuilder sb, String nome, List<Item> lista) {
        sb.append('\n').append(nome).append(" (").append(lista.size()).append(")\n");
        for (Item i : lista) {
            sb.append("   - ").append(i.faixa)
                    .append("  [").append(i.classificacao.genero).append(" / ").append(i.classificacao.vibe)
                    .append(", confiança ").append(i.classificacao.confianca).append("]\n");
        }
    }
}

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/**
 * Decide quais playlists criar ou atualizar. Regras:
 * - nomes com prefixo: "Gênero: X", "Vibe: X" e "Não categorizadas";
 * - se já existe uma playlist SUA com o mesmo nome (sem diferenciar maiúsculas, acentos ou hífens),
 *   ela é reaproveitada, nunca se cria uma segunda;
 * - só entram as músicas que ainda não estão nela. Nada é removido.
 */
public class PlanoPlaylists {

    public static final String PREFIXO_GENERO = "Gênero: ";
    public static final String PREFIXO_VIBE = "Vibe: ";
    public static final String NAO_CATEGORIZADAS = "Não categorizadas";

    public static final class Item {
        public final String nome;
        public final List<Faixa> faixas;      // todas as músicas do grupo
        public final PlaylistInfo existente;  // null se a playlist ainda não existe
        public final List<Faixa> novas;       // as que faltam na playlist

        Item(String nome, List<Faixa> faixas, PlaylistInfo existente, List<Faixa> novas) {
            this.nome = nome;
            this.faixas = faixas;
            this.existente = existente;
            this.novas = novas;
        }
    }

    /** Nomes e músicas de cada playlist desejada, sem olhar o que já existe no Spotify. */
    public static Map<String, List<Faixa>> desejadas(Agrupador.Grupos g) {
        Map<String, List<Faixa>> mapa = new LinkedHashMap<>();
        g.porGenero.forEach((nome, lista) -> juntar(mapa, PREFIXO_GENERO + nome, lista));
        g.porVibe.forEach((nome, lista) -> juntar(mapa, PREFIXO_VIBE + nome, lista));
        if (!g.naoCategorizadas.isEmpty()) {
            juntar(mapa, NAO_CATEGORIZADAS, g.naoCategorizadas);
        }
        return mapa;
    }

    private static void juntar(Map<String, List<Faixa>> mapa, String nome, List<Agrupador.Item> itens) {
        Map<String, Faixa> unicas = new LinkedHashMap<>();
        for (Agrupador.Item i : itens) {
            unicas.putIfAbsent(i.faixa.id, i.faixa);
        }
        mapa.put(nome, new ArrayList<>(unicas.values()));
    }

    /**
     * True para playlists que o próprio Bardfy cria ("Gênero: X", "Vibe: X", "Não categorizadas").
     * Elas não aparecem para organizar, senão o programa classificaria as próprias playlists.
     */
    public static boolean criadaPeloPrograma(String nome) {
        String n = Normalizer.normalize(nome == null ? "" : nome, Normalizer.Form.NFD)
                .replaceAll("\\p{M}+", "").toLowerCase(Locale.ROOT).trim();
        return n.startsWith("genero:") || n.startsWith("vibe:") || n.equals("nao categorizadas");
    }

    /** Das playlists suas, a primeira de cada nome (pela chave normalizada). */
    public static Map<String, PlaylistInfo> porNome(List<PlaylistInfo> playlists) {
        Map<String, PlaylistInfo> mapa = new LinkedHashMap<>();
        for (PlaylistInfo p : playlists) {
            if (p.minha) {
                mapa.putIfAbsent(Agrupador.chave(p.nome), p);
            }
        }
        return mapa;
    }

    /**
     * Monta o plano. "lerIds" devolve os IDs das músicas que já estão numa playlist existente
     * (só é chamada para playlists que já existem).
     */
    public static List<Item> montar(Map<String, List<Faixa>> desejadas, Map<String, PlaylistInfo> existentes,
                                    Function<PlaylistInfo, Set<String>> lerIds) {
        List<Item> plano = new ArrayList<>();
        for (Map.Entry<String, List<Faixa>> e : desejadas.entrySet()) {
            PlaylistInfo existente = existentes.get(Agrupador.chave(e.getKey()));
            Set<String> ja = existente == null ? Set.of() : new LinkedHashSet<>(lerIds.apply(existente));
            List<Faixa> novas = new ArrayList<>();
            for (Faixa f : e.getValue()) {
                if (!ja.contains(f.id)) {
                    novas.add(f);
                }
            }
            plano.add(new Item(e.getKey(), e.getValue(), existente, novas));
        }
        return plano;
    }
}

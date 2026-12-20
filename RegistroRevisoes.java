import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Guarda no seu computador quais playlists já foram revisadas (classificadas por inteiro) e quantas
 * músicas elas tinham na época. Assim o site avisa "Revisada em 19/12" e, se o número de músicas
 * mudar depois, "Mudou desde 19/12". Não usa a rede.
 */
public class RegistroRevisoes {

    public static final class Registro {
        public String data;   // AAAA-MM-DD
        public int total;     // músicas da playlist na revisão; -1 se o Spotify não informou

        Registro(String data, int total) {
            this.data = data;
            this.total = total;
        }
    }

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private final Path arquivo;
    private final Map<String, Registro> registros = new LinkedHashMap<>();

    public RegistroRevisoes(Path arquivo) {
        this.arquivo = arquivo;
        if (Files.exists(arquivo)) {
            try {
                Map<String, Registro> lidos = GSON.fromJson(Files.readString(arquivo, StandardCharsets.UTF_8),
                        new TypeToken<LinkedHashMap<String, Registro>>() { }.getType());
                if (lidos != null) {
                    registros.putAll(lidos);
                }
            } catch (Exception e) {
                System.out.println("Aviso: não consegui ler " + arquivo + ". Começando sem o registro de revisões.");
            }
        }
    }

    public synchronized Registro buscar(String idPlaylist) {
        return registros.get(idPlaylist);
    }

    public synchronized void marcar(String idPlaylist, int total) {
        registros.put(idPlaylist, new Registro(LocalDate.now().toString(), total));
        try {
            Files.writeString(arquivo, GSON.toJson(registros), StandardCharsets.UTF_8);
        } catch (IOException e) {
            System.out.println("Aviso: não consegui gravar " + arquivo + ": " + e.getMessage());
        }
    }

    /** True se o número de músicas mudou desde a revisão (só dá para saber se os dois números existem). */
    public static boolean mudou(Registro r, int totalAgora) {
        return r.total >= 0 && totalAgora >= 0 && r.total != totalAgora;
    }
}

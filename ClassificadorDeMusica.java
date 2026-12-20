// Contrato do classificador: qualquer provedor de IA pode implementá-lo.
// "medidas" pode ser null quando não há dados medidos da faixa.
import java.io.IOException;

public interface ClassificadorDeMusica {
    Classificacao classificar(String artistas, String musica, String album, ReccoBeats.Medidas medidas)
            throws IOException, InterruptedException;
}

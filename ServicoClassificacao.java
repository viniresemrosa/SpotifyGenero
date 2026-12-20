/**
 * Decide como cada música é classificada: usa o cache quando já existe resultado firme,
 * busca as medidas no ReccoBeats quando falta e só chama a IA quando é necessário.
 */
public class ServicoClassificacao {

    /** O resultado de uma música. Se deu erro, "classificacao" é null e "erro" explica. */
    public static final class Saida {
        public final Classificacao classificacao;
        public final String medidas;
        public final String origem; // "cache", "IA" ou "erro"
        public final String erro;

        Saida(Classificacao classificacao, String medidas, String origem, String erro) {
            this.classificacao = classificacao;
            this.medidas = medidas;
            this.origem = origem;
            this.erro = erro;
        }
    }

    private final ClassificadorDeMusica classificador;
    private final ReccoBeats reccoBeats;
    private final CacheClassificacoes cache;

    public ServicoClassificacao(ClassificadorDeMusica classificador, ReccoBeats reccoBeats, CacheClassificacoes cache) {
        this.classificador = classificador;
        this.reccoBeats = reccoBeats;
        this.cache = cache;
    }

    /** True se a música ainda não tem nenhum resultado guardado, ou seja, vai precisar da IA. */
    public boolean precisaDaIA(Faixa faixa) {
        return cache.buscar(faixa.id) == null;
    }

    public Saida classificar(Faixa faixa) {
        CacheClassificacoes.Entrada guardada = cache.buscar(faixa.id);
        if (guardada != null && "alta".equals(guardada.classificacao.confianca)) {
            return new Saida(guardada.classificacao, guardada.medidas, "cache", null);
        }

        ReccoBeats.Medidas medidas = null;
        try {
            medidas = reccoBeats.buscar(faixa.id);
        } catch (Exception e) {
            // Sem medidas desta vez; a classificação segue só com as pistas de texto.
        }
        if (guardada != null && medidas == null) {
            return new Saida(guardada.classificacao, guardada.medidas, "cache", null);
        }

        try {
            Classificacao nova = classificador.classificar(faixa.artistas, faixa.nome, faixa.album, medidas);
            String textoMedidas = medidas == null ? null : medidas.toString();
            cache.guardar(faixa.id, new CacheClassificacoes.Entrada(nova, textoMedidas));
            return new Saida(nova, textoMedidas, "IA", null);
        } catch (Exception e) {
            return new Saida(null, null, "erro", e.getMessage());
        }
    }
}

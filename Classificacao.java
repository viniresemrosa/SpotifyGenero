// Resultado da classificação de uma música.
// "confianca" diz o quanto a vibe é firme: "alta" quando havia medidas do áudio,
// "baixa" quando a IA só tinha título, artistas e álbum.
public class Classificacao {
    public final String genero;
    public final String vibe;
    public final String confianca;

    public Classificacao(String genero, String vibe, String confianca) {
        this.genero = genero;
        this.vibe = vibe;
        this.confianca = confianca;
    }

    @Override
    public String toString() {
        return genero + " / " + vibe + " (confiança " + confianca + ")";
    }
}

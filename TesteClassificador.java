// Teste manual da etapa 2: classifica três músicas e imprime o resultado.
public class TesteClassificador {
    public static void main(String[] args) throws Exception {
        ClassificadorDeMusica classificador = new ClassificadorClaude();

        String[][] musicas = {
                {"Queen", "Bohemian Rhapsody", "A Night at the Opera"},
                {"Djavan", "Oceano", "Oceano"},
                {"Anitta", "Envolver", "Envolver"}
        };

        for (String[] m : musicas) {
            Classificacao c = classificador.classificar(m[0], m[1], m[2], null);
            System.out.println(m[0] + " - " + m[1] + " -> " + c);
        }
    }
}

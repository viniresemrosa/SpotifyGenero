// Uma música lida de uma playlist do Spotify.
public final class Faixa {
    public final String id;
    public final String nome;
    public final String artistas; // todos os artistas, separados por ", "
    public final String album;

    public Faixa(String id, String nome, String artistas, String album) {
        this.id = id;
        this.nome = nome;
        this.artistas = artistas;
        this.album = album;
    }

    public String primeiroArtista() {
        int pos = artistas.indexOf(", ");
        return pos < 0 ? artistas : artistas.substring(0, pos);
    }

    @Override
    public String toString() {
        return nome + " - " + primeiroArtista();
    }
}

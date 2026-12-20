// Resumo de uma playlist da sua conta.
public final class PlaylistInfo {
    public final String id;
    public final String nome;
    public final int total;      // número de músicas; -1 se o Spotify não informou
    public final boolean minha;  // só playlists suas podem ter as músicas lidas

    public PlaylistInfo(String id, String nome, int total, boolean minha) {
        this.id = id;
        this.nome = nome;
        this.total = total;
        this.minha = minha;
    }
}

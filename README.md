# Bardfy 4 u (Spotify Playlist Explorer)

Programa em Java que organiza playlists do Spotify misturadas: classifica cada música por **gênero** e **vibe** com IA e cria uma playlist para cada gênero e cada vibe. Uma interface web local, com um bardinho em pixel art, guia o processo em quatro etapas.

Este projeto é a evolução do **Spotify Playlist Explorer**, que escrevi sozinho em julho de 2026 para estudar OAuth 2.0 e requisições HTTP em Java. Aquela versão só buscava as músicas de uma playlist e o gênero de cada artista. Nesta evolução usei o Claude como parceiro de código, e as decisões de projeto (regras de segurança, o que entra, o visual) foram minhas.

## O que ele faz

1. **Escolher:** você marca as playlists que quer revisar. Só as suas aparecem como disponíveis, porque o Spotify só deixa ler as músicas de playlists do próprio usuário. Há um filtro "Disponíveis / Todas", e uma etiqueta mostra quais já foram revisadas ou mudaram desde a revisão.
2. **Classificar:** cada música recebe um gênero e uma vibe, com a confiança (alta ou baixa). Os resultados aparecem ao vivo.
3. **Resultado:** as músicas ficam em colunas por gênero ou por vibe, com um mapa do humor (energia × valência). O que a IA não reconhece vai para "Não categorizadas".
4. **Criar playlists:** uma prévia mostra o que é novo e o que já existe. Só depois da sua confirmação as playlists são criadas.

## Regras de segurança

- O programa **só adiciona** músicas. Nunca remove músicas nem apaga playlists.
- **Nunca cria uma segunda playlist com o mesmo nome.** Se já existe uma sua com o mesmo nome (sem diferenciar maiúsculas, acentos ou hífens), ela é reaproveitada, e só entram as músicas que ainda não estão nela.
- Nada é escrito no Spotify antes da confirmação na etapa 4.
- Os nomes são "Gênero: X", "Vibe: X" e "Não categorizadas". Essas playlists não aparecem na lista para organizar, para o programa não classificar as próprias criações.
- O servidor local escuta apenas em `127.0.0.1` e recusa pedidos de outros endereços. Nenhuma resposta contém chaves ou tokens.

## Como a classificação funciona

- Os gêneros **não vêm de uma lista fixa**: a IA escolhe o gênero de cada música.
- A vibe usa medidas de áudio (valência, energia e dançabilidade) do [ReccoBeats](https://reccobeats.com) como apoio. Quando não há medidas, a IA só tem título, artista e álbum, e a confiança fica **baixa**.
- Grupos com menos de 3 músicas vão para "Outros" (gêneros) ou "Outras vibes".
- Um cache local (`cache-classificacoes.json`) guarda o que já foi classificado, então músicas repetidas entre playlists, ou de rodadas anteriores, não passam pela IA de novo.
- O modelo usado é o `claude-haiku-5-5`, pela API da Anthropic.

## Tecnologias

- Java 11+ (`HttpClient`, `HttpServer`), Gson
- Spotify Web API (OAuth 2.0 Authorization Code Flow), ReccoBeats, API de mensagens da Anthropic
- Front-end em React + Vite + Tailwind CSS (o build já compilado está na pasta `web/`)

## Pré-requisitos

- JDK 11 ou superior
- Um app no [Spotify for Developers](https://developer.spotify.com/dashboard) com a Redirect URI `http://127.0.0.1:8888/callback`
- Uma chave da API da Anthropic

Defina estas variáveis de ambiente e abra um terminal novo. **Nunca coloque as chaves no código nem no repositório.**

- `SPOTIFY_CLIENT_ID`
- `SPOTIFY_CLIENT_SECRET`
- `ANTHROPIC_API_KEY`

## Como executar

Na pasta do projeto:

```bash
javac -encoding UTF-8 -cp lib/gson-2.14.0.jar *.java
java -cp ".;lib/gson-2.14.0.jar" ServidorWeb
```

(No Linux ou macOS, troque `;` por `:` no classpath.)

O navegador abre o login do Spotify e depois o site em `http://127.0.0.1:8765/`. O login pede também a permissão de criar playlists, mas nada é escrito antes da sua confirmação. Se a página mostrar "Modo demonstração", ela não encontrou o programa e está usando dados de exemplo.

Há também uma versão só de terminal, que classifica e mostra uma pré-visualização sem criar nada: `java -cp ".;lib/gson-2.14.0.jar" Organizador`.

## Testes

Os testes rodam sem internet, com um Spotify de mentira:

```bash
java -cp ".;lib/gson-2.14.0.jar" TesteOffline
java -cp ".;lib/gson-2.14.0.jar" TesteServidor
```

O `TesteServidor` cobre o fluxo completo (classificar, prévia, criar), o reaproveitamento de playlists existentes, a ausência de duplicatas ao repetir a criação e a recusa de pedidos de outros endereços.

## Limitações conhecidas e próximos passos

- Só é possível ler as músicas de playlists do próprio usuário (regra atual da Web API do Spotify).
- Na primeira rodada, a vibe "Animada" ficou com a maior parte das músicas. O critério da vibe será refinado.
- Gêneros parecidos, como Eletrônica e EDM, ainda aparecem separados e serão unificados.
- A interface é para uso pessoal, em um único computador.

## Autor

Vinicius ([@viniresemrosa](https://github.com/viniresemrosa)), estudante de Ciência da Computação, com foco em Backend AI Engineering.

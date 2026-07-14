# 🎧 Spotify Playlist Explorer (Java)

Aplicação Java que autentica com a conta do usuário no Spotify (OAuth 2.0), busca as músicas de uma playlist e consulta o gênero de cada artista via API oficial do Spotify.

## Sobre o projeto

Projeto de estudo focado em integração de APIs REST em Java — autenticação OAuth 2.0, requisições HTTP (GET/POST), parsing de JSON e um pequeno servidor HTTP local para capturar o retorno da autorização. É a base de um projeto maior de triagem automática de playlists por gênero e "vibe".

## Funcionalidades atuais

- **Autenticação OAuth 2.0 (Authorization Code Flow)**: abre o navegador, o usuário autoriza o app, e o programa captura o código de retorno através de um servidor HTTP local temporário
- **Troca de código por token de acesso**, seguindo o fluxo oficial da Spotify
- **Busca das músicas de uma playlist**, a partir do link colado pelo usuário (extração automática do ID)
- **Consulta do gênero de cada artista**, via endpoint oficial da Spotify

## Tecnologias e conceitos aplicados

- Java (`HttpClient`, `HttpRequest`, `HttpResponse` — API nativa de requisições HTTP)
- `HttpServer` nativo do Java, usado como servidor local para o fluxo OAuth
- Gson, para parsing de JSON (`JsonObject`, `JsonArray`)
- OAuth 2.0 (Authorization Code Flow): autorização, troca de código por token, uso do token em requisições autenticadas
- Codificação Base64 (autenticação client_id/client_secret)
- Manipulação de `String` (extração de parâmetros de URL, IDs)
- Tratamento de exceções (`try/catch`, `IOException`, `InterruptedException`)

## Pré-requisitos

- JDK 11 ou superior (usa `java.net.http.HttpClient`, disponível a partir do Java 11)
- Biblioteca [Gson](https://mvnrepository.com/artifact/com.google.code.gson/gson) adicionada ao classpath do projeto
- Uma conta de desenvolvedor no [Spotify for Developers](https://developer.spotify.com/dashboard), com um app criado

## Configuração

1. Crie um app no [Spotify Developer Dashboard](https://developer.spotify.com/dashboard)
2. Adicione a Redirect URI: `http://127.0.0.1:8888/callback`
3. Copie o **Client ID** e o **Client Secret** do seu app
4. No código (`Main.java`), substitua os valores de `clientId` e `clientSecret` pelos seus

> ⚠️ **Atenção:** o `client_secret` é uma credencial sensível e **não deve ser publicado** em repositórios públicos. Nesta versão inicial do projeto ele está diretamente no código para fins de aprendizado — recomenda-se migrar para variáveis de ambiente antes de qualquer uso além de testes locais.

## Como executar

```bash
javac Main.java
java Main
```

Ao rodar, o navegador abre automaticamente para você autorizar o app. Depois de autorizado, o console solicita o link de uma playlist do Spotify (de sua propriedade) para buscar e listar as músicas com seus respectivos gêneros.

## Limitações conhecidas

- **Dados de playlist**: por mudanças na Web API do Spotify (migração de fevereiro/março de 2026), só é possível listar o conteúdo de **playlists do próprio usuário autenticado** — playlists de terceiros ou editoriais retornam apenas metadados.
- **Gênero por artista**: a Spotify vem reduzindo progressivamente a disponibilidade desse dado; muitos artistas — inclusive grandes nomes — retornam sem nenhum gênero associado (`"genres": []`). Essa é uma limitação da própria plataforma, não do código.
- Autenticação é feita via **Client Secret exposto no código-fonte** — adequado apenas para desenvolvimento/estudo local.

## Próximos passos

- Substituir a fonte de gênero (Spotify) por classificação via IA (API da OpenAI), dado que o dado de gênero não é mais fornecido de forma confiável
- Agrupar músicas por gênero/vibe
- Criar novas playlists automaticamente no Spotify, uma por categoria
- Proteger credenciais sensíveis via variáveis de ambiente

## Autor

Vinicius — projeto desenvolvido como parte da trilha de estudos em Backend Development com Java.

# Developer guide

[Home](../README.md) | [Configuration](configuration.md) | [Deployment](deployment.md) | [API](api.md)

## Prerequisites

- JDK 21, including `javac`. Set `JAVA_HOME` to that JDK if another Java is the default.
- PostgreSQL 19 and Redis/Valkey reachable from the API.
- A database with the catalog and API schemas, migrations, and runtime grants
  prepared as described in [database setup](deployment.md#database-setup-and-migrations).

The Maven wrapper supplies Maven; a separate Maven installation is not required.
Commands below use `sh ./mvnw` because the checked-in wrapper is not executable.

## Start locally

1. Clone the repository and enter it:

   ```sh
   git clone https://github.com/ZPlexLabs/zplex-api.git
   cd zplex-api
   ```

2. Prepare the database and a local Redis/Valkey instance. The API validates
   its schema; it will not create it at startup. See
   [database setup](deployment.md#database-setup-and-migrations) and the
   [Sync setup guide](https://github.com/ZPlexLabs/zplex-sync#setup).
3. Configure the process. For example, create a private `.env` file with
   shell-compatible assignments, replacing all placeholders with your own local
   credentials and two distinct private keys of at least 32 UTF-8 bytes:

   ```sh
   ADMIN_PASSWORD=replace-with-a-private-local-password
   SECRET_KEY=replace-with-a-private-local-key-of-at-least-32-bytes
   STREAM_GRANT_SECRET=replace-with-a-different-local-key-at-least-32-bytes
   ZPLEX_DATABASE_URL=postgresql://localhost:5432/zplex
   ZPLEX_DATABASE_USERNAME=zplex_api
   ZPLEX_DATABASE_PASSWORD=replace-with-local-database-password
   REDIS_HOST=localhost
   REDIS_PORT=6379
   ZPLEX_DATABASE_SSL_MODE=disable
   ZPLEX_REDIS_TLS_ENABLED=false
   ```

   The last two settings are for isolated local services only. Add Redis
   credentials if your instance requires them. The file is ignored by Git, but
   protect its permissions and never commit or share it. The API does not load it
   automatically. In your shell, export a file you trust before starting the API:

   ```sh
   set -a
   . ./.env
   set +a
   ```

   Sourcing executes shell code; never source an untrusted file. See the complete
   [configuration reference](configuration.md).
4. Build and start:

   ```sh
   sh ./mvnw -q -DskipTests package
   java -jar api/target/zplex-api-1.0.0.jar
   ```

5. In another terminal, confirm the process responds:

   ```sh
   curl -i http://localhost:8080/health
   ```

   Expect `200 OK`. Set `PORT` before startup to use another port. To inspect the
   API interactively, set `ZPLEX_API_DOCS_ENABLED=true` before starting and open
   `http://localhost:8080/swagger-ui/index.html`. The documentation endpoints are
   public when enabled; disable them when public access is not intended. The
   initial account is `admin`, with the password supplied in `ADMIN_PASSWORD`.
   See [sign in](api.md#sign-in).

## Project layout

This is a multi-module Maven project. `api` assembles the application and security
configuration; `auth` handles users and sessions; `common`, `config`, and `health`
provide shared services; `filter-parser`, `media`, `movies`, `tvshows`, and
`suggestions` serve catalog features; `userdata` handles watch state and playlists.
The [parent POM](../pom.xml) and module POMs are the source of dependency versions.

## Before a pull request

Run the API build gate with JDK 21:

```sh
sh ./mvnw -q -DskipTests package
```

GitHub PR checks run `sh ./mvnw -B -ntp clean verify` and build the production
Dockerfile without publishing an image. Existing automated tests focus on the
filter parser rather than API endpoints or external services. For changed API
behavior, also perform the relevant manual or Swagger checks against a prepared
environment. See [deployment](deployment.md) for what happens after a merge.

# Configuration

[Home](../README.md) | [Development](development.md) | [Deployment](deployment.md) | [API](api.md)

The API reads environment variables from its process. Spring Boot does **not**
automatically load the repository's `.env` file. See [local setup](development.md)
for an example of exporting it. Set production values in the hosting platform;
never commit secrets or put them in the image.

## Required

| Variable | Purpose |
|---|---|
| `SECRET_KEY` | Access JWT signing key, at least 32 UTF-8 bytes. |
| `STREAM_GRANT_SECRET` | Separate signing key, at least 32 UTF-8 bytes and different from `SECRET_KEY`. It must match the [stream Worker](https://github.com/ZPlexLabs/zplex-stream). |
| `ZPLEX_DATABASE_URL` | PostgreSQL URL without the `jdbc:` prefix, for example `postgresql://localhost:5432/zplex`. The API appends its own `sslmode` query parameter. |
| `ZPLEX_DATABASE_USERNAME`, `ZPLEX_DATABASE_PASSWORD` | API runtime database credentials, not migration-admin credentials. |
| `REDIS_HOST`, `REDIS_PORT` | Redis/Valkey host and port. |
| `ADMIN_PASSWORD` | Required when creating the bootstrap admin; 8 characters minimum and 72 UTF-8 bytes maximum. Restarts do not reset an existing admin password. |

Use independent, randomly generated private keys. Do not copy example credentials
into production. See [database permissions](deployment.md#database-runtime-permissions).

## Optional

| Variable | Default | Purpose |
|---|---|---|
| `PORT` | `8080` | HTTP port. |
| `ZPLEX_STREAM_HOST` | unset | Worker HTTP(S) origin without a path or credentials. Use HTTPS for deployed services. Without it, grant issuance returns `503`. |
| `ZPLEX_CORS_ALLOWED_ORIGINS` | empty | Comma-separated complete browser origins, including non-default ports. Empty denies cross-origin browser requests. Native clients are unaffected. |
| `ZPLEX_API_DOCS_ENABLED` | `false` | Enables Swagger UI and OpenAPI endpoints. They are publicly accessible when enabled. |
| `ZPLEX_DATABASE_SSL_MODE` | `require` | PostgreSQL JDBC `sslmode`; use `disable` only for isolated local development. |
| `ZPLEX_REDIS_TLS_ENABLED` | `true` | Redis/Valkey TLS; use `false` only for isolated local development. |
| `REDIS_USERNAME`, `REDIS_PASSWORD` | empty | Redis/Valkey credentials when authentication is enabled. |
| `ZPLEX_TRUSTED_PROXY_REGEX` | trusts no proxies | Regex for confirmed ingress proxy addresses. Without it, the login IP limit uses the socket peer, which may be shared behind a proxy. |
| `ZPLEX_SHOW_SQL` | `false` | Log Hibernate SQL for diagnosis; avoid exposing sensitive information in logs. |

Login limits can also be configured with Spring properties
`zplex.login.rate-limit.max-attempts` and `zplex.login.rate-limit.window-seconds`
(defaults `10` and `900`; both must be positive). Limits apply to both client IP
and username. Forwarding headers are ignored unless the proxy is explicitly trusted;
see [authentication](api.md#admin-user-management).

The checked-in [application properties](../api/src/main/resources/application.properties)
configure Hibernate to validate rather than create the schema. Database timestamps
and API instants use UTC. See [deployment](deployment.md) for migrations.

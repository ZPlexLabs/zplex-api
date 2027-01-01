# ZPlex API

Spring Boot backend for ZPlex: authentication and access control, catalog
browsing, user watch state, and playback/download grants. It uses PostgreSQL and
Redis/Valkey, reads catalog data produced by [zplex-sync](https://github.com/ZPlexLabs/zplex-sync),
and issues grants for [zplex-stream](https://github.com/ZPlexLabs/zplex-stream).

## Get started

You need JDK 21, PostgreSQL 19, Redis/Valkey, and a prepared database schema.
The Maven wrapper supplies Maven. Follow the [developer guide](docs/development.md)
to prepare the database, export configuration, build, and run locally.

```sh
sh ./mvnw -q -DskipTests package
java -jar api/target/zplex-api-1.0.0.jar
```

The default port is `8080`; `GET /health` returns `200 OK` when the service
responds. The API validates the database schema on startup; it does not migrate it.

## Documentation

| Guide | Start here for |
|---|---|
| [Development](docs/development.md) | Local setup, build, project structure, and PR checks |
| [Configuration](docs/configuration.md) | Environment variables, secrets, TLS, proxies, and defaults |
| [Deployment](docs/deployment.md) | Database migrations and grants, Render, verification, and rollback |
| [API](docs/api.md) | Authentication, permissions, catalog, watch state, playlists, and grants |

Swagger UI and OpenAPI are disabled by default; enabling them makes them public.
See the [API guide](docs/api.md).

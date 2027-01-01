# Deployment and operations

[Home](../README.md) | [Development](development.md) | [Configuration](configuration.md) | [API](api.md)

## Database setup and migrations

The API and [zplex-sync](https://github.com/ZPlexLabs/zplex-sync) share a
PostgreSQL database, but own different schema objects. Hibernate uses
`ddl-auto=validate`: it checks the schema at startup and does not create or
migrate it. The API deployment workflow does **not** run or wait for migrations.

For a new database:

1. Prepare the database and catalog using the [Sync setup guide](https://github.com/ZPlexLabs/zplex-sync#database-lifecycle-and-github-actions).
   Sync's initial catalog setup intentionally stops before `catalog:003`.
   Its database workflows use `ZPLEX_DATABASE_ADMIN_USER` and
   `ZPLEX_DATABASE_ADMIN_PASSWORD` in the Sync repository, not API runtime
   credentials. The Sync guide also describes manual `psql` execution.
2. Apply the API migration scripts from the exact API revision being deployed,
   in order, as an appropriately authorized API schema owner:
   [`001_api_baseline.sql`](../api/src/main/resources/migrations/001_api_baseline.sql),
   [`002_auth_sessions.sql`](../api/src/main/resources/migrations/002_auth_sessions.sql),
   [`003_watch_state_ownership.sql`](../api/src/main/resources/migrations/003_watch_state_ownership.sql).
   Review the scripts and take appropriate backups before changing an existing
   database. Each script is atomic and can be rerun against the expected schema;
   they do not repair arbitrary schema drift.
3. Run Sync's **Database - 2. Migrate catalog** workflow after the API schema
   exists. It applies pending catalog migrations, including `catalog:003`, and
   catalog grants. It does not create, alter, or grant on API tables or sequences.
4. Have the API schema owner grant the API runtime login the privileges below.
   Configure the API runtime login separately from migration credentials.

For later releases, review the migrations and dependencies for that release and
apply any required API and catalog migrations separately. Schema-dependent
deployments may fail until this is done; diagnose and correct failures manually.
Manual API migration execution does not record versions in Sync's catalog-only
ledger. Do not insert API version rows into that ledger.

For example, after configuring a secure `psql` connection to the correct
database as the API schema owner, execute each complete API script from the
repository root:

```sh
psql --no-psqlrc --set ON_ERROR_STOP=1 -f api/src/main/resources/migrations/001_api_baseline.sql
psql --no-psqlrc --set ON_ERROR_STOP=1 -f api/src/main/resources/migrations/002_auth_sessions.sql
psql --no-psqlrc --set ON_ERROR_STOP=1 -f api/src/main/resources/migrations/003_watch_state_ownership.sql
```

Stop and investigate any error before proceeding. The ownership migration checks
existing relationships; reconcile orphaned records before retrying. It does not
silently delete them. Watch-state legacy initialization runs only when
`resume_visible` is first added, so reruns do not reset later playback decisions.
Sessions created by older releases without session IDs require users to sign in again.

### Database runtime permissions

Use a dedicated API database login, such as `zplex_api`, through
`ZPLEX_DATABASE_USERNAME` and `ZPLEX_DATABASE_PASSWORD`. It is unrelated to API
accounts and `ADMIN_PASSWORD`. The Sync guide describes
[catalog users and grants](https://github.com/ZPlexLabs/zplex-sync#database-users-and-permissions-postgresql-19).
Both runtime logins need database `CONNECT` and schema `USAGE`.

The API schema owner must provide API-table and sequence grants separately; Sync
does not manage them. Review these privileges against the deployed version:

| Objects | API runtime privileges | Purpose |
|---|---|---|
| `files`, `movies`, `shows`, `seasons`, `episodes`, `genres`, `studios`, movie/show casts and crews, both catalog materialized views | `SELECT` | Catalog, suggestions, details, next-up and file checks. External links are materialized in detail views. |
| `users`, `auth_sessions` | `SELECT, INSERT, UPDATE, DELETE` | Accounts and sessions, including locks and cleanup. |
| `auth_refresh_tokens` | `SELECT, INSERT, UPDATE` | Token rotation and reuse detection; session deletion cascades. |
| `refresh_tokens` (legacy) | `DELETE`, plus `SELECT (user_id)` | Legacy-token cleanup when deleting a user. |
| `user_blacklist`, `played`, `watchlist` | `SELECT, INSERT, DELETE` | Access restrictions and user data. |
| `watch_progress`, `playlist`, `playlist_item` | `SELECT, INSERT, UPDATE, DELETE` | Playback progress and playlists. |
| Identity sequences for `watch_progress`, `played`, `watchlist`, `playlist`, `playlist_item` | `USAGE` | JPA identity inserts. Resolve the actual sequence names from the deployed tables. |
| Current signatures of `fetch_titles_for_today`, `catalog_candidates`, `search_catalog_media`, `count_catalog_media` | `EXECUTE` | Catalog and suggestion queries. |
| Migration ledger, refresh functions and materialized-view `MAINTAIN` | None | Migration and indexing are not API runtime duties. |

These permissions reflect [session operations](../auth/src/main/java/zechs/zplex/auth/service/TokenService.java),
[account deletion](../auth/src/main/java/zechs/zplex/auth/service/UserService.java),
[catalog queries](../media/src/main/java/zechs/zplex/media/repository/MediaRepository.java)
and [user-data services](../userdata/src/main/java/zechs/zplex/userdata/service/).
Do not grant the runtime login schema `CREATE`, object ownership, migration-ledger
access, refresh rights, membership in the migration admin role, or elevated
PostgreSQL role attributes. Runtime roles separate services, not individual app
users; the API enforces account-level authorization.

## Render deployment

1. Configure a Render **image-backed** service for the same Docker Hub repository
   used by this project's image-publishing workflow. Supply registry pull
   credentials in Render if the image is private.
2. Set the required [runtime configuration](configuration.md) in Render.
   Keep the stream grant secret identical to the Worker secret and distinct from
   the API JWT key. Configure trusted proxies only after confirming the ingress
   addresses. Set `/health` as Render's health check path.
3. Add the service's secret deploy hook URL as the GitHub Actions repository
   secret `RENDER_DEPLOY_HOOK_URL`. `DOCKER_USERNAME` and `DOCKER_PASSWORD` are
   also required by the publishing workflow. Never put secrets in commits, image
   build arguments, or logs.
4. After a push to `main`, the workflow runs CI, builds and publishes the image,
   then requests a Render deployment by the published digest. It publishes
   `sha-<full commit SHA>` and, for the current main commit, `latest`. Older
   queued runs do not deploy over a newer main commit. Manual workflow runs
   publish images but do not trigger deployment.
5. Check the Actions run and the Render deploy status. A successful hook response
   means Render started or queued the deploy, not that it became live. Once live,
   check the service's `/health` endpoint and the relevant application behavior.

The container uses a non-root runtime user, UTC and pinned Java 21 base images.
It listens on `PORT` (default `8080`) and has a local `/health` check. JVM
defaults allow up to 50% of container memory for heap and two available processors;
adjust `JAVA_TOOL_OPTIONS` if the service size requires it.

## Failure and rollback

- **CI or image push failed:** inspect the GitHub Actions run; the deployment hook
  is not called after a failed prerequisite.
- **Hook failed:** check the Actions error, deploy-hook secret, Render service,
  and that the image repository matches Render's configured image repository.
- **Render deploy failed:** inspect Render's logs, runtime settings, registry
  access and database schema/grants. Migrations are manual; resolve schema
  mismatches separately and redeploy after verifying the fix.
- **Rollback:** in Render, select a previously published image digest that remains
  available in the registry. Check database compatibility first. A later successful
  push to `main` can trigger another deployment, so coordinate the rollback with
  ongoing changes.

See [Render deploy hooks](https://render.com/docs/deploy-hooks) for image URL
matching and overlapping deploy behavior.

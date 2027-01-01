# ZPlex API

**zplex-api** is a Spring Boot–based backend service that powers the Zplex platform.  
It provides authentication, user management, and integrations with external services like **PostgreSQL**, **Redis**, and
**Google Drive**.

---

## 🚀 Features

- Secure authentication with JWT
- Authentication failures are logged without token values or token parser exception details
- BCrypt password hashing (legacy SHA-256 hashes re-hashed on next login)
- Valkey/Redis brute-force rate-limiter on `/api/auth/login`
- PostgreSQL-backed sessions and rotating, digest-only refresh tokens
- Admin user bootstrap
- Per-user access control (libraries, rating ceiling, per-title blacklist)
- Server-side watch state (`watch_progress`, `watchlist`, `played`, `playlist`), keyed by username
- PostgreSQL persistence
- Valkey-backed suggestions and login rate limits via Spring Data Redis/Lettuce
- Catalog filter values read from PostgreSQL, with at most one minute of on-demand caching
- Configurable via environment variables

---

## 🔐 Admin user management

Endpoints under `/api/auth/admin/**` require the `UPDATE_USERS_CAPABILITIES` capability
(`DELETE /users/{username}` requires `DELETE_USERS`). Account creation via
`POST /api/auth/signup` is **admin-only** (same `UPDATE_USERS_CAPABILITIES` capability); the
first admin is provisioned once from `ADMIN_PASSWORD`; restarts never reset its password. New accounts start with
**no access** (empty libraries, `maxRatingRank=0`, `allowUnrated=false`) until an admin grants it.
The first admin receives all supported capabilities immediately.

| Method & path | Body | Purpose |
|---------------|------|---------|
| `POST /api/auth/signup` | `{ firstName, lastName, username, password }` | Create a new (no-access) account — admin only |
| `GET /api/auth/admin/users` | `pageNumber` (default 1), `pageSize` (default 25, max 100) | `{ data, pageNumber, pageCount }` sorted by username; each entry includes capabilities, access, and blacklist |
| `PUT /api/auth/admin/users/{username}/capabilities` | `{ capabilities: int[] }` | Set global capabilities |
| `PUT /api/auth/admin/users/{username}/password` | `{ newPassword }` | Reset a non-bootstrap account's password and revoke its sessions (`204`) |
| `PUT /api/auth/admin/users/{username}/access` | `{ allowedLibraries: int[], maxRatingRank: int, allowUnrated: bool }` | Set library scope + rating ceiling |
| `POST /api/auth/admin/users/{username}/blacklist` | `{ mediaType: SHOW\|MOVIE, tmdbId: int }` | Hide a specific title from the user |
| `DELETE /api/auth/admin/users/{username}/blacklist/{mediaType}/{tmdbId}` | — | Remove a blacklist entry |
| `DELETE /api/auth/admin/users/{username}` | — | Delete an account and its sessions, blacklist, watch state, and playlists (bootstrap admin protected) |

Library ids: `1 = MOVIES`, `2 = SHOWS`. Rating ranks are served by `GET /api/config`
(`ratingRanks`). Effective visibility = within `allowedLibraries` AND rating rank ≤
`maxRatingRank` (NULL rating governed by `allowUnrated`), minus blacklisted titles.
Capability updates require an array of unique, supported IDs. An empty array removes
all capabilities; a missing or invalid value returns `400`.

This is enforced on the browse lists `GET /api/movie` and `GET /api/tvshows`, the
recently-added lists `GET /api/movie/latest` and `GET /api/tvshows/latest`, the daily
suggestions `GET /api/suggestion` and `GET /api/suggestion/search`, and the detail
endpoints `GET /api/movie/{id}`, `GET /api/tvshows/{id}` and its children
(`/seasons`, `/seasons/{seasonId}`): a disallowed library returns an empty response, and
over-rated or blacklisted titles are dropped. Detail endpoints return `404` (indistinguishable
from a missing title) when the title is denied or blacklisted. Latest lists accept
`limit` from 1 to 100 (default 10) and do not require pagination. Daily suggestion
caches are keyed by UTC date and access fingerprint, and expire at the next UTC
midnight. Access changes select a different cache key immediately.
Episode requests also require the season to belong to the requested show.
Movie details and season episode responses include `fileSizeBytes`, a 64-bit byte count
from the latest Sync file listing, or `null` when no file size is available. The API does
not probe or download media to produce this field.

`POST /api/auth/login` reserves an attempt against both the client IP and username before
checking credentials. If either fixed-window limit is reached, it returns `429` with
`Retry-After`. Valkey counters are updated atomically; connection failures fall back to
bounded per-instance counters. Configure `zplex.login.rate-limit.max-attempts` (default `10`)
and `zplex.login.rate-limit.window-seconds` (default `900`).

Forwarding headers are ignored by default. On Render, set `ZPLEX_TRUSTED_PROXY_REGEX` only
to the confirmed ingress proxy addresses for this deployment. Tomcat then resolves the
client address from the trusted end of the chain. Without this setting the IP limit uses
the socket peer, which may be shared by multiple users behind a proxy.
Unknown usernames and incorrect passwords both return `401` with the same error.
Missing or invalid access tokens return `401` with a `WWW-Authenticate: Bearer`
header; authenticated users without the required capability receive `403`.
Request errors use `{code, message}`. Malformed input, unsupported methods and unsupported
content types return `400`, `405` and `415` respectively, after any required authorization.
Server responses do not include exception messages or SQL diagnostics.
Response fields use camelCase, calendar dates use `YYYY-MM-DD`, and event timestamps
are ISO 8601 UTC strings. IMDb ratings are numbers (or `null` when unavailable).
Catalog pages are 1-based and return `{data, pageNumber, pageCount}`.

CORS is denied by default. Cross-origin browser clients must be allow-listed via
`zplex.cors.allowed-origins` (comma-separated, e.g. `ZPLEX_CORS_ALLOWED_ORIGINS=https://app.example.com`);
list complete origins, including the port when non-default. Spring Security owns this
allow-list for all routes. Native clients are unaffected.

`GET /api/config` returns genres, primary studios, years, and non-null rating labels
present in the caller's accessible titles. A denied library has empty option lists.
The separate `ratingRanks` field defines the full administrative rating scale, not
the caller's allowed ratings. Results are derived from PostgreSQL; only the internal
catalog validation snapshot is cached per library for up to one minute.
Valkey stores daily suggestion results and login rate-limit counters, not account
access decisions.

### Sessions and password changes

Sign-in creates a PostgreSQL session with a hard 30-day deadline. Access JWTs last
up to 15 minutes; the API checks the stable account ID, current permissions and active
session in PostgreSQL for each authenticated request. Valkey is not an authorization source.
`POST /api/auth/refresh` with `{ refreshToken }` replaces both tokens without extending
the session deadline. Store the new pair together and serialize refreshes. If a
rotation response is lost, sign in again rather than retrying the old token: reuse
revokes that session. Invalid, expired, reused and revoked refresh tokens return `401`.

`POST /api/auth/logout` revokes the current session; `POST /api/auth/logout/all` revokes
all sessions for the account. Neither takes a body. Capability and access changes revoke
the affected account's sessions. Expired sessions and their refresh records are removed in
bounded batches during auth activity.

`GET /api/auth/me` returns the authenticated account's profile and permissions.
`PUT /api/auth/me/password` with `{ currentPassword, newPassword }` changes the password,
returns `204`, and revokes all sessions, including the caller's. New passwords must be
at least eight characters and at most 72 UTF-8 bytes. `ADMIN_PASSWORD` is only for first
boot; the bootstrap admin changes its password via the self-service endpoint.

## Playback and download grants

Use the API access JWT to call `GET /api/stream/grant/{fileId}` (`STREAM`) or
`GET /api/download/grant/{fileId}` (both `STREAM` and `DOWNLOAD`). The API checks the active
session and the file's current library, rating, and blacklist rules. Missing or invalid
sessions return `401`, missing capabilities `403`, and missing or inaccessible files `404`.

The response is `{url, grant, tokenType, expiresAt}`. `expiresAt` is UTC and matches the
two-minute grant expiry. Send `Authorization: Bearer <grant>` to `url` on the Worker;
the URL itself is not a credential. Playback and download grants are not interchangeable.
To start another request after expiry, get a new grant from the API. Revocation prevents
new grants but does not invalidate ones already issued before their expiry or interrupt
an accepted transfer. See the [Worker guide](https://github.com/ZPlexLabs/zplex-stream#renewal-and-range-transfers)
for safe range retries.

## 📺 Watch state (`/api/me`)

Watch-state operations resolve the authenticated account's stable ID and never accept a
client-supplied username or user ID. Concurrent writes for one account are serialized in
PostgreSQL. Deleting the account also deletes its watch data and playlist items; recreating
the username starts with an empty account.

Progress and played updates require a playable movie or episode; watchlist adds require
a visible title. A show episode needs both season and episode numbers (season `0` is
allowed for specials). For movies omit both or set both to `0`. Inaccessible and missing
titles return the same `404`.

| Endpoint | Body / Response | Description |
|----------|-----------------|-------------|
| `PUT /api/me/progress` | `{ mediaType, tmdbId, seasonNumber?, episodeNumber?, progressMs, durationMs, completed? }` | Save position; known duration auto-marks played at ≥90%. Use `durationMs: 0` for unknown duration and `completed: true` when the player reports completion. |
| `GET /api/me/continue-watching` | `CursorPage<ContinueWatchingItem>` | Visible resume positions, newest first |
| `DELETE /api/me/continue-watching/{id}` | — | Hide the resume position without deleting its history (`404` if not the caller's entry) |
| `GET /api/me/history` | `CursorPage<ContinueWatchingItem>` | Watch history, including dismissed positions, newest first |
| `GET /api/me/watchlist` | `CursorPage<WatchlistItemResponse>` | Watchlist, newest first |
| `POST /api/me/watchlist` | `{ mediaType, tmdbId }` | Add a title to the watchlist (idempotent) |
| `DELETE /api/me/watchlist/{mediaType}/{tmdbId}` | — | Remove a title from the watchlist |
| `GET /api/me/played` | `CursorPage<PlayedResponse>` | Played titles, newest first |
| `POST /api/me/played` | `{ mediaType, tmdbId, seasonNumber?, episodeNumber? }` | Mark a title as played (idempotent) |
| `DELETE /api/me/played/{mediaType}/{tmdbId}?seasonNumber=&episodeNumber=` | — | Unmark a title as played |

Marking played hides the resume position but preserves history. Unmarking does not
restore a hidden position. Saving new progress makes unfinished playback visible again
without clearing played status. A known `durationMs` must be at least `progressMs`.

List reads accept `limit` (1–100, default 25) and an optional opaque `cursor`. A
`CursorPage` has `{data, nextCursor}`; pass `nextCursor` back to the same endpoint
until it is `null`. Refresh from the first page after writes or access changes.
Each item referring to a title includes `media: {title, posterPath}`. Missing and
inaccessible entries are omitted before pagination without deleting stored data.

Movie/show browse pages, title details, seasons, and episodes include `watchState`:
`played` plus nullable `progress` (position, duration, episode numbers, last update,
and resume visibility). Show-level state considers only regular episodes with a
file. Season-level state considers playable episodes within that season. A show
or season with no eligible episodes is not played.

`GET /api/tvshows/{tmdbId}/next-up` returns an accessible unplayed regular episode.
It prefers the most recent visible resume entry, otherwise the first unplayed
episode in season and episode order. It returns `204` when none remains and `404`
for missing or inaccessible shows.

### Playlists (`/api/me/playlists`)

User-owned, ordered playlists (tables `playlist`, `playlist_item`), all scoped to the caller:

| Endpoint | Body / Response | Description |
|----------|-----------------|-------------|
| `GET /api/me/playlists` | `CursorPage<PlaylistResponse>` | List playlists, newest-updated first |
| `POST /api/me/playlists` | `{ name }` → `PlaylistResponse` | Create a playlist (`201`) |
| `GET /api/me/playlists/{playlistId}` | `PlaylistDetailResponse` | Playlist metadata, one page of ordered `items`, and `nextCursor` (`404` if not theirs) |
| `PUT /api/me/playlists/{playlistId}` | `{ name }` | Rename (`204`/`404`) |
| `DELETE /api/me/playlists/{playlistId}` | — | Delete playlist + its items (`204`/`404`) |
| `POST /api/me/playlists/{playlistId}/items` | `{ mediaType, tmdbId }` | Append a title (idempotent; `204`/`404`) |
| `DELETE /api/me/playlists/{playlistId}/items/{itemId}` | — | Remove a title (`204`/`404`) |
| `PUT /api/me/playlists/{playlistId}/items/order` | `{ itemIds: [...] }` | Reorder every visible item exactly once; hidden items keep their positions (`204`, `400` for invalid lists, `404` if not theirs) |

> All `/api/me/**` endpoints require the `VIEW` capability (enforced in `SecurityConfig`).

---

Catalog pagination counts use the selected sort field for null exclusion and return
stable results with nulls last. `pageNumber` starts at 1; `pageSize` defaults to 25 and
must be between 1 and 100. `RANDOM` is not supported. Catalog `filterBy` accepts
`genres(...)`, `studios(...)`, `years(...)` and `parentalRatings(...)`. Rating values
are case-insensitive and can include spaces, for example `parentalRatings("Not Rated", PG-13)`.
Use `q` (up to 120 characters) for a case-insensitive literal title match. Use
`playstate(played|unplayed|any)` for movies or shows and
`status(continuing|ended|any)` for shows only. A show is played when all of its
regular episodes with files have been played and at least one exists. Unclassified
show statuses match neither `continuing` nor `ended`. Access, search and filter
restrictions apply to both page counts and results. Invalid filters return `400`.

### Collections and people

The following authenticated catalog routes use `pageNumber` (default 1) and
`pageSize` (default 25, max 100). Counts and titles exclude denied libraries,
ratings, and blacklisted titles.

| Endpoint | Returns |
|----------|---------|
| `GET /api/catalog/collections` | Movie collection IDs and visible title counts |
| `GET /api/catalog/collections/{collectionId}/titles` | Visible movies in release-year order |
| `GET /api/catalog/people?q=` | Cast and crew names, images and visible title counts; `q` matches names literally, ignoring case |
| `GET /api/catalog/people/titles?personKey=` | Visible movie and show credits for the returned person key |

Sync stores collection membership but not a collection name. Credits have names,
not stable person IDs, so matching trimmed names (ignoring case) are grouped together.

## 📦 Requirements

- Java 21+
- Maven 3.9+
- PostgreSQL 19
- Redis

---

## ⚙️ Configuration

The application is configured through environment variables and Spring Boot properties.
The list below reflects what the runtime currently requires.

### ✅ Required environment variables

| Variable | Description | Example |
|----------|-------------|---------|
| `ADMIN_PASSWORD` | Required only when provisioning the first admin. | `replace-with-a-private-password` |
| `SECRET_KEY` | HS256 signing key (at least 32 UTF-8 bytes) for access JWTs. | `replace-with-a-private-key-at-least-32-bytes` |
| `STREAM_GRANT_SECRET` | Separate stream-grant signing key (at least 32 UTF-8 bytes), matching the Worker and different from `SECRET_KEY`. | `different-stream-secret...` |
| `ZPLEX_DATABASE_URL` | Database URL without `jdbc:` prefix. | `postgresql://localhost:5432/zplex` |
| `ZPLEX_DATABASE_USERNAME` | Database username. | `zplex_user` |
| `ZPLEX_DATABASE_PASSWORD` | Database password. | `mypassword` |
| `REDIS_HOST` | Redis/Valkey hostname. | `redis` |
| `REDIS_PORT` | Redis/Valkey port. | `6379` |

### ⚙️ Optional environment variables

| Variable | Description | Default |
|----------|-------------|---------|
| `ZPLEX_STREAM_HOST` | Public HTTPS origin of deployed `zplex-stream`, required for grant issuance. | No grants (`503`) |
| `ZPLEX_CORS_ALLOWED_ORIGINS` | Comma-separated browser origins for CORS allow-list. | Deny all browser origins |
| `ZPLEX_API_DOCS_ENABLED` | Enable Swagger UI and OpenAPI endpoints. When enabled they are public. | `false` |
| `ZPLEX_DATABASE_SSL_MODE` | PostgreSQL JDBC `sslmode`. Use `disable` only for isolated local development. | `require` |
| `ZPLEX_REDIS_TLS_ENABLED` | Whether the Lettuce connection uses TLS. Use `false` only locally. | `true` |
| `REDIS_USERNAME` / `REDIS_PASSWORD` | Valkey credentials when authentication is enabled. | Unset locally |
| `ZPLEX_SHOW_SQL` | Enable Hibernate SQL logging for local diagnosis. | `false` |

**Spring Boot Properties (auto-configured in `application.properties`):**

```properties
spring.datasource.url=jdbc:${ZPLEX_DATABASE_URL}?sslmode=${ZPLEX_DATABASE_SSL_MODE:require}
spring.datasource.username=${ZPLEX_DATABASE_USERNAME}
spring.datasource.password=${ZPLEX_DATABASE_PASSWORD}
spring.jpa.hibernate.ddl-auto=validate
spring.jpa.show-sql=${ZPLEX_SHOW_SQL:false}
spring.jpa.properties.hibernate.jdbc.time_zone=UTC
````

For an isolated local database and Valkey, set `ZPLEX_DATABASE_SSL_MODE=disable` and
`ZPLEX_REDIS_TLS_ENABLED=false` before starting the API. Keep TLS enabled for remote services.
Hibernate reads and writes timestamps in UTC; API instants are emitted in UTC.`

Database migrations are not run by the API deployment pipeline. Apply the API-owned
migrations separately, and run the catalog migration workflow in
[zplex-sync](https://github.com/ZPlexLabs/zplex-sync) when needed. The Sync workflow
does not apply API migrations. Hibernate validates the result at startup instead of
modifying the database. Apply `002_auth_sessions.sql` before upgrading
to the PostgreSQL session model. Tokens issued by older versions do not carry a session ID;
users must sign in again. Apply `003_watch_state_ownership.sql` before the watch-state release.
Its foreign keys validate existing relationships; review and reconcile any orphaned
records before retrying a failed migration. The migration does not silently delete them.

API migration files `001` through `003` can also be executed as complete scripts in a
SQL editor, in order, and rerun. Each file is atomic; existing objects are retained.
Watch-state legacy initialization runs only when `resume_visible` is first added,
so reruns do not change later playback decisions. Existing objects must have their
expected definitions; these scripts do not repair arbitrary schema drift.
Manual API migration execution does not record migration versions. The Sync migration
ledger tracks catalog migrations only; do not insert API version rows manually.

#### Database runtime permissions

Use a separate API database login, such as `zplex_api` (an existing dedicated
login is also fine). Configure it through `ZPLEX_DATABASE_USERNAME` and
`ZPLEX_DATABASE_PASSWORD` in the API deployment, not through the migration admin
secrets. This PostgreSQL login is unrelated to application users or `ADMIN_PASSWORD`.

The shared database has three responsibilities:

| Login | Responsibility |
|---|---|
| `zplex_admin` | Own catalog objects and apply catalog migrations using `ZPLEX_DATABASE_ADMIN_USER` / `ZPLEX_DATABASE_ADMIN_PASSWORD` in the Sync migration workflow. |
| `zplex_sync` | Read/write catalog data and execute materialized-view refresh functions; no access to account data. |
| `zplex_api` (or existing API login) | Read catalog data and manage accounts, sessions, and user-owned playback data; no catalog writes or schema changes. |

See the [Sync setup guide](https://github.com/ZPlexLabs/zplex-sync#database-users-and-permissions-postgresql-19)
for catalog role creation and ownership. The Sync workflow provisions catalog
grants, not grants on API tables or their sequences. The API schema owner must
manage the required API grants separately. Both runtimes need database `CONNECT`
and schema `USAGE`.

The API grants follow current repository/service operations, not blanket CRUD:

| Objects | API privileges | Code requiring them |
|---|---|---|
| `files`, `movies`, `shows`, `seasons`, `episodes`, `genres`, `studios`, movie/show casts and crews, both materialized views | `SELECT` | Catalog browsing, filters, stream-grant file checks, details and next-up. External links are already materialized in detail views; no direct external-link table grant is needed. |
| `users`, `auth_sessions` | `SELECT, INSERT, UPDATE, DELETE` | Account creation/edit/removal, pessimistic account/session locks, session creation/revocation/expiry cleanup. |
| `auth_refresh_tokens` | `SELECT, INSERT, UPDATE` | Rotation and reuse detection; deletion cascades from `auth_sessions`. |
| `refresh_tokens` (legacy) | `DELETE`, plus `SELECT (user_id)` | Only legacy-token cleanup in `UserService.deleteUser`; no inserts, token reads, or identity sequence access. |
| `user_blacklist`, `played`, `watchlist` | `SELECT, INSERT, DELETE` | Add/check/remove entries; current services do not update these rows. |
| `watch_progress`, `playlist`, `playlist_item` | `SELECT, INSERT, UPDATE, DELETE` | Progress updates, resume decisions, playlist edits and item reordering. |
| Identity sequences for `watch_progress`, `played`, `watchlist`, `playlist`, `playlist_item` | `USAGE` | JPA `IDENTITY` inserts. Provisioning resolves actual sequence names from their tables. |
| `fetch_titles_for_today`, `catalog_candidates`, `search_catalog_media`, `count_catalog_media` (current signatures) | `EXECUTE` | Suggestions and catalog queries; functions run with caller permissions. |
| Migration ledger, refresh functions and materialized-view `MAINTAIN` | None | Administrative/indexing work, never API runtime work. |

Evidence: [authentication/session SQL](auth/src/main/java/zechs/zplex/auth/service/TokenService.java),
[account/legacy-token deletion](auth/src/main/java/zechs/zplex/auth/service/UserService.java),
[catalog queries](media/src/main/java/zechs/zplex/media/repository/MediaRepository.java), and
[user-data services](userdata/src/main/java/zechs/zplex/userdata/service/).

Consult the Sync setup guide for catalog provisioning and ownership checks. Review
and extend the API grants when API schema changes introduce new runtime operations.

Do not grant the API schema `CREATE`, migration-ledger access, materialized-view
refresh rights, object ownership, or membership in `zplex_admin`. It needs neither
`SUPERUSER` nor `CREATEDB`, `CREATEROLE`, `REPLICATION`, or `BYPASSRLS`.
Hibernate validates the schema; it does not require migration permissions.
These roles separate services, not individual app users: the API login can access
all application accounts. Per-account access remains enforced by API authorization,
not PostgreSQL row-level security.

### 📂 Streaming from Google Drive

Set `ZPLEX_STREAM_HOST` to the [Worker](https://github.com/ZPlexLabs/zplex-stream)
origin (no path or credentials). Keep `STREAM_GRANT_SECRET` the same in both services,
and deploy the matching API and Worker together.

---

## ▶️ Running the Application

### 1. Clone the repo

```bash
git clone https://github.com/<your-username>/zplex-api.git
cd zplex-api
```

### 2. Set environment variables

Create a `.env` file (or export vars manually):

```bash
ADMIN_PASSWORD=replace-with-a-private-password
SECRET_KEY=replace-with-a-private-key-at-least-32-bytes
STREAM_GRANT_SECRET=replace-with-separate-secret-at-least-32-bytes
ZPLEX_DATABASE_URL=postgresql://localhost:5432/zplex
ZPLEX_DATABASE_USERNAME=zplex_user
ZPLEX_DATABASE_PASSWORD=mypassword
REDIS_HOST=localhost
REDIS_PORT=6379
REDIS_USERNAME=default
REDIS_PASSWORD=mypassword
# Optional (recommended when stream worker is deployed)
ZPLEX_STREAM_HOST=https://zplex-stream.**.workers.dev
# Optional (browser clients only)
ZPLEX_CORS_ALLOWED_ORIGINS=https://app.example.com
```

### 3. Build & run

```bash
./mvnw clean package
java -jar api/target/zplex-api-1.0.0.jar --server.port=62942
```

### Production container (Render)

The image uses a non-root runtime user, UTC, and digest-pinned Java 21 base images.
It listens on Render's `PORT` (defaults to `8080`) and checks `/health` locally.
Configure `/health` as Render's health check path as well; no external keep-alive is
needed. JVM defaults use up to 50% of the container memory for heap and two available
processors; override `JAVA_TOOL_OPTIONS` only if the service size requires it.

GitHub Actions runs CI before publishing `sha-<full commit SHA>` and, for the current
main commit, `latest`. After a successful main-branch push, it asks Render to deploy
the published image digest; stale runs do not trigger deployment. Manual workflow
runs publish images but do not deploy.

Configure Render as an image-backed service for the same Docker Hub repository,
and set its deploy hook URL as the GitHub Actions secret `RENDER_DEPLOY_HOOK_URL`.
Keep the hook URL private and provide runtime secrets through Render, not image
build arguments. Render accepting the hook means the deployment started or was
queued, not that it succeeded; check the Render deploy status and `/health`.

The workflow does not run or wait for database migrations. Apply any required API
and catalog migrations separately; investigate and correct failed deployments
manually. For rollback, select a previously published digest that remains available
in the registry.

---

## 🛠 Development

Run directly with Maven:

```bash
./mvnw spring-boot:run -pl api
```

Pull requests, including Renovate updates, run `sh ./mvnw -B -ntp clean verify` on
JDK 21 and build the production Dockerfile without publishing an image. The existing
tests cover the filter parser; they do not exercise API endpoints or external services.
The image-publishing workflow reuses `.github/workflows/ci.yml` before publishing on
pushes and manual runs; pull requests do not publish images.

---

## 📚 Tech stack & dependencies

Multi-module Maven project (modules: `api`, `auth`, `common`, `config`, `filter-parser`,
`health`, `media`, `movies`, `suggestions`, `tvshows`, `userdata`). Requires **JDK 21** (set
`JAVA_HOME` to a 21 JDK if the system default is older).

| Dependency | Version | Notes |
|------------|---------|-------|
| Spring Boot | **4.1.0** | Upgraded from 3.5.5 → 4.x (Spring Framework 7 / Security 7). Builds clean, no code changes needed. |
| springdoc-openapi | 3.1.0 | Spring Boot 4 compatible line (was 2.8.x for Boot 3) |
| jjwt (io.jsonwebtoken) | 0.13.0 | JWT signing/verification |
| gson | 2.14.0 | JSON serialization |
| antlr4 | 4.13.2 | filter-parser DSL grammar |
| postgresql | managed by Boot BOM (42.7.x) | JDBC driver |

Build gate: `sh ./mvnw -q -DskipTests package`.

> Note: the `json.version` property in the parent POM is currently unused (no `org.json`
> dependency references it).

---


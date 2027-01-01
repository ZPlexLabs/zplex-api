# API guide

This guide describes client-facing behavior. For local setup, see the
[developer guide](development.md); for runtime settings, see
[configuration](configuration.md).

When `ZPLEX_API_DOCS_ENABLED=true`, the public Swagger UI is available at
`/swagger-ui/index.html` and the OpenAPI definition at `/v3/api-docs`. Keep
these endpoints disabled unless public access is intended.

## Sign in

Send `POST /api/auth/login` with `{username, password}` to receive
`{accessToken, refreshToken, tokenType}`. Send the access token as
`Authorization: Bearer <accessToken>` on authenticated requests. On first
startup, the bootstrap account's username is `admin` and its password is the
configured `ADMIN_PASSWORD`; changing that environment variable later does not
reset the account.

## Admin user management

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
`GET /api/config/capabilities` lists the supported capabilities.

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

## Watch state (`/api/me`)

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

## Catalog browsing and filtering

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

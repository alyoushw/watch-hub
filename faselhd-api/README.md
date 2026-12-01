> **Publisher corrected:** the active migration target is `https://web12112x.faselhdx.buzz/`. The old `faselhd.courses` data is archived and disabled during validation. See `SOURCE-MIGRATION.md`; earlier counts below describe the rejected publisher, not the corrected site.

# FaselHD API — independent catalog

This project lives only on branch `faselhd-api`, under `faselhd-api/`.
It does not modify or connect to the official Watch Hub application or its server.

## Run and configure

Python 3.11+:

```sh
pip install -r requirements.txt
uvicorn app:app --host 0.0.0.0 --port "${PORT:-8000}" --workers 1
```

Set these secrets in the existing service's environment, never in Git:

| Variable | Purpose |
|---|---|
| `DATABASE_URL` | PostgreSQL connection URL. Both `postgres://` and `postgresql://` are supported with psycopg. SQLite is a local development fallback only. |
| `ADMIN_API_KEY` | Strong random server-side key for all writes, sync, TMDB access and playback. |
| `TMDB_ACCESS_TOKEN` | TMDB API Read Access Token; alternatively `TMDB_API_KEY`. |
| `REFERENCE_SYNC_ENABLED` | Set `true` to crawl public reference catalog metadata, without player extraction. |
| `REFERENCE_SYNC_LIMIT` | Metadata pages refreshed per interval (default 50, maximum 100). |
| `DATABASE_EXPIRES_AT` | Optional expiry date reported by `/health`; does not extend database lifetime. |
| `SYNC_INTERVAL_SECONDS` | Refresh interval, default 21600 (six hours), minimum 300. |
| `PERSISTENT_STORAGE` | Set `true` only for SQLite on an actual persistent mounted disk; does not create storage. |

Startup creates tables, adds TMDB descriptive fields to the previous schema, and creates unique indexes. Existing duplicate natural identities cause startup to fail instead of silently deleting data. Resolve duplicates before retrying. Backup the previous database before deploying. No automatic deletion occurs.

**Production prerequisites:** use an existing durable PostgreSQL database or supply a new durable database URL. Do not use SQLite on Render's ephemeral filesystem. Render's free PostgreSQL expires after 30 days and is not a permanent database. No paid resource is provisioned by this repository. `/health` reports the configured storage type; `persistent` describes configuration, not a backup/retention guarantee.

## API

Interactive OpenAPI: `/docs`, schema: `/openapi.json`.

| Method | Path | Purpose |
|---|---|---|
| GET | `/health` | Database connection, persistence configuration and TMDB configuration presence |
| GET | `/api/v1/stats` | Counts of titles, movies, series, seasons, episodes, sources |
| GET | `/api/v1/titles?kind=movie&q=title&limit=50&offset=0` | List/search; `kind` is optional (`movie` or `series`) |
| GET | `/api/v1/titles/{id}` | Title detail with TMDB metadata |
| GET | `/api/v1/series/{id}/seasons` | Seasons derived from imported episodes |
| GET | `/api/v1/series/{id}/episodes` | All series episodes |
| GET | `/api/v1/series/{id}/seasons/{season}/episodes` | Season episodes |
| GET | `/api/v1/playback/{id}` | Authorized movie/episode playback records; key required |
| PUT | `/api/v1/admin/titles` | Upsert a title; key required |
| PUT | `/api/v1/admin/episodes` | Upsert an episode; key required |
| PUT | `/api/v1/admin/sources` | Upsert a rights-cleared HTTPS source; key required |
| POST | `/api/v1/admin/import` | Atomic JSON batch import; key required |
| GET | `/api/v1/admin/tmdb/search?q=title&kind=movie` | Search TMDB for an explicit match; key required |
| POST | `/api/v1/admin/tmdb/import` | Import a chosen TMDB movie or series, including its seasons' episodes; key required |
| POST | `/api/v1/admin/reference/sync?limit=50` | Import oldest/unseen reference pages from public movie/series sitemaps; key required |
| GET | `/api/v1/admin/export` | Export catalog JSON for backup/migration; key required |
| POST | `/api/v1/admin/sync` | Refresh all linked titles and episodes; key required |
| GET | `/api/v1/admin/status` | Counts, last sync outcome and process-local refresh lock; key required |

Protected endpoints require header `x-api-key: <ADMIN_API_KEY>`. Use these from a trusted backend. Do not place the administrator key in an APK, JavaScript bundle, logs or repository. Public list and detail endpoints need no key. Native clients use the public read-only `/api/v1/watch/{id}` and `/api/v1/watch/{id}/resolve` endpoints described below. They require no administrator credential. The official backend has not been changed.

## Import metadata and owned/licensed playback

First search TMDB and confirm the match; do not guess from translated titles. Then POST:

```json
{"kind":"series","tmdb_id":123}
```

TMDB is a metadata provider, not a film/video distributor. Metadata imports do not create playback URLs. Respect TMDB terms and required attribution in any client displaying its data. Image paths are relative TMDB image paths.

To import your own catalog, POST `/api/v1/admin/import` with:

```json
{
  "titles": [{"id":"owned-film-1","kind":"movie","title":"My licensed film","year":2026}],
  "episodes": [],
  "sources": [{"id":"owned-source-1","item_id":"owned-film-1","url":"https://your-authorized-cdn.example/film.mp4","rights_reference":"Your license/permission record"}]
}
```

This is a schema example, not an available film or working URL. Sources may target movies or episodes, not a series container. `rights_reference` must identify the operator's permission/license; the API validates presence, not legal authenticity. It neither extracts third-party players nor bypasses restrictions. The operator explicitly authorized use of their site's published sources in this conversation. That authorization is recorded in imported source references; it is not inferred merely from public visibility.

Batch limits: 500 titles, 10,000 episodes, 10,000 sources. Invalid references or identity conflicts roll back the entire batch. Response includes inserted/updated counts and original-to-canonical `ids`. Stable TMDB identity, `(series_id, season, episode)`, and `(item_id, url)` prevent duplicates even when caller IDs change. Without a TMDB ID, callers must reuse stable title IDs; title-name similarity is not treated as proof of identity.

## Automatic updates and limits

A single-worker process refreshes linked TMDB titles and episodes every configured interval. The worker checks persisted last-success timestamps on startup and every minute, and refreshes when the configured interval is overdue; use `/admin/sync` for an immediate run. A sleeping free service catches up when it next wakes. When `REFERENCE_SYNC_ENABLED=true`, each run additionally discovers movie/series URLs from the reference sitemap and processes unseen/oldest pages first. Stable page-derived IDs prevent duplicates. Only explicitly listed seasons and episode numbers are imported; player code, embeds and video URLs are never extracted. Metadata from this reference is unverified, with `source_url` and `metadata_provider` identifying its origin. Different translated/source pages may represent the same real work; they require confirmed TMDB linkage before merging. Reference refresh preserves manually attached TMDB identity. No automatic title-to-TMDB guessing occurs. New owned-source batches should be pushed by the licensed content provider to `/admin/import`. Published source records refresh on demand, and direct provider URLs are resolved again when selected. Arbitrary external feeds are not fetched.

Run one worker/instance: refresh locking is process-local. On a free Render service, the refresh worker stops while the service sleeps; this is not a guaranteed wall-clock schedule. No paid cron or wake-up service was created. Refresh errors are recorded in `/admin/status`; a later run retries. HTTP 503 indicates missing TMDB configuration; 502 indicates an upstream failure. The server preserves existing playback sources during TMDB updates.

## Watch Hub private-version integration

Base URL: `https://faselhd-api-xdl2.onrender.com` (verify deployed version via `/openapi.json` before enabling new routes).

1. Configure only the private application build's content API base URL.
2. Use `/api/v1/titles?kind=movie` or `kind=series`; paginate until a page is empty. Keep the returned string `id`, `kind`, and `tmdb_id` as separate fields.
3. Fetch title details and series seasons/episodes from the routes above.
4. For a movie or episode, call `/api/v1/watch/{id}` for source choices, then POST `/api/v1/watch/{id}/resolve?source_id=...`. Launch the internal player only when the returned direct `sources` list is non-empty; never pass an embedded HTML URL as video.
5. Pass the verified returned HTTPS URL and its `referer` header to the internal player. CDN-specific DRM, headers, signed-URL renewal, subtitles and player compatibility require validation with the actual licensed provider; they are not inferred from the metadata.
6. Render TMDB metadata with the required TMDB attribution. No changes to the official app/server are included.

## Validation recorded 2026-12-01

Local live Uvicorn HTTP checks cover every route, authentication rejection, invalid source rejection, atomic rollback, identity conflicts, deduplication, and SQLite retention across a process restart. Fixtures are temporary and are not real imports. Actual TMDB retrieval, PostgreSQL, production persistence and licensed video playback remain unverified until the required credentials/storage/provider are configured. See `STATUS.md` for the deployment handoff.


## Existing Render service and temporary database

`render.yaml` is scoped only to `faselhd-api` and `faselhd-catalog`. Adopt the matching existing resources rather than creating a duplicate service. It configures the internal database URL through `fromDatabase`, keeps both plans free, adds `/health` readiness checks, and enables reference metadata refresh. Existing administrator/TMDB environment variables are preserved. Do not apply it to the official Watch Hub service.

The free database created on 2026-12-01 expires **2026-12-31**. This is restart-safe storage during the free database lifetime, not permanent storage. Export `/api/v1/admin/export` before expiry and import into a durable database. No paid upgrade is authorized or configured. The current deployment and counts must be checked at `/health`, `/api/v1/stats`, and `/api/v1/admin/status`; code or a Blueprint file alone does not confirm deployment success.

## Playback integration (0.5.0, owner-authorized site)

The operator authorized importing their published playback sources on 2026-12-01. Published buttons/iframes are now imported for each movie and episode. An iframe is stored as `transport=embed`, not mislabeled as MP4. A player resolver reads ordinary public literal video configuration and verifies a bounded media prefix. It does not execute obfuscated scripts, bypass DRM, solve CAPTCHAs or evade provider restrictions. Some embedded hosts will not yield a native stream; those return an unavailable result rather than opening an external browser.

- `POST /api/v1/admin/playback/sync?limit=200`: refresh oldest/unseen movie/episode source pages (admin key). Successful refresh replaces only stale auto-managed sources; manual sources and existing records survive fetch/parse failure.
- `GET /api/v1/watch/{item_id}`: public source choices, without management credentials or treating embedded pages as video.
- `POST /api/v1/watch/{item_id}/resolve?source_id=...`: public read-only resolution of a stored source belonging to that item. Only verified direct media appears in `sources`; `status=unavailable` means do not launch a player. `referer` must be passed as the native player's HTTP `Referer` header. Direct URLs can expire: resolve again before playback/retry.
- `GET /api/v1/playback/{id}?refresh=true`: administrator source records/refresh; native clients should use `/watch` instead.
- `POST /api/v1/admin/site-update` with `{ "url": "https://faselhd.courses/movies/.../" }`: persist a site-change notification. The background worker processes queued notifications, importing metadata and refreshing the affected movie/episode sources. Series notifications also queue their episode pages. Failed jobs retry after five minutes; repeated URL notifications coalesce.

`wordpress/faselhd-api-sync.php` is the installable WordPress plugin source. Install it on the operator's site, then enter **this independent service's** ADMIN_API_KEY in WordPress Settings → FaselHD API. Save/publish and relevant metadata changes enqueue delivery with bounded retries. This plugin is **not installed merely by deploying the API**: WordPress admin access is needed. Delivery depends on WP-Cron; processing runs while the free Render service is awake. This provides eventual change propagation, not a guaranteed instant push while either service is asleep. A five-minute sitemap watcher also detects standard published changes without installing the plugin, while the API is awake. Confirmed 404/410 pages are hidden and their auto-managed playback records removed; catalog records are retained for reversible restoration. Metadata-only changes that do not alter sitemap timestamps can be pushed by the plugin or refreshed on demand.

Native choices are prepared progressively and only device-probed direct streams appear as ready options. If a provider binds a stream to the client session/IP, the private app can read the ordinary published embed configuration on the device, retain its anonymous cookies in memory, verify the stream there, and launch the same internal player; it does not execute scripts or bypass challenges.

The private Android build adds the play button on its existing title detail page, episode selection, and a dark server bottom sheet. It launches the existing `PlayerActivity` only for direct video/HLS responses, passing media HTTP headers in memory. Unknown qualities are not invented. Sources with multiple HLS renditions offer their actual reported resolutions. TMDB-linked entries match by ID; otherwise the viewer confirms the source catalog title. Temporary native URLs are not persisted as replayable history entries. This does not add a Fasel button to the stable build (`IS_PREVIEW` guard), change its application ID, or publish a stable release.

The free PostgreSQL expiry remains 2026-12-31. No WordPress credentials, API key or provider session URL is committed.

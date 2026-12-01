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
| POST | `/api/v1/admin/sync` | Refresh all linked titles and episodes; key required |
| GET | `/api/v1/admin/status` | Counts, last sync outcome and process-local refresh lock; key required |

Protected endpoints require header `x-api-key: <ADMIN_API_KEY>`. Use these from a trusted backend. Do not place the administrator key in an APK, JavaScript bundle, logs or repository. Public list and detail endpoints need no key. There is no public playback credential in this version: Watch Hub must request playback through its own authenticated backend/proxy. The official backend has not been changed.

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

This is a schema example, not an available film or working URL. Sources may target movies or episodes, not a series container. `rights_reference` must identify the operator's permission/license; the API validates presence, not legal authenticity. It neither extracts third-party players nor bypasses restrictions. No rights-cleared feed or operator-owned videos were supplied with the project; no source is presumed licensed because it is publicly visible on the reference site.

Batch limits: 500 titles, 10,000 episodes, 10,000 sources. Invalid references or identity conflicts roll back the entire batch. Response includes inserted/updated counts and original-to-canonical `ids`. Stable TMDB identity, `(series_id, season, episode)`, and `(item_id, url)` prevent duplicates even when caller IDs change. Without a TMDB ID, callers must reuse stable title IDs; title-name similarity is not treated as proof of identity.

## Automatic updates and limits

A single-worker process refreshes linked TMDB titles and episodes every configured interval. The first automatic run occurs after that interval; use `/admin/sync` for an immediate run. No new unrelated titles are discovered automatically. New owned-source batches should be pushed by the licensed content provider to `/admin/import`. Expiring playback URLs need fresh provider batches; this version does not renew them or fetch arbitrary feeds.

Run one worker/instance: refresh locking is process-local. On a free Render service, the refresh worker stops while the service sleeps; this is not a guaranteed wall-clock schedule. No paid cron or wake-up service was created. Refresh errors are recorded in `/admin/status`; a later run retries. HTTP 503 indicates missing TMDB configuration; 502 indicates an upstream failure. The server preserves existing playback sources during TMDB updates.

## Watch Hub private-version integration

Base URL: `https://faselhd-api-xdl2.onrender.com` (verify deployed version via `/openapi.json` before enabling new routes).

1. Configure only the private application build's content API base URL.
2. Use `/api/v1/titles?kind=movie` or `kind=series`; paginate until a page is empty. Keep the returned string `id`, `kind`, and `tmdb_id` as separate fields.
3. Fetch title details and series seasons/episodes from the routes above.
4. For a movie or episode, request playback via a trusted private backend, which calls `/api/v1/playback/{id}` with the server-side key. Empty list means no authorized source is available; show that state honestly.
5. Pass the returned HTTPS URL to the player. CDN-specific DRM, headers, signed-URL renewal, subtitles and player compatibility require validation with the actual licensed provider; they are not inferred from the metadata.
6. Render TMDB metadata with the required TMDB attribution. No changes to the official app/server are included.

## Validation recorded 2026-12-01

Local live Uvicorn HTTP checks cover every route, authentication rejection, invalid source rejection, atomic rollback, identity conflicts, deduplication, and SQLite retention across a process restart. Fixtures are temporary and are not real imports. Actual TMDB retrieval, PostgreSQL, production persistence and licensed video playback remain unverified until the required credentials/storage/provider are configured. See `STATUS.md` for the deployment handoff.

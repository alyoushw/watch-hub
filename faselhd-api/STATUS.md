# Delivery status — 2026-12-01

## Implemented on isolated faselhd-api branch

- Compatible schema migration with TMDB descriptions and image paths.
- Unique natural identities for titles, episodes and playback sources.
- Atomic validated batch upserts and canonical ID mappings.
- Metadata import from explicitly selected TMDB IDs, including series episodes.
- Background refresh, manual refresh and refresh outcome reporting.
- Season/detail/statistics endpoints and private Watch Hub integration instructions.

## Verified

33 local HTTP checks against live Uvicorn passed: all routes, access control, validation, duplicate handling, rollback, restart retention on local SQLite. TMDB routes return 503 when credentials are absent. No fixture was sent to production. No persistent test/CI/workflow files were added.

Existing production service responded to `/health` with `{"status":"ok"}`. `/api/v1/titles` returned `[]` before changes. Its published OpenAPI was version 0.1.0. Root `/` returned 404; it is not a health endpoint.

## Outstanding blockers

- Render connector reported no selected workspace and explicitly requires user confirmation. The available workspace is `My Workspace` (`tea-dbo8d8m7bikc7387tmh0`). Resource inspection, deployment configuration and manual deploy were not performed without that confirmation.
- Production environment variables, existing database and service plan have not been inspected. Actual PostgreSQL configuration and credentials still need verification after workspace confirmation.
- No TMDB credential was provided to the local runtime. Real upstream imports remain untested. Do not assume the production service is missing a credential until its configuration is inspected.
- No owned/licensed playback feed or videos were supplied. No external playback extraction was performed.
- Render free PostgreSQL expires after 30 days; do not claim it is permanent. Use an existing durable database or arrange a suitable free external database; any paid resource requires explicit user approval.
- The background worker runs only while the web process is awake. A free sleeping service cannot guarantee scheduled refreshes.

## Counts from this execution

Real movies imported: **0**. Real series imported: **0**. Real episodes imported: **0**. Authorized playback sources added: **0**. Local fixtures are excluded.

No paid services created. No official application/server files changed. Code readiness and local tests do not mean the production service has been deployed or the end-to-end system is ready.

# Delivery status — updated 2026-12-01

Changes are restricted to `faselhd-api/` on the `faselhd-api` branch. The official app and original service are excluded.

## Confirmed before this deployment

- Catalog version 0.2.0 was deployed automatically by Render at commit `7cafff1`.
- Render workspace authorized by the owner: `My Workspace`.
- Isolated free service: `srv-dc789g68bjmc73fd193g`.
- Isolated free PostgreSQL 17 instance: `dpg-dc78hidg1s2s73arb200-a`, Virginia.
- Database expires 2026-12-31; no paid service or permanent retention is claimed.
- Local live HTTP validation passed 33 checks, including restart retention on SQLite. Temporary test fixtures are excluded from real import counts.

## This release

- Render configuration uses an internal PostgreSQL reference, no credentials in Git.
- Public reference metadata importer discovers movie/series sitemaps and records source URLs. It imports listed episode numbers and never extracts playback players.
- Automatic metadata refresh processes oldest/unseen pages, with manual bounded refresh, status and JSON export.
- TMDB import/search is implemented but needs the operator's own TMDB credential; no credential was found configured on the service.
- No owned/licensed playback feed was supplied. Authorized playback source count remains zero unless a provider is added separately.

## Validation after database connection

26 additional production HTTP checks passed against the real PostgreSQL service, including import/upsert of a real source series and its five listed episodes, authentication, export, season queries and duplicate rejection. No invalid fixture records were stored in production. A follow-up fix makes scheduled refresh use persisted timestamps so it catches up when the free service wakes. Metadata fetching is bounded to two parallel upstream requests.

## Live outcome

Consult `/health` for actual configured storage/version capability, `/api/v1/stats` for real counts, and protected `/api/v1/admin/status` for reference import progress. A committed configuration is not proof that a Blueprint was applied. The final conversation report records the deployment and counts verified after this commit.

## Remaining requirements

Durable storage beyond the free database expiry, a TMDB credential, and a licensed playback provider remain operator dependencies. A sleeping free web service cannot guarantee wall-clock scheduling. A reference listing does not prove video rights or TMDB accuracy. See README.md for private Watch Hub integration and backup/migration instructions.

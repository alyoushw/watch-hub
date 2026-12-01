# Publisher replacement — pending validation

The operator corrected the reference publisher on 2026-12-01:
https://web12112x.faselhdx.buzz/

The earlier faselhd.courses dataset is archived in the existing database, not imported from the corrected site. During SOURCE_MIGRATION_PENDING=true, public catalog and playback operations are disabled, active counts are zero, and historical counts are labeled legacy_archive_counts. Background jobs cannot refresh the rejected publisher. No catalog records have been deleted.

SOURCE_PROBE_ENABLED=true performs a bounded read-only connection check from the existing Render service. It records the response status and public page structure, does not execute scripts, and stops on a challenge or access denial. /health exposes the validation result. A changed base URL is not sufficient to support a different publisher's HTML/player format.

Do not clear SOURCE_MIGRATION_PENDING until the new adapter has been implemented and real catalog, season, episode and native media checks pass against the corrected publisher. Existing private Android changes from Claude are preserved. No official branch, original server, paid service, or CI workflow is changed.


## Verified access result — 2026-12-01

The replacement URL redirects with HTTP 302 to https://www.faselhd.cc/.
The landing page returned HTTP 200 from the API host, but its `/main` content link returned HTTP 403 with title `Just a moment...` and Cloudflare challenge markers. The probe stopped at the challenge without attempting circumvention.

No titles or playback sources have been imported from the corrected publisher. Active counts remain zero; previous publisher records remain archived and unavailable through catalog/playback endpoints while SOURCE_MIGRATION_PENDING=true. A publisher-provided API/export or server-side access permission is needed before import can proceed.

# Playback delivery status

Work is on the isolated `faselhd-api` branch. The stable app/server are not deployment targets.

This release adds owner-authorized published source import, movie/episode source reconciliation, on-demand refresh, native direct-stream resolution with bounded media verification, public read-only playback endpoints, and a durable WordPress change-notification queue. An optional WordPress plugin sends changes; installation needs access to the site and is not assumed complete.

The private Android detail page includes a play button, source-title confirmation if TMDB identity is not linked, episode selection, a server bottom sheet, actual reported quality choices, and the existing internal PlayerActivity. It never launches an embedded page as a native stream and does not expose the administrator key in the APK.

Before deployment, local API checks used captured real movie/episode HTML to verify 12 movie players and 9 episode players, deduplication, stale player removal, source preservation on malformed pages, and notification deduplication. A real published MP4 was downloaded in bounded ranges, identified as H.264 1728×720, and its first video frame decoded successfully. Provider availability and device compatibility vary; live counts, deployment and build results must be verified after publication. Embedded-source count is not a count of proven playable native videos.

Permanent retention remains outstanding: the free PostgreSQL database expires 2026-12-31. TMDB API authentication still requires configuration. No paid resources are introduced.

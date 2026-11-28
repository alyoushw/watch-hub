# Features taken out to make the app small (slim build)

Why: the app was about 165 MB. Most of it was two native libraries shipped for four processor types each.

## Torrent engine (about 59 MB)
Removed from `app/build.gradle.kts`: the four `runtimeOnly("org.libtorrent4j:libtorrent4j-android-*:2.1.0-39")` lines
(`arm64`, `arm`, `x86_64`, `x86`). The Kotlin code (`TorrentPlaybackEngine`, `TorrentStreamServer`) is still in the project
and its tests still pass; without the native libraries it answers "torrent engine unavailable".
To bring it back, add the four lines again after `implementation("org.libtorrent4j:libtorrent4j:2.1.0-39")`.
(To save space but keep torrents on phones only, add just the `arm64` and `arm` lines: about 28 MB.)

## Translation (about 65 MB)
Removed from `app/build.gradle.kts`: `implementation("com.google.mlkit:language-id:17.0.6")` and `implementation(libs.mlkit.translate)`.
`ArabicTranslator` and `CaptionTranslator` are now empty stand-ins (texts stay in their language).
To bring it back: add the two dependency lines again and copy `ArabicTranslator.kt.txt` and `CaptionTranslator.kt.txt` over
`app/src/main/java/com/alyoushw/watchhub/data/ArabicTranslator.kt` and `CaptionTranslator.kt`.

This is also one revertable commit: `git revert <the slim commit>`.

## Smart search with Claude (about 40% of the app's code)
Removed from `app/build.gradle.kts`: `implementation(libs.anthropic.java)` (the library and what it pulls in: Jackson, kotlin-reflect).
`ClaudeAssistant` is now an empty stand-in (search uses the offline parser), and its row in Settings is hidden.
To bring it back: add the line again, copy `ClaudeAssistant.kt.txt` over `app/src/main/java/com/alyoushw/watchhub/data/ClaudeAssistant.kt`,
and restore the `SettingsRow("✨", "البحث الذكي بـ Claude", ...)` line in `SettingsScreen.kt`.

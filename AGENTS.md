Working rules for this repository (read before every task)

LANGUAGE — THE FIRST RULE, NO EXCEPTIONS

- Every message to the owner is in Arabic only (Gulf dialect, simple words). Never English, not one reply, not one
  sentence, not even a short status line while working or right after a tool result. Code, file names and links may
  stay as they are inside an Arabic message. Before sending any message, check it is Arabic.

- The owner's messages must reach you at once. Never run a long wait in the foreground (build polling, sleep loops,
  long scripts): run it in the background and keep every step short (seconds), so a message he sends arrives
  straight away and is answered.

The owner tests every change on his real phone, TV and car screen. Speed matters more than automated proof.

Small changes (the default)

- Make the smallest code change that does what was asked. Do not refactor unrelated code.
- Do NOT write new tests or change existing tests.
- Do NOT add or change CI steps, verification scripts, or workflow files.
- Do NOT run the Android emulator, instrumented tests or connectedAndroidTest.
- At most one local ./gradlew assembleDebug, only to check a compile error.
- Commit and push once. If the GitHub build fails, fix that error and push once more. Do not loop.
- Then stop and report briefly in Arabic.

Builds (.github/workflows/android.yml)

- The emulator smoke test runs ONLY when device_tests is true or distribution is validation. Keep it that way, and do not use either unless the owner asks.
- Keep cache-read-only: false on setup-gradle. A normal build should take 4–7 minutes.

Before starting any task

- git pull the branch first; another assistant may have pushed changes.
- Experiment on a separate branch created from ccr-3b14310b-u6y40j; do not break the release branch.

Big features

- Only when the owner calls it a big/new feature may you add tests, and still never make the emulator test mandatory.

Update notes (every release)

- Silent builds (notify=false): docs/whats-new.md is only "- تحسينات" (other people get silent updates too; the owner does not want them to see the details). The detailed list is written only for a public release.
- Before pushing anything that will be published, rewrite docs/whats-new.md: short Arabic bullet points of what is new in this build, for the owner (no technical jargon). The app shows this file in the "يوجد تحديث جديد" dialog.

Verify before building (the owner's rule)

- Before any build, check the change yourself: read the code paths it touches, and run the logic that can run here (matching, parsing, numbering) on realistic samples with the scratchpad Kotlin harness, more than one case and the edge cases. Only when that passes, build. Never say "fixed" before it was checked, and tell the owner what was tested and what could only be tested on his devices.

Every change, without being reminded (the owner checks each one on a phone, an Android TV with a remote, and a car screen)

- TV remote: every new screen, sheet, dialog and overlay must be fully usable with the D-pad. Focus must start on the main action (FocusRequester), every button must show focusFrame, and a dim background that closes on tap must use pointerInput/detectTapGestures, never clickable (a clickable background takes the remote's focus and nothing can be selected).
- Light: small images (w300/w500, never original), lists lazy or paged, no heavy work on the main thread, no new big libraries.
- Old devices: minSdk 26; keep working on Android 8 and 9 (no API above 26 without a version check).
- No crashes: network and parsing in try/catch (rethrow CancellationException), no `!!` on data from sites or servers.
- Layout: text and spacing fit a normal phone, then a tablet / car screen / TV (see SeriesDims).
- Icons: never emoji (🔊🎬🌙…) or text symbols (✓ › ‹) as icons. Use refined vector icons in one consistent style (Material icons or the app's own PlayerIcons paths), tinted with the app's colours (Gold when selected), the same size within a list; switches and badges drawn in the app's colours. Elegant and premium, never old-fashioned.

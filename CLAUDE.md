# CLAUDE.md — project memory for agents and developers

Read this first. If `CLAUDE.local.md` exists (git-ignored, maintainer only), read it too: it holds
private operational notes that are deliberately not in the public repo. Never copy its content here.
Deep detail lives in [MIGRATION_NOTES.md](MIGRATION_NOTES.md); this file is the 5-minute version.

## 1. Project in 10 lines
- Android app: songs recognized by Pixel **Now Playing** (read from its notification) are searched on
  Spotify and added to a playlist, without duplicates.
- Package / applicationId: `com.jaime.addtracksspotifynowplaying` (never change).
- Version **5.1.0 / versionCode 50**; minSdk 26; targetSdk 37; compileSdk 37.1.
- Play: highest versionCode uploaded before this release was 42 (5.0.3). 5.1.0 is submitted with a
  staged rollout. *(Update this line when the rollout status changes.)*
- Modernized in 2026 from Java/XML (4.1.0) to Kotlin + Compose; branch `kotlin-modernization`.
- No backend, no analytics, no ads. Talks only to Spotify.
- License: MIT (`LICENSE`, holder "Jaime García"); covers this repo's own code only.
- UI languages: English and Spanish (`values`, `values-es`).

## 2. Architecture map
```
GetNowPlayingNotifications (NotificationListenerService, root package)
  -> NowPlayingProcessor (needsReconnect check, debounce via last_song, Mutex: one song at a time)
     -> NotificationFilter / NotificationTypes (package+channel rules, review candidates)
     -> NowPlayingExtractor (TITLE_WITH_SEPARATOR | SPLIT_FIELDS | TEXT_WITH_SEPARATOR | TITLE_ONLY)
     -> TitleParser (language separator or punctuation stripping)
  -> SpotifyRepository.recognize
     -> stored correction for this exact title? use it (no search)
     -> TrackSearchFlow (query plan, limit 10, max 50 results/query) -> SongMatcher v2
     -> RecognitionFlow (dedup by Spotify track ID) -> POST /v1/playlists/{id}/items
  -> Room history row  <-  Compose UI
```
- `core/`: pure Kotlin logic, unit-tested; `TrackMatcher` = v1 baseline kept for characterization.
- `data/db`: Room `SongDatabase` v4, `SongRepository`, `HistoryMerge` (non-destructive sync plan).
- `data/settings/AppSettings.kt`: DataStore with `SharedPreferencesMigration` from `accounts`.
- `data/spotify`: Retrofit 3 + OkHttp 5 + kotlinx.serialization. `AuthInterceptor` (bearer),
  `TokenAuthenticator` (401 -> single-flight refresh, 1 retry), `RateLimitInterceptor` (429: wait
  Retry-After <= 30 s, <= 2 retries), `SpotifyAuth` (PKCE exchange/refresh; token client has its own
  OkHttp Dispatcher to avoid a deadlock), `TrackCorrector` (Fix this song), `ApiResult` sealed type.
- `data/report/ReportSources.kt`: fills report allowlists field by field.
- `ui/`: Compose + Material 3, Navigation 3 (`ui/navigation/Routes.kt`, typed `@Serializable` keys),
  single activity `MainActivity`; list-detail >= 600 dp, hinge-aware via androidx.window.
- DI: manual, `AppContainer` (reached via `context.appContainer`).

Storage
- DataStore keys (names are a contract; old ones come from SharedPreferences `accounts`):
  `spotify_token`, `spotify_refresh_token`, `spotify_auth_method` (`pkce`), `SPOTIFY_ENABLED`,
  `playlistName`, `userPlaylistId`, `userPlaylistName`, `userPlaylistOwner`, `userPlaylistTrackTotal`,
  `last_song`, `now_playing_seen_at`, `battery_hint_dismissed`, `last_sync_at`, `np_packages`,
  `np_channels`, `np_unmatched_channels`, `np_unmatched_since`, `np_unmatched_dismissed`,
  `np_review_candidates`, `np_last_match`, `np_last_rejected`, `np_defaults_version`.
- Room (`Song_database`, schemas in `app/schemas/`, AutoMigrations only, no destructive fallback):
  v1 `Song_table` (id, nowPlayingSong, streamingSong, date, infoSearch; identity hash of the Java era)
  · v2 + `spotifyTrackId`, `addedByApp` · v3 + table `corrections` (nowPlayingTitle PK NOCASE, trackId,
  trackName, artists, createdAt) · v4 + `inPlaylist`.

## 3. Commands
- This machine: use Android Studio's JBR as JDK (`JAVA_HOME="C:/Program Files/Android/Android Studio/jbr"`;
  it is also on PATH). Gradle wrapper 9.x, AGP 9.
- `./gradlew test lint assembleDebug` (unit tests ~220, lint 0 errors).
- `./gradlew installDebug` · `./gradlew assembleDebugAndroidTest` · `./gradlew bundleRelease`.
- Release signing: `keystore.properties` (git-ignored, template `keystore.properties.example`) is filled
  in by the **owner**. Never read, print or commit it, or any keystore/password. Without it the release
  is unsigned. `r8Test` build type = release + R8 + debug hook, debug-signed: TEST ONLY.
- Emulators: `t26_small`, `t30_phone`, `t34_phone`, `t37_fold`, `t37_tablet` (+ `Medium_Phone_API_37.0`).
- Instrumented: `adb shell am instrument -w -e class com.jaime.addtracksspotifynowplaying.MainScreensTest com.jaime.addtracksspotifynowplaying.test/androidx.test.runner.AndroidJUnitRunner`.
  Never `connectedAndroidTest` on the owner's phone (uninstalls the app). `ReadmeScreenshotsTest`
  (fake data, wipes app data) only on emulators, with networking off.
- Debug hook (debug builds only, needs `adb shell`): `am broadcast -a com.jaime.addtracksspotifynowplaying.debug.INJECT -n com.jaime.addtracksspotifynowplaying/.debug.DebugNowPlayingReceiver --es title '<Song by Artist>' --es mode preview|process|notify|record|playlist|refreshprobe [--es lang xx]`;
  log tag `NowPlayingDebug`. `preview` searches only; `process`/`notify` can ADD to the real playlist.
  Verify after each release build that no hook class/string is in the release APK.

## 4. Decisions log
| Date | Decision | Reason | Rejected |
|---|---|---|---|
| 2026-12-01 | Rewrite in Kotlin + Compose, Gradle KTS, AGP 9 | Old toolchain (Gradle 6.5, jcenter, Retrofit 1) unbuildable | Incremental Java fixes |
| 2026-12-01 | Keep class names `GetNowPlayingNotifications` and `MainActivity` | Notification-access grant and launcher shortcuts are bound to the component name | Renaming (silently revokes access) |
| 2026-12-01 | No boot receiver | System rebinds enabled listeners after boot; avoids Android 15+ BOOT_COMPLETED limits | Boot receiver |
| 2026-12-01 | Manual DI (`AppContainer`) | ~6 objects; less build complexity | Hilt, Koin |
| 2026-12-01 | DataStore with migration from `accounts`; Room schema v1 identical to the Java one | Upgrades keep login, playlist and history (tests pin this) | Fresh storage |
| 2026-12-01 | `JaroWinklerSimilarity`, never `JaroWinklerDistance` | commons-text flipped Distance from similarity (1.7) to distance; a bump inverted matching | Plain version bump |
| 2026-12-01 | SongMatcher v2: normalization, per-field song/artist scores, token-set Dice, threshold 0.80 | Better precision/recall on 40 dev + 18 held-out real cases (held-out 0.94/0.94 vs 0.83/0.88) | Tuning v1 |
| 2026-12-01 | Spotify Feb-2026 API: search limit 10, `POST /v1/me/playlists`, `/v1/playlists/{id}/items`, popularity optional | Required for Development-Mode apps, works in every mode | Old endpoints |
| 2026-12-01 | Authorization Code + PKCE; no client credentials in the app; old sessions get a one-time "Reconnect" | Spotify's recommended mobile flow; old refresh tokens cannot be refreshed with PKCE (tested) | Keeping the confidential flow |
| 2026-12-01 | Non-destructive playlist sync (`inPlaylist` flag, `HistoryMerge`, serialized syncs) | Old wipe-and-reload lost recognized titles and could interleave | Wipe and reload |
| 2026-12-01 | Dedup by Spotify track ID | Same track under another Now Playing title was added twice | Title-only dedup |
| 2026-12-01 | Fix this song + local `corrections` table, used before searching that exact title | User can repair a wrong match permanently | Re-search only |
| 2026-12-01 | Remove old track only if provably this app's single copy; otherwise ask, Cancel is default; never remove a track present twice | Spotify's DELETE removes every copy; never touch user-added tracks silently | Timestamp heuristics |
| 2026-12-01 | Wrong-song report from a fixed allowlist, preview, sent only by the user (copy/email) | Keeps "no data collected" true; sentinel leak tests | Automatic upload |
| 2026-12-01 | Channel filter safe by default; unknown channel from an accepted package -> review notice, never auto-processed | Android System Intelligence posts non-song notifications | Accept any channel |
| 2026-12-01 | Accept `com.google.android.apps.pixel.nowplaying` + tolerant extractor for 2026 Now Playing | Standalone app since March 2026; restored notification format **unverified** | Waiting for a device |
| 2026-12-01 | minSdk 30 -> 26 | Now Playing exists since Android 8 (Pixel 2); all deps allow it; lint NewApi clean | 24 (no notification channels) |
| 2026-12-01 | Release policy: internal testing first, then production with staged rollout | Old sessions must reconnect once; limits blast radius | Full rollout at once |

## 5. Known traps and invariants
- Never change without a migration or an explicit owner decision: applicationId; class names of the
  listener and `MainActivity`; Room schema (additive AutoMigrations only, export JSON, never
  `fallbackToDestructiveMigration`); DataStore key names; redirect URI `spotify-sdk://auth`; Spotify
  client ID and its Extended Quota status; upload/app-signing keys.
- Tests that pin quirks on purpose (`TitleParserTest`, `TrackSearchFlowTest`, `TrackMatcherTest`,
  `quirk...` tests, `SongMatchingEvaluationTest`, `SchemaCompatibilityTest`,
  `SongDatabaseMigrationTest`, `WrongSongReportTest` leak test). Change them only deliberately and
  say so in the commit and notes.
- The "Not detected" marker and report text formats are stored data; translate only at display time.
- `LIKE` matching on titles treats `%`/`_` as wildcards (pre-existing, preserved).
- Privacy statement "No data is collected" is used in the Play listing and Data safety form: any
  feature that sends data automatically breaks it.
- Debug hook is `app/src/debug` only; `r8Test` builds must never be published.
- Device tests on the owner's real account: every track added/removed must be reported to the owner.

## 6. Open items / TODO
- Collect a real Pixel 6+ "Detect -> Report this type" report (package, channel, format of the
  restored notification) and make that channel a default.
- Credential housekeeping and key/password items with security impact: see `CLAUDE.local.md`
  (maintainer only). Do not make decisions about them without the owner.
- Play "trader status" declaration (Play Console, owner).
- Optional: native debug symbols warning in Play Console; themed (monochrome) launcher icon;
  more instrumented UI tests; real-device checks on Android 13–17 and non-Pixel OEMs.

## 7. Working agreement with the owner
- The owner speaks Spanish, is often away or short on time, and prefers autonomous work with a clear
  final report. Ask only for irreversible or ambiguous decisions.
- Never print or commit secrets (passwords, keystores, tokens, client credentials).
- Never push, publish, rotate secrets or change Play Console / Spotify dashboard settings without
  explicit approval. No force-push, no history rewrites, do not touch `master` unless asked.
- Small commits, build + unit tests (+ lint) green after each one.
- Report exactly what was added to or removed from the owner's real Spotify playlist during device tests.
- Keep personal data (account, playlist, real history, device serials, local paths) out of public files.

## 8. Maintenance rule
At the end of every task, update this file: add a dated row to the decisions log when a decision is
made or changes, and keep "Open items" current. Private/security-sensitive notes go to `CLAUDE.local.md`.

# Migration notes — Java → Kotlin modernization

Branch: `kotlin-modernization` (local only, nothing pushed).

---

## Phase 0 — Recon (state of `master` @ 506caca)

### Modules / Gradle
| Item | Value |
|---|---|
| Modules in build | `:app` only (`settings.gradle`) |
| `spotify-api/` | **Dead** vendored copy of kaaes/spotify-web-api-android. Not in `settings.gradle`, uses Gradle 2-era DSL (`compile`, `android-sdk-manager`, `release.gradle` that does not exist). Not compiled. |
| Gradle wrapper | 6.5 |
| AGP | 4.1.1 (Groovy DSL, `buildscript {}` + `jcenter()`) |
| compileSdk / targetSdk / minSdk | 31 / 31 / 30 |
| buildToolsVersion | 29.0.3 |
| Java | source/target 1.8 |
| versionCode / versionName | 36 / 4.1.0 |
| Signing config | **None in Gradle.** Release APK was signed outside Gradle (Studio wizard). Nothing to keep or touch. |
| R8 | `minifyEnabled false`; `proguard-rules.pro` is the empty template |
| Repos | `jcenter()` (sunset, read-only) + `jitpack.io` + mavenCentral |
| Committed binary | `app/release/app-release.apk` (+ `output-metadata.json`) — left untouched |

The old toolchain cannot run on the installed JDK 21 (Gradle 6.5 supports up to JDK 14) and `jcenter` is read-only, so the original project is **not buildable as-is** on this machine.

### Dependencies (app)
paging-runtime 2.1.2, commons-text 1.7 (Jaro-Winkler), appcompat 1.2.0, material 1.2.1, constraintlayout 2.0.2, lifecycle-extensions 2.2.0 (deprecated artifact), preference 1.1.1, navigation-fragment/ui 2.3.1 (**unused**), `com.github.kaaes:spotify-web-api-android:0.4.1` (Retrofit **1.9**, unmaintained since 2016), `com.spotify.android:auth:2.0.1`, room 2.2.5 (annotationProcessor), recyclerview 1.1.0, junit 4.13.1, androidx.test ext/espresso.

### Components (manifest)
- `MainActivity` (launcher) → ViewPager2 + TabLayout with a single tab (`Music` fragment). `screenOrientation="portrait"`.
- `SongDetails`, `LoginSpotify`, `SettingsActivity` (PreferenceFragmentCompat) — all portrait-locked.
- `com.spotify.sdk.android.auth.LoginActivity` re-declared by the app with an exported intent-filter for `spotify-sdk://auth`.
- `GetNowPlayingNotifications` — `NotificationListenerService`, exported, `BIND_NOTIFICATION_LISTENER_SERVICE`.
- **There is no boot receiver.** Auto-restart after reboot is done by the system: an enabled `NotificationListenerService` is re-bound by the system on boot. No `RECEIVE_BOOT_COMPLETED` permission is declared.
- Permissions: `INTERNET`, `ACCESS_NETWORK_STATE`. No `<queries>`.

### Runtime flow
1. `GetNowPlayingNotifications.onCreate` writes `PackageName` and `split_util` (separator chosen from **device locale**, not the notification) to SharedPreferences `accounts`.
2. `onNotificationPosted`: if online and package == `com.google.android.as` (API ≥ 30; `com.google.intelligence.sense` below) → read `android.title`; if `!title.equalsIgnoreCase(last_song)` → save `last_song`, `Spotify.recognizedSong(title)` on a raw `Thread`.
3. `recognizedSong`: DB lookup by `nowPlayingSong LIKE title`; if absent → search → compare the Spotify `"name by: artists"` against DB `streamingSong`; add to playlist + insert, or just update the existing "Not detected" row (= the song was already in the playlist from a sync).
4. Search: separator split/join or punctuation-stripping fallback; Spotify search `limit=50`, up to 200 results paged, best match by Jaro-Winkler ≥ 0.60 + popularity, "tribute" filter.
5. Playlist sync (`initPlaylist`): find playlist by name in `/me/playlists` (paged 20) or create it (`POST /users/{id}/playlists`), then wipe the DB and load every playlist track as a "Not detected" row (used for duplicate detection).

### Separators actually in the code (vs. the brief)
Code: `en " by "`, `es " de "`, `de " von "`, `fr " par "`, `it " di "`, `nl " van "`, `pt " de "`.
**pl / ru / ja have no entry** (they were in an older commit, 57df6c5, as `pl " - "`, `ru " , "`, and later removed). For those locales `split_util` is `null` and the title goes through the "unsupported" path, which replaces every Unicode punctuation char (`\p{P}`: `–`, `,`, `(`, `)` …) with a space — so `Song – Artist`, `Song, Artist` and `Song (Artist)` already become `Song Artist`. The characterization tests pin this down; behavior is kept, the table is made explicit.

### Storage
- SharedPreferences `accounts`: `spotify_token`, `spotify_refresh_token`, `SPOTIFY_ENABLED`, `playlistName`, `userPlaylistId`, `userPlaylistName`, `userPlaylistOwner`, `userPlaylistTrackTotal`, `last_song`, `split_util`, `PackageName`.
- Room `Song_database` v1, table `Song_table` (`id`, `nowPlayingSong`, `streamingSong`, `date`, `infoSearch`), `exportSchema=false`, no migrations.

### Auth
- Spotify auth lib 2.0.1, `Type.CODE`, redirect `spotify-sdk://auth`, 11 scopes.
- Code → token exchange is done **on the device** with `client_id` + **a client secret hard-coded in two Java files** (`LoginSpotify`, `Spotify`). It is in git history. (Value intentionally not reproduced here.)
- Token refresh: hand-rolled `HttpsURLConnection` + string-splitting JSON parsing, on 401 only.
- Dead constants: `LoginSpotify.CLIENT_ID` (different, unused id), `MyValues.SPOTIFY_REDIRECT_URI`, `PACKAGE_NAME_TEST`, `SPOTIFY_REQUEST_CODE` (still used).

### Tests
Only the template `ExampleUnitTest` / `ExampleInstrumentedTest`. No real coverage.

### Dead code / unused
- `spotify-api/` module; `DButils`; `SongDao.getAlphabetizedSongs/getItemById`; `SongRepository.getItemById`; `SongViewModel.insert/getItemById/getItemnowPlayingSong`; `Spotify.playlistExist`; `LoginSpotify.onRequestTokenClicked`, `mAccessToken/mAccessCode/mCall`; `Music.isNotificationServiceEnabled` (duplicate); `NotificationPermission.context`; navigation deps; most colors; `values-w820dp`; drawables `ic_baseline_add_24`; strings `tab_text_2`, `title_activity_settings`, `notification_listener_service*`, `yes`, `stop`, `your_playlist`, `update`, `Buttonplaylistname`, `Paypal`, `email`, `btn_clear_credentials`; disabled prefs `soundcloud`, `lastfm`, `notifications` ("Smart Duplicate", disabled).
- Large commented-out blocks everywhere.

### Deprecated APIs in use
`AsyncTask`-style raw `Thread`s + `Thread.join()` on caller thread (`Spotify.Check` blocks the **main thread** when called from UI), `onActivityResult`, `NetworkInfo/getActiveNetworkInfo`, `PagedList`/`LivePagedListBuilder` (Paging 2), `lifecycle-extensions`, `getAdapterPosition`, `Looper.prepare()` on worker threads for Toasts, `jcenter`, Retrofit 1.

### Risk list
1. **Spotify Web API Feb-2026 Development-Mode changes** (enforced for existing dev-mode apps on 2026-03-09): search `limit` max 10 (app uses 50 → HTTP 400), `POST /users/{id}/playlists` removed (→ `POST /me/playlists`), `GET/POST /playlists/{id}/tracks` removed (→ `/items`), playlist `tracks` → `items`, track `popularity` removed. If the client id is in Development Mode, **the shipped app is already broken**. Extended-Quota apps are unaffected. Unknown which mode this client id is in → open question.
2. Hard-coded client secret in the APK and in git history.
3. Old toolchain unbuildable; kaaes lib only on jitpack.
4. Android 16/17 large-screen rules: at targetSdk 37 `screenOrientation="portrait"` cannot be opted out on ≥600dp displays (foldables inner screen) → UI must be adaptive.
5. Edge-to-edge enforced from targetSdk 35.
6. android-auth 5.0.0: app must declare `RedirectUriReceiverActivity` intent filter itself or the flow throws `IllegalStateException`.
7. `LIKE` queries on song titles: `%`/`_` in titles act as wildcards (pre-existing; preserved).
8. Jaro-Winkler scoring depends on commons-text semantics; upgrading commons-text must not change scores (see Phase 1).
9. No real device/Pixel available here: listener + Spotify flows can only be verified by manual QA (checklist at the end).

---

## Phase 1 — Safety net (commit 8816907)

Pure logic extracted from `Spotify.java` / `GetNowPlayingNotifications.java` into `core/` **without behavior changes** and pinned by 51 characterization tests (JUnit 4, written in Java so they ran against the original Java code and now run unchanged against the Kotlin port):

| Test class | What it pins |
|---|---|
| `TitleParserTest` | separator table (en/es/de/fr/it/nl/pt), pl/ru/ja → punctuation-stripping path, separator inside the song title (`Stand by Me by …`), multiple artists, case sensitivity, extra whitespace, unicode/emoji/full-width brackets, empty/malformed titles, `feat`/`ft`/`remix` stripping |
| `TrackSearchFlowTest` | exact order of Spotify searches incl. fallbacks and prefix searches |
| `TrackMatcherTest` | Jaro-Winkler + popularity selection, tribute filter, report text |
| `RecognitionFlowTest` | dedup + playlist-add flow with fakes (new / already processed / already in playlist / not found) |
| `NotificationFilterTest` | Now Playing package gate and last-song debounce |
| `PlaylistFinderTest` | playlist lookup paging |

Verified standalone (javac + JUnit) against commons-text **1.7**: 51/51 pass.

**Important finding:** commons-text changed `JaroWinklerDistance` from *similarity* (1.7: identical strings → 1.0) to *distance* (later versions: → 0.0). A plain version bump would have silently inverted all song matching (8 tests fail on 1.15). The Kotlin code uses `JaroWinklerSimilarity`, which returns the 1.7 values exactly; `TrackMatcherTest.scoreIsASimilarityNotADistance` guards it.

Pre-existing quirks deliberately preserved (tests named `quirk…`):
- A title without the separator (in a supported language) is searched as an **empty** string → always "Fail to search this song".
- `ft` is removed inside words in the fallback path (`Left Outside Alone` → `Le Outside Alone`).
- A perfect match only replaces the current best if it is at least as popular.
- The tribute filter checks the *last examined* candidate's artists.
- The same Spotify track recognized under a *different* Now Playing title is **added again** (see open questions).

## Phase 2 — Build tooling (commits 8a85204, 9d1771d)

| | Before | After |
|---|---|---|
| Gradle | 6.5 | **9.9.3** |
| AGP | 4.1.1 | **9.5.3** (built-in Kotlin) |
| Kotlin | – | **2.4.21**, KSP 2.3.14 |
| DSL | Groovy | `build.gradle.kts` + `gradle/libs.versions.toml` |
| compileSdk | 31 | **37.1** (Android 17 minor SDK; required by Compose 1.13) |
| targetSdk | 31 | **37** (Android 17, stable since 2026-06-16) |
| minSdk | 30 | **26** (see "Device & Android-version compatibility") |
| Java | 1.8 | 17 |
| versionCode / versionName | 36 / 4.1.0 | **50 / 5.1.0** (must exceed the sideloaded 42 / 5.0.3 and every Play upload) |

Google Play requires targetSdk ≥ 36 for new apps and updates since 2026-08-31 and allows 37.
applicationId unchanged. There is no signing config in Gradle (nothing changed); `assembleRelease` produces an unsigned APK as before.
`.gitattributes` added so `gradlew` keeps LF line endings.

## Phase 3 — Java → Kotlin (commits 14fe8c4 … 76c619f)

All app code is Kotlin. Architecture (manual DI via `AppContainer`, no Hilt/Koin — the graph is ~6 objects):

```
GetNowPlayingNotifications (NotificationListenerService)
  └─ AppContainer
       ├─ AppSettings        DataStore (+ SharedPreferencesMigration from "accounts")
       ├─ SongRepository     Room (Kotlin, KSP) — same DB file and schema
       ├─ SpotifyNetwork     Retrofit 3 + OkHttp 5 + kotlinx.serialization
       │    ├─ AuthInterceptor / TokenAuthenticator (401 → single-flight refresh, 1 retry)
       │    └─ RateLimitInterceptor (429 → wait Retry-After ≤ 30 s, ≤ 2 retries)
       ├─ SpotifyRepository  verifyLogin / syncPlaylist / recognize (uses core/)
       └─ SpotifyActions     user-facing flows + original toast messages
MainActivity (Compose, Material 3)
  └─ NowPlayingUi: Home (list, or list-detail ≥ 600dp) · Settings · Spotify · Song detail
```

- Sealed types: `ApiResult` (Success / Unauthorized / RateLimited / Http / Network / Parse), `SyncResult`. No `!!` in the codebase.
- Raw `Thread`s and `Thread.join()` on the main thread replaced by coroutines; UI state via `Flow` / `StateFlow` / Paging 3.
- **Listener service**: same class name (the user's notification-access grant is bound to the component name — renaming would silently revoke it). No polling, no wakelocks; one `SupervisorJob` scope cancelled in `onDestroy`; songs processed one at a time under a `Mutex`; debounce = atomic check-and-set of `last_song` in DataStore; `requestRebind` on disconnect.
- **Boot**: there never was a boot receiver. The system re-binds an enabled `NotificationListenerService` after reboot, so none was added (this also avoids Android 15+ `BOOT_COMPLETED` restrictions). `MainActivity.onResume` additionally requests a rebind when access is granted.
- **Room**: entity/DAO/DB in Kotlin with an **identical schema**: identity hash `1d6502570b17069612caed84e6f2aa3c` (same as generated from the Java entity); all text columns stay nullable. Schema exported to `app/schemas/` and pinned by `SchemaCompatibilityTest`.
- **DataStore**: `SharedPreferencesMigration` from `accounts` keeps every key name; the Robolectric test `SettingsMigrationTest` proves tokens, enabled flag, playlist name/info and last song survive.
- **UI**: Compose + Material 3, same always-dark Spotify-green palette, edge-to-edge, `BackHandler` (predictive back ready), state survives rotation/fold/process death. **Foldables/large screens**: no orientation lock; list-detail two-pane at ≥ 600dp; forms capped at 720dp wide. Launcher activity class name unchanged.
- **R8**: minify + resource shrinking on release; keep rules in `app/proguard-rules.pro`. Mapping inspected: API interfaces and serializer companions retained.
- Removed: kaaes client + Retrofit 1, appcompat, material (XML), preference, recyclerview, constraintlayout, viewpager2/tabs, Paging 2, lifecycle-extensions, navigation (unused), jitpack, jcenter, all XML layouts/menus/prefs, `spotify-api/`, template tests, unused resources.
- The client secret is no longer in source: `BuildConfig.SPOTIFY_CLIENT_SECRET` comes from `local.properties` (`spotify.clientSecret`) or the `SPOTIFY_CLIENT_SECRET` env var. I copied the existing value into this machine's git-ignored `local.properties` (without displaying it) so local builds behave as before. Verified that no tracked file contains it.
- One larger commit (2b3c102) was unavoidable: KSP (needed for Kotlin Room) also processes the legacy Java DAO and cannot compile it, and the Java UI read SharedPreferences that the DataStore migration deletes, so there was no green intermediate state.

### Spotify API / auth review (sources checked 2026-12-01)
- **Web API Feb-2026 Development-Mode changes** ([migration guide](https://developer.spotify.com/documentation/web-api/tutorials/february-2026-migration-guide), [changelog](https://developer.spotify.com/documentation/web-api/references/changes/february-2026)): applied — `POST /v1/me/playlists`, `GET/POST /v1/playlists/{id}/items`, search `limit=10`, `popularity` optional, playlist `items`/`tracks` and entry `item`/`track` (object or boolean) both parsed. Extended-Quota apps can use the same endpoints.
- **Auth**: the app uses the Authorization Code flow with the code exchanged on the device. Spotify has not deprecated it (only implicit grant and insecure redirect URIs were retired), so **the flow was kept** and existing users stay logged in. Spotify recommends Authorization Code **with PKCE** for mobile apps; see open questions.
- **android-auth** 2.0.1 → **5.0.0** (maintained, [releases](https://github.com/spotify/android-auth/releases)): `Type.CODE` without PKCE still returns a plain code; since 5.0.0 the app must declare the `RedirectUriReceiverActivity` intent filter (done, `spotify-sdk://auth`); the old app-declared `LoginActivity` override was removed; login uses `createLoginActivityIntent` + Activity Result API. The library merges its own `<queries>` for `com.spotify.music*`, the Spotify SSO intent and Custom Tabs, so package visibility for the Spotify app is covered.

### Behavior changes (each required by a platform/API change, or fixing a crash path)
1. **Search page size 50 → 10, window 200 → 50 results per query** (Spotify Dev-Mode limit; 5 requests instead of 4 per query). Report text now says `My search 10: …`. *Required by API.*
2. **Missing `popularity`** (Dev-Mode) is treated as 10 (the initial bar), so candidates then compete on Jaro-Winkler score only. Without this every non-perfect match would be unselectable. *Required by API.*
3. Create playlist via `POST /me/playlists`; playlist tracks via `/items`. *Required by API.*
4. Empty search queries are not sent (they always returned HTTP 400 → same outcome, fewer requests).
5. Playlist sync skips unavailable/local tracks and podcast episodes instead of crashing midway (NPE before). Sync failures (network/401/429) no longer wipe the history; a toast explains the failure.
6. 401 now refreshes **and retries** the request (before: refresh without retry, so that song was not added). Rotated refresh tokens are stored (before: ignored).
7. 429 is handled (wait for `Retry-After` ≤ 30 s, else give up with `RateLimited`).
8. The notification title is read with `getCharSequence` (before: `getString`, which returns null for styled text).
9. Focus loss plus Done/check in the playlist-name field triggered **two** syncs; now one.
10. The setup dialog is not shown again after rotation/fold once dismissed.
11. Orientation is no longer locked to portrait (required at targetSdk 37 on ≥ 600dp; needed for foldables). The single-tab "Music" strip, the disabled placeholder settings (SoundCloud, Last.fm, "Smart Duplicate") and the unused `setCampaign("your-campaign-token")` were removed. The "Do you like?" summary no longer mentions the Kaaes API.
12. Edge-to-edge drawing (enforced from targetSdk 35).

## Phase 4 — Verification

`./gradlew clean lint test assembleDebug assembleRelease` → **BUILD SUCCESSFUL**
- Unit tests: **78/78 pass** (51 characterization, 10 network/MockWebServer, 12 repository, 2 schema, 3 DataStore migration/Robolectric). With AGP 9, `test` runs the debug unit-test variant.
- Lint: 0 errors, 7 warnings (5 `IconDuplicates`, 2 `MonochromeLauncherIcon`; cosmetic, see optional items).
- Release: R8-minified, resource-shrunk, unsigned `app-release-unsigned.apk` (~3.2 MB); sign it with your usual process.
- Tip: Gradle's build cache can replay a stale lint result for `local.properties`; use `--no-build-cache` if lint reports a `PropertyEscape` you already fixed.

Merged manifest: `INTERNET`, `ACCESS_NETWORK_STATE`; listener declared with `BIND_NOTIFICATION_LISTENER_SERVICE`, exported, same name; `RedirectUriReceiverActivity` with the `spotify-sdk://auth` filter; `<queries>` contributed by the Spotify auth library. No new permissions, no analytics/trackers/ads.

## Device verification — Pixel 3, Android 12 (2026-12-01, via adb)

Debug-only tooling (never in release; verified the release APK contains no hook class, string or manifest entry):
- `app/src/debug/.../DebugNowPlayingReceiver` feeds a title into `NowPlayingProcessor`, the same pipeline the listener uses (filter → debounce → TitleParser → RecognitionFlow). Protected by `android.permission.DUMP` (held by `adb shell`, not grantable to apps).
  `adb shell "am broadcast -a com.jaime.addtracksspotifynowplaying.debug.INJECT -n com.jaime.addtracksspotifynowplaying/.debug.DebugNowPlayingReceiver --es title 'Song by Artist' [--es lang es] [--es mode notify|process|preview]"` — results in logcat tag `NowPlayingDebug`.
- Build type `r8Test` = release config (R8 + shrinking) + the hook, debug-signed. TEST ONLY, never publish.

| Step | Result |
|---|---|
| Notification access (`cmd notification allow_listener`) | PASS — listed in Live notification listeners, `Listener connected` |
| Spotify login | **BLOCKED** — the Spotify app returns `AUTHENTICATION_SERVICE_UNAVAILABLE` instantly (no consent screen, no credentials asked), on debug and release builds alike. Most likely the debug-cert SHA-1 `3B:F0:FA:99:A7:48:6D:4A:41:19:6B:76:6E:50:FF:D1:B6:EF:59:D2` + package are not registered for the client id in the Spotify dashboard. |
| Song pipeline (injection) | PASS for filter → debounce → parse → search → record → card in UI; identical re-injection `Debounced`; other package `Ignored`. Playlist add NOT verified (needs login). No track was added to any playlist. |
| Sync | PASS for the guarded path (toast, history kept); reload from Spotify needs login |
| Reboot | PASS — listener re-bound without opening the app (after first unlock; app is not direct-boot aware, as before), last-song state persisted, injection processed |
| Languages (search strings) | PASS — en/es/de/fr/it/nl/pt separators and pl/ru/ja punctuation path produce exactly the characterized strings (dry-run `preview`) |
| Release / R8 | PASS — release copy (debug-signed, scratchpad only) installs as update, UI/sync/login handoff work, listener re-binds; `r8Test`: injection, search sequence, debounce and reboot all work under R8 |
| Crashes | none in any step |

## Device & Android-version compatibility (2026-12-01)

### minSdk 30 → 26
- Every dependency allows it (manifest merger passes; highest library minSdk is Compose at 24; android-auth 5.0.0 = 21; OkHttp 5 / Retrofit 3 = 21; Room/DataStore lower).
- 26 rather than 24: Now Playing first shipped on Android 8.0 (Pixel 2), and the music-channel filter relies on notification channels, which exist from API 26.
- Lint at minSdk 26: **0 NewApi / InlinedApi**. Version-specific APIs are gated: `ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS` (API 30+, else the listener list), restricted-settings hint (API 33+ only), `PackageInfoFlags` (API 33+).
- Trade-off: devices on Android 8–10 are Pixel 2/3 generations only; their Now Playing package is not verified on hardware (below). Nothing in the app requires newer APIs.
- No `POST_NOTIFICATIONS` needed (the app posts no notifications; toasts need no permission). Edge-to-edge via `enableEdgeToEdge` on all levels; predictive back enabled for API 33+ (`enableOnBackInvokedCallback`, default from targetSdk 36 on Android 16+).

### Now Playing package per Android version
| API | Package | Evidence |
|---|---|---|
| 31 (Android 12) | `com.google.android.as` | **Verified** on a Pixel 3: owns channel `com.google.intelligence.sense.ambientmusic.MusicNotificationChannel` |
| 30 | `com.google.android.as` | Original 2020 code (commit ebe055d) only — **not verified** |
| 26–29 | `com.google.intelligence.sense` (Pixel Ambient Services) | Original code + public listings of Pixel Ambient Services — **not verified** on hardware |
| 32–37 | assumed `com.google.android.as` | **not verified** (no Pixel with these versions available) |

Because the cut-over is undocumented, **both packages are accepted on every API level**, but only notifications on the ambient-music channel (`*ambientmusic*`). This also fixes a real bug: Android System Intelligence posts other notifications (Live Caption `Captions`, model downloads `aiai_superpacks_channel_id`), which the old filter would have searched and possibly added to the playlist as songs.

### Devices without Now Playing / OEM differences
- Home shows a friendly notice instead of failing silently:
  - "This phone doesn't seem to have Now Playing" — when no provider package is installed **or** the phone lacks the `com.google.android.feature.PIXEL_EXPERIENCE` system feature (present on the Pixel 3; absent on emulator images that ship Android System Intelligence *without* Now Playing). Heuristic only: the first real Now Playing notification overrides it. Installation is never blocked.
  - "Waiting for Now Playing" — access granted but no Now Playing notification received yet, with a button to Settings.
  - Optional, dismissible battery hint when the app is battery-optimized, with a button to the battery-optimization list (no restricted permission used).
- Every settings intent goes through `startFirstAvailable` (catches `ActivityNotFoundException` and `SecurityException`): listener detail toggle (API 30+) → listener list → App info → **manual instructions dialog**. Battery: optimization list → App info → manual instructions.

### Layouts
- Small phones / 200% font / largest display size: all screens scroll, titles ellipsize, dialog text scrolls with its buttons visible, notice buttons wrap.
- ≥ 600 dp (landscape phones, tablets, unfolded foldables, half-width split screen): list + detail.
- Foldables via `androidx.window`: book posture splits the panes at the hinge; tabletop puts the list above the hinge and details below; folded = compact layout.
- Status-bar icons: fixed invisible icons on phones in light mode (the app is always dark; `enableEdgeToEdge` now forces light icons).

### Verification matrix — `MainScreensTest` (Compose UI test, screenshots of every screen) + `SettingsIntentsTest`

| Device | Config | Home | Detail | Settings | Spotify | Settings intents |
|---|---|---|---|---|---|---|
| Emulator API 26, Nexus One (320 dp) | default | PASS | PASS | PASS | PASS | PASS (no per-app toggle < 30 → list) |
| Emulator API 26, 320 dp | font 200% | PASS | PASS | PASS | PASS | – |
| Emulator API 30, Pixel 4 | default | PASS | PASS | PASS | PASS | PASS |
| Emulator API 30 | display size largest | PASS | PASS | PASS | PASS | – |
| Emulator API 30 | split screen (approx. `wm size` 1080x1100) | PASS | PASS | PASS | PASS | – |
| Emulator API 34, Pixel 7 | default | PASS | PASS | PASS | PASS | PASS |
| Emulator API 34 | landscape (two-pane) | PASS | PASS | PASS | PASS | – |
| Emulator API 37, Pixel Fold | unfolded | PASS | PASS | PASS | PASS | PASS |
| Emulator API 37, Pixel Fold | folded (outer screen) | PASS | PASS | PASS | PASS | – |
| Emulator API 37, Pixel Fold | book posture (`layout=book`) | PASS | PASS | PASS | PASS | – |
| Emulator API 37, Pixel Fold | tabletop (`layout=tabletop`) | PASS | PASS | PASS | PASS | – |
| Emulator API 37, Pixel Tablet | default | PASS | PASS | PASS | PASS | PASS |
| Emulator API 37, Pixel Tablet | split screen (approx. half width) | PASS | PASS | PASS | PASS | – |
| **Pixel 3, Android 12 (real)** | default | PASS | PASS | PASS | PASS | PASS |
| **Pixel 3, Android 12 (real)** | font 200% | PASS | PASS | PASS | PASS | – |

Run them with `adb install -r` + `adb shell am instrument -w -e class com.jaime.addtracksspotifynowplaying.MainScreensTest com.jaime.addtracksspotifynowplaying.test/androidx.test.runner.AndroidJUnitRunner` (optional `-e label`, `-e orientation landscape|portrait`). Avoid `connectedAndroidTest` on a personal phone: it uninstalls the app afterwards.

### NOT verified
- Real devices other than the Pixel 3: Android 8–10 Pixels, Android 13+ Pixels, Samsung/Xiaomi/other OEM settings apps and battery killers (only the fallback logic and "no handler" path are tested).
- Now Playing package on API 26–30 and 32–37 (see table).
- Real split-screen / freeform multi-window (approximated by resizing the display); predictive-back animation (needs gesture input).
- Restricted-settings flow on a real sideloaded Android 13+ device (text and App-info button only).

## UI & activity structure audit (before the 5.1 reorganization)

### Activities (merged manifest)
| Activity | Origin | Needed? |
|---|---|---|
| `.MainActivity` | app, launcher | yes (only app activity; class name must stay) |
| `com.spotify.sdk.android.auth.LoginActivity` | Spotify auth library | yes (library-internal, not exported) |
| `com.spotify.sdk.android.auth.browser.RedirectUriReceiverActivity` | library, filter declared by the app | yes (auth redirect `spotify-sdk://auth`) |
| `androidx.activity.ComponentActivity` | `ui-test-manifest`, **debug only** | test host only, not in release |

The app is already single-activity; nothing to remove. Navigation was a hand-written string back stack.

### Screens, dialogs, paths (before)
| Screen / dialog | Reached by | Buttons |
|---|---|---|
| Setup dialog (launch, while access missing) | automatic | "Settings" → in-app Settings, "No" → toast |
| Home (history) | launch | ⚙ Settings, FAB "Synchronize", song card → detail; notices: "Open settings" (→ **main** system Settings), "Battery settings", "Dismiss" |
| Song detail | card (screen on phones, pane on wide) | back |
| Settings (flat list) | ⚙ | INFO (not tappable), Connect to spotify (→ Spotify screen), Enable notification listener (**blocked with a toast unless Spotify connected**), Switch greyed out? (API 33+), Report songs fails, Buy me a coffee, Send me an email, Do you like?, Check the code out |
| Spotify screen | Settings → Connect to spotify | playlist name field (**syncs on every focus loss**), "synchronize the playlist", "Connect" |
| Manual-instructions dialogs | failed settings intents | OK |

### Findings
- **Bug / dead end:** no button actually led to Notification access when it mattered: the setup dialog only opens in-app Settings, the Home notice opened the Settings home page, and the in-app entry refused with "Enable a music service" until Spotify was connected (verified on the Pixel 3; the entry itself opens the correct `NotificationAccessDetailsActivity`).
- **Duplicates:** sync in the Home FAB and on the Spotify screen; two notification-access paths with different behavior.
- **Confusing labels:** "Enable notification listener" (jargon), "INFO:" row, "Connect to spotify" vs "Connect", "Do you like?", "Song recognize by Google", typos ("Remmenber", "notificacion", "reponse"), Spotify screen titled with the app name, generic "Open settings".
- **Missing state:** no visible Spotify connection status, no disconnect, no account name, no last sync time, no sync progress (toasts only), no way to see the detection rules.
- **Tap depth:** connect + playlist + sync live 2–3 taps deep behind a screen whose title doesn't say what it is; notification access was effectively unreachable before connecting Spotify.
- **i18n:** user-facing toasts were hard-coded English in Kotlin; no Spanish resources.

### Decisions
- **Single activity + Navigation 3** (stable 1.2.2): typed `@Serializable` keys, saveable back stack (rotation, fold, process death), predictive back via `NavDisplay`, per-entry ViewModels. No deep links (nothing external links into the app).
- **Top app bar with a settings action, no bottom navigation / rail:** there is one primary destination (history); a bar or rail with one useful item adds chrome without value. Wide screens use list-detail for history (hinge-aware), settings stays one width-capped column.
- **Onboarding checklist replaces the launch dialog:** Connect Spotify → Allow notification access → Sync, each with a direct action and live status; reachable again from a Home banner while incomplete.
- **Settings hub with 6 sections** (Account, Notification access, Playlist, Detection, Help, About & support); simple actions inline, sub-screens only for Detection, Detect, Help/FAQ, Diagnostics. Search not added (≈20 rows).
- One shared function opens Notification access from every entry point (no Spotify gating).

## Manual QA checklist (needs a Pixel with Now Playing + Spotify Premium)
Install the release build **over the 4.1.0 Play build** (same signing key) to test the upgrade path.

- [ ] **Upgrade while logged in**: no re-login needed; playlist name, history and "Spotify enabled" kept; notification access still granted.
- [ ] **First run / fresh install**: setup dialog appears; Settings → Connect to spotify → Connect → Spotify login (with and without the Spotify app installed) → toast "Now, go to Notification listener…"; playlist "<year> Now Playing" created or found.
- [ ] **Listener permission**: Settings → Enable notification listener opens system settings; GRANTED / NOT GRANTED toast.
- [ ] **Song detection**: play a song near the phone; Now Playing shows it; a new card appears within seconds and the track is in the playlist.
- [ ] **Duplicate skip**: same song again → no second card, nothing added. Song already in the playlist (after sync) → card updated, nothing added.
- [ ] **Sync**: change the playlist name → Done/check → playlist found/created and history reloaded; FAB refresh does the same.
- [ ] **Token expiry**: wait > 1 h, then detect a song → still added (token refreshed).
- [ ] **Offline**: airplane mode → no crash, song skipped (as before).
- [ ] **Reboot**: reboot, do not open the app, play a song → it is added.
- [ ] **Languages**: device language en, es, de, fr, it, nl, pt, pl, ru, ja — one song each; check "Search info" in the song details.
- [ ] **Foldable / tablet**: unfold while viewing a song → list-detail keeps the selection; fold back → detail screen; rotate every screen; no letterboxing.
- [ ] **Release build smoke test** (R8): login, sync and one detection on the minified build.
- [ ] Android 17 device plus one Android 11–16 device (minSdk 30).

## Open questions for you
1. **Spotify app mode**: is the client id in *Development Mode* or *Extended Quota*? In Dev Mode (owner needs Premium; new apps max 5 users; existing apps grandfathered) the shipped 4.1.0 has been broken since 2026-03-09 (search `limit=50` → HTTP 400). This branch works in both modes.
2. **Client secret**: it is in git history and in every shipped APK. I recommend rotating it in the Spotify dashboard and migrating to **Authorization Code + PKCE** (no secret on the device; the library supports it). Existing users' refresh tokens belong to the confidential flow, so they would need one re-login — that's why I did not do it unasked.
3. **Duplicate quirk**: the same Spotify track recognized under a different Now Playing title (e.g. "Song (Radio Edit)") is added again. This contradicts "no duplicates"; it is a small fix in `RecognitionFlow.process` (skip the add when a row for that track exists). Kept pending your decision.
4. **pl / ru / ja separators**: the brief lists them, but the code never had them (old commit 57df6c5 had `pl " - "`, `ru " , "`). These languages go through punctuation stripping, which already turns `Song – Artist`, `Song, Artist`, `Song (Artist)` into `Song Artist`. Want explicit entries anyway?
5. **Search window**: 50 results per query (5 requests) vs. the original 200. Raise it at the cost of more requests per song?
6. **No-separator quirk**: a supported-language title without the separator is searched as an empty string (always fails). Search the full title instead?
7. **Versioning**: now 50 / 5.1.0. Check Play Console → Release → App bundle explorer for the highest uploaded versionCode and raise it if needed.

## Optional / skipped
- Themed (monochrome) launcher icon and de-duplicated round-icon PNGs (the lint warnings) — needs a design asset.
- Instrumented/UI tests (no device here); the Compose UI is covered by the manual checklist.
- WorkManager not used: per-song work takes seconds and was already online-only, so a coroutine scope is lighter. Offline songs are skipped as before (queuing them with a network constraint would be a behavior change — ask if you want it).
- Baseline profile; Hilt/Koin (not needed at this size).

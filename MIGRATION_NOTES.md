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
| Spotify login | **BLOCKED at the time** (later in the day the app was logged in on this phone and a real add worked, see "Real add + duplicate test") — the Spotify app returns `AUTHENTICATION_SERVICE_UNAVAILABLE` instantly (no consent screen, no credentials asked), on debug and release builds alike. Most likely the debug-cert SHA-1 `3B:F0:FA:99:A7:48:6D:4A:41:19:6B:76:6E:50:FF:D1:B6:EF:59:D2` + package are not registered for the client id in the Spotify dashboard. |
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

## Battery measurement — Pixel 3 (2026-12-01)

What happened: the scripted 90-minute run (r8Test build, simulated unplug, 6 rounds of injected searches) did **not** complete as designed:
- the r8Test install at 06:21 never succeeded (no `Success` line; the installed package stayed the 06:05 **debug** build, `DEBUGGABLE`);
- the phone **rebooted 7m48s after the stats reset** (`SHUTDOWN` in the battery history), which also cleared the simulated unplug; only round 1 was logged and the collection step never ran.

What the data still contains (batterystats since the 06:22 reset, collected 09:16): a **real** on-battery window from ~06:44 to ~08:59 (battery level fell 78 → 75 %, so it was a real discharge), plus the 8 min before the reboot.

| Our UID (u0a419, debug build) | Value over 2h23m on battery (2h18m screen off) |
|---|---|
| CPU time | 5.1 s user + 0.76 s system; ~5 % of it with the screen off (310 of 5,990 time-in-state ticks) |
| Partial wakelocks held by the app | none (only system-attributed `*launch*` / `*dexopt*`) |
| Wakeups (Wi-Fi AP wakeups attributed to the app) | 1 |
| Jobs / alarms / syncs | none |
| Network | Wi-Fi 22.6 KB received, 5.9 KB sent (66 / 51 packets); no cellular |
| Estimated drain | **0.098 mAh** (cpu 0.097, wifi 0.0004) of 58.0 mAh computed device drain (0.17 %), 14th in the per-UID list |
| Device baseline for comparison | idle (suspended) 15.4 mAh, screen 13.5 mAh, all-app CPU 8.26 mAh; light doze 74 % of the window, deep doze 16 % |

What it can show: with notification access granted and the listener bound for 2h+, the app held no wakelocks, scheduled no jobs or alarms, and its attributed drain was about 0.04 mAh/hour, mostly from 8 minutes of foreground use (5 foreground sessions, 1 min "top").
What it can NOT show: no A/B baseline without the app was recorded, the window had almost no Now Playing activity (no injected songs ran on battery), the build was debug (no R8), and batterystats attribution is an estimate (actual drain range 41–62 mAh). So this does not prove "no extra battery use"; it shows the idle listener's cost is too small to separate from noise on this device over two hours.

Cleanup: charging state was already real again (AC powered, no `UPDATES STOPPED`); the leftover shell "Battery" notification (posted as title "Battery", tag "test" due to shell quoting) was dismissed.

## Pixel 3 verification — debug build 5.1.0 (50), 2026-12-01

### "Open notification access" from every entry point
| Entry point | Access granted | Access NOT granted |
|---|---|---|
| Home notice ("Finish setting up" → Open notification access) | no button (by design: notice hidden when access is on) | `Settings$NotificationAccessDetailsActivity` (the app's own toggle) |
| Onboarding step 2 | step shows "Done", no button (by design) | `NotificationAccessDetailsActivity` |
| Settings → Notification access row | `NotificationAccessDetailsActivity` | `NotificationAccessDetailsActivity` |
| Detect Now Playing ("Notification access is off") | no button (by design) | `NotificationAccessDetailsActivity` |
| Help / FAQ | no settings button on this screen (text only) | same |
| Restricted-settings help | API 33+ only; not shown on Android 12 | – |
Every launch logged `Opened android.settings.NOTIFICATION_LISTENER_DETAIL_SETTINGS`; Back returned to the calling screen each time. Access was revoked with `cmd notification disallow_listener` and restored afterwards (listener reconnected).

### Navigation
Home, Song detail, Onboarding, Settings, Detection rules, Detect, Help, Diagnostics and Detection → Detect (nested) are all reachable; each survives rotation to landscape and back on the same screen; Back returns to the parent each time and exits from Home. Landscape Home is two-pane and keeps the selected song.
Fixed: in two-pane the refresh FAB covered the last lines of the song details (now 72dp of extra scroll room).

### Detect Now Playing + rules editor
- Detect starts listening when opened (60 s countdown), lists notifications already shown plus new ones, titles masked (`T••• S••• b• T••• A•••••`), "Seen" count increments on repeat posts, Stop → finished list. "Use this" adds the package + channel to the rules ("Added…" toast).
- Editor: Add app (validation rejects `2com.example…` with "Use a package name like com.example.app"), Edit, Delete (immediate, no confirm) and Reset to defaults (with confirm) all work; rules are back to the defaults.
- Not tested: a real Now Playing notification inside Detect (needs music near the phone); shell notifications were used.

### Diagnostics privacy
Compared the full on-screen report with the stored values (without printing them): no access token, refresh token, playlist id/name/owner, account display name, or any song/artist string from the history appears.

### Real add + duplicate test (one song)
`Bohemian Rhapsody by Queen` via the debug hook (`mode notify`, full listener pipeline) → **ADDED** `spotify:track:2JiDi0qAXsPwhPqA2qaKGt` ("Bohemian Rhapsody" — Queen, popularity 89). Same title again (`notify`) → `Debounced`; again without debounce (`process`) → `ALREADY_PROCESSED`, no second add (one `Added` log line in total). Popularity values are returned, so this client id currently gets the field.

## Emulator matrix (2026-12-01, MainScreensTest + screenshots)
| Device | Config | Result |
|---|---|---|
| t37_fold (API 37) | unfolded | PASS |
| t37_fold | folded (outer 1080x2092) | PASS |
| t37_fold | folded, font 200% | PASS, no clipping (titles ellipsize, long package names wrap) |
| t37_tablet (API 37) | default | PASS |
| t37_tablet | landscape | PASS |
| t37_tablet | font 200% | PASS, no clipping |
| t37_fold, **system locale es-US** | folded / folded 200% / unfolded | PASS, every screen in Spanish |

Untranslated strings: `values-es` has all 164 keys (only the app name and "Spotify" are identical, both names). Fixed: the email chooser title was hard-coded English; the "Not detected" marker of synced songs is now translated at display time (stored value unchanged); es onboarding title "Configuración" → "Primeros pasos" (was easy to confuse with "Ajustes"). Left in English on purpose: the per-song search report (stored data, format pinned by tests) and the diagnostics text (for the developer).

## Song matching v2 (2026-12-01; branch `song-matching`, fast-forwarded into `kotlin-modernization`)

### Method
| | v1 (`TrackMatcher`, kept as the characterized baseline) | v2 (`SongMatcher`, now used by `SpotifyRepository`) |
|---|---|---|
| Compared text | `"<track> <artists>"` vs the joined search string | song vs track name AND artist vs artist names, over every song/artist split of the Now Playing title; whole string only when there is no split |
| Normalization | none | lowercase, Latin accents, Cyrillic romanized, brackets, feat./ft., " - Remastered/Live/Radio Edit/Version/Bonus…" suffixes (remix kept), punctuation. Matching only: the search strings sent to Spotify are unchanged (pinned by TitleParserTest/TrackSearchFlowTest) |
| Score | Jaro-Winkler similarity ≥ 0.60 | per field max(JaroWinklerSimilarity, token-set Dice); combined 0.55 song + 0.45 artist; artists in different scripts = unknown (song × 0.85); −0.10 for an unrequested variant (karaoke, live, cover…), −0.03 when the title asks for a variant the candidate lacks; threshold **0.80** |
| Popularity | gates which candidate may replace the best | only breaks near-ties (≤ 0.02); a missing popularity never disqualifies |
| Tribute | rejects the whole query if the last examined candidate looks like a tribute | tribute candidates skipped unless the title says "tribute" |

### Evaluation (real Spotify results, `SongMatchingEvaluationTest`, report in `app/build/matching-report.txt`)
- Cases: `app/src/test/resources/matching/cases.json` (40 development cases: the 10 language titles, remasters, feat., radio edits, live, accents, covers/tributes, reordered, non-Latin, not on Spotify) and `holdout.json` (18 cases written and recorded **after** v2 and its threshold were frozen). Expected matches were written before recording.
- Recordings: every query of the search plan, up to 50 results each, recorded on the Pixel 3 with `--es mode record` (debug only; nothing added anywhere), stored in `matching/recorded/`. Every recorded track had a popularity value, so the missing-popularity path is covered by unit tests only.
- Label correction after the first run (documented in the set): Spotify names three artists differently from Now Playing (Кино = Kino, 米津玄師 = Kenshi Yonezu, Tom = Antônio Carlos Jobim). Numbers are given with and without these aliases.

| Set | Labels | v1 precision / recall | v2 precision / recall |
|---|---|---|---|
| Development (40) | with aliases | 0.925 / 0.974 | **1.000 / 1.000** |
| Development (40) | original | 0.800 / 0.842 | 0.868 / 0.868 |
| Development, first v2 draft (before the fixes below) | original | 0.800 / 0.842 | 0.846 / 0.868 |
| **Held-out (18)** | aliases written in advance | 0.833 / 0.882 | **0.941 / 0.941** |
| Held-out (18) | without aliases | 0.722 / 0.765 | 0.824 / 0.824 |

After the first draft, three general fixes were made while looking at the development cases (whole-string fallback only without a split; Cyrillic romanization; different scripts = unknown artist) plus the requested-variant preference. The development numbers are therefore optimistic; the held-out row is the unbiased one. Threshold sweep on the development set: identical results from 0.76 to 0.84, 0.80 chosen as the centre.

What v2 fixes on these sets: "Imagine" → John Lennon instead of "John Lennon Experience"; `YOASOBI「夜に駆ける」` (artist first) → the right song instead of another YOASOBI song; a live title now picks the live recording; nonsense / unreleased titles no longer match a random song (v1 always picked something).
Known v2 weaknesses (not tuned away): `봄날 (BTS)` matches a same-titled song by another artist because Spotify lists BTS's song as "Spring Day" and a Hangul artist name counts as "unknown" against "BTS"; `Garota de Ipanema de Tom Jobim` is matched to a Jobim recording only because "Paulo Jobim" resembles "Tom Jobim" (the nickname cannot be inferred; the standard recording scores 0.79). Small sets (58 cases): differences of one or two cases are within noise.

### Tests changed on purpose
- `SpotifyRepositoryTest.newSongIsSearchedAddedAndRecorded`: the report line is now `*Score: 1.0000 (song 1.0000, artist 1.0000)` instead of `*The JaroWinklerDistance: 1` (v2 report format). No other existing test changed; `TrackMatcherTest` (incl. `scoreIsASimilarityNotADistance`) is untouched. New: `SongMatcherTest` (18), `SongMatchingEvaluationTest` (fails if v2 regresses precision or recall on either set).

## Final verification (2026-12-01, after the 5.1 UI work and song matching v2)
`./gradlew clean lint test assembleDebug assembleRelease --no-build-cache` → **BUILD SUCCESSFUL** (lint re-run after the last code edit)
- Unit tests: **127/127** (adds DetectionConfig/Diagnostics tests from 5.1, `SongMatcherTest`, `SongMatchingEvaluationTest`).
- Lint: 0 errors, 5 warnings (`IconDuplicates`, cosmetic).
- Release APK (`app-release-unsigned.apk`, 2.1 MB, R8 + resource shrinking): no debug hook (no `DebugNowPlayingReceiver`, `MatchingRecorder`, `debug.INJECT`, `NowPlayingDebug`), no test activity. The only `android.permission.DUMP` reference is androidx `ProfileInstallReceiver` (standard library). No access/refresh tokens, keystores, `local.properties` content or private keys.
- **The Spotify client secret IS in the release APK** (BuildConfig, 1 file), as in every shipped version: the authorization code is exchanged on the device. Removing it needs the PKCE migration (open question 2).

## Decided quirk fixes (2026-12-01)

| Fix | Before | After | Tests changed on purpose |
|---|---|---|---|
| Dedup by Spotify track ID (ecba632) | The same track recognized under another Now Playing title ("Song (Radio Edit)") was added to the playlist again | Not added again; the new title is linked to the same track (outcome `ALREADY_ADDED`). Matched by track ID, or by display name for rows without an ID (stored before this change). Two different IDs with the same name are still different recordings. Synced rows behave as before. | `RecognitionFlowTest.quirkSameTrackUnderADifferentNowPlayingTitleIsAddedAgain` → `sameTrackUnderADifferentNowPlayingTitleIsLinkedNotAddedAgain` (+5 new tests) |
| Title without the language separator (05eee07) | Searched as an EMPTY string, always "Fail to search this song" | The full title goes through the usual normalization (punctuation stripping, then prefix fallbacks). Live check: "Sweet Dreams - Eurythmics" (English phone) → "Sweet Dreams (Are Made of This) - 2005 Remaster" | `TrackSearchFlowTest.supportedLanguageWithoutSeparatorSearchesEmptyString` → `…SearchesTheFullTitle` (+2 new tests). `TitleParser.joinSupported` still returns "" (its tests are unchanged). |

Song-matching evaluation sets: **unchanged** (development v2 1.000 / 1.000, held-out v2 0.941 / 0.941). Every one of the 58 titles contains its separator, so fix 2 changes no search plan (now enforced by `SongMatchingEvaluationTest.recordingsMatchTheCurrentSearchPlan`), and each case is a first recognition in an empty history, so fix 1 cannot apply.

### History schema v2 (additive)
Room auto-migration 1 → 2, `Song_table` gains two nullable columns at the end:
- `spotifyTrackId TEXT`: set for recognized and synced rows; NULL on rows stored before.
- `addedByApp INTEGER`: 1 = this app added the track to the playlist for this row; 0 = it did not (synced, linked duplicate, failed add, not found); NULL = unknown (row stored before). A failed add is recorded as 0.
`schemas/…/1.json` and its identity hash are untouched; `2.json` added. `SongDatabaseMigrationTest` opens a hand-built v1 database (as left by 4.x / 5.1) and checks every row survives with NULL in the new columns. No DataStore change.

## Report wrong song (2026-12-01)

Entry points: song detail (phone screen and two-pane), the card's ⋮ menu ("More options for <song>" for TalkBack), and Settings → Help → "Report a wrong song" (not tied to a song). The Settings row used to open the public Google Sheet; that link is still on the Help screen.
Sheet: reason (Different song · Wrong version (karaoke, instrumental, tribute, live) · Not found · Added twice · Other), optional details (max 300), the exact report text, a note that nothing is sent without the user's action, then **Copy** and **Send by email**. Both buttons stay disabled until a reason is chosen.

Send by email: `ACTION_SENDTO` `mailto:<Links.EMAIL>?subject=…&body=…` → `ACTION_SEND` (text/plain) → clipboard + toast "No email app found. The report was copied…". Subject: `Wrong song report - v<versionName>`. Gmail on the Pixel 3 ignored EXTRA_SUBJECT/EXTRA_TEXT on SENDTO (it filled only the address), so subject and body travel in the mailto URI (RFC 6068).

### Privacy review
Built from an explicit allowlist (`core/WrongSongReport.Input`, filled field by field in `data/report/ReportSources`), not by sanitizing a bigger text.
| Can be sent (only when the user taps Copy/Send) | Never included |
|---|---|
| Now Playing title of that one row; chosen track name, artists, Spotify track ID; score lines and matcher version; search strings; status (added / already in playlist / not found) | access/refresh tokens, client id, client secret |
| app versionName/versionCode, Android version/API, device manufacturer + model, locale | account name/e-mail/user id, playlist name/id/owner, the playlist-name setting |
| accepted Now Playing packages/channels | other history rows, the last song, notification text other than that title |
| reason code and the user's comment (max 300 chars) | Android ID, serial, advertising ID or any other identifier |
The comment is typed by the user, so it is also redacted against the secret values above (tokens, client id/secret, playlist, account) in case one is pasted. `WrongSongReportTest.noSecretOrOtherHistoryEverAppears` fills every one of those fields with sentinel values and fails if any appears in any report; it was mutation-checked (leaking the playlist name makes it fail). The Diagnostics screen is unchanged and still contains no song titles; the report needs them, which is why it is a separate allowlist.

"No data is collected" stays true: the app has no backend and sends nothing by itself; a report leaves the phone only through an app the user opens and confirms. Suggested wording updates (not made; your call):
- App, About → Privacy summary: "No data is collected. Reports are only sent if you send them yourself."
- Play listing / Data safety: still "no data collected/shared" by the app. If the listing mentions support, add "You can report a wrong song by e-mail; you see the full report before sending it."

Sample report (FAKE data):
```
Wrong song report (format 1)
Reason: different_song
Comment: It played the live version

Now Playing title: Fake Song by Fake Artist
Chosen track: Fake Song — Fake Artist
Track ID: 0FAKE0TRACK0ID0000000
Status: added by this app
Matcher: SongMatcher v2
Scores:
  *Score: 0.9100 (song 1.0000, artist 0.8000)
Searches:
  Fake Song Fake Artist

App: 5.1.0 (50)
Android: 12 (API 31), Google Pixel 3, en-US
Now Playing rules: packages=com.google.android.as, com.google.intelligence.sense; channels=com.google.intelligence.sense.ambientmusic.MusicNotificationChannel

Evaluation case (see MIGRATION_NOTES.md, "Using a wrong-song report"):
{"id":"report_fake_song_by_fake_artist","cat":"report:different_song","lang":"en","title":"Fake Song by Fake Artist","expect":{"artist":"TODO","name":"TODO"},"reported":{"reason":"different_song","picked":"Fake Song — Fake Artist","trackId":"0FAKE0TRACK0ID0000000","status":"added","matcher":"SongMatcher v2","app":"5.1.0"}}
```

### Using a wrong-song report
1. Copy the JSON line under "Evaluation case" into `app/src/test/resources/matching/cases.json` (development set) or `holdout.json` (only for cases you will not tune on), inside `"cases"`.
2. Replace the TODOs: `"artist"` = the right artist as Spotify names it (add `"aliases"` if Now Playing shows another name), `"name"` = a regex for acceptable track names (e.g. `"^bohemian rhapsody\\b"`), optional `"allow"` (e.g. `"live"`). Use `"expect": null` if the song is not on Spotify. The `"reported"` object is ignored by the loader.
3. Record the real Spotify results with the debug build on a logged-in phone:
   `adb shell "am broadcast -a com.jaime.addtracksspotifynowplaying.debug.INJECT -n com.jaime.addtracksspotifynowplaying/.debug.DebugNowPlayingReceiver --es mode record --es id <id> --es lang <lang> --es title \"<title>\""`
   `adb exec-out run-as com.jaime.addtracksspotifynowplaying cat files/matching/<id>.json > app/src/test/resources/matching/recorded/<id>.json`
4. `./gradlew testDebugUnitTest --tests '*SongMatchingEvaluationTest'` and read `app/build/matching-report.txt`.

### Tests and verification
Unit: `WrongSongReportTest` (11: sentinel store, redaction, 300 chars, allowlisted fields, reason codes, status mapping, v1/v2 score lines, no-song report, evaluation-case JSON), `ReportSenderTest` (5, Robolectric with strict activity resolution: email app / share only / no handler → clipboard + toast, mailto encoding). Compose (instrumented) `ReportSheetTest` (5: disabled until a reason, preview = what Copy/Send hand over, 300 chars, radio-button roles, 48dp touch targets, no-song report): passed on the Pixel 3 at 100 % and 200 % font. On the Pixel 3 (screenshots): ⋮ menu → sheet → preview → Copy; Settings → Help entry; 200 % font; Send by email opened Gmail with To/Subject/body (draft discarded each time, nothing sent).

### Incident during verification (not reproduced)
Once, right after opening the sheet, two playlist syncs ran 0.36 s apart (log: two "Login check: OK", two "Synced … tracksLoaded=4"). A sync only reads the playlist, but it reloads the local history from it, so the recognized titles of "Bohemian Rhapsody" and "The River" became "Not detected" rows (playlist unaffected). The report code calls nothing that syncs; three further attempts, including an exact replay, did not reproduce it. Added: every sync logs its source ("home refresh button", "settings", "onboarding", "playlist rename", "login") and syncs are serialized, so two can no longer interleave their wipe-and-reload.

Commit note: ecba632 left the instrumented test sources uncompilable (MainScreensTest used the old insert signature; unit tests and assembleDebug were green); fixed in 4e89237. Every later commit was checked with assembleDebug + assembleDebugAndroidTest + unit tests (+ lint).

## Fix this song — manual correction (merged into `kotlin-modernization` after the follow-up checks)

Flow: song detail → **Fix this song** → search (prefilled: the title as the app would search it; for synced rows the stored track name) → results (name, artists, album; "More results" up to 50; no cover art: it would need an image library) → pick → confirmation ("… will be added" / "… will be removed, because this app added it" or "… stays in your playlist: this app did not add it") → progress → outcome text, **Retry** on errors (401 → "session expired", 429 → busy, network → offline, other → "Spotify did not accept the change"; the existing `ApiResult` types). The work runs on the app scope, so leaving the screen does not cut a change in half; state survives rotation (ViewModel per entry).

### Spotify API (official reference, checked 2026-12-01)
- Remove: `DELETE /v1/playlists/{playlist_id}/items`, body `{"items":[{"uri":"spotify:track:…"}], "snapshot_id":"…"}` (max 100 items), response `{"snapshot_id"}`; the Feb-2026 changelog lists `DELETE /playlists/{id}/tracks` as removed ("use … /items"); the migration guide says Extended-Quota apps are not affected, and `/items` works in both modes (the app already uses `/items` for read and add).
- Scopes: `playlist-modify-public`, `playlist-modify-private` (already requested at login; login flow unchanged).
- **No `positions` field** exists, and the page does not say what happens with duplicates (the old endpoint removed every occurrence of the URI). So the app never removes a track that is in the playlist more than once.
- `snapshot_id` is read (`GET /v1/playlists/{id}?fields=snapshot_id`) right before the DELETE, so Spotify validates against the state the app just read.
- Playlist items carry `added_at` and `added_by.id`; the app compares `added_by.id` with the current user (`GET /v1/me`).

### Rules (TrackCorrector)
1. Read the whole playlist and the current user.
2. Add the picked track unless that track ID is already in the playlist (dedup).
3. Remove the old track automatically only if ALL hold: the history row says this app added it (`addedByApp = 1`), it is in the playlist exactly once, and that copy was added by the current user. Otherwise the app asks first (see "Follow-up decisions", 2); a track in the playlist more than once is never removed.
4. Add before remove: a failure in between leaves both tracks, never neither; Retry skips the add (already there) and tries the removal again. After such a retry the new track is recorded as "not added by this app" (conservative: a later correction will not remove it).
5. Update the history row (track, ID, added-by-app, a "Corrected by you on …" note) and store the correction.

### Correction lookup (the allowed recognition change)
Before searching, recognition looks up a stored correction for exactly that Now Playing title (case-insensitive, no LIKE wildcards). If found, that track is used (no search; report line "Your correction: … (not searched)"), then the usual dedup/add applies. Other titles are searched normally. No correction is stored for synced rows (their title is the "Not detected" marker).

### Schema v3 (additive)
Room auto-migration 2 → 3 adds a table; existing tables unchanged:
`corrections (nowPlayingTitle TEXT NOT NULL COLLATE NOCASE PRIMARY KEY, trackId TEXT NOT NULL, trackName TEXT NOT NULL, artists TEXT NOT NULL, createdAt INTEGER NOT NULL)`.
`3.json` exported; `SongDatabaseMigrationTest` covers v1 → v3 and v2 → v3; `SchemaCompatibilityTest` pins v1, v2 and v3. No DataStore change.

### Tests
`TrackCorrectorTest` (14, MockWebServer): exact request sequence and DELETE body/snapshot; every "kept" rule (no DELETE sent); dedup of the picked track; 429 on add (nothing changed, retry works); 401 on remove after a successful add (row untouched, retry removes without re-adding); network error while reading; no playlist; correction used before searching (after the history is wiped, no search request) and only for that title; no correction for the "Not detected" marker. Removal rules mutation-checked (allowing 2 copies or ignoring `added_by` makes tests fail). 170/170 unit tests; Compose tests pass on the Pixel 3.

### Pixel 3 verification with your playlist (2026-12-01, via the app UI; state read through the API with the debug hook `--es mode playlist`)
Before (5 items): Bird Set Free (`44p0C72gL2FbjWbzkUFfTf`), Chandelier (`4VrWlk8IQxevMvERoX08iC`), The River (`7HrzErXq3TsKOY1gmdIShB`), Bohemian Rhapsody (`2JiDi0qAXsPwhPqA2qaKGt`, added 08:41:33Z), Sympathique — Pink Martini (`1sKpay0q1lsH8RgafNzdI1`, added 10:00:39Z by the listener from real music, not by these tests).
1. Fix "Bohemian Rhapsody" → picked "Bohemian Rhapsody - Live Aid" (Queen). The row had been re-marked "not added by this app" by the unexplained sync (see Report section), so the dialog said it would stay. Result: **added** `spotify:track:0iL5gfXRAPHHMho1MSzZjK` (Live Aid, 10:10:58Z); **nothing removed**. Playlist: 6 items.
2. Fix the same row back to the original (`2JiDi0qAXsPwhPqA2qaKGt`, identified by recording the same search): dialog said Live Aid would be removed because this app added it. Result: original **not added again** (already there), **removed** `spotify:track:0iL5gfXRAPHHMho1MSzZjK`. Playlist: the same 5 items, IDs and `added_at` as before.
Net change to your playlist: none. The Live Aid version was added and then removed.

## Follow-up decisions (2026-12-01)

### 1. Merge of `manual-correction` (done, fast-forward, after these checks)
- Migration tests with realistic rows (`SongDatabaseMigrationTest`): hand-built databases exactly as real installs left them (tables, Room master table with that version's identity hash, `user_version`), now 1 → 4, 2 → 4 and 3 → 4. Rows: recognized (multi-line search info), synced "Not detected", not found, all-NULL, Cyrillic, Japanese, emoji, `%`/`_` wildcards, quotes; v2/v3 rows with every combination of track ID and added-by-app (1 / 0 / NULL). **Every column of every row is read with plain SQL before and after and must be identical**; new columns are NULL; `user_version` and the identity hash equal the latest schema JSON; corrections survive 3 → 4. All pass.
- `fallbackToDestructiveMigration` (any variant): **none** anywhere in `app/src`.
- Schema JSONs committed: `app/schemas/com.jaime.addtracksspotifynowplaying.data.db.SongDatabase/1.json`, `2.json`, `3.json` and (decision 5) `4.json`.
- On the Pixel 3 the real database went 3 → 4 with all 10 rows unchanged.

### 2. Removing a track the app cannot prove it added
No timestamp matching. "Fix this song" removes the old track by itself only when it is provably this app's single copy (row flag added-by-app, exactly one copy, added by the current user). Otherwise (synced rows, rows from before schema v2 — located by their exact stored name —, a copy added by someone else) the new track is added and then the app asks: **"I can't verify that this app added this track. Remove it anyway?"** with a one-line reason. **Cancel is the default**: it is the prominent button, and Back / tapping outside also keep the track. Only "Remove anyway" calls `TrackCorrector.removeConfirmed`, which re-reads the playlist and removes only if the track is still there exactly once. A track that is in the playlist more than once is never removed (the API would remove every copy). Tests: `TrackCorrectorTest` (16; no DELETE is sent in any unconfirmed case). Not exercised on the device (it needs one more add/remove on your playlist); the dialog text and buttons are in `FixSongScreen.RemoveAnywayDialog`.

### 3. Settings → Help
"Report a wrong song" (in-app report) stays the main entry; "Shared report spreadsheet — Public Google Sheet, opens in your browser" was added right below it.

### 4. Privacy wording (applied, EN + ES)
- About → Privacy summary: "No data is collected. Reports are only sent if you send them yourself." / "No se recoge ningún dato. Los informes solo se envían si los envías tú."
- Privacy dialog, appended: "If you report a wrong song, you see the whole report first and it is sent only by your own email app, when you send it." / "Si informas de una canción incorrecta, ves el informe completo antes y solo se envía desde tu propia app de correo, cuando tú lo envías."

Play listing, paste-ready (end of the full description):
> **Privacy.** Now Playing to Spotify has no servers, analytics, trackers or ads. It reads only the Now Playing notification on your phone and talks only to Spotify, to search for the song and add it to your playlist. If a song is matched wrongly you can report it: you see the whole report first, and it is sent only from your own email app, when you choose to send it.

> **Privacidad.** Now Playing to Spotify no tiene servidores, analíticas, rastreadores ni anuncios. Solo lee la notificación de Now Playing de tu teléfono y solo se comunica con Spotify, para buscar la canción y añadirla a tu lista. Si una canción se identifica mal, puedes informar de ello: ves el informe completo antes y solo se envía desde tu propia app de correo, cuando tú decides enviarlo.

Data safety form, recommended answers (my reading of Play's definitions; please check them in the Play Console help before submitting):
- "Does your app collect or share any of the required user data types?" → **No**. The developer receives nothing from the app; reports reach the developer only as an email the user writes and sends from their own email app (outside the app), which Play does not count as collection by the app.
- If you prefer the conservative reading (song titles go from the phone to Spotify to search and add them to the user's own playlist): declare **App activity → Other actions**, Collected: yes, Shared: no (transfer to Spotify at the user's request, to the user's own account), Processed ephemerally: no, Required (core function), Purpose: App functionality.
- "Is all of the user data collected by your app encrypted in transit?" → Yes (HTTPS only).
- "Do you provide a way for users to request that their data is deleted?" → The app keeps its history only on the phone ("Reset detection history" deletes it; uninstalling deletes everything).

### 5. Non-destructive playlist sync (schema v4)
See commit fe53c7e. Behavior changes:
- **Sync no longer wipes the history.** Before: every sync deleted all rows and reloaded the playlist as "Not detected", losing recognized titles, search info, track IDs and flags (that is how Bohemian Rhapsody and The River lost theirs). Now existing rows are kept as they are; only the new `inPlaylist` mark changes.
- **Tracks removed on Spotify stay in the history**, shown as "No longer in your playlist". If the same track is recognized again under a *new* title it is added again (dedup follows the playlist); the *same* title is still processed only once.
- **Titles processed before a sync are no longer processed again after it** (before, the wipe made the app search them again).
- One "Not detected" row per playlist track (before: one per playlist entry, so a track in the playlist twice got two rows).
- Pure "Not detected" duplicates are removed (the only deletion).
- "Reset detection history" still deletes everything (explicit user action, unchanged).
- The playlist is read completely before the history is touched; a failure changes nothing.

Pixel 3 (real data): before the first merge sync the history had 10 rows: four tracks twice as pure placeholders (ids 16–22, plus 23 which carried the "Fix this song" note) — confirming the interleaved double sync seen earlier. Merge result: kept 6, removed 4 duplicate placeholders (19, 20, 21, 22), inserted 0, marked 5 in playlist; the "Sympathique" row kept its title, search info and added-by-app; the not-found row untouched. A second sync changed nothing. **Bohemian Rhapsody and The River:** their recognized titles are not in the app's data any more (no row, correction or search info holds them), so they stay "Not detected". (They were "Bohemian Rhapsody by Queen", recognized 09:41:21, and "The River by Bruce Springsteen", 08:08:58, per this session's logs — not app data; can be restored by hand if you want.)

### 6. "Sympathique" by Pink Martini
From the app's database (values not printed): the row has a real Now Playing title (not the "Not detected" marker) naming Pink Martini, a real search record ("My search …"), added-by-app = 1, recognized at 11:00:37 local; the playlist copy was added at 10:00:39Z (11:00:39 local). **It was a real detection** by the listener, not a test.

## Now Playing 2026 changes (2026-12-01)

### Facts: verified vs. not verified
| Fact | Status | Source |
|---|---|---|
| March 2026 Pixel Drop: Now Playing became a standalone app and the song notifications stopped | Reported | [Android Authority](https://www.androidauthority.com/pixel-now-playing-notifications-restored-3708730/), [nowplayinghistory.com](https://www.nowplayinghistory.com/articles/the-march-2026-pixel-feature-drop-the-end-of-native-now-playing-access) |
| Standalone app package `com.google.android.apps.pixel.nowplaying` | **Verified**: the Play listing exists ("Now Playing - Apps on Google Play"); 9to5Google links to it | Play Store, [9to5Google 2026-09-17](https://9to5google.com/2026/09/17/pixel-now-playing-tweaks/) |
| Pixel 6+ only | Reported (not on the Play page text I could read) | [PhoneArena](https://www.phonearena.com/news/google-could-restore-now-playing-notification-feature_id182833) |
| Sept 2026: "Recognized Music Notifications" restored by a server-side change with Now Playing 2026.08.27x and Android System Intelligence C.6; enabled by default | Reported | 9to5Google 2026-09-17 |
| Rollout is gradual / not everyone has it | Reported | [Android Police](https://www.androidpolice.com/google-pixel-now-playing-notifications-return/) |
| Settings path | Two descriptions: "Now Playing Settings → Notifications" (9to5Google) and "allow Android System Intelligence notifications" (Android Authority). The path you gave, Settings → Display → Lock screen → Now Playing → Notifications, comes from older guides; the app copy gives both. | as above |
| **Which package posts the restored notification** (the Now Playing app or Android System Intelligence) | **NOT verified** | – |
| **Its channel ID** | **NOT verified** | – |
| **Its format** (title "Song by Artist" vs. split fields) | **NOT verified** | – |
| Legacy notification (Pixel 3, Android 12): `com.google.android.as`, channel `com.google.intelligence.sense.ambientmusic.MusicNotificationChannel` ("Recognized Music Notifications"), category `transport`, `android.title` = "Song by Artist", `android.text` = hint "Tap to see your song history", `android.substName` = "Now Playing" | **Verified** on the Pixel 3 (live notification, values read masked) | `dumpsys notification` |

### What changed in the app
1. **Packages**: defaults are `com.google.android.as`, `com.google.intelligence.sense`, `com.google.android.apps.pixel.nowplaying`. A package list stored before (edited, or saved by "Use this" in Detect) gets the new package once (`np_defaults_version`).
2. **Unknown channels are reviewed, not dropped**: a notification from an accepted package on a channel the rules do not accept is never processed automatically, but recorded (masked, on the phone only) and Home shows right away "New Now Playing notification type detected – Review" with **Use it** (one tap adds the channel rule) and **Not a song**. Still ignored: Live Caption, model downloads, channels with download/update/upgrade/promo/marketing/tips/survey/feedback/onboarding, categories promo/progress/recommendation/service/sys/err, ongoing notifications. Replaces the 10-minute "different channel" hint.
3. **Parser tolerance** (`NowPlayingExtractor`, logged as `Now Playing format: <package> / <channel> (<FORMAT>[/field])`): TITLE_WITH_SEPARATOR (legacy), SPLIT_FIELDS (title = song, text/subText/bigText = artist; leading "by " and " · Album" removed), TEXT_WITH_SEPARATOR (no title), TITLE_ONLY. On the legacy channel the hint in android.text is never used as an artist (verified structure); pl/ru/ja legacy titles are unchanged.
4. **Copy (EN + ES)**: "Pixel 6 or newer" note in Help (always), Onboarding and Detect (standalone app installed or Android 13+); the "Waiting for Now Playing" notice says the same; **Now Playing settings** button opens the Now Playing app info, else Android System Intelligence app info, else Settings.
5. **Reports / Diagnostics**: Now Playing app and ASI versions (PackageManager), last matched "package / channel (format)", last rejected "package / channel (reason)"; Detect → **Report this type** (package, channel, category, every text field MASKED, versions; preview, then Copy or Send by email). Allowlist + leak tests kept and extended.

Additive DataStore keys (no Room change): `np_defaults_version`, `np_review_candidates`, `np_last_match`, `np_last_rejected`.

### Verified on the Pixel 3 (Android 12, legacy path only)
- Debug hook, preview (search only): legacy shape (title "Bohemian Rhapsody by Queen" + hint text) → TITLE_WITH_SEPARATOR; title "Bohemian Rhapsody" + text "Queen" → SPLIT_FIELDS/text; bigText "by Queen · A Night at the Opera" → SPLIT_FIELDS/bigText; all three found "Bohemian Rhapsody — Queen".
- Real notifications through the listener (`adb shell cmd notification post -t '<title>' <tag> '<text>'`, package `com.android.shell` temporarily accepted): channel `shell_cmd` unknown → review notice shown immediately, masked example; **Use it** → next post processed as `SPLIT_FIELDS/text`; legacy shape → `TITLE_WITH_SEPARATOR` (hint ignored). Test titles were already in the history, so nothing was searched or added. Rules reset to defaults and test notifications removed afterwards.
- Detect → Report this type: package, channel, masked fields, ASI `S.38.playstore.pixel3.508133481 (7290550)`, last match/rejection.
- "Now Playing settings" on the Pixel 3 (app not installed) opened Android System Intelligence → App info.
- API 37 emulator (Spanish): the note appears in Onboarding, Detect and Help.

**NOT covered**: any Pixel 6+; the real restored notification; Android 13–17 hardware.

### What I need from a tester with a Pixel 6+ on Android 16/17
1. Update Now Playing and Android System Intelligence in the Play Store; turn on Now Playing notifications (Now Playing settings → Notifications, and allow Android System Intelligence notifications).
2. Install the **debug** build (`app-debug.apk`, `adb install -r`), connect Spotify and allow notification access.
3. Play a song near the phone; when the Now Playing notification appears, open Settings → Detect Now Playing (or wait for the "New Now Playing notification type detected" notice).
4. On the card of the Now Playing notification tap **Report this type** and send it (it contains package, channel ID, category, which fields exist — title/text/subText/bigText — with masked values, and the Now Playing / ASI versions; nothing in clear).
5. Optional, with adb: `adb logcat -s NowPlayingProcessor:I` while a song is recognized, to see `Now Playing format: …` and `New notification type for review: …`.
With that I can make the right channel a default and confirm which format branch is used.

## Spotify login: Authorization Code + PKCE, client secret removed (2026-12-01)

### Research (sources)
| Fact | Source |
|---|---|
| PKCE is "the recommended authorization flow if you're implementing authorization in a mobile app ... where the client secret can't be safely stored" | [Spotify: Authorization Code with PKCE](https://developer.spotify.com/documentation/web-api/tutorials/code-pkce-flow) |
| Authorize: `GET https://accounts.spotify.com/authorize` with client_id, response_type=code, redirect_uri, state, scope, code_challenge_method=S256, code_challenge. Verifier 43–128 chars (letters, digits, `_ . - ~`); challenge = SHA-256, base64 with `+/` → `-_`, no padding | same |
| Exchange: `POST /api/token`, form body grant_type=authorization_code, code, redirect_uri, client_id, code_verifier; no secret | same |
| Refresh: grant_type=refresh_token, refresh_token, client_id ("only required for the PKCE extension"); the Basic Authorization header is "only required for the Authorization Code" flow. A refresh may not return a new refresh token: keep the old one | [Spotify: Refreshing tokens](https://developer.spotify.com/documentation/web-api/tutorials/refreshing-tokens) |
| `invalid_grant` = expired/revoked/invalid refresh token: "discard the refresh token and start the appropriate authorization code flow instead of retrying" | same |
| Refresh tokens live 6 months; refreshing does not extend them | same |
| android-auth: release 2.2.0 "Requesting token now uses PKCE"; 5.0.0 bytecode (checked locally with javap): `AuthorizationRequest.Builder.setPkceInformation(PKCEInformation(verifier, challenge, method))`; `toUri()` (browser) appends `code_challenge` + `code_challenge_method`; the Spotify-app handoff (`SpotifyNativeAuthUtil`) passes `CODE_CHALLENGE(_METHOD)`; `LoginActivity` exchanges the code itself ONLY for `Type.TOKEN`, a `Type.CODE` request returns the code to the app | [android-auth releases](https://github.com/spotify/android-auth/releases), local `auth-5.0.0.aar` |
| Docs do not say whether an old-flow refresh token can be refreshed with client_id only | – (tested, below) |

### Real test on the Pixel 3 (debug hook `--es mode refreshprobe`, logs only status + error code)
| Session | Request | Result |
|---|---|---|
| old flow (client secret) | client_id only, no secret | **HTTP 400 `invalid_request`** (twice) |
| old flow (control) | same + Basic client secret | HTTP 200 |
| after reconnecting with PKCE | client_id only, no secret | **HTTP 200** (no new refresh token returned) |
So existing sessions cannot be kept without the secret: one reconnect is required.

### Implementation
- Login: android-auth 5.0.0 unchanged for the user (Spotify app, else browser), `Type.CODE` + `setPkceInformation` + random `state`; verifier (64 random bytes → 86 chars) and state in `rememberSaveable` (survive process death) until the callback; the state is checked (constant-time). On the Pixel 3 the Spotify-app handoff returned the state correctly (`stateOk=true`).
- Exchange and refresh send no secret and no Authorization header. Tokens stay in the same keys; additive DataStore key `spotify_auth_method` = `pkce`.
- Old-flow sessions (no marker) are never refreshed; `invalid_grant` / `invalid_request` / `invalid_client` / `unauthorized_client` sign the session out (tokens dropped, nothing else); network / 5xx / 429 keep it. Single-flight refresh kept.
- Fix found by the new concurrency test: the token client now has its own OkHttp dispatcher (a shared one could deadlock when every slot is held by a 401 waiting for the refresh).
- `Settings.needsReconnect` → Home "Reconnect to Spotify" (EN + ES, one button), Settings "Reconnect needed", onboarding step not done. Song recognition is skipped quietly (no search, no history row, no toast; the debounce is not consumed); a 401 during a search no longer records "not found".
- Removed: `BuildConfig.SPOTIFY_CLIENT_SECRET`, the `local.properties` / `SPOTIFY_CLIENT_SECRET` plumbing, `SpotifyConfig.clientSecret`, all secret parameters in code and tests. The `spotify.clientSecret` line in your local `local.properties` is no longer read (you can delete it).

### Secret check (value read from local.properties, never printed)
Source tree, generated build sources, release APK (dex, resources, manifest), release AAB, debug APK, git-tracked files at HEAD: **not found**. Git history: **found** (2 commits).

### Upgrade test on the Pixel 3 (real old-flow session)
Before: 16 history rows (12 recognized, 3 synced, 1 not found), playlist id/name present, no auth marker. Installed the new debug build over it (`adb install -r`):
1. Home showed "Reconnect to Spotify"; three injected songs were skipped (`NeedsReconnect`, one log line, nothing searched or recorded, history fingerprint unchanged).
2. Reconnect → Spotify app consent → `type=code, stateOk=true` → PKCE exchange OK → sync (non-destructive): kept 16, inserted 0.
3. After: same history fingerprint, same playlist id/name fingerprints, marker `pkce`; client_id-only refresh → HTTP 200.
4. One test song: "Wonderwall by Oasis" → ADDED `spotify:track:5qqabIl2vWzo9ApSC317sa` ("Wonderwall - Remastered" — Oasis). Remove it from "2026 Now Playing".

### "What's new" (Play, ≤ 500 characters)
EN:
> Safer Spotify sign-in: the app no longer contains any secret. After updating, tap "Reconnect" once — your history, playlist and settings are kept. Also new: report a wrong song (you see the report before sending), fix a wrong match, and better support for Pixel 6+ after the 2026 Now Playing changes.

ES:
> Inicio de sesión en Spotify más seguro: la app ya no contiene ningún secreto. Tras actualizar, pulsa «Volver a conectar» una vez; se conservan tu historial, tu lista y tus ajustes. Además: informa de una canción incorrecta (ves el informe antes de enviarlo), corrige una coincidencia errónea y mejor soporte para Pixel 6 y posteriores tras los cambios de Now Playing de 2026.

### Manual steps for you
1. **Spotify dashboard**: nothing new to register. PKCE uses the same client ID and the already registered redirect URI `spotify-sdk://auth`. (Package name + SHA-1 of the Play signing key still need to be registered for the Spotify-app login, as before.)
2. **Rotating the old client secret**: installed old versions (4.1.0 / 5.0.3 from Play) refresh their tokens with that secret; rotating it logs them out until they update. Recommended: rotate once most users run 5.1.0 (Play Console → Statistics / release dashboard), or immediately if the secret is believed to be abused.
3. **Git history** still contains the old secret: do not make the repository public before rotating it (or rewrite the history).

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
- [ ] Android 17 device plus one Android 8–16 device (minSdk 26).

## Open questions for you
1. **Spotify app mode**: is the client id in *Development Mode* or *Extended Quota*? In Dev Mode (owner needs Premium; new apps max 5 users; existing apps grandfathered) the shipped 4.1.0 has been broken since 2026-03-09 (search `limit=50` → HTTP 400). This branch works in both modes. Observed 2026-12-01: search results for this client id include `popularity`, which Development-Mode apps no longer receive, so it does not currently look restricted.
2. ~~Client secret / PKCE~~: done — PKCE, no secret in the app (see "Spotify login: Authorization Code + PKCE"). Still open: rotating the old secret (it is in git history and in versions 4.1.0 / 5.0.3).
3. ~~Duplicate quirk~~: fixed (dedup by Spotify track ID, see "Decided quirk fixes").
4. **pl / ru / ja separators**: the brief lists them, but the code never had them (old commit 57df6c5 had `pl " - "`, `ru " , "`). These languages go through punctuation stripping, which already turns `Song – Artist`, `Song, Artist`, `Song (Artist)` into `Song Artist`. Want explicit entries anyway?
5. **Search window**: 50 results per query (5 requests) vs. the original 200. Raise it at the cost of more requests per song?
6. ~~No-separator quirk~~: fixed (full title is searched, see "Decided quirk fixes").
7. **Versioning**: now 50 / 5.1.0. Check Play Console → Release → App bundle explorer for the highest uploaded versionCode and raise it if needed.

## Optional / skipped
- Themed (monochrome) launcher icon and de-duplicated round-icon PNGs (the lint warnings) — needs a design asset.
- Instrumented/UI tests (no device here); the Compose UI is covered by the manual checklist.
- WorkManager not used: per-song work takes seconds and was already online-only, so a coroutine scope is lighter. Offline songs are skipped as before (queuing them with a network constraint would be a behavior change — ask if you want it).
- Baseline profile; Hilt/Koin (not needed at this size).

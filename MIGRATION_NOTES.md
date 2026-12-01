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

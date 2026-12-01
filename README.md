# Now Playing to Spotify

**English** · [Español](README.es.md)

Adds the songs your Pixel's **Now Playing** recognizes to a Spotify playlist, automatically.

[Get it on Google Play](https://play.google.com/store/apps/details?id=com.jaime.addtracksspotifynowplaying) · package `com.jaime.addtracksspotifynowplaying`

<p>
  <img src="docs/screenshots/02-home.png" width="230" alt="Home screen: a list of recognized songs, each with the Spotify track that was added">
  <img src="docs/screenshots/03-song-detail.png" width="230" alt="Song detail: the Now Playing title, the Spotify song, the time and the search details, with Fix this song and Report wrong song buttons">
  <img src="docs/screenshots/06-settings.png" width="230" alt="Settings: Spotify connected, notification access allowed, playlist name and last synchronization">
</p>

## How it works

1. Pixel's Now Playing recognizes a song playing nearby and shows a notification.
2. The app reads only that notification (Android notification access), takes the song and artist, and searches Spotify.
3. The best match is added to your playlist (by default `<year> Now Playing`; you can rename it). A song that is already in the playlist is not added again.

The listener is event-driven: no polling, timers, background jobs or wakelocks. The app only works when Now Playing posts a new song. No ads.

## Requirements

- A Google Pixel with **Now Playing** turned on.
- **Spotify Premium** and the Spotify app (without the app, login opens Spotify's website).
- Android 8.0 or newer (minSdk 26). The app installs on other phones, but songs can only be detected where Now Playing exists.

## Important: Now Playing changes in 2026

Google changed Now Playing during 2026. According to press reports, since the March 2026 Pixel Drop Now Playing is a separate app on Pixel 6 and newer (`com.google.android.apps.pixel.nowplaying`), and the song notification this app reads stopped appearing. Reports from September 2026 say Google is bringing the notification back gradually with a server-side change. To get it you may need to update Now Playing and Android System Intelligence and allow their notifications. The app shows these steps under "Pixel 6 or newer".

What is verified and what is not:

| | Status |
|---|---|
| Legacy notification (Android System Intelligence, Pixel 3 / Android 12): package, channel and "Song by Artist" title format | Verified on a real device |
| Standalone Now Playing app package exists on Google Play | Verified |
| Which package posts the restored notification on Pixel 6+, its channel and its text format | **Not verified** (no Pixel 6+ was available) |

Because of this, the app also accepts the new package and several notification layouts. A notification from Now Playing on an unknown channel is never used automatically: Home shows a "New Now Playing notification type detected" notice so you can review it. Details are in [MIGRATION_NOTES.md](MIGRATION_NOTES.md) ("Now Playing 2026 changes"). If you have a Pixel 6 or newer, a **Detect → Report this type** report helps a lot.

## Setup

<p>
  <img src="docs/screenshots/01-onboarding.png" width="230" alt="Set up screen with three steps: connect Spotify, allow notification access, and the Pixel 6 or newer note">
  <img src="docs/screenshots/09-reconnect-banner.png" width="230" alt="Home with a Reconnect to Spotify banner above the song list">
</p>

On first launch a three-step checklist opens:

1. **Connect Spotify.** Tap Connect and approve in the Spotify app (or on Spotify's website). The app uses Spotify's Authorization Code flow with PKCE.
2. **Allow notification access.** The button opens Android's notification-access page for this app. On Android 13 and newer, if the app was installed outside an app store and the switch is greyed out, open App info, tap ⋮ → **Allow restricted settings**, then try again (Settings shows this hint).
3. **Synchronize.** The app finds or creates the playlist and reads which tracks are already in it, so they are not added twice. Change the playlist name in Settings → Playlist.

People updating from an older version see **Reconnect to Spotify** once. History, playlist and settings are kept.

## Features

<p>
  <img src="docs/screenshots/04-report-wrong-song.png" width="230" alt="Report wrong song sheet showing exactly what will be sent">
  <img src="docs/screenshots/05-fix-this-song.png" width="230" alt="Fix this song: search Spotify for the right track">
  <img src="docs/screenshots/07-detection-rules.png" width="230" alt="Now Playing detection rules: accepted app packages and notification channels">
  <img src="docs/screenshots/08-detect-now-playing.png" width="230" alt="Detect Now Playing: listening for notifications, with masked titles">
</p>

- **Report a wrong song.** Choose a reason and see the full report text before anything leaves the phone. It is only sent if you tap Copy or Send by email (your own email app).
- **Fix this song.** Search Spotify and pick the right track. It is added to the playlist. The wrong one is removed only when the app can prove it added that single copy. Otherwise the app asks first, and Cancel is the default. The correction is remembered for that Now Playing title.
- **Editable detection rules and Detect Now Playing.** You can see and change which apps and notification channels count as Now Playing. Detect lists live notifications with masked titles, so you can pick the right one.
- **No duplicates.** A track is matched by its Spotify ID, so the same song under another Now Playing title is not added twice. Playlist sync never deletes your history.
- **Adaptive UI.** Phones, landscape, tablets and foldables: list and details side by side on wide screens, including hinge-aware layouts.
- **English and Spanish.**

<img src="docs/screenshots/10-foldable-two-pane.png" width="700" alt="Unfolded foldable: the song list on the left and the selected song's details on the right">

## Languages: the "Song by Artist" separator

Now Playing writes the title in the phone's language. The app splits song and artist with the word Now Playing uses:

| Phone language | Separator |
|---|---|
| English (en) | ` by ` |
| Spanish (es) | ` de ` |
| German (de) | ` von ` |
| French (fr) | ` par ` |
| Italian (it) | ` di ` |
| Dutch (nl) | ` van ` |
| Portuguese (pt) | ` de ` |

Other languages, including Polish, Russian and Japanese, have no separator. There, every punctuation character in the title is replaced by a space, so `Song – Artist`, `Song, Artist` and `Song (Artist)` are all searched as `Song Artist`. If a title in a supported language has no separator, the whole title is searched. Matching itself uses **SongMatcher v2**: normalized text (accents, Cyrillic, "feat.", "Remastered" and similar suffixes), separate song and artist scores, and a 0.80 threshold. It was checked against 40 development and 18 held-out real cases; see [MIGRATION_NOTES.md](MIGRATION_NOTES.md).

## Privacy

- No servers, analytics, trackers or ads. The app talks only to Spotify, to search for the song and to read and update your playlist.
- It reads only the Now Playing notification. History is stored on the phone ("Reset detection history" deletes it; uninstalling deletes everything).
- A **wrong-song report** contains the Now Playing title of that one song, the chosen track, the scores and searches, the app and Android version, the device model, the locale and the detection rules. It never contains tokens, your account, your playlist, other songs or device identifiers. You see it in full first, and you send it yourself.

## Tech stack and architecture

Kotlin, Coroutines/Flow, Jetpack Compose + Material 3, Navigation 3, DataStore, Room (KSP), Paging 3, Retrofit 3 + OkHttp 5 + kotlinx.serialization, Spotify android-auth (Authorization Code + PKCE), androidx.window for foldables, commons-text (Jaro-Winkler). Manual dependency injection through `AppContainer`.

```
GetNowPlayingNotifications (NotificationListenerService)
  -> NowPlayingProcessor -> NotificationFilter / NowPlayingExtractor -> TitleParser
  -> SpotifyRepository: TrackSearchFlow -> SongMatcher v2 -> RecognitionFlow (dedup) -> Spotify playlist
  -> Room history  <-  Compose UI (MainActivity, Navigation 3)
```

| Package | Contents |
|---|---|
| (root) | `GetNowPlayingNotifications` (listener), `NowPlayingProcessor`, `MainActivity`, `AppContainer`, `SpotifyActions`, `NotificationDetector` |
| `core` | Pure logic with no Android dependencies: `TitleParser`, `TrackSearchFlow`, `SongMatcher` (v2), `TrackMatcher` (v1 baseline), `RecognitionFlow`, `NotificationFilter`, `NowPlayingExtractor`, `NotificationTypes`, `PlaylistFinder`, `Pkce`, `WrongSongReport`, `DetectionReport`, `Diagnostics` |
| `data.db` | Room database (schema v4), `SongRepository`, `HistoryMerge` (non-destructive sync) |
| `data.settings` | DataStore settings (migrated from the old `accounts` SharedPreferences) |
| `data.spotify` | Retrofit APIs, auth/refresh (`SpotifyAuth`), interceptors (401 refresh, 429 back-off), `SpotifyRepository`, `TrackCorrector` |
| `data.report` | Builds reports from an explicit allowlist |
| `ui.*` | Compose screens: home, onboarding, settings, detection/Detect, fix, report, theme, navigation |

## Build and test

Requirements: JDK 17 or newer (Android Studio's bundled JBR works) and the Android SDK with platform 37.1.

```bash
./gradlew test lint assembleDebug
```

- **No secrets are needed to build.** Spotify login uses PKCE, and only the public client ID is in the code.
- **Forking:** create your own app in the [Spotify developer dashboard](https://developer.spotify.com/dashboard). Add the redirect URI `spotify-sdk://auth` and your package name and signing-certificate SHA-1, then set your client ID in `SpotifyConfig.CLIENT_ID` (`app/src/main/java/.../data/spotify/SpotifyConfig.kt`).
- **Release builds:** `./gradlew bundleRelease` produces an R8-minified bundle. It is signed only if a git-ignored `keystore.properties` exists (template: `keystore.properties.example`). Without it the output is unsigned.
- **Instrumented tests** (`app/src/androidTest`) run on an emulator or device: `MainScreensTest` (every screen, screenshots), `ReportSheetTest`, `SettingsIntentsTest`, `SettingsStatesTest`. Install the debug and androidTest APKs, then run `adb shell am instrument -w -e class com.jaime.addtracksspotifynowplaying.MainScreensTest com.jaime.addtracksspotifynowplaying.test/androidx.test.runner.AndroidJUnitRunner`. Avoid `connectedAndroidTest` on a personal phone: it uninstalls the app afterwards. `ReadmeScreenshotsTest` regenerates the README images with fake data; run it on an emulator only.
- **Debug-only hooks** (`app/src/debug`, never in release builds): `DebugNowPlayingReceiver` feeds a title into the same pipeline as the listener. It is protected by `android.permission.DUMP`, so only `adb shell` can call it. Example:
  `adb shell "am broadcast -a com.jaime.addtracksspotifynowplaying.debug.INJECT -n com.jaime.addtracksspotifynowplaying/.debug.DebugNowPlayingReceiver --es title 'Song by Artist' --es mode preview"`
  (`preview` = search only; `process`/`notify` also record and add). Results appear in logcat tag `NowPlayingDebug`.

Design decisions, test results and the history of the 5.x modernization are in [MIGRATION_NOTES.md](MIGRATION_NOTES.md).

## Contributing and reporting problems

- Wrong song: use **Report wrong song** in the app (song details or the ⋮ menu of a song). There is also a [public report spreadsheet](https://docs.google.com/spreadsheets/d/1Xy89xNbtkOzrlh80kp72ZpUgAOQhqpc5c2sQ-iavAkg/edit?usp=sharing).
- Bugs and ideas: [GitHub issues](https://github.com/jaimeDevelopers/NowPlayingToSpotify/issues), or email jaimedevelopers@gmail.com.
- Pull requests are welcome. Please keep `./gradlew test lint` green and explain behavior changes.
- Support the project: [PayPal](https://www.paypal.com/paypalme/jaimedevelopers).

## License

[MIT](LICENSE). The license covers this repository's own code only; third-party libraries keep their own licenses. "Spotify" is a trademark of Spotify AB. This app is not affiliated with or endorsed by Spotify or Google.

## Credits

- [Spotify Web API](https://developer.spotify.com/documentation/web-api) and [Spotify android-auth](https://github.com/spotify/android-auth)
- [Apache Commons Text](https://commons.apache.org/proper/commons-text/) (Jaro-Winkler similarity)
- AndroidX: Jetpack Compose, Material 3, Navigation 3, Room, DataStore, Paging, Lifecycle, Activity, WindowManager
- [Retrofit](https://github.com/square/retrofit) and [OkHttp](https://github.com/square/okhttp) by Square
- [Kotlin](https://kotlinlang.org/), kotlinx.coroutines, kotlinx.serialization
- Tests: JUnit 4, Robolectric, MockWebServer, AndroidX Test / Espresso

# NowPlayingToSpotify
Add to a playlist using the Google Pixel's 'Now Playing' ambient feature. When your Pixel device detects a song is playing, that song (if found on the Now Playing database) will be added to a Spotify Playlist.




# Building
Requirements: Android Studio (JDK 17+), Android SDK platform 37.1. The app runs on Android 8.0+ (minSdk 26); songs are only detected on Pixel phones with Now Playing.

No secrets are needed to build. Spotify login uses the Authorization Code flow with PKCE (no client
secret in the app); only the public client ID is in the code.

```
./gradlew clean lint test assembleDebug assembleRelease
```

Signed release bundle for Google Play: copy `keystore.properties.example` to `keystore.properties`
(git-ignored), fill in the upload keystore values, then run `./gradlew clean bundleRelease`.


# Privacy policy: 
Your personal data shared with us will not be given to any third party, under any circumstances. Your data will also never be used by us for any purpose without specific permission.

[Spotify sdk](https://github.com/spotify/android-sdk) will connect you to its service. The login will be using the chrome web-browser and NowPlayingToSpotify application does not any email address or password, everything is executed by Spotify API



# Thanks to:
[https://proandroiddev.com/implementing-dark-theme-in-your-android-application-ec2b4fefb6e3](https://proandroiddev.com/implementing-dark-theme-in-your-android-application-ec2b4fefb6e3)
[https://medium.com/over-engineering/setting-up-a-material-components-theme-for-android-fbf7774da739](https://medium.com/over-engineering/setting-up-a-material-components-theme-for-android-fbf7774da739)
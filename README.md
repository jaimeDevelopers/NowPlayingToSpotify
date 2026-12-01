# NowPlayingToSpotify
Add to a playlist using the Google Pixel's 'Now Playing' ambient feature. When your Pixel device detects a song is playing, that song (if found on the Now Playing database) will be added to a Spotify Playlist.




# Building
Requirements: Android Studio (JDK 17+), Android SDK platform 37.1. The app runs on Android 8.0+ (minSdk 26); songs are only detected on Pixel phones with Now Playing.

The Spotify client secret is not in the repository. Add it to `local.properties` (git-ignored):

```
spotify.clientSecret=<your client secret>
```

or set the `SPOTIFY_CLIENT_SECRET` environment variable. Without it the app builds, but Spotify login fails.

```
./gradlew clean lint test assembleDebug assembleRelease
```


# Privacy policy: 
Your personal data shared with us will not be given to any third party, under any circumstances. Your data will also never be used by us for any purpose without specific permission.

[Spotify sdk](https://github.com/spotify/android-sdk) will connect you to its service. The login will be using the chrome web-browser and NowPlayingToSpotify application does not any email address or password, everything is executed by Spotify API



# Thanks to:
[https://proandroiddev.com/implementing-dark-theme-in-your-android-application-ec2b4fefb6e3](https://proandroiddev.com/implementing-dark-theme-in-your-android-application-ec2b4fefb6e3)
[https://medium.com/over-engineering/setting-up-a-material-components-theme-for-android-fbf7774da739](https://medium.com/over-engineering/setting-up-a-material-components-theme-for-android-fbf7774da739)
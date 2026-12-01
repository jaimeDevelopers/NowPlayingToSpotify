package com.jaime.addtracksspotifynowplaying.core

/**
 * Decides whether a posted notification is a Pixel "Now Playing" song.
 *
 * Packages (see MIGRATION_NOTES.md "Now Playing package per Android version"):
 * - `com.google.android.as` (Android System Intelligence): verified on a Pixel 3 with Android 12 —
 *   it owns the channel `com.google.intelligence.sense.ambientmusic.MusicNotificationChannel`.
 * - `com.google.intelligence.sense` (Pixel Ambient Services): the original code used it below API 30;
 *   not verified on hardware.
 * Both are accepted on every API level because the exact cut-over is undocumented.
 *
 * Android System Intelligence also posts unrelated notifications (Live Caption, model downloads), so
 * only the ambient-music channel is accepted. Before this filter those titles were treated as songs.
 */
object NotificationFilter {

    const val NOW_PLAYING_PACKAGE_30 = "com.google.android.as"
    const val NOW_PLAYING_PACKAGE_UNDER_30 = "com.google.intelligence.sense"

    @JvmField
    val NOW_PLAYING_PACKAGES: Set<String> = setOf(NOW_PLAYING_PACKAGE_30, NOW_PLAYING_PACKAGE_UNDER_30)

    /** Channel id observed on device: `com.google.intelligence.sense.ambientmusic.MusicNotificationChannel`. */
    const val MUSIC_CHANNEL_MARKER = "ambientmusic"
    const val MUSIC_CHANNEL_ID = "com.google.intelligence.sense.ambientmusic.MusicNotificationChannel"

    @JvmStatic
    fun isNowPlayingPackage(postingPackage: String?): Boolean =
        NOW_PLAYING_PACKAGES.any { it.equals(postingPackage, ignoreCase = true) }

    /**
     * @param channelId the notification channel; null only for notifications without a channel
     * (impossible from API 26), in which case the package alone decides.
     */
    @JvmStatic
    fun isNowPlayingSong(postingPackage: String?, channelId: String?): Boolean =
        isNowPlayingPackage(postingPackage) &&
            (channelId == null || channelId.contains(MUSIC_CHANNEL_MARKER, ignoreCase = true))

    /** Debounce: same title as the last processed one (case-insensitive) is ignored; null too. */
    @JvmStatic
    fun isNewSong(title: String?, lastSong: String?): Boolean =
        title != null && !title.equals(lastSong, ignoreCase = true)
}

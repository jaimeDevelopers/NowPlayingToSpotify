package com.jaime.addtracksspotifynowplaying.core

/**
 * Decides whether a posted notification is a Pixel "Now Playing" song.
 *
 * Packages (see MIGRATION_NOTES.md "Now Playing package per Android version"):
 * - `com.google.android.as` (Android System Intelligence): verified on a Pixel 3 with Android 12 —
 *   it owns the channel `com.google.intelligence.sense.ambientmusic.MusicNotificationChannel`.
 * - `com.google.intelligence.sense` (Pixel Ambient Services): the original code used it below API 30;
 *   not verified on hardware.
 * - `com.google.android.apps.pixel.nowplaying` (standalone "Now Playing" app, Pixel 6+, since the
 *   March 2026 Pixel Drop; Play listing exists). Which package posts the notifications restored in
 *   Sept 2026 (this app or Android System Intelligence), on which channel and in which format, is NOT
 *   verified: unknown channels go to the review notice instead of being dropped.
 * All are accepted on every API level because the exact cut-over is undocumented.
 *
 * Android System Intelligence also posts unrelated notifications (Live Caption, model downloads), so
 * only the ambient-music channel is accepted by default. Users can change both lists (DetectionConfig).
 */
object NotificationFilter {

    const val NOW_PLAYING_PACKAGE_30 = "com.google.android.as"
    const val NOW_PLAYING_PACKAGE_UNDER_30 = "com.google.intelligence.sense"
    const val NOW_PLAYING_APP_PACKAGE = "com.google.android.apps.pixel.nowplaying"

    @JvmField
    val NOW_PLAYING_PACKAGES: Set<String> = setOf(NOW_PLAYING_PACKAGE_30, NOW_PLAYING_PACKAGE_UNDER_30, NOW_PLAYING_APP_PACKAGE)

    /** Channel id observed on device: `com.google.intelligence.sense.ambientmusic.MusicNotificationChannel`. */
    const val MUSIC_CHANNEL_MARKER = "ambientmusic"
    const val MUSIC_CHANNEL_ID = "com.google.intelligence.sense.ambientmusic.MusicNotificationChannel"

    @JvmStatic
    fun isNowPlayingPackage(postingPackage: String?): Boolean =
        NOW_PLAYING_PACKAGES.any { it.equals(postingPackage, ignoreCase = true) }

    /** Default rules; the app uses the user-editable [DetectionConfig] stored in settings. */
    @JvmStatic
    fun isNowPlayingSong(postingPackage: String?, channelId: String?): Boolean =
        DetectionConfig.DEFAULT.matches(postingPackage, channelId)

    @JvmStatic
    fun isNowPlayingSong(postingPackage: String?, channelId: String?, config: DetectionConfig): Boolean =
        config.matches(postingPackage, channelId)

    /** Debounce: same title as the last processed one (case-insensitive) is ignored; null too. */
    @JvmStatic
    fun isNewSong(title: String?, lastSong: String?): Boolean =
        title != null && !title.equals(lastSong, ignoreCase = true)
}

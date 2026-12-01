package com.jaime.addtracksspotifynowplaying.core

/** Notification gating (originally GetNowPlayingNotifications). */
object NotificationFilter {

    const val NOW_PLAYING_PACKAGE_30 = "com.google.android.as"
    const val NOW_PLAYING_PACKAGE_UNDER_30 = "com.google.intelligence.sense"

    @JvmStatic
    fun nowPlayingPackage(sdkInt: Int): String =
        if (sdkInt >= 30) NOW_PLAYING_PACKAGE_30 else NOW_PLAYING_PACKAGE_UNDER_30

    @JvmStatic
    fun isNowPlaying(postingPackage: String?, sdkInt: Int): Boolean =
        postingPackage.equals(nowPlayingPackage(sdkInt), ignoreCase = true)

    /** Debounce: same title as the last processed one (case-insensitive) is ignored; null too. */
    @JvmStatic
    fun isNewSong(title: String?, lastSong: String?): Boolean =
        title != null && !title.equals(lastSong, ignoreCase = true)
}

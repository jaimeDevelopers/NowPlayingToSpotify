package com.jaime.addtracksspotifynowplaying.core;

/** Notification gating extracted from {@code GetNowPlayingNotifications}. */
public final class NotificationFilter {

    public static final String NOW_PLAYING_PACKAGE_30 = "com.google.android.as";
    public static final String NOW_PLAYING_PACKAGE_UNDER_30 = "com.google.intelligence.sense";

    private NotificationFilter() {
    }

    public static String nowPlayingPackage(int sdkInt) {
        return sdkInt >= 30 ? NOW_PLAYING_PACKAGE_30 : NOW_PLAYING_PACKAGE_UNDER_30;
    }

    public static boolean isNowPlaying(String postingPackage, int sdkInt) {
        return postingPackage != null && postingPackage.equalsIgnoreCase(nowPlayingPackage(sdkInt));
    }

    /**
     * Debounce: the same title as the last processed one (case-insensitive) is ignored.
     * A null title is ignored (the original threw an NPE that was caught and logged).
     */
    public static boolean isNewSong(String title, String lastSong) {
        return title != null && !title.equalsIgnoreCase(lastSong);
    }
}

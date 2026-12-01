package com.jaime.addtracksspotifynowplaying.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Intentional change vs. the original (documented in MIGRATION_NOTES.md): both Now Playing packages
 * are accepted on every API level, and only the ambient-music channel counts as a song.
 */
public class NotificationFilterTest {

    private static final String MUSIC = NotificationFilter.MUSIC_CHANNEL_ID;

    @Test
    public void bothNowPlayingPackagesAreAcceptedCaseInsensitively() {
        assertTrue(NotificationFilter.isNowPlayingSong("com.google.android.as", MUSIC));
        assertTrue(NotificationFilter.isNowPlayingSong("com.google.intelligence.sense", MUSIC));
        assertTrue(NotificationFilter.isNowPlayingSong("COM.GOOGLE.ANDROID.AS", MUSIC));
    }

    @Test
    public void otherPackagesAreRejected() {
        assertFalse(NotificationFilter.isNowPlayingSong("com.spotify.music", MUSIC));
        assertFalse(NotificationFilter.isNowPlayingSong(null, MUSIC));
    }

    @Test
    public void nonMusicChannelsOfAndroidSystemIntelligenceAreRejected() {
        // Channels observed on a Pixel 3 / Android 12 next to the music channel.
        assertFalse(NotificationFilter.isNowPlayingSong("com.google.android.as", "Captions"));
        assertFalse(NotificationFilter.isNowPlayingSong("com.google.android.as", "aiai_superpacks_channel_id"));
    }

    @Test
    public void notificationWithoutChannelFallsBackToThePackage() {
        assertTrue(NotificationFilter.isNowPlayingSong("com.google.android.as", null));
    }

    @Test
    public void repeatedTitleIsDebounced() {
        assertTrue(NotificationFilter.isNewSong("Song by Artist", null));
        assertFalse(NotificationFilter.isNewSong("Song by Artist", "Song by Artist"));
        assertFalse(NotificationFilter.isNewSong("song BY artist", "Song by Artist"));
        assertTrue(NotificationFilter.isNewSong("Other by Artist", "Song by Artist"));
        assertFalse(NotificationFilter.isNewSong(null, "Song by Artist"));
    }

    @Test
    public void onlyTheLastTitleIsRemembered() {
        // A -> B -> A: the second A passes the debounce (the DB check then skips it).
        List<String> processed = new ArrayList<>();
        String last = null;
        for (String t : Arrays.asList("A", "A", "B", "A")) {
            if (NotificationFilter.isNewSong(t, last)) {
                last = t;
                processed.add(t);
            }
        }
        assertEquals(Arrays.asList("A", "B", "A"), processed);
    }
}

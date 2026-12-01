package com.jaime.addtracksspotifynowplaying.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public class NotificationFilterTest {

    @Test
    public void packageDependsOnSdk() {
        assertEquals("com.google.android.as", NotificationFilter.nowPlayingPackage(30));
        assertEquals("com.google.android.as", NotificationFilter.nowPlayingPackage(37));
        assertEquals("com.google.intelligence.sense", NotificationFilter.nowPlayingPackage(29));
    }

    @Test
    public void onlyNowPlayingNotificationsPass() {
        assertTrue(NotificationFilter.isNowPlaying("com.google.android.as", 36));
        assertTrue(NotificationFilter.isNowPlaying("COM.GOOGLE.ANDROID.AS", 36));
        assertFalse(NotificationFilter.isNowPlaying("com.spotify.music", 36));
        assertFalse(NotificationFilter.isNowPlaying(null, 36));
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

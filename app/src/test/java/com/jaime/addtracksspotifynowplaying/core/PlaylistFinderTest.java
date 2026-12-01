package com.jaime.addtracksspotifynowplaying.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

public class PlaylistFinderTest {

    private static final class FakeSource implements PlaylistFinder.Source<String> {
        final List<String> all = new ArrayList<>();
        final List<Integer> offsets = new ArrayList<>();

        FakeSource(int n) {
            for (int i = 0; i < n; i++) all.add("Playlist " + i);
        }

        @Override
        public PlaylistFinder.Page<String> fetch(int offset, int limit) {
            offsets.add(offset);
            return new PlaylistFinder.Page<>(all.subList(offset, Math.min(all.size(), offset + limit)), all.size());
        }

        @Override
        public String name(String p) {
            return p;
        }
    }

    @Test
    public void findsOnLaterPage() {
        FakeSource s = new FakeSource(45);
        assertEquals("Playlist 41", PlaylistFinder.find("Playlist 41", s));
        assertEquals(3, s.offsets.size());
    }

    @Test
    public void notFoundWalksAllPages() {
        FakeSource s = new FakeSource(45);
        assertNull(PlaylistFinder.find("2026 Now Playing", s));
        assertEquals(3, s.offsets.size());
    }

    @Test
    public void nameMatchIsExactAndCaseSensitive() {
        FakeSource s = new FakeSource(3);
        assertNull(PlaylistFinder.find("playlist 1", s));
    }

    @Test
    public void emptyAccount() {
        assertNull(PlaylistFinder.find("x", new FakeSource(0)));
    }
}

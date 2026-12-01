package com.jaime.addtracksspotifynowplaying.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Dedup + playlist-add flow with in-memory fakes. */
public class RecognitionFlowTest {

    private static final String DATE = "2026-12-01 10:00:00";

    static final class FakeStore implements RecognitionFlow.Store {
        // {nowPlaying, streaming, date, info, trackId, addedByApp}
        final List<String[]> rows = new ArrayList<>();
        final List<String> log = new ArrayList<>();

        void seed(String nowPlaying, String streaming) {
            seed(nowPlaying, streaming, null);
        }

        void seed(String nowPlaying, String streaming, String trackId) {
            rows.add(new String[]{nowPlaying, streaming, "", "", trackId, null});
        }

        String[] last() {
            return rows.get(rows.size() - 1);
        }

        private static RecognitionFlow.Row row(String[] r) {
            return new RecognitionFlow.Row(r[0], r[1], r[4]);
        }

        @Override
        public RecognitionFlow.Row findByNowPlaying(String nowPlaying) {
            for (String[] r : rows) {
                if (r[0].equalsIgnoreCase(nowPlaying)) return row(r);
            }
            return null;
        }

        @Override
        public RecognitionFlow.Row findByStreaming(String streaming) {
            for (String[] r : rows) {
                if (r[1].equalsIgnoreCase(streaming)) return row(r);
            }
            return null;
        }

        @Override
        public RecognitionFlow.Row findByTrackId(String trackId) {
            for (String[] r : rows) {
                if (trackId.equals(r[4])) return row(r);
            }
            return null;
        }

        @Override
        public void insert(String nowPlaying, String streaming, String date, String info, String trackId, boolean addedByApp) {
            rows.add(new String[]{nowPlaying, streaming, date, info, trackId, String.valueOf(addedByApp)});
            log.add("insert:" + nowPlaying + "|" + streaming);
        }

        @Override
        public void update(String nowPlaying, String streaming, String info) {
            for (String[] r : rows) {
                if (r[1].equals(streaming)) {
                    r[0] = nowPlaying;
                    r[3] = info;
                }
            }
            log.add("update:" + nowPlaying + "|" + streaming);
        }
    }

    static final class FakeSpotify implements RecognitionFlow.Spotify<String[]> {
        final String[] result; // {name, artist...} or null
        final List<String> added = new ArrayList<>();
        int searches = 0;
        String id; // null = "id-" + name

        FakeSpotify withId(String id) {
            this.id = id;
            return this;
        }

        @Override
        public String trackId(String[] t) {
            return id != null ? id : "id-" + t[0];
        }

        FakeSpotify(String... result) {
            this.result = result.length == 0 ? null : result;
        }

        @Override
        public String[] find(String title) {
            searches++;
            return result;
        }

        @Override
        public String name(String[] t) {
            return t[0];
        }

        @Override
        public List<String> artists(String[] t) {
            return Arrays.asList(t).subList(1, t.length);
        }

        @Override
        public boolean addToPlaylist(String[] t) {
            added.add(t[0]);
            return true;
        }

        @Override
        public String info() {
            return "info";
        }
    }

    @Test
    public void displayNameFormat() {
        assertEquals("Under Pressure by: Queen David Bowie",
                RecognitionFlow.displayName("Under Pressure", Arrays.asList("Queen", "David Bowie")));
    }

    @Test
    public void newSongIsAddedOnceAndRecorded() {
        FakeStore store = new FakeStore();
        FakeSpotify spotify = new FakeSpotify("Song", "Artist");
        assertEquals(RecognitionFlow.Outcome.ADDED, RecognitionFlow.process("Song by Artist", DATE, store, spotify));
        assertEquals(Arrays.asList("Song"), spotify.added);
        assertEquals(Arrays.asList("insert:Song by Artist|Song by: Artist"), store.log);
    }

    @Test
    public void sameNowPlayingTitleIsNeverProcessedTwice() {
        FakeStore store = new FakeStore();
        FakeSpotify spotify = new FakeSpotify("Song", "Artist");
        RecognitionFlow.process("Song by Artist", DATE, store, spotify);
        assertEquals(RecognitionFlow.Outcome.ALREADY_PROCESSED,
                RecognitionFlow.process("Song by Artist", DATE, store, spotify));
        assertEquals(1, spotify.added.size());
        assertEquals(1, spotify.searches); // no second search either
    }

    @Test
    public void trackAlreadyInPlaylistFromSyncIsNotAddedAgain() {
        FakeStore store = new FakeStore();
        store.seed(RecognitionFlow.NOT_DETECTED, "Song by: Artist");
        FakeSpotify spotify = new FakeSpotify("Song", "Artist");
        assertEquals(RecognitionFlow.Outcome.ALREADY_IN_PLAYLIST,
                RecognitionFlow.process("Song by Artist", DATE, store, spotify));
        assertTrue(spotify.added.isEmpty());
        assertEquals(Arrays.asList("update:Song by Artist|Song by: Artist"), store.log);
    }

    // ---- dedup by Spotify track ID (was a quirk: the same track was added again) ----------------

    @Test
    public void sameTrackUnderADifferentNowPlayingTitleIsLinkedNotAddedAgain() {
        FakeStore store = new FakeStore();
        store.seed("Song (Radio Edit) by Artist", "Song by: Artist", "id-Song");
        FakeSpotify spotify = new FakeSpotify("Song", "Artist");
        assertEquals(RecognitionFlow.Outcome.ALREADY_ADDED, RecognitionFlow.process("Song by Artist", DATE, store, spotify));
        assertTrue(spotify.added.isEmpty());
        // The new title is linked to the same track, so it is not searched again next time.
        assertEquals(Arrays.asList("insert:Song by Artist|Song by: Artist"), store.log);
        assertEquals("id-Song", store.last()[4]);
        assertEquals("false", store.last()[5]);
        assertEquals(RecognitionFlow.Outcome.ALREADY_PROCESSED, RecognitionFlow.process("Song by Artist", DATE, store, spotify));
    }

    @Test
    public void sameTrackIdIsADuplicateEvenWithADifferentStoredName() {
        FakeStore store = new FakeStore();
        store.seed("Song by Artist", "Song - Radio Edit by: Artist", "spotify-id-1");
        FakeSpotify spotify = new FakeSpotify("Song", "Artist").withId("spotify-id-1");
        assertEquals(RecognitionFlow.Outcome.ALREADY_ADDED, RecognitionFlow.process("Song (Radio Edit) by Artist", DATE, store, spotify));
        assertTrue(spotify.added.isEmpty());
    }

    @Test
    public void legacyRowWithoutTrackIdIsMatchedByDisplayName() {
        FakeStore store = new FakeStore();
        store.seed("Song (Radio Edit) by Artist", "Song by: Artist"); // stored before track IDs existed
        FakeSpotify spotify = new FakeSpotify("Song", "Artist");
        assertEquals(RecognitionFlow.Outcome.ALREADY_ADDED, RecognitionFlow.process("Song by Artist", DATE, store, spotify));
        assertTrue(spotify.added.isEmpty());
    }

    @Test
    public void sameDisplayNameButADifferentTrackIdIsAdded() {
        FakeStore store = new FakeStore();
        store.seed("Song by Artist", "Song by: Artist", "id-album-version");
        FakeSpotify spotify = new FakeSpotify("Song", "Artist").withId("id-single-version");
        assertEquals(RecognitionFlow.Outcome.ADDED, RecognitionFlow.process("Song (Single) by Artist", DATE, store, spotify));
        assertEquals(1, spotify.added.size());
    }

    @Test
    public void addedRowsRecordTheTrackIdAndThatThisAppAddedIt() {
        FakeStore store = new FakeStore();
        RecognitionFlow.process("Song by Artist", DATE, store, new FakeSpotify("Song", "Artist"));
        assertEquals("id-Song", store.last()[4]);
        assertEquals("true", store.last()[5]);
    }

    @Test
    public void notFoundRowsAreNotMarkedAsAdded() {
        FakeStore store = new FakeStore();
        RecognitionFlow.process("Unknown by Nobody", DATE, store, new FakeSpotify());
        assertEquals(null, store.last()[4]);
        assertEquals("false", store.last()[5]);
    }

    @Test
    public void notFoundIsRecordedAndNothingAdded() {
        FakeStore store = new FakeStore();
        FakeSpotify spotify = new FakeSpotify();
        assertEquals(RecognitionFlow.Outcome.NOT_FOUND, RecognitionFlow.process("Unknown by Nobody", DATE, store, spotify));
        assertTrue(spotify.added.isEmpty());
        assertEquals(Arrays.asList("insert:Unknown by Nobody|" + RecognitionFlow.SEARCH_FAILED), store.log);
    }

    @Test
    public void failedSongIsNotRetriedLater() {
        FakeStore store = new FakeStore();
        RecognitionFlow.process("Unknown by Nobody", DATE, store, new FakeSpotify());
        FakeSpotify later = new FakeSpotify("Unknown", "Nobody");
        assertEquals(RecognitionFlow.Outcome.ALREADY_PROCESSED,
                RecognitionFlow.process("Unknown by Nobody", DATE, store, later));
        assertEquals(0, later.searches);
    }
}

package com.jaime.addtracksspotifynowplaying.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public class TrackSearchFlowTest {

    /** Records every (notification, query) pair; returns a hit only for {@code hitQuery}. */
    private static final class Recorder implements TrackSearchFlow.Searcher<String> {
        final List<String> calls = new ArrayList<>();
        final String hitQuery;

        Recorder(String hitQuery) {
            this.hitQuery = hitQuery;
        }

        @Override
        public String search(String notification, String query) {
            calls.add(notification + "|" + query);
            return query.equals(hitQuery) ? "TRACK" : null;
        }
    }

    @Test
    public void supportedLanguageHitOnFirstQuery() {
        Recorder r = new Recorder("Song Artist");
        assertEquals("TRACK", TrackSearchFlow.search(" by ", "Song by Artist", r));
        assertEquals(Arrays.asList("Song Artist|Song Artist"), r.calls);
    }

    @Test
    public void supportedLanguageFallsBackToNormalizedThenPrefixes() {
        Recorder r = new Recorder(null);
        assertNull(TrackSearchFlow.search(" by ", "Song by Artist", r));
        assertEquals(Arrays.asList(
                "Song Artist|Song Artist",
                "Song Artist|Song Artist",
                "Song Artist|Song",
                "Song Artist|Song Artist"), r.calls);
    }

    @Test
    public void supportedLanguageWithoutSeparatorSearchesTheFullTitle() {
        // Was a quirk (an EMPTY query, so it always failed). Now the full title goes through the
        // usual normalization (punctuation stripping) and the prefix fallbacks.
        Recorder r = new Recorder(null);
        assertNull(TrackSearchFlow.search(" by ", "Only a title", r));
        assertEquals(Arrays.asList(
                "Only a title|Only a title",
                "Only a title|Only",
                "Only a title|Only a",
                "Only a title|Only a title"), r.calls);
    }

    @Test
    public void supportedLanguageWithoutSeparatorCanFindTheSong() {
        Recorder r = new Recorder("Sweet Dreams Eurythmics");
        assertEquals("TRACK", TrackSearchFlow.search(" by ", "Sweet Dreams - Eurythmics", r));
        assertEquals(Arrays.asList("Sweet Dreams Eurythmics|Sweet Dreams Eurythmics"), r.calls);
    }

    @Test
    public void wrongCaseSeparatorIsTreatedLikeNoSeparator() {
        Recorder r = new Recorder("Song BY Artist");
        assertEquals("TRACK", TrackSearchFlow.search(" by ", "Song BY Artist", r));
    }

    @Test
    public void unsupportedLanguageUsesPunctuationStripping() {
        Recorder r = new Recorder("Группа");
        assertEquals("TRACK", TrackSearchFlow.search(null, "Группа крови, Кино", r));
        assertEquals(Arrays.asList(
                "Группа крови Кино|Группа крови Кино",
                "Группа крови Кино|Группа"), r.calls);
    }

    @Test
    public void prefixSearchStopsAtFirstHit() {
        Recorder r = new Recorder("Song Of");
        assertEquals("TRACK", TrackSearchFlow.search(null, "Song Of Artist", r));
        assertEquals(3, r.calls.size());
    }
}

package com.jaime.addtracksspotifynowplaying.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.Arrays;
import java.util.Locale;

public class TrackMatcherTest {

    private Locale saved;
    private final TrackMatcher matcher = new TrackMatcher();

    @Before
    public void setUp() {
        saved = Locale.getDefault();
        Locale.setDefault(Locale.US);
    }

    @After
    public void tearDown() {
        Locale.setDefault(saved);
    }

    private static TrackMatcher.Candidate<String> c(String id, String name, int pop, String... artists) {
        return new TrackMatcher.Candidate<>(id, name, Arrays.asList(artists), pop);
    }

    @Test
    public void scoreIsASimilarityNotADistance() {
        // Guards the commons-text upgrade: 1.7 JaroWinklerDistance returned a similarity.
        assertEquals(1.0, matcher.score("abc", "abc"), 1e-9);
        assertEquals(0.0, matcher.score("abc", "xyz"), 1e-9);
        assertEquals(0.9239130434782609, matcher.score("Stand by Me Ben E. King", "Stand Me Ben E. King"), 1e-12);
    }

    @Test
    public void perfectMatchFoundFirstIsNotReplacedByApproximateOnes() {
        StringBuilder report = new StringBuilder();
        TrackMatcher.State<String> st = matcher.begin(50, "Song Artist", report);
        matcher.consider(st, c("exact", "Song", 5, "Artist"), "Song Artist", report);
        matcher.consider(st, c("approx", "Song Live", 90, "Artist"), "Song Artist", report);
        assertEquals("exact", matcher.applyTributeFilter(st, "Song Artist"));
    }

    @Test
    public void quirkLessPopularPerfectMatchDoesNotReplaceEarlierApproximateMatch() {
        // Pre-existing: a perfect match only wins if popularity >= current best's popularity.
        StringBuilder report = new StringBuilder();
        TrackMatcher.State<String> st = matcher.begin(50, "Song Artist", report);
        matcher.consider(st, c("approx", "Song Live", 90, "Artist"), "Song Artist", report);
        matcher.consider(st, c("exact", "Song", 5, "Artist"), "Song Artist", report);
        assertEquals("approx", matcher.applyTributeFilter(st, "Song Artist"));
    }

    @Test
    public void amongPerfectMatchesTheMorePopularWins() {
        StringBuilder report = new StringBuilder();
        TrackMatcher.State<String> st = matcher.begin(50, "Song Artist", report);
        matcher.consider(st, c("a", "Song", 30, "Artist"), "Song Artist", report);
        matcher.consider(st, c("b", "Song", 60, "Artist"), "Song Artist", report);
        matcher.consider(st, c("c", "Song", 40, "Artist"), "Song Artist", report);
        assertEquals("b", st.best());
    }

    @Test
    public void approximateMatchNeedsPopularityAtLeastTen() {
        StringBuilder report = new StringBuilder();
        TrackMatcher.State<String> st = matcher.begin(50, "Song Artist", report);
        matcher.consider(st, c("unpopular", "Song Live", 9, "Artist"), "Song Artist", report);
        assertNull(st.best());
        matcher.consider(st, c("popular", "Song Live", 10, "Artist"), "Song Artist", report);
        assertEquals("popular", st.best());
    }

    @Test
    public void belowThresholdNothingIsChosen() {
        StringBuilder report = new StringBuilder();
        TrackMatcher.State<String> st = matcher.begin(50, "Song Artist", report);
        matcher.consider(st, c("x", "Completely different", 100, "Nobody"), "Song Artist", report);
        assertNull(matcher.applyTributeFilter(st, "Song Artist"));
        assertEquals("My search 50: Song Artist.", report.toString());
    }

    @Test
    public void tributeTrackIsRejectedUnlessTheQueryAsksForIt() {
        StringBuilder report = new StringBuilder();
        TrackMatcher.State<String> st = matcher.begin(50, "Song Artist", report);
        matcher.consider(st, c("t", "Song Artist Tribute", 50, "Artist"), "Song Artist", report);
        assertEquals("t", st.best());
        assertNull(matcher.applyTributeFilter(st, "Song Artist"));
        assertEquals("t", matcher.applyTributeFilter(st, "song artist tribute"));
    }

    @Test
    public void quirkTributeFilterLooksAtLastCandidateArtists() {
        StringBuilder report = new StringBuilder();
        TrackMatcher.State<String> st = matcher.begin(50, "Song Artist", report);
        matcher.consider(st, c("good", "Song", 50, "Artist"), "Song Artist", report);
        matcher.consider(st, c("other", "Nope", 1, "Tribute Band"), "Song Artist", report);
        assertNull(matcher.applyTributeFilter(st, "Song Artist"));
    }

    @Test
    public void reportFormat() {
        StringBuilder report = new StringBuilder("previous");
        TrackMatcher.State<String> st = matcher.begin(50, "Song Artist", report);
        matcher.consider(st, c("exact", "Song", 42, "Artist"), "Song Artist", report);
        assertEquals("previous\nMy search 50: Song Artist.\n\n*The JaroWinklerDistance: 1.0000\n"
                + "Stream: Song Artist with a popularity 42\nGoogle: Song Artist", report.toString());
    }

    @Test
    public void quirkLosingPerfectMatchRepeatsPreviousReportLine() {
        StringBuilder report = new StringBuilder();
        TrackMatcher.State<String> st = matcher.begin(50, "Song Artist", report);
        matcher.consider(st, c("a", "Song", 15, "Artist"), "Song Artist", report);
        matcher.consider(st, c("b", "Song", 12, "Artist"), "Song Artist", report);
        String block = "*The JaroWinklerDistance: 1.0000\nStream: Song Artist with a popularity 15\nGoogle: Song Artist";
        assertEquals("My search 50: Song Artist.\n\n" + block + "\n\n" + block, report.toString());
    }
}

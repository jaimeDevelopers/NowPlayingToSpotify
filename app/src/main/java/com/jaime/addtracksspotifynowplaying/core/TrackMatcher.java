package com.jaime.addtracksspotifynowplaying.core;

import org.apache.commons.text.similarity.JaroWinklerDistance;

import java.text.DecimalFormat;
import java.util.List;

/**
 * Candidate selection extracted from {@code Spotify.searchSongSpotify}. Behavior preserved,
 * including quirks (see MIGRATION_NOTES.md):
 * - with commons-text 1.7, {@code JaroWinklerDistance.apply} returns a SIMILARITY (1.0 = equal);
 * - the "tribute" filter checks the artists of the LAST examined candidate, not the chosen one;
 * - a perfect match that does not win re-appends the previous report line.
 */
public final class TrackMatcher {

    public static final class Candidate<T> {
        public final T track;
        public final String name;
        public final List<String> artists;
        public final int popularity;

        public Candidate(T track, String name, List<String> artists, int popularity) {
            this.track = track;
            this.name = name;
            this.artists = artists;
            this.popularity = popularity;
        }
    }

    /** Mutable state shared by all result pages of one search query. */
    public static final class State<T> {
        double maxScore = 0.60;
        int maxPopularity = 10;
        boolean perfectMode = false;
        Candidate<T> best = null;
        String lastArtists = "";
        String lastReport = "";

        public T best() {
            return best == null ? null : best.track;
        }
    }

    private final JaroWinklerDistance similarity = new JaroWinklerDistance();

    public double score(String left, String right) {
        return similarity.apply(left, right);
    }

    /** Starts a search query: writes the "My search" header exactly like the original. */
    public <T> State<T> begin(int limit, String query, StringBuilder report) {
        State<T> st = new State<>();
        st.lastReport = "My search " + limit + ": " + query + ".";
        if (report.length() == 0) {
            report.append(st.lastReport);
        } else {
            report.append('\n').append(st.lastReport);
        }
        return st;
    }

    /** Considers one candidate; appends to {@code report} exactly like the original code. */
    public <T> void consider(State<T> st, Candidate<T> c, String notification, StringBuilder report) {
        DecimalFormat numberFormat = new DecimalFormat("#.0000");
        StringBuilder artists = new StringBuilder();
        for (String a : c.artists) {
            artists.append(" ").append(a);
        }
        st.lastArtists = artists.toString();
        String searched = c.name + " " + artists.toString().trim();
        double score = score(searched, notification);
        int popularity = c.popularity;

        if (score >= st.maxScore) {
            st.maxScore = score;
            if (score >= 0.98) {
                st.perfectMode = true;
                if (popularity >= st.maxPopularity || st.best == null) {
                    st.maxPopularity = popularity;
                    st.best = c;
                    st.lastReport = "*The JaroWinklerDistance: " + numberFormat.format(score) + "\nStream: " + searched
                            + " with a popularity " + popularity + "\nGoogle: " + notification;
                } else if (popularity > 20) {
                    st.lastReport = "The JaroWinklerDistance: " + numberFormat.format(score) + "\nStream: " + searched
                            + " with a popularity " + popularity + "\nGoogle: " + notification;
                }
                report.append("\n\n").append(st.lastReport);
            } else if (popularity >= st.maxPopularity && !st.perfectMode) {
                st.maxPopularity = popularity;
                st.best = c;
                st.lastReport = "*The JaroWinklerDistance: " + numberFormat.format(score) + "\nStream: " + searched
                        + " with a popularity " + popularity + "\nGoogle: " + notification;
                report.append("\n\n").append(st.lastReport);
            }
        }
    }

    /** Original "tribute" filter, applied once after all pages were examined. */
    public <T> T applyTributeFilter(State<T> st, String query) {
        if (st.best != null
                && (st.best.name.toLowerCase().contains("tribute") || st.lastArtists.toLowerCase().contains("tribute"))
                && !query.toLowerCase().contains("tribute")) {
            return null;
        }
        return st.best();
    }
}

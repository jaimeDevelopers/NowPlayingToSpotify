package com.jaime.addtracksspotifynowplaying.core;

import java.util.List;

/**
 * Duplicate detection + playlist-add decision extracted from {@code Spotify.recognizedSong}.
 * Behavior preserved exactly (see MIGRATION_NOTES.md for the known duplicate-add quirk).
 */
public final class RecognitionFlow {

    public static final String NOT_DETECTED = "Not detected";
    public static final String SEARCH_FAILED = "Fail to search this song";
    public static final String SYNCED_INFO = "No searched yet by your music app";

    public enum Outcome {
        /** The Now Playing title is already in the history: nothing is done. */
        ALREADY_PROCESSED,
        /** Track added to the playlist and recorded. */
        ADDED,
        /** Track was already in the playlist (synced row): row updated, nothing added. */
        ALREADY_IN_PLAYLIST,
        /** No Spotify match: failure recorded. */
        NOT_FOUND
    }

    /** A history row: {@code nowPlaying} title and {@code streaming} display name. */
    public static final class Row {
        public final String nowPlaying;
        public final String streaming;

        public Row(String nowPlaying, String streaming) {
            this.nowPlaying = nowPlaying;
            this.streaming = streaming;
        }
    }

    public interface Store {
        Row findByNowPlaying(String nowPlaying);

        Row findByStreaming(String streaming);

        void insert(String nowPlaying, String streaming, String date, String info);

        void update(String nowPlaying, String streaming, String info);
    }

    public interface Spotify<T> {
        T find(String title);

        String name(T track);

        List<String> artists(T track);

        void addToPlaylist(T track);

        /** Search report built while finding the track (may be null). */
        String info();
    }

    private RecognitionFlow() {
    }

    /** "Name by: Artist1 Artist2" — the format stored in the DB and used for duplicate checks. */
    public static String displayName(String name, List<String> artists) {
        StringBuilder sb = new StringBuilder().append(name).append(" by:");
        for (String a : artists) {
            sb.append(" ").append(a);
        }
        return sb.toString();
    }

    public static <T> Outcome process(String title, String date, Store store, Spotify<T> spotify) {
        if (store.findByNowPlaying(title) != null) {
            return Outcome.ALREADY_PROCESSED;
        }
        T track = spotify.find(title);
        if (track == null) {
            store.insert(title, SEARCH_FAILED, date, spotify.info());
            return Outcome.NOT_FOUND;
        }
        String display = displayName(spotify.name(track), spotify.artists(track));
        Row existing = store.findByStreaming(display);
        if (existing == null || !NOT_DETECTED.equals(existing.nowPlaying)) {
            spotify.addToPlaylist(track);
            store.insert(title, display, date, spotify.info());
            return Outcome.ADDED;
        }
        store.update(title, existing.streaming, spotify.info());
        return Outcome.ALREADY_IN_PLAYLIST;
    }
}

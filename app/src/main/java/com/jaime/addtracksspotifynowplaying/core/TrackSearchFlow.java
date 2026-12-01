package com.jaime.addtracksspotifynowplaying.core;

/**
 * Order of Spotify searches performed for a Now Playing title. Extracted from
 * {@code Spotify.searchSong/supportedSearch/unsupportedSearch} without behavior changes.
 */
public final class TrackSearchFlow {

    /** One Spotify search: {@code notification} is the text candidates are compared against. */
    public interface Searcher<T> {
        T search(String notification, String query);
    }

    private TrackSearchFlow() {
    }

    public static <T> T search(String separator, String title, Searcher<T> searcher) {
        if (separator != null) {
            return supported(separator, title, searcher);
        }
        return unsupported(title, searcher);
    }

    private static <T> T supported(String separator, String title, Searcher<T> searcher) {
        String joined = TitleParser.joinSupported(separator, title);
        if (!joined.isEmpty()) {
            T found = searcher.search(joined, joined);
            if (found == null) {
                found = unsupported(joined, searcher);
            }
            return found;
        }
        // Original behavior: no separator found -> unsupported search with an EMPTY string.
        return unsupported("", searcher);
    }

    private static <T> T unsupported(String title, Searcher<T> searcher) {
        String processed = TitleParser.normalizeUnsupported(title);
        T found = searcher.search(processed, processed);
        if (found == null) {
            for (String prefix : TitleParser.prefixQueries(processed)) {
                found = searcher.search(processed, prefix);
                if (found != null) {
                    break;
                }
            }
        }
        return found;
    }
}

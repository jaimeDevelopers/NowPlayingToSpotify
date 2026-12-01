package com.jaime.addtracksspotifynowplaying.core;

import java.util.List;

/** Paging walk extracted from {@code Spotify.getPlaylist}: exact, case-sensitive name match. */
public final class PlaylistFinder {

    public static final int PAGE_SIZE = 20;

    public static final class Page<P> {
        public final List<P> items;
        public final int total;

        public Page(List<P> items, int total) {
            this.items = items;
            this.total = total;
        }
    }

    public interface Source<P> {
        Page<P> fetch(int offset, int limit);

        String name(P playlist);
    }

    private PlaylistFinder() {
    }

    public static <P> P find(String playlistName, Source<P> source) {
        int offset = 0;
        Page<P> page = source.fetch(offset, PAGE_SIZE);
        int count = page.total;
        while (true) {
            for (P p : page.items) {
                if (source.name(p).equals(playlistName)) {
                    return p;
                }
            }
            count -= PAGE_SIZE;
            if (count <= 0) {
                return null;
            }
            offset += PAGE_SIZE;
            page = source.fetch(offset, PAGE_SIZE);
        }
    }
}

package com.jaime.addtracksspotifynowplaying.core

import kotlinx.coroutines.runBlocking

/** Paging walk (originally Spotify.getPlaylist): exact, case-sensitive name match. */
object PlaylistFinder {

    const val PAGE_SIZE = 20

    class Page<P>(@JvmField val items: List<P>, @JvmField val total: Int)

    interface Source<P> {
        fun fetch(offset: Int, limit: Int): Page<P>
        fun name(playlist: P): String
    }

    interface SuspendSource<P> {
        suspend fun fetch(offset: Int, limit: Int): Page<P>
        fun name(playlist: P): String
    }

    /** Blocking adapter for Java callers/tests; runs the same suspend implementation. */
    @JvmStatic
    fun <P> find(playlistName: String, source: Source<P>): P? = runBlocking {
        find(playlistName, object : SuspendSource<P> {
            override suspend fun fetch(offset: Int, limit: Int) = source.fetch(offset, limit)
            override fun name(playlist: P) = source.name(playlist)
        })
    }

    suspend fun <P> find(playlistName: String, source: SuspendSource<P>): P? {
        var offset = 0
        var page = source.fetch(offset, PAGE_SIZE)
        var count = page.total
        while (true) {
            page.items.firstOrNull { source.name(it) == playlistName }?.let { return it }
            count -= PAGE_SIZE
            if (count <= 0) return null
            offset += PAGE_SIZE
            page = source.fetch(offset, PAGE_SIZE)
        }
    }
}

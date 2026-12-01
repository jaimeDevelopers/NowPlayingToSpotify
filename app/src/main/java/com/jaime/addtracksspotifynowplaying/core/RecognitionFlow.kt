package com.jaime.addtracksspotifynowplaying.core

import kotlinx.coroutines.runBlocking

/**
 * Duplicate detection + playlist-add decision (originally Spotify.recognizedSong).
 * Behavior preserved exactly; see MIGRATION_NOTES.md for the known duplicate-add quirk.
 */
object RecognitionFlow {

    const val NOT_DETECTED = "Not detected"
    const val SEARCH_FAILED = "Fail to search this song"
    const val SYNCED_INFO = "No searched yet by your music app"

    enum class Outcome {
        /** The Now Playing title is already in the history: nothing is done. */
        ALREADY_PROCESSED,

        /** Track added to the playlist and recorded. */
        ADDED,

        /** Track was already in the playlist (synced row): row updated, nothing added. */
        ALREADY_IN_PLAYLIST,

        /** No Spotify match: failure recorded. */
        NOT_FOUND,
    }

    /** A history row: [nowPlaying] title and [streaming] display name. */
    class Row(@JvmField val nowPlaying: String?, @JvmField val streaming: String?)

    /** Blocking store used by the Java characterization tests. */
    interface Store {
        fun findByNowPlaying(nowPlaying: String): Row?
        fun findByStreaming(streaming: String): Row?
        fun insert(nowPlaying: String, streaming: String, date: String, info: String?)
        fun update(nowPlaying: String, streaming: String?, info: String?)
    }

    interface Spotify<T : Any> {
        fun find(title: String): T?
        fun name(track: T): String
        fun artists(track: T): List<String>
        fun addToPlaylist(track: T)

        /** Search report built while finding the track (may be null). */
        fun info(): String?
    }

    /** Suspending equivalents used by the app. */
    interface SuspendStore {
        suspend fun findByNowPlaying(nowPlaying: String): Row?
        suspend fun findByStreaming(streaming: String): Row?
        suspend fun insert(nowPlaying: String, streaming: String, date: String, info: String?)
        suspend fun update(nowPlaying: String, streaming: String?, info: String?)
    }

    interface SuspendSpotify<T : Any> {
        suspend fun find(title: String): T?
        fun name(track: T): String
        fun artists(track: T): List<String>
        suspend fun addToPlaylist(track: T)
        fun info(): String?
    }

    /** "Name by: Artist1 Artist2" — the format stored in the DB and used for duplicate checks. */
    @JvmStatic
    fun displayName(name: String, artists: List<String>): String =
        name + " by:" + artists.joinToString(separator = "") { " $it" }

    /** Blocking adapter for Java callers/tests; runs the same suspend implementation. */
    @JvmStatic
    fun <T : Any> process(title: String, date: String, store: Store, spotify: Spotify<T>): Outcome = runBlocking {
        process(title, date, store.asSuspend(), spotify.asSuspend())
    }

    private fun Store.asSuspend() = object : SuspendStore {
        override suspend fun findByNowPlaying(nowPlaying: String) = this@asSuspend.findByNowPlaying(nowPlaying)
        override suspend fun findByStreaming(streaming: String) = this@asSuspend.findByStreaming(streaming)
        override suspend fun insert(nowPlaying: String, streaming: String, date: String, info: String?) =
            this@asSuspend.insert(nowPlaying, streaming, date, info)
        override suspend fun update(nowPlaying: String, streaming: String?, info: String?) =
            this@asSuspend.update(nowPlaying, streaming, info)
    }

    private fun <T : Any> Spotify<T>.asSuspend() = object : SuspendSpotify<T> {
        override suspend fun find(title: String) = this@asSuspend.find(title)
        override fun name(track: T) = this@asSuspend.name(track)
        override fun artists(track: T) = this@asSuspend.artists(track)
        override suspend fun addToPlaylist(track: T) = this@asSuspend.addToPlaylist(track)
        override fun info() = this@asSuspend.info()
    }

    suspend fun <T : Any> process(title: String, date: String, store: SuspendStore, spotify: SuspendSpotify<T>): Outcome {
        if (store.findByNowPlaying(title) != null) return Outcome.ALREADY_PROCESSED
        val track = spotify.find(title) ?: run {
            store.insert(title, SEARCH_FAILED, date, spotify.info())
            return Outcome.NOT_FOUND
        }
        val display = displayName(spotify.name(track), spotify.artists(track))
        val existing = store.findByStreaming(display)
        if (existing == null || existing.nowPlaying != NOT_DETECTED) {
            spotify.addToPlaylist(track)
            store.insert(title, display, date, spotify.info())
            return Outcome.ADDED
        }
        store.update(title, existing.streaming, spotify.info())
        return Outcome.ALREADY_IN_PLAYLIST
    }
}

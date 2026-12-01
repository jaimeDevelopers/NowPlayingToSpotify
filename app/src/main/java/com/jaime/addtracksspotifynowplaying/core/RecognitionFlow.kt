package com.jaime.addtracksspotifynowplaying.core

import kotlinx.coroutines.runBlocking

/**
 * Duplicate detection + playlist-add decision (originally Spotify.recognizedSong).
 * Behavior preserved except one decided fix: a track already recognized under another Now Playing
 * title (same Spotify track ID, or same name for rows stored before IDs existed) is linked to the
 * new title instead of being added to the playlist again.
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

        /** Same track already recognized under another title: new title linked, nothing added. */
        ALREADY_ADDED,

        /** No Spotify match: failure recorded. */
        NOT_FOUND,
    }

    /**
     * A history row: [nowPlaying] title, [streaming] display name, Spotify [trackId] (null on old
     * rows), [inPlaylist] (false = the last sync no longer found the track in the playlist).
     */
    class Row @JvmOverloads constructor(
        @JvmField val nowPlaying: String?,
        @JvmField val streaming: String?,
        @JvmField val trackId: String? = null,
        @JvmField val inPlaylist: Boolean? = null,
    )

    /** Blocking store used by the Java characterization tests. */
    interface Store {
        fun findByNowPlaying(nowPlaying: String): Row?
        fun findByStreaming(streaming: String): Row?
        fun findByTrackId(trackId: String): Row?
        fun insert(nowPlaying: String, streaming: String, date: String, info: String?, trackId: String?, addedByApp: Boolean, inPlaylist: Boolean?)
        fun update(nowPlaying: String, streaming: String?, info: String?)
    }

    interface Spotify<T : Any> {
        fun find(title: String): T?
        fun trackId(track: T): String?
        fun name(track: T): String
        fun artists(track: T): List<String>
        /** @return true when the playlist accepted the track. */
        fun addToPlaylist(track: T): Boolean

        /** Search report built while finding the track (may be null). */
        fun info(): String?
    }

    /** Suspending equivalents used by the app. */
    interface SuspendStore {
        suspend fun findByNowPlaying(nowPlaying: String): Row?
        suspend fun findByStreaming(streaming: String): Row?
        suspend fun findByTrackId(trackId: String): Row?

        /**
         * @param addedByApp true only when this app added [trackId] to the playlist for this row.
         * @param inPlaylist whether the track is in the playlist now (null = unknown).
         */
        suspend fun insert(nowPlaying: String, streaming: String, date: String, info: String?, trackId: String?, addedByApp: Boolean, inPlaylist: Boolean?)
        suspend fun update(nowPlaying: String, streaming: String?, info: String?)
    }

    interface SuspendSpotify<T : Any> {
        suspend fun find(title: String): T?
        fun trackId(track: T): String?
        fun name(track: T): String
        fun artists(track: T): List<String>
        suspend fun addToPlaylist(track: T): Boolean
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
        override suspend fun findByTrackId(trackId: String) = this@asSuspend.findByTrackId(trackId)
        override suspend fun insert(nowPlaying: String, streaming: String, date: String, info: String?, trackId: String?, addedByApp: Boolean, inPlaylist: Boolean?) =
            this@asSuspend.insert(nowPlaying, streaming, date, info, trackId, addedByApp, inPlaylist)
        override suspend fun update(nowPlaying: String, streaming: String?, info: String?) =
            this@asSuspend.update(nowPlaying, streaming, info)
    }

    private fun <T : Any> Spotify<T>.asSuspend() = object : SuspendSpotify<T> {
        override suspend fun find(title: String) = this@asSuspend.find(title)
        override fun trackId(track: T) = this@asSuspend.trackId(track)
        override fun name(track: T) = this@asSuspend.name(track)
        override fun artists(track: T) = this@asSuspend.artists(track)
        override suspend fun addToPlaylist(track: T) = this@asSuspend.addToPlaylist(track)
        override fun info() = this@asSuspend.info()
    }

    suspend fun <T : Any> process(title: String, date: String, store: SuspendStore, spotify: SuspendSpotify<T>): Outcome {
        if (store.findByNowPlaying(title) != null) return Outcome.ALREADY_PROCESSED
        val track = spotify.find(title) ?: run {
            store.insert(title, SEARCH_FAILED, date, spotify.info(), trackId = null, addedByApp = false, inPlaylist = null)
            return Outcome.NOT_FOUND
        }
        val id = spotify.trackId(track)
        val display = displayName(spotify.name(track), spotify.artists(track))
        // Dedup from the playlist contents: a row whose track the last sync no longer found in the
        // playlist (removed on Spotify) does not stop the track from being added again.
        val byId = id?.let { store.findByTrackId(it) }?.takeUnless { it.inPlaylist == false }
        val byName = store.findByStreaming(display)?.takeUnless { it.inPlaylist == false }
        val existing = byId ?: byName

        // Playlist rows loaded by a sync: link the title to them (unchanged behavior).
        if (existing != null && existing.nowPlaying == NOT_DETECTED) {
            store.update(title, existing.streaming, spotify.info())
            return Outcome.ALREADY_IN_PLAYLIST
        }
        // Same track already recognized: by ID, or by name when one side has no ID (rows stored
        // before IDs existed). Two different IDs with the same name are different recordings.
        val sameTrack = existing != null &&
            (byId != null || existing.trackId == null || id == null || existing.trackId == id)
        if (sameTrack) {
            store.insert(title, display, date, spotify.info(), id, addedByApp = false, inPlaylist = existing?.inPlaylist)
            return Outcome.ALREADY_ADDED
        }
        // As before, a failed add is still recorded (the song is not retried); only the flag differs.
        val added = spotify.addToPlaylist(track)
        store.insert(title, display, date, spotify.info(), id, addedByApp = added, inPlaylist = added)
        return Outcome.ADDED
    }
}

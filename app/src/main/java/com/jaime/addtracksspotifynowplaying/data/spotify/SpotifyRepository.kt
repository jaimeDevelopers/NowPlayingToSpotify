package com.jaime.addtracksspotifynowplaying.data.spotify

import com.jaime.addtracksspotifynowplaying.data.db.HistoryMerge
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import android.util.Log
import com.jaime.addtracksspotifynowplaying.core.PlaylistFinder
import com.jaime.addtracksspotifynowplaying.core.RecognitionFlow
import com.jaime.addtracksspotifynowplaying.core.SongMatcher
import com.jaime.addtracksspotifynowplaying.core.TrackSearchFlow
import com.jaime.addtracksspotifynowplaying.data.db.Song
import com.jaime.addtracksspotifynowplaying.data.db.SongStore
import com.jaime.addtracksspotifynowplaying.data.settings.AppSettings
import com.jaime.addtracksspotifynowplaying.data.settings.PlaylistInfo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * The Spotify session cannot be used (signed out / reconnect needed). Thrown while searching so the
 * song is skipped WITHOUT being recorded as "not found" (it can be recognized again after reconnecting).
 */
class SessionExpiredException : Exception("Spotify session expired; reconnect needed")

sealed interface SyncResult {
    data class Synced(
        val playlist: PlaylistInfo,
        val created: Boolean,
        /** Tracks in the playlist. */
        val tracksLoaded: Int,
        val merge: HistoryMerge.Stats? = null,
    ) : SyncResult
    data object NotEnabled : SyncResult
    data class Failed(val failure: ApiResult.Failure) : SyncResult
}

/**
 * Spotify use cases: login check, playlist sync and recognized-song handling.
 * Replaces sources/Spotify.java (raw threads + Retrofit 1) with coroutines.
 */
class SpotifyRepository(
    private val api: SpotifyWebApi,
    private val settings: AppSettings,
    private val songs: SongStore,
    private val matcher: SongMatcher = SongMatcher(),
    private val clock: () -> Date = { Date() },
) {

    private val _accountName = MutableStateFlow<String?>(null)

    /** Spotify display name of the connected account; kept in memory only. */
    val accountName: StateFlow<String?> = _accountName.asStateFlow()

    /** Original `Spotify.Check`: validates the stored token and marks Spotify as enabled. */
    suspend fun verifyLogin(): Boolean {
        if (settings.accessToken() == null) return false
        return when (val result = apiCall { api.me() }) {
            is ApiResult.Success -> {
                settings.setSpotifyEnabled(true)
                _accountName.value = result.value.displayName?.takeIf { it.isNotBlank() } ?: result.value.id
                true
            }
            is ApiResult.Failure -> false
        }
    }

    fun forgetAccount() {
        _accountName.value = null
    }

    /** Original `initPlaylist`: find-or-create the playlist, then reload it into the history. */
    /** One sync at a time, whoever calls it (two merges must never interleave). */
    private val syncLock = Mutex()

    suspend fun syncPlaylist(): SyncResult = syncLock.withLock {
        val current = settings.current()
        if (!current.spotifyEnabled) return@withLock SyncResult.NotEnabled
        try {
            val (playlist, created) = findOrCreatePlaylist(current.playlistName)
            settings.savePlaylist(playlist)
            val tracks = readPlaylistTracks(playlist.id)
            val plan = HistoryMerge.plan(songs.allRows(), tracks)
            songs.applySync(plan)
            SyncResult.Synced(playlist, created, tracks.size, plan.stats)
        } catch (e: ApiFailureException) {
            SyncResult.Failed(e.failure)
        }
    }

    private suspend fun findOrCreatePlaylist(name: String): Pair<PlaylistInfo, Boolean> {
        val existing = PlaylistFinder.find(name, object : PlaylistFinder.SuspendSource<SpotifyPlaylist> {
            override suspend fun fetch(offset: Int, limit: Int): PlaylistFinder.Page<SpotifyPlaylist> {
                val page = apiCall { api.myPlaylists(limit, offset) }.orThrow()
                return PlaylistFinder.Page(page.items, page.total)
            }

            override fun name(playlist: SpotifyPlaylist) = playlist.name
        })
        if (existing != null) return existing.toInfo() to false
        val created = apiCall { api.createPlaylist(CreatePlaylistBody(name)) }.orThrow()
        return created.toInfo() to true
    }

    /**
     * Every track of the playlist, read completely BEFORE the history is touched (a failure leaves the
     * history as it was). Unavailable/local tracks and podcast episodes are skipped.
     */
    private suspend fun readPlaylistTracks(playlistId: String): List<HistoryMerge.PlaylistTrack> {
        val tracks = mutableListOf<HistoryMerge.PlaylistTrack>()
        var offset = 0
        val pageSize = SpotifyConfig.PLAYLIST_ITEMS_PAGE_SIZE
        do {
            val page = apiCall { api.playlistItems(playlistId, pageSize, offset) }.orThrow()
            page.items.forEach { entry ->
                val track = entry.trackOrNull() ?: return@forEach
                val id = track.id ?: return@forEach
                tracks += HistoryMerge.PlaylistTrack(id, RecognitionFlow.displayName(track.name, track.artistNames), entry.addedAt ?: "")
            }
            offset += pageSize
        } while (offset < page.total && page.items.isNotEmpty())
        return tracks
    }

    /**
     * Original `recognizedSong`: dedup against the history, search, add to the playlist, record.
     * @param separator language separator from [com.jaime.addtracksspotifynowplaying.core.TitleParser].
     */
    suspend fun recognize(title: String, separator: String?): RecognitionFlow.Outcome {
        val date = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(clock())
        return RecognitionFlow.process(title, date, songs, Recognizer(separator))
    }

    /** Search only (no playlist add, no history write); used by the debug injection hook. */
    suspend fun searchPreview(title: String, separator: String?): SearchPreview {
        val recognizer = Recognizer(separator)
        val track = recognizer.find(title)
        return SearchPreview(
            match = track?.let { RecognitionFlow.displayName(it.name, it.artistNames) },
            uri = track?.trackUri,
            report = recognizer.info().orEmpty(),
        )
    }

    data class SearchPreview(val match: String?, val uri: String?, val report: String)

    private inner class Recognizer(private val separator: String?) : RecognitionFlow.SuspendSpotify<SpotifyTrack> {
        private val report = StringBuilder()

        override suspend fun find(title: String): SpotifyTrack? {
            // A correction the user made for exactly this title wins over any search.
            songs.findCorrection(title)?.let { c ->
                report.append("Your correction: ").append(RecognitionFlow.displayName(c.trackName, c.artistNames)).append(" (not searched)")
                return SpotifyTrack(
                    id = c.trackId,
                    name = c.trackName,
                    artists = c.artistNames.map { SpotifyArtist(it) },
                    type = "track",
                    uri = "spotify:track:${c.trackId}",
                )
            }
            // Matching compares against the original title (song and artist separately); the search
            // strings themselves still come from TrackSearchFlow unchanged.
            val match = matcher.query(title, separator)
            return TrackSearchFlow.search(separator, title, TrackSearchFlow.SuspendSearcher { _, query ->
                searchOne(match, query, report)
            })
        }

        override fun trackId(track: SpotifyTrack) = track.id
        override fun name(track: SpotifyTrack) = track.name
        override fun artists(track: SpotifyTrack) = track.artistNames
        override fun info(): String? = report.takeIf { it.isNotEmpty() }?.toString()

        override suspend fun addToPlaylist(track: SpotifyTrack): Boolean {
            val playlistId = settings.current().playlist?.id
            val uri = track.trackUri
            if (playlistId == null || uri == null) {
                Log.w(TAG, "Cannot add track: playlist not synced or track has no id")
                return false
            }
            // As before, a failed add is logged and the song is still recorded.
            return when (val result = apiCall { api.addItems(playlistId, AddItemsBody(listOf(uri))) }) {
                is ApiResult.Success -> true.also { Log.i(TAG, "Added $uri (${track.name}) to the playlist") }
                is ApiResult.Failure -> false.also { Log.w(TAG, "Add to playlist failed: $result") }
            }
        }
    }

    /** Original `searchSongSpotify`: pages through results, then picks the best candidate. */
    private suspend fun searchOne(match: SongMatcher.Query, query: String, report: StringBuilder): SpotifyTrack? {
        val pageSize = SpotifyConfig.SEARCH_PAGE_SIZE
        val header = "My search $pageSize: $query."
        if (report.isEmpty()) report.append(header) else report.append('\n').append(header)
        // An empty query always failed with HTTP 400 before; skip the request (same outcome).
        if (query.isBlank()) return null
        suspend fun fetch(offset: Int) = apiCall { api.searchTracks(query, pageSize, offset) }
            .also { if (it == ApiResult.Failure.Unauthorized) throw SessionExpiredException() }
            .getOrNull()?.tracks?.takeIf { it.items.isNotEmpty() }

        val first = fetch(0) ?: return null
        val candidates = first.items.toMutableList()
        var remaining = minOf(first.total, SpotifyConfig.SEARCH_MAX_RESULTS) - pageSize
        var offset = 0
        while (remaining > 0) {
            offset += pageSize
            candidates += fetch(offset)?.items ?: break
            remaining -= pageSize
        }
        return matcher.pick(match, candidates.map { it.toCandidate() }, report)
    }

    // A missing popularity (Development Mode) stays null: it only loses near-ties to a known one.
    private fun SpotifyTrack.toCandidate() = SongMatcher.Candidate(this, name, artistNames, popularity)

    private fun SpotifyPlaylist.toInfo() = PlaylistInfo(id, name, owner?.id.orEmpty(), itemTotal)

    private class ApiFailureException(val failure: ApiResult.Failure) : Exception(failure.toString())

    private fun <T> ApiResult<T>.orThrow(): T = when (this) {
        is ApiResult.Success -> value
        is ApiResult.Failure -> throw ApiFailureException(this)
    }

    private companion object {
        const val TAG = "SpotifyRepository"
    }
}

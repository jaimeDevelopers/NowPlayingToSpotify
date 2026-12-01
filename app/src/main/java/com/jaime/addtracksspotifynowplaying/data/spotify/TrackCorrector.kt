package com.jaime.addtracksspotifynowplaying.data.spotify

import android.util.Log
import com.jaime.addtracksspotifynowplaying.core.RecognitionFlow
import com.jaime.addtracksspotifynowplaying.data.db.Correction
import com.jaime.addtracksspotifynowplaying.data.db.SongStore
import com.jaime.addtracksspotifynowplaying.data.settings.AppSettings
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * "Fix this song": replace the track of one history row by the one the user picked.
 *
 * Order and safety rules:
 * 1. Read the playlist (all items) and the current user.
 * 2. Add the picked track unless that track ID is already in the playlist (dedup).
 * 3. Remove the old track automatically ONLY when all hold: the row says this app added it
 *    ([com.jaime.addtracksspotifynowplaying.data.db.Song.addedByApp] == true), it is in the playlist
 *    exactly once (the API removes by URI, every occurrence; it has no positions), and that copy was
 *    added by the current user. When the app cannot prove it added the track (synced rows, rows from
 *    before schema v2, a copy added by someone else) the result is [Removal.NEEDS_CONFIRMATION]: the UI
 *    asks the user, and only [removeConfirmed] after an explicit "Remove anyway" removes it.
 *    A track that is in the playlist more than once is never removed.
 * 4. Update the history row and store the correction (title -> track) for future recognitions.
 * Adding happens before removing, so a failure in between leaves both tracks, never neither; a retry
 * skips the add (already present) and tries the removal again.
 */
class TrackCorrector(
    private val api: SpotifyWebApi,
    private val settings: AppSettings,
    private val songs: SongStore,
    private val clock: () -> Date = { Date() },
) {

    enum class Step { READ_PLAYLIST, ADD, REMOVE }

    enum class Removal {
        REMOVED,
        /** The row has no previous track (search had failed). */
        NOTHING_TO_REMOVE,
        /** Picked the track the row already had. */
        SAME_TRACK,
        /** The app cannot prove it added the old track: the user must confirm ([Result.Done.unverified]). */
        NEEDS_CONFIRMATION,
        /** The old track is in the playlist more than once: removing would delete every copy. */
        KEPT_DUPLICATES,
        /** Already gone from the playlist. */
        NOT_IN_PLAYLIST,
    }

    /** Why the app cannot prove it added the old track. */
    enum class Unproven {
        /** History says it did not add it (e.g. it was loaded from the playlist by a sync). */
        NOT_ADDED_BY_APP,
        /** Row stored before schema v2: who added it was never recorded. */
        UNKNOWN_ORIGIN,
        /** The playlist copy was added by another user (collaborative playlist). */
        ADDED_BY_SOMEONE_ELSE,
    }

    /** A single playlist copy the app found but cannot prove it added. */
    data class Unverified(val why: Unproven, val trackId: String, val track: String)

    sealed interface Result {
        data class Done(
            val added: Boolean,
            val removal: Removal,
            val newTrack: String,
            val oldTrack: String?,
            val unverified: Unverified? = null,
        ) : Result
        data class Failed(val step: Step, val failure: ApiResult.Failure) : Result
        data object NoPlaylist : Result
        data object SongMissing : Result
    }

    /** What step 3 will most likely decide, from local data only (for the confirmation text). */
    fun willTryToRemove(addedByApp: Boolean?, oldTrackId: String?, newTrackId: String?): Boolean =
        addedByApp == true && oldTrackId != null && oldTrackId != newTrackId

    suspend fun correct(songId: Int, picked: SpotifyTrack): Result {
        val song = songs.findById(songId) ?: return Result.SongMissing
        val playlistId = settings.current().playlist?.id ?: return Result.NoPlaylist
        val newId = requireNotNull(picked.id) { "picked track has no id" }
        val newUri = requireNotNull(picked.trackUri)

        // 1. Current state.
        val me = when (val r = apiCall { api.me() }) {
            is ApiResult.Success -> r.value
            is ApiResult.Failure -> return Result.Failed(Step.READ_PLAYLIST, r)
        }
        val entries = when (val r = readAll(playlistId)) {
            is ApiResult.Success -> r.value
            is ApiResult.Failure -> return Result.Failed(Step.READ_PLAYLIST, r)
        }

        // 2. Add (dedup by track ID).
        val alreadyThere = entries.any { it.trackOrNull()?.id == newId }
        if (!alreadyThere) {
            when (val r = apiCall { api.addItems(playlistId, AddItemsBody(listOf(newUri))) }) {
                is ApiResult.Success -> Log.i(TAG, "Correction: added $newUri")
                is ApiResult.Failure -> return Result.Failed(Step.ADD, r)
            }
        }

        // 3. Remove automatically only when it is provably this app's single copy; otherwise ask.
        val oldDisplay = song.streamingName?.takeUnless { it == RecognitionFlow.SEARCH_FAILED }
        // Rows from before schema v2 have no track ID: find the copy by its exact stored name.
        val byName = if (song.spotifyTrackId == null && oldDisplay != null) {
            entries.mapNotNull { it.trackOrNull() }.filter { RecognitionFlow.displayName(it.name, it.artistNames) == oldDisplay }
                .mapNotNull { it.id }.distinct()
        } else {
            emptyList()
        }
        val oldId = song.spotifyTrackId ?: byName.singleOrNull()
        var unverified: Unverified? = null
        val copies = oldId?.let { id -> entries.filter { it.trackOrNull()?.id == id } }.orEmpty()
        val removal = when {
            oldDisplay == null -> Removal.NOTHING_TO_REMOVE
            byName.size > 1 -> Removal.KEPT_DUPLICATES
            oldId == null -> Removal.NOT_IN_PLAYLIST
            oldId == newId -> Removal.SAME_TRACK
            copies.isEmpty() -> Removal.NOT_IN_PLAYLIST
            copies.size > 1 -> Removal.KEPT_DUPLICATES
            song.addedByApp == true && copies.single().addedBy?.id == me.id -> {
                when (val r = delete(playlistId, oldId)) {
                    is ApiResult.Success -> Removal.REMOVED
                    is ApiResult.Failure -> return Result.Failed(Step.REMOVE, r)
                }
            }
            else -> {
                val why = when {
                    copies.single().addedBy?.id != me.id -> Unproven.ADDED_BY_SOMEONE_ELSE
                    song.addedByApp == null -> Unproven.UNKNOWN_ORIGIN
                    else -> Unproven.NOT_ADDED_BY_APP
                }
                unverified = Unverified(why, oldId, oldDisplay)
                Removal.NEEDS_CONFIRMATION
            }
        }

        // 4. History + remembered correction.
        val display = RecognitionFlow.displayName(picked.name, picked.artistNames)
        val date = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(clock())
        val note = "Corrected by you on $date (was: ${song.streamingName.orEmpty()})"
        songs.applyCorrection(songId, display, newId, addedByApp = !alreadyThere, info = listOfNotNull(song.infoSearch, note).joinToString("\n\n"))
        val title = song.nowPlayingSong
        if (title != null && title != RecognitionFlow.NOT_DETECTED) {
            songs.saveCorrection(
                Correction(title, newId, picked.name, picked.artistNames.joinToString(Correction.ARTIST_SEPARATOR), clock().time),
            )
        }
        Log.i(TAG, "Correction done: added=${!alreadyThere} removal=$removal")
        return Result.Done(added = !alreadyThere, removal = removal, newTrack = display, oldTrack = song.streamingName, unverified = unverified)
    }

    /**
     * Removes a track the app could not prove it added, AFTER the user explicitly confirmed it.
     * Re-reads the playlist first: removed only if it is still there exactly once.
     */
    suspend fun removeConfirmed(unverified: Unverified, currentTrack: String): Result {
        val playlistId = settings.current().playlist?.id ?: return Result.NoPlaylist
        val entries = when (val r = readAll(playlistId)) {
            is ApiResult.Success -> r.value
            is ApiResult.Failure -> return Result.Failed(Step.READ_PLAYLIST, r)
        }
        val copies = entries.count { it.trackOrNull()?.id == unverified.trackId }
        val removal = when {
            copies == 0 -> Removal.NOT_IN_PLAYLIST
            copies > 1 -> Removal.KEPT_DUPLICATES
            else -> when (val r = delete(playlistId, unverified.trackId)) {
                is ApiResult.Success -> Removal.REMOVED
                is ApiResult.Failure -> return Result.Failed(Step.REMOVE, r)
            }
        }
        Log.i(TAG, "Confirmed removal (${unverified.why}): $removal")
        return Result.Done(added = false, removal = removal, newTrack = currentTrack, oldTrack = unverified.track)
    }

    private suspend fun delete(playlistId: String, trackId: String): ApiResult<SnapshotResponse> {
        val uri = "spotify:track:$trackId"
        // Snapshot read just before the DELETE: Spotify validates the change against it.
        val snapshot = apiCall { api.playlistSnapshot(playlistId) }.getOrNull()?.snapshotId
        return apiCall { api.removeItems(playlistId, RemoveItemsBody(listOf(UriRef(uri)), snapshot)) }
            .also { if (it is ApiResult.Success) Log.i(TAG, "Correction: removed $uri") }
    }

    /** Search for the "Fix this song" screen: one page of [SpotifyConfig.SEARCH_PAGE_SIZE] results. */
    suspend fun search(query: String, offset: Int): ApiResult<Paging<SpotifyTrack>> =
        apiCall { api.searchTracks(query, SpotifyConfig.SEARCH_PAGE_SIZE, offset).tracks ?: Paging() }

    private suspend fun readAll(playlistId: String): ApiResult<List<PlaylistEntry>> {
        val all = mutableListOf<PlaylistEntry>()
        var offset = 0
        val pageSize = SpotifyConfig.PLAYLIST_ITEMS_PAGE_SIZE
        while (true) {
            val page = when (val r = apiCall { api.playlistItems(playlistId, pageSize, offset) }) {
                is ApiResult.Success -> r.value
                is ApiResult.Failure -> return r
            }
            all += page.items
            offset += pageSize
            if (offset >= page.total || page.items.isEmpty()) return ApiResult.Success(all)
        }
    }

    private companion object {
        const val TAG = "TrackCorrector"
    }
}

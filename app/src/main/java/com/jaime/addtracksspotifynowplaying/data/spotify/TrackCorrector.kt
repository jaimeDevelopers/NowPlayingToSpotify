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
 * 3. Remove the old track ONLY when all hold: the row says this app added it ([com.jaime.addtracksspotifynowplaying.data.db.Song.addedByApp]
 *    == true), it is in the playlist exactly once (the API removes by URI, every occurrence; it has
 *    no positions), and that occurrence was added by the current user. Rows from before 5.1 (origin
 *    unknown) and playlist rows from a sync are never removed.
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
        /** Synced/linked row: the track was in the playlist before this app touched it. */
        KEPT_NOT_ADDED_BY_APP,
        /** Row stored before 5.1: the app cannot tell whether it added the track. */
        KEPT_UNKNOWN_ORIGIN,
        /** The old track is in the playlist more than once: removing would delete every copy. */
        KEPT_DUPLICATES,
        /** The playlist copy was added by another user (collaborative playlist). */
        KEPT_ADDED_BY_SOMEONE_ELSE,
        /** Already gone from the playlist. */
        NOT_IN_PLAYLIST,
    }

    sealed interface Result {
        data class Done(val added: Boolean, val removal: Removal, val newTrack: String, val oldTrack: String?) : Result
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

        // 3. Remove, only when it is provably this app's single copy.
        val oldId = song.spotifyTrackId
        val removal = when {
            oldId == null && song.addedByApp == null && song.streamingName != RecognitionFlow.SEARCH_FAILED -> Removal.KEPT_UNKNOWN_ORIGIN
            oldId == null -> Removal.NOTHING_TO_REMOVE
            oldId == newId -> Removal.SAME_TRACK
            song.addedByApp == null -> Removal.KEPT_UNKNOWN_ORIGIN
            song.addedByApp == false -> Removal.KEPT_NOT_ADDED_BY_APP
            else -> {
                val copies = entries.filter { it.trackOrNull()?.id == oldId }
                when {
                    copies.isEmpty() -> Removal.NOT_IN_PLAYLIST
                    copies.size > 1 -> Removal.KEPT_DUPLICATES
                    copies.single().addedBy?.id != me.id -> Removal.KEPT_ADDED_BY_SOMEONE_ELSE
                    else -> {
                        val oldUri = "spotify:track:$oldId"
                        // Snapshot read just before the DELETE: Spotify validates the change against it.
                        val snapshot = apiCall { api.playlistSnapshot(playlistId) }.getOrNull()?.snapshotId
                        when (val r = apiCall { api.removeItems(playlistId, RemoveItemsBody(listOf(UriRef(oldUri)), snapshot)) }) {
                            is ApiResult.Success -> Removal.REMOVED.also { Log.i(TAG, "Correction: removed $oldUri") }
                            is ApiResult.Failure -> return Result.Failed(Step.REMOVE, r)
                        }
                    }
                }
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
        return Result.Done(added = !alreadyThere, removal = removal, newTrack = display, oldTrack = song.streamingName)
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

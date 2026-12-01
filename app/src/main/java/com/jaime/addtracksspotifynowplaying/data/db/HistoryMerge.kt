package com.jaime.addtracksspotifynowplaying.data.db

import com.jaime.addtracksspotifynowplaying.core.RecognitionFlow

/**
 * Non-destructive playlist sync: merges the playlist into the history instead of wiping it.
 *
 * - Every existing row keeps its Now Playing title, search info, track ID and added-by-app flag.
 * - Rows are marked [Song.inPlaylist] true/false from the playlist (never deleted for being absent).
 * - Playlist tracks without any row get a "Not detected" row (so dedup still sees them).
 * - A row without a track ID (stored before IDs existed) gets the ID when exactly one playlist track
 *   has exactly its stored name (only fills a NULL, never overwrites).
 * - The only deletions: pure "Not detected" placeholders (sync rows with no other data) that
 *   duplicate another row of the same track, e.g. left by two interleaved syncs in an older version.
 */
object HistoryMerge {

    data class PlaylistTrack(val id: String, val display: String, val addedAt: String)

    data class Stats(
        val inserted: Int,
        val kept: Int,
        val nowInPlaylist: Int,
        val markedNotInPlaylist: Int,
        val duplicatesRemoved: Int,
        val trackIdsFilled: Int,
    )

    data class Plan(
        val deleteDuplicateIds: List<Int>,
        val fillTrackIds: Map<Int, String>,
        val inPlaylistIds: List<Int>,
        val notInPlaylistIds: List<Int>,
        val inserts: List<Song>,
        val stats: Stats,
    )

    /** A row made by a sync that carries nothing else: safe to drop when it duplicates another row. */
    fun isPlaceholder(r: Song): Boolean =
        r.nowPlayingSong == RecognitionFlow.NOT_DETECTED && r.infoSearch == RecognitionFlow.SYNCED_INFO &&
            r.spotifyTrackId != null && r.addedByApp != true

    fun plan(rows: List<Song>, playlist: List<PlaylistTrack>): Plan {
        // 1. Duplicate placeholders.
        val delete = mutableListOf<Int>()
        rows.filter { it.spotifyTrackId != null }.groupBy { it.spotifyTrackId }.values.forEach { group ->
            val placeholders = group.filter(::isPlaceholder)
            if (placeholders.isEmpty()) return@forEach
            delete += if (group.size > placeholders.size) {
                placeholders.map { it.id } // a row with real data exists for this track
            } else {
                placeholders.map { it.id }.sorted().drop(1) // keep the oldest placeholder
            }
        }
        val kept = rows.filter { it.id !in delete }

        // 2. Track IDs for rows that have none (exact stored name, exactly one playlist track).
        val idsByName = playlist.groupBy { it.display }.mapValues { (_, t) -> t.map { it.id }.distinct() }
        val fill = kept.filter { it.spotifyTrackId == null && it.streamingName != null && it.streamingName != RecognitionFlow.SEARCH_FAILED }
            .mapNotNull { r -> idsByName[r.streamingName]?.singleOrNull()?.let { r.id to it } }
            .toMap()

        // 3. Mark presence.
        val inPlaylist = playlist.map { it.id }.toSet()
        val effectiveIds = kept.associate { it.id to (it.spotifyTrackId ?: fill[it.id]) }
        val nowIn = kept.filter { r -> effectiveIds[r.id]?.let { it in inPlaylist } == true && r.inPlaylist != true }.map { it.id }
        val nowOut = kept.filter { r -> effectiveIds[r.id]?.let { it !in inPlaylist } == true && r.inPlaylist != false }.map { it.id }

        // 4. Playlist tracks the history does not know yet.
        val known = effectiveIds.values.filterNotNull().toSet()
        val inserts = playlist.distinctBy { it.id }.filter { it.id !in known }.map {
            Song(
                nowPlayingSong = RecognitionFlow.NOT_DETECTED,
                streamingName = it.display,
                date = it.addedAt,
                infoSearch = RecognitionFlow.SYNCED_INFO,
                spotifyTrackId = it.id,
                addedByApp = false,
                inPlaylist = true,
            )
        }
        return Plan(
            deleteDuplicateIds = delete.sorted(),
            fillTrackIds = fill,
            inPlaylistIds = nowIn,
            notInPlaylistIds = nowOut,
            inserts = inserts,
            stats = Stats(inserts.size, kept.size, nowIn.size, nowOut.size, delete.size, fill.size),
        )
    }
}

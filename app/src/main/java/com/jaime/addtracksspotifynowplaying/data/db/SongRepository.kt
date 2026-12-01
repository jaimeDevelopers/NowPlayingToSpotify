package com.jaime.addtracksspotifynowplaying.data.db

import com.jaime.addtracksspotifynowplaying.core.RecognitionFlow

/** History storage used by the recognition flow and the playlist sync. */
interface SongStore : RecognitionFlow.SuspendStore {
    suspend fun deleteAll()
    suspend fun insertAll(songs: List<Song>)
}

class SongRepository(private val dao: SongDao) : SongStore {

    override suspend fun findByNowPlaying(nowPlaying: String) =
        dao.findByNowPlaying(nowPlaying)?.toRow()

    override suspend fun findByStreaming(streaming: String) =
        dao.findByStreaming(streaming)?.toRow()

    override suspend fun findByTrackId(trackId: String) = dao.findByTrackId(trackId)?.toRow()

    override suspend fun insert(nowPlaying: String, streaming: String, date: String, info: String?, trackId: String?, addedByApp: Boolean) =
        dao.insert(
            Song(
                nowPlayingSong = nowPlaying, streamingName = streaming, date = date, infoSearch = info,
                spotifyTrackId = trackId, addedByApp = addedByApp,
            ),
        )

    override suspend fun update(nowPlaying: String, streaming: String?, info: String?) =
        dao.updateSong(nowPlaying, streaming, info)

    override suspend fun deleteAll() = dao.deleteAll()

    override suspend fun insertAll(songs: List<Song>) = dao.insertAll(songs)

    suspend fun deleteByNowPlaying(nowPlaying: String) = dao.deleteByNowPlaying(nowPlaying)

    fun pagingSource() = dao.pagingSource()

    fun observe(id: Int) = dao.observe(id)

    fun count() = dao.count()

    private fun Song.toRow() = RecognitionFlow.Row(nowPlayingSong, streamingName, spotifyTrackId)
}

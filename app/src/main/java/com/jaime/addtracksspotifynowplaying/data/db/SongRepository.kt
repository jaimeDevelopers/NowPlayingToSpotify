package com.jaime.addtracksspotifynowplaying.data.db

import com.jaime.addtracksspotifynowplaying.core.RecognitionFlow

/** History storage used by the recognition flow and the playlist sync. */
interface SongStore : RecognitionFlow.SuspendStore {
    suspend fun deleteAll()
    suspend fun insertAll(songs: List<Song>)
    suspend fun findById(id: Int): Song?
    suspend fun applyCorrection(id: Int, streaming: String, trackId: String, addedByApp: Boolean, info: String?)
    suspend fun findCorrection(title: String): Correction?
    suspend fun saveCorrection(correction: Correction)
    suspend fun allRows(): List<Song>
    suspend fun applySync(plan: HistoryMerge.Plan)
}

class SongRepository(private val dao: SongDao, private val corrections: CorrectionDao) : SongStore {

    override suspend fun findByNowPlaying(nowPlaying: String) =
        dao.findByNowPlaying(nowPlaying)?.toRow()

    override suspend fun findByStreaming(streaming: String) =
        dao.findByStreaming(streaming)?.toRow()

    override suspend fun findByTrackId(trackId: String) = dao.findByTrackId(trackId)?.toRow()

    override suspend fun insert(
        nowPlaying: String, streaming: String, date: String, info: String?, trackId: String?, addedByApp: Boolean, inPlaylist: Boolean?,
    ) = dao.insert(
        Song(
            nowPlayingSong = nowPlaying, streamingName = streaming, date = date, infoSearch = info,
            spotifyTrackId = trackId, addedByApp = addedByApp, inPlaylist = inPlaylist,
        ),
    )

    override suspend fun allRows() = dao.allRows()

    override suspend fun applySync(plan: HistoryMerge.Plan) = dao.applySync(plan)

    override suspend fun update(nowPlaying: String, streaming: String?, info: String?) =
        dao.updateSong(nowPlaying, streaming, info)

    override suspend fun deleteAll() = dao.deleteAll()

    override suspend fun insertAll(songs: List<Song>) = dao.insertAll(songs)

    override suspend fun findById(id: Int) = dao.findById(id)

    override suspend fun applyCorrection(id: Int, streaming: String, trackId: String, addedByApp: Boolean, info: String?) =
        dao.applyCorrection(id, streaming, trackId, addedByApp, info)

    override suspend fun findCorrection(title: String) = corrections.find(title)

    override suspend fun saveCorrection(correction: Correction) = corrections.save(correction)

    suspend fun deleteByNowPlaying(nowPlaying: String) = dao.deleteByNowPlaying(nowPlaying)

    fun pagingSource() = dao.pagingSource()

    fun observe(id: Int) = dao.observe(id)

    fun count() = dao.count()

    private fun Song.toRow() = RecognitionFlow.Row(nowPlayingSong, streamingName, spotifyTrackId, inPlaylist)
}

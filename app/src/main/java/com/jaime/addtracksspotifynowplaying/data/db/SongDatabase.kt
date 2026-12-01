package com.jaime.addtracksspotifynowplaying.data.db

import androidx.room.Transaction
import android.content.Context
import androidx.paging.PagingSource
import androidx.room.AutoMigration
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow

/**
 * History row. Version 1 is the Java entity shipped in v4.x (identity hash
 * 1d6502570b17069612caed84e6f2aa3c, pinned by SchemaCompatibilityTest). Version 2 only ADDS two
 * nullable columns (auto-migration 1 -> 2, ALTER TABLE ADD COLUMN; existing rows keep their data and
 * get NULL). Never rename or remove the original columns.
 */
@Entity(tableName = "Song_table")
data class Song(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    @ColumnInfo(name = "nowPlayingSong") val nowPlayingSong: String?,
    @ColumnInfo(name = "streamingSong") val streamingName: String?,
    @ColumnInfo(name = "date") val date: String?,
    @ColumnInfo(name = "infoSearch") val infoSearch: String?,
    /** v2: Spotify track ID of [streamingName]; NULL on rows stored before v2. */
    @ColumnInfo(name = "spotifyTrackId") val spotifyTrackId: String? = null,
    /**
     * v2: true = this app added the track to the playlist for this row; false = it did not (synced,
     * already there, linked duplicate, failed); NULL = unknown (rows stored before v2).
     */
    @ColumnInfo(name = "addedByApp") val addedByApp: Boolean? = null,
    /**
     * v4: true = the track was in the playlist at the last sync (or this app just added it);
     * false = it is no longer in the playlist (row kept, only marked); NULL = unknown.
     */
    @ColumnInfo(name = "inPlaylist") val inPlaylist: Boolean? = null,
)

@Dao
interface SongDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(song: Song)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(songs: List<Song>)

    @Query("DELETE FROM Song_table")
    suspend fun deleteAll()

    @Query("DELETE FROM Song_table WHERE nowPlayingSong = :nowPlayingSong")
    suspend fun deleteByNowPlaying(nowPlayingSong: String)

    @Query("UPDATE Song_table SET nowPlayingSong=:nowPlayingSong, infoSearch=:infoSearch WHERE streamingSong=:streamingSong")
    suspend fun updateSong(nowPlayingSong: String, streamingSong: String?, infoSearch: String?)

    // LIKE kept from the original queries (case-insensitive for ASCII).
    @Query("SELECT * FROM Song_table WHERE nowPlayingSong LIKE :nowPlayingSong LIMIT 1")
    suspend fun findByNowPlaying(nowPlayingSong: String): Song?

    /** Rows still in the playlist (or unknown) first, so a removed copy never hides a present one. */
    @Query("SELECT * FROM Song_table WHERE streamingSong LIKE :streamingSong ORDER BY (inPlaylist = 0) ASC, id ASC LIMIT 1")
    suspend fun findByStreaming(streamingSong: String): Song?

    @Query("SELECT * FROM Song_table WHERE spotifyTrackId = :trackId ORDER BY (inPlaylist = 0) ASC, id ASC LIMIT 1")
    suspend fun findByTrackId(trackId: String): Song?

    @Query("SELECT * FROM Song_table ORDER BY id")
    suspend fun allRows(): List<Song>

    @Query("DELETE FROM Song_table WHERE id IN (:ids)")
    suspend fun deleteIds(ids: List<Int>)

    @Query("UPDATE Song_table SET spotifyTrackId = :trackId WHERE id = :id AND spotifyTrackId IS NULL")
    suspend fun fillTrackId(id: Int, trackId: String)

    @Query("UPDATE Song_table SET inPlaylist = :inPlaylist WHERE id IN (:ids)")
    suspend fun setInPlaylist(ids: List<Int>, inPlaylist: Boolean)

    /** Applies a [HistoryMerge.Plan] atomically: a failed or concurrent sync never leaves half a merge. */
    @Transaction
    suspend fun applySync(plan: HistoryMerge.Plan) {
        if (plan.deleteDuplicateIds.isNotEmpty()) deleteIds(plan.deleteDuplicateIds)
        plan.fillTrackIds.forEach { (id, trackId) -> fillTrackId(id, trackId) }
        if (plan.inPlaylistIds.isNotEmpty()) setInPlaylist(plan.inPlaylistIds, true)
        if (plan.notInPlaylistIds.isNotEmpty()) setInPlaylist(plan.notInPlaylistIds, false)
        if (plan.inserts.isNotEmpty()) insertAll(plan.inserts)
    }

    /** Newest first (the old list showed the table reversed). */
    @Query("SELECT * FROM Song_table ORDER BY id DESC")
    fun pagingSource(): PagingSource<Int, Song>

    @Query("SELECT * FROM Song_table WHERE id = :id")
    fun observe(id: Int): Flow<Song?>

    @Query("SELECT * FROM Song_table WHERE id = :id")
    suspend fun findById(id: Int): Song?

    /** "Fix this song": the row now points to the corrected track (which is in the playlist). */
    @Query(
        "UPDATE Song_table SET streamingSong = :streaming, spotifyTrackId = :trackId, addedByApp = :addedByApp, " +
            "infoSearch = :info, inPlaylist = 1 WHERE id = :id",
    )
    suspend fun applyCorrection(id: Int, streaming: String, trackId: String, addedByApp: Boolean, info: String?)

    @Query("SELECT COUNT(*) FROM Song_table")
    fun count(): Flow<Int>
}

/**
 * v3: a Now Playing title the user corrected, and the Spotify track it must map to. Looked up before
 * searching, so the same wrong match is not made again (also after a sync wipes the history).
 */
@Entity(tableName = "corrections")
data class Correction(
    @PrimaryKey @ColumnInfo(name = "nowPlayingTitle", collate = ColumnInfo.NOCASE) val nowPlayingTitle: String,
    @ColumnInfo(name = "trackId") val trackId: String,
    @ColumnInfo(name = "trackName") val trackName: String,
    /** Artist names joined with [ARTIST_SEPARATOR]. */
    @ColumnInfo(name = "artists") val artists: String,
    @ColumnInfo(name = "createdAt") val createdAt: Long,
) {
    val artistNames: List<String> get() = artists.split(ARTIST_SEPARATOR).filter { it.isNotEmpty() }

    companion object {
        const val ARTIST_SEPARATOR = "\u001F"
    }
}

@Dao
interface CorrectionDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun save(correction: Correction)

    /** Exact title, case-insensitive (column collation); no LIKE wildcards. */
    @Query("SELECT * FROM corrections WHERE nowPlayingTitle = :title LIMIT 1")
    suspend fun find(title: String): Correction?
}

@Database(
    entities = [Song::class, Correction::class],
    version = 4,
    exportSchema = true,
    autoMigrations = [AutoMigration(from = 1, to = 2), AutoMigration(from = 2, to = 3), AutoMigration(from = 3, to = 4)],
)
abstract class SongDatabase : RoomDatabase() {
    abstract fun songDao(): SongDao
    abstract fun correctionDao(): CorrectionDao

    companion object {
        /** Same file name as before so existing history is kept. */
        const val FILE_NAME = "Song_database"

        fun create(context: Context): SongDatabase =
            Room.databaseBuilder(context.applicationContext, SongDatabase::class.java, FILE_NAME).build()
    }
}

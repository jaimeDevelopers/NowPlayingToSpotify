package com.jaime.addtracksspotifynowplaying.data.db

import android.content.Context
import androidx.paging.PagingSource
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
 * History row. The schema MUST stay identical to the Java entity shipped in v4.x (table name,
 * column names/order, nullability): Room checks an identity hash
 * (1d6502570b17069612caed84e6f2aa3c) and would crash existing installs on any difference.
 */
@Entity(tableName = "Song_table")
data class Song(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    @ColumnInfo(name = "nowPlayingSong") val nowPlayingSong: String?,
    @ColumnInfo(name = "streamingSong") val streamingName: String?,
    @ColumnInfo(name = "date") val date: String?,
    @ColumnInfo(name = "infoSearch") val infoSearch: String?,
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

    @Query("SELECT * FROM Song_table WHERE streamingSong LIKE :streamingSong LIMIT 1")
    suspend fun findByStreaming(streamingSong: String): Song?

    /** Newest first (the old list showed the table reversed). */
    @Query("SELECT * FROM Song_table ORDER BY id DESC")
    fun pagingSource(): PagingSource<Int, Song>

    @Query("SELECT * FROM Song_table WHERE id = :id")
    fun observe(id: Int): Flow<Song?>

    @Query("SELECT COUNT(*) FROM Song_table")
    fun count(): Flow<Int>
}

@Database(entities = [Song::class], version = 1, exportSchema = true)
abstract class SongDatabase : RoomDatabase() {
    abstract fun songDao(): SongDao

    companion object {
        /** Same file name as before so existing history is kept. */
        const val FILE_NAME = "Song_database"

        fun create(context: Context): SongDatabase =
            Room.databaseBuilder(context.applicationContext, SongDatabase::class.java, FILE_NAME).build()
    }
}

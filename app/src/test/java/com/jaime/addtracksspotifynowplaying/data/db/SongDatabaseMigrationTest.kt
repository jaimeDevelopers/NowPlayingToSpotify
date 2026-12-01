package com.jaime.addtracksspotifynowplaying.data.db

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Upgrade path 1 -> 2 on a database created exactly like a v4.x / 5.x install left it (the v1 table,
 * Room's master table with the v1 identity hash, user_version 1). Room must run the auto-migration
 * (not fall back to a destructive rebuild) and keep every row.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SongDatabaseMigrationTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val name = "migration-test.db"

    @Before
    fun createVersion1Database() {
        context.deleteDatabase(name)
        val db = SQLiteDatabase.openOrCreateDatabase(context.getDatabasePath(name).apply { parentFile?.mkdirs() }, null)
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `Song_table` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`nowPlayingSong` TEXT, `streamingSong` TEXT, `date` TEXT, `infoSearch` TEXT)",
        )
        db.execSQL("CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY,identity_hash TEXT)")
        db.execSQL("INSERT OR REPLACE INTO room_master_table (id,identity_hash) VALUES(42, '1d6502570b17069612caed84e6f2aa3c')")
        db.execSQL(
            "INSERT INTO Song_table (nowPlayingSong, streamingSong, date, infoSearch) VALUES " +
                "('Song by Artist', 'Song by: Artist', '2026-01-01 10:00:00', 'My search 10: Song Artist.'), " +
                "('Not detected', 'Other by: Band', '2026-01-01T09:00:00Z', 'No searched yet by your music app')",
        )
        db.version = 1
        db.close()
    }

    @After
    fun cleanUp() {
        context.deleteDatabase(name)
    }

    @Test
    fun version1RowsSurviveTheUpgradeWithNullNewColumns() = runBlocking {
        val room = Room.databaseBuilder(context, SongDatabase::class.java, name).allowMainThreadQueries().build()
        try {
            val dao = room.songDao()
            val song = requireNotNull(dao.findByNowPlaying("Song by Artist"))
            assertEquals("Song by: Artist", song.streamingName)
            assertEquals("2026-01-01 10:00:00", song.date)
            assertEquals("My search 10: Song Artist.", song.infoSearch)
            assertNull(song.spotifyTrackId)
            assertNull(song.addedByApp) // unknown for old rows: never treated as "added by this app"
            assertEquals("Other by: Band", dao.findByNowPlaying("Not detected")?.streamingName)

            // The new columns are usable after the upgrade.
            dao.insert(Song(nowPlayingSong = "New by Artist", streamingName = "New by: Artist", date = "d", infoSearch = null, spotifyTrackId = "t1", addedByApp = true))
            val added = requireNotNull(dao.findByTrackId("t1"))
            assertEquals("New by Artist", added.nowPlayingSong)
            assertEquals(true, added.addedByApp)
        } finally {
            room.close()
        }
        val raw = SQLiteDatabase.openDatabase(context.getDatabasePath(name).path, null, SQLiteDatabase.OPEN_READONLY)
        try {
            assertEquals(2, raw.version)
            raw.rawQuery("SELECT COUNT(*) FROM Song_table", null).use { c -> c.moveToFirst(); assertEquals(3, c.getInt(0)) }
        } finally {
            raw.close()
        }
    }
}

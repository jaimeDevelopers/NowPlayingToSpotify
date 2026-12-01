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
import java.io.File

/**
 * Upgrade paths 1 -> 4, 2 -> 4 and 3 -> 4 (latest) on databases built exactly like real installs left them (the
 * tables, Room's master table with that version's identity hash, user_version). Every column of every
 * row is compared before and after: nothing may be lost or changed, new columns must be NULL, and Room
 * must run the auto-migrations (there is no destructive fallback anywhere).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SongDatabaseMigrationTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val name = "migration-test.db"
    private val v1Columns = listOf("id", "nowPlayingSong", "streamingSong", "date", "infoSearch")
    private val v2Columns = v1Columns + listOf("spotifyTrackId", "addedByApp")
    private val v4Columns = v2Columns + listOf("inPlaylist")
    private val latest = 4

    @Before
    @After
    fun clean() {
        context.deleteDatabase(name)
    }

    /** Realistic rows as 4.x / 5.1 stored them (all text columns nullable in the Java entity). */
    private val v1Rows = listOf(
        listOf(1, "Bohemian Rhapsody by Queen", "Bohemian Rhapsody by: Queen", "2026-12-01 09:41:21",
            "My search 10: Bohemian Rhapsody Queen.\n\n*Score: 1.0000 (song 1.0000, artist 1.0000)\nStream: Bohemian Rhapsody by: Queen with a popularity 89\nGoogle: Bohemian Rhapsody by Queen"),
        listOf(2, "Not detected", "The River by: Bruce Springsteen", "2026-12-01T07:09:00Z", "No searched yet by your music app"),
        listOf(3, "Glorbnak Thrumple by Zxqv Vortlemeyer", "Fail to search this song", "2026-12-01 10:50:52", "My search 10: Glorbnak Thrumple Zxqv Vortlemeyer."),
        listOf(4, "Группа крови, Кино", "Группа крови by: Kino", "2025-05-04 22:10:00", "My search 10: Группа крови Кино."),
        listOf(5, "夜に駆ける (YOASOBI)", "夜に駆ける by: YOASOBI", "2025-06-01 08:00:00", null),
        listOf(6, "100% Pure Love_ by Crystal \"Waters\" 🎶", "100% Pure Love by: Crystal Waters", "", "it's \"quoted\""),
        listOf(7, null, null, null, null),
    )

    /** Rows written after the track-ID change: every combination of track ID and added-by-app. */
    private val v2Rows = listOf(
        listOf(10, "Sympathique by Pink Martini", "Sympathique (Je ne veux pas travailler) by: Pink Martini", "2026-12-01 11:00:37", "My search 10: Sympathique Pink Martini.", "1sKpay0q1lsH8RgafNzdI1", 1),
        listOf(11, "Not detected", "Chandelier by: Sia", "2026-12-01T05:32:39Z", "No searched yet by your music app", "4VrWlk8IQxevMvERoX08iC", 0),
        listOf(12, "Song (Radio Edit) by Artist", "Song by: Artist", "2026-12-01 12:00:00", "info", "4VrWlk8IQxevMvERoX08iD", 0),
        listOf(13, "Old title by Old Artist", "Old by: Artist", "2024-01-01 00:00:00", "My search 10: Old Artist.", null, null),
        listOf(14, "Unknown by Nobody", "Fail to search this song", "2026-12-01 10:00:00", "My search 10: Unknown Nobody.", null, 0),
        listOf(15, null, null, null, null, null, null),
    )

    private fun create(version: Int, hash: String, ddl: String, columns: List<String>, rows: List<List<Any?>>) {
        val db = SQLiteDatabase.openOrCreateDatabase(context.getDatabasePath(name).apply { parentFile?.mkdirs() }, null)
        db.execSQL(ddl)
        db.execSQL("CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY,identity_hash TEXT)")
        db.execSQL("INSERT OR REPLACE INTO room_master_table (id,identity_hash) VALUES(42, '$hash')")
        val placeholders = columns.joinToString { "?" }
        rows.forEach { db.execSQL("INSERT INTO Song_table (${columns.joinToString()}) VALUES ($placeholders)", it.toTypedArray()) }
        db.version = version
        db.close()
    }

    /** Every column of every row, read with plain SQL (not through Room). */
    private fun snapshot(columns: List<String>): List<List<Any?>> {
        val db = SQLiteDatabase.openDatabase(context.getDatabasePath(name).path, null, SQLiteDatabase.OPEN_READONLY)
        try {
            return db.rawQuery("SELECT ${columns.joinToString()} FROM Song_table ORDER BY id", null).use { c ->
                buildList {
                    while (c.moveToNext()) {
                        add(columns.indices.map { i -> if (c.isNull(i)) null else if (columns[i] in listOf("id", "addedByApp", "inPlaylist")) c.getInt(i) else c.getString(i) })
                    }
                }
            }
        } finally {
            db.close()
        }
    }

    private fun scalar(sql: String): String? {
        val db = SQLiteDatabase.openDatabase(context.getDatabasePath(name).path, null, SQLiteDatabase.OPEN_READONLY)
        try {
            return db.rawQuery(sql, null).use { c -> if (c.moveToFirst() && !c.isNull(0)) c.getString(0) else null }
        } finally {
            db.close()
        }
    }

    /** Opens with the CURRENT Room database (runs the auto-migrations) and touches it. */
    private fun openWithRoom(check: suspend (SongDatabase) -> Unit = {}) = runBlocking {
        val room = Room.databaseBuilder(context, SongDatabase::class.java, name).allowMainThreadQueries().build()
        try {
            room.openHelper.writableDatabase // forces open + migration
            check(room)
        } finally {
            room.close()
        }
    }

    private fun schemaHash(version: Int): String {
        val json = File("schemas/${SongDatabase::class.java.name}/$version.json").readText()
        return requireNotNull(Regex("\"identityHash\": \"([0-9a-f]+)\"").find(json)).groupValues[1]
    }

    @Test
    fun version1ToLatestKeepsEveryRowAndValue() {
        create(
            1, "1d6502570b17069612caed84e6f2aa3c",
            "CREATE TABLE IF NOT EXISTS `Song_table` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`nowPlayingSong` TEXT, `streamingSong` TEXT, `date` TEXT, `infoSearch` TEXT)",
            v1Columns, v1Rows,
        )
        val before = snapshot(v1Columns)
        assertEquals(v1Rows, before)

        openWithRoom { room ->
            // Lookups behave as before (LIKE, case-insensitive ASCII) on migrated rows.
            assertEquals("Bohemian Rhapsody by: Queen", room.songDao().findByNowPlaying("bohemian rhapsody by queen")?.streamingName)
            assertNull(room.correctionDao().find("Bohemian Rhapsody by Queen"))
        }

        assertEquals("$latest", scalar("PRAGMA user_version"))
        assertEquals(schemaHash(latest), scalar("SELECT identity_hash FROM room_master_table WHERE id = 42"))
        assertEquals("nothing lost or changed", before, snapshot(v1Columns))
        assertEquals("new columns are NULL (unknown) on old rows", before.map { it + listOf(null, null, null) }, snapshot(v4Columns))
        assertEquals("0", scalar("SELECT COUNT(*) FROM corrections"))
    }

    @Test
    fun version2ToLatestKeepsEveryRowValueTrackIdAndAddedByAppFlag() {
        create(
            2, schemaHash(2),
            "CREATE TABLE IF NOT EXISTS `Song_table` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `nowPlayingSong` TEXT, " +
                "`streamingSong` TEXT, `date` TEXT, `infoSearch` TEXT, `spotifyTrackId` TEXT, `addedByApp` INTEGER)",
            v2Columns, v1Rows.map { it + listOf(null, null) } + v2Rows,
        )
        val before = snapshot(v2Columns)
        assertEquals(13, before.size)

        openWithRoom { room ->
            val sympathique = requireNotNull(room.songDao().findByTrackId("1sKpay0q1lsH8RgafNzdI1"))
            assertEquals(true, sympathique.addedByApp)
            assertEquals(false, room.songDao().findByTrackId("4VrWlk8IQxevMvERoX08iC")?.addedByApp)
            assertNull(room.songDao().findByNowPlaying("Old title by Old Artist")?.addedByApp)
        }

        assertEquals("$latest", scalar("PRAGMA user_version"))
        assertEquals(schemaHash(latest), scalar("SELECT identity_hash FROM room_master_table WHERE id = 42"))
        assertEquals("nothing lost or changed", before, snapshot(v2Columns))
        assertEquals("inPlaylist is NULL (unknown) until the next sync", before.map { it + listOf(null) }, snapshot(v4Columns))
        assertEquals("0", scalar("SELECT COUNT(*) FROM corrections"))
    }

    /** A schema-v3 install (with corrections) keeps every row and every correction. */
    @Test
    fun version3ToLatestKeepsRowsAndCorrections() {
        create(
            3, schemaHash(3),
            "CREATE TABLE IF NOT EXISTS `Song_table` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `nowPlayingSong` TEXT, " +
                "`streamingSong` TEXT, `date` TEXT, `infoSearch` TEXT, `spotifyTrackId` TEXT, `addedByApp` INTEGER)",
            v2Columns, v1Rows.map { it + listOf(null, null) } + v2Rows,
        )
        val db = SQLiteDatabase.openDatabase(context.getDatabasePath(name).path, null, SQLiteDatabase.OPEN_READWRITE)
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `corrections` (`nowPlayingTitle` TEXT NOT NULL COLLATE NOCASE, `trackId` TEXT NOT NULL, " +
                "`trackName` TEXT NOT NULL, `artists` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, PRIMARY KEY(`nowPlayingTitle`))",
        )
        db.execSQL("INSERT INTO corrections VALUES ('Right Song by Right Artist', 'new', 'Right Song', 'Right Artist', 1764583858000)")
        db.close()
        val before = snapshot(v2Columns)

        openWithRoom { room -> assertEquals("new", room.correctionDao().find("right song by right artist")?.trackId) }

        assertEquals("$latest", scalar("PRAGMA user_version"))
        assertEquals(schemaHash(latest), scalar("SELECT identity_hash FROM room_master_table WHERE id = 42"))
        assertEquals("nothing lost or changed", before.map { it + listOf(null) }, snapshot(v4Columns))
        assertEquals("1", scalar("SELECT COUNT(*) FROM corrections"))
    }

    @Test
    fun correctionsTableWorksAfterTheUpgrade() {
        create(
            1, "1d6502570b17069612caed84e6f2aa3c",
            "CREATE TABLE IF NOT EXISTS `Song_table` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`nowPlayingSong` TEXT, `streamingSong` TEXT, `date` TEXT, `infoSearch` TEXT)",
            v1Columns, v1Rows,
        )
        openWithRoom { room ->
            room.correctionDao().save(Correction("Song by Artist", "t9", "Right", "A${Correction.ARTIST_SEPARATOR}B", 1L))
            assertEquals(listOf("A", "B"), room.correctionDao().find("SONG BY ARTIST")?.artistNames)
            assertNull(room.correctionDao().find("Song by Artis%")) // no LIKE wildcards
        }
    }
}

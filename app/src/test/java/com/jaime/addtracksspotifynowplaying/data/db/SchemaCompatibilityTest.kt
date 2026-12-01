package com.jaime.addtracksspotifynowplaying.data.db

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Existing installs (v4.x, Java) created the database with this identity hash. If it changes,
 * Room refuses to open the old database: bump the version and add a Migration instead.
 */
class SchemaCompatibilityTest {

    private val schema = File("schemas/${SongDatabase::class.java.name}/1.json").readText()

    @Test
    fun identityHashMatchesTheShippedJavaSchema() {
        val hash = Regex("\"identityHash\": \"([0-9a-f]+)\"").find(schema)?.groupValues?.get(1)
        assertEquals("1d6502570b17069612caed84e6f2aa3c", hash)
    }

    @Test
    fun tableDefinitionIsUnchanged() {
        assertTrue(
            schema.contains(
                "CREATE TABLE IF NOT EXISTS `\${TABLE_NAME}` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                    "`nowPlayingSong` TEXT, `streamingSong` TEXT, `date` TEXT, `infoSearch` TEXT)",
            ),
        )
    }

    /** Version 4 = version 3 + one nullable column at the end of Song_table (additive only). */
    @Test
    fun version4OnlyAddsTheInPlaylistColumn() {
        val v4 = File("schemas/${SongDatabase::class.java.name}/4.json").readText()
        assertTrue(
            v4.contains(
                "CREATE TABLE IF NOT EXISTS `\${TABLE_NAME}` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                    "`nowPlayingSong` TEXT, `streamingSong` TEXT, `date` TEXT, `infoSearch` TEXT, " +
                    "`spotifyTrackId` TEXT, `addedByApp` INTEGER, `inPlaylist` INTEGER)",
            ),
        )
        assertTrue(v4.contains("PRIMARY KEY(`nowPlayingTitle`)"))
    }

    /** Version 3 = version 2 unchanged + a new `corrections` table (additive only). */
    @Test
    fun version3OnlyAddsTheCorrectionsTable() {
        val v3 = File("schemas/${SongDatabase::class.java.name}/3.json").readText()
        assertTrue(
            v3.contains(
                "CREATE TABLE IF NOT EXISTS `\${TABLE_NAME}` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                    "`nowPlayingSong` TEXT, `streamingSong` TEXT, `date` TEXT, `infoSearch` TEXT, " +
                    "`spotifyTrackId` TEXT, `addedByApp` INTEGER)",
            ),
        )
        assertTrue(v3.contains("\"tableName\": \"corrections\""))
        assertTrue(
            v3.contains(
                "CREATE TABLE IF NOT EXISTS `\${TABLE_NAME}` (`nowPlayingTitle` TEXT NOT NULL COLLATE NOCASE, " +
                    "`trackId` TEXT NOT NULL, `trackName` TEXT NOT NULL, `artists` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, " +
                    "PRIMARY KEY(`nowPlayingTitle`))",
            ),
        )
    }

    /** Version 2 = version 1 + two nullable columns at the end (additive only; see SongDatabaseMigrationTest). */
    @Test
    fun version2OnlyAddsNullableColumns() {
        val v2 = File("schemas/${SongDatabase::class.java.name}/2.json").readText()
        assertTrue(
            v2.contains(
                "CREATE TABLE IF NOT EXISTS `\${TABLE_NAME}` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                    "`nowPlayingSong` TEXT, `streamingSong` TEXT, `date` TEXT, `infoSearch` TEXT, " +
                    "`spotifyTrackId` TEXT, `addedByApp` INTEGER)",
            ),
        )
    }
}

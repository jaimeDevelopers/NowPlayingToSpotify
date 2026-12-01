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

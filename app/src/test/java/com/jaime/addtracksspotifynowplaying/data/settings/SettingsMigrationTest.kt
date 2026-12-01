package com.jaime.addtracksspotifynowplaying.data.settings

import android.content.Context
import androidx.datastore.preferences.SharedPreferencesMigration
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Users updating from 4.x must keep their playlist, login and dedup state. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SettingsMigrationTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    @After
    fun tearDown() = scope.cancel()

    private fun settings() = AppSettings(
        PreferenceDataStoreFactory.create(
            migrations = listOf(SharedPreferencesMigration(context, LEGACY_PREFS_NAME)),
            scope = scope,
        ) { tmp.root.resolve("settings.preferences_pb") },
    )

    @Test
    fun legacyPreferencesAreMigratedWithTheSameMeaning() = runBlocking {
        // Exactly what the Java app wrote (MyValues.PREFERENCES = "accounts").
        context.getSharedPreferences("accounts", Context.MODE_PRIVATE).edit()
            .putString("spotify_token", "access")
            .putString("spotify_refresh_token", "refresh")
            .putBoolean("SPOTIFY_ENABLED", true)
            .putString("playlistName", "My Pixel Finds")
            .putString("userPlaylistId", "pl1")
            .putString("userPlaylistName", "My Pixel Finds")
            .putString("userPlaylistOwner", "owner1")
            .putInt("userPlaylistTrackTotal", 42)
            .putString("last_song", "Song by Artist")
            .putString("split_util", " by ")
            .putString("PackageName", "com.google.android.as")
            .commit()

        val s = settings().current()

        assertEquals("access", s.accessToken)
        assertEquals("refresh", s.refreshToken)
        assertTrue(s.spotifyEnabled)
        assertEquals("My Pixel Finds", s.playlistName)
        assertEquals(PlaylistInfo("pl1", "My Pixel Finds", "owner1", 42), s.playlist)
        assertEquals("Song by Artist", s.lastSong)
        // PKCE migration: these tokens come from the old flow (client secret) -> one reconnect, nothing else lost.
        assertNull(s.authMethod)
        assertTrue(s.needsReconnect)
        // The migration consumed the legacy file.
        assertTrue(context.getSharedPreferences("accounts", Context.MODE_PRIVATE).all.isEmpty())
    }

    @Test
    fun freshInstallDefaults() = runBlocking {
        val s = settings().current()
        assertFalse(s.spotifyEnabled)
        assertNull(s.accessToken)
        assertNull(s.playlist)
        assertTrue(s.playlistName.endsWith(" Now Playing"))
    }

    @Test
    fun debounceIsAtomicAndCaseInsensitive() = runBlocking {
        val settings = settings()
        val isNew = { t: String, last: String? -> !t.equals(last, ignoreCase = true) }
        assertTrue(settings.markIfNewSong("Song by Artist", isNew))
        assertFalse(settings.markIfNewSong("song BY artist", isNew))
        assertTrue(settings.markIfNewSong("Other by Band", isNew))
    }
}

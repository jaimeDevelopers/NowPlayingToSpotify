package com.jaime.addtracksspotifynowplaying

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.jaime.addtracksspotifynowplaying.NowPlayingProcessor.Result
import com.jaime.addtracksspotifynowplaying.core.NotificationFilter
import com.jaime.addtracksspotifynowplaying.data.settings.AppSettings
import com.jaime.addtracksspotifynowplaying.data.spotify.FakeSongStore
import com.jaime.addtracksspotifynowplaying.data.spotify.SpotifyNetwork
import com.jaime.addtracksspotifynowplaying.data.spotify.SpotifyRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Sessions that cannot be refreshed (old flow, revoked): one reconnect, songs skipped quietly meanwhile. */
class ReconnectTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private lateinit var server: MockWebServer
    private lateinit var scope: CoroutineScope
    private lateinit var settings: AppSettings
    private lateinit var songs: FakeSongStore
    private lateinit var processor: NowPlayingProcessor
    private val asi = NotificationFilter.NOW_PLAYING_PACKAGE_30
    private val music = NotificationFilter.MUSIC_CHANNEL_ID

    @Before
    fun setUp() = runBlocking {
        server = MockWebServer().apply { start() }
        scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        val store = PreferenceDataStoreFactory.create(scope = scope) { tmp.newFile("s.preferences_pb").also { it.delete() } }
        // A session written by the old version: tokens and "enabled", but no auth-method marker.
        store.edit {
            it[stringPreferencesKey("spotify_token")] = "old-access"
            it[stringPreferencesKey("spotify_refresh_token")] = "old-refresh"
            it[booleanPreferencesKey("SPOTIFY_ENABLED")] = true
            it[stringPreferencesKey("playlistName")] = "My Pixel Finds"
        }
        settings = AppSettings(store)
        songs = FakeSongStore()
        val network = SpotifyNetwork(settings, apiBaseUrl = server.url("/"), accountsBaseUrl = server.url("/"))
        processor = NowPlayingProcessor(settings, SpotifyRepository(network.api, settings, songs), clock = { 1L })
    }

    @After
    fun tearDown() {
        server.close()
        scope.cancel()
    }

    private fun json(body: String, code: Int = 200) =
        MockResponse.Builder().code(code).addHeader("Content-Type", "application/json").body(body).build()

    @Test
    fun oldFlowSessionNeedsOneReconnectAndKeepsEverything() = runBlocking {
        val s = settings.current()
        assertTrue(s.needsReconnect)
        assertEquals("My Pixel Finds", s.playlistName)

        assertEquals(Result.NeedsReconnect, processor.onNotification(asi, music, "Song by Artist", "en"))
        assertEquals("nothing searched", 0, server.requestCount)
        assertTrue("nothing recorded", songs.rows.isEmpty())
        assertNull("debounce not consumed", settings.current().lastSong)

        // Reconnect (PKCE): tokens saved with the marker -> songs are processed again.
        settings.saveTokens("new-access", "new-refresh")
        assertFalse(settings.current().needsReconnect)
        repeat(4) { server.enqueue(json("""{"tracks":{"total":0,"items":[]}}""")) }
        assertTrue(processor.onNotification(asi, music, "Song by Artist", "en") is Result.Processed)
        assertEquals("My Pixel Finds", settings.current().playlistName)
    }

    @Test
    fun sessionThatDiesWhileSearchingSkipsTheSongWithoutRecordingIt() = runBlocking {
        settings.saveTokens("pkce-access", "pkce-refresh")
        server.enqueue(json("{}", code = 401)) // search
        server.enqueue(json("""{"error":"invalid_grant"}""", code = 400)) // refresh: revoked

        assertEquals(Result.NeedsReconnect, processor.onNotification(asi, music, "Song by Artist", "en"))
        assertTrue("no 'not found' row", songs.rows.isEmpty())
        assertNull("same song counts again after reconnecting", settings.current().lastSong)
        assertTrue(settings.current().needsReconnect)
        assertNull(settings.current().accessToken)
        assertEquals("My Pixel Finds", settings.current().playlistName)
    }

    @Test
    fun deadSessionMakesNoRequestsForEveryNotification() = runBlocking {
        repeat(10) { i -> assertEquals(Result.NeedsReconnect, processor.onNotification(asi, music, "Song $i by Artist", "en")) }
        assertEquals(0, server.requestCount)
    }
}

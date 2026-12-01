package com.jaime.addtracksspotifynowplaying

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.jaime.addtracksspotifynowplaying.NowPlayingProcessor.Result
import com.jaime.addtracksspotifynowplaying.core.RecognitionFlow.Outcome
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
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.concurrent.TimeUnit

/** The pipeline shared by the listener and the debug hook: filter -> debounce -> parse -> recognize. */
class NowPlayingProcessorTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private lateinit var server: MockWebServer
    private lateinit var scope: CoroutineScope
    private lateinit var processor: NowPlayingProcessor

    @Before
    fun setUp() = runBlocking {
        server = MockWebServer().apply { start() }
        scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        val settings = AppSettings(
            PreferenceDataStoreFactory.create(scope = scope) { tmp.root.resolve("s.preferences_pb") },
        )
        settings.saveTokens("token", null)
        val network = SpotifyNetwork(settings, apiBaseUrl = server.url("/"), accountsBaseUrl = server.url("/"), clientSecret = { "s" })
        processor = NowPlayingProcessor(settings, SpotifyRepository(network.api, settings, FakeSongStore()))
    }

    @After
    fun tearDown() {
        scope.cancel()
        server.close()
    }

    private fun emptySearch() = MockResponse.Builder()
        .addHeader("Content-Type", "application/json").body("""{"tracks":{"total":0,"items":[]}}""").build()

    @Test
    fun otherPackagesAndMissingTitlesAreIgnored() = runBlocking {
        assertEquals(Result.Ignored, processor.onNotification("com.spotify.music", "Song by Artist", "en", 36))
        assertEquals(Result.Ignored, processor.onNotification("com.google.android.as", null, "en", 36))
        assertEquals(0, server.requestCount)
    }

    @Test
    fun newTitleIsProcessedWithTheLanguageSeparatorAndRepeatsAreDebounced() = runBlocking {
        repeat(4) { server.enqueue(emptySearch()) }
        assertEquals(
            Result.Processed(Outcome.NOT_FOUND),
            processor.onNotification("com.google.android.as", "Despacito de Luis Fonsi", "es", 36),
        )
        assertEquals("Despacito Luis Fonsi", server.takeRequest(1, TimeUnit.SECONDS)?.url?.queryParameter("q"))

        val before = server.requestCount
        assertEquals(Result.Debounced, processor.onNotification("com.google.android.as", "despacito DE luis fonsi", "es", 36))
        assertEquals(before, server.requestCount)
    }

    @Test
    fun processBypassesTheDebounceButNotTheHistoryDedup() = runBlocking {
        repeat(4) { server.enqueue(emptySearch()) }
        processor.onNotification("com.google.android.as", "Song by Artist", "en", 36)
        val before = server.requestCount
        assertEquals(Result.Processed(Outcome.ALREADY_PROCESSED), processor.process("Song by Artist", "en"))
        assertEquals(before, server.requestCount)
    }
}

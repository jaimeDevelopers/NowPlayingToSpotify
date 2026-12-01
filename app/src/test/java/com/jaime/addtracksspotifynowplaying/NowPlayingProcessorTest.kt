package com.jaime.addtracksspotifynowplaying

import com.jaime.addtracksspotifynowplaying.core.NotificationFields
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.jaime.addtracksspotifynowplaying.NowPlayingProcessor.Result
import com.jaime.addtracksspotifynowplaying.core.NotificationFilter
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

private const val MUSIC = NotificationFilter.MUSIC_CHANNEL_ID

/** The pipeline shared by the listener and the debug hook: filter -> debounce -> parse -> recognize. */
class NowPlayingProcessorTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private lateinit var server: MockWebServer
    private lateinit var scope: CoroutineScope
    private lateinit var processor: NowPlayingProcessor
    private lateinit var settings: AppSettings
    private lateinit var network: SpotifyNetwork

    @Before
    fun setUp() = runBlocking {
        server = MockWebServer().apply { start() }
        scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        settings = AppSettings(
            PreferenceDataStoreFactory.create(scope = scope) { tmp.root.resolve("s.preferences_pb") },
        )
        settings.saveTokens("token", null)
        network = SpotifyNetwork(settings, apiBaseUrl = server.url("/"), accountsBaseUrl = server.url("/"), clientSecret = { "s" })
        processor = NowPlayingProcessor(settings, SpotifyRepository(network.api, settings, FakeSongStore()), clock = { 1234L })
    }

    @After
    fun tearDown() {
        scope.cancel()
        server.close()
    }

    // ---- notification formats (2026: split fields are unverified) -------------------------------

    @Test
    fun legacyNotificationWithItsHintTextSearchesTheTitle() = runBlocking {
        repeat(4) { server.enqueue(MockResponse.Builder().code(200).addHeader("Content-Type", "application/json").body("""{"tracks":{"total":0,"items":[]}}""").build()) }
        processor.onNotification("com.google.android.as", MUSIC, NotificationFields("The River by Bruce Springsteen", text = "Tap to see your song history"), "en")
        assertEquals("The River Bruce Springsteen", server.takeRequest().url.queryParameter("q"))
    }

    @Test
    fun splitFormatFromAConfirmedChannelSearchesSongAndArtist() = runBlocking {
        settings.acceptDetected("com.google.android.apps.pixel.nowplaying", "recognized_music")
        val p = NowPlayingProcessor(settings, SpotifyRepository(network.api, settings, FakeSongStore()),
            config = { runBlocking { settings.current().detection } }, clock = { 1234L })
        repeat(4) { server.enqueue(MockResponse.Builder().code(200).addHeader("Content-Type", "application/json").body("""{"tracks":{"total":0,"items":[]}}""").build()) }
        p.onNotification("com.google.android.apps.pixel.nowplaying", "recognized_music", NotificationFields("Bohemian Rhapsody", text = "Queen"), "en")
        assertEquals("Bohemian Rhapsody Queen", server.takeRequest().url.queryParameter("q"))
    }

    @Test
    fun liveCaptionAndDownloadNotificationsAreNotSongs() = runBlocking {
        assertEquals(Result.Ignored, processor.onNotification("com.google.android.as", "Captions", "Live Caption", "en"))
        assertEquals(
            Result.Ignored,
            processor.onNotification("com.google.android.as", "aiai_superpacks_channel_id", "Downloading", "en"),
        )
        assertEquals(0, server.requestCount)
        assertEquals(null, settings.current().nowPlayingSeenAt)
    }

    @Test
    fun nowPlayingNotificationIsRecordedAsSeenEvenWithoutTitle() = runBlocking {
        assertEquals(Result.Ignored, processor.onNotification("com.google.intelligence.sense", MUSIC, null, "en"))
        assertEquals(1234L, settings.current().nowPlayingSeenAt)
    }

    @Test
    fun unknownChannelOfAcceptedPackageIsRememberedOnceForTheHint() = runBlocking {
        assertEquals(true, processor.needsWork("com.google.android.as", "new_music_channel"))
        assertEquals(Result.Ignored, processor.onNotification("com.google.android.as", "new_music_channel", "Song by Artist", "en"))
        assertEquals(setOf("new_music_channel"), settings.current().unmatchedChannels)
        assertEquals(1234L, settings.current().unmatchedSince)
        // Second time: rejected synchronously, no work at all.
        assertEquals(false, processor.needsWork("com.google.android.as", "new_music_channel"))
        // Known non-music channels never count.
        assertEquals(false, processor.needsWork("com.google.android.as", "Captions"))
        assertEquals(0, server.requestCount)
    }

    @Test
    fun matchingNotificationClearsTheHint() = runBlocking {
        processor.onNotification("com.google.android.as", "new_music_channel", "x", "en")
        processor.onNotification("com.google.android.as", MUSIC, null, "en")
        assertEquals(emptySet<String>(), settings.current().unmatchedChannels)
    }

    @Test
    fun userConfiguredChannelIsProcessed() = runBlocking {
        settings.acceptDetected("com.oem.nowplaying", "oem_songs")
        val custom = NowPlayingProcessor(
            settings,
            SpotifyRepository(network.api, settings, FakeSongStore()),
            config = { kotlinx.coroutines.runBlocking { settings.current().detection } },
            clock = { 1234L },
        )
        repeat(4) { server.enqueue(emptySearch()) }
        assertEquals(Result.Processed(Outcome.NOT_FOUND), custom.onNotification("com.oem.nowplaying", "oem_songs", "Song by Artist", "en"))
    }

    @Test
    fun seenTimestampIsWrittenAtMostHourly() = runBlocking {
        var now = 1_000L
        val p = NowPlayingProcessor(settings, SpotifyRepository(network.api, settings, FakeSongStore()), clock = { now })
        p.onNotification("com.google.android.as", MUSIC, null, "en")
        assertEquals(1_000L, settings.current().nowPlayingSeenAt)
        now += 30 * 60 * 1000L
        p.onNotification("com.google.android.as", MUSIC, null, "en")
        assertEquals(1_000L, settings.current().nowPlayingSeenAt)
        now += 31 * 60 * 1000L
        p.onNotification("com.google.android.as", MUSIC, null, "en")
        assertEquals(now, settings.current().nowPlayingSeenAt)
    }

    private fun emptySearch() = MockResponse.Builder()
        .addHeader("Content-Type", "application/json").body("""{"tracks":{"total":0,"items":[]}}""").build()

    @Test
    fun otherPackagesAndMissingTitlesAreIgnored() = runBlocking {
        assertEquals(Result.Ignored, processor.onNotification("com.spotify.music", MUSIC, "Song by Artist", "en"))
        assertEquals(Result.Ignored, processor.onNotification("com.google.android.as", MUSIC, null, "en"))
        assertEquals(0, server.requestCount)
    }

    @Test
    fun newTitleIsProcessedWithTheLanguageSeparatorAndRepeatsAreDebounced() = runBlocking {
        repeat(4) { server.enqueue(emptySearch()) }
        assertEquals(
            Result.Processed(Outcome.NOT_FOUND),
            processor.onNotification("com.google.android.as", MUSIC, "Despacito de Luis Fonsi", "es"),
        )
        assertEquals("Despacito Luis Fonsi", server.takeRequest(1, TimeUnit.SECONDS)?.url?.queryParameter("q"))

        val before = server.requestCount
        assertEquals(Result.Debounced, processor.onNotification("com.google.android.as", MUSIC, "despacito DE luis fonsi", "es"))
        assertEquals(before, server.requestCount)
    }

    @Test
    fun processBypassesTheDebounceButNotTheHistoryDedup() = runBlocking {
        repeat(4) { server.enqueue(emptySearch()) }
        processor.onNotification("com.google.android.as", MUSIC, "Song by Artist", "en")
        val before = server.requestCount
        assertEquals(Result.Processed(Outcome.ALREADY_PROCESSED), processor.process("Song by Artist", "en"))
        assertEquals(before, server.requestCount)
    }
}

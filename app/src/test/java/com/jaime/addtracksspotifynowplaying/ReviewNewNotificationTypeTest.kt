package com.jaime.addtracksspotifynowplaying

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.jaime.addtracksspotifynowplaying.NowPlayingProcessor.Result
import com.jaime.addtracksspotifynowplaying.core.NotificationFields
import com.jaime.addtracksspotifynowplaying.core.NotificationFilter
import com.jaime.addtracksspotifynowplaying.core.NotificationMeta
import com.jaime.addtracksspotifynowplaying.core.NotificationTypes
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

/**
 * A notification from an accepted Now Playing package on an unknown channel is not dropped silently:
 * it is recorded (masked) for an immediate review, and one tap makes it a song source.
 */
class ReviewNewNotificationTypeTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private lateinit var server: MockWebServer
    private lateinit var scope: CoroutineScope
    private lateinit var settings: AppSettings
    private lateinit var processor: NowPlayingProcessor
    private val app = NotificationFilter.NOW_PLAYING_APP_PACKAGE
    private val song = NotificationFields("Bohemian Rhapsody", text = "Queen")

    @Before
    fun setUp() = runBlocking {
        server = MockWebServer().apply { start() }
        scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        settings = AppSettings(PreferenceDataStoreFactory.create(scope = scope) { tmp.newFile("s.preferences_pb").also { it.delete() } })
        settings.saveTokens("token", null)
        val network = SpotifyNetwork(settings, apiBaseUrl = server.url("/"), accountsBaseUrl = server.url("/"), clientSecret = { "s" })
        processor = NowPlayingProcessor(
            settings, SpotifyRepository(network.api, settings, FakeSongStore()),
            config = { runBlocking { settings.current().detection } }, clock = { 5000L },
        )
    }

    @After
    fun tearDown() {
        server.close()
        scope.cancel()
    }

    private fun emptySearches() = repeat(4) {
        server.enqueue(MockResponse.Builder().code(200).addHeader("Content-Type", "application/json").body("""{"tracks":{"total":0,"items":[]}}""").build())
    }

    @Test
    fun unknownChannelIsRecordedMaskedForReviewAndNotProcessed() = runBlocking {
        assertEquals(Result.Ignored, processor.onNotification(app, "recognized_music", song, "en", NotificationMeta("transport")))

        assertEquals(0, server.requestCount) // nothing searched, nothing added
        val c = settings.current().reviewCandidates.single()
        assertEquals(app, c.packageName)
        assertEquals("recognized_music", c.channelId)
        assertEquals("transport", c.category)
        assertEquals(mapOf("title" to "B••••••• R•••••••", "text" to "Q••••"), c.maskedFields)
        assertFalse("the song must not be stored in clear", settings.current().reviewCandidates.toString().contains("Rhapsody"))
        assertEquals("$app / recognized_music (unknown channel, waiting for review)", settings.current().lastRejected)
        assertEquals(5000L, c.firstSeenAt) // shown right away: no grace period
    }

    @Test
    fun oneTapConfirmationMakesItASongSource() = runBlocking {
        processor.onNotification(app, "recognized_music", song, "en")
        settings.acceptReviewCandidate(settings.current().reviewCandidates.single())

        assertTrue(settings.current().reviewCandidates.isEmpty())
        assertTrue(settings.current().detection.matches(app, "recognized_music"))
        emptySearches()
        // A fresh processor (as after a restart) now processes the split format.
        val p = NowPlayingProcessor(
            settings, SpotifyRepository(SpotifyNetwork(settings, apiBaseUrl = server.url("/"), accountsBaseUrl = server.url("/"), clientSecret = { "s" }).api, settings, FakeSongStore()),
            config = { runBlocking { settings.current().detection } },
        )
        assertTrue(p.onNotification(app, "recognized_music", song, "en") is Result.Processed)
        assertEquals("Bohemian Rhapsody Queen", server.takeRequest().url.queryParameter("q"))
        assertEquals("$app / recognized_music (SPLIT_FIELDS/text)", settings.current().lastMatch)
    }

    @Test
    fun notASongIsNeverAskedAgain() = runBlocking {
        processor.onNotification(app, "recognized_music", song, "en")
        settings.dismissReviewCandidate(settings.current().reviewCandidates.single())
        assertTrue(settings.current().reviewCandidates.isEmpty())
        settings.addReviewCandidate(com.jaime.addtracksspotifynowplaying.core.ReviewCandidate(app, "recognized_music"))
        assertTrue(settings.current().reviewCandidates.isEmpty())
    }

    @Test
    fun theSameTypeIsListedOnce() = runBlocking {
        processor.onNotification(app, "recognized_music", song, "en")
        processor.onNotification(app, "recognized_music", NotificationFields("Other", text = "Song"), "en")
        assertEquals(1, settings.current().reviewCandidates.size)
    }

    @Test
    fun liveCaptionDownloadsUpdatesAndPromosAreStillIgnored() = runBlocking {
        val asi = NotificationFilter.NOW_PLAYING_PACKAGE_30
        processor.onNotification(asi, "Captions", NotificationFields("Live Caption"), "en")
        processor.onNotification(asi, "aiai_superpacks_channel_id", NotificationFields("Downloading"), "en")
        processor.onNotification(app, "app_update_channel", NotificationFields("Update available"), "en")
        processor.onNotification(app, "general", NotificationFields("Try the new history"), "en", NotificationMeta("promo"))
        processor.onNotification(app, "sync", NotificationFields("Syncing"), "en", NotificationMeta(ongoing = true))
        assertTrue(settings.current().reviewCandidates.isEmpty())
        assertEquals(0, server.requestCount)
    }

    @Test
    fun otherAppsNeverReachTheReview() = runBlocking {
        assertEquals(Result.Ignored, processor.onNotification("com.whatsapp", "messages", song, "en"))
        assertTrue(settings.current().reviewCandidates.isEmpty())
        assertNull(settings.current().lastRejected)
    }

    @Test
    fun ignorePolicy() {
        val none = NotificationMeta()
        assertEquals("known non-song channel", NotificationTypes.ignoreReason("Captions", none))
        assertEquals("known non-song channel", NotificationTypes.ignoreReason("aiai_superpacks_channel_id", none))
        assertEquals("download/update/promo channel", NotificationTypes.ignoreReason("model_DOWNLOADS", none))
        assertEquals("download/update/promo channel", NotificationTypes.ignoreReason("upgrade_prompt", none))
        assertEquals("category promo", NotificationTypes.ignoreReason("general", NotificationMeta("promo")))
        assertEquals("category progress", NotificationTypes.ignoreReason("general", NotificationMeta("progress")))
        assertEquals("ongoing", NotificationTypes.ignoreReason("general", NotificationMeta(ongoing = true)))
        assertNull(NotificationTypes.ignoreReason("recognized_music", NotificationMeta("transport")))
        assertNull(NotificationTypes.ignoreReason("com.google.intelligence.sense.ambientmusic.MusicNotificationChannel", NotificationMeta("transport")))
    }
}

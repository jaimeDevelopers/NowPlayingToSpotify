package com.jaime.addtracksspotifynowplaying.core

import com.jaime.addtracksspotifynowplaying.NotificationDetector
import com.jaime.addtracksspotifynowplaying.data.spotify.SpotifyConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** "Report this type" (Detect): structure and ids only, every text masked. */
class DetectionReportTest {

    private val scope = CoroutineScope(Dispatchers.Unconfined)

    @After
    fun tearDown() = scope.cancel()

    private fun reportFor(fields: NotificationFields): String {
        val detector = NotificationDetector(scope, clock = { 0L })
        detector.start(DetectionConfig.DEFAULT, durationMs = 60_000)
        detector.record("com.google.android.apps.pixel.nowplaying", "recognized_music", "transport", fields.title, fields)
        val c = (detector.state.value as NotificationDetector.State.Listening).candidates.single()
        return DetectionReport.build(
            DetectionReport.Input(
                c.packageName, c.channelId, c.category, c.maskedFields, c.count, c.accepted,
                "5.1.0 (50)", "16", 36, "Google Pixel 9", "en-US", "2026.08.27.1 (1)", "C.6 (2)",
                lastMatch = null, lastRejected = "com.google.android.apps.pixel.nowplaying / recognized_music (unknown channel, waiting for review)",
            ),
        )
    }

    @Test
    fun structureIsReportedWithMaskedValues() {
        val r = reportFor(NotificationFields("Bohemian Rhapsody", text = "Queen", subText = "Now Playing", bigText = "Queen\nA Night at the Opera"))
        listOf(
            "Package: com.google.android.apps.pixel.nowplaying",
            "Channel: recognized_music",
            "Category: transport",
            "  title: B••••••• R•••••••",
            "  text: Q••••",
            "  subText: N•• P••••••",
            "Now Playing app: 2026.08.27.1 (1)",
            "Android System Intelligence: C.6 (2)",
            "Android: 16 (API 36), Google Pixel 9, en-US",
        ).forEach { assertTrue("missing \"$it\" in:\n$r", r.contains(it)) }
    }

    @Test
    fun noTextInClearAndNoSecrets() {
        val words = listOf("SentinelSong", "SentinelArtist", "SentinelAlbum", "SentinelHint")
        val r = reportFor(NotificationFields("SentinelSong Title", text = "SentinelArtist", subText = "SentinelHint", bigText = "SentinelArtist\nSentinelAlbum"))
        words.forEach { assertFalse("leaks $it:\n$r", r.contains(it)) }
        assertFalse(r.contains(SpotifyConfig.CLIENT_ID))
        if (SpotifyConfig.clientSecret.isNotBlank()) assertFalse(r.contains(SpotifyConfig.clientSecret))
    }
}

package com.jaime.addtracksspotifynowplaying.core

import com.jaime.addtracksspotifynowplaying.data.settings.Settings
import com.jaime.addtracksspotifynowplaying.data.settings.UNMATCHED_GRACE_MS
import com.jaime.addtracksspotifynowplaying.data.settings.channelsToSuggest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DiagnosticsAndHintsTest {

    private fun settings(
        unmatched: Set<String> = emptySet(),
        since: Long? = null,
        seen: Long? = null,
        dismissed: Set<String> = emptySet(),
    ) = Settings(
        spotifyEnabled = true, playlistName = "My secret playlist", accessToken = "SECRET-ACCESS",
        refreshToken = "SECRET-REFRESH", playlist = null, lastSong = "Private Song by Someone",
        nowPlayingSeenAt = seen, batteryHintDismissed = false, detection = DetectionConfig.DEFAULT,
        unmatchedChannels = unmatched, unmatchedSince = since, unmatchedDismissed = dismissed, lastSyncAt = null,
    )

    // ---- "Now Playing found on a different channel" ----

    @Test
    fun noHintBeforeTheGracePeriod() {
        val s = settings(unmatched = setOf("x"), since = 1_000)
        assertTrue(s.channelsToSuggest(1_000 + UNMATCHED_GRACE_MS - 1).isEmpty())
        assertEquals(setOf("x"), s.channelsToSuggest(1_000 + UNMATCHED_GRACE_MS))
    }

    @Test
    fun noHintWhenSongsMatchedSinceThen() {
        val s = settings(unmatched = setOf("x"), since = 1_000, seen = 2_000)
        assertTrue(s.channelsToSuggest(10 * UNMATCHED_GRACE_MS).isEmpty())
    }

    @Test
    fun dismissedChannelsAreNotSuggestedAgain() {
        val s = settings(unmatched = setOf("x", "y"), since = 0, dismissed = setOf("x"))
        assertEquals(setOf("y"), s.channelsToSuggest(UNMATCHED_GRACE_MS))
    }

    // ---- diagnostics privacy ----

    @Test
    fun diagnosticsContainNoPersonalData() {
        val report = Diagnostics.build(
            DiagnosticsInput(
                appVersion = "5.1.0 (50)", buildType = "release", androidRelease = "12", sdkInt = 31,
                device = "Google Pixel 3", language = "es", listenerAllowed = true, listenerBound = true,
                nowPlayingProviderInstalled = true, nowPlayingLikely = true, nowPlayingSeenMinutesAgo = 5,
                detection = DetectionConfig.DEFAULT, unmatchedChannels = 0, spotifyConnected = true,
                playlistLinked = true, playlistTracks = 42, lastSyncMinutesAgo = 120, historySize = 40,
                batteryOptimized = true, online = true,
            ),
        )
        // The input type has no field for these, so they cannot leak; assert the output too.
        listOf("SECRET", "My secret playlist", "Private Song").forEach { assertFalse(report.contains(it)) }
        assertTrue(report.contains("API 31"))
        assertTrue(report.contains("Detection: default"))
        assertTrue(report.contains("last seen=5m ago"))
        assertTrue(report.contains("last sync=2h ago"))
        assertTrue(report.contains("tracks=42"))
    }

    @Test
    fun diagnosticsShowCustomRulesAndNever() {
        val report = Diagnostics.build(
            DiagnosticsInput(
                "5.1.0 (50)", "debug", "8.0.0", 26, "Google Pixel 2", "en", false, false, false, false, null,
                DetectionConfig(setOf("com.oem.np"), emptySet()), 2, false, false, null, null, 0, false, false,
            ),
        )
        assertTrue(report.contains("Detection: custom"))
        assertTrue(report.contains("channels=any"))
        assertTrue(report.contains("last seen=never"))
        assertTrue(report.contains("unmatched channels seen=2"))
    }
}

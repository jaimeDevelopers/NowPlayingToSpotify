package com.jaime.addtracksspotifynowplaying.data.report

import com.jaime.addtracksspotifynowplaying.core.DetectionConfig
import com.jaime.addtracksspotifynowplaying.core.RecognitionFlow
import com.jaime.addtracksspotifynowplaying.core.WrongSongReport
import com.jaime.addtracksspotifynowplaying.core.WrongSongReport.Reason
import com.jaime.addtracksspotifynowplaying.core.WrongSongReport.Status
import com.jaime.addtracksspotifynowplaying.data.db.Song
import com.jaime.addtracksspotifynowplaying.data.settings.PlaylistInfo
import com.jaime.addtracksspotifynowplaying.data.settings.Settings
import com.jaime.addtracksspotifynowplaying.data.spotify.FakeSongStore
import com.jaime.addtracksspotifynowplaying.data.spotify.SpotifyConfig
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class WrongSongReportTest {

    // ---- a store full of sentinel secrets ---------------------------------------------------------

    private val sentinels = mapOf(
        "access token" to "SENTINEL-ACCESS-TOKEN-BQx7",
        "refresh token" to "SENTINEL-REFRESH-TOKEN-AQy8",
        "playlist id" to "SENTINEL-PLAYLIST-ID-37i9",
        "playlist name" to "SENTINEL Playlist Name",
        "playlist owner" to "SENTINEL-OWNER-USER-ID",
        "playlist name setting" to "SENTINEL Playlist Setting",
        "last song" to "SENTINEL Last Song by Someone",
        "account name" to "SENTINEL Account Display Name",
        "other history title" to "SENTINEL Other Title by Other Artist",
        "other history track" to "SENTINEL Other Track by: Other Artist",
        "other history track id" to "SENTINEL-OTHER-TRACK-ID",
        "unlisted search-info line" to "SENTINEL candidate line",
        "pending review candidate text" to "SENTINEL Review Song Text",
    )

    private val settings = Settings(
        spotifyEnabled = true,
        playlistName = sentinels.getValue("playlist name setting"),
        accessToken = sentinels.getValue("access token"),
        refreshToken = sentinels.getValue("refresh token"),
        playlist = PlaylistInfo(
            sentinels.getValue("playlist id"), sentinels.getValue("playlist name"), sentinels.getValue("playlist owner"), 12,
        ),
        lastSong = sentinels.getValue("last song"),
        nowPlayingSeenAt = 1L,
        batteryHintDismissed = false,
        detection = DetectionConfig.DEFAULT,
        unmatchedChannels = emptySet(),
        unmatchedSince = null,
        unmatchedDismissed = emptySet(),
        lastSyncAt = 2L,
        reviewCandidates = listOf(
            com.jaime.addtracksspotifynowplaying.core.ReviewCandidate(
                "com.google.android.apps.pixel.nowplaying", "recognized_music", "transport",
                mapOf("title" to sentinels.getValue("pending review candidate text")), 1L,
            ),
        ),
        lastMatch = "com.google.android.as / com.google.intelligence.sense.ambientmusic.MusicNotificationChannel (TITLE_WITH_SEPARATOR)",
        lastRejected = "com.google.android.apps.pixel.nowplaying / recognized_music (unknown channel, waiting for review)",
    )

    private val device = DeviceFacts("5.1.0", 50, "12", 31, "Google Pixel 3", Locale.US, nowPlayingAppVersion = null, asiVersion = "C.6 (1234)")

    private val reported = Song(
        id = 2,
        nowPlayingSong = "Bohemian Rhapsody by Queen",
        streamingName = "Bohemian Rhapsody by: Queen",
        date = "2026-12-01 09:41:21",
        infoSearch = "My search 10: Bohemian Rhapsody Queen.\n\n*Score: 1.0000 (song 1.0000, artist 1.0000)\n" +
            "Stream: ${sentinels.getValue("unlisted search-info line")} with a popularity 89\nGoogle: Bohemian Rhapsody by Queen",
        spotifyTrackId = "2JiDi0qAXsPwhPqA2qaKGt",
        addedByApp = true,
    )

    private val store = FakeSongStore().apply {
        rows += Song(1, sentinels.getValue("other history title"), sentinels.getValue("other history track"), "d", "i", sentinels.getValue("other history track id"), true)
        rows += reported
        rows += Song(3, RecognitionFlow.NOT_DETECTED, "Synced by: Band", "d", RecognitionFlow.SYNCED_INFO, "t3", false)
    }

    private fun report(song: Song?, reason: Reason = Reason.DIFFERENT_SONG, comment: String? = null) =
        WrongSongReport.build(ReportSources.input(song, settings, device, reason, comment, sentinels.getValue("account name")))

    @Test
    fun noSecretOrOtherHistoryEverAppears() = runBlocking {
        val texts = buildList {
            // Every reason, for every row of the store, plus the report not tied to a song.
            for (reason in Reason.entries) {
                store.rows.filter { it.id != 1 }.forEach { add(report(it, reason)) }
                add(report(null, reason))
            }
        }
        val forbidden = sentinels + mapOf("client id" to SpotifyConfig.CLIENT_ID, "client secret" to SpotifyConfig.clientSecret)
        for (text in texts) {
            for ((what, value) in forbidden) {
                if (value.isBlank()) continue
                assertFalse("report leaks the $what:\n$text", text.contains(value, ignoreCase = true))
            }
        }
    }

    @Test
    fun secretsPastedIntoTheCommentAreRedacted() {
        val pasted = "my token is ${sentinels.getValue("access token")} and playlist ${sentinels.getValue("playlist name")}, " +
            "account ${sentinels.getValue("account name")} id ${SpotifyConfig.CLIENT_ID}"
        val text = report(reported, Reason.OTHER, pasted)
        assertTrue(text, text.contains("Comment: my token is [redacted] and playlist [redacted], account [redacted] id [redacted]"))
    }

    @Test
    fun commentIsLimitedTo300Characters() {
        val input = ReportSources.input(reported, settings, device, Reason.OTHER, "x".repeat(1000), null)
        assertEquals(WrongSongReport.MAX_COMMENT, input.comment?.length)
        assertEquals(null, ReportSources.input(reported, settings, device, Reason.OTHER, "   ", null).comment)
    }

    @Test
    fun reportContainsTheAllowlistedFields() {
        val text = report(reported, Reason.WRONG_VERSION, "It was the live version")
        val expected = listOf(
            "Reason: wrong_version",
            "Comment: It was the live version",
            "Now Playing title: Bohemian Rhapsody by Queen",
            "Chosen track: Bohemian Rhapsody — Queen",
            "Track ID: 2JiDi0qAXsPwhPqA2qaKGt",
            "Status: added by this app",
            "Matcher: SongMatcher v2",
            "  *Score: 1.0000 (song 1.0000, artist 1.0000)",
            "Searches:\n  Bohemian Rhapsody Queen",
            "App: 5.1.0 (50)",
            "Android: 12 (API 31), Google Pixel 3, en-US",
            "Now Playing rules: packages=com.google.android.apps.pixel.nowplaying, com.google.android.as, com.google.intelligence.sense; " +
                "channels=com.google.intelligence.sense.ambientmusic.MusicNotificationChannel",
            "Now Playing app: not installed; Android System Intelligence: C.6 (1234)",
            "Last matched: com.google.android.as / com.google.intelligence.sense.ambientmusic.MusicNotificationChannel (TITLE_WITH_SEPARATOR)",
            "Last rejected: com.google.android.apps.pixel.nowplaying / recognized_music (unknown channel, waiting for review)",
        )
        expected.forEach { assertTrue("missing \"$it\" in:\n$text", text.contains(it)) }
    }

    @Test
    fun everyReasonHasItsOwnStableCode() {
        assertEquals(
            listOf("different_song", "wrong_version", "not_found", "added_twice", "other"),
            Reason.entries.map { it.code },
        )
        Reason.entries.forEach { assertTrue(report(reported, it).contains("Reason: ${it.code}")) }
    }

    @Test
    fun statusMapping() {
        assertEquals(Status.ADDED, ReportSources.status(reported))
        assertEquals(Status.ALREADY_IN_PLAYLIST, ReportSources.status(reported.copy(addedByApp = false)))
        assertEquals(Status.UNKNOWN, ReportSources.status(reported.copy(addedByApp = null)))
        assertEquals(Status.NOT_FOUND, ReportSources.status(reported.copy(streamingName = RecognitionFlow.SEARCH_FAILED, addedByApp = false)))
        assertEquals(Status.ALREADY_IN_PLAYLIST, ReportSources.status(store.rows[2]))
        assertEquals(Status.NO_SONG, ReportSources.status(null))
    }

    @Test
    fun notFoundSongHasNoChosenTrack() {
        val text = report(reported.copy(streamingName = RecognitionFlow.SEARCH_FAILED, spotifyTrackId = null, addedByApp = false), Reason.NOT_FOUND)
        assertTrue(text, text.contains("Chosen track: none"))
        assertTrue(text.contains("Status: not found"))
    }

    @Test
    fun legacyRowsShowTheOldMatcherAndNoTrackId() {
        val old = reported.copy(
            infoSearch = "My search 10: Bohemian Rhapsody Queen.\n\n*The JaroWinklerDistance: 1.0000\nStream: x\nGoogle: y",
            spotifyTrackId = null,
            addedByApp = null,
        )
        val text = report(old)
        assertTrue(text, text.contains("Matcher: TrackMatcher v1"))
        assertTrue(text.contains("  *The JaroWinklerDistance: 1.0000"))
        assertTrue(text.contains("Track ID: unknown (entry from before 5.1)"))
    }

    @Test
    fun reportNotTiedToASongHasNoSongFieldsAndNoEvaluationCase() {
        val text = report(null, Reason.NOT_FOUND, "Songs from my car are never found")
        assertTrue(text.contains("Now Playing title: -"))
        assertTrue(text.contains("Status: not tied to a song"))
        assertFalse(text.contains("Evaluation case"))
    }

    @Test
    fun evaluationCaseIsInTheEvaluationSetFormat() {
        val text = report(reported, Reason.DIFFERENT_SONG)
        val json = text.substringAfter("Evaluation case").substringAfter('\n').trim()
        val case = Json.parseToJsonElement(json).jsonObject
        assertEquals("report_bohemian_rhapsody_by_queen", case.getValue("id").jsonPrimitive.content)
        assertEquals("en", case.getValue("lang").jsonPrimitive.content)
        assertEquals("Bohemian Rhapsody by Queen", case.getValue("title").jsonPrimitive.content)
        assertEquals("report:different_song", case.getValue("cat").jsonPrimitive.content)
        val expect = case.getValue("expect").jsonObject
        assertEquals("TODO", expect.getValue("artist").jsonPrimitive.content)
        assertEquals("2JiDi0qAXsPwhPqA2qaKGt", case.getValue("reported").jsonObject.getValue("trackId").jsonPrimitive.content)
    }

    @Test
    fun subjectHasTheVersion() {
        assertEquals("Wrong song report - v5.1.0", WrongSongReport.subject("5.1.0"))
    }
}

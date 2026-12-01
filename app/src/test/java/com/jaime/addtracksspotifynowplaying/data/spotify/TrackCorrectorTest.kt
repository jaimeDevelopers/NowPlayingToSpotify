package com.jaime.addtracksspotifynowplaying.data.spotify

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.jaime.addtracksspotifynowplaying.core.RecognitionFlow
import com.jaime.addtracksspotifynowplaying.core.RecognitionFlow.Outcome
import com.jaime.addtracksspotifynowplaying.data.db.Song
import com.jaime.addtracksspotifynowplaying.data.settings.AppSettings
import com.jaime.addtracksspotifynowplaying.data.settings.PlaylistInfo
import com.jaime.addtracksspotifynowplaying.data.spotify.TrackCorrector.Removal
import com.jaime.addtracksspotifynowplaying.data.spotify.TrackCorrector.Result
import com.jaime.addtracksspotifynowplaying.data.spotify.TrackCorrector.Step
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.Date
import java.util.concurrent.TimeUnit

/** "Fix this song" against a fake Spotify (MockWebServer): add, remove-only-if-ours, dedup, errors. */
class TrackCorrectorTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private lateinit var server: MockWebServer
    private lateinit var scope: CoroutineScope
    private lateinit var settings: AppSettings
    private lateinit var songs: FakeSongStore
    private lateinit var corrector: TrackCorrector
    private lateinit var repo: SpotifyRepository

    private val picked = SpotifyTrack(id = "new", name = "Right Song", artists = listOf(SpotifyArtist("Right Artist")), type = "track")

    @Before
    fun setUp() = runBlocking {
        server = MockWebServer().apply { start() }
        scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        settings = AppSettings(PreferenceDataStoreFactory.create(scope = scope) { tmp.newFile("s.preferences_pb").also { it.delete() } })
        settings.saveTokens("token", "refresh")
        settings.savePlaylist(PlaylistInfo("pl", "List", "me", 2))
        songs = FakeSongStore()
        val network = SpotifyNetwork(
            settings, apiBaseUrl = server.url("/"), accountsBaseUrl = server.url("/"), clientSecret = { "s" },
        )
        corrector = TrackCorrector(network.api, settings, songs, clock = { Date(0) })
        repo = SpotifyRepository(network.api, settings, songs, clock = { Date(0) })
    }

    @After
    fun tearDown() {
        server.close()
        scope.cancel()
    }

    private fun json(body: String, code: Int = 200) =
        MockResponse.Builder().code(code).addHeader("Content-Type", "application/json").body(body).build()

    private fun take(): RecordedRequest = requireNotNull(server.takeRequest(1, TimeUnit.SECONDS))

    private fun entry(id: String, addedBy: String = "me") =
        """{"added_at":"2026-12-01T09:41:30Z","added_by":{"id":"$addedBy"},"item":{"id":"$id","name":"N$id","type":"track","artists":[{"name":"A"}]}}"""

    private fun playlist(vararg entries: String) = json("""{"total":${entries.size},"items":[${entries.joinToString(",")}]}""")

    private fun row(addedByApp: Boolean?, trackId: String? = "old", streaming: String = "Wrong Song by: Wrong Artist") = Song(
        id = 1, nowPlayingSong = "Right Song by Right Artist", streamingName = streaming, date = "2026-12-01 10:41:21",
        infoSearch = "My search 10: Right Song Right Artist.", spotifyTrackId = trackId, addedByApp = addedByApp,
    ).also { songs.rows += it }

    private fun enqueueReads(vararg entries: String) {
        server.enqueue(json("""{"id":"me","display_name":"Me"}"""))
        server.enqueue(playlist(*entries))
    }

    // ---- removal rules --------------------------------------------------------------------------

    @Test
    fun ourSingleCopyIsReplaced() = runBlocking {
        row(addedByApp = true)
        enqueueReads(entry("other"), entry("old"))
        server.enqueue(json("""{"snapshot_id":"s1"}""", code = 201)) // add
        server.enqueue(json("""{"snapshot_id":"s1"}""")) // snapshot
        server.enqueue(json("""{"snapshot_id":"s2"}""")) // remove

        val result = corrector.correct(1, picked)

        assertEquals(Result.Done(true, Removal.REMOVED, "Right Song by: Right Artist", "Wrong Song by: Wrong Artist"), result)
        assertEquals("/v1/me", take().url.encodedPath)
        assertEquals("/v1/playlists/pl/items", take().url.encodedPath)
        val add = take()
        assertEquals("POST", add.method)
        assertEquals("""{"uris":["spotify:track:new"]}""", add.body!!.utf8())
        val snap = take()
        assertEquals("GET", snap.method)
        assertEquals("snapshot_id", snap.url.queryParameter("fields"))
        val delete = take()
        assertEquals("DELETE", delete.method)
        assertEquals("/v1/playlists/pl/items", delete.url.encodedPath)
        assertEquals("""{"items":[{"uri":"spotify:track:old"}],"snapshot_id":"s1"}""", delete.body!!.utf8())
        // Add happens before remove.
        assertEquals(5, server.requestCount)

        val updated = songs.rows.single()
        assertEquals("Right Song by: Right Artist", updated.streamingName)
        assertEquals("new", updated.spotifyTrackId)
        assertEquals(true, updated.addedByApp)
        assertTrue(updated.infoSearch!!.contains("Corrected by you on"))
        assertEquals("new", songs.corrections.single().trackId)
        assertEquals("Right Song by Right Artist", songs.corrections.single().nowPlayingTitle)
    }

    /** Correction with an old track the app must NOT remove on its own: no DELETE may be sent. */
    private fun correctWithoutDelete(addedByApp: Boolean?, trackId: String?, vararg entries: String): Result.Done = runBlocking {
        row(addedByApp, trackId)
        enqueueReads(*entries)
        server.enqueue(json("""{"snapshot_id":"s1"}""", code = 201)) // add
        val result = corrector.correct(1, picked) as Result.Done
        assertTrue(result.added)
        repeat(3) { take() } // me, items, add
        assertEquals("no DELETE may be sent without confirmation", 3, server.requestCount)
        result
    }

    @Test
    fun syncedRowsAskBeforeRemoving() {
        val r = correctWithoutDelete(false, "old", entry("old"))
        assertEquals(Removal.NEEDS_CONFIRMATION, r.removal)
        assertEquals(TrackCorrector.Unverified(TrackCorrector.Unproven.NOT_ADDED_BY_APP, "old", "Wrong Song by: Wrong Artist"), r.unverified)
    }

    @Test
    fun rowsWithoutTrackIdAreFoundByNameAndAskBeforeRemoving() {
        val r = correctWithoutDelete(null, null, entry("other"), """{"added_at":"x","added_by":{"id":"me"},"item":{"id":"legacy","name":"Wrong Song","type":"track","artists":[{"name":"Wrong Artist"}]}}""")
        assertEquals(Removal.NEEDS_CONFIRMATION, r.removal)
        assertEquals(TrackCorrector.Unverified(TrackCorrector.Unproven.UNKNOWN_ORIGIN, "legacy", "Wrong Song by: Wrong Artist"), r.unverified)
    }

    @Test
    fun aCopyAddedBySomeoneElseAsksEvenIfThisAppAddedTheRow() {
        val r = correctWithoutDelete(true, "old", entry("old", addedBy = "friend"))
        assertEquals(Removal.NEEDS_CONFIRMATION, r.removal)
        assertEquals(TrackCorrector.Unproven.ADDED_BY_SOMEONE_ELSE, r.unverified?.why)
    }

    @Test
    fun duplicatesAreNeverRemovedBecauseEveryCopyWouldGo() {
        val r = correctWithoutDelete(true, "old", entry("old"), entry("old"))
        assertEquals(Removal.KEPT_DUPLICATES, r.removal)
        assertNull(r.unverified)
    }

    @Test
    fun oldTrackAlreadyGone() {
        assertEquals(Removal.NOT_IN_PLAYLIST, correctWithoutDelete(true, "old", entry("other")).removal)
    }

    @Test
    fun removalHappensOnlyAfterExplicitConfirmation() = runBlocking {
        val ask = requireNotNull(correctWithoutDelete(false, "old", entry("old")).unverified)
        // User tapped "Remove anyway": the playlist is read again, then removed.
        server.enqueue(playlist(entry("old"), entry("new")))
        server.enqueue(json("""{"snapshot_id":"s5"}"""))
        server.enqueue(json("""{"snapshot_id":"s6"}"""))
        val r = corrector.removeConfirmed(ask, "Right Song by: Right Artist") as Result.Done
        assertEquals(Removal.REMOVED, r.removal)
        assertEquals("/v1/playlists/pl/items", take().url.encodedPath)
        take() // snapshot
        val delete = take()
        assertEquals("DELETE", delete.method)
        assertEquals("""{"items":[{"uri":"spotify:track:old"}],"snapshot_id":"s5"}""", delete.body!!.utf8())
    }

    @Test
    fun confirmedRemovalStillRefusesDuplicatesThatAppearedMeanwhile() = runBlocking {
        val ask = requireNotNull(correctWithoutDelete(false, "old", entry("old")).unverified)
        server.enqueue(playlist(entry("old"), entry("old")))
        val r = corrector.removeConfirmed(ask, "x") as Result.Done
        assertEquals(Removal.KEPT_DUPLICATES, r.removal)
        take()
        assertEquals(4, server.requestCount) // only the re-read
    }

    @Test
    fun notFoundRowsHaveNothingToRemove() = runBlocking {
        row(addedByApp = false, trackId = null, streaming = RecognitionFlow.SEARCH_FAILED)
        enqueueReads(entry("other"))
        server.enqueue(json("""{"snapshot_id":"s1"}""", code = 201))
        assertEquals(Removal.NOTHING_TO_REMOVE, (corrector.correct(1, picked) as Result.Done).removal)
        assertEquals(3, server.requestCount)
    }

    // ---- dedup of the picked track ------------------------------------------------------------------

    @Test
    fun pickedTrackAlreadyInThePlaylistIsNotAddedAgain() = runBlocking {
        row(addedByApp = true)
        enqueueReads(entry("old"), entry("new", addedBy = "me"))
        server.enqueue(json("""{"snapshot_id":"s1"}""")) // snapshot
        server.enqueue(json("""{"snapshot_id":"s2"}""")) // remove
        val result = corrector.correct(1, picked) as Result.Done
        assertEquals(false, result.added)
        assertEquals(Removal.REMOVED, result.removal)
        take(); take()
        assertEquals("GET", take().method) // snapshot, not POST
        assertEquals("DELETE", take().method)
        // The app did not add "new" this time, so a later correction will not remove it.
        assertEquals(false, songs.rows.single().addedByApp)
    }

    // ---- errors (existing ApiResult types) ----------------------------------------------------

    @Test
    fun rateLimitedAddChangesNothingAndCanBeRetried() = runBlocking {
        row(addedByApp = true)
        enqueueReads(entry("old"))
        server.enqueue(MockResponse.Builder().code(429).addHeader("Retry-After", "3600").build())
        assertEquals(Result.Failed(Step.ADD, ApiResult.Failure.RateLimited(3600)), corrector.correct(1, picked))
        assertEquals("old", songs.rows.single().spotifyTrackId)
        assertTrue(songs.corrections.isEmpty())

        // Retry
        enqueueReads(entry("old"))
        server.enqueue(json("""{"snapshot_id":"s1"}""", code = 201))
        server.enqueue(json("""{"snapshot_id":"s1"}"""))
        server.enqueue(json("""{"snapshot_id":"s2"}"""))
        assertEquals(Removal.REMOVED, (corrector.correct(1, picked) as Result.Done).removal)
    }

    @Test
    fun failedRemoveLeavesBothTracksAndRetryOnlyRemoves() = runBlocking {
        row(addedByApp = true)
        enqueueReads(entry("old"))
        server.enqueue(json("""{"snapshot_id":"s1"}""", code = 201)) // add OK
        server.enqueue(json("""{"snapshot_id":"s1"}""")) // snapshot
        server.enqueue(json("{}", code = 401)) // remove: 401 ...
        server.enqueue(json("""{"error":"invalid_grant"}""", code = 400)) // ... and the refresh fails
        assertEquals(Result.Failed(Step.REMOVE, ApiResult.Failure.Unauthorized), corrector.correct(1, picked))
        assertEquals("old", songs.rows.single().spotifyTrackId) // row untouched until the end

        // Retry after logging in again: "new" is already there (no second add), "old" is removed.
        repeat(server.requestCount) { take() }
        enqueueReads(entry("old"), entry("new"))
        server.enqueue(json("""{"snapshot_id":"s1"}"""))
        server.enqueue(json("""{"snapshot_id":"s2"}"""))
        val retry = corrector.correct(1, picked) as Result.Done
        assertEquals(false, retry.added)
        assertEquals(Removal.REMOVED, retry.removal)
    }

    @Test
    fun networkErrorWhileReadingChangesNothing() = runBlocking {
        row(addedByApp = true)
        server.close()
        val result = corrector.correct(1, picked)
        assertTrue(result.toString(), result is Result.Failed && result.step == Step.READ_PLAYLIST && result.failure is ApiResult.Failure.Network)
        assertEquals("old", songs.rows.single().spotifyTrackId)
    }

    @Test
    fun noPlaylistLinked() = runBlocking {
        val empty = AppSettings(PreferenceDataStoreFactory.create(scope = scope) { tmp.newFile("e.preferences_pb").also { it.delete() } })
        val network = SpotifyNetwork(empty, apiBaseUrl = server.url("/"), accountsBaseUrl = server.url("/"), clientSecret = { "s" })
        row(addedByApp = true)
        assertEquals(Result.NoPlaylist, TrackCorrector(network.api, empty, songs).correct(1, picked))
        assertEquals(0, server.requestCount)
    }

    // ---- correction lookup in recognition ------------------------------------------------------

    @Test
    fun storedCorrectionIsUsedBeforeSearchingAndOnlyForThatTitle() = runBlocking {
        row(addedByApp = true)
        enqueueReads(entry("old"))
        server.enqueue(json("""{"snapshot_id":"s1"}""", code = 201))
        server.enqueue(json("""{"snapshot_id":"s1"}"""))
        server.enqueue(json("""{"snapshot_id":"s2"}"""))
        corrector.correct(1, picked)
        repeat(server.requestCount) { take() }
        val before = server.requestCount

        // The history is wiped (e.g. by a sync); the same title must NOT be searched again.
        songs.rows.clear()
        server.enqueue(json("""{"snapshot_id":"s3"}""", code = 201)) // the add of the corrected track
        assertEquals(Outcome.ADDED, repo.recognize("right song by right artist", " by ")) // case-insensitive
        val add = take()
        assertEquals("POST", add.method)
        assertEquals("""{"uris":["spotify:track:new"]}""", add.body!!.utf8())
        assertEquals(before + 1, server.requestCount) // no search request at all
        assertTrue(songs.rows.single().infoSearch!!.startsWith("Your correction: Right Song by: Right Artist"))

        // Another title is searched normally.
        server.enqueue(json("""{"tracks":{"total":0,"items":[]}}"""))
        repeat(3) { server.enqueue(json("""{"tracks":{"total":0,"items":[]}}""")) }
        assertEquals(Outcome.NOT_FOUND, repo.recognize("Right Song (Live) by Right Artist", " by "))
        assertTrue(take().url.encodedPath.endsWith("/v1/search"))
    }

    @Test
    fun syncedRowsDoNotCreateACorrectionForTheNotDetectedMarker() = runBlocking {
        songs.rows += Song(1, RecognitionFlow.NOT_DETECTED, "Wrong Song by: Wrong Artist", "", RecognitionFlow.SYNCED_INFO, "old", false)
        enqueueReads(entry("old"))
        server.enqueue(json("""{"snapshot_id":"s1"}""", code = 201))
        assertEquals(Removal.NEEDS_CONFIRMATION, (corrector.correct(1, picked) as Result.Done).removal)
        assertNull(songs.findCorrection(RecognitionFlow.NOT_DETECTED))
    }
}

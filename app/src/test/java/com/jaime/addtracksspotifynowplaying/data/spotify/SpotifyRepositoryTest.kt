package com.jaime.addtracksspotifynowplaying.data.spotify

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.jaime.addtracksspotifynowplaying.core.RecognitionFlow
import com.jaime.addtracksspotifynowplaying.core.RecognitionFlow.Outcome
import com.jaime.addtracksspotifynowplaying.data.db.Correction
import com.jaime.addtracksspotifynowplaying.data.db.HistoryMerge
import com.jaime.addtracksspotifynowplaying.data.db.Song
import com.jaime.addtracksspotifynowplaying.data.db.SongStore
import com.jaime.addtracksspotifynowplaying.data.settings.AppSettings
import com.jaime.addtracksspotifynowplaying.data.settings.PlaylistInfo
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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.Date
import java.util.concurrent.TimeUnit

class FakeSongStore : SongStore {
    val rows = mutableListOf<Song>()

    private var nextId = 1

    private fun Song.row() = RecognitionFlow.Row(nowPlayingSong, streamingName, spotifyTrackId, inPlaylist)

    /** Same order as the DAO: rows still in the playlist (or unknown) first. */
    private fun List<Song>.preferPresent() = sortedWith(compareBy<Song> { it.inPlaylist == false }.thenBy { it.id })

    override suspend fun findByNowPlaying(nowPlaying: String) = rows
        .firstOrNull { it.nowPlayingSong.equals(nowPlaying, ignoreCase = true) }?.row()

    override suspend fun findByStreaming(streaming: String) = rows
        .filter { it.streamingName.equals(streaming, ignoreCase = true) }.preferPresent().firstOrNull()?.row()

    override suspend fun findByTrackId(trackId: String) = rows
        .filter { it.spotifyTrackId == trackId }.preferPresent().firstOrNull()?.row()

    override suspend fun insert(
        nowPlaying: String, streaming: String, date: String, info: String?, trackId: String?, addedByApp: Boolean, inPlaylist: Boolean?,
    ) {
        rows += Song(
            id = nextId++, nowPlayingSong = nowPlaying, streamingName = streaming, date = date, infoSearch = info,
            spotifyTrackId = trackId, addedByApp = addedByApp, inPlaylist = inPlaylist,
        )
    }

    override suspend fun allRows() = rows.sortedBy { it.id }

    /** Mirrors SongDao.applySync. */
    override suspend fun applySync(plan: HistoryMerge.Plan) {
        rows.removeAll { it.id in plan.deleteDuplicateIds }
        rows.replaceAll { r ->
            var x = r
            plan.fillTrackIds[r.id]?.let { if (x.spotifyTrackId == null) x = x.copy(spotifyTrackId = it) }
            if (r.id in plan.inPlaylistIds) x = x.copy(inPlaylist = true)
            if (r.id in plan.notInPlaylistIds) x = x.copy(inPlaylist = false)
            x
        }
        insertAll(plan.inserts)
    }

    override suspend fun update(nowPlaying: String, streaming: String?, info: String?) {
        rows.replaceAll { if (it.streamingName == streaming) it.copy(nowPlayingSong = nowPlaying, infoSearch = info) else it }
    }

    val corrections = mutableListOf<Correction>()

    override suspend fun findById(id: Int) = rows.firstOrNull { it.id == id }

    override suspend fun applyCorrection(id: Int, streaming: String, trackId: String, addedByApp: Boolean, info: String?) {
        rows.replaceAll { if (it.id == id) it.copy(streamingName = streaming, spotifyTrackId = trackId, addedByApp = addedByApp, infoSearch = info, inPlaylist = true) else it }
    }

    override suspend fun findCorrection(title: String) = corrections.firstOrNull { it.nowPlayingTitle.equals(title, ignoreCase = true) }

    override suspend fun saveCorrection(correction: Correction) {
        corrections.removeAll { it.nowPlayingTitle.equals(correction.nowPlayingTitle, ignoreCase = true) }
        corrections += correction
    }

    override suspend fun deleteAll() = rows.clear()

    override suspend fun insertAll(songs: List<Song>) {
        songs.forEach { rows += it.copy(id = if (it.id != 0) it.id.also { id -> nextId = maxOf(nextId, id + 1) } else nextId++) }
    }
}

class SpotifyRepositoryTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private lateinit var server: MockWebServer
    private lateinit var scope: CoroutineScope
    private lateinit var settings: AppSettings
    private lateinit var songs: FakeSongStore
    private lateinit var repo: SpotifyRepository

    @Before
    fun setUp() = runBlocking {
        server = MockWebServer().apply { start() }
        scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        settings = AppSettings(
            PreferenceDataStoreFactory.create(scope = scope) { tmp.newFile("settings.preferences_pb").also { it.delete() } },
        )
        settings.saveTokens("token", "refresh")
        songs = FakeSongStore()
        val network = SpotifyNetwork(settings, apiBaseUrl = server.url("/"), accountsBaseUrl = server.url("/"), clientSecret = { "s" })
        repo = SpotifyRepository(network.api, settings, songs, clock = { Date(0) })
    }

    @After
    fun tearDown() {
        scope.cancel()
        server.close()
    }

    private fun json(body: String, code: Int = 200) =
        MockResponse.Builder().code(code).addHeader("Content-Type", "application/json").body(body).build()

    private fun take(): RecordedRequest = requireNotNull(server.takeRequest(1, TimeUnit.SECONDS))

    private fun track(id: String, name: String, artist: String) =
        """{"id":"$id","name":"$name","type":"track","uri":"spotify:track:$id","artists":[{"name":"$artist"}]}"""

    // ---- recognition / dedup / add -------------------------------------------------------

    @Test
    fun newSongIsSearchedAddedAndRecorded() = runBlocking {
        settings.savePlaylist(PlaylistInfo("pl", "2026 Now Playing", "me", 0))
        server.enqueue(json("""{"tracks":{"total":2,"items":[${track("t1", "Song", "Artist")},${track("t2", "Other", "Band")}]}}"""))
        server.enqueue(json("""{"snapshot_id":"x"}""", code = 201))

        assertEquals(Outcome.ADDED, repo.recognize("Song by Artist", " by "))

        val search = take()
        assertEquals("Song Artist", search.url.queryParameter("q"))
        assertEquals("10", search.url.queryParameter("limit"))
        val add = take()
        assertEquals("/v1/playlists/pl/items", add.url.encodedPath)
        assertEquals("""{"uris":["spotify:track:t1"]}""", add.body!!.utf8())
        val row = songs.rows.single()
        assertEquals("Song by Artist", row.nowPlayingSong)
        assertEquals("Song by: Artist", row.streamingName)
        // Intentionally changed with song matching v2: the per-candidate line is now "Score (song, artist)".
        assertTrue(row.infoSearch!!.startsWith("My search 10: Song Artist.\n\n*Score: 1.0000 (song 1.0000, artist 1.0000)"))
    }

    @Test
    fun songAlreadyInPlaylistIsNotAddedAgain() = runBlocking {
        settings.savePlaylist(PlaylistInfo("pl", "n", "me", 1))
        songs.insert(RecognitionFlow.NOT_DETECTED, "Song by: Artist", "", RecognitionFlow.SYNCED_INFO, null, false, null)
        server.enqueue(json("""{"tracks":{"total":1,"items":[${track("t1", "Song", "Artist")}]}}"""))

        assertEquals(Outcome.ALREADY_IN_PLAYLIST, repo.recognize("Song by Artist", " by "))

        take() // search only
        assertEquals(1, server.requestCount)
        assertEquals("Song by Artist", songs.rows.single().nowPlayingSong)
    }

    @Test
    fun repeatedTitleMakesNoRequest() = runBlocking {
        songs.insert("Song by Artist", "Song by: Artist", "", null, null, false, null)
        assertEquals(Outcome.ALREADY_PROCESSED, repo.recognize("Song by Artist", " by "))
        assertEquals(0, server.requestCount)
    }

    @Test
    fun notFoundRunsTheFallbackSearchesAndRecordsFailure() = runBlocking {
        repeat(4) { server.enqueue(json("""{"tracks":{"total":0,"items":[]}}""")) }
        assertEquals(Outcome.NOT_FOUND, repo.recognize("Song by Artist", " by "))
        assertEquals(listOf("Song Artist", "Song Artist", "Song", "Song Artist"), List(4) { take().url.queryParameter("q") })
        assertEquals(RecognitionFlow.SEARCH_FAILED, songs.rows.single().streamingName)
    }

    @Test
    fun searchPagesAreBoundedByMaxResults() = runBlocking {
        val items = (1..10).joinToString(",") { track("x$it", "Nope $it", "Nobody") }
        repeat(5) { server.enqueue(json("""{"tracks":{"total":999,"items":[$items]}}""")) }
        repeat(4) { server.enqueue(json("""{"tracks":{"total":0,"items":[]}}""")) }
        repo.recognize("Song by Artist", " by ")
        val offsets = List(5) { take().url.queryParameter("offset") }
        assertEquals(listOf("0", "10", "20", "30", "40"), offsets)
    }

    @Test
    fun failedAddStillRecordsTheSongLikeBefore() = runBlocking {
        settings.savePlaylist(PlaylistInfo("pl", "n", "me", 0))
        server.enqueue(json("""{"tracks":{"total":1,"items":[${track("t1", "Song", "Artist")}]}}"""))
        server.enqueue(json("""{"error":{"status":403}}""", code = 403))
        assertEquals(Outcome.ADDED, repo.recognize("Song by Artist", " by "))
        assertEquals(1, songs.rows.size)
        // ...but it is not marked as added by this app, so a later correction never removes it.
        assertEquals(false, songs.rows.single().addedByApp)
    }

    @Test
    fun sameTrackUnderAnotherTitleIsLinkedWithoutASecondAdd() = runBlocking {
        settings.savePlaylist(PlaylistInfo("pl", "n", "me", 0))
        server.enqueue(json("""{"tracks":{"total":1,"items":[${track("t1", "Song", "Artist")}]}}"""))
        server.enqueue(json("""{"snapshot_id":"x"}""", code = 201))
        assertEquals(Outcome.ADDED, repo.recognize("Song by Artist", " by "))
        take(); take()

        server.enqueue(json("""{"tracks":{"total":1,"items":[${track("t1", "Song", "Artist")}]}}"""))
        assertEquals(Outcome.ALREADY_ADDED, repo.recognize("Song (Radio Edit) by Artist", " by "))
        take() // the search only: no second POST /items
        assertEquals(3, server.requestCount)
        assertEquals(listOf("t1", "t1"), songs.rows.map { it.spotifyTrackId })
        assertEquals(listOf(true, false), songs.rows.map { it.addedByApp })
    }

    // ---- playlist sync ----------------------------------------------------------------------

    @Test
    fun syncRequiresSpotifyEnabled() = runBlocking {
        assertEquals(SyncResult.NotEnabled, repo.syncPlaylist())
        assertEquals(0, server.requestCount)
    }

    @Test
    fun syncFindsExistingPlaylistOnSecondPageAndMergesHistory() = runBlocking {
        settings.setSpotifyEnabled(true)
        settings.setPlaylistName("My List")
        songs.insert("old", "old", "", null, null, false, null)
        val page1 = (0 until 20).joinToString(",") { """{"id":"p$it","name":"P$it","owner":{"id":"me"}}""" }
        server.enqueue(json("""{"total":21,"items":[$page1]}"""))
        server.enqueue(json("""{"total":21,"items":[{"id":"mine","name":"My List","owner":{"id":"me"},"items":{"total":3}}]}"""))
        server.enqueue(
            json(
                """{"total":3,"items":[
                {"added_at":"2026-01-01T00:00:00Z","item":${track("a", "A", "X")}},
                {"added_at":null,"item":null},
                {"added_at":"2026-02-01T00:00:00Z","item":${track("b", "B", "Y")}}]}""",
            ),
        )

        val result = repo.syncPlaylist()

        assertEquals(
            SyncResult.Synced(
                PlaylistInfo("mine", "My List", "me", 3), created = false, tracksLoaded = 2,
                merge = HistoryMerge.Stats(inserted = 2, kept = 1, nowInPlaylist = 0, markedNotInPlaylist = 0, duplicatesRemoved = 0, trackIdsFilled = 0),
            ),
            result,
        )
        assertEquals(PlaylistInfo("mine", "My List", "me", 3), settings.current().playlist)
        // Intentionally changed (non-destructive sync): the existing row "old" is KEPT (it has no
        // track ID, so its presence is unknown) instead of being wiped.
        assertEquals(listOf("old", "A by: X", "B by: Y"), songs.rows.map { it.streamingName })
        assertEquals(null, songs.rows.first().inPlaylist)
        val synced = songs.rows.drop(1)
        assertTrue(synced.all { it.nowPlayingSong == RecognitionFlow.NOT_DETECTED && it.infoSearch == RecognitionFlow.SYNCED_INFO })
        // v2 columns: synced rows carry the track ID (dedup by ID) and are never "added by this app".
        assertEquals(listOf("a", "b"), synced.map { it.spotifyTrackId })
        assertTrue(synced.all { it.addedByApp == false && it.inPlaylist == true })
        assertEquals("20", take().url.queryParameter("limit"))
        assertEquals("20", take().url.queryParameter("offset"))
        assertEquals("/v1/playlists/mine/items", take().url.encodedPath)
    }

    @Test
    fun syncCreatesMissingPlaylist() = runBlocking {
        settings.setSpotifyEnabled(true)
        settings.setPlaylistName("New One")
        server.enqueue(json("""{"total":0,"items":[]}"""))
        server.enqueue(json("""{"id":"n1","name":"New One","owner":{"id":"me"}}""", code = 201))
        server.enqueue(json("""{"total":0,"items":[]}"""))

        val result = repo.syncPlaylist()

        // Synced now also carries merge statistics (non-destructive sync).
        assertEquals(SyncResult.Synced(PlaylistInfo("n1", "New One", "me", 0), created = true, tracksLoaded = 0), (result as SyncResult.Synced).copy(merge = null))
        assertEquals(0, result.merge?.inserted)
        take()
        val create = take()
        assertEquals("/v1/me/playlists", create.url.encodedPath)
        assertEquals("POST", create.method)
    }

    @Test
    fun syncReportsApiFailureWithoutTouchingHistory() = runBlocking {
        settings.setSpotifyEnabled(true)
        songs.insert("keep", "keep", "", null, null, false, null)
        server.enqueue(json("""{"error":{"status":500}}""", code = 500))
        val result = repo.syncPlaylist()
        assertTrue(result is SyncResult.Failed)
        assertEquals(1, songs.rows.size)
    }

    // ---- login check ------------------------------------------------------------------------

    @Test
    fun verifyLoginEnablesSpotify() = runBlocking {
        server.enqueue(json("""{"id":"me"}"""))
        assertTrue(repo.verifyLogin())
        assertTrue(settings.current().spotifyEnabled)
    }

    @Test
    fun verifyLoginFailsWithoutToken() = runBlocking {
        val empty = AppSettings(PreferenceDataStoreFactory.create(scope = scope) { tmp.newFile("e.preferences_pb").also { it.delete() } })
        val network = SpotifyNetwork(empty, apiBaseUrl = server.url("/"), accountsBaseUrl = server.url("/"), clientSecret = { "s" })
        assertFalse(SpotifyRepository(network.api, empty, songs).verifyLogin())
        assertEquals(0, server.requestCount)
    }
}

package com.jaime.addtracksspotifynowplaying.data.spotify

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.jaime.addtracksspotifynowplaying.core.RecognitionFlow
import com.jaime.addtracksspotifynowplaying.core.RecognitionFlow.Outcome
import com.jaime.addtracksspotifynowplaying.data.db.HistoryMerge
import com.jaime.addtracksspotifynowplaying.data.db.Song
import com.jaime.addtracksspotifynowplaying.data.settings.AppSettings
import com.jaime.addtracksspotifynowplaying.data.settings.PlaylistInfo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.Date

/** Playlist sync merges into the history instead of wiping it (decision 5). */
class NonDestructiveSyncTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private lateinit var server: MockWebServer
    private lateinit var scope: CoroutineScope
    private lateinit var settings: AppSettings
    private lateinit var songs: FakeSongStore
    private lateinit var repo: SpotifyRepository

    /** What the fake Spotify playlist currently contains: id to (name, artist). */
    @Volatile
    private var playlist: List<Triple<String, String, String>> = emptyList()

    private fun track(id: String, name: String, artist: String) =
        """{"id":"$id","name":"$name","type":"track","uri":"spotify:track:$id","artists":[{"name":"$artist"}]}"""

    @Before
    fun setUp() = runBlocking {
        server = MockWebServer().apply {
            // Stateless fake Spotify, so concurrent syncs can run against it.
            dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val path = request.url.encodedPath
                    val body = when {
                        path == "/v1/me" -> """{"id":"me","display_name":"Me"}"""
                        path == "/v1/me/playlists" -> """{"total":1,"items":[{"id":"pl","name":"List","owner":{"id":"me"},"items":{"total":${playlist.size}}}]}"""
                        path == "/v1/playlists/pl/items" && request.method == "GET" -> {
                            val items = playlist.joinToString(",") { (id, n, a) -> """{"added_at":"2026-12-01T00:00:00Z","item":${track(id, n, a)}}""" }
                            """{"total":${playlist.size},"items":[$items]}"""
                        }
                        path == "/v1/playlists/pl/items" -> """{"snapshot_id":"s"}"""
                        path == "/v1/search" -> """{"tracks":{"total":1,"items":[${track("x", "Song X", "Artist X")}]}}"""
                        else -> return MockResponse.Builder().code(404).build()
                    }
                    Thread.sleep(5) // widen the window for interleaving
                    return MockResponse.Builder().code(200).addHeader("Content-Type", "application/json").body(body).build()
                }
            }
            start()
        }
        scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        settings = AppSettings(PreferenceDataStoreFactory.create(scope = scope) { tmp.newFile("s.preferences_pb").also { it.delete() } })
        settings.saveTokens("token", "refresh")
        settings.setSpotifyEnabled(true)
        settings.setPlaylistName("List")
        settings.savePlaylist(PlaylistInfo("pl", "List", "me", 0))
        songs = FakeSongStore()
        val network = SpotifyNetwork(settings, apiBaseUrl = server.url("/"), accountsBaseUrl = server.url("/"), clientSecret = { "s" })
        repo = SpotifyRepository(network.api, settings, songs, clock = { Date(0) })
    }

    @After
    fun tearDown() {
        server.close()
        scope.cancel()
    }

    private suspend fun recognized(title: String, display: String, id: String?, addedByApp: Boolean?, info: String = "My search 10: $title.") =
        songs.insertAll(listOf(Song(nowPlayingSong = title, streamingName = display, date = "2026-12-01 09:00:00", infoSearch = info, spotifyTrackId = id, addedByApp = addedByApp)))

    private fun synced() = (runBlocking { repo.syncPlaylist() } as SyncResult.Synced)

    @Test
    fun rowsKeepTheirMetadataAcrossSync() = runBlocking {
        recognized("Bohemian Rhapsody by Queen", "Bohemian Rhapsody by: Queen", "boh", addedByApp = true,
            info = "My search 10: Bohemian Rhapsody Queen.\n\n*Score: 1.0000 (song 1.0000, artist 1.0000)")
        recognized("Song (Radio Edit) by Artist", "Bohemian Rhapsody by: Queen", "boh", addedByApp = false)
        recognized("Unknown by Nobody", RecognitionFlow.SEARCH_FAILED, null, addedByApp = false)
        val before = songs.rows.toList()
        playlist = listOf(Triple("boh", "Bohemian Rhapsody", "Queen"), Triple("riv", "The River", "Bruce Springsteen"))

        val result = synced()

        // Every existing row is unchanged except the presence mark.
        assertEquals(before.map { it.copy(inPlaylist = if (it.spotifyTrackId != null) true else null) }, songs.rows.take(3))
        // The unknown playlist track is added as "Not detected"; nothing is added for "boh".
        val added = songs.rows.drop(3).single()
        assertEquals(listOf(RecognitionFlow.NOT_DETECTED, "The River by: Bruce Springsteen", "riv", false, true),
            listOf(added.nowPlayingSong, added.streamingName, added.spotifyTrackId, added.addedByApp, added.inPlaylist))
        assertEquals(1, result.merge?.inserted)
        assertEquals(2, result.tracksLoaded)
    }

    @Test
    fun syncAfterRemovalOnSpotifyMarksButKeepsTheRow() = runBlocking {
        recognized("Bohemian Rhapsody by Queen", "Bohemian Rhapsody by: Queen", "boh", addedByApp = true)
        playlist = listOf(Triple("boh", "Bohemian Rhapsody", "Queen"))
        synced()
        assertEquals(true, songs.rows.single().inPlaylist)

        playlist = emptyList() // the user removed it in Spotify
        val result = synced()

        val row = songs.rows.single()
        assertEquals(false, row.inPlaylist)
        assertEquals("Bohemian Rhapsody by Queen", row.nowPlayingSong) // kept, only marked
        assertEquals(true, row.addedByApp)
        assertEquals(1, result.merge?.markedNotInPlaylist)

        // Same title: still not processed again (no search).
        val requests = server.requestCount
        assertEquals(Outcome.ALREADY_PROCESSED, repo.recognize("Bohemian Rhapsody by Queen", " by "))
        assertEquals(requests, server.requestCount)

        // Back in the playlist (re-added in Spotify): mark flips back.
        playlist = listOf(Triple("boh", "Bohemian Rhapsody", "Queen"))
        assertEquals(1, synced().merge?.nowInPlaylist)
        assertEquals(true, songs.rows.single().inPlaylist)
    }

    @Test
    fun removedTrackIsAddedAgainUnderANewTitleBecauseDedupFollowsThePlaylist() = runBlocking {
        recognized("Song X by Artist X", "Song X by: Artist X", "x", addedByApp = true)
        playlist = emptyList()
        synced()
        assertEquals(false, songs.rows.single().inPlaylist)

        assertEquals(Outcome.ADDED, repo.recognize("Song X (Live) by Artist X", " by "))
        val readded = songs.rows.last()
        assertEquals(listOf("x", true, true), listOf(readded.spotifyTrackId, readded.addedByApp, readded.inPlaylist))
    }

    @Test
    fun doubleSyncLeavesNoDuplicates() = runBlocking {
        recognized("Bohemian Rhapsody by Queen", "Bohemian Rhapsody by: Queen", "boh", addedByApp = true)
        playlist = (1..8).map { Triple("t$it", "Song $it", "Artist") } + Triple("boh", "Bohemian Rhapsody", "Queen")

        // Two syncs at the same time (two triggers, as seen once on the device)...
        val results = (1..2).map { scope.async { repo.syncPlaylist() } }.awaitAll()
        assertTrue(results.all { it is SyncResult.Synced })
        // ...and one more after: the history is the same, one row per track.
        val after = songs.rows.toList()
        synced()
        assertEquals(after, songs.rows)
        assertEquals(9, songs.rows.size)
        assertEquals(songs.rows.map { it.spotifyTrackId }.distinct().size, songs.rows.size)
        assertEquals("Bohemian Rhapsody by Queen", songs.rows.first { it.spotifyTrackId == "boh" }.nowPlayingSong)
    }

    @Test
    fun duplicatePlaceholdersLeftByAnOldDoubleSyncAreCleanedUpWithoutTouchingRealRows() = runBlocking {
        // Exactly the state found on the Pixel 3: two placeholders per track, one of them later corrected.
        fun placeholder(id: String, display: String) = Song(
            nowPlayingSong = RecognitionFlow.NOT_DETECTED, streamingName = display, date = "d", infoSearch = RecognitionFlow.SYNCED_INFO,
            spotifyTrackId = id, addedByApp = false,
        )
        songs.insertAll(listOf(placeholder("a", "A by: X"), placeholder("b", "B by: Y"), placeholder("a", "A by: X")))
        songs.insertAll(listOf(placeholder("b", "B by: Y").copy(infoSearch = "Corrected by you on ...")))
        playlist = listOf(Triple("a", "A", "X"), Triple("b", "B", "Y"))

        val result = synced()

        assertEquals(2, result.merge?.duplicatesRemoved)
        assertEquals(listOf(1, 4), songs.rows.map { it.id }) // oldest "a" placeholder + the corrected "b" row
        assertEquals("Corrected by you on ...", songs.rows.last().infoSearch)
    }

    @Test
    fun rowsWithoutTrackIdGetItFromAnExactlyMatchingPlaylistTrack() = runBlocking {
        recognized("Old by Artist", "Old Song by: Artist", null, addedByApp = null) // stored before track IDs
        recognized("Twice by Band", "Twice by: Band", null, addedByApp = null)
        playlist = listOf(Triple("old", "Old Song", "Artist"), Triple("t1", "Twice", "Band"), Triple("t2", "Twice", "Band"))

        val result = synced()

        assertEquals("old", songs.rows[0].spotifyTrackId)
        assertEquals(null, songs.rows[0].addedByApp) // origin stays unknown
        assertEquals(null, songs.rows[1].spotifyTrackId) // ambiguous: two tracks with that name
        assertEquals(1, result.merge?.trackIdsFilled)
        // No placeholder for "old" (the row now has its ID); placeholders for the two "Twice" tracks.
        assertEquals(listOf("t1", "t2"), songs.rows.drop(2).map { it.spotifyTrackId })
    }

    @Test
    fun aFailedReadLeavesTheHistoryUntouched() = runBlocking {
        recognized("Bohemian Rhapsody by Queen", "Bohemian Rhapsody by: Queen", "boh", addedByApp = true)
        val before = songs.rows.toList()
        server.close()
        assertTrue(repo.syncPlaylist() is SyncResult.Failed)
        assertEquals(before, songs.rows)
    }

    @Test
    fun planIsPure() {
        val rows = listOf(Song(1, "T", "A by: X", "d", "i", "a", true, true))
        val plan = HistoryMerge.plan(rows, listOf(HistoryMerge.PlaylistTrack("a", "A by: X", "d")))
        assertEquals(HistoryMerge.Plan(emptyList(), emptyMap(), emptyList(), emptyList(), emptyList(), HistoryMerge.Stats(0, 1, 0, 0, 0, 0)), plan)
    }
}

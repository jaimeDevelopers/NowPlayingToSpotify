package com.jaime.addtracksspotifynowplaying.data.spotify

import com.jaime.addtracksspotifynowplaying.data.settings.TokenStore
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.TimeUnit

class InMemoryTokens(var access: String? = "old-token", var refresh: String? = "refresh-1") : TokenStore {
    override suspend fun accessToken() = access
    override suspend fun refreshToken() = refresh
    override suspend fun saveTokens(accessToken: String, refreshToken: String?) {
        access = accessToken
        if (refreshToken != null) refresh = refreshToken
    }
}

class SpotifyNetworkTest {

    private lateinit var server: MockWebServer
    private lateinit var tokens: InMemoryTokens
    private lateinit var network: SpotifyNetwork
    private val sleeps = mutableListOf<Long>()

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        tokens = InMemoryTokens()
        network = SpotifyNetwork(
            tokens = tokens,
            apiBaseUrl = server.url("/"),
            accountsBaseUrl = server.url("/"),
            rateLimitInterceptor = RateLimitInterceptor(sleeper = { sleeps += it }),
            clientSecret = { "test-secret" },
        )
    }

    @After
    fun tearDown() {
        server.close()
    }

    private fun json(body: String, code: Int = 200) =
        MockResponse.Builder().code(code).addHeader("Content-Type", "application/json").body(body).build()

    private fun take(): RecordedRequest = requireNotNull(server.takeRequest(1, TimeUnit.SECONDS))

    @Test
    fun searchUsesNewLimitAndParsesTracksWithoutPopularity() = runBlocking {
        server.enqueue(
            json(
                """{"tracks":{"total":1,"items":[{"id":"t1","name":"Song","type":"track",
                "uri":"spotify:track:t1","artists":[{"name":"Artist"}]}]}}""",
            ),
        )
        val page = network.api.searchTracks("Song Artist", limit = 10, offset = 0)
        val track = page.tracks!!.items.single()
        assertEquals("Song", track.name)
        assertEquals(listOf("Artist"), track.artistNames)
        assertNull(track.popularity)

        val request = take()
        assertEquals("/v1/search", request.url.encodedPath)
        assertEquals("10", request.url.queryParameter("limit"))
        assertEquals("track", request.url.queryParameter("type"))
        assertEquals("Song Artist", request.url.queryParameter("q"))
        assertEquals("Bearer old-token", request.headers["Authorization"])
    }

    @Test
    fun playlistItemsAcceptNewAndLegacyShapes() = runBlocking {
        server.enqueue(
            json(
                """{"total":4,"items":[
                  {"added_at":"2026-01-01T00:00:00Z","item":{"id":"a","name":"New","type":"track","artists":[{"name":"X"}]},"track":true},
                  {"added_at":"2025-01-01T00:00:00Z","track":{"id":"b","name":"Legacy","type":"track","artists":[{"name":"Y"}]}},
                  {"added_at":null,"item":{"id":"e","name":"Podcast","type":"episode"}},
                  {"added_at":null,"item":null}
                ]}""",
            ),
        )
        val page = network.api.playlistItems("pl", limit = 50, offset = 0)
        assertEquals(listOf("New", "Legacy", null, null), page.items.map { it.trackOrNull()?.name })
        assertEquals("/v1/playlists/pl/items", take().url.encodedPath)
    }

    @Test
    fun playlistTotalReadsItemsOrTracks() = runBlocking {
        server.enqueue(
            json(
                """{"total":2,"items":[
                  {"id":"1","name":"A","owner":{"id":"me"},"items":{"total":7}},
                  {"id":"2","name":"B","owner":{"id":"me"},"tracks":{"total":9}}]}""",
            ),
        )
        val playlists = network.api.myPlaylists(limit = 20, offset = 0).items
        assertEquals(listOf(7, 9), playlists.map { it.itemTotal })
    }

    @Test
    fun createPlaylistAndAddItemsUseMeAndItemsEndpoints() = runBlocking {
        server.enqueue(json("""{"id":"new","name":"2026 Now Playing","owner":{"id":"me"}}""", code = 201))
        server.enqueue(json("""{"snapshot_id":"s1"}""", code = 201))
        network.api.createPlaylist(CreatePlaylistBody("2026 Now Playing"))
        network.api.addItems("new", AddItemsBody(listOf("spotify:track:t1")))

        val create = take()
        assertEquals("POST", create.method)
        assertEquals("/v1/me/playlists", create.url.encodedPath)
        assertEquals("""{"name":"2026 Now Playing","public":true,"collaborative":false}""", create.body!!.utf8())
        val add = take()
        assertEquals("/v1/playlists/new/items", add.url.encodedPath)
        assertEquals("""{"uris":["spotify:track:t1"]}""", add.body!!.utf8())
    }

    @Test
    fun expiredTokenIsRefreshedOnceAndRequestRetried() = runBlocking {
        server.enqueue(json("""{"error":{"status":401}}""", code = 401))
        server.enqueue(json("""{"access_token":"new-token","expires_in":3600}"""))
        server.enqueue(json("""{"id":"me"}"""))

        val result = apiCall { network.api.me() }

        assertEquals(ApiResult.Success(SpotifyUser("me")), result)
        assertEquals("new-token", tokens.access)
        assertEquals("refresh-1", tokens.refresh) // kept when not rotated
        take() // first 401
        val refresh = take().body!!.utf8()
        assertTrue(refresh.contains("grant_type=refresh_token"))
        assertTrue(refresh.contains("refresh_token=refresh-1"))
        assertTrue(refresh.contains("client_id=${SpotifyConfig.CLIENT_ID}"))
        assertEquals("Bearer new-token", take().headers["Authorization"])
    }

    @Test
    fun rotatedRefreshTokenIsStored() = runBlocking {
        server.enqueue(json("{}", code = 401))
        server.enqueue(json("""{"access_token":"new-token","refresh_token":"refresh-2"}"""))
        server.enqueue(json("""{"id":"me"}"""))
        apiCall { network.api.me() }
        assertEquals("refresh-2", tokens.refresh)
    }

    @Test
    fun failedRefreshBecomesUnauthorized() = runBlocking {
        server.enqueue(json("{}", code = 401))
        server.enqueue(json("""{"error":"invalid_grant"}""", code = 400))
        assertEquals(ApiResult.Failure.Unauthorized, apiCall { network.api.me() })
        assertEquals("old-token", tokens.access)
    }

    @Test
    fun rateLimitWaitsForRetryAfterThenRetries() = runBlocking {
        server.enqueue(MockResponse.Builder().code(429).addHeader("Retry-After", "3").build())
        server.enqueue(json("""{"id":"me"}"""))
        assertEquals(ApiResult.Success(SpotifyUser("me")), apiCall { network.api.me() })
        assertEquals(listOf(3000L), sleeps)
    }

    @Test
    fun longRetryAfterIsNotWaitedFor() = runBlocking {
        server.enqueue(MockResponse.Builder().code(429).addHeader("Retry-After", "3600").build())
        assertEquals(ApiResult.Failure.RateLimited(3600), apiCall { network.api.me() })
        assertTrue(sleeps.isEmpty())
    }

    @Test
    fun codeExchangeStoresBothTokens() = runBlocking {
        tokens.access = null
        tokens.refresh = null
        server.enqueue(json("""{"access_token":"a1","refresh_token":"r1","expires_in":3600}"""))
        val result = network.auth.exchangeCode("the-code")
        assertTrue(result is ApiResult.Success)
        assertEquals("a1", tokens.access)
        assertEquals("r1", tokens.refresh)
        val body = take().body!!.utf8()
        assertTrue(body.contains("grant_type=authorization_code"))
        assertTrue(body.contains("code=the-code"))
        assertTrue(body.contains("redirect_uri=spotify-sdk%3A%2F%2Fauth"))
        assertTrue(body.contains("client_secret=test-secret"))
    }
}

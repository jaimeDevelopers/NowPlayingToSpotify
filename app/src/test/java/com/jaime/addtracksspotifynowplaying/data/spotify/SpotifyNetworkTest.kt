package com.jaime.addtracksspotifynowplaying.data.spotify

import com.jaime.addtracksspotifynowplaying.data.settings.AUTH_PKCE
import com.jaime.addtracksspotifynowplaying.data.settings.TokenStore
import kotlinx.coroutines.async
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

class InMemoryTokens(
    var access: String? = "old-token",
    var refresh: String? = "refresh-1",
    var method: String? = AUTH_PKCE,
) : TokenStore {
    var signOuts = 0
    override suspend fun accessToken() = access
    override suspend fun refreshToken() = refresh
    override suspend fun saveTokens(accessToken: String, refreshToken: String?) {
        access = accessToken
        if (refreshToken != null) refresh = refreshToken
        method = AUTH_PKCE
    }
    override suspend fun authMethod() = method
    override suspend fun signOutSession() {
        access = null
        refresh = null
        method = null
        signOuts++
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
        assertTrue("PKCE refresh sends no secret", !refresh.contains("client_secret"))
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
    fun invalidGrantSignsTheSessionOutInsteadOfRetrying() = runBlocking {
        // Intentionally changed with PKCE: a revoked/expired refresh token is discarded (signed out,
        // reconnect needed) instead of being kept and retried.
        server.enqueue(json("{}", code = 401))
        server.enqueue(json("""{"error":"invalid_grant","error_description":"Refresh token revoked"}""", code = 400))
        assertEquals(ApiResult.Failure.Unauthorized, apiCall { network.api.me() })
        assertNull(tokens.access)
        assertNull(tokens.refresh)
        assertEquals(1, tokens.signOuts)
        // No loop: the next 401 does not call the token endpoint again.
        server.enqueue(json("{}", code = 401))
        assertEquals(ApiResult.Failure.Unauthorized, apiCall { network.api.me() })
        assertEquals(3, server.requestCount)
    }

    @Test
    fun temporaryRefreshFailureKeepsTheSession() = runBlocking {
        server.enqueue(json("{}", code = 401))
        server.enqueue(json("""{"error":"server_error"}""", code = 503))
        assertEquals(ApiResult.Failure.Unauthorized, apiCall { network.api.me() })
        assertEquals("old-token", tokens.access)
        assertEquals("refresh-1", tokens.refresh)
        assertEquals(0, tokens.signOuts)
    }

    @Test
    fun sessionFromTheOldFlowIsNeverRefreshedAndIsSignedOut() = runBlocking {
        tokens.method = null // stored before the PKCE migration
        server.enqueue(json("{}", code = 401))
        assertEquals(ApiResult.Failure.Unauthorized, apiCall { network.api.me() })
        assertEquals("no token request without the secret", 1, server.requestCount)
        assertNull(tokens.access)
        assertEquals(1, tokens.signOuts)
    }

    @Test
    fun concurrentRefreshesHitTheTokenEndpointOnce() = runBlocking {
        server.dispatcher = object : mockwebserver3.Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when {
                request.url.encodedPath == "/api/token" -> { Thread.sleep(100); json("""{"access_token":"new-token"}""") }
                request.headers["Authorization"] == "Bearer new-token" -> json("""{"id":"me"}""")
                else -> json("{}", code = 401)
            }
        }
        val results = (1..5).map { kotlinx.coroutines.GlobalScope.async(kotlinx.coroutines.Dispatchers.IO) { apiCall { network.api.me() } } }
            .map { it.await() }
        assertTrue(results.all { it == ApiResult.Success(SpotifyUser("me")) })
        val tokenCalls = (1..server.requestCount).map { take() }.count { it.url.encodedPath == "/api/token" }
        assertEquals(1, tokenCalls)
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
        tokens.method = null
        val result = network.auth.exchangeCode("the-code", "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk")
        assertTrue(result is ApiResult.Success)
        assertEquals("a1", tokens.access)
        assertEquals("r1", tokens.refresh)
        assertEquals(AUTH_PKCE, tokens.method)
        val request = take()
        val body = request.body!!.utf8()
        assertTrue(body.contains("grant_type=authorization_code"))
        assertTrue(body.contains("code=the-code"))
        assertTrue(body.contains("redirect_uri=spotify-sdk%3A%2F%2Fauth"))
        assertTrue(body.contains("client_id=${SpotifyConfig.CLIENT_ID}"))
        assertTrue(body.contains("code_verifier=dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"))
        assertTrue("PKCE exchange sends no secret", !body.contains("client_secret"))
        assertNull("no Basic client authentication", request.headers["Authorization"])
    }
}

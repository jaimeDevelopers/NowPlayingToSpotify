package com.jaime.addtracksspotifynowplaying.data.spotify

import com.jaime.addtracksspotifynowplaying.data.settings.TokenStore
import kotlinx.coroutines.runBlocking
import okhttp3.Authenticator
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Dispatcher
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.Route
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.util.concurrent.TimeUnit

private const val AUTHORIZATION = "Authorization"

/**
 * Adds the bearer token. OkHttp interceptors run on OkHttp's worker threads, so blocking on the
 * DataStore read here never touches the main thread.
 */
class AuthInterceptor(private val tokens: TokenStore) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val token = runBlocking { tokens.accessToken() }
        val request = if (token != null && chain.request().header(AUTHORIZATION) == null) {
            chain.request().newBuilder().header(AUTHORIZATION, "Bearer $token").build()
        } else {
            chain.request()
        }
        return chain.proceed(request)
    }
}

/** On 401: refresh the token once and retry the request once. */
class TokenAuthenticator(private val auth: SpotifyAuth) : Authenticator {
    override fun authenticate(route: Route?, response: Response): Request? {
        if (response.priorResponse != null) return null // already retried once
        val stale = response.request.header(AUTHORIZATION)?.removePrefix("Bearer ")
        val fresh = runBlocking { auth.refresh(stale) } ?: return null
        return response.request.newBuilder().header(AUTHORIZATION, "Bearer $fresh").build()
    }
}

/**
 * On 429: waits for Retry-After and retries, up to [maxRetries] times, only if the wait is at most
 * [maxWaitSeconds]. Longer waits are returned to the caller as [ApiResult.Failure.RateLimited]
 * instead of keeping the device awake.
 */
class RateLimitInterceptor(
    private val maxRetries: Int = 2,
    private val maxWaitSeconds: Long = 30,
    private val sleeper: (millis: Long) -> Unit = { Thread.sleep(it) },
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        var response = chain.proceed(chain.request())
        var attempt = 0
        while (response.code == 429 && attempt < maxRetries) {
            val wait = response.header("Retry-After")?.trim()?.toLongOrNull() ?: 1L
            if (wait > maxWaitSeconds) break
            response.close()
            sleeper(TimeUnit.SECONDS.toMillis(wait.coerceAtLeast(0)))
            attempt++
            response = chain.proceed(chain.request())
        }
        return response
    }
}

/** Manual DI for the network stack. */
class SpotifyNetwork(
    tokens: TokenStore,
    apiBaseUrl: HttpUrl = SpotifyConfig.API_BASE_URL.toHttpUrl(),
    accountsBaseUrl: HttpUrl = SpotifyConfig.ACCOUNTS_BASE_URL.toHttpUrl(),
    rateLimitInterceptor: RateLimitInterceptor = RateLimitInterceptor(),
) {
    private val converter = SpotifyJson.asConverterFactory("application/json".toMediaType())

    private val baseClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    // Own dispatcher: the token request is made from inside the API client's authenticator, which
    // blocks an API dispatcher slot while it waits. Sharing the dispatcher could deadlock when every
    // slot is held by a request waiting for the refresh (found by concurrentRefreshesHitTheTokenEndpointOnce).
    private val accountsApi: SpotifyAccountsApi = Retrofit.Builder()
        .baseUrl(accountsBaseUrl)
        .client(baseClient.newBuilder().dispatcher(Dispatcher()).build())
        .addConverterFactory(converter)
        .build()
        .create(SpotifyAccountsApi::class.java)

    val auth = SpotifyAuth(accountsApi, tokens)

    val api: SpotifyWebApi = Retrofit.Builder()
        .baseUrl(apiBaseUrl)
        .client(
            baseClient.newBuilder()
                .addInterceptor(AuthInterceptor(tokens))
                .addInterceptor(rateLimitInterceptor)
                .authenticator(TokenAuthenticator(auth))
                .build(),
        )
        .addConverterFactory(converter)
        .build()
        .create(SpotifyWebApi::class.java)
}

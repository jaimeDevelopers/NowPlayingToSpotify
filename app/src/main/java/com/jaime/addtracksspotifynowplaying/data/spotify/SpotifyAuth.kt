package com.jaime.addtracksspotifynowplaying.data.spotify

import android.util.Log
import com.jaime.addtracksspotifynowplaying.data.settings.AUTH_PKCE
import com.jaime.addtracksspotifynowplaying.data.settings.TokenStore
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Token exchange/refresh against accounts.spotify.com with Authorization Code + PKCE: NO client
 * secret is sent or contained in the app (developer.spotify.com/documentation/web-api/tutorials/
 * code-pkce-flow and .../refreshing-tokens).
 *
 * Sessions from the old flow (refreshed with the client secret) cannot be refreshed this way —
 * verified on a Pixel 3: HTTP 400 invalid_request — so they are signed out and the user reconnects
 * once ([com.jaime.addtracksspotifynowplaying.data.settings.Settings.needsReconnect]).
 */
class SpotifyAuth(
    private val accounts: SpotifyAccountsApi,
    private val tokens: TokenStore,
    private val clientId: String = SpotifyConfig.CLIENT_ID,
    private val redirectUri: String = SpotifyConfig.REDIRECT_URI,
) {
    private val refreshMutex = Mutex()

    suspend fun exchangeCode(code: String, codeVerifier: String): ApiResult<TokenResponse> = apiCall {
        accounts.token(
            mapOf(
                "grant_type" to "authorization_code",
                "code" to code,
                "redirect_uri" to redirectUri,
                "client_id" to clientId,
                "code_verifier" to codeVerifier,
            ),
        )
    }.also { result ->
        if (result is ApiResult.Success) tokens.saveTokens(result.value.accessToken, result.value.refreshToken)
    }

    /**
     * Refreshes the access token once, even if many requests hit 401 at the same time.
     * @param staleToken the token that got the 401; if another caller already replaced it, the new
     * token is returned without a second refresh.
     * @return the new access token, or null if the refresh failed. A session that can never be
     * refreshed (old flow, or invalid_grant & co.) is signed out so nothing retries it in a loop.
     */
    suspend fun refresh(staleToken: String?): String? = refreshMutex.withLock {
        val current = tokens.accessToken()
        if (current != null && current != staleToken) return@withLock current
        if (tokens.authMethod() != AUTH_PKCE) {
            if (tokens.accessToken() != null || tokens.refreshToken() != null) {
                Log.i(TAG, "Session from the old login flow: cannot be refreshed without the secret; reconnect needed")
                tokens.signOutSession()
            }
            return@withLock null
        }
        val refreshToken = tokens.refreshToken() ?: return@withLock null
        when (
            val result = apiCall {
                accounts.token(
                    mapOf(
                        "grant_type" to "refresh_token",
                        "refresh_token" to refreshToken,
                        "client_id" to clientId,
                    ),
                )
            }
        ) {
            is ApiResult.Success -> {
                tokens.saveTokens(result.value.accessToken, result.value.refreshToken)
                result.value.accessToken
            }
            is ApiResult.Failure -> {
                val error = (result as? ApiResult.Failure.Http)?.let { oauthError(it.body) }
                if (error in TERMINAL_ERRORS) {
                    // Expired, revoked or unusable refresh token: never retry it (Spotify: "discard the
                    // refresh token and start the appropriate authorization code flow").
                    Log.i(TAG, "Refresh rejected ($error): signed out, reconnect needed")
                    tokens.signOutSession()
                } else {
                    Log.w(TAG, "Refresh failed temporarily: ${result::class.simpleName}")
                }
                null
            }
        }
    }

    private fun oauthError(body: String?): String? = body?.let {
        runCatching { Json.parseToJsonElement(it).jsonObject["error"]?.jsonPrimitive?.contentOrNull }.getOrNull()
    }

    companion object {
        private const val TAG = "SpotifyAuth"

        /** Token-endpoint errors after which this refresh token will never work again. */
        val TERMINAL_ERRORS = setOf("invalid_grant", "invalid_request", "invalid_client", "unauthorized_client")
    }
}

package com.jaime.addtracksspotifynowplaying.data.spotify

import com.jaime.addtracksspotifynowplaying.data.settings.TokenStore
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Token exchange/refresh against accounts.spotify.com.
 *
 * The flow is unchanged from the original app (Authorization Code flow, code exchanged on the device
 * with the client credentials). It is not deprecated by Spotify, so it was kept to avoid logging
 * existing users out; see MIGRATION_NOTES.md for the recommended PKCE migration.
 */
class SpotifyAuth(
    private val accounts: SpotifyAccountsApi,
    private val tokens: TokenStore,
    private val clientId: String = SpotifyConfig.CLIENT_ID,
    private val clientSecret: () -> String = { SpotifyConfig.clientSecret },
    private val redirectUri: String = SpotifyConfig.REDIRECT_URI,
) {
    private val refreshMutex = Mutex()

    suspend fun exchangeCode(code: String): ApiResult<TokenResponse> = apiCall {
        accounts.token(
            mapOf(
                "grant_type" to "authorization_code",
                "code" to code,
                "redirect_uri" to redirectUri,
                "client_id" to clientId,
                "client_secret" to clientSecret(),
            ),
        )
    }.also { result ->
        if (result is ApiResult.Success) tokens.saveTokens(result.value.accessToken, result.value.refreshToken)
    }

    /**
     * Refreshes the access token once, even if many requests hit 401 at the same time.
     * @param staleToken the token that got the 401; if another caller already replaced it, the new
     * token is returned without a second refresh.
     * @return the new access token, or null if the refresh failed.
     */
    suspend fun refresh(staleToken: String?): String? = refreshMutex.withLock {
        val current = tokens.accessToken()
        if (current != null && current != staleToken) return@withLock current
        val refreshToken = tokens.refreshToken() ?: return@withLock null
        when (
            val result = apiCall {
                accounts.token(
                    mapOf(
                        "grant_type" to "refresh_token",
                        "refresh_token" to refreshToken,
                        "client_id" to clientId,
                        "client_secret" to clientSecret(),
                    ),
                )
            }
        ) {
            is ApiResult.Success -> {
                tokens.saveTokens(result.value.accessToken, result.value.refreshToken)
                result.value.accessToken
            }
            is ApiResult.Failure -> null
        }
    }
}

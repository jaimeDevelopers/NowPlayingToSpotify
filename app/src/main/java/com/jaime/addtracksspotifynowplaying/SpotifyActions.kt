package com.jaime.addtracksspotifynowplaying

import com.jaime.addtracksspotifynowplaying.data.spotify.ApiResult
import com.jaime.addtracksspotifynowplaying.data.spotify.SyncResult

/**
 * User-facing Spotify actions shared by the screens, with the original toast messages.
 * Runs on [AppContainer.appScope] so leaving a screen does not cancel a sync.
 */
class SpotifyActions(private val container: AppContainer) {

    /** Original `new Spotify(...)` side effect: token check + "Login on Spotify OK" toast. */
    suspend fun verifyLogin() {
        if (container.spotify.verifyLogin()) container.toast("Login on Spotify OK")
    }

    /** Original `initPlaylist`, preceded by the login check like every `new Spotify(...)`. */
    suspend fun sync(): SyncResult {
        verifyLogin()
        val result = container.spotify.syncPlaylist()
        if (result is SyncResult.Failed) {
            val message = when (result.failure) {
                ApiResult.Failure.Unauthorized -> "Spotify session expired, please connect again"
                is ApiResult.Failure.RateLimited -> "Spotify is busy, try again later"
                is ApiResult.Failure.Network -> "Connect to Internet, please"
                else -> "Something went wrong synchronizing the playlist"
            }
            container.toast(message)
        }
        return result
    }

    /** Original login callback: exchange the code, enable Spotify, sync. */
    suspend fun completeLogin(code: String) {
        when (container.network.auth.exchangeCode(code)) {
            is ApiResult.Success -> {
                container.settings.setSpotifyEnabled(true)
                sync()
                container.toast(
                    "Now, go to Notification listener and enabled it. Then synchronize the playlist",
                    long = true,
                )
            }
            is ApiResult.Failure -> container.toast("Something goes wrong, try to connect again")
        }
    }
}

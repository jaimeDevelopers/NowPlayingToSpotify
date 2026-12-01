package com.jaime.addtracksspotifynowplaying

import android.util.Log
import com.jaime.addtracksspotifynowplaying.data.spotify.ApiResult
import com.jaime.addtracksspotifynowplaying.data.spotify.SyncResult

/**
 * User-facing Spotify actions shared by the screens, with the original toast messages.
 * Runs on [AppContainer.appScope] so leaving a screen does not cancel a sync.
 */
class SpotifyActions(private val container: AppContainer) {

    private companion object {
        const val TAG = "SpotifyActions"
    }

    /** Original `new Spotify(...)` side effect: token check + "Login on Spotify OK" toast. */
    suspend fun verifyLogin() {
        val ok = container.spotify.verifyLogin()
        Log.i(TAG, "Login check: ${if (ok) "OK" else "not logged in"}")
        if (ok) container.toast("Login on Spotify OK")
    }

    /** Original `initPlaylist`, preceded by the login check like every `new Spotify(...)`. */
    suspend fun sync(): SyncResult {
        verifyLogin()
        val result = container.spotify.syncPlaylist()
        Log.i(TAG, "Sync: $result")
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
            is ApiResult.Failure -> {
                Log.w(TAG, "Code exchange failed")
                container.toast("Something goes wrong, try to connect again")
            }
        }
    }
}

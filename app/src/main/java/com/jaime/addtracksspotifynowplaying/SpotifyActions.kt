package com.jaime.addtracksspotifynowplaying

import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.Mutex
import android.util.Log
import com.jaime.addtracksspotifynowplaying.data.settings.AppSettings
import com.jaime.addtracksspotifynowplaying.data.spotify.ApiResult
import com.jaime.addtracksspotifynowplaying.data.spotify.SyncResult
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * User-facing Spotify actions shared by the screens (onboarding, settings, home), with their toasts.
 * Callers run them on [AppContainer.appScope] so leaving a screen does not cancel a sync.
 */
class SpotifyActions(
    private val container: AppContainer,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val _syncing = MutableStateFlow(false)

    /** One sync at a time: two concurrent syncs would interleave their wipe-and-reload of the history. */
    private val syncLock = Mutex()

    /** True while a playlist sync runs (progress indicator in the UI). */
    val syncing: StateFlow<Boolean> = _syncing.asStateFlow()

    /** Original `new Spotify(...)` side effect: token check + "Login on Spotify OK" toast. */
    suspend fun verifyLogin() {
        if (container.settings.current().needsReconnect) {
            Log.i(TAG, "Login check skipped: reconnect needed")
            return
        }
        val ok = container.spotify.verifyLogin()
        Log.i(TAG, "Login check: ${if (ok) "OK" else "not logged in"}")
        if (ok) container.toast(R.string.toast_login_ok)
    }

    /** Original `initPlaylist`, preceded by the login check like every `new Spotify(...)`. */
    suspend fun sync(source: String): SyncResult = syncLock.withLock {
        Log.i(TAG, "Sync requested by $source")
        if (container.settings.current().needsReconnect) {
            container.toast(R.string.reconnect_first)
            return@withLock SyncResult.Failed(ApiResult.Failure.Unauthorized)
        }
        _syncing.value = true
        try {
            verifyLogin()
            val result = container.spotify.syncPlaylist()
            Log.i(TAG, "Sync: $result")
            when (result) {
                is SyncResult.Synced -> container.settings.setLastSync(clock())
                SyncResult.NotEnabled -> container.toast(R.string.toast_connect_spotify_first)
                is SyncResult.Failed -> container.toast(
                    when (result.failure) {
                        ApiResult.Failure.Unauthorized -> R.string.toast_session_expired
                        is ApiResult.Failure.RateLimited -> R.string.toast_busy
                        is ApiResult.Failure.Network -> R.string.toast_offline
                        else -> R.string.toast_sync_failed
                    },
                )
            }
            result
        } finally {
            _syncing.value = false
        }
    }

    /** Original login callback: exchange the code, enable Spotify, sync. */
    suspend fun completeLogin(code: String, codeVerifier: String) {
        when (container.network.auth.exchangeCode(code, codeVerifier)) {
            is ApiResult.Success -> {
                container.settings.setSpotifyEnabled(true)
                sync(source = "login")
                container.toast(R.string.toast_login_next, long = true)
            }
            is ApiResult.Failure -> {
                Log.w(TAG, "Code exchange failed")
                container.toast(R.string.toast_code_exchange_failed)
            }
        }
    }

    suspend fun disconnect() {
        container.settings.disconnectSpotify()
        container.spotify.forgetAccount()
        Log.i(TAG, "Disconnected")
    }

    /** Clears the in-app song history (and the debounce), not the Spotify playlist. */
    suspend fun resetHistory() {
        container.songs.deleteAll()
        container.settings.clearLastSong()
        Log.i(TAG, "History reset")
    }

    /** Saves a new playlist name (empty = "<year> Now Playing") and syncs, as the original did. */
    suspend fun renamePlaylist(name: String) {
        container.settings.setPlaylistName(name.trim().ifEmpty { AppSettings.defaultPlaylistName() })
        if (container.settings.current().spotifyEnabled) sync(source = "playlist rename")
    }

    private companion object {
        const val TAG = "SpotifyActions"
    }
}

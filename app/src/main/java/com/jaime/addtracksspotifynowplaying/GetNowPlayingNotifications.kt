package com.jaime.addtracksspotifynowplaying

import android.app.Notification
import android.content.ComponentName
import android.net.ConnectivityManager
import android.os.Build
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import com.jaime.addtracksspotifynowplaying.core.NotificationFilter
import com.jaime.addtracksspotifynowplaying.core.TitleParser
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.Locale

/**
 * Reads the Pixel "Now Playing" notification and adds the song to the Spotify playlist.
 *
 * The class name must not change: the user's notification-access grant is bound to it.
 * Battery: no polling, no wakelocks; work runs in a short-lived coroutine per new song, serialized by
 * a mutex. The system re-binds an enabled listener after reboot, so no boot receiver is needed.
 */
class GetNowPlayingNotifications : NotificationListenerService() {

    private val errorHandler = CoroutineExceptionHandler { _, e -> Log.e(TAG, "Song processing failed", e) }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + errorHandler)
    private val processing = Mutex()

    override fun onCreate() {
        super.onCreate()
        val container = appContainer
        scope.launch {
            if (isNetworkAvailable()) container.actions.verifyLogin() else container.toast("Connect to Internet, please")
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (!NotificationFilter.isNowPlaying(sbn.packageName, Build.VERSION.SDK_INT)) return
        if (!isNetworkAvailable()) return
        val title = sbn.notification.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: return
        val container = appContainer
        scope.launch {
            processing.withLock {
                if (container.settings.markIfNewSong(title, NotificationFilter::isNewSong)) {
                    val separator = TitleParser.separatorFor(Locale.getDefault().language)
                    container.spotify.recognize(title, separator)
                }
            }
        }
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        // Ask the system to bind us again (e.g. after an update) instead of polling. Ignored by the
        // system when the user revoked access; guarded so it can never crash the process.
        runCatching { requestRebind(ComponentName(this, GetNowPlayingNotifications::class.java)) }
            .onFailure { Log.w(TAG, "requestRebind failed", it) }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun isNetworkAvailable(): Boolean =
        getSystemService(ConnectivityManager::class.java)?.activeNetwork != null

    private companion object {
        const val TAG = "NowPlayingListener"
    }
}

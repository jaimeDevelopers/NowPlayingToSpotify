package com.jaime.addtracksspotifynowplaying

import android.app.Notification
import android.content.ComponentName
import android.net.ConnectivityManager
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import com.jaime.addtracksspotifynowplaying.core.NotificationFilter
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Reads the Pixel "Now Playing" notification and adds the song to the Spotify playlist.
 *
 * The class name must not change: the user's notification-access grant is bound to it.
 * Battery: no polling, no wakelocks; work runs in a short-lived coroutine per new song, serialized by
 * [NowPlayingProcessor]. The system re-binds an enabled listener after reboot, so no boot receiver is needed.
 */
class GetNowPlayingNotifications : NotificationListenerService() {

    private val errorHandler = CoroutineExceptionHandler { _, e -> Log.e(TAG, "Song processing failed", e) }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + errorHandler)

    override fun onCreate() {
        super.onCreate()
        val container = appContainer
        scope.launch {
            if (isNetworkAvailable()) container.actions.verifyLogin() else container.toast("Connect to Internet, please")
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        // Cheap check on the main thread first: most notifications are not Now Playing.
        if (!NotificationFilter.isNowPlayingPackage(sbn.packageName)) return
        val channelId = sbn.notification.channelId
        val title = sbn.notification.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()
        val online = isNetworkAvailable()
        val processor = appContainer.processor
        scope.launch {
            // Offline: songs are skipped as before, but the notification still proves Now Playing works.
            processor.onNotification(sbn.packageName, channelId, title.takeIf { online })
        }
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        Log.i(TAG, "Listener connected")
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

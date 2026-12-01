package com.jaime.addtracksspotifynowplaying

import com.jaime.addtracksspotifynowplaying.core.NotificationMeta
import com.jaime.addtracksspotifynowplaying.core.NotificationFields
import android.app.Notification
import android.content.ComponentName
import android.net.ConnectivityManager
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.lang.ref.WeakReference

/**
 * Reads the Pixel "Now Playing" notification and adds the song to the Spotify playlist.
 *
 * The class name must not change: the user's notification-access grant is bound to it.
 *
 * Battery: no polling, timers, wakelocks, jobs, alarms or foreground service. Every notification of
 * another app is rejected synchronously by a string comparison; work (a short coroutine) only starts
 * for an accepted Now Playing notification. The system re-binds an enabled listener after reboot, so
 * no boot receiver is needed.
 */
class GetNowPlayingNotifications : NotificationListenerService() {

    private val errorHandler = CoroutineExceptionHandler { _, e -> Log.e(TAG, "Song processing failed", e) }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + errorHandler)

    override fun onCreate() {
        super.onCreate()
        val container = appContainer
        scope.launch {
            if (isNetworkAvailable()) container.actions.verifyLogin() else container.toast(R.string.toast_offline)
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        val container = appContainer
        val channelId = sbn.notification.channelId
        // "Detect Now Playing" (user-started, max 60 s) sees every notification; masked, in memory only.
        if (container.detector.isActive) {
            container.detector.record(sbn.packageName, channelId, sbn.notification.category, sbn.titleOrNull(), sbn.fields())
        }
        // Cheap synchronous check first: almost every notification ends here.
        if (!container.processor.needsWork(sbn.packageName, channelId)) return
        val fields = sbn.fields()
        val online = isNetworkAvailable()
        scope.launch {
            // Offline: songs are skipped as before, but the notification still proves Now Playing works.
            val meta = NotificationMeta(sbn.notification.category, sbn.isOngoing)
            container.processor.onNotification(sbn.packageName, channelId, if (online) fields else NotificationFields(), meta = meta)
        }
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        connected = WeakReference(this)
        Log.i(TAG, "Listener connected")
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        connected = null
        // Ask the system to bind us again (e.g. after an update) instead of polling. Ignored by the
        // system when the user revoked access; guarded so it can never crash the process.
        runCatching { requestRebind(ComponentName(this, GetNowPlayingNotifications::class.java)) }
            .onFailure { Log.w(TAG, "requestRebind failed", it) }
    }

    override fun onDestroy() {
        connected = null
        scope.cancel()
        super.onDestroy()
    }

    private fun isNetworkAvailable(): Boolean =
        getSystemService(ConnectivityManager::class.java)?.activeNetwork != null

    companion object {
        private const val TAG = "NowPlayingListener"

        @Volatile
        private var connected: WeakReference<GetNowPlayingNotifications>? = null

        /** Whether the system currently has this listener bound. */
        val isConnected: Boolean get() = connected?.get() != null

        /** Feeds the notifications already on screen (e.g. the current song) into a Detect session. */
        fun recordActiveNotifications(detector: NotificationDetector) {
            val service = connected?.get() ?: return
            val active = runCatching { service.activeNotifications }.getOrNull() ?: return
            active.forEach { detector.record(it.packageName, it.notification.channelId, it.notification.category, it.titleOrNull(), it.fields()) }
        }

        private fun StatusBarNotification.titleOrNull(): String? =
            notification.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()

        /** Every text field that may carry the song (the restored 2026 format is not verified). */
        private fun StatusBarNotification.fields(): NotificationFields {
            val e = notification.extras
            return NotificationFields(
                title = e.getCharSequence(Notification.EXTRA_TITLE)?.toString(),
                text = e.getCharSequence(Notification.EXTRA_TEXT)?.toString(),
                subText = e.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString(),
                bigText = e.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString(),
            )
        }
    }
}

package com.jaime.addtracksspotifynowplaying

import android.os.Bundle
import android.service.notification.NotificationListenerService
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.jaime.addtracksspotifynowplaying.ui.NowPlayingUi
import com.jaime.addtracksspotifynowplaying.ui.isNotificationListenerEnabled
import com.jaime.addtracksspotifynowplaying.ui.listenerComponent
import com.jaime.addtracksspotifynowplaying.ui.theme.NowPlayingTheme

/** Launcher activity. Keep the class name: it is the launcher component (home-screen shortcuts). */
class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent { NowPlayingTheme { NowPlayingUi() } }
    }

    override fun onResume() {
        super.onResume()
        // If access is granted but the system unbound the listener, ask for a rebind (no-op when bound).
        if (isNotificationListenerEnabled()) {
            runCatching { NotificationListenerService.requestRebind(listenerComponent()) }
        }
    }
}

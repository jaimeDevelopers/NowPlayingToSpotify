package com.jaime.addtracksspotifynowplaying

import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.graphics.Color
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.jaime.addtracksspotifynowplaying.ui.NowPlayingUi
import com.jaime.addtracksspotifynowplaying.ui.isNotificationListenerEnabled
import com.jaime.addtracksspotifynowplaying.ui.listenerComponent
import com.jaime.addtracksspotifynowplaying.ui.theme.NowPlayingTheme

/** Launcher activity. Keep the class name: it is the launcher component (home-screen shortcuts). */
class MainActivity : ComponentActivity() {

    private companion object {
        /** Used only where the system draws a 3-button bar without its own contrast (API < 29). */
        val NAV_BAR_SCRIM = Color.argb(0x80, 0x1b, 0x1b, 0x1b)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // The app is always dark: force light system-bar icons. The default follows the *system*
        // theme, which made the status bar icons invisible on phones in light mode.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(NAV_BAR_SCRIM),
        )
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

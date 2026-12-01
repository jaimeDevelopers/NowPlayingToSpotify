package com.jaime.addtracksspotifynowplaying.ui.components

import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import com.jaime.addtracksspotifynowplaying.R
import com.jaime.addtracksspotifynowplaying.core.NotificationFilter
import com.jaime.addtracksspotifynowplaying.ui.packageVersion
import com.jaime.addtracksspotifynowplaying.ui.startFirstAvailable

/**
 * Pixel 6+ in 2026: Now Playing became a separate app (March 2026 Pixel Drop) and stopped posting
 * the song notification; Google restores it gradually (Now Playing 2026.08.27x + Android System
 * Intelligence C.6). Shown when the standalone app is installed or the phone runs Android 13+ (a
 * Pixel 3, the legacy path, tops out at Android 12).
 */
fun Context.isModernNowPlaying(): Boolean =
    packageVersion(NotificationFilter.NOW_PLAYING_APP_PACKAGE) != null || Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

/** App info of the Now Playing app, else of Android System Intelligence, else Settings. */
fun Context.openNowPlayingSettings(): Boolean {
    val pkgs = listOf(NotificationFilter.NOW_PLAYING_APP_PACKAGE, NotificationFilter.NOW_PLAYING_PACKAGE_30)
        .filter { packageVersion(it) != null }
    val intents = pkgs.map { Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:$it".toUri()) } + Intent(Settings.ACTION_SETTINGS)
    return startFirstAvailable(*intents.toTypedArray())
}

/** "Pixel 6 or newer" explanation with the button to the Now Playing app settings. */
@Composable
fun ModernPixelNote(modifier: Modifier = Modifier, onlyIfModern: Boolean = true) {
    val context = LocalContext.current
    val show = remember { !onlyIfModern || context.isModernNowPlaying() }
    if (!show) return
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.np2026_title), style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
            Text(stringResource(R.string.np2026_body), style = MaterialTheme.typography.bodyMedium)
            OutlinedButton(onClick = { context.openNowPlayingSettings() }) { Text(stringResource(R.string.action_open_now_playing)) }
        }
    }
}

package com.jaime.addtracksspotifynowplaying.ui.settings

import com.jaime.addtracksspotifynowplaying.ui.components.ModernPixelNote
import com.jaime.addtracksspotifynowplaying.core.NotificationFilter
import com.jaime.addtracksspotifynowplaying.ui.packageVersion
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.ConnectivityManager
import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jaime.addtracksspotifynowplaying.BuildConfig
import com.jaime.addtracksspotifynowplaying.GetNowPlayingNotifications
import com.jaime.addtracksspotifynowplaying.R
import com.jaime.addtracksspotifynowplaying.core.Diagnostics
import com.jaime.addtracksspotifynowplaying.core.DiagnosticsInput
import com.jaime.addtracksspotifynowplaying.ui.DeviceStatus
import com.jaime.addtracksspotifynowplaying.ui.Links
import com.jaime.addtracksspotifynowplaying.ui.components.SubScreen
import com.jaime.addtracksspotifynowplaying.ui.isNowPlayingProviderInstalled
import com.jaime.addtracksspotifynowplaying.ui.openUrl
import com.jaime.addtracksspotifynowplaying.ui.rememberDeviceStatus
import com.jaime.addtracksspotifynowplaying.ui.toast
import java.util.Locale

@Composable
fun HelpScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    SubScreen(stringResource(R.string.row_how_title), onBack) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Heading(stringResource(R.string.help_how_title))
            Text(stringResource(R.string.help_how_body), style = MaterialTheme.typography.bodyLarge)
            Heading(stringResource(R.string.faq_title))
            // Always shown here: the 2026 Now Playing change is the most likely "no songs" cause on Pixel 6+.
            ModernPixelNote(onlyIfModern = false)
            listOf(
                R.string.faq_q1 to R.string.faq_a1,
                R.string.faq_q2 to R.string.faq_a2,
                R.string.faq_q3 to R.string.faq_a3,
                R.string.faq_q4 to R.string.faq_a4,
                R.string.faq_q5 to R.string.faq_a5,
            ).forEach { (q, a) ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(stringResource(q), style = MaterialTheme.typography.titleSmall, modifier = Modifier.semantics { heading() })
                        Text(stringResource(a), style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
            Button(onClick = { context.openUrl(Links.REPORT_SONGS) }) { Text(stringResource(R.string.row_report_title)) }
        }
    }
}

@Composable
private fun Heading(text: String) {
    Text(text, style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
}

@Composable
fun DiagnosticsScreen(viewModel: SettingsViewModel, onBack: () -> Unit) {
    val context = LocalContext.current
    val state by viewModel.state.collectAsStateWithLifecycle()
    val device = rememberDeviceStatus()
    val copied = stringResource(R.string.copied)

    SubScreen(stringResource(R.string.row_diagnostics_title), onBack) {
        val s = state ?: return@SubScreen
        val report = Diagnostics.build(diagnosticsInput(context, s, device))
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(R.string.diagnostics_intro), style = MaterialTheme.typography.bodyMedium)
            Card(Modifier.fillMaxWidth()) {
                SelectionContainer {
                    Text(
                        report,
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        modifier = Modifier.padding(12.dp),
                    )
                }
            }
            Button(onClick = {
                context.getSystemService(ClipboardManager::class.java)
                    ?.setPrimaryClip(ClipData.newPlainText("Now Playing to Spotify diagnostics", report))
                // Android 13+ shows its own confirmation.
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) context.toast(copied)
            }) { Text(stringResource(R.string.copy)) }
        }
    }
}

private fun diagnosticsInput(context: Context, s: SettingsUiState, device: DeviceStatus): DiagnosticsInput {
    val now = System.currentTimeMillis()
    fun minutesAgo(t: Long?) = t?.let { ((now - it) / 60_000).coerceAtLeast(0) }
    return DiagnosticsInput(
        appVersion = "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
        buildType = BuildConfig.BUILD_TYPE,
        androidRelease = Build.VERSION.RELEASE,
        sdkInt = Build.VERSION.SDK_INT,
        device = "${Build.MANUFACTURER} ${Build.MODEL}",
        language = Locale.getDefault().language,
        listenerAllowed = device.listenerEnabled,
        listenerBound = GetNowPlayingNotifications.isConnected,
        nowPlayingProviderInstalled = context.isNowPlayingProviderInstalled(),
        nowPlayingLikely = device.nowPlayingLikely,
        nowPlayingSeenMinutesAgo = minutesAgo(s.settings.nowPlayingSeenAt),
        detection = s.settings.detection,
        unmatchedChannels = s.settings.unmatchedChannels.size,
        spotifyConnected = s.settings.spotifyEnabled,
        playlistLinked = s.settings.playlist != null,
        playlistTracks = s.settings.playlist?.trackTotal,
        lastSyncMinutesAgo = minutesAgo(s.settings.lastSyncAt),
        historySize = s.historySize,
        batteryOptimized = !device.ignoringBatteryOptimizations,
        online = context.getSystemService(ConnectivityManager::class.java)?.activeNetwork != null,
        nowPlayingAppVersion = context.packageVersion(NotificationFilter.NOW_PLAYING_APP_PACKAGE),
        asiVersion = context.packageVersion(NotificationFilter.NOW_PLAYING_PACKAGE_30),
        lastMatch = s.settings.lastMatch,
        lastRejected = s.settings.lastRejected,
        reviewPending = s.settings.reviewCandidates.size,
    )
}

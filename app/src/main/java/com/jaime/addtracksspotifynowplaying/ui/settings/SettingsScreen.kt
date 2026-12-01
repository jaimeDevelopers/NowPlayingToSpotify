package com.jaime.addtracksspotifynowplaying.ui.settings

import android.os.Build
import android.text.format.DateUtils
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Email
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jaime.addtracksspotifynowplaying.BuildConfig
import com.jaime.addtracksspotifynowplaying.R
import com.jaime.addtracksspotifynowplaying.core.DetectionConfig
import com.jaime.addtracksspotifynowplaying.ui.Links
import com.jaime.addtracksspotifynowplaying.ui.ManualInstructionsDialog
import com.jaime.addtracksspotifynowplaying.ui.ScrollableTextDialog
import com.jaime.addtracksspotifynowplaying.ui.appDetailsIntent
import com.jaime.addtracksspotifynowplaying.ui.components.ConfirmDialog
import com.jaime.addtracksspotifynowplaying.ui.components.SectionHeader
import com.jaime.addtracksspotifynowplaying.ui.components.SettingsRow
import com.jaime.addtracksspotifynowplaying.ui.components.SubScreen
import com.jaime.addtracksspotifynowplaying.ui.components.TextInputDialog
import com.jaime.addtracksspotifynowplaying.ui.openBatterySettings
import com.jaime.addtracksspotifynowplaying.ui.openNotificationAccess
import com.jaime.addtracksspotifynowplaying.ui.openStoreListing
import com.jaime.addtracksspotifynowplaying.ui.openUrl
import com.jaime.addtracksspotifynowplaying.ui.rememberDeviceStatus
import com.jaime.addtracksspotifynowplaying.ui.sendEmail
import com.jaime.addtracksspotifynowplaying.ui.spotify.rememberSpotifyLogin
import com.jaime.addtracksspotifynowplaying.ui.startActivitySafely

private enum class SettingsDialog { NONE, DISCONNECT, RENAME, RESET_HISTORY, PRIVACY, MANUAL_ACCESS, MANUAL_BATTERY }

@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    onBack: () -> Unit,
    onOpenDetection: () -> Unit,
    onOpenDetect: () -> Unit,
    onOpenHelp: () -> Unit,
    onOpenDiagnostics: () -> Unit,
    onReportWrongSong: () -> Unit = {},
) {
    val context = LocalContext.current
    val state by viewModel.state.collectAsStateWithLifecycle()
    val device = rememberDeviceStatus()
    val login = rememberSpotifyLogin()
    var dialog by rememberSaveable { mutableStateOf(SettingsDialog.NONE) }
    val dismiss = { dialog = SettingsDialog.NONE }

    SubScreen(stringResource(R.string.settings), onBack) {
        val s = state ?: return@SubScreen
        val settings = s.settings
        val connected = settings.spotifyEnabled

        when (dialog) {
            SettingsDialog.DISCONNECT -> ConfirmDialog(
                stringResource(R.string.disconnect_title), stringResource(R.string.disconnect_body),
                stringResource(R.string.action_disconnect), viewModel::disconnect, dismiss,
            )
            SettingsDialog.RESET_HISTORY -> ConfirmDialog(
                stringResource(R.string.reset_confirm_title), stringResource(R.string.reset_confirm_body),
                stringResource(R.string.reset), viewModel::resetHistory, dismiss,
            )
            SettingsDialog.RENAME -> TextInputDialog(
                title = stringResource(R.string.row_playlist_name_title),
                label = stringResource(R.string.row_playlist_name_title),
                initial = settings.playlistName,
                validate = { null }, // empty = "<year> Now Playing", as before
                onConfirm = viewModel::renamePlaylist,
                onDismiss = dismiss,
            )
            SettingsDialog.PRIVACY -> ScrollableTextDialog(
                stringResource(R.string.row_privacy_title), stringResource(R.string.privacy_text), dismiss,
            )
            SettingsDialog.MANUAL_ACCESS -> ManualInstructionsDialog(stringResource(R.string.manual_listener), dismiss)
            SettingsDialog.MANUAL_BATTERY -> ManualInstructionsDialog(stringResource(R.string.manual_battery), dismiss)
            SettingsDialog.NONE -> Unit
        }

        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            // 1. Account
            SectionHeader(stringResource(R.string.section_account))
            SettingsRow(
                icon = Icons.Outlined.AccountCircle,
                title = stringResource(R.string.row_spotify_title),
                summary = null,
                state = when {
                    !connected -> stringResource(R.string.state_not_connected)
                    s.settings.needsReconnect -> stringResource(R.string.state_reconnect)
                    s.accountName != null -> stringResource(R.string.state_connected_as, s.accountName)
                    else -> stringResource(R.string.state_connected)
                },
                onClick = { if (connected && !s.settings.needsReconnect) dialog = SettingsDialog.DISCONNECT else login() },
            )

            // 2. Notification access
            HorizontalDivider(Modifier.padding(top = 8.dp))
            SectionHeader(stringResource(R.string.section_access))
            SettingsRow(
                icon = Icons.Outlined.Notifications,
                title = stringResource(R.string.row_access_title),
                summary = null,
                state = stringResource(if (device.listenerEnabled) R.string.state_allowed else R.string.state_not_allowed),
                onClick = { if (!context.openNotificationAccess()) dialog = SettingsDialog.MANUAL_ACCESS },
            )
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !device.listenerEnabled) {
                SettingsRow(
                    icon = Icons.Outlined.Lock,
                    title = stringResource(R.string.settings_restricted_title),
                    summary = stringResource(R.string.settings_restricted_summary),
                    onClick = { if (!context.startActivitySafely(context.appDetailsIntent())) dialog = SettingsDialog.MANUAL_ACCESS },
                )
            }
            SettingsRow(
                icon = Icons.Outlined.Warning,
                title = stringResource(R.string.row_battery_title),
                summary = null,
                state = stringResource(
                    if (device.ignoringBatteryOptimizations) R.string.state_battery_unrestricted else R.string.state_battery_optimized,
                ),
                onClick = { if (!context.openBatterySettings()) dialog = SettingsDialog.MANUAL_BATTERY },
            )

            // 3. Playlist
            HorizontalDivider(Modifier.padding(top = 8.dp))
            SectionHeader(stringResource(R.string.section_playlist))
            SettingsRow(
                icon = Icons.Outlined.Edit,
                title = stringResource(R.string.row_playlist_name_title),
                summary = null,
                state = settings.playlistName,
                onClick = { dialog = SettingsDialog.RENAME },
            )
            SettingsRow(
                icon = Icons.Outlined.Refresh,
                title = stringResource(R.string.row_sync_title),
                summary = null,
                state = when {
                    s.syncing -> stringResource(R.string.state_syncing)
                    !connected -> stringResource(R.string.state_connect_first)
                    settings.lastSyncAt != null -> stringResource(
                        R.string.state_last_sync,
                        DateUtils.getRelativeTimeSpanString(settings.lastSyncAt).toString(),
                    )
                    else -> stringResource(R.string.state_never_synced)
                },
                onClick = if (connected && !s.syncing) ({ viewModel.sync(source = "settings") }) else null,
                trailing = if (s.syncing) ({ CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp) }) else null,
            )
            SettingsRow(
                icon = Icons.Outlined.Delete,
                title = stringResource(R.string.row_reset_title),
                summary = stringResource(R.string.row_reset_summary),
                onClick = { dialog = SettingsDialog.RESET_HISTORY },
            )

            // 4. Detection
            HorizontalDivider(Modifier.padding(top = 8.dp))
            SectionHeader(stringResource(R.string.section_detection))
            SettingsRow(
                icon = Icons.Outlined.Settings,
                title = stringResource(R.string.row_detection_title),
                summary = null,
                state = detectionState(settings.detection),
                onClick = onOpenDetection,
            )
            SettingsRow(
                icon = Icons.Outlined.Search,
                title = stringResource(R.string.action_detect),
                summary = stringResource(R.string.row_detect_summary),
                onClick = onOpenDetect,
            )

            // 5. Help
            HorizontalDivider(Modifier.padding(top = 8.dp))
            SectionHeader(stringResource(R.string.section_help))
            SettingsRow(
                icon = Icons.Outlined.Info,
                title = stringResource(R.string.row_how_title),
                summary = stringResource(R.string.row_how_summary),
                onClick = onOpenHelp,
            )
            // In-app report (preview, then copy or email). The public spreadsheet stays on the Help screen.
            SettingsRow(
                icon = Icons.AutoMirrored.Filled.Send,
                title = stringResource(R.string.row_report_wrong_title),
                summary = stringResource(R.string.row_report_wrong_summary),
                onClick = onReportWrongSong,
            )
            // Secondary: the public spreadsheet some users already know.
            SettingsRow(
                icon = Icons.AutoMirrored.Filled.List,
                title = stringResource(R.string.row_report_sheet_title),
                summary = stringResource(R.string.row_report_sheet_summary),
                onClick = { context.openUrl(Links.REPORT_SONGS) },
            )
            SettingsRow(
                icon = Icons.Outlined.Build,
                title = stringResource(R.string.row_diagnostics_title),
                summary = stringResource(R.string.row_diagnostics_summary),
                onClick = onOpenDiagnostics,
            )

            // 6. About & support
            HorizontalDivider(Modifier.padding(top = 8.dp))
            SectionHeader(stringResource(R.string.section_about))
            SettingsRow(
                icon = Icons.AutoMirrored.Filled.List,
                title = stringResource(R.string.row_version_title),
                summary = "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                onClick = null,
            )
            SettingsRow(
                icon = Icons.Outlined.Lock,
                title = stringResource(R.string.row_privacy_title),
                summary = stringResource(R.string.row_privacy_summary),
                onClick = { dialog = SettingsDialog.PRIVACY },
            )
            SettingsRow(
                icon = Icons.Outlined.Share,
                title = stringResource(R.string.row_source_title),
                summary = stringResource(R.string.row_source_summary),
                onClick = { context.openUrl(Links.GITHUB) },
            )
            SettingsRow(
                icon = Icons.Outlined.Email,
                title = stringResource(R.string.row_email_title),
                summary = stringResource(R.string.row_email_summary),
                onClick = { context.sendEmail(Links.EMAIL) },
            )
            SettingsRow(
                icon = Icons.Outlined.Star,
                title = stringResource(R.string.row_review_title),
                summary = stringResource(R.string.row_review_summary),
                onClick = { context.openStoreListing() },
            )
            SettingsRow(
                icon = Icons.Outlined.FavoriteBorder,
                title = stringResource(R.string.row_donate_title),
                summary = stringResource(R.string.row_donate_summary),
                onClick = { context.openUrl(Links.PAYPAL) },
            )
        }
    }
}

@Composable
fun detectionState(config: DetectionConfig): String = when {
    config == DetectionConfig.DEFAULT -> stringResource(R.string.state_detection_default)
    config.channels.isEmpty() -> stringResource(R.string.state_detection_custom_any, config.packages.size)
    else -> stringResource(R.string.state_detection_custom, config.packages.size, config.channels.size)
}

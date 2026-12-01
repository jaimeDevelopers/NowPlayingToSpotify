package com.jaime.addtracksspotifynowplaying.ui.settings

import android.os.Build
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.jaime.addtracksspotifynowplaying.R
import com.jaime.addtracksspotifynowplaying.appContainer
import com.jaime.addtracksspotifynowplaying.ui.Links
import com.jaime.addtracksspotifynowplaying.ui.ManualInstructionsDialog
import com.jaime.addtracksspotifynowplaying.ui.appDetailsIntent
import com.jaime.addtracksspotifynowplaying.ui.openNotificationListenerSettings
import com.jaime.addtracksspotifynowplaying.ui.openStoreListing
import com.jaime.addtracksspotifynowplaying.ui.openUrl
import com.jaime.addtracksspotifynowplaying.ui.rememberDeviceStatus
import com.jaime.addtracksspotifynowplaying.ui.sendEmail
import com.jaime.addtracksspotifynowplaying.ui.startActivitySafely
import com.jaime.addtracksspotifynowplaying.ui.toast
import kotlinx.coroutines.launch

/** Original SettingsActivity/PreferenceFragment (disabled placeholder entries removed). */
@Composable
fun SettingsScreen(onConnectSpotify: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val status = rememberDeviceStatus()
    var showManual by rememberSaveable { mutableStateOf(false) }
    val notGranted = stringResource(R.string.permission_not_granted)
    val granted = stringResource(R.string.permission_granted)
    val enableService = stringResource(R.string.enable_music_service)

    if (showManual) ManualInstructionsDialog(stringResource(R.string.manual_listener)) { showManual = false }

    Column(modifier.verticalScroll(rememberScrollState())) {
        Entry(R.string.settings_info_title, R.string.settings_info_summary, onClick = null)

        Header(R.string.settings_music_service)
        Entry(R.string.settings_spotify_title, R.string.settings_spotify_summary, onConnectSpotify)

        Header(R.string.settings_listener_category)
        Entry(R.string.settings_listener_title, R.string.settings_listener_summary) {
            scope.launch {
                if (context.appContainer.settings.current().spotifyEnabled) {
                    context.toast(if (status.listenerEnabled) granted else notGranted)
                    // Detail toggle (API 30+) -> listener list -> App info -> manual instructions.
                    if (!context.openNotificationListenerSettings()) showManual = true
                } else {
                    context.toast(enableService)
                }
            }
        }
        // Android 13+ "restricted settings" for sideloaded apps; irrelevant below API 33.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !status.listenerEnabled) {
            Entry(R.string.settings_restricted_title, R.string.settings_restricted_summary) {
                if (!context.startActivitySafely(context.appDetailsIntent())) showManual = true
            }
        }

        Header(R.string.settings_others)
        Entry(R.string.settings_report_title, R.string.settings_report_summary) { context.openUrl(Links.REPORT_SONGS) }
        Entry(R.string.settings_coffee_title, R.string.settings_coffee_summary) { context.openUrl(Links.PAYPAL) }
        Entry(R.string.settings_email_title, R.string.settings_email_summary) { context.sendEmail(Links.EMAIL) }
        Entry(R.string.settings_review_title, R.string.settings_review_summary) { context.openStoreListing() }
        Entry(R.string.settings_code_title, R.string.settings_code_summary) { context.openUrl(Links.GITHUB) }
    }
}

@Composable
private fun Header(title: Int) {
    HorizontalDivider()
    Text(
        stringResource(title),
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp).semantics { heading() },
    )
}

@Composable
private fun Entry(title: Int, summary: Int, onClick: (() -> Unit)?) {
    ListItem(
        headlineContent = { Text(stringResource(title)) },
        supportingContent = { Text(stringResource(summary)) },
        modifier = Modifier.fillMaxWidth().let { if (onClick != null) it.clickable(onClick = onClick) else it },
    )
}

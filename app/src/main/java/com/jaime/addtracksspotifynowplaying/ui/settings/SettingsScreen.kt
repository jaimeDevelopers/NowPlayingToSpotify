package com.jaime.addtracksspotifynowplaying.ui.settings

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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.jaime.addtracksspotifynowplaying.R
import com.jaime.addtracksspotifynowplaying.appContainer
import com.jaime.addtracksspotifynowplaying.ui.Links
import com.jaime.addtracksspotifynowplaying.ui.isNotificationListenerEnabled
import com.jaime.addtracksspotifynowplaying.ui.openNotificationListenerSettings
import com.jaime.addtracksspotifynowplaying.ui.openStoreListing
import com.jaime.addtracksspotifynowplaying.ui.openUrl
import com.jaime.addtracksspotifynowplaying.ui.sendEmail
import com.jaime.addtracksspotifynowplaying.ui.toast
import kotlinx.coroutines.launch

/** Original SettingsActivity/PreferenceFragment (disabled placeholder entries removed). */
@Composable
fun SettingsScreen(onConnectSpotify: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val notGranted = stringResource(R.string.permission_not_granted)
    val granted = stringResource(R.string.permission_granted)
    val enableService = stringResource(R.string.enable_music_service)

    Column(modifier.verticalScroll(rememberScrollState())) {
        Entry(R.string.settings_info_title, R.string.settings_info_summary, onClick = null)

        Header(R.string.settings_music_service)
        Entry(R.string.settings_spotify_title, R.string.settings_spotify_summary, onConnectSpotify)

        Header(R.string.settings_listener_category)
        Entry(R.string.settings_listener_title, R.string.settings_listener_summary) {
            scope.launch {
                if (context.appContainer.settings.current().spotifyEnabled) {
                    context.toast(if (context.isNotificationListenerEnabled()) granted else notGranted)
                    context.openNotificationListenerSettings()
                } else {
                    context.toast(enableService)
                }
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
        modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp),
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

package com.jaime.addtracksspotifynowplaying.ui.onboarding

import com.jaime.addtracksspotifynowplaying.ui.components.ModernPixelNote
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jaime.addtracksspotifynowplaying.R
import com.jaime.addtracksspotifynowplaying.ui.ManualInstructionsDialog
import com.jaime.addtracksspotifynowplaying.ui.components.SubScreen
import com.jaime.addtracksspotifynowplaying.ui.openNotificationAccess
import com.jaime.addtracksspotifynowplaying.ui.rememberDeviceStatus
import com.jaime.addtracksspotifynowplaying.ui.settings.SettingsViewModel
import com.jaime.addtracksspotifynowplaying.ui.spotify.rememberSpotifyLogin

/** Setup checklist (replaces the old launch dialog). Each step shows its live state and one action. */
@Composable
fun OnboardingScreen(viewModel: SettingsViewModel, onDone: () -> Unit) {
    val context = LocalContext.current
    val state by viewModel.state.collectAsStateWithLifecycle()
    val device = rememberDeviceStatus()
    val login = rememberSpotifyLogin()
    var manual by rememberSaveable { mutableStateOf(false) }
    if (manual) ManualInstructionsDialog(stringResource(R.string.manual_listener)) { manual = false }

    SubScreen(stringResource(R.string.onboarding_title), onDone) {
        val s = state ?: return@SubScreen
        val connected = s.settings.spotifyEnabled && !s.settings.needsReconnect
        val synced = s.settings.lastSyncAt != null || s.settings.playlist != null
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(R.string.onboarding_intro), style = MaterialTheme.typography.bodyLarge)
            Step(stringResource(R.string.step_spotify_title), stringResource(R.string.step_spotify_body), done = connected) {
                Button(onClick = login) { Text(stringResource(R.string.action_connect)) }
            }
            Step(stringResource(R.string.step_access_title), stringResource(R.string.step_access_body), done = device.listenerEnabled) {
                Button(onClick = { if (!context.openNotificationAccess()) manual = true }) {
                    Text(stringResource(R.string.action_open_access))
                }
            }
            ModernPixelNote()
            Step(
                stringResource(R.string.step_sync_title),
                stringResource(R.string.step_sync_body, s.settings.playlistName),
                done = synced && !s.syncing,
            ) {
                if (s.syncing) {
                    CircularProgressIndicator(Modifier.size(24.dp))
                } else {
                    OutlinedButton(onClick = { viewModel.sync(source = "onboarding") }, enabled = connected) { Text(stringResource(R.string.action_sync)) }
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val complete = connected && device.listenerEnabled
                if (complete) {
                    Button(onClick = onDone) { Text(stringResource(R.string.onboarding_finish)) }
                } else {
                    TextButton(onClick = onDone) { Text(stringResource(R.string.onboarding_later)) }
                }
            }
        }
    }
}

@Composable
private fun Step(title: String, body: String, done: Boolean, action: @Composable () -> Unit) {
    val doneText = stringResource(R.string.step_done)
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        modifier = Modifier.fillMaxWidth().semantics(mergeDescendants = false) { if (done) stateDescription = doneText },
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
            Text(body, style = MaterialTheme.typography.bodyMedium)
            if (done) {
                FlowRow(verticalArrangement = Arrangement.Center, itemVerticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Text(doneText, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(start = 8.dp))
                }
            } else {
                action()
            }
        }
    }
}

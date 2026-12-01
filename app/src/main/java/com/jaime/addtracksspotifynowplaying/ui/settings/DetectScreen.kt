package com.jaime.addtracksspotifynowplaying.ui.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jaime.addtracksspotifynowplaying.NotificationDetector
import com.jaime.addtracksspotifynowplaying.NotificationDetector.Candidate
import com.jaime.addtracksspotifynowplaying.R
import com.jaime.addtracksspotifynowplaying.appContainer
import com.jaime.addtracksspotifynowplaying.ui.components.SubScreen
import com.jaime.addtracksspotifynowplaying.ui.openNotificationAccess
import com.jaime.addtracksspotifynowplaying.ui.rememberDeviceStatus
import com.jaime.addtracksspotifynowplaying.ui.toast
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun DetectScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val container = context.appContainer
    val detector = container.detector
    val state by detector.state.collectAsStateWithLifecycle()
    val device = rememberDeviceStatus()
    val scope = rememberCoroutineScope()
    val addedText = stringResource(R.string.detect_added)

    // Nothing outlives this screen: masked previews are discarded when leaving.
    DisposableEffect(Unit) { onDispose { detector.reset() } }
    LaunchedEffect(device.listenerEnabled) {
        if (device.listenerEnabled && detector.state.value is NotificationDetector.State.Idle) container.startDetection()
    }

    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(state) {
        while (state is NotificationDetector.State.Listening) {
            now = System.currentTimeMillis()
            delay(1_000)
        }
    }

    SubScreen(stringResource(R.string.action_detect), onBack) {
        val candidates = when (val s = state) {
            is NotificationDetector.State.Listening -> s.candidates
            is NotificationDetector.State.Finished -> s.candidates
            NotificationDetector.State.Idle -> emptyList()
        }
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item { Text(stringResource(R.string.detect_intro), style = MaterialTheme.typography.bodyMedium) }
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    when {
                        !device.listenerEnabled -> {
                            Text(stringResource(R.string.detect_access_off), style = MaterialTheme.typography.titleSmall)
                            Button(onClick = { context.openNotificationAccess() }) { Text(stringResource(R.string.action_open_access)) }
                        }
                        state is NotificationDetector.State.Listening -> {
                            val left = (((state as NotificationDetector.State.Listening).endsAt - now) / 1000).coerceAtLeast(0)
                            Text(
                                stringResource(R.string.detect_listening, left.toInt()),
                                style = MaterialTheme.typography.titleSmall,
                                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                            )
                            LinearProgressIndicator(Modifier.fillMaxWidth())
                            OutlinedButton(onClick = detector::finish) { Text(stringResource(R.string.detect_stop)) }
                        }
                        else -> {
                            if (state is NotificationDetector.State.Finished) {
                                Text(stringResource(R.string.detect_finished), style = MaterialTheme.typography.titleSmall)
                            }
                            Button(onClick = container::startDetection) { Text(stringResource(R.string.detect_start)) }
                        }
                    }
                }
            }
            if (candidates.isEmpty() && device.listenerEnabled) {
                item { Text(stringResource(R.string.detect_none), style = MaterialTheme.typography.bodyMedium) }
            }
            items(candidates, key = { it.packageName + "|" + it.channelId }) { candidate ->
                CandidateCard(
                    candidate = candidate,
                    preselected = candidate == candidates.first() && candidate.likelihood >= 2,
                    onUse = {
                        scope.launch {
                            container.settings.acceptDetected(candidate.packageName, candidate.channelId)
                            context.toast(addedText)
                        }
                    },
                )
            }
        }
    }
}

/** Informational label (not interactive, so TalkBack does not announce a button). */
@Composable
private fun Tag(text: String) {
    Surface(shape = MaterialTheme.shapes.small, color = MaterialTheme.colorScheme.secondaryContainer) {
        Text(text, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
    }
}

@Composable
private fun CandidateCard(candidate: Candidate, preselected: Boolean, onUse: () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = if (preselected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
        ),
        border = if (preselected) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (candidate.maskedTitle.isNotEmpty()) Text(candidate.maskedTitle, style = MaterialTheme.typography.titleMedium)
            Text(candidate.packageName, style = MaterialTheme.typography.bodyMedium)
            Text(
                candidate.channelId ?: stringResource(R.string.detect_channel_unknown),
                style = MaterialTheme.typography.bodySmall,
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (preselected) Tag(stringResource(R.string.detect_likely))
                if (candidate.accepted) Tag(stringResource(R.string.detect_accepted))
                candidate.category?.let { Tag(it) }
                Tag(stringResource(R.string.detect_seen_times, candidate.count))
            }
            if (!candidate.accepted) {
                if (preselected) {
                    Button(onClick = onUse) { Text(stringResource(R.string.detect_use)) }
                } else {
                    OutlinedButton(onClick = onUse) { Text(stringResource(R.string.detect_use)) }
                }
            }
        }
    }
}

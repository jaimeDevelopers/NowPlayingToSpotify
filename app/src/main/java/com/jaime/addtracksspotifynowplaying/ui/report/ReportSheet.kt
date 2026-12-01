package com.jaime.addtracksspotifynowplaying.ui.report

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jaime.addtracksspotifynowplaying.R
import com.jaime.addtracksspotifynowplaying.appContainer
import com.jaime.addtracksspotifynowplaying.core.WrongSongReport
import com.jaime.addtracksspotifynowplaying.core.WrongSongReport.Reason
import com.jaime.addtracksspotifynowplaying.data.db.Song
import com.jaime.addtracksspotifynowplaying.data.report.DeviceFacts
import com.jaime.addtracksspotifynowplaying.data.report.ReportSources
import com.jaime.addtracksspotifynowplaying.data.settings.Settings
import com.jaime.addtracksspotifynowplaying.ui.Links
import kotlinx.coroutines.flow.flowOf

/** Report for one history row ([songId]) or, with null, a report not tied to a song. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReportSheet(songId: Int?, onDismiss: () -> Unit) {
    val container = LocalContext.current.appContainer
    val song by remember(songId) { songId?.let { container.songs.observe(it) } ?: flowOf(null) }
        .collectAsStateWithLifecycle(null)
    val settings by container.settings.settings.collectAsStateWithLifecycle(null)
    val account by container.spotify.accountName.collectAsStateWithLifecycle()
    val s = settings ?: return

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        modifier = Modifier.testTag(TAG_SHEET),
    ) {
        ReportContent(song = song, songExpected = songId != null, settings = s, accountName = account)
    }
}

/** Sheet body, separate from the sheet so it can be tested and previewed on its own. */
@Composable
fun ReportContent(
    song: Song?,
    songExpected: Boolean,
    settings: Settings,
    accountName: String?,
    device: DeviceFacts = LocalContext.current.let { ctx -> remember { DeviceFacts.current(ctx) } },
    onCopy: ((String) -> Unit)? = null,
    onSend: ((subject: String, body: String) -> Unit)? = null,
) {
    val context = LocalContext.current
    var reason by rememberSaveable { mutableStateOf<Reason?>(null) }
    var comment by rememberSaveable { mutableStateOf("") }
    val report = remember(song, settings, reason, comment, accountName, device) {
        reason?.let { WrongSongReport.build(ReportSources.input(song, settings, device, it, comment, accountName)) }
    }
    val subject = WrongSongReport.subject(device.appVersionName)

    Column(
        Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(stringResource(R.string.report_title), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.semantics { heading() })
        Text(
            if (songExpected) song?.nowPlayingSong.orEmpty() else stringResource(R.string.report_general_subtitle),
            style = MaterialTheme.typography.bodyMedium,
        )

        Text(stringResource(R.string.report_question), style = MaterialTheme.typography.titleSmall, modifier = Modifier.semantics { heading() })
        Column(Modifier.selectableGroup()) {
            Reason.entries.forEach { r ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .selectable(selected = reason == r, onClick = { reason = r }, role = Role.RadioButton)
                        .testTag("reason_${r.code}"),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = reason == r, onClick = null)
                    Text(stringResource(r.label()), modifier = Modifier.padding(start = 12.dp, top = 8.dp, bottom = 8.dp))
                }
            }
        }

        OutlinedTextField(
            value = comment,
            onValueChange = { comment = it.take(WrongSongReport.MAX_COMMENT) },
            label = { Text(stringResource(R.string.report_comment_label)) },
            supportingText = { Text(stringResource(R.string.report_comment_counter, comment.length, WrongSongReport.MAX_COMMENT)) },
            minLines = 2,
            modifier = Modifier.fillMaxWidth().testTag(TAG_COMMENT),
        )

        Text(stringResource(R.string.report_preview_title), style = MaterialTheme.typography.titleSmall, modifier = Modifier.semantics { heading() })
        Surface(color = MaterialTheme.colorScheme.surfaceContainerHighest, shape = MaterialTheme.shapes.medium) {
            SelectionContainer {
                Text(
                    report ?: stringResource(R.string.report_choose_reason),
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = if (report != null) FontFamily.Monospace else null),
                    modifier = Modifier.padding(12.dp).testTag(TAG_PREVIEW),
                )
            }
        }
        Text(stringResource(R.string.report_privacy_note), style = MaterialTheme.typography.bodySmall)

        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = { report?.let { onCopy?.invoke(it) ?: ReportSender.copy(context, it) } },
                enabled = report != null,
                modifier = Modifier.testTag(TAG_COPY),
            ) { Text(stringResource(R.string.copy)) }
            Button(
                onClick = { report?.let { onSend?.invoke(subject, it) ?: ReportSender.send(context, Links.EMAIL, subject, it) } },
                enabled = report != null,
                modifier = Modifier.testTag(TAG_SEND),
            ) { Text(stringResource(R.string.report_send_email)) }
        }
    }
}

fun Reason.label(): Int = when (this) {
    Reason.DIFFERENT_SONG -> R.string.report_reason_different
    Reason.WRONG_VERSION -> R.string.report_reason_version
    Reason.NOT_FOUND -> R.string.report_reason_not_found
    Reason.ADDED_TWICE -> R.string.report_reason_twice
    Reason.OTHER -> R.string.report_reason_other
}

const val TAG_SHEET = "report_sheet"
const val TAG_PREVIEW = "report_preview"
const val TAG_COMMENT = "report_comment"
const val TAG_COPY = "report_copy"
const val TAG_SEND = "report_send"

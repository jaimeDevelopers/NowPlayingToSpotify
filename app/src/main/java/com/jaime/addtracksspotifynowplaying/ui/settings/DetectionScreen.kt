package com.jaime.addtracksspotifynowplaying.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jaime.addtracksspotifynowplaying.R
import com.jaime.addtracksspotifynowplaying.core.DetectionInput
import com.jaime.addtracksspotifynowplaying.ui.components.ConfirmDialog
import com.jaime.addtracksspotifynowplaying.ui.components.SectionHeader
import com.jaime.addtracksspotifynowplaying.ui.components.SubScreen
import com.jaime.addtracksspotifynowplaying.ui.components.TextInputDialog

/** What the input dialog edits: a package or a channel, new (old = null) or replacing [old]. */
private data class EditTarget(val isPackage: Boolean, val old: String?)

@Composable
fun DetectionScreen(viewModel: SettingsViewModel, onBack: () -> Unit, onOpenDetect: () -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var editing by rememberSaveable { mutableStateOf<String?>(null) } // "p:<old>" / "c:<old>" / "p:" / "c:"
    var confirmReset by rememberSaveable { mutableStateOf(false) }

    SubScreen(stringResource(R.string.detection_title), onBack) {
        val config = state?.settings?.detection ?: return@SubScreen
        val target = editing?.let { EditTarget(isPackage = it.startsWith("p:"), old = it.substring(2).ifEmpty { null }) }

        target?.let { t ->
            val existing = (if (t.isPackage) config.packages else config.channels) - setOfNotNull(t.old)
            val errorEmpty = stringResource(R.string.error_empty)
            val errorFormat = stringResource(R.string.error_format)
            val errorDuplicate = stringResource(R.string.error_duplicate)
            val errorTooLong = stringResource(R.string.error_too_long)
            TextInputDialog(
                title = stringResource(
                    when {
                        t.old != null -> R.string.edit
                        t.isPackage -> R.string.action_add_package
                        else -> R.string.action_add_channel
                    },
                ),
                label = stringResource(if (t.isPackage) R.string.input_package_label else R.string.input_channel_label),
                initial = t.old.orEmpty(),
                validate = { input ->
                    val result = if (t.isPackage) DetectionInput.validatePackage(input, existing) else DetectionInput.validateChannel(input, existing)
                    when ((result as? DetectionInput.Result.Invalid)?.reason) {
                        null -> null
                        DetectionInput.Reason.EMPTY -> errorEmpty
                        DetectionInput.Reason.BAD_PACKAGE_FORMAT -> errorFormat
                        DetectionInput.Reason.DUPLICATE -> errorDuplicate
                        DetectionInput.Reason.TOO_LONG -> errorTooLong
                    }
                },
                onConfirm = { value ->
                    if (t.isPackage) viewModel.setPackages(existing + value) else viewModel.setChannels(existing + value)
                },
                onDismiss = { editing = null },
            )
        }
        if (confirmReset) {
            ConfirmDialog(
                stringResource(R.string.action_reset_defaults), stringResource(R.string.reset_defaults_confirm),
                stringResource(R.string.reset), viewModel::resetDetection,
            ) { confirmReset = false }
        }

        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            Text(
                stringResource(R.string.detection_intro),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(16.dp),
            )
            Button(onClick = onOpenDetect, modifier = Modifier.padding(horizontal = 16.dp)) {
                Icon(Icons.Outlined.Search, contentDescription = null)
                Text(stringResource(R.string.action_detect), Modifier.padding(start = 8.dp))
            }

            SectionHeader(stringResource(R.string.detection_packages))
            if (config.packages.isEmpty()) EmptyLine(stringResource(R.string.detection_no_packages))
            config.packages.sorted().forEach { pkg ->
                EditableRow(pkg, onEdit = { editing = "p:$pkg" }, onDelete = { viewModel.setPackages(config.packages - pkg) })
            }
            TextButton(onClick = { editing = "p:" }, modifier = Modifier.padding(horizontal = 8.dp)) {
                Text(stringResource(R.string.action_add_package))
            }

            HorizontalDivider(Modifier.padding(top = 8.dp))
            SectionHeader(stringResource(R.string.detection_channels))
            if (config.channels.isEmpty()) EmptyLine(stringResource(R.string.detection_channels_any))
            config.channels.sorted().forEach { channel ->
                EditableRow(channel, onEdit = { editing = "c:$channel" }, onDelete = { viewModel.setChannels(config.channels - channel) })
            }
            TextButton(onClick = { editing = "c:" }, modifier = Modifier.padding(horizontal = 8.dp)) {
                Text(stringResource(R.string.action_add_channel))
            }

            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            FlowRow(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { confirmReset = true }, enabled = config != viewModel.defaultDetection) {
                    Text(stringResource(R.string.action_reset_defaults))
                }
            }
        }
    }
}

@Composable
private fun EmptyLine(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
}

@Composable
private fun EditableRow(value: String, onEdit: () -> Unit, onDelete: () -> Unit) {
    ListItem(
        headlineContent = { Text(value, style = MaterialTheme.typography.bodyMedium) },
        trailingContent = {
            Row {
                IconButton(onClick = onEdit) { Icon(Icons.Outlined.Edit, contentDescription = stringResource(R.string.edit) + " " + value) }
                IconButton(onClick = onDelete) {
                    Icon(Icons.Outlined.Delete, contentDescription = stringResource(R.string.delete_item_description, value))
                }
            }
        },
        modifier = Modifier.fillMaxWidth(),
    )
}

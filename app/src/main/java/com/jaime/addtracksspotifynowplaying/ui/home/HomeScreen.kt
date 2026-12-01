package com.jaime.addtracksspotifynowplaying.ui.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey
import com.jaime.addtracksspotifynowplaying.R
import com.jaime.addtracksspotifynowplaying.data.db.Song
import com.jaime.addtracksspotifynowplaying.ui.isNotificationListenerEnabled
import com.jaime.addtracksspotifynowplaying.ui.toast

/**
 * Song history. On wide windows (unfolded foldables, tablets, landscape) it becomes a list-detail
 * layout; on compact windows tapping a song opens the detail screen.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    viewModel: HomeViewModel,
    twoPane: Boolean,
    selectedSongId: Int?,
    showSetupDialog: Boolean,
    onSetupDialogDismissed: () -> Unit,
    onSongClick: (Int) -> Unit,
    onOpenSettings: () -> Unit,
) {
    val context = LocalContext.current
    val songs = viewModel.songs.collectAsLazyPagingItems()

    if (showSetupDialog) {
        AlertDialog(
            onDismissRequest = onSetupDialogDismissed,
            title = { Text(stringResource(R.string.open_settings_title)) },
            text = { Text(stringResource(R.string.open_settings_message)) },
            confirmButton = {
                TextButton(onClick = { onSetupDialogDismissed(); onOpenSettings() }) {
                    Text(stringResource(R.string.open_settings_positive))
                }
            },
            dismissButton = {
                val remember = stringResource(R.string.remember_setup)
                TextButton(onClick = { onSetupDialogDismissed(); context.toast(remember) }) {
                    Text(stringResource(R.string.no))
                }
            },
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.app_name)) },
                actions = {
                    IconButton(onClick = onOpenSettings) {
                        Icon(painterResource(R.drawable.ic_settings), contentDescription = stringResource(R.string.settings))
                    }
                },
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = { viewModel.refresh(context.isNotificationListenerEnabled()) }) {
                Icon(painterResource(R.drawable.ic_baseline_refresh_24), contentDescription = stringResource(R.string.refresh))
            }
        },
    ) { padding ->
        Row(Modifier.fillMaxSize().padding(padding)) {
            Box(Modifier.weight(1f).fillMaxHeight()) {
                if (songs.itemCount == 0) {
                    Text(
                        stringResource(R.string.empty_history),
                        modifier = Modifier.align(Alignment.Center).padding(32.dp),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                }
                LazyColumn(
                    contentPadding = PaddingValues(8.dp, 8.dp, 8.dp, 88.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(songs.itemCount, key = songs.itemKey { it.id }) { index ->
                        val song = songs[index]
                        SongCard(song, selected = twoPane && song?.id == selectedSongId) { song?.let { onSongClick(it.id) } }
                    }
                }
            }
            if (twoPane) {
                VerticalDivider()
                Box(Modifier.weight(1f).fillMaxHeight()) {
                    if (selectedSongId == null) {
                        Text(
                            stringResource(R.string.select_song),
                            modifier = Modifier.align(Alignment.Center),
                            style = MaterialTheme.typography.bodyLarge,
                        )
                    } else {
                        val song by remember(selectedSongId) { viewModel.song(selectedSongId) }
                            .collectAsStateWithLifecycle(initialValue = null)
                        song?.let { SongDetailContent(it) }
                    }
                }
            }
        }
    }
}

@Composable
private fun SongCard(song: Song?, selected: Boolean, onClick: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth().clickable(enabled = song != null, onClick = onClick),
        colors = CardDefaults.cardColors(
            containerColor = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
        ),
    ) {
        Column(Modifier.padding(12.dp)) {
            Text(
                song?.nowPlayingSong ?: "No song",
                style = MaterialTheme.typography.titleLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                song?.streamingName.orEmpty(),
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** Original SongDetails activity content. */
@Composable
fun SongDetailContent(song: Song, modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        DetailField(stringResource(R.string.detail_recognized), song.nowPlayingSong)
        DetailField(stringResource(R.string.detail_added), song.streamingName)
        DetailField(stringResource(R.string.detail_when), song.date)
        DetailField(stringResource(R.string.detail_info), song.infoSearch)
    }
}

@Composable
private fun DetailField(label: String, value: String?) {
    Column(Modifier.padding(bottom = 8.dp)) {
        Text(label, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value.orEmpty(), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Normal)
    }
}

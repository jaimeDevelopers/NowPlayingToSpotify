package com.jaime.addtracksspotifynowplaying.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.jaime.addtracksspotifynowplaying.R
import com.jaime.addtracksspotifynowplaying.appContainer
import com.jaime.addtracksspotifynowplaying.ui.home.HomeScreen
import com.jaime.addtracksspotifynowplaying.ui.home.HomeViewModel
import com.jaime.addtracksspotifynowplaying.ui.home.SongDetailContent
import com.jaime.addtracksspotifynowplaying.ui.settings.SettingsScreen
import com.jaime.addtracksspotifynowplaying.ui.spotify.SpotifyScreen
import com.jaime.addtracksspotifynowplaying.ui.spotify.SpotifyViewModel

private const val HOME = "home"
private const val SETTINGS = "settings"
private const val SPOTIFY = "spotify"
private const val SONG_PREFIX = "song:"

/** Width from which the song list and the details are shown side by side. */
private val TwoPaneMinWidth = 600.dp

@Composable
fun NowPlayingUi() {
    val context = LocalContext.current
    val container = context.appContainer
    val homeViewModel = viewModel { HomeViewModel(container) }

    // Survives rotation, fold/unfold and process death.
    val backStack = rememberSaveable(
        saver = listSaver(save = { it.toList() }, restore = { it.toMutableStateList() }),
    ) { mutableStateListOf(HOME) }
    val top = backStack.last()
    BackHandler(enabled = backStack.size > 1) { backStack.removeAt(backStack.lastIndex) }

    // Original: the setup dialog is shown at launch while the listener is not enabled.
    var setupDialogDismissed by rememberSaveable { mutableStateOf(false) }
    val listenerEnabled = remember { context.isNotificationListenerEnabled() }
    val fold = rememberFoldingFeature()

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val twoPane = maxWidth >= TwoPaneMinWidth
        val selectedSongId = top.takeIf { it.startsWith(SONG_PREFIX) }?.removePrefix(SONG_PREFIX)?.toIntOrNull()
        val back: () -> Unit = { backStack.removeAt(backStack.lastIndex) }

        when {
            top == SETTINGS -> SecondaryScreen(R.string.settings, back) {
                SettingsScreen(onConnectSpotify = { backStack.add(SPOTIFY) })
            }
            top == SPOTIFY -> SecondaryScreen(R.string.app_name, back) {
                SpotifyScreen(viewModel { SpotifyViewModel(container) })
            }
            selectedSongId != null && !twoPane -> SecondaryScreen(R.string.app_name, back) {
                val song by remember(selectedSongId) { homeViewModel.song(selectedSongId) }
                    .collectAsStateWithLifecycle(initialValue = null)
                song?.let { SongDetailContent(it) }
            }
            else -> HomeScreen(
                viewModel = homeViewModel,
                twoPane = twoPane,
                fold = fold,
                selectedSongId = selectedSongId,
                showSetupDialog = !setupDialogDismissed && !listenerEnabled,
                onSetupDialogDismissed = { setupDialogDismissed = true },
                onSongClick = { id ->
                    // In two-pane mode, replace the selection instead of stacking songs.
                    if (selectedSongId != null) backStack[backStack.lastIndex] = SONG_PREFIX + id
                    else backStack.add(SONG_PREFIX + id)
                },
                onOpenSettings = { backStack.add(SETTINGS) },
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SecondaryScreen(title: Int, onBack: () -> Unit, content: @Composable () -> Unit) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(title), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(painterResource(R.drawable.ic_baseline_arrow_back_24), contentDescription = stringResource(R.string.back))
                    }
                },
            )
        },
    ) { padding ->
        // Keep forms readable on large/unfolded screens.
        Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.TopCenter) {
            Box(Modifier.widthIn(max = 720.dp).fillMaxWidth()) { content() }
        }
    }
}

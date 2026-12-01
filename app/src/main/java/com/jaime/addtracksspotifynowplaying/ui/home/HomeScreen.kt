package com.jaime.addtracksspotifynowplaying.ui.home

import com.jaime.addtracksspotifynowplaying.ui.spotify.rememberSpotifyLogin
import com.jaime.addtracksspotifynowplaying.ui.components.openNowPlayingSettings
import com.jaime.addtracksspotifynowplaying.core.ReviewCandidate
import androidx.compose.material3.Button
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedButton
import android.content.Intent
import android.provider.Settings
import android.util.Log
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.LoadState
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey
import androidx.window.layout.FoldingFeature
import com.jaime.addtracksspotifynowplaying.R
import com.jaime.addtracksspotifynowplaying.core.RecognitionFlow
import com.jaime.addtracksspotifynowplaying.data.db.Song
import com.jaime.addtracksspotifynowplaying.ui.DeviceStatus
import com.jaime.addtracksspotifynowplaying.ui.ManualInstructionsDialog
import com.jaime.addtracksspotifynowplaying.ui.NoticeCard
import com.jaime.addtracksspotifynowplaying.ui.openNotificationAccess
import com.jaime.addtracksspotifynowplaying.ui.isTabletop
import com.jaime.addtracksspotifynowplaying.ui.openBatterySettings
import com.jaime.addtracksspotifynowplaying.ui.rememberDeviceStatus
import com.jaime.addtracksspotifynowplaying.ui.startActivitySafely

/** A pane needs at least this much room next to/above a hinge, otherwise use the plain layout. */
private val MinPaneSize = 120.dp

/**
 * Song history.
 * - Compact windows: list only; tapping a song opens the detail screen.
 * - Wide windows (>= 600dp: tablets, unfolded foldables, landscape): list + detail side by side.
 * - Foldables: panes are split at the hinge (book posture) or above/below it (tabletop).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    viewModel: HomeViewModel,
    twoPane: Boolean,
    fold: FoldingFeature?,
    selectedSongId: Int?,
    onSongClick: (Int) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenOnboarding: () -> Unit,
    onOpenDetect: () -> Unit,
    onReport: (songId: Int) -> Unit = {},
    onFix: (songId: Int) -> Unit = {},
) {
    val context = LocalContext.current
    val songs = viewModel.songs.collectAsLazyPagingItems()
    val status = rememberDeviceStatus()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val login = rememberSpotifyLogin()
    var manualText by rememberSaveable { mutableStateOf<Int?>(null) }

    manualText?.let { ManualInstructionsDialog(stringResource(it)) { manualText = null } }

    val notices: LazyListScope.() -> Unit = {
        val s = settings
        statusNotices(
            status = status,
            spotifyConnected = s?.spotifyEnabled ?: true,
            needsReconnect = s?.needsReconnect ?: false,
            onReconnect = login,
            nowPlayingSeen = s?.nowPlayingSeenAt != null,
            review = s?.reviewCandidates?.firstOrNull(),
            batteryHintDismissed = s?.batteryHintDismissed ?: true,
            onOpenAccess = { if (!context.openNotificationAccess()) manualText = R.string.manual_listener },
            onOpenOnboarding = onOpenOnboarding,
            onOpenDetect = onOpenDetect,
            onOpenPhoneSettings = {
                if (!context.startActivitySafely(Intent(Settings.ACTION_SETTINGS))) manualText = R.string.manual_settings
            },
            onOpenNowPlaying = { context.openNowPlayingSettings() },
            onUseReview = viewModel::acceptReview,
            onDismissReview = viewModel::dismissReview,
            onOpenBattery = { if (!context.openBatterySettings()) manualText = R.string.manual_battery },
            onDismissBattery = viewModel::dismissBatteryHint,
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.app_name), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                actions = {
                    IconButton(onClick = onOpenSettings) {
                        Icon(painterResource(R.drawable.ic_settings), contentDescription = stringResource(R.string.settings))
                    }
                },
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = { viewModel.refresh(status.listenerEnabled) }) {
                Icon(painterResource(R.drawable.ic_baseline_refresh_24), contentDescription = stringResource(R.string.refresh))
            }
        },
    ) { padding ->
        var origin by remember { mutableStateOf(Offset.Zero) }
        val density = LocalDensity.current
        val list = @Composable { modifier: Modifier ->
            SongList(songs, notices, twoPane, selectedSongId, onSongClick, onReport, modifier)
        }
        val detail = @Composable { modifier: Modifier -> DetailPane(viewModel, selectedSongId, onReport, onFix, modifier) }

        Box(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .onGloballyPositioned { origin = it.positionInWindow() },
        ) {
            val tabletopTop: Dp? = fold?.takeIf { it.isTabletop }
                ?.let { with(density) { (it.bounds.top - origin.y).toDp() } }
                ?.takeIf { it >= MinPaneSize }
            val bookLeft: Dp? = fold?.takeIf { it.orientation == FoldingFeature.Orientation.VERTICAL }
                ?.let { with(density) { (it.bounds.left - origin.x).toDp() } }
                ?.takeIf { it >= MinPaneSize }

            val mode = when {
                twoPane && fold != null && tabletopTop != null -> "tabletop"
                fold != null && bookLeft != null -> "book"
                twoPane -> "two-pane"
                else -> "single"
            }
            LaunchedEffect(mode) { Log.d("HomeLayout", "layout=$mode fold=${fold?.let { "${it.state} ${it.orientation}" }}") }
            when {
                // Tabletop: list above the hinge, details below it.
                twoPane && fold != null && tabletopTop != null -> Column(Modifier.fillMaxSize()) {
                    list(Modifier.fillMaxWidth().height(tabletopTop))
                    Spacer(Modifier.height(with(density) { fold.bounds.height().toDp() }))
                    HorizontalDivider()
                    detail(Modifier.fillMaxWidth().weight(1f))
                }
                // Book posture / separating hinge: never draw across it.
                fold != null && bookLeft != null -> Row(Modifier.fillMaxSize()) {
                    list(Modifier.width(bookLeft).fillMaxHeight())
                    Spacer(Modifier.width(with(density) { fold.bounds.width().toDp() }))
                    detail(Modifier.weight(1f).fillMaxHeight())
                }
                twoPane -> Row(Modifier.fillMaxSize()) {
                    list(Modifier.weight(1f).fillMaxHeight())
                    VerticalDivider()
                    detail(Modifier.weight(1f).fillMaxHeight())
                }
                else -> list(Modifier.fillMaxSize())
            }
        }
    }
}

private fun LazyListScope.statusNotices(
    status: DeviceStatus,
    spotifyConnected: Boolean,
    needsReconnect: Boolean,
    onReconnect: () -> Unit,
    nowPlayingSeen: Boolean,
    review: ReviewCandidate?,
    batteryHintDismissed: Boolean,
    onOpenAccess: () -> Unit,
    onOpenOnboarding: () -> Unit,
    onOpenDetect: () -> Unit,
    onOpenPhoneSettings: () -> Unit,
    onOpenNowPlaying: () -> Unit,
    onUseReview: (ReviewCandidate) -> Unit,
    onDismissReview: (ReviewCandidate) -> Unit,
    onOpenBattery: () -> Unit,
    onDismissBattery: () -> Unit,
) {
    if (needsReconnect) {
        // One action, shown until the user reconnects (old-flow session after the PKCE update, or an
        // expired/revoked session). History, playlist and settings are untouched.
        item(key = "reconnect") {
            NoticeCard(
                title = stringResource(R.string.reconnect_title),
                body = stringResource(R.string.reconnect_body),
                emphasized = true,
            ) {
                Button(onClick = onReconnect) { Text(stringResource(R.string.reconnect_action)) }
            }
        }
    }
    if (!spotifyConnected || !status.listenerEnabled) {
        item(key = "setup") {
            NoticeCard(
                title = stringResource(R.string.notice_setup_title),
                body = stringResource(R.string.notice_setup_body),
            ) {
                if (!status.listenerEnabled) {
                    TextButton(onClick = onOpenAccess) { Text(stringResource(R.string.action_open_access)) }
                }
                TextButton(onClick = onOpenOnboarding) { Text(stringResource(R.string.notice_setup_action)) }
            }
        }
    }
    when {
        review != null -> item(key = "review") {
            // Shown right away: a notification from a Now Playing package on a channel the rules do
            // not accept yet (e.g. the format Google restored in 2026). One tap adds the rule.
            NoticeCard(
                title = stringResource(R.string.review_title),
                body = stringResource(R.string.review_body, review.packageName, review.channelId, review.example.ifEmpty { "–" }),
                emphasized = true,
            ) {
                Button(onClick = { onUseReview(review) }) { Text(stringResource(R.string.review_use)) }
                TextButton(onClick = { onDismissReview(review) }) { Text(stringResource(R.string.review_not_song)) }
            }
        }
        !status.nowPlayingLikely && !nowPlayingSeen -> item(key = "no_now_playing") {
            NoticeCard(
                title = stringResource(R.string.status_no_now_playing_title),
                body = stringResource(R.string.status_no_now_playing_body),
            )
        }
        status.listenerEnabled && !nowPlayingSeen -> item(key = "waiting") {
            NoticeCard(
                title = stringResource(R.string.status_waiting_title),
                body = stringResource(R.string.status_waiting_body),
            ) {
                TextButton(onClick = onOpenDetect) { Text(stringResource(R.string.action_detect)) }
                TextButton(onClick = onOpenNowPlaying) { Text(stringResource(R.string.action_open_now_playing)) }
                TextButton(onClick = onOpenPhoneSettings) { Text(stringResource(R.string.action_phone_settings)) }
            }
        }
    }
    if (status.listenerEnabled && !status.ignoringBatteryOptimizations && !batteryHintDismissed) {
        item(key = "battery") {
            NoticeCard(
                title = stringResource(R.string.status_battery_title),
                body = stringResource(R.string.status_battery_body),
            ) {
                TextButton(onClick = onOpenBattery) { Text(stringResource(R.string.status_battery_action)) }
                TextButton(onClick = onDismissBattery) { Text(stringResource(R.string.dismiss)) }
            }
        }
    }
}

@Composable
private fun SongList(
    songs: LazyPagingItems<Song>,
    notices: LazyListScope.() -> Unit,
    twoPane: Boolean,
    selectedSongId: Int?,
    onSongClick: (Int) -> Unit,
    onReport: (Int) -> Unit,
    modifier: Modifier,
) {
    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(8.dp, 8.dp, 8.dp, 88.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        notices()
        if (songs.itemCount == 0 && songs.loadState.refresh is LoadState.NotLoading) {
            item(key = "empty") {
                Text(
                    stringResource(R.string.empty_history),
                    modifier = Modifier.fillMaxWidth().padding(24.dp),
                    style = MaterialTheme.typography.bodyLarge,
                )
            }
        }
        items(songs.itemCount, key = songs.itemKey { it.id }) { index ->
            val song = songs[index]
            SongCard(
                song,
                selected = twoPane && song?.id == selectedSongId,
                onReport = { song?.let { onReport(it.id) } },
            ) { song?.let { onSongClick(it.id) } }
        }
    }
}

@Composable
private fun DetailPane(viewModel: HomeViewModel, selectedSongId: Int?, onReport: (Int) -> Unit, onFix: (Int) -> Unit, modifier: Modifier) {
    Box(modifier) {
        if (selectedSongId == null) {
            Text(
                stringResource(R.string.select_song),
                modifier = Modifier.align(Alignment.Center).padding(16.dp),
                style = MaterialTheme.typography.bodyLarge,
            )
        } else {
            val song by remember(selectedSongId) { viewModel.song(selectedSongId) }
                .collectAsStateWithLifecycle(initialValue = null)
            // The Home FAB floats over this pane: leave room so the last lines can scroll clear of it.
            song?.let { SongDetailContent(it, bottomSpace = FabClearance, onReport = { onReport(it.id) }, onFix = { onFix(it.id) }) }
        }
    }
}

@Composable
private fun SongCard(song: Song?, selected: Boolean, onReport: () -> Unit, onClick: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth().clickable(enabled = song != null, onClick = onClick),
        colors = CardDefaults.cardColors(
            containerColor = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
        ),
    ) {
        Row(verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f).padding(12.dp)) {
                Text(
                    displayNowPlaying(song?.nowPlayingSong),
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    song?.streamingName.orEmpty(),
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (song?.inPlaylist == false) {
                    Text(
                        stringResource(R.string.not_in_playlist),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (song != null) {
                var menu by remember { mutableStateOf(false) }
                Box {
                    // IconButton = 48dp touch target; TalkBack reads "More options for <song>".
                    IconButton(onClick = { menu = true }) {
                        Icon(
                            Icons.Filled.MoreVert,
                            contentDescription = stringResource(R.string.report_more_options, displayNowPlaying(song.nowPlayingSong)),
                        )
                    }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.report_title)) },
                            onClick = { menu = false; onReport() },
                        )
                    }
                }
            }
        }
    }
}

/** Original SongDetails activity content. */
@Composable
fun SongDetailContent(
    song: Song,
    modifier: Modifier = Modifier,
    bottomSpace: Dp = 0.dp,
    onReport: (() -> Unit)? = null,
    onFix: (() -> Unit)? = null,
) {
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        DetailField(stringResource(R.string.detail_recognized), displayNowPlaying(song.nowPlayingSong))
        DetailField(stringResource(R.string.detail_added), song.streamingName)
        DetailField(stringResource(R.string.detail_when), song.date)
        DetailField(stringResource(R.string.detail_info), song.infoSearch)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
            if (onFix != null) Button(onClick = onFix) { Text(stringResource(R.string.fix_title)) }
            if (onReport != null) OutlinedButton(onClick = onReport) { Text(stringResource(R.string.report_title)) }
        }
        if (bottomSpace > 0.dp) Spacer(Modifier.height(bottomSpace))
    }
}

/** FAB (56dp) + its 16dp margin: content under the FAB needs this much extra scroll room. */
private val FabClearance = 72.dp

/**
 * The history stores the English marker [RecognitionFlow.NOT_DETECTED] for synced playlist songs
 * (it drives duplicate detection, so the stored value must not change); translate it only here.
 */
@Composable
private fun displayNowPlaying(value: String?): String = when (value) {
    null -> stringResource(R.string.no_song)
    RecognitionFlow.NOT_DETECTED -> stringResource(R.string.not_detected)
    else -> value
}

@Composable
private fun DetailField(label: String, value: String?) {
    Column(Modifier.padding(bottom = 8.dp)) {
        Text(label, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value.orEmpty(), style = MaterialTheme.typography.bodyLarge)
    }
}

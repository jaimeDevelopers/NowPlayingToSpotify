package com.jaime.addtracksspotifynowplaying.ui

import com.jaime.addtracksspotifynowplaying.ui.fix.FixSongScreen
import com.jaime.addtracksspotifynowplaying.ui.report.ReportSheet
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import com.jaime.addtracksspotifynowplaying.R
import com.jaime.addtracksspotifynowplaying.appContainer
import com.jaime.addtracksspotifynowplaying.ui.components.SubScreen
import com.jaime.addtracksspotifynowplaying.ui.home.HomeScreen
import com.jaime.addtracksspotifynowplaying.ui.home.HomeViewModel
import com.jaime.addtracksspotifynowplaying.ui.home.SongDetailContent
import com.jaime.addtracksspotifynowplaying.ui.navigation.Route
import com.jaime.addtracksspotifynowplaying.ui.onboarding.OnboardingScreen
import com.jaime.addtracksspotifynowplaying.ui.settings.DetectScreen
import com.jaime.addtracksspotifynowplaying.ui.settings.DetectionScreen
import com.jaime.addtracksspotifynowplaying.ui.settings.DiagnosticsScreen
import com.jaime.addtracksspotifynowplaying.ui.settings.HelpScreen
import com.jaime.addtracksspotifynowplaying.ui.settings.SettingsScreen
import com.jaime.addtracksspotifynowplaying.ui.settings.SettingsViewModel

/** Width from which the song list and the details are shown side by side. */
private val TwoPaneMinWidth = 600.dp

@Composable
fun NowPlayingUi(backStack: NavBackStack<NavKey> = rememberNavBackStack(Route.Home)) {
    val context = LocalContext.current
    val container = context.appContainer
    // Activity-scoped: the history list and its paging state are shared by Home and Song entries.
    val activityOwner = LocalActivity.current as ViewModelStoreOwner
    val homeViewModel = viewModel(activityOwner) { HomeViewModel(container) }
    val settingsViewModel = viewModel(activityOwner) { SettingsViewModel(container) }
    val fold = rememberFoldingFeature()
    val back: () -> Unit = { if (backStack.size > 1) backStack.removeAt(backStack.lastIndex) }
    fun open(route: Route) = backStack.add(route)

    // "Report wrong song" sheet: a history row id, or REPORT_GENERAL for a report not tied to a song.
    var reportFor by rememberSaveable { mutableStateOf<Int?>(null) }
    val report: (Int) -> Unit = { reportFor = it }

    // Onboarding once per launch while setup is incomplete (replaces the old launch dialog).
    var onboardingChecked by rememberSaveable { mutableStateOf(false) }
    val settings by homeViewModel.settings.collectAsStateWithLifecycle()
    LaunchedEffect(settings == null) {
        val s = settings ?: return@LaunchedEffect
        if (!onboardingChecked) {
            onboardingChecked = true
            if ((!s.spotifyEnabled || !context.isNotificationListenerEnabled()) && backStack.lastOrNull() == Route.Home) {
                open(Route.Onboarding)
            }
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val twoPane = maxWidth >= TwoPaneMinWidth

        @Composable
        fun Home(selected: Int?) = HomeScreen(
            viewModel = homeViewModel,
            twoPane = twoPane,
            fold = fold,
            selectedSongId = selected,
            onSongClick = { id ->
                // Two-pane: replace the selection instead of stacking songs.
                if (backStack.lastOrNull() is Route.Song) backStack[backStack.lastIndex] = Route.Song(id) else open(Route.Song(id))
            },
            onOpenSettings = { open(Route.Settings) },
            onOpenOnboarding = { open(Route.Onboarding) },
            onOpenDetect = { open(Route.Detect) },
            onReport = report,
            onFix = { open(Route.Fix(it)) },
        )

        NavDisplay(
            backStack = backStack,
            onBack = back,
            entryDecorators = listOf(
                rememberSaveableStateHolderNavEntryDecorator(),
                rememberViewModelStoreNavEntryDecorator(),
            ),
            entryProvider = entryProvider {
                entry<Route.Home> { Home(selected = null) }
                entry<Route.Song> { key ->
                    if (twoPane) {
                        Home(selected = key.id)
                    } else {
                        SubScreen(stringResource(R.string.app_name), back) {
                            val song by remember(key.id) { homeViewModel.song(key.id) }.collectAsStateWithLifecycle(null)
                            song?.let { SongDetailContent(it, onReport = { report(it.id) }, onFix = { open(Route.Fix(it.id)) }) }
                        }
                    }
                }
                entry<Route.Onboarding> { OnboardingScreen(settingsViewModel, onDone = back) }
                entry<Route.Settings> {
                    SettingsScreen(
                        viewModel = settingsViewModel,
                        onBack = back,
                        onOpenDetection = { open(Route.Detection) },
                        onOpenDetect = { open(Route.Detect) },
                        onOpenHelp = { open(Route.Help) },
                        onOpenDiagnostics = { open(Route.Diagnostics) },
                        onReportWrongSong = { report(REPORT_GENERAL) },
                    )
                }
                entry<Route.Detection> { DetectionScreen(settingsViewModel, onBack = back, onOpenDetect = { open(Route.Detect) }) }
                entry<Route.Detect> { DetectScreen(onBack = back) }
                entry<Route.Help> { HelpScreen(onBack = back) }
                entry<Route.Diagnostics> { DiagnosticsScreen(settingsViewModel, onBack = back) }
                entry<Route.Fix> { key -> FixSongScreen(songId = key.songId, onBack = back) }
            },
        )
    }

    reportFor?.let { target ->
        ReportSheet(songId = target.takeUnless { it == REPORT_GENERAL }, onDismiss = { reportFor = null })
    }
}

/** Sheet target for a report not tied to a history row (history ids start at 1). */
private const val REPORT_GENERAL = -1

package com.jaime.addtracksspotifynowplaying.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.jaime.addtracksspotifynowplaying.AppContainer
import com.jaime.addtracksspotifynowplaying.core.DetectionConfig
import com.jaime.addtracksspotifynowplaying.data.settings.Settings
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class SettingsUiState(
    val settings: Settings,
    val accountName: String?,
    val syncing: Boolean,
    val historySize: Int,
)

/** Settings hub, detection rules and diagnostics share this state. */
class SettingsViewModel(private val container: AppContainer) : ViewModel() {

    val state: StateFlow<SettingsUiState?> = combine(
        container.settings.settings,
        container.spotify.accountName,
        container.actions.syncing,
        container.songs.count(),
    ) { settings, name, syncing, size -> SettingsUiState(settings, name, syncing, size) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    init {
        // Fetch the account name for display if connected (one /me call; no-op when logged out).
        container.appScope.launch {
            if (container.spotify.accountName.value == null) container.spotify.verifyLogin()
        }
    }

    // App-scope actions: they finish even if the user leaves the screen.
    fun sync(source: String = "settings") = launchApp { container.actions.sync(source) }
    fun disconnect() = launchApp { container.actions.disconnect() }
    fun resetHistory() = launchApp { container.actions.resetHistory() }
    fun renamePlaylist(name: String) = launchApp { container.actions.renamePlaylist(name) }

    fun setPackages(packages: Set<String>) = launchApp { container.settings.setDetectionPackages(packages) }
    fun setChannels(channels: Set<String>) = launchApp { container.settings.setDetectionChannels(channels) }
    fun resetDetection() = launchApp { container.settings.resetDetection() }

    val defaultDetection: DetectionConfig get() = DetectionConfig.DEFAULT

    private fun launchApp(block: suspend () -> Unit) {
        container.appScope.launch { block() }
    }
}

package com.jaime.addtracksspotifynowplaying.ui.spotify

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.jaime.addtracksspotifynowplaying.AppContainer
import com.jaime.addtracksspotifynowplaying.data.settings.AppSettings
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Original LoginSpotify activity logic. */
class SpotifyViewModel(private val container: AppContainer) : ViewModel() {

    val savedPlaylistName: StateFlow<String?> = container.settings.settings
        .map { it.playlistName }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /**
     * Original `update()`: an empty name becomes "<year> Now Playing", the name is saved and the
     * playlist is synced.
     * @return the name actually saved (to show it in the field).
     */
    fun update(name: String): String {
        val finalName = name.ifEmpty { AppSettings.defaultPlaylistName() }
        container.appScope.launch {
            container.settings.setPlaylistName(finalName)
            container.actions.sync()
        }
        return finalName
    }

    /** Original "synchronize the playlist" button. */
    fun synchronize(name: String, onSaved: (String) -> Unit) {
        viewModelScope.launch {
            if (container.settings.current().spotifyEnabled) {
                onSaved(update(name))
            } else {
                container.toast("Please, first enable spotify")
            }
        }
    }

    fun onAuthCode(code: String) {
        container.appScope.launch { container.actions.completeLogin(code) }
    }

    fun onAuthError(error: String?) {
        container.appScope.launch { container.toast("Wrong reponse received: ${error ?: "cancelled"}") }
    }
}

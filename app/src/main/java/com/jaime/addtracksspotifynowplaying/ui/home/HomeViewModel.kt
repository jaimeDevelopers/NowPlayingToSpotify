package com.jaime.addtracksspotifynowplaying.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.cachedIn
import com.jaime.addtracksspotifynowplaying.AppContainer
import com.jaime.addtracksspotifynowplaying.data.db.Song
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch

class HomeViewModel(private val container: AppContainer) : ViewModel() {

    val songs: Flow<PagingData<Song>> = Pager(PagingConfig(pageSize = 30, enablePlaceholders = false)) {
        container.songs.pagingSource()
    }.flow.cachedIn(viewModelScope)

    fun song(id: Int): Flow<Song?> = container.songs.observe(id)

    /** Original FAB: requires Spotify + listener, then re-syncs the playlist into the history. */
    fun refresh(listenerEnabled: Boolean) {
        container.appScope.launch {
            if (container.settings.current().spotifyEnabled && listenerEnabled) {
                container.actions.sync()
            } else {
                container.toast("Please, first enable spotify and notification listener")
            }
        }
    }
}

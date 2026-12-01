package com.jaime.addtracksspotifynowplaying.ui.home

import com.jaime.addtracksspotifynowplaying.core.ReviewCandidate
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.cachedIn
import com.jaime.addtracksspotifynowplaying.AppContainer
import com.jaime.addtracksspotifynowplaying.R
import com.jaime.addtracksspotifynowplaying.data.db.Song
import com.jaime.addtracksspotifynowplaying.data.settings.Settings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class HomeViewModel(private val container: AppContainer) : ViewModel() {

    val songs: Flow<PagingData<Song>> = Pager(PagingConfig(pageSize = 30, enablePlaceholders = false)) {
        container.songs.pagingSource()
    }.flow.cachedIn(viewModelScope)

    fun song(id: Int): Flow<Song?> = container.songs.observe(id)

    val settings: StateFlow<Settings?> = container.settings.settings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun acceptReview(candidate: ReviewCandidate) {
        viewModelScope.launch { container.settings.acceptReviewCandidate(candidate) }
    }

    fun dismissReview(candidate: ReviewCandidate) {
        viewModelScope.launch { container.settings.dismissReviewCandidate(candidate) }
    }

    fun dismissBatteryHint() {
        viewModelScope.launch { container.settings.dismissBatteryHint() }
    }

    /** Original FAB: requires Spotify + listener, then re-syncs the playlist into the history. */
    fun refresh(listenerEnabled: Boolean) {
        container.appScope.launch {
            if (container.settings.current().spotifyEnabled && listenerEnabled) {
                container.actions.sync(source = "home refresh button")
            } else {
                container.toast(R.string.toast_setup_first)
            }
        }
    }
}

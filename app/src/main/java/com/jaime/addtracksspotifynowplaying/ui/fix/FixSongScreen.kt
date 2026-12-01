package com.jaime.addtracksspotifynowplaying.ui.fix

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.jaime.addtracksspotifynowplaying.AppContainer
import com.jaime.addtracksspotifynowplaying.R
import com.jaime.addtracksspotifynowplaying.appContainer
import com.jaime.addtracksspotifynowplaying.core.RecognitionFlow
import com.jaime.addtracksspotifynowplaying.core.TitleParser
import com.jaime.addtracksspotifynowplaying.data.db.Song
import com.jaime.addtracksspotifynowplaying.data.spotify.ApiResult
import com.jaime.addtracksspotifynowplaying.data.spotify.SpotifyTrack
import com.jaime.addtracksspotifynowplaying.data.spotify.TrackCorrector
import com.jaime.addtracksspotifynowplaying.data.spotify.TrackCorrector.Removal
import com.jaime.addtracksspotifynowplaying.ui.components.SubScreen
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.Locale

data class FixState(
    val song: Song? = null,
    val query: String = "",
    val results: List<SpotifyTrack> = emptyList(),
    val total: Int = 0,
    val searched: Boolean = false,
    val searching: Boolean = false,
    val searchError: ApiResult.Failure? = null,
    /** Track waiting for the user's confirmation. */
    val confirm: SpotifyTrack? = null,
    val working: Boolean = false,
    val result: TrackCorrector.Result? = null,
    val lastPicked: SpotifyTrack? = null,
)

class FixViewModel(private val container: AppContainer, private val songId: Int) : ViewModel() {
    private val _state = MutableStateFlow(FixState())
    val state = _state.asStateFlow()

    init {
        viewModelScope.launch {
            val song = container.songs.findById(songId)
            _state.update { it.copy(song = song, query = song?.let(::initialQuery).orEmpty()) }
            if (_state.value.query.isNotBlank()) search()
        }
    }

    fun setQuery(q: String) = _state.update { it.copy(query = q) }

    fun search(more: Boolean = false) {
        val s = _state.value
        if (s.query.isBlank() || s.searching) return
        val offset = if (more) s.results.size else 0
        _state.update { it.copy(searching = true, searchError = null) }
        viewModelScope.launch {
            when (val r = container.corrector.search(s.query.trim(), offset)) {
                is ApiResult.Success -> _state.update {
                    it.copy(
                        results = (if (more) it.results else emptyList()) + r.value.items.filter { t -> t.id != null },
                        total = r.value.total, searched = true, searching = false,
                    )
                }
                is ApiResult.Failure -> _state.update { it.copy(searchError = r, searching = false, searched = true) }
            }
        }
    }

    fun pick(track: SpotifyTrack) = _state.update { it.copy(confirm = track, result = null) }
    fun cancel() = _state.update { it.copy(confirm = null) }

    fun confirm() {
        val track = _state.value.confirm ?: return
        _state.update { it.copy(confirm = null, working = true, result = null, lastPicked = track) }
        // App scope: leaving the screen must not cut the playlist change in half.
        container.appScope.launch {
            val result = container.corrector.correct(songId, track)
            _state.update { it.copy(working = false, result = result, song = container.songs.findById(songId) ?: it.song) }
        }
    }

    fun retry() = _state.value.lastPicked?.let { t -> _state.update { it.copy(confirm = t, result = null) } }

    fun willRemove(track: SpotifyTrack): Boolean {
        val song = _state.value.song ?: return false
        return container.corrector.willTryToRemove(song.addedByApp, song.spotifyTrackId, track.id)
    }

    private fun initialQuery(song: Song): String {
        val title = song.nowPlayingSong
        if (title == null || title == RecognitionFlow.NOT_DETECTED) {
            return song.streamingName.orEmpty().replace(" by:", "")
        }
        val separator = TitleParser.separatorFor(Locale.getDefault().language)
        val joined = separator?.let { TitleParser.joinSupported(it, title) }.orEmpty()
        return joined.ifEmpty { TitleParser.normalizeUnsupported(title) }
    }
}

@Composable
fun FixSongScreen(songId: Int, onBack: () -> Unit) {
    val container = LocalContext.current.appContainer
    val vm: FixViewModel = viewModel(key = "fix-$songId") { FixViewModel(container, songId) }
    val s by vm.state.collectAsStateWithLifecycle()

    SubScreen(stringResource(R.string.fix_title), onBack) {
        LazyColumn(
            Modifier.fillMaxSize().testTag(TAG_FIX_LIST),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                s.song?.let {
                    val recognized = it.nowPlayingSong.takeUnless { t -> t == RecognitionFlow.NOT_DETECTED }
                        ?: stringResource(R.string.not_detected)
                    Text(stringResource(R.string.fix_recognized, recognized), style = MaterialTheme.typography.bodyMedium)
                    Text(stringResource(R.string.fix_current, it.streamingName.orEmpty()), style = MaterialTheme.typography.bodyMedium)
                }
            }
            item {
                OutlinedTextField(
                    value = s.query,
                    onValueChange = vm::setQuery,
                    label = { Text(stringResource(R.string.fix_search_label)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { vm.search() }),
                    modifier = Modifier.fillMaxWidth().testTag(TAG_FIX_QUERY),
                )
            }
            item {
                Button(onClick = { vm.search() }, enabled = !s.searching && s.query.isNotBlank()) { Text(stringResource(R.string.fix_search)) }
            }
            item { Status(s, vm) }
            items(s.results, key = { it.id.orEmpty() }) { track ->
                ListItem(
                    headlineContent = { Text(track.name) },
                    supportingContent = {
                        Text(listOfNotNull(track.artistNames.joinToString(", "), track.album?.name).joinToString(" · "))
                    },
                    modifier = Modifier.fillMaxWidth().clickable(enabled = !s.working) { vm.pick(track) },
                )
            }
            if (s.results.isNotEmpty() && s.results.size < minOf(s.total, MAX_RESULTS)) {
                item { OutlinedButton(onClick = { vm.search(more = true) }, enabled = !s.searching) { Text(stringResource(R.string.fix_more)) } }
            }
        }
    }

    s.confirm?.let { track -> ConfirmDialog(s, track, vm) }
}

@Composable
private fun Status(s: FixState, vm: FixViewModel) {
    Column(
        Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        when {
            s.working -> Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(24.dp))
                Text(stringResource(R.string.fix_working), Modifier.padding(start = 12.dp))
            }
            s.result != null -> ResultText(s.result, vm)
            s.searching -> CircularProgressIndicator(Modifier.size(24.dp))
            s.searchError != null -> Text(stringResource(failureText(s.searchError)), color = MaterialTheme.colorScheme.error)
            s.searched && s.results.isEmpty() -> Text(stringResource(R.string.fix_no_results))
            s.results.isNotEmpty() -> Text(stringResource(R.string.fix_pick_hint), style = MaterialTheme.typography.titleSmall)
        }
    }
}

@Composable
private fun ResultText(result: TrackCorrector.Result, vm: FixViewModel) {
    when (result) {
        is TrackCorrector.Result.Done -> {
            Text(stringResource(R.string.fix_done_title), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(if (result.added) R.string.fix_done_added else R.string.fix_done_already, result.newTrack))
            removalText(result.removal)?.let { Text(stringResource(it, result.oldTrack.orEmpty())) }
        }
        is TrackCorrector.Result.Failed -> {
            val step = when (result.step) {
                TrackCorrector.Step.READ_PLAYLIST -> R.string.fix_error_read
                TrackCorrector.Step.ADD -> R.string.fix_error_add
                TrackCorrector.Step.REMOVE -> R.string.fix_error_remove
            }
            Text(stringResource(step) + " " + stringResource(failureText(result.failure)), color = MaterialTheme.colorScheme.error)
            FlowRow { Button(onClick = vm::retry) { Text(stringResource(R.string.fix_retry)) } }
        }
        TrackCorrector.Result.NoPlaylist -> Text(stringResource(R.string.fix_error_no_playlist), color = MaterialTheme.colorScheme.error)
        TrackCorrector.Result.SongMissing -> Text(stringResource(R.string.fix_error_song_missing), color = MaterialTheme.colorScheme.error)
    }
}

private fun removalText(r: Removal): Int? = when (r) {
    Removal.REMOVED -> R.string.fix_removed
    Removal.KEPT_NOT_ADDED_BY_APP -> R.string.fix_kept_not_added
    Removal.KEPT_UNKNOWN_ORIGIN -> R.string.fix_kept_unknown
    Removal.KEPT_DUPLICATES -> R.string.fix_kept_duplicates
    Removal.KEPT_ADDED_BY_SOMEONE_ELSE -> R.string.fix_kept_someone_else
    Removal.NOT_IN_PLAYLIST -> R.string.fix_not_in_playlist
    Removal.NOTHING_TO_REMOVE, Removal.SAME_TRACK -> null
}

private fun failureText(f: ApiResult.Failure): Int = when (f) {
    ApiResult.Failure.Unauthorized -> R.string.toast_session_expired
    is ApiResult.Failure.RateLimited -> R.string.toast_busy
    is ApiResult.Failure.Network -> R.string.toast_offline
    else -> R.string.fix_error_generic
}

@Composable
private fun ConfirmDialog(s: FixState, track: SpotifyTrack, vm: FixViewModel) {
    val newName = RecognitionFlow.displayName(track.name, track.artistNames)
    val old = s.song?.streamingName?.takeUnless { it == RecognitionFlow.SEARCH_FAILED }
    AlertDialog(
        onDismissRequest = vm::cancel,
        title = { Text(stringResource(R.string.fix_confirm_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.fix_confirm_add, newName))
                if (old != null && old != newName) {
                    Text(stringResource(if (vm.willRemove(track)) R.string.fix_confirm_remove else R.string.fix_confirm_keep, old))
                }
            }
        },
        confirmButton = { TextButton(onClick = vm::confirm) { Text(stringResource(R.string.fix_confirm_action)) } },
        dismissButton = { TextButton(onClick = vm::cancel) { Text(stringResource(R.string.cancel)) } },
    )
}

/** Search window, same as recognition (Spotify search limit 10 per page). */
private const val MAX_RESULTS = 50
const val TAG_FIX_LIST = "fix_list"
const val TAG_FIX_QUERY = "fix_query"

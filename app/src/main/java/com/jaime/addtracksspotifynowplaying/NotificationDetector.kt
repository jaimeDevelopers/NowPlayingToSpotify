package com.jaime.addtracksspotifynowplaying

import com.jaime.addtracksspotifynowplaying.core.NotificationFields
import com.jaime.addtracksspotifynowplaying.core.NotificationTypes
import com.jaime.addtracksspotifynowplaying.core.DetectionCandidates
import com.jaime.addtracksspotifynowplaying.core.DetectionConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * "Detect Now Playing": for up to [DEFAULT_DURATION_MS] the listener reports every posted notification
 * here and the user picks the right one. Everything lives in memory only; the title is masked before
 * it is kept and nothing is written to disk or sent anywhere.
 */
class NotificationDetector(
    private val scope: CoroutineScope,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    data class Candidate(
        val packageName: String,
        val channelId: String?,
        val category: String?,
        val maskedTitle: String,
        val count: Int,
        val likelihood: Int,
        /** Already accepted by the current configuration. */
        val accepted: Boolean,
        /** Every text field, masked (for "Report this type"). */
        val maskedFields: Map<String, String> = emptyMap(),
    )

    sealed interface State {
        data object Idle : State
        data class Listening(val endsAt: Long, val candidates: List<Candidate>) : State
        data class Finished(val candidates: List<Candidate>) : State
    }

    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _state.asStateFlow()

    @Volatile
    var isActive: Boolean = false
        private set

    private var config: DetectionConfig = DetectionConfig.DEFAULT
    private var timer: Job? = null

    fun start(config: DetectionConfig, durationMs: Long = DEFAULT_DURATION_MS) {
        this.config = config
        timer?.cancel()
        isActive = true
        _state.value = State.Listening(endsAt = clock() + durationMs, candidates = emptyList())
        timer = scope.launch {
            delay(durationMs)
            finish()
        }
    }

    fun finish() {
        timer?.cancel()
        isActive = false
        _state.update { current ->
            when (current) {
                is State.Listening -> State.Finished(current.candidates)
                else -> current
            }
        }
    }

    fun reset() {
        timer?.cancel()
        isActive = false
        _state.value = State.Idle
    }

    /** Called by the listener (main thread) for each posted or currently shown notification. */
    fun record(packageName: String, channelId: String?, category: String?, title: String?, fields: NotificationFields? = null) {
        val masked = NotificationTypes.mask(fields ?: NotificationFields(title = title))
        if (!isActive) return
        _state.update { current ->
            if (current !is State.Listening) return@update current
            val existing = current.candidates.firstOrNull { it.packageName == packageName && it.channelId == channelId }
            val updated = if (existing != null) {
                current.candidates.map {
                    if (it === existing) it.copy(count = it.count + 1, maskedTitle = DetectionCandidates.maskTitle(title), maskedFields = masked) else it
                }
            } else {
                current.candidates + Candidate(
                    packageName = packageName,
                    channelId = channelId,
                    category = category,
                    maskedTitle = DetectionCandidates.maskTitle(title),
                    count = 1,
                    likelihood = DetectionCandidates.likelihood(packageName, channelId, config),
                    accepted = config.matches(packageName, channelId),
                    maskedFields = masked,
                )
            }
            current.copy(candidates = rank(updated))
        }
    }

    companion object {
        const val DEFAULT_DURATION_MS = 60_000L

        /** Most likely first; ties by how often they were seen. */
        fun rank(candidates: List<Candidate>): List<Candidate> =
            candidates.sortedWith(compareByDescending<Candidate> { it.likelihood }.thenByDescending { it.count })
    }
}

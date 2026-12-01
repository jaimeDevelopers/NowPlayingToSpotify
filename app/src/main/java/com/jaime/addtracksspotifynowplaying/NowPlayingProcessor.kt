package com.jaime.addtracksspotifynowplaying

import android.util.Log
import com.jaime.addtracksspotifynowplaying.core.NotificationFilter
import com.jaime.addtracksspotifynowplaying.core.RecognitionFlow
import com.jaime.addtracksspotifynowplaying.core.TitleParser
import com.jaime.addtracksspotifynowplaying.data.settings.AppSettings
import com.jaime.addtracksspotifynowplaying.data.spotify.SpotifyRepository
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.Locale

/**
 * The listener pipeline: NotificationFilter -> debounce -> TitleParser -> RecognitionFlow.
 * Shared by [GetNowPlayingNotifications] and the debug-only injection hook so both run the same code.
 */
class NowPlayingProcessor(
    private val settings: AppSettings,
    private val spotify: SpotifyRepository,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    sealed interface Result {
        /** Not a Now Playing notification, or no title. */
        data object Ignored : Result

        /** Same title as the last processed one. */
        data object Debounced : Result

        data class Processed(val outcome: RecognitionFlow.Outcome) : Result
    }

    private val mutex = Mutex()

    suspend fun onNotification(
        packageName: String?,
        channelId: String?,
        title: String?,
        language: String = Locale.getDefault().language,
    ): Result {
        if (!NotificationFilter.isNowPlayingSong(packageName, channelId)) {
            if (NotificationFilter.isNowPlayingPackage(packageName)) Log.d(TAG, "Ignoring channel $channelId")
            return Result.Ignored
        }
        // Proves Now Playing works on this device (drives the setup hints), even for repeats.
        settings.markNowPlayingSeen(clock())
        if (title == null) return Result.Ignored
        return mutex.withLock {
            if (!settings.markIfNewSong(title, NotificationFilter::isNewSong)) {
                Result.Debounced
            } else {
                recognizeLocked(title, language)
            }
        }.also { Log.i(TAG, "Now Playing \"$title\" -> $it") }
    }

    /** Recognition without the last-song debounce (the history dedup still applies). */
    suspend fun process(title: String, language: String = Locale.getDefault().language): Result =
        mutex.withLock { recognizeLocked(title, language) }

    private suspend fun recognizeLocked(title: String, language: String): Result =
        Result.Processed(spotify.recognize(title, TitleParser.separatorFor(language)))

    private companion object {
        const val TAG = "NowPlayingProcessor"
    }
}

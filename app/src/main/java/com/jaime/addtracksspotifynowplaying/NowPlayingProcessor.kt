package com.jaime.addtracksspotifynowplaying

import com.jaime.addtracksspotifynowplaying.data.spotify.SessionExpiredException
import com.jaime.addtracksspotifynowplaying.core.NotificationMeta
import com.jaime.addtracksspotifynowplaying.core.NotificationTypes
import com.jaime.addtracksspotifynowplaying.core.ReviewCandidate
import com.jaime.addtracksspotifynowplaying.core.NowPlayingExtractor
import com.jaime.addtracksspotifynowplaying.core.NotificationFields
import android.util.Log
import com.jaime.addtracksspotifynowplaying.core.DetectionConfig
import com.jaime.addtracksspotifynowplaying.core.NotificationFilter
import com.jaime.addtracksspotifynowplaying.core.RecognitionFlow
import com.jaime.addtracksspotifynowplaying.core.TitleParser
import com.jaime.addtracksspotifynowplaying.data.settings.AppSettings
import com.jaime.addtracksspotifynowplaying.data.spotify.SpotifyRepository
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * The listener pipeline: detection rules -> debounce -> TitleParser -> RecognitionFlow.
 * Shared by [GetNowPlayingNotifications] and the debug-only injection hook so both run the same code.
 *
 * Battery: rejections are decided synchronously ([needsWork]); disk writes for bookkeeping are
 * throttled ("last seen" at most hourly, each unmatched channel id once).
 */
class NowPlayingProcessor(
    private val settings: AppSettings,
    private val spotify: SpotifyRepository,
    private val config: () -> DetectionConfig = { DetectionConfig.DEFAULT },
    private val clock: () -> Long = System::currentTimeMillis,
) {
    sealed interface Result {
        /** Not a Now Playing song notification, or no title. */
        data object Ignored : Result

        /** Same title as the last processed one. */
        data object Debounced : Result

        data class Processed(val outcome: RecognitionFlow.Outcome) : Result

        /** Spotify must be reconnected: the song is skipped quietly (nothing recorded, no toast). */
        data object NeedsReconnect : Result
    }

    private val mutex = Mutex()
    private val lastSeenWrite = AtomicLong(0L)
    private val recordedUnmatched: MutableSet<String> = ConcurrentHashMap.newKeySet()

    @Volatile
    private var lastMatchWritten: String? = null

    @Volatile
    private var reconnectLogged = false

    /**
     * Cheap, synchronous pre-check for the listener: false means nothing to do at all (no coroutine,
     * no I/O). True for matching notifications and for a not-yet-recorded unmatched channel.
     */
    fun needsWork(packageName: String?, channelId: String?): Boolean {
        val cfg = config()
        if (!cfg.matchesPackage(packageName)) return false
        if (cfg.matchesChannel(channelId)) return true
        return isNewUnmatched(channelId)
    }

    private fun isNewUnmatched(channelId: String?): Boolean =
        channelId != null &&
            DetectionConfig.KNOWN_NON_MUSIC_CHANNELS.none { it.equals(channelId, ignoreCase = true) } &&
            channelId !in recordedUnmatched

    /** Title-only entry (legacy callers, tests). */
    suspend fun onNotification(
        packageName: String?,
        channelId: String?,
        title: String?,
        language: String = Locale.getDefault().language,
    ): Result = onNotification(packageName, channelId, NotificationFields(title = title), language)

    /** Full entry: every text field of the notification (the 2026 format is not verified). */
    suspend fun onNotification(
        packageName: String?,
        channelId: String?,
        fields: NotificationFields,
        language: String = Locale.getDefault().language,
        meta: NotificationMeta = NotificationMeta(),
    ): Result {
        val cfg = config()
        if (!cfg.matchesPackage(packageName)) return Result.Ignored
        if (!cfg.matchesChannel(channelId)) {
            // Possibly Now Playing on a channel this phone uses differently (e.g. the notifications
            // restored in 2026): never processed automatically, but recorded (masked, on the phone
            // only) for the "New Now Playing notification type detected" review on Home.
            if (isNewUnmatched(channelId) && channelId != null && packageName != null) {
                recordedUnmatched += channelId
                val ignored = NotificationTypes.ignoreReason(channelId, meta)
                settings.setLastRejected("$packageName / $channelId (${ignored ?: "unknown channel, waiting for review"})")
                if (ignored == null) {
                    settings.recordUnmatchedChannel(channelId, clock())
                    settings.addReviewCandidate(
                        ReviewCandidate(packageName, channelId, meta.category, NotificationTypes.mask(fields), clock()),
                    )
                    Log.i(TAG, "New notification type for review: $packageName / $channelId")
                } else {
                    Log.i(TAG, "Ignored $packageName / $channelId: $ignored")
                }
            }
            return Result.Ignored
        }
        markSeen()
        val extracted = NowPlayingExtractor.extract(
            fields,
            TitleParser.separatorFor(language),
            legacyChannel = channelId.equals(NotificationFilter.MUSIC_CHANNEL_ID, ignoreCase = true),
        ) ?: return Result.Ignored
        val match = "$packageName / $channelId (${extracted.format}${extracted.field?.let { "/$it" }.orEmpty()})"
        Log.i(TAG, "Now Playing format: $match")
        if (lastMatchWritten != match) {
            lastMatchWritten = match
            settings.setLastMatch(match)
        }
        val title = extracted.title
        if (settings.current().needsReconnect) {
            if (!reconnectLogged) Log.i(TAG, "Spotify reconnect needed: songs are skipped until then")
            reconnectLogged = true
            return Result.NeedsReconnect
        }
        reconnectLogged = false
        return mutex.withLock {
            if (!settings.markIfNewSong(title, NotificationFilter::isNewSong)) {
                Result.Debounced
            } else {
                recognizeLocked(title, language)
            }
        }.also { Log.i(TAG, "Now Playing \"$title\" -> $it") }
    }

    /** Proves Now Playing works on this device (drives the setup hints). Written at most hourly. */
    private suspend fun markSeen() {
        val now = clock()
        val last = lastSeenWrite.get()
        if (last != 0L && now - last < SEEN_WRITE_INTERVAL_MS) return
        if (!lastSeenWrite.compareAndSet(last, now)) return
        settings.markNowPlayingSeen(now)
        if (settings.current().unmatchedChannels.isNotEmpty()) settings.clearUnmatched()
    }

    /** Recognition without the last-song debounce (the history dedup still applies). */
    suspend fun process(title: String, language: String = Locale.getDefault().language): Result =
        mutex.withLock { recognizeLocked(title, language) }

    private suspend fun recognizeLocked(title: String, language: String): Result = try {
        Result.Processed(spotify.recognize(title, TitleParser.separatorFor(language)))
    } catch (_: SessionExpiredException) {
        // The session died during this song: nothing was recorded; let the same song count again
        // after reconnecting.
        settings.clearLastSong()
        Log.i(TAG, "Spotify session expired while recognizing: skipped")
        Result.NeedsReconnect
    }

    private companion object {
        const val TAG = "NowPlayingProcessor"
        const val SEEN_WRITE_INTERVAL_MS = 60 * 60 * 1000L
    }
}

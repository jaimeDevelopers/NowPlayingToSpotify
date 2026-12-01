package com.jaime.addtracksspotifynowplaying.debug

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.jaime.addtracksspotifynowplaying.appContainer
import com.jaime.addtracksspotifynowplaying.core.NotificationFilter
import com.jaime.addtracksspotifynowplaying.core.TitleParser
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * DEBUG ONLY. Feeds a Now Playing-style title into the same pipeline the listener uses.
 *
 * ```
 * adb shell am broadcast -a com.jaime.addtracksspotifynowplaying.debug.INJECT \
 *   -n com.jaime.addtracksspotifynowplaying/.debug.DebugNowPlayingReceiver \
 *   --es title "Song by Artist" [--es lang en] [--es pkg com.google.android.as] [--es channel <id>] [--es mode notify]
 * ```
 * Modes:
 * - `notify` (default): exactly what a posted notification does (filter, debounce, parse, recognize).
 * - `process`: same without the last-song debounce (history dedup still applies).
 * - `preview`: filter + parse + Spotify search only; nothing added, nothing recorded.
 *
 * Results are logged with tag `NowPlayingDebug`.
 */
class DebugNowPlayingReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val title = intent.getStringExtra("title")
        val lang = intent.getStringExtra("lang") ?: Locale.getDefault().language
        val pkg = intent.getStringExtra("pkg") ?: NotificationFilter.NOW_PLAYING_PACKAGE_30
        val mode = intent.getStringExtra("mode") ?: "notify"
        val channel = intent.getStringExtra("channel") ?: NotificationFilter.MUSIC_CHANNEL_ID
        val container = context.appContainer
        val pending = goAsync()
        container.appScope.launch {
            try {
                val result = when (mode) {
                    "process" -> container.processor.process(title.orEmpty(), lang)
                    // Current playlist content (positions, URIs, added_at, added by me?) for verification.
                    "playlist" -> {
                        val api = container.network.api
                        val me = api.me().id
                        val id = requireNotNull(container.settings.current().playlist?.id) { "no playlist" }
                        val page = api.playlistItems(id, 50, 0)
                        page.items.mapIndexed { i, e ->
                            val t = e.trackOrNull()
                            "#$i ${t?.trackUri} \"${t?.name}\" by ${t?.artistNames?.joinToString()} added_at=${e.addedAt} " +
                                "added_by=${if (e.addedBy?.id == me) "me" else "other"}"
                        }.joinToString("\n", prefix = "playlist total=${page.total}\n")
                    }
                    // Real search results for the matching evaluation: --es id <case-id>
                    "record" -> MatchingRecorder.record(
                        container,
                        java.io.File(context.filesDir, "matching"),
                        intent.getStringExtra("id") ?: "case",
                        title.orEmpty(),
                        lang,
                    )
                    "preview" -> {
                        if (!container.detectionConfig.value.matches(pkg, channel) || title == null) {
                            "Ignored"
                        } else {
                            val separator = TitleParser.separatorFor(lang)
                            val preview = container.spotify.searchPreview(title, separator)
                            "Preview(separator=${separator?.let { "\"$it\"" }}, match=${preview.match}, uri=${preview.uri})\n" +
                                preview.report
                        }
                    }
                    else -> container.processor.onNotification(pkg, channel, title, lang)
                }
                Log.i(TAG, "mode=$mode lang=$lang title=\"$title\" -> $result")
            } catch (e: Exception) {
                Log.e(TAG, "Injection failed", e)
            } finally {
                pending.finish()
            }
        }
    }

    private companion object {
        const val TAG = "NowPlayingDebug"
    }
}

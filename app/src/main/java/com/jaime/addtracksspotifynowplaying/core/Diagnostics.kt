package com.jaime.addtracksspotifynowplaying.core

/**
 * Sanitized status summary for bug reports. By construction it receives no tokens, account or
 * playlist names, song titles or notification text — only booleans, counts, times and the
 * detection rules (package/channel ids, which are not personal).
 */
data class DiagnosticsInput(
    val appVersion: String,
    val buildType: String,
    val androidRelease: String,
    val sdkInt: Int,
    val device: String,
    val language: String,
    val listenerAllowed: Boolean,
    val listenerBound: Boolean,
    val nowPlayingProviderInstalled: Boolean,
    val nowPlayingLikely: Boolean,
    /** Minutes since the last Now Playing notification; null = never. */
    val nowPlayingSeenMinutesAgo: Long?,
    val detection: DetectionConfig,
    val unmatchedChannels: Int,
    val spotifyConnected: Boolean,
    val playlistLinked: Boolean,
    val playlistTracks: Int?,
    val lastSyncMinutesAgo: Long?,
    val historySize: Int,
    val batteryOptimized: Boolean,
    val online: Boolean,
    val nowPlayingAppVersion: String? = null,
    val asiVersion: String? = null,
    /** "package / channel (format)": ids only. */
    val lastMatch: String? = null,
    val lastRejected: String? = null,
    val reviewPending: Int = 0,
)

object Diagnostics {

    fun build(d: DiagnosticsInput): String = buildString {
        appendLine("Now Playing to Spotify diagnostics")
        appendLine("App: ${d.appVersion} (${d.buildType})")
        appendLine("Android: ${d.androidRelease} (API ${d.sdkInt}), ${d.device}, lang=${d.language}")
        appendLine("Notification access: allowed=${d.listenerAllowed}, bound=${d.listenerBound}")
        appendLine("Now Playing: provider installed=${d.nowPlayingProviderInstalled}, likely=${d.nowPlayingLikely}, last seen=${ago(d.nowPlayingSeenMinutesAgo)}")
        val default = d.detection == DetectionConfig.DEFAULT
        appendLine("Detection: ${if (default) "default" else "custom"}")
        appendLine("  packages=${d.detection.packages.sorted().joinToString()}")
        appendLine("  channels=${if (d.detection.channels.isEmpty()) "any" else d.detection.channels.sorted().joinToString()}")
        appendLine("  unmatched channels seen=${d.unmatchedChannels}, new types to review=${d.reviewPending}")
        appendLine("  last matched=${d.lastMatch ?: "-"}")
        appendLine("  last rejected=${d.lastRejected ?: "-"}")
        appendLine("Now Playing app: ${d.nowPlayingAppVersion ?: "not installed"}; Android System Intelligence: ${d.asiVersion ?: "not installed"}")
        appendLine("Spotify: connected=${d.spotifyConnected}, playlist linked=${d.playlistLinked}, tracks=${d.playlistTracks ?: "-"}, last sync=${ago(d.lastSyncMinutesAgo)}")
        appendLine("History: ${d.historySize} songs")
        appendLine("Battery optimized: ${d.batteryOptimized}, online: ${d.online}")
    }.trimEnd()

    private fun ago(minutes: Long?): String = when {
        minutes == null -> "never"
        minutes < 1 -> "just now"
        minutes < 60 -> "${minutes}m ago"
        minutes < 48 * 60 -> "${minutes / 60}h ago"
        else -> "${minutes / (24 * 60)}d ago"
    }
}

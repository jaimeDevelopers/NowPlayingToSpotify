package com.jaime.addtracksspotifynowplaying.core

/**
 * "Report this notification type" from Detect: what a tester with a Pixel 6+ sends so the restored
 * 2026 notification can be supported. Explicit ALLOWLIST: package, channel, category, the field
 * structure with MASKED values, and public app/device facts. No song in clear, no account, no tokens.
 */
object DetectionReport {

    data class Input(
        val packageName: String,
        val channelId: String?,
        val category: String?,
        /** field -> masked value ("title" -> "B••••••• R•••••••"). */
        val maskedFields: Map<String, String>,
        val seen: Int,
        val accepted: Boolean,
        val appVersion: String,
        val androidRelease: String,
        val sdkInt: Int,
        val deviceModel: String,
        val locale: String,
        val nowPlayingAppVersion: String?,
        val asiVersion: String?,
        val lastMatch: String?,
        val lastRejected: String?,
    )

    fun subject(versionName: String) = "Now Playing notification type - v$versionName"

    fun build(i: Input): String = buildString {
        appendLine("Now Playing notification type report (format 1)")
        appendLine("Package: ${i.packageName}")
        appendLine("Channel: ${i.channelId ?: "(none)"}")
        appendLine("Category: ${i.category ?: "(none)"}")
        appendLine("Accepted by the current rules: ${i.accepted}; seen ${i.seen}x")
        appendLine("Fields (masked):")
        if (i.maskedFields.isEmpty()) appendLine("  (no text fields)")
        listOf("title", "text", "subText", "bigText").forEach { k -> i.maskedFields[k]?.let { appendLine("  $k: $it") } }
        appendLine()
        appendLine("Now Playing app: ${i.nowPlayingAppVersion ?: "not installed"}")
        appendLine("Android System Intelligence: ${i.asiVersion ?: "not installed"}")
        i.lastMatch?.let { appendLine("Last matched: $it") }
        i.lastRejected?.let { appendLine("Last rejected: $it") }
        appendLine("App: ${i.appVersion}")
        appendLine("Android: ${i.androidRelease} (API ${i.sdkInt}), ${i.deviceModel}, ${i.locale}")
    }.trimEnd()
}

package com.jaime.addtracksspotifynowplaying.core

import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import java.util.Locale

/**
 * "Report wrong song": a plain-text report the USER copies or e-mails. Nothing is ever sent by the
 * app itself.
 *
 * Privacy by construction: [Input] is an explicit ALLOWLIST. It is filled field by field from one
 * history row, the detection rules and public device facts ([ReportSources.input]); there is no
 * field that could carry a token, the client id/secret, the account, the playlist, other history
 * rows or any identifier. Only the free-text comment is user-typed, so it is length-limited and
 * passed through [Redactor] in case a secret is pasted into it.
 */
object WrongSongReport {

    /** Changes whenever the report layout changes. */
    const val FORMAT_VERSION = 1
    const val MAX_COMMENT = 300

    enum class Reason(val code: String) {
        DIFFERENT_SONG("different_song"),
        WRONG_VERSION("wrong_version"),
        NOT_FOUND("not_found"),
        ADDED_TWICE("added_twice"),
        OTHER("other"),
    }

    enum class Status(val text: String) {
        ADDED("added by this app"),
        ALREADY_IN_PLAYLIST("already in the playlist (not added by this app)"),
        NOT_FOUND("not found"),
        UNKNOWN("added or already in the playlist (entry from before 5.1)"),
        NO_SONG("not tied to a song"),
    }

    /** Everything a report may contain. Adding a field here is a privacy decision. */
    data class Input(
        val reason: Reason,
        /** User text, already trimmed, limited and redacted by [ReportSources]. */
        val comment: String?,
        /** Null for a report not tied to a song (Settings → Help). */
        val nowPlayingTitle: String?,
        val trackName: String?,
        val trackArtists: String?,
        val trackId: String?,
        val status: Status,
        val matcher: String?,
        val scoreLines: List<String>,
        val searches: List<String>,
        val appVersionName: String,
        val appVersionCode: Long,
        val androidRelease: String,
        val sdkInt: Int,
        val deviceModel: String,
        val locale: String,
        /** Language used to split the title (device language), for the evaluation case. */
        val language: String,
        val packages: List<String>,
        val channels: List<String>,
        /** Versions (PackageManager) and the ids of the last matched / rejected notification. */
        val nowPlayingAppVersion: String? = null,
        val asiVersion: String? = null,
        val lastMatch: String? = null,
        val lastRejected: String? = null,
    )

    fun subject(versionName: String) = "Wrong song report - v$versionName"

    fun build(i: Input): String = buildString {
        appendLine("Wrong song report (format $FORMAT_VERSION)")
        appendLine("Reason: ${i.reason.code}")
        i.comment?.takeIf { it.isNotBlank() }?.let { appendLine("Comment: $it") }
        appendLine()
        appendLine("Now Playing title: ${i.nowPlayingTitle ?: "-"}")
        if (i.trackName != null) {
            appendLine("Chosen track: ${i.trackName} — ${i.trackArtists.orEmpty()}")
            appendLine("Track ID: ${i.trackId ?: "unknown (entry from before 5.1)"}")
        } else {
            appendLine("Chosen track: none")
        }
        appendLine("Status: ${i.status.text}")
        if (i.matcher != null) appendLine("Matcher: ${i.matcher}")
        if (i.scoreLines.isNotEmpty()) {
            appendLine("Scores:")
            i.scoreLines.forEach { appendLine("  $it") }
        }
        if (i.searches.isNotEmpty()) {
            appendLine("Searches:")
            i.searches.forEach { appendLine("  $it") }
        }
        appendLine()
        appendLine("App: ${i.appVersionName} (${i.appVersionCode})")
        appendLine("Android: ${i.androidRelease} (API ${i.sdkInt}), ${i.deviceModel}, ${i.locale}")
        appendLine("Now Playing rules: packages=${i.packages.joinToString()}; channels=${i.channels.ifEmpty { listOf("any") }.joinToString()}")
        appendLine("Now Playing app: ${i.nowPlayingAppVersion ?: "not installed"}; Android System Intelligence: ${i.asiVersion ?: "not installed"}")
        i.lastMatch?.let { appendLine("Last matched: $it") }
        i.lastRejected?.let { appendLine("Last rejected: $it") }
        i.nowPlayingTitle?.let { title ->
            appendLine()
            appendLine("Evaluation case (see MIGRATION_NOTES.md, \"Using a wrong-song report\"):")
            appendLine(evaluationCase(i, title))
        }
    }.trimEnd()

    /**
     * One case in the format of app/src/test/resources/matching/cases.json. "expect" is left as
     * TODO: the reporter tells us what went wrong, the developer fills in the right answer.
     */
    fun evaluationCase(i: Input, title: String): String = buildJsonObject {
        put("id", caseId(title))
        put("cat", "report:${i.reason.code}")
        put("lang", i.language)
        put("title", title)
        putJsonObject("expect") {
            put("artist", "TODO")
            put("name", "TODO")
        }
        putJsonObject("reported") {
            put("reason", i.reason.code)
            put("picked", i.trackName?.let { "$it — ${i.trackArtists.orEmpty()}" }?.let(::JsonPrimitive) ?: JsonNull)
            put("trackId", i.trackId?.let(::JsonPrimitive) ?: JsonNull)
            put("status", i.status.name.lowercase(Locale.ROOT))
            put("matcher", i.matcher?.let(::JsonPrimitive) ?: JsonNull)
            put("app", i.appVersionName)
        }
    }.toString()

    /** Derived from the song title only (no time, device or user data). */
    fun caseId(title: String): String {
        val slug = MatchText.basic(title).replace(Regex("[^a-z0-9]+"), "_").trim('_').take(40)
        return "report_" + slug.ifEmpty { Integer.toHexString(title.hashCode()) }
    }

    // ---- parsing the stored "Search info" (allowlisted lines only) ------------------------------

    private val SEARCH = Regex("^My search \\d+: (.*)\\.$")
    private val SCORE_V2 = Regex("^\\*?Score: [0-9.]+ \\(song [0-9.n/a]+, artist [0-9.n/a]+\\)$")
    private val SCORE_V1 = Regex("^\\*?The JaroWinklerDistance: [0-9.,]+$")

    fun searches(info: String?): List<String> =
        info.orEmpty().lines().mapNotNull { SEARCH.find(it.trim())?.groupValues?.get(1) }.distinct()

    fun scoreLines(info: String?): List<String> =
        info.orEmpty().lines().map(String::trim).filter { SCORE_V2.matches(it) || SCORE_V1.matches(it) }

    fun matcher(info: String?): String? {
        val lines = scoreLines(info)
        return when {
            lines.any { SCORE_V2.matches(it) } -> "SongMatcher v${SongMatcher.VERSION}"
            lines.any { SCORE_V1.matches(it) } -> "TrackMatcher v1"
            else -> null
        }
    }
}

/** Replaces known secret values in user-typed text (defense in depth; the allowlist is primary). */
class Redactor(secrets: Collection<String?>) {
    private val values = secrets.filterNotNull().map(String::trim).filter { it.length >= MIN_LENGTH }.distinct()
        .sortedByDescending { it.length }

    fun redact(text: String): String = values.fold(text) { acc, v -> acc.replace(v, REDACTED, ignoreCase = true) }

    companion object {
        const val REDACTED = "[redacted]"

        /** Shorter values (e.g. a 3-letter account name) would also erase ordinary words. */
        const val MIN_LENGTH = 4
    }
}

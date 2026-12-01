package com.jaime.addtracksspotifynowplaying.core

/**
 * Which notifications count as Now Playing songs. Editable by the user (Settings → Detection) so a
 * phone that uses another package or channel can be fixed without an app update.
 *
 * @property packages accepted posting packages (case-insensitive).
 * @property channels accepted notification channel ids (case-insensitive). Empty = any channel of an
 * accepted package (the pre-5.1 behavior).
 */
data class DetectionConfig(val packages: Set<String>, val channels: Set<String>) {

    fun matchesPackage(postingPackage: String?): Boolean =
        postingPackage != null && packages.any { it.equals(postingPackage, ignoreCase = true) }

    fun matchesChannel(channelId: String?): Boolean =
        channels.isEmpty() || channelId == null || channels.any { it.equals(channelId, ignoreCase = true) }

    fun matches(postingPackage: String?, channelId: String?): Boolean =
        matchesPackage(postingPackage) && matchesChannel(channelId)

    companion object {
        @JvmField
        val DEFAULT = DetectionConfig(
            packages = NotificationFilter.NOW_PLAYING_PACKAGES,
            channels = setOf(NotificationFilter.MUSIC_CHANNEL_ID),
        )

        /**
         * Channels of Android System Intelligence that are known not to be songs (seen on a Pixel 3 /
         * Android 12). They never trigger the "different channel" hint.
         */
        @JvmField
        val KNOWN_NON_MUSIC_CHANNELS: Set<String> = setOf("Captions", "aiai_superpacks_channel_id")
    }
}

/** Validation of user input in the advanced detection settings. */
object DetectionInput {

    sealed interface Result {
        data class Valid(val value: String) : Result
        data class Invalid(val reason: Reason) : Result
    }

    enum class Reason { EMPTY, BAD_PACKAGE_FORMAT, TOO_LONG, DUPLICATE }

    /** Java package-name rules used by Android: at least two segments, each starting with a letter. */
    private val PACKAGE = Regex("^[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+$")
    private const val MAX_LENGTH = 255

    fun validatePackage(input: String, existing: Collection<String>): Result {
        val value = input.trim()
        return when {
            value.isEmpty() -> Result.Invalid(Reason.EMPTY)
            value.length > MAX_LENGTH -> Result.Invalid(Reason.TOO_LONG)
            !PACKAGE.matches(value) -> Result.Invalid(Reason.BAD_PACKAGE_FORMAT)
            existing.any { it.equals(value, ignoreCase = true) } -> Result.Invalid(Reason.DUPLICATE)
            else -> Result.Valid(value)
        }
    }

    /** Channel ids are free-form strings chosen by the posting app; only basic checks apply. */
    fun validateChannel(input: String, existing: Collection<String>): Result {
        val value = input.trim()
        return when {
            value.isEmpty() -> Result.Invalid(Reason.EMPTY)
            value.length > MAX_LENGTH -> Result.Invalid(Reason.TOO_LONG)
            existing.any { it.equals(value, ignoreCase = true) } -> Result.Invalid(Reason.DUPLICATE)
            else -> Result.Valid(value)
        }
    }
}

/** Helpers for the "Detect Now Playing" feature. Nothing here is persisted. */
object DetectionCandidates {

    /** "Bohemian Rhapsody by Queen" -> "B•••••• R•••••• b• Q••••": enough to recognize, nothing more. */
    @JvmStatic
    fun maskTitle(title: String?): String {
        if (title.isNullOrBlank()) return ""
        return title.trim().split(Regex("\\s+")).joinToString(" ") { word ->
            val first = word.codePointAt(0)
            val firstLen = Character.charCount(first)
            String(Character.toChars(first)) + "•".repeat((word.codePointCount(firstLen, word.length)).coerceAtMost(8))
        }
    }

    /** Higher is more likely to be the Now Playing song notification. */
    @JvmStatic
    fun likelihood(postingPackage: String, channelId: String?, config: DetectionConfig = DetectionConfig.DEFAULT): Int {
        val knownPackage = NotificationFilter.NOW_PLAYING_PACKAGES.any { it.equals(postingPackage, ignoreCase = true) } ||
            config.matchesPackage(postingPackage)
        val musicChannel = channelId?.contains(NotificationFilter.MUSIC_CHANNEL_MARKER, ignoreCase = true) == true
        val knownOther = channelId != null && DetectionConfig.KNOWN_NON_MUSIC_CHANNELS.any { it.equals(channelId, true) }
        return when {
            knownPackage && musicChannel -> 3
            knownPackage && !knownOther -> 2
            musicChannel -> 1
            else -> 0
        }
    }
}

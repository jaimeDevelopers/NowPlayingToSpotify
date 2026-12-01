package com.jaime.addtracksspotifynowplaying.core

import java.util.regex.Pattern

/**
 * Pure title-parsing logic (originally in GetNowPlayingNotifications / Spotify.java).
 *
 * Java `String.split` semantics are kept on purpose (trailing empty parts dropped), which is why
 * [Pattern.split] is used instead of Kotlin's `split`.
 */
object TitleParser {

    /**
     * Separator used by Pixel "Now Playing" between song and artist, keyed by the device language.
     * Languages without an entry (pl, ru, ja, ...) use the "unsupported" path, which strips all
     * Unicode punctuation (`–`, `,`, `(`, `)` ...) instead.
     */
    @JvmField
    val SEPARATORS: Map<String, String> = linkedMapOf(
        "en" to " by ",
        "es" to " de ",
        "de" to " von ",
        "fr" to " par ",
        "it" to " di ",
        "nl" to " van ",
        "pt" to " de ",
    )

    private val PUNCTUATION = Regex("\\p{P}")
    private val FEAT = Regex("(?i)feat")
    private val FT = Regex("(?i)ft")
    private val REMIX = Regex("(?i)remix")
    private val MULTI_SPACE = Regex("  +")

    /** @return the separator for the language, or null when the language is unsupported. */
    @JvmStatic
    fun separatorFor(languageCode: String?): String? = SEPARATORS[languageCode]

    /**
     * Splits on the separator and joins the parts with one space. Returns an EMPTY string when the
     * separator is absent (pre-existing behavior).
     */
    @JvmStatic
    fun joinSupported(separator: String, title: String): String {
        val parts = Pattern.compile(separator).split(title)
        return if (parts.size > 1) parts.joinToString(" ") else ""
    }

    @JvmStatic
    fun normalizeUnsupported(title: String): String = title
        .replace(PUNCTUATION, " ")
        .replace(FEAT, " ")
        .replace(FT, " ")
        .replace(REMIX, " ")
        .replace(MULTI_SPACE, " ")
        .trim()

    /** Growing word prefixes tried one by one when the full normalized query finds nothing. */
    @JvmStatic
    fun prefixQueries(normalized: String): List<String> {
        val buffer = StringBuilder()
        return Pattern.compile(" ").split(normalized).map { word ->
            buffer.append(word)
            buffer.toString().also { buffer.append(' ') }
        }
    }
}

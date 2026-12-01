package com.jaime.addtracksspotifynowplaying.core

/** The text fields of a posted notification that may carry the song (all optional). */
data class NotificationFields(
    val title: String? = null,
    val text: String? = null,
    val subText: String? = null,
    val bigText: String? = null,
)

/** How the song was read from the notification (logged; shown in reports). */
enum class NowPlayingFormat {
    /** "Song by Artist" in android.title — the legacy format (verified on a Pixel 3, Android 12). */
    TITLE_WITH_SEPARATOR,

    /** Song in android.title, artist in another field (text / subText / bigText). Unverified. */
    SPLIT_FIELDS,

    /** No usable title; "Song by Artist" in another field. Unverified. */
    TEXT_WITH_SEPARATOR,

    /** Only a title (e.g. pl/ru/ja "Song – Artist", or a title without the separator). */
    TITLE_ONLY,
}

data class ExtractedSong(
    /** Text handed to the existing pipeline (debounce, TitleParser, recognition). */
    val title: String,
    val format: NowPlayingFormat,
    /** Which field gave the artist/song for SPLIT_FIELDS / TEXT_WITH_SEPARATOR ("text", "subText", "bigText"). */
    val field: String? = null,
)

/**
 * Reads the song from a Now Playing notification. The legacy notification is verified (Pixel 3,
 * Android 12): android.title = "Song by Artist" and android.text = a hint ("Tap to see your song
 * history"). The notifications Google restored in Sept 2026 show title and artist, but their exact
 * fields are NOT verified, so other formats are accepted:
 *
 * 1. "Song by Artist" in the title (the language separator) -> unchanged legacy behavior.
 * 2. Split: title = song, first of text / subText / bigText = artist (a leading "by " and an
 *    " · Album" suffix are removed) -> rebuilt as "Song by Artist" (" – " for languages without a
 *    separator) so the rest of the pipeline is unchanged.
 * 3. No title: "Song by Artist" in another field.
 * 4. Otherwise the title alone.
 *
 * On the legacy channel ([legacyChannel]) the other fields hold the hint, so a split is only tried
 * when a supported-language title lacks its separator; for pl/ru/ja (no separator) the title is used
 * as before.
 */
object NowPlayingExtractor {

    private val SUFFIX = Regex("\\s+[·•|]\\s+.*$")

    fun extract(fields: NotificationFields, separator: String?, legacyChannel: Boolean): ExtractedSong? {
        val title = fields.title.clean()
        // Legacy paths hand over the title exactly as posted (TitleParser's characterized behavior,
        // e.g. extra whitespace, depends on it).
        val raw = fields.title
        if (title != null && raw != null && separator != null && raw.contains(separator)) {
            return ExtractedSong(raw, NowPlayingFormat.TITLE_WITH_SEPARATOR)
        }
        val splitAllowed = !legacyChannel || separator != null
        val others = listOf(
            "text" to fields.text.clean(),
            "subText" to fields.subText.clean(),
            "bigText" to fields.bigText?.lineSequence()?.map { it.clean() }?.firstOrNull { it != null },
        ).filter { (_, v) -> v != null && !v.equals(title, ignoreCase = true) }

        if (title == null) {
            // No title: a field that holds the whole "Song by Artist".
            val whole = others.firstOrNull { (_, v) -> separator != null && v!!.contains(separator) }
            return whole?.let { (field, v) -> ExtractedSong(v!!, NowPlayingFormat.TEXT_WITH_SEPARATOR, field) }
        }
        if (splitAllowed) {
            others.firstOrNull()?.let { (field, v) ->
                val artist = artistOf(v!!, separator)
                if (artist != null) return ExtractedSong(title + (separator ?: " – ") + artist, NowPlayingFormat.SPLIT_FIELDS, field)
            }
        }
        return ExtractedSong(raw ?: title, NowPlayingFormat.TITLE_ONLY)
    }

    /** "by Queen · A Night at the Opera" -> "Queen". */
    private fun artistOf(value: String, separator: String?): String? {
        var v = value.replace(SUFFIX, "").trim()
        val word = separator?.trim()
        if (word != null && v.startsWith("$word ", ignoreCase = true)) v = v.substring(word.length + 1).trim()
        return v.ifBlank { null }
    }

    private fun String?.clean(): String? = this?.replace(Regex("\\s+"), " ")?.trim()?.ifBlank { null }
}

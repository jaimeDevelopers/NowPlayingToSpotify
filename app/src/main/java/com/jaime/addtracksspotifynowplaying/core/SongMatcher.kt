package com.jaime.addtracksspotifynowplaying.core

import org.apache.commons.text.similarity.JaroWinklerSimilarity
import java.text.DecimalFormat
import java.text.Normalizer
import java.util.Locale

/**
 * Song matching v2: picks the Spotify track for a Now Playing title.
 *
 * Differences from [TrackMatcher] (v1, kept as the characterized baseline):
 * - text is normalized for matching only (case, accents, parentheticals, feat., version suffixes,
 *   punctuation); the search strings sent to Spotify are unchanged;
 * - song name and artist are compared field by field (every possible song/artist split of the title
 *   is tried) and combined; a token-set score makes word order irrelevant;
 * - the best combined score wins; popularity only breaks near-ties, and a missing popularity
 *   (Spotify Development Mode) never disqualifies a candidate;
 * - "tribute" candidates are skipped unless the title asks for one (v1 rejected the whole query).
 *
 * Scores use [JaroWinklerSimilarity] (1.0 = identical), never the distance.
 */
class SongMatcher(
    private val threshold: Double = DEFAULT_THRESHOLD,
) {

    class Candidate<T>(
        val track: T,
        val name: String,
        val artists: List<String>,
        /** Null when Spotify omits it (Development-Mode apps). */
        val popularity: Int?,
    )

    /** The Now Playing side, prepared once per title. */
    class Query internal constructor(
        val title: String,
        internal val full: String,
        internal val splits: List<Pair<String, String>>,
        internal val titleVariants: Set<String>,
        internal val wantsTribute: Boolean,
    )

    data class Scored<T>(val candidate: Candidate<T>, val score: Double, val song: Double, val artist: Double)

    private val jw = JaroWinklerSimilarity()

    /**
     * @param separator the language separator ([TitleParser.separatorFor]); null for unsupported
     *   languages, where the usual Now Playing layouts are tried in both orders.
     */
    fun query(title: String, separator: String?): Query {
        val splits = LinkedHashSet<Pair<String, String>>()
        if (separator != null) {
            var i = title.indexOf(separator)
            while (i >= 0) {
                splits += title.substring(0, i) to title.substring(i + separator.length)
                i = title.indexOf(separator, i + 1)
            }
        } else {
            unsupportedSplits(title).forEach { (a, b) -> splits += a to b; splits += b to a }
        }
        val prepared = splits
            .map { (song, artist) -> MatchText.song(song) to MatchText.artist(artist) }
            .filter { (s, a) -> s.isNotEmpty() && a.isNotEmpty() }
            .distinct()
        val lower = MatchText.basic(title)
        return Query(
            title = title,
            full = MatchText.basic(TitleParser.normalizeUnsupported(title)),
            splits = prepared,
            titleVariants = MatchText.variants(lower),
            wantsTribute = "tribute" in lower,
        )
    }

    fun score(q: Query, c: Candidate<*>): Scored<*> = scoreOf(q, c)

    private fun <T> scoreOf(q: Query, c: Candidate<T>): Scored<T> {
        val name = MatchText.song(c.name)
        val artistsNorm = c.artists.map(MatchText::artist).filter { it.isNotEmpty() }
        val joined = artistsNorm.joinToString(" ")

        var best = Scored(c, 0.0, 0.0, 0.0)
        for ((song, artist) in q.splits) {
            val s = sim(song, name)
            val combined: Double
            val a: Double
            if (MatchText.comparable(artist, joined)) {
                a = maxOf(sim(artist, joined), artistsNorm.maxOfOrNull { sim(artist, it) } ?: 0.0)
                combined = SONG_WEIGHT * s + (1 - SONG_WEIGHT) * a
            } else {
                // Different scripts (米津玄師 vs "Kenshi Yonezu"): the artist cannot be compared, which
                // is no evidence either way. Rely on the song name, discounted.
                a = Double.NaN
                combined = s * UNCOMPARABLE_ARTIST_FACTOR
            }
            if (combined > best.score) best = Scored(c, combined, s, a)
        }
        // Only when the title has no usable song/artist split: whole-string comparison.
        if (q.splits.isEmpty()) {
            val full = sim(q.full, MatchText.basic("$name $joined"))
            best = Scored(c, full * FULL_STRING_FACTOR, full, full)
        }

        val candidateVariants = MatchText.variants(MatchText.basic(c.name + " " + c.artists.joinToString(" ")))
        var penalty = 0.0
        // A karaoke/live/cover... version the title did not ask for.
        if ((candidateVariants - q.titleVariants).isNotEmpty()) penalty += VARIANT_PENALTY
        // The title asks for one (e.g. "(Live)") and this candidate is not it: prefer the one that is.
        if ((q.titleVariants - candidateVariants).isNotEmpty()) penalty += MISSING_VARIANT_PENALTY
        return if (penalty == 0.0) best else best.copy(score = best.score - penalty)
    }

    /** Ranks all candidates of one search query. @return the pick, or null when none is good enough. */
    fun <T> pick(q: Query, candidates: List<Candidate<T>>, report: StringBuilder? = null): T? {
        val scored = candidates
            .filter { q.wantsTribute || !isTribute(it) }
            .map { scoreOf(q, it) }
        val top = scored.maxOfOrNull { it.score } ?: return null
        // Near-ties: the more popular track (usually the original release); unknown popularity
        // loses to a known one, and among equals Spotify's own order is kept.
        val winner = scored
            .filter { it.score >= top - TIE_MARGIN }
            .maxWithOrNull(compareBy<Scored<T>> { it.candidate.popularity ?: -1 }.thenByDescending { it.score })
            ?: return null
        val accepted = winner.score >= threshold
        report?.append("\n\n")?.append(line(winner, q, accepted))
        return if (accepted) winner.candidate.track else null
    }

    private fun line(s: Scored<*>, q: Query, accepted: Boolean): String {
        val f = DecimalFormat("0.0000")
        val c = s.candidate
        return (if (accepted) "*" else "") + "Score: " + f.format(s.score) +
            " (song " + f.format(s.song) + ", artist " + (if (s.artist.isNaN()) "n/a" else f.format(s.artist)) + ")" +
            "\nStream: " + c.name + " by: " + c.artists.joinToString(", ") +
            " with a popularity " + (c.popularity?.toString() ?: "unknown") +
            "\nGoogle: " + q.title
    }

    private fun isTribute(c: Candidate<*>): Boolean =
        "tribute" in c.name.lowercase(Locale.ROOT) || c.artists.any { "tribute" in it.lowercase(Locale.ROOT) }

    /** Field similarity: the better of Jaro-Winkler and an order-insensitive token-set score. */
    internal fun sim(a: String, b: String): Double {
        if (a.isEmpty() || b.isEmpty()) return 0.0
        if (a == b) return 1.0
        return maxOf(jw.apply(a, b), tokenSet(a, b))
    }

    /** Dice coefficient over word sets; words count as equal when nearly identical (typos, plurals). */
    internal fun tokenSet(a: String, b: String): Double {
        val ta = a.split(' ').filter { it.isNotEmpty() }.distinct()
        val tb = b.split(' ').filter { it.isNotEmpty() }.distinct().toMutableList()
        if (ta.isEmpty() || tb.isEmpty()) return 0.0
        val total = ta.size + tb.size
        var matches = 0
        for (t in ta) {
            val hit = tb.firstOrNull { it == t } ?: tb.firstOrNull { it.length > 3 && jw.apply(it, t) >= TOKEN_EQUAL }
            if (hit != null) {
                matches++
                tb.remove(hit)
            }
        }
        return 2.0 * matches / total
    }

    companion object {
        /** Shown in reports ("SongMatcher v2"); bump when the scoring changes. */
        const val VERSION = 2

        /** Calibrated on the evaluation set (see SongMatchingEvaluationTest / MIGRATION_NOTES). */
        const val DEFAULT_THRESHOLD = 0.80
        const val SONG_WEIGHT = 0.55
        const val TIE_MARGIN = 0.02
        const val VARIANT_PENALTY = 0.10

        /** Just above [TIE_MARGIN]: decides between versions without rejecting the plain one. */
        const val MISSING_VARIANT_PENALTY = 0.03
        const val TOKEN_EQUAL = 0.92

        /** Song-only score when the artist names are written in different scripts. */
        const val UNCOMPARABLE_ARTIST_FACTOR = 0.85

        /** Whole-string comparison cannot tell song from artist, so it counts a little less. */
        const val FULL_STRING_FACTOR = 0.95

        private val PAREN_SPLIT = Regex("^(.+?)\\s*[(（](.+)[)）]\\s*$")
        private val BRACKET_SPLIT = Regex("^(.+?)\\s*[「『](.+)[」』]\\s*$")
        private val DASH_SPLIT = Regex("\\s+[–—-]\\s+")

        /** Layouts Now Playing uses in languages without a separator: "Song – Artist", "Song, Artist", "Song (Artist)", "Artist「Song」". */
        internal fun unsupportedSplits(title: String): List<Pair<String, String>> = buildList {
            PAREN_SPLIT.find(title)?.let { add(it.groupValues[1] to it.groupValues[2]) }
            BRACKET_SPLIT.find(title)?.let { add(it.groupValues[2] to it.groupValues[1]) }
            DASH_SPLIT.findAll(title).forEach { add(title.substring(0, it.range.first) to title.substring(it.range.last + 1)) }
            var i = title.indexOf(", ")
            while (i >= 0) {
                add(title.substring(0, i) to title.substring(i + 2))
                i = title.indexOf(", ", i + 1)
            }
        }
    }
}

/** Text normalization used only for matching (never for the Spotify search strings). */
internal object MatchText {
    private val LATIN_MARKS = Regex("[\\u0300-\\u036f]")
    private val BRACKETED = Regex("\\s*[(\\[{（【［][^)\\]}）】］]*[)\\]}）】］]")
    // Not "with": it is part of many titles ("Dancing with Myself"); "(with X)" is removed as a bracket.
    private val FEAT = Regex("(?i)\\s(feat\\.?|ft\\.|featuring)\\s.*$")
    private val ARTIST_JOINERS = Regex("(?i)\\s(feat\\.?|ft\\.?|featuring|x|and|with)\\s|\\s*[&,+/]\\s*")

    /** " - 2011 Remaster", " - Live at Wembley", " - Radio Edit", " - Single Version", " - Bonus Track" ... */
    private val VERSION_SUFFIX = Regex(
        "(?i)\\s[-–—]\\s(?!.*remix).*\\b(remaster(ed)?|live|radio|edit|version|mono|stereo|bonus|demo|single|mix|from)\\b.*$",
    )
    private val PUNCT = Regex("[\\p{P}\\p{S}]")
    private val SPACES = Regex("\\s+")

    /** Words that mark a different recording than the plain original. */
    private val VARIANT_WORDS = listOf(
        "live", "karaoke", "instrumental", "acoustic", "remix", "cover", "tribute", "lullaby",
        "sped up", "slowed", "piano version", "made famous", "8-bit", "8 bit",
    )

    /**
     * Lowercase, Latin accents removed, Cyrillic transliterated (Spotify often lists Russian artists
     * in Latin: "Кино" = "Kino"), punctuation to spaces. Other scripts are kept as they are.
     */
    fun basic(s: String): String {
        val decomposed = Normalizer.normalize(s.lowercase(Locale.ROOT), Normalizer.Form.NFD).replace(LATIN_MARKS, "")
        val composed = Normalizer.normalize(decomposed, Normalizer.Form.NFC)
        val latin = buildString(composed.length) { composed.forEach { ch -> append(CYRILLIC[ch] ?: ch) } }
        return latin.replace(PUNCT, " ").replace(SPACES, " ").trim()
    }

    /** Whether two normalized strings share a writing system (otherwise similarity is meaningless). */
    fun comparable(a: String, b: String): Boolean {
        val sa = scripts(a)
        val sb = scripts(b)
        return sa.isEmpty() || sb.isEmpty() || sa.any { it in sb }
    }

    private fun scripts(s: String): Set<Character.UnicodeScript> = s.codePoints()
        .filter { Character.isLetter(it) }
        .mapToObj { Character.UnicodeScript.of(it) }
        .collect(java.util.stream.Collectors.toSet())

    // Simple Russian/Ukrainian romanization; only needs to make the same name look alike.
    private val CYRILLIC: Map<Char, String> = mapOf(
        'а' to "a", 'б' to "b", 'в' to "v", 'г' to "g", 'д' to "d", 'е' to "e", 'ё' to "e", 'ж' to "zh",
        'з' to "z", 'и' to "i", 'й' to "y", 'к' to "k", 'л' to "l", 'м' to "m", 'н' to "n", 'о' to "o",
        'п' to "p", 'р' to "r", 'с' to "s", 'т' to "t", 'у' to "u", 'ф' to "f", 'х' to "kh", 'ц' to "ts",
        'ч' to "ch", 'ш' to "sh", 'щ' to "shch", 'ъ' to "", 'ы' to "y", 'ь' to "", 'э' to "e", 'ю' to "yu",
        'я' to "ya", 'і' to "i", 'ї' to "yi", 'є' to "ye", 'ґ' to "g",
    )

    fun song(s: String): String = basic(s.replace(VERSION_SUFFIX, "").replace(BRACKETED, " ").replace(FEAT, ""))

    /** Main artist(s) only: featured artists and joiners removed. */
    fun artist(s: String): String = basic(s.replace(BRACKETED, " ").replace(FEAT, "").replace(ARTIST_JOINERS, " "))

    fun variants(basicText: String): Set<String> =
        VARIANT_WORDS.filter { Regex("\\b" + Regex.escape(it.replace("-", " ")) + "\\b").containsMatchIn(basicText) }.toSet()
}

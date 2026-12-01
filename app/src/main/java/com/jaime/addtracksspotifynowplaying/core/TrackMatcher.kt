package com.jaime.addtracksspotifynowplaying.core

import org.apache.commons.text.similarity.JaroWinklerSimilarity
import java.text.DecimalFormat
import java.util.Locale

/**
 * Candidate selection (originally Spotify.searchSongSpotify). Behavior preserved, quirks included:
 * - commons-text 1.7's `JaroWinklerDistance` returned a SIMILARITY; since 1.7+ the same values come
 *   from [JaroWinklerSimilarity] (the old class now returns 1 - similarity);
 * - the "tribute" filter checks the artists of the LAST examined candidate;
 * - a perfect match only replaces the current best if it is at least as popular;
 * - a perfect match that does not win re-appends the previous report line.
 */
class TrackMatcher {

    class Candidate<T>(
        @JvmField val track: T,
        @JvmField val name: String,
        @JvmField val artists: List<String>,
        @JvmField val popularity: Int,
    )

    /** Mutable state shared by all result pages of one search query. */
    class State<T> internal constructor(internal var lastReport: String) {
        internal var maxScore = 0.60
        internal var maxPopularity = INITIAL_MAX_POPULARITY
        internal var perfectMode = false
        internal var best: Candidate<T>? = null
        internal var lastArtists = ""

        fun best(): T? = best?.track
    }

    private val similarity = JaroWinklerSimilarity()

    fun score(left: String, right: String): Double = similarity.apply(left, right)

    /** Starts a search query: writes the "My search" header exactly like the original. */
    fun <T> begin(limit: Int, query: String, report: StringBuilder): State<T> {
        val header = "My search $limit: $query."
        if (report.isEmpty()) report.append(header) else report.append('\n').append(header)
        return State(header)
    }

    fun <T> consider(st: State<T>, c: Candidate<T>, notification: String, report: StringBuilder) {
        val numberFormat = DecimalFormat("#.0000")
        val artists = c.artists.joinToString(separator = "") { " $it" }
        st.lastArtists = artists
        val searched = c.name + " " + artists.trim()
        val score = score(searched, notification)
        val popularity = c.popularity

        if (score < st.maxScore) return
        st.maxScore = score
        fun line(prefix: String) = prefix + "The JaroWinklerDistance: " + numberFormat.format(score) +
            "\nStream: " + searched + " with a popularity " + popularity + "\nGoogle: " + notification

        if (score >= PERFECT_SCORE) {
            st.perfectMode = true
            if (popularity >= st.maxPopularity || st.best == null) {
                st.maxPopularity = popularity
                st.best = c
                st.lastReport = line("*")
            } else if (popularity > 20) {
                st.lastReport = line("")
            }
            report.append("\n\n").append(st.lastReport)
        } else if (popularity >= st.maxPopularity && !st.perfectMode) {
            st.maxPopularity = popularity
            st.best = c
            st.lastReport = line("*")
            report.append("\n\n").append(st.lastReport)
        }
    }

    /** Original "tribute" filter, applied once after all pages were examined. */
    fun <T> applyTributeFilter(st: State<T>, query: String): T? {
        val best = st.best ?: return null
        val locale = Locale.getDefault()
        val isTribute = best.name.lowercase(locale).contains(TRIBUTE) ||
            st.lastArtists.lowercase(locale).contains(TRIBUTE)
        return if (isTribute && !query.lowercase(locale).contains(TRIBUTE)) null else best.track
    }

    companion object {
        const val PERFECT_SCORE = 0.98

        /**
         * Starting popularity bar. Also used for tracks whose `popularity` is missing (field removed
         * for Spotify Development-Mode apps in Feb 2026): such candidates then compete on score only.
         */
        const val INITIAL_MAX_POPULARITY = 10
        private const val TRIBUTE = "tribute"
    }
}

package com.jaime.addtracksspotifynowplaying.core

/** Order of Spotify searches performed for a Now Playing title (behavior preserved). */
object TrackSearchFlow {

    /** One Spotify search: [notification] is the text candidates are compared against. */
    fun interface Searcher<T : Any> {
        fun search(notification: String, query: String): T?
    }

    /** Suspending variant used by the app; [Searcher] is kept for the characterization tests. */
    fun interface SuspendSearcher<T : Any> {
        suspend fun search(notification: String, query: String): T?
    }

    @JvmStatic
    fun <T : Any> search(separator: String?, title: String, searcher: Searcher<T>): T? = plan(separator, title)
        .firstNotNullOfOrNull { (notification, query) -> searcher.search(notification, query) }

    suspend fun <T : Any> search(separator: String?, title: String, searcher: SuspendSearcher<T>): T? {
        for ((notification, query) in plan(separator, title)) {
            searcher.search(notification, query)?.let { return it }
        }
        return null
    }

    // The searches are sequential and stop at the first hit, so a lazy plan is equivalent to the
    // original nested if/else code.
    private fun plan(separator: String?, title: String): Sequence<Pair<String, String>> = sequence {
        if (separator != null) {
            val joined = TitleParser.joinSupported(separator, title)
            if (joined.isNotEmpty()) {
                yield(joined to joined)
                yieldAll(unsupportedPlan(joined))
            } else {
                // No separator in the title: search the full title with the usual normalization
                // (was a quirk: an EMPTY query was sent, so these songs always failed).
                yieldAll(unsupportedPlan(title))
            }
        } else {
            yieldAll(unsupportedPlan(title))
        }
    }

    private fun unsupportedPlan(title: String): Sequence<Pair<String, String>> = sequence {
        val processed = TitleParser.normalizeUnsupported(title)
        yield(processed to processed)
        TitleParser.prefixQueries(processed).forEach { yield(processed to it) }
    }
}

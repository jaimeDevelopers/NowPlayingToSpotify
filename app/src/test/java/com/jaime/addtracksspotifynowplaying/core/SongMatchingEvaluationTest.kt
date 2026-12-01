package com.jaime.addtracksspotifynowplaying.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.text.Normalizer
import java.util.Locale
import java.util.regex.Pattern

/**
 * Offline evaluation of song matching on REAL Spotify search results (recorded on a device with the
 * debug hook `--es mode record`, see MIGRATION_NOTES). Both methods run through the same search plan
 * as the app: queries in plan order, at most 50 results per query, first query with a pick wins.
 *
 * Writes app/build/matching-report.txt and guards against regressions.
 */
class SongMatchingEvaluationTest {

    private data class Track(val name: String, val artists: List<String>, val popularity: Int?, val uri: String?)
    private data class Q(val notification: String, val query: String, val items: List<Track>)
    private data class Case(
        val id: String, val cat: String, val lang: String, val title: String,
        val artist: String?, val aliases: List<String>, val name: Pattern?, val allow: Pattern?, val queries: List<Q>,
    )
    private enum class Outcome { CORRECT, WRONG, MISSED, NONE_OK }
    private data class Metrics(val tp: Int, val fp: Int, val fn: Int, val tn: Int) {
        val precision get() = if (tp + fp == 0) 1.0 else tp.toDouble() / (tp + fp)
        val recall get() = tp.toDouble() / (tp + fn + fpOnPositives)
        var fpOnPositives = 0
        override fun toString() = "precision %.3f (%d/%d)  recall %.3f (%d/%d)  [correct %d, wrong %d, missed %d, correct-none %d]"
            .format(precision, tp, tp + fp, recall, tp, tp + fn + fpOnPositives, tp, fp, fn, tn)
    }

    private val reject: Pattern = Pattern.compile(
        Json.parseToJsonElement(resource("matching/cases.json")).jsonObject.str("reject"),
        Pattern.UNICODE_CHARACTER_CLASS,
    )

    /** Development set (used to design and calibrate v2). */
    private val cases = load("matching/cases.json")

    /** Held-out set: recorded after v2 and its threshold were frozen; never used for tuning. */
    private val holdout = load("matching/holdout.json")

    private fun load(path: String): List<Case> {
        val root = Json.parseToJsonElement(resource(path)).jsonObject
        return root.getValue("cases").jsonArray.map { it.jsonObject }.map { c ->
            val id = c.str("id")
            val expect = c["expect"]?.takeUnless { it is JsonNull }?.jsonObject
            val rec = Json.parseToJsonElement(resource("matching/recorded/$id.json")).jsonObject
            Case(
                id = id, cat = c.str("cat"), lang = c.str("lang"), title = c.str("title"),
                artist = expect?.str("artist"),
                aliases = expect?.get("aliases")?.jsonArray?.map { it.jsonPrimitive.content }.orEmpty(),
                name = expect?.let { Pattern.compile(it.str("name"), Pattern.UNICODE_CHARACTER_CLASS) },
                allow = expect?.get("allow")?.let { Pattern.compile(it.jsonPrimitive.content) },
                queries = rec.getValue("queries").jsonArray.map { q ->
                    val o = q.jsonObject
                    Q(o.str("notification"), o.str("query"), o.getValue("items").jsonArray.map { t ->
                        val to = t.jsonObject
                        Track(
                            to.str("name"),
                            to.getValue("artists").jsonArray.map { it.jsonPrimitive.content },
                            to["popularity"]?.jsonPrimitive?.intOrNull,
                            to["uri"]?.jsonPrimitive?.contentOrNull,
                        )
                    })
                },
            )
        }
    }

    // ---- the two methods, driven exactly like SpotifyRepository.searchOne ---------------------------

    private fun v1(c: Case): Track? {
        val matcher = TrackMatcher()
        for (q in c.queries) {
            if (q.query.isBlank()) continue
            val st = matcher.begin<Track>(10, q.query, StringBuilder())
            q.items.take(50).forEach {
                matcher.consider(st, TrackMatcher.Candidate(it, it.name, it.artists, it.popularity ?: TrackMatcher.INITIAL_MAX_POPULARITY), q.notification, StringBuilder())
            }
            matcher.applyTributeFilter(st, q.query)?.let { return it }
        }
        return null
    }

    private fun v2(c: Case, threshold: Double = SongMatcher.DEFAULT_THRESHOLD): Track? {
        val matcher = SongMatcher(threshold)
        val query = matcher.query(c.title, TitleParser.separatorFor(c.lang))
        for (q in c.queries) {
            if (q.query.isBlank()) continue
            matcher.pick(query, q.items.take(50).map { SongMatcher.Candidate(it, it.name, it.artists, it.popularity) })?.let { return it }
        }
        return null
    }

    // ---- scoring ----------------------------------------------------------------------------------

    private fun key(s: String) = Normalizer.normalize(s.lowercase(Locale.ROOT), Normalizer.Form.NFD)
        .replace(Regex("[\\u0300-\\u036f]"), "").let { Normalizer.normalize(it, Normalizer.Form.NFC) }

    private fun correct(c: Case, t: Track, aliases: Boolean): Boolean {
        val name = key(t.name)
        val names = listOf(c.artist!!) + if (aliases) c.aliases else emptyList()
        val artistOk = t.artists.any { a -> names.any { key(it) == key(a) } }
        val nameOk = c.name!!.matcher(name).find()
        val m = reject.matcher(name)
        var rejected = false
        while (m.find()) if (c.allow == null || !c.allow.matcher(m.group()).matches()) rejected = true
        return artistOk && nameOk && !rejected
    }

    private fun outcome(c: Case, pick: Track?, aliases: Boolean = true): Outcome = when {
        c.artist == null -> if (pick == null) Outcome.NONE_OK else Outcome.WRONG
        pick == null -> Outcome.MISSED
        correct(c, pick, aliases) -> Outcome.CORRECT
        else -> Outcome.WRONG
    }

    private fun metrics(outcomes: List<Pair<Case, Outcome>>): Metrics {
        val m = Metrics(
            tp = outcomes.count { it.second == Outcome.CORRECT },
            fp = outcomes.count { it.second == Outcome.WRONG },
            fn = outcomes.count { it.second == Outcome.MISSED },
            tn = outcomes.count { it.second == Outcome.NONE_OK },
        )
        // A wrong pick for a song that IS on Spotify is also a miss of the right one (recall).
        m.fpOnPositives = outcomes.count { it.second == Outcome.WRONG && it.first.artist != null }
        return m
    }

    private fun show(t: Track?) = t?.let { "${it.name} — ${it.artists.joinToString(", ")} (pop ${it.popularity ?: "?"})" } ?: "(no match)"

    @Test
    fun evaluate() {
        val out = StringBuilder()
        val (d1, d2) = evaluateSet("DEVELOPMENT SET (used to design and calibrate v2)", cases, out)
        out.appendLine()
        val (h1, h2) = evaluateSet("HELD-OUT SET (recorded after v2 was frozen)", holdout, out)
        File("build").mkdirs()
        File("build/matching-report.txt").writeText(out.toString())
        println(out)

        for ((name, m1, m2) in listOf(Triple("development", d1, d2), Triple("held-out", h1, h2))) {
            assertTrue("$name: v2 precision regressed: $m2 vs $m1", m2.precision >= m1.precision)
            assertTrue("$name: v2 recall regressed: $m2 vs $m1", m2.recall >= m1.recall)
        }
    }

    private fun evaluateSet(heading: String, cases: List<Case>, out: StringBuilder): Pair<Metrics, Metrics> {
        val r1 = cases.map { it to v1(it) }
        val r2 = cases.map { it to v2(it) }
        val o1 = r1.map { (c, t) -> c to outcome(c, t) }
        val o2 = r2.map { (c, t) -> c to outcome(c, t) }
        val m1 = metrics(o1)
        val m2 = metrics(o2)

        out.appendLine("== $heading: ${cases.size} cases, real Spotify results ==")
        out.appendLine("v1 (baseline, Jaro-Winkler on joined string, 0.60): $m1")
        out.appendLine("v2 (normalized, field-by-field + token set, ${SongMatcher.DEFAULT_THRESHOLD}): $m2")
        out.appendLine("Original labels (no artist aliases):")
        out.appendLine("  v1: ${metrics(r1.map { (c, t) -> c to outcome(c, t, aliases = false) })}")
        out.appendLine("  v2: ${metrics(r2.map { (c, t) -> c to outcome(c, t, aliases = false) })}")
        out.appendLine()
        out.appendLine("Per category (v1 correct / v2 correct / cases):")
        cases.groupBy { it.cat }.forEach { (cat, cs) ->
            val a = o1.count { it.first in cs && it.second in setOf(Outcome.CORRECT, Outcome.NONE_OK) }
            val b = o2.count { it.first in cs && it.second in setOf(Outcome.CORRECT, Outcome.NONE_OK) }
            out.appendLine("  %-16s %d / %d / %d".format(cat, a, b, cs.size))
        }
        out.appendLine()
        out.appendLine("v2 threshold sweep:")
        listOf(0.60, 0.65, 0.70, 0.72, 0.74, 0.76, 0.78, 0.80, 0.82, 0.84, 0.86, 0.88, 0.90, 0.95).forEach { th ->
            out.appendLine("  %.2f  %s".format(th, metrics(cases.map { it to outcome(it, v2(it, th)) })))
        }
        out.appendLine()
        out.appendLine("Per case:")
        cases.indices.forEach { i ->
            val c = cases[i]
            out.appendLine("${c.id} [${c.lang}] \"${c.title}\"")
            out.appendLine("   v1 ${o1[i].second.name.padEnd(8)} ${show(r1[i].second)}")
            out.appendLine("   v2 ${o2[i].second.name.padEnd(8)} ${show(r2[i].second)}")
        }
        return m1 to m2
    }

    /**
     * The recordings must match the search plan the app sends today; otherwise they are stale and
     * must be re-recorded (`--es mode record`). Also shows which cases a plan change affects.
     */
    @Test
    fun recordingsMatchTheCurrentSearchPlan() {
        val stale = (cases + holdout).filter { c ->
            val plan = mutableListOf<Pair<String, String>>()
            TrackSearchFlow.search(TitleParser.separatorFor(c.lang), c.title, TrackSearchFlow.Searcher<Any> { n, q -> plan += n to q; null })
            plan.distinct() != c.queries.map { it.notification to it.query }
        }
        assertTrue("stale recordings: ${stale.map { it.id }}", stale.isEmpty())
    }

    private fun resource(path: String): String =
        checkNotNull(javaClass.classLoader?.getResource(path)) { "missing test resource $path" }.readText()

    private fun JsonObject.str(k: String): String = getValue(k).jsonPrimitive.content
}

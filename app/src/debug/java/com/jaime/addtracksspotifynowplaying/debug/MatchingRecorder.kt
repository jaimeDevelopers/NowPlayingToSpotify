package com.jaime.addtracksspotifynowplaying.debug

import com.jaime.addtracksspotifynowplaying.AppContainer
import com.jaime.addtracksspotifynowplaying.core.TitleParser
import com.jaime.addtracksspotifynowplaying.core.TrackSearchFlow
import com.jaime.addtracksspotifynowplaying.data.spotify.SpotifyConfig
import com.jaime.addtracksspotifynowplaying.data.spotify.apiCall
import com.jaime.addtracksspotifynowplaying.data.spotify.getOrNull
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import java.io.File

/**
 * DEBUG ONLY. Records the real Spotify search results for one Now Playing title, for the offline
 * song-matching evaluation (app/src/test/resources/matching/). Every query the search plan can send
 * is fetched exactly like the app does (page size and result window from [SpotifyConfig]); results
 * are stored in Spotify's order. Nothing is added to any playlist and nothing is recorded in history.
 */
internal object MatchingRecorder {

    suspend fun record(container: AppContainer, dir: File, id: String, title: String, lang: String): String {
        val separator = TitleParser.separatorFor(lang)
        val plan = mutableListOf<Pair<String, String>>()
        // A searcher that never matches walks the whole plan.
        TrackSearchFlow.search(separator, title, TrackSearchFlow.Searcher<Any> { n, q -> plan += n to q; null })

        var requests = 0
        val json = buildJsonObject {
            put("id", id)
            put("title", title)
            put("lang", lang)
            putJsonArray("queries") {
                for ((notification, query) in plan.distinct()) {
                    addJsonObject {
                        put("notification", notification)
                        put("query", query)
                        putJsonArray("items") {
                            if (query.isBlank()) return@putJsonArray
                            var offset = 0
                            var remaining = Int.MAX_VALUE
                            while (remaining > 0) {
                                delay(250) // stay well below Spotify's rate limit
                                requests++
                                val page = apiCall {
                                    container.network.api.searchTracks(query, SpotifyConfig.SEARCH_PAGE_SIZE, offset)
                                }.getOrNull()?.tracks ?: break
                                if (page.items.isEmpty()) break
                                if (offset == 0) remaining = minOf(page.total, SpotifyConfig.SEARCH_MAX_RESULTS)
                                page.items.forEach { t ->
                                    addJsonObject {
                                        put("name", t.name)
                                        putJsonArray("artists") { t.artistNames.forEach { add(it) } }
                                        put("popularity", t.popularity?.let { JsonPrimitive(it) } ?: JsonNull)
                                        put("uri", t.trackUri)
                                    }
                                }
                                remaining -= SpotifyConfig.SEARCH_PAGE_SIZE
                                offset += SpotifyConfig.SEARCH_PAGE_SIZE
                            }
                        }
                    }
                }
            }
        }
        dir.mkdirs()
        File(dir, "$id.json").writeText(json.toString())
        return "recorded $id: ${plan.distinct().size} queries, $requests requests"
    }
}

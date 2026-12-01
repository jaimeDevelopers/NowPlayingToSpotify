package com.jaime.addtracksspotifynowplaying.data.spotify

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/** Lenient JSON: Spotify removes fields for some app modes; unknown/missing fields must not crash. */
val SpotifyJson = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
    coerceInputValues = true
    encodeDefaults = true
}

@Serializable
data class SpotifyUser(
    val id: String,
    /** Still returned for Development-Mode apps (only country/email/product/followers were removed). */
    @SerialName("display_name") val displayName: String? = null,
)

@Serializable
data class Paging<T>(
    val items: List<T> = emptyList(),
    val total: Int = 0,
    val next: String? = null,
)

@Serializable
data class SearchResponse(val tracks: Paging<SpotifyTrack>? = null)

@Serializable
data class SpotifyArtist(val name: String = "")

@Serializable
data class SpotifyAlbum(val name: String = "")

@Serializable
data class SpotifyTrack(
    val id: String? = null,
    val name: String = "",
    val artists: List<SpotifyArtist> = emptyList(),
    /** Shown in "Fix this song" results only. */
    val album: SpotifyAlbum? = null,
    /** Removed for Development-Mode apps since Feb 2026; null when absent. */
    val popularity: Int? = null,
    val type: String? = null,
    val uri: String? = null,
) {
    val artistNames: List<String> get() = artists.map { it.name }
    val trackUri: String? get() = uri ?: id?.let { "spotify:track:$it" }
}

@Serializable
data class ItemCount(val total: Int = 0)

@Serializable
data class PlaylistOwner(val id: String = "")

@Serializable
data class SpotifyPlaylist(
    val id: String,
    val name: String = "",
    val owner: PlaylistOwner? = null,
    /** Development-Mode shape (Feb 2026). */
    val items: ItemCount? = null,
    /** Extended-Quota / legacy shape. */
    val tracks: ItemCount? = null,
) {
    val itemTotal: Int get() = items?.total ?: tracks?.total ?: 0
}

/**
 * Entry of GET /playlists/{id}/items. New responses carry the object in `item`; legacy ones in
 * `track`, which in new responses may be a boolean. Both are read leniently.
 */
@Serializable
data class PlaylistEntry(
    @SerialName("added_at") val addedAt: String? = null,
    /** Who added it (user id); used so a correction never removes a track someone else added. */
    @SerialName("added_by") val addedBy: PlaylistOwner? = null,
    val item: JsonElement? = null,
    val track: JsonElement? = null,
) {
    fun trackOrNull(): SpotifyTrack? {
        val obj = (item as? JsonObject) ?: (track as? JsonObject) ?: return null
        val parsed = SpotifyJson.decodeFromJsonElement(SpotifyTrack.serializer(), obj)
        // Episodes have no artists and are not tracks.
        return parsed.takeIf { it.type == null || it.type == "track" }
    }
}

@Serializable
data class CreatePlaylistBody(
    val name: String,
    val public: Boolean = true,
    val collaborative: Boolean = false,
)

@Serializable
data class AddItemsBody(val uris: List<String>)

/** DELETE /playlists/{id}/items body (Feb 2026 shape; there is no "positions" field). */
@Serializable
data class RemoveItemsBody(
    val items: List<UriRef>,
    @SerialName("snapshot_id") val snapshotId: String? = null,
)

@Serializable
data class UriRef(val uri: String)

@Serializable
data class SnapshotResponse(@SerialName("snapshot_id") val snapshotId: String? = null)

@Serializable
data class TokenResponse(
    @SerialName("access_token") val accessToken: String,
    @SerialName("refresh_token") val refreshToken: String? = null,
    @SerialName("expires_in") val expiresIn: Int? = null,
)

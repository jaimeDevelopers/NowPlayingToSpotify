package com.jaime.addtracksspotifynowplaying.data.spotify

import retrofit2.http.Body
import retrofit2.http.FieldMap
import retrofit2.http.FormUrlEncoded
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query

/**
 * Spotify Web API endpoints used by the app, updated for the February 2026 changes:
 * - POST /v1/users/{id}/playlists  -> POST /v1/me/playlists
 * - /v1/playlists/{id}/tracks      -> /v1/playlists/{id}/items
 * - GET /v1/search limit max 10 for Development-Mode apps
 */
interface SpotifyWebApi {
    @GET("v1/me")
    suspend fun me(): SpotifyUser

    @GET("v1/me/playlists")
    suspend fun myPlaylists(@Query("limit") limit: Int, @Query("offset") offset: Int): Paging<SpotifyPlaylist>

    @POST("v1/me/playlists")
    suspend fun createPlaylist(@Body body: CreatePlaylistBody): SpotifyPlaylist

    @GET("v1/playlists/{id}/items")
    suspend fun playlistItems(
        @Path("id") playlistId: String,
        @Query("limit") limit: Int,
        @Query("offset") offset: Int,
    ): Paging<PlaylistEntry>

    @POST("v1/playlists/{id}/items")
    suspend fun addItems(@Path("id") playlistId: String, @Body body: AddItemsBody): SnapshotResponse

    @GET("v1/search")
    suspend fun searchTracks(
        @Query("q") query: String,
        @Query("limit") limit: Int,
        @Query("offset") offset: Int,
        @Query("type") type: String = "track",
    ): SearchResponse
}

interface SpotifyAccountsApi {
    @FormUrlEncoded
    @POST("api/token")
    suspend fun token(@FieldMap fields: Map<String, String>): TokenResponse
}

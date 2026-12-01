package com.jaime.addtracksspotifynowplaying.data.spotify

import com.jaime.addtracksspotifynowplaying.BuildConfig

object SpotifyConfig {
    const val CLIENT_ID = "eca6739ed51f4e10b3b3d6adc865f8bb"
    const val REDIRECT_URI = "spotify-sdk://auth"
    const val API_BASE_URL = "https://api.spotify.com/"
    const val ACCOUNTS_BASE_URL = "https://accounts.spotify.com/"

    /** Same scopes as the original login request. */
    val SCOPES = arrayOf(
        "user-read-private", "streaming", "user-read-email", "user-follow-read",
        "playlist-read-private", "playlist-read-collaborative", "user-library-read", "user-library-modify",
        "playlist-modify-public", "playlist-modify-private", "user-follow-modify",
    )

    /**
     * Injected at build time from local.properties (`spotify.clientSecret`) or the
     * SPOTIFY_CLIENT_SECRET environment variable. Never commit it.
     */
    val clientSecret: String get() = BuildConfig.SPOTIFY_CLIENT_SECRET

    /**
     * Search page size. Spotify reduced the maximum `limit` of GET /search from 50 to 10 for
     * Development-Mode apps (Feb 2026); 10 works for every app mode.
     */
    const val SEARCH_PAGE_SIZE = 10

    /** Results examined per query (original: up to 200 results in pages of 50 = 4 requests). */
    const val SEARCH_MAX_RESULTS = 50

    const val PLAYLIST_ITEMS_PAGE_SIZE = 50
}

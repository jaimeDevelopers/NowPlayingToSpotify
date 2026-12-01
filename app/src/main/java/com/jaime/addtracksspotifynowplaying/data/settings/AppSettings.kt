package com.jaime.addtracksspotifynowplaying.data.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.SharedPreferencesMigration
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Name of the legacy SharedPreferences file (MyValues.PREFERENCES). */
const val LEGACY_PREFS_NAME = "accounts"

/**
 * Single DataStore for every setting. On first access the legacy `accounts` SharedPreferences are
 * migrated with the SAME key names, so the playlist name, tokens, "Spotify enabled" flag and the
 * last processed song survive the update.
 */
val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "settings",
    produceMigrations = { context -> listOf(SharedPreferencesMigration(context, LEGACY_PREFS_NAME)) },
)

data class PlaylistInfo(val id: String, val name: String, val ownerId: String, val trackTotal: Int)

data class Settings(
    val spotifyEnabled: Boolean,
    val playlistName: String,
    val accessToken: String?,
    val refreshToken: String?,
    val playlist: PlaylistInfo?,
    val lastSong: String?,
    /** Epoch millis of the last Now Playing music notification seen by the listener; null = never. */
    val nowPlayingSeenAt: Long?,
    val batteryHintDismissed: Boolean,
)

/** Access/refresh token storage used by the HTTP layer. */
interface TokenStore {
    suspend fun accessToken(): String?
    suspend fun refreshToken(): String?
    suspend fun saveTokens(accessToken: String, refreshToken: String?)
}

class AppSettings(private val store: DataStore<Preferences>) : TokenStore {

    val settings: Flow<Settings> = store.data.map { p ->
        Settings(
            spotifyEnabled = p[Keys.SPOTIFY_ENABLED] ?: false,
            playlistName = p[Keys.PLAYLIST_NAME] ?: defaultPlaylistName(),
            accessToken = p[Keys.ACCESS_TOKEN],
            refreshToken = p[Keys.REFRESH_TOKEN],
            playlist = p[Keys.PLAYLIST_ID]?.let { id ->
                PlaylistInfo(
                    id = id,
                    name = p[Keys.PLAYLIST_NAME_REMOTE].orEmpty(),
                    ownerId = p[Keys.PLAYLIST_OWNER].orEmpty(),
                    trackTotal = p[Keys.PLAYLIST_TRACK_TOTAL] ?: 0,
                )
            },
            lastSong = p[Keys.LAST_SONG],
            nowPlayingSeenAt = p[Keys.NOW_PLAYING_SEEN_AT],
            batteryHintDismissed = p[Keys.BATTERY_HINT_DISMISSED] ?: false,
        )
    }

    suspend fun current(): Settings = settings.first()

    override suspend fun accessToken(): String? = current().accessToken
    override suspend fun refreshToken(): String? = current().refreshToken

    override suspend fun saveTokens(accessToken: String, refreshToken: String?) {
        store.edit {
            it[Keys.ACCESS_TOKEN] = accessToken
            // Spotify may or may not rotate the refresh token; keep the old one when absent.
            if (refreshToken != null) it[Keys.REFRESH_TOKEN] = refreshToken
        }
    }

    suspend fun setSpotifyEnabled(enabled: Boolean) {
        store.edit { it[Keys.SPOTIFY_ENABLED] = enabled }
    }

    suspend fun setPlaylistName(name: String) {
        store.edit { it[Keys.PLAYLIST_NAME] = name }
    }

    suspend fun savePlaylist(info: PlaylistInfo) {
        store.edit {
            it[Keys.PLAYLIST_ID] = info.id
            it[Keys.PLAYLIST_NAME_REMOTE] = info.name
            it[Keys.PLAYLIST_OWNER] = info.ownerId
            it[Keys.PLAYLIST_TRACK_TOTAL] = info.trackTotal
        }
    }

    suspend fun markNowPlayingSeen(atMillis: Long) {
        store.edit { it[Keys.NOW_PLAYING_SEEN_AT] = atMillis }
    }

    suspend fun dismissBatteryHint() {
        store.edit { it[Keys.BATTERY_HINT_DISMISSED] = true }
    }

    /**
     * Atomically checks the debounce and records [title] as the last song.
     * @return true when [title] is new and must be processed.
     */
    suspend fun markIfNewSong(title: String, isNew: (title: String, last: String?) -> Boolean): Boolean {
        var accepted = false
        store.edit {
            if (isNew(title, it[Keys.LAST_SONG])) {
                it[Keys.LAST_SONG] = title
                accepted = true
            }
        }
        return accepted
    }

    /** Legacy key names, unchanged so SharedPreferencesMigration maps them 1:1. */
    internal object Keys {
        val ACCESS_TOKEN = stringPreferencesKey("spotify_token")
        val REFRESH_TOKEN = stringPreferencesKey("spotify_refresh_token")
        val SPOTIFY_ENABLED = booleanPreferencesKey("SPOTIFY_ENABLED")
        val PLAYLIST_NAME = stringPreferencesKey("playlistName")
        val PLAYLIST_ID = stringPreferencesKey("userPlaylistId")
        val PLAYLIST_NAME_REMOTE = stringPreferencesKey("userPlaylistName")
        val PLAYLIST_OWNER = stringPreferencesKey("userPlaylistOwner")
        val PLAYLIST_TRACK_TOTAL = intPreferencesKey("userPlaylistTrackTotal")
        val LAST_SONG = stringPreferencesKey("last_song")

        // New in 5.1 (not present in the legacy prefs).
        val NOW_PLAYING_SEEN_AT = longPreferencesKey("now_playing_seen_at")
        val BATTERY_HINT_DISMISSED = booleanPreferencesKey("battery_hint_dismissed")
    }

    companion object {
        /** Original default: "<current year> Now Playing" (year formatted with the device locale). */
        fun defaultPlaylistName(now: Date = Date()): String =
            SimpleDateFormat("yyyy", Locale.getDefault()).format(now) + " Now Playing"
    }
}

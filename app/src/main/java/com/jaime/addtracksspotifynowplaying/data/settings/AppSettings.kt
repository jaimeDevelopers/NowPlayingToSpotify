package com.jaime.addtracksspotifynowplaying.data.settings

import com.jaime.addtracksspotifynowplaying.core.ReviewCandidate
import kotlinx.serialization.json.Json
import com.jaime.addtracksspotifynowplaying.core.NotificationFilter
import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.SharedPreferencesMigration
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import com.jaime.addtracksspotifynowplaying.core.DetectionConfig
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
    /** Which notifications count as songs (user-editable; defaults when never edited). */
    val detection: DetectionConfig,
    /** Channel ids from an accepted package that did not match, since [unmatchedSince]. Ids only, no text. */
    val unmatchedChannels: Set<String>,
    val unmatchedSince: Long?,
    val unmatchedDismissed: Set<String>,
    /** Epoch millis of the last successful playlist sync; null = never (or before 5.1). */
    val lastSyncAt: Long?,
    /** New notification types from an accepted package waiting for the user's review (masked). */
    val reviewCandidates: List<ReviewCandidate> = emptyList(),
    /** "package / channel (format)" of the last accepted Now Playing notification (ids only). */
    val lastMatch: String? = null,
    /** "package / channel (reason)" of the last rejected notification of an accepted package. */
    val lastRejected: String? = null,
    /** [AUTH_PKCE], or null for a session from the old flow (or none). */
    val authMethod: String? = null,
) {
    /**
     * Spotify was connected but the session cannot be used: it comes from the old flow (needs the
     * client secret to refresh, which the app no longer has) or it was signed out (expired/revoked).
     */
    val needsReconnect: Boolean get() = spotifyEnabled && (authMethod != AUTH_PKCE || accessToken == null)
}

/** 2 = the standalone Now Playing app package was added (2026). */
const val DETECTION_DEFAULTS_VERSION = 2

const val MAX_REVIEW_CANDIDATES = 5

private val ReviewJson = Json { ignoreUnknownKeys = true }

/** Access/refresh token storage used by the HTTP layer. */
interface TokenStore {
    suspend fun accessToken(): String?
    suspend fun refreshToken(): String?

    /** Saves tokens obtained with Authorization Code + PKCE (the only flow since 5.1) and marks the session. */
    suspend fun saveTokens(accessToken: String, refreshToken: String?)

    /** [AUTH_PKCE] for sessions from the PKCE flow; null for sessions from the old flow (client secret). */
    suspend fun authMethod(): String?

    /** The session cannot be refreshed any more: drop the tokens, keep everything else (reconnect). */
    suspend fun signOutSession()
}

/** Marker stored with PKCE sessions (additive key `spotify_auth_method`). */
const val AUTH_PKCE = "pkce"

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
            detection = DetectionConfig(
                packages = p[Keys.NP_PACKAGES] ?: DetectionConfig.DEFAULT.packages,
                channels = p[Keys.NP_CHANNELS] ?: DetectionConfig.DEFAULT.channels,
            ),
            unmatchedChannels = p[Keys.NP_UNMATCHED] ?: emptySet(),
            unmatchedSince = p[Keys.NP_UNMATCHED_SINCE],
            unmatchedDismissed = p[Keys.NP_UNMATCHED_DISMISSED] ?: emptySet(),
            lastSyncAt = p[Keys.LAST_SYNC_AT],
            reviewCandidates = p[Keys.NP_REVIEW]?.let { runCatching { ReviewJson.decodeFromString<List<ReviewCandidate>>(it) }.getOrNull() }.orEmpty(),
            lastMatch = p[Keys.NP_LAST_MATCH],
            lastRejected = p[Keys.NP_LAST_REJECTED],
            authMethod = p[Keys.AUTH_METHOD],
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
            it[Keys.AUTH_METHOD] = AUTH_PKCE
        }
    }

    override suspend fun authMethod(): String? = current().authMethod

    override suspend fun signOutSession() {
        store.edit {
            it.remove(Keys.ACCESS_TOKEN)
            it.remove(Keys.REFRESH_TOKEN)
            it.remove(Keys.AUTH_METHOD)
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

    suspend fun setDetectionPackages(packages: Set<String>) {
        store.edit { it[Keys.NP_PACKAGES] = packages }
    }

    /** An empty set is stored as-is and means "any channel of an accepted package". */
    suspend fun setDetectionChannels(channels: Set<String>) {
        store.edit { it[Keys.NP_CHANNELS] = channels }
    }

    /** Adds a package and channel picked in "Detect Now Playing" (one tap). */
    suspend fun acceptDetected(packageName: String, channelId: String?) {
        store.edit {
            it[Keys.NP_PACKAGES] = (it[Keys.NP_PACKAGES] ?: DetectionConfig.DEFAULT.packages) + packageName
            val channels = it[Keys.NP_CHANNELS] ?: DetectionConfig.DEFAULT.channels
            // Keep "any channel" (empty) as is; otherwise add the picked channel.
            if (channelId != null && channels.isNotEmpty()) it[Keys.NP_CHANNELS] = channels + channelId
            it.remove(Keys.NP_UNMATCHED)
            it.remove(Keys.NP_UNMATCHED_SINCE)
        }
    }

    /**
     * One-time: a package list stored before the standalone Now Playing app existed (edited, or saved
     * by "Use this" in Detect) gets that package added once. Lists never stored follow the defaults
     * anyway. Runs once, so a user who removes the package later keeps it removed.
     */
    suspend fun upgradeDetectionDefaults() {
        store.edit {
            if ((it[Keys.NP_DEFAULTS_VERSION] ?: 1) >= DETECTION_DEFAULTS_VERSION) return@edit
            it[Keys.NP_PACKAGES]?.let { stored ->
                if (stored.none { p -> p.equals(NotificationFilter.NOW_PLAYING_APP_PACKAGE, ignoreCase = true) }) {
                    it[Keys.NP_PACKAGES] = stored + NotificationFilter.NOW_PLAYING_APP_PACKAGE
                }
            }
            it[Keys.NP_DEFAULTS_VERSION] = DETECTION_DEFAULTS_VERSION
        }
    }

    suspend fun resetDetection() {
        store.edit {
            it.remove(Keys.NP_PACKAGES)
            it.remove(Keys.NP_CHANNELS)
            it.remove(Keys.NP_UNMATCHED)
            it.remove(Keys.NP_UNMATCHED_SINCE)
            it.remove(Keys.NP_UNMATCHED_DISMISSED)
        }
    }

    /** Remembers a non-matching channel id from an accepted package (once per id). */
    suspend fun recordUnmatchedChannel(channelId: String, atMillis: Long) {
        store.edit {
            val current = it[Keys.NP_UNMATCHED] ?: emptySet()
            if (channelId !in current) {
                it[Keys.NP_UNMATCHED] = current + channelId
                if (it[Keys.NP_UNMATCHED_SINCE] == null) it[Keys.NP_UNMATCHED_SINCE] = atMillis
            }
        }
    }

    suspend fun clearUnmatched() {
        store.edit {
            it.remove(Keys.NP_UNMATCHED)
            it.remove(Keys.NP_UNMATCHED_SINCE)
        }
    }

    /** Adds a type to review unless its channel was dismissed, is already accepted or already listed. */
    suspend fun addReviewCandidate(candidate: ReviewCandidate) {
        store.edit { p ->
            val dismissed = p[Keys.NP_UNMATCHED_DISMISSED] ?: emptySet()
            val channels = p[Keys.NP_CHANNELS] ?: DetectionConfig.DEFAULT.channels
            if (dismissed.any { it.equals(candidate.channelId, ignoreCase = true) }) return@edit
            if (channels.any { it.equals(candidate.channelId, ignoreCase = true) }) return@edit
            val current = p[Keys.NP_REVIEW]?.let { runCatching { ReviewJson.decodeFromString<List<ReviewCandidate>>(it) }.getOrNull() }.orEmpty()
            if (current.any { it.packageName == candidate.packageName && it.channelId == candidate.channelId }) return@edit
            p[Keys.NP_REVIEW] = ReviewJson.encodeToString((current + candidate).takeLast(MAX_REVIEW_CANDIDATES))
        }
    }

    /** One tap: accept this package + channel as Now Playing songs. */
    suspend fun acceptReviewCandidate(candidate: ReviewCandidate) {
        acceptDetected(candidate.packageName, candidate.channelId)
        removeReviewCandidate(candidate)
    }

    /** "Not a song": never ask again for this channel. */
    suspend fun dismissReviewCandidate(candidate: ReviewCandidate) {
        dismissUnmatched(setOf(candidate.channelId))
        removeReviewCandidate(candidate)
    }

    private suspend fun removeReviewCandidate(candidate: ReviewCandidate) {
        store.edit { p ->
            val current = p[Keys.NP_REVIEW]?.let { runCatching { ReviewJson.decodeFromString<List<ReviewCandidate>>(it) }.getOrNull() }.orEmpty()
            val rest = current.filterNot { it.packageName == candidate.packageName && it.channelId == candidate.channelId }
            if (rest.isEmpty()) p.remove(Keys.NP_REVIEW) else p[Keys.NP_REVIEW] = ReviewJson.encodeToString(rest)
        }
    }

    suspend fun setLastMatch(value: String) = store.edit { it[Keys.NP_LAST_MATCH] = value }

    suspend fun setLastRejected(value: String) = store.edit { it[Keys.NP_LAST_REJECTED] = value }

    suspend fun dismissUnmatched(channels: Set<String>) {
        store.edit { it[Keys.NP_UNMATCHED_DISMISSED] = (it[Keys.NP_UNMATCHED_DISMISSED] ?: emptySet()) + channels }
    }

    suspend fun setLastSync(atMillis: Long) {
        store.edit { it[Keys.LAST_SYNC_AT] = atMillis }
    }

    /** Disconnect: tokens and playlist link are removed; the chosen playlist name is kept. */
    suspend fun disconnectSpotify() {
        store.edit {
            it.remove(Keys.ACCESS_TOKEN)
            it.remove(Keys.REFRESH_TOKEN)
            it.remove(Keys.AUTH_METHOD)
            it[Keys.SPOTIFY_ENABLED] = false
            it.remove(Keys.PLAYLIST_ID)
            it.remove(Keys.PLAYLIST_NAME_REMOTE)
            it.remove(Keys.PLAYLIST_OWNER)
            it.remove(Keys.PLAYLIST_TRACK_TOTAL)
            it.remove(Keys.LAST_SYNC_AT)
        }
    }

    suspend fun clearLastSong() {
        store.edit { it.remove(Keys.LAST_SONG) }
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

        /** Additive (PKCE migration): "pkce" for sessions that can be refreshed without a secret. */
        val AUTH_METHOD = stringPreferencesKey("spotify_auth_method")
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
        val LAST_SYNC_AT = longPreferencesKey("last_sync_at")
        val NP_PACKAGES = stringSetPreferencesKey("np_packages")
        val NP_CHANNELS = stringSetPreferencesKey("np_channels")
        val NP_UNMATCHED = stringSetPreferencesKey("np_unmatched_channels")
        val NP_UNMATCHED_SINCE = longPreferencesKey("np_unmatched_since")
        val NP_UNMATCHED_DISMISSED = stringSetPreferencesKey("np_unmatched_dismissed")

        /** Additive (2026): JSON list of [ReviewCandidate] (masked), and ids of the last match/rejection. */
        val NP_REVIEW = stringPreferencesKey("np_review_candidates")
        val NP_LAST_MATCH = stringPreferencesKey("np_last_match")
        val NP_LAST_REJECTED = stringPreferencesKey("np_last_rejected")

        /** Additive: which default-package upgrades were applied to a stored package list. */
        val NP_DEFAULTS_VERSION = intPreferencesKey("np_defaults_version")
    }

    companion object {
        /** Original default: "<current year> Now Playing" (year formatted with the device locale). */
        fun defaultPlaylistName(now: Date = Date()): String =
            SimpleDateFormat("yyyy", Locale.getDefault()).format(now) + " Now Playing"
    }
}

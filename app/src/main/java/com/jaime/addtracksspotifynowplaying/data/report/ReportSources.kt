package com.jaime.addtracksspotifynowplaying.data.report

import android.content.Context
import com.jaime.addtracksspotifynowplaying.core.NotificationFilter
import com.jaime.addtracksspotifynowplaying.ui.packageVersion
import android.os.Build
import com.jaime.addtracksspotifynowplaying.BuildConfig
import com.jaime.addtracksspotifynowplaying.core.RecognitionFlow
import com.jaime.addtracksspotifynowplaying.core.Redactor
import com.jaime.addtracksspotifynowplaying.core.WrongSongReport
import com.jaime.addtracksspotifynowplaying.data.db.Song
import com.jaime.addtracksspotifynowplaying.data.settings.Settings
import com.jaime.addtracksspotifynowplaying.data.spotify.SpotifyConfig
import java.util.Locale

/** Public facts about the app and device (no identifiers: no serial, Android ID, account...). */
data class DeviceFacts(
    val appVersionName: String,
    val appVersionCode: Long,
    val androidRelease: String,
    val sdkInt: Int,
    val deviceModel: String,
    val locale: Locale,
    /** "versionName (versionCode)" of the standalone Now Playing app, null = not installed. */
    val nowPlayingAppVersion: String? = null,
    /** Same for Android System Intelligence. */
    val asiVersion: String? = null,
) {
    companion object {
        fun current(context: Context? = null) = DeviceFacts(
            appVersionName = BuildConfig.VERSION_NAME,
            appVersionCode = BuildConfig.VERSION_CODE.toLong(),
            androidRelease = Build.VERSION.RELEASE.orEmpty(),
            sdkInt = Build.VERSION.SDK_INT,
            deviceModel = listOf(Build.MANUFACTURER, Build.MODEL).filter { !it.isNullOrBlank() }.joinToString(" "),
            locale = Locale.getDefault(),
            nowPlayingAppVersion = context?.packageVersion(NotificationFilter.NOW_PLAYING_APP_PACKAGE),
            asiVersion = context?.packageVersion(NotificationFilter.NOW_PLAYING_PACKAGE_30),
        )
    }
}

/**
 * THE allowlist: maps one history row, the detection rules and [DeviceFacts] to
 * [WrongSongReport.Input], field by field. [settings] is only read for the detection rules and,
 * for redacting the comment, the secret values themselves.
 */
object ReportSources {

    fun input(
        song: Song?,
        settings: Settings,
        device: DeviceFacts,
        reason: WrongSongReport.Reason,
        comment: String?,
        accountName: String?,
    ): WrongSongReport.Input {
        val display = song?.streamingName
        val found = display != null && display != RecognitionFlow.SEARCH_FAILED
        val split = display?.lastIndexOf(" by:") ?: -1
        val info = song?.infoSearch?.takeUnless { it == RecognitionFlow.SYNCED_INFO }
        return WrongSongReport.Input(
            reason = reason,
            comment = comment?.let { cleanComment(it, secrets(settings, accountName)) },
            nowPlayingTitle = song?.nowPlayingSong?.takeUnless { it == RecognitionFlow.NOT_DETECTED },
            trackName = if (found) (if (split >= 0) display.substring(0, split) else display) else null,
            trackArtists = if (found && split >= 0) display.substring(split + " by:".length).trim() else null,
            trackId = if (found) song.spotifyTrackId else null,
            status = status(song),
            matcher = WrongSongReport.matcher(info),
            scoreLines = WrongSongReport.scoreLines(info),
            searches = WrongSongReport.searches(info),
            appVersionName = device.appVersionName,
            appVersionCode = device.appVersionCode,
            androidRelease = device.androidRelease,
            sdkInt = device.sdkInt,
            deviceModel = device.deviceModel,
            locale = device.locale.toLanguageTag(),
            language = device.locale.language,
            packages = settings.detection.packages.sorted(),
            channels = settings.detection.channels.sorted(),
            nowPlayingAppVersion = device.nowPlayingAppVersion,
            asiVersion = device.asiVersion,
            lastMatch = settings.lastMatch,
            lastRejected = settings.lastRejected,
        )
    }

    fun status(song: Song?): WrongSongReport.Status = when {
        song == null -> WrongSongReport.Status.NO_SONG
        song.streamingName == RecognitionFlow.SEARCH_FAILED -> WrongSongReport.Status.NOT_FOUND
        song.nowPlayingSong == RecognitionFlow.NOT_DETECTED -> WrongSongReport.Status.ALREADY_IN_PLAYLIST
        song.addedByApp == true -> WrongSongReport.Status.ADDED
        song.addedByApp == false -> WrongSongReport.Status.ALREADY_IN_PLAYLIST
        else -> WrongSongReport.Status.UNKNOWN
    }

    /** Every value that must never leave the device, for redacting user-typed text. */
    fun secrets(settings: Settings, accountName: String?): List<String?> = listOf(
        settings.accessToken,
        settings.refreshToken,
        settings.playlist?.id,
        settings.playlist?.name,
        settings.playlist?.ownerId,
        settings.playlistName,
        accountName,
        SpotifyConfig.CLIENT_ID,
        SpotifyConfig.clientSecret,
    )

    fun cleanComment(text: String, secrets: List<String?>): String? =
        Redactor(secrets).redact(text.trim().take(WrongSongReport.MAX_COMMENT)).takeIf { it.isNotBlank() }
}

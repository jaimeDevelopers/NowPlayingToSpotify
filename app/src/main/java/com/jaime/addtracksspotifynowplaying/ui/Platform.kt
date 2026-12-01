package com.jaime.addtracksspotifynowplaying.ui

import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.util.Log
import android.widget.Toast
import androidx.core.net.toUri
import com.jaime.addtracksspotifynowplaying.GetNowPlayingNotifications
import com.jaime.addtracksspotifynowplaying.R
import com.jaime.addtracksspotifynowplaying.core.NotificationFilter

private const val TAG = "Platform"

/** Original NotificationPermission.isNotificationServiceEnabled. */
fun Context.isNotificationListenerEnabled(): Boolean {
    val flat = Settings.Secure.getString(contentResolver, "enabled_notification_listeners").orEmpty()
    return flat.split(':').any { ComponentName.unflattenFromString(it)?.packageName == packageName }
}

/** Component of the listener, used to request a rebind and to deep-link its settings toggle. */
fun Context.listenerComponent() = ComponentName(this, GetNowPlayingNotifications::class.java)

/**
 * Starts [intent] and reports whether an activity handled it. OEM settings apps sometimes lack an
 * action or protect it, so every failure is caught.
 */
fun Context.startActivitySafely(intent: Intent): Boolean = try {
    // NEW_TASK: callers may hold the application context (not an Activity).
    startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    Log.i(TAG, "Opened ${intent.action ?: intent.component}")
    true
} catch (e: ActivityNotFoundException) {
    Log.w(TAG, "No activity for ${intent.action}", e)
    false
} catch (e: SecurityException) {
    Log.w(TAG, "Not allowed to open ${intent.action}", e)
    false
}

/** Tries each intent in order. @return false when none worked (show manual instructions). */
fun Context.startFirstAvailable(vararg intents: Intent): Boolean = intents.any { startActivitySafely(it) }

fun Context.appDetailsIntent() =
    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:$packageName".toUri())

/**
 * THE way to open notification access, used by every entry point (onboarding, Home notice,
 * Settings, Detect). The app's own toggle on API 30+, the list below, then App info.
 *
 * AOSP's NotificationAccessDetails reads EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME with
 * getStringExtra + ComponentName.unflattenFromString, so it must be the flattened string.
 * @return false when nothing could be opened (show [R.string.manual_listener]).
 */
fun Context.openNotificationAccess(): Boolean {
    val intents = buildList {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            add(
                Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                    .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, listenerComponent().flattenToString()),
            )
        }
        add(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        add(appDetailsIntent())
    }
    return startFirstAvailable(*intents.toTypedArray())
}

/**
 * Battery optimization list (no special permission; the "request ignore" dialog intent is avoided
 * because it needs a restricted permission), then App info.
 */
fun Context.openBatterySettings(): Boolean =
    startFirstAvailable(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS), appDetailsIntent())

fun Context.isIgnoringBatteryOptimizations(): Boolean =
    getSystemService(PowerManager::class.java)?.isIgnoringBatteryOptimizations(packageName) ?: true

/**
 * Whether a package that provides Pixel "Now Playing" is installed (declared in <queries>).
 * Installed does not mean enabled; [com.jaime.addtracksspotifynowplaying.data.settings.Settings.nowPlayingSeenAt]
 * tells whether notifications actually arrive.
 */
fun Context.isNowPlayingProviderInstalled(): Boolean =
    NotificationFilter.NOW_PLAYING_PACKAGES.any { pkg ->
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                packageManager.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                packageManager.getPackageInfo(pkg, 0)
            }
            true
        } catch (_: PackageManager.NameNotFoundException) {
            false
        }
    }

/**
 * System feature declared by Pixel phones (seen on a Pixel 3; absent on emulator images that ship
 * Android System Intelligence without Now Playing). Undocumented, so only used as a hint.
 */
private const val PIXEL_EXPERIENCE_FEATURE = "com.google.android.feature.PIXEL_EXPERIENCE"

/** Heuristic: a Now Playing provider is installed and the phone is a Pixel. Never used to block. */
fun Context.isNowPlayingLikelyAvailable(): Boolean =
    isNowPlayingProviderInstalled() && packageManager.hasSystemFeature(PIXEL_EXPERIENCE_FEATURE)

/** "versionName (versionCode)" of an installed package (declared in <queries>), or null. */
fun Context.packageVersion(pkg: String): String? = try {
    val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        packageManager.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(0))
    } else {
        @Suppress("DEPRECATION")
        packageManager.getPackageInfo(pkg, 0)
    }
    val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) info.longVersionCode else @Suppress("DEPRECATION") info.versionCode.toLong()
    "${info.versionName} ($code)"
} catch (_: PackageManager.NameNotFoundException) {
    null
}

/** Original behavior: prefer Chrome, fall back to any browser. */
fun Context.openUrl(url: String) {
    val intent = Intent(Intent.ACTION_VIEW, url.toUri())
    if (!startActivitySafely(Intent(intent).setPackage("com.android.chrome")) && !startActivitySafely(intent)) {
        toast(getString(R.string.toast_no_browser))
    }
}

fun Context.sendEmail(address: String) {
    val intent = Intent.createChooser(Intent(Intent.ACTION_SENDTO, "mailto:$address".toUri()), getString(R.string.send_email_chooser))
    if (!startActivitySafely(intent)) toast(getString(R.string.toast_no_email))
}

fun Context.openStoreListing() {
    if (!startActivitySafely(Intent(Intent.ACTION_VIEW, "market://details?id=$packageName".toUri()))) {
        openUrl("https://play.google.com/store/apps/details?id=$packageName")
    }
}

fun Context.toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_SHORT).show()

object Links {
    const val REPORT_SONGS = "https://docs.google.com/spreadsheets/d/1Xy89xNbtkOzrlh80kp72ZpUgAOQhqpc5c2sQ-iavAkg/edit?usp=sharing"
    const val PAYPAL = "https://www.paypal.com/paypalme/jaimedevelopers"
    const val GITHUB = "https://github.com/jaimeDevelopers/NowPlayingToSpotify"
    const val EMAIL = "jaimedevelopers@gmail.com"
}

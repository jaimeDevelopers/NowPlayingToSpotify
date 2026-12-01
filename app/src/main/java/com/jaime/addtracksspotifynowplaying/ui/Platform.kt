package com.jaime.addtracksspotifynowplaying.ui

import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.widget.Toast
import androidx.core.net.toUri
import com.jaime.addtracksspotifynowplaying.GetNowPlayingNotifications

/** Original NotificationPermission.isNotificationServiceEnabled. */
fun Context.isNotificationListenerEnabled(): Boolean {
    val flat = Settings.Secure.getString(contentResolver, "enabled_notification_listeners").orEmpty()
    return flat.split(':').any { ComponentName.unflattenFromString(it)?.packageName == packageName }
}

fun Context.openNotificationListenerSettings() {
    startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

/** Component of the listener, used to request a rebind. */
fun Context.listenerComponent() = ComponentName(this, GetNowPlayingNotifications::class.java)

/** Original behavior: prefer Chrome, fall back to any browser. */
fun Context.openUrl(url: String) {
    val intent = Intent(Intent.ACTION_VIEW, url.toUri())
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        .setPackage("com.android.chrome")
    try {
        startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        try {
            startActivity(intent.setPackage(null))
        } catch (_: ActivityNotFoundException) {
            toast("No browser found")
        }
    }
}

fun Context.sendEmail(address: String) {
    val intent = Intent(Intent.ACTION_SENDTO, "mailto:$address".toUri())
    try {
        startActivity(Intent.createChooser(intent, "Send email...").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: ActivityNotFoundException) {
        toast("No email app found")
    }
}

fun Context.openStoreListing() {
    try {
        startActivity(Intent(Intent.ACTION_VIEW, "market://details?id=$packageName".toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: ActivityNotFoundException) {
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

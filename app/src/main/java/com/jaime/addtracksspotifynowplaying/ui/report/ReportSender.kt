package com.jaime.addtracksspotifynowplaying.ui.report

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.core.net.toUri
import com.jaime.addtracksspotifynowplaying.R
import com.jaime.addtracksspotifynowplaying.ui.startActivitySafely
import com.jaime.addtracksspotifynowplaying.ui.toast

/**
 * Hands a report to an app the USER chooses. The app itself never sends anything: every path
 * starts another app (with the report visible and editable there) or copies to the clipboard.
 */
object ReportSender {

    enum class Result { EMAIL, SHARE, COPIED }

    /**
     * An email app, addressed to the developer. Subject and body go IN the mailto: URI (RFC 6068):
     * Gmail ignores EXTRA_SUBJECT/EXTRA_TEXT on ACTION_SENDTO (verified on a Pixel 3, Gmail filled
     * only the address), and extras as well could make other clients show the body twice.
     */
    fun emailIntent(address: String, subject: String, body: String): Intent =
        Intent(Intent.ACTION_SENDTO, mailto(address, subject, body).toUri())

    fun mailto(address: String, subject: String, body: String): String =
        "mailto:" + Uri.encode(address, "@") + "?subject=" + Uri.encode(subject) + "&body=" + Uri.encode(body)

    /** Any app that accepts text (some email apps only register for ACTION_SEND). */
    fun shareIntent(address: String, subject: String, body: String): Intent =
        Intent(Intent.ACTION_SEND)
            .setType("text/plain")
            .putExtra(Intent.EXTRA_EMAIL, arrayOf(address))
            .putExtra(Intent.EXTRA_SUBJECT, subject)
            .putExtra(Intent.EXTRA_TEXT, body)

    /** Email app → share → clipboard + toast. Never throws when nothing can handle the intents. */
    fun send(context: Context, address: String, subject: String, body: String): Result = when {
        context.startActivitySafely(emailIntent(address, subject, body)) -> Result.EMAIL
        context.startActivitySafely(shareIntent(address, subject, body)) -> Result.SHARE
        else -> {
            copy(context, body, toastText = context.getString(R.string.report_no_email_copied, address), alwaysToast = true)
            Result.COPIED
        }
    }

    /** Android 13+ shows its own "copied" confirmation; earlier versions get a toast. */
    fun copy(context: Context, body: String, toastText: String = context.getString(R.string.report_copied), alwaysToast: Boolean = false) {
        context.getSystemService(ClipboardManager::class.java)
            ?.setPrimaryClip(ClipData.newPlainText(context.getString(R.string.report_title), body))
        if (alwaysToast || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) context.toast(toastText)
    }
}

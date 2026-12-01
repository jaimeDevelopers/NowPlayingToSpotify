package com.jaime.addtracksspotifynowplaying.ui.report

import android.app.Application
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ResolveInfo
import androidx.test.core.app.ApplicationProvider
import com.jaime.addtracksspotifynowplaying.ui.Links
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowToast

/** "Send by email" with and without an email app; never crashes, always leaves the user a way out. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [31])
class ReportSenderTest {

    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val subject = "Wrong song report - v5.1.0"
    private val body = "Wrong song report (format 1)\nReason: different_song"

    @Before
    fun strictResolution() {
        // Like a real phone: starting an intent nobody handles throws ActivityNotFoundException.
        shadowOf(app).checkActivities(true)
    }

    private fun install(intent: Intent, pkg: String) {
        shadowOf(app.packageManager).addResolveInfoForIntent(
            intent,
            ResolveInfo().apply { activityInfo = ActivityInfo().apply { packageName = pkg; name = "$pkg.Compose" } },
        )
    }

    @Test
    fun emailAppGetsAnAddressedMessageWithSubjectAndBody() {
        install(ReportSender.emailIntent(Links.EMAIL, subject, body), "com.example.mail")

        assertEquals(ReportSender.Result.EMAIL, ReportSender.send(app, Links.EMAIL, subject, body))

        val sent = shadowOf(app).nextStartedActivity
        assertEquals(Intent.ACTION_SENDTO, sent.action)
        // Address, subject and body travel in the mailto: URI (Gmail ignores the extras on SENDTO).
        val uri = sent.data!!
        assertEquals("mailto", uri.scheme)
        assertTrue(sent.dataString!!.startsWith("mailto:${Links.EMAIL}?subject="))
        assertEquals(subject, uri.getQueryParameterOrNullForOpaque("subject"))
        assertEquals(body, uri.getQueryParameterOrNullForOpaque("body"))
    }

    @Test
    fun mailtoEncodesSpecialCharacters() {
        val tricky = "a&b=c?d #e\nñ — 100% +"
        val uri = android.net.Uri.parse(ReportSender.mailto(Links.EMAIL, "s&t", tricky))
        assertEquals("s&t", uri.getQueryParameterOrNullForOpaque("subject"))
        assertEquals(tricky, uri.getQueryParameterOrNullForOpaque("body"))
    }

    /** mailto: URIs are opaque, so Uri.getQueryParameter does not work on them. */
    private fun android.net.Uri.getQueryParameterOrNullForOpaque(name: String): String? =
        android.net.Uri.parse("x://h/?" + encodedSchemeSpecificPart.substringAfter('?', "")).getQueryParameter(name)

    @Test
    fun withoutAnEmailAppTheShareSheetIsUsed() {
        install(ReportSender.shareIntent(Links.EMAIL, subject, body), "com.example.notes")

        assertEquals(ReportSender.Result.SHARE, ReportSender.send(app, Links.EMAIL, subject, body))

        val sent = shadowOf(app).nextStartedActivity
        assertEquals(Intent.ACTION_SEND, sent.action)
        assertEquals("text/plain", sent.type)
        assertEquals(body, sent.getStringExtra(Intent.EXTRA_TEXT))
    }

    @Test
    fun withNoHandlerAtAllTheReportIsCopiedAndTheUserIsTold() {
        assertEquals(ReportSender.Result.COPIED, ReportSender.send(app, Links.EMAIL, subject, body))

        assertNull(shadowOf(app).nextStartedActivity)
        val clip = app.getSystemService(ClipboardManager::class.java).primaryClip
        assertEquals(body, clip?.getItemAt(0)?.text.toString())
        assertTrue(ShadowToast.getTextOfLatestToast().contains(Links.EMAIL))
    }

    @Test
    fun copyPutsTheExactReportOnTheClipboard() {
        ReportSender.copy(app, body)
        assertEquals(body, app.getSystemService(ClipboardManager::class.java).primaryClip?.getItemAt(0)?.text.toString())
    }
}

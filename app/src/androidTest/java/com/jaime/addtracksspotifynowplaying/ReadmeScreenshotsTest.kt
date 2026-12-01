package com.jaime.addtracksspotifynowplaying

import android.graphics.Bitmap
import androidx.annotation.StringRes
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.jaime.addtracksspotifynowplaying.core.RecognitionFlow
import com.jaime.addtracksspotifynowplaying.data.settings.PlaylistInfo
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * README screenshots with FAKE data only (famous songs, a made-up playlist, fake tokens).
 * Run on an EMULATOR with networking off, never on a personal phone: it wipes the app's history and
 * replaces the settings. Args: `-e scene onboarding|main|reconnect`, `-e label <name>`.
 * Output: files/readme/<label>_<screen>.png
 */
@RunWith(AndroidJUnit4::class)
class ReadmeScreenshotsTest {

    @get:Rule
    val rule = createEmptyComposeRule()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext
    private val container get() = context.appContainer
    private val args = InstrumentationRegistry.getArguments()
    private val label = args.getString("label") ?: "phone"

    private fun s(@StringRes id: Int) = context.getString(id)
    private fun exists(text: String) = rule.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun capture() {
        when (args.getString("scene") ?: "main") {
            "onboarding" -> onboarding()
            "reconnect" -> reconnect()
            else -> main()
        }
    }

    private fun onboarding() {
        runBlocking {
            container.songs.deleteAll()
            container.settings.disconnectSpotify()
            container.settings.dismissBatteryHint()
        }
        ActivityScenario.launch(MainActivity::class.java).use {
            rule.waitUntil(10_000) { exists(s(R.string.onboarding_intro)) }
            shot("onboarding")
        }
    }

    private fun reconnect() {
        runBlocking {
            seedHistory()
            container.settings.signOutSession()
            container.settings.setSpotifyEnabled(true)
        }
        ActivityScenario.launch(MainActivity::class.java).use {
            rule.waitUntil(10_000) { exists(s(R.string.reconnect_title)) }
            shot("reconnect")
        }
    }

    private fun main() {
        runBlocking {
            seedHistory()
            container.settings.saveTokens("fake-access-token", "fake-refresh-token")
            container.settings.setSpotifyEnabled(true)
            container.settings.setPlaylistName(PLAYLIST)
            container.settings.savePlaylist(PlaylistInfo("fakePlaylistId", PLAYLIST, "demo-user", SONGS.size))
            container.settings.setLastSync(System.currentTimeMillis() - 5 * 60_000)
            container.settings.markNowPlayingSeen(System.currentTimeMillis())
            container.settings.dismissBatteryHint()
        }
        ActivityScenario.launch(MainActivity::class.java).use {
            rule.waitUntil(10_000) { exists(SONGS.first().first) }
            rule.waitForIdle()
            Thread.sleep(4_500) // let the "offline" toast from the launch check disappear
            shot("home")

            rule.onAllNodes(hasText(SONGS.first().first)).onFirst().performClick()
            rule.waitUntil(5_000) { exists(s(R.string.detail_recognized)) }
            shot("detail")

            rule.onAllNodes(hasText(s(R.string.report_title))).onFirst().performScrollTo().performClick()
            rule.waitUntil(5_000) { exists(s(R.string.report_reason_different)) }
            rule.onAllNodes(hasText(s(R.string.report_reason_different))).onFirst().performClick()
            rule.onAllNodes(hasTestTag("report_preview")).onFirst().performScrollTo()
            shot("report")
            Espresso.pressBack()
            rule.waitForIdle()

            rule.onAllNodes(hasText(s(R.string.fix_title))).onFirst().performScrollTo().performClick()
            rule.waitUntil(5_000) { rule.onAllNodes(hasTestTag("fix_list")).fetchSemanticsNodes().isNotEmpty() || exists(s(R.string.fix_search)) }
            shot("fix")
            Espresso.pressBack()
            rule.waitForIdle()
            if (rule.onAllNodes(hasContentDescription(s(R.string.back))).fetchSemanticsNodes().isNotEmpty()) Espresso.pressBack()

            rule.waitUntil(5_000) { rule.onAllNodes(hasContentDescription(s(R.string.settings))).fetchSemanticsNodes().isNotEmpty() }
            rule.onAllNodes(hasContentDescription(s(R.string.settings))).onFirst().performClick()
            rule.waitUntil(5_000) { exists(s(R.string.section_account)) }
            shot("settings")

            rule.onAllNodes(hasText(s(R.string.row_detection_title))).onFirst().performScrollTo().performClick()
            rule.waitUntil(5_000) { exists(s(R.string.detection_packages)) }
            shot("detection")
            Espresso.pressBack()

            rule.onAllNodes(hasScrollAction()).onFirst().performScrollToNode(hasText(s(R.string.action_detect)))
            rule.onAllNodes(hasText(s(R.string.action_detect))).onFirst().performClick()
            rule.waitUntil(5_000) { exists(s(R.string.detect_intro)) }
            shot("detect")
        }
    }

    private suspend fun seedHistory() {
        container.songs.deleteAll()
        SONGS.forEachIndexed { i, (np, streaming, query) ->
            container.songs.insert(
                np, streaming, "2026-12-01 1${i}:0${i}:00",
                "My search 10: $query.\n*Score: 0.98${i}0 (song 1.0000, artist 0.9${i}00)",
                "fakeTrackId$i", true, true,
            )
        }
        container.songs.insert(RecognitionFlow.NOT_DETECTED, "Hey Jude by: The Beatles", "2026-12-01T09:00:00Z", RecognitionFlow.SYNCED_INFO, "fakeTrackIdSynced", false, true)
        container.songs.insert("Unreleased Demo by Nobody", RecognitionFlow.SEARCH_FAILED, "2026-12-01 08:30:00", "My search 10: Unreleased Demo Nobody.", null, false, null)
    }

    private fun shot(screen: String) {
        rule.waitForIdle()
        Thread.sleep(4_000) // toasts (offline launch check) are gone after ~3.5 s
        val bitmap: Bitmap = instrumentation.uiAutomation.takeScreenshot() ?: return
        val dir = File(context.filesDir, "readme").apply { mkdirs() }
        File(dir, "${label}_$screen.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private companion object {
        const val PLAYLIST = "My Now Playing"
        val SONGS = listOf(
            Triple("Bohemian Rhapsody by Queen", "Bohemian Rhapsody - Remastered 2011 by: Queen", "Bohemian Rhapsody Queen"),
            Triple("Hotel California by Eagles", "Hotel California - 2013 Remaster by: Eagles", "Hotel California Eagles"),
            Triple("Imagine by John Lennon", "Imagine - Remastered 2010 by: John Lennon", "Imagine John Lennon"),
            Triple("Billie Jean by Michael Jackson", "Billie Jean by: Michael Jackson", "Billie Jean Michael Jackson"),
            Triple("Smells Like Teen Spirit by Nirvana", "Smells Like Teen Spirit by: Nirvana", "Smells Like Teen Spirit Nirvana"),
        )
    }
}

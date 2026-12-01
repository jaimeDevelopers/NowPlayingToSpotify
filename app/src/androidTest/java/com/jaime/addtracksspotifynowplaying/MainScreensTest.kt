package com.jaime.addtracksspotifynowplaying

import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.os.Build
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollAction
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Walks every main screen, asserts its key content and saves a full-screen screenshot (dialogs and
 * system bars included) to files/screenshots/<device>_<label>_<screen>.png in the app's storage.
 * Pass `-e label <name>` to tag a configuration (font scale, landscape, folded...).
 */
@RunWith(AndroidJUnit4::class)
class MainScreensTest {

    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val container get() = instrumentation.targetContext.appContainer
    private val label = InstrumentationRegistry.getArguments().getString("label") ?: "default"
    private val device = "api${Build.VERSION.SDK_INT}_${Build.MODEL.replace(Regex("[^A-Za-z0-9]+"), "-")}"

    @Before
    fun seedHistory() = runBlocking {
        container.songs.deleteByNowPlaying(TEST_TITLE)
        container.songs.insert(TEST_TITLE, "UI Test Song by: Test Artist", "2026-12-01 12:00:00", "My search 10: UI Test Song Test Artist.")
    }

    @After
    fun cleanHistory() = runBlocking { container.songs.deleteByNowPlaying(TEST_TITLE) }

    @Test
    fun everyMainScreenRenders() {
        // Force and verify the orientation (headless emulators ignore rotation settings).
        when (InstrumentationRegistry.getArguments().getString("orientation")) {
            "landscape" -> forceOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE) { w, h -> w > h }
            "portrait" -> forceOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT) { w, h -> h > w }
        }
        rule.waitForIdle()
        // The setup dialog only appears while notification access is missing.
        // Match the dialog's own text: "Open settings" is also a button label on the Home notices.
        if (rule.onAllNodes(hasText("Click on the gear", substring = true)).fetchSemanticsNodes().isNotEmpty()) {
            screenshot("0_setup_dialog")
            rule.onNode(hasText("No")).performClick()
        }

        rule.onNode(hasText("Now Playing to Spotify")).assertExists()
        scrollListTo(TEST_TITLE)
        rule.onAllNodes(hasText(TEST_TITLE)).onFirst().assertExists()
        screenshot("1_home")

        rule.onAllNodes(hasText(TEST_TITLE)).onFirst().assertIsDisplayed().performClick()
        rule.waitUntil(5_000) { rule.onAllNodes(hasText("Song recognize by Google:")).fetchSemanticsNodes().isNotEmpty() }
        rule.onAllNodes(hasText("UI Test Song by: Test Artist")).onFirst().assertExists()
        screenshot("2_detail")

        // Single-pane: back to the list. Two-pane: the list is still visible.
        if (rule.onAllNodes(hasContentDescription("Back")).fetchSemanticsNodes().isNotEmpty()) {
            rule.onNode(hasContentDescription("Back")).performClick()
        }
        rule.onNode(hasContentDescription("Settings")).performClick()
        rule.onNode(hasText("Connect to spotify")).assertExists()
        screenshot("3_settings")

        // Scroll first, as a user would: at 200% font on small phones the entry is below the fold.
        rule.onNode(hasText("Connect to spotify")).performScrollTo().performClick()
        rule.onNode(hasText("synchronize the playlist")).performScrollTo().assertIsDisplayed()
        rule.onNode(hasText("Connect")).performScrollTo().assertIsDisplayed()
        screenshot("4_spotify")
    }

    private fun forceOrientation(orientation: Int, ok: (width: Int, height: Int) -> Boolean) {
        rule.runOnUiThread { rule.activity.requestedOrientation = orientation }
        rule.waitUntil(10_000) {
            val m = rule.activity.resources.displayMetrics
            ok(m.widthPixels, m.heightPixels)
        }
    }

    private fun scrollListTo(text: String) {
        rule.onAllNodes(hasScrollAction()).onFirst().performScrollToNode(hasText(text))
    }

    private fun screenshot(screen: String) {
        rule.waitForIdle()
        Thread.sleep(400) // let ripples/animations settle
        val bitmap: Bitmap = instrumentation.uiAutomation.takeScreenshot() ?: return
        val dir = File(instrumentation.targetContext.filesDir, "screenshots").apply { mkdirs() }
        File(dir, "${device}_${label}_$screen.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private companion object {
        const val TEST_TITLE = "UI Test Song by Test Artist"
    }
}

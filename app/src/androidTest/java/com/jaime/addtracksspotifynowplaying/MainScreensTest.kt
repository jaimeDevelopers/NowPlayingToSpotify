package com.jaime.addtracksspotifynowplaying

import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.os.Build
import androidx.annotation.StringRes
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.test.espresso.Espresso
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
 * Navigation: every destination is reachable from Home and Back returns to the right place.
 * Saves a full-screen screenshot of each screen to files/screenshots/<device>_<label>_<screen>.png.
 * Non-destructive (only a test row is added and removed), so it also runs on a personal phone.
 * Args: `-e label <name>`, `-e orientation landscape|portrait`.
 */
@RunWith(AndroidJUnit4::class)
class MainScreensTest {

    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val container get() = instrumentation.targetContext.appContainer
    private val label = InstrumentationRegistry.getArguments().getString("label") ?: "default"
    private val device = "api${Build.VERSION.SDK_INT}_${Build.MODEL.replace(Regex("[^A-Za-z0-9]+"), "-")}"

    private fun s(@StringRes id: Int, vararg args: Any) = rule.activity.getString(id, *args)
    private fun node(@StringRes id: Int): SemanticsNodeInteraction = rule.onAllNodes(hasText(s(id))).onFirst()
    private fun exists(@StringRes id: Int) = rule.onAllNodes(hasText(s(id))).fetchSemanticsNodes().isNotEmpty()
    private fun back() = Espresso.pressBack()

    @Before
    fun seedHistory() = runBlocking {
        container.songs.deleteByNowPlaying(TEST_TITLE)
        container.songs.insert(TEST_TITLE, "UI Test Song by: Test Artist", "2026-12-01 12:00:00", "My search 10: UI Test Song Test Artist.", null, false, null)
    }

    @After
    fun cleanHistory() = runBlocking { container.songs.deleteByNowPlaying(TEST_TITLE) }

    @Test
    fun everyDestinationIsReachableAndBackWorks() {
        when (InstrumentationRegistry.getArguments().getString("orientation")) {
            "landscape" -> forceOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE) { w, h -> w > h }
            "portrait" -> forceOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT) { w, h -> h > w }
        }
        rule.waitForIdle()

        // Onboarding opens by itself while setup is incomplete.
        if (exists(R.string.onboarding_intro)) {
            node(R.string.step_access_title).assertExists()
            screenshot("0_onboarding")
            back()
        }

        // Home
        rule.onNode(hasText(s(R.string.app_name))).assertExists()
        rule.onAllNodes(hasScrollAction()).onFirst().performScrollToNode(hasText(TEST_TITLE))
        screenshot("1_home")

        // Song detail (screen on phones, pane on wide windows)
        rule.onAllNodes(hasText(TEST_TITLE)).onFirst().assertIsDisplayed().performClick()
        rule.waitUntil(5_000) { exists(R.string.detail_recognized) }
        screenshot("2_detail")
        if (rule.onAllNodes(hasContentDescription(s(R.string.back))).fetchSemanticsNodes().isNotEmpty()) {
            back()
            rule.waitUntil(5_000) { rule.onAllNodes(hasContentDescription(s(R.string.settings))).fetchSemanticsNodes().isNotEmpty() }
        }

        // Settings hub
        rule.onNode(hasContentDescription(s(R.string.settings))).performClick()
        node(R.string.section_account).assertExists()
        screenshot("3_settings")
        node(R.string.row_donate_title).performScrollTo().assertIsDisplayed()
        screenshot("3b_settings_bottom")

        // Detection rules -> back to Settings
        node(R.string.row_detection_title).performScrollTo().performClick()
        node(R.string.detection_packages).assertExists()
        screenshot("4_detection")
        back()
        node(R.string.row_detection_title).assertExists()

        // Detect -> back
        rule.onAllNodes(hasText(s(R.string.action_detect))).onFirst().performScrollTo().performClick()
        node(R.string.detect_intro).assertExists()
        screenshot("5_detect")
        back()

        // Help -> back
        node(R.string.row_how_title).performScrollTo().performClick()
        node(R.string.faq_title).assertExists()
        screenshot("6_help")
        back()

        // Diagnostics -> back
        node(R.string.row_diagnostics_title).performScrollTo().performClick()
        node(R.string.diagnostics_intro).assertExists()
        rule.onAllNodes(hasText("Now Playing to Spotify diagnostics", substring = true)).onFirst().assertExists()
        screenshot("7_diagnostics")
        back()

        // Back to Home; onboarding is reachable again from Home while setup is incomplete.
        back()
        rule.waitUntil(5_000) { rule.onAllNodes(hasContentDescription(s(R.string.settings))).fetchSemanticsNodes().isNotEmpty() }
        if (exists(R.string.notice_setup_action)) {
            node(R.string.notice_setup_action).performScrollTo().performClick()
            node(R.string.onboarding_intro).assertExists()
            back()
        }
        rule.onNode(hasContentDescription(s(R.string.settings))).assertIsDisplayed()
    }

    private fun forceOrientation(orientation: Int, ok: (width: Int, height: Int) -> Boolean) {
        rule.runOnUiThread { rule.activity.requestedOrientation = orientation }
        rule.waitUntil(10_000) {
            val m = rule.activity.resources.displayMetrics
            ok(m.widthPixels, m.heightPixels)
        }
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

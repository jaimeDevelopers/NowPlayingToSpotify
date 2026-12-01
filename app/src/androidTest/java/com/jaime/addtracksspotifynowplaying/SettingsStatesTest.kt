package com.jaime.addtracksspotifynowplaying

import android.os.Build
import androidx.annotation.StringRes
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Settings rows reflect state. Changes app data (login flag, detection rules), so it only runs on
 * emulators and never on a personal phone.
 */
@RunWith(AndroidJUnit4::class)
class SettingsStatesTest {

    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    private val container get() = InstrumentationRegistry.getInstrumentation().targetContext.appContainer
    private fun s(@StringRes id: Int, vararg args: Any) = rule.activity.getString(id, *args)

    @Before
    fun onlyOnEmulators() {
        assumeTrue(
            "Modifies app data; emulator only",
            Build.FINGERPRINT.contains("generic") || Build.MODEL.contains("sdk_gphone") || Build.MODEL.startsWith("Android SDK"),
        )
    }

    @After
    fun restore() = runBlocking {
        container.settings.setSpotifyEnabled(false)
        container.settings.resetDetection()
    }

    /** Dialogs are separate windows; on slow emulators they become visible a moment later. */
    private fun waitDisplayed(text: String) {
        try {
            rule.waitUntil(5_000) { runCatching { rule.onNode(hasText(text)).assertIsDisplayed() }.isSuccess }
        } catch (e: Throwable) {
            val inst = InstrumentationRegistry.getInstrumentation()
            inst.uiAutomation.takeScreenshot()?.let { bmp ->
                val dir = java.io.File(inst.targetContext.filesDir, "screenshots").apply { mkdirs() }
                java.io.File(dir, "failure_${text.take(20).replace(Regex("[^A-Za-z]"), "_")}.png").outputStream()
                    .use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
            }
            throw e
        }
    }

    private fun openSettings() {
        // Skip onboarding if it opened.
        if (rule.onAllNodes(hasText(s(R.string.onboarding_intro))).fetchSemanticsNodes().isNotEmpty()) Espresso.pressBack()
        rule.onNode(hasContentDescription(s(R.string.settings))).performClick()
    }

    @Test
    fun notConnectedAndDefaultRules() {
        runBlocking { container.settings.setSpotifyEnabled(false) }
        openSettings()
        rule.onNode(hasText(s(R.string.state_not_connected))).assertIsDisplayed()
        rule.onNode(hasText(s(R.string.state_connect_first))).performScrollTo().assertIsDisplayed()
        rule.onNode(hasText(s(R.string.state_detection_default))).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun connectedAndCustomRules() {
        runBlocking {
            container.settings.setSpotifyEnabled(true)
            container.settings.setDetectionPackages(setOf("com.oem.nowplaying"))
            container.settings.setDetectionChannels(emptySet())
        }
        openSettings()
        rule.onAllNodes(hasText(s(R.string.state_connected), substring = true)).onFirst().assertIsDisplayed()
        rule.onNode(hasText(s(R.string.state_detection_custom_any, 1))).performScrollTo().assertIsDisplayed()

        // Disconnect asks for confirmation.
        rule.onAllNodes(hasText(s(R.string.state_connected), substring = true)).onFirst().performScrollTo().performClick()
        waitDisplayed(s(R.string.disconnect_title))
        rule.onNode(hasText(s(R.string.action_disconnect))).performClick()
        rule.waitUntil(5_000) { rule.onAllNodes(hasText(s(R.string.state_not_connected))).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test
    fun detectionRulesValidateInput() {
        openSettings()
        rule.onNode(hasText(s(R.string.row_detection_title))).performScrollTo().performClick()
        rule.onNode(hasText(s(R.string.action_add_package))).performScrollTo().performClick()
        rule.onNode(hasText(s(R.string.save))).performClick() // empty -> error shown, dialog stays
        waitDisplayed(s(R.string.error_empty))
        rule.onNode(hasText(s(R.string.cancel))).performClick()
    }

    @Test
    fun resetHistoryAsksForConfirmation() {
        openSettings()
        rule.onNode(hasText(s(R.string.row_reset_title))).performScrollTo().performClick()
        waitDisplayed(s(R.string.reset_confirm_title))
        rule.onNode(hasText(s(R.string.cancel))).performClick()
    }
}

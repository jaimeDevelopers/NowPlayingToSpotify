package com.jaime.addtracksspotifynowplaying

import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.jaime.addtracksspotifynowplaying.core.DetectionConfig
import com.jaime.addtracksspotifynowplaying.core.WrongSongReport.Reason
import com.jaime.addtracksspotifynowplaying.data.db.Song
import com.jaime.addtracksspotifynowplaying.data.report.DeviceFacts
import com.jaime.addtracksspotifynowplaying.data.settings.PlaylistInfo
import com.jaime.addtracksspotifynowplaying.data.settings.Settings
import com.jaime.addtracksspotifynowplaying.ui.report.ReportContent
import com.jaime.addtracksspotifynowplaying.ui.report.TAG_COMMENT
import com.jaime.addtracksspotifynowplaying.ui.report.TAG_COPY
import com.jaime.addtracksspotifynowplaying.ui.report.TAG_PREVIEW
import com.jaime.addtracksspotifynowplaying.ui.report.TAG_SEND
import com.jaime.addtracksspotifynowplaying.ui.theme.NowPlayingTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Locale

/** The report sheet body: reason → preview → copy/send. Uses fake data only; sends nothing. */
@RunWith(AndroidJUnit4::class)
class ReportSheetTest {

    @get:Rule
    val rule = createComposeRule()

    private val strings = InstrumentationRegistry.getInstrumentation().targetContext
    private fun s(id: Int) = strings.getString(id)

    private val settings = Settings(
        spotifyEnabled = true, playlistName = "SECRET PLAYLIST", accessToken = "SECRET-TOKEN", refreshToken = "SECRET-REFRESH",
        playlist = PlaylistInfo("SECRET-PL-ID", "SECRET PLAYLIST", "SECRET-OWNER", 3), lastSong = null, nowPlayingSeenAt = null,
        batteryHintDismissed = false, detection = DetectionConfig.DEFAULT, unmatchedChannels = emptySet(), unmatchedSince = null,
        unmatchedDismissed = emptySet(), lastSyncAt = null,
    )
    private val song = Song(
        7, "Fake Song by Fake Artist", "Fake Song by: Fake Artist", "2026-12-01 10:00:00",
        "My search 10: Fake Song Fake Artist.\n\n*Score: 0.9100 (song 1.0000, artist 0.8000)", "FAKETRACKID", true,
    )
    private val device = DeviceFacts("9.9.9", 999, "12", 31, "Fake Phone", Locale.US)

    private var copied: String? = null
    private var sent: Pair<String, String>? = null

    private fun show(songValue: Song? = song) = rule.setContent {
        NowPlayingTheme {
            ReportContent(
                song = songValue, songExpected = songValue != null, settings = settings, accountName = "SECRET ACCOUNT",
                device = device, onCopy = { copied = it }, onSend = { subject, body -> sent = subject to body },
            )
        }
    }

    private fun preview(): String = rule.onNodeWithTag(TAG_PREVIEW).fetchSemanticsNode()
        .config[SemanticsProperties.Text].joinToString("") { it.text }

    @Test
    fun nothingCanBeSentBeforeAReasonIsChosen() {
        show()
        rule.onNodeWithTag(TAG_COPY).performScrollTo().assertIsNotEnabled()
        rule.onNodeWithTag(TAG_SEND).assertIsNotEnabled()
        assertEquals(s(R.string.report_choose_reason), preview())
    }

    @Test
    fun previewIsExactlyWhatCopyAndSendHandOver() {
        show()
        rule.onNodeWithTag("reason_${Reason.WRONG_VERSION.code}").performScrollTo().performClick().assertIsSelected()
        rule.onNodeWithTag(TAG_COMMENT).performScrollTo().performTextInput("It was the karaoke version")
        val text = preview()
        assertTrue(text, text.contains("Reason: wrong_version"))
        assertTrue(text.contains("Comment: It was the karaoke version"))
        assertTrue(text.contains("Now Playing title: Fake Song by Fake Artist"))
        assertTrue(text.contains("Track ID: FAKETRACKID"))
        assertFalse("preview leaks a secret: $text", text.contains("SECRET"))

        rule.onNodeWithTag(TAG_COPY).performScrollTo().assertIsEnabled().performClick()
        assertEquals(text, copied)
        rule.onNodeWithTag(TAG_SEND).performScrollTo().performClick()
        assertEquals("Wrong song report - v9.9.9" to text, sent)
    }

    @Test
    fun commentIsLimitedTo300Characters() {
        show()
        rule.onNodeWithTag("reason_${Reason.OTHER.code}").performScrollTo().performClick()
        rule.onNodeWithTag(TAG_COMMENT).performScrollTo().performTextInput("y".repeat(400))
        assertTrue(preview().contains("Comment: " + "y".repeat(300) + "\n"))
        rule.onNodeWithText("300/300").assertExists()
    }

    @Test
    fun reasonsAreAccessibleRadioButtonsWith48dpTargets() {
        show()
        Reason.entries.forEach { r ->
            rule.onNodeWithTag("reason_${r.code}").performScrollTo()
                .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton))
                .assertHeightIsAtLeast(48.dp)
        }
        // Material buttons draw 40dp but extend their TOUCH area to 48dp: check what TalkBack/touch use.
        listOf(TAG_COPY, TAG_SEND).forEach { tag ->
            val node = rule.onNodeWithTag(tag).performScrollTo().fetchSemanticsNode()
            val height = with(rule.density) { node.touchBoundsInRoot.height.toDp() }
            assertTrue("$tag touch target is $height", height >= 48.dp)
        }
    }

    @Test
    fun reportNotTiedToASong() {
        show(songValue = null)
        rule.onNodeWithText(s(R.string.report_general_subtitle)).assertExists()
        rule.onNodeWithTag("reason_${Reason.NOT_FOUND.code}").performScrollTo().performClick()
        assertTrue(preview().contains("Status: not tied to a song"))
    }
}

package com.jaime.addtracksspotifynowplaying

import com.jaime.addtracksspotifynowplaying.NotificationDetector.State
import com.jaime.addtracksspotifynowplaying.core.DetectionConfig
import com.jaime.addtracksspotifynowplaying.core.NotificationFilter
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class NotificationDetectorTest {

    private val scope = TestScope()
    private val detector = NotificationDetector(scope, clock = { scope.testScheduler.currentTime })
    private val music = NotificationFilter.MUSIC_CHANNEL_ID

    private fun candidates() = when (val s = detector.state.value) {
        is State.Listening -> s.candidates
        is State.Finished -> s.candidates
        State.Idle -> emptyList()
    }

    @Test
    fun idleDetectorRecordsNothing() {
        detector.record("com.google.android.as", music, null, "Song by Artist")
        assertEquals(State.Idle, detector.state.value)
        assertFalse(detector.isActive)
    }

    @Test
    fun groupsByPackageAndChannelAndRanksLikeliestFirst() {
        detector.start(DetectionConfig.DEFAULT)
        detector.record("com.whatsapp", "messages", "msg", "Hello there")
        detector.record("com.google.android.as", "Captions", null, "Live Caption")
        detector.record("com.google.android.as", music, "status", "Song by Artist")
        detector.record("com.whatsapp", "messages", "msg", "Another")

        val c = candidates()
        assertEquals(listOf("com.google.android.as" to music, "com.whatsapp" to "messages", "com.google.android.as" to "Captions"),
            c.map { it.packageName to it.channelId })
        assertEquals("S••• b• A•••••", c.first().maskedTitle)
        assertTrue(c.first().accepted)
        assertEquals(2, c[1].count)
    }

    @Test
    fun stopsAfterSixtySeconds() {
        detector.start(DetectionConfig.DEFAULT)
        assertTrue(detector.isActive)
        scope.advanceTimeBy(NotificationDetector.DEFAULT_DURATION_MS + 1)
        scope.runCurrent()
        assertFalse(detector.isActive)
        assertTrue(detector.state.value is State.Finished)
        detector.record("com.google.android.as", music, null, "late")
        assertTrue(candidates().isEmpty())
    }

    @Test
    fun finishEarlyAndReset() {
        detector.start(DetectionConfig.DEFAULT)
        detector.record("com.google.android.as", music, null, "Song by Artist")
        detector.finish()
        assertEquals(1, candidates().size)
        detector.reset()
        assertEquals(State.Idle, detector.state.value)
    }

    @Test
    fun customConfigMarksAcceptedCandidates() {
        detector.start(DetectionConfig(setOf("com.oem.np"), emptySet()))
        detector.record("com.oem.np", "tracks", null, "Song")
        assertTrue(candidates().single().accepted)
    }
}

package com.jaime.addtracksspotifynowplaying.core

import com.jaime.addtracksspotifynowplaying.core.DetectionInput.Reason
import com.jaime.addtracksspotifynowplaying.core.DetectionInput.Result
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DetectionConfigTest {

    private val music = NotificationFilter.MUSIC_CHANNEL_ID

    @Test
    fun defaultsAcceptBothPackagesOnTheMusicChannelOnly() {
        val d = DetectionConfig.DEFAULT
        assertTrue(d.matches("com.google.android.as", music))
        assertTrue(d.matches("com.google.intelligence.sense", music))
        assertTrue(d.matches("com.google.android.apps.pixel.nowplaying", music))
        assertFalse(d.matches("com.google.android.as", "Captions"))
        assertFalse(d.matches("com.spotify.music", music))
    }

    @Test
    fun customPackageAndChannel() {
        val c = DetectionConfig(setOf("com.oem.nowplaying"), setOf("songs"))
        assertTrue(c.matches("com.oem.nowplaying", "songs"))
        assertTrue(c.matches("COM.OEM.NOWPLAYING", "SONGS"))
        assertFalse(c.matches("com.oem.nowplaying", "other"))
        assertFalse(c.matches("com.google.android.as", music)) // defaults replaced, not merged
    }

    @Test
    fun emptyChannelListMeansAnyChannelOfAnAcceptedPackage() {
        val c = DetectionConfig(setOf("com.google.android.as"), emptySet())
        assertTrue(c.matches("com.google.android.as", "anything"))
        assertFalse(c.matches("com.other.app", "anything"))
    }

    @Test
    fun emptyPackageListMatchesNothing() {
        assertFalse(DetectionConfig(emptySet(), emptySet()).matches("com.google.android.as", music))
    }

    @Test
    fun filterDelegatesToConfig() {
        val c = DetectionConfig(setOf("com.oem.np"), setOf("x"))
        assertTrue(NotificationFilter.isNowPlayingSong("com.oem.np", "x", c))
        assertFalse(NotificationFilter.isNowPlayingSong("com.oem.np", "x")) // default rules
    }

    // ---- input validation ----

    @Test
    fun packageValidation() {
        assertEquals(Result.Valid("com.example.app"), DetectionInput.validatePackage("  com.example.app ", emptyList()))
        assertEquals(Result.Invalid(Reason.EMPTY), DetectionInput.validatePackage("   ", emptyList()))
        assertEquals(Result.Invalid(Reason.BAD_PACKAGE_FORMAT), DetectionInput.validatePackage("nodots", emptyList()))
        assertEquals(Result.Invalid(Reason.BAD_PACKAGE_FORMAT), DetectionInput.validatePackage("com.1bad.app", emptyList()))
        assertEquals(Result.Invalid(Reason.BAD_PACKAGE_FORMAT), DetectionInput.validatePackage("com.has space.app", emptyList()))
        assertEquals(Result.Invalid(Reason.DUPLICATE), DetectionInput.validatePackage("COM.GOOGLE.ANDROID.AS", listOf("com.google.android.as")))
        assertEquals(Result.Invalid(Reason.TOO_LONG), DetectionInput.validatePackage("a." + "b".repeat(300), emptyList()))
    }

    @Test
    fun channelValidation() {
        assertEquals(Result.Valid("Music Channel 1"), DetectionInput.validateChannel(" Music Channel 1 ", emptyList()))
        assertEquals(Result.Invalid(Reason.EMPTY), DetectionInput.validateChannel("", emptyList()))
        assertEquals(Result.Invalid(Reason.DUPLICATE), DetectionInput.validateChannel("captions", listOf("Captions")))
    }

    // ---- detect helpers ----

    @Test
    fun titleIsMaskedToFirstLetters() {
        assertEquals("B••••••• R••••••• b• Q••••", DetectionCandidates.maskTitle("Bohemian Rhapsody by Queen"))
        assertEquals("Г••••• к••••", DetectionCandidates.maskTitle("Группа крови"))
        assertEquals("", DetectionCandidates.maskTitle(null))
        assertEquals("S••••••••", DetectionCandidates.maskTitle("Supercalifragilistic")) // capped at 8 dots
    }

    @Test
    fun likelihoodPrefersMusicChannelOfKnownPackage() {
        assertEquals(3, DetectionCandidates.likelihood("com.google.android.as", music))
        assertEquals(2, DetectionCandidates.likelihood("com.google.intelligence.sense", "some_channel"))
        assertEquals(0, DetectionCandidates.likelihood("com.google.android.as", "Captions"))
        assertEquals(1, DetectionCandidates.likelihood("com.other", "x.ambientmusic.y"))
        assertEquals(0, DetectionCandidates.likelihood("com.whatsapp", "messages"))
    }
}

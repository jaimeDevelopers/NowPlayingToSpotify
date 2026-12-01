package com.jaime.addtracksspotifynowplaying.data.settings

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.jaime.addtracksspotifynowplaying.core.DetectionConfig
import com.jaime.addtracksspotifynowplaying.core.NotificationFilter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** 2026: the standalone Now Playing app package joins the defaults and stored lists (once). */
class DetectionDefaultsUpgradeTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private lateinit var scope: CoroutineScope
    private lateinit var settings: AppSettings
    private val app = NotificationFilter.NOW_PLAYING_APP_PACKAGE

    @Before
    fun setUp() {
        scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        settings = AppSettings(PreferenceDataStoreFactory.create(scope = scope) { tmp.newFile("s.preferences_pb").also { it.delete() } })
    }

    @After
    fun tearDown() = scope.cancel()

    @Test
    fun defaultsIncludeTheStandaloneApp() = runBlocking {
        assertTrue(app in DetectionConfig.DEFAULT.packages)
        settings.upgradeDetectionDefaults()
        assertEquals(DetectionConfig.DEFAULT, settings.current().detection) // never stored: still the defaults
    }

    @Test
    fun aListStoredBeforeIsUpgradedOnceAndARemovalLaterSticks() = runBlocking {
        settings.setDetectionPackages(setOf("com.google.android.as", "com.oem.nowplaying"))
        settings.upgradeDetectionDefaults()
        assertEquals(setOf("com.google.android.as", "com.oem.nowplaying", app), settings.current().detection.packages)

        settings.setDetectionPackages(setOf("com.google.android.as")) // the user removes it again
        settings.upgradeDetectionDefaults()
        assertFalse(app in settings.current().detection.packages)
    }

    @Test
    fun channelsAreNotTouched() = runBlocking {
        settings.setDetectionChannels(setOf("custom"))
        settings.setDetectionPackages(setOf("com.google.android.as"))
        settings.upgradeDetectionDefaults()
        assertEquals(setOf("custom"), settings.current().detection.channels)
    }
}

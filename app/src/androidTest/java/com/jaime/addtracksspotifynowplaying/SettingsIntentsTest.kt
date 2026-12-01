package com.jaime.addtracksspotifynowplaying

import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.jaime.addtracksspotifynowplaying.ui.appDetailsIntent
import com.jaime.addtracksspotifynowplaying.ui.isIgnoringBatteryOptimizations
import com.jaime.addtracksspotifynowplaying.ui.isNowPlayingLikelyAvailable
import com.jaime.addtracksspotifynowplaying.ui.isNowPlayingProviderInstalled
import com.jaime.addtracksspotifynowplaying.ui.listenerComponent
import com.jaime.addtracksspotifynowplaying.ui.openBatterySettings
import com.jaime.addtracksspotifynowplaying.ui.openNotificationListenerSettings
import com.jaime.addtracksspotifynowplaying.ui.startFirstAvailable
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Version/OEM-dependent settings navigation must open something and never crash. */
@RunWith(AndroidJUnit4::class)
class SettingsIntentsTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @After
    fun backHome() {
        // Leave the device on the launcher, not inside system Settings.
        context.startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    @Test
    fun reportWhichIntentsResolveOnThisApi() {
        fun resolves(i: Intent) = context.packageManager.resolveActivity(i, PackageManager.MATCH_DEFAULT_ONLY) != null
        val detail = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            resolves(
                Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                    .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, context.listenerComponent().flattenToString()),
            ).toString()
        } else {
            "n/a (< API 30)"
        }
        Log.i(
            TAG,
            "api=${Build.VERSION.SDK_INT} listenerDetail=$detail " +
                "listenerList=${resolves(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))} " +
                "batteryList=${resolves(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))} " +
                "appDetails=${resolves(context.appDetailsIntent())} " +
                "nowPlayingInstalled=${context.isNowPlayingProviderInstalled()} " +
                "nowPlayingLikely=${context.isNowPlayingLikelyAvailable()} " +
                "ignoringBattery=${context.isIgnoringBatteryOptimizations()}",
        )
    }

    @Test
    fun notificationListenerSettingsOpen() {
        assertTrue(context.openNotificationListenerSettings())
    }

    @Test
    fun batterySettingsOpen() {
        assertTrue(context.openBatterySettings())
    }

    @Test
    fun missingSettingsScreenFallsBackWithoutCrashing() {
        // What an OEM without these screens looks like: the caller then shows manual instructions.
        assertFalse(context.startFirstAvailable(Intent("com.example.DOES_NOT_EXIST"), Intent("com.example.ALSO_MISSING")))
    }

    private companion object {
        const val TAG = "SettingsIntentsTest"
    }
}

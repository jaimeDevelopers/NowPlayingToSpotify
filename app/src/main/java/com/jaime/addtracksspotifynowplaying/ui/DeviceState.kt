package com.jaime.addtracksspotifynowplaying.ui

import android.content.Context
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowInfoTracker
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.map

/** Facts about the phone that the user can change in system settings. */
data class DeviceStatus(
    val listenerEnabled: Boolean,
    /** Heuristic (see [isNowPlayingLikelyAvailable]); a received Now Playing notification overrides it. */
    val nowPlayingLikely: Boolean,
    val ignoringBatteryOptimizations: Boolean,
)

private fun Context.readDeviceStatus() = DeviceStatus(
    listenerEnabled = isNotificationListenerEnabled(),
    nowPlayingLikely = isNowPlayingLikelyAvailable(),
    ignoringBatteryOptimizations = isIgnoringBatteryOptimizations(),
)

/** Re-read on every resume, because the user changes these in system settings and comes back. */
@Composable
fun rememberDeviceStatus(): DeviceStatus {
    val context = LocalContext.current
    var status by remember { mutableStateOf(context.readDeviceStatus()) }
    LifecycleResumeEffect(context) {
        status = context.readDeviceStatus()
        onPauseOrDispose { }
    }
    return status
}

/**
 * The hinge of a foldable when it matters for layout: a separating fold (book posture, or a device
 * with a physical gap) or a half-opened horizontal fold (tabletop). Null on regular phones/tablets.
 */
@Composable
fun rememberFoldingFeature(): FoldingFeature? {
    val activity = LocalActivity.current
    val flow = remember(activity) {
        activity?.let { a ->
            WindowInfoTracker.getOrCreate(a).windowLayoutInfo(a)
                .map { info -> info.displayFeatures.filterIsInstance<FoldingFeature>().firstOrNull() }
        } ?: emptyFlow()
    }
    val feature by flow.collectAsStateWithLifecycle(initialValue = null)
    return feature?.takeIf { it.isSeparating || it.isTabletop }
}

val FoldingFeature.isTabletop: Boolean
    get() = state == FoldingFeature.State.HALF_OPENED && orientation == FoldingFeature.Orientation.HORIZONTAL

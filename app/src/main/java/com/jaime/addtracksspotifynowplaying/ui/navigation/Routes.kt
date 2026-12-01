package com.jaime.addtracksspotifynowplaying.ui.navigation

import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable

/** Typed destinations. Serializable so the back stack survives rotation, fold and process death. */
sealed interface Route : NavKey {
    @Serializable data object Home : Route
    @Serializable data class Song(val id: Int) : Route
    @Serializable data object Onboarding : Route
    @Serializable data object Settings : Route
    @Serializable data object Detection : Route
    @Serializable data object Detect : Route
    @Serializable data object Help : Route
    @Serializable data object Diagnostics : Route
    @Serializable data class Fix(val songId: Int) : Route
}

package com.jaime.addtracksspotifynowplaying

import kotlinx.coroutines.launch
import android.app.Application
import android.content.Context
import android.widget.Toast
import androidx.annotation.StringRes
import com.jaime.addtracksspotifynowplaying.core.DetectionConfig
import com.jaime.addtracksspotifynowplaying.data.db.SongDatabase
import com.jaime.addtracksspotifynowplaying.data.db.SongRepository
import com.jaime.addtracksspotifynowplaying.data.settings.AppSettings
import com.jaime.addtracksspotifynowplaying.data.settings.settingsDataStore
import com.jaime.addtracksspotifynowplaying.data.spotify.SpotifyNetwork
import com.jaime.addtracksspotifynowplaying.data.spotify.SpotifyRepository
import com.jaime.addtracksspotifynowplaying.data.spotify.TrackCorrector
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.withContext

/** Manual dependency injection: the graph is small enough that a DI framework adds nothing. */
class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    /** For work that must outlive a screen (playlist sync, login). Never cancelled. */
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val settings = AppSettings(appContext.settingsDataStore)

    init {
        appScope.launch { settings.upgradeDetectionDefaults() }
    }
    private val database = SongDatabase.create(appContext)
    val songs = SongRepository(database.songDao(), database.correctionDao())
    val network = SpotifyNetwork(settings)
    val spotify = SpotifyRepository(network.api, settings, songs)
    val corrector = TrackCorrector(network.api, settings, songs)
    val actions = SpotifyActions(this)

    /** Kept in memory so the listener can reject notifications without touching disk. */
    val detectionConfig: StateFlow<DetectionConfig> = settings.settings
        .map { it.detection }
        .stateIn(appScope, SharingStarted.Eagerly, DetectionConfig.DEFAULT)
    val processor = NowPlayingProcessor(settings, spotify, config = { detectionConfig.value })
    val detector = NotificationDetector(appScope)

    /** Starts "Detect Now Playing", including the notifications already on screen. */
    fun startDetection() {
        detector.start(detectionConfig.value)
        GetNowPlayingNotifications.recordActiveNotifications(detector)
    }

    suspend fun toast(message: String, long: Boolean = false) = withContext(Dispatchers.Main) {
        Toast.makeText(appContext, message, if (long) Toast.LENGTH_LONG else Toast.LENGTH_SHORT).show()
    }

    suspend fun toast(@StringRes message: Int, long: Boolean = false) = toast(appContext.getString(message), long)

    fun string(@StringRes id: Int, vararg args: Any): String = appContext.getString(id, *args)
}

class NowPlayingApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}

val Context.appContainer: AppContainer get() = (applicationContext as NowPlayingApp).container

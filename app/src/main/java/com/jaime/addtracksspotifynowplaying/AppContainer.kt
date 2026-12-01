package com.jaime.addtracksspotifynowplaying

import android.app.Application
import android.content.Context
import android.widget.Toast
import com.jaime.addtracksspotifynowplaying.data.db.SongDatabase
import com.jaime.addtracksspotifynowplaying.data.db.SongRepository
import com.jaime.addtracksspotifynowplaying.data.settings.AppSettings
import com.jaime.addtracksspotifynowplaying.data.settings.settingsDataStore
import com.jaime.addtracksspotifynowplaying.data.spotify.SpotifyNetwork
import com.jaime.addtracksspotifynowplaying.data.spotify.SpotifyRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.withContext

/** Manual dependency injection: the graph is small enough that a DI framework adds nothing. */
class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    val settings = AppSettings(appContext.settingsDataStore)
    val songs = SongRepository(SongDatabase.create(appContext).songDao())
    val network = SpotifyNetwork(settings)
    val spotify = SpotifyRepository(network.api, settings, songs)
    val actions = SpotifyActions(this)
    val processor = NowPlayingProcessor(settings, spotify)

    /** For work that must outlive a screen (playlist sync, login). Never cancelled. */
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    suspend fun toast(message: String, long: Boolean = false) = withContext(Dispatchers.Main) {
        Toast.makeText(appContext, message, if (long) Toast.LENGTH_LONG else Toast.LENGTH_SHORT).show()
    }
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

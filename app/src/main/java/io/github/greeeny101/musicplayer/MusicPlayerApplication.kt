package io.github.greeeny101.musicplayer

import android.app.Application
import androidx.room.Room
import io.github.greeeny101.musicplayer.data.AppDatabase
import io.github.greeeny101.musicplayer.data.SettingsStore
import io.github.greeeny101.musicplayer.library.LibraryRepository
import io.github.greeeny101.musicplayer.model.Playlist
import io.github.greeeny101.musicplayer.playback.QueueController
import io.github.greeeny101.musicplayer.prototype.FakeData
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

class MusicPlayerApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}

/** The app-wide parts, made once. They outlive the screens, so music keeps playing in the background. */
class AppContainer(app: Application) {
    val scope = MainScope()
    val database: AppDatabase = Room.databaseBuilder(app, AppDatabase::class.java, "musicplayer.db").build()
    val library = LibraryRepository(app, database, scope)
    val settings = SettingsStore(app, scope)

    /** Phase 2: playlists hold real songs but live in memory only; saving them comes in phase 3. */
    val playlists = MutableStateFlow<List<Playlist>>(emptyList())

    val queue = QueueController(
        scope = scope,
        songs = library.songs,
        playlists = playlists,
        initialMix = FakeData.presets.first().mix,
        onTrackStarted = { track -> scope.launch { library.recordPlay(track.id) } },
    )
}

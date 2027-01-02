package io.github.greeeny101.musicplayer

import android.app.Application
import android.os.PowerManager
import androidx.room.Room
import io.github.greeeny101.musicplayer.audio.LoudnessScanner
import io.github.greeeny101.musicplayer.audio.SoundControl
import io.github.greeeny101.musicplayer.charts.NumberOneSongs
import io.github.greeeny101.musicplayer.charts.UkNumberOnes
import io.github.greeeny101.musicplayer.charts.UsNumberOnes
import io.github.greeeny101.musicplayer.companion.PlaylistInbox
import io.github.greeeny101.musicplayer.companion.SongListUpdates
import io.github.greeeny101.musicplayer.companion.TabletReport
import io.github.greeeny101.musicplayer.data.AppDatabase
import io.github.greeeny101.musicplayer.data.CoverStore
import io.github.greeeny101.musicplayer.data.Http
import io.github.greeeny101.musicplayer.data.PlaylistRepository
import io.github.greeeny101.musicplayer.data.PresetRepository
import io.github.greeeny101.musicplayer.data.RemovedSongs
import io.github.greeeny101.musicplayer.data.SavedSettings
import io.github.greeeny101.musicplayer.data.SessionStore
import io.github.greeeny101.musicplayer.data.SettingsStore
import io.github.greeeny101.musicplayer.data.appVersion
import io.github.greeeny101.musicplayer.downloads.SongDownloads
import io.github.greeeny101.musicplayer.downloads.SongFolder
import io.github.greeeny101.musicplayer.library.HandAddedFiles
import io.github.greeeny101.musicplayer.library.LibraryRepository
import io.github.greeeny101.musicplayer.library.OnlineLookup
import io.github.greeeny101.musicplayer.library.SongListImporter
import io.github.greeeny101.musicplayer.mix.KeptOutToday
import io.github.greeeny101.musicplayer.playback.QueueController
import io.github.greeeny101.musicplayer.playback.RemoveForGood
import io.github.greeeny101.musicplayer.playlists.AddToPlaylist
import io.github.greeeny101.musicplayer.playlists.Imports
import io.github.greeeny101.musicplayer.playlists.SongFinder
import io.github.greeeny101.musicplayer.remote.PhoneLink
import io.github.greeeny101.musicplayer.remote.PhoneRequests
import io.github.greeeny101.musicplayer.remote.PhoneServer
import io.github.greeeny101.musicplayer.remote.WifiAwake
import io.github.greeeny101.musicplayer.screen.ChargeWatch
import io.github.greeeny101.musicplayer.screen.DarkScreen
import io.github.greeeny101.musicplayer.update.DataCopy
import io.github.greeeny101.musicplayer.update.StartGuard
import io.github.greeeny101.musicplayer.update.UpdateRules
import io.github.greeeny101.musicplayer.update.UpdateStore
import io.github.greeeny101.musicplayer.update.Updater
import io.github.greeeny101.musicplayer.update.Updates
import io.github.greeeny101.musicplayer.upload.UploadStore
import io.github.greeeny101.musicplayer.upload.Uploads
import io.github.greeeny101.musicplayer.youtube.GoogleAccount
import io.github.greeeny101.musicplayer.youtube.RecentRequests
import io.github.greeeny101.musicplayer.youtube.YouTubeApi
import io.github.greeeny101.musicplayer.youtube.YouTubeController
import io.github.greeeny101.musicplayer.youtube.YouTubePlaylistImport
import io.github.greeeny101.musicplayer.youtube.YouTubeSearch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

class MusicPlayerApplication : Application() {
    lateinit var container: AppContainer
        private set

    /** This version keeps crashing at its start, so nothing of the app runs but the rescue screen. */
    var needsRescue = false
        private set

    override fun onCreate() {
        super.onCreate()
        // The rescue screen has a process of its own, where nothing of the app may run.
        if (getProcessName() != packageName) return
        needsRescue = StartGuard(this).begin()
        if (needsRescue) return
        container = AppContainer(this)
    }
}

/** The app-wide parts, made once. They outlive the screens, so music keeps playing in the background. */
class AppContainer(app: Application) {
    val scope = MainScope()
    val database: AppDatabase = Room.databaseBuilder(app, AppDatabase::class.java, "musicplayer.db").build()
    val http = Http(app)
    val library = LibraryRepository(app, database, scope)
    val settings = SettingsStore(app, scope)
    val session = SessionStore(app)
    val playlists = PlaylistRepository(database, scope, library.songs)
    val presets = PresetRepository(database, scope)
    /** Songs removed for good: this tablet's own list. */
    val removedSongs = RemovedSongs(database.removed(), scope, library::songListIndex)
    /** The owner's song list: imported by hand, or by itself from GitHub (step 9c). */
    val songListImporter = SongListImporter(library, playlists, removedSongs, File(app.filesDir, "songlist/last-update.txt"), scope)
    /** The tablet's playlists, sent to the companion so their songs join the song list (step 9d). */
    val playlistInbox = PlaylistInbox(app, http, playlists::forInbox, { settings.settings.filterNotNull().first().tabletName }, scope)
    /** How this tablet is doing, for the owner's private repository: its version, updates and crashes. */
    private val tabletReport = TabletReport(app, http, { settings.settings.filterNotNull().first().tabletName }, ::songsForReport)
    val songListUpdates = SongListUpdates(app, http, songListImporter, playlistInbox, tabletReport, scope)
    val lookup = OnlineLookup(database, http, scope, library.songs)
    val covers = CoverStore(app, http)
    /** Songs added by hand: their files' ids, so the companion can say which songs they are. */
    private val handAddedFiles = HandAddedFiles(app, library, scope)
    /** Shared by the queue (main thread) and the player's sound chain (audio thread). */
    val sound = SoundControl()
    val youTube = YouTubeController(app, scope)
    val youTubeApi = YouTubeApi(http)
    val recentRequests = RecentRequests(app, scope)
    val youTubeSearch = YouTubeSearch(app, youTubeApi, scope)

    /** Tablet songs kept out of Everything today, for the Library and searches. */
    val keptOutToday = KeptOutToday(library.songs, playlists.playlists, scope)
    val queue = QueueController(
        scope = scope,
        songs = library.songs,
        playlists = playlists.playlists,
        removed = removedSongs.list,
        firstMix = PresetRepository.STARTING.first(),
        loadSession = { session.load() },
        noRepeatHours = { settings.settings.value?.noRepeatHours ?: SavedSettings.DEFAULT_NO_REPEAT_HOURS },
        onTrackStarted = { item ->
            // Recent requests are what staff asked for, not YouTube songs the mix chose from a playlist.
            if (!item.track.isYouTube) scope.launch { library.recordPlay(item.track.id) } else if (item.isRequest) recentRequests.add(item.track)
        },
        sound = sound,
        youTube = youTube,
        finder = SongFinder(youTubeSearch, playlists) { settings.settings.value?.youTubeKey },
    )
    val removeForGood = RemoveForGood(removedSongs, queue)
    val loudness = LoudnessScanner(app, library, scope, library.songs, queue.state)
    /** Every UK number one, and where each would play from (step 5d). */
    val numberOnes = UkNumberOnes(app, http, scope)
    val numberOneSongs = NumberOneSongs(
        numberOnes,
        UsNumberOnes(app),
        library.songs,
        library,
        youTubeSearch,
        neighbours = { settings.settings.value?.numberOneNeighbours == true },
    ) { settings.settings.value?.youTubeKey }
    /** The bar owner's Google account, for Private YouTube playlists (step 6e). */
    val google = GoogleAccount(app, http, youTubeApi, scope)
    /** YouTube playlists imported as tablet copies, and their daily check (step 6d). */
    val youTubePlaylists = YouTubePlaylistImport(youTubeApi, playlists, database, scope, google) { settings.settings.value?.youTubeKey }
    /** Importing playlist files and YouTube playlists, from the tablet or a phone (steps 6c, 6d and 6f). */
    val imports = Imports(playlists, library.songs, youTubePlaylists, youTubeSearch)
    /** Songs sent from a phone, through the phone link page (phase 7). */
    val uploads = Uploads(UploadStore(app), playlists, library, removedSongs, scope)
    /** Add to playlist for one song, from the tablet or a phone. */
    val addToPlaylist = AddToPlaylist(playlists, removedSongs, recentRequests, library.songs)
    val phoneLink = PhoneLink(app)
    /** So phones can reach the tablet at once. */
    val wifiAwake = WifiAwake(app, scope)
    /** The phone link page; started when the app first comes on screen. */
    val phoneServer = PhoneServer(
        app,
        phoneLink,
        PhoneRequests(queue, library.songs, youTubeApi, recentRequests, numberOneSongs, youTubeSearch, removedSongs, removeForGood, addToPlaylist, playlists.playlists, keptOutToday.songs) {
            settings.settings.value?.youTubeKey
        },
        imports,
        uploads,
        scope,
    )

    /** New versions of MusicPlayer, from its public GitHub page. */
    val updates = Updates(
        app,
        Updater(app, http, UpdateStore(app)),
        scope,
        playing = { queue.state.value.playing },
        busyWith = {
            when {
                uploads.status.value != null -> "A phone is sending songs"
                songListImporter.importing.value || songListUpdates.status.value.checking -> "The song list is being updated"
                else -> null
            }
        },
        prepare = {
            queue.snapshot()?.let { session.save(it) }
            val version = appVersion(app).orEmpty()
            withContext(Dispatchers.IO) { DataCopy(app, database).make(version) }
        },
    )

    /** New songs from the companion, over the internet. It never holds up an update. */
    val songDownloads: SongDownloads = SongDownloads(
        app,
        http,
        database,
        library,
        SongFolder(app),
        gitHubKey = { SongListUpdates.savedKey(app) },
        tabletName = { settings.settings.filterNotNull().first().tabletName },
        removed = removedSongs.list,
        mayUseInternet = {
            val screenOn = app.getSystemService(PowerManager::class.java).isInteractive
            UpdateRules.hasInternet(screenOn, updates.onScreen, queue.state.value.playing)
        },
        giveWay = { youTube.state.value.playing || uploads.status.value != null || songListUpdates.status.value.checking },
        inUse = { queue.state.value.let { s -> (listOfNotNull(s.current) + s.upNext).mapTo(HashSet()) { it.track.id } } },
        scope = scope,
    )

    private fun songsForReport(): JSONObject? = songDownloads.forReport()

    /** The battery, and a warning when the charger doesn't keep up. */
    val charge = ChargeWatch(app)

    /** Keeps the tablet working while its screen is dark, on the charger. */
    val darkScreen = DarkScreen(app, scope, charge.battery)

    init {
        charge.start()
        darkScreen.start()
        updates.start()
        // Anything that changes what's playing or Up Next is somebody using the app, also from a phone.
        scope.launch { queue.state.collect { updates.touched() } }
        // Only once: from then on the EQ dialog sets it while a fader moves, so a slower save never puts it back.
        scope.launch { sound.globalEq = settings.settings.filterNotNull().first().allSongsEq }
        scope.launch {
            settings.settings.filterNotNull().collect {
                sound.targetLufs = it.loudnessTargetLufs
                sound.ceilingDb = it.limiterCeilingDb
            }
        }
        scope.launch {
            presets.addStartingPresets(session)
            presets.addNorthernSoul(session)
        }
        youTubePlaylists.startDailyCheck()
        handAddedFiles.start()
        songListUpdates.start()
        songDownloads.start()
        scope.launch { uploads.catchUp() }
        // Pasted links don't say how long they are; the video does once it plays.
        scope.launch {
            youTube.state.collect { yt ->
                val current = queue.state.value.current?.takeIf { it.key == yt.key } ?: return@collect
                if (yt.video?.endSec != null || yt.durationSec <= 0) return@collect
                queue.setYouTubeLength(current.key, yt.durationSec)
                recentRequests.updateLength(current.track.id, yt.durationSec)
            }
        }
        // Save where the music is, so the app carries on from there: soon after any change,
        // and every 15 seconds while playing (for how far into the song it is).
        scope.launch {
            queue.state.collectLatest {
                delay(1_000)
                queue.snapshot()?.let { session.save(it) }
            }
        }
        scope.launch {
            while (true) {
                delay(15_000)
                if (queue.state.value.playing) queue.snapshot()?.let { session.save(it) }
            }
        }
    }
}

package io.github.greeeny101.musicplayer.ui

import android.app.Application
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Intent
import android.content.IntentSender
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import io.github.greeeny101.musicplayer.playlists.KeptOutSongs
import io.github.greeeny101.musicplayer.data.PlaylistRepository
import io.github.greeeny101.musicplayer.companion.PlaylistInbox
import io.github.greeeny101.musicplayer.MusicPlayerApplication
import io.github.greeeny101.musicplayer.audio.Equalizer
import io.github.greeeny101.musicplayer.audio.Limiter
import io.github.greeeny101.musicplayer.audio.LoudnessScanner
import io.github.greeeny101.musicplayer.audio.SoundControl
import io.github.greeeny101.musicplayer.data.SavedSettings
import io.github.greeeny101.musicplayer.library.Genres
import io.github.greeeny101.musicplayer.library.LibrarySort
import io.github.greeeny101.musicplayer.library.OnlineLookup
import io.github.greeeny101.musicplayer.library.RemovedForGood
import io.github.greeeny101.musicplayer.library.SongList
import io.github.greeeny101.musicplayer.library.SongListUpdate
import io.github.greeeny101.musicplayer.library.SongMatch
import io.github.greeeny101.musicplayer.model.Decade
import io.github.greeeny101.musicplayer.model.InfoChange
import io.github.greeeny101.musicplayer.model.MixPreset
import io.github.greeeny101.musicplayer.model.MixSettings
import io.github.greeeny101.musicplayer.model.PlaySource
import io.github.greeeny101.musicplayer.model.Playlist
import io.github.greeeny101.musicplayer.model.QueueItem
import io.github.greeeny101.musicplayer.model.SavedSound
import io.github.greeeny101.musicplayer.model.Track
import io.github.greeeny101.musicplayer.model.YouTubeVideo
import io.github.greeeny101.musicplayer.model.formatDb
import io.github.greeeny101.musicplayer.playback.PlaybackService
import io.github.greeeny101.musicplayer.playback.QueueController
import io.github.greeeny101.musicplayer.playlists.Imports
import io.github.greeeny101.musicplayer.playlists.PlaylistRules
import android.provider.OpenableColumns
import androidx.compose.ui.geometry.Rect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import io.github.greeeny101.musicplayer.charts.NumberOneSongs
import io.github.greeeny101.musicplayer.playback.RequestAction
import io.github.greeeny101.musicplayer.screen.Dimming
import io.github.greeeny101.musicplayer.remote.PhoneServer
import io.github.greeeny101.musicplayer.playback.Requests
import io.github.greeeny101.musicplayer.model.youTubeTrack
import io.github.greeeny101.musicplayer.upload.Uploads
import io.github.greeeny101.musicplayer.youtube.GoogleAccount
import io.github.greeeny101.musicplayer.youtube.SignInProblem
import io.github.greeeny101.musicplayer.playlists.AddToPlaylist
import io.github.greeeny101.musicplayer.playlists.SavedVideos
import io.github.greeeny101.musicplayer.youtube.YouTubeAccount
import io.github.greeeny101.musicplayer.youtube.YouTubeApi
import io.github.greeeny101.musicplayer.youtube.YouTubePlaylistImport
import io.github.greeeny101.musicplayer.youtube.TabletMatch
import io.github.greeeny101.musicplayer.youtube.YouTubeText
import io.github.greeeny101.musicplayer.youtube.YouTubeLinks
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import java.time.LocalDate
import kotlin.math.roundToInt

/** [playlistId]: the playlist it's about, whose row is marked meanwhile. */
data class PinRequest(val reason: String, val playlistId: String? = null, val onUnlocked: () -> Unit)

/** A YouTube video was chosen whose song is already on the tablet: staff choose which to play. */
data class TabletOffer(
    val video: Track,
    val tabletCopy: Track,
    val action: RequestAction,
    /** How to say what was done, when a song removed for good was put back first. */
    val say: (String) -> String = { it },
)

/** A message at the bottom of the screen, with "Open in YouTube" for [video] or Undo for songs just removed for good
 * ([undo]) or a playlist just deleted ([undoDelete], with [undo] if its songs were removed too). */
data class Message(
    val text: String,
    val video: YouTubeVideo? = null,
    val undo: Long? = null,
    val undoDelete: PlaylistRepository.Deleted? = null,
)

/** Deleting a kept-out playlist would let [songs] into Everything: keep it, delete it, or remove them for good too? */
class KeptOutDelete(val playlistId: String, val name: String, val songs: KeptOutSongs)

/** Only songs removed for good were asked for: play this once anyway, or put them back? [text] says which and when. */
class RemovedAsk(
    val text: String,
    val entries: List<RemovedForGood.Entry>,
    /** Carries on with what was asked; it's given how to say what was done. */
    val goOn: (say: (String) -> String) -> Unit,
)

/** Add to playlist, waiting for a playlist to be chosen: tablet songs by [ids], or one [video] with the names to check. */
class PlaylistAsk(val ids: List<String>, val video: Track? = null, val names: SavedVideos.Names? = null, val fromLibrary: Boolean = false)

/** A row of the Removed for good list: the tablet's copies of the song, and whether it would play from YouTube. */
data class RemovedRow(val entry: RemovedForGood.Entry, val copies: List<Track>, val onYouTube: Boolean)

/**
 * The Settings screen's values. Saved: no-repeat hours (phase 3), loudness target and limiter ceiling
 * (phase 4), the tablet's name (step 9d). The YouTube key has its own calls (saveYouTubeKey…).
 */
data class SettingsState(
    val loudnessTargetLufs: Float = -14f,
    val limiterCeilingDb: Float = -1f,
    val noRepeatHours: Int = SavedSettings.DEFAULT_NO_REPEAT_HOURS,
    /** Which tablet this is, in the owner's song list app: its playlists are sent under this name (step 9d). */
    val deviceName: String = SavedSettings.DEFAULT_TABLET_NAME,
    /** Number one on a date also shows the weeks either side (decided 2026-12-23: off at first). */
    val numberOneNeighbours: Boolean = false,
    /** How much of the normal light is left while nobody touches the screen; [Dimming.OFF] for no dimming. */
    val dimPercent: Int = Dimming.DEFAULT,
)

/** What the Phone link dialog shows: [address] without the code, [link] (for the QR code) with it. */
data class PhonePage(val address: String?, val link: String?)

/** What happened when the number one of chart [week] was chosen: shown on its row, since the dialog covers the usual message. */
data class NumberOneNote(val week: LocalDate, val text: String, val ok: Boolean)

/** Android's "Allow MusicPlayer to delete these songs?" request, waiting for the screen to show it. */
data class DeleteRequest(val ids: Set<String>, val intentSender: IntentSender)

/**
 * What the screens show and do: the library, playback, Up Next, the mix and presets, playlists, hiding, song info
 * (with the owner's song list and the online lookup), deleting and the owner PIN (see [QueueController] and the
 * repositories in AppContainer); the sound: auto-level, this-song volume, EQ, limiter and remembered sounds; YouTube
 * (links, search, the video, recent requests); and the phone link.
 */
class AppViewModel(app: Application) : AndroidViewModel(app) {

    private val container = (app as MusicPlayerApplication).container
    private val queue = container.queue

    // Navigation and appearance
    var screen by mutableStateOf(Screen.NOW_PLAYING)
        private set
    private var saved by mutableStateOf<SavedSettings?>(null)
    val darkTheme: Boolean get() = saved?.darkTheme ?: true

    /** Until the songs are read and the music is back where it left off. */
    val loading: Boolean get() = !libraryLoaded || !qs.restored

    /** The first screen can be drawn: the theme is known and the music is back where it left off. */
    val readyToShow: Boolean get() = saved != null && !loading
    val pinIsDefault: Boolean get() = saved?.pinIsDefault ?: false

    // Owner PIN
    var isUnlocked by mutableStateOf(false)
        private set
    private var unlockedUntil = 0L
    var pinRequest by mutableStateOf<PinRequest?>(null)
        private set

    // Library
    var hasMusicPermission by mutableStateOf(container.library.hasPermission())
        private set
    val musicPermission: String get() = container.library.permission
    var library by mutableStateOf<List<Track>>(emptyList())
        private set
    var libraryLoaded by mutableStateOf(false)
        private set
    var scanning by mutableStateOf(false)
        private set
    var genres by mutableStateOf<List<String>>(emptyList())
        private set
    var selection by mutableStateOf<Set<String>>(emptySet())
        private set

    // Songs removed for good (decided 2026-12-23): they leave the Library's lists and never play by themselves.
    private var removed by mutableStateOf(container.removedSongs.now)
    private var withoutRemoved by mutableStateOf<List<Track>?>(null)

    /** The songs the Library shows: all of [library] but the ones removed for good. */
    val listedSongs: List<Track> get() = withoutRemoved ?: library

    /** Tablet songs kept out of Everything today, by id: the Library shows them only in a search (decided 2026-12-28). */
    var keptOutSongs by mutableStateOf<Set<String>>(emptySet())
        private set

    /** The Removed for good list, newest first. */
    var removedRows by mutableStateOf<List<RemovedRow>>(emptyList())
        private set

    fun isRemoved(track: Track): Boolean = removed.matches(track)

    /** "Removed for good: play it anyway?", waiting for an answer. */
    var removedAsk by mutableStateOf<RemovedAsk?>(null)
        private set

    /** "Delete Christmas? Its songs could come up in Everything", waiting for an answer. */
    var keptOutDelete by mutableStateOf<KeptOutDelete?>(null)
        private set
    var pendingDelete by mutableStateOf<DeleteRequest?>(null)
        private set

    // Song info from outside the files
    var lookupStatus by mutableStateOf(OnlineLookup.Status())
        private set
    var songListSize by mutableIntStateOf(0)
        private set
    var importingSongList by mutableStateOf(false)
        private set

    /** When the song list was last imported, by hand or by itself from GitHub, and what that changed (step 9c). */
    var songListUpdate by mutableStateOf<SongListUpdate?>(null)
        private set
    var songListStatus by mutableStateOf(container.songListUpdates.status.value)
        private set

    /** New songs over the internet. */
    var songDownloads by mutableStateOf(container.songDownloads.status.value)
        private set

    /** New versions of MusicPlayer: what's waiting and how it went. */
    var updateStatus by mutableStateOf(container.updates.status.value)
        private set

    /** The tablet's battery, and whether it's going down although it's plugged in. */
    var battery by mutableStateOf(container.charge.battery.value)
        private set
    var batteryLosing by mutableStateOf(container.charge.losing.value)
        private set

    /** What to do about [batteryLosing]. */
    var batteryShown by mutableStateOf(false)

    /** The screen shows how dim it will be, for a moment after the owner moves the slider. */
    var dimPreview by mutableStateOf(false)
        private set
    private var dimPreviewJob: Job? = null

    /** The "A new version is ready" dialog. */
    var updateShown by mutableStateOf(false)
        private set

    /** When each playlist was last sent for the song list (step 9d), by its id. */
    var playlistsSentAt by mutableStateOf<Map<String, Long>>(emptyMap())
        private set

    /** When the songs added by hand were last sent to the companion, and how many. */
    var handAddedSent by mutableStateOf<PlaylistInbox.HandAddedSent?>(null)
        private set

    // Playlists
    /** The playlists staff see. The song list isn't one of them: it only feeds Everything (decided 2026-12-24). */
    var playlists by mutableStateOf<List<Playlist>>(emptyList())
        private set

    // Playback, Up Next and mix: all held by the QueueController, so they survive the screen closing.
    private var qs by mutableStateOf(queue.state.value)
    val current: QueueItem? get() = qs.current
    val isPlaying: Boolean get() = qs.playing
    val upNext: List<QueueItem> get() = qs.upNext
    val source: PlaySource get() = qs.source
    val mix: MixSettings get() = qs.mix
    val volume: Float get() = qs.volume
    val songTrimDb: Int get() = qs.trimDb

    /** No internet: the mix plays tablet songs only (shown beside Up Next). */
    val offline: Boolean get() = qs.offline

    /** Whether there's a song list, so Everything means the song list plus the tablet's other songs. */
    var hasSongList by mutableStateOf(false)
        private set

    /** How many songs Everything has, for the Source dialog (worked out when it opens). */
    fun everythingSize(): Int = queue.everythingSize()
    var positionSec by mutableIntStateOf(0)
        private set

    // Presets
    var presets by mutableStateOf<List<MixPreset>>(emptyList())
        private set
    val presetName: String? get() = qs.presetName
    val presetEdited: Boolean get() = qs.presetEdited

    // Sound
    val eqBands: List<Float> get() = qs.eqBands

    /** Set while a fader moves, ahead of the saved setting catching up. */
    private var allSongsEqChanged by mutableStateOf<List<Float>?>(null)

    /** The All-songs EQ: under every tablet song's own EQ. Changing it needs the owner PIN. */
    val allSongsEq: List<Float> get() = allSongsEqChanged ?: saved?.allSongsEq ?: SoundControl.FLAT

    /** For the dot on the deck's EQ button. */
    val allSongsEqOn: Boolean get() = allSongsEq.any { it != 0f }

    /** The EQ dialog shows the All-songs EQ (only while unlocked) instead of this song's. */
    var editingAllSongsEq by mutableStateOf(false)
        private set

    /** The faders the EQ dialog shows: this song's own, or the All-songs EQ. */
    val shownEq: List<Float> get() = if (editingAllSongsEq) allSongsEq else eqBands

    /** The song playing has a remembered sound, and it's what's playing now (the SAVED SOUND tag). */
    val usingRememberedSound: Boolean
        get() = current?.track?.savedSound?.let { it == SavedSound(songTrimDb, eqBands) } ?: false
    val hasSavedSound: Boolean get() = current?.track?.savedSound != null

    /** The limiter is turning peaks down right now (the "Limiter on" light glows). */
    var limiterWorking by mutableStateOf(false)
        private set
    var loudnessProgress by mutableStateOf(LoudnessScanner.Progress())
        private set
    private var measuringId by mutableStateOf<String?>(null)

    // YouTube
    var youTubeQuery by mutableStateOf("")
        private set

    /** Search results; cleared when the search box changes. */
    var youTubeResults by mutableStateOf<List<Track>>(emptyList())
        private set
    var searching by mutableStateOf(false)
        private set
    private var searchJob: Job? = null

    /** The Phone link dialog (phase 5c). */
    var phoneLinkShown by mutableStateOf(false)
        private set

    /** It was opened with Upload songs (phase 7), so it says how to send songs. */
    var phoneLinkForUpload by mutableStateOf(false)
        private set
    var phonePage by mutableStateOf<PhonePage?>(null)
        private set
    var phoneServerStatus by mutableStateOf(PhoneServer.Status.STOPPED)
        private set

    /** About how many searches are left today (Google's day ends at midnight Pacific time). */
    var searchesLeft by mutableIntStateOf(container.youTubeSearch.left.value)
        private set
    var testingKey by mutableStateOf(false)
        private set

    /** A YouTube key has been entered in Settings. */
    val hasYouTubeKey: Boolean get() = !saved?.youTubeKey.isNullOrBlank()

    /** The key's last 4 characters, enough to tell keys apart without showing it. */
    val youTubeKeyEnding: String? get() = saved?.youTubeKey?.takeLast(4)

    // The bar owner's Google account, for Private YouTube playlists (step 6e)
    var googleAccount by mutableStateOf(YouTubeAccount())
        private set

    /** Signing in or out: Settings shows it's busy. */
    var googleBusy by mutableStateOf(false)
        private set

    /** Why the last sign-in didn't work, shown in Settings until the next try. */
    var signInProblem by mutableStateOf<String?>(null)
        private set

    /** Google's own sign-in screens, to be shown now. */
    var pendingSignIn by mutableStateOf<PendingIntent?>(null)
        private set

    /** The signed-in account's own playlists, for Import YouTube link; null while they're being read. */
    var ownPlaylists by mutableStateOf<YouTubePlaylistImport.Own?>(null)
        private set
    private var ownPlaylistsJob: Job? = null

    /** The link in the search box, once checked; null while checking or when there's no link. */
    var linkCheck by mutableStateOf<YouTubeApi.LinkCheck?>(null)
        private set
    private var linkJob: Job? = null
    var recentRequests by mutableStateOf<List<Track>>(emptyList())
        private set
    private var youTubeState by mutableStateOf(container.youTube.state.value)

    /** A YouTube player should exist: a YouTube song is playing or next. */
    val youTubeNeeded: Boolean get() = youTubeState.needed

    /** The song playing is a YouTube one, so its video is shown. */
    val youTubeShowing: Boolean get() = current?.track?.isYouTube == true

    /** The song's length; YouTube songs from a pasted link only know theirs once the video has loaded. */
    val currentDurationSec: Int
        get() = current?.track?.let { if (it.isYouTube && youTubeState.durationSec > 0) youTubeState.durationSec else it.durationSec } ?: 0

    /** Asking whether to play the tablet's copy instead of a YouTube video. */
    var tabletOffer by mutableStateOf<TabletOffer?>(null)
        private set
    private var tabletMatch: Pair<List<Track>, TabletMatch>? = null

    /** The floating video's corner on other screens: 0 top-left, 1 top-right, 2 bottom-left, 3 bottom-right. */
    var videoCorner by mutableIntStateOf(3)
        private set

    /** MusicPlayer is in the small window over other apps, which has room for the video or song only. */
    var inFloatingWindow by mutableStateOf(false)

    /** Where the video is on the screen, in pixels, while one is shown. */
    var videoBounds by mutableStateOf<Rect?>(null)

    val youTubePlayerListener get() = container.youTube.playerListener

    // Settings
    private var editedSettings by mutableStateOf(SettingsState())
    val settings: SettingsState
        get() = editedSettings.copy(
            noRepeatHours = saved?.noRepeatHours ?: SavedSettings.DEFAULT_NO_REPEAT_HOURS,
            loudnessTargetLufs = saved?.loudnessTargetLufs ?: SoundControl.DEFAULT_TARGET_LUFS,
            limiterCeilingDb = saved?.limiterCeilingDb ?: Limiter.DEFAULT_CEILING_DB,
            numberOneNeighbours = saved?.numberOneNeighbours ?: false,
            dimPercent = saved?.dimPercent ?: Dimming.DEFAULT,
        )

    /** Songs arriving from a phone now (phase 7). */
    var upload by mutableStateOf<Uploads.Status?>(null)
        private set

    /** The one-off message for the snackbar, with its button if it has one. */
    var shownMessage by mutableStateOf<Message?>(null)
        private set

    /** A message with no button. */
    private var message: String?
        get() = shownMessage?.text
        set(text) {
            shownMessage = text?.let { Message(it) }
        }

    /** Keeps the playback service running while the app is open (Android starts it when this connects). */
    private val serviceConnection = MediaController.Builder(
        app,
        SessionToken(app, ComponentName(app, PlaybackService::class.java)),
    ).buildAsync()

    init {
        viewModelScope.launch { queue.state.collect { qs = it } }
        viewModelScope.launch { container.loudness.progress.collect { loudnessProgress = it } }
        viewModelScope.launch { container.loudness.measuring.collect { measuringId = it } }
        viewModelScope.launch {
            while (true) {
                limiterWorking = container.sound.takeLimiting()
                delay(100)
            }
        }
        viewModelScope.launch {
            queue.messages.collect { shownMessage = Message(it.text, it.video, it.undo) }
        }
        viewModelScope.launch { container.youTube.state.collect { youTubeState = it } }
        viewModelScope.launch { container.recentRequests.recent.collect { recentRequests = it } }
        viewModelScope.launch { container.youTubeSearch.left.collect { searchesLeft = it } }
        viewModelScope.launch { container.phoneServer.status.collect { phoneServerStatus = it } }
        viewModelScope.launch { container.imports.phoneNews.collect { message = it } }
        viewModelScope.launch { container.uploads.news.collect { message = it } }
        viewModelScope.launch { container.uploads.status.collect { upload = it } }
        viewModelScope.launch { videoCorner = container.session.videoCorner() }
        viewModelScope.launch {
            container.library.songs.collect { songs ->
                library = songs.orEmpty()
                libraryLoaded = songs != null
                // The combiner's 19 (songs from the song list may only be in playlists), then any old hand-set name.
                genres = Genres.ordered(library.mapNotNull { it.effectiveGenre })
            }
        }
        viewModelScope.launch {
            container.removedSongs.list.collect { if (it != null) removed = it }
        }
        // Worked out off the main thread: it looks through the whole library and every playlist's videos.
        viewModelScope.launch {
            combine(container.library.songs, container.removedSongs.list, container.playlists.playlists) { songs, gone, lists ->
                if (songs == null || gone == null) null else if (gone.isEmpty) songs to emptyList() else splitRemoved(songs, gone, lists)
            }.flowOn(Dispatchers.Default).collect { split ->
                val (listed, rows) = split ?: return@collect
                withoutRemoved = listed
                removedRows = rows
                // A phone may have removed a song that's ticked here.
                if (selection.isNotEmpty() && rows.isNotEmpty()) {
                    val gone = rows.flatMapTo(HashSet()) { r -> r.copies.map { it.id } }
                    if (selection.any { it in gone }) selection = selection - gone
                }
            }
        }
        viewModelScope.launch { container.keptOutToday.songs.collect { keptOutSongs = it } }
        viewModelScope.launch { container.library.scanning.collect { scanning = it } }
        viewModelScope.launch { container.settings.settings.collect { saved = it } }
        // Once: from then on the box in Settings has what's typed, so a slower save never puts letters back.
        viewModelScope.launch {
            val name = container.settings.settings.filterNotNull().first().tabletName
            editedSettings = editedSettings.copy(deviceName = name)
        }
        viewModelScope.launch {
            container.playlists.playlists.collect { all ->
                playlists = all.filterNot { it.isSongList }
                hasSongList = playlists.size < all.size
            }
        }
        viewModelScope.launch { container.playlists.notices.collect { message = it } }
        viewModelScope.launch { container.presets.presets.collect { presets = it } }
        viewModelScope.launch { container.lookup.status.collect { lookupStatus = it } }
        viewModelScope.launch { container.library.songListSize.collect { songListSize = it } }
        viewModelScope.launch { container.songListImporter.importing.collect { importingSongList = it } }
        viewModelScope.launch { container.songListImporter.last.collect { songListUpdate = it } }
        viewModelScope.launch { container.songListUpdates.status.collect { songListStatus = it } }
        viewModelScope.launch { container.songDownloads.status.collect { songDownloads = it } }
        viewModelScope.launch { container.updates.status.collect { updateStatus = it } }
        viewModelScope.launch { container.charge.battery.collect { battery = it } }
        viewModelScope.launch { container.charge.losing.collect { batteryLosing = it } }
        viewModelScope.launch { container.playlistInbox.sentAt.collect { playlistsSentAt = it } }
        viewModelScope.launch { container.playlistInbox.handAddedSent.collect { handAddedSent = it } }
        viewModelScope.launch { container.google.account.filterNotNull().collect { googleAccount = it } }
        viewModelScope.launch {
            while (true) {
                positionSec = (queue.positionMs() / 1000).toInt()
                if (isUnlocked && System.currentTimeMillis() > unlockedUntil) {
                    isUnlocked = false
                    editingAllSongsEq = false
                    if (screen == Screen.SETTINGS) screen = Screen.NOW_PLAYING
                }
                delay(500)
            }
        }
        refreshPermission()
    }

    override fun onCleared() {
        MediaController.releaseFuture(serviceConnection)
    }

    // ---------------------------------------------------------------- navigation

    fun open(target: Screen) {
        if (target == Screen.PLAYLISTS) openedPlaylistId = null
        if (target == Screen.SETTINGS) requirePin("Open settings") { screen = Screen.SETTINGS } else screen = target
    }

    fun back() {
        when {
            screen == Screen.PLAYLISTS && openedPlaylistId != null -> openedPlaylistId = null
            screen == Screen.FIX_INFO || screen == Screen.REMOVED -> screen = Screen.LIBRARY
            else -> screen = Screen.NOW_PLAYING
        }
    }

    // ---------------------------------------------------------------- library sorting

    /** Shown straight away when a heading is tapped, before the saved setting catches up. */
    private var sortTapped by mutableStateOf<LibrarySort?>(null)

    /** How the Library's songs are sorted; remembered after the app closes. */
    val librarySort: LibrarySort get() = sortTapped ?: LibrarySort.decode(saved?.librarySort)

    fun tapSortHeading(column: LibrarySort.Column) {
        val next = librarySort.tap(column)
        sortTapped = next
        viewModelScope.launch { container.settings.setLibrarySort(next.encode()) }
    }

    fun changeTheme(dark: Boolean) {
        viewModelScope.launch { container.settings.setDarkTheme(dark) }
    }

    fun announce(text: String) {
        message = text
    }

    fun consumeMessage() {
        shownMessage = null
    }

    // ---------------------------------------------------------------- permission and scanning

    /** Checked when the app opens and whenever it comes back to the front (the owner may have changed it in Settings). */
    fun refreshPermission() {
        hasMusicPermission = container.library.hasPermission()
        if (hasMusicPermission) {
            container.library.start()
            container.lookup.start()
            container.loudness.start()
        }
    }

    fun rescan() {
        container.library.rescan()
        message = "Looking for new songs…"
    }

    // ---------------------------------------------------------------- owner PIN

    /** Runs [action] straight away if unlocked, otherwise after the owner types the PIN. */
    fun requirePin(reason: String, playlistId: String? = null, action: () -> Unit) {
        if (isUnlocked) action() else pinRequest = PinRequest(reason, playlistId, action)
    }

    /** Returns false if the PIN is wrong. */
    fun submitPin(pin: String): Boolean {
        val request = pinRequest ?: return false
        if (saved?.pinMatches(pin) != true) return false
        unlockedUntil = System.currentTimeMillis() + UNLOCK_MILLIS
        isUnlocked = true
        pinRequest = null
        request.onUnlocked()
        return true
    }

    fun cancelPin() {
        pinRequest = null
    }

    fun lockNow() {
        unlockedUntil = 0
        isUnlocked = false
        editingAllSongsEq = false
        if (screen == Screen.SETTINGS) screen = Screen.NOW_PLAYING
        message = "Locked"
    }

    fun changePin(pin: String) {
        viewModelScope.launch {
            container.settings.setPin(pin)
            message = "Owner PIN changed"
        }
    }

    // ---------------------------------------------------------------- playback

    fun togglePlay() = queue.togglePlay()

    fun skipNext() = queue.next()

    fun skipPrevious() = queue.previous()

    fun seek(sec: Int) {
        positionSec = sec
        queue.seekTo(sec * 1000L)
    }

    fun removeFromUpNext(key: Long) = queue.remove(key)

    /** A song dragged to a new place in Up Next; false if it had already left Up Next. */
    fun moveInUpNext(key: Long, toIndex: Int): Boolean = queue.move(key, toIndex)

    /** A song tapped in Up Next › Play now: it plays, and the songs above it stay in Up Next. */
    fun playFromUpNext(key: Long) {
        val song = upNext.find { it.key == key }?.track
        message = if (song != null && queue.playFromUpNext(key)) queue.whyWaiting(song) ?: "Playing ${song.title} now" else "That song isn't in Up Next any more"
    }

    /** Up Next › Play next: the song moves to the top (and becomes a request, as when it's dragged). */
    fun playNextFromUpNext(key: Long) {
        val title = upNext.find { it.key == key }?.track?.title
        message = if (title != null && queue.move(key, 0)) "$title will play next" else "That song isn't in Up Next any more"
    }

    fun reshuffle() {
        val playing = source
        message = when (queue.reshuffle()) {
            QueueController.Reshuffled.DONE -> "Up next reshuffled"
            QueueController.Reshuffled.NOW_SHUFFLED -> "Up next reshuffled: ${sourceName(playing)} now plays shuffled, not in order"
            QueueController.Reshuffled.ALL_REQUESTS -> "Nothing to reshuffle: every song in Up Next is a request"
        }
    }

    fun chooseSource(newSource: PlaySource, announce: Boolean = true) {
        applyTicks?.cancel()
        tickedSource = null
        queue.setSource(newSource)
        if (announce) message = "Playing from ${sourceName(newSource)}"
    }

    /**
     * Ticks or unticks one playlist in the Now Playing source menu. Unticking the last one goes back to
     * everything. No message, because the menu is still open and Up Next shows the change.
     */
    fun toggleSourcePlaylist(id: String) {
        val current = shownSource as? PlaySource.FromPlaylists
        val ids = current?.playlistIds.orEmpty().let { if (id in it) it - id else it + id }
        // Always shuffled: the dialog has no "in order", so a playlist's Play button mustn't stick (2026-12-21).
        val next = if (ids.isEmpty()) PlaySource.Everything else PlaySource.FromPlaylists(ids, shuffle = true)
        // The tick shows straight away; Up Next is rebuilt just after, once for several quick taps.
        tickedSource = next
        applyTicks?.cancel()
        applyTicks = viewModelScope.launch {
            delay(TICK_DELAY_MS)
            queue.setSource(next)
            tickedSource = null
        }
    }

    /** The source as ticked in the Source dialog, which may be a moment ahead of Up Next. */
    val shownSource: PlaySource get() = tickedSource ?: source

    private var tickedSource by mutableStateOf<PlaySource?>(null)
    private var applyTicks: Job? = null

    fun isSourcePlaylist(id: String): Boolean = (shownSource as? PlaySource.FromPlaylists)?.playlistIds?.contains(id) == true

    /** "everything", "Friday night" or "2 playlists: Friday night, Soul & Motown" (count first, in case the names get cut off). */
    fun sourceName(s: PlaySource = source): String = when (s) {
        PlaySource.Everything -> "everything"
        is PlaySource.FromPlaylists -> {
            val names = s.playlistIds.map(::playlistName)
            if (names.size == 1) names.single() else "${names.size} playlists: " + names.joinToString(", ")
        }
    }

    /** Playlist [id] stops waiting for the songs a phone never sent (phase 7). */
    fun stopWaitingForPhone(id: String) {
        viewModelScope.launch { container.uploads.leave(id) }
    }

    fun playPlaylist(id: String, shuffle: Boolean) {
        chooseSource(PlaySource.FromPlaylists(listOf(id), shuffle))
        queue.next(play = true)
        screen = Screen.NOW_PLAYING
    }

    fun playlistName(id: String): String = playlists.find { it.id == id }?.name ?: "playlist"

    // ---------------------------------------------------------------- requests

    fun playNow(track: Track) = playNow(listOf(track))

    /**
     * The first song plays straight away; the others follow it, ahead of everything else in Up Next.
     * Songs already in Up Next move up rather than being added twice.
     */
    fun playNow(tracks: List<Track>) = askIfRemoved(tracks) { songs, say -> startNow(songs, say) }

    private fun startNow(tracks: List<Track>, say: (String) -> String) {
        if (tracks.isEmpty()) return
        val first = tracks.first()
        val alreadyPlaying = qs.playing && qs.current?.track?.id == first.id
        queue.playNow(tracks)
        message = say(
            queue.whyWaiting(first) ?: when {
                tracks.size > 1 -> "Playing ${first.title} now, ${tracks.size - 1} more up next"
                alreadyPlaying -> "${first.title} is already playing"
                else -> "Playing ${first.title} now"
            },
        )
    }

    fun playNext(track: Track) = queueTracks(listOf(track), next = true)

    fun addToQueue(track: Track) = queueTracks(listOf(track), next = false)

    fun queueTracks(tracks: List<Track>, next: Boolean) = askIfRemoved(tracks) { songs, say -> queueNow(songs, next, say) }

    private fun queueNow(tracks: List<Track>, next: Boolean, say: (String) -> String) {
        if (tracks.isEmpty()) return
        message = say(requestMessage(tracks, queue.queue(tracks, next), next))
    }

    private fun requestMessage(tracks: List<Track>, r: Requests.Outcome, next: Boolean): String =
        Requests.describe(tracks.map { it.title }, r, next, qs.playing)

    // ---------------------------------------------------------------- removed for good

    /** Takes songs out for good, with no question first: Undo follows (decided 2026-12-23). One that's playing is skipped. */
    fun removeForGood(tracks: List<Track>) {
        if (tracks.isEmpty()) return
        viewModelScope.launch {
            val done = container.removeForGood.remove(tracks)
            selection = selection - tracks.mapTo(HashSet()) { it.id }
            shownMessage = Message(done.text, undo = done.token)
        }
    }

    /** The Undo button on [undone]. */
    fun undo(undone: Message) {
        viewModelScope.launch {
            // The playlist first: it keeps the songs out of Everything again before they're put back.
            undone.undoDelete?.let { container.playlists.putBack(it) }
            val songsSaid = undone.undo?.let { container.removeForGood.undo(it) }
            message = if (undone.undoDelete != null) "The playlist is back" else songsSaid
        }
    }

    /** "Put back" on the Removed for good list. */
    fun putBack(entry: RemovedForGood.Entry) {
        viewModelScope.launch { container.removedSongs.putBack(listOf(entry)) }
        message = "${entry.title} is back"
    }

    /** "Put back" on a song of an opened playlist: takes everything it's listed as off the list. */
    fun putBack(track: Track) {
        val entries = container.removedSongs.now.entriesFor(track)
        viewModelScope.launch { container.removedSongs.putBack(entries) }
        message = "${track.title} is back"
    }

    /**
     * Every request comes through here. With no song removed for good among [tracks], [goOn] runs straight away.
     * If they all are, staff are asked first; if only some are, those are left out and the message says so.
     */
    private fun askIfRemoved(tracks: List<Track>, goOn: (List<Track>, say: (String) -> String) -> Unit) {
        val list = container.removedSongs.now
        val (gone, others) = tracks.partition(list::matches)
        when {
            gone.isEmpty() -> goOn(tracks) { it }
            others.isNotEmpty() -> goOn(others) { "$it. ${songs(gone.size)} removed for good left out" }
            else -> {
                val entries = gone.flatMap(list::entriesFor).distinct()
                removedAsk = RemovedAsk(RemovedForGood.describe(entries), entries) { say -> goOn(tracks, say) }
            }
        }
    }

    /** "Play once anyway" (the song stays on the list), or with [putBack] it comes off the list first. */
    fun answerRemovedAsk(putBack: Boolean) {
        val ask = removedAsk ?: return
        removedAsk = null
        if (!putBack) return ask.goOn { it }
        viewModelScope.launch {
            container.removedSongs.putBack(ask.entries)
            ask.goOn { "Put back. $it" }
        }
    }

    fun dismissRemovedAsk() {
        removedAsk = null
    }

    // ---------------------------------------------------------------- mix

    fun setFader(decade: Decade, percent: Int) {
        val snapped = ((percent / 5f).roundToInt() * 5).coerceIn(0, 100)
        if (mix.faders[decade] == snapped) return
        changeMix(mix.copy(faders = mix.faders + (decade to snapped)))
    }

    fun toggleGenre(genre: String) {
        val skipped = mix.skippedGenres
        changeMix(mix.copy(skippedGenres = if (genre in skipped) skipped - genre else skipped + genre))
    }

    fun playAllGenres() {
        if (mix.skippedGenres.isEmpty()) return
        changeMix(mix.copy(skippedGenres = emptySet()))
    }

    /** For a night of one style: skip them all, then tap the ones to play. */
    fun skipAllGenres() = changeMix(mix.copy(skippedGenres = mix.skippedGenres + genres))

    private fun changeMix(newMix: MixSettings) {
        val preset = presets.find { it.name == presetName }
        queue.setMix(newMix, presetName, edited = preset == null || preset.mix != newMix)
    }

    fun applyPreset(preset: MixPreset) {
        queue.setMix(preset.mix, preset.name, edited = false)
        message = "Mix: ${preset.name}"
    }

    /** Anyone can save a new preset; replacing one that exists needs the owner PIN (decided 2026-12-18). */
    fun savePreset(name: String) {
        val clean = name.trim()
        if (clean.isEmpty()) return
        val save = {
            val preset = MixPreset(clean, mix)
            viewModelScope.launch { container.presets.save(preset) }
            queue.setMix(mix, clean, edited = false)
            message = "Saved preset \"$clean\""
        }
        if (presetExists(clean)) {
            requirePin("Replace the preset \"$clean\"") { save() }
        } else {
            save()
        }
    }

    fun presetExists(name: String): Boolean = presets.any { it.name == name.trim() }

    fun deletePreset(name: String) = requirePin("Delete the preset \"$name\"") {
        viewModelScope.launch { container.presets.delete(name) }
        if (presetName == name) queue.setMix(mix, null, edited = false)
        message = "Deleted preset \"$name\""
    }

    // ---------------------------------------------------------------- sound

    fun changeVolume(value: Float) = queue.setVolume(value)

    fun nudgeTrim(deltaDb: Int) = queue.setTrim(songTrimDb + deltaDb)

    /** The most "this song" goes up: YouTube's player can't go past its normal volume. */
    val maxTrimDb: Int get() = if (youTubeShowing) 0 else QueueController.MAX_TRIM_DB

    fun setTrim(db: Int) = queue.setTrim(db)

    /** The EQ dialog's This song / All songs switch: All songs asks for the owner PIN first. */
    fun chooseEqSide(allSongs: Boolean) {
        if (!allSongs) editingAllSongsEq = false
        else requirePin("Change the EQ for all songs") { editingAllSongsEq = true }
    }

    /** A fader on the side the EQ dialog shows. */
    fun setEqBand(index: Int, db: Float) {
        val snapped = ((db * 2).roundToInt() / 2f).coerceIn(-Equalizer.MAX_DB, Equalizer.MAX_DB)
        if (editingAllSongsEq) {
            if (snapped != allSongsEq[index]) changeAllSongsEq(allSongsEq.toMutableList().also { it[index] = snapped })
        } else if (snapped != eqBands[index]) {
            queue.setEqBand(index, snapped)
        }
    }

    /** A quick preset, on the side the EQ dialog shows. */
    fun applyEqPreset(values: List<Float>) = if (editingAllSongsEq) changeAllSongsEq(values) else queue.setEq(values)

    /** Heard at once (the sound chain reads it for every song), then saved. Only while unlocked. */
    private fun changeAllSongsEq(bands: List<Float>) {
        if (!isUnlocked) {
            editingAllSongsEq = false
            return
        }
        allSongsEqChanged = bands
        container.sound.globalEq = bands
        viewModelScope.launch { container.settings.setAllSongsEq(bands) }
    }

    /** Next time this song plays, it starts with this volume and EQ. Anyone can do it (decided 2026-12-19). */
    fun rememberSoundForSong() {
        val track = current?.track?.takeUnless { it.isYouTube } ?: return
        val sound = SavedSound(songTrimDb, eqBands)
        viewModelScope.launch { container.library.setSavedSound(track.id, sound) }
        message = "\"${track.title}\" will always start with this volume and EQ"
    }

    /** Forgets the remembered sound and puts this song back to normal straight away. */
    fun forgetSoundForSong() {
        val track = current?.track ?: return
        viewModelScope.launch { container.library.setSavedSound(track.id, null) }
        queue.resetSound()
        message = "\"${track.title}\" is back to its normal sound"
    }

    /** What auto-level is doing to the song playing, for the This song panel. */
    val autoLevelText: String
        get() {
            val track = current?.track ?: return ""
            val lufs = track.loudnessLufs
            return when {
                lufs != null -> {
                    val db = SoundControl.levelDb(lufs, settings.loudnessTargetLufs)
                    val capped = db >= SoundControl.MAX_BOOST_DB
                    "Auto-level: ${formatDb(db)} dB" + if (capped) " (the most it turns up)" else ""
                }
                track.loudnessMeasured -> "Auto-level: off (this song couldn't be measured)"
                measuringId == track.id -> "Auto-level: measuring this song…"
                else -> "Auto-level: not measured yet"
            }
        }

    // ---------------------------------------------------------------- library

    fun toggleSelected(id: String) {
        selection = if (id in selection) selection - id else selection + id
    }

    fun selectAll(ids: Collection<String>) {
        selection = selection + ids
    }

    fun clearSelection() {
        selection = emptySet()
    }

    fun setHidden(ids: Set<String>, hidden: Boolean) {
        viewModelScope.launch { container.library.setHidden(ids, hidden) }
        val what = songs(ids.size)
        message = if (hidden) "$what hidden from the mix" else "$what back in the mix"
    }

    /** Owner PIN first, then Android's own "Allow deleting?" question. */
    fun deleteSongs(ids: Set<String>) = requirePin("Delete ${songs(ids.size)} from this tablet") {
        val sender = container.library.deleteRequest(ids)
        if (sender == null) message = "Deleting songs needs Android 11 or newer" else pendingDelete = DeleteRequest(ids, sender)
    }

    fun onDeleteAnswered(deleted: Boolean) {
        val request = pendingDelete ?: return
        pendingDelete = null
        if (!deleted) {
            message = "Nothing was deleted"
            return
        }
        val ids = request.ids
        selection = selection - ids
        viewModelScope.launch {
            container.playlists.forgetSongs(ids)
            container.library.forgetDeleted(ids)
        }
        message = "Deleted ${songs(ids.size)}"
    }

    /** Null leaves that field as it is. */
    fun setInfo(ids: Set<String>, decade: Decade?, genre: String?, announce: Boolean = true) =
        changeInfo(ids, decade?.let { InfoChange(it) }, genre?.let { InfoChange(it) }, announce)

    /** Like [setInfo], and an [InfoChange] with no value goes back to "Automatic". */
    fun changeInfo(ids: Set<String>, decade: InfoChange<Decade>?, genre: InfoChange<String>?, announce: Boolean = true) {
        viewModelScope.launch { container.library.setInfo(ids, decade, genre) }
        if (announce) message = "Updated ${songs(ids.size)}"
    }

    // ---------------------------------------------------------------- song info from outside the files

    /** "Right" on years found online. */
    fun confirmOnline(ids: Set<String>) {
        viewModelScope.launch { container.library.confirmOnline(ids) }
        message = if (ids.size == 1) "Year confirmed" else "${ids.size} years confirmed"
    }

    fun retryLookup() = container.lookup.retryNow()

    /** The owner's song list (e.g. playlist.json), chosen with Android's file picker. */
    fun importSongList(uri: Uri) {
        if (importingSongList) return
        importingSongList = true
        val resolver = getApplication<Application>().contentResolver
        viewModelScope.launch {
            message = try {
                val list = withContext(Dispatchers.IO) {
                    (resolver.openInputStream(uri) ?: error("Couldn't open that file")).bufferedReader().use { SongList.read(it) }
                }
                val r = container.songListImporter.import(list, SongListUpdate.Source.BY_HAND)
                "Song list imported: ${r.update.songs} songs, now part of Everything. " +
                    "${songs(r.matched)} on this tablet are in it" +
                    (if (r.decadeChanged > 0) ", ${songs(r.decadeChanged)} moved to another decade." else ".") +
                    if (r.yearsFilled > 0) " ${songs(r.yearsFilled)} in your playlists got a year." else ""
            } catch (e: Exception) {
                "Couldn't read that song list (${e.message ?: "unknown problem"})"
            }
            importingSongList = false
        }
    }

    /** Check now: asks GitHub for a newer song list (step 9c). */
    fun checkSongList() {
        if (songListStatus.checking) return
        viewModelScope.launch {
            message = container.songListUpdates.checkNow()
            container.songDownloads.checkNow()
        }
    }

    // ---------------------------------------------------------------- new versions of MusicPlayer

    fun checkForUpdate() {
        if (updateStatus.working != null) return
        viewModelScope.launch { message = container.updates.checkNow() }
    }

    fun showUpdate() {
        updateShown = true
    }

    fun hideUpdate() {
        updateShown = false
    }

    /** The app closes by itself once Android has the new version. */
    fun updateNow() {
        updateShown = false
        if (updateStatus.working != null) return
        viewModelScope.launch { container.updates.updateNow()?.let { message = it } }
    }

    fun forgetSongListKey() = requirePin("Forget the GitHub key") {
        viewModelScope.launch {
            container.songListUpdates.forgetKey()
            container.songDownloads.forgetKey()
            message = "GitHub key forgotten. The song list stays as it is"
        }
    }

    // ---------------------------------------------------------------- playlists

    fun addToPlaylist(ids: Collection<String>, playlistId: String) {
        viewModelScope.launch { container.playlists.add(playlistId, ids.toList()) }
        message = "Added ${songs(ids.size)} to ${playlistName(playlistId)}"
    }

    /** The Add to playlist dialog. */
    var playlistAsk by mutableStateOf<PlaylistAsk?>(null)
        private set

    /** Add to playlist for songs ticked in the Library, or one of its songs. */
    fun askPlaylist(ids: Set<String>) {
        playlistAsk = PlaylistAsk(ids.toList(), fromLibrary = true)
    }

    /** Add to playlist for the song playing or a recent YouTube request. */
    fun askPlaylist(track: Track) {
        val problem = container.addToPlaylist.problem(track)
        if (problem != null) {
            message = problem
            return
        }
        // The player knows how long the video playing is; one over 15 minutes is only ever played by hand.
        val video = if (track.durationSec == 0 && current?.track?.id == track.id) track.copy(durationSec = currentDurationSec) else track
        playlistAsk = if (track.isYouTube) PlaylistAsk(emptyList(), video, container.addToPlaylist.names(track)) else PlaylistAsk(listOf(track.id))
    }

    fun closePlaylistAsk() {
        playlistAsk = null
    }

    /** The tablet has its own copy of the YouTube song asked about, under these names. */
    fun hasTabletCopy(video: Track, names: SavedVideos.Names): Boolean = container.addToPlaylist.onTablet(video, names)

    fun playlistNameTaken(name: String): Boolean = container.addToPlaylist.isTaken(name)

    /** The answer to [playlistAsk]: which playlist, and for a YouTube song what to call it. */
    fun answerPlaylistAsk(where: AddToPlaylist.Where, names: SavedVideos.Names?) {
        val ask = playlistAsk ?: return
        playlistAsk = null
        val track = ask.video ?: ask.ids.singleOrNull()?.let { id -> library.find { it.id == id } }
        when {
            track != null -> viewModelScope.launch {
                message = container.addToPlaylist.save(track, names ?: container.addToPlaylist.names(track), where).text
            }
            where is AddToPlaylist.Where.Existing -> addToPlaylist(ask.ids, where.id)
            where is AddToPlaylist.Where.New -> createPlaylist(where.name, ask.ids, where.keptOut)
            // Only offered for a YouTube song, which is dealt with above.
            else -> Unit
        }
        if (ask.fromLibrary) clearSelection()
    }

    fun createPlaylist(name: String, trackIds: List<String> = emptyList(), keptOut: Boolean = false) {
        val clean = name.trim()
        if (clean.isEmpty()) return
        val ids = trackIds.distinct()
        viewModelScope.launch { container.playlists.create(clean, ids, keptOut) }
        message = if (ids.isEmpty()) "Created \"$clean\"" else "Created \"$clean\" with ${songs(ids.size)}"
    }

    fun renamePlaylist(id: String, name: String) {
        val clean = name.trim()
        if (clean.isEmpty()) return
        viewModelScope.launch { container.playlists.rename(id, clean) }
        message = "Renamed to \"$clean\""
    }

    /** Asks first when the playlist keeps songs out of Everything (decided 2026-12-28). */
    fun deletePlaylist(id: String) {
        val name = playlists.find { it.id == id }?.name ?: return
        requirePin("Delete the playlist \"$name\"", playlistId = id) { deleteOrAsk(id) }
    }

    /** The playlist being asked about (the PIN, or its kept-out songs), so its row can be marked. */
    val askingAboutPlaylist: String? get() = keptOutDelete?.playlistId ?: pinRequest?.playlistId

    private fun deleteOrAsk(id: String) {
        val playlist = playlists.find { it.id == id } ?: return
        val all = playlists
        val library = library
        val removed = removed
        viewModelScope.launch {
            val songs = withContext(Dispatchers.Default) { KeptOutSongs.of(playlist, all, library, removed) }
            if (songs.songs.isEmpty()) deleteNow(id) else keptOutDelete = KeptOutDelete(id, playlist.name, songs)
        }
    }

    fun keepPlaylist() {
        keptOutDelete = null
    }

    fun answerKeptOutDelete(removeSongs: Boolean) {
        val ask = keptOutDelete ?: return
        keptOutDelete = null
        viewModelScope.launch {
            // The songs first, so none can come up in between.
            val removal = if (removeSongs) container.removeForGood.remove(ask.songs.songs) else null
            if (removal != null) selection = selection - ask.songs.songs.mapTo(HashSet()) { it.id }
            leavePlaylist(ask.playlistId)
            val deleted = container.playlists.delete(ask.playlistId)
            val text = if (removal != null) "Deleted \"${ask.name}\". ${removal.text}" else "Deleted \"${ask.name}\""
            shownMessage = Message(text, undo = removal?.token, undoDelete = deleted)
        }
    }

    /** The playlist is going: it's neither played from nor open any more. */
    private fun leavePlaylist(id: String) {
        val without = source.without(id)
        if (without != source) chooseSource(without, announce = false)
        if (openedPlaylistId == id) openedPlaylistId = null
    }

    private fun deleteNow(id: String) {
        val name = playlistName(id)
        val text = if (playlists.find { it.id == id }?.isFolder == true) {
            "Deleted \"$name\". The songs are still in their folder, and it won't be made into a playlist again."
        } else {
            "Deleted \"$name\""
        }
        leavePlaylist(id)
        viewModelScope.launch { shownMessage = Message(text, undoDelete = container.playlists.delete(id)) }
    }

    /**
     * Joins playlists. With [intoId] the others' songs are added to the end of that playlist;
     * otherwise a new playlist called [newName] is made. The originals are kept, and songs in
     * more than one of them appear once.
     */
    fun mergePlaylists(ids: List<String>, intoId: String?, newName: String) {
        val chosen = playlists.filter { it.id in ids }
        if (chosen.size < 2) return
        val target = chosen.find { it.id == intoId }
        val ordered = listOfNotNull(target) + chosen.filter { it !== target }
        val total = ordered.flatMap { it.trackIds }.distinct().size
        if (target != null) {
            val added = total - target.trackIds.size
            viewModelScope.launch { container.playlists.merge(ordered.map { it.id }, target.id, target.name) }
            message = "Added ${songs(added)} to \"${target.name}\". It now has $total."
        } else {
            val clean = newName.trim()
            if (clean.isEmpty()) return
            viewModelScope.launch { container.playlists.merge(ordered.map { it.id }, null, clean) }
            message = "Created \"$clean\" with ${songs(total)}"
        }
    }

    /** The playlist open on the Playlists screen, or null for the list of playlists. */
    var openedPlaylistId by mutableStateOf<String?>(null)
        private set

    fun openPlaylist(id: String) {
        openedPlaylistId = id
    }

    fun closePlaylist() {
        openedPlaylistId = null
    }

    /** Takes songs out of a playlist; they stay on the tablet. */
    fun removeFromPlaylist(id: String, songIds: Collection<String>) {
        if (songIds.isEmpty()) return
        viewModelScope.launch { container.playlists.remove(id, songIds) }
        message = "Took ${songs(songIds.size)} out of \"${playlistName(id)}\""
    }

    /** A playlist's songs in a new order, after one was dragged. */
    fun reorderPlaylist(id: String, shownOrder: List<String>) {
        viewModelScope.launch { container.playlists.reorder(id, shownOrder) }
    }

    /** "Keep out of Everything" and its dates (the screen asks for the PIN first). */
    fun setKeptOut(id: String, keptOut: Boolean, joinFrom: Int?, joinTo: Int?) {
        viewModelScope.launch { container.playlists.setKeptOut(id, keptOut, joinFrom, joinTo) }
        val name = playlistName(id)
        message = when {
            !keptOut -> "\"$name\" is part of Everything again"
            joinFrom != null && joinTo != null ->
                "\"$name\" is kept out of Everything, except ${PlaylistRules.dayLabel(joinFrom)} to ${PlaylistRules.dayLabel(joinTo)}"
            else -> "\"$name\" is kept out of Everything"
        }
    }

    // ---------------------------------------------------------------- importing playlists (steps 6c and 6d)

    // The steps themselves are in [Imports], shared with the phone page (step 6f).

    /** The import's question (which playlist; Replace / Keep both / Update) or its summary, shown as a dialog. */
    var importStep by mutableStateOf<Imports.Step?>(null)
        private set
    private var tabletImport: Imports.Import? = null

    /** Reading or saving a playlist file: its button shows "Importing…". */
    var importingPlaylist by mutableStateOf(false)
        private set

    /** Reading a YouTube playlist (or saving it): buttons show "Importing…". */
    var readingYouTubePlaylist by mutableStateOf(false)
        private set

    /** A playlist file chosen with Android's file picker: VLC (.m3u, .m3u8, .xspf), CSV or text. */
    fun importPlaylistFile(uri: Uri) {
        if (importingPlaylist) return
        importingPlaylist = true
        val resolver = getApplication<Application>().contentResolver
        viewModelScope.launch {
            try {
                val (fileName, bytes) = withContext(Dispatchers.IO) {
                    val name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                        if (c.moveToFirst()) c.getString(0) else null
                    } ?: "Imported playlist"
                    val bytes = (resolver.openInputStream(uri) ?: error("Couldn't open that file")).use { input ->
                        val out = java.io.ByteArrayOutputStream()
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            val n = input.read(buffer)
                            if (n < 0) break
                            out.write(buffer, 0, n)
                            if (out.size() > Imports.MAX_FILE_BYTES) error("it's too big for a playlist")
                        }
                        out.toByteArray()
                    }
                    name to bytes
                }
                show(container.imports.file(fileName, bytes, fromPhone = false))
            } catch (e: Exception) {
                message = "Couldn't read that playlist file (${e.message ?: "unknown problem"})"
            }
            importingPlaylist = false
        }
    }

    /** Imports the YouTube playlist in [link]. Returns false if [link] has no playlist in it. */
    fun importYouTubePlaylist(link: String): Boolean {
        YouTubeLinks.playlistId(link) ?: return false
        if (readingYouTubePlaylist) return true
        readingYouTubePlaylist = true
        viewModelScope.launch {
            show(container.imports.link(link, fromPhone = false))
            readingYouTubePlaylist = false
        }
        return true
    }

    /** Imports [listId], one of the signed-in Google account's own playlists. */
    fun importOwnPlaylist(listId: String) {
        if (readingYouTubePlaylist) return
        readingYouTubePlaylist = true
        viewModelScope.launch {
            show(container.imports.own(listId))
            readingYouTubePlaylist = false
        }
    }

    /** Reads the signed-in account's playlists afresh, for the Import YouTube link dialog. */
    fun loadOwnPlaylists() {
        ownPlaylistsJob?.cancel()
        ownPlaylists = null
        if (googleAccount.signedIn) ownPlaylistsJob = viewModelScope.launch { ownPlaylists = container.youTubePlaylists.own() }
    }

    /** The answer to "Which playlist from …?": the one at [index]. */
    fun pickImport(index: Int) = continueImport { it.pick(index) }

    /** The answer to "… is already on this tablet": Replace (Update, for the same YouTube playlist), else Keep both. */
    fun answerImport(replace: Boolean) = continueImport { it.answer(replace) }

    fun cancelImport() {
        tabletImport?.cancel()
        tabletImport = null
        if (importStep !is Imports.Step.Done) importStep = null
    }

    fun closeImportSummary(openIt: Boolean) {
        val done = importStep as? Imports.Step.Done ?: return
        importStep = null
        if (openIt) {
            screen = Screen.PLAYLISTS
            openPlaylist(done.summary.playlistId)
        }
    }

    private fun continueImport(work: suspend (Imports.Import) -> Unit) {
        val import = tabletImport ?: return
        importStep = null
        if (import.fromFile) importingPlaylist = true else readingYouTubePlaylist = true
        viewModelScope.launch {
            work(import)
            show(import)
            if (import.fromFile) importingPlaylist = false else readingYouTubePlaylist = false
        }
    }

    /** Where [import] got to: a question or the summary as a dialog, else a message. */
    private fun show(import: Imports.Import) {
        tabletImport = import.takeIf { it.waiting }
        when (val step = import.step) {
            is Imports.Step.Failed -> {
                importStep = null
                message = step.text
            }
            is Imports.Step.Updated -> {
                importStep = null
                message = step.text
            }
            Imports.Step.Cancelled -> importStep = null
            else -> importStep = step
        }
    }

    // ---------------------------------------------------------------- choosing a song's video (step 6c)

    /** "Choose video…" for [song] of a playlist: YouTube's 10 results (null while searching), or why there are none. */
    data class ChooseVideo(val playlistId: String, val song: Track, val results: List<Track>? = null, val problem: String? = null)

    var chooseVideo by mutableStateOf<ChooseVideo?>(null)
        private set

    fun openChooseVideo(playlistId: String, song: Track) {
        val key = saved?.youTubeKey
        if (key.isNullOrBlank()) {
            message = "Searching YouTube needs a key: the owner adds it in Settings"
            return
        }
        val search = container.youTubeSearch
        search.refresh()
        if (searchesLeft == 0) {
            message = "Today's searches are used up until ${resetTime()}"
            return
        }
        val asked = ChooseVideo(playlistId, song)
        chooseVideo = asked
        viewModelScope.launch {
            val query = listOf(song.artist, SongMatch.baseTitle(song.title)).filter { it.isNotBlank() }.joinToString(" ")
            val shown = when (val r = search.search(query, key)) {
                is YouTubeApi.SearchResult.Found -> {
                    queue.internetWorks()
                    asked.copy(results = r.tracks, problem = "YouTube found nothing for \"$query\" that can play here".takeIf { r.tracks.isEmpty() })
                }
                is YouTubeApi.SearchResult.Refused -> asked.copy(
                    results = emptyList(),
                    problem = if (r.problem == YouTubeText.KeyProblem.USED_UP) "Today's searches are used up until ${resetTime()}" else r.problem.text,
                )
                YouTubeApi.SearchResult.Offline -> {
                    val none = queue.searchFailed()
                    asked.copy(results = emptyList(), problem = if (none) "No internet, so YouTube can't be searched" else "YouTube didn't answer: try again")
                }
            }
            if (chooseVideo === asked) chooseVideo = shown
        }
    }

    /** Saves [video] as the song's video in that playlist (and in the song list, if it's in need of one there too). */
    fun useVideo(video: Track) {
        val c = chooseVideo ?: return
        val id = video.video?.id ?: return
        chooseVideo = null
        viewModelScope.launch {
            container.playlists.chooseVideo(c.playlistId, c.song.id, id)
            message = "\"${c.song.title}\" now plays this video"
        }
    }

    fun closeChooseVideo() {
        chooseVideo = null
    }

    // ---------------------------------------------------------------- updating YouTube playlists (step 6d)

    /** Playlists being updated from YouTube now, by id. */
    var updatingFromYouTube by mutableStateOf<Set<String>>(emptySet())
        private set

    /** "Update from YouTube" on a playlist imported from YouTube. */
    fun updateFromYouTube(id: String) {
        val listId = playlists.find { it.id == id }?.youTubeListId ?: return
        updating(id) { message = container.youTubePlaylists.update(id, listId) }
    }

    private fun updating(id: String, work: suspend () -> Unit) {
        if (id in updatingFromYouTube) return
        updatingFromYouTube = updatingFromYouTube + id
        viewModelScope.launch {
            try {
                work()
            } catch (e: Exception) {
                message = "Couldn't update from YouTube (${e.message ?: "unknown problem"})"
            }
            updatingFromYouTube = updatingFromYouTube - id
        }
    }

    /** The playlist in the YouTube screen's box, if it's a playlist link (with or without a video). */
    val youTubePlaylistLink: String? get() = YouTubeLinks.playlistId(youTubeQuery)

    // ---------------------------------------------------------------- YouTube

    /** A link in the box is checked straight away (free); other text filters the recent requests. */
    fun changeYouTubeQuery(query: String) {
        if (query == youTubeQuery) return
        youTubeQuery = query
        youTubeResults = emptyList()
        searchJob?.cancel()
        searching = false
        val video = YouTubeLinks.video(query)
        if (video == linkCheck?.video && video != null) return
        linkJob?.cancel()
        linkCheck = null
        if (video != null) linkJob = viewModelScope.launch { linkCheck = container.youTubeApi.check(video) }
    }

    /** The video link in the search box, if there is one. */
    val youTubeLink: YouTubeVideo? get() = YouTubeLinks.video(youTubeQuery)

    /** Recent requests matching what's typed (all of them when the box is empty). */
    val recentShown: List<Track>
        get() {
            val words = youTubeQuery.trim().lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
            return recentRequests.filter { t -> words.all { w -> t.title.lowercase().contains(w) || t.artist.lowercase().contains(w) } }
        }

    /** The Paste link button: the copied text, if it has a YouTube link in it. Returns false if it hasn't. */
    fun pasteLink(copied: String?): Boolean {
        val text = copied?.trim().orEmpty()
        // A playlist link shows its Import button (step 6d).
        if (YouTubeLinks.video(text) == null && YouTubeLinks.playlistId(text) == null) {
            message = "No YouTube link has been copied. Copy one, or paste it into the box"
            return false
        }
        changeYouTubeQuery(text)
        return true
    }

    fun clearYouTubeQuery() = changeYouTubeQuery("")

    /** Songs on the tablet matching what's typed (not a link), so they can be played without a search. */
    val tabletShown: List<Track>
        get() {
            if (youTubeLink != null || youTubePlaylistLink != null) return emptyList()
            val songs = library
            val query = youTubeQuery
            tabletShownFor?.let { (forSongs, forQuery, shown) -> if (forSongs === songs && forQuery == query) return shown }
            return TabletMatch.songsMatching(songs, query).also { tabletShownFor = Triple(songs, query, it) }
        }

    /** YouTube songs saved in playlists that match what's typed, so they can be found again without a search. */
    val savedShown: List<SavedVideos.Saved>
        get() {
            if (youTubeLink != null || youTubePlaylistLink != null) return emptyList()
            val lists = playlists
            val query = youTubeQuery
            savedShownFor?.let { (forLists, forQuery, shown) -> if (forLists === lists && forQuery == query) return shown }
            val saved = savedVideos?.takeIf { it.first === lists }?.second ?: SavedVideos.all(lists).also { savedVideos = lists to it }
            return SavedVideos.matching(saved, query).also { savedShownFor = Triple(lists, query, it) }
        }
    private var savedShownFor: Triple<List<Playlist>, String, List<SavedVideos.Saved>>? = null
    private var savedVideos: Pair<List<Playlist>, List<SavedVideos.Saved>>? = null

    /** The last [tabletShown], so redrawing the screen for something else doesn't look through every song again. */
    private var tabletShownFor: Triple<List<Track>, String, List<Track>>? = null

    /**
     * A YouTube video chosen on the YouTube screen. If its song is on the tablet, staff are asked which to
     * play (decided 2026-12-20: the tablet's copy sounds better, but a live version may be what was asked for).
     */
    fun chooseYouTube(video: Track, action: RequestAction) {
        val copy = matcher().find(video)
        // Asked about a song removed for good first, once for the video and the tablet's copy together.
        val either = copy?.takeIf(container.removedSongs.now::matches) ?: video
        askIfRemoved(listOf(either)) { _, say ->
            if (copy == null) requestNow(video, action, say) else tabletOffer = TabletOffer(video, copy, action, say)
        }
    }

    fun answerTabletOffer(useTabletCopy: Boolean) {
        val offer = tabletOffer ?: return
        tabletOffer = null
        requestNow(if (useTabletCopy) offer.tabletCopy else offer.video, offer.action, offer.say)
    }

    fun dismissTabletOffer() {
        tabletOffer = null
    }

    /** A request from the YouTube screen. Play now goes to Now Playing; the box is cleared for the next one. */
    fun request(chosen: Track, action: RequestAction) = askIfRemoved(listOf(chosen)) { _, say -> requestNow(chosen, action, say) }

    private fun requestNow(chosen: Track, action: RequestAction, say: (String) -> String) {
        // A pasted link doesn't say how long it is; it's known if it was requested before.
        val known = if (chosen.isYouTube && chosen.durationSec == 0) recentRequests.find { it.id == chosen.id }?.durationSec ?: 0 else 0
        val track = if (known > 0) chosen.copy(durationSec = known) else chosen
        when (action) {
            RequestAction.PLAY_NOW -> {
                startNow(listOf(track), say)
                open(Screen.NOW_PLAYING)
            }
            RequestAction.NEXT -> queueNow(listOf(track), next = true, say)
            RequestAction.QUEUE -> queueNow(listOf(track), next = false, say)
        }
        clearYouTubeQuery()
    }

    /** Rebuilt only when the library changes. */
    private fun matcher(): TabletMatch {
        val songs = library
        tabletMatch?.let { (forSongs, m) -> if (forSongs === songs) return m }
        return TabletMatch(songs).also { tabletMatch = songs to it }
    }

    /** Searches YouTube for what's typed (about 1% of the day's allowance). */
    fun searchYouTube() {
        val query = youTubeQuery.trim()
        if (query.isEmpty() || youTubeLink != null || searching) return
        // A playlist link imports the playlist instead (step 6d).
        if (importYouTubePlaylist(query)) return
        val key = saved?.youTubeKey
        if (key.isNullOrBlank()) {
            message = "Searching YouTube needs a key: the owner adds it in Settings. Pasted links work without one"
            return
        }
        val search = container.youTubeSearch
        search.refresh()
        if (searchesLeft == 0) {
            message = "Today's searches are used up until ${resetTime()}. Pasted links still work"
            return
        }
        searching = true
        searchJob = viewModelScope.launch {
            when (val r = search.search(query, key)) {
                is YouTubeApi.SearchResult.Found -> {
                    queue.internetWorks()
                    youTubeResults = r.tracks
                    if (r.tracks.isEmpty()) message = "YouTube found nothing for \"$query\" that can play here"
                }
                is YouTubeApi.SearchResult.Refused -> message = when (r.problem) {
                    YouTubeText.KeyProblem.USED_UP -> "Today's searches are used up until ${resetTime()}. Pasted links still work"
                    else -> r.problem.text
                }
                YouTubeApi.SearchResult.Offline -> {
                    message = if (queue.searchFailed()) "No internet, so YouTube can't be searched" else "YouTube didn't answer: try again"
                }
            }
            searching = false
        }
    }

    /** When searches are back, in the tablet's time, e.g. "8:00". */
    fun resetTime(): String =
        java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT).format(java.util.Date(container.youTubeSearch.nextReset()))

    fun refreshSearchesLeft() = container.youTubeSearch.refresh()

    fun saveYouTubeKey(key: String) {
        val clean = key.trim().filterNot { it.isWhitespace() }
        if (clean.isEmpty()) return
        viewModelScope.launch { container.settings.setYouTubeKey(clean) }
        testYouTubeKey(clean)
    }

    fun removeYouTubeKey() {
        viewModelScope.launch { container.settings.setYouTubeKey(null) }
        message = "YouTube key removed. Search is off; pasted links still work"
    }

    /** Tries the key (it doesn't use one of the day's searches) and says whether it works. */
    fun testYouTubeKey(key: String? = saved?.youTubeKey) {
        if (key.isNullOrBlank() || testingKey) return
        testingKey = true
        viewModelScope.launch {
            val problem = container.youTubeSearch.testKey(key)
            message = problem ?: "The YouTube key works. Search is on"
            testingKey = false
        }
    }

    // ---------------------------------------------------------------- the owner's Google account (step 6e)

    /** Settings › YouTube account › Sign in: Google's own screens follow, unless it needn't ask. */
    fun signInToGoogle() = requirePin("Sign in to Google") {
        if (googleBusy) return@requirePin
        googleBusy = true
        signInProblem = null
        viewModelScope.launch { onSignIn(container.google.signIn()) }
    }

    /** Google's screens have closed, with their [answer] (null when they were just closed). */
    fun onSignInAnswered(answer: Intent?) {
        pendingSignIn = null
        googleBusy = true
        viewModelScope.launch { onSignIn(container.google.finishSignIn(answer)) }
    }

    private fun onSignIn(result: GoogleAccount.SignIn) {
        googleBusy = false
        when (result) {
            is GoogleAccount.SignIn.Ask -> pendingSignIn = result.screens
            is GoogleAccount.SignIn.Done -> message = "Signed in as ${result.name}. Import YouTube link now lists their playlists"
            is GoogleAccount.SignIn.Failed -> signInProblem = result.problem
            GoogleAccount.SignIn.Cancelled -> message = SignInProblem.CANCELLED.text
        }
    }

    fun signOutOfGoogle() = requirePin("Sign out of Google") {
        if (googleBusy) return@requirePin
        googleBusy = true
        signInProblem = null
        viewModelScope.launch {
            message = container.google.signOut()
            googleBusy = false
        }
    }

    /** Whether the app is on screen: YouTube may only play while its video can be seen. */
    fun setAppOnScreen(onScreen: Boolean) {
        container.youTube.setOnScreen(onScreen)
        container.darkScreen.setOnScreen(onScreen)
        container.wifiAwake.setOnScreen(onScreen)
        // Left with the screen dark, an update opens the app again too.
        container.updates.onScreen = onScreen || container.darkScreen.leftOpen
        if (!onScreen) return
        // Permissions for updates may just have been given in Android's settings.
        viewModelScope.launch { container.updates.refresh() }
        // The phone link page runs from when the app first opens (and starts again if it failed).
        container.phoneServer.start()
        container.songListUpdates.onScreen()
    }

    // ---------------------------------------------------------------- number one on a date

    var numberOnesShown by mutableStateOf(false)
        private set

    /** The number one for the chosen date, with the ones either side, or why there isn't one. */
    var numberOneLookup by mutableStateOf<NumberOneSongs.Lookup?>(null)
        private set

    /** The number one being added (it may need a YouTube search), by its chart week. */
    var numberOneBusy by mutableStateOf<LocalDate?>(null)
        private set
    var numberOneNote by mutableStateOf<NumberOneNote?>(null)
        private set
    private var numberOneJob: Job? = null

    fun openNumberOnes() {
        numberOneNote = null
        numberOnesShown = true
    }

    fun closeNumberOnes() {
        numberOnesShown = false
    }

    fun findNumberOnes(date: LocalDate) {
        numberOneJob?.cancel()
        numberOneNote = null
        numberOneJob = viewModelScope.launch { numberOneLookup = container.numberOneSongs.lookup(date) }
    }

    fun clearNumberOnes() {
        numberOneJob?.cancel()
        numberOneNote = null
        numberOneLookup = null
    }

    /** The tablet's copy if there is one, else the song list's YouTube video, else YouTube's first search result. */
    fun playNumberOne(row: NumberOneSongs.Row, action: RequestAction) {
        if (numberOneBusy != null) return
        viewModelScope.launch {
            // Before a search is spent on a song removed for good.
            askIfRemoved(listOf(container.numberOneSongs.named(row.number))) { _, say -> requestNumberOne(row, action, say) }
        }
    }

    private fun requestNumberOne(row: NumberOneSongs.Row, action: RequestAction, say: (String) -> String) {
        if (numberOneBusy != null) return
        val week = row.number.weekEnding
        numberOneBusy = week
        viewModelScope.launch {
            when (val found = container.numberOneSongs.track(row.number)) {
                is NumberOneSongs.Found.Song -> {
                    if (action == RequestAction.PLAY_NOW) numberOnesShown = false
                    requestNow(found.track, action, say)
                    numberOneNote = NumberOneNote(week, message.orEmpty(), ok = true)
                    // What the search found is remembered now, and its row says so.
                    if (row.source == NumberOneSongs.Source.Search) {
                        numberOneLookup?.let { numberOneLookup = container.numberOneSongs.lookup(it.date) }
                    }
                }
                is NumberOneSongs.Found.Problem -> numberOneNote = NumberOneNote(week, found.text, ok = false)
            }
            numberOneBusy = null
        }
    }

    // ---------------------------------------------------------------- phone link

    /** [forUpload]: from Playlists › Upload songs. The code and the page are the same. */
    fun openPhoneLink(forUpload: Boolean = false) {
        phoneLinkForUpload = forUpload
        phoneLinkShown = true
        refreshPhoneLink()
    }

    fun closePhoneLink() {
        phoneLinkShown = false
    }

    /** Reads the tablet's address again (the router may have changed it) while the dialog is open. */
    fun refreshPhoneLink() {
        container.phoneServer.start()
        viewModelScope.launch {
            val link = container.phoneLink
            val secret = link.secret()
            val address = link.address()
            phonePage = PhonePage(address?.let(link::pageAddress), address?.let { link.pageLink(it, secret, phoneLinkForUpload) })
        }
    }

    /** A new code locks out every phone that scanned the old one (owner only). */
    fun newPhoneCode() = requirePin("Make a new phone link code") {
        viewModelScope.launch {
            container.phoneLink.newSecret()
            refreshPhoneLink()
            message = "New code made: phones with the old one have to scan this one"
        }
    }

    /** The video player has gone from the screen. */
    fun youTubePlayerGone() = container.youTube.detach()

    fun chooseVideoCorner(corner: Int) {
        videoCorner = corner
        viewModelScope.launch { container.session.setVideoCorner(corner) }
    }

    // ---------------------------------------------------------------- settings

    fun updateSettings(newSettings: SettingsState) {
        val old = settings
        viewModelScope.launch {
            if (newSettings.noRepeatHours != old.noRepeatHours) container.settings.setNoRepeatHours(newSettings.noRepeatHours)
            if (newSettings.loudnessTargetLufs != old.loudnessTargetLufs) {
                container.settings.setLoudnessTarget(newSettings.loudnessTargetLufs)
            }
            if (newSettings.limiterCeilingDb != old.limiterCeilingDb) container.settings.setLimiterCeiling(newSettings.limiterCeilingDb)
            if (newSettings.numberOneNeighbours != old.numberOneNeighbours) {
                container.settings.setNumberOneNeighbours(newSettings.numberOneNeighbours)
            }
            if (newSettings.dimPercent != old.dimPercent) container.settings.setDimPercent(newSettings.dimPercent)
            if (newSettings.deviceName != old.deviceName) container.settings.setTabletName(newSettings.deviceName)
        }
        editedSettings = newSettings
    }

    fun chooseDim(percent: Int) {
        if (percent == settings.dimPercent) return
        updateSettings(settings.copy(dimPercent = percent))
        dimPreviewJob?.cancel()
        dimPreview = true
        dimPreviewJob = viewModelScope.launch {
            delay(DIM_PREVIEW_MS)
            dimPreview = false
        }
    }

    /** [songs] without the ones removed for good, and the rows of the Removed for good list. */
    private fun splitRemoved(songs: List<Track>, gone: RemovedForGood, lists: List<Playlist>): Pair<List<Track>, List<RemovedRow>> {
        val (out, listed) = songs.partition(gone::matches)
        val copies = HashMap<RemovedForGood.Entry, MutableList<Track>>()
        for (song in out) for (entry in gone.entriesFor(song)) copies.getOrPut(entry) { mutableListOf() } += song
        val onYouTube = HashSet<RemovedForGood.Entry>()
        for (list in lists) for ((id, video) in list.videos) if (id !in list.notOnYouTube && gone.matches(video)) onYouTube += gone.entriesFor(video)
        return listed to gone.entries.map { RemovedRow(it, copies[it].orEmpty(), it in onYouTube || it.songId?.startsWith("yt:") == true) }
    }

    companion object {
        /** Long enough for the tick to be drawn before Up Next is rebuilt. */
        private const val TICK_DELAY_MS = 120L

        private const val DIM_PREVIEW_MS = 2_000L
        private const val UNLOCK_MILLIS = 5 * 60 * 1000L

        /** Bigger than any playlist file (the owner's 3,528-song XSPF is 1.7 MB). */

        val EQ_PRESETS: Map<String, List<Float>> = linkedMapOf(
            "Flat" to SoundControl.FLAT,
            "More bass" to listOf(6f, 5f, 4f, 2f, 0f, 0f, 0f, 0f, 0f, 0f),
            "Less bass" to listOf(-6f, -5f, -3f, -1f, 0f, 0f, 0f, 0f, 0f, 0f),
            "Less harsh" to listOf(0f, 0f, 0f, 0f, 0f, -1f, -3f, -4f, -3f, -2f),
            "More vocals" to listOf(-2f, -1f, 0f, 1f, 2f, 3f, 3f, 2f, 0f, 0f),
        )

        private fun songs(count: Int) = if (count == 1) "1 song" else "$count songs"
    }
}

package io.github.greeeny101.musicplayer.ui

import android.app.Application
import android.content.ComponentName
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
import io.github.greeeny101.musicplayer.MusicPlayerApplication
import io.github.greeeny101.musicplayer.audio.Equalizer
import io.github.greeeny101.musicplayer.audio.Limiter
import io.github.greeeny101.musicplayer.audio.LoudnessScanner
import io.github.greeeny101.musicplayer.audio.SoundControl
import io.github.greeeny101.musicplayer.data.SavedSettings
import io.github.greeeny101.musicplayer.library.Genres
import io.github.greeeny101.musicplayer.library.LibrarySort
import io.github.greeeny101.musicplayer.library.OnlineLookup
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
import io.github.greeeny101.musicplayer.playlists.PlaylistFiles
import io.github.greeeny101.musicplayer.playlists.PlaylistMatcher
import io.github.greeeny101.musicplayer.playlists.PlaylistRules
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import io.github.greeeny101.musicplayer.charts.NumberOneSongs
import io.github.greeeny101.musicplayer.playback.RequestAction
import io.github.greeeny101.musicplayer.remote.PhoneServer
import io.github.greeeny101.musicplayer.playback.Requests
import io.github.greeeny101.musicplayer.model.youTubeTrack
import io.github.greeeny101.musicplayer.prototype.FakeData
import io.github.greeeny101.musicplayer.youtube.YouTubeApi
import io.github.greeeny101.musicplayer.youtube.TabletMatch
import io.github.greeeny101.musicplayer.youtube.YouTubeText
import io.github.greeeny101.musicplayer.youtube.YouTubeLinks
import io.github.greeeny101.musicplayer.playlists.PlaylistEntries
import io.github.greeeny101.musicplayer.playlists.YouTubePlaylists
import io.github.greeeny101.musicplayer.youtube.YouTubePlaylistImport
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDate
import kotlin.math.roundToInt

data class PinRequest(val reason: String, val onUnlocked: () -> Unit)

/** A YouTube video was chosen whose song is already on the tablet: staff choose which to play. */
data class TabletOffer(val video: Track, val tabletCopy: Track, val action: RequestAction)

/**
 * The Settings screen's values. Saved: no-repeat hours (phase 3), loudness target and limiter ceiling
 * (phase 4). The YouTube key has its own calls (saveYouTubeKey…); the device name starts working in phase 7.
 */
data class SettingsState(
    val loudnessTargetLufs: Float = -14f,
    val limiterCeilingDb: Float = -1f,
    val noRepeatHours: Int = SavedSettings.DEFAULT_NO_REPEAT_HOURS,
    val deviceName: String = "Bar tablet 1",
)

/** What the Phone link dialog shows: [address] without the code, [link] (for the QR code) with it. */
data class PhonePage(val address: String?, val link: String?)

/** What happened when the number one of chart [week] was chosen: shown on its row, since the dialog covers the usual message. */
data class NumberOneNote(val week: LocalDate, val text: String, val ok: Boolean)

data class TransferProgress(
    val device: String,
    val songCount: Int,
    val totalMb: Int,
    val progress: Float,
)

/** Android's "Allow MusicPlayer to delete these songs?" request, waiting for the screen to show it. */
data class DeleteRequest(val ids: Set<String>, val intentSender: IntentSender)

/**
 * What the screens show and do. Real: the library, playback, Up Next, the mix and presets, playlists,
 * hiding, song info (with the owner's song list and the online lookup), deleting and the owner PIN
 * (see [QueueController] and the repositories in AppContainer), and the sound: auto-level, this-song
 * volume, EQ, limiter and remembered sounds; YouTube (links, search, the video, recent requests). Still made
 * up: importing playlists (phase 6) and sending songs (phase 7).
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
    var pendingDelete by mutableStateOf<DeleteRequest?>(null)
        private set

    // Song info from outside the files
    var lookupStatus by mutableStateOf(OnlineLookup.Status())
        private set
    var songListSize by mutableIntStateOf(0)
        private set
    var importingSongList by mutableStateOf(false)
        private set

    // Playlists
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
    val hasSongList: Boolean get() = playlists.any { it.isSongList }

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
    val youTubePlayerListener get() = container.youTube.playerListener

    // Settings (partly made up) and transfers (made up)
    private var madeUpSettings by mutableStateOf(SettingsState())
    val settings: SettingsState
        get() = madeUpSettings.copy(
            noRepeatHours = saved?.noRepeatHours ?: SavedSettings.DEFAULT_NO_REPEAT_HOURS,
            loudnessTargetLufs = saved?.loudnessTargetLufs ?: SoundControl.DEFAULT_TARGET_LUFS,
            limiterCeilingDb = saved?.limiterCeilingDb ?: Limiter.DEFAULT_CEILING_DB,
        )
    var transfer by mutableStateOf<TransferProgress?>(null)
        private set
    val otherDevices = FakeData.otherDevices
    val receiveCode = "4821"

    // One-off messages for the snackbar; [messageVideo] adds "Open in YouTube".
    var message by mutableStateOf<String?>(null)
        private set
    var messageVideo by mutableStateOf<YouTubeVideo?>(null)
        private set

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
                delay(150)
            }
        }
        viewModelScope.launch {
            queue.messages.collect {
                message = it.text
                messageVideo = it.video
            }
        }
        viewModelScope.launch { container.youTube.state.collect { youTubeState = it } }
        viewModelScope.launch { container.recentRequests.recent.collect { recentRequests = it } }
        viewModelScope.launch { container.youTubeSearch.left.collect { searchesLeft = it } }
        viewModelScope.launch { container.phoneServer.status.collect { phoneServerStatus = it } }
        viewModelScope.launch { videoCorner = container.session.videoCorner() }
        viewModelScope.launch {
            container.library.songs.collect { songs ->
                library = songs.orEmpty()
                libraryLoaded = songs != null
                // The combiner's 18 (songs from the song list may only be in playlists), then any old hand-set name.
                genres = Genres.ordered(library.mapNotNull { it.effectiveGenre })
            }
        }
        viewModelScope.launch { container.library.scanning.collect { scanning = it } }
        viewModelScope.launch { container.settings.settings.collect { saved = it } }
        viewModelScope.launch { container.playlists.playlists.collect { playlists = it } }
        viewModelScope.launch { container.playlists.notices.collect { message = it } }
        viewModelScope.launch { container.presets.presets.collect { presets = it } }
        viewModelScope.launch { container.lookup.status.collect { lookupStatus = it } }
        viewModelScope.launch { container.library.songListSize.collect { songListSize = it } }
        viewModelScope.launch {
            while (true) {
                positionSec = (queue.positionMs() / 1000).toInt()
                if (isUnlocked && System.currentTimeMillis() > unlockedUntil) {
                    isUnlocked = false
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
            screen == Screen.FIX_INFO -> screen = Screen.LIBRARY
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
        message = null
        messageVideo = null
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
    fun requirePin(reason: String, action: () -> Unit) {
        if (isUnlocked) action() else pinRequest = PinRequest(reason, action)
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

    fun unlock() = requirePin("Unlock owner actions for 5 minutes") { message = "Unlocked for 5 minutes" }

    fun lockNow() {
        unlockedUntil = 0
        isUnlocked = false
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
    fun playNow(tracks: List<Track>) {
        if (tracks.isEmpty()) return
        val first = tracks.first()
        val alreadyPlaying = qs.playing && qs.current?.track?.id == first.id
        queue.playNow(tracks)
        message = when {
            tracks.size > 1 -> "Playing ${first.title} now, ${tracks.size - 1} more up next"
            alreadyPlaying -> "${first.title} is already playing"
            else -> "Playing ${first.title} now"
        }
    }

    fun playNext(track: Track) = queueTracks(listOf(track), next = true)

    fun addToQueue(track: Track) = queueTracks(listOf(track), next = false)

    fun queueTracks(tracks: List<Track>, next: Boolean) {
        if (tracks.isEmpty()) return
        message = requestMessage(tracks, queue.queue(tracks, next), next)
    }

    private fun requestMessage(tracks: List<Track>, r: Requests.Outcome, next: Boolean): String =
        Requests.describe(tracks.map { it.title }, r, next, qs.playing)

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

    fun setEqBand(index: Int, db: Float) {
        val snapped = ((db * 2).roundToInt() / 2f).coerceIn(-Equalizer.MAX_DB, Equalizer.MAX_DB)
        if (snapped != eqBands[index]) queue.setEqBand(index, snapped)
    }

    fun applyEqPreset(values: List<Float>) = queue.setEq(values)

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
                val r = container.library.importSongList {
                    (resolver.openInputStream(uri) ?: error("Couldn't open that file")).bufferedReader()
                }
                container.playlists.replaceSongList(r.playlist)
                val filled = container.playlists.fillYearsFromSongList()
                "Song list imported: ${r.listSongs} songs, and it's in Playlists. " +
                    "${songs(r.matched)} on this tablet are in it" +
                    (if (r.decadeChanged > 0) ", ${songs(r.decadeChanged)} moved to another decade." else ".") +
                    if (filled > 0) " ${songs(filled)} in other playlists got a year." else ""
            } catch (e: Exception) {
                "Couldn't read that song list (${e.message ?: "unknown problem"})"
            }
            importingSongList = false
        }
    }

    // ---------------------------------------------------------------- playlists

    fun addToPlaylist(ids: Collection<String>, playlistId: String) {
        viewModelScope.launch { container.playlists.add(playlistId, ids.toList()) }
        message = "Added ${songs(ids.size)} to ${playlistName(playlistId)}"
    }

    fun createPlaylist(name: String, trackIds: List<String> = emptyList()) {
        val clean = name.trim()
        if (clean.isEmpty()) return
        val ids = trackIds.distinct()
        viewModelScope.launch { container.playlists.create(clean, ids) }
        message = if (ids.isEmpty()) "Created \"$clean\"" else "Created \"$clean\" with ${songs(ids.size)}"
    }

    fun renamePlaylist(id: String, name: String) {
        val clean = name.trim()
        if (clean.isEmpty()) return
        viewModelScope.launch { container.playlists.rename(id, clean) }
        message = "Renamed to \"$clean\""
    }

    fun deletePlaylist(id: String) = requirePin("Delete a playlist") {
        val name = playlistName(id)
        (source as? PlaySource.FromPlaylists)?.takeIf { id in it.playlistIds }?.let { s ->
            val rest = s.playlistIds - id
            chooseSource(if (rest.isEmpty()) PlaySource.Everything else s.copy(playlistIds = rest), announce = false)
        }
        viewModelScope.launch { container.playlists.delete(id) }
        if (openedPlaylistId == id) openedPlaylistId = null
        message = if (playlists.find { it.id == id }?.isFolder == true) {
            "Deleted \"$name\". The songs are still in their folder, and it won't be made into a playlist again."
        } else {
            "Deleted \"$name\""
        }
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

    // ---------------------------------------------------------------- importing playlist files (step 6c)

    /** A file with several playlists, waiting for staff to pick one. */
    data class ImportPick(val fileName: String, val playlists: List<PlaylistFiles.Imported>)

    /** An imported playlist whose name is already on the tablet: Replace or Keep both. */
    data class ImportClash(val imported: PlaylistFiles.Imported, val existing: Playlist)

    /** What an import did, shown until staff close it. */
    /** [lookedForBefore]: songs to find that already have a video, or are Not on YouTube, from before a Replace. */
    data class ImportSummary(
        val name: String,
        val playlistId: String,
        val result: PlaylistMatcher.Result,
        val replaced: Boolean,
        val lookedForBefore: Int = 0,
    ) {
        val toFind: Int get() = result.toFind - lookedForBefore
    }

    var importPick by mutableStateOf<ImportPick?>(null)
        private set
    var importClash by mutableStateOf<ImportClash?>(null)
        private set
    var importSummary by mutableStateOf<ImportSummary?>(null)
        private set
    var importingPlaylist by mutableStateOf(false)
        private set

    /** A playlist file chosen with Android's file picker: VLC (.m3u, .m3u8, .xspf), CSV or text. */
    fun importPlaylistFile(uri: Uri) {
        if (importingPlaylist) return
        importingPlaylist = true
        val resolver = getApplication<Application>().contentResolver
        viewModelScope.launch {
            try {
                val (fileName, lists) = withContext(Dispatchers.IO) {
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
                            if (out.size() > MAX_PLAYLIST_FILE) error("it's too big for a playlist")
                        }
                        out.toByteArray()
                    }
                    name to PlaylistFiles.read(name, bytes.decodeToString())
                }
                when {
                    lists.isEmpty() -> message = "No songs found in \"$fileName\""
                    lists.size == 1 -> choosePlaylistToImport(lists.single())
                    else -> importPick = ImportPick(fileName, lists)
                }
            } catch (e: PlaylistFiles.NotAPlaylist) {
                message = e.message
            } catch (e: Exception) {
                message = "Couldn't read that playlist file (${e.message ?: "unknown problem"})"
            }
            importingPlaylist = false
        }
    }

    /** One playlist from the file: saved, unless its name is already taken by a playlist that can be replaced. */
    fun choosePlaylistToImport(imported: PlaylistFiles.Imported) {
        importPick = null
        val clash = playlists.find { !it.readOnly && it.name.equals(imported.name.trim(), ignoreCase = true) }
        if (clash != null) importClash = ImportClash(imported, clash) else saveImport(imported, replaceId = null)
    }

    fun settleImportClash(replace: Boolean) {
        val clash = importClash ?: return
        importClash = null
        saveImport(clash.imported, replaceId = clash.existing.id.takeIf { replace })
    }

    fun cancelImport() {
        importPick = null
        importClash = null
    }

    fun closeImportSummary(openIt: Boolean) {
        val summary = importSummary ?: return
        importSummary = null
        if (openIt) openPlaylist(summary.playlistId)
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
                    queue.noInternet()
                    asked.copy(results = emptyList(), problem = "No internet, so YouTube can't be searched")
                }
            }
            if (chooseVideo === asked) chooseVideo = shown
        }
    }

    /** Saves [video] as the song's video in that playlist; it plays from then on. */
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

    private fun saveImport(imported: PlaylistFiles.Imported, replaceId: String?) {
        importingPlaylist = true
        viewModelScope.launch {
            try {
                val songs = library
                val result = withContext(Dispatchers.Default) { container.playlists.importMatcher(songs).match(imported.songs) }
                val name = if (replaceId != null) playlistName(replaceId) else freePlaylistName(imported.name.trim().ifEmpty { "Imported playlist" })
                val (id, stillToFind) = container.playlists.import(name, result.entries, replaceId)
                // More searches a day for a few days, to find its songs (decided 2026-12-21). Songs looked for
                // before (Replace keeps what was found) don't count.
                if (stillToFind > 0) container.youTubeSearch.startImportBoost()
                importSummary = ImportSummary(name, id, result, replaced = replaceId != null, lookedForBefore = result.toFind - stillToFind)
            } catch (e: Exception) {
                message = "Couldn't save that playlist (${e.message ?: "unknown problem"})"
            }
            importingPlaylist = false
        }
    }

    /** "Friday Mix", or "Friday Mix (2)" if that's taken. */
    private fun freePlaylistName(name: String): String {
        val taken = playlists.mapTo(HashSet()) { it.name.lowercase() }
        if (name.lowercase() !in taken) return name
        return (2..999).map { "$name ($it)" }.first { it.lowercase() !in taken }
    }

    // ---------------------------------------------------------------- importing YouTube playlists (step 6d)

    /**
     * A YouTube playlist read and waiting for an answer: it was imported before ([sameList]: Update it), or its
     * name is taken by another playlist (Replace or Keep both).
     */
    data class YouTubeClash(val ready: YouTubePlaylistImport.Read.Ready, val existing: Playlist, val sameList: Boolean)

    /** What a YouTube import did. */
    data class YouTubeImportSummary(
        val name: String,
        val playlistId: String,
        val songs: Int,
        val onTablet: Int,
        val longVideos: Int,
        val leftOut: Map<YouTubePlaylists.Status, Int>,
        val repeats: Int,
        val replaced: Boolean,
    )

    var youTubeClash by mutableStateOf<YouTubeClash?>(null)
        private set
    var youTubeImportSummary by mutableStateOf<YouTubeImportSummary?>(null)
        private set

    /** Reading a YouTube playlist (or updating one): buttons show "Importing…". */
    var readingYouTubePlaylist by mutableStateOf(false)
        private set

    /** Playlists being updated from YouTube now, by id. */
    var updatingFromYouTube by mutableStateOf<Set<String>>(emptySet())
        private set

    /** Imports the YouTube playlist in [link]. Returns false if [link] has no playlist in it. */
    fun importYouTubePlaylist(link: String): Boolean {
        val listId = YouTubeLinks.playlistId(link) ?: return false
        if (readingYouTubePlaylist) return true
        readingYouTubePlaylist = true
        viewModelScope.launch {
            try {
                when (val read = container.youTubePlaylists.read(listId)) {
                    is YouTubePlaylistImport.Read.Failed -> message = read.message
                    is YouTubePlaylistImport.Read.Ready -> {
                        val same = container.playlists.youTubeCopy(listId)
                        val clash = playlists.find { !it.readOnly && it.name.equals(read.title.trim(), ignoreCase = true) }
                        when {
                            same != null -> youTubeClash = YouTubeClash(read, same, sameList = true)
                            clash != null -> youTubeClash = YouTubeClash(read, clash, sameList = false)
                            else -> saveYouTubeImport(read, replaceId = null)
                        }
                    }
                }
            } catch (e: Exception) {
                message = "Couldn't import that playlist (${e.message ?: "unknown problem"})"
            }
            readingYouTubePlaylist = false
        }
        return true
    }

    /** The answer to [youTubeClash]: Update (the same playlist) or Replace, else Keep both. */
    fun settleYouTubeClash(replace: Boolean) {
        val clash = youTubeClash ?: return
        youTubeClash = null
        if (clash.sameList && replace) {
            updating(clash.existing.id) { message = container.youTubePlaylists.update(clash.existing.id, clash.ready) }
        } else {
            viewModelScope.launch { saveYouTubeImport(clash.ready, replaceId = clash.existing.id.takeIf { replace }) }
        }
    }

    fun cancelYouTubeImport() {
        youTubeClash = null
    }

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

    private suspend fun saveYouTubeImport(ready: YouTubePlaylistImport.Read.Ready, replaceId: String?) {
        try {
            val name = if (replaceId != null) playlistName(replaceId) else freePlaylistName(ready.title.trim())
            val id = container.youTubePlaylists.save(ready, name, replaceId)
            val songs = library
            val entries = ready.converted.entries
            val onTablet = withContext(Dispatchers.Default) {
                val r = PlaylistEntries.resolve(entries, songs.associateBy { it.id }, PlaylistEntries.tabletIndex(songs))
                r.trackIds.size - r.videos.size
            }
            youTubeImportSummary = YouTubeImportSummary(
                name, id, entries.size, onTablet, ready.converted.longVideos, ready.converted.leftOut, ready.converted.repeats,
                replaced = replaceId != null,
            )
        } catch (e: Exception) {
            message = "Couldn't save that playlist (${e.message ?: "unknown problem"})"
        }
    }

    fun closeYouTubeImportSummary(openIt: Boolean) {
        val summary = youTubeImportSummary ?: return
        youTubeImportSummary = null
        if (openIt) {
            screen = Screen.PLAYLISTS
            openPlaylist(summary.playlistId)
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
            return TabletMatch.songsMatching(library, youTubeQuery)
        }

    /**
     * A YouTube video chosen on the YouTube screen. If its song is on the tablet, staff are asked which to
     * play (decided 2026-12-20: the tablet's copy sounds better, but a live version may be what was asked for).
     */
    fun chooseYouTube(video: Track, action: RequestAction) {
        val copy = matcher().find(video)
        if (copy == null) request(video, action) else tabletOffer = TabletOffer(video, copy, action)
    }

    fun answerTabletOffer(useTabletCopy: Boolean) {
        val offer = tabletOffer ?: return
        tabletOffer = null
        request(if (useTabletCopy) offer.tabletCopy else offer.video, offer.action)
    }

    fun dismissTabletOffer() {
        tabletOffer = null
    }

    /** A request from the YouTube screen. Play now goes to Now Playing; the box is cleared for the next one. */
    fun request(chosen: Track, action: RequestAction) {
        // A pasted link doesn't say how long it is; it's known if it was requested before.
        val known = if (chosen.isYouTube && chosen.durationSec == 0) recentRequests.find { it.id == chosen.id }?.durationSec ?: 0 else 0
        val track = if (known > 0) chosen.copy(durationSec = known) else chosen
        when (action) {
            RequestAction.PLAY_NOW -> {
                playNow(track)
                open(Screen.NOW_PLAYING)
            }
            RequestAction.NEXT -> playNext(track)
            RequestAction.QUEUE -> addToQueue(track)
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
                    queue.noInternet()
                    message = "No internet, so YouTube can't be searched"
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

    /** Whether the app is on screen: YouTube may only play while its video can be seen. */
    fun setAppOnScreen(onScreen: Boolean) {
        container.youTube.setOnScreen(onScreen)
        // The phone link page runs from when the app first opens (and starts again if it failed).
        if (onScreen) container.phoneServer.start()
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
        val week = row.number.weekEnding
        numberOneBusy = week
        viewModelScope.launch {
            when (val found = container.numberOneSongs.track(row.number)) {
                is NumberOneSongs.Found.Song -> {
                    if (action == RequestAction.PLAY_NOW) numberOnesShown = false
                    request(found.track, action)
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

    fun openPhoneLink() {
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
            phonePage = PhonePage(address?.let(link::pageAddress), address?.let { link.pageLink(it, secret) })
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

    // ---------------------------------------------------------------- settings and transfers (made up)

    fun updateSettings(newSettings: SettingsState) {
        val old = settings
        viewModelScope.launch {
            if (newSettings.noRepeatHours != old.noRepeatHours) container.settings.setNoRepeatHours(newSettings.noRepeatHours)
            if (newSettings.loudnessTargetLufs != old.loudnessTargetLufs) {
                container.settings.setLoudnessTarget(newSettings.loudnessTargetLufs)
            }
            if (newSettings.limiterCeilingDb != old.limiterCeilingDb) container.settings.setLimiterCeiling(newSettings.limiterCeilingDb)
        }
        madeUpSettings = newSettings
    }

    fun send(songCount: Int, device: String) {
        if (transfer != null) return
        val totalMb = songCount * 7
        viewModelScope.launch {
            for (step in 0..20) {
                transfer = TransferProgress(device, songCount, totalMb, step / 20f)
                delay(150)
            }
            transfer = null
            message = "Pretend only: sending songs comes in phase 7"
        }
    }

    companion object {
        /** Long enough for the tick to be drawn before Up Next is rebuilt. */
        private const val TICK_DELAY_MS = 120L

        private const val UNLOCK_MILLIS = 5 * 60 * 1000L

        /** Bigger than any playlist file (the owner's 3,528-song XSPF is 1.7 MB). */
        private const val MAX_PLAYLIST_FILE = 20 * 1024 * 1024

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

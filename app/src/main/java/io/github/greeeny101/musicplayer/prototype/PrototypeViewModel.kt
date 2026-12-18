package io.github.greeeny101.musicplayer.prototype

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.greeeny101.musicplayer.model.Decade
import io.github.greeeny101.musicplayer.model.EQ_BAND_LABELS
import io.github.greeeny101.musicplayer.model.MixPreset
import io.github.greeeny101.musicplayer.model.PlaySource
import io.github.greeeny101.musicplayer.model.Playlist
import io.github.greeeny101.musicplayer.model.QueueItem
import io.github.greeeny101.musicplayer.model.Track
import io.github.greeeny101.musicplayer.model.TrackSource
import io.github.greeeny101.musicplayer.model.YouTubeResult
import io.github.greeeny101.musicplayer.ui.Screen
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import kotlin.random.Random

data class PinRequest(val reason: String, val onUnlocked: () -> Unit)

data class SettingsState(
    val youTubeApiKey: String = "",
    val loudnessTargetLufs: Float = -14f,
    val limiterCeilingDb: Float = -1f,
    val noRepeatHours: Int = 3,
    val deviceName: String = "Bar tablet 1",
)

data class TransferProgress(
    val device: String,
    val songCount: Int,
    val totalMb: Int,
    val progress: Float,
)

/**
 * In-memory stand-in for the real app (phase 1 prototype): made-up songs, a timer instead of
 * audio, and a simple weighted random mix. Nothing is saved. Replaced piece by piece from phase 2.
 */
class PrototypeViewModel : ViewModel() {

    // Navigation and appearance
    var screen by mutableStateOf(Screen.NOW_PLAYING)
        private set
    var darkTheme by mutableStateOf(true)
        private set

    // Owner PIN
    var isUnlocked by mutableStateOf(false)
        private set
    private var unlockedUntil = 0L
    var pinRequest by mutableStateOf<PinRequest?>(null)
        private set

    // Library and playlists
    var library by mutableStateOf(FakeData.songs)
        private set
    var playlists by mutableStateOf(FakeData.playlists)
        private set
    var selection by mutableStateOf<Set<String>>(emptySet())
        private set

    // Playback
    var current by mutableStateOf<QueueItem?>(null)
        private set
    var isPlaying by mutableStateOf(false)
        private set
    var positionSec by mutableIntStateOf(0)
        private set
    var upNext by mutableStateOf<List<QueueItem>>(emptyList())
        private set
    var source by mutableStateOf<PlaySource>(PlaySource.Everything)
        private set

    // Mix
    var mix by mutableStateOf(FakeData.presets.first().mix)
        private set
    var presets by mutableStateOf(FakeData.presets)
        private set
    var presetName by mutableStateOf<String?>(FakeData.presets.first().name)
        private set
    var presetEdited by mutableStateOf(false)
        private set

    // Sound
    var volume by mutableFloatStateOf(0.7f)
        private set
    var songTrimDb by mutableIntStateOf(0)
        private set
    var eqBands by mutableStateOf(flatEq())
        private set
    var usingRememberedSound by mutableStateOf(false)
        private set
    private val rememberedSound = mutableMapOf<String, Pair<Int, List<Float>>>()

    // YouTube
    var youTubeQuery by mutableStateOf("")
        private set
    var youTubeResults by mutableStateOf<List<YouTubeResult>>(emptyList())
        private set
    var searchesLeft by mutableIntStateOf(92)
        private set

    // Settings and transfers
    var settings by mutableStateOf(SettingsState())
        private set
    var transfer by mutableStateOf<TransferProgress?>(null)
        private set
    val otherDevices = FakeData.otherDevices
    val receiveCode = "4821"

    // One-off messages for the snackbar
    var message by mutableStateOf<String?>(null)
        private set

    private val history = ArrayDeque<QueueItem>()
    private val recentlyPlayed = ArrayDeque<String>()
    private var playlistCursor = 0
    private var nextKey = 0L
    private val random = Random(17)

    val genres: List<String> get() = library.mapNotNull { it.effectiveGenre }.distinct().sorted()

    init {
        refillUpNext()
        advance()
        viewModelScope.launch {
            while (true) {
                delay(1_000)
                tick()
            }
        }
    }

    // ---------------------------------------------------------------- navigation

    fun open(target: Screen) {
        if (target == Screen.SETTINGS) requirePin("Open settings") { screen = Screen.SETTINGS } else screen = target
    }

    fun back() {
        screen = if (screen == Screen.FIX_INFO) Screen.LIBRARY else Screen.NOW_PLAYING
    }

    fun changeTheme(dark: Boolean) {
        darkTheme = dark
    }

    fun announce(text: String) {
        message = text
    }

    fun consumeMessage() {
        message = null
    }

    // ---------------------------------------------------------------- owner PIN

    /** Runs [action] straight away if unlocked, otherwise after the owner types the PIN. */
    fun requirePin(reason: String, action: () -> Unit) {
        if (isUnlocked) action() else pinRequest = PinRequest(reason, action)
    }

    /** Returns false if the PIN is wrong. */
    fun submitPin(pin: String): Boolean {
        val request = pinRequest ?: return false
        if (pin != PROTOTYPE_PIN) return false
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

    // ---------------------------------------------------------------- playback

    fun togglePlay() {
        if (current == null) advance()
        isPlaying = current != null && !isPlaying
    }

    fun skipNext() = advance()

    fun skipPrevious() {
        if (positionSec > 5 || history.isEmpty()) {
            positionSec = 0
            return
        }
        val previous = history.removeLast()
        current?.let {
            upNext = listOf(it.copy(key = nextKey++)) + upNext
            trimUpNext()
        }
        load(previous)
    }

    fun seek(sec: Int) {
        positionSec = sec.coerceIn(0, current?.track?.durationSec ?: 0)
    }

    fun removeFromUpNext(key: Long) {
        upNext = upNext.filterNot { it.key == key }
        refillUpNext()
    }

    fun reshuffle() {
        refillUpNext(regenerate = true)
        message = "Up next reshuffled"
    }

    fun chooseSource(newSource: PlaySource, announce: Boolean = true) {
        source = newSource
        playlistCursor = 0
        refillUpNext(regenerate = true)
        if (announce) message = "Playing from ${sourceName(newSource)}"
    }

    /**
     * Ticks or unticks one playlist in the Now Playing source menu. Unticking the last one goes back to
     * everything. No message, because the menu is still open and Up Next shows the change.
     */
    fun toggleSourcePlaylist(id: String) {
        val current = source as? PlaySource.FromPlaylists
        val ids = current?.playlistIds.orEmpty().let { if (id in it) it - id else it + id }
        val next = if (ids.isEmpty()) PlaySource.Everything else PlaySource.FromPlaylists(ids, current?.shuffle ?: true)
        chooseSource(next, announce = false)
    }

    fun isSourcePlaylist(id: String): Boolean = (source as? PlaySource.FromPlaylists)?.playlistIds?.contains(id) == true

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
        advance()
        isPlaying = true
        screen = Screen.NOW_PLAYING
    }

    fun playlistName(id: String): String = playlists.find { it.id == id }?.name ?: "playlist"

    // ---------------------------------------------------------------- requests

    fun playNow(track: Track) {
        insertRequests(listOf(track), atFront = true)
        advance()
        isPlaying = true
        message = "Playing ${track.title} now"
    }

    fun playNext(track: Track) = queueTracks(listOf(track), next = true)

    fun addToQueue(track: Track) = queueTracks(listOf(track), next = false)

    fun queueTracks(tracks: List<Track>, next: Boolean) {
        if (tracks.isEmpty()) return
        insertRequests(tracks, atFront = next)
        val what = if (tracks.size == 1) tracks.first().title else "${tracks.size} songs"
        message = if (next) "$what will play next" else "$what added to the queue"
    }

    fun youTubeTrack(result: YouTubeResult) = Track(
        id = "yt:${result.videoId}",
        title = result.title,
        artist = result.channel,
        durationSec = result.durationSec,
        source = TrackSource.YOUTUBE,
    )

    private fun insertRequests(tracks: List<Track>, atFront: Boolean) {
        val ids = tracks.map { it.id }.toSet()
        val list = upNext.filterNot { !it.isRequest && it.track.id in ids }.toMutableList()
        val at = if (atFront) 0 else list.indexOfLast { it.isRequest } + 1
        list.addAll(at, tracks.map { QueueItem(nextKey++, it, isRequest = true) })
        upNext = list
        trimUpNext()
    }

    // ---------------------------------------------------------------- mix

    fun setFader(decade: Decade, percent: Int) {
        val snapped = ((percent / 5f).roundToInt() * 5).coerceIn(0, 100)
        if (mix.faders[decade] == snapped) return
        mix = mix.copy(faders = mix.faders + (decade to snapped))
        presetEdited = true
        refillUpNext(regenerate = true)
    }

    fun toggleGenre(genre: String) {
        val skipped = mix.skippedGenres
        mix = mix.copy(skippedGenres = if (genre in skipped) skipped - genre else skipped + genre)
        presetEdited = true
        refillUpNext(regenerate = true)
    }

    fun playAllGenres() {
        if (mix.skippedGenres.isEmpty()) return
        mix = mix.copy(skippedGenres = emptySet())
        presetEdited = true
        refillUpNext(regenerate = true)
    }

    fun applyPreset(preset: MixPreset) {
        mix = preset.mix
        presetName = preset.name
        presetEdited = false
        refillUpNext(regenerate = true)
        message = "Mix: ${preset.name}"
    }

    fun savePreset(name: String) {
        val clean = name.trim()
        if (clean.isEmpty()) return
        presets = presets.filterNot { it.name == clean } + MixPreset(clean, mix)
        presetName = clean
        presetEdited = false
        message = "Saved preset \"$clean\""
    }

    // ---------------------------------------------------------------- sound

    fun changeVolume(value: Float) {
        volume = value.coerceIn(0f, 1f)
    }

    fun nudgeTrim(deltaDb: Int) = setTrim(songTrimDb + deltaDb)

    fun setTrim(db: Int) {
        songTrimDb = db.coerceIn(-12, 6)
    }

    fun setEqBand(index: Int, db: Float) {
        val snapped = ((db * 2).roundToInt() / 2f).coerceIn(-12f, 12f)
        eqBands = eqBands.toMutableList().also { it[index] = snapped }
    }

    fun applyEqPreset(values: List<Float>) {
        eqBands = values
    }

    fun rememberSoundForSong() {
        val track = current?.track ?: return
        rememberedSound[track.id] = songTrimDb to eqBands
        usingRememberedSound = true
        message = "Saved for ${track.title}. It will sound like this every time it plays."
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
        library = library.map { if (it.id in ids) it.copy(hidden = hidden) else it }
        if (hidden) {
            upNext = upNext.filterNot { !it.isRequest && it.track.id in ids }
            refillUpNext()
        }
        val what = if (ids.size == 1) "1 song" else "${ids.size} songs"
        message = if (hidden) "$what hidden from the mix" else "$what back in the mix"
    }

    fun deleteSongs(ids: Set<String>) = requirePin("Delete ${ids.size} song(s) from this tablet") {
        library = library.filterNot { it.id in ids }
        playlists = playlists.map { p -> p.copy(trackIds = p.trackIds.filterNot { it in ids }) }
        upNext = upNext.filterNot { it.track.id in ids }
        selection = selection - ids
        if (current?.track?.id in ids) advance() else refillUpNext()
        message = "Deleted ${ids.size} song(s)"
    }

    fun setInfo(ids: Set<String>, decade: Decade?, genre: String?, announce: Boolean = true) {
        library = library.map {
            if (it.id in ids) {
                it.copy(decadeOverride = decade ?: it.decadeOverride, genreOverride = genre ?: it.genreOverride)
            } else {
                it
            }
        }
        if (announce) message = "Updated ${ids.size} song(s)"
    }

    fun addToPlaylist(ids: Collection<String>, playlistId: String) {
        playlists = playlists.map { p ->
            if (p.id == playlistId) p.copy(trackIds = p.trackIds + ids.filterNot { it in p.trackIds }) else p
        }
        message = "Added ${ids.size} song(s) to ${playlistName(playlistId)}"
    }

    // ---------------------------------------------------------------- playlists

    fun createPlaylist(name: String) {
        val clean = name.trim()
        if (clean.isEmpty()) return
        playlists = playlists + Playlist("p${nextKey++}", clean, emptyList())
        message = "Created \"$clean\""
    }

    fun deletePlaylist(id: String) = requirePin("Delete a playlist") {
        val name = playlistName(id)
        playlists = playlists.filterNot { it.id == id }
        (source as? PlaySource.FromPlaylists)?.takeIf { id in it.playlistIds }?.let { s ->
            val rest = s.playlistIds - id
            chooseSource(if (rest.isEmpty()) PlaySource.Everything else s.copy(playlistIds = rest), announce = false)
        }
        message = "Deleted \"$name\""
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
        val trackIds = ordered.flatMap { it.trackIds }.distinct()
        val youTubeCount = chosen.sumOf { it.youTubeCount }
        val songs = trackIds.size + youTubeCount
        if (target != null) {
            val added = songs - target.trackIds.size - target.youTubeCount
            playlists = playlists.map { if (it.id == target.id) it.copy(trackIds = trackIds, youTubeCount = youTubeCount) else it }
            val what = if (added == 1) "1 song" else "$added songs"
            message = "Added $what to \"${target.name}\". It now has $songs."
        } else {
            val clean = newName.trim()
            if (clean.isEmpty()) return
            playlists = playlists + Playlist("p${nextKey++}", clean, trackIds, youTubeCount = youTubeCount)
            message = "Created \"$clean\" with $songs songs"
        }
    }

    fun importVlcPlaylist() {
        message = "In the real app this opens the file picker to choose a VLC playlist (phase 6)"
    }

    fun importYouTubePlaylist(link: String): Boolean {
        if (!PLAYLIST_LINK.containsMatchIn(link)) return false
        val onTablet = library.shuffled(random).take(8).map { it.id }
        playlists = playlists + Playlist("p${nextKey++}", "Imported from YouTube", onTablet, youTubeCount = 4)
        message = "Imported 12 songs: 8 are on this tablet, 4 will play from YouTube"
        return true
    }

    // ---------------------------------------------------------------- YouTube

    fun changeYouTubeQuery(query: String) {
        youTubeQuery = query
    }

    fun searchYouTube() {
        if (youTubeQuery.isBlank()) return
        if (searchesLeft == 0) {
            message = "No searches left today. Paste a link instead."
            return
        }
        youTubeResults = FakeData.youTubeResults(youTubeQuery)
        searchesLeft--
    }

    /** A pasted link becomes a track, or null if it isn't a YouTube video link. */
    fun trackFromLink(link: String): Track? {
        val id = VIDEO_LINK.find(link)?.groupValues?.get(1) ?: return null
        return Track(
            id = "yt:$id",
            title = "YouTube video $id",
            artist = "Pasted link",
            durationSec = 215,
            source = TrackSource.YOUTUBE,
        )
    }

    // ---------------------------------------------------------------- settings and transfers

    fun updateSettings(newSettings: SettingsState) {
        settings = newSettings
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
            message = "Sent $songCount songs to $device. They arrive there as a new playlist."
        }
    }

    // ---------------------------------------------------------------- internals

    private fun tick() {
        if (isUnlocked && System.currentTimeMillis() > unlockedUntil) {
            isUnlocked = false
            if (screen == Screen.SETTINGS) screen = Screen.NOW_PLAYING
        }
        val item = current ?: return
        if (!isPlaying) return
        if (positionSec + 1 >= item.track.durationSec) advance() else positionSec += 1
    }

    private fun advance() {
        current?.let {
            history.addLast(it)
            if (history.size > 50) history.removeFirst()
            recentlyPlayed.addLast(it.track.id)
            while (recentlyPlayed.size > NO_REPEAT_COUNT) recentlyPlayed.removeFirst()
        }
        if (upNext.isEmpty()) refillUpNext()
        val next = upNext.firstOrNull()
        upNext = upNext.drop(1)
        load(next)
        refillUpNext()
    }

    private fun load(item: QueueItem?) {
        current = item
        positionSec = 0
        val saved = item?.let { rememberedSound[it.track.id] }
        songTrimDb = saved?.first ?: 0
        eqBands = saved?.second ?: flatEq()
        usingRememberedSound = saved != null
    }

    private fun pool(): List<Track> {
        val s = source
        val base = if (s is PlaySource.FromPlaylists) {
            s.playlistIds.flatMap { pid -> playlists.find { it.id == pid }?.trackIds.orEmpty() }
                .distinct()
                .mapNotNull { id -> library.find { it.id == id } }
        } else {
            library
        }
        return base.filter { !it.hidden }
    }

    private fun weight(track: Track): Int {
        val genre = track.effectiveGenre
        if (genre != null && genre in mix.skippedGenres) return 0
        return mix.faders[track.decade] ?: 0
    }

    private fun pick(exclude: Set<String>): Track? {
        val s = source
        val pool = pool()
        if (pool.isEmpty()) return null
        if (s is PlaySource.FromPlaylists && !s.shuffle) {
            repeat(pool.size) {
                val track = pool[playlistCursor % pool.size]
                playlistCursor++
                if (weight(track) > 0 && track.id !in exclude) return track
            }
            return null
        }
        val weighted = pool.filter { it.id !in exclude }.map { it to weight(it) }.filter { it.second > 0 }
        if (weighted.isEmpty()) return null
        var r = random.nextInt(weighted.sumOf { it.second })
        for ((track, w) in weighted) {
            if (r < w) return track
            r -= w
        }
        return weighted.last().first
    }

    /** Tops Up Next back up to 10. [regenerate] replaces the random songs but keeps requests. */
    private fun refillUpNext(regenerate: Boolean = false) {
        val result = (if (regenerate) upNext.filter { it.isRequest } else upNext).toMutableList()
        if (regenerate) {
            val pool = pool()
            playlistCursor = pool.indexOfFirst { it.id == current?.track?.id } + 1
        }
        while (result.size < UP_NEXT_SIZE) {
            val taken = buildSet {
                current?.let { add(it.track.id) }
                result.forEach { add(it.track.id) }
            }
            val track = pick(taken + recentlyPlayed) ?: pick(taken) ?: break
            result += QueueItem(nextKey++, track, isRequest = false)
        }
        upNext = result
    }

    /** Requests can push Up Next past 10; drop random songs from the end to make room. */
    private fun trimUpNext() {
        val list = upNext.toMutableList()
        while (list.size > UP_NEXT_SIZE) {
            val i = list.indexOfLast { !it.isRequest }
            if (i < 0) break
            list.removeAt(i)
        }
        upNext = list
    }

    companion object {
        const val UP_NEXT_SIZE = 10
        const val PROTOTYPE_PIN = "1234"
        private const val UNLOCK_MILLIS = 5 * 60 * 1000L
        private const val NO_REPEAT_COUNT = 20

        val EQ_PRESETS: Map<String, List<Float>> = linkedMapOf(
            "Flat" to flatEq(),
            "More bass" to listOf(6f, 5f, 4f, 2f, 0f, 0f, 0f, 0f, 0f, 0f),
            "Less bass" to listOf(-6f, -5f, -3f, -1f, 0f, 0f, 0f, 0f, 0f, 0f),
            "Less harsh" to listOf(0f, 0f, 0f, 0f, 0f, -1f, -3f, -4f, -3f, -2f),
            "More vocals" to listOf(-2f, -1f, 0f, 1f, 2f, 3f, 3f, 2f, 0f, 0f),
        )

        private fun flatEq() = List(EQ_BAND_LABELS.size) { 0f }

        private val VIDEO_LINK =
            Regex("""(?:youtube\.com/(?:watch\?(?:\S*&)?v=|shorts/|live/)|youtu\.be/)([A-Za-z0-9_-]{11})""")
        private val PLAYLIST_LINK = Regex("""youtube\.com/\S*[?&]list=([A-Za-z0-9_-]+)""")
    }
}

package io.github.greeeny101.musicplayer.playback

import android.os.SystemClock
import android.util.Log
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import io.github.greeeny101.musicplayer.audio.SoundControl
import io.github.greeeny101.musicplayer.data.Session
import io.github.greeeny101.musicplayer.library.RemovedForGood
import io.github.greeeny101.musicplayer.mix.Everything
import io.github.greeeny101.musicplayer.mix.MixEngine
import io.github.greeeny101.musicplayer.playlists.InOrder
import io.github.greeeny101.musicplayer.model.MixPreset
import io.github.greeeny101.musicplayer.model.MixSettings
import io.github.greeeny101.musicplayer.model.PlaySource
import io.github.greeeny101.musicplayer.model.Playlist
import io.github.greeeny101.musicplayer.model.QueueItem
import io.github.greeeny101.musicplayer.model.Track
import io.github.greeeny101.musicplayer.model.YouTubeVideo
import io.github.greeeny101.musicplayer.mix.MixCodec
import io.github.greeeny101.musicplayer.playlists.PlaylistRules
import io.github.greeeny101.musicplayer.playlists.SongFinder
import io.github.greeeny101.musicplayer.youtube.SearchAllowance
import io.github.greeeny101.musicplayer.youtube.TabletMatch
import io.github.greeeny101.musicplayer.youtube.YouTubeController
import java.time.LocalDate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * What's playing, what plays next, and the player itself. It lives as long as the app (not a screen),
 * so the music carries on when staff switch apps. Use it from the main thread only.
 *
 * The player only ever holds two songs, the one playing and the next one, so Up Next can change freely:
 * when the next song starts, this moves the queue along and lines up the one after.
 *
 * When the app opens it carries on where it left off ([loadSession]), paused.
 *
 * It also tells the sound chain ([SoundControl]) how to treat the song playing and the next one:
 * their loudness for auto-level, "this song" volume and EQ. A song with a remembered sound starts with it.
 *
 * YouTube songs play in [YouTubeController]'s video instead of the player (phase 5): while one is current the
 * player is emptied, and when it ends the player takes over again. The player never holds a YouTube song, so
 * when one is next the player holds only the song playing. YouTube only plays while the app is on screen;
 * when it isn't, the mix carries on with the next song from the tablet and YouTube requests wait at the top.
 */
class QueueController(
    private val scope: CoroutineScope,
    private val songs: StateFlow<List<Track>?>,
    private val playlists: StateFlow<List<Playlist>>,
    /** Songs removed for good, which the mix never picks; null until the list has been read. */
    private val removed: StateFlow<RemovedForGood?>,
    firstMix: MixPreset,
    private val loadSession: suspend () -> Session?,
    /** The "don't repeat a song within" setting. */
    private val noRepeatHours: () -> Int,
    private val onTrackStarted: (QueueItem) -> Unit,
    private val sound: SoundControl,
    private val youTube: YouTubeController,
    /** Finds playlist songs not on the tablet whose video isn't known yet (step 6c). */
    private val finder: SongFinder? = null,
    private val engine: MixEngine = MixEngine(),
) {
    /**
     * Something staff should know about; [video] adds an "Open in YouTube" button, and [undo] an Undo button for
     * songs just removed for good (its token, see [RemoveForGood]).
     */
    data class Notice(val text: String, val video: YouTubeVideo? = null, val undo: Long? = null)

    data class State(
        val current: QueueItem? = null,
        /** Whether music should be playing (also true while a song loads). */
        val playing: Boolean = false,
        val upNext: List<QueueItem> = emptyList(),
        val mix: MixSettings,
        /** The preset the mix came from, and whether it has been changed since. */
        val presetName: String? = null,
        val presetEdited: Boolean = false,
        val source: PlaySource = PlaySource.Everything,
        /** The VOLUME fader, 0–1. */
        val volume: Float = 0.7f,
        /**
         * "Quieter/louder until the next song", in dB (−12 to +6; + can go past full volume). Back to 0, or
         * to the song's remembered volume, when the song changes.
         */
        val trimDb: Int = 0,
        /** The EQ for the song playing, in dB per band; flat or remembered when the song changes. */
        val eqBands: List<Float> = SoundControl.FLAT,
        /** False until the last session has been put back (the screens show "Loading" until then). */
        val restored: Boolean = false,
        /**
         * YouTube failed for lack of internet (step 9a): the mix picks only tablet songs and YouTube requests wait,
         * until YouTube works again (checked every 5 minutes). Shown beside Up Next.
         */
        val offline: Boolean = false,
    )

    private val _state = MutableStateFlow(State(mix = firstMix.mix, presetName = firstMix.name))
    val state: StateFlow<State> = _state.asStateFlow()

    private val _messages = MutableSharedFlow<Notice>(extraBufferCapacity = 8)

    /** Things staff should know about, e.g. a song that couldn't be played. */
    val messages: SharedFlow<Notice> = _messages

    private var player: Player? = null
    private var resumePositionMs = 0L
    private val history = PlayedSongs(HISTORY_SIZE)
    private var playlistCursor = 0
    private var nextKey = 0L
    private var errorsInARow = 0
    private var lastStartedKey: Long? = null
    private var youTubeVolume = -1

    /** Songs kept out of Everything, as last seen (to notice when that changes). */
    private var keptOut: Set<String> = emptySet()

    /** Everything as last built, and what from: built again when the library, a playlist, the removed songs or the day change. */
    private var everythingFrom: EverythingFrom? = null
    private var everythingPool = Everything.Pool(emptyList(), emptySet())

    /** Waits for the internet to come back while [State.offline]. */
    private var offlineCheck: Job? = null

    /**
     * When playlist YouTube songs last started, for the no-repeat rule (tablet songs keep theirs in the database).
     * Only while the app is open.
     */
    private val youTubePlayedAt = HashMap<String, Long>()

    /** Songs to find being searched for now, by id. */
    private val finding = HashSet<String>()

    /**
     * Songs looked for today, left out of the mix as songs to find: ones that couldn't be looked for (no
     * internet…) until tomorrow (Google's day), and found or not-on-YouTube ones until their playlist reloads.
     */
    private val notToday = HashSet<String>()
    private var notTodayDay = ""

    /**
     * Until when (elapsed time) the mix leaves songs to find alone, after a search failed though there is internet: a busy
     * playlist would otherwise run through all of its songs to find, one failed search after another.
     */
    private var findsPausedUntil = 0L

    /** Requests whose search failed while they waited in Up Next: looked for once more when it's their turn. */
    private val tryAtTurn = HashSet<String>()

    /** False until the last session has been put back, so it isn't saved over before then. */
    val restored: Boolean get() = _state.value.restored

    init {
        scope.launch {
            val saved = loadSession()
            removed.filterNotNull().first() // or a removed song could be picked in the first moments
            restore(saved, songs.filterNotNull().first())
            keptOut = everything().keptOut
            edit { it.copy(restored = true) }
            leaveSongList()
            songs.collect { if (it != null) onLibraryChanged(it) }
        }
        // A playlist being played may have gained or lost songs. Random songs that have just been kept out of
        // Everything leave Up Next (requests stay), and the gaps are filled.
        scope.launch {
            playlists.collect {
                if (!restored) return@collect
                leaveSongList()
                val now = everything().keptOut
                val added = now - keptOut
                keptOut = now
                if (added.isNotEmpty()) passOverKeptOut()
                if (added.isNotEmpty() && _state.value.source == PlaySource.Everything) {
                    edit { s -> s.copy(upNext = s.upNext.filterNot { !it.isRequest && it.track.id in added }) }
                }
                refill()
            }
        }
        // Tidies every artist name once, in the background, so the first pick from a long playlist doesn't
        // hold up the screen (MixEngine remembers them); the same for the keys kept-out songs are matched by,
        // and for the titles and artists the YouTube screen and phone page look through as each letter is typed.
        scope.launch(Dispatchers.Default) {
            playlists.collect { lists ->
                lists.forEach { list ->
                    list.videos.values.forEach {
                        MixEngine.artistKey(it.artist)
                        RemovedForGood.warm(it) // Everything.keys too
                        if (!list.isSongList) TabletMatch.warm(it)
                    }
                }
            }
        }
        scope.launch(Dispatchers.Default) {
            songs.filterNotNull().collect { library ->
                library.forEach {
                    MixEngine.artistKey(it.artist)
                    Everything.keys(it)
                    TabletMatch.warm(it)
                }
            }
        }
    }

    /** What Everything plays now (see [Everything]), built again only when something it depends on changed. */
    private fun everything(): Everything.Pool {
        val library = songs.value.orEmpty()
        val lists = playlists.value
        val gone = removedNow()
        val today = PlaylistRules.dayOf(LocalDate.now())
        val from = everythingFrom
        if (from == null || from.library !== library || from.playlists !== lists || from.removed !== gone || from.today != today) {
            everythingPool = Everything.build(library, lists, today, gone)
            everythingFrom = EverythingFrom(library, lists, gone, today)
        }
        return everythingPool
    }

    private class EverythingFrom(val library: List<Track>, val playlists: List<Playlist>, val removed: RemovedForGood, val today: Int)

    private fun removedNow(): RemovedForGood = removed.value ?: NOTHING_REMOVED

    /** How many songs Everything has (hidden ones aren't counted), for the Source dialog. */
    fun everythingSize(): Int = everything().songs.count { !it.hidden }

    private fun edit(block: (State) -> State) {
        val s = block(_state.value)
        _state.value = s
        findAhead(s)
        pushSound(s)
        youTube.setNeeded(s.current?.track?.isYouTube == true || s.upNext.firstOrNull()?.track?.isYouTube == true)
        val volume = youTubeVolume(s)
        if (volume != youTubeVolume) {
            youTubeVolume = volume
            youTube.setVolume(volume)
        }
    }

    private val State.onYouTube: Boolean get() = current?.track?.isYouTube == true

    /** The sound chain only needs the song playing and the next one (the player holds no others). */
    private fun pushSound(s: State) {
        val songs = HashMap<String, SoundControl.SongSound>(4)
        s.current?.let { songs[it.key.toString()] = SoundControl.SongSound(it.track.loudnessLufs, s.trimDb.toFloat(), s.eqBands) }
        s.upNext.firstOrNull()?.let { next ->
            val saved = next.track.savedSound
            songs[next.key.toString()] = SoundControl.SongSound(
                next.track.loudnessLufs,
                (saved?.trimDb ?: 0).toFloat(),
                saved?.eq ?: SoundControl.FLAT,
            )
        }
        sound.songs = songs
        sound.currentKey = s.current?.key?.toString()
    }

    /** A song starts with its remembered volume and EQ, or with none. */
    private fun State.startingSound(): State {
        val saved = current?.track?.savedSound
        return copy(trimDb = saved?.trimDb ?: 0, eqBands = saved?.eq ?: SoundControl.FLAT)
    }

    // ------------------------------------------------------------------ the player (PlaybackService)

    fun attach(p: Player) {
        player = p
        p.addListener(listener)
        applyVolume()
        // A YouTube song carries on in its video; the player is lined up when it ends.
        if (!_state.value.onYouTube) loadIntoPlayer(resumePositionMs, _state.value.playing)
    }

    fun detach(p: Player) {
        if (player !== p) return
        p.removeListener(listener)
        player = null
        if (_state.value.onYouTube) return
        resumePositionMs = p.currentPosition
        edit { it.copy(playing = false) }
    }

    fun positionMs(): Long = when {
        _state.value.onYouTube -> youTube.positionMs()
        else -> player?.currentPosition ?: resumePositionMs
    }

    // ------------------------------------------------------------------ transport

    fun togglePlay() = setPlaying(!_state.value.playing)

    fun setPlaying(play: Boolean) {
        val p = player
        if (_state.value.current?.track?.toFind == true) {
            // Still being looked for on YouTube: it plays (or not) once found.
            edit { it.copy(playing = play) }
            return
        }
        if (_state.value.onYouTube) {
            if (play && !youTube.onScreen) return
            edit { it.copy(playing = play) }
            if (play) youTube.play() else youTube.pause()
            return
        }
        if (play && (_state.value.current == null || p?.playbackState == Player.STATE_ENDED)) {
            advance(play = true)
            return
        }
        edit { it.copy(playing = play && it.current != null) }
        if (p == null) return
        if (play && p.playbackState == Player.STATE_IDLE) p.prepare() // after an error
        p.playWhenReady = play
    }

    fun next(play: Boolean = _state.value.playing) {
        tryInternetAgain()
        advance(play)
    }

    /** A YouTube song's length, once its video says (pasted links don't), so it's saved with the song. */
    fun setYouTubeLength(key: Long, seconds: Int) {
        val current = _state.value.current?.takeIf { it.key == key && it.track.isYouTube } ?: return
        if (seconds <= 0 || current.track.durationSec == seconds) return
        edit { it.copy(current = current.copy(track = current.track.copy(durationSec = seconds))) }
    }

    /**
     * Back to the start of the song, or to the previous song if this one has only just started ([PlayedSongs] says
     * which that is). This one then goes to the top of Up Next, unless it's a random song left over from a kept-out
     * playlist that's no longer the source: it would play in the middle of Everything.
     */
    fun previous() {
        val s = _state.value
        val current = s.current
        val previous = if (current == null || positionMs() > 5_000) null else history.back()
        if (current == null || previous == null) {
            seekTo(0)
            return
        }
        val staysOut = !current.isRequest && history.isPassedOver(current)
        edit {
            val upNext = if (staysOut) it.upNext else withoutLastRandom(listOf(current.copy(key = nextKey++)) + it.upNext)
            it.copy(current = previous, upNext = upNext).startingSound()
        }
        loadIntoPlayer(0, s.playing)
    }

    /** After the source or the kept-out playlists changed: Previous passes over kept-out songs the source hasn't got. */
    private fun passOverKeptOut() {
        val s = _state.value
        val chosen = (s.source as? PlaySource.FromPlaylists)?.playlistIds.orEmpty()
        val inSource = playlists.value.filter { it.id in chosen }.flatMapTo(HashSet()) { it.trackIds }
        val keepsOut = everything().keepsOut
        history.passOver(s.current) { it.id !in inSource && keepsOut(it) }
    }

    fun seekTo(ms: Long) {
        resumePositionMs = ms
        if (_state.value.onYouTube) youTube.seekTo(ms) else player?.seekTo(ms)
    }

    // ------------------------------------------------------------------ Up Next

    /**
     * The first song plays straight away and the others go to the top of Up Next. If the first song is
     * already playing it carries on (and starts again only if it was paused), rather than restarting.
     */
    fun playNow(tracks: List<Track>): Requests.Outcome? {
        if (tracks.isEmpty()) return null
        val alreadyOn = tracks.first().id == _state.value.current?.track?.id
        val outcome = insertRequests(tracks, atFront = true)
        if (alreadyOn) {
            setPlaying(true)
            syncNextSlot()
        } else {
            tryInternetAgain()
            advance(play = true)
        }
        return outcome
    }

    /**
     * [next] puts the songs at the top of Up Next; otherwise they go at the bottom (decided 2026-12-19).
     * Songs already in Up Next aren't added twice: see [Requests].
     */
    fun queue(tracks: List<Track>, next: Boolean): Requests.Outcome {
        val outcome = insertRequests(tracks, atFront = next)
        syncNextSlot()
        return outcome
    }

    /** Shows [text] on the tablet, e.g. what a phone just asked for; [undo] adds an Undo button (see [Notice]). */
    fun announce(text: String, undo: Long? = null) {
        _messages.tryEmit(Notice(text, undo = undo))
    }

    /**
     * Moves a song within Up Next (see [Requests.move]); false if it isn't there any more. Moving a song into
     * or out of the top spot changes what the player lines up next, like Play next does.
     */
    fun move(key: Long, toIndex: Int): Boolean {
        val list = Requests.move(_state.value.upNext, key, toIndex) ?: return false
        edit { it.copy(upNext = list) }
        syncNextSlot()
        return true
    }

    fun remove(key: Long) {
        edit { it.copy(upNext = it.upNext.filterNot { q -> q.key == key }) }
        refill()
    }

    /**
     * A song tapped in Up Next › Play now (decided 2026-12-23): that one plays, as a request, and the songs
     * above it stay in Up Next. False if it isn't in Up Next any more (it may have started meanwhile).
     */
    fun playFromUpNext(key: Long): Boolean {
        if (!move(key, 0)) return false
        tryInternetAgain()
        advance(play = true)
        return true
    }

    /**
     * After Play now on [track]: why it's waiting at the top of Up Next instead, in words for staff; null when it isn't.
     */
    fun whyWaiting(track: Track): String? {
        val s = _state.value
        if (!track.isYouTube || s.current?.track?.id == track.id || s.upNext.none { it.track.id == track.id }) return null
        return if (s.offline) "${track.title} is waiting for the internet" else "${track.title} is waiting: it plays when MusicPlayer is on the tablet's screen"
    }

    // ------------------------------------------------------------------ removed for good

    /** What [dropRemoved] took out, so Undo can put it back: the song playing, and songs of Up Next with their places. */
    class Dropped(val current: QueueItem?, val upNext: List<IndexedValue<QueueItem>>)

    /**
     * Songs have just been removed for good ([just]: only those, not the whole list, so a "Play once anyway"
     * already in Up Next survives another song's removal): they leave Up Next, and if one is playing, the next
     * song plays. Previous doesn't bring them back either.
     */
    fun dropRemoved(just: RemovedForGood): Dropped {
        val s = _state.value
        val gone = s.upNext.withIndex().filter { just.matches(it.value.track) }
        val current = s.current?.takeIf { just.matches(it.track) }
        if (gone.isNotEmpty()) {
            val keys = gone.mapTo(HashSet()) { it.value.key }
            edit { it.copy(upNext = it.upNext.filterNot { item -> item.key in keys }) }
        }
        followPlaylistOrder()
        if (current != null) advance(play = s.playing) else if (gone.isNotEmpty()) refill()
        history.remove(just::matches)
        return Dropped(current, gone)
    }

    /**
     * Undo for [dropRemoved]: the songs go back to their places in Up Next, and the one that was playing to the
     * top. Returns whether that one plays next.
     */
    fun putBackDropped(dropped: Dropped): Boolean {
        val byId = songs.value.orEmpty().associateBy { it.id }
        fun fresh(item: QueueItem) = if (item.track.isYouTube) item else byId[item.track.id]?.let { item.copy(track = it) }
        val s = _state.value
        var list = s.upNext
        val there = (listOfNotNull(s.current) + list).mapTo(HashSet()) { it.track.id }
        var added = 0
        for ((place, item) in dropped.upNext) {
            val back = fresh(item)?.takeIf { there.add(it.track.id) } ?: continue
            list = list.toMutableList().apply { add(place.coerceAtMost(size), back) }
            added++
        }
        val top = dropped.current?.let(::fresh)?.takeIf { there.add(it.track.id) }?.copy(key = nextKey++)
        if (top != null) {
            list = listOf(top) + list
            added++
        }
        if (added == 0) return false
        repeat(added) { list = withoutLastRandom(list) } // the random songs that filled the gaps
        edit { it.copy(upNext = list) }
        followPlaylistOrder()
        syncNextSlot()
        return top != null
    }

    /** The song with [key]: playing, in Up Next, or played a moment ago (a phone's page can be a few seconds behind). */
    fun item(key: Long): QueueItem? {
        val s = _state.value
        return s.current?.takeIf { it.key == key } ?: s.upNext.find { it.key == key } ?: history.find(key)
    }

    /**
     * A playlist playing in order carries on after its last song in Up Next. [playlistCursor] counts places in the
     * pool, which move when a song leaves it or comes back, so without this a song would be missed or played twice.
     */
    private fun followPlaylistOrder() {
        val s = _state.value
        val source = s.source as? PlaySource.FromPlaylists ?: return
        if (source.shuffle) return
        val last = s.upNext.lastOrNull { !it.isRequest } ?: s.current ?: return
        val place = pool(source).indexOfFirst { it.id == last.track.id }
        if (place >= 0) playlistCursor = place + 1
    }

    enum class Reshuffled { DONE, NOW_SHUFFLED, ALL_REQUESTS }

    /**
     * New random songs in Up Next; requests stay where they are. A playlist playing in order (its Play button)
     * is shuffled first: rebuilt in order, Up Next came back exactly the same (found in the bar, 2026-12-21).
     */
    fun reshuffle(): Reshuffled {
        val s = _state.value
        if (s.upNext.isNotEmpty() && s.upNext.all { it.isRequest }) return Reshuffled.ALL_REQUESTS
        val source = s.source
        if (source is PlaySource.FromPlaylists && !source.shuffle) {
            edit { it.copy(source = source.copy(shuffle = true)) }
            refill(regenerate = true)
            return Reshuffled.NOW_SHUFFLED
        }
        refill(regenerate = true)
        return Reshuffled.DONE
    }

    /** [presetName] and [edited] are only shown, as the preset button's name and the dot on Save. */
    fun setMix(mix: MixSettings, presetName: String?, edited: Boolean) {
        val changed = mix != _state.value.mix
        edit { it.copy(mix = mix, presetName = presetName, presetEdited = edited) }
        if (changed) refill(regenerate = true)
    }

    /**
     * The song list was a playlist to choose until 2026-12-24, and a source that's a playlist plays kept-out songs
     * too (a Christmas song in July). A tablet that saved it as its source moves to Everything, or to the other
     * playlists ticked with it, with new random songs in Up Next; the song playing and requests stay.
     */
    private fun leaveSongList() {
        val songList = playlists.value.find { it.isSongList } ?: return
        val source = _state.value.source
        val without = source.without(songList.id)
        if (without != source) setSource(without)
    }

    fun setSource(source: PlaySource) {
        val changed = source != _state.value.source
        edit { it.copy(source = source) }
        if (changed) passOverKeptOut()
        playlistCursor = 0
        refill(regenerate = true)
    }

    // ------------------------------------------------------------------ volume

    fun setVolume(fader: Float) {
        edit { it.copy(volume = fader.coerceIn(0f, 1f)) }
        applyVolume()
    }

    /** On YouTube, + only goes back up to normal: YouTube's player can't go louder (decided 2026-12-20). */
    fun setTrim(db: Int) {
        edit { it.copy(trimDb = db.coerceIn(MIN_TRIM_DB, if (it.onYouTube) 0 else MAX_TRIM_DB)) }
    }

    fun setEqBand(index: Int, db: Float) {
        edit { it.copy(eqBands = it.eqBands.toMutableList().also { bands -> bands[index] = db }) }
    }

    fun setEq(bands: List<Float>) {
        edit { it.copy(eqBands = bands) }
    }

    /** Back to normal volume and a flat EQ (after "Forget saved sound"). */
    fun resetSound() {
        edit { it.copy(trimDb = 0, eqBands = SoundControl.FLAT) }
    }

    /**
     * The fader is squared so it feels even across its travel, like a mixing desk. "This song" volume is
     * applied in the sound chain instead, which can also turn up (the player's volume can only turn down).
     */
    private fun applyVolume() {
        val s = _state.value
        player?.volume = s.volume * s.volume
    }

    /** YouTube's own volume (0–100): the fader the same way, and "this song" turning it down. */
    private fun youTubeVolume(s: State): Int {
        val trim = if (s.onYouTube) s.trimDb.coerceAtMost(0) else 0
        return (100 * s.volume * s.volume * 10f.pow(trim / 20f)).roundToInt().coerceIn(0, 100)
    }

    // ------------------------------------------------------------------ internals

    private fun advance(play: Boolean) {
        if (play && (!youTube.onScreen || _state.value.offline)) letYouTubeWait()
        commitAdvance()
        loadIntoPlayer(0, play)
    }

    /**
     * YouTube can only play while the app is on screen, and with internet. If it can't, the next song from the
     * tablet plays instead and the YouTube songs stay at the top of Up Next, to play once it can (decided
     * 2026-12-21: the music never stops when staff leave the app; 2026-12-22: YouTube requests wait for the
     * internet). With no tablet song in Up Next, one is picked from the source, or from everything on the tablet.
     */
    private fun letYouTubeWait() {
        val s = _state.value
        val upNext = s.upNext
        val top = upNext.firstOrNull() ?: return
        if (!top.track.isYouTube) return
        val i = upNext.indexOfFirst { !it.track.isYouTube }
        val reordered = if (i >= 0) {
            listOf(upNext[i]) + upNext.filterIndexed { index, _ -> index != i }
        } else {
            val tablet = tabletSongInstead(s) ?: return
            listOf(QueueItem(nextKey++, tablet, isRequest = false)) + upNext
        }
        edit { it.copy(upNext = reordered) }
        // Offline, the note beside Up Next says so once, rather than a message at every song.
        if (top.isRequest && !s.offline) _messages.tryEmit(Notice("A YouTube request is waiting: it plays when MusicPlayer is on screen"))
    }

    // ------------------------------------------------------------------ no internet (step 9a)

    /**
     * YouTube failed for lack of internet: until it works again the mix picks only tablet songs (decided
     * 2026-12-22). Random YouTube songs leave Up Next for tablet ones; requests stay and wait. The internet is
     * checked every 5 minutes, and a YouTube song that starts, a search that works, or staff pressing Skip or Play now
     * once it's back ends it sooner.
     */
    private fun noInternet() {
        if (_state.value.offline) return
        Log.i(TAG, "No internet: tablet songs only until it's back")
        edit { s -> s.copy(offline = true, upNext = s.upNext.filterNot { !it.isRequest && it.track.isYouTube }) }
        refill()
        _messages.tryEmit(Notice("No internet, so songs from the tablet play until it's back"))
        offlineCheck?.cancel()
        offlineCheck = scope.launch {
            do delay(OFFLINE_RETRY_MS) while (!youTube.online())
            offlineCheck = null
            internetWorks()
        }
    }

    /**
     * Staff pressed Skip or Play now while [State.offline]: if Android says there's internet, YouTube is tried now rather
     * than at the next check. If it fails, the song waits again. Songs that change by themselves don't do this.
     */
    private fun tryInternetAgain() {
        if (_state.value.offline && youTube.online()) internetWorks()
    }

    /**
     * A YouTube search got no answer. One failed search doesn't mean there's no internet (found in the bar, 2026-12-31:
     * YouTube requests waited for it with the Wi-Fi fine), so that's checked first. Returns whether there's none.
     */
    suspend fun searchFailed(): Boolean {
        if (youTube.reachesInternet()) return false
        noInternet()
        return true
    }

    /** YouTube works (again): the mix may pick YouTube songs, and waiting requests can play. */
    fun internetWorks() {
        offlineCheck?.cancel()
        offlineCheck = null
        if (!_state.value.offline) return
        Log.i(TAG, "The internet is back")
        edit { it.copy(offline = false) }
    }

    /**
     * The song playing is a YouTube song that can't play (or be found) for lack of internet. A request goes back
     * to the top of Up Next to wait; a random one just makes way; a tablet song plays meanwhile. With no tablet
     * song to play at all, the request stays where it is, paused, rather than failing again and again.
     */
    private fun waitForInternet(failed: QueueItem) {
        noInternet()
        val s = _state.value
        if (s.upNext.none { !it.track.isYouTube } && tabletSongInstead(s) == null) {
            edit { it.copy(playing = false) }
            return
        }
        if (failed.isRequest) edit { it.copy(upNext = listOf(failed.copy(key = nextKey++)) + it.upNext) }
        advance(play = s.playing)
    }

    /** A random tablet song to play while YouTube can't, following the mix as far as possible. */
    private fun tabletSongInstead(s: State): Track? {
        val taken = buildSet {
            s.current?.let { add(it.track.id) }
            s.upNext.forEach { add(it.track.id) }
        }
        val cutoff = System.currentTimeMillis() - noRepeatHours() * HOUR_MS
        val artists = recentArtists(s.current, emptyList())
        for (pool in listOf(pool(s.source), pool(PlaySource.Everything))) {
            val tablet = pool.filterNot { it.isYouTube }
            val recent = tablet.filterTo(HashSet()) { (it.lastPlayedAt ?: 0L) > cutoff }.mapTo(HashSet()) { it.id }
            engine.pick(tablet, s.mix, taken, recent, artists)?.let { return it }
        }
        return null
    }

    /** The current song goes into the history and the first of Up Next becomes current. */
    private fun commitAdvance() {
        _state.value.current?.let(history::add)
        if (_state.value.upNext.isEmpty()) refill(sync = false)
        edit { it.copy(current = it.upNext.firstOrNull(), upNext = it.upNext.drop(1)).startingSound() }
        refill(sync = false)
    }

    private fun loadIntoPlayer(startMs: Long, play: Boolean) {
        val s = _state.value
        val current = s.current
        resumePositionMs = startMs
        if (current?.track?.toFind == true) {
            // Being looked for on YouTube (see findAhead): it's loaded when found, or skipped.
            player?.run {
                playWhenReady = false
                stop()
                clearMediaItems()
            }
            youTube.stop(stillNeeded = true)
            edit { it.copy(playing = play) }
            return
        }
        val video = current?.track?.video
        if (video != null) {
            player?.run {
                playWhenReady = false
                stop()
                clearMediaItems()
            }
            val canPlay = play && youTube.onScreen
            edit { it.copy(playing = canPlay) }
            youTube.load(current.key, video, startMs, canPlay, current.track.durationSec)
            return
        }
        youTube.stop(stillNeeded = s.upNext.firstOrNull()?.track?.isYouTube == true)
        edit { it.copy(playing = play && it.current != null) }
        val p = player ?: return
        if (current == null) {
            p.clearMediaItems()
            return
        }
        p.setMediaItems(listOfNotNull(current, nextForPlayer(s)).map(::mediaItem), 0, startMs)
        p.prepare()
        p.playWhenReady = play
    }

    /** The player only holds songs from the tablet; a YouTube song next is started by [advance] instead. */
    private fun nextForPlayer(s: State): QueueItem? = s.upNext.firstOrNull()?.takeUnless { it.track.isYouTube }

    /** Makes the player's "next song" match the top of Up Next. */
    private fun syncNextSlot() {
        val p = player ?: return
        if (p.mediaItemCount == 0 || _state.value.onYouTube) return
        val want = nextForPlayer(_state.value)
        val after = p.currentMediaItemIndex + 1
        val count = p.mediaItemCount
        if (want == null && count == after) return
        if (want != null && count == after + 1 && p.getMediaItemAt(after).mediaId == want.key.toString()) return
        if (count > after) p.removeMediaItems(after, count)
        if (want != null) p.addMediaItem(mediaItem(want))
    }

    private fun mediaItem(item: QueueItem): MediaItem = MediaItem.Builder()
        .setMediaId(item.key.toString())
        .setUri(item.track.uri)
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(item.track.title)
                .setArtist(item.track.artist)
                .setAlbumTitle(item.track.album)
                .build(),
        )
        .build()

    private val listener = object : Player.Listener {
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            val p = player ?: return
            val key = mediaItem?.mediaId?.toLongOrNull() ?: return
            val s = _state.value
            if (key == s.current?.key) return // our own reload
            if (key == s.upNext.firstOrNull()?.key) {
                // The next song has started, at the end of a song or from the notification's next button.
                commitAdvance()
                if (p.currentMediaItemIndex > 0) p.removeMediaItems(0, p.currentMediaItemIndex)
                syncNextSlot()
            } else {
                loadIntoPlayer(0, p.playWhenReady)
            }
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            // While YouTube plays, the empty player may lose audio focus to the video: that's not a pause.
            if (_state.value.onYouTube) return
            edit { it.copy(playing = playWhenReady && it.current != null) }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            val current = _state.value.current?.takeUnless { it.track.isYouTube } ?: return
            if (isPlaying && current.key != lastStartedKey) {
                lastStartedKey = current.key
                errorsInARow = 0
                onTrackStarted(current)
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            // Reached when nothing was lined up next: a YouTube song (started here), or nothing at all
            // (e.g. every fader at zero).
            if (playbackState != Player.STATE_ENDED) return
            val s = _state.value
            if (s.onYouTube || s.current == null || (player?.mediaItemCount ?: 0) == 0) return
            if (s.upNext.firstOrNull()?.track?.isYouTube == true) advance(play = true) else edit { it.copy(playing = false) }
        }

        override fun onPlayerError(error: PlaybackException) {
            val failed = _state.value.current?.takeUnless { it.track.isYouTube } ?: return
            errorsInARow++
            if (errorsInARow >= MAX_ERRORS_IN_A_ROW) {
                errorsInARow = 0
                edit { it.copy(playing = false) }
                _messages.tryEmit(Notice("Several songs in a row couldn't be played, so the music has stopped"))
                return
            }
            _messages.tryEmit(Notice("Couldn't play \"${failed.track.title}\", so it was skipped"))
            advance(play = true)
        }
    }

    private val youTubeListener = object : YouTubeController.Listener {
        override fun onVideoStarted(key: Long) {
            val current = _state.value.current?.takeIf { it.key == key } ?: return
            internetWorks()
            if (current.key == lastStartedKey) return
            lastStartedKey = current.key
            errorsInARow = 0
            youTubePlayedAt[current.track.id] = System.currentTimeMillis()
            onTrackStarted(current)
        }

        override fun onVideoEnded(key: Long) {
            if (_state.value.current?.key == key) advance(play = true)
        }

        override fun onVideoPlayingChanged(key: Long, playing: Boolean) {
            if (_state.value.current?.key == key) edit { it.copy(playing = playing) }
        }

        /** Staff see why, with "Open in YouTube"; after a few seconds the next song plays (decided 2026-12-20). */
        override fun onVideoFailed(key: Long, problem: YouTubeController.Problem) {
            val failed = _state.value.current?.takeIf { it.key == key } ?: return
            if (problem == YouTubeController.Problem.NO_INTERNET) {
                waitForInternet(failed)
                return
            }
            // A video of an imported YouTube playlist that has gone since (step 6d): its songs become songs to
            // find, so another upload is looked for at their next turn.
            val videoId = failed.track.video?.id
            if (videoId != null && (problem == YouTubeController.Problem.NOT_FOUND || problem == YouTubeController.Problem.NOT_EMBEDDABLE)) {
                finder?.let { f -> scope.launch { f.videoGone(videoId) } }
            }
            errorsInARow++
            if (errorsInARow >= MAX_ERRORS_IN_A_ROW) {
                errorsInARow = 0
                edit { it.copy(playing = false) }
                _messages.tryEmit(Notice("Several songs in a row couldn't be played, so the music has stopped"))
                return
            }
            _messages.tryEmit(Notice("Couldn't play \"${failed.track.title}\" (${problem.text}). Skipping it…", failed.track.video))
            scope.launch {
                delay(SKIP_FAILED_VIDEO_MS)
                if (_state.value.current?.key == key) advance(play = _state.value.playing)
            }
        }
    }

    init {
        youTube.listener = youTubeListener
    }

    // ------------------------------------------------------------------ finding songs on YouTube (step 6c)

    /**
     * Songs to find that are playing or near the top of Up Next are looked for on YouTube now, so their video
     * is ready by their turn. Found: the video takes their place. Not found, or no search possible: they leave
     * Up Next (and, if playing, the next song plays). A request, or the song whose turn it is, is always looked for, even
     * if that failed earlier today: nothing else would start it, and every other request would wait behind it.
     */
    private fun findAhead(s: State) {
        val f = finder ?: return
        if (s.offline) return // looked for once the internet is back

        val items = listOfNotNull(s.current) + s.upNext.take(FIND_AHEAD)
        for (item in items) {
            val track = item.track
            // Each song once: not again while its outcome is being dealt with (that edits the state, calling this).
            if (!track.toFind || track.id in finding) continue
            val itsTurn = item.key == s.current?.key
            if (!itsTurn && (if (item.isRequest) track.id in tryAtTurn else track.id in notToday || findsPaused())) continue
            finding += track.id
            scope.launch {
                try {
                    val outcome = f.find(track, staffAsked = item.isRequest)
                    val noAnswer = outcome is SongFinder.Outcome.NotNow && outcome.offline
                    if (noAnswer && youTube.reachesInternet()) onNoAnswer(track) else onFindOutcome(track, outcome)
                } finally {
                    finding -= track.id
                }
            }
        }
    }

    private fun findsPaused() = SystemClock.elapsedRealtime() < findsPausedUntil

    /**
     * YouTube didn't answer a search, though there is internet: only this song is affected, never the other YouTube songs.
     * If it's its turn, the next song plays. A request still waiting is tried again at its turn, and the mix's own songs
     * to find leave Up Next for [FINDS_PAUSE_MS].
     */
    private fun onNoAnswer(track: Track) {
        Log.i(TAG, "No answer to a search, but there is internet: no songs to find for a while")
        findsPausedUntil = SystemClock.elapsedRealtime() + FINDS_PAUSE_MS
        val s = _state.value
        val itsTurn = s.current?.track?.id == track.id
        if (itsTurn) {
            tryAtTurn -= track.id
            _messages.tryEmit(Notice("Couldn't look for \"${track.title}\" on YouTube (YouTube didn't answer), so it was skipped"))
        } else {
            tryAtTurn += track.id
        }
        edit { it.copy(upNext = it.upNext.filterNot { q -> q.track.toFind && !q.isRequest }) }
        if (itsTurn) advance(play = s.playing) else refill()
    }

    private fun onFindOutcome(track: Track, outcome: SongFinder.Outcome) {
        val s = _state.value
        val wasCurrent = s.current?.track?.id == track.id
        if (outcome is SongFinder.Outcome.NotNow && outcome.offline) {
            // Not "not today": it's looked for again once the internet is back.
            val current = s.current
            if (wasCurrent && current != null) waitForInternet(current) else noInternet()
            return
        }
        if (outcome is SongFinder.Outcome.Found) {
            internetWorks()
            findsPausedUntil = 0L
            tryAtTurn -= track.id
            refreshNotToday()
            notToday += track.id
            fun swap(item: QueueItem) = if (item.track.id == track.id) item.copy(track = outcome.track) else item
            edit { it.copy(current = it.current?.let(::swap), upNext = it.upNext.map(::swap)) }
            if (wasCurrent) loadIntoPlayer(0, s.playing)
            return
        }
        val asked = (listOfNotNull(s.current) + s.upNext).any { it.track.id == track.id && it.isRequest }
        if (wasCurrent || asked) {
            val text = when (outcome) {
                is SongFinder.Outcome.NotNow -> "Couldn't look for \"${track.title}\" on YouTube (${outcome.why}), so it was skipped"
                else -> "\"${track.title}\" isn't on YouTube, so it was skipped"
            }
            _messages.tryEmit(Notice(text))
        }
        refreshNotToday()
        notToday += track.id
        edit { it.copy(upNext = it.upNext.filterNot { q -> q.track.id == track.id }) }
        if (wasCurrent) advance(play = s.playing) else refill()
    }

    private fun refreshNotToday() {
        val today = SearchAllowance.googleDay(System.currentTimeMillis())
        if (today != notTodayDay) {
            notTodayDay = today
            notToday.clear()
        }
    }

    // ------------------------------------------------------------------ carrying on after a restart

    private fun restore(saved: Session?, library: List<Track>) {
        if (saved == null) {
            onLibraryChanged(library)
            return
        }
        val byId = library.associateBy { it.id }
        fun item(song: MixCodec.SavedSong): QueueItem? =
            (song.video ?: byId[song.id])?.let { QueueItem(nextKey++, it, song.request) }
        val current = saved.current?.let(::item)
        val upNext = saved.upNext
            .mapNotNull(::item)
            .filterNot { !it.isRequest && (it.track.hidden || removedNow().matches(it.track)) }
        edit {
            it.copy(
                current = current,
                upNext = upNext,
                mix = saved.mix,
                presetName = saved.presetName,
                presetEdited = saved.presetEdited,
                source = saved.source,
                volume = saved.volume,
                playing = false,
            ).startingSound()
        }
        applyVolume()
        if (current == null) {
            advance(play = false)
        } else {
            refill(sync = false)
            loadIntoPlayer(saved.positionMs, play = false)
        }
    }

    /** What to save so the app can carry on from here; null until the last session has been put back. */
    fun snapshot(): Session? {
        if (!restored) return null
        val s = _state.value
        fun saved(item: QueueItem) = MixCodec.SavedSong(item.track.id, item.isRequest, item.track.takeIf { it.isYouTube })
        // Songs still to find have no video to save: the mix picks them again.
        return Session(
            current = s.current?.takeUnless { it.track.toFind }?.let(::saved),
            positionMs = positionMs(),
            upNext = s.upNext.filterNot { it.track.toFind }.map(::saved),
            mix = s.mix,
            presetName = s.presetName,
            presetEdited = s.presetEdited,
            source = s.source,
            volume = s.volume,
        )
    }

    /** Keeps the queue in step with the library: fixed info, hidden songs, deleted files, new songs. */
    private fun onLibraryChanged(library: List<Track>) {
        val byId = library.associateBy { it.id }
        val before = _state.value
        fun fresh(item: QueueItem): QueueItem? = if (item.track.isYouTube) item else byId[item.track.id]?.let { item.copy(track = it) }
        val current = before.current?.let(::fresh)
        val upNext = before.upNext.mapNotNull(::fresh).filterNot { !it.isRequest && it.track.hidden }
        edit { it.copy(current = current, upNext = upNext) }
        when {
            before.current != null && current == null -> advance(play = before.playing) // the song playing was deleted
            current == null -> advance(play = false) // the first songs have arrived: line one up, ready to play
            else -> refill()
        }
    }

    /**
     * Requests are never dropped: they make Up Next longer than 10 rather than pushing random songs out.
     * A song already in Up Next, or playing, is marked as a request instead of being added again.
     */
    private fun insertRequests(tracks: List<Track>, atFront: Boolean): Requests.Outcome {
        val s = _state.value
        val outcome = Requests.insert(s.current, s.upNext, tracks, atFront) { nextKey++ }
        edit { it.copy(current = outcome.current, upNext = outcome.upNext) }
        return outcome
    }

    /** Previous puts a song back on top; dropping the last random song keeps Up Next the same length. */
    private fun withoutLastRandom(list: List<QueueItem>): List<QueueItem> {
        val i = list.indexOfLast { !it.isRequest }
        return if (i < 0 || list.size <= UP_NEXT_SIZE) list else list.filterIndexed { index, _ -> index != i }
    }

    /**
     * Tops Up Next back up to 10 with random songs (requests can make it longer).
     * [regenerate] puts new random songs in the old ones' places, so requests stay where they are.
     */
    private fun refill(regenerate: Boolean = false, sync: Boolean = true) {
        val s = _state.value
        val pool = pool(s.source)
        if (regenerate) playlistCursor = pool.indexOfFirst { it.id == s.current?.track?.id } + 1
        val cutoff = System.currentTimeMillis() - noRepeatHours() * HOUR_MS
        val playedRecently = buildSet {
            pool.forEach { if ((it.lastPlayedAt ?: 0L) > cutoff) add(it.id) }
            history.last(10).forEach { add(it.track.id) } // includes songs skipped before they started
        }
        val kept = if (regenerate) s.upNext.filter { it.isRequest } else s.upNext
        val taken = HashSet<String>().apply {
            s.current?.let { add(it.track.id) }
            kept.forEach { add(it.track.id) }
        }
        val result = mutableListOf<QueueItem>()
        fun randomSong(): QueueItem? {
            val track = pick(pool, s, taken, playedRecently, recentArtists(s.current, result)) ?: return null
            taken += track.id
            return QueueItem(nextKey++, track, isRequest = false)
        }
        if (regenerate) {
            s.upNext.forEach { item -> if (item.isRequest) result += item else randomSong()?.let { result += it } }
        } else {
            result += s.upNext
        }
        while (result.size < UP_NEXT_SIZE) result += randomSong() ?: break
        // A playlist with one song to play, started with Play: that song again.
        val source = s.source
        if (result.isEmpty() && s.current != null && source is PlaySource.FromPlaylists && !source.shuffle) {
            InOrder.next(pool, 0, exclude = emptySet())?.let { result += QueueItem(nextKey++, pool[it], isRequest = false) }
        }
        edit { it.copy(upNext = result) }
        if (sync) syncNextSlot()
    }

    /** Artists of the songs just before the slot being filled, played or still to come (requests count too). */
    private fun recentArtists(current: QueueItem?, upNext: List<QueueItem>): Set<String> {
        val before = history.last(MixEngine.ARTIST_GAP) + listOfNotNull(current) + upNext
        return before.takeLast(MixEngine.ARTIST_GAP).mapNotNullTo(HashSet()) { MixEngine.artistKey(it.track.artist) }
    }

    private fun pick(
        pool: List<Track>,
        s: State,
        exclude: Set<String>,
        playedRecently: Set<String>,
        recentArtists: Set<String>,
    ): Track? {
        val source = s.source
        if (source is PlaySource.FromPlaylists && !source.shuffle) {
            // In order: every song of the playlist, whatever the mix, the no-repeat hours and the artists.
            val place = InOrder.next(pool, playlistCursor, exclude) ?: return null
            playlistCursor = place + 1
            return pool[place]
        }
        return engine.pick(pool, s.mix, exclude, playedRecently, recentArtists)
    }

    private fun pool(source: PlaySource): List<Track> {
        val base = when (source) {
            // The song list plus the tablet's other songs, minus kept-out playlists' songs (phase 9) and removed ones.
            PlaySource.Everything -> everything().songs
            is PlaySource.FromPlaylists -> {
                // Songs not on the tablet play from YouTube (step 6b); long mixes only when played by hand.
                val byId = songs.value.orEmpty().associateBy { it.id }
                source.playlistIds
                    .mapNotNull { id -> playlists.value.find { it.id == id } }
                    .flatMap { list ->
                        list.trackIds.filterNot { it in list.byHandOnly || it in list.notOnYouTube }.mapNotNull { list.track(it, byId) }
                    }
                    .distinctBy { it.id }
                    .let { list -> removedNow().let { gone -> if (gone.isEmpty) list else list.filterNot(gone::matches) } }
            }
        }.let { list ->
            if (youTubePlayedAt.isEmpty()) list else list.map { track -> youTubePlayedAt[track.id]?.let { track.copy(lastPlayedAt = it) } ?: track }
        }
        // Songs to find only while searches for them are left today (decided 2026-12-21: 20 a day, 60 after an import).
        val canFind = finder?.canFind() == true && !findsPaused()
        val offline = _state.value.offline
        refreshNotToday()
        val playable = base.filter {
            (it.isYouTube || it.uri != null) && (!it.toFind || (canFind && it.id !in notToday)) && !(offline && it.isYouTube)
        }
        // With no internet, playlists with no tablet songs would leave Up Next empty: Everything's tablet songs play.
        if (offline && playable.isEmpty() && source != PlaySource.Everything) return pool(PlaySource.Everything)
        return playable
    }

    companion object {
        const val UP_NEXT_SIZE = 10
        private val NOTHING_REMOVED = RemovedForGood()

        /** Songs to find are looked for once they're this near the top of Up Next. */
        private const val FIND_AHEAD = 2
        private const val HISTORY_SIZE = 50
        private const val HOUR_MS = 3_600_000L
        private const val MAX_ERRORS_IN_A_ROW = 5
        private const val SKIP_FAILED_VIDEO_MS = 5_000L
        private const val OFFLINE_RETRY_MS = 5 * 60_000L
        private const val FINDS_PAUSE_MS = 5 * 60_000L
        private const val TAG = "QueueController"
        const val MIN_TRIM_DB = -12
        const val MAX_TRIM_DB = 6
    }
}

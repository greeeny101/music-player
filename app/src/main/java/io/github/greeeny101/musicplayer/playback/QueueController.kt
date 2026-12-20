package io.github.greeeny101.musicplayer.playback

import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import io.github.greeeny101.musicplayer.audio.SoundControl
import io.github.greeeny101.musicplayer.data.Session
import io.github.greeeny101.musicplayer.mix.MixEngine
import io.github.greeeny101.musicplayer.model.MixPreset
import io.github.greeeny101.musicplayer.model.MixSettings
import io.github.greeeny101.musicplayer.model.PlaySource
import io.github.greeeny101.musicplayer.model.Playlist
import io.github.greeeny101.musicplayer.model.QueueItem
import io.github.greeeny101.musicplayer.model.Track
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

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
 */
class QueueController(
    scope: CoroutineScope,
    private val songs: StateFlow<List<Track>?>,
    private val playlists: StateFlow<List<Playlist>>,
    firstMix: MixPreset,
    private val loadSession: suspend () -> Session?,
    /** The "don't repeat a song within" setting. */
    private val noRepeatHours: () -> Int,
    private val onTrackStarted: (Track) -> Unit,
    private val sound: SoundControl,
    private val engine: MixEngine = MixEngine(),
) {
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
    )

    private val _state = MutableStateFlow(State(mix = firstMix.mix, presetName = firstMix.name))
    val state: StateFlow<State> = _state.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 8)

    /** Things staff should know about, e.g. a song that couldn't be played. */
    val messages: SharedFlow<String> = _messages

    private var player: Player? = null
    private var resumePositionMs = 0L
    private val history = ArrayDeque<QueueItem>()
    private var playlistCursor = 0
    private var nextKey = 0L
    private var errorsInARow = 0
    private var lastStartedKey: Long? = null

    /** False until the last session has been put back, so it isn't saved over before then. */
    val restored: Boolean get() = _state.value.restored

    init {
        scope.launch {
            val saved = loadSession()
            restore(saved, songs.filterNotNull().first())
            edit { it.copy(restored = true) }
            songs.collect { if (it != null) onLibraryChanged(it) }
        }
        // A playlist being played may have gained or lost songs.
        scope.launch { playlists.collect { if (restored) refill() } }
    }

    private fun edit(block: (State) -> State) {
        val s = block(_state.value)
        _state.value = s
        pushSound(s)
    }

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
        loadIntoPlayer(resumePositionMs, _state.value.playing)
    }

    fun detach(p: Player) {
        if (player !== p) return
        resumePositionMs = p.currentPosition
        p.removeListener(listener)
        player = null
        edit { it.copy(playing = false) }
    }

    fun positionMs(): Long = player?.currentPosition ?: resumePositionMs

    // ------------------------------------------------------------------ transport

    fun togglePlay() = setPlaying(!_state.value.playing)

    fun setPlaying(play: Boolean) {
        val p = player
        if (play && (_state.value.current == null || p?.playbackState == Player.STATE_ENDED)) {
            advance(play = true)
            return
        }
        edit { it.copy(playing = play && it.current != null) }
        if (p == null) return
        if (play && p.playbackState == Player.STATE_IDLE) p.prepare() // after an error
        p.playWhenReady = play
    }

    fun next(play: Boolean = _state.value.playing) = advance(play)

    /** Back to the start of the song, or to the previous song if this one has only just started. */
    fun previous() {
        val s = _state.value
        val current = s.current
        if (current == null || history.isEmpty() || positionMs() > 5_000) {
            seekTo(0)
            return
        }
        val previous = history.removeLast()
        edit { it.copy(current = previous, upNext = withoutLastRandom(listOf(current.copy(key = nextKey++)) + it.upNext)).startingSound() }
        loadIntoPlayer(0, s.playing)
    }

    fun seekTo(ms: Long) {
        resumePositionMs = ms
        player?.seekTo(ms)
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

    fun remove(key: Long) {
        edit { it.copy(upNext = it.upNext.filterNot { q -> q.key == key }) }
        refill()
    }

    fun reshuffle() = refill(regenerate = true)

    /** [presetName] and [edited] are only shown, as the preset button's name and the dot on Save. */
    fun setMix(mix: MixSettings, presetName: String?, edited: Boolean) {
        val changed = mix != _state.value.mix
        edit { it.copy(mix = mix, presetName = presetName, presetEdited = edited) }
        if (changed) refill(regenerate = true)
    }

    fun setSource(source: PlaySource) {
        edit { it.copy(source = source) }
        playlistCursor = 0
        refill(regenerate = true)
    }

    // ------------------------------------------------------------------ volume

    fun setVolume(fader: Float) {
        edit { it.copy(volume = fader.coerceIn(0f, 1f)) }
        applyVolume()
    }

    fun setTrim(db: Int) {
        edit { it.copy(trimDb = db.coerceIn(MIN_TRIM_DB, MAX_TRIM_DB)) }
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

    // ------------------------------------------------------------------ internals

    private fun advance(play: Boolean) {
        commitAdvance()
        loadIntoPlayer(0, play)
    }

    /** The current song goes into the history and the first of Up Next becomes current. */
    private fun commitAdvance() {
        _state.value.current?.let { done ->
            history.addLast(done)
            if (history.size > HISTORY_SIZE) history.removeFirst()
        }
        if (_state.value.upNext.isEmpty()) refill(sync = false)
        edit { it.copy(current = it.upNext.firstOrNull(), upNext = it.upNext.drop(1)).startingSound() }
        refill(sync = false)
    }

    private fun loadIntoPlayer(startMs: Long, play: Boolean) {
        val s = _state.value
        edit { it.copy(playing = play && it.current != null) }
        resumePositionMs = startMs
        val p = player ?: return
        val current = s.current
        if (current == null) {
            p.clearMediaItems()
            return
        }
        p.setMediaItems(listOfNotNull(current, s.upNext.firstOrNull()).map(::mediaItem), 0, startMs)
        p.prepare()
        p.playWhenReady = play
    }

    /** Makes the player's "next song" match the top of Up Next. */
    private fun syncNextSlot() {
        val p = player ?: return
        if (p.mediaItemCount == 0) return
        val want = _state.value.upNext.firstOrNull()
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
            edit { it.copy(playing = playWhenReady && it.current != null) }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            val current = _state.value.current ?: return
            if (isPlaying && current.key != lastStartedKey) {
                lastStartedKey = current.key
                errorsInARow = 0
                onTrackStarted(current.track)
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            // Only reached when nothing was lined up next, e.g. every fader at zero.
            if (playbackState == Player.STATE_ENDED) edit { it.copy(playing = false) }
        }

        override fun onPlayerError(error: PlaybackException) {
            val failed = _state.value.current ?: return
            errorsInARow++
            if (errorsInARow >= MAX_ERRORS_IN_A_ROW) {
                errorsInARow = 0
                edit { it.copy(playing = false) }
                _messages.tryEmit("Several songs in a row couldn't be played, so the music has stopped")
                return
            }
            _messages.tryEmit("Couldn't play \"${failed.track.title}\", so it was skipped")
            advance(play = true)
        }
    }

    // ------------------------------------------------------------------ carrying on after a restart

    private fun restore(saved: Session?, library: List<Track>) {
        if (saved == null) {
            onLibraryChanged(library)
            return
        }
        val byId = library.associateBy { it.id }
        val current = saved.currentId?.let(byId::get)?.let { QueueItem(nextKey++, it, saved.currentIsRequest) }
        val upNext = saved.upNext
            .mapNotNull { (id, request) -> byId[id]?.let { QueueItem(nextKey++, it, request) } }
            .filterNot { !it.isRequest && it.track.hidden }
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
        return Session(
            currentId = s.current?.track?.id,
            currentIsRequest = s.current?.isRequest ?: false,
            positionMs = positionMs(),
            upNext = s.upNext.filterNot { it.track.isYouTube }.map { it.track.id to it.isRequest },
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
            history.takeLast(10).forEach { add(it.track.id) } // includes songs skipped before they started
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
        edit { it.copy(upNext = result) }
        if (sync) syncNextSlot()
    }

    /** Artists of the songs just before the slot being filled, played or still to come (requests count too). */
    private fun recentArtists(current: QueueItem?, upNext: List<QueueItem>): Set<String> {
        val before = history.takeLast(MixEngine.ARTIST_GAP) + listOfNotNull(current) + upNext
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
            // In order: the playlist's own order wins over the no-repeat and artist rules.
            repeat(pool.size) {
                val track = pool[playlistCursor % pool.size]
                playlistCursor++
                if (engine.weight(track, s.mix) > 0 && track.id !in exclude) return track
            }
            return null
        }
        return engine.pick(pool, s.mix, exclude, playedRecently, recentArtists)
    }

    private fun pool(source: PlaySource): List<Track> {
        val library = songs.value.orEmpty()
        val base = when (source) {
            PlaySource.Everything -> library
            is PlaySource.FromPlaylists -> {
                val byId = library.associateBy { it.id }
                source.playlistIds
                    .flatMap { id -> playlists.value.find { it.id == id }?.trackIds.orEmpty() }
                    .distinct()
                    .mapNotNull(byId::get)
            }
        }
        return base.filter { it.uri != null }
    }

    companion object {
        const val UP_NEXT_SIZE = 10
        private const val HISTORY_SIZE = 50
        private const val HOUR_MS = 3_600_000L
        private const val MAX_ERRORS_IN_A_ROW = 5
        const val MIN_TRIM_DB = -12
        const val MAX_TRIM_DB = 6
    }
}

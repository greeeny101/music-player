package io.github.greeeny101.musicplayer.playback

import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import io.github.greeeny101.musicplayer.mix.MixEngine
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
import kotlinx.coroutines.launch
import kotlin.math.pow

/**
 * What's playing, what plays next, and the player itself. It lives as long as the app (not a screen),
 * so the music carries on when staff switch apps. Use it from the main thread only.
 *
 * The player only ever holds two songs, the one playing and the next one, so Up Next can change freely:
 * when the next song starts, this moves the queue along and lines up the one after.
 */
class QueueController(
    scope: CoroutineScope,
    private val songs: StateFlow<List<Track>?>,
    private val playlists: StateFlow<List<Playlist>>,
    initialMix: MixSettings,
    private val onTrackStarted: (Track) -> Unit,
    private val engine: MixEngine = MixEngine(),
) {
    data class State(
        val current: QueueItem? = null,
        /** Whether music should be playing (also true while a song loads). */
        val playing: Boolean = false,
        val upNext: List<QueueItem> = emptyList(),
        val mix: MixSettings,
        val source: PlaySource = PlaySource.Everything,
        /** The VOLUME fader, 0–1. */
        val volume: Float = 0.7f,
        /** "Quieter/louder until the next song", in dB. Back to 0 when the song changes. */
        val trimDb: Int = 0,
    )

    private val _state = MutableStateFlow(State(mix = initialMix))
    val state: StateFlow<State> = _state.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 8)

    /** Things staff should know about, e.g. a song that couldn't be played. */
    val messages: SharedFlow<String> = _messages

    private var player: Player? = null
    private var resumePositionMs = 0L
    private val history = ArrayDeque<QueueItem>()
    private val recentlyPlayed = ArrayDeque<String>()
    private var playlistCursor = 0
    private var nextKey = 0L
    private var errorsInARow = 0
    private var lastStartedKey: Long? = null

    init {
        scope.launch { songs.collect { if (it != null) onLibraryChanged(it) } }
    }

    private fun edit(block: (State) -> State) {
        _state.value = block(_state.value)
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
        edit { it.copy(current = previous, upNext = trimmed(listOf(current.copy(key = nextKey++)) + it.upNext), trimDb = 0) }
        applyVolume()
        loadIntoPlayer(0, s.playing)
    }

    fun seekTo(ms: Long) {
        resumePositionMs = ms
        player?.seekTo(ms)
    }

    // ------------------------------------------------------------------ Up Next

    fun playNow(tracks: List<Track>) {
        if (tracks.isEmpty()) return
        insertRequests(tracks, atFront = true)
        advance(play = true)
    }

    /** Requests go before the random songs: [next] puts them first, otherwise after earlier requests. */
    fun queue(tracks: List<Track>, next: Boolean) {
        insertRequests(tracks, atFront = next)
        syncNextSlot()
    }

    fun remove(key: Long) {
        edit { it.copy(upNext = it.upNext.filterNot { q -> q.key == key }) }
        refill()
    }

    fun reshuffle() = refill(regenerate = true)

    fun setMix(mix: MixSettings) {
        edit { it.copy(mix = mix) }
        refill(regenerate = true)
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
        edit { it.copy(trimDb = db.coerceIn(-12, 6)) }
        applyVolume()
    }

    /**
     * The fader is squared so it feels even across its travel, like a mixing desk. Phase 4's sound chain
     * takes over the "this song" part (and can then boost past full volume).
     */
    private fun applyVolume() {
        val s = _state.value
        player?.volume = (s.volume * s.volume * 10f.pow(s.trimDb / 20f)).coerceIn(0f, 1f)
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
            recentlyPlayed.addLast(done.track.id)
            while (recentlyPlayed.size > NO_REPEAT_COUNT) recentlyPlayed.removeFirst()
        }
        if (_state.value.upNext.isEmpty()) refill(sync = false)
        edit { it.copy(current = it.upNext.firstOrNull(), upNext = it.upNext.drop(1), trimDb = 0) }
        refill(sync = false)
        applyVolume()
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

    private fun insertRequests(tracks: List<Track>, atFront: Boolean) {
        val ids = tracks.map { it.id }.toSet()
        val list = _state.value.upNext.filterNot { !it.isRequest && it.track.id in ids }.toMutableList()
        val at = if (atFront) 0 else list.indexOfLast { it.isRequest } + 1
        list.addAll(at, tracks.map { QueueItem(nextKey++, it, isRequest = true) })
        edit { it.copy(upNext = trimmed(list)) }
    }

    /** Requests can push Up Next past 10; random songs are dropped from the end to make room. */
    private fun trimmed(list: List<QueueItem>): List<QueueItem> {
        val result = list.toMutableList()
        while (result.size > UP_NEXT_SIZE) {
            val i = result.indexOfLast { !it.isRequest }
            if (i < 0) break
            result.removeAt(i)
        }
        return result
    }

    /** Tops Up Next back up to 10. [regenerate] replaces the random songs but keeps requests. */
    private fun refill(regenerate: Boolean = false, sync: Boolean = true) {
        val s = _state.value
        val pool = pool(s.source)
        val result = (if (regenerate) s.upNext.filter { it.isRequest } else s.upNext).toMutableList()
        if (regenerate) playlistCursor = pool.indexOfFirst { it.id == s.current?.track?.id } + 1
        while (result.size < UP_NEXT_SIZE) {
            val taken = buildSet {
                s.current?.let { add(it.track.id) }
                result.forEach { add(it.track.id) }
            }
            val track = pick(pool, s, taken + recentlyPlayed) ?: pick(pool, s, taken) ?: break
            result += QueueItem(nextKey++, track, isRequest = false)
        }
        edit { it.copy(upNext = result) }
        if (sync) syncNextSlot()
    }

    private fun pick(pool: List<Track>, s: State, exclude: Set<String>): Track? {
        val source = s.source
        if (source is PlaySource.FromPlaylists && !source.shuffle) {
            repeat(pool.size) {
                val track = pool[playlistCursor % pool.size]
                playlistCursor++
                if (engine.weight(track, s.mix) > 0 && track.id !in exclude) return track
            }
            return null
        }
        return engine.pick(pool, s.mix, exclude)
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
        private const val NO_REPEAT_COUNT = 20
        private const val MAX_ERRORS_IN_A_ROW = 5
    }
}

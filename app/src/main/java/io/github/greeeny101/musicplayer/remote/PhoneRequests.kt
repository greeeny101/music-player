package io.github.greeeny101.musicplayer.remote

import android.util.Log
import io.github.greeeny101.musicplayer.charts.NumberOneSongs
import io.github.greeeny101.musicplayer.data.RemovedSongs
import io.github.greeeny101.musicplayer.library.RemovedForGood
import io.github.greeeny101.musicplayer.model.Playlist
import io.github.greeeny101.musicplayer.model.QueueItem
import io.github.greeeny101.musicplayer.model.Track
import io.github.greeeny101.musicplayer.model.YouTubeVideo
import io.github.greeeny101.musicplayer.playback.QueueController
import io.github.greeeny101.musicplayer.playback.RemoveForGood
import io.github.greeeny101.musicplayer.playback.RequestAction
import io.github.greeeny101.musicplayer.playback.Requests
import io.github.greeeny101.musicplayer.playlists.AddToPlaylist
import io.github.greeeny101.musicplayer.playlists.SavedVideos
import io.github.greeeny101.musicplayer.youtube.RecentRequests
import io.github.greeeny101.musicplayer.youtube.TabletMatch
import io.github.greeeny101.musicplayer.youtube.YouTubeApi
import io.github.greeeny101.musicplayer.youtube.YouTubeApi.LinkCheck
import io.github.greeeny101.musicplayer.youtube.YouTubeLinks
import io.github.greeeny101.musicplayer.youtube.YouTubeSearch
import io.github.greeeny101.musicplayer.youtube.YouTubeText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.time.LocalDate
import java.util.Date

/**
 * What the phone link page can do: check a pasted link, find tablet songs and search YouTube, add a song
 * (or the tablet's copy of a video's song) to the music, Back / Play-Pause / Skip, and say what's playing.
 * It works like the tablet: the same link check, the same search (the tablet's key and its 100 a day), the
 * same "Already on this tablet" choice, the same Up Next rules ([Requests]) and the same transport buttons. A song
 * can be removed for good and put back with Undo, and asking for one that was removed asks first ([Listed]).
 */
class PhoneRequests(
    private val queue: QueueController,
    private val songs: StateFlow<List<Track>?>,
    private val api: YouTubeApi,
    private val recent: RecentRequests,
    private val numberOnes: NumberOneSongs,
    private val search: YouTubeSearch,
    private val removedSongs: RemovedSongs,
    private val removeForGood: RemoveForGood,
    private val addToPlaylist: AddToPlaylist,
    private val playlists: StateFlow<List<Playlist>>,
    private val keptOut: StateFlow<Set<String>>,
    private val youTubeKey: () -> String?,
) {
    enum class Status { PLAYABLE, UNCHECKED, NOT_EMBEDDABLE, NOT_FOUND, PLAYLIST, NOT_A_LINK }

    /**
     * A pasted link: whether it can play, its title, and the tablet's copy of its song if there is one. [listId]: the
     * playlist the link is in, which can be imported (step 6f); [listProblem]: why a playlist link can't be.
     */
    data class Checked(
        val status: Status,
        val video: YouTubeVideo? = null,
        val track: Track? = null,
        val tabletCopy: Track? = null,
        val listId: String? = null,
        val listProblem: String? = null,
    )

    /**
     * What happened. [undo]: songs were removed for good, and this token puts them back. [askFirst]: nothing was
     * done, because the song was removed for good; [text] says so, and the phone asks what to do ([Listed]).
     */
    data class Added(val ok: Boolean, val text: String, val undo: Long? = null, val askFirst: Boolean = false)

    /** What to do when the song asked for was removed for good: ask first, or the answer to that. */
    enum class Listed { ASK, PLAY_ONCE, PUT_BACK }

    data class Now(val current: QueueItem?, val playing: Boolean, val upNext: List<QueueItem>, val upNextCount: Int)

    /** Tablet songs and [saved] YouTube songs matching typed words, and whether a YouTube search could be made (how many are left). */
    data class Songs(val songs: List<Track>, val saved: List<SavedVideos.Saved>, val searchOn: Boolean, val left: Int)

    /** A YouTube search: the videos (each with the tablet's copy of its song, if any), or why there are none. */
    data class Searched(val videos: List<Pair<Track, Track?>>, val problem: String?, val left: Int)

    enum class Control { BACK, PLAY_PAUSE, SKIP }

    private val checks = object : LinkedHashMap<YouTubeVideo, LinkCheck>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<YouTubeVideo, LinkCheck>?) = size > CHECKS_KEPT
    }
    private var matcher: Pair<List<Track>, TabletMatch>? = null

    /** Videos found by phone searches, by id: choosing one keeps its length and needs no second check. */
    private val found = object : LinkedHashMap<String, Track>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Track>?) = size > FOUND_KEPT
    }

    suspend fun check(text: String): Checked {
        val listId = YouTubeLinks.playlistId(text)
        val video = YouTubeLinks.video(text) ?: return when (listId) {
            null -> Checked(Status.NOT_A_LINK)
            else -> Checked(Status.PLAYLIST, listId = listId, listProblem = YouTubeLinks.cannotImport(listId))
        }
        // A video playing inside a playlist offers the playlist too, as on the tablet (not YouTube's own Mixes).
        return check(video).copy(listId = listId?.takeIf { YouTubeLinks.cannotImport(it) == null })
    }

    private suspend fun check(video: YouTubeVideo): Checked {
        val fromSearch = if (video.startSec == 0 && video.endSec == null) synchronized(found) { found[video.id] } else null
        if (fromSearch != null) return Checked(Status.PLAYABLE, video, fromSearch, tabletCopy(fromSearch))
        return when (val c = linkCheck(video)) {
            is LinkCheck.Playable -> Checked(Status.PLAYABLE, video, c.track, tabletCopy(c.track))
            is LinkCheck.Unchecked -> Checked(Status.UNCHECKED, video, c.track, null)
            is LinkCheck.NotEmbeddable -> Checked(Status.NOT_EMBEDDABLE, video)
            is LinkCheck.NotFound -> Checked(Status.NOT_FOUND, video)
        }
    }

    /** Adds the link's video, or with [useTabletCopy] the tablet's copy of its song. */
    suspend fun add(text: String, action: RequestAction, useTabletCopy: Boolean, listed: Listed): Added {
        val checked = check(text)
        val video = checked.track ?: return Added(false, problem(checked.status))
        val chosen = checked.tabletCopy?.takeIf { useTabletCopy } ?: withKnownLength(video)
        return put(chosen, action, listed)
    }

    /** Whether [track] was removed for good (its row says so). */
    fun isRemoved(track: Track): Boolean = removedSongs.now.matches(track)

    /** Whether tablet song [track] is kept out of Everything today (its row says so). */
    fun isKeptOut(track: Track): Boolean = track.id in keptOut.value

    /** Tablet songs matching [typed], as on the YouTube screen (no search used). */
    fun songs(typed: String): Songs {
        val key = youTubeKey()
        search.refresh()
        return Songs(TabletMatch.songsMatching(songs.value.orEmpty(), typed), SavedVideos.matching(savedVideos(), typed), !key.isNullOrBlank(), search.left.value)
    }

    /** The YouTube songs of playlists, worked out again only when a playlist changes. */
    private fun savedVideos(): List<SavedVideos.Saved> = synchronized(this) {
        val lists = playlists.value
        saved?.takeIf { it.first === lists }?.second ?: SavedVideos.all(lists).also { saved = lists to it }
    }

    private var saved: Pair<List<Playlist>, List<SavedVideos.Saved>>? = null

    /** Adds the tablet song, or the YouTube song saved in a playlist, with this id. */
    suspend fun addSong(id: String, action: RequestAction, listed: Listed): Added {
        val song = songs.value?.find { it.id == id }
            ?: savedVideos().find { it.track.id == id }?.let { withKnownLength(it.track) }
            ?: return Added(false, "That song isn't on the tablet any more")
        return put(song, action, listed)
    }

    /** Searches YouTube for [query] with the tablet's key: one of the day's 100, shared with the tablet. */
    suspend fun search(query: String): Searched {
        val q = query.trim().take(MAX_QUERY)
        val key = youTubeKey()
        search.refresh()
        fun refused(text: String) = Searched(emptyList(), text, search.left.value)
        if (q.isEmpty()) return refused("Type a song or an artist first")
        if (key.isNullOrBlank()) return refused("Searching YouTube needs a key: the owner adds it on the tablet in Settings. Pasted links work without one")
        if (search.left.value == 0) return refused("Today's searches are used up until ${resetTime()}. Pasted links still work")
        return when (val r = search.search(q, key)) {
            is YouTubeApi.SearchResult.Found -> {
                synchronized(found) { r.tracks.forEach { t -> t.video?.let { found[it.id] = t } } }
                Log.i(TAG, "Searched YouTube from a phone (${r.tracks.size} found)")
                val problem = if (r.tracks.isEmpty()) "YouTube found nothing for \"$q\" that can play here" else null
                Searched(r.tracks.map { it to tabletCopy(it) }, problem, search.left.value)
            }
            is YouTubeApi.SearchResult.Refused -> refused(
                if (r.problem == YouTubeText.KeyProblem.USED_UP) "Today's searches are used up until ${resetTime()}. Pasted links still work" else r.problem.text,
            )
            YouTubeApi.SearchResult.Offline -> refused("The tablet has no internet, so YouTube can't be searched")
        }
    }

    /** The Now Playing buttons, from a phone: exactly what they do on the tablet, and the tablet says so. */
    suspend fun control(c: Control): Added = withContext(Dispatchers.Main.immediate) {
        val before = queue.state.value
        val result: Added = when (c) {
            Control.BACK -> {
                val was = before.current
                if (was == null) {
                    Added(false, "Nothing is playing")
                } else {
                    queue.previous()
                    val now = queue.state.value.current
                    Added(true, if (now == null || now.key == was.key) "Back to the start of ${was.track.title}" else "Back to ${now.track.title}")
                }
            }
            Control.SKIP -> if (before.current == null && before.upNext.isEmpty()) {
                Added(false, "Nothing to skip to")
            } else {
                queue.next()
                Added(true, queue.state.value.current?.let { "Skipped to ${it.track.title}" } ?: "Skipped. Up Next is empty")
            }
            Control.PLAY_PAUSE -> {
                queue.togglePlay()
                val after = queue.state.value
                when {
                    after.playing != before.playing ->
                        Added(true, if (after.playing) "Playing ${after.current?.track?.title.orEmpty()}" else "Paused")
                    // YouTube only lets a video play while it's on the screen, so the tablet must show MusicPlayer.
                    before.current?.track?.isYouTube == true -> Added(false, "Open MusicPlayer on the tablet to play a YouTube song")
                    else -> Added(false, "Nothing to play")
                }
            }
        }
        if (result.ok) {
            queue.announce("From a phone: ${result.text}")
            Log.i(TAG, "${c.name} from a phone")
        }
        result
    }

    /** The ⤒ button on a phone's Up Next row: that song plays next (and becomes a request). */
    suspend fun moveToTop(key: Long): Added = withContext(Dispatchers.Main.immediate) {
        val item = queue.state.value.upNext.find { it.key == key }
        if (item == null || !queue.move(key, 0)) return@withContext Added(false, "That song isn't in Up Next any more")
        val result = Added(true, "${item.track.title} will play next")
        queue.announce("From a phone: ${result.text}")
        Log.i(TAG, "Move to top from a phone")
        result
    }

    /** A song tapped in a phone's Up Next (decided 2026-12-23): Play now or Remove. */
    suspend fun upNext(key: Long, action: UpNextAction): Added = withContext(Dispatchers.Main.immediate) {
        val item = queue.state.value.upNext.find { it.key == key }
            ?: return@withContext Added(false, "That song isn't in Up Next any more")
        val title = item.track.title
        val result = when (action) {
            UpNextAction.PLAY_NOW ->
                if (queue.playFromUpNext(key)) Added(true, queue.whyWaiting(item.track) ?: "Playing $title now") else Added(false, "That song isn't in Up Next any more")
            UpNextAction.REMOVE -> {
                queue.remove(key)
                Added(true, "$title taken out of Up Next")
            }
        }
        if (result.ok) {
            queue.announce("From a phone: ${result.text}")
            Log.i(TAG, "Up Next ${action.name} from a phone")
        }
        result
    }

    enum class UpNextAction { PLAY_NOW, REMOVE }

    /** Remove for good, on the song playing or one in Up Next. The tablet's message has an Undo button too. */
    suspend fun removeForGood(key: Long): Added = withContext(Dispatchers.Main.immediate) {
        val item = queue.item(key) ?: return@withContext Added(false, "That song isn't playing or in Up Next any more")
        val done = removeForGood.remove(listOf(item.track))
        queue.announce("From a phone: ${done.text}", undo = done.token)
        Log.i(TAG, "Removed for good from a phone")
        Added(true, done.text, undo = done.token)
    }

    suspend fun undoRemoval(token: Long): Added = withContext(Dispatchers.Main.immediate) {
        val said = removeForGood.undo(token)
        queue.announce("From a phone: $said")
        Added(true, said)
    }

    /** What Add to playlist shows on a phone: the song's names to check, and the playlists it can go in. */
    data class PlaylistForm(val track: Track, val names: SavedVideos.Names, val onTablet: Boolean, val playlists: List<Playlist>)

    /** Songs phones are adding to a playlist, by queue key: the music may have moved on before they're done. */
    private val adding = object : LinkedHashMap<Long, Track>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, Track>?) = size > ADDING_KEPT
    }

    /** Add to playlist, for the song playing: what to show, or why it can't be added. */
    fun playlistForm(key: Long): Pair<PlaylistForm?, String?> {
        val track = queue.item(key)?.track ?: return null to "That song isn't playing any more"
        addToPlaylist.problem(track)?.let { return null to it }
        synchronized(adding) { adding[key] = track }
        val names = addToPlaylist.names(track)
        return PlaylistForm(track, names, addToPlaylist.onTablet(track, names), addToPlaylist.choices()) to null
    }

    suspend fun addToPlaylist(key: Long, names: SavedVideos.Names, where: AddToPlaylist.Where): Added {
        val track = synchronized(adding) { adding[key] } ?: queue.item(key)?.track ?: return Added(false, "That song isn't playing any more")
        val done = addToPlaylist.save(track, names, where)
        if (done.ok) {
            queue.announce("From a phone: ${done.text}")
            Log.i(TAG, "Added to a playlist from a phone")
        }
        return Added(done.ok, done.text)
    }

    suspend fun numberOnes(date: LocalDate): NumberOneSongs.Lookup = numberOnes.lookup(date)

    /** Adds the number one that reached the top in the week ending [week] (a search happens here if needed). */
    suspend fun addNumberOne(week: LocalDate, action: RequestAction, listed: Listed): Added {
        val number = numberOnes.byWeek(week) ?: return Added(false, "That number one wasn't found")
        // Asked before a search is spent on it.
        if (listed == Listed.ASK) askFirst(numberOnes.named(number))?.let { return it }
        return when (val found = numberOnes.track(number)) {
            is NumberOneSongs.Found.Song -> put(withKnownLength(found.track), action, listed)
            is NumberOneSongs.Found.Problem -> Added(false, found.text)
        }
    }

    /** The question about [track], if it was removed for good. */
    private fun askFirst(track: Track): Added? =
        removedSongs.now.entriesFor(track).takeIf { it.isNotEmpty() }?.let { Added(false, RemovedForGood.describe(it), askFirst = true) }

    private suspend fun put(chosen: Track, action: RequestAction, listed: Listed): Added {
        if (listed == Listed.ASK) askFirst(chosen)?.let { return it }
        val said = withContext(Dispatchers.Main.immediate) {
            val entries = if (listed == Listed.PUT_BACK) removedSongs.now.entriesFor(chosen) else emptyList()
            if (entries.isNotEmpty()) removedSongs.putBack(entries)
            val wasPlaying = queue.state.value.playing
            val text = when (action) {
                RequestAction.PLAY_NOW -> {
                    val alreadyOn = wasPlaying && queue.state.value.current?.track?.id == chosen.id
                    queue.playNow(listOf(chosen))
                    if (alreadyOn) "${chosen.title} is already playing" else queue.whyWaiting(chosen) ?: "Playing ${chosen.title} now"
                }
                else -> {
                    val next = action == RequestAction.NEXT
                    Requests.describe(listOf(chosen.title), queue.queue(listOf(chosen), next), next, wasPlaying)
                }
            }
            (if (entries.isEmpty()) text else "Put back. $text").also { queue.announce("From a phone: $it") }
        }
        Log.i(TAG, "Added from a phone (${action.name}, ${if (chosen.isYouTube) "YouTube" else "tablet song"})")
        return Added(true, said)
    }

    fun now(): Now {
        val s = queue.state.value
        return Now(s.current, s.playing, s.upNext.take(UP_NEXT_SHOWN), s.upNext.size)
    }

    private suspend fun linkCheck(video: YouTubeVideo): LinkCheck {
        synchronized(checks) { checks[video] }?.let { return it }
        val c = api.check(video)
        // "Couldn't check" isn't kept, so the next try asks again.
        if (c !is LinkCheck.Unchecked) synchronized(checks) { checks[video] = c }
        return c
    }

    private fun tabletCopy(video: Track): Track? {
        val library = songs.value ?: return null
        val m = synchronized(this) {
            matcher?.takeIf { it.first === library }?.second
                ?: TabletMatch(library).also { matcher = library to it }
        }
        return m.find(video)
    }

    private fun resetTime(): String = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(search.nextReset()))

    /** A pasted link doesn't say how long it is; it's known if it was requested before. */
    private fun withKnownLength(track: Track): Track {
        if (track.durationSec > 0) return track
        val known = recent.recent.value.find { it.id == track.id }?.durationSec ?: 0
        return if (known > 0) track.copy(durationSec = known) else track
    }

    private fun problem(status: Status) = when (status) {
        Status.NOT_EMBEDDABLE -> "This video can't play in other apps"
        Status.NOT_FOUND -> "That video wasn't found"
        Status.PLAYLIST -> "That's a playlist link: import it with Import to the tablet, or copy the link of one video"
        else -> "That isn't a YouTube video link"
    }

    private companion object {
        const val TAG = "PhoneRequests"
        const val CHECKS_KEPT = 20
        // The phone shows the whole of Up Next in a box that scrolls; this only caps a very long queue.
        const val UP_NEXT_SHOWN = 100
        const val FOUND_KEPT = 60
        const val MAX_QUERY = 100
        const val ADDING_KEPT = 20
    }
}

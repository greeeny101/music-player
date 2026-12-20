package io.github.greeeny101.musicplayer.remote

import android.util.Log
import io.github.greeeny101.musicplayer.charts.NumberOneSongs
import io.github.greeeny101.musicplayer.model.QueueItem
import io.github.greeeny101.musicplayer.model.Track
import io.github.greeeny101.musicplayer.model.YouTubeVideo
import io.github.greeeny101.musicplayer.playback.QueueController
import io.github.greeeny101.musicplayer.playback.RequestAction
import io.github.greeeny101.musicplayer.playback.Requests
import io.github.greeeny101.musicplayer.youtube.RecentRequests
import io.github.greeeny101.musicplayer.youtube.TabletMatch
import io.github.greeeny101.musicplayer.youtube.YouTubeApi
import io.github.greeeny101.musicplayer.youtube.YouTubeApi.LinkCheck
import io.github.greeeny101.musicplayer.youtube.YouTubeLinks
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import java.time.LocalDate

/**
 * What the phone link page can do: check a pasted link, add it (or the tablet's copy of its song) to the
 * music, and say what's playing. It works like the YouTube screen: the same link check, the same
 * "Already on this tablet" choice and the same Up Next rules ([Requests]).
 */
class PhoneRequests(
    private val queue: QueueController,
    private val songs: StateFlow<List<Track>?>,
    private val api: YouTubeApi,
    private val recent: RecentRequests,
    private val numberOnes: NumberOneSongs,
) {
    enum class Status { PLAYABLE, UNCHECKED, NOT_EMBEDDABLE, NOT_FOUND, PLAYLIST, NOT_A_LINK }

    /** A pasted link: whether it can play, its title, and the tablet's copy of its song if there is one. */
    data class Checked(val status: Status, val video: YouTubeVideo? = null, val track: Track? = null, val tabletCopy: Track? = null)

    data class Added(val ok: Boolean, val text: String)

    data class Now(val current: QueueItem?, val playing: Boolean, val upNext: List<QueueItem>, val upNextCount: Int)

    private val checks = object : LinkedHashMap<YouTubeVideo, LinkCheck>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<YouTubeVideo, LinkCheck>?) = size > CHECKS_KEPT
    }
    private var matcher: Pair<List<Track>, TabletMatch>? = null

    suspend fun check(text: String): Checked {
        val video = YouTubeLinks.video(text)
            ?: return Checked(if (YouTubeLinks.isPlaylist(text)) Status.PLAYLIST else Status.NOT_A_LINK)
        return when (val c = linkCheck(video)) {
            is LinkCheck.Playable -> Checked(Status.PLAYABLE, video, c.track, tabletCopy(c.track))
            is LinkCheck.Unchecked -> Checked(Status.UNCHECKED, video, c.track, null)
            is LinkCheck.NotEmbeddable -> Checked(Status.NOT_EMBEDDABLE, video)
            is LinkCheck.NotFound -> Checked(Status.NOT_FOUND, video)
        }
    }

    /** Adds the link's video, or with [useTabletCopy] the tablet's copy of its song. */
    suspend fun add(text: String, action: RequestAction, useTabletCopy: Boolean): Added {
        val checked = check(text)
        val video = checked.track ?: return Added(false, problem(checked.status))
        val chosen = checked.tabletCopy?.takeIf { useTabletCopy } ?: withKnownLength(video)
        return put(chosen, action)
    }

    suspend fun numberOnes(date: LocalDate): NumberOneSongs.Lookup = numberOnes.lookup(date)

    /** Adds the number one that reached the top in the week ending [week] (a search happens here if needed). */
    suspend fun addNumberOne(week: LocalDate, action: RequestAction): Added {
        val number = numberOnes.byWeek(week) ?: return Added(false, "That number one wasn't found")
        return when (val found = numberOnes.track(number)) {
            is NumberOneSongs.Found.Song -> put(withKnownLength(found.track), action)
            is NumberOneSongs.Found.Problem -> Added(false, found.text)
        }
    }

    private suspend fun put(chosen: Track, action: RequestAction): Added {
        val said = withContext(Dispatchers.Main.immediate) {
            val wasPlaying = queue.state.value.playing
            when (action) {
                RequestAction.PLAY_NOW -> {
                    val alreadyOn = wasPlaying && queue.state.value.current?.track?.id == chosen.id
                    queue.playNow(listOf(chosen))
                    if (alreadyOn) "${chosen.title} is already playing" else "Playing ${chosen.title} now"
                }
                else -> {
                    val next = action == RequestAction.NEXT
                    Requests.describe(listOf(chosen.title), queue.queue(listOf(chosen), next), next, wasPlaying)
                }
            }
        }
        withContext(Dispatchers.Main.immediate) { queue.announce("From a phone: $said") }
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

    /** A pasted link doesn't say how long it is; it's known if it was requested before. */
    private fun withKnownLength(track: Track): Track {
        if (track.durationSec > 0) return track
        val known = recent.recent.value.find { it.id == track.id }?.durationSec ?: 0
        return if (known > 0) track.copy(durationSec = known) else track
    }

    private fun problem(status: Status) = when (status) {
        Status.NOT_EMBEDDABLE -> "This video can't play in other apps"
        Status.NOT_FOUND -> "That video wasn't found"
        Status.PLAYLIST -> "That's a playlist link. Copy the link of one video instead"
        else -> "That isn't a YouTube video link"
    }

    private companion object {
        const val TAG = "PhoneRequests"
        const val CHECKS_KEPT = 20
        const val UP_NEXT_SHOWN = 5
    }
}

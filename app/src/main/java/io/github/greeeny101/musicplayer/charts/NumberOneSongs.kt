package io.github.greeeny101.musicplayer.charts

import io.github.greeeny101.musicplayer.library.LibraryRepository
import io.github.greeeny101.musicplayer.model.Track
import io.github.greeeny101.musicplayer.model.YouTubeVideo
import io.github.greeeny101.musicplayer.model.youTubeTrack
import io.github.greeeny101.musicplayer.youtube.TabletMatch
import io.github.greeeny101.musicplayer.youtube.YouTubeApi
import io.github.greeeny101.musicplayer.youtube.YouTubeSearch
import io.github.greeeny101.musicplayer.youtube.YouTubeText
import kotlinx.coroutines.flow.StateFlow
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * "Number one on a date" (step 5d), for the phone page and the YouTube screen. A number one plays from
 * the tablet if it's there (no asking, decided 2026-12-20), else from the owner's song list's YouTube
 * video, else from YouTube's first search result (one search, remembered while the app is open so asking
 * again costs nothing).
 *
 * Before the UK chart it's a best guess (decided 2026-12-23): the US number one that week, back to July 1940
 * ([UsNumberOnes]). Before that there's nothing to offer, and it says so (decided 2026-12-24).
 */
class NumberOneSongs(
    private val numberOnes: UkNumberOnes,
    private val usNumberOnes: UsNumberOnes,
    private val songs: StateFlow<List<Track>?>,
    private val library: LibraryRepository,
    private val search: YouTubeSearch,
    /** Settings' "Also show the weeks either side" (off at first: only that week shows; decided 2026-12-23). */
    private val neighbours: () -> Boolean,
    private val youTubeKey: () -> String?,
) {
    /** Where a number one would play from. */
    sealed interface Source {
        data class Tablet(val track: Track) : Source
        data class SongList(val track: Track) : Source

        /** Needs a YouTube search (one of the day's 100). */
        data object Search : Source

        /** Found by an earlier search since the app opened. */
        data class Searched(val track: Track) : Source

        /** It can't be played: [why]. */
        data class Unavailable(val why: String) : Source
    }

    data class Row(val number: NumberOne, val chart: Chart, val thatWeek: Boolean, val source: Source)

    /** [UK] and [US] have rows; the others say why there are none. */
    enum class Status { UK, US, BEFORE_CHARTS, IN_FUTURE, NO_LIST }

    /** The number one in [date]'s chart week (with the ones either side if Settings says so), or why there isn't one. */
    data class Lookup(val date: LocalDate, val status: Status, val rows: List<Row> = emptyList()) {

        /** What staff are told about it, on the tablet and on phones; null when the number one speaks for itself. */
        val text: String?
            get() = when (status) {
                Status.UK -> null
                Status.US -> "No UK chart yet (it began on ${NumberOnes.FIRST_CHART.format(shortDate)}). Best guess, the US number one that week:"
                Status.BEFORE_CHARTS -> "There were no charts that early. The first number one here is from ${NumberOnes.FIRST_US_CHART.format(shortDate)}, in the US."
                Status.IN_FUTURE -> "That date hasn't happened yet."
                Status.NO_LIST -> "The tablet hasn't got the list of number ones yet. Try again in a moment."
            }
    }

    sealed interface Found {
        data class Song(val track: Track) : Found
        data class Problem(val text: String) : Found
    }

    suspend fun lookup(date: LocalDate): Lookup {
        if (date.isAfter(LocalDate.now())) return Lookup(date, Status.IN_FUTURE)
        val chart = NumberOnes.chartFor(date) ?: return Lookup(date, Status.BEFORE_CHARTS)
        val list = if (chart == Chart.UK) numberOnes.list.value else usNumberOnes.list()
        val around = NumberOnes.around(list, date) ?: return Lookup(date, Status.NO_LIST)
        val shown = if (neighbours()) listOfNotNull(around.before, around.that, around.after) else listOf(around.that)
        val rows = shown.map { Row(it, chart, it == around.that, source(it)) }
        return Lookup(date, if (chart == Chart.UK) Status.UK else Status.US, rows)
    }

    /** The number one that reached the top in the chart week ending [week] (no week is in both lists). */
    suspend fun byWeek(week: LocalDate): NumberOne? =
        numberOnes.list.value.find { it.weekEnding == week } ?: usNumberOnes.list().find { it.weekEnding == week }

    suspend fun source(n: NumberOne): Source {
        tabletMatch().findSong(n.artist, n.title)?.let { return Source.Tablet(it) }
        songListed(n)?.let { return it }
        searched[n.weekEnding]?.let { return Source.Searched(it) }
        return when {
            youTubeKey().isNullOrBlank() -> Source.Unavailable("Not on the tablet or in the song list, and searching YouTube needs a key")
            search.left.value == 0 -> Source.Unavailable("Not on the tablet or in the song list, and today's YouTube searches are used up")
            else -> Source.Search
        }
    }

    /** The song to play for [n]; a search happens here if it's needed. */
    suspend fun track(n: NumberOne): Found = when (val s = source(n)) {
        is Source.Tablet -> Found.Song(s.track)
        is Source.SongList -> Found.Song(s.track)
        is Source.Searched -> Found.Song(s.track)
        is Source.Unavailable -> Found.Problem(s.why)
        Source.Search -> searchFor(n)
    }

    /** The song [n] would play, named as it would be, without spending a search (to ask about a song removed for good). */
    suspend fun named(n: NumberOne): Track = when (val s = source(n)) {
        is Source.Tablet -> s.track
        is Source.SongList -> s.track
        is Source.Searched -> s.track
        is Source.Unavailable, Source.Search -> Track(id = "", title = searchTitle(n), artist = n.artist, durationSec = 0)
    }

    /** The first side of a double A-side ("Title / Other title"). */
    private fun searchTitle(n: NumberOne) = n.title.split(" / ").first()

    private suspend fun searchFor(n: NumberOne): Found {
        val key = youTubeKey()
        if (key.isNullOrBlank()) return Found.Problem("Searching YouTube needs a key")
        search.refresh()
        if (search.left.value == 0) return Found.Problem("Today's YouTube searches are used up")
        val title = searchTitle(n)
        return when (val r = search.search("${n.artist} $title", key)) {
            // Shown under the chart's names rather than the video's ("Gary Numan - Cars HD", a label's channel).
            is YouTubeApi.SearchResult.Found -> r.tracks.firstOrNull()
                ?.copy(title = title, artist = n.artist)
                ?.also { searched[n.weekEnding] = it }
                ?.let { Found.Song(it) }
                ?: Found.Problem("YouTube found nothing for \"$title\" that can play here")
            is YouTubeApi.SearchResult.Refused ->
                Found.Problem(if (r.problem == YouTubeText.KeyProblem.USED_UP) "Today's YouTube searches are used up" else r.problem.text)
            YouTubeApi.SearchResult.Offline -> Found.Problem("No internet, so YouTube can't be searched")
        }
    }

    /** [n] in the owner's song list: its tablet copy, which may write the names differently, else the list's video. */
    private suspend fun songListed(n: NumberOne): Source? {
        val titles = (listOf(n.title) + n.title.split(" / ").map { it.trim() }).distinct()
        for (title in titles) {
            val entry = library.songListEntry(n.artist, title) ?: continue
            entry.listId?.let(tabletMatch()::findListed)?.let { return Source.Tablet(it) }
            val id = entry.videoId ?: continue
            return Source.SongList(youTubeTrack(YouTubeVideo(id, entry.videoStart ?: 0, entry.videoEnd), title, n.artist))
        }
        return null
    }

    /** Search results by chart week, so each number one is searched for at most once while the app is open. */
    private val searched = ConcurrentHashMap<LocalDate, Track>()

    private var matcher: Pair<List<Track>, TabletMatch>? = null

    private fun tabletMatch(): TabletMatch = synchronized(this) {
        val library = songs.value.orEmpty()
        matcher?.takeIf { it.first === library }?.second ?: TabletMatch(library).also { matcher = library to it }
    }

    private companion object {
        val shortDate = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.UK)
    }
}

package io.github.greeeny101.musicplayer.youtube

import io.github.greeeny101.musicplayer.library.SongMatch
import io.github.greeeny101.musicplayer.mix.Everything
import io.github.greeeny101.musicplayer.model.Track
import java.util.concurrent.ConcurrentHashMap

/**
 * Finding a YouTube video's song on the tablet, so staff can play the tablet's copy instead (decided
 * 2026-12-20). Both the artist and the title must match; a cover by another artist doesn't count.
 *
 * YouTube titles are messy: "The Killers - Mr. Brightside (Official Music Video) [4K]" posted by
 * "TheKillersVEVO", or just "Mr. Brightside" posted by "The Killers - Topic". So the artist is taken from
 * "Artist - Title" when the title has one (either way round), and otherwise from the channel's name.
 * Live and remix videos match the studio song on purpose: staff are asked, so they can still choose YouTube.
 *
 * From step 9b the companion's tablet copies carry the song list's id, which for most songs is the id of their video:
 * the very same video is found by that, whatever it's called.
 */
class TabletMatch(library: List<Track>) {

    /** Song keys (see [Everything.keys]) -> the song on the tablet; songs shown win, then the companion's copies. */
    private val byKey: Map<String, Track> = buildMap {
        library.filter { !it.isYouTube && it.uri != null }.sortedWith(compareBy({ it.hidden }, { !it.hasIdInFile })).forEach { track ->
            Everything.keys(track).forEach { putIfAbsent(it, track) }
        }
    }

    /** The tablet's copy of [video]'s song, or null. */
    fun find(video: Track): Track? {
        if (!video.isYouTube) return null
        return video.listId?.let(::findListed) ?: guesses(video.title, video.artist).firstNotNullOfOrNull { (artist, title) ->
            keys(artist, title).firstNotNullOfOrNull(byKey::get)
        }
    }

    /** The tablet's copy of the song the owner's song list knows as [listId]. */
    fun findListed(listId: String): Track? = byKey[SongMatch.idKey(listId)]

    /** The tablet's copy of a song known by its artist and title (a UK number one); either side of "A / B" counts. */
    fun findSong(artist: String, title: String): Track? {
        val titles = (listOf(title) + title.split(" / ").map { it.trim() }.filter { it.isNotEmpty() }).distinct()
        return titles.firstNotNullOfOrNull { t -> keys(artist, t).firstNotNullOfOrNull(byKey::get) }
    }

    companion object {
        const val SONGS_SHOWN = 5

        /**
         * Songs on the tablet whose title or artist has every typed word, so they can be played without a
         * search (YouTube screen and phone page). Hidden songs come last; nothing for under 2 letters.
         */
        fun songsMatching(library: List<Track>, typed: String, max: Int = SONGS_SHOWN): List<Track> {
            val words = typed.trim().split(Regex("\\s+")).map(SongMatch::norm).filter { it.isNotEmpty() }
            if (words.sumOf { it.length } < 2) return emptyList()
            return library.filter { t ->
                val title = tidied(t.title)
                val artist = tidied(t.artist)
                words.all { title.contains(it) || artist.contains(it) }
            }.sortedBy { it.hidden }.take(max)
        }

        /**
         * Titles and artists tidied by [SongMatch.norm], which is slow: done for every song on each letter typed,
         * it made typing lag on the bar tablet once it had 4,000 songs (2026-12-23). [warm] fills it in the background.
         */
        private val tidiedText = ConcurrentHashMap<String, String>()

        private fun tidied(text: String): String = tidiedText.getOrPut(text) { SongMatch.norm(text) }

        /** Tidies [track]'s title and artist ahead of the first search (called in the background as songs load). */
        fun warm(track: Track) {
            tidied(track.title)
            tidied(track.artist)
        }

        /**
         * Is [video] (a search result) the song [artist] – [title]? Both must match, as for "Already on this tablet";
         * live and remix videos count. With no artist known, the title alone has to match.
         */
        fun isSong(video: Track, artist: String?, title: String): Boolean {
            val guesses = guesses(video.title, video.artist)
            if (artist.isNullOrBlank()) {
                val want = SongMatch.norm(SongMatch.baseTitle(title))
                return want.isNotEmpty() && guesses.any { (_, t) -> SongMatch.norm(SongMatch.baseTitle(t)) == want }
            }
            val want = SongMatch.keys(artist, title).toSet()
            return guesses.any { (a, t) -> keys(a, t).any(want::contains) }
        }

        /** The first of [results] that is the song, or null (step 6c: then it's "Not on YouTube"). */
        fun firstMatching(results: List<Track>, artist: String?, title: String): Track? = results.firstOrNull { isSong(it, artist, title) }

        /** Every [SongMatch] key [video]'s song could have, by all the [guesses] (for the Removed for good list). */
        fun songKeys(video: Track): List<String> = guesses(video.title, video.artist).flatMap { (a, t) -> keys(a, t) }.distinct()

        /** (artist, title) pairs the video could be, most likely first. */
        internal fun guesses(videoTitle: String, channel: String): List<Pair<String, String>> {
            val title = tidy(videoTitle)
            val parts = title.split(" - ", " – ", " — ", limit = 2).map { it.trim() }
            return buildList {
                if (parts.size == 2 && parts.all { it.isNotEmpty() }) {
                    add(parts[0] to parts[1])
                    add(parts[1] to parts[0])
                }
                add(channelArtist(channel) to title)
            }
        }

        /** "Mr. Brightside (Official Music Video) [4K] | The Killers" -> "Mr. Brightside | The Killers" without the tags. */
        internal fun tidy(videoTitle: String): String = withoutTags(videoTitle.replace(brackets, " "))

        /**
         * (artist, title) to save [videoTitle] under: the likeliest guess, still reading like a name. Brackets that are part of
         * it stay ("Don't You (Forget About Me)", "(Live)"); the video's own tags go. Staff can correct it.
         */
        fun names(videoTitle: String, channel: String): Pair<String, String> {
            val title = withoutTags(videoTitle.replace(brackets) { if (hasTags(it.value)) " " else it.value })
            val by = channelArtist(channel).let { if (vevoChannel.containsMatchIn(channel)) it.replace(joinedWords, " ") else it }
            val parts = title.split(" - ", " – ", " — ", limit = 2).map { it.trim() }
            if (parts.size != 2 || parts.any { it.isEmpty() }) return by to title.ifEmpty { videoTitle.trim() }
            // "Title - Artist", when the channel says so.
            val (first, second) = parts
            return if (nameOnly(second) == nameOnly(by)) second to first else first to second
        }

        /** Whether [title] still has a video's own words in it, like "(Official Video)" or "[HD]". */
        fun hasTags(title: String): Boolean = videoTag.containsMatchIn(title) || junk.containsMatchIn(title)

        private fun nameOnly(artist: String): String = SongMatch.norm(artist).removePrefix("the")

        private fun withoutTags(text: String): String {
            var t = text.replace(junk, " ")
            // "Title | Artist" and "Title // Artist" read like "Title - Artist".
            t = t.replace(bars, " - ")
            t = t.replace('"', ' ').replace('“', ' ').replace('”', ' ')
            return t.replace(spaces, " ").trim().trim('-', '–', ' ')
        }

        /** "TheKillersVEVO" -> "TheKillers"; "The Killers - Topic" -> "The Killers"; "ABBA Official" -> "ABBA". */
        internal fun channelArtist(channel: String): String =
            channel
                .replace(topicChannel, "")
                .replace(vevoChannel, "")
                .replace(channelWords, "")
                .trim()

        /**
         * Keys for one guess. Channel names often have no spaces ("TheKillers"), so a leading "the" is
         * also tried without it, as the tablet's keys drop "The" ("The Killers" -> "killers").
         */
        private fun keys(artist: String, title: String): List<String> {
            val keys = SongMatch.keys(artist, title).toMutableList()
            val title = SongMatch.norm(SongMatch.baseTitle(title))
            val joined = SongMatch.norm(artist)
            if (joined.startsWith("the") && joined.length > 3 && title.isNotEmpty()) keys += "${joined.removePrefix("the")}|$title"
            return keys.distinct()
        }

        // Made once: a playlist's thousands of videos go through these when it loads.
        private val brackets = Regex("""\([^)]*\)|\[[^]]*]""")
        private val bars = Regex("""\s*(\||//)\s*""")
        private val videoTag = Regex("""\b(official|video|clip)\b|^.\s*(19|20)\d\d\s*.$""", RegexOption.IGNORE_CASE)
        private val joinedWords = Regex("""(?<=[a-z])(?=[A-Z])""")
        private val spaces = Regex("""\s+""")
        private val topicChannel = Regex("""\s*-\s*Topic$""", RegexOption.IGNORE_CASE)
        private val vevoChannel = Regex("""VEVO$""")
        private val channelWords = Regex("""\s+(official|music|tv|channel)\b.*$""", RegexOption.IGNORE_CASE)
        private val junk = Regex(
            """\b(official\s+(music\s+)?(video|audio|lyric\s+video|visuali[sz]er)|lyric\s+video|lyrics?|music\s+video|""" +
                """video\s+oficial|hd|hq|4k|1080p|720p|remaster(ed)?(\s+\d{4})?|audio)\b""",
            RegexOption.IGNORE_CASE,
        )
    }
}

package io.github.greeeny101.musicplayer.model

/** Decade buckets used by the mix faders. Anything before 1970 counts as 60s. */
enum class Decade(val label: String) {
    SIXTIES("60s"),
    SEVENTIES("70s"),
    EIGHTIES("80s"),
    NINETIES("90s"),
    TWO_THOUSANDS("00s"),
    TWENTY_TENS("10s"),
    TWENTY_TWENTIES("20s"),
    UNKNOWN("??");

    companion object {
        fun of(year: Int?): Decade = when {
            year == null -> UNKNOWN
            year < 1970 -> SIXTIES
            year < 1980 -> SEVENTIES
            year < 1990 -> EIGHTIES
            year < 2000 -> NINETIES
            year < 2010 -> TWO_THOUSANDS
            year < 2020 -> TWENTY_TENS
            else -> TWENTY_TWENTIES
        }

        /** Every decade except [UNKNOWN]: the choices when fixing song info. */
        val known: List<Decade> = entries.filter { it != UNKNOWN }
    }
}

enum class TrackSource { LOCAL, YOUTUBE }

data class Track(
    val id: String,
    val title: String,
    val artist: String,
    val album: String? = null,
    val year: Int? = null,
    val genre: String? = null,
    val durationSec: Int,
    val folder: String = "/Music",
    val source: TrackSource = TrackSource.LOCAL,
    /** Set in the app ("Fix song info"); the music file itself is never changed. */
    val decadeOverride: Decade? = null,
    val genreOverride: String? = null,
    /** Hidden songs stay in the library but never play in the mix. */
    val hidden: Boolean = false,
    /** Where the file is (a content:// address from Android's media list); null for YouTube. */
    val uri: String? = null,
    /** The decade worked out from names and tags (see SongInfoRules); [year] is only set when it can be trusted. */
    val guessedDecade: Decade? = null,
) {
    val decade: Decade get() = decadeOverride ?: guessedDecade ?: Decade.of(year)
    val effectiveGenre: String? get() = genreOverride ?: genre
    val isYouTube: Boolean get() = source == TrackSource.YOUTUBE
    val needsInfo: Boolean get() = !isYouTube && (decade == Decade.UNKNOWN || effectiveGenre == null)
}

/** One entry in Up Next. [key] is unique even when the same song is queued twice. */
data class QueueItem(val key: Long, val track: Track, val isRequest: Boolean)

data class Playlist(
    val id: String,
    val name: String,
    val trackIds: List<String>,
    val youTubeCount: Int = 0,
    val receivedFrom: String? = null,
    val receivedOn: String? = null,
)

/** Fader positions (0–100 per decade) and genres switched off. */
data class MixSettings(
    val faders: Map<Decade, Int>,
    val skippedGenres: Set<String>,
)

data class MixPreset(val name: String, val mix: MixSettings)

sealed interface PlaySource {
    data object Everything : PlaySource
    /**
     * One or more playlists played together. A song in more than one of them is no more likely to play.
     * Without [shuffle] they play in order, one playlist after another.
     */
    data class FromPlaylists(val playlistIds: List<String>, val shuffle: Boolean) : PlaySource
}

data class YouTubeResult(
    val videoId: String,
    val title: String,
    val channel: String,
    val durationSec: Int,
)

val EQ_BAND_LABELS = listOf("31", "62", "125", "250", "500", "1k", "2k", "4k", "8k", "16k")

/** Offered when fixing song info, alongside the genres already in the library. */
val COMMON_GENRES = listOf(
    "Blues", "Country", "Dance", "Disco", "Electronic", "Folk", "Funk", "Hip-Hop", "Indie",
    "Jazz", "Metal", "Pop", "Punk", "R&B", "Reggae", "Rock", "Soul",
)

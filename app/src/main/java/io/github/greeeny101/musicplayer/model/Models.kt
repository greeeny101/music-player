package io.github.greeeny101.musicplayer.model

/** Decade buckets used by the mix faders. Anything before 1960 counts as 50s. */
enum class Decade(val label: String) {
    FIFTIES("50s"),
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
            year < 1960 -> FIFTIES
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

/** Shown for tablet songs whose file names no artist; two such songs are never the same song by name. */
const val UNKNOWN_ARTIST = "Unknown artist"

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
    /**
     * The decade worked out from names, tags, the owner's song list or the online lookup (see SongInfoRules);
     * [year] is only set when it can be trusted.
     */
    val guessedDecade: Decade? = null,
    /** When it last started playing (milliseconds since 1970), for the "don't repeat within N hours" rule. */
    val lastPlayedAt: Long? = null,
    /** A cover picture from the owner's song list, used when the file has none. */
    val coverUrl: String? = null,
    /** The year was found online and nobody has confirmed it yet (listed in Fix song info). */
    val foundOnlineToCheck: Boolean = false,
    /** The owner's song list has this song (its year, cover or both; for a YouTube song, its id). */
    val inSongList: Boolean = false,
    /** When the song came onto the tablet (milliseconds since 1970); 0 if not known, or for YouTube. */
    val addedAt: Long = 0,
    /** How loud the song is, in LUFS, for auto-level. Null until measured, or when it couldn't be. */
    val loudnessLufs: Float? = null,
    /** Measuring has been done (or tried: then [loudnessLufs] stays null and the song plays as it is). */
    val loudnessMeasured: Boolean = false,
    /** "Remember for this song": the volume and EQ it starts with. */
    val savedSound: SavedSound? = null,
    /** The video, for YouTube songs (see [youTubeTrack]). */
    val video: YouTubeVideo? = null,
    /** The file's name, for the order of folder playlists ("01 - …" first). Empty for YouTube. */
    val fileName: String = "",
    /** The file's size, which with its name tells whether a phone's file is this very one (phase 7). */
    val sizeBytes: Long = 0,
    /**
     * Which song of the owner's song list this is, by the list's own id (step 9b): two tracks with the same one are
     * the same song, however their names are written. A song that isn't in the list may still have one that matches
     * nothing (a video's own id, or a tablet copy of a song the list has dropped).
     */
    val listId: String? = null,
    /** The song list's id is written in the file: a tablet copy made by the companion, chosen before other copies. */
    val hasIdInFile: Boolean = false,
) {
    val decade: Decade get() = decadeOverride ?: guessedDecade ?: Decade.of(year)
    val effectiveGenre: String? get() = genreOverride ?: genre
    val isYouTube: Boolean get() = source == TrackSource.YOUTUBE

    /** A playlist song not on the tablet whose video isn't known yet (step 6c): YouTube is searched at its turn. */
    val toFind: Boolean get() = isYouTube && video == null

    /** [listId] when it's certainly the song list's: a video may only have its own id, which the list needn't know. */
    val knownListId: String? get() = listId?.takeIf { !isYouTube || inSongList }
    val needsInfo: Boolean get() = !isYouTube && (decade == Decade.UNKNOWN || effectiveGenre == null)
}

/**
 * A change to a song's decade or genre made in the app: [value] sets it, null goes back to what the app
 * works out by itself ("Automatic").
 */
data class InfoChange<T : Any>(val value: T?)

/** One entry in Up Next. [key] is unique even when the same song is queued twice. */
data class QueueItem(val key: Long, val track: Track, val isRequest: Boolean)

/** A song's remembered sound: "this song" volume in dB and one EQ value in dB per band. */
data class SavedSound(val trimDb: Int, val eq: List<Float>)

data class Playlist(
    val id: String,
    val name: String,
    /** What plays, in order: tablet song ids and YouTube track ids. */
    val trackIds: List<String>,
    /** How many of [trackIds] play from YouTube. */
    val youTubeCount: Int = 0,
    /** Its songs stay out of Everything (Christmas, football teams), except between [joinFrom] and [joinTo]. */
    val keptOut: Boolean = false,
    /** Month × 100 + day, e.g. 1201 for 1 December (see PlaylistRules). */
    val joinFrom: Int? = null,
    val joinTo: Int? = null,
    /** For a playlist made from a folder in Music/Playlists: the folder's name. Its songs come from the folder. */
    val folder: String? = null,
    /**
     * The owner's song list, kept by the app: changed only by importing the list again. It feeds Everything and is
     * never shown or chosen as a playlist (decided 2026-12-24): as the source it would ignore kept-out playlists.
     */
    val isSongList: Boolean = false,
    /**
     * "Added to Everything": the YouTube songs staff added straight to Everything, without a playlist of their own
     * (decided 2027-01-02). It feeds Everything like the song list, but staff see it, to look through and take songs out.
     */
    val isAdded: Boolean = false,
    /** The YouTube songs among [trackIds] (they aren't in the library). */
    val videos: Map<String, Track> = emptyMap(),
    /** Songs shown under another id than the one saved (a tablet copy of a saved video): shown → saved. */
    val savedIds: Map<String, String> = emptyMap(),
    /** Long mixes that never come up at random, only when played by hand. */
    val byHandOnly: Set<String> = emptySet(),
    /** Songs searched for and not found on YouTube (step 6c): listed, never played. In [trackIds] and [videos]. */
    val notOnYouTube: Set<String> = emptySet(),
    /** How many of [trackIds] are still to find on YouTube. */
    val toFindCount: Int = 0,
    /** Imported from YouTube (step 6d): the YouTube playlist's id. */
    val youTubeListId: String? = null,
    /** A change found on YouTube and not applied yet: how many songs are new there, and removed from there. */
    val youTubeNew: Int = 0,
    val youTubeRemoved: Int = 0,
    /** When the tablet last looked at it on YouTube. */
    val youTubeCheckedAt: Long? = null,
    /** Deleted on YouTube, or made Private there; the tablet copy stays. */
    val youTubeGone: Boolean = false,
    /** Songs still to come from a phone (phase 7): not in [trackIds] yet. */
    val arriving: Int = 0,
) {
    val fromYouTube: Boolean get() = youTubeListId != null
    val youTubeChanged: Boolean get() = youTubeNew > 0 || youTubeRemoved > 0

    val isFolder: Boolean get() = folder != null

    /** Folder playlists and the song list can't be changed in the app. */
    val readOnly: Boolean get() = isFolder || isSongList

    /** Songs can be put in it as in any playlist. "Added to Everything" has its own way in ([isAdded]). */
    val takesSongs: Boolean get() = !readOnly && !isAdded

    /** A song of this playlist: from the tablet [library], or one of its YouTube songs. */
    fun track(id: String, library: Map<String, Track>): Track? = library[id] ?: videos[id]
}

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

    /** This source with a playlist taken out of it; Everything when that was the only one. */
    fun without(playlistId: String): PlaySource = when (this) {
        Everything -> this
        is FromPlaylists -> {
            val rest = playlistIds - playlistId
            if (rest.isEmpty()) Everything else copy(playlistIds = rest)
        }
    }
}

/**
 * A YouTube video to play, from [startSec] to [endSec] (null: to the end). Part of a video is for the
 * song list's mix segments (phase 6); requests play the whole video.
 */
data class YouTubeVideo(val id: String, val startSec: Int = 0, val endSec: Int? = null) {
    val watchUrl: String get() = "https://www.youtube.com/watch?v=$id" + if (startSec > 0) "&t=${startSec}s" else ""
    val thumbnailUrl: String get() = "https://i.ytimg.com/vi/$id/mqdefault.jpg"

    /** The id the song list gives a song with this video: the video's own, with "@<start second>" for a part of it. */
    val listId: String get() = if (startSec > 0 || endSec != null) "$id@$startSec" else id
}

/**
 * A YouTube song. [durationSec] is 0 when it isn't known yet (pasted links): the player reports it.
 * Part of a video gets its own id, so it isn't mistaken for the whole video.
 */
fun youTubeTrack(video: YouTubeVideo, title: String, channel: String, durationSec: Int = 0): Track = Track(
    id = "yt:${video.id}" + if (video.startSec > 0 || video.endSec != null) "@${video.startSec}-${video.endSec ?: ""}" else "",
    title = title,
    artist = channel,
    durationSec = durationSec,
    source = TrackSource.YOUTUBE,
    coverUrl = video.thumbnailUrl,
    video = video,
    listId = video.listId,
)

val EQ_BAND_LABELS = listOf("31", "62", "125", "250", "500", "1k", "2k", "4k", "8k", "16k")


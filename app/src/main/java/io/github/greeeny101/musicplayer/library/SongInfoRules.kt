package io.github.greeeny101.musicplayer.library

import io.github.greeeny101.musicplayer.model.Decade

/** Where a song's decade came from, so the Fix song info screen can explain it. */
enum class DecadeSource {
    /** A decade in the album or folder name, e.g. "80s Top Hits". */
    NAME,

    /** A decade word inside the genre tag, e.g. "Pop,80s". */
    GENRE_TAG,

    /** The year tag, on an album that isn't a compilation or best-of. */
    YEAR_TAG,

    /** Nothing usable: shown as No year until looked up online or fixed by hand. */
    NONE,
}

/** Where the year (or decade) the app finally uses came from. */
enum class YearSource { NAME, GENRE_TAG, YEAR_TAG, SONG_LIST, ONLINE, NONE }

/** The decade the mix uses and the year shown (null when only the decade is known). */
data class SongYear(val decade: Decade?, val year: Int?, val source: YearSource)

/**
 * Turns messy tags into the decade and genre the mix uses (decided 2026-12-18):
 * - decade: a decade in the album or folder name wins, then a decade word in the genre tag, then the year tag,
 *   except on compilations and best-ofs, where the year tag is usually the release date of the compilation;
 * - genre: the first genre in the tag, tidied ("Dance.Pop,Rock,Slow,80s" becomes "Dance Pop").
 *
 * The music files are never changed; this only decides what the app shows and mixes by.
 */
object SongInfoRules {

    data class Result(
        val decade: Decade?,
        val source: DecadeSource,
        /** The year tag when it can be trusted, otherwise null. */
        val year: Int?,
        val genre: String?,
    )

    fun analyse(
        album: String?,
        albumArtist: String?,
        folder: String?,
        yearTag: Int?,
        genreTag: String?,
        thisYear: Int,
    ): Result {
        val compilation = isCompilation(album, albumArtist, folder)
        val validYear = yearTag?.takeIf { it in 1900..thisYear + 1 }
        val trustedYear = validYear?.takeIf { !compilation }
        val genre = cleanGenre(genreTag)

        val fromName = decadeIn(album) ?: folderSegments(folder).firstNotNullOfOrNull(::decadeIn)
        val fromGenreTag = genreTag?.let(::decadeIn)
        val (decade, source) = when {
            fromName != null -> fromName to DecadeSource.NAME
            fromGenreTag != null -> fromGenreTag to DecadeSource.GENRE_TAG
            trustedYear != null -> Decade.of(trustedYear) to DecadeSource.YEAR_TAG
            else -> null to DecadeSource.NONE
        }
        // A year that disagrees with the decade we settled on would only confuse staff ("80s, 2025").
        val shownYear = trustedYear?.takeIf { decade == null || Decade.of(it) == decade }
        return Result(decade, source, shownYear, genre)
    }

    /**
     * Combines what the file says ([analyse]) with the owner's song list and the online lookup
     * (decided 2026-12-18):
     * - the song list and the file: the **earliest** year wins. The list sometimes has a re-release year
     *   (Thriller 2008), which is always later than the original; and a genuine 1979 song on an
     *   "80s" compilation moves to the 70s;
     * - the online lookup only fills a gap, when nothing else gave a decade.
     */
    fun choose(
        decade: Decade?,
        source: DecadeSource,
        year: Int?,
        listYear: Int?,
        onlineYear: Int?,
    ): SongYear {
        val fromFile = source.toYearSource()
        if (listYear != null) {
            val listDecade = Decade.of(listYear)
            return when {
                decade == null -> SongYear(listDecade, listYear, YearSource.SONG_LIST)
                year != null -> if (listYear < year) SongYear(listDecade, listYear, YearSource.SONG_LIST) else SongYear(decade, year, fromFile)
                listDecade.ordinal < decade.ordinal -> SongYear(listDecade, listYear, YearSource.SONG_LIST)
                // The list agrees with the name's decade, so its year can be shown too.
                listDecade == decade -> SongYear(decade, listYear, YearSource.SONG_LIST)
                else -> SongYear(decade, null, fromFile)
            }
        }
        if (decade != null) return SongYear(decade, year, fromFile)
        if (onlineYear != null) return SongYear(Decade.of(onlineYear), onlineYear, YearSource.ONLINE)
        return SongYear(null, null, YearSource.NONE)
    }

    private fun DecadeSource.toYearSource() = when (this) {
        DecadeSource.NAME -> YearSource.NAME
        DecadeSource.GENRE_TAG -> YearSource.GENRE_TAG
        DecadeSource.YEAR_TAG -> YearSource.YEAR_TAG
        DecadeSource.NONE -> YearSource.NONE
    }

    // ------------------------------------------------------------------ decades in names

    private val decadeNumber = Regex("""(?<![0-9])(?:19)?([4-9])0\s?'?s\b""", RegexOption.IGNORE_CASE)
    private val decadeNumber2000 = Regex("""(?<![0-9])(?:20([0-2])0\s?'?s|00\s?'?s)\b""", RegexOption.IGNORE_CASE)
    private val decadeWords = mapOf(
        "fifties" to Decade.FIFTIES,
        "sixties" to Decade.SIXTIES,
        "seventies" to Decade.SEVENTIES,
        "eighties" to Decade.EIGHTIES,
        "nineties" to Decade.NINETIES,
        "noughties" to Decade.TWO_THOUSANDS,
    )

    /**
     * The decade a name refers to, e.g. "80s Top Hits", "The Best of the 1970s", "Eighties Anthems".
     * Null when there's none, or when the name mentions more than one ("70s & 80s Hits").
     */
    fun decadeIn(text: String?): Decade? {
        if (text.isNullOrBlank()) return null
        val found = mutableSetOf<Decade>()
        decadeNumber.findAll(text).forEach { m ->
            found += when (m.groupValues[1]) {
                "4", "5" -> Decade.FIFTIES // anything before 1960 counts as 50s
                "6" -> Decade.SIXTIES
                "7" -> Decade.SEVENTIES
                "8" -> Decade.EIGHTIES
                else -> Decade.NINETIES
            }
        }
        decadeNumber2000.findAll(text).forEach { m ->
            found += when (m.groupValues[1]) {
                "1" -> Decade.TWENTY_TENS
                "2" -> Decade.TWENTY_TWENTIES
                else -> Decade.TWO_THOUSANDS // "2000s" or "00s"
            }
        }
        val lower = text.lowercase()
        decadeWords.forEach { (word, decade) -> if (Regex("""\b$word\b""").containsMatchIn(lower)) found += decade }
        return found.singleOrNull()
    }

    /** Folder names from the deepest up, skipping ones that say nothing about the music. */
    private fun folderSegments(folder: String?): List<String> =
        folder.orEmpty().split('/').map { it.trim() }.filter { it.isNotEmpty() && it.lowercase() !in genericFolders }.reversed()

    private val genericFolders = setOf("music", "download", "downloads", "documents", "audio", "mp3", "songs", "sdcard")

    // ------------------------------------------------------------------ compilations

    private val variousArtists = setOf("va", "v.a.", "v/a", "various", "various artists", "varios artistas", "verschiedene")
    private val compilationWords = Regex(
        """\b(best of|greatest hits|hits|collection|anthology|essential|essentials|the very best|platinum|gold|""" +
            """singles|classics|anthems|compilation|ultimate|now that'?s what|top \d+)\b""",
        RegexOption.IGNORE_CASE,
    )

    /** Compilations and best-ofs, where the year tag is usually when the album came out, not the song. */
    fun isCompilation(album: String?, albumArtist: String?, folder: String?): Boolean {
        if (albumArtist?.trim()?.lowercase() in variousArtists) return true
        if (album != null && compilationWords.containsMatchIn(album.replace('_', ' '))) return true
        val lastFolder = folder.orEmpty().trimEnd('/').substringAfterLast('/').replace('_', ' ')
        return lastFolder.startsWith("VA ", ignoreCase = true) || lastFolder.startsWith("VA-", ignoreCase = true) ||
            compilationWords.containsMatchIn(lastFolder)
    }

    // ------------------------------------------------------------------ genres

    private val notGenres = setOf("slow", "fast", "other", "unknown", "<unknown>", "misc", "none", "genre", "various")
    private val spellings = mapOf(
        "hip hop" to "Hip-Hop", "hiphop" to "Hip-Hop", "hip-hop" to "Hip-Hop", "rap" to "Hip-Hop",
        "r&b" to "R&B", "rnb" to "R&B", "r 'n' b" to "R&B", "rhythm and blues" to "R&B",
        "rock & roll" to "Rock & Roll", "rock and roll" to "Rock & Roll", "rock'n'roll" to "Rock & Roll",
        "edm" to "EDM", "uk garage" to "UK Garage",
    )

    /** "Dance.Pop,Rock,Slow,80s" -> "Dance Pop": the first real genre in the tag, tidied. */
    fun cleanGenre(tag: String?): String? {
        if (tag.isNullOrBlank()) return null
        return tag.split(',', ';', '/', '|', '\\', '\u0000')
            .asSequence()
            .map { it.replace('.', ' ').replace('_', ' ').replace(Regex("""\s+"""), " ").trim() }
            .filter { it.isNotEmpty() }
            .filterNot { it.lowercase() in notGenres }
            .filterNot { decadeIn(it) != null && it.length <= 12 } // "80s", "1980s", "Eighties"
            .filterNot { it.trim('(', ')').all(Char::isDigit) } // old numeric genre codes like "(13)"
            .map { spellings[it.lowercase()] ?: tidyCase(it) }
            .firstOrNull()
    }

    private fun tidyCase(text: String): String =
        if (text == text.lowercase() || text == text.uppercase() && text.length > 2) {
            text.lowercase().split(' ').joinToString(" ") { word -> word.replaceFirstChar { it.uppercase() } }
        } else {
            text
        }
}

package io.github.greeeny101.musicplayer.library

import java.text.Normalizer

/**
 * Matching the same song written different ways: "Guns N’ Roses" / "Guns N' Roses",
 * "Venus (Remastered 2007)" / "Venus", "Tina Turner & Eros Ramazzotti" / "Tina Turner".
 * Used for the owner's song list and for the online lookup.
 */
object SongMatch {

    /**
     * Keys a song can be found under: full artist and main artist, each with the title's main part.
     * The same function is used on both sides, so "The Police – Roxanne (Live)" finds "Police, Roxanne".
     */
    fun keys(artist: String?, title: String?): List<String> {
        val t = norm(baseTitle(title ?: return emptyList()))
        if (t.isEmpty() || artist.isNullOrBlank()) return emptyList()
        return listOf(norm(dropThe(artist)), norm(dropThe(mainArtist(artist))))
            .filter { it.isNotEmpty() }
            .distinct()
            .map { "$it|$t" }
    }

    /**
     * The key for a song's id in the owner's song list (step 9b), used beside [keys] and tried first: it's exact, where
     * names can be written differently. It has a colon, which [keys] never do, so the two can share a map.
     */
    fun idKey(listId: String): String = "id:$listId"

    /**
     * Artist and title for a file with no artist tag, from names like "006. Bananarama - Venus".
     * Only " - " with spaces counts, because many names have a hyphen in them (a-ha, Jay-Z).
     */
    fun fromName(name: String): Pair<String, String>? {
        val clean = name.replace(leadingTrackNumber, "").trim()
        val parts = clean.split(" - ", " – ", " — ", limit = 2)
        if (parts.size != 2) return null
        val (artist, title) = parts.map { it.trim() }
        return if (artist.isNotEmpty() && title.isNotEmpty()) artist to title else null
    }

    /**
     * A file's artist and title from its tags; one with no artist is often named "Artist - Title". [title] is the
     * file's name when it has no title tag.
     */
    fun artistAndTitle(artist: String?, title: String): Pair<String?, String> =
        if (artist.isNullOrBlank()) fromName(title) ?: (null to title) else artist to title

    /** Lower case, no accents or punctuation, "&" read as "and". */
    fun norm(text: String): String =
        Normalizer.normalize(text, Normalizer.Form.NFD)
            .replace(accents, "")
            .lowercase()
            .replace("&", " and ")
            .replace(notLetters, "")

    /** "Venus (Remastered 2007) - Single Version" -> "Venus"; "Still D.R.E. ft. Snoop Dogg" -> "Still D.R.E." */
    fun baseTitle(title: String): String {
        var t = title.replace(brackets, " ")
        t = t.split(" - ", " – ").let { parts ->
            if (parts.size > 1 && versionWords.containsMatchIn(parts.drop(1).joinToString(" "))) parts.first() else t
        }
        t = t.split(featuring).first()
        return t.trim()
    }

    /** "Mike Oldfield feat. Bonnie Tyler" -> "Mike Oldfield", but band names like "Earth, Wind & Fire" stay whole. */
    fun withoutFeaturing(artist: String): String = artist.split(featuring).first().trim().ifEmpty { artist.trim() }

    /** "Tina Turner & Eros Ramazzotti" -> "Tina Turner"; "Mike Oldfield feat Bonnie Tyler" -> "Mike Oldfield". */
    fun mainArtist(artist: String): String = artist.split(artistJoiners).first().trim().ifEmpty { artist.trim() }

    private fun dropThe(artist: String): String = artist.trim().replace(leadingThe, "")

    private val accents = Regex("""\p{Mn}+""")
    private val notLetters = Regex("""[^a-z0-9]+""")
    private val brackets = Regex("""\([^)]*\)|\[[^]]*]""")
    private val versionWords = Regex(
        """\b(remaster(ed)?|version|edit|mix|remix|live|mono|stereo|single|radio|extended|demo|acoustic|official)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val featuring = Regex("""\s+(feat\.?|ft\.?|featuring)\s+""", RegexOption.IGNORE_CASE)
    private val artistJoiners = Regex("""\s+(feat\.?|ft\.?|featuring|&|and|x|vs\.?|with)\s+|,\s*""", RegexOption.IGNORE_CASE)
    private val leadingThe = Regex("""^the\s+""", RegexOption.IGNORE_CASE)
    private val leadingTrackNumber = Regex("""^\s*\d{1,3}\s*[.\-_)]\s*""")

    // ------------------------------------------------------------------ online lookup answers

    /** One version of a song from the music database. */
    data class Candidate(val title: String, val artist: String, val score: Int, val firstYear: Int?)

    /**
     * The year a song first came out, from the music database's answers: the earliest year among
     * versions whose title and artist really match. Re-releases and remasters come out later, so taking
     * the earliest avoids them (the same "earliest year wins" rule as the owner's song list).
     */
    fun earliestYear(artist: String, title: String, candidates: List<Candidate>, thisYear: Int): Int? {
        val wantTitle = norm(baseTitle(title))
        val wantArtists = setOf(norm(dropThe(artist)), norm(dropThe(mainArtist(artist))))
        return candidates
            .asSequence()
            .filter { it.score >= MIN_SCORE }
            .filter { norm(baseTitle(it.title)) == wantTitle }
            .filter { c ->
                val got = norm(dropThe(c.artist))
                val gotMain = norm(dropThe(mainArtist(c.artist)))
                got in wantArtists || gotMain in wantArtists || wantArtists.any { it.isNotEmpty() && got.contains(it) }
            }
            .mapNotNull { it.firstYear }
            .filter { it in 1900..thisYear }
            .minOrNull()
    }

    private const val MIN_SCORE = 70
}

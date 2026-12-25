package io.github.greeeny101.musicplayer.library

import java.util.Locale

/**
 * What a new version of the owner's song list changed (step 9c): the songs it added and removed, and those whose year
 * or genre is different. Shown under Details in Fix song info, since a list from GitHub is imported without asking.
 */
data class SongListChanges(
    val added: List<Song> = emptyList(),
    val removed: List<Song> = emptyList(),
    val years: List<Change> = emptyList(),
    val genres: List<Change> = emptyList(),
) {
    /** A song as the list names it; a long mix may have no artist. */
    data class Song(val artist: String?, val title: String)

    /** [song]'s year or genre: null when the list has none. */
    data class Change(val song: Song, val from: String?, val to: String?)

    val isEmpty: Boolean get() = added.isEmpty() && removed.isEmpty() && years.isEmpty() && genres.isEmpty()

    /** "+12 songs, 2 removed, 3 years and 5 genres changed"; "2 songs removed" when none were added. */
    fun summary(): String {
        if (isEmpty) return "no songs, years or genres changed"
        val changed = listOfNotNull(count(years.size, "year"), count(genres.size, "genre")).joinToString(" and ")
        return listOfNotNull(
            count(added.size, "song")?.let { "+$it" },
            count(removed.size, "song")?.let { if (added.isEmpty()) "$it removed" else "%,d removed".format(Locale.UK, removed.size) },
            changed.takeIf { it.isNotEmpty() }?.let { "$it changed" },
        ).joinToString(", ")
    }

    private fun count(n: Int, what: String): String? = if (n == 0) null else if (n == 1) "1 $what" else "%,d ${what}s".format(Locale.UK, n)

    /**
     * One song of the list as saved on the tablet, for comparing the list before and after an import. [ids]: the list's
     * ids for it, its video's first; [names]: its [SongMatch.keys], the full artist's first.
     */
    data class Listed(val song: Song, val year: Int?, val genre: String?, val ids: List<String>, val names: List<String>)

    companion object {
        /**
         * Compares two versions of the list. A song is the same one when it has the same id, else the same artist and
         * title, so one whose name was put right, or that got a video, is neither added nor removed.
         */
        fun between(before: List<Listed>, after: List<Listed>): SongListChanges {
            val was = arrayOfNulls<Listed>(after.size)
            val taken = HashSet<Int>()
            // The surest way first for every song, so a song never takes another's place by a looser one.
            for (keysOf in listOf<(Listed) -> List<String>>({ it.ids }, { it.names.take(1) }, { it.names })) {
                val old = HashMap<String, MutableList<Int>>()
                before.forEachIndexed { i, song -> if (i !in taken) keysOf(song).forEach { old.getOrPut(it) { mutableListOf() } += i } }
                after.forEachIndexed { i, song ->
                    if (was[i] != null) return@forEachIndexed
                    val match = keysOf(song).firstNotNullOfOrNull { key -> old[key]?.firstOrNull { it !in taken } } ?: return@forEachIndexed
                    taken += match
                    was[i] = before[match]
                }
            }
            val pairs = after.indices.mapNotNull { i -> was[i]?.let { it to after[i] } }
            return SongListChanges(
                added = after.filterIndexed { i, _ -> was[i] == null }.map { it.song },
                removed = before.filterIndexed { i, _ -> i !in taken }.map { it.song },
                years = pairs.filter { (old, new) -> old.year != new.year }
                    .map { (old, new) -> Change(new.song, old.year?.toString(), new.year?.toString()) },
                genres = pairs.filter { (old, new) -> old.genre != new.genre }.map { (old, new) -> Change(new.song, old.genre, new.genre) },
            )
        }
    }
}

/** The last time the song list was imported: by itself from GitHub, or by hand. Kept as text ([toText]) in the app's files. */
data class SongListUpdate(
    val at: Long,
    val source: Source,
    /** How many songs the list has. */
    val songs: Int,
    /** Null for the tablet's first list, when there was nothing to compare it with. */
    val changes: SongListChanges?,
) {
    enum class Source { GITHUB, BY_HAND }

    /** "+12 songs, 3 years changed", or how many songs a first list has. */
    fun summary(): String = changes?.summary() ?: "%,d songs".format(Locale.UK, songs)

    fun toText(): String = buildString {
        line("list", at.toString(), source.name, songs.toString(), if (changes == null) "first" else "changes")
        changes?.added?.forEach { line("added", it.artist, it.title) }
        changes?.removed?.forEach { line("removed", it.artist, it.title) }
        changes?.years?.forEach { line("year", it.song.artist, it.song.title, it.from, it.to) }
        changes?.genres?.forEach { line("genre", it.song.artist, it.song.title, it.from, it.to) }
    }

    /** One line of values with tabs between; "" stands for null. */
    private fun StringBuilder.line(vararg values: String?) {
        values.joinTo(this, "\t") { it.orEmpty().replace(breaks, " ") }
        append('\n')
    }

    companion object {
        private val breaks = Regex("[\\t\\r\\n]+")

        /** Null when [text] isn't one of these. */
        fun fromText(text: String): SongListUpdate? {
            val lines = text.lineSequence().filter { it.isNotEmpty() }.map { it.split('\t') }.toList()
            val head = lines.firstOrNull()?.takeIf { it.size == 5 && it[0] == "list" } ?: return null
            val rows = lines.drop(1).groupBy { it[0] }
            fun song(row: List<String>) = SongListChanges.Song(row[1].ifEmpty { null }, row[2])
            fun songs(kind: String) = rows[kind].orEmpty().filter { it.size == 3 }.map(::song)
            fun changes(kind: String) = rows[kind].orEmpty().filter { it.size == 5 }
                .map { SongListChanges.Change(song(it), it[3].ifEmpty { null }, it[4].ifEmpty { null }) }
            return SongListUpdate(
                at = head[1].toLongOrNull() ?: return null,
                source = Source.entries.find { it.name == head[2] } ?: return null,
                songs = head[3].toIntOrNull() ?: return null,
                changes = if (head[4] == "first") null else SongListChanges(songs("added"), songs("removed"), changes("year"), changes("genre")),
            )
        }
    }
}

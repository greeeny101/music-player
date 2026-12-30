package io.github.greeeny101.musicplayer.downloads

import io.github.greeeny101.musicplayer.model.Track
import java.text.Normalizer
import java.util.Locale
import kotlin.math.abs

/**
 * Which of the companion's song copies the tablet fetches over the internet (docs/plan-songs-over-internet.md): the same
 * choices as `direct` in the companion's `tools/tablet_sync.py`, so the cable and the internet can be mixed. What it can't
 * do is write over or delete a file that came by cable: Android only lets an app change files it made itself.
 *
 * Plain Kotlin, so it can be tested.
 */
object SongDownloadPlan {

    /** One of the companion's copies. [path] is inside `Music/Library`; [updated] is in seconds since 1970, 0 if not known. */
    data class Copy(
        val id: Long,
        val path: String,
        val size: Long,
        val sha256: String,
        val updated: Long,
        /** The ids of files staff added by hand that are this song. */
        val tabletFiles: List<String> = emptyList(),
    )

    /** The copy at [path] gave way to another version of the song, at [by]. */
    data class Replaced(val path: String, val by: String)

    data class Manifest(val files: List<Copy>, val replaced: List<Replaced>)

    /** A file in `Music/Library` now. [mine]: MusicPlayer made it, so it may change or delete it. */
    data class OnTablet(
        val id: Long,
        val path: String,
        val size: Long,
        val modified: Long,
        val mine: Boolean = false,
        val toDelete: Boolean = false,
    )

    /** What became of a copy downloaded before. [REFUSED]: Android wouldn't take it. [REMOVED]: it was removed for good. */
    enum class Outcome { SAVED, REFUSED, REMOVED }

    data class Known(val path: String, val sha256: String, val outcome: Outcome)

    data class Result(
        /** To download, the newest first. */
        val get: List<Copy>,
        /** Copies that changed but kept their name, and came by cable: they wait for the cable. */
        val changed: Int,
        /** Old copy to new copy: the old one goes on the To delete list. */
        val replace: List<Pair<OnTablet, OnTablet>>,
        /** On the To delete list, but wanted again. */
        val restore: List<OnTablet>,
    )

    /**
     * [own]: the ids of the files staff added by hand. [stillRemoved]: whether a copy thrown away before, or one that
     * hasn't been downloaded, is a song that's removed for good.
     */
    fun plan(
        manifest: Manifest,
        tablet: List<OnTablet>,
        known: List<Known>,
        own: Set<String>,
        stillRemoved: (Copy) -> Boolean,
    ): Result {
        val there = tablet.associateBy { key(it.path) }
        val before = known.associateBy { key(it.path) }
        val files = manifest.files.filter { isPlainPath(it.path) }
            .filter { key(it.path) in there || it.tabletFiles.none(own::contains) }
        val listed = files.associateBy { key(it.path) }

        fun isCurrent(copy: Copy, file: OnTablet): Boolean {
            if (file.size != copy.size) return false
            if (copy.updated == 0L || abs(file.modified - copy.updated) <= 2) return true
            // Its own download, if Android wouldn't give it the server's date.
            val saved = before[key(copy.path)]
            return file.mine && saved?.outcome == Outcome.SAVED && saved.sha256 == copy.sha256
        }

        val get = ArrayList<Copy>()
        var changed = 0
        for (copy in listed.values) {
            val file = there[key(copy.path)]
            if (file != null && isCurrent(copy, file)) continue
            if (file != null && !file.mine) {
                changed++
                continue
            }
            val last = before[key(copy.path)]
            if (last?.outcome == Outcome.REFUSED && last.sha256 == copy.sha256) continue
            if (stillRemoved(copy)) continue
            get += copy
        }

        val replace = ArrayList<Pair<OnTablet, OnTablet>>()
        val restore = tablet.filterTo(ArrayList()) { it.toDelete && key(it.path) in listed }
        for (r in manifest.replaced) {
            val old = there[key(r.path)] ?: continue
            if (key(r.path) in listed) continue
            val copy = listed[key(r.by)] ?: continue
            val new = there[key(r.by)]
            when {
                new != null && isCurrent(copy, new) -> if (!old.toDelete) replace += old to new
                // The new copy has gone again: better the old one than none.
                new == null && old.toDelete -> restore += old
            }
        }
        return Result(get.sortedByDescending { it.updated }, changed, replace, restore)
    }

    /** The tablet's folders make no difference between "A-ha" and "A-Ha"; accents can be written in two ways. */
    fun key(path: String): String = Normalizer.normalize(path, Normalizer.Form.NFC).lowercase(Locale.ROOT)

    /** An MP3 inside the folder: nothing that leads out of it. */
    fun isPlainPath(path: String): Boolean =
        path.endsWith(".mp3", ignoreCase = true) && '\\' !in path && path.none { it.isISOControl() } &&
            path.split('/').none { it.isBlank() || it == "." || it == ".." }

    /** Artist and title as far as the path tells: "ABBA/ABBA - Gold/01 - Waterloo.mp3". */
    fun namesFrom(path: String): Pair<String, String> {
        val title = path.substringAfterLast('/').substringBeforeLast('.').replace(TRACK_NUMBER, "")
        return path.substringBefore('/') to title
    }

    /** A song with these details, to ask whether it's removed for good. */
    fun trackOf(artist: String, title: String, listId: String?, idInFile: Boolean): Track =
        Track(id = "", title = title, artist = artist, durationSec = 0, listId = listId, hasIdInFile = idInFile)

    private val TRACK_NUMBER = Regex("""^(\d{1,2}-)?\d{1,3} - """)

    /** How many more songs may come today. The first day only a few, to see that it works. */
    fun allowance(today: Long, firstDay: Long?, countedDay: Long?, count: Int): Int {
        val most = if (firstDay == null || firstDay >= today) FIRST_DAY_SONGS else SONGS_A_DAY
        return (most - if (countedDay == today) count else 0).coerceAtLeast(0)
    }

    const val FIRST_DAY_SONGS = 5
    const val SONGS_A_DAY = 100
}

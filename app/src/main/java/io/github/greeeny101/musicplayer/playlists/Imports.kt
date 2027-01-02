package io.github.greeeny101.musicplayer.playlists

import io.github.greeeny101.musicplayer.data.PlaylistRepository
import io.github.greeeny101.musicplayer.model.Track
import io.github.greeeny101.musicplayer.youtube.SearchAllowance
import io.github.greeeny101.musicplayer.youtube.YouTubeLinks
import io.github.greeeny101.musicplayer.youtube.YouTubePlaylistImport
import io.github.greeeny101.musicplayer.youtube.YouTubeSearch
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Importing a playlist: a playlist file (step 6c), a YouTube playlist link (step 6d) or one of the signed-in Google
 * account's own YouTube playlists (step 6e, tablet only), from the tablet's screens or, since step 6f, from a phone. One set of steps for both, so they ask the same questions and give the same
 * summary: read → which playlist (a file with several) → Replace or Keep both when the name is taken, or Update
 * when the same YouTube playlist was imported before → saved → what it did.
 *
 * One import works at a time (a second waits for the first), so two can't take the same free name.
 */
class Imports(
    private val playlists: PlaylistRepository,
    private val songs: StateFlow<List<Track>?>,
    private val youTube: YouTubePlaylistImport,
    private val search: YouTubeSearch,
) {
    sealed interface Step {
        /** A file with several playlists in it (Tune My Music's CSV): which one? */
        data class Pick(val fileName: String, val playlists: List<PlaylistFiles.Imported>) : Step

        /**
         * The playlist's name is already on the tablet (Replace or Keep both), or [sameList]: this YouTube playlist
         * was imported before, as [name] (Update it).
         */
        data class Clash(val existingId: String, val name: String, val songs: Int, val sameList: Boolean, val fromFile: Boolean) : Step {
            val title: String get() = if (sameList) "This playlist is already on the tablet" else "\"$name\" is already on this tablet"

            val text: String
                get() = when {
                    sameList ->
                        "It was imported before as \"$name\". Update it from YouTube? Songs new on YouTube are added at the end and " +
                            "songs removed there are taken out; the tablet's order and its own changes stay."
                    else ->
                        "Replace its songs with the ${if (fromFile) "file's" else "YouTube playlist's"} ${count(songs)}, or keep both? " +
                            "Replacing keeps its name and its Keep out of Everything setting."
                }
        }

        /** Saved: what the import did. */
        data class Done(val summary: Summary) : Step

        /** The same YouTube playlist imported again, so its tablet copy [name] was updated; [text] says what changed. */
        data class Updated(val playlistId: String, val name: String, val text: String) : Step

        data class Failed(val text: String) : Step

        data object Cancelled : Step
    }

    /** What an import did, as lines: the tablet's dialog and the phone page show the same words. */
    data class Summary(val title: String, val name: String, val playlistId: String, val songs: Int, val replaced: Boolean, val lines: List<Line>)

    /** [Kind.COUNT] the number of songs, [Kind.ITEM] where they play from, [Kind.ITEM_NOTE] a note under an item. */
    data class Line(val text: String, val kind: Kind) {
        enum class Kind { COUNT, ITEM, ITEM_NOTE, TEXT, NOTE }
    }

    private val lock = Mutex()
    private val news = MutableSharedFlow<String>(extraBufferCapacity = 8)

    /** A playlist imported or updated from a phone, said for whoever is at the tablet. */
    val phoneNews: SharedFlow<String> = news.asSharedFlow()

    /** One import, from its file or link to its summary: [step] is the question waiting, or how it ended. */
    inner class Import internal constructor(val fromPhone: Boolean, val fromFile: Boolean) {
        var step: Step = Step.Cancelled
            private set

        /** The playlist chosen from the file, or the YouTube playlist read. */
        private var chosen: PlaylistFiles.Imported? = null
        private var ready: YouTubePlaylistImport.Read.Ready? = null

        /** Waiting for an answer: which playlist, or Replace / Keep both / Update. */
        val waiting: Boolean get() = step is Step.Pick || step is Step.Clash

        /** The answer to [Step.Pick]: the playlist at [index]. */
        suspend fun pick(index: Int): Step = work {
            val pick = step as? Step.Pick ?: return@work step
            chosen = pick.playlists.getOrNull(index) ?: return@work step
            clashOrSave()
        }

        /** The answer to [Step.Clash]: Replace (or Update, for the same YouTube playlist), else Keep both. */
        suspend fun answer(replace: Boolean): Step = work {
            val clash = step as? Step.Clash ?: return@work step
            // The same YouTube playlist is only ever updated: a second copy would be checked twice a day.
            if (clash.sameList && !replace) return@work step
            val existing = playlists.playlists.value.find { it.id == clash.existingId }
            val read = ready
            when {
                clash.sameList && existing != null && read != null ->
                    Step.Updated(existing.id, existing.name, youTube.update(existing.id, read))
                // Deleted meanwhile: saved as a new playlist.
                else -> save(replaceId = existing?.id?.takeIf { replace })
            }
        }

        fun cancel() {
            if (waiting) step = Step.Cancelled
        }

        internal suspend fun readFile(fileName: String, bytes: ByteArray) = work("Couldn't read that playlist file") {
            if (bytes.size > MAX_FILE_BYTES) return@work Step.Failed("\"$fileName\" is too big for a playlist")
            val lists = try {
                withContext(Dispatchers.Default) { PlaylistFiles.read(fileName, bytes.decodeToString()) }
            } catch (e: PlaylistFiles.NotAPlaylist) {
                return@work Step.Failed(e.message ?: "\"$fileName\" isn't a playlist file")
            }
            when {
                lists.isEmpty() -> Step.Failed("No songs found in \"$fileName\"")
                lists.size == 1 -> {
                    chosen = lists.single()
                    clashOrSave()
                }
                else -> Step.Pick(fileName, lists)
            }
        }

        internal suspend fun readLink(link: String) = work("Couldn't import that playlist") {
            val listId = YouTubeLinks.playlistId(link) ?: return@work Step.Failed("That isn't a YouTube playlist link")
            readList(listId, own = false)
        }

        internal suspend fun readOwn(listId: String) = work("Couldn't import that playlist") { readList(listId, own = true) }

        private suspend fun readList(listId: String, own: Boolean): Step = when (val read = youTube.read(listId, own)) {
            is YouTubePlaylistImport.Read.Failed -> Step.Failed(read.message)
            is YouTubePlaylistImport.Read.Ready -> {
                ready = read
                val same = playlists.youTubeCopy(listId)
                if (same != null) {
                    Step.Clash(same.id, same.name, read.converted.entries.size, sameList = true, fromFile = false)
                } else {
                    clashOrSave()
                }
            }
        }

        /** Asks about a name already taken by a playlist that can be replaced, else saves. */
        private suspend fun clashOrSave(): Step {
            val name = (chosen?.name ?: ready?.title).orEmpty().trim()
            val count = chosen?.songs?.size ?: ready?.converted?.entries?.size ?: 0
            val clash = playlists.playlists.value.find { it.takesSongs && it.name.equals(name, ignoreCase = true) }
            return if (clash != null) Step.Clash(clash.id, clash.name, count, sameList = false, fromFile = fromFile) else save(replaceId = null)
        }

        private suspend fun save(replaceId: String?): Step {
            val replacing = replaceId?.let { id -> playlists.playlists.value.find { it.id == id } }
            val library = songs.value.orEmpty()
            chosen?.let { list ->
                val result = withContext(Dispatchers.Default) { playlists.importMatcher(library).match(list.songs) }
                val name = replacing?.name ?: playlists.freeName(list.name.trim().ifEmpty { "Imported playlist" })
                val (id, stillToFind) = playlists.import(name, result.entries, replacing?.id)
                // More searches a day for a few days, to find its songs (decided 2026-12-21; from phones too, 2026-12-23).
                // Songs looked for before (Replace keeps what was found) don't count.
                if (stillToFind > 0) search.startImportBoost()
                return Step.Done(fileSummary(name, id, result, replaced = replacing != null, lookedForBefore = result.toFind - stillToFind))
            }
            val read = ready ?: return Step.Failed("Nothing to import")
            val name = replacing?.name ?: playlists.freeName(read.title.trim().ifEmpty { "YouTube playlist" })
            val id = youTube.save(read, name, replacing?.id)
            val entries = read.converted.entries
            val songList = playlists.songListIndex()
            val onTablet = withContext(Dispatchers.Default) {
                val r = PlaylistEntries.resolve(entries, library.associateBy { it.id }, PlaylistEntries.tabletIndex(library), songList)
                r.trackIds.size - r.videos.size
            }
            return Step.Done(youTubeSummary(name, id, read.converted, onTablet, replaced = replacing != null))
        }

        private suspend fun work(failure: String = "Couldn't save that playlist", block: suspend () -> Step): Step {
            val next = lock.withLock {
                try {
                    block()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Step.Failed("$failure (${e.message ?: "unknown problem"})")
                }
            }
            if (fromPhone && next != step) tell(next)
            step = next
            return next
        }
    }

    /** Reads a playlist file ([bytes], named [fileName]) and saves it, unless there's a question first. */
    suspend fun file(fileName: String, bytes: ByteArray, fromPhone: Boolean): Import =
        Import(fromPhone, fromFile = true).also { it.readFile(fileName, bytes) }

    /** Reads the YouTube playlist in [link] and saves it, unless there's a question first. */
    suspend fun link(link: String, fromPhone: Boolean): Import =
        Import(fromPhone, fromFile = false).also { it.readLink(link) }

    /** The same for [listId], one of the signed-in Google account's own YouTube playlists, picked on the tablet. */
    suspend fun own(listId: String): Import = Import(fromPhone = false, fromFile = false).also { it.readOwn(listId) }

    private fun tell(step: Step) {
        val text = when (step) {
            is Step.Done -> with(step.summary) {
                if (replaced) "A phone replaced the songs of \"$name\" (${count(songs)} now)" else "A phone imported \"$name\" (${count(songs)}). It's in Playlists"
            }
            is Step.Updated -> "A phone updated \"${step.name}\" from YouTube"
            else -> return
        }
        news.tryEmit(text)
    }

    companion object {
        /** Bigger than any playlist file; Tune My Music's CSV of a whole library is a few MB. */
        const val MAX_FILE_BYTES = 20 * 1024 * 1024

        fun count(n: Int) = if (n == 1) "1 song" else "%,d songs".format(n)

        /** [lookedForBefore]: songs to find that already have a video, or are Not on YouTube, from before a Replace. */
        fun fileSummary(name: String, id: String, result: PlaylistMatcher.Result, replaced: Boolean, lookedForBefore: Int): Summary {
            val toFind = result.toFind - lookedForBefore
            val lines = buildList {
                add(Line(count(result.entries.size), Line.Kind.COUNT))
                add(Line("${count(result.onTablet)} on this tablet", Line.Kind.ITEM))
                if (result.fromFile > 0) add(Line("${count(result.fromFile)} from YouTube links in the file", Line.Kind.ITEM))
                if (result.fromSongList > 0) add(Line("${count(result.fromSongList)} from your song list's YouTube videos", Line.Kind.ITEM))
                if (lookedForBefore > 0) add(Line("${count(lookedForBefore)} already looked for on YouTube, kept as before", Line.Kind.ITEM))
                if (toFind > 0) {
                    add(Line("${count(toFind)} to find on YouTube when ${if (toFind == 1) "it comes" else "they come"} up", Line.Kind.ITEM))
                    add(
                        Line(
                            "Each is searched for once, using up to ${SearchAllowance.FINDS_AFTER_IMPORT} of the day's searches for the next " +
                                "${SearchAllowance.IMPORT_DAYS} days, then ${SearchAllowance.FINDS_A_DAY} a day, so staff always have some left. " +
                                "A song YouTube doesn't have is marked Not on YouTube; on the tablet, ⋮ › Choose video… picks one by hand.",
                            Line.Kind.ITEM_NOTE,
                        ),
                    )
                }
                if (result.repeats > 0) {
                    add(
                        Line(
                            if (result.repeats == 1) {
                                "1 song was already in it (the same song twice, or another version of it), so it's in it once."
                            } else {
                                "${count(result.repeats)} were already in it (the same song twice, or another version of it), so each is in it once."
                            },
                            Line.Kind.NOTE,
                        ),
                    )
                }
            }
            val title = if (replaced) "Updated \"$name\"" else "Imported \"$name\""
            return Summary(title, name, id, result.entries.size, replaced, lines)
        }

        fun youTubeSummary(name: String, id: String, converted: YouTubePlaylists.Converted, onTablet: Int, replaced: Boolean): Summary {
            val songs = converted.entries.size
            val lines = buildList {
                add(Line(count(songs), Line.Kind.COUNT))
                if (onTablet > 0) add(Line("$onTablet on this tablet", Line.Kind.ITEM))
                add(Line("${songs - onTablet} from YouTube", Line.Kind.ITEM))
                val long = converted.longVideos
                if (long > 0) {
                    add(
                        Line(
                            if (long == 1) "1 long video (over 15 minutes): it only plays when chosen" else "$long long videos (over 15 minutes): they only play when chosen",
                            Line.Kind.ITEM,
                        ),
                    )
                }
                val left = listOfNotNull(
                    converted.leftOut[YouTubePlaylists.Status.PRIVATE_OR_DELETED]?.let { "$it private or deleted" },
                    converted.leftOut[YouTubePlaylists.Status.NOT_EMBEDDABLE]?.let { "$it that can't play in other apps" },
                    converted.leftOut[YouTubePlaylists.Status.BLOCKED_HERE]?.let { "$it blocked in this country" },
                )
                if (left.isNotEmpty()) add(Line("Left out: " + left.joinToString(", "), Line.Kind.TEXT))
                if (converted.repeats > 0) {
                    add(
                        Line(
                            if (converted.repeats == 1) "1 video was in it twice, so it's in it once." else "${converted.repeats} videos were in it twice, so each is in it once.",
                            Line.Kind.NOTE,
                        ),
                    )
                }
                add(Line("The tablet checks this playlist on YouTube once a day, and shows an Update button when it has changed.", Line.Kind.NOTE))
            }
            val title = if (replaced) "Replaced \"$name\"" else "Imported \"$name\""
            return Summary(title, name, id, songs, replaced, lines)
        }
    }
}

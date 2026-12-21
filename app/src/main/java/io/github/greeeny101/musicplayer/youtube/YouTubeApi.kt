package io.github.greeeny101.musicplayer.youtube

import io.github.greeeny101.musicplayer.data.Http
import io.github.greeeny101.musicplayer.model.Track
import io.github.greeeny101.musicplayer.model.YouTubeVideo
import io.github.greeeny101.musicplayer.model.youTubeTrack
import io.github.greeeny101.musicplayer.playlists.YouTubePlaylists
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder

/**
 * YouTube over the internet.
 * - Checking a pasted link uses YouTube's oEmbed address, which needs no key and uses none of the daily
 *   allowance: it gives the title and channel, and refuses videos that can't play in other apps.
 * - Search uses the YouTube Data API with the owner's key: search.list (one of the day's 100 searches) for
 *   videos that allow other apps, then videos.list (1 of a separate 10,000 units) for their lengths. The
 *   key is only ever put in the address of these requests: never logged or shown.
 */
class YouTubeApi(private val http: Http) {

    sealed interface LinkCheck {
        val video: YouTubeVideo

        /** Fine to play. */
        data class Playable(val track: Track) : LinkCheck {
            override val video get() = track.video!!
        }

        /** The video's owner doesn't allow it in other apps: only "Open in YouTube". */
        data class NotEmbeddable(override val video: YouTubeVideo) : LinkCheck

        /** Removed, private, or a mistyped link. */
        data class NotFound(override val video: YouTubeVideo) : LinkCheck

        /** Couldn't ask (no internet): it can still be queued, and is checked again when it plays. */
        data class Unchecked(val track: Track) : LinkCheck {
            override val video get() = track.video!!
        }
    }

    sealed interface SearchResult {
        data class Found(val tracks: List<Track>) : SearchResult
        data class Refused(val problem: YouTubeText.KeyProblem) : SearchResult
        data object Offline : SearchResult
    }

    /** Up to [max] videos that can play here, with their lengths. Live streams are left out. */
    suspend fun search(query: String, key: String, max: Int = 10): SearchResult = withContext(Dispatchers.IO) {
        try {
            val search = JSONObject(
                http.getText(
                    "$API/search?part=snippet&type=video&videoEmbeddable=true&maxResults=$max" +
                        "&q=${enc(query)}&key=${enc(key)}",
                ),
            )
            val items = search.optJSONArray("items")
            val found = buildList {
                for (i in 0 until (items?.length() ?: 0)) {
                    val item = items!!.getJSONObject(i)
                    val id = item.optJSONObject("id")?.optString("videoId").orEmpty()
                    val snippet = item.optJSONObject("snippet") ?: continue
                    if (id.length != 11 || snippet.optString("liveBroadcastContent", "none") != "none") continue
                    add(Triple(id, YouTubeText.unescape(snippet.optString("title")), YouTubeText.unescape(snippet.optString("channelTitle"))))
                }
            }
            if (found.isEmpty()) return@withContext SearchResult.Found(emptyList())
            // Lengths (and a second check that each video still allows other apps).
            val details = JSONObject(
                http.getText("$API/videos?part=contentDetails,status&id=${found.joinToString(",") { it.first }}&key=${enc(key)}"),
            ).optJSONArray("items")
            val info = HashMap<String, Pair<Int, Boolean>>()
            for (i in 0 until (details?.length() ?: 0)) {
                val item = details!!.getJSONObject(i)
                val seconds = YouTubeText.isoSeconds(item.optJSONObject("contentDetails")?.optString("duration")) ?: 0
                val embeddable = item.optJSONObject("status")?.optBoolean("embeddable", true) ?: true
                info[item.optString("id")] = seconds to embeddable
            }
            SearchResult.Found(
                found.mapNotNull { (id, title, channel) ->
                    val (seconds, embeddable) = info[id] ?: (0 to true)
                    if (!embeddable) null else youTubeTrack(YouTubeVideo(id), title, channel, seconds)
                },
            )
        } catch (e: Http.HttpError) {
            SearchResult.Refused(YouTubeText.keyProblem(e.code, e.body))
        } catch (_: IOException) {
            SearchResult.Offline
        } catch (_: org.json.JSONException) {
            SearchResult.Refused(YouTubeText.KeyProblem.OTHER)
        }
    }

    sealed interface PlaylistRead {
        /** [title] is empty when only the videos were asked for. [items] includes videos that can't play here. */
        data class Found(val title: String, val items: List<YouTubePlaylists.Item>) : PlaylistRead

        /** Deleted, Private, or a mistyped link. */
        data object NotFound : PlaylistRead
        data class Refused(val problem: YouTubeText.KeyProblem) : PlaylistRead
        data object Offline : PlaylistRead
    }

    /**
     * Every video of YouTube playlist [listId] (step 6d), from the key's 10,000 units a day, not the 100 searches:
     * 1 unit per 50 videos. With [details] (importing, updating) also its title (1 unit), and each video's length
     * and whether it can play here (1 unit per 50): not in another app, or blocked in [country], it's left out.
     */
    suspend fun playlist(listId: String, key: String, details: Boolean, country: String?): PlaylistRead = withContext(Dispatchers.IO) {
        try {
            var title = ""
            if (details) {
                val info = JSONObject(http.getText("$API/playlists?part=snippet&id=${enc(listId)}&key=${enc(key)}"))
                val first = info.optJSONArray("items")?.optJSONObject(0) ?: return@withContext PlaylistRead.NotFound
                title = YouTubeText.unescape(first.optJSONObject("snippet")?.optString("title").orEmpty())
            }
            val items = mutableListOf<YouTubePlaylists.Item>()
            var page: String? = null
            var pages = 0
            do {
                val json = JSONObject(
                    http.getText(
                        "$API/playlistItems?part=${if (details) "snippet,contentDetails" else "contentDetails"}&maxResults=50" +
                            "&playlistId=${enc(listId)}&key=${enc(key)}" + (page?.let { "&pageToken=${enc(it)}" } ?: ""),
                    ),
                )
                val list = json.optJSONArray("items")
                for (i in 0 until (list?.length() ?: 0)) {
                    val item = list!!.getJSONObject(i)
                    val id = item.optJSONObject("contentDetails")?.optString("videoId").orEmpty()
                    if (id.length != 11) continue
                    val snippet = item.optJSONObject("snippet")
                    items += YouTubePlaylists.Item(
                        videoId = id,
                        title = YouTubeText.unescape(snippet?.optString("title").orEmpty()),
                        channel = YouTubeText.unescape(snippet?.optString("videoOwnerChannelTitle").orEmpty()),
                    )
                }
                page = json.optString("nextPageToken").ifEmpty { null }
                pages++
            } while (page != null && pages < MAX_PLAYLIST_PAGES)
            if (!details) return@withContext PlaylistRead.Found("", items)
            // Lengths, and whether each video can still play here (deleted and private videos aren't returned).
            val info = HashMap<String, YouTubePlaylists.Item>()
            for (batch in items.map { it.videoId }.distinct().chunked(50)) {
                val json = JSONObject(http.getText("$API/videos?part=contentDetails,status&id=${batch.joinToString(",")}&key=${enc(key)}"))
                val list = json.optJSONArray("items")
                for (i in 0 until (list?.length() ?: 0)) {
                    val v = list!!.getJSONObject(i)
                    val content = v.optJSONObject("contentDetails")
                    val status = v.optJSONObject("status")
                    val region = content?.optJSONObject("regionRestriction")
                    val blocked = country != null && region != null && (
                        region.optJSONArray("blocked")?.let { a -> (0 until a.length()).any { a.optString(it).equals(country, true) } } == true ||
                            region.optJSONArray("allowed")?.let { a -> (0 until a.length()).none { a.optString(it).equals(country, true) } } == true
                        )
                    val state = when {
                        status?.optString("privacyStatus") == "private" -> YouTubePlaylists.Status.PRIVATE_OR_DELETED
                        status?.optBoolean("embeddable", true) == false -> YouTubePlaylists.Status.NOT_EMBEDDABLE
                        blocked -> YouTubePlaylists.Status.BLOCKED_HERE
                        else -> YouTubePlaylists.Status.OK
                    }
                    val id = v.optString("id")
                    info[id] = YouTubePlaylists.Item(id, "", "", YouTubeText.isoSeconds(content?.optString("duration")), state)
                }
            }
            PlaylistRead.Found(
                title,
                items.map { item ->
                    val more = info[item.videoId]
                    if (more == null) item.copy(status = YouTubePlaylists.Status.PRIVATE_OR_DELETED) else item.copy(seconds = more.seconds, status = more.status)
                },
            )
        } catch (e: Http.HttpError) {
            val body = e.body.lowercase()
            when {
                e.code == 404 -> PlaylistRead.NotFound
                // A Private playlist read with a key.
                e.code == 403 && ("playlistitemsnotaccessible" in body || "\"forbidden\"" in body) -> PlaylistRead.NotFound
                else -> PlaylistRead.Refused(YouTubeText.keyProblem(e.code, e.body))
            }
        } catch (_: IOException) {
            PlaylistRead.Offline
        } catch (_: org.json.JSONException) {
            PlaylistRead.Refused(YouTubeText.KeyProblem.OTHER)
        }
    }

    /** Tries [key] with the cheapest request there is (1 unit). Null means it works. */
    suspend fun testKey(key: String): String? = withContext(Dispatchers.IO) {
        try {
            http.getText("$API/videos?part=id&id=dQw4w9WgXcQ&key=${enc(key)}")
            null
        } catch (e: Http.HttpError) {
            YouTubeText.keyProblem(e.code, e.body).text
        } catch (_: IOException) {
            "No internet, so the key couldn't be tried"
        }
    }

    private fun enc(text: String): String = URLEncoder.encode(text, "UTF-8")

    suspend fun check(video: YouTubeVideo): LinkCheck = withContext(Dispatchers.IO) {
        val watch = URLEncoder.encode("https://www.youtube.com/watch?v=${video.id}", "UTF-8")
        try {
            val json = JSONObject(http.getText("https://www.youtube.com/oembed?format=json&url=$watch"))
            LinkCheck.Playable(
                youTubeTrack(
                    video,
                    title = json.optString("title").ifBlank { "YouTube video" },
                    channel = json.optString("author_name").ifBlank { "YouTube" },
                ),
            )
        } catch (e: Http.HttpError) {
            when (e.code) {
                401, 403 -> LinkCheck.NotEmbeddable(video)
                400, 404 -> LinkCheck.NotFound(video)
                else -> LinkCheck.Unchecked(youTubeTrack(video, "YouTube video", "Pasted link"))
            }
        } catch (_: IOException) {
            LinkCheck.Unchecked(youTubeTrack(video, "YouTube video", "Pasted link"))
        } catch (_: org.json.JSONException) {
            LinkCheck.Unchecked(youTubeTrack(video, "YouTube video", "Pasted link"))
        }
    }

    private companion object {
        const val API = "https://www.googleapis.com/youtube/v3"

        /** YouTube playlists hold at most 5,000 videos. */
        const val MAX_PLAYLIST_PAGES = 100
    }
}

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
 * - Playlists are read with the key, or with the signed-in Google account, which can read its own Private ones too.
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

    /**
     * Who asks for a playlist: the owner's key (in the address) or the signed-in Google account (step 6e, in a header).
     * Never both, because Google refuses a key and an account from different projects. Not data classes, so printing one
     * can't show what's in it.
     */
    sealed interface Access {
        class Key(internal val key: String) : Access
        class Account(internal val token: String) : Access
    }

    /** What YouTube answered about playlists. */
    sealed interface Reply<out T> {
        data class Ok<T>(val value: T) : Reply<T>

        /** Deleted, a mistyped link, or Private and not the one asking's. */
        data object NotFound : Reply<Nothing>

        /** Google doesn't take the account's token: a new one is needed, or the owner has to sign in again. */
        data object SignIn : Reply<Nothing>

        /** [account]: refused the signed-in account, not the key. */
        data class Refused(val problem: YouTubeText.KeyProblem, val account: Boolean = false) : Reply<Nothing>
        data object Offline : Reply<Nothing>
    }

    /** [title] is empty when only the videos were asked for. [items] includes videos that can't play here. */
    data class Playlist(val title: String, val items: List<YouTubePlaylists.Item>, val isPrivate: Boolean = false)

    /** The signed-in account on YouTube. */
    data class Channel(val id: String, val name: String)

    /** One of the signed-in account's own playlists. [videos] is null when YouTube didn't say. */
    data class OwnPlaylist(val listId: String, val title: String, val videos: Int?, val kind: Kind) {
        enum class Kind { PRIVATE, SHARED, LIKED }
    }

    /**
     * Every video of YouTube playlist [listId] (step 6d), from the 10,000 units a day, not the 100 searches: 1 unit per
     * 50 videos. With [details] (importing, updating) also its title (1 unit), and each video's length and whether it
     * can play here (1 unit per 50): not in another app, or blocked in [country], it's left out.
     */
    suspend fun playlist(listId: String, access: Access, details: Boolean, country: String?): Reply<Playlist> = ask(access) {
        var title = ""
        var private = false
        if (details) {
            val first = get("playlists?part=snippet,status&id=${enc(listId)}", access).optJSONArray("items")?.optJSONObject(0)
            // YouTube doesn't always describe Liked videos, but lists them all the same.
            if (first == null && listId !in YouTubeLinks.LIKED) return@ask Reply.NotFound
            title = YouTubeText.unescape(first?.optJSONObject("snippet")?.optString("title").orEmpty())
            private = listId in YouTubeLinks.LIKED || first?.optJSONObject("status")?.optString("privacyStatus") == "private"
            if (listId in YouTubeLinks.LIKED) title = LIKED_VIDEOS
        }
        val items = mutableListOf<YouTubePlaylists.Item>()
        pages("playlistItems?part=${if (details) "snippet,contentDetails" else "contentDetails"}&playlistId=${enc(listId)}", access) { item ->
            val id = item.optJSONObject("contentDetails")?.optString("videoId").orEmpty()
            if (id.length != 11) return@pages
            val snippet = item.optJSONObject("snippet")
            items += YouTubePlaylists.Item(
                videoId = id,
                title = YouTubeText.unescape(snippet?.optString("title").orEmpty()),
                channel = YouTubeText.unescape(snippet?.optString("videoOwnerChannelTitle").orEmpty()),
            )
        }
        if (!details) return@ask Reply.Ok(Playlist("", items))
        // Lengths, and whether each video can still play here (deleted and private videos aren't returned).
        val info = HashMap<String, YouTubePlaylists.Item>()
        for (batch in items.map { it.videoId }.distinct().chunked(50)) {
            val list = get("videos?part=contentDetails,status&id=${batch.joinToString(",")}", access).optJSONArray("items")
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
        val checked = items.map { item ->
            val more = info[item.videoId]
            if (more == null) item.copy(status = YouTubePlaylists.Status.PRIVATE_OR_DELETED) else item.copy(seconds = more.seconds, status = more.status)
        }
        Reply.Ok(Playlist(title, checked, private))
    }

    /** Who signed in, on YouTube (1 unit); [Reply.NotFound] for a Google account that has never used it. */
    suspend fun channel(access: Access): Reply<Channel> = ask(access) {
        val first = get("channels?part=snippet&mine=true", access).optJSONArray("items")?.optJSONObject(0) ?: return@ask Reply.NotFound
        val name = YouTubeText.unescape(first.optJSONObject("snippet")?.optString("title").orEmpty())
        Reply.Ok(Channel(first.getString("id"), name.ifBlank { "YouTube user" }))
    }

    /** The signed-in account's own playlists, in YouTube's order, then its Liked videos (1 unit per 50, and 1). */
    suspend fun ownPlaylists(access: Access): Reply<List<OwnPlaylist>> = ask(access) {
        val lists = mutableListOf<OwnPlaylist>()
        pages("playlists?part=snippet,contentDetails,status&mine=true", access) { item ->
            lists += OwnPlaylist(
                listId = item.getString("id"),
                title = YouTubeText.unescape(item.optJSONObject("snippet")?.optString("title").orEmpty()).ifBlank { "Playlist with no name" },
                videos = item.optJSONObject("contentDetails")?.optInt("itemCount", -1)?.takeIf { it >= 0 },
                kind = if (item.optJSONObject("status")?.optString("privacyStatus") == "private") OwnPlaylist.Kind.PRIVATE else OwnPlaylist.Kind.SHARED,
            )
        }
        val liked = try {
            get("playlistItems?part=id&playlistId=LL&maxResults=1", access).optJSONObject("pageInfo")?.optInt("totalResults") ?: 0
        } catch (_: Http.HttpError) {
            0
        }
        if (liked > 0) lists += OwnPlaylist("LL", LIKED_VIDEOS, liked, OwnPlaylist.Kind.LIKED)
        Reply.Ok(lists)
    }

    /** Runs [work] and turns Google's refusals into a [Reply]. */
    private suspend fun <T> ask(access: Access, work: () -> Reply<T>): Reply<T> = withContext(Dispatchers.IO) {
        try {
            work()
        } catch (e: Http.HttpError) {
            YouTubeText.refusal(e.code, e.body, account = access is Access.Account)
        } catch (_: IOException) {
            Reply.Offline
        } catch (_: org.json.JSONException) {
            Reply.Refused(YouTubeText.KeyProblem.OTHER, account = access is Access.Account)
        }
    }

    private fun get(request: String, access: Access): JSONObject = JSONObject(
        when (access) {
            is Access.Key -> http.getText("$API/$request&key=${enc(access.key)}")
            is Access.Account -> http.getText("$API/$request", headers = mapOf("Authorization" to "Bearer ${access.token}"))
        },
    )

    /** Every item of a list, 50 at a time. */
    private fun pages(request: String, access: Access, each: (JSONObject) -> Unit) {
        var page: String? = null
        var pages = 0
        do {
            val json = get("$request&maxResults=50" + (page?.let { "&pageToken=${enc(it)}" } ?: ""), access)
            val list = json.optJSONArray("items")
            for (i in 0 until (list?.length() ?: 0)) each(list!!.getJSONObject(i))
            page = json.optString("nextPageToken").ifEmpty { null }
            pages++
        } while (page != null && pages < MAX_PLAYLIST_PAGES)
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
        const val LIKED_VIDEOS = "Liked videos"
    }
}

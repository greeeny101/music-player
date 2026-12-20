package io.github.greeeny101.musicplayer.youtube

import io.github.greeeny101.musicplayer.data.Http
import io.github.greeeny101.musicplayer.model.Track
import io.github.greeeny101.musicplayer.model.YouTubeVideo
import io.github.greeeny101.musicplayer.model.youTubeTrack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder

/**
 * YouTube over the internet. Checking a pasted link uses YouTube's oEmbed address, which needs no key and
 * uses none of the daily search allowance: it gives the title and channel, and refuses videos that can't
 * play in other apps. (Search comes in step 5b.)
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
}

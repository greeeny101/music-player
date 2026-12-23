package io.github.greeeny101.musicplayer.playlists

import android.util.Log
import io.github.greeeny101.musicplayer.data.PlaylistRepository
import io.github.greeeny101.musicplayer.library.SongMatch
import io.github.greeeny101.musicplayer.model.Track
import io.github.greeeny101.musicplayer.youtube.TabletMatch
import io.github.greeeny101.musicplayer.youtube.YouTubeApi
import io.github.greeeny101.musicplayer.youtube.YouTubeSearch

/**
 * Finds a playlist song on YouTube at its turn (step 6c, decided 2026-12-21): one search, and the first of its
 * 10 results whose artist and title match is saved to the song in every playlist, so each song is searched once.
 * With no match the song is "Not on YouTube" and never searched again.
 *
 * Songs the mix picks use the day's finds (20, or 60 for 3 days after an import); songs staff ask for use the
 * staff's searches, like any other search.
 */
class SongFinder(
    private val search: YouTubeSearch,
    private val playlists: PlaylistRepository,
    private val key: () -> String?,
) {
    sealed interface Outcome {
        /** The song's video, to play instead. */
        data class Found(val track: Track) : Outcome

        /** Searched, and none of the results is the song. */
        data object NotOnYouTube : Outcome

        /** Can't search now (none left today, no key, no internet…): try another time. [why] is for staff. */
        data class NotNow(val why: String, val offline: Boolean = false) : Outcome
    }

    /** Whether the mix may pick songs still to find: there's a key, and finds left today. */
    fun canFind(): Boolean = !key().isNullOrBlank() && search.findsLeft() > 0

    suspend fun find(track: Track, staffAsked: Boolean): Outcome {
        val k = key()
        if (k.isNullOrBlank()) return Outcome.NotNow("searching YouTube needs a key")
        val query = listOfNotNull(track.artist.takeIf { it.isNotBlank() }, SongMatch.baseTitle(track.title)).joinToString(" ")
        val result = if (staffAsked) {
            search.refresh()
            if (search.left.value <= 0) return Outcome.NotNow("today's YouTube searches are used up")
            search.search(query, k)
        } else {
            search.findSearch(query, k) ?: return Outcome.NotNow("today's searches for finding songs are used up")
        }
        return when (result) {
            is YouTubeApi.SearchResult.Found -> {
                val video = TabletMatch.firstMatching(result.tracks, track.artist.takeIf { it.isNotBlank() }, track.title)
                if (video == null) {
                    Log.i(TAG, "Not on YouTube: ${track.artist} - ${track.title}")
                    playlists.markNotOnYouTube(track.id)
                    Outcome.NotOnYouTube
                } else {
                    Log.i(TAG, "Found ${track.artist} - ${track.title}: ${video.video?.id}")
                    playlists.saveFoundVideo(track.id, video.video!!.id)
                    // The playlist's own artist, title and year; the video's length.
                    Outcome.Found(
                        video.copy(title = track.title, artist = track.artist, year = track.year),
                    )
                }
            }
            is YouTubeApi.SearchResult.Refused -> Outcome.NotNow(result.problem.text.replaceFirstChar { it.lowercase() })
            YouTubeApi.SearchResult.Offline -> Outcome.NotNow("no internet", offline = true)
        }
    }

    /** A video of an imported YouTube playlist is gone: its songs are looked for again (step 6d). */
    suspend fun videoGone(videoId: String) {
        val changed = playlists.videoGone(videoId)
        if (changed > 0) Log.i(TAG, "Video $videoId gone: $changed playlist songs to find again")
    }

    private companion object {
        const val TAG = "SongFinder"
    }
}

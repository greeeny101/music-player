package io.github.greeeny101.musicplayer.mix

import io.github.greeeny101.musicplayer.model.Playlist
import io.github.greeeny101.musicplayer.model.Track
import io.github.greeeny101.musicplayer.playlists.PlaylistRules
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import java.time.LocalDate

/**
 * The tablet songs that are kept out of Everything today, by id, by Everything's own rule ([Everything.keepsOut]). The
 * Library leaves them out until staff search, and searches mark them ⊘ KEPT OUT (decided 2026-12-28). Worked out in the
 * background when the library, a playlist or the day changes (a playlist's dates may begin at midnight).
 */
class KeptOutToday(library: Flow<List<Track>?>, playlists: Flow<List<Playlist>>, scope: CoroutineScope) {

    private val today = flow {
        while (true) {
            emit(PlaylistRules.dayOf(LocalDate.now()))
            delay(CHECK_DAY_MS)
        }
    }.distinctUntilChanged()

    val songs: StateFlow<Set<String>> = combine(library, playlists, today) { songs, lists, day -> ids(songs.orEmpty(), lists, day) }
        .flowOn(Dispatchers.Default)
        .stateIn(scope, SharingStarted.Eagerly, emptySet())

    companion object {
        private const val CHECK_DAY_MS = 60_000L

        fun ids(library: List<Track>, playlists: List<Playlist>, today: Int): Set<String> {
            val keepsOut = Everything.keepsOut(library, playlists, today) ?: return emptySet()
            return library.filter(keepsOut).mapTo(HashSet()) { it.id }
        }
    }
}

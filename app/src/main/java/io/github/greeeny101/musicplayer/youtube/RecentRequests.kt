package io.github.greeeny101.musicplayer.youtube

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import io.github.greeeny101.musicplayer.mix.MixCodec
import io.github.greeeny101.musicplayer.model.Track
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** YouTube's own saved things (recent requests, searches used today); one per app, shared. */
internal val Context.youTubeDataStore by preferencesDataStore(name = "youtube")

/**
 * The last [SIZE] YouTube songs played, newest first, so a song asked for again can be queued without
 * searching (decided 2026-12-20). A song played again moves back to the top.
 */
class RecentRequests(private val context: Context, private val scope: CoroutineScope) {

    private val key = stringPreferencesKey("recent")
    private val _recent = MutableStateFlow<List<Track>>(emptyList())
    val recent: StateFlow<List<Track>> = _recent.asStateFlow()

    init {
        scope.launch {
            val text = context.youTubeDataStore.data.first()[key]
            _recent.value = text.orEmpty().split('\n').mapNotNull(MixCodec::videoFromText)
        }
    }

    fun add(track: Track) {
        if (!track.isYouTube) return
        val list = (listOf(track) + _recent.value.filterNot { it.id == track.id }).take(SIZE)
        _recent.value = list
        scope.launch {
            context.youTubeDataStore.edit { it[key] = list.joinToString("\n", transform = MixCodec::videoToText) }
        }
    }

    /** A song's length, once the player knows it (pasted links don't say). */
    fun updateLength(id: String, seconds: Int) {
        val list = _recent.value
        val i = list.indexOfFirst { it.id == id }
        if (i < 0 || seconds <= 0 || list[i].durationSec == seconds) return
        add(list[i].copy(durationSec = seconds))
    }

    companion object {
        const val SIZE = 30
    }
}

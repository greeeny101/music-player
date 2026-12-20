package io.github.greeeny101.musicplayer.youtube

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import io.github.greeeny101.musicplayer.youtube.SearchAllowance.Used
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * YouTube search with the day's allowance counted (see [SearchAllowance]): what's been used is saved, so
 * the count carries on when the app reopens, and starts again when Google's day does.
 */
class YouTubeSearch(private val context: Context, private val api: YouTubeApi, scope: CoroutineScope) {

    private val dayKey = stringPreferencesKey("searches_day")
    private val searchesKey = intPreferencesKey("searches_used")
    @Volatile private var used: Used? = null
    private val _left = MutableStateFlow(SearchAllowance.searchesLeft(null, now()))

    /** About how many searches are left today. */
    val left: StateFlow<Int> = _left.asStateFlow()

    init {
        scope.launch {
            val prefs = context.youTubeDataStore.data.first()
            val day = prefs[dayKey]
            used = if (day != null) Used(day, prefs[searchesKey] ?: 0) else null
            refresh()
        }
    }

    /** When searches are back, in milliseconds (midnight Pacific time). */
    fun nextReset(): Long = SearchAllowance.nextReset(now())

    /** Updates the count if Google's day has changed since it was last looked at. */
    fun refresh() {
        _left.value = SearchAllowance.searchesLeft(used, now())
    }

    suspend fun search(query: String, key: String): YouTubeApi.SearchResult {
        val result = api.search(query, key)
        when {
            result is YouTubeApi.SearchResult.Found -> save { SearchAllowance.searched(it, now()) }
            result is YouTubeApi.SearchResult.Refused && result.problem == YouTubeText.KeyProblem.USED_UP -> save { SearchAllowance.usedUp(now()) }
        }
        return result
    }

    /** Testing the key doesn't use a search (see [SearchAllowance]). */
    suspend fun testKey(key: String): String? = api.testKey(key)

    /** The tablet and phones search on different threads, so the count is changed one at a time. */
    private suspend fun save(change: (Used?) -> Used) {
        val u = synchronized(this) { change(used).also { used = it } }
        refresh()
        context.youTubeDataStore.edit {
            it[dayKey] = u.day
            it[searchesKey] = u.searches
        }
    }

    private fun now() = System.currentTimeMillis()
}

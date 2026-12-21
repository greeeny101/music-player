package io.github.greeeny101.musicplayer.youtube

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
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
    private val findsDayKey = stringPreferencesKey("finds_day")
    private val findsKey = intPreferencesKey("finds_used")
    private val boostKey = longPreferencesKey("finds_boost_until")
    @Volatile private var used: Used? = null
    @Volatile private var finds: Used? = null
    @Volatile private var boostUntil = 0L
    private val _left = MutableStateFlow(SearchAllowance.searchesLeft(null, now()))

    /** About how many searches are left today. */
    val left: StateFlow<Int> = _left.asStateFlow()

    init {
        scope.launch {
            val prefs = context.youTubeDataStore.data.first()
            val day = prefs[dayKey]
            used = if (day != null) Used(day, prefs[searchesKey] ?: 0) else null
            finds = prefs[findsDayKey]?.let { Used(it, prefs[findsKey] ?: 0) }
            boostUntil = prefs[boostKey] ?: 0L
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

    /** Searches left today for finding playlist songs (step 6c; see [SearchAllowance.findsLeft]). */
    fun findsLeft(): Int = SearchAllowance.findsLeft(finds, used, boostUntil, now())

    /**
     * A search to find a playlist song, counted against the finds cap as well as the day's searches;
     * null if none are left for finding today.
     */
    suspend fun findSearch(query: String, key: String): YouTubeApi.SearchResult? {
        if (findsLeft() <= 0) return null
        val result = search(query, key)
        // Only a search YouTube answered counts (not one made with no internet).
        if (result is YouTubeApi.SearchResult.Found) {
            val counted = synchronized(this) { SearchAllowance.found(finds, now()).also { finds = it } }
            context.youTubeDataStore.edit {
                it[findsDayKey] = counted.day
                it[findsKey] = counted.searches
            }
        }
        return result
    }

    /** After importing a playlist with songs to find: more finds a day for the next 3 days (decided 2026-12-21). */
    suspend fun startImportBoost() {
        boostUntil = now() + SearchAllowance.IMPORT_DAYS * 24 * 3_600_000L
        context.youTubeDataStore.edit { it[boostKey] = boostUntil }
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

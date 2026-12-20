package io.github.greeeny101.musicplayer.charts

import android.content.Context
import android.util.Log
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import io.github.greeeny101.musicplayer.data.Http
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.URLEncoder
import java.time.LocalDate

private val Context.chartsDataStore by preferencesDataStore(name = "charts")

/**
 * Every UK number one since 1952 (step 5d). The app comes with the list (assets/charts), and about once a
 * week, when online, reads this decade's page on Wikipedia again for new number ones; the result is kept
 * in the app's files. With no list at all it reads every decade's page (that's how the built-in list was made).
 */
class UkNumberOnes(private val context: Context, private val http: Http, private val scope: CoroutineScope) {

    private val _list = MutableStateFlow<List<NumberOne>>(emptyList())
    val list: StateFlow<List<NumberOne>> = _list.asStateFlow()

    private val file = File(context.filesDir, "charts/uk_number_ones.txt")
    private val checkedKey = longPreferencesKey("checked_at")

    init {
        scope.launch(Dispatchers.IO) {
            _list.value = load()
            Log.i(TAG, "${_list.value.size} UK number ones, up to ${_list.value.lastOrNull()?.weekEnding}")
            delay(FIRST_CHECK_DELAY_MS)
            refreshIfDue()
        }
    }

    /** The saved list or the built-in one, whichever goes further (an app update can bring a newer list). */
    private fun load(): List<NumberOne> {
        val saved = runCatching { if (file.exists()) NumberOnes.fromText(file.readText()) else emptyList() }.getOrDefault(emptyList())
        val bundled = runCatching {
            context.assets.open(ASSET).bufferedReader().use { NumberOnes.fromText(it.readText()) }
        }.getOrDefault(emptyList())
        val savedEnd = saved.lastOrNull()?.weekEnding ?: LocalDate.MIN
        val bundledEnd = bundled.lastOrNull()?.weekEnding ?: LocalDate.MIN
        return if (saved.isNotEmpty() && !savedEnd.isBefore(bundledEnd)) saved else bundled
    }

    private suspend fun refreshIfDue() {
        val checked = context.chartsDataStore.data.first()[checkedKey] ?: 0L
        if (_list.value.isNotEmpty() && System.currentTimeMillis() - checked < CHECK_EVERY_MS) return
        try {
            refresh()
            context.chartsDataStore.edit { it[checkedKey] = System.currentTimeMillis() }
        } catch (e: IOException) {
            Log.i(TAG, "Couldn't check for new number ones (${e.javaClass.simpleName}); trying again next time")
        } catch (e: org.json.JSONException) {
            Log.w(TAG, "Wikipedia's answer wasn't readable; keeping the list as it is")
        }
    }

    private suspend fun refresh() {
        val old = _list.value
        val thisDecade = LocalDate.now().year / 10 * 10
        val decades = when {
            old.isEmpty() -> (1950..thisDecade step 10).toList()
            // Early in a decade the last one's page may still be getting its final weeks.
            old.last().weekEnding.year < thisDecade + 2 -> listOf(thisDecade - 10, thisDecade)
            else -> listOf(thisDecade)
        }
        val pages = decades.map { decade ->
            read(decade).also { delay(PAUSE_BETWEEN_PAGES_MS) }
        }
        if (pages.any { it.isEmpty() }) {
            Log.w(TAG, "A Wikipedia page had no number ones in the expected table; keeping the list as it is")
            return
        }
        val fresh = NumberOnes.join(pages)
        val merged = if (old.isEmpty()) fresh else NumberOnes.update(old, fresh)
        if (merged.size < old.size) {
            Log.w(TAG, "The new list is shorter than the old one; keeping the old one")
            return
        }
        file.parentFile?.mkdirs()
        val temp = File(file.path + ".new")
        temp.writeText(NumberOnes.toText(merged))
        if (!temp.renameTo(file)) throw IOException("Couldn't save the list")
        _list.value = merged
        Log.i(TAG, "Number ones updated: ${merged.size}, up to ${merged.last().weekEnding} (${merged.size - old.size} new)")
    }

    private fun read(decade: Int): List<NumberOne> {
        val page = URLEncoder.encode("List of UK singles chart number ones of the ${decade}s", "UTF-8")
        val json = JSONObject(http.getText("$API&page=$page"))
        return WikiNumberOnes.read(json.getJSONObject("parse").getString("text"))
    }

    private companion object {
        const val TAG = "UkNumberOnes"
        const val ASSET = "charts/uk_number_ones.txt"
        const val API = "https://en.wikipedia.org/w/api.php?action=parse&format=json&formatversion=2&redirects=1&prop=text"
        const val FIRST_CHECK_DELAY_MS = 30_000L
        const val PAUSE_BETWEEN_PAGES_MS = 1_000L
        const val CHECK_EVERY_MS = 7L * 24 * 3600 * 1000
    }
}

package io.github.greeeny101.musicplayer.charts

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException

/**
 * The US number ones from July 1940 until the UK chart began: the best guess for a date in those years
 * (decided 2026-12-23). They're history, so the list is built in and never fetched again.
 *
 * It was made on 2026-12-24 from the "Best Selling Retail Records" / "Best Sellers in Stores" column of Wikipedia's
 * "List of Billboard number-one singles of 1940" … "1952" pages. Those give each magazine's date, about a week after
 * the week it reported, so the list has the date a week earlier: the week ending 20 July 1940 was in the magazine
 * of 27 July. A tied week stays with the song already at the top, and backing bands are left out of the names.
 */
class UsNumberOnes(private val context: Context) {

    private val loaded: List<NumberOne> by lazy {
        try {
            context.assets.open(ASSET).bufferedReader().use { NumberOnes.fromText(it.readText()) }
        } catch (e: IOException) {
            Log.w(TAG, "The built-in list of US number ones couldn't be read", e)
            emptyList()
        }
    }

    suspend fun list(): List<NumberOne> = withContext(Dispatchers.IO) { loaded }

    private companion object {
        const val TAG = "UsNumberOnes"
        const val ASSET = "charts/us_number_ones.txt"
    }
}

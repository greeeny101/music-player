package io.github.greeeny101.musicplayer.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import io.github.greeeny101.musicplayer.audio.Equalizer
import io.github.greeeny101.musicplayer.audio.Limiter
import io.github.greeeny101.musicplayer.audio.SoundControl
import io.github.greeeny101.musicplayer.screen.Dimming
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

private val Context.settingsDataStore by preferencesDataStore(name = "settings")

/** Settings saved on the tablet. */
data class SavedSettings(
    val darkTheme: Boolean = true,
    /** Null while the owner PIN is still the starting one, [DEFAULT_PIN]. */
    val pinHash: String? = null,
    val pinSalt: String? = null,
    /** A song doesn't play again within this many hours (Settings, default 3). */
    val noRepeatHours: Int = DEFAULT_NO_REPEAT_HOURS,
    /** Auto-level brings songs to this loudness. */
    val loudnessTargetLufs: Float = SoundControl.DEFAULT_TARGET_LUFS,
    /** The limiter keeps peaks at or below this. */
    val limiterCeilingDb: Float = Limiter.DEFAULT_CEILING_DB,
    /** For YouTube search (phase 5); null until the owner enters one. Never shown in full or logged. */
    val youTubeKey: String? = null,
    /** How the Library's songs are sorted, as LibrarySort.encode() wrote it; null means by title. */
    val librarySort: String? = null,
    /** Number one on a date: also the weeks either side (Settings, off at first; decided 2026-12-23). */
    val numberOneNeighbours: Boolean = false,
    /** The All-songs EQ, in dB per band, under every tablet song's own EQ (owner PIN; decided 2026-12-23). */
    val allSongsEq: List<Float> = SoundControl.FLAT,
    /** Which tablet this is: the folder its playlists are sent to for the song list (step 9d). */
    val tabletName: String = DEFAULT_TABLET_NAME,
    /** How much of the normal light is left while nobody touches the screen, in percent. */
    val dimPercent: Int = Dimming.DEFAULT,
) {
    /** True while 0000 still unlocks, including when the owner sets 0000 again. */
    val pinIsDefault: Boolean get() = pinMatches(DEFAULT_PIN)

    fun pinMatches(pin: String): Boolean =
        if (pinHash == null || pinSalt == null) pin == DEFAULT_PIN else hash(pinSalt, pin) == pinHash

    companion object {
        /** Decided 2026-12-18: the PIN starts as 0000 and the owner changes it in Settings. */
        const val DEFAULT_PIN = "0000"
        const val DEFAULT_NO_REPEAT_HOURS = 3
        const val DEFAULT_TABLET_NAME = "Bar tablet 1"
    }
}

class SettingsStore(private val context: Context, scope: CoroutineScope) {

    private val darkThemeKey = booleanPreferencesKey("dark_theme")
    private val pinHashKey = stringPreferencesKey("pin_hash")
    private val pinSaltKey = stringPreferencesKey("pin_salt")
    private val noRepeatKey = intPreferencesKey("no_repeat_hours")
    private val loudnessTargetKey = floatPreferencesKey("loudness_target_lufs")
    private val limiterCeilingKey = floatPreferencesKey("limiter_ceiling_db")
    private val youTubeKeyKey = stringPreferencesKey("youtube_key")
    private val librarySortKey = stringPreferencesKey("library_sort")
    private val numberOneNeighboursKey = booleanPreferencesKey("number_one_neighbours")
    private val allSongsEqKey = stringPreferencesKey("all_songs_eq")
    private val tabletNameKey = stringPreferencesKey("tablet_name")
    private val dimPercentKey = intPreferencesKey("dim_percent")

    /** Null until loaded from storage, so a changed PIN is never mistaken for the starting one. */
    val settings: StateFlow<SavedSettings?> = context.settingsDataStore.data
        .map { prefs ->
            SavedSettings(
                darkTheme = prefs[darkThemeKey] ?: true,
                pinHash = prefs[pinHashKey],
                pinSalt = prefs[pinSaltKey],
                noRepeatHours = prefs[noRepeatKey] ?: SavedSettings.DEFAULT_NO_REPEAT_HOURS,
                loudnessTargetLufs = prefs[loudnessTargetKey] ?: SoundControl.DEFAULT_TARGET_LUFS,
                limiterCeilingDb = prefs[limiterCeilingKey] ?: Limiter.DEFAULT_CEILING_DB,
                youTubeKey = prefs[youTubeKeyKey],
                librarySort = prefs[librarySortKey],
                numberOneNeighbours = prefs[numberOneNeighboursKey] ?: false,
                allSongsEq = readEq(prefs[allSongsEqKey]),
                tabletName = prefs[tabletNameKey] ?: SavedSettings.DEFAULT_TABLET_NAME,
                dimPercent = prefs[dimPercentKey] ?: Dimming.DEFAULT,
            )
        }
        .stateIn(scope, SharingStarted.Eagerly, null)

    suspend fun setDarkTheme(dark: Boolean) {
        context.settingsDataStore.edit { it[darkThemeKey] = dark }
    }

    suspend fun setNoRepeatHours(hours: Int) {
        context.settingsDataStore.edit { it[noRepeatKey] = hours.coerceIn(1, 8) }
    }

    suspend fun setLoudnessTarget(lufs: Float) {
        context.settingsDataStore.edit { it[loudnessTargetKey] = lufs.coerceIn(-20f, -10f) }
    }

    suspend fun setLimiterCeiling(db: Float) {
        context.settingsDataStore.edit { it[limiterCeilingKey] = db.coerceIn(-3f, 0f) }
    }

    suspend fun setNumberOneNeighbours(on: Boolean) {
        context.settingsDataStore.edit { it[numberOneNeighboursKey] = on }
    }

    suspend fun setDimPercent(percent: Int) {
        context.settingsDataStore.edit { it[dimPercentKey] = percent.coerceIn(Dimming.LEAST, Dimming.OFF) }
    }

    /** An empty name puts the first one back. */
    suspend fun setTabletName(name: String) {
        context.settingsDataStore.edit { if (name.isBlank()) it.remove(tabletNameKey) else it[tabletNameKey] = name.trim() }
    }

    /** Saved as the 10 values in dB, "0,0,2.5,…". */
    suspend fun setAllSongsEq(bands: List<Float>) {
        context.settingsDataStore.edit {
            if (bands.all { b -> b == 0f }) it.remove(allSongsEqKey) else it[allSongsEqKey] = bands.joinToString(",")
        }
    }

    private fun readEq(text: String?): List<Float> {
        val bands = text?.split(",")?.map { it.trim().toFloatOrNull() ?: return SoundControl.FLAT } ?: return SoundControl.FLAT
        return if (bands.size == SoundControl.FLAT.size) bands.map { it.coerceIn(-Equalizer.MAX_DB, Equalizer.MAX_DB) } else SoundControl.FLAT
    }

    suspend fun setLibrarySort(sort: String) {
        context.settingsDataStore.edit { it[librarySortKey] = sort }
    }

    /** Null removes it. */
    suspend fun setYouTubeKey(key: String?) {
        context.settingsDataStore.edit { if (key.isNullOrBlank()) it.remove(youTubeKeyKey) else it[youTubeKeyKey] = key.trim() }
    }

    /** Only a salted hash is saved, never the PIN itself. */
    suspend fun setPin(pin: String) {
        val salt = ByteArray(16).also(SecureRandom()::nextBytes).let(Base64.getEncoder()::encodeToString)
        context.settingsDataStore.edit {
            it[pinSaltKey] = salt
            it[pinHashKey] = hash(salt, pin)
        }
    }
}

private fun hash(salt: String, pin: String): String =
    MessageDigest.getInstance("SHA-256").digest((salt + pin).toByteArray()).joinToString("") { "%02x".format(it) }

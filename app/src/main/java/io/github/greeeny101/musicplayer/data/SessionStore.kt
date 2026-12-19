package io.github.greeeny101.musicplayer.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import io.github.greeeny101.musicplayer.mix.MixCodec
import io.github.greeeny101.musicplayer.model.MixSettings
import io.github.greeeny101.musicplayer.model.PlaySource
import kotlinx.coroutines.flow.first

private val Context.sessionDataStore by preferencesDataStore(name = "session")

/**
 * Where the music was when the app last closed, so it carries on from there (decided 2026-12-18):
 * the song and how far in, Up Next (with requests), the mix, the source and the volume.
 */
data class Session(
    val currentId: String?,
    val currentIsRequest: Boolean,
    val positionMs: Long,
    /** Song ids, with true for requests. */
    val upNext: List<Pair<String, Boolean>>,
    val mix: MixSettings,
    val presetName: String?,
    val presetEdited: Boolean,
    val source: PlaySource,
    val volume: Float,
)

class SessionStore(private val context: Context) {

    private val currentKey = stringPreferencesKey("current")
    private val currentRequestKey = booleanPreferencesKey("current_request")
    private val positionKey = longPreferencesKey("position_ms")
    private val upNextKey = stringPreferencesKey("up_next")
    private val fadersKey = stringPreferencesKey("faders")
    private val genresKey = stringPreferencesKey("skipped_genres")
    private val presetKey = stringPreferencesKey("preset")
    private val presetEditedKey = booleanPreferencesKey("preset_edited")
    private val sourceKey = stringPreferencesKey("source")
    private val volumeKey = floatPreferencesKey("volume")

    /** The saved session, or null on the very first launch. */
    suspend fun load(): Session? {
        val prefs = context.sessionDataStore.data.first()
        val faders = MixCodec.fadersFromText(prefs[fadersKey]) ?: return null
        return Session(
            currentId = prefs[currentKey],
            currentIsRequest = prefs[currentRequestKey] ?: false,
            positionMs = prefs[positionKey] ?: 0L,
            upNext = MixCodec.queueFromText(prefs[upNextKey]),
            mix = MixSettings(faders, MixCodec.genresFromText(prefs[genresKey])),
            presetName = prefs[presetKey],
            presetEdited = prefs[presetEditedKey] ?: false,
            source = MixCodec.sourceFromText(prefs[sourceKey]),
            volume = (prefs[volumeKey] ?: 0.7f).coerceIn(0f, 1f),
        )
    }

    suspend fun save(session: Session) {
        context.sessionDataStore.edit { prefs ->
            if (session.currentId != null) prefs[currentKey] = session.currentId else prefs.remove(currentKey)
            prefs[currentRequestKey] = session.currentIsRequest
            prefs[positionKey] = session.positionMs
            prefs[upNextKey] = MixCodec.queueToText(session.upNext)
            prefs[fadersKey] = MixCodec.fadersToText(session.mix.faders)
            prefs[genresKey] = MixCodec.genresToText(session.mix.skippedGenres)
            if (session.presetName != null) prefs[presetKey] = session.presetName else prefs.remove(presetKey)
            prefs[presetEditedKey] = session.presetEdited
            prefs[sourceKey] = MixCodec.sourceToText(session.source)
            prefs[volumeKey] = session.volume
        }
    }

    /** True the first time it's asked for [name], then never again (e.g. adding the starting presets). */
    suspend fun firstTime(name: String): Boolean {
        val key = booleanPreferencesKey("done_$name")
        var first = false
        context.sessionDataStore.edit { prefs ->
            first = prefs[key] != true
            prefs[key] = true
        }
        return first
    }
}

package io.github.greeeny101.musicplayer.data

import io.github.greeeny101.musicplayer.mix.MixCodec
import io.github.greeeny101.musicplayer.mix.MixEngine
import io.github.greeeny101.musicplayer.mix.NorthernSoul
import io.github.greeeny101.musicplayer.model.Decade
import io.github.greeeny101.musicplayer.model.MixPreset
import io.github.greeeny101.musicplayer.model.MixSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/**
 * Saved mixes (decided 2026-12-18): anyone can save a new one; overwriting or deleting one needs the
 * owner PIN (checked by the screen). The three starting presets are added once, on first launch.
 */
class PresetRepository(private val db: AppDatabase, scope: CoroutineScope) {

    val presets: StateFlow<List<MixPreset>> = db.presets().observeAll()
        .map { list ->
            list.mapNotNull { p ->
                MixCodec.fadersFromText(p.faders)?.let { MixPreset(p.name, MixSettings(it, MixCodec.genresFromText(p.skippedGenres))) }
            }
        }
        .stateIn(scope, SharingStarted.Eagerly, emptyList())

    suspend fun addStartingPresets(session: SessionStore) {
        if (!session.firstTime("starting_presets")) return
        val now = System.currentTimeMillis()
        STARTING.forEachIndexed { i, preset -> save(preset, now + i) }
    }

    /** Once: mixes saved before Northern Soul was a genre skip it if they skip Soul & Motown (see [NorthernSoul]). */
    suspend fun addNorthernSoul(session: SessionStore) {
        if (session.isDone(NorthernSoul.MIXES_DONE)) return
        for (saved in db.presets().all()) {
            val before = MixCodec.genresFromText(saved.skippedGenres)
            val after = NorthernSoul.skipped(before, done = false)
            if (after != before) db.presets().upsert(saved.copy(skippedGenres = MixCodec.genresToText(after)))
        }
        // Marked last: cut off half-way, it's done again at the next start.
        session.firstTime(NorthernSoul.MIXES_DONE)
    }

    suspend fun save(preset: MixPreset, at: Long = System.currentTimeMillis()) {
        db.presets().upsert(
            PresetEntity(
                name = preset.name,
                faders = MixCodec.fadersToText(preset.mix.faders),
                skippedGenres = MixCodec.genresToText(preset.mix.skippedGenres),
                createdAt = at,
            ),
        )
    }

    suspend fun delete(name: String) = db.presets().delete(name)

    companion object {
        private fun faders(vararg values: Int) = MixEngine.faders(*Decade.entries.zip(values.toList()).toTypedArray())

        /** The presets the app starts with; the first is the mix on first launch. */
        val STARTING: List<MixPreset> = listOf(
            // 50s, 60s, 70s, 80s, 90s, 00s, 10s, 20s, No year
            MixPreset("Afternoon 50+", MixSettings(faders(20, 70, 90, 80, 40, 20, 10, 0, 30), setOf("Hip-Hop"))),
            MixPreset("Friday night", MixSettings(faders(10, 30, 60, 90, 80, 60, 40, 20, 50), emptySet())),
            MixPreset("Everything equal", MixSettings(faders(50, 50, 50, 50, 50, 50, 50, 50, 50), emptySet())),
        )
    }
}

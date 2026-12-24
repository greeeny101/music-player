package io.github.greeeny101.musicplayer.audio

/**
 * How the sound chain should treat each song, set by QueueController (main thread) and read by
 * [SoundProcessor] (the player's audio thread). Songs are known by their Up Next key, which is also the
 * player's media id, so each song's audio gets its own settings even while the next one is being
 * prepared ahead of time.
 */
class SoundControl {

    /** [lufs] is the measured loudness (null until measured); [eq] has one value in dB per band. */
    data class SongSound(val lufs: Float?, val trimDb: Float, val eq: List<Float>)

    @Volatile var targetLufs: Float = DEFAULT_TARGET_LUFS
    @Volatile var ceilingDb: Float = Limiter.DEFAULT_CEILING_DB

    /** The All-songs EQ (the EQ dialog's All songs side, owner PIN), under every tablet song's own EQ. YouTube songs don't get it. */
    @Volatile var globalEq: List<Float> = FLAT

    /** The song playing and the next one, by key. */
    @Volatile var songs: Map<String, SongSound> = emptyMap()

    /** The song playing, for audio the player hasn't said the song of. */
    @Volatile var currentKey: String? = null

    /** The most the limiter has turned the sound down since the screen last asked (written by the audio thread). */
    @Volatile var reductionDb: Float = 0f

    fun soundFor(key: String?): SongSound? = key?.let { songs[it] }

    /** For the "Limiter on" light: whether the limiter has been working since the last call. */
    fun takeLimiting(): Boolean {
        val reduction = reductionDb
        reductionDb = 0f
        return reduction >= LIGHT_DB
    }

    companion object {
        /** About YouTube's level, so songs from the tablet and YouTube requests sound equally loud. */
        const val DEFAULT_TARGET_LUFS = -14f
        /** A quiet song is turned up by at most this much; the limiter catches the peaks (decided 2026-12-19). */
        const val MAX_BOOST_DB = 6f
        const val MAX_CUT_DB = -24f
        /** Below this the limiter's work is inaudible, so the light stays dim. */
        const val LIGHT_DB = 0.5f

        /** How much auto-level turns a song up (+) or down (−). Songs not yet measured play as they are. */
        fun levelDb(lufs: Float?, targetLufs: Float): Float =
            if (lufs == null) 0f else (targetLufs - lufs).coerceIn(MAX_CUT_DB, MAX_BOOST_DB)

        val FLAT: List<Float> = List(Equalizer.BANDS) { 0f }
    }
}

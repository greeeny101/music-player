package io.github.greeeny101.musicplayer.mix

/**
 * Northern Soul became a genre of its own in 0.9.16; its songs were Soul & Motown before. A mix stores the genres it
 * skips, so one made before then would start playing it. Once, at the first start of 0.9.16, every mix that skips
 * Soul & Motown skips Northern Soul too. Only once: staff may allow one and not the other afterwards.
 */
object NorthernSoul {
    private const val NEW = "Northern Soul"
    private const val WAS = "Soul & Motown"

    /** Marks it as done, once for the saved mixes and once for the mix in use. */
    const val MIXES_DONE = "northern_soul_mixes"
    const val SESSION_DONE = "northern_soul_session"

    /** The genres a mix from before 0.9.16 skips now. [done]: this was sorted out at an earlier start. */
    fun skipped(before: Set<String>, done: Boolean): Set<String> = if (!done && WAS in before) before + NEW else before
}

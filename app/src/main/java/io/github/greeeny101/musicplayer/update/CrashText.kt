package io.github.greeeny101.musicplayer.update

/** A crash as text for the report: which errors, and where in the code, never their messages (those can hold names or addresses). */
object CrashText {
    private const val MAX_CHARS = 20_000

    fun of(error: Throwable): String = buildString {
        var cause: Throwable? = error
        val seen = HashSet<Throwable>()
        while (cause != null && seen.add(cause) && length < MAX_CHARS) {
            if (isNotEmpty()) append("Caused by: ")
            append(cause.javaClass.name).append('\n')
            // A stack that never ends is all the same lines.
            cause.stackTrace.take(60).forEach { append("  at ").append(it).append('\n') }
            cause = cause.cause
        }
    }.take(MAX_CHARS)

    /** What started it and where, on one line, for the rescue screen's small print. */
    fun short(trace: String): String =
        trace.lines().let { lines -> lines.drop(lines.indexOfLast { !it.startsWith(" ") && it.isNotBlank() }.coerceAtLeast(0)) }
            .take(2).joinToString(" ") { it.trim() }.removePrefix("Caused by: ")
}

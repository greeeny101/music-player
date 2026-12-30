package io.github.greeeny101.musicplayer.update

import java.time.Instant
import java.time.ZoneId

/** A version of MusicPlayer on its GitHub page, as the release's `update.json` describes it. */
data class UpdateInfo(
    val versionCode: Int,
    val versionName: String,
    /** The release's tag, e.g. "v0.9.1-beta". */
    val tag: String,
    /** The app file's name in the release. */
    val apk: String,
    val size: Long,
    val sha256: String,
    /** What's new, in plain words. */
    val notes: List<String> = emptyList(),
) {
    /** Strict about the names, since they become part of an address and a file name. */
    val isUsable: Boolean
        get() = versionCode > 0 && versionName.isNotBlank() && NAME.matches(tag) && NAME.matches(apk) &&
            size in 1..MAX_APK_BYTES && SHA256.matches(sha256)

    companion object {
        const val MAX_APK_BYTES = 150L * 1024 * 1024
        private val NAME = Regex("[A-Za-z0-9][A-Za-z0-9._-]*")
        private val SHA256 = Regex("[0-9a-f]{64}")
    }
}

/** When a new version may go on by itself, and when staff are shown it's waiting (decided 2026-12-27). */
object UpdateRules {
    /** By itself only between these hours, by the tablet's clock. */
    const val FROM_HOUR = 4
    const val TO_HOUR = 12

    const val STOPPED_MS = 30 * 60_000L

    /** Opening the app in the morning to play something mustn't be interrupted. */
    const val UNTOUCHED_MS = 5 * 60_000L

    /** The tablet was only just turned on; MusicPlayer being opened again later in the day doesn't count. */
    const val JUST_ON_MS = 10 * 60_000L

    /** After this long waiting, the sign shows in the top bar. */
    const val SIGN_AFTER_MS = 48 * 60 * 60_000L

    /** An update that didn't go on is tried by itself again after this long. */
    const val RETRY_MS = 20 * 60 * 60_000L

    fun inWindow(now: Long, zone: ZoneId): Boolean = Instant.ofEpochMilli(now).atZone(zone).hour in FROM_HOUR until TO_HOUR

    /**
     * [lastPlayedAt]: when music last played, null if it never has. [untouchedMs]: since anybody last used the app.
     * [triedAt]: when it was last tried by itself.
     */
    fun mayInstall(now: Long, zone: ZoneId, playing: Boolean, lastPlayedAt: Long?, untouchedMs: Long, triedAt: Long?): Boolean =
        inWindow(now, zone) && !playing && longAgo(lastPlayedAt, now, STOPPED_MS) && untouchedMs >= UNTOUCHED_MS &&
            longAgo(triedAt, now, RETRY_MS)

    /**
     * The tablet was powered off for the night, so the quiet hours never came: a version that's already downloaded goes
     * on when the app is first opened, at any hour, before the music starts. [tabletOnMs]: since the tablet was started.
     */
    fun mayInstallAtStart(now: Long, playing: Boolean, tabletOnMs: Long, triedAt: Long?): Boolean =
        !playing && tabletOnMs < JUST_ON_MS && longAgo(triedAt, now, RETRY_MS)

    fun signDue(readyAt: Long?, needsTap: Boolean, now: Long): Boolean =
        readyAt != null && (needsTap || now - readyAt >= SIGN_AFTER_MS)

    /**
     * Behind a dark screen or another app, Android cuts an app off from the internet, so looking then only gives a
     * false "couldn't be reached". The alarm ([io.github.greeeny101.musicplayer.screen.DarkAlarm]) looks at night.
     * Playing music keeps the internet on.
     */
    fun hasInternet(screenOn: Boolean, onScreen: Boolean, playing: Boolean): Boolean = playing || (screenOn && onScreen)

    /** A time in the future means the clock was put back: that mustn't stop updates. */
    fun longAgo(at: Long?, now: Long, ms: Long): Boolean = at == null || now - at !in 0 until ms
}

/** How updates stand, for Settings, the top bar's sign and the dialog. */
data class UpdateStatus(
    val installed: String = "",
    /** A newer version, downloaded and checked. */
    val ready: UpdateInfo? = null,
    /** It has waited long enough, or needs a tap: the sign shows in the top bar. */
    val showSign: Boolean = false,
    val checkedAt: Long? = null,
    /** What went wrong last, until a check or an update works. */
    val problem: String? = null,
    val working: Working? = null,
    /** This version came by itself or with Update now; null when it was put on by cable. */
    val updatedAt: Long? = null,
    /** Android's "Install unknown apps" for MusicPlayer: without it nothing goes on by itself. */
    val mayInstall: Boolean = true,
    /** Android's "Appear on top": without it MusicPlayer stays closed after an update. */
    val mayReopen: Boolean = true,
) {
    enum class Working { CHECKING, DOWNLOADING, INSTALLING }

    /** The line under the version in Settings. */
    val text: String
        get() = when {
            working == Working.CHECKING -> "Looking for a new version…"
            working == Working.DOWNLOADING -> "Downloading a new version…"
            working == Working.INSTALLING -> "Updating… MusicPlayer closes and opens again."
            ready == null && problem != null -> "The last look for a new version didn't work."
            ready == null -> "Up to date, as far as this tablet knows."
            !mayInstall -> "${ready.versionName} is ready, but Android doesn't let MusicPlayer install it yet."
            else -> "${ready.versionName} is ready. It goes on by itself between ${UpdateRules.FROM_HOUR}:00 and " +
                "${UpdateRules.TO_HOUR}:00, once the music has been stopped for 30 minutes."
        }
}

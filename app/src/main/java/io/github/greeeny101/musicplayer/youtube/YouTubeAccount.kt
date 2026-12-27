package io.github.greeeny101.musicplayer.youtube

/**
 * The bar owner's Google account, as far as the app remembers it (step 6e): who is signed in, and which of the tablet's
 * YouTube playlists only that account can read. Plain Kotlin, so its rules can be tested; [GoogleAccount] does the
 * signing in.
 */
data class YouTubeAccount(
    /** The account's name on YouTube, for "Signed in as …"; null while nobody is signed in. */
    val name: String? = null,
    /** Its YouTube channel, which tells one account from another. */
    val channelId: String? = null,
    /** Google no longer lets the app in by itself (e.g. after a password change): the owner has to sign in again. */
    val signInAgain: Boolean = false,
    /** Private playlists (and Liked videos) on the tablet, by YouTube id, with the channel each was read with. */
    val privateLists: Map<String, String> = emptyMap(),
) {
    val signedIn: Boolean get() = channelId != null

    /** Only the account can read playlist [listId]: with the key, YouTube says it doesn't exist. */
    fun isPrivate(listId: String): Boolean = listId in privateLists

    /**
     * Why the tablet's copy of Private playlist [listId] can't be checked or updated now, for staff; null when it can
     * (always null for a Public or Unlisted one, which the key can read too).
     */
    fun cannotRead(listId: String): String? {
        val channel = privateLists[listId] ?: return null
        return when {
            !signedIn -> "It's Private on YouTube, so the owner has to sign in: Settings › YouTube account"
            channel != channelId -> "It's Private on YouTube, and belongs to another account than the one signed in now"
            signInAgain -> SIGN_IN_AGAIN
            else -> null
        }
    }

    companion object {
        const val SIGN_IN_AGAIN = "Google wants the owner to sign in again: Settings › YouTube account"

        /** [privateLists] as saved text: "PLabc=UCxyz,LL=UCxyz" (YouTube's ids have neither sign in them). */
        fun listsToText(lists: Map<String, String>): String = lists.entries.joinToString(",") { (list, channel) -> "$list=$channel" }

        fun listsFromText(text: String?): Map<String, String> = text.orEmpty().split(',').mapNotNull {
            val (list, channel) = it.split('=').takeIf { parts -> parts.size == 2 && parts.none(String::isBlank) } ?: return@mapNotNull null
            list to channel
        }.toMap()
    }
}

/** Why signing in to Google didn't work, from the code (and words) Google Play services answers with. */
enum class SignInProblem(val text: String) {
    /** No Android client in the Google Cloud project matches this app and its signing key. */
    NOT_SET_UP("Google sign-in isn't set up for this app yet. Public and Unlisted playlists work without it"),
    CANCELLED("Signing in was cancelled"),
    OFFLINE("No internet, so signing in to Google didn't work"),
    PLAY_SERVICES("This tablet's Google Play services are missing, switched off or need an update"),
    OTHER("Google couldn't sign in. Try again in a few minutes");

    companion object {
        /** [code]: one of Google's CommonStatusCodes. */
        fun of(code: Int, words: String?): SignInProblem {
            val w = words.orEmpty().lowercase()
            return when {
                code == 10 || "28444" in w || "developer console" in w || "unregistered_on_api_console" in w -> NOT_SET_UP
                code == 16 || code == 12501 -> CANCELLED
                code == 7 || code == 15 -> OFFLINE
                code in 1..3 || code == 9 -> PLAY_SERVICES
                else -> OTHER
            }
        }
    }
}

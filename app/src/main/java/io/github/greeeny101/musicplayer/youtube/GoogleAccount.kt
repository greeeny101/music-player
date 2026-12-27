package io.github.greeeny101.musicplayer.youtube

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.google.android.gms.auth.api.identity.AuthorizationClient
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.ClearTokenRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.Scope
import io.github.greeeny101.musicplayer.data.Http
import io.github.greeeny101.musicplayer.youtube.YouTubeApi.Access
import io.github.greeeny101.musicplayer.youtube.YouTubeApi.Reply
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.URLEncoder

private val Context.googleDataStore by preferencesDataStore(name = "google")

/**
 * Signing in with Google, to read the bar owner's Private playlists and Liked videos (step 6e). Read-only, and only used
 * for playlists. Android's Google Play services keep the account and hand out a token (good for about an hour) whenever
 * one is asked for: it's asked for before each use, never saved, logged or shown. Saved here are only the account's
 * YouTube name and channel, and which of the tablet's playlists need it.
 */
class GoogleAccount(
    private val context: Context,
    private val http: Http,
    private val api: YouTubeApi,
    scope: CoroutineScope,
) {
    private val nameKey = stringPreferencesKey("name")
    private val channelKey = stringPreferencesKey("channel")
    private val againKey = booleanPreferencesKey("sign_in_again")
    private val listsKey = stringPreferencesKey("private_lists")

    private val client: AuthorizationClient get() = Identity.getAuthorizationClient(context)

    /** Null until read from storage. */
    val account: StateFlow<YouTubeAccount?> = context.googleDataStore.data.map(::read).stateIn(scope, SharingStarted.Eagerly, null)

    /** The account as saved now: [account] can be a moment behind. */
    suspend fun current(): YouTubeAccount = read(context.googleDataStore.data.first())

    private fun read(saved: Preferences) =
        YouTubeAccount(saved[nameKey], saved[channelKey], saved[againKey] ?: false, YouTubeAccount.listsFromText(saved[listsKey]))

    // ------------------------------------------------------------------ signing in and out

    sealed interface SignIn {
        /** Google's own screens to show: which account, and may MusicPlayer see its playlists. */
        data class Ask(val screens: PendingIntent) : SignIn

        /** Signed in, as [name]. */
        data class Done(val name: String) : SignIn

        data class Failed(val problem: String) : SignIn

        /** Google's screens were closed without choosing an account. */
        data object Cancelled : SignIn
    }

    /** Always asks which account, so the owner's is chosen even when the tablet has others. */
    suspend fun signIn(): SignIn = try {
        val result = client.authorize(request().setPrompt(AuthorizationRequest.Prompt.SELECT_ACCOUNT).build()).await()
        result.pendingIntent?.let { SignIn.Ask(it) } ?: signedIn(result)
    } catch (e: ApiException) {
        failed(e)
    }

    /** What Google's screens answered. */
    suspend fun finishSignIn(answer: Intent?): SignIn = try {
        if (answer == null) SignIn.Cancelled else signedIn(client.getAuthorizationResultFromIntent(answer))
    } catch (e: ApiException) {
        failed(e)
    }

    private suspend fun signedIn(result: AuthorizationResult): SignIn {
        val token = result.accessToken
        if (token == null || PLAYLISTS !in result.grantedScopes) {
            return SignIn.Failed("Google didn't let MusicPlayer see the playlists. Sign in again and allow it")
        }
        return when (val reply = api.channel(Access.Account(token))) {
            is Reply.Ok -> {
                val channel = reply.value
                context.googleDataStore.edit {
                    it[nameKey] = channel.name
                    it[channelKey] = channel.id
                    it.remove(againKey)
                }
                Log.i(TAG, "Signed in")
                SignIn.Done(channel.name)
            }
            Reply.NotFound -> SignIn.Failed("That Google account isn't used on YouTube, so it has no playlists. Sign in with the one YouTube uses")
            Reply.Offline -> SignIn.Failed(SignInProblem.OFFLINE.text)
            Reply.SignIn -> SignIn.Failed(SignInProblem.OTHER.text)
            is Reply.Refused -> SignIn.Failed(reply.problem.accountText)
        }
    }

    private fun failed(e: ApiException): SignIn {
        val problem = SignInProblem.of(e.statusCode, e.message)
        // Only the numbers: the words could name an account.
        Log.w(TAG, "Sign-in failed: $problem, code ${e.statusCode} ${Regex("""\[\d+]""").find(e.message.orEmpty())?.value.orEmpty()}")
        return if (problem == SignInProblem.CANCELLED) SignIn.Cancelled else SignIn.Failed(problem.text)
    }

    /** Signs out, and takes MusicPlayer off the account's list of connected apps. Says what happened. */
    suspend fun signOut(): String {
        val token = (token() as? Reply.Ok)?.value
        val disconnected = token != null && withContext(Dispatchers.IO) {
            try {
                http.postForm(REVOKE, "token=" + URLEncoder.encode(token, "UTF-8")).code == 200
            } catch (_: IOException) {
                false
            }
        }
        if (token != null) forget(token)
        // Which playlists are Private stays: they can't be checked until the owner signs in again.
        context.googleDataStore.edit {
            it.remove(nameKey)
            it.remove(channelKey)
            it.remove(againKey)
        }
        Log.i(TAG, "Signed out, disconnected at Google: $disconnected")
        return if (disconnected) {
            "Signed out of Google. The playlists on this tablet stay"
        } else {
            "Signed out on this tablet. Google may still list MusicPlayer: remove it at myaccount.google.com/connections"
        }
    }

    // ------------------------------------------------------------------ using it

    /**
     * Asks YouTube with the signed-in account: [request]'s answer, or [Reply.SignIn] when the owner has to sign in again
     * (saved, so the screens say so). Null while nobody is signed in.
     */
    suspend fun <T> ask(request: suspend (Access) -> Reply<T>): Reply<T>? {
        val before = current()
        if (!before.signedIn) return null
        var reply = askOnce(request)
        // A token can stop working before its hour is up: try once more with a fresh one.
        if (reply == Reply.SignIn) reply = askOnce(request)
        val again = when (reply) {
            Reply.SignIn -> true
            is Reply.Ok, Reply.NotFound -> false
            else -> before.signInAgain
        }
        if (again != before.signInAgain) context.googleDataStore.edit { it[againKey] = again }
        return reply
    }

    /**
     * While the owner has to sign in again: tries whether Google lets the app in after all (1 unit). After a password
     * change Android asks for the new one itself, and then nothing is left to do here.
     */
    suspend fun tryAgain() {
        if (current().signInAgain) ask { api.channel(it) }
    }

    private suspend fun <T> askOnce(request: suspend (Access) -> Reply<T>): Reply<T> {
        val token = when (val t = token()) {
            is Reply.Ok -> t.value
            Reply.NotFound, Reply.SignIn -> return Reply.SignIn
            Reply.Offline -> return Reply.Offline
            is Reply.Refused -> return t
        }
        return request(Access.Account(token)).also { if (it == Reply.SignIn) forget(token) }
    }

    /** A token, without asking the owner anything. */
    private suspend fun token(): Reply<String> = try {
        val result = client.authorize(request().build()).await()
        result.accessToken?.takeIf { !result.hasResolution() }?.let { Reply.Ok(it) } ?: Reply.SignIn
    } catch (e: ApiException) {
        Log.w(TAG, "No token: code ${e.statusCode}")
        if (SignInProblem.of(e.statusCode, e.message) == SignInProblem.OFFLINE) Reply.Offline else Reply.Refused(YouTubeText.KeyProblem.OTHER, account = true)
    }

    /** Play services keep a token until its hour is up; this one mustn't be handed out again. */
    private suspend fun forget(token: String) {
        try {
            client.clearToken(ClearTokenRequest.builder().setToken(token).build()).await()
        } catch (e: ApiException) {
            Log.w(TAG, "Couldn't clear a token: code ${e.statusCode}")
        }
    }

    private fun request() = AuthorizationRequest.builder().setRequestedScopes(listOf(Scope(PLAYLISTS)))

    /** Playlist [listId] was just read: remembers it as one only this account can read, or ([private] false) not any more. */
    suspend fun setPrivate(listId: String, private: Boolean) {
        context.googleDataStore.edit {
            val lists = YouTubeAccount.listsFromText(it[listsKey])
            val channel = it[channelKey]
            val now = if (private && channel != null) lists + (listId to channel) else lists - listId
            if (now != lists) it[listsKey] = YouTubeAccount.listsToText(now)
        }
    }

    private companion object {
        const val TAG = "GoogleAccount"

        /** "View your YouTube account": the narrowest one YouTube has that can read playlists. It can't change anything. */
        const val PLAYLISTS = "https://www.googleapis.com/auth/youtube.readonly"
        const val REVOKE = "https://oauth2.googleapis.com/revoke"
    }
}

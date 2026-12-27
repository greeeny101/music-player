package io.github.greeeny101.musicplayer.youtube

import io.github.greeeny101.musicplayer.youtube.YouTubeApi.Reply
import io.github.greeeny101.musicplayer.youtube.YouTubeText.KeyProblem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class YouTubeAccountTest {

    private val lists = mapOf("PLprivate" to "UCowner", "LL" to "UCowner")
    private val owner = YouTubeAccount(name = "Owner", channelId = "UCowner", privateLists = lists)

    @Test
    fun `the owner's Private playlists can be read while they're signed in`() {
        assertTrue(owner.signedIn)
        assertNull(owner.cannotRead("PLprivate"))
        assertNull(owner.cannotRead("LL"))
    }

    @Test
    fun `a Private playlist waits for the owner to sign in, or in again`() {
        assertTrue(YouTubeAccount(privateLists = lists).cannotRead("PLprivate")!!.contains("has to sign in"))
        assertTrue(owner.copy(signInAgain = true).cannotRead("PLprivate")!!.contains("sign in again"))
    }

    @Test
    fun `someone else signed in never reads the owner's Private playlists or their own Liked videos into them`() {
        val other = YouTubeAccount(name = "Other", channelId = "UCother", privateLists = lists)
        assertTrue(other.cannotRead("PLprivate")!!.contains("another account"))
        assertTrue(other.cannotRead("LL")!!.contains("another account"))
    }

    @Test
    fun `Public and Unlisted playlists never need the account`() {
        for (account in listOf(YouTubeAccount(), owner, owner.copy(signInAgain = true))) assertNull(account.cannotRead("PLpublic"))
        assertFalse(owner.isPrivate("PLpublic"))
    }

    @Test
    fun `which playlists are Private is saved as text`() {
        assertEquals(lists, YouTubeAccount.listsFromText(YouTubeAccount.listsToText(lists)))
        assertEquals(emptyMap<String, String>(), YouTubeAccount.listsFromText(null))
        assertEquals(emptyMap<String, String>(), YouTubeAccount.listsFromText(""))
        assertEquals(mapOf("PLa" to "UCb"), YouTubeAccount.listsFromText("PLa=UCb,broken,=UCc,PLd="))
    }

    @Test
    fun `sign-in problems from Google's codes`() {
        assertEquals(SignInProblem.NOT_SET_UP, SignInProblem.of(10, "10: "))
        assertEquals(SignInProblem.NOT_SET_UP, SignInProblem.of(16, "16: [28444] Developer console is not set up correctly."))
        assertEquals(SignInProblem.CANCELLED, SignInProblem.of(16, "16: User canceled"))
        assertEquals(SignInProblem.OFFLINE, SignInProblem.of(7, null))
        assertEquals(SignInProblem.PLAY_SERVICES, SignInProblem.of(2, null))
        assertEquals(SignInProblem.OTHER, SignInProblem.of(8, "8: [28404] "))
    }

    @Test
    fun `refusals of the account`() {
        val expired = """{"error":{"code":401,"message":"Request had invalid authentication credentials","errors":[{"reason":"authError"}]}}"""
        assertEquals(Reply.SignIn, YouTubeText.refusal(401, expired, account = true))
        val scope = """{"error":{"code":403,"errors":[{"reason":"insufficientPermissions"}],"status":"PERMISSION_DENIED"}}"""
        assertEquals(Reply.SignIn, YouTubeText.refusal(403, scope, account = true))
        val noChannel = """{"error":{"code":401,"errors":[{"reason":"youtubeSignupRequired"}]}}"""
        assertEquals(Reply.NotFound, YouTubeText.refusal(401, noChannel, account = true))
        val off = """{"error":{"code":403,"errors":[{"reason":"accessNotConfigured"}],"details":[{"reason":"SERVICE_DISABLED"}]}}"""
        assertEquals(Reply.Refused(KeyProblem.NOT_ENABLED, account = true), YouTubeText.refusal(403, off, account = true))
    }

    @Test
    fun `refusals of a playlist read with the key stay as they were`() {
        val private = """{"error":{"code":403,"errors":[{"reason":"playlistItemsNotAccessible"}]}}"""
        assertEquals(Reply.NotFound, YouTubeText.refusal(403, private, account = false))
        assertEquals(Reply.NotFound, YouTubeText.refusal(404, """{"error":{"code":404}}""", account = false))
        val quota = """{"error":{"code":403,"errors":[{"reason":"quotaExceeded"}]}}"""
        assertEquals(Reply.Refused(KeyProblem.USED_UP), YouTubeText.refusal(403, quota, account = false))
        val badKey = """{"error":{"code":400,"message":"API key not valid. Please pass a valid API key."}}"""
        assertEquals(Reply.Refused(KeyProblem.BAD_KEY), YouTubeText.refusal(400, badKey, account = false))
    }
}

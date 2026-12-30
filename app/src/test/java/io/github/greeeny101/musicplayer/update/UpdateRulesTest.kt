package io.github.greeeny101.musicplayer.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

class UpdateRulesTest {
    private val zone = ZoneId.of("Atlantic/Canary")
    private fun at(time: String) = Instant.parse("2027-01-10T${time}Z").toEpochMilli() // winter: the same as UTC
    private val minute = 60_000L

    private fun may(
        time: String,
        playing: Boolean = false,
        stoppedMin: Long? = 31,
        untouchedMin: Long = 6,
        triedMin: Long? = null,
    ): Boolean {
        val now = at(time)
        return UpdateRules.mayInstall(now, zone, playing, stoppedMin?.let { now - it * minute }, untouchedMin * minute, triedMin?.let { now - it * minute })
    }

    @Test
    fun `only from 4 in the morning until noon`() {
        assertFalse(may("03:59:59"))
        assertTrue(may("04:00:00"))
        assertTrue(may("11:59:59"))
        assertFalse(may("12:00:00"))
        assertFalse(may("23:00:00"))
    }

    @Test
    fun `the window goes by the tablet's own clock`() {
        val summer = Instant.parse("2027-07-10T03:30:00Z").toEpochMilli() // 04:30 there
        assertTrue(UpdateRules.inWindow(summer, zone))
        assertFalse(UpdateRules.inWindow(summer, ZoneId.of("UTC")))
    }

    @Test
    fun `not while music plays, nor until it has been stopped for half an hour`() {
        assertFalse(may("05:00:00", playing = true))
        assertFalse(may("05:00:00", stoppedMin = 0))
        assertFalse(may("05:00:00", stoppedMin = 29))
        assertTrue(may("05:00:00", stoppedMin = 30))
        assertTrue(may("05:00:00", stoppedMin = null))
    }

    @Test
    fun `looks by itself only while Android lets the app on the internet`() {
        assertTrue(UpdateRules.hasInternet(screenOn = true, onScreen = true, playing = false))
        assertFalse(UpdateRules.hasInternet(screenOn = false, onScreen = true, playing = false))
        assertFalse(UpdateRules.hasInternet(screenOn = true, onScreen = false, playing = false))
        assertTrue(UpdateRules.hasInternet(screenOn = false, onScreen = false, playing = true))
    }

    @Test
    fun `not while somebody is using the app`() {
        assertFalse(may("10:00:00", untouchedMin = 4))
        assertTrue(may("10:00:00", untouchedMin = 5))
    }

    @Test
    fun `one that didn't go on is tried again the next day`() {
        assertFalse(may("10:00:00", triedMin = 60))
        assertTrue(may("10:00:00", triedMin = 20 * 60))
    }

    @Test
    fun `a clock put back doesn't stop updates`() {
        assertTrue(may("05:00:00", stoppedMin = -600))
        assertTrue(may("05:00:00", triedMin = -600))
    }

    @Test
    fun `the sign shows after two days, or at once when Android needs a tap`() {
        val now = at("15:00:00")
        assertFalse(UpdateRules.signDue(null, needsTap = true, now))
        assertFalse(UpdateRules.signDue(now - 47 * 60 * minute, needsTap = false, now))
        assertTrue(UpdateRules.signDue(now - 48 * 60 * minute, needsTap = false, now))
        assertTrue(UpdateRules.signDue(now, needsTap = true, now))
    }

    private val info = UpdateInfo(29, "0.9.1-beta", "v0.9.1-beta", "MusicPlayer-0.9.1-beta.apk", 7_000_000, "a".repeat(64))

    @Test
    fun `a version's description has to be safe to use`() {
        assertTrue(info.isUsable)
        assertFalse(info.copy(tag = "../../other").isUsable)
        assertFalse(info.copy(apk = "a/b.apk").isUsable)
        assertFalse(info.copy(apk = "").isUsable)
        assertFalse(info.copy(sha256 = "abc").isUsable)
        assertFalse(info.copy(size = 0).isUsable)
        assertFalse(info.copy(versionCode = 0).isUsable)
    }

    @Test
    fun `Settings says what happens next`() {
        assertEquals("Up to date, as far as this tablet knows.", UpdateStatus().text)
        assertEquals("The last look for a new version didn't work.", UpdateStatus(problem = "No answer").text)
        assertEquals(
            "0.9.1-beta is ready. It goes on by itself between 4:00 and 12:00, once the music has been stopped for 30 minutes.",
            UpdateStatus(ready = info).text,
        )
        assertTrue("Android doesn't let" in UpdateStatus(ready = info, mayInstall = false).text)
    }

    @Test
    fun `a crash report has the errors and places, never the messages`() {
        val text = CrashText.of(IllegalStateException("Someone's playlist", java.io.IOException("https://secret.example")))
        assertTrue(text.startsWith("java.lang.IllegalStateException\n  at "))
        assertTrue("Caused by: java.io.IOException" in text)
        assertFalse("Someone" in text)
        assertFalse("secret" in text)
        assertTrue(CrashText.of(StackOverflowError()).length <= 20_000)
    }

    @Test
    fun `the rescue screen names what started it`() {
        val trace = "java.lang.RuntimeException\n  at android.app.Main(Main.java:1)\nCaused by: java.lang.IllegalStateException\n  at our.App.onCreate(App.kt:69)\n  at x\n"
        assertEquals("java.lang.IllegalStateException at our.App.onCreate(App.kt:69)", CrashText.short(trace))
        assertEquals("", CrashText.short(""))
    }

    @Test
    fun `at any hour when the tablet was only just turned on, before the music starts`() {
        val now = at("12:05:00")
        assertTrue(UpdateRules.mayInstallAtStart(now, playing = false, tabletOnMs = minute, triedAt = null))
        assertFalse(UpdateRules.mayInstallAtStart(now, playing = true, tabletOnMs = minute, triedAt = null))
        assertFalse(UpdateRules.mayInstallAtStart(now, playing = false, tabletOnMs = 10 * minute, triedAt = null))
        assertFalse(UpdateRules.mayInstallAtStart(now, playing = false, tabletOnMs = minute, triedAt = now - 60 * minute))
    }
}

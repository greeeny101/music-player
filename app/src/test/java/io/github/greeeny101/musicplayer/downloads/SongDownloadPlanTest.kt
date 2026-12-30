package io.github.greeeny101.musicplayer.downloads

import io.github.greeeny101.musicplayer.downloads.SongDownloadPlan.Copy
import io.github.greeeny101.musicplayer.downloads.SongDownloadPlan.Known
import io.github.greeeny101.musicplayer.downloads.SongDownloadPlan.Manifest
import io.github.greeeny101.musicplayer.downloads.SongDownloadPlan.OnTablet
import io.github.greeeny101.musicplayer.downloads.SongDownloadPlan.Outcome
import io.github.greeeny101.musicplayer.downloads.SongDownloadPlan.Replaced
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SongDownloadPlanTest {

    private fun copy(path: String, size: Long = 100, updated: Long = 1_000, sha: String = "sha-$path", own: List<String> = emptyList()) =
        Copy(path.hashCode().toLong(), path, size, sha, updated, own)

    private fun file(path: String, size: Long = 100, modified: Long = 1_000, mine: Boolean = false, toDelete: Boolean = false) =
        OnTablet(path.hashCode().toLong(), path, size, modified, mine, toDelete)

    private fun plan(
        files: List<Copy>,
        tablet: List<OnTablet> = emptyList(),
        replaced: List<Replaced> = emptyList(),
        known: List<Known> = emptyList(),
        own: Set<String> = emptySet(),
        removed: (Copy) -> Boolean = { false },
    ) = SongDownloadPlan.plan(Manifest(files, replaced), tablet, known, own, removed)

    private fun SongDownloadPlan.Result.paths() = get.map { it.path }

    @Test
    fun `only what the tablet hasn't got, the newest first`() {
        val r = plan(listOf(copy("A/a.mp3"), copy("B/b.mp3", updated = 5), copy("C/c.mp3", updated = 9)), listOf(file("A/a.mp3")))
        assertEquals(listOf("C/c.mp3", "B/b.mp3"), r.paths())
        assertEquals(0, r.changed)
    }

    @Test
    fun `a folder spelled with other capitals or accents is the same`() {
        val r = plan(listOf(copy("A-Ha/x.mp3"), copy("Beyonc\u00e9/y.mp3")), listOf(file("A-ha/x.mp3"), file("Beyonce\u0301/y.mp3")))
        assertTrue(r.get.isEmpty())
    }

    @Test
    fun `a changed copy waits for the cable when it came by cable, and is fetched when it's the app's own`() {
        val files = listOf(copy("A/a.mp3", size = 120), copy("B/b.mp3", updated = 2_000))
        assertEquals(2, plan(files, listOf(file("A/a.mp3"), file("B/b.mp3"))).changed)
        val mine = plan(files, listOf(file("A/a.mp3", mine = true), file("B/b.mp3", mine = true)))
        assertEquals(setOf("A/a.mp3", "B/b.mp3"), mine.paths().toSet())
        assertEquals(0, mine.changed)
    }

    @Test
    fun `an own download without the server's date isn't fetched again until it changes`() {
        val tablet = listOf(file("A/a.mp3", modified = 99_999, mine = true))
        val known = listOf(Known("A/a.mp3", "one", Outcome.SAVED))
        assertTrue(plan(listOf(copy("A/a.mp3", sha = "one")), tablet, known = known).get.isEmpty())
        assertEquals(1, plan(listOf(copy("A/a.mp3", sha = "two")), tablet, known = known).get.size)
    }

    @Test
    fun `a song staff have their own file of isn't fetched`() {
        assertTrue(plan(listOf(copy("A/a.mp3", own = listOf("f1", "f2"))), own = setOf("f2")).get.isEmpty())
        assertEquals(1, plan(listOf(copy("A/a.mp3", own = listOf("f1"))), own = setOf("f2")).get.size)
    }

    @Test
    fun `removed songs and ones Android refused stay away, until they change`() {
        assertTrue(plan(listOf(copy("A/a.mp3")), removed = { true }).get.isEmpty())
        val known = listOf(Known("A/a.mp3", "one", Outcome.REFUSED))
        assertTrue(plan(listOf(copy("A/a.mp3", sha = "one")), known = known).get.isEmpty())
        assertEquals(1, plan(listOf(copy("A/a.mp3", sha = "two")), known = known).get.size)
        // Put back since: it was only thrown away for being removed.
        assertEquals(1, plan(listOf(copy("A/a.mp3", sha = "one")), known = listOf(Known("A/a.mp3", "one", Outcome.REMOVED))).get.size)
    }

    @Test
    fun `an old copy makes way only once the new one is there and whole`() {
        val files = listOf(copy("A/new.mp3"))
        val replaced = listOf(Replaced("A/old.mp3", "A/new.mp3"))
        assertTrue(plan(files, listOf(file("A/old.mp3")), replaced).replace.isEmpty())
        assertTrue(plan(files, listOf(file("A/old.mp3"), file("A/new.mp3", size = 7)), replaced).replace.isEmpty())
        val r = plan(files, listOf(file("A/old.mp3"), file("A/new.mp3")), replaced)
        assertEquals("A/old.mp3" to "A/new.mp3", r.replace.single().let { it.first.path to it.second.path })
        // Done already.
        assertTrue(plan(files, listOf(file("A/old.mp3", toDelete = true), file("A/new.mp3")), replaced).replace.isEmpty())
    }

    @Test
    fun `a path that's a current copy too is never put on the To delete list`() {
        val r = plan(listOf(copy("A/a.mp3"), copy("A/b.mp3")), listOf(file("A/a.mp3"), file("A/b.mp3")), listOf(Replaced("A/a.mp3", "A/b.mp3")))
        assertTrue(r.replace.isEmpty())
    }

    @Test
    fun `an old copy comes back when it's listed again or its new one has gone`() {
        val old = file("A/old.mp3", toDelete = true)
        assertEquals(listOf(old), plan(listOf(copy("A/old.mp3")), listOf(old)).restore)
        assertEquals(listOf(old), plan(listOf(copy("A/new.mp3")), listOf(old), listOf(Replaced("A/old.mp3", "A/new.mp3"))).restore)
        assertTrue(plan(emptyList(), listOf(old)).restore.isEmpty())
    }

    @Test
    fun `paths that lead out of the folder are left alone`() {
        for (bad in listOf("../a.mp3", "/a.mp3", "A//a.mp3", "A/../../a.mp3", "A/a.apk", "A\\a.mp3", "A/a\n.mp3", "")) {
            assertFalse(bad, SongDownloadPlan.isPlainPath(bad))
        }
        assertTrue(SongDownloadPlan.isPlainPath("a-ha/a-ha - Hunting High and Low/01 - Take On Me.mp3"))
    }

    @Test
    fun `names from a path`() {
        assertEquals("ABBA" to "Waterloo", SongDownloadPlan.namesFrom("ABBA/ABBA - Gold/01 - Waterloo.mp3"))
        assertEquals("Prince" to "1999", SongDownloadPlan.namesFrom("Prince/Prince - 1999/1-01 - 1999.mp3"))
        assertEquals("Nena" to "99 Luftballons", SongDownloadPlan.namesFrom("Nena/Singles/99 Luftballons.mp3"))
    }

    @Test
    fun `five songs the first day, a hundred from the next`() {
        assertEquals(5, SongDownloadPlan.allowance(today = 10, firstDay = null, countedDay = null, count = 0))
        assertEquals(2, SongDownloadPlan.allowance(today = 10, firstDay = 10, countedDay = 10, count = 3))
        assertEquals(0, SongDownloadPlan.allowance(today = 10, firstDay = 10, countedDay = 10, count = 5))
        assertEquals(100, SongDownloadPlan.allowance(today = 11, firstDay = 10, countedDay = 10, count = 5))
        assertEquals(0, SongDownloadPlan.allowance(today = 11, firstDay = 10, countedDay = 11, count = 100))
    }
}

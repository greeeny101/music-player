package io.github.greeeny101.musicplayer.prototype

import io.github.greeeny101.musicplayer.model.Decade
import io.github.greeeny101.musicplayer.model.MixPreset
import io.github.greeeny101.musicplayer.model.MixSettings
import io.github.greeeny101.musicplayer.model.Playlist
import io.github.greeeny101.musicplayer.model.Track
import io.github.greeeny101.musicplayer.model.YouTubeResult

/**
 * Made-up library for the clickable prototype (phase 1).
 * Replaced by the real MediaStore scan in phase 2.
 */
object FakeData {

    private fun song(
        title: String,
        artist: String,
        album: String?,
        year: Int?,
        genre: String?,
        sec: Int,
        folder: String = "/Music/$artist",
    ) = Track(id = "", title = title, artist = artist, album = album, year = year, genre = genre, durationSec = sec, folder = folder)

    val songs: List<Track> = listOf(
        song("Dancing Queen", "ABBA", "Arrival", 1976, "Disco", 231),
        song("Africa", "Toto", "Toto IV", 1982, "Rock", 295),
        song("Faith", "George Michael", "Faith", 1987, "Pop", 194),
        song("Kids", "Robbie Williams & Kylie Minogue", "Sing When You're Winning", 2000, "Pop", 263),
        song("September", "Earth, Wind & Fire", "The Best of Vol. 1", 1978, "Disco", 215),
        song("Mr. Brightside", "The Killers", "Hot Fuss", null, null, 222),
        song("Somebody Told Me", "The Killers", "Hot Fuss", null, null, 197),
        song("All These Things That I've Done", "The Killers", "Hot Fuss", null, null, 301),
        song("Don't Stop Me Now", "Queen", "Jazz", 1978, "Rock", 209),
        song("Bohemian Rhapsody", "Queen", "A Night at the Opera", 1975, "Rock", 355),
        song("Billie Jean", "Michael Jackson", "Thriller", 1982, "Pop", 294),
        song("Sweet Caroline", "Neil Diamond", "Brother Love's Travelling Salvation Show", 1969, "Pop", 203),
        song("Brown Eyed Girl", "Van Morrison", "Blowin' Your Mind!", 1967, "Rock", 183),
        song("Hey Jude", "The Beatles", "Hey Jude", 1968, "Rock", 431),
        song("Good Vibrations", "The Beach Boys", "Smiley Smile", 1966, "Pop", 216),
        song("Johnny B. Goode", "Chuck Berry", "Chuck Berry Is on Top", 1958, "Rock", 161),
        song("Jailhouse Rock", "Elvis Presley", "Jailhouse Rock", 1957, "Rock", 147),
        song("I Will Survive", "Gloria Gaynor", "Love Tracks", 1978, "Disco", 198),
        song("Stayin' Alive", "Bee Gees", "Saturday Night Fever", 1977, "Disco", 285),
        song("Livin' on a Prayer", "Bon Jovi", "Slippery When Wet", 1986, "Rock", 249),
        song("Sweet Child o' Mine", "Guns N' Roses", "Appetite for Destruction", 1987, "Rock", 356),
        song("Take On Me", "a-ha", "Hunting High and Low", 1985, "Pop", 225),
        song("Don't You (Forget About Me)", "Simple Minds", "The Breakfast Club", 1985, "Pop", 263),
        song("Wonderwall", "Oasis", "(What's the Story) Morning Glory?", 1995, "Rock", 258),
        song("Common People", "Pulp", "Different Class", 1995, "Rock", 350),
        song("Wannabe", "Spice Girls", "Spice", 1996, "Pop", 173),
        song("Angels", "Robbie Williams", "Life thru a Lens", 1997, "Pop", 264),
        song("Hey Ya!", "OutKast", "Speakerboxxx/The Love Below", 2003, "Hip-Hop", 235),
        song("Crazy in Love", "Beyoncé", "Dangerously in Love", 2003, "R&B", 236),
        song("Valerie", "Mark Ronson & Amy Winehouse", "Version", 2007, "Soul", 219),
        song("Murder on the Dancefloor", "Sophie Ellis-Bextor", "Read My Lips", 2001, "Pop", 230),
        song("Lose Yourself", "Eminem", "8 Mile", 2002, "Hip-Hop", 326),
        song("In da Club", "50 Cent", "Get Rich or Die Tryin'", 2003, "Hip-Hop", 193),
        song("Rolling in the Deep", "Adele", "21", 2010, "Soul", 228),
        song("Uptown Funk", "Mark Ronson & Bruno Mars", "Uptown Special", 2014, "Funk", 270),
        song("Shut Up and Dance", "Walk the Moon", "Talking Is Hard", 2014, "Pop", 199),
        song("Blinding Lights", "The Weeknd", "After Hours", 2019, "Pop", 200),
        song("Levitating", "Dua Lipa", "Future Nostalgia", 2020, "Pop", 203),
        song("As It Was", "Harry Styles", "Harry's House", 2022, "Pop", 167),
        song("Superstition", "Stevie Wonder", "Talking Book", 1972, "Soul", 245),
        song("Respect", "Aretha Franklin", "I Never Loved a Man the Way I Love You", 1967, "Soul", 147),
        song("Mustang Sally", "Wilson Pickett", "The Wicked Pickett", 1966, "Soul", 184),
        song("Hotel California", "Eagles", "Hotel California", 1976, "Rock", 391),
        song("Rocket Man", "Elton John", "Honky Château", 1972, "Pop", 281),
        song("Heart of Glass", "Blondie", "Parallel Lines", 1978, "Pop", 254),
        song("Brass in Pocket", "The Pretenders", "Pretenders", 1979, "Rock", 186),
        song("Video Killed the Radio Star", "The Buggles", "The Age of Plastic", 1979, "Pop", 253),
        song("Teenage Kicks", "The Undertones", "The Undertones", 1978, "Punk", 150),
        song("Never Gonna Give You Up", "Rick Astley", "Whenever You Need Somebody", 1987, "Pop", 213),
        song("Walking on Sunshine", "Katrina and the Waves", "Walking on Sunshine", 1985, "Pop", 239),
        // Untidy files, to show the "Fix song info" screen.
        song("Come On Eileen", "Dexys Midnight Runners", null, null, null, 287, folder = "/Music/Party"),
        song("Tainted Love", "Soft Cell", null, null, null, 160, folder = "/Music/Party"),
        song("Love Shack", "The B-52's", null, null, null, 321, folder = "/Music/Party"),
        song("Mambo No. 5", "Lou Bega", null, null, null, 219, folder = "/Music/Party"),
        song("Y.M.C.A.", "Village People", null, null, null, 287, folder = "/Music/Party"),
        song("Hi Ho Silver Lining", "Jeff Beck", null, null, null, 222, folder = "/Music/Party"),
        song("Rock DJ", "Robbie Williams", null, null, "Pop", 258),
        song("Golden Brown", "The Stranglers", null, null, null, 210),
    ).mapIndexed { i, t -> t.copy(id = "s$i") }

    private fun idsWhere(limit: Int, predicate: (Track) -> Boolean) =
        songs.filter(predicate).take(limit).map { it.id }

    val playlists: List<Playlist> = listOf(
        Playlist(
            id = "p1",
            name = "Friday night",
            trackIds = idsWhere(24) {
                it.decade in setOf(Decade.EIGHTIES, Decade.NINETIES, Decade.TWO_THOUSANDS, Decade.TWENTY_TENS)
            },
            youTubeCount = 3,
        ),
        Playlist(
            id = "p2",
            name = "Sunday afternoon",
            trackIds = idsWhere(16) { it.decade in setOf(Decade.SIXTIES, Decade.SEVENTIES) },
        ),
        Playlist(
            id = "p3",
            name = "Soul & Motown",
            trackIds = idsWhere(10) { it.effectiveGenre == "Soul" || it.effectiveGenre == "Funk" },
        ),
        Playlist(
            id = "p4",
            name = "Party classics",
            trackIds = songs.filterIndexed { i, _ -> i % 7 == 3 }.map { it.id },
            receivedFrom = "Bar tablet 2",
            receivedOn = "17 Dec",
        ),
    )

    private fun faders(vararg values: Int): Map<Decade, Int> = Decade.entries.zip(values.toList()).toMap()

    val presets: List<MixPreset> = listOf(
        MixPreset("Afternoon 50+", MixSettings(faders(70, 90, 80, 40, 20, 10, 0, 30), setOf("Hip-Hop"))),
        MixPreset("Friday night", MixSettings(faders(30, 60, 90, 80, 60, 40, 20, 50), emptySet())),
        MixPreset("Everything equal", MixSettings(faders(50, 50, 50, 50, 50, 50, 50, 50), emptySet())),
    )

    val otherDevices = listOf("Bar tablet 2", "Office tablet")

    /** Pretend search results built from whatever was typed. */
    fun youTubeResults(query: String): List<YouTubeResult> {
        val q = query.trim().replaceFirstChar { it.uppercase() }
        val salt = q.hashCode().toString()
        return listOf(
            YouTubeResult("a$salt", "$q (Official Video)", "Official Artist Channel", 227),
            YouTubeResult("b$salt", "$q (Lyrics)", "Lyric Vault", 223),
            YouTubeResult("c$salt", "$q – Live at Wembley", "Concert Archive", 252),
            YouTubeResult("d$salt", "$q (Remastered)", "Classic Hits", 230),
            YouTubeResult("e$salt", "$q – Extended Mix", "Club Classics", 341),
        )
    }
}

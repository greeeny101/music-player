package io.github.greeeny101.musicplayer.playlists

import io.github.greeeny101.musicplayer.model.YouTubeVideo
import io.github.greeeny101.musicplayer.playlists.PlaylistFiles.Kind
import io.github.greeeny101.musicplayer.playlists.PlaylistFiles.Song
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaylistFilesTest {

    // ------------------------------------------------------------------ M3U

    @Test
    fun `m3u with YouTube links, start and stop times and years, as the owner's combiner writes it`() {
        val text = """
            #EXTM3U
            #PLAYLIST:Combined Playlist
            #EXTINF:229,a-ha - Take on Me (1984)
            #EXTALBUMARTURL:https://i.ytimg.com/vi/vbK7SmzjK8g/hqdefault.jpg
            #EXTVLCOPT:start-time=0
            #EXTVLCOPT:stop-time=229
            https://www.youtube.com/watch?v=vbK7SmzjK8g
            #EXTINF:293,Michael Jackson - Billie Jean (1982)
            #EXTVLCOPT:start-time=229
            #EXTVLCOPT:stop-time=522
            https://www.youtube.com/watch?v=vbK7SmzjK8g
        """.trimIndent()
        val list = PlaylistFiles.read("Combined_Playlist.m3u", text).single()
        assertEquals("Combined Playlist", list.name)
        assertEquals(
            listOf(
                Song("Take on Me", "a-ha", video = YouTubeVideo("vbK7SmzjK8g", 0, 229), year = 1984),
                Song("Billie Jean", "Michael Jackson", video = YouTubeVideo("vbK7SmzjK8g", 229, 522), year = 1982),
            ),
            list.songs,
        )
    }

    @Test
    fun `m3u files in any style of path, with and without titles`() {
        val text = "\uFEFF#EXTM3U\r\n" +
            "#EXTINF:200,Bananarama - Venus\r\n" +
            "file:///storage/emulated/0/Music/80s/Bananarama%20-%20Venus.mp3\r\n" +
            "C:\\Users\\Me\\Music\\06 - Kajagoogoo - Too Shy.mp3\r\n" +
            "../Rock/AC+DC - Thunderstruck.mp3\r\n" +
            "http://radio.example.com/stream\r\n"
        val songs = PlaylistFiles.read("Friday night.m3u8", text).single().songs
        assertEquals(
            listOf(
                Song("Venus", "Bananarama", path = "/storage/emulated/0/Music/80s/Bananarama - Venus.mp3"),
                Song("Too Shy", "Kajagoogoo", path = "C:/Users/Me/Music/06 - Kajagoogoo - Too Shy.mp3"),
                Song("Thunderstruck", "AC+DC", path = "../Rock/AC+DC - Thunderstruck.mp3"),
            ),
            songs,
        )
    }

    @Test
    fun `a playlist with no name inside is named after the file`() {
        assertEquals("Friday night", PlaylistFiles.read("Friday night.m3u", "/Music/a.mp3").single().name)
    }

    @Test
    fun `an artist with numbers in the name keeps them`() {
        val songs = PlaylistFiles.read("x.m3u", "#EXTINF:1,911 - Bodyshakin'\n/Music/911.mp3").single().songs
        assertEquals(Song("Bodyshakin'", "911", path = "/Music/911.mp3"), songs.single())
    }

    // ------------------------------------------------------------------ XSPF

    @Test
    fun `xspf with creator, year and vlc options`() {
        val text = """
            <?xml version="1.0" encoding="UTF-8"?>
            <playlist xmlns="http://xspf.org/ns/0/" xmlns:vlc="http://www.videolan.org/vlc/playlist/ns/0/" version="1">
              <title>Combined Playlist</title>
              <trackList>
                <track>
                  <location>https://www.youtube.com/watch?v=vbK7SmzjK8g</location>
                  <title>Michael Jackson - Billie Jean</title>
                  <creator>Michael Jackson</creator>
                  <annotation>1982</annotation>
                  <extension application="http://www.videolan.org/vlc/playlist/0">
                    <vlc:id>1</vlc:id>
                    <vlc:option>start-time=229</vlc:option>
                    <vlc:option>stop-time=522</vlc:option>
                  </extension>
                </track>
                <track>
                  <location>file:///sdcard/Music/Toto%20-%20Africa.mp3</location>
                </track>
                <track>
                  <location>/sdcard/Music/x.mp3</location>
                  <title>Rock &amp; Roll</title>
                  <creator>Led Zeppelin</creator>
                </track>
              </trackList>
            </playlist>
        """.trimIndent()
        val list = PlaylistFiles.read("Combined_Playlist.xspf", text).single()
        assertEquals("Combined Playlist", list.name)
        assertEquals(
            listOf(
                Song("Billie Jean", "Michael Jackson", video = YouTubeVideo("vbK7SmzjK8g", 229, 522), year = 1982),
                Song("Africa", "Toto", path = "/sdcard/Music/Toto - Africa.mp3"),
                Song("Rock & Roll", "Led Zeppelin", path = "/sdcard/Music/x.mp3"),
            ),
            list.songs,
        )
    }

    // ------------------------------------------------------------------ CSV

    private val tuneMyMusic = """
        Track name,Artist name,Album,Playlist name,Type,ISRC,Amazon - id
        "Immigration [Explicit]","Someone","An Album","Library Songs","Favorite","X1","B1"
        "Foundation","Ten City","Foundation","Library Albums","Album","","B2"
        "P!nk","","","Library Artists","Artist","","B3"
        "Oh, Pretty Woman","Roy Orbison","The Ultimate Collection","Friday Mix","Playlist","US1","B4"
        "Barbarism Begins at Home (7"" Version) [2008 Remaster]","The Smiths","The Sound","Friday Mix","Playlist","GB1","B5"
        "Second","Someone","","Other list","Playlist","","B6"
    """.trimIndent()

    @Test
    fun `csv keeps only real playlists, in the file's order`() {
        val lists = PlaylistFiles.read("My Amazon Music Library.csv", tuneMyMusic)
        assertEquals(listOf("Friday Mix", "Other list"), lists.map { it.name })
        assertEquals(
            listOf(
                Song("Oh, Pretty Woman", "Roy Orbison"),
                Song("Barbarism Begins at Home (7\" Version) [2008 Remaster]", "The Smiths"),
            ),
            lists.first().songs,
        )
    }

    @Test
    fun `csv with a byte-order mark and Windows line ends`() {
        val text = "\uFEFF" + tuneMyMusic.replace("\n", "\r\n")
        assertEquals(listOf("Friday Mix", "Other list"), PlaylistFiles.read("lib.csv", text).map { it.name })
    }

    @Test
    fun `csv fields may hold line breaks`() {
        assertEquals(listOf(listOf("a", "b\nc"), listOf("d", "")), PlaylistFiles.csvRows("a,\"b\nc\"\nd,\n"))
    }

    @Test
    fun `a csv with no playlist column is one playlist named after the file`() {
        val lists = PlaylistFiles.read("Party.csv", "Title,Artist\nVenus,Bananarama\n")
        assertEquals(listOf(PlaylistFiles.Imported("Party", listOf(Song("Venus", "Bananarama")))), lists)
    }

    // ------------------------------------------------------------------ text

    @Test
    fun `text lines are artist - title, either way round`() {
        val songs = PlaylistFiles.read("List.txt", "# my list\n1. Toto - Africa\n\nJust A Title\n").single().songs
        assertEquals(listOf(Song("Africa", "Toto", eitherWay = true), Song("Just A Title")), songs)
    }

    // ------------------------------------------------------------------ kinds

    @Test
    fun `the kind comes from the name, or from what's inside`() {
        assertEquals(Kind.M3U, PlaylistFiles.kindOf("a.M3U8", ""))
        assertEquals(Kind.XSPF, PlaylistFiles.kindOf("download", "<?xml version=\"1.0\"?><playlist/>"))
        assertEquals(Kind.M3U, PlaylistFiles.kindOf("download", "#EXTM3U\n"))
        assertEquals(Kind.CSV, PlaylistFiles.kindOf("download", "Track name,Artist name\n"))
        assertEquals(Kind.GUESSED_TEXT, PlaylistFiles.kindOf("download", "Toto - Africa\n"))
        assertEquals(Kind.TEXT, PlaylistFiles.kindOf("list.txt", "Just a title\n"))
    }

    @Test
    fun `the song list is refused, pointing to Fix song info`() {
        val json = "{\n  \"songs\": [\n    {\n      \"artist\": \"a-ha\",\n      \"song\": \"Take on Me\"\n    }\n  ]\n}\n"
        assertEquals(Kind.SONG_LIST, PlaylistFiles.kindOf("song-list-2026-12-21.json", json))
        assertEquals(Kind.SONG_LIST, PlaylistFiles.kindOf("download", json))
        val e = assertThrows(PlaylistFiles.NotAPlaylist::class.java) { PlaylistFiles.read("playlist.json", json) }
        assertTrue(e.message!!.contains("Import song info"))
    }

    @Test
    fun `an unknown file is read as songs only when most lines are Artist - Title`() {
        val songs = PlaylistFiles.read("songs.list", "Toto - Africa\nA-ha - Take on Me\nJust a title\n").single().songs
        assertEquals(3, songs.size)
        assertThrows(PlaylistFiles.NotAPlaylist::class.java) {
            PlaylistFiles.read("notes.md", "# Shopping\nmilk\neggs\nbread - wholemeal\ncheese\n")
        }
        // A .txt is read as asked, titles only or not.
        assertEquals(2, PlaylistFiles.read("titles.txt", "Africa\nTake on Me\n").single().songs.size)
    }

    @Test
    fun `a music file or picture picked by mistake is refused`() {
        val mp3 = "ID3\u0004\u0000\u0000\u0000\u0000\u0000#TSSE\u0000\u0000\u0000\u000f"
        assertEquals(Kind.NOT_TEXT, PlaylistFiles.kindOf("song.mp3", mp3))
        assertThrows(PlaylistFiles.NotAPlaylist::class.java) { PlaylistFiles.read("song.mp3", mp3) }
        assertThrows(PlaylistFiles.NotAPlaylist::class.java) { PlaylistFiles.read("photo.jpg", "\uFFFD\uFFFD\uFFFDJFIF\uFFFD\uFFFD") }
    }

    @Test
    fun `an empty file has no playlists`() {
        assertTrue(PlaylistFiles.read("x.m3u", "#EXTM3U\n").isEmpty())
    }
}

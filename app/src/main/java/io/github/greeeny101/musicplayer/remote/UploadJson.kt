package io.github.greeeny101.musicplayer.remote

import io.github.greeeny101.musicplayer.upload.UploadMatch
import io.github.greeeny101.musicplayer.upload.Uploads
import org.json.JSONArray
import org.json.JSONObject

/** Upload songs (phase 7) as the phone's page (`assets/phone/upload.js`) and the tablet write it to each other. */
internal object UploadJson {

    /** The phone's songs: `{"songs": [{"p": path, "b": bytes, "t": title, "a": artist, "s": seconds, "id": song list id}]}`. */
    fun songs(body: JSONObject): List<UploadMatch.Song>? {
        val list = body.optJSONArray("songs") ?: return null
        return (0 until list.length()).map { i ->
            val song = list.optJSONObject(i) ?: return null
            UploadMatch.Song(
                path = song.text("p") ?: return null,
                sizeBytes = song.optLong("b", -1).takeIf { it > 0 } ?: return null,
                title = song.text("t"),
                artist = song.text("a"),
                seconds = song.optInt("s", 0).takeIf { it > 0 },
                listId = song.text("id")?.takeIf { id -> id.none { it.isWhitespace() } },
            )
        }
    }

    /** The songs ticked, by their place in the list. */
    fun ticked(body: JSONObject): Set<Int> {
        val list = body.optJSONArray("songs") ?: return emptySet()
        return (0 until list.length()).mapNotNullTo(HashSet()) { i -> list.optInt(i, -1).takeIf { it >= 0 } }
    }

    fun target(body: JSONObject): Uploads.Target? = when (body.optString("where")) {
        "library" -> Uploads.Target.Library
        "name" -> Uploads.Target.Named(body.text("name").orEmpty(), body.optBoolean("keepOut"))
        "playlist" -> body.text("id")?.let { Uploads.Target.Existing(it) }
        "resume" -> body.text("id")?.let { Uploads.Target.Resume(it, body.text("name") ?: "From a phone", body.optBoolean("keepOut")) }
        else -> null
    }

    fun checked(c: Uploads.Checked): JSONObject {
        val songs = c.answers.mapIndexed { i, answer ->
            val json = JSONObject()
                .put("kind", answer.kind.name.lowercase())
                .put("title", answer.title)
                .put("artist", answer.artist ?: JSONObject.NULL)
            answer.longerBy?.let { json.put("longerBy", it) }
            c.removed[i]?.let { json.put("removed", it) }
            if (i in c.unticked) json.put("off", true)
            json
        }
        return JSONObject()
            .put("token", c.token)
            .put("songs", JSONArray(songs))
            .put("unfinished", c.unfinished?.let(::playlist) ?: JSONObject.NULL)
            .put("room", c.room)
            .put("playlists", JSONArray(c.playlists.map(::playlist)))
    }

    fun started(s: Uploads.Started): JSONObject = when (s) {
        is Uploads.Started.Ready -> JSONObject().put("kind", "ready").put("id", s.playlistId ?: JSONObject.NULL).put("name", s.name ?: JSONObject.NULL)
        is Uploads.Started.Clash ->
            JSONObject().put("kind", "clash").put("name", s.name).put("songs", s.songs).put("offered", s.offered).put("new", s.new).put("keptOut", s.keptOut)
        is Uploads.Started.Busy -> JSONObject().put("kind", "busy").put("text", s.text)
        Uploads.Started.Gone -> JSONObject().put("kind", "gone")
    }

    fun received(r: Uploads.Received): JSONObject = when (r) {
        Uploads.Received.Ok -> JSONObject().put("kind", "ok")
        is Uploads.Received.Refused -> JSONObject().put("kind", "refused").put("text", r.text)
        Uploads.Received.Full -> JSONObject().put("kind", "full")
        Uploads.Received.Cut -> JSONObject().put("kind", "again")
        is Uploads.Received.Busy -> JSONObject().put("kind", "busy").put("text", r.text)
        Uploads.Received.Gone -> JSONObject().put("kind", "gone")
    }

    fun state(s: Uploads.State?): JSONObject =
        if (s == null) JSONObject().put("kind", "gone")
        else JSONObject().put("kind", if (s.busy == null) "ready" else "busy").put("text", s.busy ?: "").put("arrived", JSONArray(s.arrived.toList()))

    fun finished(f: Uploads.Finished?): JSONObject =
        if (f == null) JSONObject().put("kind", "gone")
        else JSONObject()
            .put("kind", "finished")
            .put("name", f.name ?: JSONObject.NULL)
            .put("songs", f.songs ?: JSONObject.NULL)
            .put("here", f.here)
            .put("sent", f.sent)
            .put("toSend", f.toSend)
            .put("keptOut", f.keptOut)

    fun unfinished(u: Pair<Uploads.Playlist, Int>?): JSONObject =
        if (u == null) JSONObject().put("kind", "none") else playlist(u.first).put("kind", "unfinished").put("toCome", u.second)

    private fun playlist(p: Uploads.Playlist) = JSONObject().put("id", p.id).put("name", p.name).put("songs", p.songs).put("keptOut", p.keptOut)

    /** A text that's there and isn't blank or null (Android's optString writes a JSON null as "null"). */
    fun JSONObject.text(name: String): String? = if (isNull(name)) null else optString(name).trim().ifEmpty { null }
}

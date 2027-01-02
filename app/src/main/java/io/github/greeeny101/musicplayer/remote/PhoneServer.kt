package io.github.greeeny101.musicplayer.remote

import android.content.Context
import android.util.Log
import io.github.greeeny101.musicplayer.charts.NumberOneSongs
import io.github.greeeny101.musicplayer.model.QueueItem
import io.github.greeeny101.musicplayer.model.Track
import io.github.greeeny101.musicplayer.playback.RequestAction
import io.github.greeeny101.musicplayer.playlists.AddToPlaylist
import io.github.greeeny101.musicplayer.playlists.Imports
import io.github.greeeny101.musicplayer.playlists.SavedVideos
import io.github.greeeny101.musicplayer.remote.UploadJson.text
import io.github.greeeny101.musicplayer.upload.Uploads
import io.ktor.http.ContentType
import io.ktor.http.Cookie
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.withCharset
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCall
import io.ktor.server.cio.CIO
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import io.ktor.server.request.contentLength
import io.ktor.server.request.contentType
import io.ktor.server.request.receive
import io.ktor.server.request.receiveChannel
import io.ktor.server.request.receiveText
import io.ktor.server.response.header
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import io.ktor.utils.io.discard
import io.ktor.utils.io.readAvailable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.security.SecureRandom
import java.time.LocalDate

/**
 * The phone link page (phase 5c): a small web server on the tablet, on port [PhoneLink.PORT], running
 * from when the app first opens until Android closes it. Staff open it by scanning the QR code on the
 * YouTube screen, then paste YouTube links copied on their phones, find tablet songs, search YouTube
 * with the tablet's key (step 5e; the key never leaves the tablet) and use Back / Play-Pause / Skip.
 *
 * Every request needs the hidden code: the QR link carries it (`?k=`), and the page then keeps it in a
 * cookie (and sends it with each request), so the page also works when saved to the phone's home screen.
 * Without the right code there's only a "scan the QR code again" page. The code is never logged.
 */
class PhoneServer(
    private val context: Context,
    private val link: PhoneLink,
    private val requests: PhoneRequests,
    private val imports: Imports,
    private val uploads: Uploads,
    private val scope: CoroutineScope,
) {
    enum class Status { STOPPED, STARTING, RUNNING, FAILED }

    private val _status = MutableStateFlow(Status.STOPPED)
    val status: StateFlow<Status> = _status.asStateFlow()

    private var server: EmbeddedServer<*, *>? = null
    private var firstStart = true
    private val pages = HashMap<String, String>()

    /** Imports waiting for a phone's answer (which playlist; Replace / Keep both / Update), by token, with when last used. */
    private val waiting = HashMap<String, Pair<Imports.Import, Long>>()
    private val random = SecureRandom()

    /** Starts the server if it isn't running (again after a failure). */
    fun start() {
        if (_status.value == Status.RUNNING || _status.value == Status.STARTING) return
        _status.value = Status.STARTING
        val wait = if (firstStart) STARTUP_DELAY_MS else 0L
        firstStart = false
        scope.launch(Dispatchers.IO) {
            // Not while the app is opening: nobody needs the page in its first seconds.
            delay(wait)
            try {
                link.secret()
                server = embeddedServer(CIO, port = PhoneLink.PORT, host = "0.0.0.0") { routes() }.start(wait = false)
                _status.value = Status.RUNNING
                Log.i(TAG, "Phone page running on port ${PhoneLink.PORT}")
            } catch (e: Exception) {
                Log.w(TAG, "Phone page couldn't start: ${e.javaClass.simpleName}: ${e.message}")
                _status.value = Status.FAILED
            }
        }
    }

    private fun Application.routes() = routing {
        get("/") {
            val fromQr = call.request.queryParameters["k"]
            when {
                link.matches(fromQr) -> {
                    call.response.cookies.append(
                        Cookie(
                            COOKIE,
                            fromQr!!,
                            maxAge = COOKIE_SECONDS,
                            path = "/",
                            httpOnly = true,
                            extensions = mapOf("SameSite" to "Lax"),
                        ),
                    )
                    call.send(page("index.html"), HTML)
                }
                allowed(call) -> call.send(page("index.html"), HTML)
                else -> call.send(page("locked.html"), HTML, HttpStatusCode.Forbidden)
            }
        }
        get("/api/now") {
            if (!allowed(call)) return@get call.refuse()
            call.send(nowJson().toString(), JSON)
        }
        post("/api/check") {
            if (!allowed(call)) return@post call.refuse()
            val body = call.jsonBody() ?: return@post call.badRequest()
            call.send(checkJson(requests.check(body.optString("link"))).toString(), JSON)
        }
        post("/api/add") {
            if (!allowed(call)) return@post call.refuse()
            val body = call.jsonBody() ?: return@post call.badRequest()
            val action = action(body.optString("action")) ?: return@post call.badRequest()
            call.sendAdded(requests.add(body.optString("link"), action, useTabletCopy = body.optBoolean("tabletCopy"), listed(body)))
        }
        // Step 5e: the Now Playing buttons, tablet songs and YouTube search.
        post("/api/control") {
            if (!allowed(call)) return@post call.refuse()
            val body = call.jsonBody() ?: return@post call.badRequest()
            val control = when (body.optString("action")) {
                "back" -> PhoneRequests.Control.BACK
                "playpause" -> PhoneRequests.Control.PLAY_PAUSE
                "skip" -> PhoneRequests.Control.SKIP
                else -> return@post call.badRequest()
            }
            call.sendAdded(requests.control(control))
        }
        post("/api/move") {
            if (!allowed(call)) return@post call.refuse()
            val body = call.jsonBody() ?: return@post call.badRequest()
            val key = body.optLong("key", -1L).takeIf { it >= 0 } ?: return@post call.badRequest()
            call.sendAdded(requests.moveToTop(key))
        }
        // A song tapped in Up Next: Play now or Remove (Next is /api/move).
        post("/api/upnext") {
            if (!allowed(call)) return@post call.refuse()
            val body = call.jsonBody() ?: return@post call.badRequest()
            val key = body.optLong("key", -1L).takeIf { it >= 0 } ?: return@post call.badRequest()
            val action = when (body.optString("action")) {
                "playnow" -> PhoneRequests.UpNextAction.PLAY_NOW
                "remove" -> PhoneRequests.UpNextAction.REMOVE
                else -> return@post call.badRequest()
            }
            call.sendAdded(requests.upNext(key, action))
        }
        // Remove for good (the song playing, or one in Up Next), and its Undo.
        post("/api/removeforgood") {
            if (!allowed(call)) return@post call.refuse()
            val body = call.jsonBody() ?: return@post call.badRequest()
            val key = body.optLong("key", -1L).takeIf { it >= 0 } ?: return@post call.badRequest()
            call.sendAdded(requests.removeForGood(key))
        }
        post("/api/undo") {
            if (!allowed(call)) return@post call.refuse()
            val body = call.jsonBody() ?: return@post call.badRequest()
            val token = body.optLong("token", -1L).takeIf { it >= 0 } ?: return@post call.badRequest()
            call.sendAdded(requests.undoRemoval(token))
        }
        get("/api/songs") {
            if (!allowed(call)) return@get call.refuse()
            val found = requests.songs(call.request.queryParameters["q"].orEmpty().take(MAX_QUERY))
            val reply = JSONObject()
                .put("songs", JSONArray(found.songs.map(::songJson)))
                .put("saved", JSONArray(found.saved.map { songJson(it.track).put("playlist", it.playlist).put("thumb", it.track.video?.thumbnailUrl) }))
                .put("searchOn", found.searchOn)
                .put("left", found.left)
            call.send(reply.toString(), JSON)
        }
        post("/api/song") {
            if (!allowed(call)) return@post call.refuse()
            val body = call.jsonBody() ?: return@post call.badRequest()
            val action = action(body.optString("action")) ?: return@post call.badRequest()
            val id = body.optString("id").takeIf { it.isNotEmpty() } ?: return@post call.badRequest()
            call.sendAdded(requests.addSong(id, action, listed(body)))
        }
        post("/api/search") {
            if (!allowed(call)) return@post call.refuse()
            val body = call.jsonBody() ?: return@post call.badRequest()
            val result = requests.search(body.optString("q"))
            val videos = result.videos.mapNotNull { (track, tabletCopy) ->
                val v = track.video ?: return@mapNotNull null
                JSONObject()
                    .put("title", track.title)
                    .put("channel", track.artist)
                    .put("seconds", track.durationSec)
                    .put("thumb", v.thumbnailUrl)
                    .put("watch", v.watchUrl)
                    .apply { tabletCopy?.let { put("tablet", trackJson(it)) } }
            }
            val reply = JSONObject()
                .put("videos", JSONArray(videos))
                .put("problem", result.problem ?: JSONObject.NULL)
                .put("left", result.left)
            call.send(reply.toString(), JSON)
        }
        // Add to playlist, for the song playing (0.9.7).
        get("/api/playlists") {
            if (!allowed(call)) return@get call.refuse()
            val key = call.request.queryParameters["key"]?.toLongOrNull() ?: return@get call.badRequest()
            val (form, problem) = requests.playlistForm(key)
            val reply = if (form == null) {
                JSONObject().put("ok", false).put("text", problem)
            } else {
                JSONObject()
                    .put("ok", true)
                    .put("youtube", form.track.isYouTube)
                    .put("title", form.names.title)
                    .put("artist", form.names.artist)
                    .put("onTablet", form.onTablet)
                    .put("playlists", JSONArray(form.playlists.map { JSONObject().put("id", it.id).put("name", it.name).put("keptOut", it.keptOut) }))
            }
            call.send(reply.toString(), JSON)
        }
        post("/api/playlists/add") {
            if (!allowed(call)) return@post call.refuse()
            val body = call.jsonBody() ?: return@post call.badRequest()
            val key = body.optLong("key", -1L).takeIf { it >= 0 } ?: return@post call.badRequest()
            val where = when {
                body.optBoolean("everything") -> AddToPlaylist.Where.InEverything
                body.has("playlist") -> AddToPlaylist.Where.Existing(body.optString("playlist"))
                body.has("newName") -> AddToPlaylist.Where.New(body.optString("newName"), body.optBoolean("keepOut"))
                else -> return@post call.badRequest()
            }
            call.sendAdded(requests.addToPlaylist(key, SavedVideos.Names(body.optString("artist"), body.optString("title")), where))
        }
        // "Number one on a date" (step 5d).
        get("/api/numberones") {
            if (!allowed(call)) return@get call.refuse()
            val date = call.request.queryParameters["date"]?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
                ?: return@get call.badRequest()
            call.send(lookupJson(requests.numberOnes(date)).toString(), JSON)
        }
        post("/api/numberone") {
            if (!allowed(call)) return@post call.refuse()
            val body = call.jsonBody() ?: return@post call.badRequest()
            val action = action(body.optString("action")) ?: return@post call.badRequest()
            val week = runCatching { LocalDate.parse(body.optString("week")) }.getOrNull() ?: return@post call.badRequest()
            call.sendAdded(requests.addNumberOne(week, action, listed(body)))
        }
        // Step 6f: importing a YouTube playlist or a playlist file, with the tablet's steps.
        post("/api/import/link") {
            if (!allowed(call)) return@post call.refuse()
            val body = call.jsonBody() ?: return@post call.badRequest()
            call.sendImport(imports.link(body.optString("link"), fromPhone = true))
        }
        post("/api/import/file") {
            if (!allowed(call)) return@post call.refuse()
            val name = call.request.queryParameters["name"]?.trim()?.take(MAX_FILE_NAME)?.ifEmpty { null } ?: return@post call.badRequest()
            val length = call.request.contentLength() ?: return@post call.badRequest()
            if (length > Imports.MAX_FILE_BYTES) return@post call.sendStep(Imports.Step.Failed("\"$name\" is too big for a playlist"), null)
            call.sendImport(imports.file(name, call.receive<ByteArray>(), fromPhone = true))
        }
        post("/api/import/answer") {
            if (!allowed(call)) return@post call.refuse()
            val body = call.jsonBody() ?: return@post call.badRequest()
            val token = body.optString("token")
            val import = waitingImport(token)
                ?: return@post call.sendStep(Imports.Step.Failed("That import waited too long. Start it again"), null)
            when (body.optString("answer")) {
                "pick" -> import.pick(body.optInt("index", -1))
                "replace" -> import.answer(replace = true)
                "keep" -> import.answer(replace = false)
                "cancel" -> import.cancel()
                else -> return@post call.badRequest()
            }
            call.sendImport(import, token)
        }
        // Phase 7: songs from a phone. The page's scripts for it hold nothing private, so they need no code.
        for (script in SCRIPTS) get("/$script") { call.send(page(script), JAVASCRIPT) }
        post("/api/upload/check") {
            if (!allowed(call)) return@post call.refuse()
            val body = call.jsonBody(MAX_SONG_LIST_BYTES) ?: return@post call.badRequest()
            val songs = UploadJson.songs(body)?.takeIf { it.size <= MAX_SONGS } ?: return@post call.badRequest()
            call.send(UploadJson.checked(uploads.check(songs)).toString(), JSON)
        }
        post("/api/upload/start") {
            if (!allowed(call)) return@post call.refuse()
            val body = call.jsonBody(MAX_SONG_LIST_BYTES) ?: return@post call.badRequest()
            val target = UploadJson.target(body) ?: return@post call.badRequest()
            val taken = when (body.optString("taken")) {
                "add" -> Uploads.Taken.ADD
                "replace" -> Uploads.Taken.REPLACE
                "keep" -> Uploads.Taken.KEEP_BOTH
                else -> null
            }
            call.send(UploadJson.started(uploads.start(body.optString("token"), UploadJson.ticked(body), target, taken)).toString(), JSON)
        }
        // One song, as its bytes: written to storage as they come, never held in memory.
        post("/api/upload/song") {
            if (!allowed(call)) return@post call.refuse()
            val token = call.request.queryParameters["token"].orEmpty()
            val index = call.request.queryParameters["i"]?.toIntOrNull() ?: return@post call.badRequest()
            val length = call.request.contentLength() ?: return@post call.badRequest()
            val bytes = call.receiveChannel()
            val received = uploads.song(token, index, length) { bytes.readAvailable(it, 0, it.size) }
            // A song refused before it was read: the browser only sees the answer once it has sent everything.
            if (received == Uploads.Received.Full || received == Uploads.Received.Ok || received is Uploads.Received.Refused) bytes.discard()
            call.send(UploadJson.received(received).toString(), JSON)
        }
        get("/api/upload/state") {
            if (!allowed(call)) return@get call.refuse()
            call.send(UploadJson.state(uploads.state(call.request.queryParameters["token"].orEmpty())).toString(), JSON)
        }
        post("/api/upload/finish") {
            if (!allowed(call)) return@post call.refuse()
            val body = call.jsonBody() ?: return@post call.badRequest()
            call.send(UploadJson.finished(uploads.finish(body.optString("token"), body.optBoolean("stopped"))).toString(), JSON)
        }
        get("/api/upload/unfinished") {
            if (!allowed(call)) return@get call.refuse()
            call.send(UploadJson.unfinished(uploads.unfinished(call.request.queryParameters["id"].orEmpty())).toString(), JSON)
        }
        post("/api/upload/leave") {
            if (!allowed(call)) return@post call.refuse()
            val body = call.jsonBody() ?: return@post call.badRequest()
            uploads.leave(body.optString("id"))
            call.send(JSONObject().put("ok", true).toString(), JSON)
        }
    }

    /** The import waiting under [token], if it hasn't been left for [IMPORT_WAIT_MS]. */
    private fun waitingImport(token: String): Imports.Import? = synchronized(waiting) {
        val now = System.currentTimeMillis()
        waiting.entries.removeAll { now - it.value.second > IMPORT_WAIT_MS }
        waiting[token]?.first
    }

    /** Where an import got to; one that waits for an answer is kept under a token the phone sends back. */
    private suspend fun ApplicationCall.sendImport(import: Imports.Import, token: String? = null) {
        val kept = synchronized(waiting) {
            if (import.waiting) {
                val t = token ?: ByteArray(16).also(random::nextBytes).joinToString("") { "%02x".format(it) }
                waiting[t] = import to System.currentTimeMillis()
                t
            } else {
                token?.let(waiting::remove)
                null
            }
        }
        sendStep(import.step, kept)
    }

    private suspend fun ApplicationCall.sendStep(step: Imports.Step, token: String?) {
        val json = when (step) {
            is Imports.Step.Pick -> JSONObject()
                .put("kind", "pick")
                .put("fileName", step.fileName)
                .put("playlists", JSONArray(step.playlists.map { JSONObject().put("name", it.name).put("songs", Imports.count(it.songs.size)) }))
            is Imports.Step.Clash -> JSONObject()
                .put("kind", "clash")
                .put("title", step.title)
                .put("text", step.text)
                .put("sameList", step.sameList)
            is Imports.Step.Done -> JSONObject()
                .put("kind", "done")
                .put("title", step.summary.title)
                .put("lines", JSONArray(step.summary.lines.map { JSONObject().put("text", it.text).put("kind", it.kind.name.lowercase()) }))
            is Imports.Step.Updated -> JSONObject().put("kind", "updated").put("text", step.text)
            is Imports.Step.Failed -> JSONObject().put("kind", "failed").put("text", step.text)
            Imports.Step.Cancelled -> JSONObject().put("kind", "cancelled")
        }
        send(json.put("token", token ?: JSONObject.NULL).toString(), JSON)
    }

    /** The code from the cookie, the page's header or the address. */
    private fun allowed(call: ApplicationCall): Boolean =
        link.matches(call.request.cookies[COOKIE]) ||
            link.matches(call.request.headers[CODE_HEADER]) ||
            link.matches(call.request.queryParameters["k"])

    private fun nowJson(): JSONObject {
        val now = requests.now()
        return JSONObject()
            .put("now", now.current?.let(::itemJson) ?: JSONObject.NULL)
            .put("playing", now.playing)
            .put("next", JSONArray(now.upNext.map(::itemJson)))
            .put("more", (now.upNextCount - now.upNext.size).coerceAtLeast(0))
    }

    private fun itemJson(item: QueueItem) = JSONObject()
        .put("key", item.key)
        .put("title", item.track.title)
        .put("artist", item.track.artist)
        .put("youtube", item.track.isYouTube)
        .put("request", item.isRequest)

    private fun checkJson(c: PhoneRequests.Checked): JSONObject {
        val json = JSONObject().put("status", c.status.name.lowercase())
        c.video?.let { v ->
            json.put(
                "video",
                JSONObject()
                    .put("id", v.id)
                    .put("title", c.track?.title ?: JSONObject.NULL)
                    .put("channel", c.track?.artist ?: JSONObject.NULL)
                    .put("seconds", c.track?.durationSec ?: 0)
                    .put("thumb", v.thumbnailUrl)
                    .put("watch", v.watchUrl),
            )
        }
        c.tabletCopy?.let { json.put("tablet", trackJson(it)) }
        c.listId?.let { json.put("list", it) }
        c.listProblem?.let { json.put("listProblem", it) }
        return json
    }

    private fun action(text: String) = when (text) {
        "now" -> RequestAction.PLAY_NOW
        "next" -> RequestAction.NEXT
        "queue" -> RequestAction.QUEUE
        else -> null
    }

    /** The answer to "removed for good: play it anyway?", or not asked yet. */
    private fun listed(body: JSONObject) = when (body.optString("removed")) {
        "once" -> PhoneRequests.Listed.PLAY_ONCE
        "putback" -> PhoneRequests.Listed.PUT_BACK
        else -> PhoneRequests.Listed.ASK
    }

    private fun lookupJson(l: NumberOneSongs.Lookup): JSONObject {
        val rows = l.rows.map { row ->
            val n = row.number
            val json = JSONObject()
                .put("week", n.weekEnding.toString())
                .put("weeks", n.weeks)
                .put("artist", n.artist)
                .put("title", n.title)
                .put("thatWeek", row.thatWeek)
            when (val s = row.source) {
                is NumberOneSongs.Source.Tablet -> json.put("source", "tablet")
                is NumberOneSongs.Source.SongList -> json.put("source", "songlist")
                NumberOneSongs.Source.Search -> json.put("source", "search")
                is NumberOneSongs.Source.Searched -> json.put("source", "searched")
                is NumberOneSongs.Source.Unavailable -> json.put("source", "none").put("why", s.why)
            }
        }
        return JSONObject()
            .put("status", l.status.name.lowercase())
            .put("date", l.date.toString())
            .put("text", l.text ?: JSONObject.NULL)
            .put("rows", JSONArray(rows))
    }

    private suspend fun ApplicationCall.sendAdded(added: PhoneRequests.Added) {
        val reply = JSONObject().put("ok", added.ok).put("text", added.text)
        added.undo?.let { reply.put("undo", it) }
        if (added.askFirst) reply.put("removed", true)
        val status = when {
            added.ok -> HttpStatusCode.OK
            added.askFirst -> HttpStatusCode.Conflict
            else -> HttpStatusCode.UnprocessableEntity
        }
        send(reply.toString(), JSON, status)
    }

    private fun trackJson(t: Track) = JSONObject().put("title", t.title).put("artist", t.artist)

    private fun songJson(t: Track) = JSONObject()
        .put("id", t.id)
        .put("title", t.title)
        .put("artist", t.artist)
        .put("seconds", t.durationSec)
        .put("removed", requests.isRemoved(t))
        .put("keptOut", requests.isKeptOut(t))

    private fun page(name: String): String = synchronized(pages) {
        pages.getOrPut(name) { context.assets.open("phone/$name").bufferedReader().use { it.readText() } }
    }

    private suspend fun ApplicationCall.jsonBody(max: Long = MAX_BODY_BYTES): JSONObject? {
        val length = request.contentLength() ?: return null
        if (length > max || !request.contentType().match(ContentType.Application.Json)) return null
        return runCatching { JSONObject(receiveText()) }.getOrNull()
    }

    private suspend fun ApplicationCall.refuse() =
        send(JSONObject().put("error", "code").toString(), JSON, HttpStatusCode.Forbidden)

    private suspend fun ApplicationCall.badRequest() =
        send(JSONObject().put("error", "request").toString(), JSON, HttpStatusCode.BadRequest)

    private suspend fun ApplicationCall.send(text: String, type: ContentType, status: HttpStatusCode = HttpStatusCode.OK) {
        response.header(HttpHeaders.CacheControl, "no-store")
        // The page's address holds the code, so it's never sent on to YouTube's picture server.
        response.header("Referrer-Policy", "no-referrer")
        response.header("X-Content-Type-Options", "nosniff")
        response.header("X-Frame-Options", "DENY")
        respondText(text, type, status)
    }

    private companion object {
        const val TAG = "PhoneServer"
        const val COOKIE = "musicplayer"
        const val CODE_HEADER = "X-Code"
        const val COOKIE_SECONDS = 10 * 365 * 24 * 3600
        const val MAX_BODY_BYTES = 4096L
        const val MAX_QUERY = 100
        const val STARTUP_DELAY_MS = 3_000L
        const val MAX_FILE_NAME = 200
        const val IMPORT_WAIT_MS = 10 * 60_000L

        /** A phone's list of songs: about 200 bytes each. The page says so when a folder has more. */
        const val MAX_SONGS = 5_000
        const val MAX_SONG_LIST_BYTES = 6L * 1024 * 1024
        val SCRIPTS = listOf("tags.js", "upload.js")
        val JAVASCRIPT = ContentType.Text.JavaScript.withCharset(Charsets.UTF_8)
        val HTML = ContentType.Text.Html.withCharset(Charsets.UTF_8)
        val JSON = ContentType.Application.Json.withCharset(Charsets.UTF_8)
    }
}

package io.github.greeeny101.musicplayer.upload

import android.annotation.SuppressLint
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.SystemClock
import android.os.storage.StorageManager
import android.provider.MediaStore
import android.util.Log
import android.webkit.MimeTypeMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.IOException

/**
 * Saves a phone's songs on the tablet (phase 7), through Android's media list, into `Music/MusicPlayer/Uploads/`, in the
 * same folders as on the phone: a folder called "80s Hits" tells the library scan a song's decade, and two discs can both
 * have a "Track 01.mp3". Not `Music/Playlists/`, where a folder becomes a playlist by itself.
 *
 * With an SD card in, songs go on the card, and on the tablet itself once the card is full (decided 2026-12-28). Nobody
 * chooses or is told: the library and playlists show both as one.
 *
 * A file is hidden from every app until it has fully arrived, and goes again if it doesn't.
 */
class UploadStore(private val context: Context) {

    sealed interface Saved {
        /** On the tablet, under this id in Android's media list (the library's id for it too). */
        data class Song(val id: Long) : Saved

        /** It arrived, but Android can't read it as music. */
        data object Unplayable : Saved

        /** The phone stopped sending part-way. */
        data object Cut : Saved

        data object Full : Saved
    }

    /** Somewhere songs can go: [volume] is Android's name for it, [room] what it can still take. */
    data class Place(val volume: String, val room: Long, val isCard: Boolean)

    /** When writing to the card last failed (it's worn out, locked, or was taken out): the tablet is used for a while. */
    @Volatile
    private var cardFailedAt: Long? = null

    /** How much can be sent, on the card and the tablet together. */
    fun room(): Long = places().sumOf { it.room }

    /** The card first, if there's one. What's really free, not what Android could clear for us. */
    @SuppressLint("UsableSpace")
    private fun places(): List<Place> = listOfNotNull(
        card(),
        Place(
            MediaStore.VOLUME_EXTERNAL_PRIMARY,
            (Environment.getExternalStorageDirectory().usableSpace - SPARE_BYTES).coerceAtLeast(0),
            isCard = false,
        ),
    )

    /** The SD card. Android leaves USB sticks out of these folders: they come and go. */
    @SuppressLint("UsableSpace")
    private fun card(): Place? {
        if (cardFailedAt?.let { SystemClock.elapsedRealtime() - it < CARD_REST_MS } == true) return null
        val storage = context.getSystemService(StorageManager::class.java) ?: return null
        val known = MediaStore.getExternalVolumeNames(context)
        return context.getExternalFilesDirs(null).filterNotNull().firstNotNullOfOrNull { dir ->
            val volume = storage.getStorageVolume(dir)
                ?.takeIf { !it.isPrimary && it.isRemovable && it.state == Environment.MEDIA_MOUNTED } ?: return@firstNotNullOfOrNull null
            val name = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) volume.mediaStoreVolumeName else volume.uuid?.lowercase()
            if (name == null || name !in known) null else Place(name, (dir.usableSpace - CARD_SPARE_BYTES).coerceAtLeast(0), isCard = true)
        }
    }

    private fun failed(place: Place, e: Exception) {
        Log.w(TAG, "Couldn't write to the ${if (place.isCard) "card" else "tablet"}: ${e.javaClass.simpleName}: ${e.message}")
        if (place.isCard) cardFailedAt = SystemClock.elapsedRealtime()
    }

    /** Makes the hidden file, on the tablet if the card won't have it; null when there's no room anywhere. */
    private fun newFile(values: ContentValues, size: Long): Pair<Place, Uri>? {
        while (true) {
            val place = placeFor(size, places()) ?: return null
            try {
                val uri = context.contentResolver.insert(MediaStore.Audio.Media.getContentUri(place.volume), values)
                    ?: throw IOException("Android wouldn't make the file")
                return place to uri
            } catch (e: Exception) {
                failed(place, e)
                if (!place.isCard) throw e as? IOException ?: IOException(e)
            }
        }
    }

    /**
     * Saves [size] bytes, which [read] gives a buffer at a time (-1 when there are no more). [path]: where the file was in
     * the folder picked ("Friday Disco/CD 1/01 Venus.mp3"), or just its name.
     */
    suspend fun save(path: String, size: Long, read: suspend (ByteArray) -> Int): Saved = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val fileName = path.substringAfterLast('/')
        val values = ContentValues().apply {
            put(MediaStore.Audio.Media.DISPLAY_NAME, safeName(fileName))
            put(MediaStore.Audio.Media.MIME_TYPE, mimeType(fileName))
            put(MediaStore.Audio.Media.RELATIVE_PATH, safeFolder(path))
            put(MediaStore.Audio.Media.IS_PENDING, 1)
        }
        val (place, uri) = newFile(values, size) ?: return@withContext Saved.Full
        var keep = false
        try {
            var got = 0L
            // The phone going away isn't the card's fault, so the two are told apart.
            var reading = false
            try {
                (resolver.openOutputStream(uri) ?: throw IOException("Android wouldn't open the file")).use { out ->
                    val buffer = ByteArray(BUFFER_BYTES)
                    while (got < size) {
                        reading = true
                        val n = read(buffer)
                        reading = false
                        if (n < 0) break
                        out.write(buffer, 0, n)
                        got += n
                    }
                }
            } catch (e: IOException) {
                // The phone sends the song again, and it goes on the tablet.
                if (!reading) failed(place, e)
                throw e
            }
            if (got != size) return@withContext Saved.Cut
            // Android reads the file's names and length as it comes out of hiding.
            resolver.update(uri, ContentValues().apply { put(MediaStore.Audio.Media.IS_PENDING, 0) }, null, null)
            if (!playable(uri)) return@withContext Saved.Unplayable
            keep = true
            Saved.Song(ContentUris.parseId(uri))
        } catch (e: IOException) {
            ensureActive()
            Log.w(TAG, "A song didn't arrive: ${e.javaClass.simpleName}: ${e.message}")
            if (placeFor(size, places()) == null) Saved.Full else Saved.Cut
        } finally {
            if (!keep) withContext(NonCancellable) { runCatching { resolver.delete(uri, null, null) } }
        }
    }

    private fun playable(uri: Uri): Boolean =
        context.contentResolver.query(uri, arrayOf(MediaStore.Audio.Media.DURATION), null, null, null)?.use { c ->
            c.moveToFirst() && !c.isNull(0) && c.getLong(0) > 0
        } == true

    private fun mimeType(fileName: String): String {
        val extension = fileName.substringAfterLast('.', "").lowercase()
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension)?.takeIf { it.startsWith("audio/") } ?: "audio/*"
    }

    companion object {
        const val FOLDER = "Music/MusicPlayer/Uploads"

        /** Kept free: Android and the other apps need some room, and warn when it's nearly gone. */
        const val SPARE_BYTES = 1_000_000_000L

        /** On the card only so it's never filled to the last byte: nothing else needs it. */
        const val CARD_SPARE_BYTES = 100_000_000L

        /** How long the tablet is used after the card failed. */
        private const val CARD_REST_MS = 10 * 60_000L

        /** The first of [places] with room for [size] bytes: a song can't be split over two. */
        fun placeFor(size: Long, places: List<Place>): Place? = places.firstOrNull { size <= it.room }

        private const val BUFFER_BYTES = 64 * 1024
        private const val TAG = "UploadStore"
        private const val MAX_NAME = 120

        /** File endings the tablet can play; the phone's page leaves other files out by itself. */
        val EXTENSIONS = setOf("mp3", "flac", "m4a", "aac", "ogg", "oga", "opus", "wav")

        /** The folder on the tablet for a file at [path] on the phone; always inside [FOLDER]. */
        fun safeFolder(path: String): String =
            (listOf(FOLDER) + path.split('/').dropLast(1).map(::safeName).filter { it.isNotEmpty() }).joinToString("/", postfix = "/")

        /** A name for a file or folder: no slashes, nothing Android refuses, not too long, its ending kept. */
        fun safeName(name: String): String {
            val clean = name.map { if (it in "/\\:*?\"<>|" || it.isISOControl()) '_' else it }.joinToString("").trim().trimStart('.')
            if (clean.length <= MAX_NAME) return clean.trimEnd('.', ' ')
            val ending = clean.substringAfterLast('.', "").takeIf { it.length in 1..5 }?.let { ".$it" }.orEmpty()
            return clean.take(MAX_NAME - ending.length).trimEnd('.', ' ') + ending
        }
    }
}

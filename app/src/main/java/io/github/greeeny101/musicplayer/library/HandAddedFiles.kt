package io.github.greeeny101.musicplayer.library

import android.content.ContentUris
import android.content.Context
import android.os.Process
import android.os.SystemClock
import android.provider.MediaStore
import android.util.Log
import io.github.greeeny101.musicplayer.data.FileInfo
import io.github.greeeny101.musicplayer.data.SongEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.util.concurrent.Executors

/**
 * Songs added to this tablet by hand (Upload songs, a cable, Bluetooth), told from the companion's own copies by having
 * no song list id inside. Works out each file's id ([FileId]) and reads its recording codes, once per file, in the
 * background. They go to the companion with the playlists, which finds out what song each one is; the song list then
 * brings the details back. Also keeps `own-songs.json` for the companion's cable sync, so it brings no second copy.
 */
class HandAddedFiles(
    private val context: Context,
    private val library: LibraryRepository,
    private val scope: CoroutineScope,
) {
    private val wake = Channel<Unit>(Channel.CONFLATED)
    private val worker = Executors.newSingleThreadExecutor { task ->
        Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_LOWEST)
            task.run()
        }, "file-ids").apply { isDaemon = true }
    }.asCoroutineDispatcher()

    /** Each change to the library may have brought new files. */
    fun start() {
        scope.launch(worker) {
            for (signal in wake) {
                try {
                    round()
                } catch (e: IOException) {
                    Log.w(TAG, "Stopped (${e.javaClass.simpleName})")
                }
            }
        }
        scope.launch { library.songs.collect { if (it != null) wake.trySend(Unit) } }
    }

    private suspend fun round() {
        val todo = library.filesWithoutId()
        val startedAt = SystemClock.elapsedRealtime()
        for (part in todo.chunked(SAVED_AT_ONCE)) library.saveFileInfo(part.map(::read))
        if (todo.isNotEmpty()) Log.i(TAG, "Read ${todo.size} files in ${SystemClock.elapsedRealtime() - startedAt} ms")
        writeOwnSongs(library.ownFileIds())
    }

    /** An id of "" when the file can't be read, so it isn't tried at every change; it is again when the file changes. */
    private fun read(song: SongEntity): FileInfo {
        val uri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, song.id)
        return try {
            context.contentResolver.openFileDescriptor(uri, "r")!!.use { opened ->
                FileInputStream(opened.fileDescriptor).use { stream ->
                    val id = FileId.of(stream.channel, song.fileName) { Thread.sleep(PAUSE_MS) }
                    stream.channel.position(0)
                    FileInfo(song.id, song.sizeBytes, song.dateModified, id, FileTags.codes(stream.buffered()))
                }
            }
        } catch (e: Exception) {
            Log.i(TAG, "Couldn't read a file (${e.javaClass.simpleName})")
            FileInfo(song.id, song.sizeBytes, song.dateModified, "", FileTags.Codes())
        }
    }

    private fun writeOwnSongs(ids: List<String>) {
        val file = File(context.getExternalFilesDir(null) ?: return, "own-songs.json")
        val text = ids.joinToString(", ", "{\"files\": [", "]}\n") { "\"$it\"" }
        if (if (file.exists()) file.readText() == text else ids.isEmpty()) return
        val temp = File(file.path + ".new")
        temp.writeText(text)
        if (!temp.renameTo(file)) throw IOException("Couldn't rename")
    }

    private companion object {
        const val TAG = "HandAddedFiles"
        const val SAVED_AT_ONCE = 25

        /** After each megabyte, so music and scrolling aren't held up. */
        const val PAUSE_MS = 10L
    }
}

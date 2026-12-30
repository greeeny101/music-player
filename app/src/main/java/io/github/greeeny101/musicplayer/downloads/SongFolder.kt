package io.github.greeeny101.musicplayer.downloads

import android.annotation.SuppressLint
import android.content.ContentResolver
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import java.io.File
import java.io.IOException

/**
 * `Music/Library`, where the companion's copies are, through Android's media list. The cable puts them there too, under
 * the same names. Call it off the main thread.
 */
class SongFolder(private val context: Context) {
    private val resolver: ContentResolver get() = context.contentResolver
    private val all: Uri = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI

    /** Every file there now; paths are inside the folder. */
    fun list(): List<SongDownloadPlan.OnTablet> {
        val columns = arrayOf(
            MediaStore.Audio.Media._ID, MediaStore.Audio.Media.RELATIVE_PATH, MediaStore.Audio.Media.DISPLAY_NAME,
            MediaStore.Audio.Media.SIZE, MediaStore.Audio.Media.DATE_MODIFIED, MediaStore.Audio.Media.OWNER_PACKAGE_NAME,
        )
        val files = ArrayList<SongDownloadPlan.OnTablet>()
        val cursor = resolver.query(all, columns, IN_FOLDER, arrayOf("$FOLDER%"), null) ?: throw IOException("No media list")
        cursor.use { c ->
            while (c.moveToNext()) {
                val folder = c.getString(1) ?: continue
                files += SongDownloadPlan.OnTablet(
                    id = c.getLong(0),
                    path = folder.drop(FOLDER.length) + c.getString(2).orEmpty(),
                    size = c.getLong(3),
                    modified = c.getLong(4),
                    mine = c.getString(5) == context.packageName,
                )
            }
        }
        return files
    }

    /** There's a file Android's media list doesn't have (it leaves out folders like "...Baby One More Time"). */
    fun hasFile(path: String): Boolean = place(path).exists()

    @SuppressLint("UsableSpace")
    fun hasRoomFor(size: Long): Boolean =
        // Twice: the download is checked in the app's own folder first, then copied over.
        Environment.getExternalStorageDirectory().usableSpace - 2 * size > SPARE_BYTES

    /**
     * Copies [file], already checked, to [path] with the server's date, hidden until it's whole. The song's id in Android's
     * media list, or null when Android wouldn't take it under that very name or can't play it.
     */
    fun save(file: File, path: String, updated: Long): Long? {
        val values = ContentValues().apply {
            put(MediaStore.Audio.Media.DISPLAY_NAME, path.substringAfterLast('/'))
            put(MediaStore.Audio.Media.MIME_TYPE, "audio/mpeg")
            put(MediaStore.Audio.Media.RELATIVE_PATH, FOLDER + path.substringBeforeLast('/', "").let { if (it.isEmpty()) "" else "$it/" })
            put(MediaStore.Audio.Media.IS_PENDING, 1)
        }
        val uri = try {
            resolver.insert(MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values)
        } catch (e: IllegalArgumentException) {
            Log.w(TAG, "Android wouldn't take a name (${e.javaClass.simpleName})")
            return null
        } ?: throw IOException("Android wouldn't make the file")
        var keep = false
        try {
            (resolver.openOutputStream(uri) ?: throw IOException("Android wouldn't open the file")).use { out ->
                file.inputStream().use { it.copyTo(out, 64 * 1024) }
            }
            if (updated > 0) setDate(uri, updated)
            resolver.update(uri, ContentValues().apply { put(MediaStore.Audio.Media.IS_PENDING, 0) }, null, null)
            keep = isAt(uri, path)
            return if (keep) ContentUris.parseId(uri) else null
        } finally {
            if (!keep) runCatching { resolver.delete(uri, null, null) }
        }
    }

    /** The cable knows by size and date which songs are there already. Without it, it only copies this one again. */
    @Suppress("DEPRECATION")
    private fun setDate(uri: Uri, updated: Long) {
        val done = runCatching {
            resolver.query(uri, arrayOf(MediaStore.Audio.Media.DATA), null, null, null)?.use { c ->
                c.moveToFirst() && File(c.getString(0)).setLastModified(updated * 1000)
            } == true
        }.getOrDefault(false)
        if (!done) Log.i(TAG, "The date couldn't be set")
    }

    /** Android changes a name that's taken ("… (1).mp3") or that it doesn't like: then the cable would make a double. */
    private fun isAt(uri: Uri, path: String): Boolean =
        resolver.query(
            uri,
            arrayOf(MediaStore.Audio.Media.RELATIVE_PATH, MediaStore.Audio.Media.DISPLAY_NAME, MediaStore.Audio.Media.DURATION),
            null, null, null,
        )?.use { c ->
            c.moveToFirst() && !c.isNull(2) && c.getLong(2) > 0 &&
                SongDownloadPlan.key(c.getString(0).orEmpty() + c.getString(1)) == SongDownloadPlan.key(FOLDER + path)
        } == true

    /** Deletes one of MusicPlayer's own files; Android refuses for any other. */
    fun delete(id: Long): Boolean = try {
        resolver.delete(ContentUris.withAppendedId(all, id), null, null) > 0
    } catch (e: SecurityException) {
        Log.w(TAG, "Android wouldn't delete a file")
        false
    }

    /** Files left hidden half-written, because the app was closed. */
    fun clearUnfinished() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        val query = Bundle().apply {
            putInt(MediaStore.QUERY_ARG_MATCH_PENDING, MediaStore.MATCH_ONLY)
            putString(ContentResolver.QUERY_ARG_SQL_SELECTION, "$IN_FOLDER AND ${MediaStore.Audio.Media.OWNER_PACKAGE_NAME} = ?")
            putStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, arrayOf("$FOLDER%", context.packageName))
        }
        val ids = resolver.query(all, arrayOf(MediaStore.Audio.Media._ID), query, null)?.use { c ->
            buildList { while (c.moveToNext()) add(c.getLong(0)) }
        }.orEmpty()
        ids.forEach(::delete)
        if (ids.isNotEmpty()) Log.i(TAG, "${ids.size} unfinished files cleared")
    }

    private fun place(path: String) = File(Environment.getExternalStorageDirectory(), FOLDER + path)

    private companion object {
        const val TAG = "SongFolder"
        const val FOLDER = "Music/Library/"
        const val IN_FOLDER = "${MediaStore.Audio.Media.RELATIVE_PATH} LIKE ?"

        /** Kept free, as for songs sent from a phone. */
        const val SPARE_BYTES = 1_000_000_000L
    }
}

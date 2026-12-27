package io.github.greeeny101.musicplayer.update

import android.content.Context
import android.os.Build
import android.util.Log
import androidx.room.RoomDatabase
import java.io.File

/**
 * Before each update, a copy of the database and the settings is put aside inside the app's own storage (only the last
 * one is kept): a last resort if a new version spoils them. Nothing puts it back by itself.
 */
class DataCopy(private val context: Context, private val database: RoomDatabase) {

    /** Off the main thread. An update goes ahead without the copy if it can't be made (e.g. a full tablet). */
    fun make(version: String) {
        val folder = File(context.filesDir, "before-update")
        try {
            folder.deleteRecursively()
            folder.mkdirs()
            val name = database.openHelper.databaseName ?: return
            val copy = File(folder, name)
            val db = database.openHelper.writableDatabase
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                // SQLite's own way of copying a database that's in use.
                db.execSQL("VACUUM INTO ?", arrayOf(copy.path))
            } else {
                db.query("PRAGMA wal_checkpoint(TRUNCATE)").use { it.moveToFirst() }
                context.getDatabasePath(name).copyTo(copy)
            }
            File(context.filesDir, "datastore").takeIf { it.isDirectory }?.copyRecursively(File(folder, "datastore"))
            File(folder, "version").writeText(version)
            Log.i(Updater.TAG, "Copied the saved data aside (${copy.length() / 1024} KB)")
        } catch (e: Exception) {
            Log.w(Updater.TAG, "Couldn't copy the saved data aside (${e.javaClass.simpleName})")
        }
    }
}

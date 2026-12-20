package io.github.greeeny101.musicplayer.ui.components

import android.content.Context
import android.graphics.BitmapFactory
import android.util.LruCache
import android.util.Size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.core.net.toUri
import io.github.greeeny101.musicplayer.MusicPlayerApplication
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Collections

/**
 * Cover art. Android's media list makes small thumbnails of the art inside each file; songs with none can
 * use a picture from the owner's song list instead (downloaded once, see CoverStore). A few hundred are kept
 * in memory so scrolling the library doesn't reload them.
 */
private object ArtworkCache {
    /** About 10 MB at most for list-sized thumbnails. */
    val images = object : LruCache<String, ImageBitmap>(10 * 1024 * 1024) {
        override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4
    }

    /** Songs with no art in the file, so they aren't asked for again. */
    val none: MutableSet<String> = Collections.synchronizedSet(HashSet())

    suspend fun load(context: Context, uri: String?, coverUrl: String?, sizePx: Int): ImageBitmap? {
        cached(uri, coverUrl, sizePx)?.let { return it }
        if (uri != null) {
            val key = "$uri@$sizePx"
            if (key !in none) {
                try {
                    return context.contentResolver.loadThumbnail(uri.toUri(), Size(sizePx, sizePx), null).asImageBitmap()
                        .also { images.put(key, it) }
                } catch (_: Exception) {
                    none += key
                }
            }
        }
        if (coverUrl == null) return null
        val container = (context.applicationContext as? MusicPlayerApplication)?.container ?: return null
        if (coverUrl.startsWith(YOUTUBE_PICTURES)) {
            // YouTube pictures are only kept in memory: there are many, and they're easy to fetch again.
            // Not marked as having none if it fails: it may just be the internet, so it's tried again next time.
            return try {
                val bytes = container.http.getBytes(coverUrl)
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)!!.asImageBitmap().also { images.put("$coverUrl@$sizePx", it) }
            } catch (_: Exception) {
                null
            }
        }
        val covers = container.covers
        val file = covers.file(coverUrl) ?: return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= sizePx && bounds.outHeight / (sample * 2) >= sizePx) sample *= 2
        val bitmap = BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
        return bitmap.asImageBitmap().also { images.put("$coverUrl@$sizePx", it) }
    }

    private const val YOUTUBE_PICTURES = "https://i.ytimg.com/"

    fun cached(uri: String?, coverUrl: String?, sizePx: Int): ImageBitmap? =
        uri?.let { images.get("$it@$sizePx") } ?: coverUrl?.let { images.get("$it@$sizePx") }
}

/** The song's cover art, or null while loading or when it has none. */
@Composable
fun rememberArtwork(uri: String?, sizePx: Int, coverUrl: String? = null): State<ImageBitmap?> {
    val context = LocalContext.current.applicationContext
    return produceState(initialValue = ArtworkCache.cached(uri, coverUrl, sizePx), uri, coverUrl, sizePx) {
        // produceState keeps its value when the song changes, so clear the old song's art first.
        value = ArtworkCache.cached(uri, coverUrl, sizePx)
        if (value == null && (uri != null || coverUrl != null)) {
            value = withContext(Dispatchers.IO) { ArtworkCache.load(context, uri, coverUrl, sizePx) }
        }
    }
}

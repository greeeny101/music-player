package io.github.greeeny101.musicplayer.ui.components

import android.content.Context
import android.util.LruCache
import android.util.Size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.core.net.toUri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Collections

/**
 * Cover art from the song files. Android's media list makes small thumbnails of the art inside each file;
 * a few hundred are kept in memory so scrolling the library doesn't reload them.
 */
private object ArtworkCache {
    /** About 10 MB at most for list-sized thumbnails. */
    val images = object : LruCache<String, ImageBitmap>(10 * 1024 * 1024) {
        override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4
    }

    /** Songs with no art, so they aren't asked for again. */
    val none: MutableSet<String> = Collections.synchronizedSet(HashSet())

    fun load(context: Context, uri: String, sizePx: Int): ImageBitmap? {
        val key = "$uri@$sizePx"
        images.get(key)?.let { return it }
        if (key in none) return null
        return try {
            context.contentResolver.loadThumbnail(uri.toUri(), Size(sizePx, sizePx), null).asImageBitmap()
                .also { images.put(key, it) }
        } catch (_: Exception) {
            none += key
            null
        }
    }

    fun cached(uri: String?, sizePx: Int): ImageBitmap? = uri?.let { images.get("$it@$sizePx") }
}

/** The song's cover art, or null while loading or when it has none. */
@Composable
fun rememberArtwork(uri: String?, sizePx: Int): State<ImageBitmap?> {
    val context = LocalContext.current.applicationContext
    return produceState(initialValue = ArtworkCache.cached(uri, sizePx), uri, sizePx) {
        // produceState keeps its value when the song changes, so clear the old song's art first.
        value = ArtworkCache.cached(uri, sizePx)
        if (value == null && uri != null) value = withContext(Dispatchers.IO) { ArtworkCache.load(context, uri, sizePx) }
    }
}

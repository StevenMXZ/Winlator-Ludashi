package com.winlator.cmod.ui.library

import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.runtime.mutableIntStateOf
import java.io.File

// Decoded Library artwork (covers, banners, game icons), keyed by path + last-modified time so a
// replaced file (new custom icon, re-downloaded cover) is never served stale.
//
// Why: tiles decoded their image asynchronously and showed the shortcut's original exe icon
// until the decode finished — so a game with a custom icon flashed the original one for a few
// frames on every app start and every time it scrolled/filtered back into view (All ↔
// Favorites). With the cache, a tile that has been decoded before starts with the right bitmap,
// and LibraryScreenController pre-decodes the (small) game icons on its loader thread before
// publishing, so even the first frame is correct.
object LibraryImageCache {
    private val artworkRevision = mutableIntStateOf(0)
    val revision: Int get() = artworkRevision.intValue

    @JvmStatic
    fun notifyArtworkChanged() {
        artworkRevision.intValue++
    }

    private data class CachedArtwork(val version: String, val bitmap: Bitmap)

    private val cache = object : LruCache<String, CachedArtwork>(
        // Shared by all library artwork; never grow with a large device heap indefinitely.
        minOf(32 * 1024L, Runtime.getRuntime().maxMemory() / 8192L).toInt().coerceAtLeast(1)
    ) {
        override fun sizeOf(key: String, value: CachedArtwork): Int = ((value.bitmap.allocationByteCount.toLong() + 1023) / 1024).toInt().coerceAtLeast(1)
    }

    // Fixed stripes bound the synchronization bookkeeping; waiters recheck the LRU.
    private val decodeLocks = Array(8) { Any() }
    private val decodeSlots = java.util.concurrent.Semaphore(2, true)
    private val memoryEpoch = java.util.concurrent.atomic.AtomicInteger()

    private fun getOrDecode(key: String, cacheKey: String, decode: () -> Bitmap?): Bitmap? {
        cache.get(cacheKey)?.takeIf { it.version == key }?.let { return it.bitmap }
        val lock = decodeLocks[(cacheKey.hashCode() and Int.MAX_VALUE) % decodeLocks.size]
        synchronized(lock) {
            cache.get(cacheKey)?.takeIf { it.version == key }?.let { return it.bitmap }
            val epoch = memoryEpoch.get()
            val bitmap = try {
                decodeSlots.acquire()
                try { decode() } finally { decodeSlots.release() }
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                null
            } catch (_: Exception) {
                null
            } ?: return null
            synchronized(cache) {
                if (epoch == memoryEpoch.get()) cache.put(cacheKey, CachedArtwork(key, bitmap))
            }
            return bitmap
        }
    }

    @JvmStatic
    fun trimArtwork() {
        synchronized(cache) {
            memoryEpoch.incrementAndGet()
            cache.evictAll()
        }
    }

    // Stat only (cheap); null if the file doesn't exist.
    @JvmStatic
    fun keyFor(path: String?): String? {
        if (path == null) return null
        val file = File(path)
        if (!file.isFile) return null
        return path + "|" + file.lastModified()
    }

    @JvmStatic
    fun peek(key: String?): Bitmap? = key?.let {
        cache.get(it.substringBeforeLast('|'))?.takeIf { cached -> cached.version == it }?.bitmap
    }

    // Memory-only lookup for the first composition. File validation stays on IO.
    internal fun peekArtwork(path: String?, width: Int, height: Int): Bitmap? {
        if (path == null) return null
        val key = if (width > 0 && height > 0)
            path + viewportSuffix(width, height) else path + "|thumbnail512"
        return cache.get(key)?.bitmap
    }

    // Nothing in the Library is ever drawn larger than the screen, and the largest use is a
    // full-screen crop (backdrops). A picture is therefore decoded at a power-of-two reduction as
    // long as its SHORT side still covers the screen's LONG side afterwards - so a crop fills the
    // screen without upscaling in either orientation. Downloaded covers/banners are far below that
    // and decode exactly as before; this only catches very large pictures the user picked (a
    // 48 MP photo decodes to ~190 MB, 1/4 of that after one halving), which otherwise could not
    // even fit the cache (1/8 of the heap) and were decoded again on every view.
    private fun decodeForScreen(path: String): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return BitmapFactory.decodeFile(path)
        val metrics = Resources.getSystem().displayMetrics
        val target = maxOf(metrics.widthPixels, metrics.heightPixels).coerceAtLeast(1)
        var sample = 1
        val shortSide = minOf(bounds.outWidth, bounds.outHeight)
        while (shortSide / (sample * 2) >= target) {
            sample *= 2
        }
        while ((bounds.outWidth.toLong() / sample) * (bounds.outHeight.toLong() / sample) > 4_194_304L) sample *= 2
        if (sample == 1) return BitmapFactory.decodeFile(path)
        return BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample })
    }

    fun thumbnailKeyFor(path: String?): String? = keyFor(path)?.plus("|thumbnail512")
    fun loadThumbnail(path: String?): Bitmap? {
        val key = thumbnailKeyFor(path) ?: return null
        return getOrDecode(key, path!! + "|thumbnail512") {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(path, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@getOrDecode null
            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 512) sample *= 2
            BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample })
        }
    }

    // A sized decode uses the actual viewport, not the largest dimension of the device.
    // Quantized dimensions allow neighbouring requests to share cache entries.
    private fun sizeBucket(value: Int): Int = ((value.coerceIn(1, 2560) + 63) / 64) * 64

    private fun viewportSuffix(width: Int, height: Int): String =
        "|view" + sizeBucket(width) + "x" + sizeBucket(height)

    fun viewportKey(path: String?, width: Int, height: Int): String? =
        keyFor(path)?.plus(viewportSuffix(width, height))

    fun loadViewport(path: String?, width: Int, height: Int): Bitmap? {
        val key = viewportKey(path, width, height) ?: return null
        val w = sizeBucket(width)
        val h = sizeBucket(height)
        return getOrDecode(key, path!! + viewportSuffix(width, height)) {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(path, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@getOrDecode null
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= w && bounds.outHeight / (sample * 2) >= h) sample *= 2
            // Protect against panoramas / extremely tall custom art as well as normal photos.
            val pixelBudget = (w.toLong() * h * 2).coerceIn(262_144L, 4_194_304L)
            while ((bounds.outWidth.toLong() / sample) * (bounds.outHeight.toLong() / sample) > pixelBudget) sample *= 2
            BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample })
        }
    }

    @JvmStatic
    fun load(path: String?): Bitmap? {
        val key = keyFor(path) ?: return null
        return getOrDecode(key, path!!) { decodeForScreen(path) }
    }
}

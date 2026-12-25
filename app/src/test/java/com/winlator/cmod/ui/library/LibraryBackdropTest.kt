package com.winlator.cmod.ui.library

import android.graphics.Bitmap
import android.graphics.Color
import java.io.File
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LibraryBackdropTest {
    @Test fun missingOrBrokenBannerUsesSampledCoverAndReusesCache() {
        val file = File(RuntimeEnvironment.getApplication().cacheDir, "custom-cover.png")
        val cover = Bitmap.createBitmap(1024, 1024, Bitmap.Config.ARGB_8888)
        cover.eraseColor(Color.RED)
        file.outputStream().use { cover.compress(Bitmap.CompressFormat.PNG, 100, it) }
        cover.recycle()
        val item = LibraryItem("custom", "game.desktop", "Custom", "", file.path,
            file.path + ".missing", null, null, false, 0)
        try {
            val result = loadLibraryBackdrop(item, 1920, 1080)!!
            assertEquals(Color.RED, result.getPixel(0, 0))
            assertTrue(result.width <= 512)
            assertSame(result, loadLibraryBackdrop(item.copy(bannerPath = null), 1920, 1080))
        } finally { file.delete(); LibraryImageCache.trimArtwork() }
    }

    @Test fun cachedThumbnailIsAvailableWithoutReadingTheFileAgain() {
        val file = File(RuntimeEnvironment.getApplication().cacheDir, "cached-cover.png")
        val cover = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
        file.outputStream().use { cover.compress(Bitmap.CompressFormat.PNG, 100, it) }
        cover.recycle()
        try {
            val loaded = LibraryImageCache.loadThumbnail(file.path)!!
            assertTrue(file.delete())
            assertSame(loaded, LibraryImageCache.peekArtwork(file.path, 0, 0))
            assertNull(LibraryImageCache.loadThumbnail(file.path))
            LibraryImageCache.trimArtwork()
            assertNull(LibraryImageCache.peekArtwork(file.path, 0, 0))
        } finally { file.delete(); LibraryImageCache.trimArtwork() }
    }

    @Test fun replacedCoverIsValidatedAndReplacesTheCachedVersion() {
        val file = File(RuntimeEnvironment.getApplication().cacheDir, "replaced-cover.png")
        fun write(color: Int) {
            val image = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
            image.eraseColor(color)
            file.outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
            image.recycle()
        }
        try {
            write(Color.RED)
            val first = LibraryImageCache.loadThumbnail(file.path)!!
            val modified = file.lastModified()
            write(Color.BLUE)
            assertTrue(file.setLastModified(modified + 2000))
            val second = LibraryImageCache.loadThumbnail(file.path)!!
            assertNotSame(first, second)
            assertEquals(Color.BLUE, second.getPixel(0, 0))
            assertSame(second, LibraryImageCache.peekArtwork(file.path, 0, 0))
        } finally { file.delete(); LibraryImageCache.trimArtwork() }
    }

    @Test fun executableIconFallbackIsBorrowedWithoutCopying() {
        val icon = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888)
        val item = LibraryItem("custom", "game.desktop", "Custom", "", null, null, null, icon, false, 0)
        assertSame(icon, loadLibraryBackdrop(item, 1920, 1080))
        icon.recycle()
    }
}

package com.winlator.cmod.core

import android.content.Context
import android.net.Uri
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** Pinned data, not a background service. Called only by explicit UI actions on IO workers. */
object MsstylesCatalog {
    const val SOURCE = "https://github.com/listumps/wine_themes"
    private const val REVISION = "02f1c3f768676db5f5e28bee1ce39e9c4b3613dd"
    data class Entry(val name: String, val path: String, val sha256: String, val bytes: Long)
    val entries: List<Entry> = listOf(
        Entry("Capriccio", "Capriccio/Capriccio.msstyles", "2ee2fc6d5eaa6d53618e516edeea49d56667288fd838fe75b644b354cb12e3fe", 1069056L),
        Entry("Royale", "Royale/Royale.msstyles", "038527a0560a5d8c3dfa40e4c7a70255181da22acc010cc8b3b2a0b2494bea5e", 2703504L),
        Entry("Zune", "Zune/Zune.msstyles", "c95af747cc1b3aa47756cda32b06c926da8fe0c5b852184efdd25ae317b63a69", 1343632L),
        Entry("Ambient", "ambient/ambient.msstyles", "ae5a80474f980c2258246a007b4adfbfab7ea142d0965ad5e09f081f05de40a0", 5496832L),
        Entry("Human", "human/human.msstyles", "8d8af2221dda433a7b432a415df2f1e472827b27022b174c6f19df0148616e10", 8658944L),
        Entry("Light", "light/light.msstyles", "5bf9940a832cc855e6c75807faab324d715f0bd96ad5370dbcbb48da44c3636d", 7573504L),
        Entry("Luna", "luna/luna.msstyles", "dd8e86e5a7c19ea9fe0e34992babefe592055d68eb8659763c8300558ca5dcb4", 4190352L),
        Entry("Lunainspaqua", "lunainspaqua/lunainspaqua.msstyles", "ef002a3ab9997655efcfc7b045ff1cdd20ddb1c97947002e8c6ca3a15ca689ed", 3624960L)
    )

    suspend fun install(context: Context, entry: Entry): String {
        require(entries.contains(entry))
        val file = download(context, entry.path, entry.sha256, entry.bytes)
        try {
            currentCoroutineContext().ensureActive()
            return MsstylesStore.importFrom(context, Uri.fromFile(file), entry.name + ".msstyles")
                ?: throw IOException("Invalid theme")
        } finally { file.delete() }
    }

    private fun hex(bytes: ByteArray): String = bytes.joinToString("") { "%02x".format(it.toInt() and 255) }

    private suspend fun download(context: Context, path: String, sha256: String, limit: Long): File {
        val job = currentCoroutineContext()
        job.ensureActive()
        val directory = File(context.cacheDir, "theme-catalog").apply { if (!isDirectory && !mkdirs() && !isDirectory) throw IOException("Cache unavailable") }
        val stage = File.createTempFile("download-", ".tmp", directory)
        val connection = URL("https://raw.githubusercontent.com/listumps/wine_themes/$REVISION/$path").openConnection() as HttpURLConnection
        connection.connectTimeout = 15000
        connection.readTimeout = 15000
        connection.instanceFollowRedirects = false
        val received = MessageDigest.getInstance("SHA-256")
        try {
            if (connection.responseCode != HttpURLConnection.HTTP_OK) throw IOException("Download failed")
            connection.inputStream.buffered().use { input ->
                stage.outputStream().buffered().use { output ->
                    val buffer = ByteArray(16384)
                    var count = 0L
                    while (true) {
                        job.ensureActive()
                        val size = input.read(buffer)
                        if (size < 0) break
                        count += size
                        if (count > limit) throw IOException("Download too large")
                        received.update(buffer, 0, size)
                        output.write(buffer, 0, size)
                    }
                }
            }
            job.ensureActive()
            if (hex(received.digest()) != sha256) throw IOException("Download checksum mismatch")
            return stage
        } catch (error: Exception) { stage.delete(); throw error }
        finally { connection.disconnect() }
    }
}

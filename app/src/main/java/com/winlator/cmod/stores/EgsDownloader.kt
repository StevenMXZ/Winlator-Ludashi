package com.winlator.cmod.stores

import android.content.Context
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream

/**
 * Resumable chunked downloader and file assembler for Epic Games Store builds.
 * Persists downloaded chunks in the transfer partial folder so pause/resume works cleanly.
 */
internal object EgsDownloader {
    data class DownloadOutcome(
        val bytesDownloaded: Long,
        val launchExe: String,
        val launchCommand: String,
        val buildVersion: String
    )

    fun downloadAndAssemble(
        context: Context,
        game: StoreGame,
        upload: JSONObject,
        partialFolder: File,
        stagingFolder: File,
        onStage: (String) -> Unit,
        onTotal: (totalBytes: Long, alreadyDone: Long) -> Unit,
        onProgress: (doneBytes: Long) -> Unit
    ): DownloadOutcome {
        val meta = upload.optJSONObject("metadata") ?: error("Missing Epic build metadata")
        val manifestUrls = jsonStrings(meta.optJSONArray("manifestUrls"))
        val baseUrls = jsonStrings(meta.optJSONArray("baseUrls"))
        require(manifestUrls.isNotEmpty() && baseUrls.isNotEmpty()) { "No Epic CDN endpoints available" }

        StoreNetwork.check(context, LudashiStore.EPIC)
        val manifestCache = File(partialFolder, "build.manifest")
        val manifestBytes = if (manifestCache.isFile && manifestCache.length() > 40) {
            manifestCache.readBytes()
        } else {
            val fetched = fetchFirstWorking(context, manifestUrls)
            manifestCache.parentFile?.mkdirs()
            manifestCache.writeBytes(fetched)
            fetched
        }

        val parsed = EgsManifest.parse(manifestBytes)
        val activeFiles = parsed.files.filter { it.symlinkTarget.isEmpty() && it.path.isNotBlank() }
        val neededGuids = LinkedHashSet<String>()
        for (file in activeFiles) {
            for (slice in file.slices) neededGuids.add(slice.guid)
        }

        val chunkDir = File(partialFolder, "chunks").apply { mkdirs() }
        val totalBytes = neededGuids.sumOf { parsed.chunks[it]?.fileSize ?: 0L }.coerceAtLeast(1L)
        var doneBytes = 0L
        for (guid in neededGuids) {
            val ref = parsed.chunks[guid] ?: continue
            val cached = File(chunkDir, "$guid.chunk")
            if (cached.isFile && cached.length() > 40 && (ref.fileSize <= 0L || cached.length() == ref.fileSize)) {
                doneBytes += cached.length()
            }
        }

        onTotal(totalBytes, doneBytes)
        onStage(context.getString(com.winlator.cmod.R.string.gog_downloading))

        val rateLimit = StoreDownloadPreferences.limit(context, LudashiStore.EPIC.id)
        var cdnCursor = 0
        var lastTick = System.nanoTime()

        for (guid in neededGuids) {
            StoreNetwork.check(context, LudashiStore.EPIC)
            val ref = parsed.chunks[guid] ?: error("Manifest references missing chunk $guid")
            val dest = File(chunkDir, "$guid.chunk")
            if (dest.isFile && dest.length() > 40 && (ref.fileSize <= 0L || dest.length() == ref.fileSize)) {
                continue
            }

            val relPath = ref.relativePath(parsed.chunkSubDir)
            val chunkBytes = downloadChunkWithFallback(context, baseUrls, relPath, cdnCursor) { nextIdx ->
                cdnCursor = nextIdx
            }

            val tmp = File(chunkDir, "$guid.part")
            tmp.writeBytes(chunkBytes)
            check(tmp.renameTo(dest)) { "Could not save downloaded chunk" }

            doneBytes += chunkBytes.size.toLong()
            onProgress(doneBytes.coerceAtMost(totalBytes))

            if (rateLimit > 0L) {
                val expectedNanos = (chunkBytes.size.toLong() * 1_000_000_000L) / rateLimit
                val elapsed = System.nanoTime() - lastTick
                if (expectedNanos > elapsed) {
                    Thread.sleep((expectedNanos - elapsed) / 1_000_000L)
                }
                lastTick = System.nanoTime()
            }
        }

        onStage(context.getString(com.winlator.cmod.R.string.egs_assembling))
        val decodeCache = object : LinkedHashMap<String, ByteArray>(8, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ByteArray>?): Boolean = size > 6
        }

        for (entry in activeFiles) {
            StoreNetwork.check(context, LudashiStore.EPIC)
            val outFile = safeStorePath(stagingFolder, entry.path)
            outFile.parentFile?.mkdirs()
            FileOutputStream(outFile).use { out ->
                for (slice in entry.slices) {
                    StoreNetwork.check(context, LudashiStore.EPIC)
                    val decoded = decodeCache[slice.guid] ?: run {
                        val raw = File(chunkDir, "${slice.guid}.chunk").readBytes()
                        EgsManifest.decodeChunk(raw).also { decodeCache[slice.guid] = it }
                    }
                    val start = slice.offset.toInt()
                    val len = slice.size.toInt()
                    require(start >= 0 && len >= 0 && start + len <= decoded.size) {
                        "Chunk slice out of bounds for ${entry.path}"
                    }
                    if (len > 0) out.write(decoded, start, len)
                }
            }
        }

        return DownloadOutcome(
            bytesDownloaded = doneBytes.coerceAtLeast(totalBytes),
            launchExe = parsed.launchExe.replace('\\', '/').trimStart('/'),
            launchCommand = parsed.launchCommand,
            buildVersion = parsed.buildVersion
        )
    }

    fun retainedBytes(partialFolder: File): Long {
        val chunkDir = File(partialFolder, "chunks")
        if (!chunkDir.isDirectory) return 0L
        return chunkDir.listFiles().orEmpty()
            .filter { it.isFile && it.extension == "chunk" }
            .sumOf { it.length() }
    }

    fun clearPartial(partialFolder: File) {
        partialFolder.deleteRecursively()
    }

    private fun fetchFirstWorking(context: Context, urls: List<String>): ByteArray {
        var lastError: Exception? = null
        for (url in urls) {
            StoreNetwork.check(context, LudashiStore.EPIC)
            try {
                return StoreNetwork.bytes(context, LudashiStore.EPIC, url, max = 96 * 1024 * 1024)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                StoreNetwork.check(context, LudashiStore.EPIC)
                lastError = e
            }
        }
        throw lastError ?: IllegalStateException("Could not download Epic build manifest")
    }

    private fun downloadChunkWithFallback(
        context: Context,
        baseUrls: List<String>,
        relativePath: String,
        startIndex: Int,
        onWorkingCdn: (Int) -> Unit
    ): ByteArray {
        var lastError: Exception? = null
        val total = baseUrls.size
        for (attempt in 0 until (total * 2).coerceAtMost(6)) {
            StoreNetwork.check(context, LudashiStore.EPIC)
            val idx = (startIndex + attempt) % total
            val url = "${baseUrls[idx].trimEnd('/')}/$relativePath"
            try {
                val req = Request.Builder()
                    .url(url)
                    .header("User-Agent", EgsAuth.AGENT)
                    .get()
                    .build()
                val data = StoreNetwork.request(context, LudashiStore.EPIC, req) { resp ->
                    resp.body?.bytes() ?: error("Empty Epic chunk response")
                }
                onWorkingCdn(idx)
                return data
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                StoreNetwork.check(context, LudashiStore.EPIC)
                lastError = e
                if (attempt >= 1) Thread.sleep(250L * attempt)
            }
        }
        throw lastError ?: IllegalStateException("Failed to download chunk $relativePath")
    }

    private fun jsonStrings(array: JSONArray?): List<String> {
        if (array == null) return emptyList()
        return (0 until array.length()).mapNotNull { array.optString(it).takeIf { s -> s.isNotBlank() } }
    }
}

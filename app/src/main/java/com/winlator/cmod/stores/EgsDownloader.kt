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
        val chunkDir = File(partialFolder, "chunks").apply { mkdirs() }
        val assembledDir = File(partialFolder, "assembled").apply { mkdirs() }

        // Track remaining file references per chunk so each chunk is deleted as soon as
        // the last file referencing it is assembled, cutting peak disk usage from ~2x to ~1x.
        val fileUniqueGuids = ArrayList<Set<String>>(activeFiles.size)
        val fileExpectedSizes = LongArray(activeFiles.size)
        val remainingFileRefs = HashMap<String, Int>()
        val neededGuids = LinkedHashSet<String>()

        for (i in activeFiles.indices) {
            val entry = activeFiles[i]
            val guids = LinkedHashSet<String>()
            var expected = 0L
            for (slice in entry.slices) {
                guids.add(slice.guid)
                expected += slice.size
                neededGuids.add(slice.guid)
            }
            fileUniqueGuids.add(guids)
            fileExpectedSizes[i] = expected
            for (guid in guids) {
                remainingFileRefs[guid] = (remainingFileRefs[guid] ?: 0) + 1
            }
        }

        // Pre-compute already-assembled files and already-cached chunks for resume & space check.
        val fileAlreadyDone = BooleanArray(activeFiles.size)
        var remainingAssembleBytes = 0L
        var assembledBytes = 0L
        val assembledGuids = HashSet<String>()

        for (i in activeFiles.indices) {
            val outFile = safeStorePath(assembledDir, activeFiles[i].path)
            val expected = fileExpectedSizes[i]
            if (outFile.isFile && outFile.length() == expected) {
                fileAlreadyDone[i] = true
                assembledBytes += expected
                assembledGuids.addAll(fileUniqueGuids[i])
            } else {
                remainingAssembleBytes += expected
            }
        }

        // Fail fast before downloading gigabytes if disk cannot fit remaining game data.
        val spaceBuffer = 128L * 1024 * 1024
        val usable = partialFolder.usableSpace
        if (usable > 0L && remainingAssembleBytes > 0L && usable <= remainingAssembleBytes + spaceBuffer) {
            val neededGb = (remainingAssembleBytes + spaceBuffer) / (1024.0 * 1024.0 * 1024.0)
            val freeGb = usable / (1024.0 * 1024.0 * 1024.0)
            error(String.format(java.util.Locale.US,
                "Not enough storage space for Epic install: need %.1f GB free, have %.1f GB",
                neededGb, freeGb))
        }

        val totalDownloadBytes = neededGuids.sumOf { parsed.chunks[it]?.fileSize ?: 0L }.coerceAtLeast(1L)
        val totalAssembledEstimate = (assembledBytes + remainingAssembleBytes).coerceAtLeast(1L)
        var doneBytes = 0L
        for (guid in neededGuids) {
            val ref = parsed.chunks[guid] ?: continue
            val cached = File(chunkDir, "$guid.chunk")
            if (cached.isFile && cached.length() > 40 && (ref.fileSize <= 0L || cached.length() == ref.fileSize)) {
                doneBytes += cached.length()
            } else if (guid in assembledGuids && activeFiles.indices.none { !fileAlreadyDone[it] && guid in fileUniqueGuids[it] }) {
                doneBytes += ref.fileSize.coerceAtLeast(0L)
            }
        }

        // Release any leftover chunks referenced only by already-assembled files.
        for (i in activeFiles.indices) {
            if (!fileAlreadyDone[i]) continue
            for (guid in fileUniqueGuids[i]) {
                val left = (remainingFileRefs[guid] ?: 1) - 1
                remainingFileRefs[guid] = left
                if (left <= 0) {
                    File(chunkDir, "$guid.chunk").delete()
                }
            }
        }

        onTotal(totalDownloadBytes, doneBytes)
        onStage(context.getString(com.winlator.cmod.R.string.gog_downloading))

        val rateLimit = StoreDownloadPreferences.limit(context, LudashiStore.EPIC.id)
        var cdnCursor = 0
        var lastTick = System.nanoTime()

        val decodeCache = object : LinkedHashMap<String, ByteArray>(8, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ByteArray>?): Boolean = size > 6
        }

        // Download and assemble file-by-file, deleting chunks as soon as their last file finishes.
        for (i in activeFiles.indices) {
            if (fileAlreadyDone[i]) continue
            StoreNetwork.check(context, LudashiStore.EPIC)

            val entry = activeFiles[i]
            for (guid in fileUniqueGuids[i]) {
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
                onProgress(doneBytes.coerceAtMost(totalDownloadBytes))

                if (rateLimit > 0L) {
                    val expectedNanos = (chunkBytes.size.toLong() * 1_000_000_000L) / rateLimit
                    val elapsed = System.nanoTime() - lastTick
                    if (expectedNanos > elapsed) {
                        Thread.sleep((expectedNanos - elapsed) / 1_000_000L)
                    }
                    lastTick = System.nanoTime()
                }
            }

            val outFile = safeStorePath(assembledDir, entry.path)
            outFile.parentFile?.mkdirs()
            val partFile = File(outFile.parentFile, "${outFile.name}.ludashi-part")
            FileOutputStream(partFile).use { out ->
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
            if (outFile.exists()) outFile.delete()
            check(partFile.renameTo(outFile)) { "Could not finalize assembled file ${entry.path}" }

            // Immediately delete any chunk no longer needed by remaining files.
            for (guid in fileUniqueGuids[i]) {
                val left = (remainingFileRefs[guid] ?: 1) - 1
                remainingFileRefs[guid] = left
                if (left <= 0) {
                    decodeCache.remove(guid)
                    File(chunkDir, "$guid.chunk").delete()
                }
            }
        }

        // Move assembled directory into stagingFolder without copying bytes.
        onStage(context.getString(com.winlator.cmod.R.string.egs_assembling))
        if (stagingFolder.exists() && stagingFolder.list().isNullOrEmpty()) {
            stagingFolder.delete()
        }
        if (!assembledDir.renameTo(stagingFolder)) {
            stagingFolder.mkdirs()
            for (child in assembledDir.listFiles().orEmpty()) {
                val dest = File(stagingFolder, child.name)
                if (!child.renameTo(dest)) {
                    error("Could not move assembled Epic game files to staging")
                }
            }
        }
        chunkDir.deleteRecursively()

        return DownloadOutcome(
            bytesDownloaded = doneBytes.coerceAtLeast(totalDownloadBytes).coerceAtMost(totalAssembledEstimate.coerceAtLeast(totalDownloadBytes)),
            launchExe = parsed.launchExe.replace('\\', '/').trimStart('/'),
            launchCommand = parsed.launchCommand,
            buildVersion = parsed.buildVersion
        )
    }

    fun retainedBytes(partialFolder: File): Long {
        var total = 0L
        val chunkDir = File(partialFolder, "chunks")
        if (chunkDir.isDirectory) {
            total += chunkDir.listFiles().orEmpty()
                .filter { it.isFile && it.extension == "chunk" }
                .sumOf { it.length() }
        }
        val assembledDir = File(partialFolder, "assembled")
        if (assembledDir.isDirectory) {
            total += assembledDir.walkTopDown()
                .filter { it.isFile && !it.name.endsWith(".ludashi-part") }
                .sumOf { it.length() }
        }
        return total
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

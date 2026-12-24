package com.winlator.cmod.stores

import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import java.util.zip.Inflater

/**
 * Pure-Kotlin parser for Epic Games Store binary and JSON build manifests and .chunk payloads.
 */
internal object EgsManifest {
    private const val MANIFEST_MAGIC = 0x44BEC00C
    private const val CHUNK_MAGIC = 0xB1FE3AA2.toInt()

    data class ChunkRef(
        val guid: String,
        val hashHex: String,
        val group: Int,
        val windowSize: Long,
        val fileSize: Long
    ) {
        fun relativePath(subDir: String): String =
            "$subDir/${String.format(Locale.ROOT, "%02d", group)}/${hashHex}_$guid.chunk"
    }

    data class FileSlice(
        val guid: String,
        val offset: Long,
        val size: Long
    )

    data class FileEntry(
        val path: String,
        val symlinkTarget: String,
        val installTags: List<String>,
        val slices: List<FileSlice>
    ) {
        val totalSize: Long get() = slices.sumOf { it.size }
    }

    data class ParsedManifest(
        val appName: String,
        val buildVersion: String,
        val launchExe: String,
        val launchCommand: String,
        val chunkSubDir: String,
        val chunks: Map<String, ChunkRef>,
        val files: List<FileEntry>
    ) {
        val totalDownloadSize: Long
            get() {
                val needed = HashSet<String>()
                for (f in files) {
                    if (f.symlinkTarget.isEmpty()) {
                        for (s in f.slices) needed.add(s.guid)
                    }
                }
                return needed.sumOf { chunks[it]?.fileSize ?: 0L }
            }

        val totalInstalledSize: Long
            get() = files.filter { it.symlinkTarget.isEmpty() }.sumOf { it.totalSize }
    }

    fun parse(raw: ByteArray): ParsedManifest {
        require(raw.size >= 4) { "Empty Epic manifest" }
        val magic = ByteBuffer.wrap(raw, 0, 4).order(ByteOrder.LITTLE_ENDIAN).int
        return if (magic == MANIFEST_MAGIC) parseBinary(raw) else parseJson(String(raw, Charsets.UTF_8))
    }

    fun decodeChunk(raw: ByteArray): ByteArray {
        require(raw.size >= 41) { "Truncated Epic chunk payload" }
        val buf = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
        val magic = buf.int
        require(magic == CHUNK_MAGIC) { "Invalid Epic chunk magic: 0x${magic.toUInt().toString(16)}" }
        val version = buf.int
        val headerSize = buf.int
        val dataSize = buf.int
        buf.position(buf.position() + 16) // guid
        buf.long // rolling hash
        val storedAs = buf.get().toInt() and 0xFF
        require(headerSize in 41..raw.size) { "Invalid Epic chunk header size ($headerSize)" }
        val payloadLen = if (dataSize > 0 && headerSize + dataSize <= raw.size) dataSize else raw.size - headerSize
        val compressed = (storedAs and 0x01) != 0
        require((storedAs and 0x02) == 0) { "Encrypted Epic chunks are not supported" }
        return if (compressed) {
            inflateZlib(raw, headerSize, payloadLen)
        } else {
            raw.copyOfRange(headerSize, headerSize + payloadLen)
        }
    }

    private fun parseBinary(raw: ByteArray): ParsedManifest {
        require(raw.size >= 41) { "Truncated Epic binary manifest" }
        val hdr = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
        hdr.int // magic
        val headerSize = hdr.int
        val uncompressedSize = hdr.int
        val compressedSize = hdr.int
        hdr.position(hdr.position() + 20) // sha1
        val storedAs = hdr.get().toInt() and 0xFF
        hdr.int // version
        require(headerSize in 41..raw.size) { "Invalid Epic manifest header size" }
        require((storedAs and 0x02) == 0) { "Encrypted Epic manifests are not supported" }

        val payloadLen = if (compressedSize > 0 && headerSize + compressedSize <= raw.size) compressedSize else raw.size - headerSize
        val body = if ((storedAs and 0x01) != 0) {
            inflateZlib(raw, headerSize, payloadLen, uncompressedSize.coerceAtLeast(0))
        } else {
            raw.copyOfRange(headerSize, headerSize + payloadLen)
        }

        val reader = LittleEndianReader(body)

        // Section 1: ManifestMeta
        val metaStart = reader.pos
        val metaSize = reader.readU32().toInt()
        val metaVersion = reader.readU8()
        val featureLevel = reader.readI32()
        reader.readU8() // isFileData
        reader.readU32() // appId
        val appName = reader.readFString()
        val buildVersion = reader.readFString()
        val launchExe = reader.readFString()
        val launchCommand = reader.readFString()
        val prereqCount = reader.readU32().toInt()
        repeat(prereqCount) { reader.readFString() }
        reader.readFString() // prereqName
        reader.readFString() // prereqPath
        reader.readFString() // prereqArgs
        if (metaVersion >= 1 && reader.pos < metaStart + metaSize) {
            reader.readFString() // buildId
        }
        reader.seek(metaStart + metaSize)

        // Section 2: ChunkDataList
        val chunkStart = reader.pos
        val chunkSectionSize = reader.readU32().toInt()
        reader.readU8() // dataVersion
        val chunkCount = reader.readI32()
        require(chunkCount >= 0 && chunkCount <= 2_000_000) { "Invalid Epic chunk count: $chunkCount" }

        val guids = Array(chunkCount) { reader.readGuid() }
        val hashes = Array(chunkCount) { String.format(Locale.ROOT, "%016X", reader.readU64()) }
        reader.skip(chunkCount * 20) // SHA-1 array
        val groups = IntArray(chunkCount) { reader.readU8() }
        val windowSizes = LongArray(chunkCount) { reader.readU32() }
        val fileSizes = LongArray(chunkCount) { reader.readU64() }
        reader.seek(chunkStart + chunkSectionSize)

        val chunkMap = HashMap<String, ChunkRef>(chunkCount * 2)
        for (i in 0 until chunkCount) {
            chunkMap[guids[i]] = ChunkRef(guids[i], hashes[i], groups[i], windowSizes[i], fileSizes[i])
        }

        // Section 3: FileManifestList
        val fileStart = reader.pos
        val fileSectionSize = reader.readU32().toInt()
        reader.readU8() // dataVersion
        val fileCount = reader.readI32()
        require(fileCount >= 0 && fileCount <= 2_000_000) { "Invalid Epic file count: $fileCount" }

        val filenames = Array(fileCount) { reader.readFString() }
        val symlinks = Array(fileCount) { reader.readFString() }
        reader.skip(fileCount * 20) // file SHA-1 array
        reader.skip(fileCount) // fileMetaFlags array
        val installTags = Array(fileCount) {
            val tagCount = reader.readU32().toInt()
            List(tagCount) { reader.readFString() }
        }
        val fileSlices = Array(fileCount) {
            val partCount = reader.readU32().toInt()
            List(partCount) {
                val partStart = reader.pos
                val partSize = reader.readU32().toInt()
                val guid = reader.readGuid()
                val offset = reader.readU32()
                val size = reader.readU32()
                reader.seek(partStart + partSize)
                FileSlice(guid, offset, size)
            }
        }
        reader.seek(fileStart + fileSectionSize)

        val files = ArrayList<FileEntry>(fileCount)
        for (i in 0 until fileCount) {
            files.add(FileEntry(filenames[i], symlinks[i], installTags[i], fileSlices[i]))
        }

        return ParsedManifest(
            appName = appName,
            buildVersion = buildVersion,
            launchExe = launchExe,
            launchCommand = launchCommand,
            chunkSubDir = chunkSubDirForFeature(featureLevel),
            chunks = chunkMap,
            files = files
        )
    }

    private fun parseJson(text: String): ParsedManifest {
        val root = JSONObject(text)
        val appName = root.optString("AppNameString")
        val buildVersion = root.optString("BuildVersionString")
        val launchExe = root.optString("LaunchExe")
        val launchCommand = root.optString("LaunchCommand")
        val versionBlob = root.optString("ManifestFileVersion")
        val featureLevel = if (versionBlob.isNotBlank()) decodeDecimalBlob(versionBlob).toInt() else 18

        val hashList = root.optJSONObject("ChunkHashList") ?: JSONObject()
        val groupList = root.optJSONObject("DataGroupList") ?: JSONObject()
        val sizeList = root.optJSONObject("ChunkFilesizeList") ?: JSONObject()

        val chunkMap = HashMap<String, ChunkRef>()
        val keys = hashList.keys()
        while (keys.hasNext()) {
            val guid = keys.next().uppercase(Locale.ROOT)
            val hashVal = decodeDecimalBlob(hashList.optString(guid))
            val groupVal = groupList.optString(guid).toIntOrNull() ?: 0
            val fileSize = sizeList.optString(guid).takeIf { it.isNotBlank() }?.let(::decodeDecimalBlob) ?: 0L
            chunkMap[guid] = ChunkRef(
                guid = guid,
                hashHex = String.format(Locale.ROOT, "%016X", hashVal),
                group = groupVal,
                windowSize = 1048576L,
                fileSize = fileSize
            )
        }

        val files = mutableListOf<FileEntry>()
        val fileArr = root.optJSONArray("FileManifestList")
        if (fileArr != null) {
            for (i in 0 until fileArr.length()) {
                val fObj = fileArr.optJSONObject(i) ?: continue
                val path = fObj.optString("Filename")
                val symlink = fObj.optString("SymlinkTarget")
                val tags = mutableListOf<String>()
                fObj.optJSONArray("InstallTags")?.let { arr ->
                    for (t in 0 until arr.length()) tags.add(arr.optString(t))
                }
                val slices = mutableListOf<FileSlice>()
                fObj.optJSONArray("FileChunkParts")?.let { arr ->
                    for (p in 0 until arr.length()) {
                        val part = arr.optJSONObject(p) ?: continue
                        slices.add(
                            FileSlice(
                                guid = part.optString("Guid").uppercase(Locale.ROOT),
                                offset = decodeDecimalBlob(part.optString("Offset")),
                                size = decodeDecimalBlob(part.optString("Size"))
                            )
                        )
                    }
                }
                files.add(FileEntry(path, symlink, tags, slices))
            }
        }

        return ParsedManifest(
            appName = appName,
            buildVersion = buildVersion,
            launchExe = launchExe,
            launchCommand = launchCommand,
            chunkSubDir = chunkSubDirForFeature(featureLevel),
            chunks = chunkMap,
            files = files
        )
    }

    private fun chunkSubDirForFeature(level: Int): String = when {
        level >= 15 -> "ChunksV4"
        level >= 6 -> "ChunksV3"
        level >= 3 -> "ChunksV2"
        else -> "Chunks"
    }

    private fun decodeDecimalBlob(blob: String): Long {
        if (blob.isEmpty()) return 0L
        var value = 0L
        var shift = 0
        var i = 0
        while (i + 3 <= blob.length && shift < 64) {
            val byteVal = blob.substring(i, i + 3).toLongOrNull() ?: 0L
            value = value or ((byteVal and 0xFFL) shl shift)
            shift += 8
            i += 3
        }
        return value
    }

    private fun inflateZlib(src: ByteArray, offset: Int, length: Int, hintSize: Int = 0): ByteArray {
        val inflater = Inflater()
        try {
            inflater.setInput(src, offset, length)
            val out = ByteArrayOutputStream(if (hintSize > 0) hintSize else length * 2)
            val buf = ByteArray(32 * 1024)
            while (!inflater.finished()) {
                val n = inflater.inflate(buf)
                if (n == 0) {
                    if (inflater.needsInput() || inflater.needsDictionary()) break
                } else {
                    out.write(buf, 0, n)
                }
            }
            return out.toByteArray()
        } finally {
            inflater.end()
        }
    }

    private class LittleEndianReader(private val data: ByteArray) {
        var pos: Int = 0
            private set

        fun seek(newPos: Int) {
            require(newPos in 0..data.size) { "Manifest seek out of bounds ($newPos / ${data.size})" }
            pos = newPos
        }

        fun skip(count: Int) = seek(pos + count)

        fun readU8(): Int {
            require(pos < data.size) { "Unexpected EOF in manifest" }
            return data[pos++].toInt() and 0xFF
        }

        fun readI32(): Int {
            require(pos + 4 <= data.size) { "Unexpected EOF in manifest" }
            val v = (data[pos].toInt() and 0xFF) or
                ((data[pos + 1].toInt() and 0xFF) shl 8) or
                ((data[pos + 2].toInt() and 0xFF) shl 16) or
                ((data[pos + 3].toInt() and 0xFF) shl 24)
            pos += 4
            return v
        }

        fun readU32(): Long = readI32().toLong() and 0xFFFFFFFFL

        fun readU64(): Long {
            val lo = readU32()
            val hi = readU32()
            return lo or (hi shl 32)
        }

        fun readGuid(): String {
            val a = readU32()
            val b = readU32()
            val c = readU32()
            val d = readU32()
            return String.format(Locale.ROOT, "%08X%08X%08X%08X", a, b, c, d)
        }

        fun readFString(): String {
            val len = readI32()
            if (len == 0) return ""
            return if (len > 0) {
                require(pos + len <= data.size) { "Truncated UTF-8 FString in manifest" }
                val strLen = if (data[pos + len - 1] == 0.toByte()) len - 1 else len
                val s = String(data, pos, strLen, Charsets.UTF_8)
                pos += len
                s
            } else {
                val chars = -len
                val bytes = chars * 2
                require(pos + bytes <= data.size) { "Truncated UTF-16 FString in manifest" }
                val actualBytes = if (chars > 0 && data[pos + bytes - 2] == 0.toByte() && data[pos + bytes - 1] == 0.toByte()) bytes - 2 else bytes
                val s = String(data, pos, actualBytes, Charsets.UTF_16LE)
                pos += bytes
                s
            }
        }
    }
}

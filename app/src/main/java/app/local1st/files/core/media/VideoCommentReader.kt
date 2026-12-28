package app.local1st.files.core.media

import app.local1st.files.core.fs.SmbRandomAccessFile
import app.local1st.files.core.fs.XEntry
import app.local1st.files.core.fs.XId
import app.local1st.files.di.Graph
import java.io.RandomAccessFile
import java.nio.charset.StandardCharsets
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Reads QuickTime/iTunes and keyed MP4 comment and URL tags without decoding media or loading video payloads.
 * The reader takes positional reads, so a trailing moov atom works on both local and SMB files.
 */
internal data class Mp4FileMetadata(val comment: String? = null, val url: String? = null)

internal object Mp4CommentParser {
    private const val MAX_TAG_BYTES = 65_536
    private const val MAX_BOXES_PER_LEVEL = 4096
    private const val MAX_KEYS = 4096

    private data class Box(val type: String, val payload: Long, val end: Long)

    fun parse(length: Long, read: (Long, Int) -> ByteArray?): Mp4FileMetadata {
        if (length < 8) return Mp4FileMetadata()
        var legacyComment: String? = null
        var mdtaComment: String? = null
        var mdtaUrl: String? = null

        fun uint32(bytes: ByteArray, offset: Int = 0): Long =
            ((bytes[offset].toLong() and 0xff) shl 24) or
                ((bytes[offset + 1].toLong() and 0xff) shl 16) or
                ((bytes[offset + 2].toLong() and 0xff) shl 8) or
                (bytes[offset + 3].toLong() and 0xff)

        fun box(pos: Long, end: Long): Box? {
            if (pos < 0 || end - pos < 8) return null
            val bytes = read(pos, 8)?.takeIf { it.size == 8 } ?: return null
            val type = String(bytes, 4, 4, StandardCharsets.ISO_8859_1)
            val size32 = uint32(bytes)
            val headerSize = if (size32 == 1L) 16L else 8L
            if (end - pos < headerSize) return null
            val size = when (size32) {
                0L -> end - pos
                1L -> {
                    val extended = read(pos + 8, 8)?.takeIf { it.size == 8 } ?: return null
                    var value = 0L
                    for (byte in extended) {
                        if (value > (Long.MAX_VALUE ushr 8)) return null
                        value = (value shl 8) or (byte.toLong() and 0xff)
                    }
                    value
                }
                else -> size32
            }
            if (size < headerSize || size > end - pos) return null
            return Box(type, pos + headerSize, pos + size)
        }

        fun textData(start: Long, end: Long, requireUtf8Type: Boolean): String? {
            var pos = start
            var boxes = 0
            while (pos <= end - 8 && boxes++ < MAX_BOXES_PER_LEVEL) {
                val data = box(pos, end) ?: return null
                if (data.type == "data" && data.end - data.payload >= 8) {
                    val type = read(data.payload, 4)?.takeIf { it.size == 4 }?.let(::uint32) ?: return null
                    if (requireUtf8Type && type != 1L) return null
                    val count = data.end - data.payload - 8
                    if (count <= 0 || count > MAX_TAG_BYTES) return null
                    val payload = read(data.payload + 8, count.toInt())?.takeIf { it.size == count.toInt() } ?: return null
                    return String(payload, Charsets.UTF_8).trim().replace('\u2028', '\n').takeIf { it.isNotBlank() }
                }
                pos = data.end
            }
            return null
        }

        fun readKeys(keys: Box): List<String>? {
            if (keys.end - keys.payload < 8) return null
            val count = read(keys.payload + 4, 4)?.takeIf { it.size == 4 }?.let(::uint32) ?: return null
            if (count > MAX_KEYS) return null
            val parsed = ArrayList<String>(count.toInt())
            var keyPos = keys.payload + 8
            repeat(count.toInt()) {
                if (keys.end - keyPos < 8) return null
                val entrySize = read(keyPos, 4)?.takeIf { it.size == 4 }?.let(::uint32) ?: return null
                if (entrySize < 8 || entrySize > keys.end - keyPos) return null
                val namespace = read(keyPos + 4, 4)?.takeIf { it.size == 4 } ?: return null
                val nameLength = entrySize - 8
                val name = if (String(namespace, StandardCharsets.ISO_8859_1) == "mdta" && (nameLength == 3L || nameLength == 7L)) {
                    read(keyPos + 8, nameLength.toInt())?.takeIf { it.size == nameLength.toInt() }?.let { String(it, Charsets.UTF_8) } ?: ""
                } else ""
                parsed += name
                keyPos += entrySize
            }
            return parsed
        }

        fun parseMeta(start: Long, end: Long) {
            var pos = start
            var keysBox: Box? = null
            var ilstBox: Box? = null
            var boxes = 0
            while (pos <= end - 8 && boxes++ < MAX_BOXES_PER_LEVEL) {
                val child = box(pos, end) ?: return
                when (child.type) {
                    "keys" -> keysBox = child
                    "ilst" -> ilstBox = child
                }
                pos = child.end
            }

            val names = keysBox?.let(::readKeys)
            ilstBox?.let { ilst ->
                var itemPos = ilst.payload
                var items = 0
                while (itemPos <= ilst.end - 8 && items++ < MAX_BOXES_PER_LEVEL) {
                    val item = box(itemPos, ilst.end) ?: return
                    if (item.type == "©cmt" && legacyComment == null) {
                        legacyComment = textData(item.payload, item.end, false)
                    } else {
                        val index = item.type.toByteArray(StandardCharsets.ISO_8859_1).let { if (it.size == 4) uint32(it).takeIf { n -> n <= MAX_KEYS }?.toInt() else null }
                        val name = index?.let { names?.getOrNull(it - 1) }
                        if (name == "comment" && mdtaComment == null) mdtaComment = textData(item.payload, item.end, true)
                        if (name == "url" && mdtaUrl == null) mdtaUrl = textData(item.payload, item.end, true)
                    }
                    itemPos = item.end
                }
            }
        }

        fun walk(start: Long, end: Long, parent: String, depth: Int) {
            if (depth > 8 || start < 0 || end > length) return
            var pos = start
            var boxes = 0
            while (pos <= end - 8 && boxes++ < MAX_BOXES_PER_LEVEL) {
                val child = box(pos, end) ?: return
                when {
                    child.type == "meta" && (parent == "udta" || parent == "moov") && child.end - child.payload >= 4 -> {
                        parseMeta(child.payload + 4, child.end)
                    }
                    child.type == "moov" && parent == "root" || child.type == "udta" && parent == "moov" ->
                        walk(child.payload, child.end, child.type, depth + 1)
                }
                pos = child.end
            }
        }

        walk(0, length, "root", 0)
        return Mp4FileMetadata(legacyComment ?: mdtaComment, mdtaUrl)
    }
}

internal object VideoCommentReader {
    suspend fun read(entry: XEntry): Mp4FileMetadata? = withContext(Dispatchers.IO) {
        if (entry.isDir || entry.extension !in setOf("mp4", "m4v", "mov")) {
            return@withContext null
        }
        runCatching {
            when {
                entry.localPath != null || entry.scheme == XId.SCHEME_FILE -> {
                    RandomAccessFile(entry.localPath ?: entry.path, "r").use { file ->
                        Mp4CommentParser.parse(file.length()) { offset, count ->
                            ByteArray(count).also { bytes ->
                                file.seek(offset)
                                file.readFully(bytes)
                            }
                        }
                    }
                }
                entry.scheme == XId.SCHEME_SMB && entry.size > 0 -> {
                    SmbRandomAccessFile.open(entry.id, Graph.smbConnections).use { file ->
                        Mp4CommentParser.parse(entry.size) { offset, count ->
                            val bytes = ByteArray(count)
                            var copied = 0
                            while (copied < count) {
                                val n = file.read(offset + copied, bytes, copied, count - copied)
                                if (n <= 0) return@parse null
                                copied += n
                            }
                            bytes
                        }
                    }
                }
                else -> null
            }
        }.getOrNull()
    }
}

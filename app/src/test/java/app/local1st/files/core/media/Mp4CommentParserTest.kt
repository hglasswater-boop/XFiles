package app.local1st.files.core.media

import java.nio.charset.StandardCharsets
import org.junit.Assert.assertEquals
import org.junit.Test

class Mp4CommentParserTest {
    private fun atom(type: String, content: ByteArray): ByteArray {
        val size = (content.size + 8).toLong()
        val header = byteArrayOf(
            (size shr 24).toByte(), (size shr 16).toByte(),
            (size shr 8).toByte(), size.toByte(),
        ) + type.toByteArray(StandardCharsets.ISO_8859_1)
        return header + content
    }

    private fun tag(type: String, value: String) =
        atom(type, atom("data", ByteArray(8) + value.toByteArray(Charsets.UTF_8)))

    private fun file(comment: String? = null, description: String? = null, mdatFirst: Boolean = false): ByteArray {
        val tags = listOfNotNull(
            comment?.let { tag("©cmt", it) },
            description?.let { tag("©des", it) },
        ).fold(byteArrayOf()) { a, b -> a + b }
        val moov = atom("moov", atom("udta", atom("meta", ByteArray(4) + atom("ilst", tags))))
        val ftyp = atom("ftyp", "isom".toByteArray())
        val mdat = atom("mdat", ByteArray(100))
        return if (mdatFirst) ftyp + mdat + moov else ftyp + moov + mdat
    }

    private fun extract(bytes: ByteArray): Mp4FileMetadata = Mp4CommentParser.parse(bytes.size.toLong()) { offset, size ->
        if (offset < 0 || offset + size > bytes.size) null
        else bytes.copyOfRange(offset.toInt(), offset.toInt() + size)
    }

    @Test fun commentSupportsJapaneseAndLineBreaks() {
        assertEquals("投稿者です\nよろしく", extract(file(comment = "投稿者です\nよろしく", description = "説明")).comment)
    }

    @Test fun onlyTheGenericCommentTagCountsAsAComment() {
        assertEquals("ユーザー設定メモ", extract(file(comment = "ユーザー設定メモ")).comment)
        assertEquals(null, extract(file(description = "映像の説明文")).comment)
        assertEquals(null, extract(file()).comment)
    }

    @Test fun parsesMoovAfterMdatWithoutReadingVideoData() {
        assertEquals("末尾", extract(file(comment = "末尾", mdatFirst = true)).comment)
    }

    @Test fun ignoresInvalidBoxSizes() {
        assertEquals(Mp4FileMetadata(), extract(byteArrayOf(0, 0, 0, 1, 109, 111, 111, 118)))
    }

    private fun mdtaEntry(index: Int, value: String, dataType: Byte = 1): ByteArray =
        atom(ByteArray(4).also { it[3] = index.toByte() }.toString(Charsets.ISO_8859_1),
            atom("data", byteArrayOf(0, 0, 0, dataType, 0, 0, 0, 0) + value.toByteArray(Charsets.UTF_8)))

    private fun mdtaFile(
        comment: String,
        url: String,
        mdatFirst: Boolean = false,
        malformedIndex: Int? = null,
        legacy: String? = null,
        malformedKeys: Boolean = false,
        keysLast: Boolean = false,
        directMeta: Boolean = false,
        namespace: String = "mdta",
        dataType: Byte = 1,
    ): ByteArray {
        val names = listOf("com.example.ignored", "url", "title", "comment")
        val keyCount = if (malformedKeys) 200.toByte() else names.size.toByte()
        val keys = atom("keys", byteArrayOf(0, 0, 0, 0) + byteArrayOf(0, 0, 0, keyCount) +
            names.fold(byteArrayOf()) { acc, name ->
                val bytes = name.toByteArray(Charsets.UTF_8)
                acc + byteArrayOf(0, 0, 0, (bytes.size + 8).toByte()) + namespace.toByteArray(Charsets.ISO_8859_1) + bytes
            })
        val ilst = atom("ilst", mdtaEntry(2, url) + mdtaEntry(malformedIndex ?: 4, comment, dataType) + mdtaEntry(3, "do not use title") +
            (legacy?.let { tag("©cmt", it) } ?: byteArrayOf()))
        val meta = atom("meta", ByteArray(4) + if (keysLast) ilst + keys else keys + ilst)
        val moov = atom("moov", if (directMeta) meta else atom("udta", meta))
        val ftyp = atom("ftyp", "isom".toByteArray())
        val mdat = atom("mdat", ByteArray(128))
        return if (mdatFirst) ftyp + mdat + moov else ftyp + moov + mdat
    }

    @Test fun parsesMdtaCommentAndUrlByKeyIndexAfterUnknownKeys() {
        assertEquals(Mp4FileMetadata("This is a comment", "https://example.com/item"),
            extract(mdtaFile("This is a comment", "https://example.com/item", mdatFirst = true)))
    }

    @Test fun malformedMdtaIndexAndDescriptionLikeKeysDoNotBecomeComment() {
        assertEquals(Mp4FileMetadata(url = "https://example.com/item"),
            extract(mdtaFile("should be ignored", "https://example.com/item", malformedIndex = 9)))
    }

    @Test fun legacyCommentWinsWhenBothFormatsExist() {
        assertEquals("legacy", extract(mdtaFile("mdta", "https://example.com/item", legacy = "legacy")).comment)
    }

    @Test fun malformedKeysDoNotSuppressLegacyComment() {
        assertEquals("legacy", extract(mdtaFile("mdta", "https://example.com/item", legacy = "legacy", malformedKeys = true)).comment)
    }
    @Test fun supportsKeysAfterItemsAndDirectMoovMeta() {
        assertEquals(Mp4FileMetadata("test", "https://example.com/item"),
            extract(mdtaFile("test", "https://example.com/item", keysLast = true, directMeta = true)))
    }

    @Test fun ignoresOtherNamespacesAndNonUtf8Data() {
        assertEquals(Mp4FileMetadata(), extract(mdtaFile("test", "https://example.com/item", namespace = "abcd")))
        assertEquals(Mp4FileMetadata(url = "https://example.com/item"),
            extract(mdtaFile("test", "https://example.com/item", dataType = 2)))
    }

    @Test fun readsUrlWithoutComment() {
        assertEquals(Mp4FileMetadata(url = "https://example.com/item"),
            extract(mdtaFile("", "https://example.com/item")))
    }
}

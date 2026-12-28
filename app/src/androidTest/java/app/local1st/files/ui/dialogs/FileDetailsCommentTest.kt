package app.local1st.files.ui.dialogs

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import app.local1st.files.core.fs.SmbRandomAccessBackend
import app.local1st.files.core.fs.SmbRandomAccessBackends
import app.local1st.files.core.fs.SmbRandomAccessHandle
import app.local1st.files.core.fs.XEntry
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Rule
import org.junit.Test

class FileDetailsCommentTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun smbCommentAppearsInDetailsAfterAsyncRead() {
        val comment = "投稿者コメント\nhttps://example.com/video"
        val entry = XEntry(
            id = "smb://comment-dialog-url-test/video.mp4",
            name = "video.mp4",
            isDir = false,
            size = mp4WithComment(comment).size.toLong(),
            mime = "video/mp4",
        )

        withFixtureBackend(comment) {
            showDetailsAndWait(entry, comment)
        }
    }

    @Test
    fun smbPlainCommentAppearsInDetailsAfterAsyncRead() {
        val comment = "通常のSMBコメント"
        val entry = XEntry(
            id = "smb://comment-dialog-plain-test/video.mp4",
            name = "video.mp4",
            isDir = false,
            size = mp4WithComment(comment).size.toLong(),
            mime = "video/mp4",
        )

        withFixtureBackend(comment) {
            showDetailsAndWait(entry, comment)
        }
    }

    @Test
    fun localCommentAppearsInDetails() {
        val comment = "通常のコメント"
        val cacheDir = androidx.test.platform.app.InstrumentationRegistry
            .getInstrumentation().targetContext.cacheDir
        val file = File.createTempFile("xfiles-comment-details-", ".mp4", cacheDir)
        try {
            file.writeBytes(mp4WithComment(comment))
            val entry = XEntry(
                id = "file://${file.absolutePath}",
                name = file.name,
                isDir = false,
                size = file.length(),
                mime = "video/mp4",
                localPath = file.absolutePath,
            )
            showDetailsAndWait(entry, comment)
        } finally {
            file.delete()
        }
    }

    @Test
    fun smbMdtaCommentAndUrlAppearAsIndependentDetails() {
        val comment = "A synthetic mdta comment"
        val url = "https://example.com/item"
        val bytes = mp4WithMdta(comment, url)
        val entry = XEntry(
            id = "smb://mdta-dialog-test/video.mp4",
            name = "video.mp4",
            isDir = false,
            size = bytes.size.toLong(),
            mime = "video/mp4",
        )
        withFixtureBytes(bytes) {
            showDetailsAndWait(entry, comment, url)
        }
    }

    @Test
    fun localMdtaCommentAndUrlAppearAsIndependentDetails() {
        val comment = "Local keyed comment"
        val url = "https://example.com/local"
        val cacheDir = androidx.test.platform.app.InstrumentationRegistry
            .getInstrumentation().targetContext.cacheDir
        val file = File.createTempFile("xfiles-mdta-details-", ".mp4", cacheDir)
        try {
            file.writeBytes(mp4WithMdta(comment, url))
            showDetailsAndWait(
                XEntry(
                    id = "file://${file.absolutePath}",
                    name = file.name,
                    isDir = false,
                    size = file.length(),
                    mime = "video/mp4",
                    localPath = file.absolutePath,
                ),
                comment,
                url,
            )
        } finally {
            file.delete()
        }
    }

    private fun showDetailsAndWait(entry: XEntry, comment: String, url: String? = null) {
        var visible by mutableStateOf(true)
        compose.setContent {
            MaterialTheme {
                if (visible) FileDetailsDialog(entry = entry, onDismiss = { visible = false })
            }
        }

        val expected = "コメント: $comment"
        try {
            compose.waitUntil(timeoutMillis = 5_000) {
                compose.onAllNodesWithText(expected, substring = true)
                    .fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithText(expected, substring = true).assertExists()
            url?.let { compose.onNodeWithText("URL: $it", substring = true).assertExists() }
        } finally {
            compose.runOnIdle { visible = false }
            compose.waitForIdle()
        }
    }

    private fun withFixtureBackend(comment: String, block: () -> Unit) {
        withFixtureBytes(mp4WithComment(comment), block)
    }

    private fun withFixtureBytes(bytes: ByteArray, block: () -> Unit) {
        val installed = SmbRandomAccessBackends.installForTesting(
            SmbRandomAccessBackend { _, _ ->
                object : SmbRandomAccessHandle {
                    override val ownsReadAhead = false

                    override fun read(position: Long, buffer: ByteArray, offset: Int, length: Int): Int {
                        // A short delay exercises the dialog's initial-null then async-update path.
                        Thread.sleep(25)
                        if (position >= bytes.size) return -1
                        val count = minOf(length, bytes.size - position.toInt())
                        bytes.copyInto(buffer, offset, position.toInt(), position.toInt() + count)
                        return count
                    }

                    override fun close() = Unit
                }
            },
        )
        try {
            block()
        } finally {
            installed.close()
        }
    }

    private fun mp4WithComment(comment: String): ByteArray {
        fun box(type: String, payload: ByteArray): ByteArray {
            val typeBytes = type.toByteArray(Charsets.ISO_8859_1)
            return ByteBuffer.allocate(8 + payload.size).order(ByteOrder.BIG_ENDIAN)
                .putInt(8 + payload.size)
                .put(typeBytes)
                .put(payload)
                .array()
        }

        val data = box(
            "data",
            byteArrayOf(0, 0, 0, 1, 0, 0, 0, 0) + comment.toByteArray(Charsets.UTF_8),
        )
        val commentTag = box("©cmt", data)
        val ilst = box("ilst", commentTag)
        val meta = box("meta", byteArrayOf(0, 0, 0, 0) + ilst)
        val udta = box("udta", meta)
        return box("moov", udta)
    }

    private fun mp4WithMdta(comment: String, url: String): ByteArray {
        fun box(type: String, payload: ByteArray): ByteArray = ByteBuffer.allocate(8 + payload.size)
            .order(ByteOrder.BIG_ENDIAN).putInt(8 + payload.size)
            .put(type.toByteArray(Charsets.ISO_8859_1)).put(payload).array()

        fun key(name: String): ByteArray {
            val bytes = name.toByteArray(Charsets.UTF_8)
            return ByteBuffer.allocate(8 + bytes.size).order(ByteOrder.BIG_ENDIAN)
                .putInt(8 + bytes.size).put("mdta".toByteArray(Charsets.ISO_8859_1)).put(bytes).array()
        }

        fun item(index: Int, value: String): ByteArray {
            val type = ByteBuffer.allocate(4).order(ByteOrder.BIG_ENDIAN).putInt(index).array()
            return box(String(type, Charsets.ISO_8859_1), box("data", byteArrayOf(0, 0, 0, 1, 0, 0, 0, 0) + value.toByteArray(Charsets.UTF_8)))
        }

        val keys = box("keys", byteArrayOf(0, 0, 0, 0, 0, 0, 0, 3) + key("unknown") + key("url") + key("comment"))
        val ilst = box("ilst", item(2, url) + item(3, comment))
        val meta = box("meta", byteArrayOf(0, 0, 0, 0) + keys + ilst)
        return box("moov", box("udta", meta))
    }
}

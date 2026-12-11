package app.local1st.files.core.util

import android.graphics.Bitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.local1st.files.core.fs.XEntry
import java.io.File
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ImageClipboardTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun localImageClipPreservesOriginalBytesAndMime() {
        val file = File.createTempFile("clipboard-", ".png", context.cacheDir)
        try {
            val bitmap = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888)
            try {
                file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            } finally {
                bitmap.recycle()
            }
            val entry = XEntry("file://${file.absolutePath}", file.name, false, localPath = file.absolutePath)
            val clip = IntentUtils.imageClipboardData(context, entry)
            assertTrue(clip.description.hasMimeType("image/png"))
            assertEquals(1, clip.itemCount)
            assertNull(clip.getItemAt(0).text)
            val uri = requireNotNull(clip.getItemAt(0).uri)
            assertEquals("content", uri.scheme)
            assertArrayEquals(file.readBytes(), context.contentResolver.openInputStream(uri)!!.use { it.readBytes() })
        } finally {
            file.delete()
        }
    }

    @Test
    fun smbImageClipUsesRemoteProviderWithoutReadingNas() {
        val entry = XEntry("smb://test/folder/image.jpg", "image.jpg", false, size = 42)
        val clip = IntentUtils.imageClipboardData(context, entry)
        assertTrue(clip.description.hasMimeType("image/jpeg"))
        val uri = requireNotNull(clip.getItemAt(0).uri)
        assertEquals(context.packageName + ".remotefileprovider", uri.authority)
        assertEquals(entry.id, uri.getQueryParameter("id"))
        assertNull(clip.getItemAt(0).text)
    }

    @Test
    fun rejectsNonImagesAndUnreadableEntries() {
        val image = XEntry("smb://test/a.png", "a.png", false)
        assertTrue(IntentUtils.canCopyImage(image))
        assertFalse(IntentUtils.canCopyImage(image.copy(canRead = false)))
        assertFalse(IntentUtils.canCopyImage(image.copy(isDir = true)))
        assertFalse(IntentUtils.canCopyImage(image.copy(name = "a.txt")))
        assertFalse(IntentUtils.canCopyImage(image.copy(id = "zip:///a.zip!/a.png")))
    }
}

package app.local1st.files.ui.viewer

import app.local1st.files.core.fs.XEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CastSiblingFolderTest {
    private fun folder(name: String) = XEntry("smb://nas/$name", name, true)
    private fun video(folder: String, name: String) = XEntry("smb://nas/$folder/$name", name, false, mime = "video/mp4")
    private val a = folder("A")
    private val b = folder("B")
    private val c = folder("C")
    private val a1 = video("A", "1.mp4")
    private val a2 = video("A", "2.mp4")
    private val c1 = video("C", "1.mp4")
    private val c2 = video("C", "2.mp4")
    private val listings = mapOf(
        "smb://nas" to listOf(a, b, c),
        a.id to listOf(a2, a1),
        b.id to listOf(XEntry("smb://nas/B/image.jpg", "image.jpg", false)),
        c.id to listOf(c2, c1),
    )
    private fun resolve(entry: XEntry, mode: CastAutoAdvanceMode) =
        findCastSiblingFolder(entry, mode, { listings.getValue(it) }, { it.mime == "video/mp4" })

    @Test fun nextSkipsEmptyFolderAndPreservesSuppliedSortOrder() {
        assertEquals(listOf(c2, c1), resolve(a1, CastAutoAdvanceMode.NEXT))
    }

    @Test fun previousSkipsEmptyFolderAndPreservesSuppliedSortOrder() {
        assertEquals(listOf(a2, a1), resolve(c1, CastAutoAdvanceMode.PREVIOUS))
    }

    @Test fun neverWrapsOrCrossesShareRoot() {
        assertNull(resolve(c1, CastAutoAdvanceMode.NEXT))
        assertNull(resolve(a1, CastAutoAdvanceMode.PREVIOUS))
        assertNull(resolve(a1, CastAutoAdvanceMode.OFF))
        assertNull(resolve(XEntry("smb://nas/1.mp4", "1.mp4", false, mime = "video/mp4"), CastAutoAdvanceMode.NEXT))
    }

    @Test fun neverDescendsIntoNestedDirectories() {
        val nested = XEntry("smb://nas/B/sub", "sub", true)
        val visited = mutableListOf<String>()
        val result = findCastSiblingFolder(a1, CastAutoAdvanceMode.NEXT, {
            visited += it
            if (it == b.id) listOf(nested) else listings.getValue(it)
        }, { it.mime == "video/mp4" })
        assertEquals(listOf(c2, c1), result)
        assertEquals(listOf("smb://nas", b.id, c.id), visited)
    }
}

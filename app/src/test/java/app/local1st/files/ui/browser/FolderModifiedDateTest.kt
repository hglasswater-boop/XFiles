package app.local1st.files.ui.browser

import app.local1st.files.core.fs.XEntry
import app.local1st.files.core.util.Format
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class FolderModifiedDateTest {
    private val folder = XEntry(
        id = "smb://nas/folder",
        name = "folder",
        isDir = true,
        creationTime = 1_700_000_000_000L,
        mtime = 1_800_000_000_000L,
    )

    @Test
    fun displaysModificationTimeInsteadOfCreationTime() {
        assertEquals(Format.dateTime(folder.mtime), folderModifiedDate(folder))
        assertNotEquals(Format.dateTime(folder.creationTime), folderModifiedDate(folder))
    }

    @Test
    fun updatedModificationTimeChangesDisplayedDate() {
        val updated = folder.copy(mtime = folder.mtime + 86_400_000L)
        assertEquals(Format.dateTime(updated.mtime), folderModifiedDate(updated))
        assertNotEquals(folderModifiedDate(folder), folderModifiedDate(updated))
    }

    @Test
    fun unknownModificationTimeDoesNotFallBackToCreationTime() {
        assertEquals("", folderModifiedDate(folder.copy(mtime = 0L)))
        assertEquals("", folderModifiedDate(folder.copy(mtime = -1L)))
    }
}

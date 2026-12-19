package app.local1st.files.ui.browser

import app.local1st.files.core.fs.XEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FolderExpansionAnchorTest {
    private fun row(key: String, expanded: Boolean = false, id: String = key) = TreeNode(
        entry = XEntry(id, key, isDir = true),
        key = key,
        depth = 1,
        expanded = expanded,
        loading = false,
        guides = emptyList(),
        isLastChild = false,
    )

    @Test
    fun anchorsOpenedFolderAfterThousandsOfPrecedingRowsDisappear() {
        val before = listOf(row("a", true)) +
            List(3000) { row("a/$it") } + row("b")
        val anchor = FolderExpansionAnchor("b", before.lastIndex)
        assertNull(anchor.resolve(before))
        val after = listOf(row("a"), row("b", true), row("b/child"))
        assertEquals(1, anchor.resolve(after)?.scrollIndex)
    }

    @Test
    fun waitsForExpansionRatherThanIntermediateIndex() {
        val anchor = FolderExpansionAnchor("b", 3001)
        assertNull(anchor.resolve(listOf(row("a"), row("b"))))
        assertEquals(1, anchor.resolve(listOf(row("a"), row("b", true)))?.scrollIndex)
    }

    @Test
    fun usesExactVisualKeyEvenWhenEntryIdsAreDuplicated() {
        val anchor = FolderExpansionAnchor("second", 3001)
        val nodes = listOf(row("first", true, "same"), row("second", true, "same"))
        assertEquals(1, anchor.resolve(nodes)?.scrollIndex)
    }

    @Test
    fun normalExpansionAndMissingTargetConsumeWithoutScrolling() {
        val anchor = FolderExpansionAnchor("b", 1)
        assertEquals(
            FolderExpansionAnchor.Resolution(),
            anchor.resolve(listOf(row("a"), row("b", true))),
        )
        assertEquals(FolderExpansionAnchor.Resolution(), anchor.resolve(listOf(row("a"))))
    }
}

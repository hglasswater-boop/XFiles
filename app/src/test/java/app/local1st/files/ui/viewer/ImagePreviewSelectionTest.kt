package app.local1st.files.ui.viewer

import app.local1st.files.core.fs.XEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ImagePreviewSelectionTest {
    private val images = listOf("a", "b", "c", "d").map {
        XEntry("file:///tmp/$it.jpg", "$it.jpg", false)
    }

    @Test
    fun initialSelectionUsesRequestedIndex() {
        val result = imagePreviewSelection(images, emptyList(), 2)!!
        assertEquals(images, result.items)
        assertEquals(2, result.index)
    }

    @Test
    fun deletingFirstOrMiddleSelectsNextImage() {
        for (index in listOf(0, 1, 2)) {
            val result = imagePreviewSelection(images, listOf(images[index].id), index)!!
            assertEquals(images.filterIndexed { i, _ -> i != index }, result.items)
            assertEquals(images[index + 1], result.items[result.index])
        }
    }

    @Test
    fun deletingLastSelectsPreviousImage() {
        val result = imagePreviewSelection(images, listOf(images.last().id), 3)!!
        assertEquals(images.dropLast(1), result.items)
        assertEquals(images[2], result.items[result.index])
    }

    @Test
    fun consecutiveDeletesSkipRemovedImagesInEitherDirection() {
        val result = imagePreviewSelection(images, listOf(images[2].id, images[3].id, images[1].id), 2)!!
        assertEquals(listOf(images[0]), result.items)
        assertEquals(0, result.index)
    }

    @Test
    fun deletingOnlyRemainingImageClosesViewer() {
        assertNull(imagePreviewSelection(images, images.map { it.id }, 2))
        assertNull(imagePreviewSelection(listOf(images[0]), listOf(images[0].id), 0))
        assertNull(imagePreviewSelection(emptyList(), emptyList(), 0))
    }

    @Test
    fun unknownDeletedIdDoesNotChangeSelection() {
        val result = imagePreviewSelection(images, listOf("missing"), 1)!!
        assertEquals(images, result.items)
        assertEquals(1, result.index)
    }
}

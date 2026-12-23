package app.local1st.files.ui.viewer

import org.junit.Assert.assertEquals
import org.junit.Test

class ImageViewerGestureTest {
    @Test
    fun fitScaleUsesThreeTapZones() {
        assertEquals(ImageTapAction.Previous, imageTapAction(10f, 300, false))
        assertEquals(ImageTapAction.ToggleBars, imageTapAction(100f, 300, false))
        assertEquals(ImageTapAction.ToggleBars, imageTapAction(150f, 300, false))
        assertEquals(ImageTapAction.Next, imageTapAction(200f, 300, false))
        assertEquals(ImageTapAction.Next, imageTapAction(299f, 300, false))
    }

    @Test
    fun zoomedTapsNeverChangePage() {
        for (x in listOf(10f, 150f, 290f)) {
            assertEquals(ImageTapAction.ToggleBars, imageTapAction(x, 300, true))
        }
    }

    @Test
    fun navigationNeverWrapsOrRunsWhenBusy() {
        assertEquals(null, imageTapDestination(ImageTapAction.Previous, 0, 3, true))
        assertEquals(null, imageTapDestination(ImageTapAction.Next, 2, 3, true))
        assertEquals(null, imageTapDestination(ImageTapAction.Next, 0, 1, true))
        assertEquals(null, imageTapDestination(ImageTapAction.Next, 0, 3, false))
        assertEquals(null, imageTapDestination(ImageTapAction.ToggleBars, 1, 3, true))
        assertEquals(0, imageTapDestination(ImageTapAction.Previous, 1, 3, true))
        assertEquals(2, imageTapDestination(ImageTapAction.Next, 1, 3, true))
    }
}

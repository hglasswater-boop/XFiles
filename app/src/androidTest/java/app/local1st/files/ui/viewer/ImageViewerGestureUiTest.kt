package app.local1st.files.ui.viewer

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.click
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import app.local1st.files.core.fs.XEntry
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class ImageViewerGestureUiTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun doubleTapDoesNotAlsoNavigateAndSecondDoubleTapResetsZoom() {
        val taps = mutableListOf<ImageTapAction>()
        val zooms = mutableListOf<Boolean>()
        compose.setContent {
            MaterialTheme {
                ZoomableImagePage(
                    entry = XEntry("file:///tmp/preview.jpg", "preview.jpg", false),
                    isSettled = true,
                    interactionsEnabled = true,
                    rotation = 0,
                    onTap = { taps.add(it) },
                    onZoomChanged = { zooms.add(it) },
                )
            }
        }
        val page = compose.onNodeWithTag("image-preview-page")
        page.performTouchInput { doubleClick(Offset(width * 0.8f, height * 0.5f)) }
        compose.runOnIdle {
            assertEquals(emptyList<ImageTapAction>(), taps)
            assertEquals(true, zooms.last())
        }
        page.performTouchInput { doubleClick(Offset(width * 0.8f, height * 0.5f)) }
        compose.runOnIdle {
            assertEquals(emptyList<ImageTapAction>(), taps)
            assertEquals(false, zooms.last())
        }
        page.performTouchInput { click(Offset(width * 0.8f, height * 0.5f)) }
        compose.waitUntil(timeoutMillis = 3000) { taps.isNotEmpty() }
        compose.runOnIdle { assertEquals(listOf(ImageTapAction.Next), taps) }
    }

    @Test
    fun zoomedDoubleTapWithSmallFingerMovementResetsInsidePager() {
        val zoomed = mutableStateOf(false)
        val taps = mutableListOf<ImageTapAction>()
        var settledPage = -1
        compose.setContent {
            MaterialTheme {
                val pager = rememberPagerState { 2 }
                settledPage = pager.settledPage
                HorizontalPager(
                    state = pager,
                    userScrollEnabled = !zoomed.value,
                    modifier = Modifier.fillMaxSize().testTag("image-gesture-pager"),
                ) { index ->
                    ZoomableImagePage(
                        entry = XEntry("file:///tmp/preview-$index.jpg", "preview-$index.jpg", false),
                        isSettled = pager.settledPage == index,
                        interactionsEnabled = !pager.isScrollInProgress,
                        rotation = 0,
                        onTap = { taps.add(it) },
                        onZoomChanged = { if (pager.settledPage == index) zoomed.value = it },
                    )
                }
            }
        }
        val page = compose.onNodeWithTag("image-gesture-pager")
        page.performTouchInput { doubleClick(Offset(width * 0.8f, height * 0.5f)) }
        compose.runOnIdle { assertEquals(true, zoomed.value) }
        page.performTouchInput {
            val point = Offset(width * 0.8f, height * 0.5f)
            advanceEventTime(350)
            down(point)
            moveBy(Offset(1f, 1f))
            up()
            advanceEventTime(100)
            down(point)
            moveBy(Offset(1f, -1f))
            up()
        }
        compose.runOnIdle {
            assertEquals(false, zoomed.value)
            assertEquals(0, settledPage)
            assertEquals(emptyList<ImageTapAction>(), taps)
        }
    }
}

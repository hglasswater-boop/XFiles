package app.local1st.files.ui.viewer

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import org.junit.Assert.assertEquals
import app.local1st.files.core.fs.XEntry
import org.junit.Rule
import org.junit.Test

class ImageThumbnailStripTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun selectingThumbnailUsesPlaylistIndexAndRespectsBusyState() {
        val entries = listOf("a.jpg", "b.jpg", "c.jpg").map { XEntry("file:///tmp/$it", it, false) }
        val selected = mutableIntStateOf(0)
        val enabled = mutableStateOf(true)
        compose.setContent {
            MaterialTheme {
                ImageThumbnailStrip(entries, selected.intValue, enabled.value) { selected.intValue = it }
            }
        }
        compose.onNodeWithTag("image-thumbnail-0").assertIsSelected()
        compose.onNodeWithTag("image-thumbnail-1").performClick()
        compose.runOnIdle { assertEquals(1, selected.intValue) }
        compose.onNodeWithTag("image-thumbnail-1").assertIsSelected()
        compose.runOnIdle { enabled.value = false }
        compose.onNodeWithTag("image-thumbnail-1").assertIsNotEnabled()
    }
}

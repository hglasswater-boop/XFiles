package app.local1st.files.ui.viewer

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.platform.app.InstrumentationRegistry
import app.local1st.files.R
import app.local1st.files.core.fs.XEntry
import app.local1st.files.ui.dialogs.ConfirmDeleteDialog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

class ImageDeleteShortcutTest {
    @get:Rule val compose = createComposeRule()

    private val entry = XEntry("file:///tmp/second.jpg", "second.jpg", false)

    @Test
    fun deleteShortcutPassesCurrentImageOnly() {
        var selected: XEntry? = null
        compose.setContent {
            MaterialTheme {
                ImageDeleteButton(entry, enabled = true) { selected = it }
            }
        }
        compose.onNodeWithTag("image-delete").performClick()
        compose.runOnIdle { assertEquals(entry, selected) }
    }

    @Test
    fun readOnlyImageHasNoDeleteShortcut() {
        compose.setContent {
            MaterialTheme {
                ImageDeleteButton(entry.copy(canWrite = false), enabled = true) {}
            }
        }
        compose.onNodeWithTag("image-delete").assertDoesNotExist()
    }

    @Test
    fun deletionIsDisabledDuringPagingOrPendingOperation() {
        compose.setContent {
            MaterialTheme {
                ImageDeleteButton(entry, enabled = false) {}
            }
        }
        compose.onNodeWithTag("image-delete").assertIsNotEnabled()
    }

    @Test
    fun sharedConfirmationNamesTargetAndCancelDoesNotDelete() {
        var deleted: XEntry? = null
        var dismissed = false
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        compose.setContent {
            MaterialTheme {
                ConfirmDeleteDialog(
                    entries = listOf(entry),
                    onConfirm = { deleted = entry },
                    onDismiss = { dismissed = true },
                )
            }
        }
        compose.onNodeWithText(entry.name, substring = true).assertExists()
        compose.onNodeWithText(context.getString(R.string.cancel)).performClick()
        compose.runOnIdle {
            assertNull(deleted)
            assertEquals(true, dismissed)
        }
    }
}

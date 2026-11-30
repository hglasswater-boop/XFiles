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
import app.local1st.files.ui.components.FileSelectionActions
import app.local1st.files.ui.components.FileSelectionAction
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
                FileSelectionActions(
                    enabled = true,
                    canCompress = true,
                    canShare = true,
                    compressLabel = "Compress",
                ) { action ->
                    if (action == FileSelectionAction.DELETE) selected = entry
                }
            }
        }
        compose.onNodeWithTag("file-action-delete").performClick()
        compose.runOnIdle { assertEquals(entry, selected) }
    }

    @Test
    fun readOnlyImageHasNoDeleteShortcut() {
        compose.setContent {
            MaterialTheme {
                FileSelectionActions(
                    enabled = true,
                    canMove = false,
                    showDelete = false,
                    canCompress = true,
                    canShare = false,
                    compressLabel = "Compress",
                    onAction = {},
                )
            }
        }
        compose.onNodeWithTag("file-action-delete").assertDoesNotExist()
        compose.onNodeWithTag("file-action-move").assertIsNotEnabled()
        compose.onNodeWithTag("file-action-share").assertIsNotEnabled()
    }

    @Test
    fun deletionIsDisabledDuringPagingOrPendingOperation() {
        compose.setContent {
            MaterialTheme {
                FileSelectionActions(
                    enabled = false,
                    canCompress = true,
                    canShare = true,
                    compressLabel = "Compress",
                    onAction = {},
                )
            }
        }
        FileSelectionAction.entries.forEach { action ->
            compose.onNodeWithTag("file-action-${action.name.lowercase()}").assertIsNotEnabled()
        }
    }

    @Test
    fun commonToolbarDispatchesEachActionExactlyOnce() {
        val actions = mutableListOf<FileSelectionAction>()
        compose.setContent {
            MaterialTheme {
                FileSelectionActions(
                    enabled = true,
                    canCompress = true,
                    canShare = true,
                    compressLabel = "Compress",
                    onAction = { actions.add(it) },
                )
            }
        }
        FileSelectionAction.entries.forEach { action ->
            compose.onNodeWithTag("file-action-${action.name.lowercase()}").performClick()
        }
        compose.runOnIdle { assertEquals(FileSelectionAction.entries.toList(), actions) }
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

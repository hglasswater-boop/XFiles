package app.local1st.files.ui.viewer

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import app.local1st.files.ui.components.ImagePreviewActions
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
    fun previewShowsOnlyDeleteShareAndCast() {
        var deleted = 0
        var shared = 0
        var cast = 0
        compose.setContent {
            MaterialTheme {
                ImagePreviewActions(
                    enabled = true,
                    canDelete = true,
                    canShare = true,
                    onDelete = { deleted++ },
                    onShare = { shared++ },
                    castButton = {
                        TextButton(onClick = { cast++ }, modifier = Modifier.testTag("preview-cast")) {
                            Text("Cast")
                        }
                    },
                )
            }
        }
        listOf("copy", "move", "compress").forEach {
            compose.onNodeWithTag("file-action-$it").assertDoesNotExist()
        }
        compose.onNodeWithTag("file-action-delete").performClick()
        compose.onNodeWithTag("file-action-share").performClick()
        compose.onNodeWithTag("preview-cast").performClick()
        compose.runOnIdle {
            assertEquals(1, deleted)
            assertEquals(1, shared)
            assertEquals(1, cast)
        }
    }

    @Test
    fun readOnlyImageHasNoDeleteShortcut() {
        compose.setContent {
            MaterialTheme {
                ImagePreviewActions(true, false, false, {}, {}, {})
            }
        }
        compose.onNodeWithTag("file-action-delete").assertDoesNotExist()
        compose.onNodeWithTag("file-action-share").assertIsNotEnabled()
    }

    @Test
    fun fileActionsAreDisabledDuringPagingOrPendingOperation() {
        compose.setContent {
            MaterialTheme {
                ImagePreviewActions(false, true, true, {}, {}, {})
            }
        }
        compose.onNodeWithTag("file-action-delete").assertIsNotEnabled()
        compose.onNodeWithTag("file-action-share").assertIsNotEnabled()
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

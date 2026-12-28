package app.local1st.files.ui.dialogs

import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.semantics.SemanticsActions
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class CommentTextLinkTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun tappingCommentUrlOpensItThroughUriHandler() {
        val opened = mutableListOf<String>()
        val handler = object : UriHandler {
            override fun openUri(uri: String) {
                opened += uri
            }
        }

        composeRule.setContent {
            CompositionLocalProvider(LocalUriHandler provides handler) {
                SelectionContainer {
                    CommentText("https://example.com/path")
                }
            }
        }

        val node = composeRule.onNodeWithText("コメント: https://example.com/path")
        val layoutResults = mutableListOf<TextLayoutResult>()
        node.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layoutResults) }
        assertEquals(1, layoutResults.size)
        val plainBounds = layoutResults.single().getBoundingBox(0)
        node.performTouchInput { click(plainBounds.center) }
        composeRule.runOnIdle { assertEquals(emptyList<String>(), opened) }
        val linkStart = "コメント: ".length
        val linkBounds = layoutResults.single().getBoundingBox(linkStart + "https://example.com/path".length / 2)
        node.performTouchInput { click(Offset(linkBounds.center.x, linkBounds.center.y)) }

        composeRule.runOnIdle {
            assertEquals(listOf("https://example.com/path"), opened)
        }
    }
}

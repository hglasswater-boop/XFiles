package app.local1st.files.ui.browser

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import app.local1st.files.R
import app.local1st.files.core.search.FilenameMatchMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class PaneSearchHeaderTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun inlineSearchHeaderStaysAboveBodyAtLargeFontScaleAndCanChangeMode() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        var selected = FilenameMatchMode.SUBSTRING
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, 1.8f)) {
                MaterialTheme {
                    var mode by remember { mutableStateOf(FilenameMatchMode.SUBSTRING) }
                    Box(Modifier.width(280.dp)) {
                        PaneSearchLayout(
                            searchActive = true,
                            searchHeader = {
                                PaneSearchHeader(
                                    query = "",
                                    mode = mode,
                                    searching = false,
                                    history = emptyList(),
                                    onHistorySelect = {},
                                    onHistoryClear = {},
                                    onQueryChange = {},
                                    onModeChange = { mode = it; selected = it },
                                    onClose = {},
                                )
                            },
                        ) {
                            Box(Modifier.fillMaxSize().testTag("pane-body"))
                        }
                    }
                }
            }
        }

        fun assertNoOverlap() {
            val header = compose.onNodeWithTag("pane-search-header", useUnmergedTree = true)
                .getUnclippedBoundsInRoot()
            val body = compose.onNodeWithTag("pane-body", useUnmergedTree = true)
                .getUnclippedBoundsInRoot()
            assertTrue("Pane content must begin below the measured search header",
                body.top >= header.bottom)
        }

        val partial = context.getString(R.string.search_match_substring)
        val exact = context.getString(R.string.search_match_exact)
        val partialLabel = context.getString(R.string.search_match_mode, partial)
        assertNoOverlap()
        compose.onNodeWithText(partialLabel).performClick()
        compose.onNodeWithText(exact).performClick()
        compose.runOnIdle { assertEquals(FilenameMatchMode.EXACT, selected) }
        compose.onNodeWithText(context.getString(R.string.search_match_mode, exact)).assertExists()
        assertNoOverlap()
    }
    @Test
    fun historyCanReuseQueryAndClearWithoutChangingMatchMode() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        var query by mutableStateOf("")
        var mode by mutableStateOf(FilenameMatchMode.EXACT)
        var history by mutableStateOf(listOf("newest query", "older query"))
        compose.setContent {
            MaterialTheme {
                PaneSearchHeader(
                    query = query,
                    mode = mode,
                    searching = false,
                    history = history,
                    onHistorySelect = { query = it },
                    onHistoryClear = { history = emptyList() },
                    onQueryChange = { query = it },
                    onModeChange = { mode = it },
                    onClose = {},
                )
            }
        }

        compose.onNodeWithTag("search-history-button").performClick()
        compose.onNodeWithText("newest query").assertExists()
        compose.onNodeWithText("older query").assertExists()
        val newestTop = compose.onNodeWithText("newest query").getUnclippedBoundsInRoot().top
        val olderTop = compose.onNodeWithText("older query").getUnclippedBoundsInRoot().top
        assertTrue("Search history must be newest first", newestTop < olderTop)
        compose.onNodeWithText("newest query").performClick()
        compose.runOnIdle {
            assertEquals("newest query", query)
            assertEquals(FilenameMatchMode.EXACT, mode)
        }
        compose.onNodeWithText("newest query").assertExists()

        compose.onNodeWithTag("search-history-button").performClick()
        compose.onNodeWithText(context.getString(R.string.clear_search_history)).performClick()
        compose.runOnIdle { assertTrue(history.isEmpty()) }
        compose.onNodeWithTag("search-history-button").performClick()
        compose.onNodeWithText(context.getString(R.string.no_search_history)).assertExists()
        compose.onNodeWithText("older query").assertDoesNotExist()
    }

}

package app.local1st.files.ui.main

import app.local1st.files.core.fs.XEntry
import app.local1st.files.core.search.FilenameMatchMode
import app.local1st.files.core.search.SearchEngine
import app.local1st.files.core.search.SearchHit
import app.local1st.files.core.util.FileCategory
import app.local1st.files.ui.search.SearchPhase
import app.local1st.files.ui.search.SearchSession
import app.local1st.files.ui.viewer.ViewerRequest
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserSearchSessionTest {
    private val root = XEntry(id = "file:///tmp", name = "tmp", isDir = true)
    private fun hit(name: String, mime: String) =
        SearchHit(XEntry(id = "${root.id}/$name", name = name, isDir = false, mime = mime), root.id)

    @Test
    fun viewerRoundTripRetainsSessionAndInFlightResults() = runBlocking {
        val first = hit("report1.mp4", "video/mp4")
        val next = hit("report2.mp4", "video/mp4")
        val other = hit("report.txt", "text/plain")
        val release = CompletableDeferred<Unit>()
        val firstReady = CompletableDeferred<Unit>()
        val finished = CompletableDeferred<Unit>()
        var calls = 0
        val engine = object : SearchEngine {
            override fun search(root: XEntry, query: String, mode: FilenameMatchMode) = flow {
                calls++
                assertEquals(this@BrowserSearchSessionTest.root, root)
                assertEquals("report", query)
                assertEquals(FilenameMatchMode.PREFIX, mode)
                emit(first)
                emit(other)
                firstReady.complete(Unit)
                release.await()
                emit(next)
            }
        }
        val session = SearchSession(0, root, this, engine, "failed", { finished.complete(Unit) }, 0)
        try {
            assertEquals(FilenameMatchMode.SUBSTRING, session.matchMode)
            assertTrue(session.update("report", FilenameMatchMode.PREFIX))
            withTimeout(5000) { firstReady.await() }
            val navigation = AppNavigationState()
            val browser = navigation.backStack.single()
            val playlist = requireNotNull(session.mediaPlaylist(first.entry, FileCategory.VIDEO))
            assertEquals(listOf(first.entry), playlist)
            val viewer = navigation.navigate(AppScreen.Viewer(ViewerRequest.Media(first.entry, playlist)))
            release.complete(Unit)
            withTimeout(5000) { finished.await() }
            assertTrue(navigation.navigateBack(viewer.id))
            assertSame(browser, navigation.backStack.last())
            assertEquals("report", session.query)
            assertEquals(FilenameMatchMode.PREFIX, session.matchMode)
            assertEquals(listOf(first, other, next), session.results)
            assertEquals(SearchPhase.DONE, session.phase)
            assertEquals(1, calls)
            assertEquals(listOf(first.entry, next.entry), session.mediaPlaylist(first.entry, FileCategory.VIDEO))
            session.removeEntries(setOf(next.entry.id))
            assertEquals(listOf(first, other), session.results)
        } finally {
            session.close()
        }
    }

    @Test
    fun changingModeCancelsOldSearchAndClosingCancelsCurrentSearch() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val cancelled = CompletableDeferred<Unit>()
        val replacementStarted = CompletableDeferred<Unit>()
        val replacementCancelled = CompletableDeferred<Unit>()
        val first = hit("report1.mp4", "video/mp4")
        val engine = object : SearchEngine {
            override fun search(root: XEntry, query: String, mode: FilenameMatchMode) = flow {
                if (mode == FilenameMatchMode.SUBSTRING) {
                    try {
                        emit(first)
                        started.complete(Unit)
                        awaitCancellation()
                    } finally {
                        cancelled.complete(Unit)
                    }
                } else {
                    try {
                        replacementStarted.complete(Unit)
                        awaitCancellation()
                    } finally {
                        replacementCancelled.complete(Unit)
                    }
                }
            }
        }
        val session = SearchSession(1, root, this, engine, "failed", {}, 0)
        try {
            assertTrue(session.update("report", FilenameMatchMode.SUBSTRING))
            withTimeout(5000) { started.await() }
            assertFalse(session.update("report", FilenameMatchMode.SUBSTRING))
            assertTrue(session.update("report", FilenameMatchMode.EXACT))
            assertTrue(session.results.isEmpty())
            withTimeout(5000) { cancelled.await(); replacementStarted.await() }
            session.close()
            withTimeout(5000) { replacementCancelled.await() }
        } finally {
            session.close()
        }
    }
}

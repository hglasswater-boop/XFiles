package app.local1st.files.ui.main

import app.local1st.files.core.fs.XEntry
import app.local1st.files.core.search.FilenameMatchMode
import app.local1st.files.core.search.SearchHit
import app.local1st.files.ui.viewer.ViewerRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class AppNavigationStateTest {
    @Test
    fun browserIsPermanentRoot() {
        val navigation = AppNavigationState()

        assertFalse(navigation.navigateBack())
        assertEquals(1, navigation.backStack.size)
        assertSame(AppScreen.Browser, navigation.backStack.single().screen)
    }

    @Test
    fun navigationPushesAndPopsDestinations() {
        val navigation = AppNavigationState()
        val settings = navigation.navigate(AppScreen.Settings)
        val search = navigation.navigate(AppScreen.Search(searchRoot("example")))

        assertEquals(listOf(0L, settings.id, search.id), navigation.backStack.map { it.id })
        assertTrue(navigation.navigateBack(search.id))
        assertSame(AppScreen.Settings, navigation.backStack.last().screen)
        assertTrue(navigation.navigateBack(settings.id))
        assertSame(AppScreen.Browser, navigation.backStack.last().screen)
    }

    @Test
    fun staleCallbackCannotPopNewDestination() {
        val navigation = AppNavigationState()
        val settings = navigation.navigate(AppScreen.Settings)
        val search = navigation.navigate(AppScreen.Search(searchRoot("example")))

        assertFalse(navigation.navigateBack(settings.id))
        assertEquals(search.id, navigation.backStack.last().id)
    }

    @Test
    fun replaceTopKeepsPreviousDestinationAndGetsFreshIdentity() {
        val navigation = AppNavigationState()
        val first = navigation.navigate(AppScreen.Search(searchRoot("one")))
        val replacement = navigation.navigate(
            AppScreen.Search(searchRoot("two")),
            replaceTop = true,
        )

        assertEquals(2, navigation.backStack.size)
        assertTrue(replacement.id > first.id)
        assertEquals("two", (navigation.backStack.last().screen as AppScreen.Search).root.name)
    }


    @Test
    fun openingSearchVideoPreservesSearchEntryAndResultsOnReturn() {
        val navigation = AppNavigationState()
        val search = AppScreen.Search(searchRoot("example"))
        val original = navigation.navigate(search)
        val video = SearchHit(XEntry(id = "file:///tmp/example/a.mp4", name = "a.mp4", isDir = false, mime = "video/mp4"), search.root.id)
        val other = SearchHit(XEntry(id = "file:///tmp/example/b.mp4", name = "b.mp4", isDir = false, mime = "video/mp4"), search.root.id)
        val text = SearchHit(XEntry(id = "file:///tmp/example/a.txt", name = "a.txt", isDir = false, mime = "text/plain"), search.root.id)
        search.session.query = "a"
        search.session.matchMode = FilenameMatchMode.PREFIX
        search.session.results.addAll(listOf(video, other, text))

        assertTrue(navigation.openSearchVideo(original.id, video))
        val viewer = navigation.backStack.last()
        val request = (viewer.screen as AppScreen.Viewer).request as ViewerRequest.Media
        assertEquals(video.entry, request.entry)
        assertEquals(listOf(video.entry, other.entry), request.playlist)
        assertTrue(navigation.navigateBack(viewer.id))
        assertSame(original, navigation.backStack.last())
        assertEquals("a", search.session.query)
        assertEquals(FilenameMatchMode.PREFIX, search.session.matchMode)
        assertEquals(listOf(video, other, text), search.session.results.toList())

        assertFalse(navigation.openSearchVideo(original.id, text))
        assertSame(original, navigation.backStack.last())
        assertTrue(navigation.navigateBack(original.id))
        val fresh = AppScreen.Search(search.root)
        navigation.navigate(fresh)
        assertEquals("", fresh.session.query)
        assertTrue(fresh.session.results.isEmpty())
        assertFalse(navigation.openSearchVideo(original.id, video))
    }

    private fun searchRoot(name: String) = XEntry(
        id = "file:///tmp/$name",
        name = name,
        isDir = true,
    )
}

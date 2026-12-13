package app.local1st.files.ui.main

import app.local1st.files.core.fs.XEntry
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
        val viewer = navigation.navigate(AppScreen.Viewer(ViewerRequest.Hex(file("one"))))

        assertEquals(listOf(0L, settings.id, viewer.id), navigation.backStack.map { it.id })
        assertTrue(navigation.navigateBack(viewer.id))
        assertSame(AppScreen.Settings, navigation.backStack.last().screen)
        assertTrue(navigation.navigateBack(settings.id))
        assertSame(AppScreen.Browser, navigation.backStack.last().screen)
    }

    @Test
    fun staleCallbackCannotPopNewDestination() {
        val navigation = AppNavigationState()
        val settings = navigation.navigate(AppScreen.Settings)
        val viewer = navigation.navigate(AppScreen.Viewer(ViewerRequest.Hex(file("one"))))
        assertFalse(navigation.navigateBack(settings.id))
        assertEquals(viewer.id, navigation.backStack.last().id)
    }

    @Test
    fun replaceTopKeepsBrowserAndGetsFreshIdentity() {
        val navigation = AppNavigationState()
        val first = navigation.navigate(AppScreen.Viewer(ViewerRequest.Hex(file("one"))))
        val replacement = navigation.navigate(
            AppScreen.Viewer(ViewerRequest.Hex(file("two"))),
            replaceTop = true,
        )
        assertEquals(2, navigation.backStack.size)
        assertTrue(replacement.id > first.id)
        assertSame(AppScreen.Browser, navigation.backStack.first().screen)
        assertEquals(file("two"), (replacement.screen as AppScreen.Viewer).request.let {
            (it as ViewerRequest.Hex).entry
        })
    }

    private fun file(name: String) = XEntry(id = "file:///tmp/$name", name = name, isDir = false)
}

package app.local1st.files.ui.viewer

import app.local1st.files.core.fs.XEntry
import app.local1st.files.core.fs.XId
import app.local1st.files.core.prefs.FolderSortSpec
import app.local1st.files.core.prefs.sortFolderEntries
import app.local1st.files.di.Graph
import kotlinx.coroutines.flow.first

/** The supplied listings are already in browser order. Only inspect direct siblings. */
internal fun findCastSiblingFolder(
    current: XEntry,
    mode: CastAutoAdvanceMode,
    list: (String) -> List<XEntry>,
    isPlayableVideo: (XEntry) -> Boolean,
): List<XEntry>? {
    if (mode == CastAutoAdvanceMode.OFF || !isPlayableVideo(current)) return null
    if (current.scheme != XId.SCHEME_SMB && current.scheme != XId.SCHEME_FILE) return null
    val folder = XId.parent(current.id) ?: return null
    val parent = XId.parent(folder) ?: return null
    if (parent == "smb://" || parent == "file:///") return null
    val siblings = list(parent).filter { it.isDir && XId.parent(it.id) == parent }
    val index = siblings.indexOfFirst { it.id == folder }
    if (index < 0) return null
    val indices = if (mode == CastAutoAdvanceMode.NEXT) {
        (index + 1)..siblings.lastIndex
    } else {
        (index - 1) downTo 0
    }
    for (i in indices) {
        val sibling = siblings[i]
        val videos = list(sibling.id).filter {
            !it.isDir && XId.parent(it.id) == sibling.id && isPlayableVideo(it)
        }
        if (videos.isNotEmpty()) return videos
    }
    return null
}

/** Called from the session's background I/O lookup. */
internal suspend fun resolveCastSiblingFolder(
    current: XEntry,
    mode: CastAutoAdvanceMode,
): List<XEntry>? {
    val settings = Graph.settings
    val defaultSort = FolderSortSpec(
        settings.sortBy.first(),
        settings.sortDescending.first(),
        settings.dirsFirst.first(),
    )
    val showHidden = settings.showHidden.first()
    val overrides = Graph.folderSorts.sorts.value
    return findCastSiblingFolder(current, mode, { id ->
        val fs = Graph.fsRegistry.forId(id)
        val dir = fs.stat(id) ?: throw java.io.IOException("Cast folder unavailable")
        sortFolderEntries(
            fs.list(dir).filter { showHidden || !it.hidden },
            overrides[id] ?: defaultSort,
        )
    }, { isVideoEntry(it) && mediaUri(it) != null })
}

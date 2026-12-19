package app.local1st.files.ui.viewer

import app.local1st.files.core.fs.XEntry

internal data class ImagePreviewSelection(val items: List<XEntry>, val index: Int)

/** Retain the original order, preferring the next surviving sibling after the last deletion. */
internal fun imagePreviewSelection(
    original: List<XEntry>,
    deletedIds: List<String>,
    startIndex: Int,
): ImagePreviewSelection? {
    val removed = deletedIds.toSet()
    val remaining = original.filterNot { it.id in removed }
    if (remaining.isEmpty()) return null

    val lastDeleted = deletedIds.asReversed().firstNotNullOfOrNull { id ->
        original.indexOfFirst { it.id == id }.takeIf { it >= 0 }
    }
    val index = lastDeleted?.let { deletedIndex ->
        original.take(deletedIndex).count { it.id !in removed }
    } ?: startIndex
    return ImagePreviewSelection(remaining, index.coerceIn(0, remaining.lastIndex))
}

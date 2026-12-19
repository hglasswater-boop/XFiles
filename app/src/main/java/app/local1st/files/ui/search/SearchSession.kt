package app.local1st.files.ui.search

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.local1st.files.core.fs.XEntry
import app.local1st.files.core.fs.XId
import app.local1st.files.core.search.FilenameMatchMode
import app.local1st.files.core.search.FilenameSearchQuery
import app.local1st.files.core.search.SearchEngine
import app.local1st.files.core.search.SearchHit
import app.local1st.files.core.util.FileCategory
import app.local1st.files.core.util.FileTypes
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

enum class SearchPhase { IDLE, SEARCHING, DONE }

/** One active browser search, owned by MainViewModel rather than a pane composition. */
class SearchSession(
    val paneIndex: Int,
    val root: XEntry,
    private val scope: CoroutineScope,
    private val engine: SearchEngine,
    private val searchFailed: String,
    private val onCompleted: (String) -> Unit,
    private val debounceMillis: Long = 400L,
) {
    var query by mutableStateOf("")
        private set
    var matchMode by mutableStateOf(FilenameMatchMode.SUBSTRING)
        private set
    private val hits = mutableStateListOf<SearchHit>()
    val results: List<SearchHit> get() = hits
    var phase by mutableStateOf(SearchPhase.IDLE)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    private val scrollState = lazy { LazyListState() }
    val listState: LazyListState get() = scrollState.value
    private val removedIds = mutableSetOf<String>()
    private var job: Job? = null

    /** Updates immediately, cancelling obsolete work before debouncing the replacement walk. */
    fun update(value: String, mode: FilenameMatchMode): Boolean {
        if (value == query && mode == matchMode) return false
        val normalized = value.trim()
        val unchanged = normalized == query.trim() && mode == matchMode
        query = value
        if (unchanged) return false
        matchMode = mode
        job?.cancel()
        hits.clear()
        removedIds.clear()
        error = null
        if (scrollState.isInitialized()) listState.requestScrollToItem(0)
        if (!FilenameSearchQuery.isSearchable(normalized, mode)) {
            phase = SearchPhase.IDLE
            return true
        }
        phase = SearchPhase.SEARCHING
        job = scope.launch {
            delay(debounceMillis)
            try {
                engine.search(root, normalized, mode).collect { hit ->
                    ensureActive()
                    if (!wasRemoved(hit.entry.id)) hits.add(hit)
                }
                ensureActive()
                phase = SearchPhase.DONE
                onCompleted(normalized)
            } catch (e: IOException) {
                ensureActive()
                error = e.message ?: searchFailed
                phase = SearchPhase.DONE
            }
        }
        return true
    }

    fun mediaPlaylist(entry: XEntry, category: FileCategory): List<XEntry>? {
        if (hits.none { it.entry.id == entry.id }) return null
        return hits.map { it.entry }.filter {
            !it.isContainer && FileTypes.categoryOf(it.name, it.mime) == category
        }.distinctBy { it.id }.takeIf { entries -> entries.any { it.id == entry.id } }
    }

    fun removeEntries(ids: Set<String>) {
        if (ids.isEmpty()) return
        removedIds.addAll(ids)
        hits.removeAll { wasRemoved(it.entry.id) }
    }

    private fun wasRemoved(entryId: String): Boolean =
        generateSequence(entryId) { XId.parent(it) }.any { it in removedIds }

    fun close() {
        job?.cancel()
        job = null
    }
}

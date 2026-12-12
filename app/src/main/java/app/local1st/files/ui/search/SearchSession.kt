package app.local1st.files.ui.search

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import app.local1st.files.core.fs.XEntry
import app.local1st.files.core.search.FilenameMatchMode
import app.local1st.files.core.search.FilenameSearchQuery
import app.local1st.files.core.search.SearchEngine
import app.local1st.files.core.search.SearchHit
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch

enum class SearchPhase { IDLE, SEARCHING, DONE }

/** In-memory state owned by one search navigation entry, not its composition. */
class SearchSession {
    var query by mutableStateOf("")
    var matchMode by mutableStateOf(FilenameMatchMode.SUBSTRING)
    val results = mutableStateListOf<SearchHit>()
    var phase by mutableStateOf(SearchPhase.IDLE)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var historyVisible by mutableStateOf(true)
    val listState by lazy { LazyListState() }

    private var job: Job? = null

    @OptIn(FlowPreview::class)
    fun start(
        scope: CoroutineScope,
        root: XEntry,
        engine: SearchEngine,
        searchFailed: String,
        onCompleted: (String) -> Unit,
    ) {
        check(job == null)
        job = scope.launch {
            snapshotFlow { query.trim() to matchMode }
                .debounce(400L)
                .collectLatest { (q, mode) ->
                    results.clear()
                    error = null
                    if (!FilenameSearchQuery.isSearchable(q, mode)) {
                        phase = SearchPhase.IDLE
                        return@collectLatest
                    }
                    historyVisible = false
                    phase = SearchPhase.SEARCHING
                    try {
                        engine.search(root, q, mode)
                            .flowOn(Dispatchers.IO)
                            .collect { results.add(it) }
                        onCompleted(q)
                        phase = SearchPhase.DONE
                    } catch (e: IOException) {
                        error = e.message ?: searchFailed
                        phase = SearchPhase.DONE
                    }
                }
        }
    }

    fun close() {
        job?.cancel()
        job = null
    }
}

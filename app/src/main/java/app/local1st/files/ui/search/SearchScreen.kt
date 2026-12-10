package app.local1st.files.ui.search

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.local1st.files.R
import app.local1st.files.core.fs.XEntry
import app.local1st.files.core.fs.XId
import app.local1st.files.core.media.VideoMetadata
import app.local1st.files.core.media.VideoMetadataReader
import app.local1st.files.core.media.formatVideoDuration
import app.local1st.files.core.prefs.BrowserDisplayConfig
import app.local1st.files.core.prefs.BrowserDisplaySettings
import app.local1st.files.core.prefs.SearchHistorySettings
import app.local1st.files.core.search.FilenameMatchMode
import app.local1st.files.core.search.FilenameSearchQuery
import app.local1st.files.core.search.SearchHit
import app.local1st.files.core.thumb.RemoteFile
import app.local1st.files.core.thumb.RemoteVideoThumb
import app.local1st.files.core.thumb.VideoThumb
import app.local1st.files.core.util.FileCategory
import app.local1st.files.core.util.FileTypes
import app.local1st.files.core.util.Format
import app.local1st.files.di.Graph
import app.local1st.files.ui.browser.EntryIcon
import app.local1st.files.ui.browser.EntryIcons
import app.local1st.files.ui.components.TooltipIconButton
import app.local1st.files.ui.main.MainViewModel
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.flowOn

private const val DEBOUNCE_MS = 400L
private const val MAX_HISTORY_ITEMS = 20
private const val HISTORY_VISIBLE_ITEMS = 6
private const val HISTORY_ITEM_HEIGHT_DP = 44

private enum class SearchPhase { IDLE, SEARCHING, DONE }

/** Full-screen recursive filename search destination. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class, FlowPreview::class)
@Composable
fun SearchScreen(
    vm: MainViewModel,
    root: XEntry,
    onBack: () -> Unit,
) {
    val r = root
    val close = onBack
    val searchFailed = stringResource(R.string.search_failed)
    val display by BrowserDisplaySettings.state(Graph.appContext).collectAsState()
    val searchHistory by SearchHistorySettings.history(Graph.appContext).collectAsState()

    // Navigation 3 retains saveable entry state while another destination is on top.
    var query by rememberSaveable { mutableStateOf("") }
    var matchMode by rememberSaveable { mutableStateOf(FilenameMatchMode.SUBSTRING) }
    val results = remember { mutableStateListOf<SearchHit>() }
    var phase by remember { mutableStateOf(SearchPhase.IDLE) }
    var error by remember { mutableStateOf<String?>(null) }
    var historyVisible by remember { mutableStateOf(true) }

    val historySuggestions = remember(searchHistory, query) {
        val q = query.trim()
        searchHistory
            .asSequence()
            .filterNot { it.equals(q, ignoreCase = true) }
            .filter { q.isBlank() || it.contains(q, ignoreCase = true) }
            .take(MAX_HISTORY_ITEMS)
            .toList()
    }

    LaunchedEffect(r.id) {
        snapshotFlow { query.trim() to matchMode }
            .debounce(DEBOUNCE_MS)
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
                    Graph.searchEngine.search(r, q, mode)
                        .flowOn(Dispatchers.IO)
                        .collect { results.add(it) }
                    SearchHistorySettings.add(Graph.appContext, q)
                    phase = SearchPhase.DONE
                } catch (e: IOException) {
                    error = e.message ?: searchFailed
                    phase = SearchPhase.DONE
                }
            }
    }

    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) { focusRequester.requestFocus() }
    val keyboard = LocalSoftwareKeyboardController.current

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        Column(
            Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing),
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = {
                    query = it
                    historyVisible = true
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .focusRequester(focusRequester)
                    .onFocusChanged { historyVisible = it.isFocused },
                placeholder = {
                    Text(stringResource(
                        if (matchMode == FilenameMatchMode.SUBSTRING) R.string.search_files_hint
                        else R.string.start_search,
                    ))
                },
                leadingIcon = {
                    TooltipIconButton(
                        stringResource(R.string.close_search),
                        Icons.AutoMirrored.Outlined.ArrowBack,
                        onClick = close,
                    )
                },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        TooltipIconButton(
                            stringResource(R.string.clear_query),
                            Icons.Outlined.Close,
                            onClick = {
                                query = ""
                                historyVisible = true
                            },
                        )
                    }
                },
                singleLine = true,
                shape = CircleShape,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(
                    onSearch = {
                        historyVisible = false
                        keyboard?.hide()
                    },
                ),
            )

            SearchMatchSelector(
                mode = matchMode,
                onModeChange = { matchMode = it },
                modifier = Modifier.padding(horizontal = 16.dp),
            )

            if (historyVisible && historySuggestions.isNotEmpty()) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    tonalElevation = 2.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .padding(bottom = 8.dp),
                ) {
                    Column {
                        Text(
                            "検索履歴",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = 16.dp, top = 10.dp, bottom = 2.dp),
                        )
                        LazyColumn(
                            modifier = Modifier.heightIn(
                                max = (HISTORY_ITEM_HEIGHT_DP * HISTORY_VISIBLE_ITEMS).dp,
                            ),
                        ) {
                            items(historySuggestions, key = { it }) { historyItem ->
                                Text(
                                    historyItem,
                                    style = MaterialTheme.typography.bodyMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            query = historyItem
                                            historyVisible = false
                                            keyboard?.hide()
                                        }
                                        .padding(horizontal = 16.dp, vertical = 10.dp),
                                )
                            }
                        }
                    }
                }
            }

            Text(
                stringResource(R.string.searching_in, r.name),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 24.dp),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )

            when (phase) {
                SearchPhase.SEARCHING -> Row(
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    LoadingIndicator(Modifier.size(24.dp))
                    Spacer(Modifier.width(12.dp))
                    Text(
                        if (results.isEmpty()) stringResource(R.string.searching)
                        else stringResource(R.string.found_so_far, results.size),
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
                SearchPhase.DONE -> Text(
                    when {
                        error != null -> error.orEmpty()
                        results.size == 1 -> stringResource(R.string.one_result)
                        else -> stringResource(R.string.results, results.size)
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = if (error != null) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
                )
                SearchPhase.IDLE -> {}
            }

            if (results.isEmpty()) {
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    when (phase) {
                        SearchPhase.IDLE -> Text(
                            stringResource(
                                R.string.search_minimum_length,
                                FilenameSearchQuery.MIN_LITERAL_LENGTH,
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        SearchPhase.SEARCHING -> LoadingIndicator()
                        SearchPhase.DONE -> if (error == null) {
                            Text(
                                stringResource(R.string.no_results_for, query.trim()),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            } else {
                LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
                    items(results, key = { it.entry.id }) { hit ->
                        SearchHitRow(
                            hit = hit,
                            display = display,
                            onClick = { vm.revealSearchHit(hit.entry.id) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchMatchSelector(
    mode: FilenameMatchMode,
    onModeChange: (FilenameMatchMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    var expanded by remember { mutableStateOf(false) }
    Box(modifier) {
        TextButton(onClick = { expanded = true }) {
            Text(stringResource(R.string.search_match_mode, stringResource(mode.labelRes())))
            Text(" ▾")
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            FilenameMatchMode.entries.forEach { option ->
                DropdownMenuItem(
                    text = {
                        Text(
                            stringResource(option.labelRes()),
                            fontWeight = if (option == mode) FontWeight.Bold else FontWeight.Normal,
                        )
                    },
                    onClick = {
                        expanded = false
                        onModeChange(option)
                    },
                )
            }
        }
    }
}

private fun FilenameMatchMode.labelRes(): Int = when (this) {
    FilenameMatchMode.SUBSTRING -> R.string.search_match_substring
    FilenameMatchMode.PREFIX -> R.string.search_match_prefix
    FilenameMatchMode.SUFFIX -> R.string.search_match_suffix
    FilenameMatchMode.EXACT -> R.string.search_match_exact
}

@Composable
private fun SearchHitRow(
    hit: SearchHit,
    display: BrowserDisplayConfig,
    onClick: () -> Unit,
) {
    val entry = hit.entry
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.Top,
    ) {
        if (EntryIcons.wantsThumbnail(entry)) {
            SearchThumbnail(entry, display)
        } else {
            EntryIcon(
                entry,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(28.dp),
            )
        }
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(
                entry.name,
                style = MaterialTheme.typography.bodyLarge,
            )

            val size = Format.bytes(entry.size)
            val date = Format.dateTime(entry.mtime)
            val metadata = listOf(size, date).filter { it.isNotEmpty() }.joinToString(" · ")
            if (metadata.isNotEmpty()) {
                Text(
                    metadata,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Text(
                displayParentPath(hit.parentId),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** Uses the same local/SMB thumbnail models as the normal browser rows. */
@Composable
private fun SearchThumbnail(entry: XEntry, display: BrowserDisplayConfig) {
    val isVideo = FileTypes.categoryOf(entry.name, entry.mime) == FileCategory.VIDEO
    var loaded by remember(entry.id, entry.mtime, entry.size) { mutableStateOf(false) }
    val videoMetadata by produceState<VideoMetadata?>(
        initialValue = null,
        entry.id,
        entry.mtime,
        entry.size,
        isVideo,
    ) {
        if (isVideo) value = VideoMetadataReader.read(entry)
    }
    val width = display.thumbnailSize.widthDp.dp
    val height = display.thumbnailSize.heightDp.dp
    val durationFontSize = if (display.thumbnailSize.widthDp >= 80) 10.sp else 8.sp

    Box(
        modifier = Modifier
            .width(width)
            .height(height),
        contentAlignment = Alignment.Center,
    ) {
        if (!loaded) {
            EntryIcon(
                entry,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(28.dp),
            )
        }
        AsyncImage(
            model = when {
                entry.scheme == XId.SCHEME_SMB && isVideo -> RemoteVideoThumb(entry)
                entry.scheme == XId.SCHEME_SMB -> RemoteFile(entry)
                isVideo && entry.localPath != null -> VideoThumb(
                    path = entry.localPath,
                    mtime = entry.mtime,
                    size = entry.size,
                )
                entry.localPath != null -> File(entry.localPath)
                else -> null
            },
            contentDescription = null,
            contentScale = ContentScale.Crop,
            onState = { loaded = it is AsyncImagePainter.State.Success },
            modifier = Modifier
                .width(width)
                .height(height)
                .clip(RoundedCornerShape(8.dp)),
        )

        if (isVideo) {
            videoMetadata?.durationMs?.let { durationMs ->
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(4.dp)
                        .background(
                            Color.Black.copy(alpha = 0.72f),
                            RoundedCornerShape(4.dp),
                        )
                        .padding(horizontal = 4.dp, vertical = 2.dp),
                ) {
                    Text(
                        text = formatVideoDuration(durationMs),
                        color = Color.White,
                        fontSize = durationFontSize,
                        lineHeight = durationFontSize,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

private fun displayParentPath(parentId: String): String =
    if (XId.schemeOf(parentId) == XId.SCHEME_SMB) {
        Graph.smbConnections.displayLabelPathForId(parentId)
    } else {
        parentId.substringAfter("://")
    }

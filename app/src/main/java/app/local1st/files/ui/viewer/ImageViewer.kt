package app.local1st.files.ui.viewer

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.navigationBarsIgnoringVisibility
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BrokenImage
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.RotateRight
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.HorizontalFloatingToolbar
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import app.local1st.files.core.thumb.RemoteFile
import app.local1st.files.ui.dialogs.FileDetailsDialog
import app.local1st.files.R
import app.local1st.files.core.fs.XEntry
import app.local1st.files.core.ops.FileOp
import app.local1st.files.core.ops.OpState
import app.local1st.files.core.ops.RunningOp
import app.local1st.files.core.util.IntentUtils
import app.local1st.files.ui.components.ImagePreviewActions
import app.local1st.files.ui.dialogs.ConfirmDeleteDialog
import app.local1st.files.ui.main.MainViewModel
import app.local1st.files.di.Graph
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

private const val MIN_SCALE = 1f
private const val MAX_SCALE = 6f
private const val DOUBLE_TAP_SCALE = 2.5f
private val ImagePreviewToolbarBottomClearance = 96.dp

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun BoxScope.imagePreviewToolbarPlacement(): Modifier = Modifier
    .align(Alignment.BottomCenter)
    .windowInsetsPadding(WindowInsets.navigationBarsIgnoringVisibility)
    // Leave the existing bottom snackbar lane free without moving the message.
    .padding(bottom = ImagePreviewToolbarBottomClearance)

/** Upper bound for buffering an archive-embedded image fully into memory. */
private const val MAX_IMAGE_BYTES = 64L * 1024 * 1024

/**
 * X-plore style full-screen image browser: swipe between sibling images,
 * pinch/double-tap to zoom, side taps to navigate and center tap for chrome.
 */
@Composable
fun ImageViewer(vm: MainViewModel, items: List<XEntry>, startIndex: Int, onClose: () -> Unit) {
    var deletedIds by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
    val selection = remember(items, deletedIds, startIndex) {
        imagePreviewSelection(items, deletedIds, startIndex)
    }
    if (selection == null) {
        Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
            Text(stringResource(R.string.nothing_to_show), color = Color.White)
        }
        return
    }
    // Reset the pager and image-specific state together, so pager key retention cannot
    // keep a deleted page or select the wrong sibling when an index shifts.
    key(deletedIds) {
        ImageViewerPages(
            vm = vm,
            items = selection.items,
            startIndex = selection.index,
            onClose = onClose,
            onDeleted = { id ->
                if (id !in deletedIds) {
                    deletedIds = ArrayList(deletedIds + id)
                    if (selection.items.size == 1) onClose()
                }
            },
        )
    }
}

private data class ImageDeletion(val targetId: String, val operation: RunningOp)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class, ExperimentalLayoutApi::class)
@Composable
private fun ImageViewerPages(
    vm: MainViewModel,
    items: List<XEntry>,
    startIndex: Int,
    onClose: () -> Unit,
    onDeleted: (String) -> Unit,
) {
    val pagerState = rememberPagerState(initialPage = startIndex) { items.size }
    var barsVisible by remember { mutableStateOf(true) }
    var pendingDelete by remember { mutableStateOf<XEntry?>(null) }
    var runningDelete by remember { mutableStateOf<ImageDeletion?>(null) }
    val deletionBusy = pendingDelete != null || runningDelete != null
    LaunchedEffect(runningDelete) {
        val deletion = runningDelete ?: return@LaunchedEffect
        val result = deletion.operation.progress.first {
            it.state == OpState.DONE || it.state == OpState.FAILED || it.state == OpState.CANCELLED
        }
        if (result.state == OpState.DONE) {
            onDeleted(deletion.targetId)
        } else {
            runningDelete = null
        }
    }
    pendingDelete?.let { target ->
        ConfirmDeleteDialog(
            entries = listOf(target),
            onConfirm = {
                if (pendingDelete == target && runningDelete == null) {
                    runningDelete = ImageDeletion(target.id, Graph.opEngine.submit(FileOp.Delete(listOf(target))))
                    pendingDelete = null
                }
            },
            onDismiss = { pendingDelete = null },
        )
    }
    var currentZoomed by remember(pagerState.settledPage) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    var rotation by remember(pagerState.settledPage) { mutableStateOf(0) }
    var showDetails by remember(pagerState.settledPage) { mutableStateOf(false) }
    val interactionsEnabled = !pagerState.isScrollInProgress && !deletionBusy && !showDetails
    fun canNavigate(): Boolean = !pagerState.isScrollInProgress &&
        pendingDelete == null && runningDelete == null && !showDetails
    fun selectPage(index: Int) {
        if (canNavigate() && index in items.indices && index != pagerState.settledPage) {
            scope.launch { pagerState.animateScrollToPage(index) }
        }
    }
    if (showDetails) {
        FileDetailsDialog(items[pagerState.settledPage]) { showDetails = false }
    }

    // The overlay bar and the system bars are one piece of chrome: hiding one and leaving the other
    // would give the picture the whole screen except a strip it still cannot use.
    SystemBarsHidden(hidden = !barsVisible)

    EditionImageCastHost(items, items[pagerState.settledPage.coerceIn(0, items.lastIndex)]) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            HorizontalPager(
                state = pagerState,
                userScrollEnabled = !currentZoomed && !deletionBusy && !showDetails,
                beyondViewportPageCount = 1,
                key = { items[it].id },
                modifier = Modifier.fillMaxSize(),
            ) { page ->
                ZoomableImagePage(
                    entry = items[page],
                    isSettled = pagerState.settledPage == page,
                    interactionsEnabled = interactionsEnabled,
                    rotation = if (pagerState.settledPage == page) rotation else 0,
                    onTap = { action ->
                        if (canNavigate() && pagerState.settledPage == page) {
                            if (action == ImageTapAction.ToggleBars) {
                                barsVisible = !barsVisible
                            } else {
                                imageTapDestination(action, page, items.size, true)?.let(::selectPage)
                            }
                        }
                    },
                    onZoomChanged = { if (pagerState.settledPage == page) currentZoomed = it },
                )
            }

            AnimatedVisibility(
                visible = barsVisible,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.align(Alignment.TopCenter),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Black.copy(alpha = 0.7f), Color.Transparent),
                            ),
                        )
                        // IgnoringVisibility: the status bar is gone while the bar is hidden, and the
                        // row would otherwise fade back in at the wrong height and then jump.
                        .windowInsetsPadding(WindowInsets.statusBarsIgnoringVisibility)
                        .padding(horizontal = 4.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TooltipBox(
                        positionProvider = TooltipDefaults.rememberPlainTooltipPositionProvider(),
                        tooltip = { PlainTooltip { Text(stringResource(R.string.close)) } },
                        state = rememberTooltipState(),
                    ) {
                        IconButton(onClick = onClose) {
                            Icon(Icons.Outlined.Close, contentDescription = stringResource(R.string.close), tint = Color.White)
                        }
                    }
                    Text(
                        items[pagerState.currentPage.coerceIn(0, items.size - 1)].name,
                        color = Color.White,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(
                        enabled = interactionsEnabled,
                        onClick = { if (canNavigate()) rotation = (rotation + 90) % 360 },
                    ) {
                        Icon(Icons.Outlined.RotateRight, stringResource(R.string.image_rotate), tint = Color.White)
                    }
                    IconButton(enabled = interactionsEnabled, onClick = { if (canNavigate()) showDetails = true }) {
                        Icon(Icons.Outlined.Info, stringResource(R.string.details), tint = Color.White)
                    }
                    Text(
                        "${pagerState.currentPage + 1}/${items.size}",
                        color = Color.White,
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.padding(horizontal = 12.dp),
                    )
                }
            }
            AnimatedVisibility(
                visible = barsVisible,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = imagePreviewToolbarPlacement(),
            ) {
                val target = items[pagerState.settledPage.coerceIn(0, items.lastIndex)]
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    if (items.size > 1) {
                        ImageThumbnailStrip(items, pagerState.settledPage, interactionsEnabled, ::selectPage)
                    }
                    HorizontalFloatingToolbar(expanded = true, content = {
                        val actionsEnabled = interactionsEnabled
                        fun isCurrentTarget(): Boolean =
                            canNavigate() &&
                                items[pagerState.settledPage.coerceIn(0, items.lastIndex)].id == target.id

                        ImagePreviewActions(
                            enabled = actionsEnabled,
                            canDelete = target.canWrite,
                            canShare = IntentUtils.canExternalRead(target),
                            onDelete = {
                                if (target.canWrite && isCurrentTarget()) pendingDelete = target
                            },
                            onShare = {
                                if (isCurrentTarget() && IntentUtils.canExternalRead(target)) {
                                    vm.shareSelection(listOf(target))
                                }
                            },
                            castButton = { EditionImageCastButton() },
                        )
                    })
                }
            }
        }
    }
}

@Composable
internal fun ImageThumbnailStrip(
    entries: List<XEntry>,
    selectedPage: Int,
    enabled: Boolean,
    onSelect: (Int) -> Unit,
) {
    if (entries.size <= 1) return
    val state = rememberLazyListState(initialFirstVisibleItemIndex = (selectedPage - 1).coerceAtLeast(0))
    LaunchedEffect(selectedPage) {
        state.scrollToItem((selectedPage - 1).coerceAtLeast(0))
    }
    LazyRow(
        state = state,
        modifier = Modifier.fillMaxWidth().background(Color.Black.copy(alpha = 0.65f)),
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        items(entries.size, key = { entries[it].id }) { index ->
            val entry = entries[index]
            val isSelected = index == selectedPage
            var loaded by remember(entry.id, entry.mtime, entry.size) { mutableStateOf(false) }
            Box(
                Modifier
                    .size(width = 64.dp, height = 48.dp)
                    .border(2.dp, if (isSelected) MaterialTheme.colorScheme.primary else Color.Transparent)
                    .testTag("image-thumbnail-$index")
                    .semantics { selected = isSelected }
                    .clickable(enabled = enabled) { onSelect(index) }
                    .padding(2.dp),
                contentAlignment = Alignment.Center,
            ) {
                if (!loaded) Icon(Icons.Outlined.BrokenImage, null, tint = Color.White.copy(alpha = 0.6f))
                AsyncImage(
                    model = entry.localPath?.let(::File)
                        ?: entry.id.takeIf { entry.scheme == "content" }?.toUri()
                        ?: RemoteFile(entry),
                    contentDescription = entry.name,
                    contentScale = ContentScale.Crop,
                    onState = { loaded = it is AsyncImagePainter.State.Success },
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun ZoomableImagePage(
    entry: XEntry,
    isSettled: Boolean,
    interactionsEnabled: Boolean,
    rotation: Int,
    onTap: (ImageTapAction) -> Unit,
    onZoomChanged: (Boolean) -> Unit,
) {
    var scale by remember { mutableFloatStateOf(MIN_SCALE) }
    var offset by remember { mutableStateOf(Offset.Zero) }

    val canInteract by rememberUpdatedState(isSettled && interactionsEnabled)
    val currentTap by rememberUpdatedState(onTap)
    val zoomChanged by rememberUpdatedState(onZoomChanged)
    val previousDescription = stringResource(R.string.previous)
    val nextDescription = stringResource(R.string.next)

    LaunchedEffect(isSettled, rotation) {
        if (scale != MIN_SCALE) {
            scale = MIN_SCALE
            offset = Offset.Zero
            zoomChanged(false)
        }
    }

    fun applyTransform(newScaleRaw: Float, centroid: Offset, pan: Offset, containerSize: IntSize) {
        val newScale = newScaleRaw.coerceIn(MIN_SCALE, MAX_SCALE)
        // graphicsLayer scales around the center; keep the content point under the
        // gesture centroid fixed while scaling, then clamp panning to the content edges.
        val center = Offset(containerSize.width / 2f, containerSize.height / 2f)
        val d = centroid - center
        val ratio = newScale / scale
        val unclamped = d + pan - (d - offset) * ratio
        val maxX = containerSize.width * (newScale - 1f) / 2f
        val maxY = containerSize.height * (newScale - 1f) / 2f
        scale = newScale
        offset = Offset(unclamped.x.coerceIn(-maxX, maxX), unclamped.y.coerceIn(-maxY, maxY))
        zoomChanged(newScale > MIN_SCALE)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .testTag("image-preview-page")
            .semantics {
                if (isSettled && interactionsEnabled && scale == MIN_SCALE) {
                    customActions = listOf(
                        CustomAccessibilityAction(previousDescription) { currentTap(ImageTapAction.Previous); true },
                        CustomAccessibilityAction(nextDescription) { currentTap(ImageTapAction.Next); true },
                    )
                }
            }
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { tap -> if (canInteract) currentTap(imageTapAction(tap.x, size.width, scale > MIN_SCALE)) },
                    onDoubleTap = { tap ->
                        if (!canInteract) return@detectTapGestures
                        if (scale > MIN_SCALE) {
                            scale = MIN_SCALE
                            offset = Offset.Zero
                            zoomChanged(false)
                        } else {
                            applyTransform(DOUBLE_TAP_SCALE, tap, Offset.Zero, size)
                        }
                    },
                )
            }
            .pointerInput(Unit) {
                // detectTransformGestures would consume one-finger pans and kill pager
                // swipes at scale 1, so transforms are detected manually and consumed
                // only while pinching or already zoomed.
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    var pinching = false
                    var panning = false
                    var accumulatedPan = Offset.Zero
                    do {
                        val event = awaitPointerEvent()
                        pinching = pinching || event.changes.count { it.pressed } > 1
                        if (canInteract) {
                            var pan = event.calculatePan()
                            // Do not steal a tap because of sub-slop finger jitter.
                            // At fit scale the pager still owns one-finger swipes.
                            if (!pinching && !panning && scale > MIN_SCALE) {
                                accumulatedPan += pan
                                if (accumulatedPan.getDistance() > viewConfiguration.touchSlop) {
                                    panning = true
                                    pan = accumulatedPan
                                }
                            }
                            if (pinching || panning) {
                                val centroid = event.calculateCentroid()
                                if (centroid.isSpecified) {
                                    applyTransform(scale * event.calculateZoom(), centroid, pan, size)
                                }
                                event.changes.forEach { it.consume() }
                            }
                        }
                    } while (event.changes.any { it.pressed })
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        val imageModifier = Modifier
            .fillMaxSize()
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                translationX = offset.x
                translationY = offset.y
            }
            .layout { measurable, constraints ->
                // Swap the fitted viewport for quarter turns, then center the rotated content.
                val width = constraints.maxWidth
                val height = constraints.maxHeight
                val child = measurable.measure(
                    if (rotation % 180 != 0) Constraints.fixed(height, width) else constraints,
                )
                layout(width, height) {
                    child.place((width - child.width) / 2, (height - child.height) / 2)
                }
            }
            .graphicsLayer { rotationZ = rotation.toFloat() }
        val localPath = entry.localPath
        val contentUri = entry.id.takeIf { entry.scheme == "content" }?.toUri()
        var attempt by remember(entry.id) { mutableStateOf(0) }
        var decodeFailed by remember(entry.id, attempt) { mutableStateOf(false) }
        if (localPath != null || contentUri != null) {
            key(attempt) {
                AsyncImage(
                    model = localPath?.let(::File) ?: contentUri,
                contentDescription = entry.name,
                contentScale = ContentScale.Fit,
                modifier = imageModifier,
                onState = { decodeFailed = it is AsyncImagePainter.State.Error },
                )
            }
        } else {
            val loaded by produceState<Result<ByteArray>?>(initialValue = null, entry.id, attempt) {
                value = null
                value = withContext(Dispatchers.IO) {
                    runCatching {
                        // Cap in-memory decode: an archive member has no localPath, so it is
                        // buffered whole. Refuse absurd sizes instead of OOM-crashing.
                        if (entry.size > MAX_IMAGE_BYTES) throw IOException("Image too large to preview")
                        Graph.fsRegistry.forId(entry.id).openIn(entry).use { input ->
                            val out = java.io.ByteArrayOutputStream()
                            val chunk = ByteArray(64 * 1024)
                            var total = 0L
                            while (true) {
                                ensureActive()
                                val n = input.read(chunk)
                                if (n < 0) break
                                total += n
                                if (total > MAX_IMAGE_BYTES) throw IOException("Image too large to preview")
                                out.write(chunk, 0, n)
                            }
                            out.toByteArray()
                        }
                    }.onFailure { if (it is CancellationException || it is Error) throw it }
                }
            }
            when (val result = loaded) {
                null -> LoadingIndicator(color = Color.White)
                else -> result.fold(
                    onSuccess = { bytes ->
                        AsyncImage(
                            model = bytes,
                            contentDescription = entry.name,
                            contentScale = ContentScale.Fit,
                            modifier = imageModifier,
                            onState = { decodeFailed = it is AsyncImagePainter.State.Error },
                        )
                    },
                    onFailure = { e ->
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(
                                Icons.Outlined.BrokenImage,
                                contentDescription = null,
                                tint = Color.White.copy(alpha = 0.7f),
                            )
                            Text(
                                e.message ?: stringResource(R.string.cannot_load, entry.name),
                                color = Color.White.copy(alpha = 0.7f),
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.padding(top = 8.dp),
                            )
                            TextButton(onClick = { attempt++ }) { Text(stringResource(R.string.image_retry)) }
                        }
                    },
                )
            }
        }
        if (decodeFailed) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(Icons.Outlined.BrokenImage, null, tint = Color.White)
                Text(stringResource(R.string.cannot_load, entry.name), color = Color.White)
                TextButton(onClick = { attempt++ }) { Text(stringResource(R.string.image_retry)) }
            }
        }
    }
}

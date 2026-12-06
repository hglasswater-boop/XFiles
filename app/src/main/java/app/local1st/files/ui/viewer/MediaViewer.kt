package app.local1st.files.ui.viewer

import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import androidx.activity.ComponentActivity
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.SkipNext
import androidx.compose.material.icons.outlined.SkipPrevious
import androidx.compose.material.icons.outlined.ViewAgenda
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.app.PictureInPictureModeChangedInfo
import androidx.core.net.toUri
import androidx.core.util.Consumer
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.media3.common.C
import androidx.media3.common.DeviceInfo
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.cast.MediaRouteButton
import app.local1st.files.R
import app.local1st.files.core.fs.XEntry
import app.local1st.files.core.fs.XId
import app.local1st.files.core.prefs.VideoResumeStore
import app.local1st.files.core.util.FileCategory
import app.local1st.files.core.util.FileTypes
import app.local1st.files.ui.components.TooltipIconButton
import app.local1st.files.ui.dialogs.FileDetailsDialog
import java.io.File
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

/**
 * media3 playback: PlayerView for video, an Expressive card UI for audio.
 * Local files use Media3's normal file source; smb:// uses random-access reads so large remote
 * media can stream and seek without a local copy.
 */
@androidx.annotation.OptIn(UnstableApi::class)
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun MediaViewer(entry: XEntry, playlist: List<XEntry>, onClose: () -> Unit) {
    val playable = remember(entry.id, playlist) {
        playlist.ifEmpty { listOf(entry) }.filter { mediaUri(it) != null }
    }
    if (playable.isEmpty()) {
        Column(
            Modifier.fillMaxSize().padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(stringResource(R.string.cannot_play, entry.name), style = MaterialTheme.typography.titleMedium)
            Text(
                stringResource(R.string.only_local_files_playable),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 8.dp),
            )
            TextButton(onClick = onClose, modifier = Modifier.padding(top = 16.dp)) {
                Text(stringResource(R.string.close))
            }
        }
        return
    }

    val context = LocalContext.current
    val startIndex = remember(playable, entry.id) {
        playable.indexOfFirst { it.id == entry.id }.coerceAtLeast(0)
    }
    val mediaItems = remember(playable) { playable.map(::buildViewerMediaItem) }
    val viewerOwner = remember(entry.id, playable) { Any() }
    val castSession = remember(playable, mediaItems, startIndex, viewerOwner) {
        CastPlaybackSessionManager.acquire(
            context = context,
            entries = playable,
            mediaItems = mediaItems,
            startIndex = startIndex,
            viewerOwner = viewerOwner,
        )
    }
    val localPlayer = castSession.localPlayer
    val player = castSession.player
    val autoAdvanceMode by CastPlaybackSessionManager.autoAdvanceMode.collectAsStateWithLifecycle()
    val activeCastPlayback by CastPlaybackSessionManager.activePlayback.collectAsStateWithLifecycle()

    var currentIndex by remember(player, viewerOwner) {
        mutableIntStateOf(player.currentMediaItemIndex.coerceIn(0, castSession.entries.lastIndex))
    }
    var lastLocalIndex by remember(player, viewerOwner) { mutableIntStateOf(currentIndex) }
    var castHandoffTargetIndex by remember(player, viewerOwner) { mutableStateOf<Int?>(null) }
    var playing by remember(player, viewerOwner) { mutableStateOf(player.isPlaying) }
    var metadata by remember(player, viewerOwner) { mutableStateOf(player.mediaMetadata) }
    var hasPrevious by remember(player, viewerOwner) { mutableStateOf(player.hasPreviousMediaItem()) }
    var hasNext by remember(player, viewerOwner) { mutableStateOf(player.hasNextMediaItem()) }
    var remotePlayback by remember(player, viewerOwner) {
        mutableStateOf(player.deviceInfo.playbackType == DeviceInfo.PLAYBACK_TYPE_REMOTE)
    }

    DisposableEffect(player, viewerOwner) {
        val listener = object : Player.Listener {
            override fun onEvents(p: Player, events: Player.Events) {
                if (!CastPlaybackSessionManager.isViewerOwner(castSession, viewerOwner)) return
                val reportedIndex = p.currentMediaItemIndex.coerceIn(0, castSession.entries.lastIndex)
                val isRemoteNow = p.deviceInfo.playbackType == DeviceInfo.PLAYBACK_TYPE_REMOTE
                val handoffTarget = when {
                    isRemoteNow && !remotePlayback -> lastLocalIndex.also {
                        castHandoffTargetIndex = it
                    }
                    isRemoteNow -> castHandoffTargetIndex
                    else -> null
                }
                val expectedMediaId = handoffTarget?.let { castSession.entries.getOrNull(it)?.id }
                val handoffPending = handoffTarget != null &&
                    expectedMediaId != null &&
                    p.currentMediaItem?.mediaId != expectedMediaId

                if (handoffPending) {
                    currentIndex = handoffTarget
                } else {
                    castHandoffTargetIndex = null
                    currentIndex = reportedIndex
                    metadata = p.mediaMetadata
                    if (!isRemoteNow) lastLocalIndex = reportedIndex
                }
                playing = p.isPlaying
                hasPrevious = p.hasPreviousMediaItem()
                hasNext = p.hasNextMediaItem()

                if (p.playbackState == Player.STATE_ENDED) {
                    castSession.entries.getOrNull(p.currentMediaItemIndex)
                        ?.takeIf(::isVideoEntry)
                        ?.let { VideoResumeStore.clear(context, it.id) }
                }
            }

            override fun onDeviceInfoChanged(deviceInfo: DeviceInfo) {
                if (!CastPlaybackSessionManager.isViewerOwner(castSession, viewerOwner)) return
                val isRemoteNow = deviceInfo.playbackType == DeviceInfo.PLAYBACK_TYPE_REMOTE
                if (isRemoteNow) {
                    val targetIndex = lastLocalIndex.coerceIn(0, castSession.entries.lastIndex)
                    val expectedMediaId = castSession.entries[targetIndex].id
                    castHandoffTargetIndex = targetIndex.takeIf {
                        player.currentMediaItem?.mediaId != expectedMediaId
                    }
                    currentIndex = targetIndex
                } else {
                    castHandoffTargetIndex = null
                    val reportedIndex = player.currentMediaItemIndex.coerceIn(0, castSession.entries.lastIndex)
                    currentIndex = reportedIndex
                    lastLocalIndex = reportedIndex
                    metadata = player.mediaMetadata
                }
                remotePlayback = isRemoteNow
            }
        }
        player.addListener(listener)
        onDispose {
            if (CastPlaybackSessionManager.isViewerOwner(castSession, viewerOwner)) {
                saveCurrentVideoResume(context, castSession.entries, player)
            }
            player.removeListener(listener)
            CastPlaybackSessionManager.releaseViewer(castSession, viewerOwner)
        }
    }

    val remoteEntry = activeCastPlayback?.entry?.takeIf { remotePlayback && it.id in castSession.entryIds }
    val currentEntry = remoteEntry ?: castSession.entries[currentIndex.coerceIn(0, castSession.entries.lastIndex)]
    LaunchedEffect(player, currentEntry.id, viewerOwner) {
        val resumeEntry = currentEntry
        if (!isVideoEntry(resumeEntry) ||
            !isMatchingPlaybackMediaId(resumeEntry.id, player.currentMediaItem?.mediaId)
        ) return@LaunchedEffect

        val requestedStartMs = VideoResumeStore.consumeRequestedStart(resumeEntry.id)
        if (requestedStartMs != null) {
            player.seekTo(requestedStartMs)
        } else {
            val resumeMs = VideoResumeStore.load(context, resumeEntry.id)
            if (resumeMs > player.currentPosition + VIDEO_RESUME_RESTORE_TOLERANCE_MS) {
                player.seekTo(resumeMs)
            }
        }

        while (isActive) {
            delay(VIDEO_RESUME_SAVE_INTERVAL_MS)
            if (!CastPlaybackSessionManager.isViewerOwner(castSession, viewerOwner) ||
                !isMatchingPlaybackMediaId(resumeEntry.id, player.currentMediaItem?.mediaId)
            ) break
            saveVideoResume(context, resumeEntry, player)
        }
    }

    val isVideo = isVideoEntry(currentEntry)
    var detailsOpen by remember(currentEntry.id) { mutableStateOf(false) }

    if (isVideo) {
        if (remotePlayback) {
            CastRemoteControls(
                player = player,
                entry = currentEntry,
                playing = activeCastPlayback?.playing ?: playing,
                hasPrevious = activeCastPlayback?.hasPrevious ?: hasPrevious,
                hasNext = activeCastPlayback?.hasNext ?: hasNext,
                autoAdvanceMode = autoAdvanceMode,
                onAutoAdvanceModeChange = CastPlaybackSessionManager::setAutoAdvanceMode,
                onClose = onClose,
                onDetails = { detailsOpen = true },
            )
        } else {
            val playerOrientation = LocalConfiguration.current.orientation
            val density = LocalDensity.current
            val storyboardCollapsedHeight = 126.dp
            val storyboardExpandedHeight = 252.dp
            var finePreviewVisible by remember(currentEntry.id, playerOrientation) {
                mutableStateOf(false)
            }
            var finePreviewDismissSignal by remember(currentEntry.id) {
                mutableIntStateOf(0)
            }
            var landscapeStoryboardVisible by remember(currentEntry.id, playerOrientation) {
                mutableStateOf(true)
            }
            val storyboardHeight by animateDpAsState(
                targetValue = if (finePreviewVisible) storyboardExpandedHeight else storyboardCollapsedHeight,
                animationSpec = spring(dampingRatio = 0.8f, stiffness = 360f),
                label = "storyboardHeight",
            )
            val inPictureInPicture = rememberViewerPictureInPictureMode()
            var viewerBottomInRootPx by remember(currentEntry.id) {
                mutableFloatStateOf(Float.NaN)
            }
            var controlsTopInRootPx by remember(currentEntry.id) {
                mutableFloatStateOf(Float.NaN)
            }
            var portraitControlsRestingClearancePx by remember(currentEntry.id) {
                mutableFloatStateOf(Float.NaN)
            }
            LaunchedEffect(
                viewerBottomInRootPx,
                controlsTopInRootPx,
                playerOrientation,
                inPictureInPicture,
                portraitControlsRestingClearancePx,
            ) {
                if (
                    !inPictureInPicture &&
                    playerOrientation != Configuration.ORIENTATION_LANDSCAPE &&
                    portraitControlsRestingClearancePx.isNaN() &&
                    viewerBottomInRootPx.isFinite() &&
                    controlsTopInRootPx.isFinite()
                ) {
                    val measured = viewerBottomInRootPx - controlsTopInRootPx
                    if (measured > 0f) {
                        portraitControlsRestingClearancePx = measured
                    }
                }
            }

            val storyboardBottomClearance = if (portraitControlsRestingClearancePx.isFinite()) {
                with(density) { portraitControlsRestingClearancePx.toDp() }
            } else {
                PLAYER_STORYBOARD_FALLBACK_BOTTOM_CLEARANCE_DP.dp
            }
            LocalVideoPlayerLayout(
                inPictureInPicture = inPictureInPicture,
                storyboardHeight = storyboardHeight,
                storyboardBottomClearance = storyboardBottomClearance,
                finePreviewVisible = finePreviewVisible,
                landscapeStoryboardVisible = landscapeStoryboardVisible,
                onDismissFinePreview = {
                    finePreviewDismissSignal += 1
                    finePreviewVisible = false
                },
                modifier = Modifier
                    .fillMaxSize()
                    .onGloballyPositioned { coordinates ->
                        viewerBottomInRootPx = coordinates.positionInRoot().y + coordinates.size.height
                    },
                videoContent = { videoBottomInset ->
                    VideoCompatibilityGuard(
                        player = localPlayer,
                        entry = currentEntry,
                        onClose = onClose,
                    ) {
                        VideoPlayerScreen(
                            player = localPlayer,
                            entry = currentEntry,
                            playing = if (inPictureInPicture) {
                                localPlayer.playWhenReady && localPlayer.playbackState != Player.STATE_ENDED
                            } else {
                                playing
                            },
                            hasPrevious = hasPrevious,
                            hasNext = hasNext,
                            onClose = onClose,
                            onDetails = { detailsOpen = true },
                            videoBottomInset = videoBottomInset,
                            topBarActions = {
                                if (
                                    playerOrientation == Configuration.ORIENTATION_LANDSCAPE &&
                                    !inPictureInPicture
                                ) {
                                    LandscapeStoryboardToggle(
                                        visible = landscapeStoryboardVisible,
                                        onToggle = {
                                            landscapeStoryboardVisible = !landscapeStoryboardVisible
                                        },
                                    )
                                }
                                VideoCastButton()
                            },
                            controlsTopContent = {
                                Spacer(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(0.dp)
                                        .onGloballyPositioned { coordinates ->
                                            controlsTopInRootPx = coordinates.positionInRoot().y
                                        },
                                )
                            },
                        )
                    }
                },
                storyboardContent = { verticalColumns ->
                    LocalVideoStoryboard(
                        player = localPlayer,
                        entry = currentEntry,
                        verticalColumns = verticalColumns,
                        onFinePreviewVisibilityChanged = { visible ->
                            finePreviewVisible = visible
                        },
                        finePreviewDismissSignal = finePreviewDismissSignal,
                    )
                },
            )
        }
    } else {
        AudioPlayerScreen(
            player = player,
            entry = currentEntry,
            metadata = metadata,
            playing = playing,
            trackNumber = currentIndex + 1,
            trackCount = castSession.entries.size,
            hasPrevious = hasPrevious,
            hasNext = hasNext,
            onClose = onClose,
        )
    }

    if (detailsOpen && isVideo) {
        FileDetailsDialog(entry = currentEntry, onDismiss = { detailsOpen = false })
    }
}

/** The video toolbar owns this toggle so it remains reachable when the sidebar is hidden. */
@Composable
internal fun LandscapeStoryboardToggle(
    visible: Boolean,
    onToggle: () -> Unit,
) {
    TooltipIconButton(
        label = stringResource(
            if (visible) R.string.player_hide_storyboard else R.string.player_show_storyboard,
        ),
        icon = Icons.Outlined.ViewAgenda,
        selected = visible,
        onClick = onToggle,
    )
}

@Composable
private fun LocalVideoStoryboard(
    player: Player,
    entry: XEntry,
    verticalColumns: Int?,
    onFinePreviewVisibilityChanged: (Boolean) -> Unit,
    finePreviewDismissSignal: Int,
) {
    var positionMs by remember(player, entry.id) {
        mutableLongStateOf(player.currentPosition.coerceAtLeast(0L))
    }
    LaunchedEffect(player, entry.id) {
        while (isActive) {
            positionMs = player.currentPosition.coerceAtLeast(0L)
            delay(PLAYER_STORYBOARD_POSITION_REFRESH_MS)
        }
    }

    CastStoryboardStrip(
        entry = entry,
        positionMs = positionMs,
        onSeek = { targetMs -> player.seekTo(targetMs) },
        verticalColumns = verticalColumns,
        showJumpToCurrent = true,
        onFinePreviewVisibilityChanged = onFinePreviewVisibilityChanged,
        finePreviewDismissSignal = finePreviewDismissSignal,
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 4.dp, vertical = 4.dp),
    )
}

@Composable
private fun VideoCastButton(modifier: Modifier = Modifier) {
    val inPictureInPicture = rememberViewerPictureInPictureMode()

    if (!inPictureInPicture) {
        Surface(
            color = Color.Black.copy(alpha = 0.48f),
            shape = CircleShape,
            modifier = modifier,
        ) {
            CompositionLocalProvider(LocalContentColor provides Color.White) {
                MediaRouteButton()
            }
        }
    }
}

@Composable
private fun rememberViewerPictureInPictureMode(): Boolean {
    val context = LocalContext.current
    val activity = remember(context) { context.findViewerActivity() }
    var inPictureInPicture by remember(activity) {
        mutableStateOf(activity?.isInPictureInPictureMode == true)
    }

    DisposableEffect(activity) {
        if (activity == null) {
            onDispose { }
        } else {
            var pipExitPending = false
            val lifecycleObserver = LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME && pipExitPending) {
                    pipExitPending = false
                    inPictureInPicture = activity.isInPictureInPictureMode
                }
            }
            val listener = Consumer<PictureInPictureModeChangedInfo> { info ->
                if (info.isInPictureInPictureMode) {
                    pipExitPending = false
                    inPictureInPicture = true
                } else if (activity.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                    pipExitPending = false
                    inPictureInPicture = false
                } else {
                    // Keep PiP-only UI hidden until the Activity has actually returned to its
                    // fullscreen layout. Android can report mode=false while the PiP window is
                    // still expanding, which otherwise lets transient window geometry move the
                    // persistent storyboard.
                    pipExitPending = true
                }
            }
            activity.lifecycle.addObserver(lifecycleObserver)
            activity.addOnPictureInPictureModeChangedListener(listener)
            inPictureInPicture = activity.isInPictureInPictureMode
            onDispose {
                activity.lifecycle.removeObserver(lifecycleObserver)
                activity.removeOnPictureInPictureModeChangedListener(listener)
            }
        }
    }

    return inPictureInPicture
}

private tailrec fun Context.findViewerActivity(): ComponentActivity? = when (this) {
    is ComponentActivity -> this
    is ContextWrapper -> baseContext.findViewerActivity()
    else -> null
}

internal fun mediaUri(entry: XEntry) = when {
    entry.localPath != null -> File(entry.localPath).toUri()
    entry.scheme == "content" -> entry.id.toUri()
    entry.scheme == XId.SCHEME_SMB -> entry.id.toUri()
    else -> null
}

internal fun isVideoEntry(entry: XEntry): Boolean =
    FileTypes.categoryOf(entry.name, entry.mime) == FileCategory.VIDEO

@androidx.annotation.OptIn(UnstableApi::class)
internal fun buildViewerMediaItem(item: XEntry): MediaItem =
    MediaItem.Builder()
        .setMediaId(item.id)
        .setUri(checkNotNull(mediaUri(item)))
        .setMimeType(castMimeType(item))
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(item.name)
                .setMediaType(
                    if (isVideoEntry(item)) MediaMetadata.MEDIA_TYPE_MOVIE
                    else MediaMetadata.MEDIA_TYPE_MUSIC,
                )
                .build(),
        )
        .build()

private fun saveCurrentVideoResume(context: Context, playable: List<XEntry>, player: Player) {
    val currentEntry = playable.getOrNull(player.currentMediaItemIndex) ?: return
    if (isVideoEntry(currentEntry) &&
        isMatchingPlaybackMediaId(currentEntry.id, player.currentMediaItem?.mediaId)
    ) saveVideoResume(context, currentEntry, player)
}

private fun saveVideoResume(context: Context, entry: XEntry, player: Player) {
    val durationMs = player.duration.takeIf { it != C.TIME_UNSET } ?: 0L
    VideoResumeStore.save(
        context = context,
        mediaId = entry.id,
        positionMs = player.currentPosition.coerceAtLeast(0L),
        durationMs = durationMs,
    )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun AudioPlayerScreen(
    player: Player,
    entry: XEntry,
    metadata: MediaMetadata,
    playing: Boolean,
    trackNumber: Int,
    trackCount: Int,
    hasPrevious: Boolean,
    hasNext: Boolean,
    onClose: () -> Unit,
) {
    var positionMs by remember { mutableLongStateOf(0L) }
    var durationMs by remember { mutableLongStateOf(0L) }
    LaunchedEffect(player) {
        while (isActive) {
            positionMs = player.currentPosition.coerceAtLeast(0L)
            durationMs = player.duration.takeIf { it != C.TIME_UNSET } ?: 0L
            delay(200L)
        }
    }

    ViewerChrome(
        collapsible = false,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.music)) },
                navigationIcon = {
                    TooltipIconButton(stringResource(R.string.close), Icons.Outlined.Close, onClick = onClose)
                },
                actions = {
                    MediaRouteButton()
                },
            )
        },
    ) { chrome ->
        Box(Modifier.fillMaxSize().padding(chrome), contentAlignment = Alignment.Center) {
            ElevatedCard(Modifier.padding(24.dp).widthIn(max = 440.dp).fillMaxWidth()) {
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(
                        Icons.Outlined.MusicNote,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(72.dp),
                    )
                    Text(
                        metadata.title?.toString()?.takeIf { it.isNotBlank() }
                            ?: entry.name.substringBeforeLast('.'),
                        style = MaterialTheme.typography.titleLarge,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 16.dp),
                    )
                    Text(
                        metadata.artist?.toString()?.takeIf { it.isNotBlank() } ?: stringResource(R.string.unknown_artist),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                    Text(
                        "${entry.name}  ·  $trackNumber/$trackCount",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                    LinearWavyProgressIndicator(
                        progress = {
                            if (durationMs > 0) {
                                (positionMs.toFloat() / durationMs).coerceIn(0f, 1f)
                            } else {
                                0f
                            }
                        },
                        modifier = Modifier.fillMaxWidth().padding(top = 24.dp),
                    )
                    Row(
                        Modifier.fillMaxWidth().padding(top = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(formatPlayTime(positionMs), style = MaterialTheme.typography.labelMedium)
                        Text(formatPlayTime(durationMs), style = MaterialTheme.typography.labelMedium)
                    }
                    Row(
                        modifier = Modifier.padding(top = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        TooltipIconButton(
                            stringResource(R.string.previous),
                            Icons.Outlined.SkipPrevious,
                            enabled = hasPrevious,
                            onClick = { player.seekToPreviousMediaItem() },
                        )
                        TooltipBox(
                            positionProvider = TooltipDefaults.rememberPlainTooltipPositionProvider(),
                            tooltip = { PlainTooltip { Text(stringResource(if (playing) R.string.pause else R.string.play)) } },
                            state = rememberTooltipState(),
                        ) {
                            FilledIconButton(
                                onClick = { if (playing) player.pause() else player.play() },
                                modifier = Modifier.size(64.dp),
                            ) {
                                Icon(
                                    if (playing) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
                                    contentDescription = stringResource(if (playing) R.string.pause else R.string.play),
                                )
                            }
                        }
                        TooltipIconButton(
                            stringResource(R.string.next),
                            Icons.Outlined.SkipNext,
                            enabled = hasNext,
                            onClick = { player.seekToNextMediaItem() },
                        )
                    }
                }
            }
        }
    }
}

internal fun formatPlayTime(ms: Long): String {
    if (ms <= 0) return "0:00"
    val totalSeconds = ms / 1000
    val hours = totalSeconds / 3600
    val minutes = (totalSeconds % 3600) / 60
    val seconds = totalSeconds % 60
    return if (hours > 0) {
        String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.US, "%d:%02d", minutes, seconds)
    }
}

private const val PLAYER_STORYBOARD_FALLBACK_BOTTOM_CLEARANCE_DP = 180
private const val PLAYER_STORYBOARD_POSITION_REFRESH_MS = 200L
private const val VIDEO_RESUME_SAVE_INTERVAL_MS = 2_000L
private const val VIDEO_RESUME_RESTORE_TOLERANCE_MS = 2_000L

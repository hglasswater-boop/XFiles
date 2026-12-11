package app.local1st.files.ui.viewer

import android.content.Context
import android.os.Looper
import androidx.media3.cast.CastPlayer
import androidx.media3.cast.RemoteCastPlayer
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.DeviceInfo
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.google.android.gms.cast.MediaStatus
import com.google.android.gms.cast.framework.CastContext
import app.local1st.files.core.cast.CastPlaybackBridge
import app.local1st.files.core.cast.CastPlaybackKeepAliveService
import app.local1st.files.core.cast.CastPlaybackNotificationController
import app.local1st.files.core.cast.CastPlaybackNotificationState
import app.local1st.files.core.fs.XEntry
import app.local1st.files.core.prefs.VideoResumeStore
import app.local1st.files.core.prefs.resolveVideoPlaybackStartPosition
import app.local1st.files.di.Graph
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow

/**
 * Process-scoped owner for mobile Cast playback.
 *
 * A Cast receiver may still be reading media through [CastMediaRelay] after the viewer screen is
 * dismissed. Keeping the player stack and relay here lets that playback continue while the user
 * returns to the file browser. While playback is remote, a media-playback foreground service also
 * keeps this process and relay eligible to run when XFiles itself is backgrounded.
 */
@UnstableApi
internal object CastPlaybackSessionManager {
    data class ActiveCastPlayback(
        val entry: XEntry,
        val playlist: List<XEntry>,
        val playing: Boolean,
        val hasPrevious: Boolean,
        val hasNext: Boolean,
    )

    internal class Session internal constructor(
        val playlist: CastPlaylistState,
        val relay: CastMediaRelay,
        val originalMediaItems: MutableMap<String, MediaItem>,
        val localPlayer: ExoPlayer,
        val remotePlayer: RemoteCastPlayer,
        val castPlayer: CastPlayer,
        val player: Player,
        val handoffTracker: CastHandoffTracker,
        val autoAdvance: CastAutoAdvance,
        val notificationController: CastPlaybackNotificationController,
        var lifecycleListener: Player.Listener? = null,
        var receiverListener: Player.Listener? = null,
    ) {
        val entryIds: List<String> get() = playlist.entryIds
        val entries: List<XEntry> get() = playlist.entries
        val mediaItems: List<MediaItem> get() = playlist.mediaItems
    }

    /**
     * Presents the full folder playlist to XFiles while keeping the actual Cast receiver queue at
     * exactly one item. Local playback still uses the real ExoPlayer playlist. Remote index jumps
     * are translated into replacing the receiver's sole item.
     */
    private class HandoffAwarePlayer(
        private val delegatePlayer: Player,
        private val remotePlayer: Player,
        private val playlist: CastPlaylistState,
        private val handoffTracker: CastHandoffTracker,
        private val onRemoteSelection: (mediaItemIndex: Int, positionMs: Long?) -> Unit,
    ) : ForwardingPlayer(delegatePlayer) {
        private fun isRemote(): Boolean =
            delegatePlayer.deviceInfo.playbackType == DeviceInfo.PLAYBACK_TYPE_REMOTE

        private val entryIds: List<String> get() = playlist.entryIds
        private val mediaItems: List<MediaItem> get() = playlist.mediaItems

        private fun presentedIndex(): Int? {
            if (!isRemote()) return null
            val mediaId = handoffTracker.presentationMediaId(
                isRemote = true,
                reportedMediaId = remotePlayer.currentMediaItem?.mediaId,
            ) ?: return null
            return entryIds.indexOf(mediaId).takeIf { it >= 0 }
        }

        override fun getCurrentMediaItemIndex(): Int =
            presentedIndex() ?: super.getCurrentMediaItemIndex()

        override fun getMediaItemCount(): Int =
            if (isRemote()) mediaItems.size else super.getMediaItemCount()

        override fun getMediaItemAt(index: Int): MediaItem =
            if (isRemote()) mediaItems[index] else super.getMediaItemAt(index)

        override fun getCurrentMediaItem(): MediaItem? =
            presentedIndex()?.let(mediaItems::getOrNull) ?: super.getCurrentMediaItem()

        override fun getMediaMetadata(): MediaMetadata =
            presentedIndex()
                ?.let(mediaItems::getOrNull)
                ?.mediaMetadata
                ?: super.getMediaMetadata()

        override fun hasPreviousMediaItem(): Boolean =
            if (isRemote()) (presentedIndex() ?: 0) > 0 else super.hasPreviousMediaItem()

        override fun hasNextMediaItem(): Boolean =
            if (isRemote()) {
                val index = presentedIndex() ?: 0
                index < mediaItems.lastIndex
            } else {
                super.hasNextMediaItem()
            }

        override fun getPreviousMediaItemIndex(): Int =
            if (isRemote()) {
                val index = presentedIndex() ?: return C.INDEX_UNSET
                (index - 1).takeIf { it >= 0 } ?: C.INDEX_UNSET
            } else {
                super.getPreviousMediaItemIndex()
            }

        override fun getNextMediaItemIndex(): Int =
            if (isRemote()) {
                val index = presentedIndex() ?: return C.INDEX_UNSET
                (index + 1).takeIf { it <= mediaItems.lastIndex } ?: C.INDEX_UNSET
            } else {
                super.getNextMediaItemIndex()
            }

        override fun seekToDefaultPosition(mediaItemIndex: Int) {
            if (isRemote()) {
                if (mediaItemIndex in mediaItems.indices) onRemoteSelection(mediaItemIndex, null)
            } else {
                super.seekToDefaultPosition(mediaItemIndex)
            }
        }

        override fun seekTo(mediaItemIndex: Int, positionMs: Long) {
            if (isRemote()) {
                if (mediaItemIndex in mediaItems.indices) onRemoteSelection(mediaItemIndex, positionMs)
            } else {
                super.seekTo(mediaItemIndex, positionMs)
            }
        }

        override fun seekToPreviousMediaItem() {
            if (isRemote()) {
                getPreviousMediaItemIndex()
                    .takeIf { it != C.INDEX_UNSET }
                    ?.let { onRemoteSelection(it, null) }
            } else {
                super.seekToPreviousMediaItem()
            }
        }

        override fun seekToNextMediaItem() {
            if (isRemote()) {
                getNextMediaItemIndex()
                    .takeIf { it != C.INDEX_UNSET }
                    ?.let { onRemoteSelection(it, null) }
            } else {
                super.seekToNextMediaItem()
            }
        }
    }

    private val lock = Any()
    private var activeSession: Session? = null
    private var viewerSession: Session? = null
    private var viewerOwner: Any? = null
    private var serviceContext: Context? = null
    private var keepAliveRunning = false
    private var boundaryLookup: Job? = null

    private val _activePlayback = MutableStateFlow<ActiveCastPlayback?>(null)
    val activePlayback = _activePlayback.asStateFlow()

    private val _autoAdvanceMode = MutableStateFlow(CastAutoAdvanceMode.OFF)
    val autoAdvanceMode = _autoAdvanceMode.asStateFlow()

    fun setAutoAdvanceMode(mode: CastAutoAdvanceMode) {
        synchronized(lock) {
            if (_autoAdvanceMode.value != mode) cancelBoundaryLookup()
            _autoAdvanceMode.value = mode
        }
    }

    private fun cancelBoundaryLookup() {
        boundaryLookup?.cancel()
        boundaryLookup = null
    }

    private val openControlRequestChannel = Channel<Unit>(Channel.CONFLATED)
    val openControlRequests = openControlRequestChannel.receiveAsFlow()

    fun requestOpenControls() {
        openControlRequestChannel.trySend(Unit)
    }

    fun acquire(
        context: Context,
        entries: List<XEntry>,
        mediaItems: List<MediaItem>,
        startIndex: Int,
        viewerOwner: Any,
    ): Session = synchronized(lock) {
        serviceContext = context.applicationContext
        val ids = entries.map { it.id }
        val resolvedStartIndex = startIndex.coerceIn(0, mediaItems.lastIndex.coerceAtLeast(0))
        val startEntry = entries.getOrNull(resolvedStartIndex)
        val requestedStartMs = startEntry?.let { VideoResumeStore.peekRequestedStart(it.id) }
        val resumeStartMs = startEntry?.let { VideoResumeStore.load(context, it.id) } ?: 0L
        val initialStartMs = resolveVideoPlaybackStartPosition(requestedStartMs, resumeStartMs)
        val existing = activeSession
        if (existing != null && isRemote(existing)) {
            val changedFolder = existing.entryIds != ids
            val targetMediaId = startEntry?.id
            if (targetMediaId != null) {
                val reportedRemoteMediaId = existing.remotePlayer.currentMediaItem?.mediaId
                // Reopening the live controls (including during a boundary lookup or handoff)
                // is not an explicit media selection and must not restart the receiver.
                if (!changedFolder && requestedStartMs == null &&
                    existing.handoffTracker.presentationMediaId(true, reportedRemoteMediaId) == targetMediaId
                ) {
                    viewerSession = existing
                    this.viewerOwner = viewerOwner
                    publishRemoteStateLocked(existing)
                    updateKeepAliveLocked()
                    return@synchronized existing
                }
                cancelBoundaryLookup()
                // Mark the new selection before replacing the inactive local playlist. Any Cast
                // callbacks triggered during replacement must not reselect the old folder.
                existing.handoffTracker.beginRemoteHandoff(targetMediaId)
                if (changedFolder) {
                    // Keep the Cast player/receiver and HTTP listener alive. An active receiver
                    // may still fetch ranges from the previous folder while the new item loads.
                    replaceFolderPlaylist(existing, entries, mediaItems, resolvedStartIndex, initialStartMs)
                }
                existing.handoffTracker.observe(
                    isRemote = true,
                    reportedMediaId = reportedRemoteMediaId,
                )
                if (!changedFolder) prewarmCastWindow(existing.relay, existing.entries, resolvedStartIndex)

                if (changedFolder) {
                    selectRemoteMedia(
                        castPlayer = existing.castPlayer,
                        handoffTracker = existing.handoffTracker,
                        relay = existing.relay,
                        entries = existing.entries,
                        mediaItems = existing.mediaItems,
                        mediaItemIndex = resolvedStartIndex,
                        positionMs = initialStartMs,
                    )
                } else {
                    when (
                        val action = reusedRemoteSelectionAction(
                            currentMediaId = reportedRemoteMediaId,
                            targetMediaId = targetMediaId,
                            targetIndex = resolvedStartIndex,
                            requestedStartMs = requestedStartMs,
                            resolvedStartMs = initialStartMs,
                        )
                    ) {
                        ReusedRemoteSelectionAction.None -> Unit
                        is ReusedRemoteSelectionAction.SeekToDefault ->
                            existing.player.seekToDefaultPosition(action.mediaItemIndex)
                        is ReusedRemoteSelectionAction.SeekToPosition ->
                            existing.player.seekTo(action.mediaItemIndex, action.positionMs)
                    }
                }
            }
            viewerSession = existing
            this.viewerOwner = viewerOwner
            publishRemoteStateLocked(existing)
            updateKeepAliveLocked()
            return@synchronized existing
        }

        cancelBoundaryLookup()
        val appContext = context.applicationContext
        val playlistState = CastPlaylistState(entries, mediaItems)
        val originalMediaItems = ConcurrentHashMap(mediaItems.associateBy(MediaItem::mediaId))
        val relay = CastMediaRelay(appContext, entries)
        prewarmCastWindow(relay, entries, resolvedStartIndex)
        val localPlayer = ExoPlayer.Builder(
            appContext,
            TimestampRateCorrectingRenderersFactory(appContext),
        )
            .setMediaSourceFactory(
                DefaultMediaSourceFactory(appContext).setDataSourceFactory(
                    DefaultDataSource.Factory(appContext, XFilesRemoteDataSource.Factory()),
                ),
            )
            .setAudioAttributes(AudioAttributes.DEFAULT, true)
            .build()
        val remotePlayer = RemoteCastPlayer.Builder(appContext)
            .setMediaItemConverter(
                XFilesCastMediaItemConverter(
                    relay = relay,
                    originals = originalMediaItems,
                ),
            )
            .build()
        val castPlayer = CastPlayer.Builder(appContext)
            .setLocalPlayer(localPlayer)
            .setRemotePlayer(remotePlayer)
            .setTransferCallback(XFilesCastTransferCallback(remotePlayer))
            .build()
        val handoffTracker = CastHandoffTracker(startEntry?.id)
        val presentationPlayer = HandoffAwarePlayer(
            delegatePlayer = castPlayer,
            remotePlayer = remotePlayer,
            playlist = playlistState,
            handoffTracker = handoffTracker,
            onRemoteSelection = { mediaItemIndex, positionMs ->
                cancelBoundaryLookup()
                selectRemoteMedia(
                    castPlayer = castPlayer,
                    handoffTracker = handoffTracker,
                    relay = relay,
                    entries = playlistState.entries,
                    mediaItems = playlistState.mediaItems,
                    mediaItemIndex = mediaItemIndex,
                    positionMs = positionMs,
                )
            },
        )
        val notificationController = object : CastPlaybackNotificationController {
            override fun togglePlayPause() {
                if (castPlayer.isPlaying) castPlayer.pause() else castPlayer.play()
            }

            override fun seekBy(deltaMs: Long) {
                val duration = castPlayer.duration.takeIf { it != C.TIME_UNSET && it > 0L }
                val target = (castPlayer.currentPosition + deltaMs).coerceAtLeast(0L)
                castPlayer.seekTo(duration?.let { target.coerceAtMost(it) } ?: target)
            }

            override fun previous() {
                if (presentationPlayer.hasPreviousMediaItem()) {
                    presentationPlayer.seekToPreviousMediaItem()
                }
            }

            override fun next() {
                if (presentationPlayer.hasNextMediaItem()) {
                    presentationPlayer.seekToNextMediaItem()
                }
            }
        }

        var lastPrewarmedIndex = resolvedStartIndex
        var remotePreviously = castPlayer.deviceInfo.playbackType == DeviceInfo.PLAYBACK_TYPE_REMOTE
        if (remotePreviously) {
            handoffTracker.beginRemoteHandoff(startEntry?.id)
        }

        lateinit var created: Session
        val lifecycleListener = object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) {
                synchronized(lock) {
                    if (activeSession !== created) return
                    val remoteNow = isRemote(created)
                    if (remoteNow && !remotePreviously) {
                        created.handoffTracker.beginRemoteHandoff()
                    }
                    if (remoteNow) {
                        created.handoffTracker.observe(
                            isRemote = true,
                            reportedMediaId = created.remotePlayer.currentMediaItem?.mediaId,
                            playbackFailed = player.playerError != null ||
                                created.remotePlayer.playerError != null,
                        )
                    } else {
                        created.handoffTracker.noteLocalMedia(player.currentMediaItem?.mediaId)
                    }
                    remotePreviously = remoteNow

                    val currentIndex = created.player.currentMediaItemIndex
                        .coerceIn(0, created.entries.lastIndex)
                    if (currentIndex != lastPrewarmedIndex) {
                        lastPrewarmedIndex = currentIndex
                        prewarmCastWindow(created.relay, created.entries, currentIndex)
                    }
                    maybeAutoAdvanceLocked(created)
                    publishRemoteStateLocked(created)
                }
            }

            override fun onDeviceInfoChanged(deviceInfo: DeviceInfo) {
                synchronized(lock) {
                    if (activeSession !== created) return

                    val remoteNow = deviceInfo.playbackType == DeviceInfo.PLAYBACK_TYPE_REMOTE
                    if (remoteNow && !remotePreviously) {
                        created.handoffTracker.beginRemoteHandoff()
                        created.handoffTracker.observe(
                            isRemote = true,
                            reportedMediaId = created.remotePlayer.currentMediaItem?.mediaId,
                        )
                    } else if (!remoteNow) {
                        cancelBoundaryLookup()
                        created.handoffTracker.noteLocalMedia(created.castPlayer.currentMediaItem?.mediaId)
                    }
                    remotePreviously = remoteNow

                    if (remoteNow) {
                        publishRemoteStateLocked(created)
                        updateKeepAliveLocked()
                    } else if (viewerSession !== created) {
                        destroyLocked(created)
                    } else {
                        publishRemoteStateLocked(created)
                        updateKeepAliveLocked()
                    }
                }
            }
        }
        val receiverListener = object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) {
                synchronized(lock) {
                    if (activeSession !== created || !isRemote(created)) return
                    created.handoffTracker.observe(
                        isRemote = true,
                        reportedMediaId = created.remotePlayer.currentMediaItem?.mediaId,
                        playbackFailed = created.castPlayer.playerError != null ||
                            created.remotePlayer.playerError != null,
                    )
                    maybeAutoAdvanceLocked(created)
                    publishRemoteStateLocked(created)
                }
            }
        }
        created = Session(
            playlist = playlistState,
            relay = relay,
            originalMediaItems = originalMediaItems,
            localPlayer = localPlayer,
            remotePlayer = remotePlayer,
            castPlayer = castPlayer,
            player = presentationPlayer,
            handoffTracker = handoffTracker,
            autoAdvance = CastAutoAdvance(),
            notificationController = notificationController,
            lifecycleListener = lifecycleListener,
            receiverListener = receiverListener,
        )
        castPlayer.addListener(lifecycleListener)
        remotePlayer.addListener(receiverListener)

        if (isRemote(created)) {
            // Cast was already connected before this viewer/session was created. Keep the local
            // folder playlist ready for a future transfer back, but load only the selected item on
            // the receiver. This is the critical cross-folder path.
            localPlayer.setMediaItems(
                mediaItems,
                resolvedStartIndex,
                initialStartMs ?: C.TIME_UNSET,
            )
            selectRemoteMedia(
                castPlayer = castPlayer,
                handoffTracker = handoffTracker,
                relay = relay,
                entries = entries,
                mediaItems = mediaItems,
                mediaItemIndex = resolvedStartIndex,
                positionMs = initialStartMs,
            )
        } else {
            castPlayer.setMediaItems(
                mediaItems,
                resolvedStartIndex,
                initialStartMs ?: C.TIME_UNSET,
            )
            castPlayer.prepare()
            castPlayer.playWhenReady = true
        }

        activeSession = created
        viewerSession = created
        this.viewerOwner = viewerOwner
        if (isRemote(created)) {
            handoffTracker.observe(
                isRemote = true,
                reportedMediaId = remotePlayer.currentMediaItem?.mediaId,
            )
        } else {
            handoffTracker.noteLocalMedia(castPlayer.currentMediaItem?.mediaId ?: startEntry?.id)
        }
        publishRemoteStateLocked(created)
        updateKeepAliveLocked()
        if (existing != null) destroyDetachedLocked(existing)
        created
    }

    /** Remove the old video player/notification before the receiver is given a photo. */
    fun stopForImageCast() {
        synchronized(lock) {
            activeSession?.let(::destroyLocked)
        }
    }

    fun releaseViewer(session: Session, owner: Any) {
        synchronized(lock) {
            if (viewerSession !== session || !isCurrentCastViewerOwner(viewerOwner, owner)) return
            viewerSession = null
            viewerOwner = null
            if (activeSession === session && !isRemote(session)) {
                destroyLocked(session)
            } else {
                publishRemoteStateLocked(session)
                updateKeepAliveLocked()
            }
        }
    }

    fun isViewerOwner(session: Session, owner: Any): Boolean = synchronized(lock) {
        viewerSession === session && isCurrentCastViewerOwner(viewerOwner, owner)
    }

    private fun replaceFolderPlaylist(
        session: Session,
        entries: List<XEntry>,
        items: List<MediaItem>,
        index: Int,
        positionMs: Long?,
    ) {
        session.relay.register(entries)
        session.originalMediaItems.putAll(items.associateBy(MediaItem::mediaId))
        session.playlist.replace(entries, items)
        session.localPlayer.setMediaItems(items, index, positionMs ?: C.TIME_UNSET)
        prewarmCastWindow(session.relay, entries, index)
    }

    private fun selectRemoteMedia(
        castPlayer: CastPlayer,
        handoffTracker: CastHandoffTracker,
        relay: CastMediaRelay,
        entries: List<XEntry>,
        mediaItems: List<MediaItem>,
        mediaItemIndex: Int,
        positionMs: Long?,
    ) {
        val targetItem = mediaItems.getOrNull(mediaItemIndex) ?: return
        handoffTracker.beginRemoteHandoff(targetItem.mediaId)
        entries.getOrNull(mediaItemIndex)?.id?.let { relay.prewarm(listOf(it)) }

        if (positionMs != null) {
            castPlayer.setMediaItem(targetItem, positionMs)
        } else {
            castPlayer.setMediaItem(targetItem)
        }
        castPlayer.prepare()
        castPlayer.playWhenReady = true
    }

    private fun maybeAutoAdvanceLocked(session: Session) {
        val naturallyEnded = isRemote(session) &&
            !session.handoffTracker.isPending &&
            session.castPlayer.playerError == null &&
            session.remotePlayer.playerError == null &&
            (session.remotePlayer.playbackState == Player.STATE_ENDED ||
                (session.remotePlayer.playbackState == Player.STATE_IDLE && receiverReportsFinishedIdle()))
        if (!naturallyEnded) cancelBoundaryLookup()
        val selectedMediaId = session.handoffTracker.presentationMediaId(
            isRemote = true,
            reportedMediaId = session.remotePlayer.currentMediaItem?.mediaId,
        )
        val nextIndex = session.autoAdvance.nextOnEnd(
            mode = _autoAdvanceMode.value,
            entryIds = session.entryIds,
            selectedMediaId = selectedMediaId,
            playbackState = session.remotePlayer.playbackState,
            handoffPending = session.handoffTracker.isPending,
            playbackFailed = session.castPlayer.playerError != null ||
                session.remotePlayer.playerError != null,
            isRemote = isRemote(session),
            receiverFinished = session.remotePlayer.playbackState == Player.STATE_IDLE &&
                receiverReportsFinishedIdle(),
            onBoundary = { mode ->
                session.entries.firstOrNull { it.id == selectedMediaId }
                    ?.let { lookupSiblingFolder(session, it, mode) }
            },
        ) ?: return
        selectRemoteMedia(
            castPlayer = session.castPlayer,
            handoffTracker = session.handoffTracker,
            relay = session.relay,
            entries = session.entries,
            mediaItems = session.mediaItems,
            mediaItemIndex = nextIndex,
            positionMs = null,
        )
    }

    private fun lookupSiblingFolder(session: Session, current: XEntry, mode: CastAutoAdvanceMode) {
        if (!isVideoEntry(current)) return
        cancelBoundaryLookup()
        boundaryLookup = Graph.appScope.launch(Dispatchers.Main) {
            val entries = try {
                withContext(Dispatchers.IO) { resolveCastSiblingFolder(current, mode) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                android.util.Log.w("XFilesCast", "Unable to resolve adjacent video folder")
                null
            } ?: return@launch
            synchronized(lock) {
                if (activeSession !== session || !isRemote(session) ||
                    _autoAdvanceMode.value != mode || session.handoffTracker.isPending ||
                    session.castPlayer.playerError != null || session.remotePlayer.playerError != null ||
                    session.handoffTracker.presentationMediaId(true, session.remotePlayer.currentMediaItem?.mediaId) != current.id ||
                    (session.remotePlayer.playbackState != Player.STATE_ENDED &&
                        !(session.remotePlayer.playbackState == Player.STATE_IDLE && receiverReportsFinishedIdle()))
                ) return@synchronized
                val items = entries.map(::buildViewerMediaItem)
                val index = if (mode == CastAutoAdvanceMode.NEXT) 0 else entries.lastIndex
                // No longer a pending lookup: callbacks during the handoff must not cancel it.
                boundaryLookup = null
                session.handoffTracker.beginRemoteHandoff(entries[index].id)
                replaceFolderPlaylist(session, entries, items, index, null)
                selectRemoteMedia(
                    castPlayer = session.castPlayer,
                    handoffTracker = session.handoffTracker,
                    relay = session.relay,
                    entries = entries,
                    mediaItems = items,
                    mediaItemIndex = index,
                    positionMs = null,
                )
                publishRemoteStateLocked(session)
            }
        }
    }

    /** Cast reports finished as an IDLE reason on receivers that do not expose STATE_ENDED. */
    private fun receiverReportsFinishedIdle(): Boolean {
        if (Looper.myLooper() != Looper.getMainLooper()) return false
        val status = runCatching {
            CastContext.getSharedInstance()?.sessionManager?.currentCastSession
                ?.remoteMediaClient?.mediaStatus
        }.getOrNull() ?: return false
        return status.playerState == MediaStatus.PLAYER_STATE_IDLE &&
            status.idleReason == MediaStatus.IDLE_REASON_FINISHED
    }

    private fun prewarmCastWindow(relay: CastMediaRelay, entries: List<XEntry>, centerIndex: Int) {
        if (entries.isEmpty()) return
        val center = centerIndex.coerceIn(0, entries.lastIndex)
        relay.prewarm(
            listOf(center, center + 1, center - 1)
                .filter { it in entries.indices }
                .distinct()
                .map { entries[it].id },
        )
    }

    private fun isRemote(session: Session): Boolean =
        session.castPlayer.deviceInfo.playbackType == DeviceInfo.PLAYBACK_TYPE_REMOTE

    private fun publishRemoteStateLocked(session: Session) {
        if (activeSession !== session || !isRemote(session)) {
            if (activeSession === session) _activePlayback.value = null
            CastPlaybackBridge.detach(session.notificationController)
            return
        }

        val index = session.player.currentMediaItemIndex.coerceIn(0, session.entries.lastIndex)
        val handoffPending = session.handoffTracker.isPending
        val playback = ActiveCastPlayback(
            entry = session.entries[index],
            playlist = session.entries,
            playing = !handoffPending && session.castPlayer.isPlaying,
            hasPrevious = session.player.hasPreviousMediaItem(),
            hasNext = session.player.hasNextMediaItem(),
        )
        _activePlayback.value = playback

        val notificationState = CastPlaybackNotificationState(
            title = playback.entry.name,
            playing = playback.playing,
            hasPrevious = playback.hasPrevious,
            hasNext = playback.hasNext,
        )
        CastPlaybackBridge.attach(session.notificationController, notificationState)
        if (keepAliveRunning) {
            serviceContext?.let(CastPlaybackKeepAliveService::refresh)
        }
    }

    private fun updateKeepAliveLocked() {
        val context = serviceContext ?: return
        val shouldRun = activeSession?.let(::isRemote) == true
        if (shouldRun == keepAliveRunning) return

        keepAliveRunning = shouldRun
        if (shouldRun) {
            CastPlaybackKeepAliveService.start(context)
        } else {
            CastPlaybackKeepAliveService.stop(context)
        }
    }

    private fun destroyLocked(session: Session) {
        if (activeSession === session) {
            cancelBoundaryLookup()
            activeSession = null
            _activePlayback.value = null
        }
        if (viewerSession === session) {
            viewerSession = null
            viewerOwner = null
        }
        session.handoffTracker.abort()
        CastPlaybackBridge.detach(session.notificationController)
        updateKeepAliveLocked()
        destroyDetachedLocked(session)
    }

    private fun destroyDetachedLocked(session: Session) {
        session.handoffTracker.abort()
        CastPlaybackBridge.detach(session.notificationController)
        session.lifecycleListener?.let { listener ->
            runCatching { session.castPlayer.removeListener(listener) }
        }
        session.lifecycleListener = null
        session.receiverListener?.let { listener ->
            runCatching { session.remotePlayer.removeListener(listener) }
        }
        session.receiverListener = null
        runCatching { session.localPlayer.pause() }
        runCatching { session.castPlayer.release() }
        runCatching { session.remotePlayer.release() }
        runCatching { session.localPlayer.release() }
        runCatching { session.relay.close() }
    }
}

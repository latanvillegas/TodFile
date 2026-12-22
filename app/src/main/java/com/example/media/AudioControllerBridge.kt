package com.example.media

import android.app.Application
import android.content.ComponentName
import android.net.Uri
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.example.R
import com.example.core.fs.MediaErrorCategory
import com.example.core.fs.MediaSourceGuard
import com.example.core.fs.RepeatMode
import com.example.service.AudioPlaybackState
import com.example.service.TodFilesAudioService
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File

/**
 * Single source of truth connecting UI/ViewModel to TodFilesAudioService via Media3 MediaController.
 * - Connects lazily on playback commands (zero background service spin-up at app launch)
 * - Derives AudioPlaybackState directly from MediaController Player.Listener events
 * - Polls currentPosition ONLY while isPlaying == true AND at least one visible UI consumer is registered
 * - Releases the MediaController future cleanly when BrowserViewModel is cleared
 */
class AudioControllerBridge(private val app: Application) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _state = MutableStateFlow(AudioPlaybackState())
    val state: StateFlow<AudioPlaybackState> = _state.asStateFlow()

    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var controller: MediaController? = null
    private var progressJob: Job? = null
    private var visibleConsumers: Int = 0
    private var pendingCommand: ((MediaController) -> Unit)? = null

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            syncStateFrom(player)
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            controller?.let { syncStateFrom(it) }
            updateProgressLoop()
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            controller?.let { syncStateFrom(it) }
        }

        override fun onMediaMetadataChanged(mediaMetadata: MediaMetadata) {
            controller?.let { syncStateFrom(it) }
        }

        override fun onTimelineChanged(timeline: Timeline, reason: Int) {
            controller?.let { syncStateFrom(it) }
        }

        override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
            controller?.let { syncStateFrom(it) }
        }

        override fun onRepeatModeChanged(repeatMode: Int) {
            controller?.let { syncStateFrom(it) }
        }

        override fun onPlayerError(error: PlaybackException) {
            val message = when (MediaSourceGuard.classifyErrorCode(error.errorCode)) {
                MediaErrorCategory.DECODER -> app.getString(R.string.video_error_decoder)
                MediaErrorCategory.SOURCE_IO -> app.getString(R.string.video_error_source)
                MediaErrorCategory.UNSUPPORTED_FORMAT -> app.getString(R.string.video_error_unsupported)
                MediaErrorCategory.UNKNOWN -> app.getString(R.string.audio_playback_error)
            }
            _state.value = _state.value.copy(errorMessage = message, isPlaying = false)
            updateProgressLoop()
        }
    }

    fun registerProgressConsumer() {
        visibleConsumers++
        controller?.let { syncStateFrom(it) }
        updateProgressLoop()
    }

    fun unregisterProgressConsumer() {
        visibleConsumers = (visibleConsumers - 1).coerceAtLeast(0)
        updateProgressLoop()
    }

    fun playQueue(paths: List<String>, startIndex: Int): Boolean {
        val (safePaths, safeIdx) = MediaSourceGuard.filterAllowedSources(paths, startIndex)
        if (safePaths.isEmpty() || safeIdx < 0) {
            _state.value = _state.value.copy(errorMessage = app.getString(R.string.video_error_source))
            return false
        }
        val items = safePaths.mapNotNull { path ->
            val fallbackTitle = if (path.startsWith("content://", ignoreCase = true)) {
                Uri.parse(path).lastPathSegment?.substringAfterLast('/')?.substringBeforeLast('.')
                    ?.takeIf { it.isNotBlank() } ?: app.getString(R.string.audio_local_artist)
            } else {
                File(path).nameWithoutExtension.ifBlank { File(path).name }
            }
            OfflineMediaFactory.buildLocalMediaItem(
                pathOrUri = path,
                title = fallbackTitle,
                artist = app.getString(R.string.audio_local_artist)
            )
        }
        if (items.isEmpty()) return false
        val clampedStart = safeIdx.coerceIn(0, items.lastIndex)
        withController(createIfNeeded = true) { c ->
            _state.value = _state.value.copy(errorMessage = null)
            c.setMediaItems(items, clampedStart, 0L)
            c.prepare()
            c.play()
        }
        return true
    }

    fun playQueueItem(index: Int) {
        withController(createIfNeeded = false) { c ->
            if (index in 0 until c.mediaItemCount) {
                _state.value = _state.value.copy(errorMessage = null)
                c.seekToDefaultPosition(index)
                c.prepare()
                c.play()
            }
        }
    }

    fun togglePlayPause() {
        withController(createIfNeeded = false) { c ->
            if (c.isPlaying) {
                c.pause()
            } else {
                _state.value = _state.value.copy(errorMessage = null)
                if (c.playbackState == Player.STATE_ENDED) {
                    c.seekTo(0L)
                }
                if (c.playbackState == Player.STATE_IDLE) {
                    c.prepare()
                }
                c.play()
            }
        }
    }

    fun skipNext() {
        withController(createIfNeeded = false) { c ->
            if (c.hasNextMediaItem()) {
                _state.value = _state.value.copy(errorMessage = null)
                c.seekToNextMediaItem()
                c.prepare()
                c.play()
            }
        }
    }

    fun skipPrevious() {
        withController(createIfNeeded = false) { c ->
            if (c.currentPosition > 3000L || !c.hasPreviousMediaItem()) {
                c.seekTo(0L)
            } else {
                _state.value = _state.value.copy(errorMessage = null)
                c.seekToPreviousMediaItem()
                c.prepare()
                c.play()
            }
        }
    }

    fun seekTo(positionMs: Long) {
        withController(createIfNeeded = false) { c ->
            val dur = c.duration.takeIf { it > 0L } ?: Long.MAX_VALUE
            val clamped = positionMs.coerceIn(0L, dur)
            c.seekTo(clamped)
            _state.value = _state.value.copy(positionMs = clamped)
        }
    }

    fun toggleShuffle() {
        withController(createIfNeeded = false) { c ->
            c.shuffleModeEnabled = !c.shuffleModeEnabled
        }
    }

    fun cycleRepeatMode() {
        withController(createIfNeeded = false) { c ->
            c.repeatMode = when (c.repeatMode) {
                Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
                Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
                else -> Player.REPEAT_MODE_OFF
            }
        }
    }

    fun setPlaybackSpeed(speed: Float) {
        val safeSpeed = speed.coerceIn(0.5f, 2.0f)
        withController(createIfNeeded = false) { c ->
            c.setPlaybackSpeed(safeSpeed)
            _state.value = _state.value.copy(playbackSpeed = safeSpeed)
        }
    }

    /**
     * Pauses background audio when another in-app player (e.g. VideoPlayerScreen) starts playback.
     * Never binds or launches TodFilesAudioService if no active MediaController is connected,
     * and never auto-resumes paused audio afterward.
     */
    fun pauseIfActive() {
        val active = controller ?: return
        if (active.isPlaying || active.playWhenReady) {
            active.pause()
        }
    }

    fun stopAndClear() {
        progressJob?.cancel()
        val active = controller
        if (active != null) {
            active.stop()
            active.clearMediaItems()
        }
        _state.value = AudioPlaybackState()
    }

    fun release() {
        progressJob?.cancel()
        pendingCommand = null
        controller?.removeListener(listener)
        controllerFuture?.let { MediaController.releaseFuture(it) }
        controllerFuture = null
        controller = null
        scope.cancel()
    }

    private fun withController(createIfNeeded: Boolean, action: (MediaController) -> Unit) {
        controller?.let {
            action(it)
            return
        }
        if (!createIfNeeded) return
        pendingCommand = action
        ensureControllerConnected()
    }

    private fun ensureControllerConnected() {
        if (controllerFuture != null) return
        val token = SessionToken(app, ComponentName(app, TodFilesAudioService::class.java))
        val future = MediaController.Builder(app, token).buildAsync()
        controllerFuture = future
        future.addListener({
            runCatching { future.get() }
                .onSuccess { built ->
                    controller = built
                    built.addListener(listener)
                    syncStateFrom(built)
                    pendingCommand?.invoke(built)
                    pendingCommand = null
                    updateProgressLoop()
                }
                .onFailure {
                    controllerFuture = null
                    pendingCommand = null
                    _state.value = _state.value.copy(
                        errorMessage = app.getString(R.string.msg_audio_bg_restricted)
                    )
                }
        }, ContextCompat.getMainExecutor(app))
    }

    private fun syncStateFrom(player: Player) {
        val count = player.mediaItemCount
        if (count == 0) {
            _state.value = AudioPlaybackState(
                shuffle = player.shuffleModeEnabled,
                repeatMode = mapRepeatMode(player.repeatMode),
                playbackSpeed = player.playbackParameters.speed,
                errorMessage = _state.value.errorMessage
            )
            return
        }
        val queue = ArrayList<String>(count)
        for (i in 0 until count) {
            val item = player.getMediaItemAt(i)
            queue.add(item.mediaId.ifBlank { item.localConfiguration?.uri?.toString().orEmpty() })
        }
        val currentIdx = player.currentMediaItemIndex.coerceIn(0, count - 1)
        val meta = player.mediaMetadata
        val currentPath = queue[currentIdx]
        val title = meta.title?.toString()?.takeIf { it.isNotBlank() }
            ?: if (currentPath.startsWith("content://", ignoreCase = true)) {
                Uri.parse(currentPath).lastPathSegment?.substringAfterLast('/')?.substringBeforeLast('.')
                    ?: currentPath
            } else {
                File(currentPath).nameWithoutExtension
            }
        val artist = meta.artist?.toString()?.takeIf { it.isNotBlank() }
            ?: app.getString(R.string.audio_local_artist)
        val album = meta.albumTitle?.toString().orEmpty()
        val duration = player.duration.takeIf { it > 0L } ?: 0L
        val pos = player.currentPosition.coerceAtLeast(0L).let { p ->
            if (duration > 0L) p.coerceAtMost(duration) else p
        }
        _state.value = AudioPlaybackState(
            queue = queue,
            currentIndex = currentIdx,
            title = title,
            artist = artist,
            album = album,
            isPlaying = player.isPlaying,
            positionMs = pos,
            durationMs = duration,
            shuffle = player.shuffleModeEnabled,
            repeatMode = mapRepeatMode(player.repeatMode),
            playbackSpeed = player.playbackParameters.speed,
            errorMessage = if (player.playerError == null) null else _state.value.errorMessage
        )
    }

    private fun updateProgressLoop() {
        val shouldPoll = visibleConsumers > 0 && controller?.isPlaying == true
        if (!shouldPoll) {
            progressJob?.cancel()
            progressJob = null
            return
        }
        if (progressJob?.isActive == true) return
        progressJob = scope.launch {
            while (isActive) {
                val c = controller ?: break
                if (!c.isPlaying || visibleConsumers <= 0) break
                val dur = c.duration.takeIf { it > 0L } ?: _state.value.durationMs
                val pos = c.currentPosition.coerceAtLeast(0L).let { p ->
                    if (dur > 0L) p.coerceAtMost(dur) else p
                }
                _state.value = _state.value.copy(positionMs = pos, durationMs = dur)
                delay(400L)
            }
        }
    }

    private fun mapRepeatMode(mode: Int): RepeatMode = when (mode) {
        Player.REPEAT_MODE_ALL -> RepeatMode.ALL
        Player.REPEAT_MODE_ONE -> RepeatMode.ONE
        else -> RepeatMode.OFF
    }
}

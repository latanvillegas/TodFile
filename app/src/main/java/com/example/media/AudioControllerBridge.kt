package com.example.media

import android.app.Application
import android.content.ComponentName
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.session.MediaController
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import androidx.media3.session.SessionToken
import com.example.R
import com.example.core.fs.AudioBandSpec
import com.example.core.fs.AudioDspEngineType
import com.example.core.fs.AudioDspRuntimeStatus
import com.example.core.fs.MediaErrorCategory
import com.example.core.fs.MediaSourceGuard
import com.example.core.fs.RepeatMode
import com.example.core.fs.SleepTimerMode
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

    private val _dspStatus = MutableStateFlow(AudioDspRuntimeStatus())
    val dspStatus: StateFlow<AudioDspRuntimeStatus> = _dspStatus.asStateFlow()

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
        controller?.let {
            syncStateFrom(it)
            queryMediaExt(it)
        }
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
        setSpeedAndPitch(speed, _state.value.pitchSemitones)
    }

    fun setSpeedAndPitch(speed: Float, pitchSemitones: Float) {
        val safeSpeed = speed.coerceIn(0.5f, 2.0f)
        val safePitch = pitchSemitones.coerceIn(-12f, 12f)
        withController(createIfNeeded = false) { c ->
            sendCustomCommand(
                c,
                TodFilesAudioService.CMD_SET_SPEED_PITCH,
                Bundle().apply {
                    putFloat(TodFilesAudioService.EXTRA_SPEED, safeSpeed)
                    putFloat(TodFilesAudioService.EXTRA_PITCH_SEMITONES, safePitch)
                }
            )
            _state.value = _state.value.copy(playbackSpeed = safeSpeed, pitchSemitones = safePitch)
        }
    }

    fun setAbLoop(pointAMs: Long?, pointBMs: Long?, active: Boolean) {
        val valid = active && pointAMs != null && pointBMs != null && pointBMs > pointAMs + 250L
        withController(createIfNeeded = false) { c ->
            sendCustomCommand(
                c,
                TodFilesAudioService.CMD_SET_AB_LOOP,
                Bundle().apply {
                    putLong(TodFilesAudioService.EXTRA_AB_POINT_A, pointAMs ?: -1L)
                    putLong(TodFilesAudioService.EXTRA_AB_POINT_B, pointBMs ?: -1L)
                    putBoolean(TodFilesAudioService.EXTRA_AB_ACTIVE, valid)
                }
            )
        }
        _state.value = _state.value.copy(abPointAMs = pointAMs, abPointBMs = pointBMs, abLoopActive = valid)
    }

    fun clearAbLoop() = setAbLoop(null, null, false)

    fun moveQueueItem(fromIndex: Int, toIndex: Int) {
        withController(createIfNeeded = false) { c ->
            sendCustomCommand(
                c,
                TodFilesAudioService.CMD_MOVE_QUEUE_ITEM,
                Bundle().apply {
                    putInt(TodFilesAudioService.EXTRA_QUEUE_FROM, fromIndex)
                    putInt(TodFilesAudioService.EXTRA_QUEUE_TO, toIndex)
                }
            )
        }
    }

    fun removeQueueItem(index: Int) {
        withController(createIfNeeded = false) { c ->
            sendCustomCommand(
                c,
                TodFilesAudioService.CMD_REMOVE_QUEUE_ITEM,
                Bundle().apply { putInt(TodFilesAudioService.EXTRA_QUEUE_INDEX, index) }
            )
        }
    }

    fun insertPlayNext(path: String) {
        if (!MediaSourceGuard.isAllowedSource(path)) return
        withController(createIfNeeded = true) { c ->
            sendCustomCommand(
                c,
                TodFilesAudioService.CMD_INSERT_QUEUE_NEXT,
                Bundle().apply { putString(TodFilesAudioService.EXTRA_QUEUE_PATH, path) }
            )
        }
    }

    fun appendToQueue(path: String) {
        if (!MediaSourceGuard.isAllowedSource(path)) return
        withController(createIfNeeded = true) { c ->
            sendCustomCommand(
                c,
                TodFilesAudioService.CMD_APPEND_QUEUE_ITEM,
                Bundle().apply { putString(TodFilesAudioService.EXTRA_QUEUE_PATH, path) }
            )
        }
    }

    fun clearQueue() {
        withController(createIfNeeded = false) { c ->
            sendCustomCommand(c, TodFilesAudioService.CMD_CLEAR_QUEUE, Bundle.EMPTY)
        }
    }

    fun invalidateArtwork(path: String) {
        withController(createIfNeeded = false) { c ->
            sendCustomCommand(
                c,
                TodFilesAudioService.CMD_INVALIDATE_ARTWORK,
                Bundle().apply { putString(TodFilesAudioService.EXTRA_QUEUE_PATH, path) }
            )
        }
    }

    fun restoreQueuePaused(paths: List<String>, index: Int, positionMs: Long): Boolean {
        val (safePaths, safeIdx) = MediaSourceGuard.filterAllowedSources(paths, index)
        if (safePaths.isEmpty() || safeIdx < 0) return false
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
        withController(createIfNeeded = true) { c ->
            c.setMediaItems(items, safeIdx.coerceIn(0, items.lastIndex), positionMs.coerceAtLeast(0L))
            c.prepare()
            c.pause()
        }
        return true
    }

    /**
     * Reuses the existing TodFilesAudioService to hand off video audio-only playback into the
     * background without creating a second persistent service.
     */
    fun playFromVideoHandoff(
        path: String,
        positionMs: Long,
        speed: Float = 1.0f,
        preservePitch: Boolean = true
    ): Boolean {
        if (!MediaSourceGuard.isAllowedSource(path)) return false
        val fallbackTitle = if (path.startsWith("content://", ignoreCase = true)) {
            Uri.parse(path).lastPathSegment?.substringAfterLast('/')?.substringBeforeLast('.')
                ?.takeIf { it.isNotBlank() } ?: app.getString(R.string.audio_local_artist)
        } else {
            File(path).nameWithoutExtension.ifBlank { File(path).name }
        }
        val item = OfflineMediaFactory.buildLocalMediaItem(
            pathOrUri = path,
            title = fallbackTitle,
            artist = app.getString(R.string.video_audio_only_artist)
        ) ?: return false
        val safePos = positionMs.coerceAtLeast(0L)
        val safeSpeed = speed.coerceIn(0.5f, 2.0f)
        withController(createIfNeeded = true) { c ->
            _state.value = _state.value.copy(errorMessage = null)
            c.setMediaItems(listOf(item), 0, safePos)
            c.prepare()
            sendCustomCommand(
                c,
                TodFilesAudioService.CMD_SET_SPEED_PITCH,
                Bundle().apply {
                    putFloat(TodFilesAudioService.EXTRA_SPEED, safeSpeed)
                    putBoolean(TodFilesAudioService.EXTRA_PRESERVE_PITCH, preservePitch)
                }
            )
            c.play()
        }
        return true
    }

    fun reloadMusicDsp() {
        val active = controller ?: return
        sendCustomCommand(active, TodFilesAudioService.CMD_RELOAD_MUSIC_DSP, Bundle.EMPTY)
    }

    fun setSleepTimer(mode: SleepTimerMode, minutes: Int = 0) {
        withController(createIfNeeded = false) { c ->
            sendCustomCommand(
                c,
                TodFilesAudioService.CMD_SET_SLEEP_TIMER,
                Bundle().apply {
                    putString(TodFilesAudioService.EXTRA_SLEEP_MODE, mode.name)
                    putInt(TodFilesAudioService.EXTRA_SLEEP_MINUTES, minutes.coerceIn(0, 720))
                }
            )
        }
    }

    fun cancelSleepTimer() {
        setSleepTimer(SleepTimerMode.OFF, 0)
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
                    queryMediaExt(built)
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
        val artBytes = meta.artworkData?.takeIf { it.isNotEmpty() && it.size <= 512 * 1024 }
        val artKey = if (artBytes != null) "$currentPath:${artBytes.size}:${artBytes.contentHashCode()}" else null
        val prev = _state.value
        val remMs = if (prev.sleepTimerMode == SleepTimerMode.DURATION && prev.sleepTimerEndElapsedMs > 0L) {
            (prev.sleepTimerEndElapsedMs - SystemClock.elapsedRealtime()).coerceAtLeast(0L)
        } else 0L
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
            errorMessage = if (player.playerError == null) null else prev.errorMessage,
            artworkBytes = artBytes,
            artworkKey = artKey,
            audioSessionId = prev.audioSessionId,
            sleepTimerMode = prev.sleepTimerMode,
            sleepTimerEndElapsedMs = prev.sleepTimerEndElapsedMs,
            sleepTimerRemainingMs = remMs,
            pitchSemitones = prev.pitchSemitones,
            abPointAMs = if (prev.currentPath == currentPath) prev.abPointAMs else null,
            abPointBMs = if (prev.currentPath == currentPath) prev.abPointBMs else null,
            abLoopActive = if (prev.currentPath == currentPath) prev.abLoopActive else false,
            mimeType = if (prev.currentPath == currentPath) prev.mimeType else "",
            sampleRateHz = if (prev.currentPath == currentPath) prev.sampleRateHz else 0,
            bitrateBps = if (prev.currentPath == currentPath) prev.bitrateBps else 0,
            channelCount = if (prev.currentPath == currentPath) prev.channelCount else 0
        )
    }

    private fun queryMediaExt(c: MediaController) {
        sendCustomCommand(c, TodFilesAudioService.CMD_QUERY_MEDIA_EXT, Bundle.EMPTY)
    }

    private fun sendCustomCommand(c: MediaController, action: String, args: Bundle) {
        val future = c.sendCustomCommand(SessionCommand(action, Bundle.EMPTY), args)
        future.addListener({
            runCatching { future.get() }
                .onSuccess { res ->
                    if (res.resultCode == SessionResult.RESULT_SUCCESS) {
                        applyExtBundle(res.extras)
                    }
                }
        }, ContextCompat.getMainExecutor(app))
    }

    private fun applyExtBundle(extras: Bundle) {
        val sessionId = extras.getInt(TodFilesAudioService.EXTRA_AUDIO_SESSION_ID, 0)
        val sleepMode = runCatching {
            SleepTimerMode.valueOf(extras.getString(TodFilesAudioService.EXTRA_SLEEP_MODE, SleepTimerMode.OFF.name))
        }.getOrDefault(SleepTimerMode.OFF)
        val sleepEnd = extras.getLong(TodFilesAudioService.EXTRA_SLEEP_END_ELAPSED, 0L)
        val sleepRem = if (sleepMode == SleepTimerMode.DURATION && sleepEnd > 0L) {
            (sleepEnd - SystemClock.elapsedRealtime()).coerceAtLeast(0L)
        } else 0L

        val abA = extras.getLong(TodFilesAudioService.EXTRA_AB_POINT_A, -1L).takeIf { it >= 0L }
        val abB = extras.getLong(TodFilesAudioService.EXTRA_AB_POINT_B, -1L).takeIf { it >= 0L }
        val abActive = extras.getBoolean(TodFilesAudioService.EXTRA_AB_ACTIVE, false)
        _state.value = _state.value.copy(
            audioSessionId = sessionId,
            sleepTimerMode = sleepMode,
            sleepTimerEndElapsedMs = sleepEnd,
            sleepTimerRemainingMs = sleepRem,
            pitchSemitones = extras.getFloat(TodFilesAudioService.EXTRA_PITCH_SEMITONES, _state.value.pitchSemitones),
            abPointAMs = abA,
            abPointBMs = abB,
            abLoopActive = abActive,
            mimeType = extras.getString(TodFilesAudioService.EXTRA_TECH_MIME, _state.value.mimeType).orEmpty(),
            sampleRateHz = extras.getInt(TodFilesAudioService.EXTRA_TECH_SAMPLE_RATE, _state.value.sampleRateHz),
            bitrateBps = extras.getInt(TodFilesAudioService.EXTRA_TECH_BITRATE, _state.value.bitrateBps),
            channelCount = extras.getInt(TodFilesAudioService.EXTRA_TECH_CHANNELS, _state.value.channelCount)
        )

        val engine = runCatching {
            AudioDspEngineType.valueOf(extras.getString(TodFilesAudioService.EXTRA_DSP_ENGINE, AudioDspEngineType.NONE.name))
        }.getOrDefault(AudioDspEngineType.NONE)
        val freqs = extras.getFloatArray(TodFilesAudioService.EXTRA_DSP_BAND_FREQS) ?: FloatArray(0)
        val mins = extras.getFloatArray(TodFilesAudioService.EXTRA_DSP_BAND_MINS) ?: FloatArray(0)
        val maxs = extras.getFloatArray(TodFilesAudioService.EXTRA_DSP_BAND_MAXS) ?: FloatArray(0)
        val gains = extras.getFloatArray(TodFilesAudioService.EXTRA_DSP_BAND_GAINS) ?: FloatArray(0)
        val bands = freqs.indices.map { i ->
            AudioBandSpec(
                index = i,
                centerFreqHz = freqs[i],
                minDb = mins.getOrElse(i) { -12f },
                maxDb = maxs.getOrElse(i) { 12f },
                effectiveGainDb = gains.getOrElse(i) { 0f }
            )
        }
        _dspStatus.value = AudioDspRuntimeStatus(
            requestedEnabled = extras.getBoolean(TodFilesAudioService.EXTRA_DSP_REQ_ENABLED, false),
            effectiveEnabled = extras.getBoolean(TodFilesAudioService.EXTRA_DSP_EFF_ENABLED, false),
            engineType = engine,
            attachedSessionId = sessionId,
            channelCount = extras.getInt(TodFilesAudioService.EXTRA_DSP_CHANNELS, 2),
            bands = bands,
            supportsPreamp = extras.getBoolean(TodFilesAudioService.EXTRA_DSP_SUP_PREAMP, false),
            supportsLimiter = extras.getBoolean(TodFilesAudioService.EXTRA_DSP_SUP_LIMITER, false),
            limiterEffective = extras.getBoolean(TodFilesAudioService.EXTRA_DSP_EFF_LIMITER, false),
            supportsBalance = extras.getBoolean(TodFilesAudioService.EXTRA_DSP_SUP_BALANCE, false),
            balanceEffective = extras.getBoolean(TodFilesAudioService.EXTRA_DSP_EFF_BALANCE, false),
            supportsMbc = extras.getBoolean(TodFilesAudioService.EXTRA_DSP_SUP_MBC, false),
            mbcEffective = extras.getBoolean(TodFilesAudioService.EXTRA_DSP_EFF_MBC, false),
            headroomCompensationDb = extras.getFloat(TodFilesAudioService.EXTRA_DSP_HEADROOM_DB, 0f),
            offloadDisabledForDsp = extras.getBoolean(TodFilesAudioService.EXTRA_DSP_OFFLOAD_DISABLED, false),
            errorNote = extras.getString(TodFilesAudioService.EXTRA_DSP_ERROR)
        )
        updateProgressLoop()
    }

    private fun updateProgressLoop() {
        val hasSleepCountdown = _state.value.sleepTimerMode == SleepTimerMode.DURATION &&
            _state.value.sleepTimerEndElapsedMs > 0L
        val shouldPoll = visibleConsumers > 0 && (controller?.isPlaying == true || hasSleepCountdown)
        if (!shouldPoll) {
            progressJob?.cancel()
            progressJob = null
            return
        }
        if (progressJob?.isActive == true) return
        progressJob = scope.launch {
            while (isActive) {
                val c = controller ?: break
                val st = _state.value
                val sleepActive = st.sleepTimerMode == SleepTimerMode.DURATION && st.sleepTimerEndElapsedMs > 0L
                if (visibleConsumers <= 0 || (!c.isPlaying && !sleepActive)) break
                val dur = c.duration.takeIf { it > 0L } ?: st.durationMs
                val pos = c.currentPosition.coerceAtLeast(0L).let { p ->
                    if (dur > 0L) p.coerceAtMost(dur) else p
                }
                val remMs = if (sleepActive) {
                    (st.sleepTimerEndElapsedMs - SystemClock.elapsedRealtime()).coerceAtLeast(0L)
                } else 0L
                val nextMode = if (sleepActive && remMs == 0L) SleepTimerMode.OFF else st.sleepTimerMode
                _state.value = st.copy(
                    positionMs = pos,
                    durationMs = dur,
                    sleepTimerMode = nextMode,
                    sleepTimerRemainingMs = remMs
                )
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

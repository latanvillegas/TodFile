package com.example.service

import android.app.PendingIntent
import android.content.Intent
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Bundle
import android.os.Process
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionParameters.AudioOffloadPreferences
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionError
import androidx.media3.session.SessionResult
import com.example.MainActivity
import com.example.R
import com.example.core.fs.AudioDspScope
import com.example.core.fs.AudioErrorRecoveryGuard
import com.example.core.fs.MediaErrorCategory
import com.example.core.fs.MediaSlot
import com.example.core.fs.MediaSourceGuard
import com.example.core.fs.PlaybackObservationAction
import com.example.core.fs.RepeatMode
import com.example.core.fs.SleepTimerMode
import com.example.data.AppPreferences
import com.example.data.MediaThumbnailLoader
import com.example.media.AudioEffectsController
import com.example.media.OfflineMediaFactory
import com.example.media.PlaybackCoordinator
import com.example.media.PlaybackRegistration
import com.example.media.SleepTimerController
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File

data class AudioPlaybackState(
    val queue: List<String> = emptyList(),
    val currentIndex: Int = -1,
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val shuffle: Boolean = false,
    val repeatMode: RepeatMode = RepeatMode.OFF,
    val playbackSpeed: Float = 1.0f,
    val errorMessage: String? = null,
    val artworkBytes: ByteArray? = null,
    val artworkKey: String? = null,
    val audioSessionId: Int = 0,
    val sleepTimerMode: SleepTimerMode = SleepTimerMode.OFF,
    val sleepTimerEndElapsedMs: Long = 0L,
    val sleepTimerRemainingMs: Long = 0L
) {
    val currentPath: String? get() = queue.getOrNull(currentIndex)
    val hasTrack: Boolean get() = currentPath != null

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is AudioPlaybackState) return false
        return queue == other.queue &&
            currentIndex == other.currentIndex &&
            title == other.title &&
            artist == other.artist &&
            album == other.album &&
            isPlaying == other.isPlaying &&
            positionMs == other.positionMs &&
            durationMs == other.durationMs &&
            shuffle == other.shuffle &&
            repeatMode == other.repeatMode &&
            playbackSpeed == other.playbackSpeed &&
            errorMessage == other.errorMessage &&
            artworkKey == other.artworkKey &&
            audioSessionId == other.audioSessionId &&
            sleepTimerMode == other.sleepTimerMode &&
            sleepTimerEndElapsedMs == other.sleepTimerEndElapsedMs &&
            sleepTimerRemainingMs == other.sleepTimerRemainingMs
    }

    override fun hashCode(): Int {
        var result = queue.hashCode()
        result = 31 * result + currentIndex
        result = 31 * result + title.hashCode()
        result = 31 * result + artist.hashCode()
        result = 31 * result + album.hashCode()
        result = 31 * result + isPlaying.hashCode()
        result = 31 * result + positionMs.hashCode()
        result = 31 * result + durationMs.hashCode()
        result = 31 * result + shuffle.hashCode()
        result = 31 * result + repeatMode.hashCode()
        result = 31 * result + playbackSpeed.hashCode()
        result = 31 * result + (errorMessage?.hashCode() ?: 0)
        result = 31 * result + (artworkKey?.hashCode() ?: 0)
        result = 31 * result + audioSessionId
        result = 31 * result + sleepTimerMode.hashCode()
        result = 31 * result + sleepTimerEndElapsedMs.hashCode()
        result = 31 * result + sleepTimerRemainingMs.hashCode()
        return result
    }
}

/**
 * 100% offline Media3 MediaSessionService backed by a single ExoPlayer instance:
 * - exported=false with strict ControllerInfo validation (own app + legitimate system controllers)
 * - Strictly local/content:// DataSource (network schemes rejected at both callback and DataSource)
 * - Media3 manages AudioFocus, ACTION_AUDIO_BECOMING_NOISY, media notifications, lockscreen controls,
 *   queue, Shuffle, Repeat OFF/ALL/ONE, and foreground promotion/detachment automatically
 * - Delegates local WakeLock lifecycle to Media3 (C.WAKE_MODE_LOCAL); zero manual WakeLocks,
 *   zero persistent polling, releases all resources on destroy / task removal when idle
 */
@OptIn(UnstableApi::class)
class TodFilesAudioService : MediaSessionService() {

    private var player: ExoPlayer? = null
    private var mediaSession: MediaSession? = null
    private var coordinationHandle: PlaybackRegistration? = null
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var artworkJob: Job? = null
    private var lastArtworkMediaId: String? = null
    private val errorGuard = AudioErrorRecoveryGuard()
    private val audioEffects = AudioEffectsController(AudioDspScope.MUSIC)
    private lateinit var sleepTimer: SleepTimerController
    private lateinit var appPrefs: AppPreferences
    private var lastChannelCount: Int = 2

    private val playerListener = object : Player.Listener {
        override fun onAudioSessionIdChanged(audioSessionId: Int) {
            applyMusicDspFromPrefs(sessionIdOverride = audioSessionId)
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) {
                if (sleepTimer.notifyItemEndedOrTransitioned()) {
                    return
                }
            }
            if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED) {
                errorGuard.reset()
                lastArtworkMediaId = null
            }
            enrichCurrentTrackMetadataAsync(mediaItem)
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            val handle = coordinationHandle ?: return
            if (playWhenReady) {
                if (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST) {
                    PlaybackCoordinator.requestPlaybackStart(handle)
                } else if (PlaybackCoordinator.onPlaybackObserved(handle) == PlaybackObservationAction.PAUSE_SELF) {
                    player?.pause()
                }
            } else {
                PlaybackCoordinator.onPlaybackStopped(handle)
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            val handle = coordinationHandle
            if (isPlaying) {
                if (handle != null &&
                    PlaybackCoordinator.onPlaybackObserved(handle) == PlaybackObservationAction.PAUSE_SELF
                ) {
                    player?.pause()
                    return
                }
                if (player?.playerError == null) {
                    errorGuard.reset()
                }
            } else if (handle != null && player?.playWhenReady == false) {
                PlaybackCoordinator.onPlaybackStopped(handle)
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_READY && player?.playerError == null) {
                errorGuard.reset()
                updateChannelCountFromPlayer()
                applyMusicDspFromPrefs()
            } else if (playbackState == Player.STATE_ENDED) {
                sleepTimer.notifyItemEndedOrTransitioned()
                coordinationHandle?.let { PlaybackCoordinator.onPlaybackStopped(it) }
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            val active = player ?: return
            val repeatMode = when (active.repeatMode) {
                Player.REPEAT_MODE_ALL -> RepeatMode.ALL
                Player.REPEAT_MODE_ONE -> RepeatMode.ONE
                else -> RepeatMode.OFF
            }
            val category = OfflineMediaFactory.classifyPlaybackException(error)
            val canAutoSkip = category != MediaErrorCategory.UNKNOWN &&
                active.hasNextMediaItem() &&
                errorGuard.recordError(active.mediaItemCount, repeatMode)
            if (canAutoSkip) {
                active.seekToNextMediaItem()
                active.prepare()
                active.play()
            } else {
                active.pause()
                coordinationHandle?.let { PlaybackCoordinator.onPlaybackStopped(it) }
            }
        }
    }

    private val sessionCallback = object : MediaSession.Callback {
        override fun onConnect(
            session: MediaSession,
            controller: MediaSession.ControllerInfo
        ): MediaSession.ConnectionResult {
            if (!isAuthorizedController(session, controller)) {
                return MediaSession.ConnectionResult.reject()
            }
            if (isOwnAppController(controller)) {
                val sessionCommands = MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon()
                    .add(SessionCommand(CMD_RELOAD_MUSIC_DSP, Bundle.EMPTY))
                    .add(SessionCommand(CMD_SET_SLEEP_TIMER, Bundle.EMPTY))
                    .add(SessionCommand(CMD_SET_SPEED_PITCH, Bundle.EMPTY))
                    .add(SessionCommand(CMD_QUERY_MEDIA_EXT, Bundle.EMPTY))
                    .build()
                return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                    .setAvailableSessionCommands(sessionCommands)
                    .build()
            }
            // Least-privilege commands for system/notification/Bluetooth/lockscreen controllers:
            // transport, seek, repeat/shuffle, and read-only metadata/timeline; no queue mutation.
            val limitedPlayerCommands = Player.Commands.Builder()
                .addAll(
                    Player.COMMAND_PLAY_PAUSE,
                    Player.COMMAND_PREPARE,
                    Player.COMMAND_STOP,
                    Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM,
                    Player.COMMAND_SEEK_TO_DEFAULT_POSITION,
                    Player.COMMAND_SEEK_TO_NEXT,
                    Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
                    Player.COMMAND_SEEK_TO_PREVIOUS,
                    Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
                    Player.COMMAND_SEEK_BACK,
                    Player.COMMAND_SEEK_FORWARD,
                    Player.COMMAND_SET_REPEAT_MODE,
                    Player.COMMAND_SET_SHUFFLE_MODE,
                    Player.COMMAND_GET_CURRENT_MEDIA_ITEM,
                    Player.COMMAND_GET_TIMELINE,
                    Player.COMMAND_GET_METADATA,
                    Player.COMMAND_GET_VOLUME
                )
                .build()
            return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                .setAvailablePlayerCommands(limitedPlayerCommands)
                .build()
        }

        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>
        ): ListenableFuture<MutableList<MediaItem>> {
            if (!isOwnAppController(controller)) {
                return Futures.immediateFuture(mutableListOf())
            }
            val sanitized = mediaItems.mapNotNull { sanitizeMediaItem(it) }.toMutableList()
            return Futures.immediateFuture(sanitized)
        }

        override fun onSetMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
            startIndex: Int,
            startPositionMs: Long
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
            if (!isOwnAppController(controller)) {
                return Futures.immediateFuture(
                    MediaSession.MediaItemsWithStartPosition(emptyList(), C.INDEX_UNSET, C.TIME_UNSET)
                )
            }
            errorGuard.reset()
            val rawIds = mediaItems.map { it.mediaId.ifBlank { it.localConfiguration?.uri?.toString().orEmpty() } }
            val (allowedIds, mappedIdx) = MediaSourceGuard.filterAllowedSources(rawIds, startIndex)
            if (allowedIds.isEmpty()) {
                return Futures.immediateFuture(
                    MediaSession.MediaItemsWithStartPosition(emptyList(), C.INDEX_UNSET, C.TIME_UNSET)
                )
            }
            val built = allowedIds.mapNotNull { path ->
                val matching = mediaItems.firstOrNull {
                    it.mediaId == path || it.localConfiguration?.uri?.toString() == path
                }
                val title = matching?.mediaMetadata?.title?.toString()?.takeIf { it.isNotBlank() }
                    ?: fallbackTitleFor(path)
                val artist = matching?.mediaMetadata?.artist?.toString()?.takeIf { it.isNotBlank() }
                    ?: getString(R.string.audio_local_artist)
                val album = matching?.mediaMetadata?.albumTitle?.toString()
                OfflineMediaFactory.buildLocalMediaItem(path, title = title, artist = artist, album = album)
            }
            val safeStart = mappedIdx.coerceIn(0, (built.size - 1).coerceAtLeast(0))
            return Futures.immediateFuture(
                MediaSession.MediaItemsWithStartPosition(built, safeStart, startPositionMs)
            )
        }

        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle
        ): ListenableFuture<SessionResult> {
            if (!isOwnAppController(controller)) {
                return Futures.immediateFuture(SessionResult(SessionError.ERROR_PERMISSION_DENIED))
            }
            return when (customCommand.customAction) {
                CMD_RELOAD_MUSIC_DSP -> {
                    applyMusicDspFromPrefs(reloadDisk = true)
                    Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS, buildMediaExtBundle()))
                }
                CMD_SET_SLEEP_TIMER -> {
                    val modeName = args.getString(EXTRA_SLEEP_MODE, SleepTimerMode.OFF.name)
                    val mode = runCatching { SleepTimerMode.valueOf(modeName) }.getOrDefault(SleepTimerMode.OFF)
                    val minutes = args.getInt(EXTRA_SLEEP_MINUTES, 0)
                    when (mode) {
                        SleepTimerMode.OFF -> sleepTimer.cancel()
                        SleepTimerMode.DURATION -> if (minutes > 0) sleepTimer.startDurationMinutes(minutes) else sleepTimer.cancel()
                        SleepTimerMode.END_OF_ITEM -> sleepTimer.setEndOfCurrentItem()
                    }
                    Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS, buildMediaExtBundle()))
                }
                CMD_SET_SPEED_PITCH -> {
                    val spd = args.getFloat(EXTRA_SPEED, 1.0f).coerceIn(0.5f, 2.0f)
                    val preserve = args.getBoolean(EXTRA_PRESERVE_PITCH, true)
                    player?.playbackParameters = PlaybackParameters(spd, if (preserve) 1.0f else spd)
                    Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS, buildMediaExtBundle()))
                }
                CMD_QUERY_MEDIA_EXT -> {
                    Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS, buildMediaExtBundle()))
                }
                else -> Futures.immediateFuture(SessionResult(SessionError.ERROR_NOT_SUPPORTED))
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        appPrefs = AppPreferences(this)
        sleepTimer = SleepTimerController(serviceScope) {
            player?.pause()
            coordinationHandle?.let { PlaybackCoordinator.onPlaybackStopped(it) }
        }
        val isLowRam = OfflineMediaFactory.isLowRamDevice(this)
        val audioAttributes = AudioAttributes.Builder()
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .setUsage(C.USAGE_MEDIA)
            .build()

        val exoPlayer = ExoPlayer.Builder(this, OfflineMediaFactory.createRenderersFactory(this))
            .setMediaSourceFactory(OfflineMediaFactory.createLocalMediaSourceFactory(this))
            .setLoadControl(OfflineMediaFactory.createAudioLoadControl(isLowRam))
            .setAudioAttributes(audioAttributes, /* handleAudioFocus = */ true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .build()

        exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters
            .buildUpon()
            .setAudioOffloadPreferences(
                AudioOffloadPreferences.Builder()
                    .setAudioOffloadMode(AudioOffloadPreferences.AUDIO_OFFLOAD_MODE_ENABLED)
                    .setIsGaplessSupportRequired(false)
                    .setIsSpeedChangeSupportRequired(false)
                    .build()
            )
            .build()

        audioEffects.captureOriginalOffloadPolicy(exoPlayer)
        coordinationHandle = PlaybackCoordinator.register(MediaSlot.AUDIO, exoPlayer)
        exoPlayer.addListener(playerListener)
        player = exoPlayer
        applyMusicDspFromPrefs(reloadDisk = true)

        // Intercept playback starts from ALL MediaSession controllers (own app, Bluetooth,
        // headsets, media notifications, and lockscreen) BEFORE ExoPlayer starts playing.
        val sessionPlayer = object : ForwardingPlayer(exoPlayer) {
            override fun play() {
                coordinationHandle?.let { PlaybackCoordinator.requestPlaybackStart(it) }
                super.play()
            }

            override fun setPlayWhenReady(playWhenReady: Boolean) {
                if (playWhenReady) {
                    coordinationHandle?.let { PlaybackCoordinator.requestPlaybackStart(it) }
                }
                super.setPlayWhenReady(playWhenReady)
            }
        }

        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        mediaSession = MediaSession.Builder(this, sessionPlayer)
            .setId("TodFilesAudio")
            .setSessionActivity(openIntent)
            .setCallback(sessionCallback)
            .build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? {
        val session = mediaSession ?: return null
        return if (isAuthorizedController(session, controllerInfo)) session else null
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        val active = player
        if (active == null || !active.playWhenReady || active.mediaItemCount == 0 ||
            active.playbackState == Player.STATE_ENDED
        ) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        sleepTimer.cancel()
        artworkJob?.cancel()
        lastArtworkMediaId = null
        coordinationHandle?.let { PlaybackCoordinator.unregister(it) }
        coordinationHandle = null
        mediaSession?.release()
        mediaSession = null
        player?.let {
            audioEffects.release(it)
            it.removeListener(playerListener)
            it.release()
        } ?: audioEffects.release(null)
        player = null
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun updateChannelCountFromPlayer() {
        val active = player ?: return
        val fmt = active.audioFormat
        if (fmt != null && fmt.channelCount > 0) {
            lastChannelCount = fmt.channelCount.coerceIn(1, 8)
        }
    }

    private fun applyMusicDspFromPrefs(
        reloadDisk: Boolean = false,
        sessionIdOverride: Int? = null
    ) {
        val active = player ?: return
        val currentPrefs = if (reloadDisk) appPrefs.reloadFromDisk() else appPrefs.state.value
        audioEffects.applyOffloadPolicy(active, currentPrefs.musicDspProfile, currentPrefs.mediaEfficiencyMode)
        val sid = sessionIdOverride ?: active.audioSessionId
        audioEffects.apply(sid, currentPrefs.musicDspProfile, currentPrefs.mediaEfficiencyMode, lastChannelCount)
    }

    private fun buildMediaExtBundle(): Bundle {
        val dsp = audioEffects.status.value
        val sleep = sleepTimer.state.value
        val active = player
        return Bundle().apply {
            putInt(EXTRA_AUDIO_SESSION_ID, active?.audioSessionId?.takeIf { it > 0 && it != C.AUDIO_SESSION_ID_UNSET } ?: 0)
            putString(EXTRA_SLEEP_MODE, sleep.mode.name)
            putLong(EXTRA_SLEEP_END_ELAPSED, sleep.endElapsedMs)
            putBoolean(EXTRA_DSP_REQ_ENABLED, dsp.requestedEnabled)
            putBoolean(EXTRA_DSP_EFF_ENABLED, dsp.effectiveEnabled)
            putString(EXTRA_DSP_ENGINE, dsp.engineType.name)
            putInt(EXTRA_DSP_CHANNELS, dsp.channelCount)
            putBoolean(EXTRA_DSP_SUP_PREAMP, dsp.supportsPreamp)
            putBoolean(EXTRA_DSP_SUP_LIMITER, dsp.supportsLimiter)
            putBoolean(EXTRA_DSP_EFF_LIMITER, dsp.limiterEffective)
            putBoolean(EXTRA_DSP_SUP_BALANCE, dsp.supportsBalance)
            putBoolean(EXTRA_DSP_EFF_BALANCE, dsp.balanceEffective)
            putBoolean(EXTRA_DSP_SUP_MBC, dsp.supportsMbc)
            putBoolean(EXTRA_DSP_EFF_MBC, dsp.mbcEffective)
            putFloat(EXTRA_DSP_HEADROOM_DB, dsp.headroomCompensationDb)
            putBoolean(EXTRA_DSP_OFFLOAD_DISABLED, dsp.offloadDisabledForDsp)
            putString(EXTRA_DSP_ERROR, dsp.errorNote)
            putFloatArray(EXTRA_DSP_BAND_FREQS, dsp.bands.map { it.centerFreqHz }.toFloatArray())
            putFloatArray(EXTRA_DSP_BAND_MINS, dsp.bands.map { it.minDb }.toFloatArray())
            putFloatArray(EXTRA_DSP_BAND_MAXS, dsp.bands.map { it.maxDb }.toFloatArray())
            putFloatArray(EXTRA_DSP_BAND_GAINS, dsp.bands.map { it.effectiveGainDb }.toFloatArray())
        }
    }

    private fun isOwnAppController(controller: MediaSession.ControllerInfo): Boolean =
        controller.packageName == packageName || controller.uid == Process.myUid()

    private fun isAuthorizedController(
        session: MediaSession,
        controller: MediaSession.ControllerInfo
    ): Boolean {
        if (isOwnAppController(controller)) return true
        if (controller.uid == Process.SYSTEM_UID) return true
        return session.isMediaNotificationController(controller) ||
            session.isAutoCompanionController(controller) ||
            session.isAutomotiveController(controller)
    }

    private fun sanitizeMediaItem(item: MediaItem): MediaItem? {
        val raw = item.mediaId.ifBlank { item.localConfiguration?.uri?.toString().orEmpty() }
        if (!MediaSourceGuard.isAllowedSource(raw)) return null
        val title = item.mediaMetadata.title?.toString()?.takeIf { it.isNotBlank() }
            ?: fallbackTitleFor(raw)
        val artist = item.mediaMetadata.artist?.toString()?.takeIf { it.isNotBlank() }
            ?: getString(R.string.audio_local_artist)
        val album = item.mediaMetadata.albumTitle?.toString()
        return OfflineMediaFactory.buildLocalMediaItem(raw, title = title, artist = artist, album = album)
    }

    private fun fallbackTitleFor(pathOrUri: String): String =
        if (pathOrUri.startsWith("content://", ignoreCase = true)) {
            Uri.parse(pathOrUri).lastPathSegment?.substringAfterLast('/')?.substringBeforeLast('.')
                ?.takeIf { it.isNotBlank() } ?: getString(R.string.audio_local_artist)
        } else {
            File(pathOrUri).nameWithoutExtension.ifBlank { File(pathOrUri).name }
        }

    private fun enrichCurrentTrackMetadataAsync(mediaItem: MediaItem?) {
        val item = mediaItem ?: return
        val source = item.mediaId
        if (source.isBlank() || source == lastArtworkMediaId) return
        if (!MediaSourceGuard.isAllowedSource(source)) return
        lastArtworkMediaId = source
        artworkJob?.cancel()

        artworkJob = serviceScope.launch {
            val isContentUri = source.startsWith("content://", ignoreCase = true)
            val fallbackTitle = fallbackTitleFor(source)
            val fallbackArtist = getString(R.string.audio_local_artist)
            val enriched = withContext(Dispatchers.IO) {
                val (title, artist, album) = readTrackTags(source, isContentUri, fallbackTitle, fallbackArtist)
                val artBytes = MediaThumbnailLoader.loadAudioArtwork(
                    path = source,
                    context = this@TodFilesAudioService,
                    reqSizePx = 384
                )?.let { compressArtworkForSession(it) }
                Triple(Triple(title, artist, album), artBytes, source)
            }
            val active = player ?: return@launch
            if (active.playerError != null) return@launch
            val currentIdx = active.currentMediaItemIndex
            val currentItem = active.currentMediaItem ?: return@launch
            if (currentItem.mediaId != enriched.third || currentIdx < 0) return@launch

            val (tags, artBytes, _) = enriched
            val metaBuilder = currentItem.mediaMetadata.buildUpon()
                .setTitle(tags.first)
                .setArtist(tags.second)
            if (!tags.third.isNullOrBlank()) {
                metaBuilder.setAlbumTitle(tags.third)
            }
            if (artBytes != null) {
                metaBuilder.setArtworkData(artBytes, MediaMetadata.PICTURE_TYPE_FRONT_COVER)
            }
            val updated = currentItem.buildUpon().setMediaMetadata(metaBuilder.build()).build()
            active.replaceMediaItem(currentIdx, updated)
        }
    }

    private fun readTrackTags(
        path: String,
        isContentUri: Boolean,
        fallbackTitle: String,
        fallbackArtist: String
    ): Triple<String, String, String?> {
        val retriever = MediaMetadataRetriever()
        return runCatching {
            if (isContentUri) {
                retriever.setDataSource(this, Uri.parse(path))
            } else {
                retriever.setDataSource(path)
            }
            val title = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
                ?.takeIf { it.isNotBlank() } ?: fallbackTitle
            val artist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                ?.takeIf { it.isNotBlank() } ?: fallbackArtist
            val album = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)
                ?.takeIf { it.isNotBlank() }
            Triple(title, artist, album)
        }.getOrDefault(Triple(fallbackTitle, fallbackArtist, null)).also {
            runCatching { retriever.release() }
        }
    }

    private fun compressArtworkForSession(bitmap: Bitmap): ByteArray? = runCatching {
        val maxSide = 384
        val target = if (bitmap.width > maxSide || bitmap.height > maxSide) {
            val ratio = maxSide.toFloat() / maxOf(bitmap.width, bitmap.height).toFloat()
            Bitmap.createScaledBitmap(
                bitmap,
                (bitmap.width * ratio).toInt().coerceAtLeast(1),
                (bitmap.height * ratio).toInt().coerceAtLeast(1),
                true
            )
        } else {
            bitmap
        }
        val out = ByteArrayOutputStream()
        var quality = 82
        target.compress(Bitmap.CompressFormat.JPEG, quality, out)
        var bytes = out.toByteArray()
        while (bytes.size > 192 * 1024 && quality > 50) {
            out.reset()
            quality -= 12
            target.compress(Bitmap.CompressFormat.JPEG, quality, out)
            bytes = out.toByteArray()
        }
        if (target !== bitmap) target.recycle()
        if (bytes.size > 192 * 1024) null else bytes
    }.getOrNull()

    companion object {
        const val CMD_RELOAD_MUSIC_DSP = "com.example.todfiles.CMD_RELOAD_MUSIC_DSP"
        const val CMD_SET_SLEEP_TIMER = "com.example.todfiles.CMD_SET_SLEEP_TIMER"
        const val CMD_SET_SPEED_PITCH = "com.example.todfiles.CMD_SET_SPEED_PITCH"
        const val CMD_QUERY_MEDIA_EXT = "com.example.todfiles.CMD_QUERY_MEDIA_EXT"

        const val EXTRA_AUDIO_SESSION_ID = "audio_session_id"
        const val EXTRA_SLEEP_MODE = "sleep_mode"
        const val EXTRA_SLEEP_MINUTES = "sleep_minutes"
        const val EXTRA_SLEEP_END_ELAPSED = "sleep_end_elapsed"
        const val EXTRA_SPEED = "playback_speed"
        const val EXTRA_PRESERVE_PITCH = "preserve_pitch"

        const val EXTRA_DSP_REQ_ENABLED = "dsp_req_enabled"
        const val EXTRA_DSP_EFF_ENABLED = "dsp_eff_enabled"
        const val EXTRA_DSP_ENGINE = "dsp_engine"
        const val EXTRA_DSP_CHANNELS = "dsp_channels"
        const val EXTRA_DSP_SUP_PREAMP = "dsp_sup_preamp"
        const val EXTRA_DSP_SUP_LIMITER = "dsp_sup_limiter"
        const val EXTRA_DSP_EFF_LIMITER = "dsp_eff_limiter"
        const val EXTRA_DSP_SUP_BALANCE = "dsp_sup_balance"
        const val EXTRA_DSP_EFF_BALANCE = "dsp_eff_balance"
        const val EXTRA_DSP_SUP_MBC = "dsp_sup_mbc"
        const val EXTRA_DSP_EFF_MBC = "dsp_eff_mbc"
        const val EXTRA_DSP_HEADROOM_DB = "dsp_headroom_db"
        const val EXTRA_DSP_OFFLOAD_DISABLED = "dsp_offload_disabled"
        const val EXTRA_DSP_ERROR = "dsp_error"
        const val EXTRA_DSP_BAND_FREQS = "dsp_band_freqs"
        const val EXTRA_DSP_BAND_MINS = "dsp_band_mins"
        const val EXTRA_DSP_BAND_MAXS = "dsp_band_maxs"
        const val EXTRA_DSP_BAND_GAINS = "dsp_band_gains"
    }
}

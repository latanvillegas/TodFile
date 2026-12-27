package com.example.ui.screens

import android.app.Activity
import android.app.PictureInPictureParams
import android.content.Context
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.media.AudioManager
import android.net.Uri
import android.util.Rational
import android.util.TypedValue
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.RotateRight
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.Audiotrack
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.ScreenRotation
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.PlayerView
import com.example.R
import com.example.core.fs.ActiveFileTracker
import com.example.core.fs.AudioDspProfile
import com.example.core.fs.AudioDspScope
import com.example.core.fs.CustomAudioPreset
import com.example.core.fs.CustomVideoPreset
import com.example.core.fs.FileTypeClassifier
import com.example.core.fs.MediaEfficiencyMode
import com.example.core.fs.MediaErrorCategory
import com.example.core.fs.MediaSlot
import com.example.core.fs.MediaSourceGuard
import com.example.core.fs.PlaybackObservationAction
import com.example.core.fs.SleepTimerMode
import com.example.core.fs.SubtitleCandidate
import com.example.core.fs.SubtitleStylePrefs
import com.example.core.fs.VideoAspectMode
import com.example.core.fs.VideoHdrClass
import com.example.core.fs.VideoOrientationMode
import com.example.core.fs.VideoPlayerBehaviorPrefs
import com.example.core.fs.VideoVisualProfile
import com.example.media.AudioEffectsController
import com.example.media.OfflineMediaFactory
import com.example.media.PlaybackCoordinator
import com.example.media.PlaybackRegistration
import com.example.media.SleepTimerController
import com.example.media.VideoEffectsController
import com.example.media.VideoEffectsStatus
import com.example.ui.components.AudioDspDialog
import com.example.ui.components.SleepTimerDialog
import com.example.ui.components.SubtitleStyleDialog
import com.example.ui.components.VideoImageSettingsDialog
import com.example.ui.components.VideoTechInfoDialog
import com.example.ui.theme.TodFilesColors
import com.example.ui.theme.TodFilesRadius
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.abs

private data class TrackOption(
    val id: String,
    val label: String,
    val groupIndex: Int,
    val trackIndex: Int,
    val selected: Boolean
)

/**
 * 100% offline Media3 ExoPlayer + PlayerView (SurfaceView default) video screen with:
 * - Shared AudioEffectsController (DynamicsProcessing + Equalizer fallback, video profile)
 * - Real-time GPU VideoEffectsController (single-pass RgbMatrix + ScaleAndRotateTransformation)
 * - Shared monotonic SleepTimerController
 * - Audio-only mode (disables C.TRACK_TYPE_VIDEO) + handoff to existing TodFilesAudioService
 * - Gestures (double-tap seek, horizontal drag seek, vertical brightness/volume, pinch-to-zoom/pan)
 * - Lock controls, auto-hide, speed + preserve pitch, Repeat One, A-B loop, queue navigation,
 *   resume position, orientation mode, rotation, FIT/FILL/ZOOM/ORIGINAL, PiP, subtitle styling,
 *   technical info, and hardware keyboard shortcuts.
 */
@OptIn(UnstableApi::class)
@Composable
fun VideoPlayerScreen(
    path: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    queuePaths: List<String> = emptyList(),
    initialIndex: Int = 0,
    isInPipMode: Boolean = false,
    defaultAspectMode: VideoAspectMode = VideoAspectMode.FIT,
    efficiencyMode: MediaEfficiencyMode = MediaEfficiencyMode.ORIGINAL,
    videoDspProfile: AudioDspProfile = AudioDspProfile(enabled = false),
    customVideoAudioPresets: List<CustomAudioPreset> = emptyList(),
    videoVisualProfile: VideoVisualProfile = VideoVisualProfile(enabled = false),
    customVideoPresets: List<CustomVideoPreset> = emptyList(),
    subtitleStylePrefs: SubtitleStylePrefs = SubtitleStylePrefs(),
    videoBehaviorPrefs: VideoPlayerBehaviorPrefs = VideoPlayerBehaviorPrefs(),
    savedPositionMs: (String) -> Long = { 0L },
    onSaveVideoPosition: (String, Long, Long) -> Unit = { _, _, _ -> },
    onChangeEfficiencyMode: (MediaEfficiencyMode) -> Unit = {},
    onSaveVideoDspProfile: (AudioDspProfile) -> Unit = {},
    onResetVideoDspProfile: () -> Unit = {},
    onSaveCustomVideoAudioPreset: (String, AudioDspProfile) -> Unit = { _, _ -> },
    onRenameCustomVideoAudioPreset: (String, String) -> Unit = { _, _ -> },
    onDeleteCustomVideoAudioPreset: (String) -> Unit = {},
    onSaveVideoVisualProfile: (VideoVisualProfile) -> Unit = {},
    onResetVideoVisualProfile: () -> Unit = {},
    onSaveCustomVideoPreset: (String, VideoVisualProfile) -> Unit = { _, _ -> },
    onRenameCustomVideoPreset: (String, String) -> Unit = { _, _ -> },
    onDeleteCustomVideoPreset: (String) -> Unit = {},
    onSaveSubtitleStyle: (SubtitleStylePrefs) -> Unit = {},
    onResetSubtitleStyle: () -> Unit = {},
    onSaveVideoBehavior: (VideoPlayerBehaviorPrefs) -> Unit = {},
    onHandoffToBackgroundAudio: (String, Long, Float, Boolean) -> Unit = { _, _, _, _ -> },
    onPauseBackgroundAudio: () -> Unit = {},
    onOpenExternal: (String) -> Unit = {},
    onNotify: (String) -> Unit = {}
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val activity = context as? Activity
    val lifecycleOwner = LocalLifecycleOwner.current
    val uiScope = rememberCoroutineScope()
    val audioManager = remember(context) { context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager }
    val focusRequester = remember { FocusRequester() }

    val effectiveQueue = remember(path, queuePaths) {
        if (queuePaths.isNotEmpty()) queuePaths else listOf(path)
    }
    var currentQueueIdx by rememberSaveable(effectiveQueue) {
        mutableIntStateOf(
            if (initialIndex in effectiveQueue.indices) initialIndex
            else effectiveQueue.indexOf(path).coerceAtLeast(0)
        )
    }
    val activePath = effectiveQueue.getOrNull(currentQueueIdx) ?: path
    val isContentUri = activePath.startsWith("content://", ignoreCase = true)
    val displayName = remember(activePath) {
        if (isContentUri) {
            Uri.parse(activePath).lastPathSegment?.substringAfterLast('/') ?: activePath
        } else {
            File(activePath).name
        }
    }
    val fileSizeBytes = remember(activePath) {
        if (isContentUri) 0L else runCatching { File(activePath).length() }.getOrDefault(0L)
    }
    val pipSupported = remember(context) {
        context.packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)
    }

    var positionMs by rememberSaveable(activePath) {
        mutableLongStateOf(if (videoBehaviorPrefs.autoResume) savedPositionMs(activePath).coerceAtLeast(0L) else 0L)
    }
    var durationMs by remember(activePath) { mutableLongStateOf(0L) }
    var isPlaying by remember { mutableStateOf(false) }
    var isMuted by rememberSaveable(activePath) { mutableStateOf(false) }
    var playbackSpeed by rememberSaveable(activePath) { mutableFloatStateOf(videoBehaviorPrefs.defaultSpeed.coerceIn(0.5f, 2.0f)) }
    var preservePitch by rememberSaveable { mutableStateOf(videoBehaviorPrefs.preservePitch) }
    var repeatOne by rememberSaveable(activePath) { mutableStateOf(false) }
    var abStartMs by rememberSaveable(activePath) { mutableLongStateOf(-1L) }
    var abEndMs by rememberSaveable(activePath) { mutableLongStateOf(-1L) }
    var aspectModeName by rememberSaveable { mutableStateOf(defaultAspectMode.name) }
    var isFullscreen by rememberSaveable { mutableStateOf(false) }
    var controlsLocked by rememberSaveable { mutableStateOf(false) }
    var controlsVisible by remember { mutableStateOf(true) }
    var audioOnlyMode by rememberSaveable { mutableStateOf(false) }
    var errorCategory by remember(activePath) { mutableStateOf<MediaErrorCategory?>(null) }
    var videoWidth by remember { mutableIntStateOf(16) }
    var videoHeight by remember { mutableIntStateOf(9) }
    var containerSize by remember { mutableStateOf(IntSize.Zero) }
    var videoFormatState by remember(activePath) { mutableStateOf<Format?>(null) }
    var audioFormatState by remember(activePath) { mutableStateOf<Format?>(null) }
    var currentSessionId by remember { mutableIntStateOf(0) }

    // Pinch-to-zoom / pan transform (reset on video change or aspect change)
    var zoomScale by remember(activePath) { mutableFloatStateOf(1f) }
    var zoomOffset by remember(activePath) { mutableStateOf(Offset.Zero) }

    // Live drafts for zero-disk-write slider preview
    var liveDspDraft by remember { mutableStateOf(videoDspProfile) }
    LaunchedEffect(videoDspProfile) { liveDspDraft = videoDspProfile }
    var liveVisualDraft by remember { mutableStateOf(videoVisualProfile) }
    LaunchedEffect(videoVisualProfile) { liveVisualDraft = videoVisualProfile }

    // Dialog toggles
    var showOverflowMenu by remember { mutableStateOf(false) }
    var showSpeedDialog by remember { mutableStateOf(false) }
    var showAudioDialog by remember { mutableStateOf(false) }
    var showSubtitleDialog by remember { mutableStateOf(false) }
    var showSubtitleStyleDialog by remember { mutableStateOf(false) }
    var showDspDialog by remember { mutableStateOf(false) }
    var showImageSettingsDialog by remember { mutableStateOf(false) }
    var showSleepDialog by remember { mutableStateOf(false) }
    var showTechInfoDialog by remember { mutableStateOf(false) }
    var showSeekStepDialog by remember { mutableStateOf(false) }

    var audioTracks by remember { mutableStateOf<List<TrackOption>>(emptyList()) }
    var subtitleTracks by remember { mutableStateOf<List<TrackOption>>(emptyList()) }
    var subtitlesDisabled by remember { mutableStateOf(false) }
    var companionSubtitles by remember(activePath) { mutableStateOf<List<SubtitleCandidate>>(emptyList()) }
    var externalSubtitleUris by remember(activePath) { mutableStateOf<List<Pair<Uri, String>>>(emptyList()) }

    // Transient HUD overlay for gestures (brightness, volume, seek delta)
    var hudMessage by remember { mutableStateOf<String?>(null) }
    var hudNonce by remember { mutableIntStateOf(0) }
    var interactionNonce by remember { mutableIntStateOf(0) }

    val anyDialogOpen = showSpeedDialog || showAudioDialog || showSubtitleDialog ||
        showSubtitleStyleDialog || showDspDialog || showImageSettingsDialog ||
        showSleepDialog || showTechInfoDialog || showSeekStepDialog || showOverflowMenu

    val aspectMode = runCatching { VideoAspectMode.valueOf(aspectModeName) }.getOrDefault(VideoAspectMode.FIT)

    val audioEffects = remember { AudioEffectsController(AudioDspScope.VIDEO) }
    val dspStatus by audioEffects.status.collectAsState()
    val videoEffects = remember { VideoEffectsController() }
    var visualStatus by remember { mutableStateOf(VideoEffectsStatus()) }
    var playerRef by remember { mutableStateOf<ExoPlayer?>(null) }

    val sleepTimer = remember(uiScope) {
        SleepTimerController(uiScope) {
            playerRef?.pause()
        }
    }
    val sleepState by sleepTimer.state.collectAsState()

    DisposableEffect(sleepTimer) {
        sleepTimer.registerUiConsumer()
        onDispose {
            sleepTimer.unregisterUiConsumer()
            sleepTimer.cancel()
        }
    }

    fun showHud(msg: String) {
        hudMessage = msg
        hudNonce++
    }

    LaunchedEffect(hudNonce) {
        if (hudMessage != null) {
            delay(1_100L)
            hudMessage = null
        }
    }

    // Auto-hide controls after configured idle time while playing & unlocked & no dialogs open.
    LaunchedEffect(controlsVisible, isPlaying, controlsLocked, anyDialogOpen, isInPipMode, interactionNonce, videoBehaviorPrefs.autoHideControlsMs, audioOnlyMode) {
        if (controlsVisible && isPlaying && !controlsLocked && !anyDialogOpen && !isInPipMode && !audioOnlyMode) {
            delay(videoBehaviorPrefs.autoHideControlsMs)
            controlsVisible = false
        }
    }

    val subtitlePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null && MediaSourceGuard.isAllowedSource(uri.toString())) {
            val label = uri.lastPathSegment?.substringAfterLast('/') ?: "Subtitle"
            val resolvedMime = MediaSourceGuard.subtitleMimeTypeFor(label)
                ?: context.contentResolver.getType(uri)?.lowercase()?.takeIf {
                    it == "text/vtt" || it == "text/x-ssa" ||
                        it == "application/x-subrip" || it == "application/ttml+xml"
                }
            if (resolvedMime != null && externalSubtitleUris.none { it.first == uri }) {
                externalSubtitleUris = externalSubtitleUris + (uri to label)
                subtitlesDisabled = false
            }
        }
    }

    LaunchedEffect(activePath) {
        if (!isContentUri) {
            companionSubtitles = withContext(Dispatchers.IO) {
                MediaSourceGuard.findCompanionSubtitles(activePath)
            }
        }
    }

    val isLowRam = remember(context) { OfflineMediaFactory.isLowRamDevice(context) }

    val exoPlayer = remember(activePath) {
        val attrs = AudioAttributes.Builder()
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
            .setUsage(C.USAGE_MEDIA)
            .build()
        ExoPlayer.Builder(context, OfflineMediaFactory.createRenderersFactory(context))
            .setMediaSourceFactory(OfflineMediaFactory.createLocalMediaSourceFactory(context))
            .setLoadControl(OfflineMediaFactory.createVideoLoadControl(isLowRam))
            .setAudioAttributes(attrs, /* handleAudioFocus = */ true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NONE)
            .build()
            .apply {
                volume = if (isMuted) 0f else 1f
                playbackParameters = PlaybackParameters(playbackSpeed, if (preservePitch) 1.0f else playbackSpeed)
                repeatMode = if (repeatOne) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
            }
    }

    LaunchedEffect(exoPlayer) {
        playerRef = exoPlayer
        audioEffects.captureOriginalOffloadPolicy(exoPlayer)
        videoEffects.reset()
        focusRequester.requestFocus()
    }

    // Apply shared Video DSP whenever profile, efficiency mode, session, or channel count changes.
    LaunchedEffect(exoPlayer, currentSessionId, liveDspDraft, efficiencyMode, audioFormatState) {
        val chCount = audioFormatState?.channelCount?.takeIf { it > 0 } ?: 2
        audioEffects.applyOffloadPolicy(exoPlayer, liveDspDraft, efficiencyMode)
        audioEffects.apply(currentSessionId, liveDspDraft, efficiencyMode, chCount)
    }

    // Apply GPU video effects cleanly with signature dedup and HDR/DRM guards.
    LaunchedEffect(exoPlayer, liveVisualDraft, efficiencyMode, videoFormatState, audioOnlyMode) {
        val hdrClass = videoEffects.detectHdrClass(videoFormatState)
        val isDrm = videoEffects.isDrmProtected(videoFormatState)
        val effectiveProfile = if (audioOnlyMode) liveVisualDraft.copy(enabled = false) else liveVisualDraft
        val plan = videoEffects.buildPlan(effectiveProfile, efficiencyMode, hdrClass, isDrm)
        visualStatus = plan.status
        videoEffects.applyPlan(exoPlayer, plan)
    }

    // Apply audio-only track disable to release video decoder resources.
    LaunchedEffect(exoPlayer, audioOnlyMode) {
        exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters
            .buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, audioOnlyMode)
            .build()
    }

    val defaultAudioLabel = stringResource(R.string.audio_track_default)
    val defaultSubLabel = stringResource(R.string.subtitle_track_default)
    var videoCoordHandle by remember(exoPlayer) { mutableStateOf<PlaybackRegistration?>(null) }

    DisposableEffect(exoPlayer, activePath) {
        val activeKey = if (!isContentUri) ActiveFileTracker.acquire(activePath) else null
        val handle = PlaybackCoordinator.register(MediaSlot.VIDEO, exoPlayer)
        videoCoordHandle = handle
        currentSessionId = exoPlayer.audioSessionId.takeIf { it > 0 && it != C.AUDIO_SESSION_ID_UNSET } ?: 0

        val listener = object : Player.Listener {
            override fun onAudioSessionIdChanged(audioSessionId: Int) {
                currentSessionId = audioSessionId.takeIf { it > 0 && it != C.AUDIO_SESSION_ID_UNSET } ?: 0
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                if (playWhenReady) {
                    if (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST) {
                        onPauseBackgroundAudio()
                        PlaybackCoordinator.requestPlaybackStart(handle)
                    } else if (PlaybackCoordinator.onPlaybackObserved(handle) == PlaybackObservationAction.PAUSE_SELF) {
                        exoPlayer.pause()
                    }
                } else {
                    PlaybackCoordinator.onPlaybackStopped(handle)
                }
            }

            override fun onIsPlayingChanged(playing: Boolean) {
                if (playing) {
                    if (PlaybackCoordinator.onPlaybackObserved(handle) == PlaybackObservationAction.PAUSE_SELF) {
                        exoPlayer.pause()
                        isPlaying = false
                        return
                    }
                    isPlaying = true
                    onPauseBackgroundAudio()
                } else {
                    isPlaying = false
                    if (!exoPlayer.playWhenReady) {
                        PlaybackCoordinator.onPlaybackStopped(handle)
                    }
                }
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT) {
                    sleepTimer.notifyItemEndedOrTransitioned()
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                val dur = exoPlayer.duration
                if (dur > 0L) durationMs = dur
                if (playbackState == Player.STATE_ENDED) {
                    isPlaying = false
                    val consumed = sleepTimer.notifyItemEndedOrTransitioned()
                    if (!consumed && currentQueueIdx < effectiveQueue.lastIndex && !repeatOne) {
                        onSaveVideoPosition(activePath, 0L, dur)
                    }
                    PlaybackCoordinator.onPlaybackStopped(handle)
                }
            }

            override fun onVideoSizeChanged(size: VideoSize) {
                if (size.width > 0 && size.height > 0) {
                    videoWidth = size.width
                    videoHeight = size.height
                }
            }

            override fun onTracksChanged(tracks: Tracks) {
                audioTracks = extractTrackOptions(tracks, C.TRACK_TYPE_AUDIO, defaultAudioLabel)
                subtitleTracks = extractTrackOptions(tracks, C.TRACK_TYPE_TEXT, defaultSubLabel)
                subtitlesDisabled = exoPlayer.trackSelectionParameters.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT)
                videoFormatState = exoPlayer.videoFormat
                audioFormatState = exoPlayer.audioFormat
            }

            override fun onPlayerError(error: PlaybackException) {
                // Safe automatic fallback to Original when GL video frame processing fails on device GPU.
                if (error.errorCode == PlaybackException.ERROR_CODE_VIDEO_FRAME_PROCESSING_FAILED ||
                    error.errorCode == PlaybackException.ERROR_CODE_VIDEO_FRAME_PROCESSOR_INIT_FAILED
                ) {
                    val resumeAt = exoPlayer.currentPosition.coerceAtLeast(0L)
                    videoEffects.triggerSafeFallbackToOriginal(exoPlayer)
                    visualStatus = visualStatus.copy(
                        effectiveEnabled = false,
                        fallbackActive = true,
                        limitationReason = resources.getString(R.string.video_visual_status_fallback)
                    )
                    onNotify(resources.getString(R.string.video_visual_status_fallback))
                    exoPlayer.seekTo(resumeAt)
                    exoPlayer.prepare()
                    exoPlayer.playWhenReady = true
                    return
                }
                errorCategory = OfflineMediaFactory.classifyPlaybackException(error)
                isPlaying = false
                PlaybackCoordinator.onPlaybackStopped(handle)
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            val savePos = exoPlayer.currentPosition.coerceAtLeast(0L)
            val saveDur = exoPlayer.duration.takeIf { it > 0L } ?: durationMs
            positionMs = savePos
            onSaveVideoPosition(activePath, savePos, saveDur)
            videoCoordHandle = null
            PlaybackCoordinator.unregister(handle)
            activeKey?.let { ActiveFileTracker.release(it) }
            audioEffects.release(exoPlayer)
            exoPlayer.removeListener(listener)
            exoPlayer.release()
        }
    }

    // Prepare MediaItem when source or subtitles change.
    LaunchedEffect(exoPlayer, activePath, companionSubtitles, externalSubtitleUris) {
        val resumePos = maxOf(exoPlayer.currentPosition, positionMs).coerceAtLeast(0L)
        val wasPlaying = exoPlayer.playWhenReady || resumePos == 0L || errorCategory == null
        val subConfigs = ArrayList<MediaItem.SubtitleConfiguration>()
        for (sub in companionSubtitles) {
            val uri = OfflineMediaFactory.toSafeUri(sub.path) ?: continue
            subConfigs.add(
                MediaItem.SubtitleConfiguration.Builder(uri)
                    .setMimeType(sub.mimeType)
                    .setLanguage(sub.languageTag)
                    .setLabel(sub.fileName)
                    .setSelectionFlags(0)
                    .build()
            )
        }
        for ((uri, label) in externalSubtitleUris) {
            val mime = MediaSourceGuard.subtitleMimeTypeFor(label) ?: "application/x-subrip"
            subConfigs.add(
                MediaItem.SubtitleConfiguration.Builder(uri)
                    .setMimeType(mime)
                    .setLabel(label)
                    .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
                    .build()
            )
        }
        val item = OfflineMediaFactory.buildLocalMediaItem(
            pathOrUri = activePath,
            title = displayName,
            subtitleConfigs = subConfigs
        )
        if (item == null) {
            errorCategory = MediaErrorCategory.SOURCE_IO
            return@LaunchedEffect
        }
        errorCategory = null
        if (wasPlaying) {
            onPauseBackgroundAudio()
            videoCoordHandle?.let { PlaybackCoordinator.requestPlaybackStart(it) }
        }
        exoPlayer.setMediaItem(item, resumePos)
        exoPlayer.prepare()
        exoPlayer.playWhenReady = wasPlaying
    }

    // Lifecycle awareness: preserve playback inside PiP on ON_PAUSE, save position always.
    DisposableEffect(lifecycleOwner, exoPlayer, isInPipMode, activePath) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> {
                    val pos = exoPlayer.currentPosition.coerceAtLeast(0L)
                    positionMs = pos
                    onSaveVideoPosition(activePath, pos, exoPlayer.duration.takeIf { it > 0L } ?: durationMs)
                    if (!isInPipMode && exoPlayer.isPlaying) {
                        exoPlayer.pause()
                    }
                }
                Lifecycle.Event.ON_STOP -> {
                    val pos = exoPlayer.currentPosition.coerceAtLeast(0L)
                    positionMs = pos
                    onSaveVideoPosition(activePath, pos, exoPlayer.duration.takeIf { it > 0L } ?: durationMs)
                    if (exoPlayer.isPlaying) {
                        exoPlayer.pause()
                    }
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Orientation preference (always restored to UNSPECIFIED on exit).
    DisposableEffect(videoBehaviorPrefs.orientationMode, activity) {
        val prev = activity?.requestedOrientation ?: ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        activity?.requestedOrientation = when (videoBehaviorPrefs.orientationMode) {
            VideoOrientationMode.AUTO -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            VideoOrientationMode.LANDSCAPE -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            VideoOrientationMode.PORTRAIT -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
        }
        onDispose {
            activity?.requestedOrientation = prev
        }
    }

    // Immersive fullscreen bars.
    DisposableEffect(isFullscreen, activity) {
        val window = activity?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, it.decorView) }
        if (controller != null) {
            if (isFullscreen) {
                controller.systemBarsBehavior =
                    WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                controller.hide(WindowInsetsCompat.Type.systemBars())
            } else {
                controller.show(WindowInsetsCompat.Type.systemBars())
            }
        }
        onDispose {
            controller?.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    // Intercept back press while controls are locked.
    BackHandler(enabled = controlsLocked) {
        controlsLocked = false
        controlsVisible = true
    }

    // Poll position ONLY while playing and either controls are visible or A-B loop is active.
    val abActive = abStartMs >= 0L && abEndMs > abStartMs + 250L
    LaunchedEffect(exoPlayer, isPlaying, isInPipMode, controlsVisible, abActive, abStartMs, abEndMs) {
        while (isActive && isPlaying && !isInPipMode && (controlsVisible || abActive)) {
            val cur = exoPlayer.currentPosition.coerceAtLeast(0L)
            if (abActive && cur >= abEndMs) {
                exoPlayer.seekTo(abStartMs)
                positionMs = abStartMs
            } else {
                positionMs = cur
            }
            val dur = exoPlayer.duration
            if (dur > 0L) durationMs = dur
            delay(if (abActive) 150L else 350L)
        }
    }

    val resizeMode = when (aspectMode) {
        VideoAspectMode.FIT -> AspectRatioFrameLayout.RESIZE_MODE_FIT
        VideoAspectMode.FILL -> AspectRatioFrameLayout.RESIZE_MODE_FILL
        VideoAspectMode.ZOOM -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
        VideoAspectMode.ORIGINAL -> AspectRatioFrameLayout.RESIZE_MODE_FIT
    }

    // Compute ORIGINAL 1:1 pixel ratio clamping scale safely when native video is smaller than viewport.
    val originalPixelScale = remember(aspectMode, videoWidth, videoHeight, containerSize) {
        if (aspectMode != VideoAspectMode.ORIGINAL || containerSize.width <= 0 || containerSize.height <= 0 || videoWidth <= 0 || videoHeight <= 0) {
            1f
        } else {
            val fitScale = minOf(
                containerSize.width.toFloat() / videoWidth.toFloat(),
                containerSize.height.toFloat() / videoHeight.toFloat()
            )
            if (fitScale > 1f) (1f / fitScale).coerceIn(0.2f, 1f) else 1f
        }
    }

    fun seekRelative(deltaMs: Long) {
        val dur = exoPlayer.duration.takeIf { it > 0L } ?: durationMs
        val target = (exoPlayer.currentPosition + deltaMs).coerceIn(0L, if (dur > 0L) dur else Long.MAX_VALUE)
        exoPlayer.seekTo(target)
        positionMs = target
        val secs = deltaMs / 1000L
        showHud(if (secs >= 0) "+${secs}s" else "${secs}s")
    }

    fun navigateQueue(delta: Int) {
        val next = (currentQueueIdx + delta).coerceIn(0, effectiveQueue.lastIndex)
        if (next != currentQueueIdx) {
            onSaveVideoPosition(activePath, exoPlayer.currentPosition.coerceAtLeast(0L), durationMs)
            currentQueueIdx = next
            zoomScale = 1f
            zoomOffset = Offset.Zero
        }
    }

    val latestLocked by rememberUpdatedState(controlsLocked)
    val latestGesturesEnabled by rememberUpdatedState(videoBehaviorPrefs.gesturesEnabled && !isInPipMode && !audioOnlyMode)
    val latestSeekStepMs by rememberUpdatedState(videoBehaviorPrefs.seekStepSeconds * 1000L)
    val latestDurationMs by rememberUpdatedState(durationMs)
    val latestIsPlaying by rememberUpdatedState(isPlaying)
    val latestQueue by rememberUpdatedState(effectiveQueue)
    val latestQueueIdx by rememberUpdatedState(currentQueueIdx)
    val latestPlaybackSpeed by rememberUpdatedState(playbackSpeed)
    val latestPreservePitch by rememberUpdatedState(preservePitch)
    var isHoldSpeedBoost by remember(activePath) { mutableStateOf(false) }

    fun shortQueueTitle(rawPath: String): String {
        val raw = if (rawPath.startsWith("content://", ignoreCase = true)) {
            Uri.parse(rawPath).lastPathSegment?.substringAfterLast('/') ?: rawPath
        } else {
            File(rawPath).nameWithoutExtension.ifBlank { File(rawPath).name }
        }
        return if (raw.length > 28) raw.take(26) + "…" else raw
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(focusRequester)
            .focusable()
            .onSizeChanged { containerSize = it }
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (event.key) {
                    Key.Spacebar, Key.MediaPlayPause -> {
                        if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
                        true
                    }
                    Key.DirectionLeft -> {
                        seekRelative(-latestSeekStepMs)
                        true
                    }
                    Key.DirectionRight -> {
                        seekRelative(latestSeekStepMs)
                        true
                    }
                    Key.PageDown, Key.MediaNext -> {
                        if (latestQueue.size > 1 && latestQueueIdx < latestQueue.lastIndex) {
                            navigateQueue(1)
                            true
                        } else false
                    }
                    Key.PageUp, Key.MediaPrevious -> {
                        if (latestQueue.size > 1 && latestQueueIdx > 0) {
                            navigateQueue(-1)
                            true
                        } else false
                    }
                    Key.Escape -> {
                        if (controlsLocked) {
                            controlsLocked = false
                            controlsVisible = true
                        } else {
                            onBack()
                        }
                        true
                    }
                    else -> false
                }
            }
            .pointerInput(activePath) {
                detectTapGestures(
                    onTap = {
                        controlsVisible = !controlsVisible
                        interactionNonce++
                    },
                    onDoubleTap = { tapOffset ->
                        if (latestLocked || !latestGesturesEnabled) return@detectTapGestures
                        val w = size.width.toFloat().coerceAtLeast(1f)
                        when {
                            tapOffset.x < w * 0.35f -> seekRelative(-latestSeekStepMs)
                            tapOffset.x > w * 0.65f -> seekRelative(latestSeekStepMs)
                            else -> {
                                if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
                                showHud(if (latestIsPlaying) "⏸" else "▶")
                            }
                        }
                        interactionNonce++
                    },
                    onLongPress = {
                        if (!latestLocked && latestGesturesEnabled && exoPlayer.isPlaying && latestPlaybackSpeed < 1.95f) {
                            isHoldSpeedBoost = true
                            val pitch = if (latestPreservePitch) 1.0f else 2.0f
                            exoPlayer.playbackParameters = PlaybackParameters(2.0f, pitch)
                            showHud("⏩ 2.0×")
                        }
                    },
                    onPress = {
                        try {
                            tryAwaitRelease()
                        } finally {
                            if (isHoldSpeedBoost) {
                                isHoldSpeedBoost = false
                                val normalPitch = if (latestPreservePitch) 1.0f else latestPlaybackSpeed
                                exoPlayer.playbackParameters = PlaybackParameters(latestPlaybackSpeed, normalPitch)
                                showHud("${latestPlaybackSpeed}×")
                            }
                        }
                    }
                )
            }
            .pointerInput(activePath) {
                val queueSwipeThresholdPx = 68.dp.toPx()
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val w = size.width.toFloat().coerceAtLeast(1f)
                    val h = size.height.toFloat().coerceAtLeast(1f)
                    // 0=none, 1=horizontalSeek, 2=brightness, 3=volume, 4=pinchOrTwoFinger, 5=centerQueueSwipe
                    var gestureKind = 0
                    var totalDx = 0f
                    var totalDy = 0f
                    var twoFingerDx = 0f
                    var didPinchZoom = false
                    var pendingQueueDelta = 0
                    val startPosMs = exoPlayer.currentPosition.coerceAtLeast(0L)
                    var previewTargetMs = startPosMs
                    val startBrightness = activity?.window?.attributes?.screenBrightness?.takeIf { it >= 0f } ?: 0.5f
                    val maxVol = audioManager?.getStreamMaxVolume(AudioManager.STREAM_MUSIC)?.coerceAtLeast(1) ?: 15
                    val startVol = audioManager?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: (maxVol / 2)
                    var currentVolAccum = startVol.toFloat()

                    while (true) {
                        val event = awaitPointerEvent()
                        if (event.changes.none { it.pressed }) break
                        if (latestLocked || !latestGesturesEnabled) continue

                        val activePointers = event.changes.count { it.pressed }
                        if (activePointers >= 2) {
                            gestureKind = 4
                            val z = event.calculateZoom()
                            val pan = event.calculatePan()
                            if (abs(z - 1f) > 0.03f || zoomScale > 1.05f || didPinchZoom) {
                                didPinchZoom = true
                                val nextScale = (zoomScale * z).coerceIn(1f, 4f)
                                zoomScale = nextScale
                                zoomOffset = if (nextScale <= 1.01f) {
                                    Offset.Zero
                                } else {
                                    Offset(
                                        x = (zoomOffset.x + pan.x).coerceIn(-w * 0.6f, w * 0.6f),
                                        y = (zoomOffset.y + pan.y).coerceIn(-h * 0.6f, h * 0.6f)
                                    )
                                }
                            } else if (latestQueue.size > 1 && abs(pan.x) >= abs(pan.y)) {
                                twoFingerDx += pan.x
                                pendingQueueDelta = when {
                                    twoFingerDx <= -queueSwipeThresholdPx && latestQueueIdx < latestQueue.lastIndex -> 1
                                    twoFingerDx >= queueSwipeThresholdPx && latestQueueIdx > 0 -> -1
                                    else -> 0
                                }
                                if (pendingQueueDelta != 0) {
                                    val targetIdx = latestQueueIdx + pendingQueueDelta
                                    val arrow = if (pendingQueueDelta > 0) "⏭" else "⏮"
                                    showHud("$arrow ${shortQueueTitle(latestQueue[targetIdx])}")
                                }
                            }
                            event.changes.forEach { it.consume() }
                            continue
                        }

                        if (gestureKind == 4 || zoomScale > 1.05f || isHoldSpeedBoost) continue

                        val change = event.changes.firstOrNull() ?: continue
                        val delta = change.positionChange()
                        totalDx += delta.x
                        totalDy += delta.y

                        if (gestureKind == 0 && (abs(totalDx) > 28f || abs(totalDy) > 28f)) {
                            gestureKind = when {
                                abs(totalDx) > abs(totalDy) * 1.3f -> 1
                                latestQueue.size > 1 && down.position.x in (w * 0.33f)..(w * 0.67f) -> 5
                                down.position.x < w * 0.5f -> 2
                                else -> 3
                            }
                        }

                        when (gestureKind) {
                            1 -> {
                                val dur = latestDurationMs
                                if (dur > 0L) {
                                    val shiftMs = ((totalDx / w) * minOf(dur, 120_000L)).toLong()
                                    previewTargetMs = (startPosMs + shiftMs).coerceIn(0L, dur)
                                    positionMs = previewTargetMs
                                    showHud("${FileTypeClassifier.formatDuration(previewTargetMs)} / ${FileTypeClassifier.formatDuration(dur)}")
                                    change.consume()
                                }
                            }
                            2 -> {
                                activity?.window?.let { win ->
                                    val lp = win.attributes
                                    val nextB = (startBrightness - totalDy / (h * 0.85f)).coerceIn(0.05f, 1.0f)
                                    lp.screenBrightness = nextB
                                    win.attributes = lp
                                    showHud("${resources.getString(R.string.video_hud_brightness)} ${(nextB * 100).toInt()}%")
                                    change.consume()
                                }
                            }
                            3 -> {
                                audioManager?.let { am ->
                                    val deltaVol = (-delta.y / (h * 0.7f)) * maxVol
                                    currentVolAccum = (currentVolAccum + deltaVol).coerceIn(0f, maxVol.toFloat())
                                    val volInt = currentVolAccum.toInt()
                                    am.setStreamVolume(AudioManager.STREAM_MUSIC, volInt, 0)
                                    showHud("${resources.getString(R.string.video_hud_volume)} ${(volInt * 100 / maxVol)}%")
                                    change.consume()
                                }
                            }
                            5 -> {
                                pendingQueueDelta = when {
                                    totalDy <= -queueSwipeThresholdPx && latestQueueIdx < latestQueue.lastIndex -> 1
                                    totalDy >= queueSwipeThresholdPx && latestQueueIdx > 0 -> -1
                                    else -> 0
                                }
                                if (pendingQueueDelta != 0) {
                                    val targetIdx = latestQueueIdx + pendingQueueDelta
                                    val arrow = if (pendingQueueDelta > 0) "⏭" else "⏮"
                                    showHud("$arrow ${shortQueueTitle(latestQueue[targetIdx])}")
                                }
                                change.consume()
                            }
                        }
                    }

                    if (gestureKind == 1 && latestDurationMs > 0L) {
                        exoPlayer.seekTo(previewTargetMs)
                    } else if ((gestureKind == 5 || (gestureKind == 4 && !didPinchZoom)) && pendingQueueDelta != 0) {
                        val targetIdx = (latestQueueIdx + pendingQueueDelta).coerceIn(0, latestQueue.lastIndex)
                        navigateQueue(pendingQueueDelta)
                        showHud("${if (pendingQueueDelta > 0) "⏭" else "⏮"} ${shortQueueTitle(latestQueue[targetIdx])}")
                    }
                }
            }
    ) {
        if (!audioOnlyMode) {
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        useController = false
                        keepScreenOn = false
                        player = exoPlayer
                        this.resizeMode = resizeMode
                        applySubtitleStyling(this, subtitleStylePrefs)
                    }
                },
                update = { pv ->
                    if (pv.player !== exoPlayer) pv.player = exoPlayer
                    pv.resizeMode = resizeMode
                    pv.keepScreenOn = isPlaying && !audioOnlyMode
                    applySubtitleStyling(pv, subtitleStylePrefs)
                },
                onRelease = { pv ->
                    pv.keepScreenOn = false
                    pv.player = null
                },
                modifier = Modifier
                    .fillMaxSize()
                    .align(Alignment.Center)
                    .graphicsLayer {
                        val combinedScale = originalPixelScale * zoomScale
                        scaleX = combinedScale
                        scaleY = combinedScale
                        translationX = zoomOffset.x
                        translationY = zoomOffset.y
                    }
            )
        } else {
            // Pure AMOLED Audio-Only mode (video track disabled & decoder released)
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
                modifier = Modifier.fillMaxSize().padding(28.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.Headphones,
                    contentDescription = null,
                    tint = TodFilesColors.CategoryVideos,
                    modifier = Modifier.size(72.dp)
                )
                Spacer(Modifier.height(14.dp))
                Text(
                    text = stringResource(R.string.video_audio_only_active),
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = displayName,
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White.copy(alpha = 0.72f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(20.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(onClick = { audioOnlyMode = false }) {
                        Icon(Icons.Filled.Videocam, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.video_return_to_video))
                    }
                    OutlinedButton(onClick = {
                        val handoffPos = exoPlayer.currentPosition.coerceAtLeast(0L)
                        exoPlayer.pause()
                        onHandoffToBackgroundAudio(activePath, handoffPos, playbackSpeed, preservePitch)
                        onBack()
                    }) {
                        Icon(Icons.Filled.Audiotrack, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.video_continue_background))
                    }
                }
            }
        }

        // Transient HUD badge (seek/brightness/volume)
        hudMessage?.let { msg ->
            Surface(
                shape = TodFilesRadius.Pill,
                color = Color.Black.copy(alpha = 0.80f),
                tonalElevation = 0.dp,
                modifier = Modifier
                    .align(Alignment.Center)
                    .border(1.dp, Color.White.copy(alpha = 0.18f), TodFilesRadius.Pill)
            ) {
                Text(
                    text = msg,
                    color = Color.White,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)
                )
            }
        }

        // Error fallback view
        val err = errorCategory
        if (err != null) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.align(Alignment.Center).padding(24.dp)
            ) {
                val msgRes = when (err) {
                    MediaErrorCategory.DECODER -> R.string.video_error_decoder
                    MediaErrorCategory.SOURCE_IO -> R.string.video_error_source
                    MediaErrorCategory.UNSUPPORTED_FORMAT -> R.string.video_error_unsupported
                    MediaErrorCategory.UNKNOWN -> R.string.media_open_failed
                }
                Text(text = stringResource(msgRes), color = Color.White, style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(10.dp))
                TextButton(onClick = { onOpenExternal(activePath) }) {
                    Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.action_open_with), color = Color.White)
                }
            }
        }

        // Lock button overlay when locked
        if (!isInPipMode && controlsLocked) {
            if (controlsVisible) {
                FilledIconButton(
                    onClick = {
                        controlsLocked = false
                        controlsVisible = true
                    },
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = Color.Black.copy(alpha = 0.78f),
                        contentColor = TodFilesColors.CategoryVideos
                    ),
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .padding(start = 18.dp)
                        .border(1.dp, TodFilesColors.CategoryVideos.copy(alpha = 0.6f), TodFilesRadius.Pill)
                        .testTag("video_unlock_button")
                ) {
                    Icon(Icons.Filled.Lock, contentDescription = stringResource(R.string.video_unlock_controls))
                }
            }
        } else if (!isInPipMode && controlsVisible) {
            // Top floating pill bar
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp)
                    .clip(TodFilesRadius.Pill)
                    .background(Color.Black.copy(alpha = 0.78f))
                    .border(1.dp, Color.White.copy(alpha = 0.14f), TodFilesRadius.Pill)
                    .padding(horizontal = 4.dp, vertical = 2.dp)
                    .align(Alignment.TopCenter)
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.cd_back), tint = Color.White)
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = displayName,
                        color = Color.White,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (effectiveQueue.size > 1) {
                        Text(
                            text = "${currentQueueIdx + 1} / ${effectiveQueue.size}",
                            color = Color.White.copy(alpha = 0.72f),
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                }
                IconButton(
                    onClick = { showDspDialog = true },
                    modifier = Modifier.testTag("video_dsp_button")
                ) {
                    Icon(
                        Icons.Filled.Equalizer,
                        contentDescription = stringResource(R.string.dsp_title_video),
                        tint = if (dspStatus.effectiveEnabled) TodFilesColors.CategoryVideos else Color.White
                    )
                }
                IconButton(
                    onClick = { showImageSettingsDialog = true },
                    modifier = Modifier.testTag("video_image_button")
                ) {
                    Icon(
                        Icons.Filled.Tune,
                        contentDescription = stringResource(R.string.video_image_settings_title),
                        tint = if (visualStatus.effectiveEnabled) TodFilesColors.CategoryVideos else Color.White
                    )
                }
                IconButton(onClick = { showSubtitleDialog = true }) {
                    Icon(
                        Icons.Filled.Subtitles,
                        contentDescription = stringResource(R.string.video_subtitles),
                        tint = if (!subtitlesDisabled && subtitleTracks.any { it.selected }) TodFilesColors.CategoryVideos else Color.White
                    )
                }
                Box {
                    IconButton(onClick = { showOverflowMenu = true }) {
                        Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.cd_more), tint = Color.White)
                    }
                    DropdownMenu(
                        expanded = showOverflowMenu,
                        onDismissRequest = { showOverflowMenu = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.video_audio_tracks)) },
                            leadingIcon = { Icon(Icons.Filled.Audiotrack, contentDescription = null) },
                            onClick = { showOverflowMenu = false; showAudioDialog = true }
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.subtitle_style_title)) },
                            leadingIcon = { Icon(Icons.Filled.Subtitles, contentDescription = null) },
                            onClick = { showOverflowMenu = false; showSubtitleStyleDialog = true }
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(if (audioOnlyMode) R.string.video_return_to_video else R.string.video_audio_only)) },
                            leadingIcon = { Icon(if (audioOnlyMode) Icons.Filled.Videocam else Icons.Filled.Headphones, contentDescription = null) },
                            onClick = { showOverflowMenu = false; audioOnlyMode = !audioOnlyMode }
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.video_continue_background)) },
                            leadingIcon = { Icon(Icons.Filled.Audiotrack, contentDescription = null) },
                            onClick = {
                                showOverflowMenu = false
                                val pos = exoPlayer.currentPosition.coerceAtLeast(0L)
                                exoPlayer.pause()
                                onHandoffToBackgroundAudio(activePath, pos, playbackSpeed, preservePitch)
                                onBack()
                            }
                        )
                        DropdownMenuItem(
                            text = {
                                Text(
                                    if (sleepState.isActive) {
                                        if (sleepState.mode == SleepTimerMode.END_OF_ITEM) stringResource(R.string.sleep_timer_end_of_item)
                                        else FileTypeClassifier.formatDuration(sleepState.remainingMs)
                                    } else stringResource(R.string.sleep_timer_title)
                                )
                            },
                            leadingIcon = { Icon(Icons.Filled.Bedtime, contentDescription = null) },
                            onClick = { showOverflowMenu = false; showSleepDialog = true }
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.video_orientation_label, videoBehaviorPrefs.orientationMode.name)) },
                            leadingIcon = { Icon(Icons.Filled.ScreenRotation, contentDescription = null) },
                            onClick = {
                                val next = when (videoBehaviorPrefs.orientationMode) {
                                    VideoOrientationMode.AUTO -> VideoOrientationMode.LANDSCAPE
                                    VideoOrientationMode.LANDSCAPE -> VideoOrientationMode.PORTRAIT
                                    VideoOrientationMode.PORTRAIT -> VideoOrientationMode.AUTO
                                }
                                onSaveVideoBehavior(videoBehaviorPrefs.copy(orientationMode = next))
                            }
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.video_adj_rotation) + " (${liveVisualDraft.rotationDegrees}°)") },
                            leadingIcon = { Icon(Icons.AutoMirrored.Filled.RotateRight, contentDescription = null) },
                            onClick = {
                                val nextRot = (liveVisualDraft.rotationDegrees + 90) % 360
                                val updated = liveVisualDraft.copy(rotationDegrees = nextRot, enabled = nextRot != 0 || !liveVisualDraft.isColorIdentity())
                                liveVisualDraft = updated
                                if (efficiencyMode != MediaEfficiencyMode.CUSTOM && updated.enabled) {
                                    onChangeEfficiencyMode(MediaEfficiencyMode.CUSTOM)
                                }
                                onSaveVideoVisualProfile(updated)
                            }
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.video_seek_step_label, videoBehaviorPrefs.seekStepSeconds)) },
                            leadingIcon = { Icon(Icons.Filled.Forward10, contentDescription = null) },
                            onClick = { showOverflowMenu = false; showSeekStepDialog = true }
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.video_repeat_one)) },
                            leadingIcon = {
                                Icon(
                                    Icons.Filled.RepeatOne,
                                    contentDescription = null,
                                    tint = if (repeatOne) TodFilesColors.CategoryVideos else MaterialTheme.colorScheme.onSurface
                                )
                            },
                            onClick = {
                                repeatOne = !repeatOne
                                exoPlayer.repeatMode = if (repeatOne) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
                            }
                        )
                        DropdownMenuItem(
                            text = {
                                Text(
                                    when {
                                        abStartMs < 0L -> stringResource(R.string.video_ab_set_a)
                                        abEndMs < 0L -> stringResource(R.string.video_ab_set_b)
                                        else -> stringResource(R.string.video_ab_clear)
                                    }
                                )
                            },
                            onClick = {
                                val cur = exoPlayer.currentPosition.coerceAtLeast(0L)
                                when {
                                    abStartMs < 0L -> {
                                        abStartMs = cur
                                        showHud("A: ${FileTypeClassifier.formatDuration(cur)}")
                                    }
                                    abEndMs < 0L && cur > abStartMs + 250L -> {
                                        abEndMs = cur
                                        showHud("A–B: ${FileTypeClassifier.formatDuration(abStartMs)} → ${FileTypeClassifier.formatDuration(cur)}")
                                    }
                                    else -> {
                                        abStartMs = -1L
                                        abEndMs = -1L
                                        showHud("A–B OFF")
                                    }
                                }
                                showOverflowMenu = false
                            }
                        )
                        if (pipSupported && activity != null) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.video_pip)) },
                                leadingIcon = { Icon(Icons.Filled.PictureInPictureAlt, contentDescription = null) },
                                onClick = {
                                    showOverflowMenu = false
                                    val (rw, rh) = MediaSourceGuard.clampPipAspectRatio(videoWidth, videoHeight)
                                    runCatching {
                                        activity.enterPictureInPictureMode(
                                            PictureInPictureParams.Builder()
                                                .setAspectRatio(Rational(rw, rh))
                                                .build()
                                        )
                                    }
                                }
                            )
                        }
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.video_tech_info_title)) },
                            leadingIcon = { Icon(Icons.Filled.Info, contentDescription = null) },
                            onClick = { showOverflowMenu = false; showTechInfoDialog = true }
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.action_open_with)) },
                            leadingIcon = { Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null) },
                            onClick = { showOverflowMenu = false; onOpenExternal(activePath) }
                        )
                    }
                }
            }

            // Bottom floating control card
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp)
                    .clip(TodFilesRadius.OneUiCard)
                    .background(Color.Black.copy(alpha = 0.78f))
                    .border(1.dp, Color.White.copy(alpha = 0.14f), TodFilesRadius.OneUiCard)
                    .padding(horizontal = 14.dp, vertical = 8.dp)
                    .align(Alignment.BottomCenter)
            ) {
                // Status chips row (A-B, Sleep, Speed, Mute, Lock)
                if (abStartMs >= 0L || sleepState.isActive || zoomScale > 1.05f || repeatOne) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(bottom = 2.dp)
                    ) {
                        if (abStartMs >= 0L) {
                            MiniBadge(
                                if (abEndMs > abStartMs) "A–B ${FileTypeClassifier.formatDuration(abStartMs)}-${FileTypeClassifier.formatDuration(abEndMs)}"
                                else "A ${FileTypeClassifier.formatDuration(abStartMs)}"
                            )
                        }
                        if (repeatOne) MiniBadge("1× Loop")
                        if (sleepState.isActive) {
                            MiniBadge(
                                if (sleepState.mode == SleepTimerMode.END_OF_ITEM) stringResource(R.string.sleep_timer_end_of_item)
                                else FileTypeClassifier.formatDuration(sleepState.remainingMs)
                            )
                        }
                        if (zoomScale > 1.05f) {
                            MiniBadge(String.format(java.util.Locale.ROOT, "%.1f× Zoom", zoomScale))
                        }
                    }
                }

                Slider(
                    value = if (durationMs > 0L) (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f,
                    enabled = durationMs > 0L && errorCategory == null,
                    onValueChange = { frac ->
                        interactionNonce++
                        if (durationMs > 0L) {
                            val target = (frac * durationMs).toLong().coerceIn(0L, durationMs)
                            positionMs = target
                            exoPlayer.seekTo(target)
                        }
                    },
                    colors = SliderDefaults.colors(
                        thumbColor = TodFilesColors.CategoryVideos,
                        activeTrackColor = TodFilesColors.CategoryVideos
                    )
                )

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(FileTypeClassifier.formatDuration(positionMs), color = Color.White, style = MaterialTheme.typography.labelSmall)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { controlsLocked = true; showHud(resources.getString(R.string.video_controls_locked)) }) {
                            Icon(Icons.Filled.LockOpen, contentDescription = stringResource(R.string.video_lock_controls), tint = Color.White)
                        }
                        if (effectiveQueue.size > 1) {
                            IconButton(enabled = currentQueueIdx > 0, onClick = { navigateQueue(-1) }) {
                                Icon(Icons.Filled.SkipPrevious, contentDescription = stringResource(R.string.cd_previous), tint = if (currentQueueIdx > 0) Color.White else Color.White.copy(alpha = 0.35f))
                            }
                        }
                        IconButton(onClick = { seekRelative(-latestSeekStepMs); interactionNonce++ }) {
                            Icon(Icons.Filled.Replay10, contentDescription = "-${videoBehaviorPrefs.seekStepSeconds}s", tint = Color.White)
                        }
                        FilledIconButton(
                            enabled = errorCategory == null,
                            onClick = {
                                interactionNonce++
                                if (exoPlayer.isPlaying) {
                                    exoPlayer.pause()
                                } else {
                                    if (exoPlayer.playbackState == Player.STATE_ENDED) exoPlayer.seekTo(0L)
                                    onPauseBackgroundAudio()
                                    videoCoordHandle?.let { PlaybackCoordinator.requestPlaybackStart(it) }
                                    exoPlayer.play()
                                }
                            },
                            colors = IconButtonDefaults.filledIconButtonColors(
                                containerColor = TodFilesColors.CategoryVideos,
                                contentColor = Color.White
                            ),
                            modifier = Modifier.size(50.dp)
                        ) {
                            Icon(
                                imageVector = if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                contentDescription = stringResource(R.string.cd_play_pause),
                                modifier = Modifier.size(28.dp)
                            )
                        }
                        IconButton(onClick = { seekRelative(latestSeekStepMs); interactionNonce++ }) {
                            Icon(Icons.Filled.Forward10, contentDescription = "+${videoBehaviorPrefs.seekStepSeconds}s", tint = Color.White)
                        }
                        if (effectiveQueue.size > 1) {
                            IconButton(enabled = currentQueueIdx < effectiveQueue.lastIndex, onClick = { navigateQueue(1) }) {
                                Icon(Icons.Filled.SkipNext, contentDescription = stringResource(R.string.cd_next), tint = if (currentQueueIdx < effectiveQueue.lastIndex) Color.White else Color.White.copy(alpha = 0.35f))
                            }
                        }
                    }
                    Text(FileTypeClassifier.formatDuration(durationMs), color = Color.White, style = MaterialTheme.typography.labelSmall)
                }

                // Secondary controls row
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    IconButton(onClick = { showSpeedDialog = true }) {
                        Icon(
                            Icons.Filled.Speed,
                            contentDescription = stringResource(R.string.video_speed),
                            tint = if (playbackSpeed != 1.0f) TodFilesColors.CategoryVideos else Color.White
                        )
                    }
                    IconButton(onClick = {
                        isMuted = !isMuted
                        exoPlayer.volume = if (isMuted) 0f else 1f
                    }) {
                        Icon(
                            imageVector = if (isMuted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                            contentDescription = stringResource(R.string.cd_mute),
                            tint = if (isMuted) TodFilesColors.CategoryVideos else Color.White
                        )
                    }
                    IconButton(onClick = {
                        zoomScale = 1f
                        zoomOffset = Offset.Zero
                        val next = when (aspectMode) {
                            VideoAspectMode.FIT -> VideoAspectMode.FILL
                            VideoAspectMode.FILL -> VideoAspectMode.ZOOM
                            VideoAspectMode.ZOOM -> VideoAspectMode.ORIGINAL
                            VideoAspectMode.ORIGINAL -> VideoAspectMode.FIT
                        }
                        aspectModeName = next.name
                        showHud(next.name)
                    }) {
                        Icon(
                            Icons.Filled.AspectRatio,
                            contentDescription = stringResource(R.string.video_aspect_mode),
                            tint = if (aspectMode != VideoAspectMode.FIT) TodFilesColors.CategoryVideos else Color.White
                        )
                    }
                    IconButton(onClick = { isFullscreen = !isFullscreen }) {
                        Icon(
                            imageVector = if (isFullscreen) Icons.Filled.FullscreenExit else Icons.Filled.Fullscreen,
                            contentDescription = stringResource(R.string.video_fullscreen),
                            tint = Color.White
                        )
                    }
                }
            }
        }
    }

    // Dialogs
    if (showDspDialog) {
        AudioDspDialog(
            scope = AudioDspScope.VIDEO,
            profile = liveDspDraft,
            efficiencyMode = efficiencyMode,
            runtimeStatus = dspStatus,
            customPresets = customVideoAudioPresets,
            accentColor = TodFilesColors.CategoryVideos,
            audioSessionId = currentSessionId,
            onChangeEfficiencyMode = onChangeEfficiencyMode,
            onLivePreview = { liveDspDraft = it },
            onCommitProfile = {
                liveDspDraft = it
                onSaveVideoDspProfile(it)
            },
            onResetProfile = {
                onResetVideoDspProfile()
                liveDspDraft = AudioDspProfile(enabled = false, presetId = "ORIGINAL")
            },
            onSaveCustomPreset = onSaveCustomVideoAudioPreset,
            onRenameCustomPreset = onRenameCustomVideoAudioPreset,
            onDeleteCustomPreset = onDeleteCustomVideoAudioPreset,
            onNotify = onNotify,
            onDismiss = { showDspDialog = false }
        )
    }

    if (showImageSettingsDialog) {
        VideoImageSettingsDialog(
            profile = liveVisualDraft,
            efficiencyMode = efficiencyMode,
            effectsStatus = visualStatus,
            customPresets = customVideoPresets,
            onChangeEfficiencyMode = onChangeEfficiencyMode,
            onLivePreview = { liveVisualDraft = it },
            onCommitProfile = {
                liveVisualDraft = it
                videoEffects.clearFallback()
                onSaveVideoVisualProfile(it)
            },
            onResetProfile = {
                videoEffects.clearFallback()
                onResetVideoVisualProfile()
                liveVisualDraft = VideoVisualProfile(enabled = false)
            },
            onSaveCustomPreset = onSaveCustomVideoPreset,
            onRenameCustomPreset = onRenameCustomVideoPreset,
            onDeleteCustomPreset = onDeleteCustomVideoPreset,
            onDismiss = { showImageSettingsDialog = false }
        )
    }

    if (showSubtitleStyleDialog) {
        SubtitleStyleDialog(
            style = subtitleStylePrefs,
            onUpdate = onSaveSubtitleStyle,
            onReset = onResetSubtitleStyle,
            onDismiss = { showSubtitleStyleDialog = false }
        )
    }

    if (showSleepDialog) {
        SleepTimerDialog(
            currentMode = sleepState.mode,
            remainingMs = sleepState.remainingMs,
            accentColor = TodFilesColors.CategoryVideos,
            onSelectMinutes = { sleepTimer.startDurationMinutes(it) },
            onSelectEndOfItem = { sleepTimer.setEndOfCurrentItem() },
            onCancel = { sleepTimer.cancel() },
            onDismiss = { showSleepDialog = false }
        )
    }

    if (showTechInfoDialog) {
        VideoTechInfoDialog(
            displayName = displayName,
            path = activePath,
            resolution = "${videoWidth}×${videoHeight}",
            videoCodec = videoFormatState?.sampleMimeType ?: videoFormatState?.codecs ?: "—",
            audioCodec = audioFormatState?.sampleMimeType ?: audioFormatState?.codecs ?: "—",
            fileSizeBytes = fileSizeBytes,
            hdrClass = visualStatus.hdrClass.name,
            audioOnly = audioOnlyMode,
            dspStatus = dspStatus,
            visualStatus = visualStatus,
            onDismiss = { showTechInfoDialog = false }
        )
    }

    if (showSpeedDialog) {
        AlertDialog(
            onDismissRequest = { showSpeedDialog = false },
            shape = TodFilesRadius.OneUiCard,
            title = { Text(stringResource(R.string.video_speed)) },
            text = {
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.video_preserve_pitch), modifier = Modifier.weight(1f))
                        Switch(
                            checked = preservePitch,
                            onCheckedChange = { keep ->
                                preservePitch = keep
                                exoPlayer.playbackParameters = PlaybackParameters(playbackSpeed, if (keep) 1.0f else playbackSpeed)
                                onSaveVideoBehavior(videoBehaviorPrefs.copy(preservePitch = keep))
                            }
                        )
                    }
                    HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                    MediaSourceGuard.PLAYBACK_SPEEDS.forEach { spd ->
                        val selected = spd == playbackSpeed
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    playbackSpeed = spd
                                    exoPlayer.playbackParameters = PlaybackParameters(spd, if (preservePitch) 1.0f else spd)
                                    showSpeedDialog = false
                                }
                                .padding(vertical = 10.dp, horizontal = 8.dp)
                        ) {
                            RadioButton(selected = selected, onClick = null)
                            Spacer(Modifier.width(10.dp))
                            Text("${spd}×", style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showSpeedDialog = false }) { Text(stringResource(R.string.action_close)) }
            }
        )
    }

    if (showSeekStepDialog) {
        AlertDialog(
            onDismissRequest = { showSeekStepDialog = false },
            shape = TodFilesRadius.OneUiCard,
            title = { Text(stringResource(R.string.video_seek_step_title)) },
            text = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(5, 10, 15, 30).forEach { sec ->
                        FilterChip(
                            selected = videoBehaviorPrefs.seekStepSeconds == sec,
                            onClick = {
                                onSaveVideoBehavior(videoBehaviorPrefs.copy(seekStepSeconds = sec))
                                showSeekStepDialog = false
                            },
                            label = { Text("${sec}s") }
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showSeekStepDialog = false }) { Text(stringResource(R.string.action_close)) }
            }
        )
    }

    if (showAudioDialog) {
        AlertDialog(
            onDismissRequest = { showAudioDialog = false },
            shape = TodFilesRadius.OneUiCard,
            title = { Text(stringResource(R.string.video_audio_tracks)) },
            text = {
                if (audioTracks.isEmpty()) {
                    Text(stringResource(R.string.audio_track_default))
                } else {
                    LazyColumn {
                        items(audioTracks, key = { it.id }) { opt ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        applyTrackOverride(exoPlayer, C.TRACK_TYPE_AUDIO, opt)
                                        showAudioDialog = false
                                    }
                                    .padding(vertical = 10.dp, horizontal = 8.dp)
                            ) {
                                Text(opt.label, modifier = Modifier.weight(1f))
                                if (opt.selected) {
                                    Icon(Icons.Filled.Check, contentDescription = null, tint = TodFilesColors.CategoryVideos)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showAudioDialog = false }) { Text(stringResource(R.string.action_close)) }
            }
        )
    }

    if (showSubtitleDialog) {
        AlertDialog(
            onDismissRequest = { showSubtitleDialog = false },
            shape = TodFilesRadius.OneUiCard,
            title = { Text(stringResource(R.string.video_subtitles)) },
            text = {
                Column {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                subtitlesDisabled = true
                                exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters
                                    .buildUpon()
                                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                                    .build()
                                showSubtitleDialog = false
                            }
                            .padding(vertical = 10.dp, horizontal = 8.dp)
                    ) {
                        Text(stringResource(R.string.video_subtitles_off), modifier = Modifier.weight(1f))
                        if (subtitlesDisabled) {
                            Icon(Icons.Filled.Check, contentDescription = null, tint = TodFilesColors.CategoryVideos)
                        }
                    }
                    if (subtitleTracks.isNotEmpty()) {
                        HorizontalDivider()
                        LazyColumn {
                            items(subtitleTracks, key = { it.id }) { opt ->
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            subtitlesDisabled = false
                                            applyTrackOverride(exoPlayer, C.TRACK_TYPE_TEXT, opt)
                                            showSubtitleDialog = false
                                        }
                                        .padding(vertical = 10.dp, horizontal = 8.dp)
                                ) {
                                    Text(opt.label, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    if (!subtitlesDisabled && opt.selected) {
                                        Icon(Icons.Filled.Check, contentDescription = null, tint = TodFilesColors.CategoryVideos)
                                    }
                                }
                            }
                        }
                    }
                    HorizontalDivider()
                    Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                        TextButton(onClick = { showSubtitleDialog = false; subtitlePicker.launch(arrayOf("*/*")) }) {
                            Text(stringResource(R.string.video_subtitles_add_external))
                        }
                        TextButton(onClick = { showSubtitleDialog = false; showSubtitleStyleDialog = true }) {
                            Text(stringResource(R.string.subtitle_style_short))
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showSubtitleDialog = false }) { Text(stringResource(R.string.action_close)) }
            }
        )
    }
}

@Composable
private fun MiniBadge(text: String) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = TodFilesColors.CategoryVideos.copy(alpha = 0.24f),
        tonalElevation = 0.dp
    ) {
        Text(
            text = text,
            color = TodFilesColors.CategoryVideos,
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
        )
    }
}

@OptIn(UnstableApi::class)
private fun applySubtitleStyling(playerView: PlayerView, style: SubtitleStylePrefs) {
    val sv = playerView.subtitleView ?: return
    val safe = style.normalized()
    val edgeType = when (safe.edgeType) {
        0 -> CaptionStyleCompat.EDGE_TYPE_NONE
        2 -> CaptionStyleCompat.EDGE_TYPE_DROP_SHADOW
        3 -> CaptionStyleCompat.EDGE_TYPE_RAISED
        4 -> CaptionStyleCompat.EDGE_TYPE_DEPRESSED
        else -> CaptionStyleCompat.EDGE_TYPE_OUTLINE
    }
    sv.setStyle(
        CaptionStyleCompat(
            safe.textColorArgb,
            safe.effectiveBackgroundArgb(),
            android.graphics.Color.TRANSPARENT,
            edgeType,
            android.graphics.Color.BLACK,
            Typeface.DEFAULT_BOLD
        )
    )
    sv.setFixedTextSize(TypedValue.COMPLEX_UNIT_SP, safe.textSizeSp)
    sv.setBottomPaddingFraction(safe.bottomPaddingFraction)
    sv.setApplyEmbeddedStyles(safe.applyEmbeddedStyles)
    sv.setApplyEmbeddedFontSizes(safe.applyEmbeddedStyles)
}

@OptIn(UnstableApi::class)
private fun extractTrackOptions(tracks: Tracks, trackType: Int, fallbackLabel: String): List<TrackOption> {
    val result = ArrayList<TrackOption>()
    tracks.groups.forEachIndexed { groupIdx, group ->
        if (group.type != trackType) return@forEachIndexed
        for (i in 0 until group.length) {
            if (!group.isTrackSupported(i)) continue
            val fmt = group.getTrackFormat(i)
            val labelParts = listOfNotNull(
                fmt.label?.takeIf { it.isNotBlank() },
                fmt.language?.takeIf { it.isNotBlank() && it != "und" }?.uppercase()
            )
            val label = if (labelParts.isNotEmpty()) {
                labelParts.joinToString(" · ")
            } else {
                "$fallbackLabel ${result.size + 1}"
            }
            result.add(
                TrackOption(
                    id = "$trackType:$groupIdx:$i",
                    label = label,
                    groupIndex = groupIdx,
                    trackIndex = i,
                    selected = group.isTrackSelected(i)
                )
            )
        }
    }
    return result
}

@OptIn(UnstableApi::class)
private fun applyTrackOverride(player: ExoPlayer, trackType: Int, option: TrackOption) {
    val groups = player.currentTracks.groups
    val group = groups.getOrNull(option.groupIndex) ?: return
    if (group.type != trackType) return
    val override = TrackSelectionOverride(group.mediaTrackGroup, listOf(option.trackIndex))
    player.trackSelectionParameters = player.trackSelectionParameters
        .buildUpon()
        .setTrackTypeDisabled(trackType, false)
        .clearOverridesOfType(trackType)
        .addOverride(override)
        .build()
}

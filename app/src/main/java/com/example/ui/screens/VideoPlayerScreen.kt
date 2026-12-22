package com.example.ui.screens

import android.app.Activity
import android.app.PictureInPictureParams
import android.content.pm.PackageManager
import android.net.Uri
import android.util.Rational
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.Audiotrack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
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
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.example.R
import com.example.core.fs.ActiveFileTracker
import com.example.core.fs.FileTypeClassifier
import com.example.core.fs.MediaErrorCategory
import com.example.core.fs.MediaSlot
import com.example.core.fs.MediaSourceGuard
import com.example.core.fs.PlaybackObservationAction
import com.example.core.fs.SubtitleCandidate
import com.example.core.fs.VideoAspectMode
import com.example.media.OfflineMediaFactory
import com.example.media.PlaybackCoordinator
import com.example.media.PlaybackRegistration
import com.example.ui.theme.TodFilesColors
import com.example.ui.theme.TodFilesRadius
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.io.File

private data class TrackOption(
    val id: String,
    val label: String,
    val groupIndex: Int,
    val trackIndex: Int,
    val selected: Boolean
)

/**
 * 100% offline Media3 ExoPlayer + PlayerView video screen preserving TodFiles floating pill chrome:
 * - Local paths & content:// URIs only (network schemes rejected by OfflineMediaFactory)
 * - Compact local LoadControl + automatic hardware-to-software decoder fallback
 * - Play/pause, seek, mute, fullscreen, Fit/Fill/Zoom aspect modes, playback speed
 * - Audio track switching, internal + local companion + external document-picker subtitles
 * - Native Picture-in-Picture support (hides chrome, preserves playback across ON_PAUSE while in PiP)
 * - Saves position/state across rotation via rememberSaveable and releases player/surface on dispose
 */
@OptIn(UnstableApi::class)
@Composable
fun VideoPlayerScreen(
    path: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    isInPipMode: Boolean = false,
    onPauseBackgroundAudio: () -> Unit = {},
    onOpenExternal: (String) -> Unit = {}
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val lifecycleOwner = LocalLifecycleOwner.current
    val isContentUri = path.startsWith("content://", ignoreCase = true)
    val displayName = remember(path) {
        if (isContentUri) {
            Uri.parse(path).lastPathSegment?.substringAfterLast('/') ?: path
        } else {
            File(path).name
        }
    }
    val pipSupported = remember(context) {
        context.packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)
    }

    var positionMs by rememberSaveable(path) { mutableLongStateOf(0L) }
    var durationMs by remember { mutableLongStateOf(0L) }
    var isPlaying by remember { mutableStateOf(false) }
    var isMuted by rememberSaveable(path) { mutableStateOf(false) }
    var playbackSpeed by rememberSaveable(path) { mutableFloatStateOf(1.0f) }
    var aspectModeName by rememberSaveable(path) { mutableStateOf(VideoAspectMode.FIT.name) }
    var isFullscreen by rememberSaveable(path) { mutableStateOf(false) }
    var controlsVisible by remember { mutableStateOf(true) }
    var errorCategory by remember(path) { mutableStateOf<MediaErrorCategory?>(null) }
    var videoWidth by remember { mutableIntStateOf(16) }
    var videoHeight by remember { mutableIntStateOf(9) }

    var showSpeedDialog by remember { mutableStateOf(false) }
    var showAudioDialog by remember { mutableStateOf(false) }
    var showSubtitleDialog by remember { mutableStateOf(false) }
    var audioTracks by remember { mutableStateOf<List<TrackOption>>(emptyList()) }
    var subtitleTracks by remember { mutableStateOf<List<TrackOption>>(emptyList()) }
    var subtitlesDisabled by remember { mutableStateOf(false) }
    var companionSubtitles by remember(path) { mutableStateOf<List<SubtitleCandidate>>(emptyList()) }
    var externalSubtitleUris by remember(path) { mutableStateOf<List<Pair<Uri, String>>>(emptyList()) }

    val aspectMode = runCatching { VideoAspectMode.valueOf(aspectModeName) }.getOrDefault(VideoAspectMode.FIT)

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

    // Discover local companion subtitle files (e.g. movie.srt, movie.es.vtt) off the main thread.
    LaunchedEffect(path) {
        if (!isContentUri) {
            companionSubtitles = withContext(Dispatchers.IO) {
                MediaSourceGuard.findCompanionSubtitles(path)
            }
        }
    }

    val isLowRam = remember(context) { OfflineMediaFactory.isLowRamDevice(context) }

    val exoPlayer = remember(path) {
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
                setPlaybackSpeed(playbackSpeed)
            }
    }

    val defaultAudioLabel = stringResource(R.string.audio_track_default)
    val defaultSubLabel = stringResource(R.string.subtitle_track_default)
    var videoCoordHandle by remember(exoPlayer) { mutableStateOf<PlaybackRegistration?>(null) }

    DisposableEffect(exoPlayer, path) {
        val activeKey = if (!isContentUri) ActiveFileTracker.acquire(path) else null
        val handle = PlaybackCoordinator.register(MediaSlot.VIDEO, exoPlayer)
        videoCoordHandle = handle
        val listener = object : Player.Listener {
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

            override fun onPlaybackStateChanged(playbackState: Int) {
                val dur = exoPlayer.duration
                if (dur > 0L) durationMs = dur
                if (playbackState == Player.STATE_ENDED) {
                    isPlaying = false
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
            }

            override fun onPlayerError(error: PlaybackException) {
                errorCategory = OfflineMediaFactory.classifyPlaybackException(error)
                isPlaying = false
                PlaybackCoordinator.onPlaybackStopped(handle)
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            videoCoordHandle = null
            PlaybackCoordinator.unregister(handle)
            activeKey?.let { ActiveFileTracker.release(it) }
            positionMs = exoPlayer.currentPosition.coerceAtLeast(0L)
            exoPlayer.removeListener(listener)
            exoPlayer.release()
        }
    }

    // Build subtitle configurations and (re)prepare the MediaItem only when source or external subtitles change.
    LaunchedEffect(exoPlayer, path, companionSubtitles, externalSubtitleUris) {
        val resumePos = maxOf(exoPlayer.currentPosition, positionMs).coerceAtLeast(0L)
        val wasPlaying = exoPlayer.playWhenReady || resumePos == 0L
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
            pathOrUri = path,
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

    // Lifecycle awareness: keep playing while inside PiP on ON_PAUSE, pause on ON_STOP (or ON_PAUSE outside PiP).
    DisposableEffect(lifecycleOwner, exoPlayer, isInPipMode) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> {
                    positionMs = exoPlayer.currentPosition.coerceAtLeast(0L)
                    if (!isInPipMode && exoPlayer.isPlaying) {
                        exoPlayer.pause()
                    }
                }
                Lifecycle.Event.ON_STOP -> {
                    positionMs = exoPlayer.currentPosition.coerceAtLeast(0L)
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

    // System bars toggle for immersive fullscreen, always restored cleanly when exiting.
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

    // Poll position ONLY while playing and visible outside PiP.
    LaunchedEffect(exoPlayer, isPlaying, isInPipMode, controlsVisible) {
        while (isActive && isPlaying && !isInPipMode && controlsVisible) {
            positionMs = exoPlayer.currentPosition.coerceAtLeast(0L)
            val dur = exoPlayer.duration
            if (dur > 0L) durationMs = dur
            delay(350L)
        }
    }

    val resizeMode = when (aspectMode) {
        VideoAspectMode.FIT -> AspectRatioFrameLayout.RESIZE_MODE_FIT
        VideoAspectMode.FILL -> AspectRatioFrameLayout.RESIZE_MODE_FILL
        VideoAspectMode.ZOOM -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black)
            .clickable(enabled = !isInPipMode) { controlsVisible = !controlsVisible }
    ) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    useController = false
                    keepScreenOn = false
                    player = exoPlayer
                    this.resizeMode = resizeMode
                }
            },
            update = { pv ->
                if (pv.player !== exoPlayer) pv.player = exoPlayer
                pv.resizeMode = resizeMode
                pv.keepScreenOn = isPlaying
            },
            onRelease = { pv ->
                pv.keepScreenOn = false
                pv.player = null
            },
            modifier = Modifier.fillMaxSize().align(Alignment.Center)
        )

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
                Text(
                    text = stringResource(msgRes),
                    color = Color.White,
                    style = MaterialTheme.typography.bodyMedium
                )
                Spacer(Modifier.height(10.dp))
                TextButton(onClick = { onOpenExternal(path) }) {
                    Icon(
                        Icons.AutoMirrored.Filled.OpenInNew,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.action_open_with), color = Color.White)
                }
            }
        }

        if (!isInPipMode && controlsVisible) {
            // Top floating pill bar
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp)
                    .clip(TodFilesRadius.Pill)
                    .background(Color.Black.copy(alpha = 0.72f))
                    .border(1.dp, Color.White.copy(alpha = 0.14f), TodFilesRadius.Pill)
                    .padding(horizontal = 4.dp, vertical = 2.dp)
                    .align(Alignment.TopCenter)
            ) {
                IconButton(onClick = onBack) {
                    Icon(
                        Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = stringResource(R.string.cd_back),
                        tint = Color.White
                    )
                }
                Text(
                    text = displayName,
                    color = Color.White,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (pipSupported && activity != null) {
                    IconButton(onClick = {
                        val (rw, rh) = MediaSourceGuard.clampPipAspectRatio(videoWidth, videoHeight)
                        runCatching {
                            activity.enterPictureInPictureMode(
                                PictureInPictureParams.Builder()
                                    .setAspectRatio(Rational(rw, rh))
                                    .build()
                            )
                        }
                    }) {
                        Icon(
                            Icons.Filled.PictureInPictureAlt,
                            contentDescription = stringResource(R.string.video_pip),
                            tint = Color.White
                        )
                    }
                }
                IconButton(onClick = { showAudioDialog = true }) {
                    Icon(
                        Icons.Filled.Audiotrack,
                        contentDescription = stringResource(R.string.video_audio_tracks),
                        tint = Color.White
                    )
                }
                IconButton(onClick = { showSubtitleDialog = true }) {
                    Icon(
                        Icons.Filled.Subtitles,
                        contentDescription = stringResource(R.string.video_subtitles),
                        tint = if (!subtitlesDisabled && subtitleTracks.any { it.selected }) {
                            TodFilesColors.CategoryVideos
                        } else {
                            Color.White
                        }
                    )
                }
                IconButton(onClick = {
                    isMuted = !isMuted
                    exoPlayer.volume = if (isMuted) 0f else 1f
                }) {
                    Icon(
                        imageVector = if (isMuted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                        contentDescription = stringResource(R.string.cd_mute),
                        tint = Color.White
                    )
                }
            }

            // Bottom floating control card
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp)
                    .clip(TodFilesRadius.OneUiCard)
                    .background(Color.Black.copy(alpha = 0.76f))
                    .border(1.dp, Color.White.copy(alpha = 0.14f), TodFilesRadius.OneUiCard)
                    .padding(horizontal = 16.dp, vertical = 10.dp)
                    .align(Alignment.BottomCenter)
            ) {
                Slider(
                    value = if (durationMs > 0L) (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f,
                    enabled = durationMs > 0L && errorCategory == null,
                    onValueChange = { frac ->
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
                    Text(
                        FileTypeClassifier.formatDuration(positionMs),
                        color = Color.White,
                        style = MaterialTheme.typography.labelSmall
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { showSpeedDialog = true }) {
                            Icon(
                                Icons.Filled.Speed,
                                contentDescription = stringResource(R.string.video_speed),
                                tint = if (playbackSpeed != 1.0f) TodFilesColors.CategoryVideos else Color.White
                            )
                        }
                        Spacer(Modifier.width(4.dp))
                        FilledIconButton(
                            enabled = errorCategory == null,
                            onClick = {
                                if (exoPlayer.isPlaying) {
                                    exoPlayer.pause()
                                } else {
                                    if (exoPlayer.playbackState == Player.STATE_ENDED) {
                                        exoPlayer.seekTo(0L)
                                    }
                                    onPauseBackgroundAudio()
                                    videoCoordHandle?.let { PlaybackCoordinator.requestPlaybackStart(it) }
                                    exoPlayer.play()
                                }
                            },
                            colors = IconButtonDefaults.filledIconButtonColors(
                                containerColor = TodFilesColors.CategoryVideos,
                                contentColor = Color.White
                            ),
                            modifier = Modifier.size(52.dp)
                        ) {
                            Icon(
                                imageVector = if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                contentDescription = stringResource(R.string.cd_play_pause),
                                modifier = Modifier.size(28.dp)
                            )
                        }
                        Spacer(Modifier.width(4.dp))
                        IconButton(onClick = {
                            val next = when (aspectMode) {
                                VideoAspectMode.FIT -> VideoAspectMode.FILL
                                VideoAspectMode.FILL -> VideoAspectMode.ZOOM
                                VideoAspectMode.ZOOM -> VideoAspectMode.FIT
                            }
                            aspectModeName = next.name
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
                    Text(
                        FileTypeClassifier.formatDuration(durationMs),
                        color = Color.White,
                        style = MaterialTheme.typography.labelSmall
                    )
                }
            }
        }
    }

    if (showSpeedDialog) {
        AlertDialog(
            onDismissRequest = { showSpeedDialog = false },
            title = { Text(stringResource(R.string.video_speed)) },
            text = {
                Column {
                    MediaSourceGuard.PLAYBACK_SPEEDS.forEach { spd ->
                        val selected = spd == playbackSpeed
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    playbackSpeed = spd
                                    exoPlayer.setPlaybackSpeed(spd)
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
                TextButton(onClick = { showSpeedDialog = false }) {
                    Text(stringResource(R.string.action_close))
                }
            }
        )
    }

    if (showAudioDialog) {
        AlertDialog(
            onDismissRequest = { showAudioDialog = false },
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
                TextButton(onClick = { showAudioDialog = false }) {
                    Text(stringResource(R.string.action_close))
                }
            }
        )
    }

    if (showSubtitleDialog) {
        AlertDialog(
            onDismissRequest = { showSubtitleDialog = false },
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
                    TextButton(
                        onClick = {
                            showSubtitleDialog = false
                            subtitlePicker.launch(arrayOf("*/*"))
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(stringResource(R.string.video_subtitles_add_external))
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showSubtitleDialog = false }) {
                    Text(stringResource(R.string.action_close))
                }
            }
        )
    }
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

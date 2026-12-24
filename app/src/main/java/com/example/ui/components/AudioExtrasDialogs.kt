package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Lyrics
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.core.fs.AudioPitchMath
import com.example.core.fs.FileTypeClassifier
import com.example.core.fs.LyricsParser
import com.example.core.fs.MediaSourceGuard
import com.example.core.fs.ParsedLyrics
import com.example.service.AudioPlaybackState
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.LocalTodFilesColors
import com.example.ui.theme.TodFilesColors
import com.example.ui.theme.TodFilesRadius
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt

/**
 * Crisp zero-padding vinyl disc placeholder rendered when an audio track has no real artwork.
 */
@Composable
fun AudioVinylPlaceholder(
    accentColor: Color = TodFilesColors.EncoreTeal,
    modifier: Modifier = Modifier,
    size: Dp = 46.dp
) {
    val ext = LocalTodFilesColors.current
    Canvas(
        modifier = modifier.size(size)
    ) {
        val w = this.size.width
        val h = this.size.height
        val radius = minOf(w, h) / 2f
        val center = Offset(w / 2f, h / 2f)

        val discBase = if (ext.isAmoledDark) Color(0xFF14161A) else Color(0xFF20242C)
        val groove = Color.White.copy(alpha = 0.08f)

        drawCircle(color = discBase, radius = radius, center = center)
        drawCircle(color = accentColor.copy(alpha = 0.25f), radius = radius - 1f, center = center, style = Stroke(width = 1.5f))
        drawCircle(color = groove, radius = radius * 0.84f, center = center, style = Stroke(width = radius * 0.025f))
        drawCircle(color = groove, radius = radius * 0.70f, center = center, style = Stroke(width = radius * 0.02f))
        drawCircle(color = groove, radius = radius * 0.56f, center = center, style = Stroke(width = radius * 0.02f))

        // Center vinyl label
        drawCircle(color = accentColor, radius = radius * 0.36f, center = center)
        drawCircle(color = Color.White.copy(alpha = 0.22f), radius = radius * 0.31f, center = center, style = Stroke(width = radius * 0.02f))

        // Center spindle hole
        drawCircle(color = discBase, radius = radius * 0.10f, center = center)
    }
}

/**
 * Honest technical metadata sheet for the active audio track.
 * Never fabricates bitrate, sample rate, channel count, artist, or album.
 */
@Composable
fun AudioTechInfoDialog(
    audio: AudioPlaybackState,
    useBinaryUnits: Boolean = true,
    onDismiss: () -> Unit
) {
    val ext = LocalTodFilesColors.current
    val path = audio.currentPath.orEmpty()
    val localFile = remember(path) {
        if (path.isNotBlank() && !path.startsWith("content://", ignoreCase = true)) File(path) else null
    }
    val sizeBytes = remember(localFile) { localFile?.takeIf { it.isFile }?.length() ?: 0L }
    val formatExt = remember(path) { localFile?.extension?.uppercase().orEmpty() }
    val unknownLabel = stringResource(R.string.audio_info_unavailable)

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = TodFilesRadius.OneUiCard,
        title = { Text(stringResource(R.string.video_tech_info_title), style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                TechInfoLine(stringResource(R.string.prop_name), audio.title.ifBlank { unknownLabel })
                TechInfoLine(stringResource(R.string.audio_tag_artist), audio.artist.ifBlank { unknownLabel })
                if (audio.album.isNotBlank()) {
                    TechInfoLine(stringResource(R.string.audio_tag_album), audio.album)
                }
                TechInfoLine(
                    stringResource(R.string.audio_info_format),
                    buildString {
                        if (audio.mimeType.isNotBlank()) append(audio.mimeType)
                        if (formatExt.isNotBlank()) {
                            if (isNotEmpty()) append(" ($formatExt)") else append(formatExt)
                        }
                        if (isEmpty()) append(unknownLabel)
                    },
                    mono = true
                )
                if (audio.bitrateBps > 0) {
                    TechInfoLine(stringResource(R.string.audio_info_bitrate), "${audio.bitrateBps / 1000} kbps", mono = true)
                }
                if (audio.sampleRateHz > 0) {
                    TechInfoLine(
                        stringResource(R.string.audio_info_sample_rate),
                        String.format(java.util.Locale.US, "%.1f kHz", audio.sampleRateHz / 1000f),
                        mono = true
                    )
                }
                if (audio.channelCount > 0) {
                    val chLabel = when (audio.channelCount) {
                        1 -> "Mono (1)"
                        2 -> "Stereo (2)"
                        else -> "${audio.channelCount} ch"
                    }
                    TechInfoLine(stringResource(R.string.audio_info_channels), chLabel, mono = true)
                }
                if (audio.durationMs > 0L) {
                    TechInfoLine(
                        stringResource(R.string.audio_info_duration),
                        FileTypeClassifier.formatDuration(audio.durationMs),
                        mono = true
                    )
                }
                if (sizeBytes > 0L) {
                    TechInfoLine(
                        stringResource(R.string.prop_size),
                        FileTypeClassifier.formatBytes(sizeBytes, useBinaryUnits),
                        mono = true
                    )
                }
                if (path.isNotBlank()) {
                    TechInfoLine(stringResource(R.string.prop_path), path, mono = true, muted = ext.mutedText)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_close))
            }
        }
    )
}

@Composable
private fun TechInfoLine(label: String, value: String, mono: Boolean = false, muted: Color? = null) {
    val ext = LocalTodFilesColors.current
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = ext.mutedText)
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall.copy(
                fontFamily = if (mono) JetBrainsMono else MaterialTheme.typography.bodySmall.fontFamily
            ),
            color = muted ?: MaterialTheme.colorScheme.onSurface,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Independent playback speed (0.5x–2.0x) and semitone pitch (-12..+12 st) dialog.
 */
@Composable
fun AudioSpeedPitchDialog(
    currentSpeed: Float,
    currentPitchSemitones: Float,
    accentColor: Color,
    onApply: (speed: Float, pitchSemitones: Float) -> Unit,
    onDismiss: () -> Unit
) {
    var speed by remember(currentSpeed) { mutableFloatStateOf(currentSpeed.coerceIn(0.5f, 2.0f)) }
    var pitch by remember(currentPitchSemitones) { mutableFloatStateOf(currentPitchSemitones.coerceIn(-12f, 12f)) }

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = TodFilesRadius.OneUiCard,
        title = { Text(stringResource(R.string.audio_speed_pitch_title), style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = stringResource(R.string.audio_speed),
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = String.format(java.util.Locale.US, "%.2f×", speed),
                        style = MaterialTheme.typography.labelLarge.copy(fontFamily = JetBrainsMono),
                        color = accentColor
                    )
                }
                Slider(
                    value = speed,
                    onValueChange = { speed = (it * 20f).roundToInt() / 20f },
                    valueRange = 0.5f..2.0f,
                    colors = SliderDefaults.colors(thumbColor = accentColor, activeTrackColor = accentColor),
                    modifier = Modifier.testTag("audio_speed_slider")
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.horizontalScroll(rememberScrollState())
                ) {
                    MediaSourceGuard.PLAYBACK_SPEEDS.forEach { preset ->
                        FilterChip(
                            selected = kotlin.math.abs(speed - preset) < 0.02f,
                            onClick = { speed = preset },
                            label = { Text("${preset}×") }
                        )
                    }
                }

                Spacer(Modifier.height(4.dp))

                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = stringResource(R.string.audio_pitch_label),
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = AudioPitchMath.formatSemitones(pitch),
                        style = MaterialTheme.typography.labelLarge.copy(fontFamily = JetBrainsMono),
                        color = accentColor
                    )
                }
                Slider(
                    value = pitch,
                    onValueChange = { pitch = (it * 2f).roundToInt() / 2f },
                    valueRange = AudioPitchMath.MIN_SEMITONES..AudioPitchMath.MAX_SEMITONES,
                    colors = SliderDefaults.colors(thumbColor = accentColor, activeTrackColor = accentColor),
                    modifier = Modifier.testTag("audio_pitch_slider")
                )
                Text(
                    text = stringResource(R.string.audio_pitch_offload_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = LocalTodFilesColors.current.mutedText
                )
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(
                    onClick = {
                        speed = 1.0f
                        pitch = 0f
                    }
                ) {
                    Icon(Icons.Filled.RestartAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.audio_reset_speed_pitch))
                }
                TextButton(onClick = onDismiss) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onApply(speed, pitch)
                    onDismiss()
                },
                modifier = Modifier.testTag("audio_speed_pitch_apply")
            ) {
                Text(stringResource(R.string.action_apply), color = accentColor)
            }
        }
    )
}

/**
 * Local offline lyrics view supporting synced .lrc (with offset & tap-to-seek),
 * plain .txt sidecars, and embedded MP3 USLT tags.
 */
@Composable
fun AudioLyricsView(
    trackPath: String?,
    positionMs: Long,
    accentColor: Color,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val ext = LocalTodFilesColors.current
    var loading by remember(trackPath) { mutableStateOf(true) }
    var parsed by remember(trackPath) { mutableStateOf<ParsedLyrics?>(null) }
    var extraOffsetMs by remember(trackPath) { mutableLongStateOf(0L) }
    val listState = rememberLazyListState()

    LaunchedEffect(trackPath) {
        loading = true
        parsed = trackPath?.let { path ->
            withContext(Dispatchers.IO) { LyricsParser.findLocalLyricsForAudio(path) }
        }
        extraOffsetMs = 0L
        loading = false
    }

    val activeIdx = remember(parsed, positionMs, extraOffsetMs) {
        parsed?.activeLineIndex(positionMs, extraOffsetMs) ?: -1
    }

    LaunchedEffect(activeIdx) {
        val current = parsed
        if (current != null && current.isSynced && activeIdx >= 0) {
            listState.animateScrollToItem((activeIdx - 2).coerceAtLeast(0))
        }
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .fillMaxSize()
            .clip(RoundedCornerShape(24.dp))
            .border(1.dp, ext.border, RoundedCornerShape(24.dp))
            .background(MaterialTheme.colorScheme.surface.copy(alpha = if (ext.isPaperTheme) 0.55f else 0.35f))
    ) {
        when {
            loading -> CircularProgressIndicator(color = accentColor, modifier = Modifier.size(28.dp))
            parsed == null || parsed!!.isEmpty -> {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                    modifier = Modifier.padding(24.dp)
                ) {
                    Icon(Icons.Filled.Lyrics, contentDescription = null, tint = ext.mutedText, modifier = Modifier.size(38.dp))
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = stringResource(R.string.audio_lyrics_empty),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = stringResource(R.string.audio_lyrics_empty_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = ext.mutedText,
                        textAlign = TextAlign.Center
                    )
                }
            }
            else -> {
                val lyrics = parsed!!
                Column(modifier = Modifier.fillMaxSize()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = if (lyrics.isSynced) {
                                "${stringResource(R.string.audio_lyrics_synced)} · ${lyrics.sourceLabel}"
                            } else {
                                "${stringResource(R.string.audio_lyrics_plain)} · ${lyrics.sourceLabel}"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = ext.mutedText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        if (lyrics.isSynced) {
                            IconButton(onClick = { extraOffsetMs = (extraOffsetMs - 500L).coerceAtLeast(-15_000L) }) {
                                Icon(Icons.Filled.Remove, contentDescription = stringResource(R.string.audio_lyrics_offset_minus), modifier = Modifier.size(16.dp))
                            }
                            Text(
                                text = String.format(java.util.Locale.US, "%+.1fs", (lyrics.offsetMs + extraOffsetMs) / 1000f),
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                                color = accentColor
                            )
                            IconButton(onClick = { extraOffsetMs = (extraOffsetMs + 500L).coerceAtMost(15_000L) }) {
                                Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.audio_lyrics_offset_plus), modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                    LazyColumn(
                        state = listState,
                        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.weight(1f).fillMaxWidth()
                    ) {
                        itemsIndexed(lyrics.lines) { idx, line ->
                            val isActive = lyrics.isSynced && idx == activeIdx
                            Text(
                                text = line.text.ifEmpty { " " },
                                style = MaterialTheme.typography.bodyLarge.copy(
                                    fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Normal,
                                    fontSize = if (isActive) 18.sp else 15.sp,
                                    lineHeight = 24.sp
                                ),
                                color = if (isActive) accentColor else MaterialTheme.colorScheme.onSurface.copy(alpha = if (lyrics.isSynced) 0.68f else 0.92f),
                                textAlign = TextAlign.Center,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .then(
                                        if (lyrics.isSynced && line.timeMs != null) {
                                            Modifier.clickable { onSeek((line.timeMs - lyrics.offsetMs - extraOffsetMs).coerceAtLeast(0L)) }
                                        } else Modifier
                                    )
                                    .padding(vertical = 4.dp, horizontal = 6.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

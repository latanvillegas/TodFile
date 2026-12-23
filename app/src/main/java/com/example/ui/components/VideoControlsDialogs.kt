package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.fs.AudioDspEngineType
import com.example.core.fs.AudioDspRuntimeStatus
import com.example.core.fs.CustomVideoPreset
import com.example.core.fs.DspPresets
import com.example.core.fs.FileTypeClassifier
import com.example.core.fs.MediaEfficiencyMode
import com.example.core.fs.SleepTimerMode
import com.example.core.fs.SubtitleStylePrefs
import com.example.core.fs.VideoVisualPresetId
import com.example.core.fs.VideoVisualProfile
import com.example.media.VideoEffectsStatus
import com.example.ui.theme.LocalTodFilesColors
import com.example.ui.theme.TodFilesColors
import com.example.ui.theme.TodFilesRadius
import java.util.Locale

@Composable
fun VideoImageSettingsDialog(
    profile: VideoVisualProfile,
    efficiencyMode: MediaEfficiencyMode,
    effectsStatus: VideoEffectsStatus,
    customPresets: List<CustomVideoPreset>,
    onChangeEfficiencyMode: (MediaEfficiencyMode) -> Unit,
    onLivePreview: (VideoVisualProfile) -> Unit,
    onCommitProfile: (VideoVisualProfile) -> Unit,
    onResetProfile: () -> Unit,
    onSaveCustomPreset: (String, VideoVisualProfile) -> Unit,
    onRenameCustomPreset: (String, String) -> Unit,
    onDeleteCustomPreset: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val ext = LocalTodFilesColors.current
    val accent = TodFilesColors.CategoryVideos
    var draft by remember { mutableStateOf(profile.normalized()) }
    LaunchedEffect(profile) { draft = profile.normalized() }

    var showSaveDialog by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<CustomVideoPreset?>(null) }
    var nameInput by remember { mutableStateOf("") }

    fun live(next: VideoVisualProfile) {
        val safe = next.normalized()
        draft = safe
        onLivePreview(safe)
    }

    fun commit(next: VideoVisualProfile) {
        val safe = next.normalized()
        draft = safe
        onCommitProfile(safe)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = TodFilesRadius.OneUiCard,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Filled.Tune, contentDescription = null, tint = accent)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.video_image_settings_title), modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                IconButton(
                    onClick = {
                        onResetProfile()
                        draft = VideoVisualProfile(enabled = false, presetId = VideoVisualPresetId.ORIGINAL)
                    },
                    modifier = Modifier.testTag("video_visual_reset_button")
                ) {
                    Icon(Icons.Filled.RestartAlt, contentDescription = stringResource(R.string.action_reset))
                }
            }
        },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 500.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(stringResource(R.string.video_visual_enable), style = MaterialTheme.typography.titleSmall)
                        Text(stringResource(R.string.video_visual_enable_sub), style = MaterialTheme.typography.bodySmall, color = ext.mutedText)
                    }
                    Switch(
                        checked = draft.enabled,
                        onCheckedChange = { enabled ->
                            if (enabled && efficiencyMode != MediaEfficiencyMode.CUSTOM) {
                                onChangeEfficiencyMode(MediaEfficiencyMode.CUSTOM)
                            }
                            commit(draft.copy(enabled = enabled))
                        },
                        modifier = Modifier.testTag("video_visual_switch")
                    )
                }

                // Efficiency mode selector
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                    MediaEfficiencyMode.entries.forEach { mode ->
                        val labelRes = when (mode) {
                            MediaEfficiencyMode.ORIGINAL -> R.string.media_mode_original
                            MediaEfficiencyMode.CUSTOM -> R.string.media_mode_custom
                            MediaEfficiencyMode.SAVING -> R.string.media_mode_saving
                        }
                        FilterChip(
                            selected = efficiencyMode == mode,
                            onClick = { onChangeEfficiencyMode(mode) },
                            label = { Text(stringResource(labelRes), maxLines = 1) }
                        )
                    }
                }

                // Runtime status card
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    tonalElevation = 0.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, ext.border, RoundedCornerShape(12.dp))
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp), modifier = Modifier.padding(10.dp)) {
                        val statusColor = when {
                            effectsStatus.fallbackActive -> MaterialTheme.colorScheme.error
                            effectsStatus.isDrmProtected -> TodFilesColors.WarningAmber
                            effectsStatus.effectiveEnabled -> TodFilesColors.SuccessGreen
                            else -> ext.mutedText
                        }
                        Text(
                            text = when {
                                effectsStatus.fallbackActive -> stringResource(R.string.video_visual_status_fallback)
                                effectsStatus.isDrmProtected -> stringResource(R.string.video_visual_status_drm)
                                effectsStatus.effectiveEnabled -> stringResource(R.string.video_visual_status_active)
                                else -> stringResource(R.string.video_visual_status_original)
                            },
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = statusColor
                        )
                        Text("HDR: ${effectsStatus.hdrClass.name}", style = MaterialTheme.typography.labelSmall, color = ext.mutedText)
                        effectsStatus.limitationReason?.let {
                            Text(it, style = MaterialTheme.typography.bodySmall, color = TodFilesColors.WarningAmber)
                        }
                    }
                }

                // Built-in presets
                Text(stringResource(R.string.dsp_presets_label), style = MaterialTheme.typography.labelMedium, color = ext.mutedText)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                    VideoVisualPresetId.entries.filter { it != VideoVisualPresetId.CUSTOM }.forEach { pid ->
                        FilterChip(
                            selected = draft.presetId == pid,
                            onClick = {
                                if (pid != VideoVisualPresetId.ORIGINAL && efficiencyMode != MediaEfficiencyMode.CUSTOM) {
                                    onChangeEfficiencyMode(MediaEfficiencyMode.CUSTOM)
                                }
                                commit(DspPresets.videoVisualPreset(pid, enabled = pid != VideoVisualPresetId.ORIGINAL))
                            },
                            label = { Text(videoVisualPresetLabel(pid), maxLines = 1) }
                        )
                    }
                }

                // Custom presets CRUD
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.dsp_custom_presets_label), style = MaterialTheme.typography.labelMedium, color = ext.mutedText, modifier = Modifier.weight(1f))
                    TextButton(onClick = { nameInput = ""; showSaveDialog = true }) {
                        Icon(Icons.Filled.Save, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(R.string.action_save))
                    }
                }
                customPresets.forEach { preset ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, ext.border, RoundedCornerShape(10.dp))
                            .padding(start = 8.dp, end = 2.dp)
                    ) {
                        TextButton(
                            onClick = {
                                if (efficiencyMode != MediaEfficiencyMode.CUSTOM) {
                                    onChangeEfficiencyMode(MediaEfficiencyMode.CUSTOM)
                                }
                                commit(preset.profile.copy(enabled = true, presetId = VideoVisualPresetId.CUSTOM))
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(preset.name, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.fillMaxWidth())
                        }
                        IconButton(onClick = { nameInput = preset.name; renameTarget = preset }) {
                            Icon(Icons.Filled.Edit, contentDescription = stringResource(R.string.action_rename), modifier = Modifier.size(18.dp))
                        }
                        IconButton(onClick = { onDeleteCustomPreset(preset.id) }) {
                            Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.action_delete), modifier = Modifier.size(18.dp))
                        }
                    }
                }

                HorizontalDivider(thickness = 1.dp, color = ext.border)

                VisualSlider(stringResource(R.string.video_adj_brightness), String.format(Locale.ROOT, "%+.0f%%", draft.brightness * 100f), draft.brightness, -0.5f..0.5f, accent,
                    { live(draft.copy(presetId = VideoVisualPresetId.CUSTOM, brightness = it)) }, { commit(draft) })
                VisualSlider(stringResource(R.string.video_adj_contrast), String.format(Locale.ROOT, "%.0f%%", draft.contrast * 100f), draft.contrast, 0.5f..1.8f, accent,
                    { live(draft.copy(presetId = VideoVisualPresetId.CUSTOM, contrast = it)) }, { commit(draft) })
                VisualSlider(stringResource(R.string.video_adj_saturation), String.format(Locale.ROOT, "%.0f%%", draft.saturation * 100f), draft.saturation, 0f..2f, accent,
                    { live(draft.copy(presetId = VideoVisualPresetId.CUSTOM, saturation = it)) }, { commit(draft) })
                VisualSlider(stringResource(R.string.video_adj_temperature), String.format(Locale.ROOT, "%+.0f%%", draft.temperature * 100f), draft.temperature, -1f..1f, accent,
                    { live(draft.copy(presetId = VideoVisualPresetId.CUSTOM, temperature = it)) }, { commit(draft) })
                VisualSlider(stringResource(R.string.video_adj_hue), String.format(Locale.ROOT, "%+.0f°", draft.hueDegrees), draft.hueDegrees, -180f..180f, accent,
                    { live(draft.copy(presetId = VideoVisualPresetId.CUSTOM, hueDegrees = it)) }, { commit(draft) })

                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.video_adj_grayscale), modifier = Modifier.weight(1f))
                    Switch(checked = draft.grayscale, onCheckedChange = { commit(draft.copy(presetId = VideoVisualPresetId.CUSTOM, grayscale = it)) })
                }

                HorizontalDivider(thickness = 1.dp, color = ext.border)

                Text(stringResource(R.string.video_adj_rotation), style = MaterialTheme.typography.labelMedium, color = ext.mutedText)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(0, 90, 180, 270).forEach { deg ->
                        FilterChip(
                            selected = draft.rotationDegrees == deg,
                            onClick = { commit(draft.copy(rotationDegrees = deg, enabled = draft.enabled || deg != 0)) },
                            label = { Text("${deg}°") }
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = draft.flipHorizontal,
                        onClick = { commit(draft.copy(flipHorizontal = !draft.flipHorizontal, enabled = true)) },
                        label = { Text(stringResource(R.string.video_adj_flip_h)) }
                    )
                    FilterChip(
                        selected = draft.flipVertical,
                        onClick = { commit(draft.copy(flipVertical = !draft.flipVertical, enabled = true)) },
                        label = { Text(stringResource(R.string.video_adj_flip_v)) }
                    )
                }

                Text(
                    text = stringResource(R.string.video_visual_honest_exclusion_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = ext.mutedText
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_close)) }
        }
    )

    if (showSaveDialog) {
        AlertDialog(
            onDismissRequest = { showSaveDialog = false },
            shape = TodFilesRadius.OneUiCard,
            title = { Text(stringResource(R.string.dsp_save_preset_title)) },
            text = {
                OutlinedTextField(value = nameInput, onValueChange = { nameInput = it.take(40) }, singleLine = true, label = { Text(stringResource(R.string.dsp_preset_name_hint)) }, modifier = Modifier.fillMaxWidth())
            },
            confirmButton = {
                TextButton(enabled = nameInput.trim().isNotEmpty(), onClick = { onSaveCustomPreset(nameInput.trim(), draft); showSaveDialog = false }) { Text(stringResource(R.string.action_save)) }
            },
            dismissButton = { TextButton(onClick = { showSaveDialog = false }) { Text(stringResource(R.string.action_cancel)) } }
        )
    }

    renameTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            shape = TodFilesRadius.OneUiCard,
            title = { Text(stringResource(R.string.action_rename)) },
            text = {
                OutlinedTextField(value = nameInput, onValueChange = { nameInput = it.take(40) }, singleLine = true, label = { Text(stringResource(R.string.dsp_preset_name_hint)) }, modifier = Modifier.fillMaxWidth())
            },
            confirmButton = {
                TextButton(enabled = nameInput.trim().isNotEmpty(), onClick = { onRenameCustomPreset(target.id, nameInput.trim()); renameTarget = null }) { Text(stringResource(R.string.action_save)) }
            },
            dismissButton = { TextButton(onClick = { renameTarget = null }) { Text(stringResource(R.string.action_cancel)) } }
        )
    }
}

@Composable
fun SubtitleStyleDialog(
    style: SubtitleStylePrefs,
    onUpdate: (SubtitleStylePrefs) -> Unit,
    onReset: () -> Unit,
    onDismiss: () -> Unit
) {
    val ext = LocalTodFilesColors.current
    val accent = TodFilesColors.CategoryVideos
    var draft by remember { mutableStateOf(style.normalized()) }
    LaunchedEffect(style) { draft = style.normalized() }

    val textColors = listOf(0xFFFFFFFF.toInt(), 0xFFFFEB3B.toInt(), 0xFF80DEEA.toInt(), 0xFFA5D6A7.toInt())

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = TodFilesRadius.OneUiCard,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Filled.Subtitles, contentDescription = null, tint = accent)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.subtitle_style_title), modifier = Modifier.weight(1f))
                IconButton(onClick = { onReset(); draft = SubtitleStylePrefs() }) {
                    Icon(Icons.Filled.RestartAlt, contentDescription = stringResource(R.string.action_reset))
                }
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth().heightIn(max = 440.dp).verticalScroll(rememberScrollState())) {
                VisualSlider(stringResource(R.string.subtitle_text_size), "${draft.textSizeSp.toInt()} sp", draft.textSizeSp, 12f..36f, accent,
                    { draft = draft.copy(textSizeSp = it) }, { onUpdate(draft) })
                Text(stringResource(R.string.subtitle_text_color), style = MaterialTheme.typography.labelMedium, color = ext.mutedText)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    textColors.forEach { argb ->
                        val selected = draft.textColorArgb == argb
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(Color(argb))
                                .border(if (selected) 3.dp else 1.dp, if (selected) accent else ext.border, CircleShape)
                                .clickable { draft = draft.copy(textColorArgb = argb); onUpdate(draft) }
                        )
                    }
                }
                VisualSlider(stringResource(R.string.subtitle_bg_opacity), "${(draft.backgroundOpacity * 100).toInt()}%", draft.backgroundOpacity, 0f..1f, accent,
                    { draft = draft.copy(backgroundOpacity = it) }, { onUpdate(draft) })
                Text(stringResource(R.string.subtitle_edge_type), style = MaterialTheme.typography.labelMedium, color = ext.mutedText)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                    listOf(
                        0 to R.string.subtitle_edge_none,
                        1 to R.string.subtitle_edge_outline,
                        2 to R.string.subtitle_edge_shadow
                    ).forEach { (type, labelRes) ->
                        FilterChip(selected = draft.edgeType == type, onClick = { draft = draft.copy(edgeType = type); onUpdate(draft) }, label = { Text(stringResource(labelRes)) })
                    }
                }
                VisualSlider(stringResource(R.string.subtitle_position), "${(draft.bottomPaddingFraction * 100).toInt()}%", draft.bottomPaddingFraction, 0.02f..0.35f, accent,
                    { draft = draft.copy(bottomPaddingFraction = it) }, { onUpdate(draft) })
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.subtitle_embedded_styles), modifier = Modifier.weight(1f))
                    Switch(checked = draft.applyEmbeddedStyles, onCheckedChange = { draft = draft.copy(applyEmbeddedStyles = it); onUpdate(draft) })
                }
                Text(
                    text = stringResource(R.string.subtitle_offset_limitation_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = ext.mutedText
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_close)) }
        }
    )
}

@Composable
fun SleepTimerDialog(
    currentMode: SleepTimerMode,
    remainingMs: Long,
    accentColor: Color,
    onSelectMinutes: (Int) -> Unit,
    onSelectEndOfItem: () -> Unit,
    onCancel: () -> Unit,
    onDismiss: () -> Unit
) {
    val ext = LocalTodFilesColors.current
    var customMinutes by remember { mutableStateOf("") }
    val presets = listOf(5, 10, 15, 30, 45, 60, 90)

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = TodFilesRadius.OneUiCard,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Bedtime, contentDescription = null, tint = accentColor)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.sleep_timer_title))
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                if (currentMode != SleepTimerMode.OFF) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        tonalElevation = 0.dp,
                        modifier = Modifier.fillMaxWidth().border(1.dp, accentColor.copy(alpha = 0.5f), RoundedCornerShape(12.dp))
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(10.dp)) {
                            Text(
                                text = if (currentMode == SleepTimerMode.END_OF_ITEM) {
                                    stringResource(R.string.sleep_timer_end_of_item)
                                } else {
                                    stringResource(R.string.sleep_timer_remaining, FileTypeClassifier.formatDuration(remainingMs))
                                },
                                color = accentColor,
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(onClick = { onCancel(); onDismiss() }) {
                                Text(stringResource(R.string.action_cancel), color = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                    presets.forEach { m ->
                        FilterChip(
                            selected = false,
                            onClick = { onSelectMinutes(m); onDismiss() },
                            label = { Text("${m} min") }
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = customMinutes,
                        onValueChange = { customMinutes = it.filter(Char::isDigit).take(3) },
                        singleLine = true,
                        label = { Text(stringResource(R.string.sleep_timer_custom_hint)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(
                        enabled = (customMinutes.toIntOrNull() ?: 0) in 1..720,
                        onClick = {
                            customMinutes.toIntOrNull()?.let { onSelectMinutes(it); onDismiss() }
                        }
                    ) {
                        Text(stringResource(R.string.action_apply))
                    }
                }
                FilterChip(
                    selected = currentMode == SleepTimerMode.END_OF_ITEM,
                    onClick = { onSelectEndOfItem(); onDismiss() },
                    label = { Text(stringResource(R.string.sleep_timer_end_of_item)) }
                )
                Text(
                    text = stringResource(R.string.sleep_timer_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = ext.mutedText
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_close)) }
        }
    )
}

@Composable
fun VideoTechInfoDialog(
    displayName: String,
    path: String,
    resolution: String,
    videoCodec: String,
    audioCodec: String,
    fileSizeBytes: Long,
    hdrClass: String,
    audioOnly: Boolean,
    dspStatus: AudioDspRuntimeStatus,
    visualStatus: VideoEffectsStatus,
    onDismiss: () -> Unit
) {
    val ext = LocalTodFilesColors.current
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = TodFilesRadius.OneUiCard,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Info, contentDescription = null, tint = TodFilesColors.CategoryVideos)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.video_tech_info_title))
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                TechRow(stringResource(R.string.label_name), displayName)
                if (fileSizeBytes > 0L) TechRow(stringResource(R.string.label_size), FileTypeClassifier.formatBytes(fileSizeBytes))
                TechRow(stringResource(R.string.video_info_resolution), resolution)
                TechRow(stringResource(R.string.video_info_video_codec), videoCodec)
                TechRow(stringResource(R.string.video_info_audio_codec), audioCodec)
                TechRow("HDR", hdrClass)
                TechRow(stringResource(R.string.video_info_mode), stringResource(if (audioOnly) R.string.video_audio_only else R.string.video_info_mode_video))
                val dspName = when (dspStatus.engineType) {
                    AudioDspEngineType.DYNAMICS_PROCESSING -> "DynamicsProcessing"
                    AudioDspEngineType.EQUALIZER_FALLBACK -> "Equalizer (Fallback)"
                    AudioDspEngineType.FAILED -> "Failed"
                    AudioDspEngineType.NONE -> "Off"
                }
                TechRow("Audio DSP", "$dspName (session ${dspStatus.attachedSessionId})")
                TechRow("GPU Video", if (visualStatus.effectiveEnabled) "Media3 RgbMatrix / Transform" else "Original (bypass)")
                Text(path, style = MaterialTheme.typography.labelSmall, color = ext.mutedText)
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_close)) }
        }
    )
}

@Composable
private fun TechRow(label: String, value: String) {
    val ext = LocalTodFilesColors.current
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = ext.mutedText, modifier = Modifier.width(108.dp))
        Text(value, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun VisualSlider(
    label: String,
    valueText: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    accentColor: Color,
    onChange: (Float) -> Unit,
    onFinished: () -> Unit
) {
    val ext = LocalTodFilesColors.current
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.bodySmall)
            Text(valueText, style = MaterialTheme.typography.labelSmall, color = accentColor)
        }
        Slider(
            value = value.coerceIn(valueRange.start, valueRange.endInclusive),
            valueRange = valueRange,
            onValueChange = onChange,
            onValueChangeFinished = onFinished,
            colors = SliderDefaults.colors(thumbColor = accentColor, activeTrackColor = accentColor, inactiveTrackColor = ext.border)
        )
    }
}

@Composable
private fun videoVisualPresetLabel(id: VideoVisualPresetId): String = when (id) {
    VideoVisualPresetId.ORIGINAL -> stringResource(R.string.preset_original)
    VideoVisualPresetId.CINEMA -> stringResource(R.string.preset_cinema)
    VideoVisualPresetId.VIVID -> stringResource(R.string.preset_vivid)
    VideoVisualPresetId.NATURAL -> stringResource(R.string.preset_natural)
    VideoVisualPresetId.WARM -> stringResource(R.string.preset_warm)
    VideoVisualPresetId.COOL -> stringResource(R.string.preset_cool)
    VideoVisualPresetId.BLACK_WHITE -> stringResource(R.string.preset_black_white)
    VideoVisualPresetId.NIGHT -> stringResource(R.string.preset_night)
    VideoVisualPresetId.CUSTOM -> stringResource(R.string.preset_custom)
}

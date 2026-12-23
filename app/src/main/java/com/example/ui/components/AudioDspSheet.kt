package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.core.fs.AudioBandSpec
import com.example.core.fs.AudioDspEngineType
import com.example.core.fs.AudioDspProfile
import com.example.core.fs.AudioDspRuntimeStatus
import com.example.core.fs.AudioDspScope
import com.example.core.fs.CustomAudioPreset
import com.example.core.fs.DspPresets
import com.example.core.fs.MediaEfficiencyMode
import com.example.core.fs.MusicAudioPresetId
import com.example.core.fs.VideoAudioPresetId
import com.example.media.AudioEffectsController
import com.example.ui.theme.LocalTodFilesColors
import com.example.ui.theme.TodFilesColors
import com.example.ui.theme.TodFilesRadius
import kotlin.math.abs

/**
 * Reusable pure-AMOLED / Light Material 3 DSP & Equalizer control dialog shared by Music and Video.
 *
 * Disk-write discipline:
 * - Slider drags mutate only in-memory [draft] and push live preview via [onLivePreview].
 * - Persistent writes occur only via [onCommitProfile] (onValueChangeFinished, preset tap, toggle,
 *   save, or reset).
 */
@Composable
fun AudioDspDialog(
    scope: AudioDspScope,
    profile: AudioDspProfile,
    efficiencyMode: MediaEfficiencyMode,
    runtimeStatus: AudioDspRuntimeStatus,
    customPresets: List<CustomAudioPreset>,
    accentColor: Color,
    audioSessionId: Int,
    onChangeEfficiencyMode: (MediaEfficiencyMode) -> Unit,
    onLivePreview: (AudioDspProfile) -> Unit,
    onCommitProfile: (AudioDspProfile) -> Unit,
    onResetProfile: () -> Unit,
    onSaveCustomPreset: (String, AudioDspProfile) -> Unit,
    onRenameCustomPreset: (String, String) -> Unit,
    onDeleteCustomPreset: (String) -> Unit,
    onNotify: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val ext = LocalTodFilesColors.current

    var draft by remember(scope) { mutableStateOf(profile.normalized(scope)) }
    LaunchedEffect(profile, scope) {
        draft = profile.normalized(scope)
    }

    var showSaveDialog by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<CustomAudioPreset?>(null) }
    var presetNameInput by remember { mutableStateOf("") }

    val displayBands: List<AudioBandSpec> = remember(runtimeStatus.bands, draft) {
        if (runtimeStatus.effectiveEnabled && runtimeStatus.bands.isNotEmpty()) {
            runtimeStatus.bands
        } else {
            DspPresets.REF_FREQUENCIES_HZ.mapIndexed { i, freq ->
                AudioBandSpec(
                    index = i,
                    centerFreqHz = freq,
                    minDb = DspPresets.MIN_BAND_DB,
                    maxDb = DspPresets.MAX_BAND_DB,
                    effectiveGainDb = DspPresets.computeEffectiveBandGainDb(draft, freq)
                )
            }
        }
    }

    val engineIsFallback = runtimeStatus.engineType == AudioDspEngineType.EQUALIZER_FALLBACK
    val preampSupported = !runtimeStatus.effectiveEnabled || runtimeStatus.supportsPreamp
    val balanceSupported = !runtimeStatus.effectiveEnabled || runtimeStatus.supportsBalance
    val mbcSupported = !runtimeStatus.effectiveEnabled || runtimeStatus.supportsMbc
    val limiterSupported = !runtimeStatus.effectiveEnabled || runtimeStatus.supportsLimiter

    fun updateLive(next: AudioDspProfile) {
        val safe = next.normalized(scope)
        draft = safe
        onLivePreview(safe)
    }

    fun commit(next: AudioDspProfile) {
        val safe = next.normalized(scope)
        draft = safe
        onCommitProfile(safe)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = TodFilesRadius.OneUiCard,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Filled.Equalizer, contentDescription = null, tint = accentColor)
                Spacer(Modifier.width(8.dp))
                Text(
                    text = stringResource(
                        if (scope == AudioDspScope.VIDEO) R.string.dsp_title_video else R.string.dsp_title_music
                    ),
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                IconButton(
                    onClick = {
                        onResetProfile()
                        val resetDef = if (scope == AudioDspScope.VIDEO) {
                            AudioDspProfile(enabled = false, presetId = VideoAudioPresetId.ORIGINAL.key)
                        } else {
                            AudioDspProfile(enabled = false, presetId = MusicAudioPresetId.FLAT.key)
                        }
                        draft = resetDef
                    },
                    modifier = Modifier.testTag("dsp_reset_button")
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
                    .heightIn(max = 520.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                // Master Switch
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(stringResource(R.string.dsp_master_switch), style = MaterialTheme.typography.titleSmall)
                        Text(
                            text = if (efficiencyMode != MediaEfficiencyMode.CUSTOM && draft.enabled) {
                                stringResource(R.string.dsp_mode_overrides_switch)
                            } else {
                                stringResource(R.string.dsp_master_switch_sub)
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = ext.mutedText
                        )
                    }
                    Switch(
                        checked = draft.enabled,
                        onCheckedChange = { enabled ->
                            if (enabled && efficiencyMode != MediaEfficiencyMode.CUSTOM) {
                                onChangeEfficiencyMode(MediaEfficiencyMode.CUSTOM)
                            }
                            commit(draft.copy(enabled = enabled))
                        },
                        modifier = Modifier.testTag("dsp_master_switch")
                    )
                }

                // Efficiency mode selector
                Text(stringResource(R.string.media_efficiency_mode_label), style = MaterialTheme.typography.labelMedium, color = ext.mutedText)
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.horizontalScroll(rememberScrollState())
                ) {
                    MediaEfficiencyMode.entries.forEach { mode ->
                        val label = when (mode) {
                            MediaEfficiencyMode.ORIGINAL -> R.string.media_mode_original
                            MediaEfficiencyMode.CUSTOM -> R.string.media_mode_custom
                            MediaEfficiencyMode.SAVING -> R.string.media_mode_saving
                        }
                        FilterChip(
                            selected = efficiencyMode == mode,
                            onClick = { onChangeEfficiencyMode(mode) },
                            label = { Text(stringResource(label), maxLines = 1) }
                        )
                    }
                }

                // Engine capability & honest status card
                val statusLabel = when (runtimeStatus.engineType) {
                    AudioDspEngineType.DYNAMICS_PROCESSING -> stringResource(R.string.dsp_engine_dynamics)
                    AudioDspEngineType.EQUALIZER_FALLBACK -> stringResource(R.string.dsp_engine_eq_fallback)
                    AudioDspEngineType.FAILED -> stringResource(R.string.dsp_engine_failed)
                    AudioDspEngineType.NONE -> stringResource(R.string.dsp_engine_inactive)
                }
                val statusColor = when (runtimeStatus.engineType) {
                    AudioDspEngineType.DYNAMICS_PROCESSING -> TodFilesColors.SuccessGreen
                    AudioDspEngineType.EQUALIZER_FALLBACK -> TodFilesColors.WarningAmber
                    AudioDspEngineType.FAILED -> MaterialTheme.colorScheme.error
                    AudioDspEngineType.NONE -> ext.mutedText
                }
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    tonalElevation = 0.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, ext.border, RoundedCornerShape(12.dp))
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp), modifier = Modifier.padding(10.dp)) {
                        Text(statusLabel, style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold), color = statusColor)
                        val detailParts = buildList {
                            if (runtimeStatus.attachedSessionId > 0) add("Session #${runtimeStatus.attachedSessionId}")
                            if (runtimeStatus.effectiveEnabled) add("${displayBands.size} bands")
                            if (runtimeStatus.effectiveEnabled && abs(runtimeStatus.headroomCompensationDb) >= 0.1f) {
                                add("Headroom ${DspPresets.formatSignedDb(runtimeStatus.headroomCompensationDb)}")
                            }
                        }
                        if (detailParts.isNotEmpty()) {
                            Text(detailParts.joinToString(" · "), style = MaterialTheme.typography.labelSmall, color = ext.mutedText)
                        }
                        Text(
                            text = if (runtimeStatus.offloadDisabledForDsp) {
                                stringResource(R.string.dsp_offload_disabled_note)
                            } else {
                                stringResource(R.string.dsp_offload_permitted_note)
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = ext.mutedText
                        )
                        runtimeStatus.errorNote?.let { note ->
                            Text(note, style = MaterialTheme.typography.bodySmall, color = TodFilesColors.WarningAmber)
                        }
                    }
                }

                // Built-in Presets
                Text(stringResource(R.string.dsp_presets_label), style = MaterialTheme.typography.labelMedium, color = ext.mutedText)
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.horizontalScroll(rememberScrollState())
                ) {
                    if (scope == AudioDspScope.MUSIC) {
                        MusicAudioPresetId.entries.filter { it != MusicAudioPresetId.CUSTOM }.forEach { pid ->
                            FilterChip(
                                selected = draft.presetId == pid.key,
                                onClick = {
                                    if (efficiencyMode != MediaEfficiencyMode.CUSTOM) {
                                        onChangeEfficiencyMode(MediaEfficiencyMode.CUSTOM)
                                    }
                                    commit(DspPresets.musicPreset(pid, enabled = true))
                                },
                                label = { Text(musicPresetLabel(pid), maxLines = 1) }
                            )
                        }
                    } else {
                        VideoAudioPresetId.entries.filter { it != VideoAudioPresetId.CUSTOM }.forEach { pid ->
                            FilterChip(
                                selected = draft.presetId == pid.key,
                                onClick = {
                                    if (efficiencyMode != MediaEfficiencyMode.CUSTOM) {
                                        onChangeEfficiencyMode(MediaEfficiencyMode.CUSTOM)
                                    }
                                    commit(DspPresets.videoAudioPreset(pid, enabled = true))
                                },
                                label = { Text(videoAudioPresetLabel(pid), maxLines = 1) }
                            )
                        }
                    }
                }

                // Custom presets CRUD
                if (customPresets.isNotEmpty() || true) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            stringResource(R.string.dsp_custom_presets_label),
                            style = MaterialTheme.typography.labelMedium,
                            color = ext.mutedText,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(
                            onClick = {
                                presetNameInput = ""
                                showSaveDialog = true
                            },
                            modifier = Modifier.testTag("dsp_save_preset_button")
                        ) {
                            Icon(Icons.Filled.Save, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(stringResource(R.string.action_save))
                        }
                    }
                    if (customPresets.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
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
                                            commit(preset.profile.copy(enabled = true, presetId = preset.id))
                                        },
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text(
                                            preset.name,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                    }
                                    IconButton(onClick = {
                                        presetNameInput = preset.name
                                        renameTarget = preset
                                    }) {
                                        Icon(Icons.Filled.Edit, contentDescription = stringResource(R.string.action_rename), modifier = Modifier.size(18.dp))
                                    }
                                    IconButton(onClick = { onDeleteCustomPreset(preset.id) }) {
                                        Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.action_delete), modifier = Modifier.size(18.dp))
                                    }
                                }
                            }
                        }
                    }
                }

                // Frequency-response curve
                EqualizerResponseCurve(
                    gainsDb = displayBands.map { it.effectiveGainDb },
                    minDb = displayBands.firstOrNull()?.minDb ?: DspPresets.MIN_BAND_DB,
                    maxDb = displayBands.firstOrNull()?.maxDb ?: DspPresets.MAX_BAND_DB,
                    accentColor = accentColor,
                    borderColor = ext.border,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(74.dp)
                )

                // Multiband Equalizer Sliders (scrolls cleanly on narrow screens; single-line freq labels)
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(vertical = 4.dp)
                ) {
                    val refBands = DspPresets.REF_FREQUENCIES_HZ
                    displayBands.forEachIndexed { idx, band ->
                        val editableRefIdx = if (displayBands.size == refBands.size) {
                            idx
                        } else {
                            // Map real fallback Equalizer center freq to nearest reference band slot.
                            refBands.indices.minByOrNull { abs(refBands[it] - band.centerFreqHz) } ?: 0
                        }
                        val bandValue = draft.bandGainsDb.getOrElse(editableRefIdx) { 0f }
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.width(54.dp)
                        ) {
                            Text(
                                text = String.format(java.util.Locale.ROOT, "%+.0f", bandValue),
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                color = if (abs(bandValue) >= 0.5f) accentColor else ext.mutedText,
                                maxLines = 1
                            )
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.height(112.dp).width(44.dp)
                            ) {
                                Slider(
                                    value = bandValue,
                                    valueRange = DspPresets.MIN_BAND_DB..DspPresets.MAX_BAND_DB,
                                    onValueChange = { v ->
                                        val list = draft.bandGainsDb.toMutableList()
                                        while (list.size < refBands.size) list.add(0f)
                                        list[editableRefIdx] = v
                                        updateLive(draft.copy(presetId = "CUSTOM", bandGainsDb = list))
                                    },
                                    onValueChangeFinished = { commit(draft) },
                                    colors = SliderDefaults.colors(
                                        thumbColor = accentColor,
                                        activeTrackColor = accentColor,
                                        inactiveTrackColor = ext.border
                                    ),
                                    modifier = Modifier
                                        .width(104.dp)
                                        .graphicsLayer { rotationZ = -90f }
                                )
                            }
                            Text(
                                text = DspPresets.formatFreqLabel(band.centerFreqHz),
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                color = ext.mutedText,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }

                HorizontalDivider(thickness = 1.dp, color = ext.border)

                // Preamp
                DspSliderRow(
                    label = stringResource(R.string.dsp_preamp),
                    valueText = DspPresets.formatSignedDb(draft.preampDb),
                    value = draft.preampDb,
                    valueRange = DspPresets.MIN_PREAMP_DB..DspPresets.MAX_PREAMP_DB,
                    enabled = preampSupported,
                    accentColor = accentColor,
                    onChange = { updateLive(draft.copy(presetId = "CUSTOM", preampDb = it)) },
                    onFinished = { commit(draft) }
                )

                // Tone shelves
                DspSliderRow(
                    label = stringResource(R.string.dsp_bass_boost),
                    valueText = DspPresets.formatSignedDb(draft.bassBoostDb),
                    value = draft.bassBoostDb,
                    valueRange = 0f..9f,
                    enabled = true,
                    accentColor = accentColor,
                    onChange = { updateLive(draft.copy(presetId = "CUSTOM", bassBoostDb = it)) },
                    onFinished = { commit(draft) }
                )
                DspSliderRow(
                    label = stringResource(R.string.dsp_treble_boost),
                    valueText = DspPresets.formatSignedDb(draft.trebleBoostDb),
                    value = draft.trebleBoostDb,
                    valueRange = 0f..9f,
                    enabled = true,
                    accentColor = accentColor,
                    onChange = { updateLive(draft.copy(presetId = "CUSTOM", trebleBoostDb = it)) },
                    onFinished = { commit(draft) }
                )
                DspSliderRow(
                    label = stringResource(R.string.dsp_voice_boost),
                    valueText = DspPresets.formatSignedDb(draft.voiceBoostDb),
                    value = draft.voiceBoostDb,
                    valueRange = 0f..9f,
                    enabled = true,
                    accentColor = accentColor,
                    onChange = { updateLive(draft.copy(presetId = "CUSTOM", voiceBoostDb = it)) },
                    onFinished = { commit(draft) }
                )

                // Balance L/R
                DspSliderRow(
                    label = stringResource(R.string.dsp_balance),
                    valueText = if (balanceSupported) DspPresets.formatBalance(draft.balance) else stringResource(R.string.dsp_not_supported),
                    value = draft.balance,
                    valueRange = -1f..1f,
                    enabled = balanceSupported,
                    accentColor = accentColor,
                    onChange = { updateLive(draft.copy(presetId = "CUSTOM", balance = it)) },
                    onFinished = { commit(draft) }
                )

                HorizontalDivider(thickness = 1.dp, color = ext.border)

                // Dynamics & Protection Toggles
                DspToggleRow(
                    title = stringResource(R.string.dsp_limiter),
                    subtitle = if (limiterSupported) {
                        stringResource(R.string.dsp_limiter_sub)
                    } else {
                        stringResource(R.string.dsp_not_supported_fallback)
                    },
                    checked = draft.limiterEnabled,
                    enabled = limiterSupported,
                    onCheckedChange = { commit(draft.copy(limiterEnabled = it)) }
                )
                DspToggleRow(
                    title = stringResource(R.string.dsp_normalization),
                    subtitle = if (mbcSupported) {
                        stringResource(R.string.dsp_normalization_sub)
                    } else {
                        stringResource(R.string.dsp_not_supported_fallback)
                    },
                    checked = draft.normalizationEnabled,
                    enabled = mbcSupported,
                    onCheckedChange = { commit(draft.copy(normalizationEnabled = it)) }
                )
                DspToggleRow(
                    title = stringResource(R.string.dsp_night_mode),
                    subtitle = if (mbcSupported) {
                        stringResource(R.string.dsp_night_mode_sub)
                    } else {
                        stringResource(R.string.dsp_not_supported_fallback)
                    },
                    checked = draft.nightModeCompression,
                    enabled = mbcSupported,
                    onCheckedChange = { commit(draft.copy(nightModeCompression = it)) }
                )

                if (engineIsFallback) {
                    Text(
                        text = stringResource(R.string.dsp_fallback_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = TodFilesColors.WarningAmber
                    )
                }

                // Optional System Audio Effects Panel
                OutlinedButton(
                    onClick = {
                        val launched = AudioEffectsController.launchSystemAudioEffectsPanel(
                            context = context,
                            audioSessionId = audioSessionId,
                            isVideo = scope == AudioDspScope.VIDEO
                        )
                        if (!launched) {
                            onNotify(resources.getString(R.string.dsp_system_panel_unavailable))
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Filled.Tune, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.dsp_system_panel))
                }
                Text(
                    text = stringResource(R.string.dsp_system_panel_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = ext.mutedText
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_close))
            }
        }
    )

    if (showSaveDialog) {
        AlertDialog(
            onDismissRequest = { showSaveDialog = false },
            shape = TodFilesRadius.OneUiCard,
            title = { Text(stringResource(R.string.dsp_save_preset_title)) },
            text = {
                OutlinedTextField(
                    value = presetNameInput,
                    onValueChange = { presetNameInput = it.take(40) },
                    singleLine = true,
                    label = { Text(stringResource(R.string.dsp_preset_name_hint)) },
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(
                    enabled = presetNameInput.trim().isNotEmpty(),
                    onClick = {
                        onSaveCustomPreset(presetNameInput.trim(), draft)
                        showSaveDialog = false
                    }
                ) { Text(stringResource(R.string.action_save)) }
            },
            dismissButton = {
                TextButton(onClick = { showSaveDialog = false }) { Text(stringResource(R.string.action_cancel)) }
            }
        )
    }

    renameTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            shape = TodFilesRadius.OneUiCard,
            title = { Text(stringResource(R.string.action_rename)) },
            text = {
                OutlinedTextField(
                    value = presetNameInput,
                    onValueChange = { presetNameInput = it.take(40) },
                    singleLine = true,
                    label = { Text(stringResource(R.string.dsp_preset_name_hint)) },
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(
                    enabled = presetNameInput.trim().isNotEmpty(),
                    onClick = {
                        onRenameCustomPreset(target.id, presetNameInput.trim())
                        renameTarget = null
                    }
                ) { Text(stringResource(R.string.action_save)) }
            },
            dismissButton = {
                TextButton(onClick = { renameTarget = null }) { Text(stringResource(R.string.action_cancel)) }
            }
        )
    }
}

@Composable
private fun EqualizerResponseCurve(
    gainsDb: List<Float>,
    minDb: Float,
    maxDb: Float,
    accentColor: Color,
    borderColor: Color,
    modifier: Modifier = Modifier
) {
    val span = (maxDb - minDb).coerceAtLeast(1f)
    Canvas(
        modifier = modifier
            .background(Color.Transparent)
            .border(1.dp, borderColor, RoundedCornerShape(10.dp))
    ) {
        val w = size.width
        val h = size.height
        val padX = 12.dp.toPx()
        val padY = 10.dp.toPx()
        val usableW = (w - padX * 2f).coerceAtLeast(1f)
        val usableH = (h - padY * 2f).coerceAtLeast(1f)
        val midY = padY + usableH * ((maxDb - 0f) / span).coerceIn(0f, 1f)

        drawLine(
            color = borderColor,
            start = Offset(padX, midY),
            end = Offset(w - padX, midY),
            strokeWidth = 1.dp.toPx()
        )
        if (gainsDb.isEmpty()) return@Canvas

        val pts = gainsDb.mapIndexed { i, db ->
            val x = if (gainsDb.size == 1) w / 2f else padX + usableW * (i.toFloat() / gainsDb.lastIndex.toFloat())
            val y = padY + usableH * ((maxDb - db.coerceIn(minDb, maxDb)) / span)
            Offset(x, y)
        }
        val path = Path().apply {
            moveTo(pts.first().x, pts.first().y)
            for (i in 1 until pts.size) {
                val prev = pts[i - 1]
                val curr = pts[i]
                val cx = (prev.x + curr.x) / 2f
                cubicTo(cx, prev.y, cx, curr.y, curr.x, curr.y)
            }
        }
        drawPath(path = path, color = accentColor, style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round))
        pts.forEach { pt ->
            drawCircle(color = accentColor, radius = 3.dp.toPx(), center = pt)
        }
    }
}

@Composable
private fun DspSliderRow(
    label: String,
    valueText: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    enabled: Boolean,
    accentColor: Color,
    onChange: (Float) -> Unit,
    onFinished: () -> Unit
) {
    val ext = LocalTodFilesColors.current
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.bodySmall, color = if (enabled) MaterialTheme.colorScheme.onSurface else ext.mutedText)
            Text(valueText, style = MaterialTheme.typography.labelSmall, color = if (enabled) accentColor else ext.mutedText)
        }
        Slider(
            value = value.coerceIn(valueRange.start, valueRange.endInclusive),
            valueRange = valueRange,
            enabled = enabled,
            onValueChange = onChange,
            onValueChangeFinished = onFinished,
            colors = SliderDefaults.colors(
                thumbColor = accentColor,
                activeTrackColor = accentColor,
                inactiveTrackColor = ext.border
            )
        )
    }
}

@Composable
private fun DspToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val ext = LocalTodFilesColors.current
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, color = if (enabled) MaterialTheme.colorScheme.onSurface else ext.mutedText)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = ext.mutedText)
        }
        Switch(checked = checked, enabled = enabled, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun musicPresetLabel(id: MusicAudioPresetId): String = when (id) {
    MusicAudioPresetId.FLAT -> stringResource(R.string.preset_flat)
    MusicAudioPresetId.BASS -> stringResource(R.string.preset_bass)
    MusicAudioPresetId.TREBLE -> stringResource(R.string.preset_treble)
    MusicAudioPresetId.ROCK -> stringResource(R.string.preset_rock)
    MusicAudioPresetId.POP -> stringResource(R.string.preset_pop)
    MusicAudioPresetId.JAZZ -> stringResource(R.string.preset_jazz)
    MusicAudioPresetId.CLASSICAL -> stringResource(R.string.preset_classical)
    MusicAudioPresetId.ELECTRONIC -> stringResource(R.string.preset_electronic)
    MusicAudioPresetId.ACOUSTIC -> stringResource(R.string.preset_acoustic)
    MusicAudioPresetId.VOCAL -> stringResource(R.string.preset_vocal)
    MusicAudioPresetId.CUSTOM -> stringResource(R.string.preset_custom)
}

@Composable
private fun videoAudioPresetLabel(id: VideoAudioPresetId): String = when (id) {
    VideoAudioPresetId.ORIGINAL -> stringResource(R.string.preset_original)
    VideoAudioPresetId.CINEMA -> stringResource(R.string.preset_cinema)
    VideoAudioPresetId.DIALOGUE -> stringResource(R.string.preset_dialogue)
    VideoAudioPresetId.ACTION -> stringResource(R.string.preset_action)
    VideoAudioPresetId.MUSIC -> stringResource(R.string.preset_music)
    VideoAudioPresetId.NIGHT -> stringResource(R.string.preset_night)
    VideoAudioPresetId.CUSTOM -> stringResource(R.string.preset_custom)
}

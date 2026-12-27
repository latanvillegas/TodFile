package com.example.ui.components

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.fs.VideoAspectMode
import com.example.data.FileAssociationKey
import com.example.data.FileOpenMode
import com.example.data.ReaderTheme
import com.example.data.UserPrefs
import com.example.ui.theme.LocalTodFilesColors
import com.example.ui.theme.TodFilesRadius

/**
 * P10 — Per-category file associations (internal viewer vs external app vs always ask)
 * plus direct shortcut to Android's system default app settings.
 */
@Composable
fun FileAssociationsDialog(
    associations: Map<String, FileOpenMode>,
    onChange: (FileAssociationKey, FileOpenMode) -> Unit,
    onResetAll: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val ext = LocalTodFilesColors.current
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = TodFilesRadius.OneUiCard,
        title = { Text(stringResource(R.string.settings_file_associations)) },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState())
            ) {
                Text(
                    text = stringResource(R.string.assoc_system_defaults_title),
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold)
                )
                Text(
                    text = stringResource(R.string.assoc_system_defaults_body),
                    style = MaterialTheme.typography.labelSmall,
                    color = ext.mutedText
                )
                OutlinedButton(
                    onClick = {
                        runCatching {
                            val sysIntent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                                data = Uri.fromParts("package", context.packageName, null)
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            }
                            context.startActivity(sysIntent)
                        }
                    }
                ) {
                    Text(stringResource(R.string.assoc_open_system_settings))
                }
                Spacer(Modifier.height(2.dp))
                HorizontalDivider(thickness = 1.dp, color = ext.border)
                Text(
                    text = stringResource(R.string.assoc_subtitle),
                    style = MaterialTheme.typography.labelSmall,
                    color = ext.mutedText
                )
                FileAssociationKey.entries.forEach { key ->
                    val current = associations[key.prefKey] ?: FileOpenMode.NATIVE
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = stringResource(assocLabelRes(key)),
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.horizontalScroll(rememberScrollState())
                        ) {
                            FileOpenMode.entries.forEach { mode ->
                                val modeRes = when (mode) {
                                    FileOpenMode.NATIVE -> R.string.assoc_mode_native
                                    FileOpenMode.EXTERNAL -> R.string.assoc_mode_external
                                    FileOpenMode.ASK -> R.string.assoc_mode_ask
                                }
                                FilterChip(
                                    selected = current == mode,
                                    onClick = { onChange(key, mode) },
                                    label = { Text(stringResource(modeRes)) }
                                )
                            }
                        }
                    }
                    HorizontalDivider(thickness = 1.dp, color = ext.border)
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onResetAll) { Text(stringResource(R.string.action_reset)) }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_close)) }
        }
    )
}

/**
 * P9 — Centralized Viewer & Player Defaults Dialog.
 */
@Composable
fun ViewerDefaultsDialog(
    userPrefs: UserPrefs,
    onSaveSlideshow: (intervalSec: Int, shuffle: Boolean, repeat: Boolean) -> Unit,
    onSaveVideoFit: (VideoAspectMode) -> Unit,
    onSaveReaderPrefs: (fontSizeSp: Int, lineSpacingPct: Int, marginDp: Int, theme: ReaderTheme) -> Unit,
    onSaveHexBpr: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    val ext = LocalTodFilesColors.current
    var intervalSec by remember { mutableIntStateOf(userPrefs.slideshowIntervalSec) }
    var shuffle by remember { mutableStateOf(userPrefs.slideshowShuffle) }
    var repeat by remember { mutableStateOf(userPrefs.slideshowRepeat) }
    var videoFit by remember { mutableStateOf(userPrefs.videoDefaultFitMode) }
    var readerFs by remember { mutableIntStateOf(userPrefs.readerFontSizeSp) }
    var readerTheme by remember { mutableStateOf(userPrefs.readerTheme) }
    var hexBpr by remember { mutableIntStateOf(userPrefs.hexDefaultBytesPerRow) }

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = TodFilesRadius.OneUiCard,
        title = { Text(stringResource(R.string.settings_viewer_defaults)) },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState())
            ) {
                Text(stringResource(R.string.slideshow_interval_label, intervalSec), style = MaterialTheme.typography.labelMedium)
                Slider(value = intervalSec.toFloat(), onValueChange = { intervalSec = it.toInt() }, valueRange = 2f..15f)
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.slideshow_shuffle), modifier = Modifier.weight(1f))
                    Switch(checked = shuffle, onCheckedChange = { shuffle = it })
                }
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.slideshow_repeat), modifier = Modifier.weight(1f))
                    Switch(checked = repeat, onCheckedChange = { repeat = it })
                }
                HorizontalDivider(thickness = 1.dp, color = ext.border)
                Text(stringResource(R.string.video_default_fit_label), style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                    VideoAspectMode.entries.forEach { mode ->
                        FilterChip(
                            selected = videoFit == mode,
                            onClick = { videoFit = mode },
                            label = { Text(mode.name) }
                        )
                    }
                }
                HorizontalDivider(thickness = 1.dp, color = ext.border)
                Text(stringResource(R.string.reader_font_size, readerFs), style = MaterialTheme.typography.labelMedium)
                Slider(value = readerFs.toFloat(), onValueChange = { readerFs = it.toInt() }, valueRange = 12f..30f)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                    ReaderTheme.entries.forEach { option ->
                        val label = when (option) {
                            ReaderTheme.SYSTEM -> stringResource(R.string.theme_system)
                            ReaderTheme.LIGHT -> stringResource(R.string.theme_light)
                            ReaderTheme.AMOLED -> stringResource(R.string.theme_amoled)
                            ReaderTheme.SEPIA -> stringResource(R.string.reader_theme_sepia)
                        }
                        FilterChip(selected = readerTheme == option, onClick = { readerTheme = option }, label = { Text(label) })
                    }
                }
                HorizontalDivider(thickness = 1.dp, color = ext.border)
                Text(stringResource(R.string.hex_default_bpr_label), style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(8, 16, 32).forEach { bpr ->
                        FilterChip(selected = hexBpr == bpr, onClick = { hexBpr = bpr }, label = { Text("${bpr}B") })
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onSaveSlideshow(intervalSec, shuffle, repeat)
                onSaveVideoFit(videoFit)
                onSaveReaderPrefs(readerFs, userPrefs.readerLineSpacingPct, userPrefs.readerMarginDp, readerTheme)
                onSaveHexBpr(hexBpr)
                onDismiss()
            }) { Text(stringResource(R.string.action_save)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        }
    )
}

private fun assocLabelRes(key: FileAssociationKey): Int = when (key) {
    FileAssociationKey.IMAGES -> R.string.cat_images
    FileAssociationKey.VIDEO -> R.string.cat_videos
    FileAssociationKey.AUDIO -> R.string.cat_audio
    FileAssociationKey.PDF -> R.string.assoc_cat_pdf
    FileAssociationKey.EPUB -> R.string.assoc_cat_epub
    FileAssociationKey.TEXT -> R.string.assoc_cat_text
    FileAssociationKey.ARCHIVES -> R.string.cat_archives
    FileAssociationKey.OFFICE -> R.string.assoc_cat_office
}

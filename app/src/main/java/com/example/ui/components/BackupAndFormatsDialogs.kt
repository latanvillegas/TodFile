package com.example.ui.components

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.fs.ArchiveFormat
import com.example.data.BackupExportOptions
import com.example.data.BackupImportMode
import com.example.data.BackupImportResult
import com.example.data.PreferencesBackupManager
import com.example.data.PreferencesImportPreview
import com.example.data.PrefsResetCategory
import com.example.data.UserPrefs
import com.example.ui.theme.LocalTodFilesColors
import com.example.ui.theme.TodFilesColors
import com.example.ui.theme.TodFilesRadius
import kotlinx.coroutines.launch

/**
 * P5 — Local versioned JSON backup, validation preview, merge/replace import, and selective reset.
 * Explicitly excludes persistent SAF URI grants, passwords, tokens, and temp/cache files.
 */
@Composable
fun PreferencesBackupDialog(
    userPrefs: UserPrefs,
    onApplySnapshot: (UserPrefs) -> Unit,
    onResetCategory: (PrefsResetCategory) -> Unit,
    onNotify: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val ext = LocalTodFilesColors.current
    val scope = rememberCoroutineScope()

    var includeBookmarks by remember { mutableStateOf(true) }
    var includeHistory by remember { mutableStateOf(false) }
    var includePlaylists by remember { mutableStateOf(false) }
    var pendingPreview by remember { mutableStateOf<PreferencesImportPreview?>(null) }
    var importError by remember { mutableStateOf<String?>(null) }
    var confirmReset by remember { mutableStateOf<PrefsResetCategory?>(null) }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val json = PreferencesBackupManager.exportToJson(
                    userPrefs,
                    BackupExportOptions(includeHistory, includeBookmarks, includePlaylists)
                )
                PreferencesBackupManager.writeBackupToUri(context, uri, json)
                    .onSuccess { onNotify(resources.getString(R.string.backup_export_done)) }
                    .onFailure { onNotify(resources.getString(R.string.backup_export_error)) }
            }
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                when (val res = PreferencesBackupManager.readAndValidateBackup(context, uri)) {
                    is BackupImportResult.Valid -> {
                        importError = null
                        pendingPreview = res.preview
                    }
                    is BackupImportResult.Invalid -> {
                        pendingPreview = null
                        importError = res.reason
                    }
                }
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = TodFilesRadius.OneUiCard,
        title = { Text(stringResource(R.string.settings_backup_title)) },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 460.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                Text(
                    text = stringResource(R.string.backup_security_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = ext.mutedText
                )

                Text(
                    text = stringResource(R.string.backup_export_section),
                    style = MaterialTheme.typography.titleSmall,
                    color = TodFilesColors.SettingsTeal
                )
                Text(stringResource(R.string.backup_scope_note), style = MaterialTheme.typography.bodySmall,
                    color = ext.mutedText)
                BackupToggleRow(stringResource(R.string.drawer_tab_bookmarks), includeBookmarks) { includeBookmarks = it }
                BackupToggleRow(stringResource(R.string.drawer_tab_history), includeHistory) { includeHistory = it }
                BackupToggleRow(stringResource(R.string.playlist_title), includePlaylists) { includePlaylists = it }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = true,
                        onClick = { exportLauncher.launch("todfiles_preferences_v2.json") },
                        label = { Text(stringResource(R.string.backup_export_action)) }
                    )
                    FilterChip(
                        selected = false,
                        onClick = { importLauncher.launch(arrayOf("application/json", "text/plain")) },
                        label = { Text(stringResource(R.string.backup_import_action)) }
                    )
                }

                importError?.let { err ->
                    Text(
                        text = err,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }

                pendingPreview?.let { preview ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        tonalElevation = 0.dp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, ext.border, RoundedCornerShape(12.dp))
                    ) {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.padding(12.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.backup_preview_title, preview.schemaVersion),
                                style = MaterialTheme.typography.titleSmall
                            )
                            val cats = buildList {
                                if (preview.hasAppearance) add(stringResource(R.string.settings_appearance))
                                if (preview.hasBrowsing) add(stringResource(R.string.settings_browsing))
                                if (preview.hasHomeCustomization) add(stringResource(R.string.home_customize_title))
                                if (preview.hasViewerDefaults) add(stringResource(R.string.settings_viewer_defaults))
                                if (preview.hasMediaSettings) add(stringResource(R.string.settings_media_dsp_title))
                                if (preview.hasAssociations) add(stringResource(R.string.settings_file_associations))
                                if (preview.bookmarksCount > 0) add("${stringResource(R.string.drawer_tab_bookmarks)} (${preview.bookmarksCount})")
                                if (preview.historyCount > 0) add("${stringResource(R.string.drawer_tab_history)} (${preview.historyCount})")
                                if (preview.playlistsCount > 0) add("${stringResource(R.string.playlist_title)} (${preview.playlistsCount})")
                            }
                            Text(
                                text = cats.joinToString(" · ").ifEmpty { stringResource(R.string.backup_empty_preview) },
                                style = MaterialTheme.typography.bodySmall,
                                color = ext.mutedText
                            )
                            if (preview.unknownKeysCount > 0) {
                                Text(
                                    text = stringResource(R.string.backup_unknown_keys, preview.unknownKeysCount),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TodFilesColors.WarningAmber
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
                                TextButton(
                                    onClick = {
                                        PreferencesBackupManager.applyImport(userPrefs, preview.rawJson, BackupImportMode.MERGE)
                                            .onSuccess {
                                                onApplySnapshot(it)
                                                pendingPreview = null
                                                onNotify(resources.getString(R.string.backup_import_done))
                                            }
                                            .onFailure { onNotify(resources.getString(R.string.backup_import_error)) }
                                    }
                                ) {
                                    Text(stringResource(R.string.backup_mode_merge))
                                }
                                TextButton(
                                    onClick = {
                                        PreferencesBackupManager.applyImport(userPrefs, preview.rawJson, BackupImportMode.REPLACE)
                                            .onSuccess {
                                                onApplySnapshot(it)
                                                pendingPreview = null
                                                onNotify(resources.getString(R.string.backup_import_done))
                                            }
                                            .onFailure { onNotify(resources.getString(R.string.backup_import_error)) }
                                    }
                                ) {
                                    Text(stringResource(R.string.backup_mode_replace))
                                }
                            }
                        }
                    }
                }

                HorizontalDivider(thickness = 1.dp, color = ext.border, modifier = Modifier.padding(vertical = 4.dp))
                Text(
                    text = stringResource(R.string.backup_reset_section),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.error
                )
                Text(
                    text = stringResource(R.string.backup_reset_safe_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = ext.mutedText
                )
                val resetOptions = listOf(
                    PrefsResetCategory.APPEARANCE to R.string.settings_appearance,
                    PrefsResetCategory.BROWSING to R.string.settings_browsing,
                    PrefsResetCategory.HOME_SCREEN to R.string.home_customize_title,
                    PrefsResetCategory.VIEWER_DEFAULTS to R.string.settings_viewer_defaults,
                    PrefsResetCategory.MEDIA_AND_DSP to R.string.settings_media_dsp_title,
                    PrefsResetCategory.FILE_ASSOCIATIONS to R.string.settings_file_associations,
                    PrefsResetCategory.HISTORY_AND_RECENTS to R.string.drawer_tab_history,
                    PrefsResetCategory.ALL_PREFERENCES to R.string.backup_reset_all
                )
                resetOptions.forEach { (cat, labelRes) ->
                    TextButton(
                        onClick = { confirmReset = cat },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = stringResource(labelRes),
                            color = if (cat == PrefsResetCategory.ALL_PREFERENCES) MaterialTheme.colorScheme.error
                            else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_close)) }
        }
    )

    confirmReset?.let { target ->
        AlertDialog(
            onDismissRequest = { confirmReset = null },
            shape = TodFilesRadius.OneUiCard,
            title = { Text(stringResource(R.string.action_reset)) },
            text = { Text(stringResource(R.string.backup_reset_safe_note)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        onResetCategory(target)
                        confirmReset = null
                        onNotify(resources.getString(R.string.backup_reset_done))
                    }
                ) {
                    Text(stringResource(R.string.action_reset), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmReset = null }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }
}

@Composable
private fun BackupToggleRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Checkbox(checked = checked, onCheckedChange = onChange)
        Spacer(Modifier.width(4.dp))
        Text(label, style = MaterialTheme.typography.bodyMedium)
    }
}

private enum class SupportLevel { FULL, PARTIAL, NONE }

private data class FormatCapabilityRow(
    val title: String,
    val extensions: String,
    val level: SupportLevel,
    val details: String
)

/**
 * P6 — Centralized supported formats & real engine capabilities catalog.
 * Archive rows are generated directly from [ArchiveFormat.entries] to prevent drift.
 */
@Composable
fun SupportedFormatsDialog(
    onDismiss: () -> Unit
) {
    val ext = LocalTodFilesColors.current
    val archiveRows = remember {
        ArchiveFormat.entries
            .filter { it != ArchiveFormat.UNKNOWN }
            .map { fmt ->
                val caps = buildList {
                    if (fmt.canList) add("List")
                    if (fmt.canExtract) add("Extract")
                    if (fmt.canCreate) add("Create")
                    if (fmt.supportsEncryption) add("Password")
                }.joinToString(" · ")
                val note = when (fmt) {
                    ArchiveFormat.RAR -> "RAR4/RAR5/v7 via Junrar 8.1.2 (UnRAR License, read-only)"
                    ArchiveFormat.SEVEN_ZIP -> "Commons Compress 1.28.0 (Apache-2.0)"
                    ArchiveFormat.BZIP2, ArchiveFormat.XZ, ArchiveFormat.TAR_BZ2, ArchiveFormat.TAR_XZ ->
                        "Commons Compress + XZ for Java 1.13 (0BSD)"
                    ArchiveFormat.ZIP -> "Built-in java.util.zip (no ZIP encryption)"
                    else -> "Built-in Java stream engine"
                }
                FormatCapabilityRow(
                    title = fmt.displayLabel,
                    extensions = caps.ifEmpty { "Detect only" },
                    level = if (fmt.canExtract) SupportLevel.FULL else SupportLevel.PARTIAL,
                    details = note
                )
            }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = TodFilesRadius.OneUiCard,
        title = { Text(stringResource(R.string.settings_formats_title)) },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 460.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                FormatGroup(
                    heading = stringResource(R.string.cat_images),
                    rows = listOf(
                        FormatCapabilityRow(
                            "JPEG / PNG / WebP / GIF / BMP / HEIC",
                            "View · Zoom · Temp Rotate · Slideshow",
                            SupportLevel.FULL,
                            "Region decoder for large photos; HEIC depends on Android codec."
                        )
                    )
                )
                FormatGroup(
                    heading = stringResource(R.string.cat_audio),
                    rows = listOf(
                        FormatCapabilityRow(
                            "MP3",
                            "Play · Queue · ID3v2.3/2.4 Edit",
                            SupportLevel.FULL,
                            "Atomic MP3 tag writer rejects unsupported v2.2/unsync/extended headers."
                        ),
                        FormatCapabilityRow(
                            "FLAC / M4A / OGG / WAV / M3U / M3U8",
                            "Play · Queue · Read-only metadata",
                            SupportLevel.PARTIAL,
                            "Local playlists only; remote URLs & HLS (#EXT-X-*) rejected."
                        )
                    )
                )
                FormatGroup(
                    heading = stringResource(R.string.cat_videos),
                    rows = listOf(
                        FormatCapabilityRow(
                            "MP4 / MKV / WebM / AVI / MOV",
                            "Play · PiP · Speed · Subtitles",
                            SupportLevel.PARTIAL,
                            "Media3 ExoPlayer; codecs depend on device hardware/software decoders."
                        )
                    )
                )
                FormatGroup(
                    heading = stringResource(R.string.cat_documents),
                    rows = listOf(
                        FormatCapabilityRow(
                            "PDF",
                            "View · Thumbnails · Bookmarks · Search (API 35+)",
                            SupportLevel.PARTIAL,
                            "In-document text search requires Android 15 (API 35+); no editing."
                        ),
                        FormatCapabilityRow(
                            "EPUB (DRM-free)",
                            "Sandboxed Reader · TOC · Bookmarks",
                            SupportLevel.FULL,
                            "Isolated offline WebView (JS & network disabled). DRM books blocked."
                        ),
                        FormatCapabilityRow(
                            "DOCX / PPTX / XLSX",
                            "Plain-text preview only",
                            SupportLevel.PARTIAL,
                            "Read-only text extraction; layout, formulas & embeds not rendered."
                        )
                    )
                )
                FormatGroup(
                    heading = stringResource(R.string.cat_archives),
                    rows = archiveRows
                )
                FormatGroup(
                    heading = stringResource(R.string.cat_apps),
                    rows = listOf(
                        FormatCapabilityRow(
                            "APK / APKS / XAPK / APKM / AAB",
                            "Inspect · Install (APK/Splits)",
                            SupportLevel.PARTIAL,
                            "AAB inspected as info only; installation handled by system installer."
                        )
                    )
                )
                FormatGroup(
                    heading = stringResource(R.string.group_text),
                    rows = listOf(
                        FormatCapabilityRow(
                            "TXT / JSON / XML / CSV / Logs / Code",
                            "View · Edit (<= 2 MB) · Large Preview",
                            SupportLevel.FULL,
                            "Encoding & EOL controls, Find/Replace, atomic save."
                        ),
                        FormatCapabilityRow(
                            "Binary / Hex / Checksums / Compare",
                            "Read-only Hex · SHA-256/512 · Diff",
                            SupportLevel.FULL,
                            "Never modifies files in compare or hex modes."
                        )
                    )
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_close)) }
        }
    )
}

@Composable
private fun FormatGroup(heading: String, rows: List<FormatCapabilityRow>) {
    val ext = LocalTodFilesColors.current
    Text(
        text = heading,
        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
        color = TodFilesColors.SettingsTeal,
        modifier = Modifier.padding(top = 6.dp)
    )
    rows.forEach { row ->
        val badgeColor = when (row.level) {
            SupportLevel.FULL -> TodFilesColors.SuccessGreen
            SupportLevel.PARTIAL -> TodFilesColors.WarningAmber
            SupportLevel.NONE -> MaterialTheme.colorScheme.error
        }
        val badgeLabel = when (row.level) {
            SupportLevel.FULL -> stringResource(R.string.format_support_full)
            SupportLevel.PARTIAL -> stringResource(R.string.format_support_partial)
            SupportLevel.NONE -> stringResource(R.string.format_support_none)
        }
        Surface(
            shape = RoundedCornerShape(10.dp),
            tonalElevation = 0.dp,
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, ext.border, RoundedCornerShape(10.dp))
        ) {
            Column(modifier = Modifier.padding(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = row.title,
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = badgeLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = badgeColor
                    )
                }
                Text(row.extensions, style = MaterialTheme.typography.labelSmall, color = ext.mutedText)
                Spacer(Modifier.height(2.dp))
                Text(row.details, style = MaterialTheme.typography.bodySmall, color = ext.mutedText)
            }
        }
    }
}

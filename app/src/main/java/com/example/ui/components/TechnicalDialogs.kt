package com.example.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Warning
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.fs.ChecksumAlgorithm
import com.example.core.fs.ChecksumFileEntry
import com.example.core.fs.ChecksumFileParser
import com.example.core.fs.ChecksumResult
import com.example.core.fs.ConflictAction
import com.example.core.fs.ExtendedTarCompression
import com.example.core.fs.StorageVolumeInfo
import com.example.core.fs.TarUtils
import com.example.core.fs.ZipCompressionLevel
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.LocalTodFilesColors
import com.example.ui.theme.TodFilesColors
import com.example.ui.theme.TodFilesRadius
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.io.File

enum class ArchiveOutputFormat(val label: String, val extension: String) {
    ZIP("ZIP", ".zip"),
    SEVEN_ZIP("7z", ".7z"),
    TAR("TAR", ".tar"),
    TAR_GZ("TAR.GZ", ".tar.gz"),
    TAR_BZ2("TAR.BZ2", ".tar.bz2"),
    TAR_XZ("TAR.XZ", ".tar.xz");

    fun toTarContainer(): TarUtils.OutputContainer? = when (this) {
        TAR -> TarUtils.OutputContainer.TAR
        TAR_GZ -> TarUtils.OutputContainer.TAR_GZ
        else -> null
    }

    fun toExtendedTarCompression(): ExtendedTarCompression? = when (this) {
        TAR_BZ2 -> ExtendedTarCompression.BZIP2
        TAR_XZ -> ExtendedTarCompression.XZ
        else -> null
    }
}

@Composable
fun AdvancedCompressDialog(
    initialName: String,
    initialDestinationDir: String,
    onDismiss: () -> Unit,
    onConfirm: (name: String, destDir: String, level: ZipCompressionLevel, format: ArchiveOutputFormat) -> Unit,
    volumes: List<StorageVolumeInfo> = emptyList(),
    bookmarks: List<String> = emptyList(),
    recentPaths: List<String> = emptyList(),
    onConfirmWithPassword: ((name: String, destDir: String, level: ZipCompressionLevel, format: ArchiveOutputFormat, password: CharArray?) -> Unit)? = null
) {
    var name by remember(initialName) { mutableStateOf(initialName) }
    var destDir by remember(initialDestinationDir) { mutableStateOf(initialDestinationDir) }
    var level by remember { mutableStateOf(ZipCompressionLevel.BALANCED) }
    var format by remember { mutableStateOf(ArchiveOutputFormat.ZIP) }
    var showDestPicker by remember { mutableStateOf(false) }
    var usePassword by remember { mutableStateOf(false) }
    var passwordText by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }

    DisposableEffect(Unit) {
        onDispose { passwordText = "" }
    }

    if (showDestPicker) {
        UniversalPickerDialog(
            mode = PickerMode.FOLDER,
            title = stringResource(R.string.compress_destination),
            initialPath = destDir.ifBlank { initialDestinationDir },
            volumes = volumes,
            bookmarks = bookmarks,
            recentPaths = recentPaths,
            requireWritable = true,
            onDismiss = { showDestPicker = false },
            onConfirmPaths = { chosen -> chosen.firstOrNull()?.let { destDir = it } }
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = TodFilesRadius.OneUiCard,
        title = { Text(stringResource(R.string.compress_advanced_title), style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.verticalScroll(rememberScrollState())
            ) {
                Text(
                    text = stringResource(R.string.compress_format_label),
                    style = MaterialTheme.typography.labelMedium,
                    color = LocalTodFilesColors.current.mutedText
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.horizontalScroll(rememberScrollState())
                ) {
                    ArchiveOutputFormat.entries.forEach { fmt ->
                        FilterChip(
                            selected = format == fmt,
                            onClick = {
                                format = fmt
                                if (fmt != ArchiveOutputFormat.ZIP) {
                                    usePassword = false
                                    passwordText = ""
                                }
                                val base = name
                                    .removeSuffix(".tar.bz2")
                                    .removeSuffix(".tbz2")
                                    .removeSuffix(".tar.xz")
                                    .removeSuffix(".txz")
                                    .removeSuffix(".tar.gz")
                                    .removeSuffix(".tgz")
                                    .removeSuffix(".tar")
                                    .removeSuffix(".7z")
                                    .removeSuffix(".zip")
                                    .ifBlank { "archive" }
                                name = base + fmt.extension
                            },
                            label = { Text(fmt.label) }
                        )
                    }
                }
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.compress_archive_name)) },
                    singleLine = true,
                    shape = TodFilesRadius.FluentControl,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    OutlinedTextField(
                        value = destDir,
                        onValueChange = { destDir = it },
                        label = { Text(stringResource(R.string.compress_destination)) },
                        singleLine = true,
                        shape = TodFilesRadius.FluentControl,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedButton(onClick = { showDestPicker = true }) {
                        Text(stringResource(R.string.picker_browse_button))
                    }
                }
                if (format != ArchiveOutputFormat.TAR) {
                    Text(
                        text = stringResource(R.string.compress_level_label),
                        style = MaterialTheme.typography.labelMedium,
                        color = LocalTodFilesColors.current.mutedText
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.horizontalScroll(rememberScrollState())
                    ) {
                        val items = listOf(
                            ZipCompressionLevel.STORE to R.string.compress_level_store,
                            ZipCompressionLevel.FAST to R.string.compress_level_fast,
                            ZipCompressionLevel.BALANCED to R.string.compress_level_balanced,
                            ZipCompressionLevel.MAXIMUM to R.string.compress_level_max
                        )
                        items.forEach { (opt, labelRes) ->
                            FilterChip(
                                selected = level == opt,
                                onClick = { level = opt },
                                label = { Text(stringResource(labelRes)) }
                            )
                        }
                    }
                }
                if (format == ArchiveOutputFormat.ZIP) {
                    FilterChip(
                        selected = usePassword,
                        onClick = {
                            usePassword = !usePassword
                            if (!usePassword) passwordText = ""
                        },
                        leadingIcon = { Icon(Icons.Filled.Lock, contentDescription = null, modifier = Modifier.size(16.dp)) },
                        label = { Text(stringResource(R.string.compress_zip_password_toggle)) }
                    )
                    if (usePassword) {
                        OutlinedTextField(
                            value = passwordText,
                            onValueChange = { passwordText = it },
                            label = { Text(stringResource(R.string.archive_password_label)) },
                            singleLine = true,
                            shape = TodFilesRadius.FluentControl,
                            visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                            trailingIcon = {
                                IconButton(onClick = { showPassword = !showPassword }) {
                                    Icon(
                                        imageVector = if (showPassword) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                        contentDescription = null
                                    )
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        },
        confirmButton = {
            val pwReady = !usePassword || passwordText.isNotEmpty()
            TextButton(
                onClick = {
                    if (name.isNotBlank() && destDir.isNotBlank() && pwReady) {
                        val chars = if (usePassword && passwordText.isNotEmpty()) passwordText.toCharArray() else null
                        passwordText = ""
                        if (onConfirmWithPassword != null) {
                            onConfirmWithPassword(name.trim(), destDir.trim(), level, format, chars)
                        } else {
                            chars?.fill('\u0000')
                            onConfirm(name.trim(), destDir.trim(), level, format)
                        }
                    }
                },
                enabled = name.isNotBlank() && destDir.isNotBlank() && pwReady
            ) {
                Text(stringResource(R.string.action_compress_short))
            }
        },
        dismissButton = {
            TextButton(onClick = {
                passwordText = ""
                onDismiss()
            }) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}

@Composable
fun ArchiveExtractDestinationDialog(
    defaultParentDir: String,
    subfolderName: String,
    selectedCount: Int,
    onDismiss: () -> Unit,
    onConfirm: (destinationDir: File, conflictAction: ConflictAction) -> Unit,
    volumes: List<StorageVolumeInfo> = emptyList(),
    bookmarks: List<String> = emptyList(),
    recentPaths: List<String> = emptyList()
) {
    var mode by remember { mutableStateOf(1) } // 0=here, 1=subfolder, 2=custom
    var customPath by remember(defaultParentDir) { mutableStateOf(defaultParentDir) }
    var conflictAction by remember { mutableStateOf(ConflictAction.KEEP_BOTH) }
    var showDestPicker by remember { mutableStateOf(false) }

    if (showDestPicker) {
        UniversalPickerDialog(
            mode = PickerMode.FOLDER,
            title = stringResource(R.string.compress_destination),
            initialPath = customPath.ifBlank { defaultParentDir },
            volumes = volumes,
            bookmarks = bookmarks,
            recentPaths = recentPaths,
            requireWritable = true,
            onDismiss = { showDestPicker = false },
            onConfirmPaths = { chosen ->
                chosen.firstOrNull()?.let {
                    customPath = it
                    mode = 2
                }
            }
        )
    }

    val resolvedDir = when (mode) {
        0 -> File(defaultParentDir)
        1 -> File(defaultParentDir, subfolderName)
        else -> File(customPath.trim().ifBlank { defaultParentDir })
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = TodFilesRadius.OneUiCard,
        title = {
            Text(
                text = if (selectedCount > 0) stringResource(R.string.archive_extract_selected, selectedCount)
                else stringResource(R.string.archive_extract_to_title),
                style = MaterialTheme.typography.titleLarge
            )
        },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.verticalScroll(rememberScrollState())
            ) {
                listOf(
                    0 to stringResource(R.string.action_extract_here),
                    1 to stringResource(R.string.action_extract_folder) + " ($subfolderName)",
                    2 to stringResource(R.string.archive_extract_custom)
                ).forEach { (id, label) ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { mode = id }
                            .padding(vertical = 4.dp)
                    ) {
                        RadioButton(selected = mode == id, onClick = null)
                        Spacer(Modifier.width(8.dp))
                        Text(label, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                if (mode == 2) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        OutlinedTextField(
                            value = customPath,
                            onValueChange = { customPath = it },
                            label = { Text(stringResource(R.string.compress_destination)) },
                            singleLine = true,
                            shape = TodFilesRadius.FluentControl,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedButton(onClick = { showDestPicker = true }) {
                            Text(stringResource(R.string.picker_browse_button))
                        }
                    }
                }
                HorizontalDivider(thickness = 1.dp, color = LocalTodFilesColors.current.border)
                Text(
                    text = stringResource(R.string.archive_conflict_policy),
                    style = MaterialTheme.typography.labelMedium,
                    color = LocalTodFilesColors.current.mutedText
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.horizontalScroll(rememberScrollState())
                ) {
                    listOf(
                        ConflictAction.KEEP_BOTH to R.string.conflict_keep_both,
                        ConflictAction.OVERWRITE to R.string.conflict_overwrite,
                        ConflictAction.SKIP to R.string.conflict_skip
                    ).forEach { (act, res) ->
                        FilterChip(
                            selected = conflictAction == act,
                            onClick = { conflictAction = act },
                            label = { Text(stringResource(res)) }
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(resolvedDir, conflictAction) }) {
                Text(stringResource(R.string.action_ok))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}

@Composable
fun ChecksumsDialog(
    file: File,
    onCompute: suspend (File, List<ChecksumAlgorithm>, (Long, Long) -> Unit) -> Result<List<ChecksumResult>>,
    onParseChecksumFile: suspend (File) -> Result<List<ChecksumFileEntry>>,
    onNotify: (String) -> Unit,
    onDismiss: () -> Unit,
    volumes: List<StorageVolumeInfo> = emptyList(),
    bookmarks: List<String> = emptyList(),
    recentPaths: List<String> = emptyList()
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val ext = LocalTodFilesColors.current
    val scope = rememberCoroutineScope()

    var selectedAlgs by remember { mutableStateOf(setOf(ChecksumAlgorithm.SHA256)) }
    var results by remember { mutableStateOf<List<ChecksumResult>>(emptyList()) }
    var isRunning by remember { mutableStateOf(false) }
    var progress by remember { mutableFloatStateOf(0f) }
    var activeJob by remember { mutableStateOf<Job?>(null) }
    var compareInput by remember { mutableStateOf("") }
    var checksumFilePath by remember { mutableStateOf("") }
    var loadedChecksumMsg by remember { mutableStateOf<String?>(null) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var showChecksumPicker by remember { mutableStateOf(false) }

    if (showChecksumPicker) {
        UniversalPickerDialog(
            mode = PickerMode.SINGLE_FILE,
            title = stringResource(R.string.checksum_load_file_hint),
            initialPath = file.parentFile?.absolutePath ?: file.absolutePath,
            volumes = volumes,
            bookmarks = bookmarks,
            recentPaths = recentPaths,
            allowedExtensions = setOf("sha256", "sha512", "md5", "sha1", "txt"),
            onDismiss = { showChecksumPicker = false },
            onConfirmPaths = { chosen ->
                chosen.firstOrNull()?.let { picked ->
                    checksumFilePath = picked
                    scope.launch {
                        onParseChecksumFile(File(picked))
                            .onSuccess { entries ->
                                val match = entries.firstOrNull {
                                    it.relativeName.substringAfterLast('/') == file.name
                                } ?: entries.firstOrNull()
                                if (match != null) {
                                    compareInput = match.expectedHex
                                    loadedChecksumMsg = "${match.relativeName} (${match.expectedHex.take(12)}…)"
                                } else {
                                    loadedChecksumMsg = resources.getString(R.string.checksum_file_empty)
                                }
                            }
                            .onFailure { loadedChecksumMsg = it.message }
                    }
                }
            }
        )
    }

    DisposableEffect(Unit) {
        onDispose { activeJob?.cancel() }
    }

    val copiedMsg = stringResource(R.string.checksum_copied)

    AlertDialog(
        onDismissRequest = {
            activeJob?.cancel()
            onDismiss()
        },
        shape = TodFilesRadius.OneUiCard,
        title = {
            Column {
                Text(stringResource(R.string.checksum_title), style = MaterialTheme.typography.titleLarge)
                Text(file.name, style = MaterialTheme.typography.labelSmall, color = ext.mutedText, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .heightIn(max = 460.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.horizontalScroll(rememberScrollState())
                ) {
                    ChecksumAlgorithm.entries.forEach { alg ->
                        val active = alg in selectedAlgs
                        FilterChip(
                            selected = active,
                            onClick = {
                                if (!isRunning) {
                                    selectedAlgs = if (active && selectedAlgs.size > 1) {
                                        selectedAlgs - alg
                                    } else {
                                        selectedAlgs + alg
                                    }
                                }
                            },
                            label = { Text(alg.displayName) }
                        )
                    }
                }

                if (selectedAlgs.any { it.isLegacy }) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .border(1.dp, TodFilesColors.FolderAmber.copy(alpha = 0.5f), RoundedCornerShape(10.dp))
                            .padding(8.dp)
                    ) {
                        Icon(Icons.Filled.Warning, contentDescription = null, tint = TodFilesColors.FolderAmber, modifier = Modifier.size(16.dp))
                        Text(
                            text = stringResource(R.string.checksum_legacy_warning),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }

                if (isRunning) {
                    LinearProgressIndicator(progress = { progress.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                    OutlinedButton(
                        onClick = { activeJob?.cancel(); isRunning = false },
                        shape = TodFilesRadius.Pill,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(stringResource(R.string.action_cancel))
                    }
                } else {
                    OutlinedButton(
                        onClick = {
                            errorMsg = null
                            isRunning = true
                            progress = 0f
                            val list = selectedAlgs.toList()
                            activeJob = scope.launch {
                                onCompute(file, list) { done, total ->
                                    if (total > 0L) progress = done.toFloat() / total.toFloat()
                                }.onSuccess {
                                    results = it
                                }.onFailure {
                                    errorMsg = it.message ?: "Error"
                                }
                                isRunning = false
                            }
                        },
                        shape = TodFilesRadius.Pill,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(stringResource(R.string.checksum_calculate))
                    }
                }

                errorMsg?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }

                results.forEach { res ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .border(1.dp, ext.border, RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.surface)
                            .padding(10.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = res.algorithm.displayName + if (res.algorithm.isLegacy) " (${stringResource(R.string.checksum_legacy_tag)})" else "",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = if (res.algorithm.isLegacy) TodFilesColors.FolderAmber else TodFilesColors.SettingsTeal,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(
                                onClick = {
                                    copyToClipboard(context, res.algorithm.displayName, res.hexValue)
                                    onNotify(copiedMsg)
                                }
                            ) {
                                Icon(Icons.Filled.ContentCopy, contentDescription = stringResource(R.string.action_copy), modifier = Modifier.size(18.dp))
                            }
                            IconButton(
                                onClick = {
                                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                        type = "text/plain"
                                        putExtra(Intent.EXTRA_TEXT, "${file.name}\n${res.algorithm.displayName}: ${res.hexValue}")
                                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    }
                                    runCatching { context.startActivity(Intent.createChooser(shareIntent, res.algorithm.displayName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                                }
                            ) {
                                Icon(Icons.Filled.Share, contentDescription = stringResource(R.string.action_share), modifier = Modifier.size(18.dp))
                            }
                        }
                        Text(
                            text = res.hexValue,
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMono),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }

                HorizontalDivider(thickness = 1.dp, color = ext.border)

                OutlinedTextField(
                    value = compareInput,
                    onValueChange = { compareInput = it },
                    label = { Text(stringResource(R.string.checksum_compare_hint)) },
                    singleLine = true,
                    shape = TodFilesRadius.FluentControl,
                    modifier = Modifier.fillMaxWidth()
                )
                if (compareInput.isNotBlank() && results.isNotEmpty()) {
                    val matched = results.firstOrNull { ChecksumFileParser.constantTimeEqualsHex(it.hexValue, compareInput) }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(
                            imageVector = if (matched != null) Icons.Filled.CheckCircle else Icons.Filled.Error,
                            contentDescription = null,
                            tint = if (matched != null) TodFilesColors.ApkGreen else MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = if (matched != null) stringResource(R.string.checksum_match, matched.algorithm.displayName)
                            else stringResource(R.string.checksum_mismatch),
                            style = MaterialTheme.typography.labelMedium,
                            color = if (matched != null) TodFilesColors.ApkGreen else MaterialTheme.colorScheme.error
                        )
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(
                        value = checksumFilePath,
                        onValueChange = { checksumFilePath = it },
                        label = { Text(stringResource(R.string.checksum_load_file_hint)) },
                        singleLine = true,
                        shape = TodFilesRadius.FluentControl,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedButton(onClick = { showChecksumPicker = true }) {
                        Text(stringResource(R.string.picker_browse_button))
                    }
                    TextButton(
                        enabled = checksumFilePath.isNotBlank(),
                        onClick = {
                            scope.launch {
                                onParseChecksumFile(File(checksumFilePath.trim()))
                                    .onSuccess { entries ->
                                        val match = entries.firstOrNull {
                                            it.relativeName.substringAfterLast('/') == file.name
                                        } ?: entries.firstOrNull()
                                        if (match != null) {
                                            compareInput = match.expectedHex
                                            loadedChecksumMsg = "${match.relativeName} (${match.expectedHex.take(12)}…)"
                                        } else {
                                            loadedChecksumMsg = resources.getString(R.string.checksum_file_empty)
                                        }
                                    }
                                    .onFailure { loadedChecksumMsg = it.message }
                            }
                        }
                    ) {
                        Text(stringResource(R.string.action_ok))
                    }
                }
                loadedChecksumMsg?.let {
                    Text(it, style = MaterialTheme.typography.labelSmall, color = ext.mutedText)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { activeJob?.cancel(); onDismiss() }) {
                Text(stringResource(R.string.action_close))
            }
        }
    )
}

internal fun copyToClipboard(context: Context, label: String, value: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    cm.setPrimaryClip(ClipData.newPlainText(label, value))
}

/**
 * Secure in-memory password prompt for encrypted 7z / RAR archives.
 * Never persists, logs, or caches the password; delivers a CharArray and wipes input on dismiss/submit.
 */
@Composable
fun ArchivePasswordDialog(
    archiveName: String,
    isWrongPassword: Boolean,
    onSubmit: (CharArray) -> Unit,
    onDismiss: () -> Unit
) {
    var input by remember { mutableStateOf("") }
    var visible by remember { mutableStateOf(false) }

    DisposableEffect(Unit) {
        onDispose { input = "" }
    }

    AlertDialog(
        onDismissRequest = {
            input = ""
            onDismiss()
        },
        shape = TodFilesRadius.OneUiCard,
        icon = { Icon(Icons.Filled.Lock, contentDescription = null, tint = TodFilesColors.FolderAmber) },
        title = { Text(stringResource(R.string.archive_password_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = archiveName,
                    style = MaterialTheme.typography.labelMedium,
                    color = LocalTodFilesColors.current.mutedText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (isWrongPassword) {
                    Text(
                        text = stringResource(R.string.archive_password_wrong),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    label = { Text(stringResource(R.string.archive_password_hint)) },
                    singleLine = true,
                    visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { visible = !visible }) {
                            Icon(
                                imageVector = if (visible) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                contentDescription = stringResource(R.string.archive_password_toggle)
                            )
                        }
                    },
                    shape = TodFilesRadius.FluentControl,
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    text = stringResource(R.string.archive_password_note),
                    style = MaterialTheme.typography.labelSmall,
                    color = LocalTodFilesColors.current.mutedText
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = input.isNotEmpty(),
                onClick = {
                    val chars = input.toCharArray()
                    input = ""
                    onSubmit(chars)
                }
            ) { Text(stringResource(R.string.action_ok)) }
        },
        dismissButton = {
            TextButton(onClick = {
                input = ""
                onDismiss()
            }) { Text(stringResource(R.string.action_cancel)) }
        }
    )
}

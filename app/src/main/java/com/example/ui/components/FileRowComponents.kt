package com.example.ui.components

import android.graphics.Bitmap
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Android
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderZip
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.InsertDriveFile
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.TextSnippet
import androidx.compose.material.icons.filled.VideoFile
import androidx.compose.material.icons.outlined.Circle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.fs.ConflictAction
import com.example.core.fs.DateFormatStyle
import com.example.core.fs.FileItem
import com.example.core.fs.FileKind
import com.example.core.fs.FileTypeClassifier
import com.example.data.MediaThumbnailLoader
import com.example.service.AudioPlaybackState
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.LocalTodFilesColors
import com.example.ui.theme.TodFilesColors
import com.example.ui.theme.TodFilesMotion
import com.example.ui.theme.TodFilesRadius
import java.io.File

fun kindVisual(kind: FileKind): Pair<ImageVector, Color> = when (kind) {
    FileKind.FOLDER -> Icons.Filled.Folder to TodFilesColors.FolderAmber
    FileKind.IMAGE -> Icons.Filled.Image to TodFilesColors.CategoryImages
    FileKind.VIDEO -> Icons.Filled.VideoFile to TodFilesColors.CategoryVideos
    FileKind.AUDIO -> Icons.Filled.AudioFile to TodFilesColors.CategoryAudio
    FileKind.PDF -> Icons.Filled.PictureAsPdf to TodFilesColors.PdfRed
    FileKind.DOCUMENT -> Icons.Filled.Description to TodFilesColors.CategoryDocuments
    FileKind.TEXT -> Icons.Filled.TextSnippet to TodFilesColors.TextSlate
    FileKind.ARCHIVE -> Icons.Filled.FolderZip to TodFilesColors.CategoryArchives
    FileKind.APK -> Icons.Filled.Android to TodFilesColors.ApkGreen
    FileKind.UNKNOWN -> Icons.Filled.InsertDriveFile to TodFilesColors.UnknownGray
}

@Composable
fun FileIconOrThumbnail(
    item: FileItem,
    modifier: Modifier = Modifier,
    size: Dp = 46.dp
) {
    val context = LocalContext.current
    var bitmap by remember(item.path) { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(item.path, item.kind) {
        val targetPath = item.path
        val loaded = when (item.kind) {
            FileKind.IMAGE -> MediaThumbnailLoader.loadImageThumbnail(targetPath, 192, context)
            FileKind.VIDEO -> MediaThumbnailLoader.loadVideoThumbnail(targetPath, context)
            else -> null
        }
        if (item.path == targetPath) {
            bitmap = loaded
        }
    }

    val (icon, tint) = kindVisual(item.kind)
    val squircle = RoundedCornerShape(size * 0.30f)

    if (item.isDirectory) {
        BadgedFolderIcon(
            folderName = item.name,
            size = size,
            modifier = modifier
        )
    } else if (bitmap != null) {
        Image(
            bitmap = bitmap!!.asImageBitmap(),
            contentDescription = item.name,
            contentScale = ContentScale.Crop,
            modifier = modifier
                .size(size)
                .clip(squircle)
                .border(1.dp, LocalTodFilesColors.current.border, squircle)
        )
    } else {
        HyperOsSquircleBadge(
            icon = icon,
            color = tint,
            contentDescription = item.kind.name,
            size = size,
            modifier = modifier
        )
    }
}

fun displayFileName(name: String, isDir: Boolean, showExtensions: Boolean): String {
    if (isDir || showExtensions) return name
    val idx = name.lastIndexOf('.')
    return if (idx > 0) name.substring(0, idx) else name
}

/**
 * Fluent 2 column header bar used in Detailed table mode.
 */
@Composable
fun FluentDetailedTableHeader(modifier: Modifier = Modifier) {
    val ext = LocalTodFilesColors.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface)
            .padding(horizontal = 16.dp, vertical = 8.dp)
    ) {
        Text(
            text = stringResource(R.string.col_name),
            style = MaterialTheme.typography.labelSmall,
            color = ext.mutedText,
            modifier = Modifier.weight(1f).padding(start = 52.dp)
        )
        Text(
            text = stringResource(R.string.col_size),
            style = MaterialTheme.typography.labelSmall,
            color = ext.mutedText,
            modifier = Modifier.width(68.dp)
        )
        Text(
            text = stringResource(R.string.col_perm),
            style = MaterialTheme.typography.labelSmall,
            color = ext.mutedText,
            modifier = Modifier.width(38.dp)
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FileListRow(
    item: FileItem,
    isSelected: Boolean,
    selectionMode: Boolean,
    showExtensions: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
    showDetailedMeta: Boolean = false,
    useBinaryUnits: Boolean = true,
    dateFormatStyle: com.example.core.fs.DateFormatStyle = com.example.core.fs.DateFormatStyle.MEDIUM
) {
    val ext = LocalTodFilesColors.current
    val bg by animateColorAsState(
        targetValue = if (isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f) else Color.Transparent,
        animationSpec = TodFilesMotion.snappySpring(),
        label = "rowSelBg"
    )
    val leftMeta = if (item.isDirectory) {
        androidx.compose.ui.res.pluralStringResource(R.plurals.item_count, item.childCount, item.childCount)
    } else {
        FileTypeClassifier.formatBytes(item.size, useBinaryUnits)
    }
    val dateMeta = FileTypeClassifier.formatDate(item.lastModified, dateFormatStyle)

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .background(bg)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 14.dp, vertical = if (showDetailedMeta) 8.dp else 10.dp)
            .testTag("file_row_${item.name}")
    ) {
        FileIconOrThumbnail(item = item, size = if (showDetailedMeta) 38.dp else 44.dp)
        Spacer(Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = displayFileName(item.name, item.isDirectory, showExtensions),
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Medium),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(3.dp))
            if (showDetailedMeta) {
                Text(
                    text = dateMeta,
                    style = MaterialTheme.typography.bodySmall,
                    color = ext.mutedText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            } else {
                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = leftMeta,
                        style = MaterialTheme.typography.bodySmall,
                        color = ext.mutedText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = dateMeta,
                        style = MaterialTheme.typography.bodySmall,
                        color = ext.mutedText,
                        maxLines = 1
                    )
                }
            }
        }
        if (showDetailedMeta) {
            Text(
                text = if (item.isDirectory) "${item.childCount}" else FileTypeClassifier.formatBytes(item.size, useBinaryUnits),
                style = MaterialTheme.typography.labelSmall,
                color = ext.mutedText,
                maxLines = 1,
                modifier = Modifier.width(68.dp)
            )
            Text(
                text = buildString {
                    append(if (item.canRead) "R" else "-")
                    append(if (item.canWrite) "W" else "-")
                    append(if (item.canExecute) "X" else "-")
                },
                style = MaterialTheme.typography.labelSmall,
                color = ext.mutedText,
                modifier = Modifier.width(38.dp)
            )
        }
        if (selectionMode) {
            Spacer(Modifier.width(8.dp))
            Icon(
                imageVector = if (isSelected) Icons.Filled.CheckCircle else Icons.Outlined.Circle,
                contentDescription = stringResource(if (isSelected) R.string.cd_selected else R.string.cd_not_selected),
                tint = if (isSelected) TodFilesColors.SettingsTeal else ext.mutedText,
                modifier = Modifier.size(22.dp)
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FileGridTile(
    item: FileItem,
    isSelected: Boolean,
    showExtensions: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
    useBinaryUnits: Boolean = true
) {
    val ext = LocalTodFilesColors.current
    val interaction = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(20.dp)
    val borderColor = if (isSelected) MaterialTheme.colorScheme.primary else ext.border

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
            .fillMaxWidth()
            .hyperOsPressScale(interaction)
            .clip(shape)
            .border(1.dp, borderColor, shape)
            .background(
                if (isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                else MaterialTheme.colorScheme.surface
            )
            .combinedClickable(
                interactionSource = interaction,
                indication = ripple(),
                onClick = onClick,
                onLongClick = onLongClick
            )
            .padding(12.dp)
    ) {
        Box(contentAlignment = Alignment.TopEnd) {
            FileIconOrThumbnail(item = item, size = 58.dp)
            if (isSelected) {
                Icon(
                    imageVector = Icons.Filled.CheckCircle,
                    contentDescription = stringResource(R.string.cd_selected),
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .size(22.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surface)
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(
            text = displayFileName(item.name, item.isDirectory, showExtensions),
            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        if (!item.isDirectory) {
            Spacer(Modifier.height(2.dp))
            Text(
                text = FileTypeClassifier.formatBytes(item.size, useBinaryUnits),
                style = MaterialTheme.typography.labelSmall,
                color = ext.mutedText,
                maxLines = 1
            )
        }
    }
}

/**
 * Spotify Encore-inspired floating pill Mini Audio Player Bar with live
 * dynamic album-art accent color and animated equalizer bars.
 */
@Composable
fun MiniAudioPlayerBar(
    audio: AudioPlaybackState,
    onOpenFull: () -> Unit,
    onToggle: () -> Unit,
    onNext: () -> Unit,
    onStop: () -> Unit,
    modifier: Modifier = Modifier,
    onRegisterProgressConsumer: () -> Unit = {},
    onUnregisterProgressConsumer: () -> Unit = {}
) {
    val context = LocalContext.current
    val ext = LocalTodFilesColors.current
    DisposableEffect(Unit) {
        onRegisterProgressConsumer()
        onDispose { onUnregisterProgressConsumer() }
    }
    var artwork by remember(audio.currentPath) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(audio.currentPath) {
        val targetPath = audio.currentPath
        val loaded = targetPath?.let { MediaThumbnailLoader.loadAudioArtwork(it, context) }
        if (audio.currentPath == targetPath) {
            artwork = loaded
        }
    }
    val accent = remember(artwork) { extractVibrantAccent(artwork, TodFilesColors.EncoreTeal) }
    val animatedAccent by animateColorAsState(
        targetValue = accent,
        animationSpec = TodFilesMotion.expressiveSpring(),
        label = "encoreMiniAccent"
    )
    val pillShape = RoundedCornerShape(22.dp)
    val progress = if (audio.durationMs > 0L) {
        (audio.positionMs.toFloat() / audio.durationMs.toFloat()).coerceIn(0f, 1f)
    } else 0f

    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(pillShape)
                .border(1.dp, animatedAccent.copy(alpha = 0.45f), pillShape)
                .background(MaterialTheme.colorScheme.surface)
                .clickable(onClick = onOpenFull)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 10.dp, end = 4.dp, top = 8.dp, bottom = 6.dp)
            ) {
                if (artwork != null) {
                    Image(
                        bitmap = artwork!!.asImageBitmap(),
                        contentDescription = audio.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(42.dp)
                            .clip(RoundedCornerShape(12.dp))
                    )
                } else {
                    HyperOsSquircleBadge(
                        icon = Icons.Filled.AudioFile,
                        color = animatedAccent,
                        contentDescription = null,
                        size = 42.dp,
                        solidFill = true
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        EncoreEqualizerBars(
                            color = animatedAccent,
                            isPlaying = audio.isPlaying,
                            barHeight = 12.dp
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = audio.title.ifBlank { stringResource(R.string.audio_now_playing) },
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text(
                        text = audio.artist,
                        style = MaterialTheme.typography.bodySmall,
                        color = ext.mutedText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(onClick = onToggle, modifier = Modifier.testTag("mini_audio_toggle")) {
                    Icon(
                        imageVector = if (audio.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        contentDescription = stringResource(R.string.cd_play_pause),
                        tint = animatedAccent
                    )
                }
                IconButton(onClick = onNext) {
                    Icon(
                        imageVector = Icons.Filled.SkipNext,
                        contentDescription = stringResource(R.string.cd_next)
                    )
                }
                IconButton(onClick = onStop) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = stringResource(R.string.cd_close_player),
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp)
                    .padding(bottom = 6.dp)
                    .height(2.5.dp)
                    .clip(TodFilesRadius.Pill),
                color = animatedAccent,
                trackColor = ext.border,
                strokeCap = StrokeCap.Round
            )
        }
    }
}

@Composable
fun TextInputDialog(
    title: String,
    initialValue: String,
    confirmLabel: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var value by remember(initialValue) { mutableStateOf(initialValue) }
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = TodFilesRadius.OneUiCard,
        title = { Text(title, style = MaterialTheme.typography.titleLarge) },
        text = {
            OutlinedTextField(
                value = value,
                onValueChange = { value = it },
                singleLine = true,
                shape = TodFilesRadius.FluentControl,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("dialog_text_input")
            )
        },
        confirmButton = {
            TextButton(
                onClick = { if (value.isNotBlank()) onConfirm(value.trim()) },
                enabled = value.isNotBlank()
            ) {
                Text(confirmLabel)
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
fun ConflictDialog(
    fileName: String,
    onResolve: (ConflictAction, Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    var applyAll by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = TodFilesRadius.OneUiCard,
        title = { Text(stringResource(R.string.conflict_title), style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.conflict_body, fileName))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.clickable { applyAll = !applyAll }
                ) {
                    Checkbox(checked = applyAll, onCheckedChange = { applyAll = it })
                    Text(stringResource(R.string.conflict_apply_all), style = MaterialTheme.typography.bodyMedium)
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = { onResolve(ConflictAction.SKIP, applyAll) }) {
                    Text(stringResource(R.string.conflict_skip))
                }
                TextButton(onClick = { onResolve(ConflictAction.OVERWRITE, applyAll) }) {
                    Text(stringResource(R.string.conflict_overwrite))
                }
                TextButton(onClick = { onResolve(ConflictAction.KEEP_BOTH, applyAll) }) {
                    Text(stringResource(R.string.conflict_keep_both))
                }
            }
        }
    )
}

@Composable
fun PropertiesDialog(
    item: FileItem,
    sha256: String?,
    onDismiss: () -> Unit,
    useBinaryUnits: Boolean = true,
    dateFormatStyle: DateFormatStyle = DateFormatStyle.MEDIUM
) {
    val file = File(item.path)
    val perms = buildList {
        if (file.canRead()) add(stringResource(R.string.perm_read))
        if (file.canWrite()) add(stringResource(R.string.perm_write))
        if (file.canExecute()) add(stringResource(R.string.perm_execute))
    }.joinToString(" · ").ifBlank { stringResource(R.string.perm_none) }

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = TodFilesRadius.OneUiCard,
        title = { Text(stringResource(R.string.action_properties), style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                PropRow(stringResource(R.string.prop_name), item.name)
                PropRow(stringResource(R.string.prop_path), item.path, mono = true)
                PropRow(
                    stringResource(R.string.prop_size),
                    if (item.isDirectory) {
                        pluralStringResource(R.plurals.item_count, item.childCount, item.childCount)
                    } else {
                        "${FileTypeClassifier.formatBytes(item.size, useBinaryUnits)} (${item.size} B)"
                    },
                    mono = true
                )
                if (!item.isDirectory) {
                    PropRow(stringResource(R.string.prop_type), FileTypeClassifier.mimeTypeFor(item.name), mono = true)
                }
                PropRow(stringResource(R.string.prop_modified), FileTypeClassifier.formatDate(item.lastModified, dateFormatStyle))
                PropRow(stringResource(R.string.prop_permissions), perms, mono = true)
                if (!item.isDirectory) {
                    PropRow(
                        stringResource(R.string.prop_sha256),
                        sha256 ?: stringResource(R.string.prop_calculating),
                        mono = true
                    )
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
private fun PropRow(label: String, value: String, mono: Boolean = false) {
    Column {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = LocalTodFilesColors.current.mutedText
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall.copy(
                fontFamily = if (mono) JetBrainsMono else MaterialTheme.typography.bodySmall.fontFamily
            ),
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

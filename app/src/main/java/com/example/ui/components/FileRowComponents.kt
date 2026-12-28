package com.example.ui.components

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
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
import androidx.compose.runtime.collectAsState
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
import androidx.compose.ui.input.pointer.pointerInput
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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.sp
import com.example.core.fs.ConflictAction
import com.example.core.fs.DateFormatStyle
import com.example.core.fs.DisplayLayoutMath
import com.example.core.fs.DisplaySettings
import com.example.core.fs.FileItem
import com.example.core.fs.FileKind
import com.example.core.fs.FileTypeClassifier
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import com.example.core.fs.MetadataEntry
import com.example.core.fs.MetadataStatus
import com.example.core.fs.ViewMode
import com.example.data.MediaThumbnailLoader
import com.example.service.AudioPlaybackState
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.paperCardSurface
import com.example.ui.theme.LocalTodFilesColors
import com.example.ui.theme.TodFilesColors
import com.example.ui.theme.TodFilesMotion
import com.example.ui.theme.TodFilesRadius
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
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

// Preview package backups without changing their open/install action.
private fun FileItem.hasPackagePreview(): Boolean =
    !isDirectory && (kind == FileKind.APK ||
        com.example.core.fs.PackageIconExtractor.isSupportedPackageFileName(name))

@Composable
fun FileIconOrThumbnail(
    item: FileItem,
    modifier: Modifier = Modifier,
    size: Dp = 46.dp,
    reqThumbnailPx: Int = 192,
    fillPortraitCover: Boolean = false
) {
    val context = LocalContext.current
    val ext = LocalTodFilesColors.current
    val density = LocalDensity.current.density
    val safeReqPx = remember(reqThumbnailPx, size, density) {
        DisplayLayoutMath.effectiveThumbnailPx(size.value, density).coerceAtLeast(reqThumbnailPx.coerceIn(128, 1024))
    }
    val isDocCover = remember(item.kind, item.name) {
        !item.isDirectory && com.example.core.fs.DocumentCoverExtractor.supportsDocumentCover(item.name)
    }
    val audioGen by MediaThumbnailLoader.audioGenerationFlow.collectAsState()
    val effectiveAudioGen = if (item.kind == FileKind.AUDIO) audioGen else 0L
    var bitmap by remember(item.path, item.lastModified, item.size, effectiveAudioGen) { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(item.path, item.kind, item.lastModified, item.size, safeReqPx, effectiveAudioGen, isDocCover) {
        val targetPath = item.path
        val loaded = when {
            item.kind == FileKind.IMAGE -> MediaThumbnailLoader.loadImageThumbnail(targetPath, safeReqPx, context)
            item.kind == FileKind.VIDEO -> MediaThumbnailLoader.loadVideoThumbnail(targetPath, context)
            item.kind == FileKind.AUDIO -> MediaThumbnailLoader.loadAudioArtwork(targetPath, context, safeReqPx)
            item.hasPackagePreview() -> MediaThumbnailLoader.loadPackageFileIcon(targetPath, context, safeReqPx)
            isDocCover -> MediaThumbnailLoader.loadDocumentCover(targetPath, safeReqPx, context)
            else -> null
        }
        if (item.path == targetPath) {
            bitmap = loaded
        }
    }

    val (icon, tint) = kindVisual(item.kind)
    val squircle = RoundedCornerShape((size * 0.30f).coerceIn(6.dp, 28.dp))
    val docShape = RoundedCornerShape((size * 0.11f).coerceIn(4.dp, 14.dp))
    val activeBitmap = bitmap?.takeIf { !it.isRecycled }

    if (item.isDirectory) {
        BadgedFolderIcon(
            folderName = item.name,
            size = size,
            modifier = modifier
        )
    } else if (activeBitmap != null && isDocCover) {
        if (fillPortraitCover) {
            Image(
                bitmap = activeBitmap.asImageBitmap(),
                contentDescription = item.name,
                contentScale = ContentScale.Crop,
                alignment = Alignment.TopCenter,
                modifier = modifier
                    .clip(docShape)
                    .border(1.dp, ext.border, docShape)
            )
        } else {
            val isPortraitBmp = activeBitmap.height >= activeBitmap.width
            Box(
                contentAlignment = Alignment.Center,
                modifier = modifier.size(size)
            ) {
                Image(
                    bitmap = activeBitmap.asImageBitmap(),
                    contentDescription = item.name,
                    contentScale = ContentScale.Crop,
                    alignment = Alignment.TopCenter,
                    modifier = (if (isPortraitBmp) Modifier.size(width = size * 0.76f, height = size) else Modifier.size(size))
                        .clip(docShape)
                        .border(1.dp, ext.border, docShape)
                )
            }
        }
    } else if (activeBitmap != null) {
        Image(
            bitmap = activeBitmap.asImageBitmap(),
            contentDescription = item.name,
            contentScale = ContentScale.Crop,
            modifier = modifier
                .size(size)
                .clip(squircle)
                .border(1.dp, ext.border, squircle)
        )
    } else if (item.kind == FileKind.AUDIO) {
        AudioVinylPlaceholder(
            accentColor = tint,
            size = size,
            modifier = modifier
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

@Composable
private fun FilePreviewSurface(
    item: FileItem,
    reqThumbnailPx: Int,
    iconSize: Dp,
    modifier: Modifier = Modifier,
    fitDocumentPage: Boolean = false
) {
    val context = LocalContext.current
    val ext = LocalTodFilesColors.current
    val isDocCover = remember(item.kind, item.name) {
        !item.isDirectory && com.example.core.fs.DocumentCoverExtractor.supportsDocumentCover(item.name)
    }
    val audioGen by MediaThumbnailLoader.audioGenerationFlow.collectAsState()
    val effectiveAudioGen = if (item.kind == FileKind.AUDIO) audioGen else 0L
    var bitmap by remember(item.path, item.lastModified, item.size, effectiveAudioGen) { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(item.path, item.kind, item.lastModified, item.size, reqThumbnailPx, effectiveAudioGen, isDocCover) {
        val targetPath = item.path
        val loaded = when {
            item.kind == FileKind.IMAGE -> MediaThumbnailLoader.loadImageThumbnail(targetPath, reqThumbnailPx, context)
            item.kind == FileKind.VIDEO -> MediaThumbnailLoader.loadVideoThumbnail(targetPath, context)
            item.kind == FileKind.AUDIO -> MediaThumbnailLoader.loadAudioArtwork(targetPath, context, reqThumbnailPx)
            item.hasPackagePreview() -> MediaThumbnailLoader.loadPackageFileIcon(targetPath, context, reqThumbnailPx)
            isDocCover -> MediaThumbnailLoader.loadDocumentCover(targetPath, reqThumbnailPx, context)
            else -> null
        }
        if (item.path == targetPath) {
            bitmap = loaded
        }
    }

    val (icon, tint) = kindVisual(item.kind)
    val activeBitmap = bitmap?.takeIf { !it.isRecycled }
    val backdrop = when {
        activeBitmap != null && isDocCover && fitDocumentPage ->
            if (ext.isAmoledDark) Color(0xFF141416) else ext.pressed.copy(alpha = 0.65f)
        activeBitmap != null && item.hasPackagePreview() ->
            if (ext.isAmoledDark) Color(0xFF121316) else ext.cardSurface
        activeBitmap != null -> Color.Black
        else -> tint.copy(alpha = if (ext.isAmoledDark) 0.14f else 0.10f)
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier.background(backdrop)
    ) {
        if (item.isDirectory) {
            BadgedFolderIcon(folderName = item.name, size = iconSize)
        } else if (activeBitmap != null && isDocCover && fitDocumentPage && activeBitmap.height > activeBitmap.width) {
            Image(
                bitmap = activeBitmap.asImageBitmap(),
                contentDescription = item.name,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(vertical = 4.dp)
            )
        } else if (activeBitmap != null) {
            Image(
                bitmap = activeBitmap.asImageBitmap(),
                contentDescription = item.name,
                contentScale = ContentScale.Crop,
                alignment = if (isDocCover) Alignment.TopCenter else Alignment.Center,
                modifier = Modifier.fillMaxSize()
            )
        } else if (item.kind == FileKind.AUDIO) {
            AudioVinylPlaceholder(
                accentColor = tint,
                size = iconSize
            )
        } else {
            HyperOsSquircleBadge(
                icon = icon,
                color = tint,
                contentDescription = item.kind.name,
                size = iconSize
            )
        }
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
    dateFormatStyle: DateFormatStyle = DateFormatStyle.MEDIUM,
    displaySettings: DisplaySettings? = null
) {
    val ext = LocalTodFilesColors.current
    val density = LocalDensity.current.density
    val mode = displaySettings?.viewMode
        ?: if (showDetailedMeta) ViewMode.DETAILED else ViewMode.EXTENDED_LIST
    val isCompact = mode == ViewMode.COMPACT_LIST
    val isDetailed = mode == ViewMode.DETAILED || showDetailedMeta
    val effectiveSettings = displaySettings ?: DisplaySettings(viewMode = mode)
    val iconSizeDp = if (displaySettings != null) {
        DisplayLayoutMath.effectiveIconSizeDp(effectiveSettings).coerceIn(20f, 240f).dp
    } else if (isDetailed) {
        38.dp
    } else {
        44.dp
    }
    val textScale = DisplayLayoutMath.effectiveTextScale(effectiveSettings)
    val rowMinHeight = if (displaySettings != null) {
        DisplayLayoutMath.effectiveRowHeightDp(effectiveSettings).dp
    } else {
        0.dp
    }
    val reqThumbPx = DisplayLayoutMath.effectiveThumbnailPx(iconSizeDp.value, density)
    val bg by animateColorAsState(
        targetValue = if (isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f) else Color.Transparent,
        animationSpec = TodFilesMotion.snappySpring(),
        label = "rowSelBg"
    )
    val leftMeta = if (item.isDirectory) {
        pluralStringResource(R.plurals.item_count, item.childCount, item.childCount)
    } else {
        FileTypeClassifier.formatBytes(item.size, useBinaryUnits)
    }
    val dateMeta = FileTypeClassifier.formatDate(item.lastModified, dateFormatStyle)
    val verticalPad = when {
        isCompact -> 5.dp
        isDetailed -> 8.dp
        else -> 10.dp
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .then(if (rowMinHeight > 0.dp) Modifier.heightIn(min = rowMinHeight) else Modifier)
            .background(bg)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 14.dp, vertical = verticalPad)
            .testTag("file_row_${item.name}")
    ) {
        FileIconOrThumbnail(
            item = item,
            size = iconSizeDp,
            reqThumbnailPx = reqThumbPx
        )
        Spacer(Modifier.width(if (isCompact) 10.dp else 14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = displayFileName(item.name, item.isDirectory, showExtensions),
                style = MaterialTheme.typography.titleSmall.copy(
                    fontWeight = FontWeight.Medium,
                    fontSize = ((if (isCompact) 13.5f else 14.5f) * textScale).sp
                ),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!isCompact) {
                Spacer(Modifier.height(3.dp))
                if (isDetailed) {
                    Text(
                        text = dateMeta,
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = (12f * textScale).sp),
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
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = (12f * textScale).sp),
                            color = ext.mutedText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = dateMeta,
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = (12f * textScale).sp),
                            color = ext.mutedText,
                            maxLines = 1
                        )
                    }
                }
            }
        }
        if (isCompact) {
            Spacer(Modifier.width(8.dp))
            Text(
                text = if (item.isDirectory) "${item.childCount}" else FileTypeClassifier.formatBytes(item.size, useBinaryUnits),
                style = MaterialTheme.typography.labelSmall.copy(fontSize = (11f * textScale).sp),
                color = ext.mutedText,
                maxLines = 1
            )
        }
        if (isDetailed) {
            Text(
                text = if (item.isDirectory) "${item.childCount}" else FileTypeClassifier.formatBytes(item.size, useBinaryUnits),
                style = MaterialTheme.typography.labelSmall.copy(fontSize = (11f * textScale).sp),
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
                style = MaterialTheme.typography.labelSmall.copy(fontSize = (11f * textScale).sp),
                color = ext.mutedText,
                modifier = Modifier.width(38.dp)
            )
        }
        if (selectionMode) {
            Spacer(Modifier.width(8.dp))
            Icon(
                imageVector = if (isSelected) Icons.Filled.CheckCircle else Icons.Outlined.Circle,
                contentDescription = stringResource(if (isSelected) R.string.cd_selected else R.string.cd_not_selected),
                tint = if (isSelected) {
                    if (ext.isPaperTheme) MaterialTheme.colorScheme.primary else TodFilesColors.SettingsTeal
                } else ext.mutedText,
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
    useBinaryUnits: Boolean = true,
    displaySettings: DisplaySettings? = null
) {
    val ext = LocalTodFilesColors.current
    val density = LocalDensity.current.density
    val interaction = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(20.dp)
    val borderColor = if (isSelected) MaterialTheme.colorScheme.primary else ext.border
    val effectiveSettings = displaySettings ?: DisplaySettings(viewMode = ViewMode.GRID)
    val iconSizeDp = if (displaySettings != null) {
        DisplayLayoutMath.effectiveIconSizeDp(effectiveSettings).coerceIn(30f, 380f).dp
    } else {
        64.dp
    }
    val isDocCover = remember(item.kind, item.name) {
        !item.isDirectory && com.example.core.fs.DocumentCoverExtractor.supportsDocumentCover(item.name)
    }
    val textScale = DisplayLayoutMath.effectiveTextScale(effectiveSettings)
    val reqThumbPx = DisplayLayoutMath.effectiveThumbnailPx(
        maxOf(iconSizeDp.value, if (isDocCover) iconSizeDp.value * 1.45f else iconSizeDp.value),
        density
    )
    val minHeight = if (effectiveSettings.rowHeightDp > 0) effectiveSettings.rowHeightDp.dp else 0.dp

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
            .fillMaxWidth()
            .then(if (minHeight > 0.dp) Modifier.heightIn(min = minHeight) else Modifier)
            .hyperOsPressScale(interaction)
            .then(
                if (ext.isPaperTheme && !isSelected) {
                    Modifier.paperCardSurface(20.dp, "grid_${item.path}")
                } else {
                    Modifier
                        .clip(shape)
                        .border(if (isSelected) 1.5.dp else 1.dp, borderColor, shape)
                        .background(
                            if (isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                            else MaterialTheme.colorScheme.surface
                        )
                }
            )
            .combinedClickable(
                interactionSource = interaction,
                indication = ripple(),
                onClick = onClick,
                onLongClick = onLongClick
            )
            .padding(10.dp)
    ) {
        Box(contentAlignment = Alignment.TopEnd) {
            if (isDocCover) {
                FileIconOrThumbnail(
                    item = item,
                    size = iconSizeDp,
                    reqThumbnailPx = reqThumbPx,
                    fillPortraitCover = true,
                    modifier = Modifier
                        .width((iconSizeDp * 1.15f).coerceIn(48.dp, 320.dp))
                        .aspectRatio(0.74f)
                )
            } else {
                FileIconOrThumbnail(
                    item = item,
                    size = iconSizeDp,
                    reqThumbnailPx = reqThumbPx
                )
            }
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
        Spacer(Modifier.height(8.dp))
        Text(
            text = displayFileName(item.name, item.isDirectory, showExtensions),
            style = MaterialTheme.typography.bodySmall.copy(
                fontWeight = FontWeight.SemiBold,
                fontSize = (12f * textScale).sp
            ),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        if (!item.isDirectory) {
            Spacer(Modifier.height(2.dp))
            Text(
                text = FileTypeClassifier.formatBytes(item.size, useBinaryUnits),
                style = MaterialTheme.typography.labelSmall.copy(fontSize = (10.5f * textScale).sp),
                color = ext.mutedText,
                maxLines = 1
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FileGalleryCard(
    item: FileItem,
    isSelected: Boolean,
    showExtensions: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
    useBinaryUnits: Boolean = true,
    displaySettings: DisplaySettings = DisplaySettings(viewMode = ViewMode.GALLERY)
) {
    val ext = LocalTodFilesColors.current
    val density = LocalDensity.current.density
    val interaction = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(18.dp)
    val borderColor = if (isSelected) MaterialTheme.colorScheme.primary else ext.border
    val textScale = DisplayLayoutMath.effectiveTextScale(displaySettings)
    val iconSize = DisplayLayoutMath.effectiveIconSizeDp(displaySettings).coerceIn(36f, 180f).dp
    val reqThumbPx = DisplayLayoutMath.effectiveThumbnailPx(
        (DisplayLayoutMath.baseIconSizeDp(ViewMode.GALLERY) * displaySettings.iconScalePercent / 100f),
        density
    )
    val minHeight = if (displaySettings.rowHeightDp > 0) displaySettings.rowHeightDp.dp else 0.dp

    Column(
        modifier = modifier
            .fillMaxWidth()
            .then(if (minHeight > 0.dp) Modifier.heightIn(min = minHeight) else Modifier)
            .hyperOsPressScale(interaction)
            .then(
                if (ext.isPaperTheme && !isSelected) {
                    Modifier.paperCardSurface(18.dp, "gal_${item.path}")
                } else {
                    Modifier
                        .clip(shape)
                        .border(if (isSelected) 1.5.dp else 1.dp, borderColor, shape)
                        .background(
                            if (isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                            else MaterialTheme.colorScheme.surface
                        )
                }
            )
            .combinedClickable(
                interactionSource = interaction,
                indication = ripple(),
                onClick = onClick,
                onLongClick = onLongClick
            )
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(4f / 3f)
        ) {
            FilePreviewSurface(
                item = item,
                reqThumbnailPx = reqThumbPx,
                iconSize = iconSize,
                fitDocumentPage = true,
                modifier = Modifier.fillMaxSize()
            )
            if (isSelected) {
                Icon(
                    imageVector = Icons.Filled.CheckCircle,
                    contentDescription = stringResource(R.string.cd_selected),
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(8.dp)
                        .size(24.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surface)
                )
            }
        }
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
            Text(
                text = displayFileName(item.name, item.isDirectory, showExtensions),
                style = MaterialTheme.typography.bodySmall.copy(
                    fontWeight = FontWeight.SemiBold,
                    fontSize = (12.5f * textScale).sp
                ),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = if (item.isDirectory) {
                    pluralStringResource(R.plurals.item_count, item.childCount, item.childCount)
                } else {
                    FileTypeClassifier.formatBytes(item.size, useBinaryUnits)
                },
                style = MaterialTheme.typography.labelSmall.copy(fontSize = (10.5f * textScale).sp),
                color = ext.mutedText,
                maxLines = 1
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FileMosaicTile(
    item: FileItem,
    isSelected: Boolean,
    showExtensions: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
    displaySettings: DisplaySettings = DisplaySettings(viewMode = ViewMode.MOSAIC)
) {
    val ext = LocalTodFilesColors.current
    val density = LocalDensity.current.density
    val interaction = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(10.dp)
    val borderColor = if (isSelected) MaterialTheme.colorScheme.primary else ext.border
    val textScale = DisplayLayoutMath.effectiveTextScale(displaySettings)
    val iconSize = DisplayLayoutMath.effectiveIconSizeDp(displaySettings).coerceIn(28f, 140f).dp
    val reqThumbPx = DisplayLayoutMath.effectiveThumbnailPx(
        (DisplayLayoutMath.baseIconSizeDp(ViewMode.MOSAIC) * displaySettings.iconScalePercent / 100f),
        density
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(1f)
            .hyperOsPressScale(interaction)
            .clip(shape)
            .border(1.dp, borderColor, shape)
            .combinedClickable(
                interactionSource = interaction,
                indication = ripple(),
                onClick = onClick,
                onLongClick = onLongClick
            )
    ) {
        FilePreviewSurface(
            item = item,
            reqThumbnailPx = reqThumbPx,
            iconSize = iconSize,
            modifier = Modifier.fillMaxSize()
        )
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        listOf(Color.Transparent, Color.Black.copy(alpha = 0.72f))
                    )
                )
                .padding(horizontal = 6.dp, vertical = 4.dp)
        ) {
            Text(
                text = displayFileName(item.name, item.isDirectory, showExtensions),
                style = MaterialTheme.typography.labelSmall.copy(
                    fontWeight = FontWeight.Medium,
                    fontSize = (10f * textScale).sp
                ),
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (isSelected) {
            Icon(
                imageVector = Icons.Filled.CheckCircle,
                contentDescription = stringResource(R.string.cd_selected),
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp)
                    .size(20.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surface)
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
    onPrevious: () -> Unit = {},
    onRegisterProgressConsumer: () -> Unit = {},
    onUnregisterProgressConsumer: () -> Unit = {}
) {
    val context = LocalContext.current
    val ext = LocalTodFilesColors.current
    DisposableEffect(Unit) {
        onRegisterProgressConsumer()
        onDispose { onUnregisterProgressConsumer() }
    }
    val audioGen by MediaThumbnailLoader.audioGenerationFlow.collectAsState()
    var artwork by remember(audio.currentPath, audio.artworkKey, audioGen) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(audio.currentPath, audio.artworkKey, audioGen) {
        val targetPath = audio.currentPath
        val targetKey = audio.artworkKey
        val bytes = audio.artworkBytes
        val loaded = if (bytes != null && bytes.isNotEmpty()) {
            MediaThumbnailLoader.decodeArtworkBytes(bytes, targetKey, reqSizePx = 128)
        } else null
        val resolved = loaded ?: targetPath?.let { MediaThumbnailLoader.loadAudioArtwork(it, context, reqSizePx = 128) }
        if (audio.currentPath == targetPath && audio.artworkKey == targetKey) {
            artwork = resolved
        }
    }
    val defaultMiniAccent = if (ext.isPaperTheme) MaterialTheme.colorScheme.primary else TodFilesColors.EncoreTeal
    val accent = remember(artwork, defaultMiniAccent) { extractVibrantAccent(artwork, defaultMiniAccent) }
    val animatedAccent by animateColorAsState(
        targetValue = accent,
        animationSpec = TodFilesMotion.expressiveSpring(),
        label = "encoreMiniAccent"
    )
    val controlAccent = if (ext.isPaperTheme) MaterialTheme.colorScheme.primary else animatedAccent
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
                .then(if (ext.isPaperTheme) Modifier.paperCardSurface(22.dp, "mini_audio")
                    else Modifier.clip(pillShape).border(1.dp, animatedAccent.copy(alpha = 0.45f), pillShape)
                        .background(MaterialTheme.colorScheme.surface))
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
                    AudioVinylPlaceholder(
                        accentColor = if (ext.isPaperTheme) controlAccent else animatedAccent,
                        size = 42.dp
                    )
                }
                Spacer(Modifier.width(12.dp))
                var swipeAccum by remember(audio.currentPath) { mutableStateOf(0f) }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .pointerInput(audio.currentPath, onNext, onPrevious) {
                            detectHorizontalDragGestures(
                                onDragStart = { swipeAccum = 0f },
                                onHorizontalDrag = { _, dragAmount -> swipeAccum += dragAmount },
                                onDragEnd = {
                                    when {
                                        swipeAccum <= -72f -> onNext()
                                        swipeAccum >= 72f -> onPrevious()
                                    }
                                    swipeAccum = 0f
                                },
                                onDragCancel = { swipeAccum = 0f }
                            )
                        }
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        EncoreEqualizerBars(
                            color = controlAccent,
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
                        tint = controlAccent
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
                color = controlAccent,
                trackColor = if (ext.isPaperTheme) ext.progressTrack else ext.border,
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
    dateFormatStyle: DateFormatStyle = DateFormatStyle.MEDIUM,
    isBookmarked: Boolean = false,
    onToggleBookmark: (() -> Unit)? = null,
    metadataEntries: List<MetadataEntry> = emptyList(),
    onOpenChecksums: (() -> Unit)? = null,
    onOpenHexViewer: (() -> Unit)? = null,
    onOpenCompare: (() -> Unit)? = null,
    onEditAudioTags: (() -> Unit)? = null,
    onAddToPlaylist: (() -> Unit)? = null,
    onCopied: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val file = File(item.path)
    val perms = buildList {
        if (file.canRead()) add(stringResource(R.string.perm_read))
        if (file.canWrite()) add(stringResource(R.string.perm_write))
        if (file.canExecute()) add(stringResource(R.string.perm_execute))
    }.joinToString(" · ").ifBlank { stringResource(R.string.perm_none) }

    val copyValue: (String, String) -> Unit = { label, value ->
        copyToClipboard(context, label, value)
        onCopied?.invoke()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = TodFilesRadius.OneUiCard,
        title = { Text(stringResource(R.string.action_properties), style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                PropRow(stringResource(R.string.prop_name), item.name, onClick = { copyValue("name", item.name) })
                PropRow(stringResource(R.string.prop_path), item.path, mono = true, onClick = { copyValue("path", item.path) })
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
                        mono = true,
                        onClick = sha256?.let { hash -> { copyValue("sha256", hash) } }
                    )
                }
                metadataEntries.forEach { entry ->
                    val statusTint = when (entry.status) {
                        MetadataStatus.VERIFIED -> null
                        MetadataStatus.UNAVAILABLE -> LocalTodFilesColors.current.mutedText
                        MetadataStatus.UNSUPPORTED -> TodFilesColors.FolderAmber
                    }
                    PropRow(
                        label = entry.label,
                        value = entry.value,
                        mono = entry.mono,
                        valueColor = statusTint,
                        onClick = { copyValue(entry.label, entry.value) }
                    )
                }

                if (onOpenChecksums != null || onOpenHexViewer != null || onOpenCompare != null ||
                    onEditAudioTags != null || onAddToPlaylist != null
                ) {
                    Spacer(Modifier.height(4.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                    ) {
                        if (!item.isDirectory && onEditAudioTags != null) {
                            TextButton(onClick = onEditAudioTags) { Text(stringResource(R.string.audio_tags_title)) }
                        }
                        if (!item.isDirectory && onAddToPlaylist != null) {
                            TextButton(onClick = onAddToPlaylist) { Text(stringResource(R.string.playlist_add_action)) }
                        }
                        if (!item.isDirectory && onOpenChecksums != null) {
                            TextButton(onClick = onOpenChecksums) { Text(stringResource(R.string.checksum_title)) }
                        }
                        if (!item.isDirectory && onOpenHexViewer != null) {
                            TextButton(onClick = onOpenHexViewer) { Text("HEX") }
                        }
                        if (onOpenCompare != null) {
                            TextButton(onClick = onOpenCompare) { Text(stringResource(R.string.compare_title)) }
                        }
                    }
                }
            }
        },
        dismissButton = if (onToggleBookmark != null) {
            {
                val ext = LocalTodFilesColors.current
                TextButton(onClick = onToggleBookmark) {
                    Text(
                        stringResource(
                            if (isBookmarked) R.string.action_remove_bookmark
                            else R.string.action_add_bookmark
                        ),
                        color = if (ext.isPaperTheme) MaterialTheme.colorScheme.primary else TodFilesColors.SettingsTeal
                    )
                }
            }
        } else null,
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_close))
            }
        }
    )
}

@Composable
private fun PropRow(
    label: String,
    value: String,
    mono: Boolean = false,
    valueColor: Color? = null,
    onClick: (() -> Unit)? = null
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clip(RoundedCornerShape(6.dp)).clickable(onClick = onClick) else Modifier)
            .padding(vertical = 1.dp)
    ) {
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
            color = valueColor ?: MaterialTheme.colorScheme.onSurface
        )
    }
}

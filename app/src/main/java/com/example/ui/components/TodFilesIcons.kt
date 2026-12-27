package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Notes
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.Android
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.FolderZip
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Landscape
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Podcasts
import androidx.compose.material.icons.filled.Recycling
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.LocalTodFilesColors
import com.example.ui.theme.TodFilesColors

/**
 * Clean geometric trapezoidal drive icon (primary storage / SD / USB) matching the screenshot.
 */
@Composable
fun StorageDriveIcon(
    modifier: Modifier = Modifier,
    size: Dp = 56.dp,
    ledColor: Color = TodFilesColors.DriveLedGreen
) {
    val isDark = LocalTodFilesColors.current.isAmoledDark
    val bodyColor = if (isDark) Color(0xFF42474E) else TodFilesColors.DriveLight
    val bezelColor = if (isDark) Color(0xFF2B2F36) else TodFilesColors.DriveBezel
    val outlineColor = if (isDark) Color(0xFF5E646D) else Color(0xFFBDC2C9)

    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val topInset = w * 0.16f
        val botInset = w * 0.08f
        val topY = h * 0.10f
        val bezelTopY = h * 0.72f
        val botY = h * 0.90f

        val topBody = Path().apply {
            moveTo(topInset, topY)
            lineTo(w - topInset, topY)
            lineTo(w - botInset, bezelTopY)
            lineTo(botInset, bezelTopY)
            close()
        }
        drawPath(topBody, color = bodyColor)
        drawPath(topBody, color = outlineColor, style = Stroke(width = w * 0.02f))

        drawRoundRect(
            color = bezelColor,
            topLeft = Offset(botInset, bezelTopY - h * 0.02f),
            size = Size(w - botInset * 2f, botY - bezelTopY + h * 0.02f),
            cornerRadius = CornerRadius(w * 0.05f, w * 0.05f)
        )

        drawCircle(
            color = ledColor,
            radius = w * 0.042f,
            center = Offset(botInset + w * 0.13f, (bezelTopY + botY) / 2f)
        )
    }
}

/**
 * Dynamic Canvas pie chart icon for Storage Analysis using the real usedFraction.
 */
@Composable
fun PieAnalysisIcon(
    usedFraction: Float,
    modifier: Modifier = Modifier,
    size: Dp = 56.dp
) {
    val isDark = LocalTodFilesColors.current.isAmoledDark
    val usedColor = if (isDark) Color(0xFF9EA5AF) else Color(0xFF5F6368)
    val freeColor = if (isDark) Color(0xFF2C3138) else Color(0xFFE0E2E5)
    val rimColor = if (isDark) Color(0xFF4D535C) else Color(0xFF4F5358)
    val clamped = usedFraction.coerceIn(0.03f, 0.99f)

    Canvas(modifier = modifier.size(size)) {
        val pad = this.size.minDimension * 0.06f
        val d = this.size.minDimension - pad * 2f
        val topLeft = Offset((this.size.width - d) / 2f, (this.size.height - d) / 2f)
        val arcSize = Size(d, d)

        // Free slice background
        drawCircle(
            color = freeColor,
            radius = d / 2f,
            center = Offset(this.size.width / 2f, this.size.height / 2f)
        )
        // Used slice
        drawArc(
            color = usedColor,
            startAngle = -90f,
            sweepAngle = 360f * clamped,
            useCenter = true,
            topLeft = topLeft,
            size = arcSize
        )
        // Outer crisp hairline ring
        drawCircle(
            color = rimColor,
            radius = d / 2f,
            center = Offset(this.size.width / 2f, this.size.height / 2f),
            style = Stroke(width = d * 0.025f)
        )
        // Divider lines from center
        drawLine(
            color = rimColor,
            start = Offset(this.size.width / 2f, this.size.height / 2f),
            end = Offset(this.size.width / 2f, topLeft.y),
            strokeWidth = d * 0.02f
        )
    }
}

/**
 * Compact bordered pill badge showing real storage percentage with mini pie slice
 * (matches `◔ 64% UTILIZADO` in the Browser breadcrumb strip).
 */
@Composable
fun StorageUsagePillBadge(
    usedFraction: Float,
    modifier: Modifier = Modifier
) {
    val ext = LocalTodFilesColors.current
    val pct = (usedFraction * 100f).toInt().coerceIn(0, 100)
    val shape = RoundedCornerShape(6.dp)
    val usedColor = if (ext.isAmoledDark) Color(0xFFD1D5DB) else Color(0xFF4B5563)
    val freeColor = if (ext.isAmoledDark) Color(0xFF27272A) else Color(0xFFE5E7EB)

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .clip(shape)
            .border(1.dp, if (ext.isAmoledDark) Color(0xFF3F3F46) else Color(0xFFD1D5DB), shape)
            .background(MaterialTheme.colorScheme.surface)
            .padding(horizontal = 7.dp, vertical = 3.dp)
    ) {
        Canvas(modifier = Modifier.size(13.dp)) {
            drawCircle(color = freeColor, radius = size.minDimension / 2f)
            drawArc(
                color = usedColor,
                startAngle = -90f,
                sweepAngle = 360f * usedFraction.coerceIn(0.03f, 1f),
                useCenter = true
            )
            drawCircle(
                color = usedColor.copy(alpha = 0.6f),
                radius = size.minDimension / 2f,
                style = Stroke(width = 1.dp.toPx())
            )
        }
        Spacer(Modifier.width(5.dp))
        Text(
            text = stringResource(R.string.used_percent_badge, pct),
            style = MaterialTheme.typography.labelSmall.copy(
                fontFamily = JetBrainsMono,
                fontWeight = FontWeight.SemiBold,
                fontSize = 10.sp
            ),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1
        )
    }
}

/**
 * Crisp Recycle Bin icon with crumpled paper top and vivid blue recycling arrows.
 */
@Composable
fun RecycleBinIcon(
    modifier: Modifier = Modifier,
    size: Dp = 56.dp
) {
    val isDark = LocalTodFilesColors.current.isAmoledDark
    val binBody = if (isDark) Color(0xFF42474E) else Color(0xFFC5C9CE)
    val rimColor = if (isDark) Color(0xFF2B2F36) else Color(0xFF8C929A)
    val paperColor = if (isDark) Color(0xFFCBD5E1) else Color(0xFFF3F4F6)

    Box(contentAlignment = Alignment.Center, modifier = modifier.size(size)) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = this.size.width
            val h = this.size.height

            // Crumpled papers peeking from top
            val paper = Path().apply {
                moveTo(w * 0.24f, h * 0.26f)
                lineTo(w * 0.36f, h * 0.14f)
                lineTo(w * 0.50f, h * 0.18f)
                lineTo(w * 0.64f, h * 0.11f)
                lineTo(w * 0.76f, h * 0.26f)
                close()
            }
            drawPath(paper, color = paperColor)
            drawPath(paper, color = rimColor.copy(alpha = 0.45f), style = Stroke(width = w * 0.018f))

            // Bin trapezoid
            val body = Path().apply {
                moveTo(w * 0.18f, h * 0.29f)
                lineTo(w * 0.82f, h * 0.29f)
                lineTo(w * 0.73f, h * 0.88f)
                lineTo(w * 0.27f, h * 0.88f)
                close()
            }
            drawPath(body, color = binBody)

            // Bin top rim
            drawRoundRect(
                color = rimColor,
                topLeft = Offset(w * 0.14f, h * 0.24f),
                size = Size(w * 0.72f, h * 0.08f),
                cornerRadius = CornerRadius(w * 0.04f, w * 0.04f)
            )
        }
        Icon(
            imageVector = Icons.Filled.Recycling,
            contentDescription = null,
            tint = TodFilesColors.CategoryTrash,
            modifier = Modifier
                .size(size * 0.42f)
                .offset(y = size * 0.08f)
        )
    }
}

/**
 * Framed rounded-square category icon matching the user's screenshots
 * (pure white / pure AMOLED black background with crisp 1.dp rim + vivid glyph).
 */
@Composable
fun FramedCategoryIcon(
    icon: ImageVector,
    tint: Color,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    size: Dp = 56.dp,
    iconFraction: Float = 0.56f
) {
    val ext = LocalTodFilesColors.current
    val shape = RoundedCornerShape(size * 0.28f)
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(size)
            .clip(shape)
            .background(if (ext.isAmoledDark) TodFilesColors.PureBlack else TodFilesColors.PureWhite)
            .border(
                width = 1.dp,
                color = if (ext.isAmoledDark) Color(0xFF2B2F36) else Color(0xFFD5D9DF),
                shape = shape
            )
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(size * iconFraction)
        )
    }
}

/**
 * Red-roofed house icon used in the Drawer and Browser Breadcrumb bar.
 */
@Composable
fun HomeHouseIcon(
    modifier: Modifier = Modifier,
    size: Dp = 24.dp
) {
    val isDark = LocalTodFilesColors.current.isAmoledDark
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height

        // Walls
        val wallColor = if (isDark) Color(0xFFD1D5DB) else Color(0xFFF3F4F6)
        val wallStroke = if (isDark) Color(0xFF6B7280) else Color(0xFFD1D5DB)
        drawRect(
            color = wallColor,
            topLeft = Offset(w * 0.20f, h * 0.44f),
            size = Size(w * 0.60f, h * 0.46f)
        )
        drawRect(
            color = wallStroke,
            topLeft = Offset(w * 0.20f, h * 0.44f),
            size = Size(w * 0.60f, h * 0.46f),
            style = Stroke(width = w * 0.03f)
        )
        // Door
        drawRect(
            color = TodFilesColors.HouseRed.copy(alpha = 0.85f),
            topLeft = Offset(w * 0.42f, h * 0.64f),
            size = Size(w * 0.16f, h * 0.26f)
        )
        // Red Roof
        val roof = Path().apply {
            moveTo(w * 0.08f, h * 0.47f)
            lineTo(w * 0.50f, h * 0.12f)
            lineTo(w * 0.92f, h * 0.47f)
            close()
        }
        drawPath(roof, color = TodFilesColors.HouseRed)
    }
}

/**
 * Golden-amber folder icon with optional white rounded-square corner badge overlay
 * for standard Android directories (DCIM, Download, Documents, Movies, Music, Pictures, etc.).
 */
private data class FolderBadgeSpec(val icon: ImageVector, val tint: Color, val circularBorder: Boolean = false)

private fun badgeForFolderName(name: String): FolderBadgeSpec? = when (name.lowercase()) {
    "dcim", "camera" -> FolderBadgeSpec(Icons.Filled.CameraAlt, Color(0xFF37474F))
    "documents", "documentos" -> FolderBadgeSpec(Icons.AutoMirrored.Filled.Notes, TodFilesColors.CategoryDocuments)
    "download", "downloads", "descargas" -> FolderBadgeSpec(Icons.Filled.ArrowDownward, TodFilesColors.CategoryDownloads, circularBorder = true)
    "movies", "video", "videos" -> FolderBadgeSpec(Icons.Filled.Movie, TodFilesColors.CategoryVideos)
    "music", "audio", "música", "musica" -> FolderBadgeSpec(Icons.Filled.MusicNote, TodFilesColors.CategoryAudio)
    "pictures", "images", "imágenes", "imagenes" -> FolderBadgeSpec(Icons.Filled.Landscape, TodFilesColors.CategoryImages)
    "podcasts" -> FolderBadgeSpec(Icons.Filled.Podcasts, Color(0xFF8E24AA))
    "audiobooks" -> FolderBadgeSpec(Icons.Filled.MenuBook, Color(0xFF3949AB))
    "recordings" -> FolderBadgeSpec(Icons.Filled.Mic, Color(0xFFE53935))
    "alarms" -> FolderBadgeSpec(Icons.Filled.Alarm, Color(0xFFF59E0B))
    "ringtones", "notifications" -> FolderBadgeSpec(Icons.Filled.GraphicEq, Color(0xFF00BFA5))
    else -> null
}

@Composable
fun BadgedFolderIcon(
    folderName: String,
    modifier: Modifier = Modifier,
    size: Dp = 44.dp,
    forceDownloadBadge: Boolean = false
) {
    val ext = LocalTodFilesColors.current
    val badge = if (forceDownloadBadge) {
        FolderBadgeSpec(Icons.Filled.ArrowDownward, TodFilesColors.CategoryDownloads, circularBorder = true)
    } else {
        badgeForFolderName(folderName)
    }

    Box(modifier = modifier.size(size)) {
        // Classic amber folder silhouette with crisp outline on warm paper themes so it never blends into Kraft/Sepia
        val backFill = if (ext.isPaperTheme && !ext.isAmoledDark) Color(0xFFA86B16) else TodFilesColors.FolderAmberDark
        val frontFill = if (ext.isPaperTheme && !ext.isAmoledDark) Color(0xFFDC9C36) else TodFilesColors.FolderAmber
        val contourColor = if (!ext.isAmoledDark) Color(0xFF78470E).copy(alpha = if (ext.isPaperTheme) 0.62f else 0.28f) else Color.Transparent

        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = this.size.width
            val h = this.size.height

            // Back tab
            val backPath = Path().apply {
                moveTo(w * 0.06f, h * 0.22f)
                lineTo(w * 0.06f, h * 0.86f)
                lineTo(w * 0.94f, h * 0.86f)
                lineTo(w * 0.94f, h * 0.28f)
                lineTo(w * 0.46f, h * 0.28f)
                lineTo(w * 0.37f, h * 0.16f)
                lineTo(w * 0.10f, h * 0.16f)
                close()
            }
            drawPath(backPath, color = backFill)
            if (contourColor != Color.Transparent) {
                drawPath(backPath, color = contourColor, style = Stroke(width = (w * 0.024f).coerceAtLeast(1.2f)))
            }

            // Subtle white inner sheet edge
            drawRoundRect(
                color = if (ext.isAmoledDark) Color(0xFFCBD5E1) else Color(0xFFFFFDF9),
                topLeft = Offset(w * 0.12f, h * 0.28f),
                size = Size(w * 0.76f, h * 0.09f),
                cornerRadius = CornerRadius(w * 0.02f, w * 0.02f)
            )

            // Front flap
            drawRoundRect(
                color = frontFill,
                topLeft = Offset(w * 0.06f, h * 0.32f),
                size = Size(w * 0.88f, h * 0.56f),
                cornerRadius = CornerRadius(w * 0.08f, w * 0.08f)
            )
            if (contourColor != Color.Transparent) {
                drawRoundRect(
                    color = contourColor,
                    topLeft = Offset(w * 0.06f, h * 0.32f),
                    size = Size(w * 0.88f, h * 0.56f),
                    cornerRadius = CornerRadius(w * 0.08f, w * 0.08f),
                    style = Stroke(width = (w * 0.024f).coerceAtLeast(1.2f))
                )
            }
        }

        if (badge != null) {
            val badgeSize = size * 0.50f
            val badgeShape = RoundedCornerShape(badgeSize * 0.24f)
            val resolvedBadgeTint = resolveReadableGlyphColor(badge.tint, ext.isAmoledDark)
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(bottom = size * 0.05f, start = size * 0.03f)
                    .size(badgeSize)
                    .clip(badgeShape)
                    .background(if (ext.isAmoledDark) TodFilesColors.PureBlack else TodFilesColors.PureWhite)
                    .border(
                        width = 1.dp,
                        color = if (ext.isAmoledDark) Color(0xFF3F454D) else Color(0x38000000),
                        shape = badgeShape
                    )
            ) {
                if (badge.circularBorder) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(badgeSize * 0.72f)
                            .clip(RoundedCornerShape(50))
                            .border(1.5.dp, resolvedBadgeTint, RoundedCornerShape(50))
                    ) {
                        Icon(
                            imageVector = badge.icon,
                            contentDescription = null,
                            tint = resolvedBadgeTint,
                            modifier = Modifier.size(badgeSize * 0.46f)
                        )
                    }
                } else {
                    Icon(
                        imageVector = badge.icon,
                        contentDescription = null,
                        tint = resolvedBadgeTint,
                        modifier = Modifier.size(badgeSize * 0.68f)
                    )
                }
            }
        }
    }
}

/**
 * Home Download Folder icon (large golden vertical folder w/ front white circular download badge
 * matching Screenshot 1).
 */
@Composable
fun HomeDownloadsFolderIcon(
    modifier: Modifier = Modifier,
    size: Dp = 56.dp
) {
    val ext = LocalTodFilesColors.current
    Box(modifier = modifier.size(size)) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = this.size.width
            val h = this.size.height

            // Upright folder body
            val back = Path().apply {
                moveTo(w * 0.14f, h * 0.10f)
                lineTo(w * 0.56f, h * 0.10f)
                lineTo(w * 0.64f, h * 0.20f)
                lineTo(w * 0.86f, h * 0.20f)
                lineTo(w * 0.86f, h * 0.88f)
                lineTo(w * 0.14f, h * 0.88f)
                close()
            }
            drawPath(back, color = TodFilesColors.FolderAmber)

            // Subtle white inner sheet edge
            drawRoundRect(
                color = if (ext.isAmoledDark) Color(0xFFCBD5E1) else Color(0xFFF9FAFB),
                topLeft = Offset(w * 0.22f, h * 0.18f),
                size = Size(w * 0.56f, h * 0.62f),
                cornerRadius = CornerRadius(w * 0.04f, w * 0.04f)
            )

            // Darker side fold flap
            drawRoundRect(
                color = TodFilesColors.FolderAmberDark,
                topLeft = Offset(w * 0.52f, h * 0.18f),
                size = Size(w * 0.34f, h * 0.70f),
                cornerRadius = CornerRadius(w * 0.08f, w * 0.08f)
            )
            // Front tab accent
            drawRoundRect(
                color = TodFilesColors.FolderAmber,
                topLeft = Offset(w * 0.14f, h * 0.10f),
                size = Size(w * 0.58f, h * 0.78f),
                cornerRadius = CornerRadius(w * 0.08f, w * 0.08f)
            )
        }
        val badgeSize = size * 0.52f
        val badgeShape = RoundedCornerShape(badgeSize * 0.24f)
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .align(Alignment.CenterStart)
                .offset(x = size * 0.06f, y = size * 0.08f)
                .size(badgeSize)
                .clip(badgeShape)
                .background(if (ext.isAmoledDark) TodFilesColors.PureBlack else TodFilesColors.PureWhite)
                .border(
                    width = 1.dp,
                    color = if (ext.isAmoledDark) Color(0xFF3F454D) else Color(0xFFD5D9DF),
                    shape = badgeShape
                )
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(badgeSize * 0.68f)
                    .clip(RoundedCornerShape(50))
                    .border(2.dp, TodFilesColors.CategoryDownloads, RoundedCornerShape(50))
            ) {
                Icon(
                    imageVector = Icons.Filled.ArrowDownward,
                    contentDescription = null,
                    tint = TodFilesColors.CategoryDownloads,
                    modifier = Modifier.size(badgeSize * 0.44f)
                )
            }
        }
    }
}

/**
 * Convenience helpers for FramedCategoryIcon colors/glyphs used in HomeScreen.
 */
object TodFilesCategoryGlyphs {
    val Images = Icons.Filled.Landscape to TodFilesColors.CategoryImages
    val Audio = Icons.Filled.MusicNote to TodFilesColors.CategoryAudio
    val Videos = Icons.Filled.Movie to TodFilesColors.CategoryVideos
    val Documents = Icons.AutoMirrored.Filled.Notes to TodFilesColors.CategoryDocuments
    val Apps = Icons.Filled.Android to TodFilesColors.CategoryApps
    val NewFiles = Icons.Filled.Schedule to TodFilesColors.CategoryNewFiles
    val Archives = Icons.Filled.FolderZip to TodFilesColors.CategoryArchives
}

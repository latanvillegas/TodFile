package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.core.fs.ThemeMode
import com.example.ui.theme.paperCardSurface
import com.example.ui.theme.paperMatteIconLayer
import com.example.ui.theme.LocalTodFilesColors
import com.example.ui.theme.TodFilesColors
import com.example.ui.theme.TodFilesRadius

private val HomeHeroCardShape = RoundedCornerShape(20.dp)
private val HomeCategoryCardShape = RoundedCornerShape(18.dp)
private val HomeProgressShape = RoundedCornerShape(50)

/**
 * Horizontal storage card matching the reference home screen:
 * - Left: trapezoidal gray storage drive vector with green LED (teal overlay for removable SD/USB)
 * - Center/Right: title, real used/total/percent meta line, cyan linear progress bar
 * - Right: multicolor pie Analyze pill button when enabled
 */
@Composable
fun HomeStorageHeroCard(
    title: String,
    metaLine: String,
    usedFraction: Float,
    isPrimary: Boolean,
    showAnalyzeAction: Boolean,
    scaleFactor: Float,
    tag: String,
    onOpenVolume: () -> Unit,
    onAnalyze: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val ext = LocalTodFilesColors.current
    val cardBg = ext.cardSurface
    val cardBorder = ext.cardBorder
    val mutedText = when {
        ext.isPaperTheme -> ext.mutedText
        ext.isAmoledDark -> TodFilesColors.HomeTextMutedDark
        else -> TodFilesColors.HomeTextMutedLight
    }
    val trackBg = ext.progressTrack
    val clamped = usedFraction.coerceIn(0f, 1f)
    val driveSize = (62f * scaleFactor.coerceIn(0.85f, 1.15f)).dp
    val interaction = remember { MutableInteractionSource() }
    val cardA11y = if (metaLine.isNotBlank()) "$title, $metaLine" else title

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .hyperOsPressScale(interaction, pressedScale = 0.98f)
            .then(if (ext.isPaperTheme) Modifier.paperCardSurface(20.dp, tag)
                else Modifier.clip(HomeHeroCardShape).background(cardBg).border(1.dp, cardBorder, HomeHeroCardShape))
            .clickable(
                interactionSource = interaction,
                indication = ripple(bounded = true),
                role = Role.Button,
                onClick = onOpenVolume
            )
            .semantics { contentDescription = cardA11y }
            .padding(horizontal = 16.dp, vertical = 14.dp)
            .testTag(tag)
    ) {
        val compactHero = maxWidth < 310.dp

        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.size(driveSize).paperMatteIconLayer(ext.themeMode)
            ) {
                Image(
                    painter = painterResource(id = R.drawable.ic_home_storage),
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    colorFilter = if (ext.themeMode == ThemeMode.PAPER_CHARCOAL) {
                        ColorFilter.lighting(Color(0xFFF2ECE2), Color(0xFF1A1816))
                    } else null,
                    modifier = Modifier.size(driveSize)
                )
                if (!isPrimary) {
                    Canvas(modifier = Modifier.size(driveSize)) {
                        drawCircle(
                            color = TodFilesColors.DriveLedTeal,
                            radius = size.width * (2.5f / 64f),
                            center = Offset(
                                x = size.width * (15.5f / 64f),
                                y = size.height * (47.5f / 64f)
                            )
                        )
                    }
                }
            }

            Spacer(Modifier.width(14.dp))

            Column(modifier = Modifier.weight(1f)) {
                if (compactHero) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 16.sp,
                            lineHeight = 20.sp
                        ),
                        color = MaterialTheme.colorScheme.onBackground,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (metaLine.isNotBlank()) {
                        Spacer(Modifier.height(3.dp))
                        Text(
                            text = metaLine,
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp),
                            color = mutedText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (showAnalyzeAction && onAnalyze != null) {
                        Spacer(Modifier.height(8.dp))
                        HomeAnalyzePill(onClick = onAnalyze)
                    }
                } else {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = title,
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 17.sp,
                                    lineHeight = 21.sp
                                ),
                                color = MaterialTheme.colorScheme.onBackground,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (metaLine.isNotBlank()) {
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = metaLine,
                                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp),
                                    color = mutedText,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        if (showAnalyzeAction && onAnalyze != null) {
                            Spacer(Modifier.width(10.dp))
                            HomeAnalyzePill(onClick = onAnalyze)
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .clip(HomeProgressShape)
                        .background(trackBg)
                ) {
                    if (clamped > 0f) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(clamped.coerceAtLeast(0.02f))
                                .fillMaxHeight()
                                .clip(HomeProgressShape)
                                .background(if (ext.isPaperTheme) MaterialTheme.colorScheme.primary else TodFilesColors.HomeProgressCyan)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HomeAnalyzePill(
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val ext = LocalTodFilesColors.current
    val pillBg = ext.pillSurface
    val pillBorder = ext.pillBorder
    val interaction = remember { MutableInteractionSource() }

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .minimumInteractiveComponentSize()
            .clip(TodFilesRadius.Pill)
            .clickable(
                interactionSource = interaction,
                indication = ripple(bounded = true),
                role = Role.Button,
                onClick = onClick
            )
            .testTag("cat_analysis")
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .then(
                    if (ext.isPaperTheme) Modifier.paperCardSurface(50.dp, "home_analyze_pill")
                    else Modifier.clip(TodFilesRadius.Pill).background(pillBg).border(1.dp, pillBorder, TodFilesRadius.Pill)
                )
                .padding(horizontal = 12.dp, vertical = 7.dp)
        ) {
            Image(
                painter = painterResource(id = R.drawable.ic_home_analyze),
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.size(19.dp).paperMatteIconLayer(ext.themeMode)
            )
            Spacer(Modifier.width(7.dp))
            Text(
                text = stringResource(R.string.home_action_analyze),
                style = MaterialTheme.typography.labelLarge.copy(
                    fontWeight = FontWeight.Medium,
                    fontSize = 13.sp
                ),
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

/**
 * Rounded bordered category card matching the 3x3 reference grid on both AMOLED dark and light themes.
 */
@Composable
fun HomeCategoryCard(
    title: String,
    subtitle: String?,
    iconSize: Dp,
    minHeight: Dp,
    tag: String,
    onClick: () -> Unit,
    iconContent: @Composable () -> Unit,
    modifier: Modifier = Modifier
) {
    val ext = LocalTodFilesColors.current
    val cardBg = ext.cardSurface
    val cardBorder = ext.cardBorder
    val mutedText = when {
        ext.isPaperTheme -> ext.mutedText
        ext.isAmoledDark -> TodFilesColors.HomeTextMutedDark
        else -> TodFilesColors.HomeTextMutedLight
    }
    val interaction = remember { MutableInteractionSource() }
    val a11yText = if (!subtitle.isNullOrBlank()) "$title, $subtitle" else title
    val textScale = (iconSize.value / 54f).coerceIn(0.9f, 1.45f)
    val medallionShape = RoundedCornerShape((iconSize * 0.30f).coerceIn(12.dp, 26.dp))

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = minHeight)
            .hyperOsPressScale(interaction, pressedScale = 0.95f)
            .then(if (ext.isPaperTheme) Modifier.paperCardSurface(18.dp, tag)
                else Modifier.clip(HomeCategoryCardShape).background(cardBg).border(1.dp, cardBorder, HomeCategoryCardShape))
            .clickable(
                interactionSource = interaction,
                indication = ripple(bounded = true),
                role = Role.Button,
                onClick = onClick
            )
            .semantics { contentDescription = a11yText }
            .padding(horizontal = 8.dp, vertical = 16.dp)
            .testTag(tag)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(if (ext.isPaperTheme && !ext.isAmoledDark) iconSize * 1.22f else iconSize)
                .then(
                    if (ext.isPaperTheme && !ext.isAmoledDark) {
                        Modifier
                            .clip(medallionShape)
                            .background(androidx.compose.ui.graphics.Color(0xFFFFFCF6).copy(alpha = 0.70f))
                            .border(1.dp, cardBorder.copy(alpha = 0.65f), medallionShape)
                            .padding(iconSize * 0.11f)
                    } else {
                        Modifier
                    }
                )
                .paperMatteIconLayer(ext.themeMode)
        ) {
            iconContent()
        }
        Spacer(Modifier.height(12.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.bodyMedium.copy(
                fontWeight = FontWeight.Medium,
                fontSize = (14.5f * textScale).sp,
                lineHeight = (18f * textScale).sp
            ),
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(3.dp))
        Text(
            text = subtitle ?: " ",
            style = MaterialTheme.typography.bodySmall.copy(
                fontSize = (12f * textScale).sp,
                lineHeight = (15f * textScale).sp
            ),
            color = mutedText,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
fun HomePermissionBanner(
    onRequestPermission: () -> Unit,
    modifier: Modifier = Modifier
) {
    val ext = LocalTodFilesColors.current
    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(TodFilesRadius.OneUiCard)
            .border(1.dp, TodFilesColors.ElectricBlue.copy(alpha = 0.55f), TodFilesRadius.OneUiCard)
            .background(
                Brush.linearGradient(
                    listOf(
                        TodFilesColors.ElectricBlue.copy(alpha = 0.12f),
                        TodFilesColors.CyanAccent.copy(alpha = 0.05f)
                    )
                )
            )
            .padding(16.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                HyperOsSquircleBadge(
                    icon = Icons.Filled.Shield,
                    color = TodFilesColors.ElectricBlue,
                    contentDescription = null,
                    size = 38.dp,
                    solidFill = true
                )
                Spacer(Modifier.width(12.dp))
                Text(
                    text = stringResource(R.string.perm_title),
                    style = MaterialTheme.typography.titleMedium
                )
            }
            Text(
                text = stringResource(R.string.perm_body),
                style = MaterialTheme.typography.bodyMedium,
                color = ext.mutedText
            )
            Button(
                onClick = onRequestPermission,
                shape = TodFilesRadius.Pill,
                colors = ButtonDefaults.buttonColors(containerColor = TodFilesColors.ElectricBlue),
                modifier = Modifier.testTag("grant_permission_button")
            ) {
                Text(stringResource(R.string.perm_grant))
            }
        }
    }
}

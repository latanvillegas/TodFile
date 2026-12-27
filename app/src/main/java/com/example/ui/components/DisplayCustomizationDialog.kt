package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Reorder
import androidx.compose.material.icons.filled.TableRows
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.core.fs.DisplayLayoutMath
import com.example.core.fs.DisplaySettings
import com.example.core.fs.FileItem
import com.example.core.fs.FileKind
import com.example.core.fs.ViewMode
import com.example.ui.theme.LocalTodFilesColors
import com.example.ui.theme.TodFilesColors
import com.example.ui.theme.TodFilesRadius
import kotlin.math.roundToInt

fun viewModeLabelRes(mode: ViewMode): Int = when (mode) {
    ViewMode.DETAILED -> R.string.action_view_detailed
    ViewMode.COMPACT_LIST -> R.string.action_view_compact
    ViewMode.EXTENDED_LIST -> R.string.action_view_extended
    ViewMode.GRID -> R.string.action_view_grid
    ViewMode.GALLERY -> R.string.action_view_gallery
    ViewMode.MOSAIC -> R.string.action_view_mosaic
}

fun viewModeIcon(mode: ViewMode): ImageVector = when (mode) {
    ViewMode.DETAILED -> Icons.Filled.TableRows
    ViewMode.COMPACT_LIST -> Icons.Filled.Reorder
    ViewMode.EXTENDED_LIST -> Icons.AutoMirrored.Filled.ViewList
    ViewMode.GRID -> Icons.Filled.GridView
    ViewMode.GALLERY -> Icons.Filled.PhotoLibrary
    ViewMode.MOSAIC -> Icons.Filled.Apps
}

@Composable
fun DisplayCustomizationDialog(
    globalSettings: DisplaySettings,
    modifier: Modifier = Modifier,
    folderPath: String? = null,
    folderOverride: DisplaySettings? = null,
    previewItems: List<FileItem> = emptyList(),
    onApply: (DisplaySettings, String?) -> Unit,
    onReset: (String?) -> Unit,
    onDismiss: () -> Unit
) {
    val ext = LocalTodFilesColors.current
    val supportsFolderScope = !folderPath.isNullOrBlank()
    var applyToFolder by remember(folderPath, folderOverride) {
        mutableStateOf(supportsFolderScope && folderOverride != null)
    }
    var draft by remember(globalSettings, folderOverride, applyToFolder) {
        mutableStateOf(
            if (applyToFolder) (folderOverride ?: globalSettings).normalized()
            else globalSettings.normalized()
        )
    }
    val sampleFolder = stringResource(R.string.display_sample_folder)
    val samplePhoto = stringResource(R.string.display_sample_photo)
    val sampleDoc = stringResource(R.string.display_sample_doc)
    val effectivePreview = remember(previewItems, sampleFolder, samplePhoto, sampleDoc) {
        if (previewItems.size >= 3) {
            previewItems.take(4)
        } else {
            listOf(
                FileItem("__preview__/dir", sampleFolder, true, 0L, System.currentTimeMillis(), FileKind.FOLDER, childCount = 12),
                FileItem("__preview__/img", samplePhoto, false, 2_450_000L, System.currentTimeMillis(), FileKind.IMAGE),
                FileItem("__preview__/doc", sampleDoc, false, 18_400L, System.currentTimeMillis(), FileKind.TEXT)
            )
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = TodFilesRadius.OneUiCard,
        containerColor = MaterialTheme.colorScheme.surface,
        modifier = modifier.testTag("display_customization_dialog"),
        title = {
            Text(
                text = stringResource(R.string.display_custom_title),
                style = MaterialTheme.typography.titleLarge
            )
        },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 520.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                if (supportsFolderScope) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        ScopeChip(
                            label = stringResource(R.string.display_scope_global),
                            selected = !applyToFolder,
                            onClick = { applyToFolder = false },
                            modifier = Modifier.weight(1f).testTag("display_scope_global")
                        )
                        ScopeChip(
                            label = stringResource(R.string.display_scope_folder),
                            selected = applyToFolder,
                            onClick = { applyToFolder = true },
                            modifier = Modifier.weight(1f).testTag("display_scope_folder")
                        )
                    }
                    if (folderOverride != null) {
                        Text(
                            text = stringResource(R.string.display_folder_custom_badge),
                            style = MaterialTheme.typography.labelSmall,
                            color = TodFilesColors.SettingsTeal
                        )
                    }
                }

                // Immediate live preview card
                Text(
                    text = stringResource(R.string.display_preview_label),
                    style = MaterialTheme.typography.labelMedium,
                    color = ext.mutedText
                )
                DisplayLivePreview(
                    settings = draft,
                    items = effectivePreview
                )

                HorizontalDivider(thickness = 1.dp, color = ext.border)

                // 6-mode selector (2 rows x 3 columns)
                Text(
                    text = stringResource(R.string.display_view_mode_label),
                    style = MaterialTheme.typography.labelMedium,
                    color = ext.mutedText
                )
                val rows = ViewMode.entries.chunked(3)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    rows.forEach { rowModes ->
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            rowModes.forEach { mode ->
                                ViewModeOptionTile(
                                    mode = mode,
                                    selected = draft.viewMode == mode,
                                    onClick = { draft = draft.copy(viewMode = mode).normalized() },
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("display_mode_${mode.name.lowercase()}")
                                )
                            }
                        }
                    }
                }

                HorizontalDivider(thickness = 1.dp, color = ext.border)

                // Icon / thumbnail scale: 50% - 250%
                DisplaySliderRow(
                    label = stringResource(R.string.display_icon_scale),
                    valueText = stringResource(R.string.display_percent_value, draft.iconScalePercent),
                    value = draft.iconScalePercent.toFloat(),
                    range = DisplayLayoutMath.MIN_ICON_SCALE.toFloat()..DisplayLayoutMath.MAX_ICON_SCALE.toFloat(),
                    steps = ((DisplayLayoutMath.MAX_ICON_SCALE - DisplayLayoutMath.MIN_ICON_SCALE) / 5) - 1,
                    onValueChange = { raw ->
                        val snapped = ((raw / 5f).roundToInt() * 5)
                            .coerceIn(DisplayLayoutMath.MIN_ICON_SCALE, DisplayLayoutMath.MAX_ICON_SCALE)
                        draft = draft.copy(iconScalePercent = snapped).normalized()
                    },
                    testTag = "slider_icon_scale"
                )

                // Independent text size: 75% - 160%
                DisplaySliderRow(
                    label = stringResource(R.string.display_text_scale),
                    valueText = stringResource(R.string.display_percent_value, draft.textScalePercent),
                    value = draft.textScalePercent.toFloat(),
                    range = DisplayLayoutMath.MIN_TEXT_SCALE.toFloat()..DisplayLayoutMath.MAX_TEXT_SCALE.toFloat(),
                    steps = ((DisplayLayoutMath.MAX_TEXT_SCALE - DisplayLayoutMath.MIN_TEXT_SCALE) / 5) - 1,
                    onValueChange = { raw ->
                        val snapped = ((raw / 5f).roundToInt() * 5)
                            .coerceIn(DisplayLayoutMath.MIN_TEXT_SCALE, DisplayLayoutMath.MAX_TEXT_SCALE)
                        draft = draft.copy(textScalePercent = snapped).normalized()
                    },
                    testTag = "slider_text_scale"
                )

                // Row height: 0 = Auto, else 36..144 dp
                val rowSliderMin = (DisplayLayoutMath.MIN_ROW_HEIGHT_DP - 4).toFloat()
                DisplaySliderRow(
                    label = stringResource(R.string.display_row_height),
                    valueText = if (draft.rowHeightDp <= 0) {
                        stringResource(R.string.display_auto)
                    } else {
                        stringResource(R.string.display_dp_value, draft.rowHeightDp)
                    },
                    value = if (draft.rowHeightDp <= 0) rowSliderMin else draft.rowHeightDp.toFloat(),
                    range = rowSliderMin..DisplayLayoutMath.MAX_ROW_HEIGHT_DP.toFloat(),
                    steps = ((DisplayLayoutMath.MAX_ROW_HEIGHT_DP - rowSliderMin.toInt()) / 4) - 1,
                    onValueChange = { raw ->
                        val snapped = ((raw / 4f).roundToInt() * 4)
                        draft = draft.copy(
                            rowHeightDp = if (snapped < DisplayLayoutMath.MIN_ROW_HEIGHT_DP) 0 else snapped
                        ).normalized()
                    },
                    testTag = "slider_row_height"
                )

                // Item spacing: 0..24 dp
                DisplaySliderRow(
                    label = stringResource(R.string.display_spacing),
                    valueText = stringResource(R.string.display_dp_value, draft.itemSpacingDp),
                    value = draft.itemSpacingDp.toFloat(),
                    range = DisplayLayoutMath.MIN_SPACING_DP.toFloat()..DisplayLayoutMath.MAX_SPACING_DP.toFloat(),
                    steps = (DisplayLayoutMath.MAX_SPACING_DP - DisplayLayoutMath.MIN_SPACING_DP) - 1,
                    onValueChange = { raw ->
                        draft = draft.copy(itemSpacingDp = raw.roundToInt()).normalized()
                    },
                    testTag = "slider_item_spacing"
                )

                // Columns: 0 = Auto, else 1..8 (relevant to Grid/Gallery/Mosaic)
                DisplaySliderRow(
                    label = stringResource(R.string.display_columns),
                    valueText = if (draft.manualColumns <= 0) {
                        stringResource(R.string.display_auto)
                    } else {
                        stringResource(R.string.display_columns_value, draft.manualColumns)
                    },
                    value = draft.manualColumns.toFloat(),
                    range = 0f..DisplayLayoutMath.MAX_MANUAL_COLUMNS.toFloat(),
                    steps = DisplayLayoutMath.MAX_MANUAL_COLUMNS - 1,
                    onValueChange = { raw ->
                        draft = draft.copy(manualColumns = raw.roundToInt()).normalized()
                    },
                    testTag = "slider_manual_columns"
                )
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(
                    onClick = {
                        val scopePath = if (applyToFolder) folderPath else null
                        onReset(scopePath)
                        draft = if (applyToFolder) globalSettings.normalized() else DisplaySettings()
                    },
                    modifier = Modifier.testTag("display_reset_button")
                ) {
                    Text(
                        text = stringResource(
                            if (applyToFolder && folderOverride != null) R.string.action_revert_global
                            else R.string.action_reset
                        ),
                        color = MaterialTheme.colorScheme.error
                    )
                }
                TextButton(onClick = onDismiss) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val scopePath = if (applyToFolder) folderPath else null
                    onApply(draft.normalized(), scopePath)
                    onDismiss()
                },
                modifier = Modifier.testTag("display_apply_button")
            ) {
                Text(stringResource(R.string.action_save), color = TodFilesColors.SettingsTeal)
            }
        }
    )
}

@Composable
private fun ScopeChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val ext = LocalTodFilesColors.current
    val shape = TodFilesRadius.Pill
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(shape)
            .border(1.dp, if (selected) TodFilesColors.SettingsTeal else ext.border, shape)
            .background(
                if (selected) TodFilesColors.SettingsTeal.copy(alpha = 0.16f)
                else Color.Transparent
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = if (selected) TodFilesColors.SettingsTeal else MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun ViewModeOptionTile(
    mode: ViewMode,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val ext = LocalTodFilesColors.current
    val shape = RoundedCornerShape(14.dp)
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = modifier
            .heightIn(min = 56.dp)
            .clip(shape)
            .border(1.dp, if (selected) TodFilesColors.SettingsTeal else ext.border, shape)
            .background(
                if (selected) TodFilesColors.SettingsTeal.copy(alpha = 0.14f)
                else Color.Transparent
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 6.dp)
    ) {
        Icon(
            imageVector = viewModeIcon(mode),
            contentDescription = stringResource(viewModeLabelRes(mode)),
            tint = if (selected) TodFilesColors.SettingsTeal else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.size(18.dp)
        )
        Spacer(Modifier.height(3.dp))
        Text(
            text = stringResource(viewModeLabelRes(mode)),
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
            color = if (selected) TodFilesColors.SettingsTeal else ext.mutedText,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun DisplaySliderRow(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    steps: Int,
    onValueChange: (Float) -> Unit,
    testTag: String
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = valueText,
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                color = TodFilesColors.SettingsTeal
            )
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onValueChange,
            valueRange = range,
            steps = steps.coerceAtLeast(0),
            colors = SliderDefaults.colors(
                thumbColor = TodFilesColors.SettingsTeal,
                activeTrackColor = TodFilesColors.SettingsTeal
            ),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .testTag(testTag)
        )
    }
}

@Composable
private fun DisplayLivePreview(
    settings: DisplaySettings,
    items: List<FileItem>
) {
    val ext = LocalTodFilesColors.current
    val shape = RoundedCornerShape(16.dp)
    val iconDp = DisplayLayoutMath.effectiveIconSizeDp(settings).coerceIn(18f, 132f).dp
    val textScale = DisplayLayoutMath.effectiveTextScale(settings)
    val gapDp = DisplayLayoutMath.effectiveSpacingDp(settings).coerceAtMost(18f).dp
    val previewRowHeight = DisplayLayoutMath.effectiveRowHeightDp(settings).coerceIn(32f, 156f).dp

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .border(1.dp, ext.border, shape)
            .background(MaterialTheme.colorScheme.background)
            .padding(8.dp)
    ) {
        val sample = items.take(3)
        if (DisplayLayoutMath.isGridMode(settings.viewMode)) {
            val cols = DisplayLayoutMath.resolveGridColumns(
                mode = settings.viewMode,
                availableWidthDp = maxWidth.value,
                iconScalePercent = settings.iconScalePercent,
                spacingDp = settings.itemSpacingDp,
                manualColumns = settings.manualColumns
            ).coerceIn(1, 4)
            val displayRows = sample.chunked(cols)
            Column(verticalArrangement = Arrangement.spacedBy(gapDp)) {
                displayRows.forEach { rowItems ->
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(gapDp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        rowItems.forEach { item ->
                            val (icon, tint) = kindVisual(item.kind)
                            val tileShape = RoundedCornerShape(if (settings.viewMode == ViewMode.MOSAIC) 8.dp else 12.dp)
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(tileShape)
                                    .border(1.dp, ext.border, tileShape)
                                    .padding(if (settings.viewMode == ViewMode.MOSAIC) 4.dp else 6.dp)
                            ) {
                                if (settings.viewMode == ViewMode.GALLERY) {
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .aspectRatio(4f / 3f)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(tint.copy(alpha = 0.14f))
                                    ) {
                                        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(iconDp.coerceAtMost(42.dp)))
                                    }
                                } else {
                                    HyperOsSquircleBadge(
                                        icon = icon,
                                        color = tint,
                                        contentDescription = null,
                                        size = iconDp.coerceAtMost(56.dp)
                                    )
                                }
                                Spacer(Modifier.height(3.dp))
                                Text(
                                    text = item.name,
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = (10f * textScale).coerceIn(8f, 16f).sp),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        repeat(cols - rowItems.size) {
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(gapDp)) {
                sample.take(2).forEach { item ->
                    val (icon, tint) = kindVisual(item.kind)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = previewRowHeight)
                            .clip(RoundedCornerShape(10.dp))
                            .border(1.dp, ext.border, RoundedCornerShape(10.dp))
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        HyperOsSquircleBadge(
                            icon = icon,
                            color = tint,
                            contentDescription = null,
                            size = iconDp.coerceAtMost(52.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = item.name,
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontSize = (12f * textScale).coerceIn(9f, 19f).sp,
                                    fontWeight = FontWeight.Medium
                                ),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (settings.viewMode != ViewMode.COMPACT_LIST) {
                                Text(
                                    text = if (settings.viewMode == ViewMode.DETAILED) "RW-" else "2.4 MB",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontSize = (10f * textScale).coerceIn(8f, 15f).sp
                                    ),
                                    color = ext.mutedText,
                                    maxLines = 1
                                )
                            }
                        }
                        if (settings.viewMode == ViewMode.DETAILED) {
                            Text(
                                text = if (item.isDirectory) "12" else "2.4M",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = (10f * textScale).coerceIn(8f, 15f).sp
                                ),
                                color = ext.mutedText
                            )
                        }
                    }
                }
            }
        }
    }
}

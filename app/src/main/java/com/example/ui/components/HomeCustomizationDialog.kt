package com.example.ui.components

import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.StartLocation
import com.example.data.UserPrefs
import com.example.ui.theme.LocalTodFilesColors
import com.example.ui.theme.TodFilesColors
import com.example.ui.theme.TodFilesRadius
import java.io.File

/**
 * P3 — Advanced Home screen customization dialog:
 * - Show/hide category & quick access tiles
 * - Reorder tiles (up/down)
 * - Pin/unpin favorite files/folders
 * - Adaptive columns (Auto or 2..5) & item scale (80%..130%)
 * - Start location (Home, Internal storage, Last folder, Favorite folder)
 * - One-tap reset preserving app visual identity
 */
@Composable
fun HomeCustomizationDialog(
    userPrefs: UserPrefs,
    availableTiles: List<Pair<String, String>>, // (key, label)
    onSave: (
        hiddenKeys: Set<String>,
        tileOrder: List<String>,
        columns: Int,
        itemScalePct: Int,
        pinnedPaths: List<String>,
        startLocation: StartLocation,
        startFavoritePath: String?
    ) -> Unit,
    onReset: () -> Unit,
    onDismiss: () -> Unit
) {
    val ext = LocalTodFilesColors.current
    val initialOrder = remember(availableTiles, userPrefs.homeTileOrder) {
        val labelKeys = availableTiles.map { it.first }
        val kept = userPrefs.homeTileOrder.filter { it in labelKeys }
        val missing = labelKeys.filter { it !in kept }
        kept + missing
    }
    val labelMap = remember(availableTiles) { availableTiles.toMap() }

    var orderedKeys by remember { mutableStateOf(initialOrder) }
    var hiddenKeys by remember { mutableStateOf(userPrefs.homeHiddenTileKeys) }
    var columns by remember { mutableIntStateOf(userPrefs.homeColumns) }
    var scalePct by remember { mutableIntStateOf(userPrefs.homeItemScalePct) }
    var pinned by remember { mutableStateOf(userPrefs.homePinnedPaths) }
    var startLoc by remember { mutableStateOf(userPrefs.startLocation) }
    var startFav by remember { mutableStateOf(userPrefs.startFavoritePath ?: userPrefs.bookmarks.firstOrNull()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = TodFilesRadius.OneUiCard,
        title = { Text(stringResource(R.string.home_customize_title)) },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 460.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                Text(
                    text = stringResource(R.string.home_start_location),
                    style = MaterialTheme.typography.titleSmall,
                    color = TodFilesColors.SettingsTeal
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.horizontalScroll(rememberScrollState())
                ) {
                    StartLocation.entries.forEach { loc ->
                        val label = when (loc) {
                            StartLocation.HOME -> stringResource(R.string.drawer_home)
                            StartLocation.INTERNAL_STORAGE -> stringResource(R.string.main_storage)
                            StartLocation.LAST_FOLDER -> stringResource(R.string.home_start_last)
                            StartLocation.FAVORITE_FOLDER -> stringResource(R.string.picker_tab_favorites)
                        }
                        FilterChip(
                            selected = startLoc == loc,
                            onClick = { startLoc = loc },
                            label = { Text(label) }
                        )
                    }
                }
                if (startLoc == StartLocation.FAVORITE_FOLDER && userPrefs.bookmarks.isNotEmpty()) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.horizontalScroll(rememberScrollState())
                    ) {
                        userPrefs.bookmarks.take(8).forEach { bm ->
                            FilterChip(
                                selected = startFav == bm,
                                onClick = { startFav = bm },
                                label = { Text(File(bm).name.ifBlank { bm }, maxLines = 1) }
                            )
                        }
                    }
                }

                HorizontalDivider(thickness = 1.dp, color = ext.border)
                Text(
                    text = stringResource(R.string.display_columns),
                    style = MaterialTheme.typography.titleSmall,
                    color = TodFilesColors.SettingsTeal
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.horizontalScroll(rememberScrollState())
                ) {
                    listOf(0, 2, 3, 4, 5, 6).forEach { col ->
                        FilterChip(
                            selected = columns == col,
                            onClick = { columns = col },
                            label = {
                                Text(if (col == 0) stringResource(R.string.display_auto) else "$col")
                            }
                        )
                    }
                }
                Text(
                    text = stringResource(R.string.home_item_scale, scalePct),
                    style = MaterialTheme.typography.labelMedium
                )
                Slider(
                    value = scalePct.toFloat().coerceIn(80f, 220f),
                    onValueChange = { scalePct = it.toInt().coerceIn(80, 220) },
                    valueRange = 80f..220f
                )

                HorizontalDivider(thickness = 1.dp, color = ext.border)
                Text(
                    text = stringResource(R.string.home_tiles_order),
                    style = MaterialTheme.typography.titleSmall,
                    color = TodFilesColors.SettingsTeal
                )
                orderedKeys.forEachIndexed { idx, key ->
                    val label = labelMap[key] ?: key
                    val isVisible = key !in hiddenKeys
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        tonalElevation = 0.dp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, ext.border, RoundedCornerShape(10.dp))
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                        ) {
                            Checkbox(
                                checked = isVisible,
                                onCheckedChange = { checked ->
                                    hiddenKeys = if (checked) hiddenKeys - key else hiddenKeys + key
                                }
                            )
                            Text(
                                text = label,
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(
                                enabled = idx > 0,
                                onClick = {
                                    val m = orderedKeys.toMutableList()
                                    val tmp = m[idx - 1]; m[idx - 1] = m[idx]; m[idx] = tmp
                                    orderedKeys = m
                                }
                            ) {
                                Icon(Icons.Filled.ArrowUpward, contentDescription = stringResource(R.string.cd_previous))
                            }
                            IconButton(
                                enabled = idx < orderedKeys.lastIndex,
                                onClick = {
                                    val m = orderedKeys.toMutableList()
                                    val tmp = m[idx + 1]; m[idx + 1] = m[idx]; m[idx] = tmp
                                    orderedKeys = m
                                }
                            ) {
                                Icon(Icons.Filled.ArrowDownward, contentDescription = stringResource(R.string.cd_next))
                            }
                        }
                    }
                }

                if (userPrefs.bookmarks.isNotEmpty() || pinned.isNotEmpty()) {
                    HorizontalDivider(thickness = 1.dp, color = ext.border)
                    Text(
                        text = stringResource(R.string.home_pinned_favorites),
                        style = MaterialTheme.typography.titleSmall,
                        color = TodFilesColors.SettingsTeal
                    )
                    userPrefs.bookmarks.take(12).forEach { bm ->
                        val isPinned = bm in pinned
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                            Checkbox(
                                checked = isPinned,
                                onCheckedChange = { checked ->
                                    pinned = if (checked) (pinned + bm).distinct().take(24)
                                    else pinned.filterNot { it == bm }
                                }
                            )
                            Text(
                                text = File(bm).name.ifBlank { bm },
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            if (isPinned) {
                                IconButton(onClick = { pinned = pinned.filterNot { it == bm } }) {
                                    Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.action_remove))
                                }
                            }
                        }
                    }
                }
            }
        },
        dismissButton = {
            Row {
                TextButton(
                    onClick = {
                        onReset()
                        onDismiss()
                    }
                ) {
                    Text(stringResource(R.string.action_reset))
                }
                TextButton(onClick = onDismiss) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onSave(hiddenKeys, orderedKeys, columns, scalePct, pinned, startLoc, startFav)
                    onDismiss()
                }
            ) {
                Text(stringResource(R.string.action_save))
            }
        }
    )
}

package com.example.ui.components

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.fs.LocalPlaylist
import com.example.core.fs.PlaylistUtils
import com.example.core.fs.StorageVolumeInfo
import com.example.ui.theme.LocalTodFilesColors
import com.example.ui.theme.TodFilesColors
import com.example.ui.theme.TodFilesRadius
import kotlinx.coroutines.launch
import java.io.File
import java.util.UUID

/**
 * Local M3U / M3U8 playlist manager (strictly offline; rejects remote URLs and HLS manifests).
 */
@Composable
fun PlaylistDialog(
    playlists: List<LocalPlaylist>,
    pendingTrackToAdd: String? = null,
    volumes: List<StorageVolumeInfo> = emptyList(),
    bookmarks: List<String> = emptyList(),
    recentPaths: List<String> = emptyList(),
    onSavePlaylists: (List<LocalPlaylist>) -> Unit,
    onPlayQueue: (List<String>, Int) -> Unit,
    onNotify: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val resources = LocalResources.current
    val ext = LocalTodFilesColors.current
    val scope = rememberCoroutineScope()

    var activePlaylistId by remember { mutableStateOf<String?>(null) }
    var newNameInput by remember { mutableStateOf("") }
    var showCreate by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<LocalPlaylist?>(null) }
    var showImportPicker by remember { mutableStateOf(false) }
    var showExportPicker by remember { mutableStateOf<LocalPlaylist?>(null) }

    val activePlaylist = playlists.firstOrNull { it.id == activePlaylistId }

    if (showImportPicker) {
        UniversalPickerDialog(
            mode = PickerMode.SINGLE_FILE,
            title = stringResource(R.string.playlist_import),
            initialPath = volumes.firstOrNull { it.isPrimary }?.path ?: "/sdcard",
            volumes = volumes,
            bookmarks = bookmarks,
            recentPaths = recentPaths,
            allowedExtensions = setOf("m3u", "m3u8"),
            onDismiss = { showImportPicker = false },
            onConfirmPaths = { picked ->
                val path = picked.firstOrNull() ?: return@UniversalPickerDialog
                scope.launch {
                    val file = File(path)
                    PlaylistUtils.importPlaylist(file)
                        .onSuccess { report ->
                            if (report.isHlsManifest) {
                                onNotify(resources.getString(R.string.playlist_hls_rejected))
                            } else if (report.tracks.isEmpty()) {
                                onNotify(resources.getString(R.string.playlist_import_empty))
                            } else {
                                val created = LocalPlaylist(
                                    id = UUID.randomUUID().toString(),
                                    name = file.nameWithoutExtension.ifBlank { "Playlist" },
                                    trackPaths = report.tracks
                                )
                                onSavePlaylists(listOf(created) + playlists)
                                onNotify(
                                    resources.getString(
                                        R.string.playlist_import_summary,
                                        report.tracks.size,
                                        report.rejectedRemoteCount,
                                        report.missingCount
                                    )
                                )
                            }
                        }
                        .onFailure {
                            onNotify(it.message ?: resources.getString(R.string.playlist_import_empty))
                        }
                }
            }
        )
    }

    showExportPicker?.let { pl ->
        UniversalPickerDialog(
            mode = PickerMode.FOLDER,
            title = stringResource(R.string.playlist_export),
            initialPath = volumes.firstOrNull { it.isPrimary }?.path ?: "/sdcard",
            volumes = volumes,
            bookmarks = bookmarks,
            recentPaths = recentPaths,
            requireWritable = true,
            onDismiss = { showExportPicker = null },
            onConfirmPaths = { picked ->
                val dir = picked.firstOrNull() ?: return@UniversalPickerDialog
                scope.launch {
                    val safeName = pl.name.replace(Regex("[/:*?\"<>|]"), "_").ifBlank { "playlist" }
                    val dest = File(dir, "$safeName.m3u8")
                    PlaylistUtils.exportPlaylist(pl, dest)
                        .onSuccess { onNotify(resources.getString(R.string.playlist_exported, it.name)) }
                        .onFailure { onNotify(it.message ?: resources.getString(R.string.playlist_export_error)) }
                }
            }
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = TodFilesRadius.OneUiCard,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.AutoMirrored.Filled.QueueMusic, contentDescription = null, tint = TodFilesColors.SettingsTeal)
                Spacer(Modifier.width(8.dp))
                Text(
                    text = activePlaylist?.name ?: stringResource(R.string.playlist_title),
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (activePlaylist == null) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { newNameInput = ""; showCreate = true }) {
                            Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(stringResource(R.string.playlist_new))
                        }
                        OutlinedButton(onClick = { showImportPicker = true }) {
                            Text(stringResource(R.string.playlist_import))
                        }
                    }
                    if (pendingTrackToAdd != null) {
                        Text(
                            text = stringResource(R.string.playlist_add_track_hint, File(pendingTrackToAdd).name),
                            style = MaterialTheme.typography.labelSmall,
                            color = TodFilesColors.SettingsTeal,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    HorizontalDivider(thickness = 1.dp, color = ext.border)
                    if (playlists.isEmpty()) {
                        Text(
                            text = stringResource(R.string.playlist_empty),
                            style = MaterialTheme.typography.bodySmall,
                            color = ext.mutedText,
                            modifier = Modifier.padding(vertical = 12.dp)
                        )
                    } else {
                        LazyColumn(
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.heightIn(max = 320.dp)
                        ) {
                            itemsIndexed(playlists) { _, pl ->
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .border(1.dp, ext.border, RoundedCornerShape(10.dp))
                                        .clickable {
                                            if (pendingTrackToAdd != null) {
                                                if (pendingTrackToAdd !in pl.trackPaths) {
                                                    val updated = playlists.map {
                                                        if (it.id == pl.id) it.copy(
                                                            trackPaths = it.trackPaths + pendingTrackToAdd,
                                                            updatedAt = System.currentTimeMillis()
                                                        ) else it
                                                    }
                                                    onSavePlaylists(updated)
                                                    onNotify(resources.getString(R.string.playlist_track_added, pl.name))
                                                }
                                                onDismiss()
                                            } else {
                                                activePlaylistId = pl.id
                                            }
                                        }
                                        .padding(horizontal = 10.dp, vertical = 6.dp)
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            pl.name,
                                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            resources.getQuantityString(
                                                R.plurals.playlist_track_count,
                                                pl.trackPaths.size,
                                                pl.trackPaths.size
                                            ),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = ext.mutedText
                                        )
                                    }
                                    IconButton(
                                        enabled = pl.trackPaths.isNotEmpty(),
                                        onClick = {
                                            val valid = pl.trackPaths.filter { File(it).exists() }
                                            if (valid.isEmpty()) {
                                                onNotify(resources.getString(R.string.playlist_missing_all))
                                            } else {
                                                onPlayQueue(valid, 0)
                                                onDismiss()
                                            }
                                        }
                                    ) {
                                        Icon(Icons.Filled.PlayArrow, contentDescription = stringResource(R.string.action_play))
                                    }
                                    IconButton(onClick = { renameTarget = pl; newNameInput = pl.name }) {
                                        Icon(Icons.Filled.Edit, contentDescription = stringResource(R.string.action_rename), modifier = Modifier.size(18.dp))
                                    }
                                    IconButton(onClick = {
                                        onSavePlaylists(playlists.filterNot { it.id == pl.id })
                                    }) {
                                        Icon(
                                            Icons.Filled.Delete,
                                            contentDescription = stringResource(R.string.action_delete),
                                            tint = MaterialTheme.colorScheme.error,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { activePlaylistId = null }) {
                            Text(stringResource(R.string.cd_back))
                        }
                        OutlinedButton(onClick = { showExportPicker = activePlaylist }) {
                            Text(stringResource(R.string.playlist_export))
                        }
                        OutlinedButton(
                            enabled = activePlaylist.trackPaths.isNotEmpty(),
                            onClick = {
                                val valid = activePlaylist.trackPaths.filter { File(it).exists() }
                                if (valid.isEmpty()) onNotify(resources.getString(R.string.playlist_missing_all))
                                else {
                                    onPlayQueue(valid, 0)
                                    onDismiss()
                                }
                            }
                        ) {
                            Text(stringResource(R.string.action_play))
                        }
                    }
                    HorizontalDivider(thickness = 1.dp, color = ext.border)
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.heightIn(max = 320.dp)
                    ) {
                        itemsIndexed(activePlaylist.trackPaths) { idx, trackPath ->
                            val exists = remember(trackPath) { File(trackPath).exists() }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable(enabled = exists) {
                                        val valid = activePlaylist.trackPaths.filter { File(it).exists() }
                                        val startIdx = valid.indexOf(trackPath).coerceAtLeast(0)
                                        onPlayQueue(valid, startIdx)
                                        onDismiss()
                                    }
                                    .padding(horizontal = 6.dp, vertical = 4.dp)
                            ) {
                                Text(
                                    text = File(trackPath).name,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (exists) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(
                                    enabled = idx > 0,
                                    onClick = {
                                        val list = activePlaylist.trackPaths.toMutableList()
                                        val item = list.removeAt(idx)
                                        list.add(idx - 1, item)
                                        onSavePlaylists(playlists.map {
                                            if (it.id == activePlaylist.id) it.copy(trackPaths = list) else it
                                        })
                                    }
                                ) {
                                    Icon(Icons.Filled.ArrowUpward, contentDescription = null, modifier = Modifier.size(16.dp))
                                }
                                IconButton(
                                    enabled = idx < activePlaylist.trackPaths.lastIndex,
                                    onClick = {
                                        val list = activePlaylist.trackPaths.toMutableList()
                                        val item = list.removeAt(idx)
                                        list.add(idx + 1, item)
                                        onSavePlaylists(playlists.map {
                                            if (it.id == activePlaylist.id) it.copy(trackPaths = list) else it
                                        })
                                    }
                                ) {
                                    Icon(Icons.Filled.ArrowDownward, contentDescription = null, modifier = Modifier.size(16.dp))
                                }
                                IconButton(onClick = {
                                    val list = activePlaylist.trackPaths.toMutableList().apply { removeAt(idx) }
                                    onSavePlaylists(playlists.map {
                                        if (it.id == activePlaylist.id) it.copy(trackPaths = list) else it
                                    })
                                }) {
                                    Icon(
                                        Icons.Filled.Delete,
                                        contentDescription = stringResource(R.string.action_delete),
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_close)) }
        }
    )

    if (showCreate) {
        AlertDialog(
            onDismissRequest = { showCreate = false },
            shape = TodFilesRadius.OneUiCard,
            title = { Text(stringResource(R.string.playlist_new)) },
            text = {
                OutlinedTextField(
                    value = newNameInput,
                    onValueChange = { newNameInput = it },
                    singleLine = true,
                    label = { Text(stringResource(R.string.playlist_name_hint)) }
                )
            },
            confirmButton = {
                TextButton(
                    enabled = newNameInput.isNotBlank(),
                    onClick = {
                        val tracks = if (pendingTrackToAdd != null) listOf(pendingTrackToAdd) else emptyList()
                        val created = LocalPlaylist(
                            id = UUID.randomUUID().toString(),
                            name = newNameInput.trim(),
                            trackPaths = tracks
                        )
                        onSavePlaylists(listOf(created) + playlists)
                        showCreate = false
                    }
                ) { Text(stringResource(R.string.action_ok)) }
            },
            dismissButton = {
                TextButton(onClick = { showCreate = false }) { Text(stringResource(R.string.action_cancel)) }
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
                    value = newNameInput,
                    onValueChange = { newNameInput = it },
                    singleLine = true,
                    label = { Text(stringResource(R.string.playlist_name_hint)) }
                )
            },
            confirmButton = {
                TextButton(
                    enabled = newNameInput.isNotBlank(),
                    onClick = {
                        onSavePlaylists(playlists.map {
                            if (it.id == target.id) it.copy(name = newNameInput.trim()) else it
                        })
                        renameTarget = null
                    }
                ) { Text(stringResource(R.string.action_ok)) }
            },
            dismissButton = {
                TextButton(onClick = { renameTarget = null }) { Text(stringResource(R.string.action_cancel)) }
            }
        )
    }
}

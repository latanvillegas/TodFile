package com.example.ui.components

import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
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
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.fs.AudioTagData
import com.example.core.fs.Id3TagWriter
import com.example.ui.theme.LocalTodFilesColors
import com.example.ui.theme.TodFilesColors
import com.example.ui.theme.TodFilesRadius
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Extended offline audio metadata viewer and safe MP3 ID3v2.3/v2.4 tag editor.
 * - Uses Id3TagWriter for atomic MP3 edits (preserving unknown frames and audio payload verbatim).
 * - Uses zero-permission Android Photo Picker to replace cover art.
 * - Keeps FLAC/M4A/OGG/WAV strictly read-only with MediaMetadataRetriever.
 */
@Composable
fun AudioMetadataDialog(
    filePath: String,
    onSaved: (String) -> Unit,
    onNotify: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val ext = LocalTodFilesColors.current
    val scope = rememberCoroutineScope()
    val file = remember(filePath) { File(filePath) }
    val writable = remember(file) { Id3TagWriter.isWritableFormat(file) }

    var isLoading by remember(filePath) { mutableStateOf(true) }
    var isSaving by remember { mutableStateOf(false) }
    var title by remember { mutableStateOf("") }
    var artist by remember { mutableStateOf("") }
    var album by remember { mutableStateOf("") }
    var albumArtist by remember { mutableStateOf("") }
    var genre by remember { mutableStateOf("") }
    var year by remember { mutableStateOf("") }
    var track by remember { mutableStateOf("") }
    var disc by remember { mutableStateOf("") }
    var composer by remember { mutableStateOf("") }
    var existingArtwork by remember { mutableStateOf<ByteArray?>(null) }
    var pendingArtworkBytes by remember { mutableStateOf<ByteArray?>(null) }
    var artworkAction by remember { mutableStateOf(Id3TagWriter.ArtworkEditAction.KEEP) }

    val picker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val bytes = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                    }.getOrNull()?.takeIf { it.isNotEmpty() && it.size <= 4 * 1024 * 1024 }
                }
                if (bytes != null) {
                    pendingArtworkBytes = bytes
                    artworkAction = Id3TagWriter.ArtworkEditAction.REPLACE
                } else {
                    onNotify(resources.getString(R.string.audio_tag_cover_too_large))
                }
            }
        }
    }

    LaunchedEffect(filePath) {
        isLoading = true
        val tags = if (writable) {
            Id3TagWriter.readMp3Tags(file).getOrElse { readViaRetriever(file) }
        } else {
            withContext(Dispatchers.IO) { readViaRetriever(file) }
        }
        title = tags.title
        artist = tags.artist
        album = tags.album
        albumArtist = tags.albumArtist
        genre = tags.genre
        year = tags.year
        track = tags.track
        disc = tags.disc
        composer = tags.composer
        existingArtwork = tags.artworkBytes
        isLoading = false
    }

    val displayedArtBytes = when (artworkAction) {
        Id3TagWriter.ArtworkEditAction.KEEP -> existingArtwork
        Id3TagWriter.ArtworkEditAction.REPLACE -> pendingArtworkBytes
        Id3TagWriter.ArtworkEditAction.REMOVE -> null
    }
    val displayedBitmap = remember(displayedArtBytes) {
        displayedArtBytes?.let {
            runCatching { BitmapFactory.decodeByteArray(it, 0, it.size) }.getOrNull()
        }
    }

    AlertDialog(
        onDismissRequest = { if (!isSaving) onDismiss() },
        shape = TodFilesRadius.OneUiCard,
        title = {
            Column {
                Text(stringResource(R.string.audio_tags_title), style = MaterialTheme.typography.titleLarge)
                Text(
                    text = file.name,
                    style = MaterialTheme.typography.labelSmall,
                    color = ext.mutedText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        },
        text = {
            if (isLoading) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                    modifier = Modifier.fillMaxWidth().padding(24.dp)
                ) { CircularProgressIndicator() }
            } else {
                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState())
                ) {
                    if (!writable) {
                        Text(
                            text = stringResource(R.string.audio_tags_read_only_notice),
                            style = MaterialTheme.typography.labelSmall,
                            color = TodFilesColors.FolderAmber
                        )
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (displayedBitmap != null) {
                            Image(
                                bitmap = displayedBitmap.asImageBitmap(),
                                contentDescription = stringResource(R.string.audio_tags_artwork),
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(72.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .border(1.dp, ext.border, RoundedCornerShape(10.dp))
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Filled.MusicNote,
                                contentDescription = null,
                                tint = ext.mutedText,
                                modifier = Modifier
                                    .size(72.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .border(1.dp, ext.border, RoundedCornerShape(10.dp))
                                    .padding(18.dp)
                            )
                        }
                        if (writable) {
                            Spacer(Modifier.width(12.dp))
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                OutlinedButton(
                                    onClick = {
                                        picker.launch(
                                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                        )
                                    }
                                ) { Text(stringResource(R.string.audio_tags_replace_art)) }
                                if (displayedArtBytes != null) {
                                    TextButton(onClick = {
                                        pendingArtworkBytes = null
                                        artworkAction = Id3TagWriter.ArtworkEditAction.REMOVE
                                    }) {
                                        Text(
                                            stringResource(R.string.audio_tags_remove_art),
                                            color = MaterialTheme.colorScheme.error
                                        )
                                    }
                                }
                            }
                        }
                    }

                    TagField(stringResource(R.string.audio_tag_title), title, writable) { title = it }
                    TagField(stringResource(R.string.audio_tag_artist), artist, writable) { artist = it }
                    TagField(stringResource(R.string.audio_tag_album), album, writable) { album = it }
                    TagField(stringResource(R.string.audio_tag_album_artist), albumArtist, writable) { albumArtist = it }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TagField(stringResource(R.string.audio_tag_genre), genre, writable, Modifier.weight(1f)) { genre = it }
                        TagField(stringResource(R.string.audio_tag_year), year, writable, Modifier.width(88.dp)) { year = it }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TagField(stringResource(R.string.audio_tag_track), track, writable, Modifier.weight(1f)) { track = it }
                        TagField(stringResource(R.string.audio_tag_disc), disc, writable, Modifier.weight(1f)) { disc = it }
                    }
                    TagField(stringResource(R.string.audio_tag_composer), composer, writable) { composer = it }
                }
            }
        },
        confirmButton = {
            if (writable && !isLoading) {
                TextButton(
                    enabled = !isSaving,
                    onClick = {
                        isSaving = true
                        scope.launch {
                            val updated = AudioTagData(
                                title = title.trim(),
                                artist = artist.trim(),
                                album = album.trim(),
                                albumArtist = albumArtist.trim(),
                                genre = genre.trim(),
                                year = year.trim(),
                                track = track.trim(),
                                disc = disc.trim(),
                                composer = composer.trim(),
                                artworkBytes = pendingArtworkBytes,
                                artworkMime = "image/jpeg"
                            )
                            Id3TagWriter.writeMp3Tags(file, updated, artworkAction)
                                .onSuccess {
                                    onSaved(filePath)
                                    onNotify(resources.getString(R.string.audio_tags_saved))
                                    onDismiss()
                                }
                                .onFailure { err ->
                                    onNotify(err.message ?: resources.getString(R.string.audio_tags_save_error))
                                }
                            isSaving = false
                        }
                    }
                ) {
                    Text(stringResource(R.string.action_save))
                }
            } else {
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_close)) }
            }
        },
        dismissButton = {
            if (writable && !isLoading) {
                TextButton(enabled = !isSaving, onClick = onDismiss) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        }
    )
}

@Composable
private fun TagField(
    label: String,
    value: String,
    editable: Boolean,
    modifier: Modifier = Modifier,
    onValueChange: (String) -> Unit
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        readOnly = !editable,
        label = { Text(label) },
        singleLine = true,
        shape = TodFilesRadius.FluentControl,
        modifier = modifier.fillMaxWidth()
    )
}

private fun readViaRetriever(file: File): AudioTagData {
    val retriever = MediaMetadataRetriever()
    return runCatching {
        retriever.setDataSource(file.absolutePath)
        AudioTagData(
            title = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE).orEmpty(),
            artist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST).orEmpty(),
            album = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM).orEmpty(),
            albumArtist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST).orEmpty(),
            genre = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_GENRE).orEmpty(),
            year = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_YEAR).orEmpty(),
            track = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_CD_TRACK_NUMBER).orEmpty(),
            disc = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DISC_NUMBER).orEmpty(),
            composer = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_COMPOSER).orEmpty(),
            artworkBytes = retriever.embeddedPicture,
            artworkMime = "image/jpeg"
        )
    }.also {
        runCatching { retriever.release() }
    }.getOrDefault(AudioTagData())
}

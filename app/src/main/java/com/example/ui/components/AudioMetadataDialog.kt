package com.example.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.media.MediaMetadataRetriever
import android.net.Uri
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
import com.example.core.fs.LocalAudioArtworkReader
import com.example.ui.theme.LocalTodFilesColors
import com.example.ui.theme.TodFilesColors
import com.example.ui.theme.TodFilesRadius
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer

/**
 * Extended offline audio metadata viewer, safe MP3 ID3v2.3/v2.4 tag editor, and
 * non-destructive local sidecar cover art manager for WAV/M4A/FLAC/OGG/OPUS/AAC.
 * - Uses Id3TagWriter for atomic MP3 edits (preserving unknown frames and audio payload verbatim).
 * - Automatically downscales/optimizes large gallery photos (>1.5 MB or AVIF/HEIC) via ImageDecoder.
 * - Keeps non-MP3 container bytes untouched while writing/removing exact local sidecar covers.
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
    val formatSupportsId3 = remember(file) { Id3TagWriter.isWritableFormat(file) }
    val sidecarWritable = remember(file) { Id3TagWriter.canWriteSidecarArtwork(file) }

    var isLoading by remember(filePath) { mutableStateOf(true) }
    var isSaving by remember { mutableStateOf(false) }
    var mp3HeaderWritable by remember(filePath) { mutableStateOf(formatSupportsId3) }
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
    var pendingArtworkMime by remember { mutableStateOf("image/jpeg") }
    var artworkAction by remember { mutableStateOf(Id3TagWriter.ArtworkEditAction.KEEP) }

    val picker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val prepared = withContext(Dispatchers.IO) {
                    preparePickedCoverArtwork(context, uri)
                }
                if (prepared != null) {
                    pendingArtworkBytes = prepared.first
                    pendingArtworkMime = prepared.second
                    artworkAction = Id3TagWriter.ArtworkEditAction.REPLACE
                } else {
                    onNotify(resources.getString(R.string.audio_tag_cover_too_large))
                }
            }
        }
    }

    LaunchedEffect(filePath) {
        isLoading = true
        val loaded = withContext(Dispatchers.IO) {
            var id3Safe = false
            val baseTags = if (formatSupportsId3) {
                Id3TagWriter.readMp3Tags(file)
                    .onSuccess { id3Safe = true }
                    .getOrElse {
                        id3Safe = false
                        readViaRetriever(file)
                    }
            } else {
                readViaRetriever(file)
            }
            val resolvedArt = baseTags.artworkBytes
                ?: LocalAudioArtworkReader.read(file, null)
                ?: Id3TagWriter.readSidecarArtwork(file)?.second
            Pair(baseTags.copy(artworkBytes = resolvedArt), id3Safe)
        }
        val tags = loaded.first
        mp3HeaderWritable = loaded.second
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
        pendingArtworkBytes = null
        artworkAction = Id3TagWriter.ArtworkEditAction.KEEP
        isLoading = false
    }

    val canEditTextTags = mp3HeaderWritable
    val canEditCover = mp3HeaderWritable || sidecarWritable
    val hasPendingCoverChange = artworkAction != Id3TagWriter.ArtworkEditAction.KEEP

    val displayedArtBytes = when (artworkAction) {
        Id3TagWriter.ArtworkEditAction.KEEP -> existingArtwork
        Id3TagWriter.ArtworkEditAction.REPLACE -> pendingArtworkBytes
        Id3TagWriter.ArtworkEditAction.REMOVE -> null
    }
    val displayedBitmap = remember(displayedArtBytes) {
        displayedArtBytes?.let { decodeDialogPreviewBitmap(it) }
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
                    if (!canEditTextTags) {
                        Text(
                            text = stringResource(
                                if (canEditCover) R.string.audio_tags_sidecar_cover_notice
                                else R.string.audio_tags_read_only_notice
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            color = if (ext.isPaperTheme) MaterialTheme.colorScheme.primary else TodFilesColors.FolderAmber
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
                        if (canEditCover) {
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

                    TagField(stringResource(R.string.audio_tag_title), title, canEditTextTags) { title = it }
                    TagField(stringResource(R.string.audio_tag_artist), artist, canEditTextTags) { artist = it }
                    TagField(stringResource(R.string.audio_tag_album), album, canEditTextTags) { album = it }
                    TagField(stringResource(R.string.audio_tag_album_artist), albumArtist, canEditTextTags) { albumArtist = it }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TagField(stringResource(R.string.audio_tag_genre), genre, canEditTextTags, Modifier.weight(1f)) { genre = it }
                        TagField(stringResource(R.string.audio_tag_year), year, canEditTextTags, Modifier.width(88.dp)) { year = it }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TagField(stringResource(R.string.audio_tag_track), track, canEditTextTags, Modifier.weight(1f)) { track = it }
                        TagField(stringResource(R.string.audio_tag_disc), disc, canEditTextTags, Modifier.weight(1f)) { disc = it }
                    }
                    TagField(stringResource(R.string.audio_tag_composer), composer, canEditTextTags) { composer = it }
                }
            }
        },
        confirmButton = {
            if ((canEditTextTags || (canEditCover && hasPendingCoverChange)) && !isLoading) {
                TextButton(
                    enabled = !isSaving,
                    onClick = {
                        isSaving = true
                        scope.launch {
                            val saveResult: Result<Unit> = if (canEditTextTags) {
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
                                    artworkMime = pendingArtworkMime
                                )
                                Id3TagWriter.writeMp3Tags(file, updated, artworkAction).also { res ->
                                    if (res.isSuccess && artworkAction != Id3TagWriter.ArtworkEditAction.KEEP) {
                                        Id3TagWriter.removeSidecarArtwork(file)
                                    }
                                }
                            } else {
                                when (artworkAction) {
                                    Id3TagWriter.ArtworkEditAction.REPLACE -> {
                                        val bytes = pendingArtworkBytes
                                        if (bytes != null) {
                                            Id3TagWriter.writeSidecarArtwork(file, bytes, pendingArtworkMime).map { Unit }
                                        } else {
                                            Result.failure(IllegalArgumentException("Empty cover"))
                                        }
                                    }
                                    Id3TagWriter.ArtworkEditAction.REMOVE -> {
                                        Id3TagWriter.removeSidecarArtwork(file).map { Unit }
                                    }
                                    Id3TagWriter.ArtworkEditAction.KEEP -> Result.success(Unit)
                                }
                            }

                            saveResult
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
            if ((canEditTextTags || canEditCover) && !isLoading) {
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

private fun decodeDialogPreviewBitmap(bytes: ByteArray): Bitmap? = runCatching {
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: ImageDecoder.decodeBitmap(
        ImageDecoder.createSource(ByteBuffer.wrap(bytes))
    ) { decoder, info, _ ->
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        val ratio = minOf(1f, 384f / maxOf(info.size.width, info.size.height).coerceAtLeast(1))
        decoder.setTargetSize(
            (info.size.width * ratio).toInt().coerceAtLeast(1),
            (info.size.height * ratio).toInt().coerceAtLeast(1)
        )
    }
}.getOrNull()

/**
 * Accepts high-resolution gallery photos, AI PNGs, WebP, AVIF, and HEIC covers up to 32 MB,
 * preserving compact JPEG/PNG/WebP originals verbatim and automatically downscaling larger
 * or modern-codec images to an optimal 1024px JPEG cover.
 */
private fun preparePickedCoverArtwork(context: Context, uri: Uri): Pair<ByteArray, String>? = runCatching {
    val rawBytes = context.contentResolver.openInputStream(uri)?.use { input ->
        val out = ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        var total = 0
        var n: Int
        while (input.read(buf).also { n = it } != -1) {
            total += n
            if (total > 2 * 1024 * 1024) return@use null
            out.write(buf, 0, n)
        }
        if (total > 0) out.toByteArray() else null
    }
    if (rawBytes != null && rawBytes.size <= 1536 * 1024) {
        val sniffed = Id3TagWriter.sniffImageMime(rawBytes)
        if (sniffed == "image/jpeg" || sniffed == "image/png" || sniffed == "image/webp") {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, bounds)
            if (bounds.outWidth in 1..1400 && bounds.outHeight in 1..1400) {
                return@runCatching rawBytes to sniffed
            }
        }
    }

    val decoded = ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        decoder.isMutableRequired = false
        val w = info.size.width
        val h = info.size.height
        val maxSide = maxOf(w, h).coerceAtLeast(1)
        if (maxSide > 1080) {
            val ratio = 1080f / maxSide.toFloat()
            decoder.setTargetSize(
                (w * ratio).toInt().coerceAtLeast(1),
                (h * ratio).toInt().coerceAtLeast(1)
            )
        }
    }
    try {
        for (quality in intArrayOf(90, 82, 72)) {
            val out = ByteArrayOutputStream()
            if (decoded.compress(Bitmap.CompressFormat.JPEG, quality, out)) {
                val compressed = out.toByteArray()
                if (compressed.isNotEmpty() && compressed.size <= 4 * 1024 * 1024) {
                    return@runCatching compressed to "image/jpeg"
                }
            }
        }
        null
    } finally {
        decoded.recycle()
    }
}.getOrNull()

private fun readViaRetriever(file: File): AudioTagData {
    val retriever = MediaMetadataRetriever()
    return runCatching {
        retriever.setDataSource(file.absolutePath)
        val pic = retriever.embeddedPicture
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
            artworkBytes = pic,
            artworkMime = if (pic != null) Id3TagWriter.sniffImageMime(pic) else "image/jpeg"
        )
    }.also {
        runCatching { retriever.release() }
    }.getOrDefault(AudioTagData())
}

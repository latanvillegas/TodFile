package com.example.media

import android.app.ActivityManager
import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.ContentDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.FileDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.example.core.fs.MediaErrorCategory
import com.example.core.fs.MediaSourceGuard
import com.example.core.fs.SafePathGuard
import java.io.File
import java.io.IOException

/**
 * Strictly offline Media3 DataSource that routes only hostless `file://` (or empty scheme) and `content://`.
 * Note: `content://` delegates access to the Android ContentProvider, which governs its own storage
 * backing; this app itself performs zero network I/O and blocks every network scheme before opening.
 */
@OptIn(UnstableApi::class)
class LocalOnlyDataSource(private val context: Context) : DataSource {

    private var activeDelegate: DataSource? = null
    private val listeners = ArrayList<TransferListener>()

    override fun addTransferListener(transferListener: TransferListener) {
        listeners.add(transferListener)
        activeDelegate?.addTransferListener(transferListener)
    }

    override fun open(dataSpec: DataSpec): Long {
        val uri = dataSpec.uri
        val raw = uri.toString()
        val scheme = uri.scheme?.lowercase()
        val delegate: DataSource = when (scheme) {
            null, "", "file" -> {
                if (!uri.authority.isNullOrEmpty()) {
                    throw SecurityException("Blocked non-local file URI authority: ${uri.authority}")
                }
                val path = uri.path ?: throw IOException("Empty local file path")
                val decoded = MediaSourceGuard.decodePercentEncoded(path)
                    ?: throw SecurityException("Malformed percent-encoded media path")
                if (decoded.any { it.code < 0x20 || it.code == 0x7F }) {
                    throw SecurityException("Control characters blocked in media path")
                }
                if (SafePathGuard.isRestrictedAndroidPath(path) ||
                    SafePathGuard.isRestrictedAndroidPath(decoded)
                ) {
                    throw SecurityException("Access to restricted Android directory denied")
                }
                FileDataSource()
            }
            "content" -> {
                if (uri.authority.isNullOrBlank()) {
                    throw SecurityException("Blocked content URI without authority")
                }
                ContentDataSource(context)
            }
            else -> throw SecurityException("Blocked non-local media scheme: $scheme ($raw)")
        }
        for (l in listeners) {
            delegate.addTransferListener(l)
        }
        activeDelegate = delegate
        return delegate.open(dataSpec)
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        val delegate = activeDelegate ?: throw IOException("DataSource not opened")
        return delegate.read(buffer, offset, length)
    }

    override fun getUri(): Uri? = activeDelegate?.uri

    override fun close() {
        val delegate = activeDelegate
        activeDelegate = null
        delegate?.close()
    }
}

@OptIn(UnstableApi::class)
object OfflineMediaFactory {

    fun isLowRamDevice(context: Context): Boolean =
        context.getSystemService(ActivityManager::class.java)?.isLowRamDevice == true

    fun createLocalOnlyDataSourceFactory(context: Context): DataSource.Factory {
        val appContext = context.applicationContext
        return DataSource.Factory { LocalOnlyDataSource(appContext) }
    }

    fun createLocalMediaSourceFactory(context: Context): DefaultMediaSourceFactory =
        DefaultMediaSourceFactory(createLocalOnlyDataSourceFactory(context))

    /**
     * Compact buffer budget tuned for local audio playback (low memory ceiling, smooth seek back-buffer).
     */
    fun createAudioLoadControl(isLowRam: Boolean): DefaultLoadControl {
        val builder = DefaultLoadControl.Builder()
        if (isLowRam) {
            builder
                .setBufferDurationsMs(5_000, 15_000, 1_000, 2_000)
                .setTargetBufferBytes(4 * 1024 * 1024)
                .setBackBuffer(2_000, /* retainBackBufferFromKeyframe = */ false)
        } else {
            builder
                .setBufferDurationsMs(8_000, 25_000, 1_000, 2_000)
                .setTargetBufferBytes(8 * 1024 * 1024)
                .setBackBuffer(5_000, /* retainBackBufferFromKeyframe = */ false)
        }
        return builder
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()
    }

    /**
     * Byte-bounded buffer budget for local video playback. Caps memory on high-bitrate 4K/8K clips
     * (`prioritizeTimeOverSizeThresholds = false`) while preserving smooth local seeks and playback.
     */
    fun createVideoLoadControl(isLowRam: Boolean): DefaultLoadControl {
        val builder = DefaultLoadControl.Builder()
        if (isLowRam) {
            builder
                .setBufferDurationsMs(2_000, 10_000, 1_000, 1_500)
                .setTargetBufferBytes(16 * 1024 * 1024)
                .setBackBuffer(0, /* retainBackBufferFromKeyframe = */ false)
        } else {
            builder
                .setBufferDurationsMs(4_000, 15_000, 1_000, 1_500)
                .setTargetBufferBytes(32 * 1024 * 1024)
                .setBackBuffer(0, /* retainBackBufferFromKeyframe = */ false)
        }
        return builder
            .setPrioritizeTimeOverSizeThresholds(false)
            .build()
    }

    /**
     * Uses hardware decoders first with automatic software fallback when a hardware codec fails.
     */
    fun createRenderersFactory(context: Context): DefaultRenderersFactory =
        DefaultRenderersFactory(context.applicationContext)
            .setEnableDecoderFallback(true)

    fun toSafeUri(pathOrUri: String): Uri? {
        if (!MediaSourceGuard.isAllowedSource(pathOrUri)) return null
        val scheme = MediaSourceGuard.extractScheme(pathOrUri)
        return when (scheme) {
            "content", "file" -> Uri.parse(pathOrUri)
            null -> Uri.fromFile(File(pathOrUri))
            else -> null
        }
    }

    fun buildLocalMediaItem(
        pathOrUri: String,
        title: String? = null,
        artist: String? = null,
        album: String? = null,
        subtitleConfigs: List<MediaItem.SubtitleConfiguration> = emptyList()
    ): MediaItem? {
        val uri = toSafeUri(pathOrUri) ?: return null
        val metaBuilder = MediaMetadata.Builder()
        if (!title.isNullOrBlank()) metaBuilder.setTitle(title)
        if (!artist.isNullOrBlank()) metaBuilder.setArtist(artist)
        if (!album.isNullOrBlank()) metaBuilder.setAlbumTitle(album)
        return MediaItem.Builder()
            .setMediaId(pathOrUri)
            .setUri(uri)
            .setMediaMetadata(metaBuilder.build())
            .setSubtitleConfigurations(subtitleConfigs)
            .build()
    }

    fun classifyPlaybackException(error: PlaybackException): MediaErrorCategory =
        MediaSourceGuard.classifyErrorCode(error.errorCode)
}

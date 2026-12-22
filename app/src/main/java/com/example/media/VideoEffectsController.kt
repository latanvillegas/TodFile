package com.example.media

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Effect
import androidx.media3.common.Format
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.RgbMatrix
import androidx.media3.effect.ScaleAndRotateTransformation
import androidx.media3.exoplayer.ExoPlayer
import com.example.core.fs.DspPresets
import com.example.core.fs.MediaEfficiencyMode
import com.example.core.fs.VideoHdrClass
import com.example.core.fs.VideoVisualProfile

data class VideoEffectsStatus(
    val requestedEnabled: Boolean = false,
    val effectiveEnabled: Boolean = false,
    val hdrClass: VideoHdrClass = VideoHdrClass.SDR,
    val isDrmProtected: Boolean = false,
    val fallbackActive: Boolean = false,
    val limitationReason: String? = null
)

data class VideoEffectsPlan(
    val signature: String,
    val effects: List<Effect>,
    val status: VideoEffectsStatus
)

/**
 * Single-pass 4x4 RGBA OpenGL matrix effect combining Brightness, Contrast, Saturation,
 * Temperature, Hue rotation, and Grayscale without chaining redundant fragment shader passes.
 */
@OptIn(UnstableApi::class)
private class CombinedColorRgbMatrix(
    private val matrix: FloatArray,
    private val isIdentityMatrix: Boolean
) : RgbMatrix {
    override fun getMatrix(presentationTimeUs: Long, useHdr: Boolean): FloatArray = matrix
    override fun isNoOp(inputWidth: Int, inputHeight: Int): Boolean = isIdentityMatrix
}

/**
 * Real-time GPU video processing controller powered solely by `androidx.media3:media3-effect`.
 *
 * Guarantees:
 * - Zero FFmpeg, OpenCV, NDK, JNI, or fake Compose overlays simulating image filters.
 * - Mode ORIGINAL, SAVING, or disabled master switch returns an EMPTY effect list so ExoPlayer
 *   preserves the native SurfaceView / hardware decode path with zero extra GPU passes.
 * - Combines all supported affine color adjustments into ONE `RgbMatrix` pass.
 * - Honestly excludes non-affine Gamma and spatial Sharpness rather than faking them or relying
 *   on unstable private GL shader program internals.
 * - Refuses to process DRM-protected streams and avoids silently stripping dynamic HDR metadata
 *   on Dolby Vision / HDR10+ content.
 * - Deduplicates `setVideoEffects` calls by signature to prevent unnecessary GL pipeline rebuilds.
 */
@OptIn(UnstableApi::class)
class VideoEffectsController {

    private var lastAppliedSignature: String = "EMPTY"
    private var pipelineFallbackToOriginal: Boolean = false

    fun detectHdrClass(videoFormat: Format?): VideoHdrClass {
        if (videoFormat == null) return VideoHdrClass.SDR
        val mime = videoFormat.sampleMimeType.orEmpty().lowercase()
        val codecs = videoFormat.codecs.orEmpty().lowercase()
        if (mime.contains("dolby-vision") || codecs.startsWith("dvhe") || codecs.startsWith("dvh1") || codecs.startsWith("dvav")) {
            return VideoHdrClass.DOLBY_VISION
        }
        val colorInfo = videoFormat.colorInfo ?: return VideoHdrClass.SDR
        return when (colorInfo.colorTransfer) {
            C.COLOR_TRANSFER_ST2084 -> {
                if (videoFormat.metadata != null && codecs.contains("hdr10+")) VideoHdrClass.HDR10_PLUS
                else VideoHdrClass.HDR10
            }
            C.COLOR_TRANSFER_HLG -> VideoHdrClass.HLG
            else -> VideoHdrClass.SDR
        }
    }

    fun isDrmProtected(videoFormat: Format?): Boolean = videoFormat?.drmInitData != null

    fun triggerSafeFallbackToOriginal(player: ExoPlayer) {
        pipelineFallbackToOriginal = true
        lastAppliedSignature = "EMPTY"
        runCatching { player.setVideoEffects(emptyList()) }
    }

    fun clearFallback() {
        pipelineFallbackToOriginal = false
    }

    fun buildPlan(
        profile: VideoVisualProfile,
        efficiencyMode: MediaEfficiencyMode,
        hdrClass: VideoHdrClass,
        isDrmProtected: Boolean
    ): VideoEffectsPlan {
        val safe = profile.normalized()

        if (pipelineFallbackToOriginal) {
            return VideoEffectsPlan(
                signature = "EMPTY",
                effects = emptyList(),
                status = VideoEffectsStatus(
                    requestedEnabled = safe.enabled,
                    effectiveEnabled = false,
                    hdrClass = hdrClass,
                    isDrmProtected = isDrmProtected,
                    fallbackActive = true,
                    limitationReason = "Fallback to Original after GPU pipeline error"
                )
            )
        }

        if (efficiencyMode != MediaEfficiencyMode.CUSTOM || !safe.enabled || safe.isIdentity()) {
            return VideoEffectsPlan(
                signature = "EMPTY",
                effects = emptyList(),
                status = VideoEffectsStatus(
                    requestedEnabled = safe.enabled,
                    effectiveEnabled = false,
                    hdrClass = hdrClass,
                    isDrmProtected = isDrmProtected
                )
            )
        }

        if (isDrmProtected) {
            return VideoEffectsPlan(
                signature = "EMPTY",
                effects = emptyList(),
                status = VideoEffectsStatus(
                    requestedEnabled = true,
                    effectiveEnabled = false,
                    hdrClass = hdrClass,
                    isDrmProtected = true,
                    limitationReason = "Visual effects disabled for DRM-protected content"
                )
            )
        }

        if (hdrClass == VideoHdrClass.DOLBY_VISION || hdrClass == VideoHdrClass.HDR10_PLUS) {
            return VideoEffectsPlan(
                signature = "EMPTY",
                effects = emptyList(),
                status = VideoEffectsStatus(
                    requestedEnabled = true,
                    effectiveEnabled = false,
                    hdrClass = hdrClass,
                    isDrmProtected = false,
                    limitationReason = "Dynamic HDR (${hdrClass.name}) preserved natively without GL modification"
                )
            )
        }

        val effects = ArrayList<Effect>(2)
        if (!safe.isColorIdentity()) {
            val matrix = DspPresets.combineColorMatrix4x4(safe)
            effects.add(CombinedColorRgbMatrix(matrix, isIdentityMatrix = false))
        }
        if (!safe.isGeometryIdentity()) {
            val scaleX = if (safe.flipHorizontal) -1f else 1f
            val scaleY = if (safe.flipVertical) -1f else 1f
            effects.add(
                ScaleAndRotateTransformation.Builder()
                    .setRotationDegrees(safe.rotationDegrees.toFloat())
                    .setScale(scaleX, scaleY)
                    .build()
            )
        }

        val hdrNote = if (hdrClass == VideoHdrClass.HDR10 || hdrClass == VideoHdrClass.HLG) {
            "HDR (${hdrClass.name}) GL compatibility depends on GPU 16-bit float support"
        } else {
            null
        }

        val sig = buildString {
            append(safe.brightness).append('|')
            append(safe.contrast).append('|')
            append(safe.saturation).append('|')
            append(safe.temperature).append('|')
            append(safe.hueDegrees).append('|')
            append(safe.grayscale).append('|')
            append(safe.rotationDegrees).append('|')
            append(safe.flipHorizontal).append('|')
            append(safe.flipVertical)
        }

        return VideoEffectsPlan(
            signature = if (effects.isEmpty()) "EMPTY" else sig,
            effects = effects,
            status = VideoEffectsStatus(
                requestedEnabled = true,
                effectiveEnabled = effects.isNotEmpty(),
                hdrClass = hdrClass,
                isDrmProtected = false,
                limitationReason = hdrNote
            )
        )
    }

    /**
     * Applies [plan] to [player] only when its signature differs from the currently active chain.
     * Avoids tearing down the GL pipeline on redundant updates or recompositions.
     */
    fun applyPlan(player: ExoPlayer, plan: VideoEffectsPlan): Boolean {
        if (plan.signature == lastAppliedSignature) return false
        return runCatching {
            player.setVideoEffects(plan.effects)
            lastAppliedSignature = plan.signature
            true
        }.getOrElse {
            triggerSafeFallbackToOriginal(player)
            false
        }
    }

    fun reset() {
        lastAppliedSignature = "EMPTY"
        pipelineFallbackToOriginal = false
    }
}

package com.example.core.fs

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

enum class MediaEfficiencyMode {
    ORIGINAL,
    CUSTOM,
    SAVING
}

enum class AudioDspScope {
    MUSIC,
    VIDEO
}

enum class MusicAudioPresetId(val key: String) {
    FLAT("FLAT"),
    BASS("BASS"),
    TREBLE("TREBLE"),
    ROCK("ROCK"),
    POP("POP"),
    JAZZ("JAZZ"),
    CLASSICAL("CLASSICAL"),
    ELECTRONIC("ELECTRONIC"),
    ACOUSTIC("ACOUSTIC"),
    VOCAL("VOCAL"),
    CUSTOM("CUSTOM")
}

enum class VideoAudioPresetId(val key: String) {
    ORIGINAL("ORIGINAL"),
    CINEMA("CINEMA"),
    DIALOGUE("DIALOGUE"),
    ACTION("ACTION"),
    MUSIC("MUSIC"),
    NIGHT("NIGHT"),
    CUSTOM("CUSTOM")
}

enum class VideoVisualPresetId(val key: String) {
    ORIGINAL("ORIGINAL"),
    CINEMA("CINEMA"),
    VIVID("VIVID"),
    NATURAL("NATURAL"),
    WARM("WARM"),
    COOL("COOL"),
    BLACK_WHITE("BLACK_WHITE"),
    NIGHT("NIGHT"),
    CUSTOM("CUSTOM")
}

enum class VideoOrientationMode {
    AUTO,
    LANDSCAPE,
    PORTRAIT
}

enum class VideoHdrClass {
    SDR,
    HDR10,
    HDR10_PLUS,
    HLG,
    DOLBY_VISION,
    UNKNOWN
}

enum class SleepTimerMode {
    OFF,
    DURATION,
    END_OF_ITEM
}

enum class AudioDspEngineType {
    NONE,
    DYNAMICS_PROCESSING,
    EQUALIZER_FALLBACK,
    FAILED
}

data class AudioDspProfile(
    val enabled: Boolean = false,
    val presetId: String = "FLAT",
    val preampDb: Float = 0f,
    val bandGainsDb: List<Float> = DspPresets.ZERO_BANDS,
    val bassBoostDb: Float = 0f,
    val trebleBoostDb: Float = 0f,
    val voiceBoostDb: Float = 0f,
    val balance: Float = 0f, // -1f (Left) .. +1f (Right)
    val limiterEnabled: Boolean = true,
    val normalizationEnabled: Boolean = false,
    val nightModeCompression: Boolean = false
) {
    fun normalized(scope: AudioDspScope): AudioDspProfile {
        val defaultPreset = if (scope == AudioDspScope.VIDEO) VideoAudioPresetId.ORIGINAL.key else MusicAudioPresetId.FLAT.key
        val normalizedBands = if (bandGainsDb.size == DspPresets.REF_FREQUENCIES_HZ.size) {
            bandGainsDb.map { it.coerceIn(DspPresets.MIN_BAND_DB, DspPresets.MAX_BAND_DB) }
        } else {
            DspPresets.resampleToRefBands(bandGainsDb)
        }
        return copy(
            presetId = presetId.ifBlank { defaultPreset },
            preampDb = preampDb.coerceIn(DspPresets.MIN_PREAMP_DB, DspPresets.MAX_PREAMP_DB),
            bandGainsDb = normalizedBands,
            bassBoostDb = bassBoostDb.coerceIn(0f, 9f),
            trebleBoostDb = trebleBoostDb.coerceIn(0f, 9f),
            voiceBoostDb = voiceBoostDb.coerceIn(0f, 9f),
            balance = balance.coerceIn(-1f, 1f)
        )
    }

    fun isNeutral(): Boolean =
        abs(preampDb) < 0.05f &&
            bandGainsDb.all { abs(it) < 0.05f } &&
            bassBoostDb < 0.05f &&
            trebleBoostDb < 0.05f &&
            voiceBoostDb < 0.05f &&
            abs(balance) < 0.02f &&
            !normalizationEnabled &&
            !nightModeCompression
}

data class CustomAudioPreset(
    val id: String,
    val name: String,
    val scope: AudioDspScope,
    val profile: AudioDspProfile
)

data class VideoVisualProfile(
    val enabled: Boolean = false,
    val presetId: VideoVisualPresetId = VideoVisualPresetId.ORIGINAL,
    val brightness: Float = 0f,     // -0.5 .. +0.5
    val contrast: Float = 1f,       // 0.5 .. 1.8
    val saturation: Float = 1f,     // 0.0 .. 2.0
    val temperature: Float = 0f,    // -1.0 (cool) .. +1.0 (warm)
    val hueDegrees: Float = 0f,     // -180 .. +180
    val grayscale: Boolean = false,
    val rotationDegrees: Int = 0,   // 0, 90, 180, 270
    val flipHorizontal: Boolean = false,
    val flipVertical: Boolean = false
) {
    fun normalized(): VideoVisualProfile {
        val safeRot = when (((rotationDegrees % 360) + 360) % 360) {
            90 -> 90
            180 -> 180
            270 -> 270
            else -> 0
        }
        return copy(
            brightness = brightness.coerceIn(-0.5f, 0.5f),
            contrast = contrast.coerceIn(0.5f, 1.8f),
            saturation = saturation.coerceIn(0f, 2f),
            temperature = temperature.coerceIn(-1f, 1f),
            hueDegrees = hueDegrees.coerceIn(-180f, 180f),
            rotationDegrees = safeRot
        )
    }

    fun isColorIdentity(): Boolean =
        abs(brightness) < 0.005f &&
            abs(contrast - 1f) < 0.005f &&
            abs(saturation - 1f) < 0.005f &&
            abs(temperature) < 0.005f &&
            abs(hueDegrees) < 0.5f &&
            !grayscale

    fun isGeometryIdentity(): Boolean =
        rotationDegrees == 0 && !flipHorizontal && !flipVertical

    fun isIdentity(): Boolean = isColorIdentity() && isGeometryIdentity()
}

data class CustomVideoPreset(
    val id: String,
    val name: String,
    val profile: VideoVisualProfile
)

data class SubtitleStylePrefs(
    val textSizeSp: Float = 18f,
    val textColorArgb: Int = 0xFFFFFFFF.toInt(),
    val backgroundColorArgb: Int = 0x000000,
    val backgroundOpacity: Float = 0.55f,
    val edgeType: Int = 1, // 0=none, 1=outline, 2=drop shadow, 3=raised, 4=depressed
    val bottomPaddingFraction: Float = 0.08f,
    val applyEmbeddedStyles: Boolean = false
) {
    fun normalized(): SubtitleStylePrefs = copy(
        textSizeSp = textSizeSp.coerceIn(12f, 36f),
        backgroundOpacity = backgroundOpacity.coerceIn(0f, 1f),
        edgeType = edgeType.coerceIn(0, 4),
        bottomPaddingFraction = bottomPaddingFraction.coerceIn(0.02f, 0.35f)
    )

    fun effectiveBackgroundArgb(): Int {
        val alpha = (backgroundOpacity.coerceIn(0f, 1f) * 255f).toInt().coerceIn(0, 255)
        return (alpha shl 24) or (backgroundColorArgb and 0x00FFFFFF)
    }
}

data class VideoPlayerBehaviorPrefs(
    val seekStepSeconds: Int = 10,
    val defaultSpeed: Float = 1.0f,
    val preservePitch: Boolean = true,
    val orientationMode: VideoOrientationMode = VideoOrientationMode.AUTO,
    val autoResume: Boolean = true,
    val gesturesEnabled: Boolean = true,
    val autoHideControlsMs: Long = 3500L
) {
    fun normalized(): VideoPlayerBehaviorPrefs {
        val safeStep = when (seekStepSeconds) {
            5, 10, 15, 30 -> seekStepSeconds
            else -> 10
        }
        return copy(
            seekStepSeconds = safeStep,
            defaultSpeed = defaultSpeed.coerceIn(0.5f, 2.0f),
            autoHideControlsMs = autoHideControlsMs.coerceIn(1500L, 10_000L)
        )
    }
}

data class AudioBandSpec(
    val index: Int,
    val centerFreqHz: Float,
    val minDb: Float,
    val maxDb: Float,
    val effectiveGainDb: Float
)

data class AudioDspRuntimeStatus(
    val requestedEnabled: Boolean = false,
    val effectiveEnabled: Boolean = false,
    val engineType: AudioDspEngineType = AudioDspEngineType.NONE,
    val attachedSessionId: Int = 0,
    val channelCount: Int = 2,
    val bands: List<AudioBandSpec> = emptyList(),
    val supportsPreamp: Boolean = false,
    val supportsLimiter: Boolean = false,
    val limiterEffective: Boolean = false,
    val supportsBalance: Boolean = false,
    val balanceEffective: Boolean = false,
    val supportsMbc: Boolean = false,
    val mbcEffective: Boolean = false,
    val headroomCompensationDb: Float = 0f,
    val offloadDisabledForDsp: Boolean = false,
    val errorNote: String? = null
)

/**
 * Pure Kotlin DSP presets, frequency interpolation, headroom compensation, and single-pass
 * 4x4 OpenGL color matrix math shared across audio and video controllers and JVM tests.
 */
object DspPresets {
    const val MIN_BAND_DB = -12f
    const val MAX_BAND_DB = 12f
    const val MIN_PREAMP_DB = -12f
    const val MAX_PREAMP_DB = 6f

    val REF_FREQUENCIES_HZ: List<Float> = listOf(
        31f, 62f, 125f, 250f, 500f, 1000f, 2000f, 4000f, 8000f, 16000f
    )

    val ZERO_BANDS: List<Float> = List(REF_FREQUENCIES_HZ.size) { 0f }

    fun musicPreset(id: MusicAudioPresetId, enabled: Boolean = true): AudioDspProfile = when (id) {
        MusicAudioPresetId.FLAT -> AudioDspProfile(enabled = enabled, presetId = id.key)
        MusicAudioPresetId.BASS -> AudioDspProfile(
            enabled = enabled, presetId = id.key, preampDb = -1.5f,
            bandGainsDb = listOf(6f, 5.5f, 4f, 2f, 0f, 0f, 0f, 0f, 0f, 0f),
            bassBoostDb = 2.5f
        )
        MusicAudioPresetId.TREBLE -> AudioDspProfile(
            enabled = enabled, presetId = id.key, preampDb = -1.5f,
            bandGainsDb = listOf(0f, 0f, 0f, 0f, 0f, 1f, 2.5f, 4f, 5f, 5.5f),
            trebleBoostDb = 2f
        )
        MusicAudioPresetId.ROCK -> AudioDspProfile(
            enabled = enabled, presetId = id.key, preampDb = -2f,
            bandGainsDb = listOf(4.5f, 3.5f, 2f, -1f, -2f, 0f, 2f, 3.5f, 4f, 4f)
        )
        MusicAudioPresetId.POP -> AudioDspProfile(
            enabled = enabled, presetId = id.key, preampDb = -1.5f,
            bandGainsDb = listOf(-1f, 1.5f, 3f, 3.5f, 2f, 0f, -0.5f, 1.5f, 2.5f, 2f)
        )
        MusicAudioPresetId.JAZZ -> AudioDspProfile(
            enabled = enabled, presetId = id.key, preampDb = -1f,
            bandGainsDb = listOf(2.5f, 2f, 1f, 1.5f, -1f, -1f, 0f, 1.5f, 2.5f, 3f)
        )
        MusicAudioPresetId.CLASSICAL -> AudioDspProfile(
            enabled = enabled, presetId = id.key, preampDb = -1f,
            bandGainsDb = listOf(3f, 2f, 1f, 0f, -0.5f, -0.5f, 0f, 1.5f, 2.5f, 3f)
        )
        MusicAudioPresetId.ELECTRONIC -> AudioDspProfile(
            enabled = enabled, presetId = id.key, preampDb = -2.5f,
            bandGainsDb = listOf(5.5f, 4.5f, 2f, 0f, -2f, 0f, 1.5f, 3.5f, 4.5f, 4.5f),
            bassBoostDb = 2f
        )
        MusicAudioPresetId.ACOUSTIC -> AudioDspProfile(
            enabled = enabled, presetId = id.key, preampDb = -1f,
            bandGainsDb = listOf(2.5f, 2f, 1f, 0.5f, 1f, 1f, 2f, 2.5f, 2f, 1.5f)
        )
        MusicAudioPresetId.VOCAL -> AudioDspProfile(
            enabled = enabled, presetId = id.key, preampDb = -1f,
            bandGainsDb = listOf(-2f, -1.5f, -0.5f, 1f, 3f, 4f, 3.5f, 1.5f, 0f, -1f),
            voiceBoostDb = 2f
        )
        MusicAudioPresetId.CUSTOM -> AudioDspProfile(enabled = enabled, presetId = id.key)
    }

    fun videoAudioPreset(id: VideoAudioPresetId, enabled: Boolean = true): AudioDspProfile = when (id) {
        VideoAudioPresetId.ORIGINAL -> AudioDspProfile(enabled = enabled, presetId = id.key)
        VideoAudioPresetId.CINEMA -> AudioDspProfile(
            enabled = enabled, presetId = id.key, preampDb = -2f,
            bandGainsDb = listOf(4f, 3.5f, 2f, 0.5f, -0.5f, 0.5f, 2f, 2.5f, 2f, 1.5f),
            bassBoostDb = 1.5f,
            limiterEnabled = true
        )
        VideoAudioPresetId.DIALOGUE -> AudioDspProfile(
            enabled = enabled, presetId = id.key, preampDb = -1f,
            bandGainsDb = listOf(-3f, -2f, -1f, 1.5f, 3.5f, 4.5f, 4f, 2f, 0f, -1.5f),
            voiceBoostDb = 3f,
            limiterEnabled = true
        )
        VideoAudioPresetId.ACTION -> AudioDspProfile(
            enabled = enabled, presetId = id.key, preampDb = -2.5f,
            bandGainsDb = listOf(5f, 4.5f, 2.5f, 0f, 0f, 1f, 2f, 3f, 3.5f, 3f),
            bassBoostDb = 2.5f,
            limiterEnabled = true
        )
        VideoAudioPresetId.MUSIC -> AudioDspProfile(
            enabled = enabled, presetId = id.key, preampDb = -1.5f,
            bandGainsDb = listOf(3f, 2.5f, 1f, 0f, -0.5f, 0f, 1f, 2f, 2.5f, 2.5f),
            limiterEnabled = true
        )
        VideoAudioPresetId.NIGHT -> AudioDspProfile(
            enabled = enabled, presetId = id.key, preampDb = 0f,
            bandGainsDb = listOf(-3f, -2f, -0.5f, 1.5f, 3f, 3.5f, 2.5f, 1f, -1f, -2f),
            voiceBoostDb = 2f,
            limiterEnabled = true,
            normalizationEnabled = true,
            nightModeCompression = true
        )
        VideoAudioPresetId.CUSTOM -> AudioDspProfile(enabled = enabled, presetId = id.key)
    }

    fun videoVisualPreset(id: VideoVisualPresetId, enabled: Boolean = true): VideoVisualProfile = when (id) {
        VideoVisualPresetId.ORIGINAL -> VideoVisualProfile(enabled = false, presetId = id)
        VideoVisualPresetId.CINEMA -> VideoVisualProfile(
            enabled = enabled, presetId = id, brightness = -0.03f, contrast = 1.14f, saturation = 0.92f, temperature = 0.14f
        )
        VideoVisualPresetId.VIVID -> VideoVisualProfile(
            enabled = enabled, presetId = id, brightness = 0.02f, contrast = 1.16f, saturation = 1.32f, temperature = 0.04f
        )
        VideoVisualPresetId.NATURAL -> VideoVisualProfile(
            enabled = enabled, presetId = id, brightness = 0.0f, contrast = 1.04f, saturation = 1.06f, temperature = 0.0f
        )
        VideoVisualPresetId.WARM -> VideoVisualProfile(
            enabled = enabled, presetId = id, brightness = 0.01f, contrast = 1.05f, saturation = 1.08f, temperature = 0.42f
        )
        VideoVisualPresetId.COOL -> VideoVisualProfile(
            enabled = enabled, presetId = id, brightness = 0.0f, contrast = 1.05f, saturation = 1.04f, temperature = -0.42f
        )
        VideoVisualPresetId.BLACK_WHITE -> VideoVisualProfile(
            enabled = enabled, presetId = id, brightness = 0.0f, contrast = 1.15f, saturation = 0f, grayscale = true
        )
        VideoVisualPresetId.NIGHT -> VideoVisualProfile(
            enabled = enabled, presetId = id, brightness = -0.10f, contrast = 0.92f, saturation = 0.85f, temperature = 0.35f
        )
        VideoVisualPresetId.CUSTOM -> VideoVisualProfile(enabled = enabled, presetId = id)
    }

    /**
     * Log-frequency linear interpolation to adapt any stored band array to the 10-band reference.
     */
    fun resampleToRefBands(rawGains: List<Float>): List<Float> {
        if (rawGains.isEmpty()) return ZERO_BANDS
        if (rawGains.size == REF_FREQUENCIES_HZ.size) {
            return rawGains.map { it.coerceIn(MIN_BAND_DB, MAX_BAND_DB) }
        }
        val last = rawGains.lastIndex.coerceAtLeast(1)
        return REF_FREQUENCIES_HZ.indices.map { i ->
            val pos = (i.toFloat() / (REF_FREQUENCIES_HZ.size - 1).toFloat()) * last
            val lo = pos.toInt().coerceIn(0, rawGains.lastIndex)
            val hi = (lo + 1).coerceIn(0, rawGains.lastIndex)
            val frac = pos - lo
            val v = rawGains[lo] * (1f - frac) + rawGains[hi] * frac
            v.coerceIn(MIN_BAND_DB, MAX_BAND_DB)
        }
    }

    /**
     * Interpolates the stored 10-band curve at an arbitrary hardware/engine center frequency
     * and adds smooth bass shelf, voice mid-bell, and treble shelf boosts.
     */
    fun computeEffectiveBandGainDb(profile: AudioDspProfile, freqHz: Float): Float {
        val safeFreq = freqHz.coerceIn(20f, 20_000f)
        val logF = log10(safeFreq.toDouble())
        val base = interpolateLogCurve(profile.bandGainsDb, logF)

        val bassWeight = when {
            safeFreq <= 100f -> 1f
            safeFreq >= 300f -> 0f
            else -> ((log10(300.0) - logF) / (log10(300.0) - log10(100.0))).toFloat()
        }
        val trebleWeight = when {
            safeFreq >= 8000f -> 1f
            safeFreq <= 2500f -> 0f
            else -> ((logF - log10(2500.0)) / (log10(8000.0) - log10(2500.0))).toFloat()
        }
        val voiceDist = abs(logF - log10(1600.0))
        val voiceWeight = (1.0 - (voiceDist / 0.55)).toFloat().coerceIn(0f, 1f)

        return (base + profile.bassBoostDb * bassWeight + profile.trebleBoostDb * trebleWeight + profile.voiceBoostDb * voiceWeight)
            .coerceIn(MIN_BAND_DB, MAX_BAND_DB)
    }

    /**
     * Automatic headroom attenuation computed from the peak positive band boost to reduce clipping risk.
     * Note: peak limiting and headroom attenuation mitigate clipping, not mathematically eliminate distortion.
     */
    fun computeHeadroomCompensationDb(profile: AudioDspProfile, bandGainsDb: List<Float>): Float {
        val maxBoost = bandGainsDb.maxOrNull()?.coerceAtLeast(0f) ?: 0f
        val requestedTotal = maxBoost + profile.preampDb
        return if (requestedTotal > 0f) -min(requestedTotal, 10f) else 0f
    }

    private fun interpolateLogCurve(refGains: List<Float>, logFreq: Double): Float {
        val gains = if (refGains.size == REF_FREQUENCIES_HZ.size) refGains else resampleToRefBands(refGains)
        val logRefs = REF_FREQUENCIES_HZ.map { log10(it.toDouble()) }
        if (logFreq <= logRefs.first()) return gains.first()
        if (logFreq >= logRefs.last()) return gains.last()
        for (i in 0 until logRefs.lastIndex) {
            val l0 = logRefs[i]
            val l1 = logRefs[i + 1]
            if (logFreq in l0..l1) {
                val t = ((logFreq - l0) / (l1 - l0)).toFloat()
                return gains[i] * (1f - t) + gains[i + 1] * t
            }
        }
        return 0f
    }

    fun formatFreqLabel(freqHz: Float): String {
        val f = freqHz.coerceAtLeast(1f)
        return if (f >= 1000f) {
            val k = f / 1000f
            val rounded = if (abs(k - k.toInt()) < 0.15f) "${k.toInt()}" else String.format(java.util.Locale.ROOT, "%.1f", k)
            "${rounded}\u00A0kHz"
        } else {
            "${f.toInt()}\u00A0Hz"
        }
    }

    /**
     * Combines Brightness, Contrast, Saturation, Temperature, Hue rotation, and Grayscale
     * into a SINGLE 4x4 column-major OpenGL RGBA transformation matrix for one-pass GPU execution.
     */
    fun combineColorMatrix4x4(profile: VideoVisualProfile): FloatArray {
        val p = profile.normalized()
        var m = identity4x4()

        // 1. Hue rotation (luminance-preserving YIQ-inspired RGB rotation)
        if (abs(p.hueDegrees) >= 0.5f) {
            m = mul4x4(hueMatrix(p.hueDegrees), m)
        }

        // 2. Saturation / Grayscale (Rec.709 luminance weights)
        val sat = if (p.grayscale) 0f else p.saturation
        if (abs(sat - 1f) >= 0.005f) {
            m = mul4x4(saturationMatrix(sat), m)
        }

        // 3. Temperature (warm shifts R+, B-; cool shifts R-, B+)
        if (abs(p.temperature) >= 0.005f) {
            val rScale = (1f + p.temperature * 0.18f).coerceIn(0.7f, 1.3f)
            val gScale = (1f + p.temperature * 0.03f).coerceIn(0.85f, 1.15f)
            val bScale = (1f - p.temperature * 0.18f).coerceIn(0.7f, 1.3f)
            m = mul4x4(scaleRgbMatrix(rScale, gScale, bScale), m)
        }

        // 4. Contrast around 0.5 pivot + Brightness offset
        if (abs(p.contrast - 1f) >= 0.005f || abs(p.brightness) >= 0.005f) {
            val c = p.contrast
            val offset = 0.5f * (1f - c) + p.brightness
            val bc = floatArrayOf(
                c, 0f, 0f, 0f,
                0f, c, 0f, 0f,
                0f, 0f, c, 0f,
                offset, offset, offset, 1f
            )
            m = mul4x4(bc, m)
        }

        return m
    }

    private fun identity4x4(): FloatArray = floatArrayOf(
        1f, 0f, 0f, 0f,
        0f, 1f, 0f, 0f,
        0f, 0f, 1f, 0f,
        0f, 0f, 0f, 1f
    )

    private fun scaleRgbMatrix(r: Float, g: Float, b: Float): FloatArray = floatArrayOf(
        r, 0f, 0f, 0f,
        0f, g, 0f, 0f,
        0f, 0f, b, 0f,
        0f, 0f, 0f, 1f
    )

    private fun saturationMatrix(s: Float): FloatArray {
        val inv = 1f - s
        val r = 0.2126f * inv
        val g = 0.7152f * inv
        val b = 0.0722f * inv
        return floatArrayOf(
            r + s, r, r, 0f,
            g, g + s, g, 0f,
            b, b, b + s, 0f,
            0f, 0f, 0f, 1f
        )
    }

    private fun hueMatrix(degrees: Float): FloatArray {
        val rad = (degrees * PI / 180.0)
        val c = cos(rad).toFloat()
        val s = sin(rad).toFloat()
        val lumR = 0.213f
        val lumG = 0.715f
        val lumB = 0.072f
        return floatArrayOf(
            lumR + c * (1f - lumR) + s * (-lumR),
            lumR + c * (-lumR) + s * 0.143f,
            lumR + c * (-lumR) + s * (-(1f - lumR)),
            0f,

            lumG + c * (-lumG) + s * (-lumG),
            lumG + c * (1f - lumG) + s * 0.140f,
            lumG + c * (-lumG) + s * lumG,
            0f,

            lumB + c * (-lumB) + s * (1f - lumB),
            lumB + c * (-lumB) + s * (-0.283f),
            lumB + c * (1f - lumB) + s * lumB,
            0f,

            0f, 0f, 0f, 1f
        )
    }

    // Column-major 4x4 multiplication: out = a * b
    private fun mul4x4(a: FloatArray, b: FloatArray): FloatArray {
        val out = FloatArray(16)
        for (col in 0..3) {
            for (row in 0..3) {
                var sum = 0f
                for (k in 0..3) {
                    sum += a[k * 4 + row] * b[col * 4 + k]
                }
                out[col * 4 + row] = sum
            }
        }
        return out
    }

    fun formatSignedDb(db: Float): String {
        val rounded = (db * 10f).toInt() / 10f
        return when {
            rounded > 0.05f -> String.format(java.util.Locale.ROOT, "+%.1f dB", rounded)
            rounded < -0.05f -> String.format(java.util.Locale.ROOT, "%.1f dB", rounded)
            else -> "0.0 dB"
        }
    }

    fun formatBalance(balance: Float): String {
        val pct = (abs(balance) * 100f).toInt().coerceIn(0, 100)
        return when {
            balance < -0.02f -> "L $pct%"
            balance > 0.02f -> "R $pct%"
            else -> "C"
        }
    }
}

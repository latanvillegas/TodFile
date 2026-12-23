package com.example.media

import android.content.Context
import android.content.Intent
import android.media.audiofx.AudioEffect
import android.media.audiofx.DynamicsProcessing
import android.media.audiofx.Equalizer
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.TrackSelectionParameters.AudioOffloadPreferences
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import com.example.core.fs.AudioBandSpec
import com.example.core.fs.AudioDspEngineType
import com.example.core.fs.AudioDspProfile
import com.example.core.fs.AudioDspRuntimeStatus
import com.example.core.fs.AudioDspScope
import com.example.core.fs.DspPresets
import com.example.core.fs.MediaEfficiencyMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.abs
import kotlin.math.log10

/**
 * Shared native DSP engine controller reusable by both TodFilesAudioService (music) and
 * VideoPlayerScreen (video).
 *
 * Design & safety guarantees:
 * - Strictly attaches ONLY to the player's own valid `audioSessionId > 0` (NEVER global session 0).
 * - Creates ZERO AudioEffect instances when disabled or when efficiency mode is ORIGINAL/SAVING.
 * - Prioritizes `android.media.audiofx.DynamicsProcessing` (10-band PreEQ, 4-band MBC, Limiter,
 *   per-channel input gain for preamp/headroom/L-R balance) and falls back to `Equalizer` using
 *   real device band counts, center frequencies, and millibel gain ranges.
 * - Applies automatic headroom attenuation and optional peak limiting to mitigate clipping risk
 *   (does not guarantee absolute elimination of distortion on all transducers/recordings).
 * - Never simulates DSP using player master volume.
 * - Releases all native handles cleanly on session change, disable, failure, or destruction.
 */
@OptIn(UnstableApi::class)
class AudioEffectsController(private val scope: AudioDspScope) {

    private var dynamicsProcessing: DynamicsProcessing? = null
    private var equalizerFallback: Equalizer? = null
    private var attachedSessionId: Int = 0
    private var attachedChannelCount: Int = 0
    private var currentChannelCount: Int = 2
    private var currentEngineType: AudioDspEngineType = AudioDspEngineType.NONE
    private var originalOffloadPreferences: AudioOffloadPreferences? = null
    private var offloadOverriddenForDsp: Boolean = false
    private var currentProfile: AudioDspProfile = AudioDspProfile(enabled = false)
    private var currentEfficiencyMode: MediaEfficiencyMode = MediaEfficiencyMode.ORIGINAL

    private val _status = MutableStateFlow(AudioDspRuntimeStatus())
    val status: StateFlow<AudioDspRuntimeStatus> = _status.asStateFlow()

    private val dpCutoffFrequenciesHz = floatArrayOf(
        45f, 90f, 180f, 355f, 710f, 1400f, 2800f, 5600f, 11200f, 20000f
    )
    private val dpDisplayCenterFrequenciesHz = DspPresets.REF_FREQUENCIES_HZ.toFloatArray()
    private val mbcCutoffsHz = floatArrayOf(200f, 1200f, 5000f, 20000f)

    fun captureOriginalOffloadPolicy(player: ExoPlayer) {
        if (originalOffloadPreferences == null) {
            originalOffloadPreferences = player.trackSelectionParameters.audioOffloadPreferences
        }
    }

    /**
     * Synchronizes Audio Offload policy with active DSP state and efficiency mode.
     * Note: Setting `AUDIO_OFFLOAD_MODE_ENABLED` only *permits* offload; it does NOT confirm
     * that hardware DSP offload is actively running on the current output route/format.
     */
    fun applyOffloadPolicy(
        player: ExoPlayer,
        profile: AudioDspProfile,
        efficiencyMode: MediaEfficiencyMode
    ) {
        captureOriginalOffloadPolicy(player)
        val shouldDisableOffload = efficiencyMode == MediaEfficiencyMode.CUSTOM && profile.enabled
        if (shouldDisableOffload) {
            if (!offloadOverriddenForDsp) {
                val disabled = AudioOffloadPreferences.Builder()
                    .setAudioOffloadMode(AudioOffloadPreferences.AUDIO_OFFLOAD_MODE_DISABLED)
                    .setIsGaplessSupportRequired(false)
                    .setIsSpeedChangeSupportRequired(false)
                    .build()
                player.trackSelectionParameters = player.trackSelectionParameters
                    .buildUpon()
                    .setAudioOffloadPreferences(disabled)
                    .build()
                offloadOverriddenForDsp = true
            }
        } else if (offloadOverriddenForDsp) {
            val restored = originalOffloadPreferences ?: AudioOffloadPreferences.Builder()
                .setAudioOffloadMode(AudioOffloadPreferences.AUDIO_OFFLOAD_MODE_ENABLED)
                .build()
            player.trackSelectionParameters = player.trackSelectionParameters
                .buildUpon()
                .setAudioOffloadPreferences(restored)
                .build()
            offloadOverriddenForDsp = false
        }
        _status.value = _status.value.copy(offloadDisabledForDsp = offloadOverriddenForDsp)
    }

    /**
     * Applies [profile] under [efficiencyMode] to [audioSessionId].
     * Passing an invalid session ID (<= 0 or UNSET) safely releases any previously attached effects.
     */
    fun apply(
        audioSessionId: Int,
        profile: AudioDspProfile,
        efficiencyMode: MediaEfficiencyMode,
        channelCount: Int = currentChannelCount
    ) {
        val safeProfile = profile.normalized(scope)
        val safeChannels = channelCount.coerceIn(1, 8)
        currentProfile = safeProfile
        currentEfficiencyMode = efficiencyMode
        currentChannelCount = safeChannels

        val shouldBeActive = efficiencyMode == MediaEfficiencyMode.CUSTOM && safeProfile.enabled
        if (!shouldBeActive) {
            releaseEffectsOnly()
            _status.value = AudioDspRuntimeStatus(
                requestedEnabled = safeProfile.enabled,
                effectiveEnabled = false,
                engineType = AudioDspEngineType.NONE,
                attachedSessionId = 0,
                channelCount = safeChannels,
                bands = defaultPreviewBands(safeProfile),
                offloadDisabledForDsp = offloadOverriddenForDsp
            )
            return
        }

        if (audioSessionId <= 0 || audioSessionId == C.AUDIO_SESSION_ID_UNSET) {
            releaseEffectsOnly()
            _status.value = AudioDspRuntimeStatus(
                requestedEnabled = true,
                effectiveEnabled = false,
                engineType = AudioDspEngineType.NONE,
                attachedSessionId = 0,
                channelCount = safeChannels,
                bands = defaultPreviewBands(safeProfile),
                offloadDisabledForDsp = offloadOverriddenForDsp,
                errorNote = "Waiting for valid player audio session"
            )
            return
        }

        val needsRebind = attachedSessionId != audioSessionId ||
            (currentEngineType == AudioDspEngineType.DYNAMICS_PROCESSING &&
                (dynamicsProcessing == null || attachedChannelCount != safeChannels)) ||
            (currentEngineType == AudioDspEngineType.EQUALIZER_FALLBACK && equalizerFallback == null) ||
            currentEngineType == AudioDspEngineType.NONE ||
            currentEngineType == AudioDspEngineType.FAILED

        if (needsRebind) {
            releaseEffectsOnly()
            attachBestEngine(audioSessionId, safeChannels)
        }

        when (currentEngineType) {
            AudioDspEngineType.DYNAMICS_PROCESSING -> {
                val ok = configureDynamicsProcessing(safeProfile, safeChannels)
                if (!ok) {
                    releaseEffectsOnly()
                    if (tryAttachEqualizerFallback(audioSessionId)) {
                        configureEqualizerFallback(safeProfile)
                    } else {
                        publishFailed("DSP engine unavailable on this device/session")
                    }
                }
            }
            AudioDspEngineType.EQUALIZER_FALLBACK -> {
                if (!configureEqualizerFallback(safeProfile)) {
                    releaseEffectsOnly()
                    publishFailed("Equalizer fallback failed to apply")
                }
            }
            else -> publishFailed("No compatible DSP engine available")
        }
    }

    private fun attachBestEngine(sessionId: Int, channelCount: Int) {
        if (tryAttachDynamicsProcessing(sessionId, channelCount)) return
        if (tryAttachEqualizerFallback(sessionId)) return
        currentEngineType = AudioDspEngineType.FAILED
        attachedSessionId = 0
    }

    private fun tryAttachDynamicsProcessing(sessionId: Int, channelCount: Int): Boolean {
        return runCatching {
            val config = DynamicsProcessing.Config.Builder(
                DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION,
                channelCount,
                /* preEqInUse = */ true,
                dpCutoffFrequenciesHz.size,
                /* mbcInUse = */ true,
                mbcCutoffsHz.size,
                /* postEqInUse = */ false,
                0,
                /* limiterInUse = */ true
            ).build()
            val dp = DynamicsProcessing(0, sessionId, config)
            dp.enabled = true
            dynamicsProcessing = dp
            attachedSessionId = sessionId
            attachedChannelCount = channelCount
            currentEngineType = AudioDspEngineType.DYNAMICS_PROCESSING
        }.isSuccess
    }

    private fun tryAttachEqualizerFallback(sessionId: Int): Boolean {
        return runCatching {
            val eq = Equalizer(0, sessionId)
            eq.enabled = true
            equalizerFallback = eq
            attachedSessionId = sessionId
            currentEngineType = AudioDspEngineType.EQUALIZER_FALLBACK
        }.isSuccess
    }

    private fun configureDynamicsProcessing(profile: AudioDspProfile, channelCount: Int): Boolean {
        val dp = dynamicsProcessing ?: return false
        return runCatching {
            val effectiveGains = dpDisplayCenterFrequenciesHz.map { freq ->
                DspPresets.computeEffectiveBandGainDb(profile, freq)
            }
            val headroomDb = DspPresets.computeHeadroomCompensationDb(profile, effectiveGains)
            val baseInputGainDb = (profile.preampDb + headroomDb).coerceIn(-18f, 6f)

            // Real L/R balance via per-channel attenuation (never boosts above baseInputGainDb).
            val balanceEffective = channelCount >= 2 && abs(profile.balance) >= 0.02f
            for (ch in 0 until channelCount) {
                val chAttenDb = when {
                    channelCount < 2 -> 0f
                    ch == 0 && profile.balance > 0.02f -> attenuationDbForBalance(profile.balance)
                    ch == 1 && profile.balance < -0.02f -> attenuationDbForBalance(-profile.balance)
                    else -> 0f
                }
                dp.setInputGainbyChannel(ch, (baseInputGainDb + chAttenDb).coerceIn(-48f, 6f))
            }

            // Pre-EQ (10 bands adapted to playable spectrum)
            val preEq = DynamicsProcessing.Eq(true, true, dpCutoffFrequenciesHz.size)
            for (i in dpCutoffFrequenciesHz.indices) {
                preEq.setBand(i, DynamicsProcessing.EqBand(true, dpCutoffFrequenciesHz[i], effectiveGains[i]))
            }
            for (ch in 0 until channelCount) {
                dp.setPreEqByChannelIndex(ch, preEq)
            }

            // MBC for real Night Mode dynamic range compression and gentle volume leveling/normalization.
            val mbcActive = profile.nightModeCompression || profile.normalizationEnabled
            val mbc = DynamicsProcessing.Mbc(true, mbcActive, mbcCutoffsHz.size)
            val threshold = when {
                profile.nightModeCompression -> -24f
                profile.normalizationEnabled -> -18f
                else -> -6f
            }
            val ratio = when {
                profile.nightModeCompression -> 4.5f
                profile.normalizationEnabled -> 2.4f
                else -> 1f
            }
            val makeupPostGain = when {
                profile.nightModeCompression -> 4f
                profile.normalizationEnabled -> 2.5f
                else -> 0f
            }
            for (i in mbcCutoffsHz.indices) {
                mbc.setBand(
                    i,
                    DynamicsProcessing.MbcBand(
                        /* enabled = */ mbcActive,
                        /* cutoffFrequency = */ mbcCutoffsHz[i],
                        /* attackTime = */ if (profile.nightModeCompression) 8f else 20f,
                        /* releaseTime = */ if (profile.nightModeCompression) 140f else 220f,
                        /* ratio = */ ratio,
                        /* threshold = */ threshold,
                        /* kneeWidth = */ 6f,
                        /* noiseGateThreshold = */ -90f,
                        /* expanderRatio = */ 1f,
                        /* preGain = */ 0f,
                        /* postGain = */ makeupPostGain
                    )
                )
            }
            for (ch in 0 until channelCount) {
                dp.setMbcByChannelIndex(ch, mbc)
            }

            // Output Limiter stage (mitigates peak clipping; does not guarantee zero distortion).
            val limiter = DynamicsProcessing.Limiter(
                /* inUse = */ true,
                /* enabled = */ profile.limiterEnabled,
                /* linkGroup = */ 0,
                /* attackTime = */ 2f,
                /* releaseTime = */ 60f,
                /* ratio = */ 10f,
                /* threshold = */ -1.0f,
                /* postGain = */ 0f
            )
            for (ch in 0 until channelCount) {
                dp.setLimiterByChannelIndex(ch, limiter)
            }

            dp.enabled = true

            val bands = dpDisplayCenterFrequenciesHz.indices.map { i ->
                AudioBandSpec(
                    index = i,
                    centerFreqHz = dpDisplayCenterFrequenciesHz[i],
                    minDb = DspPresets.MIN_BAND_DB,
                    maxDb = DspPresets.MAX_BAND_DB,
                    effectiveGainDb = effectiveGains[i]
                )
            }
            _status.value = AudioDspRuntimeStatus(
                requestedEnabled = true,
                effectiveEnabled = true,
                engineType = AudioDspEngineType.DYNAMICS_PROCESSING,
                attachedSessionId = attachedSessionId,
                channelCount = channelCount,
                bands = bands,
                supportsPreamp = true,
                supportsLimiter = true,
                limiterEffective = profile.limiterEnabled,
                supportsBalance = channelCount >= 2,
                balanceEffective = balanceEffective,
                supportsMbc = true,
                mbcEffective = mbcActive,
                headroomCompensationDb = headroomDb,
                offloadDisabledForDsp = offloadOverriddenForDsp
            )
        }.isSuccess
    }

    private fun configureEqualizerFallback(profile: AudioDspProfile): Boolean {
        val eq = equalizerFallback ?: return false
        return runCatching {
            val count = eq.numberOfBands.toInt().coerceAtLeast(0)
            val range = eq.bandLevelRange
            val minMb = range.getOrNull(0)?.toInt() ?: -1500
            val maxMb = range.getOrNull(1)?.toInt() ?: 1500
            val minDb = minMb / 100f
            val maxDb = maxMb / 100f

            val bandSpecs = ArrayList<AudioBandSpec>(count)
            val rawGains = ArrayList<Float>(count)
            val freqs = ArrayList<Float>(count)
            for (i in 0 until count) {
                val freqHz = (eq.getCenterFreq(i.toShort()) / 1000f).coerceAtLeast(20f)
                val g = DspPresets.computeEffectiveBandGainDb(profile, freqHz)
                freqs.add(freqHz)
                rawGains.add(g)
            }
            val headroomDb = DspPresets.computeHeadroomCompensationDb(profile, rawGains)
            val globalShift = profile.preampDb + headroomDb
            for (i in 0 until count) {
                val targetDb = (rawGains[i] + globalShift).coerceIn(minDb, maxDb)
                val targetMb = (targetDb * 100f).toInt().coerceIn(minMb, maxMb).toShort()
                eq.setBandLevel(i.toShort(), targetMb)
                bandSpecs.add(
                    AudioBandSpec(
                        index = i,
                        centerFreqHz = freqs[i],
                        minDb = minDb,
                        maxDb = maxDb,
                        effectiveGainDb = targetDb
                    )
                )
            }
            eq.enabled = true

            _status.value = AudioDspRuntimeStatus(
                requestedEnabled = true,
                effectiveEnabled = true,
                engineType = AudioDspEngineType.EQUALIZER_FALLBACK,
                attachedSessionId = attachedSessionId,
                channelCount = currentChannelCount,
                bands = bandSpecs,
                supportsPreamp = false,
                supportsLimiter = false,
                limiterEffective = false,
                supportsBalance = false,
                balanceEffective = false,
                supportsMbc = false,
                mbcEffective = false,
                headroomCompensationDb = headroomDb,
                offloadDisabledForDsp = offloadOverriddenForDsp
            )
        }.isSuccess
    }

    private fun publishFailed(reason: String) {
        currentEngineType = AudioDspEngineType.FAILED
        attachedSessionId = 0
        _status.value = AudioDspRuntimeStatus(
            requestedEnabled = true,
            effectiveEnabled = false,
            engineType = AudioDspEngineType.FAILED,
            attachedSessionId = 0,
            channelCount = currentChannelCount,
            bands = defaultPreviewBands(currentProfile),
            offloadDisabledForDsp = offloadOverriddenForDsp,
            errorNote = reason
        )
    }

    private fun attenuationDbForBalance(factor: Float): Float {
        val safe = factor.coerceIn(0f, 1f)
        if (safe >= 0.99f) return -36f
        val linear = (1f - safe).coerceAtLeast(0.015f)
        return (20.0 * log10(linear.toDouble())).toFloat().coerceIn(-36f, 0f)
    }

    private fun defaultPreviewBands(profile: AudioDspProfile): List<AudioBandSpec> =
        DspPresets.REF_FREQUENCIES_HZ.mapIndexed { i, freq ->
            AudioBandSpec(
                index = i,
                centerFreqHz = freq,
                minDb = DspPresets.MIN_BAND_DB,
                maxDb = DspPresets.MAX_BAND_DB,
                effectiveGainDb = DspPresets.computeEffectiveBandGainDb(profile, freq)
            )
        }

    private fun releaseEffectsOnly() {
        runCatching { dynamicsProcessing?.release() }
        dynamicsProcessing = null
        runCatching { equalizerFallback?.release() }
        equalizerFallback = null
        attachedSessionId = 0
        attachedChannelCount = 0
        currentEngineType = AudioDspEngineType.NONE
    }

    fun release(player: ExoPlayer? = null) {
        releaseEffectsOnly()
        if (player != null && offloadOverriddenForDsp) {
            runCatching {
                val restored = originalOffloadPreferences ?: AudioOffloadPreferences.Builder()
                    .setAudioOffloadMode(AudioOffloadPreferences.AUDIO_OFFLOAD_MODE_ENABLED)
                    .build()
                player.trackSelectionParameters = player.trackSelectionParameters
                    .buildUpon()
                    .setAudioOffloadPreferences(restored)
                    .build()
            }
        }
        offloadOverriddenForDsp = false
        originalOffloadPreferences = null
        _status.value = AudioDspRuntimeStatus(bands = defaultPreviewBands(currentProfile))
    }

    companion object {
        /**
         * Launches the optional system audio effects panel for a valid player audioSessionId.
         * Returns false when no compatible system activity exists or launch fails.
         * Note: External OEM panels (e.g. Dolby Atmos) vary by manufacturer and may double-process
         * audio if internal DSP is also active.
         */
        fun launchSystemAudioEffectsPanel(
            context: Context,
            audioSessionId: Int,
            isVideo: Boolean
        ): Boolean {
            if (audioSessionId <= 0 || audioSessionId == C.AUDIO_SESSION_ID_UNSET) return false
            val intent = Intent(AudioEffect.ACTION_DISPLAY_AUDIO_EFFECT_CONTROL_PANEL).apply {
                putExtra(AudioEffect.EXTRA_AUDIO_SESSION, audioSessionId)
                putExtra(AudioEffect.EXTRA_PACKAGE_NAME, context.packageName)
                putExtra(
                    AudioEffect.EXTRA_CONTENT_TYPE,
                    if (isVideo) AudioEffect.CONTENT_TYPE_MOVIE else AudioEffect.CONTENT_TYPE_MUSIC
                )
            }
            if (intent.resolveActivity(context.packageManager) == null) return false
            return runCatching {
                context.startActivity(intent)
                true
            }.getOrDefault(false)
        }
    }
}

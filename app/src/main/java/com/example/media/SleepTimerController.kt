package com.example.media

import android.os.SystemClock
import com.example.core.fs.SleepTimerMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class SleepTimerState(
    val mode: SleepTimerMode = SleepTimerMode.OFF,
    val endElapsedMs: Long = 0L,
    val remainingMs: Long = 0L
) {
    val isActive: Boolean get() = mode != SleepTimerMode.OFF
}

/**
 * Shared monotonic sleep timer controller for music (inside TodFilesAudioService) and video
 * (inside VideoPlayerScreen).
 *
 * Efficiency invariants:
 * - Uses `SystemClock.elapsedRealtime()` so wall-clock adjustments cannot skew deadlines.
 * - Uses ONE cancellable coroutine delay for the expiration trigger (zero WorkManager, zero
 *   AlarmManager, zero extra services, zero WakeLocks).
 * - Countdown tick updates run ONLY while at least one visible UI consumer is attached.
 * - Never auto-resumes playback after pausing.
 */
class SleepTimerController(
    private val scope: CoroutineScope,
    private val onExpire: () -> Unit
) {
    private val _state = MutableStateFlow(SleepTimerState())
    val state: StateFlow<SleepTimerState> = _state.asStateFlow()

    private var expireJob: Job? = null
    private var uiTickJob: Job? = null
    private var uiConsumers: Int = 0

    fun startDurationMinutes(minutes: Int) {
        val safeMin = minutes.coerceIn(1, 720)
        startDurationMs(safeMin * 60_000L)
    }

    fun startDurationMs(durationMs: Long) {
        cancel()
        val safeMs = durationMs.coerceAtLeast(1_000L)
        val endElapsed = SystemClock.elapsedRealtime() + safeMs
        _state.value = SleepTimerState(
            mode = SleepTimerMode.DURATION,
            endElapsedMs = endElapsed,
            remainingMs = safeMs
        )
        expireJob = scope.launch {
            delay(safeMs)
            if (!isActive) return@launch
            _state.value = SleepTimerState()
            uiTickJob?.cancel()
            uiTickJob = null
            onExpire()
        }
        updateUiTickLoop()
    }

    fun setEndOfCurrentItem() {
        cancel()
        _state.value = SleepTimerState(mode = SleepTimerMode.END_OF_ITEM)
    }

    /**
     * Call when the current track or video ends (or transitions automatically).
     * Returns true if the timer consumed the event and paused playback.
     */
    fun notifyItemEndedOrTransitioned(): Boolean {
        if (_state.value.mode != SleepTimerMode.END_OF_ITEM) return false
        cancel()
        onExpire()
        return true
    }

    fun cancel() {
        expireJob?.cancel()
        expireJob = null
        uiTickJob?.cancel()
        uiTickJob = null
        _state.value = SleepTimerState()
    }

    fun registerUiConsumer() {
        uiConsumers++
        refreshRemainingNow()
        updateUiTickLoop()
    }

    fun unregisterUiConsumer() {
        uiConsumers = (uiConsumers - 1).coerceAtLeast(0)
        updateUiTickLoop()
    }

    fun refreshRemainingNow() {
        val st = _state.value
        if (st.mode == SleepTimerMode.DURATION && st.endElapsedMs > 0L) {
            val rem = (st.endElapsedMs - SystemClock.elapsedRealtime()).coerceAtLeast(0L)
            _state.value = st.copy(remainingMs = rem)
        }
    }

    private fun updateUiTickLoop() {
        val st = _state.value
        val shouldTick = uiConsumers > 0 && st.mode == SleepTimerMode.DURATION
        if (!shouldTick) {
            uiTickJob?.cancel()
            uiTickJob = null
            return
        }
        if (uiTickJob?.isActive == true) return
        uiTickJob = scope.launch {
            while (isActive && _state.value.mode == SleepTimerMode.DURATION && uiConsumers > 0) {
                refreshRemainingNow()
                delay(1_000L)
            }
        }
    }
}

package com.example.ui.components

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalViewConfiguration
import com.example.core.fs.DisplayLayoutMath
import com.example.core.fs.DisplaySettings
import kotlin.math.abs

/**
 * Multi-touch pinch-to-zoom modifier that transitions smoothly across the 6 existing
 * [com.example.core.fs.ViewMode] entries and 50%..250% icon/thumbnail scale with hysteresis.
 *
 * Guarantees:
 * - Strictly requires >= 2 active pointers (never intercepts 1-finger scroll, click, or long-press).
 * - Preserves manual view-mode synchronization by invoking [onCommitSettings] ONLY on gesture end.
 * - Triggers subtle discrete haptics when stepping to another view mode.
 */
@Composable
fun Modifier.pinchToZoomViewMode(
    currentSettings: DisplaySettings,
    enabled: Boolean = true,
    onLivePreview: (DisplaySettings?) -> Unit,
    onCommitSettings: (DisplaySettings) -> Unit
): Modifier = composed {
    val latestSettings by rememberUpdatedState(currentSettings)
    val latestPreview by rememberUpdatedState(onLivePreview)
    val latestCommit by rememberUpdatedState(onCommitSettings)
    val haptics = LocalHapticFeedback.current
    val viewConfig = LocalViewConfiguration.current

    if (!enabled) return@composed this

    pointerInput(enabled) {
        val touchSlopPx = viewConfig.touchSlop
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false)
            var isPinching = false
            var accumulatedZoom = 1f
            var workingSettings = latestSettings
            var didChange = false
            var initialSpanDelta = 0f

            do {
                val event = awaitPointerEvent()
                val pressedChanges = event.changes.filter { it.pressed }
                if (pressedChanges.size >= 2) {
                    val zoom = event.calculateZoom()
                    if (zoom.isFinite() && zoom > 0f) {
                        val deltaRatio = abs(zoom - 1f)
                        if (!isPinching) {
                            initialSpanDelta += deltaRatio * touchSlopPx * 4f
                            if (initialSpanDelta > touchSlopPx || deltaRatio >= 0.06f) {
                                isPinching = true
                                workingSettings = latestSettings
                                accumulatedZoom = 1f
                                latestPreview(workingSettings)
                            }
                        }
                        if (isPinching) {
                            accumulatedZoom *= zoom
                            val step = DisplayLayoutMath.resolvePinchZoomStep(workingSettings, accumulatedZoom)
                            if (step.consumedThreshold) {
                                if (step.settings != workingSettings) {
                                    workingSettings = step.settings
                                    didChange = true
                                    latestPreview(workingSettings)
                                    if (step.modeChanged) {
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    }
                                }
                                accumulatedZoom = 1f
                            }
                            event.changes.forEach { change ->
                                if (change.positionChanged()) change.consume()
                            }
                        }
                    }
                } else if (isPinching) {
                    break
                }
            } while (event.changes.any { it.pressed })

            if (isPinching) {
                latestPreview(null)
                if (didChange && workingSettings != latestSettings) {
                    latestCommit(workingSettings)
                }
            }
        }
    }
}

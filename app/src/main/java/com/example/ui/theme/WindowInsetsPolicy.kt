package com.example.ui.theme

import com.example.core.fs.AppScreen
import com.example.core.fs.StatusBarMode

/**
 * Unknown window mode is treated conservatively: retain the caption safe area.
 */
internal fun shouldReclaimTopBars(
    hideStatusBar: Boolean,
    inMultiWindowMode: Boolean?
): Boolean = hideStatusBar && inMultiWindowMode == false

/** A video can request more immersive UI, but cannot cancel the user's hide preference. */
internal fun shouldHideTopBars(
    mode: StatusBarMode,
    screen: AppScreen,
    videoFullscreen: Boolean
): Boolean = mode.shouldHideOn(screen) || (screen is AppScreen.VideoPlayer && videoFullscreen)

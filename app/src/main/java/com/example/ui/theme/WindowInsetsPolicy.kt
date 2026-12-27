package com.example.ui.theme

/**
 * Unknown window mode is treated conservatively: retain the caption safe area.
 */
internal fun shouldReclaimTopBars(
    hideStatusBar: Boolean,
    inMultiWindowMode: Boolean?
): Boolean = hideStatusBar && inMultiWindowMode == false

package com.example.ui.theme

import com.example.core.fs.AppScreen
import com.example.core.fs.StatusBarMode
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WindowInsetsPolicyTest {
    @Test
    fun onlyHiddenBarsInConfirmedFullscreenReclaimTopSpace() {
        assertTrue(shouldReclaimTopBars(true, false))
        assertFalse(shouldReclaimTopBars(true, true))
        assertFalse(shouldReclaimTopBars(true, null))
        assertFalse(shouldReclaimTopBars(false, false))
        assertFalse(shouldReclaimTopBars(false, true))
        assertFalse(shouldReclaimTopBars(false, null))
    }

    @Test
    fun alwaysHiddenSurvivesVideoEntryToggleAndReturn() {
        val mode = StatusBarMode.HIDE_ALWAYS
        val video = AppScreen.VideoPlayer("video.mp4")
        assertTrue(shouldHideTopBars(mode, AppScreen.Home, false))
        for (fullscreen in listOf(false, true, false)) {
            assertTrue(shouldHideTopBars(mode, video, fullscreen))
        }
        assertTrue(shouldHideTopBars(mode, AppScreen.Settings, false))
    }

    @Test
    fun viewerOnlyHidesDuringPlaybackAndRestoresOnExit() {
        val mode = StatusBarMode.HIDE_IN_VIEWERS
        val video = AppScreen.VideoPlayer("video.mp4")
        assertTrue(shouldHideTopBars(mode, video, false))
        assertTrue(shouldHideTopBars(mode, video, true))
        assertFalse(shouldHideTopBars(mode, AppScreen.Home, true))
        assertFalse(shouldHideTopBars(mode, AppScreen.Home, false))
    }

    @Test
    fun explicitFullscreenOverrideEndsWithTheVideo() {
        val mode = StatusBarMode.SHOW_ALWAYS
        val video = AppScreen.VideoPlayer("video.mp4")
        assertFalse(shouldHideTopBars(mode, video, false))
        assertTrue(shouldHideTopBars(mode, video, true))
        assertFalse(shouldHideTopBars(mode, AppScreen.Settings, true))
    }
}

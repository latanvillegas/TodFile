package com.example.ui.theme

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
}

package com.example.core.fs

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExternalAccessPolicyTest {
    @Test
    fun isolatedMode_blocksPickerAndDocumentRoots() {
        assertFalse(ExternalAccessMode.ISOLATED.allowsPicker)
        assertFalse(ExternalAccessMode.ISOLATED.showsDocumentRoots)
        assertFalse(ExternalAccessMode.ISOLATED.opensFullHome)
    }

    @Test
    fun visualPicker_hasUriBackendWithoutAdvertisingRoots() {
        assertTrue(ExternalAccessMode.TODFILES_PICKER.allowsPicker)
        assertFalse(ExternalAccessMode.TODFILES_PICKER.showsDocumentRoots)
        assertTrue(ExternalAccessMode.TODFILES_PICKER.opensFullHome)
    }

    @Test
    fun safMode_exposesBothPickerAndDocumentRoots() {
        assertTrue(ExternalAccessMode.SAF_AND_PICKER.allowsPicker)
        assertTrue(ExternalAccessMode.SAF_AND_PICKER.showsDocumentRoots)
        assertFalse(ExternalAccessMode.SAF_AND_PICKER.opensFullHome)
    }

    @Test
    fun statusBarVisibility_respectsSettingsAndViewers() {
        val settings = AppScreen.Settings
        val viewer = AppScreen.PdfViewer("/storage/emulated/0/Download/sample.pdf")
        assertFalse(StatusBarMode.SHOW_ALWAYS.shouldHideOn(settings))
        assertFalse(StatusBarMode.SHOW_ALWAYS.shouldHideOn(viewer))
        assertFalse(StatusBarMode.HIDE_IN_VIEWERS.shouldHideOn(settings))
        assertTrue(StatusBarMode.HIDE_IN_VIEWERS.shouldHideOn(viewer))
        assertTrue(StatusBarMode.HIDE_ALWAYS.shouldHideOn(settings))
        assertTrue(StatusBarMode.HIDE_ALWAYS.shouldHideOn(viewer))
    }
}

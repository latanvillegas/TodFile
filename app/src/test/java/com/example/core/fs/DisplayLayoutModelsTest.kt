package com.example.core.fs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DisplayLayoutModelsTest {

    @Test
    fun viewModes_allSixPresentAndLegacyListMigrates() {
        assertEquals(
            listOf(
                ViewMode.DETAILED,
                ViewMode.COMPACT_LIST,
                ViewMode.EXTENDED_LIST,
                ViewMode.GRID,
                ViewMode.GALLERY,
                ViewMode.MOSAIC
            ),
            ViewMode.entries
        )
        assertEquals(ViewMode.EXTENDED_LIST, ViewMode.fromStored("LIST"))
        assertEquals(ViewMode.EXTENDED_LIST, ViewMode.fromStored(null))
        assertEquals(ViewMode.EXTENDED_LIST, ViewMode.fromStored("UNKNOWN_MODE"))
        assertEquals(ViewMode.MOSAIC, ViewMode.fromStored("MOSAIC"))
        assertEquals(ViewMode.GALLERY, ViewMode.fromStored("GALLERY"))
        assertEquals(ViewMode.COMPACT_LIST, ViewMode.fromStored("COMPACT_LIST"))
    }

    @Test
    fun displaySettings_clampsBoundsAndPreservesIndependentTextScale() {
        val clampedLow = DisplaySettings(
            viewMode = ViewMode.GRID,
            iconScalePercent = 10,
            textScalePercent = 20,
            rowHeightDp = 10,
            itemSpacingDp = -5,
            manualColumns = -2
        ).normalized()
        assertEquals(50, clampedLow.iconScalePercent)
        assertEquals(75, clampedLow.textScalePercent)
        assertEquals(36, clampedLow.rowHeightDp)
        assertEquals(0, clampedLow.itemSpacingDp)
        assertEquals(0, clampedLow.manualColumns)

        val clampedHigh = DisplaySettings(
            viewMode = ViewMode.GALLERY,
            iconScalePercent = 999,
            textScalePercent = 300,
            rowHeightDp = 500,
            itemSpacingDp = 80,
            manualColumns = 20
        ).normalized()
        assertEquals(400, clampedHigh.iconScalePercent)
        assertEquals(220, clampedHigh.textScalePercent)
        assertEquals(280, clampedHigh.rowHeightDp)
        assertEquals(32, clampedHigh.itemSpacingDp)
        assertEquals(8, clampedHigh.manualColumns)

        val autoRow = DisplaySettings(rowHeightDp = 0).normalized()
        assertEquals(0, autoRow.rowHeightDp)

        val independent = DisplaySettings(iconScalePercent = 380, textScalePercent = 80).normalized()
        assertEquals(380, independent.iconScalePercent)
        assertEquals(80, independent.textScalePercent)
        assertEquals(0.8f, DisplayLayoutMath.effectiveTextScale(independent), 0.001f)
    }

    @Test
    fun adaptiveAndManualColumns_phoneAndTablet() {
        // Manual override always wins
        assertEquals(
            5,
            DisplayLayoutMath.resolveGridColumns(ViewMode.GRID, 360f, 100, 8, manualColumns = 5)
        )
        // Phone vs tablet adaptive
        val phoneGridCols = DisplayLayoutMath.resolveGridColumns(ViewMode.GRID, 360f, 100, 8, 0)
        val tabletGridCols = DisplayLayoutMath.resolveGridColumns(ViewMode.GRID, 960f, 100, 8, 0)
        assertTrue(phoneGridCols in 2..4)
        assertTrue(tabletGridCols > phoneGridCols)

        // Larger icon scale reduces columns all the way down to 1..2 jumbo showcase columns on tablet
        val smallIconCols = DisplayLayoutMath.resolveGridColumns(ViewMode.MOSAIC, 1067f, 50, 4, 0)
        val hugeIconCols = DisplayLayoutMath.resolveGridColumns(ViewMode.MOSAIC, 1067f, 400, 8, 0)
        assertTrue(smallIconCols > hugeIconCols)
        assertTrue(hugeIconCols in 1..2)

        // List modes always return 1 column
        assertEquals(1, DisplayLayoutMath.resolveGridColumns(ViewMode.DETAILED, 1280f, 100, 8, 0))
    }

    @Test
    fun nextViewMode_cyclesThroughAllSixModes() {
        var mode = ViewMode.entries.first()
        val visited = mutableSetOf<ViewMode>()
        repeat(ViewMode.entries.size) {
            visited.add(mode)
            mode = DisplayLayoutMath.nextViewMode(mode)
        }
        assertEquals(ViewMode.entries.toSet(), visited)
        assertEquals(ViewMode.entries.first(), mode)
    }

    @Test
    fun folderOverridesAndSerialization_roundTripAndCorruptResilience() {
        val global = DisplaySettings(ViewMode.EXTENDED_LIST, 100, 100, 0, 8, 0)
        val dcim = DisplaySettings(ViewMode.GALLERY, 180, 110, 0, 12, 3)
        val overrides = mapOf(
            "/storage/emulated/0/DCIM" to dcim,
            "/storage/emulated/0/Download" to DisplaySettings(ViewMode.COMPACT_LIST, 75, 90, 40, 2, 0)
        )

        assertEquals(
            dcim,
            DisplayLayoutMath.resolveEffectiveSettings(global, overrides, "/storage/emulated/0/DCIM/")
        )
        assertEquals(
            global,
            DisplayLayoutMath.resolveEffectiveSettings(global, overrides, "/storage/emulated/0/Documents")
        )

        val encoded = DisplayLayoutMath.encodeFolderOverrides(overrides)
        val decoded = DisplayLayoutMath.decodeFolderOverrides(encoded)
        assertEquals(overrides, decoded)

        assertNull(DisplayLayoutMath.decodeSettings(""))
        assertNull(DisplayLayoutMath.decodeSettings("corrupt_without_equals"))
        assertTrue(DisplayLayoutMath.decodeFolderOverrides("broken\nline\tbad").isEmpty())

        // Cap enforcement
        val many = (1..250).associate { "/dir/$it" to global }
        val encodedMany = DisplayLayoutMath.encodeFolderOverrides(many)
        assertEquals(DisplayLayoutMath.MAX_FOLDER_OVERRIDES, DisplayLayoutMath.decodeFolderOverrides(encodedMany).size)
    }
}

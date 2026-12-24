package com.example.core.fs

import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * Per-view display customization shared globally or overridden per folder.
 * Pure Kotlin / JVM-testable with zero Android framework dependencies.
 */
data class DisplaySettings(
    val viewMode: ViewMode = ViewMode.EXTENDED_LIST,
    val iconScalePercent: Int = 100,
    val textScalePercent: Int = 100,
    val rowHeightDp: Int = 0,     // 0 = automatic for view mode
    val itemSpacingDp: Int = 8,
    val manualColumns: Int = 0    // 0 = automatic adaptive columns
) {
    fun normalized(): DisplaySettings = copy(
        iconScalePercent = iconScalePercent.coerceIn(
            DisplayLayoutMath.MIN_ICON_SCALE,
            DisplayLayoutMath.MAX_ICON_SCALE
        ),
        textScalePercent = textScalePercent.coerceIn(
            DisplayLayoutMath.MIN_TEXT_SCALE,
            DisplayLayoutMath.MAX_TEXT_SCALE
        ),
        rowHeightDp = if (rowHeightDp <= 0) 0 else rowHeightDp.coerceIn(
            DisplayLayoutMath.MIN_ROW_HEIGHT_DP,
            DisplayLayoutMath.MAX_ROW_HEIGHT_DP
        ),
        itemSpacingDp = itemSpacingDp.coerceIn(
            DisplayLayoutMath.MIN_SPACING_DP,
            DisplayLayoutMath.MAX_SPACING_DP
        ),
        manualColumns = if (manualColumns <= 0) 0 else manualColumns.coerceIn(
            DisplayLayoutMath.MIN_MANUAL_COLUMNS,
            DisplayLayoutMath.MAX_MANUAL_COLUMNS
        )
    )
}

object DisplayLayoutMath {
    const val MIN_ICON_SCALE = 50
    const val MAX_ICON_SCALE = 250
    const val MIN_TEXT_SCALE = 75
    const val MAX_TEXT_SCALE = 160
    const val MIN_ROW_HEIGHT_DP = 36
    const val MAX_ROW_HEIGHT_DP = 144
    const val MIN_SPACING_DP = 0
    const val MAX_SPACING_DP = 24
    const val MIN_MANUAL_COLUMNS = 1
    const val MAX_MANUAL_COLUMNS = 8
    const val MAX_FOLDER_OVERRIDES = 200

    fun isGridMode(mode: ViewMode): Boolean =
        mode == ViewMode.GRID || mode == ViewMode.GALLERY || mode == ViewMode.MOSAIC

    fun baseIconSizeDp(mode: ViewMode): Float = when (mode) {
        ViewMode.DETAILED -> 38f
        ViewMode.COMPACT_LIST -> 28f
        ViewMode.EXTENDED_LIST -> 46f
        ViewMode.GRID -> 58f
        ViewMode.GALLERY -> 128f
        ViewMode.MOSAIC -> 112f
    }

    fun defaultRowHeightDp(mode: ViewMode): Float = when (mode) {
        ViewMode.COMPACT_LIST -> 44f
        ViewMode.DETAILED -> 54f
        ViewMode.EXTENDED_LIST -> 68f
        ViewMode.GRID -> 132f
        ViewMode.GALLERY -> 184f
        ViewMode.MOSAIC -> 120f
    }

    fun effectiveIconSizeDp(settings: DisplaySettings): Float {
        val safe = settings.normalized()
        return (baseIconSizeDp(safe.viewMode) * safe.iconScalePercent / 100f).coerceIn(20f, 240f)
    }

    fun effectiveRowHeightDp(settings: DisplaySettings): Float {
        val safe = settings.normalized()
        if (safe.rowHeightDp > 0) return safe.rowHeightDp.toFloat()
        val base = defaultRowHeightDp(safe.viewMode)
        val icon = effectiveIconSizeDp(safe)
        return when (safe.viewMode) {
            ViewMode.COMPACT_LIST -> maxOf(base, icon + 10f).coerceAtMost(144f)
            ViewMode.DETAILED -> maxOf(base, icon + 12f).coerceAtMost(160f)
            ViewMode.EXTENDED_LIST -> maxOf(base, icon + 18f).coerceAtMost(180f)
            else -> maxOf(base, icon + 36f)
        }
    }

    fun effectiveTextScale(settings: DisplaySettings): Float =
        settings.normalized().textScalePercent / 100f

    fun effectiveSpacingDp(settings: DisplaySettings): Float =
        settings.normalized().itemSpacingDp.toFloat()

    fun effectiveThumbnailPx(iconSizeDp: Float, density: Float): Int {
        val raw = (iconSizeDp * density.coerceIn(1f, 4f)).roundToInt()
        return ImageFormatSniffer.bucketThumbnailPx(raw)
    }

    /**
     * Resolves column count for Grid, Gallery, and Mosaic modes.
     * Supports manual override (1..8) or adaptive sizing based on available width,
     * icon/thumbnail scale (50%..250%), and item spacing — phone and tablet safe.
     */
    fun resolveGridColumns(
        mode: ViewMode,
        availableWidthDp: Float,
        iconScalePercent: Int,
        spacingDp: Int,
        manualColumns: Int
    ): Int {
        if (manualColumns > 0) {
            return manualColumns.coerceIn(MIN_MANUAL_COLUMNS, MAX_MANUAL_COLUMNS)
        }
        val width = availableWidthDp.coerceAtLeast(240f)
        val scale = iconScalePercent.coerceIn(MIN_ICON_SCALE, MAX_ICON_SCALE) / 100f
        val gap = spacingDp.coerceIn(MIN_SPACING_DP, MAX_SPACING_DP).toFloat()
        val baseCellDp = when (mode) {
            ViewMode.GRID -> 116f
            ViewMode.GALLERY -> 176f
            ViewMode.MOSAIC -> 108f
            else -> return 1
        }
        val targetCellDp = (baseCellDp * scale).coerceIn(58f, 340f)
        val usable = (width - gap).coerceAtLeast(targetCellDp)
        val computed = floor((usable + gap) / (targetCellDp + gap)).toInt()
        val minCols = if (mode == ViewMode.GALLERY) 1 else if (scale >= 2.0f) 1 else 2
        return computed.coerceIn(minCols, MAX_MANUAL_COLUMNS)
    }

    fun nextViewMode(current: ViewMode): ViewMode {
        val values = ViewMode.entries
        return values[(current.ordinal + 1) % values.size]
    }

    /**
     * Ordered density-to-visual ladder for pinch-to-zoom view mode transitions.
     * Preserves all 6 ViewMode entries with zero renames or removals.
     */
    val PINCH_MODE_LADDER: List<ViewMode> = listOf(
        ViewMode.COMPACT_LIST,
        ViewMode.DETAILED,
        ViewMode.EXTENDED_LIST,
        ViewMode.GRID,
        ViewMode.MOSAIC,
        ViewMode.GALLERY
    )

    const val PINCH_STEP_IN_THRESHOLD = 1.28f
    const val PINCH_STEP_OUT_THRESHOLD = 0.78f

    data class PinchStepResult(
        val settings: DisplaySettings,
        val modeChanged: Boolean,
        val consumedThreshold: Boolean
    )

    /**
     * Evaluates a pinch zoom gesture delta with hysteresis across the 6 existing view modes
     * and clamped 50%..250% icon/thumbnail scale.
     */
    fun resolvePinchZoomStep(
        current: DisplaySettings,
        accumulatedZoom: Float
    ): PinchStepResult {
        val safe = current.normalized()
        if (!accumulatedZoom.isFinite() || accumulatedZoom <= 0f) {
            return PinchStepResult(safe, modeChanged = false, consumedThreshold = false)
        }
        val idx = PINCH_MODE_LADDER.indexOf(safe.viewMode).takeIf { it >= 0 } ?: 2
        if (accumulatedZoom >= PINCH_STEP_IN_THRESHOLD) {
            val scaled = (safe.iconScalePercent * 1.15f).roundToInt()
                .coerceIn(MIN_ICON_SCALE, MAX_ICON_SCALE)
            return if (idx < PINCH_MODE_LADDER.lastIndex && safe.iconScalePercent >= 120) {
                val nextMode = PINCH_MODE_LADDER[idx + 1]
                PinchStepResult(
                    settings = safe.copy(viewMode = nextMode, iconScalePercent = 100).normalized(),
                    modeChanged = true,
                    consumedThreshold = true
                )
            } else if (scaled != safe.iconScalePercent) {
                PinchStepResult(
                    settings = safe.copy(iconScalePercent = scaled).normalized(),
                    modeChanged = false,
                    consumedThreshold = true
                )
            } else if (idx < PINCH_MODE_LADDER.lastIndex) {
                val nextMode = PINCH_MODE_LADDER[idx + 1]
                PinchStepResult(
                    settings = safe.copy(viewMode = nextMode, iconScalePercent = 100).normalized(),
                    modeChanged = true,
                    consumedThreshold = true
                )
            } else {
                PinchStepResult(safe, modeChanged = false, consumedThreshold = true)
            }
        }
        if (accumulatedZoom <= PINCH_STEP_OUT_THRESHOLD) {
            val scaled = (safe.iconScalePercent * 0.85f).roundToInt()
                .coerceIn(MIN_ICON_SCALE, MAX_ICON_SCALE)
            return if (idx > 0 && safe.iconScalePercent <= 85) {
                val prevMode = PINCH_MODE_LADDER[idx - 1]
                PinchStepResult(
                    settings = safe.copy(viewMode = prevMode, iconScalePercent = 100).normalized(),
                    modeChanged = true,
                    consumedThreshold = true
                )
            } else if (scaled != safe.iconScalePercent) {
                PinchStepResult(
                    settings = safe.copy(iconScalePercent = scaled).normalized(),
                    modeChanged = false,
                    consumedThreshold = true
                )
            } else if (idx > 0) {
                val prevMode = PINCH_MODE_LADDER[idx - 1]
                PinchStepResult(
                    settings = safe.copy(viewMode = prevMode, iconScalePercent = 100).normalized(),
                    modeChanged = true,
                    consumedThreshold = true
                )
            } else {
                PinchStepResult(safe, modeChanged = false, consumedThreshold = true)
            }
        }
        return PinchStepResult(safe, modeChanged = false, consumedThreshold = false)
    }

    fun normalizeFolderKey(path: String): String {
        val trimmed = path.trim()
        if (trimmed.length <= 1) return trimmed
        return trimmed.trimEnd('/').ifEmpty { "/" }
    }

    fun resolveEffectiveSettings(
        global: DisplaySettings,
        folderOverrides: Map<String, DisplaySettings>,
        folderPath: String?
    ): DisplaySettings {
        if (folderPath.isNullOrBlank()) return global.normalized()
        val key = normalizeFolderKey(folderPath)
        return (folderOverrides[key] ?: global).normalized()
    }

    fun encodeSettings(settings: DisplaySettings): String {
        val s = settings.normalized()
        return "v=1;mode=${s.viewMode.name};icon=${s.iconScalePercent};text=${s.textScalePercent};" +
            "row=${s.rowHeightDp};gap=${s.itemSpacingDp};col=${s.manualColumns}"
    }

    fun decodeSettings(raw: String?): DisplaySettings? {
        if (raw.isNullOrBlank()) return null
        val map = HashMap<String, String>()
        raw.split(';').forEach { part ->
            val idx = part.indexOf('=')
            if (idx > 0 && idx < part.length - 1) {
                map[part.substring(0, idx).trim()] = part.substring(idx + 1).trim()
            }
        }
        if (map.isEmpty()) return null
        val mode = ViewMode.fromStored(map["mode"])
        val icon = map["icon"]?.toIntOrNull() ?: 100
        val text = map["text"]?.toIntOrNull() ?: 100
        val row = map["row"]?.toIntOrNull() ?: 0
        val gap = map["gap"]?.toIntOrNull() ?: 8
        val col = map["col"]?.toIntOrNull() ?: 0
        return DisplaySettings(
            viewMode = mode,
            iconScalePercent = icon,
            textScalePercent = text,
            rowHeightDp = row,
            itemSpacingDp = gap,
            manualColumns = col
        ).normalized()
    }

    fun encodeFolderOverrides(overrides: Map<String, DisplaySettings>): String =
        overrides.entries
            .take(MAX_FOLDER_OVERRIDES)
            .joinToString("\n") { (path, settings) ->
                "${path.replace("\n", "")}\t${encodeSettings(settings)}"
            }

    fun decodeFolderOverrides(raw: String?): Map<String, DisplaySettings> {
        if (raw.isNullOrBlank()) return emptyMap()
        val result = LinkedHashMap<String, DisplaySettings>()
        raw.lineSequence().forEach { line ->
            val tab = line.indexOf('\t')
            if (tab > 0 && tab < line.length - 1) {
                val path = normalizeFolderKey(line.substring(0, tab))
                val decoded = decodeSettings(line.substring(tab + 1))
                if (path.isNotBlank() && decoded != null) {
                    result[path] = decoded
                }
            }
        }
        return result
    }
}

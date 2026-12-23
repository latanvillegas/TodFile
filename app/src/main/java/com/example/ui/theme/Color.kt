package com.example.ui.theme

import androidx.compose.ui.graphics.Color

object TodFilesColors {
    // TodFiles Pure AMOLED & Pure Light base — zero gray surfaces, zero tonal elevation tints
    val PureWhite = Color(0xFFFFFFFF)
    val PureBlack = Color(0xFF000000)

    // Crisp 1.dp hairline borders defining structure on pure surfaces
    val LightBorder = Color(0xFFE5E7EB)
    val DarkBorder = Color(0xFF222222)

    // Subtle press states
    val LightPressed = Color(0xFFF3F4F6)
    val DarkPressed = Color(0xFF121212)

    // High-contrast ink
    val LightOnSurface = Color(0xFF0A0F1A)
    val LightOnSurfaceMuted = Color(0xFF6B7280)
    val DarkOnSurface = Color(0xFFFFFFFF)
    val DarkOnSurfaceMuted = Color(0xFFA1A1AA)

    // Brand & Screenshot-faithful expressive accents
    val ElectricBlue = Color(0xFF2196F3)
    val ElectricBlueDark = Color(0xFF3B82F6)
    val CyanAccent = Color(0xFF00BFA5)
    val SettingsTeal = Color(0xFF00BFA5)

    // Saturated Category Icon Tokens (matching user's screenshots + crisp on AMOLED)
    val CategoryImages = Color(0xFFB500D6)
    val CategoryAudio = Color(0xFF00E5C3)
    val CategoryVideos = Color(0xFFC62828)
    val CategoryDocuments = Color(0xFF1576F3)
    val CategoryDownloads = Color(0xFF29A3F2)
    val CategoryApps = Color(0xFF8FD400)
    val CategoryNewFiles = Color(0xFFE6B64B)
    val CategoryArchives = Color(0xFFFF9100)
    val CategoryAnalysis = Color(0xFF5A5D62)
    val CategoryTrash = Color(0xFF2196F3)

    // File type & folder tokens
    val FolderAmber = Color(0xFFE5B367)
    val FolderAmberDark = Color(0xFFC99445)
    val HouseRed = Color(0xFFEF5350)
    val DriveLight = Color(0xFFD3D6DA)
    val DriveBezel = Color(0xFFB0B5BC)
    val DriveLedGreen = Color(0xFF8BC34A)
    val DriveLedTeal = Color(0xFF00BFA5)
    val StorageBlue = Color(0xFF2196F3)
    val StorageTeal = Color(0xFF00BFA5)
    val PdfRed = Color(0xFFEF4444)
    val TextSlate = Color(0xFF64748B)
    val ApkGreen = Color(0xFF8FD400)
    val UnknownGray = Color(0xFF78909C)

    // Status tokens
    val WarningAmber = Color(0xFFF59E0B)
    val SuccessGreen = Color(0xFF16A34A)
    val DangerRed = Color(0xFFFF3B30)

    // Spotify Encore vivid default media accent
    val EncoreTeal = Color(0xFF00D4C8)
    val EncoreGlowAlpha = 0.24f

    // Home reference card, pill & storage bar tokens (pure #000000 / #FFFFFF outer background preserved)
    val HomeCardDark = Color(0xFF0E0F12)
    val HomeCardDarkBorder = Color(0xFF23262D)
    val HomePillDark = Color(0xFF1A1E25)
    val HomePillDarkBorder = Color(0xFF2E333D)
    val HomeProgressTrackDark = Color(0xFF222730)
    val HomeTextMutedDark = Color(0xFF9EA5B0)

    val HomeCardLight = Color(0xFFF7F8FA)
    val HomeCardLightBorder = Color(0xFFE2E6ED)
    val HomePillLight = Color(0xFFFFFFFF)
    val HomePillLightBorder = Color(0xFFD5DCE6)
    val HomeProgressTrackLight = Color(0xFFE3E8EF)
    val HomeTextMutedLight = Color(0xFF5A6370)

    val HomeProgressCyan = Color(0xFF2DA9E6)
}

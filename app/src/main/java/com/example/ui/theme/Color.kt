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

    // 8 Realistic Paper Theme palettes (existing pure #FFFFFF Light & #000000 AMOLED preserved untouched)
    // A. Papel Sepia Antiguo
    val PaperSepiaBg = Color(0xFFF2E6CE)
    val PaperSepiaSurface = Color(0xFFFAF2E1)
    val PaperSepiaInk = Color(0xFF2B1E12)
    val PaperSepiaMuted = Color(0xFF6B5640)
    val PaperSepiaAccent = Color(0xFF8C4A27)
    val PaperSepiaBorder = Color(0xFFD6C2A1)
    val PaperSepiaPressed = Color(0xFFE7D7B9)

    // B. Papel Libro Clásico
    val PaperBookBg = Color(0xFFF8F4E8)
    val PaperBookSurface = Color(0xFFFFFDF7)
    val PaperBookInk = Color(0xFF221F1B)
    val PaperBookMuted = Color(0xFF656056)
    val PaperBookAccent = Color(0xFF355E4B)
    val PaperBookBorder = Color(0xFFDDD5C4)
    val PaperBookPressed = Color(0xFFEDE6D5)

    // C. Papel Kraft Natural
    val PaperKraftBg = Color(0xFFE2CCA8)
    val PaperKraftSurface = Color(0xFFEAD7B7)
    val PaperKraftInk = Color(0xFF26190F)
    val PaperKraftMuted = Color(0xFF5D4631)
    val PaperKraftAccent = Color(0xFF7D3C1D)
    val PaperKraftBorder = Color(0xFFC4AA82)
    val PaperKraftPressed = Color(0xFFD6BC94)

    // D. Papel Verjurado de Archivo
    val PaperLaidBg = Color(0xFFF4EFE6)
    val PaperLaidSurface = Color(0xFFFBF8F1)
    val PaperLaidInk = Color(0xFF1D2733)
    val PaperLaidMuted = Color(0xFF586470)
    val PaperLaidAccent = Color(0xFF2B547E)
    val PaperLaidBorder = Color(0xFFD4CFC4)
    val PaperLaidPressed = Color(0xFFE8E2D7)

    // E. Papel Carbón Nocturno
    val PaperCharcoalBg = Color(0xFF1A1816)
    val PaperCharcoalSurface = Color(0xFF23201D)
    val PaperCharcoalInk = Color(0xFFE8DFD1)
    val PaperCharcoalMuted = Color(0xFFA79C8C)
    val PaperCharcoalAccent = Color(0xFFC89B62)
    val PaperCharcoalBorder = Color(0xFF3A342E)
    val PaperCharcoalPressed = Color(0xFF2D2925)

    // F. Papel Marfil
    val PaperIvoryBg = Color(0xFFFFF9E9)
    val PaperIvorySurface = Color(0xFFFFFCF3)
    val PaperIvoryInk = Color(0xFF39372D)
    val PaperIvoryMuted = Color(0xFF746F5F)
    val PaperIvoryAccent = Color(0xFF9A875B)
    val PaperIvoryBorder = Color(0xFFE2DAC3)
    val PaperIvoryPressed = Color(0xFFF3ECD8)

    // G. Papel Gris Mineral
    val PaperMineralBg = Color(0xFFE1E2DF)
    val PaperMineralSurface = Color(0xFFEFF0ED)
    val PaperMineralInk = Color(0xFF353A3C)
    val PaperMineralMuted = Color(0xFF60676A)
    val PaperMineralAccent = Color(0xFF52676D)
    val PaperMineralBorder = Color(0xFFC6C8C4)
    val PaperMineralPressed = Color(0xFFD5D7D3)

    // H. Papel Reciclado
    val PaperRecycledBg = Color(0xFFD5CBB7)
    val PaperRecycledSurface = Color(0xFFE3DAC9)
    val PaperRecycledInk = Color(0xFF423F35)
    val PaperRecycledMuted = Color(0xFF696456)
    val PaperRecycledAccent = Color(0xFF70654F)
    val PaperRecycledBorder = Color(0xFFB8AE98)
    val PaperRecycledPressed = Color(0xFFC9BFA9)
}

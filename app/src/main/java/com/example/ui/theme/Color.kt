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
    val PaperSepiaBg = Color(0xFFEBD8B7)
    val PaperSepiaSurface = Color(0xFFF7ECD6)
    val PaperSepiaInk = Color(0xFF24170C)
    val PaperSepiaMuted = Color(0xFF5A422D)
    val PaperSepiaAccent = Color(0xFF843718)
    val PaperSepiaBorder = Color(0xFFB49A76)
    val PaperSepiaPressed = Color(0xFFD4C0A0)

    // B. Papel Libro Clásico
    val PaperBookBg = Color(0xFFF3EDE0)
    val PaperBookSurface = Color(0xFFFBF7EE)
    val PaperBookInk = Color(0xFF1D1B18)
    val PaperBookMuted = Color(0xFF544F46)
    val PaperBookAccent = Color(0xFF2E624A)
    val PaperBookBorder = Color(0xFFC2BAA8)
    val PaperBookPressed = Color(0xFFDCD5C4)

    // C. Papel Kraft Natural
    val PaperKraftBg = Color(0xFFC6A276)
    val PaperKraftSurface = Color(0xFFE0C49E)
    val PaperKraftInk = Color(0xFF1C1108)
    val PaperKraftMuted = Color(0xFF382313)
    val PaperKraftAccent = Color(0xFF8E3516)
    val PaperKraftBorder = Color(0xFF8E6C46)
    val PaperKraftPressed = Color(0xFFB08E64)

    // D. Papel Verjurado de Archivo
    val PaperLaidBg = Color(0xFFEEE9DE)
    val PaperLaidSurface = Color(0xFFF8F5EE)
    val PaperLaidInk = Color(0xFF16212E)
    val PaperLaidMuted = Color(0xFF485462)
    val PaperLaidAccent = Color(0xFF285480)
    val PaperLaidBorder = Color(0xFFB8B3A6)
    val PaperLaidPressed = Color(0xFFD4D0C5)

    // E. Papel Carbón Nocturno
    val PaperCharcoalBg = Color(0xFF181716)
    val PaperCharcoalSurface = Color(0xFF262422)
    val PaperCharcoalInk = Color(0xFFF2EBE0)
    val PaperCharcoalMuted = Color(0xFFB6AD9E)
    val PaperCharcoalAccent = Color(0xFFD0A25A)
    val PaperCharcoalBorder = Color(0xFF6C6256)
    val PaperCharcoalPressed = Color(0xFF403C37)

    // F. Papel Marfil
    val PaperIvoryBg = Color(0xFFF2ECE0)
    val PaperIvorySurface = Color(0xFFFAF7F0)
    val PaperIvoryInk = Color(0xFF221E19)
    val PaperIvoryMuted = Color(0xFF585148)
    val PaperIvoryAccent = Color(0xFF79502A)
    val PaperIvoryBorder = Color(0xFFBEB6A6)
    val PaperIvoryPressed = Color(0xFFDBD4C5)

    // G. Papel Gris Mineral
    val PaperMineralBg = Color(0xFFDFE4E8)
    val PaperMineralSurface = Color(0xFFEEF2F5)
    val PaperMineralInk = Color(0xFF1A2129)
    val PaperMineralMuted = Color(0xFF444F5B)
    val PaperMineralAccent = Color(0xFF345575)
    val PaperMineralBorder = Color(0xFFAAB2BA)
    val PaperMineralPressed = Color(0xFFC5CCD2)

    // H. Papel Reciclado
    val PaperRecycledBg = Color(0xFFDED5BF)
    val PaperRecycledSurface = Color(0xFFEFE9D9)
    val PaperRecycledInk = Color(0xFF211B13)
    val PaperRecycledMuted = Color(0xFF50473A)
    val PaperRecycledAccent = Color(0xFF3B662E)
    val PaperRecycledBorder = Color(0xFFA69C86)
    val PaperRecycledPressed = Color(0xFFC4BBA5)
}

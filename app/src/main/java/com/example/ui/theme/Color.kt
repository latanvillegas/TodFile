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

    // Matte Lithographic / Archival Inks for Physical Paper Themes (light stock & charcoal stock)
    val PaperInkImages = Color(0xFF73305E)
    val PaperInkAudio = Color(0xFF245458)
    val PaperInkVideos = Color(0xFF983626)
    val PaperInkDocuments = Color(0xFF234F7A)
    val PaperInkApps = Color(0xFF4D6D2D)
    val PaperInkNewFiles = Color(0xFF91541E)
    val PaperInkArchives = Color(0xFF9A5422)

    val PaperCharcoalInkImages = Color(0xFFC78EB6)
    val PaperCharcoalInkAudio = Color(0xFF72A7A8)
    val PaperCharcoalInkVideos = Color(0xFFD67360)
    val PaperCharcoalInkDocuments = Color(0xFF7FA6CC)
    val PaperCharcoalInkApps = Color(0xFF96B672)
    val PaperCharcoalInkNewFiles = Color(0xFFD69C5D)
    val PaperCharcoalInkArchives = Color(0xFFDC965B)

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
    // A. Papel Sepia Cálido
    val PaperSepiaBg = Color(0xFFEBD8B7)
    val PaperSepiaSurface = Color(0xFFF5E8CF)
    val PaperSepiaInk = Color(0xFF24170C)
    val PaperSepiaMuted = Color(0xFF5A422D)
    val PaperSepiaAccent = Color(0xFF8A391B)
    val PaperSepiaBorder = Color(0xFFB39873)
    val PaperSepiaPressed = Color(0xFFD4C09E)

    // B. Papel de Libro Clásico
    val PaperBookBg = Color(0xFFF1EBDD)
    val PaperBookSurface = Color(0xFFF9F4E8)
    val PaperBookInk = Color(0xFF1E1B18)
    val PaperBookMuted = Color(0xFF544E45)
    val PaperBookAccent = Color(0xFF2F5E46)
    val PaperBookBorder = Color(0xFFC0B7A4)
    val PaperBookPressed = Color(0xFFDAD2C0)

    // C. Papel Kraft Natural (300gsm unbleached cardstock)
    val PaperKraftBg = Color(0xFFCBA87E)
    val PaperKraftSurface = Color(0xFFDDC3A0)
    val PaperKraftInk = Color(0xFF1E1309)
    val PaperKraftMuted = Color(0xFF422A16)
    val PaperKraftAccent = Color(0xFF94381A)
    val PaperKraftBorder = Color(0xFF917049)
    val PaperKraftPressed = Color(0xFFB7946B)

    // D. Papel Verjurado de Archivo
    val PaperLaidBg = Color(0xFFEDE8DC)
    val PaperLaidSurface = Color(0xFFF6F2E9)
    val PaperLaidInk = Color(0xFF17222F)
    val PaperLaidMuted = Color(0xFF495563)
    val PaperLaidAccent = Color(0xFF28527A)
    val PaperLaidBorder = Color(0xFFB7B1A3)
    val PaperLaidPressed = Color(0xFFD3CFC3)

    // E. Papel Carbón Nocturno
    val PaperCharcoalBg = Color(0xFF181716)
    val PaperCharcoalSurface = Color(0xFF252321)
    val PaperCharcoalInk = Color(0xFFF2EBE0)
    val PaperCharcoalMuted = Color(0xFFB6AD9E)
    val PaperCharcoalAccent = Color(0xFFD0A25A)
    val PaperCharcoalBorder = Color(0xFF6B6155)
    val PaperCharcoalPressed = Color(0xFF3E3A35)

    // F. Papel Marfil (Cold-press cotton & walnut fountain-pen ink)
    val PaperIvoryBg = Color(0xFFF0EADE)
    val PaperIvorySurface = Color(0xFFF8F4EC)
    val PaperIvoryInk = Color(0xFF221D18)
    val PaperIvoryMuted = Color(0xFF585046)
    val PaperIvoryAccent = Color(0xFF6E4726)
    val PaperIvoryBorder = Color(0xFFBCB3A2)
    val PaperIvoryPressed = Color(0xFFD9D1C1)

    // G. Papel Piedra Mineral
    val PaperMineralBg = Color(0xFFDCE2E6)
    val PaperMineralSurface = Color(0xFFECEFF2)
    val PaperMineralInk = Color(0xFF1B222A)
    val PaperMineralMuted = Color(0xFF46515D)
    val PaperMineralAccent = Color(0xFF355472)
    val PaperMineralBorder = Color(0xFFA7B0B8)
    val PaperMineralPressed = Color(0xFFC3CBD1)

    // H. Papel Reciclado Botánico
    val PaperRecycledBg = Color(0xFFDCD3BC)
    val PaperRecycledSurface = Color(0xFFECE5D3)
    val PaperRecycledInk = Color(0xFF211B13)
    val PaperRecycledMuted = Color(0xFF514739)
    val PaperRecycledAccent = Color(0xFF3E6530)
    val PaperRecycledBorder = Color(0xFFA49A83)
    val PaperRecycledPressed = Color(0xFFC2B9A2)
}

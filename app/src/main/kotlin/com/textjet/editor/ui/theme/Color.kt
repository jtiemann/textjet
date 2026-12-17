package com.textjet.editor.ui.theme

import androidx.compose.ui.graphics.Color

// Light palette — inspired by macOS TextEdit paper & brushed chrome
val PaperLight = Color(0xFFFFFFFF)
val ChromeLight = Color(0xFFF4F3EF)
val ChromeElevatedLight = Color(0xFFEAE8E1)
val InkLight = Color(0xFF1A1A1D)
val InkMutedLight = Color(0xFF6B6B74)
val DividerLight = Color(0xFFE2E0D8)
val AccentLight = Color(0xFF2563EB)
val AccentContainerLight = Color(0xFFDBEAFE)
val OnAccentContainerLight = Color(0xFF1E3A8A)

// Dark palette — distraction-free dark paper & graphite chrome
val PaperDark = Color(0xFF161618)
val ChromeDark = Color(0xFF1F1F23)
val ChromeElevatedDark = Color(0xFF2B2B31)
val InkDark = Color(0xFFEDEDEF)
val InkMutedDark = Color(0xFF9898A2)
val DividerDark = Color(0xFF313139)
val AccentDark = Color(0xFF60A5FA)
val AccentContainerDark = Color(0xFF1E3A5F)
val OnAccentContainerDark = Color(0xFFDBEAFE)

// Search match highlights
val SearchMatchHighlightLight = Color(0x55FACC15)
val SearchCurrentHighlightLight = Color(0xCCF59E0B)
val SearchMatchHighlightDark = Color(0x55CA8A04)
val SearchCurrentHighlightDark = Color(0xCCF59E0B)

// Rich text palette swatches (stored as ARGB hex in HTML)
data class TextColorOption(
    val name: String,
    val hex: String?, // null = default theme ink
    val previewColor: Color,
)

val EditorTextColors = listOf(
    TextColorOption("Default", null, Color(0xFF1A1A1D)),
    TextColorOption("Slate", "#64748B", Color(0xFF64748B)),
    TextColorOption("Crimson", "#DC2626", Color(0xFFDC2626)),
    TextColorOption("Amber", "#D97706", Color(0xFFD97706)),
    TextColorOption("Emerald", "#059669", Color(0xFF059669)),
    TextColorOption("Blue", "#2563EB", Color(0xFF2563EB)),
    TextColorOption("Violet", "#7C3AED", Color(0xFF7C3AED)),
)

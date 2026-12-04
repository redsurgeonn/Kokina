package com.kisisel.maruzkalma.ui.theme

import androidx.compose.ui.graphics.Color

// Zemin & Yüzey Paletleri (Monet / Dynamic Color kullanılmaz)
val LightBackground = Color(0xFFF6F7F9)
val LightCard = Color(0xFFFFFFFF)
val LightCardBorder = Color(0xFFE1E6ED)
val LightCardEdge = Color(0xFFDCE1E8)
val LightSurfaceVariant = Color(0xFFEDF0F4)
val LightOnSurface = Color(0xFF172026)
val LightOnSurfaceVariant = Color(0xFF56636D)

val SlateDarkBackground = Color(0xFF131F24)
val SlateDarkCard = Color(0xFF1B2B32)
val SlateDarkCardBorder = Color(0xFF283E48)
val SlateDarkCardEdge = Color(0xFF2D444E)
val SlateDarkSurfaceVariant = Color(0xFF22353E)
val SlateDarkOnSurface = Color(0xFFEAF0F3)
val SlateDarkOnSurfaceVariant = Color(0xFF9FB2BC)

val AmoledBackground = Color(0xFF000000)
val AmoledCard = Color(0xFF111316)
val AmoledCardBorder = Color(0xFF1E2228)
val AmoledCardEdge = Color(0xFF242930)
val AmoledSurfaceVariant = Color(0xFF171A1F)
val AmoledOnSurface = Color(0xFFEDF0F2)
val AmoledOnSurfaceVariant = Color(0xFF949DA6)

// Kademeli Direnç Renkleri (1-3 Zümrüt, 4-6 Sıcak Kehribar, 7-10 Koyu Mercan/Terrakota)
val ResistanceLowColor = Color(0xFF2EC27E)
val ResistanceMediumColor = Color(0xFFF59E0B)
val ResistanceHighColor = Color(0xFFC9644A)

// Nötr, yargısız ikincil uyarı tonu
val SoftWarningNeutral = Color(0xFF8C7A68)
val SoftWarningContainerLight = Color(0xFFF0EAE3)
val SoftWarningContainerDark = Color(0xFF2B2621)

data class AccentColors(
    val fill: Color,
    val edge: Color,
    val onAccent: Color,
    val containerLight: Color,
    val onContainerLight: Color,
    val containerDark: Color,
    val onContainerDark: Color
)

val EmeraldAccent = AccentColors(
    fill = Color(0xFF2EC27E),
    edge = Color(0xFF1F8F5B),
    onAccent = Color(0xFF062114),
    containerLight = Color(0xFFD9F5E7),
    onContainerLight = Color(0xFF0D3D26),
    containerDark = Color(0xFF143827),
    onContainerDark = Color(0xFF9CEAC4)
)

val CobaltAccent = AccentColors(
    fill = Color(0xFF3B82F6),
    edge = Color(0xFF2359B8),
    onAccent = Color(0xFFFFFFFF),
    containerLight = Color(0xFFDBEAFE),
    onContainerLight = Color(0xFF13336B),
    containerDark = Color(0xFF162C52),
    onContainerDark = Color(0xFFA8CAFF)
)

val IndigoAccent = AccentColors(
    fill = Color(0xFF8B5CF6),
    edge = Color(0xFF6434C9),
    onAccent = Color(0xFFFFFFFF),
    containerLight = Color(0xFFEDE9FE),
    onContainerLight = Color(0xFF32186B),
    containerDark = Color(0xFF2B1D4D),
    onContainerDark = Color(0xFFD2C2FF)
)

val AmberAccent = AccentColors(
    fill = Color(0xFFF59E0B),
    edge = Color(0xFFB87104),
    onAccent = Color(0xFF261802),
    containerLight = Color(0xFFFEF3C7),
    onContainerLight = Color(0xFF543503),
    containerDark = Color(0xFF3D2A07),
    onContainerDark = Color(0xFFFCD688)
)

val MonochromeAccent = AccentColors(
    fill = Color(0xFF8E97A4),
    edge = Color(0xFF5D6570),
    onAccent = Color(0xFF0F1215),
    containerLight = Color(0xFFE5E8EC),
    onContainerLight = Color(0xFF1E2329),
    containerDark = Color(0xFF24282E),
    onContainerDark = Color(0xFFD8DEE6)
)

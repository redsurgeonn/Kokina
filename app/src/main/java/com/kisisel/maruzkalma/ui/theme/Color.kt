package com.kisisel.maruzkalma.ui.theme

import androidx.compose.ui.graphics.Color

// Zemin tonları (Açık, Yumuşak Koyu, AMOLED Siyah)
val CalmBackground = Color(0xFFF8F7F4)
val CalmOnBackground = Color(0xFF1D201E)
val CalmSurface = Color(0xFFFDFCF9)
val CalmSurfaceVariant = Color(0xFFE9ECE8)
val CalmOnSurfaceVariant = Color(0xFF4B534E)
val CalmOutline = Color(0xFFC3C9C3)
val CalmOutlineVariant = Color(0xFFE0E4DF)

val DarkBackground = Color(0xFF151816)
val DarkSurface = Color(0xFF1B1F1C)
val DarkSurfaceVariant = Color(0xFF282E2A)
val DarkOnSurface = Color(0xFFE4E7E4)
val DarkOnSurfaceVariant = Color(0xFFB7BFB9)
val DarkOutline = Color(0xFF434A45)
val DarkOutlineVariant = Color(0xFF2C322E)

val AmoledBackground = Color(0xFF000000)
val AmoledSurface = Color(0xFF0E0E0E)
val AmoledSurfaceVariant = Color(0xFF141414)
val AmoledOnSurface = Color(0xFFE8EAE8)
val AmoledOnSurfaceVariant = Color(0xFFA7AEA9)
val AmoledOutline = Color(0xFF2C2C2C)
val AmoledOutlineVariant = Color(0xFF1C1C1C)

// Nötr, yargısız uyarı tonları (kırmızı kullanılmaz)
val SoftWarningNeutral = Color(0xFF6E6254)
val SoftWarningContainer = Color(0xFFEEE6DC)
val DarkWarningNeutral = Color(0xFFC7B9A8)
val DarkWarningContainer = Color(0xFF332D26)

data class AccentTokens(
    val lightPrimary: Color,
    val lightOnPrimary: Color,
    val lightPrimaryContainer: Color,
    val lightOnPrimaryContainer: Color,
    val lightSecondary: Color,
    val lightOnSecondary: Color,
    val lightSecondaryContainer: Color,
    val lightOnSecondaryContainer: Color,
    val darkPrimary: Color,
    val darkOnPrimary: Color,
    val darkPrimaryContainer: Color,
    val darkOnPrimaryContainer: Color,
    val darkSecondaryContainer: Color,
    val darkOnSecondaryContainer: Color
)

val SageTokens = AccentTokens(
    lightPrimary = Color(0xFF426658),
    lightOnPrimary = Color(0xFFFFFFFF),
    lightPrimaryContainer = Color(0xFFCDE5D9),
    lightOnPrimaryContainer = Color(0xFF142A21),
    lightSecondary = Color(0xFF56635C),
    lightOnSecondary = Color(0xFFFFFFFF),
    lightSecondaryContainer = Color(0xFFDAE5DD),
    lightOnSecondaryContainer = Color(0xFF1A2620),
    darkPrimary = Color(0xFF86C5A9),
    darkOnPrimary = Color(0xFF102E22),
    darkPrimaryContainer = Color(0xFF254739),
    darkOnPrimaryContainer = Color(0xFFCDE5D9),
    darkSecondaryContainer = Color(0xFF24302A),
    darkOnSecondaryContainer = Color(0xFFD2DDD6)
)

val OceanTokens = AccentTokens(
    lightPrimary = Color(0xFF3A647A),
    lightOnPrimary = Color(0xFFFFFFFF),
    lightPrimaryContainer = Color(0xFFCBE4F2),
    lightOnPrimaryContainer = Color(0xFF112936),
    lightSecondary = Color(0xFF53616A),
    lightOnSecondary = Color(0xFFFFFFFF),
    lightSecondaryContainer = Color(0xFFD8E4EC),
    lightOnSecondaryContainer = Color(0xFF18242B),
    darkPrimary = Color(0xFF8EC2DE),
    darkOnPrimary = Color(0xFF0F2B3B),
    darkPrimaryContainer = Color(0xFF214254),
    darkOnPrimaryContainer = Color(0xFFCBE4F2),
    darkSecondaryContainer = Color(0xFF222D33),
    darkOnSecondaryContainer = Color(0xFFD0DCE3)
)

val LavenderTokens = AccentTokens(
    lightPrimary = Color(0xFF6B5B8A),
    lightOnPrimary = Color(0xFFFFFFFF),
    lightPrimaryContainer = Color(0xFFE5DCF5),
    lightOnPrimaryContainer = Color(0xFF241B38),
    lightSecondary = Color(0xFF615C6C),
    lightOnSecondary = Color(0xFFFFFFFF),
    lightSecondaryContainer = Color(0xFFE4E0EC),
    lightOnSecondaryContainer = Color(0xFF211E29),
    darkPrimary = Color(0xFFBFAEE3),
    darkOnPrimary = Color(0xFF2A1E42),
    darkPrimaryContainer = Color(0xFF3F325C),
    darkOnPrimaryContainer = Color(0xFFE5DCF5),
    darkSecondaryContainer = Color(0xFF2B2733),
    darkOnSecondaryContainer = Color(0xFFDED9E8)
)

val AmberTokens = AccentTokens(
    lightPrimary = Color(0xFF8C6A3E),
    lightOnPrimary = Color(0xFFFFFFFF),
    lightPrimaryContainer = Color(0xFFF3E2CA),
    lightOnPrimaryContainer = Color(0xFF33230E),
    lightSecondary = Color(0xFF6B6054),
    lightOnSecondary = Color(0xFFFFFFFF),
    lightSecondaryContainer = Color(0xFFEBE2D7),
    lightOnSecondaryContainer = Color(0xFF282119),
    darkPrimary = Color(0xFFD7B587),
    darkOnPrimary = Color(0xFF36250E),
    darkPrimaryContainer = Color(0xFF523C1F),
    darkOnPrimaryContainer = Color(0xFFF3E2CA),
    darkSecondaryContainer = Color(0xFF302A22),
    darkOnSecondaryContainer = Color(0xFFE6DDD2)
)

val MonochromeTokens = AccentTokens(
    lightPrimary = Color(0xFF454947),
    lightOnPrimary = Color(0xFFFFFFFF),
    lightPrimaryContainer = Color(0xFFDCDEDD),
    lightOnPrimaryContainer = Color(0xFF1A1C1B),
    lightSecondary = Color(0xFF5D615F),
    lightOnSecondary = Color(0xFFFFFFFF),
    lightSecondaryContainer = Color(0xFFE4E6E5),
    lightOnSecondaryContainer = Color(0xFF1F2120),
    darkPrimary = Color(0xFFD6DAD8),
    darkOnPrimary = Color(0xFF181A19),
    darkPrimaryContainer = Color(0xFF303331),
    darkOnPrimaryContainer = Color(0xFFEAECEB),
    darkSecondaryContainer = Color(0xFF242625),
    darkOnSecondaryContainer = Color(0xFFDADCD9)
)

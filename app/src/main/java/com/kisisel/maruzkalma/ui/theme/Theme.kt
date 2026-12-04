package com.kisisel.maruzkalma.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import com.kisisel.maruzkalma.domain.model.AccentPalette
import com.kisisel.maruzkalma.domain.model.ThemeMode

@Immutable
data class TactileColors(
    val isDark: Boolean,
    val isAmoled: Boolean,
    val background: Color,
    val cardBackground: Color,
    val cardBorder: Color,
    val cardEdge: Color,
    val surfaceVariant: Color,
    val onSurface: Color,
    val onSurfaceVariant: Color,
    val accentFill: Color,
    val accentEdge: Color,
    val onAccent: Color,
    val mutedFill: Color,
    val mutedEdge: Color
)

val LocalTactileColors = staticCompositionLocalOf {
    TactileColors(
        isDark = true,
        isAmoled = true,
        background = AmoledBackground,
        cardBackground = AmoledCard,
        cardBorder = AmoledCardBorder,
        cardEdge = AmoledCardEdge,
        surfaceVariant = AmoledSurfaceVariant,
        onSurface = AmoledOnSurface,
        onSurfaceVariant = AmoledOnSurfaceVariant,
        accentFill = EmeraldAccent.fill,
        accentEdge = EmeraldAccent.edge,
        onAccent = EmeraldAccent.onAccent,
        mutedFill = AmoledSurfaceVariant,
        mutedEdge = AmoledCardEdge
    )
}

@Composable
fun MaruzKalmaTheme(
    themeMode: ThemeMode = ThemeMode.AMOLED,
    accentPalette: AccentPalette = AccentPalette.EMERALD,
    content: @Composable () -> Unit
) {
    val systemDark = isSystemInDarkTheme()
    val useDark = when (themeMode) {
        ThemeMode.AMOLED, ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
        ThemeMode.SYSTEM -> systemDark
    }
    val useAmoled = themeMode == ThemeMode.AMOLED
    val accent = accentColorsFor(accentPalette)

    val tactile = buildTactileColors(useDark = useDark, useAmoled = useAmoled, accent = accent)
    val materialScheme = buildMaterialScheme(tactile = tactile, accent = accent)

    CompositionLocalProvider(LocalTactileColors provides tactile) {
        MaterialTheme(
            colorScheme = materialScheme,
            typography = CalmTypography,
            content = content
        )
    }
}

private fun accentColorsFor(palette: AccentPalette): AccentColors = when (palette) {
    AccentPalette.EMERALD -> EmeraldAccent
    AccentPalette.COBALT -> CobaltAccent
    AccentPalette.INDIGO -> IndigoAccent
    AccentPalette.AMBER -> AmberAccent
    AccentPalette.MONOCHROME -> MonochromeAccent
}

private fun buildTactileColors(
    useDark: Boolean,
    useAmoled: Boolean,
    accent: AccentColors
): TactileColors {
    return when {
        !useDark -> TactileColors(
            isDark = false,
            isAmoled = false,
            background = LightBackground,
            cardBackground = LightCard,
            cardBorder = LightCardBorder,
            cardEdge = LightCardEdge,
            surfaceVariant = LightSurfaceVariant,
            onSurface = LightOnSurface,
            onSurfaceVariant = LightOnSurfaceVariant,
            accentFill = accent.fill,
            accentEdge = accent.edge,
            onAccent = accent.onAccent,
            mutedFill = LightSurfaceVariant,
            mutedEdge = LightCardEdge
        )
        useAmoled -> TactileColors(
            isDark = true,
            isAmoled = true,
            background = AmoledBackground,
            cardBackground = AmoledCard,
            cardBorder = AmoledCardBorder,
            cardEdge = AmoledCardEdge,
            surfaceVariant = AmoledSurfaceVariant,
            onSurface = AmoledOnSurface,
            onSurfaceVariant = AmoledOnSurfaceVariant,
            accentFill = accent.fill,
            accentEdge = accent.edge,
            onAccent = accent.onAccent,
            mutedFill = AmoledSurfaceVariant,
            mutedEdge = AmoledCardEdge
        )
        else -> TactileColors(
            isDark = true,
            isAmoled = false,
            background = SlateDarkBackground,
            cardBackground = SlateDarkCard,
            cardBorder = SlateDarkCardBorder,
            cardEdge = SlateDarkCardEdge,
            surfaceVariant = SlateDarkSurfaceVariant,
            onSurface = SlateDarkOnSurface,
            onSurfaceVariant = SlateDarkOnSurfaceVariant,
            accentFill = accent.fill,
            accentEdge = accent.edge,
            onAccent = accent.onAccent,
            mutedFill = SlateDarkSurfaceVariant,
            mutedEdge = SlateDarkCardEdge
        )
    }
}

private fun buildMaterialScheme(
    tactile: TactileColors,
    accent: AccentColors
): ColorScheme {
    return if (!tactile.isDark) {
        lightColorScheme(
            primary = accent.fill,
            onPrimary = accent.onAccent,
            primaryContainer = accent.containerLight,
            onPrimaryContainer = accent.onContainerLight,
            secondary = accent.edge,
            onSecondary = Color.White,
            secondaryContainer = tactile.surfaceVariant,
            onSecondaryContainer = tactile.onSurface,
            tertiary = accent.fill,
            onTertiary = accent.onAccent,
            tertiaryContainer = accent.containerLight,
            onTertiaryContainer = accent.onContainerLight,
            background = tactile.background,
            onBackground = tactile.onSurface,
            surface = tactile.cardBackground,
            onSurface = tactile.onSurface,
            surfaceVariant = tactile.surfaceVariant,
            onSurfaceVariant = tactile.onSurfaceVariant,
            outline = tactile.cardBorder,
            outlineVariant = tactile.cardEdge,
            error = SoftWarningNeutral,
            onError = Color.White,
            errorContainer = SoftWarningContainerLight,
            onErrorContainer = tactile.onSurface
        )
    } else {
        darkColorScheme(
            primary = accent.fill,
            onPrimary = accent.onAccent,
            primaryContainer = accent.containerDark,
            onPrimaryContainer = accent.onContainerDark,
            secondary = accent.edge,
            onSecondary = Color.White,
            secondaryContainer = tactile.surfaceVariant,
            onSecondaryContainer = tactile.onSurface,
            tertiary = accent.fill,
            onTertiary = accent.onAccent,
            tertiaryContainer = accent.containerDark,
            onTertiaryContainer = accent.onContainerDark,
            background = tactile.background,
            onBackground = tactile.onSurface,
            surface = tactile.cardBackground,
            onSurface = tactile.onSurface,
            surfaceVariant = tactile.surfaceVariant,
            onSurfaceVariant = tactile.onSurfaceVariant,
            outline = tactile.cardBorder,
            outlineVariant = tactile.cardEdge,
            error = SoftWarningNeutral,
            onError = Color.White,
            errorContainer = SoftWarningContainerDark,
            onErrorContainer = tactile.onSurface
        )
    }
}

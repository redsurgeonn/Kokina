package com.kisisel.maruzkalma.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import com.kisisel.maruzkalma.domain.model.AccentPalette
import com.kisisel.maruzkalma.domain.model.ThemeMode

@Composable
fun MaruzKalmaTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    accentPalette: AccentPalette = AccentPalette.SAGE,
    content: @Composable () -> Unit
) {
    val systemDark = isSystemInDarkTheme()
    val useDark = when (themeMode) {
        ThemeMode.SYSTEM -> systemDark
        ThemeMode.DARK, ThemeMode.AMOLED -> true
        ThemeMode.LIGHT -> false
    }
    val useAmoled = themeMode == ThemeMode.AMOLED
    val tokens = accentTokensFor(accentPalette)

    val colorScheme = buildColorScheme(
        useDark = useDark,
        useAmoled = useAmoled,
        tokens = tokens
    )

    MaterialTheme(
        colorScheme = colorScheme,
        typography = CalmTypography,
        content = content
    )
}

private fun accentTokensFor(palette: AccentPalette): AccentTokens = when (palette) {
    AccentPalette.SAGE -> SageTokens
    AccentPalette.OCEAN -> OceanTokens
    AccentPalette.LAVENDER -> LavenderTokens
    AccentPalette.AMBER -> AmberTokens
    AccentPalette.MONOCHROME -> MonochromeTokens
}

private fun buildColorScheme(
    useDark: Boolean,
    useAmoled: Boolean,
    tokens: AccentTokens
): ColorScheme {
    if (!useDark) {
        return lightColorScheme(
            primary = tokens.lightPrimary,
            onPrimary = tokens.lightOnPrimary,
            primaryContainer = tokens.lightPrimaryContainer,
            onPrimaryContainer = tokens.lightOnPrimaryContainer,
            secondary = tokens.lightSecondary,
            onSecondary = tokens.lightOnSecondary,
            secondaryContainer = tokens.lightSecondaryContainer,
            onSecondaryContainer = tokens.lightOnSecondaryContainer,
            tertiary = tokens.lightSecondary,
            onTertiary = tokens.lightOnSecondary,
            tertiaryContainer = tokens.lightSecondaryContainer,
            onTertiaryContainer = tokens.lightOnSecondaryContainer,
            background = CalmBackground,
            onBackground = CalmOnBackground,
            surface = CalmSurface,
            onSurface = CalmOnBackground,
            surfaceVariant = CalmSurfaceVariant,
            onSurfaceVariant = CalmOnSurfaceVariant,
            outline = CalmOutline,
            outlineVariant = CalmOutlineVariant,
            error = SoftWarningNeutral,
            onError = tokens.lightOnPrimary,
            errorContainer = SoftWarningContainer,
            onErrorContainer = CalmOnBackground
        )
    }

    val background = if (useAmoled) AmoledBackground else DarkBackground
    val surface = if (useAmoled) AmoledSurface else DarkSurface
    val surfaceVariant = if (useAmoled) AmoledSurfaceVariant else DarkSurfaceVariant
    val onSurface = if (useAmoled) AmoledOnSurface else DarkOnSurface
    val onSurfaceVariant = if (useAmoled) AmoledOnSurfaceVariant else DarkOnSurfaceVariant
    val outline = if (useAmoled) AmoledOutline else DarkOutline
    val outlineVariant = if (useAmoled) AmoledOutlineVariant else DarkOutlineVariant

    return darkColorScheme(
        primary = tokens.darkPrimary,
        onPrimary = tokens.darkOnPrimary,
        primaryContainer = tokens.darkPrimaryContainer,
        onPrimaryContainer = tokens.darkOnPrimaryContainer,
        secondary = tokens.darkPrimary,
        onSecondary = tokens.darkOnPrimary,
        secondaryContainer = tokens.darkSecondaryContainer,
        onSecondaryContainer = tokens.darkOnSecondaryContainer,
        tertiary = tokens.darkPrimary,
        onTertiary = tokens.darkOnPrimary,
        tertiaryContainer = tokens.darkSecondaryContainer,
        onTertiaryContainer = tokens.darkOnSecondaryContainer,
        background = background,
        onBackground = onSurface,
        surface = surface,
        onSurface = onSurface,
        surfaceVariant = surfaceVariant,
        onSurfaceVariant = onSurfaceVariant,
        outline = outline,
        outlineVariant = outlineVariant,
        error = DarkWarningNeutral,
        onError = tokens.darkOnPrimary,
        errorContainer = DarkWarningContainer,
        onErrorContainer = onSurface
    )
}

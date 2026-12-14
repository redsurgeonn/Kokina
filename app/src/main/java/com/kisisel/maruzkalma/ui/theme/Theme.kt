package com.kisisel.maruzkalma.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import com.kisisel.maruzkalma.domain.model.ThemeMode

@Immutable
data class DoableSemanticColors(
    val tasksFill: Color,
    val tasksEdge: Color,
    val onTasks: Color,
    val routinesFill: Color,
    val routinesEdge: Color,
    val onRoutines: Color,
    val amberFill: Color,
    val amberEdge: Color,
    val onAmber: Color,
    val friendsFill: Color,
    val friendsEdge: Color,
    val onFriends: Color,
    val offDay: Color,
    val offDayEdge: Color,
    val onOffDay: Color
)

@Immutable
data class TactileColors(
    val isDark: Boolean,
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

val LocalSemanticColors = staticCompositionLocalOf {
    DoableSemanticColors(
        tasksFill = TasksBlueDarkFill,
        tasksEdge = TasksBlueDarkEdge,
        onTasks = TasksBlueDarkOn,
        routinesFill = RoutinesEmeraldDarkFill,
        routinesEdge = RoutinesEmeraldDarkEdge,
        onRoutines = RoutinesEmeraldDarkOn,
        amberFill = AmberDarkFill,
        amberEdge = AmberDarkEdge,
        onAmber = AmberDarkOn,
        friendsFill = FriendsCoralDarkFill,
        friendsEdge = FriendsCoralDarkEdge,
        onFriends = FriendsCoralDarkOn,
        offDay = OffDayPurpleDarkFill,
        offDayEdge = OffDayPurpleDarkEdge,
        onOffDay = OffDayPurpleDarkOn
    )
}

val LocalTactileColors = staticCompositionLocalOf {
    TactileColors(
        isDark = true,
        background = DarkBackground,
        cardBackground = DarkCard,
        cardBorder = DarkCardBorder,
        cardEdge = DarkCardEdge,
        surfaceVariant = DarkSurfaceVariant,
        onSurface = DarkOnSurface,
        onSurfaceVariant = DarkOnSurfaceVariant,
        accentFill = TasksBlueDarkFill,
        accentEdge = TasksBlueDarkEdge,
        onAccent = TasksBlueDarkOn,
        mutedFill = DarkSurfaceVariant,
        mutedEdge = DarkCardEdge
    )
}

@Composable
fun MaruzKalmaTheme(
    themeMode: ThemeMode = ThemeMode.DARK,
    content: @Composable () -> Unit
) {
    val useDark = themeMode == ThemeMode.DARK

    val semantic = if (useDark) {
        DoableSemanticColors(
            tasksFill = TasksBlueDarkFill,
            tasksEdge = TasksBlueDarkEdge,
            onTasks = TasksBlueDarkOn,
            routinesFill = RoutinesEmeraldDarkFill,
            routinesEdge = RoutinesEmeraldDarkEdge,
            onRoutines = RoutinesEmeraldDarkOn,
            amberFill = AmberDarkFill,
            amberEdge = AmberDarkEdge,
            onAmber = AmberDarkOn,
            friendsFill = FriendsCoralDarkFill,
            friendsEdge = FriendsCoralDarkEdge,
            onFriends = FriendsCoralDarkOn,
            offDay = OffDayPurpleDarkFill,
            offDayEdge = OffDayPurpleDarkEdge,
            onOffDay = OffDayPurpleDarkOn
        )
    } else {
        DoableSemanticColors(
            tasksFill = TasksBlueLightFill,
            tasksEdge = TasksBlueLightEdge,
            onTasks = TasksBlueLightOn,
            routinesFill = RoutinesEmeraldLightFill,
            routinesEdge = RoutinesEmeraldLightEdge,
            onRoutines = RoutinesEmeraldLightOn,
            amberFill = AmberLightFill,
            amberEdge = AmberLightEdge,
            onAmber = AmberLightOn,
            friendsFill = FriendsCoralLightFill,
            friendsEdge = FriendsCoralLightEdge,
            onFriends = FriendsCoralLightOn,
            offDay = OffDayPurpleLightFill,
            offDayEdge = OffDayPurpleLightEdge,
            onOffDay = OffDayPurpleLightOn
        )
    }

    val tactile = if (useDark) {
        TactileColors(
            isDark = true,
            background = DarkBackground,
            cardBackground = DarkCard,
            cardBorder = DarkCardBorder,
            cardEdge = DarkCardEdge,
            surfaceVariant = DarkSurfaceVariant,
            onSurface = DarkOnSurface,
            onSurfaceVariant = DarkOnSurfaceVariant,
            accentFill = semantic.tasksFill,
            accentEdge = semantic.tasksEdge,
            onAccent = semantic.onTasks,
            mutedFill = DarkSurfaceVariant,
            mutedEdge = DarkCardEdge
        )
    } else {
        TactileColors(
            isDark = false,
            background = LightBackground,
            cardBackground = LightCard,
            cardBorder = LightCardBorder,
            cardEdge = LightCardEdge,
            surfaceVariant = LightSurfaceVariant,
            onSurface = LightOnSurface,
            onSurfaceVariant = LightOnSurfaceVariant,
            accentFill = semantic.tasksFill,
            accentEdge = semantic.tasksEdge,
            onAccent = semantic.onTasks,
            mutedFill = LightSurfaceVariant,
            mutedEdge = LightCardEdge
        )
    }

    val materialScheme = buildMaterialScheme(tactile = tactile, semantic = semantic)

    CompositionLocalProvider(
        LocalTactileColors provides tactile,
        LocalSemanticColors provides semantic
    ) {
        MaterialTheme(
            colorScheme = materialScheme,
            typography = CalmTypography,
            content = content
        )
    }
}

private fun buildMaterialScheme(
    tactile: TactileColors,
    semantic: DoableSemanticColors
): ColorScheme {
    return if (!tactile.isDark) {
        lightColorScheme(
            primary = semantic.tasksFill,
            onPrimary = semantic.onTasks,
            primaryContainer = Color(0xFFD6EEFC),
            onPrimaryContainer = Color(0xFF0A304A),
            secondary = semantic.routinesFill,
            onSecondary = semantic.onRoutines,
            secondaryContainer = tactile.surfaceVariant,
            onSecondaryContainer = tactile.onSurface,
            tertiary = semantic.amberFill,
            onTertiary = semantic.onAmber,
            tertiaryContainer = Color(0xFFFCE9C8),
            onTertiaryContainer = Color(0xFF422802),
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
            primary = semantic.tasksFill,
            onPrimary = semantic.onTasks,
            primaryContainer = Color(0xFF102E42),
            onPrimaryContainer = Color(0xFFBAE2FC),
            secondary = semantic.routinesFill,
            onSecondary = semantic.onRoutines,
            secondaryContainer = tactile.surfaceVariant,
            onSecondaryContainer = tactile.onSurface,
            tertiary = semantic.amberFill,
            onTertiary = semantic.onAmber,
            tertiaryContainer = Color(0xFF382707),
            onTertiaryContainer = Color(0xFFFCD99B),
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

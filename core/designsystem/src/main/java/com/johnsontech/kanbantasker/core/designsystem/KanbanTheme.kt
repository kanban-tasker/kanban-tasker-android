@file:Suppress("FunctionNaming")

package com.johnsontech.kanbantasker.core.designsystem

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

private val LightColors =
    lightColorScheme(
        primary = Color(0xFF0C66E4),
        onPrimary = Color.White,
        primaryContainer = Color(0xFFDCE8FF),
        onPrimaryContainer = Color(0xFF001A41),
        inversePrimary = Color(0xFFAEC6FF),
        secondary = Color(0xFF006B5F),
        onSecondary = Color.White,
        secondaryContainer = Color(0xFF9EF2E2),
        onSecondaryContainer = Color(0xFF00201C),
        tertiary = Color(0xFF735471),
        onTertiary = Color.White,
        tertiaryContainer = Color(0xFFFED7F9),
        onTertiaryContainer = Color(0xFF2A122B),
        background = Color(0xFFF9F9FF),
        onBackground = Color(0xFF191C20),
        surface = Color(0xFFF9F9FF),
        onSurface = Color(0xFF191C20),
        surfaceVariant = Color(0xFFE1E2EC),
        onSurfaceVariant = Color(0xFF44474F),
        surfaceTint = Color(0xFF0C66E4),
        inverseSurface = Color(0xFF2E3036),
        inverseOnSurface = Color(0xFFF0F0F7),
        error = Color(0xFFBA1A1A),
        onError = Color.White,
        errorContainer = Color(0xFFFFDAD6),
        onErrorContainer = Color(0xFF410002),
        outline = Color(0xFF74777F),
        outlineVariant = Color(0xFFC4C6D0),
        scrim = Color.Black,
        surfaceBright = Color(0xFFF9F9FF),
        surfaceDim = Color(0xFFD9D9E0),
        surfaceContainerLowest = Color.White,
        surfaceContainerLow = Color(0xFFF3F3FA),
        surfaceContainer = Color(0xFFF0F1F8),
        surfaceContainerHigh = Color(0xFFE8E8EF),
        surfaceContainerHighest = Color(0xFFE2E2E9),
    )

private val DarkColors =
    darkColorScheme(
        primary = Color(0xFFAEC6FF),
        onPrimary = Color(0xFF002E69),
        primaryContainer = Color(0xFF004493),
        onPrimaryContainer = Color(0xFFD9E4FF),
        inversePrimary = Color(0xFF0C66E4),
        secondary = Color(0xFF80D5C6),
        onSecondary = Color(0xFF00372F),
        secondaryContainer = Color(0xFF005047),
        onSecondaryContainer = Color(0xFF9EF2E2),
        tertiary = Color(0xFFE2BBDD),
        onTertiary = Color(0xFF412A40),
        tertiaryContainer = Color(0xFF5A4058),
        onTertiaryContainer = Color(0xFFFED7F9),
        background = Color(0xFF101318),
        onBackground = Color(0xFFE1E2E8),
        surface = Color(0xFF101318),
        onSurface = Color(0xFFE1E2E8),
        surfaceVariant = Color(0xFF44474F),
        onSurfaceVariant = Color(0xFFC4C6D0),
        surfaceTint = Color(0xFFAEC6FF),
        inverseSurface = Color(0xFFE1E2E8),
        inverseOnSurface = Color(0xFF2E3036),
        error = Color(0xFFFFB4AB),
        onError = Color(0xFF690005),
        errorContainer = Color(0xFF93000A),
        onErrorContainer = Color(0xFFFFDAD6),
        outline = Color(0xFF8E9099),
        outlineVariant = Color(0xFF44474F),
        scrim = Color.Black,
        surfaceBright = Color(0xFF36393E),
        surfaceDim = Color(0xFF101318),
        surfaceContainerLowest = Color(0xFF0B0E13),
        surfaceContainerLow = Color(0xFF191C20),
        surfaceContainer = Color(0xFF1D2025),
        surfaceContainerHigh = Color(0xFF272A2F),
        surfaceContainerHighest = Color(0xFF32353A),
    )

/** Material disabled roles are derived from the active semantic scheme. */
val androidx.compose.material3.ColorScheme.disabledContent: Color
    get() = onSurface.copy(alpha = 0.38f)

val androidx.compose.material3.ColorScheme.disabledContainer: Color
    get() = onSurface.copy(alpha = 0.12f)

@Composable
fun KanbanTaskerTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val colors =
        when {
            dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && darkTheme -> dynamicDarkColorScheme(context)
            dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> dynamicLightColorScheme(context)
            darkTheme -> DarkColors
            else -> LightColors
        }
    MaterialTheme(colorScheme = colors, typography = KanbanTypography, content = content)
}

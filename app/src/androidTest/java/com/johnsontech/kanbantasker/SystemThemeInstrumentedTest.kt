package com.johnsontech.kanbantasker

import android.os.Build
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.junit4.createComposeRule
import com.johnsontech.kanbantasker.core.designsystem.KanbanTaskerTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test

class SystemThemeInstrumentedTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun fallbackLightThemeMatchesTheLightWindowBackground() {
        var background = Color.Unspecified
        compose.setContent {
            KanbanTaskerTheme(darkTheme = false, dynamicColor = false) {
                background = MaterialTheme.colorScheme.background
            }
        }

        compose.waitForIdle()
        assertEquals(Color(0xFFF9F9FF), background)
    }

    @Test
    fun fallbackDarkThemeMatchesTheDarkWindowBackground() {
        var background = Color.Unspecified
        compose.setContent {
            KanbanTaskerTheme(darkTheme = true, dynamicColor = false) {
                background = MaterialTheme.colorScheme.background
            }
        }

        compose.waitForIdle()
        assertEquals(Color(0xFF101318), background)
    }

    @Test
    fun fallbackThemesExposeDistinctSemanticCardAndOutlineRoles() {
        var lightBackground = Color.Unspecified
        var lightCard = Color.Unspecified
        var lightOutline = Color.Unspecified
        compose.setContent {
            KanbanTaskerTheme(darkTheme = false, dynamicColor = false) {
                lightBackground = MaterialTheme.colorScheme.background
                lightCard = MaterialTheme.colorScheme.surfaceContainerLow
                lightOutline = MaterialTheme.colorScheme.outlineVariant
            }
        }

        compose.waitForIdle()
        assertNotEquals(lightBackground, lightCard)
        assertNotEquals(lightCard, lightOutline)
    }

    @Test
    fun dynamicLightThemeUsesTheRuntimeMaterialYouPalette() {
        assumeTrue(Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
        var expected: ThemeSnapshot? = null
        var actual: ThemeSnapshot? = null

        compose.setContent {
            val context = LocalContext.current
            expected = dynamicLightColorScheme(context).snapshot()
            KanbanTaskerTheme(darkTheme = false, dynamicColor = true) {
                actual = MaterialTheme.colorScheme.snapshot()
            }
        }

        compose.waitForIdle()
        assertEquals(expected, actual)
    }

    @Test
    fun dynamicDarkThemeUsesTheRuntimeMaterialYouPalette() {
        assumeTrue(Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
        var expected: ThemeSnapshot? = null
        var actual: ThemeSnapshot? = null

        compose.setContent {
            val context = LocalContext.current
            expected = dynamicDarkColorScheme(context).snapshot()
            KanbanTaskerTheme(darkTheme = true, dynamicColor = true) {
                actual = MaterialTheme.colorScheme.snapshot()
            }
        }

        compose.waitForIdle()
        assertEquals(expected, actual)
    }

    @Test
    fun disablingDynamicColorKeepsTheFixedPaletteAcrossApiLevels() {
        var light: ThemeSnapshot? = null
        var dark: ThemeSnapshot? = null

        compose.setContent {
            KanbanTaskerTheme(darkTheme = false, dynamicColor = false) {
                light = MaterialTheme.colorScheme.snapshot()
            }
            KanbanTaskerTheme(darkTheme = true, dynamicColor = false) {
                dark = MaterialTheme.colorScheme.snapshot()
            }
        }
        compose.waitForIdle()

        assertEquals(
            ThemeSnapshot(
                primary = Color(0xFF0C66E4),
                background = Color(0xFFF9F9FF),
                card = Color(0xFFF3F3FA),
                outline = Color(0xFFC4C6D0),
                errorContainer = Color(0xFFFFDAD6),
            ),
            light,
        )
        assertEquals(
            ThemeSnapshot(
                primary = Color(0xFFAEC6FF),
                background = Color(0xFF101318),
                card = Color(0xFF191C20),
                outline = Color(0xFF44474F),
                errorContainer = Color(0xFF93000A),
            ),
            dark,
        )
    }

    private fun androidx.compose.material3.ColorScheme.snapshot() =
        ThemeSnapshot(
            primary = primary,
            background = background,
            card = surfaceContainerLow,
            outline = outlineVariant,
            errorContainer = errorContainer,
        )

    private data class ThemeSnapshot(
        val primary: Color,
        val background: Color,
        val card: Color,
        val outline: Color,
        val errorContainer: Color,
    )
}

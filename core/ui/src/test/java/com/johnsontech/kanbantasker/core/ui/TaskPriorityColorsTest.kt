package com.johnsontech.kanbantasker.core.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TaskPriorityColorsTest {
    @Test
    fun `high priority uses the same visible red rail in light and dark themes`() {
        assertEquals(Color(0xFFEF4444), HIGH_LIGHT.rail)
        assertEquals(Color(0xFFEF4444), HIGH_DARK.rail)
    }

    @Test
    fun `semantic priority badges meet normal text contrast in light and dark themes`() {
        listOf(
            CRITICAL_LIGHT,
            CRITICAL_DARK,
            HIGH_LIGHT,
            HIGH_DARK,
            MEDIUM_LIGHT,
            MEDIUM_DARK,
            LOW_LIGHT,
            LOW_DARK,
        ).forEach { colors ->
            assertTrue(contrast(colors.badgeContainer, colors.badgeContent) >= MINIMUM_TEXT_CONTRAST)
        }
    }

    @Test
    fun `critical remains visually distinct from high in both themes`() {
        assertTrue(CRITICAL_LIGHT.rail != HIGH_LIGHT.rail)
        assertTrue(CRITICAL_DARK.rail != HIGH_DARK.rail)
    }

    private fun contrast(
        first: Color,
        second: Color,
    ): Float {
        val lighter = maxOf(first.luminance(), second.luminance())
        val darker = minOf(first.luminance(), second.luminance())
        return (lighter + LUMINANCE_OFFSET) / (darker + LUMINANCE_OFFSET)
    }

    private companion object {
        const val MINIMUM_TEXT_CONTRAST = 4.5f
        const val LUMINANCE_OFFSET = 0.05f
    }
}

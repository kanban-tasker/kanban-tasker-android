package com.johnsontech.kanbantasker.core.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import com.johnsontech.kanbantasker.core.model.Priority

internal data class TaskPriorityColors(
    val rail: Color,
    val badgeContainer: Color,
    val badgeContent: Color,
)

/** Stable semantic priority colors; wallpaper-derived colors must not change task urgency. */
@Composable
internal fun taskPriorityColors(priority: Priority): TaskPriorityColors {
    val scheme = MaterialTheme.colorScheme
    if (priority == Priority.NONE) {
        return TaskPriorityColors(scheme.outline, scheme.surfaceVariant, scheme.onSurfaceVariant)
    }
    val darkTheme = scheme.background.luminance() < DARK_BACKGROUND_THRESHOLD
    val colors = PRIORITY_COLOR_PAIRS.getValue(priority)
    return if (darkTheme) colors.dark else colors.light
}

private data class TaskPriorityColorPair(
    val light: TaskPriorityColors,
    val dark: TaskPriorityColors,
)

internal val CRITICAL_LIGHT = TaskPriorityColors(Color(0xFFBE123C), Color(0xFFFFE4E6), Color(0xFF881337))
internal val CRITICAL_DARK = TaskPriorityColors(Color(0xFFFB7185), Color(0xFF881337), Color(0xFFFFE4E6))
internal val HIGH_LIGHT = TaskPriorityColors(Color(0xFFEF4444), Color(0xFFFEE2E2), Color(0xFF991B1B))
internal val HIGH_DARK = TaskPriorityColors(Color(0xFFEF4444), Color(0xFF7F1D1D), Color(0xFFFEE2E2))
internal val MEDIUM_LIGHT = TaskPriorityColors(Color(0xFFF59E0B), Color(0xFFFEF3C7), Color(0xFF92400E))
internal val MEDIUM_DARK = TaskPriorityColors(Color(0xFFF59E0B), Color(0xFF78350F), Color(0xFFFEF3C7))
internal val LOW_LIGHT = TaskPriorityColors(Color(0xFF22C55E), Color(0xFFDCFCE7), Color(0xFF166534))
internal val LOW_DARK = TaskPriorityColors(Color(0xFF22C55E), Color(0xFF14532D), Color(0xFFDCFCE7))

private val PRIORITY_COLOR_PAIRS =
    mapOf(
        Priority.CRITICAL to TaskPriorityColorPair(CRITICAL_LIGHT, CRITICAL_DARK),
        Priority.HIGH to TaskPriorityColorPair(HIGH_LIGHT, HIGH_DARK),
        Priority.MEDIUM to TaskPriorityColorPair(MEDIUM_LIGHT, MEDIUM_DARK),
        Priority.LOW to TaskPriorityColorPair(LOW_LIGHT, LOW_DARK),
    )

private const val DARK_BACKGROUND_THRESHOLD = 0.5f

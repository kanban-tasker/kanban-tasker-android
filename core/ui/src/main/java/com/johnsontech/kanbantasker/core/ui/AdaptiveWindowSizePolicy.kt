package com.johnsontech.kanbantasker.core.ui

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** The app's three supported width classes, aligned with Material adaptive breakpoints. */
enum class AdaptiveWindowWidthClass {
    COMPACT,
    MEDIUM,
    EXPANDED,
}

/**
 * Pure width classifier shared by adaptive screens.
 *
 * Width, rather than device type or orientation, is authoritative because split-screen and
 * foldable posture can change the space available to a screen while the app is running.
 */
object AdaptiveWindowSizePolicy {
    private val mediumMinimumWidth = 600.dp
    private val expandedMinimumWidth = 840.dp

    fun widthClass(availableWidth: Dp): AdaptiveWindowWidthClass =
        when {
            availableWidth < mediumMinimumWidth -> AdaptiveWindowWidthClass.COMPACT
            availableWidth < expandedMinimumWidth -> AdaptiveWindowWidthClass.MEDIUM
            else -> AdaptiveWindowWidthClass.EXPANDED
        }
}

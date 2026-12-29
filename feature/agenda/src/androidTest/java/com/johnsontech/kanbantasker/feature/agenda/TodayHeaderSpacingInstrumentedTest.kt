package com.johnsontech.kanbantasker.feature.agenda

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.johnsontech.kanbantasker.core.designsystem.KanbanTaskerTheme
import com.johnsontech.kanbantasker.core.model.TodayAgenda
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class TodayHeaderSpacingInstrumentedTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun emptyDashboardKeepsHeaderGapAndRefreshAction() = verifyHeaderGap(1f)

    @Test
    fun largeTextKeepsHeaderGapAndRefreshAction() = verifyHeaderGap(1.5f)

    private fun verifyHeaderGap(fontScale: Float) {
        var refreshes = 0
        compose.setContent {
            val density = LocalDensity.current.density
            CompositionLocalProvider(LocalDensity provides Density(density, fontScale)) {
                KanbanTaskerTheme(dynamicColor = false) {
                    TodayScreen(
                        state = TodayUiState(agenda = TodayAgenda(), loading = false),
                        onRefresh = { refreshes += 1 },
                        onToggleScope = {},
                        onOpenTask = {},
                        onOpenLists = {},
                    )
                }
            }
        }

        val header = compose.onNodeWithTag("today-header").fetchSemanticsNode().boundsInRoot
        val heading =
            compose
                .onNodeWithText("Your day at a glance")
                .assertIsDisplayed()
                .fetchSemanticsNode()
                .boundsInRoot
        assertEquals(with(compose.density) { 8.dp.toPx() }, heading.top - header.bottom, 1f)
        compose.onNodeWithContentDescription("Refresh Today").performClick()
        compose.runOnIdle { assertEquals(1, refreshes) }
    }
}

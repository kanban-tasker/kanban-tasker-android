package com.johnsontech.kanbantasker

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.johnsontech.kanbantasker.announcements.GlobalAnnouncementActions
import com.johnsontech.kanbantasker.announcements.GlobalAnnouncementHost
import com.johnsontech.kanbantasker.announcements.GlobalAnnouncementState
import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.designsystem.KanbanTaskerTheme
import com.johnsontech.kanbantasker.core.model.AppAnnouncement
import com.johnsontech.kanbantasker.core.model.InstantValue
import com.johnsontech.kanbantasker.core.model.TodayAgenda
import com.johnsontech.kanbantasker.core.ui.RecoveryActionLabel
import com.johnsontech.kanbantasker.feature.agenda.CalendarActions
import com.johnsontech.kanbantasker.feature.agenda.CalendarScreen
import com.johnsontech.kanbantasker.feature.agenda.CalendarUiState
import com.johnsontech.kanbantasker.feature.agenda.TodayScreen
import com.johnsontech.kanbantasker.feature.agenda.TodayUiState
import com.johnsontech.kanbantasker.feature.shell.AdaptiveShell
import com.johnsontech.kanbantasker.feature.shell.TopLevelDestination
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.time.Instant

class AnnouncementLayoutInstrumentedTest {
    @get:Rule val compose = createComposeRule()
    private val notice =
        AppAnnouncement(
            id = 1,
            title = "Kanban Tasker is now on Android",
            body = "Sign in with the same account to open your boards on Android.",
            severity = "info",
            placement = "banner",
            audience = "all",
            startsAt = InstantValue(Instant.EPOCH),
        )
    private val state = mutableStateOf(GlobalAnnouncementState())
    private val today = mutableStateOf(TodayUiState(agenda = TodayAgenda(), loading = false))
    private var refreshes = 0

    @Test
    fun publishedNoticeFloatsBelowTodayWithoutMovingThePage() {
        showToday()
        val header = compose.onNodeWithTag("today-header")
        val overview = compose.onNodeWithText("Your day at a glance")
        val originalHeader = header.fetchSemanticsNode().boundsInRoot
        val originalOverview = overview.fetchSemanticsNode().boundsInRoot
        compose.runOnIdle { state.value = GlobalAnnouncementState(listOf(notice)) }
        val title = compose.onNodeWithText(notice.title).assertIsDisplayed()
        assertTrue(title.fetchSemanticsNode().boundsInRoot.top >= originalHeader.bottom)
        assertEquals(originalHeader, header.fetchSemanticsNode().boundsInRoot)
        assertEquals(originalOverview, overview.fetchSemanticsNode().boundsInRoot)
        capture("visible")
        compose.onNodeWithContentDescription("Refresh Today").performTouchInput { click() }
        compose.runOnIdle { assertEquals(1, refreshes) }
        compose.onNodeWithText("Details").performTouchInput { click() }
        compose.onNodeWithText("Close").assertIsDisplayed().performTouchInput { click() }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Dismiss announcement").performTouchInput { click() }
        title.assertDoesNotExist()
        assertEquals(originalHeader, header.fetchSemanticsNode().boundsInRoot)
        assertEquals(originalOverview, overview.fetchSemanticsNode().boundsInRoot)
        capture("dismissed")
    }

    @Test
    fun requiredNoticeKeepsItsDetailsAndCannotBeDismissed() {
        state.value = GlobalAnnouncementState(listOf(notice.copy(dismissible = false)))
        showToday()
        compose.onNodeWithContentDescription("Dismiss announcement").assertDoesNotExist()
        compose.onNodeWithText("Details").assertIsDisplayed().performTouchInput { click() }
        compose.onNodeWithText("Close").assertIsDisplayed().performTouchInput { click() }
        compose.onNodeWithText(notice.title).assertIsDisplayed()
    }

    @Test
    fun retryIsReachableDuringInitialFailureAndNoticeReturnsAfterRecovery() {
        today.value = TodayUiState(loading = false, error = AppError.Network("Offline"))
        state.value = GlobalAnnouncementState(listOf(notice))
        showToday()
        compose.onNodeWithText(notice.title).assertDoesNotExist()
        compose.onNodeWithText("Try again").assertIsDisplayed().performTouchInput { click() }
        compose.runOnIdle {
            assertEquals(1, refreshes)
            today.value = TodayUiState(agenda = TodayAgenda(), loading = false)
        }
        compose.onNodeWithText(notice.title).assertIsDisplayed()
    }

    @Test
    fun calendarRecoveryActionCanBeTappedWithAnActiveAnnouncement() {
        state.value = GlobalAnnouncementState(listOf(notice))
        compose.setContent {
            GlobalAnnouncementHost(state.value, announcementActions()) {
                CalendarScreen(
                    CalendarUiState(loading = false, error = "Offline"),
                    CalendarActions(selectDate = {}, moveMonth = {}, refresh = { refreshes++ }),
                    onOpenTask = {},
                    onOpenScheduler = {},
                )
            }
        }
        compose.onNodeWithText(notice.title).assertDoesNotExist()
        compose.onNodeWithText("Try again").assertIsDisplayed().performTouchInput { click() }
        compose.runOnIdle { assertEquals(1, refreshes) }
    }

    @Test
    fun scrollingRecoveryActionOutOfViewRestoresNotice() {
        state.value = GlobalAnnouncementState(listOf(notice))
        compose.setContent {
            GlobalAnnouncementHost(state.value, announcementActions()) {
                Column(Modifier.height(200.dp).verticalScroll(rememberScrollState())) {
                    RecoveryActionLabel("Refresh checklist")
                    Spacer(Modifier.height(400.dp))
                    Text("End of content")
                }
            }
        }
        compose.onNodeWithText(notice.title).assertDoesNotExist()
        compose.onNodeWithText("End of content").performScrollTo()
        compose.onNodeWithText(notice.title).assertIsDisplayed()
        compose.onNodeWithText("Refresh checklist").performScrollTo()
        compose.onNodeWithText(notice.title).assertDoesNotExist()
    }

    @Test
    fun detailsCanBeReachedWithLargeTextInAShortWindow() {
        state.value = GlobalAnnouncementState(listOf(notice))
        compose.setContent {
            val density = LocalDensity.current.density
            CompositionLocalProvider(LocalDensity provides Density(density, fontScale = 2f)) {
                Box(Modifier.height(220.dp)) {
                    GlobalAnnouncementHost(state.value, announcementActions()) { Text("Page content") }
                }
            }
        }
        compose
            .onNodeWithText("Details")
            .performScrollTo()
            .assertIsDisplayed()
            .performTouchInput { click() }
        compose.onNodeWithText("Close").assertIsDisplayed()
    }

    private fun announcementActions() =
        GlobalAnnouncementActions(
            dismiss = { state.value = GlobalAnnouncementState() },
            openUrl = {},
            retry = {},
            viewPlans = {},
            dismissError = {},
        )

    private fun showToday() {
        compose.setContent {
            KanbanTaskerTheme(darkTheme = true, dynamicColor = false) {
                GlobalAnnouncementHost(state.value, announcementActions()) {
                    AdaptiveShell(TopLevelDestination.TODAY, {}) {
                        TodayScreen(today.value, { refreshes++ }, {}, {}, {})
                    }
                }
            }
        }
    }

    private fun capture(name: String) {
        if (InstrumentationRegistry.getArguments().getString("captureAnnouncements") != "true") return
        val device = InstrumentationRegistry.getInstrumentation()
        val directory = requireNotNull(device.targetContext.getExternalFilesDir("announcement-layout"))
        val image = requireNotNull(device.uiAutomation.takeScreenshot())
        try {
            File(directory, "$name.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
        } finally {
            image.recycle()
        }
    }
}

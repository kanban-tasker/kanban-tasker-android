package com.johnsontech.kanbantasker

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.johnsontech.kanbantasker.feature.account.AccountNavigationActions
import com.johnsontech.kanbantasker.feature.account.AccountScreen
import com.johnsontech.kanbantasker.feature.account.MoreUiState
import com.johnsontech.kanbantasker.feature.agenda.CalendarActions
import com.johnsontech.kanbantasker.feature.agenda.CalendarScreen
import com.johnsontech.kanbantasker.feature.agenda.CalendarUiState
import com.johnsontech.kanbantasker.feature.agenda.SchedulerActions
import com.johnsontech.kanbantasker.feature.agenda.SchedulerFilters
import com.johnsontech.kanbantasker.feature.agenda.SchedulerMode
import com.johnsontech.kanbantasker.feature.agenda.SchedulerScreen
import com.johnsontech.kanbantasker.feature.agenda.SchedulerUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class SchedulerDestinationInstrumentedTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun calendarShortcutOpensASeparatePageAndBackReturnsToCalendar() {
        val scheduler = mutableStateOf(false)
        compose.setContent {
            MaterialTheme {
                Box(Modifier.width(360.dp)) {
                    if (scheduler.value) {
                        SchedulerScreen(
                            state = SchedulerUiState(mode = SchedulerMode.MONTH),
                            actions = schedulerActions(),
                            onOpenTask = {},
                            onCreateSlot = {},
                            onBack = { scheduler.value = false },
                        )
                    } else {
                        CalendarScreen(
                            calendarState = CalendarUiState(loading = false),
                            calendarActions = CalendarActions({}, {}, {}),
                            onOpenTask = {},
                            onOpenScheduler = { scheduler.value = true },
                        )
                    }
                }
            }
        }
        compose.onNodeWithText("Open Scheduler").assertIsDisplayed().performClick()
        compose.onNodeWithText("Scheduler").assertIsDisplayed()
        compose.onNodeWithText("Calendar").assertDoesNotExist()
        compose.onNodeWithContentDescription("Refresh scheduler").assertIsDisplayed()
        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithText("Open Scheduler").assertIsDisplayed()
    }

    @Test
    fun moreExposesSchedulerAtLargeTextOnANarrowPhone() {
        var opens = 0
        compose.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 2f)) {
                    Box(Modifier.width(360.dp)) {
                        AccountScreen(
                            state = MoreUiState(loading = false),
                            actions =
                                AccountNavigationActions(
                                    scheduler = { opens++ },
                                    workspaces = {},
                                    lists = {},
                                    ai = {},
                                    billing = {},
                                    settings = {},
                                    feedback = {},
                                    refresh = {},
                                    dismissError = {},
                                ),
                        )
                    }
                }
            }
        }
        compose
            .onNodeWithText("Scheduler")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        compose.runOnIdle { assertEquals(1, opens) }
    }

    @Test
    fun schedulerKeepsScopeFiltersAndTimelineReachableAtDoubleText() {
        val state = SchedulerUiState(mode = SchedulerMode.DAY)
        var filtersOpened = false
        var allWorkspaces = false
        compose.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 2f)) {
                    Box(Modifier.width(360.dp).height(640.dp)) {
                        SchedulerScreen(
                            state = state,
                            actions =
                                schedulerActions().copy(
                                    openFilters = { filtersOpened = true },
                                    setAllWorkspaces = { allWorkspaces = it },
                                ),
                            onOpenTask = {},
                            onCreateSlot = {},
                        )
                    }
                }
            }
        }
        compose.onNodeWithContentDescription("Workspace scope").assertIsDisplayed().performClick()
        compose.onNodeWithText("All workspaces").assertIsDisplayed().performClick()
        compose.onNodeWithContentDescription("Filter schedule").assertIsDisplayed().performClick()
        compose.onNodeWithTag("scheduler-day-heading-${state.selectedDate}").assertIsDisplayed()
        compose.onNodeWithTag("scheduler-slot-${state.selectedDate}-480").assertIsDisplayed()
        compose.runOnIdle {
            assertEquals(true, filtersOpened)
            assertEquals(true, allWorkspaces)
        }
    }

    @Test
    fun filterBesideRefreshShowsTheAppliedCountAndOpensTheSheet() {
        val state = mutableStateOf(SchedulerUiState(mode = SchedulerMode.DAY))
        compose.setContent {
            MaterialTheme {
                SchedulerScreen(
                    state = state.value,
                    actions =
                        schedulerActions().copy(
                            openFilters = { state.value = state.value.copy(filterSheetOpen = true) },
                            applyFilters = { state.value = state.value.copy(filters = state.value.draftFilters, filterSheetOpen = false) },
                        ),
                    onOpenTask = {},
                    onCreateSlot = {},
                )
            }
        }
        val button = compose.onNodeWithContentDescription("Filter schedule")
        val bounds = button.assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val refresh = compose.onNodeWithContentDescription("Refresh scheduler").fetchSemanticsNode().boundsInRoot
        assertTrue(bounds.right <= refresh.left)
        assertEquals(refresh.center.y, bounds.center.y, 1f)
        button.assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.StateDescription)).performClick()
        compose.onNodeWithText("Schedule filters").assertIsDisplayed()
        compose.runOnIdle { state.value = state.value.copy(draftFilters = SchedulerFilters(query = "review", includeArchived = true)) }
        compose.onNodeWithText("Done").performScrollTo().performClick()
        button.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "2 active filters"))
        compose.onNodeWithText("2", useUnmergedTree = true).assertIsDisplayed()
        compose.runOnIdle { state.value = state.value.copy(filters = SchedulerFilters()) }
        button.assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.StateDescription))
    }

    @Test
    fun rangeAndScopeSelectionsSurviveResizing() {
        val width = mutableStateOf(360.dp)
        val state = mutableStateOf(SchedulerUiState(mode = SchedulerMode.DAY))
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                Box(Modifier.width(width.value)) {
                    SchedulerScreen(
                        state = state.value,
                        actions =
                            schedulerActions().copy(
                                setMode = { state.value = state.value.copy(mode = it) },
                                setAllWorkspaces = { state.value = state.value.copy(allWorkspaces = it) },
                            ),
                        onOpenTask = {},
                        onCreateSlot = {},
                    )
                }
            }
        }
        val range = compose.onNodeWithContentDescription("Date range")
        val scope = compose.onNodeWithContentDescription("Workspace scope")
        range.performClick()
        compose.onNodeWithText("Work week").performClick()
        scope.performClick()
        compose.onNodeWithText("All workspaces").performClick()
        compose.runOnIdle { width.value = 840.dp }
        range.assertDoesNotExist()
        compose.onNodeWithText("Work week").assertIsSelected()
        compose.onNodeWithText("Month").performClick()
        compose.runOnIdle { width.value = 320.dp }
        range.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Month"))
        scope.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "All workspaces"))
    }

    private fun schedulerActions() =
        SchedulerActions(
            selectDate = {},
            setMode = {},
            movePeriod = {},
            setAllWorkspaces = {},
            openFilters = {},
            dismissFilters = {},
            updateQuery = {},
            selectBoard = {},
            selectColumn = {},
            selectTag = {},
            selectPriority = {},
            selectDisplayMode = {},
            setIncludeArchived = {},
            setExcludeCompleted = {},
            resetFilters = {},
            applyFilters = {},
            refresh = {},
        )
}

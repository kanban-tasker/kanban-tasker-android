package com.johnsontech.kanbantasker.feature.agenda

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import com.johnsontech.kanbantasker.core.model.AgendaDisplayPage
import com.johnsontech.kanbantasker.core.model.AgendaScope
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.CollectionPage
import com.johnsontech.kanbantasker.core.model.KanbanTask
import com.johnsontech.kanbantasker.core.model.TaskDisplayPreferences
import com.johnsontech.kanbantasker.core.model.TodayPageQuery
import com.johnsontech.kanbantasker.core.model.TodayPageRead
import com.johnsontech.kanbantasker.core.model.TodayPageSummary
import com.johnsontech.kanbantasker.core.model.TodayTaskPageSection
import com.johnsontech.kanbantasker.core.ui.LocalTaskDisplayPreferences
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import java.time.OffsetDateTime

class TodayWindowViewportInstrumentedTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun retainedTodayRowPreservesActualPixelOffsetAfterHeadEviction() {
        var rows by mutableStateOf(tasks(1..300))
        compose.setContent {
            MaterialTheme {
                TodayScreen(todayState(rows), onRefresh = {}, onToggleScope = {}, onOpenTask = {}, onOpenLists = {})
            }
        }
        compose.onNodeWithTag("today-task-list").performScrollToNode(hasTestTag("today-task-DUE_TODAY-250"))
        val before =
            compose
                .onNodeWithTag("today-task-DUE_TODAY-250")
                .fetchSemanticsNode()
                .boundsInRoot.top
        compose.runOnIdle { rows = tasks(101..400) }
        compose.waitForIdle()
        val after =
            compose
                .onNodeWithTag("today-task-DUE_TODAY-250")
                .fetchSemanticsNode()
                .boundsInRoot.top
        assertEquals(before, after, 1f)
        compose.onNodeWithTag("today-task-DUE_TODAY-250").assertIsDisplayed()
    }

    @Test
    fun switchingCardDetailKeepsTheSameTaskAndOpensItsEditor() {
        var preferences by mutableStateOf(TaskDisplayPreferences())
        var opened: Int? = null
        val row = tasks(7..7).single().copy(description = "Review the notes")
        val state = todayState(listOf(row))
        compose.setContent {
            CompositionLocalProvider(LocalTaskDisplayPreferences provides preferences) {
                MaterialTheme {
                    TodayScreen(state, onRefresh = {}, onToggleScope = {}, onOpenTask = { opened = it }, onOpenLists = {})
                }
            }
        }
        val list = compose.onNodeWithTag("today-task-list")
        val card = "today-task-DUE_TODAY-7"
        list.performScrollToNode(hasTestTag(card))
        compose.onNodeWithText("Task 7", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("Review the notes", useUnmergedTree = true).assertDoesNotExist()
        compose.runOnIdle { preferences = preferences.copy(detailedPages = setOf(AgendaDisplayPage.TODAY)) }
        list.performScrollToNode(hasTestTag(card))
        compose.onNodeWithText("Review the notes", useUnmergedTree = true).assertExists()
        compose.onNodeWithTag(card).performClick()
        compose.runOnIdle { assertEquals(7, opened) }
    }

    private fun todayState(rows: List<KanbanTask>): TodayUiState {
        val content =
            TodayPagedContent(
                TodayPageQuery(AgendaScope.CURRENT, 1, OffsetDateTime.parse("2026-03-08T00:00:00-05:00")),
                TodayPageRead.Paged(
                    TodayPageSummary(emptyList(), emptyList(), emptyList(), 1_000, 0, "v1"),
                    CollectionPage(rows, "next", "v1", 1_000),
                    CollectionPage(emptyList(), null, "v1", 0),
                ),
                windows = mapOf(TodayTaskPageSection.DUE to TodayWindowPosition(hasEarlier = rows.first().id > 1, hasMore = true)),
            )
        return TodayUiState(
            agenda = content.agenda,
            pagedContent = content,
            loading = false,
            selectedWorkspaceId = 1,
            todayOwner = CollectionOwner("fixture", 1, 1, 1),
            focus = TodayFocus.DUE_TODAY,
            expandedSections = setOf(TodaySectionKind.DUE_TODAY),
        )
    }

    private fun tasks(range: IntRange) = range.map { KanbanTask(it, boardId = 1, workspaceId = 1, title = "Task $it", category = "Open") }
}

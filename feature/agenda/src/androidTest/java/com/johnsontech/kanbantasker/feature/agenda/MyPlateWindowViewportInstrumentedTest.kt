package com.johnsontech.kanbantasker.feature.agenda

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import com.johnsontech.kanbantasker.core.model.AgendaGroupSummary
import com.johnsontech.kanbantasker.core.model.AgendaGrouping
import com.johnsontech.kanbantasker.core.model.AgendaScope
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.CollectionPage
import com.johnsontech.kanbantasker.core.model.GroupedAgendaQuery
import com.johnsontech.kanbantasker.core.model.GroupedAgendaSummary
import com.johnsontech.kanbantasker.core.model.KanbanTask
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.time.OffsetDateTime

class MyPlateWindowViewportInstrumentedTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun editorReturnRestoresRealTaskBeforeTopViewportCanOverwriteIt() {
        var state by mutableStateOf(windowState(1..300))
        var visible by mutableStateOf(true)
        compose.setContent {
            MaterialTheme {
                if (visible) {
                    MyPlateDashboard(
                        state,
                        actions().copy(rememberViewport = { viewport ->
                            state = state.copy(pagedContent = state.pagedContent?.withViewport(viewport))
                        }),
                    )
                }
            }
        }
        compose.onNodeWithTag("my-plate-task-list").performScrollToNode(hasText("Task 250"))
        val before =
            compose
                .onNodeWithText("Task 250")
                .fetchSemanticsNode()
                .boundsInRoot.top
        compose.runOnIdle { visible = false }
        compose.waitForIdle()
        compose.runOnIdle { visible = true }
        compose.waitForIdle()
        val after =
            compose
                .onNodeWithText("Task 250")
                .fetchSemanticsNode()
                .boundsInRoot.top
        assertEquals(before, after, 1f)
        compose.onNodeWithText("Task 250").assertIsDisplayed()
    }

    @Test
    fun retainedRowPreservesActualPixelOffsetAfterHeadEviction() {
        var state by mutableStateOf(windowState(1..300))
        compose.setContent {
            MaterialTheme { MyPlateDashboard(state, actions()) }
        }
        compose.onNodeWithTag("my-plate-task-list").performScrollToNode(hasText("Task 250"))
        val before =
            compose
                .onNodeWithText("Task 250")
                .fetchSemanticsNode()
                .boundsInRoot.top
        compose.runOnIdle { state = windowState(101..400) }
        compose.waitForIdle()
        val after =
            compose
                .onNodeWithText("Task 250")
                .fetchSemanticsNode()
                .boundsInRoot.top
        assertEquals(before, after, 1f)
        compose.onNodeWithText("Task 250").assertIsDisplayed()
    }

    @Test
    fun actualVisibleRowsAndPreviousActionUseRenderedRealIdentity() {
        var state by mutableStateOf(windowState(51..100))
        var viewport: MyPlateViewport? = null
        var request: MyPlateContinuation? = null
        compose.setContent {
            MaterialTheme {
                MyPlateDashboard(
                    state,
                    actions().copy(
                        rememberViewport = { viewport = it },
                        continueWindow = { request = it },
                    ),
                )
            }
        }
        compose.onNodeWithTag("my-plate-task-list").performScrollToNode(hasText("Task 51"))
        compose.runOnIdle {
            val position = requireNotNull(viewport?.tasks?.get("b:1"))
            assertEquals(51, position.first)
            assertTrue(position.visible.all { it in 51..100 })
        }
        compose.onNodeWithTag("my-plate-task-list").performScrollToNode(hasText("Previous tasks"))
        compose.onNodeWithText("Previous tasks").performClick()
        compose.runOnIdle {
            val previous = requireNotNull(request)
            assertTrue(previous.preceding)
            assertEquals("b:1", previous.groupKey)
            assertEquals("51", previous.first)
            assertEquals("100", previous.last)
            state = windowState(1..50)
        }
        compose.onNodeWithTag("my-plate-task-list").performScrollToNode(hasText("Task 1"))
        compose.onNodeWithText("Task 1").assertIsDisplayed()
    }

    private fun windowState(range: IntRange): MyPlateUiState {
        val rows = range.map { KanbanTask(it, boardId = 1, workspaceId = 1, title = "Task $it", category = "Open") }
        val query =
            GroupedAgendaQuery(
                scope = AgendaScope.CURRENT,
                workspaceId = 1,
                timeZoneId =
                    java.time.ZoneId
                        .systemDefault()
                        .id,
                asOf = OffsetDateTime.parse("2026-03-08T00:00:00-05:00").toInstant(),
                grouping = AgendaGrouping.BOARD,
                collectionVersion = "v1",
            )
        val content =
            MyPlatePagedContent(
                query = query,
                summary = GroupedAgendaSummary(1000, 1000, 1000, 0, 0, "v1"),
                groups = listOf(AgendaGroupSummary("b:1", "Board", 1000, 1, 1)),
                nextGroupCursor = null,
                totalGroupCount = 1,
                tasks = mapOf("b:1" to CollectionPage(rows, "next", "v1", 1000)),
                taskPositions = mapOf("b:1" to MyPlateWindowPosition(hasEarlier = range.first > 1, hasMore = true)),
            )
        return MyPlateUiState(
            grouping = MyPlateGrouping.BOARD,
            selectedWorkspaceId = 1,
            pagedContent = content,
            loading = false,
            myPlateOwner = CollectionOwner("fixture", 1, 1, 1),
            expandedGroups = setOf(MyPlateGroupIdentity(MyPlateGrouping.BOARD, "b:1")),
        )
    }

    private fun actions() =
        MyPlateActions(
            setQuery = {},
            setGrouping = {},
            toggleGroup = {},
            refresh = {},
            dismissError = {},
            workspace = MyPlateWorkspaceActions({}, {}, {}, {}, {}),
            filters = MyPlateFilterActions({}, {}, {}, {}, {}, {}, {}, {}, {}, {}),
            quickTask = AgendaQuickTaskActions({}, {}, {}, {}, {}, {}, {}),
            navigation = MyPlateNavigationActions({}, {}, {}, {}),
            viewPlans = {},
        )
}

package com.johnsontech.kanbantasker.feature.boards

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.unit.dp
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.BoardTaskPageRepository
import com.johnsontech.kanbantasker.core.model.BoardColumnSummary
import com.johnsontech.kanbantasker.core.model.BoardLayout
import com.johnsontech.kanbantasker.core.model.BoardTaskPageQuery
import com.johnsontech.kanbantasker.core.model.BoardTaskSummaryPage
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.CollectionPage
import com.johnsontech.kanbantasker.core.model.KanbanColumn
import com.johnsontech.kanbantasker.core.model.TaskDisplayPreferences
import com.johnsontech.kanbantasker.core.ui.LocalTaskDisplayPreferences
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class BoardReturnScrollTest {
    @get:Rule val compose = createComposeRule()
    private val owner = CollectionOwner("test", 1, 1, 1)
    private val requests = mutableListOf<Int>()
    private val layout = mutableStateOf(BoardLayout.LIST)

    @Test fun populatedListAndBoardReturnWithoutReloadOrHeightChange() {
        render()
        compose.waitUntil(5_000) { compose.onNodeWithContentDescription("Task 1-1.", substring = true).isDisplayed() }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Task 1-1.", substring = true).assertIsDisplayed()
        val original = compose.onNodeWithContentDescription("Task 1-1.", substring = true).fetchSemanticsNode().boundsInRoot
        compose.onNodeWithTag("board-list").performScrollToIndex(1)
        compose.onNodeWithTag("board-list").performScrollToIndex(4)
        compose.onNodeWithTag("board-list").performScrollToIndex(0)
        compose.onNodeWithContentDescription("Task 1-1.", substring = true).assertIsDisplayed()
        val returned = compose.onNodeWithContentDescription("Task 1-1.", substring = true).fetchSemanticsNode().boundsInRoot
        assertEquals(original.height, returned.height, 1f)
        assertEquals(original.top, returned.top, 1f)
        compose.runOnIdle {
            assertEquals(1, requests.count { it == 1 })
            layout.value = BoardLayout.BOARD
        }
        compose.onNodeWithTag("board-columns").performScrollToIndex(4)
        compose.onNodeWithTag("board-columns").performScrollToIndex(0)
        compose.onNodeWithContentDescription("Task 1-1.", substring = true).assertIsDisplayed()
        compose.runOnIdle { assertEquals(1, requests.count { it == 1 }) }
    }

    private fun render() {
        val base = BoardLayoutTestFixture.state()
        val columns = (1..6).map { BoardColumnSummary(KanbanColumn(it, 9, "Column $it", it), if (it <= 2) 120 else 0, "Column $it") }
        compose.setContent {
            val scope = rememberCoroutineScope()
            val windows = remember { BoardTaskWindows(Source(), scope) }
            DisposableEffect(windows) { onDispose { windows.dispose() } }
            val tasks = windows.state.collectAsState().value
            val actions =
                BoardLayoutTestFixture.actions(mutableListOf()).copy(
                    reads = BoardReadActions(visible = { ids, _ -> windows.activate(BoardTaskWindowSelection(owner, 1, 9), ids) }),
                )
            MaterialTheme {
                CompositionLocalProvider(LocalTaskDisplayPreferences provides TaskDisplayPreferences(boardLayout = layout.value)) {
                    Box(Modifier.width(360.dp).fillMaxHeight()) {
                        KanbanBoardScreen(
                            base.copy(
                                read =
                                    base.read.copy(
                                        headers = BoardHeaderWindowState(items = columns, totalCount = 6, loaded = true),
                                        tasks = tasks,
                                    ),
                            ),
                            BoardNavigationActions({}, {}, {}, {}, {}),
                            actions,
                            BoardLayoutTestFixture.columnActions(),
                        )
                    }
                }
            }
        }
    }

    private inner class Source : BoardTaskPageRepository {
        override val collectionOwner = MutableStateFlow<CollectionOwner?>(owner)

        override suspend fun page(
            workspaceId: Int,
            query: BoardTaskPageQuery,
            expectedOwner: CollectionOwner,
        ): Outcome<BoardTaskSummaryPage> {
            val column = query.effectiveColumnId
            requests.add(column)
            delay(150)
            val rows = if (column <= 2) (1..50).map { BoardLayoutTestFixture.task(column * 1000 + it, "Task $column-$it") } else emptyList()
            return Outcome.Success(
                BoardTaskSummaryPage(
                    CollectionPage(rows, if (rows.isEmpty()) null else "next", "1", if (rows.isEmpty()) 0 else 120),
                    false,
                ),
            )
        }
    }
}

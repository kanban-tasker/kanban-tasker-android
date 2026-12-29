package com.johnsontech.kanbantasker.feature.boards

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.unit.dp
import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.model.BoardLayout
import com.johnsontech.kanbantasker.core.model.TaskDisplayPreferences
import com.johnsontech.kanbantasker.core.ui.LocalTaskDisplayPreferences
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class BoardLayoutBookmarkInstrumentedTest {
    @get:Rule val compose = createComposeRule()
    private val layout = mutableStateOf(BoardLayout.LIST)
    private val entry = mutableStateOf(window(1, 50))
    private val restored = mutableListOf<BoardTaskViewport>()
    private var removedTarget = false
    private var failedRead = false

    @Test fun listBookmarkReturnsAfterBoardPagingEvictsItsTask() = verifyReturn(BoardLayout.LIST)

    @Test fun boardBookmarkReturnsAfterListPagingEvictsItsTask() = verifyReturn(BoardLayout.BOARD)

    @Test fun removedBookmarkFallsBackOnceWithoutRepeatedReads() {
        removedTarget = true
        verifyReturn(BoardLayout.BOARD)
    }

    @Test fun failedSharedReadKeepsTheSavedTargetUntilRecovery() {
        failedRead = true
        verifyReturn(BoardLayout.BOARD)
    }

    private fun verifyReturn(initial: BoardLayout) {
        layout.value = initial
        render()
        if (initial == BoardLayout.LIST) {
            compose.onNodeWithText("Show all 1000").performScrollTo().performClick()
            // Expanding from the footer can leave the outer list scrolled down.
            // Establish a visible column before setting its independent task bookmark.
            compose.onNodeWithTag("board-list").performScrollToIndex(0)
        }
        scrollTasks(19)
        compose.onNodeWithContentDescription("Card 20", substring = true).assertIsDisplayed()
        compose.runOnIdle { layout.value = if (initial == BoardLayout.LIST) BoardLayout.BOARD else BoardLayout.LIST }
        compose.waitForIdle()
        compose.runOnIdle {
            val next = window(400, 300)
            entry.value = if (failedRead) next.copy(window = next.window.copy(error = AppError.Network("Offline"))) else next
        }
        compose.waitForIdle()
        compose.runOnIdle { layout.value = initial }
        compose.waitForIdle()
        if (failedRead) {
            compose.onNodeWithText("Cards could not load.").assertIsDisplayed()
            compose.runOnIdle {
                assertEquals(0, restored.size)
                entry.value = entry.value.copy(window = entry.value.window.copy(error = null))
            }
        }
        val first = if (removedTarget) 21 else 20
        compose.onNodeWithContentDescription("Card $first", substring = true).assertIsDisplayed()
        compose.runOnIdle { assertEquals(listOf(20), restored.map { it.taskId }) }
        scrollTasks(10)
        compose.runOnIdle { assertEquals(1, restored.size) }
    }

    private fun scrollTasks(index: Int) {
        val lists = compose.onAllNodes(hasScrollToIndexAction())
        lists[lists.fetchSemanticsNodes().lastIndex].performScrollToIndex(index)
    }

    private fun render() {
        val base = BoardLayoutTestFixture.state()
        val column =
            base.read.headers.items
                .first()
                .copy(taskCount = 1000)
        val actions =
            BoardLayoutTestFixture.actions(mutableListOf()).copy(
                reads =
                    BoardReadActions(restoreViewport = { id, token, target ->
                        assertEquals(1, id)
                        assertEquals(entry.value.token, token)
                        restored.add(target)
                        val first = target.taskId + if (removedTarget) 1 else 0
                        entry.value = window(first, 50).copy(token = token + 1, initialViewport = target)
                    }),
            )
        compose.setContent {
            MaterialTheme {
                CompositionLocalProvider(
                    LocalTaskDisplayPreferences provides TaskDisplayPreferences(boardLayout = layout.value, boardDetailed = false),
                ) {
                    Box(Modifier.width(360.dp).heightIn(max = 560.dp).fillMaxHeight()) {
                        KanbanBoardScreen(
                            base.copy(
                                read =
                                    base.read.copy(
                                        headers = base.read.headers.copy(items = listOf(column)),
                                        tasks = base.read.tasks.copy(columns = mapOf(1 to entry.value)),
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

    private fun window(
        first: Int,
        count: Int,
    ) = BoardTaskWindowEntry(
        1,
        BoardTaskWindowState(
            items = (first until first + count).map { BoardLayoutTestFixture.task(it, "Card $it") },
            loaded = true,
            totalCount = 1000,
            hasEarlier = first > 1,
            hasMore = true,
        ),
    )
}

package com.johnsontech.kanbantasker.feature.boards

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.johnsontech.kanbantasker.core.model.BoardLayout
import com.johnsontech.kanbantasker.core.model.TaskDisplayPreferences
import com.johnsontech.kanbantasker.core.ui.LocalTaskDisplayActions
import com.johnsontech.kanbantasker.core.ui.LocalTaskDisplayPreferences
import com.johnsontech.kanbantasker.core.ui.TaskDisplayActions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class BoardLayoutSwitchTest {
    @get:Rule val compose = createComposeRule()
    private val preferences = mutableStateOf(TaskDisplayPreferences())
    private val width = mutableStateOf(360.dp)
    private val moves = mutableListOf<BoardDropIntent>()

    @Test fun phoneSwitchesLayoutsAndDetailsIndependentlyWithoutLosingListPosition() {
        render()
        compose.onNodeWithTag("board-list").assertIsDisplayed()
        choose("Board")
        compose.onNodeWithTag("board-columns").assertIsDisplayed().performScrollToIndex(2)
        compose.onNodeWithText("Card 3", useUnmergedTree = true).assertIsDisplayed()
        choose("List")
        compose.onNodeWithText("Card 1", useUnmergedTree = true).assertIsDisplayed()
        choose("Compact")
        compose.onNodeWithText("Details for card 1", useUnmergedTree = true).assertDoesNotExist()
        choose("Detailed")
        compose.onNodeWithText("Details for card 1", useUnmergedTree = true).assertIsDisplayed()
        choose("Board")
        compose.onNodeWithText("Card 3", useUnmergedTree = true).assertIsDisplayed()
        compose.runOnIdle { assertTrue(moves.isEmpty()) }
    }

    @Test fun explicitLayoutsSurviveResizingAndNarrowColumnsFit() {
        render()
        choose("Board")
        compose.runOnIdle { width.value = 280.dp }
        val board = compose.onNodeWithTag("board-columns").fetchSemanticsNode().boundsInRoot
        val card = compose.onNodeWithContentDescription("Card 1", substring = true).fetchSemanticsNode().boundsInRoot
        assertTrue(card.left >= board.left && card.right < board.right)
        compose.runOnIdle { width.value = 900.dp }
        compose.onNodeWithTag("board-columns").assertIsDisplayed()
        compose.runOnIdle { preferences.value = preferences.value.copy(boardLayout = BoardLayout.LIST) }
        compose.onNodeWithTag("board-list").assertIsDisplayed()
        compose.runOnIdle { width.value = 360.dp }
        compose.onNodeWithTag("board-list").assertIsDisplayed()
        compose.runOnIdle { assertTrue(moves.isEmpty()) }
    }

    @Test fun switchingLayoutCancelsAnActiveDragWithoutMovingTheTask() {
        preferences.value = TaskDisplayPreferences(boardLayout = BoardLayout.BOARD)
        render()
        val source = compose.onNodeWithContentDescription("Card 1", substring = true).fetchSemanticsNode().boundsInRoot
        compose.onRoot().performTouchInput {
            down(source.center)
            advanceEventTime(700)
            moveTo(source.center + Offset(8f, 8f), delayMillis = 100)
        }
        compose.runOnIdle { preferences.value = preferences.value.copy(boardLayout = BoardLayout.LIST) }
        compose.onRoot().performTouchInput { up() }
        compose.onNodeWithTag("board-list").assertIsDisplayed()
        compose.runOnIdle { assertEquals(0, moves.size) }
    }

    @Test fun dragKeepsTheOriginalGrabPointAndFullCardDimensions() {
        preferences.value = TaskDisplayPreferences(boardLayout = BoardLayout.BOARD, boardDetailed = true)
        render()
        val source = compose.onNodeWithContentDescription("Card 1", substring = true).fetchSemanticsNode().boundsInRoot
        val grab = Offset(source.left + source.width * .35f, source.top + source.height * .4f)
        val delta = Offset(18f, 22f)
        compose.onRoot().performTouchInput {
            down(grab)
            advanceEventTime(700)
            moveTo(grab + delta, delayMillis = 100)
        }
        val preview = compose.onNodeWithTag("board-drag-preview").fetchSemanticsNode().boundsInRoot
        assertEquals(source.left + delta.x, preview.left, 2f)
        assertEquals(source.top + delta.y, preview.top, 2f)
        assertEquals(source.width, preview.width, 2f)
        assertEquals(source.height, preview.height, 2f)
        compose.onRoot().performTouchInput { cancel() }
        compose.runOnIdle { assertTrue(moves.isEmpty()) }
    }

    @Test fun displayMenuExposesSelectedLayoutAndDetailOptions() {
        preferences.value = TaskDisplayPreferences(boardLayout = BoardLayout.BOARD, boardDetailed = true)
        render()
        compose.onNodeWithContentDescription("Board display options").performClick()
        compose.onNodeWithText("Board").assertIsSelected()
        compose.onNodeWithText("Detailed").assertIsSelected()
    }

    @Test fun stationaryEdgeHoldReachesAnOffscreenColumnAndDropsExactlyOnce() {
        holdAcrossColumnsAndDrop(2)
    }

    @Test fun stationaryEdgeHoldRetainsTheGestureWhenTheSourceColumnLeavesTheViewport() {
        holdAcrossColumnsAndDrop(3)
    }

    private fun holdAcrossColumnsAndDrop(targetId: Int) {
        preferences.value = TaskDisplayPreferences(boardLayout = BoardLayout.BOARD)
        render()
        val source = compose.onNodeWithContentDescription("Card 1", substring = true).fetchSemanticsNode().boundsInRoot
        val board = compose.onNodeWithTag("board-columns").fetchSemanticsNode().boundsInRoot
        compose.mainClock.autoAdvance = false
        compose.onRoot().performTouchInput {
            down(source.center)
            advanceEventTime(700)
            moveTo(Offset(board.right - 4f, source.center.y), delayMillis = 200)
        }
        try {
            // Android layout/draw uses real time even while the animation clock is manual.
            // Allow slow API 26 runners to present each pair of virtual frames.
            compose.waitUntil(30_000) {
                compose.mainClock.advanceTimeBy(32)
                val node = compose.onNodeWithContentDescription("Card $targetId", substring = true)
                node.isDisplayed() && node.fetchSemanticsNode().boundsInRoot.width >= source.width - 1f
            }
            val target = compose.onNodeWithContentDescription("Card $targetId", substring = true).fetchSemanticsNode().boundsInRoot
            compose.onRoot().performTouchInput { moveTo(target.center, delayMillis = 100) }
            compose.mainClock.advanceTimeByFrame()
        } finally {
            compose.onRoot().performTouchInput { up() }
            compose.mainClock.autoAdvance = true
        }
        compose.runOnIdle {
            assertEquals(1, moves.size)
            assertEquals(1, moves.single().taskId)
            assertEquals(targetId, moves.single().targetColumnId)
        }
    }

    private fun choose(label: String) {
        compose.onNodeWithContentDescription("Board display options").performClick()
        compose.onNodeWithText(label).performClick()
    }

    private fun render() {
        compose.setContent {
            MaterialTheme {
                CompositionLocalProvider(
                    LocalTaskDisplayPreferences provides preferences.value,
                    LocalTaskDisplayActions provides
                        TaskDisplayActions(
                            setBoardDetailed = { preferences.value = preferences.value.copy(boardDetailed = it) },
                            setBoardLayout = { preferences.value = preferences.value.copy(boardLayout = it) },
                        ),
                ) {
                    Box(Modifier.requiredWidth(width.value).fillMaxHeight()) {
                        KanbanBoardScreen(
                            BoardLayoutTestFixture.state(),
                            BoardNavigationActions({}, {}, {}, {}, {}),
                            BoardLayoutTestFixture.actions(moves),
                            BoardLayoutTestFixture.columnActions(),
                        )
                    }
                }
            }
        }
    }
}

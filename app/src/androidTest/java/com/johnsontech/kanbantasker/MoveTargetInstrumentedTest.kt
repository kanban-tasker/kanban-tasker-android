package com.johnsontech.kanbantasker

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import com.johnsontech.kanbantasker.core.model.Board
import com.johnsontech.kanbantasker.core.model.BoardColumnSummary
import com.johnsontech.kanbantasker.core.model.KanbanColumn
import com.johnsontech.kanbantasker.core.model.KanbanTask
import com.johnsontech.kanbantasker.feature.boards.BoardColumnActions
import com.johnsontech.kanbantasker.feature.boards.BoardContentActions
import com.johnsontech.kanbantasker.feature.boards.BoardHeaderWindowState
import com.johnsontech.kanbantasker.feature.boards.BoardNavigationActions
import com.johnsontech.kanbantasker.feature.boards.BoardTaskWindowState
import com.johnsontech.kanbantasker.feature.boards.BoardUiState
import com.johnsontech.kanbantasker.feature.boards.KanbanBoardScreen
import com.johnsontech.kanbantasker.feature.boards.MoveTargetActions
import com.johnsontech.kanbantasker.feature.boards.MoveTargetIntent
import com.johnsontech.kanbantasker.feature.boards.MoveTargetUiState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class MoveTargetInstrumentedTest {
    @get:Rule val compose = createComposeRule()
    private val origin = KanbanColumn(1, 10, "Source", 0)
    private val destination = KanbanColumn(501, 10, "Destination", 501)
    private val read =
        fixtureBoardRead(Board(10, name = "Board"), listOf(origin), listOf(KanbanTask(1, 10, "Source card", category = "Source")))
    private val task = requireNotNull(read.tasks.columns[1]).window.items.single()
    private val target =
        requireNotNull(
            fixtureBoardRead(
                Board(10, name = "Board"),
                listOf(destination),
                (100..199).map { KanbanTask(it, 10, "Position $it", category = "Destination") },
            ).tasks.columns[501],
        ).window
    private val picker =
        MoveTargetUiState(
            generation = 42,
            task = task,
            sourceColumn = origin,
            targetColumnId = 501,
            targetToken = 7,
            headers =
                BoardHeaderWindowState(
                    items = listOf(BoardColumnSummary(destination, 100, "Destination")),
                    loaded = true,
                    collectionVersion = "100",
                    totalCount = 1000,
                    hasEarlier = true,
                    hasMore = true,
                ),
            source = BoardTaskWindowState(items = listOf(task), loaded = true, collectionVersion = "100", totalCount = 1),
            target = target,
        )

    @Test fun keyedPositionsScrollAndMoveWithTheirOwnGenerationAndRevisionBaseline() {
        val navigation = mutableListOf<Pair<Boolean, Long>>()
        val sent = mutableListOf<MoveTargetIntent>()
        render(picker, MoveTargetActions(headers = { before, token -> navigation += before to token }, move = { sent += it }))
        compose.onNodeWithText("Previous columns").assertIsDisplayed().performClick()
        compose.onNodeWithText("More columns").assertIsDisplayed().performClick()
        assertEquals(listOf(true to 42L, false to 42L), navigation)
        compose.onNodeWithTag("move-target-positions").performScrollToIndex(99)
        compose.onNodeWithText("Move before Position 199").assertIsDisplayed().performClick()
        assertEquals(listOf(MoveTargetIntent(1, 501, 199, null, 42, 7)), sent)
    }

    @Test fun mismatchedRevisionsKeepPositionsVisibleButDisableWritesUntilExplicitReadRecovery() {
        val refreshes = mutableListOf<Long>()
        render(picker.copy(target = target.copy(collectionVersion = "101")), MoveTargetActions(refresh = { refreshes += it }))
        compose.onNodeWithText("Move before Position 100").assertIsDisplayed().assertIsNotEnabled()
        compose.onNodeWithText("Refresh positions").assertIsDisplayed().performClick()
        assertEquals(listOf(42L), refreshes)
    }

    private fun render(
        state: MoveTargetUiState,
        moves: MoveTargetActions,
    ) {
        compose.setContent {
            MaterialTheme {
                KanbanBoardScreen(
                    BoardUiState(workspaceId = 1, boardId = 10, read = read, moveTarget = state),
                    BoardNavigationActions({}, {}, {}, {}, {}),
                    BoardContentActions({}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, { _, _ -> }, {}, {}).copy(moveTargets = moves),
                    BoardColumnActions({}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, { _, _ -> }, {}, {}, {}),
                )
            }
        }
    }
}

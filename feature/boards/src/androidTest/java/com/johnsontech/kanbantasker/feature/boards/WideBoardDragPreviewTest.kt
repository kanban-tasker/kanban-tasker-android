package com.johnsontech.kanbantasker.feature.boards

import android.content.res.Configuration
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import com.johnsontech.kanbantasker.core.model.Board
import com.johnsontech.kanbantasker.core.model.BoardColumnSummary
import com.johnsontech.kanbantasker.core.model.BoardTaskSummary
import com.johnsontech.kanbantasker.core.model.KanbanColumn
import com.johnsontech.kanbantasker.core.model.MoveTaskRequest
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test

class WideBoardDragPreviewTest {
    @get:Rule val compose = createAndroidComposeRule<LandscapeBoardTestActivity>()

    @Before fun waitForLandscapeWindow() {
        compose.waitUntil(5_000) { compose.activity.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE }
        compose.waitForIdle()
    }

    @Test fun prependDuringHoverKeepsTheVisibleNeighborInsteadOfTheOldNumericSlot() {
        val moves = mutableListOf<BoardDropIntent>()
        val state =
            render(moves) { current ->
                val entry = requireNotNull(current.read.tasks.columns[2])
                val rows =
                    listOf(task(49, "Earlier A"), task(50, "Earlier B")) + entry.window.items +
                        (51..70).map { task(it, "Later $it") }
                current.copy(
                    read =
                        current.read.copy(
                            tasks =
                                current.read.tasks.copy(
                                    columns =
                                        current.read.tasks.columns + (
                                            2 to
                                                entry.copy(
                                                    window = entry.window.copy(items = rows),
                                                    initialViewport = BoardTaskViewport(3, 0),
                                                )
                                        ),
                                ),
                        ),
                )
            }
        hoverBeforeDestination()
        compose.runOnIdle {
            val current = state.value
            val entry = requireNotNull(current.read.tasks.columns[2])
            state.value =
                current.copy(
                    read =
                        current.read.copy(
                            tasks =
                                current.read.tasks.copy(
                                    columns =
                                        current.read.tasks.columns + (
                                            2 to
                                                entry.copy(
                                                    window =
                                                        entry.window.copy(
                                                            items = listOf(task(48, "Prepended card")) + entry.window.items,
                                                        ),
                                                )
                                        ),
                                ),
                        ),
                )
        }
        compose.waitForIdle()
        compose.onRoot().performTouchInput { up() }
        compose.runOnIdle {
            assertEquals(1, moves.size)
            assertEquals(3, moves.single().beforeTaskId)
            assertEquals(50, moves.single().afterTaskId)
        }
    }

    @Test fun leavingAndReenteringDoesNotReuseAnInvisibleSlot() {
        val moves = mutableListOf<BoardDropIntent>()
        render(moves)
        hoverBeforeDestination()
        val old = compose.onNodeWithTag("board-drag-placeholder").fetchSemanticsNode().boundsInRoot
        compose.onRoot().performTouchInput { moveTo(Offset(1f, 1f), delayMillis = 300) }
        compose.waitForIdle()
        compose.onNodeWithTag("board-drag-placeholder").assertDoesNotExist()
        compose.onRoot().performTouchInput { moveTo(Offset(old.center.x, old.bottom - 8f), delayMillis = 300) }
        compose.waitForIdle()
        compose.onRoot().performTouchInput { up() }
        compose.runOnIdle {
            assertEquals(1, moves.size)
            assertEquals(3, moves.single().afterTaskId)
            assertEquals(4, moves.single().beforeTaskId)
        }
    }

    @Test fun pendingOutgoingCardDoesNotOffsetHitGeometryForTheNextDrag() {
        val moves = mutableListOf<BoardDropIntent>()
        render(moves) { state ->
            val outgoing = requireNotNull(state.read.tasks.columns[2]).window.items.first()
            state.copy(
                pendingTaskIds = setOf(3),
                moveOverlays = mapOf(3 to BoardPendingMove(outgoing, 2, 1, MoveTaskRequest("Open", afterTaskId = 2))),
            )
        }
        hoverBeforeDestination("Destination two")
        val shifted = compose.onNodeWithContentDescription("Destination two", substring = true).fetchSemanticsNode().boundsInRoot
        compose.onRoot().performTouchInput { moveTo(Offset(shifted.center.x, shifted.bottom - 8f), delayMillis = 300) }
        compose.waitForIdle()
        compose.onRoot().performTouchInput { up() }
        compose.runOnIdle {
            assertEquals(1, moves.size)
            assertEquals(4, moves.single().afterTaskId)
            assertEquals(null, moves.single().beforeTaskId)
        }
    }

    @Test fun hoveringDoesNotWriteAndDropEmitsOneNeighborIntent() {
        val moves = mutableListOf<BoardDropIntent>()
        render(moves)
        hoverBeforeDestination()
        compose.onNodeWithTag("board-drag-placeholder").fetchSemanticsNode()
        compose.runOnIdle { assertEquals(0, moves.size) }
        compose.onRoot().performTouchInput { up() }
        compose.runOnIdle {
            assertEquals(1, moves.size)
            assertEquals(1, moves.single().taskId)
            assertEquals(2, moves.single().targetColumnId)
            assertEquals(3, moves.single().beforeTaskId)
        }
    }

    @Test fun cancelledGestureClearsSlotWithoutWriting() {
        val moves = mutableListOf<BoardDropIntent>()
        render(moves)
        hoverBeforeDestination()
        compose.onNodeWithTag("board-drag-placeholder").fetchSemanticsNode()
        compose.onRoot().performTouchInput { cancel() }
        compose.onNodeWithTag("board-drag-placeholder").assertDoesNotExist()
        compose.runOnIdle { assertEquals(0, moves.size) }
    }

    @Test fun droppingAfterVisiblyShiftedDestinationUsesThatNeighbor() {
        val moves = mutableListOf<BoardDropIntent>()
        render(moves)
        hoverBeforeDestination()
        val shifted = compose.onNodeWithContentDescription("Destination one", substring = true).fetchSemanticsNode().boundsInRoot
        compose.onRoot().performTouchInput {
            moveTo(Offset(shifted.center.x, shifted.bottom - 8f), delayMillis = 300)
        }
        compose.waitForIdle()
        compose.onRoot().performTouchInput { up() }
        compose.runOnIdle {
            assertEquals(1, moves.size)
            assertEquals(3, moves.single().afterTaskId)
            assertEquals(4, moves.single().beforeTaskId)
        }
    }

    @Test fun returningOverExposedSourceNeighborUsesItsVisiblePosition() {
        val moves = mutableListOf<BoardDropIntent>()
        render(moves)
        hoverBeforeDestination()
        val exposed = compose.onNodeWithContentDescription("Source two", substring = true).fetchSemanticsNode().boundsInRoot
        compose.onRoot().performTouchInput {
            moveTo(Offset(exposed.center.x, exposed.bottom - 8f), delayMillis = 300)
        }
        compose.waitForIdle()
        compose.onRoot().performTouchInput { up() }
        compose.runOnIdle {
            assertEquals(1, moves.size)
            assertEquals(1, moves.single().targetColumnId)
            assertEquals(2, moves.single().afterTaskId)
            assertEquals(null, moves.single().beforeTaskId)
        }
    }

    private fun hoverBeforeDestination(title: String = "Destination one") {
        val source = compose.onNodeWithContentDescription("Source one", substring = true).fetchSemanticsNode().boundsInRoot
        val target = compose.onNodeWithContentDescription(title, substring = true).fetchSemanticsNode().boundsInRoot
        compose.onRoot().performTouchInput {
            down(source.center)
            advanceEventTime(700)
            moveTo(Offset(target.center.x, target.top + 8f), delayMillis = 300)
        }
        compose.waitForIdle()
    }

    private fun render(
        moves: MutableList<BoardDropIntent>,
        initial: (BoardUiState) -> BoardUiState = { it },
    ): MutableState<BoardUiState> {
        val columns =
            listOf(
                BoardColumnSummary(KanbanColumn(1, 9, "Open", 0), 2, "Open"),
                BoardColumnSummary(KanbanColumn(2, 9, "Review", 1), 2, "Review"),
            )
        val state =
            BoardUiState(
                workspaceId = 1,
                boardId = 9,
                read =
                    BoardReadState(
                        board = Board(9, name = "Drag fixture"),
                        headers = BoardHeaderWindowState(items = columns, totalCount = 2, loaded = true),
                        tasks =
                            BoardTaskWindowsState(
                                columns =
                                    mapOf(
                                        1 to
                                            BoardTaskWindowEntry(
                                                1,
                                                BoardTaskWindowState(
                                                    items = listOf(task(1, "Source one"), task(2, "Source two")),
                                                    loaded = true,
                                                ),
                                            ),
                                        2 to
                                            BoardTaskWindowEntry(
                                                2,
                                                BoardTaskWindowState(
                                                    items = listOf(task(3, "Destination one"), task(4, "Destination two")),
                                                    loaded = true,
                                                ),
                                            ),
                                    ),
                            ),
                    ),
            )
        val current = mutableStateOf(initial(state))
        compose.setContent {
            MaterialTheme {
                WindowedWideBoard(
                    columns,
                    current.value,
                    actions(moves),
                    BoardNavigationActions({}, {}, {}, {}, {}),
                    columnActions(),
                    {},
                    rememberBoardRouteViewportState(current.value),
                )
            }
        }
        compose.waitForIdle()
        return current
    }

    private fun actions(moves: MutableList<BoardDropIntent>) =
        BoardContentActions(
            refresh = {},
            search = {},
            toggleArchived = {},
            sort = {},
            selectColumn = {},
            toggleColumn = {},
            moveTask = { moves.add(it) },
            showTaskReorder = {},
            hideTaskReorder = {},
            dismissTaskOrderDiscard = {},
            discardTaskOrder = {},
            moveTaskInDraft = { _, _ -> },
            saveTaskOrder = {},
            clearError = {},
        )

    private fun columnActions() =
        BoardColumnActions(
            showManager = {},
            hideManager = {},
            create = {},
            edit = {},
            dismissEditor = {},
            updateName = {},
            updateWipLimit = {},
            updateCompleted = {},
            updateArchive = {},
            save = {},
            delete = {},
            move = { _, _ -> },
            saveOrder = {},
            dismissOrderDiscard = {},
            discardOrder = {},
        )

    private fun task(
        id: Int,
        title: String,
    ) = BoardTaskSummary(
        id,
        9,
        title,
        "",
        if (id < 3) "Open" else "Review",
        id.toLong(),
        "None",
        "",
        false,
        false,
        null,
        null,
        null,
        null,
        0,
        0,
        0,
        "None",
        emptyList(),
    )
}

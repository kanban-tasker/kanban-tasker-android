package com.johnsontech.kanbantasker.feature.boards

import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.dp
import com.johnsontech.kanbantasker.core.model.Board
import com.johnsontech.kanbantasker.core.model.BoardColumnSummary
import com.johnsontech.kanbantasker.core.model.BoardTaskSummary
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.KanbanColumn
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class BoardColumnNavigationTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun compactBoardKeepsEveryColumnReachableAndMovesGlobalFiltersOutOfTheSelector() {
        var reorderedColumnId: Int? = null
        val columns =
            listOf("Open", "Backlog", "In Progress", "Review", "Closed")
                .mapIndexed { index, name -> KanbanColumn(index + 1, 9, name, index) }
        val tasks =
            listOf(
                task(11, "First"),
                task(12, "Second"),
            )

        compose.setContent {
            MaterialTheme {
                var selectedColumnId by remember { mutableStateOf<Int?>(null) }
                BoardContent(
                    state =
                        BoardUiState(
                            workspaceId = 1,
                            boardId = 9,
                            selectedColumnId = selectedColumnId,
                            read =
                                BoardReadState(
                                    board = Board(9, name = "Roadmap", workspaceId = 1),
                                    owner = CollectionOwner("test", 1, 1, 1),
                                    headers =
                                        BoardHeaderWindowState(
                                            items = columns.map { BoardColumnSummary(it, if (it.id == 1) 2 else 0, it.columnName) },
                                            totalCount = 5,
                                            matchedTaskCount = 2,
                                            loaded = true,
                                        ),
                                    tasks =
                                        BoardTaskWindowsState(
                                            columns =
                                                mapOf(
                                                    1 to BoardTaskWindowEntry(1, BoardTaskWindowState(items = tasks, loaded = true)),
                                                ),
                                        ),
                                ),
                        ),
                    actions = contentActions({ selectedColumnId = it }, { reorderedColumnId = it }),
                    navigation = BoardNavigationActions({}, {}, {}, {}, {}),
                    columnActions = columnActions(),
                    modifier = Modifier.width(360.dp).height(800.dp),
                )
            }
        }

        compose.onNodeWithContentDescription("Filter and sort").assertIsDisplayed()
        compose.onAllNodesWithText("Filter & sort").assertCountEquals(0)
        compose.onNodeWithTag(BOARD_COLUMN_SELECTOR_TAG).performScrollToNode(hasText("Closed 0"))
        compose.onNodeWithText("Closed 0").assertIsDisplayed().performClick()
        compose.onNodeWithText("Closed").assertIsDisplayed()
        compose.onAllNodesWithContentDescription("Reorder tasks in Open").assertCountEquals(0)

        compose.onNodeWithTag(BOARD_COLUMN_SELECTOR_TAG).performScrollToNode(hasText("All 2"))
        compose.onNodeWithText("All 2").performClick()
        compose.onNodeWithContentDescription("Reorder tasks in Open").assertIsDisplayed().performClick()
        assertEquals(1, reorderedColumnId)
        val accessibilityActions =
            compose
                .onNodeWithContentDescription("First", substring = true)
                .fetchSemanticsNode()
                .config[SemanticsActions.CustomActions]
                .map { it.label }
        assertEquals(
            listOf("Move to column", "Move before another task", "Move after another task", "Open task actions"),
            accessibilityActions,
        )
    }

    private fun contentActions(
        select: (Int?) -> Unit,
        reorder: (Int) -> Unit,
    ) = BoardContentActions(
        refresh = {},
        search = {},
        toggleArchived = {},
        sort = {},
        selectColumn = select,
        toggleColumn = {},
        moveTask = {},
        showTaskReorder = reorder,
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
        "Open",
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

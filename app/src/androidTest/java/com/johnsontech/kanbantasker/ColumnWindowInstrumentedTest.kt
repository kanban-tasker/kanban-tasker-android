package com.johnsontech.kanbantasker

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import com.johnsontech.kanbantasker.core.model.Board
import com.johnsontech.kanbantasker.core.model.BoardColumnSummary
import com.johnsontech.kanbantasker.core.model.KanbanColumn
import com.johnsontech.kanbantasker.feature.boards.BoardColumnActions
import com.johnsontech.kanbantasker.feature.boards.BoardColumnEditorState
import com.johnsontech.kanbantasker.feature.boards.BoardContentActions
import com.johnsontech.kanbantasker.feature.boards.BoardHeaderWindowState
import com.johnsontech.kanbantasker.feature.boards.BoardNavigationActions
import com.johnsontech.kanbantasker.feature.boards.BoardUiState
import com.johnsontech.kanbantasker.feature.boards.ColumnManagerReadActions
import com.johnsontech.kanbantasker.feature.boards.ColumnManagerUiState
import com.johnsontech.kanbantasker.feature.boards.ColumnManagerWindowState
import com.johnsontech.kanbantasker.feature.boards.KanbanBoardScreen
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class ColumnWindowInstrumentedTest {
    @get:Rule val compose = createComposeRule()
    private val columns = (201..300).map { KanbanColumn(it, 10, "Column $it", it) }
    private val read = fixtureBoardRead(Board(10, name = "Large board"), columns.take(8), emptyList())
    private val order = ColumnManagerUiState(columns.map { it.id }, columns.map { it.id })
    private val catalog =
        ColumnManagerWindowState(
            42,
            active = true,
            headers =
                BoardHeaderWindowState(
                    items = columns.map { BoardColumnSummary(it, 0, it.columnName) },
                    loaded = true,
                    collectionVersion = "100",
                    totalCount = 500,
                    hasEarlier = true,
                    hasMore = true,
                ),
            order = order,
        )

    @Test fun boundedRowsScrollByIdentityAndNavigationKeepsGeneration() {
        val requests = mutableListOf<Pair<Boolean, Long>>()
        render(
            BoardUiState(workspaceId = 1, boardId = 10, read = read, columnsVisible = true, columnManager = order, columnCatalog = catalog),
            ColumnManagerReadActions(read = { before, generation -> requests += before to generation }),
        )
        compose.onNodeWithTag("column-manager-window").performScrollToIndex(99)
        compose.onNodeWithText("Column 300").assertIsDisplayed()
        compose.onNodeWithText("Previous columns").assertIsDisplayed().performClick()
        compose.onNodeWithText("More columns").assertIsDisplayed().performClick()
        assertEquals(listOf(true to 42L, false to 42L), requests)
        compose.onNodeWithText("Save order").assertIsDisplayed().assertIsNotEnabled()
    }

    @Test fun recoveryPreservesDraftAndDisablesColumnWritesAndNavigation() {
        val dirty = order.copy(draftOrder = listOf(202, 201) + (203..300), readRequired = true)
        render(
            BoardUiState(
                workspaceId = 1,
                boardId = 10,
                read = read,
                columnsVisible = true,
                columnManager = dirty,
                columnCatalog = catalog.copy(order = dirty),
            ),
        )
        compose.onNode(hasText("Column 202") and hasAnyAncestor(hasTestTag("column-manager-window"))).assertIsDisplayed()
        compose.onNodeWithText("Save order").assertIsDisplayed().assertIsNotEnabled()
        compose.onNodeWithText("More columns").assertIsNotEnabled()
        compose.onNodeWithText("Add column").assertIsNotEnabled()
    }

    @Test fun restoredEditorCannotSaveUntilItsCatalogReadCompletes() {
        render(
            BoardUiState(
                workspaceId = 1,
                boardId = 10,
                read = read,
                columnEditor = BoardColumnEditorState.create().copy(name = "Draft"),
                columnCatalog = catalog.copy(order = order.copy(readRequired = true)),
            ),
        )
        compose.onNodeWithText("Draft").assertIsDisplayed()
        compose.onNodeWithText("Save").assertIsNotEnabled()
    }

    private fun render(
        state: BoardUiState,
        reads: ColumnManagerReadActions = ColumnManagerReadActions(),
    ) {
        compose.setContent {
            MaterialTheme {
                KanbanBoardScreen(
                    state,
                    BoardNavigationActions({}, {}, {}, {}, {}),
                    BoardContentActions({}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, { _, _ -> }, {}, {}),
                    BoardColumnActions({}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, { _, _ -> }, {}, {}, {}, reads),
                )
            }
        }
    }
}

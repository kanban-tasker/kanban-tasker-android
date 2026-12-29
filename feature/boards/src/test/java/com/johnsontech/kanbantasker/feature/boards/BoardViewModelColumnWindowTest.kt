package com.johnsontech.kanbantasker.feature.boards

import androidx.lifecycle.SavedStateHandle
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.BoardCatalogRepository
import com.johnsontech.kanbantasker.core.domain.BoardColumnMutationRepository
import com.johnsontech.kanbantasker.core.domain.BoardRepository
import com.johnsontech.kanbantasker.core.domain.BoardTaskMoveRepository
import com.johnsontech.kanbantasker.core.model.Board
import com.johnsontech.kanbantasker.core.model.KanbanColumn
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class BoardViewModelColumnWindowTest {
    private val dispatcher = StandardTestDispatcher()
    private val source = BoardViewModelReadFixture()
    private val catalog = mockk<BoardCatalogRepository>()
    private val repository = mockk<BoardRepository>()
    private val moves = mockk<BoardTaskMoveRepository>()
    private val mutations = mockk<BoardColumnMutationRepository>()
    private val models = mutableListOf<BoardViewModel>()

    @Before fun setUp() {
        Dispatchers.setMain(dispatcher)
        every { catalog.collectionOwner } returns source.collectionOwner
        every { moves.collectionOwner } returns source.collectionOwner
    }

    @After fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `manager browses five hundred columns independently of filtered composed board`() =
        runTest(dispatcher) {
            val rows = (1..500).map { KanbanColumn(it, BOARD_ID, "Column $it", it) }
            coEvery { catalog.metadata(WORKSPACE_ID, BOARD_ID, any()) } returns Outcome.Success(metadataFixture(BOARD_ID, "Large", rows))
            val model = newViewModel()
            model.open(WORKSPACE_ID, BOARD_ID)
            settle()
            model.setSearch("no tasks match")
            settle()
            model.showColumns()
            settle()
            repeat(10) {
                model.readManagedColumns(false, model.state.value.columnCatalog.generation)
                settle()
                assertTrue(model.state.value.columnCatalog.headers.items.size <= 100)
            }
            assertEquals(
                500,
                model.state.value.columnManager.authoritativeOrder
                    .last(),
            )
            assertEquals(
                1,
                model.state.value.read.headers.items
                    .first()
                    .column.id,
            )
            assertTrue(model.state.value.read.tasks.columns.size <= 8)
            assertTrue(source.headerReads.any { it.query == "no tasks match" })
            assertTrue(
                source.headerReads
                    .last()
                    .query
                    .isEmpty(),
            )
            assertEquals("all", source.headerReads.last().archive)
        }

    @Test
    fun `middle column editor restores by real id without loading every preceding header`() =
        runTest(dispatcher) {
            val rows = (1..500).map { KanbanColumn(it, BOARD_ID, "Column $it", it) }
            coEvery { catalog.metadata(WORKSPACE_ID, BOARD_ID, any()) } returns Outcome.Success(metadataFixture(BOARD_ID, "Large", rows))
            val saved = SavedStateHandle()
            val first = newViewModel(saved)
            first.open(WORKSPACE_ID, BOARD_ID)
            settle()
            first.editColumn(rows[400])
            first.updateColumnName("Preserved draft")
            val headerCount = source.headerReads.size
            val restored = newViewModel(saved)
            restored.open(WORKSPACE_ID, BOARD_ID)
            settle()
            assertEquals("Preserved draft", restored.state.value.columnEditor.name)
            assertEquals(
                401,
                restored.state.value.columnEditor.original
                    ?.id,
            )
            assertEquals(
                "Column 401",
                restored.state.value.columnEditor.original
                    ?.columnName,
            )
            assertTrue(source.headerReads.drop(headerCount).any { it.anchorColumnId == 401 && it.archive == "all" })
            assertTrue(source.headerReads.size - headerCount <= 2)
            assertEquals(50, restored.state.value.read.headers.items.size)
        }

    @Test
    fun `dirty middle manager restores its bounded baseline before enabling writes`() =
        runTest(dispatcher) {
            val rows = (1..500).map { KanbanColumn(it, BOARD_ID, "Column $it", it) }
            coEvery { catalog.metadata(WORKSPACE_ID, BOARD_ID, any()) } returns Outcome.Success(metadataFixture(BOARD_ID, "Large", rows))
            val saved = SavedStateHandle()
            val first = newViewModel(saved)
            first.open(WORKSPACE_ID, BOARD_ID)
            settle()
            first.showColumns()
            settle()
            repeat(5) {
                first.readManagedColumns(false, first.state.value.columnCatalog.generation)
                settle()
            }
            first.moveColumn(202, -1)
            settle()
            val expected = first.state.value.columnManager.draftOrder
            assertTrue(first.state.value.columnManager.dirty)
            val headerCount = source.headerReads.size
            val restored = newViewModel(saved)
            restored.open(WORKSPACE_ID, BOARD_ID)
            settle()
            assertEquals(expected, restored.state.value.columnManager.draftOrder)
            assertTrue(restored.state.value.columnManager.canSave)
            assertEquals(100, restored.state.value.columnCatalog.headers.items.size)
            assertTrue(source.headerReads.size - headerCount <= 3)
        }

    @Test fun `task order sheet restores a middle column by identity without enumerating headers`() =
        runTest(dispatcher) {
            val rows = (1..500).map { KanbanColumn(it, BOARD_ID, "Column $it", it) }
            val metadata = metadataFixture(BOARD_ID, "Large", rows)
            source.setTasks(BOARD_ID, (1..5).map { summaryTask(it, "Column 401") })
            coEvery { catalog.metadata(WORKSPACE_ID, BOARD_ID, any()) } returns Outcome.Success(metadata)
            val saved = SavedStateHandle()
            BoardColumnSavedState(saved).apply {
                bindOwner(source.collectionOwner.value)
                persist(
                    WORKSPACE_ID,
                    BOARD_ID,
                    false,
                    BoardColumnEditorState(),
                    ColumnManagerUiState(),
                    TaskReorderUiState(columnId = 401, authoritativeTaskIds = (1..5).toList(), draftTaskIds = listOf(2, 1, 3, 4, 5)),
                )
            }
            val model = newViewModel(saved)
            model.open(WORKSPACE_ID, BOARD_ID)
            settle()
            assertEquals("Column 401", model.state.value.taskReorder.columnName)
            assertEquals(listOf(2, 1, 3, 4, 5), model.state.value.taskReorder.draftTaskIds)
            assertTrue(model.state.value.taskReorder.canSave)
            assertTrue(source.headerReads.any { it.anchorColumnId == 401 })
            assertTrue(source.headerReads.size <= 2)
            assertEquals(50, model.state.value.read.headers.items.size)
        }

    private fun newViewModel(saved: SavedStateHandle = SavedStateHandle()) =
        BoardViewModel(repository, saved, source, moves, source, mutations, catalog, source.tagSelection()).also(models::add)

    private fun metadataFixture(
        boardId: Int,
        name: String,
        columns: List<KanbanColumn>,
    ): Board {
        source.set(boardId, columns)
        return Board(boardId, workspaceId = WORKSPACE_ID, name = name)
    }

    private fun kotlinx.coroutines.test.TestScope.settle() {
        advanceUntilIdle()
        models.filter { it.state.value.read.board != null && it.state.value.read.headers.loaded }.forEach { model ->
            model.setVisibleColumns(
                model.state.value.read.headers.items
                    .take(8)
                    .map { it.column.id }
                    .toSet(),
                model.state.value.read.generation,
            )
        }
        advanceUntilIdle()
    }

    private companion object {
        const val WORKSPACE_ID = 1
        const val BOARD_ID = 10
    }
}

package com.johnsontech.kanbantasker.feature.boards

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.model.BoardColumnPageQuery
import com.johnsontech.kanbantasker.core.model.KanbanColumn
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ColumnManagerWindowTest {
    private val source =
        BoardViewModelReadFixture().apply {
            set(columns = (1..500).map { KanbanColumn(it, 10, "Column $it", it) })
        }
    private val selection = BoardHeaderSelection(requireNotNull(source.collectionOwner.value), 1, 10)

    @Test fun `five hundred headers browse both directions without retaining a full catalog`() =
        runTest {
            val window = ColumnManagerWindow(source, backgroundScope)
            window.open(selection)
            runCurrent()
            repeat(10) {
                window.read(false, window.state.value.generation)
                runCurrent()
                assertTrue(window.state.value.headers.items.size <= 100)
            }
            assertEquals(
                500,
                window.state.value.headers.items
                    .last()
                    .column.id,
            )
            repeat(10) {
                window.read(true, window.state.value.generation)
                runCurrent()
                assertTrue(window.state.value.headers.items.size <= 100)
            }
            assertEquals(
                1,
                window.state.value.headers.items
                    .first()
                    .column.id,
            )
            assertFalse(window.state.value.headers.hasEarlier)
            assertTrue(source.headerReads.any { it.beforeColumnId != null })
            assertTrue(source.headerReads.all { it.query.isEmpty() && it.archive == "all" && it.sort == "manual" })
        }

    @Test fun `draft pins only the manager window and blocks paging until discarded`() =
        runTest {
            val window = ColumnManagerWindow(source, backgroundScope)
            window.open(selection)
            runCurrent()
            window.move(2, -1)
            runCurrent()
            val reads = source.headerReads.size
            repeat(20) { window.read(false, window.state.value.generation) }
            runCurrent()
            assertEquals(reads, source.headerReads.size)
            assertTrue(window.state.value.order.canSave)
            assertEquals(
                listOf(2, 1),
                window.state.value.order.draftOrder
                    .take(2),
            )
            window.close()
            window.open(selection)
            runCurrent()
            window.read(false, window.state.value.generation)
            runCurrent()
            assertEquals(100, window.state.value.headers.items.size)
        }

    @Test fun `middle window process restoration reads only two pages and retains the draft`() =
        runTest {
            val baseline = (201..300).toList()
            val draft = listOf(202, 201) + (203..300)
            val window = ColumnManagerWindow(source, backgroundScope)
            window.open(selection.copy(filters = BoardColumnPageQuery(anchorColumnId = 201)), ColumnManagerUiState(baseline, draft))
            runCurrent()
            assertEquals(2, source.headerReads.size)
            assertEquals(201, source.headerReads.first().anchorColumnId)
            assertEquals(baseline, window.state.value.order.authoritativeOrder)
            assertEquals(draft, window.state.value.order.draftOrder)
            assertTrue(window.state.value.order.canSave)
        }

    @Test fun `missing saved identity retains the draft but forbids saving instead of enumerating`() =
        runTest {
            val baseline = (201..299).toList() + 900
            val draft = listOf(202, 201) + baseline.drop(2)
            val window = ColumnManagerWindow(source, backgroundScope)
            window.open(selection.copy(filters = BoardColumnPageQuery(anchorColumnId = 201)), ColumnManagerUiState(baseline, draft))
            runCurrent()
            assertEquals(2, source.headerReads.size)
            assertFalse(window.state.value.order.canSave)
            assertEquals(draft, window.state.value.order.draftOrder)
            assertTrue(window.state.value.order.error is AppError.Conflict)
        }

    @Test fun `old route callbacks cannot page a reopened manager`() =
        runTest {
            val window = ColumnManagerWindow(source, backgroundScope)
            window.open(selection)
            runCurrent()
            val stale = window.state.value.generation
            window.open(selection.copy(filters = BoardColumnPageQuery(anchorColumnId = 301)))
            runCurrent()
            val reads = source.headerReads.size
            window.read(false, stale)
            window.refresh(stale)
            runCurrent()
            assertEquals(reads, source.headerReads.size)
            assertEquals(
                301,
                window.state.value.headers.items
                    .first()
                    .column.id,
            )
        }

    @Test fun `cooldown keeps loaded headers and disables writes without issuing retry loops`() =
        runTest {
            var now = 0L
            val window = ColumnManagerWindow(source, backgroundScope) { now }
            window.open(selection)
            runCurrent()
            window.move(2, -1)
            source.headerFailure = AppError.RateLimited(5000, "Wait")
            window.refresh(window.state.value.generation)
            runCurrent()
            val reads = source.headerReads.size
            repeat(100) { window.refresh(window.state.value.generation) }
            runCurrent()
            assertEquals(reads, source.headerReads.size)
            assertEquals(50, window.state.value.headers.items.size)
            assertFalse(window.state.value.order.canSave)
            now = 5001
            source.headerFailure = null
            window.refresh(window.state.value.generation)
            runCurrent()
            assertTrue(window.state.value.order.canSave)
        }
}

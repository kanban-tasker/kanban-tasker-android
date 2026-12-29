package com.johnsontech.kanbantasker.feature.boards

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.model.KanbanColumn
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ColumnManagerRecoveryTest {
    private val source =
        BoardViewModelReadFixture().apply {
            set(columns = (1..100).map { KanbanColumn(it, 10, "Column $it", it) })
        }
    private val selection = BoardHeaderSelection(requireNotNull(source.collectionOwner.value), 1, 10)

    @Test fun `queued local pin publication cannot unlock failed write before a successful read`() =
        runTest {
            val window = ColumnManagerWindow(source, backgroundScope)
            window.open(selection)
            runCurrent()
            window.move(2, -1)
            val draft = window.state.value.order.draftOrder
            window.updateOrder(
                window.state.value.order
                    .copy(readRequired = true, error = AppError.Conflict("Read again")),
            )
            runCurrent()
            assertFalse(window.state.value.ready)
            assertFalse(window.state.value.order.canSave)
            assertEquals(draft, window.state.value.order.draftOrder)
            val reads = source.headerReads.size
            window.read(false, window.state.value.generation)
            runCurrent()
            assertEquals(reads, source.headerReads.size)
            window.refresh(window.state.value.generation)
            runCurrent()
            assertTrue(window.state.value.ready)
            assertTrue(window.state.value.order.canSave)
            assertNull(window.state.value.order.error)
            assertEquals(draft, window.state.value.order.draftOrder)
        }

    @Test fun `account replacement releases manager headers and draft`() =
        runTest {
            val window = ColumnManagerWindow(source, backgroundScope)
            window.open(selection)
            runCurrent()
            window.move(2, -1)
            source.collectionOwner.value = null
            runCurrent()
            assertFalse(window.isOpen)
            assertFalse(window.state.value.active)
            assertTrue(
                window.state.value.headers.items
                    .isEmpty(),
            )
            assertTrue(
                window.state.value.order.draftOrder
                    .isEmpty(),
            )
        }
}

package com.johnsontech.kanbantasker.feature.boards

import com.johnsontech.kanbantasker.core.model.BoardTaskMove
import com.johnsontech.kanbantasker.core.model.BoardTaskPageQuery
import com.johnsontech.kanbantasker.core.model.BoardTaskSummary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BoardQueuedMoveProjectionTest {
    @Test
    fun `queued empty-target intent can adopt a receipt after an earlier move fills its complete target`() {
        val intent = BoardTaskMove(10, 60, 31, "Review", "100", "queued")
        val plan = requireNotNull(BoardTaskMoveProjection.create(30, intent, committedReceipt(intent), windows(false)))
        assertEquals(listOf(60, 61), plan.getValue(31).items.map { it.id })
        assertEquals(2, plan.getValue(31).totalCount)
        assertEquals(0, plan.getValue(30).totalCount)
    }

    @Test
    fun `no-neighbor intent must not insert into an incomplete target window`() {
        val intent = BoardTaskMove(10, 60, 31, "Review", "100", "queued")
        assertNull(BoardTaskMoveProjection.create(30, intent, committedReceipt(intent), windows(true)))
    }

    private fun windows(partial: Boolean): Map<Int, BoardTaskWindowMoveContext> =
        mapOf(
            30 to context(30, listOf(summaryTask(60)), 1, false),
            31 to context(31, listOf(summaryTask(61, "Review", position = 200)), if (partial) 500 else 1, partial),
        )

    private fun context(
        id: Int,
        rows: List<BoardTaskSummary>,
        count: Int,
        more: Boolean,
    ) = BoardTaskWindowMoveContext(
        BoardTaskPageQuery(boardId = 10, effectiveColumnId = id),
        BoardTaskWindowState(items = rows, totalCount = count, collectionVersion = "100", loaded = true, hasMore = more),
        null,
        emptySet(),
    )
}

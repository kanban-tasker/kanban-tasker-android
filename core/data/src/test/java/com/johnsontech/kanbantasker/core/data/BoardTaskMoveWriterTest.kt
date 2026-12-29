package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.model.BoardTaskMove
import com.johnsontech.kanbantasker.core.model.KanbanTask
import com.johnsontech.kanbantasker.core.model.MoveTaskResult
import com.johnsontech.kanbantasker.core.model.TaskOrder
import com.johnsontech.kanbantasker.core.network.BoardTaskMoveWire
import com.johnsontech.kanbantasker.core.network.KanbanApiService
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class BoardTaskMoveWriterTest {
    private val api = mockk<KanbanApiService>()
    private val writer = BoardTaskMoveWriter(api)
    private val intent = BoardTaskMove(2, 8, 4, " Done ", "100", "move-8", beforeTaskId = 9, afterTaskId = 7)
    private val task = KanbanTask(8, 2, "Task", category = " Done ", positionKey = 150)
    private val receipt = MoveTaskResult(task, listOf(TaskOrder(8, task.category, 150)), intent.clientMoveId, "107")

    @Test fun `rebalance is a committed receipt not an uncertain write to repeat`() =
        runTest {
            val response = receipt.copy(requiresColumnRefresh = true)
            coEvery { api.moveBoardTask(1, 8, any()) } returns response
            assertSame(response, writer.move(1, intent) {})
            coVerify(exactly = 1) { api.moveBoardTask(any(), any(), any()) }
            coVerify(exactly = 0) { api.boardTaskSummaryPage(any(), any()) }
        }

    @Test fun `guarded mutation sends once and preserves exact names neighbors and actual revision`() =
        runTest {
            coEvery { api.moveBoardTask(1, 8, any()) } answers {
                assertEquals(BoardTaskMoveWire(4, " Done ", "100", "move-8", 9, 7), thirdArg<BoardTaskMoveWire>())
                receipt
            }
            var checks = 0
            assertSame(receipt, writer.move(1, intent) { checks++ })
            assertEquals(2, checks)
            coVerify(exactly = 1) { api.moveBoardTask(any(), any(), any()) }
            coVerify(exactly = 0) { api.moveTask(any(), any(), any()) }
            coVerify(exactly = 0) { api.boardTaskSummaryPage(any(), any()) }
            coVerify(exactly = 0) { api.taskCatalogPage(any(), any(), any(), any(), any(), any()) }
        }

    @Test fun `moving an archived card requires preserved archive status without another wire field`() =
        runTest {
            val archivedIntent = intent.copy(isArchived = true)
            val archivedReceipt = receipt.copy(task = task.copy(isArchived = true))
            coEvery { api.moveBoardTask(1, 8, any()) } returns archivedReceipt
            assertSame(archivedReceipt, writer.move(1, archivedIntent) {})
            coVerify(exactly = 1) { api.moveBoardTask(1, 8, BoardTaskMoveWire(4, " Done ", "100", "move-8", 9, 7)) }
            coEvery { api.moveBoardTask(1, 8, any()) } returns receipt
            assertTrue(runCatching { writer.move(1, archivedIntent) {} }.isFailure)
            coVerify(exactly = 0) { api.moveTask(any(), any(), any()) }
        }

    @Test fun `invalid intent never reaches transport`() =
        runTest {
            val invalid =
                listOf(
                    intent.copy(effectiveColumnId = 0),
                    intent.copy(collectionVersion = "legacy"),
                    intent.copy(collectionVersion = "-1"),
                    intent.copy(collectionVersion = "+100"),
                    intent.copy(collectionVersion = " 100"),
                    intent.copy(clientMoveId = ""),
                    intent.copy(beforeTaskId = 8),
                    intent.copy(beforeTaskId = 7),
                    intent.copy(afterTaskId = -1),
                )
            invalid.forEach { assertTrue(runCatching { writer.move(1, it) {} }.isFailure) }
            coVerify(exactly = 0) { api.moveBoardTask(any(), any(), any()) }
        }

    @Test fun `missing stale and mismatched receipts are never treated as an acknowledgement`() =
        runTest {
            val invalid =
                listOf(
                    receipt.copy(collectionVersion = null),
                    receipt.copy(collectionVersion = "100"),
                    receipt.copy(collectionVersion = "legacy"),
                    receipt.copy(collectionVersion = "+107"),
                    receipt.copy(clientMoveId = "other-move"),
                    receipt.copy(task = task.copy(id = 99)),
                    receipt.copy(task = task.copy(boardId = 99)),
                    receipt.copy(task = task.copy(category = "Done")),
                    receipt.copy(task = task.copy(isArchived = true)),
                    receipt.copy(affectedTasks = emptyList()),
                    receipt.copy(affectedTasks = receipt.affectedTasks + receipt.affectedTasks),
                    receipt.copy(affectedTasks = listOf(TaskOrder(8, task.category, 151))),
                )
            invalid.forEach { response ->
                coEvery { api.moveBoardTask(1, 8, any()) } returns response
                assertTrue(runCatching { writer.move(1, intent) {} }.isFailure)
            }
            coVerify(exactly = invalid.size) { api.moveBoardTask(any(), any(), any()) }
            coVerify(exactly = 0) { api.moveTask(any(), any(), any()) }
        }

    @Test fun `authority changed after server write discards response without retry or reload`() =
        runTest {
            var current = true
            coEvery { api.moveBoardTask(1, 8, any()) } answers {
                current = false
                receipt
            }
            assertTrue(runCatching { writer.move(1, intent) { check(current) } }.isFailure)
            coVerify(exactly = 1) { api.moveBoardTask(any(), any(), any()) }
            coVerify(exactly = 0) { api.boardTaskSummaryPage(any(), any()) }
        }

    @Test fun `uncertain transport failure propagates without write replay`() =
        runTest {
            coEvery { api.moveBoardTask(1, 8, any()) } throws java.io.IOException("Held response lost")
            assertTrue(runCatching { writer.move(1, intent) {} }.isFailure)
            coVerify(exactly = 1) { api.moveBoardTask(any(), any(), any()) }
            coVerify(exactly = 0) { api.moveTask(any(), any(), any()) }
        }
}

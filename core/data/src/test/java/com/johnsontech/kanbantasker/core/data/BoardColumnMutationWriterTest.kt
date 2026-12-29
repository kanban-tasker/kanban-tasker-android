package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.model.BoardColumnMutation
import com.johnsontech.kanbantasker.core.model.BoardColumnPosition
import com.johnsontech.kanbantasker.core.model.KanbanColumn
import com.johnsontech.kanbantasker.core.network.BoardColumnMutationRequests
import com.johnsontech.kanbantasker.core.network.BoardColumnMutationWire
import com.johnsontech.kanbantasker.core.network.KanbanApiService
import io.mockk.Called
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.confirmVerified
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BoardColumnMutationWriterTest {
    private val api = mockk<KanbanApiService>()
    private val writer = BoardColumnMutationWriter(api)
    private val column = KanbanColumn(4, 2, " Review ", 200, maxTaskLimit = 20, isCompleted = true)

    @Test fun `create appends server-side and update preserves metadata with one write and no reads`() =
        runTest {
            val create = BoardColumnMutation.Write(column.copy(id = 0), "100")
            coEvery { api.writeBoardColumn(1, 2, any()) } returns BoardColumnMutationWire(column, "107")
            var checks = 0
            assertEquals(column, writer.mutate(1, create) { checks++ }.column)
            assertEquals(2, checks)
            coVerify(exactly = 1) {
                api.writeBoardColumn(1, 2, BoardColumnMutationRequests.Write(create.column.copy(width = 260.0), "100"))
            }
            coEvery { api.writeBoardColumn(1, 2, any()) } returns BoardColumnMutationWire(column, "110")
            assertEquals("110", writer.mutate(1, BoardColumnMutation.Write(column, "107")) {}.collectionVersion)
            coVerify(exactly = 1) {
                api.writeBoardColumn(1, 2, BoardColumnMutationRequests.Write(column.copy(width = 260.0), "107"))
            }
            confirmVerified(api)
        }

    @Test fun `position and remove preserve real ids revision neighbors and explicit delete policy`() =
        runTest {
            val position = BoardColumnMutation.Position(2, BoardColumnPosition(4, beforeColumnId = 9, afterColumnId = 7), "100")
            coEvery { api.positionBoardColumn(1, 2, 4, any()) } returns BoardColumnMutationWire(column, "105")
            assertEquals(column, writer.mutate(1, position) {}.column)
            coVerify(exactly = 1) { api.positionBoardColumn(1, 2, 4, BoardColumnMutationRequests.Position("100", 9, 7)) }
            coEvery { api.removeBoardColumn(1, 2, 4, any()) } returns BoardColumnMutationWire(null, "106")
            assertEquals(null, writer.mutate(1, BoardColumnMutation.Remove(2, 4, true, "105")) {}.column)
            coVerify(exactly = 1) { api.removeBoardColumn(1, 2, 4, BoardColumnMutationRequests.Remove("105", true)) }
            confirmVerified(api)
        }

    @Test fun `bounded atomic order sends intents not a complete column catalog`() =
        runTest {
            val moves = (1..100).map { BoardColumnPosition(it, beforeColumnId = 1000) }
            coEvery { api.orderBoardColumns(1, 2, any()) } returns BoardColumnMutationWire(null, "101")
            writer.mutate(1, BoardColumnMutation.Order(2, moves, "100")) {}
            coVerify(exactly = 1) {
                api.orderBoardColumns(
                    1,
                    2,
                    BoardColumnMutationRequests.Order(
                        "100",
                        moves.map {
                            BoardColumnMutationRequests.Move(it.columnId, it.beforeColumnId)
                        },
                    ),
                )
            }
            confirmVerified(api)
        }

    @Test fun `invalid metadata revisions neighbors and oversized orders never reach transport`() =
        runTest {
            val invalid =
                listOf(
                    BoardColumnMutation.Write(column.copy(id = -1), "100"),
                    BoardColumnMutation.Write(column.copy(columnName = " "), "100"),
                    BoardColumnMutation.Write(column.copy(width = Double.NaN), "100"),
                    BoardColumnMutation.Write(column, "+100"),
                    BoardColumnMutation.Write(column, "-1"),
                    BoardColumnMutation.Write(column, ""),
                    BoardColumnMutation.Position(2, BoardColumnPosition(4, beforeColumnId = 4), "100"),
                    BoardColumnMutation.Position(2, BoardColumnPosition(4, 9, 9), "100"),
                    BoardColumnMutation.Position(2, BoardColumnPosition(4, 9, direction = 1), "100"),
                    BoardColumnMutation.Position(2, BoardColumnPosition(4, direction = 0), "100"),
                    BoardColumnMutation.Position(2, BoardColumnPosition(4), "100"),
                    BoardColumnMutation.Remove(2, 0, true, "100"),
                    BoardColumnMutation.Order(2, emptyList(), "100"),
                    BoardColumnMutation.Order(2, List(101) { BoardColumnPosition(it + 1, direction = 1) }, "100"),
                )
            invalid.forEach { assertTrue(runCatching { writer.mutate(1, it) {} }.isFailure) }
            coVerify { api wasNot Called }
        }

    @Test fun `stale malformed wrong identity and unexpected records cannot acknowledge a mutation`() =
        runTest {
            val intent = BoardColumnMutation.Write(column, "100")
            val invalid =
                listOf(
                    BoardColumnMutationWire(column, "100"),
                    BoardColumnMutationWire(column, "+101"),
                    BoardColumnMutationWire(column.copy(boardId = 3), "101"),
                    BoardColumnMutationWire(column.copy(id = 5), "101"),
                    BoardColumnMutationWire(column.copy(columnName = ""), "101"),
                    BoardColumnMutationWire(null, "101"),
                )
            invalid.forEach {
                coEvery { api.writeBoardColumn(1, 2, any()) } returns it
                assertTrue(runCatching { writer.mutate(1, intent) {} }.isFailure)
            }
            coEvery { api.removeBoardColumn(1, 2, 4, any()) } returns BoardColumnMutationWire(column, "101")
            assertTrue(runCatching { writer.mutate(1, BoardColumnMutation.Remove(2, 4, false, "100")) {} }.isFailure)
            coVerify(exactly = invalid.size) { api.writeBoardColumn(1, 2, any()) }
            coVerify(exactly = 1) { api.removeBoardColumn(1, 2, 4, any()) }
            confirmVerified(api)
        }

    @Test fun `authority loss after write discards receipt without reissue or recovery reads`() =
        runTest {
            var current = true
            coEvery { api.writeBoardColumn(1, 2, any()) } answers {
                current = false
                BoardColumnMutationWire(column, "101")
            }
            assertTrue(runCatching { writer.mutate(1, BoardColumnMutation.Write(column, "100")) { check(current) } }.isFailure)
            coVerify(exactly = 1) { api.writeBoardColumn(1, 2, any()) }
            confirmVerified(api)
        }
}

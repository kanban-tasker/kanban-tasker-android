package com.johnsontech.kanbantasker.feature.boards

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.BoardTaskPageRepository
import com.johnsontech.kanbantasker.core.model.BoardTaskMove
import com.johnsontech.kanbantasker.core.model.BoardTaskPageQuery
import com.johnsontech.kanbantasker.core.model.BoardTaskSummary
import com.johnsontech.kanbantasker.core.model.BoardTaskSummaryPage
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.CollectionPage
import com.johnsontech.kanbantasker.core.model.KanbanTask
import com.johnsontech.kanbantasker.core.model.MoveTaskResult
import com.johnsontech.kanbantasker.core.model.TagDisplay
import com.johnsontech.kanbantasker.core.model.TaskOrder
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class BoardTaskMoveProjectionTest {
    private val owner = CollectionOwner("development", 7, 2, 3)
    private val selection = BoardTaskWindowSelection(owner, 1, 2)

    @Test
    fun `move receipts reconcile metadata and old receipts retain confirmed colors`() {
        val confirmed = listOf(TagDisplay(3, "Exact", 5, "Exact", "#123456"))
        val original = summary(1, "Open").copy(tags = "Exact", tagDisplay = confirmed)
        val intent = BoardTaskMove(2, 1, 4, "Review", "100", "move")
        val legacy = receipt(intent, 999)

        val legacyMoved = BoardTaskMoveProjectionInput(3, intent, legacy, original).moved
        assertEquals("Exact", legacyMoved.tags)
        assertEquals(confirmed, legacyMoved.tagDisplay)

        val changed = listOf(confirmed.single().copy(colorHex = "#ABCDEF"))
        val current = legacy.copy(task = legacy.task.copy(tags = "Exact", tagDisplay = changed))
        assertEquals(changed, BoardTaskMoveProjectionInput(3, intent, current, original).moved.tagDisplay)

        val renamed = legacy.copy(task = legacy.task.copy(tags = "Changed"))
        val renamedMoved = BoardTaskMoveProjectionInput(3, intent, renamed, original).moved
        assertEquals("Changed", renamedMoved.tags)
        assertNull(renamedMoved.tagDisplay)

        val cleared = legacy.copy(task = legacy.task.copy(tags = null, tagDisplay = emptyList()))
        val clearedMoved = BoardTaskMoveProjectionInput(3, intent, cleared, original).moved
        assertEquals("", clearedMoved.tags)
        assertEquals(emptyList<TagDisplay>(), clearedMoved.tagDisplay)
    }

    @Test fun `server rebalance refuses rank projection without changing either window`() {
        val sourceRows = (1..50).map { summary(it, "Open") }
        val targetRows = (1001..1050).map { summary(it, "Review") }
        val intent = BoardTaskMove(2, 1, 4, "Review", "100", "move", beforeTaskId = 1001)
        val original = mapOf(3 to context(3, sourceRows), 4 to context(4, targetRows))
        val receipt = receipt(intent, 999).copy(requiresColumnRefresh = true)

        assertNull(BoardTaskMoveProjection.create(3, intent, receipt, original))
        assertSame(sourceRows, original.getValue(3).state.items)
        assertSame(targetRows, original.getValue(4).state.items)
        assertEquals("100", original.getValue(3).state.collectionVersion)
        assertEquals("100", original.getValue(4).state.collectionVersion)
    }

    @Test fun `six hundred distinct confirmed moves stay bounded without per move GETs`() =
        runTest {
            val source = Source()
            val windows = open(source)
            repeat(600) { index ->
                val from =
                    windows.state.value.columns
                        .getValue(3)
                val to =
                    windows.state.value.columns
                        .getValue(4)
                windows.rememberViewport(
                    3,
                    from.token,
                    BoardTaskViewport(
                        from.window.items
                            .first()
                            .id,
                        11,
                    ),
                )
                windows.rememberViewport(
                    4,
                    to.token,
                    BoardTaskViewport(
                        to.window.items
                            .first()
                            .id,
                        13,
                    ),
                )
                val intent =
                    source.intent(
                        from.window.items
                            .first()
                            .id,
                        to.window.items
                            .first()
                            .id,
                        index,
                    )
                val reads = source.requests.size
                assertTrue(windows.acknowledgeMove(selection, 3, intent, source.commit(intent)))
                runCurrent()
                assertEquals(reads, source.requests.size)
                assertMoved(windows, index, intent.taskId, source.version)
                if (windows.state.value.columns
                        .getValue(3)
                        .window.items.size < 25
                ) {
                    windows.more(3, from.token)
                    runCurrent()
                }
            }
            assertTrue(source.requests.size < 30)
            assertTrue(source.requests.drop(2).all { it.cursor == null && it.anchorTaskId != null })
            windows.dispose()
        }

    @Test fun `old noncancellable page cannot undo a committed move and continuation uses a real new revision anchor`() =
        runTest {
            val source = Source()
            val windows = open(source)
            val from =
                windows.state.value.columns
                    .getValue(3)
            val to =
                windows.state.value.columns
                    .getValue(4)
            val hold = CompletableDeferred<Unit>()
            source.hold = hold
            windows.more(3, from.token)
            runCurrent()
            val intent =
                source.intent(
                    from.window.items
                        .first()
                        .id,
                    to.window.items
                        .first()
                        .id,
                    1,
                )
            assertTrue(windows.acknowledgeMove(selection, 3, intent, source.commit(intent)))
            val projected =
                windows.state.value.columns
                    .getValue(3)
                    .window
            source.hold = null
            hold.complete(Unit)
            runCurrent()
            assertEquals(
                projected,
                windows.state.value.columns
                    .getValue(3)
                    .window,
            )
            windows.more(3, from.token)
            runCurrent()
            assertNull(source.requests.last().cursor)
            assertEquals(projected.items.last().id, source.requests.last().anchorTaskId)
            assertFalse(
                windows.state.value.columns
                    .getValue(3)
                    .window.items
                    .any { it.id == intent.taskId },
            )
            assertEquals(
                source.version.toString(),
                windows.state.value.columns
                    .getValue(3)
                    .window.collectionVersion,
            )
            windows.dispose()
        }

    @Test fun `pinned target that cannot retain dropped task refuses both columns atomically`() {
        val sourceRows = (1..50).map { summary(it, "Open") }
        val targetRows = (1001..1300).map { summary(it, "Review") }
        val intent = BoardTaskMove(2, 1, 4, "Review", "100", "move", beforeTaskId = 1001)
        val receipt = receipt(intent, 1001L * 1024 - 512)
        val original =
            mapOf(
                3 to context(3, sourceRows),
                4 to context(4, targetRows).copy(viewport = BoardTaskViewport(1300, 17), pins = setOf(1001)),
            )
        assertNull(BoardTaskMoveProjection.create(3, intent, receipt, original))
        assertSame(sourceRows, original.getValue(3).state.items)
        assertSame(targetRows, original.getValue(4).state.items)
    }

    @Test fun `malformed receipts unrelated category changes and missing neighbors never project`() {
        val intent = BoardTaskMove(2, 1, 4, "Review", "100", "move", beforeTaskId = 1001)
        val windows = mapOf(3 to context(3, (1..50).map { summary(it, "Open") }), 4 to context(4, listOf(summary(1001, "Review"))))
        val valid = receipt(intent, 999)
        val invalid =
            listOf(
                valid.copy(clientMoveId = "other"),
                valid.copy(collectionVersion = "100"),
                valid.copy(collectionVersion = null),
                valid.copy(collectionVersion = "+107"),
                valid.copy(task = valid.task.copy(boardId = 99)),
                valid.copy(affectedTasks = valid.affectedTasks + TaskOrder(2, "Other column", 2)),
                valid.copy(affectedTasks = valid.affectedTasks + valid.affectedTasks),
            )
        invalid.forEach { assertNull(BoardTaskMoveProjection.create(3, intent, it, windows)) }
        assertNull(BoardTaskMoveProjection.create(3, intent.copy(isArchived = true), valid, windows))
        assertNull(BoardTaskMoveProjection.create(3, intent.copy(beforeTaskId = 1999), valid, windows))
        assertNull(
            BoardTaskMoveProjection.create(
                3,
                intent,
                valid,
                windows + (4 to windows.getValue(4).copy(query = BoardTaskPageQuery(2, 4, query = "filtered"))),
            ),
        )
    }

    @Test fun `same column receipt updates rebalanced ranks without changing count or requesting scroll restore`() {
        val rows = (1..50).map { summary(it, "Open") }
        val before = context(3, rows).copy(state = context(3, rows).state.copy(restore = BoardTaskViewport(25, 17), restoreVersion = 4))
        val intent = BoardTaskMove(2, 1, 3, "Open", "100", "move", afterTaskId = 25)
        val valid =
            receipt(
                intent,
                25L * 1024 + 512,
            ).copy(affectedTasks = listOf(TaskOrder(1, "Open", 25L * 1024 + 512), TaskOrder(2, "Open", 2200)))
        val after = requireNotNull(BoardTaskMoveProjection.create(3, intent, valid, mapOf(3 to before))).getValue(3)
        assertEquals(1000, after.totalCount)
        assertEquals(before.state.restore, after.restore)
        assertEquals(4L, after.restoreVersion)
        assertEquals(2200L, after.items.single { it.id == 2 }.positionKey)
        assertEquals(25, after.items.indexOfFirst { it.id == 26 })
        assertSame(rows[2], after.items.single { it.id == 3 })
    }

    @Test fun `immediate collectors see only the complete source and destination receipt`() =
        runTest {
            val source = Source()
            val immediate = CoroutineScope(backgroundScope.coroutineContext + UnconfinedTestDispatcher(testScheduler))
            val windows = BoardTaskWindows(source, immediate)
            windows.activate(selection, setOf(3, 4))
            val published = mutableListOf<BoardTaskWindowsState>()
            val observation = immediate.launch { windows.state.collect { published.add(it) } }
            published.clear()
            val intent = source.intent(1, 1001, 1)
            assertTrue(windows.acknowledgeMove(selection, 3, intent, source.commit(intent)))
            assertEquals(1, published.size)
            val final = published.single().columns
            assertEquals("107", final.getValue(3).window.collectionVersion)
            assertEquals("107", final.getValue(4).window.collectionVersion)
            assertEquals(1, final.values.sumOf { it.window.items.count { row -> row.id == 1 } })
            observation.cancel()
            windows.dispose()
        }

    @Test fun `confirmed write does not erase an active read cooldown`() {
        val intent = BoardTaskMove(2, 1, 4, "Review", "100", "move", beforeTaskId = 1001)
        val from = context(3, (1..50).map { summary(it, "Open") })
        val error = AppError.RateLimited(500)
        val paused = from.copy(state = from.state.copy(error = error, retryNotBeforeMillis = 900))
        val target = context(4, listOf(summary(1001, "Review")))
        val projected = requireNotNull(BoardTaskMoveProjection.create(3, intent, receipt(intent, 999), mapOf(3 to paused, 4 to target)))
        assertSame(error, projected.getValue(3).error)
        assertEquals(900L, projected.getValue(3).retryNotBeforeMillis)
        assertFalse(projected.getValue(3).canRead(899))
        assertTrue(projected.getValue(3).canRead(900))
    }

    @Test fun `replacement owner and released target cannot accept old receipt`() =
        runTest {
            val source = Source()
            val windows = open(source)
            val intent = source.intent(1, 1001, 1)
            val receipt = source.commit(intent)
            windows.activate(selection, setOf(3) + (10..16))
            assertFalse(windows.acknowledgeMove(selection, 3, intent, receipt))
            windows.activate(selection.copy(owner = owner.copy(accessGeneration = 4)), setOf(3, 4))
            assertFalse(windows.acknowledgeMove(selection, 3, intent, receipt))
            windows.dispose()
        }

    private fun assertMoved(
        windows: BoardTaskWindows,
        index: Int,
        taskId: Int,
        version: Long,
    ) {
        val columns = windows.state.value.columns
        assertEquals(1000 - index - 1, columns.getValue(3).window.totalCount)
        assertEquals(1000 + index + 1, columns.getValue(4).window.totalCount)
        assertEquals(1, columns.values.sumOf { it.window.items.count { row -> row.id == taskId } })
        columns.values.forEach {
            assertTrue(it.window.items.size <= 300)
            assertNull(it.window.error)
            assertEquals(version.toString(), it.window.collectionVersion)
        }
    }

    private fun TestScope.open(source: Source): BoardTaskWindows {
        val windows = BoardTaskWindows(source, backgroundScope)
        windows.activate(selection, setOf(3, 4))
        runCurrent()
        return windows
    }

    private fun context(
        columnId: Int,
        rows: List<BoardTaskSummary>,
    ) = BoardTaskWindowMoveContext(
        BoardTaskPageQuery(2, columnId),
        BoardTaskWindowState(rows, 1000, "100", loaded = true),
        null,
        emptySet(),
    )

    private fun receipt(
        intent: BoardTaskMove,
        position: Long,
    ) = MoveTaskResult(
        KanbanTask(intent.taskId, 2, "Task", category = intent.category, positionKey = position),
        listOf(TaskOrder(intent.taskId, intent.category, position)),
        intent.clientMoveId,
        "107",
    )

    private inner class Source : BoardTaskPageRepository {
        override val collectionOwner = MutableStateFlow<CollectionOwner?>(owner)
        val requests = mutableListOf<BoardTaskPageQuery>()
        var hold: CompletableDeferred<Unit>? = null
        var version = 100L
        private val rows = mutableMapOf(3 to (1..1000).map { summary(it, "Open") }, 4 to (1001..2000).map { summary(it, "Review") })
        private val issued = mutableMapOf<String, Int>()

        fun intent(
            taskId: Int,
            before: Int,
            sequence: Int,
        ) = BoardTaskMove(2, taskId, 4, "Review", version.toString(), "move-$sequence", beforeTaskId = before)

        fun commit(intent: BoardTaskMove): MoveTaskResult {
            assertEquals(version.toString(), intent.collectionVersion)
            val task = rows.getValue(3).single { it.id == intent.taskId }
            val position = rows.getValue(4).single { it.id == intent.beforeTaskId }.positionKey - 1024
            rows[3] = rows.getValue(3).filter { it.id != task.id }
            rows[4] = (rows.getValue(4) + task.copy(category = "Review", positionKey = position)).sortedBy { it.positionKey }
            version += 7 // Never assume a rebalance advances the revision by exactly one.
            return receipt(intent, position).copy(collectionVersion = version.toString())
        }

        override suspend fun page(
            workspaceId: Int,
            query: BoardTaskPageQuery,
            expectedOwner: CollectionOwner,
        ): Outcome<BoardTaskSummaryPage> {
            requests.add(query)
            val all = rows.getValue(query.effectiveColumnId)
            val start =
                query.cursor?.let { issued.getValue(it) } ?: query.anchorTaskId?.let { anchor -> all.indexOfFirst { it.id == anchor } } ?: 0
            val items = all.drop(start).take(50)
            val next = if (start + items.size < all.size) "v$version-${issued.size}".also { issued[it] = start + items.size } else null
            val result = BoardTaskSummaryPage(CollectionPage(items, next, version.toString(), all.size), query.anchorTaskId != null)
            hold?.let { withContext(NonCancellable) { it.await() } }
            return Outcome.Success(result)
        }
    }

    private fun summary(
        id: Int,
        category: String,
    ) = BoardTaskSummary(
        id,
        2,
        "Task $id",
        "preview",
        category,
        id.toLong() * 1024,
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

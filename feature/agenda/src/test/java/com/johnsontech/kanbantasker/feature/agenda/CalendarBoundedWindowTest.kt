package com.johnsontech.kanbantasker.feature.agenda

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.CalendarPageRepository
import com.johnsontech.kanbantasker.core.model.CalendarPageQuery
import com.johnsontech.kanbantasker.core.model.CalendarPageRead
import com.johnsontech.kanbantasker.core.model.CalendarPageSummary
import com.johnsontech.kanbantasker.core.model.CalendarTaskPageQuery
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.CollectionPage
import com.johnsontech.kanbantasker.core.model.InstantValue
import com.johnsontech.kanbantasker.core.model.KanbanTask
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth

@OptIn(ExperimentalCoroutinesApi::class)
class CalendarBoundedWindowTest {
    @Test
    fun `thousand rows remain reachable both ways with bounded retained summaries and full counts`() =
        runTest {
            val repo = CalendarWindowFixture()
            val state = calendarWindowState()
            val loader = CalendarPagedLoader(repo, this, state)
            loader.load(1)
            runCurrent()
            traverseCalendarWindow(loader, state, false)
            assertEquals(
                1000,
                state.value.agenda!!
                    .tasks
                    .last()
                    .id,
            )
            assertFalse(state.value.pagedContent!!.hasMore)
            assertTrue(state.value.pagedContent!!.hasEarlier)
            assertTrue(
                state.value.agenda!!
                    .tasks
                    .any { it.finishedAt != null },
            )
            traverseCalendarWindow(loader, state, true)
            assertEquals(
                1,
                state.value.agenda!!
                    .tasks
                    .first()
                    .id,
            )
            assertFalse(state.value.pagedContent!!.hasEarlier)
            assertTrue(state.value.pagedContent!!.hasMore)
            assertEquals(
                19,
                state.value.pagedContent!!
                    .summary.counts[CalendarWindowFixture.DATE.plusDays(1)],
            )
            loader.rememberViewport(
                state.value.agenda!!
                    .tasks
                    .last()
                    .id,
                -4,
            )
            loader.next()
            runCurrent()
            assertTrue(
                state.value.agenda!!
                    .tasks
                    .last()
                    .id > 300,
            )
            assertTrue(repo.calls.all { it.owner == CalendarWindowFixture.OWNER && it.query.workspaceId == 1 })
        }

    @Test
    fun `held forward page samples fast upward row and offset before eviction`() =
        runTest {
            val repo = CalendarWindowFixture()
            val state = calendarWindowState()
            val loader = CalendarPagedLoader(repo, this, state)
            loader.load(1)
            runCurrent()
            repeat(6) {
                loader.rememberViewport(
                    state.value.agenda!!
                        .tasks
                        .last()
                        .id,
                    -7,
                )
                loader.next()
                runCurrent()
            }
            val before = state.value.pagedContent!!
            val held = CompletableDeferred<Outcome<CollectionPage<KanbanTask>>>()
            repo.nextHook = { held.await() }
            loader.next()
            runCurrent()
            val visible = before.page.items[8].id
            loader.rememberViewport(visible, -23)
            held.complete(
                Outcome.Success(
                    repo.page(
                        before.page.items
                            .last()
                            .id,
                        null,
                    ),
                ),
            )
            runCurrent()
            val accepted = state.value.pagedContent!!
            assertEquals(visible, accepted.visibleTaskId)
            assertEquals(-23, accepted.visibleOffset)
            assertTrue(accepted.page.items.any { it.id == visible })
            assertTrue(accepted.page.items.size <= 300)
            assertTrue(accepted.hasMore)
        }

    @Test
    fun `many refreshes queue one latest read behind held continuation`() =
        runTest {
            val repo = CalendarWindowFixture()
            val state = calendarWindowState()
            val loader = CalendarPagedLoader(repo, this, state)
            loader.load(1)
            runCurrent()
            val held = CompletableDeferred<Outcome<CollectionPage<KanbanTask>>>()
            repo.nextHook = { held.await() }
            loader.next()
            runCurrent()
            repeat(20) { loader.load(1) }
            assertEquals(1, repo.reads)
            loader.rememberViewport(10, -13)
            held.complete(Outcome.Success(repo.page(50, null)))
            repo.nextHook = null
            runCurrent()
            assertEquals(2, repo.reads)
            assertEquals(10, state.value.pagedContent!!.visibleTaskId)
            assertEquals(-13, state.value.pagedContent!!.visibleOffset)
            assertFalse(state.value.loading)
        }

    @Test
    fun `same workspace account loss retires rows and stale held refill cannot publish`() =
        runTest {
            val owners = MutableStateFlow<CollectionOwner?>(CalendarWindowFixture.OWNER)
            val repo = CalendarWindowFixture(owners)
            val state = calendarWindowState()
            val loader = CalendarPagedLoader(repo, backgroundScope, state)
            loader.load(1)
            runCurrent()
            repeat(6) {
                loader.rememberViewport(
                    state.value.agenda!!
                        .tasks
                        .last()
                        .id,
                    0,
                )
                loader.next()
                runCurrent()
            }
            val held = CompletableDeferred<Outcome<CalendarPageRead>>()
            repo.readHook = { _, _ -> withContext(NonCancellable) { held.await() } }
            loader.load(1)
            runCurrent()
            val calls = repo.calls.size
            owners.value = null
            runCurrent()
            assertNull(state.value.agenda)
            assertNull(state.value.pagedContent)
            assertNull(state.value.calendarOwner)
            held.complete(Outcome.Success(repo.view(1)))
            runCurrent()
            assertNull(state.value.agenda)
            assertEquals(calls, repo.calls.size)
            repo.readHook = null
            val nextOwner = CalendarWindowFixture.OWNER.copy(accountId = 2, sessionGeneration = 2)
            owners.value = nextOwner
            runCurrent()
            assertEquals(nextOwner, state.value.calendarOwner)
            assertNotNull(state.value.agenda)
            assertEquals(nextOwner, repo.calls.last().owner)
        }

    @Test
    fun `ambiguous anchor not found followed by failed authority read clears protected state`() =
        runTest {
            for (error in listOf(AppError.Network("Unavailable"), AppError.RateLimited(1000), AppError.NotFound())) {
                val repo = CalendarWindowFixture()
                val state = calendarWindowState()
                val loader = CalendarPagedLoader(repo, this, state)
                loader.load(1)
                runCurrent()
                loader.rememberViewport(20, -3)
                repo.readHook = { anchor, _ -> Outcome.Failure(if (anchor != null) AppError.NotFound() else error) }
                loader.load(1)
                runCurrent()
                assertEquals(3, repo.reads)
                assertNull(state.value.agenda)
                assertNull(state.value.pagedContent)
            }
        }

    @Test
    fun `ordinary transient keeps usable rows but cooldown never holds another workspace data`() =
        runTest {
            val repo = CalendarWindowFixture()
            val state = calendarWindowState()
            val loader = CalendarPagedLoader(repo, this, state, nowMillis = { 0 })
            loader.load(1)
            runCurrent()
            repo.readHook = { _, _ -> Outcome.Failure(AppError.RateLimited(1000)) }
            loader.load(1)
            runCurrent()
            assertNotNull(state.value.agenda)
            loader.load(2)
            runCurrent()
            assertEquals(2, state.value.workspaceId)
            assertNull(state.value.agenda)
        }

    @Test
    fun `removed visible anchor recovers once without replay and reverse stays available after refresh seek`() =
        runTest {
            val repo = CalendarWindowFixture()
            val state = calendarWindowState()
            val loader = CalendarPagedLoader(repo, this, state)
            loader.load(1)
            runCurrent()
            loader.rememberViewport(20, -11)
            loader.load(1)
            runCurrent()
            assertEquals(
                20,
                state.value.agenda!!
                    .tasks
                    .first()
                    .id,
            )
            assertTrue(state.value.pagedContent!!.hasEarlier)
            repo.readHook = { anchor, _ -> if (anchor != null) Outcome.Failure(AppError.NotFound()) else null }
            loader.load(1)
            runCurrent()
            assertEquals(
                1,
                state.value.agenda!!
                    .tasks
                    .first()
                    .id,
            )
            assertFalse(state.value.pagedContent!!.hasEarlier)
            assertEquals(0, state.value.pagedContent!!.visibleOffset)
            assertEquals(4, repo.reads)
        }

    @Test
    fun `viewport edge choice is reversible and row key includes workspace and board`() {
        assertEquals(-1, calendarEdgeDirection(0, 5, 300, true, true))
        assertEquals(1, calendarEdgeDirection(280, 299, 300, true, true))
        assertEquals(0, calendarEdgeDirection(100, 110, 300, true, true))
        assertEquals(0, calendarEdgeDirection(0, 5, 300, false, true))
        assertFalse(calendarRowKey(calendarTask(1), 1) == calendarRowKey(calendarTask(1).copy(boardId = 2), 1))
        assertFalse(calendarRowKey(calendarTask(1), 1) == calendarRowKey(calendarTask(1).copy(workspaceId = 2), 2))
    }
}

private fun calendarWindowState() =
    MutableStateFlow(
        CalendarUiState(workspaceId = 1, selectedDate = CalendarWindowFixture.DATE, month = YearMonth.from(CalendarWindowFixture.DATE)),
    )

private fun calendarTask(id: Int) =
    KanbanTask(
        id = id,
        boardId = 1,
        workspaceId = 1,
        title = "Task $id",
        category = "Doing",
        finishedAt = if (id % 2 == 0) InstantValue(Instant.parse("2026-03-08T10:00:00Z")) else null,
    )

private class CalendarWindowFixture(
    override val collectionOwner: Flow<CollectionOwner?> = flowOf(OWNER),
) : CalendarPageRepository {
    data class Call(
        val query: CalendarPageQuery,
        val owner: CollectionOwner?,
    )

    val calls = mutableListOf<Call>()
    var reads = 0
    var readHook: (suspend (Int?, CollectionOwner?) -> Outcome<CalendarPageRead>?)? = null
    var nextHook: (suspend () -> Outcome<CollectionPage<KanbanTask>>)? = null

    override suspend fun read(
        query: CalendarPageQuery,
        date: LocalDate,
        anchorTaskId: Int?,
        expectedOwner: CollectionOwner?,
    ): Outcome<CalendarPageRead> {
        reads++
        calls.add(Call(query, expectedOwner))
        return readHook?.invoke(anchorTaskId, expectedOwner) ?: Outcome.Success(view(anchorTaskId ?: 1))
    }

    override suspend fun next(
        query: CalendarTaskPageQuery,
        expectedOwner: CollectionOwner?,
    ): Outcome<CollectionPage<KanbanTask>> {
        calls.add(Call(query.calendar, expectedOwner))
        return nextHook?.invoke() ?: Outcome.Success(page(query.cursor?.toInt() ?: query.anchorTaskId ?: 1, query.beforeTaskId))
    }

    fun view(anchor: Int) =
        CalendarPageRead.Paged(
            CalendarPageSummary(mapOf(DATE to 1000, DATE.plusDays(1) to 19), "v1"),
            page(anchor, null).copy(totalCount = 1000),
        )

    fun page(
        anchor: Int,
        before: Int?,
    ): CollectionPage<KanbanTask> {
        val start = if (before != null) (before - 50).coerceAtLeast(1) else anchor
        val end = if (before != null) before - 1 else (start + 49).coerceAtMost(1000)
        val more = if (before != null) start > 1 else end < 1000
        return CollectionPage((start..end).map(::calendarTask), if (more) (end + 1).toString() else null, "v1", 1000)
    }

    companion object {
        val OWNER = CollectionOwner("local", 1, 1, 1)
        val DATE = LocalDate.of(2026, 3, 8)
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
private fun TestScope.traverseCalendarWindow(
    loader: CalendarPagedLoader,
    state: MutableStateFlow<CalendarUiState>,
    preceding: Boolean,
) {
    repeat(25) {
        val rows =
            state.value.pagedContent!!
                .page.items
        val visible = if (preceding) rows.first().id else rows.last().id
        loader.rememberViewport(visible, -17)
        loader.next(preceding)
        runCurrent()
        val accepted = state.value.pagedContent!!
        assertTrue(accepted.page.items.size <= 300)
        assertEquals(1000, accepted.page.totalCount)
    }
}

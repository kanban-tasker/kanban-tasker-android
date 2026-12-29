package com.johnsontech.kanbantasker.feature.agenda

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.TodayPageRepository
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.CollectionPage
import com.johnsontech.kanbantasker.core.model.KanbanTask
import com.johnsontech.kanbantasker.core.model.TodayPageRead
import com.johnsontech.kanbantasker.core.model.TodayPageSummary
import com.johnsontech.kanbantasker.core.model.TodayTaskPageQuery
import com.johnsontech.kanbantasker.core.model.TodayTaskPageSection
import com.johnsontech.kanbantasker.core.model.TodayWindowAnchors
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.OffsetDateTime

@OptIn(ExperimentalCoroutinesApi::class)
class TodayWindowTest {
    @Test
    fun `both thousand-row streams remain bounded and reverse to their real origins`() =
        runTest {
            val fixture = TodayWindowFixture()
            val loader = TodayPagedLoader(fixture.repository, backgroundScope, fixture.state)
            runCurrent()
            for (kind in listOf(TodaySectionKind.DUE_TODAY, TodaySectionKind.OVERDUE)) {
                val section = requireNotNull(kind.pageSection())
                fixture.traverse(loader, kind, preceding = false) { runCurrent() }
                val tail = fixture.state.value.pagedContent!!
                assertEquals(1_000, tail.page(section).totalCount)
                assertFalse(tail.position(section).hasMore)
                assertTrue(tail.position(section).hasEarlier)
                fixture.traverse(loader, kind, preceding = true) { runCurrent() }
                val origin = fixture.state.value.pagedContent!!
                assertFalse(origin.position(section).hasEarlier)
                assertEquals(
                    if (section == TodayTaskPageSection.DUE) 1 else 10_001,
                    origin
                        .page(section)
                        .items
                        .first()
                        .id,
                )
            }
            assertTrue(fixture.requests.all { it.cursor == null })
            assertEquals(1, fixture.reads.size)
            assertEquals(1_000, fixture.state.value.presentation.metrics.today)
            assertEquals(1_000, fixture.state.value.presentation.metrics.overdue)
        }

    @Test
    fun `held forward read samples fast upward identity and pixel without evicting it`() =
        runTest {
            val fixture = TodayWindowFixture()
            val loader = TodayPagedLoader(fixture.repository, backgroundScope, fixture.state)
            runCurrent()
            repeat(6) {
                val content = fixture.state.value.pagedContent!!
                loader.rememberViewport(
                    TodaySectionKind.DUE_TODAY,
                    content.read.due.items
                        .last()
                        .id,
                    0,
                )
                loader.next(TodaySectionKind.DUE_TODAY)
                runCurrent()
            }
            val original =
                fixture.state.value.pagedContent!!
                    .read.due.items
            val held = CompletableDeferred<Outcome<CollectionPage<KanbanTask>>>()
            fixture.onNext = { held.await() }
            loader.next(TodaySectionKind.DUE_TODAY)
            runCurrent()
            loader.rememberViewport(TodaySectionKind.DUE_TODAY, original.first().id, -27)
            held.complete(Outcome.Success(fixture.page(fixture.requests.last())))
            runCurrent()
            val published = fixture.state.value.pagedContent!!
            assertTrue(
                published.read.due.items
                    .any { it.id == original.first().id },
            )
            assertEquals(original.first().id, published.position(TodayTaskPageSection.DUE).visibleTaskId)
            assertEquals(-27, published.position(TodayTaskPageSection.DUE).visibleOffset)
            assertTrue(published.position(TodayTaskPageSection.DUE).hasMore)
        }

    @Test
    fun `many forced refreshes queue one latest anchored paired read behind continuation`() =
        runTest {
            val fixture = TodayWindowFixture()
            val loader = TodayPagedLoader(fixture.repository, backgroundScope, fixture.state)
            runCurrent()
            val held = CompletableDeferred<Outcome<CollectionPage<KanbanTask>>>()
            fixture.onNext = { request -> if (request.cursor == null) held.await() else null }
            loader.next(TodaySectionKind.DUE_TODAY)
            runCurrent()
            repeat(20) { loader.load(true) }
            loader.rememberViewport(TodaySectionKind.DUE_TODAY, 45, -17)
            assertEquals(1, fixture.reads.size)
            assertEquals(1, fixture.requests.size)
            held.complete(Outcome.Success(fixture.page(fixture.requests.last())))
            runCurrent()
            assertEquals(2, fixture.reads.size)
            assertEquals(45, fixture.reads.last().due)
            assertEquals(
                -17,
                fixture.state.value.pagedContent!!
                    .position(TodayTaskPageSection.DUE)
                    .visibleOffset,
            )
            assertFalse(fixture.state.value.refreshing)
        }

    @Test
    fun `late old account cannot publish and owner loss retires owned presentation`() =
        runTest {
            val fixture = TodayWindowFixture()
            val loader = TodayPagedLoader(fixture.repository, backgroundScope, fixture.state)
            runCurrent()
            val held = CompletableDeferred<Outcome<CollectionPage<KanbanTask>>>()
            fixture.onNext = { withContext(NonCancellable) { held.await() } }
            loader.next(TodaySectionKind.DUE_TODAY)
            runCurrent()
            fixture.owner.value = null
            runCurrent()
            assertNull(fixture.state.value.agenda)
            held.complete(Outcome.Success(fixture.page(fixture.requests.last())))
            runCurrent()
            assertNull(fixture.state.value.pagedContent)
            assertNull(fixture.state.value.navigationIntent)
            fixture.owner.value = CollectionOwner("local", 2, 2, 2)
            runCurrent()
            assertNotNull(fixture.state.value.agenda)
        }

    @Test
    fun `civil day rollover fences held yesterday and refreshes current date offset`() =
        runTest {
            val fixture = TodayWindowFixture()
            var day = OffsetDateTime.parse("2026-03-08T00:00:00-05:00")
            val loader = TodayPagedLoader(fixture.repository, backgroundScope, fixture.state, dayStart = { day })
            runCurrent()
            val held = CompletableDeferred<Outcome<CollectionPage<KanbanTask>>>()
            fixture.onNext = { held.await() }
            loader.next(TodaySectionKind.DUE_TODAY)
            runCurrent()
            day = OffsetDateTime.parse("2026-03-09T00:00:00-04:00")
            held.complete(Outcome.Success(fixture.page(fixture.requests.last())))
            runCurrent()
            assertEquals(
                day,
                fixture.state.value.pagedContent!!
                    .query.dayStart,
            )
            assertEquals(
                50,
                fixture.state.value.pagedContent!!
                    .read.due.items.size,
            )
            assertEquals(2, fixture.reads.size)
        }

    @Test
    fun `ambiguous anchor404 requires fresh authority and failed proof clears both streams`() =
        runTest {
            for (proof in listOf(AppError.Access("Denied"), AppError.Network("Unconfirmed"), AppError.RateLimited(1_000, "Busy"))) {
                val fixture = TodayWindowFixture()
                val loader = TodayPagedLoader(fixture.repository, backgroundScope, fixture.state)
                runCurrent()
                fixture.onNext = { Outcome.Failure(AppError.NotFound("Missing")) }
                fixture.readFailure = proof
                loader.next(TodaySectionKind.DUE_TODAY)
                runCurrent()
                assertEquals(2, fixture.reads.size)
                assertNull(fixture.state.value.agenda)
                assertNull(fixture.state.value.pagedContent)
            }
        }

    @Test
    fun `ordinary transient retains both streams and one409 rebase does not replay reads forever`() =
        runTest {
            val fixture = TodayWindowFixture()
            val loader = TodayPagedLoader(fixture.repository, backgroundScope, fixture.state)
            runCurrent()
            fixture.onNext = { Outcome.Failure(AppError.Network("Offline")) }
            loader.next(TodaySectionKind.OVERDUE)
            runCurrent()
            assertEquals(
                50,
                fixture.state.value.agenda!!
                    .overdue.size,
            )
            loader.load(true)
            runCurrent()
            fixture.onNext = { Outcome.Failure(todayChanged()) }
            loader.next(TodaySectionKind.DUE_TODAY)
            runCurrent()
            assertEquals(3, fixture.reads.size)
            loader.next(TodaySectionKind.DUE_TODAY)
            runCurrent()
            assertEquals(3, fixture.reads.size)
            assertTrue(
                fixture.state.value.pagedContent!!
                    .invalidated,
            )
            fixture.readFailure = AppError.Network("Offline")
            loader.load(true)
            runCurrent()
            assertTrue(requireNotNull(fixture.state.value.pagedContent).invalidated)
        }

    @Test
    fun `rate cooldown blocks repeated actions but not a new workspace owner`() =
        runTest {
            val fixture = TodayWindowFixture()
            var now = 0L
            val loader = TodayPagedLoader(fixture.repository, backgroundScope, fixture.state, nowMillis = { now })
            runCurrent()
            fixture.onNext = { Outcome.Failure(AppError.RateLimited(1_000, "Busy")) }
            loader.next(TodaySectionKind.DUE_TODAY)
            runCurrent()
            repeat(10) {
                loader.load(true)
                loader.next(TodaySectionKind.DUE_TODAY)
            }
            assertEquals(1, fixture.reads.size)
            fixture.state.value = fixture.state.value.copy(selectedWorkspaceId = 2)
            loader.load(false)
            runCurrent()
            assertEquals(2, fixture.reads.size)
            now = 1_001
            loader.load(true)
            runCurrent()
            assertEquals(3, fixture.reads.size)
        }

    @Test
    fun `held paired refresh follows newer upward bookmark with one queued bounded read`() =
        runTest {
            val fixture = TodayWindowFixture()
            val loader = TodayPagedLoader(fixture.repository, backgroundScope, fixture.state)
            runCurrent()
            repeat(6) {
                val tail =
                    fixture.state.value.pagedContent!!
                        .read.due.items
                        .last()
                        .id
                loader.rememberViewport(TodaySectionKind.DUE_TODAY, tail, 0)
                loader.next(TodaySectionKind.DUE_TODAY)
                runCurrent()
            }
            val head =
                fixture.state.value.pagedContent!!
                    .read.due.items
                    .first()
                    .id
            loader.rememberViewport(TodaySectionKind.DUE_TODAY, 250, -11)
            val held = CompletableDeferred<Outcome<TodayPageRead>>()
            fixture.onRead = { anchors -> if (anchors.due == 250) held.await() else null }
            loader.load(true)
            runCurrent()
            loader.rememberViewport(TodaySectionKind.DUE_TODAY, head, -23)
            held.complete(
                Outcome.Success(
                    fixture.view(
                        fixture.state.value.pagedContent!!
                            .query,
                        TodayWindowAnchors(due = 250, overdue = 10_001),
                    ),
                ),
            )
            runCurrent()
            assertEquals(3, fixture.reads.size)
            assertEquals(head, fixture.reads.last().due)
            val published = fixture.state.value.pagedContent!!
            assertEquals(head, published.position(TodayTaskPageSection.DUE).visibleTaskId)
            assertEquals(-23, published.position(TodayTaskPageSection.DUE).visibleOffset)
            assertTrue(published.read.due.items.size <= 300)
        }

    @Test
    fun `short refresh pages have a hard six-page budget per stream`() =
        runTest {
            val fixture = TodayWindowFixture()
            val query =
                com.johnsontech.kanbantasker.core.model.TodayPageQuery(
                    com.johnsontech.kanbantasker.core.model.AgendaScope.CURRENT,
                    1,
                    OffsetDateTime.parse("2026-03-08T00:00:00-05:00"),
                )
            val full = fixture.view(query, TodayWindowAnchors())
            val previous =
                TodayPagedContent(
                    query,
                    full.copy(
                        due =
                            full.due.copy(
                                items =
                                    (1..300).map {
                                        full.due.items
                                            .first()
                                            .copy(id = it)
                                    },
                            ),
                    ),
                )
            fixture.onRead = { Outcome.Success(full.copy(due = full.due.copy(items = full.due.items.take(1), nextCursor = "2"))) }
            fixture.onNext = { request ->
                val id = requireNotNull(request.cursor).toInt()
                Outcome.Success(
                    CollectionPage(
                        listOf(
                            full.due.items
                                .first()
                                .copy(id = id),
                        ),
                        (id + 1).toString(),
                        "v1",
                    ),
                )
            }
            val result = TodayWindowReader(fixture.repository).read(query, fixture.owner.value!!, previous) as Outcome.Success
            val read = result.value as TodayPageRead.Paged
            assertEquals(5, fixture.requests.size)
            assertEquals(6, read.due.items.size)
            assertEquals(1_000, read.due.totalCount)
        }

    @Test
    fun `proven missing anchor publishes fresh coherent counts without hiding other previews`() =
        runTest {
            val fixture = TodayWindowFixture()
            val loader = TodayPagedLoader(fixture.repository, backgroundScope, fixture.state)
            runCurrent()
            loader.rememberViewport(TodaySectionKind.DUE_TODAY, 25, -8)
            fixture.onNext = { Outcome.Failure(AppError.NotFound("Missing")) }
            loader.next(TodaySectionKind.DUE_TODAY)
            runCurrent()
            assertEquals(2, fixture.reads.size)
            assertEquals(TodayWindowAnchors(), fixture.reads.last())
            assertNotNull(fixture.state.value.agenda)
            assertEquals(1_000, fixture.state.value.presentation.metrics.today)
            assertFalse(
                fixture.state.value.pagedContent!!
                    .position(TodayTaskPageSection.DUE)
                    .hasEarlier,
            )
        }

    @Test
    fun `failed paired admission blocks both streams while independent section errors stay latched`() =
        runTest {
            val fixture = TodayWindowFixture()
            val loader = TodayPagedLoader(fixture.repository, backgroundScope, fixture.state)
            runCurrent()
            fixture.readFailure = AppError.Unexpected("Required contract unavailable")
            loader.load(true)
            runCurrent()
            repeat(3) {
                loader.next(TodaySectionKind.DUE_TODAY)
                loader.next(TodaySectionKind.OVERDUE)
            }
            runCurrent()
            assertTrue(fixture.requests.isEmpty())
            assertNotNull(requireNotNull(fixture.state.value.pagedContent).readFailure)
            assertEquals(
                50,
                fixture.state.value.agenda!!
                    .dueToday.size,
            )
            fixture.readFailure = null
            loader.load(true)
            runCurrent()
            fixture.onNext = { Outcome.Failure(AppError.Network("Offline")) }
            loader.next(TodaySectionKind.DUE_TODAY)
            runCurrent()
            loader.next(TodaySectionKind.OVERDUE)
            runCurrent()
            loader.next(TodaySectionKind.DUE_TODAY)
            runCurrent()
            assertEquals(2, fixture.requests.size)
            assertEquals(TodayTaskPageSection.entries.toSet(), requireNotNull(fixture.state.value.pagedContent).errors.keys)
        }

    @Test
    fun `qualified duplicate section keys are distinct and tall forward edge uses last visible`() {
        val row = KanbanTask(1, boardId = 2, workspaceId = 3, title = "Task", category = "Open")
        assertFalse(row.stableAgendaKey(TodaySectionKind.OVERDUE) == row.stableAgendaKey(TodaySectionKind.ATTENTION))
        assertEquals(1, calendarEdgeDirection(20, 49, 50, false, true))
        assertEquals(-1, calendarEdgeDirection(0, 25, 300, true, true))
    }
}

private class TodayWindowFixture {
    val repository = mockk<TodayPageRepository>()
    val owner = MutableStateFlow<CollectionOwner?>(CollectionOwner("local", 1, 1, 1))
    val state =
        MutableStateFlow(
            TodayUiState(selectedWorkspaceId = 1, expandedSections = setOf(TodaySectionKind.DUE_TODAY, TodaySectionKind.OVERDUE)),
        )
    val requests = mutableListOf<TodayTaskPageQuery>()
    val reads = mutableListOf<TodayWindowAnchors>()
    var readFailure: AppError? = null
    var onRead: suspend (TodayWindowAnchors) -> Outcome<TodayPageRead>? = { null }
    var onNext: suspend (TodayTaskPageQuery) -> Outcome<CollectionPage<KanbanTask>>? = { null }

    init {
        every { repository.collectionOwner } returns owner
        coEvery { repository.read(any(), any(), any(), any()) } coAnswers {
            val query = firstArg<com.johnsontech.kanbantasker.core.model.TodayPageQuery>()
            val anchors = secondArg<TodayWindowAnchors>()
            reads += anchors
            readFailure?.let { Outcome.Failure(it) } ?: onRead(anchors) ?: Outcome.Success(view(query, anchors))
        }
        coEvery { repository.next(any(), any()) } coAnswers {
            val query = firstArg<TodayTaskPageQuery>()
            requests += query
            onNext(query) ?: Outcome.Success(page(query))
        }
    }

    fun view(
        query: com.johnsontech.kanbantasker.core.model.TodayPageQuery,
        anchors: TodayWindowAnchors,
    ): TodayPageRead.Paged =
        TodayPageRead.Paged(
            TodayPageSummary(emptyList(), emptyList(), emptyList(), 1_000, 1_000, "v1"),
            page(TodayTaskPageQuery(query, TodayTaskPageSection.DUE, anchorTaskId = anchors.due)),
            page(TodayTaskPageQuery(query, TodayTaskPageSection.OVERDUE, anchorTaskId = anchors.overdue)),
        )

    fun page(query: TodayTaskPageQuery): CollectionPage<KanbanTask> {
        val base = if (query.section == TodayTaskPageSection.DUE) 0 else 10_000
        val origin = base + 1
        val end = base + 1_000
        val before = query.beforeTaskId
        val first = if (before != null) maxOf(origin, before - 50) else query.cursor?.toInt() ?: query.anchorTaskId ?: origin
        val last = if (before != null) before - 1 else minOf(end, first + 49)
        val cursor = if (before != null) first.takeIf { it > origin } else (last + 1).takeIf { last < end }
        val rows =
            (first..last).map {
                KanbanTask(
                    it,
                    boardId = 1,
                    workspaceId = query.today.workspaceId,
                    title = "Task",
                    category = "Open",
                )
            }
        return CollectionPage(rows, cursor?.toString(), "v1", if (query.cursor == null) 1_000 else null)
    }
}

private fun TodayWindowFixture.traverse(
    loader: TodayPagedLoader,
    kind: TodaySectionKind,
    preceding: Boolean,
    flush: () -> Unit,
) {
    val section = requireNotNull(kind.pageSection())
    repeat(25) {
        val rows =
            state.value.pagedContent!!
                .page(section)
                .items
        loader.rememberViewport(kind, (if (preceding) rows.first() else rows.last()).id, -19)
        loader.next(kind, preceding)
        flush()
        assertTrue(
            state.value.pagedContent!!
                .page(section)
                .items.size <= 300,
        )
    }
}

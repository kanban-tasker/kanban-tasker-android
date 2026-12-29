package com.johnsontech.kanbantasker.feature.boards

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.BoardTaskRepository
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.CollectionPage
import com.johnsontech.kanbantasker.core.model.InstantValue
import com.johnsontech.kanbantasker.core.model.TaskAttachment
import com.johnsontech.kanbantasker.core.model.TaskAttachmentPage
import com.johnsontech.kanbantasker.core.model.TaskAttachmentPageQuery
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

@OptIn(ExperimentalCoroutinesApi::class)
class TaskAttachmentWindowTest {
    @Test
    fun `thousand saved files remain reachable forward and backward with three hundred retained`() =
        runTest {
            val fixture = AttachmentWindowFixture(this)
            fixture.window.refresh()
            advanceUntilIdle()
            val seen =
                fixture.state.items
                    .map { it.id }
                    .toMutableSet()
            while (fixture.state.hasMore && fixture.calls.size < 30) {
                fixture.visible(
                    fixture.state.items
                        .takeLast(10)
                        .map { it.id },
                )
                fixture.window.more(fixture.state.identity, preceding = false)
                advanceUntilIdle()
                seen += fixture.state.items.map { it.id }
                assertTrue(fixture.state.items.size <= 300)
                assertEquals(1000, fixture.state.totalCount)
            }
            assertEquals(1000, seen.size)
            assertFalse(fixture.state.hasMore)
            while (fixture.state.hasEarlier && fixture.calls.size < 60) {
                fixture.visible(
                    fixture.state.items
                        .take(8)
                        .map { it.id },
                )
                fixture.window.more(fixture.state.identity, preceding = true)
                advanceUntilIdle()
                assertTrue(fixture.state.items.size <= 300)
            }
            assertEquals(
                1,
                fixture.state.items
                    .first()
                    .id,
            )
            assertFalse(fixture.state.hasEarlier)
            assertTrue(fixture.calls.any { it.beforeAttachmentId != null })
        }

    @Test
    fun `middle refresh uses the real visible id without fetching prior pages`() =
        runTest {
            val fixture = AttachmentWindowFixture(this)
            fixture.window.refresh()
            advanceUntilIdle()
            while (fixture.state.items
                    .last()
                    .id < 750
            ) {
                fixture.visible(
                    fixture.state.items
                        .takeLast(10)
                        .map { it.id },
                )
                fixture.window.more(fixture.state.identity, preceding = false)
                advanceUntilIdle()
            }
            fixture.visible((700..710).toList())
            val reads = fixture.calls.size
            fixture.window.refresh()
            advanceUntilIdle()
            assertEquals(700, fixture.calls.last().anchorAttachmentId)
            assertEquals(reads + 1, fixture.calls.size)
            assertTrue(
                fixture.state.items
                    .map { it.id }
                    .containsAll((700..710).toList()),
            )
            assertTrue(fixture.state.hasEarlier)
            assertEquals(1000, fixture.state.totalCount)
        }

    @Test
    fun `missing middle anchor restores adjacent visible rows and bounded pinned refill rather than restarting at origin`() =
        runTest {
            val fixture = AttachmentWindowFixture(this)
            fixture.window.refresh()
            advanceUntilIdle()
            repeat(6) {
                fixture.visible(
                    fixture.state.items
                        .takeLast(10)
                        .map { it.id },
                )
                fixture.window.more(fixture.state.identity, false)
                advanceUntilIdle()
            }
            fixture.visible((250..260).toList())
            fixture.window.pin(344)
            fixture.missingIds = setOf(250)
            val reads = fixture.calls.size
            fixture.window.refresh()
            advanceUntilIdle()
            assertEquals(listOf(250, null, 251, 251), fixture.calls.drop(reads).map { it.anchorAttachmentId })
            assertEquals(
                251,
                fixture.state.items
                    .first()
                    .id,
            )
            assertTrue(
                fixture.state.items
                    .map { it.id }
                    .containsAll((251..260).toList() + 344),
            )
            assertEquals(null, fixture.state.error)
            assertEquals(999, fixture.state.totalCount)
            // A later continuation must not keep treating the proven-missing bookmark as a protected live row.
            fixture.window.pin(null)
            fixture.visible(
                fixture.state.items
                    .takeLast(10)
                    .map { it.id },
            )
            fixture.window.more(fixture.state.identity, false)
            advanceUntilIdle()
            assertEquals(null, fixture.state.error)
            assertFalse(fixture.state.items.any { it.id == 250 })
        }

    @Test
    fun `missing-anchor authority proof samples latest visible and pinned input after its held response`() =
        runTest {
            val fixture = AttachmentWindowFixture(this)
            fixture.window.refresh()
            advanceUntilIdle()
            repeat(6) {
                fixture.visible(
                    fixture.state.items
                        .takeLast(10)
                        .map { it.id },
                )
                fixture.window.more(fixture.state.identity, false)
                advanceUntilIdle()
            }
            fixture.visible((250..260).toList())
            fixture.missingIds = setOf(250)
            val proof = CompletableDeferred<Outcome<TaskAttachmentPage>>()
            fixture.behavior = { request ->
                when (request.anchorAttachmentId) {
                    250 -> Outcome.Failure(AppError.NotFound())
                    null -> proof.await()
                    else -> fixture.page(request)
                }
            }
            fixture.window.refresh()
            runCurrent()
            fixture.visible((100..110).toList())
            fixture.window.pin(108)
            proof.complete(fixture.page(TaskAttachmentPageQuery(9, 41)))
            advanceUntilIdle()
            assertEquals(100, fixture.calls.last().anchorAttachmentId)
            assertTrue(
                fixture.state.items
                    .map { it.id }
                    .containsAll((100..110).toList()),
            )
            assertEquals(null, fixture.state.error)
            assertEquals(999, fixture.state.totalCount)
        }

    @Test
    fun `held forward read preserves latest upward viewport instead of evicting its rows`() =
        runTest {
            val fixture = AttachmentWindowFixture(this)
            fixture.window.refresh()
            advanceUntilIdle()
            repeat(6) {
                fixture.visible(
                    fixture.state.items
                        .takeLast(10)
                        .map { it.id },
                )
                fixture.window.more(fixture.state.identity, false)
                advanceUntilIdle()
            }
            val held = CompletableDeferred<Outcome<TaskAttachmentPage>>()
            fixture.behavior = { withContext(NonCancellable) { held.await() } }
            val old = fixture.state.items
            fixture.visible(old.takeLast(10).map { it.id })
            fixture.window.more(fixture.state.identity, false)
            runCurrent()
            fixture.visible(old.take(10).map { it.id })
            held.complete(fixture.page(fixture.calls.last()))
            advanceUntilIdle()
            assertTrue(
                fixture.state.items
                    .map { it.id }
                    .containsAll(old.take(10).map { it.id }),
            )
            assertTrue(fixture.state.items.size <= 300)
        }

    @Test
    fun `late same-owner denial cannot retire a newer accepted refresh`() =
        runTest {
            val fixture = AttachmentWindowFixture(this)
            fixture.window.refresh()
            advanceUntilIdle()
            fixture.visible((40..49).toList())
            val held = CompletableDeferred<Outcome<TaskAttachmentPage>>()
            fixture.behavior = { request ->
                if (request.anchorAttachmentId == 50) {
                    withContext(NonCancellable) { held.await() }
                } else {
                    fixture.page(request)
                }
            }
            fixture.window.more(fixture.state.identity, false)
            runCurrent()
            fixture.version = "v2"
            fixture.window.refresh()
            advanceUntilIdle()
            val accepted = fixture.state
            held.complete(Outcome.Failure(AppError.Access("Revoked old read")))
            advanceUntilIdle()
            assertEquals(accepted, fixture.state)
            assertEquals("v2", fixture.state.collectionVersion)
            assertFalse(fixture.state.authorityLost)
        }

    @Test
    fun `typed changed real seek performs only one bounded refresh preserving visible rows`() =
        runTest {
            val fixture = AttachmentWindowFixture(this)
            fixture.window.refresh()
            advanceUntilIdle()
            fixture.visible((40..49).toList())
            val reads = fixture.calls.size
            fixture.version = "v2"
            fixture.window.more(fixture.state.identity, preceding = false)
            advanceUntilIdle()
            assertEquals(2, fixture.calls.size - reads)
            assertEquals(listOf(50, 40), fixture.calls.drop(reads).map { it.anchorAttachmentId })
            assertEquals("v2", fixture.state.collectionVersion)
            assertTrue(
                fixture.state.items
                    .map { it.id }
                    .containsAll((40..49).toList()),
            )
            assertEquals(null, fixture.state.error)
        }

    @Test
    fun `held failed missing-anchor proof cannot retire accepted replacement`() =
        runTest {
            val fixture = AttachmentWindowFixture(this)
            fixture.window.refresh()
            advanceUntilIdle()
            fixture.visible((40..49).toList())
            val proof = CompletableDeferred<Outcome<TaskAttachmentPage>>()
            fixture.behavior = { request ->
                when (request.anchorAttachmentId) {
                    50 -> Outcome.Failure(AppError.NotFound())
                    null -> withContext(NonCancellable) { proof.await() }
                    else -> fixture.page(request)
                }
            }
            fixture.window.more(fixture.state.identity, false)
            runCurrent()
            fixture.window.refresh()
            advanceUntilIdle()
            val accepted = fixture.state
            proof.complete(Outcome.Failure(AppError.Network("Confirmation failed")))
            advanceUntilIdle()
            assertEquals(accepted, fixture.state)
            assertFalse(fixture.state.authorityLost)
        }

    @Test
    fun `denial retires counts and rows but explicit successful retry preserves raw draft`() =
        runTest {
            val fixture = AttachmentWindowFixture(this)
            fixture.window.refresh()
            advanceUntilIdle()
            fixture.visible((1..8).toList())
            fixture.behavior = { Outcome.Failure(AppError.Access("Denied")) }
            fixture.window.refresh()
            advanceUntilIdle()
            assertTrue(fixture.state.authorityLost)
            assertTrue(fixture.state.items.isEmpty())
            assertEquals(null, fixture.state.totalCount)
            fixture.behavior = fixture::page
            fixture.window.refresh()
            advanceUntilIdle()
            assertFalse(fixture.state.authorityLost)
            assertEquals(1000, fixture.state.totalCount)
            assertEquals("  raw draft  ", fixture.store.value.title)
        }

    @Test
    fun `ordinary read failure preserves accepted rows and full count`() =
        runTest {
            val fixture = AttachmentWindowFixture(this)
            fixture.window.refresh()
            advanceUntilIdle()
            val rows = fixture.state.items
            fixture.behavior = { Outcome.Failure(AppError.Network("Unavailable")) }
            fixture.window.refresh()
            advanceUntilIdle()
            assertEquals(rows, fixture.state.items)
            assertEquals(1000, fixture.state.totalCount)
            assertFalse(fixture.state.authorityLost)
        }

    @Test
    fun `retired authority stays latched through failed retries until a coherent page is accepted`() =
        runTest {
            val fixture = AttachmentWindowFixture(this)
            fixture.window.refresh()
            advanceUntilIdle()
            listOf(AppError.Access("Denied"), AppError.Network("Unavailable"), AppError.RateLimited(1000)).forEach { error ->
                fixture.behavior = { Outcome.Failure(error) }
                fixture.window.refresh()
                advanceUntilIdle()
                assertTrue(fixture.state.authorityLost)
                assertTrue(fixture.state.items.isEmpty())
                assertEquals(null, fixture.state.totalCount)
            }
            fixture.now = 1001
            fixture.behavior = fixture::page
            fixture.window.refresh()
            advanceUntilIdle()
            assertFalse(fixture.state.authorityLost)
            assertEquals(1000, fixture.state.totalCount)
            assertEquals("  raw draft  ", fixture.store.value.title)
        }

    @Test
    fun `acknowledged deletion fences held old page and preserves latest input`() =
        runTest {
            val fixture = AttachmentWindowFixture(this)
            fixture.window.refresh()
            advanceUntilIdle()
            val held = CompletableDeferred<Outcome<TaskAttachmentPage>>()
            fixture.behavior = { withContext(NonCancellable) { held.await() } }
            fixture.window.refresh()
            runCurrent()
            fixture.visible((1..10).toList())
            fixture.window.acknowledgedDelete(2)
            val accepted = fixture.state
            held.complete(fixture.page(fixture.calls.last()))
            advanceUntilIdle()
            assertEquals(accepted, fixture.state)
            assertFalse(fixture.state.items.any { it.id == 2 })
            assertEquals(999, fixture.state.totalCount)
            assertTrue(fixture.state.items.any { it.id == 1 })
        }

    @Test
    fun `duplicate or unretained deletion receipt does not guess full count`() =
        runTest {
            val fixture = AttachmentWindowFixture(this)
            fixture.window.refresh()
            advanceUntilIdle()
            fixture.window.acknowledgedDelete(2)
            fixture.window.acknowledgedDelete(2)
            fixture.window.acknowledgedDelete(900)
            assertEquals(999, fixture.state.totalCount)
        }

    @Test
    fun `held prior open cannot publish into replacement task or restore its old draft`() =
        runTest {
            val fixture = AttachmentWindowFixture(this)
            val held = CompletableDeferred<Outcome<TaskAttachmentPage>>()
            fixture.behavior = { withContext(NonCancellable) { held.await() } }
            fixture.window.refresh()
            runCurrent()
            fixture.open(42)
            fixture.behavior = fixture::page
            fixture.window.refresh()
            advanceUntilIdle()
            val replacement = fixture.state
            held.complete(fixture.page(TaskAttachmentPageQuery(9, 41)))
            advanceUntilIdle()
            assertEquals(replacement, fixture.state)
            assertTrue(fixture.state.items.all { it.taskId == 42 })
            assertEquals("  raw draft  ", fixture.store.value.title)
        }

    @Test
    fun `rate deadline cannot be bypassed with refresh`() =
        runTest {
            val fixture = AttachmentWindowFixture(this)
            fixture.behavior = { Outcome.Failure(AppError.RateLimited(1000)) }
            fixture.window.refresh()
            advanceUntilIdle()
            val requests = fixture.calls.size
            fixture.window.refresh()
            advanceUntilIdle()
            assertEquals(requests, fixture.calls.size)
            fixture.now = 1001
            fixture.behavior = fixture::page
            fixture.window.refresh()
            advanceUntilIdle()
            assertEquals(requests + 1, fixture.calls.size)
            assertEquals(null, fixture.state.error)
        }

    @Test
    fun `tall visible range uses last visible row for forward boundary and first for reverse`() {
        val rows = (1..50).map(::attachmentRow)
        val state = TaskAttachmentWindowState(items = rows, hasMore = true)
        assertEquals(false, TaskAttachmentWindowPlan.direction(state, 25, 50))
        assertEquals(true, TaskAttachmentWindowPlan.direction(state.copy(hasEarlier = true), 1, 25))
        assertEquals(null, TaskAttachmentWindowPlan.direction(state, 10, 20))
    }

    @Test
    fun `queued prior-open page never dispatches after replacement`() =
        runTest {
            val fixture = AttachmentWindowFixture(this)
            fixture.window.refresh()
            fixture.open(42)
            advanceUntilIdle()
            assertTrue(fixture.calls.isEmpty())
            assertTrue(fixture.state.items.isEmpty())
        }

    @Test
    fun `retention preserves pinned rows and permits safe edge eviction with no active pins`() {
        val rows = (1..350).map(::attachmentRow)
        val forward = requireNotNull(TaskAttachmentWindowPlan.retain(rows, emptySet(), preceding = false))
        val reverse = requireNotNull(TaskAttachmentWindowPlan.retain(rows, emptySet(), preceding = true))
        assertEquals(51, forward.first().id)
        assertEquals(300, reverse.last().id)
        val pinned = requireNotNull(TaskAttachmentWindowPlan.retain(rows, setOf(20, 40), preceding = false))
        assertTrue(pinned.map { it.id }.containsAll(listOf(20, 40)))
        assertEquals(null, TaskAttachmentWindowPlan.retain(rows, setOf(1, 350), preceding = false))
    }
}

private class AttachmentWindowFixture(
    scope: CoroutineScope,
) {
    val owner = CollectionOwner("test", 17, 1, 1)
    val store = TaskEditorStateStore()
    val reader = mockk<BoardTaskRepository>()
    val calls = mutableListOf<TaskAttachmentPageQuery>()
    var version = "v1"
    var missingIds = emptySet<Int>()
    var now = 0L
    var behavior: suspend (TaskAttachmentPageQuery) -> Outcome<TaskAttachmentPage> = ::page
    val window = TaskAttachmentWindow(reader, store, scope) { now }
    val state get() = store.value.attachmentCatalog

    init {
        coEvery { reader.attachmentPage(owner, any()) } coAnswers {
            val query = secondArg<TaskAttachmentPageQuery>()
            calls += query
            behavior(query)
        }
        open(41)
    }

    fun open(taskId: Int) {
        window.configure(null)
        store.generation.advance()
        store.replace(TaskEditorUiState(workspaceId = 9, boardId = 3, taskId = taskId, title = "  raw draft  "))
        window.configure(owner, store.generation.current())
    }

    fun visible(ids: List<Int>) = window.viewport(state.identity, ids)

    fun page(query: TaskAttachmentPageQuery): Outcome<TaskAttachmentPage> {
        if (query.collectionVersion != null && query.collectionVersion != version) return Outcome.Failure(AppError.Conflict("Changed"))
        val rows = (1..1000).filterNot(missingIds::contains).map { attachmentRow(it).copy(taskId = query.taskId) }
        val before = query.beforeAttachmentId?.let { rows.indexOfFirst { row -> row.id == it } }
        val anchor = query.anchorAttachmentId?.let { rows.indexOfFirst { row -> row.id == it } }
        if (missingAnchor(before, anchor)) return Outcome.Failure(AppError.NotFound())
        val start = pageStart(before, anchor, query.cursor)
        val end = before ?: (start + 50).coerceAtMost(rows.size)
        val next = if (before != null) start.takeIf { it > 0 } else end.takeIf { it < rows.size }
        val page = CollectionPage(rows.subList(start, end), next?.toString(), version, pageCount(query.cursor, rows.size))
        return Outcome.Success(TaskAttachmentPage(page, anchor != null || before != null))
    }

    private fun pageStart(
        before: Int?,
        anchor: Int?,
        cursor: String?,
    ) = if (before != null) (before - 50).coerceAtLeast(0) else cursor?.toInt() ?: anchor ?: 0

    private fun missingAnchor(
        before: Int?,
        anchor: Int?,
    ) = before == -1 || anchor == -1

    private fun pageCount(
        cursor: String?,
        size: Int,
    ) = if (cursor == null) size else null
}

private fun attachmentRow(id: Int) = TaskAttachment(id, 41, "file$id.pdf", "application/pdf", 1, "Active", InstantValue(Instant.EPOCH))

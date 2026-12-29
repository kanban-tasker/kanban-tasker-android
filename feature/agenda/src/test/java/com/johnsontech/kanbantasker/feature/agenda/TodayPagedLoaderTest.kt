package com.johnsontech.kanbantasker.feature.agenda

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.TodayPageRepository
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.CollectionPage
import com.johnsontech.kanbantasker.core.model.KanbanTask
import com.johnsontech.kanbantasker.core.model.TodayPageRead
import com.johnsontech.kanbantasker.core.model.TodayPageSummary
import com.johnsontech.kanbantasker.core.model.TodayTaskPageSection
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TodayPagedLoaderTest {
    private val repository = mockk<TodayPageRepository>()

    init {
        every { repository.collectionOwner } returns flowOf(CollectionOwner("local", 1, 1, 1))
    }

    @Test
    fun `stalled initial read exits loading and an explicit retry recovers`() =
        runTest {
            var cancelled = false
            coEvery { repository.read(any(), any(), any(), any()) } coAnswers {
                try {
                    awaitCancellation()
                } finally {
                    cancelled = true
                }
            }
            val state = MutableStateFlow(TodayUiState(selectedWorkspaceId = 1))
            val loader = TodayPagedLoader(repository, backgroundScope, state)
            runCurrent()
            assertTrue(state.value.loading)
            advanceTimeBy(20_000)
            runCurrent()
            assertTrue(cancelled)
            assertFalse(state.value.loading)
            assertTrue(state.value.error is AppError.Network)
            coVerify(exactly = 1) { repository.read(any(), any(), any(), any()) }

            coEvery { repository.read(any(), any(), any(), any()) } returns Outcome.Success(view())
            loader.load(true)
            runCurrent()
            assertNull(state.value.error)
            assertFalse(state.value.loading)
            assertEquals(
                50,
                state.value.agenda!!
                    .dueToday.size,
            )
        }

    @Test
    fun `cold throttle survives a stalled sibling and blocks queued and manual retries until actual expiry`() =
        runTest {
            coEvery { repository.read(any(), any(), any(), any()) } coAnswers {
                delay(1_000)
                arg<(Long) -> Unit>(3)(30_000)
                awaitCancellation()
            }
            val state = MutableStateFlow(TodayUiState(selectedWorkspaceId = 1))
            val loader = TodayPagedLoader(repository, backgroundScope, state, nowMillis = { currentTime })
            advanceTimeBy(2_000)
            loader.load(true)
            advanceTimeBy(18_000)
            runCurrent()
            assertEquals(AppError.RateLimited(11_000), state.value.error)
            assertFalse(state.value.loading)
            assertNull(state.value.pagedContent)
            coEvery { repository.read(any(), any(), any(), any()) } returns Outcome.Success(view())
            advanceTimeBy(10_999)
            repeat(3) { loader.load(true) }
            runCurrent()
            coVerify(exactly = 1) { repository.read(any(), any(), any(), any()) }
            advanceTimeBy(1)
            loader.load(true)
            runCurrent()
            assertNull(state.value.error)
            assertEquals("v1", requireNotNull(state.value.pagedContent).read.summary.collectionVersion)
        }

    @Test
    fun `cold summary rate limit blocks empty retries and resets on account switch`() =
        runTest {
            val owner = MutableStateFlow(CollectionOwner("local", 1, 1, 1))
            every { repository.collectionOwner } returns owner
            coEvery { repository.read(any(), any(), any(), any()) } returns Outcome.Failure(AppError.RateLimited(60_000))
            val state = MutableStateFlow(TodayUiState(selectedWorkspaceId = 1))
            val loader = TodayPagedLoader(repository, backgroundScope, state, nowMillis = { currentTime })
            runCurrent()
            repeat(3) { loader.load(true) }
            runCurrent()
            coVerify(exactly = 1) { repository.read(any(), any(), any(), any()) }
            coEvery { repository.read(any(), any(), any(), any()) } returns Outcome.Success(view("other"))
            owner.value = CollectionOwner("local", 2, 2, 2)
            runCurrent()
            assertEquals("other", requireNotNull(state.value.pagedContent).read.summary.collectionVersion)
            assertNull(state.value.error)
        }

    @Test
    fun `account change cancels a waiting pair without inheriting its observed throttle`() =
        runTest {
            val owner = MutableStateFlow(CollectionOwner("local", 1, 1, 1))
            every { repository.collectionOwner } returns owner
            var cancelled = false
            coEvery { repository.read(any(), any(), any(), any()) } coAnswers {
                if (thirdArg<CollectionOwner>().accountId == 1) {
                    arg<(Long) -> Unit>(3)(90_000)
                    try {
                        awaitCancellation()
                    } finally {
                        cancelled = true
                    }
                }
                Outcome.Success(view("new-owner"))
            }
            val state = MutableStateFlow(TodayUiState(selectedWorkspaceId = 1))
            TodayPagedLoader(repository, backgroundScope, state, nowMillis = { currentTime })
            runCurrent()
            owner.value = CollectionOwner("local", 2, 2, 2)
            runCurrent()
            assertTrue(cancelled)
            assertEquals("new-owner", requireNotNull(state.value.pagedContent).read.summary.collectionVersion)
            assertNull(state.value.error)
        }

    @Test
    fun `later access denial takes precedence over a recorded cooldown`() =
        runTest {
            coEvery { repository.read(any(), any(), any(), any()) } coAnswers {
                arg<(Long) -> Unit>(3)(90_000)
                delay(1_000)
                Outcome.Failure(AppError.Access("Denied"))
            }
            val state = MutableStateFlow(TodayUiState(selectedWorkspaceId = 1))
            TodayPagedLoader(repository, backgroundScope, state, nowMillis = { currentTime })
            advanceTimeBy(1_001)
            assertEquals(AppError.Access("Denied"), state.value.error)
            assertNull(state.value.agenda)
        }

    @Test
    fun `retained refresh keeps content while a longer read completes`() =
        runTest {
            coEvery { repository.read(any(), any(), any(), any()) } returns Outcome.Success(view())
            val state = MutableStateFlow(TodayUiState(selectedWorkspaceId = 1))
            val loader = TodayPagedLoader(repository, backgroundScope, state)
            runCurrent()
            val original = state.value.agenda
            val pending = CompletableDeferred<Outcome<TodayPageRead>>()
            coEvery { repository.read(any(), any(), any(), any()) } coAnswers { pending.await() }

            loader.load(true)
            runCurrent()
            advanceTimeBy(25_000)
            runCurrent()
            assertEquals(original, state.value.agenda)
            assertFalse(state.value.loading)
            assertTrue(state.value.refreshing)
            assertNull(state.value.error)

            pending.complete(Outcome.Success(view("refreshed")))
            runCurrent()
            assertFalse(state.value.refreshing)
            assertNull(state.value.error)
            assertEquals(
                "refreshed",
                state.value.pagedContent
                    ?.read
                    ?.summary
                    ?.collectionVersion,
            )
        }

    @Test
    fun `scroll continuation is single flight and retains rows after failure until explicit refresh`() =
        runTest {
            val state = MutableStateFlow(TodayUiState(selectedWorkspaceId = 1))
            val pending = CompletableDeferred<Outcome<CollectionPage<KanbanTask>>>()
            coEvery { repository.read(any(), any(), any(), any()) } returns Outcome.Success(view())
            coEvery { repository.next(match { it.section == TodayTaskPageSection.DUE && it.anchorTaskId == 50 }, any()) } coAnswers
                { pending.await() }
            val loader = TodayPagedLoader(repository, backgroundScope, state)
            loader.load(false)
            runCurrent()
            repeat(3) { loader.next(TodaySectionKind.DUE_TODAY) }
            runCurrent()
            coVerify(exactly = 1) { repository.next(any(), any()) }
            pending.complete(Outcome.Failure(AppError.Network("Offline")))
            runCurrent()
            repeat(3) { loader.next(TodaySectionKind.DUE_TODAY) }
            runCurrent()
            coVerify(exactly = 1) { repository.next(any(), any()) }
            assertEquals(
                50,
                state.value.agenda!!
                    .dueToday.size,
            )
            loader.load(true)
            runCurrent()
            assertTrue(
                state.value.pagedContent!!
                    .errors
                    .isEmpty(),
            )
        }

    @Test
    fun `continuation keeps complete counts deduplicates and clears on access loss`() =
        runTest {
            val state = MutableStateFlow(TodayUiState(selectedWorkspaceId = 1))
            coEvery { repository.read(any(), any(), any(), any()) } returns Outcome.Success(view())
            coEvery { repository.next(match { it.section == TodayTaskPageSection.DUE && it.anchorTaskId == 50 }, any()) } returns
                Outcome.Success(CollectionPage(listOf(task(50), task(51)), "next2", "v1"))
            val loader = TodayPagedLoader(repository, this, state)
            loader.load(false)
            advanceUntilIdle()
            loader.next(TodaySectionKind.DUE_TODAY)
            advanceUntilIdle()
            assertEquals(125, state.value.presentation.metrics.today)
            assertEquals(
                51,
                state.value.agenda!!
                    .dueToday.size,
            )
            coEvery { repository.next(match { it.section == TodayTaskPageSection.DUE && it.anchorTaskId == 51 }, any()) } returns
                Outcome.Failure(AppError.Access("Denied"))
            loader.next(TodaySectionKind.DUE_TODAY)
            advanceUntilIdle()
            assertNull(state.value.agenda)
            assertNull(state.value.pagedContent)
        }

    @Test
    fun `cross-request revision change refreshes once then requires manual recovery`() =
        runTest {
            val state = MutableStateFlow(TodayUiState(selectedWorkspaceId = 1, expandedSections = setOf(TodaySectionKind.DUE_TODAY)))
            coEvery { repository.read(any(), any(), any(), any()) } returns Outcome.Success(view())
            coEvery { repository.next(any(), any()) } returns Outcome.Success(CollectionPage(emptyList(), null, "v2"))
            val loader = TodayPagedLoader(repository, this, state)
            loader.load(false)
            advanceUntilIdle()
            repeat(2) {
                loader.next(TodaySectionKind.DUE_TODAY)
                advanceUntilIdle()
            }
            coVerify(exactly = 2) { repository.read(any(), any(), any(), any()) }
            assertTrue(state.value.pagedContent!!.invalidated)
            assertEquals(setOf(TodaySectionKind.DUE_TODAY), state.value.expandedSections)
            loader.load(true)
            advanceUntilIdle()
            assertFalse(state.value.pagedContent!!.invalidated)
        }

    @Test
    fun `late cancelled old workspace cannot overwrite newer content`() =
        runTest {
            val old = CompletableDeferred<Outcome<TodayPageRead>>()
            coEvery { repository.read(match { it.workspaceId == 1 }, any(), any(), any()) } coAnswers
                { withContext(NonCancellable) { old.await() } }
            coEvery { repository.read(match { it.workspaceId == 2 }, any(), any(), any()) } returns Outcome.Success(view("v2"))
            val state = MutableStateFlow(TodayUiState(selectedWorkspaceId = 1))
            val loader = TodayPagedLoader(repository, this, state)
            loader.load(false)
            runCurrent()
            state.value = state.value.copy(selectedWorkspaceId = 2)
            loader.load(false)
            runCurrent()
            old.complete(Outcome.Success(view()))
            advanceUntilIdle()
            assertEquals(
                "v2",
                state.value.pagedContent!!
                    .read.summary.collectionVersion,
            )
        }

    @Test
    fun `midnight discards old anchors and rejects a delayed response from yesterday`() =
        runTest {
            val yesterday = java.time.OffsetDateTime.parse("2026-11-14T00:00:00-05:00")
            var day = yesterday
            val delayed = CompletableDeferred<Outcome<TodayPageRead>>()
            val state = MutableStateFlow(TodayUiState(selectedWorkspaceId = 1))
            coEvery { repository.read(any(), any(), any(), any()) } returns Outcome.Success(view())
            val loader = TodayPagedLoader(repository, this, state, dayStart = { day })
            loader.load(false)
            advanceUntilIdle()
            loader.rememberViewport(TodaySectionKind.DUE_TODAY, 20, 15)
            coEvery { repository.read(match { it.dayStart == yesterday }, any(), any(), any()) } coAnswers
                { withContext(NonCancellable) { delayed.await() } }
            loader.load(true)
            runCurrent()
            day = yesterday.plusDays(1)
            coEvery { repository.read(match { it.dayStart == day }, any(), any(), any()) } returns Outcome.Success(view("new-day"))
            loader.load(true)
            runCurrent()
            delayed.complete(Outcome.Success(view("stale-day")))
            advanceUntilIdle()

            coVerify(exactly = 1) {
                repository.read(match { it.dayStart == day }, match { it.due == null && it.overdue == null }, any(), any())
            }
            assertEquals(
                day,
                state.value.pagedContent!!
                    .query.dayStart,
            )
            assertEquals(
                "new-day",
                state.value.pagedContent!!
                    .read.summary.collectionVersion,
            )
        }

    @Test
    fun `initial changing snapshot stops after one automatic retry`() =
        runTest {
            coEvery { repository.read(any(), any(), any(), any()) } returns Outcome.Success(TodayPageRead.Changed)
            val state = MutableStateFlow(TodayUiState(selectedWorkspaceId = 1))
            TodayPagedLoader(repository, this, state).load(false)
            advanceUntilIdle()
            coVerify(exactly = 2) { repository.read(any(), any(), any(), any()) }
            assertNull(state.value.agenda)
            assertTrue(state.value.error is AppError.Conflict)
            assertFalse(state.value.loading)
        }

    private fun view(version: String = "v1") =
        TodayPageRead.Paged(
            TodayPageSummary(emptyList(), emptyList(), emptyList(), 125, 0, version),
            CollectionPage((1..50).map(::task), "next", version, 125),
            CollectionPage(emptyList(), null, version, 0),
        )

    private fun task(id: Int) = KanbanTask(id = id, boardId = 1, workspaceId = 1, title = "Task $id", category = "Doing")
}

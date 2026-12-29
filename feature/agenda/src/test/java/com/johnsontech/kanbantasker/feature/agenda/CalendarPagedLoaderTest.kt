package com.johnsontech.kanbantasker.feature.agenda

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.CalendarPageRepository
import com.johnsontech.kanbantasker.core.model.CalendarPageRead
import com.johnsontech.kanbantasker.core.model.CalendarPageSummary
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.CollectionPage
import com.johnsontech.kanbantasker.core.model.KanbanTask
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth

@OptIn(ExperimentalCoroutinesApi::class)
class CalendarPagedLoaderTest {
    private val repository = mockk<CalendarPageRepository>()
    private val date = LocalDate.of(2026, 3, 8)

    init {
        every { repository.collectionOwner } returns flowOf(CollectionOwner("local", 1, 1, 1))
    }

    @Test
    fun `month counts remain complete when selected tasks are partial and deduplicated`() =
        runTest {
            val state = state()
            coEvery { repository.read(any(), date, any(), any()) } returns Outcome.Success(view())
            coEvery { repository.next(match { it.date == date && it.anchorTaskId == 50 }, any()) } returns
                Outcome.Success(CollectionPage(listOf(task(50), task(51)), "last", "v1"))
            val loader = CalendarPagedLoader(repository, this, state)
            loader.load(1)
            advanceUntilIdle()
            assertEquals(
                125,
                state.value.pagedContent!!
                    .summary.counts[date],
            )
            assertEquals(
                19,
                state.value.pagedContent!!
                    .summary.counts[date.plusDays(1)],
            )
            loader.next()
            advanceUntilIdle()
            assertEquals(
                51,
                state.value.agenda!!
                    .tasks.size,
            )
            assertEquals(
                125,
                state.value.pagedContent!!
                    .page.totalCount,
            )
            coEvery { repository.next(match { it.date == date && it.anchorTaskId == 51 }, any()) } returns
                Outcome.Failure(AppError.NotFound())
            loader.next()
            advanceUntilIdle()
            assertNull(state.value.agenda)
            assertNull(state.value.pagedContent)
        }

    @Test
    fun `repeated revision conflicts refresh once then show manual action preserving date`() =
        runTest {
            val state = state()
            coEvery { repository.read(any(), date, any(), any()) } returns Outcome.Success(view())
            coEvery { repository.next(any(), any()) } returns
                Outcome.Success(CollectionPage(emptyList(), null, "v2"))
            val loader = CalendarPagedLoader(repository, this, state)
            loader.load(1)
            advanceUntilIdle()
            repeat(2) {
                loader.next()
                advanceUntilIdle()
            }
            coVerify(exactly = 2) { repository.read(any(), date, any(), any()) }
            assertTrue(state.value.pagedContent!!.invalidated)
            assertEquals(date, state.value.selectedDate)
            assertFalse(state.value.loading)
        }

    @Test
    fun `cancelled old workspace response cannot overwrite new owner content`() =
        runTest {
            val old = CompletableDeferred<Outcome<CalendarPageRead>>()
            coEvery { repository.read(match { it.workspaceId == 1 }, any(), any(), any()) } coAnswers
                { withContext(NonCancellable) { old.await() } }
            coEvery { repository.read(match { it.workspaceId == 2 }, any(), any(), any()) } returns Outcome.Success(view("v2"))
            val state = state()
            val loader = CalendarPagedLoader(repository, this, state)
            loader.load(1)
            runCurrent()
            loader.load(2)
            runCurrent()
            old.complete(Outcome.Success(view()))
            advanceUntilIdle()
            assertEquals(2, state.value.workspaceId)
            assertEquals(
                "v2",
                state.value.pagedContent!!
                    .summary.collectionVersion,
            )
        }

    @Test
    fun `initial continually changing view stops retrying without empty success`() =
        runTest {
            val state = state()
            coEvery { repository.read(any(), any(), any(), any()) } returns Outcome.Success(CalendarPageRead.Changed)
            CalendarPagedLoader(repository, this, state).load(1)
            advanceUntilIdle()
            coVerify(exactly = 2) { repository.read(any(), any(), any(), any()) }
            assertNull(state.value.agenda)
            assertTrue(state.value.error!!.contains("changed"))
            assertFalse(state.value.loading)
        }

    private fun state() = MutableStateFlow(CalendarUiState(workspaceId = 1, selectedDate = date, month = YearMonth.from(date)))

    @Test
    fun `expired day cursor requires manual refresh without repeating the cursor`() =
        runTest {
            val state = state()
            coEvery { repository.read(any(), any(), any(), any()) } returns Outcome.Success(view())
            coEvery { repository.next(any(), any()) } returns
                Outcome.Failure(AppError.Validation("Expired", code = "paging_cursor_invalid"))
            val loader = CalendarPagedLoader(repository, this, state)
            loader.load(1)
            advanceUntilIdle()
            loader.next()
            advanceUntilIdle()
            assertTrue(state.value.pagedContent!!.invalidated)
            loader.next()
            advanceUntilIdle()
            coVerify(exactly = 1) { repository.next(any(), any()) }
            coVerify(exactly = 1) { repository.read(any(), any(), any(), any()) }
        }

    @Test
    fun `changing selected date keeps month markers while day read is explicitly loading`() =
        runTest {
            val pending = CompletableDeferred<Outcome<CalendarPageRead>>()
            coEvery { repository.read(any(), date, any(), any()) } returns Outcome.Success(view())
            coEvery { repository.read(any(), date.plusDays(1), any(), any()) } coAnswers { pending.await() }
            val state = state()
            val loader = CalendarPagedLoader(repository, this, state)
            loader.load(1)
            advanceUntilIdle()
            state.value = state.value.copy(selectedDate = date.plusDays(1))
            loader.load(1)
            runCurrent()
            assertTrue(state.value.loading)
            assertEquals(
                125,
                state.value.pagedContent!!
                    .summary.counts[date],
            )
            assertEquals(date, state.value.pagedContent!!.date)
            pending.complete(Outcome.Success(view().copy(tasks = CollectionPage((1..19).map(::task), null, "v1", 19))))
            advanceUntilIdle()
            assertEquals(date.plusDays(1), state.value.pagedContent!!.date)
            assertFalse(state.value.loading)
        }

    private fun view(version: String = "v1") =
        CalendarPageRead.Paged(
            CalendarPageSummary(mapOf(date to 125, date.plusDays(1) to 19), version),
            CollectionPage((1..50).map(::task), "next", version, 125),
        )

    private fun task(id: Int) = KanbanTask(id = id, boardId = 1, workspaceId = 1, title = "Task $id", category = "Doing")
}

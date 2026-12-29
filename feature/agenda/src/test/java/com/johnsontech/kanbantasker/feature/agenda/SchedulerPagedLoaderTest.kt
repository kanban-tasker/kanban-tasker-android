package com.johnsontech.kanbantasker.feature.agenda

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.SchedulePageRepository
import com.johnsontech.kanbantasker.core.model.CollectionPage
import com.johnsontech.kanbantasker.core.model.InstantValue
import com.johnsontech.kanbantasker.core.model.ScheduleDaysSummary
import com.johnsontech.kanbantasker.core.model.ScheduleOccurrence
import com.johnsontech.kanbantasker.core.model.ScheduleOccurrenceKind
import com.johnsontech.kanbantasker.core.model.SchedulePageRead
import com.johnsontech.kanbantasker.core.model.SchedulePreparation
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

@OptIn(ExperimentalCoroutinesApi::class)
class SchedulerPagedLoaderTest {
    private val repository = mockk<SchedulePageRepository>()
    private val date = LocalDate.of(2026, 3, 8)

    @Test
    fun `month counts are complete while later day loads directly and deduplicates pages`() =
        runTest {
            setup()
            val state = state()
            val loader = SchedulerPagedLoader(repository, this, state)
            loader.refresh()
            advanceUntilIdle()
            assertEquals(
                125,
                state.value.pagedContent!!
                    .summary!!
                    .counts[date],
            )
            assertEquals(
                listOf("1"),
                state.value.agenda!!
                    .occurrences
                    .map { it.id },
            )
            coEvery { repository.dayPage("owned", any(), date, "next") } returns
                Outcome.Success(CollectionPage(listOf(item(1), item(2)), null, "v1"))
            loader.next()
            advanceUntilIdle()
            assertEquals(
                listOf("1", "2"),
                state.value.agenda!!
                    .occurrences
                    .map { it.id },
            )
            assertEquals(
                125,
                state.value.pagedContent!!
                    .page!!
                    .totalCount,
            )
            coVerify(exactly = 1) { repository.read(any(), null, null) }
            coVerify(exactly = 1) { repository.dayPage("owned", any(), date, null) }
        }

    @Test
    fun `unchanged preparation is bounded and retains operation for manual check`() =
        runTest {
            val pending = SchedulePreparation("owned", "processing", 200, 500, null)
            coEvery { repository.read(any(), null, null) } returns Outcome.Success(SchedulePageRead.Preparing(pending, 2_000))
            coEvery { repository.status("owned") } returns Outcome.Success(pending)
            val state = state()
            val loader = SchedulerPagedLoader(repository, this, state) { testScheduler.currentTime }
            loader.refresh()
            advanceUntilIdle()
            assertNull(state.value.agenda)
            assertFalse(state.value.loading)
            assertEquals("owned", state.value.pagedContent!!.projectionId)
            coVerify(exactly = 15) { repository.status("owned") }
            loader.refresh()
            coVerify(exactly = 1) { repository.read(any(), any(), any()) }
        }

    @Test
    fun `continually changing summary refreshes once and then remains explicit`() =
        runTest {
            setup()
            coEvery { repository.days("owned", any()) } returns Outcome.Success(ScheduleDaysSummary("owned", mapOf(date to 125), "changed"))
            val state = state()
            SchedulerPagedLoader(repository, this, state).refresh()
            advanceUntilIdle()
            coVerify(exactly = 2) { repository.read(any(), null, null) }
            assertTrue(state.value.pagedContent!!.invalidated)
            assertNull(state.value.agenda)
            assertEquals(date, state.value.selectedDate)
        }

    @Test
    fun `late cancelled owner cannot overwrite changed workspace`() =
        runTest {
            setup()
            val old = CompletableDeferred<Outcome<SchedulePageRead>>()
            coEvery { repository.read(match { it.agenda.workspaceId == 1 }, any(), any()) } coAnswers
                { withContext(NonCancellable) { old.await() } }
            val state = state()
            val loader = SchedulerPagedLoader(repository, this, state)
            loader.refresh()
            runCurrent()
            state.value = state.value.copy(selectedWorkspaceId = 2)
            loader.refresh()
            runCurrent()
            old.complete(Outcome.Failure(AppError.NotFound()))
            advanceUntilIdle()
            assertEquals(2, state.value.selectedWorkspaceId)
            assertEquals("owned", state.value.pagedContent!!.projectionId)
            assertNull(state.value.error)
        }

    @Test
    fun `lost membership clears cached counts occurrences and options`() =
        runTest {
            setup()
            val state = state()
            val loader = SchedulerPagedLoader(repository, this, state)
            loader.refresh()
            advanceUntilIdle()
            coEvery { repository.dayPage("owned", any(), date, "next") } returns Outcome.Failure(AppError.NotFound())
            loader.next()
            advanceUntilIdle()
            assertNull(state.value.agenda)
            assertNull(state.value.pagedContent)
            assertEquals(SchedulerFilterOptions(), state.value.filterOptions)
        }

    @Test
    fun `switching day preserves month markers without showing old day rows`() =
        runTest {
            setup()
            val state = state()
            val loader = SchedulerPagedLoader(repository, this, state)
            loader.refresh()
            advanceUntilIdle()
            val next = date.plusDays(1)
            val response = CompletableDeferred<Outcome<CollectionPage<ScheduleOccurrence>>>()
            coEvery { repository.dayPage("owned", any(), next, null) } coAnswers { response.await() }
            state.value = state.value.copy(selectedDate = next)
            loader.refresh()
            runCurrent()
            assertEquals(
                125,
                state.value.pagedContent!!
                    .summary!!
                    .counts[date],
            )
            assertTrue(
                state.value.agenda!!
                    .occurrences
                    .isEmpty(),
            )
            assertTrue(state.value.loading)
            response.complete(Outcome.Success(CollectionPage(listOf(item(2)), null, "v1", 75)))
            advanceUntilIdle()
            assertEquals(
                listOf("2"),
                state.value.agenda!!
                    .occurrences
                    .map { it.id },
            )
        }

    @Test
    fun `timezone change retires month projection and starts without its cursors`() =
        runTest {
            setup()
            var zone = ZoneId.of("America/Detroit")
            val state = state()
            val loader = SchedulerPagedLoader(repository, this, state, zone = { zone })
            loader.refresh()
            advanceUntilIdle()
            val old = state.value.pagedContent!!
            assertEquals(zone, old.request.query.zoneId)
            assertEquals(zone, old.request.days.zoneId)
            assertEquals(-5 * 3600, old.request.query.from.offset.totalSeconds)
            assertEquals(-4 * 3600, old.request.query.to.offset.totalSeconds)

            zone = ZoneId.of("Asia/Kathmandu")
            loader.next()
            advanceUntilIdle()

            assertEquals(
                zone,
                state.value.pagedContent!!
                    .request.query.zoneId,
            )
            assertEquals(
                zone,
                state.value.pagedContent!!
                    .request.days.zoneId,
            )
            assertFalse(old.retainMonthFor(state.value.pagedContent!!.request))
            coVerify(exactly = 2) { repository.read(any(), null, null) }
            coVerify(exactly = 0) { repository.dayPage("owned", any(), date, "next") }
        }

    @Test
    fun `range follows each regions civil day across DST and fractional offsets`() {
        val cases =
            listOf(
                Triple("America/Detroit", LocalDate.of(2026, 3, 8), 23.0),
                Triple("America/Detroit", LocalDate.of(2026, 11, 1), 25.0),
                Triple("Europe/Berlin", LocalDate.of(2026, 3, 29), 23.0),
                Triple("Australia/Lord_Howe", LocalDate.of(2026, 10, 4), 23.5),
                Triple("Asia/Kathmandu", date, 24.0),
            )
        for ((id, day, hours) in cases) {
            val zone = ZoneId.of(id)
            val request = state().value.copy(mode = SchedulerMode.DAY, selectedDate = day).pagedRequest(zone)
            val minutes =
                java.time.Duration
                    .between(request.query.from, request.query.to)
                    .toMinutes()
            assertEquals(hours, minutes / 60.0, 0.0)
            assertEquals(zone, request.days.zoneId)
            assertEquals(zone, request.query.zoneId)
        }
    }

    @Test
    fun `timezone change rejects a delayed response before it can publish`() =
        runTest {
            setup()
            var zone = ZoneId.of("America/Detroit")
            val response = CompletableDeferred<Outcome<SchedulePageRead>>()
            coEvery { repository.read(any(), null, null) } coAnswers {
                withContext(NonCancellable) { response.await() }
            }
            val state = state()
            val loader = SchedulerPagedLoader(repository, this, state, zone = { zone })
            loader.refresh()
            runCurrent()
            zone = ZoneId.of("Europe/Berlin")
            response.complete(Outcome.Success(SchedulePageRead.Ready("old", CollectionPage(listOf(item(1)), null, "old-v1", 1))))
            advanceUntilIdle()
            assertNull(state.value.agenda)
            coVerify(exactly = 0) { repository.days(any(), any()) }
            setup()
            loader.refresh()
            advanceUntilIdle()
            assertEquals(
                zone,
                state.value.pagedContent!!
                    .request.query.zoneId,
            )
        }

    @Test
    fun `skipped Day retires previous paging and resumes on the following date`() =
        runTest {
            val skipped = LocalDate.of(2011, 12, 30)
            val state = state()
            val loader = SchedulerPagedLoader(repository, this, state, zone = { ZoneId.of("Pacific/Apia") })
            setup()
            loader.refresh()
            advanceUntilIdle()

            state.value = state.value.copy(mode = SchedulerMode.DAY, selectedDate = skipped)
            loader.refresh()
            loader.next()
            advanceUntilIdle()
            assertEquals(emptyList<ScheduleOccurrence>(), state.value.agenda?.occurrences)
            assertNull(state.value.pagedContent?.projectionId)
            assertNull(state.value.error)
            assertFalse(state.value.loading)
            coVerify(exactly = 1) { repository.read(any(), any(), any()) }

            state.value = state.value.copy(selectedDate = skipped.plusDays(1))
            loader.refresh()
            advanceUntilIdle()
            assertEquals("owned", state.value.pagedContent?.projectionId)
            coVerify(exactly = 2) { repository.read(any(), any(), any()) }
        }

    @Test
    fun `Month keeps its summary without requesting the missing date page`() =
        runTest {
            val skipped = LocalDate.of(2011, 12, 30)
            setup()
            val state = state()
            state.value = state.value.copy(selectedDate = skipped)
            val loader = SchedulerPagedLoader(repository, this, state, zone = { ZoneId.of("Pacific/Apia") })
            loader.refresh()
            advanceUntilIdle()
            assertEquals(
                0,
                state.value.pagedContent
                    ?.summary
                    ?.counts
                    ?.get(skipped),
            )
            assertEquals(emptyList<ScheduleOccurrence>(), state.value.agenda?.occurrences)
            assertNull(state.value.error)
            coVerify(exactly = 0) { repository.dayPage(any(), any(), any(), any()) }
        }

    private fun setup() {
        coEvery { repository.read(any(), any(), any()) } returns
            Outcome.Success(SchedulePageRead.Ready("owned", CollectionPage(emptyList(), null, "v1", 200)))
        coEvery { repository.days("owned", any()) } returns
            Outcome.Success(ScheduleDaysSummary("owned", mapOf(date to 125, date.plusDays(1) to 75), "v1"))
        coEvery { repository.dayPage("owned", any(), date, null) } returns
            Outcome.Success(CollectionPage(listOf(item(1)), "next", "v1", 125))
    }

    private fun state() =
        MutableStateFlow(SchedulerUiState(active = true, selectedWorkspaceId = 1, mode = SchedulerMode.MONTH, selectedDate = date))

    private fun item(id: Int) =
        ScheduleOccurrence(
            id = id.toString(),
            taskId = id,
            boardId = 1,
            workspaceId = 1,
            title = "Task $id",
            kind = ScheduleOccurrenceKind.DUE,
            startsAt = InstantValue(Instant.parse("2026-03-08T12:00:00Z")),
            endsAt = InstantValue(Instant.parse("2026-03-08T13:00:00Z")),
        )
}

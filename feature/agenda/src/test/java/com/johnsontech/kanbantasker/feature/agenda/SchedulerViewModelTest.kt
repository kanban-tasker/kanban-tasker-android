package com.johnsontech.kanbantasker.feature.agenda

import androidx.lifecycle.SavedStateHandle
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.AgendaRepository
import com.johnsontech.kanbantasker.core.domain.WorkspaceRepository
import com.johnsontech.kanbantasker.core.model.AgendaQuery
import com.johnsontech.kanbantasker.core.model.InstantValue
import com.johnsontech.kanbantasker.core.model.ScheduleAgenda
import com.johnsontech.kanbantasker.core.model.ScheduleDisplayMode
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.TimeZone

@OptIn(ExperimentalCoroutinesApi::class)
class SchedulerViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val repository = mockk<AgendaRepository>()
    private val workspaces = mockk<WorkspaceRepository>()
    private val selectedWorkspace = MutableStateFlow<Int?>(3)

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        every { workspaces.selectedWorkspaceId } returns selectedWorkspace
        coEvery { repository.schedule(any()) } answers {
            val query = firstArg<AgendaQuery>()
            Outcome.Success(
                ScheduleAgenda(
                    from = query.from ?: InstantValue(Instant.EPOCH),
                    to = query.to ?: InstantValue(Instant.EPOCH),
                ),
            )
        }
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `schedule does not load until its screen becomes active`() =
        runTest(dispatcher) {
            val viewModel = SchedulerViewModel(repository, workspaces, SavedStateHandle())
            advanceUntilIdle()

            coVerify(exactly = 0) { repository.schedule(any()) }
            viewModel.setActive(true)
            advanceUntilIdle()

            coVerify(exactly = 1) { repository.schedule(match { it.workspaceId == 3 }) }
            assertFalse(viewModel.state.value.loading)
        }

    @Test
    fun `timezone change replaces an in-flight snapshot and clears loading`() =
        runTest(dispatcher) {
            val originalZone = TimeZone.getDefault()
            try {
                TimeZone.setDefault(TimeZone.getTimeZone("Pacific/Honolulu"))
                val oldReply = CompletableDeferred<Outcome<ScheduleAgenda>>()
                coEvery { repository.schedule(match { it.timeZoneId == "Pacific/Honolulu" }) } coAnswers { oldReply.await() }
                val viewModel = SchedulerViewModel(repository, workspaces, SavedStateHandle())
                advanceUntilIdle()
                viewModel.setActive(true)
                advanceUntilIdle()
                coVerify(exactly = 1) { repository.schedule(match { it.timeZoneId == "Pacific/Honolulu" }) }

                val original = viewModel.state.value
                TimeZone.setDefault(TimeZone.getTimeZone("Pacific/Kiritimati"))
                viewModel.refreshTimeZone()
                advanceUntilIdle()
                viewModel.refreshTimeZone()
                advanceUntilIdle()

                val queries = mutableListOf<AgendaQuery>()
                coVerify(exactly = 2) { repository.schedule(capture(queries)) }
                assertEquals(listOf("Pacific/Honolulu", "Pacific/Kiritimati"), queries.map { it.timeZoneId })
                val state = viewModel.state.value
                assertEquals(ZoneId.of("Pacific/Kiritimati"), state.zoneId)
                assertEquals(original.today.plusDays(1), state.today)
                assertEquals(original.selectedDate, state.selectedDate)
                assertEquals(queries.last().from, state.agenda?.from)
                assertFalse(state.loading)
            } finally {
                TimeZone.setDefault(originalZone)
            }
        }

    @Test
    fun `snapshot Day navigation keeps the skipped date empty without an API call`() =
        runTest(dispatcher) {
            val original = TimeZone.getDefault()
            try {
                TimeZone.setDefault(TimeZone.getTimeZone("Pacific/Apia"))
                val model = SchedulerViewModel(repository, workspaces, SavedStateHandle())
                advanceUntilIdle()
                val skipped = LocalDate.of(2011, 12, 30)
                model.selectDate(skipped.minusDays(1))
                model.setMode(SchedulerMode.DAY)
                model.setActive(true)
                advanceUntilIdle()
                model.movePeriod(1)
                advanceUntilIdle()
                assertEquals(skipped, model.state.value.selectedDate)
                assertEquals(
                    0,
                    model.state.value.agenda
                        ?.occurrences
                        ?.size,
                )
                assertFalse(model.state.value.loading)
                coVerify(exactly = 1) { repository.schedule(any()) }
                model.movePeriod(1)
                advanceUntilIdle()
                assertEquals(skipped.plusDays(1), model.state.value.selectedDate)
                coVerify(exactly = 2) { repository.schedule(any()) }
            } finally {
                TimeZone.setDefault(original)
            }
        }

    @Test
    fun `leaving and reopening scheduler retains selection and revalidates its saved filters`() =
        runTest(dispatcher) {
            val saved = SavedStateHandle()
            val model = SchedulerViewModel(repository, workspaces, saved)
            val date = LocalDate.of(2026, 11, 20)
            model.selectDate(date)
            model.setMode(SchedulerMode.DAY)
            model.setActive(true)
            advanceUntilIdle()
            model.openFilters()
            model.updateDraft { it.copy(query = "planning", displayMode = ScheduleDisplayMode.WORK_BLOCKS) }
            model.applyFilters()
            advanceUntilIdle()
            model.setActive(false)
            model.setActive(true)
            advanceUntilIdle()
            assertEquals(date, model.state.value.selectedDate)
            assertEquals(SchedulerMode.DAY, model.state.value.mode)
            assertEquals("planning", model.state.value.filters.query)
            coVerify(exactly = 2) { repository.schedule(match { it.query == "planning" }) }

            val restored = SchedulerViewModel(repository, workspaces, SavedStateHandle(saved.keys().associateWith { saved.get<Any?>(it) }))
            advanceUntilIdle()
            assertFalse(restored.state.value.active)
            assertEquals(date, restored.state.value.selectedDate)
            assertEquals(SchedulerMode.DAY, restored.state.value.mode)
            assertEquals(model.state.value.filters, restored.state.value.filters)
        }

    @Test
    fun `draft filters make no request until Done applies them`() =
        runTest(dispatcher) {
            val viewModel = SchedulerViewModel(repository, workspaces, SavedStateHandle())
            viewModel.setActive(true)
            advanceUntilIdle()

            viewModel.openFilters()
            viewModel.updateDraft {
                it.copy(query = "release", boardId = 8, displayMode = ScheduleDisplayMode.WORK_BLOCKS)
            }
            advanceUntilIdle()
            coVerify(exactly = 1) { repository.schedule(any()) }

            viewModel.applyFilters()
            advanceUntilIdle()

            coVerify(exactly = 1) {
                repository.schedule(
                    match { it.query == "release" && it.boardId == 8 && it.displayMode == ScheduleDisplayMode.WORK_BLOCKS },
                )
            }
            assertEquals(8, viewModel.state.value.filters.boardId)
        }
}

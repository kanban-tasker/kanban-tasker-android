package com.johnsontech.kanbantasker.feature.agenda

import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.AgendaRepository
import com.johnsontech.kanbantasker.core.domain.BoardRepository
import com.johnsontech.kanbantasker.core.domain.WorkspaceRepository
import com.johnsontech.kanbantasker.core.model.AgendaQuery
import com.johnsontech.kanbantasker.core.model.CalendarAgenda
import com.johnsontech.kanbantasker.core.model.KanbanTask
import com.johnsontech.kanbantasker.core.model.MyPlateAgenda
import com.johnsontech.kanbantasker.core.model.TodayAgenda
import com.johnsontech.kanbantasker.core.model.Workspace
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AgendaViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val repository = mockk<AgendaRepository>()
    private val workspaces = mockk<WorkspaceRepository>()
    private val boards = mockk<BoardRepository>()
    private val selectedWorkspaceId = MutableStateFlow<Int?>(null)
    private val workspaceItems = MutableStateFlow<List<Workspace>>(emptyList())

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        every { workspaces.selectedWorkspaceId } returns selectedWorkspaceId
        every { workspaces.workspaces } returns workspaceItems
        coEvery { repository.today(any()) } returns Outcome.Success(TodayAgenda())
        coEvery { repository.myPlate(any()) } returns Outcome.Success(MyPlateAgenda())
        coEvery { repository.calendar(any()) } returns Outcome.Success(CalendarAgenda())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `calendar refresh updates today without changing the selected day`() =
        runTest(dispatcher) {
            val originalZone = java.util.TimeZone.getDefault()
            try {
                java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("GMT-12:00"))
                selectedWorkspaceId.value = WORKSPACE_ID
                val calendar = CalendarViewModel(repository, workspaces)
                advanceUntilIdle()
                val oldToday = calendar.state.value.today
                val selected = oldToday.minusDays(3)
                calendar.selectDate(selected)
                advanceUntilIdle()
                java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("GMT+14:00"))
                calendar.refresh()
                advanceUntilIdle()

                assertTrue(
                    calendar.state.value.today
                        .isAfter(oldToday),
                )
                assertEquals(java.time.LocalDate.now(), calendar.state.value.today)
                assertEquals(selected, calendar.state.value.selectedDate)
                assertEquals(java.time.YearMonth.from(selected), calendar.state.value.month)
            } finally {
                java.util.TimeZone.setDefault(originalZone)
            }
        }

    @Test
    fun `missing workspace makes no agenda requests for current or all scope`() =
        runTest(dispatcher) {
            val today = TodayViewModel(repository, workspaces, boards)
            val myPlate = MyPlateViewModel(repository, workspaces, boards)
            val calendar = CalendarViewModel(repository, workspaces)
            advanceUntilIdle()

            today.toggleScope()
            myPlate.selectAllWorkspaces()
            advanceUntilIdle()

            coVerify(exactly = 0) { repository.today(any()) }
            coVerify(exactly = 0) { repository.myPlate(any()) }
            coVerify(exactly = 0) { repository.calendar(any()) }
            assertFalse(today.state.value.loading)
            assertFalse(myPlate.state.value.loading)
            assertFalse(calendar.state.value.loading)
        }

    @Test
    fun `workspace selection refreshes every agenda with the selected id`() =
        runTest(dispatcher) {
            val today = TodayViewModel(repository, workspaces, boards)
            val myPlate = MyPlateViewModel(repository, workspaces, boards)
            val calendar = CalendarViewModel(repository, workspaces)
            advanceUntilIdle()

            selectedWorkspaceId.value = WORKSPACE_ID
            advanceUntilIdle()

            coVerify(exactly = 1) { repository.today(match { it.workspaceId == WORKSPACE_ID }) }
            coVerify(exactly = 1) { repository.myPlate(match { it.workspaceId == WORKSPACE_ID }) }
            coVerify(exactly = 1) { repository.calendar(match { it.workspaceId == WORKSPACE_ID }) }
            assertNotNull(today.state.value.agenda)
            assertNotNull(myPlate.state.value.agenda)
            assertNotNull(calendar.state.value.agenda)
        }

    @Test
    fun `reactivating Today authoritatively refreshes retained agenda content`() =
        runTest(dispatcher) {
            selectedWorkspaceId.value = WORKSPACE_ID
            coEvery { repository.today(any()) } returnsMany
                listOf(
                    Outcome.Success(TodayAgenda(highPriority = listOf(task("Normal before edit")))),
                    Outcome.Success(TodayAgenda(highPriority = listOf(task("High after edit")))),
                )
            val viewModel = TodayViewModel(repository, workspaces, boards)
            advanceUntilIdle()

            viewModel.onActivated()
            advanceUntilIdle()

            coVerify(exactly = 2) { repository.today(match { it.workspaceId == WORKSPACE_ID }) }
            assertEquals(
                "High after edit",
                viewModel.state.value.agenda
                    ?.highPriority
                    ?.single()
                    ?.title,
            )
        }

    @Test
    fun `activating Today does not duplicate an initial refresh already in flight`() =
        runTest(dispatcher) {
            selectedWorkspaceId.value = WORKSPACE_ID
            val requestStarted = CompletableDeferred<Unit>()
            val response = CompletableDeferred<Outcome<TodayAgenda>>()
            coEvery { repository.today(any()) } coAnswers {
                requestStarted.complete(Unit)
                response.await()
            }
            val viewModel = TodayViewModel(repository, workspaces, boards)
            runCurrent()
            assertTrue(requestStarted.isCompleted)

            viewModel.onActivated()
            runCurrent()

            coVerify(exactly = 1) { repository.today(match { it.workspaceId == WORKSPACE_ID }) }
            response.complete(Outcome.Success(TodayAgenda()))
            advanceUntilIdle()
        }

    @Test
    fun `late response from the previous workspace cannot replace the current agenda`() =
        runTest(dispatcher) {
            val firstRequestStarted = CompletableDeferred<Unit>()
            coEvery { repository.today(any()) } coAnswers {
                val query = firstArg<AgendaQuery>()
                if (query.workspaceId == FIRST_WORKSPACE_ID) {
                    firstRequestStarted.complete(Unit)
                    try {
                        awaitCancellation()
                    } catch (_: CancellationException) {
                        // Simulate a transport that still returns after cancellation.
                    }
                    Outcome.Success(TodayAgenda(dueToday = listOf(task("Stale"))))
                } else {
                    Outcome.Success(TodayAgenda(dueToday = listOf(task("Current"))))
                }
            }
            val viewModel = TodayViewModel(repository, workspaces, boards)
            advanceUntilIdle()

            selectedWorkspaceId.value = FIRST_WORKSPACE_ID
            runCurrent()
            assertTrue(firstRequestStarted.isCompleted)
            selectedWorkspaceId.value = WORKSPACE_ID
            advanceUntilIdle()

            assertEquals(
                "Current",
                viewModel.state.value.agenda
                    ?.dueToday
                    ?.single()
                    ?.title,
            )
            coVerify(exactly = 1) { repository.today(match { it.workspaceId == FIRST_WORKSPACE_ID }) }
            coVerify(exactly = 1) { repository.today(match { it.workspaceId == WORKSPACE_ID }) }
        }

    private fun task(title: String) = KanbanTask(id = 1, boardId = 1, title = title, category = "To Do")

    private companion object {
        const val FIRST_WORKSPACE_ID = 7
        const val WORKSPACE_ID = 8
    }
}

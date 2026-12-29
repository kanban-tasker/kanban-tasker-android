package com.johnsontech.kanbantasker.feature.lists

import androidx.lifecycle.SavedStateHandle
import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.BoardRepository
import com.johnsontech.kanbantasker.core.domain.ListsRepository
import com.johnsontech.kanbantasker.core.domain.WorkspaceRepository
import com.johnsontech.kanbantasker.core.model.TaskList
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ListsRefreshTest {
    private val dispatcher = StandardTestDispatcher()
    private val repository = mockk<ListsRepository>()
    private val selectedWorkspace = MutableStateFlow<Int?>(7)
    private val cachedLists = MutableStateFlow<List<TaskList>>(emptyList())

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        every { repository.lists(any()) } returns cachedLists
        coEvery { repository.refresh(any()) } returns Outcome.Success(emptyList())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `initial empty cache stays loading until refresh completes`() =
        runTest(dispatcher) {
            val pending = CompletableDeferred<Outcome<List<TaskList>>>()
            coEvery { repository.refresh(7) } coAnswers { pending.await() }
            val model = createModel()
            runCurrent()

            assertTrue(model.state.value.loading)
            assertTrue(model.state.value.refreshing)
            assertEquals(emptyList<TaskList>(), model.state.value.lists)

            pending.complete(Outcome.Success(emptyList()))
            advanceUntilIdle()
            assertFalse(model.state.value.loading)
            assertFalse(model.state.value.refreshing)
            assertEquals(emptyList<TaskList>(), model.state.value.lists)
        }

    @Test
    fun `initial refresh failure ends loading and allows retry`() =
        runTest(dispatcher) {
            val pending = CompletableDeferred<Outcome<List<TaskList>>>()
            coEvery { repository.refresh(7) } coAnswers { pending.await() }
            val model = createModel()
            runCurrent()
            val error = AppError.Network("Offline")

            pending.complete(Outcome.Failure(error))
            advanceUntilIdle()
            assertFalse(model.state.value.loading)
            assertFalse(model.state.value.refreshing)
            assertEquals(error, model.state.value.error)

            coEvery { repository.refresh(7) } returns Outcome.Success(emptyList())
            model.refresh()
            advanceUntilIdle()
            assertEquals(null, model.state.value.error)
            assertFalse(model.state.value.loading)
        }

    @Test
    fun `nonempty initial cache is visible while refresh remains in flight`() =
        runTest(dispatcher) {
            val existing = TaskList(id = 3, workspaceId = 7, name = "Existing")
            cachedLists.value = listOf(existing)
            val pending = CompletableDeferred<Outcome<List<TaskList>>>()
            coEvery { repository.refresh(7) } coAnswers { pending.await() }
            val model = createModel()
            runCurrent()

            assertFalse(model.state.value.loading)
            assertTrue(model.state.value.refreshing)
            assertEquals(listOf(existing), model.state.value.lists)

            pending.complete(Outcome.Success(listOf(existing)))
            advanceUntilIdle()
        }

    @Test
    fun `no selected workspace is not a pending initial load`() =
        runTest(dispatcher) {
            selectedWorkspace.value = null
            val model = createModel()
            advanceUntilIdle()

            assertFalse(model.state.value.loading)
            assertFalse(model.state.value.refreshing)
            coVerify(exactly = 0) { repository.refresh(any()) }
        }

    @Test
    fun `refresh discovers a list created by another client from an empty cache`() =
        runTest(dispatcher) {
            val model = createModel()
            advanceUntilIdle()
            val remote = TaskList(id = 3, workspaceId = 7, name = "Created elsewhere")
            coEvery { repository.refresh(7) } coAnswers {
                cachedLists.value = listOf(remote)
                Outcome.Success(listOf(remote))
            }

            model.refresh()
            advanceUntilIdle()

            assertEquals(listOf(remote), model.state.value.lists)
            assertFalse(model.state.value.refreshing)
            assertEquals(null, model.state.value.error)
        }

    @Test
    fun `repeated refresh is coalesced and cached content stays visible`() =
        runTest(dispatcher) {
            val existing = TaskList(id = 3, workspaceId = 7, name = "Existing")
            cachedLists.value = listOf(existing)
            val model = createModel()
            advanceUntilIdle()
            val pending = CompletableDeferred<Outcome<List<TaskList>>>()
            coEvery { repository.refresh(7) } coAnswers { pending.await() }

            model.refresh()
            model.refresh()
            runCurrent()

            assertTrue(model.state.value.refreshing)
            assertFalse(model.state.value.loading)
            assertEquals(listOf(existing), model.state.value.lists)
            coVerify(exactly = 2) { repository.refresh(7) } // Initial load plus one explicit refresh.
            pending.complete(Outcome.Success(listOf(existing)))
            advanceUntilIdle()
            assertFalse(model.state.value.refreshing)
        }

    @Test
    fun `refresh failure retains content and permits a successful retry`() =
        runTest(dispatcher) {
            val existing = TaskList(id = 3, workspaceId = 7, name = "Existing")
            cachedLists.value = listOf(existing)
            val model = createModel()
            advanceUntilIdle()
            val error = AppError.Network("Offline")
            coEvery { repository.refresh(7) } returnsMany listOf(Outcome.Failure(error), Outcome.Success(listOf(existing)))

            model.refresh()
            advanceUntilIdle()
            assertEquals(error, model.state.value.error)
            assertEquals(listOf(existing), model.state.value.lists)
            assertFalse(model.state.value.refreshing)

            model.refresh()
            advanceUntilIdle()
            assertEquals(null, model.state.value.error)
            assertFalse(model.state.value.refreshing)
        }

    @Test
    fun `stale workspace refresh cannot replace current loading or error state`() =
        runTest(dispatcher) {
            val model = createModel()
            advanceUntilIdle()
            val oldResult = CompletableDeferred<Outcome<List<TaskList>>>()
            coEvery { repository.refresh(7) } coAnswers { withContext(NonCancellable) { oldResult.await() } }
            model.refresh()
            runCurrent()

            selectedWorkspace.value = 8
            runCurrent()
            oldResult.complete(Outcome.Failure(AppError.Network("Old workspace failure")))
            advanceUntilIdle()

            assertEquals(8, model.state.value.workspaceId)
            assertEquals(null, model.state.value.error)
            assertFalse(model.state.value.refreshing)
            coVerify(exactly = 1) { repository.refresh(8) }
            model.refresh(7)
            advanceUntilIdle()
            coVerify(exactly = 2) { repository.refresh(7) }
        }

    private fun createModel(): ListsViewModel {
        val workspaces = mockk<WorkspaceRepository>()
        every { workspaces.selectedWorkspaceId } returns selectedWorkspace
        val boards = mockk<BoardRepository>()
        every { boards.boards(any()) } returns flowOf(emptyList())
        return ListsViewModel(repository, boards, workspaces, SavedStateHandle())
    }
}

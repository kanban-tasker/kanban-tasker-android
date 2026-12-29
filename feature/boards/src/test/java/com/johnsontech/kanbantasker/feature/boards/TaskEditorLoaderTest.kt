package com.johnsontech.kanbantasker.feature.boards

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.TaskEditorRepository
import com.johnsontech.kanbantasker.core.model.Board
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.TaskEditorContent
import com.johnsontech.kanbantasker.core.model.TaskEditorContext
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TaskEditorLoaderTest {
    private val repository = mockk<TaskEditorRepository>()
    private val owner = CollectionOwner("test", 17, 1, 1)
    private val owners = MutableStateFlow<CollectionOwner?>(owner)
    private val request = TaskEditorOpenRequest(9, 3, null, "Open")
    private val content = TaskEditorContent(TaskEditorContext(Board(3, workspaceId = 9, name = "Delivery"), emptyList(), emptyList()), null)
    private val store = TaskEditorStateStore()
    private val published = mutableListOf<TaskEditorOpenRequest>()
    private var authorityResets = 0

    @Test
    fun `opening same request is single flight and late old route cannot replace current route`() =
        runTest {
            val gate = CompletableDeferred<Unit>()
            val loader = loader()
            coEvery { repository.load(9, 3, null, owner) } coAnswers {
                withContext(NonCancellable) { gate.await() }
                Outcome.Success(content)
            }
            coEvery { repository.load(9, 4, null, owner) } returns
                Outcome.Success(content.copy(context = content.context.copy(board = Board(4, workspaceId = 9, name = "Other"))))
            loader.open(request)
            loader.open(request)
            runCurrent()
            assertTrue(store.value.initializing)
            val next = request.copy(boardId = 4)
            loader.open(next)
            runCurrent()
            gate.complete(Unit)
            runCurrent()
            assertEquals(listOf(next), published)
            coVerify(exactly = 1) { repository.load(9, 3, null, owner) }
        }

    @Test
    fun `failure is explicit not a blank existing-task editor and retry performs only a read`() =
        runTest {
            val loader = loader()
            val existing = request.copy(taskId = 41)
            coEvery { repository.load(9, 3, 41, owner) } returns Outcome.Failure(AppError.Network("Unavailable"))
            loader.open(existing)
            runCurrent()
            assertFalse(store.value.initializing)
            assertTrue(store.value.initializationFailure is AppError.Network)
            assertFalse(store.value.canSave)
            assertEquals(41, store.value.requestedTaskId)
            assertNull(store.value.taskId)
            loader.retry()
            runCurrent()
            coVerify(exactly = 2) { repository.load(9, 3, 41, owner) }
            assertTrue(published.isEmpty())
        }

    @Test
    fun `same account access generation change clears loaded content and never autoloads replacement`() =
        runTest {
            val loader = loader()
            coEvery { repository.load(9, 3, null, owner) } returns Outcome.Success(content)
            loader.open(request)
            runCurrent()
            store.update { copy(title = "Protected draft", availableTags = emptyList()) }
            owners.value = owner.copy(accessGeneration = 2)
            runCurrent()
            assertEquals("", store.value.title)
            assertTrue(store.value.initializationFailure is AppError.Access)
            assertEquals(1, authorityResets)
            coVerify(exactly = 1) { repository.load(any(), any(), any(), any()) }
        }

    @Test
    fun `denial during held response fences late result and clears draft authority`() =
        runTest {
            val gate = CompletableDeferred<Unit>()
            val loader = loader()
            coEvery { repository.load(9, 3, null, owner) } coAnswers {
                withContext(NonCancellable) { gate.await() }
                Outcome.Success(content)
            }
            loader.open(request)
            runCurrent()
            owners.value = null
            runCurrent()
            gate.complete(Unit)
            runCurrent()
            assertTrue(published.isEmpty())
            assertTrue(store.value.initializationFailure is AppError.Access)
            assertEquals(1, authorityResets)
        }

    @Test
    fun `signed out startup makes no content call and close fences held result`() =
        runTest {
            val loader = loader()
            owners.value = null
            loader.open(request)
            runCurrent()
            assertTrue(store.value.initializationFailure is AppError.Authentication)
            coVerify(exactly = 0) { repository.load(any(), any(), any(), any()) }
            owners.value = owner
            val gate = CompletableDeferred<Unit>()
            coEvery { repository.load(9, 3, null, owner) } coAnswers {
                withContext(NonCancellable) { gate.await() }
                Outcome.Success(content)
            }
            loader.retry()
            runCurrent()
            loader.close()
            store.generation.advance()
            gate.complete(Unit)
            runCurrent()
            assertTrue(published.isEmpty())
        }

    private fun TestScope.loader(): TaskEditorLoader {
        every { repository.collectionOwner } returns owners
        return TaskEditorLoader(repository, store, backgroundScope, { next, _, _, _ ->
            published.add(next)
            store.update { copy(initializing = false) }
        }, { authorityResets++ })
    }
}

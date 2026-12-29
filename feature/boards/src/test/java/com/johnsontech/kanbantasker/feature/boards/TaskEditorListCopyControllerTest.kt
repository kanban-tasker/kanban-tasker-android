package com.johnsontech.kanbantasker.feature.boards

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.BoardRepository
import com.johnsontech.kanbantasker.core.domain.ListReadRepository
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.CollectionPage
import com.johnsontech.kanbantasker.core.model.InstantValue
import com.johnsontech.kanbantasker.core.model.ListCatalogItem
import com.johnsontech.kanbantasker.core.model.ListCatalogPage
import com.johnsontech.kanbantasker.core.model.TaskListItem
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

@OptIn(ExperimentalCoroutinesApi::class)
class TaskEditorListCopyControllerTest {
    private val owner = CollectionOwner("test", 17, 1, 1)
    private val owners = MutableStateFlow<CollectionOwner?>(owner)
    private val reader = mockk<ListReadRepository>()
    private val writer = mockk<BoardRepository>()
    private val store = TaskEditorStateStore()

    @Test
    fun `binding is lazy and uses metadata only after actual picker open`() =
        runTest {
            val picker = picker()
            runCurrent()
            coVerify(exactly = 0) { reader.lists(any(), any(), any(), any(), any(), any()) }
            picker.handle(TaskEditorListCopyAction.Open(store.value.listCopy.window))
            runCurrent()
            assertEquals(
                listOf(12),
                store.value.listCopy.items
                    .map { it.id },
            )
            assertEquals("Raw title", store.value.title)
            assertEquals("Raw notes", store.value.description)
            coVerify(exactly = 0) { reader.items(any(), any(), any()) }
            coVerify(exactly = 0) { reader.metadata(any(), any(), any()) }
        }

    @Test
    fun `all thousand targets remain reachable with at most two hundred retained rows`() =
        runTest {
            val picker = picker()
            coEvery { reader.lists(owner, 9, "", any(), null, true) } coAnswers {
                val start = arg<String?>(3)?.toInt() ?: 0
                Outcome.Success(page((start + 1..start + 50).map(::row), if (start < 950) "${start + 50}" else null, 1000))
            }
            picker.handle(TaskEditorListCopyAction.Open(store.value.listCopy.window))
            runCurrent()
            val visited = mutableSetOf<Int>()
            repeat(20) {
                val state = store.value.listCopy
                assertTrue(state.items.size <= 200)
                assertEquals(1000, state.totalCount)
                visited.addAll(state.items.map { it.id })
                picker.handle(TaskEditorListCopyAction.More(state.window))
                runCurrent()
            }
            assertEquals((1..1000).toSet(), visited)
            assertFalse(store.value.listCopy.hasMore)
            coVerify(exactly = 20) { reader.lists(any(), any(), any(), any(), any(), true) }
        }

    @Test
    fun `held old search denial cannot clear replacement window`() =
        runTest {
            val picker = picker()
            val gate = CompletableDeferred<Unit>()
            coEvery { reader.lists(owner, 9, "", null, null, true) } coAnswers {
                withContext(NonCancellable) { gate.await() }
                Outcome.Failure(AppError.Access("Old denied"))
            }
            picker.handle(TaskEditorListCopyAction.Open(store.value.listCopy.window))
            runCurrent()
            picker.handle(TaskEditorListCopyAction.Search(store.value.listCopy.window, "needle"))
            runCurrent()
            gate.complete(Unit)
            runCurrent()
            assertEquals("needle", store.value.listCopy.query)
            assertEquals(
                listOf(12),
                store.value.listCopy.items
                    .map { it.id },
            )
            assertNull(store.value.listCopy.error)
        }

    @Test
    fun `queued old window copy and continuation do not dispatch under replacement query`() =
        runTest {
            val picker = opened()
            val old = store.value.listCopy.window
            picker.handle(TaskEditorListCopyAction.Search(old, "replacement"))
            picker.handle(TaskEditorListCopyAction.Copy(old, 12))
            picker.handle(TaskEditorListCopyAction.More(old))
            runCurrent()
            coVerify(exactly = 0) { writer.copyTaskToList(any(), any(), any()) }
            coVerify(exactly = 0) { reader.lists(any(), any(), any(), "next", any(), any()) }
        }

    @Test
    fun `queued copy verifies owner before dispatch even before observer runs`() =
        runTest {
            val picker = opened()
            picker.handle(TaskEditorListCopyAction.Copy(store.value.listCopy.window, 12))
            owners.value = null
            runCurrent()
            coVerify(exactly = 0) { writer.copyTaskToList(any(), any(), any()) }
            assertTrue(
                store.value.listCopy.items
                    .isEmpty(),
            )
        }

    @Test
    fun `same task ID reopened presentation cannot receive old held page`() =
        runTest {
            val picker = picker()
            val gate = CompletableDeferred<Unit>()
            coEvery { reader.lists(owner, 9, "", null, null, true) } coAnswers {
                withContext(NonCancellable) { gate.await() }
                Outcome.Success(page(listOf(row(88))))
            }
            picker.handle(TaskEditorListCopyAction.Open(store.value.listCopy.window))
            runCurrent()
            picker.clear()
            store.generation.advance()
            picker.bind(owner, store.generation.current())
            gate.complete(Unit)
            runCurrent()
            assertFalse(store.value.listCopy.visible)
            assertTrue(
                store.value.listCopy.items
                    .isEmpty(),
            )
        }

    @Test
    fun `known copy receipt survives search change without metadata refresh or raw draft replacement`() =
        runTest {
            val picker = opened()
            val gate = CompletableDeferred<Unit>()
            val receipt = TaskListItem(71, 12, "Original task")
            coEvery { writer.copyTaskToList(9, 12, 41) } coAnswers {
                gate.await()
                Outcome.Success(receipt)
            }
            picker.handle(TaskEditorListCopyAction.Copy(store.value.listCopy.window, 12))
            runCurrent()
            picker.handle(TaskEditorListCopyAction.Search(store.value.listCopy.window, "replacement"))
            runCurrent()
            gate.complete(Unit)
            runCurrent()
            assertEquals(receipt, picker.acceptedCopy?.item)
            assertEquals("replacement", store.value.listCopy.query)
            assertEquals("Copied to Inbox.", store.value.operationMessage)
            assertEquals("Raw title", store.value.title)
            assertEquals("Raw notes", store.value.description)
            coVerify(exactly = 1) { writer.copyTaskToList(9, 12, 41) }
            coVerify(exactly = 2) { reader.lists(any(), any(), any(), any(), any(), any()) }
        }

    @Test
    fun `accepted old copy is retained but cannot publish into replacement editor`() =
        runTest {
            val picker = opened()
            val gate = CompletableDeferred<Unit>()
            val receipt = TaskListItem(71, 12, "Original task")
            coEvery { writer.copyTaskToList(9, 12, 41) } coAnswers {
                gate.await()
                Outcome.Success(receipt)
            }
            picker.handle(TaskEditorListCopyAction.Copy(store.value.listCopy.window, 12))
            runCurrent()
            picker.clear()
            store.generation.advance()
            store.replace(TaskEditorUiState(workspaceId = 10, taskId = 41, title = "New draft", lifecycleBusy = true))
            picker.bind(owner, store.generation.current())
            gate.complete(Unit)
            runCurrent()
            assertEquals(receipt, picker.acceptedCopy?.item)
            assertEquals("New draft", store.value.title)
            assertTrue(store.value.lifecycleBusy)
            assertNull(store.value.operationMessage)
        }

    @Test
    fun `archived destinations retain identity counts and remain copyable`() =
        runTest {
            val picker = picker()
            val archived = row(12).copy(archivedAt = InstantValue(Instant.EPOCH))
            coEvery { reader.lists(owner, 9, "", null, null, true) } returns Outcome.Success(page(listOf(archived)))
            picker.handle(TaskEditorListCopyAction.Open(store.value.listCopy.window))
            runCurrent()
            picker.handle(TaskEditorListCopyAction.Copy(store.value.listCopy.window, 12))
            runCurrent()
            assertEquals(
                archived,
                store.value.listCopy.items
                    .single(),
            )
            coVerify(exactly = 1) { writer.copyTaskToList(9, 12, 41) }
        }

    @Test
    fun `foreign oversized duplicate and missing aggregate pages fail closed`() =
        runTest {
            val picker = picker()
            val invalid =
                listOf(
                    page(listOf(row(12).copy(workspaceId = 10))),
                    page((1..51).map(::row)),
                    page(listOf(row(12), row(12))),
                    page(listOf(row(12))).copy(page = CollectionPage(listOf(row(12)), null, "v1", null)),
                )
            for (bad in invalid) {
                coEvery { reader.lists(owner, 9, "", null, null, true) } returns Outcome.Success(bad)
                picker.handle(TaskEditorListCopyAction.Open(store.value.listCopy.window))
                runCurrent()
                assertTrue(
                    store.value.listCopy.items
                        .isEmpty(),
                )
                assertTrue(store.value.listCopy.requiresRefresh)
            }
        }

    @Test
    fun `stale continuation stops and explicit refresh uses visible real ID anchor`() =
        runTest {
            val picker = picker()
            coEvery { reader.lists(owner, 9, "", null, null, true) } returns Outcome.Success(page(listOf(row(12)), "next"))
            coEvery { reader.lists(owner, 9, "", "next", null, true) } returns
                Outcome.Success(page(listOf(row(13))).copy(page = CollectionPage(listOf(row(13)), null, "v2", null)))
            coEvery { reader.lists(owner, 9, "", null, 12, true) } returns
                Outcome.Success(page(listOf(row(12))).copy(isAnchoredWindow = true))
            picker.handle(TaskEditorListCopyAction.Open(store.value.listCopy.window))
            runCurrent()
            picker.handle(TaskEditorListCopyAction.More(store.value.listCopy.window))
            runCurrent()
            assertEquals(
                listOf(12),
                store.value.listCopy.items
                    .map { it.id },
            )
            assertTrue(store.value.listCopy.requiresRefresh)
            picker.handle(TaskEditorListCopyAction.Refresh(store.value.listCopy.window))
            runCurrent()
            assertFalse(store.value.listCopy.requiresRefresh)
            coVerify(exactly = 1) { reader.lists(owner, 9, "", null, 12, true) }
        }

    @Test
    fun `duplicate continuation or aggregate smaller than projected retained rows is rejected`() =
        runTest {
            val picker = picker()
            coEvery { reader.lists(owner, 9, "", null, null, true) } returns Outcome.Success(page(listOf(row(12)), "next", 1))
            for (incoming in listOf(row(12), row(13))) {
                picker.handle(TaskEditorListCopyAction.Open(store.value.listCopy.window))
                runCurrent()
                coEvery { reader.lists(owner, 9, "", "next", null, true) } returns Outcome.Success(page(listOf(incoming)))
                picker.handle(TaskEditorListCopyAction.More(store.value.listCopy.window))
                runCurrent()
                assertEquals(
                    listOf(12),
                    store.value.listCopy.items
                        .map { it.id },
                )
                assertEquals(1, store.value.listCopy.totalCount)
                assertTrue(store.value.listCopy.requiresRefresh)
            }
        }

    @Test
    fun `transient refresh preserves healthy rows counts and draft and rejects wrong anchor`() =
        runTest {
            val picker = opened()
            coEvery { reader.lists(owner, 9, "", null, 12, true) } returns Outcome.Failure(AppError.Network("Unavailable"))
            picker.handle(TaskEditorListCopyAction.Refresh(store.value.listCopy.window))
            runCurrent()
            assertEquals(
                listOf(12),
                store.value.listCopy.items
                    .map { it.id },
            )
            assertEquals(1, store.value.listCopy.totalCount)
            assertEquals("Raw title", store.value.title)
            coEvery { reader.lists(owner, 9, "", null, 12, true) } returns
                Outcome.Success(page(listOf(row(13))).copy(isAnchoredWindow = true))
            picker.handle(TaskEditorListCopyAction.Refresh(store.value.listCopy.window))
            runCurrent()
            assertEquals(
                listOf(12),
                store.value.listCopy.items
                    .map { it.id },
            )
            assertTrue(store.value.listCopy.requiresRefresh)
        }

    @Test
    fun `failed next window keeps prior two hundred targets available for reanchor`() =
        runTest {
            val picker = picker()
            coEvery { reader.lists(owner, 9, "", any(), null, true) } coAnswers {
                val start = arg<String?>(3)?.toInt() ?: 0
                if (start == 200) {
                    Outcome.Failure(AppError.Network("Unavailable"))
                } else {
                    Outcome.Success(page((start + 1..start + 50).map(::row), "${start + 50}", 1000))
                }
            }
            picker.handle(TaskEditorListCopyAction.Open(store.value.listCopy.window))
            runCurrent()
            repeat(4) {
                picker.handle(TaskEditorListCopyAction.More(store.value.listCopy.window))
                runCurrent()
            }
            assertEquals(
                (1..200).toList(),
                store.value.listCopy.items
                    .map { it.id },
            )
            assertEquals(1000, store.value.listCopy.totalCount)
            assertTrue(store.value.listCopy.requiresRefresh)
        }

    @Test
    fun `anchored refresh continuation retains original query anchor without repeating its first row`() =
        runTest {
            val picker = opened()
            coEvery { reader.lists(owner, 9, "", null, 12, true) } returns
                Outcome.Success(page(listOf(row(12)), "anchored-next", 2).copy(isAnchoredWindow = true))
            coEvery { reader.lists(owner, 9, "", "anchored-next", 12, true) } returns
                Outcome.Success(page(listOf(row(13))).copy(isAnchoredWindow = true))
            picker.handle(TaskEditorListCopyAction.Refresh(store.value.listCopy.window))
            runCurrent()
            picker.handle(TaskEditorListCopyAction.More(store.value.listCopy.window))
            runCurrent()
            assertEquals(
                listOf(12, 13),
                store.value.listCopy.items
                    .map { it.id },
            )
            assertFalse(store.value.listCopy.requiresRefresh)
            coVerify(exactly = 1) { reader.lists(owner, 9, "", "anchored-next", 12, true) }
        }

    @Test
    fun `presentation replaced during suspended owner sample prevents copy dispatch`() =
        runTest {
            val picker = opened()
            val sample = CompletableDeferred<Unit>()
            every { reader.collectionOwner } returns
                flow {
                    sample.await()
                    emit(owner)
                }
            picker.handle(TaskEditorListCopyAction.Copy(store.value.listCopy.window, 12))
            runCurrent()
            picker.clear()
            store.generation.advance()
            picker.bind(owner, store.generation.current())
            sample.complete(Unit)
            runCurrent()
            coVerify(exactly = 0) { writer.copyTaskToList(any(), any(), any()) }
            assertNull(store.value.operationMessage)
        }

    @Test
    fun `known receipt survives suspended publication sample but does not enter replacement editor`() =
        runTest {
            val picker = opened()
            val response = CompletableDeferred<Unit>()
            val sample = CompletableDeferred<Unit>()
            val receipt = TaskListItem(71, 12, "Copied")
            coEvery { writer.copyTaskToList(9, 12, 41) } coAnswers {
                response.await()
                every { reader.collectionOwner } returns
                    flow {
                        sample.await()
                        emit(owner)
                    }
                Outcome.Success(receipt)
            }
            picker.handle(TaskEditorListCopyAction.Copy(store.value.listCopy.window, 12))
            runCurrent()
            response.complete(Unit)
            runCurrent()
            picker.clear()
            store.generation.advance()
            store.replace(TaskEditorUiState(workspaceId = 10, taskId = 41, title = "Replacement"))
            picker.bind(owner, store.generation.current())
            sample.complete(Unit)
            runCurrent()
            assertEquals(receipt, picker.acceptedCopy?.item)
            assertEquals(9, picker.acceptedCopy?.binding?.workspaceId)
            assertNull(store.value.operationMessage)
            assertFalse(store.value.listCopy.unconfirmedCopy)
        }

    @Test
    fun `uncertain copy remains blocked across search close and reopen until destination explicitly checked`() =
        runTest {
            val picker = opened()
            coEvery { writer.copyTaskToList(9, 12, 41) } returns Outcome.Failure(AppError.Network("503"))
            picker.handle(TaskEditorListCopyAction.Copy(store.value.listCopy.window, 12))
            runCurrent()
            assertTrue(store.value.listCopy.unconfirmedCopy)
            assertNull(store.value.listCopy.error)
            picker.handle(TaskEditorListCopyAction.Search(store.value.listCopy.window, "needle"))
            runCurrent()
            picker.handle(TaskEditorListCopyAction.Close(store.value.listCopy.window))
            picker.handle(TaskEditorListCopyAction.Open(store.value.listCopy.window))
            runCurrent()
            picker.handle(TaskEditorListCopyAction.Copy(store.value.listCopy.window, 12))
            runCurrent()
            coVerify(exactly = 1) { writer.copyTaskToList(9, 12, 41) }
            assertTrue(store.value.listCopy.canAcknowledgeCopy)
            picker.handle(TaskEditorListCopyAction.AcknowledgeDestinationChecked(store.value.listCopy.window))
            runCurrent()
            assertFalse(store.value.listCopy.unconfirmedCopy)
            coEvery { writer.copyTaskToList(9, 12, 41) } returns Outcome.Success(TaskListItem(72, 12, "New intent"))
            picker.handle(TaskEditorListCopyAction.Copy(store.value.listCopy.window, 12))
            runCurrent()
            coVerify(exactly = 2) { writer.copyTaskToList(9, 12, 41) }
            assertEquals(72, picker.acceptedCopy?.item?.id)
        }

    @Test
    fun `dispatched cancellation retains uncertainty without retry`() =
        runTest {
            val picker = opened()
            coEvery { writer.copyTaskToList(9, 12, 41) } throws CancellationException("Response lost")
            picker.handle(TaskEditorListCopyAction.Copy(store.value.listCopy.window, 12))
            runCurrent()
            assertTrue(store.value.listCopy.unconfirmedCopy)
            assertFalse(store.value.lifecycleBusy)
            picker.handle(TaskEditorListCopyAction.Copy(store.value.listCopy.window, 12))
            runCurrent()
            coVerify(exactly = 1) { writer.copyTaskToList(9, 12, 41) }
        }

    @Test
    fun `unvalidated unexpected response remains uncertain and cannot be acknowledged by another task`() =
        runTest {
            val picker = opened()
            coEvery { writer.copyTaskToList(9, 12, 41) } returns Outcome.Failure(AppError.Unexpected("Malformed receipt"))
            picker.handle(TaskEditorListCopyAction.Copy(store.value.listCopy.window, 12))
            runCurrent()
            picker.clear()
            store.generation.advance()
            store.replace(TaskEditorUiState(workspaceId = 9, taskId = 42))
            picker.bind(owner, store.generation.current())
            assertTrue(store.value.listCopy.unconfirmedCopy)
            assertFalse(store.value.listCopy.canAcknowledgeCopy)
            assertNull(store.value.operationMessage)
        }

    private fun TestScope.picker(): TaskEditorListCopyController {
        every { reader.collectionOwner } returns owners
        coEvery { reader.lists(owner, 9, any(), null, null, true) } returns Outcome.Success(page(listOf(row(12))))
        coEvery { writer.copyTaskToList(9, 12, 41) } returns Outcome.Success(TaskListItem(71, 12, "Copied"))
        store.replace(TaskEditorUiState(workspaceId = 9, boardId = 3, taskId = 41, title = "Raw title", description = "Raw notes"))
        return TaskEditorListCopyController(reader, writer, store, backgroundScope).also { it.bind(owner, store.generation.current()) }
    }

    private fun TestScope.opened(): TaskEditorListCopyController =
        picker().also {
            it.handle(TaskEditorListCopyAction.Open(store.value.listCopy.window))
            runCurrent()
        }
}

private fun row(id: Int) = ListCatalogItem(id, 9, "Inbox", "", "#0C66E4", "list.bullet", id, 0, 0)

private fun page(
    rows: List<ListCatalogItem>,
    next: String? = null,
    count: Int = rows.size,
) = ListCatalogPage(CollectionPage(rows, next, "v1", count), count, 0)

internal fun taskEditorListReads(owners: MutableStateFlow<CollectionOwner?>): ListReadRepository =
    mockk<ListReadRepository>().also {
        every { it.collectionOwner } returns owners
        coEvery { it.lists(any(), 9, any(), null, null, true) } returns Outcome.Success(page(listOf(row(12))))
    }

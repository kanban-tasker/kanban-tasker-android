package com.johnsontech.kanbantasker.feature.boards

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.AttachmentTransferRepository
import com.johnsontech.kanbantasker.core.domain.BoardRepository
import com.johnsontech.kanbantasker.core.model.AttachmentTransfer
import com.johnsontech.kanbantasker.core.model.AttachmentTransferPhase
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.CollectionPage
import com.johnsontech.kanbantasker.core.model.DownloadedAttachment
import com.johnsontech.kanbantasker.core.model.InstantValue
import com.johnsontech.kanbantasker.core.model.TaskAttachment
import com.johnsontech.kanbantasker.core.model.TaskAttachmentPage
import com.johnsontech.kanbantasker.core.model.TaskAttachmentPageQuery
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

@OptIn(ExperimentalCoroutinesApi::class)
class TaskEditorAttachmentControllerTest {
    @Test
    fun `known deletion stays acknowledged when following catalog refresh fails`() =
        runTest {
            val fixture = AttachmentControllerFixture(this)
            fixture.controller.refresh()
            advanceUntilIdle()
            coEvery { fixture.transfers.delete(9, 41, 8) } returns Outcome.Success(Unit)
            coEvery { fixture.repository.attachmentPage(fixture.owner, any()) } returns
                Outcome.Failure(AppError.Network("Refresh unavailable"))
            fixture.controller.handle(TaskEditorAction.DeleteAttachment(8, fixture.store.value.attachmentCatalog.identity))
            advanceUntilIdle()
            assertTrue(
                fixture.store.value.attachmentCatalog.items
                    .isEmpty(),
            )
            assertEquals(0, fixture.store.value.attachmentCatalog.totalCount)
            assertTrue(fixture.store.value.attachmentCatalog.error is AppError.Network)
            assertNull(fixture.store.value.retryAction)
            fixture.controller.handle(TaskEditorAction.RefreshAttachments)
            advanceUntilIdle()
            coVerify(exactly = 1) { fixture.transfers.delete(9, 41, 8) }
            coVerify(exactly = 0) { fixture.repository.task(any(), any()) }
        }

    @Test
    fun `held preview cannot publish into a replacement editor`() =
        runTest {
            val fixture = AttachmentControllerFixture(this)
            fixture.controller.refresh()
            advanceUntilIdle()
            val response = CompletableDeferred<Outcome<DownloadedAttachment>>()
            coEvery { fixture.transfers.download(9, 41, 8) } coAnswers { response.await() }
            fixture.controller.handle(
                TaskEditorAction.DownloadAttachment(8, windowIdentity = fixture.store.value.attachmentCatalog.identity),
            )
            runCurrent()
            fixture.open(42)
            fixture.store.update { copy(title = "New raw draft") }
            response.complete(Outcome.Success(DownloadedAttachment("fixture-path", "file.pdf", "application/pdf", 1)))
            advanceUntilIdle()
            assertNull(fixture.store.value.downloadedAttachment)
            assertEquals("New raw draft", fixture.store.value.title)
            assertFalse(fixture.store.value.attachmentBusy)
        }

    @Test
    fun `same-open authority denial retires a held preview without publishing protected content`() =
        runTest {
            val fixture = AttachmentControllerFixture(this)
            fixture.controller.refresh()
            advanceUntilIdle()
            val response = CompletableDeferred<Outcome<DownloadedAttachment>>()
            coEvery { fixture.transfers.download(9, 41, 8) } coAnswers { response.await() }
            fixture.controller.handle(
                TaskEditorAction.DownloadAttachment(8, windowIdentity = fixture.store.value.attachmentCatalog.identity),
            )
            runCurrent()
            coEvery { fixture.repository.attachmentPage(fixture.owner, any()) } returns Outcome.Failure(AppError.Access("Denied"))
            fixture.controller.refresh()
            runCurrent()
            response.complete(Outcome.Success(DownloadedAttachment("fixture-path", "file.pdf", "application/pdf", 1)))
            advanceUntilIdle()
            assertTrue(fixture.store.value.attachmentCatalog.authorityLost)
            assertNull(fixture.store.value.downloadedAttachment)
            assertFalse(fixture.store.value.attachmentBusy)
            assertEquals("Original draft", fixture.store.value.title)
        }

    @Test
    fun `denied failed refresh never admits staging or retry and successful authority read recovers`() =
        runTest {
            val fixture = AttachmentControllerFixture(this)
            fixture.controller.refresh()
            advanceUntilIdle()
            coEvery { fixture.repository.attachmentPage(fixture.owner, any()) } returns Outcome.Failure(AppError.Access("Denied"))
            fixture.controller.refresh()
            advanceUntilIdle()
            val held = CompletableDeferred<Outcome<TaskAttachmentPage>>()
            coEvery { fixture.repository.attachmentPage(fixture.owner, any()) } coAnswers { held.await() }
            fixture.controller.refresh()
            runCurrent()
            fixture.controller.handle(TaskEditorAction.SelectAttachments(listOf("content://fixture/selection")))
            fixture.controller.handle(TaskEditorAction.RetryAttachment("original-client-id"))
            runCurrent()
            held.complete(Outcome.Failure(AppError.Network("503 unavailable")))
            advanceUntilIdle()
            assertTrue(fixture.store.value.attachmentCatalog.authorityLost)
            fixture.controller.handle(TaskEditorAction.SelectAttachments(listOf("content://fixture/selection")))
            fixture.controller.handle(TaskEditorAction.RetryAttachment("original-client-id"))
            advanceUntilIdle()
            coVerify(exactly = 0) { fixture.transfers.stageAndSchedule(any(), any(), any()) }
            coVerify(exactly = 0) { fixture.transfers.retry(any()) }
            assertFalse(fixture.store.value.attachmentBusy)
            coEvery { fixture.repository.attachmentPage(fixture.owner, any()) } returns fixture.page()
            coEvery { fixture.transfers.stageAndSchedule(9, 41, any()) } returns Outcome.Success("new-client-id")
            fixture.controller.refresh()
            advanceUntilIdle()
            fixture.controller.handle(TaskEditorAction.SelectAttachments(listOf("content://fixture/selection")))
            advanceUntilIdle()
            coVerify(exactly = 1) { fixture.transfers.stageAndSchedule(9, 41, any()) }
            assertFalse(fixture.store.value.attachmentCatalog.authorityLost)
            coEvery { fixture.repository.attachmentPage(fixture.owner, any()) } returns Outcome.Failure(AppError.Access("Denied again"))
            fixture.controller.refresh()
            advanceUntilIdle()
            coEvery { fixture.repository.attachmentPage(fixture.owner, any()) } returns Outcome.Failure(AppError.RateLimited(1000))
            fixture.controller.refresh()
            advanceUntilIdle()
            fixture.controller.handle(TaskEditorAction.SelectAttachments(listOf("content://fixture/selection")))
            fixture.controller.handle(TaskEditorAction.RetryAttachment("original-client-id"))
            advanceUntilIdle()
            assertTrue(fixture.store.value.attachmentCatalog.authorityLost)
            coVerify(exactly = 1) { fixture.transfers.stageAndSchedule(any(), any(), any()) }
            coVerify(exactly = 0) { fixture.transfers.retry(any()) }
        }

    @Test
    fun `held deep deletion retains latest busy viewport and refreshes from a surviving real neighbor`() =
        runTest {
            val fixture = AttachmentControllerFixture(this)
            val reads = mutableListOf<TaskAttachmentPageQuery>()
            var deleted = false
            coEvery { fixture.repository.attachmentPage(fixture.owner, any()) } coAnswers {
                val query = secondArg<TaskAttachmentPageQuery>()
                reads += query
                val rows = (1..1000).filterNot { deleted && it == 700 }.map { id -> fixture.file(id) }
                val start = query.anchorAttachmentId?.let { id -> rows.indexOfFirst { it.id == id } } ?: 0
                val end = (start + 50).coerceAtMost(rows.size)
                Outcome.Success(
                    TaskAttachmentPage(
                        CollectionPage(rows.subList(start, end), end.takeIf { it < rows.size }?.toString(), "v1", rows.size),
                        query.anchorAttachmentId != null,
                    ),
                )
            }
            fixture.controller.refresh()
            advanceUntilIdle()
            while (fixture.store.value.attachmentCatalog.items
                    .last()
                    .id < 750
            ) {
                val catalog = fixture.store.value.attachmentCatalog
                fixture.controller.handle(TaskEditorAction.AttachmentViewport(catalog.identity, catalog.items.takeLast(10).map { it.id }))
                fixture.controller.handle(TaskEditorAction.ContinueAttachments(catalog.identity, preceding = false))
                advanceUntilIdle()
            }
            val identity = fixture.store.value.attachmentCatalog.identity
            fixture.controller.handle(TaskEditorAction.AttachmentViewport(identity, (700..709).toList()))
            val receipt = CompletableDeferred<Outcome<Unit>>()
            coEvery { fixture.transfers.delete(9, 41, 700) } coAnswers { receipt.await() }
            fixture.controller.handle(TaskEditorAction.DeleteAttachment(700, identity))
            runCurrent()
            assertTrue(fixture.store.value.attachmentBusy)
            // The actual effect continues observing rows while busy; it only suppresses further page dispatch.
            fixture.controller.handle(TaskEditorAction.AttachmentViewport(identity, (701..710).toList()))
            deleted = true
            receipt.complete(Outcome.Success(Unit))
            advanceUntilIdle()
            assertEquals(701, reads.last().anchorAttachmentId)
            assertEquals(
                701,
                fixture.store.value.attachmentCatalog.items
                    .first()
                    .id,
            )
            assertTrue(
                fixture.store.value.attachmentCatalog.items
                    .map { it.id }
                    .containsAll((701..710).toList()),
            )
            assertEquals(999, fixture.store.value.attachmentCatalog.totalCount)
            assertEquals("Original draft", fixture.store.value.title)
            coVerify(exactly = 1) { fixture.transfers.delete(9, 41, 700) }
        }

    @Test
    fun `queued obsolete row and source actions do not dispatch under a new open`() =
        runTest {
            val fixture = AttachmentControllerFixture(this)
            fixture.controller.refresh()
            advanceUntilIdle()
            val oldIdentity = fixture.store.value.attachmentCatalog.identity
            fixture.controller.handle(TaskEditorAction.DownloadAttachment(8, windowIdentity = oldIdentity))
            fixture.open(42)
            advanceUntilIdle()
            coVerify(exactly = 0) { fixture.transfers.download(any(), any(), any()) }
            fixture.controller.handle(TaskEditorAction.DeleteAttachment(8, oldIdentity))
            advanceUntilIdle()
            coVerify(exactly = 0) { fixture.transfers.delete(any(), any(), any()) }
        }

    @Test
    fun `queued selected upload source is not staged after editor replacement`() =
        runTest {
            val fixture = AttachmentControllerFixture(this)
            fixture.controller.handle(TaskEditorAction.SelectAttachments(listOf("content://fixture/selection")))
            fixture.open(42)
            advanceUntilIdle()
            coVerify(exactly = 0) { fixture.transfers.stageAndSchedule(any(), any(), any()) }
            assertFalse(fixture.store.value.attachmentBusy)
        }

    @Test
    fun `completed durable upload only refreshes saved rows and never replays original upload`() =
        runTest {
            val fixture = AttachmentControllerFixture(backgroundScope)
            fixture.controller.observe()
            fixture.controller.refresh()
            runCurrent()
            val upload = AttachmentTransfer("original-client-id", 9, 41, 8, "file.pdf", 1, phase = AttachmentTransferPhase.UPLOADING)
            fixture.jobs.value = listOf(upload)
            runCurrent()
            coEvery { fixture.repository.attachmentPage(fixture.owner, any()) } returns Outcome.Failure(AppError.Network("After ACK"))
            fixture.jobs.value = listOf(upload.copy(phase = AttachmentTransferPhase.COMPLETED))
            runCurrent()
            assertTrue(fixture.store.value.attachmentCatalog.error is AppError.Network)
            assertEquals(
                "original-client-id",
                fixture.store.value.attachmentTransfers
                    .single()
                    .clientUploadId,
            )
            fixture.controller.handle(TaskEditorAction.RefreshAttachments)
            runCurrent()
            coVerify(exactly = 0) { fixture.transfers.stageAndSchedule(any(), any(), any()) }
            coVerify(exactly = 0) { fixture.transfers.retry(any()) }
            coVerify(exactly = 0) { fixture.transfers.cancel(any()) }
        }
}

private class AttachmentControllerFixture(
    scope: CoroutineScope,
) {
    val repository = mockk<BoardRepository>()
    val transfers = mockk<AttachmentTransferRepository>()
    val jobs = MutableStateFlow<List<AttachmentTransfer>>(emptyList())
    val owner = CollectionOwner("test", 17, 1, 1)
    val store = TaskEditorStateStore()
    val controller = TaskEditorAttachmentController(repository, transfers, store, scope)

    init {
        every { transfers.transfers } returns jobs
        coEvery { repository.attachmentPage(owner, any()) } coAnswers {
            val taskId = secondArg<TaskAttachmentPageQuery>().taskId
            val file = TaskAttachment(8, taskId, "file.pdf", "application/pdf", 1, "Active", InstantValue(Instant.EPOCH))
            Outcome.Success(TaskAttachmentPage(CollectionPage(listOf(file), null, "v1", 1), isAnchoredWindow = false))
        }
        open(41)
    }

    fun open(taskId: Int) {
        controller.close()
        store.generation.advance()
        store.replace(TaskEditorUiState(workspaceId = 9, boardId = 3, taskId = taskId, title = "Original draft"))
        controller.bind(owner, store.generation.current())
    }

    fun file(id: Int = 8) = TaskAttachment(id, 41, "file$id.pdf", "application/pdf", 1, "Active", InstantValue(Instant.EPOCH))

    fun page() = Outcome.Success(TaskAttachmentPage(CollectionPage(listOf(file()), null, "v2", 1), isAnchoredWindow = false))
}

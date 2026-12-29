package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.EnvironmentConfig
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.database.DocumentCache
import com.johnsontech.kanbantasker.core.domain.AccessRepository
import com.johnsontech.kanbantasker.core.domain.SessionRepository
import com.johnsontech.kanbantasker.core.model.AccessState
import com.johnsontech.kanbantasker.core.model.AuthUser
import com.johnsontech.kanbantasker.core.model.BillingOverview
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.InstantValue
import com.johnsontech.kanbantasker.core.model.SessionState
import com.johnsontech.kanbantasker.core.model.TaskAttachmentPageQuery
import com.johnsontech.kanbantasker.core.network.CollectionPageWire
import com.johnsontech.kanbantasker.core.network.KanbanApiService
import com.johnsontech.kanbantasker.core.network.NetworkErrorMapper
import com.johnsontech.kanbantasker.core.network.PagingCapabilitiesWire
import com.johnsontech.kanbantasker.core.network.TaskAttachmentWire
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class TaskAttachmentPageReaderTest {
    private val api = mockk<KanbanApiService>()
    private val reader = TaskAttachmentPageReader(api)
    private val query = TaskAttachmentPageQuery(9, 41)
    private val row =
        TaskAttachmentWire(8, 9, 41, "stored.pdf", "Original.pdf", "application/pdf", 32, true, "Active", InstantValue(Instant.EPOCH))

    @Test
    fun `reads one canonical fifty row page with complete count and original display name`() =
        runTest {
            capabilities()
            coEvery { api.attachments(9, 41, null, 50, null, null) } returns CollectionPageWire(listOf(row), "next", "v1", 1000)
            val result = reader.page(query) {}
            assertEquals(1000, result.page.totalCount)
            assertEquals(
                "Original.pdf",
                result.page.items
                    .single()
                    .displayName,
            )
            assertEquals(
                "Active",
                result.page.items
                    .single()
                    .uploadState,
            )
            coVerify(exactly = 1) { api.attachments(9, 41, null, 50, null, null) }
            coVerify(exactly = 0) { api.task(any(), any()) }
        }

    @Test
    fun `real inclusive anchor remains bound on continuation`() =
        runTest {
            capabilities()
            coEvery { api.attachments(9, 41, null, 50, 8, null) } returns
                CollectionPageWire(listOf(row), "next", "v1", 1000, isAnchoredWindow = true)
            coEvery { api.attachments(9, 41, "next", 50, 8, null) } returns
                CollectionPageWire(listOf(row.copy(id = 7)), collectionVersion = "v1", isAnchoredWindow = true)
            reader.page(query.copy(anchorAttachmentId = 8)) {}
            val next = reader.page(query.copy(cursor = "next", anchorAttachmentId = 8, collectionVersion = "v1")) {}
            assertEquals(
                7,
                next.page.items
                    .single()
                    .id,
            )
            coVerify(exactly = 1) { api.attachments(9, 41, "next", 50, 8, null) }
        }

    @Test
    fun `reverse seek keeps provider display order and full first-page count`() =
        runTest {
            capabilities()
            coEvery { api.attachments(9, 41, null, 50, null, 8) } returns
                CollectionPageWire(listOf(row.copy(id = 20), row.copy(id = 19)), "earlier", "v1", 1000, isAnchoredWindow = true)
            val page = reader.page(query.copy(beforeAttachmentId = 8, collectionVersion = "v1")) {}
            assertEquals(listOf(20, 19), page.page.items.map { it.id })
            assertEquals(1000, page.page.totalCount)
        }

    @Test
    fun `required reverse capability has no legacy or full task fallback`() =
        runTest {
            coEvery { api.pagingCapabilities() } returns
                PagingCapabilitiesWire(1, 50, 100, listOf("task-attachments", "task-attachment-anchors"))
            assertTrue(runCatching { reader.page(query) {} }.isFailure)
            coVerify(exactly = 0) { api.attachments(any(), any(), any(), any(), any(), any()) }
            coVerify(exactly = 0) { api.task(any(), any()) }
        }

    @Test
    fun `held capability owner replacement prevents attachment dispatch`() =
        runTest {
            var current = true
            coEvery { api.pagingCapabilities() } answers {
                current = false
                PagingCapabilitiesWire(
                    1,
                    50,
                    100,
                    listOf("task-attachments", "task-attachment-anchors", "task-attachment-before-anchors"),
                )
            }
            assertTrue(runCatching { reader.page(query) { check(current) } }.isFailure)
            coVerify(exactly = 0) { api.attachments(any(), any(), any(), any(), any(), any()) }
        }

    @Test
    fun `rejects malformed count duplicates foreign scope and oversized page`() =
        runTest {
            capabilities()
            val pages =
                listOf(
                    CollectionPageWire(listOf(row), collectionVersion = "", totalCount = 1),
                    CollectionPageWire(listOf(row), collectionVersion = "v1", totalCount = -1),
                    CollectionPageWire(listOf(row, row), collectionVersion = "v1", totalCount = 2),
                    CollectionPageWire(listOf(row.copy(workspaceId = 10)), collectionVersion = "v1", totalCount = 1),
                    CollectionPageWire(listOf(row.copy(taskId = 42)), collectionVersion = "v1", totalCount = 1),
                    CollectionPageWire((1..51).map { row.copy(id = it) }, collectionVersion = "v1", totalCount = 1000),
                )
            pages.forEach { page ->
                coEvery { api.attachments(9, 41, null, 50, null, null) } returns page
                assertTrue(runCatching { reader.page(query) {} }.isFailure)
            }
        }

    @Test
    fun `rejects ignored anchor reversed boundary and mismatched revision`() =
        runTest {
            capabilities()
            coEvery { api.attachments(9, 41, null, 50, 8, null) } returns
                CollectionPageWire(listOf(row.copy(id = 7)), collectionVersion = "v1", totalCount = 1000, isAnchoredWindow = true)
            assertTrue(runCatching { reader.page(query.copy(anchorAttachmentId = 8)) {} }.isFailure)
            coEvery { api.attachments(9, 41, null, 50, null, 8) } returns
                CollectionPageWire(listOf(row), collectionVersion = "v1", totalCount = 1000, isAnchoredWindow = true)
            assertTrue(runCatching { reader.page(query.copy(beforeAttachmentId = 8)) {} }.isFailure)
            coEvery { api.attachments(9, 41, null, 50, null, null) } returns
                CollectionPageWire(listOf(row), collectionVersion = "v2", totalCount = 1000)
            assertTrue(
                runCatching { reader.page(query.copy(collectionVersion = "v1")) {} }.exceptionOrNull()
                    is AttachmentCollectionChangedException,
            )
        }

    @Test
    fun `actual owned adapter classifies only shape-valid changed seeks as conflict and accepts fresh rebase`() =
        runTest {
            val fixture = AttachmentRepositoryFixture(api)
            capabilities()
            coEvery { api.attachments(9, 41, null, 50, 8, null) } returns
                CollectionPageWire(listOf(row), collectionVersion = "v2", totalCount = 1000, isAnchoredWindow = true)
            val changed = fixture.repository.attachmentPage(fixture.owner, query.copy(anchorAttachmentId = 8, collectionVersion = "v1"))
            assertTrue((changed as Outcome.Failure).error is AppError.Conflict)
            val rebased = fixture.repository.attachmentPage(fixture.owner, query.copy(anchorAttachmentId = 8))
            assertEquals("v2", (rebased as Outcome.Success).value.page.collectionVersion)
            coEvery { api.attachments(9, 41, null, 50, 8, null) } returns
                CollectionPageWire(listOf(row, row), collectionVersion = "v2", totalCount = 1000, isAnchoredWindow = true)
            val malformed = fixture.repository.attachmentPage(fixture.owner, query.copy(anchorAttachmentId = 8, collectionVersion = "v1"))
            assertTrue((malformed as Outcome.Failure).error is AppError.Unexpected)
            coVerify(exactly = 0) { api.task(any(), any()) }
        }

    @Test
    fun `changed seek under replaced account remains authentication failure not rebase permission`() =
        runTest {
            val fixture = AttachmentRepositoryFixture(api)
            capabilities()
            coEvery { api.attachments(9, 41, null, 50, 8, null) } answers {
                fixture.sessionState.value = SessionState.Authenticated(AuthUser(18, "Replacement", "replacement@example.invalid"))
                CollectionPageWire(listOf(row), collectionVersion = "v2", totalCount = 1000, isAnchoredWindow = true)
            }
            val result = fixture.repository.attachmentPage(fixture.owner, query.copy(anchorAttachmentId = 8, collectionVersion = "v1"))
            assertTrue((result as Outcome.Failure).error is AppError.Authentication)
        }

    private fun capabilities() {
        coEvery { api.pagingCapabilities() } returns
            PagingCapabilitiesWire(1, 50, 100, listOf("task-attachments", "task-attachment-anchors", "task-attachment-before-anchors"))
    }
}

private class AttachmentRepositoryFixture(
    api: KanbanApiService,
) {
    val owner = CollectionOwner("test", 17, 1, 1)
    val sessionState = MutableStateFlow<SessionState>(SessionState.Authenticated(AuthUser(17, "Tester", "test@example.invalid")))
    private val accessState = MutableStateFlow<AccessState>(AccessState.Granted(BillingOverview()))
    private val session =
        mockk<SessionRepository> {
            every { state } returns sessionState
            every { generation } returns 1L
        }
    private val access =
        mockk<AccessRepository> {
            every { state } returns accessState
            every { generation } returns 1L
        }
    private val environment = EnvironmentConfig("test", "https://fixture.invalid/", "https://fixture.invalid/", "test", "test", false)
    private val support = RepositorySupport(session, access, environment, NetworkErrorMapper())
    val repository = BoardTaskDataSource(BoardDataContext(access, session, mockk<DocumentCache>(), api, support))
}

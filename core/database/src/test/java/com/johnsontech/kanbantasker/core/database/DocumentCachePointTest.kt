package com.johnsontech.kanbantasker.core.database

import com.johnsontech.kanbantasker.core.model.Workspace
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class DocumentCachePointTest {
    @Test fun `retained point cache reads one scoped document without enumerating or deleting history`() =
        runTest {
            val scope = CacheScope("development", "7")
            val dao = mockk<CachedDocumentDao>()
            val entity = CachedDocumentEntity("development", "7", -1, "WORKSPACE", "19000", 9, "{\"id\":19000,\"name\":\"Retained\"}", 1)
            every { dao.observeKey("development", "7", -1, "WORKSPACE", "19000") } returns MutableStateFlow(entity)
            val database = mockk<KanbanDatabase> { every { cachedDocumentDao() } returns dao }
            val values = DocumentCache(database).observeKey(scope, CachedDocumentType.WORKSPACE, Workspace.serializer(), "19000").first()
            assertEquals(listOf(Workspace(19000, "Retained")), values)
            verify(exactly = 1) { dao.observeKey("development", "7", -1, "WORKSPACE", "19000") }
            verify(exactly = 0) { dao.observe(any(), any(), any(), any()) }
            coVerify(exactly = 0) { dao.deleteType(any(), any(), any(), any()) }
        }
}

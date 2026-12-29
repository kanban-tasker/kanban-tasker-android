package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.model.Workspace
import com.johnsontech.kanbantasker.core.network.KanbanApiService
import com.johnsontech.kanbantasker.core.network.WorkspacePageWire
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkspaceCollectionReaderTest {
    @Test fun `catalog consumes every canonical page without silently truncating`() =
        runTest {
            val api = mockk<KanbanApiService>()
            coEvery { api.workspaces(true, null) } returns
                WorkspacePageWire(listOf(Workspace(1, "First")), "next", "1")
            coEvery { api.workspaces(true, "next") } returns
                WorkspacePageWire(listOf(Workspace(2, "Second")), null, "1")
            assertEquals(listOf(1, 2), api.readWorkspaceCatalog(true).map { it.id })
            coVerify(exactly = 1) { api.workspaces(true, null) }
            coVerify(exactly = 1) { api.workspaces(true, "next") }
        }

    @Test fun `mixed revisions and repeated cursors cannot publish a complete catalog`() =
        runTest {
            for ((version, cursor) in listOf("2" to null, "1" to "next")) {
                val api = mockk<KanbanApiService>()
                coEvery { api.workspaces(true, null) } returns WorkspacePageWire(emptyList(), "next", "1")
                coEvery { api.workspaces(true, "next") } returns WorkspacePageWire(emptyList(), cursor, version)
                assertTrue(runCatching { api.readWorkspaceCatalog(true) }.exceptionOrNull() is IllegalArgumentException)
            }
        }

    @Test fun `superseded owner does not dispatch continuation`() =
        runTest {
            val api = mockk<KanbanApiService>()
            coEvery { api.workspaces(true, null) } returns WorkspacePageWire(emptyList(), "next", "1")
            var checks = 0
            val result =
                runCatching {
                    api.readWorkspaceCatalog(true) { check(++checks < 3) { "Owner changed" } }
                }
            assertTrue(result.exceptionOrNull() is IllegalStateException)
            coVerify(exactly = 0) { api.workspaces(true, "next") }
        }
}

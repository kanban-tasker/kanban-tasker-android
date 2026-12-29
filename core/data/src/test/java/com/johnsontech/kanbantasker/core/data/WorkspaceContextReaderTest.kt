package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.model.InstantValue
import com.johnsontech.kanbantasker.core.model.Workspace
import com.johnsontech.kanbantasker.core.network.KanbanApiService
import com.johnsontech.kanbantasker.core.network.PagingCapabilitiesWire
import com.johnsontech.kanbantasker.core.network.WorkspaceCountsWire
import com.johnsontech.kanbantasker.core.network.WorkspacePageWire
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Response
import java.io.IOException
import java.time.Instant

class WorkspaceContextReaderTest {
    private val api = mockk<KanbanApiService>()
    private val reader = WorkspaceContextReader(api)

    @Test fun `off-page selected context uses exact detail with no catalog enumeration`() =
        runTest {
            val workspace = Workspace(19000, "Retained choice")
            coEvery { api.workspace(workspace.id) } returns workspace
            assertEquals(workspace, reader.read(workspace.id))
            coVerify(exactly = 1) { api.workspace(workspace.id) }
            coVerify(exactly = 0) { api.pagingCapabilities() }
            coVerify(exactly = 0) { api.workspaces(any()) }
        }

    @Test fun `no selection resolves server ordered first active page without continuing a large account`() =
        runTest {
            val first = Workspace(900, "Server first")
            firstPage(listOf(first, Workspace(3, "Second")), 2503, "opaque-next")
            assertEquals(first, reader.read(null))
            coVerify(exactly = 1) { api.workspacesPage(mapOf("query" to "", "archive" to "active", "pageSize" to "50")) }
            coVerify(exactly = 0) { api.workspaces(any()) }
        }

    @Test fun `removed selected context resolves first active page but permission and network failures never fall back`() =
        runTest {
            firstPage(listOf(Workspace(300, "First")), 1)
            coEvery { api.workspace(900) } throws http(404)
            assertEquals(300, reader.read(900)?.id)
            for (failure in listOf(http(403), IOException("Unavailable"))) {
                coEvery { api.workspace(900) } throws failure
                assertEquals(failure, runCatching { reader.read(900) }.exceptionOrNull())
            }
            coVerify(exactly = 1) { api.workspacesPage(mapOf("query" to "", "archive" to "active", "pageSize" to "50")) }
        }

    @Test fun `only authoritative zero is empty and partial empty page never chooses or clears context`() =
        runTest {
            firstPage(emptyList(), 2503, "opaque-next")
            assertTrue(runCatching { reader.read(null) }.isFailure)
            firstPage(emptyList(), 0)
            assertNull(reader.read(null))
        }

    @Test fun `archived or mismatched exact details cannot become current active context`() =
        runTest {
            coEvery { api.workspace(900) } returns Workspace(901, "Mismatch")
            assertTrue(runCatching { reader.read(900) }.isFailure)
            coEvery { api.workspace(900) } returns
                Workspace(
                    900,
                    "Archived",
                    archivedAt = InstantValue(Instant.parse("2026-10-01T00:00:00Z")),
                )
            firstPage(listOf(Workspace(300, "Active")), 1)
            assertEquals(300, reader.read(900)?.id)
        }

    private fun firstPage(
        items: List<Workspace>,
        total: Int,
        cursor: String? = null,
    ) {
        coEvery { api.pagingCapabilities() } returns PagingCapabilitiesWire(1, 50, 100, listOf("workspaces"))
        coEvery { api.workspacesPage(mapOf("query" to "", "archive" to "active", "pageSize" to "50")) } returns
            WorkspacePageWire(items, cursor, "v1", total, WorkspaceCountsWire(total, 0))
    }

    private fun http(status: Int) = HttpException(Response.error<Unit>(status, "{}".toResponseBody()))
}

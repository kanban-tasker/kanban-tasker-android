package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.model.Workspace
import com.johnsontech.kanbantasker.core.model.WorkspaceArchiveFilter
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

class WorkspaceCatalogReaderTest {
    private val api = mockk<KanbanApiService>()
    private val reader = WorkspaceCatalogReader(api)

    @Test
    fun `exact metadata uses authorized detail without enumerating or selecting workspaces`() =
        runTest {
            val workspace = Workspace(75, "Remote", description = "Full details")
            coEvery { api.workspace(75) } returns workspace
            assertEquals(workspace, reader.metadata(75))
            coVerify(exactly = 0) { api.workspaces(any()) }
            coVerify(exactly = 0) { api.workspacesPage(any()) }
            coVerify(exactly = 0) { api.pagingCapabilities() }
        }

    @Test
    fun `exact metadata rejects invalid and mismatched identities and never falls back after denial`() =
        runTest {
            assertTrue(runCatching { reader.metadata(0) }.isFailure)
            coEvery { api.workspace(75) } returns Workspace(76, "Other")
            assertTrue(runCatching { reader.metadata(75) }.isFailure)
            coEvery { api.workspace(75) } throws HttpException(Response.error<Unit>(404, "{}".toResponseBody()))
            assertTrue(runCatching { reader.metadata(75) }.exceptionOrNull() is HttpException)
            coVerify(exactly = 0) { api.workspaces(any()) }
        }

    @Test
    fun `deep anchor is retained on both reads and missing modern capability never resets it`() =
        runTest {
            coEvery { api.pagingCapabilities() } returns PagingCapabilitiesWire(1, 50, 100, listOf("workspaces", "workspace-anchors"))
            coEvery {
                api.workspacesPage(
                    mapOf("query" to "", "archive" to "all", "pageSize" to "50", "anchorWorkspaceId" to "75"),
                )
            } returns
                WorkspacePageWire(listOf(Workspace(75, "Deep")), "next", "version", 300, WorkspaceCountsWire(300, 0), true)
            coEvery {
                api.workspacesPage(
                    mapOf(
                        "query" to "",
                        "archive" to "all",
                        "pageSize" to "50",
                        "cursor" to "next",
                        "anchorWorkspaceId" to "75",
                    ),
                )
            } returns
                WorkspacePageWire(listOf(Workspace(76, "Next")), null, "version", isAnchoredWindow = true)
            assertTrue(reader.page("", WorkspaceArchiveFilter.ALL, null, 75).isAnchoredWindow)
            assertTrue(reader.page("", WorkspaceArchiveFilter.ALL, "next", 75).isAnchoredWindow)
            modern()
            assertTrue(runCatching { reader.page("", WorkspaceArchiveFilter.ALL, null, 75) }.isFailure)
            coVerify(exactly = 0) { api.workspaces(any()) }
            coVerify(exactly = 2) { api.workspacesPage(any()) }
        }

    @Test
    fun `server cannot silently discard an anchor`() =
        runTest {
            coEvery { api.pagingCapabilities() } returns PagingCapabilitiesWire(1, 50, 100, listOf("workspaces", "workspace-anchors"))
            coEvery {
                api.workspacesPage(
                    mapOf("query" to "", "archive" to "all", "pageSize" to "50", "anchorWorkspaceId" to "75"),
                )
            } returns
                WorkspacePageWire(listOf(Workspace(1, "First")), null, "version", 300, WorkspaceCountsWire(300, 0))
            assertTrue(runCatching { reader.page("", WorkspaceArchiveFilter.ALL, null, 75) }.isFailure)
        }

    @Test
    fun `first page keeps complete unfiltered counts and server order`() =
        runTest {
            modern()
            val items = listOf(Workspace(8, "Zulu"), Workspace(2, "Alpha"))
            coEvery { api.workspacesPage(mapOf("query" to "match", "archive" to "all", "pageSize" to "50")) } returns
                WorkspacePageWire(items, "next", "version", 300, WorkspaceCountsWire(500, 60))
            val result = reader.page(" match ", WorkspaceArchiveFilter.ALL, null)
            assertEquals(items, result.page.items)
            assertEquals(300, result.page.totalCount)
            assertEquals(500, result.activeCount)
            assertEquals(60, result.archivedCount)
            coVerify(exactly = 0) { api.workspaces(any()) }
        }

    @Test
    fun `continuation does not manufacture missing aggregate counts`() =
        runTest {
            modern()
            coEvery { api.workspacesPage(mapOf("query" to "", "archive" to "active", "pageSize" to "50", "cursor" to "cursor")) } returns
                WorkspacePageWire(listOf(Workspace(51, "Next")), null, "version")
            val result = reader.page("", WorkspaceArchiveFilter.ACTIVE, "cursor")
            assertNull(result.page.totalCount)
            assertNull(result.activeCount)
        }

    @Test
    fun `missing first page counts cannot substitute loaded length`() =
        runTest {
            modern()
            val response = WorkspacePageWire(listOf(Workspace(1, "One")), null, "version", 1)
            coEvery { api.workspacesPage(any()) } returns response
            assertTrue(runCatching { reader.page("", WorkspaceArchiveFilter.ALL, null) }.isFailure)
        }

    @Test
    fun `denial unavailable or missing modern capability never enumerates legacy`() =
        runTest {
            for (status in listOf(401, 403, 429, 503)) {
                coEvery { api.pagingCapabilities() } throws http(status)
                assertEquals(
                    status,
                    (runCatching { reader.page("", WorkspaceArchiveFilter.ALL, null) }.exceptionOrNull() as HttpException).code(),
                )
            }
            coEvery { api.pagingCapabilities() } returns PagingCapabilitiesWire(1, 50, 100, emptyList())
            assertTrue(runCatching { reader.page("", WorkspaceArchiveFilter.ALL, null) }.isFailure)
            coVerify(exactly = 0) { api.workspaces(any()) }
        }

    @Test
    fun `absent capability never enumerates or manufactures workspace counts`() =
        runTest {
            coEvery { api.pagingCapabilities() } throws http(404)
            assertTrue(runCatching { reader.page("matching", WorkspaceArchiveFilter.ACTIVE, null) }.isFailure)
            assertTrue(runCatching { reader.page("", WorkspaceArchiveFilter.ALL, "unexpected") }.isFailure)
            coVerify(exactly = 0) { api.workspaces(any()) }
        }

    @Test
    fun `invalid response sizes totals and oversized queries fail explicitly`() =
        runTest {
            modern()
            val response = WorkspacePageWire(listOf(Workspace(1, "One")), null, "version", 1, WorkspaceCountsWire(1, 0))
            for (invalid in listOf(
                response.copy(totalCount = 0),
                response.copy(collectionVersion = ""),
                response.copy(items = List(51) { Workspace(it + 1, "row") }),
                response.copy(nextCursor = ""),
            )) {
                coEvery { api.workspacesPage(any()) } returns invalid
                assertTrue(runCatching { reader.page("", WorkspaceArchiveFilter.ALL, null) }.isFailure)
            }
            assertTrue(runCatching { reader.page("a".repeat(501), WorkspaceArchiveFilter.ALL, null) }.isFailure)
        }

    @Test fun `backwards seek uses real workspace identity and requires explicit capability`() =
        runTest {
            modern()
            assertTrue(runCatching { reader.page("", WorkspaceArchiveFilter.ALL, null, beforeWorkspaceId = 75) }.isFailure)
            coEvery { api.pagingCapabilities() } returns
                PagingCapabilitiesWire(1, 50, 100, listOf("workspaces", "workspace-before-anchors"))
            coEvery {
                api.workspacesPage(
                    mapOf("query" to "", "archive" to "all", "pageSize" to "50", "beforeWorkspaceId" to "75"),
                )
            } returns
                WorkspacePageWire(listOf(Workspace(3, "Previous")), null, "v1", 300, WorkspaceCountsWire(300, 0), true)
            assertEquals(
                3,
                reader
                    .page("", WorkspaceArchiveFilter.ALL, null, beforeWorkspaceId = 75)
                    .page.items
                    .single()
                    .id,
            )
            assertTrue(runCatching { reader.page("", WorkspaceArchiveFilter.ALL, null, 75, 75) }.isFailure)
            coVerify(exactly = 1) {
                api.workspacesPage(
                    mapOf("query" to "", "archive" to "all", "pageSize" to "50", "beforeWorkspaceId" to "75"),
                )
            }
            coVerify(exactly = 0) { api.workspaces(any()) }
        }

    private fun modern() {
        coEvery { api.pagingCapabilities() } returns PagingCapabilitiesWire(1, 50, 100, listOf("workspaces"))
    }

    private fun http(status: Int) = HttpException(Response.error<Unit>(status, "".toResponseBody()))
}

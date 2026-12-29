package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.model.InstantValue
import com.johnsontech.kanbantasker.core.model.TaskActivityEntry
import com.johnsontech.kanbantasker.core.network.AiWorkspaceContextWire
import com.johnsontech.kanbantasker.core.network.KanbanApiService
import com.johnsontech.kanbantasker.core.network.PagingCapabilitiesWire
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Response

class AiWorkspaceContextReaderTest {
    private val api = mockk<KanbanApiService>()
    private val reader = AiWorkspaceContextReader(api)

    @Test
    fun `bounded context retains server order and never becomes editable board data`() =
        runTest {
            coEvery { api.pagingCapabilities() } returns PagingCapabilitiesWire(1, 50, 100, listOf("ai-workspace-context"))
            coEvery { api.aiWorkspaceContext(1, null) } returns snapshot()
            val result = reader.read(1, null)!!
            assertTrue(result.boards.isEmpty())
            assertEquals(500L, result.authoritative?.activeTaskCount)
            assertEquals(listOf(22, 11), result.authoritative?.tasks?.map { it.id })
        }

    @Test
    fun `absent capability never enumerates context and wrong ownership is rejected`() =
        runTest {
            coEvery { api.pagingCapabilities() } throws HttpException(Response.error<Unit>(404, "".toResponseBody()))
            assertTrue(runCatching { reader.read(1, null) }.isFailure)
            coVerify(exactly = 0) { api.aiWorkspaceContext(any(), any(), any()) }
            coEvery { api.pagingCapabilities() } returns PagingCapabilitiesWire(1, 50, 100, listOf("ai-workspace-context"))
            coEvery { api.aiWorkspaceContext(1, null) } returns snapshot().copy(workspaceId = 2)
            assertTrue(runCatching { reader.read(1, null) }.isFailure)
            coEvery { api.aiWorkspaceContext(1, null) } throws HttpException(Response.error<Unit>(422, "".toResponseBody()))
            assertTrue(runCatching { reader.read(1, null) }.isFailure)
        }

    @Test
    fun `oversized projections and invalid identity never become usable context`() =
        runTest {
            coEvery { api.pagingCapabilities() } returns PagingCapabilitiesWire(1, 50, 100, listOf("ai-workspace-context"))
            val original = snapshot()
            val invalid =
                listOf(
                    original.copy(collectionVersion = ""),
                    original.copy(activeTaskCount = 1),
                    original.copy(boards = List(201) { AiWorkspaceContextWire.ContextBoard(it + 1, "Board", emptyList()) }),
                    original.copy(tasks = List(201) { original.tasks.first().copy(id = it + 1) }),
                    original.copy(tasks = listOf(original.tasks.first(), original.tasks.first())),
                    original.copy(tasks = listOf(original.tasks.first().copy(boardId = 99))),
                    original.copy(
                        boards =
                            listOf(
                                original.boards.first().copy(
                                    columns =
                                        List(2001) {
                                            AiWorkspaceContextWire.ContextColumn(it + 1, "Open", it)
                                        },
                                ),
                            ),
                    ),
                    original.copy(
                        tasks =
                            listOf(
                                original.tasks.first().copy(
                                    activityEntries =
                                        List(31) {
                                            TaskActivityEntry(
                                                it + 1,
                                                22,
                                                authorDisplayName = "Tester",
                                                body = "Activity",
                                                createdAt = InstantValue(java.time.Instant.EPOCH),
                                            )
                                        },
                                ),
                            ),
                    ),
                )
            for (projection in invalid) {
                coEvery { api.aiWorkspaceContext(1, null) } returns projection
                assertTrue(runCatching { reader.read(1, null) }.isFailure)
            }
        }

    @Test
    fun `maximum task projection retains full authoritative count without claiming complete rows`() =
        runTest {
            coEvery { api.pagingCapabilities() } returns PagingCapabilitiesWire(1, 50, 100, listOf("ai-workspace-context"))
            val projection = snapshot().copy(activeTaskCount = 10_000, tasks = List(200) { snapshot().tasks.first().copy(id = it + 1) })
            coEvery { api.aiWorkspaceContext(1, null) } returns projection
            val result = reader.read(1, null)
            assertTrue(result.boards.isEmpty())
            assertEquals(200, result.authoritative?.tasks?.size)
            assertEquals(10_000L, result.authoritative?.activeTaskCount)
        }

    private fun snapshot() =
        AiWorkspaceContextWire(
            1,
            "Workspace",
            "android-v1",
            "revision",
            500,
            listOf(AiWorkspaceContextWire.ContextBoard(3, "Board", emptyList())),
            listOf(22, 11).map {
                AiWorkspaceContextWire.ContextTask(it, 3, "Task $it", "Backlog", "High", tags = "", activityEntries = emptyList())
            },
        )
}

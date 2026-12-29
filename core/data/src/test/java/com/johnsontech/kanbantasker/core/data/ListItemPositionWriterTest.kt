package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.model.TaskListItem
import com.johnsontech.kanbantasker.core.network.KanbanApiService
import com.johnsontech.kanbantasker.core.network.ListItemStepRequest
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
import java.io.IOException

class ListItemPositionWriterTest {
    private val api = mockk<KanbanApiService>()
    private val writer = ListItemPositionWriter(api)

    @Test
    fun `step passes revision without fabricating a boundary from partial rows`() =
        runTest {
            modern()
            val moved = TaskListItem(50, 5, "Former last loaded item", sortOrder = 51)
            coEvery { api.listItems(any(), any()) } throws IOException("Read unavailable after confirmed movement")
            coEvery { api.stepListItem(1, 5, 50, ListItemStepRequest(1, "revision")) } returns moved
            assertEquals(Unit, writer.step(1, 5, 50, 1, "revision"))
            coVerify(exactly = 0) { api.listItems(any(), any()) }
            coVerify(exactly = 0) { api.reorderListItems(any(), any(), any()) }
        }

    @Test
    fun `stale revision or uncertain failure is never automatically resubmitted`() =
        runTest {
            modern()
            coEvery { api.stepListItem(any(), any(), any(), any()) } throws http(409)
            assertEquals(409, (runCatching { writer.step(1, 5, 50, -1, "old") }.exceptionOrNull() as HttpException).code())
            coVerify(exactly = 1) { api.stepListItem(any(), any(), any(), any()) }
            coVerify(exactly = 0) { api.reorderListItems(any(), any(), any()) }
        }

    @Test
    fun `invalid direction and missing revision are rejected before dispatch`() =
        runTest {
            assertTrue(runCatching { writer.step(1, 5, 50, 2, "revision") }.isFailure)
            assertTrue(runCatching { writer.step(1, 5, 50, 1, "") }.isFailure)
            coVerify(exactly = 0) { api.pagingCapabilities() }
            coVerify(exactly = 0) { api.stepListItem(any(), any(), any(), any()) }
        }

    @Test
    fun `mutation response must match original item list and workspace`() =
        runTest {
            modern()
            coEvery { api.stepListItem(any(), any(), any(), any()) } returns TaskListItem(50, 6, "Foreign")
            assertTrue(runCatching { writer.step(1, 5, 50, 1, "revision") }.isFailure)
        }

    private fun modern() {
        coEvery { api.pagingCapabilities() } returns PagingCapabilitiesWire(1, 50, 100, listOf("list-item-position", "list-item-step"))
    }

    private fun http(status: Int) = HttpException(Response.error<Any>(status, "{}".toResponseBody()))
}

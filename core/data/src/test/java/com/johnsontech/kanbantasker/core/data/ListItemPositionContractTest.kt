package com.johnsontech.kanbantasker.core.data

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

class ListItemPositionContractTest {
    private val api = mockk<KanbanApiService>()
    private val writer = ListItemPositionWriter(api)

    @Test fun `missing movement contracts never enumerate or reorder the list`() =
        runTest {
            for (contracts in listOf(emptyList(), listOf("list-item-position"), listOf("list-item-step"))) {
                coEvery { api.pagingCapabilities() } returns PagingCapabilitiesWire(1, 50, 100, contracts)
                assertTrue(runCatching { writer.step(4, 5, 50, 1, "revision") }.isFailure)
            }
            noMutationOrEnumeration()
        }

    @Test fun `absent capability endpoint fails without compatibility writes`() =
        runTest {
            for (status in listOf(404, 405)) {
                coEvery { api.pagingCapabilities() } throws http(status)
                assertTrue(runCatching { writer.step(4, 5, 50, 1, "revision") }.isFailure)
            }
            noMutationOrEnumeration()
        }

    @Test fun `fabricated legacy revision is rejected without replacing page authority`() =
        runTest {
            assertTrue(runCatching { writer.step(4, 5, 50, 1, "legacy") }.isFailure)
            coVerify(exactly = 0) { api.pagingCapabilities() }
            coVerify(exactly = 0) { api.listItemPage(any(), any(), any(), any(), any(), any(), any()) }
            noMutationOrEnumeration()
        }

    @Test fun `capability service denial remains an error without mutation replay`() =
        runTest {
            for (status in listOf(401, 403, 429, 503)) {
                coEvery { api.pagingCapabilities() } throws http(status)
                assertEquals(status, (runCatching { writer.step(4, 5, 50, 1, "revision") }.exceptionOrNull() as HttpException).code())
            }
            noMutationOrEnumeration()
        }

    private fun noMutationOrEnumeration() {
        coVerify(exactly = 0) { api.listItems(any(), any()) }
        coVerify(exactly = 0) { api.reorderListItems(any(), any(), any()) }
        coVerify(exactly = 0) { api.stepListItem(any(), any(), any(), any()) }
    }

    private fun http(status: Int) = HttpException(Response.error<Any>(status, "{}".toResponseBody()))
}

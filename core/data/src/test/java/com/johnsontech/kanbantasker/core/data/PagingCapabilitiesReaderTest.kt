package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.network.KanbanApiService
import com.johnsontech.kanbantasker.core.network.PagingCapabilitiesWire
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Response

class PagingCapabilitiesReaderTest {
    @Test
    fun `absent required capability fails explicitly and other HTTP failures remain unchanged`() =
        runTest {
            val api = mockk<KanbanApiService>()
            val reader = PagingCapabilitiesReader(api)
            for (status in listOf(404, 405)) {
                coEvery { api.pagingCapabilities() } throws HttpException(Response.error<Unit>(status, "".toResponseBody()))
                assertTrue(runCatching { reader.supports("ai-conversations") }.exceptionOrNull() is IllegalStateException)
            }
            for (status in listOf(400, 401, 403, 409, 429, 500, 503)) {
                coEvery { api.pagingCapabilities() } throws HttpException(Response.error<Unit>(status, "".toResponseBody()))
                val result = runCatching { reader.supports("ai-conversations") }
                assertEquals(status, (result.exceptionOrNull() as HttpException).code())
            }
        }

    @Test
    fun `unknown contracts and missing collection do not downgrade to legacy`() =
        runTest {
            val api = mockk<KanbanApiService>()
            val reader = PagingCapabilitiesReader(api)
            coEvery { api.pagingCapabilities() } returns PagingCapabilitiesWire(2, 50, 100, listOf("ai-conversations"))
            assertTrue(runCatching { reader.supports("ai-conversations") }.isFailure)
            coEvery { api.pagingCapabilities() } returns PagingCapabilitiesWire(1, 50, 100, listOf("tasks"))
            assertTrue(runCatching { reader.supports("ai-conversations") }.isFailure)
            coEvery { api.pagingCapabilities() } returns PagingCapabilitiesWire(1, 50, 100, listOf("ai-conversations"))
            assertTrue(reader.supports("ai-conversations"))
        }
}

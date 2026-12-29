package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.network.AiExchangeStatusWire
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

class AiExchangeReaderTest {
    private val api = mockk<KanbanApiService>()
    private val reader = AiExchangeReader(api)

    @Test
    fun `recovery reads exact identity without full history or model replay`() =
        runTest {
            coEvery { api.pagingCapabilities() } returns PagingCapabilitiesWire(1, 50, 100, listOf("ai-exchanges"))
            coEvery { api.aiExchangeStatus(1, 10, "request-id") } returns AiExchangeStatusWire("commit_pending", retryAfterSeconds = 45)
            val status = reader.recover(1, 10, "request-id")
            assertEquals("commit_pending", status?.state)
            assertEquals(45_000L, status?.retryAfterMillis)
            coVerify(exactly = 0) { api.aiConversation(any(), any()) }
            coVerify(exactly = 0) { api.sendAiMessage(any(), any(), any()) }
            coVerify(exactly = 0) { api.sendAiExchange(any(), any(), any()) }
        }

    @Test
    fun `absent capability and missing exchange never replay or fall back to full history`() =
        runTest {
            coEvery { api.pagingCapabilities() } throws HttpException(Response.error<Unit>(404, "".toResponseBody()))
            assertTrue(runCatching { reader.recover(1, 10, "request-id") }.isFailure)
            coEvery { api.pagingCapabilities() } returns PagingCapabilitiesWire(1, 50, 100, listOf("ai-exchanges"))
            coEvery { api.aiExchangeStatus(1, 10, "request-id") } throws HttpException(Response.error<Unit>(404, "".toResponseBody()))
            assertTrue(runCatching { reader.recover(1, 10, "request-id") }.isFailure)
            coVerify(exactly = 0) { api.aiConversation(any(), any()) }
        }
}

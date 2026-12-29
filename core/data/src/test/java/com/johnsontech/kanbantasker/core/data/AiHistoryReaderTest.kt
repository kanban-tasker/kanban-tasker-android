package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.model.AiChatContextMessage
import com.johnsontech.kanbantasker.core.model.AiConversationMessage
import com.johnsontech.kanbantasker.core.model.AiConversationSummary
import com.johnsontech.kanbantasker.core.model.AiMessagePageQuery
import com.johnsontech.kanbantasker.core.model.InstantValue
import com.johnsontech.kanbantasker.core.network.AiQuoteContextWire
import com.johnsontech.kanbantasker.core.network.CollectionPageWire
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
import java.time.Instant

class AiHistoryReaderTest {
    @Test
    fun `real seek requires anchored witness first inclusive identity and descending tuple`() =
        runTest {
            val api = mockk<KanbanApiService>()
            val date = InstantValue(Instant.parse("2026-10-04T12:00:00Z"))
            val rows = listOf(3L, 2L).map { AiConversationMessage(it, 10, "user", "Message", date) }
            coEvery { api.pagingCapabilities() } returns PagingCapabilitiesWire(1, 50, 100, listOf("ai-messages", "ai-message-anchors"))
            coEvery { api.aiConversationSummary(1, 10) } returns AiConversationSummary(10, 1, null, "Fixture", date, date, date)
            var response = CollectionPageWire(rows, collectionVersion = "v1", totalCount = 3, isAnchoredWindow = true)
            coEvery { api.aiMessagesPage(1, 10, null, 50, 3, null) } coAnswers { response }
            val reader = AiHistoryReader(api)
            val query = AiMessagePageQuery(anchorMessageId = 3)
            assertEquals(
                listOf(3L, 2L),
                reader
                    .page(1, 10, query)
                    .page.items
                    .map { it.id },
            )
            for (invalid in listOf(
                response.copy(isAnchoredWindow = false),
                response.copy(items = listOf(rows.last())),
                response.copy(items = rows + rows.first().copy(id = 4)),
                response.copy(totalCount = null),
            )) {
                response = invalid
                assertTrue(runCatching { reader.page(1, 10, query) }.isFailure)
            }
            coVerify(exactly = 0) { api.aiConversation(any(), any()) }
        }

    @Test
    fun `absent history contract never manufactures complete pages or quotes`() =
        runTest {
            val api = mockk<KanbanApiService>()
            coEvery { api.pagingCapabilities() } throws HttpException(Response.error<Unit>(404, "{}".toResponseBody()))
            val reader = AiHistoryReader(api)
            assertTrue(runCatching { reader.page(1, 10, null) }.isFailure)
            assertTrue(runCatching { reader.quoteHistory(1, 10) }.isFailure)
            coVerify(exactly = 0) { api.aiConversation(any(), any()) }
            coVerify(exactly = 0) { api.aiMessagesPage(any(), any(), any(), any(), any(), any()) }
            coVerify(exactly = 0) { api.aiQuoteContext(any(), any()) }
        }

    @Test
    fun `quote history comes from authoritative context not rendered pages`() =
        runTest {
            val api = mockk<KanbanApiService>()
            val history = listOf(AiChatContextMessage("user", "Earlier than displayed history"))
            coEvery { api.pagingCapabilities() } returns PagingCapabilitiesWire(1, 50, 100, listOf("ai-messages"))
            coEvery { api.aiQuoteContext(1, 10) } returns AiQuoteContextWire(history, "first-80-created-at-id-v1")
            assertEquals(history, AiHistoryReader(api).quoteHistory(1, 10))
            coVerify(exactly = 0) { api.aiConversation(any(), any()) }
            coEvery { api.aiQuoteContext(1, 10) } returns AiQuoteContextWire(history, "unknown-policy")
            assertTrue(runCatching { AiHistoryReader(api).quoteHistory(1, 10) }.isFailure)
        }
}

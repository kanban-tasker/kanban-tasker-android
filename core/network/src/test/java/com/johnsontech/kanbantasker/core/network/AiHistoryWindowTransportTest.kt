package com.johnsontech.kanbantasker.core.network

import kotlinx.coroutines.test.runTest
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory

class AiHistoryWindowTransportTest {
    @Test
    fun `canonical history routes preserve long real anchors and reverse cursor binding`() =
        runTest {
            val requests = mutableListOf<Request>()
            val client =
                OkHttpClient
                    .Builder()
                    .addInterceptor { chain ->
                        requests += chain.request()
                        Response
                            .Builder()
                            .request(chain.request())
                            .protocol(Protocol.HTTP_1_1)
                            .code(200)
                            .message("OK")
                            .body(
                                """{"items":[],"collectionVersion":"revision-1","totalCount":0}""".toResponseBody(
                                    "application/json".toMediaType(),
                                ),
                            ).build()
                    }.build()
            val api =
                Retrofit
                    .Builder()
                    .baseUrl("https://fixture.invalid/")
                    .client(client)
                    .addConverterFactory(NetworkJson.asConverterFactory("application/json".toMediaType()))
                    .build()
                    .create(KanbanApiService::class.java)
            api.aiConversationsPage(9, null, anchorConversationId = ID)
            api.aiConversationsPage(9, "opaque+/=", beforeConversationId = ID)
            api.aiMessagesPage(9, ID, null, anchorMessageId = ID + 1)
            api.aiMessagesPage(9, ID, "opaque+/=", beforeMessageId = ID + 1)
            api.aiPendingActionsPage(9, ID)
            assertEquals("/api/v1/workspaces/9/ai/conversations", requests[0].url.encodedPath)
            assertEquals(ID.toString(), requests[0].url.queryParameter("anchorConversationId"))
            assertEquals(ID.toString(), requests[1].url.queryParameter("beforeConversationId"))
            assertEquals("opaque+/=", requests[1].url.queryParameter("cursor"))
            assertEquals("/api/v1/workspaces/9/ai/conversations/$ID/messages", requests[2].url.encodedPath)
            assertEquals((ID + 1).toString(), requests[2].url.queryParameter("anchorMessageId"))
            assertEquals((ID + 1).toString(), requests[3].url.queryParameter("beforeMessageId"))
            assertEquals("opaque+/=", requests[3].url.queryParameter("cursor"))
            assertEquals("/api/v1/workspaces/9/ai/conversations/$ID/pending-actions", requests[4].url.encodedPath)
            assertEquals("recoverable", requests[4].url.queryParameter("status"))
            assertEquals("true", requests[4].url.queryParameter("autoAppliedOnly"))
            requests.forEach { assertEquals("50", it.url.queryParameter("pageSize")) }
        }

    companion object {
        private const val ID = 4_000_000_000L
    }
}

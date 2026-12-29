package com.johnsontech.kanbantasker.core.network

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.encodeToString
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory

class BoardTaskSummaryTransportTest {
    @Test fun `canonical collection encodes opaque reverse cursor and decodes display previews`() =
        runTest {
            val requests = mutableListOf<Request>()
            val api = fixtureApi(requests)
            val page =
                api.boardTaskSummaryPage(
                    1,
                    mapOf(
                        "boardId" to "3",
                        "effectiveColumnId" to "9",
                        "pageSize" to "50",
                        "beforeTaskId" to "20",
                        "cursor" to "opaque+/=",
                        "includeMetadata" to "false",
                        "query" to "two words & tag",
                        "sort" to "manual",
                        "archive" to "active",
                        "timeZoneId" to "UTC",
                    ),
                )
            val request = requests.single()
            assertEquals("/api/v1/workspaces/1/tasks", request.url.encodedPath)
            assertEquals("opaque+/=", request.url.queryParameter("cursor"))
            assertEquals("two words & tag", request.url.queryParameter("query"))
            assertEquals("20", request.url.queryParameter("beforeTaskId"))
            assertEquals("9", request.url.queryParameter("effectiveColumnId"))
            assertEquals("false", request.url.queryParameter("includeMetadata"))
            assertEquals("50", request.url.queryParameter("pageSize"))
            assertEquals("bounded preview", page.items.single().descriptionPreview)
            assertEquals(1000, page.items.single().stepCount)
            assertEquals(
                1,
                page.items
                    .single()
                    .stepPreview.size,
            )
            assertEquals("earlier+/=", page.nextCursor)
            assertTrue(page.isAnchoredWindow)
        }

    private fun fixtureApi(requests: MutableList<Request>): KanbanApiService {
        val wire =
            BoardTaskSummaryWire(
                8,
                3,
                "Card",
                "bounded preview",
                "Review",
                100,
                "High",
                "tag",
                false,
                false,
                null,
                null,
                null,
                null,
                1000,
                750,
                6,
                "Weekly",
                listOf(BoardTaskStepPreviewWire(4, "visible step", false, 1)),
            )
        val payload =
            NetworkJson.encodeToString(
                CollectionPageWire(listOf(wire), "earlier+/=", "version", 1000, isAnchoredWindow = true),
            )
        val client =
            OkHttpClient
                .Builder()
                .addInterceptor { chain ->
                    requests.add(chain.request())
                    Response
                        .Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body(payload.toResponseBody("application/json".toMediaType()))
                        .build()
                }.build()
        return Retrofit
            .Builder()
            .baseUrl("https://fixture.invalid/")
            .client(client)
            .addConverterFactory(NetworkJson.asConverterFactory("application/json".toMediaType()))
            .build()
            .create(KanbanApiService::class.java)
    }
}

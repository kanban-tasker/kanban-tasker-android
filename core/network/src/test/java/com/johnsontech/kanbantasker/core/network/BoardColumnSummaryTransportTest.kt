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

class BoardColumnSummaryTransportTest {
    @Test fun `effective column collection encodes query anchors and preserves long server counts`() =
        runTest {
            val requests = mutableListOf<Request>()
            val api = fixtureApi(requests)
            val page =
                api.boardColumnSummaryPage(
                    1,
                    2,
                    mapOf(
                        "cursor" to "opaque+/=",
                        "anchorColumnId" to "3",
                        "pageSize" to "50",
                        "query" to "two words & tag",
                        "sort" to "title",
                        "archive" to "all",
                        "timeZoneId" to "UTC",
                    ),
                )
            val request = requests.single()
            assertEquals("/api/v1/workspaces/1/boards/2/effective-columns", request.url.encodedPath)
            assertEquals("opaque+/=", request.url.queryParameter("cursor"))
            assertEquals("3", request.url.queryParameter("anchorColumnId"))
            assertEquals("two words & tag", request.url.queryParameter("query"))
            assertEquals("50", request.url.queryParameter("pageSize"))
            assertEquals(3_000_000_000L, page.items.single().taskCount)
            assertEquals(5_000_000_000L, page.boardColumnCounts?.matchedTaskCount)
            assertEquals("Backlog ", page.items.single().defaultCategory)
            assertTrue(page.isAnchoredWindow)
        }

    private fun fixtureApi(requests: MutableList<Request>): KanbanApiService {
        val row = BoardColumnSummaryWire(3, 2, "Review", "", 1, 0, 300.0, "#112233", false, false, false, 3_000_000_000L, "Backlog ")
        val payload =
            NetworkJson.encodeToString(
                BoardColumnSummaryPageWire(
                    listOf(row),
                    "next+/=",
                    "version",
                    5,
                    true,
                    BoardColumnCountsWire(5_000_000_000L),
                ),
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
            .addConverterFactory(
                NetworkJson.asConverterFactory("application/json".toMediaType()),
            ).build()
            .create(KanbanApiService::class.java)
    }
}

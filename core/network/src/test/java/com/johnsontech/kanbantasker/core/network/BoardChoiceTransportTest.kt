package com.johnsontech.kanbantasker.core.network

import kotlinx.coroutines.test.runTest
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory

class BoardChoiceTransportTest {
    @Test fun `real board boundary and reverse cursor are transmitted on existing route with summary defaults`() =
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
                                """{"items":[],"collectionVersion":"v1","totalCount":0}"""
                                    .toResponseBody("application/json".toMediaType()),
                            ).build()
                    }.build()
            val api =
                Retrofit
                    .Builder()
                    .baseUrl("https://fixture.invalid/")
                    .client(client)
                    .addConverterFactory(
                        NetworkJson.asConverterFactory("application/json".toMediaType()),
                    ).build()
                    .create(KanbanApiService::class.java)
            api.boardCatalogPage(7, "raw ?/+", null, anchorBoardId = 900)
            api.boardCatalogPage(7, "raw ?/+", "opaque+/=", beforeBoardId = 900)
            assertEquals("900", requests[0].url.queryParameter("anchorBoardId"))
            assertNull(requests[0].url.queryParameter("beforeBoardId"))
            assertEquals("900", requests[1].url.queryParameter("beforeBoardId"))
            assertEquals("opaque+/=", requests[1].url.queryParameter("cursor"))
            requests.forEach {
                assertEquals("/api/v1/workspaces/7/boards", it.url.encodedPath)
                assertEquals("50", it.url.queryParameter("pageSize"))
                assertEquals("false", it.url.queryParameter("includeMetadata"))
                assertEquals("active", it.url.queryParameter("archive"))
                assertEquals("raw ?/+", it.url.queryParameter("query"))
            }
        }
}

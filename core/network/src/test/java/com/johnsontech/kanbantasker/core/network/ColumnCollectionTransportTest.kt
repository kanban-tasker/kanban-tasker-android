package com.johnsontech.kanbantasker.core.network

import kotlinx.coroutines.test.runTest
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

class ColumnCollectionTransportTest {
    @Test
    fun `configured catalog uses canonical bounded transport and retains editable details`() =
        runTest {
            val requests = mutableListOf<Request>()
            val body = """{
            "items":[{"id":8,"boardId":2,"name":"Ready","position":3,
            "details":{"id":8,"boardId":2,"columnName":"Ready","position":3,
            "isCompleted":true,"maxTaskLimit":9,"width":320.5,"colorHex":"#123456"}}],
            "nextCursor":"next","collectionVersion":"v1"
        }"""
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
                            .body(body.toResponseBody("application/json".toMediaType()))
                            .build()
                    }.build()
            val api =
                Retrofit
                    .Builder()
                    .baseUrl("https://fixture.invalid/")
                    .client(client)
                    .addConverterFactory(NetworkJson.asConverterFactory("application/json".toMediaType()))
                    .build()
                    .create(KanbanApiService::class.java)
            val page = api.columns(1, 2, "opaque+/=")
            val request = requests.single()
            assertEquals("/api/v1/workspaces/1/boards/2/configured-columns", request.url.encodedPath)
            assertEquals("100", request.url.queryParameter("pageSize"))
            assertEquals("opaque+/=", request.url.queryParameter("cursor"))
            assertEquals("next", page.nextCursor)
            val detail = requireNotNull(page.items.single().details)
            assertEquals(9, detail.maxTaskLimit)
            assertEquals(320.5, detail.width)
            assertTrue(detail.isCompleted)
        }
}

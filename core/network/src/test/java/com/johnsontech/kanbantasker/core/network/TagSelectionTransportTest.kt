package com.johnsontech.kanbantasker.core.network

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory

class TagSelectionTransportTest {
    @Test fun `visible color selection sends exact names in bounded body and preserves unknown names`() =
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
                                """{
                    "collectionVersion":"v100","items":[
                        {"name":"A&B","selected":{"id":7,"workspaceId":1,"name":"A&B","colorHex":"#336699"}},
                        {"name":"legacy","selected":null}
                    ]
                }""".toResponseBody("application/json".toMediaType()),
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
            val response = api.tagSelection(1, TagSelectionRequestWire("A&B,legacy"))
            val request = requests.single()
            assertEquals("POST", request.method)
            assertEquals("/api/v1/workspaces/1/tags/selection", request.url.encodedPath)
            assertNull(request.url.query)
            val body = Buffer().also { requireNotNull(request.body).writeTo(it) }.readUtf8()
            val json = NetworkJson.parseToJsonElement(body).jsonObject
            assertEquals(setOf("tags"), json.keys)
            assertEquals("A&B,legacy", json.getValue("tags").jsonPrimitive.content)
            assertEquals(
                "#336699",
                response.items
                    .first()
                    .selected
                    ?.colorHex,
            )
            assertNull(response.items.last().selected)
        }
}

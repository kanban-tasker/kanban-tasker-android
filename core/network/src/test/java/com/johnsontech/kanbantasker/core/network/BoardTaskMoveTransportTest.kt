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
import org.junit.Assert.assertFalse
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory

class BoardTaskMoveTransportTest {
    @Test fun `canonical guarded move includes revision and exact column and decodes committed receipt`() =
        runTest {
            val requests = mutableListOf<Request>()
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
                            .body(
                                """{"task":{"id":8,"boardId":2,"title":"Card","category":"","positionKey":150},
                            "affectedTasks":[{"id":8,"category":"","positionKey":150}],
                            "clientMoveId":"move-8","collectionVersion":"107","requiresColumnRefresh":true}""".toResponseBody(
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
            val result = api.moveBoardTask(1, 8, BoardTaskMoveWire(4, "", "100", "move-8", afterTaskId = 7))
            val request = requests.single()
            assertEquals("POST", request.method)
            assertEquals("/api/v1/workspaces/1/tasks/8/move", request.url.encodedPath)
            val body = NetworkJson.parseToJsonElement(Buffer().also { request.body!!.writeTo(it) }.readUtf8()).jsonObject
            assertEquals("4", body.getValue("effectiveColumnId").jsonPrimitive.content)
            assertEquals("100", body.getValue("collectionVersion").jsonPrimitive.content)
            assertEquals("", body.getValue("category").jsonPrimitive.content)
            assertEquals("7", body.getValue("afterTaskId").jsonPrimitive.content)
            assertFalse(body.containsKey("columnGroup"))
            assertEquals("107", result.collectionVersion)
            assertEquals("move-8", result.clientMoveId)
            assertEquals(true, result.requiresColumnRefresh)
        }
}

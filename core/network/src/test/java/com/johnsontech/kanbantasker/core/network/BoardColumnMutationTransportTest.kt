package com.johnsontech.kanbantasker.core.network

import com.johnsontech.kanbantasker.core.model.KanbanColumn
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.jsonArray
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
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory

class BoardColumnMutationTransportTest {
    @Test fun `canonical column commands use guarded bodies and decode scalar receipts`() =
        runTest {
            val requests = mutableListOf<Request>()
            val api = api(requests)
            val column = KanbanColumn(4, 2, " Review ", 12, width = 260.0)
            assertEquals(column, api.writeBoardColumn(1, 2, BoardColumnMutationRequests.Write(column, "100")).column)
            assertEquals(column, api.positionBoardColumn(1, 2, 4, BoardColumnMutationRequests.Position("101", 9, 7)).column)
            assertEquals(null, api.removeBoardColumn(1, 2, 4, BoardColumnMutationRequests.Remove("102", true)).column)
            assertEquals(
                "107",
                api
                    .orderBoardColumns(
                        1,
                        2,
                        BoardColumnMutationRequests.Order(
                            "103",
                            listOf(
                                BoardColumnMutationRequests.Move(4, direction = -1),
                            ),
                        ),
                    ).collectionVersion,
            )
            assertEquals(
                listOf(
                    "/api/v1/workspaces/1/boards/2/columns/write",
                    "/api/v1/workspaces/1/boards/2/columns/4/position",
                    "/api/v1/workspaces/1/boards/2/columns/4/remove",
                    "/api/v1/workspaces/1/boards/2/columns/positions",
                ),
                requests.map { it.url.encodedPath },
            )
            assertEquals(List(4) { "POST" }, requests.map { it.method })
            val bodies =
                requests.map { request ->
                    NetworkJson.parseToJsonElement(Buffer().also { requireNotNull(request.body).writeTo(it) }.readUtf8()).jsonObject
                }
            assertEquals(listOf("100", "101", "102", "103"), bodies.map { it.getValue("collectionVersion").jsonPrimitive.content })
            assertEquals(
                " Review ",
                bodies[0]
                    .getValue("column")
                    .jsonObject
                    .getValue("columnName")
                    .jsonPrimitive.content,
            )
            assertEquals("9", bodies[1].getValue("beforeColumnId").jsonPrimitive.content)
            assertEquals("7", bodies[1].getValue("afterColumnId").jsonPrimitive.content)
            assertEquals("true", bodies[2].getValue("deleteTasks").jsonPrimitive.content)
            assertEquals(
                "-1",
                bodies[3]
                    .getValue("moves")
                    .jsonArray
                    .single()
                    .jsonObject
                    .getValue("direction")
                    .jsonPrimitive.content,
            )
        }

    private fun api(requests: MutableList<Request>): KanbanApiService {
        val client =
            OkHttpClient
                .Builder()
                .addInterceptor { chain ->
                    requests.add(chain.request())
                    val scalar =
                        if (requests.size <= 2) {
                            """{"id":4,"boardId":2,"columnName":" Review ","position":12,"width":260}"""
                        } else {
                            "null"
                        }
                    Response
                        .Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body("""{"column":$scalar,"collectionVersion":"107"}""".toResponseBody("application/json".toMediaType()))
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

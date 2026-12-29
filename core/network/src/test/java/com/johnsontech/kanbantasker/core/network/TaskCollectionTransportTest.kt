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

class TaskCollectionTransportTest {
    @Test
    fun `task scalar catalog requests canonical query pages and decodes full metadata not previews`() =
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
                              "items":[{"id":7,"boardId":3,"title":"Task","descriptionPreview":"Preview",
                              "category":"Review","positionKey":8,"isArchived":false,"stepCount":12,"completedStepCount":9,
                              "metadata":{"id":7,"boardId":3,"title":"Task","description":"Full editable description",
                              "category":"Review","positionKey":8,"isArchived":false,"recurrenceKind":"Weekly"}}],
                              "collectionVersion":"v1","nextCursor":"next"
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
            val page = api.taskCatalogPage(1, 3, true, "opaque+/=", 100, true)
            val request = requests.single()
            assertEquals("/api/v1/workspaces/1/tasks", request.url.encodedPath)
            assertEquals("100", request.url.queryParameter("pageSize"))
            assertEquals("3", request.url.queryParameter("boardId"))
            assertEquals("true", request.url.queryParameter("includeArchived"))
            assertEquals("true", request.url.queryParameter("includeMetadata"))
            assertEquals("opaque+/=", request.url.queryParameter("cursor"))
            val item = page.items.single()
            assertEquals("Full editable description", item.metadata?.description)
            assertEquals("Weekly", item.metadata?.recurrenceKind)
            assertEquals(12, item.stepCount)
            assertEquals(9, item.completedStepCount)
            assertTrue(requireNotNull(item.metadata).steps.isEmpty())
            assertEquals("next", page.nextCursor)
        }
}

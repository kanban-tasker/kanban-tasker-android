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

class TaskAttachmentCollectionTransportTest {
    @Test
    fun `canonical attachment route serializes real seek ids and decodes actual server fields`() =
        runTest {
            val requests = mutableListOf<Request>()
            val body = """{"items":[{"id":8,"workspaceId":9,"taskId":41,"fileName":"stored.pdf",
            "originalFileName":"Original.pdf","contentType":"application/pdf","sizeBytes":32,
            "isCloudAttachment":true,"uploadStatus":"Active","createdAt":"2026-10-03T00:00:00Z"}],
            "collectionVersion":"v1","totalCount":1000,"isAnchoredWindow":true}"""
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
            val anchored = api.attachments(9, 41, pageSize = 50, anchorAttachmentId = 8)
            api.attachments(9, 41, pageSize = 50, beforeAttachmentId = 8)
            api.attachments(9, 41, "opaque+/=", 50, anchorAttachmentId = 8)
            assertEquals("/api/v1/workspaces/9/tasks/41/attachments", requests.first().url.encodedPath)
            assertEquals("50", requests.first().url.queryParameter("pageSize"))
            assertEquals("8", requests.first().url.queryParameter("anchorAttachmentId"))
            assertEquals("8", requests[1].url.queryParameter("beforeAttachmentId"))
            assertEquals("opaque+/=", requests[2].url.queryParameter("cursor"))
            assertEquals("8", requests[2].url.queryParameter("anchorAttachmentId"))
            assertEquals(1000, anchored.totalCount)
            assertEquals("Active", anchored.items.single().uploadStatus)
            assertTrue(anchored.isAnchoredWindow)
        }
}

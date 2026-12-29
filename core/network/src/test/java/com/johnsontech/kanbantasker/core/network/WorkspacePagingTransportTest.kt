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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory

class WorkspacePagingTransportTest {
    @Test fun `workspace collection encodes opaque cursor search and forward anchor`() =
        runTest {
            val requests = mutableListOf<Request>()
            val page =
                fixtureApi(requests).workspacesPage(
                    mapOf(
                        "query" to "two words & tag",
                        "archive" to "all",
                        "pageSize" to "50",
                        "cursor" to "opaque+/=",
                        "anchorWorkspaceId" to "75",
                    ),
                )
            val request = requests.single()
            assertEquals("GET", request.method)
            assertEquals("/api/v1/workspaces", request.url.encodedPath)
            assertEquals("two words & tag", request.url.queryParameter("query"))
            assertEquals("all", request.url.queryParameter("archive"))
            assertEquals("50", request.url.queryParameter("pageSize"))
            assertEquals("opaque+/=", request.url.queryParameter("cursor"))
            assertEquals("75", request.url.queryParameter("anchorWorkspaceId"))
            assertNull(request.url.queryParameter("beforeWorkspaceId"))
            assertEquals("revision", page.collectionVersion)
            assertEquals(3000, page.totalCount)
            assertEquals(3000, page.counts?.activeCount)
            assertTrue(page.isAnchoredWindow)
        }

    @Test fun `workspace backward seek keeps absent continuation and forward anchor omitted`() =
        runTest {
            val requests = mutableListOf<Request>()
            fixtureApi(requests).workspacesPage(
                mapOf("query" to "", "archive" to "active", "pageSize" to "50", "beforeWorkspaceId" to "75"),
            )
            val request = requests.single()
            assertEquals("/api/v1/workspaces", request.url.encodedPath)
            assertEquals("", request.url.queryParameter("query"))
            assertEquals("active", request.url.queryParameter("archive"))
            assertEquals("50", request.url.queryParameter("pageSize"))
            assertEquals("75", request.url.queryParameter("beforeWorkspaceId"))
            assertNull(request.url.queryParameter("cursor"))
            assertNull(request.url.queryParameter("anchorWorkspaceId"))
            assertEquals(setOf("query", "archive", "pageSize", "beforeWorkspaceId"), request.url.queryParameterNames)
        }

    @Test fun `bootstrap posts to idempotent default endpoint and accepts existing workspace`() =
        runTest {
            val requests = mutableListOf<Request>()
            val winner = fixtureApi(requests, """{"id":88,"name":"Existing workspace"}""").ensureDefaultWorkspace()
            assertEquals(88, winner.id)
            assertEquals("POST", requests.single().method)
            assertEquals("/api/v1/workspaces/default", requests.single().url.encodedPath)
        }

    private fun fixtureApi(
        requests: MutableList<Request>,
        payload: String =
            NetworkJson.encodeToString(
                WorkspacePageWire(emptyList(), null, "revision", 3000, WorkspaceCountsWire(3000, 0), true),
            ),
    ): KanbanApiService {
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

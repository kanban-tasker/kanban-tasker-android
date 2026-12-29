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

class GroupedAgendaTransportTest {
    @Test
    fun `standard summary route retains authoritative metrics without Personal policy`() =
        runTest {
            val requests = mutableListOf<Request>()
            val api =
                api(
                    requests,
                    """{
                        "totalCount":1000,"matchingCount":850,"openCount":700,
                        "overdueCount":55,"highCount":22,"collectionVersion":"revision+/="
                    }""",
                )
            val result =
                api.groupedAgendaSummary(
                    mapOf(
                        "scope" to "all",
                        "asOf" to "2026-03-08T16:00:00Z",
                        "timeZoneId" to "America/New_York",
                    ),
                )
            assertEquals(1000, result.totalCount)
            assertEquals(850, result.matchingCount)
            assertEquals(55, result.overdueCount)
            assertEquals("/api/v1/agenda/my-plate/summary", requests.single().url.encodedPath)
            assertNull(requests.single().url.queryParameter("policy"))
        }

    @Test
    fun `group before seek preserves exact provider key title order and anchored metadata`() =
        runTest {
            val requests = mutableListOf<Request>()
            val api =
                api(
                    requests,
                    """{
                        "items":[{"key":"c:Z","title":" Z ","totalCount":25},{"key":"c:A","title":"a","totalCount":1000}],
                        "nextCursor":"opaque+/=","collectionVersion":"v1","totalCount":500,"isAnchoredWindow":true
                    }""",
                )
            val page = api.groupedAgendaGroups(mapOf("beforeGroupKey" to "c:İ +/", "pageSize" to "5", "collectionVersion" to "v1"))
            assertEquals(listOf("c:Z", "c:A"), page.items.map { it.key })
            assertEquals(" Z ", page.items.first().title)
            assertEquals(500, page.totalCount)
            assertEquals(true, page.isAnchoredWindow)
            assertEquals("/api/v1/agenda/my-plate/groups", requests.single().url.encodedPath)
            assertEquals("c:İ +/", requests.single().url.queryParameter("beforeGroupKey"))
            assertEquals("5", requests.single().url.queryParameter("pageSize"))
        }

    @Test
    fun `task real ID and reverse cursor stay on existing canonical route`() =
        runTest {
            val requests = mutableListOf<Request>()
            val api =
                api(
                    requests,
                    """{
                        "items":[{"id":900,"boardId":7,"workspaceId":2,"title":"Exact task","category":" Doing "}],
                        "collectionVersion":"v1","totalCount":1000,"isAnchoredWindow":true
                    }""",
                )
            val page =
                api.groupedAgendaTasks(
                    mapOf(
                        "groupKey" to "c:DOING",
                        "beforeTaskId" to "950",
                        "cursor" to "before+/=",
                        "pageSize" to "50",
                        "collectionVersion" to "v1",
                    ),
                )
            assertEquals(900, page.items.single().id)
            assertEquals(" Doing ", page.items.single().category)
            assertEquals(2, page.items.single().workspaceId)
            assertEquals("/api/v1/agenda/my-plate/group-tasks", requests.single().url.encodedPath)
            assertEquals("before+/=", requests.single().url.queryParameter("cursor"))
            assertEquals("950", requests.single().url.queryParameter("beforeTaskId"))
        }

    @Test
    fun `board choice seeks preserve authoritative empty board labels and counts`() =
        runTest {
            val requests = mutableListOf<Request>()
            val api =
                api(
                    requests,
                    """{
                        "items":[{"id":800,"workspaceId":7,"workspaceName":"","name":" Empty board "}],
                        "collectionVersion":"v2","totalCount":1000,"isAnchoredWindow":true
                    }""",
                )
            val page =
                api.agendaBoardsPage(
                    mapOf("anchorBoardId" to "800", "pageSize" to "50", "collectionVersion" to "v2", "query" to "raw İ"),
                )
            assertEquals("", page.items.single().workspaceName)
            assertEquals(" Empty board ", page.items.single().name)
            assertEquals(1000, page.totalCount)
            assertEquals("/api/v1/agenda/boards", requests.single().url.encodedPath)
            assertEquals("800", requests.single().url.queryParameter("anchorBoardId"))
            assertEquals("raw İ", requests.single().url.queryParameter("query"))
        }

    private fun api(
        requests: MutableList<Request>,
        body: String,
    ): KanbanApiService {
        val client =
            OkHttpClient
                .Builder()
                .addInterceptor { chain ->
                    val request = chain.request()
                    requests += request
                    Response
                        .Builder()
                        .request(request)
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body(body.toResponseBody("application/json".toMediaType()))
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

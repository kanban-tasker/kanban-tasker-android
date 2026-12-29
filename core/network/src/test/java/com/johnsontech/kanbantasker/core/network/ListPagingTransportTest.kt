package com.johnsontech.kanbantasker.core.network

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.jsonObject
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

class ListPagingTransportTest {
    @Test fun `complete item catalog transport uses canonical envelope and explicit query bounds`() =
        runTest {
            val requests = mutableListOf<Request>()
            val api =
                api(
                    requests,
                    """{
                        "items":[{"id":7,"listId":5,"title":"Full item","notes":"Complete notes"}],
                        "collectionVersion":"v1","nextCursor":"next"
                    }""",
                )
            val page = api.listItems(1, 5, "opaque+/=")
            val request = requests.single()
            assertEquals("/api/v1/workspaces/1/lists/5/items", request.url.encodedPath)
            assertEquals("100", request.url.queryParameter("pageSize"))
            assertEquals("true", request.url.queryParameter("includeCompleted"))
            assertEquals("opaque+/=", request.url.queryParameter("cursor"))
            assertEquals("Complete notes", page.items.single().notes)
            assertEquals("next", page.nextCursor)
        }

    @Test fun `tag routes preserve opaque handles and distinguish group aggregates from item totals`() =
        runTest {
            val requests = mutableListOf<Request>()
            val groups =
                api(
                    requests,
                    """{
                        "items":[],"collectionVersion":"v1","totalCount":0,
                        "listTagGroupCounts":{"uniqueItemCount":0,"membershipCount":0,"groupCount":0}
                    }""",
                )
            assertEquals(0, groups.listTagGroupsPage(1, 5, "a&b", null, false).listTagGroupCounts?.uniqueItemCount)
            assertEquals("/api/v1/workspaces/1/lists/5/item-tag-groups", requests.single().url.encodedPath)
            requests.clear()
            val items = api(requests, """{"items":[],"collectionVersion":"v1","totalCount":0}""")
            assertNull(items.listTagGroupItemsPage(1, 5, "opaque+/=", "a&b", "cursor+/=", false).itemCounts)
            val request = requests.single()
            assertEquals("/api/v1/workspaces/1/lists/5/item-tag-groups/items", request.url.encodedPath)
            assertEquals("opaque+/=", request.url.queryParameter("groupHandle"))
            assertEquals("cursor+/=", request.url.queryParameter("cursor"))
            assertEquals("a&b", request.url.queryParameter("query"))
            assertEquals("TitleAndTags", request.url.queryParameter("searchScope"))
            assertEquals("Manual", request.url.queryParameter("order"))
            assertEquals("50", request.url.queryParameter("pageSize"))
        }

    @Test fun `list card discovery binds item filters without reusing list name search`() =
        runTest {
            val requests = mutableListOf<Request>()
            val api = api(requests, """{"items":[],"collectionVersion":"v1","totalCount":120,"listCardCounts":{"matchedItemCount":125}}""")
            val page = api.listCardsPage(1, "item tag", null, false, "Due", anchorListId = 5)
            assertEquals(125, page.listCardCounts?.matchedItemCount)
            assertEquals(120, page.totalCount)
            val request = requests.single()
            assertEquals("/api/v1/workspaces/1/list-cards", request.url.encodedPath)
            assertEquals("item tag", request.url.queryParameter("query"))
            assertEquals("false", request.url.queryParameter("includeCompleted"))
            assertEquals("TitleAndTags", request.url.queryParameter("searchScope"))
            assertEquals("Due", request.url.queryParameter("order"))
            assertEquals("5", request.url.queryParameter("anchorListId"))
        }

    @Test
    fun `step transport sends only server direction and revision not partial ordered ids`() =
        runTest {
            val requests = mutableListOf<Request>()
            val api = api(requests, """{"id":7,"listId":5,"title":"Moved"}""")
            assertEquals(7, api.stepListItem(1, 5, 7, ListItemStepRequest(1, "v1")).id)
            val request = requests.single()
            assertEquals("POST", request.method)
            assertEquals("/api/v1/workspaces/1/lists/5/items/7/position", request.url.encodedPath)
            val body = Buffer().also { requireNotNull(request.body).writeTo(it) }.readUtf8()
            assertEquals(setOf("direction", "collectionVersion"), NetworkJson.parseToJsonElement(body).jsonObject.keys)
        }

    @Test
    fun `inherited list item transport binds search sort anchors and decodes full item counts`() =
        runTest {
            val requests = mutableListOf<Request>()
            val api =
                api(
                    requests,
                    """{
            "items":[{"id":7,"listId":5,"title":"Full item","notes":"Complete notes","tags":"one,two","recurrenceKind":"Weekly","recurrenceInterval":2}],
            "nextCursor":"opaque","collectionVersion":"v1","totalCount":120,
            "itemCounts":{"openCount":100,"completedCount":20,"dueTodayCount":4},"isAnchoredWindow":true
        }""",
                )
            val page = api.listItemPage(1, 5, "A&B", "protected+cursor", true, "Due", "TitleAndTags", anchorItemId = 7)
            val request = requests.single()
            assertEquals("/api/v1/workspaces/1/lists/5/items", request.url.encodedPath)
            assertEquals("A&B", request.url.queryParameter("query"))
            assertEquals("protected+cursor", request.url.queryParameter("cursor"))
            assertEquals("Due", request.url.queryParameter("order"))
            assertEquals("TitleAndTags", request.url.queryParameter("searchScope"))
            assertEquals("7", request.url.queryParameter("anchorItemId"))
            assertEquals("50", request.url.queryParameter("pageSize"))
            assertEquals(120, page.totalCount)
            assertEquals(20, page.itemCounts?.completedCount)
            assertEquals("Complete notes", page.items.single().notes)
            assertEquals("Weekly", page.items.single().recurrenceKind)
        }

    @Test
    fun `list discovery and metadata use separate scoped routes`() =
        runTest {
            val requests = mutableListOf<Request>()
            val api = api(requests, """{"items":[],"collectionVersion":"v1","totalCount":0,"counts":{"activeCount":0,"archivedCount":2}}""")
            assertEquals(0, api.listCatalogPage(1, "name", null).totalCount)
            assertEquals("/api/v1/workspaces/1/lists", requests.single().url.encodedPath)
            assertNull(requests.single().url.queryParameter("cursor"))
            requests.clear()
            val detailApi = api(requests, """{"id":5,"workspaceId":1,"name":"Exact","notes":"Not a preview"}""")
            assertEquals("Not a preview", detailApi.listMetadata(1, 5).notes)
            assertEquals("/api/v1/workspaces/1/lists/5/metadata", requests.single().url.encodedPath)
        }

    @Test fun `reversible seeks use optional scoped query parameters and preserve opaque handles`() =
        runTest {
            val requests = mutableListOf<Request>()
            val api = api(requests, """{"items":[],"collectionVersion":"v1","totalCount":0}""")
            api.listCardsPage(1, "", null, true, "Manual", beforeListId = 12)
            assertEquals("12", requests.last().url.queryParameter("beforeListId"))
            assertNull(requests.last().url.queryParameter("anchorListId"))

            api.listItemPage(1, 5, "", null, true, "Due", "TitleAndTags", beforeItemId = 15)
            assertEquals("15", requests.last().url.queryParameter("beforeItemId"))
            api.listTagGroupsPage(1, 5, "", null, true, beforeGroupHandle = "before+/=")
            assertEquals("before+/=", requests.last().url.queryParameter("beforeGroupHandle"))
            api.listTagGroupsPage(1, 5, "", null, true, anchorGroupHandle = "anchor+/=")
            assertEquals("anchor+/=", requests.last().url.queryParameter("anchorGroupHandle"))

            api.listTagGroupItemsPage(1, 5, "group+/=", "", null, true, beforeItemId = 25)
            assertEquals("25", requests.last().url.queryParameter("beforeItemId"))
            assertEquals("group+/=", requests.last().url.queryParameter("groupHandle"))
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

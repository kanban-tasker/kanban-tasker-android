package com.johnsontech.kanbantasker.core.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import retrofit2.http.GET
import retrofit2.http.Query

class PagingNetworkContractTest {
    @Test
    fun `collection routes use explicit cursor and size without a legacy array transport`() {
        val method = KanbanApiService::class.java.methods.single { it.name == "aiConversationsPage" }
        assertEquals("api/v1/workspaces/{workspaceId}/ai/conversations", requireNotNull(method.getAnnotation(GET::class.java)).value)
        val queryNames =
            method.parameterAnnotations
                .flatMap { it.toList() }
                .filterIsInstance<Query>()
                .map { it.value }
        assertEquals(listOf("cursor", "pageSize", "anchorConversationId", "beforeConversationId"), queryNames)
        assertNull(KanbanApiService::class.java.methods.singleOrNull { it.name == "aiConversations" })
    }

    @Test
    fun `page serialization retains opaque version cursor and optional count`() {
        val page =
            NetworkJson.decodeFromString<CollectionPageWire<Int>>(
                """{"items":[1,2],"nextCursor":"opaque","collectionVersion":"v1","totalCount":51}""",
            )
        assertEquals(listOf(1, 2), page.items)
        assertEquals("opaque", page.nextCursor)
        assertEquals("v1", page.collectionVersion)
        assertEquals(51, page.totalCount)
        val final =
            NetworkJson.decodeFromString<CollectionPageWire<Int>>(
                """{"items":[],"nextCursor":null,"collectionVersion":"v1"}""",
            )
        assertNull(final.nextCursor)
        assertNull(final.totalCount)
    }
}

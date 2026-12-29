package com.johnsontech.kanbantasker.core.network

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ColumnCatalogWireTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test fun `configured column wire preserves complete detail flags and exact selection envelope`() {
        val item =
            """
            {"id":8,"boardId":2,"name":"Ready","position":3,
             "details":{"id":8,"boardId":2,"columnName":"Ready","position":3,
             "isArchive":false,"isCompleted":true,"isFuture":false,
             "maxTaskLimit":9,"width":320.5,"colorHex":"#123456"}}
            """.trimIndent()
        val page =
            json.decodeFromString<CollectionPageWire<ColumnCatalogWire>>(
                """{"items":[$item],"nextCursor":"opaque","collectionVersion":"v1","totalCount":500}""",
            )
        assertEquals(500, page.totalCount)
        assertEquals("opaque", page.nextCursor)
        val detail = requireNotNull(page.items.single().details)
        assertTrue(detail.isCompleted)
        assertEquals(9, detail.maxTaskLimit)
        assertEquals(320.5, detail.width)
        val selected =
            json.decodeFromString<ColumnSelectionWire>(
                """{"selected":$item,"defaultCategory":"Open","collectionVersion":"v1"}""",
            )
        assertEquals(detail, selected.selected?.details)
    }
}

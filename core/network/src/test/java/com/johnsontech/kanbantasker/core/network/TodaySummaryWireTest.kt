package com.johnsontech.kanbantasker.core.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import java.time.format.DateTimeParseException

class TodaySummaryWireTest {
    @Test
    fun `a bad timestamp discards only the optional Today pages and leaves required data strict`() {
        val task = """{"id":9,"boardId":3,"workspaceId":2,"title":"Reminder","category":"Open","dueAt":"bad-time"}"""
        val payload =
            """
            {
                "upcoming":[], "highPriority":[], "listItemsDueToday":[],
                "dueTodayCount":1, "overdueCount":0, "collectionVersion":"v7",
                "taskBootstrap":{
                    "dueToday":{"totalCount":1,"items":[$task],"collectionVersion":"v7"},
                    "overdue":{"totalCount":0,"items":[],"collectionVersion":"v7"}
                }
            }
            """.trimIndent()
        val valid = NetworkJson.decodeFromString<TodaySummaryWire>(payload.replace("bad-time", "2026-12-13T09:00:00-05:00"))
        val due = requireNotNull(valid.taskBootstrap?.dueToday)
        assertEquals(9, due.items.single().id)
        val fallback = NetworkJson.decodeFromString<TodaySummaryWire>(payload)
        assertEquals(valid.copy(taskBootstrap = null), fallback)
        assertThrows(DateTimeParseException::class.java) {
            NetworkJson.decodeFromString<TodaySummaryWire>(payload.replace("\"upcoming\":[]", "\"upcoming\":[$task]"))
        }
    }

    @Test
    fun `incomplete optional task pages keep the real summary available for paging`() {
        val summary =
            NetworkJson.decodeFromString<TodaySummaryWire>(
                """
                {
                    "upcoming":[], "highPriority":[], "listItemsDueToday":[],
                    "dueTodayCount":2, "overdueCount":1, "collectionVersion":"v1",
                    "taskBootstrap":{"dueToday":{"totalCount":2}}
                }
                """.trimIndent(),
            )
        assertEquals(2, summary.dueTodayCount)
        assertEquals("v1", summary.collectionVersion)
        assertNull(summary.taskBootstrap)
    }

    @Test
    fun `complete optional pages decode with normal page fields`() {
        val summary =
            NetworkJson.decodeFromString<TodaySummaryWire>(
                """
                {
                    "upcoming":[], "highPriority":[], "listItemsDueToday":[],
                    "dueTodayCount":0, "overdueCount":0, "collectionVersion":"v2",
                    "taskBootstrap":{
                        "dueToday":{"totalCount":0,"items":[],"collectionVersion":"v2"},
                        "overdue":{"totalCount":0,"items":[],"collectionVersion":"v2"}
                    }
                }
                """.trimIndent(),
            )
        assertEquals("v2", summary.taskBootstrap?.dueToday?.collectionVersion)
        assertEquals(0, summary.taskBootstrap?.overdue?.totalCount)
    }
}

package com.johnsontech.kanbantasker.core.network

import com.johnsontech.kanbantasker.core.model.KanbanTask
import com.johnsontech.kanbantasker.core.model.TaskDraft
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class TaskUpdatedAtWireTest {
    @Test
    fun `metadata timestamp remains opaque through draft serialization`() {
        val timestamp = "2026-10-09T18:01:00.1234567+00:00"
        val task =
            NetworkJson.decodeFromString<KanbanTask>(
                """{"id":41,"boardId":3,"title":"Original","category":"Open","updatedAt":"$timestamp"}""",
            )
        val draft = TaskDraft(boardId = task.boardId, title = task.title, category = task.category, updatedAt = task.updatedAt)
        val body = NetworkJson.parseToJsonElement(NetworkJson.encodeToString(draft)).jsonObject

        assertEquals(timestamp, task.updatedAt)
        assertEquals(timestamp, body.getValue("updatedAt").jsonPrimitive.content)
    }

    @Test
    fun `legacy absent and null timestamps remain optional`() {
        for (suffix in listOf("", ",\"updatedAt\":null")) {
            val task =
                NetworkJson.decodeFromString<KanbanTask>(
                    """{"id":41,"boardId":3,"title":"Original","category":"Open"$suffix}""",
                )
            assertNull(task.updatedAt)
        }
        val body =
            NetworkJson
                .parseToJsonElement(
                    NetworkJson.encodeToString(TaskDraft(boardId = 3, title = "New", category = "Open")),
                ).jsonObject
        assertFalse(body.containsKey("updatedAt"))
    }
}

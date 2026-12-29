package com.johnsontech.kanbantasker.core.network

import com.johnsontech.kanbantasker.core.model.CalendarAgenda
import com.johnsontech.kanbantasker.core.model.MyPlateAgenda
import com.johnsontech.kanbantasker.core.model.TaskListDraft
import com.johnsontech.kanbantasker.core.model.TaskListItemDraft
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Test
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.PATCH
import retrofit2.http.POST

class ListAgendaNetworkContractTest {
    @Test
    fun `retired full agenda methods are absent from the authenticated transport`() {
        val paths =
            KanbanApiService::class.java.methods
                .mapNotNull { it.getAnnotation(GET::class.java)?.value }
                .toSet()
        org.junit.Assert.assertFalse(paths.any { it in setOf("api/v1/agenda/today", "api/v1/agenda/my-plate", "api/v1/agenda/calendar") })
        org.junit.Assert.assertTrue(paths.contains("api/v1/agenda/{section}/tasks"))
        org.junit.Assert.assertTrue(paths.contains("api/v1/agenda/today/summary"))
    }

    @Test
    fun `list mutations use the exact backend routes and verbs`() {
        assertRoute("createList", "POST", "api/v1/workspaces/{workspaceId}/lists")
        assertRoute("updateList", "PATCH", "api/v1/workspaces/{workspaceId}/lists/{listId}")
        assertRoute("deleteList", "DELETE", "api/v1/workspaces/{workspaceId}/lists/{listId}")
        assertRoute(
            "createListItem",
            "POST",
            "api/v1/workspaces/{workspaceId}/lists/{listId}/items",
        )
        assertRoute(
            "copyTaskToList",
            "POST",
            "api/v1/workspaces/{workspaceId}/lists/{listId}/items/from-task",
        )
        assertRoute(
            "updateListItem",
            "PATCH",
            "api/v1/workspaces/{workspaceId}/lists/{listId}/items/{itemId}",
        )
        assertRoute(
            "toggleListItem",
            "POST",
            "api/v1/workspaces/{workspaceId}/lists/{listId}/items/{itemId}/toggle",
        )
        assertRoute(
            "reorderListItems",
            "POST",
            "api/v1/workspaces/{workspaceId}/lists/{listId}/items/reorder",
        )
        assertRoute(
            "deleteListItem",
            "DELETE",
            "api/v1/workspaces/{workspaceId}/lists/{listId}/items/{itemId}",
        )
        assertRoute(
            "convertListItem",
            "POST",
            "api/v1/workspaces/{workspaceId}/lists/{listId}/items/{itemId}/convert-to-task",
        )
    }

    @Test
    fun `list mutation bodies match the backend wire contract`() {
        val listDraft =
            NetworkJson
                .parseToJsonElement(
                    NetworkJson.encodeToString(
                        TaskListDraft(
                            id = 7,
                            name = "Launch",
                            notes = "Release work",
                            colorHex = "#2563EB",
                            iconKey = "rocket",
                            sortOrder = 3,
                        ),
                    ),
                ).jsonObject
        val itemDraft =
            NetworkJson
                .parseToJsonElement(
                    NetworkJson.encodeToString(
                        TaskListItemDraft(
                            id = 31,
                            listId = 7,
                            title = "Run device matrix",
                            notes = "API 26 through 37",
                            tags = "android,release",
                            isCompleted = true,
                            sortOrder = 4,
                            recurrenceKind = "Daily",
                            recurrenceInterval = 2,
                        ),
                    ),
                ).jsonObject

        assertEquals(setOf("id", "name", "notes", "colorHex", "iconKey", "sortOrder"), listDraft.keys)
        assertEquals(
            setOf(
                "id",
                "listId",
                "title",
                "notes",
                "tags",
                "isCompleted",
                "sortOrder",
                "recurrenceKind",
                "recurrenceInterval",
            ),
            itemDraft.keys,
        )
        assertEquals("{\"taskId\":14}", NetworkJson.encodeToString(CopyTaskToListRequest(taskId = 14)))
        assertEquals("{\"isCompleted\":true}", NetworkJson.encodeToString(ToggleItemRequest(isCompleted = true)))
        assertEquals("{\"orderedItemIds\":[31,32]}", NetworkJson.encodeToString(ReorderItemsRequest(listOf(31, 32))))
        assertEquals(
            "{\"boardId\":8,\"columnName\":\"Doing\"}",
            NetworkJson.encodeToString(ConvertListItemRequest(boardId = 8, columnName = "Doing")),
        )
    }

    @Test
    fun `My Plate agenda decodes enriched tasks and board context`() {
        val agenda =
            NetworkJson.decodeFromString<MyPlateAgenda>(
                """
                {
                  "tasks": [
                    {
                      "id": 14,
                      "boardId": 8,
                      "title": "Ship Android",
                      "category": "Doing",
                      "workspaceId": 3,
                      "workspaceName": "Cloud",
                      "boardName": "Product",
                      "columnName": "Doing",
                      "checklistCount": 2,
                      "completedChecklistCount": 1,
                      "dueAt": "2026-08-02T12:00:00Z"
                    }
                  ],
                  "boards": [
                    {
                      "id": 8,
                      "workspaceId": 3,
                      "workspaceName": "Cloud",
                      "name": "Product"
                    }
                  ]
                }
                """.trimIndent(),
            )

        assertEquals("Cloud", agenda.tasks.single().workspaceName)
        assertEquals(2, agenda.tasks.single().checklistCount)
        assertEquals("Product", agenda.boards.single().name)
        assertEquals(3, agenda.boards.single().workspaceId)
    }

    @Test
    fun `Calendar agenda decodes enriched tasks in the requested date window`() {
        val agenda =
            NetworkJson.decodeFromString<CalendarAgenda>(
                """
                {
                  "tasks": [
                    {
                      "id": 21,
                      "boardId": 8,
                      "title": "Release review",
                      "category": "Review",
                      "workspaceId": 3,
                      "workspaceName": "Cloud",
                      "boardName": "Product",
                      "columnName": "Review",
                      "startAt": "2026-08-03T13:00:00Z",
                      "dueAt": "2026-08-03T14:00:00Z",
                      "endAt": "2026-08-03T15:00:00Z"
                    }
                  ]
                }
                """.trimIndent(),
            )

        val task = agenda.tasks.single()
        assertEquals("Release review", task.title)
        assertEquals("Cloud", task.workspaceName)
        assertEquals("Review", task.columnName)
        assertEquals("2026-08-03T13:00:00Z", task.startAt?.toString())
        assertEquals("2026-08-03T15:00:00Z", task.endAt?.toString())
    }

    @Test
    fun `Schedule collection route and wire payload match the backend contract`() {
        val method = SchedulePagingApiService::class.java.declaredMethods.single { it.name == "schedulePage" }
        assertEquals("api/v1/agenda/schedule", method.getAnnotation(GET::class.java)?.value)
        val agenda =
            NetworkJson.decodeFromString<CollectionPageWire<ScheduleOccurrenceWire>>(
                """
                {
                  "collectionVersion": "v1",
                  "totalCount": 1,
                  "nextCursor": null,
                  "projectionId": "33333333-2222-1111-aaaa-777777777777",
                  "items": [
                    {
                      "id": "task-21-workblock-20260803130000",
                      "taskId": 21,
                      "boardId": 8,
                      "workspaceId": 3,
                      "title": "Release review",
                      "workspaceName": "Cloud",
                      "boardName": "Product",
                      "columnName": "Review",
                      "kind": "WorkBlock",
                      "startsAt": "2026-08-03T13:00:00Z",
                      "endsAt": "2026-08-03T14:00:00Z",
                      "isAllDay": false
                    }
                  ]
                }
                """.trimIndent(),
            )

        val occurrence = agenda.items.single()
        assertEquals("WorkBlock", occurrence.kind)
        assertEquals(3, occurrence.workspaceId)
        assertEquals("2026-08-03T13:00:00Z", occurrence.startsAt.toString())
    }

    private fun assertRoute(
        methodName: String,
        expectedVerb: String,
        expectedPath: String,
    ) {
        val method = KanbanApiService::class.java.declaredMethods.single { it.name == methodName }
        val route =
            when (expectedVerb) {
                "POST" -> method.getAnnotation(POST::class.java)?.value
                "PATCH" -> method.getAnnotation(PATCH::class.java)?.value
                "DELETE" -> method.getAnnotation(DELETE::class.java)?.value
                "GET" -> method.getAnnotation(GET::class.java)?.value
                else -> error("Unsupported test verb: $expectedVerb")
            }

        assertEquals(expectedPath, route)
    }
}

package com.johnsontech.kanbantasker.core.network

import org.junit.Assert.assertEquals
import org.junit.Test
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.PATCH
import retrofit2.http.Query

class TaskActivityContractTest {
    @Test
    fun `activity paging stays on collection route with real identity seeks`() {
        val method = TaskDetailCollectionApi::class.java.methods.single { it.name == "taskActivity" }
        assertEquals("api/v1/workspaces/{workspaceId}/tasks/{taskId}/activity", method.getAnnotation(GET::class.java).value)
        val queries = method.parameterAnnotations.flatMap { annotations -> annotations.filterIsInstance<Query>().map { it.value } }
        assertEquals(listOf("cursor", "pageSize", "anchorActivityId", "beforeActivityId"), queries)
    }

    @Test
    fun `activity edit and delete preserve scoped resource routes`() {
        val update = KanbanApiService::class.java.methods.single { it.name == "updateTaskActivity" }
        val delete = KanbanApiService::class.java.methods.single { it.name == "deleteTaskActivity" }
        val resource = "api/v1/workspaces/{workspaceId}/tasks/{taskId}/activity/{activityId}"
        assertEquals(resource, update.getAnnotation(PATCH::class.java).value)
        assertEquals(resource, delete.getAnnotation(DELETE::class.java).value)
    }
}

package com.johnsontech.kanbantasker.core.network

import kotlinx.serialization.encodeToString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Query

class TaskChecklistContractTest {
    @Test
    fun `step collection uses only canonical query parameters`() {
        val method = TaskDetailCollectionApi::class.java.declaredMethods.single { it.name == "steps" }
        assertEquals("api/v1/workspaces/{workspaceId}/tasks/{taskId}/steps", method.getAnnotation(GET::class.java).value)
        val fields = method.parameterAnnotations.flatMap { it.filterIsInstance<Query>() }.map(Query::value)
        assertEquals(listOf("cursor", "pageSize", "anchorStepId", "beforeStepId"), fields)
    }

    @Test
    fun `point metadata and owned step never request complete graph`() {
        val methods = TaskChecklistApi::class.java.declaredMethods.associateBy { it.name }
        assertEquals(
            "api/v1/workspaces/{workspaceId}/tasks/{taskId}/metadata",
            methods.getValue("taskMetadata").getAnnotation(GET::class.java).value,
        )
        assertEquals(
            "api/v1/workspaces/{workspaceId}/tasks/{taskId}/steps/{stepId}",
            methods.getValue("taskStep").getAnnotation(GET::class.java).value,
        )
    }

    @Test
    fun `append sends authority not a position inferred from retained rows`() {
        val method = TaskChecklistApi::class.java.declaredMethods.single { it.name == "appendTaskStep" }
        assertEquals("api/v1/workspaces/{workspaceId}/tasks/{taskId}/steps/append", method.getAnnotation(POST::class.java).value)
        val json = NetworkJson.encodeToString(TaskStepAppendWire("New item", "42"))
        assertTrue(json.contains("\"collectionVersion\":\"42\""))
        assertTrue(!json.contains("position"))
    }

    @Test
    fun `neighbor movement sends no incomplete whole checklist permutation`() {
        val method = TaskChecklistApi::class.java.declaredMethods.single { it.name == "positionTaskStep" }
        assertEquals(
            "api/v1/workspaces/{workspaceId}/tasks/{taskId}/steps/{stepId}/position",
            method.getAnnotation(POST::class.java).value,
        )
        val json = NetworkJson.encodeToString(TaskStepPositionWire(-1, "42"))
        assertTrue(json.contains("\"direction\":-1"))
        assertTrue(json.contains("\"collectionVersion\":\"42\""))
        assertTrue(!json.contains("orderedStepIds"))
    }
}

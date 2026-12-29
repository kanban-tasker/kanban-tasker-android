package com.johnsontech.kanbantasker.core.network

import com.johnsontech.kanbantasker.core.model.KanbanTask
import com.johnsontech.kanbantasker.core.model.TaskStep
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.Path

interface TaskChecklistApi {
    @PATCH("api/v1/workspaces/{workspaceId}/tasks/{taskId}/steps/{stepId}/completion")
    suspend fun setTaskStepCompletion(
        @Path("workspaceId") workspaceId: Int,
        @Path("taskId") taskId: Int,
        @Path("stepId") stepId: Int,
        @Body request: TaskStepCompletionWire,
    ): TaskStep

    @PATCH("api/v1/workspaces/{workspaceId}/tasks/{taskId}/steps/{stepId}/title")
    suspend fun renameTaskStep(
        @Path("workspaceId") workspaceId: Int,
        @Path("taskId") taskId: Int,
        @Path("stepId") stepId: Int,
        @Body request: TaskStepTitleWire,
    ): TaskStep

    @GET("api/v1/workspaces/{workspaceId}/tasks/{taskId}/metadata")
    suspend fun taskMetadata(
        @Path("workspaceId") workspaceId: Int,
        @Path("taskId") taskId: Int,
    ): KanbanTask

    @GET("api/v1/workspaces/{workspaceId}/tasks/{taskId}/steps/{stepId}")
    suspend fun taskStep(
        @Path("workspaceId") workspaceId: Int,
        @Path("taskId") taskId: Int,
        @Path("stepId") stepId: Int,
    ): TaskStep

    @POST("api/v1/workspaces/{workspaceId}/tasks/{taskId}/steps/append")
    suspend fun appendTaskStep(
        @Path("workspaceId") workspaceId: Int,
        @Path("taskId") taskId: Int,
        @Body request: TaskStepAppendWire,
    ): TaskStepReceiptWire

    @POST("api/v1/workspaces/{workspaceId}/tasks/{taskId}/steps/{stepId}/position")
    suspend fun positionTaskStep(
        @Path("workspaceId") workspaceId: Int,
        @Path("taskId") taskId: Int,
        @Path("stepId") stepId: Int,
        @Body request: TaskStepPositionWire,
    ): TaskStepReceiptWire
}

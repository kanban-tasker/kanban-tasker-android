package com.johnsontech.kanbantasker.core.network

import com.johnsontech.kanbantasker.core.model.TaskActivityEntry
import com.johnsontech.kanbantasker.core.model.TaskStep
import retrofit2.http.GET
import retrofit2.http.Path
import retrofit2.http.Query

interface TaskDetailCollectionApi {
    @GET("api/v1/workspaces/{workspaceId}/tasks/{taskId}/steps")
    @Suppress("LongParameterList") // Each typed parameter mirrors a canonical collection query field.
    suspend fun steps(
        @Path("workspaceId") workspaceId: Int,
        @Path("taskId") taskId: Int,
        @Query("cursor") cursor: String? = null,
        @Query("pageSize") pageSize: Int = 100,
        @Query("anchorStepId") anchorStepId: Int? = null,
        @Query("beforeStepId") beforeStepId: Int? = null,
    ): CollectionPageWire<TaskStep>

    @GET("api/v1/workspaces/{workspaceId}/tasks/{taskId}/activity")
    @Suppress("LongParameterList") // Each typed parameter mirrors a canonical collection query field.
    suspend fun taskActivity(
        @Path("workspaceId") workspaceId: Int,
        @Path("taskId") taskId: Int,
        @Query("cursor") cursor: String? = null,
        @Query("pageSize") pageSize: Int = 100,
        @Query("anchorActivityId") anchorActivityId: Int? = null,
        @Query("beforeActivityId") beforeActivityId: Int? = null,
    ): CollectionPageWire<TaskActivityEntry>

    @GET("api/v1/workspaces/{workspaceId}/tasks/{taskId}/attachments")
    @Suppress("LongParameterList") // Each typed parameter mirrors a distinct canonical collection query field.
    suspend fun attachments(
        @Path("workspaceId") workspaceId: Int,
        @Path("taskId") taskId: Int,
        @Query("cursor") cursor: String? = null,
        @Query("pageSize") pageSize: Int = 100,
        @Query("anchorAttachmentId") anchorAttachmentId: Int? = null,
        @Query("beforeAttachmentId") beforeAttachmentId: Int? = null,
    ): CollectionPageWire<TaskAttachmentWire>
}

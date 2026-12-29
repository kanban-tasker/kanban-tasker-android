package com.johnsontech.kanbantasker.core.network

import retrofit2.http.GET
import retrofit2.http.Path
import retrofit2.http.QueryMap

interface BoardTaskPagingApi {
    @GET("api/v1/workspaces/{workspaceId}/tasks")
    suspend fun boardTaskSummaryPage(
        @Path("workspaceId") workspaceId: Int,
        @QueryMap query: Map<String, String>,
    ): CollectionPageWire<BoardTaskSummaryWire>
}

package com.johnsontech.kanbantasker.core.network

import retrofit2.http.GET
import retrofit2.http.Path
import retrofit2.http.QueryMap

interface BoardColumnPagingApi {
    @GET("api/v1/workspaces/{workspaceId}/boards/{boardId}/effective-columns")
    suspend fun boardColumnSummaryPage(
        @Path("workspaceId") workspaceId: Int,
        @Path("boardId") boardId: Int,
        @QueryMap query: Map<String, String>,
    ): BoardColumnSummaryPageWire
}

package com.johnsontech.kanbantasker.core.network

import retrofit2.http.GET
import retrofit2.http.Path
import retrofit2.http.Query

interface ColumnCatalogApi {
    @Suppress("LongParameterList") // Typed wire parameters mirror the canonical seek contract.
    @GET("api/v1/workspaces/{workspaceId}/boards/{boardId}/configured-columns")
    suspend fun configuredColumnsPage(
        @Path("workspaceId") workspaceId: Int,
        @Path("boardId") boardId: Int,
        @Query("query") query: String,
        @Query("cursor") cursor: String?,
        @Query("pageSize") pageSize: Int = 50,
        @Query("anchorColumnId") anchorColumnId: Int? = null,
        @Query("beforeColumnId") beforeColumnId: Int? = null,
    ): CollectionPageWire<ColumnCatalogWire>

    @GET("api/v1/workspaces/{workspaceId}/boards/{boardId}/configured-columns/selection")
    suspend fun configuredColumnDetail(
        @Path("workspaceId") workspaceId: Int,
        @Path("boardId") boardId: Int,
        @Query("columnId") columnId: Int,
    ): ColumnSelectionWire

    @GET("api/v1/workspaces/{workspaceId}/boards/{boardId}/configured-columns/selection")
    suspend fun configuredColumnNamed(
        @Path("workspaceId") workspaceId: Int,
        @Path("boardId") boardId: Int,
        @Query("name") name: String?,
    ): ColumnSelectionWire
}

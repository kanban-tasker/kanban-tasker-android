package com.johnsontech.kanbantasker.core.network

import com.johnsontech.kanbantasker.core.model.Board
import retrofit2.http.GET
import retrofit2.http.Path
import retrofit2.http.Query

interface BoardCatalogApi {
    @Suppress("LongParameterList") // Typed wire fields mirror the additive paging contract.
    @GET("api/v1/workspaces/{workspaceId}/boards")
    suspend fun boardCatalogPage(
        @Path("workspaceId") workspaceId: Int,
        @Query("query") query: String,
        @Query("cursor") cursor: String?,
        @Query("archive") archive: String = "active",
        @Query("pageSize") pageSize: Int = 50,
        @Query("anchorBoardId") anchorBoardId: Int? = null,
        @Query("includeMetadata") includeMetadata: Boolean = false,
        @Query("beforeBoardId") beforeBoardId: Int? = null,
    ): BoardCatalogWire

    @GET("api/v1/workspaces/{workspaceId}/boards/{boardId}/metadata")
    suspend fun boardMetadata(
        @Path("workspaceId") workspaceId: Int,
        @Path("boardId") boardId: Int,
    ): Board
}

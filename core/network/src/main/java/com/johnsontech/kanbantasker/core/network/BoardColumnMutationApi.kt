package com.johnsontech.kanbantasker.core.network

import retrofit2.http.Body
import retrofit2.http.POST
import retrofit2.http.Path

interface BoardColumnMutationApi {
    @POST("api/v1/workspaces/{workspaceId}/boards/{boardId}/columns/write")
    suspend fun writeBoardColumn(
        @Path("workspaceId") workspaceId: Int,
        @Path("boardId") boardId: Int,
        @Body request: BoardColumnMutationRequests.Write,
    ): BoardColumnMutationWire

    @POST("api/v1/workspaces/{workspaceId}/boards/{boardId}/columns/{columnId}/position")
    suspend fun positionBoardColumn(
        @Path("workspaceId") workspaceId: Int,
        @Path("boardId") boardId: Int,
        @Path("columnId") columnId: Int,
        @Body request: BoardColumnMutationRequests.Position,
    ): BoardColumnMutationWire

    @POST("api/v1/workspaces/{workspaceId}/boards/{boardId}/columns/{columnId}/remove")
    suspend fun removeBoardColumn(
        @Path("workspaceId") workspaceId: Int,
        @Path("boardId") boardId: Int,
        @Path("columnId") columnId: Int,
        @Body request: BoardColumnMutationRequests.Remove,
    ): BoardColumnMutationWire

    @POST("api/v1/workspaces/{workspaceId}/boards/{boardId}/columns/positions")
    suspend fun orderBoardColumns(
        @Path("workspaceId") workspaceId: Int,
        @Path("boardId") boardId: Int,
        @Body request: BoardColumnMutationRequests.Order,
    ): BoardColumnMutationWire
}

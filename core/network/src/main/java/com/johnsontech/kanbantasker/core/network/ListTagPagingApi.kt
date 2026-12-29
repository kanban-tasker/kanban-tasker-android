package com.johnsontech.kanbantasker.core.network

import retrofit2.http.GET
import retrofit2.http.Path
import retrofit2.http.Query

interface ListTagPagingApi {
    @Suppress("LongParameterList") // Explicit typed filters mirror the cursor-bound server contract.
    @GET("api/v1/workspaces/{workspaceId}/lists/{listId}/item-tag-groups")
    suspend fun listTagGroupsPage(
        @Path("workspaceId") workspaceId: Int,
        @Path("listId") listId: Int,
        @Query("query") query: String,
        @Query("cursor") cursor: String?,
        @Query("includeCompleted") includeCompleted: Boolean,
        @Query("searchScope") searchScope: String = "TitleAndTags",
        @Query("order") order: String = "Manual",
        @Query("pageSize") pageSize: Int = 50,
        @Query("beforeGroupHandle") beforeGroupHandle: String? = null,
        @Query("anchorGroupHandle") anchorGroupHandle: String? = null,
    ): ListTagGroupPageWire

    @Suppress("LongParameterList") // Never decode or rebuild the protected group handle in the client.
    @GET("api/v1/workspaces/{workspaceId}/lists/{listId}/item-tag-groups/items")
    suspend fun listTagGroupItemsPage(
        @Path("workspaceId") workspaceId: Int,
        @Path("listId") listId: Int,
        @Query("groupHandle") groupHandle: String,
        @Query("query") query: String,
        @Query("cursor") cursor: String?,
        @Query("includeCompleted") includeCompleted: Boolean,
        @Query("searchScope") searchScope: String = "TitleAndTags",
        @Query("order") order: String = "Manual",
        @Query("pageSize") pageSize: Int = 50,
        @Query("anchorItemId") anchorItemId: Int? = null,
        @Query("beforeItemId") beforeItemId: Int? = null,
    ): ListItemPageWire
}

package com.johnsontech.kanbantasker.core.network

import com.johnsontech.kanbantasker.core.model.TaskList
import com.johnsontech.kanbantasker.core.model.TaskListItem
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query

interface ListPagingApi {
    @Suppress("LongParameterList") // Explicit typed item filters are cursor-bound by the server.
    @GET("api/v1/workspaces/{workspaceId}/list-cards")
    suspend fun listCardsPage(
        @Path("workspaceId") workspaceId: Int,
        @Query("query") query: String,
        @Query("cursor") cursor: String?,
        @Query("includeCompleted") includeCompleted: Boolean,
        @Query("order") order: String,
        @Query("searchScope") searchScope: String = "TitleAndTags",
        @Query("pageSize") pageSize: Int = 50,
        @Query("anchorListId") anchorListId: Int? = null,
        @Query("beforeListId") beforeListId: Int? = null,
    ): ListCatalogWire

    @POST("api/v1/workspaces/{workspaceId}/lists/{listId}/items/{itemId}/position")
    suspend fun stepListItem(
        @Path("workspaceId") workspaceId: Int,
        @Path("listId") listId: Int,
        @Path("itemId") itemId: Int,
        @Body request: ListItemStepRequest,
    ): TaskListItem

    @GET("api/v1/workspaces/{workspaceId}/lists")
    @Suppress("LongParameterList") // Explicit cursor-bound discovery and metadata projection options.
    suspend fun listCatalogPage(
        @Path("workspaceId") workspaceId: Int,
        @Query("query") query: String,
        @Query("cursor") cursor: String?,
        @Query("pageSize") pageSize: Int = 50,
        @Query("anchorListId") anchorListId: Int? = null,
        @Query("archive") archive: String = "active",
        @Query("includeMetadata") includeMetadata: Boolean = false,
    ): ListCatalogWire

    @GET("api/v1/workspaces/{workspaceId}/lists/{listId}/metadata")
    suspend fun listMetadata(
        @Path("workspaceId") workspaceId: Int,
        @Path("listId") listId: Int,
    ): TaskList

    @GET("api/v1/workspaces/{workspaceId}/lists/{listId}")
    suspend fun listDetail(
        @Path("workspaceId") workspaceId: Int,
        @Path("listId") listId: Int,
    ): TaskList

    @Suppress("LongParameterList") // Explicit allowlisted fields mirror the scoped collection contract.
    @GET("api/v1/workspaces/{workspaceId}/lists/{listId}/items")
    suspend fun listItemPage(
        @Path("workspaceId") workspaceId: Int,
        @Path("listId") listId: Int,
        @Query("query") query: String,
        @Query("cursor") cursor: String?,
        @Query("includeCompleted") includeCompleted: Boolean,
        @Query("order") order: String,
        @Query("searchScope") searchScope: String,
        @Query("pageSize") pageSize: Int = 50,
        @Query("anchorItemId") anchorItemId: Int? = null,
        @Query("beforeItemId") beforeItemId: Int? = null,
    ): ListItemPageWire

    @GET("api/v1/workspaces/{workspaceId}/lists/{listId}/items/{itemId}")
    suspend fun listItemDetail(
        @Path("workspaceId") workspaceId: Int,
        @Path("listId") listId: Int,
        @Path("itemId") itemId: Int,
    ): TaskListItem
}

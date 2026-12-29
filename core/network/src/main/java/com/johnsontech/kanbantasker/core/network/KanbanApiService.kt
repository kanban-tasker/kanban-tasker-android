package com.johnsontech.kanbantasker.core.network

import com.johnsontech.kanbantasker.core.model.AccountDeletionResult
import com.johnsontech.kanbantasker.core.model.AccountDeletionSummary
import com.johnsontech.kanbantasker.core.model.AiConversationAction
import com.johnsontech.kanbantasker.core.model.AiConversationDetail
import com.johnsontech.kanbantasker.core.model.AiConversationMessage
import com.johnsontech.kanbantasker.core.model.AiConversationSummary
import com.johnsontech.kanbantasker.core.model.AiUsageQuote
import com.johnsontech.kanbantasker.core.model.AppAnnouncement
import com.johnsontech.kanbantasker.core.model.AuthSession
import com.johnsontech.kanbantasker.core.model.AuthUser
import com.johnsontech.kanbantasker.core.model.BillingOverview
import com.johnsontech.kanbantasker.core.model.Board
import com.johnsontech.kanbantasker.core.model.FeedbackDraft
import com.johnsontech.kanbantasker.core.model.GoogleAuthChallenge
import com.johnsontech.kanbantasker.core.model.GooglePlayPurchaseContext
import com.johnsontech.kanbantasker.core.model.IdentityReauthorizationGrant
import com.johnsontech.kanbantasker.core.model.KanbanTask
import com.johnsontech.kanbantasker.core.model.MicrosoftTodoImportOptions
import com.johnsontech.kanbantasker.core.model.MicrosoftTodoSnapshot
import com.johnsontech.kanbantasker.core.model.MicrosoftTodoStatus
import com.johnsontech.kanbantasker.core.model.MicrosoftTodoTask
import com.johnsontech.kanbantasker.core.model.MoveTaskRequest
import com.johnsontech.kanbantasker.core.model.MoveTaskResult
import com.johnsontech.kanbantasker.core.model.SendAiMessageResult
import com.johnsontech.kanbantasker.core.model.TaskActivityEntry
import com.johnsontech.kanbantasker.core.model.TaskDraft
import com.johnsontech.kanbantasker.core.model.TaskList
import com.johnsontech.kanbantasker.core.model.TaskListDraft
import com.johnsontech.kanbantasker.core.model.TaskListItem
import com.johnsontech.kanbantasker.core.model.TaskListItemDraft
import com.johnsontech.kanbantasker.core.model.TaskStep
import com.johnsontech.kanbantasker.core.model.TaskTag
import com.johnsontech.kanbantasker.core.model.UserFeedback
import com.johnsontech.kanbantasker.core.model.UserIdentity
import com.johnsontech.kanbantasker.core.model.Workspace
import com.johnsontech.kanbantasker.core.model.WorkspaceDeletionImpact
import com.johnsontech.kanbantasker.core.model.WorkspaceDraft
import com.johnsontech.kanbantasker.core.model.WorkspaceExportDownloadLink
import com.johnsontech.kanbantasker.core.model.WorkspaceExportJob
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query
import retrofit2.http.QueryMap

@Suppress("TooManyFunctions")
interface KanbanApiService :
    AccountDeletionApiService,
    AgendaPagingApiService,
    BoardCatalogApi,
    BoardColumnPagingApi,
    BoardColumnMutationApi,
    BoardTaskPagingApi,
    ColumnCatalogApi,
    ListPagingApi,
    ListTagPagingApi,
    TaskDetailCollectionApi,
    TaskChecklistApi,
    SchedulePagingApiService {
    @GET("api/v1/paging/capabilities")
    suspend fun pagingCapabilities(): PagingCapabilitiesWire

    @GET("api/v1/workspaces/{workspaceId}/ai/conversations")
    suspend fun aiConversationsPage(
        @Path("workspaceId") workspaceId: Int,
        @Query("cursor") cursor: String? = null,
        @Query("pageSize") pageSize: Int = 50,
        @Query("anchorConversationId") anchorConversationId: Long? = null,
        @Query("beforeConversationId") beforeConversationId: Long? = null,
    ): CollectionPageWire<AiConversationSummary>

    @GET("api/v1/auth/me")
    suspend fun authUser(): AuthUser

    @GET("api/v1/auth/identities")
    suspend fun identities(): List<UserIdentity>

    @POST("api/v1/auth/identities/microsoft/link")
    suspend fun linkMicrosoft(
        @Body request: MicrosoftIdentityLinkRequest,
    ): IdentityLinkResponseWire

    @POST("api/v1/auth/identities/google/link/challenge")
    suspend fun googleLinkChallenge(
        @Body request: GoogleChallengeRequest,
    ): GoogleAuthChallenge

    @POST("api/v1/auth/identities/google/link")
    suspend fun linkGoogle(
        @Body request: GoogleCredentialRequest,
    ): IdentityLinkResponseWire

    @POST("api/v1/auth/identities/apple/link")
    suspend fun linkApple(
        @Body request: ProviderConnectRequest,
    ): ProviderAuthorizeUrl

    @POST("api/v1/auth/apple/deletion-reauthorization")
    suspend fun appleDeletionReauthorization(
        @Body request: ProviderConnectRequest,
    ): ProviderAuthorizeUrl

    @POST("api/v1/auth/identities/{identityId}/unlink")
    suspend fun unlinkIdentity(
        @Path("identityId") identityId: Int,
        @Body request: IdentityUnlinkRequest,
    ): AuthSession

    @POST("api/v1/auth/identities/{identityId}/unlink/reauthorization/microsoft")
    suspend fun reauthorizeIdentityUnlinkWithMicrosoft(
        @Path("identityId") identityId: Int,
        @Body request: IdentityReauthorizationRequest,
    ): IdentityReauthorizationGrant

    @POST("api/v1/auth/identities/{identityId}/unlink/reauthorization/google/challenge")
    suspend fun googleIdentityUnlinkReauthorizationChallenge(
        @Path("identityId") identityId: Int,
        @Body request: GoogleChallengeRequest,
    ): GoogleAuthChallenge

    @POST("api/v1/auth/identities/{identityId}/unlink/reauthorization/google")
    suspend fun reauthorizeIdentityUnlinkWithGoogle(
        @Path("identityId") identityId: Int,
        @Body request: GoogleCredentialRequest,
    ): IdentityReauthorizationGrant

    @POST("api/v1/auth/identities/{identityId}/unlink/reauthorization/apple")
    suspend fun startIdentityUnlinkWithApple(
        @Path("identityId") identityId: Int,
        @Body request: ProviderConnectRequest,
    ): ProviderAuthorizeUrl

    @PATCH("api/v1/auth/billing-contact")
    suspend fun updateBillingContact(
        @Body request: BillingContactUpdateRequest,
    ): AuthUser

    @GET("api/v1/workspaces")
    suspend fun workspaces(
        @Query("includeArchived") includeArchived: Boolean = true,
        @Query("cursor") cursor: String? = null,
        @Query("pageSize") pageSize: Int = 100,
    ): WorkspacePageWire

    @GET("api/v1/workspaces/{workspaceId}")
    suspend fun workspace(
        @Path("workspaceId") workspaceId: Int,
    ): Workspace

    @GET("api/v1/workspaces")
    suspend fun workspacesPage(
        @QueryMap query: Map<String, String>,
    ): WorkspacePageWire

    @POST("api/v1/workspaces/default")
    suspend fun ensureDefaultWorkspace(): Workspace

    @POST("api/v1/workspaces")
    suspend fun createWorkspace(
        @Body draft: WorkspaceDraft,
    ): Workspace

    @PATCH("api/v1/workspaces/{workspaceId}")
    suspend fun updateWorkspace(
        @Path("workspaceId") workspaceId: Int,
        @Body draft: WorkspaceDraft,
    ): Workspace

    @POST("api/v1/workspaces/{workspaceId}/archive")
    suspend fun archiveWorkspace(
        @Path("workspaceId") workspaceId: Int,
    ): Response<Unit>

    @POST("api/v1/workspaces/{workspaceId}/restore")
    suspend fun restoreWorkspace(
        @Path("workspaceId") workspaceId: Int,
    ): Workspace

    @GET("api/v1/workspaces/{workspaceId}/deletion-impact")
    suspend fun workspaceDeletionImpact(
        @Path("workspaceId") workspaceId: Int,
    ): WorkspaceDeletionImpact

    @DELETE("api/v1/workspaces/{workspaceId}")
    suspend fun deleteWorkspace(
        @Path("workspaceId") workspaceId: Int,
    ): Response<Unit>

    @POST("api/v1/workspaces/{workspaceId}/exports")
    suspend fun createWorkspaceExport(
        @Path("workspaceId") workspaceId: Int,
    ): WorkspaceExportJob

    @GET("api/v1/workspace-exports/{exportId}")
    suspend fun workspaceExport(
        @Path("exportId") exportId: String,
    ): WorkspaceExportJob

    @POST("api/v1/workspace-exports/{exportId}/download-link")
    suspend fun workspaceExportDownloadLink(
        @Path("exportId") exportId: String,
    ): WorkspaceExportDownloadLink

    @DELETE("api/v1/workspace-exports/{exportId}")
    suspend fun cancelWorkspaceExport(
        @Path("exportId") exportId: String,
    ): Response<Unit>

    @POST("api/v1/workspaces/{workspaceId}/boards")
    suspend fun createBoard(
        @Path("workspaceId") workspaceId: Int,
        @Body board: Board,
    ): Board

    @PATCH("api/v1/workspaces/{workspaceId}/boards/{boardId}")
    suspend fun updateBoard(
        @Path("workspaceId") workspaceId: Int,
        @Path("boardId") boardId: Int,
        @Body board: Board,
    ): Board

    @DELETE("api/v1/workspaces/{workspaceId}/boards/{boardId}")
    suspend fun deleteBoard(
        @Path("workspaceId") workspaceId: Int,
        @Path("boardId") boardId: Int,
    ): Response<Unit>

    @GET("api/v1/workspaces/{workspaceId}/boards/{boardId}/configured-columns")
    suspend fun columns(
        @Path("workspaceId") workspaceId: Int,
        @Path("boardId") boardId: Int,
        @Query("cursor") cursor: String? = null,
        @Query("pageSize") pageSize: Int = 100,
    ): CollectionPageWire<ColumnCatalogWire>

    @Suppress("LongParameterList") // Each typed parameter is a distinct collection query field.
    @GET("api/v1/workspaces/{workspaceId}/tasks")
    suspend fun taskCatalogPage(
        @Path("workspaceId") workspaceId: Int,
        @Query("boardId") boardId: Int? = null,
        @Query("includeArchived") includeArchived: Boolean = false,
        @Query("cursor") cursor: String? = null,
        @Query("pageSize") pageSize: Int = 100,
        @Query("includeMetadata") includeMetadata: Boolean = false,
    ): CollectionPageWire<TaskCatalogItemWire>

    @POST("api/v1/workspaces/{workspaceId}/tasks")
    suspend fun createTask(
        @Path("workspaceId") workspaceId: Int,
        @Body task: TaskDraft,
    ): KanbanTask

    @GET("api/v1/workspaces/{workspaceId}/tasks/{taskId}")
    suspend fun task(
        @Path("workspaceId") workspaceId: Int,
        @Path("taskId") taskId: Int,
    ): KanbanTask

    @PATCH("api/v1/workspaces/{workspaceId}/tasks/{taskId}")
    suspend fun updateTask(
        @Path("workspaceId") workspaceId: Int,
        @Path("taskId") taskId: Int,
        @Body task: TaskDraft,
    ): KanbanTask

    @POST("api/v1/workspaces/{workspaceId}/tasks/{taskId}/move")
    suspend fun moveTask(
        @Path("workspaceId") workspaceId: Int,
        @Path("taskId") taskId: Int,
        @Body request: MoveTaskRequest,
    ): MoveTaskResult

    @POST("api/v1/workspaces/{workspaceId}/tasks/{taskId}/move")
    suspend fun moveBoardTask(
        @Path("workspaceId") workspaceId: Int,
        @Path("taskId") taskId: Int,
        @Body request: BoardTaskMoveWire,
    ): MoveTaskResult

    @POST("api/v1/workspaces/{workspaceId}/tasks/{taskId}/archive")
    suspend fun archiveTask(
        @Path("workspaceId") workspaceId: Int,
        @Path("taskId") taskId: Int,
    ): Response<Unit>

    @DELETE("api/v1/workspaces/{workspaceId}/tasks/{taskId}")
    suspend fun deleteTask(
        @Path("workspaceId") workspaceId: Int,
        @Path("taskId") taskId: Int,
    ): Response<Unit>

    @POST("api/v1/workspaces/{workspaceId}/tasks/{taskId}/steps")
    suspend fun createStep(
        @Path("workspaceId") workspaceId: Int,
        @Path("taskId") taskId: Int,
        @Body step: StepDraft,
    ): TaskStep

    @POST("api/v1/workspaces/{workspaceId}/tasks/{taskId}/steps")
    suspend fun updateStep(
        @Path("workspaceId") workspaceId: Int,
        @Path("taskId") taskId: Int,
        @Body step: StepDraft,
    ): TaskStep

    @POST("api/v1/workspaces/{workspaceId}/tasks/{taskId}/steps/reorder")
    suspend fun reorderTaskSteps(
        @Path("workspaceId") workspaceId: Int,
        @Path("taskId") taskId: Int,
        @Body request: ReorderTaskStepsRequest,
    )

    @DELETE("api/v1/workspaces/{workspaceId}/tasks/{taskId}/steps/{stepId}")
    suspend fun deleteStep(
        @Path("workspaceId") workspaceId: Int,
        @Path("taskId") taskId: Int,
        @Path("stepId") stepId: Int,
    ): Response<Unit>

    @POST("api/v1/workspaces/{workspaceId}/tasks/{taskId}/activity")
    suspend fun addTaskActivity(
        @Path("workspaceId") workspaceId: Int,
        @Path("taskId") taskId: Int,
        @Body request: ActivityBodyRequest,
    ): TaskActivityEntry

    @PATCH("api/v1/workspaces/{workspaceId}/tasks/{taskId}/activity/{activityId}")
    suspend fun updateTaskActivity(
        @Path("workspaceId") workspaceId: Int,
        @Path("taskId") taskId: Int,
        @Path("activityId") activityId: Int,
        @Body request: ActivityBodyRequest,
    ): TaskActivityEntry

    @DELETE("api/v1/workspaces/{workspaceId}/tasks/{taskId}/activity/{activityId}")
    suspend fun deleteTaskActivity(
        @Path("workspaceId") workspaceId: Int,
        @Path("taskId") taskId: Int,
        @Path("activityId") activityId: Int,
    ): Response<Unit>

    @POST("api/v1/workspaces/{workspaceId}/tasks/{taskId}/attachments/uploads")
    suspend fun createAttachmentUpload(
        @Path("workspaceId") workspaceId: Int,
        @Path("taskId") taskId: Int,
        @Body request: CreateAttachmentUploadRequest,
    ): AttachmentUploadSessionWire

    @POST("api/v1/workspaces/{workspaceId}/tasks/{taskId}/attachments/{attachmentId}/complete")
    suspend fun completeAttachmentUpload(
        @Path("workspaceId") workspaceId: Int,
        @Path("taskId") taskId: Int,
        @Path("attachmentId") attachmentId: Int,
        @Body request: CompleteAttachmentUploadRequest,
    ): TaskAttachmentWire

    @POST("api/v1/workspaces/{workspaceId}/tasks/{taskId}/attachments/{attachmentId}/cancel")
    suspend fun cancelAttachmentUpload(
        @Path("workspaceId") workspaceId: Int,
        @Path("taskId") taskId: Int,
        @Path("attachmentId") attachmentId: Int,
    ): Response<Unit>

    @POST("api/v1/workspaces/{workspaceId}/tasks/{taskId}/attachments/{attachmentId}/download-link")
    suspend fun attachmentDownloadLink(
        @Path("workspaceId") workspaceId: Int,
        @Path("taskId") taskId: Int,
        @Path("attachmentId") attachmentId: Int,
    ): AttachmentDownloadLinkWire

    @DELETE("api/v1/workspaces/{workspaceId}/tasks/{taskId}/attachments/{attachmentId}")
    suspend fun deleteAttachment(
        @Path("workspaceId") workspaceId: Int,
        @Path("taskId") taskId: Int,
        @Path("attachmentId") attachmentId: Int,
    ): Response<Unit>

    @GET("api/v1/workspaces/{workspaceId}/tags")
    suspend fun tags(
        @Path("workspaceId") workspaceId: Int,
        @Query("cursor") cursor: String? = null,
        @Query("pageSize") pageSize: Int = 100,
    ): CollectionPageWire<TaskTag>

    @POST("api/v1/workspaces/{workspaceId}/tags/selection")
    suspend fun tagSelection(
        @Path("workspaceId") workspaceId: Int,
        @Body request: TagSelectionRequestWire,
    ): TagSelectionWire

    @GET("api/v1/workspaces/{workspaceId}/tags")
    @Suppress("LongParameterList") // Each typed parameter is a distinct collection query field.
    suspend fun tagCatalogPage(
        @Path("workspaceId") workspaceId: Int,
        @Query("q") query: String,
        @Query("cursor") cursor: String? = null,
        @Query("anchorTagId") anchorTagId: Int? = null,
        @Query("beforeTagId") beforeTagId: Int? = null,
        @Query("pageSize") pageSize: Int = 50,
    ): CollectionPageWire<TaskTag>

    @POST("api/v1/workspaces/{workspaceId}/tags")
    suspend fun createTag(
        @Path("workspaceId") workspaceId: Int,
        @Body tag: TaskTagWriteRequest,
    ): TaskTag

    @PATCH("api/v1/workspaces/{workspaceId}/tags/{tagId}")
    suspend fun updateTag(
        @Path("workspaceId") workspaceId: Int,
        @Path("tagId") tagId: Int,
        @Body tag: TaskTagWriteRequest,
    ): TaskTag

    @DELETE("api/v1/workspaces/{workspaceId}/tags/{tagId}")
    suspend fun deleteTag(
        @Path("workspaceId") workspaceId: Int,
        @Path("tagId") tagId: Int,
        @Query("removeFromTasks") removeFromTasks: Boolean = true,
    ): Response<Unit>

    @POST("api/v1/workspaces/{workspaceId}/lists")
    suspend fun createList(
        @Path("workspaceId") workspaceId: Int,
        @Body draft: TaskListDraft,
    ): TaskList

    @PATCH("api/v1/workspaces/{workspaceId}/lists/{listId}")
    suspend fun updateList(
        @Path("workspaceId") workspaceId: Int,
        @Path("listId") listId: Int,
        @Body draft: TaskListDraft,
    ): TaskList

    @DELETE("api/v1/workspaces/{workspaceId}/lists/{listId}")
    suspend fun deleteList(
        @Path("workspaceId") workspaceId: Int,
        @Path("listId") listId: Int,
    ): Response<Unit>

    @GET("api/v1/workspaces/{workspaceId}/lists/{listId}/items")
    suspend fun listItems(
        @Path("workspaceId") workspaceId: Int,
        @Path("listId") listId: Int,
        @Query("cursor") cursor: String? = null,
        @Query("pageSize") pageSize: Int = 100,
        @Query("includeCompleted") includeCompleted: Boolean = true,
    ): CollectionPageWire<TaskListItem>

    @POST("api/v1/workspaces/{workspaceId}/lists/{listId}/items")
    suspend fun createListItem(
        @Path("workspaceId") workspaceId: Int,
        @Path("listId") listId: Int,
        @Body draft: TaskListItemDraft,
    ): TaskListItem

    @POST("api/v1/workspaces/{workspaceId}/lists/{listId}/items/from-task")
    suspend fun copyTaskToList(
        @Path("workspaceId") workspaceId: Int,
        @Path("listId") listId: Int,
        @Body request: CopyTaskToListRequest,
    ): TaskListItem

    @PATCH("api/v1/workspaces/{workspaceId}/lists/{listId}/items/{itemId}")
    suspend fun updateListItem(
        @Path("workspaceId") workspaceId: Int,
        @Path("listId") listId: Int,
        @Path("itemId") itemId: Int,
        @Body draft: TaskListItemDraft,
    ): TaskListItem

    @POST("api/v1/workspaces/{workspaceId}/lists/{listId}/items/{itemId}/toggle")
    suspend fun toggleListItem(
        @Path("workspaceId") workspaceId: Int,
        @Path("listId") listId: Int,
        @Path("itemId") itemId: Int,
        @Body request: ToggleItemRequest,
    ): TaskListItem

    @POST("api/v1/workspaces/{workspaceId}/lists/{listId}/items/reorder")
    suspend fun reorderListItems(
        @Path("workspaceId") workspaceId: Int,
        @Path("listId") listId: Int,
        @Body request: ReorderItemsRequest,
    ): Response<Unit>

    @DELETE("api/v1/workspaces/{workspaceId}/lists/{listId}/items/{itemId}")
    suspend fun deleteListItem(
        @Path("workspaceId") workspaceId: Int,
        @Path("listId") listId: Int,
        @Path("itemId") itemId: Int,
    ): Response<Unit>

    @POST("api/v1/workspaces/{workspaceId}/lists/{listId}/items/{itemId}/convert-to-task")
    suspend fun convertListItem(
        @Path("workspaceId") workspaceId: Int,
        @Path("listId") listId: Int,
        @Path("itemId") itemId: Int,
        @Body request: ConvertListItemRequest,
    ): KanbanTask

    @GET("api/v1/workspaces/{workspaceId}/lists/{listId}/items/{itemId}/conversion-operations/{operationId}")
    suspend fun listConversionOperation(
        @Path("workspaceId") workspaceId: Int,
        @Path("listId") listId: Int,
        @Path("itemId") itemId: Int,
        @Path("operationId") operationId: String,
    ): ListConversionOperationWire

    @GET("api/v1/microsoft-todo/status")
    suspend fun microsoftTodoStatus(): MicrosoftTodoStatus

    @POST("api/v1/microsoft-todo/connect")
    suspend fun microsoftTodoConnect(
        @Body request: ProviderConnectRequest,
    ): ProviderAuthorizeUrl

    @DELETE("api/v1/microsoft-todo/connection")
    suspend fun microsoftTodoDisconnect(): MicrosoftTodoStatus

    @POST("api/v1/microsoft-todo/refresh")
    suspend fun microsoftTodoRefresh(): MicrosoftTodoSnapshot

    @PATCH("api/v1/microsoft-todo/tasks/{listId}/{taskId}/completion")
    suspend fun microsoftTodoCompletion(
        @Path("listId") listId: String,
        @Path("taskId") taskId: String,
        @Body request: MicrosoftTodoCompletionRequest,
    ): MicrosoftTodoTask

    @POST("api/v1/microsoft-todo/tasks/{listId}/{taskId}/import")
    suspend fun microsoftTodoImportOne(
        @Path("listId") listId: String,
        @Path("taskId") taskId: String,
        @Body options: MicrosoftTodoImportOptions,
    ): KanbanTask

    @POST("api/v1/microsoft-todo/import")
    suspend fun microsoftTodoImport(
        @Body request: MicrosoftTodoBulkImportRequest,
    ): MicrosoftTodoBulkImportResult

    @POST("api/v1/workspaces/{workspaceId}/ai/conversations")
    suspend fun createAiConversation(
        @Path("workspaceId") workspaceId: Int,
        @Body request: CreateAiConversationRequest,
    ): AiConversationDetail

    @GET("api/v1/workspaces/{workspaceId}/ai/conversations/{conversationId}")
    suspend fun aiConversation(
        @Path("workspaceId") workspaceId: Int,
        @Path("conversationId") conversationId: Long,
    ): AiConversationDetail

    @GET("api/v1/workspaces/{workspaceId}/ai/conversations/{conversationId}/summary")
    suspend fun aiConversationSummary(
        @Path("workspaceId") workspaceId: Int,
        @Path("conversationId") conversationId: Long,
    ): AiConversationSummary

    @GET("api/v1/workspaces/{workspaceId}/ai/conversations/{conversationId}/messages")
    @Suppress("LongParameterList") // Each typed parameter is a distinct canonical collection query field.
    suspend fun aiMessagesPage(
        @Path("workspaceId") workspaceId: Int,
        @Path("conversationId") conversationId: Long,
        @Query("cursor") cursor: String?,
        @Query("pageSize") pageSize: Int = 50,
        @Query("anchorMessageId") anchorMessageId: Long? = null,
        @Query("beforeMessageId") beforeMessageId: Long? = null,
    ): CollectionPageWire<AiConversationMessage>

    @GET("api/v1/workspaces/{workspaceId}/ai/conversations/{conversationId}/pending-actions")
    @Suppress("LongParameterList") // Each typed parameter is a distinct canonical action filter or paging field.
    suspend fun aiPendingActionsPage(
        @Path("workspaceId") workspaceId: Int,
        @Path("conversationId") conversationId: Long,
        @Query("pageSize") pageSize: Int = 50,
        @Query("status") status: String = "recoverable",
        @Query("autoAppliedOnly") autoAppliedOnly: Boolean = true,
        @Query("cursor") cursor: String? = null,
    ): CollectionPageWire<AiConversationAction>

    @GET("api/v1/workspaces/{workspaceId}/ai/workspace-context")
    suspend fun aiWorkspaceContext(
        @Path("workspaceId") workspaceId: Int,
        @Query("boardId") boardId: Int?,
        @Query("profile") profile: String = "android-v1",
    ): AiWorkspaceContextWire

    @GET("api/v1/workspaces/{workspaceId}/ai/conversations/{conversationId}/context")
    suspend fun aiQuoteContext(
        @Path("workspaceId") workspaceId: Int,
        @Path("conversationId") conversationId: Long,
    ): AiQuoteContextWire

    @POST("api/v1/workspaces/{workspaceId}/ai/conversations/{conversationId}/messages")
    suspend fun sendAiMessage(
        @Path("workspaceId") workspaceId: Int,
        @Path("conversationId") conversationId: Long,
        @Body request: SendAiConversationMessageRequest,
    ): SendAiMessageResult

    @POST("api/v1/workspaces/{workspaceId}/ai/conversations/{conversationId}/messages/send")
    suspend fun sendAiExchange(
        @Path("workspaceId") workspaceId: Int,
        @Path("conversationId") conversationId: Long,
        @Body request: SendAiConversationMessageRequest,
    ): AiExchangeResultWire

    @GET("api/v1/workspaces/{workspaceId}/ai/conversations/{conversationId}/messages/status")
    suspend fun aiExchangeStatus(
        @Path("workspaceId") workspaceId: Int,
        @Path("conversationId") conversationId: Long,
        @Query("clientMessageId") clientMessageId: String,
    ): AiExchangeStatusWire

    @POST("api/v1/billing/usage/ai-chat/quote")
    suspend fun quoteAiUsage(
        @Body request: AiUsageQuoteWireRequest,
    ): AiUsageQuote

    @POST("api/v1/workspaces/{workspaceId}/ai/conversations/{conversationId}/actions/{actionId}/execute")
    suspend fun executeAiAction(
        @Path("workspaceId") workspaceId: Int,
        @Path("conversationId") conversationId: Long,
        @Path("actionId") actionId: Long,
    ): ExecuteAiConversationActionResponse

    @DELETE("api/v1/workspaces/{workspaceId}/ai/conversations/{conversationId}")
    suspend fun deleteAiConversation(
        @Path("workspaceId") workspaceId: Int,
        @Path("conversationId") conversationId: Long,
    ): Response<Unit>

    @DELETE("api/v1/ai/conversations")
    suspend fun deleteAllAiConversations(): Response<Unit>

    @GET("api/v1/billing/startup-access")
    suspend fun startupAccess(
        @Query("refresh") refresh: Boolean,
    ): StartupAccessWire

    @GET("api/v1/billing/overview")
    suspend fun billingOverview(
        @Query("refresh") refresh: Boolean = false,
    ): BillingOverview

    @POST("api/v1/billing/portal")
    suspend fun billingPortal(
        @Body request: BillingPortalRequest,
    ): BillingPortalResponse

    @GET("api/v1/billing/google-play/catalog")
    suspend fun googlePlayCatalog(): GooglePlayCatalogWire

    @POST("api/v1/billing/google-play/purchase-context")
    suspend fun googlePlayPurchaseContext(): GooglePlayPurchaseContext

    @POST("api/v1/billing/google-play/purchases/verify")
    suspend fun verifyGooglePlayPurchase(
        @Body request: GooglePlayPurchaseVerifyRequest,
    ): GooglePlayPurchaseVerifyResponseWire

    @GET("api/v1/account/deletion")
    suspend fun accountDeletionSummary(): AccountDeletionSummary

    @POST("api/v1/account/deletion")
    suspend fun deleteAccount(
        @Body request: AccountDeletionRequest,
        @retrofit2.http.Header("Authorization") initiatingAuthorization: String? = null,
    ): AccountDeletionResult

    @GET("api/v1/announcements/active")
    suspend fun announcements(): List<AppAnnouncement>

    @POST("api/v1/announcements/{id}/dismiss")
    suspend fun dismissAnnouncement(
        @Path("id") id: Long,
    ): Response<Unit>

    @POST("api/v1/feedback")
    suspend fun submitFeedback(
        @Body request: FeedbackDraft,
    ): UserFeedback

    @GET("api/v1/feedback/config")
    suspend fun feedbackConfig(): FeedbackScreenshotConfigWire

    @POST("api/v1/feedback/submissions")
    suspend fun createFeedbackSubmission(
        @Body request: CreateFeedbackSubmissionRequest,
    ): FeedbackSubmissionWire

    @POST("api/v1/feedback/{id}/complete")
    suspend fun completeFeedbackSubmission(
        @Path("id") id: Long,
    ): UserFeedback

    @POST("api/v1/feedback/{id}/cancel")
    suspend fun cancelFeedbackSubmission(
        @Path("id") id: Long,
    ): Response<Unit>

    @GET("api/v1/notifications/push/config")
    suspend fun pushConfig(): NotificationPushConfigWire

    @POST("api/v1/notifications/push/endpoints")
    suspend fun registerPushEndpoint(
        @Body request: RegisterPushEndpointRequest,
    ): NotificationPushEndpointWire

    @POST("api/v1/notifications/push/endpoints/unregister")
    suspend fun unregisterPushEndpoint(
        @Body request: UnregisterPushEndpointRequest,
    ): Response<Unit>

    @GET("api/v1/notifications/preferences")
    suspend fun notificationPreferences(): NotificationPreferencesWire

    @PATCH("api/v1/notifications/preferences")
    suspend fun updateNotificationPreferences(
        @Body request: UpdateNotificationPreferencesRequest,
    ): NotificationPreferencesWire
}

@kotlinx.serialization.Serializable
data class ProviderAuthorizeUrl(
    val authorizeUrl: String,
)

@kotlinx.serialization.Serializable
data class MicrosoftTodoBulkImportResult(
    val succeeded: Int,
    val failed: Int,
    val messages: List<String> = emptyList(),
)

@kotlinx.serialization.Serializable
data class CopyTaskToListRequest(
    val taskId: Int,
)

package com.johnsontech.kanbantasker.core.domain

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.common.map
import com.johnsontech.kanbantasker.core.model.AccessState
import com.johnsontech.kanbantasker.core.model.AccountDeletionResult
import com.johnsontech.kanbantasker.core.model.AccountDeletionSummary
import com.johnsontech.kanbantasker.core.model.AgendaQuery
import com.johnsontech.kanbantasker.core.model.AiAvailability
import com.johnsontech.kanbantasker.core.model.AiChatContextMessage
import com.johnsontech.kanbantasker.core.model.AiConversationAction
import com.johnsontech.kanbantasker.core.model.AiConversationDetail
import com.johnsontech.kanbantasker.core.model.AiConversationPageQuery
import com.johnsontech.kanbantasker.core.model.AiConversationSummary
import com.johnsontech.kanbantasker.core.model.AiExchangeRecovery
import com.johnsontech.kanbantasker.core.model.AiHistoryPage
import com.johnsontech.kanbantasker.core.model.AiMessagePageQuery
import com.johnsontech.kanbantasker.core.model.AiMessageSendRequest
import com.johnsontech.kanbantasker.core.model.AiUsageQuote
import com.johnsontech.kanbantasker.core.model.AiUsageQuoteRequest
import com.johnsontech.kanbantasker.core.model.AiWorkspaceContext
import com.johnsontech.kanbantasker.core.model.AppAnnouncement
import com.johnsontech.kanbantasker.core.model.AttachmentTransfer
import com.johnsontech.kanbantasker.core.model.AuthSession
import com.johnsontech.kanbantasker.core.model.AuthUser
import com.johnsontech.kanbantasker.core.model.BillingOverview
import com.johnsontech.kanbantasker.core.model.Board
import com.johnsontech.kanbantasker.core.model.BoardSnapshot
import com.johnsontech.kanbantasker.core.model.CalendarAgenda
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.CollectionPage
import com.johnsontech.kanbantasker.core.model.DownloadedAttachment
import com.johnsontech.kanbantasker.core.model.FeedbackDraft
import com.johnsontech.kanbantasker.core.model.FeedbackScreenshotConfig
import com.johnsontech.kanbantasker.core.model.FeedbackScreenshotSelection
import com.johnsontech.kanbantasker.core.model.FeedbackUploadProgress
import com.johnsontech.kanbantasker.core.model.GoogleAuthChallenge
import com.johnsontech.kanbantasker.core.model.GooglePlayCatalog
import com.johnsontech.kanbantasker.core.model.GooglePlayPurchaseContext
import com.johnsontech.kanbantasker.core.model.GooglePlayPurchaseResult
import com.johnsontech.kanbantasker.core.model.IdentityLinkOutcome
import com.johnsontech.kanbantasker.core.model.IdentityReauthorizationGrant
import com.johnsontech.kanbantasker.core.model.KanbanTask
import com.johnsontech.kanbantasker.core.model.LocalContentSelection
import com.johnsontech.kanbantasker.core.model.MicrosoftTodoImportOptions
import com.johnsontech.kanbantasker.core.model.MicrosoftTodoSnapshot
import com.johnsontech.kanbantasker.core.model.MicrosoftTodoStatus
import com.johnsontech.kanbantasker.core.model.MicrosoftTodoTask
import com.johnsontech.kanbantasker.core.model.MoveTaskRequest
import com.johnsontech.kanbantasker.core.model.MoveTaskResult
import com.johnsontech.kanbantasker.core.model.MyPlateAgenda
import com.johnsontech.kanbantasker.core.model.NotificationPreferences
import com.johnsontech.kanbantasker.core.model.PlayProductType
import com.johnsontech.kanbantasker.core.model.PushConfig
import com.johnsontech.kanbantasker.core.model.PushEndpoint
import com.johnsontech.kanbantasker.core.model.ScheduleAgenda
import com.johnsontech.kanbantasker.core.model.SendAiMessageResult
import com.johnsontech.kanbantasker.core.model.SessionState
import com.johnsontech.kanbantasker.core.model.TaskActivityEntry
import com.johnsontech.kanbantasker.core.model.TaskAttachmentPage
import com.johnsontech.kanbantasker.core.model.TaskAttachmentPageQuery
import com.johnsontech.kanbantasker.core.model.TaskDraft
import com.johnsontech.kanbantasker.core.model.TaskList
import com.johnsontech.kanbantasker.core.model.TaskListDraft
import com.johnsontech.kanbantasker.core.model.TaskListItem
import com.johnsontech.kanbantasker.core.model.TaskListItemDraft
import com.johnsontech.kanbantasker.core.model.TaskStep
import com.johnsontech.kanbantasker.core.model.TaskTag
import com.johnsontech.kanbantasker.core.model.TaskTagDraft
import com.johnsontech.kanbantasker.core.model.TodayAgenda
import com.johnsontech.kanbantasker.core.model.UserFeedback
import com.johnsontech.kanbantasker.core.model.UserIdentity
import com.johnsontech.kanbantasker.core.model.Workspace
import com.johnsontech.kanbantasker.core.model.WorkspaceDeletionImpact
import com.johnsontech.kanbantasker.core.model.WorkspaceDraft
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

interface SessionRepository {
    val state: StateFlow<SessionState>
    val generation: Long get() = 0
    val retiringGeneration: Long? get() = null

    // Stop new work for this session while authenticated push cleanup still needs its credential.
    fun beginSignOut(expectedGeneration: Long): Boolean = generation == expectedGeneration

    suspend fun restore(expectedGeneration: Long = generation)

    suspend fun exchangeMicrosoftToken(
        providerAccessToken: String,
        deviceName: String,
    ): Outcome<AuthUser>

    suspend fun googleLoginChallenge(): Outcome<GoogleAuthChallenge>

    suspend fun exchangeGoogleCredential(
        challengeHandle: String,
        idToken: String,
        deviceName: String,
    ): Outcome<AuthUser>

    suspend fun exchangeBrowserCode(
        code: String,
        deviceName: String,
    ): Outcome<AuthUser>

    suspend fun refresh(expectedGeneration: Long = generation): Outcome<AuthUser>

    suspend fun replaceSession(session: AuthSession): Outcome<AuthUser>

    suspend fun logout(expectedGeneration: Long = generation)

    fun currentAccessToken(): String?
}

interface AccessRepository {
    val state: StateFlow<AccessState>
    val generation: Long get() = 0

    /** Fresh workspace admission only. Consumers of plan details must use refresh(). */
    suspend fun refreshWorkspaceAccess(): Outcome<Unit> = refresh().map { Unit }

    suspend fun refresh(): Outcome<BillingOverview>

    /** Reject a stale initiating session before dispatching its access request. */
    suspend fun refreshForSession(
        accountId: Int,
        sessionGeneration: Long,
    ): Outcome<BillingOverview>

    fun lock(reason: String)

    fun clear()
}

interface WorkspaceRepository : WorkspaceExportRepository {
    /** Selected session-gated context only; discover all workspaces through WorkspaceCatalogRepository. */
    val workspaces: Flow<List<Workspace>>
    val selectedWorkspaceId: StateFlow<Int?>

    /** Refresh exact selected context (or server-ordered first active choice), not a complete catalog. */
    suspend fun refresh(): Outcome<List<Workspace>>

    suspend fun select(workspaceId: Int): Outcome<Unit>

    suspend fun create(draft: WorkspaceDraft): Outcome<Workspace>

    /** Startup intent must retain its original authority through actual request dispatch. */
    suspend fun selectOwned(
        owner: CollectionOwner,
        workspaceId: Int,
    ): Outcome<Unit> = Outcome.Failure(AppError.Authentication("Owner-pinned workspace selection is unavailable."))

    suspend fun ensureDefaultWorkspace(owner: CollectionOwner? = null): Outcome<Workspace> =
        Outcome.Failure(AppError.Authentication("Owner-pinned workspace creation is unavailable."))

    suspend fun update(
        workspaceId: Int,
        draft: WorkspaceDraft,
    ): Outcome<Workspace>

    suspend fun archive(workspaceId: Int): Outcome<Unit>

    suspend fun restore(workspaceId: Int): Outcome<Workspace>

    suspend fun deletionImpact(workspaceId: Int): Outcome<WorkspaceDeletionImpact>

    suspend fun deletePermanently(
        workspaceId: Int,
        confirmation: String,
    ): Outcome<Unit>
}

interface BoardReadRepository {
    fun boards(workspaceId: Int): Flow<List<Board>>

    fun snapshot(
        workspaceId: Int,
        boardId: Int,
    ): Flow<BoardSnapshot?>

    suspend fun refresh(workspaceId: Int): Outcome<List<Board>>

    suspend fun refreshBoard(
        workspaceId: Int,
        boardId: Int,
    ): Outcome<BoardSnapshot>

    suspend fun task(
        workspaceId: Int,
        taskId: Int,
    ): Outcome<KanbanTask>
}

interface BoardStructureRepository {
    suspend fun createBoard(
        workspaceId: Int,
        name: String,
        description: String?,
    ): Outcome<Board>

    suspend fun updateBoard(
        workspaceId: Int,
        board: Board,
    ): Outcome<Board>

    suspend fun archiveBoard(
        workspaceId: Int,
        boardId: Int,
    ): Outcome<Unit>
}

interface BoardTaskRepository {
    suspend fun saveOwnedTask(
        workspaceId: Int,
        draft: TaskDraft,
        expectedOwner: CollectionOwner,
        isAdmitted: () -> Boolean,
    ): Outcome<KanbanTask> = Outcome.Failure(AppError.FeatureDenied("Owned task saving is unavailable."))

    suspend fun saveTask(
        workspaceId: Int,
        draft: TaskDraft,
    ): Outcome<KanbanTask>

    suspend fun moveTask(
        workspaceId: Int,
        taskId: Int,
        request: MoveTaskRequest,
    ): Outcome<MoveTaskResult>

    suspend fun archiveTask(
        workspaceId: Int,
        taskId: Int,
    ): Outcome<Unit>

    suspend fun deleteTask(
        workspaceId: Int,
        taskId: Int,
    ): Outcome<Unit>

    suspend fun copyTaskToList(
        workspaceId: Int,
        listId: Int,
        taskId: Int,
    ): Outcome<TaskListItem>

    suspend fun saveStep(
        workspaceId: Int,
        taskId: Int,
        step: TaskStep,
    ): Outcome<TaskStep>

    suspend fun deleteStep(
        workspaceId: Int,
        taskId: Int,
        stepId: Int,
    ): Outcome<Unit>

    suspend fun addActivity(
        workspaceId: Int,
        taskId: Int,
        body: String,
    ): Outcome<TaskActivityEntry>

    suspend fun updateActivity(
        workspaceId: Int,
        taskId: Int,
        activityId: Int,
        body: String,
    ): Outcome<TaskActivityEntry>

    suspend fun deleteActivity(
        workspaceId: Int,
        taskId: Int,
        activityId: Int,
    ): Outcome<Unit>

    suspend fun attachmentPage(
        owner: CollectionOwner,
        query: TaskAttachmentPageQuery,
    ): Outcome<TaskAttachmentPage>
}

interface BoardRepository :
    BoardReadRepository,
    BoardStructureRepository,
    BoardTaskRepository

interface AttachmentTransferRepository {
    val transfers: StateFlow<List<AttachmentTransfer>>

    suspend fun stageAndSchedule(
        workspaceId: Int,
        taskId: Int,
        source: LocalContentSelection,
    ): Outcome<String>

    suspend fun retry(clientUploadId: String): Outcome<Unit>

    suspend fun cancel(clientUploadId: String): Outcome<Unit>

    suspend fun delete(
        workspaceId: Int,
        taskId: Int,
        attachmentId: Int,
    ): Outcome<Unit>

    suspend fun download(
        workspaceId: Int,
        taskId: Int,
        attachmentId: Int,
    ): Outcome<DownloadedAttachment>
}

interface AttachmentWorkScheduler {
    suspend fun enqueue(clientUploadId: String)

    suspend fun cancel(clientUploadId: String)
}

interface TagRepository {
    suspend fun tags(workspaceId: Int): Outcome<List<TaskTag>>

    suspend fun save(
        workspaceId: Int,
        draft: TaskTagDraft,
    ): Outcome<TaskTag>

    suspend fun delete(
        workspaceId: Int,
        tagId: Int,
        removeFromTasks: Boolean = true,
    ): Outcome<Unit>
}

interface ListsRepository {
    fun lists(workspaceId: Int): Flow<List<TaskList>>

    suspend fun refresh(workspaceId: Int): Outcome<List<TaskList>>

    suspend fun saveList(
        workspaceId: Int,
        draft: TaskListDraft,
    ): Outcome<TaskList>

    suspend fun archiveList(
        workspaceId: Int,
        listId: Int,
    ): Outcome<Unit>

    suspend fun saveItem(
        workspaceId: Int,
        draft: TaskListItemDraft,
    ): Outcome<TaskListItem>

    suspend fun toggleItem(
        workspaceId: Int,
        listId: Int,
        itemId: Int,
    ): Outcome<TaskListItem>

    suspend fun reorderItems(
        workspaceId: Int,
        listId: Int,
        orderedIds: List<Int>,
    ): Outcome<List<TaskListItem>>

    suspend fun archiveItem(
        workspaceId: Int,
        listId: Int,
        itemId: Int,
    ): Outcome<Unit>

    suspend fun convertToTask(
        workspaceId: Int,
        listId: Int,
        itemId: Int,
        boardId: Int,
        columnName: String?,
    ): Outcome<KanbanTask>
}

interface AgendaRepository {
    suspend fun today(query: AgendaQuery): Outcome<TodayAgenda>

    suspend fun myPlate(query: AgendaQuery): Outcome<MyPlateAgenda>

    suspend fun calendar(query: AgendaQuery): Outcome<CalendarAgenda>

    suspend fun schedule(query: AgendaQuery): Outcome<ScheduleAgenda>
}

interface MicrosoftTodoRepository {
    val status: StateFlow<MicrosoftTodoStatus?>

    suspend fun refreshStatus(): Outcome<MicrosoftTodoStatus>

    suspend fun authorizationUrl(returnUrl: String): Outcome<String>

    suspend fun disconnect(): Outcome<Unit>

    suspend fun refresh(): Outcome<MicrosoftTodoSnapshot>

    suspend fun setCompletion(
        listId: String,
        taskId: String,
        completed: Boolean,
    ): Outcome<MicrosoftTodoTask>

    suspend fun importOne(
        listId: String,
        taskId: String,
        options: MicrosoftTodoImportOptions,
    ): Outcome<KanbanTask>

    suspend fun import(
        tasks: List<Pair<String, String>>,
        options: MicrosoftTodoImportOptions,
    ): Outcome<Int>
}

interface AiCollectionReadRepository {
    suspend fun conversationWindow(
        workspaceId: Int,
        query: AiConversationPageQuery,
        owner: CollectionOwner?,
    ): Outcome<CollectionPage<AiConversationSummary>> =
        if (query.anchorConversationId == null && query.beforeConversationId == null) {
            page(workspaceId, query.cursor)
        } else {
            Outcome.Failure(AppError.Validation("Reversible conversation history is unavailable."))
        }

    suspend fun messageWindow(
        workspaceId: Int,
        conversationId: Long,
        query: AiMessagePageQuery,
        owner: CollectionOwner?,
    ): Outcome<AiHistoryPage> =
        if (query.anchorMessageId == null && query.beforeMessageId == null) {
            historyPage(workspaceId, conversationId, query.cursor)
        } else {
            Outcome.Failure(AppError.Validation("Reversible message history is unavailable."))
        }

    suspend fun pendingActionsPage(
        workspaceId: Int,
        conversationId: Long,
        owner: CollectionOwner?,
        cursor: String? = null,
    ): Outcome<CollectionPage<AiConversationAction>> =
        Outcome.Failure(AppError.Validation("Bounded pending-action recovery is unavailable."))

    suspend fun historyPage(
        workspaceId: Int,
        conversationId: Long,
        cursor: String?,
    ): Outcome<AiHistoryPage>

    suspend fun quoteHistory(
        workspaceId: Int,
        conversationId: Long,
    ): Outcome<List<AiChatContextMessage>>

    suspend fun page(
        workspaceId: Int,
        cursor: String?,
    ): Outcome<CollectionPage<AiConversationSummary>>
}

interface AiRepository : AiCollectionReadRepository {
    suspend fun availability(): AiAvailability

    suspend fun recoverExchange(
        workspaceId: Int,
        conversationId: Long,
        clientMessageId: String,
    ): Outcome<AiExchangeRecovery?>

    val collectionOwner: Flow<CollectionOwner?>

    fun conversations(workspaceId: Int): Flow<List<AiConversationSummary>>

    suspend fun refresh(workspaceId: Int): Outcome<List<AiConversationSummary>>

    suspend fun create(
        workspaceId: Int,
        boardId: Int?,
        title: String?,
    ): Outcome<AiConversationDetail>

    suspend fun load(
        workspaceId: Int,
        conversationId: Long,
    ): Outcome<AiConversationDetail>

    suspend fun send(request: AiMessageSendRequest): Outcome<SendAiMessageResult>

    suspend fun quote(request: AiUsageQuoteRequest): Outcome<AiUsageQuote>

    suspend fun executeAction(
        workspaceId: Int,
        conversationId: Long,
        actionId: Long,
    ): Outcome<AiConversationAction>

    suspend fun delete(
        workspaceId: Int,
        conversationId: Long,
    ): Outcome<Unit>

    suspend fun deleteAll(): Outcome<Unit>
}

interface AiWorkspaceContextRepository {
    suspend fun boardOptions(workspaceId: Int): Outcome<List<Board>>

    suspend fun load(
        workspaceId: Int,
        boardId: Int?,
    ): Outcome<AiWorkspaceContext>

    suspend fun refreshAfterMutation(
        workspaceId: Int,
        boardId: Int?,
    ): Outcome<Unit>
}

interface BillingRepository {
    val overview: StateFlow<BillingOverview?>

    suspend fun refresh(): Outcome<BillingOverview>

    suspend fun playCatalog(): Outcome<GooglePlayCatalog>

    suspend fun purchaseContext(): Outcome<GooglePlayPurchaseContext>

    suspend fun verifyPurchase(
        token: String,
        productId: String,
        type: PlayProductType,
    ): Outcome<GooglePlayPurchaseResult>

    suspend fun managementUrl(returnUrl: String): Outcome<String?>
}

@Suppress("TooManyFunctions") // Account lifecycle remains one cohesive domain port; provider SDKs stay outside it.
interface AccountRepository {
    suspend fun currentUser(): Outcome<AuthUser>

    suspend fun identities(): Outcome<List<UserIdentity>>

    suspend fun linkMicrosoft(accessToken: String): Outcome<IdentityLinkOutcome>

    suspend fun googleLinkChallenge(): Outcome<GoogleAuthChallenge>

    suspend fun linkGoogle(
        challengeHandle: String,
        idToken: String,
    ): Outcome<IdentityLinkOutcome>

    suspend fun appleLinkUrl(returnUrl: String): Outcome<String>

    suspend fun appleDeletionReauthorizationUrl(returnUrl: String): Outcome<String>

    suspend fun reauthorizeIdentityUnlinkWithMicrosoft(
        identityId: Int,
        accessToken: String,
    ): Outcome<IdentityReauthorizationGrant>

    suspend fun googleIdentityUnlinkReauthorizationChallenge(identityId: Int): Outcome<GoogleAuthChallenge>

    suspend fun reauthorizeIdentityUnlinkWithGoogle(
        identityId: Int,
        challengeHandle: String,
        idToken: String,
    ): Outcome<IdentityReauthorizationGrant>

    suspend fun appleIdentityUnlinkReauthorizationUrl(
        identityId: Int,
        returnUrl: String,
    ): Outcome<String>

    suspend fun unlinkIdentity(
        identityId: Int,
        reauthorizationGrant: String,
    ): Outcome<AuthSession>

    suspend fun updateBillingContact(email: String): Outcome<AuthUser>

    suspend fun deletionSummary(): Outcome<AccountDeletionSummary>

    suspend fun deleteAccount(
        confirmation: String,
        appleReauthorizationGrant: String?,
    ): Outcome<AccountDeletionResult>

    suspend fun announcements(): Outcome<List<AppAnnouncement>>

    suspend fun dismissAnnouncement(id: Long): Outcome<Unit>

    suspend fun feedbackConfig(): Outcome<FeedbackScreenshotConfig>

    suspend fun submitFeedback(
        draft: FeedbackDraft,
        screenshots: List<FeedbackScreenshotSelection> = emptyList(),
        onUploadProgress: (FeedbackUploadProgress) -> Unit = {},
    ): Outcome<UserFeedback>
}

interface NotificationsRepository {
    suspend fun config(): Outcome<PushConfig>

    suspend fun registerFcm(
        token: String,
        deviceId: String,
        deviceName: String,
        expectedOwner: CollectionOwner,
    ): Outcome<PushEndpoint>

    suspend fun unregisterFcm(
        deviceId: String,
        expectedOwner: CollectionOwner,
    ): Outcome<Unit>

    suspend fun preferences(): Outcome<NotificationPreferences>

    suspend fun updatePreferences(preferences: NotificationPreferences): Outcome<NotificationPreferences>
}

interface AccountDataCleaner {
    suspend fun clear(accountId: Int)

    suspend fun clearEnvironment()
}

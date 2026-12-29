package com.johnsontech.kanbantasker.feature.ai

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.GenerationGuard
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.AiRepository
import com.johnsontech.kanbantasker.core.domain.AiWorkspaceContextRepository
import com.johnsontech.kanbantasker.core.domain.BillingRepository
import com.johnsontech.kanbantasker.core.domain.BoardCatalogRepository
import com.johnsontech.kanbantasker.core.domain.BoardReadRepository
import com.johnsontech.kanbantasker.core.domain.WorkspaceCatalogRepository
import com.johnsontech.kanbantasker.core.domain.WorkspaceRepository
import com.johnsontech.kanbantasker.core.model.AiAvailability
import com.johnsontech.kanbantasker.core.model.AiChatContextMessage
import com.johnsontech.kanbantasker.core.model.AiConversationAction
import com.johnsontech.kanbantasker.core.model.AiConversationDetail
import com.johnsontech.kanbantasker.core.model.AiConversationMessage
import com.johnsontech.kanbantasker.core.model.AiMessageSendRequest
import com.johnsontech.kanbantasker.core.model.AiUsageQuote
import com.johnsontech.kanbantasker.core.model.AiUsageQuoteRequest
import com.johnsontech.kanbantasker.core.model.AiWorkspaceContext
import com.johnsontech.kanbantasker.core.model.BillingOverview
import com.johnsontech.kanbantasker.core.model.Board
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.KoraResponseReport
import com.johnsontech.kanbantasker.core.model.SendAiMessageResult
import com.johnsontech.kanbantasker.core.ui.WorkspaceChoicePaging
import com.johnsontech.kanbantasker.core.ui.WorkspaceChoiceState
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonPrimitive
import java.util.UUID
import javax.inject.Inject

enum class KoraDeleteTarget {
    CURRENT,
}

sealed interface KoraUiEffect {
    data class ReportResponse(
        val report: KoraResponseReport,
    ) : KoraUiEffect

    data class CopyText(
        val text: String,
    ) : KoraUiEffect

    data class OpenUri(
        val uri: String,
    ) : KoraUiEffect

    data class OpenTask(
        val workspaceId: Int,
        val taskId: Int,
        val boardId: Int,
    ) : KoraUiEffect

    data class ConversationReady(
        val conversationId: Long,
    ) : KoraUiEffect
}

enum class KoraOutgoingStatus {
    SENDING,
    FAILED,
    NEEDS_REVIEW,
}

data class KoraOutgoingMessage(
    val clientMessageId: String,
    val content: String,
    val conversationId: Long? = null,
    val isNewConversation: Boolean = conversationId == null,
    val status: KoraOutgoingStatus = KoraOutgoingStatus.SENDING,
)

data class KoraUiState(
    val workspaceId: Int? = null,
    val workspaceName: String? = null,
    val workspaces: List<KoraWorkspaceSummary> = emptyList(),
    val workspaceChoices: WorkspaceChoiceState? = null,
    val workspaceSelectionAllowed: Boolean = false,
    val workspaceSelectorVisible: Boolean = false,
    val workspaceSelectionInProgress: Boolean = false,
    val boards: List<Board> = emptyList(),
    val boardChoices: KoraBoardChoiceState? = null,
    val selectedBoardId: Int? = null,
    val contextAvailable: Boolean = false,
    val current: AiConversationDetail? = null,
    val messageCursor: String? = null,
    val messageLoading: Boolean = false,
    val messageRefreshRequired: Boolean = false,
    val messageHasNewer: Boolean = false,
    val messageTotalCount: Int? = null,
    val messagePublication: Long = 0,
    val messageViewport: KoraHistoryViewport? = null,
    val acknowledgedMessages: List<AiConversationMessage> = emptyList(),
    val messageScrollToNewest: Long = 0,
    val messageReaderGeneration: Long = 0,
    val pendingActions: List<AiConversationAction> = emptyList(),
    val pendingActionCount: Int? = null,
    val pendingActionCursor: String? = null,
    val pendingOutgoing: KoraOutgoingMessage? = null,
    val loading: Boolean = true,
    val sending: Boolean = false,
    val quotePurpose: KoraQuotePurpose? = null,
    val applyingActions: Boolean = false,
    val creditsRemaining: Int? = null,
    val pendingReservedCredits: Int = 0,
    val creditRefreshStale: Boolean = false,
    val aiEnabled: Boolean = false,
    val unmetered: Boolean = false,
    val regionalAvailability: AiAvailability? = null,
    val draft: String = "",
    val quotedText: String? = null,
    val usageQuote: AiUsageQuote? = null,
    val quoteKey: String? = null,
    val pendingDelete: KoraDeleteTarget? = null,
    val deleting: Boolean = false,
    val retryAvailable: Boolean = false,
    val error: AppError? = null,
    val openingTask: Boolean = false,
) {
    val boardContextLocked: Boolean get() = current != null
    val quoting: Boolean get() = quotePurpose != null
    val busy: Boolean get() =
        sending ||
            quoting ||
            applyingActions ||
            deleting ||
            workspaceSelectionInProgress ||
            boardChoices?.selecting == true
    val canSelectWorkspace: Boolean
        get() = workspaceSelectionAllowed && current == null && pendingOutgoing == null && !busy
    val selectedWorkspace: KoraWorkspaceSummary?
        get() = workspaces.firstOrNull { it.id == workspaceId }
    val displayedCredits: Int?
        get() = creditsRemaining?.let { (it - pendingReservedCredits).coerceAtLeast(0) }
}

private fun KoraUiState.withAccess(overview: BillingOverview): KoraUiState {
    // The unmetered API issues explicit feature flags and never sends a credit balance.
    val features = overview.entitlements?.features
    val allowed =
        if (overview.unmetered) {
            features?.get("workspace_access") == JsonPrimitive(true) && features["ai_assistant"] == JsonPrimitive(true)
        } else {
            overview.consistentBilling && overview.aiCredits?.aiEnabled == true
        }
    return copy(
        unmetered = overview.unmetered,
        aiEnabled = allowed,
        creditsRemaining = if (overview.unmetered) null else overview.aiCredits?.totalRemaining,
        creditRefreshStale = false,
    )
}

private data class PendingSend(
    val workspaceId: Int,
    val content: String,
    val boardId: Int?,
    val clientMessageId: String,
    val contextMessage: AiChatContextMessage,
    val conversation: AiConversationDetail?,
    val isNewConversation: Boolean,
)

private data class DraftIdentity(
    val workspaceId: Int,
    val conversationId: Long?,
    val boardId: Int?,
    val content: String,
)

private data class RestoredRetryState(
    val state: KoraUiState,
    val workspaceId: Int,
    val outgoing: KoraOutgoingMessage,
)

private data class QuoteOperationContext(
    val identity: DraftIdentity,
    val workspaceToken: Long,
    val operationToken: Long,
    val purpose: KoraQuotePurpose,
    val clientMessageId: String? = null,
)

private data class PendingWorkspaceSelection(
    val workspaceId: Int,
    val draft: String,
    val operationToken: Long,
)

private sealed interface KoraRetryOperation {
    data object Refresh : KoraRetryOperation

    data class Load(
        val conversationId: Long,
    ) : KoraRetryOperation

    data class OpenTaskLink(
        val uri: String,
        val messageId: Long?,
    ) : KoraRetryOperation

    data object Estimate : KoraRetryOperation

    data object SendDraft : KoraRetryOperation

    data object RestorePending : KoraRetryOperation

    data class Send(
        val pending: PendingSend,
    ) : KoraRetryOperation

    data class ExecuteAction(
        val actionId: Long,
    ) : KoraRetryOperation

    data class ResumeAutoActions(
        val conversationId: Long,
        val executePending: Boolean = true,
    ) : KoraRetryOperation

    data class RefreshMutation(
        val conversationId: Long,
        val boardId: Int?,
    ) : KoraRetryOperation

    data object DeleteCurrent : KoraRetryOperation

    data class SelectWorkspace(
        val workspaceId: Int,
    ) : KoraRetryOperation
}

private data class KoraActionContext(
    val workspaceId: Int,
    val conversationId: Long,
    val boardId: Int?,
    val workspaceToken: Long,
    val actionToken: Long,
    val followNewest: Boolean = false,
    val refreshHistory: Boolean = false,
    val executePending: Boolean = true,
) {
    fun shouldLoadNewest(messagesHaveNewer: Boolean): Boolean = followNewest || (refreshHistory && !messagesHaveNewer)
}

@HiltViewModel
@Suppress("LargeClass", "TooManyFunctions", "LongParameterList") // Explicit injected feature ports.
class KoraConversationViewModel
    @Inject
    constructor(
        private val repository: AiRepository,
        private val billing: BillingRepository,
        private val workspaces: WorkspaceRepository,
        private val contexts: AiWorkspaceContextRepository,
        private val savedStateHandle: SavedStateHandle,
        private val tasks: BoardReadRepository,
        workspaceCatalog: WorkspaceCatalogRepository? = null,
        boardCatalog: BoardCatalogRepository? = null,
    ) : ViewModel() {
        private val workspaceChoices = workspaceCatalog?.let { WorkspaceChoicePaging(it, viewModelScope) }
        private val mutableState =
            MutableStateFlow(
                KoraUiState(
                    workspaceChoices = workspaceChoices?.state?.value,
                    draft = savedStateHandle.get<String>(KEY_DRAFT).orEmpty(),
                    pendingOutgoing = restoredOutgoingMessage(savedStateHandle),
                ),
            )
        private val mutableEffects = MutableSharedFlow<KoraUiEffect>(extraBufferCapacity = 8)
        private val boardChoices = boardCatalog?.let { KoraBoardChoices(it, viewModelScope, ::applySelectedBoard) }
        private val workspaceGeneration = GenerationGuard()
        private val refreshGeneration = GenerationGuard()
        private val boardRefreshGeneration = GenerationGuard()
        private val loadGeneration = GenerationGuard()
        private val quoteGeneration = GenerationGuard()
        private val messagePaging =
            KoraMessagePaging(
                repository,
                { mutableState.value },
                { mutableState.value = it },
                recovered = ::acknowledgeRecoveredExchange,
                failed = { id, error -> publishFailure(error, KoraRetryOperation.Load(id)) },
            )
        private val sendGeneration = GenerationGuard()
        private val actionGeneration = GenerationGuard()
        private val deleteGeneration = GenerationGuard()
        private val creditRefreshGeneration = GenerationGuard()
        private val availabilityGeneration = GenerationGuard()
        private val workspaceSelectionGeneration = GenerationGuard()
        private val taskNavigationGeneration = GenerationGuard()
        private var taskNavigationJob: Job? = null
        private var retryOperation: KoraRetryOperation? = null
        private var workspaceSelectionAllowed = false
        private var pendingWorkspaceSelection: PendingWorkspaceSelection? = null
        private var restoredConversationPending = true
        private var previousOwner: CollectionOwner? = null
        val state: StateFlow<KoraUiState> = mutableState.asStateFlow()
        val effects: SharedFlow<KoraUiEffect> = mutableEffects.asSharedFlow()

        init {
            boardChoices?.let { choices ->
                viewModelScope.launch {
                    choices.state.collect { mutableState.value = mutableState.value.copy(boardChoices = it) }
                }
            }
            workspaceChoices?.let { choices ->
                viewModelScope.launch {
                    choices.state.collect { mutableState.value = mutableState.value.copy(workspaceChoices = it) }
                }
            }
            viewModelScope.launch {
                combine(workspaces.selectedWorkspaceId, workspaces.workspaces, repository.collectionOwner) { workspaceId, items, owner ->
                    Triple(workspaceId, items.filter { it.archivedAt == null }.map { it.toKoraWorkspaceSummary() }, owner)
                }.collect { (workspaceId, items, owner) ->
                    if (previousOwner != null && previousOwner != owner) observeWorkspace(null, emptyList())
                    previousOwner = owner
                    observeWorkspace(workspaceId.takeIf { owner != null }, items.takeIf { owner != null }.orEmpty())
                }
            }
        }

        fun configureWorkspaceSelection(allowed: Boolean) {
            workspaceSelectionAllowed = allowed
            if (!allowed) workspaceChoices?.close()
            mutableState.value =
                mutableState.value.copy(
                    workspaceSelectionAllowed = allowed,
                    workspaceSelectorVisible = mutableState.value.workspaceSelectorVisible && allowed,
                )
        }

        fun openWorkspaceSelector() {
            val state = mutableState.value
            if (state.canSelectWorkspace) {
                mutableState.value = state.copy(workspaceSelectorVisible = true)
                workspaceChoices?.open()
            }
        }

        fun searchWorkspaceChoices(query: String) = workspaceChoices?.search(query)

        fun loadMoreWorkspaceChoices() = workspaceChoices?.loadMore()

        fun retryWorkspaceChoices() = workspaceChoices?.retry()

        fun workspaceChoiceActions() =
            workspaceChoices?.actions() ?: com.johnsontech.kanbantasker.core.ui
                .WorkspaceChoiceActions()

        fun dismissWorkspaceSelector() {
            if (!mutableState.value.workspaceSelectionInProgress) {
                workspaceChoices?.close()
                mutableState.value = mutableState.value.copy(workspaceSelectorVisible = false)
            }
        }

        fun selectWorkspace(workspaceId: Int) {
            val state = mutableState.value
            val eligible =
                state.workspaceChoices?.items?.any { it.id == workspaceId }
                    ?: state.workspaces.any { it.id == workspaceId }
            if (!state.canSelectWorkspace || !eligible) return
            if (state.workspaceId == workspaceId) {
                workspaceChoices?.close()
                mutableState.value = state.copy(workspaceSelectorVisible = false)
                return
            }
            val operationToken = workspaceSelectionGeneration.advance()
            val pending = PendingWorkspaceSelection(workspaceId, state.draft, operationToken)
            pendingWorkspaceSelection = pending
            invalidateAllOperations()
            retryOperation = null
            mutableState.value =
                state.copy(
                    workspaceSelectionInProgress = true,
                    openingTask = false,
                    selectedBoardId = null,
                    quotedText = null,
                    usageQuote = null,
                    quoteKey = null,
                    quotePurpose = null,
                    pendingOutgoing = null,
                    retryAvailable = false,
                    error = null,
                )
            viewModelScope.launch {
                when (val result = workspaces.select(workspaceId)) {
                    is Outcome.Success -> Unit
                    is Outcome.Failure -> applyWorkspaceSelectionFailure(pending, result.error)
                }
            }
        }

        fun refresh() {
            refreshAvailability()
            val workspaceId = mutableState.value.workspaceId ?: return
            refreshWorkspace(workspaceId, workspaceGeneration.current())
        }

        fun refreshCredits() {
            val workspaceId = mutableState.value.workspaceId ?: return
            refreshCreditsAfterSend(workspaceId, workspaceGeneration.current())
        }

        fun refreshAvailability() {
            val token = workspaceGeneration.current()
            val availabilityToken = availabilityGeneration.advance()
            viewModelScope.launch {
                val availability = repository.availability()
                if (workspaceGeneration.owns(token) && availabilityGeneration.owns(availabilityToken)) {
                    mutableState.value = mutableState.value.copy(regionalAvailability = availability)
                }
            }
        }

        fun open(id: Long) {
            val workspaceId = mutableState.value.workspaceId ?: return
            if (mutableState.value.pendingOutgoing?.conversationId == id && recoveryCoolingDown()) return
            val workspaceToken = workspaceGeneration.current()
            val loadToken = loadGeneration.advance()
            val initiatingOwner = previousOwner
            invalidateConversationOperations()
            clearFailure()
            if (mutableState.value.current?.id != id) messagePaging.reset()
            mutableState.value =
                mutableState.value.copy(messageRefreshRequired = false, messageLoading = true, messageReaderGeneration = loadToken)
            viewModelScope.launch {
                messagePaging.loadOwned(
                    KoraMessageRead(
                        workspaceId,
                        id,
                        initiatingOwner,
                        { ownsLoad(workspaceId, workspaceToken, loadToken) },
                        { applyLoadedConversation(workspaceId, workspaceToken, loadToken, it) },
                    ),
                    null,
                )
            }
        }

        fun loadOlderMessages() {
            val state = mutableState.value
            val workspaceId = state.workspaceId
            val conversation = state.current ?: return
            if (state.busy || state.messageLoading || workspaceId == null) return
            if (state.messageRefreshRequired) {
                open(conversation.id)
                return
            }
            val cursor = state.messageCursor ?: return
            val workspaceToken = workspaceGeneration.current()
            val loadToken = loadGeneration.advance()
            val initiatingOwner = previousOwner
            mutableState.value = state.copy(messageLoading = true, messageReaderGeneration = loadToken)
            viewModelScope.launch {
                messagePaging.loadOwned(
                    KoraMessageRead(
                        workspaceId,
                        conversation.id,
                        initiatingOwner,
                        { ownsLoad(workspaceId, workspaceToken, loadToken) },
                        { mutableState.value = mutableState.value.copy(current = it) },
                    ),
                    cursor,
                )
            }
        }

        fun loadNewerMessages() {
            val state = mutableState.value
            val workspaceId = state.workspaceId ?: return
            val conversation = state.current ?: return
            if (!canReadNewerMessages(state)) return
            val workspaceToken = workspaceGeneration.current()
            val loadToken = loadGeneration.advance()
            val initiatingOwner = previousOwner
            mutableState.value = state.copy(messageLoading = true, messageReaderGeneration = loadToken)
            viewModelScope.launch {
                messagePaging.newer(workspaceId, conversation.id, initiatingOwner, { ownsLoad(workspaceId, workspaceToken, loadToken) }) {
                    mutableState.value = mutableState.value.copy(current = it)
                }
            }
        }

        fun observeMessageViewport(viewport: KoraHistoryViewport) {
            if (viewport.generation == mutableState.value.messageReaderGeneration) messagePaging.observe(viewport)
        }

        fun newConversation() {
            messagePaging.reset()
            val previousBoardId = mutableState.value.current?.boardId ?: mutableState.value.selectedBoardId
            loadGeneration.advance()
            invalidateConversationOperations()
            retryOperation = null
            savedStateHandle[KEY_CONVERSATION_ID] = null
            clearSavedOutgoing()
            updateDraft("")
            mutableState.value =
                mutableState.value.copy(
                    current = null,
                    messageCursor = null,
                    messageHasNewer = false,
                    messageTotalCount = null,
                    acknowledgedMessages = emptyList(),
                    pendingActions = emptyList(),
                    pendingActionCount = null,
                    pendingOutgoing = null,
                    selectedBoardId = previousBoardId,
                    sending = false,
                    applyingActions = false,
                    quotedText = null,
                    usageQuote = null,
                    quoteKey = null,
                    retryAvailable = false,
                    error = null,
                )
            saveBoardSelection(previousBoardId)
        }

        fun selectBoard(boardId: Int?) {
            val state = mutableState.value
            if (state.boardContextLocked || state.busy) return
            if (boardChoices != null) {
                boardChoices.select(boardId)
                mutableState.value = mutableState.value.copy(boardChoices = boardChoices.state.value)
                return
            }
            if (boardId != null && state.boards.none { it.id == boardId }) return
            mutableState.value = state.copy(selectedBoardId = boardId, usageQuote = null, quoteKey = null)
            saveBoardSelection(boardId)
        }

        fun openBoardChoices() {
            val state = mutableState.value
            if (state.boardContextLocked || state.busy || state.loading) return
            state.workspaceId?.let { boardChoices?.open(it) }
        }

        fun closeBoardChoices() = boardChoices?.close()

        fun searchBoardChoices(query: String) = boardChoices?.search(query)

        fun loadMoreBoardChoices() = boardChoices?.more()

        fun loadEarlierBoardChoices() = boardChoices?.earlier()

        fun observeBoardChoices(viewport: com.johnsontech.kanbantasker.core.ui.BoardChoiceViewport) = boardChoices?.observe(viewport)

        fun retryBoardChoices() = boardChoices?.retry()

        private fun applySelectedBoard(
            workspaceId: Int,
            board: Board?,
        ) {
            val state = mutableState.value
            if (state.workspaceId != workspaceId || state.boardContextLocked) return
            boardRefreshGeneration.advance()
            mutableState.value =
                state.copy(
                    selectedBoardId = board?.id,
                    boards = listOfNotNull(board),
                    loading = false,
                    contextAvailable = true,
                    usageQuote = null,
                    quoteKey = null,
                )
            saveBoardSelection(board?.id)
        }

        fun updateDraft(value: String) {
            savedStateHandle[KEY_DRAFT] = value
            mutableState.value = mutableState.value.copy(draft = value, usageQuote = null, quoteKey = null)
        }

        fun quote(text: String) {
            mutableState.value =
                mutableState.value.copy(
                    quotedText = text.take(MAX_QUOTE_LENGTH),
                    usageQuote = null,
                    quoteKey = null,
                )
        }

        fun clearQuote() {
            mutableState.value = mutableState.value.copy(quotedText = null, usageQuote = null, quoteKey = null)
        }

        fun estimate() {
            requestQuote(KoraQuotePurpose.Estimate)
        }

        fun send() {
            requestQuote(KoraQuotePurpose.SendAuthorization)
        }

        fun retry() {
            if (mutableState.value.busy) return
            if (recoveryCoolingDown()) return
            val operation =
                retryOperation
                    ?: mutableState.value.pendingOutgoing
                        ?.takeIf { it.status == KoraOutgoingStatus.FAILED }
                        ?.let { KoraRetryOperation.RestorePending }
                    ?: return
            clearFailure()
            retryPrimaryOperation(operation)
        }

        private fun retryPrimaryOperation(operation: KoraRetryOperation) {
            when (operation) {
                KoraRetryOperation.Refresh -> refresh()
                KoraRetryOperation.Estimate -> estimate()
                KoraRetryOperation.SendDraft -> send()
                KoraRetryOperation.DeleteCurrent -> performDeleteCurrent()
                is KoraRetryOperation.SelectWorkspace -> selectWorkspace(operation.workspaceId)
                else -> retryConversationOperation(operation)
            }
        }

        private fun retryConversationOperation(operation: KoraRetryOperation) {
            when (operation) {
                is KoraRetryOperation.Load -> open(operation.conversationId)
                is KoraRetryOperation.OpenTaskLink -> openLink(operation.uri, operation.messageId)
                is KoraRetryOperation.Send -> retrySend(operation.pending)
                KoraRetryOperation.RestorePending -> retryRestoredOutgoing()
                is KoraRetryOperation.ExecuteAction -> executeAction(operation.actionId)
                is KoraRetryOperation.ResumeAutoActions -> reloadAndResumeAutoActions(operation)
                is KoraRetryOperation.RefreshMutation -> refreshMutation(operation)
                else -> Unit
            }
        }

        fun dismissError() {
            clearFailure()
        }

        fun executeAction(actionId: Long) {
            val state = mutableState.value
            val workspaceId = state.workspaceId ?: return
            val conversation = state.current ?: return
            if (state.busy || state.messageLoading || state.messageRefreshRequired) return
            val workspaceToken = workspaceGeneration.current()
            val actionToken = actionGeneration.advance()
            val context = KoraActionContext(workspaceId, conversation.id, conversation.boardId, workspaceToken, actionToken)
            clearFailure()
            mutableState.value = mutableState.value.copy(applyingActions = true)
            viewModelScope.launch {
                when (val result = repository.executeAction(workspaceId, conversation.id, actionId)) {
                    is Outcome.Success -> {
                        acknowledgeAction(context, result.value)
                        reloadAndRefreshAfterActions(context)
                    }
                    is Outcome.Failure -> applyActionFailure(context, KoraRetryOperation.ExecuteAction(actionId), result.error)
                }
            }
        }

        fun requestDeleteCurrent() {
            if (mutableState.value.current != null && !mutableState.value.busy) {
                mutableState.value = mutableState.value.copy(pendingDelete = KoraDeleteTarget.CURRENT)
            }
        }

        fun dismissDelete() {
            if (!mutableState.value.deleting) mutableState.value = mutableState.value.copy(pendingDelete = null)
        }

        fun confirmDelete() {
            when (mutableState.value.pendingDelete) {
                KoraDeleteTarget.CURRENT -> performDeleteCurrent()
                null -> Unit
            }
        }

        fun copyText(text: String) {
            if (text.isNotBlank()) mutableEffects.tryEmit(KoraUiEffect.CopyText(text))
        }

        fun reportResponse(message: AiConversationMessage) {
            val state = mutableState.value
            val conversation = state.current ?: return
            val owner = previousOwner ?: return
            if (!message.role.equals("assistant", true) || message.conversationId != conversation.id) return
            if (message !in conversation.messages && message !in state.acknowledgedMessages) return
            viewModelScope.launch {
                if (repository.collectionOwner.first() != owner || mutableState.value.current != conversation) return@launch
                mutableEffects.emit(
                    KoraUiEffect.ReportResponse(
                        KoraResponseReport(
                            owner.accountId,
                            conversation.workspaceId,
                            conversation.id,
                            message.id,
                            message.displayContent().take(KoraResponseReport.MAX_EXCERPT + 1),
                        ),
                    ),
                )
            }
        }

        fun openLink(
            uri: String,
            messageId: Long? = null,
        ) {
            val target = KoraTaskLink.parse(uri)
            if (target != null) {
                openTaskLink(target, KoraRetryOperation.OpenTaskLink(uri, messageId))
                return
            }
            if (KoraLinkPolicy.isSafe(uri)) mutableEffects.tryEmit(KoraUiEffect.OpenUri(uri))
        }

        fun cancelTaskNavigation() {
            taskNavigationGeneration.advance()
            taskNavigationJob?.cancel()
            taskNavigationJob = null
            mutableState.value = mutableState.value.copy(openingTask = false)
        }

        private fun permitsTaskLink(
            target: KoraTaskLink,
            request: KoraRetryOperation.OpenTaskLink,
        ): Boolean {
            val state = mutableState.value
            val conversation = state.current ?: return false
            return state.workspaceId == target.workspaceId &&
                conversation.workspaceId == target.workspaceId &&
                conversation.messages.any {
                    it.id == request.messageId && it.conversationId == conversation.id && it.authorizesTaskLink(request.uri)
                }
        }

        private fun openTaskLink(
            target: KoraTaskLink,
            request: KoraRetryOperation.OpenTaskLink,
        ) {
            if (mutableState.value.openingTask) return
            if (!permitsTaskLink(target, request)) {
                publishFailure(AppError.Access("This task link is not available in the current workspace."), request)
                return
            }
            val navigationToken = taskNavigationGeneration.advance()
            val workspaceToken = workspaceGeneration.current()
            val loadToken = loadGeneration.current()
            clearFailure()
            mutableState.value = mutableState.value.copy(openingTask = true)
            taskNavigationJob =
                viewModelScope.launch {
                    val result = tasks.task(target.workspaceId, target.taskId)
                    if (!taskNavigationGeneration.owns(navigationToken)) return@launch
                    mutableState.value = mutableState.value.copy(openingTask = false)
                    if (!ownsLoad(target.workspaceId, workspaceToken, loadToken) || !permitsTaskLink(target, request)) return@launch
                    completeTaskLink(target, request, result)
                }
        }

        private fun completeTaskLink(
            target: KoraTaskLink,
            request: KoraRetryOperation.OpenTaskLink,
            result: Outcome<com.johnsontech.kanbantasker.core.model.KanbanTask>,
        ) {
            when (result) {
                is Outcome.Success -> {
                    if (target.matches(result.value)) {
                        mutableEffects.tryEmit(KoraUiEffect.OpenTask(target.workspaceId, target.taskId, result.value.boardId))
                    } else {
                        publishFailure(AppError.Access("This task is no longer available in this workspace."), request)
                    }
                }
                is Outcome.Failure -> {
                    val error =
                        if (result.error is AppError.NotFound) {
                            AppError.NotFound("This task isn't available or you don't have access to it.")
                        } else {
                            result.error
                        }
                    publishFailure(error, request)
                }
            }
        }

        private fun requestQuote(purpose: KoraQuotePurpose) {
            val state = mutableState.value
            val identity = draftIdentity(state) ?: return
            if (!canUseAi(state)) return
            if (state.busy || (state.unmetered && purpose == KoraQuotePurpose.Estimate)) return
            val workspaceToken = workspaceGeneration.current()
            val operationToken =
                when (purpose) {
                    KoraQuotePurpose.Estimate -> quoteGeneration.advance()
                    KoraQuotePurpose.SendAuthorization -> sendGeneration.advance()
                }
            val operation =
                QuoteOperationContext(identity, workspaceToken, operationToken, purpose, stageSendRecovery(identity, purpose))
            retryOperation = null
            mutableState.value =
                state.copy(
                    quotePurpose = purpose,
                    error = null,
                    retryAvailable = false,
                )
            viewModelScope.launch { prepareRegionalQuote(operation, state.current) }
        }

        private suspend fun prepareRegionalQuote(
            operation: QuoteOperationContext,
            conversation: AiConversationDetail?,
        ) {
            val availabilityToken = availabilityGeneration.advance()
            val availability = repository.availability()
            if (!continueQuoteOperation(operation)) return
            if (availabilityGeneration.owns(availabilityToken)) {
                mutableState.value = mutableState.value.copy(regionalAvailability = availability)
            }
            if (!availability.available) {
                applyQuoteFailure(operation, AppError.Access(availability.message, availability.reason))
                return
            }
            val identity = operation.identity
            when (val context = contexts.load(identity.workspaceId, identity.boardId)) {
                is Outcome.Failure -> applyQuoteFailure(operation, context.error)
                is Outcome.Success -> prepareQuote(operation, conversation, context.value)
            }
        }

        private suspend fun prepareQuote(
            operation: QuoteOperationContext,
            conversation: AiConversationDetail?,
            context: AiWorkspaceContext,
        ) {
            if (!continueQuoteOperation(operation)) return
            val current = mutableState.value
            if (current.unmetered) {
                if (!current.aiEnabled || operation.purpose != KoraQuotePurpose.SendAuthorization) {
                    applyQuoteFailure(operation, AppError.Access("Refresh workspace access before asking Kora."))
                    return
                }
                val prepared =
                    KoraRequestPolicy.prepare(
                        context = context,
                        conversation = conversation,
                        boardId = operation.identity.boardId,
                        content = operation.identity.content,
                    )
                sendPrepared(operation, prepared, remaining = null, reserved = 0)
                return
            }
            val history = conversation?.let { repository.quoteHistory(operation.identity.workspaceId, it.id) }
            if (history is Outcome.Failure) {
                applyQuoteFailure(operation, history.error)
                return
            }
            val prepared =
                KoraRequestPolicy.prepare(
                    context = context,
                    conversation = conversation,
                    boardId = operation.identity.boardId,
                    content = operation.identity.content,
                    authoritativeHistory = (history as? Outcome.Success)?.value,
                )
            resolveQuote(operation, prepared)
        }

        private suspend fun resolveQuote(
            operation: QuoteOperationContext,
            prepared: PreparedKoraRequest,
        ) {
            if (!continueQuoteOperation(operation)) return
            val existing = mutableState.value.usageQuote.takeIf { mutableState.value.quoteKey == prepared.key }
            val result =
                existing?.let { Outcome.Success(it) }
                    ?: repository.quote(
                        AiUsageQuoteRequest(
                            operation.identity.workspaceId,
                            operation.identity.boardId,
                            prepared.quoteMessages,
                        ),
                    )
            when (result) {
                is Outcome.Failure -> applyQuoteFailure(operation, result.error)
                is Outcome.Success -> applyQuoteSuccess(operation, prepared, result.value)
            }
        }

        private suspend fun applyQuoteSuccess(
            operation: QuoteOperationContext,
            prepared: PreparedKoraRequest,
            quote: AiUsageQuote,
        ) {
            if (!continueQuoteOperation(operation)) return
            val authorizedSend = operation.purpose == KoraQuotePurpose.SendAuthorization && quote.allowed
            if (!authorizedSend) {
                restorePreflightDraft(operation)
                mutableState.value =
                    mutableState.value.copy(
                        usageQuote = quote,
                        quoteKey = prepared.key,
                        creditsRemaining = quote.availableQuantity,
                        pendingReservedCredits = 0,
                        creditRefreshStale = false,
                        quotePurpose = null,
                        sending = false,
                    )
                return
            }
            sendPrepared(operation, prepared, quote.availableQuantity, quote.estimatedQuantity)
        }

        private suspend fun sendPrepared(
            operation: QuoteOperationContext,
            prepared: PreparedKoraRequest,
            remaining: Int?,
            reserved: Int,
        ) {
            val clientMessageId = requireNotNull(operation.clientMessageId)
            val conversation = mutableState.value.current
            val pending =
                PendingSend(
                    workspaceId = operation.identity.workspaceId,
                    content = operation.identity.content,
                    boardId = operation.identity.boardId,
                    clientMessageId = clientMessageId,
                    contextMessage = prepared.contextMessage,
                    conversation = conversation,
                    isNewConversation = conversation == null,
                )
            val outgoing =
                KoraOutgoingMessage(
                    clientMessageId = clientMessageId,
                    content = operation.identity.content,
                    conversationId = conversation?.id,
                    isNewConversation = conversation == null,
                )
            saveOutgoing(outgoing)
            savedStateHandle[KEY_DRAFT] = ""
            mutableState.value =
                mutableState.value.copy(
                    pendingOutgoing = outgoing,
                    draft = "",
                    quotedText = null,
                    usageQuote = null,
                    quoteKey = null,
                    creditsRemaining = remaining,
                    pendingReservedCredits = reserved,
                    creditRefreshStale = false,
                    quotePurpose = null,
                    sending = true,
                )
            performSend(pending, operation.workspaceToken, operation.operationToken)
        }

        private fun applyQuoteFailure(
            operation: QuoteOperationContext,
            error: AppError,
        ) {
            if (!continueQuoteOperation(operation)) return
            restorePreflightDraft(operation)
            mutableState.value = mutableState.value.copy(quotePurpose = null, sending = false)
            publishFailure(
                error,
                if (operation.purpose == KoraQuotePurpose.SendAuthorization) {
                    KoraRetryOperation.SendDraft
                } else {
                    KoraRetryOperation.Estimate
                },
            )
        }

        private fun retrySend(pending: PendingSend) {
            val state = mutableState.value
            if (state.workspaceId != pending.workspaceId || state.busy) return
            val workspaceToken = workspaceGeneration.current()
            val sendToken = sendGeneration.advance()
            loadGeneration.advance()
            actionGeneration.advance()
            deleteGeneration.advance()
            retryOperation = null
            val outgoing =
                state.pendingOutgoing
                    ?.takeIf { it.clientMessageId == pending.clientMessageId }
                    ?.copy(status = KoraOutgoingStatus.SENDING)
                    ?: KoraOutgoingMessage(
                        clientMessageId = pending.clientMessageId,
                        content = pending.content,
                        conversationId = pending.conversation?.id,
                        isNewConversation = pending.isNewConversation,
                    )
            saveOutgoing(outgoing)
            mutableState.value =
                state.copy(
                    sending = true,
                    pendingOutgoing = outgoing,
                    error = null,
                    retryAvailable = false,
                )
            viewModelScope.launch { performSend(pending, workspaceToken, sendToken, recoverExisting = true) }
        }

        private fun retryRestoredOutgoing() {
            val retry = restoredRetryState() ?: return
            if (retry.outgoing.conversationId != null && retry.state.current?.id != retry.outgoing.conversationId) {
                open(retry.outgoing.conversationId)
                return
            }
            val workspaceToken = workspaceGeneration.current()
            val sendToken = sendGeneration.advance()
            retryOperation = null
            val sending = retry.outgoing.copy(status = KoraOutgoingStatus.SENDING)
            saveOutgoing(sending)
            mutableState.value = retry.state.copy(pendingOutgoing = sending, sending = true, error = null, retryAvailable = false)
            viewModelScope.launch {
                val context = contexts.load(retry.workspaceId, retry.state.selectedBoardId)
                applyRestoredContext(retry, sending, workspaceToken, sendToken, context)
            }
        }

        private fun restoredRetryState(): RestoredRetryState? {
            val state = mutableState.value
            val workspaceId = state.workspaceId ?: return null
            val outgoing = state.pendingOutgoing ?: return null
            return if (state.busy || outgoing.status != KoraOutgoingStatus.FAILED) {
                null
            } else {
                RestoredRetryState(state, workspaceId, outgoing)
            }
        }

        private suspend fun applyRestoredContext(
            retry: RestoredRetryState,
            sending: KoraOutgoingMessage,
            workspaceToken: Long,
            sendToken: Long,
            context: Outcome<AiWorkspaceContext>,
        ) {
            when (context) {
                is Outcome.Failure -> applyRestoredContextFailure(retry.workspaceId, sending, workspaceToken, sendToken, context.error)
                is Outcome.Success ->
                    performSend(
                        restoredPendingSend(retry, context.value),
                        workspaceToken,
                        sendToken,
                        recoverExisting = true,
                    )
            }
        }

        private fun applyRestoredContextFailure(
            workspaceId: Int,
            sending: KoraOutgoingMessage,
            workspaceToken: Long,
            sendToken: Long,
            error: AppError,
        ) {
            if (!ownsSend(workspaceId, workspaceToken, sendToken)) return
            val failed = sending.copy(status = KoraOutgoingStatus.FAILED)
            saveOutgoing(failed)
            mutableState.value = mutableState.value.copy(pendingOutgoing = failed, sending = false)
            publishFailure(error, KoraRetryOperation.RestorePending)
        }

        private fun restoredPendingSend(
            retry: RestoredRetryState,
            context: AiWorkspaceContext,
        ): PendingSend {
            val prepared =
                KoraRequestPolicy.prepare(
                    context = context,
                    conversation = retry.state.current,
                    boardId = retry.state.selectedBoardId,
                    content = retry.outgoing.content,
                )
            return PendingSend(
                workspaceId = retry.workspaceId,
                content = retry.outgoing.content,
                boardId = retry.state.selectedBoardId,
                clientMessageId = retry.outgoing.clientMessageId,
                contextMessage = prepared.contextMessage,
                conversation = retry.state.current,
                isNewConversation = retry.outgoing.isNewConversation,
            )
        }

        private suspend fun performSend(
            pending: PendingSend,
            workspaceToken: Long,
            sendToken: Long,
            recoverExisting: Boolean = false,
        ) {
            val initiatingOwner = previousOwner ?: return
            val withConversation = ownedSendConversation(pending, workspaceToken, sendToken, initiatingOwner) ?: return
            if (recoverExisting &&
                pending.conversation != null &&
                recoverBeforeRetry(withConversation, workspaceToken, sendToken, initiatingOwner)
            ) {
                return
            }
            when (
                val result =
                    repository.send(
                        AiMessageSendRequest(
                            workspaceId = withConversation.workspaceId,
                            conversationId = requireNotNull(withConversation.conversation).id,
                            content = withConversation.content,
                            boardId = withConversation.boardId,
                            clientMessageId = withConversation.clientMessageId,
                            contextMessages = listOf(withConversation.contextMessage),
                        ),
                    )
            ) {
                is Outcome.Success ->
                    applySendSuccess(
                        withConversation,
                        workspaceToken,
                        sendToken,
                        result.value,
                        initiatingOwner,
                    )
                is Outcome.Failure -> applySendFailure(withConversation, workspaceToken, sendToken, result.error)
            }
        }

        private suspend fun ownedSendConversation(
            pending: PendingSend,
            workspaceToken: Long,
            sendToken: Long,
            initiatingOwner: CollectionOwner,
        ): PendingSend? {
            if (repository.collectionOwner.first() != initiatingOwner || !ownsSend(pending.workspaceId, workspaceToken, sendToken)) {
                return null
            }
            val withConversation = ensureConversation(pending, workspaceToken, sendToken) ?: return null
            if (repository.collectionOwner.first() != initiatingOwner) return null
            return withConversation.takeIf { ownsSend(it.workspaceId, workspaceToken, sendToken) }
        }

        private suspend fun recoverBeforeRetry(
            pending: PendingSend,
            workspaceToken: Long,
            sendToken: Long,
            initiatingOwner: CollectionOwner,
        ): Boolean {
            val recovery = repository.recoverExchange(pending.workspaceId, requireNotNull(pending.conversation).id, pending.clientMessageId)
            when (recovery) {
                is Outcome.Failure -> applySendFailure(pending, workspaceToken, sendToken, recovery.error)
                is Outcome.Success -> {
                    val status = recovery.value
                    if (status == null) {
                        applySendFailure(
                            pending,
                            workspaceToken,
                            sendToken,
                            AppError.Validation("Saved-send recovery requires incremental exchange support."),
                        )
                        return true
                    }
                    val result = status.result
                    if (status.state == "completed" && result != null) {
                        applySendSuccess(pending, workspaceToken, sendToken, result, initiatingOwner)
                    } else {
                        applySendFailure(pending, workspaceToken, sendToken, status.recoveryError())
                    }
                }
            }
            return true
        }

        private suspend fun ensureConversation(
            pending: PendingSend,
            workspaceToken: Long,
            sendToken: Long,
        ): PendingSend? {
            if (pending.conversation != null) return pending
            return when (val created = repository.create(pending.workspaceId, pending.boardId, null)) {
                is Outcome.Success -> {
                    if (!ownsSend(pending.workspaceId, workspaceToken, sendToken)) return null
                    val outgoing = mutableState.value.pendingOutgoing?.copy(conversationId = created.value.id)
                    outgoing?.let(::saveOutgoing)
                    savedStateHandle[KEY_CONVERSATION_ID] = created.value.id
                    mutableState.value = mutableState.value.copy(pendingOutgoing = outgoing)
                    pending.copy(conversation = created.value)
                }
                is Outcome.Failure -> {
                    if (ownsSend(pending.workspaceId, workspaceToken, sendToken)) {
                        mutableState.value = mutableState.value.copy(sending = false)
                        publishFailure(created.error, KoraRetryOperation.Send(pending))
                    }
                    null
                }
            }
        }

        private suspend fun applySendSuccess(
            pending: PendingSend,
            workspaceToken: Long,
            sendToken: Long,
            result: SendAiMessageResult,
            initiatingOwner: CollectionOwner,
        ) {
            retireAcknowledgedOutgoing(pending)
            if (repository.collectionOwner.first() != initiatingOwner) return
            if (!ownsSend(pending.workspaceId, workspaceToken, sendToken)) return
            val conversation = result.conversation
            val draftIsOriginal = messagePayload(mutableState.value.draft, mutableState.value.quotedText) == pending.content
            retryOperation = null
            savedStateHandle[KEY_CONVERSATION_ID] = conversation.id
            if (draftIsOriginal) savedStateHandle[KEY_DRAFT] = ""
            clearSavedOutgoing()
            messagePaging.reset()
            mutableState.value =
                mutableState.value.copy(
                    current =
                        conversation.copy(
                            messages =
                                mutableState.value.current
                                    ?.messages
                                    .orEmpty(),
                        ),
                    acknowledgedMessages = listOf(result.userMessage, result.assistantMessage),
                    messageTotalCount = null,
                    messageCursor = null,
                    messageHasNewer = false,
                    messageLoading = true,
                    messageRefreshRequired = true,
                    messageScrollToNewest = mutableState.value.messageScrollToNewest + 1,
                    pendingOutgoing = null,
                    selectedBoardId = conversation.boardId,
                    draft = if (draftIsOriginal) "" else mutableState.value.draft,
                    quotedText = if (draftIsOriginal) null else mutableState.value.quotedText,
                    usageQuote = null,
                    quoteKey = null,
                    creditsRemaining = mutableState.value.displayedCredits,
                    pendingReservedCredits = 0,
                    sending = false,
                    retryAvailable = false,
                    error = null,
                )
            if (pending.isNewConversation) mutableEffects.tryEmit(KoraUiEffect.ConversationReady(conversation.id))
            resumeAutoActions(conversation, pending.workspaceId, workspaceToken, followNewest = true)
            refreshCreditsAfterSend(pending.workspaceId, workspaceToken)
            readNewestAfterAcknowledgement(conversation.id, pending.workspaceId, workspaceToken)
        }

        private fun acknowledgeRecoveredExchange(result: SendAiMessageResult) {
            val pending = mutableState.value.pendingOutgoing ?: return
            if (pending.clientMessageId != result.userMessage.clientMessageId) return
            clearSavedOutgoing()
            mutableState.value = mutableState.value.copy(pendingOutgoing = null)
        }

        private fun readNewestAfterAcknowledgement(
            conversationId: Long,
            workspaceId: Int,
            workspaceToken: Long,
        ) {
            val loadToken = loadGeneration.advance()
            val initiatingOwner = previousOwner
            mutableState.value = mutableState.value.copy(messageReaderGeneration = loadToken)
            viewModelScope.launch {
                messagePaging.newest(workspaceId, conversationId, initiatingOwner, { ownsLoad(workspaceId, workspaceToken, loadToken) }) {
                    mutableState.value = mutableState.value.copy(current = it)
                }
            }
        }

        private fun applySendFailure(
            pending: PendingSend,
            workspaceToken: Long,
            sendToken: Long,
            error: AppError,
        ) {
            if (!ownsSend(pending.workspaceId, workspaceToken, sendToken)) return
            if (error is AppError.Access &&
                AiAvailability
                    .isRegionalCode(error.code)
            ) {
                clearSavedOutgoing()
                val draft = mutableState.value.draft.ifBlank { pending.content }
                savedStateHandle[KEY_DRAFT] = draft
                mutableState.value =
                    mutableState.value.copy(
                        sending = false,
                        pendingOutgoing = null,
                        pendingReservedCredits = 0,
                        draft = draft,
                        error = error,
                        retryAvailable = false,
                    )
                retryOperation = null
                return
            }
            val failed =
                mutableState.value.pendingOutgoing
                    ?.takeIf { it.clientMessageId == pending.clientMessageId }
                    ?.copy(status = KoraOutgoingStatus.FAILED)
                    ?: KoraOutgoingMessage(
                        clientMessageId = pending.clientMessageId,
                        content = pending.content,
                        conversationId = pending.conversation?.id,
                        isNewConversation = pending.isNewConversation,
                        status = KoraOutgoingStatus.FAILED,
                    )
            saveOutgoing(failed)
            mutableState.value =
                mutableState.value.copy(
                    sending = false,
                    pendingOutgoing = failed,
                    pendingReservedCredits = 0,
                )
            publishFailure(error, KoraRetryOperation.Send(pending))
        }

        private fun resumeAutoActions(
            conversation: AiConversationDetail,
            workspaceId: Int,
            workspaceToken: Long,
            cursor: String? = null,
            followNewest: Boolean = false,
            refreshHistory: Boolean = false,
            executePending: Boolean = true,
        ) {
            val actionToken = actionGeneration.advance()
            val context =
                KoraActionContext(
                    workspaceId,
                    conversation.id,
                    conversation.boardId,
                    workspaceToken,
                    actionToken,
                    followNewest,
                    refreshHistory,
                    executePending,
                )
            val initiatingOwner = previousOwner
            mutableState.value = mutableState.value.copy(applyingActions = true)
            viewModelScope.launch {
                val response = repository.pendingActionsPage(workspaceId, conversation.id, initiatingOwner, cursor)
                if (!ownsAction(context)) return@launch
                when (response) {
                    is Outcome.Failure ->
                        applyActionFailure(
                            context,
                            KoraRetryOperation.ResumeAutoActions(conversation.id, executePending),
                            response.error,
                        )
                    is Outcome.Success -> {
                        mutableState.value = mutableState.value.copy(pendingActionCursor = response.value.nextCursor)
                        applyPendingActionBatch(context, response.value.items, response.value.totalCount)
                    }
                }
            }
        }

        fun resumePendingActions() = readPendingActions(executePending = false)

        private fun readPendingActions(executePending: Boolean) {
            val state = mutableState.value
            val workspaceId = state.workspaceId ?: return
            val conversation = state.current ?: return
            if (state.busy || state.messageLoading || state.messageRefreshRequired) return
            resumeAutoActions(
                conversation,
                workspaceId,
                workspaceGeneration.current(),
                state.pendingActionCursor,
                refreshHistory = true,
                executePending = executePending,
            )
        }

        private suspend fun applyPendingActionBatch(
            context: KoraActionContext,
            actions: List<AiConversationAction>,
            totalCount: Int?,
        ) {
            mutableState.value =
                mutableState.value.copy(pendingActions = actions, pendingActionCount = totalCount ?: mutableState.value.pendingActionCount)
            val pending = actions.filter { it.status.equals("pending", true) }
            if (!context.executePending || pending.isEmpty()) {
                if (context.refreshHistory) {
                    reloadAndRefreshAfterActions(context)
                } else {
                    mutableState.value = mutableState.value.copy(applyingActions = false)
                }
            } else {
                executeAutoActions(context, pending)
            }
        }

        private suspend fun executeAutoActions(
            context: KoraActionContext,
            actions: List<AiConversationAction>,
        ) {
            actions.forEach { action ->
                if (!ownsAction(context)) return
                when (val result = repository.executeAction(context.workspaceId, context.conversationId, action.id)) {
                    is Outcome.Success -> acknowledgeAction(context, result.value)
                    is Outcome.Failure -> {
                        applyActionFailure(
                            context,
                            KoraRetryOperation.ResumeAutoActions(context.conversationId),
                            result.error,
                        )
                        return
                    }
                }
            }
            reloadAndRefreshAfterActions(context)
        }

        private suspend fun reloadAndRefreshAfterActions(context: KoraActionContext) {
            if (!ownsAction(context)) return
            var accepted = false
            mutableState.value = mutableState.value.copy(messageLoading = true)
            messagePaging.loadOwned(
                KoraMessageRead(
                    context.workspaceId,
                    context.conversationId,
                    previousOwner,
                    { ownsAction(context) },
                    { conversation ->
                        accepted = true
                        mutableState.value =
                            mutableState.value.copy(
                                current = conversation,
                                selectedBoardId = conversation.boardId,
                                usageQuote = null,
                                quoteKey = null,
                            )
                    },
                ),
                cursor = null,
                newest = context.shouldLoadNewest(mutableState.value.messageHasNewer),
            )
            if (!ownsAction(context)) return
            mutableState.value = mutableState.value.copy(applyingActions = false)
            if (accepted) {
                if (context.followNewest) {
                    mutableState.value = mutableState.value.copy(messageScrollToNewest = mutableState.value.messageScrollToNewest + 1)
                }
                val refresh = contexts.refreshAfterMutation(context.workspaceId, context.boardId)
                if (!ownsAction(context)) return
                when (refresh) {
                    is Outcome.Success -> {
                        clearFailure()
                    }
                    is Outcome.Failure ->
                        publishFailure(
                            refresh.error,
                            KoraRetryOperation.RefreshMutation(context.conversationId, context.boardId),
                        )
                }
            }
        }

        private fun acknowledgeAction(
            context: KoraActionContext,
            action: AiConversationAction,
        ) {
            if (!ownsAction(context)) return
            val state = mutableState.value
            val messages =
                state.current?.messages?.map { message ->
                    message.copy(actions = message.actions.map { if (it.id == action.id) action else it })
                }
            val removed = state.pendingActions.any { it.id == action.id }
            mutableState.value =
                state.copy(
                    current = state.current?.copy(messages = messages.orEmpty()),
                    pendingActions = state.pendingActions.filterNot { it.id == action.id },
                    pendingActionCursor = null,
                    pendingActionCount =
                        if (removed) {
                            state.pendingActionCount?.let {
                                (it - 1).coerceAtLeast(
                                    0,
                                )
                            }
                        } else {
                            state.pendingActionCount
                        },
                )
        }

        private fun applyActionFailure(
            context: KoraActionContext,
            retry: KoraRetryOperation,
            error: AppError,
        ) {
            if (!ownsAction(context)) return
            mutableState.value = mutableState.value.copy(applyingActions = false)
            publishFailure(error, retry)
        }

        private fun reloadAndResumeAutoActions(operation: KoraRetryOperation.ResumeAutoActions) {
            if (mutableState.value.current?.id == operation.conversationId) readPendingActions(operation.executePending)
        }

        private fun refreshMutation(operation: KoraRetryOperation.RefreshMutation) {
            val state = mutableState.value
            val workspaceId = state.workspaceId ?: return
            val workspaceToken = workspaceGeneration.current()
            val context =
                KoraActionContext(
                    workspaceId,
                    operation.conversationId,
                    operation.boardId,
                    workspaceToken,
                    actionGeneration.advance(),
                )
            viewModelScope.launch {
                val result = contexts.refreshAfterMutation(workspaceId, operation.boardId)
                if (!ownsAction(context)) return@launch
                when (result) {
                    is Outcome.Success -> clearFailure()
                    is Outcome.Failure -> publishFailure(result.error, operation)
                }
            }
        }

        private fun performDeleteCurrent() {
            val state = mutableState.value
            val workspaceId = state.workspaceId ?: return
            val conversationId = state.current?.id ?: return
            if (state.deleting) return
            val workspaceToken = workspaceGeneration.current()
            val deleteToken = deleteGeneration.advance()
            invalidateNonDeleteOperations()
            clearFailure()
            mutableState.value = mutableState.value.copy(deleting = true)
            viewModelScope.launch {
                when (val result = repository.delete(workspaceId, conversationId)) {
                    is Outcome.Success -> applyDeleteCurrentSuccess(workspaceId, conversationId, workspaceToken, deleteToken)
                    is Outcome.Failure ->
                        applyDeleteFailure(
                            workspaceId,
                            workspaceToken,
                            deleteToken,
                            result.error,
                            KoraRetryOperation.DeleteCurrent,
                        )
                }
            }
        }

        private fun applyDeleteCurrentSuccess(
            workspaceId: Int,
            conversationId: Long,
            workspaceToken: Long,
            deleteToken: Long,
        ) {
            if (!ownsDelete(workspaceId, workspaceToken, deleteToken) || mutableState.value.current?.id != conversationId) return
            savedStateHandle[KEY_CONVERSATION_ID] = null
            clearSavedOutgoing()
            retryOperation = null
            mutableState.value =
                mutableState.value.copy(
                    current = null,
                    pendingOutgoing = null,
                    pendingDelete = null,
                    deleting = false,
                    quotedText = null,
                    usageQuote = null,
                    quoteKey = null,
                    error = null,
                    retryAvailable = false,
                )
        }

        private fun applyDeleteFailure(
            workspaceId: Int,
            workspaceToken: Long,
            deleteToken: Long,
            error: AppError,
            retry: KoraRetryOperation,
        ) {
            if (!ownsDelete(workspaceId, workspaceToken, deleteToken)) return
            mutableState.value = mutableState.value.copy(deleting = false, pendingDelete = null)
            publishFailure(error, retry)
        }

        private fun observeWorkspace(
            workspaceId: Int?,
            items: List<KoraWorkspaceSummary>,
        ) {
            val workspaceName = items.firstOrNull { it.id == workspaceId }?.name
            if (mutableState.value.workspaceId == workspaceId) {
                mutableState.value =
                    mutableState.value.copy(
                        workspaceName = workspaceName,
                        workspaces = items,
                    )
                return
            }
            applySelectedWorkspace(workspaceId, workspaceName, items)
        }

        private fun applySelectedWorkspace(
            workspaceId: Int?,
            workspaceName: String?,
            items: List<KoraWorkspaceSummary>,
        ) {
            val workspaceToken = workspaceGeneration.advance()
            workspaceChoices?.close()
            invalidateAllOperations()
            boardChoices?.close()
            retryOperation = null
            val pending = pendingWorkspaceSelection?.takeIf { it.workspaceId == workspaceId }
            pendingWorkspaceSelection = null
            val restoredWorkspace = savedStateHandle.get<Int>(KEY_WORKSPACE_ID)
            val canRestore = restoredConversationPending && restoredWorkspace == workspaceId
            val selectedBoard = if (canRestore) savedStateHandle.get<Int>(KEY_BOARD_ID) else null
            val draft = pending?.draft ?: if (canRestore) savedStateHandle.get<String>(KEY_DRAFT).orEmpty() else ""
            val pendingOutgoing = if (canRestore) restoredOutgoingMessage(savedStateHandle) else null
            if (!canRestore) clearSavedOutgoing()
            savedStateHandle[KEY_DRAFT] = draft
            mutableState.value =
                KoraUiState(
                    workspaceId = workspaceId,
                    workspaceName = workspaceName,
                    workspaces = items,
                    workspaceChoices = workspaceChoices?.state?.value,
                    boardChoices = boardChoices?.state?.value,
                    workspaceSelectionAllowed = workspaceSelectionAllowed,
                    selectedBoardId = selectedBoard,
                    draft = draft,
                    pendingOutgoing = pendingOutgoing,
                    loading = workspaceId != null,
                )
            if (workspaceId == null) return
            restoredConversationPending = false
            savedStateHandle[KEY_WORKSPACE_ID] = workspaceId
            refreshWorkspace(workspaceId, workspaceToken)
            if (canRestore) {
                restoredConversationPending = false
                savedStateHandle.get<Long>(KEY_CONVERSATION_ID)?.let(::open)
            }
        }

        private fun applyWorkspaceSelectionFailure(
            pending: PendingWorkspaceSelection,
            error: AppError,
        ) {
            if (!workspaceSelectionGeneration.owns(pending.operationToken)) return
            if (pendingWorkspaceSelection != pending) return
            pendingWorkspaceSelection = null
            mutableState.value =
                mutableState.value.copy(
                    workspaceSelectionInProgress = false,
                    draft = pending.draft,
                    error = error,
                    retryAvailable = true,
                )
            retryOperation = KoraRetryOperation.SelectWorkspace(pending.workspaceId)
        }

        private fun refreshWorkspace(
            workspaceId: Int,
            workspaceToken: Long,
        ) {
            val refreshToken = refreshGeneration.advance()
            viewModelScope.launch { refreshWorkspaceContent(workspaceId, workspaceToken, refreshToken) }
        }

        private suspend fun refreshWorkspaceContent(
            workspaceId: Int,
            workspaceToken: Long,
            refreshToken: Long,
        ) {
            val billingResult = billing.refresh()
            if (!ownsRefresh(workspaceId, workspaceToken, refreshToken)) return
            if (!applyBillingRefresh(billingResult)) return
            refreshBoardContext(workspaceId, workspaceToken)
        }

        private fun refreshBoardContext(
            workspaceId: Int,
            workspaceToken: Long,
        ) {
            val token = boardRefreshGeneration.advance()
            val owner = previousOwner
            val current = mutableState.value
            mutableState.value = current.copy(loading = true, contextAvailable = false)
            viewModelScope.launch {
                if (owner == null || repository.collectionOwner.first() != owner) return@launch
                val result =
                    boardChoices?.refreshSelected(workspaceId, current.selectedBoardId, current.boardContextLocked, owner)
                        ?: contexts.boardOptions(workspaceId)
                if (!owns(workspaceId, workspaceToken) || !boardRefreshGeneration.owns(token)) return@launch
                if (repository.collectionOwner.first() != owner) return@launch
                applyBoardRefresh(result)
                mutableState.value = mutableState.value.copy(loading = false)
            }
        }

        private fun applyBillingRefresh(result: Outcome<BillingOverview>): Boolean =
            when (result) {
                is Outcome.Success -> {
                    mutableState.value = mutableState.value.withAccess(result.value).copy(pendingReservedCredits = 0)
                    true
                }
                is Outcome.Failure -> {
                    mutableState.value = mutableState.value.copy(loading = false, aiEnabled = false)
                    publishFailure(result.error, KoraRetryOperation.Refresh)
                    false
                }
            }

        private fun refreshCreditsAfterSend(
            workspaceId: Int,
            workspaceToken: Long,
        ) {
            val refreshToken = creditRefreshGeneration.advance()
            viewModelScope.launch {
                when (val result = billing.refresh()) {
                    is Outcome.Success -> {
                        if (!ownsCreditRefresh(workspaceId, workspaceToken, refreshToken)) return@launch
                        mutableState.value = mutableState.value.withAccess(result.value)
                    }
                    is Outcome.Failure -> {
                        if (!ownsCreditRefresh(workspaceId, workspaceToken, refreshToken)) return@launch
                        mutableState.value = mutableState.value.copy(creditRefreshStale = true)
                    }
                }
            }
        }

        private fun applyBoardRefresh(result: Outcome<List<Board>>) {
            when (result) {
                is Outcome.Success -> applyBoardOptions(result.value)
                is Outcome.Failure -> {
                    mutableState.value = mutableState.value.copy(contextAvailable = false)
                    publishFailure(result.error, KoraRetryOperation.Refresh)
                }
            }
        }

        private fun applyBoardOptions(boards: List<Board>) {
            val state = mutableState.value
            val selected = state.selectedBoardId
            val nextSelected =
                when {
                    selected == null -> null
                    state.boardContextLocked -> selected
                    boards.any { it.id == selected } -> selected
                    else -> null
                }
            mutableState.value =
                state.copy(
                    boards = boards.sortedBy { it.name.lowercase() },
                    selectedBoardId = nextSelected,
                    contextAvailable = true,
                )
            if (!state.boardContextLocked) saveBoardSelection(nextSelected)
        }

        private fun applyLoadedConversation(
            workspaceId: Int,
            workspaceToken: Long,
            loadToken: Long,
            conversation: AiConversationDetail,
        ) {
            if (!ownsLoad(workspaceId, workspaceToken, loadToken)) return
            savedStateHandle[KEY_CONVERSATION_ID] = conversation.id
            val pending = mutableState.value.pendingOutgoing
            val delivered =
                pending != null &&
                    conversation.messages.any { it.clientMessageId == pending.clientMessageId }
            if (delivered) clearSavedOutgoing()
            mutableState.value =
                mutableState.value.copy(
                    current = conversation,
                    pendingOutgoing = pending.takeUnless { delivered },
                    selectedBoardId = conversation.boardId,
                    usageQuote = null,
                    quoteKey = null,
                    error = null,
                )
            if (boardChoices != null) refreshBoardContext(workspaceId, workspaceToken)
            resumeAutoActions(conversation, workspaceId, workspaceToken)
        }

        private fun draftIdentity(state: KoraUiState): DraftIdentity? {
            val workspaceId = state.workspaceId ?: return null
            if (state.draft.isBlank()) return null
            val content = messagePayload(state.draft, state.quotedText)
            return DraftIdentity(workspaceId, state.current?.id, state.selectedBoardId, content)
        }

        private fun canUseAi(state: KoraUiState): Boolean {
            if (state.current != null && (state.messageLoading || state.messageRefreshRequired)) {
                publishFailure(
                    AppError.Network("Refresh message history before sending another message."),
                    KoraRetryOperation.Load(state.current.id),
                )
                return false
            }
            if (state.aiEnabled && state.contextAvailable) return true
            val error =
                if (!state.contextAvailable) {
                    AppError.Access("Board context must be refreshed before asking Kora.")
                } else {
                    AppError.FeatureDenied(
                        message = "Kora AI is not available for this account.",
                        feature = "ai_assistant",
                        billingState = "limited",
                    )
                }
            publishFailure(error, KoraRetryOperation.Refresh)
            return false
        }

        private fun continueQuoteOperation(operation: QuoteOperationContext): Boolean {
            val generationOwns =
                if (operation.purpose == KoraQuotePurpose.SendAuthorization) {
                    sendGeneration.owns(operation.operationToken)
                } else {
                    quoteGeneration.owns(operation.operationToken)
                }
            val current =
                generationOwns &&
                    owns(operation.identity.workspaceId, operation.workspaceToken) &&
                    draftIdentity(mutableState.value) == operation.identity
            if (!current) restorePreflightDraft(operation)
            return current
        }

        private fun publishFailure(
            error: AppError,
            operation: KoraRetryOperation,
        ) {
            if (error is AppError.RateLimited && mutableState.value.pendingOutgoing != null) {
                savedStateHandle[KEY_OUTGOING_RETRY_AT] = System.currentTimeMillis() + error.retryAfterMillis
            }
            retryOperation = operation
            mutableState.value = mutableState.value.copy(error = error, retryAvailable = true)
        }

        private fun recoveryCoolingDown(): Boolean {
            val deadline = savedStateHandle.get<Long>(KEY_OUTGOING_RETRY_AT) ?: return false
            val remaining = deadline - System.currentTimeMillis()
            if (remaining <= 0 || mutableState.value.pendingOutgoing == null) return false
            mutableState.value =
                mutableState.value.copy(
                    error = AppError.RateLimited(remaining, "Kora is finishing the saved request. Please wait before checking again."),
                    retryAvailable = true,
                )
            return true
        }

        private fun clearFailure() {
            retryOperation = null
            mutableState.value = mutableState.value.copy(error = null, retryAvailable = false)
        }

        private fun messagePayload(
            content: String,
            quote: String?,
        ): String {
            val trimmed = content.trim()
            return if (quote.isNullOrBlank()) trimmed else "> ${quote.replace("\n", "\n> ")}\n\n$trimmed"
        }

        private fun saveBoardSelection(boardId: Int?) {
            savedStateHandle[KEY_BOARD_ID] = boardId
        }

        private fun stageSendRecovery(
            identity: DraftIdentity,
            purpose: KoraQuotePurpose,
        ): String? {
            if (purpose != KoraQuotePurpose.SendAuthorization) return null
            val id = UUID.randomUUID().toString()
            // Android may snapshot state as soon as the user backgrounds the activity.
            // Record the exact request before asynchronous preflight can outlive that snapshot.
            saveOutgoing(KoraOutgoingMessage(id, identity.content, identity.conversationId, identity.conversationId == null))
            savedStateHandle[KEY_DRAFT] = ""
            return id
        }

        private fun restorePreflightDraft(operation: QuoteOperationContext) {
            val id = operation.clientMessageId ?: return
            if (savedStateHandle.get<String>(KEY_OUTGOING_ID) != id || mutableState.value.pendingOutgoing != null) return
            clearSavedOutgoing()
            savedStateHandle[KEY_DRAFT] = mutableState.value.draft
        }

        private fun saveOutgoing(outgoing: KoraOutgoingMessage) {
            savedStateHandle[KEY_OUTGOING_ID] = outgoing.clientMessageId
            savedStateHandle[KEY_OUTGOING_CONTENT] = outgoing.content
            savedStateHandle[KEY_OUTGOING_CONVERSATION_ID] = outgoing.conversationId
            savedStateHandle[KEY_OUTGOING_IS_NEW] = outgoing.isNewConversation
            savedStateHandle[KEY_OUTGOING_FAILED] = outgoing.status == KoraOutgoingStatus.FAILED
        }

        private fun clearSavedOutgoing() {
            savedStateHandle[KEY_OUTGOING_RETRY_AT] = null
            savedStateHandle[KEY_OUTGOING_ID] = null
            savedStateHandle[KEY_OUTGOING_CONTENT] = null
            savedStateHandle[KEY_OUTGOING_CONVERSATION_ID] = null
            savedStateHandle[KEY_OUTGOING_IS_NEW] = null
            savedStateHandle[KEY_OUTGOING_FAILED] = null
        }

        private fun retireAcknowledgedOutgoing(pending: PendingSend) {
            if (savedStateHandle.get<String>(KEY_OUTGOING_ID) == pending.clientMessageId &&
                savedStateHandle.get<Long>(KEY_OUTGOING_CONVERSATION_ID) == pending.conversation?.id
            ) {
                clearSavedOutgoing()
            }
        }

        private fun invalidateConversationOperations() {
            boardChoices?.close()
            cancelTaskNavigation()
            quoteGeneration.advance()
            sendGeneration.advance()
            actionGeneration.advance()
            deleteGeneration.advance()
        }

        private fun invalidateNonDeleteOperations() {
            cancelTaskNavigation()
            refreshGeneration.advance()
            boardRefreshGeneration.advance()
            loadGeneration.advance()
            quoteGeneration.advance()
            sendGeneration.advance()
            actionGeneration.advance()
        }

        private fun invalidateAllOperations() {
            invalidateNonDeleteOperations()
            deleteGeneration.advance()
            creditRefreshGeneration.advance()
            availabilityGeneration.advance()
        }

        private fun owns(
            workspaceId: Int,
            workspaceToken: Long,
        ): Boolean = workspaceGeneration.owns(workspaceToken) && mutableState.value.workspaceId == workspaceId

        private fun ownsRefresh(
            workspaceId: Int,
            workspaceToken: Long,
            refreshToken: Long,
        ): Boolean = owns(workspaceId, workspaceToken) && refreshGeneration.owns(refreshToken)

        private fun ownsCreditRefresh(
            workspaceId: Int,
            workspaceToken: Long,
            refreshToken: Long,
        ): Boolean = owns(workspaceId, workspaceToken) && creditRefreshGeneration.owns(refreshToken)

        private fun ownsLoad(
            workspaceId: Int,
            workspaceToken: Long,
            loadToken: Long,
        ): Boolean = owns(workspaceId, workspaceToken) && loadGeneration.owns(loadToken)

        private fun ownsSend(
            workspaceId: Int,
            workspaceToken: Long,
            sendToken: Long,
        ): Boolean = owns(workspaceId, workspaceToken) && sendGeneration.owns(sendToken)

        private fun ownsAction(context: KoraActionContext): Boolean =
            owns(context.workspaceId, context.workspaceToken) &&
                actionGeneration.owns(context.actionToken) &&
                mutableState.value.current?.id == context.conversationId

        private fun ownsDelete(
            workspaceId: Int,
            workspaceToken: Long,
            deleteToken: Long,
        ): Boolean = owns(workspaceId, workspaceToken) && deleteGeneration.owns(deleteToken)

        private companion object {
            const val MAX_QUOTE_LENGTH = 2_000
            const val KEY_WORKSPACE_ID = "kora.workspaceId"
            const val KEY_BOARD_ID = "kora.boardId"
            const val KEY_CONVERSATION_ID = "kora.conversationId"
            const val KEY_DRAFT = "kora.draft"
            const val KEY_OUTGOING_ID = "kora.outgoing.id"
            const val KEY_OUTGOING_CONTENT = "kora.outgoing.content"
            const val KEY_OUTGOING_CONVERSATION_ID = "kora.outgoing.conversationId"
            const val KEY_OUTGOING_IS_NEW = "kora.outgoing.isNew"
            const val KEY_OUTGOING_FAILED = "kora.outgoing.failed"
            const val KEY_OUTGOING_RETRY_AT = "kora.outgoing.retryAt"
        }
    }

private fun restoredOutgoingMessage(savedStateHandle: SavedStateHandle): KoraOutgoingMessage? {
    val id = savedStateHandle.get<String>("kora.outgoing.id")?.takeIf(String::isNotBlank) ?: return null
    val content = savedStateHandle.get<String>("kora.outgoing.content")?.takeIf(String::isNotBlank) ?: return null
    val conversationId = savedStateHandle.get<Long>("kora.outgoing.conversationId")
    return KoraOutgoingMessage(
        clientMessageId = id,
        content = content,
        conversationId = conversationId,
        isNewConversation = savedStateHandle.get<Boolean>("kora.outgoing.isNew") ?: false,
        status = if (conversationId == null) KoraOutgoingStatus.NEEDS_REVIEW else KoraOutgoingStatus.FAILED,
    )
}

private fun canReadNewerMessages(state: KoraUiState): Boolean =
    state.messageHasNewer && !state.busy && !state.messageLoading && !state.messageRefreshRequired

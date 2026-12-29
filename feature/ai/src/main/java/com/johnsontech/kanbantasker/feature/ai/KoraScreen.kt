@file:Suppress("FunctionNaming")

package com.johnsontech.kanbantasker.feature.ai

import com.johnsontech.kanbantasker.core.designsystem.LocalCommerceVisible
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.outlined.AddComment
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.FormatQuote
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.johnsontech.kanbantasker.core.model.AiConversationMessage
import com.johnsontech.kanbantasker.core.ui.BoardChoiceActions
import com.johnsontech.kanbantasker.core.ui.OperationErrorActions
import com.johnsontech.kanbantasker.core.ui.OperationErrorBanner
import com.johnsontech.kanbantasker.core.ui.OperationErrorSnackbarEffect
import com.johnsontech.kanbantasker.core.ui.RecoveryActionLabel
import com.johnsontech.kanbantasker.core.ui.WorkspaceChoiceActions

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun KoraConversationScreen(
    state: KoraUiState,
    actions: KoraActions,
    navigation: KoraConversationNavigation,
    modifier: Modifier = Modifier,
) {
    val snackbarHostState = remember { SnackbarHostState() }
    var showCapabilities by remember { mutableStateOf(false) }
    val loadedError = regionalKoraError(state.error, state.regionalAvailability).takeIf { state.current != null || !state.loading }
    OperationErrorSnackbarEffect(
        error = loadedError,
        hostState = snackbarHostState,
        actions = OperationErrorActions(retry = actions.retry, viewPlans = navigation.viewPlans),
        onConsumed = { captured -> if (state.error === captured) actions.dismissError() },
    )
    Scaffold(
        modifier,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            KoraTopBar(
                state = state,
                actions = actions,
                navigation = navigation,
                onShowCapabilities = { showCapabilities = true },
            )
        },
    ) { padding ->
        ConversationDetail(
            state,
            actions.copy(reviewHistory = navigation.openLibrary),
            navigation.viewPlans,
            Modifier.fillMaxSize().padding(padding),
        )
    }
    DeleteConfirmation(state, actions)
    if (showCapabilities) KoraCapabilitiesSheet(onDismiss = { showCapabilities = false })
    if (state.workspaceSelectorVisible) {
        KoraWorkspaceSelectionSheet(state, actions)
    }
    if (state.boardChoices?.visible == true) KoraBoardSelectionSheet(state, actions)
}

data class KoraConversationNavigation(
    val back: () -> Unit,
    val newConversation: () -> Unit,
    val viewPlans: () -> Unit = {},
    val openLibrary: () -> Unit = back,
)

data class KoraActions(
    val newConversation: () -> Unit,
    val reviewHistory: () -> Unit = {},
    val openWorkspaceSelector: () -> Unit = {},
    val dismissWorkspaceSelector: () -> Unit = {},
    val selectWorkspace: (Int) -> Unit = {},
    val selectBoard: (Int?) -> Unit = {},
    val updateDraft: (String) -> Unit = {},
    val estimate: () -> Unit = {},
    val send: () -> Unit,
    val quote: (String) -> Unit,
    val clearQuote: () -> Unit,
    val executeAction: (Long) -> Unit,
    val requestDeleteCurrent: () -> Unit,
    val dismissDelete: () -> Unit = {},
    val confirmDelete: () -> Unit = {},
    val copyText: (String) -> Unit = {},
    val reportResponse: (AiConversationMessage) -> Unit = {},
    val openLink: (String, Long?) -> Unit = { _, _ -> },
    val retry: () -> Unit,
    val refresh: () -> Unit,
    val refreshCredits: () -> Unit = {},
    val dismissError: () -> Unit = {},
    val loadOlderMessages: () -> Unit = {},
    val loadNewerMessages: () -> Unit = {},
    val observeMessageViewport: (KoraHistoryViewport) -> Unit = {},
    val resumePendingActions: () -> Unit = {},
    val workspaceChoices: WorkspaceChoiceActions = WorkspaceChoiceActions(),
    val boardChoices: BoardChoiceActions = BoardChoiceActions(),
    val openBoardChoices: () -> Unit = {},
    val closeBoardChoices: () -> Unit = {},
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun KoraTopBar(
    state: KoraUiState,
    actions: KoraActions,
    navigation: KoraConversationNavigation,
    onShowCapabilities: () -> Unit,
) {
    var overflowExpanded by remember { mutableStateOf(false) }
    TopAppBar(
        title = { Text("Kora") },
        navigationIcon = {
            IconButton(onClick = navigation.back) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
            }
        },
        actions = {
            IconButton(onClick = navigation.openLibrary) {
                Icon(Icons.Outlined.ChatBubbleOutline, "Chat history")
            }
            IconButton(onClick = onShowCapabilities) {
                Icon(Icons.AutoMirrored.Outlined.HelpOutline, "What Kora can do")
            }
            IconButton(onClick = navigation.newConversation, enabled = !state.busy) {
                Icon(Icons.Outlined.AddComment, "New conversation")
            }
            if (state.current != null) {
                IconButton(onClick = { overflowExpanded = true }, enabled = !state.busy) {
                    Icon(Icons.Outlined.MoreVert, "More conversation actions")
                }
                DropdownMenu(expanded = overflowExpanded, onDismissRequest = { overflowExpanded = false }) {
                    DropdownMenuItem(
                        text = { Text("Delete conversation") },
                        leadingIcon = { Icon(Icons.Outlined.Delete, contentDescription = null) },
                        onClick = {
                            overflowExpanded = false
                            actions.requestDeleteCurrent()
                        },
                    )
                }
            }
        },
    )
}

@Composable
private fun ConversationDetail(
    state: KoraUiState,
    actions: KoraActions,
    onViewPlans: () -> Unit,
    modifier: Modifier,
) {
    val messages = state.current?.messages.orEmpty()
    val listState = rememberLazyListState()
    val visibleError = regionalKoraError(state.error, state.regionalAvailability)
    val leadingItems =
        1 + (if (visibleError != null) 1 else 0) + (if (state.messageCursor != null || state.messageRefreshRequired) 1 else 0)
    KoraHistoryViewportEffect(
        listState,
        KoraHistoryViewportState(
            owner = "${state.workspaceId}:${state.current?.id}:${state.messageReaderGeneration}",
            ids = messages.map { it.id },
            publication = state.messagePublication,
            loading = state.busy || state.messageLoading || state.messageRefreshRequired,
            hasEarlier = state.messageCursor != null,
            hasLater = state.messageHasNewer,
            leadingItems = leadingItems,
            restore = state.messageViewport,
            generation = state.messageReaderGeneration,
        ),
        KoraHistoryViewportActions(actions.observeMessageViewport, actions.loadOlderMessages, actions.loadNewerMessages),
    )
    KoraNewestTranscriptScrollEffect(listState, state)
    Column(modifier) {
        LazyColumn(
            state = listState,
            modifier =
                Modifier
                    .weight(1f)
                    .padding(horizontal = 12.dp)
                    .testTag("kora-transcript"),
            contentPadding = PaddingValues(top = 8.dp, bottom = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            conversationTranscript(state, messages, actions, onViewPlans)
        }
        if (state.openingTask) {
            Text("Opening task…", modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
        }
        MessageComposer(state, actions, onViewPlans)
    }
}

private fun LazyListScope.conversationTranscript(
    state: KoraUiState,
    messages: List<AiConversationMessage>,
    actions: KoraActions,
    onViewPlans: () -> Unit,
) {
    item(key = "context") {
        Column {
            KoraContextHeader(state, actions, Modifier.testTag("kora-context"))
            Spacer(Modifier.height(6.dp))
        }
    }
    if (state.current == null && state.pendingOutgoing == null) {
        item(key = "new-chat-intro") {
            NewChatIntroduction { prompt ->
                actions.updateDraft(prompt)
                actions.send()
            }
        }
    }
    regionalKoraError(state.error, state.regionalAvailability)?.let { error -> item { KoraErrorFeedback(error, actions, onViewPlans) } }
    olderMessages(state, actions)
    items(messages, key = AiConversationMessage::id) { message -> MessageBubble(message, actions) }
    transcriptContinuation(state, actions)
    transcriptPendingWork(state, actions)
}

private fun LazyListScope.transcriptContinuation(
    state: KoraUiState,
    actions: KoraActions,
) {
    if (state.messageHasNewer) {
        item(key = "newer-messages") {
            TextButton(
                onClick = actions.loadNewerMessages,
                enabled = !state.busy && !state.messageLoading && !state.messageRefreshRequired,
            ) {
                Text("Load newer messages")
            }
        }
    }
    if (state.acknowledgedMessages.isNotEmpty()) {
        item(key = "acknowledged-heading") { Text("Saved exchange · refreshing history") }
        items(state.acknowledgedMessages, key = { "acknowledged-${it.id}" }) { message -> MessageBubble(message, actions) }
    }
    pendingActionBatch(state, actions)
}

private fun LazyListScope.pendingActionBatch(
    state: KoraUiState,
    actions: KoraActions,
) {
    if (state.pendingActionCount != null && state.pendingActionCount > 0) {
        item(key = "pending-action-batch") {
            Column {
                Text("${state.pendingActionCount} pending or unresolved auto actions")
                state.pendingActions.forEach { ActionButton(it, actions.executeAction) }
                TextButton(
                    onClick = actions.resumePendingActions,
                    enabled =
                        !state.busy && !state.messageLoading && !state.messageRefreshRequired,
                ) {
                    Text(if (state.pendingActionCursor == null) "Refresh action status" else "Review more actions")
                }
            }
        }
    }
}

private fun LazyListScope.transcriptPendingWork(
    state: KoraUiState,
    actions: KoraActions,
) {
    state.pendingOutgoing?.let { outgoing ->
        item(key = "pending-${outgoing.clientMessageId}") { PendingMessageBubble(outgoing, actions) }
    }
    if (state.pendingOutgoing != null && state.sending) {
        item(key = "working") { KoraWorkingIndicator(applyingActions = false) }
    } else if (state.applyingActions) {
        item(key = "applying-actions") { KoraWorkingIndicator(applyingActions = true) }
    }
}

@Composable
private fun NewChatIntroduction(onPrompt: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("What should we plan?", style = MaterialTheme.typography.titleLarge)
        Text(
            "Ask Kora about due work, overloaded columns, next steps, or draft board changes for review.",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        KORA_STARTER_PROMPTS.forEach { prompt ->
            OutlinedButton(
                onClick = { onPrompt(prompt) },
                modifier = Modifier.fillMaxWidth(),
            ) { Text(prompt, Modifier.weight(1f)) }
        }
    }
}

@Composable
private fun KoraWorkingIndicator(applyingActions: Boolean) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        CircularProgressIndicator(Modifier.padding(8.dp))
        Text(
            if (applyingActions) "Applying Kora actions…" else "Kora is working…",
            Modifier.padding(vertical = 16.dp),
        )
    }
}

@Composable
private fun PendingMessageBubble(
    message: KoraOutgoingMessage,
    actions: KoraActions,
) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        Card(Modifier.fillMaxWidth(.88f)) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("You", style = MaterialTheme.typography.labelMedium)
                MarkdownMessage(
                    markdown = message.content,
                    onOpenLink = { actions.openLink(it, null) },
                    onCopyCode = actions.copyText,
                )
                if (message.status == KoraOutgoingStatus.FAILED) {
                    Text("Send not confirmed", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelMedium)
                    Row {
                        TextButton(onClick = actions.retry) { RecoveryActionLabel("Retry") }
                        TextButton(onClick = { actions.copyText(message.content) }) { Text("Copy") }
                    }
                } else if (message.status == KoraOutgoingStatus.NEEDS_REVIEW) {
                    Text("We couldn't confirm whether this conversation was created. Check your chat history before trying again.")
                    TextButton(onClick = actions.reviewHistory) { Text("Review chat history") }
                }
            }
        }
    }
}

private val KORA_STARTER_PROMPTS =
    listOf(
        "What is due today?",
        "Summarize this board.",
        "Plan my week from my current tasks.",
        "Find high-priority work that needs attention.",
    )

@Composable
private fun KoraErrorFeedback(
    error: com.johnsontech.kanbantasker.core.common.AppError,
    actions: KoraActions,
    onViewPlans: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        OperationErrorBanner(
            error = error,
            actions = OperationErrorActions(retry = actions.retry, viewPlans = onViewPlans),
        )
        TextButton(onClick = actions.dismissError) { Text("Dismiss") }
    }
}

@Composable
private fun MessageBubble(
    message: AiConversationMessage,
    actions: KoraActions,
) {
    val user = message.role.equals("user", true)
    val content = message.displayContent()
    Row(
        Modifier.fillMaxWidth().testTag("kora-message-${message.id}"),
        horizontalArrangement = if (user) Arrangement.End else Arrangement.Start,
    ) {
        Card(Modifier.fillMaxWidth(.88f)) {
            Column(Modifier.padding(12.dp)) {
                Text(if (user) "You" else "Kora", style = MaterialTheme.typography.labelMedium)
                MarkdownMessage(
                    markdown = content,
                    modifier = Modifier.padding(top = 6.dp),
                    onOpenLink = { actions.openLink(it, message.id) },
                    onCopyCode = actions.copyText,
                )
                if (LocalCommerceVisible.current && !user && message.chargedCredits != null) {
                    Text(
                        "${message.chargedCredits} credits used",
                        modifier = Modifier.padding(top = 6.dp),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Row {
                    IconButton(onClick = { actions.copyText(content) }) {
                        Icon(Icons.Outlined.ContentCopy, "Copy message")
                    }
                    IconButton(onClick = { actions.quote(content) }) {
                        Icon(Icons.Outlined.FormatQuote, "Quote message")
                    }
                    message.actions
                        .filterNot { it.hasDisplayableReadResult() }
                        .forEach { ActionButton(it, actions.executeAction) }
                }
                if (message.role.equals("assistant", true)) {
                    TextButton(onClick = { actions.reportResponse(message) }) { Text("Report response") }
                }
            }
        }
    }
}

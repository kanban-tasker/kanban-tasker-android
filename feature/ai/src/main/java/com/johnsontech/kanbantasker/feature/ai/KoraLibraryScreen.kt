@file:Suppress("FunctionNaming")

package com.johnsontech.kanbantasker.feature.ai

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.AddComment
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.johnsontech.kanbantasker.core.model.AiConversationSummary
import com.johnsontech.kanbantasker.core.ui.LoadingState
import com.johnsontech.kanbantasker.core.ui.OperationErrorActions
import com.johnsontech.kanbantasker.core.ui.OperationErrorBanner
import com.johnsontech.kanbantasker.core.ui.RecoveryActionLabel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun KoraLibraryScreen(
    state: KoraLibraryUiState,
    actions: KoraLibraryActions,
    onBack: () -> Unit,
    onViewPlans: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var fabHeightPx by remember { mutableIntStateOf(0) }
    val actionClearance = with(LocalDensity.current) { fabHeightPx.toDp() }.coerceAtLeast(56.dp) + 32.dp
    Scaffold(
        modifier = modifier,
        topBar = { KoraLibraryTopBar(state, actions, onBack) },
        floatingActionButton = {
            if (!state.deleting && !(state.loading && state.conversations.isEmpty())) {
                ExtendedFloatingActionButton(
                    onClick = actions.newConversation,
                    modifier = Modifier.testTag("kora-new-chat").onSizeChanged { fabHeightPx = it.height },
                    icon = { Icon(Icons.Outlined.AddComment, contentDescription = "New chat") },
                    text = { Text("New chat") },
                )
            }
        },
    ) { padding ->
        KoraLibraryContent(state, actions, onViewPlans, actionClearance, Modifier.padding(padding))
    }
    KoraLibraryDeleteDialog(state, actions)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun KoraLibraryTopBar(
    state: KoraLibraryUiState,
    actions: KoraLibraryActions,
    onBack: () -> Unit,
) {
    TopAppBar(
        title = { Text("Kora chats") },
        navigationIcon = {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back") }
        },
        actions = {
            if (state.conversations.isNotEmpty()) {
                TextButton(
                    onClick = { if (actions.admitWindow(state)) actions.requestDeleteAll() },
                    enabled = !state.deleting,
                ) { Text("Delete all") }
            }
        },
    )
}

@Composable
private fun KoraLibraryContent(
    state: KoraLibraryUiState,
    actions: KoraLibraryActions,
    onViewPlans: () -> Unit,
    actionClearance: Dp,
    modifier: Modifier,
) {
    if (state.loading && state.conversations.isEmpty()) {
        LoadingState("Loading Kora chats", modifier)
        return
    }
    if (state.conversations.isEmpty() && state.error == null) {
        Column(modifier.padding(bottom = actionClearance)) {
            if (state.regionalAvailability?.available != true) {
                Text(state.regionalAvailability?.message ?: "Checking Kora regional availability…", Modifier.padding(16.dp))
            }
            KoraLibraryEmptyState(Modifier.weight(1f))
        }
        return
    }
    val list = rememberLazyListState()
    val leadingItems = libraryLeadingItems(state)
    KoraHistoryViewportEffect(
        list,
        KoraHistoryViewportState(
            owner = "${state.workspaceId}:${state.readerGeneration}",
            ids = state.conversations.map { it.id },
            publication = state.publication,
            loading = state.refreshing || state.deleting || state.error != null,
            hasEarlier = state.hasNewer,
            hasLater = state.nextCursor != null,
            leadingItems = leadingItems,
            restore = state.viewport,
            generation = state.readerGeneration,
        ),
        KoraHistoryViewportActions(actions.observeViewport, actions.loadNewer, actions.loadMore),
    )
    LazyColumn(
        state = list,
        modifier = modifier.fillMaxSize().padding(horizontal = 16.dp).testTag("kora-chat-list"),
        contentPadding = PaddingValues(top = 8.dp, bottom = actionClearance),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        libraryRows(state, actions, onViewPlans)
    }
}

private fun libraryLeadingItems(state: KoraLibraryUiState): Int =
    (if (regionalKoraError(state.error, state.regionalAvailability) != null) 1 else 0) +
        (if (state.regionalAvailability?.available != true) 1 else 0) + 1 + (if (state.hasNewer) 1 else 0)

private fun LazyListScope.libraryRows(
    state: KoraLibraryUiState,
    actions: KoraLibraryActions,
    onViewPlans: () -> Unit,
) {
    if (state.regionalAvailability?.available != true) {
        item(key = "region") {
            Text(state.regionalAvailability?.message ?: "Checking Kora regional availability…")
        }
    }
    regionalKoraError(state.error, state.regionalAvailability)?.let { error ->
        item(key = "error") {
            Column {
                OperationErrorBanner(
                    error = error,
                    actions = OperationErrorActions(retry = actions.refresh, viewPlans = onViewPlans),
                )
                TextButton(onClick = actions.dismissError) { Text("Dismiss") }
            }
        }
    }
    libraryConversations(state, actions)
    if (state.nextCursor != null || state.refreshRequired) {
        item(key = "load-more") {
            KoraLibraryPagingAction(state, actions)
        }
    }
}

private fun LazyListScope.libraryConversations(
    state: KoraLibraryUiState,
    actions: KoraLibraryActions,
) {
    if (state.conversations.isNotEmpty()) {
        item(key = "heading") {
            Text(
                "Recent chats · ${state.conversations.size} shown${state.totalCount?.let { " of $it" }.orEmpty()}",
                style = MaterialTheme.typography.titleMedium,
            )
        }
        if (state.hasNewer) {
            item(key = "newer") {
                TextButton(onClick = actions.loadNewer, enabled = !state.refreshing && !state.deleting && state.error == null) {
                    Text("Load newer chats")
                }
            }
        }
        items(state.conversations, key = AiConversationSummary::id) { conversation ->
            KoraConversationRow(
                conversation,
                { id -> if (actions.admitRow(state, id)) actions.openOwned(state, id) },
                { row -> if (actions.admitRow(state, row.id)) actions.requestDelete(row) },
                libraryRowEnabled(state),
            )
        }
    }
}

@Composable
private fun KoraLibraryPagingAction(
    state: KoraLibraryUiState,
    actions: KoraLibraryActions,
) {
    TextButton(
        onClick = actions.loadMore,
        enabled = !state.refreshing && !state.deleting && !state.continuationPaused && state.error == null,
    ) { Text(if (state.refreshing) "Loading chats..." else "Load older chats") }
    if (state.refreshRequired) {
        TextButton(onClick = actions.refresh, enabled = !state.refreshing && !state.deleting) { RecoveryActionLabel("Retry") }
    }
}

@Composable
private fun KoraLibraryEmptyState(modifier: Modifier) {
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(Icons.Outlined.ChatBubbleOutline, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Text("No chats yet", Modifier.padding(top = 16.dp), style = MaterialTheme.typography.titleMedium)
        Text(
            "Start a conversation with Kora.",
            Modifier.padding(top = 8.dp),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun KoraLibraryDeleteDialog(
    state: KoraLibraryUiState,
    actions: KoraLibraryActions,
) {
    val target = state.pendingDelete ?: return
    AlertDialog(
        onDismissRequest = { if (actions.admitDelete(state)) actions.dismissDelete() },
        title = { Text(if (target is KoraLibraryDeleteTarget.All) "Delete all Kora history?" else "Delete chat?") },
        text = { Text(deleteDescription(target)) },
        confirmButton = {
            TextButton(onClick = { if (actions.admitDelete(state)) actions.confirmDelete() }, enabled = !state.deleting) {
                Text(if (state.deleting) "Deleting…" else "Delete")
            }
        },
        dismissButton = {
            TextButton(onClick = { if (actions.admitDelete(state)) actions.dismissDelete() }, enabled = !state.deleting) { Text("Cancel") }
        },
    )
}

private fun deleteDescription(target: KoraLibraryDeleteTarget): String =
    when (target) {
        is KoraLibraryDeleteTarget.Conversation ->
            "\"${target.title.ifBlank { "Kora chat" }}\" will be removed from your history."
        KoraLibraryDeleteTarget.All -> "All saved Kora prompts and responses will be removed from your account."
    }

@Composable
private fun KoraConversationRow(
    conversation: AiConversationSummary,
    onOpen: (Long) -> Unit,
    onDelete: (AiConversationSummary) -> Unit,
    enabled: Boolean,
) {
    Card(
        modifier =
            Modifier
                .fillMaxWidth()
                .testTag("kora-chat-${conversation.id}")
                .clickable(enabled = enabled, role = Role.Button) { onOpen(conversation.id) },
    ) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 4.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(conversation.title.ifBlank { "Kora chat" }, style = MaterialTheme.typography.titleMedium)
                Text(
                    conversation.boardId?.let { "Board context $it" } ?: "All boards context",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(onClick = { onDelete(conversation) }, enabled = enabled) {
                Icon(Icons.Outlined.Delete, contentDescription = "Delete ${conversation.title.ifBlank { "Kora chat" }}")
            }
        }
    }
}

private fun libraryRowEnabled(state: KoraLibraryUiState): Boolean = !state.deleting && !state.refreshing && !state.refreshRequired

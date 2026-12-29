package com.johnsontech.kanbantasker.feature.ai

import com.johnsontech.kanbantasker.core.model.AiConversationSummary

data class KoraLibraryActions(
    val refresh: () -> Unit,
    val open: (Long) -> Unit,
    val newConversation: () -> Unit,
    val requestDelete: (AiConversationSummary) -> Unit,
    val requestDeleteAll: () -> Unit,
    val dismissDelete: () -> Unit,
    val confirmDelete: () -> Unit,
    val dismissError: () -> Unit,
    val loadMore: () -> Unit = {},
    val loadNewer: () -> Unit = {},
    val observeViewport: (KoraHistoryViewport) -> Unit = {},
    val admitWindow: (KoraLibraryUiState) -> Boolean = { true },
    val admitRow: (KoraLibraryUiState, Long) -> Boolean = { _, _ -> true },
    val admitDelete: (KoraLibraryUiState) -> Boolean = { true },
    val openOwned: (KoraLibraryUiState, Long) -> Unit = { _, id -> open(id) },
)

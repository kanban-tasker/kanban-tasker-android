package com.johnsontech.kanbantasker.feature.lists

import androidx.lifecycle.SavedStateHandle
import com.johnsontech.kanbantasker.core.domain.ListsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow

internal data class ListsEditorEnvironment(
    val repository: ListsRepository,
    val state: MutableStateFlow<ListsUiState>,
    val savedState: SavedStateHandle,
    val scope: CoroutineScope,
    val owned: OwnedListEditorAccess? = null,
)

package com.johnsontech.kanbantasker.feature.lists

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

internal class ListConversionStateStore(
    private val state: MutableStateFlow<ListsUiState>,
    private val savedState: ListConversionSavedState,
) {
    val uiState: ListsUiState
        get() = state.value

    val editor: ListConversionEditorState?
        get() = state.value.conversionEditor

    fun set(editor: ListConversionEditorState?) {
        state.update { it.copy(conversionEditor = editor) }
        savedState.persist(editor)
    }

    fun complete() {
        savedState.clear()
        state.update {
            it.copy(
                conversionEditor = null,
                conversionCompletionVersion = it.conversionCompletionVersion + 1,
            )
        }
    }
}

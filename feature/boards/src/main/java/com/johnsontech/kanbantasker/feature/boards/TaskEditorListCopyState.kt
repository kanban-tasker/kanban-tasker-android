package com.johnsontech.kanbantasker.feature.boards

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.model.ListCatalogItem

data class TaskEditorListCopyState(
    val visible: Boolean = false,
    val window: Long = 0,
    val query: String = "",
    val items: List<ListCatalogItem> = emptyList(),
    val totalCount: Int? = null,
    val loading: Boolean = false,
    val copying: Boolean = false,
    val unconfirmedCopy: Boolean = false,
    val canAcknowledgeCopy: Boolean = false,
    val hasMore: Boolean = false,
    val windowFull: Boolean = false,
    val requiresRefresh: Boolean = false,
    val error: AppError? = null,
)

internal val TaskEditorUiState.canCopyListDestination: Boolean
    get() {
        if (saving || lifecycleBusy) return false
        if (listCopy.loading || listCopy.requiresRefresh) return false
        return !listCopy.copying && !listCopy.unconfirmedCopy
    }

sealed interface TaskEditorListCopyAction {
    val window: Long

    data class Open(
        override val window: Long,
    ) : TaskEditorListCopyAction

    data class Search(
        override val window: Long,
        val query: String,
    ) : TaskEditorListCopyAction

    data class More(
        override val window: Long,
    ) : TaskEditorListCopyAction

    data class Start(
        override val window: Long,
    ) : TaskEditorListCopyAction

    data class Refresh(
        override val window: Long,
    ) : TaskEditorListCopyAction

    data class Close(
        override val window: Long,
    ) : TaskEditorListCopyAction

    data class Copy(
        override val window: Long,
        val listId: Int,
    ) : TaskEditorListCopyAction

    data class AcknowledgeDestinationChecked(
        override val window: Long,
    ) : TaskEditorListCopyAction
}

package com.johnsontech.kanbantasker.feature.lists

import com.johnsontech.kanbantasker.core.model.ListTagGroupKey
import com.johnsontech.kanbantasker.core.model.TaskListItem

sealed interface ListPagedAction {
    data class CatalogEdge(
        val session: ListPageSession,
        val publication: Long,
        val earlier: Boolean,
    ) : ListPagedAction

    data class WindowEdge(
        val target: ListPageTarget,
        val publication: Long,
        val earlier: Boolean,
        val group: ListTagGroupKey? = null,
    ) : ListPagedAction

    data class RememberGroup(
        val target: ListPageTarget,
        val group: ListTagGroupKey,
    ) : ListPagedAction

    data class Visible(
        val session: ListPageSession,
        val listIds: List<Int>,
    ) : ListPagedAction

    data class Catalog(
        val session: ListPageSession,
        val command: ListPageCommand,
    ) : ListPagedAction

    data class Window(
        val target: ListPageTarget,
        val command: ListPageCommand,
        val group: ListTagGroupKey? = null,
    ) : ListPagedAction

    data class ToggleGroup(
        val target: ListPageTarget,
        val group: ListTagGroupKey,
    ) : ListPagedAction

    data class RememberItem(
        val target: ListPageTarget,
        val itemId: Int,
        val group: ListTagGroupKey? = null,
    ) : ListPagedAction

    data class Move(
        val target: ListPageTarget,
        val itemId: Int,
        val direction: Int,
    ) : ListPagedAction

    data class ArchiveList(
        val target: ListPageTarget,
    ) : ListPagedAction

    data class ArchiveItem(
        val target: ListPageTarget,
        val itemId: Int,
    ) : ListPagedAction

    data class CompleteItem(
        val target: ListPageTarget,
        val itemId: Int,
        val completed: Boolean,
    ) : ListPagedAction

    data class EditList(
        val target: ListPageTarget,
    ) : ListPagedAction

    data class CreateItem(
        val target: ListPageTarget,
    ) : ListPagedAction

    data class EditItem(
        val target: ListPageTarget,
        val item: TaskListItem,
    ) : ListPagedAction

    data class ConvertItem(
        val target: ListPageTarget,
        val item: TaskListItem,
    ) : ListPagedAction
}

enum class ListPageCommand { MORE, REFRESH }

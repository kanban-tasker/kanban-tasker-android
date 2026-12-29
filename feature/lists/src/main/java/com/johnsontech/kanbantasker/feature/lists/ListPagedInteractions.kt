package com.johnsontech.kanbantasker.feature.lists

import com.johnsontech.kanbantasker.core.domain.ListWriteRepository
import com.johnsontech.kanbantasker.core.model.TaskList
import kotlinx.coroutines.CoroutineScope

internal class ListPagedInteractions(
    private val pages: ListsPagingController,
    writes: ListWriteRepository,
    scope: CoroutineScope,
    private val listEditor: (ListEditorAction) -> Unit,
    private val itemEditor: (ListItemEditorAction) -> Unit,
    private val conversion: (ListConversionAction) -> Unit,
) {
    private val mutations = ListPagedMutations(writes, pages, scope)
    val state = mutations.state

    fun action(action: ListPagedAction) {
        when (action) {
            is ListPagedAction.Visible -> pages.visible(action.session, action.listIds)
            is ListPagedAction.Catalog -> catalog(action)
            is ListPagedAction.Window -> window(action)
            is ListPagedAction.ToggleGroup -> pages.window(action.target)?.toggleGroup(action.group)
            is ListPagedAction.RememberItem -> pages.window(action.target)?.rememberItem(action.itemId, action.group)
            is ListPagedAction.Move -> pages.window(action.target)?.move(action.itemId, action.direction)
            else -> scrollOrSelected(action)
        }
    }

    private fun scrollOrSelected(action: ListPagedAction) {
        when (action) {
            is ListPagedAction.CatalogEdge -> pages.edge(action)
            is ListPagedAction.WindowEdge -> pages.window(action.target)?.edge(action)
            is ListPagedAction.RememberGroup -> pages.window(action.target)?.rememberGroup(action.group)
            else -> selected(action)
        }
    }

    fun clearError() = mutations.clearError()

    private fun catalog(action: ListPagedAction.Catalog) {
        when (action.command) {
            ListPageCommand.MORE -> pages.more(action.session)
            ListPageCommand.REFRESH -> if (pages.owns(action.session)) pages.refresh()
        }
    }

    private fun window(action: ListPagedAction.Window) {
        val window = pages.window(action.target) ?: return
        when (action.command) {
            ListPageCommand.MORE -> window.more(action.group)
            ListPageCommand.REFRESH -> window.refresh(action.group)
        }
    }

    private fun selected(action: ListPagedAction) {
        when (action) {
            is ListPagedAction.ArchiveList -> mutations.submit(action.target, ListPageMutation.ArchiveList)
            is ListPagedAction.ArchiveItem -> mutations.submit(action.target, ListPageMutation.ArchiveItem(action.itemId))
            is ListPagedAction.CompleteItem ->
                mutations.submit(
                    action.target,
                    ListPageMutation.CompleteItem(action.itemId, action.completed),
                )
            else -> editorSelection(action)
        }
    }

    private fun editorSelection(action: ListPagedAction) {
        when (action) {
            is ListPagedAction.EditList -> editList(action.target)
            is ListPagedAction.CreateItem ->
                if (valid(
                        action.target,
                    )
                ) {
                    itemEditor(ListItemEditorAction.OpenCreate(action.target.listId, action.target.session.owner))
                }
            is ListPagedAction.EditItem ->
                if (validItem(
                        action.target,
                        action.item.id,
                    )
                ) {
                    itemEditor(ListItemEditorAction.OpenEdit(action.item, action.target.session.owner))
                }
            is ListPagedAction.ConvertItem ->
                if (validItem(
                        action.target,
                        action.item.id,
                    )
                ) {
                    conversion(ListConversionAction.Open(action.target.listId, action.item, action.target.session.owner))
                }
            else -> Unit
        }
    }

    private fun editList(target: ListPageTarget) {
        if (!valid(target)) return
        val summary =
            pages.state.value.catalog.items
                .first { it.id == target.listId }
        // OwnedListEditors immediately reauthorizes the complete editable record by ID.
        listEditor(
            ListEditorAction.OpenEdit(
                TaskList(id = summary.id, workspaceId = summary.workspaceId, name = summary.name),
                target.session.owner,
            ),
        )
    }

    private fun valid(target: ListPageTarget): Boolean =
        pages.owns(target.session) &&
            pages.state.value.catalog.items
                .any { it.id == target.listId }

    private fun validItem(
        target: ListPageTarget,
        itemId: Int,
    ): Boolean {
        if (!valid(target)) return false
        val window = pages.state.value.windows[target.listId] ?: return false
        return window.items?.items?.any { it.id == itemId } == true ||
            window.groupItems.values.any { it.items.any { row -> row.id == itemId } }
    }
}

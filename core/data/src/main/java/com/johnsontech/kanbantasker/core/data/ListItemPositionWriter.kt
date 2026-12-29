package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.network.KanbanApiService
import com.johnsontech.kanbantasker.core.network.ListItemStepRequest

internal class ListItemPositionWriter(
    private val api: KanbanApiService,
) {
    private val capabilities = PagingCapabilitiesReader(api)

    suspend fun step(
        workspaceId: Int,
        listId: Int,
        itemId: Int,
        direction: Int,
        collectionVersion: String,
    ) {
        require(workspaceId > 0 && listId > 0 && itemId > 0)
        require(direction == -1 || direction == 1)
        require(collectionVersion.isNotBlank() && collectionVersion != "legacy")
        check(capabilities.supports("list-item-step", "list-item-position")) { "Safe item movement is unavailable on this server." }
        val result = api.stepListItem(workspaceId, listId, itemId, ListItemStepRequest(direction, collectionVersion))
        require(result.id == itemId && result.listId == listId)
        require(result.workspaceId == null || result.workspaceId == workspaceId)
    }
}

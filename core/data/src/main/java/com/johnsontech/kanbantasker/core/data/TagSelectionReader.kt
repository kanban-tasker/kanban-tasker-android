package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.model.SelectedTag
import com.johnsontech.kanbantasker.core.model.TagSelection
import com.johnsontech.kanbantasker.core.network.KanbanApiService
import com.johnsontech.kanbantasker.core.network.TagSelectionRequestWire

internal class TagSelectionReader(
    private val api: KanbanApiService,
) {
    suspend fun read(
        workspaceId: Int,
        names: Set<String>,
    ): TagSelection {
        val text = names.joinToString(",")
        require(workspaceId > 0 && names.isNotEmpty() && text.length <= MAX_SELECTION_TEXT)
        require(names.all { it.isNotBlank() && it == it.trim() && ',' !in it })
        val response = api.tagSelection(workspaceId, TagSelectionRequestWire(text))
        require(response.collectionVersion.isNotBlank())
        require(response.items.map { it.name }.toSet() == names && response.items.size == names.size)
        response.items.mapNotNull { it.selected }.forEach { tag ->
            require(tag.id > 0 && tag.workspaceId == workspaceId)
        }
        return TagSelection(response.collectionVersion, response.items.map { SelectedTag(it.name, it.selected) })
    }

    companion object {
        const val MAX_SELECTION_TEXT = 2000
    }
}

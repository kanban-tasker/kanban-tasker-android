package com.johnsontech.kanbantasker.core.domain

import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.ListCardPageQuery
import com.johnsontech.kanbantasker.core.model.ListCatalogPage
import com.johnsontech.kanbantasker.core.model.ListItemPage
import com.johnsontech.kanbantasker.core.model.ListItemPageQuery
import com.johnsontech.kanbantasker.core.model.TaskList
import com.johnsontech.kanbantasker.core.model.TaskListItem
import kotlinx.coroutines.flow.Flow

interface ListReadRepository {
    val collectionOwner: Flow<CollectionOwner?>

    /** All configured active cards, with item filters and complete workspace match counts. */
    suspend fun cards(
        owner: CollectionOwner,
        query: ListCardPageQuery,
        cursor: String?,
    ): Outcome<ListCatalogPage>

    @Suppress("LongParameterList") // Explicit owner, cursor-bound discovery and opt-in archive scope.
    suspend fun lists(
        owner: CollectionOwner,
        workspaceId: Int,
        query: String,
        cursor: String?,
        anchorListId: Int? = null,
        includeArchived: Boolean = false,
    ): Outcome<ListCatalogPage>

    /** Full editable metadata, without implying that items have been loaded. */
    suspend fun metadata(
        owner: CollectionOwner,
        workspaceId: Int,
        listId: Int,
    ): Outcome<TaskList>

    suspend fun items(
        owner: CollectionOwner,
        query: ListItemPageQuery,
        cursor: String?,
    ): Outcome<ListItemPage>

    suspend fun item(
        owner: CollectionOwner,
        workspaceId: Int,
        listId: Int,
        itemId: Int,
    ): Outcome<TaskListItem>
}

package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.model.KanbanTask
import com.johnsontech.kanbantasker.core.network.CollectionPageWire
import com.johnsontech.kanbantasker.core.network.TaskCatalogItemWire

internal fun List<KanbanTask>.asTaskMetadataPage(): CollectionPageWire<TaskCatalogItemWire> =
    CollectionPageWire(
        items =
            map { task ->
                TaskCatalogItemWire(
                    task.id,
                    task.boardId,
                    task.title,
                    task.category,
                    task.positionKey,
                    task.isArchived,
                    task.effectiveChecklistCount,
                    task.effectiveCompletedChecklistCount,
                    task.copy(description = task.description.orEmpty()),
                )
            },
        collectionVersion = "1",
    )

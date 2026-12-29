package com.johnsontech.kanbantasker.feature.ai

import com.johnsontech.kanbantasker.core.model.AiWorkspaceContext
import com.johnsontech.kanbantasker.core.model.AiWorkspaceSnapshot

/** Only older servers use complete board snapshots; new context keeps the server's order. */
internal fun AiWorkspaceContext.modelSnapshot(): AiWorkspaceSnapshot {
    authoritative?.let { return it }
    val active = boards.flatMap { it.tasks }.filter { !it.isArchived && it.archivedAt == null }
    val selected = active.sortedWith(compareBy({ it.dueAt == null }, { it.dueAt })).take(200)
    return AiWorkspaceSnapshot(
        boards =
            boards.map { snapshot ->
                AiWorkspaceSnapshot.ContextBoard(
                    snapshot.board.id,
                    snapshot.board.name,
                    snapshot.columns.sortedBy { it.position }.map { it.columnName },
                )
            },
        tasks =
            selected.map { task ->
                AiWorkspaceSnapshot.ContextTask(
                    task.id,
                    task.boardId,
                    task.title,
                    task.category,
                    task.effectivePriority,
                    task.dueAt,
                    task.tags.orEmpty(),
                    task.activityEntries,
                )
            },
        activeTaskCount = active.size.toLong(),
    )
}

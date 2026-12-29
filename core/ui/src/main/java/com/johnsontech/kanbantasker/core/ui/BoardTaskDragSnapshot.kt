@file:Suppress("FunctionNaming")

package com.johnsontech.kanbantasker.core.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import com.johnsontech.kanbantasker.core.model.BoardTaskSummary
import com.johnsontech.kanbantasker.core.model.TaskTag

/** Immutable appearance captured at pickup, independent of the source column's lifetime. */
data class BoardTaskDragSnapshot(
    val presentation: TaskCardPresentation,
    val checklistKey: InlineChecklistKey?,
    val checklist: InlineChecklistState?,
)

@Composable
fun boardTaskDragSnapshotFactory(tags: List<TaskTag>): (BoardTaskSummary) -> BoardTaskDragSnapshot {
    val preferences = LocalTaskDisplayPreferences.current
    val workspace = LocalBoardTaskWorkspace.current
    val checklist = inlineChecklistSnapshotReader()
    return { task ->
        val key =
            workspace
                ?.let { InlineChecklistKey(it, task.boardId, task.id) }
                ?.takeIf { preferences.boardDetailed && task.stepCount > 0 }
        val captured = key?.let { checklist(it) ?: InlineChecklistState() }
        BoardTaskDragSnapshot(
            BoardTaskCardPresentationPolicy
                .present(
                    task,
                    TaskCardPresentationOptions(TaskCardContextVariant.BOARD, tagCatalog = tags, useCatalogTagColors = tags.isNotEmpty()),
                ).copy(descriptionLines = if (preferences.boardDetailed) preferences.boardDescriptionLines else 0),
            key,
            captured?.copy(steps = captured.steps.toList()),
        )
    }
}

@Composable
fun BoardTaskDragCard(
    snapshot: BoardTaskDragSnapshot,
    modifier: Modifier = Modifier,
) {
    RichTaskCard(
        snapshot.presentation,
        TaskSummaryCardActions(open = {}, openOverflow = {}),
        modifier.clearAndSetSemantics { },
        inlineChecklist =
            snapshot.checklist?.let { state ->
                { InlineChecklistContent(state, requireNotNull(snapshot.checklistKey), {}, {}) }
            },
    )
}

@file:Suppress("FunctionNaming")

package com.johnsontech.kanbantasker.core.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.johnsontech.kanbantasker.core.model.BoardTaskSummary

@Composable
fun BoardTaskSummaryCard(
    task: BoardTaskSummary,
    actions: TaskSummaryCardActions,
    modifier: Modifier = Modifier,
    options: TaskSummaryCardOptions = TaskSummaryCardOptions(),
) {
    val preferences = LocalTaskDisplayPreferences.current
    val checklistKey = LocalBoardTaskWorkspace.current?.let { InlineChecklistKey(it, task.boardId, task.id) }
    RichTaskCard(
        presentation =
            BoardTaskCardPresentationPolicy
                .present(
                    task,
                    TaskCardPresentationOptions(
                        options.variant,
                        options.tagCatalog,
                        options.useCatalogTagColors,
                    ),
                ).copy(descriptionLines = if (preferences.boardDetailed) preferences.boardDescriptionLines else 0),
        actions = actions,
        modifier = modifier,
        inlineChecklist =
            if (preferences.boardDetailed && checklistKey != null && task.stepCount > 0) {
                { InlineChecklist(checklistKey, actions.open, task.stepCount to task.completedStepCount) }
            } else {
                null
            },
    )
}

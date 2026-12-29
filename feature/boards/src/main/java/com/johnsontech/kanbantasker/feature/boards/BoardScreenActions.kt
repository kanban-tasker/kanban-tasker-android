package com.johnsontech.kanbantasker.feature.boards

import com.johnsontech.kanbantasker.core.model.KanbanColumn

data class BoardNavigationActions(
    val back: () -> Unit,
    val openTask: (Int) -> Unit,
    val createTask: (String) -> Unit,
    val manageTags: () -> Unit,
    val viewPlans: () -> Unit,
)

data class BoardContentActions(
    val refresh: () -> Unit,
    val search: (String) -> Unit,
    val toggleArchived: () -> Unit,
    val sort: (BoardTaskSort) -> Unit,
    val selectColumn: (Int?) -> Unit,
    val toggleColumn: (Int) -> Unit,
    val moveTask: (BoardDropIntent) -> Unit,
    val showTaskReorder: (Int) -> Unit,
    val hideTaskReorder: () -> Unit,
    val dismissTaskOrderDiscard: () -> Unit,
    val discardTaskOrder: () -> Unit,
    val moveTaskInDraft: (Int, Int) -> Unit,
    val saveTaskOrder: () -> Unit,
    val clearError: () -> Unit,
    val taskOrderReads: TaskOrderReadActions = TaskOrderReadActions(),
    val reads: BoardReadActions = BoardReadActions(),
    val moveTargets: MoveTargetActions = MoveTargetActions(),
)

data class BoardColumnActions(
    val showManager: () -> Unit,
    val hideManager: () -> Unit,
    val create: () -> Unit,
    val edit: (KanbanColumn) -> Unit,
    val dismissEditor: () -> Unit,
    val updateName: (String) -> Unit,
    val updateWipLimit: (String) -> Unit,
    val updateCompleted: (Boolean) -> Unit,
    val updateArchive: (Boolean) -> Unit,
    val save: () -> Unit,
    val delete: (Int) -> Unit,
    val move: (Int, Int) -> Unit,
    val saveOrder: () -> Unit,
    val dismissOrderDiscard: () -> Unit,
    val discardOrder: () -> Unit,
    val reads: ColumnManagerReadActions = ColumnManagerReadActions(),
)

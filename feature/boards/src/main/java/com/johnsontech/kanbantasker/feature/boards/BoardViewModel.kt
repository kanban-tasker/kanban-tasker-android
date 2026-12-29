package com.johnsontech.kanbantasker.feature.boards

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.GenerationGuard
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.BoardCatalogRepository
import com.johnsontech.kanbantasker.core.domain.BoardColumnMutationRepository
import com.johnsontech.kanbantasker.core.domain.BoardColumnPageRepository
import com.johnsontech.kanbantasker.core.domain.BoardRepository
import com.johnsontech.kanbantasker.core.domain.BoardTaskMoveRepository
import com.johnsontech.kanbantasker.core.domain.BoardTaskPageRepository
import com.johnsontech.kanbantasker.core.domain.TagSelectionRepository
import com.johnsontech.kanbantasker.core.model.BoardColumnMutation
import com.johnsontech.kanbantasker.core.model.BoardColumnMutationResult
import com.johnsontech.kanbantasker.core.model.BoardColumnPageQuery
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.KanbanColumn
import com.johnsontech.kanbantasker.core.model.MoveTaskRequest
import com.johnsontech.kanbantasker.core.model.TaskDraft
import com.johnsontech.kanbantasker.core.model.TaskTag
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.TimeZone
import java.util.UUID
import javax.inject.Inject

data class BoardUiState(
    val workspaceId: Int? = null,
    val boardId: Int? = null,
    val read: BoardReadState = BoardReadState(),
    val loading: Boolean = false,
    val search: String = "",
    val showArchived: Boolean = false,
    val sort: BoardTaskSort = BoardTaskSort.MANUAL,
    val selectedColumnId: Int? = null,
    val collapsedColumns: Set<Int> = emptySet(),
    val pendingTaskIds: Set<Int> = emptySet(),
    val moveOverlays: Map<Int, BoardPendingMove> = emptyMap(),
    val moveTarget: MoveTargetUiState = MoveTargetUiState(),
    val tagCatalog: List<TaskTag> = emptyList(),
    val tagColorError: AppError? = null,
    val columnsVisible: Boolean = false,
    val columnManager: ColumnManagerUiState = ColumnManagerUiState(),
    val columnCatalog: ColumnManagerWindowState = ColumnManagerWindowState(),
    val taskReorder: TaskReorderUiState = TaskReorderUiState(),
    val columnEditor: BoardColumnEditorState = BoardColumnEditorState(),
    val columnMutationPending: Boolean = false,
    val error: AppError? = null,
    val retryAction: BoardRetryAction? = null,
)

enum class BoardTaskSort { MANUAL, TITLE, DUE_DATE, PRIORITY }

@HiltViewModel
@Suppress("LargeClass", "TooManyFunctions", "LongParameterList")
class BoardViewModel
    @Inject
    constructor(
        private val repository: BoardRepository,
        savedStateHandle: SavedStateHandle,
        columns: BoardColumnPageRepository,
        moves: BoardTaskMoveRepository,
        tasks: BoardTaskPageRepository,
        private val columnMutations: BoardColumnMutationRepository,
        catalog: BoardCatalogRepository,
        tags: TagSelectionRepository,
    ) : ViewModel() {
        private val mutableState = MutableStateFlow(BoardUiState())
        private val columnSavedState = BoardColumnSavedState(savedStateHandle)
        private val generation = GenerationGuard()
        private val readBindingGeneration = GenerationGuard()
        private val columnEditorOwnership = GenerationGuard()
        private val columnOrderOwnership = GenerationGuard()
        private val taskOrderOwnership = GenerationGuard()
        private val pendingMoves = mutableMapOf<Int, BoardPendingMove>()
        private val moveSession = BoardMoveSession(columns, moves)
        private val taskOrderWindow = TaskOrderWindow(tasks, viewModelScope)
        private val columnWindow = ColumnManagerWindow(columns, viewModelScope)
        private val moveTargets = MoveTargetWindow(columns, tasks, viewModelScope)
        private val reads = BoardReadSession(catalog, columns, tasks, viewModelScope)
        private val tagColors = BoardTagColorWindow(tags, viewModelScope)
        private val colorViewports = mutableMapOf<Int, BoardTaskViewport>()
        private var retainedTagNames = emptySet<String>()
        private var readSelection: BoardTaskWindowSelection? = null
        private var owner: CollectionOwner? = null
        private var ownerInitialized = false
        private var restoreColumnRoute = false
        private var readBindingJob: Job? = null
        private var bindingVersion: String? = null
        private var visibleColumns = emptySet<Int>()
        private var focusedColumns = emptySet<Int>()
        private var overlayRecoveryGeneration: Long? = null
        val state: StateFlow<BoardUiState> = mutableState.asStateFlow()

        init {
            viewModelScope.launch { reads.state.collect(::publishRead) }
            viewModelScope.launch { tagColors.state.collect(::publishTagColors) }
            viewModelScope.launch { columnWindow.state.collect(::publishColumnCatalog) }
            viewModelScope.launch { moveTargets.state.collect(::publishMoveTargets) }
            viewModelScope.launch {
                taskOrderWindow.state.collect { next ->
                    if (!next.visible) return@collect
                    if (next.error?.deniesBoardAuthority() == true) {
                        releaseAuthority(requireNotNull(next.error))
                    } else {
                        mutableState.value = mutableState.value.copy(taskReorder = next)
                        persistColumnState()
                    }
                }
            }
            viewModelScope.launch {
                moves.collectionOwner.collect { next ->
                    // Initial access validation is not a sign-out. Keep scoped primitives
                    // sealed until an account is known; never restore them for an unknown owner.
                    if (!ownerInitialized && next == null) return@collect
                    val replaced = ownerInitialized && owner != next
                    if (replaced) releaseAuthority()
                    columnSavedState.bindOwner(next)
                    owner = next
                    ownerInitialized = true
                    restoreColumnDraft()
                    if (!replaced && readSelection == null) openReads()
                }
            }
        }

        private fun releaseAuthority(error: AppError = AppError.Access("Your access changed. Refresh this board to continue.")) {
            generation.advance()
            resetReadBinding()
            columnEditorOwnership.advance()
            columnOrderOwnership.advance()
            taskOrderOwnership.advance()
            moveSession.invalidate()
            reads.close()
            tagColors.close()
            colorViewports.clear()
            retainedTagNames = emptySet()
            readSelection = null
            pendingMoves.clear()
            taskOrderWindow.close()
            columnWindow.close()
            moveTargets.close()
            columnSavedState.clear()
            restoreColumnRoute = false
            val current = mutableState.value
            mutableState.value =
                BoardUiState(
                    workspaceId = current.workspaceId,
                    boardId = current.boardId,
                    error = error,
                    retryAction = BoardRetryAction.Refresh,
                )
        }

        fun open(
            workspaceId: Int,
            boardId: Int,
        ) {
            if (mutableState.value.workspaceId == workspaceId && mutableState.value.boardId == boardId) {
                refresh()
                return
            }
            generation.advance()
            resetReadBinding()
            columnEditorOwnership.advance()
            columnOrderOwnership.advance()
            taskOrderOwnership.advance()
            pendingMoves.clear()
            taskOrderWindow.close()
            columnWindow.close()
            moveTargets.close()
            moveSession.invalidate()
            reads.close()
            tagColors.close()
            colorViewports.clear()
            retainedTagNames = emptySet()
            readSelection = null
            restoreColumnRoute = true
            mutableState.value =
                BoardUiState(
                    workspaceId = workspaceId,
                    boardId = boardId,
                    loading = true,
                )
            if (ownerInitialized) restoreColumnDraft()
            openReads()
        }

        private fun restoreColumnDraft() {
            if (!restoreColumnRoute) return
            val current = mutableState.value
            val workspaceId = current.workspaceId ?: return
            val boardId = current.boardId ?: return
            val restored = columnSavedState.restore(workspaceId, boardId)
            restoreColumnRoute = false
            mutableState.value =
                current.copy(
                    columnsVisible = restored.visible,
                    columnManager = restored.manager,
                    taskReorder = restored.taskReorder,
                    columnEditor = restored.editor,
                )
            if (restored.visible || restored.editor.visible || restored.taskReorder.visible) {
                openColumnCatalog(restored.manager, restored.editor.id.takeIf { it > 0 } ?: restored.taskReorder.columnId)
            }
        }

        fun refresh() = refresh(generation.current())

        fun setSearch(value: String) {
            if (pendingMoves.isNotEmpty() || mutableState.value.moveTarget.active) return
            mutableState.value = mutableState.value.copy(search = value.take(500))
            openReads()
        }

        fun toggleArchived() {
            if (pendingMoves.isNotEmpty() || mutableState.value.moveTarget.active) return
            mutableState.value = mutableState.value.copy(showArchived = !mutableState.value.showArchived)
            openReads()
        }

        fun setSort(value: BoardTaskSort) {
            if (pendingMoves.isNotEmpty() || mutableState.value.moveTarget.active) return
            mutableState.value = mutableState.value.copy(sort = value)
            openReads()
        }

        fun selectColumn(columnId: Int?) {
            val valid =
                columnId?.takeIf { id ->
                    mutableState.value.read.headers.items
                        .any { it.column.id == id }
                }
            mutableState.value = mutableState.value.copy(selectedColumnId = valid)
        }

        fun showColumns() {
            val current = mutableState.value
            if (current.columnMutationPending || pendingMoves.isNotEmpty() || current.read.board == null) return
            val manager =
                ColumnManagerUiState.from(
                    current.read.headers.items
                        .map { it.column },
                )
            columnOrderOwnership.advance()
            mutableState.value =
                current.copy(
                    columnsVisible = true,
                    columnManager = manager,
                    error = null,
                    retryAction = null,
                )
            persistColumnState()
            openColumnCatalog(manager)
        }

        private fun openColumnCatalog(
            manager: ColumnManagerUiState,
            fallbackAnchor: Int? = null,
        ) {
            val current = mutableState.value
            val captured = owner ?: return
            val workspace = current.workspaceId ?: return
            val board = current.boardId ?: return
            val anchor =
                if (manager.dirty) {
                    manager.authoritativeOrder.firstOrNull()
                } else {
                    fallbackAnchor
                        ?: manager.authoritativeOrder.firstOrNull()
                }
            columnWindow.open(BoardHeaderSelection(captured, workspace, board, BoardColumnPageQuery(anchorColumnId = anchor)), manager)
        }

        private fun publishColumnCatalog(next: ColumnManagerWindowState) {
            val current = mutableState.value
            if (next.headers.error?.deniesBoardAuthority() == true) return releaseAuthority(requireNotNull(next.headers.error))
            if (!current.columnsVisible && !current.columnEditor.visible && !current.taskReorder.visible) return
            val columns = next.headers.items.map { it.column }
            mutableState.value =
                current.copy(
                    columnCatalog = next,
                    columnManager = if (current.columnsVisible) next.order else current.columnManager,
                    columnEditor = columnSavedState.bindAuthoritativeColumn(current.columnEditor, columns),
                )
            persistColumnState()
            restoreTaskOrderWindow()
        }

        fun readManagedColumns(
            preceding: Boolean,
            catalogGeneration: Long,
        ) {
            if (!mutableState.value.columnMutationPending) columnWindow.read(preceding, catalogGeneration)
        }

        fun refreshManagedColumns(catalogGeneration: Long) {
            if (!mutableState.value.columnMutationPending) columnWindow.refresh(catalogGeneration)
        }

        fun hideColumns() {
            val current = mutableState.value
            if (current.columnEditor.submitting || current.columnManager.saving) return
            if (current.columnManager.dirty) {
                mutableState.value =
                    current.copy(
                        columnManager = current.columnManager.copy(discardConfirmationVisible = true),
                    )
                columnWindow.updateOrder(mutableState.value.columnManager)
                persistColumnState()
                return
            }
            closeColumnManager()
        }

        fun dismissColumnOrderDiscard() {
            val manager = mutableState.value.columnManager
            mutableState.value = mutableState.value.copy(columnManager = manager.copy(discardConfirmationVisible = false))
            columnWindow.updateOrder(mutableState.value.columnManager)
            persistColumnState()
        }

        fun discardColumnOrder() {
            if (mutableState.value.columnManager.saving) return
            columnOrderOwnership.advance()
            closeColumnManager()
        }

        fun createColumn() {
            if (mutableState.value.columnMutationPending) return
            columnEditorOwnership.advance()
            mutableState.value =
                mutableState.value.copy(columnEditor = BoardColumnEditorState.create(), error = null, retryAction = null)
            persistColumnState()
        }

        fun editColumn(column: KanbanColumn) {
            if (mutableState.value.columnMutationPending) return
            columnEditorOwnership.advance()
            mutableState.value =
                mutableState.value.copy(columnEditor = BoardColumnEditorState.edit(column), error = null, retryAction = null)
            persistColumnState()
        }

        fun dismissColumnEditor() {
            if (mutableState.value.columnEditor.submitting) return
            columnEditorOwnership.advance()
            mutableState.value = mutableState.value.copy(columnEditor = BoardColumnEditorState())
            closeUnusedColumnCatalog()
            persistColumnState()
        }

        fun updateColumnName(value: String) = updateColumnEditor { copy(name = value) }

        fun updateColumnWipLimit(value: String) = updateColumnEditor { copy(wipLimit = value.filter(Char::isDigit)) }

        fun updateColumnCompleted(value: Boolean) = updateColumnEditor { copy(completed = value) }

        fun updateColumnArchive(value: Boolean) = updateColumnEditor { copy(archive = value) }

        fun clearError() {
            val current = mutableState.value
            mutableState.value =
                current.copy(
                    error = null,
                    retryAction = null,
                    columnEditor = current.columnEditor.copy(error = null),
                )
        }

        fun toggleColumn(columnId: Int) {
            val collapsed = mutableState.value.collapsedColumns
            mutableState.value =
                mutableState.value.copy(
                    collapsedColumns = if (columnId in collapsed) collapsed - columnId else collapsed + columnId,
                )
            updateTagColors()
        }

        fun showTaskReorder(columnId: Int) {
            val current = mutableState.value
            val column =
                current.read.headers.items
                    .firstOrNull { it.column.id == columnId }
                    ?.column ?: return
            val captured = owner ?: return
            if (pendingMoves.isNotEmpty() || current.columnMutationPending) return
            taskOrderOwnership.advance()
            taskOrderWindow.open(captured, requireNotNull(current.workspaceId), requireNotNull(current.boardId), column)
        }

        fun hideTaskReorder() {
            val current = mutableState.value.taskReorder
            if (current.saving) return
            if (current.dirty) taskOrderWindow.confirmDiscard(true) else closeTaskReorder()
        }

        fun dismissTaskOrderDiscard() = taskOrderWindow.confirmDiscard(false)

        fun discardTaskOrder() {
            if (!mutableState.value.taskReorder.saving) closeTaskReorder()
        }

        fun moveTaskInDraft(
            taskId: Int,
            delta: Int,
        ) = taskOrderWindow.move(taskId, delta)

        fun refreshTaskOrder() = taskOrderWindow.refresh()

        fun readTaskOrder(preceding: Boolean) = taskOrderWindow.read(preceding)

        fun rememberTaskOrderViewport(value: BoardTaskViewport) = taskOrderWindow.viewport(value)

        fun move(intent: BoardDropIntent) {
            val current = mutableState.value
            if (current.moveTarget.active) return
            if (intent.readGeneration != current.read.generation || !canQueueMove(current, intent.taskId)) return
            if (!moveSession.ready) {
                mutableState.value =
                    current.copy(
                        error = current.error ?: AppError.Conflict("Refresh this board before making another move."),
                        retryAction = BoardRetryAction.Refresh,
                    )
                return
            }
            enqueueMove(current, intent, mainMovePlacement(current, intent))
        }

        fun showMoveTargets(taskId: Int) {
            val current = mutableState.value
            if (pendingMoves.isNotEmpty() || !canQueueMove(current, taskId) || current.moveTarget.active) return
            val selected = readSelection ?: return
            val source =
                current.read.tasks.columns.entries
                    .singleOrNull {
                        it.value.window.items
                            .any { row -> row.id == taskId }
                    } ?: return
            val column =
                current.read.headers.items
                    .singleOrNull { it.column.id == source.key }
                    ?.column ?: return
            resetReadBinding()
            moveTargets.open(
                selected,
                source.value.window.items
                    .single { it.id == taskId },
                column,
            )
            mutableState.value = current.copy(moveTarget = moveTargets.state.value)
            setFocusedColumns(setOf(column.id), current.read.generation)
        }

        fun hideMoveTargets() {
            if (moveTargets.state.value.saving) return
            moveTargets.close()
            mutableState.value = mutableState.value.copy(moveTarget = moveTargets.state.value)
            setFocusedColumns(emptySet(), mutableState.value.read.generation)
            bindReadVersion(BoardReadCoherence.version(mutableState.value.read))
        }

        fun selectMoveTarget(
            id: Int,
            token: Long,
        ) = moveTargets.select(id, token)

        fun readMoveTargetHeaders(
            before: Boolean,
            token: Long,
        ) = moveTargets.readHeaders(before, token)

        fun readMoveTargetTasks(
            before: Boolean,
            token: Long,
        ) = moveTargets.readTasks(before, token)

        fun rememberMoveTargetViewport(
            viewport: BoardTaskViewport,
            token: Long,
        ) = moveTargets.viewport(viewport, token)

        fun refreshMoveTargets(token: Long) = moveTargets.refresh(token)

        private fun publishMoveTargets(next: MoveTargetUiState) {
            if (next.error?.deniesBoardAuthority() == true) {
                releaseAuthority(requireNotNull(next.error))
            } else {
                mutableState.value = mutableState.value.copy(moveTarget = next)
            }
        }

        fun moveToTarget(intent: MoveTargetIntent) {
            val current = mutableState.value
            val proof = moveTargets.proof(intent) ?: return
            if (pendingMoves.isNotEmpty() || !canQueueMove(current, intent.taskId)) return
            val drop = BoardDropIntent(intent.taskId, intent.columnId, intent.beforeTaskId, intent.afterTaskId, current.read.generation)
            if (!validDrop(drop, proof.placement.sourceColumnId, proof.placement.target)) return
            val token = generation.current()
            moveTargets.saving(true)
            viewModelScope.launch {
                val selection = proof.selection
                val prepared = moveSession.prepareFromRead(selection.workspaceId, selection.boardId, selection.owner, proof.version)
                if (!ownsBoard(token, selection.workspaceId, selection.boardId) ||
                    moveTargets.state.value.generation != intent.generation
                ) {
                    return@launch
                }
                when (prepared) {
                    is Outcome.Failure -> moveTargets.fail(prepared.error)
                    is Outcome.Success -> {
                        enqueueMove(mutableState.value, drop, proof.placement)
                        moveTargets.saving(false)
                        hideMoveTargets()
                    }
                }
            }
        }

        private fun canQueueMove(
            current: BoardUiState,
            taskId: Int,
        ): Boolean =
            !current.taskReorder.visible &&
                !current.columnManager.saving &&
                !current.columnEditor.submitting &&
                !current.columnMutationPending &&
                taskId !in current.moveOverlays &&
                pendingMoves.size < MAX_PENDING_MOVES &&
                current.retryAction == null &&
                !current.loading

        private fun enqueueMove(
            current: BoardUiState,
            drop: BoardDropIntent,
            placement: BoardMovePlacement?,
        ) {
            val selected = placement ?: return
            if (!validDrop(drop, selected.sourceColumnId, selected.target)) return
            val targetColumn = selected.targetColumn
            val originalTask = selected.task
            val transactionId = UUID.randomUUID().toString()
            val request = MoveTaskRequest(targetColumn.columnName, drop.beforeTaskId, drop.afterTaskId, transactionId)
            val pending = BoardPendingMove(originalTask, selected.sourceColumnId, targetColumn.id, request)
            pendingMoves[drop.taskId] = pending
            mutableState.value =
                current.copy(
                    moveOverlays = current.moveOverlays + (drop.taskId to pending),
                    pendingTaskIds = pendingMoves.keys.toSet(),
                    error = null,
                    retryAction = null,
                )
            val operation =
                MoveOperation(
                    generation.current(),
                    requireNotNull(current.workspaceId),
                    requireNotNull(current.boardId),
                    targetColumn.id,
                    drop.taskId,
                )
            updateMovePins()
            viewModelScope.launch { completeMove(operation, request) }
        }

        private fun mainMovePlacement(
            current: BoardUiState,
            drop: BoardDropIntent,
        ): BoardMovePlacement? {
            val source =
                current.read.tasks.columns.entries
                    .singleOrNull { entry ->
                        entry.value.window.items
                            .any { it.id == drop.taskId }
                    } ?: return null
            val target =
                current.read.tasks.columns[drop.targetColumnId]
                    ?.window ?: return null
            val targetColumn =
                current.read.headers.items
                    .singleOrNull { it.column.id == drop.targetColumnId }
                    ?.column ?: return null
            val originalTask =
                source.value.window.items
                    .single { it.id == drop.taskId }
            return BoardMovePlacement(source.key, originalTask, targetColumn, target)
        }

        private fun validDrop(
            drop: BoardDropIntent,
            source: Int,
            target: BoardTaskWindowState,
        ): Boolean {
            if (!target.loaded || target.error != null) return false
            val neighbors = listOfNotNull(drop.beforeTaskId, drop.afterTaskId)
            if (neighbors.any { it == drop.taskId } || neighbors.distinct().size != neighbors.size) return false
            if (neighbors.any { id -> target.items.none { it.id == id } }) return false
            return neighbors.isNotEmpty() || (source != drop.targetColumnId && target.totalCount == 0)
        }

        fun saveTask(draft: TaskDraft) {
            val current = mutableState.value
            val workspaceId = current.workspaceId ?: return
            val boardId = current.boardId ?: return
            val boardToken = generation.current()
            viewModelScope.launch {
                when (val result = repository.saveTask(workspaceId, draft)) {
                    is Outcome.Success -> if (ownsBoard(boardToken, workspaceId, boardId)) refresh(boardToken)
                    is Outcome.Failure ->
                        if (ownsBoard(boardToken, workspaceId, boardId)) {
                            mutableState.value = mutableState.value.copy(error = result.error, retryAction = BoardRetryAction.Refresh)
                        }
                }
            }
        }

        fun saveColumn() {
            val state = mutableState.value
            val editor = state.columnEditor
            if (!editor.visible || !editor.canSubmit) return
            val command = columnCommand() ?: return
            val operation =
                ColumnEditorOperation(
                    boardToken = generation.current(),
                    workspaceId = command.workspaceId,
                    boardId = command.boardId,
                    editorOwner = columnEditorOwnership.current(),
                )
            val requested = editor.toColumn(command.boardId)
            mutableState.value = state.copy(columnMutationPending = true, columnEditor = editor.copy(submitting = true, error = null))
            viewModelScope.launch {
                val result =
                    columnMutations.mutate(
                        command.workspaceId,
                        BoardColumnMutation.Write(requested, command.version),
                        command.owner,
                    )
                applyColumnPersistenceResult(operation, result)
            }
        }

        fun deleteColumn(columnId: Int) {
            val state = mutableState.value
            val command = columnCommand() ?: return
            val boardToken = generation.current()
            mutableState.value = state.copy(columnMutationPending = true, error = null, retryAction = null)
            viewModelScope.launch {
                val result =
                    columnMutations.mutate(
                        command.workspaceId,
                        BoardColumnMutation.Remove(command.boardId, columnId, true, command.version),
                        command.owner,
                    )
                completeColumnDelete(boardToken, command, result)
            }
        }

        private fun completeColumnDelete(
            token: Long,
            command: ColumnCommand,
            result: Outcome<BoardColumnMutationResult>,
        ) {
            if (!ownsBoard(token, command.workspaceId, command.boardId)) return
            mutableState.value = mutableState.value.copy(columnMutationPending = false)
            when (result) {
                is Outcome.Success -> refresh(token)
                is Outcome.Failure -> {
                    moveSession.invalidate()
                    requireColumnCatalogRead(result.error)
                    publishReadFailure(result.error)
                }
            }
        }

        fun moveColumn(
            columnId: Int,
            delta: Int,
        ) {
            val current = mutableState.value
            if (!current.columnsVisible) return
            columnWindow.move(columnId, delta)
            mutableState.value = current.copy(columnManager = columnWindow.state.value.order, columnCatalog = columnWindow.state.value)
            persistColumnState()
        }

        fun saveColumnOrder() {
            val state = mutableState.value
            if (!state.columnsVisible || !state.columnManager.canSave) return
            val command = columnCommand() ?: return
            val planned =
                ColumnReorderPlanner.plan(state.columnManager.authoritativeOrder, state.columnManager.draftOrder)
                    ?: return failColumnOrder(AppError.Conflict("Read the column order again before saving."))
            if (planned.isEmpty()) return
            val operation =
                OrderOperation(
                    boardToken = generation.current(),
                    ownerToken = columnOrderOwnership.current(),
                    workspaceId = command.workspaceId,
                    boardId = command.boardId,
                )
            mutableState.value =
                state.copy(
                    columnMutationPending = true,
                    columnManager = state.columnManager.copy(saving = true, error = null, discardConfirmationVisible = false),
                )
            columnWindow.updateOrder(mutableState.value.columnManager)
            persistColumnState()
            viewModelScope.launch {
                applyColumnOrderResult(
                    operation,
                    columnMutations.mutate(
                        command.workspaceId,
                        BoardColumnMutation.Order(command.boardId, planned, command.version),
                        command.owner,
                    ),
                )
            }
        }

        fun saveTaskOrder() {
            val state = mutableState.value
            if (state.columnMutationPending) return
            val workspaceId = state.workspaceId ?: return
            val boardId = state.boardId ?: return
            if (taskOrderWindow.beginSave() == null) return
            val operation =
                OrderOperation(
                    boardToken = generation.current(),
                    ownerToken = taskOrderOwnership.current(),
                    workspaceId = workspaceId,
                    boardId = boardId,
                )
            mutableState.value =
                state.copy(
                    taskReorder = state.taskReorder.copy(saving = true, error = null, discardConfirmationVisible = false),
                )
            persistColumnState()
            viewModelScope.launch { commitTaskOrder(operation) }
        }

        private fun refresh(boardToken: Long) {
            val state = mutableState.value
            val workspaceId = state.workspaceId ?: return
            val boardId = state.boardId ?: return
            if (!ownsBoard(boardToken, workspaceId, boardId) || refreshBlocked(state)) {
                return
            }
            moveSession.invalidate()
            resetReadBinding()
            mutableState.value = state.copy(error = null, retryAction = null)
            if (columnWindow.isOpen) columnWindow.refresh(columnWindow.state.value.generation)
            if (readSelection == null) {
                openReads()
                return
            }
            val previousRead = reads.state.value.generation
            reads.refresh()
            overlayRecoveryGeneration =
                reads.state.value.generation
                    .takeIf { it > previousRead }
        }

        private fun refreshBlocked(state: BoardUiState): Boolean =
            pendingMoves.isNotEmpty() || writePending(state) || state.moveTarget.active

        private suspend fun completeMove(
            operation: MoveOperation,
            request: MoveTaskRequest,
        ) {
            if (!ownsBoard(operation.boardToken, operation.workspaceId, operation.boardId)) return
            val taskId = operation.taskId
            val archived = pendingMoves[taskId]?.originalTask?.isArchived ?: return
            val result = moveSession.moveConfirmed(taskId, operation.columnId, request, archived)
            if (!ownsBoard(operation.boardToken, operation.workspaceId, operation.boardId)) return
            if (pendingMoves[taskId]?.transactionId != request.clientMoveId) return
            val pending = requireNotNull(pendingMoves.remove(taskId))
            when (result) {
                is Outcome.Success -> publishMoveReceipt(pending.sourceColumnId, result.value)
                is Outcome.Failure -> completeFailedMove(taskId, result.error)
            }
            updateMovePins()
        }

        private fun publishMoveReceipt(
            sourceColumnId: Int,
            confirmed: BoardCommittedMove,
        ) {
            val current = mutableState.value
            val accepted = reads.acknowledgeMove(sourceColumnId, confirmed)
            mutableState.value =
                current.copy(
                    read = reads.state.value,
                    moveOverlays = if (accepted) current.moveOverlays - confirmed.intent.taskId else current.moveOverlays,
                    pendingTaskIds = pendingMoves.keys.toSet(),
                )
            if (!accepted && pendingMoves.isEmpty()) refresh()
        }

        private fun completeFailedMove(
            taskId: Int,
            error: AppError,
        ) {
            if (error.deniesBoardAuthority()) {
                releaseAuthority(error)
                return
            }
            val current = mutableState.value
            val uncertain = error is AppError.Network || error is AppError.Unexpected
            mutableState.value =
                current.copy(
                    moveOverlays = if (uncertain) current.moveOverlays else current.moveOverlays - taskId,
                    pendingTaskIds = pendingMoves.keys.toSet(),
                    error = current.error ?: error,
                    retryAction = BoardRetryAction.Refresh,
                )
        }

        private data class MoveOperation(
            val boardToken: Long,
            val workspaceId: Int,
            val boardId: Int,
            val columnId: Int,
            val taskId: Int,
        )

        private data class ColumnEditorOperation(
            val boardToken: Long,
            val workspaceId: Int,
            val boardId: Int,
            val editorOwner: Long,
        )

        private data class OrderOperation(
            val boardToken: Long,
            val ownerToken: Long,
            val workspaceId: Int,
            val boardId: Int,
        )

        private fun applyColumnPersistenceResult(
            operation: ColumnEditorOperation,
            result: Outcome<BoardColumnMutationResult>,
        ) {
            if (!ownsColumnEditor(operation)) return
            mutableState.value = mutableState.value.copy(columnMutationPending = false)
            when (result) {
                is Outcome.Success -> completeColumnEditor(operation.boardToken)
                is Outcome.Failure ->
                    if (result.error.deniesBoardAuthority()) {
                        releaseAuthority(
                            result.error,
                        )
                    } else {
                        failColumnEditor(result.error)
                    }
            }
        }

        private fun completeColumnEditor(boardToken: Long) {
            columnEditorOwnership.advance()
            mutableState.value =
                mutableState.value.copy(columnEditor = BoardColumnEditorState(), error = null, retryAction = null)
            persistColumnState()
            closeUnusedColumnCatalog()
            refresh(boardToken)
        }

        private fun failColumnEditor(error: AppError) {
            if (error !is AppError.Validation) {
                moveSession.invalidate()
                requireColumnCatalogRead(error)
            }
            val current = mutableState.value.columnEditor
            val uncertain = current.isCreate && (error is AppError.Network || error is AppError.Unexpected)
            val editor = current.copy(submitting = false, error = error, confirmationRequired = uncertain)
            mutableState.value = mutableState.value.copy(columnEditor = editor, error = null, retryAction = null)
            persistColumnState()
        }

        private fun applyColumnOrderResult(
            operation: OrderOperation,
            result: Outcome<BoardColumnMutationResult>,
        ) {
            if (!ownsColumnOrder(operation)) return
            mutableState.value = mutableState.value.copy(columnMutationPending = false)
            when (result) {
                is Outcome.Success -> completeColumnOrder()
                is Outcome.Failure ->
                    if (result.error.deniesBoardAuthority()) {
                        releaseAuthority(
                            result.error,
                        )
                    } else {
                        failColumnOrder(result.error)
                    }
            }
        }

        private fun completeColumnOrder() {
            columnOrderOwnership.advance()
            val current = mutableState.value
            mutableState.value =
                current.copy(
                    columnsVisible = false,
                    columnManager = ColumnManagerUiState(),
                    columnEditor = BoardColumnEditorState(),
                    columnCatalog = ColumnManagerWindowState(),
                )
            persistColumnState()
            columnWindow.close()
            refresh()
        }

        private fun failColumnOrder(error: AppError) {
            moveSession.invalidate()
            val manager = mutableState.value.columnManager.copy(saving = false, readRequired = true, error = error)
            columnWindow.updateOrder(manager)
            mutableState.value = mutableState.value.copy(columnManager = manager)
            persistColumnState()
        }

        private fun requireColumnCatalogRead(error: AppError) {
            if (columnWindow.isOpen) {
                columnWindow.updateOrder(
                    columnWindow.state.value.order
                        .copy(readRequired = true, error = error),
                )
            }
        }

        private fun canMutateColumns(current: BoardUiState): Boolean =
            pendingMoves.isEmpty() &&
                !current.moveTarget.active &&
                !current.taskReorder.visible &&
                !current.columnMutationPending &&
                !current.loading &&
                (!requiresColumnCatalog(current) || columnWindow.state.value.ready)

        private fun requiresColumnCatalog(current: BoardUiState): Boolean =
            current.columnsVisible || current.columnEditor.visible && columnWindow.isOpen

        private fun columnMutationVersion(current: BoardUiState): String? =
            if (requiresColumnCatalog(current)) columnWindow.state.value.headers.collectionVersion else moveSession.collectionVersion

        private fun writePending(current: BoardUiState): Boolean = current.taskReorder.saving || current.columnMutationPending

        private fun columnCommand(): ColumnCommand? {
            val current = mutableState.value
            if (!canMutateColumns(current)) return null
            val route = current.workspaceId?.let { workspace -> current.boardId?.let { board -> workspace to board } } ?: return null
            val captured = owner ?: return null
            val version = columnMutationVersion(current)
            return if (version == null) {
                publishReadFailure(AppError.Conflict("Refresh this board before changing columns."))
                null
            } else {
                ColumnCommand(route.first, route.second, captured, version)
            }
        }

        private data class ColumnCommand(
            val workspaceId: Int,
            val boardId: Int,
            val owner: CollectionOwner,
            val version: String,
        )

        private suspend fun commitTaskOrder(operation: OrderOperation) {
            val reorder = mutableState.value.taskReorder
            val captured = owner ?: return
            val version = reorder.window.collectionVersion ?: return
            val moves = plannedTaskMoves(reorder)
            if (moves == null) {
                failTaskOrder(operation, AppError.Conflict("The task order changed. Read it again before saving."))
                return
            }
            when (val prepared = moveSession.prepareFromRead(operation.workspaceId, operation.boardId, captured, version)) {
                is Outcome.Failure -> failTaskOrder(operation, prepared.error)
                is Outcome.Success -> if (ownsTaskOrder(operation)) commitPlannedTaskMoves(operation, moves)
            }
        }

        private fun plannedTaskMoves(reorder: TaskReorderUiState): List<PlannedTaskMove>? =
            runCatching {
                TaskReorderPlanner.plan(
                    authoritativeOrder = reorder.authoritativeTaskIds,
                    desiredOrder = reorder.draftTaskIds,
                    category = reorder.columnName,
                )
            }.getOrNull()

        private suspend fun commitPlannedTaskMoves(
            operation: OrderOperation,
            moves: List<PlannedTaskMove>,
        ) {
            val columnId = mutableState.value.taskReorder.columnId ?: return
            var projected = true
            for (move in moves) {
                if (!ownsTaskOrder(operation)) return
                val request =
                    MoveTaskRequest(
                        category = move.category,
                        beforeTaskId = move.beforeTaskId,
                        afterTaskId = move.afterTaskId,
                        clientMoveId = UUID.randomUUID().toString(),
                    )
                val result = moveSession.moveConfirmed(move.taskId, columnId, request)
                if (!ownsTaskOrder(operation)) return
                when (result) {
                    is Outcome.Success -> if (!reads.acknowledgeMove(columnId, result.value)) projected = false
                    is Outcome.Failure -> {
                        failTaskOrder(operation, result.error)
                        return
                    }
                }
            }
            completeTaskOrder(operation, projected)
        }

        private fun completeTaskOrder(
            operation: OrderOperation,
            projected: Boolean,
        ) {
            if (!ownsTaskOrder(operation)) return
            closeTaskReorder()
            if (!projected) refresh()
        }

        private fun failTaskOrder(
            operation: OrderOperation,
            error: AppError,
        ) {
            if (!ownsTaskOrder(operation)) return
            moveSession.invalidate()
            if (error.deniesBoardAuthority()) releaseAuthority(error) else taskOrderWindow.fail(error)
        }

        private fun publishReadFailure(error: AppError) {
            if (error.deniesBoardAuthority()) {
                releaseAuthority(error)
            } else {
                mutableState.value = mutableState.value.copy(loading = false, error = error, retryAction = BoardRetryAction.Refresh)
            }
        }

        private fun updateColumnEditor(transform: BoardColumnEditorState.() -> BoardColumnEditorState) {
            val editor = mutableState.value.columnEditor
            if (!editor.visible || editor.submitting) return
            mutableState.value = mutableState.value.copy(columnEditor = editor.transform())
            persistColumnState()
        }

        private fun persistColumnState() {
            val current = mutableState.value
            val workspaceId = current.workspaceId ?: return
            val boardId = current.boardId ?: return
            columnSavedState.persist(
                workspaceId = workspaceId,
                boardId = boardId,
                managerVisible = current.columnsVisible,
                editor = current.columnEditor,
                manager = current.columnManager,
                taskReorder = current.taskReorder,
            )
        }

        private fun closeColumnManager() {
            columnOrderOwnership.advance()
            columnWindow.close()
            mutableState.value =
                mutableState.value.copy(
                    columnsVisible = false,
                    columnManager = ColumnManagerUiState(),
                    columnCatalog = ColumnManagerWindowState(),
                    columnEditor = BoardColumnEditorState(),
                )
            persistColumnState()
        }

        private fun closeTaskReorder() {
            taskOrderOwnership.advance()
            taskOrderWindow.close()
            mutableState.value = mutableState.value.copy(taskReorder = TaskReorderUiState())
            closeUnusedColumnCatalog()
            persistColumnState()
        }

        private fun closeUnusedColumnCatalog() {
            val current = mutableState.value
            if (!current.columnsVisible && !current.columnEditor.visible && !current.taskReorder.visible) {
                columnWindow.close()
                mutableState.value = current.copy(columnCatalog = ColumnManagerWindowState())
            }
        }

        private fun ownsBoard(
            boardToken: Long,
            workspaceId: Int,
            boardId: Int,
        ): Boolean =
            generation.owns(boardToken) &&
                mutableState.value.workspaceId == workspaceId &&
                mutableState.value.boardId == boardId

        private fun ownsColumnEditor(
            boardToken: Long,
            workspaceId: Int,
            boardId: Int,
            editorOwner: Long,
        ): Boolean = columnEditorOwnership.owns(editorOwner) && ownsBoard(boardToken, workspaceId, boardId)

        private fun ownsColumnEditor(operation: ColumnEditorOperation): Boolean =
            ownsColumnEditor(
                operation.boardToken,
                operation.workspaceId,
                operation.boardId,
                operation.editorOwner,
            )

        private fun ownsColumnOrder(operation: OrderOperation): Boolean =
            columnOrderOwnership.owns(operation.ownerToken) &&
                ownsBoard(operation.boardToken, operation.workspaceId, operation.boardId)

        private fun ownsTaskOrder(operation: OrderOperation): Boolean =
            taskOrderOwnership.owns(operation.ownerToken) &&
                ownsBoard(operation.boardToken, operation.workspaceId, operation.boardId)

        private fun publishRead(next: BoardReadState) {
            val current = mutableState.value
            if (next.error?.deniesBoardAuthority() == true) return releaseAuthority(requireNotNull(next.error))
            val selection = readSelection ?: return
            if (next.board != null && next.board.id != selection.boardId) return
            val coherent = BoardReadCoherence.version(next)
            val reconciled = coherent != null && overlayRecoveryGeneration?.let { next.generation >= it } == true
            mutableState.value = current.withRead(next, reconciled)
            retainedTagNames = BoardTagColorNames.retained(mutableState.value)
            updateTagColors()
            if (reconciled) overlayRecoveryGeneration = null
            persistColumnState()
            restoreTaskOrderWindow()
            updateHeaderPins()
            bindReadVersion(coherent)
        }

        private fun BoardUiState.withRead(
            next: BoardReadState,
            reconciled: Boolean,
        ): BoardUiState {
            val columns = next.headers.items.map { it.column }
            return copy(
                read = next.copy(board = if (next.headers.loaded) next.board else read.board),
                loading = !next.headers.loaded && (next.loading || next.error == null),
                columnEditor =
                    if (columnCatalog.headers.loaded) {
                        columnEditor
                    } else {
                        columnSavedState.bindAuthoritativeColumn(
                            columnEditor,
                            columns,
                        )
                    },
                error = next.error ?: error,
                retryAction = if (next.error != null) BoardRetryAction.Refresh else retryAction,
                moveOverlays = if (reconciled) moveOverlays.filterKeys(pendingMoves::containsKey) else moveOverlays,
            )
        }

        private fun restoreTaskOrderWindow() {
            val current = mutableState.value
            val restored = current.taskReorder
            if (!restored.visible || taskOrderWindow.state.value.visible) return
            val column =
                (current.columnCatalog.headers.items + current.read.headers.items)
                    .firstOrNull { it.column.id == restored.columnId }
                    ?.column ?: return
            val captured = owner ?: return
            taskOrderWindow.open(captured, requireNotNull(current.workspaceId), requireNotNull(current.boardId), column, restored)
        }

        private fun openReads() {
            val current = mutableState.value
            val captured = owner ?: return
            val workspaceId = current.workspaceId ?: return
            val boardId = current.boardId ?: return
            if (pendingMoves.isNotEmpty() || writePending(current)) return
            resetReadBinding()
            visibleColumns = emptySet()
            focusedColumns = emptySet()
            tagColors.close()
            colorViewports.clear()
            retainedTagNames = emptySet()
            mutableState.value = current.copy(tagCatalog = emptyList(), tagColorError = null)
            val selection = BoardTaskWindowSelection(captured, workspaceId, boardId, current.readFilters())
            readSelection = selection
            reads.open(selection)
        }

        private fun BoardUiState.readFilters() =
            BoardColumnPageQuery(
                query = search.trim(),
                archive = if (showArchived) "all" else "active",
                sort =
                    when (sort) {
                        BoardTaskSort.MANUAL -> "manual"
                        BoardTaskSort.TITLE -> "title"
                        BoardTaskSort.DUE_DATE -> "due-date"
                        BoardTaskSort.PRIORITY -> "priority"
                    },
                timeZoneId = TimeZone.getDefault().id,
            )

        private fun resetReadBinding() {
            readBindingGeneration.advance()
            readBindingJob?.cancel()
            bindingVersion = null
            moveSession.invalidate()
        }

        private fun bindReadVersion(version: String?) {
            val current = mutableState.value
            if (!canBindRead(current)) return
            if (version == null) {
                resetReadBinding()
                return
            }
            if (version == bindingVersion && moveSession.collectionVersion == version) return
            resetReadBinding()
            val captured = readSelection ?: return
            val token = readBindingGeneration.current()
            val readToken = current.read.generation
            bindingVersion = version
            readBindingJob =
                viewModelScope.launch {
                    if (!ownsReadBinding(captured, token, readToken)) return@launch
                    moveSession.prepareFromRead(captured.workspaceId, captured.boardId, captured.owner, version)
                }
        }

        private fun canBindRead(current: BoardUiState): Boolean =
            pendingMoves.isEmpty() &&
                !writePending(current) &&
                !current.taskReorder.visible &&
                !current.moveTarget.active &&
                current.retryAction == null

        private fun ownsReadBinding(
            selection: BoardTaskWindowSelection,
            token: Long,
            readToken: Long,
        ): Boolean = readBindingGeneration.owns(token) && readSelection == selection && reads.state.value.generation == readToken

        fun setVisibleColumns(
            columnIds: Set<Int>,
            readGeneration: Long,
        ) {
            if (readGeneration != mutableState.value.read.generation || columnIds.size > BoardTaskWindows.MAX_COLUMNS) return
            visibleColumns = columnIds.toSet()
            activateVisibleColumns()
        }

        fun setFocusedColumns(
            columnIds: Set<Int>,
            readGeneration: Long,
        ) {
            if (readGeneration != mutableState.value.read.generation || columnIds.size > 2) return
            focusedColumns = columnIds.toSet()
            activateVisibleColumns()
        }

        private fun activateVisibleColumns() {
            val current = mutableState.value
            val protected =
                current.moveOverlays.values
                    .flatMap { listOf(it.sourceColumnId, it.targetColumnId) }
                    .toSet()
            val available =
                current.read.headers.items
                    .map { it.column.id }
                    .toSet()
            val requested =
                (protected + focusedColumns + visibleColumns)
                    .filter(
                        available::contains,
                    ).take(BoardTaskWindows.MAX_COLUMNS)
                    .toSet()
            reads.setVisible(requested, current.read.generation)
            updateHeaderPins()
            updateMovePins()
        }

        private fun updateHeaderPins() {
            val current = mutableState.value
            val required =
                focusedColumns +
                    listOfNotNull(current.columnEditor.id.takeIf { current.columnEditor.visible && it > 0 }, current.taskReorder.columnId)
            val retained =
                reads.headers.state.value.items
                    .map { it.column.id }
                    .toSet()
            reads.headers.pin((current.read.tasks.columns.keys + required).filter(retained::contains).toSet())
        }

        private fun updateMovePins() {
            val current = mutableState.value
            current.read.tasks.columns.forEach { (columnId, entry) ->
                val pins =
                    current.moveOverlays.values
                        .filter { it.sourceColumnId == columnId || it.targetColumnId == columnId }
                        .flatMap { listOfNotNull(it.originalTask.id, it.request.beforeTaskId, it.request.afterTaskId) }
                        .toSet()
                reads.windows.pin(
                    columnId,
                    entry.token,
                    pins.intersect(
                        entry.window.items
                            .map { it.id }
                            .toSet(),
                    ),
                )
            }
        }

        fun rememberColumnViewport(
            columnId: Int,
            token: Long,
            viewport: BoardTaskViewport,
        ) {
            if (mutableState.value.read.tasks.columns[columnId]
                    ?.token != token
            ) {
                return
            }
            reads.windows.rememberViewport(columnId, token, viewport)
            colorViewports[columnId] = viewport
            updateTagColors()
        }

        fun retryTagColors() = tagColors.retry()

        fun restoreColumnViewport(
            columnId: Int,
            token: Long,
            viewport: BoardTaskViewport,
        ) {
            if (pendingMoves.isEmpty()) reads.windows.restoreViewport(columnId, token, viewport)
        }

        private fun updateTagColors() {
            val selection = readSelection ?: return
            val current = mutableState.value
            if (current.read.board == null) return
            colorViewports.keys.retainAll(current.read.tasks.columns.keys)
            val key = BoardTagColorKey(selection.owner, selection.workspaceId, selection.boardId, current.read.generation)
            tagColors.update(key, BoardTagColorNames.visible(current, colorViewports), retainedTagNames)
        }

        private fun publishTagColors(next: BoardTagColorState) {
            val selection = readSelection ?: return
            val current = mutableState.value
            val key = BoardTagColorKey(selection.owner, selection.workspaceId, selection.boardId, current.read.generation)
            if (next.key != key) return
            if (next.error?.deniesBoardAuthority() == true) {
                releaseAuthority(requireNotNull(next.error))
            } else {
                mutableState.value = current.copy(tagCatalog = next.tags, tagColorError = next.error)
            }
        }

        fun readColumnTasks(
            columnId: Int,
            token: Long,
            preceding: Boolean,
        ) {
            if (pendingMoves.isNotEmpty()) return
            if (preceding) reads.windows.previous(columnId, token) else reads.windows.more(columnId, token)
        }

        fun retryColumnTasks(
            columnId: Int,
            token: Long,
        ) {
            if (pendingMoves.isEmpty()) reads.windows.refresh(columnId, token)
        }

        fun rememberHeaderViewport(
            columnId: Int,
            offset: Int,
            readGeneration: Long,
        ) {
            if (readGeneration == mutableState.value.read.generation) reads.headers.rememberViewport(columnId, offset)
        }

        fun readColumns(
            preceding: Boolean,
            readGeneration: Long,
        ) {
            val current = mutableState.value
            if (readGeneration != current.read.generation || pendingMoves.isNotEmpty()) return
            reads.headers.read(preceding)
        }

        private companion object {
            const val MAX_PENDING_MOVES = 32
        }
    }

internal fun AppError.deniesBoardAuthority(): Boolean =
    this is AppError.Authentication || this is AppError.Access || this is AppError.FeatureDenied

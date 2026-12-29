package com.johnsontech.kanbantasker.feature.lists

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.ListConversionOutcome
import com.johnsontech.kanbantasker.core.model.ListItemConversion
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** A conversion is dispatched once; every subsequent uncertain action is a receipt read. */
internal class OwnedListConversionController(
    private val repositories: ListConversionRepositories,
    private val scope: CoroutineScope,
    private val store: ListConversionStateStore,
    private val confirmed: () -> Unit,
) {
    private val repository = requireNotNull(repositories.conversions)
    private val choices = ListConversionChoices(repositories, scope)
    private val reader = ListConversionSelectionReader(repositories)
    private var generation = 0L
    val boardActions = choices.boardActions
    val columnActions = choices.columnActions

    init {
        scope.launch {
            repositories.lists.collectionOwner.collect { owner ->
                if (store.editor?.owner != null && store.editor?.owner != owner) close()
            }
        }
        scope.launch { choices.boardState.collect { page -> store.editor?.let { store.set(it.copy(boardChoices = page)) } } }
        scope.launch { choices.columnState.collect { page -> store.editor?.let { store.set(it.copy(columnChoices = page)) } } }
        scope.launch {
            choices.state.collect { selection ->
                val editor = store.editor ?: return@collect
                if (selection.owner != editor.owner) return@collect
                store.set(
                    editor.copy(
                        selectedBoardId = selection.board?.id,
                        boardName = selection.board?.name,
                        selectedColumnId = selection.column?.id,
                        selectedColumnName = selection.column?.columnName,
                        columns = listOfNotNull(selection.column),
                        picker = selection.picker,
                        loadingColumns = selection.loading,
                        failure = selection.failure ?: editor.failure,
                    ),
                )
            }
        }
    }

    fun action(action: ListConversionAction) {
        when (action) {
            is ListConversionAction.Open -> open(action)
            ListConversionAction.Submit -> submit()
            ListConversionAction.Retry -> reconcile()
            ListConversionAction.Dismiss -> if (store.editor?.saving != true) close()
            else -> picker(action)
        }
    }

    fun close() {
        generation++
        choices.close()
        store.set(null)
    }

    private fun picker(action: ListConversionAction) {
        val editor = store.editor ?: return
        if (!editor.canChooseDestination) return
        when (action) {
            ListConversionAction.ShowBoards -> choices.showBoards()
            ListConversionAction.ShowColumns -> choices.showColumns()
            ListConversionAction.HidePicker -> choices.hidePicker()
            is ListConversionAction.SelectBoard -> choices.selectBoard(action.boardId)
            is ListConversionAction.SelectColumnId -> choices.selectColumn(action.columnId)
            else -> Unit
        }
    }

    private fun open(action: ListConversionAction.Open) {
        val workspace = store.uiState.workspaceId ?: return
        close()
        val token = generation
        scope.launch {
            val owner = action.expectedOwner ?: repositories.lists.collectionOwner.first() ?: return@launch
            if (repositories.lists.collectionOwner.first() != owner || token != generation) return@launch
            store.set(
                ListConversionEditorState(
                    workspace,
                    action.listId,
                    action.item.id,
                    action.item.title,
                    null,
                    owner = owner,
                    loadingColumns = true,
                    recoveryBlocked = true,
                ),
            )
            choices.begin(owner, workspace)
            val item = reader.source(owner, workspace, action.listId, action.item.id)
            if (!owns(owner, token)) return@launch
            if (item is Outcome.Failure) {
                fail(item.error)
                return@launch
            }
            store.set(store.editor?.copy(itemTitle = (item as Outcome.Success).value.title, loadingColumns = false))
            readPending(owner, token)
        }
    }

    private fun submit() {
        val editor = store.editor ?: return
        val (owner, target) = editor.submission() ?: return
        val token = ++generation
        store.set(editor.copy(saving = true, failure = null))
        scope.launch {
            val selected = reader.read(owner, target)
            if (!owns(owner, token)) return@launch
            if (selected is Outcome.Failure) {
                fail(selected.error)
                return@launch
            }
            val selection = (selected as Outcome.Success).value
            val result =
                repository.submit(
                    owner,
                    ListItemConversion(
                        target.workspaceId,
                        target.listId,
                        target.itemId,
                        target.boardId,
                        selection.column.columnName,
                        expectedColumnId = target.columnId,
                    ),
                )
            if (!owns(owner, token)) return@launch
            when (result) {
                is Outcome.Success -> complete()
                is Outcome.Failure -> {
                    fail(result.error)
                    readPending(owner, token)
                }
            }
        }
    }

    private fun reconcile() {
        val editor = store.editor ?: return
        val owner = editor.owner ?: return
        if (editor.saving) return
        val token = ++generation
        store.set(editor.copy(saving = true, failure = null))
        scope.launch {
            val recovery = editor.recovery
            if (recovery == null) {
                readPending(owner, token)
                return@launch
            }
            val result = repository.status(owner, recovery)
            if (!owns(owner, token)) return@launch
            when (result) {
                is Outcome.Failure -> fail(result.error)
                is Outcome.Success ->
                    if (result.value.outcome == ListConversionOutcome.COMPLETED) {
                        complete()
                    } else {
                        fail(
                            AppError.Conflict(
                                "The result cannot be confirmed. Contact support to reconcile it. Conversion will not be sent again.",
                            ),
                        )
                    }
            }
        }
    }

    private suspend fun readPending(
        owner: CollectionOwner,
        token: Long,
    ) {
        val editor = store.editor ?: return
        val result = repository.pending(owner, editor.workspaceId, editor.listId, editor.itemId)
        if (!owns(owner, token)) return
        when (result) {
            is Outcome.Success ->
                store.set(
                    store.editor?.copy(
                        recovery = result.value,
                        recoveryBlocked = false,
                        saving = false,
                        failure =
                            if (result.value !=
                                null
                            ) {
                                AppError.Conflict(
                                    "A conversion may already have created a task. Check its result before taking any further action.",
                                )
                            } else {
                                store.editor?.failure
                            },
                    ),
                )
            is Outcome.Failure ->
                store.set(
                    store.editor?.copy(recoveryBlocked = true, saving = false, loadingColumns = false, failure = result.error),
                )
        }
    }

    private suspend fun owns(
        owner: CollectionOwner,
        token: Long,
    ): Boolean {
        val actual = repositories.lists.collectionOwner.first()
        return token == generation && store.editor?.owner == owner && actual == owner
    }

    private fun fail(error: AppError) = store.set(store.editor?.copy(saving = false, loadingColumns = false, failure = error))

    private fun complete() {
        choices.close()
        store.complete()
        confirmed()
    }
}

package com.johnsontech.kanbantasker.feature.boards

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.TaskEditorRepository
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.TaskEditorContent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

internal class TaskEditorLoader(
    private val repository: TaskEditorRepository,
    private val store: TaskEditorStateStore,
    private val scope: CoroutineScope,
    private val onReady: (TaskEditorOpenRequest, TaskEditorContent, Long, CollectionOwner) -> Unit,
    private val onAuthorityChanged: () -> Unit,
    private val resolveTaskId: (TaskEditorOpenRequest, CollectionOwner) -> Int? = { request, _ -> request.taskId },
) {
    private var request: TaskEditorOpenRequest? = null
    private var owner: CollectionOwner? = null
    private var job: Job? = null

    init {
        scope.launch {
            repository.collectionOwner.collect { next ->
                if (owner != null && owner != next) invalidate()
            }
        }
    }

    fun open(next: TaskEditorOpenRequest) {
        require(next.workspaceId > 0 && next.boardId > 0 && (next.taskId == null || next.taskId > 0))
        if (request == next) return
        request = next
        start(next)
    }

    fun retry() {
        if (!store.value.initializing) request?.let(::start)
    }

    fun close() {
        job?.cancel()
        request = null
        owner = null
    }

    fun rejectAuthority(error: AppError) = invalidate(error)

    private fun start(next: TaskEditorOpenRequest) {
        job?.cancel()
        val token = store.generation.advance()
        store.replace(initialState(next).copy(initializing = true))
        job =
            scope.launch {
                val capturedOwner = repository.collectionOwner.first()
                if (!store.generation.owns(token)) return@launch
                owner = capturedOwner
                if (capturedOwner == null) {
                    fail(AppError.Authentication("Sign in to load this task."), token)
                    return@launch
                }
                when (val result = repository.load(next.workspaceId, next.boardId, resolveTaskId(next, capturedOwner), capturedOwner)) {
                    is Outcome.Success -> if (store.generation.owns(token)) onReady(next, result.value, token, capturedOwner)
                    is Outcome.Failure -> fail(result.error, token)
                }
            }
    }

    private fun fail(
        error: AppError,
        token: Long,
    ) {
        if (store.generation.owns(token)) store.update { copy(initializing = false, initializationFailure = error) }
    }

    private fun invalidate(error: AppError = AppError.Access("Sign in and validate cloud access again.")) {
        job?.cancel()
        store.generation.advance()
        owner = null
        onAuthorityChanged()
        request?.let {
            store.replace(
                initialState(it).copy(initializationFailure = error),
            )
        }
    }
}

private fun initialState(request: TaskEditorOpenRequest) =
    TaskEditorUiState(
        workspaceId = request.workspaceId,
        routeBoardId = request.boardId,
        requestedTaskId = request.taskId,
    )

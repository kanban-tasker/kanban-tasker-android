package com.johnsontech.kanbantasker.feature.boards

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.TagSelectionRepository
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.TagSelection
import com.johnsontech.kanbantasker.core.model.TaskTag
import com.johnsontech.kanbantasker.core.ui.TaskTagPresentationResolver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

internal data class BoardTagColorKey(
    val owner: CollectionOwner,
    val workspaceId: Int,
    val boardId: Int,
    val readGeneration: Long,
)

internal data class BoardTagColorState(
    val key: BoardTagColorKey? = null,
    val tags: List<TaskTag> = emptyList(),
    val error: AppError? = null,
)

/** Visible badge colors only; one owned reader, bounded retention and no catalog/mutation reload fanout. */
internal class BoardTagColorWindow(
    private val repository: TagSelectionRepository,
    private val scope: CoroutineScope,
    private val nowMillis: () -> Long = { System.nanoTime() / 1_000_000L },
) {
    private val mutableState = MutableStateFlow(BoardTagColorState())
    val state = mutableState.asStateFlow()
    private var key: BoardTagColorKey? = null
    private var desired = emptySet<String>()
    private var retained = emptySet<String>()
    private val resolved = mutableMapOf<String, TaskTag?>()
    private var job: Job? = null
    private var retryDeadline = 0L

    fun update(
        next: BoardTagColorKey,
        names: Set<String>,
        retainedNames: Set<String> = names,
    ) {
        require(names.size <= MAX_NAMES)
        require(retainedNames.size <= MAX_NAMES && retainedNames.containsAll(names))
        if (key != next) {
            close()
            key = next
        }
        desired = names.toSet()
        retained = retainedNames.toSet()
        resolved.keys.retainAll(retained)
        publish()
        start()
    }

    fun close() {
        job?.cancel()
        job = null
        key = null
        desired = emptySet()
        retained = emptySet()
        resolved.clear()
        retryDeadline = 0
        mutableState.value = BoardTagColorState()
    }

    fun retry() {
        if (nowMillis() < retryDeadline) return
        mutableState.value = state.value.copy(error = null)
        start()
    }

    private fun start() {
        if (job?.isActive == true || state.value.error != null || nowMillis() < retryDeadline) return
        val captured = key ?: return
        if (desired.all(resolved::containsKey)) return
        job = scope.launch { load(captured) }
    }

    private suspend fun load(captured: BoardTagColorKey) {
        delay(COALESCE_MILLIS)
        while (key == captured) {
            val pending = desired.filterNot(resolved::containsKey)
            if (pending.isEmpty()) return
            val batch = selectionBatch(pending)
            if (batch.isEmpty()) {
                fail(AppError.Unexpected("A visible tag name exceeds the supported selection size."))
                return
            }
            if (!readBatch(captured, batch)) return
        }
    }

    private suspend fun readBatch(
        captured: BoardTagColorKey,
        batch: Set<String>,
    ): Boolean =
        when (val result = repository.selection(captured.workspaceId, batch, captured.owner)) {
            is Outcome.Success -> key == captured && accept(result.value, batch)
            is Outcome.Failure -> {
                if (key == captured) fail(result.error)
                false
            }
        }

    private fun accept(
        selection: TagSelection,
        requested: Set<String>,
    ): Boolean {
        if (selection.collectionVersion.isBlank() ||
            selection.items.size != requested.size ||
            selection.items.map { it.name }.toSet() != requested
        ) {
            fail(AppError.Unexpected("The tag color selection was incomplete."))
            return false
        }
        selection.items.filter { it.name in retained }.forEach { resolved[it.name] = it.selected }
        publish()
        return true
    }

    private fun fail(error: AppError) {
        if (error is AppError.RateLimited) retryDeadline = nowMillis() + error.retryAfterMillis.coerceAtLeast(0)
        mutableState.value = state.value.copy(error = error)
    }

    private fun publish() {
        mutableState.value = state.value.copy(key = key, tags = desired.mapNotNull(resolved::get).distinctBy { it.id })
    }

    private fun selectionBatch(names: List<String>): Set<String> {
        var length = 0
        val batch = linkedSetOf<String>()
        for (name in names) {
            val nextLength = length + name.length + if (batch.isEmpty()) 0 else 1
            if (nextLength > MAX_SELECTION_TEXT) break
            batch += name
            length = nextLength
        }
        return batch
    }

    companion object {
        const val MAX_NAMES =
            BoardTaskWindows.MAX_COLUMNS * BoardTaskWindowRetention.LIMIT *
                TaskTagPresentationResolver.DEFAULT_VISIBLE_TAG_COUNT + 32 * TaskTagPresentationResolver.DEFAULT_VISIBLE_TAG_COUNT
        const val MAX_SELECTION_TEXT = 2000
        const val COALESCE_MILLIS = 100L
    }
}

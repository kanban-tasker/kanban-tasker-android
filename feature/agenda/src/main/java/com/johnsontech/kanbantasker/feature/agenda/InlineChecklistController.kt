package com.johnsontech.kanbantasker.feature.agenda

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.TaskChecklistRepository
import com.johnsontech.kanbantasker.core.domain.TaskMutationKind
import com.johnsontech.kanbantasker.core.domain.TaskMutationSignal
import com.johnsontech.kanbantasker.core.domain.TaskMutationSignals
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.TaskChecklistPageQuery
import com.johnsontech.kanbantasker.core.model.TaskStep
import com.johnsontech.kanbantasker.core.model.TaskStepCompletionCommand
import com.johnsontech.kanbantasker.core.ui.InlineChecklistAction
import com.johnsontech.kanbantasker.core.ui.InlineChecklistKey
import com.johnsontech.kanbantasker.core.ui.InlineChecklistState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/** Visible cards share one page; a bounded recent set preserves height on short return scrolls. */
internal class InlineChecklistController(
    private val repository: TaskChecklistRepository,
    owners: Flow<CollectionOwner?>,
    private val mutations: TaskMutationSignals,
    private val scope: CoroutineScope,
) {
    private val entries = mutableMapOf<InlineChecklistKey, Entry>()
    private val idle = linkedSetOf<InlineChecklistKey>()
    private val reads = Semaphore(4)
    private var owner: CollectionOwner? = null
    private var publication = 0L
    private val mutableState = MutableStateFlow<Map<InlineChecklistKey, InlineChecklistState>>(emptyMap())
    val state = mutableState.asStateFlow()

    init {
        scope.launch { owners.collect(::changeOwner) }
        scope.launch {
            mutations.events.collect { signal ->
                entries.keys
                    .filter { it.workspaceId == signal.workspaceId && it.taskId == signal.taskId }
                    .filter { it in idle || mutableState.value[it]?.error == null }
                    .forEach(::refresh)
            }
        }
    }

    fun dispatch(action: InlineChecklistAction) {
        when (action) {
            is InlineChecklistAction.Attach -> attach(action)
            is InlineChecklistAction.Detach -> detach(action)
            is InlineChecklistAction.Refresh -> refresh(action.key)
            is InlineChecklistAction.Expand -> update(action.key) { copy(visibleCount = (visibleCount + 5).coerceAtMost(20)) }
            is InlineChecklistAction.Collapse -> update(action.key) { copy(visibleCount = 3) }
            is InlineChecklistAction.Toggle -> toggle(action)
        }
    }

    fun refreshVisible() {
        idle.toList().forEach(::retire)
        entries.keys.toList().forEach(::refresh)
    }

    private fun changeOwner(next: CollectionOwner?) {
        if (next == owner) return
        owner = next
        entries.values.forEach { it.job?.cancel() }
        val leases = entries.filterValues { it.leases.isNotEmpty() }.mapValues { it.value.leases.toMutableSet() }
        entries.clear()
        idle.clear()
        mutableState.value = emptyMap()
        leases.forEach { (key, values) ->
            entries[key] = Entry(values)
            load(key)
        }
    }

    private fun attach(action: InlineChecklistAction.Attach) {
        val key = action.key
        if (key.workspaceId <= 0 || key.boardId <= 0 || key.taskId <= 0) return
        val existing = entries[key]
        if (existing != null) {
            idle.remove(key)
            existing.leases.add(action.lease)
            return
        }
        entries[key] = Entry(mutableSetOf(action.lease))
        load(key)
    }

    private fun detach(action: InlineChecklistAction.Detach) {
        val entry = entries[action.key] ?: return
        entry.leases.remove(action.lease)
        if (entry.leases.isNotEmpty()) return
        val shown = mutableState.value[action.key]
        if (!entry.saving && entry.job?.isActive != true && shown?.canToggle == true) {
            idle.remove(action.key)
            idle.add(action.key)
            while (idle.size > MAX_IDLE_PREVIEWS) retire(idle.first())
            return
        }
        retire(action.key)
    }

    private fun retire(key: InlineChecklistKey) {
        val entry = entries[key] ?: return
        // Do not cancel an already dispatched write. Its result still invalidates summary readers.
        if (!entry.saving) entry.job?.cancel()
        entries.remove(key)
        idle.remove(key)
        mutableState.update { it - key }
    }

    private fun refresh(key: InlineChecklistKey) {
        if (key in idle) {
            retire(key)
            return
        }
        val entry = entries[key] ?: return
        if (entry.saving || entry.job?.isActive == true) {
            entry.refreshPending = true
            return
        }
        load(key)
    }

    private fun load(key: InlineChecklistKey) {
        val entry = entries[key] ?: return
        val captured = owner
        if (captured == null) {
            publish(key, InlineChecklistState(loading = false, error = "Sign in to load the checklist."))
            return
        }
        update(key) { copy(loading = true, error = null) }
        entry.refreshPending = false
        entry.job =
            scope.launch {
                val result =
                    reads.withPermit {
                        repository.page(
                            captured,
                            TaskChecklistPageQuery(key.workspaceId, key.taskId, pageSize = InlineChecklistState.MAX_INLINE_STEPS),
                        )
                    }
                if (!owns(key, entry, captured)) return@launch
                when (result) {
                    is Outcome.Success ->
                        update(key) {
                            copy(
                                steps = result.value.page.items,
                                total = result.value.page.totalCount,
                                completed = result.value.completedCount,
                                publication = ++this@InlineChecklistController.publication,
                                loading = false,
                                error = null,
                            )
                        }
                    is Outcome.Failure -> update(key) { afterReadFailure(result.error) }
                }
                entry.job = null
                if (entry.refreshPending) load(key)
            }
    }

    private fun toggle(action: InlineChecklistAction.Toggle) {
        val key = action.key
        val entry = entries[key] ?: return
        val captured = owner ?: return
        val current = mutableState.value[key] ?: return
        if (entry.leases.isEmpty() || !current.admits(action)) return
        entry.saving = true
        update(key) {
            replacingStep(action.step.copy(isComplete = !action.step.isComplete)).copy(
                saving = true,
                publication = ++this@InlineChecklistController.publication,
            )
        }
        entry.job =
            scope.launch {
                val result =
                    repository.setCompletion(
                        captured,
                        TaskStepCompletionCommand(key.workspaceId, key.taskId, action.step.id, !action.step.isComplete),
                    )
                if (owner != captured) return@launch
                entry.saving = false
                if (owns(key, entry, captured)) applyResult(action, result)
                entry.job = null
                // Never replay an uncertain write. Refresh is a read; both success and failure can
                // have changed server state, so invalidate summaries without touching editor drafts.
                mutations.publish(
                    TaskMutationSignal(key.workspaceId, key.taskId, key.boardId, key.boardId, TaskMutationKind.CHECKLIST_CHANGED),
                )
            }
    }

    private fun applyResult(
        action: InlineChecklistAction.Toggle,
        result: Outcome<TaskStep>,
    ) {
        when (result) {
            is Outcome.Success ->
                update(action.key) {
                    replacingStep(result.value).copy(
                        saving = false,
                        publication = ++this@InlineChecklistController.publication,
                    )
                }
            is Outcome.Failure ->
                update(action.key) {
                    replacingStep(action.step).copy(
                        saving = false,
                        error = "Could not confirm the change. Refresh the checklist before trying again.",
                    )
                }
        }
    }

    private fun owns(
        key: InlineChecklistKey,
        entry: Entry,
        captured: CollectionOwner,
    ): Boolean = owner == captured && entries[key] === entry

    private fun update(
        key: InlineChecklistKey,
        transform: InlineChecklistState.() -> InlineChecklistState,
    ) {
        if (key !in entries) return
        publish(key, (mutableState.value[key] ?: InlineChecklistState()).transform())
    }

    private fun publish(
        key: InlineChecklistKey,
        value: InlineChecklistState,
    ) {
        mutableState.update { it + (key to value) }
    }

    private class Entry(
        val leases: MutableSet<Any>,
        var job: Job? = null,
        var saving: Boolean = false,
        var refreshPending: Boolean = false,
    )
}

private const val MAX_IDLE_PREVIEWS = 32

private fun InlineChecklistState.admits(action: InlineChecklistAction.Toggle): Boolean =
    canToggle && action.publication == publication && action.step in visibleSteps

private fun InlineChecklistState.replacingStep(saved: TaskStep): InlineChecklistState {
    val previous = steps.firstOrNull { it.id == saved.id } ?: return this
    val delta = (if (saved.isComplete) 1 else 0) - (if (previous.isComplete) 1 else 0)
    return copy(
        steps = steps.map { if (it.id == saved.id) saved else it },
        completed = completed?.let { (it + delta).coerceIn(0, total ?: Int.MAX_VALUE) },
    )
}

private fun InlineChecklistState.afterReadFailure(error: AppError): InlineChecklistState {
    val denied =
        error is AppError.Access || error is AppError.Authentication || error is AppError.FeatureDenied || error is AppError.NotFound
    return if (denied) InlineChecklistState(loading = false, error = error.message) else copy(loading = false, error = error.message)
}

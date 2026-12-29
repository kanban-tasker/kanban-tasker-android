package com.johnsontech.kanbantasker.feature.boards

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.domain.BoardColumnPageRepository
import com.johnsontech.kanbantasker.core.model.BoardColumnPageQuery
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Independent manual-order catalog: board search and visible task actors cannot pin its navigation. */
internal class ColumnManagerWindow(
    reader: BoardColumnPageRepository,
    scope: CoroutineScope,
    nowMillis: () -> Long = { System.nanoTime() / 1_000_000L },
) {
    private val headers = BoardHeaderWindow(reader, scope, nowMillis)
    private val mutableState = MutableStateFlow(ColumnManagerWindowState())
    val state = mutableState.asStateFlow()
    val isOpen: Boolean get() = open
    private var open = false
    private var owner: CollectionOwner? = null
    private var epoch = 0L
    private var restoring = false
    private var restoreReads = 0
    private var requiredReadVersion = -1L

    init {
        scope.launch { headers.state.collect(::publish) }
        scope.launch { reader.collectionOwner.collect { next -> if (open && next != owner) close() } }
    }

    fun open(
        selection: BoardHeaderSelection,
        restored: ColumnManagerUiState = ColumnManagerUiState(),
    ) {
        close()
        open = true
        owner = selection.owner
        restoring = restored.dirty
        mutableState.value = ColumnManagerWindowState(epoch, active = true, order = restored.copy(readRequired = true))
        headers.open(selection.copy(filters = BoardColumnPageQuery(archive = "all", anchorColumnId = selection.filters.anchorColumnId)))
    }

    fun close() {
        open = false
        owner = null
        epoch++
        restoring = false
        restoreReads = 0
        requiredReadVersion = -1L
        headers.close()
        mutableState.value = ColumnManagerWindowState(epoch)
    }

    fun move(
        id: Int,
        delta: Int,
    ) {
        if (!state.value.ready) return
        mutableState.value = state.value.copy(order = state.value.order.move(id, delta))
        pinDraft()
    }

    fun read(
        preceding: Boolean,
        generation: Long,
    ) {
        val current = state.value
        if (generation != current.generation || !canBrowse(current)) return
        val edge = if (preceding) current.headers.items.firstOrNull() else current.headers.items.lastOrNull()
        edge?.let { headers.rememberViewport(it.column.id, 0) }
        headers.read(preceding)
    }

    fun refresh(generation: Long) {
        if (generation == state.value.generation && !state.value.order.saving) headers.refresh()
    }

    private fun canBrowse(current: ColumnManagerWindowState): Boolean = current.ready && !current.order.dirty && !current.order.saving

    fun updateOrder(next: ColumnManagerUiState) {
        if (!open) return
        if (next.readRequired) requiredReadVersion = state.value.headers.readVersion
        mutableState.value = state.value.copy(order = next)
        pinDraft()
    }

    private fun publish(next: BoardHeaderWindowState) {
        if (!open) return
        val current = state.value
        val order = current.order
        if (!next.loaded || next.loading || next.error != null) {
            mutableState.value = current.copy(headers = next, order = order.copy(readRequired = true, error = next.error ?: order.error))
        } else if (restoring) {
            restore(next)
        } else {
            mutableState.value =
                current.copy(headers = next, order = reconciledOrder(order, next))
            pinDraft()
        }
    }

    private fun reconciledOrder(
        order: ColumnManagerUiState,
        next: BoardHeaderWindowState,
    ): ColumnManagerUiState {
        val readRequired = next.readVersion <= requiredReadVersion
        val error = if (order.readRequired && !readRequired) null else order.error
        return order.rebase(next.items.map { it.column.id }).copy(readRequired = readRequired, error = error)
    }

    private fun restore(next: BoardHeaderWindowState) {
        val current = state.value
        val retained = next.items.map { it.column.id }.toSet()
        if (current.order.authoritativeOrder.all(retained::contains)) {
            restoring = false
            mutableState.value =
                current.copy(headers = next, order = current.order.rebase(next.items.map { it.column.id }).copy(readRequired = false))
            pinDraft()
        } else if (next.hasMore && ++restoreReads < MAX_RESTORE_READS && next.items.size < BoardHeaderWindowPlan.LIMIT) {
            mutableState.value = current.copy(headers = next, order = current.order.copy(readRequired = true))
            headers.read(false)
        } else {
            mutableState.value =
                current.copy(
                    headers = next,
                    order =
                        current.order.copy(
                            readRequired = true,
                            error = AppError.Conflict("This saved column order changed. Discard it to read a fresh order."),
                        ),
                )
        }
    }

    private fun pinDraft() {
        val current = state.value
        val retained =
            current.headers.items
                .map { it.column.id }
                .toSet()
        val pins =
            if (current.order.dirty) {
                current.order.authoritativeOrder
                    .filter(retained::contains)
                    .toSet()
            } else {
                emptySet()
            }
        headers.pin(pins)
    }

    private companion object {
        const val MAX_RESTORE_READS = 2
    }
}

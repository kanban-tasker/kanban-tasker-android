@file:Suppress("FunctionNaming")

package com.johnsontech.kanbantasker.feature.boards

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import java.util.TimeZone

/** The route saves only bounded UI bookmarks, never task records or server cursors. */
internal data class BoardRouteViewportIdentity(
    val owner: CollectionOwner,
    val workspaceId: Int,
    val boardId: Int,
    val query: String,
    val archived: Boolean,
    val sort: BoardTaskSort,
    val selectedColumnId: Int?,
    val timeZoneId: String,
    val windowGeneration: Long,
) {
    fun savedFields(): List<Any> =
        listOf(
            owner.environment,
            owner.accountId,
            owner.sessionGeneration,
            owner.accessGeneration,
            workspaceId,
            boardId,
            query,
            archived,
            sort.name,
            selectedColumnId ?: 0,
            timeZoneId,
            windowGeneration,
        )

    companion object {
        fun from(state: BoardUiState): BoardRouteViewportIdentity? {
            val owner = state.read.owner ?: return null
            val board = state.read.board ?: return null
            val workspaceId = state.workspaceId
            if (workspaceId == null || board.id != state.boardId || board.workspaceId != workspaceId) return null
            return BoardRouteViewportIdentity(
                owner,
                workspaceId,
                board.id,
                state.search.trim(),
                state.showArchived,
                state.sort,
                state.selectedColumnId,
                TimeZone.getDefault().id,
                state.read.tasks.generation,
            )
        }
    }
}

internal data class BoardColumnRouteViewport(
    val expanded: Boolean = false,
    val viewport: BoardTaskViewport? = null,
)

internal class BoardRouteViewportState(
    val identity: BoardRouteViewportIdentity?,
) {
    private val columns = mutableStateMapOf<Int, BoardColumnRouteViewport>()
    private val recent = linkedSetOf<Int>()
    var header: BoardTaskViewport? by mutableStateOf(null)
        private set

    fun column(id: Int): BoardColumnRouteViewport = columns[id] ?: BoardColumnRouteViewport()

    fun toggleExpanded(id: Int) = put(id, column(id).copy(expanded = !column(id).expanded))

    fun rememberTask(
        columnId: Int,
        viewport: BoardTaskViewport,
    ) {
        if (viewport.taskId <= 0) return
        put(columnId, column(columnId).copy(viewport = viewport.copy(offset = viewport.offset.coerceAtLeast(0))))
    }

    fun rememberHeader(
        id: Int,
        offset: Int,
    ) {
        if (id > 0) header = BoardTaskViewport(id, offset.coerceAtLeast(0))
    }

    private fun put(
        id: Int,
        value: BoardColumnRouteViewport,
    ) {
        if (id <= 0) return
        recent.remove(id)
        recent.add(id)
        columns[id] = value
        while (recent.size > MAX_COLUMNS) columns.remove(recent.first().also(recent::remove))
    }

    fun save(): List<Any>? {
        val scope = identity ?: return null
        return listOf(
            scope.savedFields(),
            listOf(header?.taskId ?: 0, header?.offset ?: 0),
            recent.map { id ->
                val record = column(id)
                listOf(id, record.expanded, record.viewport?.taskId ?: 0, record.viewport?.offset ?: 0)
            },
        )
    }

    companion object {
        const val MAX_COLUMNS = 32

        fun restore(
            expected: BoardRouteViewportIdentity?,
            saved: List<Any>,
        ): BoardRouteViewportState? {
            if (expected == null || saved.size != 3 || saved[0] != expected.savedFields()) return null
            val state = BoardRouteViewportState(expected)
            return state.takeIf { it.restoreValues(saved) }
        }
    }

    private fun restoreValues(saved: List<Any>): Boolean {
        val header = saved[1] as? List<*> ?: return false
        val records = saved[2] as? List<*> ?: return false
        val validSize = header.size == 2 && records.size <= MAX_COLUMNS
        return validSize && restoreHeader(header) && records.all(::restoreColumn)
    }

    private fun restoreHeader(values: List<*>): Boolean {
        val id = values[0] as? Int ?: return false
        val offset = values[1] as? Int ?: return false
        if (id < 0 || offset < 0) return false
        rememberHeader(id, offset)
        return true
    }

    private fun restoreColumn(value: Any?): Boolean {
        val record = savedColumn(value) ?: return false
        if (columns.containsKey(record.id)) return false
        put(
            record.id,
            BoardColumnRouteViewport(record.expanded, record.taskId.takeIf { it > 0 }?.let { BoardTaskViewport(it, record.offset) }),
        )
        return true
    }

    private fun savedColumn(value: Any?): SavedBoardColumn? {
        val fields = value as? List<*> ?: return null
        val numbers = fields.filterIsInstance<Int>()
        if (fields.size != 4 || numbers.size != 3 || fields[1] !is Boolean) return null
        return SavedBoardColumn(numbers[0], fields[1] as Boolean, numbers[1], numbers[2]).takeIf(SavedBoardColumn::valid)
    }
}

private data class SavedBoardColumn(
    val id: Int,
    val expanded: Boolean,
    val taskId: Int,
    val offset: Int,
) {
    fun valid(): Boolean = id > 0 && taskId >= 0 && offset >= 0
}

@Composable
internal fun rememberBoardRouteViewportState(state: BoardUiState): BoardRouteViewportState {
    val identity = BoardRouteViewportIdentity.from(state)
    return rememberSaveable(
        identity,
        saver = Saver(save = { it.save() }, restore = { BoardRouteViewportState.restore(identity, it) }),
    ) { BoardRouteViewportState(identity) }
}

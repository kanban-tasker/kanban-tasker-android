package com.johnsontech.kanbantasker.feature.boards

import androidx.lifecycle.SavedStateHandle
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.BoardCatalogRepository
import com.johnsontech.kanbantasker.core.domain.BoardColumnMutationRepository
import com.johnsontech.kanbantasker.core.domain.BoardColumnPageRepository
import com.johnsontech.kanbantasker.core.domain.BoardRepository
import com.johnsontech.kanbantasker.core.domain.BoardTaskMoveRepository
import com.johnsontech.kanbantasker.core.domain.BoardTaskPageRepository
import com.johnsontech.kanbantasker.core.domain.TagSelectionRepository
import com.johnsontech.kanbantasker.core.model.Board
import com.johnsontech.kanbantasker.core.model.BoardCatalogPage
import com.johnsontech.kanbantasker.core.model.BoardColumnPageQuery
import com.johnsontech.kanbantasker.core.model.BoardColumnSummary
import com.johnsontech.kanbantasker.core.model.BoardColumnSummaryPage
import com.johnsontech.kanbantasker.core.model.BoardTaskMove
import com.johnsontech.kanbantasker.core.model.BoardTaskPageQuery
import com.johnsontech.kanbantasker.core.model.BoardTaskSummary
import com.johnsontech.kanbantasker.core.model.BoardTaskSummaryPage
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.CollectionPage
import com.johnsontech.kanbantasker.core.model.KanbanColumn
import com.johnsontech.kanbantasker.core.model.KanbanTask
import com.johnsontech.kanbantasker.core.model.MoveTaskResult
import com.johnsontech.kanbantasker.core.model.SelectedTag
import com.johnsontech.kanbantasker.core.model.TagSelection
import com.johnsontech.kanbantasker.core.model.TaskOrder
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle

/** Authoritative test records exposed only through the same bounded ports as the real route. */
internal class BoardViewModelReadFixture :
    BoardCatalogRepository,
    BoardColumnPageRepository,
    BoardTaskPageRepository {
    private val tagSelection =
        object : TagSelectionRepository {
            override suspend fun selection(
                workspaceId: Int,
                names: Set<String>,
                expectedOwner: CollectionOwner,
            ): Outcome<TagSelection> = Outcome.Success(TagSelection("100", names.map { SelectedTag(it, null) }))
        }
    override val collectionOwner = MutableStateFlow<CollectionOwner?>(CollectionOwner("local", 5, 1, 1))
    val metadataReads = mutableListOf<Int>()
    val headerReads = mutableListOf<BoardColumnPageQuery>()
    val taskReads = mutableListOf<BoardTaskPageQuery>()
    var version = "100"
    var metadataResult: (suspend (Int) -> Outcome<Board>)? = null
    var headerFailure: com.johnsontech.kanbantasker.core.common.AppError? = null
    var taskFailure: com.johnsontech.kanbantasker.core.common.AppError? = null
    private val records = mutableMapOf<Int, Record>()

    fun set(
        boardId: Int = 10,
        columns: List<KanbanColumn> = defaultColumns(boardId),
        tasks: List<BoardTaskSummary> = emptyList(),
    ) {
        records[boardId] = Record(Board(boardId, workspaceId = 1, name = "Board $boardId"), columns, tasks)
    }

    fun setMetadata(board: Board) {
        records[board.id] = record(board.id).copy(board = board)
    }

    fun setTasks(
        boardId: Int,
        rows: List<BoardTaskSummary>,
    ) {
        records[boardId] = record(boardId).copy(tasks = rows)
    }

    fun commit(intent: BoardTaskMove): MoveTaskResult {
        val current = record(intent.boardId)
        val target = current.tasks.filter { it.category == intent.category && it.id != intent.taskId }.sortedBy { it.positionKey }
        val after = target.singleOrNull { it.id == intent.afterTaskId }?.positionKey
        val before = target.singleOrNull { it.id == intent.beforeTaskId }?.positionKey
        val position =
            when {
                after != null && before != null -> after + (before - after) / 2
                before != null -> before - 10
                after != null -> after + 10
                else -> (target.lastOrNull()?.positionKey ?: 0) + 10
            }
        val task = committedReceipt(intent).task.copy(positionKey = position)
        val result =
            MoveTaskResult(
                task,
                listOf(TaskOrder(task.id, task.category, position)),
                intent.clientMoveId,
                (intent.collectionVersion.toLong() + 7).toString(),
            )
        val rows =
            current.tasks.map { row ->
                if (row.id == intent.taskId) row.copy(category = intent.category, positionKey = result.task.positionKey) else row
            }
        records[intent.boardId] = current.copy(tasks = rows)
        version = requireNotNull(result.collectionVersion)
        return result
    }

    fun model(
        repository: BoardRepository,
        moves: BoardTaskMoveRepository,
        mutations: BoardColumnMutationRepository,
        saved: SavedStateHandle = SavedStateHandle(),
        tags: TagSelectionRepository = tagSelection,
    ): BoardViewModel = BoardViewModel(repository, saved, this, moves, this, mutations, this, tags)

    fun tagSelection(): TagSelectionRepository = tagSelection

    override suspend fun metadata(
        workspaceId: Int,
        boardId: Int,
        expectedOwner: CollectionOwner?,
    ): Outcome<Board> {
        check(workspaceId == 1 && expectedOwner == collectionOwner.value)
        metadataReads += boardId
        return metadataResult?.invoke(boardId) ?: Outcome.Success(record(boardId).board)
    }

    override suspend fun page(
        workspaceId: Int,
        boardId: Int,
        query: BoardColumnPageQuery,
        expectedOwner: CollectionOwner,
    ): Outcome<BoardColumnSummaryPage> {
        check(workspaceId == 1 && expectedOwner == collectionOwner.value)
        headerReads += query
        headerFailure?.let { return Outcome.Failure(it) }
        val record = record(boardId)
        val tasks = record.tasks.filter { query.archive == "all" || !it.isArchived }.filter { it.title.contains(query.query, true) }
        val columns =
            record.columns.map { column ->
                BoardColumnSummary(column, tasks.count { it.category == column.columnName }.toLong(), column.columnName)
            }
        val page = bounded(columns, query.cursor, query.anchorColumnId, query.beforeColumnId) { it.column.id }
        return Outcome.Success(BoardColumnSummaryPage(page, tasks.size.toLong(), query.anchorColumnId != null))
    }

    override suspend fun page(
        workspaceId: Int,
        query: BoardTaskPageQuery,
        expectedOwner: CollectionOwner,
    ): Outcome<BoardTaskSummaryPage> {
        check(workspaceId == 1 && expectedOwner == collectionOwner.value)
        taskReads += query
        taskFailure?.let { return Outcome.Failure(it) }
        val record = record(query.boardId)
        val category = record.columns.single { it.id == query.effectiveColumnId }.columnName
        val tasks =
            record.tasks
                .filter { it.category == category && (query.archive == "all" || !it.isArchived) }
                .filter { it.title.contains(query.query, true) }
                .sortedWith(compareBy<BoardTaskSummary> { it.positionKey }.thenBy { it.id })
        return Outcome.Success(
            BoardTaskSummaryPage(
                bounded(tasks, query.cursor, query.anchorTaskId, query.beforeTaskId) { it.id },
                query.anchorTaskId != null || query.beforeTaskId != null,
            ),
        )
    }

    override suspend fun page(
        workspaceId: Int,
        query: String,
        cursor: String?,
        includeArchived: Boolean,
        anchorBoardId: Int?,
        expectedOwner: CollectionOwner?,
        beforeBoardId: Int?,
    ): Outcome<BoardCatalogPage> = error("The actual board must read one metadata record, never enumerate its catalog")

    private fun record(id: Int): Record =
        records.getOrPut(id) {
            Record(Board(id, workspaceId = 1, name = "Board $id"), defaultColumns(id), emptyList())
        }

    private fun <T> bounded(
        rows: List<T>,
        cursor: String?,
        anchor: Int?,
        before: Int?,
        id: (T) -> Int,
    ): CollectionPage<T> {
        val anchored = anchor?.let { value -> rows.indexOfFirst { id(it) == value }.coerceAtLeast(0) } ?: 0
        val end = before?.let { value -> rows.indexOfFirst { id(it) == value }.coerceAtLeast(0) }
        val start = if (end != null) (end - 50).coerceAtLeast(0) else cursor?.substringAfter("offset-")?.toInt() ?: anchored
        val stop = minOf(rows.size, end ?: (start + 50))
        val next = continuation(rows.size, start, stop, end)
        return CollectionPage(rows.subList(start, stop), next, version, rows.size)
    }

    private fun continuation(
        size: Int,
        start: Int,
        stop: Int,
        before: Int?,
    ): String? =
        if (before != null) {
            if (start > 0) "offset-$start" else null
        } else {
            if (stop < size) "offset-$stop" else null
        }

    private data class Record(
        val board: Board,
        val columns: List<KanbanColumn>,
        val tasks: List<BoardTaskSummary>,
    )

    companion object {
        fun defaultColumns(boardId: Int) = listOf(KanbanColumn(30, boardId, "Open", 0), KanbanColumn(31, boardId, "Review", 1))
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
internal fun TestScope.openBounded(
    model: BoardViewModel,
    boardId: Int = 10,
    visible: Set<Int>? = null,
) {
    model.open(1, boardId)
    advanceUntilIdle()
    model.setVisibleColumns(
        visible ?: model.state.value.read.headers.items
            .map {
                it.column.id
            }.take(8)
            .toSet(),
        model.state.value.read.generation,
    )
    advanceUntilIdle()
}

internal fun BoardUiState.rawTasks(columnId: Int): List<BoardTaskSummary> =
    read.tasks.columns[columnId]
        ?.window
        ?.items
        .orEmpty()

internal fun BoardUiState.presentedTasks(columnId: Int): List<BoardTaskSummary> {
    val header = read.headers.items.single { it.column.id == columnId }
    return BoardPendingPresentation
        .window(
            header,
            read.tasks.columns[columnId]?.window ?: BoardTaskWindowState(),
            moveOverlays,
        ).items
}

internal fun summaryTask(
    id: Int,
    category: String = "Open",
    boardId: Int = 10,
    position: Long = id.toLong() * 10,
): BoardTaskSummary = windowSummary(id).copy(boardId = boardId, title = "Task $id", category = category, positionKey = position)

internal fun committedReceipt(intent: BoardTaskMove): MoveTaskResult {
    val task =
        KanbanTask(
            intent.taskId,
            intent.boardId,
            "Task ${intent.taskId}",
            category = intent.category,
            positionKey = 15L + intent.taskId,
            isArchived = intent.isArchived,
        )
    return MoveTaskResult(
        task,
        listOf(TaskOrder(task.id, task.category, task.positionKey)),
        intent.clientMoveId,
        (intent.collectionVersion.toLong() + 7).toString(),
    )
}

internal fun BoardViewModel.drop(
    taskId: Int,
    targetColumnId: Int,
    before: Int? = null,
    after: Int? = null,
) = move(BoardDropIntent(taskId, targetColumnId, before, after, state.value.read.generation))

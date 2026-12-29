package com.johnsontech.kanbantasker.feature.agenda

import com.johnsontech.kanbantasker.core.model.Board
import com.johnsontech.kanbantasker.core.model.KanbanTask
import com.johnsontech.kanbantasker.core.model.MyPlateAgenda
import com.johnsontech.kanbantasker.core.model.TaskDueDate
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale

internal data class MyPlatePresentationRequest(
    val agenda: MyPlateAgenda?,
    val query: String,
    val filters: MyPlateFilters,
    val grouping: MyPlateGrouping,
    val expandedGroups: Set<MyPlateGroupIdentity> = emptySet(),
    val context: MyPlatePresentationContext = MyPlatePresentationContext(),
)

internal data class MyPlatePresentationContext(
    val fallbackWorkspaceId: Int? = null,
    val now: Instant = Instant.now(),
    val zoneId: ZoneId = ZoneId.systemDefault(),
)

internal object MyPlatePresentationPolicy {
    fun present(request: MyPlatePresentationRequest): MyPlatePresentation {
        val value = request.agenda ?: MyPlateAgenda()
        val context = request.context
        val boards = boardOptions(value.boards, context.fallbackWorkspaceId)
        val uniqueTasks = deduplicate(value.tasks, context.fallbackWorkspaceId)
        val projectedTasks = project(uniqueTasks, request.query, request.filters, context.fallbackWorkspaceId)
        return MyPlatePresentation(
            totalCount = uniqueTasks.size,
            visibleCount = projectedTasks.size,
            metrics = metrics(projectedTasks.map(MyPlateTaskItem::task), context.now, context.zoneId),
            boardOptions = boards,
            groups =
                groups(
                    projectedTasks,
                    value.boards,
                    MyPlateGroupingContext(
                        grouping = request.grouping,
                        expandedGroups = request.expandedGroups,
                        fallbackWorkspaceId = context.fallbackWorkspaceId,
                        now = context.now,
                        zoneId = context.zoneId,
                    ),
                ),
        )
    }

    fun deduplicate(
        tasks: Iterable<KanbanTask>,
        fallbackWorkspaceId: Int? = null,
    ): List<MyPlateTaskItem> =
        tasks
            .map { task -> task.toItem(fallbackWorkspaceId) }
            .distinctBy(MyPlateTaskItem::identity)

    private fun project(
        tasks: List<MyPlateTaskItem>,
        query: String,
        filters: MyPlateFilters,
        fallbackWorkspaceId: Int?,
    ): List<MyPlateTaskItem> =
        tasks.filter { item ->
            item.task.matchesArchive(filters.includeArchived) &&
                item.matchesBoard(filters.board, fallbackWorkspaceId) &&
                item.task.matchesPriority(filters.priority) &&
                item.task.matchesQuery(query)
        }

    private fun metrics(
        tasks: List<KanbanTask>,
        now: Instant,
        zoneId: ZoneId,
    ): MyPlateMetrics =
        MyPlateMetrics(
            open = tasks.count(KanbanTask::isOpenForMyPlate),
            overdue = tasks.count { TaskDueDate.isOverdue(it, now, zoneId) },
            high =
                tasks.count {
                    it.isOpenForMyPlate() && it.effectivePriority.isHighAttention
                },
        )

    private fun groups(
        tasks: List<MyPlateTaskItem>,
        boards: List<Board>,
        context: MyPlateGroupingContext,
    ): List<MyPlateTaskGroup> {
        val boardNames = boards.associateBy({ it.myPlateIdentity(context.fallbackWorkspaceId) }, Board::name)
        val buckets =
            tasks.groupBy { item ->
                item.groupBucket(
                    grouping = context.grouping,
                    boardNames = boardNames,
                    fallbackWorkspaceId = context.fallbackWorkspaceId,
                    today = context.now.atZone(context.zoneId).toLocalDate(),
                    zoneId = context.zoneId,
                )
            }
        return buckets.entries
            .sortedWith(compareBy({ it.key.rank }, { it.key.title.lowercase(Locale.ROOT) }, { it.key.identity.value }))
            .map { (bucket, values) ->
                val expanded = bucket.identity in context.expandedGroups
                MyPlateTaskGroup(
                    identity = bucket.identity,
                    title = bucket.title,
                    tasks = if (expanded) values else values.take(MY_PLATE_GROUP_PREVIEW_LIMIT),
                    totalCount = values.size,
                    expanded = expanded,
                )
            }
    }

    private fun boardOptions(
        boards: List<Board>,
        fallbackWorkspaceId: Int?,
    ): List<MyPlateBoardOption> =
        boards
            .distinctBy { it.myPlateIdentity(fallbackWorkspaceId) }
            .map { board ->
                MyPlateBoardOption(
                    identity = board.myPlateIdentity(fallbackWorkspaceId),
                    name = board.name,
                    workspaceName = board.workspaceName,
                )
            }.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER, MyPlateBoardOption::displayName))
}

private data class MyPlateGroupingContext(
    val grouping: MyPlateGrouping,
    val expandedGroups: Set<MyPlateGroupIdentity>,
    val fallbackWorkspaceId: Int?,
    val now: Instant,
    val zoneId: ZoneId,
)

private data class MyPlateGroupBucket(
    val identity: MyPlateGroupIdentity,
    val title: String,
    val rank: Int,
)

private fun KanbanTask.toItem(fallbackWorkspaceId: Int?): MyPlateTaskItem {
    val resolvedWorkspaceId = workspaceId ?: fallbackWorkspaceId
    return MyPlateTaskItem(
        task = this,
        identity = MyPlateTaskIdentity(resolvedWorkspaceId, id),
        target = resolvedWorkspaceId?.let { MyPlateTaskTarget(it, boardId, id) },
    )
}

private fun KanbanTask.matchesArchive(includeArchived: Boolean): Boolean = includeArchived || !isArchivedTask()

private fun KanbanTask.isArchivedTask(): Boolean = isArchived || archivedAt != null

private fun MyPlateTaskItem.matchesBoard(
    board: MyPlateBoardIdentity?,
    fallbackWorkspaceId: Int?,
): Boolean {
    if (board == null) return true
    val taskWorkspaceId = task.workspaceId ?: fallbackWorkspaceId
    return task.boardId == board.boardId && (board.workspaceId == null || taskWorkspaceId == board.workspaceId)
}

private fun KanbanTask.matchesPriority(filter: MyPlatePriorityFilter): Boolean =
    filter.priority == null || effectivePriority == filter.priority

private fun KanbanTask.matchesQuery(rawQuery: String): Boolean {
    val query = rawQuery.trim().lowercase(Locale.ROOT)
    if (query.isEmpty()) return true
    return listOfNotNull(title, description, tags, workspaceName, boardName, columnName, category)
        .any { it.lowercase(Locale.ROOT).contains(query) }
}

private fun KanbanTask.isOpenForMyPlate(): Boolean = finishedAt == null && !isArchivedTask()

private fun MyPlateTaskItem.groupBucket(
    grouping: MyPlateGrouping,
    boardNames: Map<MyPlateBoardIdentity, String>,
    fallbackWorkspaceId: Int?,
    today: LocalDate,
    zoneId: ZoneId,
): MyPlateGroupBucket =
    when (grouping) {
        MyPlateGrouping.DUE -> task.dueBucket(today, zoneId)
        MyPlateGrouping.BOARD -> boardBucket(boardNames, fallbackWorkspaceId)
        MyPlateGrouping.PRIORITY -> task.priorityBucket()
        MyPlateGrouping.COLUMN -> task.columnBucket()
    }

private fun KanbanTask.dueBucket(
    today: LocalDate,
    zoneId: ZoneId,
): MyPlateGroupBucket {
    val dueDate = TaskDueDate.calendarDate(this, zoneId)
    val title =
        when {
            dueDate == null -> "Unscheduled"
            dueDate.isBefore(today) -> "Overdue"
            dueDate == today -> "Today"
            !dueDate.isAfter(today.plusDays(7)) -> "Upcoming"
            else -> "Later"
        }
    return MyPlateGroupBucket(MyPlateGroupIdentity(MyPlateGrouping.DUE, title), title, DUE_ORDER.indexOf(title))
}

private fun MyPlateTaskItem.boardBucket(
    boardNames: Map<MyPlateBoardIdentity, String>,
    fallbackWorkspaceId: Int?,
): MyPlateGroupBucket {
    val boardIdentity = MyPlateBoardIdentity(task.workspaceId ?: fallbackWorkspaceId, task.boardId)
    val title = task.boardName?.takeIf(String::isNotBlank) ?: boardNames[boardIdentity] ?: "Unknown board"
    val identity = MyPlateGroupIdentity(MyPlateGrouping.BOARD, "${boardIdentity.workspaceId}:${boardIdentity.boardId}")
    return MyPlateGroupBucket(identity, title, DEFAULT_GROUP_RANK)
}

private fun KanbanTask.priorityBucket(): MyPlateGroupBucket {
    val priority = effectivePriority
    return MyPlateGroupBucket(
        identity = MyPlateGroupIdentity(MyPlateGrouping.PRIORITY, priority.name),
        title = priority.wireValue,
        rank = priority.rank,
    )
}

private fun KanbanTask.columnBucket(): MyPlateGroupBucket {
    val title = columnName?.takeIf(String::isNotBlank) ?: category
    return MyPlateGroupBucket(
        identity = MyPlateGroupIdentity(MyPlateGrouping.COLUMN, title.lowercase(Locale.ROOT)),
        title = title,
        rank = DEFAULT_GROUP_RANK,
    )
}

internal const val MY_PLATE_GROUP_PREVIEW_LIMIT = 8
private const val DEFAULT_GROUP_RANK = 100
private val DUE_ORDER = listOf("Overdue", "Today", "Upcoming", "Later", "Unscheduled")

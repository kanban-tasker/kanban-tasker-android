package com.johnsontech.kanbantasker.feature.agenda

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.model.AgendaGroupSummary
import com.johnsontech.kanbantasker.core.model.CollectionPage
import com.johnsontech.kanbantasker.core.model.GroupedAgendaQuery
import com.johnsontech.kanbantasker.core.model.GroupedAgendaRead
import com.johnsontech.kanbantasker.core.model.GroupedAgendaSummary
import com.johnsontech.kanbantasker.core.model.KanbanTask

data class MyPlatePagedContent(
    val query: GroupedAgendaQuery,
    val summary: GroupedAgendaSummary,
    val groups: List<AgendaGroupSummary>,
    val nextGroupCursor: String?,
    val totalGroupCount: Int,
    val tasks: Map<String, CollectionPage<KanbanTask>>,
    val loadingGroups: Boolean = false,
    val loadingTasks: Set<String> = emptySet(),
    val taskErrors: Map<String, AppError> = emptyMap(),
    val invalidated: Boolean = false,
    val headerPosition: MyPlateWindowPosition<String> = MyPlateWindowPosition(hasMore = nextGroupCursor != null),
    val taskPositions: Map<String, MyPlateWindowPosition<Int>> = emptyMap(),
    val taskPin: Pair<String, Int>? = null,
) {
    fun presentation(
        grouping: MyPlateGrouping,
        expanded: Set<MyPlateGroupIdentity>,
        boardOptions: List<MyPlateBoardOption>,
    ): MyPlatePresentation =
        MyPlatePresentation(
            totalCount = summary.totalCount,
            visibleCount = summary.matchingCount,
            metrics = MyPlateMetrics(summary.openCount, summary.overdueCount, summary.highCount),
            boardOptions = boardOptions,
            groups = groups.map { group -> presentGroup(group, grouping, expanded) },
        )

    private fun presentGroup(
        group: AgendaGroupSummary,
        grouping: MyPlateGrouping,
        expanded: Set<MyPlateGroupIdentity>,
    ): MyPlateTaskGroup {
        val identity = MyPlateGroupIdentity(grouping, group.key)
        val isExpanded = identity in expanded
        val page = tasks[group.key]
        val visible = if (isExpanded) page?.items.orEmpty() else page?.items.orEmpty().take(MY_PLATE_GROUP_PREVIEW_LIMIT)
        return MyPlateTaskGroup(
            identity = identity,
            title = group.title,
            tasks = MyPlatePresentationPolicy.deduplicate(visible),
            totalCount = group.totalCount,
            expanded = isExpanded,
            nextCursor = page?.nextCursor,
            loading = group.key in loadingTasks,
            error = taskErrors[group.key],
            paged = true,
            invalidated = invalidated,
            hasEarlier = taskPositions[group.key]?.hasEarlier == true,
            hasMore = taskPositions[group.key]?.hasMore ?: (page?.nextCursor != null),
        )
    }

    fun append(view: GroupedAgendaRead.Paged): MyPlatePagedContent {
        require(view.summary.collectionVersion == summary.collectionVersion)
        val accepted = acceptGroups(view.groups, false) ?: return copy(loadingGroups = false)
        val previews = view.previews.associate { it.groupKey to it.tasks }
        return accepted.copy(tasks = (previews + accepted.tasks).filterKeys { key -> accepted.groups.any { it.key == key } })
    }

    fun appendTasks(
        key: String,
        page: CollectionPage<KanbanTask>,
    ): MyPlatePagedContent {
        require(page.collectionVersion == summary.collectionVersion)
        val previous = tasks[key] ?: error("The group is not loaded.")
        return acceptTasks(key, page, false) ?: copy(loadingTasks = loadingTasks - key)
    }

    fun acceptTasks(
        key: String,
        page: CollectionPage<KanbanTask>,
        preceding: Boolean,
    ): MyPlatePagedContent? {
        require(page.collectionVersion == summary.collectionVersion)
        val previous = tasks[key] ?: return null
        val position = taskPositions[key] ?: MyPlateWindowPosition(hasMore = previous.nextCursor != null)
        val merged = (if (preceding) page.items + previous.items else previous.items + page.items).distinctBy { it.id }
        val protected = position.visible + setOfNotNull(taskPin?.second.takeIf { taskPin?.first == key })
        val retained = retainMyPlateRows(merged, protected, preceding, MY_PLATE_TASK_LIMIT, KanbanTask::id) ?: return null
        if (!retainsIncomingMyPlateRows(previous.items, page.items, retained, KanbanTask::id)) return null
        return copy(
            tasks = tasks + (key to page.copy(items = retained, totalCount = previous.totalCount)),
            taskPositions =
                taskPositions + (
                    key to
                        position.accepted(
                            merged.map { it.id },
                            retained.map { it.id },
                            page.nextCursor != null,
                            preceding,
                        )
                ),
            loadingTasks = loadingTasks - key,
            taskErrors = taskErrors - key,
        )
    }

    fun acceptGroups(
        page: CollectionPage<AgendaGroupSummary>,
        preceding: Boolean,
    ): MyPlatePagedContent? {
        require(page.collectionVersion == summary.collectionVersion)
        val merged = (if (preceding) page.items + groups else groups + page.items).distinctBy { it.key }
        val protected = headerPosition.visible + setOfNotNull(taskPin?.first)
        val retained = retainMyPlateRows(merged, protected, preceding, MY_PLATE_HEADER_LIMIT, AgendaGroupSummary::key) ?: return null
        if (!retainsIncomingMyPlateRows(groups, page.items, retained, AgendaGroupSummary::key)) return null
        val keys = retained.map { it.key }.toSet()
        return copy(
            groups = retained,
            nextGroupCursor = page.nextCursor,
            headerPosition = headerPosition.accepted(merged.map { it.key }, retained.map { it.key }, page.nextCursor != null, preceding),
            tasks = tasks.filterKeys { it in keys },
            taskPositions = taskPositions.filterKeys { it in keys },
            taskErrors = taskErrors.filterKeys { it in keys },
            loadingGroups = false,
        )
    }
}

internal fun GroupedAgendaRead.Paged.toContent(query: GroupedAgendaQuery): MyPlatePagedContent =
    MyPlatePagedContent(
        query = query.copy(collectionVersion = summary.collectionVersion),
        summary = summary,
        groups = groups.items,
        nextGroupCursor = groups.nextCursor,
        totalGroupCount = requireNotNull(groups.totalCount) { "The first group page must include its full count." },
        tasks = previews.associate { it.groupKey to it.tasks },
    )

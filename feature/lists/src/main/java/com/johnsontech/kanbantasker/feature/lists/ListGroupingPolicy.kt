package com.johnsontech.kanbantasker.feature.lists

import com.johnsontech.kanbantasker.core.model.TaskListItem
import java.time.ZoneId

internal fun groupedItems(
    items: List<TaskListItem>,
    grouping: ListGrouping,
    zoneId: ZoneId = ZoneId.systemDefault(),
): List<Pair<String?, List<TaskListItem>>> =
    when (grouping) {
        ListGrouping.MANUAL -> listOf(null to items.sortedBy(TaskListItem::sortOrder))
        ListGrouping.DUE_DATE ->
            items
                .sortedWith(compareBy<TaskListItem> { it.dueAt == null }.thenBy { it.dueAt?.value })
                .groupBy { item ->
                    item.dueAt
                        ?.value
                        ?.atZone(zoneId)
                        ?.toLocalDate()
                        ?.toString() ?: "No due date"
                }.map { (heading, values) -> heading to values }
        ListGrouping.TAG ->
            items
                .flatMap { item ->
                    item.tags
                        .orEmpty()
                        .split(',')
                        .map(String::trim)
                        .filter(String::isNotBlank)
                        .ifEmpty { listOf("No tag") }
                        .map { tag -> tag to item }
                }.groupBy({ it.first }, { it.second })
                .toSortedMap(String.CASE_INSENSITIVE_ORDER)
                .map { (heading, values) -> heading to values.distinctBy(TaskListItem::id) }
    }

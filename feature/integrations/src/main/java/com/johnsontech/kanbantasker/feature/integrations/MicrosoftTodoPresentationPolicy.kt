package com.johnsontech.kanbantasker.feature.integrations

import com.johnsontech.kanbantasker.core.model.MicrosoftTodoSnapshot
import com.johnsontech.kanbantasker.core.model.MicrosoftTodoTask
import java.time.LocalDate
import java.time.ZoneId

data class MicrosoftTodoTaskKey(
    val listId: String,
    val taskId: String,
)

data class MicrosoftTodoFilters(
    val listId: String? = null,
    val search: String = "",
    val today: Boolean = false,
    val important: Boolean = false,
    val planned: Boolean = false,
    val showCompleted: Boolean = false,
)

data class MicrosoftTodoTaskProjection(
    val filters: MicrosoftTodoFilters,
    val completionOverrides: Map<MicrosoftTodoTaskKey, Boolean> = emptyMap(),
    val completionGrace: Set<MicrosoftTodoTaskKey> = emptySet(),
    val today: LocalDate = LocalDate.now(),
    val zoneId: ZoneId = ZoneId.systemDefault(),
)

object MicrosoftTodoPresentationPolicy {
    fun tasks(
        snapshot: MicrosoftTodoSnapshot?,
        filters: MicrosoftTodoFilters,
    ): List<MicrosoftTodoTask> = tasks(snapshot, MicrosoftTodoTaskProjection(filters))

    fun tasks(
        snapshot: MicrosoftTodoSnapshot?,
        projection: MicrosoftTodoTaskProjection,
    ): List<MicrosoftTodoTask> =
        snapshot
            ?.tasks
            .orEmpty()
            .asSequence()
            .filter { task -> projection.filters.listId == null || task.externalListId == projection.filters.listId }
            .filter { task -> task.matchesSearch(projection.filters.search) }
            .filter { task -> !projection.filters.today || task.occursOn(projection.today, projection.zoneId) }
            .filter { task -> !projection.filters.important || task.importance.equals("high", ignoreCase = true) }
            .filter { task -> !projection.filters.planned || task.planningInstant() != null }
            .filter { task ->
                val key = task.key()
                projection.filters.showCompleted ||
                    !task.isCompleted(projection.completionOverrides) ||
                    key in projection.completionGrace
            }.sortedWith(
                compareBy<MicrosoftTodoTask> { it.isCompleted(projection.completionOverrides) }
                    .thenBy(nullsLast()) { it.planningInstant() }
                    .thenBy { !it.importance.equals("high", ignoreCase = true) }
                    .thenBy { it.title.lowercase() }
                    .thenBy { it.externalListId }
                    .thenBy { it.externalTaskId },
            ).toList()

    fun detailTask(
        snapshot: MicrosoftTodoSnapshot?,
        key: MicrosoftTodoTaskKey?,
    ): MicrosoftTodoTask? = snapshot?.tasks?.firstOrNull { key != null && it.key() == key }

    fun MicrosoftTodoTask.key(): MicrosoftTodoTaskKey = MicrosoftTodoTaskKey(externalListId, externalTaskId)

    fun MicrosoftTodoTask.isCompleted(overrides: Map<MicrosoftTodoTaskKey, Boolean>): Boolean =
        overrides[key()] ?: status.equals("completed", ignoreCase = true)

    private fun MicrosoftTodoTask.matchesSearch(value: String): Boolean {
        val query = value.trim()
        if (query.isEmpty()) return true
        return listOf(title, body, externalListName, categories).any { it?.contains(query, ignoreCase = true) == true }
    }

    private fun MicrosoftTodoTask.occursOn(
        date: LocalDate,
        zoneId: ZoneId,
    ): Boolean = listOf(dueAt, startAt, reminderAt).any { it?.value?.atZone(zoneId)?.toLocalDate() == date }

    private fun MicrosoftTodoTask.planningInstant() = dueAt ?: startAt ?: reminderAt
}

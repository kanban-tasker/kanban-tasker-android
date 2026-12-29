package com.johnsontech.kanbantasker.feature.integrations

import com.johnsontech.kanbantasker.core.model.InstantValue
import com.johnsontech.kanbantasker.core.model.MicrosoftTodoList
import com.johnsontech.kanbantasker.core.model.MicrosoftTodoSnapshot
import com.johnsontech.kanbantasker.core.model.MicrosoftTodoTask
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

class MicrosoftTodoPresentationPolicyTest {
    @Test
    fun `search includes title body list name and categories`() {
        val snapshot = snapshot()

        assertEquals(listOf("title"), tasks(snapshot, MicrosoftTodoFilters(search = "headline")))
        assertEquals(listOf("body"), tasks(snapshot, MicrosoftTodoFilters(search = "notes needle")))
        assertEquals(listOf("list"), tasks(snapshot, MicrosoftTodoFilters(search = "project alpha")))
        assertEquals(listOf("category"), tasks(snapshot, MicrosoftTodoFilters(search = "finance")))
    }

    @Test
    fun `today important and planned use Microsoft semantics`() {
        val snapshot = snapshot()

        assertEquals(
            listOf("due", "reminder", "start"),
            tasks(snapshot, MicrosoftTodoFilters(today = true)).sorted(),
        )
        assertEquals(listOf("important"), tasks(snapshot, MicrosoftTodoFilters(important = true)))
        assertEquals(
            listOf("due", "reminder", "start"),
            tasks(snapshot, MicrosoftTodoFilters(planned = true)).sorted(),
        )
    }

    @Test
    fun `completed tasks stay hidden unless requested or in removal grace`() {
        val snapshot =
            MicrosoftTodoSnapshot(
                accountName = "person@example.com",
                lists = emptyList(),
                tasks = listOf(task("complete", status = "completed"), task("open")),
            )
        val completeKey = MicrosoftTodoTaskKey("list-complete", "complete")

        assertEquals(listOf("open"), tasks(snapshot, MicrosoftTodoFilters()))
        assertEquals(listOf("open", "complete"), tasks(snapshot, MicrosoftTodoFilters(showCompleted = true)))
        assertEquals(
            listOf("open", "complete"),
            MicrosoftTodoPresentationPolicy
                .tasks(
                    snapshot,
                    MicrosoftTodoTaskProjection(
                        filters = MicrosoftTodoFilters(),
                        completionGrace = setOf(completeKey),
                        today = TODAY,
                        zoneId = UTC,
                    ),
                ).map { it.externalTaskId },
        )
    }

    @Test
    fun `composite task identity prevents cross-list collisions`() {
        val first = task("same", listId = "first")
        val second = task("same", listId = "second")
        val snapshot = MicrosoftTodoSnapshot("account", emptyList(), listOf(first, second))

        assertEquals(
            second,
            MicrosoftTodoPresentationPolicy.detailTask(snapshot, MicrosoftTodoTaskKey("second", "same")),
        )
    }

    private fun tasks(
        snapshot: MicrosoftTodoSnapshot,
        filters: MicrosoftTodoFilters,
    ): List<String> =
        MicrosoftTodoPresentationPolicy
            .tasks(snapshot, MicrosoftTodoTaskProjection(filters = filters, today = TODAY, zoneId = UTC))
            .map { it.externalTaskId }

    private fun snapshot(): MicrosoftTodoSnapshot =
        MicrosoftTodoSnapshot(
            accountName = "person@example.com",
            lists =
                listOf(
                    MicrosoftTodoList(externalListId = "list-list", displayName = "Project Alpha"),
                ),
            tasks =
                listOf(
                    task("title", title = "Headline needle"),
                    task("body", body = "Notes needle"),
                    task("list", listName = "Project Alpha"),
                    task("category", categories = "Finance, Home"),
                    task("due", dueAt = "2026-08-03T14:00:00Z"),
                    task("start", startAt = "2026-08-03T10:00:00Z"),
                    task("reminder", reminderAt = "2026-08-03T09:00:00Z"),
                    task("important", importance = "high"),
                ),
        )

    @Suppress("LongParameterList")
    private fun task(
        id: String,
        listId: String = "list-$id",
        title: String = id,
        body: String? = null,
        listName: String = "List $id",
        importance: String = "normal",
        status: String = "notStarted",
        categories: String? = null,
        dueAt: String? = null,
        startAt: String? = null,
        reminderAt: String? = null,
    ) = MicrosoftTodoTask(
        externalListId = listId,
        externalListName = listName,
        externalTaskId = id,
        title = title,
        body = body,
        importance = importance,
        status = status,
        categories = categories,
        dueAt = dueAt?.let(::instant),
        startAt = startAt?.let(::instant),
        reminderAt = reminderAt?.let(::instant),
    )

    private fun instant(value: String) = InstantValue(Instant.parse(value))

    private companion object {
        val TODAY: LocalDate = LocalDate.of(2026, 8, 3)
        val UTC: ZoneId = ZoneId.of("UTC")
    }
}

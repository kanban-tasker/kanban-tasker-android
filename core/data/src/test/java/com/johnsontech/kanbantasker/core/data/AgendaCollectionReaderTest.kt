package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.model.AgendaQuery
import com.johnsontech.kanbantasker.core.model.Board
import com.johnsontech.kanbantasker.core.model.InstantValue
import com.johnsontech.kanbantasker.core.model.KanbanTask
import com.johnsontech.kanbantasker.core.network.AgendaBoardOptionWire
import com.johnsontech.kanbantasker.core.network.CollectionPageWire
import com.johnsontech.kanbantasker.core.network.KanbanApiService
import com.johnsontech.kanbantasker.core.network.TodaySummaryWire
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

class AgendaCollectionReaderTest {
    private val api = mockk<KanbanApiService>()
    private val query = AgendaQuery(workspaceId = 7, from = instant("2026-03-01T00:00:00Z"), to = instant("2026-03-08T00:00:00Z"))

    @Test
    fun `Today keeps local offset complete sections and bounded summary`() =
        runTest {
            coEvery { api.todaySummary(any()) } returns TodaySummaryWire(listOf(task(8)), emptyList(), emptyList(), 2, 1, "v1")
            coEvery { api.agendaTasksPage("today-due", any()) } answers {
                val options = secondArg<Map<String, String>>()
                val second = options["cursor"] != null
                assertEquals("100", options["pageSize"])
                assertEquals("2026-03-08T00:00-05:00", options["date"])
                CollectionPageWire(listOf(task(if (second) 2 else 1)), if (second) null else "opaque+/=", "v1", if (second) null else 2)
            }
            coEvery { api.agendaTasksPage("today-overdue", any()) } returns CollectionPageWire(listOf(task(3)), null, "v1", 1)
            val result = api.readCompleteToday(query.copy(date = instant("2026-03-08T05:00:00Z")), {}, ZoneId.of("America/New_York"))
            assertEquals(listOf(1, 2), result.dueToday.map { it.id })
            assertEquals(3, result.overdue.single().id)
            assertEquals(8, result.upcoming.single().id)
            coVerify(exactly = 2) { api.agendaTasksPage("today-due", any()) }
        }

    @Test
    fun `Calendar rejects changed duplicate anchored looping or incomplete snapshots`() =
        runTest {
            for (invalid in listOf("revision", "duplicate", "anchor", "loop", "count", "missing-count")) {
                var calls = 0
                coEvery { api.agendaTasksPage("calendar", any()) } answers {
                    val second = ++calls == 2
                    invalidCalendarPage(invalid, second)
                }
                assertTrue("Invalid $invalid must not publish", runCatching { api.readCompleteCalendar(query, {}) }.isFailure)
                assertTrue(calls in 1..2)
            }
        }

    @Test
    fun `My Plate discovers empty boards independently and retains complete notes`() =
        runTest {
            coEvery { api.agendaTasksPage("my-plate", any()) } answers {
                assertEquals("far match", secondArg<Map<String, String>>()["query"])
                CollectionPageWire(listOf(task(1)), null, "tasks-v1", 1)
            }
            coEvery { api.agendaBoardsPage(any()) } answers {
                assertEquals(null, firstArg<Map<String, String>>()["query"])
                CollectionPageWire(listOf(AgendaBoardOptionWire(2, 7, "Workspace", "Empty board")), null, "boards-v1", 1)
            }
            val notes = "x".repeat(800)
            coEvery { api.boardMetadata(7, 2) } returns Board(2, workspaceId = 7, name = "Empty board", notes = notes)
            val result = api.readCompleteMyPlate(query.copy(query = "far match"), {})
            assertEquals(notes, result.boards.single().notes)
            assertEquals("Workspace", result.boards.single().workspaceName)
            assertEquals(1, result.tasks.single().id)
        }

    @Test
    fun `changed authority after summary prevents all section reads`() =
        runTest {
            var current = true
            coEvery { api.todaySummary(any()) } answers {
                current = false
                TodaySummaryWire(emptyList(), emptyList(), emptyList(), 0, 0, "v1")
            }
            assertTrue(
                runCatching {
                    api.readCompleteToday(query.copy(date = instant("2026-03-08T05:00:00Z")), { check(current) })
                }.isFailure,
            )
            coVerify(exactly = 0) { api.agendaTasksPage(any(), any()) }
        }

    @Test
    fun `missing dates and summary revision mismatch are not empty success`() =
        runTest {
            assertTrue(runCatching { api.readCompleteToday(query, {}) }.isFailure)
            assertTrue(runCatching { api.readCompleteCalendar(query.copy(from = null), {}) }.isFailure)
            coEvery { api.todaySummary(any()) } returns TodaySummaryWire(emptyList(), emptyList(), emptyList(), 1, 0, "v1")
            coEvery { api.agendaTasksPage(any(), any()) } returns CollectionPageWire(listOf(task(1)), null, "v2", 1)
            assertTrue(runCatching { api.readCompleteToday(query.copy(date = instant("2026-03-08T05:00:00Z")), {}) }.isFailure)
        }

    private fun invalidCalendarPage(
        invalid: String,
        second: Boolean,
    ): CollectionPageWire<KanbanTask> =
        CollectionPageWire(
            listOf(task(if (second && invalid != "duplicate") 2 else 1)),
            if (second && invalid != "loop") null else "next",
            if (second && invalid == "revision") "v2" else "v1",
            invalidCalendarCount(invalid),
            isAnchoredWindow = invalid == "anchor",
        )

    private fun invalidCalendarCount(invalid: String): Int? =
        when (invalid) {
            "missing-count" -> null
            "count" -> 3
            else -> 2
        }

    private fun task(id: Int) = KanbanTask(id, 2, "Task $id", category = "Open", workspaceId = 7)

    private fun instant(value: String) = InstantValue(Instant.parse(value))
}

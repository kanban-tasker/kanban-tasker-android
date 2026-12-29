package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.model.AgendaScope
import com.johnsontech.kanbantasker.core.model.KanbanTask
import com.johnsontech.kanbantasker.core.model.TodayPageOrder
import com.johnsontech.kanbantasker.core.model.TodayPageQuery
import com.johnsontech.kanbantasker.core.model.TodayPageRead
import com.johnsontech.kanbantasker.core.model.TodayTaskPageQuery
import com.johnsontech.kanbantasker.core.model.TodayTaskPageSection
import com.johnsontech.kanbantasker.core.model.TodayWindowAnchors
import com.johnsontech.kanbantasker.core.network.CollectionPageWire
import com.johnsontech.kanbantasker.core.network.KanbanApiService
import com.johnsontech.kanbantasker.core.network.PagingCapabilitiesWire
import com.johnsontech.kanbantasker.core.network.TagDisplayWire
import com.johnsontech.kanbantasker.core.network.TodaySummaryWire
import com.johnsontech.kanbantasker.core.network.TodayTaskBootstrapWire
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Response
import java.time.OffsetDateTime

class TodayPageReaderTest {
    private val api = mockk<KanbanApiService>()
    private val query = TodayPageQuery(AgendaScope.CURRENT, 1, OffsetDateTime.parse("2026-03-08T00:00:00-05:00"))

    @Test
    fun `widget requests bounded server ordering only after explicit support`() =
        runTest {
            supported()
            coEvery { api.pagingCapabilities() } returns
                PagingCapabilitiesWire(
                    1,
                    50,
                    100,
                    listOf("agenda-summary", "agenda-tasks", "agenda-widget-order"),
                )
            assertTrue(TodayPageReader(api).read(query.copy(order = TodayPageOrder.WIDGET)) is TodayPageRead.Paged)
            coVerify(exactly = 2) { api.agendaTasksPage(any(), match { it["order"] == "widget" && it["pageSize"] == "8" }) }
        }

    @Test
    fun `missing widget order rejects without retired transport and dependency errors propagate`() =
        runTest {
            supported()
            val widget = query.copy(order = TodayPageOrder.WIDGET)
            assertTrue(runCatching { TodayPageReader(api).read(widget) }.exceptionOrNull() is IllegalStateException)
            for (status in listOf(401, 403, 429, 503)) {
                coEvery { api.pagingCapabilities() } throws http(status)
                assertTrue(runCatching { TodayPageReader(api).read(widget) }.exceptionOrNull() is HttpException)
            }
            coVerify(exactly = 0) { api.agendaTasksPage(any(), any()) }
        }

    @Test
    fun `three bounded reads retain exact offset and complete totals`() =
        runTest {
            supported()
            assertTrue(TodayPageReader(api).read(query) is TodayPageRead.Paged)
            coVerify(exactly = 1) { api.todaySummary(match { it["date"] == "2026-03-08T00:00-05:00" }) }
            coVerify(exactly = 2) { api.agendaTasksPage(any(), match { it["pageSize"] == "50" && it["cursor"] == null }) }
        }

    @Test
    fun `mismatched revisions are explicitly invalidated not merged`() =
        runTest {
            supported()
            coEvery { api.agendaTasksPage("today-overdue", any()) } returns CollectionPageWire(emptyList(), null, "v2", 0)
            assertEquals(TodayPageRead.Changed, TodayPageReader(api).read(query))
        }

    @Test
    fun `absent capability rejects without complete legacy read`() =
        runTest {
            for (code in listOf(404, 405)) {
                coEvery { api.pagingCapabilities() } throws http(code)
                assertTrue(runCatching { TodayPageReader(api).read(query) }.exceptionOrNull() is IllegalStateException)
            }
            for (code in listOf(401, 403, 429, 503)) {
                coEvery { api.pagingCapabilities() } throws http(code)
                assertTrue(runCatching { TodayPageReader(api).read(query) }.exceptionOrNull() is HttpException)
            }
        }

    @Test
    fun `authority changed during final overdue response prevents publishing`() =
        runTest {
            supported()
            var current = true
            coEvery { api.agendaTasksPage("today-overdue", any()) } answers {
                current = false
                CollectionPageWire(emptyList(), null, "v1", 0)
            }
            assertTrue(runCatching { TodayPageReader(api).read(query) { check(current) } }.isFailure)
            coVerify(exactly = 1) { api.agendaTasksPage("today-overdue", any()) }
        }

    @Test
    fun `changed authority stops followup reads and repeated cursors fail safely`() =
        runTest {
            supported()
            assertTrue(runCatching { TodayPageReader(api).read(query) { error("owner changed") } }.isFailure)
            coVerify(exactly = 0) { api.todaySummary(any()) }
            coEvery { api.agendaTasksPage(any(), any()) } returns CollectionPageWire(emptyList(), "loop", "v1")
            assertTrue(runCatching { TodayPageReader(api).next(TodayTaskPageQuery(query, TodayTaskPageSection.DUE, "loop")) }.isFailure)
        }

    @Test
    fun `reverse uses exclusive real anchor exact Legacy date and no unsupported revision pin`() =
        runTest {
            supported()
            val row = KanbanTask(9, boardId = 2, workspaceId = 1, title = "Task", category = "Open")
            coEvery { api.agendaTasksPage(any(), any()) } returns
                CollectionPageWire(listOf(row), "older", "v1", 100, isAnchoredWindow = true)
            val request = TodayTaskPageQuery(query, TodayTaskPageSection.DUE, beforeTaskId = 10)
            assertEquals(listOf(row), TodayPageReader(api).next(request).items)
            coVerify {
                api.agendaTasksPage(
                    "today-due",
                    match {
                        it["beforeTaskId"] == "10" &&
                            it["anchorTaskId"] == null &&
                            it["pageSize"] == "50" &&
                            it["date"] == "2026-03-08T00:00-05:00" &&
                            it["collectionVersion"] == null
                    },
                )
            }
            coEvery { api.agendaTasksPage(any(), any()) } returns
                CollectionPageWire(listOf(row.copy(id = 10)), null, "v1", 100, isAnchoredWindow = true)
            assertTrue(runCatching { TodayPageReader(api).next(request) }.isFailure)
        }

    @Test
    fun `missing reverse capability fails closed while Widget does not require it`() =
        runTest {
            supported()
            coEvery { api.pagingCapabilities() } returns
                PagingCapabilitiesWire(
                    1,
                    50,
                    100,
                    listOf("agenda-summary", "agenda-tasks", "agenda-task-anchors", "agenda-widget-order"),
                )
            assertTrue(runCatching { TodayPageReader(api).read(query) }.isFailure)
            coVerify(exactly = 0) { api.todaySummary(any()) }
            assertTrue(TodayPageReader(api).read(query.copy(order = TodayPageOrder.WIDGET)) is TodayPageRead.Paged)
        }

    @Test
    fun `bundled and separate pages map identical cards counts tags and overlapping previews`() =
        runTest {
            supported()
            val row =
                KanbanTask(
                    id = 23,
                    boardId = 4,
                    workspaceId = 1,
                    title = "Recurring",
                    description = "Full description",
                    category = "Doing",
                    checklistCount = 7,
                    completedChecklistCount = 3,
                    recurrenceKind = "Weekly",
                    reminderOffsetMinutes = 15,
                    tags = "Ship",
                )
            val due =
                CollectionPageWire(
                    listOf(row),
                    collectionVersion = "v1",
                    totalCount = 1,
                    tagDisplay = listOf(TagDisplayWire(1, "Ship", 9, "Release", "#abcdef")),
                )
            val overdue = CollectionPageWire(listOf(row.copy(id = 24, tags = null)), null, "v1", 1)
            val summary = TodaySummaryWire(listOf(row.copy(id = 25)), listOf(row), emptyList(), 1, 1, "v1")
            coEvery { api.todaySummary(any()) } returns summary.copy(taskBootstrap = TodayTaskBootstrapWire(due, overdue)) andThen summary
            coEvery { api.agendaTasksPage("today-due", any()) } returns due
            coEvery { api.agendaTasksPage("today-overdue", any()) } returns overdue
            val reader = TodayPageReader(api)
            val snapshot = reader.read(query) as TodayPageRead.Paged
            coVerify(exactly = 0) { api.agendaTasksPage(any(), any()) }
            assertEquals(
                "Release",
                snapshot.due.items
                    .single()
                    .tagDisplay
                    ?.single()
                    ?.name,
            )
            assertEquals(snapshot, reader.read(query))
            coVerify(exactly = 2) { api.agendaTasksPage(any(), any()) }
        }

    @Test
    fun `widget and retained anchors ignore even an unsolicited bundle`() =
        runTest {
            supported(includeWidget = true)
            val empty = CollectionPageWire<KanbanTask>(emptyList(), null, "v1", 0)
            val bundle = TodayTaskBootstrapWire(empty, empty)
            coEvery { api.todaySummary(any()) } returns TodaySummaryWire(emptyList(), emptyList(), emptyList(), 0, 0, "v1", bundle)
            val row = KanbanTask(7, boardId = 4, workspaceId = 1, title = "Anchor", category = "Doing")
            coEvery { api.agendaTasksPage("today-due", any()) } returns
                CollectionPageWire(listOf(row), null, "v2", 1, isAnchoredWindow = true)
            val reader = TodayPageReader(api)
            assertEquals(TodayPageRead.Changed, reader.read(query, TodayWindowAnchors(due = 7)))
            assertEquals(TodayPageRead.Changed, reader.read(query.copy(order = TodayPageOrder.WIDGET)))
            coVerify(exactly = 2) { api.todaySummary(match { "includeTaskBootstrap" !in it }) }
            coVerify(exactly = 4) { api.agendaTasksPage(any(), any()) }
        }

    @Test
    fun `malformed or mixed snapshots fall back to both guarded pages`() =
        runTest {
            supported()
            val row = KanbanTask(7, boardId = 4, workspaceId = 1, title = "Test", category = "Doing")
            val due = CollectionPageWire(listOf(row), null, "v1", 1)
            val overdue = due.copy(items = listOf(row.copy(id = 8)))
            val invalid =
                listOf(
                    null,
                    due.copy(nextCursor = "next"),
                    due.copy(totalCount = null),
                    due.copy(collectionVersion = "older"),
                    due.copy(items = emptyList()),
                    due.copy(items = listOf(row.copy(workspaceId = 2))),
                    overdue,
                )
            coEvery { api.agendaTasksPage("today-due", any()) } returns due
            coEvery { api.agendaTasksPage("today-overdue", any()) } returns overdue
            val reader = TodayPageReader(api)
            for (bad in invalid) {
                val snapshot = TodayTaskBootstrapWire(bad, overdue)
                coEvery { api.todaySummary(any()) } returns TodaySummaryWire(emptyList(), emptyList(), emptyList(), 1, 1, "v1", snapshot)
                val read = reader.read(query) as TodayPageRead.Paged
                assertEquals(row, read.due.items.single())
            }
            coVerify(exactly = 2 * invalid.size) { api.agendaTasksPage(any(), any()) }
        }

    private fun supported(includeWidget: Boolean = false) {
        val optional = if (includeWidget) listOf("agenda-widget-order") else emptyList()
        coEvery { api.pagingCapabilities() } returns
            PagingCapabilitiesWire(
                1,
                50,
                100,
                listOf("agenda-summary", "agenda-tasks", "agenda-task-anchors", "agenda-task-before-anchors") + optional,
            )
        coEvery { api.todaySummary(any()) } returns TodaySummaryWire(emptyList(), emptyList(), emptyList(), 0, 0, "v1")
        coEvery { api.agendaTasksPage(any(), any()) } returns CollectionPageWire(emptyList(), null, "v1", 0)
    }

    private fun http(code: Int) = HttpException(Response.error<Any>(code, "{}".toResponseBody()))
}

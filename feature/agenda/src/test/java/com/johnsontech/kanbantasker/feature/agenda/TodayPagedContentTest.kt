package com.johnsontech.kanbantasker.feature.agenda

import com.johnsontech.kanbantasker.core.model.AgendaScope
import com.johnsontech.kanbantasker.core.model.CollectionPage
import com.johnsontech.kanbantasker.core.model.InstantValue
import com.johnsontech.kanbantasker.core.model.KanbanTask
import com.johnsontech.kanbantasker.core.model.TodayAgenda
import com.johnsontech.kanbantasker.core.model.TodayPageQuery
import com.johnsontech.kanbantasker.core.model.TodayPageRead
import com.johnsontech.kanbantasker.core.model.TodayPageSummary
import com.johnsontech.kanbantasker.core.model.TodayTaskPageSection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZoneOffset

class TodayPagedContentTest {
    private val start = OffsetDateTime.parse("2026-03-08T00:00:00-05:00")
    private val query = TodayPageQuery(AgendaScope.ALL, 1, start)
    private val overdue = (1..12).map { task(it, -1) }
    private val due = (13..24).map { task(it, 5) }
    private val high = listOf(overdue.last(), due.last(), task(25, 30), task(26, null))
    private val upcoming = listOf(high[2], task(27, 40))
    private val summary = TodayPageSummary(upcoming, high, emptyList(), due.size, overdue.size, "v1")

    @Test
    fun `all sections exclude high overlap beyond loaded pages without losing full metrics`() {
        val result = content().present(TodayFocus.ALL, emptySet())
        assertEquals(TodayMetrics(12, 12, 4, 2), result.metrics)
        val sections = result.sections.filterIsInstance<TodaySection.Tasks>().associateBy { it.kind }
        assertEquals(12, sections.getValue(TodaySectionKind.OVERDUE).totalCount)
        assertEquals(listOf(25, 26), sections.getValue(TodaySectionKind.HIGH).values.map { it.id })
        assertEquals(listOf(27), sections.getValue(TodaySectionKind.UPCOMING).values.map { it.id })
    }

    @Test
    fun `attention retains overdue ordering and appends high tail only after complete overdue traversal`() {
        val before = content().present(TodayFocus.ATTENTION, setOf(TodaySectionKind.ATTENTION)).sections.single() as TodaySection.Tasks
        assertEquals(15, before.totalCount)
        assertEquals((1..8).toList(), before.values.map { it.id })
        val finished =
            content().append(
                TodayTaskPageSection.OVERDUE,
                CollectionPage(overdue.drop(7), null, "v1"),
            )
        val after = finished.present(TodayFocus.ATTENTION, setOf(TodaySectionKind.ATTENTION)).sections.single() as TodaySection.Tasks
        assertEquals((1..12).toList() + listOf(24, 25, 26), after.values.map { it.id })
        assertEquals(15, after.totalCount)
    }

    @Test
    fun `fully traversed pages preserve existing presentation for every focus and expansion`() {
        val complete =
            TodayPagedContent(
                query,
                TodayPageRead.Paged(
                    summary,
                    CollectionPage(due, null, "v1", due.size),
                    CollectionPage(overdue, null, "v1", overdue.size),
                ),
            )
        val legacy = TodayAgenda(due, overdue, upcoming, high)
        for (focus in TodayFocus.entries) {
            for (expanded in listOf(emptySet(), TodaySectionKind.entries.toSet())) {
                val expected = TodayPresentationPolicy.present(legacy, focus, expanded, 1)
                val actual = complete.present(focus, expanded)
                assertEquals(expected.metrics, actual.metrics)
                assertEquals(expected.sections.map { it.kind to it.totalCount }, actual.sections.map { it.kind to it.totalCount })
                assertEquals(
                    expected.sections.filterIsInstance<TodaySection.Tasks>().map { it.values },
                    actual.sections.filterIsInstance<TodaySection.Tasks>().map { it.values },
                )
            }
        }
    }

    @Test
    fun `empty first page cannot hide nonzero complete count`() {
        val page = content().copy(read = content().read.copy(due = CollectionPage(emptyList(), "next", "v1", 12)))
        assertFalse(page.present(TodayFocus.DUE_TODAY, emptySet()).isEmpty)
    }

    @Test
    fun `all day high priority tasks stay visible exactly once across offsets and clock changes`() {
        val dates = listOf("2026-03-08", "2026-11-01", "2026-10-04", "2026-04-05", "2026-12-31")
        val zones = listOf("America/Detroit", "Australia/Lord_Howe", "Asia/Kathmandu", "Pacific/Kiritimati", "Pacific/Pago_Pago", "UTC")
        for (zone in zones) {
            for (date in dates) {
                val day = LocalDate.parse(date)
                val yesterday = allDayTask(1, day.minusDays(1))
                val today = allDayTask(2, day)
                val tomorrow = allDayTask(3, day.plusDays(1))
                val initial = query.copy(dayStart = day.atStartOfDay(ZoneId.of(zone)).toOffsetDateTime())
                val view = datedContent(initial, listOf(yesterday), listOf(today), listOf(tomorrow))
                assertEquals("$date $zone", listOf(1, 2, 3), view.ids(TodayFocus.ALL))
                assertEquals("$date $zone", listOf(1, 2, 3), view.ids(TodayFocus.ATTENTION))
                assertEquals(listOf(3), view.ids(TodayFocus.UPCOMING))
                assertEquals(listOf(1, 2, 3), view.ids(TodayFocus.HIGH))
            }
        }
    }

    @Test
    fun `scheduled UTC midnight tasks still use the query offset like timed pages`() {
        // The query starts at 05:00Z. These midnight instants belong to yesterday and today.
        val yesterday = task(1, -5).copy(startAt = task(1, -6).dueAt)
        val today = task(2, 19).copy(endAt = task(2, 20).dueAt)
        val next = task(3, 24)
        val view = datedContent(query, listOf(yesterday), listOf(today), listOf(next))
        assertEquals(listOf(1, 2, 3), view.ids(TodayFocus.ALL))
        assertEquals(listOf(1, 2, 3), view.ids(TodayFocus.ATTENTION))
    }

    private fun allDayTask(
        id: Int,
        day: LocalDate,
    ) = task(id, null).copy(dueAt = InstantValue(day.atStartOfDay(ZoneOffset.UTC).toInstant()))

    private fun TodayPagedContent.ids(focus: TodayFocus) =
        present(focus, TodaySectionKind.entries.toSet()).sections.filterIsInstance<TodaySection.Tasks>().flatMap { section ->
            assertEquals(section.totalCount, section.values.size)
            section.values.map { it.id }
        }

    private fun datedContent(
        initial: TodayPageQuery,
        late: List<KanbanTask>,
        current: List<KanbanTask>,
        future: List<KanbanTask>,
    ) = TodayPagedContent(
        initial,
        TodayPageRead.Paged(
            TodayPageSummary(future, late + current + future, emptyList(), current.size, late.size, "v1"),
            CollectionPage(current, null, "v1", current.size),
            CollectionPage(late, null, "v1", late.size),
        ),
    )

    private fun content() =
        TodayPagedContent(
            query,
            TodayPageRead.Paged(
                summary,
                CollectionPage(due.take(8), "due-next", "v1", due.size),
                CollectionPage(overdue.take(8), "overdue-next", "v1", overdue.size),
            ),
        )

    private fun task(
        id: Int,
        hour: Long?,
    ) = KanbanTask(
        id = id,
        boardId = 1,
        workspaceId = 1,
        title = "Task $id",
        category = "Doing",
        dueAt = hour?.let { InstantValue(start.plusHours(it).toInstant()) },
    )
}

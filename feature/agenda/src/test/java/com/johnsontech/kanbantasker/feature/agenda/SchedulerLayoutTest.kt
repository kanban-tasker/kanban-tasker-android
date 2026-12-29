package com.johnsontech.kanbantasker.feature.agenda

import com.johnsontech.kanbantasker.core.model.InstantValue
import com.johnsontech.kanbantasker.core.model.KanbanTask
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

class SchedulerLayoutTest {
    private val date = LocalDate.of(2026, 8, 1)

    @Test
    fun `overlapping work blocks receive separate lanes`() {
        val blocks =
            SchedulerLayout.blocks(
                tasks =
                    listOf(
                        task(1, "2026-08-01T09:00:00Z", "2026-08-01T10:30:00Z"),
                        task(2, "2026-08-01T09:30:00Z", "2026-08-01T10:00:00Z"),
                    ),
                date = date,
                zoneId = ZoneOffset.UTC,
            )

        assertEquals(listOf(0, 1), blocks.map(SchedulerTaskBlock::lane))
        assertEquals(listOf(2, 2), blocks.map(SchedulerTaskBlock::laneCount))
    }

    @Test
    fun `non-overlapping blocks reuse the first lane`() {
        val blocks =
            SchedulerLayout.blocks(
                tasks =
                    listOf(
                        task(1, "2026-08-01T09:00:00Z", "2026-08-01T10:00:00Z"),
                        task(2, "2026-08-01T10:00:00Z", "2026-08-01T11:00:00Z"),
                    ),
                date = date,
                zoneId = ZoneOffset.UTC,
            )

        assertEquals(listOf(0, 0), blocks.map(SchedulerTaskBlock::lane))
        assertEquals(listOf(1, 1), blocks.map(SchedulerTaskBlock::laneCount))
    }

    @Test
    fun `tasks outside the selected day are excluded`() {
        val blocks =
            SchedulerLayout.blocks(
                tasks = listOf(task(1, "2026-08-02T09:00:00Z", "2026-08-02T10:00:00Z")),
                date = date,
                zoneId = ZoneOffset.UTC,
            )

        assertEquals(emptyList<SchedulerTaskBlock>(), blocks)
    }

    private fun task(
        id: Int,
        start: String,
        end: String,
    ) = KanbanTask(
        id = id,
        boardId = 1,
        title = "Task $id",
        category = "Doing",
        startAt = InstantValue(Instant.parse(start)),
        endAt = InstantValue(Instant.parse(end)),
    )
}

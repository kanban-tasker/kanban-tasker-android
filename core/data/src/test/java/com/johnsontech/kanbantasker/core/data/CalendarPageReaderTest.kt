package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.model.CalendarPageQuery
import com.johnsontech.kanbantasker.core.model.CalendarPageRead
import com.johnsontech.kanbantasker.core.model.KanbanTask
import com.johnsontech.kanbantasker.core.network.CalendarDayCountWire
import com.johnsontech.kanbantasker.core.network.CalendarDaysSummaryWire
import com.johnsontech.kanbantasker.core.network.CollectionPageWire
import com.johnsontech.kanbantasker.core.network.KanbanApiService
import com.johnsontech.kanbantasker.core.network.PagingCapabilitiesWire
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Response
import java.time.LocalDate
import java.time.ZoneId

@OptIn(ExperimentalCoroutinesApi::class)
class CalendarPageReaderTest {
    private val api = mockk<KanbanApiService>()
    private val date = LocalDate.of(2026, 3, 8)
    private val query = CalendarPageQuery(1, date.minusDays(1), date.plusDays(2), ZoneId.of("America/New_York"))
    private val refreshRequired = """{"code":"billing_access_refresh_required"}"""

    @Test
    fun `billing race retries the same civil dates across DST and reads the selected day only once`() =
        runTest {
            supported()
            val calls = mutableListOf<Map<String, String>>()
            coEvery { api.calendarDays(capture(calls)) } throws
                HttpException(Response.error<Unit>(503, refreshRequired.toResponseBody())) andThen
                CalendarDaysSummaryWire(emptyList(), "v2")
            coEvery { api.calendarDayTasks(any(), any()) } returns CollectionPageWire(emptyList(), null, "v2", 0)
            val result = CalendarPageReader(api).read(query, date) as CalendarPageRead.Paged
            assertEquals(3000L, currentTime)
            assertEquals(2, calls.size)
            assertEquals(calls.first(), calls.last())
            assertEquals("2026-03-07", calls.last()["fromDate"])
            assertEquals("2026-03-10", calls.last()["toDate"])
            assertEquals("America/New_York", calls.last()["timeZoneId"])
            assertEquals("v2", result.summary.collectionVersion)
            coVerify(exactly = 1) { api.calendarDayTasks("2026-03-08", match { it["collectionVersion"] == "v2" }) }
        }

    @Test
    fun `anchored refresh and task pages never retry and cancellation stops an initial retry`() =
        runTest {
            supported()
            val reader = CalendarPageReader(api)
            val pageFailure = HttpException(Response.error<Unit>(503, refreshRequired.toResponseBody()))
            coEvery { api.calendarDayTasks(any(), any()) } throws pageFailure
            assertSame(pageFailure, runCatching { reader.read(query, date) }.exceptionOrNull())
            val anchored = HttpException(Response.error<Unit>(503, refreshRequired.toResponseBody()))
            coEvery { api.calendarDays(any()) } throws anchored
            assertSame(anchored, runCatching { reader.read(query, date, anchorTaskId = 42) }.exceptionOrNull())
            assertEquals(0L, currentTime)
            coEvery { api.calendarDays(any()) } throws HttpException(Response.error<Unit>(503, refreshRequired.toResponseBody()))
            assertNull(withTimeoutOrNull(2500) { reader.read(query, date) })
            coVerify(exactly = 3) { api.calendarDays(any()) }
            coVerify(exactly = 1) { api.calendarDayTasks(any(), any()) }
        }

    @Test
    fun `summary and selected page keep dates zone and revision bound`() =
        runTest {
            supported()
            val result = CalendarPageReader(api).read(query, date) as CalendarPageRead.Paged
            assertEquals(12, result.summary.counts[date.plusDays(1)])
            assertEquals(0, result.tasks.totalCount)
            coVerify(exactly = 1) {
                api.calendarDayTasks(
                    "2026-03-08",
                    match {
                        it["collectionVersion"] == "v1" && it["timeZoneId"] == "America/New_York" && it["fromDate"] == "2026-03-07"
                    },
                )
            }
        }

    @Test
    fun `mixed revisions and invalid day counts are not displayed`() =
        runTest {
            supported()
            coEvery { api.calendarDayTasks(any(), any()) } returns CollectionPageWire(emptyList(), null, "v2", 0)
            assertEquals(CalendarPageRead.Changed, CalendarPageReader(api).read(query, date))
            coEvery { api.calendarDays(any()) } returns
                CalendarDaysSummaryWire(listOf(CalendarDayCountWire("2027-01-01", 12)), "v1")
            assertTrue(runCatching { CalendarPageReader(api).read(query, date) }.isFailure)
        }

    @Test
    fun `absent capability rejects without retired calendar query`() =
        runTest {
            for (code in listOf(404, 405)) {
                coEvery { api.pagingCapabilities() } throws http(code)
                assertTrue(runCatching { CalendarPageReader(api).read(query, date) }.exceptionOrNull() is IllegalStateException)
            }
            for (code in listOf(401, 403, 429, 503)) {
                coEvery { api.pagingCapabilities() } throws http(code)
                assertTrue(runCatching { CalendarPageReader(api).read(query, date) }.exceptionOrNull() is HttpException)
            }
        }

    @Test
    fun `authority changed during selected day response prevents publishing`() =
        runTest {
            supported()
            var current = true
            coEvery { api.calendarDayTasks(any(), any()) } answers {
                current = false
                CollectionPageWire(emptyList(), null, "v1", 0)
            }
            assertTrue(runCatching { CalendarPageReader(api).read(query, date) { check(current) } }.isFailure)
            coVerify(exactly = 1) { api.calendarDayTasks(any(), any()) }
        }

    @Test
    fun `authority change and looping cursor stop followup reads`() =
        runTest {
            supported()
            assertTrue(runCatching { CalendarPageReader(api).read(query, date) { error("changed owner") } }.isFailure)
            coVerify(exactly = 0) { api.calendarDays(any()) }
            coEvery { api.calendarDayTasks(any(), any()) } returns CollectionPageWire(emptyList(), "loop", "v1")
            assertTrue(runCatching { CalendarPageReader(api).next(query, date, "v1", "loop") }.isFailure)
        }

    private fun supported() {
        coEvery { api.pagingCapabilities() } returns
            PagingCapabilitiesWire(1, 50, 100, listOf("calendar-days", "calendar-day-anchors", "calendar-day-before-anchors"))
        coEvery { api.calendarDays(any()) } returns
            CalendarDaysSummaryWire(listOf(CalendarDayCountWire("2026-03-09", 12)), "v1")
        coEvery { api.calendarDayTasks(any(), any()) } returns CollectionPageWire(emptyList(), null, "v1", 0)
    }

    @Test
    fun `real task seeks preserve civil dates completion inclusion and scoped anchor direction`() =
        runTest {
            supported()
            val task = KanbanTask(id = 40, boardId = 2, workspaceId = 1, title = "Completed", category = "Done")
            coEvery { api.calendarDayTasks(any(), any()) } returns
                CollectionPageWire(listOf(task), null, "v1", 1, isAnchoredWindow = true)
            val reader = CalendarPageReader(api)
            assertEquals(listOf(task), reader.next(query, date, "v1", null, seek = CalendarDaySeek(anchorTaskId = 40)).items)
            reader.next(query, date, "v1", null, seek = CalendarDaySeek(beforeTaskId = 41))
            coVerify {
                api.calendarDayTasks(
                    "2026-03-08",
                    match {
                        it["pageSize"] == "50" &&
                            it["collectionVersion"] == "v1" &&
                            it["beforeTaskId"] == "41" &&
                            it["timeZoneId"] == "America/New_York" &&
                            !it.containsKey("anchorTaskId") &&
                            !it.containsKey("todayMode") &&
                            !it.containsKey("excludeCompleted") &&
                            !it.containsKey("dayBasis")
                    },
                )
            }
            assertTrue(runCatching { reader.next(query, date, "v1", null, CalendarDaySeek(40, 41)) }.isFailure)
            assertTrue(runCatching { reader.next(query, date, "v1", null, seek = CalendarDaySeek(beforeTaskId = 40)) }.isFailure)
            assertTrue(runCatching { reader.next(query, date, "v1", null, seek = CalendarDaySeek(anchorTaskId = 39)) }.isFailure)
            coEvery { api.calendarDayTasks(any(), any()) } returns
                CollectionPageWire(listOf(task.copy(workspaceId = 2)), null, "v1", 1, isAnchoredWindow = true)
            assertTrue(runCatching { reader.next(query, date, "v1", null, seek = CalendarDaySeek(anchorTaskId = 40)) }.isFailure)
        }

    @Test
    fun `missing reverse contract fails closed without loading a legacy task snapshot`() =
        runTest {
            coEvery { api.pagingCapabilities() } returns
                PagingCapabilitiesWire(1, 50, 100, listOf("calendar-days", "calendar-day-anchors"))
            assertTrue(runCatching { CalendarPageReader(api).read(query, date) }.isFailure)
            coVerify(exactly = 0) { api.calendarDays(any()) }
            coVerify(exactly = 0) { api.calendarDayTasks(any(), any()) }
        }

    private fun http(code: Int) = HttpException(Response.error<Any>(code, "{}".toResponseBody()))
}

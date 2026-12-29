package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.model.AgendaQuery
import com.johnsontech.kanbantasker.core.model.InstantValue
import com.johnsontech.kanbantasker.core.model.ScheduleDaysQuery
import com.johnsontech.kanbantasker.core.model.ScheduleFacetKind
import com.johnsontech.kanbantasker.core.model.SchedulePageQuery
import com.johnsontech.kanbantasker.core.model.SchedulePageRead
import com.johnsontech.kanbantasker.core.network.CalendarDayCountWire
import com.johnsontech.kanbantasker.core.network.CollectionPageWire
import com.johnsontech.kanbantasker.core.network.KanbanApiService
import com.johnsontech.kanbantasker.core.network.NetworkJson
import com.johnsontech.kanbantasker.core.network.PagingCapabilitiesWire
import com.johnsontech.kanbantasker.core.network.ScheduleDaysSummaryWire
import com.johnsontech.kanbantasker.core.network.SchedulePreparationWire
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import okhttp3.Headers.Companion.headersOf
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Response
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId

class SchedulePageReaderTest {
    private val api = mockk<KanbanApiService>()
    private val identity = "33333333-2222-1111-aaaa-777777777777"
    private val query =
        SchedulePageQuery(
            AgendaQuery(workspaceId = 1, query = "search"),
            OffsetDateTime.parse("2026-03-08T00:00:00-05:00"),
            OffsetDateTime.parse("2026-03-09T00:00:00-04:00"),
            ZoneId.of("America/Detroit"),
        )

    @Test
    fun `preparation is explicit with retry deadline and original display offsets`() =
        runTest {
            supported()
            coEvery { api.schedulePage(any()) } returns
                Response.success(
                    202,
                    NetworkJson.parseToJsonElement(
                        """{"projectionId":"$identity","status":"queued","processedTaskCount":0,"occurrenceCount":0}""",
                    ),
                )
            val result = SchedulePageReader(api).read(query, null, null) as SchedulePageRead.Preparing
            assertEquals(identity, result.preparation.projectionId)
            assertEquals(60_000L, result.retryAfterMillis)
            coVerify {
                api.schedulePage(
                    match {
                        it["from"] == "2026-03-08T00:00-05:00" &&
                            it["to"] == "2026-03-09T00:00-04:00" &&
                            it["timeZoneId"] == "America/Detroit"
                    },
                )
            }
        }

    @Test
    fun `ready cache response carries owned projection and complete count`() =
        runTest {
            supported()
            ready()
            val result = SchedulePageReader(api).read(query, null, null) as SchedulePageRead.Ready
            assertEquals(identity, result.projectionId)
            assertEquals(90, result.page.totalCount)
            assertTrue(runCatching { SchedulePageReader(api).read(query, "44444444-2222-1111-aaaa-777777777777", null) }.isFailure)
        }

    @Test
    fun `status uses owned UUID endpoint and rejects mismatched identity`() =
        runTest {
            coEvery { api.scheduleProjection(identity) } returns SchedulePreparationWire(identity, "ready", 20, 90)
            assertEquals("ready", SchedulePageReader(api).status(identity).status)
            assertTrue(runCatching { SchedulePageReader(api).status("https://other.invalid/status") }.isFailure)
            coEvery { api.scheduleProjection(identity) } returns
                SchedulePreparationWire("44444444-2222-1111-aaaa-777777777777", "ready", 20, 90)
            assertTrue(runCatching { SchedulePageReader(api).status(identity) }.isFailure)
        }

    @Test
    fun `absent capability fails closed and changed authority blocks reads`() =
        runTest {
            for (code in listOf(404, 405)) {
                coEvery { api.pagingCapabilities() } throws http(code)
                assertTrue(runCatching { SchedulePageReader(api).read(query, null, null) }.exceptionOrNull() is IllegalStateException)
            }
            for (code in listOf(401, 402, 403, 429, 503)) {
                coEvery { api.pagingCapabilities() } throws http(code)
                assertTrue(runCatching { SchedulePageReader(api).read(query, null, null) }.exceptionOrNull() is HttpException)
            }
            supported()
            assertTrue(runCatching { SchedulePageReader(api).read(query, null, null) { error("changed account") } }.isFailure)
            coVerify(exactly = 0) { api.schedulePage(any()) }
        }

    @Test
    fun `missing facets capability and looping facet cursor fail closed`() =
        runTest {
            coEvery { api.pagingCapabilities() } returns PagingCapabilitiesWire(1, 50, 100, listOf("schedule"))
            assertTrue(runCatching { SchedulePageReader(api).read(query, null, null) }.isFailure)
            coEvery { api.scheduleFacets(identity, "tags", any()) } returns CollectionPageWire(emptyList(), "loop", "v1")
            assertTrue(runCatching { SchedulePageReader(api).facets(identity, ScheduleFacetKind.TAGS, "", "loop") }.isFailure)
        }

    @Test
    fun `day summary rejects missing dates foreign projection and negative totals`() =
        runTest {
            val date = LocalDate.of(2026, 3, 8)
            val days = ScheduleDaysQuery(date, date.plusDays(1), ZoneId.of("America/New_York"))
            val valid = ScheduleDaysSummaryWire(identity, listOf(CalendarDayCountWire(date.toString(), 125)), "v1")
            coEvery { api.scheduleDays(identity, any()) } returns valid
            assertEquals(125, SchedulePageReader(api).days(identity, days).counts[date])
            for (invalid in listOf(
                valid.copy(days = emptyList()),
                valid.copy(projectionId = "other"),
                valid.copy(days = listOf(CalendarDayCountWire(date.toString(), -1))),
            )) {
                coEvery { api.scheduleDays(identity, any()) } returns invalid
                assertTrue(runCatching { SchedulePageReader(api).days(identity, days) }.isFailure)
            }
        }

    @Test
    fun `selected day forwards exact civil window and rejects missing ownership or count`() =
        runTest {
            val date = LocalDate.of(2026, 3, 8)
            val days = ScheduleDaysQuery(date, date.plusDays(1), ZoneId.of("America/New_York"))
            coEvery { api.scheduleDayPage(identity, date.toString(), any()) } returns
                CollectionPageWire(emptyList(), null, "v1", 125, projectionId = identity)
            assertEquals(125, SchedulePageReader(api).dayPage(identity, days, date, null).totalCount)
            coVerify {
                api.scheduleDayPage(
                    identity,
                    "2026-03-08",
                    match {
                        it["fromDate"] == "2026-03-08" && it["toDate"] == "2026-03-09" && it["timeZoneId"] == "America/New_York"
                    },
                )
            }
            coEvery { api.scheduleDayPage(identity, date.toString(), any()) } returns CollectionPageWire(emptyList(), null, "v1", 125)
            assertTrue(runCatching { SchedulePageReader(api).dayPage(identity, days, date, null) }.isFailure)
            coEvery { api.scheduleDayPage(identity, date.toString(), any()) } returns
                CollectionPageWire(emptyList(), null, "v1", projectionId = identity)
            assertTrue(runCatching { SchedulePageReader(api).dayPage(identity, days, date, null) }.isFailure)
        }

    @Test
    fun `authority changed while schedule HTTP was pending rejects the response`() =
        runTest {
            supported()
            var current = true
            coEvery { api.schedulePage(any()) } answers {
                current = false
                Response.success(
                    NetworkJson.parseToJsonElement(
                        """{"items":[],"nextCursor":null,"collectionVersion":"v1","totalCount":0,"projectionId":"$identity"}""",
                    ),
                )
            }
            assertTrue(
                runCatching {
                    SchedulePageReader(api).read(query, null, null) { check(current) }
                }.isFailure,
            )
            coVerify(exactly = 1) { api.schedulePage(any()) }
        }

    @Test
    fun `explicit complete snapshot pins projection and drains canonical pages without a preparation replay`() =
        runTest {
            supported()
            val options =
                query.agenda.copy(
                    from = InstantValue(query.from.toInstant()),
                    to = InstantValue(query.to.toInstant()),
                    timeZoneId = query.zoneId.id,
                )
            var calls = 0
            coEvery { api.schedulePage(any()) } answers {
                val parameters = firstArg<Map<String, String>>()
                assertEquals("America/Detroit", parameters["timeZoneId"])
                assertEquals(query.from.toString(), parameters["from"])
                assertEquals(query.to.toString(), parameters["to"])
                val second = ++calls == 2
                val nextCursor = if (second) "null" else "\"opaque+/=\""
                if (second) {
                    assertEquals(identity, parameters["projectionId"])
                    assertEquals("opaque+/=", parameters["cursor"])
                }
                Response.success(
                    NetworkJson.parseToJsonElement(
                        """{"items":[],"nextCursor":$nextCursor,
                        "collectionVersion":"v1","totalCount":0,"projectionId":"$identity"}""",
                    ),
                )
            }
            val complete = api.readCompleteSchedule(options)
            assertTrue(complete.occurrences.isEmpty())
            assertEquals(options.from, complete.from)
            assertEquals(2, calls)
            coEvery { api.schedulePage(any()) } returns
                Response.success(
                    202,
                    NetworkJson.parseToJsonElement(
                        """{"projectionId":"$identity","status":"queued","processedTaskCount":0,"occurrenceCount":0}""",
                    ),
                )
            assertTrue(runCatching { api.readCompleteSchedule(options) }.exceptionOrNull() is IllegalStateException)
            coVerify(exactly = 3) { api.schedulePage(any()) }
        }

    @Test
    fun `complete snapshot rejects fewer occurrences than the authoritative count`() =
        runTest {
            supported()
            val options = query.agenda.copy(from = InstantValue(query.from.toInstant()), to = InstantValue(query.to.toInstant()))
            coEvery { api.schedulePage(any()) } returns
                Response.success(
                    NetworkJson.parseToJsonElement(
                        """{"items":[],"nextCursor":null,"collectionVersion":"v1","totalCount":2,"projectionId":"$identity"}""",
                    ),
                )
            assertTrue(runCatching { api.readCompleteSchedule(options) }.isFailure)
            coVerify(exactly = 1) { api.schedulePage(any()) }
        }

    private fun supported() {
        coEvery { api.pagingCapabilities() } returns
            PagingCapabilitiesWire(1, 50, 100, listOf("schedule", "schedule-facets", "schedule-days"))
    }

    private fun ready() {
        coEvery { api.schedulePage(any()) } returns
            Response.success(
                NetworkJson.parseToJsonElement(
                    """{"items":[],"nextCursor":"next","collectionVersion":"v1","totalCount":90,"projectionId":"$identity"}""",
                ),
                headersOf("Retry-After", "2"),
            )
    }

    private fun http(code: Int) = HttpException(Response.error<Any>(code, "{}".toResponseBody()))
}

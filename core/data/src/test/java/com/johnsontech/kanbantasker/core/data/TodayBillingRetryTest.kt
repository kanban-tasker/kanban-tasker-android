package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.model.AgendaScope
import com.johnsontech.kanbantasker.core.model.KanbanTask
import com.johnsontech.kanbantasker.core.model.TodayPageOrder
import com.johnsontech.kanbantasker.core.model.TodayPageQuery
import com.johnsontech.kanbantasker.core.model.TodayPageRead
import com.johnsontech.kanbantasker.core.model.TodayWindowAnchors
import com.johnsontech.kanbantasker.core.network.CollectionPageWire
import com.johnsontech.kanbantasker.core.network.KanbanApiService
import com.johnsontech.kanbantasker.core.network.PagingCapabilitiesWire
import com.johnsontech.kanbantasker.core.network.TodaySummaryWire
import com.johnsontech.kanbantasker.core.network.TodayTaskBootstrapWire
import com.johnsontech.kanbantasker.core.network.pageRetryDelayMillis
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Response
import java.time.OffsetDateTime

@OptIn(ExperimentalCoroutinesApi::class)
class TodayBillingRetryTest {
    private val api = mockk<KanbanApiService>()
    private val reader = TodayPageReader(api)
    private val query = TodayPageQuery(AgendaScope.CURRENT, 7, OffsetDateTime.parse("2026-03-08T00:00:00-05:00"))
    private val task = KanbanTask(9, boardId = 2, workspaceId = 7, title = "Task", category = "Open")
    private val due = CollectionPageWire(listOf(task), null, "v2", 1)
    private val overdue = CollectionPageWire<KanbanTask>(emptyList(), null, "v2", 0)
    private val summary = TodaySummaryWire(emptyList(), emptyList(), emptyList(), 1, 0, "v2")
    private val refreshRequired = """{"code":"billing_access_refresh_required","billingState":"unavailable"}"""

    init {
        coEvery { api.pagingCapabilities() } returns
            PagingCapabilitiesWire(
                1,
                50,
                100,
                listOf("agenda-summary", "agenda-tasks", "agenda-task-anchors", "agenda-task-before-anchors", "agenda-widget-order"),
            )
    }

    @Test
    fun `initial retry keeps the exact current or all query and starts each section only after success`() =
        runTest {
            val calls = mutableListOf<Map<String, String>>()
            val times = mutableListOf<Long>()
            coEvery { api.todaySummary(capture(calls)) } coAnswers {
                times += currentTime
                if (times.size % 2 == 1) throw failure()
                summary
            }
            coEvery { api.agendaTasksPage("today-due", any()) } returns due
            coEvery { api.agendaTasksPage("today-overdue", any()) } returns overdue
            for (scope in listOf(AgendaScope.CURRENT, AgendaScope.ALL)) {
                val expected =
                    mapOf(
                        "scope" to scope.name.lowercase(),
                        "workspaceId" to "7",
                        "date" to "2026-03-08T00:00-05:00",
                        "includeTaskBootstrap" to "true",
                    )
                val result = reader.read(query.copy(scope = scope)) as TodayPageRead.Paged
                assertEquals(listOf(expected, expected), calls.takeLast(2))
                assertEquals(listOf(9), result.due.items.map { it.id })
                assertEquals("v2", result.summary.collectionVersion)
            }
            assertEquals(listOf(0L, 3000L, 3000L, 6000L), times)
            coVerify(exactly = 2) { api.agendaTasksPage("today-due", any()) }
            coVerify(exactly = 2) { api.agendaTasksPage("today-overdue", any()) }
        }

    @Test
    fun `missing and short retry delays use three seconds and longer delays up to five preserve bundled pages`() =
        runTest {
            val bundled = summary.copy(taskBootstrap = TodayTaskBootstrapWire(due, overdue))
            val cases = listOf(null to 3000L, "0" to 3000L, "2" to 3000L, "4" to 4000L, "5" to 5000L)
            for ((header, expected) in cases) {
                val start = currentTime
                coEvery { api.todaySummary(any()) } throws failure(header = header) andThen bundled
                val result = reader.read(query) as TodayPageRead.Paged
                assertEquals(expected, currentTime - start)
                assertEquals(listOf(9), result.due.items.map { it.id })
            }
            coVerify(exactly = cases.size * 2) { api.todaySummary(any()) }
            coVerify(exactly = 0) { api.agendaTasksPage(any(), any()) }
        }

    @Test
    fun `refresh code in problem extensions retries but mismatched collection versions still return Changed`() =
        runTest {
            val body = """{"status":503,"extensions":{"code":"billing_access_refresh_required"}}"""
            coEvery { api.todaySummary(any()) } throws failure(body = body) andThen summary
            coEvery { api.agendaTasksPage("today-due", any()) } returns due.copy(collectionVersion = "v3")
            coEvery { api.agendaTasksPage("today-overdue", any()) } returns overdue
            assertSame(TodayPageRead.Changed, reader.read(query))
            assertEquals(3000L, currentTime)
            coVerify(exactly = 2) { api.todaySummary(any()) }
            coVerify(exactly = 1) { api.agendaTasksPage("today-due", any()) }
            coVerify(exactly = 1) { api.agendaTasksPage("today-overdue", any()) }
        }

    @Test
    fun `unrelated errors malformed responses and unsupported delays reach the mapper unread`() =
        runTest {
            val padding = "x".repeat(64 * 1024)
            val cases =
                listOf(
                    "6" to refreshRequired,
                    "invalid" to refreshRequired,
                    "-1" to refreshRequired,
                    "1" to """{"code":"billing_cache_authority_unavailable"}""",
                    "1" to """{"status":403,"code":"billing_access_refresh_required"}""",
                    "1" to """{"status":503,"code":"billing_access_refresh_required","detail":"$padding"}""",
                    "1" to """{"detail":"billing_access_refresh_required"}""",
                    "1" to "invalid",
                )
            for ((header, body) in cases) {
                val error = failure(header = header, body = body)
                coEvery { api.todaySummary(any()) } throws error
                assertSame(error, runCatching { reader.read(query) }.exceptionOrNull())
                assertEquals(body, error.response()?.errorBody()?.string())
            }
            assertEquals(0L, currentTime)
            coVerify(exactly = cases.size) { api.todaySummary(any()) }
            coVerify(exactly = 0) { api.agendaTasksPage(any(), any()) }
        }

    @Test
    fun `denial or throttling never starts a retry even with a refresh code`() =
        runTest {
            val statuses = listOf(401, 402, 403, 404, 429, 500, 502)
            for (status in statuses) {
                val original = failure(status)
                coEvery { api.todaySummary(any()) } throws original
                assertSame(original, runCatching { reader.read(query) }.exceptionOrNull())
                assertEquals(refreshRequired, original.response()?.errorBody()?.string())
            }
            assertEquals(0L, currentTime)
            coVerify(exactly = statuses.size) { api.todaySummary(any()) }
            coVerify(exactly = 0) { api.agendaTasksPage(any(), any()) }
        }

    @Test
    fun `a second refresh conflict denial or throttle escapes without another retry or any pages`() =
        runTest {
            val statuses = listOf(503, 401, 402, 403, 404, 429)
            for (status in statuses) {
                val terminal = failure(status, if (status == 429) "30" else "1")
                coEvery { api.todaySummary(any()) } throws failure() andThenThrows terminal
                assertSame(terminal, runCatching { reader.read(query) }.exceptionOrNull())
                if (status == 429) assertEquals(30_000L, terminal.pageRetryDelayMillis())
                assertEquals(refreshRequired, terminal.response()?.errorBody()?.string())
            }
            assertEquals(3000L * statuses.size, currentTime)
            coVerify(exactly = 2 * statuses.size) { api.todaySummary(any()) }
            coVerify(exactly = 0) { api.agendaTasksPage(any(), any()) }
        }

    @Test
    fun `caller deadline during the wait cancels the retry`() =
        runTest {
            coEvery { api.todaySummary(any()) } throws failure()
            assertNull(withTimeoutOrNull(500) { reader.read(query) })
            assertEquals(500L, currentTime)
            coVerify(exactly = 1) { api.todaySummary(any()) }
            coVerify(exactly = 0) { api.agendaTasksPage(any(), any()) }
        }

    @Test
    fun `owner change during the wait blocks the second summary`() =
        runTest {
            coEvery { api.todaySummary(any()) } throws failure()
            val stale = IllegalStateException("stale owner")
            var current = true
            val read = async { runCatching { reader.read(query, ensureCurrent = { if (!current) throw stale }) } }
            runCurrent()
            current = false
            assertSame(stale, read.await().exceptionOrNull())
            coVerify(exactly = 1) { api.todaySummary(any()) }
            coVerify(exactly = 0) { api.agendaTasksPage(any(), any()) }
        }

    @Test
    fun `anchored and widget summaries do not retry`() =
        runTest {
            val cases =
                listOf(
                    query to TodayWindowAnchors(due = 9),
                    query to TodayWindowAnchors(overdue = 8),
                    query.copy(order = TodayPageOrder.WIDGET) to TodayWindowAnchors(),
                )
            for ((request, anchors) in cases) {
                val error = failure()
                coEvery { api.todaySummary(any()) } throws error
                assertSame(error, runCatching { reader.read(request, anchors) }.exceptionOrNull())
                assertEquals(refreshRequired, error.response()?.errorBody()?.string())
            }
            assertEquals(0L, currentTime)
            coVerify(exactly = cases.size) { api.todaySummary(any()) }
            coVerify(exactly = 0) { api.agendaTasksPage(any(), any()) }
        }

    @Test
    fun `a section conflict does not replay the summary or either section`() =
        runTest {
            val error = failure()
            coEvery { api.todaySummary(any()) } returns summary
            coEvery { api.agendaTasksPage("today-due", any()) } throws error
            coEvery { api.agendaTasksPage("today-overdue", any()) } returns overdue
            assertSame(error, runCatching { reader.read(query) }.exceptionOrNull())
            assertEquals(0L, currentTime)
            coVerify(exactly = 1) { api.todaySummary(any()) }
            coVerify(exactly = 1) { api.agendaTasksPage("today-due", any()) }
            coVerify(exactly = 1) { api.agendaTasksPage("today-overdue", any()) }
        }

    private fun failure(
        status: Int = 503,
        header: String? = "1",
        body: String = refreshRequired,
    ): HttpException {
        val raw =
            okhttp3.Response
                .Builder()
                .request(Request.Builder().url("https://example.test/api/v1/agenda/today/summary").build())
                .protocol(Protocol.HTTP_1_1)
                .code(status)
                .message("Test response")
                .apply { if (header != null) header("Retry-After", header) }
                .build()
        return HttpException(Response.error<Unit>(body.toResponseBody("application/problem+json".toMediaType()), raw))
    }
}

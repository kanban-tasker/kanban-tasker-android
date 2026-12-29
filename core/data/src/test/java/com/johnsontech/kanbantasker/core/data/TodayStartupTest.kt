package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.model.AgendaScope
import com.johnsontech.kanbantasker.core.model.KanbanTask
import com.johnsontech.kanbantasker.core.model.TodayPageQuery
import com.johnsontech.kanbantasker.core.model.TodayPageRead
import com.johnsontech.kanbantasker.core.model.TodayWindowAnchors
import com.johnsontech.kanbantasker.core.network.CollectionPageWire
import com.johnsontech.kanbantasker.core.network.KanbanApiService
import com.johnsontech.kanbantasker.core.network.PagingCapabilitiesWire
import com.johnsontech.kanbantasker.core.network.TodaySummaryWire
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Response
import java.time.OffsetDateTime

@OptIn(ExperimentalCoroutinesApi::class)
class TodayStartupTest {
    private val api = mockk<KanbanApiService>()
    private val reader = TodayPageReader(api)
    private val query = TodayPageQuery(AgendaScope.ALL, 1, OffsetDateTime.parse("2026-03-08T00:00:00-05:00"))
    private val row = KanbanTask(9, boardId = 2, workspaceId = 4, title = "Task", category = "Open")

    init {
        coEvery { api.pagingCapabilities() } returns
            PagingCapabilitiesWire(
                1,
                50,
                100,
                listOf("agenda-summary", "agenda-tasks", "agenda-task-anchors", "agenda-task-before-anchors"),
            )
        coEvery { api.todaySummary(any()) } coAnswers {
            delay(100)
            TodaySummaryWire(emptyList(), emptyList(), emptyList(), 1, 0, "v1")
        }
    }

    @Test
    fun `summary precedes one concurrent pair and later due response stays in the right section`() =
        runTest {
            val starts = mutableListOf<Long>()
            coEvery { api.agendaTasksPage("today-due", any()) } coAnswers {
                starts += currentTime
                delay(500)
                CollectionPageWire(listOf(row), null, "v1", 1)
            }
            coEvery { api.agendaTasksPage("today-overdue", any()) } coAnswers {
                starts += currentTime
                delay(400)
                CollectionPageWire(emptyList(), null, "v1", 0)
            }
            val result = reader.read(query) as TodayPageRead.Paged
            assertEquals(listOf(100L, 100L), starts)
            assertEquals(600L, currentTime)
            assertEquals(listOf(9), result.due.items.map { it.id })
            assertTrue(result.overdue.items.isEmpty())
        }

    @Test
    fun `both requests cancel with the caller deadline`() =
        runTest {
            var cancelled = 0
            coEvery { api.agendaTasksPage(any(), any()) } coAnswers {
                try {
                    awaitCancellation()
                } finally {
                    cancelled++
                }
            }
            assertNull(withTimeoutOrNull(200) { reader.read(query) })
            assertEquals(2, cancelled)
        }

    @Test
    fun `first throttle is reported even when a stalled sibling hits the caller deadline`() =
        runTest {
            var cancelled = false
            val observed = mutableListOf<Long>()
            coEvery { api.agendaTasksPage("today-due", any()) } throws failure(429, "120")
            coEvery { api.agendaTasksPage("today-overdue", any()) } coAnswers {
                try {
                    awaitCancellation()
                } finally {
                    cancelled = true
                }
            }
            val result = withTimeoutOrNull(20_000) { reader.read(query, onThrottleMillis = { observed += it }) }
            assertNull(result)
            assertTrue(cancelled)
            assertEquals(listOf(120_000L), observed)
        }

    @Test
    fun `throttle never masks a later access denial`() =
        runTest {
            val observed = mutableListOf<Long>()
            val denial = failure(403)
            coEvery { api.agendaTasksPage("today-overdue", any()) } throws failure(429, "90")
            coEvery { api.agendaTasksPage("today-due", any()) } coAnswers {
                delay(900)
                throw denial
            }
            val result = runCatching { reader.read(query, onThrottleMillis = { observed += it }) }
            assertSame(denial, result.exceptionOrNull())
            assertEquals(listOf(90_000L), observed)
        }

    @Test
    fun `late denial wins over an earlier transport failure`() =
        runTest {
            for (status in listOf(401, 402, 403, 404)) {
                val denial = failure(status)
                coEvery { api.agendaTasksPage("today-due", any()) } throws failure(503)
                coEvery { api.agendaTasksPage("today-overdue", any()) } coAnswers {
                    delay(20)
                    throw denial
                }
                assertSame(denial, runCatching { reader.read(query) }.exceptionOrNull())
            }
        }

    @Test
    fun `access denial immediately cancels a stalled sibling`() =
        runTest {
            val denial = failure(403)
            var cancelled = false
            coEvery { api.agendaTasksPage("today-due", any()) } coAnswers {
                try {
                    awaitCancellation()
                } finally {
                    cancelled = true
                }
            }
            coEvery { api.agendaTasksPage("today-overdue", any()) } throws denial
            assertSame(denial, runCatching { reader.read(query) }.exceptionOrNull())
            assertTrue(cancelled)
        }

    @Test
    fun `longer throttle wins over conflicts and shorter throttle`() =
        runTest {
            val longest = failure(429, "120")
            coEvery { api.agendaTasksPage("today-overdue", any()) } throws longest
            for (other in listOf(failure(409), failure(429, "3"))) {
                coEvery { api.agendaTasksPage("today-due", any()) } throws other
                assertSame(longest, runCatching { reader.read(query) }.exceptionOrNull())
            }
        }

    @Test
    fun `retained anchor failure prevents a second read`() =
        runTest {
            val missing = failure(404)
            coEvery { api.agendaTasksPage("today-due", any()) } coAnswers {
                delay(30)
                throw missing
            }
            assertSame(missing, runCatching { reader.read(query, TodayWindowAnchors(due = 9)) }.exceptionOrNull())
            coVerify(exactly = 0) { api.agendaTasksPage("today-overdue", any()) }
        }

    private fun failure(
        status: Int,
        retryAfter: String = "1",
    ): HttpException {
        val response =
            okhttp3.Response
                .Builder()
                .request(Request.Builder().url("https://example.test/").build())
                .protocol(Protocol.HTTP_1_1)
                .code(status)
                .message("Failure")
                .header("Retry-After", retryAfter)
                .build()
        return HttpException(Response.error<Any>("{}".toResponseBody(), response))
    }
}

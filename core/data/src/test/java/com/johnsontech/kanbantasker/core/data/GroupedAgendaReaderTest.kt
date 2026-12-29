package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.model.AgendaGrouping
import com.johnsontech.kanbantasker.core.model.AgendaQuery
import com.johnsontech.kanbantasker.core.model.AgendaScope
import com.johnsontech.kanbantasker.core.model.GroupedAgendaQuery
import com.johnsontech.kanbantasker.core.model.GroupedAgendaRead
import com.johnsontech.kanbantasker.core.model.KanbanTask
import com.johnsontech.kanbantasker.core.network.AgendaBoardOptionWire
import com.johnsontech.kanbantasker.core.network.AgendaGroupPreviewWire
import com.johnsontech.kanbantasker.core.network.AgendaGroupWire
import com.johnsontech.kanbantasker.core.network.CollectionPageWire
import com.johnsontech.kanbantasker.core.network.GroupedAgendaSummaryWire
import com.johnsontech.kanbantasker.core.network.GroupedAgendaViewWire
import com.johnsontech.kanbantasker.core.network.KanbanApiService
import com.johnsontech.kanbantasker.core.network.PagingCapabilitiesWire
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Response
import java.time.Instant

@OptIn(ExperimentalCoroutinesApi::class)
class GroupedAgendaReaderTest {
    private val api = mockk<KanbanApiService>()
    private val query =
        GroupedAgendaQuery(
            AgendaScope.ALL,
            1,
            AgendaGrouping.COLUMN,
            "America/New_York",
            Instant.parse("2026-03-08T16:00:00Z"),
            query = "Far board",
            includeArchived = true,
        )

    private fun refreshRequired() =
        HttpException(Response.error<Unit>(503, """{"code":"billing_access_refresh_required"}""".toResponseBody()))

    @Test
    fun `billing race preserves initial My Plate filters time zone instant and account`() =
        runTest {
            supported()
            val calls = mutableListOf<Map<String, String>>()
            coEvery { api.groupedAgendaView(capture(calls)) } throws refreshRequired() andThen fixture()
            val reader = GroupedAgendaReader(api)
            val result = reader.view(query, null) as GroupedAgendaRead.Paged
            assertEquals(3000L, currentTime)
            assertEquals(2, calls.size)
            assertEquals(calls.first(), calls.last())
            assertEquals("America/New_York", calls.last()["timeZoneId"])
            assertEquals("2026-03-08T16:00:00Z", calls.last()["asOf"])
            assertEquals("Far board", calls.last()["query"])
            assertEquals(120, result.summary.matchingCount)
            val changed = IllegalStateException("changed owner")
            coEvery { api.groupedAgendaView(any()) } throws refreshRequired()
            val failed = runCatching { reader.view(query, null) { if (currentTime > 3000L) throw changed } }
            assertSame(changed, failed.exceptionOrNull())
            coVerify(exactly = 3) { api.groupedAgendaView(any()) }
        }

    @Test
    fun `cursor anchors and versioned views never retry and a second conflict is terminal`() =
        runTest {
            supported()
            val reader = GroupedAgendaReader(api)
            val excluded =
                listOf(
                    query to "cursor",
                    query.copy(collectionVersion = "v1") to null,
                    query.copy(anchorGroupKey = "a") to null,
                    query.copy(beforeGroupKey = "b") to null,
                    query.copy(anchorTaskId = 1) to null,
                    query.copy(beforeTaskId = 2) to null,
                )
            for ((request, cursor) in excluded) {
                val error = refreshRequired()
                coEvery { api.groupedAgendaView(any()) } throws error
                assertSame(error, runCatching { reader.view(request, cursor) }.exceptionOrNull())
            }
            assertEquals(0L, currentTime)
            val terminal = refreshRequired()
            coEvery { api.groupedAgendaView(any()) } throws refreshRequired() andThenThrows terminal
            assertSame(terminal, runCatching { reader.view(query, null) }.exceptionOrNull())
            assertEquals(3000L, currentTime)
            coVerify(exactly = excluded.size + 2) { api.groupedAgendaView(any()) }
        }

    @Test
    fun `bounded view preserves full metrics and returned group identities`() =
        runTest {
            supported()
            coEvery { api.groupedAgendaView(any()) } returns fixture()
            val result = GroupedAgendaReader(api).view(query, null) as GroupedAgendaRead.Paged
            assertEquals(120, result.summary.matchingCount)
            assertEquals(
                100,
                result.groups.items
                    .single()
                    .totalCount,
            )
            assertEquals(
                8,
                result.previews
                    .single()
                    .tasks.items.size,
            )
            coVerify(exactly = 1) {
                api.groupedAgendaView(
                    match {
                        it["pageSize"] == "8" &&
                            it["query"] == "Far board" &&
                            it["timeZoneId"] == "America/New_York" &&
                            it["asOf"] == "2026-03-08T16:00:00Z"
                    },
                )
            }
        }

    @Test
    fun `absent capability rejects without complete legacy fallback`() =
        runTest {
            for (code in listOf(404, 405)) {
                coEvery { api.pagingCapabilities() } throws httpError(code)
                assertTrue(runCatching { GroupedAgendaReader(api).view(query, null) }.exceptionOrNull() is IllegalStateException)
            }
            coVerify(exactly = 0) { api.groupedAgendaView(any()) }
        }

    @Test
    fun `authority changed during grouped response prevents publishing`() =
        runTest {
            supported()
            var current = true
            coEvery { api.groupedAgendaView(any()) } answers {
                current = false
                fixture()
            }
            assertTrue(runCatching { GroupedAgendaReader(api).view(query, null) { check(current) } }.isFailure)
            coVerify(exactly = 1) { api.groupedAgendaView(any()) }
        }

    @Test
    fun `authority changed during board options response prevents publishing`() =
        runTest {
            coEvery { api.pagingCapabilities() } returns PagingCapabilitiesWire(1, 50, 100, listOf("agenda-boards"))
            var current = true
            coEvery { api.agendaBoardsPage(any()) } answers {
                current = false
                CollectionPageWire(emptyList(), null, "v1", 0)
            }
            assertTrue(runCatching { GroupedAgendaReader(api).boards(AgendaQuery(), null) { check(current) } }.isFailure)
            coVerify(exactly = 1) { api.agendaBoardsPage(any()) }
        }

    @Test
    fun `denied unavailable and unsupported capabilities never fall back`() =
        runTest {
            for (code in listOf(401, 403, 429, 503)) {
                coEvery { api.pagingCapabilities() } throws httpError(code)
                assertTrue(runCatching { GroupedAgendaReader(api).view(query, null) }.isFailure)
            }
            coEvery { api.pagingCapabilities() } returns PagingCapabilitiesWire(1, 50, 100, emptyList())
            assertTrue(runCatching { GroupedAgendaReader(api).view(query, null) }.isFailure)
        }

    @Test
    fun `new owner cannot trigger followup and mixed revision responses are rejected`() =
        runTest {
            supported()
            assertTrue(runCatching { GroupedAgendaReader(api).view(query, null) { error("Owner changed") } }.isFailure)
            coVerify(exactly = 0) { api.groupedAgendaView(any()) }
            coEvery { api.groupedAgendaView(any()) } returns fixture().copy(groups = fixture().groups.copy(collectionVersion = "stale"))
            assertTrue(runCatching { GroupedAgendaReader(api).view(query, null) }.isFailure)
            coEvery { api.groupedAgendaView(any()) } throws httpError(409)
            assertTrue(runCatching { GroupedAgendaReader(api).view(query, null) }.isFailure)
        }

    @Test
    fun `group continuation retains preview page size and revision without enumeration`() =
        runTest {
            supported()
            coEvery { api.groupedAgendaTasks(any()) } returns
                fixture()
                    .previews
                    .single()
                    .tasks
                    .copy(nextCursor = null)
            GroupedAgendaReader(api).tasks(query.copy(collectionVersion = "v1"), "c:DOING", "cursor")
            coVerify(exactly = 1) {
                api.groupedAgendaTasks(
                    match {
                        it["groupKey"] == "c:DOING" &&
                            it["cursor"] == "cursor" &&
                            it["collectionVersion"] == "v1" &&
                            it["pageSize"] == "8"
                    },
                )
            }
            coVerify(exactly = 1) { api.pagingCapabilities() }
        }

    private fun supported() {
        coEvery { api.pagingCapabilities() } returns PagingCapabilitiesWire(1, 50, 100, listOf("agenda-groups", "agenda-standard-windows"))
    }

    @Test
    fun `reverse header window requires exact anchored shape and preserves provider order`() =
        runTest {
            supported()
            val rows = listOf(AgendaGroupWire("c:Z", " Z ", 20), AgendaGroupWire("c:A", "a", 1000))
            val page = CollectionPageWire(rows, null, "v1", 500, isAnchoredWindow = true)
            coEvery { api.groupedAgendaGroups(any()) } returns page
            val result =
                GroupedAgendaReader(
                    api,
                ).groups(query.copy(collectionVersion = "v1", beforeGroupKey = "c:İ +/", pageSize = 5), null)
            assertEquals(listOf("c:Z", "c:A"), result.items.map { it.key })
            assertEquals(" Z ", result.items.first().title)
            assertEquals(500, result.totalCount)
            coVerify(exactly = 1) {
                api.groupedAgendaGroups(
                    match {
                        it["beforeGroupKey"] == "c:İ +/" &&
                            it["pageSize"] == "5" &&
                            it["collectionVersion"] == "v1"
                    },
                )
            }
        }

    @Test
    fun `ignored anchor and duplicate or overbound task response cannot publish`() =
        runTest {
            supported()
            val reader = GroupedAgendaReader(api)
            val candidates =
                listOf(
                    fixture()
                        .previews
                        .single()
                        .tasks
                        .copy(isAnchoredWindow = false),
                    fixture()
                        .previews
                        .single()
                        .tasks
                        .copy(isAnchoredWindow = true),
                    fixture().previews.single().tasks.copy(
                        items =
                            listOf(
                                fixture()
                                    .previews
                                    .single()
                                    .tasks.items
                                    .first(),
                                fixture()
                                    .previews
                                    .single()
                                    .tasks.items
                                    .first(),
                            ),
                        isAnchoredWindow = true,
                    ),
                )
            for (page in candidates) {
                coEvery { api.groupedAgendaTasks(any()) } returns page
                assertTrue(
                    runCatching { reader.tasks(query.copy(collectionVersion = "v1", anchorTaskId = 900), "c:DOING", null) }.isFailure,
                )
            }
            coEvery { api.groupedAgendaTasks(any()) } returns fixture().previews.single().tasks
            assertTrue(runCatching { reader.tasks(query.copy(collectionVersion = "v1", pageSize = 5), "c:DOING", null) }.isFailure)
            val preview = fixture().previews.single()
            val task = preview.tasks.items.first()
            val invalid = listOf(task.copy(id = 0), task.copy(boardId = 0), task.copy(workspaceId = null), task.copy(workspaceId = 2))
            for (row in invalid) {
                val malformed = preview.copy(tasks = preview.tasks.copy(items = listOf(row)))
                coEvery { api.groupedAgendaView(any()) } returns fixture().copy(previews = listOf(malformed))
                assertTrue(runCatching { reader.view(query.copy(scope = AgendaScope.CURRENT), null) }.isFailure)
            }
        }

    @Test
    fun `required standard window capability cannot silently use grouped-only endpoint`() =
        runTest {
            coEvery { api.pagingCapabilities() } returns PagingCapabilitiesWire(1, 50, 100, listOf("agenda-groups"))
            assertTrue(runCatching { GroupedAgendaReader(api).groups(query, null) }.isFailure)
            coVerify(exactly = 0) { api.groupedAgendaGroups(any()) }
            coVerify(exactly = 0) { api.groupedAgendaView(any()) }
        }

    @Test
    fun `pinned summary rejects mixed version and owner replacement after response`() =
        runTest {
            supported()
            coEvery { api.groupedAgendaSummary(any()) } returns fixture().summary.copy(collectionVersion = "v2")
            assertTrue(runCatching { GroupedAgendaReader(api).summary(query.copy(collectionVersion = "v1")) }.isFailure)
            var current = true
            coEvery { api.groupedAgendaSummary(any()) } answers {
                current = false
                fixture().summary
            }
            assertTrue(runCatching { GroupedAgendaReader(api).summary(query) { check(current) } }.isFailure)
        }

    @Test
    fun `board options use independent server discovery including empty and later boards`() =
        runTest {
            coEvery { api.pagingCapabilities() } returns PagingCapabilitiesWire(1, 50, 100, listOf("agenda-boards"))
            coEvery { api.agendaBoardsPage(any()) } returns
                CollectionPageWire(
                    listOf(AgendaBoardOptionWire(200, 20, "Other workspace", "Empty later board")),
                    null,
                    "boards-v1",
                    1,
                )
            val result = GroupedAgendaReader(api).boards(AgendaQuery(scope = AgendaScope.ALL, query = "Empty later"), "next")
            assertEquals(200, result.items.single().id)
            assertEquals(20, result.items.single().workspaceId)
            coVerify(exactly = 1) {
                api.agendaBoardsPage(match { it["query"] == "Empty later" && it["cursor"] == "next" && it["scope"] == "all" })
            }
        }

    private fun fixture(): GroupedAgendaViewWire =
        GroupedAgendaViewWire(
            GroupedAgendaSummaryWire(200, 120, 110, 20, 60, "v1"),
            CollectionPageWire(listOf(AgendaGroupWire("c:DOING", "Doing", 100)), "groups-next", "v1", 20),
            listOf(
                AgendaGroupPreviewWire(
                    "c:DOING",
                    CollectionPageWire(
                        (1..8).map { KanbanTask(id = it, boardId = 1, workspaceId = 1, title = "Task $it", category = "Doing") },
                        "tasks-next",
                        "v1",
                        100,
                    ),
                ),
            ),
        )

    private fun httpError(code: Int): HttpException = HttpException(Response.error<Unit>(code, "{}".toResponseBody()))
}

package com.johnsontech.kanbantasker.feature.agenda

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.GroupedAgendaRepository
import com.johnsontech.kanbantasker.core.model.AgendaBoardOption
import com.johnsontech.kanbantasker.core.model.AgendaBoardWindowQuery
import com.johnsontech.kanbantasker.core.model.AgendaGroupPreview
import com.johnsontech.kanbantasker.core.model.AgendaGroupSummary
import com.johnsontech.kanbantasker.core.model.AgendaQuery
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.CollectionPage
import com.johnsontech.kanbantasker.core.model.GroupedAgendaQuery
import com.johnsontech.kanbantasker.core.model.GroupedAgendaRead
import com.johnsontech.kanbantasker.core.model.GroupedAgendaSummary
import com.johnsontech.kanbantasker.core.model.KanbanTask
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class MyPlateWindowTest {
    @Test
    fun `thousand task stream reverses without history and keeps authoritative counts`() =
        runTest {
            val fixture = MyPlateWindowFixture()
            val state = MutableStateFlow(MyPlateUiState(grouping = MyPlateGrouping.BOARD, selectedWorkspaceId = 1))
            val loader = MyPlateGroupedLoader(fixture, backgroundScope, state)
            loader.load()
            runCurrent()
            val identity = MyPlateGroupIdentity(state.value.grouping, "b:1")
            repeat(25) {
                loader.loadMoreTasks(identity)
                runCurrent()
                assertTrue(
                    state.value.pagedContent!!
                        .tasks
                        .getValue("b:1")
                        .items.size <= 300,
                )
            }
            assertEquals(
                1000,
                state.value.pagedContent!!
                    .tasks
                    .getValue("b:1")
                    .items
                    .last()
                    .id,
            )
            repeat(25) {
                loader.loadMoreTasks(identity, preceding = true)
                runCurrent()
            }
            assertEquals(
                1,
                state.value.pagedContent!!
                    .tasks
                    .getValue("b:1")
                    .items
                    .first()
                    .id,
            )
            assertEquals(
                1000,
                state.value.presentation.groups
                    .first()
                    .totalCount,
            )
            assertEquals(1_000_000, state.value.presentation.visibleCount)
            assertTrue(fixture.requests.all { it.pageSize <= 50 })
        }

    @Test
    fun `thousand headers retain ten with bounded task maps and backward natural order`() =
        runTest {
            val fixture = MyPlateWindowFixture()
            val state = MutableStateFlow(MyPlateUiState(grouping = MyPlateGrouping.BOARD, selectedWorkspaceId = 1))
            val loader = MyPlateGroupedLoader(fixture, backgroundScope, state)
            loader.load()
            runCurrent()
            repeat(200) {
                state.value =
                    state.value.copy(
                        expandedGroups =
                            state.value.expandedGroups +
                                state.value.pagedContent!!.groups.map {
                                    MyPlateGroupIdentity(MyPlateGrouping.BOARD, it.key)
                                },
                    )
                loader.loadMoreGroups()
                runCurrent()
                val content = state.value.pagedContent!!
                assertTrue(content.groups.size <= 10)
                assertTrue(content.tasks.size <= 10)
                assertTrue(content.tasks.values.sumOf { page -> page.items.size } <= 3000)
                assertTrue(state.value.expandedGroups.size <= 10)
                assertTrue(state.value.expandedGroups.all { expanded -> content.groups.any { it.key == expanded.value } })
            }
            assertEquals(
                "b:1000",
                state.value.pagedContent!!
                    .groups
                    .last()
                    .key,
            )
            repeat(200) {
                loader.loadMoreGroups(preceding = true)
                runCurrent()
            }
            assertEquals(
                "b:1",
                state.value.pagedContent!!
                    .groups
                    .first()
                    .key,
            )
            assertEquals(1000, state.value.pagedContent!!.totalGroupCount)
            assertTrue(state.value.expandedGroups.isEmpty())
        }

    @Test
    fun `accepted header eviction retires only evicted expansion and reverse admission stays collapsed`() =
        runTest {
            val fixture = MyPlateWindowFixture()
            val previous = fixtureContent(10).copy(taskPin = "b:8" to 7001)
            val retainedEditor = MyPlateGroupIdentity(MyPlateGrouping.BOARD, "b:8")
            val evicted = MyPlateGroupIdentity(MyPlateGrouping.BOARD, "b:1")
            val state =
                MutableStateFlow(
                    MyPlateUiState(
                        grouping = MyPlateGrouping.BOARD,
                        selectedWorkspaceId = 1,
                        pagedContent = previous,
                        loading = false,
                        myPlateOwner = fixture.collectionOwner.value,
                        expandedGroups = previous.groups.map { MyPlateGroupIdentity(MyPlateGrouping.BOARD, it.key) }.toSet(),
                    ),
                )
            val loader = MyPlateGroupedLoader(fixture, backgroundScope, state)
            loader.loadMoreGroups()
            runCurrent()
            assertTrue(retainedEditor in state.value.expandedGroups)
            assertFalse(evicted in state.value.expandedGroups)
            assertEquals(previous.taskPin, state.value.pagedContent!!.taskPin)
            loader.loadMoreGroups(preceding = true)
            runCurrent()
            assertTrue(
                state.value.pagedContent!!
                    .groups
                    .any { it.key == "b:1" },
            )
            assertFalse(evicted in state.value.expandedGroups)
            assertTrue(retainedEditor in state.value.expandedGroups)
            assertEquals(previous.taskPin, state.value.pagedContent!!.taskPin)
            loader.load()
            runCurrent()
            assertTrue(retainedEditor in state.value.expandedGroups)
            assertEquals(previous.taskPin, state.value.pagedContent!!.taskPin)
        }

    @Test
    fun `six visible headers use adaptive safe capacity and ten visible block dispatch`() {
        val content = fixtureContent(10)
        val protected =
            content.copy(
                headerPosition = MyPlateWindowPosition(visible = (5..10).map { "b:$it" }.toSet(), hasMore = true),
            )
        assertEquals(4, protected.headerCapacity(false))
        val all = protected.copy(headerPosition = protected.headerPosition.copy(visible = (1..10).map { "b:$it" }.toSet()))
        assertEquals(0, all.headerCapacity(false))
        assertNull(all.acceptGroups(CollectionPage(listOf(AgendaGroupSummary("11", "Next", 1000)), null, "v1", 1000), false))
    }

    @Test
    fun `held continuation resamples upward visible input and preserves previous window`() =
        runTest {
            val fixture = MyPlateWindowFixture()
            val state =
                MutableStateFlow(
                    MyPlateUiState(
                        grouping = MyPlateGrouping.BOARD,
                        selectedWorkspaceId = 1,
                        pagedContent = fixtureContent(1, 300),
                        expandedGroups = setOf(MyPlateGroupIdentity(MyPlateGrouping.BOARD, "b:1")),
                        loading = false,
                        myPlateOwner = fixture.collectionOwner.value,
                    ),
                )
            val loader = MyPlateGroupedLoader(fixture, backgroundScope, state)
            val hold = CompletableDeferred<Unit>()
            fixture.taskHold = hold
            loader.loadMoreTasks(MyPlateGroupIdentity(state.value.grouping, "b:1"))
            runCurrent()
            loader.rememberViewport(
                MyPlateViewport(
                    state.value.readerGeneration,
                    MyPlateWindowPosition(visible = setOf("b:1")),
                    mapOf(
                        "b:1" to MyPlateWindowPosition(first = 1, offset = -19, visible = (1..25).toSet()),
                    ),
                ),
            )
            hold.complete(Unit)
            runCurrent()
            assertEquals(
                1,
                state.value.pagedContent!!
                    .tasks
                    .getValue("b:1")
                    .items
                    .first()
                    .id,
            )
            assertEquals(
                -19,
                state.value.pagedContent!!
                    .taskPositions
                    .getValue("b:1")
                    .offset,
            )
            assertNotNull(state.value.error)
            assertEquals(setOf(MyPlateGroupIdentity(MyPlateGrouping.BOARD, "b:1")), state.value.expandedGroups)
        }

    @Test
    fun `missing middle visible task uses scoped member proof and retires only missing identity`() =
        runTest {
            val fixture = MyPlateWindowFixture()
            fixture.missingTask = 250
            val previous =
                fixtureContent(1, 300).copy(
                    taskPositions =
                        mapOf(
                            "b:1" to MyPlateWindowPosition(first = 250, visible = (250..260).toSet(), offset = -12),
                        ),
                )
            val state =
                MutableStateFlow(
                    MyPlateUiState(
                        grouping = MyPlateGrouping.BOARD,
                        selectedWorkspaceId = 1,
                        pagedContent = previous,
                        loading = false,
                        myPlateOwner = fixture.collectionOwner.value,
                    ),
                )
            val loader = MyPlateGroupedLoader(fixture, backgroundScope, state)
            loader.load()
            runCurrent()
            assertNull(state.value.error)
            assertFalse(
                state.value.pagedContent!!
                    .tasks
                    .getValue("b:1")
                    .items
                    .any { it.id == 250 },
            )
            assertTrue(
                state.value.pagedContent!!
                    .taskPositions
                    .getValue("b:1")
                    .visible
                    .containsAll((251..260).toSet()),
            )
            assertTrue(fixture.requests.any { it.anchorTaskId == 250 && it.pageSize == 1 })
            assertEquals(2, fixture.summaryCalls)
        }

    @Test
    fun `failed missing-anchor proof retires counts rows and choices but not filter draft`() =
        runTest {
            val fixture = MyPlateWindowFixture()
            fixture.missingTask = 1
            fixture.failProof = true
            val state =
                MutableStateFlow(
                    MyPlateUiState(
                        grouping = MyPlateGrouping.BOARD,
                        selectedWorkspaceId = 1,
                        pagedContent =
                            fixtureContent(1, 50).copy(
                                taskPositions = mapOf("b:1" to MyPlateWindowPosition(first = 1, visible = setOf(1))),
                            ),
                        loading = false,
                        filterDraft = MyPlateFilters(priority = MyPlatePriorityFilter.HIGH),
                        myPlateOwner = fixture.collectionOwner.value,
                    ),
                )
            val loader = MyPlateGroupedLoader(fixture, backgroundScope, state)
            loader.load()
            runCurrent()
            assertNull(state.value.pagedContent)
            assertNotNull(state.value.filterDraft)
            assertTrue(state.value.error is AppError.Access)
        }

    @Test
    fun `tall viewport forward uses last row while bookmark stays first and reverse works`() {
        val content = fixtureContent(1, 50)
        val state =
            MyPlateUiState(
                grouping = MyPlateGrouping.BOARD,
                selectedWorkspaceId = 1,
                pagedContent = content,
                loading = false,
                expandedGroups = setOf(MyPlateGroupIdentity(MyPlateGrouping.BOARD, "b:1")),
            )
        val viewport =
            MyPlateViewport(
                0,
                MyPlateWindowPosition(visible = setOf("b:1")),
                mapOf(
                    "b:1" to MyPlateWindowPosition(first = 25, visible = (25..50).toSet(), offset = -13),
                ),
            )
        val next = myPlateViewportEdge(state, viewport)!!
        assertFalse(next.preceding)
        assertEquals(
            25,
            content
                .withViewport(viewport)
                .taskPositions
                .getValue("b:1")
                .first,
        )
        val reverseState = state.copy(pagedContent = content.copy(taskPositions = mapOf("b:1" to MyPlateWindowPosition(hasEarlier = true))))
        val reverse = viewport.copy(tasks = mapOf("b:1" to MyPlateWindowPosition(first = 1, visible = (1..20).toSet())))
        assertTrue(myPlateViewportEdge(reverseState, reverse)!!.preceding)
    }

    @Test
    fun `retired rendered callback cannot continue or open replacement owner`() =
        runTest {
            val fixture = MyPlateWindowFixture()
            val state = MutableStateFlow(MyPlateUiState(grouping = MyPlateGrouping.BOARD, selectedWorkspaceId = 1))
            val loader = MyPlateGroupedLoader(fixture, backgroundScope, state)
            loader.load()
            runCurrent()
            val old = state.value.continuation("b:1", false)
            fixture.collectionOwner.value = null
            runCurrent()
            assertFalse(old.matches(state.value))
            assertFalse(loader.pinTask("b:1", 1))
            assertNull(state.value.pagedContent)
        }

    @Test
    fun `thousand board choices reverse while off-window applied and draft scalars survive`() =
        runTest {
            val fixture = MyPlateWindowFixture()
            val selected = MyPlateBoardOption(MyPlateBoardIdentity(1, 999), "Old", "Workspace")
            val draft = MyPlateBoardOption(MyPlateBoardIdentity(1, 800), "Draft", "Workspace")
            val state =
                MutableStateFlow(
                    MyPlateUiState(
                        grouping = MyPlateGrouping.BOARD,
                        selectedWorkspaceId = 1,
                        pagedContent = fixtureContent(1),
                        loading = false,
                        myPlateOwner = fixture.collectionOwner.value,
                        boardPage = MyPlateBoardPage(selected = selected, draftSelected = draft),
                    ),
                )
            val pager = MyPlateBoardPager(fixture, backgroundScope, state)
            pager.search("")
            runCurrent()
            repeat(25) {
                pager.more()
                runCurrent()
                assertTrue(state.value.boardPage.items.size <= 300)
                assertTrue(state.value.boardPage.options.size <= 302)
            }
            assertEquals(
                1000,
                state.value.boardPage.items
                    .last()
                    .identity.boardId,
            )
            repeat(25) {
                pager.more(preceding = true)
                runCurrent()
            }
            assertEquals(
                1,
                state.value.boardPage.items
                    .first()
                    .identity.boardId,
            )
            assertEquals(1000, state.value.boardPage.totalCount)
            assertEquals(
                "Board 999",
                state.value.boardPage.selected
                    ?.name,
            )
            assertEquals(
                "Board 800",
                state.value.boardPage.draftSelected
                    ?.name,
            )
            assertFalse(
                state.value.boardPage.items
                    .any { it.identity.boardId == 999 },
            )
        }

    @Test
    fun `held obsolete board query denial cannot retire accepted replacement`() =
        runTest {
            val fixture = MyPlateWindowFixture()
            val held = CompletableDeferred<Outcome<CollectionPage<AgendaBoardOption>>>()
            fixture.boardRead = { query ->
                if (query.agenda.query == "old") {
                    withContext(NonCancellable) { held.await() }
                } else {
                    Outcome.Success(CollectionPage(listOf(AgendaBoardOption(42, 1, "Workspace", "New")), null, "v2", 7))
                }
            }
            val state =
                MutableStateFlow(
                    MyPlateUiState(
                        grouping = MyPlateGrouping.BOARD,
                        selectedWorkspaceId = 1,
                        pagedContent = fixtureContent(1),
                        loading = false,
                        myPlateOwner = fixture.collectionOwner.value,
                    ),
                )
            val pager = MyPlateBoardPager(fixture, backgroundScope, state)
            pager.search("old")
            runCurrent()
            pager.search("new")
            runCurrent()
            held.complete(Outcome.Failure(AppError.Access("403")))
            runCurrent()
            assertEquals("new", state.value.boardPage.query)
            assertEquals(
                42,
                state.value.boardPage.items
                    .single()
                    .identity.boardId,
            )
            assertEquals(7, state.value.boardPage.totalCount)
            assertNotNull(state.value.pagedContent)
            assertNull(state.value.error)
        }

    @Test
    fun `held obsolete selected board proof failure cannot replace newer scalar authority`() =
        runTest {
            val fixture = MyPlateWindowFixture()
            val held = CompletableDeferred<Outcome<CollectionPage<AgendaBoardOption>>>()
            fixture.boardRead = { query ->
                when {
                    query.collectionVersion == "v1" && query.anchorBoardId == 999 -> Outcome.Failure(AppError.NotFound())
                    query.collectionVersion == "v1" && query.anchorBoardId == null -> withContext(NonCancellable) { held.await() }
                    query.anchorBoardId == 999 ->
                        Outcome.Success(
                            CollectionPage(listOf(AgendaBoardOption(999, 1, "Workspace", "Fresh selected")), null, "v2", 1000),
                        )
                    query.agenda.query == "old" ->
                        Outcome.Success(
                            CollectionPage(listOf(AgendaBoardOption(1, 1, "Workspace", "Old")), null, "v1", 1000),
                        )
                    else -> Outcome.Success(CollectionPage(listOf(AgendaBoardOption(42, 1, "Workspace", "New")), null, "v2", 1000))
                }
            }
            val choice = MyPlateBoardOption(MyPlateBoardIdentity(1, 999), "Selected", "Workspace")
            val state =
                MutableStateFlow(
                    MyPlateUiState(
                        grouping = MyPlateGrouping.BOARD,
                        selectedWorkspaceId = 1,
                        pagedContent = fixtureContent(1),
                        loading = false,
                        myPlateOwner = fixture.collectionOwner.value,
                        boardPage = MyPlateBoardPage(selected = choice),
                    ),
                )
            val pager = MyPlateBoardPager(fixture, backgroundScope, state)
            pager.search("old")
            runCurrent()
            pager.search("new")
            runCurrent()
            held.complete(Outcome.Failure(AppError.Network("503")))
            runCurrent()
            assertEquals(
                "Fresh selected",
                state.value.boardPage.selected
                    ?.name,
            )
            assertEquals(
                42,
                state.value.boardPage.items
                    .single()
                    .identity.boardId,
            )
            assertNull(state.value.error)
            assertNotNull(state.value.pagedContent)
        }

    @Test
    fun `actual route actions hold editor pin until return and reject obsolete row admission`() =
        runTest {
            val fixture = MyPlateWindowFixture()
            val content =
                fixtureContent(
                    10,
                ).copy(headerPosition = MyPlateWindowPosition(visible = (5..10).map { "b:$it" }.toSet(), hasMore = true))
            val state =
                MutableStateFlow(
                    MyPlateUiState(
                        grouping = MyPlateGrouping.BOARD,
                        selectedWorkspaceId = 1,
                        pagedContent = content,
                        loading = false,
                        myPlateOwner = fixture.collectionOwner.value,
                    ),
                )
            val loader = MyPlateGroupedLoader(fixture, backgroundScope, state)
            val actions = MyPlateWindowActions(state, loader, null)
            assertTrue(actions.admitTask("b:1", 1, state.value.readerGeneration))
            assertEquals(0, state.value.pagedContent!!.headerCapacity(false))
            actions.resume()
            assertEquals(4, state.value.pagedContent!!.headerCapacity(false))
            fixture.collectionOwner.value = null
            runCurrent()
            assertFalse(actions.admitTask("b:1", 1, 0))
        }

    @Test
    fun `deep removed first header uses surviving neighbor predecessor without losing latest visible rows`() =
        runTest {
            val fixture = MyPlateWindowFixture()
            fixture.missingGroup = 250
            val content =
                fixtureContent(
                    10,
                    firstGroup = 250,
                ).copy(
                    headerPosition =
                        MyPlateWindowPosition(
                            first = "b:250",
                            hasEarlier = true,
                            visible =
                                (250..255)
                                    .map {
                                        "b:$it"
                                    }.toSet(),
                            offset = -17,
                        ),
                )
            val state =
                MutableStateFlow(
                    MyPlateUiState(
                        grouping = MyPlateGrouping.BOARD,
                        selectedWorkspaceId = 1,
                        pagedContent = content,
                        loading = false,
                        myPlateOwner = fixture.collectionOwner.value,
                    ),
                )
            val loader = MyPlateGroupedLoader(fixture, backgroundScope, state)
            loader.load()
            runCurrent()
            assertNull(state.value.error)
            assertEquals(
                "b:249",
                state.value.pagedContent!!
                    .groups
                    .first()
                    .key,
            )
            assertTrue(
                state.value.pagedContent!!
                    .headerPosition.visible
                    .containsAll((251..255).map { "b:$it" }),
            )
            assertEquals(
                -17,
                state.value.pagedContent!!
                    .headerPosition.offset,
            )
            assertTrue(fixture.requests.any { it.beforeGroupKey == "b:251" && it.pageSize == 1 })
        }
}

private fun fixtureContent(
    groups: Int,
    taskSize: Int = 8,
    firstGroup: Int = 1,
): MyPlatePagedContent {
    val query = MyPlateUiState(grouping = MyPlateGrouping.BOARD, selectedWorkspaceId = 1).groupedQuery().copy(collectionVersion = "v1")
    val headers =
        (firstGroup until firstGroup + groups).map {
            AgendaGroupSummary(
                "b:$it",
                "Server $it",
                1000,
                workspaceId = 1,
                boardId = it,
            )
        }
    return MyPlatePagedContent(
        query,
        GroupedAgendaSummary(1_000_000, 1_000_000, 700_000, 300, 400, "v1"),
        headers,
        "next",
        1000,
        headers.associate {
            it.key to
                CollectionPage(windowTasks(requireNotNull(it.boardId), taskSize), "next", "v1", 1000)
        },
    )
}

private fun windowTask(id: Int) = KanbanTask(id = id, boardId = 1, workspaceId = 1, title = "Server $id", category = "Doing")

private fun windowTasks(
    boardId: Int,
    size: Int = 1000,
): List<KanbanTask> = (1..size).map { windowTask((boardId - 1) * 1000 + it).copy(boardId = boardId) }

private class MyPlateWindowFixture : GroupedAgendaRepository {
    override val collectionOwner = MutableStateFlow<CollectionOwner?>(CollectionOwner("test", 1, 1, 1))
    val requests = mutableListOf<GroupedAgendaQuery>()
    var taskHold: CompletableDeferred<Unit>? = null
    var missingTask: Int? = null
    var missingGroup: Int? = null
    var boardRead: (suspend (AgendaBoardWindowQuery) -> Outcome<CollectionPage<AgendaBoardOption>>)? = null
    var failProof = false
    var summaryCalls = 0

    override suspend fun view(
        query: GroupedAgendaQuery,
        cursor: String?,
        expectedOwner: CollectionOwner?,
    ): Outcome<GroupedAgendaRead> {
        val headers =
            windowPage(
                (1..1000).map { AgendaGroupSummary("b:$it", "Server $it", 1000, workspaceId = 1, boardId = it) },
                8,
                null to null,
                null,
            ) { it.key }
        return Outcome.Success(
            GroupedAgendaRead.Paged(
                GroupedAgendaSummary(1_000_000, 1_000_000, 700_000, 300, 400, "v1"),
                headers,
                headers.items.map {
                    AgendaGroupPreview(
                        it.key,
                        windowPage(
                            windowTasks(requireNotNull(it.boardId)),
                            8,
                            null to null,
                            null,
                        ) { row -> row.id },
                    )
                },
            ),
        )
    }

    override suspend fun summary(
        query: GroupedAgendaQuery,
        expectedOwner: CollectionOwner,
    ): Outcome<GroupedAgendaSummary> {
        summaryCalls++
        if (failProof && query.collectionVersion != null) return Outcome.Failure(AppError.Network("503"))
        return Outcome.Success(GroupedAgendaSummary(1_000_000, 1_000_000, 700_000, 300, 400, "v1"))
    }

    override suspend fun groups(
        query: GroupedAgendaQuery,
        cursor: String?,
        expectedOwner: CollectionOwner,
    ): Outcome<CollectionPage<AgendaGroupSummary>> {
        requests += query
        if (listOf(query.anchorGroupKey, query.beforeGroupKey).contains(missingGroup?.let { "b:$it" }) &&
            missingGroup != null
        ) {
            return Outcome.Failure(AppError.NotFound())
        }
        return Outcome.Success(
            windowPage(
                (1..1000).filterNot { it == missingGroup }.map {
                    AgendaGroupSummary("b:$it", "Server $it", 1000, workspaceId = 1, boardId = it)
                },
                query.pageSize,
                query.anchorGroupKey to query.beforeGroupKey,
                cursor,
            ) { it.key },
        )
    }

    override suspend fun tasks(
        query: GroupedAgendaQuery,
        groupKey: String,
        cursor: String?,
        expectedOwner: CollectionOwner?,
    ): Outcome<CollectionPage<KanbanTask>> {
        requests += query
        taskHold?.let { gate -> withContext(NonCancellable) { gate.await() } }
        if (query.anchorTaskId == missingTask && missingTask != null) return Outcome.Failure(AppError.NotFound())
        return Outcome.Success(
            windowPage(
                windowTasks(groupKey.substringAfter(':').toInt()).filterNot { it.id == missingTask },
                query.pageSize,
                query.anchorTaskId to query.beforeTaskId,
                cursor,
            ) { it.id },
        )
    }

    override suspend fun boards(
        query: AgendaQuery,
        cursor: String?,
    ): Outcome<CollectionPage<AgendaBoardOption>> = error("No complete compatibility discovery")

    override suspend fun boardWindow(
        query: AgendaBoardWindowQuery,
        cursor: String?,
        expectedOwner: CollectionOwner,
    ): Outcome<CollectionPage<AgendaBoardOption>> {
        boardRead?.let { return it(query) }
        return Outcome.Success(
            windowPage(
                (1..1000).map {
                    AgendaBoardOption(it, 1, "Workspace", "Board $it")
                },
                50,
                query.anchorBoardId to query.beforeBoardId,
                cursor,
            ) { it.id },
        )
    }
}

private fun <T, K> windowPage(
    rows: List<T>,
    size: Int,
    seek: Pair<K?, K?>,
    cursor: String?,
    key: (T) -> K,
): CollectionPage<T> {
    val (anchor, before) = seek
    val point =
        if (anchor !=
            null
        ) {
            rows.indexOfFirst { key(it) == anchor }
        } else if (before != null) {
            rows.indexOfFirst { key(it) == before }
        } else {
            0
        }
    require(point >= 0)
    val offset = cursor?.toInt() ?: point
    val start = if (before != null) (offset - size).coerceAtLeast(0) else offset
    val end = if (before != null) offset else (start + size).coerceAtMost(rows.size)
    val next = if (before != null) start.takeIf { it > 0 } else end.takeIf { it < rows.size }
    return CollectionPage(rows.subList(start, end), next?.toString(), "v1", rows.size)
}

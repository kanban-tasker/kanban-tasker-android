package com.johnsontech.kanbantasker.feature.boards

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.BoardColumnMutationRepository
import com.johnsontech.kanbantasker.core.domain.BoardRepository
import com.johnsontech.kanbantasker.core.domain.BoardTaskMoveRepository
import com.johnsontech.kanbantasker.core.domain.TagSelectionRepository
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.SelectedTag
import com.johnsontech.kanbantasker.core.model.TagSelection
import com.johnsontech.kanbantasker.core.model.TaskTag
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class BoardViewModelTagColorsTest {
    private val dispatcher = StandardTestDispatcher()
    private val source = BoardViewModelReadFixture()
    private val moves = mockk<BoardTaskMoveRepository>()
    private val repository = mockk<BoardRepository>()
    private val mutations = mockk<BoardColumnMutationRepository>()

    @Before fun setUp() {
        Dispatchers.setMain(dispatcher)
        every { moves.collectionOwner } returns source.collectionOwner
        source.set(tasks = (1..50).map { summaryTask(it).copy(tags = "tag-$it,shared") })
    }

    @After fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test fun `actual main route hydrates only visible badge names and ignores old actor viewport callbacks`() =
        runTest(dispatcher) {
            val tags = Tags()
            val model = source.model(repository, moves, mutations, tags = tags)
            openBounded(model, visible = setOf(30))
            assertEquals((1..8).map { "tag-$it" }.toSet() + "shared", tags.reads.single())
            val actor =
                model.state.value.read.tasks.columns
                    .getValue(30)
            model.rememberColumnViewport(30, actor.token, BoardTaskViewport(40, 0, 44))
            advanceUntilIdle()
            assertEquals((40..44).map { "tag-$it" }.toSet(), tags.reads.last())
            assertEquals(
                (40..44).map { "tag-$it" }.toSet() + "shared",
                model.state.value.tagCatalog
                    .map { it.name }
                    .toSet(),
            )
            model.rememberColumnViewport(30, actor.token + 1, BoardTaskViewport(1, 0, 8))
            advanceUntilIdle()
            assertEquals(2, tags.reads.size)
            model.rememberColumnViewport(30, actor.token, BoardTaskViewport(1, 0, 8))
            advanceUntilIdle()
            assertEquals(2, tags.reads.size)
            assertEquals(
                "#336699",
                model.state.value.tagCatalog
                    .first()
                    .colorHex,
            )
            model.toggleColumn(30)
            advanceUntilIdle()
            assertTrue(
                model.state.value.tagCatalog
                    .isEmpty(),
            )
            assertEquals(1, source.metadataReads.size)
            assertEquals(1, source.headerReads.size)
            assertEquals(1, source.taskReads.size)
        }

    @Test fun `optional color failure keeps cards but authority denial clears private board`() =
        runTest(dispatcher) {
            val tags = Tags().apply { failure = AppError.Network("offline") }
            val model = source.model(repository, moves, mutations, tags = tags)
            openBounded(model, visible = setOf(30))
            assertEquals(
                50,
                model.state.value.read.tasks.columns
                    .getValue(30)
                    .window.items.size,
            )
            assertTrue(model.state.value.tagColorError is AppError.Network)
            assertNull(model.state.value.error)
            tags.failure = AppError.Access("revoked")
            model.retryTagColors()
            advanceUntilIdle()
            assertNull(model.state.value.read.board)
            assertTrue(
                model.state.value.read.tasks.columns
                    .isEmpty(),
            )
            assertTrue(
                model.state.value.tagCatalog
                    .isEmpty(),
            )
            assertTrue(model.state.value.error is AppError.Access)
        }

    private class Tags : TagSelectionRepository {
        val reads = mutableListOf<Set<String>>()
        private val tagIds = mutableMapOf<String, Int>()
        var failure: AppError? = null

        override suspend fun selection(
            workspaceId: Int,
            names: Set<String>,
            expectedOwner: CollectionOwner,
        ): Outcome<TagSelection> {
            check(workspaceId == 1 && expectedOwner.accountId == 5)
            reads += names
            return failure?.let { Outcome.Failure(it) } ?: Outcome.Success(
                TagSelection(
                    "100",
                    names.map { name ->
                        SelectedTag(name, TaskTag(tagIds.getOrPut(name) { tagIds.size + 1 }, 1, name, colorHex = "#336699"))
                    },
                ),
            )
        }
    }
}

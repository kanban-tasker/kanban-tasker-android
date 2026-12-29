package com.johnsontech.kanbantasker.feature.agenda

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.SchedulePageRepository
import com.johnsontech.kanbantasker.core.model.CollectionPage
import com.johnsontech.kanbantasker.core.model.ScheduleDaysSummary
import com.johnsontech.kanbantasker.core.model.ScheduleFacet
import com.johnsontech.kanbantasker.core.model.ScheduleFacetKind
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneOffset

@OptIn(ExperimentalCoroutinesApi::class)
class SchedulerFacetPagerTest {
    private val repository = mockk<SchedulePageRepository>()
    private val kind = ScheduleFacetKind.TAGS

    @Test
    fun `full count survives continuation while duplicate choices are removed`() =
        runTest {
            setup()
            coEvery { repository.facets("owned", kind, "", null) } returns
                Outcome.Success(CollectionPage(listOf(ScheduleFacet("One")), "next", "v1", 125))
            coEvery { repository.facets("owned", kind, "", "next") } returns
                Outcome.Success(CollectionPage(listOf(ScheduleFacet("One"), ScheduleFacet("Two")), null, "v1"))
            val state = state()
            val pager = SchedulerFacetPager(repository, this, state)
            pager.open()
            advanceUntilIdle()
            pager.next(kind)
            advanceUntilIdle()
            assertEquals(listOf("One", "Two"), state.value.filterOptions.tags)
            assertEquals(
                125,
                state.value.facetPages[kind]!!
                    .page!!
                    .totalCount,
            )
        }

    @Test
    fun `shared retry deadline suppresses new searches and next calls until elapsed`() =
        runTest {
            setup()
            val state = state()
            var clock = 0L
            val pager = SchedulerFacetPager(repository, this, state) { clock }
            pager.open()
            advanceUntilIdle()
            coEvery { repository.facets("owned", kind, "rate", null) } returns Outcome.Failure(AppError.RateLimited(30_000))
            pager.search(kind, "rate")
            advanceUntilIdle()
            pager.search(kind, "another")
            pager.next(kind)
            advanceUntilIdle()
            coVerify(exactly = 0) { repository.facets("owned", kind, "another", any()) }
            clock = 30_000
            pager.search(kind, "another")
            advanceUntilIdle()
            coVerify(exactly = 1) { repository.facets("owned", kind, "another", null) }
        }

    @Test
    fun `cancelled old projection response cannot overwrite new ownership`() =
        runTest {
            setup()
            val delayed = CompletableDeferred<Outcome<CollectionPage<ScheduleFacet>>>()
            coEvery { repository.facets("owned", kind, "", null) } coAnswers { withContext(NonCancellable) { delayed.await() } }
            val state = state()
            val pager = SchedulerFacetPager(repository, this, state)
            pager.open()
            runCurrent()
            state.value = state("new").value
            pager.open()
            runCurrent()
            delayed.complete(Outcome.Failure(AppError.NotFound()))
            advanceUntilIdle()
            assertEquals("new", state.value.pagedContent!!.projectionId)
            assertNull(state.value.error)
        }

    @Test
    fun `lost membership erases all cached facets and schedule`() =
        runTest {
            setup()
            val state = state()
            val pager = SchedulerFacetPager(repository, this, state)
            pager.open()
            advanceUntilIdle()
            coEvery { repository.facets("owned", kind, "denied", null) } returns Outcome.Failure(AppError.NotFound())
            pager.search(kind, "denied")
            advanceUntilIdle()
            assertNull(state.value.pagedContent)
            assertTrue(state.value.facetPages.isEmpty())
            assertEquals(SchedulerFilterOptions(), state.value.filterOptions)
        }

    private fun setup() {
        coEvery { repository.facets(any(), any(), any(), any()) } returns
            Outcome.Success(CollectionPage(emptyList(), null, "v1", 0))
    }

    private fun state(id: String = "owned"): MutableStateFlow<SchedulerUiState> {
        val initial = SchedulerUiState(active = true, selectedWorkspaceId = 1)
        return MutableStateFlow(
            initial.copy(
                pagedContent =
                    SchedulerPagedContent(
                        initial.pagedRequest(ZoneOffset.UTC),
                        id,
                        ScheduleDaysSummary(id, emptyMap(), "v1"),
                    ),
            ),
        )
    }
}

package com.johnsontech.kanbantasker.feature.agenda

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.SchedulePageRepository
import com.johnsontech.kanbantasker.core.model.AgendaQuery
import com.johnsontech.kanbantasker.core.model.CollectionPage
import com.johnsontech.kanbantasker.core.model.SchedulePageQuery
import com.johnsontech.kanbantasker.core.model.SchedulePageRead
import com.johnsontech.kanbantasker.core.model.SchedulePreparation
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.OffsetDateTime

class SchedulePreparationAwaiterTest {
    private val repository = mockk<SchedulePageRepository>()
    private val from = OffsetDateTime.parse("2026-09-01T00:00:00-04:00")
    private val query = SchedulePageQuery(AgendaQuery(workspaceId = 1), from, from.plusDays(1))
    private val preparation = SchedulePreparation("owned", "queued", 0, 0, null)

    @Test
    fun `pending preparation stops after bounded status checks without reenqueuing`() =
        runTest {
            coEvery { repository.status("owned") } returns Outcome.Success(preparation.copy(status = "processing"))
            val result = SchedulePreparationAwaiter(repository).await(query, SchedulePageRead.Preparing(preparation, 2_000), {})
            assertTrue((result as Outcome.Success).value is SchedulePageRead.Preparing)
            coVerify(exactly = 15) { repository.status("owned") }
            coVerify(exactly = 0) { repository.read(any(), any(), any()) }
        }

    @Test
    fun `ready status reads only original owned projection and query`() =
        runTest {
            coEvery { repository.status("owned") } returns Outcome.Success(preparation.copy(status = "ready"))
            val ready = SchedulePageRead.Ready("owned", CollectionPage(emptyList(), null, "v1", 0))
            coEvery { repository.read(query, "owned", null) } returns Outcome.Success(ready)
            assertEquals(
                Outcome.Success(
                    ready,
                ),
                SchedulePreparationAwaiter(repository).await(query, SchedulePageRead.Preparing(preparation, 2_000), {
                }),
            )
            coVerify(exactly = 1) { repository.read(query, "owned", null) }
        }

    @Test
    fun `long retry after remains manual and rate limit never loops`() =
        runTest {
            val initial = SchedulePageRead.Preparing(preparation, 60_000)
            assertEquals(Outcome.Success(initial), SchedulePreparationAwaiter(repository).await(query, initial, {}))
            coVerify(exactly = 0) { repository.status(any()) }
            val failure = Outcome.Failure(AppError.RateLimited(30_000))
            coEvery { repository.status("owned") } returns failure
            assertEquals(failure, SchedulePreparationAwaiter(repository).await(query, initial.copy(retryAfterMillis = 2_000), {}))
            coVerify(exactly = 1) { repository.status("owned") }
        }

    @Test
    fun `failed projection does not become empty success or another operation`() =
        runTest {
            coEvery { repository.status("owned") } returns
                Outcome.Success(preparation.copy(status = "failed", code = "paging_projection_limit"))
            val result = SchedulePreparationAwaiter(repository).await(query, SchedulePageRead.Preparing(preparation, 2_000), {})
            assertEquals("paging_projection_limit", ((result as Outcome.Failure).error as AppError.Validation).code)
            coVerify(exactly = 0) { repository.read(any(), any(), any()) }
        }
}

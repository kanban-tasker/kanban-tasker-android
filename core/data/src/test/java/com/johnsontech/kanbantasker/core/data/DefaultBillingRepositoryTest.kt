@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.domain.AccessRepository
import com.johnsontech.kanbantasker.core.model.AccessState
import com.johnsontech.kanbantasker.core.model.BillingOverview
import com.johnsontech.kanbantasker.core.model.BillingStatus
import com.johnsontech.kanbantasker.core.network.KanbanApiService
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DefaultBillingRepositoryTest {
    @Test
    fun `transient access loading retains the last successful billing overview`() =
        runTest {
            val initial = overview("personal")
            val refreshed = overview("personal_monthly")
            val accessState = MutableStateFlow<AccessState>(AccessState.Granted(initial))
            val access =
                mockk<AccessRepository> {
                    every { state } returns accessState
                }
            val repository = repository(access, backgroundScope)
            runCurrent()

            accessState.value = AccessState.Loading
            runCurrent()

            assertEquals(initial, repository.overview.value)

            accessState.value = AccessState.Granted(refreshed)
            runCurrent()

            assertEquals(refreshed, repository.overview.value)
        }

    @Test
    fun `denied or unavailable access clears the retained billing overview`() =
        runTest {
            val accessState = MutableStateFlow<AccessState>(AccessState.Granted(overview("personal")))
            val access =
                mockk<AccessRepository> {
                    every { state } returns accessState
                }
            val repository = repository(access, backgroundScope)
            runCurrent()

            accessState.value = AccessState.Unavailable("Billing unavailable")
            runCurrent()
            assertNull(repository.overview.value)

            accessState.value = AccessState.Granted(overview("personal"))
            runCurrent()
            accessState.value = AccessState.Denied("Access denied")
            runCurrent()
            assertNull(repository.overview.value)
        }

    private fun repository(
        access: AccessRepository,
        scope: CoroutineScope,
    ) = DefaultBillingRepository(
        accessRepository = access,
        api = mockk<KanbanApiService>(),
        support = mockk<RepositorySupport>(),
        playCheckout = mockk(),
        scope = scope,
    )

    private fun overview(planCode: String) =
        BillingOverview(
            status =
                BillingStatus(
                    productCode = "kanban_tasker",
                    accountId = "test",
                    planCode = planCode,
                    subscriptionStatus = "active",
                ),
        )
}

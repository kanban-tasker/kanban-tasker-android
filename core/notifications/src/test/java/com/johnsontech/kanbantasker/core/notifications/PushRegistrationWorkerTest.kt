package com.johnsontech.kanbantasker.core.notifications

import android.content.Context
import androidx.work.ListenableWorker
import androidx.work.WorkerParameters
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class PushRegistrationWorkerTest {
    private val context = mockk<Context>(relaxed = true).also { every { it.applicationContext } returns it }
    private val parameters = mockk<WorkerParameters>(relaxed = true)
    private val coordinator = mockk<PushRegistrationCoordinator>()

    @Test
    fun `temporary registration failure requests WorkManager retry`() =
        runTest {
            coEvery { coordinator.registerCurrentToken() } returns PushRegistrationAttempt.RetryableFailure

            val result = worker().doWork()

            assertResultType(ListenableWorker.Result.retry(), result)
        }

    @Test
    fun `successful or ineligible registration completes work`() =
        runTest {
            coEvery { coordinator.registerCurrentToken() } returns PushRegistrationAttempt.Succeeded
            assertResultType(ListenableWorker.Result.success(), worker().doWork())

            coEvery { coordinator.registerCurrentToken() } returns PushRegistrationAttempt.NotEligible
            assertResultType(ListenableWorker.Result.success(), worker().doWork())
        }

    private fun worker() = PushRegistrationWorker(context, parameters, coordinator)

    private fun assertResultType(
        expected: ListenableWorker.Result,
        actual: ListenableWorker.Result,
    ) {
        assertEquals(expected::class, actual::class)
    }
}

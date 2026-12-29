package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.common.EnvironmentConfig
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.AccountDataCleaner
import com.johnsontech.kanbantasker.core.domain.AccountDeletionRecoveryStore
import com.johnsontech.kanbantasker.core.domain.DeletedAccountSessionCleaner
import com.johnsontech.kanbantasker.core.domain.ListConversionRecoveryStore
import com.johnsontech.kanbantasker.core.model.AccountDeletionOperation
import com.johnsontech.kanbantasker.core.model.AccountDeletionRecovery
import com.johnsontech.kanbantasker.core.model.AccountDeletionState
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class ConfirmedDeletionCleanupTest {
    @Test fun `confirmation drops secret but retains warnings until cleanup succeeds`() =
        runTest {
            val fixture = Fixture()
            val confirmed = fixture.persistence.save(1, completed)
            assertNull(confirmed.statusReceipt)
            assertEquals(listOf("google_play_subscription_cancel_required"), confirmed.completion?.warningCodes)
            coEvery { fixture.accounts.clear(1) } throws IOException("Interrupted local cleanup")
            assertTrue(fixture.cleanup.complete(confirmed) is Outcome.Failure)
            assertNotNull(fixture.saved?.completion)
            coVerify(exactly = 0) { fixture.store.remove(any(), any(), any()) }
            coEvery { fixture.accounts.clear(1) } returns Unit
            assertTrue(fixture.cleanup.complete(confirmed) is Outcome.Success)
            assertNull(fixture.saved)
            coVerify(exactly = 1) { fixture.sessions.clearIfOwned(1) }
        }

    @Test fun `changed session is not cleared and confirmed recovery remains`() =
        runTest {
            val fixture = Fixture()
            val confirmed = fixture.persistence.save(1, completed)
            coEvery { fixture.sessions.clearIfOwned(1) } returns false
            assertTrue(fixture.cleanup.complete(confirmed) is Outcome.Failure)
            assertNotNull(fixture.saved?.completion)
            coVerify(exactly = 1) { fixture.accounts.clear(1) }
            coVerify(exactly = 0) { fixture.accounts.clear(2) }
            coVerify(exactly = 0) { fixture.store.remove(any(), any(), any()) }
        }

    @Test fun `late pending result cannot restore a confirmed receipt secret`() =
        runTest {
            val fixture = Fixture()
            fixture.persistence.save(1, completed)
            fixture.persistence.save(1, completed.copy(state = AccountDeletionState.PENDING, deleted = false, statusReceipt = "old-secret"))
            assertNull(fixture.saved?.statusReceipt)
            assertTrue(fixture.saved?.completion?.deleted == true)
        }

    private class Fixture {
        private val environment = EnvironmentConfig("development", "https://api.test", "https://web.test", "test", "test", false)
        val store = mockk<AccountDeletionRecoveryStore>()
        val accounts = mockk<AccountDataCleaner>()
        val sessions = mockk<DeletedAccountSessionCleaner>()
        val conversions = mockk<ListConversionRecoveryStore>(relaxed = true)
        var saved: AccountDeletionRecovery? = AccountDeletionRecovery(environment.apiBaseUrl, 1, "operation", "secret", 0, 0)
        val persistence = DeletionRecoveryPersistence(store, environment)
        val cleanup = ConfirmedDeletionCleanup(persistence, accounts, sessions, conversions, environment)

        init {
            coEvery { store.read(any(), any()) } answers { saved }
            coEvery { store.write(any()) } answers { saved = firstArg() }
            coEvery { store.remove(any(), any(), any()) } answers { saved = null }
            coEvery { accounts.clear(1) } returns Unit
            coEvery { sessions.clearIfOwned(1) } returns true
        }
    }

    private companion object {
        val completed =
            AccountDeletionOperation(
                "operation",
                AccountDeletionState.COMPLETED,
                true,
                null,
                0,
                null,
                warningCodes = listOf("google_play_subscription_cancel_required"),
            )
    }
}

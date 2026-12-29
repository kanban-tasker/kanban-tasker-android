package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.EnvironmentConfig
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.AccessRepository
import com.johnsontech.kanbantasker.core.domain.SessionRepository
import com.johnsontech.kanbantasker.core.model.AccessState
import com.johnsontech.kanbantasker.core.model.AuthUser
import com.johnsontech.kanbantasker.core.model.BillingOverview
import com.johnsontech.kanbantasker.core.model.SessionState
import com.johnsontech.kanbantasker.core.network.NetworkErrorMapper
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RepositorySupportGenerationTest {
    @Test fun `confirmed mutation never refreshes under a replacement account`() = assertConfirmedMutationDoesNotRefreshReplacement(18)

    @Test fun `confirmed mutation never refreshes under same account replacement generation`() =
        assertConfirmedMutationDoesNotRefreshReplacement(17)

    private fun assertConfirmedMutationDoesNotRefreshReplacement(accountId: Int) =
        runTest {
            val fixture = Fixture()
            var refreshed = false
            val result =
                fixture.support.callMutationThenBestEffortRefresh(
                    mutation = {
                        // Model a switch immediately after the mutation's final ownership read,
                        // before the best-effort refresh gets a chance to start.
                        fixture.afterAccessGenerationRead = {
                            fixture.sessionGeneration++
                            fixture.sessionState.value = SessionState.Authenticated(user(accountId), fixture.sessionGeneration)
                        }
                        "confirmed-account-17-result"
                    },
                    refresh = { _, _ -> refreshed = true },
                )
            assertEquals(Outcome.Success("confirmed-account-17-result"), result)
            assertFalse(refreshed)
        }

    @Test
    fun `operation keeps captured account scope and rejects account switch`() =
        runTest {
            val fixture = Fixture()
            val started = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()

            val result =
                async {
                    fixture.support.call { operation ->
                        assertEquals("17", operation.scope(workspaceId = 42).accountId)
                        started.complete(Unit)
                        release.await()
                        "response"
                    }
                }
            started.await()
            fixture.sessionState.value = SessionState.Authenticated(user(18))
            fixture.sessionGeneration += 1
            release.complete(Unit)

            val outcome = result.await()
            assertTrue(outcome is Outcome.Failure && outcome.error is AppError.Authentication)
        }

    @Test
    fun `same account relogin generation invalidates old response`() =
        runTest {
            val fixture = Fixture()
            val started = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()

            val result =
                async {
                    fixture.support.call {
                        started.complete(Unit)
                        release.await()
                        "old response"
                    }
                }
            started.await()
            fixture.sessionGeneration += 1
            release.complete(Unit)

            assertTrue(result.await() is Outcome.Failure)
        }

    @Test
    fun `access revalidation invalidates operation started under older authority`() =
        runTest {
            val fixture = Fixture()
            val started = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()

            val result =
                async {
                    fixture.support.call {
                        started.complete(Unit)
                        release.await()
                        "old response"
                    }
                }
            started.await()
            fixture.accessGeneration += 1
            release.complete(Unit)

            val outcome = result.await()
            assertTrue(outcome is Outcome.Failure && outcome.error is AppError.Access)
        }

    private class Fixture {
        val sessionState = MutableStateFlow<SessionState>(SessionState.Authenticated(user(17)))
        val accessState = MutableStateFlow<AccessState>(AccessState.Granted(BillingOverview()))
        var sessionGeneration = 1L
        var accessGeneration = 1L
        var afterAccessGenerationRead: (() -> Unit)? = null
        private val session =
            mockk<SessionRepository> {
                every { state } returns sessionState
                every { generation } answers { sessionGeneration }
            }
        private val access =
            mockk<AccessRepository> {
                every { state } returns accessState
                every { generation } answers {
                    val observed = accessGeneration
                    val continuation = afterAccessGenerationRead
                    afterAccessGenerationRead = null
                    continuation?.invoke()
                    observed
                }
            }
        val support =
            RepositorySupport(
                sessionRepository = session,
                accessRepository = access,
                environment =
                    EnvironmentConfig(
                        name = "staging",
                        apiBaseUrl = "https://api.example/",
                        webBaseUrl = "https://example/",
                        applicationId = "example",
                        versionName = "test",
                        playBillingEnabled = false,
                    ),
                errorMapper = NetworkErrorMapper(),
            )
    }

    private companion object {
        fun user(id: Int) = AuthUser(id, "User $id", "user$id@example.com")
    }
}

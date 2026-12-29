package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.EnvironmentConfig
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.AccessRepository
import com.johnsontech.kanbantasker.core.domain.SessionRepository
import com.johnsontech.kanbantasker.core.model.AccessState
import com.johnsontech.kanbantasker.core.model.AttachmentTransferPhase
import com.johnsontech.kanbantasker.core.model.AuthSession
import com.johnsontech.kanbantasker.core.model.AuthUser
import com.johnsontech.kanbantasker.core.model.BillingOverview
import com.johnsontech.kanbantasker.core.model.GoogleAuthChallenge
import com.johnsontech.kanbantasker.core.model.SessionState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AttachmentUploadReadinessTest {
    @Test
    fun `restores session then validates authoritative access`() =
        runTest {
            val events = mutableListOf<String>()
            val session = FakeSessionRepository(SessionState.Restoring, events)
            val access = FakeAccessRepository(AccessState.Granted(BillingOverview()), events)

            val result = readiness(session, access).prepare(job())

            assertTrue(result is AttachmentReadinessResult.Ready)
            assertEquals(listOf("restore", "access-refresh"), events)
        }

    @Test
    fun `rejects a different owner before access validation`() =
        runTest {
            val events = mutableListOf<String>()
            val session =
                FakeSessionRepository(
                    SessionState.Authenticated(AuthUser(99, "Other", "other@example.com")),
                    events,
                )
            val access = FakeAccessRepository(AccessState.Granted(BillingOverview()), events)

            val result = readiness(session, access).prepare(job())

            assertTrue(result is AttachmentReadinessResult.Reject)
            assertTrue(events.isEmpty())
        }

    @Test
    fun `rejects a job from a different environment before restoring authority`() =
        runTest {
            val events = mutableListOf<String>()
            val session = FakeSessionRepository(SessionState.Restoring, events)
            val access = FakeAccessRepository(AccessState.Granted(BillingOverview()), events)

            val result = readiness(session, access).prepare(job(environment = "staging"))

            assertTrue(result is AttachmentReadinessResult.Reject)
            assertTrue(events.isEmpty())
        }

    @Test
    fun `retries while billing authority is unavailable`() =
        runTest {
            val events = mutableListOf<String>()
            val session = FakeSessionRepository(authenticated(), events)
            val access = FakeAccessRepository(AccessState.Unavailable("Billing is unavailable."), events)

            val result = readiness(session, access).prepare(job())

            assertTrue(result is AttachmentReadinessResult.Retry)
            assertEquals(listOf("access-refresh"), events)
        }

    private fun readiness(
        session: SessionRepository,
        access: AccessRepository,
    ) = AttachmentUploadReadiness(
        environment =
            EnvironmentConfig(
                name = "development",
                apiBaseUrl = "http://10.0.2.2:5002/",
                webBaseUrl = "http://10.0.2.2:5173/",
                applicationId = "test",
                versionName = "test",
                playBillingEnabled = false,
            ),
        sessionRepository = session,
        accessRepository = access,
    )

    private fun job(environment: String = "development") =
        AttachmentTransferJob(
            clientUploadId = "upload-1",
            environment = environment,
            accountId = 7,
            workspaceId = 9,
            taskId = 11,
            attachmentId = null,
            fileName = "evidence.png",
            contentType = "image/png",
            sizeBytes = 10,
            sha256 = "abc",
            phase = AttachmentTransferPhase.QUEUED,
            message = null,
        )
}

private class FakeSessionRepository(
    initial: SessionState,
    private val events: MutableList<String>,
) : SessionRepository {
    private val mutableState = MutableStateFlow(initial)
    override val state: StateFlow<SessionState> = mutableState

    override suspend fun restore(expectedGeneration: Long) {
        events += "restore"
        mutableState.value = authenticated()
    }

    override suspend fun refresh(expectedGeneration: Long): Outcome<AuthUser> {
        events += "session-refresh"
        val user = AuthUser(7, "Tester", "tester@example.com")
        mutableState.value = SessionState.Authenticated(user)
        return Outcome.Success(user)
    }

    override suspend fun replaceSession(session: AuthSession): Outcome<AuthUser> = error("Not used")

    override suspend fun exchangeMicrosoftToken(
        providerAccessToken: String,
        deviceName: String,
    ): Outcome<AuthUser> = error("Not used")

    override suspend fun googleLoginChallenge(): Outcome<GoogleAuthChallenge> = error("Not used")

    override suspend fun exchangeGoogleCredential(
        challengeHandle: String,
        idToken: String,
        deviceName: String,
    ): Outcome<AuthUser> = error("Not used")

    override suspend fun exchangeBrowserCode(
        code: String,
        deviceName: String,
    ): Outcome<AuthUser> = error("Not used")

    override suspend fun logout(expectedGeneration: Long) = Unit

    override fun currentAccessToken(): String? = null
}

private class FakeAccessRepository(
    private val refreshedState: AccessState,
    private val events: MutableList<String>,
) : AccessRepository {
    private val mutableState = MutableStateFlow<AccessState>(AccessState.Loading)
    override val state: StateFlow<AccessState> = mutableState

    override suspend fun refreshForSession(
        accountId: Int,
        sessionGeneration: Long,
    ): Outcome<BillingOverview> = error("Not used by this fixture")

    override suspend fun refresh(): Outcome<BillingOverview> {
        events += "access-refresh"
        mutableState.value = refreshedState
        return when (refreshedState) {
            is AccessState.Granted -> Outcome.Success(requireNotNull(refreshedState.overview))
            is AccessState.Denied -> Outcome.Failure(AppError.Access(refreshedState.reason))
            is AccessState.Unavailable -> Outcome.Failure(AppError.Network(refreshedState.reason))
            AccessState.Loading -> Outcome.Failure(AppError.Network("Loading"))
        }
    }

    override fun lock(reason: String) {
        mutableState.value = AccessState.Unavailable(reason)
    }

    override fun clear() {
        mutableState.value = AccessState.Loading
    }
}

private fun authenticated(): SessionState.Authenticated =
    SessionState.Authenticated(
        AuthUser(7, "Tester", "tester@example.com"),
    )
